package org.scholarchain.core.config

import munit.FunSuite
import org.scholarchain.core.{ScholarPickler, TestSupport, Violation, ViolationCode}

import ViolationCode.*

/** The Spark analytics configuration document (`spark-analytics-config-v1`): resolved by the same
  * resolver as `config-v1` (precedence, overlay, placeholders, unknown keys), with its own fields
  * and value rules. `config-v1` is unchanged.
  */
class SparkAnalyticsConfigSpec extends FunSuite with TestSupport {

  private val A = "openalex:A123"
  private val B = "orcid:0000-0002-1825-0097"
  private val C = "s2author:1741101"

  private val sampleJson: String =
    s"""{
      |  "schemaVersion": "spark-analytics-config-v1",
      |  "sparkAnalytics": {
      |    "iterations": {"components": 30, "labelPropagation": 20, "kCore": 50, "bfs": 8},
      |    "sampling": {"distanceSampleSize": 32, "distanceSeed": 7},
      |    "paths": {
      |      "depthBound": 6,
      |      "benchmarkPairs": [{"sourceId": "$A", "targetId": "$C"}, {"sourceId": "$B", "targetId": "$C"}]
      |    },
      |    "partitions": {"graph": 8, "output": 2, "shuffle": 8},
      |    "checkpointDir": "target/spark-checkpoints",
      |    "maxRepresentativeWorkIds": 20,
      |    "maxTeamSize": 100,
      |    "driverRowLimit": 1000
      |  }
      |}""".stripMargin

  private val sample: SparkAnalyticsConfig = SparkAnalyticsConfig(
    "spark-analytics-config-v1",
    SparkAnalyticsSettings(
      iterations = SparkIterationLimits(30, 20, 50, 8),
      sampling = SparkSampling(32, 7L),
      paths = SparkPathConfig(6, Vector(ResearcherPair(A, C), ResearcherPair(B, C))),
      partitions = SparkPartitionConfig(8, 2, 8),
      checkpointDir = "target/spark-checkpoints",
      maxRepresentativeWorkIds = 20,
      maxTeamSize = 100,
      driverRowLimit = 1000
    )
  )

  private def tree: ujson.Value = ujson.read(sampleJson)

  private def withValue(path: String, value: Option[ujson.Value]): ujson.Value = {
    val t = tree
    val parts = path.split('.').toVector
    val parent = parts.init.foldLeft[ujson.Value](t)((node, key) => node(key))
    value match {
      case Some(v) => parent(parts.last) = v
      case None    => parent.obj.remove(parts.last)
    }
    t
  }

  private def resolve(
      t: ujson.Value,
      env: Map[String, String] = Map.empty
  ): Either[Vector[Violation], SparkAnalyticsConfig] =
    ConfigResolver.resolveSparkAnalytics(Vector(ConfigLayer("spark.conf", t)), env)

  private def rejects(
      result: Either[Vector[Violation], ?],
      code: ViolationCode,
      path: String
  ): Unit = result match {
    case Right(c) => fail(s"expected $code at $path, got a configuration: $c")
    case Left(vs) =>
      assert(
        vs.exists(v => v.code == code && v.path.contains(path)),
        s"expected $code at '$path', got: ${vs.mkString("; ")}"
      )
  }

  private def bad(path: String, value: ujson.Value, code: ViolationCode): Unit =
    rejects(resolve(withValue(path, Some(value))), code, path)

  // ---- shape --------------------------------------------------------------------------------------

  test("a complete document resolves to the typed Spark analytics configuration") {
    assertEquals(resolve(tree), Right(sample))
  }

  test("the typed configuration encodes back to the same tree (frozen wire example)") {
    assertEquals(ujson.read(ScholarPickler.write(sample)), tree)
  }

  test("every schema field exists in the typed configuration and the reverse") {
    def leaves(v: ujson.Value, prefix: Vector[String]): Vector[Vector[String]] = v match {
      case o: ujson.Obj => o.obj.toVector.flatMap((k, c) => leaves(c, prefix :+ k))
      case _            => Vector(prefix)
    }
    val encoded = ujson.read(ScholarPickler.write(sample))
    assertEquals(
      leaves(encoded, Vector.empty).toSet,
      SparkAnalyticsConfigSchema.fields.map(_.path).toSet
    )
  }

  test("every field is required: with nothing set every field is MISSING_FIELD") {
    val vs = ConfigResolver.resolveSparkAnalytics(Vector.empty, Map.empty).left.getOrElse(fail("x"))
    assertEquals(
      vs.filter(_.code == MISSING_FIELD).map(_.path).toSet,
      SparkAnalyticsConfigSchema.fields.map(_.dotted).toSet
    )
    assert(SparkAnalyticsConfigSchema.fields.forall(_.required))
  }

  test("environment names are SCHOLARCHAIN_SPARK_ANALYTICS_* and never collide with config-v1") {
    val names = SparkAnalyticsConfigSchema.fields.filter(_.envOverridable).map(_.envName)
    assertEquals(names.distinct.size, names.size)
    names.foreach(n => assert(n.startsWith("SCHOLARCHAIN_SPARK_ANALYTICS_"), n))
    val main = ConfigSchema.fields.map(_.envName).toSet
    assert(names.forall(n => !main.contains(n)))
    assert(names.contains("SCHOLARCHAIN_SPARK_ANALYTICS_ITERATIONS_K_CORE"))
    assert(names.contains("SCHOLARCHAIN_SPARK_ANALYTICS_PATHS_BENCHMARK_PAIRS"))
    assert(!SparkAnalyticsConfigSchema.fields.find(_.dotted == "schemaVersion").get.envOverridable)
  }

  test("config-v1 is unchanged: its contract is the existing schema and rejects the new section") {
    assertEquals(ConfigContract.Main.fields, ConfigSchema.fields)
    assertEquals(ConfigContract.Main.version.current, "config-v1")
    val main = ConfigFixtures.sampleTree
    main("sparkAnalytics") = ujson.Obj("maxTeamSize" -> ujson.Num(10))
    rejects(
      ConfigResolver.resolve(Vector(ConfigLayer("application.conf", main)), Map.empty),
      UNKNOWN_CONFIG_KEY,
      "sparkAnalytics"
    )
    assertEquals(
      ConfigResolver.resolve(Vector(ConfigLayer("a", ConfigFixtures.sampleTree)), Map.empty),
      Right(ConfigFixtures.sample)
    )
  }

  test("windows and betweenness sampling are not duplicated here (they stay in config-v1)") {
    val paths = SparkAnalyticsConfigSchema.fields.map(_.dotted)
    assert(!paths.exists(_.toLowerCase.contains("window")), paths)
    assert(!paths.exists(_.toLowerCase.contains("betweenness")), paths)
    assert(!paths.exists(_.toLowerCase.contains("policyversion")), paths)
  }

  test("a document of the main kind or an unknown key is rejected") {
    rejects(
      resolve(withValue("schemaVersion", Some(ujson.Str("config-v1")))),
      UNSUPPORTED_SCHEMA_VERSION,
      "schemaVersion"
    )
    rejects(
      resolve(withValue("sparkAnalytics.windows", Some(ujson.Arr()))),
      UNKNOWN_CONFIG_KEY,
      "sparkAnalytics.windows"
    )
    rejects(resolve(withValue("graph", Some(ujson.Obj()))), UNKNOWN_CONFIG_KEY, "graph")
    rejects(
      resolve(withValue("sparkAnalytics.iterations", Some(ujson.Num(3)))),
      INVALID_VALUE,
      "sparkAnalytics.iterations"
    )
  }

  // ---- overlay ------------------------------------------------------------------------------------

  test("environment variables override document values, including the pair list in text form") {
    val env = Map(
      "SCHOLARCHAIN_SPARK_ANALYTICS_ITERATIONS_BFS" -> "12",
      "SCHOLARCHAIN_SPARK_ANALYTICS_SAMPLING_DISTANCE_SEED" -> "-5",
      "SCHOLARCHAIN_SPARK_ANALYTICS_PATHS_BENCHMARK_PAIRS" -> s" $A | $B ,$C|$A",
      "SCHOLARCHAIN_SPARK_ANALYTICS_CHECKPOINT_DIR" -> "s3://example-graph/checkpoints/"
    )
    val c = okAll(resolve(tree, env))
    assertEquals(c.sparkAnalytics.iterations.bfs, 12)
    assertEquals(c.sparkAnalytics.sampling.distanceSeed, -5L)
    assertEquals(
      c.sparkAnalytics.paths.benchmarkPairs,
      Vector(ResearcherPair(A, B), ResearcherPair(C, A))
    )
    assertEquals(c.sparkAnalytics.checkpointDir, "s3://example-graph/checkpoints/")
  }

  test("an environment value of the wrong shape is rejected without echoing it") {
    val secretish = "not-a-pair-list-value"
    val r = resolve(tree, Map("SCHOLARCHAIN_SPARK_ANALYTICS_PATHS_BENCHMARK_PAIRS" -> secretish))
    rejects(r, INVALID_VALUE, "sparkAnalytics.paths.benchmarkPairs")
    r.left.getOrElse(Vector.empty).foreach(v => assert(!v.message.contains(secretish), v.message))
    rejects(
      resolve(tree, Map("SCHOLARCHAIN_SPARK_ANALYTICS_PARTITIONS_SHUFFLE" -> "many")),
      INVALID_VALUE,
      "sparkAnalytics.partitions.shuffle"
    )
  }

  test("the whole document can come from the environment alone") {
    val env = Map(
      "SCHOLARCHAIN_SPARK_ANALYTICS_ITERATIONS_COMPONENTS" -> "30",
      "SCHOLARCHAIN_SPARK_ANALYTICS_ITERATIONS_LABEL_PROPAGATION" -> "20",
      "SCHOLARCHAIN_SPARK_ANALYTICS_ITERATIONS_K_CORE" -> "50",
      "SCHOLARCHAIN_SPARK_ANALYTICS_ITERATIONS_BFS" -> "8",
      "SCHOLARCHAIN_SPARK_ANALYTICS_SAMPLING_DISTANCE_SAMPLE_SIZE" -> "32",
      "SCHOLARCHAIN_SPARK_ANALYTICS_SAMPLING_DISTANCE_SEED" -> "7",
      "SCHOLARCHAIN_SPARK_ANALYTICS_PATHS_DEPTH_BOUND" -> "6",
      "SCHOLARCHAIN_SPARK_ANALYTICS_PATHS_BENCHMARK_PAIRS" -> s"$A|$C,$B|$C",
      "SCHOLARCHAIN_SPARK_ANALYTICS_PARTITIONS_GRAPH" -> "8",
      "SCHOLARCHAIN_SPARK_ANALYTICS_PARTITIONS_OUTPUT" -> "2",
      "SCHOLARCHAIN_SPARK_ANALYTICS_PARTITIONS_SHUFFLE" -> "8",
      "SCHOLARCHAIN_SPARK_ANALYTICS_CHECKPOINT_DIR" -> "target/spark-checkpoints",
      "SCHOLARCHAIN_SPARK_ANALYTICS_MAX_REPRESENTATIVE_WORK_IDS" -> "20",
      "SCHOLARCHAIN_SPARK_ANALYTICS_MAX_TEAM_SIZE" -> "100",
      "SCHOLARCHAIN_SPARK_ANALYTICS_DRIVER_ROW_LIMIT" -> "1000"
    )
    assertEquals(ConfigLoader.sparkAnalyticsFromEnvironment(env), Right(sample))
    rejects(
      ConfigLoader.sparkAnalyticsFromEnvironment(
        env - "SCHOLARCHAIN_SPARK_ANALYTICS_MAX_TEAM_SIZE"
      ),
      MISSING_FIELD,
      "sparkAnalytics.maxTeamSize"
    )
  }

  test("a HOCON document loads through the same parser seam") {
    val hocon =
      s"""schemaVersion = spark-analytics-config-v1
        |sparkAnalytics {
        |  iterations { components = 30, labelPropagation = 20, kCore = 50, bfs = 8 }
        |  sampling { distanceSampleSize = 32, distanceSeed = 7 }
        |  paths {
        |    depthBound = 6
        |    benchmarkPairs = [ { sourceId = "$A", targetId = "$C" }, { sourceId = "$B", targetId = "$C" } ]
        |  }
        |  partitions { graph = 8, output = 2, shuffle = 8 }
        |  checkpointDir = "target/spark-checkpoints"
        |  maxRepresentativeWorkIds = 20
        |  maxTeamSize = 100
        |  driverRowLimit = 1000
        |}
        |""".stripMargin
    assertEquals(
      ConfigLoader.loadSparkAnalytics(
        Vector(ConfigDocument("spark-analytics.conf", hocon)),
        HoconDocumentParser,
        Map.empty
      ),
      Right(sample)
    )
  }

  // ---- value rules --------------------------------------------------------------------------------

  test("iteration caps, sample size, partitions and bounds must be positive") {
    Seq(
      "sparkAnalytics.iterations.components",
      "sparkAnalytics.iterations.labelPropagation",
      "sparkAnalytics.iterations.kCore",
      "sparkAnalytics.iterations.bfs",
      "sparkAnalytics.sampling.distanceSampleSize",
      "sparkAnalytics.paths.depthBound",
      "sparkAnalytics.partitions.graph",
      "sparkAnalytics.partitions.output",
      "sparkAnalytics.partitions.shuffle",
      "sparkAnalytics.maxRepresentativeWorkIds",
      "sparkAnalytics.driverRowLimit"
    ).foreach { p =>
      bad(p, ujson.Num(0), INVALID_VALUE)
      bad(p, ujson.Num(-3), INVALID_VALUE)
    }
    bad("sparkAnalytics.maxTeamSize", ujson.Num(1), INVALID_VALUE)
    bad("sparkAnalytics.iterations.bfs", ujson.Num(1.5), INVALID_VALUE)
  }

  test("the path depth bound may not exceed the BFS iteration cap") {
    bad("sparkAnalytics.paths.depthBound", ujson.Num(9), INCONSISTENT_RECORD)
    assertEquals(
      resolve(withValue("sparkAnalytics.paths.depthBound", Some(ujson.Num(8)))).map(
        _.sparkAnalytics.paths.depthBound
      ),
      Right(8)
    )
  }

  test("the distance seed stays within +/- 2^53") {
    bad("sparkAnalytics.sampling.distanceSeed", ujson.Num(1e20), INVALID_VALUE)
  }

  test(
    "benchmark pairs: at least one, valid researcher IDs, no self pair, no repeat in either order"
  ) {
    val p = "sparkAnalytics.paths.benchmarkPairs"
    def pairs(xs: (String, String)*): ujson.Value =
      ujson.Arr.from(xs.map((s, t) => ujson.Obj("sourceId" -> s, "targetId" -> t)))
    bad(p, ujson.Arr(), INVALID_VALUE)
    bad(p, pairs(A -> A), INVALID_VALUE)
    bad(p, pairs(A -> C, C -> A), INVALID_VALUE)
    bad(p, pairs(A -> C, A -> C), INVALID_VALUE)
    bad(p, pairs("am-v1:e3907d1510507de34b4425081a97c17c" -> C), INVALID_VALUE)
    bad(p, ujson.read("""[{"sourceId": "openalex:A1"}]"""), INVALID_VALUE)
    bad(p, ujson.read("""[{"sourceId": 1, "targetId": 2}]"""), INVALID_VALUE)
    bad(p, ujson.Str("openalex:A1"), INVALID_VALUE)
    bad(p, ujson.Num(1), INVALID_VALUE)
  }

  test("the checkpoint directory is a non-blank path without whitespace") {
    bad("sparkAnalytics.checkpointDir", ujson.Str(""), INVALID_VALUE)
    bad("sparkAnalytics.checkpointDir", ujson.Str("target/check points"), INVALID_VALUE)
    bad("sparkAnalytics.checkpointDir", ujson.Num(3), INVALID_VALUE)
  }
}
