package org.scholarchain.adversarial.p11

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}
import java.time.Instant

import scala.jdk.CollectionConverters.*

import org.scholarchain.adversarial.storage.{EnrichmentSource, P7Kit, RunFixture}
import org.scholarchain.core.*
import org.scholarchain.entityresolution.Fixtures as ErFx
import org.scholarchain.entityresolution.model.ResolvableView
import org.scholarchain.entityresolution.run.{
  InputPair,
  IntakeResult,
  ResolveInput,
  ResolveOutput,
  Resolver
}
import org.scholarchain.rag.llm.LocalLanguageModel
import org.scholarchain.rag.runtime.*
import org.scholarchain.spark.{
  AnalyticsRunner,
  HadoopRunInput,
  InputException,
  InputFixture,
  SparkSuite
}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.Tables
import org.scholarchain.storage.load.{LoadInputs, RunStatus, TestKit as Sto}

/** P11-REPAIR-08 (test-engineer), task 3c: a flagged merge carried end to end under the human
  * decisions "Flag it" (P11-R1-12), "Carry it through" and "Abstain" (run-status.md, 2026-11-16).
  *
  * The chain and what is real in it:
  *   1. REAL entity resolution: `Resolver.run` (`er-resolve/10`) on five DBLP mention views (the
  *      entity-resolution module's `Fixtures.mention` builder, the shapes of its
  *      `ClusterRejectedPairFlagSpec`): A~B ACCEPTED by a shared ORCID, B~C ACCEPTED by score, A~C
  *      REJECTED by score (one researcher "Hanako Sato"), and K1~K2 ACCEPTED by another ORCID
  *      ("Kenji Tanaka"), the coauthor.
  *   2. FILE HANDOFF: the resolver's own output files (`ResolveOutput.files`: links, decisions,
  *      manifest) are written as the resolver run directory, byte for byte. The Hadoop run is the
  *      Spark test `InputFixture` (DBLP works wa 2001 [Hana, Kenji], wb 2002 [Hana, Kenji], wc 2003
  *      [Hana]) whose mention IDs are the resolver's member IDs
  *      (`StableIds.resolverMemberMentionId` of the same DBLP record keys); its display names are
  *      rewritten to the two names above. The fixture's own identity links are NOT used.
  *   3. REAL Spark: `AnalyticsRunner.execute` (the `LocalRun` path, jobs 1 to 13) writes
  *      researcher-resolution-v2 and researcher-uncertainty-v2.
  *   4. FILE HANDOFF: the Spark run directory is read into the storage fakes' object store as the
  *      Phase 7 kit does (`P7Kit`, `RunFixture`).
  *   5. REAL storage: `RunLoader` loads the run into the in-memory DynamoDB and stages the Neptune
  *      CSV.
  *   6. FIXTURE HANDOFF: the staged Neptune CSV rows become rag's in-memory `TemplateGraph` (there
  *      is no Neptune; types read from the CSV header), and the loaded DynamoDB fake IS rag's
  *      key-value port (the same object).
  *   7. REAL rag: `CollaborationWorkflow` (`rag-workflow/11`) with the local model.
  * Expected: the flag and the REJECTED decision ID that the resolver produced survive every hop;
  * rag abstains when the flagged researcher is named and marks "(identity unresolved)" when it is
  * listed, citing that decision ID.
  */
class P11FlaggedMergeSpec extends SparkSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private val R = ResolutionTask.RESEARCHER_IDENTITY
  private val Flag = LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR
  private val O1 = "0000-0002-1825-0097"
  private val O2 = "0000-0001-5109-3700"
  private val Hana = "Hanako Sato"
  private val Kenji = "Kenji Tanaka"

  // ---- 1: the resolver inputs (DBLP records conf/fixture/<work>, author position) -----------

  private def view(
      work: String,
      position: Int,
      name: String,
      near: Boolean,
      orcid: Option[String]
  ) =
    if (near)
      ErFx.mention(
        source = SourceType.DBLP,
        recordId = s"conf/fixture/$work",
        position = position,
        name = name,
        orcid = orcid,
        workKey = s"doi:10.1000/p11r08-$work-$position",
        doi = Some(s"10.1000/p11r08-$work-$position"),
        year = Some(2022),
        title = Some("Graph neural networks for logistics"),
        venue = Some("ICML"),
        affiliations = Vector("Institute of Logistics, B"),
        coauthors = Vector("Bob Other"),
        cited = Some(Vector("W-1", "W-2"))
      )
    else
      ErFx.mention(
        source = SourceType.DBLP,
        recordId = s"conf/fixture/$work",
        position = position,
        name = name,
        orcid = orcid,
        workKey = s"doi:10.1000/p11r08-$work-$position",
        doi = Some(s"10.1000/p11r08-$work-$position"),
        year = Some(1990),
        title = Some("Quantum chromodynamics on a lattice"),
        venue = Some("Phys Rev D"),
        affiliations = Vector("Dept of Physics, Univ A"),
        coauthors = Vector("Pia Pone", "Paul Ptwo", "Pete Pthree")
      )

  // the same name shapes as the module spec (which reach the intended score outcomes)
  private val a = view("wa", 1, "山田 太郎", near = false, Some(O1))
  private val b = view("wb", 1, "鈴木 次郎", near = true, Some(O1))
  private val c = view("wc", 1, "鈴木 次郎", near = true, None)
  private val k1 = view("wa", 2, "Carol Third", near = true, Some(O2))
  private val k2 = view("wb", 2, "Carol Third", near = false, Some(O2))

  private def runResolver(pairs: (ResolvableView, ResolvableView)*): ResolveOutput =
    runResolverWith("sha256:p11-repair-08-flagged-merge", pairs*)

  private def runResolverWith(
      digest: String,
      pairs: (ResolvableView, ResolvableView)*
  ): ResolveOutput =
    Resolver
      .run(
        ResolveInput(
          "",
          "synthetic/p11-repair-08.jsonl",
          digest,
          "2026-11-16T00:00:00Z",
          None,
          intake = Some(
            IntakeResult(
              pairs.zipWithIndex.map { case ((x, y), i) =>
                InputPair(i + 1, s"p11r08-$i", R, x, y)
              }.toVector,
              Vector.empty
            )
          )
        )
      )
      .fold(e => fail(e), identity)

  private def decisionOf(o: ResolveOutput, x: ResolvableView, y: ResolvableView) = {
    val (l, r) = if (x.id < y.id) (x.id, y.id) else (y.id, x.id)
    o.decisions.find(d => d.leftId == l && d.rightId == r).getOrElse(fail(s"no decision $l $r"))
  }

  private def linkOf(o: ResolveOutput, v: ResolvableView) =
    o.links.find(_.memberId == v.id).getOrElse(fail(s"no link for ${v.id}"))

  // ---- 2: the Hadoop run and the resolver run directory --------------------------------------

  private def writeResolverRun(root: Path, o: ResolveOutput): Path = {
    val dir = root.resolve("er").resolve(o.runId)
    o.files.foreach { (rel, text) =>
      val p = dir.resolve(rel)
      Files.createDirectories(p.getParent)
      Files.writeString(p, text, UTF_8)
    }
    dir
  }

  /** Rewrites the fixture's "Person <label>" names in every Hadoop file (no hashes cover them). */
  private def renameAuthors(hRunDir: String, names: Map[String, String]): Unit =
    Files.walk(Paths.get(hRunDir)).iterator.asScala.filter(Files.isRegularFile(_)).foreach { p =>
      val t = Files.readString(p, UTF_8)
      val u = names.foldLeft(t) { case (acc, (from, to)) =>
        acc.replace(s"Person $from", to).replace(s"person $from".toLowerCase, to.toLowerCase)
      }
      if (u != t) Files.writeString(p, u, UTF_8)
    }

  private def sparkConfig(dir: Path, from: String, to: String): Path = {
    val p = dir.resolve("spark-analytics.conf")
    Files.writeString(
      p,
      s"""schemaVersion = spark-analytics-config-v1
         |sparkAnalytics {
         |  iterations { components = 30, labelPropagation = 20, kCore = 50, bfs = 8 }
         |  sampling { distanceSampleSize = 4, distanceSeed = 7 }
         |  paths {
         |    depthBound = 6
         |    benchmarkPairs = [ { sourceId = "$from", targetId = "$to" } ]
         |  }
         |  partitions { graph = 4, output = 2, shuffle = 4 }
         |  checkpointDir = "${tempDir("p11r08-checkpoints")}"
         |  maxRepresentativeWorkIds = 20
         |  maxTeamSize = 100
         |  driverRowLimit = 1000
         |}
         |""".stripMargin,
      UTF_8
    )
    p
  }

  private def execute(
      h: HadoopRunInput,
      erDir: Path,
      from: String,
      to: String
  ): Either[String, String] = {
    val dir = tempDir("p11r08-run")
    AnalyticsRunner.execute(
      spark,
      Map(
        "--hadoop-run-dir" -> h.runDir,
        "--hadoop-format" -> "jsonl",
        "--resolution-run-dir" -> erDir.toString,
        "--config" -> Paths
          .get(getClass.getResource("/config/local-sample-application.conf").toURI)
          .toString,
        "--spark-config" -> sparkConfig(dir, from, to).toString,
        "--output-root" -> dir.resolve("out").toString
      )
    )
  }

  private def jsonl(run: RunFixture, name: String): Vector[String] = run.jsonl(name)

  // ---- 6: the staged Neptune CSV as rag's graph -------------------------------------------------

  private def typed(v: String, tpe: String): GraphValue =
    if (v.isEmpty) GraphValue.GNull
    else
      tpe match {
        case "Int" | "Long" => v.toLongOption.map(GraphValue.GLong(_)).getOrElse(GraphValue.GNull)
        case "Double" => v.toDoubleOption.map(GraphValue.GDouble(_)).getOrElse(GraphValue.GNull)
        case "Bool"   => GraphValue.GBool(v == "true")
        case _        => GraphValue.GString(v)
      }

  private def graphFrom(f: Sto.Fakes, runId: String): TemplateGraph = {
    val g = new TemplateGraph
    val staged = P7Kit.staged(f, runId)
    def rowsOf(layout: String): Vector[(Map[String, String], Map[String, GraphValue])] =
      staged.filter(_._1._3 == layout).flatMap { (_, b) =>
        val cells = P7Kit.cellsOf(b)
        val header = cells.head
        cells.tail.filter(_.size == header.size).map { r =>
          val sys0 = header.zip(r).filter(_._1.startsWith(":")).toMap
          val props = header
            .zip(r)
            .filterNot(_._1.startsWith(":"))
            .map { (h, v) =>
              val (n, t) = h.span(_ != ':'); n -> typed(v, t.drop(1))
            }
            .toMap
          (sys0, props)
        }
      }
    Vector("Researcher", "Work", "Institution", "Topic").foreach(l =>
      rowsOf(l).foreach((s, p) => g.addNode(s(":ID"), l, p.toSeq*))
    )
    Vector("COAUTHORED_WITH", "AUTHORED", "AFFILIATED_WITH", "HAS_TOPIC").foreach(l =>
      rowsOf(l).foreach((s, p) => g.addRel(s(":ID"), s(":START_ID"), s(":END_ID"), l, p.toSeq*))
    )
    g
  }

  // ---- the chain --------------------------------------------------------------------------

  test(
    "P11-R08-3c: a flagged merge from the real resolver stays flagged through Spark, the storage loader and rag: named -> abstain citing the REJECTED decision; listed -> '(identity unresolved)'"
  ) {
    // hop 1: entity resolution
    val er = runResolver((a, b), (b, c), (a, c), (k1, k2))
    val ab = decisionOf(er, a, b)
    val bc = decisionOf(er, b, c)
    val ac = decisionOf(er, a, c)
    val kk = decisionOf(er, k1, k2)
    assertEquals(
      Vector(ab, bc, ac, kk).map(d => (d.outcome, d.path)),
      Vector(
        (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER),
        (MatchOutcome.ACCEPTED, ResolutionPath.PROBABILISTIC),
        (MatchOutcome.REJECTED, ResolutionPath.PROBABILISTIC),
        (MatchOutcome.ACCEPTED, ResolutionPath.EXACT_IDENTIFIER)
      )
    )
    val pLinks = Vector(a, b, c).map(linkOf(er, _))
    val kLinks = Vector(k1, k2).map(linkOf(er, _))
    val P = pLinks.head.canonicalId
    val K = kLinks.head.canonicalId
    assertEquals(pLinks.map(_.canonicalId).toSet, Set(P), "the resolver split the cluster")
    assert(pLinks.forall(_.linkStatus == LinkStatus.LINKED))
    assert(
      pLinks.forall(_.uncertainty == Vector(LinkUncertainty(Flag, Vector(ac.decisionId)))),
      pLinks.map(_.uncertainty).toString
    )
    assert(kLinks.forall(l => l.linkStatus == LinkStatus.LINKED && l.uncertainty.isEmpty))
    assert(er.links.forall(_.provenance.schemaVersion == "canonical-link-v2"))
    assert(er.manifestJson.contains(Resolver.CodeVersion), "er-resolve/10 not in the manifest")
    assertEquals(Resolver.CodeVersion, "er-resolve/10")

    // hop 2: the Hadoop fixture whose mention IDs are the resolver's member IDs
    val fx = InputFixture()
      .dblpWork("wa", 2001, "Hana", "Kenji")
      .dblpWork("wb", 2002, "Hana", "Kenji")
      .dblpWork("wc", 2003, "Hana")
    val root = tempDir("p11r08-input")
    val (h, _) = fx.write(root)
    renameAuthors(h.runDir, Map("Hana" -> Hana, "Kenji" -> Kenji))
    val expectedMembers =
      Vector(("wa", 1), ("wb", 1), ("wc", 1), ("wa", 2), ("wb", 2)).map((w, p) =>
        StableIds.resolverMemberMentionId(SourceType.DBLP, s"conf/fixture/$w", p).toOption.get
      )
    assertEquals(
      (pLinks ++ kLinks).map(_.memberId),
      expectedMembers,
      "the resolver member IDs are not the Hadoop mention IDs"
    )
    val hm = Paths.get(h.runDir, "_run-manifest.json")
    val js = ujson.read(Files.readString(hm, UTF_8))
    js("datasetSnapshot") = P7Kit.FixtureSnapshot
    Files.writeString(hm, ujson.write(js), UTF_8)
    val erDir = writeResolverRun(root, er)

    // hop 3: Spark
    val runDir = execute(h, erDir, P, K).fold(why => fail(s"the Spark run failed: $why"), identity)
    val runId = Paths.get(runDir).getFileName.toString
    val run = RunFixture(runId, P7Kit.FixtureSnapshot, P7Kit.filesUnder(Paths.get(runDir)))
    val resolutions = jsonl(run, "researcher-resolution").map(l =>
      Contracts.read[ResearcherResolution](l).fold(vs => fail(vs.toString), identity)
    )
    val pRes = resolutions.find(_.researcherId == P).getOrElse(fail(s"no resolution for $P"))
    val kRes = resolutions.find(_.researcherId == K).getOrElse(fail(s"no resolution for $K"))
    assertEquals(pRes.status, ResearcherResolutionStatus.LINKED)
    assertEquals(pRes.mentionIds.size, 3)
    assertEquals(pRes.rejectedPairDecisionIds, Some(Vector(ac.decisionId)))
    assert(pRes.isFlaggedMerge && pRes.isUncertain)
    assertEquals(pRes.provenance.schemaVersion, "researcher-resolution-v2")
    assertEquals(kRes.rejectedPairDecisionIds, Some(Vector.empty[String]))
    assert(!kRes.isUncertain)
    val window = TimeWindow(1996, 2009)
    val uncertainty = jsonl(run, "researcher-uncertainty").map(l =>
      Contracts.read[ResearcherUncertainty](l).fold(vs => fail(vs.toString), identity)
    )
    val kU = uncertainty.find(u => u.researcherId == K && u.window == window).get
    val pU = uncertainty.find(u => u.researcherId == P && u.window == window).get
    assertEquals(kU.flaggedLinkedCoauthorCount, Some(1L), kU.toString)
    assertEquals(kU.flaggedLinkedEdgeWeight, Some(2L), kU.toString)
    assertEquals(kU.uncertainCoauthorShare, Some(1.0), kU.toString)
    assertEquals(pU.researcherFlaggedMerge, Some(true), pU.toString)
    val manifestText = run.files.collect {
      case (k, v) if k.endsWith("_run-manifest.json") => new String(v, UTF_8)
    }.mkString
    val flaggedPositions =
      "\"positions/LINKED/CLUSTER_CONTAINS_REJECTED_PAIR\"\\s*:\\s*(\\d+)".r
        .findFirstMatchIn(manifestText)
        .map(_.group(1).toLong)
    assertEquals(flaggedPositions, Some(3L), "flagged-position counter")

    // hops 4 and 5: storage
    val hadoopRun = Paths.get(h.runDir).getFileName.toString
    val src = ObjectKey
      .of(
        Sto.Storage.rawBucket,
        s"emr-output/hadoop/${P7Kit.FixtureSnapshot}/$hadoopRun/enrichment/"
      )
      .fold(e => fail(e.message), identity)
    val enrichment = EnrichmentSource(src, P7Kit.filesUnder(Paths.get(h.runDir, "enrichment")))
    val fakes = Sto.fakes()
    run.seed(fakes)
    enrichment.seed(fakes)
    val rep = P7Kit
      .loaderOf(fakes)
      .load(run.location, LoadInputs(Some(Sto.HashEmbedder), Some(enrichment.folder)))
    assertEquals(
      rep.status,
      RunStatus.COMPLETED,
      rep.entries
        .filter(_.rejected > 0)
        .map(e => (e.name, e.status, e.detail))
        .toString + rep.refusal
    )
    val stored = fakes.tables
      .items(Sto.physical(Tables.loaderTable("researcher-resolution").get))
      .find(_.string("researcherId").contains(P))
      .getOrElse(fail("the flagged researcher was not loaded"))
    assertEquals(stored.string(Tables.SchemaVersionAttr), Some("researcher-resolution-v2"))
    assert(stored.string(Tables.Record).exists(_.contains(ac.decisionId)), stored.toString)
    assertEquals(P7Kit.activeRun(fakes), Some(runId))

    // hops 6 and 7: rag over the loaded store and the staged graph
    val graph = graphFrom(fakes, runId)
    assert(graph.nodes.contains(P) && graph.nodes.contains(K), graph.nodes.keys.toString)
    val settings = RagSettings
      .from(RuntimeFixtures.config())
      .fold(e => fail(e), identity)
      .copy(tables = Sto.Names)
    def ask(q: String): RagOutcome = {
      var t = 0L
      new CollaborationWorkflow(
        RagPorts(graph, fakes.tables, new LocalLanguageModel, None),
        settings,
        () => Instant.parse("2026-11-16T12:00:00Z"),
        () => { t += 1000000L; t }
      ).answer(RagRequest("p11-r08-3c", q))
    }
    val named = ask(s"How many distinct coauthors does $Hana have between 1996 and 2009?")
    val listed = ask(s"Who are the coauthors of $Kenji between 1996 and 2009?")
    val listedKept = listed.claims.filter(_.kept).map(_.draft.text)
    println(
      s"P11 PROVENANCE 3c: er=${er.runId} (${Resolver.CodeVersion}) rejected=${ac.decisionId} P=$P K=$K " +
        s"spark=$runId load=${rep.status} named.abstained=${named.abstained} " +
        s"named.reason=${named.resolutions.map(_.reason).mkString(" | ").take(300)} " +
        s"listed.abstained=${listed.abstained} listed.kept=${listedKept.mkString(" | ").take(400)}"
    )
    // named: abstain, the reason names the flag and the resolver's REJECTED decision
    assert(named.abstained, named.response.answer.summary)
    val r = named.resolutions
      .find(_.candidates.exists(_.researcherId == P))
      .getOrElse(
        fail(s"no resolution with candidate $P: ${named.resolutions}")
      )
    assertNotEquals(r.decision, NameDecision.RESOLVED, r.toString)
    assert(r.reason.contains("CLUSTER_CONTAINS_REJECTED_PAIR"), r.reason)
    assert(r.reason.contains(ac.decisionId), r.reason)
    assert(named.response.answer.summary.contains(ac.decisionId), named.response.answer.summary)
    assert(
      named.response.claims.forall(_.verificationStatus != VerificationStatus.VERIFIED) ||
        named.claims.filter(_.kept).forall(_.draft.text.contains("identity unresolved")),
      named.claims.toString
    )
    // listed: answered, the flagged coauthor is marked and its evidence cites the decision
    assert(!listed.abstained, listed.abstentionReason.toString)
    val marked = listedKept.filter(t => t.contains(P) || t.contains(Hana))
    assert(marked.nonEmpty, listedKept.toString)
    assert(marked.forall(_.contains("identity unresolved")), marked.toString)
    val facts = listed.bundle.toVector.flatMap(_.graphEvidence).flatMap(_.text)
    assert(
      facts.exists(t => t.contains(P) && t.contains(ac.decisionId)),
      "no evidence fact carries the flagged coauthor's rejected decision"
    )
    // and Kenji (certain) is never marked
    assert(
      listedKept.forall(t => !(t.contains(K) && t.contains(s"$K, identity unresolved"))),
      listedKept.toString
    )
  }

  // ---- 3e (Spark half): the pass-through label on the resolver's own output ----------------------

  private val h1 = view("wd", 1, "高橋 一郎", near = false, None)
  private val h2 = view("we", 1, "伊藤 三郎", near = false, None)

  /** A resolver run with three SINGLETON (non-LINKED) links (B~H1, B~H2 REJECTED by score). */
  private def singletonRun(edit: String => String): (HadoopRunInput, Path, ResolveOutput) = {
    val er = runResolverWith("sha256:p11-repair-08-singletons", (b, h1), (b, h2))
    assert(er.links.forall(_.linkStatus != LinkStatus.LINKED), er.links.map(_.linkStatus).toString)
    val fx = InputFixture()
      .dblpWork("wb", 2002, "n:x", "n:y")
      .dblpWork("wd", 2004, "n:z")
      .dblpWork("we", 2005, "n:w")
    val root = tempDir("p11r08-3e-input")
    val (h, _) = fx.write(root)
    val erDir = writeResolverRun(root, er)
    val lf = erDir.resolve(s"links/task=$R/canonical-links.jsonl")
    val lines = Files.readString(lf, UTF_8).split("\n").toVector.filter(_.nonEmpty)
    val h1Line = lines.indexWhere(l => ujson.read(l)("memberId").str == h1.id)
    assert(h1Line >= 0)
    Files.writeString(
      lf,
      lines.updated(h1Line, edit(lines(h1Line))).map(_ + "\n").mkString,
      UTF_8
    )
    (h, erDir, er)
  }

  private def withVersion(v: String)(line: String): String = {
    val j = ujson.read(line)
    j("provenance")("schemaVersion") = v
    ujson.write(j)
  }

  test(
    "P11-R08-3e-2: real resolver output with one non-LINKED link relabelled canonical-link-v1 (others v2): the Spark run is refused before any write, naming both versions"
  ) {
    val (h, erDir, er) = singletonRun(withVersion("canonical-link-v1"))
    val ids = er.links.map(_.canonicalId)
    val out = scala.util.Try(execute(h, erDir, ids.head, ids.last))
    val why = out match {
      case scala.util.Failure(e: InputException) => e.getMessage
      case scala.util.Failure(e)                 => fail(s"another failure: $e", e)
      case scala.util.Success(Left(w))           => w
      case scala.util.Success(Right(dir))        => fail(s"the run completed: $dir")
    }
    println(s"P11 PROVENANCE 3e-2: refused='${why.take(300)}'")
    assert(why.contains("canonical-link-v1") && why.contains("canonical-link-v2"), why)
  }

  private def counter(manifest: String, name: String): Option[Long] =
    ("\"" + java.util.regex.Pattern.quote(name) + "\"\\s*:\\s*(\\d+)").r
      .findFirstMatchIn(manifest)
      .map(_.group(1).toLong)

  test(
    "P11-R08-3e-3: a non-LINKED link whose version is a case variant (Canonical-Link-v2) is not copied and is accounted as a SCHEMA_INVALID drop record; the two valid links are copied and the table is labelled canonical-link-v2"
  ) {
    val (h, erDir, er) = singletonRun(withVersion("Canonical-Link-v2"))
    val ids = er.links.map(_.canonicalId)
    val dir = execute(h, erDir, ids.head, ids.last).fold(w => fail(s"refused: $w"), identity)
    val run = RunFixture(Paths.get(dir).getFileName.toString, "s", P7Kit.filesUnder(Paths.get(dir)))
    val manifest = new String(run.files("_run-manifest.json"), UTF_8)
    val copiedV2 =
      counter(
        manifest,
        "passThrough/resolution-non-linked-links/copiedSchemaVersion/canonical-link-v2"
      )
    val schemaInvalid = counter(manifest, "INTEGRITY/SCHEMA_INVALID")
    val dropRows = counter(manifest, "rows/drop-records")
    println(
      s"P11 PROVENANCE 3e-3: copiedV2=$copiedV2 schemaInvalid=$schemaInvalid dropRecords=$dropRows " +
        s"otherCopied=${"copiedSchemaVersion/[^\"]+".r.findAllIn(manifest).toVector.distinct}"
    )
    assertEquals(copiedV2, Some(2L), "the two valid non-LINKED links were not both copied")
    assert(
      "copiedSchemaVersion/[^\"]+".r.findAllIn(manifest).toSet ==
        Set("copiedSchemaVersion/canonical-link-v2"),
      "a copied record carries another version label"
    )
    assertEquals(schemaInvalid, Some(1L), "the malformed link is not accounted as SCHEMA_INVALID")
    assertEquals(dropRows, Some(1L), "the malformed link has no drop record")
    val label = run.run.outputs
      .filter(_.name == "resolution-non-linked-links")
      .map(_.schemaVersion)
      .distinct
    assertEquals(label, Vector("canonical-link-v2"))
  }
}
