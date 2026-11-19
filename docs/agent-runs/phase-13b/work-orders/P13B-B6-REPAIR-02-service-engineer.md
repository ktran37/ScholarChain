# Work order P13B-B6-REPAIR-02: ER per-call timeout from the model budget (service-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `reviews/part-b-round-10-repairs-code-reviewer.md` P13B-R10-01 (MEDIUM) and P13B-R10-04 (INFO). All limits and host rules of `work-orders/P13B-B6-service-engineer.md` apply: $0, no AWS, Anthropic or Voyage call, synthetic data only, one sbt at a time (you are the only sbt user).

**Human decision (chat, 2026-11-18, AskUserQuestion), verbatim answer:** "Derive from model budget (Recommended)". The option it answered: service-engineer derives the ER per-call timeout from the model budget (about `requestTimeoutMs × 3` plus backoff, within `--max-seconds`), with a test, so that billed calls are not abandoned and stay in the cost log.

## Changes

1. **R10-01.** In `EntityResolutionJob` (deployed `entity-resolution` family), stop using the policy's 10000 ms `timeoutMillis` for live adjudication. Instead, derive it from the model client budget, adapter-derived like R7-07 (`services-er-adjudicator/2`):
   - at least `requestTimeoutMs × (1 + maxRetries)` plus the client's worst-case backoff, so one counted call's whole HTTP chain fits;
   - and within the job's `--max-seconds` bound (refuse to start, with a clear exit code and no model call, if the bound cannot fit one call; say which exit code).
   - Record the derived value and the rule version in the ER run manifest and provenance (bump the adapter rule version). The local/test-double path and the ER module's own policy files stay unchanged (the policy files belong to entity-resolution-engineer; do not edit them; if the clean fix needs an ER API change, stop and return `BLOCKED-ON OWNER: entity-resolution-engineer` with the exact API).
   - Make sure a model call that finishes is logged before the job's `GatedLog` closes (no billed call dropped from the cost log on the normal path). Say what still happens on an abandoned call at the derived bound.
   - Tests (synthetic, local stub): the derived timeout equals the formula for the deployed 120000 ms / maxRetries; a stub that answers after more than 10 s but within the derived bound is adjudicated (not `LLM_TIMEOUT`) and its `model_call` record is logged; a `--max-seconds` too small for one call is refused before any call. Show fail-before for the slow-stub test.
2. **R10-04.** `EntityResolutionJob.scala:196`: record `llmClient` as `invalid` (not `none`) for a non-local model ID with no descriptor, matching rag's `ClientDescriptor.Invalid`. Test it.

## Verification and report

`sbt -batch services/test` while iterating, then one `sbt -batch check` at the end (about 24 minutes; if the harness moves it to the background, wait for it). Report contract (STATUS ... NEXT GATE), real totals, completion time, exit code, and the full check log path. State the derived timeout value for the deployed settings (16000 tokens, 120000 ms) and the resulting worst-case requests and output tokens for a 100-call run, for the gate record and for rag-engineer's models page.
