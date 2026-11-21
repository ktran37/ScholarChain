# P15-WO-05 (service-engineer): evidence lookup that works across API tasks; wire the batch embedder

Owner: service-engineer. Paths: `modules/services/**`. Phase prompt: `docs/agent-runs/phase-15/prompt.md` (amendment 4).

## Problem (evidence)

- `docs/agent-runs/phase-14/human-gate.md`, Follow-ups and Remaining risks: "the evidence index is held in memory per API task (404 risk with more than one task)".
- `modules/services/src/main/scala/org/scholarchain/services/ServiceComposition.scala:393-397`: `new EvidenceIndex(in.settings.evidenceIndexEntries)` per process, passed to `EvidenceService` together with the configured DynamoDB `EvidenceBundle` table (`bundleTable`, line 298).
- Experiment D scales the API service to up to 3 tasks behind the ALB, so `GET /v1/evidence/{id}` (and `/v1/explain/{queryId}`) can reach a task that did not build the bundle.

## Do

1. Make `GET /v1/evidence/{evidenceId}` (and anything else that reads the index, for example explain) return the same result from any task: on an index miss, resolve through the shared `EvidenceBundle` table (or whatever shared record already holds the bundle; read the code and say which), and only then 404. The in-memory index may stay as a cache. No change to the REST contract, the error model, or what a bundle contains. If the shared table does not hold enough to answer, say exactly what is missing and stop with BLOCKED-ON OWNER naming the owner, rather than inventing a new store.
2. Wire the batch embedding operation from P15-WO-04 so the deployed loader uses rag's `VoyageEmbedder.embedBatch` (see that report's "Wiring for P15-WO-05" section, `docs/agent-runs/phase-15/agent-reports/`).
3. ER input size at the ~50k scale (code-reviewer finding 2, cross-WO, `docs/agent-runs/phase-15/reviews/P15-WO-01-code-reviewer.md`): `EntityResolutionJob` caps each input object at `MaxInputBytes` = 64 MiB (`EntityResolutionJob.scala:613`, enforced at :501 and :509). At about 50k Hadoop works the export files are estimated at about 130 MB (selected-works) and 190 MB (pair-candidates), so the ER batch task would refuse the B run with exit 6. Make the ER intake handle the B-scale export within the task's memory (0.5 vCPU, 2 GB): stream the files rather than read them whole if they are read whole today, and replace the fixed 64 MiB cap with a bounded, configured limit justified from the task size, so a too-large input is still refused cleanly. No change to ER matching, thresholds, adjudication, the held-out firewall or the call budget. Say what the largest input is that the 2 GB task can take, and how you know.
4. Loader wiring and rule-version pin (from `docs/agent-runs/phase-15/agent-reports/P15-WO-04-storage-engineer.md`, "Wiring for P15-WO-05", and `docs/agent-runs/phase-15/reviews/P15-WO-04-code-reviewer.md`): (a) at `BatchMain.scala:767` wire `ports.documentEmbedder.map(e => Embedder.batching(e, e.embedBatch))` as item 2 says; (b) storage-engineer will bump `LoaderRuleVersion` to `storage-loader/11` in P15-WO-04a after this work order, so make `BatchMainSpec` (lines about 300 and 570) assert against storage's exported `LoaderRuleVersion` constant (plus a format check `storage-loader/<n>`) instead of the literal `/10`, so the bump does not break this suite; (c) review finding 3: on a `--max-seconds` timeout the dispatcher interrupts twice (`fut.cancel(true)`, then `stopFamily` `pool.shutdownNow()`, `BatchMain.scala:652, 590`); if the second interrupt is redundant, give the loader its `StopWaitMs` window before `shutdownNow`, and test it.
5. Tests (module-local): two service instances sharing one in-memory key-value store, a bundle built on instance 1 is served by instance 2 (fails before, passes after); a truly unknown ID still returns the documented 404; the batch embedder is the one wired in the batch composition.

## Do not

- No change to retrieval, ranking, synthesis or prompts. No AWS call, no network. No edits outside `modules/services/**`.
- Run sbt in the FOREGROUND only, one plain command per Bash call; check `pgrep -f sbt-launch` first. Finish with `sbt check` and paste the real summary.

## Report

The structured contract (STATUS ... NEXT GATE).
