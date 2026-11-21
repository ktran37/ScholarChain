# Phase 15 signing list (orchestrator, 2026-11-21)

Every record is written by the human. Each proposal below is a ticked draft: the human reads it, copies it to the record name, edits what they disagree with, fills "Approved by" and "Date", and commits it. Agents never write a `human-gate*.md` (the guard blocks it). Records go in `docs/agent-runs/phase-15/`. Committing them changes only `docs/agent-runs/`, so every git-sha below stays valid.

## Round 1: sign now

| # | Proposal (drafts/) | Record to create | Used by |
|---|---|---|---|
| 1 | `deploy-bootstrap-777183d-approval-proposal.md` | `human-gate-deploy-bootstrap-777183d.md` | `deploy.sh` (bootstrap apply) |
| 2 | `stage-p15-a-approval-proposal.md` | `human-gate-stage-p15-a.md` | `stage-dblp-prefix.sh` (A prefix) |
| 3 | `stage-p15-b-approval-proposal.md` | `human-gate-stage-p15-b.md` | `stage-dblp-prefix.sh` (B prefix; may wait until before B1) |
| 4 | `pipeline-p15-a-hadoop-approval-proposal.md` | `human-gate-pipeline-p15-a-hadoop.md` | A1's `run-bounded-pipeline.sh` |
| 5 | `experiment-p15-a1-hadoop-10k-approval-proposal.md` | `human-gate-experiment-p15-a1-hadoop-10k.md` | `run-experiment.sh` (A1) |

Records 2-5 do nothing until the stack is up; signing them now saves a round trip. If you would rather sign them after the deploy, do only record 1 now.

```bash
cd docs/agent-runs/phase-15
cp drafts/deploy-bootstrap-777183d-approval-proposal.md human-gate-deploy-bootstrap-777183d.md
cp drafts/stage-p15-a-approval-proposal.md human-gate-stage-p15-a.md
cp drafts/stage-p15-b-approval-proposal.md human-gate-stage-p15-b.md
cp drafts/pipeline-p15-a-hadoop-approval-proposal.md human-gate-pipeline-p15-a-hadoop.md
cp drafts/experiment-p15-a1-hadoop-10k-approval-proposal.md human-gate-experiment-p15-a1-hadoop-10k.md
open -e human-gate-*.md    # fill Approved by / Date, change anything you disagree with
```

Check the plan checksum yourself (record 1):

```bash
shasum -a 256 target/plans/course/course-777183d9820b-bootstrap-20261121T134100Z.tfplan
```

Commit (one commit, by path; the drafts, the plan evidence and the run-status log go with it, so the tree is clean for `deploy.sh`). Ask the orchestrator to do it, or run:

```bash
git add docs/agent-runs/phase-15/human-gate-*.md docs/agent-runs/phase-15/drafts/ docs/agent-runs/phase-15/verification/plan-bootstrap-777183d/ docs/agent-runs/phase-15/run-status.md
git commit -m "phase-15 human: bootstrap deploy, staging, A1 pipeline and A1 experiment approval records"
```

## Round 2: after the bootstrap apply

1. Bootstrap apply (human, a terminal WITHOUT the exported read-only keys):
   `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file target/plans/course/course-777183d9820b-bootstrap-20261121T134100Z.tfplan --approval-record docs/agent-runs/phase-15/human-gate-deploy-bootstrap-777183d.md --execute`
2. Add `budget_alert_thresholds_usd = [13, 19, 22]` to `course.local.tfvars` (`drafts/budget-alert-thresholds.md`).
3. Full plan (human, read-only keys exported in a separate tab, as for the bootstrap plan):
   `AWS_REGION=us-east-1 scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars`
4. The orchestrator checks and redacts the plan and drafts `deploy-full-<sha>-approval-proposal.md` (plan sha256, add count). You sign `human-gate-deploy-full-<sha>.md` and commit it.
5. Full deploy with `--push-image` (the image is built at the approved commit, so it carries BatchMain `--vector-cap`), then `smoke-test.sh`.

## Round 3: staging and A1

Staging steps 0-8 of `scripts/README.md` "Staging before Experiment A" (your own credentials), then the A1 dry run, then `run-experiment.sh ... --execute`. Before A3, step 7 (render the Spark configuration with `scripts/render-spark-config.sh`; it needs the full apply's outputs, so its rendered sha256 is known only then). Records for A2, A3 and A4 are signed one at a time after the previous stage.
