# Phase 10 human gate

<!-- DRAFT prepared by the orchestrator on 2026-11-15 for the human to copy to
     docs/agent-runs/phase-10/human-gate.md, edit in their own words, and complete.
     Every decision box is left unticked on purpose. Delete this comment when you copy it. -->

Reviewer: ______________________
Date: ______________________

## Decision
- [ ] ACCEPT WITH CONDITIONS. Local only: in-memory ports seeded from the frozen Phase 7 fixtures, no live AWS, the Secrets Manager token source a stub.
- [ ] ACCEPT.
- [ ] REJECT (state what must change).

## Scope reviewed
- services (`modules/services/**`, service-engineer): six REST services, 11 routes, on the JDK built-in HTTP server (`jdk.httpserver`); bearer-token auth compared in constant time; in-process bounded queue and worker pool with `QueryJob` and `IdempotencyKey` records; timeouts, read-only retries, circuit breakers; main-scope in-memory storage ports seeded from 17 fixture files copied from the Phase 7 sample run (sha256 pinned); contract examples under `src/test/resources/contract/`; `local/api-token.example` (placeholder only).
- core (`modules/core/**`, domain-engineer): optional `secrets.apiTokenSecretId` (Secrets Manager name or ARN, never a value).
- storage-api (`modules/storage-api/**`, storage-engineer): `QueryJob` (`query-job-v1`, IfVersion state machine) and `IdempotencyKey` (`idempotency-key-v1`, IfAbsent, TTL) table contracts.
- docs (documentation-engineer): `docs/rest-api.md` (new), `docs/storage.md` section 6.4, `docs/runtime-agents.md` (Phase 9 condition 4).
- No AWS call, no new library, no build or module-graph change, no Terraform, no change to rag, prompts, tests/**, datasets or the agent control plane.

## Gate evidence
- Full `sbt check` of record: `verification/p10-repair-04/sbt-check.log` (sha256 `925b3a8b…899a`), `SBT_CHECK_EXIT=0`, 3,813 tests, 0 failed, 1 skipped (pre-existing), services 118, "Recorded passing gate". The current services tree matches `verification/p10-repair-04/final-sha256.txt`.
- Mutation evidence: P10-WO-03 12, repair 01 22, repair 02 25, repair 03 20, repair 04 7; every mutation caught and restored by sha256.
- Code review round 5 (`reviews/round-05-p10-wo-05-code-reviewer.md`): APPROVE WITH CONDITIONS, no HIGH or MEDIUM. Rounds 1-4 in `reviews/`.
- Docs review round 2 (`reviews/docs-round-02-p10-wo-05-code-reviewer.md`): APPROVE WITH CONDITIONS, no HIGH or MEDIUM; its two LOW wording findings and note N1 fixed in docs pass 7 and checked by the orchestrator (no further review round).
- Docs replay (`docs/rest-api.md` section 20): `REPLAY-MATCH`, 314 lines, run independently by the orchestrator.
- Agent control plane: `validate-agent-files.sh --all` VALIDATION PASSED; no control-plane change.

## README gate items
| Gate item | My finding |
|---|---|
| Routes do not embed retrieval algorithms | [ ] met |
| Error responses include trace IDs | [ ] met (by design, a JDK-level connection close sends no response) |
| Health checks do not expose secrets | [ ] met |
| Request and response examples match contract tests | [ ] met |
| At least one end-to-end API test reaches an evidence-backed answer using bounded fixtures | [ ] met (`LifecycleSpec`) |
| Code review | [ ] Round 5 is APPROVE WITH CONDITIONS. I accept its conditions (below) and treat code review as passed for Phase 10. |

## Confirmations
- [ ] Phase 10 authorized in chat on 2026-11-15 ("start phase 10 follow work order in README"; no `human-gate-authorize.md`); I confirm it.
- [ ] My setup decisions D1-D4 in `run-status.md` are as I meant them: JDK httpserver; bearer token; queue + new KV tables; services-local fixtures.
- [ ] My review decisions in `run-status.md` are as I meant them: round 2 "No retry on timeout", "Say 'new key' up front", "Accept the sweep"; round 3 "Split by case", "Fix now, then re-review"; round 4 "Fix both now"; docs "fixing the wording first".
- [ ] Orchestrator routing choices I accept: physical table names for `QueryJob` and `IdempotencyKey` not added to `config-v1` in Phase 10; a failed job read outside a sync timeout keeps the same-key wording (outcome unknown).

## Conditions I accept (code review round 5, section 7)
1. [ ] R5-1 accepted as residual: after an unexpected worker exception (a JVM fatal error or a code defect outside the workflow try), a keyed sync request can get 409 REQUEST_IN_PROGRESS with "retry with the same Idempotency-Key"; the job later ends TIMED_OUT and a same-key retry then says "send a new Idempotency-Key". If ever fixed, it is round 5's fix (FAILED `INTERNAL_ERROR` plus the new-key wording), not the offered `case _: ExecutionException => true`.
2. [ ] Record only: R5-2, R5-3 (`syncWaitGraceMs` is a test seam, not a setting), R5-4, R4-3, R4-4, R4-6.
3. [ ] R3-7: the in-memory store's byte cap is an unmeasured estimate; a full store is not ready for up to 24 h; in-memory audit records are kept 24 h, not 30 days. A heap measurement (experiment-engineer) is required before deployment.
4. [ ] R3-2 deployment: main-port probe protection is a 64-connection threshold, not isolation. Before deployment infra-engineer sets `SCHOLARCHAIN_SERVICES_PROBE_PORT` and `SCHOLARCHAIN_SERVICES_PROBE_HOST`, points the health check at the probe port, and keeps it off the client security group.
5. [ ] Still open, carried forward:
   - 409 `IDEMPOTENCY_KEY_EXPIRED` lasts only until the expired key is purged;
   - `/metrics` requires a token (`metrics:read`);
   - one graph attempt of about 4.5 s; a healthy Neptune call over about 4.5 s counts as a failure;
   - the deployed Secrets Manager token source is a stub (deployed mode is `AUTH_UNAVAILABLE` and not ready);
   - round-1 finding 13: rag's `configDigest` changes for an unchanged config because of the new core key (record only);
   - the `jdk.httpserver` module in the Temurin 17 image is not yet checked in a container.

## Follow-ups (owner)
- Physical table names for `QueryJob` and `IdempotencyKey` in `DynamoDbConfig` (domain-engineer), then the config-backed table set (storage-engineer), then Terraform for both tables (infra-engineer), before live DynamoDB.
- A durable evidence index (storage-engineer, service-engineer).
- A Secrets Manager client: needs my approval record `human-gate-library-*.md`, then dependency-updater and build-engineer, then service-engineer.
- Probe port, probe host, health check and security group in the ECS task definition (infra-engineer).
- Heap measurement of the in-memory store (experiment-engineer).
- Optional (rag-engineer): a stage-progress callback, audit fields for indexes and filters, a bounded pool and `InterruptedException` handling in `BoundedGraph`.

## Process notes accepted
- [ ] The two failed `sbt check` runs in repair 02 (Spark `sparkDriver` BindException) are attributed to the host network change, as diagnosed by the orchestrator; the third run passed with no code or config change and no workaround.
- [ ] Guard false positives (read-only commands naming the test marker, "secret" or "credentials" in a command, a compound command naming `.claude/`) were recorded verbatim and not worked around; the marker was written only by the `sbt check` hook.
- [ ] Known gap 1A: documentation-engineer twice wrote a helper file through Bash into the orchestrator's session scratchpad (outside the repository and its territory), self-reported.
- [ ] Orchestrator error: a route count of 12 in `run-status.md`, corrected to 11.

## Manual changes made
- None. (Edit if you changed anything by hand.)

## Remaining risks
- Everything runs against in-memory fixtures; no live AWS, container, or load test evidence exists.
- The items under "Conditions I accept".

## Commit
- One commit, staged by path (the list in `drafts/gate-worksheet.md`, "Commit plan"), then I record the hash in `commit.txt`.
