# Work order P13B-B5-REPAIR-02: descriptor fallback, planner/adjudication budgets note (rag-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Sources: `reviews/part-b-round-06-repairs-code-reviewer.md` (P13B-R6-03, R6-04, R6-08) and `reviews/part-b-round-07-b6-code-reviewer.md` (R6-03 rag part still open). All limits and host rules of `work-orders/P13B-B5-rag-engineer.md` apply ($0, no external call, territory `modules/rag/**` and `prompts/**`, one plain Bash command per call with no `cd ... &&`, sbt in the foreground one at a time, never `dangerouslyDisableSandbox`, no Bash command containing "secret", "credentials" or ".key").

## Changes

1. **R6-03 (rag part).** In `CollaborationWorkflow` (or wherever the audit and run ID are chosen): when the model's `modelId` is not `LocalLanguageModel.ModelId` and `clientDescriptor` is `None`, record `ClientDescriptor.Invalid` (audit v2, the invalid descriptor in the run ID) instead of silently writing a v1 audit with a local-style run ID. Local behaviour and the services golden files must stay byte-identical. Test with a wrapper that drops the descriptor; show it fails before the change (use only API that exists before the change, so the fail-before can run).
2. **R6-04 (documentation; the human decides any value change).** In the models page (a new version if text changes values), state the planner budget (1000) and adjudication budget (2048) next to the deployed cap (16000 on services and entity-resolution, pending the gate) and the risk that adaptive thinking counts against `max_tokens`, so these two calls may end `TRUNCATED` live; list them as Phase 14 smoke-test checks. Do not change the budgets.
3. **R6-08 (INFO):** document in the models page that the Bedrock client does not yet apply the timeout-retry limit and `reattempt` marks, and that this must be added before Bedrock is enabled.
4. **Deployed job deadline (human decision 2026-11-18):** the services deployed async job deadline is now `min(600 s, max(4 × sync, 3 × requestTimeoutMs))` (360 s at 120 s; service-engineer, P13B-B6-REPAIR-01). Update the models page's per-call and per-query bound statements to match.

## Verification and report

`sbt -batch rag/test`, `sbt -batch services/test` (goldens unchanged), then one `sbt -batch check`. Report contract (STATUS ... NEXT GATE), FIXED / NOT FIXED, the fail-before output, real counts and exit codes.
