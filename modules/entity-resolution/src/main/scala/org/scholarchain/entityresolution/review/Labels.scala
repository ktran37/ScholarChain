package org.scholarchain.entityresolution.review

import java.time.{Instant, OffsetDateTime}
import java.util.Locale

import scala.collection.mutable
import scala.util.Try

enum LabelValue {
  case MATCH, NON_MATCH, UNSURE
}

/** One accepted human label. Acceptance means only that the row is well-formed, unique, bound to a
  * known queue pair and carries a named reviewer and a timestamp. It does NOT authenticate the
  * reviewer; that stays a human gate decision.
  */
final case class Label(
    pairId: String,
    task: Task,
    value: LabelValue,
    reviewer: String,
    reviewedAt: Instant,
    adjudicationStatus: String,
    notes: String
)

final case class LabelRejection(record: Int, pairId: String, reason: String)

final case class LabelReport(
    accepted: Vector[Label],
    rejected: Vector[LabelRejection],
    unlabelledRows: Int,
    queuePairsWithoutRow: Int
)

/** Label file format `review-labels-v1` (CSV, RFC 4180). The header is exactly
  * {{{pairId,label,reviewer,reviewedAt,adjudicationStatus,notes}}} Any other header (for example a
  * column carrying agent suggestions) is refused as a whole.
  */
object LabelFile {
  val SchemaVersion = "review-labels-v1"

  /** The version of THIS validator: the rules of [[validateWith]] and [[reviewerProblem]]. It is
    * recorded separately from the artifact `toolVersion` (`QueueBuilder.ToolVersion`). A change to
    * any rule bumps it. The split manifest records the value it was frozen with (split version /6,
    * field `labelValidatorVersion`). Frozen artifacts (review-queue/, batch files) are never
    * rewritten by a bump. The rules it represents are documented in
    * modules/entity-resolution/README.md.
    */
  val ValidatorVersion = "review-label-validator/1"
  val Header: Vector[String] =
    Vector("pairId", "label", "reviewer", "reviewedAt", "adjudicationStatus", "notes")
  val AdjudicationStatuses: Set[String] = Set("SINGLE_REVIEWER", "ADJUDICATED", "DISPUTED")

  /** A decisive label whose status is DISPUTED is excluded from every decisive metric until a human
    * adjudication gives it a final status (ADJUDICATED). No agent resolves a DISPUTED row.
    */
  val Disputed: String = "DISPUTED"

  /** Vocabulary used by tool suggestions. It can never be a label. */
  val SuggestionValues: Set[String] = Set("LIKELY_MATCH", "LIKELY_NON_MATCH", "NO_SUGGESTION")

  /** Tokens that identify a tool or an agent. A reviewer value containing any of them as a whole
    * word is refused (for example `claude`, `agent-1`, `entity-resolution-review-tool`).
    */
  val ToolIdentityTokens: Set[String] = Set(
    "claude",
    "anthropic",
    "openai",
    "chatgpt",
    "copilot",
    "gemini",
    "gpt",
    "llm",
    "assistant",
    "agent",
    "agents",
    "subagent",
    "bot",
    "orchestrator",
    "automated",
    "automatic",
    "tool",
    "script",
    "suggestion",
    "suggestions",
    "suggested",
    "unreviewed",
    // TEST-ONLY / synthetic / fixture reviewers must never enter the real gold set
    "synthetic",
    "fixture",
    "fixtures",
    "mock",
    "dummy"
  )

  /** Placeholders refused only when they are the WHOLE reviewer value (after folding case and
    * punctuation). A real name that merely CONTAINS such a word (for example `Anna Model` or
    * `Dana Na`) is not refused. Round 21 decision D3 (narrow): the surnames and given names `Na`,
    * `Auto`, `Entity`, `Resolution`, `System` and `Model` are NOT refused as whole values any more;
    * `Test`, `Human`, `Name`, `Unknown` and the placeholders below still are.
    */
  val PlaceholderValues: Set[String] = Set(
    "unknown",
    "anonymous",
    "none",
    "tbd",
    "todo",
    "test",
    "example",
    "placeholder",
    "human",
    "reviewer",
    "name",
    "your name",
    "reviewer name"
  )

  private val AgentSlug = "(?i)^[a-z]+(-[a-z]+)*-(engineer|reviewer|updater|responder)$".r

  /** N7: model families refused when followed by digits or letters in one token (`gpt4`, `claude3`,
    * `gemini2`, `gpt4o`) or standing alone. A bare token is covered by [[ToolIdentityTokens]] for
    * the older names; these are the additional families.
    */
  val ModelFamilies: Set[String] = ToolIdentityTokens ++ Set(
    "llama",
    "mistral",
    "grok",
    "deepseek",
    "qwen",
    "sonnet",
    "opus",
    "haiku"
  )

  /** Role words and the leading words of the project's agent names (docs/agents.md), so that the
    * spaced forms `build engineer`, `code reviewer` and `entity resolution engineer` are refused as
    * well as the hyphenated slug.
    */
  private val AgentRoleWords = Set("engineer", "reviewer", "updater", "responder")
  private val AgentNameWords = Set(
    "factory",
    "build",
    "domain",
    "dataset",
    "hadoop",
    "entity",
    "resolution",
    "spark",
    "storage",
    "rag",
    "service",
    "test",
    "code",
    "infra",
    "deploy",
    "experiment",
    "documentation",
    "incident",
    "dependency"
  )

  private def modelLike(token: String): Boolean =
    ModelFamilies.exists { m =>
      token.startsWith(m) && token.length > m.length && token.charAt(m.length).isDigit
    }

  /** Cyrillic and Greek lookalikes of Latin letters (lower case, applied after lower-casing). */
  private val Confusables: Map[Char, Char] = Map(
    'а' -> 'a',
    'в' -> 'b',
    'с' -> 'c',
    'е' -> 'e',
    'ё' -> 'e',
    'н' -> 'h',
    'і' -> 'i',
    'ї' -> 'i',
    'ј' -> 'j',
    'к' -> 'k',
    'м' -> 'm',
    'о' -> 'o',
    'р' -> 'p',
    'ѕ' -> 's',
    'т' -> 't',
    'у' -> 'y',
    'х' -> 'x',
    'ү' -> 'y',
    'ԁ' -> 'd',
    'ԛ' -> 'q',
    'ԝ' -> 'w',
    'ɡ' -> 'g',
    'ӏ' -> 'l',
    'ι' -> 'i',
    'ο' -> 'o',
    'ρ' -> 'p',
    'ν' -> 'v',
    'α' -> 'a',
    'τ' -> 't',
    'υ' -> 'u',
    'κ' -> 'k',
    'χ' -> 'x',
    'γ' -> 'y',
    'ε' -> 'e',
    'η' -> 'n',
    'β' -> 'b',
    'μ' -> 'm',
    'ς' -> 's',
    'ϲ' -> 'c',
    'ϳ' -> 'j'
  )

  /** Removes Unicode format (zero-width, joiners, bidi marks) and control characters, then NFKC. */
  private def stripInvisible(s: String): String =
    java.text.Normalizer
      .normalize(
        s.filterNot(c =>
          Character.getType(c) == Character.FORMAT.toInt ||
            Character.isISOControl(c)
        ),
        java.text.Normalizer.Form.NFKC
      )

  /** NFKD with every combining mark (\p{M}) removed, so `cláude` and `c\u0301laude` read `claude`.
    * It is evaluated in addition to the other forms, never instead of them, and only changes the
    * tokens a name is compared with; a name is refused only if a stripped token IS a tool token.
    */
  private def unmarked(s: String): String =
    java.text.Normalizer
      .normalize(s, java.text.Normalizer.Form.NFKD)
      .replaceAll("\\p{M}+", "")

  /** Round 15 human decision 3 (NARROW): tool, model and placeholder words refuse a reviewer ONLY
    * when they are the entire value, after folding case, separators and invisible characters. A
    * real name that merely contains such a word (`Anna Mistral`, `Mistral Kim`) is accepted. The
    * TEST-ONLY and fixture refusals below are unchanged. This is a best-effort guard: it cannot
    * prove that a reviewer is a human.
    */
  private val FixtureTokens: Set[String] = Set("synthetic", "fixture", "fixtures", "mock", "dummy")

  /** A word that names a tool, agent, suggestion or model family (fixture words excluded). */
  private def toolWord(t: String): Boolean =
    ToolIdentityTokens.contains(t) || ModelFamilies.contains(t) || modelLike(t)

  /** Generic role and tool words that may accompany a tool or model word in a whole value (`LLM
    * judge`, `AI assistant`, `GPT judge`). They never refuse a value alone and never refuse a name
    * that has a non-role given name (`Ilia Judge` is accepted). A value made only of role words,
    * version tokens and at least one tool or model word is refused as a whole.
    */
  private val RoleWords: Set[String] = Set(
    "ai",
    "judge",
    "evaluator",
    "grader",
    "annotator",
    "oracle",
    "robot",
    "chatbot",
    "copilot",
    "system",
    "model",
    "tool",
    "service",
    "auto",
    "automatic",
    "automated",
    "agent",
    "assistant",
    "bot",
    "reviewer",
    "engineer",
    "updater",
    "responder"
  )

  /** Round 19 finding 1: agent role suffixes. A SINGLE token that is a tool, model, agent or
    * project word followed by one of these (`buildengineer`, `codereviewer`, `agentengineer`) is an
    * agent identity written without a separator. The prefix must be one of those words, so an
    * ordinary surname with a role-like ending is not refused: `Abbot`, `Kim`, `Lee` and `Judge`
    * (alone) are accepted.
    */
  private val AgentSuffixWords: Set[String] =
    AgentRoleWords ++ Set(
      "agent",
      "bot",
      "assistant",
      "judge",
      "evaluator",
      "grader",
      "annotator",
      "oracle"
    )

  private def prefixedAgentToken(t: String): Boolean =
    AgentSuffixWords.exists { r =>
      t.length > r.length && t.endsWith(r) && {
        val p = t.dropRight(r.length)
        toolWord(p) || ProjectWords.contains(p) || AgentNameWords.contains(p)
      }
    }

  /** The project's own tool name words (`entity-resolution-review-tool`). They count inside a whole
    * value that also has a tool word; `entity resolution` alone is refused by the whole value
    * `entityresolution`, and a real name such as `Resolution Kim` is not affected.
    */
  private val ProjectWords: Set[String] = Set("entity", "resolution", "review")

  /** A model version or build token: `4`, `3`, `7b`, `4o`. */
  private def versionToken(t: String): Boolean = t.matches("[0-9]+[a-z]{0,3}")

  /** True when the (already invisible-stripped) text names a tool, agent or placeholder as its
    * entire value.
    */
  private def namesTool(text: String): Boolean = {
    val tokens = text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+").filter(_.nonEmpty)
    val whole = tokens.mkString
    // the whole value is one tool word, optionally with a version (`mistral7b`, `gpt4o`, `agent1`)
    val standaloneTool =
      ToolIdentityTokens.contains(whole) || ModelFamilies.contains(whole) ||
        ToolIdentityTokens.concat(ModelFamilies).exists { w =>
          whole.startsWith(w) && whole.drop(w.length).matches("[0-9]+[a-z]{0,3}")
        }
    // every token is a tool word or a version, and at least one is a tool word (`Claude 3 Opus`)
    val entirelyTool =
      tokens.exists(toolWord) && tokens.forall(t =>
        toolWord(t) || RoleWords.contains(t) || ProjectWords.contains(t) || versionToken(t)
      )
    tokens.exists(FixtureTokens.contains) ||
    standaloneTool ||
    (tokens.length == 1 && prefixedAgentToken(tokens.head)) ||
    entirelyTool ||
    (tokens.size >= 2 && AgentRoleWords.contains(tokens.last) &&
      tokens.init.exists(AgentNameWords.contains)) ||
    AgentSlug.matches(text) ||
    (tokens.contains("test") && tokens.contains("only")) ||
    whole.contains("testonly") || whole == "entityresolution" ||
    PlaceholderValues.contains(tokens.mkString(" ")) || PlaceholderValues.contains(whole)
  }

  /** Round 21 (human choice A for N/A): the RAW value `N/A` (any case, surrounding spaces allowed)
    * is a placeholder. It is checked before the normalisation below, which folds it to `na`, so
    * that the surname `Na` (and `Na Kim`) stays accepted.
    */
  private val RawPlaceholders: Set[String] = Set("n/a")

  def reviewerProblem(reviewer: String): Option[String] = {
    val trimmed = reviewer.trim
    if (trimmed.isEmpty) Some("reviewer is missing")
    else if (RawPlaceholders.contains(trimmed.toLowerCase(Locale.ROOT)))
      Some(s"reviewer '$trimmed' is a placeholder, not a person")
    else {
      val clean = stripInvisible(trimmed).trim
      val lowered = clean.toLowerCase(Locale.ROOT)
      val folded = lowered.map(c => Confusables.getOrElse(c, c))
      val tokens = lowered.split("[^\\p{L}\\p{N}]+").filter(_.nonEmpty)
      if (tokens.isEmpty) Some("reviewer has no letters or digits")
      else if (Seq(trimmed, clean, folded, unmarked(clean), unmarked(folded)).exists(namesTool))
        Some(s"reviewer '$trimmed' names a tool, an agent or a placeholder, not a person")
      else None
    }
  }

  private def parseInstant(s: String): Option[Instant] =
    Try(Instant.parse(s.trim)).toOption.orElse(Try(OffsetDateTime.parse(s.trim).toInstant).toOption)

  /** The production validator: reviewer values are checked with [[reviewerProblem]]. */
  def validate(
      csvText: String,
      queue: Vector[QueueEntry],
      now: Instant
  ): Either[String, LabelReport] = validateWith(csvText, queue, now, reviewerProblem)

  /** Library-level variant with an explicit reviewer check. It exists ONLY so that tests can
    * validate a synthetic fixture reviewer; it is `private[review]`, no CLI entry point or flag
    * reaches it, and the production CLIs always call [[validate]].
    */
  private[review] def validateWith(
      csvText: String,
      queue: Vector[QueueEntry],
      now: Instant,
      reviewerCheck: String => Option[String]
  ): Either[String, LabelReport] =
    Csv.parse(csvText).left.map(e => s"label file is not valid CSV: $e").flatMap { rows =>
      rows.headOption match {
        case None                               => Left("label file is empty (no header)")
        case Some(h) if h.map(_.trim) != Header =>
          Left(
            s"label file header must be exactly ${Header.mkString(",")}; found ${h.mkString(",")}"
          )
        case Some(_) =>
          val byId = queue.map(e => e.pairId -> e).toMap
          val data = rows.tail.zipWithIndex.filterNot(_._1.forall(_.trim.isEmpty))
          val idCounts = data
            .map(_._1.headOption.fold("")(_.trim))
            .groupBy(identity)
            .view
            .mapValues(_.size)
            .toMap
          val accepted = Vector.newBuilder[Label]
          val rejected = Vector.newBuilder[LabelRejection]
          var unlabelled = 0
          data.foreach { case (row, i) =>
            val rec = i + 1
            val pid = row.headOption.fold("")(_.trim)
            def reject(why: String): Unit = rejected += LabelRejection(rec, pid, why)
            if (row.size != Header.size)
              reject(s"expected ${Header.size} fields, found ${row.size}")
            else if (pid.isEmpty) reject("pairId is missing")
            else if (!byId.contains(pid)) reject("unknown pairId (not in the queue)")
            else if (idCounts.getOrElse(pid, 0) > 1)
              reject("pairId appears more than once in the label file")
            else if (!byId(pid).countsTowardTarget || byId(pid).synthetic)
              reject("pair is synthetic or excluded from review")
            else {
              val Vector(_, label, reviewer, reviewedAt, status, notes) = row.map(_.trim)
              if (label.isEmpty && reviewer.isEmpty && reviewedAt.isEmpty && status.isEmpty)
                // P5-WO-29 F4: a notes-only row is a partly filled row (README "Label file"), not blank
                if (notes.isEmpty) unlabelled += 1
                else
                  reject(
                    "notes without label, reviewer, reviewedAt or adjudicationStatus: partly filled row"
                  )
              else if (SuggestionValues.contains(label.toUpperCase(Locale.ROOT)))
                reject(s"'$label' is a tool suggestion value, not a human label")
              else {
                val value = Try(LabelValue.valueOf(label)).toOption
                val at = parseInstant(reviewedAt)
                val problems = Vector(
                  Option.when(value.isEmpty)(
                    s"label must be one of ${LabelValue.values.mkString(", ")}"
                  ),
                  reviewerCheck(reviewer),
                  if (reviewedAt.isEmpty) Some("reviewedAt is missing")
                  else if (at.isEmpty) Some("reviewedAt is not an ISO-8601 instant")
                  else if (at.exists(_.isAfter(now))) Some("reviewedAt is in the future")
                  else None,
                  Option.when(!AdjudicationStatuses.contains(status))(
                    s"adjudicationStatus must be one of ${AdjudicationStatuses.toVector.sorted.mkString(", ")}"
                  )
                ).flatten
                if (problems.nonEmpty) reject(problems.mkString("; "))
                else
                  accepted += Label(pid, byId(pid).task, value.get, reviewer, at.get, status, notes)
              }
            }
          }
          val acc = accepted.result()
          val seen = mutable.Set.empty[String]
          acc.foreach(l => seen += l.pairId)
          Right(
            LabelReport(
              acc.sortBy(_.pairId),
              rejected.result(),
              unlabelled,
              queue.count(e =>
                e.countsTowardTarget && !data.exists(_._1.headOption.exists(_.trim == e.pairId))
              )
            )
          )
      }
    }

  /** The empty template a human fills in. It contains only pair IDs. */
  def template(queue: Seq[QueueEntry]): String =
    Csv.render(
      Header +: queue.filter(_.countsTowardTarget).map(e => Vector(e.pairId, "", "", "", "", ""))
    )
}
