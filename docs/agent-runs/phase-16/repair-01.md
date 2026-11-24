# Phase 16 repair 01: the local replays and the freeze (2026-11-24)

Assembled by the orchestrator from `run-status.md`, the agent reports and the reviews.

| # | Defect (evidence) | Owner | Fix | Review |
|---|---|---|---|---|
| 1 | `p16-evaluation` FAILED: both replays stopped before Spark. An ERR trap in `replay_local_10k.sh` fired on an expected `diff` exit 1. The run is kept as FAILED, not retried (`verification/frozen/p16-evaluation/runner/run-record.json`) | experiment-engineer (P16-WO-03b) | `diff` exit 1 accepted, 0 or above 1 fails the replay; new manifest `p16-replay`; human: "Yes, fix and rerun"; commit `d1fe6fd` | Review D: APPROVE WITH CONDITIONS, then APPROVE |
| 2 | `determinism-replay-*` exited 0 over incomplete replays | same | The comparison refuses an incomplete replay | Review D |
| 3 | The freeze script could lose evidence silently (duplicate labels, extras, entries) | same | Refusals and a reason per local-only file | Review D |
| 4 | Java stages ran under LC_ALL=C (US-ASCII), found by the orchestrator | same | Stages under en_US.UTF-8, recorded in the manifest | Review D |
| 5 | Held-out entry needed the full stack's settings; the key-only reader did not exist (found before any run) | service-engineer, storage-engineer (P16-WO-01d, 01e) | Reader-only key factory, minimal allowlist; commit `dbd4633` | Review C: APPROVE |
| 6 | Two suite findings before the run: replay class paths (Runtime against Compile), ER split precheck and once-only claim (Review A, B) | experiment-engineer, entity-resolution-engineer | Fixed before commit 1 | Reviews A, B: APPROVE |
| 7 | ER files of the replays differed from P0 with an open cause | experiment-engineer (P16-WO-03c), post hoc | Field-level comparison recorded: only run and input provenance fields differ | P16-WO-05 |
| 8 | The report's answer-quality conclusion contradicted the evidence (Review, HIGH) | documentation-engineer (P16-WO-04 round 3) | Section 5 rewritten from the 19 recorded removal reasons; four further disclosures | P16-WO-05 re-review |

The single replay run after repair 1: `p16-replay` SUCCEEDED, 344 s, under `human-gate-experiment-p16-replay.md`. Failed runs, and the results of the failed attempts, stay in the submission.
