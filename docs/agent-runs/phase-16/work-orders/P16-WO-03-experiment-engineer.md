# P16-WO-03 experiment-engineer: run the evaluation once, collect the held-out run, freeze

Issued by the orchestrator on 2026-11-24. Authority: `docs/agent-runs/phase-16/prompt.md` D8, D9 and D9b, and the README Phase 16 work order ("freeze raw outputs before conclusions"). Records: commit 2 `fa940f0`, which holds the human's `human-gate-experiment-p16-evaluation.md` and `human-gate-experiment-p16-er-held-out.md` (both bound to `git-sha: dbd4633`).

## Stage A: dry runs (now)

1. Check `pgrep -f sbt-launch` first; if another sbt runs, wait.
2. `scripts/run-experiment.sh --manifest experiments/p16-evaluation/p16-evaluation.manifest.json --approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-evaluation.md` (no `--execute`).
3. The same for `p16-er-held-out.manifest.json` with `human-gate-experiment-p16-er-held-out.md` (no `--execute`). Also `experiments/p16-evaluation/run_er_held_out.sh --print-command` and `--print-env` (they print only; no sbt).
4. Report each exit code and the output. Do not run `--execute` in stage A. Do not run the held-out command for real, ever: the human runs `p16-er-held-out --execute` in their own terminal.

## Stage B: after the human's held-out run and cleanup (a later round)

1. Run `p16-evaluation --execute` once (it includes the two extra local replays and the fresh-clone `sbt clean check`, D8). It is never retried; a failure is kept and labelled.
2. Collect the held-out run's output, its run record and the run claim, as the human leaves them.
3. Freeze all raw output under `docs/agent-runs/phase-16/verification/` with SHA256SUMS, redacted as in Phase 15 (no home paths, account IDs, ARNs, access-key IDs or hosts). Large raw output stays local and is named by checksum (D8).

## Limits

- Write only under `experiments/**` and `load-tests/**`; staging under `target/`. The orchestrator places frozen copies under `docs/agent-runs/phase-16/verification/`.
- No AWS call and no model call. No edit to any record, manifest, or production code.
- Paste real command output. Report with the standard contract (STATUS ... NEXT GATE).
