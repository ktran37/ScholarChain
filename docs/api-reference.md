# ScholarChain API reference

One compact reference for every HTTP route. The depth (check order, job lifecycle, every edge case and its test) is in [rest-api.md](rest-api.md), whose sections 1 to 20 describe the earlier local service; where the two differ, the code linked here is current.

Route table, scopes and error codes were read from [Routes.scala](../modules/services/src/main/scala/org/scholarchain/services/api/Routes.scala), [Auth.scala](../modules/services/src/main/scala/org/scholarchain/services/auth/Auth.scala) and [HttpTypes.scala](../modules/services/src/main/scala/org/scholarchain/services/http/HttpTypes.scala) at `ad262f3`. There is no OpenAPI document; this page is the route reference.

Where each example comes from:

| Label | Meaning |
|---|---|
| **AWS archive** | a saved response of the deployed stack, 2026-11-22, under [smoke-after-a4](agent-runs/phase-15/verification/smoke-after-a4/) or Experiment E. The stack is torn down; archived run, not replayed |
| **contract fixture** | a file under [contract/](../modules/services/src/test/resources/contract/), pinned by [ContractExamplesSpec](../modules/services/src/test/scala/org/scholarchain/services/ContractExamplesSpec.scala) |

## 1. Routes

| Method and path | Scope | Success | Purpose |
|---|---|---|---|
| `POST /v1/query` | `query:write` | 200 answer, or 202 job | ask a collaboration question |
| `GET /v1/jobs/{jobId}` | `results:read` | 200 | job state |
| `GET /v1/jobs/{jobId}/result` | `results:read` | 200 answer | answer of a finished job |
| `GET /v1/queries/{queryId}/evidence` | `results:read` | 200 | whole evidence bundle of a query |
| `GET /v1/evidence/{evidenceId}` | `results:read` | 200 | one evidence item |
| `GET /v1/graph/nodes/{nodeId}` | `graph:read` | 200 | one researcher or work node |
| `GET /v1/graph/nodes/{nodeId}/neighbors` | `graph:read` | 200 | bounded neighbour walk |
| `GET /v1/explain/{queryId}` | `audit:read` | 200 | stored audit of a query |
| `GET` or `HEAD /healthz` | open | 200 | liveness |
| `GET` or `HEAD /readyz` | open | 200, or 503 not ready | readiness |
| `GET /metrics` | `metrics:read` | 200 | Prometheus text |

No other route exists. No route cancels a job, and no route writes to the graph.

**Which process serves a route (late fix P10-LATE-01, 2026-11-28).** `SCHOLARCHAIN_SERVICES_ROLE` (`all` when unset, `api` or `graph`) selects the routes of one process ([Routes.scala](../modules/services/src/main/scala/org/scholarchain/services/api/Routes.scala) `Routes.forRole`). `all`, the local default, serves the whole table. `api` serves every row except the two `/v1/graph/nodes` routes; `graph` serves only those two plus `/healthz`, `/readyz` and `/metrics`. A route outside the role answers like an unknown route, 404 `ROUTE_NOT_FOUND` ([service report](agent-runs/phase-10/agent-reports/P10-LATE-01a-service-engineer.md)). In Terraform the two graph rows go to a separate ECS service, `graph`, through an ALB listener rule for `/v1/graph/*`, and the API service runs role `api` ([runtime module](../infra/terraform/modules/runtime/main.tf), [infra report](agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md)). That shape is tested offline only and has not been deployed; the AWS archive examples on this page come from the earlier shape, in which one API service served every route.

## 2. Authentication and headers

Send exactly one `Authorization: Bearer <token>` header. A token is 32 to 4,096 characters of the RFC 6750 alphabet when configured; the service keeps only its SHA-256 digest.

- **Local mode** reads one token from a file outside the repository, copied from [api-token.example](../modules/services/local/api-token.example). The unedited placeholder is refused.
- **Deployed mode** reads the token from Secrets Manager through `SecretsManagerTokenSource` and refreshes it (rotation: [runbook.md](runbook.md#7-token-rotation)).
- In both modes the one token authenticates one principal with **every** scope. Scopes are enforced per route, but no second, narrower token is issued in either mode (residual risk: [threat-model.md](threat-model.md#44-over-permission)).

A job, its evidence and its explain record belong to the caller that asked. Another caller gets 404, never 403. Graph nodes are not per caller.

| Request header | Rule |
|---|---|
| `Authorization` | required on every route except the probes |
| `Content-Type: application/json` | required on `POST /v1/query` (else 415) |
| `Idempotency-Key` | optional, at most one, 1 to 255 of `[A-Za-z0-9._~:+/=-]` |
| `X-Request-Id` | optional, 1 to 128 of `[A-Za-z0-9._:-]`; otherwise generated |
| `traceparent` or `X-Trace-Id` | optional; a valid one sets the trace ID, otherwise generated |

| Response header | When |
|---|---|
| `X-Request-Id`, `X-Trace-Id`, `Cache-Control: no-store`, `X-Content-Type-Options: nosniff` | every answered request |
| `Location: /v1/jobs/{jobId}` | 202 |
| `Idempotency-Replayed: true` | the answer is a replay |
| `Retry-After` | retryable errors |
| `Allow`, `WWW-Authenticate` | 405, 401 |

## 3. `POST /v1/query`

### Request fields

Unknown keys are refused at every level. The body is at most 64 KiB. Source: [QueryCommand.scala](../modules/services/src/main/scala/org/scholarchain/services/app/QueryCommand.scala).

| Field | Rule |
|---|---|
| `question` | required; 1 to 2,000 characters, not blank |
| `sessionId` | optional; 1 to 128 of `[A-Za-z0-9._:-]` |
| `mode` | `"synchronous"` (default) or `"asynchronous"` |
| `constraints` | optional: `yearFrom`, `yearTo` (1900..2100 or null), `topics`, `institutions`, `venues` (at most 10 strings each). A non-empty `venues` is 422 |
| `analysis` | optional: `rankingMetric` (null or a `CollaborationMetric` name in [Enums.scala](../modules/core/src/main/scala/org/scholarchain/core/Enums.scala)) and the booleans `includeTeamSize`, `includeBridgeMetrics`, `includeCommunities`, `includePaths` |
| `retrieval` | optional; when present all of `graphLimit` (1..10,000), `vectorLimit` (1..10,000) and `maxPathDepth` (1..6) |
| `output` | optional; when present all of `includeEvidence`, `includeScores`, `includeUncertainty` |

Example request (contract fixture [query-request.json](../modules/services/src/test/resources/contract/query-request.json), shortened):

```json
{
  "question": "Who are the coauthors of Randal E. Bryant between 1996 and 2009?",
  "constraints": {"yearFrom": 1996, "yearTo": 2009, "topics": [], "institutions": [], "venues": []},
  "retrieval": {"graphLimit": 100, "vectorLimit": 30, "maxPathDepth": 6}
}
```

### 200: the answer

| Field | Content |
|---|---|
| `queryId`, `mode`, `window` | query identity and the analysis window used |
| `answer.summary` | text built from kept claims and gap notes; starts with `ABSTAINED:` when the evidence does not support an answer (still 200) |
| `answer.researchers[]` | per researcher: counts, weighted degree, largest team, component, community, bridge metric, `claimIds` |
| `claims[]` | `claimId`, `text`, `evidenceIds`, `verificationStatus` (`VERIFIED`, `PARTIALLY_SUPPORTED`, `UNSUPPORTED`, `CONFLICTING`), `uncertainty`, `provenance`. The text of an `UNSUPPORTED` or `CONFLICTING` claim is not returned: `text` is the placeholder "Removed: this claim is not supported by the evidence bundle.", and `uncertainty` gives the reason ([ClaimVerifier.scala](../modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimVerifier.scala) `kept`, [evaluation.md](evaluation.md#51-measured-facts)) |
| `links` | `evidence` and `explain` paths |
| `provenance` | source snapshot, rule version, run ID |

Example (AWS archive, [query.body](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T002614Z/query.body), one of two claims, shortened):

```json
{
  "queryId": "qry-1795307175731bab1cb29922e1fa2",
  "mode": "synchronous",
  "claims": [{
    "claimId": "claim-2",
    "text": "In 1996-2009, John W. Mullennix coauthored 1 publications with Steven E. Stern (2008-2008) [researcher IDs: ...].",
    "evidenceIds": ["ev-identity-resolution-dc54b493963fbd6e5f201cf508850bfc",
                    "ev-coauthor-edge-9888ff096966ea5d88acead4f45d5332"],
    "verificationStatus": "VERIFIED",
    "uncertainty": "Stored values of Spark run run-f0ef773361c316dad065439b2b9875f1 (snapshot snapshot-2026-11-20); ..."
  }],
  "links": {"evidence": "/v1/queries/qry-1795307175731bab1cb29922e1fa2/evidence",
            "explain": "/v1/explain/qry-1795307175731bab1cb29922e1fa2"},
  "window": {"startYear": 1996, "endYear": 2009}
}
```

### 202: a job

Returned for `mode: "asynchronous"`, and in deployed mode also for a synchronous query that is not answered within `operations.synchronousDeadlineMs` (15,000 ms by the Terraform default). The job keeps running. Poll it; do not resend.

Example (AWS archive, [query.body](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T001947Z/query.body), a synchronous query that was handed off):

```json
{"queryId": "qry-1795306791230615c0db863a68f4b", "mode": "asynchronous",
 "jobId": "job-1795306791230615c0db863a68f4b", "status": "RUNNING",
 "statusUrl": "/v1/jobs/job-1795306791230615c0db863a68f4b"}
```

In local mode there is no hand-off: a late synchronous query is 504 `WORKFLOW_TIMEOUT`.

Status codes: 200, 202, 400, 401, 403, 409, 413, 415, 422, 429, 500, 502, 503, 504.

### Idempotency

| Situation | Answer |
|---|---|
| no key | every request starts a new job |
| same key, same body, job succeeded | 200 with the stored answer and `Idempotency-Replayed: true` |
| same key, same body, synchronous job still running | 409 `REQUEST_IN_PROGRESS` |
| same key, same body, asynchronous job | 202 with the job's current state and `Idempotency-Replayed: true` |
| same key, same body, job failed, timed out or cancelled | the stored failure, `retryable: false`; send a new key |
| same key, different body | 409 `IDEMPOTENCY_CONFLICT` |
| key expired, record not yet purged | 409 `IDEMPOTENCY_KEY_EXPIRED` |

A key is scoped to the route and the caller and lives at most 24 h. Shown on AWS: the replay of the query above returned `idempotency-replayed: true` ([replay.headers](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T002614Z/replay.headers)). Shown offline: [QueryApiSpec](../modules/services/src/test/scala/org/scholarchain/services/QueryApiSpec.scala) and, after a hand-off, [DeployedCompositionSpec](../modules/services/src/test/scala/org/scholarchain/services/DeployedCompositionSpec.scala). Full rules: [rest-api.md section 7](rest-api.md#7-idempotency).

## 4. Jobs

`GET /v1/jobs/{jobId}` returns `jobId`, `queryId`, `state`, `stage`, `createdAt`, `updatedAt`, `startedAt`, `finishedAt`, `resultUrl` (only when `SUCCEEDED`) and `error` (`code`, `message`, or null).

States: `QUEUED`, `RUNNING`, then one terminal state: `SUCCEEDED`, `FAILED`, `TIMED_OUT` or `CANCELLED`. A job is readable for 24 h.

Example (AWS archive, [job.body](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T001947Z/job.body)):

```json
{"jobId": "job-1795306791230615c0db863a68f4b", "queryId": "qry-1795306791230615c0db863a68f4b",
 "state": "SUCCEEDED", "stage": "RESULT_STORE",
 "createdAt": "2026-11-22T00:19:51.230Z", "updatedAt": "2026-11-22T00:20:22.436490245Z",
 "startedAt": "2026-11-22T00:19:51.330457447Z", "finishedAt": "2026-11-22T00:20:22.436490245Z",
 "resultUrl": "/v1/jobs/job-1795306791230615c0db863a68f4b/result", "error": null}
```

`GET /v1/jobs/{jobId}/result` returns the same body as a 200 query answer. It is 409 `JOB_NOT_FINISHED` before the job ends, 409 `JOB_CANCELLED` for a cancelled job, and the stored error code for a failed or timed-out job. The archived [result.body](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T001947Z/result.body) is an example; its answer is an abstention.

Status codes: 200, 400, 401, 403, 404, 409, 500, 502, 503, 504.

## 5. Evidence

`GET /v1/evidence/{evidenceId}` returns one item: `evidenceId`, `evidenceType`, `workId`, `sourceDataset`, `sourceRecordId`, `snapshot`, `sourceUri`, `chunkId`, `graphPath`, `score`, `text`, `textS3Uri`, `provenance`. Types: `METRIC_RECORD`, `COAUTHOR_EDGE`, `GRAPH_PATH`, `PUBLICATION`, `COMMUNITY_RECORD`, `IDENTITY_RESOLUTION`, `TEXT_CHUNK`, `PROFILE_SUMMARY`.

Example (AWS archive, [evidence.body](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T002614Z/evidence.body), shortened):

```json
{"evidenceId": "ev-identity-resolution-dc54b493963fbd6e5f201cf508850bfc",
 "evidenceType": "IDENTITY_RESOLUTION", "snapshot": "snapshot-2026-11-20", "score": 1,
 "provenance": {"schemaVersion": "evidence-v1", "sourceDataset": "derived",
   "inputPath": "neptune:Researcher,AFFILIATED_WITH,COAUTHORED_WITH;dynamodb:researcher-resolution",
   "ruleVersion": "rag-evidence-builder/2+rag-evidence-fact-v4",
   "runId": "run-f0ef773361c316dad065439b2b9875f1",
   "textHash": "sha256:8055dd086dc2b4ce89fe4eee7f1fb3f9ef6fd4463fb52b5754c8fd74325d0f93"}}
```

In deployed mode a shared `EvidenceLookup` table lets any API task answer this route ([EvidenceLookups.scala](../modules/services/src/main/scala/org/scholarchain/services/app/EvidenceLookups.scala), [EvidenceAcrossTasksSpec](../modules/services/src/test/scala/org/scholarchain/services/EvidenceAcrossTasksSpec.scala)). Without the table only the task that built the answer can serve it.

`GET /v1/queries/{queryId}/evidence` returns the bundle: `bundleId`, `queryId`, `researcherIds`, `window`, `graphEvidence[]`, `semanticContext[]`, `identityConfidence`, `provenance`. Graph facts and semantic context stay in separate lists. It is 409 `JOB_NOT_FINISHED` while the query runs.

Example (AWS archive, Experiment E, first record with a bundle in [queries.jsonl](agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl); item lists omitted: 3 graph items, 0 semantic items):

```json
{"bundleId": "eb-bda93232179b90fc240415bd43a4d52c",
 "queryId": "qry-1795313110233c3d63367209f6431",
 "researcherIds": ["scid-v1:2e85b623dbde9b2163e23d2062d81bfa"],
 "window": {"startYear": 1996, "endYear": 2009},
 "identityConfidence": {"scid-v1:2e85b623dbde9b2163e23d2062d81bfa": 0.9}}
```

Status codes for both: 200, 400, 401, 403, 404, 409 (bundle only), 500, 502, 503, 504.

## 6. Graph

`GET /v1/graph/nodes/{nodeId}` takes a researcher or work ID, percent-encoded as one segment (`orcid%3A0000-0001-5024-6613`). It returns `nodeId`, `label`, `properties`, `runId` and `links`. Other node types are 422 `UNSUPPORTED_NODE_TYPE`.

Example (contract fixture [node-response.json](../modules/services/src/test/resources/contract/node-response.json)):

```json
{"nodeId": "orcid:0000-0001-5024-6613", "label": "Researcher",
 "properties": {"displayName": "Randal E. Bryant", "normalizedName": "randal e bryant",
   "identityConfidence": 0, "resolutionPolicyVersion": "researcher-identity-policy/2"},
 "runId": "run-9e35908d2405e70f02d7e11b7fb56137",
 "links": {"neighbors": "/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors"}}
```

`GET /v1/graph/nodes/{nodeId}/neighbors` (researchers only) is the one route with query parameters. Every other `/v1` route refuses them with 400 `INVALID_PARAMETER`; `/healthz`, `/readyz` and `/metrics` ignore them. A malformed query string is 400 on every route that is answered ([HttpHost.scala](../modules/services/src/main/scala/org/scholarchain/services/http/HttpHost.scala), code reading).

| Parameter | Values | Default |
|---|---|---|
| `direction` | `in`, `out`, `both` | `both` |
| `depth` | 1..3 | 1 |
| `limit` | 1..200 | 50 |
| `edgeTypes` | `COAUTHORED_WITH`, `AFFILIATED_WITH` (others: 422 `UNSUPPORTED_EDGE_TYPE`) | both |
| `window` | a configured window label, for example `1996-2009` | none |
| `cursor` | the `nextCursor` of the previous page | none |

**Pagination.** Items are sorted and `total` is the count before paging. `nextCursor` is null on the last page. A cursor is valid only for the same node and parameters; any other use is 400 `INVALID_CURSOR`. Paging is stateless: each page repeats the bounded walk. `truncated` is true when a bound (16 graph calls, 500 visited nodes) was hit.

Example (contract fixture [neighbors-response.json](../modules/services/src/test/resources/contract/neighbors-response.json), one of two items, shortened):

```json
{"nodeId": "orcid:0000-0001-5024-6613", "depth": 1, "limit": 2, "window": "1996-2009",
 "items": [{"nodeId": "orcid:0000-0001-6190-8707", "displayName": "Sanjit A. Seshia",
   "edge": {"type": "COAUTHORED_WITH", "edgeId": "coedge-v1:25bb4ef1464df5dd73cfac408856b82f",
     "jointPublicationCount": 1, "firstYear": 2003, "lastYear": 2003,
     "runIds": ["run-9e35908d2405e70f02d7e11b7fb56137"]}}],
 "total": 2, "nextCursor": null, "truncated": false, "bounds": {"maxDepth": 3, "maxLimit": 200}}
```

Status codes: 200, 400, 401, 403, 404, 422, 502, 503, 504. No archived AWS response of the two graph routes was found; they are shown by [GraphApiSpec](../modules/services/src/test/scala/org/scholarchain/services/GraphApiSpec.scala) and the fixtures.

## 7. Explain

`GET /v1/explain/{queryId}` returns the stored audit (`services-explain-v1`): the plan, retrieval modes, graph templates and calls, prompt IDs with sha256 (never prompt text), models and attempts, evidence IDs, score components, verification results, counters, stage latencies and versions. Model reasoning is neither stored nor returned. `cacheHits` is always 0, and a degraded semantic retrieval shows in the answer summary, not here ([rest-api.md section 10](rest-api.md#10-explain-and-audit-api)).

Example (contract fixture [explain-response.json](../modules/services/src/test/resources/contract/explain-response.json), shortened):

```json
{"schemaVersion": "services-explain-v1", "queryId": "qry-1794744000000d5fd419e24c69715",
 "workflowVersion": "rag-workflow/11", "retrievalModes": ["graph", "semantic"],
 "graphTemplates": ["coauthor-context/2", "coauthor-edges/1", "researcher-affiliations/1", "researchers-by-name/1"],
 "prompts": [{"id": "rag-planner-prompt-v2", "sha256": "sha256:8b75ea6a..."},
             {"id": "rag-synthesis-prompt-v8", "sha256": "sha256:8bb3f46c..."}]}
```

Status codes: 200, 400, 401, 403, 404, 409 `JOB_NOT_FINISHED`, 500, 502, 503, 504.

## 8. Operations

| Route | Answer |
|---|---|
| `/healthz` | `{"status":"UP"}` |
| `/readyz` | `READY` (200), `DEGRADED` (200, only optional checks fail), `NOT_READY` (503). Each check has `name`, `ok`, `required` |
| `/metrics` | Prometheus text 0.0.4; labels are route ID, status, dependency and table only, never IDs or user text |

`/readyz` example (AWS archive, [readyz.body](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T002614Z/readyz.body), three of eight checks):

```json
{"status": "READY", "checks": [{"name": "token-source", "ok": true, "required": true},
  {"name": "breaker-graph", "ok": true, "required": true},
  {"name": "breaker-model", "ok": true, "required": false}]}
```

`/metrics` example (asserted by [OperationsSpec](../modules/services/src/test/scala/org/scholarchain/services/OperationsSpec.scala)):

```text
scholarchain_http_requests_total{route="query.v1",status="200"} 1
scholarchain_store_items{table="QueryJob"} 1
```

## 9. Error model

Every error has exactly five fields. The message is fixed text, never exception text, a header value or a secret. A 503 `/readyz` answer is the exception: it carries `status`, `checks`, `traceId` and `requestId`.

Example (AWS archive, [query.body](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T000641Z/query.body), HTTP 504):

```json
{"error": "DOWNSTREAM_TIMEOUT",
 "message": "a downstream store did not answer in time; this Idempotency-Key is used up: retry with a new Idempotency-Key",
 "traceId": "trace-54f28b82efc99bc8a713b462b9364d85",
 "requestId": "req-9d351d466444275f098c4f0c7579b451", "retryable": true}
```

| Status | Codes (retryable codes marked with their `Retry-After` in seconds) |
|---|---|
| 400 | `MALFORMED_JSON`, `INVALID_FIELD`, `INVALID_PARAMETER`, `INVALID_ID`, `INVALID_IDEMPOTENCY_KEY`, `INVALID_CURSOR` |
| 401, 403 | `UNAUTHENTICATED`, `FORBIDDEN` |
| 404, 405 | `ROUTE_NOT_FOUND`, `QUERY_NOT_FOUND`, `JOB_NOT_FOUND`, `EVIDENCE_NOT_FOUND`, `NODE_NOT_FOUND`, `METHOD_NOT_ALLOWED` |
| 409 | `IDEMPOTENCY_CONFLICT`, `IDEMPOTENCY_KEY_EXPIRED`, `JOB_CANCELLED`, `REQUEST_IN_PROGRESS` (1), `JOB_NOT_FINISHED` (1) |
| 413, 415 | `PAYLOAD_TOO_LARGE`, `UNSUPPORTED_MEDIA_TYPE` |
| 422 | `UNSUPPORTED_CONSTRAINT`, `UNSUPPORTED_RETRIEVAL_PLAN`, `UNSUPPORTED_NODE_TYPE`, `UNSUPPORTED_EDGE_TYPE` |
| 429 | `QUEUE_FULL` (2) |
| 500, 502 | `INTERNAL_ERROR`, `MODEL_FAILURE`, `DOWNSTREAM_FAILURE` (2) |
| 503 | `SERVER_BUSY` (1), `NOT_READY` (5), `DOWNSTREAM_UNAVAILABLE` (5), `MODEL_TRANSIENT_FAILURE` (5), `AUTH_UNAVAILABLE` (30), `CAPACITY_EXCEEDED` (30) |
| 504 | `WORKFLOW_TIMEOUT` (2), `DOWNSTREAM_TIMEOUT` (2), `MODEL_TIMEOUT` (2) |

`retryable` can be false on a retryable code: a replayed failure or the final result of a failed job is never retryable with the same key.

## 10. Try it locally

```bash
scripts/test/smoke-local.sh
```

It starts the real services jar on a loopback port with a throw-away token and walks health, readiness, a query, evidence, a replay and the 401 path. It needs a built services jar (`--build` builds one with sbt). Replayed on 2026-11-24 with `--jar` on an existing local jar (sha256 `cfd491bf28d1833ba563b96b9c9ef55c218c10254feea5ab1537f470935bc7ed`, not rebuilt, so its source commit is not proven): "local smoke test passed against the real services process". The committed evidence of the same step, built from source, is `smoke-local PASSED` in [check-baseline-ad262f3.log](agent-runs/phase-17/verification/check-baseline-ad262f3.log).
