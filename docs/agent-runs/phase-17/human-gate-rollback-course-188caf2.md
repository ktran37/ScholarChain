# Phase 17 redeploy approval: live rollback to 188caf2 (goal 2, leg 1)

approval: rollback
environment: course
target-sha: 188caf218b81acdd4dc3d9f68e61c3dfa45fdb32
allow-missing-batch-image: no
estimated-cost-usd: 0.05
max-cost-usd: 0.50

## What this approves

One run of `scripts/rollback.sh --env course --to-sha 188caf218b81acdd4dc3d9f68e61c3dfa45fdb32 --approval-record docs/agent-runs/phase-17/human-gate-rollback-course-188caf2.md --var-file infra/terraform/envs/course/course.local.tfvars --skip-smoke --execute`, after the image-only deploy to `da9fe95` passed its smoke test. It is the first live rollback of the project (README D14; `rollback.sh` had run offline only). Decision D1 (chat, 2026-11-29): the target is `188caf2` because it is the only earlier commit with images in ECR (pushed by the full deploy) that `deploy.sh` accepted at this HEAD; any commit before `b3466a9` has no graph role and would fail smoke step 4b. `188caf2` and `da9fe95` have the same code, so this proves the mechanism (no-drift plan, image-tag-only rollback plan, new task-definition revisions, image digests, revision check, smoke), not a behaviour change.

What the script does first: it looks up `services:188caf2…` and `batch:188caf2…` read-only (both were pushed by the full deploy; a missing tag is refused); plans HEAD at the deployed `image_tag` and refuses unless that plan changes nothing; then plans the rollback and refuses anything outside the eight image-tag changes; applies; waits for the API and graph services; checks the revision. `--skip-smoke` because its built-in smoke uses the default question, which this sample cannot answer; I run the smoke test by hand right after:

`AWS_PROFILE=scholarchain-tf scripts/smoke-test.sh --env course --question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --year-from 1996 --year-to 2009 --no-topic`

Loader rule (P13B-R4-05): `188caf2` is after `storage-loader/10`, and no loader run is open at this point (the sample load ended before the image-only deploy).

## Cost

Task replacement minutes ($0.0167/h per extra task) and one smoke query (audited $0.0056, worst case $0.11). Estimate $0.05; maximum accepted $0.50.

## My checks

- [x] The target SHA is `188caf2`, as decided in D1; both its images are in ECR (pushed by the full deploy).
- [x] No loader run is open.
- [x] I run the rollback and the smoke test myself with `AWS_PROFILE=scholarchain-tf`, without the exported read-only keys, inside the live window (latest end 2026-11-29T15:31Z).

Approved by: Kim Ngan Tran
Date: 2026-11-29
