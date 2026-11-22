"""One bounded collaboration query against the deployed API, with its job hand-off, evidence and
explain records (owner: experiment-engineer; rule experiment-query/2). Used by Experiment E
(experiments/retrieval/modes.py) and Experiment D (load-tests/query_load.py).

Request: POST /v1/query, synchronous, the bounded retrieval of the manifest (graphLimit,
vectorLimit, maxPathDepth), includeEvidence and includeScores true (docs/rest-api.md section 6).
A 202 hand-off is polled at GET /v1/jobs/{jobId} every --job-poll-seconds up to --job-max-seconds,
then GET /v1/jobs/{jobId}/result. Then GET /v1/queries/{queryId}/evidence (results:read) and
GET /v1/explain/{queryId} (audit:read; a 403 is recorded as "explain not authorised for this
token", never retried). Only the POST counts as a query; the GETs are reads of its results.

Model cost per query (for the stop rule): from explain counters (inputTokens, outputTokens) at the
model-price-table/2 Haiku prices; a query without explain counters is charged the stated worst
case (--worst-case-usd-per-query), so the bound is never under-counted.

/2 (P15-WO-37a, review condition C1): audit token counts are not billed tokens
(prompts/models/models-v4.md "Cost ledger": a failed attempt records 0 output tokens, a truncated
call is billed its full max_tokens, HTTP retries inside an attempt are not visible). So a query is
settled at the counters ONLY when the explain record shows every model call succeeded in exactly one
attempt (explain `models`: attempts 1, succeeded true; counters modelRetries 0) and both token
counters are present; any failed, retried or not-VALID attempt, missing `models`/counters, or a
planner failure WITHOUT a planner record in `models` settles the query at the worst case. A
plannerFailure with a planner record is a rejected plan after a call that succeeded (rag
QueryPlanner.build, CollaborationWorkflow), so its tokens are counted like any other (P15-WO-37b N1);
a failed planner call shows as `succeeded` false. This is still a counter ESTIMATE (HTTP
retries inside a VALID attempt stay invisible); the experiments also add up the model_call log
lines' estimatedCostUsd after the run (sc_summarize.model_call_costs), a list-price estimate from the call log.
"""

import json
import time

from sc_experiment import NOT_RECORDED, iso, sleep

QUERY_VERSION = "experiment-query/2"
HAIKU_INPUT_USD_PER_M = 0.10   # model-price-table/2 (prompts/models/models-v4.md, unchanged from v3), not re-verified here
HAIKU_OUTPUT_USD_PER_M = 0.50


def _json(b):
    try:
        return json.loads(b.decode("utf-8")) if b else None
    except ValueError:
        return None


def body(question, year_from, year_to, retrieval, session_id):
    doc = {"question": question, "mode": "synchronous", "sessionId": session_id,
           "retrieval": {"graphLimit": retrieval["graphLimit"], "vectorLimit": retrieval["vectorLimit"],
                         "maxPathDepth": retrieval["maxPathDepth"]},
           "output": {"includeEvidence": True, "includeScores": True, "includeUncertainty": True}}
    if year_from is not None or year_to is not None:
        doc["constraints"] = {"yearFrom": year_from, "yearTo": year_to}
    return doc


def run_query(api, q, retrieval, session_id, idem_key, job_poll_seconds=3, job_max_seconds=420, explain=True):
    """Returns a dict record; never raises for HTTP errors (they are data)."""
    rec = {"queryRef": q["id"], "question": q["question"], "sessionId": session_id, "submittedAt": iso()}
    t0 = time.monotonic()
    status, payload, ms, headers = api.call("POST", "/v1/query", body(q["question"], q.get("yearFrom"), q.get("yearTo"),
                                                                       retrieval, session_id),
                                            extra_headers=("Idempotency-Key: %s" % idem_key,))
    rec["postStatus"], rec["postMs"] = status, ms
    doc = _json(payload)
    answer = None
    if status == 200:
        answer = doc
    elif status == 202 and isinstance(doc, dict) and doc.get("jobId"):
        rec["handedOff"] = True
        job_id = doc["jobId"]
        rec["jobId"] = job_id
        polls, state = 0, None
        deadline = time.monotonic() + job_max_seconds
        while time.monotonic() < deadline:
            sleep(job_poll_seconds)
            polls += 1
            s, p, _, _ = api.call("GET", "/v1/jobs/%s" % job_id)
            jd = _json(p) or {}
            state = jd.get("state")
            if s != 200 or state in ("SUCCEEDED", "FAILED", "TIMED_OUT", "CANCELLED"):
                break
        rec["jobPolls"], rec["jobState"] = polls, state or NOT_RECORDED
        if state == "SUCCEEDED":
            s, p, _, _ = api.call("GET", "/v1/jobs/%s/result" % job_id)
            rec["resultStatus"] = s
            answer = _json(p) if s == 200 else None
    rec["endToEndMs"] = int((time.monotonic() - t0) * 1000)
    rec["completedAt"] = iso()
    if isinstance(answer, dict):
        rec["queryId"] = answer.get("queryId")
        rec["claims"] = len(answer.get("claims", []) or [])
        rec["answerAbstained"] = (answer.get("answer") or {}).get("abstained", NOT_RECORDED) if isinstance(
            answer.get("answer"), dict) else NOT_RECORDED
        rec["answer"] = answer
    else:
        rec["queryId"] = (doc or {}).get("queryId") if isinstance(doc, dict) else None
        rec["errorBody"] = doc if isinstance(doc, dict) else NOT_RECORDED
    qid = rec.get("queryId")
    if qid:
        s, p, ms2, _ = api.call("GET", "/v1/queries/%s/evidence" % qid)
        rec["evidenceStatus"], rec["evidence"] = s, (_json(p) if s == 200 else NOT_RECORDED)
        if explain:
            s, p, ms3, _ = api.call("GET", "/v1/explain/%s" % qid)
            rec["explainStatus"] = s
            rec["explain"] = _json(p) if s == 200 else ("explain not authorised for this token" if s == 403
                                                        else NOT_RECORDED)
    return rec


def _num(v):
    return isinstance(v, (int, float)) and not isinstance(v, bool)


def counters_clean(ex):
    """None when the explain record's counters may be used (every model call succeeded in one
    attempt, tokens present), else the reason they may not (rule experiment-query/2)."""
    c = ex.get("counters") if isinstance(ex.get("counters"), dict) else {}
    if not (_num(c.get("inputTokens")) and _num(c.get("outputTokens"))):
        return "token counters missing"
    models = ex.get("models")
    if not isinstance(models, list):
        return "model calls not recorded"
    if ex.get("plannerFailure") and not any(isinstance(m, dict) and m.get("stage") == "planner" for m in models):
        return "planner failure without a planner record"
    for m in models:
        if not isinstance(m, dict) or m.get("succeeded") is not True:
            return "a model call did not succeed"
        if m.get("attempts") != 1:
            return "a model call took %s attempts (a failed or not-VALID attempt)" % m.get("attempts")
    if _num(c.get("modelRetries")) and c.get("modelRetries") > 0:
        return "model retries recorded"
    return None


def model_cost_usd(rec, worst_case):
    ex = rec.get("explain")
    if isinstance(ex, dict):
        why = counters_clean(ex)
        if why is None:
            c = ex["counters"]
            i, o = c["inputTokens"], c["outputTokens"]
            return i * HAIKU_INPUT_USD_PER_M / 1e6 + o * HAIKU_OUTPUT_USD_PER_M / 1e6, "explain counters"
        if rec.get("postStatus") not in (400, 401, 403, 404, 409, 413, 415, 422, 429):
            return worst_case, "worst case (%s; status %s)" % (why, rec.get("postStatus"))
    # a refused request (4xx) starts no workflow; a timeout (status 0) or a 5xx may still have run the
    # model on the server, so it is charged the worst case (review finding 7)
    if rec.get("postStatus") in (400, 401, 403, 404, 409, 413, 415, 422, 429):
        return 0.0, "no workflow started (status %s)" % rec.get("postStatus")
    return worst_case, "worst case (no explain counters; status %s)" % rec.get("postStatus")


def stage_latencies(rec):
    ex = rec.get("explain")
    if not isinstance(ex, dict):
        return {}
    out = dict(ex.get("stageLatencyMs") or {})
    calls = ex.get("graphCalls") or []
    if calls:
        out["graphCallsElapsedMsSum"] = sum(c.get("elapsedMs", 0) or 0 for c in calls)
    return out
