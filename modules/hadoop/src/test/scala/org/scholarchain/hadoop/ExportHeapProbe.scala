package org.scholarchain.hadoop

import java.lang.management.{ManagementFactory, MemoryType}
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration

/** Child-JVM probe for the export's heap need (P15-WO-01a). `main <runDir> <outDir> <spillDir>
  * <sortBufferBytes>` (an empty spill directory or buffer means the default) runs
  * `Phase4JsonlExport.exportRunFs` on local paths and prints one JSON line: the file infos, the
  * JVM's maximum heap, and the sum of the peak usage of every heap memory pool (an upper bound of
  * the real peak, because pools peak at different times). Exit 0 on success, 2 on a `Left`, 3 on
  * `OutOfMemoryError`.
  */
object ExportHeapProbe {

  def main(args: Array[String]): Unit = {
    val Array(runDir, outDir, spillDir, buffer) = args
    val conf = new Configuration()
    conf.set("fs.defaultFS", "file:///")
    if (spillDir.nonEmpty) {
      Files.createDirectories(Paths.get(spillDir))
      conf.set(Phase4JsonlExport.SpillDirKey, spillDir)
    }
    if (buffer.nonEmpty) conf.setLong(Phase4JsonlExport.SortBufferKey, buffer.toLong)
    val result =
      try Phase4JsonlExport.exportRunFs(conf, runDir, outDir)
      catch {
        case _: OutOfMemoryError =>
          System.err.println("OutOfMemoryError")
          sys.exit(3)
      }
    val pools = ManagementFactory.getMemoryPoolMXBeans.asScala.filter(_.getType == MemoryType.HEAP)
    val peak = pools.map(_.getPeakUsage.getUsed).sum
    result match {
      case Left(why) =>
        System.err.println(why)
        sys.exit(2)
      case Right(r) =>
        println(
          ujson.write(
            ujson.Obj(
              "maxHeapBytes" -> Runtime.getRuntime.maxMemory.toDouble,
              "peakHeapPoolsSumBytes" -> peak.toDouble,
              "pools" -> ujson.Obj.from(
                pools.map(p => p.getName -> ujson.Num(p.getPeakUsage.getUsed.toDouble))
              ),
              "sortBufferBytes" -> conf
                .getLong(Phase4JsonlExport.SortBufferKey, ExternalRowSort.DefaultBudgetBytes)
                .toDouble,
              "files" -> ujson.Arr.from(
                r.files.map(f =>
                  ujson.Obj("file" -> f.file, "lines" -> f.lines, "sha256" -> f.sha256)
                )
              )
            )
          )
        )
        sys.exit(0)
    }
  }

  /** Runs `main` in a child JVM with `jvmOptions`; returns (exit code, stdout, stderr). The child's
    * stdout and stderr go to files in a scratch directory under `scratchParent`.
    */
  def runChild(
      jvmOptions: Seq[String],
      args: Seq[String],
      scratchParent: Path = Paths.get(System.getProperty("java.io.tmpdir"))
  ): (Int, String, String) = {
    val javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString
    val cmd = Seq(javaBin) ++ jvmOptions ++
      Seq(
        "-cp",
        System.getProperty("java.class.path"),
        "org.scholarchain.hadoop.ExportHeapProbe"
      ) ++
      args
    val dir = Files.createTempDirectory(scratchParent, "export-heap-probe")
    val out = dir.resolve("stdout.txt")
    val err = dir.resolve("stderr.txt")
    try {
      val pb = new ProcessBuilder(cmd*)
      pb.redirectOutput(out.toFile)
      pb.redirectError(err.toFile)
      val code = pb.start().waitFor()
      (code, Files.readString(out), Files.readString(err))
    } finally { // P15-WO-01b: no scratch directory is left behind
      Files.deleteIfExists(out)
      Files.deleteIfExists(err)
      Files.deleteIfExists(dir)
    }
  }
}
