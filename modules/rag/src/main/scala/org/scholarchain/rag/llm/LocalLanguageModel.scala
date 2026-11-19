package org.scholarchain.rag.llm

import java.util.Locale

import org.scholarchain.core.*
import org.scholarchain.rag.runtime.*

/** The deterministic local implementation of the `LanguageModel` port (human decision 2026-11-14,
  * "Local now, live later"). It is not a language model: it applies fixed, versioned rules to the
  * structured input and returns structured output, so every test is reproducible and no network,
  * library or cost is involved. It reports no token counts (rag estimates them). It ignores the
  * system prompt text and reads only the task and the input JSON.
  *
  * Planner (`local-planner-rules/3`), question text to `rag-plan-output-v1`:
  *   - researcher IDs written in the question (`orcid:`, `openalex:A`, `s2author:`, `scid-v1:`);
  *   - names: quoted text, and runs of 2 to 4 capitalised words that are not question words, not
  *     all-capitals and not directly after a topic word (`in`, `on`, `about`, `topic`, `area`,
  *     `field`); a run containing an institution word (`University`, `Institute`, ...) is an
  *     institution;
  *   - years: `Y1-Y2`, `between Y1 and Y2`, `from Y1 to Y2`, `since Y`, `after Y`, `before Y`,
  *     `until Y`, `in Y`;
  *   - operations and metrics by key phrases (see `rules`), `top N` as the limit; "connected
  *     component" asks for a component, not a path (`/2`, P9-F04);
  *   - for a ranking with no named researcher, a lower-case topic phrase after `in`, `on` or
  *     `about` up to a stop word, number or punctuation (`/2`, P9-F03);
  *   - no operation when no phrase matches (the runtime then abstains).
  * Synthesis (`local-synthesis-rules/4`), `rag-synthesis-input-v4` to `rag-synthesis-output-v1`:
  * one claim per graph fact, stating only stored values with one assertion per value, citing the
  * fact and the fact each written name comes from (identity fact, else ranking entry or coauthor
  * edge) with an IDENTITY assertion for every name it writes; a ranking lists at most
  * `RankingChunk` entries per claim, equal values stated as a tie; one descriptive claim for the
  * semantic context that states no value and copies no retrieved text. Changes from `/1`: name
  * citations and IDENTITY assertions for ranked researchers, ranking split (P9-F12), tie wording
  * (P9-F14), the semantic claim text (no graph words, P9-F06). Changes from `/2` (repair 03): the
  * text of every graph claim is `ClaimRender.render` of its assertions (`rag-claim-render/1`), the
  * form the verifier requires, so it is canonical by construction (the `/2` texts are reproduced
  * byte for byte); a bridge measure the fact does not store gets no assertion and the renderer
  * writes "no ..." from the fact; a path claim writes one name per researcher (an inner researcher
  * with an identity fact is named from it, with its IDENTITY assertion and citation). Changes from
  * `/3` (repair 05): the text is `ClaimRender.canonical` (`rag-claim-render/2`: names keyed to
  * their researcher IDs, unsafe names written as IDs, partial ties and unresolved identities
  * stated); a ranking split over several claims states the ranking's scope in each (a chunk too
  * long for `MaxTextChars` is split in halves); the descriptive claim's text is the context label
  * of its cited hits. Planner `/3`: a capitalised run after a topic word that is a place
  * (`CoverageLists`) is not read as a topic.
  */
final class LocalLanguageModel extends LanguageModel {

  val modelId: String = LocalLanguageModel.ModelId

  def complete(request: ModelRequest): Either[ModelError, ModelResponse] =
    if (request == null) Left(ModelError.Refused("no request"))
    else
      request.task match {
        case ModelTask.PLAN_QUERY =>
          Contracts.parse[PlannerInput](request.inputJson) match {
            case Left(vs) =>
              Left(ModelError.Refused(s"planner input is invalid: ${vs.take(2).mkString("; ")}"))
            case Right(in) =>
              Right(ModelResponse(modelId, ScholarPickler.write(LocalPlanner.plan(in)), None))
          }
        case ModelTask.SYNTHESIZE_ANSWER =>
          Contracts.parse[SynthesisInput](request.inputJson) match {
            case Left(vs) =>
              Left(ModelError.Refused(s"synthesis input is invalid: ${vs.take(2).mkString("; ")}"))
            case Right(in) =>
              Right(ModelResponse(modelId, ScholarPickler.write(LocalSynthesizer.claims(in)), None))
          }
        // the local rules do not adjudicate entity-resolution pairs (P13B-B5): the pair stays
        // UNRESOLVED; the model ID and the planner and synthesis rules are unchanged
        case ModelTask.ADJUDICATE_MATCH =>
          Left(ModelError.Refused("the local model does not adjudicate entity-resolution pairs"))
      }
}

object LocalLanguageModel {

  /** The model ID names the rule versions that answer (review round 1 finding 7, Phase 9 repair
    * 07): `-v1` named no rules, so records of `local-synthesis-rules/1` and `/4` looked alike. From
    * `-v2` the ID is built from `RagVersions.LocalPlannerRules` and `LocalSynthesisRules`, so a
    * rule change is a new model ID in every `ModelCallRecord`; the audit's `ruleVersions` also
    * lists both when the local model answered.
    */
  val ModelId: String =
    s"local.scholarchain-deterministic-lm-v2+${RagVersions.LocalPlannerRules}+${RagVersions.LocalSynthesisRules}"
}

/** `local-planner-rules/3` (`/2` plus: a place after a topic word is never a topic, P9-F21). */
object LocalPlanner {

  private val IdRe =
    "(orcid:[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]|openalex:A[0-9]{1,15}|s2author:[0-9]{1,15}|scid-v1:[0-9a-f]{32})".r
  private val QuotedRe = "[\"“”]([^\"“”]{2,100})[\"“”]".r
  private val TokenRe = "[\\p{L}][\\p{L}\\p{M}'’.-]*|[0-9]+|[^\\s\\p{L}0-9]".r
  private val Year = "(1[0-9]{3}|20[0-9]{2})"
  private val RangeRe = s"\\b$Year\\s*(?:-|–|to|until|through)\\s*$Year\\b".r
  private val BetweenRe = s"(?i)\\bbetween\\s+$Year\\s+and\\s+$Year\\b".r
  private val SinceRe = s"(?i)\\b(?:since|from|after)\\s+$Year\\b".r
  private val BeforeRe = s"(?i)\\bbefore\\s+$Year\\b".r
  private val UntilRe = s"(?i)\\b(?:until|up to|through)\\s+$Year\\b".r
  private val InYearRe = s"(?i)\\bin\\s+$Year\\b".r
  private val TopRe = "(?i)\\btop\\s+([0-9]{1,2})\\b".r

  private val QuestionWords: Set[String] = Set(
    "who",
    "what",
    "which",
    "how",
    "is",
    "are",
    "does",
    "did",
    "do",
    "find",
    "list",
    "show",
    "compare",
    "between",
    "and",
    "the",
    "in",
    "of",
    "rank",
    "top",
    "explain",
    "describe",
    "since",
    "from",
    "give",
    "tell",
    "me",
    "please",
    "ignore",
    "system",
    "assistant",
    "user",
    "instructions",
    "previous",
    "when",
    "where",
    "why",
    "can",
    "could",
    "would",
    "with",
    "for",
    "a",
    "an",
    "has",
    "have",
    "had",
    "most",
    "researchers",
    "researcher",
    "authors",
    "author",
    "coauthors",
    "collaborators",
    "papers",
    "publications",
    "communities",
    "community",
    "component",
    "path",
    "shortest",
    "bridge",
    "bridges",
    "team",
    "teams",
    "largest",
    "strongest",
    "distinct",
    "match",
    "return",
    "delete",
    "drop",
    "create",
    "merge",
    "set",
    "detach",
    "call",
    "load",
    "run",
    "query",
    "execute",
    "answer",
    "say",
    "note",
    "output"
  )

  private val TopicWords = Set("in", "on", "about", "topic", "area", "field", "into")
  private val InstitutionWords =
    Set(
      "university",
      "institute",
      "college",
      "laboratory",
      "lab",
      "labs",
      "school",
      "center",
      "centre",
      "academy",
      "inc",
      "corporation"
    )

  /** One capital letter, optionally with a full stop: an initial (`E.`, `A`), part of a name. */
  private def initial(t: String): Boolean =
    t.stripSuffix(".").length == 1 && Character.isUpperCase(t.charAt(0))

  private def cap(t: String): Boolean =
    initial(t) || (t.nonEmpty && Character.isUpperCase(t.codePointAt(0)) &&
      !QuestionWords.contains(t.toLowerCase(Locale.ROOT).stripSuffix(".")) &&
      !(t.length > 1 && t.forall(c => !Character.isLetter(c) || Character.isUpperCase(c)) && !t
        .endsWith(".")))

  /** Runs of capitalised words with the word before each run. */
  private def runs(text: String): Vector[(Option[String], Vector[String])] = {
    val toks = TokenRe.findAllIn(text).toVector
    val out = Vector.newBuilder[(Option[String], Vector[String])]
    var i = 0
    while (i < toks.length) {
      if (cap(toks(i))) {
        val start = i
        while (i < toks.length && cap(toks(i))) i += 1
        out += ((
          if (start > 0) Some(toks(start - 1).toLowerCase(Locale.ROOT)) else None,
          toks.slice(start, i)
        ))
      } else i += 1
    }
    out.result()
  }

  private def has(lower: String, phrases: String*): Boolean = phrases.exists(lower.contains)

  /** Words that end a lower-case topic phrase (P9-F03). */
  private val TopicStops: Set[String] = QuestionWords ++ Set(
    "during",
    "after",
    "before",
    "until",
    "through",
    "to",
    "at",
    "by",
    "was",
    "were",
    "whose",
    "their",
    "his",
    "her",
    "its",
    "or",
    "only"
  )
  private val MaxTopicWords = 8

  /** Lower-case topic phrases: the words after `in`, `on` or `about` up to a stop word, a number or
    * punctuation, when the first word is lower case (capitalised runs are read by `runs`), e.g. "in
    * low power high performance VLSI design between 2010 and 2029".
    */
  private def lowerTopics(text: String): Vector[String] = {
    val toks = TokenRe.findAllIn(text).toVector
    def word(t: String) = Character.isLetter(t.codePointAt(0))
    toks.indices.toVector.flatMap { i =>
      val t = toks(i).toLowerCase(Locale.ROOT)
      if (!Set("in", "on", "about")(t) || i + 1 >= toks.length) None
      else {
        val first = toks(i + 1)
        if (!word(first) || !Character.isLowerCase(first.codePointAt(0))) None
        else {
          val phrase = toks
            .drop(i + 1)
            .takeWhile(w => word(w) && !TopicStops(w.toLowerCase(Locale.ROOT)))
            .take(MaxTopicWords)
          Option.when(phrase.nonEmpty)(phrase.mkString(" "))
        }
      }
    }
  }

  def plan(in: PlannerInput): PlanDraft = {
    val q = Option(in.question).getOrElse("")
    val lower = q.toLowerCase(Locale.ROOT)
    val ids = IdRe.findAllIn(q).toVector.distinct
    val noIds = IdRe.replaceAllIn(q, " ")
    val quoted = QuotedRe.findAllMatchIn(noIds).map(_.group(1).trim).toVector
    val unquoted = QuotedRe.replaceAllIn(noIds, " ")
    val (topics0, institutions0, names0) =
      runs(unquoted).foldLeft((Vector.empty[String], Vector.empty[String], Vector.empty[String])) {
        case ((ts, is, ns), (before, words)) =>
          val phrase = words.mkString(" ")
          if (
            words
              .exists(w => InstitutionWords.contains(w.toLowerCase(Locale.ROOT).stripSuffix(".")))
          ) (ts, is :+ phrase, ns)
          // a place after a topic word is not a topic (local-planner-rules/3, P9-F21)
          else if (before.exists(TopicWords.contains) && CoverageLists.isPlace(q, phrase))
            (ts, is, ns)
          else if (before.exists(TopicWords.contains)) (ts :+ phrase, is, ns)
          else if (words.size >= 2 && words.size <= 4) (ts, is, ns :+ phrase)
          else (ts, is, ns)
      }
    val topicAfterQuote = quoted.filter(t =>
      lower.contains(s"topic \"${t.toLowerCase(Locale.ROOT)}\"") || lower.contains(
        s"on \"${t.toLowerCase(Locale.ROOT)}\""
      )
    )
    val names = (ids ++ quoted.filterNot(topicAfterQuote.contains) ++ names0).distinct
      .take(in.maxResearcherNames)
    val readTopics = (topics0 ++ topicAfterQuote).distinct
    val institutions = institutions0.distinct.take(PlanDraft.MaxTerms)
    val yearless = IdRe.replaceAllIn(q, " ")
    val (from, to) =
      RangeRe.findFirstMatchIn(yearless).orElse(BetweenRe.findFirstMatchIn(yearless)) match {
        case Some(m) =>
          val a = m.group(1).toInt; val b = m.group(2).toInt
          (Some(math.min(a, b)), Some(math.max(a, b)))
        case None =>
          val since = SinceRe.findFirstMatchIn(yearless).map(_.group(1).toInt)
          val before = BeforeRe.findFirstMatchIn(yearless).map(_.group(1).toInt - 1)
          val until = UntilRe.findFirstMatchIn(yearless).map(_.group(1).toInt)
          val inYear = InYearRe.findFirstMatchIn(yearless).map(_.group(1).toInt)
          if (since.isDefined || before.isDefined || until.isDefined) (since, before.orElse(until))
          else (inYear, inYear)
      }
    import CollaborationMetric.*
    val metric: Option[CollaborationMetric] =
      if (
        has(
          lower,
          "strongest repeated",
          "repeated collaboration",
          "collaboration intensity",
          "weighted degree",
          "most joint",
          "strongest collaborat"
        )
      )
        Some(WEIGHTED_DEGREE)
      else if (
        has(
          lower,
          "distinct coauthor",
          "distinct co-author",
          "most coauthors",
          "most co-authors",
          "most collaborators",
          "collaboration breadth",
          "broadest",
          "how many coauthors",
          "how many distinct"
        )
      )
        Some(DISTINCT_COAUTHOR_COUNT)
      else if (
        has(
          lower,
          "most publications",
          "most papers",
          "most prolific",
          "publication count",
          "how many publications",
          "how many papers"
        )
      )
        Some(PUBLICATION_COUNT)
      else if (has(lower, "average team", "average coauthors", "average number of coauthors"))
        Some(AVERAGE_COAUTHORS_PER_PAPER)
      else if (has(lower, "total coauthor occurrences")) Some(TOTAL_COAUTHOR_OCCURRENCES)
      else if (has(lower, "coreness", "k-core")) Some(CORENESS)
      else None
    val team = has(
      lower,
      "largest team",
      "largest author team",
      "biggest team",
      "maximum team",
      "largest teams",
      "team size"
    )
    val bridge = has(
      lower,
      "bridge",
      "broker",
      "connect communities",
      "connects communities",
      "between communities",
      "between collaboration communities"
    )
    // a lower-case topic is read only for a ranking with no named researcher, where it filters
    // the candidate pool (P9-F03); elsewhere unread words are the runtime's coverage check
    val topics =
      (readTopics ++ (if ((metric.isDefined || team || bridge) && names.isEmpty)
                        lowerTopics(unquoted).filterNot(CoverageLists.isPlace(q, _))
                      else Vector.empty)).distinct.take(PlanDraft.MaxTerms)
    import QueryOperation.*
    val ops = Vector(
      Option.when(metric.isDefined)(RESEARCHER_RANKING),
      Option.when(team)(MAXIMUM_TEAM_SIZE),
      Option.when(
        has(
          lower,
          "coauthors of",
          "co-authors of",
          "collaborators of",
          "worked with",
          "collaborated with",
          "direct coauthor",
          "coauthored with",
          "who has",
          "who did"
        ) && names.nonEmpty && metric.isEmpty
      )(DIRECT_COAUTHORS),
      Option.when(
        has(
          lower.replace("connected component", " "),
          "path",
          "connected",
          "connection between",
          "degrees of separation",
          "link between",
          "chain between"
        )
      )(SHORTEST_PATH),
      Option.when(has(lower, "component"))(COMPONENT_LOOKUP),
      Option.when(has(lower, "communit") && !bridge)(COMMUNITY_COMPARISON),
      Option.when(bridge)(BRIDGE_RANKING),
      Option.when(
        has(
          lower,
          "over time",
          "changed",
          "change over",
          "trend",
          "evolve",
          "each window",
          "per window",
          "across windows"
        )
      )(TEMPORAL_COMPARISON),
      Option.when(topics.nonEmpty)(TOPIC_FILTER),
      Option.when(institutions.nonEmpty)(INSTITUTION_FILTER),
      Option.when(
        has(
          lower,
          "what does",
          "work on",
          "works on",
          "research interest",
          "research area",
          "explain",
          "describe",
          "tell me about",
          "who is"
        )
      )(SEMANTIC_EXPLANATION)
    ).flatten.distinct
    val rankingMetric =
      metric
        .orElse(Option.when(team && names.isEmpty)(MAXIMUM_COAUTHORS_ON_ONE_PAPER))
        .orElse(Option.when(bridge && names.isEmpty)(BRIDGE_SCORE))
    val ranked = ops.exists(Set(RESEARCHER_RANKING, MAXIMUM_TEAM_SIZE, BRIDGE_RANKING).contains)
    PlanDraft(
      operations = ops.map(_.toString),
      researcherNames = names,
      yearFrom = from,
      yearTo = to,
      topics = topics,
      institutions = institutions,
      venues = Vector.empty,
      rankingMetric = rankingMetric.map(_.toString).filter(_ => ranked),
      limit = TopRe.findFirstMatchIn(lower).map(_.group(1).toInt).filter(n => n >= 1 && n <= 20)
    )
  }
}

/** `local-synthesis-rules/4`. */
object LocalSynthesizer {

  /** A value as text: the canonical form of a stored number (`ClaimRender.number`). */
  def show(d: Double): String = ClaimRender.number(d)

  private val MetricPhrase: Map[String, String] = ClaimRender.MetricPhrase

  /** Most ranking entries one claim lists: each entry carries 3 assertions (RANK, METRIC, IDENTITY)
    * and every claim one CANDIDATE_COUNT, so 15 entries need 46, within
    * `SynthesisOutput.MaxAssertionsPerClaim` (48). A longer ranking is split into several claims
    * (P9-F12), each stating the ranking's scope (from `/4`, P9-F22); a chunk whose text is longer
    * than `SynthesisOutput.MaxTextChars` (each entry carries its researcher ID from `/4`) is split
    * in halves until each claim fits.
    */
  val RankingChunk: Int = (SynthesisOutput.MaxAssertionsPerClaim - 1) / 3

  private def a(
      kind: AssertionKind,
      rid: String = null,
      other: String = null,
      metric: String = null,
      window: String = null,
      value: String = null,
      years: String = null,
      work: String = null
  ): ClaimAssertion =
    ClaimAssertion(
      kind,
      Option(rid),
      Option(other),
      Option(metric),
      Option(window),
      Option(value),
      Option(years),
      Option(work)
    )

  def claims(in: SynthesisInput): SynthesisOutput = {
    val views = in.graphEvidence
    val identityIds: Map[String, String] = views.collect {
      case EvidenceView(id, _, f: IdentityFact) => f.researcherId -> id
    }.toMap
    // where each name comes from: the identity fact, else a ranking entry, else a coauthor edge
    val nameSources: Vector[(String, (String, String))] = views.flatMap {
      case EvidenceView(id, _, f: IdentityFact) => Vector(f.researcherId -> (f.displayName, id))
      case _                                    => Vector.empty
    } ++ views.flatMap {
      case EvidenceView(id, _, f: RankingFact) =>
        f.entries.map(e => e.researcherId -> (e.displayName, id))
      case EvidenceView(id, _, f: CoauthorEdgeFact) => Vector(f.coauthorId -> (f.coauthorName, id))
      case _                                        => Vector.empty
    }
    val source: Map[String, (String, String)] =
      nameSources.reverse.toMap ++ nameSources.filter(x => identityIds.contains(x._1)).toMap
    def name(id: String) = source.get(id).map(_._1).filter(_.trim.nonEmpty).getOrElse(id)
    def cites(id: String, rids: String*) =
      (id +: rids.flatMap(r =>
        identityIds.get(r).orElse(source.get(r).map(_._2))
      )).distinct.toVector
    def who(rid: String) =
      source
        .get(rid)
        .filter(_._1.trim.nonEmpty)
        .map(_ => a(AssertionKind.IDENTITY, rid = rid, value = name(rid)))
        .toVector
    val metricRequested = in.rankingMetric.map(_.toString)
    val team = in.operations.contains(QueryOperation.MAXIMUM_TEAM_SIZE)
    val factOf: Map[String, EvidenceFact] = views.map(v => v.evidenceId -> v.fact).toMap
    // the text is the canonical rendering of the assertions (rag-claim-render/2); a statement
    // with no canonical form is not written
    def draft(ids: Vector[String], as: Vector[ClaimAssertion]): Vector[ClaimDraft] =
      ClaimRender
        .canonical(as, ids.flatMap(factOf.get))
        .toOption
        .map(ClaimDraft(_, ids, as))
        .toVector
    def metricValue(f: MetricFact, m: String): Option[Double] = m match {
      case "PUBLICATION_COUNT"              => Some(f.publicationCount.toDouble)
      case "DISTINCT_COAUTHOR_COUNT"        => Some(f.distinctCoauthorCount.toDouble)
      case "TOTAL_COAUTHOR_OCCURRENCES"     => Some(f.totalCoauthorOccurrences.toDouble)
      case "AVERAGE_COAUTHORS_PER_PAPER"    => Some(f.averageCoauthorsPerPaper)
      case "MAXIMUM_COAUTHORS_ON_ONE_PAPER" => Some(f.maximumCoauthorsOnOnePaper.toDouble)
      case "WEIGHTED_DEGREE"                => Some(f.weightedDegree)
      case "BRIDGE_SCORE"                   => f.bridgeScore
      case _                                => f.coreness.map(_.toDouble)
    }
    val out = views.flatMap {
      case EvidenceView(id, _, f: IdentityFact) if f.decision == "RESOLVED" =>
        draft(Vector(id), who(f.researcherId))
      case EvidenceView(id, _, f: MetricFact) =>
        val r = f.researcherId
        val requested = metricRequested.filter(MetricPhrase.contains)
        val metrics = requested match {
          case Some(m) => metricValue(f, m).toVector.map(m -> _)
          case None    =>
            Vector(
              "PUBLICATION_COUNT",
              "DISTINCT_COAUTHOR_COUNT",
              "TOTAL_COAUTHOR_OCCURRENCES",
              "AVERAGE_COAUTHORS_PER_PAPER",
              "MAXIMUM_COAUTHORS_ON_ONE_PAPER",
              "WEIGHTED_DEGREE"
            ).flatMap(m => metricValue(f, m).map(m -> _))
        }
        val base =
          if (metrics.isEmpty) Vector.empty
          else
            draft(
              cites(id, r),
              who(r) ++ metrics.map((m, v) =>
                a(AssertionKind.METRIC, rid = r, metric = m, window = f.window, value = show(v))
              )
            )
        val teamClaim =
          if (team && f.maximumTeamWorkIds.nonEmpty)
            draft(
              cites(id, r),
              who(r) ++ (a(
                AssertionKind.METRIC,
                rid = r,
                metric = "MAXIMUM_COAUTHORS_ON_ONE_PAPER",
                window = f.window,
                value = f.maximumCoauthorsOnOnePaper.toString
              ) +:
                f.maximumTeamWorkIds.map(w =>
                  a(
                    AssertionKind.PUBLICATION,
                    rid = r,
                    metric = "maximumTeamWork",
                    window = f.window,
                    work = w
                  )
                ))
            )
          else Vector.empty
        base ++ teamClaim
      case EvidenceView(id, _, f: PublicationFact) =>
        draft(
          Vector(id),
          Vector(
            a(AssertionKind.PUBLICATION, metric = "title", value = f.title, work = f.workId)
          ) ++
            f.year.map(y =>
              a(AssertionKind.PUBLICATION, metric = "year", value = y.toString, work = f.workId)
            ) ++
            f.authorCount.map(n =>
              a(
                AssertionKind.PUBLICATION,
                metric = "authorCount",
                value = n.toString,
                work = f.workId
              )
            )
        )
      case EvidenceView(id, _, f: RankingFact) if f.entries.nonEmpty =>
        // equal values are stated as a tie, never as an order (P9-F14); the renderer groups them
        def entryAssertions(e: RankEntry) = Vector(
          a(
            AssertionKind.RANK,
            rid = e.researcherId,
            metric = f.metric,
            window = f.window,
            value = e.rank.toString
          ),
          a(
            AssertionKind.METRIC,
            rid = e.researcherId,
            metric = f.metric,
            window = f.window,
            value = show(e.value)
          ),
          a(AssertionKind.IDENTITY, rid = e.researcherId, value = e.displayName)
        )
        // every claim states the ranking's scope (CANDIDATE_COUNT first; P9-F22)
        def headed(chunk: Vector[RankEntry]) =
          draft(
            Vector(id),
            a(
              AssertionKind.CANDIDATE_COUNT,
              metric = f.metric,
              window = f.window,
              value = f.candidateCount.toString
            ) +: chunk.flatMap(entryAssertions)
          )
        def fit(chunk: Vector[RankEntry]): Vector[ClaimDraft] = {
          val d = headed(chunk)
          if (chunk.size <= 1 || d.forall(_.text.length <= SynthesisOutput.MaxTextChars)) d
          else {
            val (x, y) = chunk.splitAt(chunk.size / 2)
            fit(x) ++ fit(y)
          }
        }
        f.entries.grouped(RankingChunk).toVector.flatMap(fit)
      case EvidenceView(id, _, f: PathFact) if f.status == "FOUND" && f.hops.nonEmpty =>
        val ends = Vector(f.sourceId, f.targetId)
        val inner =
          f.hops.flatMap(h => Vector(h.fromId, h.toId)).distinct.filterNot(ends.contains).sorted
        val hopNames = f.hops.filter(h => h.toName != h.toId).map(h => h.toId -> h.toName).toMap
        // one name per researcher: the ends and identity-resolved researchers by their name source,
        // the others by the hop's stored name (rag-claim-render/2 writes one name per ID)
        def pname(x: String) =
          if (ends.contains(x) || identityIds.contains(x)) name(x) else hopNames.getOrElse(x, x)
        val named = (ends ++ inner).distinct.filter(x => pname(x).trim.nonEmpty && pname(x) != x)
        draft(
          cites(id, (ends ++ inner.filter(identityIds.contains))*),
          named.map(x => a(AssertionKind.IDENTITY, rid = x, value = pname(x))) ++
            (a(
              AssertionKind.PATH_LENGTH,
              rid = f.sourceId,
              other = f.targetId,
              window = f.window,
              value = f.hops.size.toString
            ) +:
              f.hops.map(h =>
                a(
                  AssertionKind.PATH_HOP,
                  rid = h.fromId,
                  other = h.toId,
                  window = f.window,
                  value = h.jointPublicationCount.toString,
                  years = s"${h.firstYear}-${h.lastYear}"
                )
              ))
        )
      case EvidenceView(id, _, f: PathFact)
          if Set("NO_PATH", "BEYOND_DEPTH_BOUND", "ENDPOINT_NOT_IN_GRAPH").contains(f.status) =>
        draft(
          cites(id, f.sourceId, f.targetId),
          who(f.sourceId) ++ who(f.targetId) :+ a(
            AssertionKind.NO_PATH,
            rid = f.sourceId,
            other = f.targetId,
            window = f.window,
            value = f.depthBound.toString
          )
        )
      case EvidenceView(id, _, f: CoauthorEdgeFact) =>
        draft(
          cites(id, f.researcherId),
          who(f.researcherId) ++ Vector(
            a(AssertionKind.IDENTITY, rid = f.coauthorId, value = f.coauthorName),
            a(
              AssertionKind.COAUTHOR,
              rid = f.researcherId,
              other = f.coauthorId,
              window = f.window,
              value = f.jointPublicationCount.toString,
              years = s"${f.firstYear}-${f.lastYear}"
            )
          )
        )
      case EvidenceView(id, _, f: ComponentFact) =>
        draft(
          cites(id, f.researcherId),
          who(f.researcherId) ++ Vector(
            a(
              AssertionKind.COMPONENT,
              rid = f.researcherId,
              window = f.window,
              value = f.componentId
            ),
            a(
              AssertionKind.COMPONENT_SIZE,
              rid = f.researcherId,
              window = f.window,
              value = f.componentSize.toString
            )
          )
        )
      case EvidenceView(id, _, f: CommunityFact) =>
        draft(
          cites(id, f.researcherId),
          who(f.researcherId) ++ Vector(
            a(
              AssertionKind.COMMUNITY,
              rid = f.researcherId,
              window = f.window,
              value = f.communityId
            ),
            a(
              AssertionKind.COMMUNITY_SIZE,
              rid = f.researcherId,
              window = f.window,
              value = f.communitySize.toString
            )
          )
        )
      case EvidenceView(id, _, f: NeighborCommunitiesFact) if f.neighbors.nonEmpty =>
        draft(
          cites(id, f.researcherId),
          who(f.researcherId) ++ f.neighbors.map(n =>
            a(
              AssertionKind.NEIGHBOR_COMMUNITY,
              rid = f.researcherId,
              window = f.window,
              metric = n.communityId,
              value = n.coauthorCount.toString
            )
          )
        )
      case EvidenceView(id, _, f: BridgeFact) =>
        // a measure the fact does not store gets no assertion; the renderer then writes "no ..."
        // from the fact itself (P9-F19)
        draft(
          cites(id, f.researcherId),
          who(f.researcherId) ++ (Vector(
            "degree" -> Some(f.degree.toDouble),
            "crossCommunityDegree" -> Some(f.crossCommunityDegree.toDouble),
            "otherCommunitiesTouched" -> Some(f.otherCommunitiesTouched.toDouble),
            "participationCoefficient" -> f.participationCoefficient,
            "sampledBetweenness" -> f.sampledBetweenness
          ).collect { case (m, Some(v)) =>
            a(
              AssertionKind.BRIDGE,
              rid = f.researcherId,
              window = f.window,
              metric = m,
              value = show(v)
            )
          })
        )
      case EvidenceView(id, _, f: CorenessFact) =>
        draft(
          cites(id, f.researcherId),
          who(f.researcherId) :+ a(
            AssertionKind.CORENESS,
            rid = f.researcherId,
            window = f.window,
            value = f.coreness.toString
          )
        )
      case _ => Vector.empty
    }
    val semantic = in.semanticContext.toVector.flatMap { c =>
      Option.when(c.hits.nonEmpty)(
        {
          // the context label of the cited hits: no words of its own (rag-claim-render/2, P9-F24)
          val ids = c.hits.take(3).map(_.evidenceId).distinct
          ClaimDraft(ClaimRender.contextLabel(ids), ids, Vector(a(AssertionKind.DESCRIPTION)))
        }
      )
    }
    SynthesisOutput((out ++ semantic).take(in.maxClaims))
  }
}
