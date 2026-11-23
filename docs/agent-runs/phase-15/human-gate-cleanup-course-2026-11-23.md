# Phase 15 cleanup approval: tear down the course environment

approval: cleanup
environment: course
destroy-count: 242
data-loss-acknowledged: yes

## What this approves

This record approves one run of `scripts/cleanup.sh --env course --execute` at HEAD `eb18836` or later, with no change to `scripts/cleanup.sh`. The run destroys every resource in the course Terraform state except the hand-made read-only role, its policy attachment and its inline policy. This is the end-of-phase teardown after Experiments A–F, including B4's completion at 00:39Z on 2026-11-23.

- **Preview.** Read-only list mode ran on 2026-11-23 at about 00:44Z (UTC) as `ScholarChainReadOnly`, through the exported read-only session. Run directory: `target/cleanup/course-20261123T004419Z/`.
  - It printed `DESTROY count: 242` and "nothing changed".
  - The KEEP lines are `module.foundation.aws_iam_role.readonly`, `aws_iam_role_policy_attachment.readonly` and `aws_iam_role_policy.readonly_s3vectors`.
  - The count is one more than Phase 14's 241; the Phase 15 changes added resources.
- **Safeguards in `--execute`.** It stops before any change unless its own preview gives the same 242 addresses. It stops again before the apply unless the real destroy plan matches those addresses in count and name and deletes no `ScholarChainReadOnly` role or attachment.

## What is destroyed, with its data (cleanup mode, `cleanup_mode = true`)

- The Neptune cluster and its writer instance (`db.r6g.large`, **no final snapshot**): A's and B's loaded graphs.
- 7 S3 buckets **with every object**: raw, curated, graph, rag, artifact, logs and reports. This includes the Hadoop, ER and Spark outputs of A and B.
- The S3 Vectors bucket and its 5 indexes: all embeddings, including B's 8,397.
- The DynamoDB tables: run ledger, evidence, jobs, idempotency, the per-researcher tables and the rest.
- 3 Secrets Manager entries (API token, Anthropic, Voyage), **deleted with no recovery window**.
- 2 ECR repositories **with their images**, and the CloudWatch log groups (task logs).
- Also destroyed:
  - 2 SQS queues and their messages;
  - the CloudFront distribution, load balancer, ECS cluster and services;
  - Step Functions, VPC and networking;
  - the stack's IAM roles and policies;
  - the SNS alert topic and e-mail subscription;
  - the **2 AWS budgets**.

## What is kept

- The local Terraform state `infra/terraform/envs/course/terraform.tfstate` and its backup. Afterwards the state holds no resources.
- The `ScholarChainReadOnly` role and its policies, in AWS (removed from state only).
- `s3://<reports bucket>/evidence/` and `s3://<reports bucket>/log-exports/`, if they hold objects. `--execute` downloads them to `target/cleanup/<run>/preserved/` and checks the object counts **before** any state change.
- The committed Phase 15 evidence under `docs/agent-runs/phase-15/verification/`: the redacted raw copies of A–F, the B4 diagnosis and the B4 rerun.
- This run's logs and plans under `target/cleanup/<run>/`.

## After the teardown

- Revert `infra/terraform/envs/course/course.tfvars` to `neptune_instance_class = "db.t4g.medium"` (P15-WO-51 condition C4). This is a commit only, with no apply.
- Read the bill again once it catches up (AWS lags about 24 h). After teardown the stack costs nothing further, except for the kept read-only role, which is free.

## My checks

- [x] I ran list mode myself. It printed `DESTROY count: 242` and "nothing changed", and exited 0.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] I accept that the data above is destroyed and cannot be recovered. The results needed for the write-up are already committed as redacted evidence.
- [x] I have read "Teardown recovery" in `infra/terraform/README.md` and know what to do if `--execute` stops partway.
- [x] Apply path: I run `scripts/cleanup.sh --env course --execute --approval-record docs/agent-runs/phase-15/human-gate-cleanup-course-2026-11-23.md` myself with `AWS_PROFILE=scholarchain-tf` (my own credentials, after unsetting any exported keys), not as `ScholarChainReadOnly`.

Approved by: Kim Ngan Tran
Date:2026-11-22
