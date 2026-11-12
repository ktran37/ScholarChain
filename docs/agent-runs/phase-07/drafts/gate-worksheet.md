# Phase 7 gate worksheet (orchestrator draft; NOT a gate record)

This is a checklist to help the human write `docs/agent-runs/phase-07/human-gate.md`. Agents cannot write that file. Format follows `docs/agent-runs/phase-06/human-gate.md`.

## Evidence to look at

- `orchestrator-summary.md` (what was built, final gate evidence, decisions, review history, gate table, items)
- `verification/p7-wo-06b/sbt-check.log` (final combined-tree `sbt check`, SBT_CHECK_EXIT=0)
- `reviews/round-15-p7-wo-06b-code-reviewer.md` (final APPROVE and the README gate table)
- `run-status.md` (your 11 decisions in your own words)
- `work-orders/p7-wo-05-storage-engineer.md` ("Conditions before Part B and any live load")
- `docs/storage.md` (storage design and open items)

## Decision options

- ACCEPT WITH CONDITIONS for Part A, with Part B deferred (the README item "AWS integration tests are bounded and separately enabled" NOT MET), or
- CHANGES REQUIRED, naming what, or
- hold the gate until Part B is done (write the four approval records first).

## Confirmations to tick

- [ ] Phase 7 authorized in chat on 2026-11-12 (no human-gate-authorize.md).
- [ ] Test-scope build edge tests/adversarial -> storage (`compile->compile;test->test` on the unpublished test-only project) meets "test scope only".
- [ ] The 11 decisions in run-status.md are as you meant them.
- [ ] Accepted consequences of "Loader on completion" and "Latest run wins" (no review before serving; no graph rollback; same-run changed content refused).
- [ ] Phase 7 ends with no active run (vectors DEFERRED until the Phase 8 embedder).

## Conditions you may want to carry

1. Part B (SDK adapters, bounded AWS integration suite) after the four approval records exist; its review must cover the conditions list in `work-orders/p7-wo-05-storage-engineer.md`.
2. A repair runbook (ledger reset after a human graph repair; pre-storage-loader/4 ledgers) before any live load.
3. Phase 9: rag-engineer told the read contract (graph = latest loaded run; DynamoDB and vectors filtered by the active runId).
4. Optional: the build-fence hardening notes (review round 12b findings 2-4) and the format-hook observation (factory-engineer, constitutional).

## Accepted residual risks to consider

All storage behaviour is proven against in-memory fakes only; live Neptune RESUME and queue order, DynamoDB conditions and S3 Vectors behaviour are unverified until Part B; the whole run is held in memory (sample 2.6 MB; full scale needs streaming); the sample is small (as in Phase 6).

## After the gate

Commit by path (exclude unrelated untracked files), then record the commit hash in `commit.txt` (human-written).
