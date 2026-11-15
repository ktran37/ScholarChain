package org.scholarchain.core.config

import org.scholarchain.core.{SchemaVersions, Violation, ViolationCode}

import ViolationCode.*

/** Value rules for a typed configuration. A message names the rule and the field path and never
  * echoes the rejected value: a value put in the wrong field could be a secret.
  */
object ConfigValidator {

  private val EnvironmentRe = "^[a-z][a-z0-9-]{0,31}$".r
  private val RegionRe = "^[a-z]{2}(?:-[a-z]+)+-[0-9]$".r
  private val AccountRe = "^[0-9]{12}$".r
  private val BucketRe = "^[a-z0-9][a-z0-9.-]*[a-z0-9]$".r
  private val IpLikeRe = "^[0-9]{1,3}(?:\\.[0-9]{1,3}){3}$".r
  private val HostRe = "^[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?$".r
  private val IndexRe = "^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$".r
  private val TokenRe = "^\\S{1,2048}$".r
  private val SecretNameRe = "^[A-Za-z0-9/_+=.@-]{1,512}$".r
  private val SecretArnRe =
    "^arn:aws[a-z-]*:secretsmanager:[a-z0-9-]+:[0-9]{12}:secret:[A-Za-z0-9/_+=.@-]+$".r

  /** DynamoDB table name: 3 to 255 characters of `A-Za-z0-9_.-` (DynamoDB naming rules). */
  private val TableNameRe = "^[A-Za-z0-9_.-]{3,255}$".r

  /** IAM role ARN: partition `aws` or `aws-<suffix>`, no region, a 12-digit account, `role/`, an
    * optional path of `/`-terminated segments, and a role name of 1 to 64 characters. Characters
    * are the IAM name characters `A-Za-z0-9+=,.@_-`. At most 2048 characters (ARN limit).
    */
  private val RoleArnRe =
    "^arn:aws(?:-[a-z]+)*:iam::[0-9]{12}:role/(?:[A-Za-z0-9+=,.@_-]+/)*[A-Za-z0-9+=,.@_-]{1,64}$".r

  private def optionalBucket(path: String, value: Option[String]): Vector[Violation] =
    value.toVector.flatMap(bucket(path, _))

  private def roleArn(path: String, value: Option[String]): Vector[Violation] =
    value.toVector.flatMap(v =>
      text(
        path,
        v,
        a => a.length <= 2048 && RoleArnRe.matches(a),
        "must be an IAM role ARN: arn:<partition>:iam::<12-digit account>:role/<optional path/><role name>"
      )
    )

  private def vectorShape(c: S3VectorsConfig): Vector[Violation] = {
    val dimension = c.dimension.toVector.flatMap { d =>
      if (d >= S3VectorsConfig.MinDimension && d <= S3VectorsConfig.MaxDimension) Vector.empty
      else
        bad(
          INVALID_VALUE,
          "s3Vectors.dimension",
          s"must be within ${S3VectorsConfig.MinDimension}..${S3VectorsConfig.MaxDimension}"
        )
    }
    val metric = c.distanceMetric.toVector.flatMap(m =>
      text(
        "s3Vectors.distanceMetric",
        m,
        S3VectorsConfig.SupportedDistanceMetrics.contains,
        s"must be one of: ${S3VectorsConfig.SupportedDistanceMetrics.mkString(", ")}"
      )
    )
    val together =
      if (c.dimension.isDefined == c.distanceMetric.isDefined) Vector.empty
      else
        bad(
          INCONSISTENT_RECORD,
          "s3Vectors",
          "dimension and distanceMetric must be set together or not at all"
        )
    dimension ++ metric ++ together
  }

  private def dynamoDbTables(c: Option[DynamoDbConfig]): Vector[Violation] =
    c.toVector.flatMap { d =>
      val named = d.byFieldName
      val names = named.map(_._2)
      val each = named.flatMap { (field, name) =>
        text(
          s"dynamoDb.$field",
          name,
          TableNameRe.matches,
          "must be a DynamoDB table name: 3 to 255 letters, digits, underscores, dots, or hyphens"
        )
      }
      each ++
        (if (names.distinct.size != names.size)
           bad(INCONSISTENT_RECORD, "dynamoDb", "table names must be distinct")
         else Vector.empty)
    }

  private def bad(code: ViolationCode, path: String, rule: String): Vector[Violation] =
    Vector(Violation(code, path, rule))

  private def text(
      path: String,
      value: String,
      ok: String => Boolean,
      rule: String
  ): Vector[Violation] =
    if (value != null && ok(value)) Vector.empty else bad(INVALID_VALUE, path, rule)

  private def bucket(path: String, value: String): Vector[Violation] =
    text(
      path,
      value,
      b =>
        b.length >= 3 && b.length <= 63 && BucketRe.matches(b) && !b.contains("..") &&
          !IpLikeRe.matches(b),
      "must be a bucket name: 3 to 63 lower-case letters, digits, dots, or hyphens, starting and ending with a letter or digit"
    )

  private def atLeast(path: String, n: Long, min: Long): Vector[Violation] =
    if (n >= min) Vector.empty else bad(INVALID_VALUE, path, s"must be at least $min")

  private def confidence(path: String, d: Double): Vector[Violation] =
    if (d.isNaN || d < 0.0 || d > 1.0) bad(INVALID_CONFIDENCE, path, "must be within [0, 1]")
    else Vector.empty

  private def nonBlank(path: String, value: String): Vector[Violation] =
    text(path, value, v => v.trim.nonEmpty, "must not be blank")

  private def secretRef(path: String, value: Option[String]): Vector[Violation] =
    value.toVector.flatMap(v =>
      text(
        path,
        v,
        s => SecretNameRe.matches(s) || SecretArnRe.matches(s),
        "must be a Secrets Manager secret name or secret ARN (never a secret value)"
      )
    )

  def validate(c: ScholarChainConfig): Vector[Violation] = {
    val er = c.entityResolution
    val thresholdsValid =
      Seq(er.acceptThreshold, er.rejectThreshold, er.llmBandMin, er.llmBandMax)
        .forall(d => !d.isNaN && d >= 0.0 && d <= 1.0)
    val ordering =
      if (!thresholdsValid) Vector.empty
      else
        (if (er.rejectThreshold > er.acceptThreshold)
           bad(
             INCONSISTENT_RECORD,
             "entityResolution.rejectThreshold",
             "must not exceed acceptThreshold"
           )
         else Vector.empty) ++
          (if (er.llmBandMin > er.llmBandMax)
             bad(INCONSISTENT_RECORD, "entityResolution.llmBandMin", "must not exceed llmBandMax")
           else Vector.empty) ++
          (if (er.llmBandMin < er.rejectThreshold)
             bad(
               INCONSISTENT_RECORD,
               "entityResolution.llmBandMin",
               "must not be below rejectThreshold"
             )
           else Vector.empty) ++
          (if (er.llmBandMax > er.acceptThreshold)
             bad(
               INCONSISTENT_RECORD,
               "entityResolution.llmBandMax",
               "must not exceed acceptThreshold"
             )
           else Vector.empty)
    val indexes = c.s3Vectors.indexes
    val indexNames =
      Seq(
        indexes.researchers,
        indexes.communities,
        indexes.abstracts,
        indexes.paths,
        indexes.topicInstitutions
      )
    val windows = c.graph.windows
    val windowChecks =
      (if (windows.isEmpty) bad(INVALID_VALUE, "graph.windows", "must list at least one window")
       else Vector.empty) ++
        (if (windows.distinct.size != windows.size)
           bad(INVALID_VALUE, "graph.windows", "must not contain duplicate windows")
         else Vector.empty)

    (if (SchemaVersions.Config.supports(c.schemaVersion)) Vector.empty
     else
       bad(
         UNSUPPORTED_SCHEMA_VERSION,
         "schemaVersion",
         "is not a supported configuration schema version"
       )) ++
      text(
        "application.environment",
        c.application.environment,
        EnvironmentRe.matches,
        "must be a lower-case name such as dev or prod"
      ) ++
      text(
        "application.region",
        c.application.region,
        RegionRe.matches,
        "must be an AWS region name such as us-east-1"
      ) ++
      text(
        "application.awsAccountId",
        c.application.awsAccountId,
        AccountRe.matches,
        "must be a 12-digit AWS account ID"
      ) ++
      bucket("storage.rawBucket", c.storage.rawBucket) ++
      bucket("storage.curatedBucket", c.storage.curatedBucket) ++
      bucket("storage.graphBucket", c.storage.graphBucket) ++
      bucket("storage.ragBucket", c.storage.ragBucket) ++
      text(
        "neptune.endpoint",
        c.neptune.endpoint,
        e => e.length <= 253 && HostRe.matches(e),
        "must be a host name only: no scheme, port, or path"
      ) ++
      (if (c.neptune.port >= 1 && c.neptune.port <= 65535) Vector.empty
       else bad(INVALID_VALUE, "neptune.port", "must be within 1..65535")) ++
      atLeast("neptune.queryTimeoutMs", c.neptune.queryTimeoutMs.toLong, 1L) ++
      bucket("s3Vectors.vectorBucket", c.s3Vectors.vectorBucket) ++
      text(
        "s3Vectors.indexes.researchers",
        indexes.researchers,
        IndexRe.matches,
        "must be an index name: 3 to 63 lower-case letters, digits, dots, or hyphens"
      ) ++
      text(
        "s3Vectors.indexes.communities",
        indexes.communities,
        IndexRe.matches,
        "must be an index name: 3 to 63 lower-case letters, digits, dots, or hyphens"
      ) ++
      text(
        "s3Vectors.indexes.abstracts",
        indexes.abstracts,
        IndexRe.matches,
        "must be an index name: 3 to 63 lower-case letters, digits, dots, or hyphens"
      ) ++
      text(
        "s3Vectors.indexes.paths",
        indexes.paths,
        IndexRe.matches,
        "must be an index name: 3 to 63 lower-case letters, digits, dots, or hyphens"
      ) ++
      text(
        "s3Vectors.indexes.topicInstitutions",
        indexes.topicInstitutions,
        IndexRe.matches,
        "must be an index name: 3 to 63 lower-case letters, digits, dots, or hyphens"
      ) ++
      (if (indexNames.distinct.size != indexNames.size)
         bad(INCONSISTENT_RECORD, "s3Vectors.indexes", "index names must be distinct")
       else Vector.empty) ++
      nonBlank("entityResolution.policyVersion", er.policyVersion) ++
      confidence("entityResolution.acceptThreshold", er.acceptThreshold) ++
      confidence("entityResolution.rejectThreshold", er.rejectThreshold) ++
      confidence("entityResolution.llmBandMin", er.llmBandMin) ++
      confidence("entityResolution.llmBandMax", er.llmBandMax) ++ ordering ++
      atLeast("entityResolution.maxEvidencePerDecision", er.maxEvidencePerDecision.toLong, 1L) ++
      nonBlank("graph.policyVersion", c.graph.policyVersion) ++ windowChecks ++
      nonBlank("bridge.algorithm", c.bridge.algorithm) ++
      atLeast("bridge.sampleSize", c.bridge.sampleSize.toLong, 1L) ++
      atLeast("bridge.maxIterations", c.bridge.maxIterations.toLong, 1L) ++
      atLeast("retrieval.graphLimit", c.retrieval.graphLimit.toLong, 1L) ++
      atLeast("retrieval.vectorLimit", c.retrieval.vectorLimit.toLong, 1L) ++
      atLeast("retrieval.contextTokenBudget", c.retrieval.contextTokenBudget.toLong, 1L) ++
      nonBlank("retrieval.fusionPolicyVersion", c.retrieval.fusionPolicyVersion) ++
      text(
        "models.embeddingModel",
        c.models.embeddingModel,
        TokenRe.matches,
        "must be a model ID without whitespace"
      ) ++
      text(
        "models.synthesisModel",
        c.models.synthesisModel,
        TokenRe.matches,
        "must be a model ID without whitespace"
      ) ++
      text(
        "models.verificationModel",
        c.models.verificationModel,
        TokenRe.matches,
        "must be a model ID without whitespace"
      ) ++
      atLeast("operations.synchronousDeadlineMs", c.operations.synchronousDeadlineMs.toLong, 1L) ++
      atLeast("operations.maxWorkflowRetries", c.operations.maxWorkflowRetries.toLong, 0L) ++
      atLeast("operations.maxConcurrentLlmCalls", c.operations.maxConcurrentLlmCalls.toLong, 1L) ++
      secretRef("secrets.modelEndpointSecretId", c.secrets.modelEndpointSecretId) ++
      secretRef("secrets.openSearchSecretId", c.secrets.openSearchSecretId) ++
      // P10-WO-01: the REST API bearer token reference gets the same rule.
      secretRef("secrets.apiTokenSecretId", c.secrets.apiTokenSecretId) ++
      // P7-WO-01e: optional storage-load values; each is checked only when set.
      optionalBucket("storage.reportsBucket", c.storage.reportsBucket) ++
      optionalBucket("storage.logsBucket", c.storage.logsBucket) ++
      roleArn("neptune.loaderRoleArn", c.neptune.loaderRoleArn) ++
      vectorShape(c.s3Vectors) ++
      dynamoDbTables(c.dynamoDb)
  }
}
