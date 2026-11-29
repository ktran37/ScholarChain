# Full plan review, `188caf2` image, Phase 17 redeploy (orchestrator, 2026-11-29)

Plan `target/plans/course/course-188caf218b81-infra-20261129T093400Z.tfplan`, sha256 `b2bfec58dce5280b39d4a5cf4ffb1c645c02ec545124fc87af4c9a18918c4347` (recomputed by the orchestrator: equal), made 2026-11-29T09:34Z by `plan.sh` as `ScholarChainReadOnly` from a clean tree at HEAD `a0eecec` (docs-only descendant of `da9fe95`, itself docs-only on `188caf2`), `--image-tag 188caf218b81acdd4dc3d9f68e61c3dfa45fdb32`, `--var-file course.local.tfvars`. Redacted plan record and log beside this file (home path, account ID, e-mail address redacted; AWS's public ELB account 127311923021 kept).

## Counts

| | Count |
|---|---|
| create | 247 |
| update / replace / delete | 0 / 0 / 0 |
| import (no-op) | 3: `module.foundation.aws_iam_role.readonly`, `aws_iam_role_policy.readonly_s3vectors`, `aws_iam_role_policy_attachment.readonly` (the hand-made read-only role, kept by cleanup; same as Phase 15) |
| destructive, scale-down, task-definition replacements | 0, 0, 0 |
| IAM changes | 31 creates (14 roles, 14 inline policies, 1 attachment, 1 instance profile, 1 service-linked role) |
| stateful creates | 48 (7 S3 buckets, 19 DynamoDB tables, 3 Secrets Manager entries, Neptune cluster and writer, 2 SQS queues, 5 S3 Vectors indexes and the vector bucket, 9 log groups) |

Against Phase 15 (242 destroyed at its teardown): the difference is the graph service of P10-LATE-01 (ECS service, task definition, target group, listener rule, scaling target and policy, latency alarm) and the three imports, which are not destroyed.

## Call-outs for the human

1. **Security change: deployer `ReadRuntimeServices` widening (P10-LATE-01b).** `module.identity.aws_iam_role_policy.deployer` is created with the statement `{ Sid = "ReadRuntimeServices", Effect = "Allow", Action = ["ecs:DescribeServices"], Resource = [var.api_service_arn, var.graph_service_arn] }` (`infra/terraform/modules/identity/main.tf:117`). The policy text is "known after apply" in the plan because it embeds the two service ARNs; the offline test `modules/identity/tests/offline.tftest.hcl:129-131` asserts exactly one statement holds `ecs:DescribeServices`, on those two ARNs only. Read-only, two services only; before P10-LATE-01b it named the API service alone. `deploy.sh` and `rollback.sh` need it to wait for and check the graph service.
2. **Services task definition replacement: none in this plan** (everything is a create). It is expected in the image-only plan to `da9fe95` (step 11) and in both rollback plans (the five image-following task definitions plus the graph task definition, the services updated, the batch state machine's `definition`).
3. **Shape as reviewed:** ECS services `services` (desired 1), `graph` (desired 1), `embedding-worker` (desired 0); task sizes services and graph 256 CPU / 1024 MiB ARM, loader 2048 / 16384, entity resolution 4096 / 30720 (on demand only); Neptune writer `db.t4g.medium`; budgets $25 with alerts $13, $19, $22 (`course.local.tfvars`); 15 alarms, 3 dashboards; CloudFront with a VPC origin to the internal ALB; no NAT gateway; S3 and DynamoDB gateway endpoints.

## Cost of what is created (public prices, `target/p17-redeploy/redeploy-plan.md` section 2)

| Created | While up |
|---|---|
| Neptune cluster + writer db.t4g.medium | $0.093/h; storage $0.10/GB-month and I/O $0.20 per million (small) |
| ALB (internal) | $0.0225/h + LCU $0.008/h |
| ECS `services` and `graph`, 1 task each (0.25 vCPU / 1 GB ARM) + one public IPv4 each | 2 x ($0.0117 + $0.005) = $0.0334/h |
| ECS `embedding-worker` | $0 at 0 tasks |
| CloudFront distribution and VPC origin | $0 inside the always-free tier; VPC origins free |
| 3 Secrets Manager entries | 3 x $0.40/month = $0.0017/h |
| 15 alarms (+ target-tracking alarms), 3 dashboards, 9 log groups | about $0.003/h; dashboards inside the 3 free; logs $0.50/GB ingested |
| 19 DynamoDB tables (on demand), 7 S3 buckets, S3 Vectors bucket and 5 indexes, SQS, SNS, Step Functions, EventBridge, VPC, subnets, gateway endpoints, IAM, budgets | $0 idle (per request or per GB, small here) |
| **Idle total** | **about $0.16/h** (planned $0.20/h) |

Not created by this plan: no EMR cluster (only roles and the state machine), no batch task (one-off, priced in its record).

## Verdict

No surprise: 0 destructive, 0 scale-down, the 3 imports are the kept read-only role. The one security change is item 1, for the human to accept in R2.
