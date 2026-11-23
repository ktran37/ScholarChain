package org.scholarchain.storage.load

import java.nio.charset.StandardCharsets

import scala.util.control.NonFatal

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
  *      (`VectorBatches`, `EmbeddingCache`, P8-WO-01), with a total vector cap only for the cap's
  *      subset, after the cap is bound to the run (`VectorCap`, P15-WO-15); rejected-record files
  *      and the withheld-by-cap list;
  *   8. only when every selected entry is LOADED or ALREADY_LOADED and every Neptune load is
  *      COMPLETED: the load report and its ArtifactRegistry record, then the run step COMPLETED;
  *      otherwise the run step PARTIAL. Either way the lease is released, also when a renewal
  *      failed but the lease is still this loader's, and when the loader thread is interrupted (the
  *      dispatcher's `--max-seconds` stop: the pass stops at the next renewal, or the interrupt's
  *      throwable is rethrown after the release), each release only while this loader holds the
  *      lease (`RunLedger.releaseHeld`, P15-WO-04) and sent once more when a second interrupt
  *      aborts it (`RunLoader.releasing`, P15-WO-04a); a crash keeps it until it expires;
  *   9. after COMPLETED only: the active-run pointer (`ActiveRun`, human decision "Loader on
  *      completion"), reported in `LoadReport.activation`.
  *
  * Every RunLedger and ArtifactRegistry call is retried on transient errors (round 11 N5).
  *
  * `events` (P15-WO-48) takes the loader's structured log lines: one `neptune_load_failed` line per
  * FAILED Neptune load it records (`NeptuneFailure.event`). The default writes to standard error,
  * as the batch dispatcher writes its `batch_run` summary; a sink that throws is ignored. The line
  * is built inside the same guard (P15-WO-54, review P15-WO-48 finding 3): a non-fatal exception
  * while it is built drops that line only, so it cannot escape the pass after the failure step is
  * recorded. `failureEvent` builds the line; the default is `NeptuneFailure.event`, and tests pass
  * one that throws.
  */
final class RunLoader(
    ports: LoadPorts,
    settings: LoadSettings,
    sleeper: Sleeper,
    events: LoadEvents = LoadEvents.stderr,
    failureEvent: RunLoader.FailureEvent = NeptuneFailure.event
) {

  private type R[A] = Either[LoadRefusal, A]

  private def now(): String = settings.clock().toString
  private val ResubmitAction = NeptuneFailure.ResubmitAction
  private val NoAction = NeptuneFailure.NoAction

  /** Writes the line `line` builds; `line` is by name, so building it runs inside the try and an
    * exception there (P15-WO-54) is dropped like one from the sink.
    */
  private def emit(line: => String): Unit =
    try events.line(line)
    catch { case NonFatal(_) => () }

  /** P15-WO-48: creates the failure step of `rec` (`RunLedger.create`, never written again).
    * `Right(true)` when written now, `Right(false)` when an earlier call recorded it, `Left` on a
    * ledger error.
    */
  private def recordFailure(
      ledger: RunLedger,
      rec: NeptuneFailureRecord
  ): Either[String, Boolean] =
    ledger
      .create(
        rec.runId,
        RunLedger.neptuneFailureStep(rec.kind, rec.loadId),
        RunLedger.Failed,
        rec.setHash,
        NeptuneFailure.json(rec),
        Some(rec.loadId)
      )
      .left
      .map(e => s"ledger: ${e.message}")
      .map(_.isDefined)

  /** The `neptune_load_failed` line of `rec`, written unless an earlier call recorded it. */
  private def logFailure(
      rec: NeptuneFailureRecord,
      written: Either[String, Boolean],
      nextAction: String
  ): Unit =
    if (written != Right(false))
      emit(
        failureEvent(
          rec,
          RunLedger.neptuneFailureStep(rec.kind, rec.loadId),
          written.map(_ => ()),
          nextAction
        )
      )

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
            // Every version the table's core contract reads (P11-REPAIR-11): a stored v1 run and a
            // v2 run both load; another contract's version or an unknown one is refused.
            if (table.readsRecordVersion(e.schemaVersion)) Right(())
            else
              Left(
                LoadRefusal(
                  RefusalCode.ENTRY_SCHEMA_MISMATCH,
                  s"$a.schemaVersion",
                  s"${e.name} holds ${table.readableRecordVersions.mkString(" or ")}, " +
                    s"the entry says ${e.schemaVersion}"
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
                if (SchemaVersions.SemanticSummary.supports(e.schemaVersion)) Right(())
                else
                  Left(
                    LoadRefusal(
                      RefusalCode.ENTRY_SCHEMA_MISMATCH,
                      a,
                      s"${e.schemaVersion} is not " +
                        SchemaVersions.SemanticSummary.readable.toVector.sorted.mkString(" or ")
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
                    val held = new HeldLeases(lease)
                    releasedWhenStopped(ledger, graph, held) {
                      bindContent(ledger, m) match {
                        case Right(_) =>
                          write(location, m, inputs, p, Writers(ledger, graph, active), held)
                        // Nothing but the run step was written; the lease is released PARTIAL
                        // and the next pass is refused by checkContent.
                        case Left(r) =>
                          val released =
                            RunLoader.releasing(
                              held.release(ledger, RunLedger.Partial, r.toString)
                            )
                          report(
                            runId,
                            RunStatus.PARTIAL,
                            Some(m),
                            Vector.empty,
                            Vector.empty,
                            Vector.empty,
                            Some(
                              (r.toString +: released.left.toSeq.map(_.toString)).mkString("; ")
                            ),
                            released.map(_.version).getOrElse(held.run.version)
                          )
                      }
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

  /** Writes the withheld-by-cap list of the vector entry (P15-WO-15): one `RejectedRecord` per
    * withheld line, in manifest order, reason `VectorCap.WithheldReason`, content-addressed at
    * `S3Layout.loadCapWithheld` (create-only; the same subset gives the same key and bytes, so a
    * later pass writes nothing new). Nothing is written when nothing is withheld. Returns the URI.
    */
  private def writeCapWithheld(
      m: RunManifests,
      e: LoadEntry,
      output: String,
      sel: VectorCap.Selection
  ): Either[StorageError, Option[String]] =
    if (sel.withheld.isEmpty) Right(None)
    else {
      val why =
        s"${VectorCap.describe(sel.cap)}: ${sel.selected} of ${sel.candidates} candidates loaded; " +
          "this line is not embedded and not written"
      val rs = sel.withheld.map(w =>
        RejectedRecord(
          m.load.runId,
          e.target.toString,
          e.name,
          e.format.toString,
          e.schemaVersion,
          w.line.file.key.uri,
          w.line.number,
          w.key,
          VectorCap.WithheldReason,
          if (w.repeat) s"$why (an identical repeat of a withheld line)" else why,
          output,
          m.load.provenance.sourceDataset.id,
          m.load.provenance.sourceVersion,
          LoaderRuleVersion
        )
      )
      val text = rs.map(r => ScholarPickler.write(r)).mkString("", "\n", "\n")
      val bytes = text.getBytes(StandardCharsets.UTF_8)
      val sha = RunFiles.sha256(bytes)
      for {
        key <- S3Layout.loadCapWithheld(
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

  /** The stored submit-attempt steps of `kind`, in order. */
  private def attemptStepsOf(
      ledger: RunLedger,
      runId: String,
      kind: String
  ): Either[String, Vector[(String, LedgerEntry)]] = {
    var out = Vector.empty[(String, LedgerEntry)]
    var err: Option[String] = None
    var done = false
    while (!done && err.isEmpty && out.size < RunLedger.MaxSubmitAttemptSteps) {
      val name = RunLedger.neptuneSubmitStep(kind, out.size + 1)
      ledger.get(runId, name) match {
        case Left(e)        => err = Some(s"ledger: ${e.message}")
        case Right(None)    => done = true
        case Right(Some(e)) => out :+= (name -> e)
      }
    }
    err.toLeft(out)
  }

  /** One open submit attempt: its RunLedger step, the stored entry and its record. */
  private type OpenAttempt = (String, LedgerEntry, SubmitAttemptRecord)

  /** A late load the scan found and recorded: the attempt step, its stored entry, the record as now
    * stored (RECONCILED, `loadIds` the loads found) and the status read for each load.
    */
  private final case class LateFound(
      step: String,
      entry: LedgerEntry,
      rec: SubmitAttemptRecord,
      states: Vector[GraphLoadStatus]
  )

  /** What one scan did: the loads found and recorded, and every other open attempt with its result
    * on that listing.
    */
  private final case class LateScanned(
      found: Vector[LateFound],
      rest: Vector[(String, LedgerEntry, SubmitAttemptRecord, SubmitReconcile.Result)]
  )

  /** The late-acceptance watch of one pass (`storage-loader/8`, P11-REPAIR-20, R19-b1): reads the
    * open submit attempts of EVERY kind and records what a listing shows for them. `note` adds the
    * load IDs the pass has recorded (the Neptune steps' load IDs as read at the start of the
    * Neptune phase, and every ID accepted or adopted since), so a scan does not take the run's own
    * loads for late ones. From `storage-loader/9` (P11-REPAIR-22, review finding P11-R3-01) every
    * scan also takes as the run's own the load IDs of EVERY attempt step (RECONCILED ones
    * included), not only those of the open ones.
    */
  private final class LateWatch(ledger: RunLedger, runId: String) {
    private var noted = Set.empty[String]
    def note(ids: IterableOnce[String]): Unit = noted ++= ids

    private def record(e: LedgerEntry): Option[SubmitAttemptRecord] =
      Contracts.parse[SubmitAttemptRecord](e.detail)(using SubmitAttemptRecord.rw).toOption

    /** Every attempt step of the run, every kind, with its record when readable. */
    def attempts(): Either[String, Vector[(String, LedgerEntry, Option[SubmitAttemptRecord])]] =
      NeptuneCsvKind.values.toVector
        .map(S3Layout.kindSegment)
        .foldLeft[Either[String, Vector[(String, LedgerEntry, Option[SubmitAttemptRecord])]]](
          Right(Vector.empty)
        ) { (acc, kind) =>
          acc.flatMap(done =>
            attemptStepsOf(ledger, runId, kind)
              .map(steps => done ++ steps.map((n, e) => (n, e, record(e))))
          )
        }

    /** The open attempts (UNKNOWN or NOT_ACCEPTED); `Left` when an open step holds no record. */
    def open(
        all: Vector[(String, LedgerEntry, Option[SubmitAttemptRecord])]
    ): Either[String, Vector[(String, LedgerEntry, SubmitAttemptRecord)]] = {
      val states = Set(SubmitOutcome.UNKNOWN.toString, SubmitOutcome.NOT_ACCEPTED.toString)
      all
        .filter((_, e, _) => states(e.status))
        .foldLeft[Either[String, Vector[(String, LedgerEntry, SubmitAttemptRecord)]]](
          Right(Vector.empty)
        ) {
          case (Left(w), _)                  => Left(w)
          case (Right(_), (n, _, None))      => Left(s"ledger: $n holds no attempt record")
          case (Right(acc), (n, e, Some(r))) => Right(acc :+ (n, e, r))
        }
    }

    /** The IDs the run has recorded: noted ones and every attempt step's (`all`: every attempt step
      * of the run as `attempts()` reads it, RECONCILED ones included, not only the open ones;
      * `storage-loader/9`, P11-REPAIR-22, review finding P11-R3-01).
      */
    private def known(
        all: Vector[(String, LedgerEntry, Option[SubmitAttemptRecord])]
    ): Set[String] =
      noted ++ all.flatMap((_, e, r) => e.loadId.toVector ++ r.toVector.flatMap(_.ownLoadIds))

    /** Scans `listing` against `open` (`SubmitReconcile.scan`) and records every load found in its
      * attempt step (RECONCILED, the step's own set hash). `all` is every attempt step of the run
      * (`attempts()`): a load ID any of them holds is the run's own and never a late load of an
      * open attempt, even when no Neptune step holds it any more (`storage-loader/9`,
      * P11-REPAIR-22, P11-R3-01). `where` names the listing in the detail. `Left` only on a ledger
      * error (a recorded find stays recorded).
      */
    def scan(
        listing: Vector[String],
        all: Vector[(String, LedgerEntry, Option[SubmitAttemptRecord])],
        open: Vector[(String, LedgerEntry, SubmitAttemptRecord)],
        alsoKnown: Set[String],
        where: String
    ): Either[String, LateScanned] = {
      val watched = open.map((n, _, r) =>
        SubmitReconcile.Watched(
          n,
          r.attempt.source,
          r.listedBefore.toVector.flatten.toSet ++ r.checkedThrough.toVector.flatten
        )
      )
      val got = SubmitReconcile.scan(
        ports.graph,
        settings.retry,
        sleeper,
        listing,
        watched,
        known(all) ++ alsoKnown
      )
      open.foldLeft[Either[String, LateScanned]](Right(LateScanned(Vector.empty, Vector.empty))) {
        case (Left(w), _)            => Left(w)
        case (Right(acc), (n, e, r)) =>
          got.results.get(n) match {
            case Some(SubmitReconcile.Result.Found(ids)) =>
              val a = r.attempt.copy(
                outcome = SubmitOutcome.RECONCILED,
                loadIds = ids,
                detail = s"accepted late: found in $where: ${ids.mkString(", ")}"
              )
              val stored = r.copy(attempt = a)
              ledger
                .record(
                  runId,
                  n,
                  SubmitOutcome.RECONCILED.toString,
                  e.contentHash,
                  ScholarPickler.write(stored),
                  ids.headOption
                )
                .left
                .map(err => s"ledger: ${err.message}")
                .map { _ =>
                  noted ++= ids
                  acc.copy(found =
                    acc.found :+ LateFound(n, e, stored, ids.flatMap(got.statuses.get))
                  )
                }
            case Some(other) => Right(acc.copy(rest = acc.rest :+ (n, e, r, other)))
            case None        =>
              Right(
                acc.copy(rest =
                  acc.rest :+ (n, e, r, SubmitReconcile.Result.Unresolved("not scanned"))
                )
              )
          }
      }
    }

    /** Stores `listing` as the `checkedThrough` of a NOT_ACCEPTED attempt the final listing
      * decided.
      */
    def checked(
        n: String,
        e: LedgerEntry,
        r: SubmitAttemptRecord,
        listing: Vector[String]
    ): Either[String, Unit] =
      if (r.checkedThrough.contains(listing)) Right(())
      else
        ledger
          .record(
            runId,
            n,
            e.status,
            e.contentHash,
            ScholarPickler.write(r.copy(checkedThrough = Some(listing))),
            e.loadId
          )
          .left
          .map(err => s"ledger: ${err.message}")
          .map(_ => ())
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
    * From `storage-loader/13` (P15-WO-48) a FAILED load is first recorded in its create-only
    * `neptune-failure#<kind>#<loadId>` step with Neptune's bounded error detail and logged
    * (`neptune_load_failed`); a failure that cannot be recorded is not resubmitted, and with
    * `LoadSettings.resubmitFailedLoads` off none is.
    *
    * `hold` renews the run lease and the graph-writer lease; it runs before every submit and every
    * status poll (review round 11 N3). When it fails, nothing more is submitted, polled or recorded
    * for this set.
    *
    * Unknown submit outcomes (P11-REPAIR-06, review finding P11-R1-07): the loader API takes no
    * client token, so a submit that fails with a transient error may still have been accepted. It
    * is never retried blindly: the attempt is recorded in a `neptune-submit#<kind>#<nnn>` ledger
    * step, the Neptune step moves to `SUBMIT_UNKNOWN`, and `SubmitReconcile` decides from the load
    * listing taken before the submit and one taken after it. An accepted load found that way is
    * recorded, reported and polled like a returned one; a proven non-acceptance is resubmitted
    * within the retry bound; an unresolved outcome stops the set (FAILED, run PARTIAL) and the next
    * pass reconciles the stored attempt before it submits anything for the folder.
    *
    * Late acceptance and superseded sets (`storage-loader/7`, P11-REPAIR-17, review finding
    * P11-R2-01): Neptune may register a timed-out submit after the reconciliation listing. A
    * SUBMIT_UNKNOWN step left by another set hash is reconciled against its own folder before the
    * current set is submitted (`supersededUnknown`).
    *
    * Every listing is checked against every folder (`storage-loader/8`, P11-REPAIR-20, R19-b1): the
    * listing taken before ANY submit of the pass (`lateCheck`) and a final listing after the pass's
    * last submit (`RunLoader.write`, `lateSweep`) are both scanned (`SubmitReconcile.scan`) against
    * every open attempt (UNKNOWN or NOT_ACCEPTED) of the run, of every folder and set hash, not
    * only the folder about to be submitted.
    *
    * Guarantee: a load of a folder that Neptune shows in any of those listings, newer than the
    * pre-submit listing of an open attempt of that folder and not yet recorded by the run (held by
    * a Neptune step at the start of the pass, accepted or adopted in the pass, or held by ANY
    * attempt step of the run, RECONCILED ones included: `storage-loader/9`, P11-REPAIR-22), is
    * recorded in that attempt step (RECONCILED, detail "accepted late: found in ..."), reported in
    * `neptuneLoadIds` and `neptuneSubmitAttempts` of the pass, and polled until Neptune reports it
    * COMPLETED or FAILED; until then the run is PARTIAL. Found before a submit of its own folder,
    * it is adopted instead of the submit (unless Neptune already reports it FAILED). The run is
    * COMPLETED only after a final listing, taken after the pass's last submit, reached back past
    * the pre-submit listing (or the last such final listing) of every NOT_ACCEPTED attempt and
    * showed no unrecorded load of its folder; a final listing that fails or cannot reach back keeps
    * the run PARTIAL with the reason in the ledger. Remaining window: a load that Neptune registers
    * after the final listing of the pass that completes the run; and a load registered between a
    * listing and the submit right after it still lets that submit go ahead (found later).
    *
    * Returns the outcome, every load ID accepted for the set in this pass (and late loads of other
    * folders found by its listings), and every submit attempt.
    */
  private def neptuneSet(
      ledger: RunLedger,
      runId: String,
      set: NeptuneLoad.StagedSet,
      dependency: Either[String, Vector[String]],
      hold: () => Option[LoadRefusal],
      watch: LateWatch
  ): (KindOutcome, Vector[String], Vector[NeptuneSubmitAttempt]) = {
    val kind = S3Layout.kindSegment(set.kind)
    val step = RunLedger.neptuneStep(kind)
    var submitted = Vector.empty[String]
    var attempts = Vector.empty[NeptuneSubmitAttempt]
    // Open NOT_ACCEPTED attempts of this folder and the load ID a direct submit returned
    // (`storage-loader/10`, P11-R4-01); written by `noteAccepted` after the Neptune step.
    var toNote = Vector.empty[(OpenAttempt, String)]
    val prior = ledger.get(runId, step)
    // The load ID the Neptune step holds now; kept when the step moves to SUBMIT_UNKNOWN.
    var stepLoadId: Option[String] = prior.toOption.flatten.flatMap(_.loadId)

    def ledgerError(e: StorageError) = s"ledger: ${e.message}"

    def recordSubmitted(request: String, id: String): Either[String, String] =
      ledger
        .record(runId, step, RunLedger.Submitted, set.setHash, request, Some(id))
        .left
        .map(ledgerError)
        .map { _ =>
          stepLoadId = Some(id); id
        }

    def recordAttempt(
        name: String,
        rec: SubmitAttemptRecord,
        hash: String = set.setHash
    ): Either[String, Unit] =
      ledger
        .record(
          runId,
          name,
          rec.attempt.outcome.toString,
          hash,
          ScholarPickler.write(rec),
          rec.attempt.loadIds.headOption
        )
        .left
        .map(ledgerError)
        .map(_ => ())

    def attemptRecord(e: LedgerEntry): Option[SubmitAttemptRecord] =
      Contracts.parse[SubmitAttemptRecord](e.detail)(using SubmitAttemptRecord.rw).toOption

    /** The stored submit-attempt steps of this kind, in order (read only on the unknown path). */
    def attemptSteps(): Either[String, Vector[(String, LedgerEntry)]] =
      attemptStepsOf(ledger, runId, kind)

    /** Every load ID this run has recorded for the folder (the reconciliation's `known`). */
    def knownIds(steps: Vector[(String, LedgerEntry)]): Set[String] =
      stepLoadId.toSet ++ submitted ++ steps.flatMap { (_, e) =>
        e.loadId.toVector ++ attemptRecord(e).toVector.flatMap(_.ownLoadIds)
      }

    /** Reconciles the attempt stored in step `name`: `Right(Some(id))` adopts the accepted load
      * `id`; `Right(None)` means Neptune accepted nothing (the caller may submit again); `Left`
      * means the outcome is still unknown, or the ledger failed, and nothing may be submitted.
      */
    def resolve(
        name: String,
        rec: SubmitAttemptRecord,
        known: Set[String],
        hash: String = set.setHash
    ): Either[String, Option[String]] =
      SubmitReconcile.reconcile(
        ports.graph,
        settings.retry,
        sleeper,
        rec.attempt.source,
        known,
        rec.listedBefore
      ) match {
        case SubmitReconcile.Result.Found(ids) =>
          val a = rec.attempt.copy(
            outcome = SubmitOutcome.RECONCILED,
            loadIds = ids,
            detail = s"accepted load(s) found in the load listing: ${ids.mkString(", ")}"
          )
          submitted ++= ids.filterNot(submitted.contains)
          attempts :+= a
          recordAttempt(name, rec.copy(attempt = a), hash).map(_ => Some(ids.head))
        case SubmitReconcile.Result.NotAccepted(d) =>
          val a = rec.attempt.copy(outcome = SubmitOutcome.NOT_ACCEPTED, detail = d)
          attempts :+= a
          recordAttempt(name, rec.copy(attempt = a), hash).map(_ => None)
        case SubmitReconcile.Result.Unresolved(why) =>
          attempts :+= rec.attempt.copy(detail = s"unresolved: $why")
          Left(
            s"submit outcome unknown for ${rec.attempt.source} (RunLedger step $name): $why; " +
              "the folder is not submitted again until the attempt is reconciled"
          )
      }

    /** The late-acceptance check before a submit of the folder `source` (P11-REPAIR-17; from
      * `storage-loader/8`, P11-REPAIR-20, across every folder). One listing is taken and scanned
      * (`LateWatch.scan`) against every open attempt of the run. Every load found, of any folder,
      * is recorded (RECONCILED, "accepted late"), added to this set's reported attempts and load
      * IDs, and polled by the final sweep. A load found for `source` that Neptune does not report
      * FAILED is adopted (the newest): the caller polls it and does not submit. While an open
      * NOT_ACCEPTED attempt of `source` cannot be decided (the listing failed or does not reach
      * back, a status failed), an open step is unreadable, or the ledger fails, nothing is
      * submitted. Open attempts of other folders that cannot be decided do not stop this submit:
      * the final sweep decides them.
      *
      * Returns `Left(why)` (do not submit), `Right(Left((id, request)))` (a late load adopted, with
      * the request as sent), or `Right(Right((before, open)))`: submit, and store `before` with the
      * attempt (this listing; `None` when it failed and `source` has no NOT_ACCEPTED attempt).
      * `open` holds the NOT_ACCEPTED attempts of `source` this check left open; a load ID the
      * submit then returns directly is noted in each of them (`noteAccepted`, `storage-loader/10`,
      * P11-R4-01).
      */
    def lateCheck(
        source: String
    ): Either[String, Either[(String, String), (Option[Vector[String]], Vector[OpenAttempt])]] = {
      val stopped = s"late-acceptance check before the submit of $source: "
      val notAccepted = SubmitOutcome.NOT_ACCEPTED.toString
      watch
        .attempts()
        .flatMap(all => watch.open(all).map(all -> _))
        .left
        .map(stopped + _)
        .flatMap { (all, open) =>
          val listing = SubmitReconcile.listing(ports.graph, settings.retry, sleeper)
          val mine = open.filter((_, e, r) => r.attempt.source == source && e.status == notAccepted)
          (open.isEmpty, listing) match {
            case (true, _)                     => Right(Right((listing, Vector.empty)))
            case (false, None) if mine.isEmpty => Right(Right((None, Vector.empty)))
            case (false, None)                 =>
              Left(
                stopped + "load jobs not listed; the folder is not submitted again until it is " +
                  "checked"
              )
            case (false, Some(ls)) =>
              watch
                .scan(
                  ls,
                  all,
                  open,
                  submitted.toSet ++ stepLoadId,
                  s"the load listing taken before the submit of $source"
                )
                .left
                .map(stopped + _)
                .flatMap { out =>
                  out.found.foreach { lf =>
                    attempts :+= lf.rec.attempt
                    submitted ++= lf.rec.attempt.loadIds.filterNot(submitted.contains)
                  }
                  val adoptable = out.found
                    .filter(_.rec.attempt.source == source)
                    .flatMap(lf =>
                      lf.states
                        .filter(_.state != GraphLoadState.FAILED)
                        .map(_.loadId -> lf.rec.request)
                    )
                    .sortBy((id, _) => ls.indexOf(id))
                  val undecided = out.rest.collect {
                    case (n, e, r, SubmitReconcile.Result.Unresolved(why))
                        if r.attempt.source == source && e.status == notAccepted =>
                      s"RunLedger step $n (NOT_ACCEPTED): $why"
                  }
                  val stillOpen = out.rest.collect {
                    case (n, e, r, SubmitReconcile.Result.NotAccepted(_))
                        if r.attempt.source == source && e.status == notAccepted =>
                      (n, e, r)
                  }
                  adoptable.headOption match {
                    case Some(a)                    => Right(Left(a))
                    case None if undecided.nonEmpty =>
                      Left(
                        stopped + undecided
                          .mkString("; ") + "; the folder is not submitted again " +
                          "until it is checked"
                      )
                    case None => Right(Right((Some(ls), stillOpen)))
                  }
                }
          }
        }
    }

    /** A submit failed with a transient error: record the attempt, then reconcile it. */
    def unknown(
        req: GraphLoadRequest,
        mode: LoadMode,
        attempt: Int,
        error: StorageError,
        before: Option[Vector[String]]
    ): Either[String, Option[String]] =
      attemptSteps().flatMap { steps =>
        val n = steps.size + 1
        if (n > RunLedger.MaxSubmitAttemptSteps)
          Left(s"more than ${RunLedger.MaxSubmitAttemptSteps} unknown-outcome submits of $kind")
        else {
          val name = RunLedger.neptuneSubmitStep(kind, n)
          val rec = SubmitAttemptRecord(
            NeptuneSubmitAttempt(
              kind,
              req.source,
              mode.toString,
              attempt,
              SubmitOutcome.UNKNOWN,
              Vector.empty,
              error.message,
              Some(name),
              "transient submit error: Neptune may have accepted the job"
            ),
            NeptuneLoad.requestJson(req),
            before
          )
          for {
            _ <- recordAttempt(name, rec)
            _ <- ledger
              .record(runId, step, RunLedger.SubmitUnknown, set.setHash, name, stepLoadId)
              .left
              .map(ledgerError)
            r <- resolve(name, rec, knownIds(steps))
          } yield r
        }
      }

    /** Submits `req` until Neptune accepts it, a permanent error, an unresolved unknown outcome or
      * the retry bound; a transient error is retried only after the reconciliation proved that
      * Neptune accepted nothing. Returns the accepted load ID.
      */
    def accept(req: GraphLoadRequest, mode: LoadMode): Either[String, (String, String)] = {
      val sent = NeptuneLoad.requestJson(req)
      var attempt = 0
      var out: Option[Either[String, (String, String)]] = None
      while (out.isEmpty) {
        attempt += 1
        val stop =
          if (attempt == 1) None
          else { sleeper.sleep(settings.retry.delayBefore(attempt)); hold() }
        stop match {
          case Some(s) => out = Some(Left(s"not submitted again: $s"))
          case None    =>
            lateCheck(req.source) match {
              case Left(why)                         => out = Some(Left(why))
              case Right(Left(adopted))              => out = Some(Right(adopted))
              case Right(Right((before, stillOpen))) =>
                val base = NeptuneSubmitAttempt(
                  kind,
                  req.source,
                  mode.toString,
                  attempt,
                  SubmitOutcome.ACCEPTED,
                  Vector.empty,
                  "",
                  None,
                  ""
                )
                ports.graph.submit(req) match {
                  case Right(id) =>
                    attempts :+= base.copy(
                      loadIds = Vector(id),
                      detail = "Neptune returned a load ID"
                    )
                    submitted :+= id
                    toNote = stillOpen.map(a => a -> id)
                    out = Some(Right((id, sent)))
                  case Left(e) if !e.retryable =>
                    attempts :+= base.copy(
                      outcome = SubmitOutcome.REFUSED,
                      error = e.message,
                      detail = "permanent error: not accepted"
                    )
                    out = Some(Left(s"submit failed: ${e.message}"))
                  case Left(e) =>
                    unknown(req, mode, attempt, e, before) match {
                      case Left(why)       => out = Some(Left(why))
                      case Right(Some(id)) => out = Some(Right((id, sent)))
                      case Right(None) if attempt >= settings.retry.maxAttempts =>
                        out = Some(
                          Left(
                            s"submit failed: ${e.message} (after $attempt attempts; " +
                              "Neptune accepted none)"
                          )
                        )
                      case Right(None) => ()
                    }
                }
            }
        }
      }
      out.get
    }

    /** `storage-loader/10` (P11-R4-01): records the load ID a submit returned directly in every
      * NOT_ACCEPTED attempt of the same folder the check before it left open (`acceptedAfter`), so
      * the ID stays the run's own after the Neptune step moves on to another load. Runs after the
      * Neptune step holds the ID; a ledger failure fails the set (the run stays PARTIAL and the
      * next pass polls the load the Neptune step holds).
      */
    def noteAccepted(): Either[String, Unit] = {
      val due = toNote
      toNote = Vector.empty
      due.foldLeft[Either[String, Unit]](Right(())) { case (acc, (a, id)) =>
        acc.flatMap(_ => noteIn(a, id))
      }
    }

    /** Adds `id` to the `acceptedAfter` of the open attempt `a`; nothing is written when the record
      * already holds it (idempotent).
      */
    def noteIn(a: OpenAttempt, id: String): Either[String, Unit] = {
      val (n, e, r) = a
      val ids = r.acceptedAfter.toVector.flatten
      if (ids.contains(id)) Right(())
      else
        ledger
          .record(
            runId,
            n,
            e.status,
            e.contentHash,
            ScholarPickler.write(r.copy(acceptedAfter = Some(ids :+ id))),
            e.loadId
          )
          .left
          .map(err => s"ledger: ${err.message} (noting $id in $n)")
          .map(_ => ())
    }

    /** P13B-R4-04 (closes the window left in the P11-R4-01 fix): `noteAccepted` runs after the
      * Neptune step records a directly returned load ID, so a failed note write, or a process stop
      * between the two writes, left an ID that only the Neptune step held. Once the step moved on
      * (a FAILED load resubmitted with RESUME), no later pass knew the ID, and a scan could take it
      * for a late load of an older NOT_ACCEPTED attempt of the folder.
      *
      * So before anything else for the set (before any listing is scanned and before the step can
      * move on), the load ID the Neptune step holds, when no attempt step of this kind owns it
      * (`loadId` or `ownLoadIds`), is noted in every open NOT_ACCEPTED attempt of the same folder
      * (an attempt step of this kind with the step's set hash). Idempotent: an attempt that already
      * holds the ID is not written (`noteIn`), and an owned ID writes nothing. The leases are
      * renewed before a write. A ledger error or a lost lease fails the set before anything is
      * submitted; the step keeps the ID, so the next pass repairs it again.
      */
    def noteHeld(): Either[String, Unit] =
      prior match {
        case Right(Some(e)) if e.loadId.isDefined =>
          val id = e.loadId.get
          val notAccepted = SubmitOutcome.NOT_ACCEPTED.toString
          attemptSteps().flatMap { steps =>
            val recs = steps.map((n, x) => (n, x, attemptRecord(x)))
            val owned =
              recs.exists((_, x, r) => x.loadId.contains(id) || r.exists(_.ownLoadIds.contains(id)))
            val due = recs.collect {
              case (n, x, Some(r))
                  if x.status == notAccepted && x.contentHash == e.contentHash &&
                    !r.ownLoadIds.contains(id) =>
                (n, x, r)
            }
            if (owned || due.isEmpty) Right(())
            else
              hold() match {
                case Some(stop) => Left(s"load $id held by $step not noted: $stop")
                case None       =>
                  due.foldLeft[Either[String, Unit]](Right(()))((acc, a) =>
                    acc.flatMap(_ => noteIn(a, id))
                  )
              }
          }
        case _ => Right(())
      }

    def submit(mode: LoadMode, note: String): KindOutcome =
      (dependency, dependency.toOption.flatMap(_ => hold())) match {
        case (Left(why), _)         => KindOutcome.Failed(why)
        case (Right(_), Some(stop)) => KindOutcome.Failed(s"not submitted: $stop")
        case (Right(deps), None)    =>
          val req = NeptuneLoad.request(settings, set.folder, mode, deps)
          accept(req, mode)
            .flatMap((id, request) => recordSubmitted(request, id))
            .flatMap(id => noteAccepted().map(_ => id)) match {
            case Left(why) => KindOutcome.Failed(why)
            case Right(id) => poll(id, resubmitted = mode == LoadMode.RESUME, note)
          }
      }

    /** The Neptune step is SUBMIT_UNKNOWN: reconcile its attempt before anything is submitted. */
    def resumeUnknown(e: LedgerEntry): KindOutcome =
      hold() match {
        case Some(stop) => KindOutcome.Failed(s"unknown-outcome submit not reconciled: $stop")
        case None       =>
          (for {
            steps <- attemptSteps()
            named <- steps
              .find(_._1 == e.detail)
              .toRight(s"ledger: the attempt step ${e.detail} named by $step is missing")
            rec <- attemptRecord(named._2).toRight(s"ledger: ${e.detail} holds no attempt record")
            mode <- LoadMode.values
              .find(_.toString == rec.attempt.mode)
              .toRight(s"ledger: ${e.detail} names the mode ${rec.attempt.mode}")
          } yield (steps, named._2, rec, mode)) match {
            case Left(why)                        => KindOutcome.Failed(why)
            case Right((steps, entry, rec, mode)) =>
              val note = s"after the unknown-outcome submit ${e.detail}"
              def adopt(id: String): KindOutcome =
                recordSubmitted(rec.request, id)
                  .fold(KindOutcome.Failed(_), poll(_, mode == LoadMode.RESUME, note))
              entry.status match {
                case s if s == SubmitOutcome.UNKNOWN.toString =>
                  resolve(e.detail, rec, knownIds(steps)) match {
                    case Left(why)       => KindOutcome.Failed(why)
                    case Right(Some(id)) => adopt(id)
                    case Right(None)     => submit(mode, s"submitted again $note was not accepted")
                  }
                case s if s == SubmitOutcome.RECONCILED.toString && rec.attempt.loadIds.nonEmpty =>
                  attempts :+= rec.attempt
                  submitted ++= rec.attempt.loadIds.filterNot(submitted.contains)
                  adopt(rec.attempt.loadIds.head)
                case s if s == SubmitOutcome.NOT_ACCEPTED.toString =>
                  attempts :+= rec.attempt
                  submit(mode, s"submitted again $note was not accepted")
                case other =>
                  KindOutcome.Failed(s"ledger: the attempt step ${e.detail} has status $other")
              }
          }
      }

    /** The Neptune step is SUBMIT_UNKNOWN for another set hash (P11-REPAIR-17, review finding
      * P11-R2-01 second part): the staged set changed since the unknown-outcome submit (the
      * relationships set gains AFFILIATED_WITH once its enrichment is curated). Decision: the
      * stored attempt is reconciled against its OWN folder, listing and set hash before anything
      * else. A load found that way is recorded in the attempt step (RECONCILED, the old set hash)
      * and reported. It is not the load of record of any set and is not polled here; the final
      * sweep of the pass (`lateSweep`) polls it, like every RECONCILED load that is not a set's
      * load of record, until Neptune reports it COMPLETED or FAILED (at most `statusPolls` times;
      * still running keeps the run PARTIAL). The current set is then submitted NEW as for any other
      * set change. A proven non-acceptance (or an attempt already RECONCILED or NOT_ACCEPTED) also
      * lets the current set be submitted. While the attempt stays unresolved, or its step cannot be
      * read, nothing is submitted: the set is FAILED, the run PARTIAL, and the Neptune step keeps
      * SUBMIT_UNKNOWN with the old hash, so the next pass reconciles the attempt again instead of
      * forgetting it.
      */
    def supersededUnknown(e: LedgerEntry): KindOutcome = {
      val what =
        s"the unknown-outcome submit ${e.detail} of the superseded $kind set ${e.contentHash}"
      hold() match {
        case Some(stop) => KindOutcome.Failed(s"$what is not reconciled: $stop")
        case None       =>
          val settled = for {
            steps <- attemptSteps()
            named <- steps
              .find(_._1 == e.detail)
              .toRight(s"ledger: the attempt step ${e.detail} named by $step is missing")
            rec <- attemptRecord(named._2).toRight(s"ledger: ${e.detail} holds no attempt record")
            _ <- named._2.status match {
              case s if s == SubmitOutcome.UNKNOWN.toString =>
                resolve(e.detail, rec, knownIds(steps), named._2.contentHash).map(_ => ())
              case s if s == SubmitOutcome.RECONCILED.toString && rec.attempt.loadIds.nonEmpty =>
                attempts :+= rec.attempt
                submitted ++= rec.attempt.loadIds.filterNot(submitted.contains)
                Right(())
              case s if s == SubmitOutcome.NOT_ACCEPTED.toString =>
                attempts :+= rec.attempt; Right(())
              case other => Left(s"ledger: the attempt step ${e.detail} has status $other")
            }
          } yield ()
          settled match {
            case Left(why) =>
              KindOutcome.Failed(
                s"$what is not reconciled, so the current set is not submitted: $why"
              )
            case Right(()) => submit(LoadMode.NEW, s"submitted after $what was reconciled")
          }
      }
    }

    def poll(id: String, resubmitted: Boolean, note: String): KindOutcome = {
      var outcome: Option[KindOutcome] = None
      var last = "not polled"

      /** P15-WO-48 (`storage-loader/13`): the failure is recorded in its own create-only step
        * first; only then does the Neptune step move to FAILED, the `neptune_load_failed` line go
        * out, and the folder get resubmitted (once, RESUME, unless `resubmitFailedLoads` is off).
        * When the failure cannot be recorded, the Neptune step keeps the load SUBMITTED and nothing
        * is resubmitted, so the next pass reads Neptune's detail again.
        */
      def failed(s: GraphLoadStatus): KindOutcome = {
        val rec = NeptuneFailure
          .record(runId, kind, set.setHash, s, Some(set.folder.uri), "poll", now())
          .copy(loadId = id)
        val summary = NeptuneFailure.summary(rec)
        val fstep = RunLedger.neptuneFailureStep(kind, id)
        val again = !resubmitted && settings.resubmitFailedLoads
        recordFailure(ledger, rec) match {
          case Left(why) =>
            logFailure(rec, Left(why), NoAction)
            KindOutcome.Failed(
              s"load $id FAILED: $summary; not resubmitted: the failure is not recorded in " +
                s"$fstep: $why"
            )
          case Right(written) =>
            ledger
              .record(
                runId,
                step,
                RunLedger.Failed,
                set.setHash,
                s"Neptune FAILED: $summary; failure recorded in $fstep",
                Some(id)
              ) match {
              case Left(e) =>
                logFailure(rec, Right(written), NoAction)
                KindOutcome.Failed(s"ledger: ${e.message}")
              case Right(_) =>
                logFailure(rec, Right(written), if (again) ResubmitAction else NoAction)
                if (resubmitted)
                  KindOutcome.Failed(
                    s"load $id FAILED after a resubmission: $summary (RunLedger $fstep)"
                  )
                else if (!again)
                  KindOutcome.Failed(
                    s"load $id FAILED: $summary (RunLedger $fstep); not resubmitted: " +
                      "resubmitFailedLoads is off"
                  )
                else
                  submit(
                    LoadMode.RESUME,
                    s"resubmitted after load $id FAILED: $summary (RunLedger $fstep)"
                  )
            }
        }
      }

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
              case GraphLoadState.FAILED => outcome = Some(failed(s))
              case other                 => last = other.toString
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

    /** The Neptune step is already FAILED (an earlier pass recorded it and did not resubmit, or a
      * ledger written before `storage-loader/13`). P15-WO-48: before the RESUME resubmit, which
      * overwrites the step, its failure is kept in the create-only failure step: a no-op when the
      * pass that recorded FAILED already wrote it (`storage-loader/13`), else from the step's
      * stored text. With `resubmitFailedLoads` off nothing is resubmitted.
      */
    def failedBefore(e: LedgerEntry): KindOutcome = {
      val id = e.loadId.get
      val fstep = RunLedger.neptuneFailureStep(kind, id)
      val again = settings.resubmitFailedLoads
      val kept: Either[String, Unit] = ledger.get(runId, fstep) match {
        case Left(err)      => Left(s"ledger: ${err.message}")
        case Right(Some(_)) => Right(())
        case Right(None)    =>
          hold() match {
            case Some(stop) => Left(s"not recorded: $stop")
            case None       =>
              val rec = NeptuneFailure.fromStep(runId, kind, e, Some(set.folder.uri), now())
              val written = recordFailure(ledger, rec)
              logFailure(rec, written, if (written.isRight && again) ResubmitAction else NoAction)
              written.map(_ => ())
          }
      }
      kept match {
        case Left(why) =>
          KindOutcome.Failed(
            s"load $id FAILED earlier; not resubmitted: the failure is not recorded in $fstep: $why"
          )
        case Right(()) if !again =>
          KindOutcome.Failed(
            s"load $id FAILED earlier (RunLedger $fstep); not resubmitted: resubmitFailedLoads " +
              "is off"
          )
        case Right(()) =>
          submit(LoadMode.RESUME, s"resubmitted after load $id FAILED (RunLedger $fstep)")
      }
    }

    // P13B-R4-04: the held load ID is noted first (`noteHeld`); a failure stops the set.
    val outcome = prior.left.map(_.message).flatMap(p => noteHeld().map(_ => p)) match {
      case Left(why) => KindOutcome.Failed(why)
      case Right(Some(e)) if e.status == RunLedger.SubmitUnknown && e.contentHash == set.setHash =>
        resumeUnknown(e)
      case Right(Some(e)) if e.status == RunLedger.SubmitUnknown => supersededUnknown(e)
      case Right(Some(e)) if e.contentHash == set.setHash && e.loadId.isDefined =>
        e.status match {
          case RunLedger.Loaded    => KindOutcome.Loaded(e.loadId, before = true)
          case RunLedger.Submitted => poll(e.loadId.get, resubmitted = false, "")
          case RunLedger.Failed    => failedBefore(e)
          case _                   => submit(LoadMode.NEW, "")
        }
      case Right(_) => submit(LoadMode.NEW, "")
    }
    (outcome, submitted, attempts)
  }

  private def write(
      location: RunLocation,
      m: RunManifests,
      inputs: LoadInputs,
      p: Plan,
      w: Writers,
      held: HeldLeases
  ): LoadReport = {
    val runId = m.load.runId
    val ledger = w.ledger
    val reports = scala.collection.mutable.LinkedHashMap
      .empty[(LoadTarget, String, OutputFormat, Option[TimeWindow]), EntryReport]
    val rejectionObjects = Vector.newBuilder[String]
    // Every load ID reported for the pass, once each, in order (storage-loader/8: a late load of
    // one folder may be found while another set is processed and polled again by the sweep).
    var loadIds = Vector.empty[String]
    def addIds(ids: IterableOnce[String]): Unit =
      ids.iterator.foreach(id => if (!loadIds.contains(id)) loadIds :+= id)
    var submitAttempts = Vector.empty[NeptuneSubmitAttempt]
    var failure: Option[String] = None
    def fail(what: String, e: StorageError): Unit = failure =
      failure.orElse(Some(s"$what: ${e.message}"))

    // The run lease is renewed before every write phase; once lost, nothing more is written.
    // `halted`: the graph writer was refused or its lease lost, or the loader thread was
    // interrupted (the dispatcher's `--max-seconds` stop, P15-WO-04); nothing more is written
    // either, but the run lease is still ours and is released with PARTIAL.
    def lease: LedgerEntry = held.run
    var leaseLost: Option[LoadRefusal] = None
    var halted: Option[LoadRefusal] = None
    def stop: Option[LoadRefusal] = leaseLost.orElse(halted)
    def noteInterrupt(): Unit =
      if (Thread.currentThread().isInterrupted) halted = halted.orElse(Some(interrupted))
    def hold(): Boolean = {
      noteInterrupt()
      stop.isEmpty && (ledger.renew(lease, settings.leaseSeconds) match {
        case Right(e) => held.run = e; true
        case Left(r)  => leaseLost = Some(r); false
      })
    }
    def stopped(e: LoadEntry) =
      base(e, EntryStatus.FAILED, s"not written: ${stop.map(_.toString).getOrElse("")}")

    // The graph-writer lease (round 11 N2), held across the Neptune phase only (`held.graph`).
    def holdGraph(): Option[LoadRefusal] =
      if (!hold()) stop
      else
        held.graph match {
          case None    => halted = halted.orElse(Some(graphNotHeld)); halted
          case Some(g) =>
            w.graph.renew(g, settings.leaseSeconds) match {
              case Right(n) => held.graph = Some(n); None
              case Left(r)  => held.graph = None; halted = halted.orElse(Some(r)); halted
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
          held.graph = Some(g)
          stageAndLoad()
          // Free the graph for the next writer; the high-water mark stays on this run. Also after
          // an interrupt (P15-WO-04): the release runs with the interrupt flag cleared.
          held.graph.foreach(g =>
            RunLoader
              .releasing(w.graph.release(g))
              .left
              .foreach(r => failure = failure.orElse(Some(r.toString)))
          )
          held.graph = None
      }

    /** The final late-acceptance sweep of the pass (`storage-loader/8`, P11-REPAIR-20, R19-b1),
      * after every submit of the pass: one listing scanned against every open attempt of the run
      * (every folder and set hash), every load found recorded and reported, every NOT_ACCEPTED
      * attempt the listing decided given that listing as `checkedThrough`, and every late load of
      * the run that is not a set's load of record (the loads of RECONCILED attempt steps) polled
      * until Neptune reports it COMPLETED or FAILED (bounded by `statusPolls`). Anything that keeps
      * a late load possible or unfinished (the listing failed or does not reach back past a
      * NOT_ACCEPTED attempt, a status failed, a late load still queued or running, a ledger error)
      * sets the run failure, so the run is PARTIAL with the reason in its ledger step. A late load
      * that FAILED is reported with its errors and does not keep the run PARTIAL: it is not the
      * load of record of any set. UNKNOWN attempts are only recorded when their load shows;
      * otherwise the next pass reconciles them (their set is FAILED in this pass). No open attempt:
      * no listing.
      */
    def lateSweep(watch: LateWatch, outcomes: Vector[KindOutcome]): Unit = {
      def problem(why: String): Unit =
        failure = failure.orElse(Some(s"Neptune late-acceptance sweep: $why"))
      val ofRecord: Set[String] = outcomes.collect {
        case KindOutcome.Loaded(Some(id), _) => id
        case KindOutcome.Pending(id, _)      => id
      }.toSet
      val notAccepted = SubmitOutcome.NOT_ACCEPTED.toString
      // Reads first; the leases are renewed only before a listing that may lead to a ledger write
      // (and by `pollLate` before every poll), so a pass without attempt steps writes nothing more.
      // Once a lease is lost (the run is PARTIAL anyway) there is no sweep.
      if (stop.isEmpty) watch.attempts() match {
        case Left(why)  => problem(why)
        case Right(all) =>
          watch.open(all) match {
            case Left(why)   => problem(why)
            case Right(open) =>
              var found = Vector.empty[LateFound]
              if (open.nonEmpty && holdGraph().isEmpty)
                SubmitReconcile.listing(ports.graph, settings.retry, sleeper) match {
                  case None =>
                    if (open.exists(_._2.status == notAccepted))
                      problem(
                        "load jobs not listed after the last submit; a late registration of an " +
                          "unknown-outcome submit cannot be excluded"
                      )
                  case Some(ls) =>
                    watch.scan(
                      ls,
                      all,
                      open,
                      Set.empty,
                      "the final load listing of the pass"
                    ) match {
                      case Left(why)  => problem(why)
                      case Right(out) =>
                        found = out.found
                        out.found.foreach { lf =>
                          submitAttempts :+= lf.rec.attempt; addIds(lf.rec.attempt.loadIds)
                        }
                        out.rest.foreach {
                          case (n, e, r, SubmitReconcile.Result.NotAccepted(_))
                              if e.status == notAccepted =>
                            watch.checked(n, e, r, ls).left.foreach(problem)
                          case (n, e, r, SubmitReconcile.Result.Unresolved(why))
                              if e.status == notAccepted =>
                            problem(
                              s"${r.attempt.source} (RunLedger step $n, NOT_ACCEPTED): $why; a " +
                                "late registration cannot be excluded"
                            )
                          case _ => ()
                        }
                    }
                }
              val reconciled = all.collect {
                case (n, e, Some(r)) if e.status == SubmitOutcome.RECONCILED.toString =>
                  (n, e.contentHash, r)
              } ++ found.map(lf => (lf.step, lf.entry.contentHash, lf.rec))
              reconciled
                .flatMap((n, h, r) => r.attempt.loadIds.map(id => (id, n, h, r)))
                .distinctBy(_._1)
                .filterNot(x => ofRecord(x._1))
                .foreach((id, n, h, r) => pollLate(id, n, h, r, problem))
          }
      }
    }

    /** Polls one late load (not a set's load of record) until COMPLETED or FAILED, at most
      * `statusPolls` times, and notes the result on its reported attempt. A FAILED late load is
      * recorded once in its create-only failure step and logged (P15-WO-48, `hash` its attempt
      * step's set hash); a ledger error there is noted and logged but, as before, does not keep the
      * run PARTIAL (the load is not the load of record of any set).
      */
    def pollLate(
        id: String,
        n: String,
        hash: String,
        r: SubmitAttemptRecord,
        problem: String => Unit
    ): Unit = {
      var end: Option[Either[String, GraphLoadStatus]] = None
      var last = "not polled"
      var i = 1
      while (end.isEmpty && i <= settings.statusPolls) {
        if (i > 1) sleeper.sleep(settings.statusPollMillis)
        holdGraph() match {
          case Some(stop) => end = Some(Left(s"not polled further: $stop"))
          case None       =>
            Retry.run(settings.retry, sleeper)(ports.graph.status(id)).result match {
              case Left(e) if e.retryable => last = s"status unavailable: ${e.message}"
              case Left(e)                => end = Some(Left(s"status: ${e.message}"))
              case Right(s)
                  if s.state == GraphLoadState.COMPLETED || s.state == GraphLoadState.FAILED =>
                end = Some(Right(s))
              case Right(s) => last = s.state.toString
            }
        }
        i += 1
      }
      val what = s"late load $id of ${r.attempt.source} (RunLedger step $n)"
      val note = end match {
        case Some(Right(s)) if s.state == GraphLoadState.COMPLETED =>
          s"polled: Neptune COMPLETED, ${s.recordsLoaded} records"
        case Some(Right(s)) =>
          val rec = NeptuneFailure
            .record(runId, r.attempt.kind, hash, s, Some(r.attempt.source), "late-sweep", now())
            .copy(loadId = id)
          val written = recordFailure(ledger, rec)
          logFailure(rec, written, NoAction)
          val where = written.fold(
            why => s"; not recorded: $why",
            _ => s"; RunLedger ${RunLedger.neptuneFailureStep(rec.kind, id)}"
          )
          s"polled: Neptune FAILED: ${NeptuneFailure.summary(rec)}$where (not the load of record " +
            "of any set)"
        case Some(Left(why)) => problem(s"$what: $why"); s"polled: $why"
        case None => problem(s"$what not complete: $last"); s"polled: not complete: $last"
      }
      addIds(Vector(id))
      val at = submitAttempts.lastIndexWhere(a =>
        a.ledgerStep.contains(n) && a.outcome == SubmitOutcome.RECONCILED && a.loadIds.contains(id)
      )
      if (at >= 0)
        submitAttempts = submitAttempts.updated(
          at,
          submitAttempts(at).copy(detail = submitAttempts(at).detail + "; " + note)
        )
      else submitAttempts :+= r.attempt.copy(detail = r.attempt.detail + "; " + note)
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
          val watch = new LateWatch(ledger, runId)
          NeptuneCsvKind.values.foreach(k =>
            ledger
              .get(runId, RunLedger.neptuneStep(S3Layout.kindSegment(k)))
              .toOption
              .flatten
              .flatMap(_.loadId)
              .foreach(id => watch.note(Vector(id)))
          )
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
            val (o, ids, tried) =
              neptuneSet(ledger, runId, set, dependency, () => holdGraph(), watch)
            watch.note(ids)
            addIds(ids)
            submitAttempts ++= tried
            outcomes.update(set.kind, o)
          }
          lateSweep(watch, outcomes.values.toVector)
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

    // P15-WO-15: the run's total vector cap and this pass's (`LoadSettings.vectorCap`). The first
    // capped pass binds its cap to the run (`RunLedger.VectorCapStep`, pinned once) before any
    // vector batch; a pass whose cap differs from the bound one, a pass without a cap of a capped
    // run, and a first capped pass of a run whose vectors an uncapped pass already started (a
    // recorded vector step or any batch step) are refused for the vector entry: nothing is
    // embedded or written, the entry is FAILED and the run PARTIAL. Without a cap and without a
    // binding this is one RunLedger read and nothing else. `prior` is the vector step as read.
    def capBinding(prior: Option[LedgerEntry]): Either[String, Unit] = {
      def storageFailed(err: StorageError): Either[String, Unit] = {
        fail(RunLedger.VectorCapStep, err)
        Left(s"${RunLedger.VectorCapStep}: ${err.message}")
      }
      def other(stored: LedgerEntry, now: String) =
        Left(
          s"the run is bound to ${stored.detail}; this pass has $now, so nothing is embedded or " +
            "written for the vector entry (give every pass of a run the same vector cap)"
        )
      ledger.get(runId, RunLedger.VectorCapStep) match {
        case Left(err)     => storageFailed(err)
        case Right(stored) =>
          (settings.vectorCap, stored) match {
            case (None, None)       => Right(())
            case (None, Some(b))    => other(b, "no vector cap")
            case (Some(n), Some(b)) =>
              if (b.contentHash == VectorCap.bindingHash(n)) Right(())
              else other(b, s"vector cap $n")
            case (Some(n), None) =>
              val started: Either[StorageError, Boolean] =
                if (prior.isDefined) Right(true) else ledger.hasBatchSteps(runId)
              started match {
                case Left(err)   => storageFailed(err)
                case Right(true) =>
                  Left(
                    s"an earlier pass started this run's vector entry without a vector cap; " +
                      s"vector cap $n now would leave its vectors beyond the cap in the index, so " +
                      "nothing is embedded or written for the vector entry (load the run without a " +
                      "cap, or use a new Spark run ID)"
                  )
                case Right(false) =>
                  ledger.pin(
                    runId,
                    RunLedger.VectorCapStep,
                    VectorCap.bindingHash(n),
                    VectorCap.describe(n)
                  ) match {
                    case Left(err)      => storageFailed(err)
                    case Right(None)    => Right(())
                    case Right(Some(b)) => other(b, s"vector cap $n")
                  }
              }
          }
      }
    }

    // The vector entry's write phase, after the lease and the cap binding (`capBinding`).
    def vectorWrite(v: VectorPlan, e: LoadEntry, step: String, output: String): Unit = {
      // Round 11 N4: the embeddings are computed only here, after the lease, and never for a
      // vector step that is already COMPLETED (the case above); within the step, never for an
      // embedding batch already COMPLETED or a text whose embedding is stored (P8-WO-01).
      val prepared0 = VectorLoad.prepare(
        v.lines,
        v.specs,
        v.physical,
        settings,
        runId,
        inputs.renderer
      )
      // P15-WO-15: with a total vector cap only the selected subset is planned and loaded; without
      // one, every prepared line (the storage-loader/11 load).
      val selection = settings.vectorCap.map(n => VectorCap.select(prepared0, n))
      val prepared = selection.fold(prepared0)(_.kept)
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
      // The withheld-by-cap list: the same for every pass of the run (content-addressed).
      val capObj: Either[StorageError, Option[String]] = selection match {
        case Some(sel) if !ing.leaseLost => writeCapWithheld(m, e, output, sel)
        case _                           => Right(None)
      }
      capObj.left.foreach(fail(s"withheld-by-cap list of ${e.name}", _))
      val notInput = ing.rejected.exists((_, r) => !r.reason.inputInvalid)
      val c = ing.counters
      val status =
        if (
          notInput || obj.isLeft || capObj.isLeft || ing.failure.isDefined || c.failed > 0 ||
          ing.leaseLost
        )
          EntryStatus.FAILED
        else if (c.left > 0) EntryStatus.DEFERRED
        else EntryStatus.LOADED
      val capCounters = selection.map(sel =>
        VectorCapCounters(
          sel.cap,
          VectorCap.RuleVersion,
          sel.candidates,
          sel.selected,
          sel.vectorsWithheld,
          sel.linesWithheld,
          capObj.toOption.flatten
        )
      )
      val detail =
        s"vectors written ${ing.written}, unchanged ${ing.unchanged}; text written " +
          s"${ing.textWritten}, unchanged ${ing.textUnchanged}; rejected ${records.size}; " +
          s"batches of ${c.batchSize}: planned ${c.planned}, completed ${c.completed}, " +
          s"skipped ${c.skipped}, failed ${c.failed}, left ${c.left}; embedded ${c.embedded} " +
          s"(${c.embedCalls} provider requests of at most " +
          s"${LoadSettings.embedRequestLimits(settings).maxInputs} texts), reused " +
          s"${c.reused}, stored for reuse ${c.cacheWritten}" +
          (if (c.left > 0 && !ing.leaseLost)
             s"; left for the next pass (maxVectorsPerLoad ${settings.maxVectorsPerLoad})"
           else "") +
          capCounters.fold("")(k =>
            s"; ${VectorCap.describe(k.cap)}: candidates ${k.candidates}, selected " +
              s"${k.selected}, withheld ${k.vectorsWithheldByCap} (lines ${k.linesWithheldByCap})"
          )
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
          duplicatesIdentical = prepared.count((_, o) => o.isInstanceOf[LineOutcome.Folded]).toLong,
          batches = ing.apiCalls,
          retries = ing.retries,
          outputPath = output,
          vectorBatches = Some(c),
          vectorCap = capCounters
        )
      )
    }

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
        case Right(prior)        =>
          capBinding(prior) match {
            case Left(why) =>
              // P15-WO-15: the run's vector cap does not fit this pass; nothing is embedded or
              // written for the vector entry.
              reports.update(
                keyOf(e),
                base(e, EntryStatus.FAILED, why).copy(
                  dataFiles = v.files.data.size,
                  markerFiles = v.files.markers.size,
                  outputPath = output
                )
              )
            case Right(()) => vectorWrite(v, e, step, output)
          }
      }
    }

    p.vectors.foreach(vectorEntry)

    noteInterrupt()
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
    val ids = loadIds
    val tried = submitAttempts
    def result(status: RunStatus, attempt: Long, refusal: Option[String]) =
      report(runId, status, Some(m), entries, ids, rejectionObjects.result(), refusal, attempt)
        .copy(neptuneSubmitAttempts = tried)

    val partialDetail = open.mkString(", ") + failure.map(f => s" failure: $f").getOrElse("")
    // Every release below is conditional on this loader still holding the lease
    // (`RunLedger.releaseHeld`) and runs with the interrupt flag cleared (P15-WO-04).
    leaseLost match {
      // A failed renewal: when the lease is still this loader's after all (the renewal failed
      // for a storage error, or was stored but not acknowledged), it is released PARTIAL now;
      // another loader's lease is left as it is.
      case Some(r) =>
        RunLoader.releasing(
          held.release(ledger, RunLedger.Partial, s"$partialDetail $r".trim)
        ) match {
          case Right(e) =>
            result(
              RunStatus.PARTIAL,
              e.version,
              Some(s"$r; the lease was still held and is released")
            )
          case Left(x) if x.code == RefusalCode.LEASE_LOST =>
            result(RunStatus.PARTIAL, lease.version, Some(r.toString))
          case Left(x) => result(RunStatus.PARTIAL, lease.version, Some(s"$r; $x"))
        }
      case None =>
        def partial(note: Option[String]) =
          RunLoader.releasing(
            held.release(ledger, RunLedger.Partial, partialDetail + note.map(" " + _).getOrElse(""))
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
              RunLoader.releasing(held.release(ledger, RunLedger.Completed, "")) match {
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

  private val interrupted = LoadRefusal(
    RefusalCode.INTERRUPTED,
    "loader",
    "the loader thread was interrupted (the dispatcher's --max-seconds stop); nothing more is " +
      "written and the lease is released"
  )

  /** The leases one pass holds, as last written (P15-WO-04), so every exit can release them. */
  private final class HeldLeases(var run: LedgerEntry) {
    var graph: Option[GraphWriterState] = None
    var runReleased: Boolean = false

    /** `RunLedger.releaseHeld` of the run lease, at most once per pass. `Left` when the lease is
      * not this loader's any more (`LEASE_LOST`) or the ledger failed.
      */
    def release(
        ledger: RunLedger,
        status: String,
        detail: String
    ): Either[LoadRefusal, LedgerEntry] =
      if (runReleased)
        Left(LoadRefusal(RefusalCode.LEASE_LOST, s"RunLedger ${run.runId}", "already released"))
      else
        ledger.releaseHeld(run, status, detail) match {
          case Right(Some(e)) => run = e; runReleased = true; Right(e)
          case Right(None)    =>
            Left(
              LoadRefusal(
                RefusalCode.LEASE_LOST,
                s"RunLedger ${run.runId}",
                "the run step is not held by this loader any more; another loader took over"
              )
            )
          case Left(r) => Left(r)
        }
  }

  /** `body`, and when it ends with a throwable while the thread is interrupted (or with an
    * `InterruptedException`; the dispatcher's `--max-seconds` stop, P15-WO-04): the graph-writer
    * lease and the run lease (PARTIAL) are released, each only while this loader holds it and with
    * the interrupt flag cleared, before the throwable is rethrown unchanged. Any other throwable is
    * a crash: the leases are kept until they expire (the P7 crash model; the adversarial
    * P7LoaderContentionSpec test 5 relies on it). Each release is sent once more when a further
    * interrupt aborts it (`RunLoader.releasing`, P15-WO-04a); a release that still throws is added
    * to the throwable as suppressed, and the run lease is released even when the graph-writer
    * release threw; nothing is swallowed.
    */
  private def releasedWhenStopped[A](ledger: RunLedger, graph: GraphWriter, held: HeldLeases)(
      body: => A
  ): A =
    try body
    catch {
      case t: Throwable
          if t.isInstanceOf[InterruptedException] || Thread.currentThread().isInterrupted =>
        try held.graph.foreach(g => RunLoader.releasing(graph.release(g)))
        catch { case e: Throwable => t.addSuppressed(e) }
        held.graph = None
        try
          RunLoader.releasing(
            held.release(
              ledger,
              RunLedger.Partial,
              s"the load was stopped (${t.getClass.getSimpleName}); the lease is released"
            )
          )
        catch { case e: Throwable => t.addSuppressed(e) }
        throw t
    }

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

object RunLoader {

  /** Builds one `neptune_load_failed` line from the record, the ledger step, whether it was
    * recorded and the next action (`NeptuneFailure.event`, P15-WO-54).
    */
  type FailureEvent = (NeptuneFailureRecord, String, Either[String, Unit], String) => String

  /** `op` with the thread's interrupt flag cleared, the flag set again afterwards when it was set
    * (P15-WO-04): a lease release after the dispatcher's `--max-seconds` interrupt must reach the
    * store (the AWS SDK aborts a call made on an interrupted thread), and the caller still sees the
    * interrupt.
    */
  def uninterrupted[A](op: => A): A = {
    val was = Thread.interrupted()
    try op
    finally if (was) Thread.currentThread().interrupt()
  }

  /** A lease release `op`, run as `uninterrupted` and sent ONCE more, with the flag cleared again,
    * when an interrupt arrived during the first attempt and that attempt did not succeed (it
    * returned `Left` or threw `InterruptedException`; P15-WO-04a, review P15-WO-04 finding 3). The
    * batch dispatcher interrupts a stopped loader thread twice (`fut.cancel(true)`, then
    * `pool.shutdownNow()`), and the second interrupt can abort the release's conditional put. The
    * second attempt's outcome is final (a throwable from it is thrown). Sending a release again
    * never frees another holder's lease: every release is conditional (`IfVersion` on this holder's
    * entry; `RunLedger.releaseHeld` recognises its own release stored by the first attempt, and the
    * graph-writer release of a lease another loader took is refused). A first attempt that
    * succeeds, or fails without an interrupt, is not repeated. The flag is set again afterwards
    * when it was set before or an interrupt arrived meanwhile.
    */
  def releasing[A](op: => Either[LoadRefusal, A]): Either[LoadRefusal, A] = {
    val was = Thread.interrupted()
    var arrived = false
    try {
      val first: Either[InterruptedException, Either[LoadRefusal, A]] =
        try Right(op)
        catch { case e: InterruptedException => Left(e) }
      arrived = Thread.interrupted() || first.isLeft
      first match {
        case Right(r) if r.isRight || !arrived => r
        case _                                 => op
      }
    } finally
      if (was || arrived || Thread.currentThread().isInterrupted)
        Thread.currentThread().interrupt()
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
