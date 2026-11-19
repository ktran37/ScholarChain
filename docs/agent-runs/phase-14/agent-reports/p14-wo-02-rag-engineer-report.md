# P14-WO-02 rag-engineer report (final message, saved by the orchestrator; condensed excerpt, the full text is in the session transcript)

STATUS: PARTIAL. OWNER: rag-engineer. WORK ORDER: P14-WO-02.

ROOT CAUSE (inferred; proven parts marked):
1. The work order's premise is wrong (code reading): the deployed request carries no `output_config.format`. `DeployedComposition.scala:199` builds `ModelClients.deployed` with default `ModelClientOptions` (`structuredOutputs = false`); `AnthropicLanguageModel.body` adds the json_schema only when true. Unchanged between image `0f7a9e8` and HEAD. The live model saw only the system prompt's description of `rag-plan-output-v1`.
2. Proven by test: the v1 planner prompt never names `limit` and never states that all nine keys are required and no other key allowed; a v1-following reply without `limit` is refused (`limit: MISSING_FIELD`), and one echoing an input key such as `schemaVersion` is refused (`MALFORMED_JSON`), with a repair hint that cannot name the key: consistent with three refusals in a row.
3. Proven by test: schema-valid plans for both smoke questions decode before and after the fix (nulls, empty arrays, key order, pretty-print, `1996.0`, "Randal E. Bryant").
4. Proven, probably not the live cause: `PlanDraft.violations` refused `limit` above `maxRankingResults` (20) though the schema allows 100. Fixed.
5. Not proven: which rule the three live replies broke.

CHANGES: planner prompt `rag-planner-prompt-v2` (`prompts/planner/query-plan-v2.md`: v1 plus rule 9 stating the whole format; v1 kept and pinned); `limit` accepted up to `RagLimits.HardMaxRankingResults` (100, lowered later by `QueryPlanner.build`); new `ModelFailureLog` (`rag-model-failure-log-v1`, safe codes and fixed words only); no output schema version changed.

OTHER STRUCTURED OUTPUTS: synthesis schema and decoder agree, but KNOWN GAP S1 (not fixed): `rag-synthesis-prompt-v7` never names `researcherId`, `otherResearcherId`, `yearRange`, `workId`; with no schema sent, a real model must guess them, so synthesis is the likely next live failure; a v8 prompt changes pins owned by test-engineer and service-engineer and needs its own work order. ER adjudication prompt names every key. Live structured-output keyword support is unverified; `structuredOutputs` not turned on.

TEST RESULTS: fail-before 4 of 11 (`conformance-before.log`); after, `sbt -batch rag/test` Passed 415, Failed 0. Final `sbt -batch check` (1448 s): every module passed except services: `ContractExamplesSpec` 1 failure (`explain-response.json` pins the planner prompt id/sha and `inputTokens` 5015 → 5265). So `sbt check` does not pass yet.

BLOCKED-ON OWNER: service-engineer: (a) update `modules/services/src/test/resources/contract/explain-response.json` (prompt id v1 → v2 in three places, sha256 `sha256:8b75ea6a…e357`, inputTokens 5015 → 5265); (b) in QueryService's job run, write `ModelFailureLog.line(o)` to the service LogSink when `o.modelFailure` is set, with a services test. Follow-ups: documentation-engineer (v1 mentions in docs), a synthesis prompt v8 work order (gap S1).

BLOCKED-ON EVIDENCE: green `sbt check` (needs (a)); live confirmation of the root cause (needs (b) or the stored audit).
