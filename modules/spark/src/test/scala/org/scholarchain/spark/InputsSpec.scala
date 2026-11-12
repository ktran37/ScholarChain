package org.scholarchain.spark

import java.nio.file.Files

import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{SequenceFile, Text}
import org.scholarchain.core.*

/** The shared input reader, run-directory checks, serialization of core values across a shuffle,
  * and the argument parser of the local entry point.
  */
class InputsSpec extends SparkSuite {

  test("SequenceFile<Text, Text> parts are read as JSON values; '_' and '.' files are ignored") {
    val dir = tempDir("seq").resolve("selected-works")
    Files.createDirectories(dir)
    val json = Vector("""{"a":1}""", """{"b":2}""", """{"c":3}""")
    val writer = SequenceFile.createWriter(
      sc.hadoopConfiguration,
      SequenceFile.Writer.file(new Path(dir.resolve("part-r-00000").toString)),
      SequenceFile.Writer.keyClass(classOf[Text]),
      SequenceFile.Writer.valueClass(classOf[Text])
    )
    try json.zipWithIndex.foreach((j, i) => writer.append(new Text(s"k$i"), new Text(j)))
    finally writer.close()
    Files.writeString(dir.resolve("_SUCCESS"), "")
    Files.writeString(dir.resolve(".part-r-00000.crc"), "not data")
    val files = Inputs.partFiles(sc, dir.toString)
    assertEquals(files.map(f => new Path(f).getName), Vector("part-r-00000"))
    assertEquals(
      Inputs.jsonRecords(sc, files, PartFormat.SequenceFile, 2).collect().toVector.sorted,
      json
    )
  }

  test("a directory without part files, or a run without _SUCCESS, is refused") {
    val empty = tempDir("empty")
    Files.writeString(empty.resolve("_SUCCESS"), "")
    intercept[InputException](Inputs.partFiles(sc, empty.toString))
    val f = InputFixture().work("w1", 2001, "A", "B")
    val (h, _) = f.write(tempDir("nosuccess"))
    Files.delete(java.nio.file.Paths.get(h.runDir).resolve("_SUCCESS"))
    val e = intercept[InputException](HadoopRunInput.check(sc, h))
    assert(e.getMessage.contains("_SUCCESS"), e.getMessage)
  }

  test("core records and Scala 3 enums keep equality and identity across a shuffle") {
    val xs = sc
      .parallelize(1 to 8, 4)
      .map(i =>
        (
          i % 3,
          (
            if (i % 2 == 0) SourceType.DBLP else SourceType.OPENALEX,
            ResearcherResolutionStatus.CONFLICT,
            TimeWindow(2000, 2000 + i)
          )
        )
      )
      .groupByKey(3)
      .flatMap(_._2)
      .collect()
    assert(xs.forall(t => (t._1 eq SourceType.DBLP) || (t._1 eq SourceType.OPENALEX)))
    assert(xs.forall(_._2 eq ResearcherResolutionStatus.CONFLICT))
    assertEquals(xs.map(_._3).toSet, (1 to 8).map(i => TimeWindow(2000, 2000 + i)).toSet)
  }

  test("the local sample configuration documents load and validate through the core loader") {
    import org.scholarchain.core.config.*
    def doc(name: String) = {
      val p = java.nio.file.Paths.get(getClass.getResource(s"/config/$name").toURI)
      ConfigDocument(name, Files.readString(p))
    }
    val main = ConfigLoader.load(
      Vector(doc("local-sample-application.conf")),
      HoconDocumentParser,
      Map.empty
    )
    val spark = ConfigLoader.loadSparkAnalytics(
      Vector(doc("local-sample-spark-analytics.conf")),
      HoconDocumentParser,
      Map.empty
    )
    assert(main.isRight, main)
    assert(spark.isRight, spark)
    assertEquals(
      main.toOption.get.graph.windows.map(_.label),
      Vector("1960-1995", "1996-2009", "2010-2029")
    )
    assertEquals(spark.toOption.get.sparkAnalytics.partitions.graph, 4)
  }

  test("LocalRun arguments are strict") {
    val ok = Seq(
      "--hadoop-run-dir",
      "h",
      "--hadoop-format",
      "jsonl",
      "--resolution-run-dir",
      "r",
      "--config",
      "c",
      "--spark-config",
      "s",
      "--output-root",
      "o"
    )
    assert(LocalRun.parseArgs(ok).isRight)
    assert(LocalRun.parseArgs(ok :+ "--bogus").isLeft)
    assert(LocalRun.parseArgs(ok ++ Seq("--config", "again")).isLeft)
    assert(LocalRun.parseArgs(ok.dropRight(1)).isLeft)
    assert(LocalRun.parseArgs(ok.drop(2)).isLeft)
    assertEquals(PartFormat.parse("parquet").isLeft, true)
  }
}
