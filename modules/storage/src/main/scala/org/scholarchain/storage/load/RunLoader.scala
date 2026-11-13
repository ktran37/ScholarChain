package org.scholarchain.storage.load

import java.nio.charset.StandardCharsets

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.{
  S3Layout,
  TableSchema,
  Tables,
  VectorIndexSpec,
  VectorIndexes
}

/** The four ports a load writes through. */
final case class LoadPorts(
    objects: ObjectStore,
    tables: KeyValueStore,
    graph: GraphBulkLoader,
    vectors: VectorIndex
)

/** Inputs a run does not carry itself.
  *
  * @param embedder
  *   embeddings (`storageApi` port, implemented by rag); without one the S3_VECTORS entry is
  *   DEFERRED
  * @param enrichmentSource
  *   the folder Hadoop wrote its enrichment export to; when given, the export is verified and
  *   copied into the curated prefix; when absent, an existing curated copy must already verify
  * @param renderer
  *   Phase 8 embedding documents (`storageApi` port, implemented by rag); when given, each vector
  *   embeds the rendered text and `textRef` names a `SemanticContextDocument`; when absent, each
  *   vector embeds the summary's own `renderedText` and `textRef` names the summary line (the Phase
  *   7 behaviour)
  */
final case class LoadInputs(
    embedder: Option[Embedder] = None,
    enrichmentSource: Option[ObjectKey] = None,
    renderer: Option[DocumentRenderer] = None
)

/** Loads one Spark run from its `_load-manifest.json` into Neptune (through staged bulk-load
  * requests), DynamoDB and S3 Vectors, through the ports only.
  *
  * Order:
  *   1. settings and both manifests (`ManifestReader`); a run with invariant failures is refused;
  *   2. the RunLedger: a run already COMPLETED with the same manifest writes no load data; its
  *      report and ArtifactRegistry record are checked to exist (`ALREADY_LOADED`, then activated
  *      as in step 9 if the pointer lags) or found missing (`UNREGISTERED`, never activated);
  *   3. the "Latest run wins" guard: a run not newer than the graph high-water mark (the newest run
  *      that started writing the graph; `GraphWriter`, `RunOrder`) is refused, nothing written;
  *   4. selection by target AND format: NEPTUNE + CSV, DYNAMODB + JSON_LINES, S3_VECTORS +
  *      JSON_LINES; everything else (PARQUET, S3 copies) is NOT_SELECTED;
  *   5. validation of everything before any write: explicit part-file lists and content hashes
  *      (`RunFiles`), the core CSV file check per file, `:ID` unique across part files and layouts,
  *      endpoints, COAUTHORED_WITH evidence against `edge-support`, DynamoDB keys equal to the
  *      Neptune IDs (AFFILIATED_WITH = `affiliation-edges`, HAS_TOPIC = `work-topic-links`, both
  *      sides present or neither), the AFFILIATED_WITH checks (Spark's Work-position invariant
  *      recorded, the AUTHORED re-check, curated enrichment), vector index definitions against the
  *      live indexes. A failed run check refuses the run with nothing written; a failed
  *      AFFILIATED_WITH check withholds the AFFILIATED_WITH table and the `affiliation-edges` items
  *      only. Then the content check (repair 05, defect D1, review round 13): a pass whose CSV or
  *      JSON-lines entry hashes (`RunContent`) differ from those an earlier pass of the same run ID
  *      bound is refused (`RUN_CONTENT_CHANGED`), nothing written to Neptune, DynamoDB or S3
  *      Vectors;
  *   6. the RunLedger lease (`RunLedger.acquire`); held elsewhere, the load stops with nothing
  *      written; then, before any data write, the content binding: the RunLedger `content` step
  *      created once and never changed (another hash: the lease is released PARTIAL);
  *   7. writes, each idempotent and each phase after a lease renewal: curated enrichment copy; then
  *      the graph-writer lease, which also moves the high-water mark to this run before any graph
  *      write (refused or busy: nothing more is written and the run step is PARTIAL); Neptune
  *      staging and requests (one per kind and staged set, relationships after nodes) with their
  *      status confirmed, both leases renewed before each submit and each status poll; the
  *      graph-writer lease released; DynamoDB items; embeddings (only now, and not at all when the
  *      vector step is already COMPLETED), semantic-context text and vectors, in RunLedger-tracked
  *      batches that a resumed load skips once COMPLETED, with stored embeddings reused
  *      (`VectorBatches`, `EmbeddingCache`, P8-WO-01); rejected-record files;
  *   8. only when every selected entry is LOADED or ALREADY_LOADED and every Neptune load is
  *      COMPLETED: the load report and its ArtifactRegistry record, then the run step COMPLETED;
  *      otherwise the run step PARTIAL. Either way the lease is released;
  *   9. after COMPLETED only: the active-run pointer (`ActiveRun`, human decision "Loader on
  *      completion"), reported in `LoadReport.activation`.
  *
  * Every RunLedger and ArtifactRegistry call is retried on transient errors (round 11 N5).
  */
final class RunLoader(ports: LoadPorts, settings: LoadSettings, sleeper: Sleeper) {

  private type R[A] = Either[LoadRefusal, A]

  private def traverse[A, B](xs: Vector[A])(f: A => R[B]): R[Vector[B]] =
    xs.foldLeft[R[Vector[B]]](Right(Vector.empty))((acc, x) => acc.flatMap(bs => f(x).map(bs :+ _)))

  private def keyOf(e: LoadEntry) = (e.target, e.name, e.format, e.window)

  private def base(e: LoadEntry, status: EntryStatus, detail: String = ""): EntryReport =
    EntryReport(
      e.target.toString,
      e.name,
      e.format.toString,
      e.schemaVersion,
      status,
      inputPaths = e.paths,
      records = e.recordCount,
      detail = detail
    )

  private def report(
      runId: String,
      status: RunStatus,
      m: Option[RunManifests],
      entries: Vector[EntryReport],
      loadIds: Vector[String],
      rejections: Vector[String],
      refusal: Option[String],
      attempt: Long
  ): LoadReport =
    LoadReport(
      runId,
      status,
      m.map(_.load.provenance.sourceDataset.id).getOrElse(""),
      m.map(_.load.provenance.sourceVersion).getOrElse(""),
      m.map(_.loadKey.uri).getOrElse(""),
      m.map(_.loadSha256).getOrElse(""),
      m.map(_.runSha256).getOrElse(""),
      LoaderRuleVersion,
      attempt,
      entries,
      loadIds,
      rejections,
      refusal
    )

  private def refused(runId: String, m: Option[RunManifests], r: LoadRefusal, attempt: Long) =
    report(
      runId,
      RunStatus.REFUSED,
      m,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Some(r.toString),
      attempt
    )

  def load(location: RunLocation, inputs: LoadInputs): LoadReport =
    LoadSettings
      .check(settings)
      .flatMap(_ => ManifestReader.read(ports.objects, location, settings.retry, sleeper)) match {
      case Left(r)  => refused(location.runId, None, r, 0)
      case Right(m) => loadRun(location, m, inputs)
    }

  // ---- validation ------------------------------------------------------------------------------

  private final case class DynamoPlan(
      entry: LoadEntry,
      table: TableSchema,
      physical: String,
      files: TableFiles,
      built: LoaderItems.Built
  )

  /** A validated vector entry. The embeddings are NOT computed here: only in the write phase, after
    * the lease, and only when the vector step is not already COMPLETED (review round 11 N4).
    */
  private final case class VectorPlan(
      entry: LoadEntry,
      files: TableFiles,
      lines: Vector[JsonLine],
      specs: Vector[VectorIndexSpec],
      physical: Map[String, String],
      embedder: Embedder
  )

  private final case class Plan(
      neptune: Vector[CsvTable],
      dynamo: Vector[DynamoPlan],
      vectors: Option[VectorPlan],
      deferred: Vector[(LoadEntry, String)],
      withheld: Option[LoadRefusal],
      affiliationNeedsEnrichment: Boolean,
      enrichmentInput: Option[RunInput],
      notSelected: Vector[LoadEntry]
  )

  private def isNeptune(e: LoadEntry) =
    e.target == LoadTarget.NEPTUNE && e.format == OutputFormat.CSV
  private def isDynamo(e: LoadEntry) =
    e.target == LoadTarget.DYNAMODB && e.format == OutputFormat.JSON_LINES
  private def isVector(e: LoadEntry) =
    e.target == LoadTarget.S3_VECTORS && e.format == OutputFormat.JSON_LINES

  private def linesOf(files: TableFiles, at: String): R[Vector[JsonLine]] =
    traverse(files.data)(f => LoaderItems.lines(f, at)).map(_.flatten)

  private def counted(e: LoadEntry, n: Long, at: String): R[Unit] =
    if (n == e.recordCount) Right(())
    else
      Left(
        LoadRefusal(
          RefusalCode.RECORD_COUNT_MISMATCH,
          s"$at.recordCount",
          s"the files hold $n records, the manifest says ${e.recordCount}"
        )
      )

  private def plan(location: RunLocation, m: RunManifests, inputs: LoadInputs): R[Plan] = {
    val runId = m.load.runId
    val policy = m.load.graphPolicyVersion
    val indexed = m.load.entries.zipWithIndex.map((e, i) => (e, s"entries[$i]"))
    val selected = indexed.filter((e, _) => isNeptune(e) || isDynamo(e) || isVector(e))
    val notSelected = indexed.filterNot((e, _) => selected.exists(_._1 == e)).map(_._1)
    for {
      files <- traverse(selected) { (e, at) =>
        RunFiles
          .tableFiles(ports.objects, location.root, runId, e, at, settings, sleeper)
          .map(keyOf(e) -> _)
      }.map(_.toMap)
      at = selected.map((e, a) => keyOf(e) -> a).toMap
      neptune <- traverse(selected.filter((e, _) => isNeptune(e))) { (e, a) =>
        NeptuneLoad.validateTable(e, files(keyOf(e)), policy, a)
      }
      _ <- NeptuneLoad.crossCheck(neptune)
      byName = neptune.map(t => t.layout.name -> t).toMap
      dynamoEntries = selected.filter((e, _) => isDynamo(e)).map(_._1)
      support <- dynamoEntries.find(_.name == "edge-support") match {
        case None    => Right(Vector.empty[EdgeSupportRecord])
        case Some(e) =>
          linesOf(files(keyOf(e)), at(keyOf(e)))
            .map(_.flatMap(l => Contracts.read[EdgeSupportRecord](l.text).toOption))
      }
      _ <- byName.get("COAUTHORED_WITH") match {
        case None                                                       => Right(())
        case Some(t) if !dynamoEntries.exists(_.name == "edge-support") =>
          Left(
            LoadRefusal(
              RefusalCode.COAUTHOR_EVIDENCE_MISMATCH,
              "COAUTHORED_WITH",
              "the run lists no DYNAMODB JSON_LINES edge-support entry to trace the edges to"
            )
          )
        case Some(t) =>
          NeptuneLoad
            .coauthorEvidence(t, support, byName.get("Work").map(_.ids.toSet).getOrElse(Set.empty))
            .map(_ => ())
      }
      dynamo <- traverse(dynamoEntries) { e =>
        val a = at(keyOf(e))
        for {
          table <- Tables
            .loaderTable(e.name)
            .toRight(
              LoadRefusal(
                RefusalCode.ENTRY_NOT_SUPPORTED,
                a,
                s"no DynamoDB loader table for ${e.name}"
              )
            )
          _ <-
            if (table.recordSchemaVersion.contains(e.schemaVersion)) Right(())
            else
              Left(
                LoadRefusal(
                  RefusalCode.ENTRY_SCHEMA_MISMATCH,
                  s"$a.schemaVersion",
                  s"${e.name} holds ${table.recordSchemaVersion.getOrElse("?")}, the entry says ${e.schemaVersion}"
                )
              )
          physical <- settings.tables
            .of(table)
            .left
            .map(x => LoadRefusal(RefusalCode.CONFIGURATION, a, x.message))
          lines <- linesOf(files(keyOf(e)), a)
          _ <- counted(e, lines.size.toLong, a)
        } yield DynamoPlan(
          e,
          table,
          physical,
          files(keyOf(e)),
          LoaderItems.build(table, e, lines, runId, policy)
        )
      }
      _ <- idSets(byName, dynamo)
      vectorEntries = selected.filter((e, _) => isVector(e))
      vectorStep <- vectorPlan(vectorEntries, files, inputs)
    } yield {
      val (vectors, deferred) = vectorStep
      val enrichmentInput = m.run.inputs.find(_.name == CuratedEnrichment.InputName)
      val affiliated = byName.get("AFFILIATED_WITH")
      val needsEnrichment = affiliated.exists(t =>
        t.rows.exists(r => t.cell(r, "basis") == AffiliationBasis.AUTHOR_ENRICHMENT.toString)
      )
      val withheld: Option[LoadRefusal] = affiliated.flatMap { t =>
        // Spark checks the Work position (human decision "Spark checks it"): the run must show
        // that check passed; then the AUTHORED re-check, which needs no works file.
        val checked = NeptuneLoad
          .workPositionChecked(m.run)
          .flatMap(_ => NeptuneLoad.affiliationCheck(t, byName.get("AUTHORED")))
        val pointers = checked.flatMap { _ =>
          if (!needsEnrichment) Right(())
          else
            enrichmentInput match {
              case None =>
                Left(
                  LoadRefusal(
                    RefusalCode.ENRICHMENT_NOT_CURATED,
                    "AFFILIATED_WITH",
                    s"the run manifest has no ${CuratedEnrichment.InputName} input"
                  )
                )
              case Some(input) =>
                traverse(
                  t.rows.filter(r =>
                    t.cell(r, "basis") == AffiliationBasis.AUTHOR_ENRICHMENT.toString
                  )
                ) { r =>
                  CuratedEnrichment.resolve(
                    t.cell(r, "sourceEvidence"),
                    location.snapshot,
                    input,
                    settings
                  )
                }.flatMap { _ =>
                  if (inputs.enrichmentSource.isDefined) Right(())
                  else
                    CuratedEnrichment
                      .keep(ports.objects, None, location.snapshot, input, settings, sleeper)
                      .map(_ => ())
                }
            }
        }
        pointers.left.toOption
      }
      Plan(
        neptune,
        dynamo,
        vectors,
        deferred,
        withheld,
        needsEnrichment,
        enrichmentInput,
        notSelected
      )
    }
  }

  /** DynamoDB keys equal the Neptune IDs Spark wrote for the same edges. Both sides of a pair must
    * be in the run, or neither (review round 8 finding 11): a Neptune layout without its DynamoDB
    * table, or the table without its layout, is refused.
    */
  private def idSets(byName: Map[String, CsvTable], dynamo: Vector[DynamoPlan]): R[Unit] = {
    val pairs = Vector("AFFILIATED_WITH" -> "affiliation-edges", "HAS_TOPIC" -> "work-topic-links")
    traverse(pairs) { (layout, table) =>
      (byName.get(layout), dynamo.find(_.entry.name == table)) match {
        case (Some(t), Some(d)) =>
          val csv = t.ids.toSet
          val keys = d.built.items.map(_.partition).toSet
          if (csv == keys) Right(())
          else
            Left(
              LoadRefusal(
                RefusalCode.ID_SET_MISMATCH,
                table,
                s"${(keys -- csv).size} $table keys are not $layout :IDs and ${(csv -- keys).size} " +
                  s"$layout :IDs have no $table item"
              )
            )
        case (None, None)    => Right(())
        case (Some(_), None) =>
          Left(
            LoadRefusal(
              RefusalCode.ID_SET_MISMATCH,
              table,
              s"the run lists the NEPTUNE CSV $layout entry but no DYNAMODB JSON_LINES $table entry"
            )
          )
        case (None, Some(_)) =>
          Left(
            LoadRefusal(
              RefusalCode.ID_SET_MISMATCH,
              layout,
              s"the run lists the DYNAMODB JSON_LINES $table entry but no NEPTUNE CSV $layout entry"
            )
          )
      }
    }.map(_ => ())
  }

  private def vectorPlan(
      entries: Vector[(LoadEntry, String)],
      files: Map[(LoadTarget, String, OutputFormat, Option[TimeWindow]), TableFiles],
      inputs: LoadInputs
  ): R[(Option[VectorPlan], Vector[(LoadEntry, String)])] =
    entries.headOption match {
      case None                        => Right((None, Vector.empty))
      case Some(_) if entries.size > 1 =>
        Left(
          LoadRefusal(
            RefusalCode.ENTRY_NOT_SUPPORTED,
            "S3_VECTORS",
            "more than one S3_VECTORS entry"
          )
        )
      case Some((e, a)) =>
        inputs.embedder match {
          case None =>
            Right(
              (
                None,
                Vector(e -> "no embedder given: an S3_VECTORS load needs LoadInputs.embedder")
              )
            )
          case Some(embedder) =>
            for {
              _ <-
                if (e.schemaVersion == SchemaVersions.SemanticSummary.current) Right(())
                else
                  Left(
                    LoadRefusal(
                      RefusalCode.ENTRY_SCHEMA_MISMATCH,
                      a,
                      s"${e.schemaVersion} is not semantic-summary-v1"
                    )
                  )
              specs <- VectorIndexes
                .definitions(settings.vectorDimension, settings.vectorMetric)
                .left
                .map(x => LoadRefusal(RefusalCode.CONFIGURATION, "vectorDimension", x.message))
              _ <-
                if (embedder.dimension == settings.vectorDimension) Right(())
                else
                  Left(
                    LoadRefusal(
                      RefusalCode.CONFIGURATION,
                      "vectorDimension",
                      s"the embedder gives ${embedder.dimension}, the indexes are ${settings.vectorDimension}"
                    )
                  )
              _ <-
                if (embedder.modelId == settings.embeddingModel) Right(())
                else
                  Left(
                    LoadRefusal(
                      RefusalCode.CONFIGURATION,
                      "embeddingModel",
                      "the embedder's model is not the configured models.embeddingModel"
                    )
                  )
              physical <- VectorLoad.checkIndexes(ports.vectors, specs, settings)
              lines <- linesOf(files(keyOf(e)), a)
              _ <- counted(e, lines.size.toLong, a)
            } yield (
              Some(VectorPlan(e, files(keyOf(e)), lines, specs, physical, embedder)),
              Vector.empty
            )
        }
    }

  // ---- the active run --------------------------------------------------------------------------

  private def registryName: R[String] =
    settings.tables
      .of(Tables.ArtifactRegistry)
      .left
      .map(e => LoadRefusal(RefusalCode.CONFIGURATION, "ArtifactRegistry", e.message))

  private def registryKey(artifactType: String, artifactId: String) =
    ItemKey(
      "artifactType" -> AttributeValue.S(artifactType),
      Some("artifactId" -> AttributeValue.S(artifactId))
    )

  /** "Latest run wins" (review round 11 N1): refuse, before planning and with nothing written, a
    * run not newer than the graph high-water mark. `GraphWriter.acquire` checks again in the same
    * conditional write that moves the mark, so a run that passes here and then loses a race to a
    * newer run still writes nothing to the graph.
    */
  private def orderGuard(m: RunManifests, graph: GraphWriter): R[Unit] =
    graph.read().flatMap(s => graph.mayWrite(s, m.load.runId, m.load.provenance.sourceVersion))

  /** Repair 05 (defect D1, review round 13 findings 1 and 2), read-only half: before the lease, a
    * pass whose text content (`RunContent`) differs from the content an earlier pass of the same
    * run ID bound is refused with nothing written (`RUN_CONTENT_CHANGED`), so no changed Neptune
    * table (node or relationship), DynamoDB table or vector entry is written. The binding covers
    * the manifest entries, not what a pass loads, so a table withheld in one pass and loaded in the
    * next is the same content.
    */
  private def checkContent(ledger: RunLedger, m: RunManifests): R[Unit] = {
    val runId = m.load.runId
    val lines = RunContent.lines(m.load)
    ledger.get(runId, RunLedger.ContentStep) match {
      case Left(e) => Left(LoadRefusal.storage("RunLedger", e))
      case Right(Some(stored)) if stored.contentHash != RunContent.hash(lines) =>
        Left(contentChanged(runId, lines, stored))
      case Right(_) => Right(())
    }
  }

  /** The write half: right after the run lease is taken and before any data write, the `content`
    * step is created with `IfAbsent` and never changed (`RunLedger.pin`). Another hash here means
    * another pass bound the run between `checkContent` and the lease; the pass stops.
    */
  private def bindContent(ledger: RunLedger, m: RunManifests): R[Unit] = {
    val runId = m.load.runId
    val lines = RunContent.lines(m.load)
    ledger
      .pin(runId, RunLedger.ContentStep, RunContent.hash(lines), lines.mkString("\n"))
      .left
      .map(LoadRefusal.storage("RunLedger", _))
      .flatMap {
        case None         => Right(())
        case Some(stored) => Left(contentChanged(runId, lines, stored))
      }
  }

  private def contentChanged(runId: String, lines: Vector[String], stored: LedgerEntry) = {
    def entries(ls: Iterable[String]): Map[String, String] =
      ls.flatMap { l =>
        l.split('\t') match {
          case Array(k, h) => Some(k -> h)
          case _           => None
        }
      }.toMap
    val before = entries(stored.detail.split('\n'))
    val now = entries(lines)
    val differs =
      (before.keySet ++ now.keySet).toVector.sorted.filter(k => before.get(k) != now.get(k))
    val named = differs.take(10).map { k =>
      (before.get(k), now.get(k)) match {
        case (Some(_), Some(_)) => s"$k changed"
        case (None, _)          => s"$k added"
        case (_, None)          => s"$k removed"
      }
    }
    LoadRefusal(
      RefusalCode.RUN_CONTENT_CHANGED,
      s"RunLedger $runId/${RunLedger.ContentStep}",
      s"an earlier pass of run $runId bound it to text content ${stored.contentHash}; this load " +
        s"manifest differs in ${differs.size} CSV or JSON-lines entries (${named.mkString(", ")})" +
        (if (differs.size > named.size) ", ..." else "") +
        ". CSV and JSON-lines output is deterministic per Spark run ID, so nothing of this pass is " +
        "written: re-run Spark under a new run ID (Parquet hashes and absolute paths are not compared)"
    )
  }

  private def activation(m: RunManifests, active: ActiveRun, reportRef: Option[String]) =
    active.activate(
      ActivationTarget(m.load.runId, m.load.provenance.sourceVersion, m.loadSha256, reportRef)
    )

  /** The `reportRef` of the run's `spark-run-load` record, when it can be read. */
  private def reportRefOf(m: RunManifests): Option[String] =
    registryName.toOption.flatMap(registry =>
      ConditionalPut
        .get(
          ports.tables,
          registry,
          registryKey(Tables.SparkRunLoadType, m.load.runId),
          settings.retry,
          sleeper
        )
        .toOption
        .flatten
        .flatMap(_.string("reportRef"))
    )

  /** For an ALREADY_LOADED run: its ArtifactRegistry record and report object exist. */
  private def registered(m: RunManifests): Option[String] =
    (for {
      registry <- registryName.left.map(_.toString)
      item <- Retry
        .run(settings.retry, sleeper)(
          ports.tables.get(registry, registryKey(Tables.SparkRunLoadType, m.load.runId))
        )
        .result
        .left
        .map(_.message)
      rec <- item.toRight(s"no ${Tables.SparkRunLoadType} record for ${m.load.runId}")
      _ <-
        if (rec.string(Tables.ContentHash).contains(m.loadSha256)) Right(())
        else Left("the registry record names another load manifest")
      ref <- rec.string("reportRef").toRight("the registry record has no reportRef")
      key <- {
        val noScheme = ref.stripPrefix("s3://")
        val slash = noScheme.indexOf('/')
        if (!ref.startsWith("s3://") || slash <= 0) Left("reportRef is not an s3 URI")
        else
          ObjectKey
            .of(noScheme.substring(0, slash), noScheme.substring(slash + 1))
            .left
            .map(_.message)
      }
      meta <- Retry.run(settings.retry, sleeper)(ports.objects.head(key)).result.left.map(_.message)
      _ <- meta.toRight(s"the report $ref does not exist")
    } yield ()).left.toOption.map(d => s"registration check failed: $d")

  // ---- the ledger ------------------------------------------------------------------------------

  private def loadRun(location: RunLocation, m: RunManifests, inputs: LoadInputs): LoadReport = {
    val runId = m.load.runId
    (for {
      ledgerName <- settings.tables
        .of(Tables.RunLedger)
        .left
        .map(e => LoadRefusal(RefusalCode.CONFIGURATION, "RunLedger", e.message))
      registry <- registryName
    } yield (ledgerName, registry)) match {
      case Left(r)                       => refused(runId, Some(m), r, 0)
      case Right((ledgerName, registry)) =>
        val ledger =
          new RunLedger(ports.tables, ledgerName, settings.clock, settings.retry, sleeper)
        val graph = new GraphWriter(ports.tables, registry, settings.clock, settings.retry, sleeper)
        val active = new ActiveRun(ports.tables, registry, settings.clock, settings.retry, sleeper)
        ledger.get(runId, RunLedger.RunStep) match {
          case Left(e) => refused(runId, Some(m), LoadRefusal.storage("RunLedger", e), 0)
          case Right(Some(prior))
              if prior.status == RunLedger.Completed && prior.contentHash == m.loadSha256 =>
            val check = registered(m)
            val r = report(
              runId,
              if (check.isEmpty) RunStatus.ALREADY_LOADED else RunStatus.UNREGISTERED,
              Some(m),
              m.load.entries.map(e => base(e, EntryStatus.ALREADY_LOADED)),
              Vector.empty,
              Vector.empty,
              check,
              prior.version
            )
            // Round 11 N6: a failed registration check is never treated as registered, so it is
            // never activated. A registered run is activated here when its pointer lags (a crash or
            // a failed activation after COMPLETED); a pointer already naming it writes nothing.
            if (check.isDefined) r
            else r.copy(activation = Some(activation(m, active, reportRefOf(m))))
          case Right(Some(prior)) if prior.status == RunLedger.Completed =>
            refused(
              runId,
              Some(m),
              LoadRefusal(
                RefusalCode.RUN_MISMATCH,
                "RunLedger",
                s"run $runId was loaded from another load manifest (${prior.contentHash})"
              ),
              prior.version
            )
          case Right(prior) =>
            val attempt = prior.map(_.version).getOrElse(0L)
            orderGuard(m, graph)
              .flatMap(_ => plan(location, m, inputs))
              .flatMap(p => checkContent(ledger, m).map(_ => p)) match {
              case Left(r)  => refused(runId, Some(m), r, attempt)
              case Right(p) =>
                ledger.acquire(
                  runId,
                  m.loadSha256,
                  settings.loaderId,
                  settings.leaseSeconds
                ) match {
                  case Left(r)      => refused(runId, Some(m), r, attempt)
                  case Right(lease) =>
                    bindContent(ledger, m) match {
                      case Right(_) =>
                        write(location, m, inputs, p, Writers(ledger, graph, active), lease)
                      // Nothing but the run step was written; the lease is released PARTIAL
                      // and the next pass is refused by checkContent.
                      case Left(r) =>
                        val released = ledger.release(lease, RunLedger.Partial, r.toString)
                        report(
                          runId,
                          RunStatus.PARTIAL,
                          Some(m),
                          Vector.empty,
                          Vector.empty,
                          Vector.empty,
                          Some((r.toString +: released.left.toSeq.map(_.toString)).mkString("; ")),
                          released.map(_.version).getOrElse(lease.version)
                        )
                    }
                }
            }
        }
    }
  }

  // ---- writes ----------------------------------------------------------------------------------

  private def rejectedLines(
      m: RunManifests,
      e: LoadEntry,
      output: String,
      rows: Vector[(JsonLine, Option[String], RejectReason, String)]
  ): Vector[RejectedRecord] =
    rows.map { (l, k, reason, d) =>
      RejectedRecord(
        m.load.runId,
        e.target.toString,
        e.name,
        e.format.toString,
        e.schemaVersion,
        l.file.key.uri,
        l.number,
        k,
        reason.toString,
        d,
        output,
        m.load.provenance.sourceDataset.id,
        m.load.provenance.sourceVersion,
        LoaderRuleVersion
      )
    }

  /** Writes the rejected records of one entry, content-addressed; returns the object URI. */
  private def writeRejections(
      m: RunManifests,
      e: LoadEntry,
      rs: Vector[RejectedRecord]
  ): Either[StorageError, Option[String]] =
    if (rs.isEmpty) Right(None)
    else {
      val text = rs.map(r => ScholarPickler.write(r)).mkString("", "\n", "\n")
      val bytes = text.getBytes(StandardCharsets.UTF_8)
      val sha = RunFiles.sha256(bytes)
      for {
        key <- S3Layout.loadRejections(
          settings.storage,
          m.load.runId,
          e.target,
          e.name,
          e.format,
          sha.stripPrefix("sha256:").take(16)
        )
        _ <- Retry
          .run(settings.retry, sleeper)(
            ports.objects.putIfAbsent(
              key,
              bytes,
              ObjectMeta(sha, bytes.length.toLong, Some(m.loadKey.uri), Some(m.load.runId), None)
            )
          )
          .result
      } yield Some(key.uri)
    }

  /** Outcome of the Neptune load of one staged set. */
  private enum KindOutcome {

    /** Neptune reported COMPLETED; `before` when the ledger already held it LOADED. */
    case Loaded(loadId: Option[String], before: Boolean)

    /** Submitted, queued or running; the run stays PARTIAL and the next pass polls again. */
    case Pending(loadId: String, note: String)

    /** Not loaded, and not resubmitted in this pass. */
    case Failed(why: String)
  }

  /** Neptune for one staged set (review round 8 finding 1): a stored load ID is polled, never taken
    * as done; LOADED only when Neptune reports COMPLETED; a FAILED load reopens the step and is
    * resubmitted once per pass with RESUME on the same folder; a new set is submitted with NEW.
    *
    * `hold` renews the run lease and the graph-writer lease; it runs before every submit and every
    * status poll (review round 11 N3). When it fails, nothing more is submitted, polled or recorded
    * for this set.
    */
  private def neptuneSet(
      ledger: RunLedger,
      runId: String,
      set: NeptuneLoad.StagedSet,
      dependency: Either[String, Vector[String]],
      hold: () => Option[LoadRefusal]
  ): (KindOutcome, Vector[String]) = {
    val step = RunLedger.neptuneStep(S3Layout.kindSegment(set.kind))
    var submitted = Vector.empty[String]

    def submit(mode: LoadMode, note: String): KindOutcome =
      (dependency, dependency.toOption.flatMap(_ => hold())) match {
        case (Left(why), _)         => KindOutcome.Failed(why)
        case (Right(_), Some(stop)) => KindOutcome.Failed(s"not submitted: $stop")
        case (Right(deps), None)    =>
          val req = NeptuneLoad.request(settings, set.folder, mode, deps)
          (for {
            id <- Retry
              .run(settings.retry, sleeper)(ports.graph.submit(req))
              .result
              .left
              .map(e => s"submit failed: ${e.message}")
            _ <- ledger
              .record(
                runId,
                step,
                RunLedger.Submitted,
                set.setHash,
                NeptuneLoad.requestJson(req),
                Some(id)
              )
              .left
              .map(e => s"ledger: ${e.message}")
          } yield id) match {
            case Left(why) => KindOutcome.Failed(why)
            case Right(id) =>
              submitted :+= id
              poll(id, resubmitted = mode == LoadMode.RESUME, note)
          }
      }

    def poll(id: String, resubmitted: Boolean, note: String): KindOutcome = {
      var outcome: Option[KindOutcome] = None
      var last = "not polled"

      def pollOnce(): Unit =
        Retry.run(settings.retry, sleeper)(ports.graph.status(id)).result match {
          case Left(e) if e.retryable => last = s"status unavailable: ${e.message}"
          case Left(e)                =>
            outcome = Some(KindOutcome.Failed(s"status of load $id: ${e.message}"))
          case Right(s) =>
            s.state match {
              case GraphLoadState.COMPLETED =>
                outcome = Some(
                  ledger
                    .record(
                      runId,
                      step,
                      RunLedger.Loaded,
                      set.setHash,
                      s"Neptune COMPLETED, ${s.recordsLoaded} records",
                      Some(id)
                    )
                    .fold(
                      e => KindOutcome.Failed(s"ledger: ${e.message}"),
                      _ => KindOutcome.Loaded(Some(id), before = false)
                    )
                )
              case GraphLoadState.FAILED =>
                val errors = if (s.errors.isEmpty) "no error detail" else s.errors.mkString("; ")
                outcome = Some(
                  ledger
                    .record(
                      runId,
                      step,
                      RunLedger.Failed,
                      set.setHash,
                      s"Neptune FAILED: $errors",
                      Some(id)
                    )
                    .fold(
                      e => KindOutcome.Failed(s"ledger: ${e.message}"),
                      _ =>
                        if (resubmitted)
                          KindOutcome.Failed(s"load $id FAILED after a resubmission: $errors")
                        else submit(LoadMode.RESUME, s"resubmitted after load $id FAILED: $errors")
                    )
                )
              case other => last = other.toString
            }
        }

      var i = 1
      while (outcome.isEmpty && i <= settings.statusPolls) {
        if (i > 1) sleeper.sleep(settings.statusPollMillis)
        hold() match {
          case Some(stop) =>
            outcome = Some(KindOutcome.Failed(s"load $id not polled further: $stop"))
          case None => pollOnce()
        }
        i += 1
      }
      outcome.getOrElse(KindOutcome.Pending(id, (if (note.isEmpty) "" else note + "; ") + last))
    }

    val outcome = ledger.get(runId, step) match {
      case Left(e) => KindOutcome.Failed(e.message)
      case Right(Some(e)) if e.contentHash == set.setHash && e.loadId.isDefined =>
        e.status match {
          case RunLedger.Loaded    => KindOutcome.Loaded(e.loadId, before = true)
          case RunLedger.Submitted => poll(e.loadId.get, resubmitted = false, "")
          case RunLedger.Failed    =>
            submit(LoadMode.RESUME, s"resubmitted after load ${e.loadId.get} FAILED")
          case _ => submit(LoadMode.NEW, "")
        }
      case Right(_) => submit(LoadMode.NEW, "")
    }
    (outcome, submitted)
  }

  private def write(
      location: RunLocation,
      m: RunManifests,
      inputs: LoadInputs,
      p: Plan,
      w: Writers,
      acquired: LedgerEntry
  ): LoadReport = {
    val runId = m.load.runId
    val ledger = w.ledger
    val reports = scala.collection.mutable.LinkedHashMap
      .empty[(LoadTarget, String, OutputFormat, Option[TimeWindow]), EntryReport]
    val rejectionObjects = Vector.newBuilder[String]
    val loadIds = Vector.newBuilder[String]
    var failure: Option[String] = None
    def fail(what: String, e: StorageError): Unit = failure =
      failure.orElse(Some(s"$what: ${e.message}"))

    // The run lease is renewed before every write phase; once lost, nothing more is written.
    // `halted`: the graph writer was refused or its lease lost; nothing more is written either,
    // but the run lease is still ours and is released with PARTIAL.
    var lease = acquired
    var leaseLost: Option[LoadRefusal] = None
    var halted: Option[LoadRefusal] = None
    def stop: Option[LoadRefusal] = leaseLost.orElse(halted)
    def hold(): Boolean =
      stop.isEmpty && (ledger.renew(lease, settings.leaseSeconds) match {
        case Right(e) => lease = e; true
        case Left(r)  => leaseLost = Some(r); false
      })
    def stopped(e: LoadEntry) =
      base(e, EntryStatus.FAILED, s"not written: ${stop.map(_.toString).getOrElse("")}")

    // The graph-writer lease (round 11 N2), held across the Neptune phase only.
    var graphLease: Option[GraphWriterState] = None
    def holdGraph(): Option[LoadRefusal] =
      if (!hold()) stop
      else
        graphLease match {
          case None    => halted = halted.orElse(Some(graphNotHeld)); halted
          case Some(g) =>
            w.graph.renew(g, settings.leaseSeconds) match {
              case Right(n) => graphLease = Some(n); None
              case Left(r)  => graphLease = None; halted = halted.orElse(Some(r)); halted
            }
        }

    p.notSelected.foreach(e =>
      reports.update(
        keyOf(e),
        base(e, EntryStatus.NOT_SELECTED, "not a loader-ready target and format")
      )
    )
    p.deferred.foreach((e, d) => reports.update(keyOf(e), base(e, EntryStatus.DEFERRED, d)))

    // Curated enrichment copy (when the AFFILIATED_WITH table is loaded and a source is given).
    var withheld = p.withheld
    if (withheld.isEmpty && p.affiliationNeedsEnrichment)
      (inputs.enrichmentSource, p.enrichmentInput) match {
        case (Some(src), Some(input)) if hold() =>
          CuratedEnrichment.keep(
            ports.objects,
            Some(src),
            location.snapshot,
            input,
            settings,
            sleeper
          ) match {
            case Left(r)  => withheld = Some(r)
            case Right(_) => ()
          }
        case _ => ()
      }
    def isWithheld(e: LoadEntry) =
      withheld.isDefined && (
        (isNeptune(e) && e.name == "AFFILIATED_WITH") || (isDynamo(
          e
        ) && e.name == "affiliation-edges")
      )

    // Neptune: stage one folder per kind and staged set, then one request per set.
    val (neptuneLoad, neptuneHeld) = p.neptune.partition(t => !isWithheld(t.entry))
    neptuneHeld.foreach(t =>
      reports.update(
        keyOf(t.entry),
        base(t.entry, EntryStatus.WITHHELD, withheld.get.toString)
          .copy(dataFiles = t.files.data.size, markerFiles = t.files.markers.size)
      )
    )
    // One graph writer at a time, and the high-water mark moved to this run before any graph write
    // (round 11 N1, N2): `acquire` does both in one conditional put; refused or busy, this run
    // writes nothing more.
    def neptunePhase(): Unit =
      w.graph.acquire(
        runId,
        m.load.provenance.sourceVersion,
        settings.loaderId,
        settings.leaseSeconds
      ) match {
        case Left(r) =>
          halted = Some(r)
          neptuneLoad.foreach(t => reports.update(keyOf(t.entry), stopped(t.entry)))
        case Right(g) =>
          graphLease = Some(g)
          stageAndLoad()
          // Free the graph for the next writer; the high-water mark stays on this run.
          graphLease.foreach(held =>
            w.graph.release(held).left.foreach(r => failure = failure.orElse(Some(r.toString)))
          )
          graphLease = None
      }
    def stageAndLoad(): Unit =
      NeptuneLoad.stage(ports.objects, settings, sleeper, runId, neptuneLoad) match {
        case Left(r) =>
          neptuneLoad.foreach(t =>
            reports.update(keyOf(t.entry), base(t.entry, EntryStatus.FAILED, r.toString))
          )
          failure = failure.orElse(Some(r.toString))
        case Right(sets) =>
          val outcomes = scala.collection.mutable.LinkedHashMap.empty[NeptuneCsvKind, KindOutcome]
          sets.foreach { set =>
            val dependency: Either[String, Vector[String]] =
              if (set.kind == NeptuneCsvKind.NODE) Right(Vector.empty)
              else
                outcomes.get(NeptuneCsvKind.NODE) match {
                  case None | Some(KindOutcome.Loaded(_, _)) => Right(Vector.empty)
                  case Some(KindOutcome.Pending(id, _))      => Right(Vector(id))
                  case Some(KindOutcome.Failed(why))         =>
                    Left(s"not submitted: the nodes load is not complete ($why)")
                }
            val (o, ids) = neptuneSet(ledger, runId, set, dependency, () => holdGraph())
            loadIds ++= ids
            outcomes.update(set.kind, o)
          }
          neptuneLoad.foreach { t =>
            val set = sets.find(_.kind == t.layout.kind).get
            val mine = set.files.filter(s => t.files.data.exists(_.key == s.source.key))
            val (status, detail) = outcomes(t.layout.kind) match {
              case KindOutcome.Loaded(id, true) =>
                (EntryStatus.ALREADY_LOADED, s"load ${id.getOrElse("?")} COMPLETED earlier")
              case KindOutcome.Loaded(id, false) =>
                (EntryStatus.LOADED, s"load ${id.getOrElse("?")} COMPLETED")
              case KindOutcome.Pending(id, note) =>
                (EntryStatus.SUBMITTED, s"load $id not complete: $note")
              case KindOutcome.Failed(why) => (EntryStatus.FAILED, why)
            }
            if (status == EntryStatus.FAILED) failure = failure.orElse(Some(s"Neptune: $detail"))
            reports.update(
              keyOf(t.entry),
              base(t.entry, status, detail).copy(
                dataFiles = t.files.data.size,
                markerFiles = t.files.markers.size,
                written = mine.count(_.outcome == PutOutcome.Created).toLong,
                unchanged = mine.count(_.outcome == PutOutcome.Unchanged).toLong,
                outputPath = set.folder.uri
              )
            )
          }
      }
    if (neptuneLoad.nonEmpty) {
      if (!hold()) neptuneLoad.foreach(t => reports.update(keyOf(t.entry), stopped(t.entry)))
      else neptunePhase()
    }

    // DynamoDB loader tables (called below).
    def dynamoEntry(d: DynamoPlan): Unit = {
      val e = d.entry
      val files = d.files
      if (isWithheld(e))
        reports.update(
          keyOf(e),
          base(e, EntryStatus.WITHHELD, withheld.get.toString).copy(
            dataFiles = files.data.size,
            markerFiles = files.markers.size,
            outputPath = d.physical
          )
        )
      else {
        val step = RunLedger.entryStep(e.target.toString, e.name, e.format.toString)
        ledger.get(runId, step) match {
          case Left(err) =>
            fail(step, err)
            reports.update(keyOf(e), base(e, EntryStatus.FAILED, err.message))
          case Right(Some(l))
              if l.status == RunLedger.Completed && l.contentHash == e.contentHash =>
            reports.update(
              keyOf(e),
              base(e, EntryStatus.ALREADY_LOADED).copy(
                dataFiles = files.data.size,
                markerFiles = files.markers.size,
                outputPath = d.physical
              )
            )
          // Round 13 finding 1: a step COMPLETED with another hash is never written over (the
          // content binding refuses such a pass first; this keeps the entry rule on its own).
          case Right(Some(l)) if l.status == RunLedger.Completed =>
            val why = completedElsewhere(l, e)
            failure = failure.orElse(Some(s"$step: $why"))
            reports.update(
              keyOf(e),
              base(e, EntryStatus.FAILED, why).copy(
                dataFiles = files.data.size,
                markerFiles = files.markers.size,
                outputPath = d.physical
              )
            )
          case Right(_) if !hold() => reports.update(keyOf(e), stopped(e))
          case Right(_)            =>
            val w = TableWriter.write(
              ports.tables,
              d.physical,
              d.table,
              d.built.items,
              settings.retry,
              sleeper
            )
            val rows =
              d.built.rejected.map(r => (r.line, r.key, r.reason, r.detail)) ++
                w.rejected.map((li, reason, detail) => (li.line, Some(li.keyText), reason, detail))
            val records = rejectedLines(m, e, d.physical, rows)
            val obj = writeRejections(m, e, records)
            obj.left.foreach(fail(s"rejections of ${e.name}", _))
            obj.toOption.flatten.foreach(rejectionObjects += _)
            // Only plainly invalid input may be rejected in a LOADED entry (finding 5).
            val notInput = rows.exists((_, _, reason, _) => !reason.inputInvalid)
            val status = if (notInput || obj.isLeft) EntryStatus.FAILED else EntryStatus.LOADED
            val detail = s"written ${w.written}, unchanged ${w.unchanged}, rejected ${records.size}"
            ledger
              .record(
                runId,
                step,
                if (status == EntryStatus.LOADED) RunLedger.Completed else RunLedger.Failed,
                e.contentHash,
                detail
              )
              .left
              .foreach(fail(step, _))
            reports.update(
              keyOf(e),
              base(e, status, detail).copy(
                dataFiles = files.data.size,
                markerFiles = files.markers.size,
                written = w.written,
                unchanged = w.unchanged,
                rejected = records.size.toLong,
                duplicatesIdentical = d.built.identical,
                batches = w.batches,
                retries = w.retries,
                outputPath = d.physical
              )
            )
        }
      }
    }
    p.dynamo.foreach(dynamoEntry)

    // Vectors (called below).
    def vectorEntry(v: VectorPlan): Unit = {
      val e = v.entry
      val step = RunLedger.entryStep(e.target.toString, e.name, e.format.toString)
      val output = s"s3vectors://${settings.vectorBucket}"
      ledger.get(runId, step) match {
        case Left(err) =>
          fail(step, err)
          reports.update(keyOf(e), base(e, EntryStatus.FAILED, err.message))
        case Right(Some(l)) if l.status == RunLedger.Completed && l.contentHash == e.contentHash =>
          reports.update(
            keyOf(e),
            base(e, EntryStatus.ALREADY_LOADED).copy(
              dataFiles = v.files.data.size,
              markerFiles = v.files.markers.size,
              outputPath = output
            )
          )
        case Right(Some(l)) if l.status == RunLedger.Completed =>
          val why = completedElsewhere(l, e)
          failure = failure.orElse(Some(s"$step: $why"))
          reports.update(
            keyOf(e),
            base(e, EntryStatus.FAILED, why).copy(
              dataFiles = v.files.data.size,
              markerFiles = v.files.markers.size,
              outputPath = output
            )
          )
        case Right(_) if !hold() => reports.update(keyOf(e), stopped(e))
        case Right(_)            =>
          // Round 11 N4: the embeddings are computed only here, after the lease, and never for a
          // vector step that is already COMPLETED (the case above); within the step, never for an
          // embedding batch already COMPLETED or a text whose embedding is stored (P8-WO-01).
          val prepared = VectorLoad.prepare(
            v.lines,
            v.specs,
            v.physical,
            settings,
            runId,
            inputs.renderer
          )
          val ing = VectorBatches.ingest(
            ports.objects,
            ports.vectors,
            ledger,
            runId,
            prepared,
            v.embedder,
            settings,
            sleeper,
            () => hold()
          )
          ing.failure.foreach(f => failure = failure.orElse(Some(f)))
          val records = rejectedLines(
            m,
            e,
            output,
            ing.rejected.map((batchId, r) =>
              (r.line, r.key, r.reason, s"${r.index} [$batchId]: ${r.detail}")
            )
          )
          // Once the run lease is lost nothing more is written (the batch rows already hold the
          // counts and reasons of every batch this pass finished).
          val obj =
            if (ing.leaseLost) Right(None) else writeRejections(m, e, records)
          obj.left.foreach(fail(s"rejections of ${e.name}", _))
          obj.toOption.flatten.foreach(rejectionObjects += _)
          val notInput = ing.rejected.exists((_, r) => !r.reason.inputInvalid)
          val c = ing.counters
          val status =
            if (notInput || obj.isLeft || ing.failure.isDefined || c.failed > 0 || ing.leaseLost)
              EntryStatus.FAILED
            else if (c.left > 0) EntryStatus.DEFERRED
            else EntryStatus.LOADED
          val detail =
            s"vectors written ${ing.written}, unchanged ${ing.unchanged}; text written " +
              s"${ing.textWritten}, unchanged ${ing.textUnchanged}; rejected ${records.size}; " +
              s"batches of ${c.batchSize}: planned ${c.planned}, completed ${c.completed}, " +
              s"skipped ${c.skipped}, failed ${c.failed}, left ${c.left}; embedded ${c.embedded} " +
              s"(${c.embedCalls} calls), reused ${c.reused}, stored for reuse ${c.cacheWritten}" +
              (if (c.left > 0 && !ing.leaseLost)
                 s"; left for the next pass (maxVectorsPerLoad ${settings.maxVectorsPerLoad})"
               else "")
          val ledgerStatus = status match {
            case EntryStatus.LOADED   => RunLedger.Completed
            case EntryStatus.DEFERRED => RunLedger.Partial
            case _                    => RunLedger.Failed
          }
          if (!ing.leaseLost)
            ledger
              .record(runId, step, ledgerStatus, e.contentHash, detail)
              .left
              .foreach(fail(step, _))
          reports.update(
            keyOf(e),
            base(e, status, detail).copy(
              dataFiles = v.files.data.size,
              markerFiles = v.files.markers.size,
              written = ing.written,
              unchanged = ing.unchanged,
              rejected = records.size.toLong,
              duplicatesIdentical =
                prepared.count((_, o) => o.isInstanceOf[LineOutcome.Folded]).toLong,
              batches = ing.apiCalls,
              retries = ing.retries,
              outputPath = output,
              vectorBatches = Some(c)
            )
          )
      }
    }
    p.vectors.foreach(vectorEntry)

    val entries = m.load.entries.flatMap(e => reports.get(keyOf(e)))
    val complete = failure.isEmpty && stop.isEmpty && entries.forall(r =>
      r.status == EntryStatus.LOADED || r.status == EntryStatus.ALREADY_LOADED ||
        r.status == EntryStatus.NOT_SELECTED
    )
    val open = entries
      .filterNot(r =>
        r.status == EntryStatus.LOADED || r.status == EntryStatus.ALREADY_LOADED ||
          r.status == EntryStatus.NOT_SELECTED
      )
      .map(r => s"${r.target}/${r.name}/${r.format}=${r.status}")
    val ids = loadIds.result()
    def result(status: RunStatus, attempt: Long, refusal: Option[String]) =
      report(runId, status, Some(m), entries, ids, rejectionObjects.result(), refusal, attempt)

    leaseLost match {
      case Some(r) => result(RunStatus.PARTIAL, lease.version, Some(r.toString))
      case None    =>
        val partialDetail = open.mkString(", ") + failure.map(f => s" failure: $f").getOrElse("")
        def partial(note: Option[String]) =
          ledger.release(
            lease,
            RunLedger.Partial,
            partialDetail + note.map(" " + _).getOrElse("")
          ) match {
            case Right(e) => result(RunStatus.PARTIAL, e.version, note)
            case Left(r)  =>
              result(
                RunStatus.PARTIAL,
                lease.version,
                Some((note.toVector :+ r.toString).mkString("; "))
              )
          }
        if (!complete) partial(halted.map(_.toString))
        else {
          // Finding 7: the report and its registry record are stored BEFORE the run is COMPLETED.
          val done = result(RunStatus.COMPLETED, lease.version + 1, None)
          register(m, done) match {
            case Left(why)        => partial(Some(s"report not stored: $why"))
            case Right(reportRef) =>
              ledger.release(lease, RunLedger.Completed, "") match {
                // Human decision "Loader on completion": activate only now, after the report, the
                // registry record and the COMPLETED run step exist.
                case Right(_) =>
                  done.copy(activation = Some(activation(m, w.active, Some(reportRef))))
                case Left(r) => result(RunStatus.PARTIAL, lease.version, Some(r.toString))
              }
          }
        }
    }
  }

  private def completedElsewhere(l: LedgerEntry, e: LoadEntry): String =
    s"not written: the step was COMPLETED with ${l.contentHash}, this entry is ${e.contentHash}"

  private val graphNotHeld = LoadRefusal(
    RefusalCode.LEASE_LOST,
    s"ArtifactRegistry ${Tables.GraphWriterType}",
    "the graph-writer lease is not held"
  )

  /** The state machines a load writes through, all retried on transient errors. */
  private final case class Writers(ledger: RunLedger, graph: GraphWriter, active: ActiveRun)

  /** The report object (content-addressed, create-only) and the ArtifactRegistry record of a
    * completed load, both retried on transient errors.
    */
  private def register(m: RunManifests, result: LoadReport): Either[String, String] = {
    val json = ScholarPickler.write(result)
    val bytes = json.getBytes(StandardCharsets.UTF_8)
    val sha = RunFiles.sha256(bytes)
    (for {
      key <- S3Layout.loadReport(
        settings.storage,
        m.load.runId,
        sha.stripPrefix("sha256:").take(16)
      )
      _ <- Retry
        .run(settings.retry, sleeper)(
          ports.objects.putIfAbsent(
            key,
            bytes,
            ObjectMeta(sha, bytes.length.toLong, Some(m.loadKey.uri), Some(m.load.runId), None)
          )
        )
        .result
      registry <- settings.tables.of(Tables.ArtifactRegistry)
      _ <- Retry
        .run(settings.retry, sleeper)(
          ports.tables.put(
            registry,
            Item(
              Map(
                "artifactType" -> AttributeValue.S(Tables.SparkRunLoadType),
                "artifactId" -> AttributeValue.S(m.load.runId),
                Tables.ContentHash -> AttributeValue.S(m.loadSha256),
                "reportRef" -> AttributeValue.S(key.uri),
                "reportSha256" -> AttributeValue.S(sha),
                Tables.RunIdAttr -> AttributeValue.S(m.load.runId),
                Tables.SourceVersionAttr -> AttributeValue.S(m.load.provenance.sourceVersion),
                "ruleVersion" -> AttributeValue.S(LoaderRuleVersion)
              )
            ),
            PutCondition.IfAbsentOrEqual(Tables.ContentHash)
          )
        )
        .result
    } yield key.uri).left.map(_.message)
  }
}

/** The text content of a run (repair 05, defect D1, review round 13): one line
  * `<target>/<name>/<format>[/<start>-<end>]\t<contentHash>` per CSV or JSON-lines entry of the
  * load manifest, sorted. PARQUET entries and every entry path are left out: a resumed export of
  * the same Spark run may differ there (Parquet files are not byte-stable, and the export folder
  * may move), while the CSV and JSON-lines files the loader reads are deterministic per run ID.
  * Each entry `contentHash` covers relative part-file names and file sha256 only.
  */
object RunContent {
  def lines(m: LoadManifest): Vector[String] =
    m.entries
      .filter(e => e.format == OutputFormat.CSV || e.format == OutputFormat.JSON_LINES)
      .map { e =>
        val w = e.window.map(x => s"/${x.startYear}-${x.endYear}").getOrElse("")
        s"${e.target}/${e.name}/${e.format}$w\t${e.contentHash}"
      }
      .sorted

  /** sha256 of the lines joined by newlines: the content step's hash. */
  def hash(lines: Vector[String]): String = Hashing.textHash(lines.mkString("\n"))
}
