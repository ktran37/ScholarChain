# Phase 15 budget plan (DRAFT for the human's review; orchestrator, 2026-11-20)

Status: draft. Not approved. The spend to date `S` is still to be read by the human (AWS Billing / Cost Explorer before and after credits, Anthropic console, Voyage dashboard). Every figure below is an estimate from public prices, not a measurement. The per-experiment caps become each manifest's `costBoundUsd` and each approval record's `max-cost-usd`.

## 1. Budget

- Project cap: $25, cumulative, including Phases 12-14, AWS usage covered by credits, Anthropic and Voyage (professor approval, `docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md`, condition 5).
- Spend to date as read by the human on 2026-11-20 (chat, the human's words: "AWS $0.44 before credits, Anthropic $0.01, Voyage $0"): AWS $0.44 (before credits) + Anthropic $0.01 + Voyage $0 = $0.45.
- Cross-check against the Phase 14 ledger: the full stack was up from about 2026-11-19T05:10Z (full apply) to the 14:35Z teardown, about 9.5 h x $0.14/h = $1.33, plus a Neptune writer replacement, image pushes, loader tasks and cents of model calls. The reported $0.44 is below that, most likely because Cost Explorer has not yet posted all of 2026-11-19 (billing data lags up to a day). The plan therefore uses the larger figure, rounded up: `S` = $2.00 (AWS) + $0.01 + $0 = $2.01. Re-read by the human on 2026-11-21: unchanged ("AWS 0.44, Anthoropic 0.01, Voyage 0"). `S` stays at the conservative $2.01; the human re-reads once more before the deploy record is signed, and a higher posted figure replaces `S`.
- Phase 15 budget `R` = 25 - S - 0.50 (lag allowance) = $22.49.
- Plan total `P` (section 4) must satisfy `P <= R`, with the reserve inside `P`.

## 2. Prices used

From `docs/agent-runs/phase-15/verification/public-pricing-2026-11-20.md` (public AWS price files, read 2026-11-20) and `prompts/models/models-v3.md` (`model-price-table/2`):

| Item | Price |
|---|---|
| Idle stack (Neptune db.t4g.medium $0.093/h, ALB, one API task, public IPv4, alarms, logs) | about $0.14/h (Phase 14); planned at $0.20/h to cover items not itemised |
| EMR node m6g.xlarge on-demand (EC2 $0.154 + EMR $0.039) | $0.193/h per node; fixed mode 2 nodes $0.386/h; managed mode at most 3 nodes $0.579/h (Spot task node bounded by on-demand) |
| Fargate ARM batch task (0.5 vCPU, 2 GB) / embedding worker (0.25 vCPU, 1 GB) | $0.0233/h / $0.0117/h, plus $0.005/h public IPv4 each |
| Neptune I/O | $0.20 per million (Phase 12 record) |
| DynamoDB on-demand | $0.625 per million writes, $0.125 per million reads |
| S3 Vectors | queries $2.50 per million; other API $0.055 per thousand; PUT data $0.20/GB (record) |
| Claude Haiku 5.5 (Anthropic API) | $0.10 per M input, $0.50 per M output (up to 100K prompt tokens) |
| Voyage voyage-4-lite | $0.02 per M tokens (free tier not subtracted) |
| SQS, Step Functions | inside the free tiers at Phase 15 volumes |

## 3. Live window

One experiment day, ending with a 2-3 h live demo block that is recorded and narrated (README D19 and "Demonstration requirements"), then teardown the same evening (`scripts/cleanup.sh` under a signed cleanup record) after the inventory before cleanup. Human, 2026-11-20: "Apply all recommendations" (replaces the earlier 24 h demo day). Planned stack-up time 11.5 h: deploy and smoke 1.5 h, A 1 h, C 0.5 h, F 0.5 h, B 1.5 h, E 0.5 h, D 1 h, demo block 2.5 h, inventory and teardown 1 h, slack 1.5 h. Idle cost 11.5 h x $0.20 = $2.30.

## 4. Per-experiment estimates and caps

| Step | What costs money | Estimate | Cap (`max-cost-usd`) |
|---|---|---|---|
| Deploy + smoke | image build and push, a few model calls | $0.10 | $0.50 |
| Stage DBLP prefixes A and B | two S3 PUTs (4.4 MB, 25 MB) | < $0.01 | $0.05 |
| A (~10.5k works, fixed 2 nodes) | EMR: Hadoop and Spark executions, each bounded at 3600 s worst case: <= 2 x $0.386 = $0.77; ER batch task and at most 100 counted Haiku adjudication calls (<= 614,400 output tokens: $0.31, plus input about $0.06); loader task; Neptune I/O for a small graph (about 6k author-pair occurrences); Voyage | $0.70 typical | $1.60 |
| C (embedding backlog, workers 0 -> 1 -> 0; human decision, no Terraform change) | 1 worker task for <= 0.5 h, Voyage for the 300 enqueued texts (inside the 10,000-vector cap), SQS | $0.03 | $0.30 |
| F (one poison message to the DLQ and back) | SQS, one worker task minutes | $0.01 | $0.10 |
| B (~50k works, managed scaling, <= 3 nodes) | EMR: <= 2 x $0.579 = $1.16; ER as in A ($0.40); loader; Neptune bulk-load I/O for a graph that may be large (about 1.1M author-pair occurrences before the team-size cap and dedup; see the dataset report): UNKNOWN until A is measured, provisionally $3.00; Voyage for <= 10,000 vectors (about 2M tokens, $0.04) | $2.50-4.50 | $5.00, re-set from A's measured Neptune I/O before B's record is signed |
| E (graph-only vs vectors-only vs fused; ablation: one fused query per question, the per-source and fused lists scored separately; answers kept as Phase 16 raw input) | 30 labelled questions plus about 5-10 abstention questions | $0.10 | $1.00 (stop rule on the model call log) |
| D (1/5/10/20 clients) | `maxTotalQueries` 200 in all; typical $0.003 per query; API scale-out to 3 tasks; the cost gate reserves the worst case $0.11 per query in flight | $0.60 | $3.00 (human decision) |
| Teardown + inventory | read-only calls | $0 | - |
| Idle stack (section 3) | 11.5 h | $2.30 | $3.00 (stop rule below) |
| Demo block (2.5 h of idle stack, inside the idle line above) | counted in the idle line | - | - |
| Reserve | billing lag, unpriced items, a rerun of A or B | - | 30% of the sum of caps above |

Sum of caps (without reserve): $14.55 (deploy 0.50, staging 0.05, A 1.60, C 0.30, F 0.10, B 5.00, E 1.00, D 3.00, idle 3.00). With a 30% reserve: about $18.92. Typical total about $6.50-9.50.

With `R` = $22.49 the plan fits: caps with reserve about $18.92, leaving about $3.57 unallocated (kept, not spent, for Phases 16-17 and any human-approved rerun). Phase 16 needs no live stack: E captures its raw inputs during the window.

If `R` < $17, the plan is cut in this order before anything runs, and the human is told first (start prompt: stop and ask before running smaller): (1) D reduced to three levels (1/5/10) and `maxTotalQueries` 100; (2) E retrieval-only; (3) the reserve reduced to 20%. A, B and the vector ingestion and retrieval are never cut, because the professor's approval requires them.

## 5. Stop rules

1. Before each experiment: running cost = `S` + the Phase 15 ledger so far (AWS resource-hours x price + model call logs). If running cost + that experiment's cap > $25 - reserve, stop and ask.
2. B's cap is re-computed from A's measured Neptune I/O, EMR step durations and edge count, scaled by the measured pair-count ratio, before the human signs B's record.
3. Budget alerts (AWS only): recreated by the full apply; thresholds set in the gitignored `*.local.tfvars` to S + 0.5 x R, S + 0.75 x R and S + 0.9 x R (rounded to whole dollars; with S = $2.01 and R = $22.49: $13, $19, $22), because the monthly budgets count month-to-date from 1 November and a threshold already passed alerts once at the first refresh. Anthropic and Voyage are tracked from the call logs and consoles, not by AWS Budgets.
4. Same-day teardown: if the window passes 13 h (the 11.5 h plan, slack included, plus 1.5 h), pause the remaining experiments and tear down; resume needs a new deploy record.

## 6. Open decisions for the human

- V-1 DECIDED (human, 2026-11-20): at most 10,000 real vectors in all: A 1,000, C 300, F 3, B 8,600 (9,903). A and B use the loader's capped-run mode (P15-WO-15: a deterministic subset that COMPLETEs; the rest counted as withheld by the cap).
- V-2 DECIDED: E is the ablation above (answers kept for Phase 16).
- V-3 DECIDED: reserve 30%.
