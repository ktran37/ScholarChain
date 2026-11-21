# P15-WO-04 (storage-engineer): release the loader's run lease on exit; batch the vector load's Voyage calls

Owner: storage-engineer. Paths: `modules/storage/**`, `modules/storage-api/**`. Phase prompt: `docs/agent-runs/phase-15/prompt.md`.

## Problem (evidence)

- `docs/agent-runs/phase-14/human-gate.md`, Follow-ups: "storage-engineer: the loader does not release its 900 s run lease on exit" and "batch the loader's Voyage calls (one input per request today)".
- `modules/storage/src/main/scala/org/scholarchain/storage/load/VectorLoad.scala:229` calls `embedder.embed(text)` once per text. The rag client `VoyageEmbedder` already has `embedBatch` (`modules/rag/src/main/scala/org/scholarchain/rag/clients/VoyageEmbedder.scala:83`), but storage cannot depend on rag.
- Phase 15 loads up to 10,000 real vectors (professor approval, item 2); at one request per text that is 10,000 sequential Voyage calls.

## Do

1. Lease: on every exit path of a load (success, failure, `--max-seconds` stop), release the run lease the loader took (`RunLedger.scala`, `RunLoader.scala`), so a second run need not wait 900 s. A release must never release another holder's lease (conditional on the holder token). If the process dies without a chance to release, the lease still expires as today. Tests: fail before, pass after.
2. Batching: add a batch embedding operation to the storage-side embedder port in `modules/storage-api/**` (with a default implementation that calls the single-text method, so `modules/services/**` keeps compiling unchanged), and make `VectorLoad` call it with a bounded batch size that is a configuration value with a documented default (Voyage limits: cite the Voyage API docs page you rely on for the maximum inputs and tokens per request). Keep the vectors and their order identical to the one-by-one path, keep per-text error handling (a batch error must not silently drop texts: say what happens), and keep `--max-vectors` exact. Tests: same vectors and IDs as the single path; a failed batch is reported, not dropped; the batch size bound is enforced.
3. State in the report the one-line wiring change `modules/services/**` needs so the deployed loader uses rag's `VoyageEmbedder.embedBatch` (service-engineer does it in P15-WO-05).

## Do not

- No change to what is loaded (selection, IDs, dimension 256, metadata keys) beyond batching. No AWS call, no network. No edits outside the two module trees.
- Run sbt in the FOREGROUND only, one plain command per Bash call; check `pgrep -f sbt-launch` first and never start a second sbt in this folder. Finish with `sbt check` and paste the real summary.

## Report

The structured contract (STATUS ... NEXT GATE) and a section "Wiring for P15-WO-05".
