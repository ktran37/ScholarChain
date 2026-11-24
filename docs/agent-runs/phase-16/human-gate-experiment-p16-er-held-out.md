# Phase 16 experiment approval: p16-er-held-out (the single held-out ER run with the D2b LLM path)

approval: experiment
experiment-id: p16-er-held-out
manifest: experiments/p16-evaluation/p16-er-held-out.manifest.json
manifest-sha256: 7b999e0d24299dd827cb27586e9bc7c9e5966383aa00a70b4058cf06fee0653d
git-sha: dbd46337ef5e3bda072331e0a04b12695f7a699b
max-cost-usd: 0.30

APPROVED held-out LLM evaluation config sha256: e075b239239e42f22e85f3c5c5a81c920c62dce68064d44a4617132493cf7c71

## What this approves

One run, once only, of `scripts/run-experiment.sh --manifest experiments/p16-evaluation/p16-er-held-out.manifest.json --approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md --execute`, run by me in my own terminal. The manifest calls `experiments/p16-evaluation/run_er_held_out.sh`, which runs `HeldOutLlmEvaluationMain evaluate-held-out-llm` on the FROZEN split `/7` (114 HELD_OUT pairs; split record `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`).

- The pairs that the rules leave unresolved go to Claude Haiku 5.5 (`claude-haiku-5-5`), Anthropic API. There are at most 114 model calls, under $0.30.
- The frozen config is `modules/entity-resolution/src/main/resources/evaluation/held-out-llm-evaluation-p16.json`, with the sha256 on the APPROVED line. The prompt and thresholds are frozen. Nothing is tuned afterwards, and no output feeds calibration, threshold selection or prompt changes.
- This changes the Phase 13b held-out firewall for this one evaluation only (D2b, my decision on 2026-11-23: "Accept, with D2b"). Every other path keeps the firewall.
- The only AWS use is one Secrets Manager read of `scholarchain-course/anthropic` in us-east-1.
- The run claim `docs/agent-runs/phase-16/verification/er-held-out-llm/run-claim.json` makes the run once only. A failed run is kept and labelled, not repeated.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p16-evaluation/p16-er-held-out.manifest.json` at `dbd4633`.
- [x] The config sha256 on the APPROVED line equals `shasum -a 256` of the frozen config file.
- [x] The key is stored as the plain key in `SecretString`, not JSON. A wrong format fails with 401 after the claim, which uses up the run.
- [x] In the shell for the run: short-lived environment credentials exported from my own profile (`aws configure export-credentials --profile scholarchain-tf --format env`), `AWS_PROFILE` set, no `AWS_ENDPOINT_URL*` and no other `SCHOLARCHAIN_*` variable set. `ScholarChainReadOnly` cannot read the key.
- [x] Model cost cap $0.30; at most 114 calls.

Approved by: Kim Ngan Tran
Date:2026-11-22
