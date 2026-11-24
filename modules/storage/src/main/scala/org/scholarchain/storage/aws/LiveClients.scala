package org.scholarchain.storage.aws

import java.io.ByteArrayInputStream
import java.net.URI
import java.time.Duration

import scala.util.control.NonFatal

import software.amazon.awssdk.auth.credentials.{
  AwsBasicCredentials,
  AwsCredentialsProvider,
  DefaultCredentialsProvider,
  StaticCredentialsProvider
}
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy
import software.amazon.awssdk.core.checksums.{
  RequestChecksumCalculation,
  ResponseChecksumValidation
}
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration
import software.amazon.awssdk.http.SdkHttpClient
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient
import software.amazon.awssdk.profiles.ProfileFile
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.neptunedata.NeptunedataClient
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3vectors.S3VectorsClient
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient
import software.amazon.awssdk.services.sqs.SqsClient

import org.scholarchain.core.config.{ConfigValidator, ScholarChainConfig}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableSchema, Tables}

/** How `LiveClients` authenticates and where it may connect.
  *
  *   - `Deployed`: credentials from `DefaultCredentialsProvider` (the ECS task role); every service
  *     uses its regional endpoint unless `awsEndpoints.*` overrides it (an override must pass
  *     `ConfigValidator.endpointUrlAllowed`). Refused when a test framework is on the classpath, so
  *     no test can build a client that reaches AWS.
  *   - `Stub(identity)`: for offline tests: a storage-owned synthetic `StubIdentity`, from which
  *     `LiveClients` builds a `StaticCredentialsProvider` itself (P13B-R4-03: no SDK type in this
  *     API, and stub mode cannot be handed `DefaultCredentialsProvider` or any other provider);
  *     EVERY one of the six storage overrides (`s3`, `dynamoDb`, `s3Vectors`, `neptuneData`, `sqs`,
  *     `secretsManager`) must be set to an `http://127.0.0.1` or `http://localhost` URL; a missing
  *     or remote override is refused before any client is built.
  */
enum AwsAccess {
  case Deployed
  case Stub(identity: StubIdentity)
}

/** Every live storage port, built once from configuration by `LiveClients.build` (P13B-B4), and
  * closed together on shutdown (`close`: every SDK client, then the shared HTTP client and the
  * credentials provider). The composition root (`services`, P13B-B6) owns the instance.
  *
  * @param queueUrls
  *   the configured queue URLs (`queues.embeddingQueueUrl`, `queues.embeddingDlqUrl`) for the
  *   callers of `queue`
  */
final class LiveClients private (
    val objects: ObjectStore,
    val keyValues: KeyValueStore,
    val vectors: VectorIndex,
    val graph: GraphQuery,
    val bulkLoader: GraphBulkLoader,
    val queue: MessageQueue,
    val secrets: SecretReader,
    val queueUrls: Map[String, String],
    closers: Vector[AutoCloseable]
) extends AutoCloseable {

  @volatile private var closed = false

  /** Closes every client once; later calls do nothing. A failure to close one client does not stop
    * the others.
    */
  def close(): Unit = synchronized {
    if (!closed) {
      closed = true
      closers.foreach(c =>
        try c.close()
        catch { case NonFatal(_) => () }
      )
    }
  }

  def isClosed: Boolean = closed

  override def toString: String =
    "LiveClients(s3, dynamodb, s3vectors, neptunedata, sqs, secretsmanager)"
}

object LiveClients {

  /** The six storage overrides by `awsEndpoints` field name (`bedrockRuntime` is rag's). */
  val StorageEndpointFields: Vector[String] =
    Vector("s3", "dynamoDb", "s3Vectors", "neptuneData", "sqs", "secretsManager")

  /** Socket and connection timeouts of the shared `UrlConnectionHttpClient`. The socket timeout is
    * at least 30 s (above the 20 s SQS long poll) and at least the Neptune query timeout plus 5 s.
    */
  val ConnectTimeout: Duration = Duration.ofSeconds(5)
  val MinSocketTimeout: Duration = Duration.ofSeconds(30)

  private val LocalUrl = "^http://(127\\.0\\.0\\.1|localhost)(:[0-9]{1,5})?(/.*)?$".r

  /** True when a test framework (MUnit) is on the classpath: the deployed access is refused then.
    */
  def testFrameworkPresent: Boolean =
    try { Class.forName("munit.Suite", false, getClass.getClassLoader); true }
    catch { case _: ClassNotFoundException | _: LinkageError => false }

  /** The deployed factory: `build(config, AwsAccess.Deployed)`. */
  def deployed(config: ScholarChainConfig): Either[StorageError, LiveClients] =
    build(config, AwsAccess.Deployed)

  /** The offline-test factory: `build(config, AwsAccess.Stub(identity))`, by default with the fixed
    * synthetic `StubIdentity.Default` (P13B-R4-03).
    */
  def stubbed(
      config: ScholarChainConfig,
      identity: StubIdentity = StubIdentity.Default
  ): Either[StorageError, LiveClients] =
    build(config, AwsAccess.Stub(identity))

  /** The endpoint override problems of `config` under `access`; empty when the clients may be
    * built.
    */
  def endpointProblems(config: ScholarChainConfig, access: AwsAccess): Vector[String] = {
    val overrides = config.awsEndpoints.byFieldName.toMap
    val bad = config.awsEndpoints.overrides.collect {
      case (f, url) if !ConfigValidator.endpointUrlAllowed(url) =>
        s"awsEndpoints.$f is not an https:// URL or an http://localhost or http://127.0.0.1 URL"
    }
    val stub = access match {
      case AwsAccess.Deployed => Vector.empty
      case AwsAccess.Stub(_)  =>
        StorageEndpointFields.flatMap { f =>
          overrides.get(f).flatten match {
            case None => Vector(s"awsEndpoints.$f must be set for a stubbed client")
            case Some(u) if !LocalUrl.matches(u) =>
              Vector(
                s"awsEndpoints.$f must be http://127.0.0.1 or http://localhost for a stubbed client"
              )
            case Some(_) => Vector.empty
          }
        }
    }
    bad ++ stub
  }

  /** The schema of every configured DynamoDB table, by PHYSICAL name: the sixteen `config-v1`
    * tables, the query runtime tables that are set, and the shared `EvidenceLookup` table when
    * `dynamoDb.evidenceLookup` is set (P15-WO-04a item 6).
    */
  def tableSchemas(config: ScholarChainConfig): Map[String, TableSchema] = {
    val physical = config.dynamoDb
      .map(d => d.physicalByLogicalId ++ d.queryRuntimeByLogicalId ++ d.evidenceLookupByLogicalId)
      .getOrElse(Map.empty)
    Tables.defined.flatMap(t => physical.get(t.id).map(_ -> t)).toMap
  }

  /** Builds every live port from `config` (P13B-B4; called by the `services` composition in
    * P13B-B6). Every client is an AWS SDK v2 SYNCHRONOUS client on one explicit
    * `UrlConnectionHttpClient` (the only HTTP client on the classpath), in `application.region`,
    * with the SDK's own retries OFF (`AwsRetryStrategy.doNotRetry`: callers retry idempotent calls
    * with `org.scholarchain.storage.load.Retry`, and a retried Neptune `StartLoaderJob` could start
    * a second load), and with an empty in-memory profile file (no `~/.aws` file is read for client
    * settings). Refused, with nothing built, when `endpointProblems` is not empty, when `Deployed`
    * is asked for with a test framework on the classpath, or when the Neptune endpoint is unusable.
    */
  def build(config: ScholarChainConfig, access: AwsAccess): Either[StorageError, LiveClients] = {
    val problems = endpointProblems(config, access)
    if (problems.nonEmpty) Left(StorageError.Invalid(problems.mkString("; ")))
    else if (access == AwsAccess.Deployed && testFrameworkPresent)
      Left(
        StorageError.Invalid(
          "deployed AWS clients are refused while a test framework is on the classpath; " +
            "tests use LiveClients.stubbed with local endpoint overrides"
        )
      )
    else
      neptuneUri(config).flatMap { neptune =>
        try Right(create(config, access, neptune))
        catch {
          case NonFatal(e) =>
            Left(StorageError.Invalid(s"AWS clients not built: ${e.getClass.getSimpleName}"))
        }
      }
  }

  private def neptuneUri(config: ScholarChainConfig): Either[StorageError, URI] =
    config.awsEndpoints.neptuneData match {
      case Some(u) => Right(URI.create(u))
      case None    =>
        val host = config.neptune.endpoint
        if (
          host == null || host.isEmpty || host.exists(c => c == '/' || c == ':' || c.isWhitespace)
        )
          Left(StorageError.Invalid("neptune.endpoint must be a host name"))
        else if (config.neptune.port < 1 || config.neptune.port > 65535)
          Left(StorageError.Invalid("neptune.port must be within 1..65535"))
        else Right(URI.create(s"https://$host:${config.neptune.port}"))
    }

  private def create(config: ScholarChainConfig, access: AwsAccess, neptune: URI): LiveClients = {
    val socket = {
      val q = Duration.ofMillis(config.neptune.queryTimeoutMs.toLong).plusSeconds(5)
      if (q.compareTo(MinSocketTimeout) > 0) q else MinSocketTimeout
    }
    val http = httpClient(socket)
    val credentials = credentialsFor(access)
    val overrideConfig = overrideConfiguration(socket)
    val region = Region.of(config.application.region)
    val e = config.awsEndpoints

    def configure[B <: AwsClientBuilder[B, ?]](b: B, endpoint: Option[String]): B = {
      b.region(region).credentialsProvider(credentials).overrideConfiguration(overrideConfig)
      endpoint.foreach(u => b.endpointOverride(URI.create(u)))
      b
    }

    var built = Vector.empty[AutoCloseable]
    try {
      val s3 = configure(S3Client.builder().httpClient(http), e.s3)
        .forcePathStyle(access != AwsAccess.Deployed || e.s3.isDefined)
        .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
        .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
        .build()
      built :+= s3
      val ddb = configure(DynamoDbClient.builder().httpClient(http), e.dynamoDb).build()
      built :+= ddb
      val vectors = configure(S3VectorsClient.builder().httpClient(http), e.s3Vectors).build()
      built :+= vectors
      val graph =
        configure(NeptunedataClient.builder().httpClient(http), Some(neptune.toString)).build()
      built :+= graph
      val sqs = configure(SqsClient.builder().httpClient(http), e.sqs).build()
      built :+= sqs
      val secrets =
        configure(SecretsManagerClient.builder().httpClient(http), e.secretsManager).build()
      built :+= secrets
      val extra: Vector[AutoCloseable] = Vector(http) ++ ownedCredentials(credentials, access)
      val metric =
        config.s3Vectors.distanceMetric
          .flatMap(DistanceMetric.fromConfig)
          .getOrElse(DistanceMetric.COSINE)
      new LiveClients(
        new S3ObjectStore(s3),
        new DynamoKeyValueStore(ddb, tableSchemas(config)),
        new S3VectorsIndex(
          vectors,
          config.s3Vectors.vectorBucket,
          config.s3Vectors.dimension,
          metric
        ),
        new NeptuneGraphQuery(graph),
        new NeptuneBulkLoader(graph),
        new SqsMessageQueue(sqs),
        new SecretsManagerReader(secrets),
        (Vector(
          "embeddingQueueUrl" -> config.queues.embeddingQueueUrl,
          "embeddingDlqUrl" -> config.queues.embeddingDlqUrl
        ).collect { case (k, Some(u)) => k -> u }).toMap,
        built ++ extra
      )
    } catch {
      case NonFatal(t) =>
        (built :+ http).foreach(c =>
          try c.close()
          catch { case NonFatal(_) => () }
        )
        throw t
    }
  }

  /** The one HTTP client of a factory: `UrlConnectionHttpClient` with `ConnectTimeout` and the
    * given socket timeout.
    */
  private def httpClient(socket: Duration): SdkHttpClient =
    UrlConnectionHttpClient
      .builder()
      .connectionTimeout(ConnectTimeout)
      .socketTimeout(socket)
      .build()

  /** `DefaultCredentialsProvider` (deployed; it resolves nothing until the first signed request) or
    * a `StaticCredentialsProvider` of the synthetic stub identity.
    */
  private def credentialsFor(access: AwsAccess): AwsCredentialsProvider = access match {
    case AwsAccess.Deployed       => DefaultCredentialsProvider.builder().build()
    case AwsAccess.Stub(identity) =>
      StaticCredentialsProvider.create(
        AwsBasicCredentials.create(identity.keyId, StubIdentity.signingText(identity))
      )
  }

  /** The provider to close with the clients: the deployed one only. */
  private def ownedCredentials(
      credentials: AwsCredentialsProvider,
      access: AwsAccess
  ): Vector[AutoCloseable] = credentials match {
    case c: AutoCloseable if access == AwsAccess.Deployed => Vector(c)
    case _                                                => Vector.empty
  }

  /** SDK retries off, an API call timeout above the socket timeout, and an empty in-memory profile
    * file (no `~/.aws` file is read for client settings).
    */
  private def overrideConfiguration(socket: Duration): ClientOverrideConfiguration = {
    val emptyProfile = ProfileFile
      .builder()
      .content(new ByteArrayInputStream(Array.emptyByteArray))
      .`type`(ProfileFile.Type.CONFIGURATION)
      .build()
    ClientOverrideConfiguration
      .builder()
      .retryStrategy(AwsRetryStrategy.doNotRetry())
      .apiCallTimeout(socket.plus(ConnectTimeout).plusSeconds(5))
      .defaultProfileFile(emptyProfile)
      .defaultProfileName("default")
      .build()
  }

  /** An AWS region name such as `us-east-1` (the `application.region` rule of `ConfigValidator`).
    */
  private val RegionName = "^[a-z]{2}(?:-[a-z]+)+-[0-9]$".r

  /** The deployed reader-only factory (P16-WO-01e): one Secrets Manager client in `region` and
    * nothing else, for a run that reads the Anthropic key from Secrets Manager with no deployed
    * stack. It takes no endpoint override and needs no Neptune, S3, DynamoDB, S3 Vectors or SQS
    * setting. The client is configured as `build` configures its clients: one
    * `UrlConnectionHttpClient` (socket timeout `MinSocketTimeout`), `DefaultCredentialsProvider`,
    * SDK retries off, an empty profile file, the regional endpoint. Building it makes no AWS call
    * (the provider resolves on the first read). Refused, with nothing built, for a null, blank or
    * malformed `region`, and while a test framework is on the class path.
    */
  def secretReader(region: String): Either[StorageError, LiveSecretReader] =
    buildSecretReader(region, AwsAccess.Deployed, None)

  /** The offline-test twin of `secretReader`: the same client, signed with the synthetic
    * `identity`, aimed at `endpoint`, which must be an `http://127.0.0.1` or `http://localhost`
    * URL.
    */
  def stubbedSecretReader(
      region: String,
      endpoint: String,
      identity: StubIdentity = StubIdentity.Default
  ): Either[StorageError, LiveSecretReader] =
    buildSecretReader(region, AwsAccess.Stub(identity), Some(endpoint))

  private def buildSecretReader(
      region: String,
      access: AwsAccess,
      endpoint: Option[String]
  ): Either[StorageError, LiveSecretReader] =
    if (region == null || !RegionName.matches(region))
      Left(StorageError.Invalid("region must be an AWS region name such as us-east-1"))
    else if (endpoint.exists(u => u == null || !LocalUrl.matches(u)))
      Left(
        StorageError.Invalid(
          "the Secrets Manager endpoint must be http://127.0.0.1 or http://localhost for a " +
            "stubbed reader"
        )
      )
    else if (access == AwsAccess.Deployed && testFrameworkPresent)
      Left(
        StorageError.Invalid(
          "the deployed Secrets Manager reader is refused while a test framework is on the class " +
            "path; tests use LiveClients.stubbedSecretReader with a local endpoint"
        )
      )
    else
      try Right(createSecretReader(Region.of(region), access, endpoint))
      catch {
        case NonFatal(e) =>
          Left(
            StorageError.Invalid(s"Secrets Manager reader not built: ${e.getClass.getSimpleName}")
          )
      }

  private def createSecretReader(
      region: Region,
      access: AwsAccess,
      endpoint: Option[String]
  ): LiveSecretReader = {
    val http = httpClient(MinSocketTimeout)
    val credentials = credentialsFor(access)
    try {
      val b = SecretsManagerClient
        .builder()
        .httpClient(http)
        .region(region)
        .credentialsProvider(credentials)
        .overrideConfiguration(overrideConfiguration(MinSocketTimeout))
      endpoint.foreach(u => b.endpointOverride(URI.create(u)))
      val client = b.build()
      new LiveSecretReader(
        new SecretsManagerReader(client),
        Vector(client.serviceName()),
        Vector[AutoCloseable](client, http) ++ ownedCredentials(credentials, access)
      )
    } catch {
      case NonFatal(t) =>
        (Vector[AutoCloseable](http) ++ ownedCredentials(credentials, access)).foreach(c =>
          try c.close()
          catch { case NonFatal(_) => () }
        )
        throw t
    }
  }
}
