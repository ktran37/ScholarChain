package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.time.Instant

import org.scholarchain.entityresolution.model.SafeJson
import scala.jdk.CollectionConverters.*

/** N6: a committed queue must not be silently replaced once a batch manifest or split manifest (the
  * files that bind a queue hash; CSV label files carry no hash) names a different queue.
  */
object QueueGuard {
  val RegenerationLog = "regeneration-log.jsonl"

  /** R3-2/R4-3: names of labels-like CSV files (name contains "label", case-insensitive, `.csv`) in
    * `dir` that hold a non-empty `label`, `reviewer` or `reviewedAt` cell (a reviewer or a review
    * time with no label is labelling that has begun), or that cannot be read as UTF-8 CSV (the
    * guard fails closed: an unreadable label file blocks like a filled one). BEST EFFORT only: it
    * sees files by name, location (the queue directory) and header (any case, `,` or `;`
    * separated); a label file elsewhere or under another name is not seen.
    */
  def filledLabelFiles(dir: Path): Vector[String] =
    if (!Files.isDirectory(dir)) Vector.empty
    else {
      val st = Files.list(dir)
      try
        st.iterator.asScala.toVector
          .filter(p =>
            p.getFileName.toString.toLowerCase.endsWith(".csv") &&
              p.getFileName.toString.toLowerCase.contains("label")
          )
          .sortBy(_.getFileName.toString)
          .flatMap { p =>
            val name = p.getFileName.toString
            val decoded = scala.util.Try {
              val dec = StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
              dec.decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(p))).toString
            }
            decoded.toOption match {
              case None       => Some(s"$name (unreadable as UTF-8; blocking, fail closed)")
              case Some(text) =>
                Csv.parse(text) match {
                  case Left(e)      => Some(s"$name (unparseable CSV: $e; blocking, fail closed)")
                  case Right(rows0) =>
                    val rows =
                      if (rows0.headOption.exists(h => h.size == 1 && h.head.contains(";")))
                        rows0.map(_.flatMap(_.split(";", -1)))
                      else rows0
                    val header =
                      rows.headOption.fold(Vector.empty[String])(_.map(_.trim.toLowerCase))
                    val cols =
                      Vector("label", "reviewer", "reviewedat", "notes")
                        .map(header.indexOf)
                        .filter(_ >= 0)
                    if (rows.tail.exists(r => cols.exists(i => r.lift(i).exists(_.trim.nonEmpty))))
                      Some(name)
                    else None
                }
            }
          }
      finally st.close()
    }

  /** Appends one line to the regeneration log of `dir`. */
  def logForce(dir: Path, command: String, newSha: String, overrode: Seq[ujson.Value]): Unit = {
    Files.createDirectories(dir)
    val entry = ujson.Obj(
      "event" -> "FORCE_REGENERATE",
      "command" -> command,
      "forceRegenerate" -> true,
      "newSha256" -> newSha,
      "overrodeBindings" -> ujson.Arr(overrode*)
    )
    Files.writeString(
      dir.resolve(RegenerationLog),
      ujson.write(entry) + "\n",
      StandardCharsets.UTF_8,
      java.nio.file.StandardOpenOption.CREATE,
      java.nio.file.StandardOpenOption.APPEND
    )
  }

  /** (file name, bound queue hash) for every `*.json` file in `dir`, except the queue's own
    * manifest, that records a `queueSha256` different from `newSha`.
    */
  def bindingFiles(dir: Path, newSha: String): Vector[(String, String)] =
    if (!Files.isDirectory(dir)) Vector.empty
    else {
      val st = Files.list(dir)
      try
        st.iterator.asScala.toVector
          .filter(p => p.getFileName.toString.endsWith(".json"))
          .filter(_.getFileName.toString != "review-queue-manifest.json")
          .sortBy(_.getFileName.toString)
          .flatMap { p =>
            scala.util
              .Try(SafeJson.parse(Files.readString(p)))
              .toOption
              .flatMap(j => scala.util.Try(j("queueSha256").str).toOption)
              .filter(_ != newSha)
              .map(h => p.getFileName.toString -> h)
          }
      finally st.close()
    }
}

/** All-or-nothing writing of the several files of one command (`queue`, `freeze-batch`).
  *
  * Every file is first written to a temporary file in the target directory; only when all of them
  * are written are they moved into place (atomic move, replacing). If a temporary write or a move
  * fails, the files already moved are restored (the previous bytes) or removed (they did not
  * exist), the temporary files are deleted and the original exception is rethrown.
  *
  * Guaranteed: a failure before the first move, or while moving, leaves every file that was not
  * moved untouched; every file that was moved is restored, and the other moved files are restored
  * even when one restore fails. Each single file is never seen half written.
  *
  * NOT guaranteed: a restore that itself fails (an I/O error while writing the old bytes back) is
  * attached to the original exception as a suppressed exception, and the restore continues with the
  * remaining files; the directory may then hold a mix of new and old bytes. The caller receives the
  * original exception, not the restore failure. A crash of the process between two moves cannot be
  * rolled back.
  */
object AtomicFiles {

  /** `beforeMove` is a test seam: it runs with the file name before each move. */
  private[review] def writeAll(
      dir: Path,
      files: Map[String, String],
      beforeMove: String => Unit = _ => ()
  ): Unit = {
    Files.createDirectories(dir)
    val names = files.keys.toVector.sorted
    val temps = scala.collection.mutable.LinkedHashMap.empty[String, Path]
    try {
      names.foreach { n =>
        val t = Files.createTempFile(dir, "." + n + ".", ".tmp")
        temps(n) = t
        Files.writeString(t, files(n), StandardCharsets.UTF_8)
      }
      val backups: Map[String, Option[Array[Byte]]] = names.map { n =>
        n -> (if (Files.isRegularFile(dir.resolve(n))) Some(Files.readAllBytes(dir.resolve(n)))
              else None)
      }.toMap
      val moved = Vector.newBuilder[String]
      try
        names.foreach { n =>
          beforeMove(n)
          Files.move(
            temps(n),
            dir.resolve(n),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING
          )
          moved += n
        }
      catch {
        case e: Throwable =>
          // P5-WO-29 review round 12 F6: a failed restore never masks `e` and never skips the
          // other moved files; each restore failure is attached to `e` as a suppressed exception
          moved.result().foreach { n =>
            try
              backups(n) match {
                case Some(bytes) => Files.write(dir.resolve(n), bytes)
                case None        => Files.deleteIfExists(dir.resolve(n))
              }
            catch { case r: Throwable => e.addSuppressed(r) }
          }
          throw e
      }
    } finally temps.values.foreach(t => scala.util.Try(Files.deleteIfExists(t)))
  }
}

/** Builds the review queue and its manifest from the committed samples. Deterministic: the same
  * input files and the same tool version give byte-identical output (no clock, no randomness).
  */
object QueueBuilder {
  val ToolVersion = "er-review-tooling/1"

  val DblpXml = "datasets/samples/dblp/dblp-2026-11-01-sample.xml"
  val DblpDtd = "datasets/schemas/dblp/dblp-2023-06-28.dtd"
  val Crossref = "datasets/samples/crossref/crossref-works-sample.jsonl"
  val OpenAlexWorks = "datasets/samples/openalex/openalex-works-sample.jsonl"
  val OpenAlexAuthors = "datasets/samples/openalex/openalex-authors-sample.jsonl"
  val OrcidDir = "datasets/samples/orcid"

  // ---- P5-WO-43: opt-in Crossref expansion (`queue --include-crossref-expansion`) -------------
  // The expansion file and its provenance are pinned by sha256; the loader refuses any other
  // bytes. Nothing here is read unless the opt-in is set, so the default queue is unchanged.
  val ExpansionRel = "datasets/samples/expansion/crossref-works-expansion.jsonl"
  val ExpansionProvenanceRel = "datasets/samples/expansion/crossref-works-expansion.provenance.json"
  val ExpansionSha256 = "c09dec1bd8ee5f13477b6e903cac856b936215eae4b49874299da296c048dd59"
  val ExpansionProvenanceSha256 = "089837a533bee8a42f51c3dbcfd2035f5aa69e48841d16a964ae002e45c2f9ef"
  val ExpansionRecords = 30
  val ExpansionOptIn = "--include-crossref-expansion"

  /** Where the expansion comes from. `dataRel` and `provenanceRel` are the labels recorded in the
    * manifest and in each work's source path; the `*Path` fields are the bytes actually read.
    */
  final case class ExpansionSource(
      dataPath: Path,
      dataRel: String,
      expectedDataSha256: String,
      expectedRecords: Int,
      provenancePath: Path,
      provenanceRel: String,
      expectedProvenanceSha256: String
  )

  /** The committed expansion, resolved under `root`. */
  def defaultExpansion(root: Path): ExpansionSource =
    ExpansionSource(
      root.resolve(ExpansionRel),
      ExpansionRel,
      ExpansionSha256,
      ExpansionRecords,
      root.resolve(ExpansionProvenanceRel),
      ExpansionProvenanceRel,
      ExpansionProvenanceSha256
    )

  /** What the expansion added. `works` are the appended works (duplicates already removed). */
  final case class ExpansionLoad(
      works: Vector[SourceWork],
      recordsLoaded: Int,
      duplicatesRemoved: Int,
      dataSha256: String,
      dataBytes: Long,
      provenance: ujson.Obj,
      counters: Map[String, Long]
  )

  final case class Output(
      pairs: Vector[ReviewPair],
      manifest: ujson.Obj,
      files: Map[String, String],
      expansion: Option[ExpansionLoad] = None
  )

  /** Reads `path` and checks its sha256. A read failure or a mismatch is a refusal (nothing is
    * written by the caller).
    */
  private def checkedBytes(
      path: Path,
      rel: String,
      expected: String,
      what: String
  ): Either[String, Array[Byte]] =
    scala.util
      .Try(Files.readAllBytes(path))
      .toEither
      .left
      .map(e => s"$what $rel cannot be read (${e.getClass.getSimpleName}); nothing written")
      .flatMap { bytes =>
        val got = SourceRecords.sha256(bytes)
        if (got == expected) Right(bytes)
        else
          Left(
            s"$what $rel sha256 $got does not match the expected $expected; nothing written"
          )
      }

  /** Removes an expansion work whose canonical DOI is already a base DOI or an earlier expansion
    * DOI. Returns the kept works (file order) and the number removed.
    */
  private[review] def dedupeExpansion(
      works: Vector[SourceWork],
      baseDois: Set[String]
  ): (Vector[SourceWork], Int) = {
    val (kept, _, removed) = works.foldLeft((Vector.empty[SourceWork], baseDois, 0)) {
      case ((acc, seen, n), w) =>
        val d = w.doi.getOrElse("")
        if (seen.contains(d)) (acc, seen, n + 1) else (acc :+ w, seen + d, n)
    }
    (kept, removed)
  }

  /** Loads and verifies the expansion. Fails closed on any missing or mismatching byte. */
  private def loadExpansion(
      src: ExpansionSource,
      baseDois: Set[String]
  ): Either[String, ExpansionLoad] =
    for {
      provBytes <- checkedBytes(
        src.provenancePath,
        src.provenanceRel,
        src.expectedProvenanceSha256,
        "expansion provenance"
      )
      prov <- scala.util
        .Try(ujson.read(provBytes))
        .toEither
        .left
        .map(_ => s"expansion provenance ${src.provenanceRel} is not JSON; nothing written")
        .flatMap(j =>
          j.objOpt.toRight(
            s"expansion provenance ${src.provenanceRel} is not a JSON object; nothing written"
          )
        )
      // round 16 C-5: the file is read ONCE; its sha256 is checked on those bytes, and the same bytes
      // are parsed (no second read, so no window in which the file can change)
      dataBytes <- checkedBytes(src.dataPath, src.dataRel, src.expectedDataSha256, "expansion file")
      loaded = SourceRecords.loadCrossrefBytes(dataBytes, src.dataRel)
      unusable = loaded.counters.getOrElse("CROSSREF_LINE_UNUSABLE", 0L)
      _ <- Either.cond(
        loaded.works.size == src.expectedRecords && unusable == 0L,
        (),
        s"expansion file ${src.dataRel} loaded ${loaded.works.size} works (${unusable} unusable lines), expected ${src.expectedRecords} usable; nothing written"
      )
      _ <- Either.cond(
        loaded.works.forall(_.doi.isDefined),
        (),
        s"expansion file ${src.dataRel} has a record without a canonical DOI; nothing written"
      )
    } yield {
      val (kept, removed) = dedupeExpansion(loaded.works, baseDois)
      // the provenance fields, with the per-record array summarised as a count
      val provenance = ujson.Obj.from(prov.toSeq.filterNot(_._1 == "records"))
      provenance.value.update(
        "records_in_provenance",
        ujson.Num(prov.get("records").flatMap(_.arrOpt).fold(0)(_.size).toDouble)
      )
      provenance.value.update("provenance_path", ujson.Str(src.provenanceRel))
      provenance.value.update("provenance_sha256", ujson.Str(src.expectedProvenanceSha256))
      ExpansionLoad(
        kept,
        loaded.works.size,
        removed,
        src.expectedDataSha256,
        dataBytes.length.toLong,
        provenance,
        loaded.counters
      )
    }

  private def fileInfo(root: Path, rel: String, records: Long): ujson.Obj = {
    val bytes = Files.readAllBytes(root.resolve(rel))
    ujson.Obj(
      "path" -> ujson.Str(rel),
      "sha256" -> ujson.Str(SourceRecords.sha256(bytes)),
      "bytes" -> ujson.Num(bytes.length.toDouble),
      "records" -> ujson.Num(records.toDouble)
    )
  }

  private def provenanceVersion(root: Path, rel: String): ujson.Value = {
    val p = root.resolve(rel.stripSuffix(".jsonl").stripSuffix(".xml") + ".provenance.json")
    if (!Files.isRegularFile(p)) ujson.Null
    else
      scala.util.Try(ujson.read(Files.readString(p))("source_version")).getOrElse(ujson.Null)
  }

  private def inventory(works: Vector[SourceWork]): ujson.Obj = {
    def per(k: SourceKind): ujson.Obj = {
      val ws = works.filter(_.source == k)
      val authors = ws.flatMap(_.authors)
      ujson.Obj(
        "workRecords" -> ujson.Num(ws.size),
        "withCanonicalDoi" -> ujson.Num(ws.count(_.doi.isDefined)),
        "doiPresentButInvalid" -> ujson.Num(ws.count(w => w.doiRaw.isDefined && w.doi.isEmpty)),
        "workRecordsWithAuthors" -> ujson.Num(ws.count(_.authors.nonEmpty)),
        "authorMentions" -> ujson.Num(authors.size),
        "mentionsWithCanonicalOrcid" -> ujson.Num(authors.count(_.orcid.isDefined)),
        "mentionsWithCjkName" -> ujson.Num(authors.count(_.name.hasCjk)),
        "mentionsWithDblpSuffix" -> ujson.Num(authors.count(_.name.dblpSuffix.isDefined)),
        "titlesWithCjk" -> ujson.Num(ws.count(w => TextNorm.hasCjk(w.title)))
      )
    }
    val dois = SourceKind.values
      .map(k => k -> works.filter(w => w.source == k && !w.synthetic).flatMap(_.doi).toSet)
      .toMap
    def ov(a: SourceKind, b: SourceKind): ujson.Value = ujson.Num((dois(a) intersect dois(b)).size)
    ujson.Obj(
      "bySource" -> ujson.Obj.from(
        SourceKind.values.toSeq.map(k => k.toString -> (per(k): ujson.Value))
      ),
      "crossSourceDoiOverlap" -> ujson.Obj(
        "DBLP_CROSSREF" -> ov(SourceKind.DBLP, SourceKind.CROSSREF),
        "DBLP_OPENALEX" -> ov(SourceKind.DBLP, SourceKind.OPENALEX),
        "CROSSREF_OPENALEX" -> ov(SourceKind.CROSSREF, SourceKind.OPENALEX),
        "ALL_THREE" -> ujson.Num(
          (dois(SourceKind.DBLP) intersect dois(SourceKind.CROSSREF) intersect dois(
            SourceKind.OPENALEX
          )).size
        ),
        "UNION_DISTINCT_DOIS" -> ujson.Num(dois.values.flatten.toSet.size)
      ),
      "distinctWorkKeys" -> ujson.Num(works.filterNot(_.synthetic).map(_.workKey).distinct.size)
    )
  }

  private def counts(pairs: Vector[ReviewPair]): ujson.Obj = {
    val main = pairs.filterNot(_.synthetic)
    val entries = main.map(p => p.pairId -> p.groupKeys)
    val comp = Components.of(entries)
    def forTask(t: Task): ujson.Obj = {
      val ps = main.filter(_.task == t)
      val cats = (PairBuilder.RequiredCategories ++ ps.flatMap(_.categories)).distinct
      val compSizes = ps.groupBy(p => comp(p.pairId)).values.map(_.size).toVector.sorted
      ujson.Obj(
        "distinctPairs" -> ujson.Num(ps.size),
        "byCategory" -> ujson.Obj.from(
          cats.map(c => c -> (ujson.Num(ps.count(_.categories.contains(c))): ujson.Value))
        ),
        "byRule" -> ujson.Obj.from(
          ps.flatMap(_.rules)
            .distinct
            .sorted
            .map(r => r -> (ujson.Num(ps.count(_.rules.contains(r))): ujson.Value))
        ),
        "independentUnitsConnectedComponents" -> ujson.Num(compSizes.size),
        "largestComponentPairs" -> ujson.Num(compSizes.lastOption.getOrElse(0)),
        "componentSizeDistribution" -> ujson.Obj.from(
          compSizes.groupBy(identity).toSeq.sortBy(_._1).map { case (k, v) =>
            k.toString -> (ujson.Num(v.size): ujson.Value)
          }
        ),
        "pairsWithRequiredCategoryZero" -> ujson.Arr(
          PairBuilder.RequiredCategories
            .filter(c => ps.count(_.categories.contains(c)) == 0)
            .map(c => ujson.Str(c): ujson.Value)*
        )
      )
    }
    ujson.Obj(
      "targetHumanReviewedPairs" -> ujson.Num(200),
      "countingRule" -> ujson.Str(
        "distinct pair IDs in review-queue.jsonl; synthetic pairs excluded; a pair is counted once whatever number of rules produced it"
      ),
      "mainQueueTotal" -> ujson.Num(main.size),
      "syntheticExcluded" -> ujson.Num(pairs.count(_.synthetic)),
      "RESEARCHER_IDENTITY" -> forTask(Task.RESEARCHER_IDENTITY),
      "WORK_RESOLUTION" -> forTask(Task.WORK_RESOLUTION),
      "independentUnitsAllTasks" -> ujson.Num(comp.values.toSet.size)
    )
  }

  /** Builds the queue. `expansion = None` (the default) is the historical queue, byte for byte.
    * `Some(src)` appends the verified expansion works (P5-WO-43); a failed check returns `Left` and
    * nothing is returned for the caller to write.
    */
  def run(
      root: Path,
      withSuggestions: Boolean,
      expansion: Option[ExpansionSource] = None
  ): Either[String, Output] =
    for {
      dblp <- SourceRecords.loadDblp(root.resolve(DblpXml), root.resolve(DblpDtd), DblpXml)
      cr <- SourceRecords.loadCrossref(root.resolve(Crossref), Crossref)
      oa <- SourceRecords.loadOpenAlexWorks(root.resolve(OpenAlexWorks), OpenAlexWorks)
      orcidFiles = scala.util.Using.resource(Files.list(root.resolve(OrcidDir))) { st =>
        st.iterator.asScala
          .filter(p => p.getFileName.toString.matches("orcid-synthetic-.*\\.xml"))
          .toVector
          .sortBy(_.getFileName.toString)
      }
      orcid <- orcidFiles.foldLeft[Either[String, Vector[LoadResult]]](Right(Vector.empty)) {
        (acc, f) =>
          acc.flatMap(a =>
            SourceRecords.loadOrcidSynthetic(f, s"$OrcidDir/${f.getFileName}").map(a :+ _)
          )
      }
      exp <- expansion.fold[Either[String, Option[(ExpansionSource, ExpansionLoad)]]](
        Right(None)
      ) { src =>
        // the DOIs already in the queue: a non-synthetic DBLP, Crossref or OpenAlex work
        val baseDois = (dblp.works ++ cr.works ++ oa.works ++ orcid.flatMap(_.works))
          .filterNot(_.synthetic)
          .flatMap(_.doi)
          .toSet
        loadExpansion(src, baseDois).map(e => Some(src -> e))
      }
    } yield {
      val expLoad = exp.map(_._2)
      val works =
        dblp.works ++ cr.works ++ oa.works ++ orcid.flatMap(_.works) ++
          expLoad.fold(Vector.empty[SourceWork])(_.works)
      val all = PairBuilder.build(works, withSuggestions)
      val main = all.filterNot(_.synthetic)
      val synth = all.filter(_.synthetic)
      val queueText = QueueIO.render(main)
      val synthText = QueueIO.render(synth)
      val entries = QueueIO.read(queueText).toOption.get
      val sheet = Csv.render(
        Vector("pairId", "task", "sideA", "sideB", "evidence") +: main.map { p =>
          def desc(s: Side) = s.ref + " | " + s.json.value
            .get("rawName")
            .orElse(s.json.value.get("title"))
            .map(_.str)
            .getOrElse("")
          Vector(
            p.pairId,
            p.task.toString,
            desc(p.a),
            desc(p.b),
            p.evidence.mkString(" || ")
          )
        }
      )
      val template = LabelFile.template(entries)
      val files = Map(
        "review-queue.jsonl" -> queueText,
        "review-queue-synthetic-excluded.jsonl" -> synthText,
        "review-sheet.csv" -> sheet,
        "labels-template.csv" -> template
      )
      def sha(t: String) = SourceRecords.sha256(t.getBytes(StandardCharsets.UTF_8))
      val loadCounters =
        Map("dblp" -> dblp.counters, "crossref" -> cr.counters, "openalex" -> oa.counters)
      val baseManifest = ujson.Obj(
        "manifestSchemaVersion" -> ujson.Str("review-queue-manifest-v1"),
        "toolVersion" -> ujson.Str(ToolVersion),
        "pairRuleVersion" -> ujson.Str(PairBuilder.RuleVersion),
        "textNormVersion" -> ujson.Str(TextNorm.Version),
        "commonSurnamesVersion" -> ujson.Str(NameKey.CommonSurnamesVersion),
        "withSuggestions" -> ujson.Bool(withSuggestions),
        "command" -> ujson.Str(
          "sbt \"entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli queue\""
        ),
        "inputs" -> ujson.Arr(
          (Vector(
            fileInfo(root, DblpXml, dblp.works.size)
              .tap(_.value.update("sourceVersion", provenanceVersion(root, DblpXml))),
            fileInfo(root, DblpDtd, 0),
            fileInfo(root, Crossref, cr.works.size)
              .tap(_.value.update("sourceVersion", provenanceVersion(root, Crossref))),
            fileInfo(root, OpenAlexWorks, oa.works.size)
              .tap(_.value.update("sourceVersion", provenanceVersion(root, OpenAlexWorks))),
            fileInfo(
              root,
              OpenAlexAuthors,
              SourceRecords.countJsonLines(root.resolve(OpenAlexAuthors))
            )
              .tap(_.value.update("use", ujson.Str("inventory only; not used for pairing")))
          ) ++ orcidFiles.zip(orcid).map { case (f, r) =>
            fileInfo(root, s"$OrcidDir/${f.getFileName}", r.works.size)
              .tap(_.value.update("synthetic", ujson.Bool(true)))
          }).map(x => x: ujson.Value)*
        ),
        "loaderCounters" -> ujson.Obj.from(loadCounters.toSeq.sortBy(_._1).map { case (k, v) =>
          k -> (ujson.Obj.from(v.toSeq.sortBy(_._1).map { case (a, b) =>
            a -> (ujson.Num(b.toDouble): ujson.Value)
          }): ujson.Value)
        }),
        "inventory" -> inventory(works),
        "counts" -> counts(all),
        "outputs" -> ujson.Obj.from(files.toSeq.sortBy(_._1).map { case (n, t) =>
          n -> (ujson.Obj(
            "sha256" -> ujson.Str(sha(t)),
            "lines" -> ujson.Num(t.linesIterator.size)
          ): ujson.Value)
        })
      )
      // the opt-in adds its inputs, counters and block; with no opt-in nothing is added
      exp.foreach { case (src, e) =>
        baseManifest.value.update(
          "command",
          ujson.Str(
            s"sbt \"entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli queue $ExpansionOptIn\""
          )
        )
        baseManifest("inputs").arr += ujson.Obj(
          "path" -> ujson.Str(src.dataRel),
          "sha256" -> ujson.Str(e.dataSha256),
          "bytes" -> ujson.Num(e.dataBytes.toDouble),
          "records" -> ujson.Num(e.recordsLoaded.toDouble),
          "sourceVersion" -> e.provenance.value.getOrElse("source_version", ujson.Null),
          "optIn" -> ujson.Str(ExpansionOptIn),
          "duplicatesRemoved" -> ujson.Num(e.duplicatesRemoved.toDouble),
          "provenance" -> e.provenance
        )
        baseManifest("loaderCounters").obj.update(
          "crossref_expansion",
          ujson.Obj.from(e.counters.toSeq.sortBy(_._1).map { case (a, b) =>
            a -> (ujson.Num(b.toDouble): ujson.Value)
          })
        )
        baseManifest.value.update(
          "expansion",
          ujson.Obj(
            "optIn" -> ujson.Bool(true),
            "dataPath" -> ujson.Str(src.dataRel),
            "sha256" -> ujson.Str(e.dataSha256),
            "bytes" -> ujson.Num(e.dataBytes.toDouble),
            "recordsLoaded" -> ujson.Num(e.recordsLoaded.toDouble),
            "duplicatesRemoved" -> ujson.Num(e.duplicatesRemoved.toDouble),
            "worksAppended" -> ujson.Num(e.works.size.toDouble),
            "duplicateRule" -> ujson.Str(
              "an expansion work whose canonical DOI equals a DOI of a non-synthetic DBLP, Crossref or OpenAlex work, or of an earlier expansion record, is not appended; the count is recorded here"
            )
          )
        )
      }
      Output(all, baseManifest, files, expLoad)
    }

  extension [A](a: A) private def tap(f: A => Unit): A = { f(a); a }
}

/** Command line entry point.
  *
  *   - `queue [--repo-root DIR] [--out-dir DIR] [--with-suggestions] [--force-regenerate]`
  *   - `validate-labels --queue FILE --labels FILE [--batch-manifest FILE]` (also reports labelled
  *     pairs outside the batch; report only)
  *   - `freeze-split --queue FILE --labels FILE [--out FILE] [--batch-manifest FILE]` (records
  *     `batchManifestSha256`; default `--out` is `split-manifest.json` in the working directory)
  *   - `check-split --queue FILE --labels FILE [--manifest FILE] [--batch-manifest FILE]` (default
  *     `--manifest` is `split-manifest.json`; a supplied batch manifest must be the one the split
  *     records)
  *   - `freeze-batch --queue FILE --out-dir DIR [--size N] [--force-regenerate]` (stratified
  *     labeling batch, queue only)
  *   - `evaluate`, `candidate-recall`: RETIRED (P13B-A3a, human decision D-C (b)); they refuse
  *     every split manifest (exit 1, nothing written; see `EvaluateCli`, `CandidateRecallTool`)
  *   - `dry-run-split-v7`, `check-split-v7`, `freeze-split-v7`, `calibration-inputs`,
  *     `apply-corrections`, `evaluate-held-out` (P13B-A1; see `SplitV7Cli`)
  *
  * `freeze-split` and `check-split` (`entity-work-grouped-split/6`) stay, to verify the Phase 5
  * history split; no command evaluates a `/6` (or earlier) split any more.
  *
  * Each command accepts only its own flags: a flag that belongs to another command is a usage error
  * (exit 2, nothing read or written), like an unknown flag, a flag without its value and a stray
  * argument.
  *
  * Exit codes (the per-command table is in the module README, "Exit codes"): 0 ok; 1 a refusal (a
  * validation or binding rule said no: rejected label rows, leakage, a verification problem, a
  * different frozen file already exists, labelling has begun); 2 a usage or input error (a flag
  * that is unknown, valueless or belongs to another command, an INPUT path that cannot be read, a
  * label file with no decisive label for `freeze-split`, an I/O error while writing). Exit code 3
  * (the INVALID diagnostic of `evaluate` and `candidate-recall`) is no longer produced: both
  * commands are retired and exit 1.
  */
object ReviewCli {

  /** The `outputDir` recorded in the expansion block (round 22 F-1, round 23 LOW 2): the RESOLVED
    * output directory, relative to the resolved repository root; the root itself is recorded as
    * `.`; an output directory outside the repository is recorded as its absolute resolved path.
    */
  private[review] def recordedOutputDir(out: Path, root: Path): String = {
    val real = EvaluateCli.kernelResolve(out).getOrElse(out.toAbsolutePath)
    val realRoot = EvaluateCli.kernelResolve(root).getOrElse(root.toAbsolutePath)
    if (real == realRoot) "."
    else if (real.startsWith(realRoot)) realRoot.relativize(real).toString
    else real.toString
  }

  /** Flags per command: (value flags, boolean flags). The retired `evaluate` and `candidate-recall`
    * parse no flag (`EvaluateCli`, `CandidateRecallTool`); the /7 commands parse theirs
    * (`SplitV7Cli`).
    */
  private val CommandFlags: Map[String, (Set[String], Set[String])] = Map(
    "queue" -> (
      Set("--repo-root", "--out-dir"),
      Set("--with-suggestions", "--force-regenerate", QueueBuilder.ExpansionOptIn)
    ),
    "validate-labels" -> (Set("--queue", "--labels", "--batch-manifest"), Set.empty[String]),
    "freeze-split" -> (Set("--queue", "--labels", "--out", "--batch-manifest"), Set.empty[String]),
    "check-split" -> (
      Set("--queue", "--labels", "--manifest", "--batch-manifest"),
      Set
        .empty[String]
    ),
    "freeze-batch" -> (Set("--queue", "--out-dir", "--size"), Set("--force-regenerate"))
  )

  def findRepoRoot(start: Path): Option[Path] =
    Iterator
      .iterate(Option(start.toAbsolutePath))(_.flatMap(p => Option(p.getParent)))
      .takeWhile(_.isDefined)
      .flatten
      .find(p => Files.isRegularFile(p.resolve("build.sbt")))

  private def read(p: String) = Files.readString(Paths.get(p), StandardCharsets.UTF_8)

  private def loadQueue(o: Map[String, String]): Either[String, (Vector[QueueEntry], String)] =
    o.get("--queue").toRight("--queue is required").flatMap { q =>
      val text = read(q)
      QueueIO
        .read(text)
        .left
        .map(_.mkString("; "))
        .map(e => e -> SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8)))
    }

  def main(args: Array[String]): Unit = {
    val code = exec(args.toVector)
    if (code != 0) sys.exit(code)
  }

  /** The raw queue lines by pair id; a line missing a key the sheets need is a clear error. */
  private def rawQueueLines(path: String): Either[String, Map[String, ujson.Value]] = {
    val needed = Vector("pairId", "sideA", "sideB", "evidence")
    val parsed = read(path).linesIterator
      .filter(_.trim.nonEmpty)
      .zipWithIndex
      .map { (l, i) =>
        val n = i + 1
        def strOk(v: ujson.Value) = v.strOpt.isDefined
        def bad(key: String, want: String): Either[String, (String, ujson.Value)] =
          Left(s"queue line $n: key '$key' must be $want")
        scala.util
          .Try(SafeJson.parse(l))
          .toOption
          .filter(_.objOpt.isDefined) match {
          case None    => Left(s"queue line $n is not a JSON object")
          case Some(j) =>
            val o = j.obj
            needed.filterNot(o.contains) match {
              case Vector() =>
                if (!strOk(o("pairId"))) bad("pairId", "a string")
                else
                  Vector("sideA", "sideB")
                    .collectFirst {
                      case k if o(k).objOpt.isEmpty => bad(k, "an object")
                      case k
                          if Vector("ref", "rawName", "title")
                            .exists(f => o(k).obj.get(f).exists(!strOk(_))) =>
                        bad(k, "an object whose ref, rawName and title are strings")
                    }
                    .getOrElse {
                      if (o("evidence").arrOpt.exists(_.forall(strOk))) Right(o("pairId").str -> j)
                      else bad("evidence", "an array of strings")
                    }
              case missing =>
                Left(s"queue line $n is missing the key(s): ${missing.mkString(", ")}")
            }
        }
      }
      .toVector
    parsed.collectFirst { case Left(e) => e }.toLeft(parsed.collect { case Right(kv) => kv }.toMap)
  }

  /** `freeze-batch --queue FILE --out-dir DIR [--size N]`: writes `batch-manifest.json`,
    * `batch-labeling-sheet.csv` and `batch-labels-template.csv`. Reads the queue only (no labels).
    * An existing batch file with different content is never overwritten (the batch is frozen).
    */
  private def freezeBatch(o: Map[String, String], forceFlag: Boolean): Int = {
    val r = for {
      q <- loadQueue(o)
      dir <- o.get("--out-dir").toRight("--out-dir is required")
      size <- scala.util
        .Try(o.get("--size").map(_.toInt).getOrElse(BatchDesign.DefaultSize))
        .toEither
        .left
        .map(_ => "--size must be an integer")
      _ <- Either.cond(size >= 1, (), "--size must be at least 1")
      raw <- rawQueueLines(o("--queue"))
    } yield {
      val (entries, qsha) = q
      val sel = BatchDesign.select(entries, size)
      val (sheet, template) = BatchDesign.sheets(sel, raw)
      val files = Map(
        "batch-manifest.json" -> (ujson
          .write(BatchDesign.manifest(sel, qsha, size), indent = 2) + "\n"),
        "batch-labeling-sheet.csv" -> sheet,
        "batch-labels-template.csv" -> template
      )
      (Paths.get(dir), files, sel)
    }
    r match {
      case Left(e)                  => System.err.println(s"freeze-batch: $e"); 2
      case Right((dir, files, sel)) =>
        val clash = files.collect {
          case (n, c) if Files.exists(dir.resolve(n)) && read(dir.resolve(n).toString) != c => n
        }
        val force = forceFlag
        val filled = QueueGuard.filledLabelFiles(dir)
        if (clash.nonEmpty && filled.nonEmpty) {
          System.err.println(
            s"freeze-batch: refusing to replace a frozen batch: ${filled.mkString(", ")} holds a non-empty label cell; --force-regenerate does not override this"
          )
          1
        } else if (clash.nonEmpty && !force) {
          System.err.println(
            s"freeze-batch: refusing to overwrite a different frozen batch file: ${clash.toVector.sorted.mkString(", ")}"
          )
          1
        } else {
          // the replaced hashes are read before the files are replaced; the log line is appended
          // after the all-or-nothing write succeeded
          val replaced = clash.toVector.sorted.map(n =>
            ujson.Obj(
              "file" -> n,
              "replacedSha256" -> SourceRecords.sha256(
                read(dir.resolve(n).toString).getBytes(StandardCharsets.UTF_8)
              )
            ): ujson.Value
          )
          if (clash.nonEmpty)
            println(
              s"freeze-batch: --force-regenerate: replacing ${clash.toVector.sorted.mkString(", ")} (record the new hashes; only valid before any label exists)"
            )
          AtomicFiles.writeAll(dir, files)
          if (clash.nonEmpty)
            QueueGuard.logForce(
              dir,
              "freeze-batch --force-regenerate",
              SourceRecords.sha256(files("batch-manifest.json").getBytes(StandardCharsets.UTF_8)),
              replaced
            )
          val comps = sel.picks.map(_.component).distinct.size
          println(
            s"froze ${sel.picks.size} pairs ($comps independent components) to $dir; shortfalls: ${sel.shortfalls.size}"
          )
          0
        }
    }
  }

  def exec(args: Vector[String]): Int = execWith(args, LabelFile.reviewerProblem)

  private val Usage =
    "usage: queue | validate-labels | freeze-split | check-split | freeze-batch | evaluate | candidate-recall | dry-run-split-v7 | check-split-v7 | freeze-split-v7 | calibration-inputs | apply-corrections | evaluate-held-out | firewall-artifact-v7 (see modules/entity-resolution/README.md)"

  /** Library-level entry with an explicit reviewer check, for tests only (no CLI path reaches it).
    */
  private[review] def execWith(
      args: Vector[String],
      reviewerCheck: String => Option[String]
  ): Int =
    args.headOption match {
      case Some("evaluate")         => EvaluateCli.run(args.drop(1), reviewerCheck)
      case Some("candidate-recall") => CandidateRecallTool.run(args.drop(1), reviewerCheck)
      // P13B-A1: the /7 split, the calibration firewall, label corrections, held-out evaluation
      case Some(cmd) if SplitV7Cli.Commands.contains(cmd) =>
        SplitV7Cli.run(cmd, args.drop(1), reviewerCheck)
      // P16-WO-01b: the evaluation-only LLM command needs a model provider, which only the services
      // composition supplies (HeldOutLlmEvaluation.run); here it is refused, nothing read or written
      case Some(HeldOutLlmEvaluation.Command) =>
        System.err.println(HeldOutLlmEvaluation.NoProviderRefusal); 1
      case Some(cmd) if CommandFlags.contains(cmd) =>
        val (valueFlags, boolFlags) = CommandFlags(cmd)
        CliArgs.parse(args.drop(1), valueFlags, boolFlags) match {
          case Left(e) =>
            System.err.println(s"$cmd: usage error: $e"); 2
          case Right(o) =>
            // an unreadable, missing, directory or empty input path is a clean exit 2, like
            // evaluate-held-out / ResolveCli (the read happens before any write)
            try execParsed(args, o, reviewerCheck)
            catch {
              case e @ (_: java.io.IOException | _: java.nio.file.InvalidPathException) =>
                System.err.println(
                  s"$cmd: cannot read or write a file: ${e.getClass.getSimpleName}: ${e.getMessage}"
                )
                2
            }
        }
      case _ =>
        System.err.println(Usage)
        2
    }

  private def execParsed(
      args: Vector[String],
      o: Map[String, String],
      reviewerCheck: String => Option[String]
  ): Int = {
    args.headOption match {
      case Some("queue") =>
        val root = o
          .get("--repo-root")
          .map(Paths.get(_))
          .orElse(findRepoRoot(Paths.get(".")))
          .getOrElse(Paths.get("."))
        val optIn = o.contains(QueueBuilder.ExpansionOptIn)
        // P5-WO-43: the expansion is written only to an explicit new directory, never to the
        // frozen review-queue directory (refused before anything is read or written)
        if (optIn && !o.contains("--out-dir")) {
          System.err.println(
            s"queue: ${QueueBuilder.ExpansionOptIn} needs an explicit --out-dir; nothing written"
          )
          return 2
        }
        val out = o
          .get("--out-dir")
          .map(Paths.get(_))
          .getOrElse(root.resolve("modules/entity-resolution/review-queue"))
        // round 16 C-2: the expansion manifest block records the output directory (repository-relative
        // when it is inside the repository)
        // round 22 F-1: derived from the RESOLVED path (symbolic links and `..` in kernel order), not from a
        // lexical normalisation, so a `link/..` out-dir records where the write actually goes
        val outRecorded = ReviewCli.recordedOutputDir(out, root)
        // round 19 F-1: an explicit --out-dir that resolves (case-insensitively, symbolic links followed)
        // into review-queue is refused for EVERY queue run, default and opt-in, before anything is read or
        // written. The default regeneration (no --out-dir) writes the committed queue as before.
        if (o.contains("--out-dir") && EvaluateCli.cannotResolve(out)) {
          System.err.println(
            s"queue: cannot resolve --out-dir ($out) (symbolic link loop, too many links, or step budget exceeded); nothing written"
          )
          return 2
        }
        if (o.contains("--out-dir") && EvaluateCli.insideReviewQueue(out, root)) {
          System.err.println(
            s"queue refuses an explicit --out-dir inside a review-queue directory ($out); nothing written"
          )
          return 2
        }
        val expansion = if (optIn) Some(QueueBuilder.defaultExpansion(root)) else None
        QueueBuilder.run(root, o.contains("--with-suggestions"), expansion) match {
          case Left(e)  => System.err.println(s"queue: $e"); 2
          case Right(r) =>
            val newSha =
              SourceRecords.sha256(r.files("review-queue.jsonl").getBytes(StandardCharsets.UTF_8))
            val filled = QueueGuard.filledLabelFiles(out)
            if (optIn)
              r.manifest.objOpt
                .flatMap(_.get("expansion"))
                .flatMap(_.objOpt)
                .foreach(_.update("outputDir", ujson.Str(outRecorded)))
            val allFiles = r.files + ("review-queue-manifest.json" -> (ujson.write(
              r.manifest,
              indent = 2
            ) + "\n"))
            val identicalRerun = allFiles.forall((n, c) =>
              Files.isRegularFile(out.resolve(n)) &&
                Files.readString(out.resolve(n), StandardCharsets.UTF_8) == c
            )
            if (filled.nonEmpty && identicalRerun) {
              println(
                s"queue: byte-identical rerun; nothing written (label files present: ${filled.mkString(", ")})"
              )
              return 0
            }
            if (filled.nonEmpty) {
              System.err.println(
                s"queue: refusing to regenerate: ${filled.mkString(", ")} holds a non-empty label cell (labelling has begun); --force-regenerate does not override this"
              )
              return 1
            }
            val binders = QueueGuard.bindingFiles(out, newSha)
            val force = o.contains("--force-regenerate")
            if (binders.nonEmpty && !force) {
              System.err.println(
                s"queue: refusing to overwrite: ${binders.map(b => s"${b._1} binds queue ${b._2}").mkString("; ")}; the new queue hash is $newSha. Use --force-regenerate (recorded in regeneration-log.jsonl) only before any label exists."
              )
              return 1
            }
            // all-or-nothing: temp files, then atomic moves with rollback (`AtomicFiles`); the
            // regeneration log line is appended once the files are in place
            AtomicFiles.writeAll(out, allFiles)
            if (binders.nonEmpty)
              QueueGuard.logForce(
                out,
                "queue --force-regenerate",
                newSha,
                binders.map(b => ujson.Obj("file" -> b._1, "boundQueueSha256" -> b._2): ujson.Value)
              )
            println(
              s"wrote ${r.files.size + 1} files to $out; main pairs ${r.pairs.count(!_.synthetic)}"
            )
            r.expansion.foreach { e =>
              println(
                s"expansion ${QueueBuilder.ExpansionRel} sha256 ${e.dataSha256}: loaded ${e.recordsLoaded}, appended ${e.works.size}, duplicates removed ${e.duplicatesRemoved}"
              )
            }
            0
        }
      case Some("validate-labels") =>
        val r = for {
          q <- loadQueue(o)
          l <- o.get("--labels").toRight("--labels is required")
          rep <- LabelFile.validateWith(read(l), q._1, Instant.now(), reviewerCheck)
          batch <- o.get("--batch-manifest") match {
            case None    => Right(None)
            case Some(b) =>
              scala.util
                .Try(read(b))
                .toEither
                .left
                .map(_.getMessage)
                .flatMap(BatchBinding.parse)
                .map(Some(_))
          }
        } yield (rep, batch)
        r match {
          case Left(e)             => System.err.println(s"validate-labels: $e"); 2
          case Right((rep, batch)) =>
            // P5-WO-42: the validator version is reported on its own; it is never the toolVersion
            println(s"validatorVersion=${LabelFile.ValidatorVersion}")
            println(
              s"accepted=${rep.accepted.size} rejected=${rep.rejected.size} unlabelledRows=${rep.unlabelledRows} queuePairsWithoutRow=${rep.queuePairsWithoutRow}"
            )
            // report only: a labelled pair outside the frozen batch is listed, never refused
            batch.foreach { b =>
              val out = BatchBinding.outside(rep.accepted.map(_.pairId), b)
              println(
                s"labelledPairsOutsideBatch=${out.size} (batch sha256 ${b.sha256}; report only, not refused)"
              )
              out.take(20).foreach(id => println(s"OUTSIDE-BATCH $id"))
            }
            rep.rejected.foreach(x =>
              println(s"REJECTED record ${x.record} ${x.pairId}: ${x.reason}")
            )
            if (rep.rejected.isEmpty) 0 else 1
        }
      case Some(cmd @ ("freeze-split" | "check-split")) =>
        val r = for {
          q <- loadQueue(o)
          lp <- o.get("--labels").toRight("--labels is required")
          text = read(lp)
          rep <- LabelFile.validateWith(text, q._1, Instant.now(), reviewerCheck)
          _ <- Either.cond(
            rep.rejected.isEmpty,
            (),
            s"label file has ${rep.rejected.size} rejected rows; fix them first"
          )
          batchSha <- o.get("--batch-manifest") match {
            case None    => Right(None)
            case Some(b) =>
              scala.util
                .Try(read(b))
                .toEither
                .left
                .map(_.getMessage)
                .flatMap(BatchBinding.parse)
                .flatMap { x =>
                  // the batch must have been frozen from THIS queue: the shared rule of BatchBinding
                  BatchBinding.queueProblems(x, q._2).headOption match {
                    case Some(p) => Left(s"batch manifest $b: $p; refusing to bind a split to it")
                    case None    => Right(Some(x.sha256))
                  }
                }
          }
        } yield (q, rep, SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8)), batchSha)
        r match {
          case Left(e)                                       => System.err.println(s"$cmd: $e"); 2
          case Right(((entries, qsha), rep, lsha, batchSha)) =>
            if (cmd == "freeze-split" && !rep.accepted.exists(_.value != LabelValue.UNSURE)) {
              // an unfilled template (or only UNSURE rows) would freeze an empty split and then
              // block the real freeze through overwrite protection
              System.err.println(
                "freeze-split: the label file has no decisive (MATCH / NON_MATCH) label; refusing to freeze an empty split. Nothing was written."
              )
              2
            } else if (cmd == "freeze-split") {
              val outP = Paths.get(o.getOrElse("--out", "split-manifest.json"))
              val a = SplitDesign.assign(rep.accepted, entries)
              val leaks = SplitDesign.leakage(a, entries)
              val body =
                ujson.write(
                  SplitDesign.manifest(
                    a,
                    rep.accepted,
                    qsha,
                    lsha,
                    queue = entries,
                    batchManifestSha256 = batchSha
                  ),
                  indent = 2
                ) + "\n"
              if (leaks.nonEmpty) { leaks.foreach(System.err.println); 1 }
              else if (Files.exists(outP) && read(outP.toString) != body) {
                System.err.println(s"refusing to overwrite a different frozen split at $outP"); 1
              } else {
                Files.writeString(outP, body, StandardCharsets.UTF_8);
                println(s"froze ${a.size} pairs to $outP"); 0
              }
            } else {
              // an unreadable manifest PATH is an input error (exit 2, the IOException is handled by
              // the caller); a manifest that reads but is not JSON, or does not verify, is a refusal
              val text = read(o.getOrElse("--manifest", "split-manifest.json"))
              scala.util.Try {
                val m = SafeJson.parse(text)
                val problems = SplitDesign.verify(m, rep.accepted, entries, lsha, qsha)
                // a supplied batch manifest must be the one the split was frozen with
                val batchProblems = batchSha.toVector.flatMap { h =>
                  m.obj.get("batchManifestSha256").flatMap(_.strOpt) match {
                    case Some(recorded) if recorded == h => Vector.empty[String]
                    case Some(recorded)                  =>
                      Vector(
                        s"the supplied batch manifest (sha256 $h) is not the one the split was frozen with (sha256 $recorded)"
                      )
                    case None =>
                      Vector(
                        s"the supplied batch manifest (sha256 $h) cannot be bound: the split manifest records no batchManifestSha256 (it was frozen without --batch-manifest)"
                      )
                  }
                }
                (problems ++ batchProblems, SplitDesign.validatorVersionOf(m))
              }.toEither match {
                case Left(e) =>
                  System.err.println(s"check-split: split manifest unreadable: ${e.getMessage}"); 1
                case Right((problems, validator)) =>
                  problems.foreach(println)
                  if (problems.isEmpty) {
                    // P5-WO-42: the recorded validator version (v5 manifests record none)
                    println(s"labelValidatorVersion: $validator")
                    println("split verified: no leakage, hashes match")
                    0
                  } else 1
              }
            }
        }
      case Some("freeze-batch") => freezeBatch(o, o.contains("--force-regenerate"))
      case _                    =>
        System.err.println(
          "usage: queue | validate-labels | freeze-split | check-split | freeze-batch | evaluate (see modules/entity-resolution/README.md)"
        )
        2
    }
  }
}
