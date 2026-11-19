package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

/** P13B-ER1: the `firewall-artifact-v7` command, run through the TEST-ONLY entry against a
  * temporary root that holds byte copies of the frozen manifest, the queue and the approval record
  * at their canonical paths (nothing in the repository is written). No label file is read.
  */
class FirewallArtifactCliSpec extends munit.FunSuite {

  private val QueueRel = "modules/entity-resolution/review-queue/review-queue.jsonl"
  private val Rec = StratifiedSplit.ApprovalRecordPath

  private lazy val testRoot: Path = {
    val d = Files.createTempDirectory("er-firewall-cli").toRealPath()
    Vector(FirewallArtifact.SplitManifestPath, QueueRel, Rec).foreach { rel =>
      val t = d.resolve(rel)
      Files.createDirectories(t.getParent)
      Files.write(t, Files.readAllBytes(TestSupport.root.resolve(rel)))
    }
    d
  }

  private def run(args: Vector[String]): (Int, String) = {
    val (oldErr, oldOut) = (System.err, System.out)
    val err = new java.io.ByteArrayOutputStream
    System.setErr(new java.io.PrintStream(err, true, "UTF-8"))
    System.setOut(new java.io.PrintStream(new java.io.ByteArrayOutputStream, true, "UTF-8"))
    try {
      val code =
        SplitV7Cli.runForTests("firewall-artifact-v7", args, TestSupport.AllowTestOnly, testRoot)
      (code, err.toString(StandardCharsets.UTF_8))
    } finally { System.setErr(oldErr); System.setOut(oldOut) }
  }

  private def args(
      out: Path,
      manifest: String = FirewallArtifact.SplitManifestPath,
      queue: String = QueueRel
  ) =
    Vector(
      "--split-manifest",
      testRoot.resolve(manifest).toString,
      "--queue",
      testRoot.resolve(queue).toString,
      "--approval-record",
      testRoot.resolve(Rec).toString,
      "--out",
      out.toString
    )

  test("firewall-artifact-v7 writes the bundled artifact byte for byte; a rerun is idempotent") {
    val out = testRoot.resolve("out/adjudication-firewall-split-v7.json")
    val (code, err) = run(args(out))
    assertEquals(code, 0, err)
    val bundled = AdjudicationFirewall.resourceBytes.fold(e => fail(e), identity)
    assert(java.util.Arrays.equals(Files.readAllBytes(out), bundled))
    assertEquals(
      FirewallArtifact.sha256(Files.readAllBytes(out)),
      AdjudicationFirewall.PinnedArtifactSha256
    )
    assertEquals(run(args(out))._1, 0)
    // an existing DIFFERENT file is never replaced
    val other = testRoot.resolve("out/other.json")
    Files.writeString(other, "{}\n")
    assertEquals(run(args(other))._1, 1)
    assertEquals(Files.readString(other), "{}\n")
  }

  test("firewall-artifact-v7 refuses another manifest path, another queue and a missing flag") {
    val copy = "docs/other/split-manifest-v7.json"
    Files.createDirectories(testRoot.resolve(copy).getParent)
    Files.write(
      testRoot.resolve(copy),
      Files.readAllBytes(testRoot.resolve(FirewallArtifact.SplitManifestPath))
    )
    val (c1, e1) = run(args(testRoot.resolve("out/x1.json"), manifest = copy))
    assertEquals(c1, 1, e1)
    assert(e1.contains("canonical frozen manifest"), e1)
    val (c2, e2) =
      run(args(testRoot.resolve("out/x2.json"), queue = FirewallArtifact.SplitManifestPath))
    assertEquals(c2, 1, e2)
    assert(!Files.exists(testRoot.resolve("out/x1.json")))
    assert(!Files.exists(testRoot.resolve("out/x2.json")))
    assertEquals(run(args(testRoot.resolve("out/x3.json")).take(4))._1, 2)
  }
}
