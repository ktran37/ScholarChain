# Work order P13B-A3e: measure the code location before the freeze (entity-resolution-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part A. Source: code-reviewer round 5b, `docs/agent-runs/phase-13b/reviews/round-05b-p13b-a3c-code-reviewer.md` (findings 1, 2, 4, 5). All limits and host rules of the earlier orders apply: $0, no network, **no freeze and no held-out metric on real data**, territory `modules/entity-resolution/**`, inputs and the human's record read-only, one plain Bash command per call, sbt in the foreground, one at a time, no full `sbt check`, dry-run JSON and `.md` byte-identical (`2b2549bc…b7a4fa`, `3641fa32…49482`). Do not set `dangerouslyDisableSandbox` on your own; if a sandboxed sbt hangs, kill only your own sbt and report.

## Changes

1. **Finding 1 (required).** `check-split-v7` on a DRY_RUN manifest given with `--approval-record` prints the root anchor kind and `codeLocationRelativeToRoot` exactly as `freeze-split-v7` would record them (same function, same text). Correct README line 39, the `StratifiedSplit.scala:756` doc and the expected freeze line 4 / check line: state only what you measured. Then run, once, against the dry run of record and the real record:

   `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli check-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --manifest docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json --approval-record docs/agent-runs/phase-13b/human-gate-er-split-v7.md"`

   and report its full stdout and stderr and exit code (the measured code location). Do not freeze.
2. **Finding 2 (required, wording):** README and scaladoc say plainly that the prefix rule refuses the simple shadow root and the bg-jobs copy but does not close a constructed shadow root with a relocated target; the residual rests on `approvalRecordSha256` and on `check-split-v7` from the real root.
3. **Finding 4:** `evaluate-held-out --out-dir ""` is refused (exit 2) like `--run-dir ""`; test.
4. **Finding 5:** exit-code doc distinguishes a missing `--approval-record` flag (exit 2) from a missing or bad record file (exit 1).

If a change alters an assertion in `tests/adversarial` (test-engineer's P13B-A3d may have just updated them), list it; do not edit `tests/**`.

## Report

Report contract, FIXED / NOT FIXED per change, exact commands, real test counts (`sbt -batch entityResolution/test`, output into `modules/entity-resolution/target/p13b-a3e/`), `scalafmtCheckAll`, dry-run rerun sha256 values (with the `set`), the verbatim `check-split-v7` output above, and the exact freeze and check commands with the measured expected lines.
