# Phase 15 staging approval: DBLP prefix for Experiment B (~50,000 works)

approval: stage-input
environment: course
object: dblp-2026-11-01-head-4340672.xml
sha256: 2411bd77c01eb120a914ea2074691b491b095e4e5821e523c7166cee55e660c9
bytes: 25315029

## What this approves

One create-only upload by `scripts/stage-dblp-prefix.sh` (staging step 9, `scripts/README.md` "Staging before Experiment A") of the local prefix file `datasets/.cache/dblp/extract/dblp-2026-11-01-head-4340672.xml` (gitignored; `dblp-head-extract/1` prefix of the pinned DBLP release 2026-11-01, CC0) to `s3://<artifact bucket>/bounded-run/course/inputs/dblp/dblp-2026-11-01-head-4340672.xml`. It may be staged together with A's prefix or later, before B1.

## My checks

- [x] sha256 and bytes above recomputed by the orchestrator on 2026-11-21 (`shasum -a 256`, `stat -f %z`) and equal to the B1 manifest (`resourceLimits.datasetObjectSha256`, `datasetObjectBytes`) and to `scripts/README.md` step 9.
- [x] Cost: one S3 PUT of 25 MB, below $0.01. The object expires 14 days after upload.
- [x] I run the dry run first and check its record lines equal the three lines above; then `--approval-record docs/agent-runs/phase-15/human-gate-stage-p15-b.md --execute` with my own credentials.

Approved by: Kim Ngan Tran
Date:2026-11-21
