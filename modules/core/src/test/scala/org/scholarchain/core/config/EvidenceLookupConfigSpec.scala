package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{ScholarPickler, TestSupport, Violation, ViolationCode}

import ViolationCode.*
import ConfigFixtures.*

/** P15-WO-11: the configuration key `dynamoDb.evidenceLookup` (logical table `EvidenceLookup`,
  * environment `SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_LOOKUP`), added in place and additively to
  * `config-v1`. Binding names: `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-
  * lookup.md`; the physical name and the environment variable are set by Terraform
  * (`infra/terraform/modules/dynamodb/main.tf`, config_key `evidenceLookup`).
  *
  * Every table name here is fictional (`example-*`, `scholarchain-course-*`).
  */
class EvidenceLookupConfigSpec extends FunSuite with TestSupport {

  private val Path = "dynamoDb.evidenceLookup"
  private val Env = "SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_LOOKUP"
  private val CourseName = "scholarchain-course-evidence-lookup"

  private def resolve(
      tree: ujson.Value,
      env: Map[String, String] = Map.empty
  ): Either[Vector[Violation], ScholarChainConfig] =
    ConfigResolver.resolve(Vector(ConfigLayer("test", tree)), env)

  private def violations(r: Either[Vector[Violation], ScholarChainConfig]): Vector[Violation] =
    r.left.getOrElse(fail(s"expected violations, got: $r"))

  private def fullWithLookup(name: String): ujson.Value = {
    val t = fullSampleTree
    t("dynamoDb")("evidenceLookup") = ujson.Str(name)
    t
  }

  // ---- contract names -------------------------------------------------------------------------

  test("the configuration key and the logical table ID are the binding names") {
    assertEquals(DynamoDbConfig.EvidenceLookupTable, ("evidenceLookup", "EvidenceLookup"))
    val spec = ConfigSchema.spec(Vector("dynamoDb", "evidenceLookup")).getOrElse(fail("no spec"))
    assertEquals(spec.envName, Env)
    assertEquals(spec.kind, FieldKind.Text)
    assert(!spec.required)
    assert(spec.envOverridable)
    // Optional and NOT required with the dynamoDb section, like queryJob and idempotencyKey.
    assertEquals(spec.requiredWithSection, None)
  }

  test("the field is declared after the query runtime tables and defaults to None") {
    assertEquals(sampleDynamoDb.productElementNames.toVector.last, "evidenceLookup")
    assertEquals(sampleDynamoDb.evidenceLookup, None)
    assertEquals(sampleDynamoDb.evidenceLookupByLogicalId, Map.empty[String, String])
  }

  // ---- compatibility --------------------------------------------------------------------------

  test("an earlier dynamoDb section without evidenceLookup still loads, to None") {
    val t = fullSampleTree
    t("dynamoDb").obj.remove("evidenceLookup")
    val d = okAll(resolve(t)).dynamoDb.getOrElse(fail("no dynamoDb"))
    assertEquals(d.evidenceLookup, None)
    assertEquals(d, fullSample.dynamoDb.get.copy(evidenceLookup = None))
  }

  test("a document with no dynamoDb section has no evidenceLookup and no violation") {
    val c = okAll(resolve(sampleTree))
    assertEquals(c.dynamoDb, None)
  }

  // ---- positive -------------------------------------------------------------------------------

  test("the full document sets it; the lookup view maps EvidenceLookup to the physical name") {
    val d = okAll(resolve(fullSampleTree)).dynamoDb.getOrElse(fail("no dynamoDb"))
    assertEquals(d.evidenceLookup, Some("example-evidence-lookup"))
    assertEquals(d.evidenceLookupByLogicalId, Map("EvidenceLookup" -> "example-evidence-lookup"))
  }

  test("the environment variable the Terraform task environment carries sets it") {
    val c = okAll(resolve(fullSampleTree, Map(Env -> CourseName)))
    assertEquals(c.dynamoDb.flatMap(_.evidenceLookup), Some(CourseName))
    assertEquals(
      c.dynamoDb.map(_.evidenceLookupByLogicalId),
      Some(Map("EvidenceLookup" -> CourseName))
    )
  }

  test("a later HOCON document overrides it") {
    val c = okAll(
      ConfigLoader.load(
        Vector(
          ConfigDocument("application.conf", ujson.write(fullSampleTree)),
          ConfigDocument(
            "application-dev.conf",
            "dynamoDb.evidenceLookup = \"dev.evidence_lookup-2\""
          )
        ),
        HoconDocumentParser,
        Map.empty
      )
    )
    assertEquals(c.dynamoDb.flatMap(_.evidenceLookup), Some("dev.evidence_lookup-2"))
  }

  test("evidenceLookup alone makes the dynamoDb section present: the sixteen are required") {
    val vs = violations(resolve(sampleTree, Map(Env -> CourseName)))
    assertEquals(
      vs.map(v => (v.code, v.path)),
      DynamoDbConfig.Tables.map((f, _) => (MISSING_FIELD, s"dynamoDb.$f"))
    )
  }

  // ---- negative -------------------------------------------------------------------------------

  test("evidenceLookup follows the DynamoDB table name rule") {
    Seq("ab", "has space", "slash/name", "a" * 256, "").foreach { name =>
      val vs = violations(resolve(fullWithLookup(name)))
      assert(
        vs.exists(v => v.code == INVALID_VALUE && v.path == Path),
        s"'$name': ${vs.mkString("; ")}"
      )
    }
    Seq("abc", "a" * 255, "A.b_c-9").foreach { name =>
      assertEquals(
        okAll(resolve(fullWithLookup(name))).dynamoDb.flatMap(_.evidenceLookup),
        Some(name)
      )
    }
  }

  test("evidenceLookup must differ from every other dynamoDb name: one violation per clash") {
    Seq("example-run-ledger", "example-evidence-bundle", "example-query-job").foreach { name =>
      val vs = violations(resolve(fullWithLookup(name)))
      assertEquals(
        vs.map(v => (v.code, v.path)),
        Vector((INCONSISTENT_RECORD, "dynamoDb")),
        s"$name: ${vs.mkString("; ")}"
      )
    }
  }

  test("a rejected evidenceLookup value is never echoed") {
    val sentinel = "SENTINEL-WO11-CFG"
    val vs = violations(resolve(fullWithLookup(s"$sentinel x")))
    assertEquals(vs.map(_.path), Vector(Path))
    vs.foreach(v => assert(!v.toString.contains(sentinel), v.toString))
  }

  // ---- views ----------------------------------------------------------------------------------

  test("EvidenceLookup stays out of the sixteen-table and query runtime views") {
    val d = fullSample.dynamoDb.get
    assertEquals(d.byFieldName.size, 16)
    assertEquals(d.physicalByLogicalId.size, 16)
    assert(!d.physicalByLogicalId.contains("EvidenceLookup"))
    assert(!DynamoDbConfig.LogicalTableIds.contains("EvidenceLookup"))
    assertEquals(DynamoDbConfig.LogicalTableIds.size, 16)
    assert(!d.queryRuntimeByLogicalId.contains("EvidenceLookup"))
    assertEquals(DynamoDbConfig.QueryRuntimeTables.map(_._2), Vector("QueryJob", "IdempotencyKey"))
  }

  // ---- serialization --------------------------------------------------------------------------

  test("round trip through the codec and the resolver, set and unset") {
    val set = fullSample.dynamoDb.get
    val unset = set.copy(evidenceLookup = None)
    Seq(set, unset).foreach(d =>
      assertEquals(ScholarPickler.read[DynamoDbConfig](ScholarPickler.write(d)), d)
    )
    assertEquals(resolve(ujson.read(ScholarPickler.write(fullSample))), Right(fullSample))
    val wire = ujson.read(ScholarPickler.write(unset))
    assertEquals(wire("evidenceLookup"), ujson.Null)
    assertEquals(
      ujson.read(ScholarPickler.write(set))("evidenceLookup"),
      ujson.Str("example-evidence-lookup")
    )
  }
}
