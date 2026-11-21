# Phase 15 prompt: run the data pipeline and elasticity experiments

Assembled by the orchestrator on 2026-11-20 from the human's start prompt (chat, 2026-11-20) and the seven amendments the human accepted in chat the same day ("Yes, amend and go"). One prompt per phase: there is no `work-orders/prompt.md` copy; `work-orders/` holds only the per-agent `P15-WO-*.md` files.

## Governing approval

`docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md` (verbatim professor reply). Where it differs from the README, the approval governs. Priority: (1) integrated cloud deployment, (2) the two-scale experiments, (3) vector ingestion and retrieval, (4) the final evaluation (Phase 16).

## README work order (verbatim, README.md "Phase 15")

```text
Use the experiment-engineer agent to execute approved ScholarChain data and elasticity experiments without modifying production algorithms.

Experiment A: Hadoop and Spark baseline
- Run the bounded corpus at minimum EMR capacity.
- Record input records, output records, task counts, duration, shuffle, failures, and estimated cost.

Experiment B: Hadoop and Spark burst
- Run a larger manifest or higher partition count.
- Observe EMR managed scaling or the approved instance-fleet response.
- Record requested, provisioned, and released capacity over time.

Experiment C: embedding backlog
- Enqueue a controlled number of text chunks.
- Observe SQS queue depth, embedding-worker task count, throughput, retry count, and drain time.

Experiment D: query load
- Run at least four concurrency levels such as 1, 10, 50, and 100 concurrent clients, adjusted for budget.
- Measure p50, p95, p99 latency, throughput, error rate, ECS task count, CPU, memory, Neptune latency, DynamoDB throttles, vector-query latency, and LLM latency.

Experiment E: retrieval modes
- Compare graph-only, S3-Vectors-only, and fused retrieval.
- If OpenSearch is implemented, compare the hot or hybrid tier as a fourth mode.

Experiment F: failure and recovery
- Trigger one safe failure such as a worker termination, transient downstream failure, or poison message.
- Show retry, dead-letter, idempotency, and recovery behavior.

Rules:
- Every experiment has a committed YAML or JSON manifest.
- Raw metrics are immutable after collection.
- Derived plots and tables are reproducible from scripts.
- Record commit SHA, dataset snapshot, configuration, resource limits, start and end time, Region, and run IDs.
- Never silently discard failed runs.
- Do not tune the implementation during a run and report the result as one experiment.

Produce raw data, plots, a results summary, and a limitations section.
```

README gate: at least one scale-out and one scale-in event; synchronized timestamps; raw data preserved; costs and limits stated; failures reported, not edited out. Required scaling-rule table: EMR, embedding workers, graph retriever, vector retriever, rank and synthesis services, DynamoDB, Step Functions and SQS (README.md "Phase 15").

## Human inputs (start prompt, 2026-11-20)

- Every experiment runs only through `scripts/run-experiment.sh` with a human-written `docs/agent-runs/phase-15/human-gate-experiment-<id>.md` that quotes the manifest sha256 (and `git-sha`, `max-cost-usd`, as the runner requires).
- Approved scale instead of the README minimums: two integrated runs on REAL DBLP, about 10,000 works (Experiment A, minimum EMR capacity) and about 50,000 works (Experiment B, EMR managed scaling or the approved fleet policy). Both are required. Report ACTUAL work counts from the job counters. S3 Vectors: at most 10,000 real vectors (voyage-4-lite, dimension, source texts, load report, retrieval queries with results). Graph edges: report the actual count of the ~50k run and explain the limit. If an approved target cannot be reached within budget, stop and tell the human before running smaller.
- Models: Claude Haiku 5.5 (Anthropic API) for synthesis and ER adjudication; Voyage voyage-4-lite for embeddings; Bedrock configurable. Document every model, configuration, token budget and concurrency limit.
- Gold-set firewall: Phase 15 never uses the held-out ER set for calibration, threshold selection or prompt optimization, including in Experiment E.
- Gate evidence: one evidence file per gate item; scale-out and scale-in primarily from Experiment C (embedding workers 0 -> N -> 0), EMR in B as secondary.
- README "Minimum acceptance criteria" 1-12 mapped to Phase 15 evidence; README "Cost controls" and "Cleanup requirements" met.
- Budget: $25 for the whole project, already including Phases 12-14 (all AWS charges including credit-covered usage, Anthropic, Voyage). The human reads the spend to date; Phase 15 budget = $25 - spend to date. A budget plan with per-experiment caps, idle-stack time and a reserve. Budget alerts recreated within $25.
- Order: A (~10k), C, F, B (~50k), E, D at reduced concurrency. Stop before any experiment whose projected cost exceeds the remaining budget; tear down the same day the experiments finish.
- First step (offline, $0, no AWS): the Phase 14 follow-ups (`docs/agent-runs/phase-14/human-gate.md`, "Follow-ups"), then the six manifests and the budget plan for review. Nothing deploys until the human signs.
- Local evidence already gathered (2026-11-20): `PipelineDriver --local` plus `Phase4JsonlExport` ran clean on the committed samples (5 jobs; export line counts equal the job counters), `target/local-pipeline/20261120T175603Z/`.

## Amendments accepted by the human (chat, 2026-11-20)

1. **Snapshot.** `snapshot-2026-11-05` is the pipeline snapshot label of the Phase 14 load (active-run pointer, `phase-14/human-gate-batch-loader-a6.md:43`), not a DBLP release. The DBLP release stays the pinned 2026-11-01 file (next release expected December 2026). Phase 15 uses a new snapshot label later than `snapshot-2026-11-05` over the same pinned release, with two prefixes (~10k, ~50k). Which run the live API serves is decided in the manifests (orchestrator default below).
2. **Head rule and bias.** The `dblp-head-extract/1` prefix rule is kept. The 8 MiB head holds 55,089 publication records, 44,798 of them `incollection` (reference/ and series/ keys) and 3 title-only stubs (`datasets/dataset-manifest.yaml:120,163`). The skew goes into the limitations; a conf/journal filter would need a larger prefix and is a human cost decision.
3. **Scaling-rule table deviation.** One ECS API service exists (Phase 12 decision C7). The graph retriever, vector retriever and rank/synthesis stages run in-process inside it and are not scaled separately. Their rows are filled from the API service's scaling (ALB request count, 1-3 tasks) with the deviation and its reason stated. No new service is built in Phase 15.
4. **Evidence index (blocker 3).** The per-task in-memory evidence index is fixed before Experiment D (shared lookup, so any task can serve any evidence ID). Pinning D to one task was the rejected alternative.
5. **Experiment E query set.** E uses a fixed, labeled retrieval query set that is NOT the ER held-out set, frozen in E's manifest before the run and signed in E's approval record.
6. **Commit order.** Blocker fixes committed, then the manifests committed, then the human signs `human-gate-experiment-<id>.md` (manifest sha256 at HEAD and `git-sha`), then a fresh plan and a new `human-gate-deploy-*` record (the Phase 14 records name old commits). Any manifest change needs a new signature.
7. **Costs.** `$0.14/hour` is the idle-stack floor only (Neptune price an unverified upper estimate); EMR, batch Fargate tasks, embedding workers, model calls and Neptune I/O come on top. A classmate's single 10.5k session cost $15.75 (relayed 2026-11-16). Billing lags about a day and AWS Budgets see only AWS, so the reserve is large. Experiment D sets `maxTotalQueries`; levels about 1/5/10/20.

Also carried from the human's earlier notes: evidence layout (this single top-level `prompt.md`, a top-level `agent-report.md`, `phase-15 <owner>: ...` commit subjects, the accepted hash in the gate); Experiment A commits redacted EMR evidence (cluster and step IDs, Hadoop job counters, step-log summary, run report); any Hadoop algorithm change lands BEFORE Experiment A; the Experiment C and F scripts are written by experiment-engineer in `experiments/` for real AWS, run through `scripts/run-experiment.sh`, and use the real embedding-worker service; nothing is copied from outside this repository.

## Orchestrator defaults (open to the human at the manifest review)

- D-1 The live API at the end serves the ~50k run (B); vectors are capped at 10,000 with the loader's `--max-vectors 10000`.
- D-2 Experiment D levels 1/5/10/20 concurrent clients, with a per-level and total query cap in the manifest.
- D-3 Experiment C uses N = 2 (Phase 12 embedding-worker maximum), so 0 -> 2 -> 0.
- D-4 No Hadoop algorithm change (for example salting oversize blocks before the reducer) unless the human asks for one before Experiment A.

## Work orders issued

| ID | Owner | Subject | Depends on |
|---|---|---|---|
| P15-WO-01 | hadoop-engineer | Phase 4 JSON-lines export written next to the EMR run output (`curated/hadoop/<S>/<R>/phase4-jsonl/`) | none |
| P15-WO-02 | infra-engineer | Phase 15 infra prerequisites that do not depend on WO-01 (managed scaling for B, raw prefix staging, budget alerts, `credential_process` docs, Phase 14 infra follow-ups) | none |
| P15-WO-03 | dataset-engineer | Phase 15 snapshot and the ~10k / ~50k prefixes | human approval of the DBLP range download |
| P15-WO-04 | storage-engineer | Loader lease release on exit; batched Voyage calls in the vector load | WO-01 finished (one sbt at a time) |
| P15-WO-05 | service-engineer | Shared evidence lookup across API tasks; wire the batch embedder | WO-04 |
| P15-WO-06 | infra-engineer | Hadoop output location and export step in the workflow and `run-bounded-pipeline.sh` | WO-01 |
| P15-WO-07 | experiment-engineer | Six manifests (A-F), collectors, C/F port, budget plan inputs | WO-01..06 |
