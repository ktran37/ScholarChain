# Phase 15 staging approval: DBLP prefix for Experiment A (~10,500 works)

approval: stage-input
environment: course
object: dblp-2026-11-01-head-496732.xml
sha256: 8fbededa485f1415ea13f98b7130b1c518be993d786b88a3bcb4ab3f15c61280
bytes: 4446033

## What this approves

One create-only upload by `scripts/stage-dblp-prefix.sh` (staging step 8, `scripts/README.md` "Staging before Experiment A") of the local prefix file `datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml` (gitignored; `dblp-head-extract/1` prefix of the pinned DBLP release 2026-11-01, CC0) to `s3://<artifact bucket>/bounded-run/course/inputs/dblp/dblp-2026-11-01-head-496732.xml`.

## My checks

- [x] sha256 and bytes above recomputed by the orchestrator on 2026-11-21 (`shasum -a 256`, `stat -f %z`) and equal to the A1 manifest (`resourceLimits.datasetObjectSha256`, `datasetObjectBytes`) and to `scripts/README.md` step 8.
- [x] Cost: one S3 PUT of 4.4 MB, below $0.01 (staging line of `drafts/budget-plan.md`, cap $0.05 for A and B together). The object expires 14 days after upload (`bounded-run/` lifecycle).
- [x] I run the dry run first (`scripts/stage-dblp-prefix.sh --env course --file datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml --object dblp-2026-11-01-head-496732.xml`) and check that the record lines it prints equal the three lines above; then the same command with `--approval-record docs/agent-runs/phase-15/human-gate-stage-p15-a.md --execute`, with `SC_ARTIFACT_BUCKET` set from `terraform output` and `SC_AWS_REGION=us-east-1`, with my own credentials (the deployment role has no `s3:PutObject`).

Approved by: Kim Ngan Tran
Date: 2026-11-21
