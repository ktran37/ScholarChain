# Phase 15 commit plan (DRAFT for the human; nothing is committed until the human approves)

Rules applied: README "Git logistics" (phase and owning agents in each subject, stage by path, never `git add -A`, no secrets, no Terraform state, no `target/`, no `datasets/.cache/`, no history rewrite); prompt amendment 6 (blocker fixes committed, then the manifests committed, then the human signs `human-gate-experiment-<id>.md` quoting the manifest sha256 at HEAD and the `git-sha`). Precondition: the orchestrator's combined `sbt check` on this exact tree is green (log copied to `verification/test-logs/`).

Every commit message ends with the line `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Commit 1: offline preparation (code, infra, scripts, data tooling, evidence)

Stage by path:

- `.gitignore`
- `datasets/dataset-manifest.yaml`, `datasets/scripts/fetch_dblp_sample.py`, `datasets/scripts/validate_manifest.py`, `datasets/scripts/test_fetch_dblp_range.py` (NOT `datasets/.cache/`, which is gitignored)
- `infra/terraform/` (modified files only; no state, no `*.local.tfvars`)
- `modules/core/`, `modules/hadoop/`, `modules/storage-api/`, `modules/storage/`, `modules/services/`, `modules/rag/`, `modules/spark/` (including `modules/spark/conf/course/`)
- `scripts/`
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/P13bSourceBoundarySpec.scala`
- `docs/agent-runs/phase-15/` (prompt, run-status, work orders, condensed agent reports, reviews, verification incl. test logs and the ER heap sweep, drafts). No `human-gate*.md` exists yet.

Subject:

`phase-15 hadoop-engineer, dataset-engineer, infra-engineer, build-engineer, domain-engineer, storage-engineer, service-engineer, rag-engineer, spark-engineer, test-engineer: offline preparation for the Phase 15 experiments`

Body (one line per owner): hadoop-engineer phase4-jsonl export next to the EMR output, streaming two-pass export (WO-01, 01a, 01b); dataset-engineer approved Range fetch and the 10,500 / 50,000-work DBLP prefixes (WO-03, 03a); infra-engineer capacity modes, DBLP staging, attempt ledger, bigger ER task, EvidenceLookup table and grant, Spark step inputs, staged-input checksums, render helper, batch flag (WO-06, 06a, 06b, 09, 10, 16, 16a, 16b, 18); build-engineer `/build/` gitignore (WO-08); domain-engineer optional evidenceLookup config and key (WO-11); storage-engineer lease release, batched Voyage calls, EvidenceLookup schema, write rule amendment, capped vector run (WO-04, 04a, 13, 15); service-engineer batch wiring, ER input limit, shared evidence lookup, `--vector-cap` (WO-05, 05a, 14, 18); rag-engineer and service-engineer run-ID goldens (WO-12); spark-engineer cloud configuration documents (WO-17); test-engineer reviewed host entry; code-reviewer reviews in `docs/agent-runs/phase-15/reviews/`.

## Commit 2: experiment manifests and scripts

Stage by path: `experiments/`, `load-tests/` (raw output lives in gitignored `target/experiments/`; none exists yet).

Subject: `phase-15 experiment-engineer: experiment manifests A1-A4, B1-B4, C, D, E, F, collectors and offline tests`

## After the commits (human)

1. Re-read the spend to date once more; the orchestrator updates the budget plan if it changed.
2. The orchestrator drafts (in `drafts/`, never as a `human-gate*.md`) the deploy plan from a fresh `scripts/plan.sh` and proposals for `human-gate-deploy-*`, the staging records, and `human-gate-experiment-p15-a1-hadoop-10k.md` quoting the manifest sha256 at HEAD and the `git-sha`; the human writes and commits the records.
3. Human: `terraform apply`; deploy-engineer: `deploy.sh` and `smoke-test.sh` (the image must carry `--vector-cap`).
4. Human: staging steps, then A1 with `run-experiment.sh --execute`.

Commit rule from here on (`experiments/README.md`): commit after each record or redaction, before the next stage; no `sbt clean` on the experiment day.
