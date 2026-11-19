# P14-WO-03 (service-engineer): follow-ups from P14-WO-02 (planner prompt v2)

Owner: service-engineer. Paths: `modules/services/**` only.

## Context

P14-WO-02 (rag-engineer, report `docs/agent-runs/phase-14/agent-reports/p14-wo-02-rag-engineer-report.md`; uncommitted working tree) moved the planner to `rag-planner-prompt-v2` and added `org.scholarchain.rag.runtime.ModelFailureLog` (schema `rag-model-failure-log-v1`, safe violation codes and fixed words only). `sbt -batch check` now fails only in services: `ContractExamplesSpec` (`explain-response.json` pins the v1 planner prompt). The live 502 `MODEL_FAILURE` (Phase 14 smoke test) could not be diagnosed because no log line names the violation codes of a failed structured call.

## Do

1. `modules/services/src/test/resources/contract/explain-response.json`: replace `"rag-planner-prompt-v1"` with `"rag-planner-prompt-v2"` in `promptVersion`, `prompts[0].id` and `models[0].promptId`; set `prompts[0].sha256` to `"sha256:8b75ea6ac5d06e9df16a13f6c2e49df7c7e87efbce5d0b283a1ce3a901f2e357"`; change `"inputTokens": 5015` to `5265`. Verify each value against the code (`Prompts.Planner`, the local workflow's token estimate) rather than trusting these numbers.
2. In the query job run (`modules/services/.../app/QueryService.scala`, around the `case Right(o) => QueryService.classify(...)` of the run, about line 795): when `o.modelFailure.isDefined`, write `org.scholarchain.rag.runtime.ModelFailureLog.line(o)` (when it returns Some) to the service's JSON log sink, the same sink as the `model_call` lines. Thread a LogSink into QueryService (constructor or QueryRuntime) the way the composition already passes sinks. Cover both the synchronous and the handed-off (202) paths if they differ.
3. Add a services test: a query whose model fails with `MODEL_INVALID_OUTPUT` (stub model returning malformed plans) yields HTTP 502 `MODEL_FAILURE` and exactly one `rag-model-failure-log-v1` line on the sink, containing the violation codes and no model text, question or prompt. Show it failing before item 2.
4. Run `sbt -batch services/test`, then `sbt -batch check` in the foreground (one sbt at a time; check `pgrep -f sbt-launch` first), with real output. `sbt check` must be green.

## Do not

- No change outside `modules/services/**`; no change to the rag module or prompts; no AWS, model or network call; no credentials.
- Do not log model text, the question, prompts or token values.

## Report

The structured contract (STATUS ... NEXT GATE).
