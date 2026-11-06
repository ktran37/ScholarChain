package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** A JSON null in a non-optional number or boolean field must be rejected, never read as 0 or
  * false. uPickle reads such a null as the primitive default, and the record validators then see a
  * plausible value (for example `confidence` 0.0), so the reader itself must refuse it. Only
  * `Option` fields may be null; they round-trip as `None`.
  *
  * Derived from the orchestrator's probe (`NullPrimitiveProbeSpec`, scratch copy): it nulls every
  * number and boolean leaf of every fixture record, one at a time. The set of leaves that survive
  * is asserted EXACTLY, so a new non-optional field that accepts null, or a new optional field,
  * fails this test until a person looks at it.
  */
class NullPrimitiveSpec extends FunSuite with TestSupport {
  import Fixtures.*

  private final case class Subject[T](
      name: String,
      value: T,
      rw: ScholarPickler.ReadWriter[T],
      validator: Validator[T]
  )

  private def subject[T](name: String, value: T)(using
      rw: ScholarPickler.ReadWriter[T],
      validator: Validator[T]
  ): Subject[T] = Subject(name, value, rw, validator)

  private val subjects: Vector[Subject[?]] = Vector(
    subject("AuthorMention", mention0),
    subject("WorkRecord", work),
    subject("CanonicalResearcher", researcher),
    subject("AuthorshipRecord", authorship),
    subject("PublicationTeam", team),
    subject("CoauthorPairCandidate", pairCandidate),
    subject("CoauthorEdge", coauthorEdge),
    subject("ResearcherMetrics", metrics),
    subject("Venue", venue),
    subject("Institution", institution),
    subject("Topic", topic),
    subject("MatchCandidate", matchCandidate),
    subject("WorkTopicLink", workTopicLink),
    subject("AuthorEnrichment", authorEnrichment),
    subject("MatchDecision", decision),
    subject("GraphNode", node),
    subject("GraphEdge", edge),
    subject("EvidenceItem", textEvidence),
    subject("EvidenceBundle", bundle),
    subject("QueryPlan", plan),
    subject("AnswerClaim", claim),
    subject("AnswerResponse", response)
  )

  /** A position in a JSON tree: an object key or an array index. */
  private type Step = String | Int

  private def leaves(
      v: ujson.Value,
      prefix: Vector[Step],
      keep: ujson.Value => Boolean
  ): Vector[Vector[Step]] =
    v match {
      case o: ujson.Obj => o.value.toVector.flatMap((k, x) => leaves(x, prefix :+ k, keep))
      case a: ujson.Arr =>
        a.value.toVector.zipWithIndex.flatMap((x, i) => leaves(x, prefix :+ i, keep))
      case other => if (keep(other)) Vector(prefix) else Vector.empty
    }

  private def at(root: ujson.Value, path: Vector[Step]): ujson.Value = path.foldLeft(root) {
    case (node, key: String) => node(key)
    case (node, index: Int)  => node(index)
  }

  private def setNull(root: ujson.Value, path: Vector[Step]): Unit = {
    val parent = at(root, path.init)
    path.last match {
      case key: String => parent(key) = ujson.Null
      case index: Int  => parent(index) = ujson.Null
    }
  }

  /** `authors[0].ordinal` form, as the violations write it. */
  private def dotted(path: Vector[Step]): String = path.foldLeft("") {
    case (acc, key: String) => if (acc.isEmpty) key else s"$acc.$key"
    case (acc, index: Int)  => s"$acc[$index]"
  }

  private enum Outcome {
    case NullRejected, AcceptedAsNone, AcceptedDefaulted, RejectedByRule
  }

  private def classify[T](s: Subject[T], path: Vector[Step]): Outcome = {
    val json = ujson.read(ScholarPickler.write(s.value)(using s.rw))
    setNull(json, path)
    Contracts.read[T](ujson.write(json))(using s.rw, s.validator) match {
      case Left(vs) =>
        val expectedCode =
          if (NullScan.underProvenance(dotted(path))) MISSING_PROVENANCE else MISSING_FIELD
        if (vs.map(v => (v.code, v.path)) == Vector((expectedCode, dotted(path))))
          Outcome.NullRejected
        else Outcome.RejectedByRule
      case Right(read) =>
        val after = ujson.read(ScholarPickler.write(read)(using s.rw))
        if (at(after, path) == ujson.Null) Outcome.AcceptedAsNone else Outcome.AcceptedDefaulted
    }
  }

  private val numberOrBoolean: ujson.Value => Boolean = {
    case _: ujson.Num | _: ujson.Bool => true
    case _                            => false
  }

  private val scalar: ujson.Value => Boolean = {
    case _: ujson.Num | _: ujson.Bool | _: ujson.Str => true
    case _                                           => false
  }

  private def survey(keep: ujson.Value => Boolean): Map[Outcome, Set[String]] =
    subjects
      .flatMap { s =>
        val base = ujson.read(ScholarPickler.write(s.value)(using s.rw))
        leaves(base, Vector.empty, keep).map(path =>
          classify(s, path) -> s"${s.name}.${dotted(path)}"
        )
      }
      .groupMap(_._1)(_._2)
      .view
      .mapValues(_.toSet)
      .toMap

  test("a JSON null in a number or boolean field is never read as a default value") {
    val result = survey(numberOrBoolean)
    assertEquals(result.getOrElse(Outcome.AcceptedDefaulted, Set.empty), Set.empty[String])
  }

  test(
    "exactly these number leaves accept null, and they are optional fields that round-trip as None"
  ) {
    val result = survey(numberOrBoolean)
    assertEquals(
      result.getOrElse(Outcome.AcceptedAsNone, Set.empty),
      Set(
        "WorkRecord.year",
        "AuthorshipRecord.year",
        "PublicationTeam.year",
        "CoauthorPairCandidate.year",
        "ResearcherMetrics.coreness",
        "QueryPlan.constraints.yearFrom",
        "QueryPlan.constraints.yearTo",
        "WorkTopicLink.score",
        "WorkTopicLink.rank",
        "AuthorEnrichment.worksCount",
        "AuthorEnrichment.citedByCount"
      )
    )
  }

  test("the one optional number that a cross-field rule still rejects is bridgeScore") {
    // bridgeScore = None while bridgeAlgorithm is present: INCONSISTENT_RECORD, not a null error.
    assertEquals(
      survey(numberOrBoolean).getOrElse(Outcome.RejectedByRule, Set.empty),
      Set("ResearcherMetrics.bridgeScore")
    )
  }

  test(
    "every other number or boolean leaf is rejected with MISSING_FIELD or MISSING_PROVENANCE at its path"
  ) {
    val result = survey(numberOrBoolean)
    val rejected = result.getOrElse(Outcome.NullRejected, Set.empty)
    val total = result.values.map(_.size).sum
    assertEquals(rejected.size + 12, total)
    // Spot checks named by the review: previously read as 0 or false and accepted.
    Seq(
      "MatchDecision.confidence",
      "EvidenceItem.score",
      "CanonicalResearcher.identityConfidence",
      "AuthorshipRecord.resolutionConfidence",
      "ResearcherMetrics.publicationCount",
      "ResearcherMetrics.distinctCoauthorCount",
      "ResearcherMetrics.averageCoauthorsPerPaper",
      "EvidenceBundle.graphEvidence[0].score",
      "EvidenceBundle.semanticContext[0].score",
      "AnswerResponse.answer.researchers[0].publicationCount",
      "AnswerResponse.answer.researchers[0].weightedDegree",
      "QueryPlan.analysis.includeTeamSize",
      "QueryPlan.output.includeEvidence",
      "QueryPlan.retrieval.graphLimit",
      "CoauthorEdge.window.startYear",
      "WorkRecord.authors[0].ordinal",
      "WorkRecord.provenance.counters.recordsIn"
    ).foreach(leaf => assert(rejected.contains(leaf), s"$leaf should be rejected on null"))
  }

  test("a null in a provenance counter is MISSING_PROVENANCE at its path") {
    val json = ujson.read(ScholarPickler.write(work))
    json("provenance")("counters")("recordsIn") = ujson.Null
    val vs =
      Contracts.read[WorkRecord](ujson.write(json)).left.getOrElse(fail("expected violations"))
    assertEquals(
      vs.map(v => (v.code, v.path)),
      Vector((MISSING_PROVENANCE, "provenance.counters.recordsIn"))
    )
  }

  test(
    "every string or enum leaf: null is rejected, or the field is optional and round-trips as None"
  ) {
    val result = survey(scalar)
    assertEquals(result.getOrElse(Outcome.AcceptedDefaulted, Set.empty), Set.empty[String])
  }

  // ---- nested non-primitive nulls, with exact violations ----------------------------------

  private def violationsOfNull[T](value: T, path: Vector[Step])(using
      rw: ScholarPickler.ReadWriter[T],
      validator: Validator[T]
  ): Vector[(ViolationCode, String)] = {
    val json = ujson.read(ScholarPickler.write(value))
    setNull(json, path)
    Contracts
      .read[T](ujson.write(json))
      .left
      .getOrElse(fail(s"${dotted(path)}: expected violations"))
      .map(v => (v.code, v.path))
  }

  test("a null string inside a nested record is MISSING_FIELD with its full path") {
    assertEquals(
      violationsOfNull(work, Vector("authors", 0, "rawName")),
      Vector((MISSING_FIELD, "authors[0].rawName"))
    )
  }

  test("a null map value is MISSING_FIELD at the map key") {
    assertEquals(
      violationsOfNull(node, Vector("properties", "normalizedName")),
      Vector((MISSING_FIELD, "properties.normalizedName"))
    )
    assertEquals(
      violationsOfNull(decision, Vector("features", "orcidExact")),
      Vector((MISSING_FIELD, "features.orcidExact"))
    )
  }

  test("a null element in a list is MISSING_FIELD at its index") {
    assertEquals(
      violationsOfNull(team, Vector("researcherIds", 1)),
      Vector((MISSING_FIELD, "researcherIds[1]"))
    )
    assertEquals(
      violationsOfNull(coauthorEdge, Vector("representativeWorkIds", 0)),
      Vector((MISSING_FIELD, "representativeWorkIds[0]"))
    )
    assertEquals(
      violationsOfNull(decision, Vector("reasonCodes", 0)),
      Vector((MISSING_FIELD, "reasonCodes[0]"))
    )
  }

  test("a null nested record in a list is MISSING_FIELD at its index") {
    assertEquals(
      violationsOfNull(work, Vector("authors", 0)),
      Vector((MISSING_FIELD, "authors[0]"))
    )
    assertEquals(
      violationsOfNull(bundle, Vector("graphEvidence", 0)),
      Vector((MISSING_FIELD, "graphEvidence[0]"))
    )
  }

  test("a null enum value is MISSING_FIELD, or MISSING_PROVENANCE under provenance") {
    assertEquals(
      violationsOfNull(decision, Vector("decision")),
      Vector((MISSING_FIELD, "decision"))
    )
    assertEquals(
      violationsOfNull(work, Vector("provenance", "sourceDataset")),
      Vector((MISSING_PROVENANCE, "provenance.sourceDataset"))
    )
    assertEquals(violationsOfNull(edge, Vector("edgeType")), Vector((MISSING_FIELD, "edgeType")))
  }

  test(
    "KNOWN MINOR: a standalone Provenance read reports a null inner field without a provenance segment"
  ) {
    // Contracts.read[Provenance] has no record around it, so the path is `runId`, not
    // `provenance.runId`, and the code is MISSING_FIELD. Inside any record the path and code are
    // right. Fixing it needs the root type at decode time; not done (review finding 8, minor).
    val json = ujson.read(ScholarPickler.write(work.provenance))
    json("runId") = ujson.Null
    val vs =
      Contracts.read[Provenance](ujson.write(json)).left.getOrElse(fail("expected violations"))
    assertEquals(vs.map(v => (v.code, v.path)), Vector((MISSING_FIELD, "runId")))
  }
}
