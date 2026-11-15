package org.scholarchain.core.config

import org.scholarchain.core.TimeWindow

/** A complete synthetic configuration. The values follow the README configuration example where it
  * gives one; buckets, endpoint, account ID, models, and secret names are obviously fictional
  * (`example-*`, the reserved `.invalid` top-level domain, the AWS documentation account ID).
  * Nothing here is a credential: secret fields hold Secrets Manager names only.
  */
object ConfigFixtures {

  val sampleJson: String =
    """{
      |  "schemaVersion": "config-v1",
      |  "application": {"environment": "dev", "region": "us-east-1", "awsAccountId": "123456789012"},
      |  "storage": {
      |    "rawBucket": "example-raw",
      |    "curatedBucket": "example-curated",
      |    "graphBucket": "example-graph",
      |    "ragBucket": "example-rag"
      |  },
      |  "neptune": {"endpoint": "neptune.example.invalid", "port": 8182, "queryTimeoutMs": 5000},
      |  "s3Vectors": {
      |    "vectorBucket": "example-vectors",
      |    "indexes": {
      |      "researchers": "researcher-profile-v1",
      |      "communities": "collaboration-community-v1",
      |      "abstracts": "paper-abstract-v1",
      |      "paths": "collaboration-path-v1",
      |      "topicInstitutions": "topic-institution-summary-v1"
      |    }
      |  },
      |  "entityResolution": {
      |    "policyVersion": "er-v1",
      |    "acceptThreshold": 0.93,
      |    "rejectThreshold": 0.35,
      |    "llmBandMin": 0.65,
      |    "llmBandMax": 0.93,
      |    "maxEvidencePerDecision": 64
      |  },
      |  "graph": {
      |    "policyVersion": "coauthor-v1",
      |    "windows": [{"startYear": 2000, "endYear": 2005}, {"startYear": 2006, "endYear": 2010}]
      |  },
      |  "bridge": {"algorithm": "approxBetweenness", "sampleSize": 64, "maxIterations": 10, "randomSeed": 42},
      |  "retrieval": {
      |    "graphLimit": 100,
      |    "vectorLimit": 50,
      |    "contextTokenBudget": 12000,
      |    "fusionPolicyVersion": "fusion-v1"
      |  },
      |  "models": {
      |    "embeddingModel": "example-embedding-model",
      |    "synthesisModel": "example-synthesis-model",
      |    "verificationModel": "example-verification-model"
      |  },
      |  "operations": {"synchronousDeadlineMs": 15000, "maxWorkflowRetries": 2, "maxConcurrentLlmCalls": 8},
      |  "secrets": {
      |    "modelEndpointSecretId": "scholarchain/dev/model-endpoint",
      |    "openSearchSecretId": "arn:aws:secretsmanager:us-east-1:123456789012:secret:scholarchain/dev/opensearch-AbCdEf"
      |  }
      |}""".stripMargin

  def sampleTree: ujson.Value = ujson.read(sampleJson)

  val sample: ScholarChainConfig = ScholarChainConfig(
    schemaVersion = "config-v1",
    application = ApplicationConfig("dev", "us-east-1", "123456789012"),
    storage = StorageConfig("example-raw", "example-curated", "example-graph", "example-rag"),
    neptune = NeptuneConfig("neptune.example.invalid", 8182, 5000),
    s3Vectors = S3VectorsConfig(
      "example-vectors",
      S3VectorsIndexes(
        "researcher-profile-v1",
        "collaboration-community-v1",
        "paper-abstract-v1",
        "collaboration-path-v1",
        "topic-institution-summary-v1"
      )
    ),
    entityResolution = EntityResolutionConfig("er-v1", 0.93, 0.35, 0.65, 0.93, 64),
    graph = GraphConfig("coauthor-v1", Vector(TimeWindow(2000, 2005), TimeWindow(2006, 2010))),
    bridge = BridgeConfig("approxBetweenness", 64, 10, 42L),
    retrieval = RetrievalConfig(100, 50, 12000, "fusion-v1"),
    models = ModelsConfig(
      "example-embedding-model",
      "example-synthesis-model",
      "example-verification-model"
    ),
    operations = OperationsConfig(15000, 2, 8),
    secrets = SecretsConfig(
      Some("scholarchain/dev/model-endpoint"),
      Some(
        "arn:aws:secretsmanager:us-east-1:123456789012:secret:scholarchain/dev/opensearch-AbCdEf"
      )
    )
  )

  /** The keys that P7-WO-01e added to `config-v1` (all optional), as written by the codec for
    * `sample`, which does not set them: each is `null`.
    */
  val addedKeysUnset: Vector[String] = Vector(
    "storage.reportsBucket",
    "storage.logsBucket",
    "neptune.loaderRoleArn",
    "s3Vectors.dimension",
    "s3Vectors.distanceMetric",
    "dynamoDb"
  )

  /** The key that P10-WO-01 added to `config-v1` (optional), as written by the codec for `sample`,
    * which does not set it: it is `null`.
    */
  val p10AddedKeysUnset: Vector[String] = Vector("secrets.apiTokenSecretId")

  /** A fictional Secrets Manager name for the REST API bearer token reference of `fullSample` (a
    * placeholder reference, never a token value).
    */
  val sampleApiTokenSecretId: String = "scholarchain/dev/api-token"

  /** Physical DynamoDB names of `fullSample`: fictional, `example-` prefixed. */
  val sampleDynamoDb: DynamoDbConfig = DynamoDbConfig(
    runLedger = "example-run-ledger",
    entityLinkCache = "example-entity-link-cache",
    querySession = "example-query-session",
    evidenceBundle = "example-evidence-bundle",
    artifactRegistry = "example-artifact-registry",
    researcherMetrics = "example-researcher-metrics",
    researcherResolution = "example-researcher-resolution",
    researcherUncertainty = "example-researcher-uncertainty",
    componentMembership = "example-component-membership",
    communityMembership = "example-community-membership",
    bridges = "example-bridges",
    coreness = "example-coreness",
    pathEvidence = "example-path-evidence",
    edgeSupport = "example-edge-support",
    affiliationEdges = "example-affiliation-edges",
    workTopicLinks = "example-work-topic-links"
  )

  /** A fictional loader role ARN (the AWS documentation account ID). */
  val sampleLoaderRoleArn: String = "arn:aws:iam::123456789012:role/example-neptune-loader"

  /** `sampleJson` plus every value P7-WO-01e and P10-WO-01 added: the full `config-v1` wire
    * example.
    */
  val fullSampleJson: String = {
    val t = ujson.read(sampleJson)
    t("secrets")("apiTokenSecretId") = ujson.Str(sampleApiTokenSecretId)
    t("storage")("reportsBucket") = ujson.Str("example-reports")
    t("storage")("logsBucket") = ujson.Str("example-logs")
    t("neptune")("loaderRoleArn") = ujson.Str(sampleLoaderRoleArn)
    t("s3Vectors")("dimension") = ujson.Num(1024)
    t("s3Vectors")("distanceMetric") = ujson.Str("cosine")
    t("dynamoDb") = ujson.Obj.from(sampleDynamoDb.byFieldName.map((k, v) => k -> ujson.Str(v)))
    ujson.write(t, indent = 2)
  }

  def fullSampleTree: ujson.Value = ujson.read(fullSampleJson)

  val fullSample: ScholarChainConfig = sample.copy(
    storage = sample.storage.copy(
      reportsBucket = Some("example-reports"),
      logsBucket = Some("example-logs")
    ),
    neptune = sample.neptune.copy(loaderRoleArn = Some(sampleLoaderRoleArn)),
    s3Vectors = sample.s3Vectors.copy(dimension = Some(1024), distanceMetric = Some("cosine")),
    dynamoDb = Some(sampleDynamoDb),
    secrets = sample.secrets.copy(apiTokenSecretId = Some(sampleApiTokenSecretId))
  )

  /** A copy of the full sample tree with the value at a dotted path replaced (or removed). */
  def withFullValue(path: String, value: Option[ujson.Value]): ujson.Value =
    edit(fullSampleTree, path, value)

  /** A copy of the sample tree with the value at a dotted path replaced (or removed if `None`). */
  def withValue(path: String, value: Option[ujson.Value]): ujson.Value =
    edit(sampleTree, path, value)

  private def edit(tree: ujson.Value, path: String, value: Option[ujson.Value]): ujson.Value = {
    val parts = path.split('.').toVector
    val parent = parts.init.foldLeft[ujson.Value](tree)((node, key) => node(key))
    value match {
      case Some(v) => parent(parts.last) = v
      case None    => parent.obj.remove(parts.last)
    }
    tree
  }
}
