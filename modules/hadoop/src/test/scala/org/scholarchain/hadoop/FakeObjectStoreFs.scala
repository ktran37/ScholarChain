package org.scholarchain.hadoop

import java.io.{File, IOException}
import java.net.URI
import java.nio.file.Files

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{FSDataOutputStream, FileStatus, Path, RawLocalFileSystem}
import org.apache.hadoop.util.Progressable

/** Test-only `s3://wo01-bucket` file system over a local directory, used to exercise the export's
  * object-store branch without AWS. It models the EMR instance role constraints the export must
  * respect (`infra/terraform/modules/workflow/main.tf`, `emr_rw`, `emr_delete`; P15-WO-01 and the
  * P15-WO-01 review finding 1):
  *   - read and list only below `curated/hadoop/` (ListBucket prefix `curated/hadoop/` and below):
  *     a status probe of any key outside that prefix fails with an access error (not "not found");
  *   - `s3:DeleteObject` only on committer temporaries (a `_temporary` path segment), EMRFS
  *     directory markers (names ending `_$folder$`) and the two renamed Spark part-name shapes
  *     (`part-` plus five characters, `part-` plus six dash-separated fields), all below
  *     `curated/hadoop/` (see `deleteAllowed`): deleting any other file, in particular a `.jsonl`
  *     file or `export-manifest.json`, fails with an access error, as does a directory delete.
  *
  * Test knobs, read from the configuration when Hadoop creates the instance (per instance, no
  * global state; P15-WO-01 review finding 8): `BaseKey` (the local directory standing for the
  * bucket), `FailOnKey` (the create of the file with that name fails, an injected write failure)
  * and `RaceOnKey` (just before the create of the file with that name, another writer creates it,
  * so the create-only open fails with `FileAlreadyExistsException`). Not a model of S3 consistency
  * or of EMRFS directory markers.
  */
class FakeObjectStoreFs extends RawLocalFileSystem {
  private var base: File = new File("/nonexistent-fake-object-store")
  private var failOn: Option[String] = None
  private var raceOn: Option[String] = None

  override def initialize(uri: URI, conf: Configuration): Unit = {
    super.initialize(uri, conf)
    base = new File(
      Option(conf.get(FakeObjectStoreFs.BaseKey)).getOrElse(
        throw new IOException(s"${FakeObjectStoreFs.BaseKey} not set")
      )
    )
    failOn = Option(conf.get(FakeObjectStoreFs.FailOnKey))
    raceOn = Option(conf.get(FakeObjectStoreFs.RaceOnKey))
  }

  override def getUri: URI = URI.create("s3://wo01-bucket")

  override def pathToFile(path: Path): File =
    new File(base, path.toUri.getPath)

  private def key(f: Path): String = f.toUri.getPath.stripPrefix("/")

  private def allowed(f: Path): Boolean = key(f).startsWith("curated/hadoop/")

  override def getFileStatus(f: Path): FileStatus =
    if (!allowed(f)) throw new IOException(s"AccessDenied (fake IAM): status of $f")
    else super.getFileStatus(f)

  override def listStatus(f: Path): Array[FileStatus] =
    if (!allowed(f)) throw new IOException(s"AccessDenied (fake IAM): list of $f")
    else super.listStatus(f)

  override def delete(p: Path, recursive: Boolean): Boolean =
    if (pathToFile(p).isDirectory)
      throw new IOException(s"AccessDenied (fake IAM): directory delete of $p")
    else if (!FakeObjectStoreFs.deleteAllowed(key(p)))
      throw new IOException(s"AccessDenied (fake IAM): s3:DeleteObject on $p")
    else super.delete(p, recursive)

  override def create(
      f: Path,
      overwrite: Boolean,
      bufferSize: Int,
      replication: Short,
      blockSize: Long,
      progress: Progressable
  ): FSDataOutputStream =
    if (failOn.contains(f.getName))
      throw new IOException(s"injected write failure on ${f.getName}")
    else {
      if (raceOn.contains(f.getName)) {
        val t = pathToFile(f)
        Files.createDirectories(t.getParentFile.toPath)
        Files.writeString(t.toPath, "written by another writer")
      }
      super.create(f, overwrite, bufferSize, replication, blockSize, progress)
    }
}

object FakeObjectStoreFs {
  val BaseKey = "fake.s3.base"
  val FailOnKey = "fake.s3.fail-on"
  val RaceOnKey = "fake.s3.race-on"

  /** The `emr_delete` resource patterns of the EMR instance role, for keys below `curated/hadoop/`
    * (IAM `*` matches any run of characters including `/`, `?` exactly one character).
    */
  def deleteAllowed(key: String): Boolean =
    key.startsWith("curated/hadoop/") && {
      val rest = key.stripPrefix("curated/hadoop/")
      rest.matches(".*/_temporary/.*") || rest.endsWith("_$folder$") ||
      rest.matches(".*/part-.{5}") || rest.matches(".*/part-.*-.*-.*-.*-.*-.*")
    }

  /** A copy of `c` with the fake as `s3://` (not cached, so each `getFileSystem` reads these
    * knobs).
    */
  def configure(
      c: Configuration,
      base: File,
      failOn: Option[String] = None,
      raceOn: Option[String] = None
  ): Configuration = {
    val conf = new Configuration(c)
    conf.set("fs.s3.impl", classOf[FakeObjectStoreFs].getName)
    conf.setBoolean("fs.s3.impl.disable.cache", true)
    conf.set(BaseKey, base.getAbsolutePath)
    failOn.foreach(conf.set(FailOnKey, _))
    raceOn.foreach(conf.set(RaceOnKey, _))
    conf
  }
}
