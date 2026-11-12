package org.scholarchain.storage.load

import org.scholarchain.core.{ContentHash, RunInput, SourceType}
import org.scholarchain.storage.api.{ObjectKey, ObjectMeta, ObjectStore, PutOutcome}
import org.scholarchain.storage.api.schema.S3Layout

/** Where an AFFILIATED_WITH `sourceEvidence` pointer leads: the curated folder holding the Hadoop
  * enrichment export of the run, and the record key inside it (source and percent-encoded author
  * ID, as in the pointer). Reading the record itself needs the export's file format (Hadoop
  * SequenceFile), which is not a storage concern.
  */
final case class CuratedRecordRef(folder: ObjectKey, source: SourceType, encodedAuthorId: String)

/** Result of keeping the enrichment export in the curated prefix. */
final case class CuratedResult(
    folder: ObjectKey,
    files: Int,
    written: Long,
    unchanged: Long,
    contentHash: String
)

/** The curated prefix keeps the Hadoop enrichment export (review round 4 finding 5), so the
  * AFFILIATED_WITH pointer `author-enrichment/<source>/<id>` resolves.
  *
  * The export is the Spark run's input `hadoop-enrichment` (`SparkRunManifest.inputs`); its copy
  * lives at `curated/hadoop/<snapshot>/<hadoop run>/enrichment/` (`S3Layout.curatedHadoopTable`).
  * `keep` copies the data files (never `_SUCCESS` or `.crc`) from where Hadoop wrote them with
  * create-only puts, then recomputes `ContentHash.ofFiles` over the curated copy and requires it to
  * equal the input's `contentHash`, so the copy is exactly the export Spark read.
  */
object CuratedEnrichment {

  val InputName: String = "hadoop-enrichment"
  val Table: String = "enrichment"

  def folder(
      storageSnapshot: String,
      input: RunInput,
      settings: LoadSettings
  ): Either[LoadRefusal, ObjectKey] =
    input.runId match {
      case None =>
        Left(LoadRefusal(RefusalCode.ENRICHMENT_NOT_CURATED, InputName, "the input has no run ID"))
      case Some(r) =>
        S3Layout
          .curatedHadoopTable(settings.storage, storageSnapshot, r, Table)
          .left
          .map(LoadRefusal.storage(InputName, _))
    }

  /** Copies (when `from` is given) and verifies the curated copy.
    *
    * The source export is read and its `ContentHash.ofFiles` checked against the input's
    * `contentHash` BEFORE any put (review round 8 finding 8): a wrong source never reaches the
    * create-only curated folder, where it could not be replaced. The curated copy is then hashed
    * again. Every list and get is retried on transient errors.
    */
  def keep(
      store: ObjectStore,
      from: Option[ObjectKey],
      snapshot: String,
      input: RunInput,
      settings: LoadSettings,
      sleeper: Sleeper
  ): Either[LoadRefusal, CuratedResult] =
    folder(snapshot, input, settings).flatMap { target =>
      def files(at: ObjectKey) =
        RunFiles
          .listAll(
            store,
            at.bucket,
            at.key,
            settings.listPageSize,
            settings.maxListPages,
            settings.retry,
            sleeper
          )
          .left
          .map(LoadRefusal.storage(at.uri, _))
          .map(_.map(k => (k.key.stripPrefix(at.key), k)).filterNot((n, _) => RunFiles.isMarker(n)))
      // Each file's size is checked with `head` before it is read into memory (review round 11,
      // finding 6 omission): a file above `maxFileBytes` refuses the copy, as in `RunFiles`.
      def read(fs: Vector[(String, ObjectKey)]) =
        fs.foldLeft[Either[LoadRefusal, Vector[(String, ObjectKey, Array[Byte])]]](
          Right(Vector.empty)
        ) {
          case (Left(r), _)         => Left(r)
          case (Right(acc), (n, k)) =>
            Retry
              .run(settings.retry, sleeper)(store.head(k))
              .result
              .left
              .map(LoadRefusal.storage(k.uri, _))
              .flatMap {
                case Some(m) if m.length > settings.maxFileBytes =>
                  Left(
                    LoadRefusal(
                      RefusalCode.FILE_TOO_LARGE,
                      k.uri,
                      s"has ${m.length} bytes, more than ${settings.maxFileBytes}"
                    )
                  )
                case _ =>
                  Retry
                    .run(settings.retry, sleeper)(store.get(k))
                    .result
                    .left
                    .map(LoadRefusal.storage(k.uri, _))
                    .map(o => acc :+ (n, k, o.bytes))
              }
        }
      def verified(at: ObjectKey, what: String, fs: Vector[(String, ObjectKey, Array[Byte])]) =
        (if (fs.isEmpty)
           Left(LoadRefusal(RefusalCode.ENRICHMENT_NOT_CURATED, at.uri, "holds no data file"))
         else
           ContentHash
             .ofFiles(fs.map((n, _, b) => n -> RunFiles.sha256(b)))
             .left
             .map(v => LoadRefusal(RefusalCode.ENRICHMENT_NOT_CURATED, at.uri, v.message)))
          .flatMap { hash =>
            if (hash == input.contentHash) Right(hash)
            else
              Left(
                LoadRefusal(
                  RefusalCode.ENRICHMENT_NOT_CURATED,
                  at.uri,
                  s"the $what hashes to $hash, the run input says ${input.contentHash}"
                )
              )
          }
      val copied = from match {
        case None      => Right((0L, 0L))
        case Some(src) =>
          for {
            fs <- files(src)
            source <- read(fs)
            _ <- verified(src, "source export", source)
            counts <- source.foldLeft[Either[LoadRefusal, (Long, Long)]](Right((0L, 0L))) {
              case (Left(r), _)               => Left(r)
              case (Right((w, u)), (n, k, b)) =>
                (for {
                  key <- ObjectKey.of(target.bucket, target.key + n)
                  meta = ObjectMeta(RunFiles.sha256(b), b.length.toLong, Some(k.uri), input.runId)
                  out <- Retry
                    .run(settings.retry, sleeper)(store.putIfAbsent(key, b, meta))
                    .result
                } yield out).left.map(LoadRefusal.storage(k.uri, _)).map {
                  case PutOutcome.Created   => (w + 1, u)
                  case PutOutcome.Unchanged => (w, u + 1)
                }
            }
          } yield counts
      }
      for {
        counts <- copied
        fs <- files(target)
        curated <- read(fs)
        hash <- verified(target, "curated copy", curated)
      } yield CuratedResult(target, curated.size, counts._1, counts._2, hash)
    }

  private val Pointer = "^author-enrichment/([a-z0-9-]+)/([^/]+)$".r

  /** The curated location of an AUTHOR_ENRICHMENT `sourceEvidence` pointer. */
  def resolve(
      pointer: String,
      snapshot: String,
      input: RunInput,
      settings: LoadSettings
  ): Either[LoadRefusal, CuratedRecordRef] =
    pointer match {
      case Pointer(source, encoded) =>
        SourceType.values.find(_.id == source) match {
          case None =>
            Left(
              LoadRefusal(RefusalCode.ENRICHMENT_NOT_CURATED, pointer, s"unknown source '$source'")
            )
          case Some(s) =>
            folder(snapshot, input, settings).map(f => CuratedRecordRef(f, s, encoded))
        }
      case _ =>
        Left(
          LoadRefusal(
            RefusalCode.ENRICHMENT_NOT_CURATED,
            String.valueOf(pointer),
            "not an author-enrichment pointer"
          )
        )
    }
}
