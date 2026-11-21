# Phase 15 experiment approval: p15-c-embedding-backlog-r3 (Experiment C retry 2, embedding backlog, workers 0 -> 1 -> 0)

approval: experiment
experiment-id: p15-c-embedding-backlog-r3
manifest: experiments/p15-c-embedding-backlog-r3/manifest.json
manifest-sha256: c161afecd2778f0be583039790579a6cd125810ecc1c1de7ea2c84a1d3a917e4
git-sha: a5be8992a76e8ac0f6bd423a55fa2806dfd181c7
max-cost-usd: 0.30

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-c-embedding-backlog-r3/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-c-embedding-backlog-r3.md --execute`, run by me. The same command as C-r2 (300 committed text chunks, submitter profile `scholarchain-embedding-submitter`, reads with `scholarchain-readonly`), with a new outputDir.

- Why a retry: C-r2 scaled 0 -> 1 -> 0 and drained 300 of 300, but its collector looked for the wrong worker log line and the wrong scaling wording, so it counted 0 worker runs and 0 scale events and exited 3 (P15-WO-31). Fixed in P15-WO-33 (`a5be899`, reviewed).
- Vector ledger: A 1,000 + C-r2 300 + C-r3 300 + F 3 = 1,603; B's loader cap becomes 8,397 so the total stays at 10,000 (I decide B's cap with B's records).
- Runs alongside the A chain (SQS and the embedding worker vs EMR); F runs after C-r3 has scaled back to 0.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-c-embedding-backlog-r3/manifest.json` at HEAD.
- [x] Cost: one worker task for at most about 0.5 h, Voyage voyage-4-lite for 300 texts, SQS within the free tier. Cap $0.30.

Approved by: Kim Ngan Tran 
Date:2026-11-21
