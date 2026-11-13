package org.scholarchain.rag

import java.nio.charset.StandardCharsets

import scala.io.Source

import org.scholarchain.core.*

/** Hand-made, valid `semantic-summary-v1` records shaped like Spark job 10's (same templates, same
  * fact keys), plus optional descriptor facts (`topicName`, `venueName`, `institutionName`,
  * `memberName`). Metric facts carry distinctive values (7919, 104729, 3.1416, ...) so a test can
  * tell whether a metric leaked into embedding text or the semantic context.
  */
object Fixtures {

  val Run: String = "run-9e35908d2405e70f02d7e11b7fb56137"
  val Snapshot: String = "snapshot-2026-11-05"
  val Policy: String = "coauthor-v1"

  def hex(tag: String): String = Hashing.hash32("rag-fixture/v1", tag)
  def researcherId(name: String): String = "scid-v1:" + hex(s"researcher:$name")
  def communityId(tag: String): String = "comm-v1:" + hex(s"community:$tag")
  def componentId(tag: String): String = "comp-v1:" + hex(s"component:$tag")
  def pathId(tag: String): String = "path-v1:" + hex(s"path:$tag")
  def topicId(tag: String): String = "topic-v1:" + hex(s"topic:$tag")
  def workId(tag: String): String = s"dblp:conf/fixture/$tag"

  def text(key: String, value: String): SummaryFact =
    SummaryFact(key, FactValueType.TEXT, value, s"Fixture.$key")
  def int(key: String, value: Long): SummaryFact =
    SummaryFact(key, FactValueType.INTEGER, value.toString, s"Fixture.$key")
  def dec(key: String, value: String): SummaryFact =
    SummaryFact(key, FactValueType.DECIMAL, value, s"Fixture.$key")
  def year(key: String, value: Int): SummaryFact =
    SummaryFact(key, FactValueType.YEAR, value.toString, s"Fixture.$key")
  def win(w: TimeWindow): SummaryFact =
    SummaryFact("window", FactValueType.WINDOW, w.label, "Fixture.window")
  def ident(key: String, value: String): SummaryFact =
    SummaryFact(key, FactValueType.IDENTIFIER, value, s"Fixture.$key")

  /** Descriptor facts `family`, `family.2`, `family.3`, ... */
  def descriptors(family: String, values: Seq[String]): Vector[SummaryFact] =
    values.zipWithIndex.map((v, i) => text(if (i == 0) family else s"$family.${i + 1}", v)).toVector

  /** A valid summary: the ID is recomputed, facts sorted, and the Spark-side `renderedText` states
    * every non-identifier fact as `key=value;` (Spark's own text is not what rag embeds).
    */
  def summary(
      kind: SummaryKind,
      template: (String, Int),
      window: Option[TimeWindow],
      subjects: Vector[String],
      facts: Vector[SummaryFact],
      sources: Vector[String]
  ): SemanticSummary = {
    val subs = subjects.distinct.sorted
    val id = StableIds
      .semanticSummaryId(kind, template._1, template._2, Policy, window, subs)
      .fold(v => sys.error(v.message), identity)
    val sorted = facts.sortBy(_.key)
    val rendered = sorted
      .filter(_.valueType != FactValueType.IDENTIFIER)
      .map(f => s"${f.key}=${f.value};")
      .mkString("Fixture summary: ", " ", "")
    SemanticSummary(
      id,
      kind,
      template._1,
      template._2,
      Policy,
      window,
      subs,
      sorted,
      sources.distinct.sorted,
      rendered,
      Provenance(
        "semantic-summary-v1",
        SourceType.DERIVED,
        Snapshot,
        id,
        "computed tables",
        s"fixture/1+${template._1}/${template._2}",
        Run,
        textHash = Some(Hashing.textHash(rendered))
      )
    )
  }

  def researcher(
      name: String,
      window: TimeWindow,
      topics: Seq[String] = Nil,
      venues: Seq[String] = Nil,
      institutions: Seq[String] = Nil,
      publications: Long = 7919,
      coauthors: Long = 104729
  ): SemanticSummary = {
    val r = researcherId(name)
    val comp = componentId(s"$name-${window.label}")
    val comm = communityId(s"$name-${window.label}")
    summary(
      SummaryKind.RESEARCHER_PROFILE,
      ("researcher-profile", 1),
      Some(window),
      Vector(r),
      Vector(
        text("displayName", name),
        text("resolutionStatus", "LINKED"),
        win(window),
        int("publicationCount", publications),
        int("distinctCoauthorCount", coauthors),
        int("weightedDegree", 7907),
        dec("averageCoauthorsPerPaper", "3.1416"),
        int("maximumCoauthorsOnOnePaper", 4111),
        ident("researcherId", r),
        int("componentSize", 6007),
        int("coreness", 5003)
      ) ++ descriptors("topicName", topics) ++ descriptors("venueName", venues) ++
        descriptors("institutionName", institutions),
      Vector(r, comp, comm)
    )
  }

  def community(
      tag: String,
      anchor: String,
      window: TimeWindow,
      members: Seq[String] = Nil,
      topics: Seq[String] = Nil
  ): SemanticSummary = {
    val c = communityId(tag)
    val a = researcherId(anchor)
    summary(
      SummaryKind.COMMUNITY,
      ("community", 1),
      Some(window),
      Vector(c),
      Vector(
        int("communitySize", 8761),
        win(window),
        text("algorithm", "monotone-label-propagation/1"),
        text("converged", "true"),
        int("iterations", 1931),
        int("internalEdgeCount", 2617),
        int("crossCommunityEdgeCount", 1409),
        text("anchorName", anchor),
        ident("anchorResearcherId", a),
        ident("communityId", c)
      ) ++ descriptors("memberName", members) ++ descriptors("topicName", topics),
      Vector(a, c)
    )
  }

  def path(
      tag: String,
      source: String,
      target: String,
      window: TimeWindow,
      via: Option[String] = Some("Chen Wei"),
      named: Boolean = true
  ): SemanticSummary = {
    val p = pathId(tag)
    val s = researcherId(source)
    val t = researcherId(target)
    val names =
      if (named) Vector(text("sourceName", source), text("targetName", target)) else Vector.empty
    val hops = via.toVector.flatMap(v =>
      Vector(
        text("hop1.toName", v),
        int("hop1.jointPublicationCount", 3571),
        year("hop1.firstYear", window.startYear),
        year("hop1.lastYear", window.endYear)
      )
    )
    summary(
      SummaryKind.COLLABORATION_PATH,
      ("collaboration-path", 1),
      Some(window),
      Vector(p),
      Vector(
        win(window),
        text("status", "FOUND"),
        int("depthBound", 6),
        ident("sourceResearcherId", s),
        ident("targetResearcherId", t),
        int("distance", 2287)
      ) ++ names ++ hops,
      Vector(s, t) ++ via.map(researcherId).toVector
    )
  }

  def paper(
      tag: String,
      title: String,
      year: Option[Int],
      venue: Option[String],
      topics: Seq[String] = Nil
  ): SemanticSummary = {
    val w = workId(tag)
    summary(
      SummaryKind.PAPER_OR_TOPIC,
      ("paper-or-topic", 1),
      None,
      Vector(w),
      Vector(
        text("title", title),
        int("authorCount", 4111),
        text("source", "dblp"),
        ident("workId", w)
      ) ++ year.map(Fixtures.year("year", _)).toVector ++ venue
        .map(text("venueName", _))
        .toVector ++
        descriptors("topicName", topics),
      Vector(w)
    )
  }

  def topic(
      tag: String,
      names: Seq[String],
      institutions: Seq[String] = Nil,
      venues: Seq[String] = Nil
  ): SemanticSummary = {
    val t = topicId(tag)
    summary(
      SummaryKind.PAPER_OR_TOPIC,
      ("topic-summary", 1),
      None,
      Vector(t),
      Vector(int("workCount", 9973), text("source", "openalex")) ++
        descriptors("topicName", names) ++ descriptors("institutionName", institutions) ++
        descriptors("venueName", venues),
      Vector(t)
    )
  }

  /** The vendored real sample (`fixtures/SOURCE.txt`), read through `Contracts.read`. */
  lazy val realSampleBytes: Array[Byte] = {
    val in = getClass.getResourceAsStream("/fixtures/p7-wo-02b/semantic-summaries/part-00000.jsonl")
    try in.readAllBytes()
    finally in.close()
  }

  lazy val realSample: Vector[SemanticSummary] = {
    val src = Source.fromBytes(realSampleBytes, StandardCharsets.UTF_8.name)
    try
      src.getLines().filter(_.trim.nonEmpty).toVector.map { line =>
        Contracts.read[SemanticSummary](line).fold(vs => sys.error(vs.mkString("; ")), identity)
      }
    finally src.close()
  }

  def sha256Hex(bytes: Array[Byte]): String =
    Hashing.hex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))
}
