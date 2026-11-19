# Work order P13B-B6-ER-01: wire the ER adjudication job to the production firewall (service-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Basis: the human's chat decision of 2026-11-18 to make the `entity-resolution` family runnable in Part B; `agent-reports/p13b-er1-entity-resolution-engineer-report.md` (API and BLOCKED-ON OWNER service-engineer, steps 1-5). All limits and host rules of `work-orders/P13B-B6-service-engineer.md` apply ($0, no external call, territory `modules/services/**`, one plain Bash command per call with no `cd ... &&`, sbt in the foreground one at a time, never `dangerouslyDisableSandbox`, no Bash command containing "secret", "credentials" or ".key"). **Firewall (condition 3):** never read the split manifest, the label files or any HELD_OUT pair; tests use `AdjudicationFirewall.synthetic` and synthetic pairs only.

## Changes

1. In `EntityResolutionFamily`: `AdjudicationFirewall.load()` (exit 6 REFUSED on `Left`, before any client is built or input read); build `BoundedAdjudicator.firewalled(adapter.config(ResolveEntry.adjudicationConfig(...)), adapter, cache, firewall)` over the B5 `LanguageModel` (keeping the R5-02 provenance and model-ID check); read the inputs from `curated/hadoop/...` (or the path the loader family uses; state it) through `ObjectStore`; run `ResolveEntry.runInMemory(..., llmPolicyOverride = true)`; upload `InMemoryRun.files` to `curated/entity-resolution/<snapshot>/<run>/` through `ObjectStore` with the existing conditional-put semantics; remove the FirewallUnavailable refusal; keep the R7-03 provider check, the R7-04 provenance and counters (add firewall counts: pairs skipped HELD_OUT_FIREWALL), `--max-pairs` bounding the number of adjudications, and `--max-seconds`.
2. Whole-run policy: follow ER1's assumption 2 (a HELD_OUT pair is skipped for adjudication, recorded, stays UNRESOLVED; the run continues). Do not call `admit` to fail the whole run unless a pair ID set is given explicitly; state it. This is a gate item for the human.
3. Tests (synthetic only): a run on a synthetic queue writes the expected files to the stub S3; a synthetic HELD_OUT pair makes 0 provider calls and is counted; a missing or tampered firewall makes exit 6 with nothing built; `--max-pairs` is respected; the summary carries provenance and counts; IAM actions used (S3 Get/Put/List, Secrets Manager for the Anthropic key) are listed.
4. Update the B6 argument/IAM/log-group facts in your report for infra-engineer (no change expected to the argument list).

## Verification and report

`sbt -batch services/test`, then one `sbt -batch check`. Report contract (STATUS ... NEXT GATE), real counts and exit codes.
