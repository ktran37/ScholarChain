package org.scholarchain.adversarial.p13b

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.matching.Regex

import org.scholarchain.adversarial.p13b.P13bKit.*

/** P13B-B8 items 1, 6 (static half) and 7; review findings P13B-R1-02 (MAJOR), P13B-R4-02,
  * P13B-R4-03 and P13B-R5-11.
  *
  * A source scan of the repository (`.scala` and `.java`; for R5-11 also the test resources of the
  * types in `ResourceExtensions`; no data, label or split-manifest file is opened):
  *
  *   - `boundary`: "only storage talks to S3, Neptune, DynamoDB, S3 Vectors, SQS, Secrets Manager".
  *     `modules/services/src/main` names nothing of the AWS SDK (`software.amazon...` or `awssdk`,
  *     in an import, a fully qualified reference, a rename or a brace import);
  *     `modules/rag/src/main` names only `services.bedrockruntime` and the SDK core packages listed
  *     in `RagAllowed`, and no SDK client class of another service; `storage-api`, `core`,
  *     `entity-resolution`, `hadoop` and `spark` main sources name nothing of the SDK. Scoped to
  *     `src/main` (services tests legitimately build stubbed SDK-backed clients, review
  *     P13B-R4-03).
  *   - `memory`: `modules/services/src/main` and `modules/rag/src/main` never reference the
  *     in-memory `SecretReader` / `MessageQueue` of `org.scholarchain.storage.api.memory` (they
  *     ship in storage-api main and must never be wired into a deployed composition, P13B-R4-02).
  *   - `live endpoints` (R5-11, R12-01): no test source under `modules/{module}/src/test` or
  *     `tests/`, and no test resource (every file under `src/test/resources` of every module and of
  *     every tree under `tests/`, types `ResourceExtensions`) names the Anthropic or Voyage API
  *     host or an AWS (amazonaws) host, except as reviewed in `ReviewedLiveLiterals`. Each reviewed
  *     entry is keyed by (file, host, occurrence count) and carries its reason (input the test
  *     expects to be refused, a default-value assertion with no client built, or an XML namespace).
  *     The check is exact both ways: a new literal in a listed file (a higher count or another
  *     host) fails, and so does a stale entry (a lower count). This file names no such host itself:
  *     its patterns are escaped and its self-test inputs are concatenated at run time.
  *   - `client construction` (item 6): no test source builds an AWS SDK client directly
  *     (`XxxClient.builder()` / `.create()`) or uses the SDK default provider chain; a test source
  *     that calls a raw model-client factory (`AnthropicLanguageModel.create`,
  *     `VoyageEmbedder.create`, `BedrockLanguageModel.create`, which bypass the `ClientAccess`
  *     test-framework guard) names only loopback or reserved (`.invalid`, `example.com`) hosts in
  *     its URL literals. Every other construction goes through `LiveClients.stubbed` /
  *     `ModelClients.build(..., ClientAccess.Stub())`, which refuse any non-loopback endpoint at
  *     run time, or the deployed factories, which refuse while MUnit is on the class path.
  *
  * Every check runs a negative self-test on synthetic source text first, and asserts the number of
  * files it read per module, so it cannot pass vacuously. Limits: a text scan; it does not follow a
  * reference built at run time (reflection, string concatenation of a package name); the runtime
  * half of item 6 is `P13bDeployedQuerySpec`'s loopback guard.
  */
class P13bSourceBoundarySpec extends munit.FunSuite {

  private val Modules = Vector(
    "core",
    "storage-api",
    "storage",
    "hadoop",
    "spark",
    "entity-resolution",
    "rag",
    "services"
  )

  private def mainSources(module: String): Vector[Path] =
    sources(repoRoot.resolve(s"modules/$module/src/main"))

  private def testSources: Vector[Path] =
    Modules.flatMap(m => sources(repoRoot.resolve(s"modules/$m/src/test"))) ++
      sources(repoRoot.resolve("tests"))

  /** The test-resource types the R5-11 scan reads (R12-01). Data fixtures (`.jsonl`, `.csv`,
    * `part-*`, `_SUCCESS`) are not read: they are dataset extracts, not configuration.
    */
  val ResourceExtensions: Vector[String] =
    Vector(".conf", ".json", ".properties", ".yaml", ".yml", ".txt")

  def isScannedResource(name: String): Boolean = {
    val n = name.toLowerCase(java.util.Locale.ROOT)
    ResourceExtensions.exists(n.endsWith)
  }

  /** The scanned files under one `src/test/resources` directory (no `target`), sorted. */
  def resourcesUnder(dir: Path): Vector[Path] =
    if (!Files.isDirectory(dir)) Vector.empty
    else {
      val s = Files.walk(dir)
      try
        s.iterator()
          .asScala
          .filter(Files.isRegularFile(_))
          .filter(f => isScannedResource(f.getFileName.toString))
          .filterNot(f => dir.relativize(f).iterator().asScala.exists(_.toString == "target"))
          .toVector
          .sortBy(_.toString)
      finally s.close()
    }

  /** Every `src/test/resources` tree: one per directory under `modules/` and under `tests/` (so a
    * new module or test tree is covered without a change here).
    */
  private def testResourceRoots: Vector[Path] =
    Vector("modules", "tests").flatMap { top =>
      val d = repoRoot.resolve(top)
      if (!Files.isDirectory(d)) Vector.empty
      else {
        val s = Files.list(d)
        try
          s.iterator()
            .asScala
            .filter(Files.isDirectory(_))
            .map(_.resolve("src/test/resources"))
            .filter(Files.isDirectory(_))
            .toVector
            .sortBy(_.toString)
        finally s.close()
      }
    }

  private def testResources: Vector[Path] = testResourceRoots.flatMap(resourcesUnder)

  // ---- the checkers (pure functions of a text; the self-tests feed them synthetic text) --------

  /** Any mention of the AWS SDK at all: `software.amazon`, `software . amazon`, or `awssdk`. */
  private val AnySdk: Regex = "software\\s*\\.\\s*amazon|awssdk".r

  def anySdk(text: String): Vector[String] = AnySdk.findAllIn(text).toVector

  /** The rag allowlist after `software.amazon.awssdk.` (P13B-R1-02; packages found in use in
    * `modules/rag/src/main` on 2026-11-18: auth.credentials, awscore.retry, awscore.exception,
    * core.client.config, core.exception, http (SdkHttpClient), http.urlconnection,
    * profiles.ProfileFile, regions.Region, services.bedrockruntime(.model)).
    */
  val RagAllowed: Vector[String] =
    Vector("services.bedrockruntime", "core", "regions", "auth", "http", "awscore", "profiles")

  /** The SDK client classes of the storage-owned services, by simple name (an alias of the package
    * would still have to name the class).
    */
  private val StorageClientClass: Regex =
    "\\b(S3|S3Async|DynamoDb|DynamoDbAsync|S3Vectors|S3VectorsAsync|Neptunedata|NeptunedataAsync|Sqs|SqsAsync|SecretsManager|SecretsManagerAsync)Client\\b".r

  private val SdkRef: Regex =
    "software\\s*\\.\\s*amazon\\s*\\.\\s*awssdk\\s*\\.\\s*([A-Za-z0-9_.{}]*)".r

  /** The rag violations of `text`: every SDK reference must continue with an allowed package, no
    * rename or wildcard of the SDK root, no storage-service client class.
    */
  def ragViolations(text: String): Vector[String] = {
    val refs = SdkRef.findAllMatchIn(text).toVector.map(_.group(1))
    val badRefs =
      refs.filterNot(rest => RagAllowed.exists(a => rest == a || rest.startsWith(a + ".")))
    val bareRoot = "software\\s*\\.\\s*amazon\\s*\\.\\s*(\\{|_|\\*)".r.findAllIn(text).toVector ++
      "software\\s*\\.\\s*amazon\\s*\\.\\s*awssdk\\s*(=>|\\}|,|\\s*$)".r.findAllIn(text).toVector
    val clientClasses = StorageClientClass.findAllIn(text).toVector
    badRefs.map("sdk:" + _) ++ bareRoot.map("root:" + _) ++ clientClasses.map("client:" + _)
  }

  /** The class and object names declared in storage-api main `memory` package (read from the
    * sources, so a new in-memory port is covered too).
    */
  private lazy val memoryNames: Vector[String] = {
    val dir =
      repoRoot.resolve("modules/storage-api/src/main/scala/org/scholarchain/storage/api/memory")
    val decl =
      "(?m)^\\s*(?:final\\s+|sealed\\s+|abstract\\s+|case\\s+)*(?:class|object|trait)\\s+([A-Za-z0-9_]+)".r
    sources(dir).flatMap(f => decl.findAllMatchIn(read(f)).map(_.group(1))).distinct
  }

  def memoryViolations(text: String, names: Vector[String]): Vector[String] = {
    val pkg = "storage\\s*\\.\\s*api\\s*\\.\\s*memory\\b".r.findAllIn(text).toVector
    val brace = "storage\\s*\\.\\s*api\\s*\\.\\s*\\{[^}]*\\bmemory\\b".r.findAllIn(text).toVector
    val cls = names.filter(n => s"\\b$n\\b".r.findFirstIn(text).isDefined)
    pkg ++ brace ++ cls
  }

  /** The live-endpoint host literals R5-11 names. */
  private val LiveHost: Regex =
    "(?i)api\\.anthropic\\.com|api\\.voyageai\\.com|[A-Za-z0-9.-]*amazonaws\\.com(?:\\.cn)?".r

  def liveHosts(text: String): Vector[String] = LiveHost.findAllIn(text).toVector

  /** The live hosts of `text`, lower-cased, with their occurrence counts. */
  def liveHostCounts(text: String): Map[String, Int] =
    liveHosts(text)
      .map(_.toLowerCase(java.util.Locale.ROOT))
      .groupMapReduce(identity)(_ => 1)(_ + _)

  /** One reviewed file: why none of its literals can reach the host, and the exact count of each
    * host it names.
    */
  final case class Reviewed(reason: String, hosts: Map[String, Int])

  /** The exact difference between the hosts `found` (file -> host -> count, files with at least one
    * host) and the `reviewed` allowlist: an unreviewed file, a host count higher than reviewed (a
    * new literal), or lower (a stale entry). Empty when they agree exactly.
    */
  def allowlistProblems(
      found: Map[String, Map[String, Int]],
      reviewed: Map[String, Reviewed]
  ): Vector[String] =
    (found.keySet ++ reviewed.keySet).toVector.sorted.flatMap { f =>
      val got = found.getOrElse(f, Map.empty)
      val want = reviewed.get(f).map(_.hosts).getOrElse(Map.empty)
      (got.keySet ++ want.keySet).toVector.sorted.flatMap { h =>
        val (g, w) = (got.getOrElse(h, 0), want.getOrElse(h, 0))
        if (g == w) None
        else if (!reviewed.contains(f)) Some(s"$f: unreviewed file names $h ($g times)")
        else if (g > w) Some(s"$f: $h found $g times, reviewed $w (a new live-host literal)")
        else Some(s"$f: $h found $g times, reviewed $w (stale allowlist count)")
      }
    }

  /** The B8 check, per file only (kept to show what R12-01 fixes): unreviewed files. */
  def perFileUnreviewed(
      found: Map[String, Map[String, Int]],
      reviewed: Map[String, Reviewed]
  ): Vector[String] = found.keySet.diff(reviewed.keySet).toVector.sorted

  /** Direct construction of an AWS SDK client, or the SDK default provider chain, in a test. */
  private val DirectSdk: Regex =
    ("\\b(?:S3|DynamoDb|S3Vectors|Neptunedata|Sqs|SecretsManager|BedrockRuntime)(?:Async)?Client\\s*\\.\\s*(?:builder|create)\\b" +
      "|\\bDefault" + "CredentialsProvider\\b|\\bProfile" + "CredentialsProvider\\b|\\bEnvironmentVariable" +
      "CredentialsProvider\\b|\\bInstanceProfile" + "CredentialsProvider\\b|\\bContainer" +
      "CredentialsProvider\\b").r

  def directSdk(text: String): Vector[String] = DirectSdk.findAllIn(text).toVector

  private val RawFactory: Regex =
    "\\b(?:AnthropicLanguageModel|VoyageEmbedder|BedrockLanguageModel)\\s*\\.\\s*create\\s*\\(".r

  private val UrlLiteral: Regex = "(?i)\"(https?)://([^/\"\\s:?#]*)".r

  /** The URL hosts of `text` that are neither loopback nor reserved names (RFC 2606/6761). */
  def nonLocalUrlHosts(text: String): Vector[String] =
    UrlLiteral
      .findAllMatchIn(text)
      .map(_.group(2).toLowerCase)
      .filterNot(h =>
        h.isEmpty || LoopbackGuard.isLoopback(h) || h.endsWith(".invalid") || h == "example.com" ||
          h.endsWith(".example") || h.endsWith(".test") || h.startsWith("$")
      )
      .toVector

  // the host names, built at run time so that this file's own text names none of them
  private val Com = ".com"
  private val AnthropicHost = "api.anthropic" + Com
  private val VoyageHost = "api.voyageai" + Com
  private def aws(prefix: String): String = prefix + "amazonaws" + Com

  /** Reviewed test files that name a live host, keyed by (file, host, occurrence count), and why
    * none of them can reach it. Paths are relative to the repository root; hosts are lower-cased.
    * Each occurrence was reviewed by reading on 2026-11-18 (B8); the counts were taken on
    * 2026-11-18 (B8-REPAIR-01). A new literal in one of these files changes a count and fails.
    */
  val ReviewedLiveLiterals: Map[String, Reviewed] = Map(
    "modules/core/src/test/scala/org/scholarchain/core/config/LiveClientConfigSpec.scala" ->
      Reviewed(
        "config contract only (core builds no client): default base URL equality and the URL and SQS URL validator, accepted and refused inputs",
        Map(
          AnthropicHost -> 13,
          VoyageHost -> 3,
          aws("sqs.us-east-1.") -> 9,
          aws("us-east-1.queue.") -> 1,
          aws("sqs.cn-north-1.") + ".cn" -> 1,
          aws("sqs.us-gov-west-1.") -> 1
        )
      ),
    "modules/core/src/test/scala/org/scholarchain/core/config/ConfigFixtures.scala" ->
      Reviewed(
        "config fixture values (core builds no client); fixtures with these hosts are only decoded and validated",
        Map(AnthropicHost -> 1, VoyageHost -> 1, aws("sqs.us-east-1.") -> 2)
      ),
    "modules/core/src/test/scala/org/scholarchain/core/config/StorageLoadConfigSpec.scala" ->
      Reviewed(
        "HOCON config parsing of queue URLs (core builds no client)",
        Map(aws("sqs.us-east-1.") -> 2)
      ),
    "modules/storage/src/test/scala/org/scholarchain/storage/aws/LiveClientsFactorySpec.scala" ->
      Reviewed(
        "an https AWS endpoint override given to LiveClients.stubbed, which the test expects to be REFUSED (stub mode needs http loopback)",
        Map(aws("s3.eu-west-1.") -> 1)
      ),
    "modules/storage/src/test/scala/org/scholarchain/storage/aws/ObjectStoreContractSpec.scala" ->
      Reviewed(
        "the S3 XML namespace URI inside a stub's response body (not an endpoint)",
        Map(aws("s3.") -> 1)
      ),
    "modules/storage/src/test/scala/org/scholarchain/storage/aws/S3ObjectStoreRequestSpec.scala" ->
      Reviewed(
        "the S3 XML namespace URI inside a stub's response body (not an endpoint)",
        Map(aws("s3.") -> 1)
      ),
    "modules/rag/src/test/scala/org/scholarchain/rag/clients/ModelClientsSpec.scala" ->
      Reviewed(
        "BaseUrls.join string arithmetic (no client built, no request sent)",
        Map(AnthropicHost -> 2, VoyageHost -> 2)
      ),
    "modules/services/src/test/scala/org/scholarchain/services/DeployedCompositionSpec.scala" ->
      Reviewed(
        "DeployedRules.problems inputs (refused or accepted as configuration only; no client built from them)",
        Map(AnthropicHost -> 1, aws("sqs.eu-west-1.") -> 3, aws("sqs.us-east-1.") -> 1)
      ),
    "modules/services/src/test/scala/org/scholarchain/services/BatchMainSpec.scala" ->
      Reviewed(
        "deployed-shape SQS URLs for BatchMain runs over injected in-memory ports (no SQS client built); Access.Deployed live factories refuse under MUnit",
        Map(aws("sqs.eu-west-1.") -> 2)
      ),
    "modules/spark/src/test/scala/org/scholarchain/spark/CourseCloudConfigSpec.scala" ->
      Reviewed(
        "a NEPTUNE_ENDPOINT render value with a made-up cluster ID (c0ffee000000), reviewed 2026-11-21: only parsed by ConfigLoader (core; HostRe check, no lookup), compared in assertions and copied into a temp-dir run manifest; spark depends only on core and builds no Neptune or other network client",
        Map(aws("scholarchain-course-graph.cluster-c0ffee000000.us-east-1.neptune.") -> 1)
      )
  )

  // ---- self-tests: the checkers find what they must, on synthetic text ------------------------

  test(
    "self-test: the SDK checkers flag imports, fully qualified references, renames and clients"
  ) {
    val services = Vector(
      "import software.amazon.awssdk.services.s3.S3Client",
      "val c = software.amazon.awssdk.services.dynamodb.DynamoDbClient.create()",
      "import software.amazon.{awssdk => sdk}",
      "import software . amazon . awssdk.core.SdkBytes",
      "val x = _root_.software.amazon.awssdk.regions.Region.US_EAST_1"
    )
    services.foreach(t => assert(anySdk(t).nonEmpty, t))
    assertEquals(anySdk("import org.scholarchain.storage.aws.LiveClients"), Vector.empty)
    assertEquals(anySdk("// amazon software is mentioned in prose"), Vector.empty)

    val ragOk = Vector(
      "import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient",
      "import software.amazon.awssdk.services.bedrockruntime.model.*",
      "import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient",
      "import software.amazon.awssdk.core.exception.SdkClientException",
      "import software.amazon.awssdk.awscore.retry.AwsRetryStrategy",
      "import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider",
      "import software.amazon.awssdk.profiles.ProfileFile",
      "import software.amazon.awssdk.regions.Region"
    )
    ragOk.foreach(t => assertEquals(ragViolations(t), Vector.empty, t))
    val ragBad = Vector(
      "import software.amazon.awssdk.services.s3.S3Client",
      "import software.amazon.awssdk.services.dynamodb.model.GetItemRequest",
      "val v = software.amazon.awssdk.services.s3vectors.S3VectorsClient.builder()",
      "import software.amazon.awssdk.services.neptunedata.NeptunedataClient",
      "import software.amazon.awssdk.services.sqs.SqsClient",
      "import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient",
      "import software.amazon.awssdk.services.{bedrockruntime, s3}",
      "import software.amazon.awssdk.{services => svc}",
      "import software.amazon.{awssdk => sdk}",
      "import software.amazon.awssdk._",
      "import software.amazon.awssdk.services.*",
      "val c: svc.s3.S3Client = null",
      "SecretsManagerClient.create()"
    )
    ragBad.foreach(t => assert(ragViolations(t).nonEmpty, t))
  }

  test("self-test: the memory checker flags the package, a brace import and the class names") {
    val names = Vector("InMemorySecretReader", "InMemoryMessageQueue")
    val bad = Vector(
      "import org.scholarchain.storage.api.memory.InMemorySecretReader",
      "import org.scholarchain.storage.api.{memory => m}",
      "import org.scholarchain.storage.api.{SecretReader, memory}",
      "val q = new InMemoryMessageQueue(Set.empty)",
      "val r = org.scholarchain.storage.api.memory.InMemorySecretReader(Map.empty)"
    )
    bad.foreach(t => assert(memoryViolations(t, names).nonEmpty, t))
    assertEquals(
      memoryViolations("import org.scholarchain.storage.api.{SecretReader, MessageQueue}", names),
      Vector.empty
    )
    assertEquals(
      memoryViolations("val inMemoryCache = new InMemoryAdjudicationCache", names),
      Vector.empty
    )
    // the names come from the storage-api sources, not from this file
    assert(memoryNames.contains("InMemorySecretReader"), memoryNames.toString)
    assert(memoryNames.contains("InMemoryMessageQueue"), memoryNames.toString)
  }

  test("self-test: the live-host, direct-SDK and raw-factory URL checkers") {
    Vector(
      s"\"https://$AnthropicHost\"",
      s"base = \"https://$VoyageHost/v1\"",
      s"\"https://${aws("s3.us-east-1.")}\"",
      s"\"https://${aws("sqs.cn-north-1.")}.cn/123456789012/q\"",
      s"\"HTTPS://${AnthropicHost.toUpperCase(java.util.Locale.ROOT)}\""
    ).foreach(t => assert(liveHosts(t).nonEmpty, t))
    assertEquals(liveHosts("\"http://127.0.0.1:4566\" and api.example.invalid"), Vector.empty)
    Vector(
      "S3Client.builder().build()",
      "val d = DynamoDbClient.create()",
      "BedrockRuntimeClient.builder()",
      "SqsAsyncClient.builder()",
      "Default" + "CredentialsProvider.create()",
      "Profile" + "CredentialsProvider.builder()"
    ).foreach(t => assert(directSdk(t).nonEmpty, t))
    assertEquals(directSdk("LiveClients.stubbed(config)"), Vector.empty)
    assertEquals(nonLocalUrlHosts("\"http://127.0.0.1:9\" \"http://localhost:1/x\""), Vector.empty)
    assertEquals(
      nonLocalUrlHosts("\"http://example.com\" \"https://proxy.example.invalid\""),
      Vector.empty
    )
    assertEquals(nonLocalUrlHosts(s"\"https://$AnthropicHost\""), Vector(AnthropicHost))
    assertEquals(nonLocalUrlHosts("\"http://10.0.0.5:8080/v1\""), Vector("10.0.0.5"))
    assert(
      RawFactory.findFirstIn("AnthropicLanguageModel.create(settings, key, t, sink)").isDefined
    )
    assert(RawFactory.findFirstIn("VoyageEmbedder .create (").isDefined)
  }

  test(
    "self-test (R12-01): a new live-host literal in an allowlisted file fails the (file, host, count) check"
  ) {
    val file = "modules/services/src/test/scala/org/scholarchain/services/BatchMainSpec.scala"
    val real = read(repoRoot.resolve(file))
    val exact = Map(file -> liveHostCounts(real))
    // the real file agrees with its entry
    assertEquals(allowlistProblems(exact, ReviewedLiveLiterals.filter(_._1 == file)), Vector.empty)

    // the same host once more, and a new host, in the same reviewed file
    val sameHost = real + s"\nval extra = \"https://${aws("sqs.eu-west-1.")}/1/q\"\n"
    val newHost = real + s"\nval extra = \"https://$AnthropicHost/v1\"\n"
    for (t <- Vector(sameHost, newHost)) {
      val found = Map(file -> liveHostCounts(t))
      val problems = allowlistProblems(found, ReviewedLiveLiterals.filter(_._1 == file))
      assert(problems.exists(_.contains("a new live-host literal")), problems.toString)
      // fail-before: the B8 per-file check accepted it (the file is listed)
      assertEquals(perFileUnreviewed(found, ReviewedLiveLiterals), Vector.empty)
    }
    // a literal removed from a reviewed file is a stale count (the check is exact both ways)
    val fewer = Map(file -> Map(aws("sqs.eu-west-1.") -> 1))
    val stale = allowlistProblems(fewer, ReviewedLiveLiterals.filter(_._1 == file))
    assert(stale.exists(_.contains("stale allowlist count")), stale.toString)
    // a reviewed file that names no host any more is stale too
    val gone = allowlistProblems(Map.empty, ReviewedLiveLiterals.filter(_._1 == file))
    assert(gone.nonEmpty && gone.forall(_.contains("stale")), gone.toString)
    // a host differing only in case counts as the same host
    assertEquals(
      liveHostCounts(s"\"https://${aws("SQS.EU-WEST-1.").toUpperCase(java.util.Locale.ROOT)}\""),
      Map(aws("sqs.eu-west-1.") -> 1)
    )
  }

  test("self-test (R12-01): a live host in a test resource file is found and is unreviewed") {
    // the resource types read, and the data fixtures not read
    Vector("application.conf", "x.JSON", "log4j2.properties", "a.yaml", "a.yml", "SOURCE.txt")
      .foreach(n => assert(isScannedResource(n), n))
    Vector("part-00000.jsonl", "part-00000.csv", "part-00000", "_SUCCESS", "A.scala")
      .foreach(n => assert(!isScannedResource(n), n))

    // a HOCON and a JSON resource with a live host, quoted or not, are flagged as unreviewed
    val conf = "modules/services/src/test/resources/p13b-synthetic.conf"
    val json = "modules/rag/src/test/resources/p13b-synthetic.json"
    val found = Map(
      conf -> liveHostCounts(s"endpoint = https://$AnthropicHost/v1\nqueue = \"${aws("sqs.")}\"\n"),
      json -> liveHostCounts(s"""{"baseUrl": "https://$VoyageHost/v1"}""")
    )
    assertEquals(found(conf), Map(AnthropicHost -> 1, aws("sqs.") -> 1))
    // (only the two synthetic files are judged here; the reviewed files are absent from `found`,
    // so the full allowlist would also report them stale)
    val problems = allowlistProblems(found, ReviewedLiveLiterals)
      .filter(p => p.startsWith(conf) || p.startsWith(json))
    assertEquals(problems.size, 3, problems.toString)
    assert(problems.forall(_.contains("unreviewed file")), problems.toString)

    // the resource walk reads such a file from disk (a temporary tree, removed afterwards), and
    // skips the data-fixture types and any target directory
    val tmp = Files.createTempDirectory("p13b-r12-01")
    try {
      val res = tmp.resolve("src/test/resources")
      Files.createDirectories(res.resolve("config"))
      Files.createDirectories(res.resolve("target"))
      Files.writeString(res.resolve("config/live.conf"), s"url = \"https://$AnthropicHost\"")
      Files.writeString(res.resolve("data.jsonl"), s"""{"u": "https://$AnthropicHost"}""")
      Files.writeString(res.resolve("target/copy.conf"), s"url = \"https://$AnthropicHost\"")
      val walked = resourcesUnder(res)
      assertEquals(
        walked.map(p => res.relativize(p).toString.replace('\\', '/')),
        Vector("config/live.conf")
      )
      assertEquals(liveHostCounts(read(walked.head)), Map(AnthropicHost -> 1))
      // fail-before: the B8 scan's file walk (`P13bKit.sources`, `.scala` and `.java` only) never
      // read this resource
      assertEquals(sources(res), Vector.empty)
    } finally {
      val s = Files.walk(tmp)
      try s.iterator().asScala.toVector.sortBy(-_.getNameCount).foreach(Files.deleteIfExists)
      finally s.close()
    }
  }

  // ---- the scans --------------------------------------------------------------------------

  test(
    "R1-02: every module's src/main was read (non-vacuous), and the scan scope is src/main only"
  ) {
    val counts = Modules.map(m => m -> mainSources(m).size).toMap
    Modules.foreach(m => assert(counts(m) > 0, s"modules/$m/src/main: no source read ($counts)"))
    // the scope excludes tests (services tests may name SDK types to build stubbed clients, review
    // P13B-R4-03): no main path is a test path
    assert(Modules.flatMap(mainSources).forall(p => rel(p).contains("/src/main/")))
    println(
      s"[P13B-B8] R1-02 main sources read per module: ${Modules.map(m => s"$m=${counts(m)}").mkString(", ")}"
    )
  }

  test("R1-02 (MAJOR): modules/services/src/main names nothing of the AWS SDK") {
    val files = mainSources("services")
    assert(files.size >= 10, files.size.toString)
    val hits = files.flatMap(f => anySdk(read(f)).map(h => s"${rel(f)}: $h"))
    assertEquals(hits, Vector.empty, hits.mkString("\n"))
  }

  test("R1-02 (MAJOR): modules/rag/src/main names only bedrockruntime and the SDK core packages") {
    val files = mainSources("rag")
    val hits = files.flatMap(f => ragViolations(read(f)).map(h => s"${rel(f)}: $h"))
    assertEquals(hits, Vector.empty, hits.mkString("\n"))
    // non-vacuous: rag does use the SDK (Bedrock), and every reference was classified
    val used = files
      .flatMap(f => SdkRef.findAllMatchIn(read(f)).map(_.group(1)))
      .map(r => RagAllowed.find(a => r == a || r.startsWith(a + ".")).get)
      .distinct
      .sorted
    assert(used.contains("services.bedrockruntime"), used.toString)
    println(s"[P13B-B8] R1-02 rag SDK packages in use: ${used.mkString(", ")}")
  }

  test(
    "R1-02: storage-api, core, entity-resolution, hadoop and spark main name nothing of the SDK"
  ) {
    for (m <- Vector("storage-api", "core", "entity-resolution", "hadoop", "spark")) {
      val hits = mainSources(m).flatMap(f => anySdk(read(f)).map(h => s"${rel(f)}: $h"))
      assertEquals(hits, Vector.empty, s"$m:\n" + hits.mkString("\n"))
    }
    // the SDK lives in storage main (non-vacuous: the checker would see it there)
    assert(mainSources("storage").exists(f => anySdk(read(f)).nonEmpty))
  }

  test("R4-02: services and rag main never reference org.scholarchain.storage.api.memory") {
    assert(memoryNames.nonEmpty)
    for (m <- Vector("services", "rag")) {
      val hits =
        mainSources(m).flatMap(f =>
          memoryViolations(read(f), memoryNames).map(h => s"${rel(f)}: $h")
        )
      assertEquals(hits, Vector.empty, s"$m:\n" + hits.mkString("\n"))
    }
    // non-vacuous: services TESTS do use them (the checker sees them there)
    assert(
      sources(repoRoot.resolve("modules/services/src/test"))
        .exists(f => memoryViolations(read(f), memoryNames).nonEmpty)
    )
  }

  test(
    "R5-11 / R12-01: no test source or test resource names a live provider or AWS host beyond the reviewed (file, host, count) entries"
  ) {
    val srcs = testSources
    assert(srcs.size > 100, srcs.size.toString)
    // non-vacuous: test resources of several modules are read, of several types
    val res = testResources
    val resModules = res.map(p => rel(p).split('/').take(2).mkString("/")).distinct.sorted
    assert(res.size >= 10, res.map(rel).toString)
    assert(resModules.contains("modules/services"), resModules.toString)
    assert(resModules.contains("modules/spark"), resModules.toString)
    val byExt = res
      .groupBy(p =>
        p.getFileName.toString
          .toLowerCase(java.util.Locale.ROOT)
          .reverse
          .takeWhile(_ != '.')
          .reverse
      )
      .map((k, v) => k -> v.size)
    assert(byExt.contains("json") && byExt.contains("conf"), byExt.toString)
    // every resource read is under a src/test/resources tree (no main resource, no target)
    assert(res.forall(p => rel(p).contains("/src/test/resources/")), res.map(rel).toString)
    assert(!res.exists(p => rel(p).split('/').contains("target")))

    val found = (srcs ++ res)
      .map(f => rel(f) -> liveHostCounts(read(f)))
      .filter(_._2.nonEmpty)
      .toMap
    val problems = allowlistProblems(found, ReviewedLiveLiterals)
    def literal(m: Map[String, Int]) =
      m.toVector.sorted.map((h, n) => s"\"$h\" -> $n").mkString("Map(", ", ", ")")
    assertEquals(
      problems,
      Vector.empty,
      problems.mkString("\n") + "\nfound:\n" +
        found.toVector.sortBy(_._1).map((f, m) => s"$f -> ${literal(m)}").mkString("\n")
    )
    // this file names no live host itself (its inputs are built at run time)
    assert(
      !found.keySet.exists(_.endsWith("/P13bSourceBoundarySpec.scala")),
      found.keySet.toString
    )
    println(
      s"[P13B-B8] R5-11/R12-01: ${srcs.size} test sources and ${res.size} test resources read " +
        s"(${byExt.toVector.sorted.map((k, v) => s"$k=$v").mkString(", ")}; ${resModules.mkString(", ")}); " +
        s"${found.size} files name a live host, ${found.values.map(_.values.sum).sum} literals, all reviewed exactly"
    )
  }

  test("item 6: no test builds an AWS SDK client directly or uses the SDK default provider chain") {
    val all = testSources
    val self =
      "tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/P13bSourceBoundarySpec.scala"
    val hits = all
      .filterNot(f => rel(f) == self)
      .flatMap(f => directSdk(read(f)).map(h => s"${rel(f)}: $h"))
    assertEquals(hits, Vector.empty, hits.mkString("\n"))
  }

  test("item 6: a test calling a raw model-client factory names loopback or reserved hosts only") {
    val self =
      "tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/P13bSourceBoundarySpec.scala"
    val callers = testSources
      .filterNot(f => rel(f) == self)
      .filter(f => RawFactory.findFirstIn(read(f)).isDefined)
    assert(callers.nonEmpty, "non-vacuous: rag client tests call the raw factories")
    val hits = callers.flatMap(f => nonLocalUrlHosts(read(f)).map(h => s"${rel(f)}: $h"))
    assertEquals(hits, Vector.empty, hits.mkString("\n"))
    // the raw factories are package private to rag.clients (review P13B-R5-11), so only sources in
    // that package can call them
    callers.foreach(f =>
      assert(
        read(f).contains("package org.scholarchain.rag.clients"),
        s"${rel(f)} calls a raw factory outside org.scholarchain.rag.clients"
      )
    )
  }
}
