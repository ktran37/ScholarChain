# Phase 15 inventory after cleanup (2026-11-23)

This covers row 15 of the experiments README plan: the inventory after cleanup, and an explanation of every retained resource. The human ran every command, read-only, as `scholarchain-readonly` in us-east-1, after the teardown (`target/cleanup/course-20261123T004646Z/`: "242 destroyed", "cleanup complete; ScholarChainReadOnly kept").

## Evidence

| File | Command | Result |
|---|---|---|
| `terraform-state-list.txt` | `terraform -chdir=infra/terraform/envs/course state list` (local state only) | **0 resources** in the Terraform state |
| `cleanup-list-mode.redacted.txt` | `scripts/cleanup.sh --env course` (list mode, read-only role session) | "::fail:: no image_tag output: nothing is deployed in course". List mode has nothing to plan, because nothing is deployed. |
| `tagged-resources.redacted.json` | `aws resourcegroupstaggingapi get-resources --region us-east-1` | 92 entries, all tagged `Project=ScholarChain`, `Environment=course` (80 `ManagedBy=terraform`, 12 `ManagedBy=step-functions`). The account ID is masked. |

The human also ran these three read-only status checks. Their output is quoted here because it was printed to the terminal only:

- `aws ecs describe-clusters --clusters scholarchain-course`: `scholarchain-course` **INACTIVE**.
- `aws emr list-clusters --active`: **0** active clusters.
- `aws ec2 describe-vpc-endpoints --filters Name=tag:Project,Values=ScholarChain`: **no endpoints** (empty result).

## Every tagged entry explained

| Count | Type | State | Cost |
|---|---|---|---|
| 75 | ECS task definitions (old revisions) | deregistered by the destroy; AWS keeps INACTIVE task definitions listed | none |
| 12 | EMR clusters (A and B runs) | terminated; `list-clusters --active` returns 0, and AWS keeps terminated clusters visible for about two months | none |
| 2 | ECS services (`services`, `embedding-worker`) | deleted with their cluster, which is INACTIVE | none |
| 1 | ECS cluster `scholarchain-course` | INACTIVE (see the check above) | none |
| 2 | VPC endpoints (S3 and DynamoDB gateway endpoints) | `describe-vpc-endpoints` finds none, and their VPC was destroyed, so these are stale entries in the tag index | none; gateway endpoints are free in any case |

**Retained on purpose:** the hand-made `ScholarChainReadOnly` IAM role and its policies. They carry `prevent_destroy` and are kept in AWS for read-only inspection; IAM roles are free. The role does not appear in the tagged list.

**No live, billable resource of the stack remains.**

## Gap

The plan's row 12, an inventory **before** cleanup, was only partly done:
- list mode ran (`target/cleanup/course-20261123T004419Z/`, DESTROY count 242);
- `aws resourcegroupstaggingapi get-resources` was **not** run before cleanup, and that cannot be done after the fact.

The 242-address destroy list in the signed cleanup record (`human-gate-cleanup-course-2026-11-23.md`) and the apply ("242 destroyed") stand in for it.
