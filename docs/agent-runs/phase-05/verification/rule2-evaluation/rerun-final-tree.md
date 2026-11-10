# Re-run of the evaluation on the final tree

Written for: the human approver and the code reviewer. Run by the orchestrator on 2026-11-10 at 16:27 in response to final-review findings L5 and L6. Evidence only.

## Why

L6: the evaluation in this directory was run at 14:25, before three later code changes (`Intake.scala`, `Phase4Intake.scala`, `SourceRecords.scala`, 14:48 to 14:56) and before the rule-2 queue was adopted as the committed queue. L5: no leakage-check output was saved for the 283-label split.

## What was run

Over the **committed** queue `modules/entity-resolution/review-queue/review-queue.jsonl` (sha256 `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e`, adopted by work order P5-WO-ADOPT-RULE2) on the final tree, with the same 283 labels and the same frozen split:

```text
sbt "entityResolution/runMain ...ReviewCli check-split --queue <committed queue> \
  --labels combined-labels-283.csv --manifest split-manifest-283.json"
sbt "entityResolution/runMain ...ResolveCli --queue <committed queue> --out-dir <S>/final-resolve"
sbt "entityResolution/runMain ...ReviewCli evaluate ... --run-dir <S>/final-resolve/run-0109b636da94fba846cb97d3dc893c64"
sbt "entityResolution/runMain ...ReviewCli candidate-recall ... --all-source-works <S>/p3-jsonl/works.jsonl ..."
```

Saved in `final-tree/`.

## Results

1. **Split leakage check (L5):** `split verified: no leakage, hashes match` (`labelValidatorVersion review-label-validator/1`). Log: `final-tree/check-split-and-resolve.log`. The batch manifest was deliberately not passed: it binds the rule-1 queue, and supplying it with the adopted queue is correctly refused (tested by `HistoricalFixturesSpec`).
2. **Resolver:** the same deterministic run id `run-0109b636da94fba846cb97d3dc893c64` and identical counts (identity 516 input, 369 accepted, 19 rejected, 123 unresolved, 5 conflict; work 135 input, 104 accepted, 3 rejected, 3 unresolved, 25 conflict; invalid 0).
3. **Resolver output is unchanged (L6).** All 1,408 records across the decision, link, review, invalid, overflow and adjudication files are byte-identical to the 14:25 run once the recorded input path (scratch copy against committed path) is normalised. The run manifest differs only in that path and the resulting output hashes: `0e39e247…` at 14:25, `661a5b8a4f62e7a7089547423437d899797c8132b4ab0866288da6c61a6f43af` now.
4. **Evaluation:** `status VALID`; the `results` section is **identical** to `../evaluation-report.json` (compared in full with a script). Only `predictionsSha256` and, inside `inputs`, `runManifestSha256` differ (`0e39e247…` first run, `661a5b8a…` now). The evaluation's `inputs` carry hashes, not paths; the queue hash is `33532e28…` in both.
5. **Candidate recall:** `status VALID`; `results` **identical** to `../candidate-recall-report.json`. Only `inputs` and `reportPath` differ.

So every metric in this directory holds on the final tree and is reproducible from the committed queue. The later code changes affect cross-file ordering and refusal-reason counters, neither of which applies to a single-file queue-mode run, and this confirms that by output rather than by code reading.

## Hashes

| File in `final-tree/` | sha256 |
|---|---|
| `evaluation-report.json` | `95ec9fc9eaa71d790713f77c0592e1b3e4d2b01941751eb7a9276c7dcfd2b964` |
| `predictions.jsonl` | `bbeaf6967940d1fc9384200c68794dfae91a2500236623181440d20beca09acf` |
| `candidate-recall-report.json` | `a9dd411535a095b59374a888b4166602c37c31c7a13dcc9e99d5aa1c203e9636` |
| `resolver-run-manifest.json` | `661a5b8a4f62e7a7089547423437d899797c8132b4ab0866288da6c61a6f43af` |
| `check-split-and-resolve.log` | `11ad57e16ce59e2accf5c6a15f5cb3f026b0584916a9bffbbeec98de855ed16b` |

Bound by the evaluation: queue `33532e28…`, split `manifestSha256` `0e4ea72939e2829a83482e973c06cff9fde3591c6da19a178dfeeacf23776175`, run manifest `661a5b8a…`.

The candidate-recall run reads the Phase 4 export from the session scratch directory (`p3-jsonl/`, the export of the deterministic Phase 4 run `run-b0a79192d40ed5333bdd078e11be8650`; see `../precondition3-endpoint-lookup-2026-11-10.md` for the commands and line counts). That export is reproducible from committed data but is not itself in the repository.
