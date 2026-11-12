package org.scholarchain.spark

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

/** Test tooling: writes the JSON records of Hadoop export streams (SequenceFile or JSON-lines part
  * files) to local JSON-lines files, one file per stream, for inspecting a real run. It brings at
  * most `Limit` records of each stream to the driver and refuses more.
  *
  * {{{
  * sbt "sparkAnalytics/Test/runMain org.scholarchain.spark.StreamDump <hadoop run dir> \
  *   sequencefile|jsonl <output dir> <stream> [<stream> ...]"
  * }}}
  */
object StreamDump {

  private val Limit = 20000

  def main(args: Array[String]): Unit = {
    val run = HadoopRunInput(args(0), PartFormat.parse(args(1)).fold(sys.error, identity))
    val out = Paths.get(args(2))
    if (Files.exists(out)) sys.error(s"$out exists; refusing to overwrite")
    Files.createDirectories(out)
    val spark = SparkSessions.local("local[2]", "stream-dump", 2)
    try
      args.drop(3).foreach { stream =>
        val files = Inputs.partFiles(spark.sparkContext, run.exportDir(stream))
        val lines = Inputs.jsonRecords(spark.sparkContext, files, run.format, 1).take(Limit + 1)
        require(lines.length <= Limit, s"$stream: more than $Limit records")
        Files.writeString(
          out.resolve(s"$stream.jsonl"),
          lines.sorted.map(_ + "\n").mkString,
          StandardCharsets.UTF_8
        )
        println(s"$stream: ${lines.length} records")
      }
    finally spark.stop()
  }
}
