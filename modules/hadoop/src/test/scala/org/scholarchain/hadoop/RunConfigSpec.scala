package org.scholarchain.hadoop

import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.IdFormat

class RunConfigSpec extends munit.FunSuite {

  private val rc = RunConfig(
    runId = TestSupport.TestRunId,
    datasetSnapshot = "snap-2026-11-01",
    codeVersion = "hadoop-stage-a/1",
    sourceVersions = Map("dblp" -> "2026-11-01", "openalex" -> "2026-11-04"),
    inputPaths = Map("dblp" -> "/data/dblp.xml", "openalex-works" -> "/data/oa.jsonl"),
    outputRoot = "/out",
    defaultReducers = 3,
    reducers = Map("dblp-extract" -> 5)
  )

  test("defaults: documented team bound, reducers per job, layout") {
    assertEquals(RunConfig.DefaultMaxTeamSize, 100)
    assertEquals(rc.maxTeamSize, 100)
    assertEquals(rc.reducersFor("dblp-extract"), 5)
    assertEquals(rc.reducersFor("other"), 3)
    assertEquals(rc.jobDir("dblp-extract"), s"/out/snap-2026-11-01/${rc.runId}/dblp-extract")
    assertEquals(
      rc.streamDir("dblp-extract", "works"),
      s"/out/snap-2026-11-01/${rc.runId}/dblp-extract/works"
    )
    assertEquals(rc.sourceVersion("dblp"), "2026-11-01")
    assertEquals(rc.sourceVersion("crossref"), "snap-2026-11-01")
    assertEquals(rc.problems, Vector.empty)
  }

  test("properties round trip, also through a Hadoop Configuration") {
    assertEquals(RunConfig.fromProperties(rc.toProperties), Right(rc))
    val conf = new Configuration(false)
    JobSupport.putRunConfig(conf, rc)
    assertEquals(JobSupport.readRunConfig(conf), rc)
  }

  test("run id comes from the one core formula and is deterministic") {
    val a = RunConfig.makeRunId("j", "c", "i", "g", 1)
    assertEquals(a, RunConfig.makeRunId("j", "c", "i", "g", 1))
    assert(a.exists(IdFormat.isRunId))
    assertNotEquals(a, RunConfig.makeRunId("j", "c", "i", "g", 2)) // new attempt = new run id
  }

  test("F7: maxTeamSize and maxBlockSize above the hard ceilings are refused") {
    assertEquals(RunConfig.MaxTeamSizeCeiling, 1000)
    assertEquals(RunConfig.MaxBlockSizeCeiling, 20000)
    assertEquals(rc.copy(maxTeamSize = 1000, maxBlockSize = 20000).problems, Vector.empty)
    val t = rc.copy(maxTeamSize = 1001).problems
    assert(t.exists(_.contains("maxTeamSize")), t.toString)
    val b = rc.copy(maxBlockSize = 20001).problems
    assert(b.exists(_.contains("maxBlockSize")), b.toString)
    assert(RunConfig.fromProperties(rc.copy(maxTeamSize = 5000).toProperties).isLeft)
    assert(
      PipelineDriver.run(new Configuration(), rc.copy(maxBlockSize = 99999), HadoopExecutor).isLeft
    )
  }

  test("invalid configurations are reported, not used") {
    assert(rc.copy(runId = "run-x").problems.nonEmpty)
    assert(rc.copy(datasetSnapshot = "a/b").problems.nonEmpty)
    assert(rc.copy(defaultReducers = 0).problems.nonEmpty)
    assert(rc.copy(maxTeamSize = 1).problems.nonEmpty)
    assert(RunConfig.fromProperties(rc.toProperties - "runId").isLeft)
    assert(RunConfig.fromProperties(rc.toProperties.updated("maxTeamSize", "x")).isLeft)
  }

  // P11-R1-06: per-job reducer counts fail closed like every other numeric run property.
  private val reducerKey = "reducers.dblp-extract"

  private def refusal(props: Map[String, String]): String =
    RunConfig.fromProperties(props).fold(identity, cfg => fail(s"accepted: ${cfg.reducers}"))

  test("P11-R1-06: a per-job reducer count that is not an integer in range is refused") {
    val bad =
      Vector("four", "", " ", " 4", "1.5", "0x4", "2147483648", "-2147483649", "0", "-3", "10001")
    bad.foreach { v =>
      val why = refusal(rc.toProperties.updated(reducerKey, v))
      assert(why.contains(s"'$reducerKey'"), s"value '$v': key not named in: $why")
      assert(why.contains("1 to 10000"), s"value '$v': allowed range not named in: $why")
    }
  }

  test("P11-R1-06: a refused per-job reducer value is never echoed") {
    Vector("four", "x9q-not-a-number", "1.5", "2147483648", "10001", "-3").foreach { v =>
      val why = refusal(rc.toProperties.updated(reducerKey, v))
      assert(!why.contains(v), s"value '$v' echoed in: $why")
    }
  }

  test("P11-R1-06: other numeric run properties are refused without echoing the value") {
    Vector("defaultReducers", "maxTeamSize", "maxBlockSize", "maxRecordBytes", "maxLinkMembers")
      .foreach { k =>
        val why = refusal(rc.toProperties.updated(k, "x9q-not-a-number"))
        assert(why.contains(s"'$k'"), s"$k: key not named in: $why")
        assert(!why.contains("x9q-not-a-number"), s"$k: value echoed in: $why")
      }
  }

  test("P11-R1-06: the reducer bounds 1 and 10000 are accepted and round trip") {
    Vector(1, 10000).foreach { n =>
      val cfg = rc.copy(defaultReducers = n, reducers = Map("dblp-extract" -> n, "blocking" -> n))
      assertEquals(cfg.problems, Vector.empty)
      assertEquals(RunConfig.fromProperties(cfg.toProperties), Right(cfg))
      assertEquals(cfg.reducersFor("blocking"), n)
    }
    assert(rc.copy(defaultReducers = 10001).problems.exists(_.contains("1 to 10000")))
  }

  test("P11-R1-06: a reducer count for an unknown job is refused, not ignored") {
    val why = refusal(rc.toProperties.updated("reducers.dblp-extrct", "4"))
    assert(why.contains("'reducers.dblp-extrct'"), why)
    assert(why.contains("dblp-extract"), s"known jobs not listed in: $why")
    assert(rc.copy(reducers = Map("dblp-extrct" -> 4)).problems.nonEmpty)
    val known =
      Vector("dblp-extract", "source-normalize", "identifier-join", "blocking", "team-pair")
    val all = rc.copy(reducers = known.map(_ -> 4).toMap)
    assertEquals(all.problems, Vector.empty)
    assertEquals(RunConfig.fromProperties(all.toProperties), Right(all))
  }

  test("P11-R1-06: several bad reducer keys are all named, in a stable order") {
    val props =
      rc.toProperties.updated("reducers.team-pair", "x").updated("reducers.blocking", "0")
    val why = refusal(props)
    val (b, t) = (why.indexOf("'reducers.blocking'"), why.indexOf("'reducers.team-pair'"))
    assert(b >= 0 && t > b, why)
    assertEquals(refusal(props), why)
  }

  test("P11-R1-06: the known reducer job names are exactly the pipeline's jobs") {
    assertEquals(RunConfig.JobNames.toSet, PipelineDriver.RuleVersions.keySet)
    assertEquals(RunConfig.JobNames, RunConfig.JobNames.sorted)
    assertEquals(RunConfig.MaxReducers, 10000)
    val bad = rc.copy(reducers = Map("dblp-extract" -> 0))
    assert(PipelineDriver.run(new Configuration(), bad, HadoopExecutor).isLeft)
  }

  test("an existing output directory is refused, not overwritten") {
    val dir = TestSupport.tempDir("fresh")
    val conf = new Configuration(false)
    assert(JobSupport.requireFresh(conf, dir.resolve("new").toString).isRight)
    assert(JobSupport.requireFresh(conf, dir.toString).isLeft)
  }

  test("reject lines are versioned JSON with every contract field and a bounded detail") {
    val r = RejectRecord(
      "dblp-extract",
      "dblp",
      "k/k/k",
      "/in/a.xml",
      42L,
      ReasonCode.MissingTitle,
      "x" * 1000,
      TestSupport.TestRunId
    )
    val j = ujson.read(r.toJson)
    assertEquals(
      j.obj.keys.toSeq,
      Seq(
        "rejectSchemaVersion",
        "stage",
        "source",
        "recordKey",
        "inputPath",
        "offset",
        "reasonCode",
        "detail",
        "runId"
      )
    )
    assertEquals(j("rejectSchemaVersion").str, "reject-v1")
    assertEquals(j("offset").num, 42.0)
    assert(j("detail").str.length <= RejectRecord.MaxDetail + 3)
  }

  test("counters live in one enum group and render in a stable order") {
    val required = Seq(
      "INPUT_RECORDS",
      "ACCEPTED",
      "REJECTED",
      "DUPLICATE",
      "CONFLICT",
      "OVERSIZED_BLOCK",
      "OVERSIZED_TEAM",
      "EMITTED_PAIRS",
      "MISSING_KEY",
      "SCHEMA_FAILURE"
    )
    required.foreach(n => assert(ScholarChainCounters.values.exists(_.toString == n), n))
    assertEquals(
      classOf[ScholarChainCounters].getName,
      "org.scholarchain.hadoop.ScholarChainCounters"
    )
    val c = Counts.empty + ScholarChainCounters.REJECTED + ScholarChainCounters.ACCEPTED
    assertEquals(c.render, "ACCEPTED=1,REJECTED=1")
  }
}
