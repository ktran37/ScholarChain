# Phase 15 experiment approval: p15-c-embedding-backlog (Experiment C, embedding backlog, workers 0 -> 1 -> 0)

approval: experiment
experiment-id: p15-c-embedding-backlog
manifest: experiments/p15-c-embedding-backlog/manifest.json
manifest-sha256: f6e7c70a3186be11bddd4604c37fecbe071e7756f2e1a18cdc40bd77df53895f
git-sha: e11f9a9ce8df50f1a051ef84901a939a39a66d60
max-cost-usd: 0.30

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-c-embedding-backlog/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-c-embedding-backlog.md --execute`, run by me after the dry run passes. The command (`experiments/embedding/backlog.py`) enqueues 300 committed text chunks (`chunks.jsonl`, sha256 `20c027eb…75575`) on the embedding queue as the submitter role (profile `scholarchain-embedding-submitter`), and observes SQS depth, the embedding-worker task count (0 -> 1 -> 0, human decision), throughput, retries and drain time, reading with `scholarchain-readonly`.

- Manifest committed at `694e129`, unchanged since (sha256 recomputed by the orchestrator at HEAD `29e327a`).
- git-sha `e11f9a9`: the commit with the Spark fix and the submitter trust change (P15-WO-24, 24a), which C needs: the submitter role is assumable by the human's admin role only after this commit is deployed.
- Vectors: at most 300 (`--vector-budget 300`), inside the 10,000-vector cap (A 1,000 + C 300 + F 3 + B 8,600); Experiment A has loaded no vectors yet.
- Scale-out and scale-in evidence for the README gate comes primarily from this experiment (CloudWatch alarms start / backlog / empty; worker `max_workers` 1).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-c-embedding-backlog/manifest.json` at HEAD.
- [x] Cost: one worker task (0.25 vCPU, 1 GB) for at most about 0.5 h, Voyage voyage-4-lite for 300 texts (cents), SQS within the free tier. Cap $0.30 (budget plan).
- [x] The profile `scholarchain-embedding-submitter` works (`aws sts get-caller-identity --profile scholarchain-embedding-submitter` shows the submitter role).
- [x] Running cost before this run + $0.30 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
