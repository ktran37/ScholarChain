package org.scholarchain.storage.load

import org.scholarchain.core.*
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.S3Layout

/** One data record of a Neptune CSV file: its file, one-based record number (the header is record
  * 0) and its cells.
  */
final case class CsvRow(file: DataFile, number: Long, cells: Vector[String])

/** One validated Neptune CSV table (one layout). */
final case class CsvTable(
    entry: LoadEntry,
    layout: NeptuneCsvLayout,
    files: TableFiles,
    rows: Vector[CsvRow]
) {
  private val index = layout.columnNames.zipWithIndex.toMap
  def cell(row: CsvRow, column: String): String = row.cells(index(column))
  def ids: Vector[String] = rows.map(_.cells.head)
}

/** Counters of the AFFILIATED_WITH cross-file re-check. */
final case class AffiliationCheck(mentionMappingRows: Long, canonicalRows: Long)

/** Neptune openCypher CSV: validation with the core file check, the cross-file checks the core
  * check leaves to the loader, staging of the validated bytes, and the bulk-load requests.
  */
object NeptuneLoad {

  /** Node labels of the two endpoints of each relationship layout. */
  val endpoints: Map[String, (String, String)] = Map(
    "AUTHORED" -> ("Researcher", "Work"),
    "PUBLISHED_IN" -> ("Work", "Venue"),
    "COAUTHORED_WITH" -> ("Researcher", "Researcher"),
    "HAS_TOPIC" -> ("Work", "Topic"),
    "AFFILIATED_WITH" -> ("Researcher", "Institution")
  )

  private def refuse(code: RefusalCode, at: String, d: String) = Left(LoadRefusal(code, at, d))

  /** Each file through `NeptuneCsv.validateFile(layout, bytes, graphPolicyVersion)` (strict UTF-8,
    * header, every row and the cross-field rules), the row total against `recordCount`, then `:ID`
    * unique across the part files of the table.
    */
  def validateTable(
      entry: LoadEntry,
      files: TableFiles,
      graphPolicyVersion: String,
      at: String
  ): Either[LoadRefusal, CsvTable] =
    NeptuneCsv.layoutFor(entry.name) match {
      case None => refuse(RefusalCode.ENTRY_NOT_SUPPORTED, at, s"no Neptune layout ${entry.name}")
      case Some(layout) =>
        val parsed = files.data.foldLeft[Either[LoadRefusal, Vector[CsvRow]]](Right(Vector.empty)) {
          case (Left(r), _)       => Left(r)
          case (Right(acc), file) =>
            NeptuneCsv.validateFile(layout, file.bytes, graphPolicyVersion) match {
              case Left(vs) =>
                refuse(RefusalCode.CSV_INVALID, file.key.uri, vs.take(5).mkString("; "))
              case Right(n) =>
                NeptuneCsv.decodeUtf8(file.bytes).flatMap(NeptuneCsv.parse) match {
                  case Left(v)        => refuse(RefusalCode.CSV_INVALID, file.key.uri, v.toString)
                  case Right(records) =>
                    val rows = records.drop(1).zipWithIndex.map((c, i) => CsvRow(file, i + 1L, c))
                    if (rows.size.toLong != n)
                      refuse(
                        RefusalCode.CSV_INVALID,
                        file.key.uri,
                        "row count differs from the check"
                      )
                    else Right(acc ++ rows)
                }
            }
        }
        parsed.flatMap { rows =>
          if (rows.size.toLong != entry.recordCount)
            refuse(
              RefusalCode.RECORD_COUNT_MISMATCH,
              s"$at.recordCount",
              s"the files hold ${rows.size} rows, the manifest says ${entry.recordCount}"
            )
          else
            duplicate(rows.map(r => (r.cells.head, r))) match {
              case Some((id, a, b)) =>
                refuse(
                  RefusalCode.DUPLICATE_ID_ACROSS_FILES,
                  at,
                  s":ID $id is in ${a.file.relativeName} record ${a.number} and " +
                    s"${b.file.relativeName} record ${b.number}"
                )
              case None => Right(CsvTable(entry, layout, files, rows))
            }
        }
    }

  private def duplicate[A](xs: Vector[(String, A)]): Option[(String, A, A)] = {
    val seen = scala.collection.mutable.HashMap.empty[String, A]
    xs.iterator
      .flatMap { (id, a) =>
        seen.get(id) match {
          case Some(first) => Iterator.single((id, first, a))
          case None        => seen.update(id, a); Iterator.empty
        }
      }
      .nextOption()
  }

  /** Run-wide checks (fatal): node `:ID` unique across all node files and relationship `:ID` across
    * all relationship files (Neptune merges equal node IDs and keeps one of equal relationship IDs
    * non-deterministically); every relationship layout's endpoint node layouts are present; every
    * `:START_ID` and `:END_ID` is a node of the expected label.
    */
  def crossCheck(tables: Vector[CsvTable]): Either[LoadRefusal, Unit] = {
    val nodes = tables.filter(_.layout.kind == NeptuneCsvKind.NODE)
    val rels = tables.filter(_.layout.kind == NeptuneCsvKind.RELATIONSHIP)
    def unique(ts: Vector[CsvTable], what: String): Either[LoadRefusal, Unit] =
      duplicate(ts.flatMap(t => t.ids.map(id => (id, t.layout.name)))) match {
        case Some((id, a, b)) =>
          refuse(RefusalCode.DUPLICATE_ID_ACROSS_FILES, what, s":ID $id is in both $a and $b")
        case None => Right(())
      }
    val nodeIds = nodes.map(t => t.layout.name -> t.ids.toSet).toMap
    for {
      _ <- unique(nodes, "nodes")
      _ <- unique(rels, "relationships")
      _ <- rels.foldLeft[Either[LoadRefusal, Unit]](Right(())) { (acc, t) =>
        acc.flatMap { _ =>
          val (startLabel, endLabel) = endpoints(t.layout.name)
          (nodeIds.get(startLabel), nodeIds.get(endLabel)) match {
            case (Some(starts), Some(ends)) =>
              t.rows.find(r =>
                !starts.contains(t.cell(r, ":START_ID")) || !ends.contains(t.cell(r, ":END_ID"))
              ) match {
                case Some(r) =>
                  refuse(
                    RefusalCode.DANGLING_ENDPOINT,
                    s"${r.file.key.uri} record ${r.number}",
                    s"${t.layout.name} ${t.cell(r, ":ID")} joins ${t.cell(r, ":START_ID")} -> " +
                      s"${t.cell(r, ":END_ID")}, not both $startLabel and $endLabel nodes of this run"
                  )
                case None => Right(())
              }
            case _ =>
              refuse(
                RefusalCode.DANGLING_ENDPOINT,
                t.layout.name,
                s"needs the $startLabel and $endLabel node files in the same run"
              )
          }
        }
      }
    } yield ()
  }

  /** COAUTHORED_WITH endpoint and evidence validation against the `edge-support` records of the
    * same run: each edge has exactly `jointPublicationCount` support records, all with its
    * endpoints, window and policy, first and last support year equal to the edge's collaboration
    * years, every representative work among them and every support work a Work node; no support
    * record names an edge that is not in the file.
    */
  def coauthorEvidence(
      coauthored: CsvTable,
      support: Vector[EdgeSupportRecord],
      workIds: Set[String]
  ): Either[LoadRefusal, Long] = {
    val bySupport = support.groupBy(_.edgeId)
    val ids = coauthored.ids.toSet
    def bad(r: CsvRow, d: String) =
      refuse(RefusalCode.COAUTHOR_EVIDENCE_MISMATCH, s"${r.file.key.uri} record ${r.number}", d)
    val rowCheck = coauthored.rows.foldLeft[Either[LoadRefusal, Long]](Right(0L)) { (acc, r) =>
      acc.flatMap { n =>
        val id = coauthored.cell(r, ":ID")
        val a = coauthored.cell(r, ":START_ID")
        val b = coauthored.cell(r, ":END_ID")
        val count = coauthored.cell(r, "jointPublicationCount").toLong
        val ws = coauthored.cell(r, "windowStartYear").toInt
        val we = coauthored.cell(r, "windowEndYear").toInt
        val first = coauthored.cell(r, "firstCollaborationYear").toInt
        val last = coauthored.cell(r, "lastCollaborationYear").toInt
        val policy = coauthored.cell(r, "policyVersion")
        val reps = coauthored.cell(r, "representativeWorkIds").split(",").toVector
        val sup = bySupport.getOrElse(id, Vector.empty)
        val supWorks = sup.map(_.workId).toSet
        if (sup.size.toLong != count)
          bad(r, s"$id has ${sup.size} edge-support records, jointPublicationCount is $count")
        else if (sup.exists(s => s.researcherA != a || s.researcherB != b))
          bad(r, s"$id has edge-support records for another pair")
        else if (
          sup.exists(s =>
            s.window.startYear != ws || s.window.endYear != we || s.policyVersion != policy
          )
        )
          bad(r, s"$id has edge-support records for another window or policy")
        else if (supWorks.size != sup.size) bad(r, s"$id has a repeated supporting work")
        else if (sup.isEmpty || sup.map(_.year).min != first || sup.map(_.year).max != last)
          bad(r, s"$id collaboration years $first-$last differ from its support years")
        else if (!reps.forall(supWorks.contains))
          bad(r, s"$id lists a representative work outside its support set")
        else if (!supWorks.forall(workIds.contains))
          bad(r, s"$id is supported by a work that is not a Work node of this run")
        else Right(n + 1)
      }
    }
    rowCheck.flatMap { n =>
      bySupport.keys.toVector.sorted.find(!ids.contains(_)) match {
        case Some(orphan) =>
          refuse(
            RefusalCode.COAUTHOR_EVIDENCE_MISMATCH,
            "edge-support",
            s"edge-support names $orphan, which is not a COAUTHORED_WITH edge of this run"
          )
        case None => Right(n)
      }
    }
  }

  /** The job-12 invariant text Spark records in `SparkRunManifest.invariantsChecked` for the
    * AFFILIATED_WITH MENTION_MAPPING rule once it includes the Work-position author-ID check
    * (P7-WO- 02b). This literal MIRRORS the end of `LoaderEdgesJob.MentionMappingInvariant` in
    * `modules/spark` (spark-engineer's text, not defined here); if Spark changes that wording, this
    * constant must follow. A shared core constant is a possible later improvement.
    */
  val SparkWorkPositionInvariantJob: String = "loader-edges"
  val SparkWorkPositionInvariantPhrase: String =
    "Work position carries externalIds(source) == sourceAuthorId"

  /** Whether the run manifest shows that Spark ran the Work-position author-ID check (review round
    * 10 finding 1): an older run has the same run ID, rule versions and an empty
    * `invariantFailures` but never ran it, so an empty failure list alone is not enough to load
    * AFFILIATED_WITH.
    */
  def workPositionChecked(run: SparkRunManifest): Either[LoadRefusal, Unit] =
    if (
      run.invariantsChecked.exists(c =>
        c.job == SparkWorkPositionInvariantJob &&
          c.invariant.contains(SparkWorkPositionInvariantPhrase) && c.violations == 0
      )
    ) Right(())
    else
      refuse(
        RefusalCode.WORK_POSITION_CHECK_MISSING,
        "runManifest.invariantsChecked",
        s"no passed $SparkWorkPositionInvariantJob invariant includes " +
          s"'$SparkWorkPositionInvariantPhrase': this run did not run the Spark Work-position " +
          "author-ID check, so AFFILIATED_WITH is not loaded"
      )

  /** The AFFILIATED_WITH load-time re-check that needs no works file (review round 5 finding 3):
    * for every row with `researcherJoin` = `MENTION_MAPPING`, `joinMentionId` is the `mentionId` of
    * an AUTHORED row whose `:START_ID` is this row's `:START_ID` (`MENTION_MAPPING_UNSUPPORTED`
    * otherwise). The Work-position author-ID check is Spark's (job 12 invariant, human decision
    * "Spark checks it"); the loader refuses any run with invariant failures and withholds
    * AFFILIATED_WITH when the run did not run that check (`workPositionChecked`).
    */
  def affiliationCheck(
      affiliated: CsvTable,
      authored: Option[CsvTable]
  ): Either[LoadRefusal, AffiliationCheck] = {
    val mapping = affiliated.rows.filter(r =>
      affiliated.cell(r, "researcherJoin") == ResearcherJoin.MENTION_MAPPING.wire
    )
    val canonical = affiliated.rows.count(r =>
      affiliated.cell(r, "researcherJoin") == ResearcherJoin.CANONICAL_ID.wire
    )
    def at(r: CsvRow) = s"${r.file.key.uri} record ${r.number}"
    val byMention: Map[String, CsvRow] =
      authored.map(t => t.rows.map(r => t.cell(r, "mentionId") -> r).toMap).getOrElse(Map.empty)
    val mappingCheck = mapping.find { r =>
      val m = affiliated.cell(r, "joinMentionId")
      byMention
        .get(m)
        .forall(a => authored.get.cell(a, ":START_ID") != affiliated.cell(r, ":START_ID"))
    }
    mappingCheck match {
      case Some(r) =>
        refuse(
          RefusalCode.MENTION_MAPPING_UNSUPPORTED,
          at(r),
          s"joinMentionId ${affiliated.cell(r, "joinMentionId")} has no AUTHORED row from " +
            s"${affiliated.cell(r, ":START_ID")}"
        )
      case None => Right(AffiliationCheck(mapping.size.toLong, canonical.toLong))
    }
  }

  /** One staged file and its source. */
  final case class Staged(
      kind: NeptuneCsvKind,
      key: ObjectKey,
      source: DataFile,
      outcome: PutOutcome
  )

  /** The staged set of one kind: its folder (the bulk-load `source`), the set hash (the ledger
    * step's content hash) and the staged files.
    */
  final case class StagedSet(
      kind: NeptuneCsvKind,
      setHash: String,
      folder: ObjectKey,
      files: Vector[Staged]
  )

  private def stagedName(file: DataFile): String = file.relativeName.replace('/', '_')

  /** The set hash of the tables of one kind: sha256 of the sorted lines `<layout>/<file>\t<sha256>`
    * of every file to stage. The folder tag is its first 16 hex characters.
    */
  def setHash(tables: Vector[CsvTable]): String =
    Hashing.textHash(
      tables
        .flatMap(t => t.files.data.map(f => s"${t.layout.name}/${stagedName(f)}\t${f.sha256}"))
        .sorted
        .mkString("\n")
    )

  def setTag(hash: String): String = hash.stripPrefix("sha256:").take(16)

  /** Copies the validated bytes of every table to
    * `graph/neptune-load/<run>/<kind>/<set tag>/<layout>/<file>` with create-only puts, then lists
    * each set folder and requires it to hold exactly the staged files (so the bulk loader, which
    * loads every file of its source folder, sees nothing else). The tag is per kind and depends on
    * the exact set, so adding or removing a table stages a new folder instead of changing an old
    * one (review round 8 finding 2); a folder already loaded is never changed.
    */
  def stage(
      store: ObjectStore,
      settings: LoadSettings,
      sleeper: Sleeper,
      runId: String,
      tables: Vector[CsvTable]
  ): Either[LoadRefusal, Vector[StagedSet]] =
    Vector(NeptuneCsvKind.NODE, NeptuneCsvKind.RELATIONSHIP)
      .map(k => k -> tables.filter(_.layout.kind == k))
      .filter(_._2.nonEmpty)
      .foldLeft[Either[LoadRefusal, Vector[StagedSet]]](Right(Vector.empty)) {
        case (Left(r), _)             => Left(r)
        case (Right(acc), (kind, ts)) =>
          val hash = setHash(ts)
          val tag = setTag(hash)
          for {
            folder <- S3Layout
              .neptuneStaging(settings.storage, runId, kind, tag)
              .left
              .map(LoadRefusal.storage("staging", _))
            files <- stageSet(store, settings, sleeper, runId, kind, tag, ts)
            _ <- exactly(store, settings, sleeper, folder, files)
          } yield acc :+ StagedSet(kind, hash, folder, files)
      }

  private def stageSet(
      store: ObjectStore,
      settings: LoadSettings,
      sleeper: Sleeper,
      runId: String,
      kind: NeptuneCsvKind,
      tag: String,
      tables: Vector[CsvTable]
  ): Either[LoadRefusal, Vector[Staged]] =
    tables
      .flatMap(t => t.files.data.map(f => (t, f)))
      .foldLeft[Either[LoadRefusal, Vector[Staged]]](Right(Vector.empty)) {
        case (Left(r), _)            => Left(r)
        case (Right(acc), (t, file)) =>
          S3Layout
            .neptuneStagingFile(settings.storage, runId, kind, tag, t.layout.name, stagedName(file))
            .flatMap { key =>
              val meta = ObjectMeta(
                file.sha256,
                file.bytes.length.toLong,
                Some(file.key.uri),
                Some(runId),
                Some(NeptuneCsv.LayoutVersion.current)
              )
              Retry
                .run(settings.retry, sleeper)(store.putIfAbsent(key, file.bytes, meta))
                .result
                .map(o => Staged(kind, key, file, o))
            }
            .left
            .map(LoadRefusal.storage(s"staging ${file.key.uri}", _))
            .map(acc :+ _)
      }

  private def exactly(
      store: ObjectStore,
      settings: LoadSettings,
      sleeper: Sleeper,
      folder: ObjectKey,
      files: Vector[Staged]
  ): Either[LoadRefusal, Unit] = {
    val expected = files.map(_.key.key).toSet
    RunFiles
      .listAll(
        store,
        folder.bucket,
        folder.key,
        settings.listPageSize,
        settings.maxListPages,
        settings.retry,
        sleeper
      )
      .left
      .map(LoadRefusal.storage("staging", _))
      .flatMap { keys =>
        val found = keys.map(_.key).toSet
        if (found == expected) Right(())
        else
          refuse(
            RefusalCode.STAGING_MISMATCH,
            folder.uri,
            s"holds ${(found -- expected).size} unexpected and lacks " +
              s"${(expected -- found).size} expected objects"
          )
      }
  }

  /** The bulk-load request of one staged set. Decisions (Neptune load API):
    *   - `format` `opencypher`;
    *   - `mode` from the caller: NEW for the first request of a set folder (it loads every file of
    *     the folder), RESUME only to retry a FAILED load of the same folder ("it only tries to
    *     process failed files"); never AUTO, whose resume of an earlier load could skip files
    *     (review round 8 finding 2);
    *   - `failOnError` TRUE: every row was already validated, so any loader error stops the load
    *     instead of loading a partial graph;
    *   - `parallelism` from settings, LOW by default since `storage-loader/14` (P15-WO-50; MEDIUM
    *     before, chosen because openCypher loads can hit LOAD_DATA_DEADLOCK at HIGH, the API
    *     default). Reason: Experiment B's nodes load FAILED on a `db.t4g.medium` instance at
    *     MEDIUM, on a nodes file of about 86k rows (`Researcher/part-00000.csv`, 86,395 rows). The
    *     earlier passes are known only to have FAILED: their cause was not recorded before
    *     `storage-loader/13`. The `/13` diagnostic pass recorded `LOAD_CANCELLED_DUE_TO_ERRORS`
    *     with one `OUT_OF_MEMORY_ERROR` error log ("Out of memory error. Resume load and try
    *     again.", `totalRecords` 61,752, `insertErrors` 2;
    *     `docs/agent-runs/phase-15/verification/b4-diagnose/`). Outcome (P15-WO-54): B4 then
    *     completed at LOW on a `db.r6g.large` instance (rerun pass 2: both Neptune steps LOADED,
    *     the run COMPLETED; `docs/agent-runs/phase-15/verification/b4-rerun/`). The instance class
    *     changed together with the parallelism, so that run does not show which of the two was
    *     needed. Public AWS documentation: the `parallelism` parameter
    *     (https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-load.html) sets
    *     the loader's thread count, LOW the vCPUs divided by 8 and MEDIUM the vCPUs divided by 2,
    *     and says a lower setting is the fix for LOAD_DATA_DEADLOCK; `OUT_OF_MEMORY_ERROR` is a
    *     documented `errorLogs` `errorCode` (load-api-reference-status-response.html), but no
    *     public page read for P15-WO-50 states its cause or that a lower `parallelism` fixes it, so
    *     fewer concurrent loader threads using less memory is this rule's inference, to be
    *     confirmed by the next load. Limit: the page does not say how a fraction of a thread is
    *     rounded, so on an instance with few vCPUs (a `db.t4g.medium` is taken to have 2;
    *     instance-types.html calls t3 and t4g "very constrained" and names no count) MEDIUM (2 / 2)
    *     and LOW (2 / 8) may both run one thread, and LOW may then not lower the loader's memory
    *     use there. The RESUME of a set first submitted at MEDIUM is sent at LOW: RESUME "only
    *     tries to process failed files" of the same source (the same page), and the set hash and
    *     folder do not depend on it;
    *   - `userProvidedEdgeIds` TRUE: every relationship file carries `:ID`, so a failed load can
    *     resume and duplicate relationships are detected;
    *   - `updateSingleCardinalityProperties` TRUE (human decision "Latest run wins", review round 8
    *     finding 3): node and relationship IDs are stable across runs, so the latest loaded run's
    *     values (for example `runId`) replace the stored ones. Graph read contract (review round 11
    *     N1, human decision "Loader on completion"): the graph serves the latest LOADED run, not
    *     the active run; graph reads do not filter on the active pointer's `runId`, while DynamoDB
    *     loader tables and vectors stay filtered by it (`Tables.ActiveType`). A load never reverts
    *     newer values: only the graph-writer lease holder writes the graph, and only a run newer
    *     than the graph high-water mark (the newest run that started writing it) or that run itself
    *     may take the lease (`GraphWriter`). An element that a newer run no longer has stays in the
    *     graph with its old `runId`, and an optional property a newer run leaves empty keeps its
    *     old value; removing stale elements is a human graph repair (after which the RunLedger
    *     Neptune steps are reset by hand, residual 2C);
    *   - `queueRequest` TRUE, relationships depend on the nodes load while it is pending.
    */
  def request(
      settings: LoadSettings,
      folder: ObjectKey,
      mode: LoadMode,
      dependencies: Vector[String]
  ): GraphLoadRequest =
    GraphLoadRequest(
      source = folder.uri,
      format = "opencypher",
      iamRoleArn = settings.neptuneLoaderRoleArn,
      region = settings.region,
      mode = mode,
      failOnError = true,
      parallelism = settings.parallelism,
      updateSingleCardinalityProperties = true,
      userProvidedEdgeIds = true,
      queueRequest = true,
      dependencies = dependencies
    )

  /** The JSON body of a request (`ujson`, part of the project's one JSON library), with the field
    * names and the `TRUE`/`FALSE` strings of the API.
    */
  def requestJson(r: GraphLoadRequest): String = {
    def b(x: Boolean) = ujson.Str(if (x) "TRUE" else "FALSE")
    ujson.write(
      ujson.Obj(
        "source" -> ujson.Str(r.source),
        "format" -> ujson.Str(r.format),
        "iamRoleArn" -> ujson.Str(r.iamRoleArn),
        "region" -> ujson.Str(r.region),
        "mode" -> ujson.Str(r.mode.toString),
        "failOnError" -> b(r.failOnError),
        "parallelism" -> ujson.Str(r.parallelism.toString),
        "updateSingleCardinalityProperties" -> b(r.updateSingleCardinalityProperties),
        "userProvidedEdgeIds" -> b(r.userProvidedEdgeIds),
        "queueRequest" -> b(r.queueRequest),
        "dependencies" -> ujson.Arr.from(r.dependencies.map(ujson.Str(_)))
      )
    )
  }

  /** Reads a request body back (the inverse of `requestJson`), for the serialization contract. */
  def requestFromJson(json: String): Either[String, GraphLoadRequest] =
    try {
      val o = ujson.read(json).obj
      def s(k: String) = o(k).str
      def b(k: String) = s(k) match {
        case "TRUE"  => true
        case "FALSE" => false
        case other   => throw new IllegalArgumentException(s"$k is '$other', not TRUE or FALSE")
      }
      val known = Set(
        "source",
        "format",
        "iamRoleArn",
        "region",
        "mode",
        "failOnError",
        "parallelism",
        "updateSingleCardinalityProperties",
        "userProvidedEdgeIds",
        "queueRequest",
        "dependencies"
      )
      val unknown = o.keySet.toSet -- known
      if (unknown.nonEmpty) Left(s"unknown fields ${unknown.toVector.sorted.mkString(", ")}")
      else
        Right(
          GraphLoadRequest(
            s("source"),
            s("format"),
            s("iamRoleArn"),
            s("region"),
            LoadMode.valueOf(s("mode")),
            b("failOnError"),
            LoadParallelism.valueOf(s("parallelism")),
            b("updateSingleCardinalityProperties"),
            b("userProvidedEdgeIds"),
            b("queueRequest"),
            o("dependencies").arr.toVector.map(_.str)
          )
        )
    } catch {
      case scala.util.control.NonFatal(e) => Left(s"malformed load request: ${e.getMessage}")
    }
}
