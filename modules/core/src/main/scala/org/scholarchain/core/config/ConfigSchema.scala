package org.scholarchain.core.config

/** How a configuration value is typed in documents and parsed from an environment variable. */
enum FieldKind {

  /** A string. */
  case Text

  /** A 32-bit integer; a numeric string is accepted. */
  case Integer

  /** A 64-bit integer within +/- 2^53; a numeric string is accepted. The bound is checked on the
    * exact written value, never after rounding to a double (`ConfigResolver`).
    */
  case Long

  /** A finite decimal number; a numeric string is accepted. */
  case Decimal

  /** A list of year windows: a list of `{startYear, endYear}` objects, or the text form
    * `2000-2005,2006-2010`.
    */
  case Windows

  /** A list of researcher ID pairs: a list of `{sourceId, targetId}` objects, or the text form
    * `<sourceId>|<targetId>,<sourceId>|<targetId>`. Used by the Spark analytics document only.
    */
  case ResearcherPairs
}

/** One configuration value: where it lives in a document, how it is typed, whether a document or
  * the environment must supply it, and whether `SCHOLARCHAIN_<PATH>` may override it.
  *
  * `requiredWithSection` (for an optional field only) names an optional section: the field is
  * required whenever that section is present, that is, when the merged documents give the section a
  * non-null value or an environment variable sets one of its fields. A section that is absent or
  * `null` leaves the field unset. So an optional section is all or nothing: `dynamoDb {}` with no
  * names is sixteen `MISSING_FIELD` violations, while no `dynamoDb` at all is none.
  */
final case class FieldSpec(
    path: Vector[String],
    kind: FieldKind,
    required: Boolean = true,
    envOverridable: Boolean = true,
    requiredWithSection: Option[Vector[String]] = None
) {
  require(
    requiredWithSection.forall(s => !required && s.nonEmpty && path.startsWith(s) && s != path),
    s"requiredWithSection must be a proper prefix of the path of an optional field: ${path.mkString(".")}"
  )

  def dotted: String = path.mkString(".")
  def envName: String = ConfigSchema.envName(path)
}

/** The one list of configuration fields. It drives unknown-key detection, required-field checks,
  * type coercion, and the environment overlay, so a field cannot exist in one and not the others. A
  * test asserts that it matches the typed `ScholarChainConfig` exactly.
  */
object ConfigSchema {

  val EnvPrefix: String = "SCHOLARCHAIN_"

  /** Variable names, besides `SCHOLARCHAIN_*`, that a `${NAME}` placeholder may read: the names the
    * README configuration example uses. Every other variable is invisible to placeholders, so a
    * configuration document cannot copy an arbitrary process variable into a value.
    */
  val placeholderAllowlist: Set[String] = Set(
    "RAW_BUCKET",
    "CURATED_BUCKET",
    "GRAPH_BUCKET",
    "RAG_BUCKET",
    "NEPTUNE_ENDPOINT",
    "VECTOR_BUCKET",
    "EMBEDDING_MODEL_ID",
    "SYNTHESIS_MODEL_ID",
    "VERIFICATION_MODEL_ID"
  )

  /** True if a placeholder `${name}` may read the environment variable `name`. */
  def placeholderAllowed(name: String): Boolean =
    name.startsWith(EnvPrefix) || placeholderAllowlist.contains(name)

  /** Precedence of configuration sources, highest first. */
  val precedence: Vector[String] = Vector(
    "Environment variable SCHOLARCHAIN_<FIELD_PATH>, per field (a non-empty value; an empty value counts as unset)",
    "A later configuration document over an earlier one (for example application-<environment> over application)",
    "An earlier configuration document (for example application)",
    "No built-in default: a required field that none of the above sets is a MISSING_FIELD violation"
  )

  /** `neptune.queryTimeoutMs` becomes `SCHOLARCHAIN_NEPTUNE_QUERY_TIMEOUT_MS`. */
  def envName(path: Vector[String]): String = EnvPrefix + path.map(upperSnake).mkString("_")

  private def upperSnake(name: String): String = {
    val sb = new StringBuilder
    name.zipWithIndex.foreach { (c, i) =>
      if (i > 0 && c.isUpper && (name(i - 1).isLower || name(i - 1).isDigit)) sb.append('_')
      sb.append(c.toUpper)
    }
    sb.toString
  }

  private def field(
      dotted: String,
      kind: FieldKind,
      required: Boolean = true,
      envOverridable: Boolean = true
  ): FieldSpec = FieldSpec(dotted.split('.').toVector, kind, required, envOverridable)

  /** A field of the optional `dynamoDb` section: required once the section is present. */
  private def dynamoDbTable(name: String): FieldSpec =
    FieldSpec(
      Vector("dynamoDb", name),
      FieldKind.Text,
      required = false,
      requiredWithSection = Some(Vector("dynamoDb"))
    )

  import FieldKind.*

  val fields: Vector[FieldSpec] = Vector(
    field("schemaVersion", Text, envOverridable = false),
    field("application.environment", Text),
    field("application.region", Text),
    field("application.awsAccountId", Text),
    field("storage.rawBucket", Text),
    field("storage.curatedBucket", Text),
    field("storage.graphBucket", Text),
    field("storage.ragBucket", Text),
    field("neptune.endpoint", Text),
    field("neptune.port", Integer),
    field("neptune.queryTimeoutMs", Integer),
    field("s3Vectors.vectorBucket", Text),
    field("s3Vectors.indexes.researchers", Text),
    field("s3Vectors.indexes.communities", Text),
    field("s3Vectors.indexes.abstracts", Text),
    field("s3Vectors.indexes.paths", Text),
    field("s3Vectors.indexes.topicInstitutions", Text),
    field("entityResolution.policyVersion", Text),
    field("entityResolution.acceptThreshold", Decimal),
    field("entityResolution.rejectThreshold", Decimal),
    field("entityResolution.llmBandMin", Decimal),
    field("entityResolution.llmBandMax", Decimal),
    field("entityResolution.maxEvidencePerDecision", Integer),
    field("graph.policyVersion", Text),
    field("graph.windows", Windows),
    field("bridge.algorithm", Text),
    field("bridge.sampleSize", Integer),
    field("bridge.maxIterations", Integer),
    field("bridge.randomSeed", Long),
    field("retrieval.graphLimit", Integer),
    field("retrieval.vectorLimit", Integer),
    field("retrieval.contextTokenBudget", Integer),
    field("retrieval.fusionPolicyVersion", Text),
    field("models.embeddingModel", Text),
    field("models.synthesisModel", Text),
    field("models.verificationModel", Text),
    field("operations.synchronousDeadlineMs", Integer),
    field("operations.maxWorkflowRetries", Integer),
    field("operations.maxConcurrentLlmCalls", Integer),
    field("secrets.modelEndpointSecretId", Text, required = false),
    field("secrets.openSearchSecretId", Text, required = false),
    // P10-WO-01: the REST API bearer token reference, added in place to config-v1.
    field("secrets.apiTokenSecretId", Text, required = false),
    // P7-WO-01e: optional storage-load values, added in place to config-v1.
    field("storage.reportsBucket", Text, required = false),
    field("storage.logsBucket", Text, required = false),
    field("neptune.loaderRoleArn", Text, required = false),
    field("s3Vectors.dimension", Integer, required = false),
    field("s3Vectors.distanceMetric", Text, required = false),
    dynamoDbTable("runLedger"),
    dynamoDbTable("entityLinkCache"),
    dynamoDbTable("querySession"),
    dynamoDbTable("evidenceBundle"),
    dynamoDbTable("artifactRegistry"),
    dynamoDbTable("researcherMetrics"),
    dynamoDbTable("researcherResolution"),
    dynamoDbTable("researcherUncertainty"),
    dynamoDbTable("componentMembership"),
    dynamoDbTable("communityMembership"),
    dynamoDbTable("bridges"),
    dynamoDbTable("coreness"),
    dynamoDbTable("pathEvidence"),
    dynamoDbTable("edgeSupport"),
    dynamoDbTable("affiliationEdges"),
    dynamoDbTable("workTopicLinks"),
    // P13B-B3: live-client configuration, added in place to config-v1. Every field is optional;
    // the typed defaults are on the case classes (ConfigModel.scala).
    field("secrets.anthropicApiKeySecretId", Text, required = false),
    field("secrets.voyageApiKeySecretId", Text, required = false),
    field("models.llmProvider", Text, required = false),
    field("models.embeddingProvider", Text, required = false),
    field("models.embeddingDimension", Integer, required = false),
    field("models.maxOutputTokens", Integer, required = false),
    field("models.requestTimeoutMs", Integer, required = false),
    field("models.maxRetries", Integer, required = false),
    field("models.anthropic.modelId", Text, required = false),
    field("models.anthropic.baseUrl", Text, required = false),
    field("models.voyage.modelId", Text, required = false),
    field("models.voyage.baseUrl", Text, required = false),
    field("models.bedrock.modelId", Text, required = false),
    field("models.bedrock.inferenceProfileId", Text, required = false),
    // Optional and NOT required with the dynamoDb section, so earlier sections still load.
    field("dynamoDb.queryJob", Text, required = false),
    field("dynamoDb.idempotencyKey", Text, required = false),
    // P15-WO-11: the shared evidence lookup table; optional the same way.
    field("dynamoDb.evidenceLookup", Text, required = false),
    field("queues.embeddingQueueUrl", Text, required = false),
    field("queues.embeddingDlqUrl", Text, required = false),
    field("awsEndpoints.s3", Text, required = false),
    field("awsEndpoints.dynamoDb", Text, required = false),
    field("awsEndpoints.s3Vectors", Text, required = false),
    field("awsEndpoints.neptuneData", Text, required = false),
    field("awsEndpoints.sqs", Text, required = false),
    field("awsEndpoints.secretsManager", Text, required = false),
    field("awsEndpoints.bedrockRuntime", Text, required = false)
  )

  /** True if `path` is a value (not a section) in the schema. */
  def isLeaf(path: Vector[String]): Boolean = fields.exists(_.path == path)

  /** True if `path` is a section: a proper prefix of some field path. */
  def isSection(path: Vector[String]): Boolean =
    fields.exists(f => f.path.length > path.length && f.path.startsWith(path))

  def spec(path: Vector[String]): Option[FieldSpec] = fields.find(_.path == path)
}
