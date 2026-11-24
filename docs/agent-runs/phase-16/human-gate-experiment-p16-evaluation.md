# Phase 16 experiment approval: p16-evaluation (the offline suite, groups 1-7 except the held-out run)

approval: experiment
experiment-id: p16-evaluation
manifest: experiments/p16-evaluation/p16-evaluation.manifest.json
manifest-sha256: 3a15bbbac9cc5f31fd11549ecc3211b0804dfd8e22921abd2aa9a16041cc4da9
git-sha: dbd46337ef5e3bda072331e0a04b12695f7a699b
max-cost-usd: 0.01

## What this approves

One run of `scripts/run-experiment.sh --manifest experiments/p16-evaluation/p16-evaluation.manifest.json --approval-record docs/agent-runs/phase-16/human-gate-experiment-p16-evaluation.md --execute`, run by experiment-engineer. It measures retrieval, answer quality, graph correctness, performance and elasticity, factory metrics and reproducibility on the frozen Phase 15 outputs and local runs. The definitions are in `experiments/p16-evaluation/suite.json` (sha256 `3a730617400d20048bdf315ab937b696c355797d04bbb4efa05f9a89a1f9b17a`, pinned twice in the manifest).

- No AWS call and no model call. The Region in the manifest is required by the schema and is unused. The cost bound of $0.01 is the schema minimum; the expected cost is 0.
- Benchmark: E query set `experiment-queryset/5` and its 42 labels; ER split `/7`. Both are pinned by sha256 in the manifest.
- The run is made once. Raw output is frozen with checksums before any conclusion is written, and nothing is tuned between runs.

## Labels (README Phase 16 gate 1)

The relevance labels are derived by rule from DBLP source keys, not by the prompt under evaluation. code-reviewer reviewed the label rule (P16-WO-02). I checked all 42 labels against their source keys on 2026-11-24 and they are all correct.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p16-evaluation/p16-evaluation.manifest.json` at `dbd4633`.
- [x] I checked all 42 labels.
- [x] No AWS call and no model call; cost cap $0.01.

Approved by: Kim Ngan Tran
Date:20226-11-22
