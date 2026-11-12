package org.scholarchain.spark

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import org.apache.spark.rdd.RDD
import org.scholarchain.core.*

/** Writes a minimized copy of a real Hadoop run and entity-resolution run for the committed test
  * fixture `src/test/resources/fixtures/real-minimized/` (see its `SOURCE.txt`). Test tooling only:
  * it brings the filtered subset (a handful of works) to the driver, guarded by a row limit.
  *
  * The subset is: the listed selected works, their all-source `works` records, `author-papers` and
  * `pair-candidates` rows, the venues they reference, the identity links of their positions, the
  * WORK links of their records, and every decision those links cite. The absolute prefix given by
  * `--strip-prefix` is removed from every line (local paths only appear in `provenance.inputPath`),
  * and every line is re-read with `Contracts.read` before it is written.
  */
object MinimizedFixtureTool {

  private val Limit = 2000

  def main(args: Array[String]): Unit = {
    val a = args.grouped(2).map(x => x(0) -> x(1)).toMap
    val works = a("--works").split(",").toSet
    val out = Paths.get(a("--out"))
    val strip = a("--strip-prefix")
    if (Files.exists(out)) sys.error(s"$out exists; refusing to overwrite")
    val session = SparkSessions.local("local[2]", "minimized-fixture", 2)
    try {
      val sc = session.sparkContext
      val h = HadoopRunInput(a("--hadoop-run-dir"), PartFormat.SequenceFile)
      val r = ResolutionRunInput(a("--resolution-run-dir"))
      val (runId, snapshot, _) = HadoopRunInput.check(sc, h)
      val (erRunId, _) = ResolutionRunInput.check(sc, r)
      val in = AnalyticsInputs.read(sc, h, r, 2, Drops(runId, snapshot))
      def small[T](rdd: RDD[T]): Vector[T] = {
        val xs = rdd.take(Limit + 1).toVector
        require(xs.size <= Limit, "subset too large for a fixture")
        xs
      }
      def clean(json: String): String = json.replace(strip, "")
      val selected = small(in.selectedWorks.filter(w => works(w.workId)))
      require(
        selected.map(_.workId).toSet == works,
        s"not all works are selected works: ${works -- selected.map(_.workId)}"
      )
      val positionKeys =
        selected.flatMap(w => w.authors.flatMap(m => Keys.resolverMentionId(w, m.ordinal))).toSet
      val recordKeys = selected.flatMap(Keys.resolverWorkMemberId).toSet
      val venueIds = selected.flatMap(_.venueId).toSet
      val identityLinks = small(in.identityLinks.filter(l => positionKeys(l.memberId)))
      val workLinks = small(in.workLinks.filter(l => recordKeys(l.memberId)))
      val decisionIds = (identityLinks ++ workLinks).flatMap(_.decisionIds).toSet
      val decisions = small(in.decisions.filter(d => decisionIds(d.decisionId)))

      val hDir = out.resolve("hadoop").resolve(snapshot).resolve(runId)
      def stream[T](
          name: String,
          rows: Vector[T],
          w: T => String,
          rd: String => Either[Vector[Violation], T]
      ): Unit = {
        val lines = rows.map(w).map(clean).sorted
        lines.foreach(l => require(rd(l).isRight, s"$name line does not read back: $l"))
        Files.createDirectories(hDir.resolve(name))
        Files.writeString(
          hDir.resolve(name).resolve("part-00000"),
          lines.map(_ + "\n").mkString,
          StandardCharsets.UTF_8
        )
      }
      def ok[T](t: T, e: Either[Vector[Violation], String]): String =
        e.fold(vs => sys.error(vs.toString), identity)
      stream(
        "selected-works",
        selected,
        x => ok(x, Contracts.write(x)),
        s => Contracts.read[WorkRecord](s)
      )
      stream(
        "works",
        small(in.allSourceWorks.filter(w => works(w.workId))),
        x => ok(x, Contracts.write(x)),
        s => Contracts.read[WorkRecord](s)
      )
      stream(
        "author-papers",
        small(in.authorPapers.filter(x => works(x.workId))),
        x => ok(x, Contracts.write(x)),
        s => Contracts.read[AuthorshipRecord](s)
      )
      stream(
        "pair-candidates",
        small(in.pairCandidates.filter(x => works(x.workId))),
        x => ok(x, Contracts.write(x)),
        s => Contracts.read[CoauthorPairCandidate](s)
      )
      stream(
        "venues",
        small(in.venues.filter(v => venueIds(v.venueId))),
        x => ok(x, Contracts.write(x)),
        s => Contracts.read[Venue](s)
      )
      stream(
        "topics",
        Vector.empty[Topic],
        x => ok(x, Contracts.write(x)),
        s => Contracts.read[Topic](s)
      )
      stream(
        "institutions",
        Vector.empty[Institution],
        x => ok(x, Contracts.write(x)),
        s => Contracts.read[Institution](s)
      )
      Files.writeString(
        hDir.resolve("_run-manifest.json"),
        s"""{"runId":"$runId","datasetSnapshot":"$snapshot","minimizedFrom":"$runId","note":"minimized copy for modules/spark tests; see SOURCE.txt"}""" + "\n"
      )
      Files.writeString(hDir.resolve("_SUCCESS"), "")

      val eDir = out.resolve("resolve").resolve(erRunId)
      def file(rel: String, lines: Vector[String]): Unit = {
        val p = eDir.resolve(rel)
        Files.createDirectories(p.getParent)
        Files.writeString(p, lines.map(clean).sorted.map(_ + "\n").mkString, StandardCharsets.UTF_8)
      }
      for (task <- ResolutionTask.values) {
        val links =
          (if (task == ResolutionTask.RESEARCHER_IDENTITY) identityLinks else workLinks).map(x =>
            ok(x, Contracts.write(x))
          )
        file(s"links/task=$task/canonical-links.jsonl", links)
        for (o <- MatchOutcome.values)
          file(
            s"decisions/task=$task/outcome=$o/decisions.jsonl",
            decisions
              .filter(d => d.task == task && d.outcome == o)
              .map(x => ok(x, Contracts.write(x)))
          )
      }
      Files.writeString(
        eDir.resolve("manifest.json"),
        s"""{"runId":"$erRunId","minimizedFrom":"$erRunId"}""" + "\n"
      )
      println(
        s"selected=${selected.size} identityLinks=${identityLinks.size} workLinks=${workLinks.size} decisions=${decisions.size}"
      )
      println(s"written: $out")
    } finally session.stop()
  }
}
