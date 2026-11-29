# Phase 17 redeploy cleanup approval: tear down the course environment

approval: cleanup
environment: course
destroy-count: 251
data-loss-acknowledged: yes

## What this approves

One run of `scripts/cleanup.sh --env course --execute --approval-record docs/agent-runs/phase-17/human-gate-cleanup-course-2026-11-29.md`, ONLY after I have said in chat that the demonstration is recorded, and before the window's latest end (2026-11-29T15:31Z, 09:31 CST). It destroys every resource in the course Terraform state except the hand-made read-only role, its policy attachment and its inline policy.

- **Preview.** Read-only list mode ran on 2026-11-29 at 10:12:36Z (UTC) as `ScholarChainReadOnly`, right after the full apply. Run directory `target/cleanup/course-20261129T101236Z/`; redacted copies in `docs/agent-runs/phase-17/verification/p17-redeploy/cleanup-list-20261129T101236Z/`. It printed `DESTROY count: 251` ("Plan: 0 to add, 0 to change, 251 to destroy"; 247 from the full apply plus the 4 ECR resources of the bootstrap) and "nothing changed". KEEP: `module.foundation.aws_iam_role.readonly`, `aws_iam_role_policy_attachment.readonly`, `aws_iam_role_policy.readonly_s3vectors`.
- **Why the count stays 251.** The later image-only deploy and the two rollbacks replace task definitions and update services; they create or remove no address, so the count does not change. If any later apply changes the count, `--execute` refuses (it compares the count before any state change) and I write a new record.
- **What is lost.** The loaded sample graph (Neptune, no final snapshot), the DynamoDB tables, S3 Vectors and the seven buckets with their objects (the preserved prefixes `evidence/` and `log-exports/` are downloaded first to `target/cleanup/<run>/preserved/`), the ECR images, the three Secrets Manager entries (no recovery window), the budgets and alarms. The evidence that counts is committed in git.
- **Inventory.** Before `--execute` I run the tagged-resource inventory (`aws resourcegroupstaggingapi get-resources --region us-east-1 --tag-filters Key=Project,Values=ScholarChain Key=Environment,Values=course`) and list mode again; after it, the same inventory and the Terraform state list. Then `scripts/cleanup.sh --env course --anthropic-secret` (list mode) to confirm no key entry is left.

## My checks

- [x] The destroy count above is the one list mode printed.
- [x] I accept the data loss listed above.
- [x] I run `--execute` myself as `AWS_PROFILE=scholarchain-tf`, without the exported read-only keys, only after the recording is done.
- [x] No pipeline execution, batch-task execution, EMR cluster or one-off task is running when I execute (the script refuses otherwise).

Approved by: Kim Ngan Tran
Date: 2026-11-29
