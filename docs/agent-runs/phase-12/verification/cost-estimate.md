# Phase 12 cost estimate (orchestrator, P12-WO-03, 2026-11-16; final configuration added 2026-11-17)

## Final configuration (after P12-WO-02b and P12-REPAIR-01 to -05), estimate of record

Same rates and limits as below. Changes since the first estimate: the ALB is internal behind a CloudFront VPC origin (no ALB public IPv4); the API service runs at least 1 task (item 29); an embedding worker service exists at 0 tasks; one-off batch tasks run through a Step Functions state machine.

| Resource | Default | $/hour |
|---|---|---|
| Neptune writer, 1 x db.t4g.medium (U) | always on while up | 0.093 |
| Internal ALB, 2 AZs, about 1 LCU | always on | 0.031 |
| API service, 1 x 0.25 vCPU / 1 GiB ARM64 Fargate, plus its public IPv4 | `api_min_tasks` 1 | 0.017 |
| Secrets Manager, 3 secrets | | 0.002 |
| CloudWatch alarms beyond the 10 free (about 5 more at about $0.10/month each, U), 3 dashboards (free tier, U) | | 0.001 |
| CloudFront (free tier), DynamoDB on-demand, S3, S3 Vectors, ECR, SQS (free tier, U), EventBridge, Step Functions idle, gateway endpoints | storage and requests | about 0.000-0.005 |
| **Total while up, idle (no traffic, no worker, no batch, no EMR)** | | **about $0.145/hour, about $3.5 per idle day** |
| Each extra API task (autoscaling up to 3) or embedding worker (up to 2) | | +0.017 each |
| One-off batch task while running (0.25-0.5 vCPU) plus batch state machine transitions (about +$0.009/hour) | per run | about 0.02-0.04 |
| EMR pipeline run, 1 primary + 1 core m6g.xlarge (U), bounded at 3600 s | per run | about 0.39 (about $0.40 worst case per run; 3 nodes about $0.58) |

With the $25 cap, an idle stack uses the whole cap in about 7 days; plan short live windows and run `cleanup.sh` between them. Nothing deployed costs $0.

## First estimate (2026-11-16, before the amendments; superseded)

Estimate only, from public list prices (`public-pricing-2026-11-16.md`) and the resource inventory in `../agent-reports/p12-wo-02-infra-engineer-report.md` (counted from code; the plan has not run). us-east-1, on-demand, before credits and before any free tier. Unverified rates are marked (U). The estimate uses the upper figure where sources disagree. No AWS account call was made for it.

## Per hour while the stack is up

| Resource | Default | Rate | $/hour |
|---|---|---|---|
| Neptune writer | 1 x db.t4g.medium | $0.073-0.093/hour (U) | 0.093 |
| ALB | 1, 2 AZs | $0.0225/hour + about 1 LCU at $0.008 | 0.031 |
| Public IPv4 for the ALB | 2 | $0.005/hour each | 0.010 |
| Fargate service task (only with `runtime_service_enabled = true`) | 1 x 0.25 vCPU / 1 GiB ARM64 | $0.03238/vCPU-hour + $0.00356/GB-hour | 0.012 |
| Public IPv4 for the task | 1 | $0.005/hour | 0.005 |
| Secrets Manager | 3 secrets | $0.40/secret/month | 0.002 |
| CloudFront | 1 distribution | always-free tier: 1 TB out and 10M requests per month | 0.000 |
| DynamoDB (18 on-demand tables, PITR on 14), S3 (7 buckets), S3 Vectors (1 bucket, 5 indexes), ECR, log groups (3 days), 3 dashboards, 8 alarms, Step Functions, gateway endpoints | storage and requests only | GB-month or per-request rates; the first 3 dashboards and 10 alarms are in the CloudWatch free tier (U) | about 0.000-0.005 at course data sizes |
| **Total, service off (Terraform default)** | | | **about $0.14/hour** |
| **Total, service on, 1 task** | | | **about $0.15/hour** |
| Each extra service task (autoscaling up to 3) | | | +$0.017/hour |

## Per idle day (stack up, no traffic)

- Service off: about $3.3/day. Service on with 1 task: about $3.7/day. Neptune is about $2.2/day of that, the ALB and its addresses about $1.0/day.
- With the $25 cap, an idle stack uses the whole cap in about 7 days. The plan is one or two short live windows, then `cleanup.sh`.
- Nothing deployed: $0 (the course environment's cleanup mode removes every resource; the imported read-only role is kept and costs nothing).

## Per pipeline run (Step Functions EMR workflow)

- Default: 1 primary + 1 core m6g.xlarge, on-demand. EC2 about $0.154/hour plus EMR fee about $0.039/hour per node (both U), so about $0.39/hour for the cluster, plus EBS. The Terraform precondition bounds one execution at 3600 s, so about $0.40 worst case per run; 3 nodes about $0.58.
- One-off Fargate tasks (loader 0.5 vCPU / 2 GiB, embedding 0.25 / 1, entity resolution 0.5 / 2): $0.01-0.03/hour each while running, plus $0.005/hour for the public IPv4.
- Step Functions: a few dozen state transitions per run, inside the 4,000 free transitions per month.

## High-cost resources

1. Neptune db.t4g.medium: largest standing cost; the only rate here not read from AWS (U). A classmate measured about $0.30/hour for a whole live session including Neptune, so real totals are likely above this list-price sum.
2. EMR cluster: largest per-run cost; bounded by the state machine timeout and the 3-node limit.
3. ALB plus public IPv4: standing cost about $1/day.
4. Excluded by design: NAT gateway (about $0.045/hour plus data processing), interface endpoints ($0.01/hour/AZ each, U), customer-managed KMS keys ($1/key/month), WAF ($5/month plus rules), OpenSearch.

Not in AWS (tracked in the cost ledger): Anthropic claude-haiku-5-5 and Voyage voyage-4-lite usage.

Limits: list prices only; data transfer, LCU spikes, Neptune I/O and storage growth, CloudWatch Logs ingestion ($0.50/GB, U) and billing lag are not modeled. The Neptune free trial for new Neptune users (mentioned on the Neptune pricing page) is not assumed, and course rules count credit-covered usage anyway.
