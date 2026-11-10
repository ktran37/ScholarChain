package org.scholarchain.adversarial.erpipeline

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scholarchain.core.ResolutionTask
import org.scholarchain.entityresolution.review.{ReviewPair, Task}
import org.scholarchain.entityresolution.run.*

/** P5-WO-06b fixtures. Everything here is TEST-ONLY synthetic data written to temp directories or
  * kept in memory. Independent of the module's own test fixtures: queue lines are built from the
  * documented `review-queue-v1` format. Nothing here is a human label.
  */
object ErpKit {

  /** Runs `body`, capturing everything written to System.out and System.err (production code mixes
    * Scala `println` and `System.err.println`). Shared by the CLI-driving specs.
    */
  def captured[T](body: => T): (T, String) = {
    val oldOut = System.out
    val oldErr = System.err
    val buf = new java.io.ByteArrayOutputStream
    val ps = new java.io.PrintStream(buf, true, "UTF-8")
    System.setOut(ps)
    System.setErr(ps)
    try {
      val r = Console.withOut(ps)(Console.withErr(ps)(body))
      ps.flush()
      (r, buf.toString("UTF-8"))
    } finally {
      System.setOut(oldOut)
      System.setErr(oldErr)
    }
  }

  def tmp(prefix: String): Path = Files.createTempDirectory("erp-adv-" + prefix)

  def write(dir: Path, name: String, text: String): Path = {
    val p = dir.resolve(name)
    Files.createDirectories(p.getParent)
    Files.write(p, text.getBytes(StandardCharsets.UTF_8))
    p
  }

  /** A synthetic repository root (has build.sbt) so ResolveCli never walks into the real repo. */
  def fakeRoot(prefix: String): Path = {
    val d = tmp(prefix)
    write(d, "build.sbt", "// TEST-ONLY synthetic root\n")
    d
  }

  def mentionSide(
      source: String,
      rec: String,
      pos: Int,
      name: String,
      workKey: String,
      doi: Option[String] = None,
      authorCount: Int = 3,
      orcid: Option[String] = None,
      coauthors: Seq[String] = Nil,
      title: String = "A synthetic adversarial title",
      year: Int = 2020
  ): ujson.Obj = {
    val work = ujson.Obj(
      "workKey" -> workKey,
      "authorCount" -> authorCount,
      "title" -> title,
      "year" -> year
    )
    doi.foreach(d => work("doi") = d)
    val o = ujson.Obj(
      "ref" -> s"$source:$rec#$pos",
      "source" -> source,
      "sourceRecordId" -> rec,
      "position" -> pos,
      "ordinal" -> (pos - 1),
      "rawName" -> name,
      "coauthors" -> ujson.Arr.from(coauthors.map(c => ujson.Str(c): ujson.Value)),
      "work" -> work
    )
    orcid.foreach(x => o("rawOrcid") = x)
    o
  }

  def workSide(
      source: String,
      rec: String,
      doi: Option[String],
      title: String,
      year: Int = 2020,
      authors: Seq[String] = Seq("A. Author", "B. Writer")
  ): ujson.Obj = {
    val o = ujson.Obj(
      "ref" -> s"$source:$rec",
      "source" -> source,
      "sourceRecordId" -> rec,
      "title" -> title,
      "year" -> year,
      "authors" -> ujson.Arr.from(authors.map(a => ujson.Str(a): ujson.Value))
    )
    doi.foreach(d => o("doiRaw") = d)
    o
  }

  /** One valid `review-queue-v1` line; sides are put in canonical order by ref. */
  def line(
      task: Task,
      x: ujson.Obj,
      y: ujson.Obj,
      extra: Map[String, ujson.Value] = Map.empty
  ): String = {
    val (a, b) = if (x("ref").str <= y("ref").str) (x, y) else (y, x)
    val pid = ReviewPair.idOf(task, a("ref").str, b("ref").str)
    // A committed queue never has empty groupKeys (QueueIO refuses it, P5-WO-29 round 12 F4). Each
    // fixture pair gets its own key, so it stays its own split component, as before.
    val groupKey =
      (if (task == Task.WORK_RESOLUTION) "work" else "researcher") + ":" + pid
    val o = ujson.Obj(
      "schemaVersion" -> "review-queue-v1",
      "pairId" -> pid,
      "task" -> task.toString,
      "state" -> "UNREVIEWED",
      "synthetic" -> false,
      "countsTowardTarget" -> true,
      "categories" -> ujson.Arr(),
      "groupKeys" -> ujson.Arr(groupKey),
      "sideA" -> a,
      "sideB" -> b,
      "label" -> "",
      "reviewer" -> "",
      "reviewedAt" -> "",
      "adjudicationStatus" -> ""
    )
    extra.foreach((k, v) => o(k) = v)
    ujson.write(o)
  }

  def input(
      text: String,
      adj: Option[org.scholarchain.entityresolution.adjudicate.BoundedAdjudicator] = None,
      maxPairs: Option[Int] = None,
      decidedAt: String = "2026-11-06T00:00:00Z"
  ): ResolveInput =
    ResolveInput(text, "synthetic/queue.jsonl", "sha256:" + "0" * 64, decidedAt, adj, maxPairs)

  def resolve(text: String): ResolveOutput =
    Resolver.run(input(text)).fold(e => sys.error("resolve failed: " + e), identity)

  /** All decision JSON objects of a run, any outcome. */
  def decisions(o: ResolveOutput): Vector[ujson.Value] =
    o.files.toVector
      .filter(_._1.contains("decisions.jsonl"))
      .sortBy(_._1)
      .flatMap(_._2.linesIterator.filter(_.nonEmpty).map(ujson.read(_)))

  def decisionFor(o: ResolveOutput, pairId: String): ujson.Value =
    decisions(o).filter(_("provenance")("sourceRecordId").str == pairId) match {
      case Vector(d) => d
      case other     => sys.error(s"expected exactly one decision for $pairId, got ${other.size}")
    }

  def pairIdOf(task: Task, x: ujson.Obj, y: ujson.Obj): String = {
    val (a, b) = if (x("ref").str <= y("ref").str) (x, y) else (y, x)
    ReviewPair.idOf(task, a("ref").str, b("ref").str)
  }

  def conserved(c: TaskCounters): Boolean =
    c.input == c.accepted + c.rejected + c.unresolved + c.conflict + c.overflow + c.invalid

  val R: ResolutionTask = ResolutionTask.RESEARCHER_IDENTITY
  val W: ResolutionTask = ResolutionTask.WORK
}
