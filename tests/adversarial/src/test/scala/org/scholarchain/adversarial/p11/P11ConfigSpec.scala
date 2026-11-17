package org.scholarchain.adversarial.p11

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

import org.scholarchain.core.{Violation, ViolationCode}
import org.scholarchain.core.config.*
import org.scholarchain.hadoop.RunConfig
import org.scholarchain.rag.runtime.{RagLimits, RagSettings}
import org.scholarchain.services.{RuntimeInputs, ServiceComposition, Startup}
import org.scholarchain.services.TestKit as Svc
import org.scholarchain.services.app.{LogSink, ServiceSettings}

/** P11-WO-02 (test-engineer), category 21: configuration omissions, empty values and wrong types,
  * from the core loader (`ConfigLoader` -> `ConfigResolver` -> `ConfigValidator`) through every
  * consumer: services `Startup.compose` / `ServiceComposition.build` / `ServiceSettings`, rag
  * `RagSettings.from`, hadoop `RunConfig.fromProperties`, and the Spark analytics document
  * (`ConfigLoader.loadSparkAnalytics`, the path `LocalRun` uses). Each must fail closed with a
  * violation naming the field, and never echo the rejected value.
  *
  * Inputs: the core test fixture `ConfigFixtures.fullSample*` (fictional names), the Spark test
  * resource `/config/local-sample-spark-analytics.conf`, and the services local configuration. The
  * marker values below are synthetic text, not credentials.
  */
class P11ConfigSpec extends munit.FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val Marker = "P11MARKERq7Zx"

  // ---- helpers -----------------------------------------------------------------------------

  private def at(tree: ujson.Value, path: Vector[String]): Option[ujson.Value] =
    path.foldLeft[Option[ujson.Value]](Some(tree)) {
      case (Some(o: ujson.Obj), k) => o.value.get(k)
      case _                       => None
    }

  private def without(tree: ujson.Value, path: Vector[String]): ujson.Value = {
    val copy = ujson.read(ujson.write(tree))
    val parent = path.init.foldLeft(copy)((n, k) => n(k))
    parent.obj.remove(path.last)
    copy
  }

  private def render(kind: FieldKind, v: ujson.Value): String = (kind, v) match {
    case (FieldKind.Windows, ujson.Arr(ws)) =>
      ws.map(w => s"${w("startYear").num.toInt}-${w("endYear").num.toInt}").mkString(",")
    case (FieldKind.ResearcherPairs, ujson.Arr(ps)) =>
      ps.map(p => s"${p("sourceId").str}|${p("targetId").str}").mkString(",")
    case (_, ujson.Str(s)) => s
    case (_, ujson.Num(n)) => if (n.isWhole) n.toLong.toString else n.toString
    case (_, other)        => ujson.write(other)
  }

  /** The complete environment of the full core fixture (every set field as SCHOLARCHAIN_*). */
  private lazy val fullEnv: Map[String, String] =
    ConfigSchema.fields
      .filter(_.envOverridable)
      .flatMap(f =>
        at(ConfigFixtures.fullSampleTree, f.path)
          .filter(_ != ujson.Null)
          .map(v => f.envName -> render(f.kind, v))
      )
      .toMap

  private def loadTree(tree: ujson.Value, env: Map[String, String] = Map.empty) =
    ConfigLoader.load(
      Vector(ConfigDocument("p11.conf", ujson.write(tree))),
      HoconDocumentParser,
      env
    )

  private def paths(vs: Vector[Violation]): Set[String] = vs.map(_.path).toSet

  private def noEcho(vs: Vector[Violation], value: String): Unit =
    vs.foreach(v => assert(!v.toString.contains(value), s"violation echoes the value: $v"))

  // ---- core loader -------------------------------------------------------------------------

  test("P11-21a: controls: the full fixture loads from a document and from the environment alone") {
    assert(
      loadTree(ConfigFixtures.fullSampleTree).isRight,
      loadTree(ConfigFixtures.fullSampleTree).toString
    )
    val env = ConfigLoader.fromEnvironment(fullEnv)
    assert(env.isRight, env.toString)
    assertEquals(env.toOption.get, loadTree(ConfigFixtures.fullSampleTree).toOption.get)
  }

  test("P11-21b: every required field omitted from the document is one MISSING_FIELD at its path") {
    val required = ConfigSchema.fields.filter(_.required)
    assert(required.size >= 30, required.size.toString)
    val bad = required.flatMap { f =>
      loadTree(without(ConfigFixtures.fullSampleTree, f.path)) match {
        case Right(_) => Some(s"${f.dotted}: accepted without the field")
        case Left(vs) =>
          val mine = vs.filter(_.path == f.dotted)
          if (mine.map(_.code) != Vector(ViolationCode.MISSING_FIELD))
            Some(s"${f.dotted}: ${vs.mkString("; ")}")
          else if (f.envOverridable && !mine.head.message.contains(f.envName))
            Some(s"${f.dotted}: the message does not name ${f.envName}")
          else None
      }
    }
    assert(bad.isEmpty, bad.mkString("\n"))
    // a dynamoDb section with one name omitted: exactly that name is missing
    val d = ConfigSchema.fields.filter(_.requiredWithSection.isDefined)
    val dBad = d.flatMap { f =>
      loadTree(without(ConfigFixtures.fullSampleTree, f.path)) match {
        case Right(_) => Some(s"${f.dotted}: accepted")
        case Left(vs) =>
          Option.when(paths(vs) != Set(f.dotted))(s"${f.dotted}: ${vs.mkString("; ")}")
      }
    }
    assert(dBad.isEmpty, dBad.mkString("\n"))
  }

  test("P11-21c: every required variable omitted from an environment-only configuration is named") {
    val bad = ConfigSchema.fields.filter(f => f.required && f.envOverridable).flatMap { f =>
      ConfigLoader.fromEnvironment(fullEnv - f.envName) match {
        case Right(_) => Some(s"${f.envName}: accepted without it")
        case Left(vs) =>
          Option.when(!vs.exists(v => v.path == f.dotted && v.code == ViolationCode.MISSING_FIELD))(
            s"${f.envName}: ${vs.mkString("; ")}"
          )
      }
    }
    assert(bad.isEmpty, bad.mkString("\n"))
    // an empty value counts as unset, never as an empty string that passes
    val empty = ConfigSchema.fields.filter(f => f.required && f.envOverridable).flatMap { f =>
      ConfigLoader.fromEnvironment(fullEnv.updated(f.envName, "")) match {
        case Right(_) => Some(s"${f.envName}='' accepted")
        case Left(vs) =>
          Option.when(!paths(vs).contains(f.dotted))(s"${f.envName}: ${vs.mkString("; ")}")
      }
    }
    assert(empty.isEmpty, empty.mkString("\n"))
  }

  test("P11-21d: whitespace-only values are refused for every field, at its path") {
    val bad = ConfigSchema.fields.filter(_.envOverridable).flatMap { f =>
      ConfigLoader.fromEnvironment(fullEnv.updated(f.envName, "   ")) match {
        case Right(c) => Some(s"${f.envName}='   ' accepted")
        case Left(vs) =>
          Option.when(!paths(vs).exists(p => p == f.dotted || f.dotted.startsWith(p + ".")))(
            s"${f.envName}: ${vs.mkString("; ")}"
          )
      }
    }
    assert(bad.isEmpty, bad.mkString("\n"))
  }

  test("P11-21e: wrong types and out-of-range numbers fail closed and never echo the value") {
    val numeric = ConfigSchema.fields.filter(f =>
      f.envOverridable && Set(FieldKind.Integer, FieldKind.Long, FieldKind.Decimal).contains(f.kind)
    )
    assert(numeric.size >= 15, numeric.map(_.dotted).toString)
    val inputs = Vector(s"12$Marker", s"$Marker", "1.5.2", "0x10", "--1", "1_000")
    val bad = for {
      f <- numeric
      v <- inputs
      out = ConfigLoader.fromEnvironment(fullEnv.updated(f.envName, v))
      problem <- out match {
        case Right(_) => Some(s"${f.envName}='$v' accepted")
        case Left(vs) =>
          if (!paths(vs).contains(f.dotted)) Some(s"${f.envName}='$v': ${vs.mkString("; ")}")
          else if (vs.exists(_.toString.contains(Marker))) Some(s"${f.envName}: echoes $Marker")
          else None
      }
    } yield problem
    assert(bad.isEmpty, bad.mkString("\n"))
    // integers beyond Int and beyond 2^53, and non-finite decimals
    val ints = ConfigSchema.fields.filter(f => f.envOverridable && f.kind == FieldKind.Integer)
    val big = ints.flatMap { f =>
      ConfigLoader.fromEnvironment(fullEnv.updated(f.envName, "2147483648")) match {
        case Right(_) => Some(s"${f.envName}=2^31 accepted")
        case Left(vs) =>
          Option.when(!paths(vs).contains(f.dotted))(s"${f.envName}: ${vs.mkString("; ")}")
      }
    }
    assert(big.isEmpty, big.mkString("\n"))
    val decimals = ConfigSchema.fields.filter(f => f.envOverridable && f.kind == FieldKind.Decimal)
    val nonFinite = for {
      f <- decimals
      v <- Vector("NaN", "Infinity", "-Infinity", "1e400")
      out = ConfigLoader.fromEnvironment(fullEnv.updated(f.envName, v))
      p <- Option.when(out.isRight)(s"${f.envName}=$v accepted")
    } yield p
    assert(nonFinite.isEmpty, nonFinite.mkString("\n"))
    // 2^53 + 2 is beyond the documented bound and survives the double conversion: refused
    val seed = ConfigLoader.fromEnvironment(
      fullEnv.updated("SCHOLARCHAIN_BRIDGE_RANDOM_SEED", "9007199254740994")
    )
    assert(seed.left.exists(vs => paths(vs).contains("bridge.randomSeed")), seed.toString)
  }

  /** The full fixture as a HOCON document whose `bridge.randomSeed` is the raw `token` (written as
    * text, so a number token reaches HoconDocumentParser exactly as written; a `ujson.Num` would
    * already be a rounded double).
    */
  private def seedDocument(token: String): Either[Vector[Violation], ScholarChainConfig] = {
    val t = ujson.read(ujson.write(ConfigFixtures.fullSampleTree))
    t("bridge")("randomSeed") = ujson.Str("__P11_SEED__")
    val text = ujson.write(t).replace("\"__P11_SEED__\"", token)
    assert(text.contains(token), "the raw token was not written")
    ConfigLoader.load(Vector(ConfigDocument("p11-seed.conf", text)), HoconDocumentParser, Map.empty)
  }

  test(
    "P11-21p (domain-engineer P11-REPAIR-04 guard): a Long beyond +/- 2^53 is refused at bridge.randomSeed on the environment, document-string and document-number paths; in-range values are stored exactly"
  ) {
    // Before P11-REPAIR-04, ConfigResolver checked `Math.abs(l.toDouble) <= 2^53` after rounding,
    // so 9007199254740993 (2^53 + 1) passed and was stored as 9007199254740992 from the
    // environment AND from a document string (the P11-WO-02 run printed "the same value as a
    // document string: accepted 9007199254740992"); decimal and exponent number tokens in a
    // document were rounded too. An integer number token was already refused by the parser.
    val outside = Vector("9007199254740993", "-9007199254740993", "9007199254740994")
    val Key = "bridge.randomSeed"
    def refusedAt(
        what: String,
        out: Either[Vector[Violation], ScholarChainConfig],
        raw: String
    ): Option[String] = out match {
      case Right(c) => Some(s"$what '$raw' accepted, stored ${c.bridge.randomSeed}")
      case Left(vs) =>
        if (!vs.exists(v => v.path == Key))
          Some(s"$what '$raw': no violation at $Key: ${vs.mkString("; ")}")
        else if (vs.exists(v => v.path != Key))
          Some(s"$what '$raw': violations at other paths: ${vs.mkString("; ")}")
        else if (vs.exists(_.toString.contains(raw.stripPrefix("-").take(15))))
          Some(s"$what '$raw': the violation echoes the value: ${vs.mkString("; ")}")
        else None
    }
    val env = outside.flatMap(v =>
      refusedAt(
        "environment",
        ConfigLoader.fromEnvironment(fullEnv.updated("SCHOLARCHAIN_BRIDGE_RANDOM_SEED", v)),
        v
      )
    )
    val docString = outside.flatMap { v =>
      val t = ujson.read(ujson.write(ConfigFixtures.fullSampleTree))
      t("bridge")("randomSeed") = ujson.Str(v)
      refusedAt("document string", loadTree(t), v)
    }
    // number tokens: integer, decimal, exponent and an over-precise fraction that rounds to 2^53
    val numberTokens = Vector(
      "9007199254740993",
      "-9007199254740993",
      "9007199254740993.0",
      "9.007199254740993e15",
      "9007199254740992.5",
      "1e20"
    )
    val docNumber = numberTokens.flatMap(v => refusedAt("document number", seedDocument(v), v))
    val bad = env ++ docString ++ docNumber
    assert(bad.isEmpty, bad.mkString("\n"))
    // controls: the bounds and an odd value just inside are stored exactly on every path
    val inside = Vector(9007199254740992L, -9007199254740992L, 9007199254740991L, 42L)
    val wrong = inside.flatMap { n =>
      val e = ConfigLoader
        .fromEnvironment(fullEnv.updated("SCHOLARCHAIN_BRIDGE_RANDOM_SEED", n.toString))
        .map(_.bridge.randomSeed)
      val s = {
        val t = ujson.read(ujson.write(ConfigFixtures.fullSampleTree))
        t("bridge")("randomSeed") = ujson.Str(n.toString)
        loadTree(t).map(_.bridge.randomSeed)
      }
      val d = seedDocument(n.toString).map(_.bridge.randomSeed)
      Vector("environment" -> e, "document string" -> s, "document number" -> d).flatMap((w, o) =>
        Option.when(o != Right(n))(s"$w $n -> $o")
      )
    }
    assert(wrong.isEmpty, wrong.mkString("\n"))
  }

  test(
    "P11-21f: a value of the wrong JSON type in a document is refused at its path, not coerced"
  ) {
    val cases: Vector[(String, ujson.Value)] = Vector(
      ("neptune.port", ujson.Str("8182")),
      ("neptune.queryTimeoutMs", ujson.Bool(true)),
      // (the text form "1996-2009" is documented as accepted in documents too: FieldKind.Windows)
      ("graph.windows", ujson.Str("2009-1996")),
      ("graph.windows", ujson.Str("not-a-window")),
      ("graph.windows", ujson.Arr()),
      ("application.region", ujson.Num(1)),
      ("operations.maxConcurrentLlmCalls", ujson.Arr(ujson.Num(4))),
      ("entityResolution.acceptThreshold", ujson.Obj("v" -> 0.9)),
      ("storage.rawBucket", ujson.Null)
    )
    val bad = cases.flatMap { (p, v) =>
      val path = p.split('.').toVector
      val tree = ujson.read(ujson.write(ConfigFixtures.fullSampleTree))
      path.init.foldLeft(tree)((n, k) => n(k))(path.last) = v
      loadTree(tree) match {
        case Right(c) => Some(s"$p=${ujson.write(v)} accepted")
        case Left(vs) =>
          Option
            .when(!paths(vs).exists(x => x == p || x.startsWith(p)))(s"$p: ${vs.mkString("; ")}")
      }
    }
    // a string where a number belongs is documented as accepted ONLY from the environment
    // (FieldKind: "a numeric string is accepted"); in a document "8182" may be coerced too, so the
    // first case is reported rather than asserted
    val (portCase, rest) = bad.partition(_.startsWith("neptune.port"))
    assert(rest.isEmpty, rest.mkString("\n"))
    if (portCase.nonEmpty) println(s"P11 OBSERVATION config: ${portCase.mkString}")
  }

  // ---- services ----------------------------------------------------------------------------

  private def tokenFile(): java.nio.file.Path = {
    val p = Files.createTempFile("p11-services-token", ".txt")
    Files.write(p, (Svc.AliceToken + "\n").getBytes(UTF_8))
    p
  }

  test(
    "P11-21g: services startup refuses every omission with a fixed reason that echoes no value"
  ) {
    val tf = tokenFile()
    try {
      val local =
        Map("SCHOLARCHAIN_SERVICES_MODE" -> "local", "SCHOLARCHAIN_API_TOKEN_FILE" -> tf.toString)
      val log = new Svc.CapturingLog
      // control: local mode with a token file composes
      val ok = Startup.compose(local + ("SCHOLARCHAIN_SERVICES_PORT" -> "0"), log)
      assert(ok.isRight, ok.left.toOption.toString)
      ok.foreach(_._1.stop())
      val refused: Vector[(String, Map[String, String])] = Vector(
        "deployed mode with no configuration" -> Map.empty,
        "deployed mode, full config, no apiTokenSecretId" -> fullEnv.removed(
          "SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID"
        ),
        "unknown mode" -> Map("SCHOLARCHAIN_SERVICES_MODE" -> s"local$Marker"),
        "mode in another case" -> Map("SCHOLARCHAIN_SERVICES_MODE" -> "LOCAL"),
        "local mode without a token file" -> Map("SCHOLARCHAIN_SERVICES_MODE" -> "local"),
        "local mode, token file that does not exist" -> (local + ("SCHOLARCHAIN_API_TOKEN_FILE" -> s"/nonexistent/$Marker")),
        "port not a number" -> (local + ("SCHOLARCHAIN_SERVICES_PORT" -> s"80$Marker")),
        "port out of range" -> (local + ("SCHOLARCHAIN_SERVICES_PORT" -> "65536")),
        "negative port" -> (local + ("SCHOLARCHAIN_SERVICES_PORT" -> "-1")),
        "probe port equal to the main port" -> (local ++ Map(
          "SCHOLARCHAIN_SERVICES_PORT" -> "18080",
          "SCHOLARCHAIN_SERVICES_PROBE_PORT" -> "18080"
        )),
        "probe port not a number" -> (local + ("SCHOLARCHAIN_SERVICES_PROBE_PORT" -> s"x$Marker")),
        "an override that empties the windows" -> (local + ("SCHOLARCHAIN_GRAPH_WINDOWS" -> s"$Marker")),
        "an invalid table name override" -> (local + ("SCHOLARCHAIN_DYNAMO_DB_QUERY_SESSION" -> s"a b $Marker")),
        "an invalid timeout override" -> (local + ("SCHOLARCHAIN_NEPTUNE_QUERY_TIMEOUT_MS" -> "0"))
      )
      val bad = refused.flatMap { (name, env) =>
        Startup.compose(env, log) match {
          case Right((rt, _, _, _)) =>
            // a token file that does not exist composes (the source is unavailable, not ready);
            // that case must leave the authenticated routes refusing, checked below
            rt.stop();
            Option.when(name != "local mode, token file that does not exist")(s"$name: composed")
          case Left(why) =>
            if (why.contains(Marker)) Some(s"$name: the reason echoes the value: $why")
            else if (why.contains(tf.toString)) Some(s"$name: the reason echoes the token path")
            else None
        }
      }
      assert(bad.isEmpty, bad.mkString("\n"))
      assert(
        log.all.forall(l => !l.contains(Marker) && !l.contains(Svc.AliceToken)),
        log.all.mkString("\n")
      )
    } finally Files.deleteIfExists(tf)
  }

  test(
    "P11-21h: a missing token file composes only as not ready: every /v1 route is 503, never open"
  ) {
    val in = Svc.running(tokenSource =
      new org.scholarchain.services.auth.LocalFileTokenSource(
        java.nio.file.Paths.get("/nonexistent/p11-token-file")
      )
    )
    try {
      val r = in.post("/v1/query", ujson.Obj("question" -> Svc.BryantMetrics))
      Svc.assertErrorShape(r, 503, "AUTH_UNAVAILABLE")
      val nt = in.post("/v1/query", ujson.Obj("question" -> Svc.BryantMetrics), token = None)
      Svc.assertErrorShape(nt, 503, "AUTH_UNAVAILABLE")
      assertEquals(in.get("/readyz", token = None).status, 503)
    } finally in.close()
  }

  test(
    "P11-21i: composition refuses a configuration without dynamoDb and settings outside their bounds"
  ) {
    val c = Svc.config
    val noDynamo = ServiceComposition.build(
      RuntimeInputs(c.copy(dynamoDb = None), Svc.settings, Svc.tokens, log = new Svc.CapturingLog)
    )
    assert(noDynamo.left.exists(_.contains("dynamoDb")), noDynamo.toString)
    val badSettings = Vector[ServiceSettings => ServiceSettings](
      _.copy(workers = 0),
      _.copy(syncDeadlineMs = 0),
      _.copy(asyncDeadlineMs = 10, syncDeadlineMs = 100),
      _.copy(maxSyncWaits = 16, httpThreads = 16),
      _.copy(idempotencyTtlSeconds = 7200, jobTtlSeconds = 3600),
      _.copy(graphTimeoutMs = 5000)
    )
    val bad = badSettings.zipWithIndex.flatMap { (f, i) =>
      ServiceComposition.build(
        RuntimeInputs(c, f(Svc.settings), Svc.tokens, log = new Svc.CapturingLog)
      ) match {
        case Right(rt) => rt.stop(); Some(s"settings case $i composed")
        case Left(_)   => None
      }
    }
    assert(bad.isEmpty, bad.mkString("\n"))
  }

  test(
    "P11-21j (service-engineer P11-REPAIR-03 guard): out-of-range operations values are copied unchanged and refused at startup, naming the key and range, never the value"
  ) {
    // Before P11-REPAIR-03 (P11-R1-10) ServiceSettings.from clamped these to 100 ms, 64 workers
    // and 3 attempts with no violation (the P11-WO-02 observation).
    val c = Svc.config
    def ops(sync: Int, workers: Int, retries: Int) =
      c.copy(operations =
        c.operations.copy(
          synchronousDeadlineMs = sync,
          maxConcurrentLlmCalls = workers,
          maxWorkflowRetries = retries
        )
      )
    val wild = ServiceSettings.from(ops(1, 100000, 1000))
    // core accepts these values (each is >= its minimum); the services copy them unchanged
    assertEquals((wild.syncDeadlineMs, wild.workers, wild.readAttempts), (1L, 100000, 1001))
    val expected = Vector(
      "operations.synchronousDeadlineMs" -> "100..120000",
      "operations.maxConcurrentLlmCalls" -> "1..64",
      "operations.maxWorkflowRetries" -> "0..2"
    )
    expected.foreach { (key, range) =>
      assert(
        wild.problems.exists(p => p.contains(key) && p.contains(range)),
        s"$key $range not named: ${wild.problems}"
      )
    }
    // distinctive values (above each range) are never echoed, by the settings or by startup
    val sync = 987654
    val workers = 77777
    val retries = 31337
    val odd = ops(sync, workers, retries)
    val oddProblems = ServiceSettings.from(odd).problems
    expected.foreach((key, _) => assert(oddProblems.exists(_.contains(key)), oddProblems.toString))
    val values = Vector(sync, workers, retries, retries + 1).map(_.toString)
    assert(
      oddProblems.forall(p => values.forall(v => !p.contains(v))),
      s"a problem echoes a value: $oddProblems"
    )
    // the composition refuses to start with them (Main logs the reason as startup_refused)
    val built =
      ServiceComposition.build(
        RuntimeInputs(odd, ServiceSettings.from(odd), Svc.tokens, log = new Svc.CapturingLog)
      )
    built.foreach(_.stop())
    assert(built.isLeft, "composed with out-of-range operations values")
    val why = built.left.toOption.get
    assert(expected.forall((k, _) => why.contains(k)), why)
    assert(values.forall(v => !why.contains(v)), s"the startup reason echoes a value: $why")
    // the same values from the environment: Startup.compose refuses, the reason names the key
    val tf = tokenFile()
    try {
      val log = new Svc.CapturingLog
      val env = Map(
        "SCHOLARCHAIN_SERVICES_MODE" -> "local",
        "SCHOLARCHAIN_API_TOKEN_FILE" -> tf.toString,
        "SCHOLARCHAIN_OPERATIONS_SYNCHRONOUS_DEADLINE_MS" -> sync.toString
      )
      val composed = Startup.compose(env, log)
      composed.foreach(_._1.stop())
      assert(composed.isLeft, "composed with operations.synchronousDeadlineMs out of range")
      val reason = composed.left.toOption.get
      assert(reason.contains("operations.synchronousDeadlineMs"), reason)
      assert(!reason.contains(sync.toString), s"the startup reason echoes the value: $reason")
      assert(log.all.forall(!_.contains(sync.toString)), log.all.mkString("\n"))
    } finally Files.deleteIfExists(tf)
    // controls: the range bounds are accepted unchanged
    val lo = ServiceSettings.from(ops(100, 1, 0))
    val hi = ServiceSettings.from(ops(120000, 64, 2))
    assertEquals((lo.syncDeadlineMs, lo.workers, lo.readAttempts), (100L, 1, 1))
    assertEquals((hi.syncDeadlineMs, hi.workers, hi.readAttempts), (120000L, 64, 3))
    val opsProblems =
      (lo.problems ++ hi.problems).filter(p => expected.exists(e => p.contains(e._1)))
    assertEquals(opsProblems, Vector.empty[String])
  }

  // ---- rag ---------------------------------------------------------------------------------

  test("P11-21k: RagSettings refuses a configuration that cannot drive the runtime") {
    val c = Svc.config
    val cases = Vector(
      "dynamoDb" -> c.copy(dynamoDb = None),
      "graph.windows" -> c.copy(graph = c.graph.copy(windows = Vector.empty)),
      "contextTokenBudget" -> c.copy(retrieval = c.retrieval.copy(contextTokenBudget = 999)),
      "queryTimeoutMs" -> c.copy(neptune = c.neptune.copy(queryTimeoutMs = 0)),
      "fusionPolicyVersion" -> c.copy(retrieval =
        c.retrieval.copy(fusionPolicyVersion = "fusion-v2")
      )
    )
    val bad =
      cases.flatMap((what, cfg) => Option.when(RagSettings.from(cfg).isRight)(s"$what accepted"))
    assert(bad.isEmpty, bad.mkString("\n"))
    assert(RagSettings.from(null).isLeft)
    assert(RagSettings.from(c, RagLimits(maxModelAttempts = 0)).isLeft)
    assert(RagSettings.from(c, RagLimits(maxPathDepth = 7)).isLeft)
  }

  test(
    "P11-21l (rag-engineer P11-REPAIR-01 guard; was DEFECT P11-R1-03): a rejected retrieval.fusionPolicyVersion is never echoed in the RagSettings refusal or the services startup_refused reason"
  ) {
    // core accepts any non-blank text for this field, so a value put in the wrong field reaches
    // RagSettings; ConfigValidator's own rule is "never echo the rejected value: a value put in the
    // wrong field could be a secret"
    val c = Svc.config
    val wrongField = s"$Marker-value-put-in-the-wrong-field"
    val out =
      RagSettings.from(c.copy(retrieval = c.retrieval.copy(fusionPolicyVersion = wrongField)))
    assert(out.isLeft)
    val tf = tokenFile()
    try {
      val log = new Svc.CapturingLog
      val env = Map(
        "SCHOLARCHAIN_SERVICES_MODE" -> "local",
        "SCHOLARCHAIN_API_TOKEN_FILE" -> tf.toString,
        "SCHOLARCHAIN_RETRIEVAL_FUSION_POLICY_VERSION" -> wrongField
      )
      val composed = Startup.compose(env, log)
      assert(composed.isLeft, "composed with an unknown fusion policy")
      assert(
        !out.left.toOption.get.contains(Marker) && !composed.left.toOption.get.contains(Marker),
        s"refusal echoes the configured value: rag='${out.left.toOption.get}' services='${composed.left.toOption.get}'"
      )
    } finally Files.deleteIfExists(tf)
  }

  // ---- hadoop ------------------------------------------------------------------------------

  private val runConfig: RunConfig = RunConfig(
    runId = RunConfig.makeRunId("pipeline", "p11", "x", "y", 1).toOption.get,
    datasetSnapshot = "snapshot-p11",
    codeVersion = "p11",
    sourceVersions = Map("dblp" -> "2026-11-01"),
    inputPaths = Map("dblp" -> "/tmp/in.xml"),
    outputRoot = "/tmp/out",
    reducers = Map("dblp-extract" -> 3)
  )

  test(
    "P11-21m: hadoop RunConfig: each omitted required property and each mistyped number is refused"
  ) {
    val props = runConfig.toProperties
    assertEquals(RunConfig.fromProperties(props), Right(runConfig))
    val required = Vector("runId", "datasetSnapshot", "codeVersion", "outputRoot")
    val missing = required.flatMap(k =>
      Option.when(RunConfig.fromProperties(props - k).isRight)(s"$k omitted: accepted")
    )
    assert(missing.isEmpty, missing.mkString("\n"))
    val ints =
      Vector("defaultReducers", "maxTeamSize", "maxBlockSize", "maxRecordBytes", "maxLinkMembers")
    val typed = for {
      k <- ints
      v <- Vector("", " ", "abc", "1.5", "2147483648", "0", "-3")
      p <- Option.when(RunConfig.fromProperties(props.updated(k, v)).isRight)(s"$k='$v' accepted")
    } yield p
    assert(typed.isEmpty, typed.mkString("\n"))
    val blank = Vector("runId", "datasetSnapshot", "codeVersion", "outputRoot").flatMap(k =>
      Option.when(RunConfig.fromProperties(props.updated(k, "  ")).isRight)(s"$k blank accepted")
    )
    assert(blank.isEmpty, blank.mkString("\n"))
  }

  test(
    "P11-21n (hadoop-engineer P11-REPAIR-05 guard; was DEFECT P11-R1-06): a non-integer per-job reducer count is refused, never dropped silently"
  ) {
    val props = runConfig.toProperties.updated("reducers.dblp-extract", "four")
    val out = RunConfig.fromProperties(props)
    assert(
      out.isLeft,
      s"accepted: reducers=${out.toOption.map(_.reducers)}; dblp-extract would run with " +
        s"${out.toOption.map(_.reducersFor("dblp-extract"))} reducers instead of failing closed"
    )
  }

  // ---- spark -------------------------------------------------------------------------------

  private lazy val sparkTree: ujson.Value = {
    val in = getClass.getResourceAsStream("/config/local-sample-spark-analytics.conf")
    val text =
      try new String(in.readAllBytes(), UTF_8)
      finally in.close()
    HoconDocumentParser.parse("spark.conf", text).fold(vs => sys.error(vs.toString), identity)
  }

  private def loadSpark(tree: ujson.Value, env: Map[String, String] = Map.empty) =
    ConfigLoader.loadSparkAnalytics(
      Vector(ConfigDocument("p11-spark.conf", ujson.write(tree))),
      HoconDocumentParser,
      env
    )

  test(
    "P11-21o: Spark analytics config: each omitted field is MISSING_FIELD; wrong types fail closed"
  ) {
    assert(loadSpark(sparkTree).isRight, loadSpark(sparkTree).toString)
    val fields = SparkAnalyticsConfigSchema.fields
    val omitted = fields.flatMap { f =>
      loadSpark(without(sparkTree, f.path)) match {
        case Right(_) => Some(s"${f.dotted}: accepted")
        case Left(vs) =>
          Option.when(!vs.exists(v => v.path == f.dotted && v.code == ViolationCode.MISSING_FIELD))(
            s"${f.dotted}: ${vs.mkString("; ")}"
          )
      }
    }
    assert(omitted.isEmpty, omitted.mkString("\n"))
    val numeric = fields.filter(f =>
      f.envOverridable && Set(FieldKind.Integer, FieldKind.Long).contains(f.kind)
    )
    val typed = for {
      f <- numeric
      v <- Vector(s"$Marker", "0", "-1", "1.5")
      p <- loadSpark(sparkTree, Map(f.envName -> v)) match {
        case Right(_) if v == "0" && f.dotted.endsWith("distanceSeed")  => None // a seed may be 0
        case Right(_) if v == "-1" && f.dotted.endsWith("distanceSeed") => None
        case Right(_) => Some(s"${f.envName}='$v' accepted")
        case Left(vs) =>
          Option.when(vs.exists(_.toString.contains(Marker)))(s"${f.envName}: echoes")
      }
    } yield p
    assert(typed.isEmpty, typed.mkString("\n"))
    val pairs =
      loadSpark(sparkTree, Map("SCHOLARCHAIN_SPARK_ANALYTICS_PATHS_BENCHMARK_PAIRS" -> s"$Marker"))
    assert(
      pairs.isLeft && pairs.left.toOption.get.forall(!_.toString.contains(Marker)),
      pairs.toString
    )
    val blankDir = loadSpark(sparkTree, Map("SCHOLARCHAIN_SPARK_ANALYTICS_CHECKPOINT_DIR" -> " "))
    assert(blankDir.isLeft, blankDir.toString)
  }
}
