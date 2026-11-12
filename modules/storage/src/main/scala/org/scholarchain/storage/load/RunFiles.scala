package org.scholarchain.storage.load

import java.security.MessageDigest

import org.scholarchain.core.{ContentHash, Hashing, LoadEntry}
import org.scholarchain.storage.api.{ObjectKey, ObjectStore, StorageError}

/** One data file of a table: its name below the table folder, its key, bytes and sha256. */
final case class DataFile(relativeName: String, key: ObjectKey, bytes: Array[Byte], sha256: String)

/** The files of one load entry: the data files (only `part-*`), and the markers left out. */
final case class TableFiles(data: Vector[DataFile], markers: Vector[ObjectKey])

/** Reading a table from an explicit list of data files, never from the bare directory.
  *
  * Spark leaves `_SUCCESS`, `._SUCCESS.crc` and `.part-*.crc` in every table directory (review
  * round 4 finding 6). A relative name with any segment starting with `_` or `.` is a marker and is
  * left out, exactly as `ContentHash` leaves it out on the producer side. Every other object must
  * be a Spark part file (`part-<digits>` with optional extensions); anything else refuses the
  * entry. The `sha256` of every data file is computed from its bytes and the entry's `contentHash`
  * is recomputed with core `ContentHash.ofFiles`, so the file list used is exactly the one Spark
  * hashed.
  */
object RunFiles {

  private val PartName = "^part-[0-9]+(\\.[A-Za-z0-9]+)*$".r

  def sha256(bytes: Array[Byte]): String =
    "sha256:" + Hashing.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

  /** True when any segment of a relative name starts with `_` or `.`. */
  def isMarker(relativeName: String): Boolean =
    relativeName.split("/").exists(s => s.startsWith("_") || s.startsWith("."))

  /** True for a Spark data file name (`part-00000`, `part-00000.csv`, `part-00000.snappy.parquet`).
    */
  def isPart(relativeName: String): Boolean =
    PartName.matches(relativeName.substring(relativeName.lastIndexOf('/') + 1))

  /** The path below the run root: the part after the path segment equal to `runId`. Producer paths
    * are absolute local paths or URIs (`.../<runId>/neptune/Researcher`); the run root itself is
    * the empty string.
    */
  def relativeToRun(path: String, runId: String, at: String): Either[LoadRefusal, String] = {
    val segments = Option(path).map(_.split("/", -1).toVector).getOrElse(Vector.empty)
    val i = segments.indexOf(runId)
    if (path == null || i < 0)
      Left(
        LoadRefusal(RefusalCode.PATH_OUTSIDE_RUN_ROOT, at, s"'$path' is not inside the run $runId")
      )
    else {
      val rest = segments.drop(i + 1).filter(_.nonEmpty)
      if (rest.exists(s => s == "." || s == ".."))
        Left(
          LoadRefusal(RefusalCode.PATH_OUTSIDE_RUN_ROOT, at, s"'$path' has a '.' or '..' segment")
        )
      else Right(rest.mkString("/"))
    }
  }

  /** Every key under `prefix`, following continuation tokens, at most `maxPages` pages. Each page
    * call is retried on transient errors with `policy`; a permanent error is returned as is.
    */
  def listAll(
      store: ObjectStore,
      bucket: String,
      prefix: String,
      pageSize: Int,
      maxPages: Int,
      policy: RetryPolicy,
      sleeper: Sleeper
  ): Either[StorageError, Vector[ObjectKey]] = {
    @annotation.tailrec
    def loop(
        token: Option[String],
        acc: Vector[ObjectKey],
        pages: Int
    ): Either[StorageError, Vector[ObjectKey]] =
      if (pages >= maxPages)
        Left(StorageError.LimitExceeded("maxListPages", s"more than $maxPages pages under $prefix"))
      else
        Retry.run(policy, sleeper)(store.list(bucket, prefix, pageSize, token)).result match {
          case Left(e)                          => Left(e)
          case Right(page) if page.next.isEmpty => Right(acc ++ page.keys)
          case Right(page)                      => loop(page.next, acc ++ page.keys, pages + 1)
        }
    loop(None, Vector.empty, 0)
  }

  /** The data files of `entry`, below `root` (the run folder). */
  def tableFiles(
      store: ObjectStore,
      root: ObjectKey,
      runId: String,
      entry: LoadEntry,
      at: String,
      settings: LoadSettings,
      sleeper: Sleeper
  ): Either[LoadRefusal, TableFiles] = {
    val perPath = entry.paths.zipWithIndex.map { (p, i) =>
      for {
        rel <- relativeToRun(p, runId, s"$at.paths[$i]")
        folder = root.key + (if (rel.isEmpty) "" else rel + "/")
        keys <- listAll(
          store,
          root.bucket,
          folder,
          settings.listPageSize,
          settings.maxListPages,
          settings.retry,
          sleeper
        ).left
          .map(LoadRefusal.storage(s"$at.paths[$i]", _))
      } yield keys.map(k => (k.key.stripPrefix(folder), k))
    }
    perPath.collectFirst { case Left(r) => r } match {
      case Some(r) => Left(r)
      case None    =>
        val named = perPath.collect { case Right(ks) => ks }.flatten
        val (markers, data) = named.partition((n, _) => isMarker(n))
        data.find((n, _) => !isPart(n)) match {
          case Some((n, k)) =>
            Left(
              LoadRefusal(
                RefusalCode.UNEXPECTED_DATA_FILE,
                at,
                s"${k.uri} is neither a Spark part file nor a marker"
              )
            )
          case None =>
            readAll(store, data, at, settings, sleeper).flatMap { files =>
              verifyHash(entry, files, at).map(_ => TableFiles(files, markers.map(_._2)))
            }
        }
    }
  }

  /** Reads every data file; `head` and `get` are retried on transient errors, and a permanent error
    * refuses the entry with the error's message (`STORAGE_FAILURE`), never silently.
    */
  private def readAll(
      store: ObjectStore,
      data: Vector[(String, ObjectKey)],
      at: String,
      settings: LoadSettings,
      sleeper: Sleeper
  ): Either[LoadRefusal, Vector[DataFile]] =
    data.sortBy(_._1).foldLeft[Either[LoadRefusal, Vector[DataFile]]](Right(Vector.empty)) {
      case (Left(r), _)         => Left(r)
      case (Right(acc), (n, k)) =>
        Retry.run(settings.retry, sleeper)(store.head(k)).result match {
          case Left(e) => Left(LoadRefusal.storage(s"$at ${k.uri}", e))
          case Right(Some(m)) if m.length > settings.maxFileBytes =>
            Left(
              LoadRefusal(
                RefusalCode.FILE_TOO_LARGE,
                at,
                s"${k.uri} has ${m.length} bytes, more than ${settings.maxFileBytes}"
              )
            )
          case Right(_) =>
            Retry.run(settings.retry, sleeper)(store.get(k)).result match {
              case Left(e)  => Left(LoadRefusal.storage(s"$at ${k.uri}", e))
              case Right(o) => Right(acc :+ DataFile(n, k, o.bytes, sha256(o.bytes)))
            }
        }
    }

  /** The entry's `contentHash` recomputed over the files read (an empty table hashes ""). */
  def verifyHash(
      entry: LoadEntry,
      files: Vector[DataFile],
      at: String
  ): Either[LoadRefusal, Unit] = {
    val computed =
      if (files.isEmpty) Right(Hashing.textHash(""))
      else ContentHash.ofFiles(files.map(f => (f.relativeName, f.sha256))).left.map(_.message)
    computed match {
      case Left(why) => Left(LoadRefusal(RefusalCode.CONTENT_HASH_MISMATCH, at, why))
      case Right(h) if h != entry.contentHash =>
        Left(
          LoadRefusal(
            RefusalCode.CONTENT_HASH_MISMATCH,
            s"$at.contentHash",
            s"the ${files.size} data files hash to $h, the manifest says ${entry.contentHash}"
          )
        )
      case Right(_) if files.isEmpty && entry.recordCount > 0 =>
        Left(LoadRefusal(RefusalCode.NO_DATA_FILES, at, "no data file, but recordCount > 0"))
      case Right(_) => Right(())
    }
  }
}
