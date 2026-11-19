# Phase 14 cleanup approval: tear down the course environment

approval: cleanup
environment: course
destroy-count: 241
data-loss-acknowledged: yes

## What this approves

Running `scripts/cleanup.sh --env course --execute` once, at commit `c582b2f` or later with no change to `scripts/cleanup.sh`, to destroy every resource in the course Terraform state except the hand-made read-only role and its policy attachment. This is the teardown decided in `human-gate.md` ("Tear down now").

- Preview: read-only list mode, 2026-11-19T14:19:58Z (UTC) as `ScholarChainReadOnly`, run directory `target/cleanup/course-20261119T141958Z/`. Exit 0; no running pipeline, EMR cluster or one-off task blocked it. The state copy lost exactly the two role addresses (`preview.state-rm.log`: "Successfully removed 2 resource instance(s)"; after-list equals expected). Plan: **0 to add, 0 to change, 241 to destroy**; printed `DESTROY count: 241`. Preview plan sha256 `7d0c779b…7850` (for reference only; the script checks count and addresses, not the hash).
- No `preview.tfstate*` copy was left in the run directory, and nothing new appeared in `infra/terraform/envs/course` (review condition C1).
- `--execute` stops before any change unless its own preview gives the same 241 addresses, and again before the apply unless the real destroy plan matches them in count and address and deletes no `ScholarChainReadOnly` role or attachment.

## What is destroyed, with its data (cleanup mode)

- Neptune cluster and writer instance (**no final snapshot**): the loaded graph.
- 7 S3 buckets **with every object** (raw, curated, graph, rag, artifact, logs, reports).
- S3 Vectors bucket and its 5 indexes (all embeddings).
- 18 DynamoDB tables (evidence, jobs, idempotency, leases and the rest).
- 3 Secrets Manager entries (API token, Anthropic, Voyage), **deleted with no recovery window**.
- 2 ECR repositories **with their images**; 9 CloudWatch log groups (the task logs).
- 2 SQS queues and their messages; the CloudFront distribution, load balancer, ECS cluster and services, Step Functions, VPC and networking, IAM roles and policies of the stack, the SNS alert topic and e-mail subscription, and the **2 AWS budgets** (the $10/$15/$20 alerts stop).

## What is kept

- The local Terraform state `infra/terraform/envs/course/terraform.tfstate` (and its backup); afterwards it holds no resources.
- The `ScholarChainReadOnly` role and its policy attachment, in AWS (removed from state only).
- `s3://<reports bucket>/evidence/` and `s3://<reports bucket>/log-exports/`: `--execute` downloads them to `target/cleanup/<run>/preserved/` and checks the object counts **before** any state change (the counts were printed in the PRESERVE lines of the preview).
- The Phase 14 evidence archive already committed in `docs/agent-runs/phase-14/verification/evidence-20261119T130329Z/`.
- This run's logs and plans under `target/cleanup/<run>/`.

## My checks

- [x] I ran list mode myself; it printed `DESTROY count: 241` and exited 0.
- [x] Target account `********8009` (masked) and Region `us-east-1`.
- [x] I accept that the data above is destroyed and cannot be recovered; Phase 15 rebuilds the stack from Terraform and reloads data.
- [x] I have read "Teardown recovery" in `infra/terraform/README.md` (review condition C3) and know what to do if `--execute` stops partway.
- [x] Apply path: I run `scripts/cleanup.sh --env course --execute` myself with `AWS_PROFILE=scholarchain-tf` (my own credentials, after `unset` of any exported keys), not as `ScholarChainReadOnly`.

Approved by: Kim Ngan Tran 
Date: 2026-11-19
