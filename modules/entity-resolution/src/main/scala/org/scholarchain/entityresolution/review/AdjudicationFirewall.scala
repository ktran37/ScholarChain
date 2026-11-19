package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import scala.util.Try

import org.scholarchain.core.{Hashing, ResolutionTask}
import org.scholarchain.entityresolution.adjudicate.AdjudicationGate
import org.scholarchain.entityresolution.model.SafeJson
import org.scholarchain.entityresolution.run.Intake

// P13B-ER1: the production adjudication firewall lives in the review package because it reads the
// split manifest (IndependenceSpec: no matching-side source refers to the review package); the
// matching side sees only the `adjudicate.AdjudicationGate` trait it implements.

/** One row of a firewall artifact: a gold pair's identifiers and its partition. Nothing else (no
  * label, stratum, feature, side text or group key).
  */
final case class FirewallEntry(pairId: String, endpointKey: String, partition: Split)

/** A production pair as the firewall sees it: the caller's pair ID and the two endpoint IDs (the
  * resolver's view IDs: `am-v1:` mention IDs for RESEARCHER_IDENTITY, source-record work IDs for
  * WORK), in either orientation.
  */
final case class FirewallQuery(
    pairId: String,
    task: ResolutionTask,
    leftId: String,
    rightId: String
)

/** The firewall artifact `adjudication-firewall-v1` (P13B-ER1 item (b)): derived offline and
  * deterministically from the FROZEN `entity-work-grouped-split/7` manifest and the review queue it
  * records, bundled as the module resource [[ResourceName]] and pinned by sha256
  * ([[AdjudicationFirewall.PinnedArtifactSha256]]).
  *
  * Derivation ([[derive]]): the manifest file sha256 must be [[FrozenManifestFileSha256]], its
  * status FROZEN, its version and seed the `/7` design's, its shape valid
  * (`StratifiedSplit.structureProblems`) and its `manifestSha256` intact; the queue bytes must hash
  * to the manifest's `queueSha256` and read as a valid queue (`QueueIO.read`, which recomputes
  * every pair ID from its task and side references). For each assignment the derivation keeps the
  * pair ID and the partition, and computes the endpoint key from that pair's queue line through the
  * resolver's own intake (`Intake.readQueue` of the single line, so the endpoint IDs are the ones a
  * production run of the same source records gets). The label, source, stratum and component of the
  * assignment are read by the JSON parser and dropped; no label file is read.
  *
  * This is NOT a full split verification: it does not regenerate the split from the label files
  * (the firewall reads none) and so it cannot detect a manifest that was re-split and re-hashed;
  * that is what [[FrozenManifestFileSha256]] pins, and what `check-split-v7 --approval-record`
  * verifies in full. The `firewall-artifact-v7` command also checks the approval record's sha256
  * and approval line.
  */
object FirewallArtifact {
  val SchemaVersion = "adjudication-firewall-v1"
  val CodeVersion = "adjudication-firewall/1"

  /** Class-path resource of the bundled artifact (ships in every jar that holds this module). */
  val ResourceName = "firewall/adjudication-firewall-split-v7.json"

  /** Repository path of the bundled artifact. */
  val RepositoryPath = "modules/entity-resolution/src/main/resources/" + ResourceName

  /** The canonical frozen manifest and the sha256 of its file bytes (measured 2026-11-18 with
    * `shasum -a 256`; the frozen manifest must not change).
    */
  val SplitManifestPath = "docs/agent-runs/phase-13b/verification/split-manifest-v7.json"
  val FrozenManifestFileSha256 = "5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb"

  val EndpointKeyTag = "adjudication-firewall-endpoint/v1"

  val Rule: String =
    "derived from the FROZEN entity-work-grouped-split/7 manifest (file sha256 pinned) and the review queue it records (sha256 checked), and from nothing else: per assignment only the pair ID, the endpoint key and the partition are kept, every other assignment field is dropped. Not a full split verification (see check-split-v7 --approval-record)."

  val EndpointKeyRule: String =
    s"endpointKey = ek-v1: + hash32($EndpointKeyTag, task, smaller endpoint ID, larger endpoint ID); task is the resolver task (RESEARCHER_IDENTITY or WORK); the endpoint IDs are the resolver view IDs of the two sides (Intake.readQueue of the pair's queue line), so the key is orientation-free and independent of the caller's pair ID"

  private val PairIdRe = "^pair-[0-9a-f]{32}$".r
  private val EndpointKeyRe = "^ek-v1:[0-9a-f]{32}$".r

  def sha256(bytes: Array[Byte]): String =
    Hashing.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

  private def sha256Text(s: String): String = sha256(s.getBytes(StandardCharsets.UTF_8))

  /** The orientation-free endpoint key of a pair (see [[EndpointKeyRule]]). */
  def endpointKey(task: ResolutionTask, leftId: String, rightId: String): String = {
    val (a, b) = if (leftId <= rightId) (leftId, rightId) else (rightId, leftId)
    "ek-v1:" + Hashing.hash32(EndpointKeyTag, task.toString, a, b)
  }

  private def str(v: ujson.Value, k: String): Option[String] =
    v.objOpt.flatMap(_.get(k)).flatMap(_.strOpt)

  /** The artifact body (without `contentSha256`) of `entries`. */
  private[review] def body(
      entries: Vector[FirewallEntry],
      splitStatus: String,
      splitVersion: String,
      seed: String,
      manifest: ujson.Obj,
      queue: ujson.Obj
  ): ujson.Obj = {
    val rows = entries.sortBy(_.pairId)
    def n(x: Int): ujson.Value = ujson.Num(x.toDouble)
    ujson.Obj(
      "schemaVersion" -> SchemaVersion,
      "codeVersion" -> CodeVersion,
      "rule" -> Rule,
      "endpointKeyRule" -> EndpointKeyRule,
      "splitVersion" -> splitVersion,
      "seed" -> seed,
      "splitStatus" -> splitStatus,
      "splitManifest" -> manifest,
      "queue" -> queue,
      "counts" -> ujson.Obj(
        "pairs" -> n(rows.size),
        "CALIBRATION" -> n(rows.count(_.partition == Split.CALIBRATION)),
        "HELD_OUT" -> n(rows.count(_.partition == Split.HELD_OUT))
      ),
      "pairs" -> ujson.Arr.from(rows.map { e =>
        ujson.Obj(
          "pairId" -> e.pairId,
          "endpointKey" -> e.endpointKey,
          "partition" -> e.partition.toString
        )
      })
    )
  }

  /** Adds `contentSha256` (sha256 of the compact body without that field) and renders the file. */
  private[review] def render(body: ujson.Obj): String = {
    val clean = ujson.Obj.from(body.value.toSeq.filterNot(_._1 == "contentSha256"))
    val full = ujson.Obj.from(
      clean.value.toSeq :+ ("contentSha256" -> ujson.Str(sha256Text(ujson.write(clean))))
    )
    ujson.write(full, indent = 2) + "\n"
  }

  /** True when `contentSha256` matches the body. */
  def contentIntact(m: ujson.Value): Boolean =
    Try {
      val clean = ujson.Obj.from(m.obj.toSeq.filterNot(_._1 == "contentSha256"))
      sha256Text(ujson.write(clean)) == m("contentSha256").str
    }.getOrElse(false)

  /** Derives the artifact text from the frozen manifest bytes and the queue bytes. Pure and
    * deterministic: the same bytes give the same text. Never throws.
    */
  def derive(
      manifestBytes: Array[Byte],
      queueBytes: Array[Byte],
      expectedManifestFileSha256: String = FrozenManifestFileSha256,
      manifestPath: String = SplitManifestPath
  ): Either[String, String] =
    Try(
      deriveUnsafe(manifestBytes, queueBytes, expectedManifestFileSha256, manifestPath)
    ).toEither.left
      .map(e => s"firewall artifact: cannot derive: ${e.getClass.getSimpleName}")
      .flatten

  private def deriveUnsafe(
      manifestBytes: Array[Byte],
      queueBytes: Array[Byte],
      expectedManifestFileSha256: String,
      manifestPath: String
  ): Either[String, String] = {
    val fileSha = sha256(manifestBytes)
    if (fileSha != expectedManifestFileSha256)
      return Left(
        s"firewall artifact: the split manifest file sha256 is $fileSha, not the frozen manifest's $expectedManifestFileSha256"
      )
    val m = SafeJson.parse(new String(manifestBytes, StandardCharsets.UTF_8))
    val shape = StratifiedSplit.structureProblems(m)
    if (shape.nonEmpty) return Left("firewall artifact: " + shape.take(3).mkString("; "))
    if (!str(m, "status").contains(StratifiedSplit.StatusFrozen))
      return Left(
        s"firewall artifact: the split manifest status is not ${StratifiedSplit.StatusFrozen}"
      )
    if (!str(m, "splitVersion").contains(StratifiedSplit.Version))
      return Left(s"firewall artifact: the split manifest is not ${StratifiedSplit.Version}")
    if (!str(m, "seed").contains(StratifiedSplit.Seed))
      return Left(s"firewall artifact: the split manifest seed is not ${StratifiedSplit.Seed}")
    if (!StratifiedSplit.hashIntact(m))
      return Left("firewall artifact: manifestSha256 does not match the manifest body")
    val queueSha = sha256(queueBytes)
    if (!str(m, "queueSha256").contains(queueSha))
      return Left(
        s"firewall artifact: the queue sha256 $queueSha is not the queueSha256 the split records"
      )
    val queueText = new String(queueBytes, StandardCharsets.UTF_8)
    QueueIO.read(queueText) match {
      case Left(ps) => return Left("firewall artifact: queue: " + ps.take(3).mkString("; "))
      case Right(_) => ()
    }
    val lineOf: Map[String, String] = queueText.linesIterator
      .filter(_.trim.nonEmpty)
      .map(l => SafeJson.parse(l)("pairId").str -> l)
      .toMap
    val rows = m("assignments").arr.toVector.map { r =>
      val id = r("pairId").str
      val part = Split.valueOf(r("split").str)
      lineOf.get(id) match {
        case None       => Left(s"firewall artifact: pair $id is not in the queue")
        case Some(line) =>
          val in = Intake.readQueue(line + "\n")
          in.pairs match {
            case Vector(p) if in.invalid.isEmpty && p.pairId == id =>
              Right(FirewallEntry(id, endpointKey(p.task, p.left.id, p.right.id), part))
            case _ =>
              Left(
                s"firewall artifact: pair $id: the resolver intake does not read its queue line (${in.invalid.map(_.reason).distinct.mkString(",")})"
              )
          }
      }
    }
    rows.collectFirst { case Left(e) => e } match {
      case Some(e) => Left(e)
      case None    =>
        val entries = rows.collect { case Right(e) => e }
        val freeze = m("freeze")
        val manifest = ujson.Obj(
          "path" -> manifestPath,
          "fileSha256" -> fileSha,
          "manifestSha256" -> m("manifestSha256").str,
          "approvalRecordPath" -> freeze("approvalRecordPath").str,
          "approvalRecordSha256" -> freeze("approvalRecordSha256").str
        )
        val queue = ujson.Obj("path" -> m("inputs")("queue")("path").str, "sha256" -> queueSha)
        Right(
          render(
            body(
              entries,
              StratifiedSplit.StatusFrozen,
              StratifiedSplit.Version,
              StratifiedSplit.Seed,
              manifest,
              queue
            )
          )
        )
    }
  }

  /** Parsed, checked contents of an artifact text. */
  private[review] final case class Parsed(
      entries: Vector[FirewallEntry],
      splitStatus: String,
      splitVersion: String,
      splitManifestFileSha256: String,
      splitManifestSha256: String,
      contentSha256: String
  )

  private val TopKeys = Set(
    "schemaVersion",
    "codeVersion",
    "rule",
    "endpointKeyRule",
    "splitVersion",
    "seed",
    "splitStatus",
    "splitManifest",
    "queue",
    "counts",
    "pairs",
    "contentSha256"
  )
  private val RowKeys = Set("pairId", "endpointKey", "partition")

  /** Schema and integrity checks of an artifact text; never throws. */
  private[review] def parse(text: String): Either[String, Parsed] =
    Try {
      val m = SafeJson.parse(text)
      val o = m.obj
      def need(c: Boolean, why: String): Either[String, Unit] =
        Either.cond(c, (), s"firewall artifact refused: $why")
      for {
        _ <- need(o.keySet.toSet == TopKeys, "unexpected or missing top-level fields")
        _ <- need(str(m, "schemaVersion").contains(SchemaVersion), s"schema is not $SchemaVersion")
        _ <- need(str(m, "codeVersion").contains(CodeVersion), s"code version is not $CodeVersion")
        _ <- need(contentIntact(m), "contentSha256 does not match the content")
        rows = m("pairs").arr.toVector
        _ <- need(
          rows.forall(r => r.objOpt.exists(_.keySet.toSet == RowKeys)),
          "a pair row has other fields than pairId, endpointKey and partition"
        )
        entries = rows.map(r =>
          FirewallEntry(r("pairId").str, r("endpointKey").str, Split.valueOf(r("partition").str))
        )
        _ <- need(entries.forall(e => PairIdRe.matches(e.pairId)), "a pair ID is malformed")
        _ <- need(
          entries.forall(e => EndpointKeyRe.matches(e.endpointKey)),
          "an endpoint key is malformed"
        )
        _ <- need(entries.map(_.pairId).distinct.size == entries.size, "a pair ID is listed twice")
        _ <- need(
          entries.map(_.pairId) == entries.map(_.pairId).sorted,
          "the pairs are not sorted by pair ID"
        )
        c = m("counts")
        _ <- need(
          c("pairs").num.toInt == entries.size &&
            c("CALIBRATION").num.toInt == entries.count(_.partition == Split.CALIBRATION) &&
            c("HELD_OUT").num.toInt == entries.count(_.partition == Split.HELD_OUT),
          "the counts do not match the pairs"
        )
        sm = m("splitManifest")
      } yield Parsed(
        entries,
        m("splitStatus").str,
        m("splitVersion").str,
        sm("fileSha256").str,
        sm("manifestSha256").str,
        m("contentSha256").str
      )
    }.toEither.left
      .map(e => s"firewall artifact refused: unreadable (${e.getClass.getSimpleName})")
      .flatten
}

/** The production adjudication firewall (P13B-ER1 item (a); professor condition 3: the held-out set
  * is never used for calibration, threshold selection or prompt optimization; human decision H1: no
  * held-out evaluation in Phase 13b).
  *
  * Built only by [[AdjudicationFirewall.load]] (the bundled artifact, whose sha256 must equal
  * [[AdjudicationFirewall.PinnedArtifactSha256]]) or, in tests, by
  * [[AdjudicationFirewall.synthetic]]. It needs no repository, label file, approval record or S3
  * read, so it works inside the batch container.
  *
  * Matching rule (a production pair against a gold pair). A production pair is the gold pair when
  * EITHER (1) its pair ID is the gold pair ID (the review-pair rule `pair-` +
  * hash32(review-pair/v1, task, refA, refB) of the gold queue), OR (2) its orientation-free
  * endpoint key equals the gold pair's ([[FirewallArtifact.EndpointKeyRule]]). Rule 2 catches a
  * gold pair described under any other pair ID (a Phase 4 candidate ID, a renamed or swapped pair,
  * a reference spelled with extra whitespace or a URL prefix that the work-ID rule normalises),
  * because the endpoint IDs are derived from the source, record ID and position only. It does NOT
  * catch a pair that shares only ONE endpoint (or only a group key) with a HELD_OUT pair: such a
  * pair is a different question and is admitted (the split itself shares group keys across
  * partitions, see the manifest's `sharedGroupKeys`).
  *
  * Decisions: a HELD_OUT pair is refused; a CALIBRATION pair and a pair outside the gold set are
  * admitted. A refusal states counts only, never a pair ID or any pair text.
  *
  * Separation: this class gives no `StratifiedSplit.VerifiedSplit`, no label and no list of
  * HELD_OUT pairs, so it cannot feed `evaluate-held-out`, `calibration-inputs` or any calibration
  * path; the named held-out evaluation path stays `SplitV7Cli evaluate-held-out` with the full
  * verification.
  */
final class AdjudicationFirewall private (
    val artifactSha256: String,
    val contentSha256: String,
    val splitVersion: String,
    val splitManifestSha256: String,
    val synthetic: Boolean,
    partitionById: Map[String, Split],
    heldOutKeys: Set[String],
    val pairCount: Int,
    val heldOutCount: Int
) extends AdjudicationGate {

  def calibrationCount: Int = pairCount - heldOutCount

  /** `adjudication-firewall/1@sha256:<artifact sha256>`, with a TEST-ONLY marker when synthetic. */
  val descriptor: String =
    s"${FirewallArtifact.CodeVersion}@sha256:$artifactSha256" +
      (if (synthetic) "(TEST-ONLY synthetic)" else "")

  private def isHeldOutId(id: String): Boolean = partitionById.get(id).contains(Split.HELD_OUT)

  /** Gate rule (2): the pair of these endpoint IDs is a HELD_OUT gold pair (either orientation). A
    * null ID is refused (fail closed).
    */
  def refuses(task: ResolutionTask, leftId: String, rightId: String): Boolean =
    task == null || leftId == null || rightId == null ||
      heldOutKeys.contains(FirewallArtifact.endpointKey(task, leftId, rightId))

  private def refusal(n: Int, of: Int): String =
    s"adjudication refused by the held-out firewall ($descriptor, split $splitVersion): $n of $of pair(s) are HELD_OUT gold pairs; HELD_OUT pairs are adjudicated only on the named held-out evaluation path, never on a production, calibration, threshold or prompt path"

  /** Rule (1) over pair IDs (P13B-B6 item (a)): `Left` (counts only) when any ID is a HELD_OUT gold
    * pair or is null; otherwise the distinct IDs in input order. CALIBRATION IDs and IDs outside
    * the gold set are admitted.
    */
  def admit(pairIds: Seq[String]): Either[String, Vector[String]] =
    if (pairIds == null) Left(refusal(0, 0) + " (no pair list)")
    else {
      val ids = pairIds.toVector
      val bad = ids.count(id => id == null || isHeldOutId(id))
      if (bad > 0) Left(refusal(bad, ids.size)) else Right(ids.distinct)
    }

  /** Rules (1) and (2): `Left` (counts only) when any query's pair ID is a HELD_OUT gold pair or
    * its endpoints are a HELD_OUT gold pair under any pair ID; otherwise the queries, distinct, in
    * input order.
    */
  def admitPairs(queries: Seq[FirewallQuery]): Either[String, Vector[FirewallQuery]] =
    if (queries == null) Left(refusal(0, 0) + " (no pair list)")
    else {
      val qs = queries.toVector
      val bad = qs.count(q =>
        q == null || q.pairId == null || isHeldOutId(q.pairId) ||
          refuses(q.task, q.leftId, q.rightId)
      )
      if (bad > 0) Left(refusal(bad, qs.size)) else Right(qs.distinct)
    }

  override def toString: String =
    s"AdjudicationFirewall($descriptor, pairs=$pairCount, heldOut=$heldOutCount)"
}

object AdjudicationFirewall {

  /** sha256 of the bundled artifact's bytes ([[FirewallArtifact.ResourceName]]), written by
    * `ReviewCli firewall-artifact-v7` on 2026-11-18 and recomputed by `AdjudicationFirewallSpec`
    * from the frozen manifest.
    */
  val PinnedArtifactSha256 = "5d9c8052983b1b6d9bd477fbd36f66707eeda0cbd7b9f87d2d4ca7218a032caf"

  private def build(bytes: Array[Byte], synthetic: Boolean): Either[String, AdjudicationFirewall] =
    FirewallArtifact.parse(new String(bytes, StandardCharsets.UTF_8)).map { p =>
      new AdjudicationFirewall(
        FirewallArtifact.sha256(bytes),
        p.contentSha256,
        p.splitVersion,
        p.splitManifestSha256,
        synthetic,
        p.entries.map(e => e.pairId -> e.partition).toMap,
        p.entries.filter(_.partition == Split.HELD_OUT).map(_.endpointKey).toSet,
        p.entries.size,
        p.entries.count(_.partition == Split.HELD_OUT)
      )
    }

  /** The production check of artifact bytes: pinned sha256, schema, content hash, a FROZEN `/7`
    * split and the frozen manifest's file sha256.
    */
  private[entityresolution] def fromBytes(
      bytes: Array[Byte]
  ): Either[String, AdjudicationFirewall] =
    if (bytes == null) Left("firewall artifact refused: no bytes")
    else {
      val sha = FirewallArtifact.sha256(bytes)
      if (sha != PinnedArtifactSha256)
        Left(
          s"firewall artifact refused: sha256 $sha is not the pinned $PinnedArtifactSha256 (the bundled artifact was changed or is another file)"
        )
      else
        FirewallArtifact.parse(new String(bytes, StandardCharsets.UTF_8)).flatMap { p =>
          if (
            p.splitStatus != StratifiedSplit.StatusFrozen || p.splitVersion != StratifiedSplit.Version
          )
            Left(s"firewall artifact refused: not a FROZEN ${StratifiedSplit.Version} artifact")
          else if (p.splitManifestFileSha256 != FirewallArtifact.FrozenManifestFileSha256)
            Left("firewall artifact refused: it was not derived from the frozen manifest")
          else build(bytes, synthetic = false)
        }
    }

  /** The bytes of the bundled resource. */
  private[entityresolution] def resourceBytes: Either[String, Array[Byte]] =
    Try {
      val in = Option(getClass.getClassLoader.getResourceAsStream(FirewallArtifact.ResourceName))
        .getOrElse(throw new java.io.FileNotFoundException(FirewallArtifact.ResourceName))
      try in.readAllBytes()
      finally in.close()
    }.toEither.left.map(e =>
      s"firewall artifact refused: cannot read the resource ${FirewallArtifact.ResourceName} (${e.getClass.getSimpleName})"
    )

  private lazy val loaded: Either[String, AdjudicationFirewall] =
    resourceBytes.flatMap(fromBytes)

  /** The production firewall: the bundled artifact, verified against [[PinnedArtifactSha256]]. */
  def load(): Either[String, AdjudicationFirewall] = loaded

  /** True when MUnit is on the class path (the synthetic constructor is refused otherwise). */
  def testFrameworkPresent: Boolean =
    try { Class.forName("munit.Suite", false, getClass.getClassLoader); true }
    catch { case _: ClassNotFoundException | _: LinkageError => false }

  val SyntheticStatus = "TEST-ONLY synthetic"

  /** TEST-ONLY constructor (P13B-ER1 item (c)), for module and services tests. Refused unless a
    * test framework (MUnit) is on the class path, and refused for real inputs: any entry whose pair
    * ID or endpoint key is in the bundled artifact (so it cannot relabel a real gold pair), and,
    * through [[syntheticFromText]], any text that is the frozen manifest or the bundled artifact.
    * The result is marked `synthetic` and its descriptor says TEST-ONLY.
    */
  def synthetic(entries: Seq[FirewallEntry]): Either[String, AdjudicationFirewall] =
    Try {
      val fake = "0" * 64
      FirewallArtifact.render(
        FirewallArtifact.body(
          entries.toVector,
          SyntheticStatus,
          StratifiedSplit.Version,
          StratifiedSplit.Seed,
          ujson.Obj(
            "path" -> SyntheticStatus,
            "fileSha256" -> fake,
            "manifestSha256" -> fake,
            "approvalRecordPath" -> SyntheticStatus,
            "approvalRecordSha256" -> fake
          ),
          ujson.Obj("path" -> SyntheticStatus, "sha256" -> fake)
        )
      )
    }.toEither.left
      .map(e => s"synthetic firewall refused: ${e.getClass.getSimpleName}")
      .flatMap(syntheticFromText)

  /** TEST-ONLY constructor over an artifact text (see [[synthetic]]). */
  def syntheticFromText(text: String): Either[String, AdjudicationFirewall] =
    if (!testFrameworkPresent)
      Left("synthetic firewall refused: TEST-ONLY constructor, and no test framework is present")
    else if (text == null) Left("synthetic firewall refused: no text")
    else {
      val bytes = text.getBytes(StandardCharsets.UTF_8)
      val sha = FirewallArtifact.sha256(bytes)
      if (sha == FirewallArtifact.FrozenManifestFileSha256 || sha == PinnedArtifactSha256)
        Left(
          "synthetic firewall refused: the input is the frozen split manifest or the bundled firewall artifact"
        )
      else
        FirewallArtifact.parse(text).flatMap { p =>
          val real = load().toOption
          if (real.isEmpty)
            Left(
              "synthetic firewall refused: the bundled artifact cannot be loaded to check against"
            )
          else if (p.splitStatus != SyntheticStatus)
            Left(s"synthetic firewall refused: splitStatus must be '$SyntheticStatus'")
          else if (
            p.splitManifestFileSha256 == FirewallArtifact.FrozenManifestFileSha256 ||
            p.splitManifestSha256 == real.get.splitManifestSha256
          )
            Left("synthetic firewall refused: it names the frozen split manifest")
          else {
            val realIds = realPairIds
            val realKeys = realEndpointKeys
            val clash =
              p.entries.count(e => realIds.contains(e.pairId) || realKeys.contains(e.endpointKey))
            if (clash > 0)
              Left(
                s"synthetic firewall refused: $clash entries name a real gold pair (pair ID or endpoint key)"
              )
            else build(bytes, synthetic = true)
          }
        }
    }

  private lazy val realEntries: Vector[FirewallEntry] =
    resourceBytes
      .flatMap(b => FirewallArtifact.parse(new String(b, StandardCharsets.UTF_8)))
      .map(_.entries)
      .getOrElse(Vector.empty)
  private lazy val realPairIds: Set[String] = realEntries.map(_.pairId).toSet
  private lazy val realEndpointKeys: Set[String] = realEntries.map(_.endpointKey).toSet
}
