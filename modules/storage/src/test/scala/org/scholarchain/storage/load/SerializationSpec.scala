package org.scholarchain.storage.load

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

import TestKit.*

/** Serialization and deserialization of everything storage writes. */
class SerializationSpec extends FunSuite {

  test(
    "a loader item stores the exact core JSON line; reading it back gives the same record and bytes"
  ) {
    val f = fakes()
    seed(f)
    loader(f).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    Vector("researcher-metrics", "edge-support", "work-topic-links", "path-evidence").foreach { n =>
      val original = jsonl(n).split("\n").toVector
      val stored =
        f.tables.items(physical(Tables.loaderTable(n).get)).flatMap(_.string(Tables.Record))
      assertEquals(stored.toSet, original.toSet, n)
    }
    val stored = f.tables.items(physical(Tables.loaderTable("researcher-metrics").get)).head
    val line = stored.string(Tables.Record).get
    val record = Contracts.read[ResearcherMetrics](line).fold(vs => fail(vs.mkString), identity)
    assertEquals(Contracts.write(record), Right(line))
    assertEquals(stored.string(Tables.ContentHash), Some(Hashing.textHash(line)))
    assertEquals(stored.string(Tables.SchemaVersionAttr), Some("researcher-metrics-v1"))
  }

  test("a Neptune load request renders the API body and reads back unchanged") {
    val folder =
      ObjectKey
        .of("test-graph", s"graph/neptune-load/$RunId/relationships/0123456789abcdef/")
        .toOption
        .get
    val r = NeptuneLoad.request(settings(), folder, LoadMode.NEW, Vector("load-0001"))
    val json = NeptuneLoad.requestJson(r)
    assertEquals(
      json,
      "{\"source\":\"s3://test-graph/graph/neptune-load/" + RunId + "/relationships/0123456789abcdef/\",\"format\":\"opencypher\"," +
        "\"iamRoleArn\":\"" + RoleArn + "\",\"region\":\"us-east-1\",\"mode\":\"NEW\",\"failOnError\":\"TRUE\"," +
        "\"parallelism\":\"MEDIUM\",\"updateSingleCardinalityProperties\":\"TRUE\",\"userProvidedEdgeIds\":\"TRUE\"," +
        "\"queueRequest\":\"TRUE\",\"dependencies\":[\"load-0001\"]}"
    )
    assertEquals(NeptuneLoad.requestFromJson(json), Right(r))
    val resume = r.copy(mode = LoadMode.RESUME)
    assertEquals(NeptuneLoad.requestFromJson(NeptuneLoad.requestJson(resume)), Right(resume))
    assert(NeptuneLoad.requestFromJson(json.replace("\"TRUE\"", "\"yes\"")).isLeft)
    assert(
      NeptuneLoad
        .requestFromJson(json.replace("{\"source\"", "{\"accessKey\":\"x\",\"source\""))
        .isLeft
    )
    assert(NeptuneLoad.requestFromJson("{").isLeft)
  }

  test("rejected records and load reports round-trip through JSON") {
    val rec = RejectedRecord(
      RunId,
      "DYNAMODB",
      "coreness",
      "JSON_LINES",
      "coreness-v1",
      "s3://b/k",
      3,
      Some("a|b"),
      "WRITE_FAILED",
      "x",
      "t",
      "derived",
      Snapshot,
      LoaderRuleVersion
    )
    val json = ScholarPickler.write(rec)
    assertEquals(Contracts.parse[RejectedRecord](json)(using RejectedRecord.rw), Right(rec))
    assert(
      Contracts
        .parse[RejectedRecord](json.replace("\"recordNumber\":3,", ""))(using RejectedRecord.rw)
        .isLeft,
      "missing field"
    )
    val f = fakes()
    seed(f)
    val report = loader(f).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    val back = Contracts.parse[LoadReport](ScholarPickler.write(report))(using LoadReport.rw)
    assertEquals(back, Right(report))
    val activated = report.copy(activation =
      Some(ActivationReport(ActivationStatus.ACTIVATED, Some(RunId), "the pointer moved"))
    )
    assertEquals(
      Contracts.parse[LoadReport](ScholarPickler.write(activated))(using LoadReport.rw),
      Right(activated)
    )
    assertEquals(report.sourceVersion, Snapshot)
    assertEquals(report.sourceDataset, "derived")
    assertEquals(report.ruleVersion, LoaderRuleVersion)
    assert(report.inputPath.endsWith("/_load-manifest.json"))
    assert(IdFormat.isTextHash(report.loadManifestSha256))
  }

  test("semantic-context objects hold the exact summary line and its hash") {
    val f = fakes()
    seed(f)
    loader(f).load(location, LoadInputs(embedder = Some(HashEmbedder)))
    val lines = jsonl("semantic-summaries").split("\n").toSet
    val keys = f.objects.keys("test-rag", "semantic-context/")
    keys.foreach { k =>
      val t = text(f.objects.bytesOf("test-rag", k).get)
      assert(lines.contains(t), k)
      val s = Contracts.read[SemanticSummary](t).toOption.get
      assert(k.endsWith(S3Layout.segment(s.summaryId).toOption.get + ".json"), k)
    }
  }
}
