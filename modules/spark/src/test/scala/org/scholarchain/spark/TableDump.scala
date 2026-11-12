package org.scholarchain.spark

/** Test tooling: prints up to `limit` rows of one exported Parquet table as canonical JSON (the
  * table read back through `ParquetExport.readJson`). For inspecting a local run.
  *
  * {{{
  * sbt "sparkAnalytics/Test/runMain org.scholarchain.spark.TableDump <table dir> <limit> [partition column ...]"
  * }}}
  */
object TableDump {
  def main(args: Array[String]): Unit = {
    val spark = SparkSessions.local("local[2]", "table-dump", 2)
    try
      ParquetExport
        .readJson(spark, args(0), args.drop(2).toVector)
        .take(args(1).toInt)
        .foreach(println)
    finally spark.stop()
  }
}
