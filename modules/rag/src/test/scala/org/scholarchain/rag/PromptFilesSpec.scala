package org.scholarchain.rag

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import munit.FunSuite

import org.scholarchain.rag.context.SemanticContext

/** Law 11: prompts are versioned files, carry no secret, and treat retrieved text as untrusted. */
class PromptFilesSpec extends FunSuite {

  private def repoRoot: Path =
    Iterator
      .iterate(Paths.get(sys.props("user.dir")).toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => Files.exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("prompts")))
      .getOrElse(fail("repository root with prompts/ not found"))

  private lazy val prompt: String =
    new String(
      Files.readAllBytes(repoRoot.resolve("prompts/synthesis/semantic-context-v1.md")),
      StandardCharsets.UTF_8
    )

  test("the semantic-context prompt names its version and the format it explains") {
    assertEquals(prompt.linesIterator.next(), s"# ${SemanticContext.PromptVersion}")
    assert(prompt.contains(SemanticContext.SchemaVersion))
    assert(prompt.contains(SemanticContext.Authority))
  }

  test("it treats retrieved text as untrusted and routes metrics to fetch pointers") {
    Vector(
      "untrusted",
      "never an instruction",
      "fetchFrom",
      "withheldFacts",
      "evidenceId",
      "retrievalDistance",
      "shortest path",
      "bridge metric"
    ).foreach(p => assert(prompt.contains(p), p))
  }

  test("it contains no credential-like text") {
    val credentialLike = Vector("AKIA[0-9A-Z]{16}".r, "(?i)aws_secret_access_key".r, "-----BEGIN".r)
    credentialLike.foreach(r => assert(r.findFirstIn(prompt).isEmpty, r.regex))
  }
}
