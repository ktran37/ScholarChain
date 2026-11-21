package org.scholarchain.storage.api

import munit.FunSuite

import org.scholarchain.core.{LoadTarget, NeptuneCsvKind, OutputFormat, SourceType, SummaryKind}
import org.scholarchain.core.config.{S3VectorsIndexes, StorageConfig}
import org.scholarchain.storage.api.schema.*

class StorageApiSpec extends FunSuite {

  private val storage = StorageConfig("t-raw", "t-curated", "t-graph", "t-rag")
  private val run = "run-9e35908d2405e70f02d7e11b7fb56137"

  private def invalid[A](x: Either[StorageError, A]): Boolean = x.isLeft

  // ---- read-only parameterized openCypher -----------------------------------------------------

  test("ParameterizedQuery accepts a read-only query whose values are all parameters") {
    val q = ParameterizedQuery.of(
      "MATCH (a:Researcher {`~id`: $id})-[e:COAUTHORED_WITH]-(b) WHERE e.windowStartYear >= $from RETURN b LIMIT 10",
      Map(
        "id" -> GraphValue.GString("orcid:0000-0002-1825-0097"),
        "from" -> GraphValue.GLong(2010)
      ),
      10
    )
    assert(q.isRight, q)
  }

  test("ParameterizedQuery refuses every write or procedure clause, in any case") {
    Vector(
      "CREATE (n)",
      "MERGE (n)",
      "MATCH (n) DELETE n",
      "MATCH (n) DETACH DELETE n",
      "MATCH (n) SET n.x = $v",
      "MATCH (n) REMOVE n.x",
      "DROP INDEX i",
      "LOAD CSV FROM $v AS r RETURN r",
      "CALL db.labels()",
      "MATCH (n) FOREACH (x IN [1] | SET n.y = x)",
      "match (n) create (m)"
    ).foreach { text =>
      val params =
        if (text.contains("$v")) Map("v" -> GraphValue.GLong(1)) else Map.empty[String, GraphValue]
      assert(invalid(ParameterizedQuery.of(text, params, 10)), text)
    }
  }

  test(
    "ParameterizedQuery refuses string literals, missing and unused parameters, and row bounds"
  ) {
    assert(invalid(ParameterizedQuery.of("MATCH (n {name: 'x'}) RETURN n", Map.empty, 10)))
    assert(invalid(ParameterizedQuery.of("MATCH (n {name: \"x\"}) RETURN n", Map.empty, 10)))
    assert(invalid(ParameterizedQuery.of("MATCH (n {name: $x}) RETURN n", Map.empty, 10)))
    assert(
      invalid(ParameterizedQuery.of("MATCH (n) RETURN n", Map("x" -> GraphValue.GLong(1)), 10))
    )
    assert(invalid(ParameterizedQuery.of("MATCH (n) RETURN n", Map.empty, 0)))
    assert(
      invalid(
        ParameterizedQuery.of("MATCH (n) RETURN n", Map.empty, ParameterizedQuery.MaxRows + 1)
      )
    )
    assert(invalid(ParameterizedQuery.of("  ", Map.empty, 10)))
    assert(!invalid(ParameterizedQuery.of("MATCH (n) RETURN n.loadId, n.resultSet", Map.empty, 10)))
  }

  // ---- object keys and the S3 layout ---------------------------------------------------------

  test(
    "GraphBulkLoader (P11-REPAIR-06): an implementation written before listLoads still compiles; " +
      "its listing is a permanent error and GraphLoadStatus.source defaults to None"
  ) {
    val old = new GraphBulkLoader {
      def submit(r: GraphLoadRequest): Either[StorageError, String] = Right("load-1")
      def status(id: String): Either[StorageError, GraphLoadStatus] =
        Right(GraphLoadStatus(id, GraphLoadState.COMPLETED, 1L, Vector.empty))
    }
    val listed = old.listLoads(ServiceLimits.NeptuneLoadListMax)
    assert(listed.isLeft, listed.toString)
    assert(listed.left.exists(e => !e.retryable), "a missing listing is not retried")
    assertEquals(old.status("load-1").map(_.source), Right(None))
    assertEquals(ServiceLimits.NeptuneLoadListMax, 100)
  }

  test("ObjectKey refuses empty, absolute, dot and over-long keys") {
    assert(invalid(ObjectKey.of("b", "")))
    assert(invalid(ObjectKey.of("b", "/a")))
    assert(invalid(ObjectKey.of("b", "a//b")))
    assert(invalid(ObjectKey.of("b", "a/./b")))
    assert(invalid(ObjectKey.of("b", "a/../b")))
    assert(invalid(ObjectKey.of("", "a")))
    assert(invalid(ObjectKey.of("b", "x" * 1025)))
    assertEquals(ObjectKey.of("b", "a/b/").map(_.uri), Right("s3://b/a/b/"))
  }

  test("S3 layout: six prefixes, buckets from configuration, versioned keys") {
    assertEquals(
      DataPrefix.values.map(_.segment).toVector,
      Vector("raw", "curated", "graph", "semantic-context", "reports", "logs")
    )
    assertEquals(
      S3Layout.raw(storage, SourceType.OPENALEX, "2026-11-04", "works/part-0.jsonl").map(_.uri),
      Right("s3://t-raw/raw/openalex/2026-11-04/works/part-0.jsonl")
    )
    assertEquals(
      S3Layout
        .curatedHadoopTable(
          storage,
          "snapshot-2026-11-05",
          "run-b0a79192d40ed5333bdd078e11be8650",
          "enrichment"
        )
        .map(_.uri),
      Right(
        "s3://t-curated/curated/hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/enrichment/"
      )
    )
    assertEquals(
      S3Layout.sparkRun(storage, "snapshot-2026-11-05", run).map(_.uri),
      Right(s"s3://t-graph/graph/spark/snapshot-2026-11-05/$run/")
    )
    assertEquals(
      S3Layout
        .neptuneStaging(storage, run, NeptuneCsvKind.RELATIONSHIP, "0123456789abcdef")
        .map(_.uri),
      Right(s"s3://t-graph/graph/neptune-load/$run/relationships/0123456789abcdef/")
    )
    assertEquals(
      S3Layout
        .neptuneStagingFile(
          storage,
          run,
          NeptuneCsvKind.NODE,
          "0123456789abcdef",
          "Work",
          "part-00000.csv"
        )
        .map(_.uri),
      Right(s"s3://t-graph/graph/neptune-load/$run/nodes/0123456789abcdef/Work/part-00000.csv")
    )
    assert(invalid(S3Layout.neptuneStaging(storage, run, NeptuneCsvKind.NODE, "0123")))
    assert(invalid(S3Layout.neptuneStaging(storage, run, NeptuneCsvKind.NODE, "0123456789ABCDEF")))
    assertEquals(
      S3Layout
        .semanticContext(
          storage,
          VectorIndexes.ResearcherProfile,
          run,
          "sum-v1:008bf4b3095db89c6a36442049b07f4c"
        )
        .map(_.uri),
      Right(
        s"s3://t-rag/semantic-context/researcher-profile-v1/$run/sum-v1%3A008bf4b3095db89c6a36442049b07f4c.json"
      )
    )
    assertEquals(
      S3Layout
        .loadRejections(
          storage,
          run,
          LoadTarget.DYNAMODB,
          "edge-support",
          OutputFormat.JSON_LINES,
          "0123456789abcdef"
        )
        .map(_.uri),
      Right(
        s"s3://t-curated/reports/load-rejections/$run/DYNAMODB/edge-support.JSON_LINES.0123456789abcdef.jsonl"
      )
    )
    // P15-WO-15: the withheld-by-cap list, under the rejection prefix, apart from the rejections
    assertEquals(
      S3Layout
        .loadCapWithheld(
          storage,
          run,
          LoadTarget.S3_VECTORS,
          "semantic-summaries",
          OutputFormat.JSON_LINES,
          "0123456789abcdef"
        )
        .map(_.uri),
      Right(
        s"s3://t-curated/reports/load-rejections/$run/S3_VECTORS/semantic-summaries.JSON_LINES.withheld-by-cap.0123456789abcdef.jsonl"
      )
    )
    assert(
      invalid(
        S3Layout.loadCapWithheld(
          storage,
          run,
          LoadTarget.S3_VECTORS,
          "semantic-summaries",
          OutputFormat.JSON_LINES,
          "not-a-tag"
        )
      )
    )
    assert(
      invalid(
        S3Layout.loadCapWithheld(
          storage,
          "not-a-run",
          LoadTarget.S3_VECTORS,
          "semantic-summaries",
          OutputFormat.JSON_LINES,
          "0123456789abcdef"
        )
      )
    )
    assertEquals(
      S3Layout.loadReport(storage, run, "fedcba9876543210").map(_.uri),
      Right(s"s3://t-curated/reports/load-reports/$run/load-report.fedcba9876543210.json")
    )
    assertEquals(
      S3Layout.log(storage, "loader", run, "x.log").map(_.uri),
      Right(s"s3://t-curated/logs/loader/$run/x.log")
    )
    assert(invalid(S3Layout.sparkRun(storage, "s", "not-a-run")))
    assert(invalid(S3Layout.segment("..")))
    assert(invalid(S3Layout.loadReport(storage, run, "not-a-tag")))
    assertEquals(S3Layout.segment("a b"), Right("a%20b"))
  }

  test("S3 layout: reports and logs use storage.reportsBucket and logsBucket when configured") {
    val separate = storage.copy(reportsBucket = Some("t-reports"), logsBucket = Some("t-logs"))
    assertEquals(
      S3Layout.loadReport(separate, run, "fedcba9876543210").map(_.bucket),
      Right("t-reports")
    )
    assertEquals(
      S3Layout
        .loadRejections(
          separate,
          run,
          LoadTarget.DYNAMODB,
          "coreness",
          OutputFormat.JSON_LINES,
          "0123456789abcdef"
        )
        .map(_.bucket),
      Right("t-reports")
    )
    assertEquals(S3Layout.log(separate, "loader", run, "x.log").map(_.bucket), Right("t-logs"))
    // Not configured: the curated bucket, never a literal.
    assertEquals(S3Layout.bucketFor(DataPrefix.Reports, storage), "t-curated")
    assertEquals(S3Layout.bucketFor(DataPrefix.Logs, storage), "t-curated")
    assertEquals(S3Layout.bucketFor(DataPrefix.Curated, separate), "t-curated")
  }

  test("config-v1 dynamoDb logical table IDs are exactly the storage table schemas") {
    import org.scholarchain.core.config.DynamoDbConfig
    assertEquals(DynamoDbConfig.LogicalTableIds.toSet, Tables.all.map(_.id).toSet)
    assertEquals(DynamoDbConfig.LogicalTableIds.size, Tables.all.size)
    assertEquals(DynamoDbConfig.ControlTableIds, Tables.control.map(_.id))
    assertEquals(DynamoDbConfig.LoaderTableIds, Tables.loaderTables.map(_.id))
  }

  test("config-v1 distance metric: only the exact text cosine maps; anything else fails closed") {
    assertEquals(DistanceMetric.fromConfig("cosine"), Some(DistanceMetric.COSINE))
    Vector("COSINE", "Cosine", " cosine", "euclidean", "dotproduct", "", null).foreach(t =>
      assertEquals(DistanceMetric.fromConfig(t), None, String.valueOf(t))
    )
  }

  // ---- DynamoDB tables -------------------------------------------------------------------------

  test("ArtifactRegistry: the active pointer and the graph-writer item are distinct keys") {
    val keys = Vector(
      (Tables.ActiveType, Tables.ActiveSparkRun),
      (Tables.GraphWriterType, Tables.GraphWriterNeptune)
    )
    assertEquals(keys.distinct.size, 2)
    assert(!keys.map(_._1).contains(Tables.SparkRunLoadType))
    assert(
      Tables.ArtifactRegistry.accessPatterns.exists(_.startsWith("GetItem(graph-writer, neptune)"))
    )
    val attrs = Vector(
      Tables.HighWaterRunIdAttr,
      Tables.HighWaterSourceVersionAttr,
      Tables.LeaseOwnerAttr,
      Tables.LeaseRunIdAttr,
      Tables.LeaseExpiresAtAttr,
      Tables.Version
    )
    assertEquals(attrs.distinct.size, attrs.size)
  }

  test("DynamoDB tables: explicit keys per access pattern; TTL only on disposable data") {
    Tables.all.foreach(t => assertEquals(TableSchema.violations(t), Vector.empty, t.id))
    assertEquals(
      Tables.control.map(_.id),
      Vector("RunLedger", "EntityLinkCache", "QuerySession", "EvidenceBundle", "ArtifactRegistry")
    )
    assertEquals(
      Tables.all.filter(_.ttlAttribute.isDefined).map(_.id).toSet,
      Set("EntityLinkCache", "QuerySession")
    )
    assert(Tables.all.filter(_.ttlAttribute.isDefined).forall(_.disposable))
    assertEquals(
      Tables.RunLedger.partitionKey.name -> Tables.RunLedger.sortKey.map(_.name),
      "runId" -> Some("step")
    )
    assertEquals(Tables.EvidenceBundle.sortKey, None)
    assertEquals(Tables.loaderTable("affiliation-edges").map(_.partitionKey.name), Some("edgeId"))
    assertEquals(Tables.loaderTable("work-topic-links").map(_.partitionKey.name), Some("edgeId"))
    assert(Tables.loaderTables.forall(_.sortKey.map(_.name).contains(Tables.RunKey)))
    assert(Tables.all.forall(_.accessPatterns.nonEmpty))
    assert(!Tables.all.exists(_.id == "ResearcherMetricCache"))
    val ttlOnEvidence = Tables.EvidenceBundle.copy(ttlAttribute = Some("expiresAt"))
    assert(
      TableSchema
        .violations(ttlOnEvidence)
        .exists(_.contains("TTL is allowed only on disposable data"))
    )
  }

  test("TableNames: every name configured, valid and distinct") {
    val ok = Tables.all.map(t => t.id -> s"t-${t.id}").toMap
    assert(TableNames.of(ok).isRight)
    assert(invalid(TableNames.of(ok.updated("RunLedger", "x"))))
    assert(invalid(TableNames.of(ok.updated("RunLedger", "t-QuerySession"))))
    assert(invalid(TableNames.of(ok + ("Unknown" -> "t-unknown"))))
    assert(invalid(TableNames.of(ok - "RunLedger").flatMap(_.of(Tables.RunLedger))))
  }

  test("item size counts names and values; key helpers find the schema's keys") {
    val item = Item(
      Map(
        "edgeId" -> AttributeValue.S("abc"),
        "runKey" -> AttributeValue.S("r"),
        "n" -> AttributeValue.num(5)
      )
    )
    assertEquals(item.sizeBytes, (6 + 3 + 6 + 1 + 1 + 21).toLong)
    val t = Tables.loaderTable("affiliation-edges").get
    assertEquals(ItemKey.of(t, item).map(_.partition), Right("edgeId" -> AttributeValue.S("abc")))
    assert(invalid(ItemKey.of(t, Item(Map("edgeId" -> AttributeValue.S("abc"))))))
  }

  // ---- vector indexes --------------------------------------------------------------------------

  test("the five vector indexes fit the S3 Vectors limits") {
    val specs = VectorIndexes.definitions(1024, DistanceMetric.COSINE).toOption.get
    assertEquals(specs.map(_.id), VectorIndexes.ids)
    assertEquals(
      specs.map(_.id),
      Vector(
        "researcher-profile-v1",
        "collaboration-community-v1",
        "paper-abstract-v1",
        "collaboration-path-v1",
        "topic-institution-summary-v1"
      )
    )
    specs.foreach { s =>
      assertEquals(VectorIndexes.specViolations(s), Vector.empty, s.id)
      assert(s.nonFilterableKeys.size <= ServiceLimits.NonFilterableKeysPerIndex)
      assert(s.keys.size <= ServiceLimits.MetadataKeysPerVector)
      assert(VectorIndexes.filterableBound(s) <= ServiceLimits.FilterableMetadataBytes, s.id)
      assert(s.keys.exists(_.name == "documentType"))
      assert(
        s.nonFilterableKeys.map(_.name).toSet == Set(
          "summaryId",
          "textRef",
          "textHash",
          "schemaVersion"
        )
      )
      assert(!s.keys.exists(k => Set("text", "renderedText", "abstract", "body").contains(k.name)))
    }
    // README filters: researcher, year window, source, topic, institution, community, document type.
    val keys = specs.flatMap(_.filterableKeys.map(_.name)).toSet
    Set(
      "researcherId",
      "windowStart",
      "windowEnd",
      "year",
      "source",
      "topicId",
      "institutionId",
      "communityId",
      "documentType",
      "embeddingModel"
    )
      .foreach(k => assert(keys.contains(k), k))
    specs.foreach(s =>
      assertEquals(
        s.key("embeddingModel").map(k => (k.filterable, k.maxBytes)),
        Some((true, VectorIndexes.MaxModelIdBytes)),
        s.id
      )
    )
    assertEquals(specs.map(_.summaryKind).toSet, SummaryKind.values.toSet)
    assert(invalid(VectorIndexes.definitions(0, DistanceMetric.COSINE)))
    assert(invalid(VectorIndexes.definitions(4097, DistanceMetric.COSINE)))
    assert(VectorIndexes.definitions(4096, DistanceMetric.EUCLIDEAN).isRight)
  }

  test("a definition over the limits is refused") {
    val s = VectorIndexes.definitions(8, DistanceMetric.COSINE).toOption.get.head
    val tooMany = s.copy(keys =
      s.keys ++ (1 to 7).map(i => MetadataKeySpec(s"n$i", MetadataType.STRING, false, 8))
    )
    assert(VectorIndexes.specViolations(tooMany).exists(_.contains("non-filterable")))
    val longName = s.copy(keys = s.keys :+ MetadataKeySpec("x" * 64, MetadataType.STRING, false, 8))
    assert(VectorIndexes.specViolations(longName).exists(_.contains("longer than 63")))
    val wide = s.copy(keys =
      s.keys :+ MetadataKeySpec("big", MetadataType.STRING_LIST, true, 256, maxItems = 8)
    )
    assert(VectorIndexes.specViolations(wide).exists(_.contains("filterable metadata can exceed")))
  }

  test("long text is refused in vector metadata; declared short values pass") {
    val s = VectorIndexes.definitions(8, DistanceMetric.COSINE).toOption.get.head
    val ok = Map(
      "documentType" -> MetadataValue.Str("researcher-profile"),
      "researcherId" -> MetadataValue.Str("orcid:0000-0002-1825-0097"),
      "windowStart" -> MetadataValue.Num(2010)
    )
    assertEquals(VectorIndexes.checkMetadata(s, ok), Right(()))
    val long = "Researcher Paolo Rech (LINKED) in window 2010-2029: " * 10
    assert(
      VectorIndexes
        .checkMetadata(s, ok.updated("textRef", MetadataValue.Str(long)))
        .left
        .exists(_.isInstanceOf[StorageError.LimitExceeded])
    )
    assert(
      VectorIndexes
        .checkMetadata(s, ok.updated("researcherId", MetadataValue.Str("x" * 129)))
        .isLeft
    )
    assert(
      VectorIndexes.checkMetadata(s, ok.updated("renderedText", MetadataValue.Str("short"))).isLeft,
      "undeclared key"
    )
    assert(
      VectorIndexes.checkMetadata(s, ok.updated("windowStart", MetadataValue.Str("2010"))).isLeft,
      "wrong type"
    )
    assert(
      VectorIndexes
        .checkMetadata(s, ok.updated("windowStart", MetadataValue.Num(Double.NaN)))
        .isLeft
    )
  }

  test("physical index names come from config-v1 s3Vectors.indexes") {
    val n = S3VectorsIndexes("a1", "b1", "c1", "d1", "e1")
    assertEquals(
      VectorIndexes.ids.map(VectorIndexes.physicalName(_, n)),
      Vector("a1", "b1", "c1", "d1", "e1").map(Right(_))
    )
    assert(invalid(VectorIndexes.physicalName("other-v1", n)))
    assert(
      invalid(VectorIndexes.physicalName(VectorIndexes.PaperAbstract, n.copy(abstracts = " ")))
    )
  }

  test("MetadataFilter.keys lists every key a filter uses") {
    import MetadataFilter.*
    val f = And(
      Vector(
        Eq("documentType", MetadataValue.Str("x")),
        Or(Vector(Gte("windowStart", 2000), Lte("windowEnd", 2020))),
        Exists("communityId")
      )
    )
    assertEquals(
      MetadataFilter.keys(f),
      Set("documentType", "windowStart", "windowEnd", "communityId")
    )
  }
}
