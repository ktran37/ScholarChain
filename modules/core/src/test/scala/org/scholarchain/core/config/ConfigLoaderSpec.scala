package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{TestSupport, Violation, ViolationCode}

import scala.util.control.NonFatal

import ViolationCode.*
import ConfigFixtures.*

/** The file-reading seam. Core does no I/O: a caller reads the document text and passes it with a
  * `ConfigDocumentParser`. The HOCON parser exists (`HoconDocumentParser`, approved in
  * `docs/agent-runs/phase-03/human-gate-library-typesafeConfig.md`, tested in its own spec);
  * `ConfigDocumentParser.Unavailable` is kept for callers that have no parser. These tests use a
  * test-only parser for JSON text, independent of the HOCON library, and prove that the seam, the
  * precedence order, and the failure modes work end to end.
  */
class ConfigLoaderSpec extends FunSuite with TestSupport {

  /** Test-only stand-in for a HOCON or YAML parser: JSON is accepted by both formats. */
  private object JsonTextParser extends ConfigDocumentParser {
    def parse(documentName: String, text: String): Either[Vector[Violation], ujson.Value] =
      try Right(ujson.read(text))
      catch {
        case NonFatal(_) =>
          Left(Vector(Violation(MALFORMED_JSON, documentName, "document is not parseable")))
      }
  }

  test("the unavailable parser reports the missing library once, not a crash") {
    val result = ConfigLoader.load(
      Vector(ConfigDocument("application.conf", "x"), ConfigDocument("application-dev.conf", "y")),
      ConfigDocumentParser.Unavailable,
      Map.empty
    )
    val vs = result.left.getOrElse(fail("expected violations"))
    assertEquals(vs.map(_.code), Vector(CONFIG_PARSER_UNAVAILABLE))
    assert(vs.head.message.contains("approval"), vs.head.message)
  }

  test("documents are parsed by the injected parser and resolved in order") {
    val base = ConfigDocument("application.conf", sampleJson)
    val dev = ConfigDocument("application-dev.conf", """{"neptune": {"port": 9000}}""")
    val result = ConfigLoader.load(Vector(base, dev), JsonTextParser, Map.empty)
    assertEquals(result.map(_.neptune.port), Right(9000))
    assertEquals(result.map(_.copy(neptune = sample.neptune)), Right(sample))
  }

  test("the environment overlay applies on top of loaded documents") {
    val result = ConfigLoader.load(
      Vector(ConfigDocument("application.conf", sampleJson)),
      JsonTextParser,
      Map("SCHOLARCHAIN_RETRIEVAL_GRAPH_LIMIT" -> "250", "RAW_BUCKET" -> "unused")
    )
    assertEquals(result.map(_.retrieval.graphLimit), Right(250))
  }

  test("a parse failure names the document and stops before resolving") {
    val result = ConfigLoader.load(
      Vector(ConfigDocument("application.conf", sampleJson), ConfigDocument("broken.conf", "{")),
      JsonTextParser,
      Map.empty
    )
    val vs = result.left.getOrElse(fail("expected violations"))
    assertEquals(vs.map(_.path), Vector("broken.conf"))
  }

  test("every parse failure is reported, not only the first") {
    val result = ConfigLoader.load(
      Vector(ConfigDocument("a.conf", "{"), ConfigDocument("b.conf", "[")),
      JsonTextParser,
      Map.empty
    )
    assertEquals(result.left.map(_.map(_.path)), Left(Vector("a.conf", "b.conf")))
  }

  test("a parsed document that violates the schema is reported by the resolver") {
    val result = ConfigLoader.load(
      Vector(ConfigDocument("application.conf", """{"schemaVersion": "config-v2"}""")),
      JsonTextParser,
      Map.empty
    )
    assert(codesOf(result).contains(UNSUPPORTED_SCHEMA_VERSION))
  }

  private def violationSet(result: Either[Vector[Violation], ScholarChainConfig]) =
    result.left.getOrElse(fail("expected violations")).map(v => (v.code, v.path))

  test("no document at all is exactly one MISSING_FIELD per required field") {
    val result = ConfigLoader.load(Vector.empty, JsonTextParser, Map.empty)
    val expected = ConfigSchema.fields.filter(_.required).map(f => (MISSING_FIELD, f.dotted))
    assertEquals(violationSet(result).sortBy(_._2), expected.sortBy(_._2))
  }

  test("a custom parser can be a lambda: the seam is one method") {
    val constant: ConfigDocumentParser = (_, _) => Right(sampleTree)
    val result = ConfigLoader.load(Vector(ConfigDocument("x", "ignored")), constant, Map.empty)
    assertEquals(result, Right(sample))
  }

  // ---- F5: an environment-only entry point ----------------------------------------------------

  /** One environment variable per overridable field that the sample tree sets. */
  private def environmentFor(tree: ujson.Value, withReferences: Boolean): Map[String, String] =
    ConfigSchema.fields
      .filter(f => f.envOverridable && (withReferences || f.required))
      .flatMap { f =>
        f.path
          .foldLeft[Option[ujson.Value]](Some(tree)) {
            case (Some(o: ujson.Obj), key) => o.obj.get(key)
            case _                         => None
          }
          .map(f -> _)
      }
      .map { (f, v) =>
        val text = f.kind match {
          case FieldKind.Windows =>
            v.arr.map(w => s"${w("startYear").num.toInt}-${w("endYear").num.toInt}").mkString(",")
          case FieldKind.Text                     => v.str
          case FieldKind.Integer | FieldKind.Long => v.num.toLong.toString
          case FieldKind.Decimal                  => v.num.toString
        }
        f.envName -> text
      }
      .toMap

  test("a complete environment alone builds the configuration, with no document and no parser") {
    val env = environmentFor(sampleTree, withReferences = true)
    assertEquals(ConfigLoader.fromEnvironment(env), Right(sample))
    val full = environmentFor(fullSampleTree, withReferences = true)
    assertEquals(full.size, ConfigSchema.fields.count(_.envOverridable))
    assertEquals(ConfigLoader.fromEnvironment(full), Right(fullSample))
  }

  test("an environment-only dynamoDb section reports each missing table variable by name") {
    val env = environmentFor(sampleTree, withReferences = true) +
      ("SCHOLARCHAIN_DYNAMO_DB_RUN_LEDGER" -> "example-run-ledger")
    val vs = ConfigLoader.fromEnvironment(env).left.getOrElse(fail("expected violations"))
    val expected = DynamoDbConfig.Tables.map(_._1).filterNot(_ == "runLedger")
    assertEquals(vs.map(v => (v.code, v.path)), expected.map(f => (MISSING_FIELD, s"dynamoDb.$f")))
    assert(
      vs.exists(_.message.contains("SCHOLARCHAIN_DYNAMO_DB_WORK_TOPIC_LINKS")),
      vs.mkString("; ")
    )
  }

  test("the optional references are optional in an environment-only configuration") {
    val env = environmentFor(sampleTree, withReferences = false)
    assertEquals(
      ConfigLoader.fromEnvironment(env),
      Right(sample.copy(secrets = SecretsConfig(None, None)))
    )
  }

  test("an environment-only configuration reports each missing variable by name") {
    val env = environmentFor(sampleTree, withReferences = true) - "SCHOLARCHAIN_NEPTUNE_PORT"
    val vs = ConfigLoader.fromEnvironment(env).left.getOrElse(fail("expected violations"))
    assertEquals(vs.map(v => (v.code, v.path)), Vector((MISSING_FIELD, "neptune.port")))
    assert(vs.head.message.contains("SCHOLARCHAIN_NEPTUNE_PORT"), vs.head.message)
  }

  test(
    "an empty environment is exactly one MISSING_FIELD per required field except schemaVersion"
  ) {
    val expected = ConfigSchema.fields
      .filter(f => f.required && f.dotted != "schemaVersion")
      .map(f => (MISSING_FIELD, f.dotted))
    val result = ConfigLoader.fromEnvironment(Map.empty)
    assertEquals(violationSet(result).sortBy(_._2), expected.sortBy(_._2))
  }

  test(
    "the environment-only entry point ignores a schema version variable and applies value rules"
  ) {
    val env = environmentFor(sampleTree, withReferences = true) +
      ("SCHOLARCHAIN_SCHEMA_VERSION" -> "config-v9") + ("SCHOLARCHAIN_NEPTUNE_PORT" -> "0")
    val vs = ConfigLoader.fromEnvironment(env).left.getOrElse(fail("expected violations"))
    assertEquals(vs.map(v => (v.code, v.path)), Vector((INVALID_VALUE, "neptune.port")))
  }
}
