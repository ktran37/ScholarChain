package org.scholarchain.hadoop

import java.nio.file.Path

import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.*

/** Output assertions shared by the in-process harness spec and the local-job-runner spec. */
object PipelineChecks {

  def rc(
      outDir: Path,
      attempt: Int = 1,
      reducers: Int = 3,
      inputs: Map[String, String] = Map.empty
  ): RunConfig = {
    val run = RunConfig
      .makeRunId("pipeline-test", "stage-a/1", "inputs", "cfg", attempt)
      .fold(e => throw new IllegalStateException(e), identity)
    RunConfig(
      runId = run,
      datasetSnapshot = "snapshot-2026-11-05",
      codeVersion = "hadoop-stage-a/1",
      sourceVersions = Map(
        "dblp" -> "2026-11-01",
        "openalex" -> "2026-11-04",
        "crossref" -> "2026-11-04",
        "orcid" -> "SYNTHETIC"
      ),
      inputPaths = inputs,
      outputRoot = outDir.toString,
      defaultReducers = reducers,
      dtdPath = TestSupport.dtdPath.toString
    )
  }

  def smallSplits(c: Configuration, bytes: Long): Configuration = {
    c.setLong("mapreduce.input.fileinputformat.split.maxsize", bytes)
    c.setLong("mapreduce.input.fileinputformat.split.minsize", 1L)
    c
  }

  /** Run metadata that legitimately differs between runs; removed before comparing outputs. */
  private val RunId = "\"runId\":\"run-[0-9a-f]{32}\"".r

  def logical(rows: Seq[(String, String)]): Seq[(String, String)] =
    rows.map((k, v) => (k, RunId.replaceAllIn(v, "\"runId\":\"-\""))).sorted

  def logicalLines(lines: Seq[String]): Seq[String] =
    lines.map(l => RunId.replaceAllIn(l, "\"runId\":\"-\"")).sorted

  /** Every row of an entity stream must read back through `Contracts.read` and be keyed by its id.
    */
  def checkWorks(rows: Seq[(String, String)]): Seq[WorkRecord] =
    rows.map { (k, v) =>
      val w =
        Contracts.read[WorkRecord](v).fold(vs => throw new AssertionError(vs.toString), identity)
      assertSame(k, w.workId, "works key is the workId")
      w
    }

  def checkMentions(rows: Seq[(String, String)]): Seq[AuthorMention] =
    rows.map { (k, v) =>
      val m =
        Contracts.read[AuthorMention](v).fold(vs => throw new AssertionError(vs.toString), identity)
      assertSame(k, m.mentionId, "mentions key is the mentionId")
      m
    }

  def assertSame(a: String, b: String, what: String): Unit =
    if (a != b) throw new AssertionError(s"$what: '$a' != '$b'")

  def rejectsOf(lines: Seq[String]): Seq[ujson.Value] = lines.map(ujson.read(_))
}
