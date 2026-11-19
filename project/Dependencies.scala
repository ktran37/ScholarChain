import sbt.*

/** Library coordinates declared outside build.sbt (owner: build-engineer).
  *
  * Library coordinates only, no plugin coordinates. Every version is a `Versions.*` reference and
  * never a quoted literal; `project/src/test/scala/VersionLedgerSpec.scala` enforces both. A new
  * entry needs a human-written approval record (docs/agent-runs/<phase>/human-gate-library-*.md).
  */
object Dependencies {

  /** Local Hadoop job runner. Approval:
    * docs/agent-runs/phase-04/human-gate-library-hadoop-hadoop-mapreduce-client-common.md. Scope:
    * modules/hadoop, Provided (also available to Test; excluded from assembly).
    */
  val hadoopMapReduceClientCommon =
    "org.apache.hadoop" % "hadoop-mapreduce-client-common" % Versions.hadoop % Provided

  /** HOCON parser. Approval: docs/agent-runs/phase-03/human-gate-library-typesafeConfig.md. Scope:
    * modules/core, Compile.
    */
  val typesafeConfig = "com.typesafe" % "config" % Versions.typesafeConfig

  // ---- AWS SDK for Java v2 (Phase 13b, decisions 8-10) ----------------------------------------
  // Every record names url-connection-client as the only HTTP client, with the Netty and Apache
  // clients excluded. The parent POM software.amazon.awssdk:services:2.57.8 brings netty-nio-client
  // and apache5-client at runtime scope (reports/dependency-updates/aws-sdk-2.57.8.md, "Default
  // runtime dependencies"); apache-client is the pre-2.57 default and is excluded as well. The same
  // exclusions are attached to all eight coordinates. The resolved Runtime classpaths of storage,
  // rag and services are checked by the `httpClientFence` gate step (project/ClasspathFence.scala).

  /** Netty and Apache HTTP clients, excluded from every AWS SDK coordinate. */
  val awsHttpClientExclusions: Seq[ExclusionRule] = Seq(
    ExclusionRule("software.amazon.awssdk", "netty-nio-client"),
    ExclusionRule("software.amazon.awssdk", "apache5-client"),
    ExclusionRule("software.amazon.awssdk", "apache-client")
  )

  /** S3 client. Approval: docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3.md. Scope:
    * modules/storage, Compile.
    */
  val awsS3: ModuleID =
    ("software.amazon.awssdk" % "s3" % Versions.awsSdk).excludeAll(awsHttpClientExclusions: _*)

  /** DynamoDB client. Approval: docs/agent-runs/phase-13b/human-gate-library-awsSdk-dynamodb.md.
    * Scope: modules/storage, Compile.
    */
  val awsDynamoDb: ModuleID =
    ("software.amazon.awssdk" % "dynamodb" % Versions.awsSdk)
      .excludeAll(awsHttpClientExclusions: _*)

  /** S3 Vectors client. Approval: docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3vectors.md.
    * Scope: modules/storage, Compile.
    */
  val awsS3Vectors: ModuleID =
    ("software.amazon.awssdk" % "s3vectors" % Versions.awsSdk)
      .excludeAll(awsHttpClientExclusions: _*)

  /** Neptune data API client. Approval:
    * docs/agent-runs/phase-13b/human-gate-library-awsSdk-neptunedata.md. Scope: modules/storage,
    * Compile.
    */
  val awsNeptuneData: ModuleID =
    ("software.amazon.awssdk" % "neptunedata" % Versions.awsSdk)
      .excludeAll(awsHttpClientExclusions: _*)

  /** SQS client. Approval: docs/agent-runs/phase-13b/human-gate-library-awsSdk-sqs.md. Scope:
    * modules/storage, Compile.
    */
  val awsSqs: ModuleID =
    ("software.amazon.awssdk" % "sqs" % Versions.awsSdk).excludeAll(awsHttpClientExclusions: _*)

  /** Secrets Manager client. Approval:
    * docs/agent-runs/phase-13b/human-gate-library-awsSdk-secretsmanager.md. Scope: modules/storage,
    * Compile.
    */
  val awsSecretsManager: ModuleID =
    ("software.amazon.awssdk" % "secretsmanager" % Versions.awsSdk)
      .excludeAll(awsHttpClientExclusions: _*)

  /** The single HTTP client for every AWS SDK client. Approval:
    * docs/agent-runs/phase-13b/human-gate-library-awsSdk-url-connection-client.md. Scope:
    * modules/storage and modules/rag, Compile.
    */
  val awsUrlConnectionClient: ModuleID =
    ("software.amazon.awssdk" % "url-connection-client" % Versions.awsSdk)
      .excludeAll(awsHttpClientExclusions: _*)

  /** Bedrock runtime client (decision 10). Approval:
    * docs/agent-runs/phase-13b/human-gate-library-awsSdk-bedrockruntime.md. Scope: modules/rag,
    * Compile.
    */
  val awsBedrockRuntime: ModuleID =
    ("software.amazon.awssdk" % "bedrockruntime" % Versions.awsSdk)
      .excludeAll(awsHttpClientExclusions: _*)
}
