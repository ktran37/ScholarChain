# P10-WO-04 documentation-engineer report (draft pass, before repair 01)

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed. This pass describes the P10-WO-03 tree; repair 01 (service-engineer) was routed while it ran, so a follow-up docs pass is needed.

STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P10-WO-04. REST API docs for the Phase 10 services from recorded evidence, every claim checked against code and logs; `docs/runtime-agents.md` section 20 check AH (wording only, Phase 9 gate condition 4); docs that Phase 10 made stale. Prose only; no code, no sbt, no README work-order text.

FILES CREATED:
- `docs/rest-api.md` (1,353 lines, 20 sections): routes and scopes, errors, authentication, idempotency and job lifecycle; evidence, explain, graph exploration, health/readiness/metrics, timeout/retry/breaker/queue policy; fixtures and provenance, dependency graph, test and mutation counts, contract examples, limits, report-versus-code differences; a replayable read-only check block (checks A to M). 13 response examples verbatim; `query-response-sync.json` and `explain-response.json` linked only.

FILES MODIFIED:
- `docs/runtime-agents.md` (wording only): check AH expected `human-gate` count `# 0` → `# 1`, heading reworded; three "does not exist yet" sentences reworded (status bullet, section 18, section 20 intro); a dated P10-WO-04 replay note after the section 20 comparison command.
- `docs/storage.md`: section 6.3 TTL sentence now also names QueryJob and IdempotencyKey; new section 6.4 "Query runtime tables (Phase 10, P10-WO-02)"; five link definitions.
- Scratch files only, in the session scratchpad (not deliverables).

COMMANDS RUN (read-only except the doc edits): `ls`, `find`, `cat`, `sed -n`, `grep`, `wc`, `od`, `stat` (exit 0; one `grep -vc` exit 1 on 0 matches, expected); `shasum -a 256 -c SHA256SUMS` in the three p10 verification dirs (4/4, 3/3, 46/46 OK) and fixture sha256 in SOURCE.txt (17/17 OK); `cmp` of the 13 verification example copies against the test resources (all equal); `git status --porcelain`, `git diff --stat`, `git log`; `python3 -I -c` JSON key summary (exit 0); `python3 -I` heredoc edits of `docs/rest-api.md` (one exit 0, one exit 1 AssertionError with nothing written, then done with Edit); runtime-agents.md section 20 replay exit 1 before and after (VALIDATION); rest-api.md section 20 replay exit 1 first (two non-portable commands, fixed), then exit 0 `REPLAY-MATCH` twice; link check loop exit 0.

TEST RESULTS: not run (no sbt by work order). Checked against logs: P10-WO-03 `sbt-check.log` `SBT_CHECK_EXIT=0` (line 2319), 0 `[error]`, `Total time: 904 s`, totals 3,752 (3,751 passed, 1 skipped); services 57 = QueryApiSpec 11, ResilienceSpec 10, PortsSpec 8, UnitSpec 8, AuthSpec 7, GraphApiSpec 5, OperationsSpec 4, ContractExamplesSpec 2, LifecycleSpec 2 (source `test(` counts agree). P10-WO-01 3,677; P10-WO-02 3,695; both exit 0. ApiTokenReferenceSpec 19, QueryRuntimeTablesSpec 18. Mutation summary 12 rows, all `exit=1`, RESTORED.

VALIDATION RESULTS:
- Link check: rest-api.md 48 unique local targets, storage.md 75, runtime-agents.md 226; 0 missing; no undefined reference labels.
- rest-api.md replay prints `REPLAY-MATCH`: A examples equal contract files; B verification copies equal test resources; C test totals and per-spec counts; D SHA256SUMS; E route table; F error codes, statuses, retryable flags; G policy values; H fixture sha256, 17 files, 2,324,852 bytes; I placeholder line; J mutation rows; K no Phase 10 source newer than the gate log; L Phase 9 human-gate exists; M `build.sbt` unchanged and no non-`storage.api` import in services.
- runtime-agents.md replay: AH now matches; U (HEAD `bffc9b8`, 1 commit now touches GraphTemplates.scala), V (19 changed Phase 10 paths), Y (new `orchestrator-spot-check` dir), AB (32 services Scala files) differ from events after Phase 9 pass 9; their comments left as the Phase 9 state and recorded in a dated table, so the block no longer prints REPLAY-MATCH and the doc says so.
- Every route, scope, status code, retryable flag, Retry-After value, default, bound, TTL, fixture counter and test count in rest-api.md checked against code or logs.

ASSUMPTIONS: (1) "byte for byte" stated precisely: response re-serialized with two-space indentation, compared with the file minus its trailing line end, explain latency fields normalized (TestKit `pretty`/`example`), not raw wire bytes; (2) checks U, V, Y, AB expectations unchanged (condition 4 asks only for AH); (3) no local-run shell command given as runnable; env variables and `api-token.example` steps described, marked not replayed; (4) a short storage.md subsection fixes the stale TTL sentence; no architecture, service-limits or threat-model doc exists.

RISKS: no hook or permission block hit. Check K compares against `modules/services/target/p10-wo-03/sbt-check.log`; a repair changes sources, so K, C and E may change. The runtime-agents.md section 20 block no longer replays clean.

MANUAL ACTION REQUIRED: none for this work order; open human decisions listed in rest-api.md section 18 (takeover of expired keys; 409 `IDEMPOTENCY_KEY_EXPIRED`; authenticated `/metrics`).

BLOCKED-ON OWNER: none. Discrepancies for routing: orchestrator ("12 routes"); service-engineer (UnitSpec title; evidence owner scoping, a human design decision).

BLOCKED-ON EVIDENCE: local start procedure not replayed (needs sbt or a built jar; no run of `Main` recorded); no container smoke test, load test, or live AWS evidence.

DISCREPANCIES (also in rest-api.md section 19):
1. Route count: run-status says "12 routes"; `Routes.all` and UnitSpec have 11 (8 under `/v1`, plus `/healthz`, `/readyz`, `/metrics`).
2. "Byte for byte" holds only for the pretty-printed form with trailing line end stripped.
3. Explorer timeout: "2× queryTimeout" holds through `ServiceSettings.from` (`max(1000, 2×queryTimeoutMs)`, 10,000 ms locally); the case-class default `explorerTimeoutMs` is 3,000 ms.
4. With `SERVICES_WRITE_EXAMPLES=1` ContractExamplesSpec writes and compares nothing; the gate run did not take that branch, shown only by file times (examples last written 10:16:42, gate's first task finished 10:21:32).
5. UnitSpec title says api and http import "no rag, storage or port code", but the forbidden list has no `org.scholarchain.storage` entry and `api/Views.scala` imports storage-api record types (`GraphValue`, `JobState`, `QueryJobRecord`).
6. `GET /v1/evidence/{evidenceId}` and the graph routes have no owner check; no test covers a second caller there.

NEXT GATE: docs review by `code-reviewer` through the orchestrator, then the human gate.

## Orchestrator notes (2026-11-15)

- Discrepancy 1 is the orchestrator's error: the count is 11; `run-status.md` corrected.
- Discrepancies 4 and 6 equal review round 1 findings 11 and 9, already in repair 01. Discrepancy 5 forwarded to repair 01.
- A follow-up docs pass is needed after repair 01 (checks C, E, K and the content of the changed findings).
