package org.scholarchain.adversarial.runtime

import munit.FunSuite

/** P9-WO-02 (test-engineer): the benchmark-query suite `benchmark-queries-v1` is versioned, pinned,
  * and its labels are exactly what the frozen Phase 6/7 sample output files say.
  *
  * Labels were written by `tests/adversarial/benchmark/derive_labels_v1.py` (Python, reading the
  * raw files) and are recomputed here in Scala by `P9Oracle` (own CSV parser, ujson), so the data
  * file, the deriver and the raw files cannot drift apart silently. No rag code computes a label.
  */
class P9BenchmarkLabelsSpec extends FunSuite {

  /** Changing the benchmark is deliberate: a new label set is a new version with a new pin. */
  val BenchmarkSha256: String = "21dd9f4fc507379ebc25c67c3f962eaabc7d937883fa173f03a40d1a790d2963"

  /** The tolerated-failure list is versioned and pinned the same way. v3 (repair 08) is in force;
    * v2 (repair 02) and v1 (P9-WO-02) are frozen records and keep their original pins.
    */
  val KnownFailuresSha256: String =
    "c8e65212eec74b9a47018af24d71c7c2a47bda8c539a1a656f5be3e9a2b34b77"
  val KnownFailuresV2Sha256: String =
    "85a5d2088b65b539c928c321cd5a58fd5b30b748140156cd53f9b4022d398694"
  val KnownFailuresV1Sha256: String =
    "4a27aaf7aa8893db74fc13b2bf7e0ead1c515cd7b6de9480599e85d8164cbc40"

  /** Items removed from the list in v2: each passes against its unchanged label after repair 01. */
  val RemovedInV2: Set[String] = Set("BQ-19", "BQ-30", "BQ-32", "BQ-40")

  private val items = P9Bench.items
  private def strs(v: ujson.Value) = v.arr.map(_.str).toVector

  test("the benchmark file is benchmark-queries-v1 and its sha256 is pinned") {
    assertEquals(P9Oracle.sha256(P9Bench.bytes), BenchmarkSha256)
    assertEquals(P9Bench.header("version").str, "benchmark-queries-v1")
    assert(
      P9Bench.lines.head.startsWith("{\"version\": \"benchmark-queries-v1\""),
      "version line first"
    )
    assertEquals(P9Bench.header("items").num.toInt, items.size)
    println(
      P9Kit.provenance(
        "P9BenchmarkLabelsSpec",
        s"items=${items.size} sha256=${P9Oracle.sha256(P9Bench.bytes)}"
      )
    )
  }

  test(
    "the known-failure list is benchmark-known-failures-v3, pinned, names benchmark items, and records each item's failure mode"
  ) {
    assertEquals(P9Oracle.sha256(P9Bench.knownBytes), KnownFailuresSha256)
    assertEquals(P9Bench.knownHeader("version").str, "benchmark-known-failures-v3")
    assertEquals(P9Bench.knownHeader("suite").str, "benchmark-queries-v1")
    val ids = items.map(_.id).toSet
    P9Bench.known.foreach { k =>
      assert(ids(k("id").str), k.toString)
      assert(k("owner").str.nonEmpty && k("finding").str.nonEmpty && k("severity").str.nonEmpty)
      val m = k("failureMode")
      assertEquals(m("kind").str, "SAFE_ABSTENTION", k("id").str)
      assert(m("abstentionReason").str.nonEmpty, k("id").str)
      assert(m("summary").str.startsWith("ABSTAINED: "), k("id").str)
      Vector("operations", "researcherNames", "resolutions", "graphFactKinds").foreach(f =>
        assert(m(f).arr != null, s"${k("id").str}: $f")
      )
      assertEquals(m("statedClaims").num.toInt, 0, k("id").str)
      assertEquals(m("answerResearchers").num.toInt, 0, k("id").str)
    }
  }

  test(
    "repair 08: v2 is kept unchanged; v3 supersedes it with the same items, each line its v2 line verbatim with failureMode appended"
  ) {
    assertEquals(P9Oracle.sha256(P9Bench.knownV2Bytes), KnownFailuresV2Sha256)
    val v2 = P9Bench.knownV2Lines
    assertEquals(ujson.read(v2.head)("version").str, "benchmark-known-failures-v2")
    assertEquals(P9Bench.knownHeader("supersedes").str, "benchmark-known-failures-v2")
    assertEquals(P9Bench.knownHeader("supersedesSha256").str, KnownFailuresV2Sha256)
    assertEquals(P9Bench.knownHeader("removed").arr.size, 0, "v3 removes no item")
    val v2Entries = v2.tail.map(l => ujson.read(l)("id").str -> l).toMap
    assertEquals(P9Bench.knownIds, v2Entries.keySet)
    P9Bench.knownLines.tail.foreach { l =>
      val v2Line = v2Entries(ujson.read(l)("id").str)
      assert(l.startsWith(v2Line.stripSuffix("}") + ", \"failureMode\": "), l)
      assertEquals(
        ujson.read(l).obj.keySet.toSet,
        ujson.read(v2Line).obj.keySet.toSet + "failureMode"
      )
    }
  }

  test(
    "repair 02: v1 is kept unchanged; v2 is v1 minus exactly BQ-19, BQ-30, BQ-32, BQ-40, entries copied verbatim"
  ) {
    assertEquals(P9Oracle.sha256(P9Bench.knownV1Bytes), KnownFailuresV1Sha256)
    val v1 = P9Bench.knownV1Lines
    assertEquals(ujson.read(v1.head)("version").str, "benchmark-known-failures-v1")
    val v1Entries = v1.tail.map(l => ujson.read(l)("id").str -> l).toMap
    val v2Header = ujson.read(P9Bench.knownV2Lines.head)
    val v2Ids = P9Bench.knownV2Lines.tail.map(l => ujson.read(l)("id").str).toSet
    assertEquals(v2Header("supersedes").str, "benchmark-known-failures-v1")
    assertEquals(v2Header("supersedesSha256").str, KnownFailuresV1Sha256)
    assertEquals(v2Ids, v1Entries.keySet -- RemovedInV2)
    assertEquals(v2Ids, Set("BQ-13", "BQ-33"))
    assertEquals(
      v2Header("removed").arr.map(_("id").str).toSet,
      RemovedInV2,
      "the header records every removed item"
    )
    P9Bench.knownV2Lines.tail.foreach { l =>
      assertEquals(l, v1Entries(ujson.read(l)("id").str), "entry copied verbatim from v1")
    }
  }

  test(
    "at least 30 items; unique IDs; every README category and every abstention kind is covered"
  ) {
    assert(items.size >= 30, items.size.toString)
    assertEquals(items.map(_.id).distinct.size, items.size)
    val cats = items.map(_.category).toSet
    Vector(
      "coauthor-breadth",
      "maximum-team-size",
      "direct-collaboration",
      "shortest-path",
      "components",
      "communities",
      "bridge-researchers",
      "temporal-change",
      "topics",
      "institutions",
      "evidence",
      "abstention-ambiguous",
      "abstention-unknown",
      "abstention-out-of-window"
    ).foreach(c => assert(cats(c), c))
    items.foreach { it =>
      assert(it.question.trim.nonEmpty, it.id)
      assert(it.raw("labelSource").arr.nonEmpty, it.id)
      assert(it.raw("derivation").str.length > 20, it.id)
      assert(Set("ANSWER", "ABSTAIN")(it.outcome), it.id)
    }
  }

  test(
    "label source files: rag's vendored copies have the pinned sha256 and equal storage's originals"
  ) {
    P9Oracle.Pinned.foreach { (rel, sha) =>
      val copy = P9Oracle.ragBytes(rel)
      assertEquals(P9Oracle.sha256(copy), sha, rel)
      assertEquals(P9Oracle.sha256(P9Oracle.storageBytes(rel)), sha, s"storage original $rel")
    }
    println(
      P9Kit.provenance(
        "P9BenchmarkLabelsSpec.sources",
        s"files=${P9Oracle.Pinned.size} all-sha256-match"
      )
    )
  }

  // ---- label recomputation ---------------------------------------------------------------------

  private def ranking(e: ujson.Value): Unit = {
    val w = e("window").str
    val field = e("metricField").str
    val k = e("k").num.toInt
    val all = e.obj.get("filter") match {
      case None    => P9Oracle.pool(w)
      case Some(f) =>
        f.obj
          .get("topic")
          .map(t => P9Oracle.topicPool(t.str, w))
          .getOrElse(P9Oracle.institutionPool(f("institution").str, w))
    }
    val valued =
      all.flatMap(id => P9Oracle.metric(id, w).flatMap(P9Oracle.value(_, field)).map(id -> _))
    val order = valued.sortBy((id, v) => (-v, id))
    val top = order.take(k)
    val boundary = top.last._2
    assertEquals(e("topValues").arr.map(_.num).toVector, top.map(_._2))
    assertEquals(e("boundaryValue").num, boundary)
    assertEquals(strs(e("mustInclude")), valued.filter(_._2 > boundary).map(_._1).sorted)
    assertEquals(strs(e("boundaryTies")), valued.filter(_._2 == boundary).map(_._1).sorted)
    assertEquals(e("candidateCount").num.toInt, all.size)
    assertEquals(e("withoutValue").num.toInt, all.size - valued.size)
    e.obj.get("candidates").foreach(c => assertEquals(strs(c), all))
  }

  private def years(q: String): (Int, Int) = {
    val ys = "(1[0-9]{3}|20[0-9]{2})".r.findAllIn(q).map(_.toInt).toVector
    (ys.min, ys.max)
  }

  test("every label equals the value recomputed from the raw files") {
    items.foreach { it =>
      val e = it.expected
      def str(k: String) = e(k).str
      clue(it.id)
      it.kind match {
        case "RANKING" => ranking(e)
        case "METRICS" =>
          val m = P9Oracle.metric(str("researcherId"), str("window")).get
          e("values").obj.foreach((k, v) => assertEquals(P9Oracle.value(m, k), Some(v.num), it.id))
        case "TEAM" =>
          val m = P9Oracle.metric(str("researcherId"), str("window")).get
          assertEquals(m("maximumCoauthorsOnOnePaper").num, e("maximumCoauthorsOnOnePaper").num)
          assertEquals(strs(m("maximumTeamWorkIds")).sorted, strs(e("maximumTeamWorkIds")))
        case "COAUTHORS" =>
          val exp = e("coauthors").arr
            .map(c => (c("researcherId").str, c("jointPublicationCount").num.toLong))
            .toVector
          assertEquals(
            exp,
            P9Oracle.coauthorsOf(str("researcherId"), str("window")).sortBy(_._1),
            it.id
          )
          e("coauthors").arr.foreach(c =>
            assertEquals(P9Oracle.name(c("researcherId").str), c("displayName").str)
          )
        case "PAIR" | "EVIDENCE" =>
          val Vector(a, b) = strs(e("researcherIds"))
          val edge = P9Oracle.edgeBetween(a, b, str("window")).get
          assertEquals(edge(":ID"), str("edgeId"))
          assertEquals(edge("jointPublicationCount").toLong, e("jointPublicationCount").num.toLong)
          assertEquals(P9Oracle.supportOf(edge(":ID")), strs(e("supportingWorkIds")))
        case "PATH" =>
          val d = P9Oracle.distance(str("source"), str("target"), str("window"))
          assertEquals(e("found").bool, d.isDefined, it.id)
          assertEquals(
            e("distance") match { case ujson.Null => None; case n => Some(n.num.toInt) },
            d
          )
        case "COMPONENT" =>
          val c = P9Oracle.record(P9Oracle.components, str("researcherId"), str("window")).get
          assertEquals(
            (c("componentId").str, c("componentSize").num),
            (str("componentId"), e("componentSize").num)
          )
        case "COMMUNITY" =>
          val c = P9Oracle.record(P9Oracle.communities, str("researcherId"), str("window")).get
          assertEquals(
            (c("communityId").str, c("communitySize").num),
            (str("communityId"), e("communitySize").num)
          )
          e.obj.get("neighbors").foreach { nb =>
            val got = P9Oracle
              .coauthorsOf(str("researcherId"), str("window"))
              .map(x =>
                P9Oracle.record(P9Oracle.communities, x._1, str("window")).get("communityId").str
              )
              .groupBy(identity)
              .map((k, v) => (k, v.size.toLong))
              .toSet
            assertEquals(
              nb.arr.map(n => (n("communityId").str, n("coauthorCount").num.toLong)).toSet,
              got
            )
          }
        case "BRIDGE" =>
          val b = P9Oracle.record(P9Oracle.bridges, str("researcherId"), str("window")).get
          Vector(
            "degree",
            "crossCommunityDegree",
            "otherCommunitiesTouched",
            "participationCoefficient",
            "sampledBetweenness"
          )
            .foreach(k => assertEquals(P9Oracle.value(b, k), Some(e(k).num), s"${it.id} $k"))
        case "CORENESS" =>
          val c = P9Oracle.record(P9Oracle.coreness, str("researcherId"), str("window")).get
          assertEquals(c("coreness").num, e("coreness").num)
        case "TEMPORAL" =>
          val rid = str("researcherId")
          val got = P9Oracle.metrics
            .filter(_("researcherId").str == rid)
            .map(m => P9Oracle.metricWindow(m) -> m(str("metricField")).num)
            .toMap
          assertEquals(e("byWindow").obj.map((k, v) => k -> v.num).toMap, got)
          assertEquals(strs(e("missingWindows")), P9Oracle.Windows.filterNot(got.contains))
        case "ABSTAIN" =>
          val cands = strs(e("candidates"))
          e("reason").str match {
            case "AMBIGUOUS_NAME" =>
              val recomputed = it.id match {
                case "BQ-36" => P9Oracle.byFoldedName("Ying Liu")
                case "BQ-37" => P9Oracle.byFoldedName("Gaetano Borriello")
                case "BQ-38" => P9Oracle.byFoldedName("Zhi-Quan Luo")
                case "BQ-39" => P9Oracle.byInitialSurname("Y. Liu")
                case "BQ-40" => P9Oracle.bySurname("Liu")
                case other   => fail(s"no recomputation rule for $other")
              }
              assertEquals(cands, recomputed, it.id)
              assert(cands.size >= 2, it.id)
            case "UNKNOWN_NAME" =>
              assert(cands.isEmpty)
              it.id match {
                case "BQ-41" => assert(P9Oracle.bySurname("Lovelace").isEmpty)
                case "BQ-42" => assert(!P9Oracle.name.contains("orcid:0000-0002-9999-9999"))
                case other   => fail(s"no recomputation rule for $other")
              }
            case "OUT_OF_WINDOW" =>
              val (lo, hi) = years(it.question)
              val windows = P9Oracle.metrics.map(P9Oracle.metricWindow).distinct
              assert(
                !windows.exists { w =>
                  val Array(a, b) = w.split("-").map(_.toInt); a <= lo && b >= hi
                },
                s"${it.id}: $lo-$hi is inside a window"
              )
            case "IDENTITY_UNCERTAIN" =>
              assertEquals(cands, P9Oracle.byFoldedName("T. Elkind"))
              assertEquals(P9Oracle.resolution(cands.head)("status").str, "UNRESOLVED")
            case other => fail(s"unknown reason $other")
          }
        case other => fail(s"unknown kind $other")
      }
    }
  }

  test(
    "semantic relevance labels name summaries of the pinned summary file, of the right subject"
  ) {
    val ids = P9Oracle.summaries.map(_("summaryId").str).toSet
    items.foreach { it =>
      it.semantic.getOrElse(Vector.empty).foreach(s => assert(ids(s), s"${it.id} $s"))
      if (Set("METRICS", "TEAM", "COAUTHORS", "COMPONENT", "BRIDGE", "CORENESS")(it.kind))
        assertEquals(
          it.semantic.getOrElse(Vector.empty),
          P9Oracle.profileSummaries(it.expected("researcherId").str, it.expected("window").str),
          it.id
        )
    }
  }
}
