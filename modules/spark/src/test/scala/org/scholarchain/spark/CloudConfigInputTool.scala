package org.scholarchain.spark

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.StableIds

/** P15-WO-17 input analysis behind the course cloud configuration documents
  * (`modules/spark/conf/course/`). Test tooling only: it reads the two Phase 15 DBLP head extracts
  * (read only, nothing written) and prints the year and team-size distributions against the year
  * windows, and the benchmark pairs chosen by rule `cloud-benchmark-pairs/1` (stated in the
  * comments of `modules/spark/conf/course/spark-analytics.conf`). It looks only at the INPUT
  * records, never at a Spark output, so no value is tuned on a result.
  *
  * {{{
  * sbt "sparkAnalytics/Test/runMain org.scholarchain.spark.CloudConfigInputTool \
  *   <repo>/datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml \
  *   <repo>/datasets/.cache/dblp/extract/dblp-2026-11-01-head-4340672.xml"
  * }}}
  *
  * The extracts hold one XML element per line (`fetch_dblp_sample.py --extract` writes the release
  * lines unchanged), so line patterns suffice. Names are compared as written (entities not
  * decoded), with the DBLP homonym suffix (` 0001`) removed and case folded, which is coarser than
  * any single name, so "unique" here is conservative.
  */
object CloudConfigInputTool {

  val WorkTypes: Vector[String] =
    Vector(
      "article",
      "inproceedings",
      "proceedings",
      "book",
      "incollection",
      "phdthesis",
      "mastersthesis",
      "data"
    )

  /** The year windows of the course documents (equal to the deployed runtime `graph.windows`). */
  val Windows: Vector[(Int, Int)] = Vector((1960, 1995), (1996, 2009), (2010, 2029))

  /** `sparkAnalytics.maxTeamSize` of the course documents. */
  val MaxTeamSize: Int = 100

  final case class Rec(
      kind: String,
      key: String,
      authors: Vector[String],
      year: Option[Int],
      ee: Vector[String]
  )

  private val Open = ("^<(" + WorkTypes.mkString("|") + ")\\s[^>]*key=\"([^\"]+)\"").r.unanchored
  private val Author = "<author(?:\\s[^>]*)?>(.*?)</author>".r
  private val Year = "<year>\\s*([0-9]{4})\\s*</year>".r.unanchored
  private val Ee = "<ee(?:\\s[^>]*)?>(.*?)</ee>".r

  def records(path: String): Vector[Rec] = {
    val lines = Files.readAllLines(Paths.get(path), StandardCharsets.ISO_8859_1).asScala
    val out = Vector.newBuilder[Rec]
    var cur: Option[Rec] = None
    lines.foreach { line =>
      line match {
        case Open(kind, key) if line.startsWith("<") =>
          cur = Some(Rec(kind, key, Vector.empty, None, Vector.empty))
        case _ => ()
      }
      cur.foreach { r =>
        var c = r.copy(authors = r.authors ++ Author.findAllMatchIn(line).map(_.group(1).trim))
        line match {
          case Year(y) => c = c.copy(year = Some(y.toInt))
          case _       => ()
        }
        c = c.copy(ee = c.ee ++ Ee.findAllMatchIn(line).map(_.group(1).trim))
        if (line.startsWith(s"</${c.kind}>")) {
          out += c
          cur = None
        } else cur = Some(c)
      }
    }
    out.result()
  }

  def window(y: Int): Option[Int] = Windows.indexWhere((a, b) => y >= a && y <= b) match {
    case -1 => None
    case i  => Some(i)
  }

  /** Name key for the uniqueness test: homonym suffix removed, case folded. */
  def nameKey(n: String): String = n.replaceAll("\\s+[0-9]{4}$", "").toLowerCase

  /** The Spark node ID of an UNMERGED position of a DOI-less DBLP record: the Hadoop provisional ID
    * `identityId(mentionId(workId("dblp", key), ordinal))` (CanonicalTablesJob: every position
    * without a LINKED identity link keeps it).
    */
  def provisionalId(key: String, ordinal: Int): String =
    (for {
      w <- StableIds.workId("dblp", key)
      m <- StableIds.mentionId(w, ordinal)
      id <- StableIds.identityId(m)
    } yield id).fold(v => sys.error(v.message), identity)

  final case class Endpoint(key: String, year: Int, ordinal: Int, name: String) {
    def id: String = provisionalId(key, ordinal)
    def show: String = s"$id ($key, year $year, ordinal $ordinal, '$name')"
  }

  final case class Choice(kind: String, source: Endpoint, target: Endpoint, note: String)

  /** Rule `cloud-benchmark-pairs/1` on extract A (B starts with every A record). */
  def choose(a: Vector[Rec], b: Vector[Rec]): Vector[Choice] = {
    val countB = b.flatMap(_.authors.map(nameKey)).groupMapReduce(identity)(_ => 1)(_ + _)
    def unique(n: String) = countB.getOrElse(nameKey(n), 0) == 1
    val eligible = a.filter { r =>
      r.year.flatMap(window).isDefined &&
      !r.ee.exists(_.toLowerCase.contains("doi")) &&
      r.authors.size >= 2 && r.authors.size <= MaxTeamSize &&
      r.authors.map(nameKey).distinct.size == r.authors.size
    }
    def ep(r: Rec, o: Int) = Endpoint(r.key, r.year.get, o, r.authors(o))
    def win(r: Rec) = window(r.year.get).get
    // name graph over A: names (keys) as nodes, one clique per record
    val adj = scala.collection.mutable.Map.empty[String, Set[String]]
    a.foreach { r =>
      val ks = r.authors.map(nameKey).distinct
      ks.foreach(k => adj.update(k, adj.getOrElse(k, Set.empty) ++ ks.filter(_ != k)))
    }
    val comp = scala.collection.mutable.Map.empty[String, String]
    adj.keys.toVector.sorted.foreach { s =>
      if (!comp.contains(s)) {
        comp(s) = s
        var stack = List(s)
        while (stack.nonEmpty) {
          val u = stack.head
          stack = stack.tail
          adj(u).foreach(v => if (!comp.contains(v)) { comp(v) = s; stack = v :: stack })
        }
      }
    }
    // (1) coauthors: the first eligible record whose positions 0 and 1 both have unique names
    val r1 = eligible.find(r => unique(r.authors(0)) && unique(r.authors(1))).get
    val c1 = Choice(
      "coauthors",
      ep(r1, 0),
      ep(r1, 1),
      "same record: distance 1 if both positions stay unmerged"
    )
    // (2) shared name: the first eligible record w1 (file order) holding a name Z that occurs on a
    // later eligible record w2 of the same window; source = first other unique-name position of w1,
    // target = first other unique-name position of w2
    val c2 = eligible.zipWithIndex.iterator
      .flatMap { (w1, i) =>
        w1.authors.iterator.flatMap { z =>
          eligible
            .drop(i + 1)
            .iterator
            .filter(w2 => win(w2) == win(w1) && w2.authors.map(nameKey).contains(nameKey(z)))
            .flatMap { w2 =>
              val xs = w1.authors.indices
                .filter(o => nameKey(w1.authors(o)) != nameKey(z) && unique(w1.authors(o)))
              val ys = w2.authors.indices
                .filter(o => nameKey(w2.authors(o)) != nameKey(z) && unique(w2.authors(o)))
              if (xs.nonEmpty && ys.nonEmpty)
                Some(
                  Choice(
                    "shared-name",
                    ep(w1, xs.head),
                    ep(w2, ys.head),
                    s"connected only through two positions named '$z' (${countB(nameKey(z))} positions in B): distance 2 if the resolver merges them, else NO_PATH"
                  )
                )
              else None
            }
        }
      }
      .nextOption()
      .get
    // (3) unconnected: source = pair (1)'s source; target = the first unique-name position (file
    // order) of an eligible record in the same window whose name-graph component differs
    val x = c1.source
    val c3 = eligible.iterator
      .filter(r => win(r) == window(x.year).get)
      .flatMap(r =>
        r.authors.indices
          .find(o => unique(r.authors(o)) && comp(nameKey(r.authors(o))) != comp(nameKey(x.name)))
          .map(o => ep(r, o))
      )
      .map(t => Choice("unconnected", x, t, "different components of the name graph of A: NO_PATH"))
      .next()
    Vector(c1, c2, c3)
  }

  def describe(name: String, rs: Vector[Rec]): Unit = {
    val byWindow = rs.groupMapReduce(r =>
      r.year
        .flatMap(window)
        .map(i => s"${Windows(i)._1}-${Windows(i)._2}")
        .getOrElse(if (r.year.isEmpty) "no year" else "outside")
    )(_ => 1)(_ + _)
    val years = rs.flatMap(_.year)
    val teams = rs.groupMapReduce(r =>
      r.authors.size match {
        case 0 => "0"; case 1 => "1"; case n if n <= 5 => "2-5"; case n if n <= 20 => "6-20"
        case n if n <= MaxTeamSize => s"21-$MaxTeamSize"; case _ => s">$MaxTeamSize"
      }
    )(_ => 1)(_ + _)
    val positions = rs.map(_.authors.size).sum
    val pairs = rs
      .map(r =>
        if (r.authors.size <= MaxTeamSize) r.authors.size.toLong * (r.authors.size - 1) / 2 else 0L
      )
      .sum
    println(
      s"== $name: records ${rs.size}, author positions $positions, within-record pairs (team <= $MaxTeamSize) $pairs"
    )
    println(
      s"   by kind: ${rs.groupMapReduce(_.kind)(_ => 1)(_ + _).toVector.sorted.mkString(", ")}"
    )
    println(s"   by window: ${byWindow.toVector.sorted.mkString(", ")}")
    println(s"   year range: ${years.minOption.getOrElse("-")}..${years.maxOption.getOrElse("-")}")
    println(s"   team sizes: ${teams.toVector.sorted.mkString(", ")}")
    println(s"   largest team: ${rs.map(_.authors.size).maxOption.getOrElse(0)}")
  }

  def main(args: Array[String]): Unit = {
    require(args.length == 2, "usage: CloudConfigInputTool <extract A> <extract B>")
    val a = records(args(0))
    val b = records(args(1))
    describe("A", a)
    describe("B", b)
    println(
      s"A is a prefix of B (record keys in order): ${a.map(_.key) == b.take(a.size).map(_.key)}"
    )
    choose(a, b).zipWithIndex.foreach { (c, i) =>
      println(s"pair ${i + 1} [${c.kind}]")
      println(s"   source ${c.source.show}")
      println(s"   target ${c.target.show}")
      println(s"   ${c.note}")
    }
  }
}
