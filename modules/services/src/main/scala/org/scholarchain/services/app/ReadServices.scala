package org.scholarchain.services.app

import org.scholarchain.core.*
import org.scholarchain.rag.runtime.{QueryAudit, RagVersions}
import org.scholarchain.services.auth.Principal
import org.scholarchain.services.http.{ApiError, ErrorCode}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*

/** Jobs of one caller. Another caller's job is reported as absent (404), never as forbidden, so a
  * job ID reveals nothing to someone who does not own it.
  */
final class JobsService(jobs: JobStore) {

  def jobIdOk(jobId: String): Boolean = RuntimeFields.isJobId(jobId)

  def get(jobId: String, p: Principal): Either[ApiError, QueryJobRecord] =
    if (!jobIdOk(jobId)) Left(ApiError(ErrorCode.INVALID_ID, "the job ID is not valid"))
    else
      jobs.read(jobId).flatMap {
        case Some(j) if j.principal == p.name => Right(j)
        case _ => Left(ApiError(ErrorCode.JOB_NOT_FOUND, "no such job"))
      }

  /** The answer of a finished job; a job still QUEUED or RUNNING is 409 `JOB_NOT_FINISHED`. A
    * FAILED, TIMED_OUT or CANCELLED job's failure is final for that job: `retryable: false`, no
    * Retry-After, and a fixed hint to submit a new query (P10-repair-02 item a).
    */
  def result(jobId: String, p: Principal): Either[ApiError, String] =
    get(jobId, p).flatMap { j =>
      j.state match {
        case JobState.SUCCEEDED =>
          j.result
            .flatMap(_.answerRecord)
            .toRight(ApiError(ErrorCode.INTERNAL_ERROR, "the stored answer is missing"))
        case JobState.FAILED | JobState.TIMED_OUT | JobState.CANCELLED =>
          Left(QueryService.finalFailure(j))
        case _ =>
          Left(ApiError.hinted(ErrorCode.JOB_NOT_FINISHED, "the job has not finished"))
      }
    }
}

/** Evidence reads through the `KeyValueStore` port: bundles from `EvidenceBundle` (content hash
  * checked, record read with `Contracts.read`), single items by ID through the in-process
  * `EvidenceIndex`, then the shared `EvidenceLookup` table (`lookups`, P15-WO-05a item 4).
  */
final class EvidenceService(
    kv: KeyValueStore,
    bundleTable: String,
    index: EvidenceIndex,
    jobs: JobsService,
    queryJob: String => Option[String],
    lookups: EvidenceLookups = EvidenceLookups.disabled
) {

  def bundle(bundleId: String): Either[ApiError, EvidenceBundle] =
    kv.get(bundleTable, ItemKey("bundleId" -> AttributeValue.S(bundleId), None)) match {
      case Left(e)        => Left(Downstream.error(e, "the evidence store"))
      case Right(None)    => Left(ApiError(ErrorCode.EVIDENCE_NOT_FOUND, "no such evidence"))
      case Right(Some(i)) =>
        (i.string(Tables.Record), i.string(Tables.ContentHash)) match {
          case (Some(rec), Some(h)) if Hashing.textHash(rec) == h =>
            Contracts
              .read[EvidenceBundle](rec)
              .left
              .map(_ => ApiError(ErrorCode.INTERNAL_ERROR, "a stored evidence bundle is malformed"))
          case _ =>
            Left(
              ApiError(
                ErrorCode.INTERNAL_ERROR,
                "a stored evidence bundle failed its content check"
              )
            )
        }
    }

  /** `GET /v1/evidence/{evidenceId}`: the item as the core `EvidenceItem` wire JSON, scoped to the
    * caller (finding 9): the index and the shared lookup are keyed by caller, and the bundle's
    * query must be a job of the caller (bundle -> query -> job -> principal). Another caller's
    * evidence, and evidence whose job has expired, is 404 like an unknown ID.
    *
    * The bundle is found in this order (P15-WO-05a item 4): the in-process `EvidenceIndex` (the
    * answers this task built); on a miss, or when the index's bundle does not resolve (404), the
    * shared `EvidenceLookup` table (the answers any task built); 404 `EVIDENCE_NOT_FOUND` only when
    * both miss. A lookup hit that resolves is cached in the index. A failing lookup store is its
    * typed downstream error, never a silent 404.
    */
  def item(evidenceId: String, p: Principal): Either[ApiError, String] =
    if (!IdFormat.isEvidenceId(evidenceId))
      Left(ApiError(ErrorCode.INVALID_ID, "the evidence ID is not valid"))
    else {
      val viaIndex = index.get(p.name, evidenceId)
      viaIndex.map(resolve(_, evidenceId, p)) match {
        case Some(found @ Right(_))                                          => found
        case Some(e @ Left(err)) if err.code != ErrorCode.EVIDENCE_NOT_FOUND => e
        case _                                                               =>
          lookups.find(p.name, evidenceId).flatMap {
            case Some(b) if !viaIndex.contains(b) =>
              resolve(b, evidenceId, p).map { json =>
                index.put(p.name, evidenceId, b); json
              }
            case _ => Left(missing)
          }
      }
    }

  private val missing = ApiError(ErrorCode.EVIDENCE_NOT_FOUND, "no such evidence")

  /** The item `evidenceId` of bundle `bundleId`, when that bundle's query is a job of `p`. */
  private def resolve(
      bundleId: String,
      evidenceId: String,
      p: Principal
  ): Either[ApiError, String] =
    for {
      b <- bundle(bundleId)
      jobId <- queryJob(b.queryId).toRight(missing)
      _ <- jobs
        .get(jobId, p)
        .left
        .map(e => if (e.code == ErrorCode.JOB_NOT_FOUND) missing else e)
      i <- (b.graphEvidence ++ b.semanticContext)
        .find(_.evidenceId == evidenceId)
        .toRight(missing)
      json <- Contracts
        .write(i)
        .left
        .map(_ => ApiError(ErrorCode.INTERNAL_ERROR, "a stored evidence item is malformed"))
    } yield json

  /** `GET /v1/queries/{queryId}/evidence`: the bundle of a finished query of the caller. */
  def ofQuery(queryId: String, p: Principal): Either[ApiError, String] =
    queryJob(queryId) match {
      case None        => Left(ApiError(ErrorCode.INVALID_ID, "the query ID is not valid"))
      case Some(jobId) =>
        jobs
          .get(jobId, p)
          .left
          .map(e =>
            if (e.code == ErrorCode.JOB_NOT_FOUND)
              ApiError(ErrorCode.QUERY_NOT_FOUND, "no such query")
            else e
          )
          .flatMap { j =>
            j.state match {
              case JobState.QUEUED | JobState.RUNNING =>
                Left(ApiError.hinted(ErrorCode.JOB_NOT_FINISHED, "the query has not finished"))
              case _ =>
                j.result.flatMap(_.bundleId) match {
                  case None =>
                    Left(ApiError(ErrorCode.EVIDENCE_NOT_FOUND, "the query has no evidence bundle"))
                  case Some(b) =>
                    bundle(b).flatMap(x =>
                      Contracts
                        .write(x)
                        .left
                        .map(_ =>
                          ApiError(
                            ErrorCode.INTERNAL_ERROR,
                            "a stored evidence bundle is malformed"
                          )
                        )
                    )
                }
            }
          }
    }
}

/** `GET /v1/explain/{queryId}`: the observable derivation of one answer, from the stored audit
  * record (`QuerySession`, rag's `rag-query-audit-v1`) and its evidence bundle. It returns the
  * plan, stages, template IDs, prompt IDs and hashes (never prompt text), model versions, evidence
  * IDs, score components, counters and verification outcomes. The audit format has no field for
  * hidden model reasoning, and none is returned.
  */
final class ExplainService(
    kv: KeyValueStore,
    sessionTable: String,
    evidence: EvidenceService,
    jobs: JobsService,
    queryJob: String => Option[String]
) {

  def audit(queryId: String, p: Principal): Either[ApiError, (QueryJobRecord, QueryAudit)] =
    queryJob(queryId) match {
      case None        => Left(ApiError(ErrorCode.INVALID_ID, "the query ID is not valid"))
      case Some(jobId) =>
        jobs
          .get(jobId, p)
          .left
          .map(e =>
            if (e.code == ErrorCode.JOB_NOT_FOUND)
              ApiError(ErrorCode.QUERY_NOT_FOUND, "no such query")
            else e
          )
          .flatMap { j =>
            val key = ItemKey(
              "sessionId" -> AttributeValue.S(j.sessionId),
              Some("queryId" -> AttributeValue.S(j.queryId))
            )
            kv.get(sessionTable, key) match {
              case Left(e)                          => Left(Downstream.error(e, "the audit store"))
              case Right(None) if !j.state.terminal =>
                Left(ApiError.hinted(ErrorCode.JOB_NOT_FINISHED, "the query has not finished"))
              case Right(None) =>
                Left(ApiError(ErrorCode.QUERY_NOT_FOUND, "the query has no audit record"))
              case Right(Some(i)) =>
                (i.string(Tables.Record), i.string(Tables.ContentHash)) match {
                  case (Some(rec), Some(h)) if Hashing.textHash(rec) == h =>
                    QueryAudit
                      .read(rec)
                      .left
                      .map(_ =>
                        ApiError(ErrorCode.INTERNAL_ERROR, "a stored audit record is malformed")
                      )
                      .map(a => (j, a))
                  case _ =>
                    Left(
                      ApiError(
                        ErrorCode.INTERNAL_ERROR,
                        "a stored audit record failed its content check"
                      )
                    )
                }
            }
          }
    }

  def explain(queryId: String, p: Principal): Either[ApiError, ujson.Value] =
    audit(queryId, p).map { (job, a) =>
      val bundle = a.bundleId.flatMap(b => evidence.bundle(b).toOption)
      ExplainView.render(job, a, bundle)
    }
}

/** The JSON of `GET /v1/explain/{queryId}` (`services-explain-v1`). */
object ExplainView {

  val SchemaVersion: String = "services-explain-v1"

  private def strs(v: Iterable[String]) = ujson.Arr.from(v.map(ujson.Str(_)))

  def render(job: QueryJobRecord, a: QueryAudit, bundle: Option[EvidenceBundle]): ujson.Value = {
    val plan: ujson.Value =
      a.plan.flatMap(p => Contracts.write(p).toOption).map(ujson.read(_)).getOrElse(ujson.Null)
    val semanticUsed = a.semanticEvidenceIds.nonEmpty || a.plan.exists(
      _.operations.contains(QueryOperation.SEMANTIC_EXPLANATION)
    )
    val items = bundle.toVector.flatMap(b =>
      b.graphEvidence.map(_ -> "graph") ++ b.semanticContext.map(_ -> "semantic")
    )
    ujson.Obj(
      "schemaVersion" -> SchemaVersion,
      "queryId" -> a.queryId,
      "jobId" -> job.jobId,
      "createdAt" -> a.createdAt,
      "workflowVersion" -> a.workflowVersion,
      "queryRunId" -> a.queryRunId,
      "questionHash" -> a.questionHash,
      "plan" -> plan,
      "plannerFailure" -> a.plannerFailure.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
      "retrievalModes" -> strs(Vector("graph") ++ Option.when(semanticUsed)("semantic")),
      "stagesExecuted" -> strs(a.stageLatencyMs.keys.toVector.sorted),
      "graphTemplates" -> strs(a.graphCalls.map(_.template).distinct.sorted),
      "graphCalls" -> ujson.Arr.from(
        a.graphCalls.map(c =>
          ujson.Obj(
            "template" -> c.template,
            "rows" -> c.rows,
            "truncated" -> c.truncated,
            "elapsedMs" -> c.elapsedMs.toDouble,
            "outcome" -> c.outcome
          )
        )
      ),
      "prompts" -> ujson.Arr.from(
        a.prompts.map(p => ujson.Obj("id" -> p.id, "sha256" -> p.sha256))
      ),
      "models" -> ujson.Arr.from(
        a.modelCalls.map(c =>
          ujson.Obj(
            "stage" -> c.stage,
            "task" -> c.task.toString,
            "modelId" -> c.modelId,
            "promptId" -> c.promptId,
            "inputSchema" -> c.inputSchema,
            "outputSchema" -> c.outputSchema,
            "attempts" -> c.attempts.size,
            "succeeded" -> c.succeeded
          )
        )
      ),
      "evidenceIds" -> ujson.Obj(
        "bundleId" -> a.bundleId.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
        "graph" -> strs(a.graphEvidenceIds),
        "semantic" -> strs(a.semanticEvidenceIds)
      ),
      "scoreComponents" -> ujson.Obj(
        "fusionPolicy" -> RagVersions.FusionPolicy,
        "weights" -> ujson.Obj(
          "graph" -> "graph facts score 1.0",
          "semantic" -> "a semantic hit at cosine distance d scores clamp(1 - d / 2, 0, 1)"
        ),
        "items" -> ujson.Arr.from(
          items.map((i, channel) =>
            ujson.Obj(
              "evidenceId" -> i.evidenceId,
              "evidenceType" -> i.evidenceType.toString,
              "channel" -> channel,
              "score" -> i.score
            )
          )
        )
      ),
      "verification" -> ujson.Obj(
        "abstained" -> a.abstained,
        "abstentionReason" -> a.abstentionReason.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
        "counts" -> ujson.Obj.from(
          a.verificationCounts.toVector.sortBy(_._1).map((k, v) => k -> ujson.Num(v.toDouble))
        ),
        "claims" -> ujson.Arr.from(
          a.claims.map(c =>
            ujson.Obj(
              "claimId" -> c.claimId,
              "status" -> c.status.toString,
              "evidenceIds" -> strs(c.evidenceIds),
              "reasons" -> strs(c.reasons)
            )
          )
        )
      ),
      "counters" -> ujson.Obj(
        "inputTokens" -> a.inputTokens,
        "outputTokens" -> a.outputTokens,
        "modelCalls" -> a.modelCalls.size,
        "modelAttempts" -> a.modelCalls.map(_.attempts.size).sum,
        "modelRetries" -> a.modelCalls.map(c => math.max(0, c.attempts.size - 1)).sum,
        "graphCalls" -> a.graphCalls.size,
        "graphRowsRead" -> a.graphCalls.map(_.rows).sum,
        "storeFaults" -> a.storeFaults.size,
        "totalLatencyMs" -> a.totalLatencyMs.toDouble,
        "cacheHits" -> 0
      ),
      "stageLatencyMs" -> ujson.Obj.from(
        a.stageLatencyMs.toVector.sortBy(_._1).map((k, v) => k -> ujson.Num(v.toDouble))
      ),
      "versions" -> ujson.Obj(
        "rules" -> strs(a.ruleVersions),
        "schemas" -> strs(a.schemaVersions),
        "metrics" -> strs(a.metricVersions),
        "graphRunId" -> a.graphRunId.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
        "activeSourceVersion" -> a.activeSourceVersion.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
        "graphElementRunIds" -> strs(a.graphElementRunIds)
      ),
      "answerHash" -> a.answerHash,
      "hiddenReasoning" -> "not recorded and not returned"
    )
  }
}
