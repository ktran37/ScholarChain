package org.scholarchain.rag.runtime

import java.nio.charset.StandardCharsets
import java.time.Instant

import scala.collection.mutable

import org.scholarchain.core.*
import org.scholarchain.core.config.*
import org.scholarchain.rag.{Fixtures, TestLoad}
import org.scholarchain.rag.embedding.{EmbeddingModels, LocalHashEmbedder, TemplateRenderer}
import org.scholarchain.rag.llm.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{TableNames, TableSchema, Tables}

/** An in-memory property graph that answers ONLY the fixed `GraphTemplates` (matched by exact text)
  * with the openCypher semantics each template states. Any other query text is refused, so a test
  * that passes proves that only template text reached the port. Every query is recorded.
  */
final class TemplateGraph extends GraphQuery {

  final case class Node(id: String, label: String, props: Map[String, GraphValue])
  final case class Rel(
      id: String,
      from: String,
      to: String,
      tpe: String,
      props: Map[String, GraphValue]
  )

  val nodes = mutable.LinkedHashMap.empty[String, Node]
  val rels = mutable.ArrayBuffer.empty[Rel]
  val queries = mutable.ArrayBuffer.empty[ParameterizedQuery]

  /** Milliseconds every call sleeps (for timeout tests). */
  @volatile var delayMs: Long = 0L

  def addNode(id: String, label: String, props: (String, GraphValue)*): Unit =
    nodes(id) = Node(id, label, props.toMap)

  def addRel(
      id: String,
      from: String,
      to: String,
      tpe: String,
      props: (String, GraphValue)*
  ): Unit =
    rels += Rel(id, from, to, tpe, props.toMap)

  private def s(v: String) = GraphValue.GString(v)
  private def strList(p: Map[String, GraphValue], k: String): Vector[String] = p(k) match {
    case GraphValue.GList(vs) => vs.collect { case GraphValue.GString(x) => x }
    case _                    => Vector.empty
  }
  private def str(p: Map[String, GraphValue], k: String): String = p(k) match {
    case GraphValue.GString(x) => x
    case _                     => ""
  }
  private def lng(p: Map[String, GraphValue], k: String): Long = p.get(k) match {
    case Some(GraphValue.GLong(n)) => n
    case _                         => Long.MinValue
  }
  private def prop(n: Map[String, GraphValue], k: String): GraphValue =
    n.getOrElse(k, GraphValue.GNull)

  private def researcherRow(n: Node): Map[String, GraphValue] =
    Map(
      "researcherId" -> s(n.id),
      "displayName" -> prop(n.props, "displayName"),
      "normalizedName" -> prop(n.props, "normalizedName"),
      "identityConfidence" -> prop(n.props, "identityConfidence"),
      "resolutionPolicyVersion" -> prop(n.props, "resolutionPolicyVersion"),
      "runId" -> prop(n.props, "runId")
    )

  private def researchers = nodes.values.filter(_.label == "Researcher").toVector

  private def coauthored = rels.filter(_.tpe == "COAUTHORED_WITH").toVector

  /** (a, b, rel) for every orientation of every COAUTHORED_WITH edge. */
  private def both: Vector[(String, String, Rel)] =
    coauthored.flatMap(r => Vector((r.from, r.to, r), (r.to, r.from, r)))

  /** The run of the HAS_TOPIC edge from a work to a topic. */
  private def topicRun(work: String, topic: String): GraphValue =
    rels
      .find(r => r.tpe == "HAS_TOPIC" && r.from == work && r.to == topic)
      .map(r => prop(r.props, "runId"))
      .getOrElse(GraphValue.GNull)

  private def name(id: String) =
    nodes.get(id).map(n => prop(n.props, "displayName")).getOrElse(GraphValue.GNull)

  private def eval(
      t: GraphTemplate,
      p: Map[String, GraphValue]
  ): Vector[Map[String, GraphValue]] = {
    import GraphTemplates.*
    val rows: Vector[(Seq[String], Map[String, GraphValue])] = t match {
      case ResearcherById =>
        val ids = strList(p, "researcherIds").toSet
        researchers.filter(n => ids(n.id)).map(n => (Seq(n.id), researcherRow(n)))
      case ResearchersByName =>
        val exact = str(p, "normalizedName"); val suffix = str(p, "surnameSuffix")
        researchers
          .filter { n =>
            val v = n.props
              .get("normalizedName")
              .collect { case GraphValue.GString(x) => x }
              .getOrElse("")
            v == exact || v.endsWith(suffix)
          }
          .map(n => (Seq(n.id), researcherRow(n)))
      case ResearcherAffiliations =>
        val ids = strList(p, "researcherIds").toSet
        rels.toVector.filter(r => r.tpe == "AFFILIATED_WITH" && ids(r.from)).flatMap { r =>
          nodes.get(r.to).filter(_.label == "Institution").map { i =>
            (
              Seq(r.from, i.id),
              Map(
                "researcherId" -> s(r.from),
                "institutionId" -> s(i.id),
                "institutionName" -> prop(i.props, "name"),
                "lastKnown" -> prop(r.props, "lastKnown"),
                "firstYear" -> prop(r.props, "firstYear"),
                "lastYear" -> prop(r.props, "lastYear"),
                "runId" -> prop(r.props, "runId")
              )
            )
          }
        }
      case CoauthorContext =>
        val ids = strList(p, "researcherIds").toSet
        both.filter((a, _, _) => ids(a)).groupBy((a, b, _) => (a, b)).toVector.map {
          case ((a, b), es) =>
            val sum = es.map((_, _, r) => lng(r.props, "jointPublicationCount")).sum
            (
              Seq(a, f"${Long.MaxValue - sum}%020d", b),
              Map(
                "fromId" -> s(a),
                "toId" -> s(b),
                "toName" -> name(b),
                "jointPublicationCount" -> GraphValue.GLong(sum),
                "runIds" -> GraphValue.GList(
                  es.map((_, _, r) => prop(r.props, "runId")).distinct.collect {
                    case v: GraphValue.GString => v
                  }
                )
              )
            )
        }
      case CoauthorEdges =>
        val ids = strList(p, "researcherIds").toSet; val w = str(p, "windowLabel")
        both.filter((a, _, r) => ids(a) && r.props.get("windowLabel").contains(s(w))).map {
          (a, b, r) =>
            val n = lng(r.props, "jointPublicationCount")
            (
              Seq(a, f"${Long.MaxValue - n}%020d", b),
              Map(
                "fromId" -> s(a),
                "toId" -> s(b),
                "toName" -> name(b),
                "edgeId" -> s(r.id),
                "jointPublicationCount" -> GraphValue.GLong(n),
                "firstYear" -> prop(r.props, "firstCollaborationYear"),
                "lastYear" -> prop(r.props, "lastCollaborationYear"),
                "runId" -> prop(r.props, "runId")
              )
            )
        }
      case WorksByIds =>
        val ids = strList(p, "workIds").toSet
        nodes.values.toVector.filter(n => n.label == "Work" && ids(n.id)).map { n =>
          (
            Seq(n.id),
            Map(
              "workId" -> s(n.id),
              "title" -> prop(n.props, "title"),
              "year" -> prop(n.props, "year"),
              "authorCount" -> prop(n.props, "authorCount"),
              "runId" -> prop(n.props, "runId")
            )
          )
        }
      case WindowResearchers =>
        val lo = lng(p, "startYear"); val hi = lng(p, "endYear")
        rels.toVector
          .filter(r => r.tpe == "AUTHORED" && { val y = lng(r.props, "year"); y >= lo && y <= hi })
          .map(r => (r.from, prop(r.props, "runId")))
          .distinct
          .map((id, run) => (Seq(id, run.toString), Map("researcherId" -> s(id), "runId" -> run)))
      case TopicResearchers =>
        val lo = lng(p, "startYear"); val hi = lng(p, "endYear"); val term = str(p, "topic")
        val topicOf = rels.toVector.filter(_.tpe == "HAS_TOPIC").groupMap(_.from)(_.to)
        rels.toVector
          .filter(r => r.tpe == "AUTHORED" && { val y = lng(r.props, "year"); y >= lo && y <= hi })
          .flatMap(r =>
            topicOf
              .getOrElse(r.to, Vector.empty)
              .flatMap(nodes.get)
              .filter(t => str(t.props, "normalizedLabel").contains(term))
              .map(t => (r.from, t, prop(r.props, "runId"), topicRun(r.to, t.id)))
          )
          .distinct
          .map((rid, t, run, trun) =>
            (
              Seq(rid, t.id, run.toString, trun.toString),
              Map(
                "researcherId" -> s(rid),
                "topicId" -> s(t.id),
                "topicLabel" -> prop(t.props, "label"),
                "runId" -> run,
                "topicRunId" -> trun
              )
            )
          )
      case InstitutionResearchers =>
        val term = str(p, "institution")
        rels.toVector
          .filter(_.tpe == "AFFILIATED_WITH")
          .flatMap(r =>
            nodes
              .get(r.to)
              .filter(i => str(i.props, "normalizedName").contains(term))
              .map(i => (r, i))
          )
          .map((r, i) =>
            (
              Seq(r.from, i.id, f"${lng(r.props, "firstYear")}%020d", r.id),
              Map(
                "researcherId" -> s(r.from),
                "institutionId" -> s(i.id),
                "institutionName" -> prop(i.props, "name"),
                "firstYear" -> prop(r.props, "firstYear"),
                "lastYear" -> prop(r.props, "lastYear"),
                "runId" -> prop(r.props, "runId")
              )
            )
          )
          .distinctBy(_._2)
      case _ => Vector.empty
    }
    val limit =
      p.get("limit").collect { case GraphValue.GLong(n) => n.toInt }.getOrElse(Int.MaxValue)
    rows.sortBy(_._1.mkString("\u0000")).map(_._2).take(limit)
  }

  def run(q: ParameterizedQuery): Either[StorageError, Vector[Map[String, GraphValue]]] = {
    queries += q
    if (delayMs > 0) Thread.sleep(delayMs)
    GraphTemplates.byText(q.text) match {
      case None    => Left(StorageError.Invalid("not a rag template"))
      case Some(t) => Right(eval(t, q.parameters).take(q.maxRows))
    }
  }
}

/** An in-memory `KeyValueStore` with the storageApi semantics (conditional puts, strongly
  * consistent reads, BatchGetItem at most 100 keys, Query by partition and sort-key prefix in sort
  * order). Faults can be injected.
  */
final class MemoryKeyValueStore(names: TableNames) extends KeyValueStore {

  private val schemas: Map[String, TableSchema] =
    Tables.all.flatMap(t => names.of(t).toOption.map(_ -> t)).toMap
  val tables = mutable.Map.empty[String, mutable.TreeMap[(String, String), Item]]

  /** Keys answered as `unprocessed` once, then normally. */
  var unprocessedOnce: Int = 0
  var puts: Int = 0

  private def keyText(v: AttributeValue): String = v match {
    case AttributeValue.S(x) => x
    case AttributeValue.N(x) => x
    case other               => other.toString
  }

  private def key(table: String, item: Item): Either[StorageError, (String, String)] =
    schemas
      .get(table)
      .toRight(StorageError.NotFound(table))
      .flatMap(t => ItemKey.of(t, item))
      .map(k => (keyText(k.partition._2), k.sort.map(x => keyText(x._2)).getOrElse("")))

  private def keyOf(k: ItemKey) =
    (keyText(k.partition._2), k.sort.map(x => keyText(x._2)).getOrElse(""))

  def put(
      table: String,
      item: Item,
      condition: PutCondition
  ): Either[StorageError, ItemPutOutcome] =
    key(table, item).flatMap { k =>
      puts += 1
      val t = tables.getOrElseUpdate(table, mutable.TreeMap.empty)
      (condition, t.get(k)) match {
        case (_, None) => t(k) = item; Right(ItemPutOutcome.Created)
        case (PutCondition.IfAbsentOrEqual(h), Some(old)) if old.string(h) == item.string(h) =>
          Right(ItemPutOutcome.Unchanged)
        case (PutCondition.IfVersion(a, e), Some(old)) if old.long(a).contains(e) =>
          t(k) = item; Right(ItemPutOutcome.Replaced)
        case _ => Left(StorageError.ConditionFailed(table, "exists"))
      }
    }

  def get(table: String, k: ItemKey): Either[StorageError, Option[Item]] =
    Right(tables.get(table).flatMap(_.get(keyOf(k))))

  def batchGet(table: String, keys: Vector[ItemKey]): Either[StorageError, BatchGetResult] =
    if (keys.size > ServiceLimits.DynamoBatchGetKeys)
      Left(StorageError.LimitExceeded("DynamoBatchGetKeys", table))
    else {
      val (later, now) = keys.splitAt(math.min(unprocessedOnce, keys.size))
      unprocessedOnce = math.max(0, unprocessedOnce - later.size)
      Right(BatchGetResult(now.flatMap(k => tables.get(table).flatMap(_.get(keyOf(k)))), later))
    }

  def batchPut(table: String, items: Vector[Item]): Either[StorageError, BatchPutResult] = {
    items.foreach(i =>
      key(table, i).foreach(k => tables.getOrElseUpdate(table, mutable.TreeMap.empty)(k) = i)
    )
    Right(BatchPutResult(Vector.empty))
  }

  def query(
      table: String,
      partition: (String, AttributeValue),
      sortPrefix: Option[String],
      limit: Int,
      startAfter: Option[ItemKey]
  ): Either[StorageError, QueryPage] = {
    val p = keyText(partition._2)
    val all = tables.get(table).toVector.flatMap(_.toVector).collect {
      case ((pk, sk), i) if pk == p && sortPrefix.forall(sk.startsWith) => i
    }
    Right(QueryPage(all.take(limit), None))
  }

  /** Stores one loader item the way the storage loader does. */
  def loader(
      entry: String,
      partition: String,
      runKey: String,
      line: String,
      runId: String,
      hash: Option[String] = None
  ): Unit = {
    val t = Tables.loaderTable(entry).get
    val physical = names.of(t).toOption.get
    // the loader labels an item with its line's own version (a v1 line stays v1 after the table's
    // current version moved to v2; P11-REPAIR-11 / P11-REPAIR-13); a line that is not a record
    // (fault tests) keeps the table's current version
    val version = scala.util
      .Try(ujson.read(line)("provenance")("schemaVersion").str)
      .toOption
      .getOrElse(t.recordSchemaVersion.getOrElse(""))
    tables.getOrElseUpdate(physical, mutable.TreeMap.empty)((partition, runKey)) = Item(
      Map(
        t.partitionKey.name -> AttributeValue.S(partition),
        Tables.RunKey -> AttributeValue.S(runKey),
        Tables.Record -> AttributeValue.S(line),
        Tables.ContentHash -> AttributeValue.S(hash.getOrElse(Hashing.textHash(line))),
        Tables.SchemaVersionAttr -> AttributeValue.S(version),
        Tables.RunIdAttr -> AttributeValue.S(runId)
      )
    )
  }

  def activate(runId: String, sourceVersion: String): Unit = {
    val physical = names.of(Tables.ArtifactRegistry).toOption.get
    tables.getOrElseUpdate(physical, mutable.TreeMap.empty)(
      (Tables.ActiveType, Tables.ActiveSparkRun)
    ) = Item(
      Map(
        "artifactType" -> AttributeValue.S(Tables.ActiveType),
        "artifactId" -> AttributeValue.S(Tables.ActiveSparkRun),
        Tables.RunIdAttr -> AttributeValue.S(runId),
        Tables.SourceVersionAttr -> AttributeValue.S(sourceVersion),
        Tables.Version -> AttributeValue.num(1)
      )
    )
  }

  def items(logical: TableSchema): Vector[Item] =
    names.of(logical).toOption.flatMap(tables.get).toVector.flatMap(_.values)
}

/** A model that answers from a script, one entry per call (the last repeats); for malformed-output,
  * retry and prompt-injection tests. Planner calls can be delegated to the local model.
  */
final class ScriptedModel(
    script: Vector[ModelRequest => Either[ModelError, String]],
    val modelId: String = LocalLanguageModel.ModelId
) extends LanguageModel {
  val requests = mutable.ArrayBuffer.empty[ModelRequest]
  def complete(request: ModelRequest): Either[ModelError, ModelResponse] = {
    requests += request
    val f = script(math.min(requests.size - 1, script.size - 1))
    f(request).map(ModelResponse(modelId, _, None))
  }
}

object ScriptedModel {
  private val local = new LocalLanguageModel

  /** The local model's answer. */
  val Local: ModelRequest => Either[ModelError, String] = r => local.complete(r).map(_.outputJson)

  /** Plans with the local model, then answers every synthesis call with `synthesis`. */
  def synthesis(synthesis: ModelRequest => Either[ModelError, String]*): ScriptedModel = {
    val steps = synthesis.toVector
    var n = 0
    new ScriptedModel(
      Vector(r =>
        if (r.task == ModelTask.PLAN_QUERY) Local(r)
        else { val f = steps(math.min(n, steps.size - 1)); n += 1; f(r) }
      )
    )
  }
}

/** The configuration, settings and the vendored Phase 7 sample loaded into the fakes. */
object RuntimeFixtures {

  val Run: String = Fixtures.Run
  val Snapshot: String = Fixtures.Snapshot
  val W1: TimeWindow = TimeWindow(1960, 1995)
  val W2: TimeWindow = TimeWindow(1996, 2009)
  val W3: TimeWindow = TimeWindow(2010, 2029)

  val dynamo: DynamoDbConfig = {
    val names = DynamoDbConfig.Tables.map((_, logical) => "sc-" + logical.toLowerCase)
    DynamoDbConfig(
      names(0),
      names(1),
      names(2),
      names(3),
      names(4),
      names(5),
      names(6),
      names(7),
      names(8),
      names(9),
      names(10),
      names(11),
      names(12),
      names(13),
      names(14),
      names(15)
    )
  }

  def config(dimension: Int = 256): ScholarChainConfig =
    ScholarChainConfig(
      "config-v1",
      ApplicationConfig("test", "us-east-1", "123456789012"),
      StorageConfig("t-raw", "t-curated", "t-graph", "t-rag"),
      NeptuneConfig("neptune.example.internal", 8182, 5000),
      S3VectorsConfig(
        "t-vectors",
        S3VectorsIndexes(
          "researcher-profile-v1",
          "collaboration-community-v1",
          "paper-abstract-v1",
          "collaboration-path-v1",
          "topic-institution-summary-v1"
        ),
        Some(dimension),
        Some("cosine")
      ),
      EntityResolutionConfig("researcher-identity-policy/2", 0.9, 0.2, 0.4, 0.8, 64),
      GraphConfig("coauthor-v1", Vector(W1, W2, W3)),
      BridgeConfig("sampled-brandes/1", 64, 10, 42L),
      RetrievalConfig(100, 30, 12000, "fusion-v1"),
      ModelsConfig(
        EmbeddingModels.LocalHashId,
        LocalLanguageModel.ModelId,
        LocalLanguageModel.ModelId
      ),
      OperationsConfig(10000, 2, 4),
      SecretsConfig(),
      Some(dynamo)
    )

  def settings(limits: RagLimits = RagLimits(), dimension: Int = 256): RagSettings =
    RagSettings.from(config(dimension), limits).fold(e => sys.error(e), identity)

  def resource(path: String): String = {
    val in = getClass.getResourceAsStream(path)
    try new String(in.readAllBytes(), StandardCharsets.UTF_8)
    finally in.close()
  }

  def lines(table: String): Vector[String] =
    resource(s"/fixtures/p7-wo-02b/jsonl/$table/part-00000.jsonl")
      .split("\n")
      .toVector
      .filter(_.trim.nonEmpty)

  def csv(layout: String): Vector[Map[String, String]] = {
    val rows = NeptuneCsv
      .parse(resource(s"/fixtures/p7-wo-02b/neptune/$layout/part-00000.csv"))
      .fold(v => sys.error(v.toString), identity)
    val cols = rows.head.map(h => if (h.startsWith(":")) h else h.takeWhile(_ != ':'))
    rows.tail.filter(_.size == cols.size).map(r => cols.zip(r).toMap)
  }

  private def typed(v: String, tpe: String): GraphValue =
    if (v.isEmpty) GraphValue.GNull
    else
      tpe match {
        case "Int" | "Long" => v.toLongOption.map(GraphValue.GLong(_)).getOrElse(GraphValue.GNull)
        case "Double" => v.toDoubleOption.map(GraphValue.GDouble(_)).getOrElse(GraphValue.GNull)
        case "Bool"   => GraphValue.GBool(v == "true")
        case _        => GraphValue.GString(v)
      }

  /** Rows of a layout with typed property values (the `name:Type` header). */
  def typedCsv(layout: String): Vector[(Map[String, String], Map[String, GraphValue])] = {
    val rows = NeptuneCsv
      .parse(resource(s"/fixtures/p7-wo-02b/neptune/$layout/part-00000.csv"))
      .fold(v => sys.error(v.toString), identity)
    val header = rows.head
    rows.tail.filter(_.size == header.size).map { r =>
      val sys0 = header.zip(r).filter(_._1.startsWith(":")).toMap
      val props = header
        .zip(r)
        .filterNot(_._1.startsWith(":"))
        .map { (h, v) =>
          val (n, t) = h.span(_ != ':'); n -> typed(v, t.drop(1))
        }
        .toMap
      (sys0, props)
    }
  }

  /** The Phase 7 sample graph (5 node layouts, 4 relationship layouts used by the templates). */
  def sampleGraph(): TemplateGraph = {
    val g = new TemplateGraph
    Vector("Researcher", "Work", "Institution", "Topic").foreach { l =>
      typedCsv(l).foreach((sy, props) => g.addNode(sy(":ID"), l, props.toSeq*))
    }
    Vector("COAUTHORED_WITH", "AUTHORED", "AFFILIATED_WITH", "HAS_TOPIC").foreach { l =>
      typedCsv(l).foreach((sy, props) =>
        g.addRel(sy(":ID"), sy(":START_ID"), sy(":END_ID"), l, props.toSeq*)
      )
    }
    g
  }

  private def window(o: ujson.Value): String =
    s"${o("window")("startYear").num.toInt}-${o("window")("endYear").num.toInt}"

  /** The run-scoped DynamoDB items of the sample (keys as `LoaderItems` derives them). */
  def sampleStore(names: TableNames, activate: Boolean = true): MemoryKeyValueStore = {
    val kv = new MemoryKeyValueStore(names)
    def load(entry: String)(key: ujson.Value => (String, String)): Unit =
      lines(entry).foreach { l =>
        val (pk, rk) = key(ujson.read(l))
        kv.loader(entry, pk, rk, l, Run)
      }
    load("researcher-metrics")(o =>
      (
        o("researcherId").str,
        s"$Run#${o("windowStartYear").num.toInt}-${o("windowEndYear").num.toInt}"
      )
    )
    load("researcher-resolution")(o => (o("researcherId").str, Run))
    Vector("component-membership", "community-membership", "bridges", "coreness").foreach(e =>
      load(e)(o => (o("researcherId").str, s"$Run#${window(o)}"))
    )
    load("path-evidence")(o => (o("pathId").str, Run))
    load("edge-support")(o => (o("edgeId").str, s"$Run#${o("workId").str}"))
    if (activate) kv.activate(Run, Snapshot)
    kv
  }

  /** The semantic ports over the vendored summaries, loaded as the storage loader does. */
  def sampleSemantic(
      dimension: Int = 256,
      summaries: Vector[SemanticSummary] = Fixtures.realSample
  ): (SemanticPorts, TestLoad) = {
    val embedder = LocalHashEmbedder.of(dimension).toOption.get
    val load = new TestLoad(embedder, TemplateRenderer)
    load.load(summaries)
    (
      SemanticPorts(
        load.index,
        load.objects,
        embedder,
        EmbeddingModels.localHash(dimension).toOption.get
      ),
      load
    )
  }

  final class Clock(start: Instant) {
    private var ms = start.toEpochMilli
    def now(): Instant = { ms += 1; Instant.ofEpochMilli(ms) }
  }

  /** A workflow over the sample (graph, store, vectors) with the local model. */
  final case class Sample(
      graph: TemplateGraph,
      store: MemoryKeyValueStore,
      semantic: Option[SemanticPorts],
      settings: RagSettings
  ) {
    def workflow(model: LanguageModel = new LocalLanguageModel): CollaborationWorkflow = {
      val clock = new Clock(Instant.parse("2026-11-14T12:00:00Z"))
      var t = 0L
      new CollaborationWorkflow(
        RagPorts(graph, store, model, semantic),
        settings,
        () => clock.now(),
        () => { t += 1000000L; t }
      )
    }
    def ask(question: String, model: LanguageModel = new LocalLanguageModel): RagOutcome =
      workflow(model).answer(RagRequest("session-1", question))
  }

  lazy val sharedSemantic: (SemanticPorts, TestLoad) = sampleSemantic()

  def sample(
      limits: RagLimits = RagLimits(),
      withSemantic: Boolean = true,
      activate: Boolean = true
  ): Sample = {
    val s = settings(limits)
    Sample(
      sampleGraph(),
      sampleStore(s.tables, activate),
      Option.when(withSemantic)(sharedSemantic._1),
      s
    )
  }

  /** Researcher node rows of the sample: ID to (display name, normalized name). */
  lazy val researcherNames: Map[String, (String, String)] =
    csv("Researcher").map(r => r(":ID") -> (r("displayName"), r("normalizedName"))).toMap
}
