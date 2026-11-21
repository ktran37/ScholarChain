package org.scholarchain.storage.load

import scala.collection.mutable

import org.scholarchain.core.Hashing
import org.scholarchain.storage.api.*

/** Manifest-driven, bounded embedding work for the vector entry (P8-WO-01; human decision "Manifest
  * batches": no SQS, no new AWS resource).
  *
  * Plan. The entry's summary lines, in manifest order (part files sorted by name, lines in file
  * order; `RunFiles`), are cut into consecutive slices of `LoadSettings.vectorBatchSize` lines.
  * Each slice is one batch with a stable ID `vb-<5-digit position>-<16 hex>`, the hex being the
  * start of the batch content hash: sha256 over the plan version, the embedding model and
  * dimension, and per line its file and number, the sha256 of the line, and what the preparation
  * made of it (the index, vector key, template, text hash and stored-object hash of a ready unit,
  * or the rejection reason, or the line it folds into). The same run content, renderer and model
  * therefore always give the same batches; any change gives new batch IDs, so a COMPLETED batch is
  * never taken for different content. With a total vector cap (`LoadSettings.vectorCap`, P15-WO-15)
  * the loader passes only the selected subset (`VectorCap.select`, chosen before this plan), so the
  * plan, the per-pass budget and every counter here cover the subset only.
  *
  * Execution, per load pass and after the run lease is held (review round 11 N4: nothing is
  * embedded before the lease, and nothing for a vector step already COMPLETED, which the loader
  * checks first):
  *   - a batch the RunLedger holds COMPLETED is skipped: nothing read, embedded or written;
  *   - the pass processes at most `LoadSettings.maxVectorsPerLoad` summary lines; the batches
  *     beyond the budget are left for the next pass;
  *   - before each processed batch the run lease is renewed (`hold`); when it is lost, nothing more
  *     is processed;
  *   - the batch step is written STARTED (attempt n, with `IfAbsent` or `IfVersion`) before any
  *     embedding, so a crash leaves it unfinished and the next pass retries it;
  *   - what exists is read first (GetVectors, `VectorLoad.existing`): a key whose stored vector has
  *     other metadata (`EXISTING_VECTOR_CONFLICT`) or whose state is unknown is refused before any
  *     embedding, so it costs no embedder call and no reuse object (P8-REPAIR-03, G1b);
  *   - per distinct text hash of the remaining units: the stored embedding of (text hash, model,
  *     dimension) is reused when there is one (`EmbeddingCache`), else the text is embedded and its
  *     result stored for reuse before any vector is written. The texts to embed are sent in batch
  *     order in requests within `LoadSettings.embedRequestLimits` (at most `embedBatchSize` texts
  *     and the embedding model's own bounds, `EmbedLimits.forModel`; `Embedder.embedAllCounted`,
  *     P15-WO-04 and P15-WO-04a); a request never spans two batches. Each text keeps its own
  *     outcome: transient texts are sent again with the retry policy, a thrown non-fatal exception
  *     or an unusable answer is EMBEDDING_FAILED for every text of that request, invalid input is
  *     the text's own; each failed text is a rejection of its batch (FAILED, retried by the next
  *     load), none is dropped;
  *   - the documents and vectors are written (`VectorLoad.write` with that GetVectors result:
  *     create-only, a stored vector with other metadata refused, never replaced);
  *   - the batch step is written COMPLETED when every line was stored, unchanged, folded or
  *     rejected as plainly invalid input; otherwise FAILED with its not-input reasons and counts,
  *     retried (attempt n + 1) by the next pass. Retried calls accumulate in the step's `retries`.
  */
object VectorBatches {

  /** Version of the plan rule, part of every batch content hash. */
  val PlanVersion: String = "vector-batch-plan-v1"

  /** One planned batch. */
  final case class Batch(
      id: String,
      position: Int,
      lines: Vector[(JsonLine, LineOutcome)],
      contentHash: String
  ) {
    def members: Int = lines.size
  }

  private def signature(line: JsonLine, outcome: LineOutcome): String = {
    val what = outcome match {
      case LineOutcome.Ready(u) =>
        s"ready ${u.spec.id} ${u.vectorKey} ${u.document.templateId}/" +
          s"${u.document.templateVersion} ${u.document.textHash} ${RunFiles.sha256(u.objectBytes)}"
      case LineOutcome.Rejected(r)   => s"rejected ${r.reason}"
      case LineOutcome.Folded(first) => s"folded $first"
    }
    s"${line.file.relativeName}:${line.number}\t${Hashing.textHash(line.text)}\t$what"
  }

  /** The deterministic batch plan of the prepared lines (`VectorLoad.prepare`). */
  def plan(
      prepared: Vector[(JsonLine, LineOutcome)],
      batchSize: Int,
      modelId: String,
      dimension: Int
  ): Vector[Batch] = {
    require(batchSize >= 1, "batchSize must be positive")
    prepared
      .grouped(batchSize)
      .zipWithIndex
      .map { (ls, i) =>
        val text = (Vector(PlanVersion, modelId, dimension.toString) ++
          ls.map((l, o) => signature(l, o))).mkString("\n")
        val h = Hashing.textHash(text)
        Batch(f"vb-$i%05d-${h.stripPrefix("sha256:").take(16)}", i, ls, h)
      }
      .toVector
  }

  /** The outcome of one processed batch. */
  final case class BatchResult(
      completed: Boolean,
      rejected: Vector[VectorRejection],
      identical: Long,
      written: Long,
      unchanged: Long,
      textWritten: Long,
      textUnchanged: Long,
      embedded: Long,
      embedCalls: Long,
      reused: Long,
      cacheWritten: Long,
      apiCalls: Int,
      retries: Int
  ) {

    /** Not-input rejection reasons with counts, `REASON=n` joined by `,`, sorted. */
    def failureReasons: String =
      rejected
        .filterNot(_.reason.inputInvalid)
        .groupBy(_.reason.toString)
        .toVector
        .sortBy(_._1)
        .map((r, xs) => s"$r=${xs.size}")
        .mkString(",")
  }

  /** Embeds and writes one batch (see the object comment). */
  def process(
      objects: ObjectStore,
      index: VectorIndex,
      cache: EmbeddingCache,
      embedder: Embedder,
      batch: Batch,
      runId: String,
      settings: LoadSettings,
      sleeper: Sleeper
  ): BatchResult = {
    val rejected = Vector.newBuilder[VectorRejection]
    val refusedEarly = Vector.newBuilder[VectorRejection]
    var identical = 0L
    val units = Vector.newBuilder[VectorUnit]
    batch.lines.foreach {
      case (_, LineOutcome.Rejected(r)) => rejected += r
      case (_, LineOutcome.Folded(_))   => identical += 1
      case (_, LineOutcome.Ready(u))    => units += u
    }
    val units0 = units.result()
    // P8-REPAIR-03 (G1b): what exists is read BEFORE any embedding or reuse object. A key whose
    // stored vector has other metadata (other text hash, template or model) or whose state is
    // unknown is refused here, so it costs no embedder call and leaves no reuse object behind;
    // the refusal itself is the one `VectorLoad.write` makes (same reason, same detail).
    val look = VectorLoad.existing(
      index,
      units0.map(u => (u.physicalIndex, u.vectorKey)),
      settings,
      sleeper
    )
    val ready = units0.filter(u =>
      look.refusal(u.physicalIndex, u.vectorKey, u.metadata) match {
        case Some((reason, d)) =>
          refusedEarly += VectorRejection(u.line, Some(u.vectorKey), u.spec.id, reason, d)
          false
        case None => true
      }
    )
    var embedded, embedCalls, reused, cacheWritten = 0L
    var embedRetries = 0
    val cacheRetriesBefore = cache.retries
    // One embedding per distinct text: reused when stored, else embedded once and stored. The
    // texts to embed are sent in requests within `LoadSettings.embedRequestLimits` (at most
    // `embedBatchSize` texts and what the embedding model takes, P15-WO-04 and P15-WO-04a), in
    // batch order; each text keeps its own outcome (`VectorLoad.embeddedAll`).
    val data = mutable.LinkedHashMap.empty[String, Either[(RejectReason, String), Vector[Float]]]
    val toEmbed = Vector.newBuilder[VectorUnit]
    ready.foreach { u =>
      val h = u.document.textHash
      if (!data.contains(h)) {
        val result = cache.lookup(h) match {
          case Left(why)      => Left(why)
          case Right(Some(v)) =>
            VectorLoad.embeddingProblem(u.spec, v) match {
              case Some(p) => Left((RejectReason.EMBEDDING_CACHE_INVALID, s"stored embedding: $p"))
              case None    => reused += 1; Right(v)
            }
          case Right(None) =>
            toEmbed += u
            Left((RejectReason.EMBEDDING_FAILED, "not embedded")) // replaced below
        }
        data.update(h, result)
      }
    }
    val pending = toEmbed.result()
    val limits = LoadSettings.embedRequestLimits(settings)
    VectorLoad
      .embedRequests(pending.map(_.document.text), limits.maxInputs, limits.maxTextBytes)
      .foreach { range =>
        val us = pending.slice(range.start, range.end)
        val out = VectorLoad.embeddedAll(embedder, us.map(_.document.text), settings, sleeper)
        embedRetries += out.retries
        embedCalls += out.requests.toLong
        us.zip(out.results).foreach { (u, r) =>
          val h = u.document.textHash
          val result = r
            .flatMap(v =>
              VectorLoad
                .embeddingProblem(u.spec, v)
                .map(p => (RejectReason.EMBEDDING_INVALID, p))
                .toLeft(v)
            )
            .flatMap { v =>
              embedded += 1
              cache.keep(h, v, runId, u.textKey.uri).map { (stored, created) =>
                if (created) cacheWritten += 1
                stored
              }
            }
          data.update(h, result)
        }
      }
    val candidates = ready.flatMap { u =>
      data(u.document.textHash) match {
        case Right(v)          => Some(u.withData(v))
        case Left((reason, d)) =>
          rejected += VectorRejection(u.line, Some(u.vectorKey), u.spec.id, reason, d)
          None
      }
    }
    val w = VectorLoad.write(objects, index, candidates, runId, settings, sleeper, Some(look))
    // The early refusals stand where `write` used to report them: after the embedding rejections.
    rejected ++= refusedEarly.result()
    rejected ++= w.rejected
    val all = rejected.result()
    BatchResult(
      completed = all.forall(_.reason.inputInvalid),
      rejected = all,
      identical = identical,
      written = w.written,
      unchanged = w.unchanged,
      textWritten = w.textWritten,
      textUnchanged = w.textUnchanged,
      embedded = embedded,
      embedCalls = embedCalls,
      reused = reused,
      cacheWritten = cacheWritten,
      apiCalls = look.calls + w.batches,
      retries = look.retries + w.retries + embedRetries + (cache.retries - cacheRetriesBefore)
    )
  }

  /** The vector entry of one load pass, over all batches. `rejected` pairs each rejection with its
    * batch ID (rejections of batches skipped as COMPLETED were recorded by the pass that completed
    * them). `failure` is a ledger error that stopped the pass; `leaseLost` is true when `hold`
    * failed.
    */
  final case class IngestResult(
      rejected: Vector[(String, VectorRejection)],
      written: Long,
      unchanged: Long,
      textWritten: Long,
      textUnchanged: Long,
      identical: Long,
      apiCalls: Int,
      retries: Int,
      counters: VectorBatchCounters,
      failure: Option[String],
      leaseLost: Boolean
  ) {

    /** Every planned batch is COMPLETED (now or before) and nothing failed. */
    def complete: Boolean =
      failure.isEmpty && !leaseLost && counters.failed == 0 && counters.left == 0
  }

  /** Runs the batches of one vector entry (see the object comment). */
  def ingest(
      objects: ObjectStore,
      index: VectorIndex,
      ledger: RunLedger,
      runId: String,
      prepared: Vector[(JsonLine, LineOutcome)],
      embedder: Embedder,
      settings: LoadSettings,
      sleeper: Sleeper,
      hold: () => Boolean
  ): IngestResult = {
    val batches = plan(prepared, settings.vectorBatchSize, embedder.modelId, embedder.dimension)
    val cache = new EmbeddingCache(
      objects,
      settings.storage,
      embedder.modelId,
      embedder.dimension,
      settings.retry,
      sleeper
    )
    val rejected = Vector.newBuilder[(String, VectorRejection)]
    var written, unchanged, textWritten, textUnchanged, identical = 0L
    var embedded, embedCalls, reused, cacheWritten = 0L
    var apiCalls, retries = 0
    var completed, skipped, failed, left = 0
    var budget = settings.maxVectorsPerLoad.toLong
    var failure: Option[String] = None
    var leaseLost = false
    var halted = false // the ledger failed or the budget is spent: nothing more is processed
    batches.foreach { b =>
      if (leaseLost || failure.isDefined) left += 1
      else
        ledger.getBatch(runId, b.id) match {
          case Left(e) =>
            failure = Some(s"${RunLedger.vectorBatchStep(b.id)}: ${e.message}"); left += 1
          case Right(Some(p))
              if p.status == RunLedger.Completed && p.contentHash == b.contentHash =>
            skipped += 1
          case Right(Some(p)) if p.status == RunLedger.Completed =>
            failure = Some(
              s"${RunLedger.vectorBatchStep(b.id)}: COMPLETED with ${p.contentHash}, " +
                s"this batch is ${b.contentHash}"
            )
            failed += 1
          case Right(_) if halted || b.members > budget =>
            halted = true; left += 1
          case Right(_) if !hold() =>
            leaseLost = true; left += 1
          case Right(prior) =>
            val started = BatchEntry(
              runId,
              b.id,
              RunLedger.Started,
              0L,
              b.contentHash,
              prior.map(_.attempts).getOrElse(0L) + 1L,
              prior.map(_.retries).getOrElse(0L),
              b.members.toLong,
              detail = s"attempt started; position ${b.position}"
            )
            ledger.putBatch(prior, started) match {
              case Left(e) =>
                failure = Some(s"${RunLedger.vectorBatchStep(b.id)}: ${e.message}"); left += 1
              case Right(st) =>
                budget -= b.members
                val r = process(objects, index, cache, embedder, b, runId, settings, sleeper)
                r.rejected.foreach(x => rejected += ((b.id, x)))
                written += r.written; unchanged += r.unchanged
                textWritten += r.textWritten; textUnchanged += r.textUnchanged
                identical += r.identical; embedded += r.embedded; embedCalls += r.embedCalls
                reused += r.reused; cacheWritten += r.cacheWritten
                apiCalls += r.apiCalls; retries += r.retries
                val done = st.copy(
                  status = if (r.completed) RunLedger.Completed else RunLedger.Failed,
                  retries = st.retries + r.retries,
                  written = r.written,
                  unchanged = r.unchanged,
                  rejected = r.rejected.size.toLong,
                  embedded = r.embedded,
                  reused = r.reused,
                  failureReasons = r.failureReasons,
                  detail = s"attempt ${st.attempts}: written ${r.written}, unchanged " +
                    s"${r.unchanged}, rejected ${r.rejected.size}, folded ${r.identical}, " +
                    s"embedded ${r.embedded}, reused ${r.reused}"
                )
                ledger.putBatch(Some(st), done) match {
                  case Left(e) =>
                    failure = Some(s"${RunLedger.vectorBatchStep(b.id)}: ${e.message}")
                    failed += 1
                  case Right(_) => if (r.completed) completed += 1 else failed += 1
                }
            }
        }
    }
    IngestResult(
      rejected.result(),
      written,
      unchanged,
      textWritten,
      textUnchanged,
      identical,
      apiCalls,
      retries,
      VectorBatchCounters(
        settings.vectorBatchSize,
        batches.size,
        completed,
        skipped,
        failed,
        left,
        embedded,
        embedCalls,
        reused,
        cacheWritten
      ),
      failure,
      leaseLost
    )
  }
}
