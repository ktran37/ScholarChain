package org.scholarchain.entityresolution

import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

/** Matching code must not depend on labels, the review package or Hadoop/Spark. */
class IndependenceSpec extends munit.FunSuite {

  private lazy val root: Path = Iterator
    .iterate(Paths.get(".").toAbsolutePath.normalize())(_.getParent)
    .takeWhile(_ != null)
    .find(p => Files.exists(p.resolve("build.sbt")))
    .getOrElse(sys.error("build.sbt not found"))

  private lazy val mainDir = root.resolve("modules/entity-resolution/src/main/scala")

  private def sources: Vector[(Path, String)] =
    Files
      .walk(mainDir)
      .iterator()
      .asScala
      .filter(_.toString.endsWith(".scala"))
      .map(p => p -> Files.readString(p))
      .toVector

  private def matchingSources =
    sources.filterNot(_._1.toString.contains("/entityresolution/review/"))

  // round 15 F9, the documented exception: eval/Eval.scala is matching-side by name and holds
  // Metrics.thresholdSensitivity, which takes a gold Map[String, Boolean]. It reads no label file and
  // imports no review code. Its label input is supplied by the caller: review/Evaluation.scala passes
  // CALIBRATION labels only (CalibrationLabels, see the test below). Moving the function out of the
  // matching side is a human decision and is NOT done here.
  // round 14 F9: the matching-side sources are named, not only counted; a file added, removed or
  // moved changes this list and must be reviewed for the leakage rule
  private val expectedMatchingSources = Set(
    "adjudicate/Adjudication.scala",
    "blocking/CjkNameKeys.scala",
    "cluster/Clusterer.scala",
    "eval/Eval.scala",
    "features/FeatureDefs.scala",
    "features/Features.scala",
    "features/Similarity.scala",
    "ids/IdRules.scala",
    "model/SafeJson.scala",
    "model/Views.scala",
    "norm/NameParser.scala",
    "norm/Normalizer.scala",
    "policy/Policy.scala",
    "resolve/Pipelines.scala",
    "run/Intake.scala",
    // P15-WO-43: chunked UTF-8 encoding and text hash; imports only java.* and core.Hashing, no
    // review (label) code
    "run/LargeText.scala",
    "run/Outputs.scala",
    "run/Phase4Intake.scala",
    "run/ResolveCli.scala",
    // P13B-ER1: the in-memory resolver entry shared with ResolveCli; it refers to no review code
    // (the held-out firewall it requires lives in the review package and reaches the matching side
    // only through the adjudicate.AdjudicationGate trait)
    "run/ResolveEntry.scala",
    "run/Resolver.scala"
  ).map("org/scholarchain/entityresolution/" + _)

  test("the matching-side sources are exactly the expected files, by name") {
    val names =
      matchingSources.map((p, _) => mainDir.relativize(p).toString.replace('\\', '/')).toSet
    assertEquals(names, expectedMatchingSources)
    assert(sources.exists(_._1.toString.contains("/review/")))
  }

  test(
    "no matching, feature, policy, cluster, adjudication, run or eval source refers to the review (label) package"
  ) {
    val offenders = matchingSources.filter { case (_, text) =>
      text.contains("entityresolution.review") || text.contains("import review.") ||
      text.matches(
        "(?s).*\\b(LabelFile|LabelRow|ReviewCli|SplitManifest|QueueIO|QueueBuilder|EvaluationTool|EvaluateCli|CalibrationLabels|SplitDesign|LabelValue)\\b.*"
      )
    }
    assertEquals(offenders.map(_._1.getFileName.toString), Vector.empty[String])
  }

  test("no matching source declares the package of the review tooling") {
    assertEquals(
      matchingSources
        .filter(
          _._2.linesIterator
            .exists(_.matches("package org\\.scholarchain\\.entityresolution\\.review.*"))
        )
        .size,
      0
    )
  }

  private val HumanKeys = "\\\"(labels?|reviewer|reviewedAt|adjudicationStatus)\\\""

  test(
    "no source reads a label, reviewer or split key; Resolver only writes them as empty strings"
  ) {
    val bad = matchingSources.filter { case (p, text) =>
      !p.getFileName.toString.equals("Resolver.scala") && text.matches("(?s).*" + HumanKeys + ".*")
    }
    assertEquals(bad.map(_._1.getFileName.toString), Vector.empty[String])
    val resolver = matchingSources.find(_._1.getFileName.toString == "Resolver.scala").get._2
    val occurrences = HumanKeys.r.findAllMatchIn(resolver).toVector
    assert(occurrences.nonEmpty)
    occurrences.foreach { m =>
      assert(
        resolver.substring(m.end).startsWith(" -> \"\""),
        s"${m.matched} is not written as an empty string"
      )
    }
  }

  test("no Hadoop or Spark imports anywhere in the module") {
    val offenders = sources.filter { case (_, t) =>
      t.contains("org.apache.hadoop") || t.contains("org.apache.spark")
    }
    assertEquals(offenders.map(_._1.getFileName.toString), Vector.empty[String])
  }

  test("project dependencies: entityResolution depends on core only") {
    val build = Files.readString(root.resolve("build.sbt"))
    val block = build.linesIterator
      .dropWhile(!_.startsWith("lazy val entityResolution"))
      .takeWhile(l => !l.startsWith("lazy val adversarial"))
      .mkString("\n")
    // round 13 F2: parse the argument list of every dependsOn call and require exactly `core`
    val args = """\.dependsOn\(([^)]*)\)""".r
      .findAllMatchIn(block)
      .map(_.group(1).split(",").map(_.trim).filter(_.nonEmpty).toVector)
      .toVector
    assertEquals(args, Vector(Vector("core")), block)
  }

  test("the output writer never accepts a label path argument") {
    val cli =
      Files.readString(mainDir.resolve("org/scholarchain/entityresolution/run/ResolveCli.scala"))
    assert(!cli.contains("--labels"))
    assert(!cli.contains("--split"))
  }

  test("matching code is deterministic: no clock, no randomness, no environment reads") {
    val offenders = matchingSources.filter { case (p, t) =>
      // CLI main may read the process clock for nothing; decisions use the fixed decidedAt
      !p.getFileName.toString.endsWith("Cli.scala") &&
      (t.contains("System.currentTimeMillis") || t.contains("Instant.now") || t.contains(
        "scala.util.Random"
      ) ||
        t.contains("java.util.Random") || t.contains("UUID.randomUUID") || t.contains("sys.env"))
    }
    assertEquals(offenders.map(_._1.getFileName.toString), Vector.empty[String])
  }

  // ---- P5-WO-07 evaluation tooling (review round 1, F1) ----

  private val LabelTypes =
    "\\b(Label|LabelFile|LabelValue|LabelReport|Assignment|Split|SplitDesign|CalibrationLabels|EvaluationTool|EvaluateCli|ReviewCli|QueueEntry|QueueIO)\\b"

  private def named(n: String) = sources.filter(_._1.getFileName.toString == n)

  test("the evaluator exists, is declared in the review package and is the only label reader") {
    val ev = named("Evaluation.scala") ++ named("EvaluateCli.scala")
    assertEquals(ev.size, 2)
    ev.foreach { case (p, t) =>
      assert(p.toString.contains("/entityresolution/review/"), p.toString)
      assert(
        t.linesIterator.exists(_.startsWith("package org.scholarchain.entityresolution.review"))
      )
    }
    // round 15 F5: every call of any LabelFile validator (validate, validateWith, ...) is matched by
    // pattern, and every file that names the label type or its readers must be in the review package
    val readerCall = """LabelFile\.validate\w*""".r
    val readers =
      sources.filter(s => readerCall.findFirstIn(s._2).isDefined).map(_._1.getFileName.toString)
    assertEquals(readers.toSet, Set("ReviewCli.scala", "Evaluation.scala"))
    val labelType = """\bLabelFile\b|\bvalidateWith\b|\bprepareLabelsOnly\b""".r
    val outside = sources.filter { case (p, t) =>
      labelType.findFirstIn(t).isDefined && !p.toString.contains("/entityresolution/review/")
    }
    assertEquals(outside.map(_._1.getFileName.toString), Vector.empty[String])
  }

  test(
    "Resolver, Intake, Outputs, ResolveCli and ResolveEntry never reference a label, split or evaluator type"
  ) {
    for (
      n <- Seq(
        "Resolver.scala",
        "Intake.scala",
        "Outputs.scala",
        "ResolveCli.scala",
        "ResolveEntry.scala"
      )
    ) {
      val src = named(n)
      assertEquals(src.size, 1, n)
      val hits = LabelTypes.r
        .findAllIn(
          src.head._2.linesIterator
            .filterNot(_.trim.startsWith("*"))
            .filterNot(_.trim.startsWith("//"))
            .mkString("\n")
        )
        .toVector
      assertEquals(hits, Vector.empty[String], n)
    }
  }

  test("no matching source calls an evaluator, and eval/ stays label-free") {
    matchingSources.foreach { case (p, t) =>
      assert(!t.contains("EvaluationTool") && !t.contains("EvaluateCli"), p.toString)
    }
    val evalSrc = named("Eval.scala").head._2
    assert(
      !evalSrc.matches(
        "(?s).*\\b(LabelFile|LabelValue|Assignment|SplitDesign|CalibrationLabels)\\b.*"
      )
    )
  }

  test(
    "threshold sensitivity is reachable from the review package through CalibrationLabels only"
  ) {
    val callers =
      sources.filter(_._2.contains("thresholdSensitivity(")).map(_._1.getFileName.toString)
    assertEquals(callers.toSet, Set("Eval.scala", "Evaluation.scala"))
    val ev = named("Evaluation.scala").head._2
    assert(ev.contains("labels: CalibrationLabels"))
    assert(ev.contains("requirePartition"))
    // the only constructor of CalibrationLabels keeps CALIBRATION rows
    assert(
      ev.contains("a.split == Split.CALIBRATION") || ev.contains(
        ".filter(_.split == Split.CALIBRATION)"
      )
    )
  }
}
