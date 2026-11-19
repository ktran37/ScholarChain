# P14-WO-03 service-engineer report (final message, saved by the orchestrator; condensed excerpt, the full text is in the session transcript)

STATUS: DONE. OWNER: service-engineer. WORK ORDER: P14-WO-03.

FILES CREATED: `modules/services/src/test/scala/org/scholarchain/services/P14Wo03Spec.scala` (5 tests).
FILES MODIFIED: `modules/services/src/test/resources/contract/explain-response.json` (planner prompt v1 → v2 in `promptVersion`, `prompts[0].id`, `models[0].promptId`; `prompts[0].sha256` → `sha256:8b75ea6a…e357`; `counters.inputTokens` 5015 → 5265; each value derived from the code: v2 prompt block hash, `(utf8Bytes + 3) / 4` token estimate, 2473 vs 1474 bytes = +250); `app/QueryService.scala` (constructor `log: LogSink = LogSink.stderr`; `QueryService.logModelFailure(o, log)` writes `ModelFailureLog.line(o)` only when `o.modelFailure.isDefined`, swallows sink exceptions, called in `execute` before `classify`/`settle`, so it covers the synchronous, asynchronous and handed-off 202 paths); `ServiceComposition.scala` (passes `in.log`, the same sink as the `http_request` lines; the deployed composition already passes its process log).

TEST RESULTS: fail-before `services/testOnly P14Wo03Spec`: "Failed: Total 5, Failed 4, Errors 0, Passed 1" (no failure line on the sink; the throwing-sink test 0 offers). `sbt -batch services/test`: "Passed: Total 220, Failed 0". `sbt -batch check` exit 0, 1409 s: 977, 69, 814 (1 skipped), 101, 299, 415 (rag), 220 (services), 323, 1317, meta-build 127; 0 `[error]`; "Recorded passing gate".

Tests check: exactly one `rag-model-failure-log-v1` line per failed query (`event model_failure`, stage `planner`, task `PLAN_QUERY`, the v2 prompt id, attempts 1-3 MALFORMED with codes such as `?.?: MALFORMED_JSON`, `limit: MISSING_FIELD`), on sync 502, async 202 → FAILED and handed-off 202 → FAILED (queryId matches); none of the question, model text or prompt text in the line; no line for an answered query or an evidence abstention; a throwing sink still yields 502 and `/readyz` 200.

ASSUMPTIONS: a late failure line after a watchdog TIMED_OUT is still written; `LogSink.stderr` default kept for direct construction in `JobLifecycleSpec`; a thrown workflow (`INTERNAL_ERROR`) carries no outcome, so no line.
RISKS: not verified live (needs a new image); synthesis gap S1 not addressed (rag-engineer).
BLOCKED-ON OWNER: none. NEXT GATE: code-reviewer, the human's gate.
