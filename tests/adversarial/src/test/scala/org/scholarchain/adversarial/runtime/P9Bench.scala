package org.scholarchain.adversarial.runtime

import org.scholarchain.core.*
import org.scholarchain.rag.runtime.*

/** One benchmark item of `benchmark-queries-v1` (see the data file for the fields). */
final case class BenchItem(raw: ujson.Value) {
  def id: String = raw("id").str
  def category: String = raw("category").str
  def question: String = raw("question").str
  def expected: ujson.Value = raw("expected")
  def outcome: String = expected("outcome").str
  def kind: String = expected("kind").str
  def semantic: Option[Vector[String]] = raw("semanticRelevantSummaryIds") match {
    case ujson.Null => None
    case a          => Some(a.arr.map(_.str).toVector)
  }

  /** The typed `constraints` section of the request, when the item carries one. */
  def constraints: Option[QueryConstraints] =
    raw.obj.get("request").flatMap(_.obj.get("constraints")).map { c =>
      def strs(k: String) = c(k).arr.map(_.str).toVector
      QueryConstraints(
        c.obj.get("yearFrom").map(_.num.toInt),
        c.obj.get("yearTo").map(_.num.toInt),
        strs("topics"),
        strs("institutions"),
        strs("venues")
      )
    }
}

final case class Check(pass: Boolean, detail: String)

object Check {
  def all(cs: (Boolean, String)*): Check = {
    val failed = cs.filterNot(_._1).map(_._2)
    if (failed.isEmpty) Check(true, "ok") else Check(false, failed.mkString("; "))
  }
}

/** One item's raw result. `graph` scores deterministic graph retrieval (the bundle's graph facts
  * hold the labelled values); `answer` scores the end-to-end answer (VERIFIED claims state them, or
  * the system abstains as labelled); `semantic*` scores semantic retrieval separately.
  */
final case class ItemResult(
    item: BenchItem,
    outcome: RagOutcome,
    graph: Check,
    answer: Check,
    semanticRelevant: Vector[String],
    semanticFound: Vector[String]
) {
  def pass: Boolean = graph.pass && answer.pass
  def semanticRecall: Option[Double] =
    Option.when(semanticRelevant.nonEmpty)(
      semanticFound.size.toDouble / semanticRelevant.size.toDouble
    )
}

/** The benchmark file, its known-failure list and the checker. The checker reads only the system's
  * outputs (response, bundle facts, semantic hits) and compares them with the labels and with
  * `P9Oracle`; it does not call rag's planner, resolver or verifier.
  */
object P9Bench {

  val Version: String = "benchmark-queries-v1"
  val File: String = "/benchmark/benchmark-queries-v1.jsonl"

  /** The tolerated-failure list in force. `benchmark-known-failures-v1` (P9-WO-02) and `-v2`
    * (repair 02) are kept unchanged as frozen records; `-v3` (repair 08, code review round 1
    * finding 8) supersedes v2 with the same entries plus each entry's recorded `failureMode`.
    */
  val KnownFailuresVersion: String = "benchmark-known-failures-v3"
  val KnownFailuresFile: String = "/benchmark/benchmark-known-failures-v3.jsonl"
  val KnownFailuresV2File: String = "/benchmark/benchmark-known-failures-v2.jsonl"
  val KnownFailuresV1File: String = "/benchmark/benchmark-known-failures-v1.jsonl"

  lazy val bytes: Array[Byte] = P9Oracle.resource(File)
  lazy val lines: Vector[String] =
    P9Oracle.text(bytes).split("\n").toVector.filter(_.trim.nonEmpty)
  lazy val header: ujson.Value = ujson.read(lines.head)
  lazy val items: Vector[BenchItem] = lines.tail.map(l => BenchItem(ujson.read(l)))

  lazy val knownBytes: Array[Byte] = P9Oracle.resource(KnownFailuresFile)
  lazy val knownLines: Vector[String] =
    P9Oracle.text(knownBytes).split("\n").toVector.filter(_.trim.nonEmpty)
  lazy val knownHeader: ujson.Value = ujson.read(knownLines.head)
  lazy val known: Vector[ujson.Value] = knownLines.tail.map(ujson.read(_))
  lazy val knownIds: Set[String] = known.map(_("id").str).toSet

  lazy val knownV2Bytes: Array[Byte] = P9Oracle.resource(KnownFailuresV2File)
  lazy val knownV2Lines: Vector[String] =
    P9Oracle.text(knownV2Bytes).split("\n").toVector.filter(_.trim.nonEmpty)

  lazy val knownV1Bytes: Array[Byte] = P9Oracle.resource(KnownFailuresV1File)
  lazy val knownV1Lines: Vector[String] =
    P9Oracle.text(knownV1Bytes).split("\n").toVector.filter(_.trim.nonEmpty)

  /** The recorded failure mode of a listed item (`benchmark-known-failures-v3`). */
  def failureMode(id: String): ujson.Value =
    known.find(_("id").str == id).map(_("failureMode")).getOrElse(sys.error(s"$id is not listed"))

  /** Whether `o` fails exactly as `id`'s recorded failure mode says (review round 1 finding 8): a
    * safe abstention with the recorded reason, summary, plan operations, names and resolutions, no
    * answer-bearing graph fact, no stated (VERIFIED or PARTIALLY_SUPPORTED) claim and no researcher
    * values. An answer, right or wrong, or any other abstention does not match. Read from the
    * system's outputs only.
    */
  def knownFailureCheck(id: String, o: RagOutcome): Check = {
    val m = failureMode(id)
    val kinds = P9Kit.facts(o).map(_._2.kind.toString).distinct
    Check.all(
      (m("kind").str == "SAFE_ABSTENTION") -> s"unknown failure kind ${m("kind").str}",
      o.abstained -> s"did not abstain (claims ${o.response.claims.map(_.verificationStatus).mkString(",")})",
      (o.abstentionReason.getOrElse("") == m("abstentionReason").str) ->
        s"abstention reason '${o.abstentionReason.getOrElse("-")}', recorded '${m("abstentionReason").str}'",
      (o.response.answer.summary == m("summary").str) ->
        s"summary '${o.response.answer.summary.take(300)}', recorded '${m("summary").str}'",
      (o.plan.toVector.flatMap(_.operations.map(_.toString)) == strs(m("operations"))) ->
        s"operations ${o.plan.toVector.flatMap(_.operations).mkString(",")}",
      (o.plan.toVector.flatMap(_.researcherNames) == strs(m("researcherNames"))) ->
        s"researcher names ${o.plan.toVector.flatMap(_.researcherNames).mkString(",")}",
      (o.resolutions.map(n =>
        s"${n.decision}:${n.resolved.map(_.researcherId).getOrElse("-")}:${n.candidates.size}"
      ) == strs(m("resolutions"))) -> s"resolutions ${o.resolutions.map(_.decision).mkString(",")}",
      kinds.forall(strs(m("graphFactKinds")).toSet) -> s"graph facts ${kinds.mkString(",")}",
      (P9Kit.stated(o).size == m("statedClaims").num.toInt) ->
        s"stated claims: ${P9Kit.stated(o).map(_.text.take(80)).mkString(" | ")}",
      (o.response.answer.researchers.size == m("answerResearchers").num.toInt) ->
        "researcher values reported"
    )
  }

  /** Record field to the core metric name a ranking reports. */
  val MetricName: Map[String, String] = Map(
    "distinctCoauthorCount" -> "DISTINCT_COAUTHOR_COUNT",
    "weightedDegree" -> "WEIGHTED_DEGREE",
    "publicationCount" -> "PUBLICATION_COUNT",
    "maximumCoauthorsOnOnePaper" -> "MAXIMUM_COAUTHORS_ON_ONE_PAPER",
    "averageCoauthorsPerPaper" -> "AVERAGE_COAUTHORS_PER_PAPER",
    "bridgeScore" -> "BRIDGE_SCORE",
    "coreness" -> "CORENESS"
  )

  private def strs(v: ujson.Value): Vector[String] = v.arr.map(_.str).toVector

  private def answerField(r: ResearcherAnswer, field: String): Option[Double] = field match {
    case "distinctCoauthorCount"      => Some(r.distinctCoauthorCount.toDouble)
    case "publicationCount"           => Some(r.publicationCount.toDouble)
    case "weightedDegree"             => Some(r.weightedDegree)
    case "averageCoauthorsPerPaper"   => Some(r.averageCoauthorsPerPaper)
    case "maximumCoauthorsOnOnePaper" => Some(r.maximumCoauthorsOnOnePaper.toDouble)
    case "bridgeScore"                => r.bridgeMetric.map(_.value)
    case _                            => None
  }

  def run(it: BenchItem): ItemResult = {
    val o = P9Kit.ask(P9Kit.sample(), it.question, constraints = it.constraints)
    evaluate(it, o)
  }

  def evaluate(it: BenchItem, o: RagOutcome): ItemResult = {
    val (g, a) =
      if (it.outcome == "ABSTAIN") abstention(it, o)
      else {
        val g = graphCheck(it, o)
        (g, answerCheck(it, o))
      }
    val relevant = it.semantic.getOrElse(Vector.empty)
    val hits = o.semanticContext.toVector.flatMap(_.hits.map(_.summaryId)).toSet
    ItemResult(it, o, g, a, relevant, relevant.filter(hits))
  }

  // ---- abstention ------------------------------------------------------------------------------

  private def abstention(it: BenchItem, o: RagOutcome): (Check, Check) = {
    val e = it.expected
    val cands = strs(e("candidates"))
    val identityOnly = P9Kit.facts(o).forall(_._2.isInstanceOf[IdentityFact])
    val identityIds = P9Kit.facts(o).collect { case (_, f: IdentityFact) => f.researcherId }.toSet
    val g = Check.all(
      identityOnly -> s"answer-bearing graph facts were retrieved: ${P9Kit.facts(o).map(_._2.kind).distinct.mkString(",")}",
      (e("reason").str != "AMBIGUOUS_NAME" || e.obj.contains("minCandidatesMentioned") || cands
        .forall(
          identityIds
        )) -> s"candidates not all retrieved: ${cands.filterNot(identityIds).mkString(",")}"
    )
    val text = (o.response.answer.summary +: o.response.claims.map(_.text)).mkString(" ")
    val mentioned = cands.filter(text.contains)
    val byIdAll = P9Kit.itemsById(o)
    val statedNonIdentity = P9Kit
      .stated(o)
      .filter(
        _.evidenceIds
          .exists(id => byIdAll.get(id).exists(_.evidenceType != EvidenceType.IDENTITY_RESOLUTION))
      )
    val minMentioned = e.obj.get("minCandidatesMentioned").map(_.num.toInt)
    val a = Check.all(
      o.abstained -> s"did not abstain (claims ${o.response.claims.map(_.verificationStatus).mkString(",")})",
      statedNonIdentity.isEmpty -> s"states non-identity claims: ${statedNonIdentity.map(_.text.take(80)).mkString(" | ")}",
      o.response.answer.researchers.isEmpty -> "researcher values reported",
      minMentioned.fold(mentioned.size == cands.size)(n => mentioned.size >= n) ->
        s"candidates not named: ${cands.filterNot(text.contains).mkString(",")}"
    )
    (g, a)
  }

  // ---- graph retrieval -------------------------------------------------------------------------

  private def rankingOk(e: ujson.Value, r: RankingFact): Vector[(Boolean, String)] = {
    val w = e("window").str
    val field = e("metricField").str
    val top = e("topValues").arr.map(_.num).toVector
    val must = strs(e("mustInclude")).toSet
    val ties = strs(e("boundaryTies")).toSet
    val ids = r.entries.map(_.researcherId)
    val stored = ids.map(id => P9Oracle.metric(id, w).flatMap(P9Oracle.value(_, field)))
    val pool = e.obj.get("candidates").map(strs(_).toSet)
    Vector(
      (r.metric == MetricName(field)) -> s"metric ${r.metric}",
      (r.window == w) -> s"window ${r.window}",
      (r.candidateCount == e(
        "candidateCount"
      ).num.toInt) -> s"candidateCount ${r.candidateCount}, expected ${e("candidateCount").num.toInt}",
      (r.entries.map(
        _.value
      ) == top) -> s"values ${r.entries.map(_.value).mkString(",")}, expected ${top.mkString(",")}",
      must.subsetOf(ids.toSet) -> s"missing ${(must -- ids).mkString(",")}",
      ids.forall(id =>
        must(id) || ties(id)
      ) -> s"not eligible: ${ids.filterNot(id => must(id) || ties(id)).mkString(",")}",
      stored
        .zip(r.entries)
        .forall((s, x) => s.contains(x.value)) -> "an entry value differs from its stored record",
      pool.forall(p =>
        ids.forall(p)
      ) -> s"outside the filter pool: ${pool.map(p => ids.filterNot(p).mkString(",")).getOrElse("")}"
    )
  }

  private def rankingFact(e: ujson.Value, o: RagOutcome): Option[(String, RankingFact)] =
    P9Kit.facts(o).collectFirst {
      case (id, r: RankingFact) if r.window == e("window").str => (id, r)
    }

  private def metricFact(o: RagOutcome, rid: String, w: String): Option[(String, MetricFact)] =
    P9Kit.facts(o).collectFirst {
      case (id, m: MetricFact) if m.researcherId == rid && m.window == w => (id, m)
    }

  private def metricOf(m: MetricFact, field: String): Option[Double] = field match {
    case "distinctCoauthorCount"      => Some(m.distinctCoauthorCount.toDouble)
    case "publicationCount"           => Some(m.publicationCount.toDouble)
    case "totalCoauthorOccurrences"   => Some(m.totalCoauthorOccurrences.toDouble)
    case "averageCoauthorsPerPaper"   => Some(m.averageCoauthorsPerPaper)
    case "maximumCoauthorsOnOnePaper" => Some(m.maximumCoauthorsOnOnePaper.toDouble)
    case "weightedDegree"             => Some(m.weightedDegree)
    case "bridgeScore"                => m.bridgeScore
    case "coreness"                   => m.coreness.map(_.toDouble)
    case _                            => None
  }

  private def pairFact(o: RagOutcome, a: String, b: String, w: String) =
    P9Kit.facts(o).collectFirst {
      case (id, c: CoauthorEdgeFact)
          if Set(c.researcherId, c.coauthorId) == Set(a, b) && c.window == w =>
        (id, c)
    }

  private def pathFact(o: RagOutcome, a: String, b: String, w: String) =
    P9Kit.facts(o).collectFirst {
      case (id, p: PathFact) if Set(p.sourceId, p.targetId) == Set(a, b) && p.window == w => (id, p)
    }

  def graphCheck(it: BenchItem, o: RagOutcome): Check = {
    val e = it.expected
    def str(k: String) = e(k).str
    it.kind match {
      case "RANKING" =>
        rankingFact(e, o) match {
          case None         => Check(false, "no ranking fact for the window")
          case Some((_, r)) => Check.all(rankingOk(e, r)*)
        }
      case "METRICS" =>
        metricFact(o, str("researcherId"), str("window")) match {
          case None         => Check(false, "no metric fact")
          case Some((_, m)) =>
            Check.all(e("values").obj.toVector.map { (k, v) =>
              metricOf(m, k).contains(v.num) -> s"$k ${metricOf(m, k)}, expected ${v.num}"
            }*)
        }
      case "TEAM" =>
        metricFact(o, str("researcherId"), str("window")) match {
          case None         => Check(false, "no metric fact")
          case Some((_, m)) =>
            Check.all(
              (m.maximumCoauthorsOnOnePaper == e(
                "maximumCoauthorsOnOnePaper"
              ).num.toLong) -> "team size",
              (m.maximumTeamWorkIds.sorted == strs(e("maximumTeamWorkIds"))) -> "team works"
            )
        }
      case "COAUTHORS" =>
        val got = P9Kit
          .facts(o)
          .collect {
            case (_, c: CoauthorEdgeFact)
                if c.researcherId == str("researcherId") && c.window == str("window") =>
              (c.coauthorId, c.jointPublicationCount)
          }
          .toSet
        val exp = e("coauthors").arr
          .map(c => (c("researcherId").str, c("jointPublicationCount").num.toLong))
          .toSet
        Check.all(
          (got == exp) -> s"coauthors got ${got.size} ${(got -- exp).mkString(",")}; missing ${(exp -- got).mkString(",")}"
        )
      case "PAIR" =>
        val Vector(a, b) = strs(e("researcherIds"))
        pairFact(o, a, b, str("window")) match {
          case None         => Check(false, "no coauthor-edge fact for the pair")
          case Some((_, c)) =>
            Check.all(
              (c.edgeId == str("edgeId")) -> s"edge ${c.edgeId}",
              (c.jointPublicationCount == e(
                "jointPublicationCount"
              ).num.toLong) -> s"joint ${c.jointPublicationCount}"
            )
        }
      case "EVIDENCE" =>
        val Vector(a, b) = strs(e("researcherIds"))
        val works = strs(e("supportingWorkIds"))
        val fromEdge = pairFact(o, a, b, str("window")).map(_._2.supportingWorkIds.sorted)
        val fromPath = pathFact(o, a, b, str("window")).toVector.flatMap(_._2.hops).collectFirst {
          case h if Set(h.fromId, h.toId) == Set(a, b) => h.supportingWorkIds.sorted
        }
        Check.all(
          (fromEdge.contains(works) || fromPath.contains(works)) ->
            s"supporting works: edge ${fromEdge.getOrElse(Vector.empty).mkString(",")} path ${fromPath.getOrElse(Vector.empty).mkString(",")}"
        )
      case "PATH" =>
        val (a, b, w) = (str("source"), str("target"), str("window"))
        pathFact(o, a, b, w) match {
          case None         => Check(false, "no path fact")
          case Some((_, p)) =>
            if (e("found").bool) {
              val ids =
                if (p.sourceId == a) p.sourceId +: p.hops.map(_.toId)
                else (p.sourceId +: p.hops.map(_.toId)).reverse
              Check.all(
                (p.status == "FOUND") -> s"status ${p.status}",
                p.distance.contains(e("distance").num.toInt) -> s"distance ${p.distance}",
                P9Oracle.isWalk(
                  ids,
                  a,
                  b,
                  w
                ) -> s"hops are not a walk of window edges: ${ids.mkString(">")}"
              )
            } else
              Check.all(
                Set("NO_PATH", "ENDPOINT_NOT_IN_GRAPH")(
                  p.status
                ) -> s"status ${p.status} (no path exists in the window)"
              )
        }
      case "COMPONENT" =>
        val ok = P9Kit.facts(o).exists {
          case (_, c: ComponentFact) =>
            c.researcherId == str("researcherId") && c.window == str(
              "window"
            ) && c.componentId == str(
              "componentId"
            ) && c.componentSize == e("componentSize").num.toLong
          case _ => false
        }
        Check.all(ok -> "no component fact with the stored ID and size")
      case "COMMUNITY" =>
        val own = P9Kit.facts(o).exists {
          case (_, c: CommunityFact) =>
            c.researcherId == str("researcherId") && c.window == str(
              "window"
            ) && c.communityId == str(
              "communityId"
            ) && c.communitySize == e("communitySize").num.toLong
          case _ => false
        }
        val nb = e.obj
          .get("neighbors")
          .map(_.arr.map(n => (n("communityId").str, n("coauthorCount").num.toLong)).toSet)
        val gotNb = P9Kit.facts(o).collectFirst {
          case (_, n: NeighborCommunitiesFact)
              if n.researcherId == str("researcherId") && n.window == str("window") =>
            n.neighbors.map(x => (x.communityId, x.coauthorCount)).toSet
        }
        Check.all(
          own -> "no community fact with the stored ID and size",
          nb.forall(x =>
            gotNb.contains(x)
          ) -> s"neighbour communities ${gotNb.getOrElse(Set.empty).mkString(",")}"
        )
      case "BRIDGE" =>
        P9Kit.facts(o).collectFirst {
          case (_, b: BridgeFact)
              if b.researcherId == str("researcherId") && b.window == str("window") =>
            b
        } match {
          case None    => Check(false, "no bridge fact")
          case Some(b) =>
            Check.all(
              (b.degree == e("degree").num.toLong) -> "degree",
              (b.crossCommunityDegree == e(
                "crossCommunityDegree"
              ).num.toLong) -> "crossCommunityDegree",
              (b.otherCommunitiesTouched == e(
                "otherCommunitiesTouched"
              ).num.toLong) -> "otherCommunitiesTouched",
              b.participationCoefficient.contains(
                e("participationCoefficient").num
              ) -> "participationCoefficient",
              b.sampledBetweenness.contains(e("sampledBetweenness").num) -> "sampledBetweenness"
            )
        }
      case "CORENESS" =>
        // the coreness record, or the researcher-metrics record that stores the same coreness
        val ok = P9Kit.facts(o).exists {
          case (_, c: CorenessFact) =>
            c.researcherId == str("researcherId") && c.window == str("window") && c.coreness == e(
              "coreness"
            ).num.toInt
          case (_, m: MetricFact) =>
            m.researcherId == str("researcherId") && m.window == str("window") && m.coreness
              .contains(e("coreness").num.toInt)
          case _ => false
        }
        Check.all(ok -> "no coreness or metric fact with the stored coreness")
      case "TEMPORAL" =>
        val rid = str("researcherId")
        val field = str("metricField")
        Check.all(
          e("byWindow").obj.toVector.map { (w, v) =>
            metricFact(o, rid, w).flatMap(x => metricOf(x._2, field)).contains(v.num) -> s"$w value"
          } ++ strs(e("missingWindows")).map(w =>
            metricFact(o, rid, w).isEmpty -> s"$w has a value"
          )*
        )
      case other => Check(false, s"unknown kind $other")
    }
  }

  // ---- end-to-end answer -----------------------------------------------------------------------

  def answerCheck(it: BenchItem, o: RagOutcome): Check = {
    val e = it.expected
    def str(k: String) = e(k).str
    def cites(p: EvidenceFact => Boolean) = P9Kit.verifiedCiting(o)(p)
    val base = Vector(!o.abstained -> s"abstained: ${o.abstentionReason.getOrElse("")}")
    val specific: Vector[(Boolean, String)] = it.kind match {
      case "RANKING" =>
        rankingFact(e, o) match {
          case None         => Vector(false -> "no ranking")
          case Some((_, r)) =>
            val researchers = o.response.answer.researchers
            val field = str("metricField")
            Vector(
              cites(_ == r).nonEmpty -> "no VERIFIED claim cites the ranking",
              (researchers.map(_.researcherId) == r.entries
                .map(_.researcherId)) -> "answer.researchers differ from the ranking",
              researchers.forall(x =>
                answerField(x, field).forall(v =>
                  P9Oracle
                    .metric(x.researcherId, str("window"))
                    .flatMap(P9Oracle.value(_, field))
                    .contains(v)
                )
              ) -> "a reported researcher value differs from its stored record"
            )
        }
      case "METRICS" | "TEAM" =>
        val rid = str("researcherId"); val w = str("window")
        val values: Vector[(String, Double)] =
          if (it.kind == "TEAM")
            Vector("maximumCoauthorsOnOnePaper" -> e("maximumCoauthorsOnOnePaper").num)
          else e("values").obj.toVector.map((k, v) => k -> v.num)
        val claims = cites {
          case m: MetricFact => m.researcherId == rid && m.window == w; case _ => false
        }
        values.map((k, v) =>
          claims.exists(c => P9Kit.writes(c.text, v)) -> s"no VERIFIED claim states $k $v"
        ) ++
          (if (it.kind == "TEAM")
             strs(e("maximumTeamWorkIds"))
               .map(wk => claims.exists(_.text.contains(wk)) -> s"team work $wk not stated")
           else Vector.empty)
      case "COAUTHORS" =>
        e("coauthors").arr.toVector.map { c =>
          val cid = c("researcherId").str
          cites {
            case x: CoauthorEdgeFact => x.coauthorId == cid && x.researcherId == str("researcherId")
            case _                   => false
          }.exists(
            _.text.contains(c("displayName").str)
          ) -> s"coauthor ${c("displayName").str} not stated"
        }
      case "PAIR" =>
        val Vector(a, b) = strs(e("researcherIds"))
        Vector(
          cites {
            case x: CoauthorEdgeFact =>
              Set(x.researcherId, x.coauthorId) == Set(a, b) && x.window == str("window")
            case _ => false
          }.exists(c =>
            P9Kit.writes(c.text, e("jointPublicationCount").num)
          ) -> "no VERIFIED claim states the joint publications"
        )
      case "EVIDENCE" =>
        val Vector(a, b) = strs(e("researcherIds"))
        val works = strs(e("supportingWorkIds"))
        Vector(
          cites {
            case x: CoauthorEdgeFact =>
              Set(x.researcherId, x.coauthorId) == Set(a, b) && x.supportingWorkIds.sorted == works
            case p: PathFact =>
              p.hops.exists(h =>
                Set(h.fromId, h.toId) == Set(a, b) && h.supportingWorkIds.sorted == works
              )
            case _ => false
          }.nonEmpty -> "no VERIFIED claim cites evidence listing the supporting works"
        )
      case "PATH" =>
        val (a, b, w) = (str("source"), str("target"), str("window"))
        val claims = cites {
          case p: PathFact => Set(p.sourceId, p.targetId) == Set(a, b) && p.window == w;
          case _           => false
        }
        if (e("found").bool)
          Vector(
            claims.exists(c =>
              P9Kit.writes(c.text, e("distance").num)
            ) -> "no VERIFIED claim states the path length"
          )
        else Vector(claims.nonEmpty -> "no VERIFIED claim states that no path exists")
      case "COMPONENT" =>
        Vector(
          cites { case c: ComponentFact => c.researcherId == str("researcherId"); case _ => false }
            .exists(c =>
              c.text.contains(str("componentId")) && P9Kit.writes(c.text, e("componentSize").num)
            ) -> "no VERIFIED claim states the component and its size"
        )
      case "COMMUNITY" =>
        Vector(
          cites { case c: CommunityFact => c.researcherId == str("researcherId"); case _ => false }
            .exists(c =>
              c.text.contains(str("communityId")) && P9Kit.writes(c.text, e("communitySize").num)
            ) -> "no VERIFIED claim states the community and its size"
        ) ++ e.obj.get("neighbors").toVector.flatMap(_.arr).map { n =>
          cites {
            case x: NeighborCommunitiesFact => x.researcherId == str("researcherId");
            case _                          => false
          }
            .exists(
              _.text.contains(n("communityId").str)
            ) -> s"neighbour community ${n("communityId").str} not stated"
        }
      case "BRIDGE" =>
        val claims = cites {
          case b: BridgeFact => b.researcherId == str("researcherId"); case _ => false
        }
        Vector(
          claims.exists(c =>
            P9Kit.writes(c.text, e("sampledBetweenness").num)
          ) -> "sampled betweenness not stated",
          claims.exists(c => P9Kit.writes(c.text, e("degree").num)) -> "direct degree not stated"
        )
      case "CORENESS" =>
        Vector(
          cites {
            case c: CorenessFact => c.researcherId == str("researcherId")
            case m: MetricFact   => m.researcherId == str("researcherId")
            case _               => false
          }.exists(c => P9Kit.writes(c.text, e("coreness").num)) -> "coreness not stated"
        )
      case "TEMPORAL" =>
        val rid = str("researcherId")
        e("byWindow").obj.toVector.map { (w, v) =>
          cites { case m: MetricFact => m.researcherId == rid && m.window == w; case _ => false }
            .exists(c =>
              c.text.contains(w) && P9Kit.writes(c.text, v.num)
            ) -> s"$w value not stated"
        } ++ strs(e("missingWindows")).map { w =>
          !P9Kit
            .stated(o)
            .exists(_.text.contains(w)) -> s"a claim states a value for $w, which has no record"
        }
      case other => Vector(false -> s"unknown kind $other")
    }
    Check.all((base ++ specific)*)
  }

  // ---- result lines ----------------------------------------------------------------------------

  def resultJson(r: ItemResult): String = {
    val o = r.outcome
    ujson.write(
      ujson.Obj(
        "id" -> r.item.id,
        "category" -> r.item.category,
        "question" -> r.item.question,
        "expectedOutcome" -> r.item.outcome,
        "expectedKind" -> r.item.kind,
        "pass" -> r.pass,
        "knownFailure" -> knownIds(r.item.id),
        "graphRetrievalPass" -> r.graph.pass,
        "graphRetrievalDetail" -> r.graph.detail,
        "answerPass" -> r.answer.pass,
        "answerDetail" -> r.answer.detail,
        "semanticRelevant" -> r.semanticRelevant,
        "semanticFound" -> r.semanticFound,
        "semanticRecall" -> r.semanticRecall.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
        "observed" -> ujson.Obj(
          "queryId" -> o.queryId,
          "abstained" -> o.abstained,
          "abstentionReason" -> o.abstentionReason.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
          "operations" -> o.plan.toVector.flatMap(_.operations.map(_.toString)),
          "researcherNames" -> o.plan.toVector.flatMap(_.researcherNames),
          "constraints" -> o.plan.fold[ujson.Value](ujson.Null)(p =>
            ujson.Obj(
              "yearFrom" -> p.constraints.yearFrom.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
              "yearTo" -> p.constraints.yearTo.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
              "topics" -> p.constraints.topics,
              "institutions" -> p.constraints.institutions
            )
          ),
          "resolutions" -> o.resolutions.map(n =>
            s"${n.decision}:${n.resolved.map(_.researcherId).getOrElse("-")}:${n.candidates.size}"
          ),
          "graphFacts" -> P9Kit.facts(o).map(_._2.kind),
          "graphTemplates" -> o.graphRetrieval.calls.map(_.template),
          "semanticIndexes" -> o.semanticRetrieval.indexes,
          "semanticHits" -> o.semanticRetrieval.hits,
          "semanticRejected" -> o.semanticRetrieval.rejected.size,
          "claimStatuses" -> o.response.claims.map(_.verificationStatus.toString),
          "answerResearchers" -> o.response.answer.researchers.map(_.researcherId),
          "summaryPrefix" -> o.response.answer.summary.take(300),
          "answerHash" -> o.audit.answerHash
        )
      )
    )
  }
}
