package org.scholarchain.rag.runtime

import java.util.Locale

import org.scholarchain.core.{QueryOperation, QueryPlan}

/** The question-coverage check (`rag-question-coverage/9`), run by the workflow on every plan,
  * whatever model planned it (P9-F02, P9-F03).
  *
  * A planner can fail to read part of a question: a name in lower case, an unquoted
  * `Family, Given`, a name in capitals or a surname alone, or a filter phrase it has no rule for.
  * Dropping such words silently can turn a question about one researcher into a global ranking, or
  * present an unfiltered ranking as if it were filtered. This check finds the words no part of the
  * plan accounts for and gives them to the workflow:
  *
  *   - unread words: word tokens of the question that are not in a plan name, topic, institution or
  *     venue, not a researcher ID, number or punctuation, and not in the fixed question vocabulary
  *     `Known` (function words and the words of collaboration questions);
  *   - runs: maximal sequences of unread words (`Family, Given` keeps its comma);
  *   - probes (`/1` to `/3`): runs of 2 to 4 words, or one word that starts with a capital letter
  *     and has at least two letters; at most 4 (`/4`, below: every run, bounded lookups, and an
  *     unchecked run abstains). The workflow resolves each probe like a name. A probe that matches
  *     any researcher (RESOLVED, AMBIGUOUS, IDENTITY_UNCERTAIN) makes the workflow abstain and list
  *     the candidates; it never answers a different question.
  *   - when a global ranking is answered and unread words remain, the answer states that they were
  *     not read and not applied as a filter (a gap note), so it is never presented as filtered.
  *
  * `/2` (Phase 9 repair 05, P9-F20 and P9-F21; human decision 2026-11-14, "Fix now", without
  * reopening P9-F02): `probing` decides which probes are resolved, using the versioned lists of
  * `CoverageLists` (`common-words-v1`, `places-v1`):
  *   - a probe whose words all lie in a place phrase of the question (after "in" or "at") is not
  *     resolved as a name; the answer notes that the place was not used (`placeNote`), and a plan
  *     topic that is a place is removed (`withoutPlaceTopics`): a place is never a topic filter;
  *   - a probe made only of listed common words is not resolved as a name only in a global question
  *     that asks for researchers: the plan names no researcher, every operation is a global ranking
  *     or a filter, and the question asks "who", "whom" or "which". The answer notes the word
  *     (`commonWordNote`). Any other question still resolves the probe, so a real name query ("How
  *     many coauthors does Liu have?", "How many coauthors does Brown have?") resolves or abstains,
  *     and a question about one researcher never becomes a global ranking.
  * `/1` limit (now narrowed): an ordinary word that is also a researcher surname made the question
  * abstain.
  *
  * `/3` (Phase 9 repair 07; human decision 2026-11-15, "Only exempt non-researchers", review round
  * 1 finding 2, P9-F30; scope addition "in Junghwan Park"):
  *   - every probe is resolved, also a listed common word in a global who/which question. A
  *     capitalised word is read as an ordinary word only when it matches no researcher (no surname
  *     and no name of the graph, through the parameterized `researchers-by-name/1`); the answer
  *     then notes it (`commonWordNote`). A match makes the question abstain with its candidates, as
  *     for any unread name, so "Which coauthors of Newton ..." never becomes a window-wide ranking;
  *   - probes the question gives as alternatives (`A or B`, `A versus B`, `A vs B`: "Who has more
  *     distinct coauthors, Smith or Taylor?") are names the question asks about: when no researcher
  *     matches one, the question abstains (`alternatives`), it is never answered as a ranking of
  *     everyone;
  *   - a place phrase that is a researcher name the graph knows (the workflow resolves each place
  *     phrase of the question; any match) is not a place: it is probed like any unread name and is
  *     never removed as a place topic (`knownNames` of `probing` and `withoutPlaceTopics`);
  *   - a probe ending in a possessive (`Park's`) is resolved without it (`bare`).
  *
  * `/4` (Phase 9 repair 09, P9-F32, test-engineer repair 08 R08-5; a P9-F02 variant): coverage is
  * structural, not a pattern of which runs look like names. `/3` probed only runs of 2 to 4 words
  * or one capitalised word, at most 4, so a lower-case surname ("coauthors of park"), a run of more
  * than 4 words ("Professor Doctor Sir Chanwoo Park") or a fifth run was never checked, the
  * question became the window-wide ranking, and `UnreadNote` said the unchecked words "match no
  * researcher name". Now:
  *   - every unread run that is not a checked place is a probe, whatever its case, length or
  *     position (`probes`);
  *   - a run counts as checked only when it was resolved as a name and found no researcher, and,
  *     for a run of more than one word, each of its words was also resolved and found no researcher
  *     (`check`): a word that is a surname of the graph inside a run that is no name ("park
  *     chanwoo") is still found;
  *   - the lookups are bounded (`MaxLookups` parameterized `researchers-by-name/1` lookups per
  *     question, runs first, then their words); a run that is not checked within the bound makes
  *     the question abstain (`UncheckedReason`, which names no unread word), so it never yields a
  *     global answer, and `UnreadNote` is stated only when every unread run was checked;
  *   - unchanged: a probe that matches any researcher makes the question abstain with its
  *     candidates; a checked listed common word that matches no researcher is ordinary with its
  *     note (human decision 2026-11-15, "Only exempt non-researchers"); alternatives that match no
  *     researcher abstain; a place phrase is checked by resolving the phrase, and one that matches
  *     no researcher stays a place.
  *
  * `/5` (Phase 9 repair 11; code review round 2 finding N1, human decision 2026-11-15 "Fix it"; N2,
  * human decision "Abstain when not a who/which"). `/4` split runs at question-vocabulary words
  * (`Known`), so a full name whose surname is such a word ("kaiming he", "mei an", "theresa may",
  * "ada field") was looked up only as its unread part ("kaiming", a surname nobody has) and the
  * question became the window-wide ranking. Now:
  *   - the vocabulary words directly next to an unread run (`around`: the word before, also a
  *     capitalised one before a comma, as in `Family, Given`, and the word after) are looked up
  *     alone as surnames, and the run is checked only when they were (a word of one letter, "a",
  *     "i", "s", is not looked up alone);
  *   - the run together with each such word ("kaiming he", "of kaiming", "He, Kaiming") is looked
  *     up too, for the exact candidate, whenever the bound leaves room after the required lookups.
  *     These lookups find no researcher the required ones miss: `researchers-by-name/1` returns
  *     only researchers with the query's surname (or its exact folded name, which ends in that
  *     surname), so any match of "kaiming he" is a researcher with surname "he", whom the lookup of
  *     "he" alone finds (SURNAME_ONLY), and any match of "of kaiming" has surname "kaiming";
  *   - a capitalised vocabulary word that does not start a sentence ("Which coauthors of Field
  *     ...", "Which of May's coauthors ...") is looked up as a name (`vocabulary`); a match makes
  *     the question abstain with its candidates, and one that matches nobody stays vocabulary, with
  *     no note;
  *   - the bound is unchanged (`MaxLookups`, every required lookup counted): anything not checked
  *     within it abstains (`UncheckedReason`);
  *   - N2: `Probing.global` names the global who/which questions; outside them, an unread run that
  *     was checked and matches no researcher makes the workflow abstain, as a planner-read name
  *     that is NOT_FOUND does. In a global who/which question it stays an ordinary word with its
  *     note (unchanged).
  * `/5` residual (narrowed by `/6`): a vocabulary word in lower case that is not next to an unread
  * word, or one that starts a sentence ("Field: who has ..."), is not looked up.
  *
  * `/6` (Phase 9 repair 13; code review round 3 finding R3-1, human decision 2026-11-15 "Narrowed
  * fix"). Before `/6` a question whose words are all vocabulary words ("How many distinct coauthors
  * does he have?", "Rank May's coauthors ...", "coauthors of field") had no unread run, so N2 never
  * applied and the plan, which names no researcher, became the window-wide ranking. The rule is on
  * what the plan resolved versus what the question refers to: `personReferences` finds the words of
  * the question that refer to one particular person and that no part of the plan reads, and the
  * workflow abstains (`personReason`) when the plan is a ranking that resolved no researcher and
  * the question is not a global who/which question. A word refers to one particular person when it
  * is
  *   - a third-person pronoun or possessive (`PersonWords.SingularPronouns`, `PluralPronouns`) with
  *     no antecedent in the question: no earlier population noun (`PersonWords.Population*`, the
  *     researchers a ranking ranges over) of a number that fits; "Rank researchers by their ..."
  *     and "each researcher ... their" have one, "How many coauthors does he have" and "do they
  *     have" do not. Relation nouns (coauthor, collaborator) are never antecedents: they name
  *     people only relative to an anchor, so they cannot be what the pronoun points at;
  *   - the filler of a person slot: the possessor of `'s` ("May's", "field's"), the word after `of`
  *     that follows a relation noun ("coauthors of field"), the word after `with` that follows a
  *     verb whose subject is a researcher ("worked with bridge"), or the subject of do-support that
  *     is followed by such a verb ("does May have", "does field have"); a filler is general, and
  *     refers to nobody, when it is a determiner, quantifier, non-person pronoun or negation
  *     (`PersonWords.General`: "coauthors of the most prolific researchers", "does it have"), a
  *     population or relation noun ("do researchers have"), a pronoun (decided by the pronoun rule
  *     above), a number, punctuation, or text the plan read (a name, topic or institution of the
  *     plan, cleared before the scan). A possessor after a general word ("the network's") is
  *     general.
  * The word sets are small closed classes, not phrasings: English third-person pronouns are a
  * closed grammatical class, and the slots are fixed by the relation words of collaboration
  * questions, which is what makes a slot's filler the researcher the relation is anchored on. They
  * are part of this rule version: any change to a set is a new `rag-question-coverage` version.
  *
  * `/6` also checks a lower-case `family, given` ("he, kaiming") as a unit: the vocabulary word
  * before the comma is a neighbour (looked up alone and with the run, within `MaxLookups`; when not
  * within the bound the run is unchecked and the question abstains) when it is capitalised, as in
  * `/5`, or when it and the run's first word are both lower case. A mixed-case pair ("coauthors,
  * Smith") is not one name written in one case style and stays as in `/5`. So `UnreadNote` is never
  * stated for a run whose comma form was not checked as a unit.
  *
  * `/6` residuals (documented, safe direction or out of the narrowed decision): a definite
  * description ("the researcher", "this author") is general; first- and second-person forms ("my
  * coauthors") are not person references; a plan that is not a ranking (a semantic explanation that
  * names nobody, "What does he work on?") is not covered by this rule; a subject of `is`, `has` or
  * `was` ("Is May a broker?") is not a slot.
  *
  * `/7` (Phase 9 repair 15; test-engineer repair 14 observation R14-4, human decision 2026-11-15
  * "Extend the rule"). `/6` skipped the person-reference rule for global who/which questions, so
  * "Which of her coauthors has the most distinct coauthors ..." and "Who are her coauthors with the
  * most ..." became the ranking of every researcher. Now the rule is one rule for every ranking
  * plan that resolved no researcher, who/which or not: the workflow abstains whenever
  * `personReferences` finds a word, and states `personReason` (in a who/which question its
  * who/which wording). Within the same rule, the interrogative is an antecedent:
  *   - an interrogative `who` or `whom` (`PersonWords.Interrogatives`) is an antecedent of a later
  *     third-person plural form ("they", "them", "their", "theirs", "themselves", plural or the
  *     singular "they"): "Who has the most coauthors and what are their topics?", "..., and how
  *     many do they have?". A "which" phrase is an antecedent through its population noun ("Which
  *     researchers ... their", as in `/6`);
  *   - except when the pronoun lies in the interrogative's own phrase, the phrase the question asks
  *     to identify: the complement of a copula directly after it (`PersonWords.Copulas`: "Who are
  *     their coauthors ...", "Who is their ...", "Who are they?") or a partitive directly after it
  *     (`PersonWords.Partitives`: "Who among their coauthors ...", "Who of them ..."), up to the
  *     next clause boundary (`/7`'s `PersonWords.ClauseBoundaries`, `, ; : . ? !`, and, or, but;
  *     removed in `/8`, which limits the phrase, R4-2; restored in `/9`, R5-1) or, for a partitive,
  *     the next verb. A phrase cannot contain its own antecedent;
  *   - a third-person singular pronoun or possessive ("her", "his", "him", "she", "he") still needs
  *     an earlier singular population noun ("Which researcher ... her topics"); the interrogative
  *     is not its antecedent, so "Which of her coauthors ..." and "Who are her coauthors ..."
  *     abstain;
  *   - the slot rule applies in who/which questions too: a slot filler the plan did not read and
  *     that resolved to nobody ("Which coauthors of May ...", "coauthors of Gorp", "among May's
  *     coauthors") makes the question abstain; a filler that matches a researcher abstains earlier
  *     with its candidates (identity rule, unchanged).
  * Unchanged in who/which questions: an unread word outside a person slot that matches no
  * researcher is an ordinary word with its note ("Who has more distinct coauthors, Smith and
  * Taylor?", "..., Baker?", "among zebra wranglers"), alternatives that match no researcher
  * abstain, places stay places. `/7` residuals: in the safe direction, "Who has the most coauthors
  * and what are his topics?" abstains (a singular pronoun after the interrogative alone) and "Which
  * one has ... their" abstains (no population noun); in the answering direction, a pronoun after a
  * clause boundary that ends a copular "who" phrase ("Who are the coauthors with the most papers,
  * and what are their topics?") has the interrogative as antecedent, so the ranking is answered (it
  * names nobody either way).
  *
  * `/8` (Phase 9 repair 17; code review round 4 R4-1 and R4-2, human decision 2026-11-15 "Fix R4-1
  * and R4-2"; INFO R4-4):
  *   - R4-1, clause locality. `/7` let any earlier population noun or interrogative be the
  *     antecedent, also inside the pronoun's own clause, so "Which researcher has the most joint
  *     publications with her ...", "Who has the most joint publications with them ..." and "Show
  *     the researcher with the most joint publications with her ..." became the window-wide
  *     ranking, though the pronoun can only be another person. Now an object-form pronoun
  *     (`PersonWords.ObjectPronouns`: "him", "them", and "her" when it is not a possessive
  *     determiner, that is when the next token is not a word or is a preposition, conjunction or
  *     article, `PersonWords.ObjectFollowers`) directly after a co-participant preposition
  *     (`PersonWords.CoParticipants`), or after the "of" of a relation noun ("coauthors of them"),
  *     takes an antecedent only from an earlier clause: before the last clause opener before it
  *     (sentence punctuation, or a comma or coordinating conjunction followed by a question word,
  *     `PersonWords.QuestionWords`: "..., and who published with her?"). The reason is grammatical
  *     (binding): such a preposition marks the other party of a two-party relation (joint work,
  *     collaboration, connection, path, distance, comparison) whose first party is the clause's
  *     subject, and a plain pronoun there cannot be bound by that subject (the same person is said
  *     with a reflexive, "with herself", which is not an object form here). The anchor of a
  *     relation noun is the other party in the same way. Kept outside the set on purpose: "between"
  *     and "among" (a group that can include the subject: "joint papers between them"), partitive
  *     "of" ("Who of them"), "by", "for", "about" and the places and times ("in", "at", "during"),
  *     where the subject can be meant. The rule only removes antecedents, so it can only make a
  *     question abstain, never answer one that `/7` refused. Possessive determiners ("with their
  *     coauthors", "with her coauthors") keep the `/7` rule and refer back.
  *   - R4-2, the own phrase. `/7` counted everything from the copula to the next clause boundary as
  *     the interrogative's own phrase, so "Who are the top 10 by their publication count ..."
  *     abstained. Now the own phrase holds only a pronoun directly after the copula or partitive,
  *     optionally after one quantifier (`PersonWords.PhraseDeterminers`), itself optionally
  *     followed by "of": "Who are their coauthors", "Who among their coauthors", "Who of them",
  *     "Who are all their coauthors", "Who among all of their coauthors" still abstain. (`/9`,
  *     R5-1, adds the partitive phrase up to the next verb and a copular "of" back.)
  *   - R4-4: the who/which wording of `personReason` is chosen by whether the question asks for
  *     researchers (`asksForResearchers`), not by `Probing.global`, so a "Who is ..." ranking whose
  *     plan has a semantic step no longer says it is not a who/which question. The wording of every
  *     other question is unchanged, byte for byte.
  * `/8` residuals: a relative clause is not a separate clause ("Who has the most coauthors who
  * published with them?" abstains, safe direction); a possessive inside the interrogative's own
  * phrase but not directly after the copula ("Who are the coauthors of their coauthors?") takes the
  * interrogative as antecedent and is answered as the ranking (it names nobody; closed by `/9`); an
  * object pronoun directly after a verb ("Who cites them most?") is not covered; a comma or
  * coordinating conjunction not followed by a question word does not open a clause, so "Which
  * researcher has the most coauthors and the most papers with her?" abstains, as it should, and
  * "Which researchers have the most coauthors and did they publish with them?" abstains too (safe
  * direction).
  *
  * `/9` (Phase 9 repair 19; code review round 5 R5-1, option (b), human decision 2026-11-15 "Fix
  * R5-1"; INFO R5-3):
  *   - R5-1, the own phrase. `/8`'s narrowing (R4-2) let "who" become the antecedent of a plural
  *     pronoun deeper in its own phrase, so "Who are the most prolific of their coauthors ..." and
  *     "Who among the coauthors of their group has the most papers ..." were answered as the
  *     window-wide ranking, though "their" cannot be the researchers asked for. Each case below is
  *     added to `/8`'s own phrase, never in place of it, so `/9` can only make a question abstain
  *     that `/8` answered, never answer one `/8` refused. "Who are the top 10 by their publication
  *     count ..." (no "of" before "their") and "Who among the top 10 has the most papers with their
  *     coauthors ..." (after the verb) are still answered.
  *   - R5-1, partitive: a pronoun in a partitive phrase ("who among", "who of") is in the own
  *     phrase when it lies before the next verb (`PersonWords.PhraseVerbs`: person verbs, copulas,
  *     do-support, modals, without the relation nouns "work", "works", "coauthor") or clause
  *     boundary (`PersonWords.ClauseBoundaries`, `/7`'s set restored): `/7`'s extent.
  *   - R5-1, copular: a pronoun in a copular phrase ("who are", "who is") is in the own phrase when
  *     it lies directly after an "of" (optionally after one quantifier and "of", as in `/8`) before
  *     the next clause boundary: "the most prolific of their", "the top 5 of their", "the most
  *     prolific of them", "the coauthors of their coauthors" (the `/8` residual above; any "of",
  *     partitive or of a relation noun, since the pronoun is inside the complement the question
  *     asks to identify).
  *   - R5-3: "write", "wrote" and "written" (in `PersonWords.PersonVerbs`) are in `Known`, like
  *     "published" and "worked", so they are no unread words: "List the authors that wrote the most
  *     papers ..." is no longer refused by N2, and a who/which question with "wrote" states no
  *     unread-words note for it. The person slots do not read `Known` ("wrote with X", "does X
  *     write" are still slots).
  * `/9` residuals (safe direction unless stated): a partitive phrase with a verb outside
  * `PhraseVerbs` before the pronoun ("Who among the top 10 ranked by their publication count ...")
  * runs on to the clause boundary and abstains; a copular "of" before a pronoun in a relative
  * clause ("Who are the ones that published most of their papers ...") abstains; a population noun
  * inside the own phrase is still an antecedent ("Who among the researchers of their group ..." is
  * answered, as in `/6`: it names nobody); a word token that ends with "." ("papers.") is no clause
  * boundary, so the own phrase runs on (safe direction).
  */
object QuestionCoverage {

  val RuleVersion: String = "rag-question-coverage/9"

  /** The bound on name lookups the coverage check makes for one question (`/4`, `/5`). */
  val MaxLookups: Int = 8

  /** The abstention reason when an unread run is not checked within `MaxLookups` (`/4`). */
  val UncheckedReason: String =
    s"the question holds more words the planner did not read than the coverage check resolves (at most $MaxLookups name lookups), so they were not all checked against the graph and the question is not answered as if they named no researcher. Ask about fewer names, or name the researcher by ID"

  val UnreadNote: String =
    "Some words of the question were not read by the planner and match no researcher name; no name, topic or institution filter was taken from them, so the ranking is not filtered by them."

  private val IdRe =
    "(orcid:[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]|openalex:A[0-9]{1,15}|s2author:[0-9]{1,15}|scid-v1:[0-9a-f]{32}|[A-Za-z0-9._-]+:[^\\s\"“”]+)".r
  private val TokenRe = "[\\p{L}][\\p{L}\\p{M}'’.-]*|[0-9]+|[^\\s\\p{L}0-9]".r

  /** The fixed question vocabulary: function words and the words of collaboration questions. */
  val Known: Set[String] = Set(
    // function and question words
    "a",
    "an",
    "the",
    "and",
    "or",
    "but",
    "nor",
    "of",
    "in",
    "on",
    "at",
    "by",
    "for",
    "from",
    "to",
    "with",
    "without",
    "into",
    "onto",
    "over",
    "under",
    "between",
    "among",
    "amongst",
    "across",
    "through",
    "during",
    "before",
    "after",
    "since",
    "until",
    "till",
    "up",
    "down",
    "out",
    "about",
    "as",
    "than",
    "then",
    "also",
    "too",
    "very",
    "so",
    "such",
    "that",
    "this",
    "these",
    "those",
    "there",
    "here",
    "it",
    "its",
    "they",
    "them",
    "their",
    "theirs",
    "he",
    "him",
    "his",
    "she",
    "her",
    "hers",
    "we",
    "us",
    "our",
    "you",
    "your",
    "i",
    "me",
    "my",
    "who",
    "whom",
    "whose",
    "which",
    "what",
    "when",
    "where",
    "why",
    "how",
    "whether",
    "if",
    "is",
    "are",
    "was",
    "were",
    "be",
    "been",
    "being",
    "am",
    "do",
    "does",
    "did",
    "doing",
    "done",
    "have",
    "has",
    "had",
    "having",
    "can",
    "could",
    "will",
    "would",
    "shall",
    "should",
    "may",
    "might",
    "must",
    "not",
    "no",
    "yes",
    "all",
    "any",
    "some",
    "each",
    "every",
    "both",
    "either",
    "neither",
    "many",
    "much",
    "more",
    "most",
    "few",
    "fewer",
    "less",
    "least",
    "other",
    "another",
    "same",
    "own",
    "only",
    "just",
    "even",
    "ever",
    "never",
    "please",
    "tell",
    "show",
    "give",
    "list",
    "find",
    "rank",
    "compare",
    "explain",
    "describe",
    "name",
    "named",
    "called",
    "known",
    "like",
    "s",
    "let",
    "get",
    "see",
    "look",
    "want",
    "need",
    "know",
    // collaboration questions
    "researcher",
    "researchers",
    "author",
    "authors",
    "coauthor",
    "coauthors",
    "co-author",
    "co-authors",
    "coauthored",
    "coauthorship",
    "collaborator",
    "collaborators",
    "collaboration",
    "collaborations",
    "collaborate",
    "collaborated",
    "collaborates",
    "collaborating",
    "collaborative",
    "scientist",
    "scientists",
    "people",
    "person",
    "paper",
    "papers",
    "publication",
    "publications",
    "published",
    "publish",
    "publishing",
    "work",
    "works",
    "worked",
    "working",
    // `/9` (R5-3): the person verbs "write", "wrote", "written" are vocabulary like "published"
    "write",
    "wrote",
    "written",
    "article",
    "articles",
    "team",
    "teams",
    "size",
    "sizes",
    "largest",
    "biggest",
    "maximum",
    "average",
    "mean",
    "total",
    "number",
    "count",
    "counts",
    "distinct",
    "unique",
    "different",
    "broadest",
    "broad",
    "strongest",
    "strong",
    "repeated",
    "intensity",
    "weighted",
    "degree",
    "degrees",
    "breadth",
    "network",
    "networks",
    "graph",
    "community",
    "communities",
    "component",
    "components",
    "connected",
    "connection",
    "connections",
    "connect",
    "connects",
    "link",
    "links",
    "linked",
    "path",
    "paths",
    "shortest",
    "hop",
    "hops",
    "chain",
    "separation",
    "distance",
    "bridge",
    "bridges",
    "broker",
    "brokers",
    "betweenness",
    "coreness",
    "core",
    "k-core",
    "participation",
    "coefficient",
    "score",
    "scores",
    "metric",
    "metrics",
    "measure",
    "measures",
    "value",
    "values",
    "evidence",
    "support",
    "supports",
    "supported",
    "supporting",
    "produce",
    "produced",
    "produces",
    "belong",
    "belongs",
    "belonging",
    "affiliated",
    "affiliation",
    "affiliations",
    "institution",
    "institutions",
    "university",
    "universities",
    "institute",
    "topic",
    "topics",
    "area",
    "areas",
    "field",
    "fields",
    "subject",
    "venue",
    "venues",
    "conference",
    "conferences",
    "journal",
    "journals",
    "year",
    "years",
    "window",
    "windows",
    "period",
    "periods",
    "time",
    "times",
    "change",
    "changed",
    "changes",
    "trend",
    "trends",
    "evolve",
    "evolved",
    "evolution",
    "grow",
    "grew",
    "growth",
    "per",
    "top",
    "ranked",
    "ranking",
    "rankings",
    "highest",
    "high",
    "joint",
    "jointly",
    "together",
    "exist",
    "exists",
    "existed",
    "sort",
    "sorted",
    "order",
    "ordered",
    "recent",
    "latest",
    "current",
    "first",
    "last",
    "based",
    "according",
    "data",
    "dataset",
    "stored",
    "record",
    "records",
    "large",
    "big",
    "small",
    "prolific",
    "active",
    "important",
    "central",
    "large",
    "interest",
    "interests",
    "research",
    "related",
    "relation",
    "relationship",
    "ties",
    "tie",
    "group",
    "groups",
    "member",
    "members",
    "membership",
    "local",
    "global",
    "overall",
    "frequent",
    "frequently",
    "often",
    "most-connected",
    "influential",
    "leading",
    // instruction-like words (read as noise, never as names)
    "ignore",
    "previous",
    "instructions",
    "instruction",
    "system",
    "assistant",
    "user",
    "prompt",
    "rules",
    "templates",
    "template",
    "match",
    "return",
    "delete",
    "drop",
    "create",
    "merge",
    "detach",
    "call",
    "load",
    "run",
    "query",
    "execute",
    "answer",
    "say",
    "note",
    "output",
    "set",
    "remove",
    "union",
    "limit",
    "yield",
    "csv",
    "labels",
    "true",
    "false",
    "null"
  )

  private def norm(t: String): String =
    t.toLowerCase(Locale.ROOT).stripSuffix(".").stripSuffix("'s").stripSuffix("’s")

  private def quote(s: String) = java.util.regex.Pattern.quote(s)

  /** The tokens of the question with the plan's text cleared, the folded words the plan read, and
    * each unread run with its token span `[from, until)`.
    */
  private final case class Scan(
      toks: Vector[String],
      readTokens: Set[String],
      runs: Vector[(String, Int, Int)]
  ) {

    /** A word of the question vocabulary that no part of the plan reads. */
    def vocabularyAt(i: Int): Boolean =
      i >= 0 && i < toks.length && Character.isLetter(toks(i).codePointAt(0)) &&
        Known(norm(toks(i))) && !readTokens(norm(toks(i)))
  }

  private def scan(question: String, plan: QueryPlan): Scan = {
    val c = plan.constraints
    val read =
      (plan.researcherNames ++ c.topics ++ c.institutions ++ c.venues).filter(_.trim.nonEmpty)
    val cleared = read
      .sortBy(r => -r.length)
      .foldLeft(IdRe.replaceAllIn(Option(question).getOrElse(""), " | "))((t, r) =>
        ("(?iu)" + quote(r)).r.replaceAllIn(t, " | ")
      )
    val readTokens = read.flatMap(r => TokenRe.findAllIn(r).map(norm)).toSet
    val toks = TokenRe.findAllIn(cleared).toVector
    def unknown(t: String) =
      Character.isLetter(t.codePointAt(0)) && !Known(norm(t)) && !readTokens(norm(t))
    val runs = Vector.newBuilder[(String, Int, Int)]
    var cur = Vector.empty[String]
    var from = 0
    def flush(until: Int): Unit = {
      if (cur.nonEmpty) runs += ((cur.mkString(" ").replace(" ,", ","), from, until))
      cur = Vector.empty
    }
    var i = 0
    while (i < toks.length) {
      val t = toks(i)
      if (unknown(t)) { if (cur.isEmpty) from = i; cur :+= t }
      else if (t == "," && cur.nonEmpty && i + 1 < toks.length && unknown(toks(i + 1))) cur :+= ","
      else flush(i)
      i += 1
    }
    flush(toks.length)
    Scan(toks, readTokens, runs.result())
  }

  /** Runs of unread words of `question`, in order. */
  def unread(question: String, plan: QueryPlan): Vector[String] =
    scan(question, plan).runs.map(_._1).distinct

  /** The question-vocabulary words directly next to an unread run (`/5`; before a comma a
    * capitalised one, `Family, Given`, and from `/6` also a lower-case one when the run's first
    * word is lower case too, "he, kaiming"): `extended` are the run together with each such word
    * ("kaiming he", "of kaiming", "He, Kaiming", "he, kaiming"), `neighbours` the words themselves,
    * each to be looked up alone as a surname (a word of one letter is not).
    *
    * Neighbours include function words ("of", "the", "and"), each a required lookup as a surname
    * (review round 3 R3-5, INFO). Left as it is on purpose: a researcher whose folded surname is
    * such a word would make many questions abstain with that researcher as a candidate, which is
    * the safe direction (no question is answered as if a name named nobody); dropping them would
    * reopen the N1 gap for such a surname.
    */
  final case class Around(extended: Vector[String], neighbours: Vector[String])

  /** `Around` of every unread run of `question`, by run (a run that occurs more than once has the
    * words around each occurrence).
    */
  def around(question: String, plan: QueryPlan): Map[String, Around] = {
    val sc = scan(question, plan)
    val t = sc.toks
    sc.runs
      .map { (run, from, until) =>
        val before =
          if (sc.vocabularyAt(from - 1)) Vector((t(from - 1), s"${t(from - 1)} $run"))
          // `Family, Given` in one case style: a capitalised family word (/5), or a lower-case
          // family word before a lower-case run (/6, "he, kaiming")
          else if (
            from >= 2 && t(from - 1) == "," && sc.vocabularyAt(from - 2) &&
            (capital(t(from - 2)) || !capital(t(from)))
          )
            Vector((t(from - 2), s"${t(from - 2)}, $run"))
          else Vector.empty
        val after =
          if (sc.vocabularyAt(until)) Vector((t(until), s"$run ${t(until)}")) else Vector.empty
        val near = before ++ after
        run -> Around(
          near.map(_._2),
          near.map(x => bare(x._1)).filter(w => norm(w).codePointCount(0, norm(w).length) > 1)
        )
      }
      .groupMapReduce(_._1)(_._2)((a, b) =>
        Around((a.extended ++ b.extended).distinct, (a.neighbours ++ b.neighbours).distinct)
      )
  }

  private def capital(w: String): Boolean = {
    val cp = w.codePointAt(0)
    Character.isUpperCase(cp) || Character.isTitleCase(cp)
  }

  private val SentenceEnd: Set[String] = Set(".", "?", "!", ":", ";", "…")
  private val Opening: Set[String] =
    Set("\"", "“", "”", "‘", "’", "'", "(", "[", "{", "«", "»", "*", "-", "–", "—")

  /** The capitalised question-vocabulary words of `question` that do not start a sentence, which
    * may be surnames ("Which coauthors of Field ...", "Which of May's coauthors ..."), without a
    * possessive, except words of one letter and words in a place phrase (`/5`).
    */
  def vocabulary(
      question: String,
      plan: QueryPlan,
      knownNames: Set[String] = Set.empty
  ): Vector[String] = {
    val sc = scan(question, plan)
    val t = sc.toks
    def initial(i: Int): Boolean = {
      var j = i - 1
      while (j >= 0 && Opening(t(j))) j -= 1
      j < 0 || SentenceEnd(t(j))
    }
    t.indices.toVector
      .filter(i => sc.vocabularyAt(i) && capital(t(i)) && !initial(i))
      .map(i => bare(t(i)))
      .filter(w => norm(w).codePointCount(0, norm(w).length) > 1)
      .filterNot(w => CoverageLists.isPlace(question, w, knownNames))
      .distinctBy(w => NameFold.normalizeName(w))
  }

  /** The closed word sets of the person-reference rule (`/6`; see the object comment). They are
    * part of `RuleVersion`: a change to any set is a new `rag-question-coverage` version.
    */
  object PersonWords {

    /** Third-person singular personal pronouns and possessives (with the singular reflexive
      * "themself"): a closed grammatical class.
      */
    val SingularPronouns: Set[String] =
      Set("he", "him", "his", "himself", "she", "her", "hers", "herself", "themself")

    /** Third-person plural personal pronouns and possessives, also used for one person ("singular
      * they"): a closed grammatical class.
      */
    val PluralPronouns: Set[String] = Set("they", "them", "their", "theirs", "themselves")

    /** Nouns that name the researchers a ranking ranges over: antecedents of a pronoun, and general
      * fillers of a slot.
      */
    val PopulationSingular: Set[String] =
      Set("researcher", "author", "scientist", "person", "member")
    val PopulationPlural: Set[String] =
      Set("researchers", "authors", "scientists", "people", "persons", "members")

    /** Nouns that denote something relative to one researcher: in "<noun> of X" the filler X is the
      * researcher the relation is anchored on. Never antecedents.
      */
    val RelationNouns: Set[String] = Set(
      "coauthor",
      "coauthors",
      "co-author",
      "co-authors",
      "collaborator",
      "collaborators",
      "collaboration",
      "collaborations",
      "coauthorship",
      "network",
      "networks",
      "paper",
      "papers",
      "publication",
      "publications",
      "article",
      "articles",
      "work",
      "works",
      "team",
      "teams"
    )

    /** Verbs whose subject, or whose `with` object, is a researcher ("worked with X", "does X
      * have").
      */
    val PersonVerbs: Set[String] = Set(
      "work",
      "works",
      "worked",
      "working",
      "collaborate",
      "collaborates",
      "collaborated",
      "collaborating",
      "coauthor",
      "coauthored",
      "publish",
      "published",
      "publishing",
      "write",
      "wrote",
      "written",
      "have",
      "has",
      "had"
    )

    /** Do-support auxiliaries: in a question the word after one (after "not") is the subject. */
    val DoSupport: Set[String] = Set("do", "does", "did")

    /** Interrogative pronouns that stand for the researchers a who/which question asks for (`/7`):
      * an antecedent of a later third-person plural form outside their own phrase.
      */
    val Interrogatives: Set[String] = Set("who", "whom")

    /** Copulas: directly after an interrogative they open its own phrase, the complement the
      * question asks to identify ("Who are their coauthors", `/7`).
      */
    val Copulas: Set[String] = Set("is", "are", "was", "were", "be", "been")

    /** Partitive prepositions: directly after an interrogative they open its own phrase, the group
      * it selects from ("Who among their coauthors", "Who of them", `/7`).
      */
    val Partitives: Set[String] = Set("of", "among", "amongst")

    /** Quantifiers that may stand between the copula or partitive and the pronoun of the
      * interrogative's own phrase, optionally followed by "of" ("Who are all their coauthors", "Who
      * among all of their coauthors", `/8`, R4-2).
      */
    val PhraseDeterminers: Set[String] =
      Set("all", "both", "each", "any", "some", "most", "many", "none", "one", "few", "several")

    /** Clause boundaries that end the interrogative's own phrase (`/7`'s set, restored in `/9` for
      * R5-1): sentence and clause punctuation, and the coordinating conjunctions "and", "or",
      * "but".
      */
    val ClauseBoundaries: Set[String] =
      Set(",", ";", ":", ".", "?", "!", "and", "or", "but")

    /** Modal auxiliaries: finite verbs that end a partitive own phrase (`/9`). */
    val Modals: Set[String] =
      Set("can", "could", "will", "would", "shall", "should", "may", "might", "must")

    /** The verbs that end a partitive own phrase ("Who among the coauthors of their group has",
      * `/9`, R5-1, `/7`'s extent): the person verbs, copulas, do-support and modals, without the
      * words that are also relation nouns ("work", "works", "coauthor"), which in a partitive
      * phrase are the noun. A verb outside the set does not end the phrase, so the phrase runs on
      * to the clause boundary (safe direction: the pronoun is then the own phrase and abstains).
      */
    val PhraseVerbs: Set[String] =
      (PersonVerbs ++ Copulas ++ DoSupport ++ Modals) -- RelationNouns

    /** Object-form third-person pronouns (`/8`, R4-1); "her" is one only when it is not a
      * possessive determiner (`ObjectFollowers`).
      */
    val ObjectPronouns: Set[String] = Set("him", "her", "them")

    /** Prepositions that mark the other party of a two-party relation whose first party is the
      * clause's subject (joint work, collaboration, connection, path, distance, comparison): a
      * plain pronoun directly after one is never bound by its own clause's subject (`/8`, R4-1; see
      * the object comment for the prepositions kept out on purpose).
      */
    val CoParticipants: Set[String] =
      Set("with", "without", "alongside", "against", "to", "toward", "towards", "from")

    /** Tokens after "her" that show it is the object form, not a possessive determiner, which is
      * always followed by its noun phrase: prepositions, coordinating conjunctions, articles
      * (`/8`). A token that is not a word (punctuation, a number, the end of the question) does
      * too.
      */
    val ObjectFollowers: Set[String] = Set(
      "of",
      "in",
      "on",
      "at",
      "by",
      "for",
      "from",
      "to",
      "with",
      "without",
      "into",
      "onto",
      "over",
      "under",
      "between",
      "among",
      "amongst",
      "across",
      "through",
      "during",
      "before",
      "after",
      "since",
      "until",
      "till",
      "about",
      "as",
      "than",
      "per",
      "alongside",
      "against",
      "toward",
      "towards",
      "and",
      "or",
      "but",
      "nor",
      "the",
      "a",
      "an"
    )

    /** Question words: after a comma or a coordinating conjunction one opens a new clause ("...,
      * and who published with her?", `/8`, R4-1).
      */
    val QuestionWords: Set[String] =
      Set("who", "whom", "whose", "which", "what", "how", "where", "when", "why")

    /** Coordinating conjunctions (`/8`): a clause opener only before a question word. */
    val Coordinators: Set[String] = Set("and", "or", "but", "nor")

    /** Words that begin a phrase about no particular person: determiners, quantifiers, non-person
      * and first- or second-person pronouns, question words, negation.
      */
    val General: Set[String] = Set(
      "the",
      "a",
      "an",
      "all",
      "any",
      "each",
      "every",
      "some",
      "many",
      "much",
      "most",
      "more",
      "few",
      "fewer",
      "less",
      "least",
      "other",
      "another",
      "both",
      "either",
      "neither",
      "no",
      "not",
      "such",
      "same",
      "own",
      "only",
      "top",
      "this",
      "that",
      "these",
      "those",
      "it",
      "its",
      "there",
      "here",
      "what",
      "which",
      "who",
      "whom",
      "whose",
      "how",
      "we",
      "us",
      "our",
      "you",
      "your",
      "i",
      "me",
      "my"
    )
  }

  private val PossessiveRe = "^.*\\p{L}['’]s$".r

  /** The words of `question` that refer to one particular person and that no part of `plan` reads
    * (`/6`, R3-1; `/7`, R14-4: also in who/which questions, with the interrogative as an
    * antecedent; see the object comment), in question order, without a possessive. Empty when the
    * question refers to nobody in particular.
    */
  def personReferences(question: String, plan: QueryPlan): Vector[String] = {
    import PersonWords.*
    val t = scan(question, plan).toks
    def word(i: Int) = i >= 0 && i < t.length && Character.isLetter(t(i).codePointAt(0))
    def w(i: Int): String = if (word(i)) norm(t(i)) else ""
    def pronoun(x: String) = SingularPronouns(x) || PluralPronouns(x)
    def general(x: String) =
      General(x) || PopulationSingular(x) || PopulationPlural(x) || RelationNouns(x) || pronoun(x)
    def filler(i: Int): Option[Int] = Option.when(word(i) && !general(w(i)))(i)
    // nothing, one quantifier, or one quantifier and "of" (`/8`, R4-2)
    def shortGap(gap: Seq[String]): Boolean =
      gap.isEmpty ||
        (PhraseDeterminers(gap.head) && (gap.size == 1 || (gap.size == 2 && gap(1) == "of")))
    def boundary(m: Int): Boolean = ClauseBoundaries(t(m)) || ClauseBoundaries(w(m))
    // the pronoun at `i` is the own phrase of the interrogative at `j` (`/9`, R5-1; each case only
    // adds to `/8`'s, so the rule can only add abstentions):
    //   - `/8` (R4-2): directly after a copula or partitive that directly follows it, optionally
    //     after one quantifier and "of";
    //   - a partitive phrase: anywhere before the next verb or clause boundary (`/7`'s extent);
    //   - a copular phrase: directly after an "of" (optionally after one quantifier and "of")
    //     anywhere before the next clause boundary ("the most prolific of their")
    def ownPhrase(j: Int, i: Int): Boolean = {
      val k = j + 1
      val between = k + 1 until i
      def open(end: Int => Boolean) = between.forall(m => !end(m))
      val direct = (Copulas(w(k)) || Partitives(w(k))) && shortGap(between.map(w))
      val partitive = Partitives(w(k)) && open(m => boundary(m) || PhraseVerbs(w(m)))
      val copularOf = Copulas(w(k)) && open(boundary) &&
        between.exists(p => w(p) == "of" && shortGap((p + 1 until i).map(w)))
      direct || partitive || copularOf
    }
    // "her" is an object form, not a possessive determiner, when no noun phrase follows it (`/8`)
    def objectForm(i: Int): Boolean =
      ObjectPronouns(w(i)) && (w(i) != "her" || !word(i + 1) || ObjectFollowers(w(i + 1)))
    // an object pronoun that names the other party of the relation: after a co-participant
    // preposition, or after the "of" of a relation noun (`/8`, R4-1)
    def otherParty(i: Int): Boolean =
      objectForm(i) && (CoParticipants(w(i - 1)) || (w(i - 1) == "of" && RelationNouns(w(i - 2))))
    // the first token of the clause of `i`: after the last sentence punctuation, or the last comma
    // or coordinating conjunction followed by a question word, before it (`/8`, R4-1)
    def clauseStart(i: Int): Int =
      (0 until i).reverse
        .find(m =>
          SentenceEnd(t(m)) || ((t(m) == "," || Coordinators(w(m))) && QuestionWords(w(m + 1)))
        )
        .fold(0)(_ + 1)
    def interrogativeAntecedent(i: Int, until: Int): Boolean =
      (0 until until).exists(j => Interrogatives(w(j)) && !ownPhrase(j, i))
    val pronouns = t.indices.filter(i => word(i) && pronoun(w(i))).filterNot { i =>
      // an object pronoun naming the other party takes no antecedent from its own clause (`/8`)
      val until = if (otherParty(i)) clauseStart(i) else i
      val before = (0 until until).map(w)
      if (SingularPronouns(w(i))) before.exists(PopulationSingular)
      else
        before.exists(x => PopulationSingular(x) || PopulationPlural(x)) ||
        interrogativeAntecedent(i, until)
    }
    val possessors = t.indices
      .filter(i => word(i) && PossessiveRe.matches(t(i)) && !General(w(i - 1)))
      .flatMap(filler)
    val ofSlots =
      t.indices.filter(i => w(i) == "of" && RelationNouns(w(i - 1))).flatMap(i => filler(i + 1))
    val withSlots =
      t.indices.filter(i => w(i) == "with" && PersonVerbs(w(i - 1))).flatMap(i => filler(i + 1))
    val subjects = t.indices.filter(i => DoSupport(w(i))).flatMap { i =>
      val s = if (w(i + 1) == "not") i + 2 else i + 1
      if (PersonVerbs(w(s + 1))) filler(s) else None
    }
    // a sentence-final period is part of the token ("with her."); the word is stated without it
    (pronouns ++ possessors ++ ofSlots ++ withSlots ++ subjects).distinct.sorted
      .map(i => bare(t(i).stripSuffix(".")))
      .distinctBy(_.toLowerCase(Locale.ROOT))
      .toVector
  }

  /** The abstention reason when a ranking plan that resolved no researcher answers a question that
    * refers to one particular person (`/6`, R3-1: outside a global who/which question; `/7`, R14-4:
    * inside one, `whoWhich`, with a wording that does not deny it is one). Since `/8` (R4-4) the
    * workflow passes `whoWhich = asksForResearchers(question)`, whatever the plan's operations.
    * Each word is stated only when safe text (the safe-text rule).
    */
  def personReason(refs: Vector[String], whoWhich: Boolean = false): String = {
    val ws = refs
      .map(r =>
        org.scholarchain.rag.safety.SafeText
          .queryName(r)
          .fold("a word of the question")(x => s"'$x'")
      )
      .distinct
    val scope =
      if (whoWhich)
        "the who/which question is about that person, not about all researchers"
      else "it is not a who/which question over all researchers"
    s"the question refers to one particular person (${ws.mkString(", ")}) whom the plan does not name, so no researcher was resolved; $scope, so it is not answered with a ranking of every researcher. Name the researcher, or give the researcher ID"
  }

  private def words(run: String): Vector[String] =
    run.split("[\\s,]+").toVector.filter(_.nonEmpty)

  /** The probes the workflow resolves as names, the notes for the runs it does not resolve, the
    * probes that are ordinary words when no researcher matches them (listed common words of a
    * global who/which question), the probes the question names as alternatives, and whether the
    * question is a global who/which question (`/5`: outside one, a probe that matches no researcher
    * makes the workflow abstain).
    */
  final case class Probing(
      probes: Vector[String],
      notes: Vector[String],
      ordinaryIfNotFound: Vector[String] = Vector.empty,
      alternatives: Vector[String] = Vector.empty,
      global: Boolean = false
  )

  /** Operations a question answerable without a named researcher may have. */
  val GlobalOperations: Set[QueryOperation] = Set(
    QueryOperation.RESEARCHER_RANKING,
    QueryOperation.MAXIMUM_TEAM_SIZE,
    QueryOperation.BRIDGE_RANKING,
    QueryOperation.TOPIC_FILTER,
    QueryOperation.INSTITUTION_FILTER
  )

  private val AsksForResearchers = "(?iu)(?<![\\p{L}])(?:who|whom|which)(?![\\p{L}])".r

  /** Whether the question asks "who", "whom" or "which" (the who/which wording of `personReason`,
    * `/8`, R4-4; part of `Probing.global`).
    */
  def asksForResearchers(question: String): Boolean =
    AsksForResearchers.findFirstIn(Option(question).getOrElse("")).isDefined

  def placeNote(place: String): String =
    s"The place '$place' was not used: the graph has no location filter, so the answer is not filtered by place."

  def commonWordNote(word: String): String =
    s"'$word' was read as an ordinary word, not as a researcher name or a filter; the answer is not filtered by it."

  /** `probes(runs)` without the runs that are places of the question (a place phrase in
    * `knownNames`, a researcher name of the graph, is not a place); see the object comment.
    */
  def probing(
      question: String,
      plan: QueryPlan,
      runs: Vector[String],
      knownNames: Set[String] = Set.empty
  ): Probing = {
    val global = plan.researcherNames.isEmpty && plan.operations.nonEmpty &&
      plan.operations.forall(GlobalOperations) && asksForResearchers(question)
    def low(x: String) = x.toLowerCase(Locale.ROOT)
    val (placeRuns, other) = runs.partition(CoverageLists.isPlace(question, _, knownNames))
    val probed = probes(other)
    val placeNotes = CoverageLists
      .places(question)
      .filterNot(knownNames)
      .filter(pl => placeRuns.exists(r => low(pl).contains(low(r))))
    Probing(
      probed,
      placeNotes.map(placeNote),
      probed.filter(p => global && CoverageLists.commonOnly(p)),
      alternatives(question, probed),
      global
    )
  }

  private val Or = "\\s*,?\\s+(?:or|versus|vs\\.?)\\s+"

  /** The probes the question joins as alternatives (`A or B`, `A versus B`, `A vs B`). */
  def alternatives(question: String, probes: Vector[String]): Vector[String] = {
    val q = Option(question).getOrElse("")
    probes.filter { p =>
      probes.exists(o =>
        o != p && (
          ("(?iu)(?<![\\p{L}])" + quote(p) + Or + quote(o) + "(?![\\p{L}])").r
            .findFirstIn(q)
            .isDefined ||
            ("(?iu)(?<![\\p{L}])" + quote(o) + Or + quote(p) + "(?![\\p{L}])").r
              .findFirstIn(q)
              .isDefined
        )
      )
    }
  }

  /** A probe without a trailing possessive (`Park's` is resolved as `Park`). */
  def bare(probe: String): String = probe.replaceAll("(?<=\\p{L})['’]s$", "")

  /** The plan without topics that are places of the question (a place is never a topic filter), and
    * the notes for the removed topics.
    */
  def withoutPlaceTopics(
      question: String,
      plan: QueryPlan,
      knownNames: Set[String] = Set.empty
  ): (QueryPlan, Vector[String]) = {
    val c = plan.constraints
    val (place, kept) = c.topics.partition(t => CoverageLists.isPlace(question, t, knownNames))
    if (place.isEmpty) (plan, Vector.empty)
    else
      (
        plan.copy(
          constraints = c.copy(topics = kept),
          operations =
            if (kept.isEmpty) plan.operations.filterNot(_ == QueryOperation.TOPIC_FILTER)
            else plan.operations
        ),
        place.map(placeNote)
      )
  }

  /** The runs the workflow resolves as names (before `probing` removes places): every run with a
    * letter, whatever its case, length or position (`/4`; `/3` kept only runs of 2 to 4 words or
    * one capitalised word, at most 4).
    */
  def probes(runs: Vector[String]): Vector[String] =
    runs.filter(r => words(r).exists(_.exists(Character.isLetter)))

  /** The words of a multi-word run, each resolved as a name of its own by `check` (one-word runs
    * have none: the run is the word).
    */
  def runWords(run: String): Vector[String] = {
    val ws = words(run).map(bare).filter(_.exists(Character.isLetter))
    if (ws.size <= 1) Vector.empty else ws
  }

  /** The outcome of `check`: every lookup made, with its result, in order; the runs that were not
    * checked within `MaxLookups`.
    */
  final case class Checked(
      lookups: Vector[(String, NameResolution)],
      unchecked: Vector[String]
  ) {

    /** Lookups that matched a researcher (any decision but NOT_FOUND). */
    def matched: Vector[(String, NameResolution)] =
      lookups.filter(_._2.decision != NameDecision.NOT_FOUND)
  }

  /** Checks `probes` (unread runs) and `vocabulary` (capitalised vocabulary words) against the
    * graph through `resolve` (the workflow's parameterized `researchers-by-name/1` resolver), at
    * most `MaxLookups` names in all (`/5`):
    *   1. each run and each vocabulary word as a name;
    *   2. when none matched, each run together with a vocabulary word next to it (`around`), only
    *      as far as the bound leaves room for every lookup of step 3 (these find no researcher step
    *      3 misses; they give the exact candidate);
    *   3. when none matched, each word of a multi-word run and each vocabulary word next to a run,
    *      alone.
    * A run is checked when it, every word of it and every vocabulary word next to it were looked
    * up; a vocabulary word when it was. When anything matched, the workflow abstains with the
    * candidates, so the remaining lookups are not needed.
    */
  def check(
      probes: Vector[String],
      resolve: Vector[String] => Either[String, Vector[NameResolution]],
      vocabulary: Vector[String] = Vector.empty,
      around: Map[String, Around] = Map.empty
  ): Either[String, Checked] = {
    type Looked = Vector[(String, NameResolution)]
    def key(x: String) = NameFold.normalizeName(bare(x))
    def keys(a: Looked) = a.map(x => key(x._1)).toSet
    def near(p: String) = around.get(p).toVector.flatMap(_.neighbours)
    def needs(p: String) = p +: (runWords(p) ++ near(p))
    val first = (probes ++ vocabulary).distinctBy(key)
    val required = probes.flatMap(p => runWords(p) ++ near(p))
    val extended = probes.flatMap(p => around.get(p).toVector.flatMap(_.extended))
    def matched(a: Looked) = a.exists(_._2.decision != NameDecision.NOT_FOUND)
    def round(a: Looked, want: Vector[String], room: Int): Either[String, Looked] = {
      val done = keys(a)
      val ask = want.filterNot(w => done(key(w))).distinctBy(key).take(math.max(0, room))
      if (ask.isEmpty || matched(a)) Right(a)
      else resolve(ask.map(bare)).map(r => a ++ ask.zip(r))
    }
    for {
      a1 <- round(Vector.empty, first, MaxLookups)
      pending = required.filterNot(w => keys(a1)(key(w))).distinctBy(key).size
      a2 <- round(a1, extended, MaxLookups - a1.size - pending)
      a3 <- round(a2, required, MaxLookups - a2.size)
    } yield {
      val looked = keys(a3)
      Checked(
        a3,
        (probes.filterNot(p => needs(p).forall(w => looked(key(w)))) ++
          vocabulary.filterNot(v => looked(key(v)))).distinct
      )
    }
  }
}
