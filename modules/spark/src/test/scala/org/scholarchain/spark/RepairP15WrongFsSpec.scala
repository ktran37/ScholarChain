package org.scholarchain.spark

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Paths, StandardOpenOption}

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.permission.FsPermission
import org.apache.hadoop.fs.{
  FSDataInputStream,
  FSDataOutputStream,
  FSInputStream,
  FileStatus,
  FileSystem,
  Path
}
import org.apache.hadoop.util.Progressable
import org.scholarchain.core.*

/** A test `FileSystem` for the scheme `bucketfs` that is bound to ONE authority (a "bucket"), as
  * S3A is: every path is checked with `checkPath`, so a path of another bucket is rejected with
  * "Wrong FS". `bucketfs://<bucket>/<key>` is stored at `<bucketfs.root>/<bucket>/<key>` on the
  * local disk. Only what `PassThrough.copyFile` needs is implemented.
  */
final class BucketFs extends FileSystem {
  private var uri: URI = scala.compiletime.uninitialized
  private var root: java.nio.file.Path = scala.compiletime.uninitialized

  override def initialize(name: URI, conf: Configuration): Unit = {
    super.initialize(name, conf)
    uri = URI.create(s"${name.getScheme}://${name.getAuthority}/")
    root = Paths.get(conf.get("bucketfs.root"))
  }

  private def local(p: Path): java.nio.file.Path = {
    checkPath(p) // throws IllegalArgumentException("Wrong FS ...") for another bucket
    val u = p.toUri
    root.resolve(uri.getAuthority).resolve(u.getPath.stripPrefix("/"))
  }

  override def getScheme: String = "bucketfs"
  override def getUri: URI = uri

  override def open(f: Path, bufferSize: Int): FSDataInputStream = {
    val bytes = Files.readAllBytes(local(f))
    new FSDataInputStream(new FSInputStream {
      private var pos = 0
      override def seek(p: Long): Unit = pos = p.toInt
      override def getPos: Long = pos.toLong
      override def seekToNewSource(targetPos: Long): Boolean = false
      override def read(): Int =
        if (pos >= bytes.length) -1 else { val b = bytes(pos) & 0xff; pos += 1; b }
    })
  }

  override def create(
      f: Path,
      permission: FsPermission,
      overwrite: Boolean,
      bufferSize: Int,
      replication: Short,
      blockSize: Long,
      progress: Progressable
  ): FSDataOutputStream = {
    val p = local(f)
    Files.createDirectories(p.getParent)
    val opts =
      if (overwrite) Seq(StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
      else Seq(StandardOpenOption.CREATE_NEW)
    new FSDataOutputStream(Files.newOutputStream(p, (opts :+ StandardOpenOption.WRITE)*), null)
  }

  override def append(f: Path, bufferSize: Int, progress: Progressable): FSDataOutputStream =
    throw new UnsupportedOperationException("append")
  override def rename(src: Path, dst: Path): Boolean =
    throw new UnsupportedOperationException("rename")
  override def delete(f: Path, recursive: Boolean): Boolean =
    throw new UnsupportedOperationException("delete")
  override def listStatus(f: Path): Array[FileStatus] =
    throw new UnsupportedOperationException("listStatus")
  override def setWorkingDirectory(dir: Path): Unit = ()
  override def getWorkingDirectory: Path = new Path(uri)
  override def mkdirs(f: Path, permission: FsPermission): Boolean = {
    Files.createDirectories(local(f)); true
  }
  override def getFileStatus(f: Path): FileStatus = {
    val p = local(f)
    if (!Files.exists(p)) throw new java.io.FileNotFoundException(f.toString)
    new FileStatus(Files.size(p), Files.isDirectory(p), 1, 1L << 26, 0L, f)
  }
}

/** Repair P15-WO-26 (A3-r3 EMR failure: `Wrong FS s3://<curated>//curated/... -expected
  * s3://<graph>` from `PassThrough.copyFile`).
  */
class RepairP15WrongFsSpec extends SparkSuite {

  private def bucketConf(): Configuration = {
    val conf = new Configuration(sc.hadoopConfiguration)
    conf.set("fs.bucketfs.impl", classOf[BucketFs].getName)
    conf.setBoolean("fs.bucketfs.impl.disable.cache", true)
    conf.set("bucketfs.root", tempDir("p15-buckets").toString)
    conf
  }

  test("the test FileSystem is bound to one bucket, as S3A is (Wrong FS for another bucket)") {
    val conf = bucketConf()
    val graphFs = new Path("bucketfs://graph/").getFileSystem(conf)
    val e = intercept[IllegalArgumentException](
      graphFs.open(new Path("bucketfs://curated/curated/x.jsonl"))
    )
    assert(e.getMessage.contains("Wrong FS"), e.getMessage)
  }

  test(
    "copyFile reads the source with the source bucket's FileSystem and writes with the target's"
  ) {
    val conf = bucketConf()
    val line = """{"a": 1}"""
    val bytes = s"$line\r\n\r\n$line\n".getBytes(UTF_8)
    val source =
      "bucketfs://curated/curated/entity-resolution/snapshot-s/run-r/decisions/task=WORK/outcome=UNRESOLVED/decisions.jsonl"
    val target =
      "bucketfs://graph/graph/spark/run-x/resolution-unresolved-decisions/task=WORK/part-00000"
    val out = new Path(source).getFileSystem(conf).create(new Path(source), false)
    try out.write(bytes)
    finally out.close()

    val copy = PassThrough.copyFile(conf, "task=WORK", source, target, None)

    val in = new Path(target).getFileSystem(conf).open(new Path(target))
    val written =
      try in.readAllBytes()
      finally in.close()
    assertEquals(written.toVector, bytes.toVector)
    assertEquals(copy.keptSha256, copy.sourceSha256)
    assertEquals((copy.sourceLines, copy.keptRecords, copy.keptAll), (3L, 2L, true))
    assertEquals((copy.source, copy.target), (source, target))
  }

  test("resolution input paths join the run directory with one slash (no '//' after the bucket)") {
    val run =
      "s3://scholarchain-course-dd22322b-curated/curated/entity-resolution/snapshot-2026-11-20/run-e06d31b74485315db4f459296a87d30f"
    for (dir <- Vector(run, s"$run/")) {
      val r = ResolutionRunInput(dir)
      val paths = ResolutionTask.values.toVector.flatMap(t => r.linksFile(t) +: r.decisionFiles(t))
      assertEquals(paths.size, 2 * (1 + MatchOutcome.values.size))
      paths.foreach { p =>
        assert(p.startsWith(s"$run/"), p)
        assert(!p.stripPrefix("s3://").contains("//"), p)
      }
      assertEquals(
        r.decisionFiles(ResolutionTask.RESEARCHER_IDENTITY)
          .find(_.contains("/outcome=UNRESOLVED/")),
        Some(s"$run/decisions/task=RESEARCHER_IDENTITY/outcome=UNRESOLVED/decisions.jsonl")
      )
    }
    // The '//' in the EMR message is the message format, not the path: the path's URI has host
    // = bucket and raw path = "/curated/...", and the S3A error formats it as "%s://%s/%s"
    // (scheme, host, raw path), which prints one extra slash.
    val u = new Path(
      s"$run/decisions/task=RESEARCHER_IDENTITY/outcome=UNRESOLVED/decisions.jsonl"
    ).toUri
    assertEquals(u.getHost, "scholarchain-course-dd22322b-curated")
    assert(u.getRawPath.startsWith("/curated/entity-resolution/"), u.getRawPath)
    assert(!u.getRawPath.startsWith("//"), u.getRawPath)
    assert(
      String
        .format("%s://%s/%s", u.getScheme, u.getHost, u.getRawPath)
        .startsWith("s3://scholarchain-course-dd22322b-curated//curated/")
    )
  }
}
