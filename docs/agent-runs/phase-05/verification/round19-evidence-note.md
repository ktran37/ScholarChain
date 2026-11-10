# Evidence note: round 19 orchestrator sbt check (stop-hook triggered)

Written by the orchestrator, 2026-11-07. The original log is not edited.

Log: [round19-orchestrator-sbt-check.txt](round19-orchestrator-sbt-check.txt)

## Why it ran

The Stop hook (`verify-tests-ran.sh`) refused to stop because `modules/entity-resolution/README.md` was newer than the last passing check (round 18). The hook's instruction was `sbt check`. The change is documentation-only (P5-WO-28), but the hook treats modules/** as source. The check was run as instructed; nothing was bypassed and the marker was not edited by hand.

## What the log shows

- tree-before and tree-after fingerprints: `3e2960155ae4e89fc66d0e53feaedd44523e90a31f553527aaf2a0c2cd241257` (identical). This differs from round 18 (`e9dbdd3d…`) only because the README changed.
- Totals: core 632, entityResolution 537, hadoop 288, adversarial 880, build 83; all `Failed 0`.
- No `[error]` lines.
- `[info] Recorded passing gate: .../.claude/.last-test-run` appears, written by the hook's own `--record` path after a `[success]` run.

## Known defect in this log

The `SBT_EXIT_STATUS=` line is EMPTY. My capture command used `${PIPESTATUS[0]}` after the `sed` pipe, and it did not yield a value. The exit status of this run is therefore NOT recorded in the log. Evidence for success is the totals, the absent `[error]` lines, the `[success] Total time` lines, and the hook's recorded passing gate. That is strong but not the same as a captured `SBT_EXIT_STATUS=0`. Do not cite this run as "SBT_EXIT_STATUS=0". A clean re-run with exit capture is needed if the exit code is required as evidence; I did not repeat it, to avoid an unnecessary second 5-minute run.

## Scope

Covers the tree with the restored labeling wording (README sha256 `4ee15a53…`). Does not cover any later edit.
