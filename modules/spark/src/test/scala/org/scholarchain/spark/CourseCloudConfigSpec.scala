package org.scholarchain.spark

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}
import java.security.MessageDigest

import org.scholarchain.core.*
import org.scholarchain.core.config.*

/** P15-WO-17: the course cloud configuration documents of the A and B Spark stages
  * (`modules/spark/conf/course/application.conf`, a template with seven post-apply placeholders,
  * and `modules/spark/conf/course/spark-analytics.conf`, staged verbatim). Checks that they pass
  * the core validators, that the template fails closed until rendered, that the Spark-read values
  * equal the deployed runtime configuration, that the benchmark IDs are the node IDs of the
  * documented DBLP positions, and that the documents drive a full run on a fixture of those DBLP
  * records.
  */
class CourseCloudConfigSpec extends SparkSuite {

  // the entry-point test runs the whole production pipeline: 10.341 s
  // (docs/agent-runs/phase-17/verification/p17-late/spark-test-reports/), about a third of the
  // 30 s default; Phase 17 attempt 1 slowed tests 5 to 8 times (RepairR2Spec failed at 75.8 s)
  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  /** The repository root, found from the working directory (a forked test may start in the module
    * directory or in the root).
    */
  private lazy val root: Path = {
    var p = Paths.get("").toAbsolutePath
    while (
      p != null && !(Files
        .exists(p.resolve("build.sbt")) && Files.isDirectory(p.resolve("modules/spark")))
    )
      p = p.getParent
    assert(p != null, "repository root not found from the working directory")
    p
  }
  private def read(rel: String): String = Files.readString(root.resolve(rel), UTF_8)

  private val AppDoc = "modules/spark/conf/course/application.conf"
  private val SparkDoc = "modules/spark/conf/course/spark-analytics.conf"
  private val LocalSparkDoc =
    "modules/spark/src/test/resources/config/local-sample-spark-analytics.conf"
  private val Tfvars = "infra/terraform/envs/course/course.tfvars"

  /** Field -> placeholder name: the values that exist only after `terraform apply`. */
  private val PostApply: Map[String, String] = Map(
    "application.awsAccountId" -> "SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID",
    "storage.rawBucket" -> "RAW_BUCKET",
    "storage.curatedBucket" -> "CURATED_BUCKET",
    "storage.graphBucket" -> "GRAPH_BUCKET",
    "storage.ragBucket" -> "RAG_BUCKET",
    "neptune.endpoint" -> "NEPTUNE_ENDPOINT",
    "s3Vectors.vectorBucket" -> "VECTOR_BUCKET"
  )

  /** The AWS documentation example account: a stand-in for the real account in tests only. */
  private val DocAccount = "123456789012"

  /** The values `terraform output` gives for an account, by the Terraform naming rules:
    * `scholarchain-<environment>` (envs/course/main.tf:4), suffix = first 8 hex of sha256(account)
    * (main.tf:14), buckets `<prefix>-<suffix>-<key>` (modules/data-lake/main.tf:29), vector bucket
    * `<prefix>-<suffix>-vectors` (modules/vectors/main.tf:32), Neptune cluster `<prefix>-graph`
    * (modules/neptune/main.tf:25) with an AWS-generated cluster resource ID (the one used here is
    * made up).
    */
  private def outputsFor(account: String): Map[String, String] = {
    val suffix = MessageDigest
      .getInstance("SHA-256")
      .digest(account.getBytes(UTF_8))
      .map(b => f"${b & 0xff}%02x")
      .mkString
      .take(8)
    val prefix = s"scholarchain-course-$suffix"
    Map(
      "SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID" -> account,
      "RAW_BUCKET" -> s"$prefix-raw",
      "CURATED_BUCKET" -> s"$prefix-curated",
      "GRAPH_BUCKET" -> s"$prefix-graph",
      "RAG_BUCKET" -> s"$prefix-rag",
      "NEPTUNE_ENDPOINT" -> "scholarchain-course-graph.cluster-c0ffee000000.us-east-1.neptune.amazonaws.com",
      "VECTOR_BUCKET" -> s"$prefix-vectors"
    )
  }

  /** Rendering rule cloud-config-render/1: textual token replacement, then no `${` may remain. */
  private def render(text: String, values: Map[String, String]): String = {
    val out = values.foldLeft(text) { case (t, (name, v)) =>
      assert(v.nonEmpty, s"$name is empty")
      t.replace("${" + name + "}", v)
    }
    assert(!out.contains("${"), "a placeholder remains after rendering")
    out
  }

  private def loadMain(text: String, env: Map[String, String] = Map.empty) =
    ConfigLoader.load(Vector(ConfigDocument("application.conf", text)), HoconDocumentParser, env)

  private def loadSpark(text: String) =
    ConfigLoader.loadSparkAnalytics(
      Vector(ConfigDocument("spark-analytics.conf", text)),
      HoconDocumentParser,
      Map.empty
    )

  private def mainConfig: ScholarChainConfig =
    loadMain(render(read(AppDoc), outputsFor(DocAccount))).fold(vs => fail(vs.toString), identity)
  private def sparkConfig(text: String = read(SparkDoc)): SparkAnalyticsConfig =
    loadSpark(text).fold(vs => fail(vs.toString), identity)

  /** `"<key>" = "<value>"` entries of the committed course tfvars (read only). */
  private lazy val tfvars: Map[String, String] = {
    val quoted = "^\\s*\"([^\"]+)\"\\s*=\\s*\"([^\"]*)\"".r
    val plain = "^\\s*([a-z_]+)\\s*=\\s*\"?([^\"#]*?)\"?\\s*(?:#.*)?$".r
    read(Tfvars).linesIterator.flatMap {
      case quoted(k, v) => Some(k -> v)
      case plain(k, v)  => Some(k -> v.trim)
      case _            => None
    }.toMap
  }

  /** The string leaves of a JSON tree that hold a `${...}` token, by dotted path. */
  private def placeholderLeaves(
      v: ujson.Value,
      path: Vector[String] = Vector.empty
  ): Map[String, String] =
    v match {
      case o: ujson.Obj => o.obj.toVector.flatMap((k, c) => placeholderLeaves(c, path :+ k)).toMap
      case ujson.Str(s) if s.contains("${") => Map(path.mkString(".") -> s)
      case _                                => Map.empty
    }

  // ---- the template: placeholders, fail-closed, rendered validation ----------------------------

  test(
    "the config-v1 template holds exactly the seven post-apply placeholders, each as a whole value"
  ) {
    val tree = HoconDocumentParser
      .parse("application.conf", read(AppDoc))
      .fold(vs => fail(vs.toString), identity)
    assertEquals(placeholderLeaves(tree), PostApply.map((f, n) => f -> ("${" + n + "}")))
    // every name is one ConfigResolver may read (fail-closed instead of a barred-name error)
    PostApply.values.foreach(n => assert(ConfigSchema.placeholderAllowed(n), n))
    // no other dollar-brace anywhere in the text, comments included, so "none remains" is exact
    val tokens =
      "\\$\\{([A-Za-z_][A-Za-z0-9_]*)\\}".r.findAllMatchIn(read(AppDoc)).map(_.group(1)).toVector
    assertEquals(tokens.sorted, PostApply.values.toVector.sorted)
    assertEquals(read(AppDoc).sliding(2).count(_ == "${"), PostApply.size)
  }

  test("an unrendered template fails closed: every post-apply field is UNRESOLVED_PLACEHOLDER") {
    val vs = loadMain(read(AppDoc)).fold(identity, c => fail(s"loaded unrendered: $c"))
    assertEquals(vs.map(_.code).distinct, Vector(ViolationCode.UNRESOLVED_PLACEHOLDER))
    assertEquals(vs.map(_.path).toSet, PostApply.keySet)
    // the Spark entry point passes only SCHOLARCHAIN_* variables; an unrelated one changes nothing
    assert(loadMain(read(AppDoc), Map("SCHOLARCHAIN_UNRELATED" -> "x")).isLeft)
  }

  test("the rendered template passes the config-v1 validator with the course resource names") {
    val values = outputsFor(DocAccount)
    val rendered = render(read(AppDoc), values)
    val c = mainConfig
    assertEquals(ConfigValidator.validate(c), Vector.empty[Violation])
    assertEquals(
      (c.application.environment, c.application.region, c.application.awsAccountId),
      ("course", "us-east-1", DocAccount)
    )
    assertEquals(
      Vector(
        c.storage.rawBucket,
        c.storage.curatedBucket,
        c.storage.graphBucket,
        c.storage.ragBucket
      ),
      Vector("RAW_BUCKET", "CURATED_BUCKET", "GRAPH_BUCKET", "RAG_BUCKET").map(values)
    )
    assert(
      c.storage.rawBucket.matches("^scholarchain-course-[0-9a-f]{8}-raw$"),
      c.storage.rawBucket
    )
    assertEquals((c.neptune.endpoint, c.neptune.port), (values("NEPTUNE_ENDPOINT"), 8182))
    assertEquals(c.s3Vectors.vectorBucket, values("VECTOR_BUCKET"))
    assertEquals(
      Vector(
        c.s3Vectors.indexes.researchers,
        c.s3Vectors.indexes.communities,
        c.s3Vectors.indexes.abstracts,
        c.s3Vectors.indexes.paths,
        c.s3Vectors.indexes.topicInstitutions
      ),
      Vector(
        "researcher-profile-v1",
        "collaboration-community-v1",
        "paper-abstract-v1",
        "collaboration-path-v1",
        "topic-institution-summary-v1"
      )
    )
    assertEquals((c.s3Vectors.dimension, c.s3Vectors.distanceMetric), (Some(256), Some("cosine")))
    // rendering changes nothing but the seven tokens
    assertEquals(rendered.linesIterator.size, read(AppDoc).linesIterator.size)
    // the same values through the environment overlay give the same configuration
    val viaEnv = loadMain(
      read(AppDoc),
      PostApply.map((f, n) => ConfigSchema.envName(f.split('.').toVector) -> values(n))
    )
    assertEquals(viaEnv, Right(c))
  }

  test("the values Spark reads equal the deployed runtime configuration (course.tfvars)") {
    val c = mainConfig
    assertEquals(c.application.environment, tfvars("environment"))
    assertEquals(c.application.region, tfvars("region"))
    assertEquals(c.graph.policyVersion, tfvars("graph.policyVersion"))
    assertEquals(c.graph.windows.map(_.label).mkString(","), tfvars("graph.windows"))
    assertEquals(c.entityResolution.policyVersion, tfvars("entityResolution.policyVersion"))
    assertEquals(
      (c.bridge.sampleSize.toString, c.bridge.maxIterations.toString, c.bridge.randomSeed.toString),
      (tfvars("bridge.sampleSize"), tfvars("bridge.maxIterations"), tfvars("bridge.randomSeed"))
    )
    // the Spark selector of sampled betweenness (CommunitiesJob); the runtime string would skip it
    assertEquals(c.bridge.algorithm, "approxBetweenness")
    assertEquals(c.s3Vectors.dimension.map(_.toString), Some(tfvars("vector_dimension")))
    assertEquals(c.neptune.queryTimeoutMs.toString, tfvars("neptune.queryTimeoutMs"))
    assertEquals(c.models.synthesisModel, tfvars("models.synthesisModel"))
    assertEquals(c.retrieval.contextTokenBudget.toString, tfvars("retrieval_context_token_budget"))
  }

  // ---- the Spark analytics document ------------------------------------------------------------

  test("the spark-analytics document passes its validator and needs no rendering") {
    val s = sparkConfig()
    assertEquals(SparkAnalyticsConfigValidator.validate(s), Vector.empty[Violation])
    assert(!read(SparkDoc).contains("${"))
    assert(s.sparkAnalytics.checkpointDir.startsWith("hdfs:///"), s.sparkAnalytics.checkpointDir)
  }

  test("partitions follow the stated rule: vCPUs of B's largest worker set, the same for A and B") {
    val p = sparkConfig().sparkAnalytics.partitions
    assertEquals(tfvars("emr_instance_type"), "m6g.xlarge")
    val vcpus = 4 // m6g.xlarge
    val workers = tfvars("emr_core_nodes").toInt + tfvars("emr_spot_task_max_nodes").toInt
    assertEquals((p.graph, p.output, p.shuffle), (workers * vcpus, 1, workers * vcpus))
  }

  test("every value other than pairs, partitions and checkpointDir is the reviewed fixture value") {
    val s = sparkConfig().sparkAnalytics
    val local = sparkConfig(read(LocalSparkDoc)).sparkAnalytics
    assertEquals(
      s.copy(
        paths = s.paths.copy(benchmarkPairs = Vector.empty),
        partitions = local.partitions,
        checkpointDir = local.checkpointDir
      ),
      local.copy(paths = local.paths.copy(benchmarkPairs = Vector.empty))
    )
  }

  /** The documented positions of rule cloud-benchmark-pairs/1: (DBLP key, ordinal) per endpoint. */
  private val PairPositions: Vector[((String, Int), (String, Int))] = Vector(
    ("reference/mediated/MullennixS08", 0) -> ("reference/mediated/MullennixS08", 1),
    ("reference/mediated/OkdieG08", 0) -> ("reference/mediated/GuadagnoA08", 1),
    ("reference/mediated/MullennixS08", 0) -> ("reference/mediated/OkdieG08", 0)
  )

  test("each benchmark ID is the node ID of the documented unmerged DBLP position") {
    val ids = PairPositions.map((s, t) =>
      ResearcherPair(
        CloudConfigInputTool.provisionalId(s._1, s._2),
        CloudConfigInputTool.provisionalId(t._1, t._2)
      )
    )
    assertEquals(sparkConfig().sparkAnalytics.paths.benchmarkPairs, ids)
  }

  test(
    "rule cloud-benchmark-pairs/1 reproduces the pairs from the extracts (skipped without the cache)"
  ) {
    val a = root.resolve("datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml")
    val b = root.resolve("datasets/.cache/dblp/extract/dblp-2026-11-01-head-4340672.xml")
    assume(Files.exists(a) && Files.exists(b), "the gitignored DBLP extracts are not present")
    def sha(p: Path) =
      MessageDigest
        .getInstance("SHA-256")
        .digest(Files.readAllBytes(p))
        .map(x => f"${x & 0xff}%02x")
        .mkString
    assertEquals(sha(a), "8fbededa485f1415ea13f98b7130b1c518be993d786b88a3bcb4ab3f15c61280")
    assertEquals(sha(b), "2411bd77c01eb120a914ea2074691b491b095e4e5821e523c7166cee55e660c9")
    val ra = CloudConfigInputTool.records(a.toString)
    val rb = CloudConfigInputTool.records(b.toString)
    assertEquals(ra.map(_.key), rb.take(ra.size).map(_.key))
    val chosen = CloudConfigInputTool.choose(ra, rb)
    assertEquals(
      chosen.map(c => ((c.source.key, c.source.ordinal), (c.target.key, c.target.ordinal))),
      PairPositions
    )
  }

  // ---- the documents drive a run -----------------------------------------------------------------

  private val W2 = TimeWindow(1996, 2009)

  /** The three DBLP records of the benchmark pairs, with the labels of InputFixture (`n:` = no
    * identity link, a person label = LINKED); `guadagno` labels Rosanna E. Guadagno's two
    * positions.
    */
  private def records(guadagno: (String, String)): InputFixture =
    InputFixture()
      .dblpRecord("mullennix", "reference/mediated/MullennixS08", 2008, "n:Mul", "n:Ste")
      .dblpRecord("okdie", "reference/mediated/OkdieG08", 2008, "n:Okd", guadagno._1)
      .dblpRecord("guadagno", "reference/mediated/GuadagnoA08", 2008, guadagno._2, "n:All")

  /** The Spark document with only the (unhashed, scratch) checkpoint directory pointed at a local
    * temporary directory: the cluster's HDFS is not available in a test.
    */
  private def localSparkText: String = {
    val text = read(SparkDoc)
    val line = "checkpointDir = \"hdfs:///user/hadoop/scholarchain/spark-checkpoints\""
    assertEquals(text.sliding(line.length).count(_ == line), 1)
    text.replace(line, s"checkpointDir = \"${tempDir("course-checkpoints")}\"")
  }

  private def statuses(f: InputFixture): Map[(Int, TimeWindow), (PathStatus, Option[Int])] = {
    val c = mainConfig
    val s = sparkConfig(localSparkText).sparkAnalytics
    // as AnalyticsRunner.execute: the identity-policy fallback and the config extras from config-v1
    val (h, r) = f.write(tempDir("course-fixture"))
    val p = Pipeline.run(
      sc,
      h,
      r,
      c.graph,
      s,
      1,
      Some(c.entityResolution.policyVersion),
      AnalyticsRunner.configExtras(c)
    )
    val a = GraphAnalytics.run(sc, p, c.bridge)
    val pairs = s.paths.benchmarkPairs.zipWithIndex
    a.paths.evidence
      .collect()
      .toVector
      .map { e =>
        val i =
          pairs.find(_._1 == ResearcherPair(e.sourceResearcherId, e.targetResearcherId)).get._2
        (i + 1, e.window) -> (e.status, e.distance)
      }
      .toMap
  }

  test(
    "on the three DBLP records left unmerged: (1) distance 1, (2) and (3) NO_PATH, other windows absent"
  ) {
    val f = records(("n:Gua", "n:Gub"))
    // the fixture's singleton IDs are the configured endpoint IDs
    assertEquals(
      f.singleton("mullennix", 0),
      CloudConfigInputTool.provisionalId("reference/mediated/MullennixS08", 0)
    )
    assertEquals(
      f.singleton("guadagno", 1),
      CloudConfigInputTool.provisionalId("reference/mediated/GuadagnoA08", 1)
    )
    val st = statuses(f)
    assertEquals(st.size, 9) // 3 pairs x 3 windows
    assertEquals(st((1, W2)), (PathStatus.FOUND, Some(1)))
    assertEquals(st((2, W2)), (PathStatus.NO_PATH, None))
    assertEquals(st((3, W2)), (PathStatus.NO_PATH, None))
    st.filter(_._1._2 != W2)
      .values
      .foreach(v => assertEquals(v, (PathStatus.ENDPOINT_NOT_IN_GRAPH, None)))
  }

  test("when the resolver merges the two Guadagno positions, pair (2) is found at distance 2") {
    val st = statuses(records(("G", "G")))
    assertEquals(st((1, W2)), (PathStatus.FOUND, Some(1)))
    assertEquals(st((2, W2)), (PathStatus.FOUND, Some(2)))
    assertEquals(st((3, W2)), (PathStatus.NO_PATH, None))
  }

  test("the entry point runs end to end on the rendered course documents and writes _SUCCESS") {
    val dir = tempDir("course-run")
    val (h, r) = records(("n:Gua", "n:Gub")).write(dir.resolve("in"))
    val app = dir.resolve("application.conf")
    val spk = dir.resolve("spark-analytics.conf")
    Files.writeString(app, render(read(AppDoc), outputsFor(DocAccount)), UTF_8)
    Files.writeString(spk, localSparkText, UTF_8)
    val out = AnalyticsRunner
      .execute(
        spark,
        Map(
          "--hadoop-run-dir" -> h.runDir,
          "--hadoop-format" -> "jsonl",
          "--resolution-run-dir" -> r.runDir,
          "--config" -> app.toString,
          "--spark-config" -> spk.toString,
          "--output-root" -> dir.resolve("out").toString
        )
      )
      .fold(why => fail(why), identity)
    assert(Files.exists(Paths.get(out, "_SUCCESS")), out)
    val m = Contracts
      .read[SparkRunManifest](Files.readString(Paths.get(out, RunOutputs.RunManifestName)))
      .fold(vs => fail(vs.toString), identity)
    assertEquals(m.driverRowLimit, 1000L)
    assertEquals(m.invariantFailures, Vector.empty[InvariantFailure])
  }
}
