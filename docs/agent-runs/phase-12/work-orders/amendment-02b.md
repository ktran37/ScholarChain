# P12-WO-02b (infra-engineer): second correction, items 13-32

Routed by the orchestrator, 2026-11-16. Binding text: `../run-status.md`, "Second correction to the human decisions" (items 13-32, verbatim, with justifications) and "Effect on earlier records". Limits as P12-WO-02 and P12-REPAIR-01: write only `infra/terraform/**` and `scripts/**`; no AWS call, no apply, destroy, import, `--execute` against AWS, other profile, credential export or sbt; no account ID, e-mail or secret value in any file.

Delta against the current tree (after P12-REPAIR-01):

| Item | Change |
|---|---|
| 13 | Check against the existing secrets and the optional Bedrock statement; change only what differs |
| 14 | Embedding-worker SG: 443 to the internet plus 8182 to the Neptune SG only (same rule as the service and one-off tasks), unless the worker never needs Neptune, in which case 443 only and say why |
| 16, 15, 17, 18, 19 | Check the existing implementation against the new text; change only what differs |
| 20 | Dashboards add SQS (queue depth, DLQ, worker task count); a latency alarm on the API service (ALB `TargetResponseTime`); still at most 3 dashboards and no new custom metric unless unavoidable (say which and its cost) |
| 21 | `smoke-test.sh` reads the API token from Secrets Manager at run time (`secretsmanager get-secret-value` on the api-token secret ARN from Terraform outputs), never prints or logs it, never puts it on a command line, and redacts `Authorization` in any output; the role that runs it needs `GetSecretValue` on that secret only; update the tests (fake `aws`) |
| 22 | README deviation table: public ECS subnets, single API service (plus the embedding worker), in-process query queue, no OpenSearch, CloudFront-to-origin over HTTP inside AWS with no custom domain, local state, remote-state design |
| 23 | SQS standard queue for embedding jobs + DLQ (SQS-managed SSE, visibility timeout above one embedding batch as a variable with the reasoning, 4-day retention, maxReceiveCount 3); embedding-worker ECS service (desired 0; image and command as variables; step scaling on `ApproximateNumberOfMessagesVisible`: 0->1, 1->2, back to 0 when empty; max from `max_workers`); a job-submitter role with `sqs:SendMessage` only, the worker role with Receive/Delete/ChangeMessageVisibility only, both scoped to these two queues; DLQ-not-empty alarm; no other SQS |
| 24 | API service autoscaling: target tracking on `ALBRequestCountPerTarget` (not CPU), scale-in cooldown chosen so scale-in is observable within a 20-minute low-load step (state the numbers); ECS service events and task-count metrics available with timestamps (vended metrics or the events log group; state how). No load levels in Terraform |
| 25 | CloudTrail: event history by default; one management-events trail to the logs bucket only if it is free (first copy of management events is free; cite the doc); document the choice; if added, the bucket policy allows only CloudTrail to that prefix |
| 26 | The deployment role (existing `deployer`): ECS service and task-definition updates, ECR push, `iam:PassRole` only for the task roles, plus `GetSecretValue` on the api-token secret for the smoke test (item 21); distinct from every runtime role; reconcile with P12-R1-07 |
| 27 | ECR lifecycle on every repository: keep the last 5 images; expire untagged images after 1 day |
| 28 | Check the pinned provider (`terraform providers schema -json`) for `aws_cloudfront_vpc_origin`. If present: CloudFront VPC origin to an INTERNAL ALB in private subnets, ALB SG ingress only from the CloudFront VPC-origin service (cite the doc for the SG rule), and remove the ALB's public placement; if absent: keep the current design and say so. Document which was used and the cost effect (ALB public IPv4) |
| 29 | Variables `api_min_tasks` (default 1), `api_max_tasks` (default 3), `max_workers` (default 2), with validation. The API default is 1 task (the human's answer to P12-R1-04): remove the PROPOSED 0-task override row and solve the bootstrap order (image pushed before the service needs it) inside that default; explain how in the README and make `deploy.sh` follow that order; keep the scale-down refusal |
| 30 | Task-definition env vars for the application's operations limits from Terraform variables (find the real names in `modules/core` config, for example `SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS`; cite file:line; do not invent names) |
| 31 | List the required human actions in the report and in the README |
| 32 | If the pinned provider lacks a needed resource, stop that item with BLOCKED-ON EVIDENCE; never fall back to CLI or console |

Gate: rerun and paste fmt -check, validate, bash -n and shellcheck on every script, trivy `--exit-code 1`, `scripts/test/run-all.sh` (with new or updated tests for items 21, 23, 24, 29 and the deploy order), hygiene (no 12-digit number other than the doc example, no e-mail). Report the new resource counts by type (counted from code), the cost effect per hour while up and per idle day, every new or changed IAM role with actions and resources, and how each item 13-32 is met (file:line).
