# P12-WO-02 infra-engineer report (saved by the orchestrator, verbatim)

STATUS: PARTIAL
OWNER: infra-engineer
WORK ORDER: P12-WO-02 (with the in-chat correction, decisions 13-22). Build the ScholarChain AWS infrastructure in Terraform under infra/terraform and the six operational scripts under scripts, then run fmt, init, validate, a non-destructive plan with the read-only profile, bash -n, shellcheck, trivy and scripts/emr/test-*.sh. No apply, no AWS write, no sbt.

**Summary.** All Terraform and scripts are written. fmt, init, validate, bash -n, shellcheck and trivy are clean, and the three EMR tests pass. The non-destructive plan did not run. The provider cannot load the read-only profile's credentials, and the only ways around that would put the role's session credentials in my shell, so I stopped. The plan counts below are counted from the code, not from a plan.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/README.md
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/envs/course/{versions.tf, providers.tf, variables.tf, main.tf, outputs.tf, course.tfvars, .terraform.lock.hcl}
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/modules/{foundation, network, identity, data-lake, dynamodb, neptune, vectors, runtime, workflow, observability}/main.tf
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/{plan.sh, deploy.sh, rollback.sh, smoke-test.sh, cleanup.sh}
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/lib/common.sh

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/run-bounded-pipeline.sh: new `--engine workflow` (default stays `direct`), env `course` added, `m6g.xlarge` added to the instance allowlist. The pre-change copy is at target/p12-wo-02/run-bounded-pipeline.sh.before.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/emr/test-run-bounded-pipeline.sh: 14 new checks.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/emr/README.md: workflow engine section.
- run-bounded-spark.sh is not changed. Reason: the workflow engine runs the Spark step under the state machine's server-side bounds, which covers residual (e). The direct Spark script stays as the Phase 6 path.

COMMANDS RUN (logs in /Users/ktran/Downloads/cs441/ScholarChain/target/p12-wo-02/):
- aws sts get-caller-identity, read-only profile, output suppressed: exit 0.
- aws iam get-role / list-attached-role-policies / list-role-policies on ScholarChainReadOnly: exit 0.
- aws iam get-role AWSServiceRoleForEMRCleanup: NoSuchEntity (the role does not exist).
- aws neptune describe-db-engine-versions and describe-orderable-db-instance-options, aws ec2 describe-availability-zones: AccessDenied by an SCP.
- Read-only probe of 19 list/describe calls (results under RISKS).
- terraform init in a scratch dir to find the newest provider (6.73.0) and run `providers schema -json`: exit 0.
- terraform fmt -recursive (write): 0. terraform fmt -check -recursive: 0.
- terraform init (envs/course): 0. terraform validate: 0.
- terraform plan, twice (directly and via scripts/plan.sh): exit 1, provider credential error.
- bash -n on 12 files: 0. shellcheck -x on 12 files: 0 (one earlier run exited 1 on SC2001 and SC2034; both fixed).
- trivy config infra/terraform: 0.
- scripts/emr/test-run-bounded-pipeline.sh: 0. The same test against the pre-change script: 1 (expected). test-run-bounded-spark.sh: 0. test-timeout-cleanup.sh: 0.
- Local refusal checks of the five new scripts: 11 of 11 refused as expected.
- The aws-docs MCP was used for the citations below.

TEST RESULTS:
- sbt check: not run. The work order forbids it; the orchestrator runs it in P12-WO-03. No Scala source was changed.
- test-run-bounded-pipeline.sh: "PASS: 36 checks (server-side step timeout and idle auto-termination are planned, built and verified; no AWS call)". These are the 22 earlier checks plus 14 new ones:
  - the workflow dry run makes no AWS call, and its execution input matches the state machine input contract;
  - a Spark-only input is built correctly;
  - 11 refusals: env dev, `--step-timeout-minutes`, instance-type mismatch, node mismatch, a bound shorter than the 3600 s worst case, bad `--spark-arg` characters, a `..` jar key, nothing to run, unset variables on `--execute`, Spark flags on the direct engine, unknown engine;
  - the Terraform state machine's `step_script` equals the script's `STEP_SCRIPT`, and its Hadoop step starts with `timeout --kill-after`.
- Before the change the same test fails: "FAIL: workflow dry run exited non-zero: ERROR: unknown argument: --engine (see --help)".
- test-run-bounded-spark.sh: "PASS: 58 checks; no AWS CLI call was made".
- test-timeout-cleanup.sh: "PASS: failed waiter retries cleanup without claiming termination; successful waiter confirms termination".

VALIDATION RESULTS:
- terraform fmt -check -recursive: exit 0, no files listed.
- terraform init: exit 0. hashicorp/aws 6.73.0, lock file with 1 h1 hash and 16 zh hashes.
- terraform validate: "Success! The configuration is valid." This confirms the attribute names against the pinned provider, including the S3 Vectors resources and `cost_types { include_credit }`. `providers schema -json` lists aws_s3vectors_vector_bucket, aws_s3vectors_index, aws_s3vectors_vector_bucket_policy, aws_budgets_budget and aws_ce_cost_allocation_tag.
- terraform plan: FAILED before any resource was read:
  ```
  Plan: 1 to add, 0 to change, 0 to destroy.
  Error: failed to load assume role arn:aws:iam::<account>:role/ScholarChainReadOnly, of profile scholarchain, <nil>
    with provider["registry.terraform.io/hashicorp/aws"], on providers.tf line 7
  ```
  The scholarchain-readonly profile assumes its role from source profile `scholarchain`. The AWS CLI can load that source profile's credentials; the provider's Go SDK cannot. The "1 to add" is only terraform_data.bounds. Raw logs: target/p12-wo-02/plan.log and target/plans/course/*.plan.log.
- Planned changes, counted from the code (not from a plan): 207 to add, 2 to import (the read-only role and its policy attachment), 0 to change, 0 to destroy, 0 stateful replacements.
- Resource list by type, counted from the code:
  - S3: 7 aws_s3_bucket, plus 7 each of public_access_block, ownership_controls, server_side_encryption_configuration, versioning and lifecycle_configuration, 6 bucket_logging, 7 bucket_policy.
  - Network: 1 aws_vpc, 1 default_security_group, 1 internet_gateway, 4 subnets, 2 route_tables, 1 route, 4 route_table_associations, 2 gateway vpc_endpoints, 1 flow_log, 8 security_groups, 12 ingress rules, 20 egress rules.
  - Data: 18 aws_dynamodb_table. Neptune: 1 cluster, 1 cluster_instance, 1 subnet_group, 1 cluster_parameter_group, 1 parameter_group. S3 Vectors: 1 vector_bucket, 5 indexes.
  - Identity: 3 aws_secretsmanager_secret. 11 aws_iam_role (10 new, 1 imported), 10 aws_iam_role_policy, 2 aws_iam_role_policy_attachment (1 imported), 1 aws_iam_instance_profile, 1 aws_iam_service_linked_role.
  - Runtime: 2 aws_ecr_repository, 2 ecr_lifecycle_policy, 1 ecs_cluster, 1 ecs_cluster_capacity_providers, 4 ecs_task_definition, 1 ecs_service, 1 appautoscaling_target, 1 appautoscaling_policy, 1 lb, 1 lb_target_group, 1 lb_listener, 1 cloudfront_distribution.
  - Workflow and monitoring: 1 sfn_state_machine, 7 cloudwatch_log_group, 3 dashboards, 8 metric_alarms, 1 sns_topic, 1 sns_topic_policy, 2 budgets_budget, 1 terraform_data. Not created by default: aws_ce_cost_allocation_tag and the e-mail subscriptions.
- trivy config: 0 misconfigurations, 93 checks passed. 15 findings are suppressed with inline ignores, each justified in the code:
  - ALB not internal (decision 3: CloudFront needs a public origin; SG allows only the CloudFront prefix list).
  - ALB HTTP listener (no custom domain or certificate).
  - CloudFront has no WAF ($5/month plus rules) and no standard logging (it needs an ACL-enabled bucket; ALB access logs record every origin request).
  - ECS Container Insights off (it bills custom metrics).
  - SNS topic not encrypted (Budgets and CloudWatch cannot publish to an aws/sns-encrypted topic).
  - S3 versioning only on raw and reports (decision 7).
  - No customer-managed KMS key on S3, DynamoDB, ECR, the 6 log groups, Neptune and the 3 Secrets Manager entries (decision 4, O6).
  - Three ignore directives that matched nothing (0089, 0104, 0013) were removed.
  - Note: trivy did not flag the 443 to 0.0.0.0/0 egress rules (decision 14), but they exist.
- Hygiene scan of infra/ and scripts/: no 12-digit number (except the documented 111122223333 example in a test), no e-mail address, no .tfstate or .tfplan file. .terraform.lock.hcl is not ignored, so it will be committed.

Where Terraform names come from:
| Terraform | Source |
|---|---|
| Buckets and prefixes | S3Layout.scala |
| 18 tables, keys and TTL `expiresAt` | Tables.scala, QueryJobs.scala (jobId), IdempotencyKeys.scala (scopedKey) |
| `dynamoDb.<field>` names and task env var names | ConfigSchema.scala (envName is reimplemented in envs/course/main.tf) |
| 5 index names and the non-filterable keys summaryId, textRef, textHash, schemaVersion | README "S3 Vectors design" and VectorIndexes.scala |
| Ports 8080 and 8081 (probe), SCHOLARCHAIN_SERVICES_PROBE_PORT, SCHOLARCHAIN_SERVICES_MODE | Main.scala |
| Non-secret config values | services-local.conf, with the models from decision 13 |
| EMR step script and bounds | scripts/run-bounded-pipeline.sh (a test asserts the copies are equal) |

Imported ScholarChainReadOnly role:
- Two import blocks: role, and attachment `ScholarChainReadOnly/arn:aws:iam::aws:policy/ReadOnlyAccess`.
- It is described exactly as read: trust Principal = this account's root, Action sts:AssumeRole, Condition {}; no inline policy.
- Tags, description and max_session_duration are ignore_changes, so no default tags are added. Intended result: import with 0 changes. Not shown by a plan.
- Before any destroy, cleanup.sh removes both addresses from state (the role stays in AWS) and refuses a destroy plan that still contains the role.

IAM roles (actions on resources):
1. ScholarChainReadOnly (imported, unchanged): ReadOnlyAccess.
2. neptune-bulk-loader (trusted by rds): s3:ListBucket with prefix graph/neptune-load/*, and s3:GetObject on graph/neptune-load/* in the graph bucket.
3. deployer (account root, MFA required):
   - ecr:GetAuthorizationToken on * (no resource-level permission); push actions on the 2 repos.
   - ecs:DescribeServices on the service; ecs:DescribeTasks/ListTasks and ecs:RunTask (3 task families), each with condition ecs:cluster = the cluster.
   - iam:PassRole on the 5 task/execution roles to ecs-tasks.
   - states:StartExecution on the state machine; Describe/GetExecutionHistory/StopExecution on its executions.
   - EMR DescribeCluster/ListSteps/GetAutoTerminationPolicy on clusters tagged ManagedBy=step-functions.
   - s3 Get/Put on artifact bounded-run/*, and List with that prefix; logs Get/FilterLogEvents on the 7 log groups.
   - No terraform apply rights.
4. ecs-execution: ecr:GetAuthorizationToken on *, pull from the 2 repos, logs CreateLogStream/PutLogEvents on the 4 task log groups.
5. runtime-task:
   - DynamoDB Get/BatchGet/Query/DescribeTable on all 18 tables; Put/Update/ConditionCheck on QueryJob, IdempotencyKey, QuerySession, EvidenceBundle.
   - s3vectors QueryVectors/GetVectors on the 5 indexes.
   - neptune-db ReadDataViaQuery, GetQueryStatus, GetEngineStatus on the cluster data resource. No neptune-db:connect, the pre-1.2.0.0 all-actions grant (decision 18).
   - secretsmanager:GetSecretValue on the 3 secrets.
   - s3:GetObject on semantic-context/*, graph/spark/*, curated/hadoop/*, and prefix-scoped ListBucket.
   - Optional Bedrock statement (see decision 13).
6. loader-task:
   - DynamoDB read/write plus BatchWriteItem on 14 tables (RunLedger, ArtifactRegistry, EntityLinkCache, 11 loader tables).
   - s3vectors Put/Get/List/QueryVectors on the 5 indexes.
   - neptune-db StartLoaderJob, GetLoaderJobStatus, ListLoaderJobs, CancelLoaderJob, ReadDataViaQuery, WriteDataViaQuery, GetEngineStatus.
   - GetSecretValue on voyage.
   - S3 Get on graph/spark, graph/neptune-load, curated/hadoop, curated/embeddings, semantic-context and reports; Put on graph/neptune-load, curated/embeddings, reports/load-rejections, reports/load-reports.
   - It is the only writer of curated/embeddings/*: the curated bucket policy denies every other principal (decision 7).
7. embedding-task: RunLedger read/write; s3vectors Put/Get/List; GetSecretValue on voyage; S3 Get on semantic-context/* and curated/embeddings/*; optional Bedrock.
8. entity-resolution-task: GetSecretValue on anthropic only; S3 Get on curated/hadoop/* and curated/entity-resolution/*, Put on curated/entity-resolution/*; optional Bedrock.
9. emr-service: AmazonEMRServicePolicy_v2 (it acts only on resources tagged for-use-with-amazon-emr-managed-policies=true; the VPC, private subnets and EMR SGs carry the tag), plus iam:PassRole on emr-ec2 to ec2.
10. emr-ec2 (instance profile):
    - S3 Get on bounded-run/*, raw/*, curated/entity-resolution/*.
    - Put/Delete/AbortMultipartUpload on bounded-run/*/out/*, curated/hadoop/*, graph/spark/*. Delete is needed by the Hadoop and Spark output committers.
    - Prefix-scoped List; Put on logs/emr/*.
    - Get on the AWS-owned EMR and AL2023 repository buckets, Put on aws157-logs-prod.
    - EMR Describe/List on clusters tagged step-functions; ec2:DescribeTags/DescribeInstances on *.
11. pipeline-sfn:
    - elasticmapreduce:RunJobFlow on * with RequestTag ManagedBy=step-functions; AddTags with the same condition.
    - Put AutoTermination/ManagedScaling policy on cluster/*.
    - Describe/Terminate/AddJobFlowSteps/DescribeStep/CancelSteps on clusters tagged step-functions.
    - iam:PassRole on emr-service (to elasticmapreduce) and emr-ec2 (to elasticmapreduce and ec2).
    - Log-delivery actions on * (no resource-level permission).
- Also created: the AWSServiceRoleForEMRCleanup service-linked role, which createCluster requires.

Resource inventory for the cost estimate:
| Item | Default configuration |
|---|---|
| Neptune | 1 × db.t4g.medium writer, 0 replicas, engine 1.4.8.1, encrypted, backups 1 day, audit log (CloudWatch, 3 days) |
| ALB | 1 internet-facing ALB in 2 AZs |
| CloudFront | 1 distribution, PriceClass_100, caching disabled |
| Public IPv4 | ALB 2 (one per AZ, at least); ECS service tasks 0 by default (runtime_service_enabled=false), 1-3 when enabled; 1 per one-off task while it runs; EMR 0; NAT 0 |
| Fargate | ARM64. Service 256 CPU / 1024 MiB, 0 tasks by default, 1-3 when enabled. Per run only: loader 512/2048, embedding 256/1024, entity-resolution 512/2048 |
| EMR | emr-7.12.0, m6g.xlarge; 1 primary + 1 core on-demand; Spot task max 0 (configurable, total at most 3 nodes); one execution's worst case is 3600 s (Terraform precondition) |
| DynamoDB | 18 on-demand tables; PITR on 14 |
| S3 | 7 buckets (SSE-S3); access logs and REJECT-only flow logs go to the logs bucket |
| S3 Vectors | 1 bucket, 5 indexes, dimension 256 |
| Other | 3 secrets; 2 ECR repositories; 7 log groups (3-day retention); 3 dashboards; 8 alarms; 2 budgets; Step Functions Standard; 2 gateway endpoints (free); 0 interface endpoints; 0 KMS customer-managed keys |
| Custom metrics | none (Logs Insights widgets instead) |

EMR subnet decision:
- Private subnets, S3 gateway endpoint only, no internet route (decision 17). Cost beyond the nodes: $0 per hour.
- EMR 7.x in a private subnet needs a route to S3 and the service-access SG. The EMR service interface endpoint is needed only from EMR 8.0.0: https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-clusters-in-a-vpc.html
- SG rules (8443 from service access to the nodes, 9443 from the primary to service access, minimum egress): https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-man-sec-groups.html
- Auto-termination works in a private subnet: https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-auto-termination-policy.html
- AWS-owned buckets EMR needs (this is why the S3 endpoint keeps its default policy): https://docs.aws.amazon.com/emr/latest/ManagementGuide/private-subnet-iampolicy.html
- Alternatives: a public subnet costs $0.005/hour per node and gives the nodes an internet route, which decision 17 forbids. Interface endpoints cost $0.01/hour per endpoint per AZ plus data, and none is needed.

How decisions 13-22 are met:
- 13: Secrets Manager entries api-token, anthropic and voyage, metadata only (no version resource, no value). Optional bedrock:InvokeModel and InvokeModelWithResponseStream statement behind enable_bedrock_invoke=false. Variable validation allows only Titan Embeddings V2 and Claude Haiku model and inference-profile IDs; the Haiku Bedrock ID is left for the human to supply, not guessed. No other Bedrock resource.
- 14: The service SG and the loader SG allow egress 443 to 0.0.0.0/0 plus 8182 to the Neptune SG only. The embedding and entity-resolution SG allows 443 only, which is tighter than the decision allows.
- 15: Default tags Project, Environment, Owner, ExpiresOn, Course=CS441 (plus ManagedBy). EMR clusters get the same tags from the state machine.
- 16: Two budgets, $25 monthly each, ACTUAL alerts at $10, $15 and $20 to SNS (plus optional e-mails): cost-before-credits (include_credit=false) and charges-after-credits (include_credit=true).
- 17: One-off Fargate task definition and role for entity resolution: reads the Anthropic secret only, egress 443. EMR has no internet egress (placement above).
- 18: Neptune IAM database authentication on. The runtime role has neptune-db read actions only; the loader role has the loader and write actions.
- 19: Instance fleets (1 primary, N core on-demand). When spot_task_max_nodes > 0, a Spot-only task fleet plus a managed-scaling policy with core and on-demand capped at N, total at most 3 (precondition).
- 20: 3 dashboards (runtime, data, pipeline) covering API latency (p50/p95/p99) and errors, ECS, Neptune, DynamoDB, EMR and Step Functions with AWS-vended metrics, plus Logs Insights widgets for LLM usage and the S3 Vectors client. No custom metrics. The LLM and vector widgets stay empty until the services log those events; today only `http_request` is logged.
- 21: smoke-test.sh runs through the CloudFront URL:
  - an http-to-https redirect check;
  - /healthz returns UP; /readyz returns READY or DEGRADED;
  - a bounded synchronous POST /v1/query with an Idempotency-Key needs a qry- ID and a claim with an evidence ID;
  - GET /v1/evidence/{id} returns 200;
  - a replay with the same key returns 200, `Idempotency-Replayed: true` and the same queryId;
  - an unauthenticated POST returns 401 with the error contract fields.
  The token comes from a file outside the repository, goes into a mode-600 curl header file, and is never printed.
- 22: infra/terraform/README.md documents every deviation and limitation and the remote-state design (S3 backend, encrypt, use_lockfile, versioning, TLS-only policy).

Phase 11 residual (a)-(e):
- (a) Server-side wall-clock bound: closed for the workflow engine. The state machine has a provisioning bound, a timeout on every task, a step `timeout`, a Catch on every state that terminates the cluster, and IdleTimeout as the backstop after a manual stop. Still open for the direct engine: there is no reaper for BoundDeadlineUtc tags.
- (b) Least-privilege operator IAM: the Step Functions role and the deployer role (start and read-back only). The direct engine still runs on the caller's own credentials.
- (c) SGs, including the 9443 auto-termination metrics path: done.
- (d) Budgets: done.
- (e) Spark under the same bounds: done through the workflow engine.

ASSUMPTIONS:
1. pl-3b927c52 is the us-east-1 ID of com.amazonaws.global.cloudfront.origin-facing. It is set from my own knowledge, not checked: the SCP denies the describe call. It must be verified before apply.
2. The family neptune1.4 matches engine 1.4.8.1, and db.t4g.medium is offered in us-east-1a and us-east-1b. Not checkable because of the SCP.
3. The Step Functions JSONata definition is checked by AWS only when the state machine is created (apply). No offline check was possible.
4. Neither checked live: Step Functions EMR .sync needs no EventBridge permissions (the AWS policy templates list none), and the minimal emr-ec2 policy is enough for EMR 7.12 nodes.
5. The services image digest in docker/services/Dockerfile resolves for linux/arm64. If not, set cpu_architecture=X86_64.
6. Entity-resolution output goes to curated/entity-resolution/. S3Layout has no prefix for it yet.
7. The loader is the embedding-cache writer, as the code places EmbeddingCache and VectorLoad in modules/storage/load.

RISKS:
- Plan blocked (Terraform cannot load the read-only profile's credentials; error under VALIDATION RESULTS). Nothing in this report comes from a plan.
- Guard block 1, verbatim:
  ```
  BLOCKED by .claude/hooks/guard-dangerous.sh
    What: command references secret material: ~/.aws/config
    Why: Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context.
  ```
  That path was not tried again.
- Guard block 2, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh ... What: command references secret material: .key". This was a jq schema query. It was not rephrased; validate confirmed the attributes instead.
- Guard block 3, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh ... What: command references secret material: secret". This was a hygiene grep for secret-version resources. That check was dropped and not run in any other form; the other hygiene checks ran on their own.
- AWS CLI AccessDenied messages printed the 12-digit account ID (and the organization's account ID) into this session's output. They are not in any file; from then on all CLI stderr was redacted.
- Org SCP explicit denies for the read-only role:
  - Denied: ec2 DescribeAvailabilityZones, DescribeVpcs and DescribeManagedPrefixLists; rds Describe*; dynamodb ListTables; ecs ListClusters; ecr DescribeRepositories; states ListStateMachines; emr ListClusters; neptune DescribeDBClusters; secretsmanager ListSecrets; s3vectors ListVectorBuckets; ce ListCostAllocationTags; elbv2 DescribeLoadBalancers; sns ListTopics.
  - Allowed: s3 ListAllMyBuckets, cloudfront, budgets, organizations, logs.
  - If the SCP also applies to the apply identity, the apply will fail (your notes say Neptune and EMR need the Paid Plan). Every refreshing plan after the first apply also needs these describe calls.
- The bearer token travels CloudFront to ALB over HTTP. Any CloudFront distribution can reach the ALB, because no origin-secret header is possible without putting a secret in state. CloudFront VPC origins would fix part of this and save the ALB's public IPv4 addresses.
- The deployed service cannot authenticate yet (SecretsManagerTokenSource is not implemented). No batch image or job entry point exists. config-v1 has no field for the Voyage secret.
- In cleanup mode a destroy deletes all data (force_destroy, no final snapshot, no secret recovery window).

MANUAL ACTION REQUIRED:
1. Run the plan with a credential Terraform can load, then paste the result for review:
   ```
   eval "$(aws configure export-credentials --profile scholarchain-readonly --format env)"
   AWS_REGION=us-east-1 scripts/plan.sh --env course
   ```
   Expected: 207 to add, 2 to import, 0 to change, 0 to destroy, and the role import unchanged.
2. Make sure the SCP allows the apply identity to create EC2, Neptune, ECS, DynamoDB, Step Functions, EMR, Secrets Manager and S3 Vectors resources (for example, a paid plan).
3. Verify assumptions 1 and 2 with credentials that may describe prefix lists and Neptune versions.
4. Review the plan and the cost, then write the deploy approval record (format in the scripts/deploy.sh header). Apply only through deploy.sh. Agents never apply.
5. After the apply, put the three secret values in place outside Terraform. Optionally add budget e-mails in a gitignored course.local.tfvars.

BLOCKED-ON OWNER:
- The following are follow-ups, not part of this work order.
- service-engineer: implement SecretsManagerTokenSource; log model usage and vector-client events.
- domain-engineer: a config field for a second model secret (Voyage), and config fields for the QueryJob and IdempotencyKey tables (I3).
- build-engineer: a batch image for the loader, embedding and entity-resolution jobs.

BLOCKED-ON EVIDENCE:
- terraform plan output (counts, imported-role diff, stateful replacements). It needs the human credential step above.
- A live check of the JSONata state machine definition and of the EMR instance-role policy.
- sbt check (orchestrator, P12-WO-03).

NEXT GATE: P12-WO-03 (orchestrator reruns the checks, gets the plan from the human, runs sbt check, makes a public-pricing cost estimate), then P12-WO-04 code-reviewer, then human plan sign-off before any apply.
