package org.scholarchain.services

import java.io.{BufferedOutputStream, OutputStream}
import java.lang.management.{ManagementFactory, MemoryType}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.security.MessageDigest
import java.time.Instant

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.core.config.*
import org.scholarchain.entityresolution.review.{AdjudicationFirewall, FirewallEntry, Split}
import org.scholarchain.rag.llm.*
import org.scholarchain.services.batch.*
import org.scholarchain.services.deployed.Access
import org.scholarchain.services.ports.{MemoryKeyValueStore, MemoryVectorIndex}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.memory.InMemoryMessageQueue
import org.scholarchain.storage.api.schema.{TableNames, VectorIndexes}

/** P15-WO-05 item 3: the heap the `entity-resolution` job needs per byte of Phase 4 input.
  *
  * Every record is SYNTHETIC (condition 3 firewall: `Synthetic`/`Probe` names, `conf/probe/N`
  * records, a synthetic firewall; no split manifest, label file or bundled firewall artifact is
  * read). The shape follows the 2026-11-20 sample export (`target/local-pipeline/20261120T175603Z/
  * phase4-jsonl/`): about 2.6 KB per selected work, 1.5 match candidates and 4.5 coauthor pairs per
  * work, author provenance on every mention, and some names outside Latin-1 (so the decoded texts
  * are UTF-16 strings, the worst case of the JVM's compact strings).
  *
  * Modes:
  *   - `generate <dir> <works>`: writes the export (`export-manifest.json` and the three files) to
  *     `dir`, one line at a time.
  *   - `child <dir> <bounded|unbounded>`: runs `BatchMain` `entity-resolution` over a read-only
  *     file-backed `ObjectStore` on `dir` (GET reads the whole file, as the S3 adapter returns one
  *     byte array; puts are counted and dropped) and prints one JSON line. `bounded` uses the job's
  *     own input limit; `unbounded` lifts it (`maxHeapBytes` = `Long.MaxValue`) to find where the
  *     heap runs out. Exit 0 after the line; with `-XX:+ExitOnOutOfMemoryError` the JVM exits 3 on
  *     `OutOfMemoryError`, as the task does.
  *   - `sweep <heapMb> <works>...`: for each size, generates an export to a temporary folder and
  *     runs `child unbounded` in a child JVM with the task's flags at `-Xmx<heapMb>m`; prints one
  *     JSON line per size.
  *   - `sweep-mix <mix> <heapMb> <works>...`: the same with candidate mix `<mix>` (`Mix.byName`):
  *     `sample` (the default above) or `candidate-heavy` (P15-WO-05a item 2: blocks of 8, 8 match
  *     candidates per work, about 5.3 times the sample's candidates per work).
  *
  * Limits of the probe (review P15-WO-05 finding 2): the mix is synthetic and fixed per run; the
  * `FileStore` counts and drops the job's puts (the job's output bytes are built in memory before
  * they are put, so they are in the measured peak, but no store copy is kept); the model abstains
  * at once, so no provider latency or response bodies are held.
  */
object ErHeapProbe {

  val Snapshot = "2026-11-01"
  val HadoopRun: String = "run-" + Hashing.hash32("er-heap-probe/hadoop-run", "1")
  val Clock: Instant = Instant.parse("2026-11-20T09:00:00Z")

  /** The task's JVM flags besides the heap (docker/batch/Dockerfile; a 0.5 vCPU task is one CPU,
    * where the JVM picks the serial collector).
    */
  val TaskFlags: Vector[String] =
    Vector("-XX:+UseSerialGC", "-XX:ActiveProcessorCount=1", "-XX:+ExitOnOutOfMemoryError")

  private def ok[A](e: Either[?, A]): A = e.fold(x => sys.error(s"probe fixture: $x"), identity)

  private val InputPath =
    "s3://scholarchain-course-raw-000000000000/raw/dblp/snapshot_date=2026-11-01/dblp-2026-11-01.xml.gz"

  private def prov(schema: SchemaVersion, dataset: SourceType, record: String, n: Int) =
    Provenance(
      schemaVersion = schema.current,
      sourceDataset = dataset,
      sourceVersion = Snapshot,
      sourceRecordId = record,
      inputPath = InputPath,
      ruleVersion = "hadoop-dblp-extract/1",
      runId = HadoopRun,
      outputPath = None,
      counters = Map("ordinal" -> n.toLong),
      textHash = None
    )

  private val Given = Vector("Synthetic", "Łukasz", "Nguyễn", "Probe", "Šimon", "Fixture", "Ana")
  private val Family = Vector("Sample", "Kowalczyk", "Trần", "Example", "Dvořák", "Tester", "Ode")

  private def name(i: Int, k: Int): String =
    s"${Given((i + k) % Given.size)} ${Family((i / 3 + k) % Family.size)} ${i % 997}"

  private def authorsOf(i: Int): Int = if (i % 2 == 0) 3 else 4

  def work(i: Int): WorkRecord = {
    val rec = s"conf/probe/W$i"
    val wid = ok(StableIds.workId("dblp", rec))
    val title =
      s"Synthetic Probe Study $i of Collaboration Graphs, Identity Resolution and Evidence Retrieval"
    WorkRecord(
      workId = wid,
      source = SourceType.DBLP,
      sourceRecordId = rec,
      title = title,
      normalizedTitle = title.toLowerCase.replaceAll("[^a-z0-9 ]", " "),
      year = Some(1990 + i % 35),
      venueId = Some(s"dblp-venue:conf/probe${i % 50}"),
      doi = Some(s"10.9999/probe.$i"),
      authors = (0 until authorsOf(i)).toVector.map { k =>
        val n = name(i, k)
        AuthorMention(
          mentionId = ok(StableIds.mentionId(wid, k)),
          workId = wid,
          ordinal = k,
          rawName = n,
          normalizedName = n.toLowerCase,
          affiliationRaw = Option.when(k == 0)(s"Synthetic Department ${i % 40}, Probe University"),
          provenance = prov(SchemaVersions.AuthorMention, SourceType.DBLP, rec, k)
        )
      },
      provenance = prov(SchemaVersions.Work, SourceType.DBLP, rec, 0)
    )
  }

  /** The match-candidate mix of a synthetic export.
    *
    * @param links
    *   per work `i`: (mention ordinal, lag, odd works only); each link is one candidate between the
    *   mention of work `i` and the same mention of work `i - lag`
    * @param blockSize
    *   the `blockSize` written on every candidate
    */
  final case class Mix(name: String, links: Vector[(Int, Int, Boolean)], blockSize: Int) {

    /** Match candidates per work (at large sizes). */
    def candidatesPerWork: Double = links.map((_, _, odd) => if (odd) 0.5 else 1.0).sum
    def maxLag: Int = links.map(_._2).max
  }

  object Mix {

    /** The 2026-11-20 sample export's shape: 1.5 candidates per work, blocks of 2. */
    val Sample: Mix = Mix("sample", Vector((0, 1, false), (1, 2, true)), 2)

    /** P15-WO-05a item 2: blocks of 8 and 8 candidates per work (mentions 0 and 1, lags 1 to 4). */
    val CandidateHeavy: Mix =
      Mix("candidate-heavy", for { m <- Vector(0, 1); lag <- 1 to 4 } yield (m, lag, false), 8)

    val all: Vector[Mix] = Vector(Sample, CandidateHeavy)
    def byName(n: String): Option[Mix] = all.find(_.name == n)
  }

  private def candidate(a: String, b: String, i: Int, blockSize: Int): MatchCandidate = {
    val (l, r) = ok(PairOrder.canonical(a, b))
    MatchCandidate(
      candidateId = ok(
        StableIds.matchCandidateId(MatchCandidateKind.RESEARCHER_MENTION, l, r, "NAME_INITIALS")
      ),
      kind = MatchCandidateKind.RESEARCHER_MENTION,
      leftId = l,
      rightId = r,
      blockKey = s"sample|synthetic department ${i % 40} probe university",
      blockType = "NAME_INITIALS",
      blockSize = blockSize,
      features = Map(
        "affiliation_token_jaccard" -> 1.0,
        "edit_similarity" -> 0.7142857142857143,
        "first_initial_equal" -> 1.0,
        "given_prefix_compatible" -> 1.0,
        "initials_compatible" -> 1.0,
        "orcid_conflict" -> 0.0,
        "orcid_match" -> 0.0,
        "same_source" -> 0.0,
        "same_work" -> 0.0,
        "surname_equal" -> 1.0,
        "token_jaccard" -> 0.3333333333333333
      ),
      featureVersion = "blocking-features-v1",
      provenance = Provenance(
        schemaVersion = SchemaVersions.MatchCandidate.current,
        sourceDataset = SourceType.DERIVED,
        sourceVersion = Snapshot,
        sourceRecordId = s"blocking/probe/$i",
        inputPath = InputPath + ",s3://scholarchain-course-curated-000000000000/curated/hadoop/x",
        ruleVersion = "hadoop-blocking/2",
        runId = HadoopRun,
        outputPath = None,
        counters = Map("blockSize" -> blockSize.toLong),
        textHash = None
      )
    )
  }

  private def pairs(w: WorkRecord): Vector[CoauthorPairCandidate] = {
    val n = w.authors.size
    for {
      x <- (0 until n).toVector
      y <- (x + 1 until n).toVector
    } yield {
      val ix = ok(StableIds.identityId(w.authors(x).mentionId))
      val iy = ok(StableIds.identityId(w.authors(y).mentionId))
      val ((a, pa), (b, pb)) =
        if (ix.compareTo(iy) < 0) ((ix, x + 1), (iy, y + 1)) else ((iy, y + 1), (ix, x + 1))
      CoauthorPairCandidate(
        researcherA = a,
        researcherB = b,
        workId = w.workId,
        year = w.year,
        teamSize = n,
        authorPositionA = pa,
        authorPositionB = pb,
        provenance = Provenance(
          schemaVersion = SchemaVersions.CoauthorPairCandidate.current,
          sourceDataset = SourceType.DERIVED,
          sourceVersion = s"snapshot-$Snapshot",
          sourceRecordId = w.workId,
          inputPath = InputPath + ",s3://scholarchain-course-curated-000000000000/curated/hadoop/" +
            s"$Snapshot/$HadoopRun/dblp-extract/works",
          ruleVersion = "hadoop-team-pair/2",
          runId = HadoopRun,
          outputPath = None,
          counters = Map("teamSize" -> n.toLong),
          textHash = None
        )
      )
    }
  }

  /** A JSON-lines file written line by line; its sha256 and line count. */
  private final class LineFile(path: Path) {
    private val digest = MessageDigest.getInstance("SHA-256")
    private val out: OutputStream = new BufferedOutputStream(Files.newOutputStream(path), 1 << 16)
    var lines = 0L
    def add(json: String): Unit = {
      val b = (json + "\n").getBytes(StandardCharsets.UTF_8)
      digest.update(b); out.write(b); lines += 1
    }
    def close(): (String, Long) = { out.close(); (Hashing.hex(digest.digest()), lines) }
  }

  /** Writes the synthetic export of `works` works with candidate mix `mix` to `dir`; returns the
    * bytes of each file. The `Mix.Sample` output is byte-identical to the export before `Mix`.
    */
  def generate(dir: Path, works: Int, mix: Mix = Mix.Sample): Vector[(String, Long)] = {
    Files.createDirectories(dir)
    val wf = new LineFile(dir.resolve(EntityResolutionJob.WorksFile))
    val cf = new LineFile(dir.resolve(EntityResolutionJob.CandidatesFile))
    val pf = new LineFile(dir.resolve(EntityResolutionJob.PairsFile))
    // the last `maxLag` works, most recent first
    var recent = Vector.empty[WorkRecord]
    (0 until works).foreach { i =>
      val w = work(i)
      wf.add(ok(Contracts.write(w)))
      mix.links.foreach { (m, lag, oddOnly) =>
        if (!oddOnly || i % 2 == 1)
          recent
            .lift(lag - 1)
            .foreach(p =>
              cf.add(
                ok(
                  Contracts.write(
                    candidate(p.authors(m).mentionId, w.authors(m).mentionId, i, mix.blockSize)
                  )
                )
              )
            )
      }
      pairs(w).foreach(p => pf.add(ok(Contracts.write(p))))
      recent = (w +: recent).take(mix.maxLag)
    }
    val files = Vector(
      EntityResolutionJob.WorksFile -> wf.close(),
      EntityResolutionJob.CandidatesFile -> cf.close(),
      EntityResolutionJob.PairsFile -> pf.close()
    )
    val manifest = ujson.write(
      ujson.Obj(
        "exportManifestSchemaVersion" -> EntityResolutionJob.ExportManifestSchema,
        "exportVersion" -> "hadoop-jsonl-export/2",
        "inputRunId" -> HadoopRun,
        "inputRunDirectory" -> "/probe/run",
        "inputRunManifestSha256" -> ("0" * 64),
        "datasetSnapshot" -> Snapshot,
        "files" -> ujson.Arr.from(files.map { case (f, (sha, lines)) =>
          ujson.Obj("file" -> f, "lines" -> lines.toDouble, "sha256" -> sha)
        })
      ),
      indent = 2
    ) + "\n"
    Files.writeString(dir.resolve(EntityResolutionJob.ExportManifestFile), manifest)
    (EntityResolutionJob.ExportManifestFile +: files.map(_._1)).map(f =>
      f -> Files.size(dir.resolve(f))
    )
  }

  /** A read-only `ObjectStore` over `dir` for the job's input folder; puts are counted and dropped
    * (the job's output bytes are already in memory in `InMemoryRun`).
    */
  final class FileStore(dir: Path, folder: ObjectKey) extends ObjectStore {
    val putBytes = new java.util.concurrent.atomic.AtomicLong(0L)
    private def fileOf(key: ObjectKey): Option[Path] =
      Option
        .when(key.bucket == folder.bucket && key.key.startsWith(folder.key))(
          dir.resolve(key.key.substring(folder.key.length))
        )
        .filter(Files.isRegularFile(_))
    def putIfAbsent(key: ObjectKey, bytes: Array[Byte], meta: ObjectMeta) = {
      putBytes.addAndGet(bytes.length.toLong); Right(PutOutcome.Created)
    }
    def get(key: ObjectKey) =
      fileOf(key) match {
        case None    => Left(StorageError.NotFound(key.uri))
        case Some(p) =>
          val b = Files.readAllBytes(p)
          Right(StoredObject(key, b, ObjectMeta("sha256:" + "0" * 64, b.length.toLong)))
      }
    def head(key: ObjectKey) =
      Right(fileOf(key).map(p => ObjectMeta("sha256:" + "0" * 64, Files.size(p))))
    def list(bucket: String, prefix: String, maxKeys: Int, c: Option[String]) =
      Right(ListPage(Vector.empty, None))
  }

  /** Abstains on every candidate (no decision), copying its IDs. */
  final class AbstainingModel extends LanguageModel {
    val modelId: String = "claude-haiku-5-5"
    def complete(r: ModelRequest): Either[ModelError, ModelResponse] = {
      val in = ujson.read(r.inputJson)
      Right(
        ModelResponse(
          modelId,
          ujson.write(
            ujson.Obj(
              "schema" -> "adjudication-response/1",
              "verdict" -> "abstain",
              "leftId" -> in("leftId").str,
              "rightId" -> in("rightId").str,
              "evidence" -> ujson.Arr(),
              "rationale" -> "synthetic probe: no decision"
            )
          ),
          None
        )
      )
    }
  }

  private def at(tree: ujson.Value, path: Vector[String]): Option[ujson.Value] =
    path.foldLeft(Option(tree))((n, k) => n.flatMap(_.objOpt).flatMap(_.get(k)))

  /** `cfg` as a batch task's `SCHOLARCHAIN_*` environment (as `ErBatchJobSpec`). */
  def envOf(cfg: ScholarChainConfig): Map[String, String] = {
    val tree = ujson.read(ScholarPickler.write(cfg))
    ConfigSchema.fields
      .filter(_.envOverridable)
      .flatMap(f =>
        at(tree, f.path).filter(_ != ujson.Null).map { v =>
          f.envName -> ((f.kind, v) match {
            case (FieldKind.Windows, ujson.Arr(ws)) =>
              ws.map(w => s"${w("startYear").num.toInt}-${w("endYear").num.toInt}").mkString(",")
            case (FieldKind.ResearcherPairs, ujson.Arr(ps)) =>
              ps.map(p => s"${p("sourceId").str}|${p("targetId").str}").mkString(",")
            case (_, ujson.Str(s)) => s
            case (_, ujson.Num(n)) => if (n.isWhole) n.toLong.toString else n.toString
            case (_, other)        => ujson.write(other)
          })
        }
      )
      .toMap
  }

  /** Runs the job over `dir`; returns the summary line. */
  def runJob(dir: Path, bounded: Boolean): ujson.Value = {
    val config = TestKit.config.copy(secrets = SecretsConfig())
    val folder = ok(EntityResolutionJob.inputFolder(config, Snapshot, HadoopRun))
    val store = new FileStore(dir, folder)
    val tables = ok(TableNames.of(config.dynamoDb.get.physicalByLogicalId))
    val specs = ok(VectorIndexes.definitions(256, DistanceMetric.COSINE))
    val fw = ok(
      AdjudicationFirewall.synthetic(
        Seq(FirewallEntry("pair-" + "0" * 32, "ek-v1:" + "0" * 32, Split.HELD_OUT))
      )
    )
    val job =
      if (bounded) new EntityResolutionJob(() => Right(fw), () => Clock)
      else new EntityResolutionJob(() => Right(fw), () => Clock, maxHeapBytes = () => Long.MaxValue)
    val ports: (ScholarChainConfig, BatchFamily) => Either[String, BatchPorts] = (_, _) =>
      Right(
        BatchPorts(
          store,
          new MemoryKeyValueStore(tables),
          new MemoryVectorIndex(specs),
          new GraphBulkLoader {
            def submit(r: GraphLoadRequest) = Left(StorageError.Invalid("not in this probe"))
            def status(id: String) = Left(StorageError.NotFound(id))
          },
          new InMemoryMessageQueue(Set.empty),
          None,
          () => (),
          Some(new AbstainingModel)
        )
      )
    val log = new TestKit.CapturingLog
    BatchMain.run(
      Vector("entity-resolution", "--snapshot", Snapshot, "--run-id", HadoopRun),
      envOf(config),
      log,
      Access.Stub,
      ports,
      familySet = Vector(LoaderFamily, EmbeddingFamily, job)
    )
    ujson.read(log.all.last)
  }

  def main(args: Array[String]): Unit = args.toList match {
    case "generate" :: dir :: works :: Nil =>
      println(
        ujson.write(
          ujson.Obj.from(
            generate(Paths.get(dir), works.toInt).map((f, n) => f -> ujson.Num(n.toDouble))
          )
        )
      )
    case "child" :: dir :: mode :: Nil =>
      val t0 = System.nanoTime()
      val s = runJob(Paths.get(dir), mode == "bounded")
      val pools =
        ManagementFactory.getMemoryPoolMXBeans.asScala.filter(_.getType == MemoryType.HEAP)
      val counters = s("counters").obj
      def counter(k: String): ujson.Value = counters.getOrElse(k, ujson.Null)
      println(
        ujson.write(
          ujson.Obj(
            "exit" -> s("exitCode"),
            "detail" -> s.obj.getOrElse("detail", ujson.Null),
            "elapsedMs" -> ((System.nanoTime() - t0) / 1000000L).toDouble,
            "maxHeapBytes" -> Runtime.getRuntime.maxMemory.toDouble,
            "peakHeapPoolsSumBytes" -> pools.map(_.getPeakUsage.getUsed).sum.toDouble,
            "pools" -> ujson.Obj.from(
              pools.map(p => p.getName -> ujson.Num(p.getPeakUsage.getUsed.toDouble))
            ),
            "inputBytesRead" -> counter("inputBytesRead"),
            "inputLimitBytes" -> counter("inputLimitBytes"),
            "decisions" -> counter("decisions"),
            "inputCandidateLines" -> counter("inputCandidateLines")
          )
        )
      )
      sys.exit(0)
    case "sweep" :: heapMb :: sizes                => sweep(Mix.Sample, heapMb, sizes)
    case "sweep-mix" :: mixName :: heapMb :: sizes =>
      Mix.byName(mixName) match {
        case Some(mix) => sweep(mix, heapMb, sizes)
        case None      =>
          System.err.println(s"unknown mix $mixName (${Mix.all.map(_.name).mkString(", ")})")
          sys.exit(2)
      }
    case _ =>
      System.err.println(
        "usage: generate <dir> <works> | child <dir> <bounded|unbounded> | sweep <heapMb> " +
          "<works>... | sweep-mix <mix> <heapMb> <works>..."
      )
      sys.exit(2)
  }

  /** One JSON line per size: the export (mix `mix`) resolved in a child JVM at `-Xmx<heapMb>m`. */
  private def sweep(mix: Mix, heapMb: String, works: List[String]): Unit =
    works.foreach { n =>
      val dir = Files.createTempDirectory("er-heap-probe")
      val sizes = generate(dir, n.toInt, mix)
      val (code, out, err) =
        runChild(
          Vector(s"-Xmx${heapMb}m") ++ TaskFlags,
          Vector("child", dir.toString, "unbounded")
        )
      val line = out.linesIterator.toVector.lastOption.getOrElse("")
      println(
        ujson.write(
          ujson.Obj(
            "mix" -> mix.name,
            "candidatesPerWork" -> mix.candidatesPerWork,
            "blockSize" -> mix.blockSize,
            "works" -> n.toInt,
            "heapMb" -> heapMb.toInt,
            "childExit" -> code,
            "files" -> ujson.Obj.from(sizes.map((f, b) => f -> ujson.Num(b.toDouble))),
            "totalBytes" -> sizes.map(_._2).sum.toDouble,
            "child" -> scala.util.Try(ujson.read(line)).getOrElse(ujson.Str(err.takeRight(300)))
          )
        )
      )
      sizes.foreach((f, _) => Files.deleteIfExists(dir.resolve(f)))
      Files.deleteIfExists(dir)
    }

  /** Runs `main` in a child JVM with `jvmOptions`; returns (exit code, stdout, stderr). */
  def runChild(jvmOptions: Seq[String], args: Seq[String]): (Int, String, String) = {
    val javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString
    val cmd = Seq(javaBin) ++ jvmOptions ++
      Seq("-cp", System.getProperty("java.class.path"), "org.scholarchain.services.ErHeapProbe") ++
      args
    val dir = Files.createTempDirectory("er-heap-probe-out")
    val out = dir.resolve("stdout.txt")
    val err = dir.resolve("stderr.txt")
    val pb = new ProcessBuilder(cmd*)
    pb.redirectOutput(out.toFile)
    pb.redirectError(err.toFile)
    val code = pb.start().waitFor()
    val r = (code, Files.readString(out), Files.readString(err))
    Files.deleteIfExists(out); Files.deleteIfExists(err); Files.deleteIfExists(dir)
    r
  }
}
