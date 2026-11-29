# Phase 17 redeploy: read-only checks, cost estimate and run plan (PROPOSED)

Orchestrator, 2026-11-29 02:10 CST. Status: PROPOSED, waiting for the human's go. Nothing in AWS was called for this file. Every price below is from a public page; no account cost call was made.

## 0. Before anything else

- **Phase 14 Anthropic key:** the human confirmed in chat on 2026-11-29: "yes, the Phase 14 key was revoked".

## 1. Read-only checks (offline, 2026-11-29)

| Check | Result |
|---|---|
| `git status`, `git log` | `main` = `origin/main` = `da9fe953fb80d7a055ca9d3f69fa50565547cb29`, tree clean |
| Code since the graph service | `b3466a9..da9fe95` changes only five Spark test files outside docs and datasets; `188caf2..da9fe95` changes only `docs/agent-runs/phase-17/commit.txt` |
| Terraform state `envs/course` (local file, read with `jq`, no AWS call) | serial 1224, **0 resources** (backup serial 1222 held only the Phase 16 key entry). State and `course.local.tfvars` are gitignored |
| `course.tfvars` | `db.t4g.medium`, API 1..3 (60 requests per task per minute), graph 1..2 (CPU 60 %), worker 0..1, Container Insights disabled, no NAT, internal ALB behind a CloudFront VPC origin, budget $25 with alerts $10/$15/$20 (Phase 15 overrode them to $13/$19/$22 in `course.local.tfvars`) |
| Deploy order (`infra/terraform/README.md`, "Deploy order") | bootstrap plan (ECR), record, deploy; full plan, record, `deploy.sh --push-image`, secrets put in place from a second terminal during the apply; loader batch task; smoke |
| Smoke data | the shortest path (Phase 14) is one loader task over the committed Phase 7 sample run `run-9e35908d…` plus its enrichment run `run-b0a79192…`, uploaded by the human; smoke question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" `--no-topic`. The fixtures are unchanged since 2026-11-12 (before the real ORCID subset of 2026-11-28) and were built with `--sv orcid=SYNTHETIC`, so no real ORCID data goes to AWS. No EMR run is needed |
| Rollback precondition | `rollback.sh` needs `<services>:<sha>` and `<batch>:<sha>` in ECR. ECR is new and empty, so an earlier tag exists only if a deploy pushes it. Any target before `b3466a9` lacks the graph role and would fail smoke step 4b |
| `aws-api` MCP server | failed to connect in this session; not needed (the human runs every AWS command) |

## 2. Cost estimate (public prices, us-east-1)

Sources, read 2026-11-29: Neptune instance price from the public AWS price file `b0.p.awsstatic.com/pricing/2.0/meteredUnitMaps/neptune/USD/current/neptune.json` (db.t4g.medium $0.0930/h; db.r6g.large $0.3287/h, not used); https://aws.amazon.com/neptune/pricing/ (I/O $0.20 per million, storage $0.10/GB-month); https://aws.amazon.com/fargate/pricing/ (ARM $0.03238/vCPU-h, $0.00356/GB-h); https://aws.amazon.com/vpc/pricing/ (public IPv4 $0.005/h); https://aws.amazon.com/elasticloadbalancing/pricing/ (ALB $0.0225/h, $0.008/LCU-h); https://aws.amazon.com/cloudfront/pricing/pay-as-you-go/ (always free 1 TB and 10M requests a month; VPC origins free); https://aws.amazon.com/secrets-manager/pricing/ ($0.40/secret-month, $0.05 per 10k calls); https://aws.amazon.com/cloudwatch/pricing/ (alarm $0.10/month, 3 dashboards free, logs $0.50/GB); https://aws.amazon.com/ecr/pricing/ ($0.10/GB-month); https://aws.amazon.com/dynamodb/pricing/on-demand/ ($0.625/M writes, $0.125/M reads); https://platform.claude.com/docs/en/about-claude/pricing (Claude Haiku 5.5 $0.10/M input, $0.50/M output up to 100k-token prompts); https://docs.voyageai.com/docs/pricing (voyage-4-lite $0.02/M tokens, first 200M tokens free; page updated 2026-11-25).

### 2.1 Idle stack, per hour

| Item | Per hour |
|---|---|
| Neptune writer db.t4g.medium | $0.0930 |
| ALB (internal) + under 1 LCU | $0.0225 + about $0.008 |
| API task 0.25 vCPU / 1 GB ARM | $0.0117 |
| Graph task 0.25 vCPU / 1 GB ARM | $0.0117 |
| Public IPv4, one per running task (2) | $0.0100 |
| Secrets Manager, 3 entries | $0.0017 |
| CloudWatch: about 21 alarms (incl. target-tracking alarms), logs | about $0.003 + logs |
| CloudFront, VPC origin, gateway endpoints, ECR storage, DynamoDB/S3 Vectors storage | about $0 |
| **Idle total** | **about $0.16/h; planned at $0.20/h** for unitemised items |

Under load: each extra API or graph task +$0.0167/h (task + IPv4); at most 2 extra API and 1 extra graph for under 1 h: under $0.05.

### 2.2 One-off costs

| Item | Expected | Bound used |
|---|---|---|
| Bootstrap (ECR), image builds (local), pushes (transfer in free), ECR storage | < $0.01 | $0.05 |
| Loader task (2 vCPU / 16 GB ARM, $0.127/h with IPv4), Phase 14 took about 2 min; Neptune bulk-load I/O, DynamoDB writes, S3 for a 2.7 MB run; Voyage for a few hundred summaries (inside the free tokens) | $0.02 | $0.10 (30-minute task bound) |
| EMR | none: no pipeline run in this window | $0 |
| LLM queries (Haiku 5.5), **capped at 30 real queries for the whole window**: smoke runs <= 8, experiment <= 12, demo checks and recording <= 10. Audited live cost $0.0056 per query (Phase 15 smoke 6), D measured $0.0025; worst case $0.11 per query (Phase 15 D manifest) | 30 x $0.0056 = $0.17 | 30 x $0.11 = $3.30 |
| Elasticity experiment, AWS part (extra tasks, about 3k DynamoDB reads, about 15k CloudFront requests inside the free tier, Neptune I/O, CloudWatch reads) | $0.05 | $0.15 |
| Inventory and cleanup (read-only calls, destroy) | $0 | $0 |

### 2.3 Live window total (at most 6 hours, first apply to end of cleanup)

| | Expected | Upper |
|---|---|---|
| Idle stack 6 h | 6 x $0.16 = $0.96 | 6 x $0.20 = $1.20 |
| One-off AWS | $0.08 | $0.30 |
| LLM | $0.17 | $3.30 (every query at the worst case) |
| **Total** | **about $1.21** | **about $4.80 (<= $5)** |

Spend so far about $6 to $10 (Phase 14 to 16 records), so the project stays at or below about $15 of the $25 cap. AWS billing lags about 24 h. Optional guard the human can set: an Anthropic console spend limit.

### 2.4 Proposed live window

- **Start:** the bootstrap `deploy.sh --execute` (first apply). **Latest end:** start + 6:00, cleanup finished. Each deploy record states both times.
- Planned use: bootstrap 0:15, full plan and record 0:20, full deploy 0:45, loader 0:20, image deploy and smoke 0:30 (goal 1 at about 2:10), two rollback legs 0:30, elasticity 0:50, demo checks 0:20, recording 0:45, inventory and cleanup 0:35. Slack about 0:00 to 0:20, so the experiment code must be ready and reviewed before the start.
- Stop rule: at start + 5:15, if the recording has not started, the orchestrator stops and asks (cleanup needs about 35 minutes).

## 3. Decisions the human makes before the go

- **D1 (rollback target, recommended):** the first full deploy uses image `188caf2` (configuration from HEAD, which is `da9fe95` plus records), then an image-only deploy to `da9fe95` (goal 1 is checked there), then `rollback.sh` to `188caf2` and `rollback.sh` back to `da9fe95`. `188caf2` is the only earlier commit `deploy.sh` accepts at this HEAD (`da9fe95` differs from it only under `docs/agent-runs/`). Its code is identical to `da9fe95`, so the rollback proves the mechanism (new task-definition revisions, image digests, revision check, smoke), not a behaviour change. Any target before `b3466a9` breaks the three-service shape (smoke step 4b).
- **D2 (commits):** every record must be committed before its `--execute`, and the experiment code must be committed after the last `deploy.sh` (until then HEAD may differ from the source commit only under `docs/agent-runs/`). So about 5 small record commits by the human (`phase-17 human: approval record ...`, plan evidence included), one experiment-code commit, and the two content commits (live results; docs, inventory and gate). That is more than 3.
- **D3 (elasticity design):** section 5, step 14 and the design below the table.

## 4. Approval records (drafted in `drafts/`, every box ticked, signature blank; the human copies, signs, commits; the draft is deleted after the copy)

| # | Draft | Real name | Key values |
|---|---|---|---|
| R1 | `drafts/deploy-bootstrap-proposal.md` | `human-gate-deploy-bootstrap-da9fe95.md` | git-sha `da9fe95`, bootstrap plan sha256, window start and latest end |
| R2 | `drafts/deploy-full-proposal.md` | `human-gate-deploy-full-188caf2.md` | git-sha `188caf2`, full plan sha256, `allow-destructive: no`, `allow-scale-down: no`, cost lines, window times |
| R3 | `drafts/batch-loader-proposal.md` | `human-gate-batch-loader-p17.md` | task definition and command-sha256 from the dry run, attempt 1, max-minutes 30, $0.02 / $0.10 |
| R4 | `drafts/deploy-image-proposal.md` | `human-gate-deploy-image-da9fe95.md` | git-sha `da9fe95`, image-only plan sha256 |
| R5 | `drafts/rollback-back-proposal.md` | `human-gate-rollback-course-188caf2.md` | target-sha `188caf2`, `allow-missing-batch-image: no` |
| R6 | `drafts/rollback-forward-proposal.md` | `human-gate-rollback-course-da9fe95.md` | target-sha `da9fe95` |
| R7 | `drafts/experiment-elasticity-proposal.md` | `human-gate-experiment-p17-g-elasticity.md` | manifest path and sha256, git-sha, max-cost-usd |
| R8 | `drafts/cleanup-proposal.md` | `human-gate-cleanup-course-2026-11-29.md` | destroy-count from list mode, `data-loss-acknowledged: yes` |

R1, R5 and R6 can be drafted now (no plan needed). The full cleanup removes all three key entries with no recovery window (as in Phase 15); `cleanup.sh --env course --anthropic-secret` (list mode) then confirms nothing is left, and its own record is needed only if it lists the entry.

## 5. Run plan (the human runs every AWS command; plan terminal = read-only keys exported, apply terminal = `AWS_PROFILE=scholarchain-tf`, never the same terminal)

Before the window (offline, no AWS): experiment-engineer writes the elasticity load and collector in a separate worktree; code-reviewer reviews it; tests and `sbt check` pass there. The main checkout stays clean.

| # | Who | Command | Record | Stop condition |
|---|---|---|---|---|
| 1 | human | `aws login --profile scholarchain`; plan terminal: `eval "$(aws configure export-credentials --profile scholarchain-readonly --format env)"` | none | login fails |
| 2 | human, plan terminal | `AWS_REGION=us-east-1 scripts/plan.sh --env course --bootstrap` | none | anything but 4 adds (2 ECR repos, 2 lifecycle policies) |
| 3 | orchestrator, human | R1 drafted, copied, signed, committed | R1 | |
| 4 | human, apply terminal | `scripts/deploy.sh --env course --plan-file <bootstrap>.tfplan --approval-record docs/agent-runs/phase-17/human-gate-deploy-bootstrap-da9fe95.md` (dry run), then with `--execute`. **Window starts.** | R1 | not "4 added" |
| 5 | human, plan terminal | `AWS_REGION=us-east-1 scripts/plan.sh --env course --image-tag 188caf2<full 40 hex> --var-file infra/terraform/envs/course/course.local.tfvars` | none | any delete or replace; a create outside the expected set |
| 6 | orchestrator | plan review in `verification/p17-redeploy/plan-full-review.md`: every create with its cost; the deployer statement `ReadRuntimeServices` (`ecs:DescribeServices` on the API and graph service ARNs, a security change for the human); IAM and stateful changes; import lines | | review finds a surprise: stop and ask |
| 7 | human | R2 signed, committed | R2 | |
| 8 | human, apply terminal | `scripts/deploy.sh --env course --plan-file <full>.tfplan --approval-record docs/agent-runs/phase-17/human-gate-deploy-full-188caf2.md --push-image --skip-smoke` (dry run), then `--execute`. Second terminal, as soon as the entries exist: `aws secretsmanager put-secret-value --secret-id <arn> --secret-string file://<local file>` for api-token, anthropic, voyage | R2 | apply error, tainted resource, or services not stable 20 min after the keys are in place |
| 9 | human | upload the two fixture folders (`aws s3 cp --recursive --exclude "*.crc"`) to `graph/spark/snapshot-2026-11-05/run-9e35908d2405e70f02d7e11b7fb56137/` and `curated/hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/enrichment/` | | upload error |
| 10 | human | `scripts/run-batch-task.sh --env course --family loader --args-json '["--snapshot","snapshot-2026-11-05","--run-id","run-9e35908d2405e70f02d7e11b7fb56137"]' --max-minutes 30` (dry run; R3 from its lines), then with `--approval-record ... --execute` | R3 | exit other than 0; exit 5 waiting on Neptune allows one more pass under a new record |
| 11 | human, plan terminal | `scripts/plan.sh --env course --image-tag da9fe953fb80d7a055ca9d3f69fa50565547cb29 --var-file ...`; review: only the image-tag changes (task definitions replaced, services and the batch state machine updated) | R4 | anything else |
| 12 | human, apply terminal | `scripts/deploy.sh ... --approval-record .../human-gate-deploy-image-da9fe95.md --push-image --smoke-question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --smoke-year-from 1996 --smoke-year-to 2009 --smoke-no-topic --execute`; then `aws ecs describe-services` (read-only) for services, graph and embedding worker. **Goal 1** | R4 | smoke fails (incl. step 4b) after one retry with a new key |
| 13 | human | `scripts/rollback.sh --env course --to-sha 188caf2<40 hex> --approval-record .../human-gate-rollback-course-188caf2.md --var-file ...` (dry run, then `--execute`; its smoke uses the default question, so if it abstains, `--skip-smoke` plus step 12's smoke command by hand). Then the same to `da9fe95` with R6. **Goal 2** | R5, R6 | no-drift plan not empty; plan outside the eight image-tag changes; smoke fails |
| 14 | orchestrator, human | cherry-pick the reviewed experiment commit onto `main`; R7 signed, committed; `scripts/write-api-auth-header.sh --env course --out ~/.scholarchain/auth.header --execute`; `scripts/run-experiment.sh --manifest experiments/p17-g-elasticity/manifest.json --approval-record .../human-gate-experiment-p17-g-elasticity.md --execute`. **Goal 3** | R7 | exit other than 0; 5xx rate above 5 % for a minute (the load stops itself) |
| 15 | orchestrator | demo-script check through CloudFront (read-only GETs, the queries counted in the cap), list of steps that do not work, exact commands and URLs | | a step fails: listed, not hidden |
| 16 | human | records the video. The orchestrator waits for "recorded" | | start + 5:15 reached: stop and ask |
| 17 | human, plan terminal | inventory BEFORE: `aws resourcegroupstaggingapi get-resources --region us-east-1 --tag-filters Key=Project,Values=ScholarChain Key=Environment,Values=course`, `scripts/cleanup.sh --env course` (list mode) | | |
| 18 | human, apply terminal | R8 from the count; `scripts/cleanup.sh --env course --execute --approval-record .../human-gate-cleanup-course-2026-11-29.md`; then `scripts/cleanup.sh --env course --anthropic-secret` (list mode). **Window ends** | R8 | count mismatch; failure (Terraform README "Teardown recovery") |
| 19 | human | inventory AFTER: the same tagged-resource query and `terraform state list` | | any billable entry left: stop |
| 20 | documentation-engineer, code-reviewer, human | README D11, D14, D19, Known limitations "Deployment shape" and "No live stack", `docs/experiments.md`, `docs/runbook.md` sections 5 and 8, `docs/demo-script.md`, inventory and cleanup date; review; commits by path; `commit.txt` by `>>` | | |

Step 14 elasticity design (D3, from Phase 15 Experiment D, docs/experiments.md 2.5; D's API never scaled because its 10-client level lasted about 4 minutes and only about 174 requests per minute were reached):

- **Load, mostly without the LLM.** The ALB scaling metric counts every request, so the API load is evidence reads, explain reads and Idempotency-Key replays of the answers already stored (DynamoDB reads, no model call), plus one client sending at most **12 real queries** (worst-case reservation $0.11 each, model budget $0.60, D's cost gate). The graph load is `GET /v1/graph/nodes/{id}` and `/neighbors` over the loaded researcher IDs (Neptune reads, no model call).
- **Levels and duration:** baseline 3 min (API 6 requests per minute); burst 10 min: API about 240 requests per minute (4 times the 60 target, so 1 to 3 tasks expected within about 4 minutes), graph stepped 2, 4 and 8 clients (3 + 3 + 4 min), at most 40 requests per second; low phase 20 min: API 10 requests per minute (target tracking does not scale in without data points), graph at most 1 per second; collection 5 min. Wall-clock bound 2,700 s, maxTotalQueries 12, maxClients 13, costBoundUsd 0.75.
- **Measured:** desired, running and LiveTaskCount of both services, CPU per service, RequestCountPerTarget and TargetResponseTime p50/p95/p99 per target group, scaling activities in the window, model cost from the explain counters and the call log.
- **Not guaranteed:** that the graph task passes 60 % CPU on the small sample graph; the result says what happened. Scale-in of both services before the demo is expected inside the low phase (about 15 to 17 minutes).

## 6. Evidence and hygiene

- Logs under `docs/agent-runs/phase-17/verification/p17-redeploy/`, redacted (account IDs, AROA IDs, e-mail, the machine host name).
- No secret value read, printed or pasted; the auth header file is deleted after the experiment and the demo.
- The cloud pipeline keeps the synthetic ORCID input; nothing from the real ORCID subset is uploaded.
