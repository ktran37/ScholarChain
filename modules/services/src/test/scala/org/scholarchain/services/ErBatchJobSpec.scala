package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.core.config.*
import org.scholarchain.entityresolution.review.{
  AdjudicationFirewall,
  FirewallArtifact,
  FirewallEntry,
  Split
}
import org.scholarchain.entityresolution.run.Phase4Intake
import org.scholarchain.rag.llm.*
import org.scholarchain.services.TestKit.*
import org.scholarchain.services.app.LogSink
import org.scholarchain.services.batch.*
import org.scholarchain.services.deployed.Access
import org.scholarchain.services.ports.{MemoryKeyValueStore, MemoryObjectStore, MemoryVectorIndex}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.memory.InMemoryMessageQueue
import org.scholarchain.storage.api.schema.{TableNames, VectorIndexes}

/** P13B-B6-ER-01: the `entity-resolution` batch family over the production firewall API.
  *
  * Condition 3 firewall: every pair, work and firewall entry here is SYNTHETIC (written by the test
  * author: `Example`/`Fixture` names, `10.9999/fx.N` DOIs, `conf/fx/XN` records). The split
  * manifest, the label files and the bundled firewall artifact are never read by this spec; the
  * firewall is always `AdjudicationFirewall.synthetic`. No model, AWS or network call: the language
  * model is a local function and the ports are in memory.
  */
class ErBatchJobSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(120, "s")

  private val Snapshot = "2026-11-01"
  private val HadoopRun = "run-" + Hashing.hash32("er-batch-job-spec/hadoop-run", "1")
  private val Clock = Instant.parse("2026-11-18T09:00:00Z")

  /** The local configuration as a batch task's environment (no API token reference). */
  private val config: ScholarChainConfig = TestKit.config.copy(secrets = SecretsConfig())

  private def at(tree: ujson.Value, path: Vector[String]): Option[ujson.Value] =
    path.foldLeft(Option(tree))((n, k) => n.flatMap(_.objOpt).flatMap(_.get(k)))

  private lazy val env: Map[String, String] = envOf(config)

  /** `cfg` as a batch task's `SCHOLARCHAIN_*` environment. */
  private def envOf(cfg: ScholarChainConfig): Map[String, String] = {
    val tree = ujson.read(ScholarPickler.write(cfg))
    ConfigSchema.fields
      .filter(_.envOverridable)
      .flatMap(f =>
        at(tree, f.path).filter(_ != ujson.Null).map { v =>
          f.envName -> ((f.kind, v) match {
            case (FieldKind.Windows, ujson.Arr(ws)) =>
              ws.map(w => s"${w("startYear").num.toInt}-${w("endYear").num.toInt}").mkString(",")
            case (FieldKind.ResearcherPairs, ujson.Arr(ps)) =>
              ps.map(p => s"${p("sourceId").str}|${p("targetId").str}").mkString(",")
            case (_, ujson.Str(s)) => s
            case (_, ujson.Num(n)) => if (n.isWhole) n.toLong.toString else n.toString
            case (_, other)        => ujson.write(other)
          })
        }
      )
      .toMap
  }

  // ---- synthetic Phase 4 export -------------------------------------------------------------

  private def prov(schema: SchemaVersion, dataset: SourceType, record: String): Provenance =
    Provenance(
      schemaVersion = schema.current,
      sourceDataset = dataset,
      sourceVersion = Snapshot,
      sourceRecordId = record,
      inputPath = "s3://example-raw/dblp/snapshot_date=2026-11-01/fixture.xml.gz",
      ruleVersion = "fixture-v1",
      runId = HadoopRun,
      outputPath = None,
      counters = Map("recordsIn" -> 1L),
      textHash = None
    )

  private def ok[A](e: Either[?, A]): A = e.fold(x => fail(s"fixture: $x"), identity)

  /** One synthetic DBLP work with three authors; `names(i)` is the author at ordinal i. */
  private def work(rec: String, doi: String, year: Int, names: Vector[String]): WorkRecord = {
    val wid = ok(StableIds.workId("dblp", rec))
    WorkRecord(
      workId = wid,
      source = SourceType.DBLP,
      sourceRecordId = rec,
      title = s"Synthetic Fixture Study $rec",
      normalizedTitle = s"synthetic fixture study ${rec.toLowerCase}",
      year = Some(year),
      doi = Some(doi),
      authors = names.zipWithIndex.map((n, i) =>
        AuthorMention(
          mentionId = ok(StableIds.mentionId(wid, i)),
          workId = wid,
          ordinal = i,
          rawName = n,
          normalizedName = n.toLowerCase,
          provenance = prov(SchemaVersions.AuthorMention, SourceType.DBLP, rec)
        )
      ),
      provenance = prov(SchemaVersions.Work, SourceType.DBLP, rec)
    )
  }

  private val works: Vector[WorkRecord] = Vector(
    work("conf/fx/A1", "10.9999/fx.1", 2020, Vector("Alice Example", "Zed One", "Yan Two")),
    work("conf/fx/B1", "10.9999/fx.2", 2015, Vector("Xia Three", "A. Example", "Wu Four")),
    work("conf/fx/C1", "10.9999/fx.3", 2018, Vector("Bob Sample", "Vic Five", "Uma Six")),
    work("conf/fx/D1", "10.9999/fx.4", 2019, Vector("Bob Sample", "Tom Seven", "Sal Eight")),
    work("conf/fx/E1", "10.9999/fx.5", 2010, Vector("Rex Nine", "Carol Fixture", "Quin Ten")),
    work("conf/fx/F1", "10.9999/fx.6", 2021, Vector("Pia Eleven", "Ola Twelve", "C. Fixture"))
  )

  private def mentionOf(rec: String, ordinal: Int): String =
    works.find(_.sourceRecordId == rec).get.authors(ordinal).mentionId

  private def candidate(a: String, b: String): MatchCandidate = {
    val (l, r) = ok(PairOrder.canonical(a, b))
    MatchCandidate(
      candidateId = ok(
        StableIds.matchCandidateId(MatchCandidateKind.RESEARCHER_MENTION, l, r, "NAME_INITIALS")
      ),
      kind = MatchCandidateKind.RESEARCHER_MENTION,
      leftId = l,
      rightId = r,
      blockKey = "fixture|key",
      blockType = "NAME_INITIALS",
      blockSize = 2,
      features = Map("jaroWinkler" -> 0.8),
      featureVersion = "features-v1",
      provenance = prov(SchemaVersions.MatchCandidate, SourceType.DERIVED, "blocking/fixture")
    )
  }

  private val candidates: Vector[MatchCandidate] = Vector(
    candidate(mentionOf("conf/fx/A1", 0), mentionOf("conf/fx/B1", 1)),
    candidate(mentionOf("conf/fx/C1", 0), mentionOf("conf/fx/D1", 0)),
    candidate(mentionOf("conf/fx/E1", 1), mentionOf("conf/fx/F1", 2))
  )

  private def lines[A](xs: Vector[A])(using
      ScholarPickler.ReadWriter[A],
      Validator[A]
  ): String = xs.map(x => ok(Contracts.write(x)) + "\n").mkString

  private val worksText = lines(works)
  private val candidatesText = lines(candidates)
  private val pairsText = ""

  private def hex(b: Array[Byte]) = Hashing.hex(MessageDigest.getInstance("SHA-256").digest(b))
  private def utf8(s: String) = s.getBytes(StandardCharsets.UTF_8)

  private def exportManifest(
      files: Vector[(String, String)],
      runId: String = HadoopRun,
      snapshot: String = Snapshot
  ): String =
    ujson.write(
      ujson.Obj(
        "exportManifestSchemaVersion" -> "jsonl-export-v1",
        "exportVersion" -> "hadoop-jsonl-export/2",
        "inputRunId" -> runId,
        "inputRunDirectory" -> "/fixture/run",
        "inputRunManifestSha256" -> ("0" * 64),
        "datasetSnapshot" -> snapshot,
        "files" -> ujson.Arr.from(
          files.map((f, t) =>
            ujson.Obj(
              "file" -> f,
              "lines" -> t.count(_ == '\n'),
              "sha256" -> hex(utf8(t))
            )
          )
        )
      ),
      indent = 2
    ) + "\n"

  private val exportFiles = Vector(
    "selected-works.jsonl" -> worksText,
    "match-candidates.jsonl" -> candidatesText,
    "pair-candidates.jsonl" -> pairsText
  )

  /** The resolver endpoint keys of the synthetic pairs (the resolver's own intake). */
  private lazy val endpointKeys: Vector[String] = {
    val r = Phase4Intake.build(worksText.linesIterator.toSeq, candidatesText.linesIterator.toSeq)
    assertEquals(r.invalid, Vector.empty, "the synthetic export is valid")
    assertEquals(r.pairs.size, 3)
    r.pairs.map(p => FirewallArtifact.endpointKey(p.task, p.left.id, p.right.id))
  }

  private def fakeId(n: Int) = "pair-" + Hashing.hash32("er-batch-job-spec/fixture", n.toString)
  private def fakeKey(n: Int) = "ek-v1:" + Hashing.hash32("er-batch-job-spec/key", n.toString)

  /** A synthetic firewall that holds none of the synthetic pairs. */
  private lazy val openFirewall: AdjudicationFirewall =
    ok(AdjudicationFirewall.synthetic(Seq(FirewallEntry(fakeId(1), fakeKey(1), Split.HELD_OUT))))

  /** A synthetic firewall with the given synthetic pairs HELD_OUT (by endpoint key). */
  private def heldOut(keys: Vector[String]): AdjudicationFirewall =
    ok(
      AdjudicationFirewall.synthetic(
        keys.zipWithIndex.map((k, i) => FirewallEntry(fakeId(100 + i), k, Split.HELD_OUT)) :+
          FirewallEntry(fakeId(2), fakeKey(2), Split.CALIBRATION)
      )
    )

  // ---- the language model and the ports -------------------------------------------------------

  /** A local language model: abstains on every candidate, copying its IDs; counts the calls. */
  final class AbstainingModel(
      val modelId: String = "claude-haiku-5-5",
      sleepMs: Long = 0L,
      descriptor: () => Option[ClientDescriptor] = () => None
  ) extends LanguageModel {
    val calls = new AtomicInteger(0)
    override def clientDescriptor: Option[ClientDescriptor] = descriptor()
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      calls.incrementAndGet()
      if (sleepMs > 0) Thread.sleep(sleepMs)
      val in = ujson.read(r.inputJson)
      Right(
        ModelResponse(
          modelId,
          ujson.write(
            ujson.Obj(
              "schema" -> "adjudication-response/1",
              "verdict" -> "abstain",
              "leftId" -> in("leftId").str,
              "rightId" -> in("rightId").str,
              "evidence" -> ujson.Arr(),
              "rationale" -> "synthetic double: no decision"
            )
          ),
          None
        )
      )
    }
  }

  /** Every port call the job makes, by port and operation (IAM facts). */
  final class World(
      val model: Option[LanguageModel],
      files: Vector[(String, String)] = exportFiles,
      manifest: Option[String] = None
  ) {
    val built = new AtomicBoolean(false)
    val calls = new java.util.concurrent.ConcurrentLinkedQueue[String]()
    val store = new MemoryObjectStore
    private val tables: TableNames =
      TableNames.of(config.dynamoDb.get.physicalByLogicalId).toOption.get
    private val specs = VectorIndexes.definitions(256, DistanceMetric.COSINE).toOption.get

    lazy val inputFolder: ObjectKey =
      ok(EntityResolutionJob.inputFolder(config, Snapshot, HadoopRun))

    def seed(name: String, text: String): Unit = {
      val b = utf8(text)
      val key = ok(ObjectKey.of(inputFolder.bucket, inputFolder.key + name))
      ok(store.putIfAbsent(key, b, ObjectMeta("sha256:" + hex(b), b.length.toLong)))
    }
    files.foreach((f, t) => seed(f, t))
    seed("export-manifest.json", manifest.getOrElse(exportManifest(files)))

    private def recorded(op: String, key: String): Unit = { calls.add(s"$op $key"); () }

    private val objects = new ObjectStore {
      def putIfAbsent(key: ObjectKey, bytes: Array[Byte], meta: ObjectMeta) = {
        recorded("s3:PutObject", key.key); store.putIfAbsent(key, bytes, meta)
      }
      def get(key: ObjectKey) = { recorded("s3:GetObject", key.key); store.get(key) }
      def head(key: ObjectKey) = { recorded("s3:HeadObject", key.key); store.head(key) }
      def list(bucket: String, prefix: String, maxKeys: Int, c: Option[String]) = {
        recorded("s3:ListBucket", prefix); store.list(bucket, prefix, maxKeys, c)
      }
    }
    private val kv = new MemoryKeyValueStore(tables)
    private val keyValues = new KeyValueStore {
      def put(t: String, i: Item, c: PutCondition) = { recorded("dynamodb", t); kv.put(t, i, c) }
      def get(t: String, k: ItemKey) = { recorded("dynamodb", t); kv.get(t, k) }
      def batchGet(t: String, ks: Vector[ItemKey]) = { recorded("dynamodb", t); kv.batchGet(t, ks) }
      def batchPut(t: String, is: Vector[Item]) = { recorded("dynamodb", t); kv.batchPut(t, is) }
      def query(
          t: String,
          p: (String, AttributeValue),
          s: Option[String],
          l: Int,
          a: Option[ItemKey]
      ) = { recorded("dynamodb", t); kv.query(t, p, s, l, a) }
    }
    private val vi = new MemoryVectorIndex(specs)
    private val vectors = new VectorIndex {
      def describe(i: String) = { recorded("s3vectors", i); vi.describe(i) }
      def putBatch(i: String, vs: Vector[VectorRecord]) = {
        recorded("s3vectors", i); vi.putBatch(i, vs)
      }
      def get(i: String, ks: Vector[String]) = { recorded("s3vectors", i); vi.get(i, ks) }
      def query(i: String, e: Vector[Float], k: Int, f: Option[MetadataFilter]) = {
        recorded("s3vectors", i); vi.query(i, e, k, f)
      }
    }

    def ports: (ScholarChainConfig, BatchFamily) => Either[String, BatchPorts] = (_, _) => {
      built.set(true)
      Right(
        BatchPorts(
          objects,
          keyValues,
          vectors,
          new GraphBulkLoader {
            def submit(r: GraphLoadRequest) = {
              recorded("neptune", "submit"); Left(StorageError.Invalid("x"))
            }
            def status(id: String) = {
              recorded("neptune", "status"); Left(StorageError.NotFound(id))
            }
          },
          new InMemoryMessageQueue(Set.empty),
          None,
          () => (),
          model
        )
      )
    }

    /** The same ports, with a language model built over the run's gated log (`model_call` lines
      * pass through the dispatcher's `GatedLog`, as in the task).
      */
    def gatedPorts(
        model: LogSink => Either[String, (LanguageModel, () => Unit)]
    ): (ScholarChainConfig, BatchFamily, LogSink) => Either[String, BatchPorts] =
      (c, f, log) =>
        for {
          p <- ports(c, f)
          m <- model(log)
        } yield p.copy(languageModel = Some(m._1), close = m._2)

    /** The keys this run wrote under `curated/entity-resolution/`. */
    def outputKeys: Vector[String] =
      ok(store.list(inputFolder.bucket, "curated/entity-resolution/", 1000, None)).keys.map(_.key)

    def text(key: String): String =
      new String(
        ok(store.get(ok(ObjectKey.of(inputFolder.bucket, key)))).bytes,
        StandardCharsets.UTF_8
      )
  }

  private def jobOf(fw: () => Either[String, AdjudicationFirewall]) =
    new EntityResolutionJob(fw, () => Clock)

  private def run(
      w: World,
      fw: () => Either[String, AdjudicationFirewall],
      extra: Seq[String] = Seq.empty,
      runId: String = HadoopRun,
      environment: Map[String, String] = null,
      gated: (ScholarChainConfig, BatchFamily, LogSink) => Either[String, BatchPorts] = null,
      job: EntityResolutionJob = null
  ): (BatchExit, ujson.Value, CapturingLog) = {
    val log = new CapturingLog
    val exit = BatchMain.run(
      (Vector("entity-resolution", "--snapshot", Snapshot, "--run-id", runId) ++ extra).toVector,
      Option(environment).getOrElse(env),
      log,
      Access.Stub,
      w.ports,
      familySet = Vector(LoaderFamily, EmbeddingFamily, Option(job).getOrElse(jobOf(fw))),
      gatedPorts = gated
    )
    val summary = log.all
      .flatMap(l => scala.util.Try(ujson.read(l)).toOption)
      .filter(_.obj.get("event").exists(_.str == "batch_run"))
    assertEquals(summary.size, 1, log.all.mkString("\n"))
    assertEquals(log.all.last, ujson.write(summary.head), "the summary is the last line")
    (exit, summary.head, log)
  }

  private def c(s: ujson.Value, k: String): Double =
    s("counters").obj.get(k).map(_.num).getOrElse(fail(s"counter $k missing: $s"))

  /** A refused run made no model call (P15-WO-05a item 3, review finding 4): the world's counting
    * model was never called, and the summary counts no provider call.
    */
  private def assertNoModelCall(w: World, s: ujson.Value): Unit = {
    w.model match {
      case Some(m: AbstainingModel) => assertEquals(m.calls.get, 0, s"model calls: $s")
      case other                    => fail(s"the world has no counting model: $other")
    }
    assertEquals(
      s("counters").obj.get("adjudicationProviderCalls").map(_.num).getOrElse(0.0),
      0.0,
      s.toString
    )
  }

  // ---- tests ----------------------------------------------------------------------------------

  test("a run on a synthetic Phase 4 export writes the ER files to the stub S3 (exit 0)") {
    val model = new AbstainingModel
    val w = new World(Some(model))
    val (exit, s, _) = run(w, () => Right(openFirewall))
    assertEquals(exit, BatchExit.OK, s.toString)
    assertEquals(s("exitCode").num.toInt, 0)
    assert(model.calls.get > 0, "no synthetic pair reached adjudication (vacuous test)")
    assertEquals(c(s, "adjudicationProviderCalls"), model.calls.get.toDouble)
    assertEquals(c(s, "pairsSkippedHeldOutFirewall"), 0.0)
    val p = s("provenance")
    val erRun = p("erRunId").str
    assert(IdFormat.isRunId(erRun), erRun)
    val prefix = s"curated/entity-resolution/$Snapshot/$erRun/"
    val keys = w.outputKeys
    assert(keys.nonEmpty && keys.forall(_.startsWith(prefix)), keys.toString)
    assert(keys.contains(prefix + "manifest.json"), keys.toString)
    assertEquals(keys.size.toDouble, c(s, "outputFiles"))
    assertEquals(c(s, "objectsCreated"), c(s, "outputFiles"))
    assertEquals(c(s, "uploadFailures"), 0.0)
    assertEquals(p("outputPath").str, s"s3://${w.inputFolder.bucket}/$prefix")
    // the ER manifest: the override and the firewalled adjudicator are recorded
    val m = ujson.read(w.text(prefix + "manifest.json"))
    assertEquals(m("runId").str, erRun)
    assert(m("llm")("policyOverride").bool)
    assert(m("llm")("provider").str.contains("TEST-ONLY"), m("llm")("provider").str)
    assertEquals(
      Hashing.textHash(w.text(prefix + "manifest.json")),
      p("erManifestSha256").str
    )
    // provenance: source, input, rule and code versions, output, counters
    Vector(
      "family",
      "snapshot",
      "runId",
      "sourceDataset",
      "sourceVersion",
      "inputPath",
      "inputRunId",
      "exportManifestSha256",
      "outputPath",
      "ruleVersion",
      "jobVersion",
      "resolverVersion",
      "modelVersion",
      "promptVersion",
      "firewall",
      "decidedAt"
    ).foreach(k => assert(p.obj.contains(k), s"$k missing: $p"))
    assertEquals(p("inputPath").str, w.inputFolder.uri)
    assert(p("inputPath").str.endsWith(s"curated/hadoop/$Snapshot/$HadoopRun/phase4-jsonl/"))
    assertEquals(p("sourceVersion").str, Snapshot)
    assertEquals(p("ruleVersion").str, "services-er-adjudicator/4")
    assertEquals(p("jobVersion").str, EntityResolutionJob.Version)
    assertEquals(p("modelVersion").str, "claude-haiku-5-5")
    assert(p("promptVersion").str.contains("@sha256:"), p.toString)
    // review P13B-R12-03: one sha256: prefix in the run provenance
    assert(!p("promptVersion").str.contains("sha256:sha256:"), p.toString)
    assert(p("firewall").str.contains("TEST-ONLY"), p.toString)
    assertEquals(p("decidedAt").str, Clock.toString)
    assertEquals(c(s, "RESEARCHER_IDENTITY.input"), 3.0)
    assertEquals(c(s, "inputCandidateLines"), 3.0)
    assertEquals(c(s, "inputWorkLines"), works.size.toDouble)
  }

  test("a synthetic HELD_OUT pair makes 0 provider calls, is counted, and stays UNRESOLVED") {
    // baseline: the open firewall; then the same input with every synthetic pair HELD_OUT
    val m0 = new AbstainingModel
    val (e0, s0, _) = run(new World(Some(m0)), () => Right(openFirewall))
    assertEquals(e0, BatchExit.OK, s0.toString)
    val baseline = m0.calls.get
    assert(baseline > 0, "vacuous: no pair reached adjudication")
    val m1 = new AbstainingModel
    val w1 = new World(Some(m1))
    val (e1, s1, _) = run(w1, () => Right(heldOut(endpointKeys)))
    assertEquals(e1, BatchExit.OK, s1.toString)
    assertEquals(m1.calls.get, 0, "no HELD_OUT pair reaches the model")
    assertEquals(c(s1, "adjudicationProviderCalls"), 0.0)
    assertEquals(c(s1, "pairsSkippedHeldOutFirewall"), baseline.toDouble)
    assertEquals(c(s1, "llm.HELD_OUT_FIREWALL"), baseline.toDouble)
    assertEquals(c(s1, "RESEARCHER_IDENTITY.accepted"), 0.0)
    assertEquals(c(s1, "RESEARCHER_IDENTITY.unresolved"), c(s0, "RESEARCHER_IDENTITY.unresolved"))
    // recorded in the uploaded adjudication records and the ER manifest
    val prefix = s"curated/entity-resolution/$Snapshot/${s1("provenance")("erRunId").str}/"
    val codes = w1
      .text(prefix + "adjudication/adjudications.jsonl")
      .linesIterator
      .filter(_.nonEmpty)
      .map(l => ujson.read(l)("code").str)
      .toVector
    assertEquals(codes.count(_ == "HELD_OUT_FIREWALL"), baseline)
    val m = ujson.read(w1.text(prefix + "manifest.json"))
    assertEquals(m("llm")("counts")("HELD_OUT_FIREWALL").num.toInt, baseline)
    // only one synthetic pair HELD_OUT: the others still reach the model
    val m2 = new AbstainingModel
    val (e2, s2, _) = run(new World(Some(m2)), () => Right(heldOut(endpointKeys.take(1))))
    assertEquals(e2, BatchExit.OK, s2.toString)
    assertEquals(c(s2, "pairsSkippedHeldOutFirewall") + m2.calls.get, baseline.toDouble)
    assert(c(s2, "pairsSkippedHeldOutFirewall") <= 1.0)
  }

  test(
    "a missing, tampered or throwing firewall: exit 6 before any client is built or input read"
  ) {
    // an artifact text that is not a valid firewall artifact (wrong fields, no content hash)
    val tampered =
      """{"schemaVersion":"adjudication-firewall-v1","codeVersion":"adjudication-firewall/1","pairs":[]}"""
    val tamperedLoad = AdjudicationFirewall.syntheticFromText(tampered)
    assert(tamperedLoad.isLeft, tamperedLoad.toString)
    for (
      fw <- Vector[() => Either[String, AdjudicationFirewall]](
        () => Left("firewall artifact refused: cannot read the resource (synthetic)"),
        () => tamperedLoad,
        () => throw new IllegalStateException("synthetic"),
        () => null
      )
    ) {
      val model = new AbstainingModel
      val w = new World(Some(model))
      val (exit, s, _) = run(w, fw)
      assertEquals(exit, BatchExit.REFUSED, s.toString)
      assertEquals(exit.code, 6)
      assert(s("detail").str.contains("held-out firewall did not load"), s.toString)
      assert(!w.built.get, "no client is built")
      assert(w.calls.isEmpty, s"no input is read: ${w.calls}")
      assertEquals(model.calls.get, 0)
      assertEquals(w.outputKeys, Vector.empty)
      assertEquals(s("provenance")("ruleVersion").str, "services-er-adjudicator/4")
      assert(s("provenance")("inputPath").str.contains("phase4-jsonl"), s.toString)
    }
  }

  test("--max-pairs bounds the number of provider calls (the adjudication call budget)") {
    val m0 = new AbstainingModel
    val (_, s0, _) = run(new World(Some(m0)), () => Right(openFirewall))
    assert(m0.calls.get >= 2, s"needs at least two adjudicated pairs: ${m0.calls.get}")
    val m1 = new AbstainingModel
    val (exit, s1, _) = run(new World(Some(m1)), () => Right(openFirewall), Seq("--max-pairs", "1"))
    assertEquals(exit, BatchExit.OK, s1.toString)
    assertEquals(m1.calls.get, 1)
    assertEquals(c(s1, "maxPairs"), 1.0)
    assertEquals(c(s1, "adjudicationCallBudget"), 1.0)
    assertEquals(c(s1, "llm.LLM_CALL_BUDGET_EXHAUSTED"), (m0.calls.get - 1).toDouble)
    // the default 100, capped by the shipped policies' llm.maxCalls (100)
    assertEquals(c(s0, "maxPairs"), 100.0)
    assertEquals(c(s0, "adjudicationCallBudget"), 100.0)
    val (e2, s2, _) =
      run(
        new World(Some(new AbstainingModel)),
        () => Right(openFirewall),
        Seq("--max-pairs", "5000")
      )
    assertEquals(e2, BatchExit.OK)
    assertEquals(c(s2, "adjudicationCallBudget"), 100.0, "the task policy cap applies")
    // out of range: a usage error, nothing built
    val w3 = new World(Some(new AbstainingModel))
    assertEquals(run(w3, () => Right(openFirewall), Seq("--max-pairs", "0"))._1, BatchExit.USAGE)
    assert(!w3.built.get)
  }

  test("--max-seconds bounds the run (exit 7) and the static provenance is kept") {
    val slow = new AbstainingModel(sleepMs = 3000L)
    val w = new World(Some(slow))
    val (exit, s, _) = run(w, () => Right(openFirewall), Seq("--max-seconds", "1"))
    assertEquals(exit, BatchExit.TIMEOUT, s.toString)
    Vector("family", "snapshot", "runId", "inputPath", "outputPath", "ruleVersion").foreach(k =>
      assert(s("provenance").obj.contains(k), s"$k missing: $s")
    )
    assert(
      !w.outputKeys.exists(_.endsWith("/manifest.json")),
      "no manifest is written by a run that did not finish"
    )
  }

  test("input refusals (exit 6, nothing written): missing, tampered, foreign or oversized export") {
    def refusedWith(w: World, expected: String): Unit = {
      val (exit, s, _) = run(w, () => Right(openFirewall))
      assertEquals(exit, BatchExit.REFUSED, s.toString)
      assert(s("detail").str.contains(expected), s.toString)
      assertEquals(w.outputKeys, Vector.empty)
      assertNoModelCall(w, s)
    }
    // no export at all
    val empty = new World(Some(new AbstainingModel), files = Vector.empty, manifest = Some(""))
    refusedWith(empty, "export manifest is not a JSON object")
    // a work file that does not match the manifest
    val tampered = new World(
      Some(new AbstainingModel),
      files = Vector(
        "selected-works.jsonl" -> (worksText + "\n"),
        "match-candidates.jsonl" -> candidatesText
      ),
      manifest = Some(
        exportManifest(
          Vector("selected-works.jsonl" -> worksText, "match-candidates.jsonl" -> candidatesText)
        )
      )
    )
    refusedWith(tampered, "selected-works.jsonl does not match the export manifest sha256")
    // another Hadoop run's export, another snapshot
    refusedWith(
      new World(
        Some(new AbstainingModel),
        manifest = Some(exportManifest(exportFiles, runId = "run-" + "0" * 32))
      ),
      "inputRunId is not --run-id"
    )
    refusedWith(
      new World(
        Some(new AbstainingModel),
        manifest = Some(exportManifest(exportFiles, snapshot = "2020-01-01"))
      ),
      "datasetSnapshot is not --snapshot"
    )
    // a listed file that is missing
    val missing = new World(
      Some(new AbstainingModel),
      files = Vector("selected-works.jsonl" -> worksText),
      manifest = Some(exportManifest(exportFiles))
    )
    refusedWith(missing, "match-candidates.jsonl is missing")
    // the manifest is not there
    val log = new CapturingLog
    val noManifest = new World(Some(new AbstainingModel))
    assertEquals(
      BatchMain.run(
        Vector("entity-resolution", "--snapshot", Snapshot, "--run-id", "run-" + "1" * 32),
        env,
        log,
        Access.Stub,
        noManifest.ports,
        familySet = Vector(LoaderFamily, EmbeddingFamily, jobOf(() => Right(openFirewall)))
      ),
      BatchExit.REFUSED
    )
    assert(log.all.last.contains("export-manifest.json is missing"), log.all.last)
  }

  // ---- P15-WO-05 item 3: the input limit ------------------------------------------------------

  /** The bytes the job reads from the synthetic export: the manifest and the three files. */
  private lazy val exportBytes: Long =
    utf8(exportManifest(exportFiles)).length.toLong + exportFiles.map(f => utf8(f._2).length).sum

  private def limited(heap: Long) = new EntityResolutionJob(
    () => Right(openFirewall),
    () => Clock,
    maxHeapBytes = () => heap
  )

  test(
    "P15-WO-05: the input limit is the max heap / HeapPerInputByte, lowered (never raised) by the argument"
  ) {
    import EntityResolutionJob.{HeapPerInputByte, MaxInputBytesCeiling, inputLimit}
    assertEquals(EntityResolutionJob.Version, "services-er-job/4")
    val taskHeap = 1536L * 1024L * 1024L // 75 % of the 2048 MiB task (docker/batch/Dockerfile)
    assertEquals(inputLimit(taskHeap, None).bytes, taskHeap / HeapPerInputByte)
    assertEquals(inputLimit(taskHeap, Some(1000L)).bytes, 1000L, "lowered")
    assertEquals(
      inputLimit(taskHeap, Some(MaxInputBytesCeiling)).bytes,
      taskHeap / HeapPerInputByte,
      "never raised"
    )
    assertEquals(inputLimit(0L, None).bytes, 0L, "an unknown heap refuses every input")
    assertEquals(inputLimit(-1L, Some(5L)).bytes, 0L)
    assertEquals(inputLimit(Long.MaxValue, None).bytes, MaxInputBytesCeiling)
    assert(inputLimit(taskHeap, None).rule.startsWith("services-er-input-limit/1: max heap"))
    // the ~50k-work export estimate of the P15-WO-01 review (130 MB + 190 MB) is over the 64 MiB
    // per-object cap this replaces; whether the task can take it is the measured rule
    assert(taskHeap / HeapPerInputByte > 64L * 1024L * 1024L, "above the old 64 MiB cap")
  }

  test(
    "P15-WO-05: an export over the input limit is refused (exit 6) by HEAD, before any data file is read"
  ) {
    // the limit one byte short of the export: refused, and no data file was fetched
    val w = new World(Some(new AbstainingModel))
    val heap = (exportBytes - 1L) * EntityResolutionJob.HeapPerInputByte
    val (exit, s, _) = run(w, () => Right(openFirewall), job = limited(heap))
    assertEquals(exit, BatchExit.REFUSED, s.toString)
    assert(s("detail").str.contains("more than the input limit of"), s.toString)
    assert(s("detail").str.contains("services-er-input-limit/1"), s.toString)
    assertEquals(w.outputKeys, Vector.empty, "nothing written")
    val gets = w.calls.toArray.toVector.map(_.toString).filter(_.startsWith("s3:GetObject"))
    assertEquals(gets.size, 1, s"only the manifest is fetched: $gets")
    assert(gets.head.endsWith("export-manifest.json"), gets.toString)
    assertEquals(c(s, "inputLimitBytes"), (exportBytes - 1L).toDouble)
    assertEquals(c(s, "inputLimitMaxHeapBytes"), heap.toDouble)
    assertNoModelCall(w, s)
    // exactly the export: the run goes through, with the limit in its counters and provenance
    val ok = new World(Some(new AbstainingModel))
    val (e2, s2, _) =
      run(
        ok,
        () => Right(openFirewall),
        job = limited(exportBytes * EntityResolutionJob.HeapPerInputByte)
      )
    assertEquals(e2, BatchExit.OK, s2.toString)
    assertEquals(c(s2, "inputBytesRead"), exportBytes.toDouble)
    assertEquals(c(s2, "inputBytesSized"), exportBytes.toDouble)
    assertEquals(c(s2, "inputLimitBytes"), exportBytes.toDouble)
    assert(
      s2("provenance")("inputLimitRule").str.startsWith("services-er-input-limit/1"),
      s2.toString
    )
  }

  test(
    "P15-WO-05: --max-input-bytes lowers the limit; a heap the JVM does not report refuses the input"
  ) {
    val w1 = new World(Some(new AbstainingModel))
    val (e1, s1, _) = run(
      w1,
      () => Right(openFirewall),
      extra = Seq("--max-input-bytes", (exportBytes - 1L).toString),
      job = limited(1L << 40)
    )
    assertEquals(e1, BatchExit.REFUSED, s1.toString)
    assert(s1("detail").str.contains("lowered by --max-input-bytes"), s1.toString)
    assertNoModelCall(w1, s1)
    val w2 = new World(Some(new AbstainingModel))
    val (e2, s2, _) = run(w2, () => Right(openFirewall), job = limited(0L))
    assertEquals(e2, BatchExit.REFUSED, s2.toString)
    assert(s2("detail").str.contains("input limit of 0 bytes"), s2.toString)
    assertNoModelCall(w2, s2)
    // out of range: a usage error before anything is built
    val w = new World(Some(new AbstainingModel))
    val (e3, _, _) =
      run(
        w,
        () => Right(openFirewall),
        extra = Seq("--max-input-bytes", "0"),
        job = limited(1L << 40)
      )
    assertEquals(e3, BatchExit.USAGE)
    assert(!w.built.get, "no port is built on a usage error")
  }

  test("P15-WO-05: an object that grew after its HEAD is refused at GET, nothing written") {
    val w = new World(Some(new AbstainingModel))
    // every HEAD reports length 0, so the sized total passes and the GET total must catch it
    val grown: (ScholarChainConfig, BatchFamily, LogSink) => Either[String, BatchPorts] =
      (cfg, f, _) =>
        w.ports(cfg, f).map { p =>
          val o = p.objects
          p.copy(objects = new ObjectStore {
            def putIfAbsent(k: ObjectKey, b: Array[Byte], m: ObjectMeta) = o.putIfAbsent(k, b, m)
            def get(k: ObjectKey) = o.get(k)
            def head(k: ObjectKey) = o.head(k).map(_.map(m => m.copy(length = 0L)))
            def list(b: String, pre: String, n: Int, c: Option[String]) = o.list(b, pre, n, c)
          })
        }
    val (exit, s, _) = run(
      w,
      () => Right(openFirewall),
      gated = grown,
      job = limited((exportBytes - 1L) * EntityResolutionJob.HeapPerInputByte)
    )
    assertEquals(exit, BatchExit.REFUSED, s.toString)
    assert(s("detail").str.contains("more than the input limit of"), s.toString)
    assertEquals(w.outputKeys, Vector.empty)
    assertNoModelCall(w, s)
  }

  test("no language model (exit 4); an existing output key with other bytes is never overwritten") {
    val (e1, s1, _) = run(new World(None), () => Right(openFirewall))
    assertEquals(e1, BatchExit.DEPENDENCY, s1.toString)
    // a first run, then a second run of the same input and clock into a store that already holds
    // other bytes under one of the run's keys
    val w0 = new World(Some(new AbstainingModel))
    val (_, s0, _) = run(w0, () => Right(openFirewall))
    val erRun = s0("provenance")("erRunId").str
    val victim = w0.outputKeys.filterNot(_.endsWith("/manifest.json")).head
    val w = new World(Some(new AbstainingModel))
    val k = ok(ObjectKey.of(w.inputFolder.bucket, victim))
    val other = utf8("other bytes\n")
    ok(w.store.putIfAbsent(k, other, ObjectMeta("sha256:" + hex(other), other.length.toLong)))
    val (e2, s2, _) = run(w, () => Right(openFirewall))
    assertEquals(e2, BatchExit.REFUSED, s2.toString)
    assert(s2("detail").str.contains("exists with other bytes"), s2.toString)
    assertEquals(
      s2("provenance")("erRunId").str,
      erRun,
      "the same input and clock: the same ER run"
    )
    assertEquals(w.text(victim), "other bytes\n", "nothing overwritten")
    assert(!w.outputKeys.exists(_.endsWith("/manifest.json")), "the manifest is not written")
    assertEquals(c(s2, "uploadFailures"), 1.0)
    // a rerun into the finished folder: every object Unchanged, exit 0
    val (e3, s3, _) = run(w0, () => Right(openFirewall))
    assertEquals(e3, BatchExit.OK, s3.toString)
    assertEquals(c(s3, "objectsUnchanged"), c(s3, "outputFiles"))
  }

  test(
    "IAM facts: S3 HeadObject/GetObject on the input, PutObject on the ER folder; nothing else"
  ) {
    val w = new World(Some(new AbstainingModel))
    val (exit, _, _) = run(w, () => Right(openFirewall))
    assertEquals(exit, BatchExit.OK)
    val calls = w.calls.toArray.toVector.map(_.toString)
    val inputPrefix = s"curated/hadoop/$Snapshot/$HadoopRun/phase4-jsonl/"
    calls.foreach { call =>
      val allowed =
        (call.startsWith("s3:HeadObject ") || call.startsWith("s3:GetObject ")) &&
          call.contains(" " + inputPrefix) ||
          call.startsWith("s3:PutObject curated/entity-resolution/")
      assert(allowed, s"unexpected port call: $call")
    }
    assert(calls.exists(_.startsWith("s3:PutObject")))
    assert(!calls.exists(_.startsWith("s3:ListBucket")), "the job never lists")
    assert(!calls.exists(c => c.startsWith("dynamodb") || c.startsWith("s3vectors")))
    assert(!calls.exists(_.startsWith("neptune")))
    // the documented list (infra-engineer)
    assertEquals(
      EntityResolutionJob.IamActions.map(_._1),
      Vector(
        "s3:GetObject",
        "s3:PutObject",
        "s3:ListBucket",
        "secretsmanager:GetSecretValue",
        "bedrock:InvokeModel"
      )
    )
  }

  test(
    "the task's family is the job over the bundled firewall loader; the dispatcher allowlist holds"
  ) {
    assert(BatchMain.families.contains(EntityResolutionFamily))
    assert(EntityResolutionFamily.isInstanceOf[EntityResolutionJob])
    assertEquals(BatchMain.families.map(_.name), BatchMain.FamilyNames)
    val log = new CapturingLog
    val w = new World(Some(new AbstainingModel))
    val other = new EntityResolutionJob(() => Right(openFirewall)) {
      override val name = "shell"
    }
    assertEquals(
      BatchMain.run(
        Vector("shell"),
        Map.empty,
        log,
        Access.Stub,
        w.ports,
        familySet = Vector(LoaderFamily, EmbeddingFamily, other)
      ),
      BatchExit.INTERNAL
    )
    assert(!w.built.get)
  }

  // ---- P13B-B6-REPAIR-02: the per-call timeout derived from the model budget (R10-01) ---------

  private val HaikuId = DeployedStubs.HaikuId

  /** A local Anthropic Messages stub (127.0.0.1) that abstains on the candidate it is sent, as
    * `claude-haiku-5-5`, after `delayMs`. Synthetic answers only; no request leaves loopback.
    */
  private def adjudicationStub(delayMs: Long): DeployedStubs.Server =
    new DeployedStubs.Server(r =>
      if (r.path != "/v1/messages") DeployedStubs.Resp(404, "application/json", "{}")
      else {
        if (delayMs > 0) Thread.sleep(delayMs)
        val text = r.json("messages").arr.last("content").arr.map(_("text").str).mkString("\n")
        val ids = "\"leftId\":\"([^\"]+)\",\"rightId\":\"([^\"]+)\"".r
        val (l, rr) =
          ids.findFirstMatchIn(text).map(m => (m.group(1), m.group(2))).getOrElse(("", ""))
        val answer = ujson.write(
          ujson.Obj(
            "schema" -> "adjudication-response/1",
            "verdict" -> "abstain",
            "leftId" -> l,
            "rightId" -> rr,
            "evidence" -> ujson.Arr(),
            "rationale" -> "synthetic stub: no decision"
          )
        )
        DeployedStubs.Resp(
          200,
          "application/json",
          ujson.write(
            ujson.Obj(
              "id" -> "msg_test",
              "type" -> "message",
              "role" -> "assistant",
              "model" -> HaikuId,
              "content" -> ujson.Arr(ujson.Obj("type" -> "text", "text" -> answer)),
              "stop_reason" -> "end_turn",
              "usage" -> ujson.Obj(
                "input_tokens" -> 100,
                "output_tokens" -> 30,
                "cache_creation_input_tokens" -> 0,
                "cache_read_input_tokens" -> 0
              )
            )
          )
        )
      }
    )

  /** The batch configuration with the Anthropic provider aimed at `url` (a local stub). */
  private def anthropicConfig(url: String, requestTimeoutMs: Int, maxRetries: Int) =
    config.copy(
      models = config.models.copy(
        synthesisModel = HaikuId,
        verificationModel = HaikuId,
        llmProvider = ModelsConfig.Anthropic,
        requestTimeoutMs = requestTimeoutMs,
        maxRetries = maxRetries,
        anthropic = AnthropicModelConfig(HaikuId, url)
      ),
      secrets = SecretsConfig(anthropicApiKeySecretId = Some(DeployedStubs.AnthropicSecretId))
    )

  /** The synthetic key, from an in-memory secret reader (never a real value). */
  private val stubSecrets: SecretReader = new SecretReader {
    def read(id: String) =
      if (id == DeployedStubs.AnthropicSecretId) Right(Redacted.of(DeployedStubs.AnthropicKey).get)
      else Left(SecretError.NotFound)
  }

  /** The rag Anthropic client of `cfg` (stub access), logging `model_call` lines to `log`. */
  private def anthropicModel(cfg: ScholarChainConfig)(
      log: LogSink
  ): Either[String, (LanguageModel, () => Unit)] =
    org.scholarchain.rag.clients.ModelClients
      .build(
        cfg,
        stubSecrets,
        org.scholarchain.rag.clients.ClientAccess.Stub(),
        org.scholarchain.services.observe.ModelUsageEvents.sink(log.line)
      )
      .map(mc => (mc.languageModel, () => mc.close()))

  private def modelCalls(log: CapturingLog): Vector[ujson.Value] =
    log.all
      .flatMap(l => scala.util.Try(ujson.read(l)).toOption)
      .filter(_.obj.get("event").exists(_.str == "model_call"))

  test(
    "R10-01: a live adjudication slower than the policy's 10 s but within the derived bound is decided, and its model_call line is logged before the summary"
  ) {
    val stub = adjudicationStub(10500L)
    try {
      val cfg = anthropicConfig(stub.url, requestTimeoutMs = 12000, maxRetries = 0)
      val w = new World(None)
      val (exit, s, log) = run(
        w,
        () => Right(openFirewall),
        Seq("--max-pairs", "1"),
        environment = envOf(cfg),
        gated = w.gatedPorts(anthropicModel(cfg))
      )
      assertEquals(exit, BatchExit.OK, s.toString)
      assertEquals(stub.requests.size, 1, "one HTTP request (budget 1)")
      assertEquals(c(s, "adjudicationProviderCalls"), 1.0)
      assert(!s("counters").obj.contains("llm.LLM_TIMEOUT"), s"timed out: ${s("counters")}")
      assertEquals(c(s, "llm.llmDecided"), 1.0, s.toString)
      val calls = modelCalls(log)
      assertEquals(calls.size, 1, log.all.mkString("\n"))
      assertEquals(calls.head("outcome").str, "OK")
      assertEquals(calls.head("provider").str, "anthropic")
      assertEquals(calls.head("outputTokens").num, 30.0)
      val idxCall = log.all.indexWhere(_.contains("\"model_call\""))
      val idxSummary = log.all.indexWhere(_.contains("\"batch_run\""))
      assert(idxCall >= 0 && idxCall < idxSummary, "the model_call line comes before the summary")
    } finally stub.close()
  }

  test(
    "R10-01: after --max-seconds interrupts the job, no further model call is started (the remaining pairs send nothing)"
  ) {
    // three synthetic pairs, a model that takes 3 s, a 1 s job bound: the first call is in flight
    // when the job is interrupted; the two remaining pairs must not start a call
    val slow = new AbstainingModel(sleepMs = 3000L)
    val (exit, s, _) =
      run(new World(Some(slow)), () => Right(openFirewall), Seq("--max-seconds", "1"))
    assertEquals(exit, BatchExit.TIMEOUT, s.toString)
    Thread.sleep(1500L) // room for any call the job might still start in the background
    assertEquals(slow.calls.get, 1, "only the call in flight at the interrupt was started")
  }

  test(
    "R10-04: llmClient is 'invalid' for a non-local model ID with no descriptor; 'none' only for the local model"
  ) {
    def clientOf(m: LanguageModel): String = {
      val (e, s, _) = run(new World(Some(m)), () => Right(openFirewall))
      assertEquals(e, BatchExit.OK, s.toString)
      s("provenance")("llmClient").str
    }
    assertEquals(clientOf(new AbstainingModel), "invalid", "a live-style ID without a descriptor")
    assertEquals(clientOf(new AbstainingModel(LocalLanguageModel.ModelId)), "none")
    assertEquals(
      clientOf(new AbstainingModel(descriptor = () => throw new IllegalStateException("x"))),
      "invalid"
    )
    assertEquals(
      clientOf(new AbstainingModel(descriptor = () => Some(ClientDescriptor.Invalid))),
      "invalid"
    )
    val good = ClientDescriptor(
      ClientDescriptor.Version,
      "anthropic",
      Some("2026-10-21"),
      Some("low"),
      false,
      "turns/1",
      "hint/1",
      None,
      None,
      None
    )
    assert(ClientDescriptor.valid(good))
    assertEquals(
      ujson.read(clientOf(new AbstainingModel(descriptor = () => Some(good))))("provider").str,
      "anthropic"
    )
  }

  /** The deployed model settings (runtime/main.tf: 16000 tokens, 120000 ms; maxRetries default 2).
    */
  private def deployedConfig(url: String): ScholarChainConfig = {
    val c =
      anthropicConfig(url, requestTimeoutMs = 120000, maxRetries = ModelsConfig.DefaultMaxRetries)
    c.copy(models = c.models.copy(maxOutputTokens = 16000))
  }
  private lazy val deployedModels: ModelsConfig = deployedConfig("http://127.0.0.1:9").models

  test(
    "R10-01: the derived per-call timeout equals the formula; 435000 ms at the deployed settings"
  ) {
    import org.scholarchain.services.er.ErCallTimeout
    assertEquals(deployedModels.maxRetries, 2)
    val b = ok(ErCallTimeout.derive(deployedModels))
    // (1 + maxRetries) x (requestTimeoutMs + 10 s per-request overhead) + one 20 s retry-after
    // wait per retry (the client's largest wait: backoff is at most 8 s) + 5 s margin
    assertEquals(b.callTimeoutMs, 3 * (120000 + 10000) + 2 * 20000 + 5000)
    assertEquals(b.callTimeoutMs, 435000)
    assert(b.callTimeoutMs >= 120000 * (1 + 2) + 2 * 20000, "at least the whole HTTP chain")
    assertEquals(b.requestsPerCall, 3)
    assertEquals(b.retryWaitsMs, 40000L)
    assertEquals(b.minMaxSeconds, 495L, "435 s for one call plus 60 s for the rest of the run")
    assertEquals(ErCallTimeout.RuleVersion, "services-er-call-timeout/1")
    // the general formula over the configuration's range, against rag's RetryPolicy
    for (t <- Vector(1, 12000, 30000, 120000, 600000); r <- 0 to 10) {
      val m = deployedModels.copy(requestTimeoutMs = t, maxRetries = r)
      val p = org.scholarchain.rag.clients.RetryPolicy(r)
      val waits = (1 to r).map(i => math.max(p.maxRetryAfterMs, p.delayBefore(i, None).get)).sum
      assertEquals(
        ok(ErCallTimeout.derive(m)).callTimeoutMs.toLong,
        (1L + r) * (t + 10000L) + waits + 5000L
      )
    }
    // the rule applies to the live providers only; the local provider keeps the policy value
    assert(ErCallTimeout.live(deployedModels))
    assert(ErCallTimeout.live(deployedModels.copy(llmProvider = ModelsConfig.Bedrock)))
    assert(!ErCallTimeout.live(config.models), config.models.llmProvider)
    assert(ErCallTimeout.derive(deployedModels.copy(requestTimeoutMs = 0)).isLeft)
  }

  test(
    "R10-01: a --max-seconds too small for one call is refused (exit 2) before anything is built or called"
  ) {
    val stub = adjudicationStub(0L)
    try {
      val cfg = anthropicConfig(stub.url, requestTimeoutMs = 12000, maxRetries = 0)
      // one call: 1 x (12000 + 10000) + 5000 = 27000 ms; plus 60 s: at least 87 s
      for (seconds <- Vector("1", "86")) {
        val w = new World(Some(new AbstainingModel))
        val (exit, s, log) = run(
          w,
          () => Right(openFirewall),
          Seq("--max-seconds", seconds),
          environment = envOf(cfg),
          gated = w.gatedPorts(anthropicModel(cfg))
        )
        assertEquals(exit, BatchExit.USAGE, s.toString)
        assertEquals(exit.code, 2)
        assert(s("detail").str.contains("--max-seconds must be at least 87"), s.toString)
        assert(s("detail").str.contains("27000 ms"), s.toString)
        assert(!w.built.get, "no client is built")
        assert(w.calls.isEmpty, s"no input is read: ${w.calls}")
        assertEquals(stub.requests.size, 0, "no model request")
        assertEquals(modelCalls(log), Vector.empty)
        assertEquals(s("provenance")("adjudicationCallTimeoutMs").str, "27000")
      }
      // the deployed settings: 494 s is refused, 495 s passes the check
      val deployed = deployedConfig("http://127.0.0.1:9")
      val job = jobOf(() => Right(openFirewall))
      assert(
        job.argumentProblems(deployed, Map("--max-seconds" -> "494")).head.contains("at least 495")
      )
      assertEquals(job.argumentProblems(deployed, Map("--max-seconds" -> "495")), Vector.empty)
      assertEquals(job.argumentProblems(deployed, Map("--max-seconds" -> "3600")), Vector.empty)
      // the local provider: no derived bound, so --max-seconds 1 is not refused by this check
      assertEquals(job.argumentProblems(config, Map("--max-seconds" -> "1")), Vector.empty)
      // 87 s holds one call: the run starts and adjudicates. The simulated clock stands still, so
      // exactly 27000 + 60000 ms are left at each call (review P13B-R11-01: a call starts only
      // with its timeout plus the reserve left; with the wall clock, the milliseconds spent reading
      // the input before the first call would leave less than that at the floor)
      val w = new World(None)
      val (exit, s, _) = run(
        w,
        () => Right(openFirewall),
        Seq("--max-seconds", "87"),
        environment = envOf(cfg),
        gated = w.gatedPorts(anthropicModel(cfg)),
        job = new EntityResolutionJob(() => Right(openFirewall), () => Clock, () => 0L)
      )
      assertEquals(exit, BatchExit.OK, s.toString)
      assert(stub.requests.nonEmpty)
    } finally stub.close()
  }

  test(
    "R10-01: the derived value and its rule are in the summary provenance, the ER manifest and the worst-case counters (deployed settings, 100 calls)"
  ) {
    val stub = adjudicationStub(0L)
    try {
      val cfg = deployedConfig(stub.url)
      val w = new World(None)
      val (exit, s, log) = run(
        w,
        () => Right(openFirewall),
        environment = envOf(cfg),
        gated = w.gatedPorts(anthropicModel(cfg))
      )
      assertEquals(exit, BatchExit.OK, s.toString)
      val p = s("provenance")
      assertEquals(p("adjudicationCallTimeoutMs").str, "435000")
      assertEquals(p("adjudicationCallTimeoutRule").str, "services-er-call-timeout/1")
      assertEquals(p("ruleVersion").str, "services-er-adjudicator/4")
      assertEquals(p("jobVersion").str, EntityResolutionJob.Version)
      assert(
        p("adjudicator").str.contains("callTimeoutMs=435000;services-er-call-timeout/1"),
        p.toString
      )
      assertEquals(c(s, "adjudicationCallTimeoutMs"), 435000.0)
      assertEquals(c(s, "adjudicationCallBudget"), 100.0)
      assertEquals(c(s, "adjudicationRequestsPerCall"), 3.0)
      assertEquals(c(s, "adjudicationMaxOutputTokensPerRequest"), 2048.0)
      assertEquals(c(s, "adjudicationWorstCaseRequests"), 300.0)
      assertEquals(c(s, "adjudicationWorstCaseOutputTokens"), 614400.0)
      // every started call was logged before the summary (one model_call line per HTTP request)
      assertEquals(c(s, "adjudicationModelCallsStarted"), stub.requests.size.toDouble)
      assertEquals(modelCalls(log).size, stub.requests.size)
      assertEquals(c(s, "adjudicationCallsNotStarted"), 0.0)
      // the ER manifest names the derived value through the adjudicator descriptor
      val prefix = s"curated/entity-resolution/$Snapshot/${p("erRunId").str}/"
      val m = ujson.read(w.text(prefix + "manifest.json"))
      assert(
        m("llm")("provider").str.contains("callTimeoutMs=435000;services-er-call-timeout/1"),
        m("llm").toString
      )
      assert(m("llm")("descriptor").str.contains("callTimeoutMs=435000"), m("llm").toString)
    } finally stub.close()
  }

  test(
    "R10-01: no call is started when less job time is left than one call's derived timeout"
  ) {
    // a fake monotonic clock: each model call moves it past the point where one more 435 s call
    // would still fit into --max-seconds 3600
    val now = new java.util.concurrent.atomic.AtomicLong(0L)
    val inner = new AbstainingModel
    val advancing = new LanguageModel {
      val modelId: String = inner.modelId
      def complete(r: ModelRequest) = {
        now.addAndGet((3600L - 435L + 1L) * 1000000000L)
        inner.complete(r)
      }
    }
    val job = new EntityResolutionJob(() => Right(openFirewall), () => Clock, () => now.get)
    val (exit, s, _) = run(
      new World(Some(advancing)),
      () => Right(openFirewall),
      environment = envOf(deployedConfig("http://127.0.0.1:9")),
      job = job
    )
    assertEquals(exit, BatchExit.OK, s.toString)
    assertEquals(inner.calls.get, 1, "only the first call fits")
    assertEquals(c(s, "adjudicationModelCallsStarted"), 1.0)
    assertEquals(c(s, "adjudicationCallsNotStarted"), 2.0)
    assertEquals(c(s, "llm.LLM_UNAVAILABLE"), 2.0)
    assertEquals(c(s, "RESEARCHER_IDENTITY.accepted"), 0.0)
  }

  test(
    "R11-01: a call starts only when one call's derived timeout plus ReserveMs is left (simulated clock, boundary)"
  ) {
    // deployed settings: one call may take 435000 ms; with the 60000 ms reserve a call needs
    // 495000 ms of job time left. --max-seconds 495 (the smallest accepted value) puts the deadline
    // 495000 ms after the job's start; the simulated clock reads 0 at the start, then `atMs`.
    import org.scholarchain.services.er.ErCallTimeout
    val cfg = deployedConfig("http://127.0.0.1:9")
    val budget = ErCallTimeout.derive(cfg.models).toOption.get
    val needMs = budget.callTimeoutMs.toLong + ErCallTimeout.ReserveMs
    assertEquals(needMs, 495000L)
    def runWithLeft(leftMs: Long): (Int, ujson.Value) = {
      val started = new AtomicBoolean(false)
      val atNanos = (495000L - leftMs) * 1000000L
      val nanos = () => if (started.getAndSet(true)) atNanos else 0L
      val model = new AbstainingModel
      val job = new EntityResolutionJob(() => Right(openFirewall), () => Clock, nanos)
      val (exit, s, _) = run(
        new World(Some(model)),
        () => Right(openFirewall),
        extra = Seq("--max-seconds", "495"),
        environment = envOf(cfg),
        job = job
      )
      assertEquals(exit, BatchExit.OK, s.toString)
      (model.calls.get, s)
    }
    // one millisecond short: no call is started, every pair stays LLM_UNAVAILABLE (not started)
    val (shortCalls, short) = runWithLeft(needMs - 1L)
    assertEquals(shortCalls, 0, "callTimeoutMs + ReserveMs - 1 left: no call is started")
    assertEquals(c(short, "adjudicationModelCallsStarted"), 0.0)
    assertEquals(c(short, "adjudicationCallsNotStarted"), 3.0)
    assertEquals(c(short, "llm.LLM_UNAVAILABLE"), 3.0)
    assertEquals(short("provenance")("jobVersion").str, EntityResolutionJob.Version)
    // exactly enough: the call starts
    val (exactCalls, exact) = runWithLeft(needMs)
    assertEquals(exactCalls, 3, "callTimeoutMs + ReserveMs left: the call starts")
    assertEquals(c(exact, "adjudicationModelCallsStarted"), 3.0)
    assertEquals(c(exact, "adjudicationCallsNotStarted"), 0.0)
  }
}
