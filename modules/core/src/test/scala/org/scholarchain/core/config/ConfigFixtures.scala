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

  /** A copy of the sample tree with the value at a dotted path replaced (or removed if `None`). */
  def withValue(path: String, value: Option[ujson.Value]): ujson.Value = {
    val tree = sampleTree
    val parts = path.split('.').toVector
    val parent = parts.init.foldLeft[ujson.Value](tree)((node, key) => node(key))
    value match {
      case Some(v) => parent(parts.last) = v
      case None    => parent.obj.remove(parts.last)
    }
    tree
  }
}
