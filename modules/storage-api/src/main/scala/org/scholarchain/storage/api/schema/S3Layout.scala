package org.scholarchain.storage.api.schema

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

import org.scholarchain.core.{IdFormat, LoadTarget, NeptuneCsvKind, OutputFormat, SourceType}
import org.scholarchain.core.config.StorageConfig
import org.scholarchain.storage.api.{ObjectKey, ServiceLimits, StorageError}

/** The six top-level prefixes of the data lake (README Phase 7 "Ordinary S3"). */
enum DataPrefix(val segment: String) {
  case Raw extends DataPrefix("raw")
  case Curated extends DataPrefix("curated")
  case Graph extends DataPrefix("graph")
  case SemanticContext extends DataPrefix("semantic-context")
  case Reports extends DataPrefix("reports")
  case Logs extends DataPrefix("logs")
}

/** S3 prefixes and the versioned key layout. Every key starts with its `DataPrefix` and carries the
  * version of what it holds (dataset snapshot or source version, run ID, index version), so a new
  * run or version writes new keys and never overwrites an old one.
  *
  * {{{
  * raw/<source id>/<source version>/<relative path>                         rawBucket
  * curated/hadoop/<snapshot>/<hadoop run>/<table>/<part file>               curatedBucket
  * curated/entity-resolution/<snapshot>/<er run>/<relative path>           curatedBucket
  * graph/spark/<snapshot>/<spark run>/<relative path in the run root>       graphBucket
  * graph/neptune-load/<spark run>/<nodes|relationships>/<set tag>/<layout>/<file> graphBucket
  * semantic-context/<index id>/<spark run>/<summary id>.json                ragBucket
  * curated/embeddings/<model id>/<dimension>/<text sha256 hex>.f32         curatedBucket
  * reports/load-rejections/<spark run>/<target>/<name>.<format>.<tag>.jsonl   reports bucket
  * reports/load-rejections/<spark run>/<target>/<name>.<format>.withheld-by-cap.<tag>.jsonl
  * reports/load-reports/<spark run>/load-report.<tag>.json                  reports bucket
  * logs/<component>/<run>/<name>                                            logs bucket
  * }}}
  *
  * Buckets come from configuration (`StorageConfig`, `config-v1`). The reports bucket is
  * `storage.reportsBucket` and the logs bucket `storage.logsBucket`; when either is not configured
  * (`None`), its prefix lives in `curatedBucket` (the documented storage choice named in core's
  * `StorageConfig`). The curated prefix keeps the Hadoop enrichment export (review round 4 finding
  * 5), so an AFFILIATED_WITH `sourceEvidence` pointer `author-enrichment/<source>/<id>` resolves to
  * `curated/hadoop/<snapshot>/<hadoop run>/enrichment/`.
  *
  * The Neptune staging folder of one kind carries a set tag: the first 16 hex characters of the
  * sha256 of the staged set (every `<layout>/<file>` with its sha256), so a different set of staged
  * tables is a new folder (loaded with mode NEW) and a folder never gains or loses a file (review
  * round 8 finding 2).
  *
  * A key segment is kept as is when it uses only `[A-Za-z0-9._=-]`; any other character is
  * percent-encoded (UTF-8, `URLEncoder` with `%20` for a space), so an ID such as `sum-v1:ab` is
  * `sum-v1%3Aab`. `.` and `..` are never segments.
  */
object S3Layout {

  private val Plain = "^[A-Za-z0-9._=-]+$".r

  /** One key segment, encoded when needed. */
  def segment(s: String): Either[StorageError, String] =
    if (s == null || s.isEmpty) Left(StorageError.Invalid("a key segment must not be empty"))
    else if (s == "." || s == "..") Left(StorageError.Invalid(s"'$s' is not a key segment"))
    else if (Plain.matches(s)) Right(s)
    else Right(URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"))

  /** A `/`-separated relative path, each segment encoded with `segment`. */
  def relative(path: String): Either[StorageError, String] =
    if (path == null || path.isEmpty || path.startsWith("/"))
      Left(StorageError.Invalid(s"'$path' is not a relative path"))
    else
      path
        .split("/", -1)
        .toVector
        .map(segment)
        .foldLeft[Either[StorageError, Vector[String]]](
          Right(Vector.empty)
        )((acc, s) => acc.flatMap(xs => s.map(xs :+ _)))
        .map(_.mkString("/"))

  /** The bucket of a prefix. */
  def bucketFor(prefix: DataPrefix, storage: StorageConfig): String = prefix match {
    case DataPrefix.Raw             => storage.rawBucket
    case DataPrefix.Curated         => storage.curatedBucket
    case DataPrefix.Graph           => storage.graphBucket
    case DataPrefix.SemanticContext => storage.ragBucket
    case DataPrefix.Reports         => storage.reportsBucket.getOrElse(storage.curatedBucket)
    case DataPrefix.Logs            => storage.logsBucket.getOrElse(storage.curatedBucket)
  }

  private val Tag = "^[0-9a-f]{16}$".r

  private def tag(t: String): Either[StorageError, String] =
    if (t != null && Tag.matches(t)) Right(t)
    else Left(StorageError.Invalid("a content or set tag is 16 lowercase hex characters"))

  private def build(
      storage: StorageConfig,
      prefix: DataPrefix,
      parts: Vector[String],
      folder: Boolean
  ): Either[StorageError, ObjectKey] = {
    val encoded = parts.foldLeft[Either[StorageError, Vector[String]]](Right(Vector.empty)) {
      (acc, p) => acc.flatMap(xs => (if (p.contains('/')) relative(p) else segment(p)).map(xs :+ _))
    }
    encoded.flatMap { ss =>
      val key = (prefix.segment +: ss).mkString("/") + (if (folder) "/" else "")
      ObjectKey.of(bucketFor(prefix, storage), key)
    }
  }

  private def run(id: String): Either[StorageError, String] =
    if (IdFormat.isRunId(id)) Right(id) else Left(StorageError.Invalid(s"'$id' is not a run ID"))

  /** `raw/<source id>/<source version>/<relative path>`. */
  def raw(
      storage: StorageConfig,
      source: SourceType,
      sourceVersion: String,
      path: String
  ): Either[StorageError, ObjectKey] =
    build(storage, DataPrefix.Raw, Vector(source.id, sourceVersion, path), folder = false)

  /** Folder `curated/hadoop/<snapshot>/<hadoop run>/<table>/`. */
  def curatedHadoopTable(
      storage: StorageConfig,
      snapshot: String,
      hadoopRunId: String,
      table: String
  ): Either[StorageError, ObjectKey] =
    run(hadoopRunId).flatMap(r =>
      build(storage, DataPrefix.Curated, Vector("hadoop", snapshot, r, table), folder = true)
    )

  /** Folder `curated/entity-resolution/<snapshot>/<entity-resolution run>/`: the output root of one
    * entity-resolution run (decisions, adjudications, review queue exports) in `curatedBucket`. The
    * Phase 12 entity-resolution task role reads and writes exactly the keys under
    * `curated/entity-resolution/` (`infra/terraform/modules/runtime/main.tf`), and the loader and
    * runtime roles cannot write them.
    */
  def curatedEntityResolutionRun(
      storage: StorageConfig,
      snapshot: String,
      runId: String
  ): Either[StorageError, ObjectKey] =
    run(runId).flatMap(r =>
      build(storage, DataPrefix.Curated, Vector("entity-resolution", snapshot, r), folder = true)
    )

  /** One file `curated/entity-resolution/<snapshot>/<run>/<relative path>`; each segment of `path`
    * is encoded with `segment`. Written create-only (`ObjectStore.putIfAbsent`), like every other
    * versioned key.
    */
  def curatedEntityResolution(
      storage: StorageConfig,
      snapshot: String,
      runId: String,
      path: String
  ): Either[StorageError, ObjectKey] =
    run(runId).flatMap(r =>
      build(
        storage,
        DataPrefix.Curated,
        Vector("entity-resolution", snapshot, r, path),
        folder = false
      )
    )

  /** Folder `graph/spark/<snapshot>/<spark run>/`: the Spark run root as written by Spark. */
  def sparkRun(
      storage: StorageConfig,
      snapshot: String,
      sparkRunId: String
  ): Either[StorageError, ObjectKey] =
    run(sparkRunId).flatMap(r =>
      build(storage, DataPrefix.Graph, Vector("spark", snapshot, r), folder = true)
    )

  /** One staged set of one kind: `graph/neptune-load/<run>/<nodes|relationships>/<set tag>/`, the
    * `source` of one bulk-load request. It holds only validated data files, so the bulk loader
    * never sees a `_SUCCESS` or `.crc`.
    */
  def neptuneStaging(
      storage: StorageConfig,
      sparkRunId: String,
      kind: NeptuneCsvKind,
      setTag: String
  ): Either[StorageError, ObjectKey] =
    for {
      r <- run(sparkRunId)
      t <- tag(setTag)
      k <- build(
        storage,
        DataPrefix.Graph,
        Vector("neptune-load", r, kindSegment(kind), t),
        folder = true
      )
    } yield k

  /** One staged file: `graph/neptune-load/<run>/<kind>/<set tag>/<layout>/<file>`. */
  def neptuneStagingFile(
      storage: StorageConfig,
      sparkRunId: String,
      kind: NeptuneCsvKind,
      setTag: String,
      layout: String,
      fileName: String
  ): Either[StorageError, ObjectKey] =
    for {
      r <- run(sparkRunId)
      t <- tag(setTag)
      k <- build(
        storage,
        DataPrefix.Graph,
        Vector("neptune-load", r, kindSegment(kind), t, layout, fileName),
        folder = false
      )
    } yield k

  def kindSegment(kind: NeptuneCsvKind): String = kind match {
    case NeptuneCsvKind.NODE         => "nodes"
    case NeptuneCsvKind.RELATIONSHIP => "relationships"
  }

  /** `semantic-context/<index id>/<run>/<summary id>.json`: the long text behind one vector. */
  def semanticContext(
      storage: StorageConfig,
      indexId: String,
      sparkRunId: String,
      summaryId: String
  ): Either[StorageError, ObjectKey] =
    // `build` encodes each part once.
    run(sparkRunId).flatMap(r =>
      build(
        storage,
        DataPrefix.SemanticContext,
        Vector(indexId, r, summaryId + ".json"),
        folder = false
      )
    )

  /** `curated/embeddings/<model id>/<dimension>/<text sha256 hex>.f32`: the embedding of one text
    * (by its `textHash`) under one embedding model version and dimension, kept so that a later load
    * of the same text with the same model never calls the embedder again (P8-WO-01). The key names
    * its whole identity, so it is written once (create-only) and never replaced. The model ID is
    * percent-encoded as one segment (`amazon.titan-embed-text-v2:0` becomes
    * `amazon.titan-embed-text-v2%3A0`).
    */
  def embeddingCache(
      storage: StorageConfig,
      modelId: String,
      dimension: Int,
      textHash: String
  ): Either[StorageError, ObjectKey] =
    if (!IdFormat.isTextHash(textHash))
      Left(StorageError.Invalid("a text hash is sha256: and 64 lowercase hex"))
    else if (
      dimension < ServiceLimits.VectorMinDimension || dimension > ServiceLimits.VectorMaxDimension
    )
      Left(StorageError.Invalid("dimension must be within 1..4096"))
    else if (modelId == null || modelId.trim.isEmpty || modelId.contains('/'))
      Left(StorageError.Invalid("a model ID is a non-blank segment without '/'"))
    else
      build(
        storage,
        DataPrefix.Curated,
        Vector("embeddings", modelId, dimension.toString, textHash.stripPrefix("sha256:") + ".f32"),
        folder = false
      )

  /** `reports/load-rejections/<run>/<target>/<name>.<format>.<content tag>.jsonl`. The tag is the
    * first 16 hex characters of the file's sha256, so the same rejections map to the same key (a
    * repeated load writes nothing) and different ones to a new key (nothing is overwritten).
    */
  def loadRejections(
      storage: StorageConfig,
      sparkRunId: String,
      target: LoadTarget,
      name: String,
      format: OutputFormat,
      contentTag: String
  ): Either[StorageError, ObjectKey] =
    // `build` encodes each part once.
    for {
      r <- run(sparkRunId)
      t <- tag(contentTag)
      k <- build(
        storage,
        DataPrefix.Reports,
        Vector("load-rejections", r, target.toString, s"$name.$format.$t.jsonl"),
        folder = false
      )
    } yield k

  /** `reports/load-rejections/<run>/<target>/<name>.<format>.withheld-by-cap.<content tag>.jsonl`
    * (P15-WO-15): the summary lines a run's total vector cap withheld, content-addressed like the
    * rejection files and under the same prefix (so a writer allowed to write rejections may write
    * it); `withheld-by-cap` keeps it apart from the rejection file of the same entry.
    */
  def loadCapWithheld(
      storage: StorageConfig,
      sparkRunId: String,
      target: LoadTarget,
      name: String,
      format: OutputFormat,
      contentTag: String
  ): Either[StorageError, ObjectKey] =
    for {
      r <- run(sparkRunId)
      t <- tag(contentTag)
      k <- build(
        storage,
        DataPrefix.Reports,
        Vector("load-rejections", r, target.toString, s"$name.$format.withheld-by-cap.$t.jsonl"),
        folder = false
      )
    } yield k

  /** `reports/load-reports/<run>/load-report.<content tag>.json`, content-addressed like the
    * rejection files, so a later attempt of the same run never collides with an earlier report.
    */
  def loadReport(
      storage: StorageConfig,
      sparkRunId: String,
      contentTag: String
  ): Either[StorageError, ObjectKey] =
    for {
      r <- run(sparkRunId)
      t <- tag(contentTag)
      k <- build(
        storage,
        DataPrefix.Reports,
        Vector("load-reports", r, s"load-report.$t.json"),
        false
      )
    } yield k

  /** `logs/<component>/<run>/<name>`. */
  def log(
      storage: StorageConfig,
      component: String,
      runId: String,
      name: String
  ): Either[StorageError, ObjectKey] =
    run(runId).flatMap(r => build(storage, DataPrefix.Logs, Vector(component, r, name), false))
}
