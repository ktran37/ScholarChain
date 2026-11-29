# Phase 17 redeploy approval: roll forward to da9fe95 (goal 2, leg 2)

approval: rollback
environment: course
target-sha: da9fe953fb80d7a055ca9d3f69fa50565547cb29
allow-missing-batch-image: no
estimated-cost-usd: 0.05
max-cost-usd: 0.50

## What this approves

One run of `scripts/rollback.sh --env course --to-sha da9fe953fb80d7a055ca9d3f69fa50565547cb29 --approval-record docs/agent-runs/phase-17/human-gate-rollback-course-da9fe95.md --var-file infra/terraform/envs/course/course.local.tfvars --skip-smoke --execute`, after the rollback to `188caf2` (`human-gate-rollback-course-188caf2.md`) and its smoke test. It returns the stack to `da9fe95`, the commit the redeploy is from, with the same image-tag-only mechanism (both `da9fe95` images were pushed by the image-only deploy). Then the smoke test by hand:

`AWS_PROFILE=scholarchain-tf scripts/smoke-test.sh --env course --question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --year-from 1996 --year-to 2009 --no-topic`

The same refusals apply as for leg 1: no-drift plan at the deployed `image_tag` (then `188caf2`) must be empty; the rollback plan may contain only the image-tag changes.

## Cost

As leg 1: estimate $0.05; maximum accepted $0.50.

## My checks

- [x] The target SHA is `da9fe95`; both its images are in ECR (pushed by the image-only deploy).
- [x] No loader run is open.
- [x] I run it myself with `AWS_PROFILE=scholarchain-tf`, without the exported read-only keys, inside the live window (latest end 2026-11-29T15:31Z).

Approved by: Kim Ngan Tran
Date: 2026-11-29