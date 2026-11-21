package org.scholarchain.core.config

import munit.FunSuite

/** The configuration schema: the one list of fields, their types, and their environment names. */
class ConfigSchemaSpec extends FunSuite {

  test("environment variable names are SCHOLARCHAIN_ plus the upper-snake path") {
    assertEquals(
      ConfigSchema.envName(Vector("neptune", "queryTimeoutMs")),
      "SCHOLARCHAIN_NEPTUNE_QUERY_TIMEOUT_MS"
    )
    assertEquals(
      ConfigSchema.envName(Vector("s3Vectors", "indexes", "topicInstitutions")),
      "SCHOLARCHAIN_S3_VECTORS_INDEXES_TOPIC_INSTITUTIONS"
    )
    assertEquals(
      ConfigSchema.envName(Vector("application", "awsAccountId")),
      "SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID"
    )
    assertEquals(
      ConfigSchema.envName(Vector("entityResolution", "llmBandMin")),
      "SCHOLARCHAIN_ENTITY_RESOLUTION_LLM_BAND_MIN"
    )
    assertEquals(
      ConfigSchema.envName(Vector("models", "embeddingModel")),
      "SCHOLARCHAIN_MODELS_EMBEDDING_MODEL"
    )
  }

  test("environment names are unique across the schema") {
    val names = ConfigSchema.fields.filter(_.envOverridable).map(_.envName)
    assertEquals(names.distinct.size, names.size)
    names.foreach(n => assert(n.matches("SCHOLARCHAIN_[A-Z0-9_]+"), n))
  }

  test("the schema version is required and is not overridable from the environment") {
    val spec = ConfigSchema.fields.find(_.dotted == "schemaVersion").get
    assert(spec.required)
    assert(!spec.envOverridable)
  }

  test("only the secret references, the P7-WO-01e and the P13B-B3 values are optional") {
    val dynamoDb = DynamoDbConfig.Tables.map((f, _) => s"dynamoDb.$f").toSet
    assertEquals(
      ConfigSchema.fields.filterNot(_.required).map(_.dotted).toSet,
      Set(
        "secrets.modelEndpointSecretId",
        "secrets.openSearchSecretId",
        "secrets.apiTokenSecretId",
        "storage.reportsBucket",
        "storage.logsBucket",
        "neptune.loaderRoleArn",
        "s3Vectors.dimension",
        "s3Vectors.distanceMetric"
      ) ++ dynamoDb ++ LiveClientConfigSpec.AddedPaths + "dynamoDb.evidenceLookup" // P15-WO-11
    )
    // Only the dynamoDb names are required with their section.
    assertEquals(
      ConfigSchema.fields.filter(_.requiredWithSection.isDefined).map(_.dotted).toSet,
      dynamoDb
    )
    assert(
      ConfigSchema.fields
        .filter(_.requiredWithSection.isDefined)
        .forall(_.requiredWithSection.contains(Vector("dynamoDb")))
    )
  }

  test("requiredWithSection must name a proper prefix of an optional field's path") {
    val path = Vector("dynamoDb", "runLedger")
    intercept[IllegalArgumentException](
      FieldSpec(
        path,
        FieldKind.Text,
        required = true,
        requiredWithSection = Some(Vector("dynamoDb"))
      )
    )
    intercept[IllegalArgumentException](
      FieldSpec(path, FieldKind.Text, required = false, requiredWithSection = Some(path))
    )
    intercept[IllegalArgumentException](
      FieldSpec(path, FieldKind.Text, required = false, requiredWithSection = Some(Vector("other")))
    )
    intercept[IllegalArgumentException](
      FieldSpec(path, FieldKind.Text, required = false, requiredWithSection = Some(Vector.empty))
    )
    FieldSpec(
      path,
      FieldKind.Text,
      required = false,
      requiredWithSection = Some(Vector("dynamoDb"))
    )
  }

  test("environment names of the P7-WO-01e fields") {
    assertEquals(
      ConfigSchema.envName(Vector("dynamoDb", "runLedger")),
      "SCHOLARCHAIN_DYNAMO_DB_RUN_LEDGER"
    )
    assertEquals(
      ConfigSchema.envName(Vector("dynamoDb", "workTopicLinks")),
      "SCHOLARCHAIN_DYNAMO_DB_WORK_TOPIC_LINKS"
    )
    assertEquals(
      ConfigSchema.envName(Vector("neptune", "loaderRoleArn")),
      "SCHOLARCHAIN_NEPTUNE_LOADER_ROLE_ARN"
    )
    assertEquals(
      ConfigSchema.envName(Vector("s3Vectors", "distanceMetric")),
      "SCHOLARCHAIN_S3_VECTORS_DISTANCE_METRIC"
    )
    assertEquals(
      ConfigSchema.envName(Vector("storage", "reportsBucket")),
      "SCHOLARCHAIN_STORAGE_REPORTS_BUCKET"
    )
  }

  test("every path is unique and no path is a prefix of another") {
    val paths = ConfigSchema.fields.map(_.path)
    assertEquals(paths.distinct.size, paths.size)
    for (a <- paths; b <- paths if a != b) assert(!b.startsWith(a), s"$a is a prefix of $b")
  }

  test("the field kinds cover text, integer, long, decimal, and windows") {
    val kinds = ConfigSchema.fields.map(_.kind).toSet
    assertEquals(
      kinds,
      Set(FieldKind.Text, FieldKind.Integer, FieldKind.Long, FieldKind.Decimal, FieldKind.Windows)
    )
  }

  test("the precedence documentation is exactly the four layers, highest first") {
    assertEquals(
      ConfigSchema.precedence,
      Vector(
        "Environment variable SCHOLARCHAIN_<FIELD_PATH>, per field (a non-empty value; an empty value counts as unset)",
        "A later configuration document over an earlier one (for example application-<environment> over application)",
        "An earlier configuration document (for example application)",
        "No built-in default: a required field that none of the above sets is a MISSING_FIELD violation"
      )
    )
  }
}
