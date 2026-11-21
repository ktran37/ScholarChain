# P15-WO-15 (storage-engineer): a capped vector load that COMPLETES with a deterministic subset

Owner: storage-engineer. Paths: `modules/storage/**`, `modules/storage-api/**`. Offline, no AWS. Queued after P15-WO-14 (one Scala writer at a time). Source: human decision "Apply all recommendations" (2026-11-20, `run-status.md`); `agent-reports/P15-WO-07-experiment-engineer.md` blocker 1.

Problem (checked by the orchestrator: `LoadModel.scala:458-502`, `VectorBatches.scala:297`, `RunLoader.scala:2048-2063`): `maxVectorsPerLoad` is a per-pass budget; batches beyond it are DEFERRED, the step is PARTIAL, and the active-run pointer is set only after COMPLETED. The approved scale is at most 10,000 real vectors per project (professor approval; experiment shares A 1,000, B 8,600), while A and B produce far more semantic summaries (Phase 7 sample: 368 for 86 works). So neither run can become servable.

## Do

1. An explicit, opt-in total cap for a run (for example a loader flag `--vector-cap <n>`, distinct from the per-pass budget), recorded in the run's load report and provenance: the loader embeds a deterministic subset of exactly min(n, total) summaries, chosen by a documented, stable rule that does not depend on timing or batch order (for example the first n in the plan's canonical order), records every other summary as WITHHELD (cap) with a counter (`vectorsWithheldByCap`), and lets the vector step COMPLETE so the run can activate. Without the flag, behaviour is unchanged.
2. Retrieval is not changed. Graph, DynamoDB and S3 loads are not changed. A withheld summary is never reported as loaded.
3. `LoaderRuleVersion` bump (`storage-loader/12`) with a history entry; the services `BatchMainSpec` pin follows the constant.
4. Tests: cap below, equal to and above the total; determinism across two runs and across different batch sizes; resume after an interrupt does not change the subset; the run COMPLETEs and activates; counters equal; no flag = old behaviour (existing tests unchanged). Fail-before for the COMPLETE-with-cap test.
5. State the exact CLI flag and counter names so experiment-engineer and service-engineer (batch wiring, if the flag passes through `BatchMain`) can follow; list any services change under BLOCKED-ON OWNER.

## Do not

No change outside your paths; no change of what is embedded beyond the subset choice; no tuning. Finish with `sbt check` (about 25 min; harness background mode if needed) and paste the real summary. Never touch the test marker. Structured report contract.
