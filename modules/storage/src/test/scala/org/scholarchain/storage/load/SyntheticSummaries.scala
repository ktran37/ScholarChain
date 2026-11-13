package org.scholarchain.storage.load

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import org.scholarchain.core.*

/** SYNTHETIC semantic summaries for the P8-WO-01 bounded ingestion run over the in-memory fakes.
  * Generated here, not DBLP data and not Spark output: valid `semantic-summary-v1` records (core
  * rules: stable summary IDs, stated facts, text hash) spread evenly over the five summary routes,
  * so the five indexes all receive vectors. Provenance says so: `inputPath` is
  * `SYNTHETIC P8-WO-01 generator` and `ruleVersion` `synthetic-summaries/1`.
  */
object SyntheticSummaries {

  val Label: String = "SYNTHETIC (P8-WO-01 generator; not DBLP data, not Spark output)"
  val InputPath: String = "SYNTHETIC P8-WO-01 generator"
  val RuleVersion: String = "synthetic-summaries/1"

  private def hex32(s: String): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(s.getBytes(StandardCharsets.UTF_8))
      .take(16)
      .map(b => f"${b & 0xff}%02x")
      .mkString

  /** Routes in order: researcher profile, community, collaboration path, paper, topic. */
  val Routes: Vector[String] = Vector("researcher", "community", "path", "paper", "topic")

  /** The `i`-th synthetic summary of route `route` (0 to 4). */
  def summary(route: Int, i: Int, runId: String, sourceVersion: String): SemanticSummary = {
    val n = f"$i%05d"
    val (kind, subject, template) = route match {
      case 0 => (SummaryKind.RESEARCHER_PROFILE, s"scid-v1:${hex32(s"r$i")}", "researcher-profile")
      case 1 => (SummaryKind.COMMUNITY, s"comm-v1:${hex32(s"c$i")}", "community")
      case 2 => (SummaryKind.COLLABORATION_PATH, s"path-v1:${hex32(s"p$i")}", "collaboration-path")
      case 3 => (SummaryKind.PAPER_OR_TOPIC, s"scw-v1:${hex32(s"w$i")}", "paper-or-topic")
      case _ => (SummaryKind.PAPER_OR_TOPIC, s"topic-v1:${hex32(s"t$i")}", "paper-or-topic")
    }
    val window = Option.when(kind.needsWindow)(TimeWindow(2010, 2029))
    val label = s"Synthetic ${Routes(route)} $n"
    val score = (i * 7 % 97).toString
    val year = (2000 + i % 25).toString
    val paper = route == 3
    val text =
      s"$label (generated test data) with score $score" +
        (if (paper) s", published $year, source dblp" else "") +
        window.map(w => s", window ${w.label}").getOrElse("") + "."
    val facts = (Vector(
      SummaryFact("label", FactValueType.TEXT, label, "SyntheticSummaries.label"),
      SummaryFact("score", FactValueType.INTEGER, score, "SyntheticSummaries.score"),
      SummaryFact("subjectId", FactValueType.IDENTIFIER, subject, "SyntheticSummaries.subject")
    ) ++ (if (paper)
            Vector(
              SummaryFact("source", FactValueType.TEXT, "dblp", "SyntheticSummaries.source"),
              SummaryFact("year", FactValueType.YEAR, year, "SyntheticSummaries.year")
            )
          else Vector.empty)).sortBy(_.key)
    val id = StableIds
      .semanticSummaryId(kind, template, 1, "coauthor-v1", window, Vector(subject))
      .fold(v => sys.error(v.toString), identity)
    SemanticSummary(
      id,
      kind,
      template,
      1,
      "coauthor-v1",
      window,
      Vector(subject),
      facts,
      Vector(subject),
      text,
      Provenance(
        "semantic-summary-v1",
        SourceType.DERIVED,
        sourceVersion,
        id,
        InputPath,
        RuleVersion,
        runId,
        textHash = Some(Hashing.textHash(text))
      )
    )
  }

  /** `n` summaries, route by route in turn (summary `k` is route `k % 5`, number `k / 5`). */
  def summaries(n: Int, runId: String, sourceVersion: String): Vector[SemanticSummary] =
    (0 until n).toVector.map(k => summary(k % 5, k / 5, runId, sourceVersion))

  def line(s: SemanticSummary): String =
    Contracts.write(s).fold(vs => sys.error(vs.mkString("; ")), identity)
}
