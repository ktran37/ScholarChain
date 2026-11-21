# Phase 15 experiment approval: p15-c-embedding-backlog-r2 (Experiment C retry, embedding backlog, workers 0 -> 1 -> 0)

approval: experiment
experiment-id: p15-c-embedding-backlog-r2
manifest: experiments/p15-c-embedding-backlog-r2/manifest.json
manifest-sha256: 3d4514f7df70d7cb1ca5f10dfad0476d5ecacb8aad24fa7254e1234d431bb300
git-sha: 9c586242726213559d146f7994ca82011d401604
max-cost-usd: 0.30

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-c-embedding-backlog-r2/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-c-embedding-backlog-r2.md --execute`, run by me after the dry run passes. The same command as C (300 committed text chunks, `--vector-budget 300`, submitter profile `scholarchain-embedding-submitter`, reads with `scholarchain-readonly`), with a new outputDir.

- Why a retry: C attempt 1 (2026-11-21T17:56:56Z) sent 0 of 300 messages: every `send-message-batch` exited 252 "Invalid JSON received" (`--cli-input-json file:///dev/stdin` on the AWS CLI v2 on macOS); the queue and the worker stayed at 0; its raw output is kept and labelled. Fixed in P15-WO-27 (`9c58624`: the batch goes through a private temp file; reviewed).
- Vector ledger `/2`: attempt 1 counts 0 vectors (all sends refused client-side), so the plan stays at 9,903 of the 10,000 cap.
- Manifest committed in `9c58624` (reviewed); sha256 recomputed by the orchestrator at HEAD.
- Runs alongside A attempt 4 (different resources: SQS and the embedding worker vs EMR); F runs after C has scaled back to 0.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-c-embedding-backlog-r2/manifest.json` at HEAD.
- [x] Cost: one worker task for at most about 0.5 h, Voyage voyage-4-lite for 300 texts, SQS within the free tier. Cap $0.30.
- [x] The submitter profile works (checked 2026-11-21).

Approved by: Kim Ngan Tran
Date:2026-11-21
