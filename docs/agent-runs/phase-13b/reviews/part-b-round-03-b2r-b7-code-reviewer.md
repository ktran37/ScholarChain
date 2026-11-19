## Verdict: APPROVE WITH CONDITIONS

Nothing blocks the B2-REPAIR-01 repair or B7. All five R1 findings in scope are closed.

- **B2-REPAIR-01:** the fence and the source scan cannot pass vacuously, and the BatchMain ENTRYPOINT is fixed.
- **B7:**
  - The `[family] + args` contract agrees end to end.
  - Per-task env and Secrets Manager grants come from one map (`role_secrets`).
  - No deployment path can set endpoint overrides, base URLs or localhost URLs.
  - The deployer IAM change is the minimum needed.
  - The offline tests use only the mock provider.

The conditions are R3-01 (rollback.sh and the batch image) and R3-02 (the B7 raw test logs are not saved). Both must close before the Part B human gate.

## R1 findings

- **R1-04: CLOSED.** `project/ClasspathFence.scala:58-67` now rejects:
  - any `software.amazon.awssdk:*-client` other than `url-connection-client`;
  - the `.crt` organization and all its sub-organizations;
  - an AWS or CRT artifact on the AWS-free modules.

  url-connection-client is still required (`:82-84`). The negatives are at `VersionLedgerSpec.scala:1490-1544`. The narrow residual is in R3-09.
- **R1-05: CLOSED for the scope it named.** The scan (`VersionLedgerSpec.scala:1651-1764`) reads `build.sbt` plus every `project/**/*.scala|*.sbt` outside `target/`.
  - It cannot pass vacuously: it asserts it sees 7 named files (`:1714-1722`), and it self-checks that `Dependencies.scala` names the organization (`:1726-1729`).
  - It is case-insensitive.
  - `ClasspathFence.scala` may name the organization only on the exact `awsOrg` line, with no sbt DSL.
  - The negatives include `project/Libs.scala` with `kms`.
  - Residual scope gaps are in R3-03.
- **R1-06: CLOSED.** `docker/batch/Dockerfile:25` runs `... -cp /opt/scholarchain/services.jar org.scholarchain.services.batch.BatchMain "$@"`. The negatives cover a dropped, moved or replaced class, `-Xmx` before the class, and `-jar` (`VersionLedgerSpec.scala:350-366`). The image cannot run until B6 adds BatchMain (unchanged).
- **R1-07: CLOSED.** The final B2 inputs predate the assembly:
  - `build.sbt` 02:25:55, Dockerfile 02:28:06, assembly at 02:29:22.
  - Run 2 at 02:55:56 reported "up to date".
  - `ls -lT` shows the jar at 02:29:22, 38,851,540 bytes, as the report says.
  - I could not inspect the jar's contents myself (assumption 2).
- **R1-08: CLOSED.**
  - `build.sbt` `runtimeEntries` maps every entry (`cp.map`).
  - An entry without a moduleID is a problem (`ClasspathFence.scala:73-76`).
  - The log is `org:name:revision`; check log lines 13-228 show 8 modules and "httpClientFence: passed".
  - The wiring spec (`VersionLedgerSpec.scala:1587-1649`) rejects a skipped module, ignored problems, a filter, a dropped revision and a dropped log.

## Contract checked end to end (B7)

1. `run-batch-task.sh:113-118` builds `[$FAMILY] + args`: at most 63 args, each 1..1024 characters, no control characters. `--command-json` is refused.
2. The state machine accepts it (`batch-runner/main.tf:135-137`): 1..64 elements, and `command[0] = family`.
3. `ContainerOverrides` carries only `Command` (`:177`), so the environment cannot be overridden at run time.
4. The task definitions set no command (`runtime/main.tf` batch task definition comment).
5. The Dockerfile `"$@"` places the arguments after BatchMain.
6. The embedding worker's command must be `[]` or start with `embedding` (`embedding-worker/main.tf:40-45`; also in `envs/course/variables.tf`).

The families `loader`, `embedding` and `entity-resolution` are the `batch_env` keys.

**Env and IAM.** `runtime/main.tf` `role_secrets` builds both the GetSecretValue resources (`role_secret_arns`) and `task_model_env` (`:389-402`). The tests cross-check each task's `*_SECRET_ID` values against its role policy. Layered refusals:
- `app_config` refuses `secrets.*`, `queues.*`, `awsEndpoints.*`, `*.baseUrl` and the provider switches (`envs/course/variables.tf`).
- `config_env` refuses the same on the derived env names, plus localhost URLs (`runtime/main.tf:55-66`, same in embedding-worker).
- `deployment_env.tftest.hcl` applies to the mock provider and asserts the final per-task values.

Env names match B3's `ConfigSchema` fields.

**Deployer role** (`identity/main.tf`):
- The six documented push actions plus DescribeImages, on exactly the services and batch repositories.
- Asserted by `scoped_image_push`.
- This is the minimum deploy.sh needs. It is a security change for the human.

**No AWS.**
- Only the `aws` provider is pinned (`versions.tf`).
- Every test file declares `mock_provider "aws"`.
- The diff adds no provisioner, local-exec or external data source.
- The B7 report says no plan, apply or AWS CLI call was made.

## Findings (by severity)

**P13B-R3-01 (MEDIUM; condition before the Part B gate). Owner: infra-engineer.**
- **Where:** `scripts/rollback.sh:157`, unchanged by B7. It runs describe-images on the services repository only.
- **Problem:** rollback plans HEAD's configuration at the target `image_tag`. The batch task definitions and the embedding worker service then point at `batch:<target>`.
  - For any pre-B7 SHA that tag was never pushed.
  - A post-B7 SHA can also lose its batch tag independently.
- **Effect:** the API rolls back fine, but the batch tasks and any scaled worker fail to pull their image. A worker that is running during the rollback is redeployed onto a missing image.
- **Manifests:** the v1-manifest refusal in deploy.sh does not affect rollback, because rollback.sh reads no manifest. Redeploying a pre-B7 package needs a v2 rebuild, which package.sh at HEAD produces.
- **Fix:**
  - rollback.sh also runs describe-images on `<batch repo>:<target>`. If the tag is missing, it refuses, unless the record carries an explicit key such as `allow-missing-batch-image: yes`. Add tests.
  - Document this in the scripts README and the infra README.
  - The deployer role already allows DescribeImages on the batch repository.

**P13B-R3-02 (LOW; condition before the gate). Owner: orchestrator (archive), infra-engineer (supply). Provenance (CLAUDE.md rule 3).**
- **Problem:** none of the B7 raw outputs is saved under `docs/agent-runs/phase-13b/part-b/verification/` (only sbt logs are there). That covers:
  - `test-terraform-offline.sh` ("PASS: 65"), `run-all.sh`, trivy, shellcheck;
  - the two mutant summaries (25/24, then 7/7);
  - the fail-before runs against HEAD.
- **Fail-before is incomplete:**
  - The report names only `task_model_env` (runtime) and `fixed_by_terraform` (batch-runner).
  - At HEAD, the five new `expect_failures` refusal runs in runtime should also fail. So should the new course, identity and embedding-worker runs. None of that is reported.
- **Fix:** rerun once and save the logs with sha256 entries:
  - the HEAD-copy fail-before for every module;
  - `test-terraform-offline.sh`, `run-all.sh`, trivy and mutants.

**P13B-R3-03 (LOW). Owner: build-engineer. Residual scope of the R1-05 scan** (`VersionLedgerSpec.scala:1663-1679`).
- sbt also loads build files that the scan never reads:
  - root `*.sbt` files other than `build.sbt`;
  - `*.sbt` files in subproject base directories, for example `modules/storage/extra.sbt`;
  - `project/**/*.java`.
- `modules/storage/**` is storage-engineer's territory. So an unapproved `software.amazon.awssdk:kms` on storage would bypass the approval record, the text checks and the fence; the fence allows any non-client SDK artifact there.
- None of these files exists today (`ls`).
- **Fix:** add those globs to `buildSourceFiles`, or fail on any `*.sbt` other than `build.sbt` and `project/plugins.sbt`. Add negatives.

**P13B-R3-04 (LOW). Owner: service-engineer (P13B-B6); the human for the IAM choice; infra-engineer for the B7 follow-up. Contract items that B7 leaves for B6.**
- (a) The batch tasks and the worker no longer get `SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID`. `apiTokenSecretId` is read in `modules/services/src/main` (`git log -S` finds the Phase 10 commit). BatchMain must not require it.
- (b) The one-off `embedding` task role cannot consume the queue (its queue policy denies it). B6 must run `embedding` as the worker only, or the human approves an IAM and queue-policy change.
- (c) `worker_command` defaults to `[]`, and BatchMain exits non-zero on no arguments. Until the B7 follow-up sets `["embedding", ...]`, a queued message scales a worker that crash-loops. No embedding job should be submitted before then.
- (d) `check_family_args` (`run-batch-task.sh`) is a TODO stub that accepts any arguments.

**P13B-R3-05 (LOW). Owner: infra-engineer. Defence in depth for endpoint overrides.**
- **Where:** `runtime/main.tf:57-60` and `embedding-worker/main.tf` (config_env); the env asserts in the tests.
- **Problem:** the validations match only `SCHOLARCHAIN_*` names. The AWS SDK for Java v2 also honours `AWS_ENDPOINT_URL` and `AWS_ENDPOINT_URL_<SERVICE>`, and `JAVA_TOOL_OPTIONS`/`JAVA_OPTS` can carry `-Daws.*` system properties.
- **Why only LOW:** envs/course cannot produce these names (every key gets the `SCHOLARCHAIN_` prefix). A module input from another root could.
- **Fix:** add `^AWS_ENDPOINT_URL` and `^JAVA_(TOOL_)?OPTS$` to the refusal regex and the "no override" asserts.

**P13B-R3-06 (NIT). Owner: infra-engineer.**
- The worker's env and its grant come from one variable (`var.voyage_secret_arn`), not from `role_secrets`.
- They are cross-checked by the `worker_task` assert, so they agree today. It is not literally "one map".
- Optional: pass `role_secrets["embedding"]` into the module.

**P13B-R3-07 (INFO). Owner: the human.**
- The provider is derived from which secrets a role reads (`secret_provider_env`, `runtime/main.tf:394-398`), and the provider switches are refused in `app_config`.
- So selecting `llmProvider = bedrock` (the `enable_bedrock_invoke` route) needs a reviewed Terraform change by infra-engineer, not a variable.

**P13B-R3-08 (INFO).** The state machine's `$in.command[0] = $in.family` is tested only as a string (`batch-runner/tests/offline.tftest.hcl`); no JSONata evaluator runs. Reading the code, the semantics are correct. Existing practice for `Validate`.

**P13B-R3-09 (NIT). Owner: build-engineer.**
- `forbidden` (`ClasspathFence.scala:62`) catches `*-client` only in the exact `software.amazon.awssdk` organization.
- A third-party `SdkHttpService` implementation in another organization (for example an OkHttp adapter) would pass. Low risk with the exclusions in place.

## Report contract

STATUS: DONE

OWNER: code-reviewer

WORK ORDER: P13B-B9 round 3. A read-only re-review of P13B-B2-REPAIR-01 (close or keep open R1-04 to R1-08), and a review of P13B-B7 (Terraform per-task env and IAM, package.sh, deploy.sh, run-batch-task.sh, offline tests). Both are uncommitted in the working tree.

FILES CREATED: none

FILES MODIFIED: none

COMMANDS RUN:
- `git -C ... status --short`: BLOCKED. Reran as `git status --short`: exit 0.
- `ls` of the phase-13b reviews, agent-reports and work-orders folders: exit 0
- `git diff build.sbt`: 0
- `git diff --stat` (spec, build, Dependencies): 0
- `git diff <spec> | grep -n -i -e ...` (2 calls): 0
- `ls` of the repo root, modules/storage, modules/rag, modules/services and project: 0
- `ls -la` part-b and verification: 0
- `ls -lT` on the 6 B2 files and `.claude/.last-test-run`: 0
- `ls -lT` services assembly jar: 0
- `git diff` on these, each exit 0:
  - `modules/runtime/main.tf`
  - embedding-worker and dynamodb `main.tf`
  - envs/course `main.tf` and `variables.tf`
  - batch-runner and identity `main.tf`
  - batch-runner and identity tests
  - runtime tests
  - embedding-worker and course tests
  - `run-batch-task.sh`, `package.sh`, `deploy.sh`
  - test-deploy, fakes, lib.sh, test-terraform-offline
  - test-run-batch-task and test-package
  - both READMEs and `mutants.sh`
- `git diff --stat scripts infra/terraform`: 0
- `git diff infra/terraform | grep -n -i -e provisioner -e local-exec -e external`: 1 (no match)
- `git show HEAD:<runtime tests> | grep ...`: 0
- `git show HEAD:<course tests> | grep ...`: 0
- `git show HEAD:scripts/rollback.sh | grep ...`: 0
- `git show HEAD:<ConfigResolver.scala> | grep ...`: 0
- `git show HEAD:<ConfigValidator.scala> | grep ...`: 0
- `git diff <ConfigSchema.scala>`, `git diff <ConfigSchema> | grep`, `git diff <ConfigValidator> | grep` (2 calls), `git diff <ConfigModel> | grep`: 0
- `git log --oneline -S apiTokenSecretId -- modules/services/src/main`: 0
- `.claude/hooks/validate-agent-files.sh --all`: 0
- Read was used on:
  - the work orders (R3, B2-REPAIR-01, B7) and the reports (B2-REPAIR-01, B7);
  - the R1 and R2 reviews;
  - `ClasspathFence.scala`, `docker/batch/Dockerfile`, `VersionLedgerSpec.scala:1470-1779`;
  - the check log (lines 1-60, 200-239, 2800-2877);
  - `deployment_env.tftest.hcl`, the head of `image_tag_change.tftest.hcl`, `versions.tf`, `providers.tf`;
  - `envs/course/main.tf:140-329`, `batch-runner/main.tf:100-209`, `runtime/main.tf:50-67` and `:370-417`, `embedding-worker/main.tf:36-45`;
  - `run-batch-task.sh:118-157`, `test-terraform-offline.sh`.
- The Grep tool was not available in this session.

TEST RESULTS: not run by me. sbt and terraform are outside my allowlist, and the work order forbids them.
- **B2-REPAIR-01 check log** (`docs/agent-runs/phase-13b/part-b/verification/p13b-b2-repair-01-sbt-check.txt`):
  - "httpClientFence: passed" at line 228.
  - Module totals 977 / 786 (1 skipped) / 47 / 101 / 299 / 209 / 145 / 319 / 1284, all with Failed 0.
  - "[success] Total time: 1520 s ... 2:55:32 AM".
  - "VersionLedgerSpec finished: 0 failed, 0 ignored, 119 total".
  - "Recorded passing gate" and "[exited with code 0]".
  - Every in-scope B2 file was last changed at or before 02:29:55, and the check started at 02:30:10.
- **B7:** results are known only from the report (`PASS: 65 terraform test runs`; run-all with 0 failed files; mutants 7/7 after the fix). No raw log is saved (R3-02).

VALIDATION RESULTS:
- `validate-agent-files.sh --all`: VALIDATION PASSED (18 agents, hooks, commands, JSON).
- No constitutional file is in `git status`.
- B2 touched only `build.sbt`, `project/*` (not `Versions.scala`) and `docker/**`.
- B7 touched only `infra/terraform/**` and `scripts/**`.

ASSUMPTIONS:
1. The B7 test, trivy, mutant and fail-before outputs happened as the report describes. I saw no raw output (R3-02).
2. The jar contents (no Netty, Apache or CRT classes; one SdkHttpService provider) are taken from the B2-REPAIR-01 report. Only the jar's size and timestamp were checked by me.
3. `terraform test` with `mock_provider "aws"` in every test file makes no AWS call. Only the aws provider is pinned, and the diff adds no provisioner or external data source.
4. The JSONata semantics of `$in.command[0]` were checked by reading the code only.

RISKS: guard blocks, quoted verbatim. I did not reissue any blocked command in another form; I used Read or a plain allowlisted command instead.
- "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --short". Rerun as plain `git status --short`.
- "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer". This hit four commands:
  - a standalone grep on `VersionLedgerSpec.scala`;
  - a grep on the check log;
  - `git diff infra/terraform | grep` with an escaped quote;
  - `git show HEAD:course.tfvars | grep` with a backslash.
- "BLOCKED ... What: command not on the code-reviewer read-only allowlist: grep -n "R2-0" .../part-b-round-02-b3-code-reviewer.md". I read the file with Read instead.
- "BLOCKED ... What: command not on the code-reviewer read-only allowlist: git grep -n -e "required_providers" -A8 -- infra/terraform/envs/course". I read `versions.tf` with Read instead.
- "BLOCKED by .claude/hooks/guard-dangerous.sh What: terraform apply/destroy (or wrapper or -auto-approve) Why: Only a human, after reviewing the plan and cost, may change live infrastructure." This was a `git diff infra/terraform scripts | grep` whose search patterns included that phrase as text. I did not search for those phrases again. I only searched for provisioner, local-exec and external.

Review risks:
- R3-01: rollback onto a missing batch image.
- The B7 evidence is not preserved (R3-02).
- The batch image cannot run until B6.
- The combined tree has moved since the 02:55 check (B4 is in flight), so R2-03's fresh final `sbt check` still applies.

MANUAL ACTION REQUIRED:
- The human reviews the deployer IAM change: ECR push and DescribeImages on the batch repository (`identity/main.tf`, Sid `PushImages` and `LookUpImages`).
- The human decides R3-04(b): either the worker is the only embedding runner, or an IAM and queue-policy change is approved.
- The human confirms that no embedding job is submitted before the B7 follow-up sets `embedding_worker_command`.
- Before any apply, the human runs the real plan with the cost and destruction review (expected: 5 task-definition replacements, nothing stateful).

BLOCKED-ON OWNER:
- infra-engineer: R3-01 (rollback.sh batch-image check plus tests); R3-05; R3-06 (optional); the per-family argument follow-up after B6.
- build-engineer: R3-03; R3-09 (optional).
- service-engineer (P13B-B6): R3-04 (a), (b), (d).
- orchestrator: R3-02 (archive the logs with sha256).

BLOCKED-ON EVIDENCE: none for this verdict. To close R3-02:
- saved raw outputs of `test-terraform-offline.sh`, `run-all.sh`, trivy, mutants, and the HEAD-copy fail-before for every changed module;
- a fresh `sbt check` of the final combined tree (R2-03).

NEXT GATE: The orchestrator routes R3-01 to infra-engineer, R3-02 to the orchestrator and infra-engineer, and R3-03 to build-engineer, then requests a P13B-B9 round-4 re-review of those fixes. B6 and the B7 follow-up are reviewed in their own rounds. Then the Part B human gate: the IAM review, the plan and cost review, and the fresh `sbt check`.
