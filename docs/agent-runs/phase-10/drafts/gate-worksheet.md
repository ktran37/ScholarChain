# Phase 10 gate worksheet (draft for the human)

Prepared by the orchestrator on 2026-11-15. This is a worksheet, not a gate record. Only you can write `docs/agent-runs/phase-10/human-gate.md` and `commit.txt`, and the guard blocks agents from both. Copy what you decide from here into `human-gate.md` in your own words.

## What was built

The Phase 10 REST microservices in `modules/services`, on the JDK built-in HTTP server (D1), with bearer-token auth (D2), an in-process bounded queue with job and idempotency records (D3), and main-scope in-memory storage ports seeded from the frozen Phase 7 sample fixtures (D4):

- 11 routes: `POST /v1/query`; `GET /v1/jobs/{jobId}`, `/v1/jobs/{jobId}/result`; `GET /v1/queries/{queryId}/evidence`; `GET /v1/evidence/{evidenceId}`; `GET /v1/graph/nodes/{nodeId}`, `/neighbors`; `GET /v1/explain/{queryId}`; `GET /healthz`, `/readyz` (open, GET and HEAD); `GET /metrics` (token, `metrics:read`).
- Contracts added for it: `modules/core` `secrets.apiTokenSecretId` (domain-engineer, P10-WO-01); `modules/storage-api` `QueryJob` and `IdempotencyKey` tables (storage-engineer, P10-WO-02).
- Docs: `docs/rest-api.md` (new), `docs/storage.md` section 6.4, `docs/runtime-agents.md` (Phase 9 condition 4, check AH).
- No AWS call, no new library, no build or module-graph change, no Terraform, no change to rag, prompts, tests/**, datasets or the agent control plane.

## Gate evidence

- **Full `sbt check` of record:** `verification/p10-repair-04/sbt-check.log` (sha256 `925b3a8b…899a`), `SBT_CHECK_EXIT=0`, 3,813 tests, 0 failed, 1 skipped (pre-existing), services 118, "Recorded passing gate". The current services tree matches `verification/p10-repair-04/final-sha256.txt` (orchestrator `shasum -c`, all OK).
- **Earlier gate logs:** P10-WO-01 3,677; P10-WO-02 3,695; P10-WO-03 3,752; repair 01 3,775; repair 02 3,795 (after two failed runs, see process notes); repair 03 3,808; all `SBT_CHECK_EXIT=0`.
- **Mutation evidence:** P10-WO-03 12; repair 01 22; repair 02 25; repair 03 20; repair 04 7. Every mutation caught and restored by sha256 (some on a rerun after a test fix, recorded).
- **Code review:** round 5 APPROVE WITH CONDITIONS, no HIGH or MEDIUM (`reviews/round-05-p10-wo-05-code-reviewer.md`); section 7 is the final list for you. Rounds 1-4 in `reviews/`.
- **Docs review:** round 1 REQUEST CHANGES (`reviews/docs-round-01-…`), fixed in docs pass 6; round 2 APPROVE WITH CONDITIONS, no HIGH or MEDIUM (`reviews/docs-round-02-p10-wo-05-code-reviewer.md`). Its two LOW wording findings and note N1 were fixed in docs pass 7 at your choice ("fixing the wording first"; `agent-reports/p10-wo-04-documentation-engineer-pass7-report.md`). The orchestrator checked each edit line by line and replayed section 20: `REPLAY-MATCH`. No further review round was run for these four wording edits; ask if you want one.
- **Docs replay:** `docs/rest-api.md` section 20, run independently by the orchestrator after pass 6 and again after pass 7: `REPLAY-MATCH`, 314 lines; no file changed by the replay.
- **Agent control plane:** `.claude/hooks/validate-agent-files.sh --all` VALIDATION PASSED; no control-plane change.

## README gate items

| Gate item | Status (code review round 5; docs review) |
|---|---|
| Routes do not embed retrieval algorithms | Holds: `api/Routes.scala` thin; `UnitSpec` source scan (no rag, port or template use; storage-api imports in `api/`, `http/` limited to three record types) |
| Error responses include trace IDs | Holds: every typed error body has `traceId` and `requestId`; HEAD answers carry `X-Trace-Id`. By design, a JDK-level close (front queue full; a probe-listener request with a body) sends no response |
| Health checks do not expose secrets | Holds: `/healthz`, `/readyz` expose check names and booleans only; store gauges are on the authenticated `/metrics` |
| Request and response examples match contract tests | Holds: 13 response examples compared byte for byte (pretty-printed form) by `ContractExamplesSpec`; the doc's examples equal the files (replay check A) |
| An end-to-end API test reaches an evidence-backed answer with bounded fixtures | Holds: `LifecycleSpec` "full query-to-evidence lifecycle" over real HTTP on an ephemeral port |

## Your decisions to confirm (recorded verbatim in `run-status.md`)

- Setup D1-D4: "JDK httpserver (Recommended)", "Bearer token (Recommended)", "Queue + new KV tables (Recommended)", "Services-local fixtures (Recommended)". Phase 10 authorized in chat: "start phase 10 follow work order in README".
- Round 2: "No retry on timeout (Recommended)"; "Say 'new key' up front (Recommended)"; "Accept the sweep (Recommended)".
- Round 3: "Split by case (Recommended)"; "Fix now, then re-review (Recommended)".
- Round 4: "Fix both now (Recommended)".
- Orchestrator routing choices you may override: physical table names for the two new tables not added in Phase 10 (in-memory store needs none); round-1 finding 4 default (later replaced by your round-2 decision); the failed-job-read wording kept as "same key" outside a timeout (outcome unknown).

## What you must accept or route (code review round 5, section 7)

1. **R5-1:** after an unexpected worker exception (a JVM fatal error or a code defect outside the workflow try), a keyed sync request can still get 409 with "retry with the same key". Reviewer recommends accepting as residual. If you route a fix, it must be round 5's (FAILED `INTERNAL_ERROR` plus "new key"), NOT the one-line change service-engineer offered (it would store a false TIMED_OUT).
2. Record-only: R5-2 (timeout path ignores a refused terminal write in a short window: one unnecessary rerun), R5-3 (`syncWaitGraceMs` is a public main-scope test seam), R5-4 (evidence note), R4-3, R4-4, R4-6.
3. **R3-7:** the in-memory store's byte cap is an unmeasured estimate; a full store is not ready for up to 24 h; in-memory audit records are kept 24 h instead of 30 days. A heap measurement (experiment-engineer) before deployment.
4. **R3-2, deployment:** main-port probe protection is a 64-connection threshold, not isolation. Before deployment infra-engineer sets `SCHOLARCHAIN_SERVICES_PROBE_PORT` and `_PROBE_HOST`, points the health check at the probe port, and keeps it off the client security group.
5. Still open from rounds 1-3:
   - 409 `IDEMPOTENCY_KEY_EXPIRED` lasts only until the key is purged (your "Accept the sweep");
   - `/metrics` requires a token;
   - one graph attempt of about 4.5 s, so a healthy Neptune call over about 4.5 s counts as a failure;
   - the deployed Secrets Manager token source is a stub: deployed mode is always `AUTH_UNAVAILABLE` and not ready;
   - follow-ups: physical table names in `DynamoDbConfig` (domain-engineer, storage-engineer), a durable evidence index, an approval record for a Secrets Manager SDK (then dependency-updater, build-engineer), Terraform for the two tables (infra-engineer);
   - round-1 finding 13: rag's `configDigest` changes for an unchanged config because of the new core key (record only);
   - the container check of `jdk.httpserver` in the Temurin image has not been run.

## Process notes for the record

- **Two failed `sbt check` runs (repair 02)** from a Spark `sparkDriver` BindException during a host network change; the third run passed with no code or config change and no `SPARK_LOCAL_IP` workaround. Both logs kept. The cause is the orchestrator's diagnosis from read-only commands (hostname resolved to a stale IPv6 address). You are asked to accept that attribution.
- **Guard false positives:** read-only commands naming the test-marker path, words such as "secret" or "credentials" in a command, and a compound command naming `.claude/` were blocked; each was recorded verbatim; none was reworded to bypass a rule; the marker was never written by an agent or the orchestrator. Any guard change is `factory-engineer`'s.
- **Known gap 1A events:** documentation-engineer wrote two helper files through Bash into the orchestrator's session scratchpad (outside the repository and outside its territory), self-reported; left in place. From pass 5 it used only the Edit tool.
- **Orchestrator error:** a route count of 12 in `run-status.md`, corrected to 11 (found by P10-WO-04).
- **Leftover processes:** four `tail -f` processes from Phase 9 still follow a Phase 9 log; harmless; not touched. Stop them if you wish.

## Commit plan (after you write `human-gate.md`)

ONE commit, staged BY PATH (never `git add -A`):
- `modules/core/src/main/scala/org/scholarchain/core/config/{ConfigModel,ConfigSchema,ConfigValidator}.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/{ConfigFixtures,ConfigResolverSpec,ConfigSchemaSpec,StorageLoadConfigSpec,ApiTokenReferenceSpec}.scala`
- `modules/storage-api/src/main/scala/org/scholarchain/storage/api/KeyValueStore.scala`, `.../schema/{Tables,QueryJobs,IdempotencyKeys,RuntimeFields}.scala`, `modules/storage-api/src/test/scala/org/scholarchain/storage/api/QueryRuntimeTablesSpec.scala`
- `modules/services/local/`, `modules/services/src/main/resources/`, `modules/services/src/main/scala/org/`, `modules/services/src/test/resources/`, `modules/services/src/test/scala/org/`
- `docs/rest-api.md`, `docs/storage.md`, `docs/runtime-agents.md`
- `docs/agent-runs/phase-10/` (with your `human-gate.md`)

Then the human records the hash in `commit.txt` (a second commit, as in Phase 9).
