# Phase 16 experiment approval: p16-replay (two local replays, after the FAILED replays of p16-evaluation)

approval: experiment
experiment-id: p16-replay
manifest: experiments/p16-evaluation/p16-replay.manifest.json
manifest-sha256: 1b972cbc247028d28c280e6f786353ad9f66c6a5571023dfe6620c3646628417
git-sha: d1fe6fd312235a77a58db6e7f98c904293095ecf
max-cost-usd: 0.01

## What this approves

One run, once only, of `scripts/run-experiment.sh --manifest experiments/p16-evaluation/p16-replay.manifest.json --approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-replay.md --execute`, run by experiment-engineer. It runs only the two local pipeline replays and their comparison with the pinned local run (README Phase 16 group 7).

- Why: in the approved `p16-evaluation` run (2026-11-24, 15:02:59Z to 16:07:18Z) both replays stopped on a bug in `replay_local_10k.sh` before the Spark stage. That run stays FAILED, frozen and reported as a negative result. Its two determinism steps compared replays with no Spark output and are not cited.
- The bug is fixed, with tests, and code-reviewer approved the fix (P16-WO-03b). The suite definitions (`suite.json`) and the two earlier manifests are unchanged.
- Stated before the run (my decision on 2026-11-24, "State the limit"): Spark run IDs, record digests and Parquet files are expected to differ by construction. Equal row counts alone do not show determinism. The manifest's `knownLimit` says which measures can show equality.
- The Java stages run under LC_ALL=en_US.UTF-8; in the failed run they ran under C.
- No AWS call and no model call. The cost bound of $0.01 is the schema minimum; the expected cost is 0.
- A failed run is kept and labelled, not repeated.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p16-evaluation/p16-replay.manifest.json` at `d1fe6fd`.
- [x] I accept that `p16-evaluation` stays FAILED and is reported as a negative result.
- [x] No AWS call and no model call; cost cap $0.01.

Approved by: Kim Ngan Tran
Date:2026-11-24
