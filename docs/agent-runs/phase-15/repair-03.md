# Phase 15 repair 03: B4, the Neptune load at 50k scale (2026-11-22 to 2026-11-23)

This record was assembled by the orchestrator from `run-status.md`, the work orders, the reviews, the approval records and `verification/b4-diagnose/` and `verification/b4-rerun/`.

**B attempt 8 as designed ended FAILED at B4.** The B4 fix below is a separate follow-up run, with loader code and the Neptune class changed after B3. The human recorded this as a departure ("Commit, direct task"), and `docs/experiments.md` reports it as such.

| # | Step (evidence) | Finding | Action (owner, work order) | Records |
|---|---|---|---|---|
| 1 | **B4**: loader task exit 5 INCOMPLETE, runner exit 3. DynamoDB, vectors (8,397) and S3 objects were written; 10 Neptune entries were still SUBMITTED (run-status:280) | a pending load leaves the run PARTIAL, as A's had | experiment-engineer, P15-WO-45 (resume manifest r1) | B4 batch and experiment records |
| 2 | **B4-r1**: runner exit 3, nothing ran (run-status:305) | the AWS session had expired, so all 16 input-checksum reads failed and were counted as "changed" | P15-WO-46 (resume manifest r2); a fresh `aws login` before each run; later P15-WO-53 (a failed read is reported as "could not be read") | r1 records |
| 3 | **B4-r2 and B4-r3**: task exit 5, runner exit 3; each pass resubmitted both Neptune loads (run-status:332, 384) | by the run ledger and code reading, B4's loads FAILED; the failure text was overwritten by the resubmission | P15-WO-47 (resume manifest r3); stop rule: no r4 | r2 and r3 records (the human left r3's cost box unticked, knowingly) |
| 4 | **Keep the failure cause** | the loader lost Neptune's error detail | storage-engineer, P15-WO-48 (storage-loader/13: a create-only `neptune-failure#` ledger step and a `neptune_load_failed` event); service-engineer, P15-WO-49 (events through the GatedLog) | `human-gate-deploy-repair-0e4f441.md` |
| 5 | **Diagnostic pass** (direct batch task, `loader:14`) (run-status:443-460) | the first `--execute` was refused with NoCredentials before any execution. Then Neptune recorded **`OUT_OF_MEMORY_ERROR`** on `Researcher/part-00000.csv` (LOAD_CANCELLED_DUE_TO_ERRORS), and the relationships load failed on its dependency | none (diagnosis) | `human-gate-batch-p15-b-loader-diagnose.md`; `verification/b4-diagnose/` |
| 6 | **Fix** | `db.t4g.medium` (4 GiB) is too small for B's load | storage-engineer, P15-WO-50 (storage-loader/14: parallelism LOW); infra-engineer, P15-WO-51 (Neptune writer **`db.r6g.large`**, 16 GiB, in-place modify, +$0.2357/h) | `human-gate-deploy-repair-c7886db.md` (states the departure from the Phase 12 t4g decision and the cost) |
| 7 | **Rerun pass 1**: task exit 5, as expected | the loads cancelled by the class change were recorded FAILED and resubmitted with RESUME at LOW on `db.r6g.large` | none | `human-gate-batch-p15-b-loader-rerun-1.md` |
| 8 | **Rerun pass 2**: SUCCEEDED, exit 0 (run-status:488-501) | `neptune#nodes` LOADED (455,790 records), `neptune#relationships` LOADED (4,158,154), **run COMPLETED** | none | `human-gate-batch-p15-b-loader-rerun-2.md`; `verification/b4-rerun/` |
| 9 | **After teardown** | the larger class must not stay as the default | infra-engineer, P15-WO-52 (`course.tfvars` back to `db.t4g.medium`, with a note that B-scale loads need a temporarily larger class) | commit only, no apply |

Follow-ups done after the fix:
- P15-WO-53: stage_run reports unreadable inputs as unreadable, and the ledger reads B's nested copies.
- P15-WO-54: `emit` hardened, plus ledger and failure-path tests.
- P15-WO-55: derived tables and plots.

Every code change passed `sbt check` (`sbt-check-wo48.log`, `-wo49`, `-wo50`, `-wo54`) and was reviewed (`reviews/P15-WO-45` to `P15-WO-54`).
