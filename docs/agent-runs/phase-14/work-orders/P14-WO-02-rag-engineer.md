# P14-WO-02 (rag-engineer): the live planner rejects every real Claude plan

Owner: rag-engineer. Paths: `modules/rag/**` and `prompts/**`. No other path; anything needed elsewhere (for example a log line in `modules/services/**`) is reported as `BLOCKED-ON OWNER: service-engineer` with the exact change.

## Evidence (live, Phase 14, image `0f7a9e8`)

`scripts/smoke-test.sh --env course --question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --year-from 1996 --year-to 2009 --no-topic` (2026-11-19T08:03:43Z) got HTTP 502 `MODEL_FAILURE`: "the language model gave no usable output (MODEL_INVALID_OUTPUT); this Idempotency-Key is used up". The services log shows three `model_call` lines, provider `anthropic`, modelId `claude-haiku-5-5`, task `PLAN_QUERY`, each `outcome OK`, `httpStatus 200`, `stopReason end_turn`, output tokens 294, 297, 407. So the model replied normally three times and `StructuredCall.run` (`modules/rag/.../llm/LanguageModel.scala` ~427-560) marked each reply MALFORMED via `QueryPlanner.decode` (`modules/rag/.../runtime/QueryPlanner.scala:126-135`: `Contracts.parse[PlanDraft]`, then `PlanDraft.violations`, lines 45-86), then failed with `MODEL_INVALID_OUTPUT`. The request carries `output_config.format = {"type":"json_schema","schema": <rag-plan-output-v1>}` (`clients/AnthropicLanguageModel.scala:29, 94`); the schema is `prompts/schemas/rag-plan-output-v1.schema.json` (all 9 fields required, `additionalProperties: false`, `yearFrom`/`yearTo`/`rankingMetric`/`limit` typed `[..., "null"]`). The violation codes are recorded in the attempt records but nothing logs them for a failed query, so the live failure cannot name the broken rule. Offline tests used the local deterministic model, whose outputs always decode; this is the first real-model pass. The same planner path also serves the default smoke question. Details: `docs/agent-runs/phase-14/run-status.md`, "P14-WO-01 applied, sample loaded, smoke query 502".

## Do

1. Find the mismatch between what the JSON schema (as sent to Anthropic) admits and what `Contracts.parse[PlanDraft]` plus `PlanDraft.violations` accept. Candidates to check first, by code and by test: how `null` and absent values decode into `Option[Int]` / `Option[String]` (pickler Option encoding); enum handling for `rankingMetric` with `null`; whether `Contracts.parse` refuses something the schema allows (key order, integer as number, empty strings); and any `violations` rule a valid plan for the two smoke questions breaks (researcher names with periods such as "Randal E. Bryant", years, `limit`, `rankingMetric` with `RESEARCHER_RANKING`). Also check the Anthropic structured-output schema constraints the client relies on, from the repo's own docs (`prompts/models/models-v4.md` and the client scaladoc); no network.
2. Add a conformance test that fails before the fix: plan replies that are valid under `rag-plan-output-v1` (including all-null optional fields, empty arrays, and realistic plans for both smoke questions: the coauthors question and "Who are the most collaborative researchers in distributed systems?") must decode and pass `violations`. Prefer validating each fixture against the schema file itself in the test, so schema and decoder cannot drift again. Show the fail-before output. Apply the same check to the other structured outputs that use a JSON schema with the live client (synthesis/verification and the entity-resolution adjudication response) and report any other mismatch; fix only confirmed ones in your paths.
3. Fix the confirmed mismatch (decoder, rule or schema; keep the plan contract's safety rules: no free text to stores, unknown keys refused).
4. Make a failed structured call diagnosable: the violation codes of each attempt (the safe `ViolationCodes` vocabulary only, never model text) must reach the service log for a failed query. If that needs a services change, report it as `BLOCKED-ON OWNER: service-engineer` with the exact change, and do the rag side.
5. Run `sbt -batch rag/test` in the foreground, then `sbt -batch check` (one sbt at a time; nothing else is running sbt), with real output in the report.

## Do not

- No live model, AWS or network call; no credentials. No change outside `modules/rag/**` and `prompts/**`. Do not weaken the planner's allowlists (operations, metrics) or let model text reach a store or a log.
- Do not change prompt or schema versions silently: if a prompt or schema file changes, bump its id/version and pinned hashes the way the repo does (`PromptFilesSpec`, the models page) and say so.

## Report

The structured contract (STATUS ... NEXT GATE), with the root cause stated as proven (by test) or inferred.
