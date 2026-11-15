package org.scholarchain.adversarial.runtime

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** P9-WO-02 (test-engineer): an independent reader of the frozen Phase 6/7 sample output files.
  *
  * Nothing here calls rag code. Files are read as bytes from the test classpath (rag's vendored
  * byte copies under `/fixtures/p7-wo-02b/`, and storage's originals under
  * `/fixtures/p7-wo-02b/<run>/`, both through the approved test-scope edges), CSV is parsed by the
  * small RFC 4180 parser below, JSON lines with ujson. It is the oracle the benchmark labels are
  * recomputed from (`P9BenchmarkLabelsSpec`) and the runner checks the system's values against.
  */
object P9Oracle {

  val Run: String = "run-9e35908d2405e70f02d7e11b7fb56137"
  val Snapshot: String = "snapshot-2026-11-05"
  val Windows: Vector[String] = Vector("1960-1995", "1996-2009", "2010-2029")

  /** The 16 Phase 9 fixture files and the semantic summaries, with the sha256 that
    * `modules/rag/src/test/resources/fixtures/SOURCE.txt` and storage's `SOURCE.txt` list.
    */
  val Pinned: Vector[(String, String)] = Vector(
    "neptune/AFFILIATED_WITH/part-00000.csv" -> "5a6d5a1f3913fc563b12512d9b25f242d91e83b6b4c7fe59c880bea832adcb0b",
    "neptune/AUTHORED/part-00000.csv" -> "797caa1bafebc6dd00978ffd13949f49f01abc6be02d686845bf174f79494e41",
    "neptune/COAUTHORED_WITH/part-00000.csv" -> "eb1cdc3295292ac254e62797d58633a873757d6947858fde45fdb624d59173c3",
    "neptune/HAS_TOPIC/part-00000.csv" -> "914106807422667914486a74eb3a12077b8dbe202a9a16af58792590397218ec",
    "neptune/Institution/part-00000.csv" -> "c589f4469bf830c0bd10a8457da3b90fc448f6147bbb6952f9618e67a5d0c0c0",
    "neptune/Researcher/part-00000.csv" -> "df7dd9c32eb0b64f3bd9314fbeb270b6d8094e1452273b13a2fe1f89f3d73540",
    "neptune/Topic/part-00000.csv" -> "5fb68ca7d20b8c873d05bbe1d5700367726712a07b95522a9d1d1d3d94d133f1",
    "neptune/Work/part-00000.csv" -> "f68ffa204c1cf7c20fc76f1f7be1eda8d37d9c2c9d3d19a1930b3add2c87ebfc",
    "jsonl/bridges/part-00000.jsonl" -> "d70fd945c5a0900f24a0fdef61b0018c38d2c1d1644c8f6d0eef0e139ff378b6",
    "jsonl/community-membership/part-00000.jsonl" -> "4a93e98954d5ff8e65e6d2395b22875100d9f51a60a15a1594f77e696ea3b75a",
    "jsonl/component-membership/part-00000.jsonl" -> "c648d43585d9d7b45bed06acaacd96f519ac952a1b5aa84f0cad07be1301d9ed",
    "jsonl/coreness/part-00000.jsonl" -> "bf2ba5d5541b46682286c5c7c42eb30f5577c4ecb9a989a99c4ebf5cc131c2f1",
    "jsonl/edge-support/part-00000.jsonl" -> "a5b867813d0a9debd6158d78e7301204e3c477566b355576781b4c755e5b3960",
    "jsonl/path-evidence/part-00000.jsonl" -> "c6a61a2577ba72b3ae238bb137d55da6deeb323612741856e6f6ee0e9d717527",
    "jsonl/researcher-metrics/part-00000.jsonl" -> "adb827565763f93580dc41a34d5ccf1602c43ed0facffe91c6cb2382600a610c",
    "jsonl/researcher-resolution/part-00000.jsonl" -> "fd4bfcd33dd0429c2992209336bd8e519ed44bd80c0674f46a09a60d46ce18f1",
    "semantic-summaries/part-00000.jsonl" -> "5b474b7f6efb90d98c1664910a801f6a192ebbb3f1db5f8a38be8d8825fdcd06"
  )

  /** rag's vendored copy (the files the runtime under test is loaded from). */
  def ragBytes(rel: String): Array[Byte] = resource(s"/fixtures/p7-wo-02b/$rel")

  /** storage's original copy (the source rag's copy was made from). */
  def storageBytes(rel: String): Array[Byte] =
    resource(
      if (rel.startsWith("semantic-summaries/")) s"/fixtures/p7-wo-02b/$Run/jsonl/$rel"
      else s"/fixtures/p7-wo-02b/$Run/$rel"
    )

  def resource(path: String): Array[Byte] = {
    val in = getClass.getResourceAsStream(path)
    require(in != null, s"missing test resource $path")
    try in.readAllBytes()
    finally in.close()
  }

  def sha256(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).map(b => f"${b & 0xff}%02x").mkString

  def text(bytes: Array[Byte]): String = new String(bytes, StandardCharsets.UTF_8)

  // ---- CSV (RFC 4180: quoted fields, "" escapes, commas and newlines inside quotes) ----------

  def parseCsv(s: String): Vector[Vector[String]] = {
    val rows = Vector.newBuilder[Vector[String]]
    var row = Vector.newBuilder[String]
    val cell = new StringBuilder
    var quoted = false
    var i = 0
    var any = false
    def endCell(): Unit = { row += cell.toString; cell.clear(); any = true }
    def endRow(): Unit = {
      if (any || cell.nonEmpty) { endCell(); rows += row.result() }
      row = Vector.newBuilder[String]; any = false
    }
    while (i < s.length) {
      val c = s.charAt(i)
      if (quoted) {
        if (c == '"' && i + 1 < s.length && s.charAt(i + 1) == '"') { cell += '"'; i += 1 }
        else if (c == '"') quoted = false
        else cell += c
      } else
        c match {
          case '"'  => quoted = true
          case ','  => endCell()
          case '\r' => ()
          case '\n' => endRow()
          case x    => cell += x
        }
      i += 1
    }
    endRow()
    rows.result()
  }

  /** Rows of a Neptune CSV layout as column name (type suffix dropped) to text. */
  def csv(layout: String): Vector[Map[String, String]] = {
    val rows = parseCsv(text(ragBytes(s"neptune/$layout/part-00000.csv")))
    val cols = rows.head.map(h => if (h.startsWith(":")) h else h.takeWhile(_ != ':'))
    rows.tail.filter(_.size == cols.size).map(r => cols.zip(r).toMap)
  }

  def jsonl(rel: String): Vector[ujson.Value] =
    text(ragBytes(rel)).split("\n").toVector.filter(_.trim.nonEmpty).map(ujson.read(_))

  // ---- tables ----------------------------------------------------------------------------------

  lazy val researchers: Vector[Map[String, String]] = csv("Researcher")
  lazy val name: Map[String, String] = researchers.map(r => r(":ID") -> r("displayName")).toMap
  lazy val norm: Map[String, String] = researchers.map(r => r(":ID") -> r("normalizedName")).toMap
  lazy val coauthored: Vector[Map[String, String]] = csv("COAUTHORED_WITH")
  lazy val authored: Vector[Map[String, String]] = csv("AUTHORED")
  lazy val affiliated: Vector[Map[String, String]] = csv("AFFILIATED_WITH")
  lazy val institutions: Map[String, Map[String, String]] =
    csv("Institution").map(r => r(":ID") -> r).toMap
  lazy val topics: Map[String, Map[String, String]] = csv("Topic").map(r => r(":ID") -> r).toMap
  lazy val hasTopic: Vector[Map[String, String]] = csv("HAS_TOPIC")

  lazy val metrics: Vector[ujson.Value] = jsonl("jsonl/researcher-metrics/part-00000.jsonl")
  lazy val resolution: Map[String, ujson.Value] =
    jsonl("jsonl/researcher-resolution/part-00000.jsonl").map(o => o("researcherId").str -> o).toMap
  lazy val components: Vector[ujson.Value] = jsonl("jsonl/component-membership/part-00000.jsonl")
  lazy val communities: Vector[ujson.Value] = jsonl("jsonl/community-membership/part-00000.jsonl")
  lazy val bridges: Vector[ujson.Value] = jsonl("jsonl/bridges/part-00000.jsonl")
  lazy val coreness: Vector[ujson.Value] = jsonl("jsonl/coreness/part-00000.jsonl")
  lazy val edgeSupport: Vector[ujson.Value] = jsonl("jsonl/edge-support/part-00000.jsonl")
  lazy val summaries: Vector[ujson.Value] = jsonl("semantic-summaries/part-00000.jsonl")

  def metricWindow(m: ujson.Value): String =
    s"${m("windowStartYear").num.toInt}-${m("windowEndYear").num.toInt}"

  def window(o: ujson.Value): String =
    s"${o("window")("startYear").num.toInt}-${o("window")("endYear").num.toInt}"

  def metric(rid: String, w: String): Option[ujson.Value] =
    metrics.find(m => m("researcherId").str == rid && metricWindow(m) == w)

  def record(rows: Vector[ujson.Value], rid: String, w: String): Option[ujson.Value] =
    rows.find(o => o("researcherId").str == rid && window(o) == w)

  /** The window pool: every researcher with a researcher-metrics record of the window. */
  def pool(w: String): Vector[String] =
    metrics.filter(metricWindow(_) == w).map(_("researcherId").str).distinct.sorted

  /** A stored number as a Double (`None` for JSON null). */
  def value(o: ujson.Value, field: String): Option[Double] =
    o.obj.get(field).flatMap {
      case ujson.Null => None
      case v          => Some(v.num)
    }

  def edges(w: String): Vector[Map[String, String]] = coauthored.filter(_("windowLabel") == w)

  def coauthorsOf(rid: String, w: String): Vector[(String, Long)] =
    edges(w).collect {
      case e if e(":START_ID") == rid => e(":END_ID") -> e("jointPublicationCount").toLong
      case e if e(":END_ID") == rid   => e(":START_ID") -> e("jointPublicationCount").toLong
    }

  def edgeBetween(a: String, b: String, w: String): Option[Map[String, String]] =
    edges(w).find(e => Set(e(":START_ID"), e(":END_ID")) == Set(a, b))

  def supportOf(edgeId: String): Vector[String] =
    edgeSupport.filter(_("edgeId").str == edgeId).map(_("workId").str).distinct.sorted

  /** Unweighted breadth-first distance over the window's COAUTHORED_WITH rows. */
  def distance(a: String, b: String, w: String): Option[Int] = {
    val adj = edges(w)
      .flatMap(e => Vector(e(":START_ID") -> e(":END_ID"), e(":END_ID") -> e(":START_ID")))
      .groupMap(_._1)(_._2)
    val seen = scala.collection.mutable.Map(a -> 0)
    val q = scala.collection.mutable.Queue(a)
    while (q.nonEmpty) {
      val x = q.dequeue()
      adj.getOrElse(x, Vector.empty).sorted.foreach { y =>
        if (!seen.contains(y)) { seen(y) = seen(x) + 1; q.enqueue(y) }
      }
    }
    seen.get(b)
  }

  /** True when `hops` (researcher IDs in order) is a walk of window edges from `a` to `b`. */
  def isWalk(ids: Vector[String], a: String, b: String, w: String): Boolean =
    ids.headOption.contains(a) && ids.lastOption.contains(b) &&
      ids.sliding(2).forall {
        case Vector(x, y) => edgeBetween(x, y, w).isDefined
        case _            => true
      }

  // ---- this suite's own name fold (labels only) ------------------------------------------------

  def fold(s: String): String = {
    val t = java.text.Normalizer
      .normalize(s, java.text.Normalizer.Form.NFKD)
      .replaceAll("\\p{M}+", "")
      .toLowerCase(java.util.Locale.ROOT)
    t.map(c => if (Character.isLetterOrDigit(c)) c else ' ')
      .split(' ')
      .filter(_.nonEmpty)
      .mkString(" ")
  }

  def byFoldedName(q: String): Vector[String] =
    name.keys.filter(r => norm(r) == fold(q)).toVector.sorted

  def bySurname(s: String): Vector[String] =
    name.keys.filter(r => norm(r).split(' ').last == fold(s)).toVector.sorted

  def byInitialSurname(q: String): Vector[String] = {
    val toks = fold(q).split(' ').toVector
    val (givenNames, sur) = (toks.dropRight(1), toks.last)
    name.keys
      .filter { r =>
        val ct = norm(r).split(' ').toVector
        ct.last == sur && givenNames
          .zip(ct.dropRight(1))
          .forall((a, b) => a == b || (a.length == 1 && b.startsWith(a)))
      }
      .toVector
      .sorted
  }

  // ---- filters ---------------------------------------------------------------------------------

  def topicPool(label: String, w: String): Vector[String] = {
    val Array(lo, hi) = w.split("-").map(_.toInt)
    val tids = topics.collect { case (id, t) if t("normalizedLabel") == label => id }.toSet
    val works = hasTopic.filter(h => tids(h(":END_ID"))).map(_(":START_ID")).toSet
    authored
      .filter(a => works(a(":END_ID")) && { val y = a("year").toInt; y >= lo && y <= hi })
      .map(_(":START_ID"))
      .distinct
      .sorted
  }

  def institutionPool(normName: String, w: String): Vector[String] = {
    val Array(lo, hi) = w.split("-").map(_.toInt)
    val iids = institutions.collect { case (id, i) if i("normalizedName") == normName => id }.toSet
    val in = pool(w).toSet
    affiliated
      .filter(a => iids(a(":END_ID")) && a("firstYear").toInt <= hi && a("lastYear").toInt >= lo)
      .map(_(":START_ID"))
      .filter(in)
      .distinct
      .sorted
  }

  // ---- semantic relevance ----------------------------------------------------------------------

  private def sumWindow(s: ujson.Value): Option[String] = s("window") match {
    case ujson.Null => None
    case w          => Some(s"${w("startYear").num.toInt}-${w("endYear").num.toInt}")
  }

  def profileSummaries(rid: String, w: String): Vector[String] =
    summaries
      .filter(s =>
        s("kind").str == "RESEARCHER_PROFILE" && s("subjectIds").arr.map(_.str).toVector == Vector(
          rid
        ) && sumWindow(s).contains(w)
      )
      .map(_("summaryId").str)
      .sorted

  def summaryKind(summaryId: String): Option[String] =
    summaries.find(_("summaryId").str == summaryId).map(_("kind").str)
}
