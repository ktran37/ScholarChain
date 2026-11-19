# AWS Emulator rehearsal (CS441 Fall 2026 bonus; BONUS-EMU-WO-01)

Owner: `experiment-engineer`. Work order: `docs/agent-runs/bonus-aws-emulator/work-orders/BONUS-EMU-WO-01-experiment-engineer.md`.

This folder holds an experiment harness for the optional AWS Emulator bonus. It is built so that it also helps the project:

- **Stage 1** checks that the project's real Terraform modules (`infra/terraform/modules/*`) apply against a local emulator at $0, and it reproduces the Phase 14 loader permission gap.
- **Stage 3** rehearses the Phase 15 Experiment C (embedding backlog) and Experiment F (poison message and DLQ) scripts before any paid live window.
- **Stage 2** (pointing the Scala storage adapters at the emulator) is out of scope, because it needs a production code change. See "Why the application is not pointed at the emulator".

This is not a Phase 15 run. Nothing here is a measurement of AWS scaling, latency or cost. Every number this harness produces is emulator behaviour.

**The human runs every command that builds, starts, configures or talks to the emulator, and every `terraform` command except `fmt`** (rail R7 and work-order fact 3). The emulator writes its credentials, config and CA certificate under `~/.aws/emulator/<port>/`, and the agent guard denies agents every `.aws/` path. Agents author these files and run offline checks only.

Plan and apply in `terraform/` run only through `bin/stage1-apply.sh`, which sources `bin/preflight.sh` first. Never run `terraform plan` or `terraform apply` in that directory directly. A direct run skips the preflight. The endpoints still point at 127.0.0.1, but a credential source left in your shell (for example a role-based `AWS_PROFILE`) could make the provider resolve real credentials, or call real STS, before it reaches the emulator.

## Contents

| Path | What it is |
|---|---|
| `Dockerfile` | The documented emulator Dockerfile with the version pinned (1.0.523) |
| `terraform/` | Stage 1 root: the 12 course modules by relative source, with emulator-only values, rails R1 and R3 |
| `bin/preflight.sh` | Rail R2. Sourced by every script before any `aws` or `terraform` call |
| `bin/stage1-apply.sh`, `bin/stage1-inventory.sh` | Stage 1: ordered module-by-module apply, then the per-resource inventory |
| `bin/stage1-iam-probe.sh` | Stage 1: the Phase 14 loader `s3:PutObject` gap in the emulator |
| `bin/c-enqueue.sh`, `bin/c-depth-collector.sh`, `bin/c-standin-consumer.sh` | Stage 3, Experiment C rehearsal |
| `bin/f-poison.sh` | Stage 3, Experiment F rehearsal |
| `bin/analyse.sh` | `results/<UTC>/summary.md` (tables only), built from the raw files |
| `bin/redact-check.sh` | Read-only check for credential patterns before a results directory is committed |
| `manifests/*.json` | One experiment manifest per experiment (law 10) |
| `test/run-tests.sh` | Offline tests: stubs, fixtures, static rail checks |
| `demo-checklist.md` | The shot list for the video |
| `results/` | Raw results, one `<UTC>/` directory per session. Append-only; never edited |

## Downloads from the internet (approve each one knowingly)

| Step | What is downloaded | From | When |
|---|---|---|---|
| Build the image | the base image `public.ecr.aws/amazonlinux/amazonlinux:2023-minimal` (tag, not digest-pinned) | Amazon ECR Public | build time |
| Build the image | the emulator RPM `aws-emulator-1.0.523-1-aarch64.rpm` (or `x86_64`) | `downloads.aws.com` | build time |
| Optional check | `versions.json` (the list of published versions) | `downloads.aws.com` | before you build |
| Stage 1 `terraform init` | the provider `hashicorp/aws` 6.73.0. Its hashes must match `terraform/.terraform.lock.hcl`, a copy of the course lock file (`-lockfile=readonly`) | `registry.terraform.io` and `releases.hashicorp.com` | first Stage 1 run (skipped if your plugin cache has it) |

Nothing else downloads anything. The emulator's telemetry is turned off in every start command below (rail R6).

## 1. Install and configure

Sources: "Getting started with Docker" (<https://docs.aws.amazon.com/emulator/latest/userguide/getting-started-docker.html>), "Pointing your AWS SDK at AWS Emulator" (<https://docs.aws.amazon.com/emulator/latest/userguide/point-sdk-to-emulator.html>), "AWS Emulator command reference" (<https://docs.aws.amazon.com/emulator/latest/userguide/cli-reference.html>), "Telemetry in AWS Emulator" (<https://docs.aws.amazon.com/emulator/latest/userguide/telemetry.html>) and "Versions and compatibility" (<https://docs.aws.amazon.com/emulator/latest/userguide/versioning.html>). The agent read these on 2026-11-19.

### Step 1: prerequisites

You need Docker, the AWS CLI v2, `jq`, `curl`, `timeout` and Terraform 1.16.x (`>= 1.16.0, < 1.17.0`, the course pin). macOS runs the emulator in Docker only. The docs say: "On macOS and Windows, you run it in Docker, from an image that you build with our Dockerfile" (what-is-service.html).

### Step 2 (optional, downloads): check that the pinned version is published

The docs say: "For the list of published versions, see the following file. `https://downloads.aws.com/aws-emulator/packages/aws-emulator/LTS/versions.json`" (versioning.html). The pin is 1.0.523, the newest release on <https://github.com/aws/aws-emulator/releases> when the harness was written (tag `v1.0.523`, 2026-11-19T12:09:08Z). The agent did not fetch `versions.json`. If 1.0.523 is not listed, pick a listed version and pass it with `--build-arg EMULATOR_VERSION=<version>` (record it in step 3).

### Step 3 (downloads): build the image

```sh
cd experiments/aws-emulator
docker build -t aws-emulator-scholarchain:1.0.523 .
```

On an Intel Mac, add `--build-arg EMULATOR_ARCH=x86_64`. The docs say: "On computers with Apple silicon or other Arm processors, use the Arm package instead" (getting-started-docker.html). The build log prints the RPM's sha256 and the output of `aws-emulator -v` (version, release date, commit). Write down the version line. Every stage records the value you export as `EMU_EMULATOR_VERSION`:

```sh
docker run --rm -e EMULATOR_TELEMETRY=off aws-emulator-scholarchain:1.0.523 --telemetry off -v
export EMU_EMULATOR_VERSION="1.0.523"   # the Version line printed above
```

The Dockerfile is an experiment harness under `experiments/`, not project packaging. It is not under `docker/**`, which belongs to `build-engineer`.

### Step 4: start the emulator (terminal 1)

First create the shared folder. The docs say: "Create the directory that the container shares with your machine" (getting-started-docker.html).

```sh
mkdir -p ~/.aws/emulator
docker run --rm --name aws-emulator --memory=2g --memory-swap=2g -p 127.0.0.1:9297:9297 -e HOME="$HOME" -e EMULATOR_TELEMETRY=off -v "$HOME/.aws/emulator:$HOME/.aws/emulator" aws-emulator-scholarchain:1.0.523 -p 9297 --telemetry off --idle-timeout 3600
```

What each part does:

- The command is the documented macOS command with these additions: `--telemetry off` and `-e EMULATOR_TELEMETRY=off`, because "Any one of them is enough" and "Setting the variable in your own shell doesn't turn telemetry off inside a container" (telemetry.html); `--name`; and `--idle-timeout 3600`, which "Stops the emulator after it receives no API call for the given number of seconds" (cli-reference.html).
- `-p 127.0.0.1:9297:9297`: the docs say "Use -p 127.0.0.1:9297:9297, not -p 9297:9297. The short form opens the emulator to your whole network." The emulator serves HTTPS on that port with "its own certificate", and it "creates a new certificate each time it starts" (point-sdk-to-emulator.html).
- `-e HOME="$HOME"` and the `-v` mount make the emulator write `emulator_credentials`, `config`, `ca.pem` and `truststore.p12` to `~/.aws/emulator/9297/` on your machine (cli-reference.html, "Local files").
- The emulator acts as one account, `000000000000`, and keeps everything in memory (cli-reference.html; what-is-service.html, Limitations).

### Step 5: health check (terminal 2)

```sh
curl --cacert ~/.aws/emulator/9297/ca.pem https://127.0.0.1:9297/__admin/health
```

The docs say: "Returns HTTP 200 with the body ok when the emulator is working" (cli-reference.html, "Control routes").

### Step 6: point the shell at the emulator (terminal 2, and every terminal that runs a stage)

These exports are quoted from point-sdk-to-emulator.html, "To point your SDK at a local emulator" (macOS and Linux):

```sh
export AWS_ENDPOINT_URL=https://127.0.0.1:9297
export AWS_SHARED_CREDENTIALS_FILE=~/.aws/emulator/9297/emulator_credentials
export AWS_CONFIG_FILE=~/.aws/emulator/9297/config
export AWS_CA_BUNDLE=~/.aws/emulator/9297/ca.pem
export AWS_EC2_METADATA_DISABLED=true
export AWS_DISABLE_HOST_PREFIX_INJECTION=true
export AWS_REGION=us-east-1
export AWS_DEFAULT_REGION=us-east-1
```

The same page says to "Unset any variables that can supply real AWS credentials":

```sh
unset AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN AWS_PROFILE
```

Then check the shell:

```sh
aws sts get-caller-identity          # docs: Account 000000000000, Arn arn:aws:iam::000000000000:user/emulator
experiments/aws-emulator/bin/preflight.sh
```

Do not keep the live course stack running for this rehearsal (work order, Part 2).

### Step 7: stop the emulator

To stop the emulator, press Ctrl+C in terminal 1 (or wait for the idle timeout). The docs say: "The emulator deletes its files in ~/.aws/emulator/<port>/, and Docker removes the container. You lose the emulated resources, because the emulator keeps them in memory" (getting-started-docker.html). After a stop, the Stage 1 state under `target/aws-emulator/<UTC>/` describes resources that no longer exist. Each Stage 1 run starts a new `<UTC>` state, so a stale state is never reused.

## 2. Run the stages (the human, in terminal 2)

Use one session ID so that all raw results land under one `results/<UTC>/`:

```sh
export EMU_RUN_UTC="$(date -u +%Y%m%dT%H%M%SZ)"
```

| Stage | Command | Raw results |
|---|---|---|
| Stage 1 apply and inventory | `experiments/aws-emulator/bin/stage1-apply.sh` (each step is bounded by `--step-timeout-seconds`, default 600) | `results/<UTC>/stage1/` |
| Stage 1 IAM probe | `experiments/aws-emulator/bin/stage1-iam-probe.sh` | `results/<UTC>/iam-probe/` |
| C: depth collector (terminal 3, start first) | `bin/c-depth-collector.sh --target emulator --endpoint-url "$AWS_ENDPOINT_URL" --region "$AWS_REGION" --queue-url "$Q" --dlq-url "$D" --interval-seconds 2 --duration-seconds 900 --stop-when-drained` | `results/<UTC>/c-backlog/depth/` |
| C: enqueue | `bin/c-enqueue.sh --target emulator --endpoint-url "$AWS_ENDPOINT_URL" --region "$AWS_REGION" --queue-url "$Q" --count 200` | `results/<UTC>/c-backlog/enqueue/` |
| C: stand-in consumer (after the backlog shows) | `bin/c-standin-consumer.sh --target emulator --endpoint-url "$AWS_ENDPOINT_URL" --region "$AWS_REGION" --queue-url "$Q" --rate 5` | `results/<UTC>/c-backlog/consumer/` |
| F: poison message (after C has drained) | `bin/f-poison.sh --target emulator --endpoint-url "$AWS_ENDPOINT_URL" --region "$AWS_REGION" --queue-url "$Q" --dlq-url "$D" --queue-arn "$QA" --dlq-arn "$DA"` | `results/<UTC>/f-poison/run/` |
| Tables | `bin/analyse.sh experiments/aws-emulator/results/$EMU_RUN_UTC` | `results/<UTC>/summary.md` |
| Before commit | `bin/redact-check.sh experiments/aws-emulator/results/$EMU_RUN_UTC` | prints findings by file:line only |

Set `Q`, `D`, `QA` and `DA` from the Stage 1 outputs:

```sh
O=experiments/aws-emulator/results/$EMU_RUN_UTC/stage1/outputs.json
Q=$(jq -r .embedding_queue_url.value "$O"); D=$(jq -r .embedding_dlq_url.value "$O")
QA=$(jq -r .embedding_queue_arn.value "$O"); DA=$(jq -r .embedding_dlq_arn.value "$O")
```

If the emulator returns a queue URL on any host other than `https://127.0.0.1:<port>/`, the Stage 3 scripts refuse it (rail R1). Do not relax that check. Report the URL form instead.

**Queue policies and `--as-role`.** The queue policies (`infra/terraform/modules/embedding-worker/main.tf:193-207`, `:220-226`) deny `SendMessage` on the job queue to every principal except the submitter role. They deny receive, delete and `ChangeMessageVisibility` on both queues to every principal except the worker role. The shell's caller, `arn:aws:iam::000000000000:user/emulator`, is neither. The emulator "doesn't evaluate ... resource-based policies the way AWS does" (what-is-service.html, Limitations). So without `--as-role` the emulator caller bypasses the queue policy, and a clean run is not evidence that the calls pass the queue policy on AWS. Pass the role named in the policy:

```sh
SUB=$(jq -r .embedding_submitter_role_arn.value "$O"); WRK=$(jq -r .embedding_worker_role_arn.value "$O")
bin/c-enqueue.sh ... --as-role "$SUB"
bin/c-standin-consumer.sh ... --as-role "$WRK"
bin/f-poison.sh ... --send-as-role "$SUB" --as-role "$WRK"
```

How `--as-role` works:

- The script calls `sts assume-role` at the checked endpoint, keeps the temporary credentials in its own environment only, and signs every SQS call with them.
- A refused assume stops the run with exit 4. It never falls back to the emulator caller.
- Every part writes `identity.json`: `emulator-user`, `assumed-role` (role ARN and caller ARN) or `assume-failed`. `summary.md` shows it per part.
- An assume counts only if it returns all three credential fields and `sts get-caller-identity` with them returns `arn:aws:sts::000000000000:assumed-role/<role name>/...`. Otherwise `identity.json` records `assume-failed` with `EmptyCredentials` or `CallerMismatch`, and the run stops (exit 4) before any queue call.
- `identity.json` sets `policyNamed` from the role name. It is `true` only for the submitter role on sends and the worker role on receive and delete. A wrong role, or the emulator caller, is labelled `false`, with a note that says so. Even with the right role, the emulator does not evaluate the policy the way AWS does, so the result is not proof for AWS.
- F uses one identity per step. `--send-as-role` (the submitter) signs only the poison `SendMessage`. `--as-role` (the worker) signs only the receives and the cleanup delete. `GetQueueAttributes` (step 1 and the DLQ depth checks) and the move task run as the emulator caller, explicitly: the queue policies do not restrict them, and the worker role has no `GetQueueAttributes` grant on AWS. Each role's credentials are set for its own calls only and cleared after every call. `identity.json` has `mode: per-step` with one entry per step, and `summary.md` shows one row per step.
- On AWS the worker role trusts only `ecs-tasks.amazonaws.com`, and the submitter role requires MFA. A Phase 15 run needs its own approved path.
- The consumer reads the queue's `VisibilityTimeout` to size its batches. If the role you use cannot read queue attributes (the worker role has no `GetQueueAttributes` grant on AWS), pass `--visibility-timeout-seconds 10` (the Stage 1 value).

**Consumer batch size.** The stand-in receives at most `floor(rate x visibility timeout / 2)` messages per call, between 1 and 10. Its last delete in a batch then comes at most half a visibility timeout after the receive. A slow `--rate` can therefore never let valid messages reappear, gain receives and reach the DLQ. With the defaults (5/s, 10 s) the batch is 10. `params.json` records the batch size and where the visibility timeout came from.

**F failure records.** `f-poison.sh` writes `result.json`, `counters.json` and `SHA256SUMS` on every exit after it starts. `result.json` holds `status` (COMPLETED or FAILED), `failedStep`, `errorCode` and `httpStatus` (501 when the CLI code is `NotImplemented`). `summary.md` reports a failed run as "run started but failed at <step>", never as not rehearsed. A failed DLQ read stops the run at `dlq-attributes` instead of reusing the job queue's depth.

**redact-check and AWS-owned principals.** Stage 1 plans and state contain the us-east-1 Elastic Load Balancing account principal `arn:aws:iam::127311923021:root`. The data-lake logs bucket policy names it through `data.aws_elb_service_account` (`modules/data-lake/main.tf:207, :249`). It is public AWS data, not your account. `bin/redact-check.sh` lists it as `INFO`, not as a finding, and only in that full principal-ARN form. Any other 12-digit ID between `:`, `/` or `"` delimiters is a finding, including a quoted value such as `"Account":"<12 digits>"`. The emulator account `000000000000` is never a finding.

Exit codes for every script: 0 done; 2 usage or argument error (nothing run); 3 preflight refused (nothing run); 4 a step failed after the run started (raw output kept, for example a refused assume-role or F's non-empty-queue precheck); 5 a required tool is missing (nothing run). A failed or 501 run is kept and labelled, never deleted (law 11).

## 3. Safety rails and where each is implemented

| Rail | Implementation | Offline test |
|---|---|---|
| R1 never real AWS | `terraform/providers.tf`: `allowed_account_ids = ["000000000000"]`. `skip_requesting_account_id` and `skip_credentials_validation` are not set, so the account check runs. An explicit `endpoints {}` entry exists for every service the modules call, all `var.emulator_endpoint`, which is validated as `https://127.0.0.1:<port>`. Every CLI call passes `--endpoint-url` explicitly. The Stage 3 scripts accept only `--target emulator` and queue URLs on `https://127.0.0.1:<port>/` | static checks: endpoint coverage derived from the module sources, account pin, no skip flags |
| R2 preflight | `bin/preflight.sh` P01 to P09 (see its header). It is sourced before any `aws` or `terraform` call | every refusal, "nothing ran" after each refusal, the sourced-mode stop, the line order in every script |
| R3 separate root and state | `terraform/` uses the modules by relative source and never edits them. Backend `local {}` with `path=target/aws-emulator/<UTC>/terraform.tfstate` and `TF_DATA_DIR=target/aws-emulator/<UTC>/.terraform` (gitignored by `target/`). No reference to `envs/course`, its tfvars or its state | static checks; `git check-ignore` |
| R4 no real values | Synthetic data only. No e-mail (budget e-mails `[]`). Dummy secret values generated per run (`emulator-placeholder-<random>`), never recorded. Every raw file is written through `emu_redact` (below). A different account ID is never printed | redaction test; `redact-check.sh` test; P09 test |
| R5 $0 | No AWS, Anthropic or Voyage call. The emulator itself has no fee ("AWS Emulator has no additional service fee", what-is-service.html). No model or embedding call anywhere | the stand-in consumer makes no model call |
| R6 telemetry off | `--telemetry off` and `-e EMULATOR_TELEMETRY=off` in every start command in this README and in `demo-checklist.md` | static check of every `docker run` line |
| R7 the human applies | No script is run by an agent against an emulator. `stage1-apply.sh` applies only the saved plans it has just made | static check |

### Redaction (R4): what is removed and how

`emu_redact` in `bin/lib/common.sh` is a `sed -E` filter. Every raw file passes through it as it is written. Nothing is redacted afterwards, so no raw file is ever edited. It replaces:

- emulator access key IDs: `EMULATOR` plus 12 upper-case hex characters. The docs give the format: "It starts with EMULATOR, followed by 12 uppercase hexadecimal characters" (cli-reference.html).
- AWS-format key IDs and unique IDs (`AKIA`, `ASIA`, `AROA` and others, plus 16 characters).
- any standalone run of 40 upper-case hex characters (the emulator secret key format). Git SHAs are lower case and are kept.
- the values of the JSON fields `AccessKeyId`, `SecretAccessKey`, `SessionToken` and `SecretString`, and of the ini keys `aws_access_key_id`, `aws_secret_access_key` and `aws_session_token`.
- SigV4 `Credential=` scopes and `x-amz-security-token` values.
- your home directory path, replaced by `~` (it contains your user name).

The IAM probe keeps the AssumeRole credentials in shell variables only and writes `assume-role.out` redacted. Run `bin/redact-check.sh` before committing a results directory. If it finds anything, do not commit that run, and report it.

## 4. Rail R1: services and endpoints

The terraform MCP provider docs (`search_provider_docs`) were not available to the agent. The provider's own guide at the pinned tag (<https://raw.githubusercontent.com/hashicorp/terraform-provider-aws/v6.73.0/website/docs/guides/custom-service-endpoints.html.markdown>) says: "Environment variables can be used to set all endpoints to one value, using `AWS_ENDPOINT_URL`". It also lists "Endpoints defined on the provider" first in the evaluation order, and lets `AWS_IGNORE_CONFIGURED_ENDPOINT_URLS` switch the environment variables off. So the rail is the explicit `endpoints {}` block for every service. `AWS_ENDPOINT_URL` (checked by P02 and P03) and the emulator's config file (`endpoint_url`) are a second and a third layer.

The "Fidelity tests" column is published data, not a result of this harness. It shows the passing and total fidelity tests per service in the v1.0.523 release asset `scores.json.gz` (<https://github.com/aws/aws-emulator/releases/tag/v1.0.523>, commit `864dd26a`, scored 2026-11-19T10:58Z). A test that names several services is counted for each of them.

| `endpoints {}` key | What calls it | Modules | Fidelity tests (pass of total) |
|---|---|---|---|
| `sts` | the provider's account check (`allowed_account_ids`); `data.aws_caller_identity` | root | 212 of 294 |
| `iam` | `aws_iam_role`, `aws_iam_role_policy`, `aws_iam_role_policy_attachment`, `aws_iam_instance_profile`, `aws_iam_service_linked_role` (`aws_iam_policy_document` is local) | foundation, neptune, identity, runtime, batch-runner, embedding-worker, workflow | 992 of 1377 |
| `s3` | `aws_s3_bucket` and 7 bucket sub-resources, `aws_s3_bucket_policy` | data-lake | 2432 of 2988 |
| `s3vectors` | `aws_s3vectors_vector_bucket`, `aws_s3vectors_index` | vectors | 204 of 224 |
| `dynamodb` | `aws_dynamodb_table` (18) | dynamodb | 2244 of 2778 |
| `sqs` | `aws_sqs_queue`, `aws_sqs_queue_policy`, `aws_sqs_queue_redrive_allow_policy` | embedding-worker | 1321 of 1604 |
| `sns` | `aws_sns_topic`, `aws_sns_topic_policy`, `aws_sns_topic_subscription` (0: no e-mail) | foundation | 595 of 676 |
| `budgets` | `aws_budgets_budget` | foundation | 38 of 44 |
| `ce` | `aws_ce_cost_allocation_tag` (count 0: activation off) | foundation | 8 of 13 |
| `cloudtrail` | `aws_cloudtrail` (count 0: trail off) | data-lake | 157 of 187 |
| `ec2` | VPC, subnets, route tables, routes, IGW, default SG, SGs and rules, VPC endpoints, flow log, `data.aws_ec2_managed_prefix_list`; the root's stand-in prefix list | network, root | 1593 of 2639 |
| `elbv2` | `aws_lb`, `aws_lb_target_group`, `aws_lb_listener` | runtime | 537 of 765 |
| `elb` | `data.aws_elb_service_account` (a static table in the provider, no request) | data-lake | 13 of 30 |
| `cloudfront` | `aws_cloudfront_vpc_origin`, `aws_cloudfront_distribution`, the cache-policy and origin-request-policy data sources | runtime | 676 of 904 |
| `ecr` | `aws_ecr_repository`, `aws_ecr_lifecycle_policy` | runtime | 366 of 511 |
| `ecs` | cluster, capacity providers, task definitions, services | runtime, embedding-worker | 694 of 1012 |
| `appautoscaling` | `aws_appautoscaling_target`, `aws_appautoscaling_policy` | runtime, embedding-worker | 154 of 164 |
| `cloudwatch` | `aws_cloudwatch_metric_alarm`, `aws_cloudwatch_dashboard` | embedding-worker, observability | 1190 of 1406 |
| `logs` | `aws_cloudwatch_log_group`, `aws_cloudwatch_log_resource_policy` | neptune, runtime, batch-runner, embedding-worker, workflow, observability | 1008 of 1303 |
| `events` | `aws_cloudwatch_event_rule`, `aws_cloudwatch_event_target` | observability | 878 of 1006 (eventbridge) |
| `sfn` | `aws_sfn_state_machine` | batch-runner, workflow | 861 of 1035 |
| `neptune` | `aws_neptune_subnet_group`, parameter groups, `aws_neptune_cluster`, `aws_neptune_cluster_instance` | neptune | 15 of 38 |
| `rds` | the Neptune management API is the RDS API family; set as a precaution | neptune | 512 of 815 |
| `secretsmanager` | `aws_secretsmanager_secret` (metadata only); the dummy values from `stage1-apply.sh` | identity | 395 of 476 |

The scripts call these services: preflight (`sts`), Stage 1 (`ec2 describe-managed-prefix-lists`, `secretsmanager put-secret-value`), the IAM probe (`s3api`, `iam`, `sts assume-role`), and C and F (`sqs`). Every CLI call passes `--endpoint-url "$EMU_ENDPOINT"`.

## 5. Stage 1 design

**Ordered, module-by-module apply.** The emulator is expected to lack or diverge on some services: Neptune (15 of 38 fidelity tests), CloudFront, ECS behaviour without an image, and others. One plain apply has two problems. First, a plan-time data-source error (for example the CloudFront managed cache policy in `modules/runtime`) stops the whole plan, so nothing is attempted. Second, an apply reports only what failed, not what was never tried. So `stage1-apply.sh` runs 14 steps in dependency order:

foundation, data-lake, dynamodb, vectors, network, neptune, runtime-core, runtime, embedding-worker, batch-runner, workflow, identity, observability, all

How the steps work:

- Each step makes and applies its own saved plan (`-target`), with its own raw logs. A failed step does not stop the next one.
- `runtime-core` targets every runtime resource except CloudFront, so a CloudFront gap does not hide ECR, ECS, IAM and the ALB.
- Terraform pulls a step's dependencies into its plan. A resource whose dependency failed is tried again there, and it stays NOT ATTEMPTED if it cannot be reached.
- The last step, `all`, is untargeted.
- Each step is bounded by `timeout --signal INT` (default 600 s), so a create that the emulator never completes, such as a Neptune cluster waiting for `available`, cannot stall the run.

`stage1-inventory.sh` then classifies every address from the raw `-json` streams, the saved-plan JSON and the final state:

- **CREATED**: in the final state and not tainted.
- **FAILED**: an error or `apply_errored` names the address, or the state shows it tainted. The HTTP status and error code come from the SDK text, for example `StatusCode: 501` and `api error NotImplemented`.
- **NOT ATTEMPTED**: planned, but never created and never errored.
- **NOT ATTEMPTED (plan failed)**: a step whose plan failed adds one such row per target.

**Stage 1 deviations from the course root** (`terraform/main.tf`):

| ID | Deviation | Why |
|---|---|---|
| D1 | No `import` blocks for the hand-made `ScholarChainReadOnly` role. `modules/foundation` creates it in the emulator | The role does not exist in the emulator |
| D2 | Environment `emulator` (prefix `scholarchain-emulator`), owner `emulator-rehearsal`, no budget e-mail, synthetic image tag of 40 zeros | Synthetic values only (R4). No image exists in the emulator's ECR, so no ECS task runs |
| D3 | The CloudFront origin-facing prefix list is looked up by name (`lookup`). If the emulator has none, a labelled emulator-only stand-in list (RFC 5737 range) is used instead (`standin`). The script decides from a `describe-managed-prefix-lists` probe and records the probe | The course pins a real-AWS prefix-list ID (`course.tfvars`) |
| D4 | Embedding queue visibility timeout of 10 s (variable `embedding_visibility_timeout_seconds`; the course uses 300 s, `envs/course/main.tf:272, :321`). The worker command's `--visibility-timeout-seconds` follows it, because the module precondition requires them to be equal. `maxReceiveCount = 3` and the DLQ come from the module unchanged (`modules/embedding-worker/main.tf:147-165`) | Experiment F then takes about a minute (work order item 3) |

Everything else is the course value: `course.tfvars` (which holds no secret, no e-mail and no account ID by its own header) or the `envs/course/variables.tf` defaults.

**IAM probe.** It is standalone and needs no Stage 1. It creates four probe buckets and a role that carries exactly the pre-fix loader S3 statements: `modules/runtime/main.tf` at `c6668b9`, lines 226-273, before the fix `5e0242b` (P14-WO-01). It assumes the role, then tries `PutObject` to `semantic-context/` (403 AccessDenied on real AWS, `docs/agent-runs/phase-14/run-status.md:74`, cause at `:76`) and three control calls. One deviation: the probe role trusts `arn:aws:iam::000000000000:root`, because the real `ecs-tasks.amazonaws.com` trust cannot be assumed by a person. The docs warn that the emulator "doesn't evaluate AWS Identity and Access Management (IAM) policies and resource-based policies the way AWS does. Don't use it to test security" (what-is-service.html, Limitations). So a 200 here is an emulator result, not evidence that the policy was right.

**Experiment C rehearsal.** Drain seconds in `summary.md` start at the stand-in's first delete (`consumer/consumed.csv`), not at the backlog peak. The time before you start the consumer is therefore not counted (`bin/analyse.sh` header; the definition is printed in `summary.md`). The messages use the real `embedding-job-v1` format (`modules/rag/.../worker/EmbeddingJob.scala:105-117`, `prompts/schemas/embedding-job-v1.schema.json`; header of `bin/c-enqueue.sh`). The depth collector and the stand-in consumer take the endpoint, region and queue URLs as parameters, with no emulator default. Each script writes `counters.json` `{"totalQueries": 0}` for `scripts/run-experiment.sh`. In this harness `--target aws` is refused. A Phase 15 work order with a human cost approval would enable it.

## Why the application is not pointed at the emulator (fact 2, checked)

- Deployed mode refuses every `awsEndpoints.*` override: `DeployedComposition.scala:107-112`, applied to the batch families at `BatchMain.scala:548`.
- Stub mode accepts only `http://127.0.0.1` or `http://localhost`: `LiveClients.scala:108` and `:140-150`. The emulator serves HTTPS only, with a per-start certificate, and the JVM would need its `truststore.p12` (point-sdk-to-emulator.html, "To trust the emulator certificate in Java").

Stage 3 therefore uses a stand-in consumer. Stage 2 would take a production change, routed to `storage-engineer` and `service-engineer` after Phase 15: an emulator access mode that allows `https://127.0.0.1:<port>` endpoints with a custom trust store and path-style S3, plus its tests.

## Work-order facts: what the agent checked

1. Confirmed from the docs, with one detail added. The documented Dockerfile and base image are as stated, and the documented `ADD` uses the floating `LTS/latest/...` package, which this harness pins. The emulator serves HTTPS on `127.0.0.1:9297` with a per-start certificate, writes its files under `~/.aws/emulator/<port>/`, uses account `000000000000`, keeps state in memory, returns 501 `NotImplemented` (fidelity.html), has telemetry on by default, needs path-style S3, and does not evaluate policies like AWS.
2. Confirmed by reading the cited lines.
3. Confirmed: `SECRET_PATH_RE` at `.claude/hooks/guard-dangerous.sh:41` covers `.aws/`, `.pem` and `.p12`.
4. Respected. Nothing in this work initialised, planned or applied `infra/terraform/envs/course/`. Only its `.tf` files, `course.tfvars` and the lock file were read.
5. Confirmed: `maxReceiveCount = 3` at `modules/embedding-worker/main.tf:159-162`; 300 s in `course.tfvars` and `envs/course/main.tf`; the Terraform and provider pins in `envs/course/versions.tf`.
