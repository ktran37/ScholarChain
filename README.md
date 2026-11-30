# ScholarChain

**Student:** Kim Ngan Tran, ktran70@uic.edu. **Course:** CS441. **Repository:** <https://github.com/ktran37/ScholarChain> (privacy and instructor access are set by the human). **Final tag:** `final` (on commit `fa509d5`; this README line was updated in a later commit). **Video:** <https://youtu.be/5lEImj1jUN8> (recorded by the human on 2026-11-30 from archived evidence, no live stack).

This first part is the submission. The [course assignment](#course-assignment-kept-for-reference) follows it, unchanged except for two dated correction notes, with the ratified [authority matrix](#agent-authority-and-ownership-matrix). Earlier evidence cites this file by line number; those numbers refer to the file at the commit cited there (`git show ad262f3:README.md` shows the last version before this part).

| I want to | Go to |
|---|---|
| Build, test and run it without AWS | [Commands](#commands) |
| See what was measured, what failed and what it cost | [Results in brief](#results-in-brief) |
| Replay the agent workflow | [Reproducing the agentic workflow](#reproducing-the-agentic-workflow), [Agent catalog](#agent-catalog) |
| Find a deliverable | [Deliverable index](#deliverable-index) |

## Problem statement

Bibliographies list papers, not collaborations. The same name can belong to several people, one person can appear under several names, and "who bridges these two groups?" has no answer in a list of records. A language model asked the same question answers fluently whether or not evidence exists. ScholarChain builds the collaboration graph from open records, keeps the evidence for every edge and metric, and answers only with claims that code can check against that evidence. Otherwise it abstains.

## Project summary

ScholarChain parses a bounded DBLP extract with Hadoop MapReduce, normalises bounded OpenAlex and Crossref samples beside it and joins records by exact identifiers (40 works of the committed DBLP sample share a DOI with those samples; **in the Phase 15 AWS runs no DBLP work did**, see [limitations](#known-limitations); the ORCID input of the committed samples and of every AWS run is synthetic and links to nothing by design; a bounded real ORCID subset was used in one local rerun only, see [limitations](#known-limitations)), resolves author identities, and uses Spark to build a windowed, weighted coauthorship graph with metrics (degree, team size, components, communities, bridges, k-core). A loader writes Neptune, DynamoDB, S3 and S3 Vectors. A REST service plans a query, retrieves graph and semantic evidence, has an LLM word the answer, and verifies each claim before returning it. The implementation was written mainly by Claude Code subagents (18 role files) under hooks, reviews and human gates. Two exceptions are recorded: a separate Codex session, outside the guard, edited build files, `modules/core`, `modules/hadoop`, tests and scripts in Phase 4 ([Phase 4 gate](docs/agent-runs/phase-04/human-gate.md), section 3), and Codex wrote the Phase 3 gate record under the owner's delegation, without asserting the owner's signature ([Phase 3 gate](docs/agent-runs/phase-03/human-gate.md)). The human made the decisions and signed the other records; the Phase 15 approval records, for example, were copied from drafts the orchestrator prepared ([Phase 15 gate](docs/agent-runs/phase-15/human-gate.md)).

The live stack ran on AWS in November 2026, last in a Phase 17 redeploy from 2026-11-29 to 2026-11-30, and **has been torn down**; there is no deployed application to visit. Everything below says whether it was shown on AWS with real data, locally on fixtures, or not exercised.

## Architecture summary

```mermaid
flowchart LR
  subgraph Batch
    SRC["DBLP, OpenAlex, Crossref, synthetic ORCID"] --> HAD["Hadoop on EMR: parse, join, block, pair"]
    HAD --> ER["Entity resolution: Fargate task, optional bounded LLM"]
    HAD --> SPK["Spark on EMR: graph and metrics"]
    ER --> SPK
    SPK --> LDR["Loader: Fargate task"]
  end
  LDR --> NEP[("Neptune")]
  LDR --> DDB[("DynamoDB")]
  LDR --> VEC[("S3 Vectors")]
  LDR --> S3[("S3")]
  subgraph Query
    U["Client"] --> CF["CloudFront, internal ALB"] --> API["ECS service: plan, retrieve, synthesise, verify"]
    CF -->|"/v1/graph/*"| GR["ECS service graph: node and neighbour routes (deployed only in the Phase 17 redeploy)"]
  end
  GR --> NEP
  API --> NEP
  API --> DDB
  API --> VEC
  API --> S3
  API --> LLM["Claude Haiku 5.5"]
  API --> OUT["Claims with evidence IDs, or an abstention"]
```

The graph service was added on 2026-11-28 as late fix P10-LATE-01, after Phases 15 and 16: the same services image runs with `SCHOLARCHAIN_SERVICES_ROLE=graph`, and an ALB listener rule sends `/v1/graph/*` to it ([runtime module](infra/terraform/modules/runtime/main.tf), [infra report](docs/agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md)). It ran live only in the Phase 17 redeploy of 2026-11-29, where it served the graph routes and did not scale ([experiments 2.8](docs/experiments.md#28-experiment-g-api-and-graph-service-elasticity-phase-17)); every Phase 14 to 16 AWS result on this page was measured on the earlier two-service shape. Data moves between stages as versioned S3 files with provenance, so a failed stage is rerun without its predecessors. Facts come from Neptune and DynamoDB through fixed, parameterised queries; vector hits only add context and are kept apart. The module graph is `services -> core, rag, storage, entity-resolution`; `rag -> core, storage-api`; `storage -> core, storage-api`; the batch modules depend on `core` only ([build.sbt](build.sbt)). More: [architecture](docs/architecture.md), [data lineage](docs/data-lineage.md), [threat model](docs/threat-model.md).

## Agentic workflow summary

The main Claude Code session is the orchestrator. It sends each work order to a subagent that owns a disjoint set of paths ([ownership map](docs/agents.md)). Subagents do not call each other. A hook checks tool calls against destructive-command, secret and path rules. `sbt check` is the definition of done, `code-reviewer` cannot write files, and only the human approves gates, applies plans, deploys, spends money or deletes. Each phase leaves its work orders, reports, reviews, gate record and accepted commit under [docs/agent-runs](docs/agent-runs/README.md). The controls have known gaps (the guard is a text matcher, and `Bash` can bypass path fences); they are listed in [agents.md](docs/agents.md) "Known gaps".

## Local software and AWS prerequisites

Versions measured on 2026-11-24 are in the [version record](#version-record).

| Needed for | Software |
|---|---|
| Build and tests | Java 17, sbt 1.12.15, git, bash 3.2 or later |
| `scripts/check.sh` | the above plus jq, perl, timeout, curl, python3, shellcheck, Terraform 1.16.x (`>= 1.16.0, < 1.17.0`), trivy |
| `scripts/package.sh` | Docker with a running daemon |
| API query examples | curl, jq, openssl |
| Agent workflow | Claude Code; Docker, `uvx` and an authenticated profile only for MCP servers |
| AWS runs (human only) | AWS CLI v2 |

AWS prerequisites: one account in `us-east-1` that may create EMR, Neptune, ECS, S3 Vectors and CloudFront (this account needed the Paid Plan and one organization policy statement removed, [Phase 14 gate](docs/agent-runs/phase-14/human-gate.md)); a hand-made read-only role `ScholarChainReadOnly` for plans; the human's own credentials for applies; Anthropic and Voyage keys placed in Secrets Manager by the human ([deploy order](infra/terraform/README.md#deploy-order-rollback-cleanup)). Quotas and Region availability: [service limits](docs/service-limits.md).

### Environment variable names

No value belongs in the repository.

| Use | Names |
|---|---|
| Local service | `SCHOLARCHAIN_SERVICES_MODE`, `SCHOLARCHAIN_API_TOKEN_FILE`, `SCHOLARCHAIN_SERVICES_HOST`, `SCHOLARCHAIN_SERVICES_PORT`; optional `SCHOLARCHAIN_SERVICES_ROLE` (`all` when unset, `api` or `graph`; P10-LATE-01, [rest-api.md](docs/rest-api.md#2-route-table)) |
| Packaging (optional) | `SC_PACKAGE_SBT_TIMEOUT`, `SC_PACKAGE_DOCKER_TIMEOUT`, `SCHOLARCHAIN_IMAGE_TAG` |
| Plans and deployment | `AWS_PROFILE`, `AWS_REGION` (the scripts refuse `TF_VAR_*`, `TF_CLI_ARGS*`, `TF_WORKSPACE`, `TF_CLI_CONFIG_FILE`, `TERRAFORM_CONFIG`, `TF_DATA_DIR`) |
| Pipeline runs | the `SC_*` names in [scripts/README.md](scripts/README.md#run-bounded-pipelinesh) |
| Experiments D, E and G | `SC_API_AUTH_HEADER_FILE` |
| MCP servers | `GITHUB_PERSONAL_ACCESS_TOKEN`, `GITHUB_READ_ONLY`, `GITHUB_TOOLSETS`, `AWS_REGION`, `AWS_PROFILE`, `AWS_API_MCP_WORKING_DIR`, `READ_OPERATIONS_ONLY`, `ENABLE_TF_OPERATIONS`, `FASTMCP_LOG_LEVEL`, `AWS_DOCUMENTATION_PARTITION` |
| Deployed tasks | set by Terraform ([runtime module](infra/terraform/modules/runtime/main.tf)); secrets are passed as Secrets Manager IDs only |

## Commands

Run from the repository root. **Replayed** means run on 2026-11-24 for this page. **Baseline** means covered by the fresh-clone `scripts/check.sh` run at `ad262f3`, "ALL GATES PASSED (13 steps)" ([log](docs/agent-runs/phase-17/verification/check-baseline-ad262f3.log)). **Final run** means run by `test-engineer` on 2026-11-24 in a fresh clone of the documentation commit `b84f7ba` ([report](docs/agent-runs/phase-17/agent-reports/P17-WO-09-test-engineer.md), [evidence](docs/agent-runs/phase-17/verification/p17-wo-09/)); its code is the same as at `ad262f3` (git diff check in the [run status](docs/agent-runs/phase-17/run-status.md)). **Clone replay** means run by `test-engineer` on 2026-11-24 in throw-away clones of the code at `ad262f3`, with the README text of that hour ([report](docs/agent-runs/phase-17/agent-reports/P17-WO-09a-test-engineer.md), [evidence](docs/agent-runs/phase-17/verification/p17-wo-09a/)). **Archived run, not replayed** means the command changes AWS or needs the live stack; the link is its evidence.

The blocks hold no trailing comments and no `<placeholders>`, so they paste into bash and zsh. Where a value is yours to fill in, it is a shell variable named in the text. After the clone replay the comments and placeholders were removed, and the API block gained token, variable and answer-capture lines. The changed blocks were syntax-checked in both shells (`bash -n`, `zsh -n`). In the final run the two API blocks and `scripts/check.sh` ran as printed; the changed Terraform, deploy, experiment and archive blocks (comments and variable names only) were not run as whole blocks.

### Format, compile, test and package

```bash
sbt fmt
sbt Test/compile
sbt check
scripts/check.sh
scripts/package.sh
```

| Command | What it does | Result |
|---|---|---|
| `sbt fmt` | formats sources and build files | clone replay: exit 0, 18.6 s, no file changed ([log](docs/agent-runs/phase-17/verification/p17-wo-09a/01-sbt-fmt.log)) |
| `sbt Test/compile` | compiles every module and its tests | clone replay: exit 0, 35.8 s, with compiler warnings ([log](docs/agent-runs/phase-17/verification/p17-wo-09a/02-sbt-test-compile.log)) |
| `sbt check` | definition of done: format check, compile, dependency fence, all tests | baseline; `sbt clean check` in a fresh clone exited 0 in Phase 16 ([evaluation](docs/evaluation.md#8-group-7-reproducibility)). Final run of `sbt clean check`, two attempts: **attempt 1 FAILED** (exit 1; 1 of 4,850 tests, `RepairR2Spec` F3, ran into its 30 s limit, and `VersionLedgerSpec` did not run; the machine slept during the run, which is the likely cause and not proven); **attempt 2 passed** (exit 0; 4,977 tests, 4,975 passed, 0 failed, 2 skipped) ([totals](docs/agent-runs/phase-17/verification/p17-wo-09/08-test-totals.txt)) |
| `scripts/check.sh` | `sbt check` plus 12 other gates | baseline, "ALL GATES PASSED (13 steps; ...)"; final run: exit 0, all 13 gates passed ([steps](docs/agent-runs/phase-17/verification/p17-wo-09/steps/summary.txt)) |
| `scripts/package.sh` | jars, services and batch images, checksums; needs a clean tree and Docker | clone replay: exit 0, 41.3 s, 3 of 3 checksums OK, nothing pushed ([manifest](docs/agent-runs/phase-17/verification/p17-wo-09a/06-package-manifest.json), [log](docs/agent-runs/phase-17/verification/p17-wo-09a/06-package.log)) |

### Bounded local sample

```bash
scripts/test/smoke-local.sh --build
```

It builds the services jar, starts the real service on 127.0.0.1, queries it and stops it. It takes about 2 seconds after the build and needs no AWS. Replayed without `--build` on an existing jar built from `c7886db`: "local smoke test passed against the real services process"; with `--build`: baseline. The fixture is run `run-9e35908d2405e70f02d7e11b7fb56137` of `snapshot-2026-11-05` (631 nodes, 750 relationships, as the service logged).

The local Hadoop pipeline on the committed samples writes to a new scratch directory ([Hadoop README, "Local run"](modules/hadoop/README.md#local-run)). It ends with `[info] complete: <root>/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/_run-manifest.json`, followed by sbt's own `[success] Total time: ...` line:

```bash
sbt "hadoop/Test/runMain org.scholarchain.hadoop.PipelineDriver --local \
  --output-root /tmp/scholarchain-out --snapshot snapshot-2026-11-05 \
  --dtd ../../datasets/schemas/dblp/dblp-2023-06-28.dtd \
  --dblp ../../datasets/samples/dblp/dblp-2026-11-01-sample.xml \
  --openalex-works ../../datasets/samples/openalex/openalex-works-sample.jsonl \
  --openalex-authors ../../datasets/samples/openalex/openalex-authors-sample.jsonl \
  --crossref-works ../../datasets/samples/crossref/crossref-works-sample.jsonl \
  --orcid-xml ../../datasets/samples/orcid/orcid-synthetic-9999-0000-0000-00*.xml \
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC \
  --reducers 2 --max-team-size 100 --max-block-size 500 --attempt 1"
```

Clone replay, into two different new roots: exit 0 both times (9.7 s and 9.6 s), the same run ID, 4,531 decoded records each. The records are equal once the output root, which is in the provenance paths, is masked; the files are not byte-identical ([comparison](docs/agent-runs/phase-17/verification/p17-wo-09a/03-hadoop-comparison.txt), [log](docs/agent-runs/phase-17/verification/p17-wo-09a/03-hadoop-run-1.log)).

Dataset validation, replayed ("25 passed, 0 failed, 0 skipped, 1 not run"; the one not run is the optional XML check):

```bash
python3 -I datasets/scripts/validate_manifest.py
```

### Terraform format, validate and plan

```bash
terraform -chdir=infra/terraform fmt -check -recursive
terraform -chdir=infra/terraform/envs/course init -backend=false -lockfile=readonly
terraform -chdir=infra/terraform/envs/course validate
bash scripts/test/test-terraform-offline.sh
AWS_REGION=us-east-1 scripts/plan.sh --env course
```

The offline test plans against a mock provider and needs no account. `plan.sh` is run by the human under the read-only role; it saves a plan and never applies it. `fmt` (no output) and `validate` ("The configuration is valid.") were replayed; `init` and the offline test are in the baseline. `plan.sh`: archived runs, not replayed, for example [plan-full-a41ad5c](docs/agent-runs/phase-15/verification/plan-full-a41ad5c/); how the human gets the read-only session is in [Running a plan](infra/terraform/README.md#running-a-plan).

### Deploy and smoke test

Archived runs, not replayed. A human runs every `--execute` under a signed, committed record. The order is bootstrap plan, record, apply; full plan, record, apply with image push; smoke test ([runbook](docs/runbook.md), [deploy order](infra/terraform/README.md#deploy-order-rollback-cleanup)). Run one line at a time. Set `BOOTSTRAP_PLAN` and `FULL_PLAN` to the `.tfplan` files that `plan.sh` printed, `BOOTSTRAP_RECORD`, `FULL_RECORD` and `ROLLBACK_RECORD` to the signed records under `docs/agent-runs/`, and `TARGET_SHA` to a 40-character commit.

```bash
scripts/plan.sh --env course --bootstrap
scripts/deploy.sh --env course --plan-file "$BOOTSTRAP_PLAN" --approval-record "$BOOTSTRAP_RECORD" --execute
scripts/plan.sh --env course
scripts/deploy.sh --env course --plan-file "$FULL_PLAN" --approval-record "$FULL_RECORD" --push-image --execute
scripts/smoke-test.sh --env course --question "Who are the coauthors of John W. Mullennix between 1996 and 2009?" --no-topic --year-from 1996 --year-to 2009
scripts/rollback.sh --env course --to-sha "$TARGET_SHA" --approval-record "$ROLLBACK_RECORD"
```

The rollback line is a dry run as printed. The human ran `rollback.sh` live twice on 2026-11-29, from `da9fe95` back to `188caf2` and forward again, each with an empty no-drift plan and a passing smoke test; the two commits run the same code, so this shows the mechanism, not a change of behaviour ([runbook 5](docs/runbook.md#5-rollback)).

The smoke command passed on AWS on 2026-11-22 on real pipeline output ([responses](docs/agent-runs/phase-15/verification/smoke-after-a4/)). On an empty stack the query step abstains and fails by design, so the Phase 15 deploys added `--skip-smoke` and the human ran the smoke test apart ([run status](docs/agent-runs/phase-15/run-status.md)). Since P10-LATE-01 (2026-11-28) `deploy.sh` and `rollback.sh` also wait for and check the graph service, and the smoke test has a step 4b, `GET /v1/graph/nodes/{nodeId}` for the first researcher of the answer ([infra report](docs/agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md)). These ran on AWS in the Phase 17 redeploy: three smoke tests on 2026-11-29, with the question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" on the loaded Phase 7 sample, passed every step, step 4b included ([saved bodies](docs/agent-runs/phase-17/verification/p17-redeploy/live/smoke/), [run status](docs/agent-runs/phase-17/run-status.md)). Deployment records: [Phase 14 report](reports/deployments/phase-14-course-2026-11-19.md), [release record](releases/course-54260c8.json), [Phase 17 report](reports/deployments/phase-17-course-2026-11-29.md).

### API query examples

First terminal. Build the jar, make a throw-away local token outside the repository, and start the service, which stays in the foreground until Ctrl-C:

```bash
sbt services/assembly
umask 077
mkdir -p "$HOME/sc-demo"
openssl rand -hex 36 -out "$HOME/sc-demo/token"
printf 'Authorization: Bearer %s\n' "$(cat "$HOME/sc-demo/token")" > "$HOME/sc-demo/auth.header"
SCHOLARCHAIN_SERVICES_MODE=local SCHOLARCHAIN_API_TOKEN_FILE="$HOME/sc-demo/token" SCHOLARCHAIN_SERVICES_HOST=127.0.0.1 SCHOLARCHAIN_SERVICES_PORT=8080 java -Xmx768m -jar modules/services/target/scala-3.3.9/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar
```

Second terminal. `AUTH` names the header file, so the token is never on a command line of curl; do not use `curl -v`, which prints it:

```bash
BASE=http://127.0.0.1:8080
AUTH="$HOME/sc-demo/auth.header"
curl -s "$BASE/readyz"
ANSWER="$(curl -s -H @"$AUTH" -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-1' "$BASE/v1/query" -d '{
  "question": "Who are the coauthors of Randal E. Bryant between 1996 and 2009?",
  "constraints": {"yearFrom": 1996, "yearTo": 2009},
  "retrieval": {"graphLimit": 10, "vectorLimit": 5, "maxPathDepth": 2}}')"
printf '%s\n' "$ANSWER"
QUERY_ID="$(printf '%s' "$ANSWER" | jq -r .queryId)"
EVIDENCE_ID="$(printf '%s' "$ANSWER" | jq -r '.claims[0].evidenceIds[0]')"
curl -s -H @"$AUTH" "$BASE/v1/evidence/$EVIDENCE_ID"
curl -s -H @"$AUTH" "$BASE/v1/queries/$QUERY_ID/evidence"
curl -s -H @"$AUTH" "$BASE/v1/explain/$QUERY_ID"
curl -s -H @"$AUTH" "$BASE/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors?limit=5"
```

Afterwards stop the service with Ctrl-C and run `rm -r "$HOME/sc-demo"`.

Clone replay: `sbt services/assembly` exit 0 (jar sha256 `2283b5df…458d4c`, the same as in the packaged build); the service was started by hand on port 8080; readiness, query, evidence, bundle, explain and neighbours all answered 200, and a call without a token 401 ([status codes](docs/agent-runs/phase-17/verification/p17-wo-09a/api/api-http-status.txt), response bodies beside it). That replay filled in the token file, `AUTH` and the two IDs by hand. Final run, in bash: both blocks ran as printed, block 2 and the `rm -r` line with exit 0; block 1 ended with 143 because its service was stopped by its own process ID ([log](docs/agent-runs/phase-17/verification/p17-wo-09/api/block-1.stderr)). The same six calls answered 200, the `jq` lines filled both IDs, and added calls without a token answered 401 ([status codes](docs/agent-runs/phase-17/verification/p17-wo-09/api/api-http-status.txt), bodies beside it). Deviations: the service ran in the background and was stopped with `kill`, not Ctrl-C; a [curl configuration file](docs/agent-runs/phase-17/verification/p17-wo-09/blocks/curlrc.txt) wrote the HTTP codes to stderr; an added ERR trap logged failing lines. `EVIDENCE_ID` is the identity item of the first claim, not the coauthor edge of claim-3 below. These are local answers on the fixture: no archived AWS response of the graph routes was found.

Three further questions were asked in the same replay. The ranking by distinct coauthors was [answered](docs/agent-runs/phase-17/verification/p17-wo-09a/api/08-ranking.json) over 63 candidates (11 claims VERIFIED, 1 PARTIALLY_SUPPORTED), but it rests on duplicates: each of the top nine researchers has two publications that are the ACM and the IEEE DOI of one paper, two works that were not merged, so their coauthor counts are inflated and VERIFIED means "equal to the stored value", not a correct ranking ([final report](reports/final/final-report.md), section 9, on conflicts that stay two works). The bridge ranking was also [answered](docs/agent-runs/phase-17/verification/p17-wo-09a/api/09-bridge.json) (21 VERIFIED, 1 PARTIALLY_SUPPORTED), but **it is a weak answer**: all ten listed researchers tie at bridge score 0, and the text itself says the ranking is incomplete. An unsupported question [abstained](docs/agent-runs/phase-17/verification/p17-wo-09a/api/10-unsupported.json) with no claims. The archived query answer, shortened:

```json
{"queryId": "qry-17955507757080069503ac53d44a9", "mode": "synchronous",
 "claims": [{"claimId": "claim-3", "verificationStatus": "VERIFIED",
   "text": "In 1996-2009, Randal E. Bryant coauthored 1 publications with Sanjit A. Seshia (2003-2003) [...]",
   "evidenceIds": ["ev-coauthor-edge-d6d61083e3a8ebcba9f3251c5d65577a",
                   "ev-identity-resolution-21b51d6454d2f79520434307e3af9d33"]}]}
```

All routes, fields and errors: [API reference](docs/api-reference.md).

### Experiment reproduction

```bash
OUT="$(mktemp -d)/derived"
python3 -I experiments/derive/derive_all.py --list experiments/derive/final-runs.json --out "$OUT"
diff -r "$OUT" docs/agent-runs/phase-15/verification/derived
(cd docs/agent-runs/phase-16/verification/frozen && shasum -a 256 -c --quiet FROZEN-SHA256SUMS)
scripts/run-experiment.sh --manifest "$MANIFEST" --approval-record "$RECORD"
```

The last line is a dry run; set `MANIFEST` to a committed `experiments/` manifest and `RECORD` to its signed record. The derive, diff and checksum lines were replayed (with another new output directory): "derived set: 54 files, 12 steps, combine chain problems: none", an empty diff, and every frozen checksum verified. `derive_all.py` needs the raw run directories, which exist only in the checkout that ran the experiments; a grader can read the committed derived set and redacted raw copies instead. The runner's dry run was not replayed: the session's permission check refused it. A past record refuses a rerun by design, because it binds a manifest hash and commit; a rerun needs a new manifest and a new human record. The bounded cloud pipeline is the four A stages (for example [p15-a1-hadoop-10k-r5](experiments/p15-a1-hadoop-10k-r5/manifest.json)); staging steps are in [scripts/README.md](scripts/README.md#staging-before-experiment-a-p15-wo-16). Results: [experiments](docs/experiments.md).

### Evidence archive and teardown

```bash
scripts/archive-evidence.sh --out "$EVIDENCE_DIR"
scripts/cleanup.sh --env course
scripts/cleanup.sh --env course --execute --approval-record "$CLEANUP_RECORD"
```

`EVIDENCE_DIR` is a new directory under the phase's `verification/`; `CLEANUP_RECORD` is the signed cleanup record. Without `--execute`, `cleanup.sh` only lists what it would destroy. Archived runs, not replayed. The human tore the stack down three times: Phase 14 on 2026-11-19, "241 destroyed" ([run status](docs/agent-runs/phase-14/run-status.md)), Phase 15 on 2026-11-23, "242 destroyed" ([inventory](docs/agent-runs/phase-15/verification/inventory-after-cleanup/README.md)), and the Phase 17 redeploy on 2026-11-30, "251 destroyed" ([log](docs/agent-runs/phase-17/verification/p17-redeploy/live/cleanup-execute-20261130T062549Z.summary.txt)).

## Results in brief

| Question | Measured result | Shown on | Source |
|---|---|---|---|
| Entity resolution, held out, one run, n = 114 pairs | Identity: precision 1.0000 (56/56), recall 0.8750 (56/64), F1 0.9333. Works: precision 1.0000 (7/7), recall 0.6364 (7/11), F1 0.7778 | gold set, Claude Haiku 5.5 | [evaluation 2](docs/evaluation.md#2-group-1-entity-resolution) |
| Two scales, real DBLP | 10,500 and 47,704 works extracted from DBLP; 6,893 and 280,150 coauthor edges; 4.54 times the works took 1.39 to 1.72 times the stage time. Each graph also holds 53 works from the other inputs, a few of them synthetic ORCID works (5 in the local 10k rebuild, not counted on AWS) | AWS | [experiments 2.3](docs/experiments.md#23-scale-comparison-a-vs-b) |
| Elasticity | EMR 2 to 3 nodes and back (B1); embedding worker 0 to 1 to 0 (C, F). The API never scaled out in D; **in Phase 17's G it scaled out 1 to 3 and back in to 1**, at about 247 requests per minute against its target of 60 per task. **The graph service did not scale** in G (CPU average at most 48.0 % against its 60 % target) | AWS | [experiments 3](docs/experiments.md#3-elasticity-the-readme-scaling-table-against-what-was-built-and-shown), [experiments 2.8](docs/experiments.md#28-experiment-g-api-and-graph-service-elasticity-phase-17) |
| Query load | 154 of 154 answered at 1, 3, 5, 10 clients; p50 12,162 ms at 1 client, 31,018 ms at 10 | AWS | [experiments 2.5](docs/experiments.md#25-experiment-d-query-load-1-3-5-and-10-clients) |
| Retrieval, 34 labelled questions | 15 coauthor questions: recall@1 1.0 (graph-only and fused). 10 title questions: refused at planning, 0. Fused added nothing measurable over graph-only | AWS run, scored offline | [evaluation 4](docs/evaluation.md#4-group-3-retrieval) |
| Answers, 42 questions | Returned claims supported: 41 of 53. Unsupported questions refused: 8 of 8. False abstentions: 3 of 24 | AWS run, scored offline | [evaluation 5](docs/evaluation.md#5-group-4-answer-quality) |
| Rankings and bridges (research questions) | Computed by Spark at both scales, but **the live system answered no ranking question**: one 504, then five abstentions, on the smoke script's default "most collaborative researchers in distributed systems" since 2015 and variants without the topic. No live bridge question is recorded | AWS | [run status, smoke tests after A4](docs/agent-runs/phase-15/run-status.md), [responses](docs/agent-runs/phase-15/verification/smoke-after-a4/) |
| Failure and recovery | Poison message dead-lettered after 3 receives, queue recovered (planned). B4 FAILED (unplanned): one Neptune load recorded `OUT_OF_MEMORY_ERROR` on `db.t4g.medium` | AWS | [incident records](docs/incidents/), [experiments 5](docs/experiments.md#5-failures-and-attempts) |
| Reproducibility | Fresh-clone build passes (in the [final run](#format-compile-test-and-package) only at the second attempt); derived set byte-identical. The first local replay suite FAILED and is kept; the rerun succeeded with equal counts, not equal files | local | [evaluation 8](docs/evaluation.md#8-group-7-reproducibility) |

**Costs** ([experiments 4](docs/experiments.md#4-costs-and-limits), [evaluation 12](docs/evaluation.md#12-cost-summary-and-missing-data)), against a $25 cumulative cap:

| Line | Billed, read 2026-11-23 (a lower bound) |
|---|---|
| AWS | $3.78 |
| Anthropic | $0.63 |
| Voyage | $0 |
| Total | $4.41 |

A second statement by the human the same day gives about $6 billed and $8 to $10 in total, as an estimate. Phase 16 added $0.0157 of model calls (per-call estimate) and a key store estimated at $0.02. The Phase 17 redeploy, up about 21 hours, is estimated at about $3.5 to $4.4 from public prices; no account cost call was made and its billed amount was not read ([experiments 4.4](docs/experiments.md#44-phase-17-redeploy-window-an-estimate-no-bill-was-read)). A final bill is not recorded.

## Known limitations

- **No live stack.** The Phase 17 redeploy of 2026-11-29 was torn down on 2026-11-30. The demonstration video was recorded by the human on 2026-11-30 from archived evidence and the results recorded on 2026-11-29, with no live stack at recording time ([demo script](docs/demo-script.md)): <https://youtu.be/5lEImj1jUN8>. Not shown in that window: an EMR run (none was made; the Phase 15 10k and 50k graphs were not reloaded, only the small Phase 7 sample), a graph service scale-out, and the API's 404 for graph paths (offline tests only).
- **Datasets: two real enrichment sources in every committed and AWS run; real ORCID only as a 63-record local, unresolved subset.** The course asks for at least three linked enrichment datasets. OpenAlex and Crossref are real, bounded samples. ORCID is real only as a bounded subset: 63 public records fetched anonymously from pub.orcid.org on 2026-11-28, in one run, for iDs that the committed DBLP, OpenAlex and Crossref samples already publish (rule `orcid-real-by-sample-ids/1` selected 138; the run stopped at request 64 on its per-response byte cap, so 75 were not fetched, and the human chose no second run) ([fetch counts](docs/agent-runs/phase-17/verification/p17-late-04/orcid-fetch-summary-counts.json), [approval record](docs/agent-runs/phase-17/human-gate-orcid-real-subset.md), [fetch report](docs/agent-runs/phase-17/agent-reports/P17-LATE-04b-dataset-engineer.md), [manifest](datasets/dataset-manifest.yaml), `datasets.orcid.subset_rule.integrated_run`). The records are held only in the git-ignored cache `datasets/.cache/orcid/real-2026-11-28/`; no ORCID profile, name or iD list is committed, only counts, run manifests and digests ([privacy-checked run files](docs/agent-runs/phase-17/verification/p17-late-04/)). They were processed only in one local rerun of the committed-sample pipeline, not on AWS. The committed samples and the Phase 15 cloud runs use the synthetic ORCID input, three invented researchers that "deliberately reference no real DBLP, OpenAlex or Crossref work" (manifest, `subset_rule.sample`), and the cloud runs were not rerun. The human deletes the cache and the local outputs that hold real ORCID data after the course grade is final, and no later than 2026-12-31 (approval record). No instructor approval of this subset is recorded: the professor's ruling that allows bounded DOI-driven OpenAlex, Crossref and ORCID subsets was relayed for classmates, not given for this project ([work order](docs/agent-runs/phase-17/work-orders/P17-LATE-04a-dataset-engineer.md)).
- **No DBLP work was linked to an enrichment source by DOI in the Phase 15 runs.** The A and B inputs share 0 DOIs with the OpenAlex and Crossref samples, which were requested for DOIs of the committed DBLP sample ([check](docs/agent-runs/phase-17/verification/doi-overlap.txt), [script](docs/agent-runs/phase-17/verification/doi_overlap.py)). The counters of A3 and B3 fit that: 0 of 30 enrichment authors joined; 8 author mentions all NOT_LINKED; 32 work IDs in several source records, all OpenAlex with Crossref and none with DBLP (derived); 120 topic links, which attach only to the 40 OpenAlex works (derived), so no DBLP work has a topic. Entity resolution accepted 0 work pairs in A (0 works merged away) and 113 in B (71 merged away); which sources B's pairs join is not recorded ([A3 manifest](docs/agent-runs/phase-15/verification/experiments/p15-a3-spark-10k-r5/spark/_run-manifest.json), [B3 manifest](docs/agent-runs/phase-15/verification/experiments/p15-b3-spark-50k/raw-run-01/spark/_run-manifest.json), `jobs[].counters`).
- **Where linkage is shown.** On the committed real DBLP sample, run locally: 40 work IDs in several source records, 8 of 30 enrichment authors joined, 6 of 8 author mentions mapped, 50 affiliation edges, 120 topic links ([manifest of run `run-9e35908d…`](docs/agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_run-manifest.json)). Phase 14 loaded that local output into the AWS stores ([release record](releases/course-54260c8.json), `data`; [deployment report](reports/deployments/phase-14-course-2026-11-19.md), section 6), and the Phase 17 redeploy loaded it again with one loader task (attempt 1 INCOMPLETE, exit 5; attempt 2 SUCCEEDED; [loader record](docs/agent-runs/phase-17/verification/p17-redeploy/live/batch-tasks/course-loader-20261129T102339Z/batch-task.json)); the linking itself did not run on AWS. A local rerun on 2026-11-28 with the 63 real ORCID records in place of the synthetic ones (Spark run `run-630387e1…`, P17-LATE-04c; not on AWS) changed one of these counters: work IDs in several source records 40 to 45, that is, 5 sample works became cross-source (18 ORCID work IDs are shared with DBLP, OpenAlex or Crossref works); the other four are unchanged. ORCID people were not identity-resolved, because the resolver reads the committed review queue, which never saw the ORCID mentions, so each ORCID owner position stays an unlinked researcher. Researchers (205 to 3,576) and components (36 to 2,467, window 2010-2029) therefore rise as inflation, not as better linkage, and blocking match candidates rose from 133 to about 1.18 million (1,179,518) ([report](docs/agent-runs/phase-17/agent-reports/P17-LATE-04c-spark-engineer.md), [run manifest](docs/agent-runs/phase-17/verification/p17-late-04/spark-real/_run-manifest.json), [Hadoop counters](docs/agent-runs/phase-17/verification/p17-late-04/hadoop-job-counters.json)).
- **Data.** DBLP head prefixes of `reference/` and `data/` records, with no conference or journal papers. B holds 428,776 Neptune edge rows, below the recommended 1,000,000.
- **Graph.** 30.28 % of works have no author edge and there are no affiliation edges (local 10k graph), so institution questions cannot be answered.
- **Entity resolution coverage.** Rates are of decided pairs, and most input was not decided. B identity: 718,765 input, 264,810 invalid, 353,955 overflow, 100,000 decided (13.9 % of input); the 69.49 % coverage is of those, and accepted plus rejected is 9.7 % of input. A identity: 25,756 of 52,882 decided (48.7 %), 4.47 % coverage. A work: 100,000 of 465,985 decided (21.5 %). The 100-call model budget skipped 24,693 candidates in A and 23,440 in B. Most 10k researcher pairs stay unresolved, and DOI conflicts veto some true work matches. B used a candidate cap (K = 5) ([evaluation 2.1](docs/evaluation.md#21-measured-facts)).
- **Held-out run.** It was scored once; an earlier launch by a test at about 04:27 that day was refused before any claim. A human condition for it, per-source cells and a fixed caveat sentence ([phase 13b Part A gate](docs/agent-runs/phase-13b/human-gate-part-a.md), G1 (a)), **was not implemented**, and no rerun is made; details and the other limits are in [evaluation 11](docs/evaluation.md#11-threats-to-validity). "Leak-free" there means held-out pairs none of whose group keys is on a calibration pair; 0 of the 24 rule-2 identity hard negatives are leak-free.
- **Live answers.** On AWS the system answered only questions about named researchers: coauthors and connections. No ranking was answered, and no bridge question is recorded. The course's representative query (broadest networks, largest teams and bridges in distributed systems since 2015) was therefore not answered; no recorded AWS run asks it in full.
- **Answers.** The verifier drops any claim whose wording differs from its canonical rendering. All 19 unsupported claims failed that check; their text is not kept, so whether they were true is not known. No title-lookup operation exists.
- **Scale.** B FAILED at B4: its Neptune loads did not complete on `db.t4g.medium`. One load recorded `OUT_OF_MEMORY_ERROR`; the error text of B4's own and r2's loads was not kept. A separate follow-up loaded B after the instance class (`db.r6g.large`) and the bulk-load parallelism (LOW) changed together, so the fix cannot be attributed to either ([incident record](docs/incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md)). One embedding worker at most. The API never scaled out in Phase 15's D, and the reason is not verified; in Phase 17's G, on a load of reads and replays with 12 real queries, it scaled out 1 to 3 and back. The graph service did not scale in G.
- **Deployment shape.** Terraform now defines three long-running ECS services: the API (`services`, role `api`), graph retrieval (`graph`, role `graph`, the two `/v1/graph/nodes` routes behind an ALB rule for `/v1/graph/*`, 1 to 2 tasks) and the embedding worker, plus one-off Fargate tasks. Vector retrieval and synthesis still run in the API service. The graph service was added on 2026-11-28 as late fix P10-LATE-01, after Phases 15 and 16. **The three services were deployed in the Phase 17 redeploy** of 2026-11-29 at `da9fe95`: `services` 1 of 1, `graph` 1 of 1 and `embedding-worker` 0 of 0 (idle), all ACTIVE ([describe-services](docs/agent-runs/phase-17/verification/p17-redeploy/live/describe-services-20261129T1032Z.txt)). The graph service ran live: three smoke tests fetched a researcher node through it (step 4b), and Experiment G sent it 14,041 requests, all HTTP 200. It **has no scale-out evidence**: in G its CPU stayed below its target ([experiments 2.8](docs/experiments.md#28-experiment-g-api-and-graph-service-elasticity-phase-17)). Its first deploy failed (its tasks exited before the model keys were in place, and the circuit breaker stopped the rollout), and the image-only deploy recovered it ([experiments 5](docs/experiments.md#5-failures-and-attempts)). Every Phase 14 and 15 deployed run and every Phase 15 and 16 result used two long-running ECS services (API and embedding worker), and those results stay as recorded. The API service's refusal of the graph routes is shown by offline tests only. Known limit: the graph task runs under the runtime task role and holds all of the API's grants ([runtime module](infra/terraform/modules/runtime/main.tf), [infra README](infra/terraform/README.md), scaling table; [service report](docs/agent-runs/phase-10/agent-reports/P10-LATE-01a-service-engineer.md), [infra report](docs/agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md), [review](docs/agent-runs/phase-10/reviews/P10-LATE-01-code-reviewer.md)). The earlier two-service shape was not an instructor-approved deviation.
- **Vectors.** The 10,000-vector cap was reached; most summaries have no vector.
- **Not implemented:** OpenSearch, a CI server, a Bedrock live call, a fifth dataset. **Never run live:** `run-bounded-spark.sh`, `archive-evidence.sh --upload` (`rollback.sh` ran live twice in Phase 17, [runbook 5](docs/runbook.md#5-rollback)).
- **Factory.** Constitutional text lags the build in one line: `CLAUDE.md` says `services -> core, rag`. Retrospective evidence indexes were added in Phase 17 and are labelled so. Not all work came from the 18 agents: Codex edited files in Phase 4 and wrote the Phase 3 gate record, some subagents edited source through `Bash`, which the fences do not cover, and many human records were copied from orchestrator drafts and then completed and signed. No per-file authorship register exists.

More: [experiments 6](docs/experiments.md#6-limitations), [evaluation 9 to 11](docs/evaluation.md#9-negative-results).

## Instructor-approved deviations

The professor approved five items on 2026-11-17, with conditions ([record, verbatim](docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md)):

1. About 10k and 50k real DBLP works instead of 100k, compared on time, resources, cost and performance.
2. At most 10,000 real vectors, with the actual count reported (the ledger stood at 10,000; A 1,000 and B 8,397 are the loaded summaries).
3. A 283-pair gold set with a stratified 60/40 split, the held-out part never used for tuning.
4. Logged label corrections.
5. Claude Haiku 5.5 and Voyage `voyage-4-lite`, Bedrock kept configurable, all costs inside $25.

Deviations accepted by the student only (for example Experiment D at 1 to 10 clients, and the B4 follow-up) are reported in [experiments](docs/experiments.md), sections 2.2, 2.5 and 6.

## Resource inventory and links

- **Inventory.** The Phase 14 stack was torn down on 2026-11-19 (241 destroyed, [run status](docs/agent-runs/phase-14/run-status.md)). After the Phase 15 teardown of 2026-11-23: Terraform state 0 resources, 92 tagged entries all inactive, no live billable resource. Phase 16 created one Secrets Manager entry on 2026-11-24 and removed it the same day ([inventory](docs/agent-runs/phase-16/verification/inventory-cleanup/README.md)). Retained on purpose: the free `ScholarChainReadOnly` role. Gap: the tag inventory before the 2026-11-23 teardown was not taken. Phase 17 teardown of the redeploy, 2026-11-30: tagged inventory before, 259 entries, including inactive entries of earlier phases; "251 destroyed", read-only role kept; after, Terraform state 0 and 154 tagged entries, each inactive or a deleted resource still in the tag index (99 INACTIVE task-definition revisions, ECS and EC2 entries destroyed in that run, 12 terminated EMR clusters of earlier phases); no Neptune, load balancer, CloudFront, DynamoDB, S3, S3 Vectors, Secrets Manager, SQS or Step Functions entry ([before](docs/agent-runs/phase-17/verification/p17-redeploy/live/inventory-before-20261130T062407Z.json), [after](docs/agent-runs/phase-17/verification/p17-redeploy/live/inventory-after-20261130T0650Z.json), breakdown in [experiments 7](docs/experiments.md#7-cleanup-and-inventory)).
- **Cleanup date.** Done: 2026-11-19 (Phase 14 stack), 2026-11-23 (Phase 15 stack), 2026-11-24 (key store) and 2026-11-30 (Phase 17 redeploy). Nothing is planned unless the human redeploys.
- **Final report:** [reports/final/final-report.md](reports/final/final-report.md). **Demonstration script:** [docs/demo-script.md](docs/demo-script.md). **Video:** <https://youtu.be/5lEImj1jUN8> (recorded by the human on 2026-11-30 from archived evidence, no live stack). **Deployed application:** none.
- **Archived results:** [redacted raw runs](docs/agent-runs/phase-15/verification/experiments/), [derived tables and plots](docs/agent-runs/phase-15/verification/derived/), [frozen Phase 16 output](docs/agent-runs/phase-16/verification/frozen/); Phase 17 redeploy: [redacted raw runs of G](docs/agent-runs/phase-17/verification/experiments/), [G tables and plots](docs/agent-runs/phase-17/verification/derived/p17-g-elasticity-r1/), [deploy, rollback, smoke, loader and cleanup evidence](docs/agent-runs/phase-17/verification/p17-redeploy/live/).

## Reproducing the agentic workflow

1. **Clone and check out.** `git clone https://github.com/ktran37/ScholarChain.git`, then check out the submitted tag `final` (on commit `fa509d5`; this README line was updated in a later commit).
2. **Install** Claude Code (vendor instructions) and the toolchain in the [version record](#version-record).
3. **Configure only what you need.** The bounded exercise below needs an authenticated Claude Code and no AWS. The MCP servers need the names listed under [environment variables](#environment-variable-names): a read-only GitHub token and a read-only AWS profile. Put no secret in the repository.
4. **Start** `claude` at the repository root. Trust the project so that hooks load.
5. **Confirm the configuration.** `ls .claude/agents` lists 18 files. In the session, ask "List the available subagents" and use `/hooks` and `/mcp`. `CLAUDE.md` imports `docs/agents.md`.
6. **Run the safe checks** below.
7. **Replay a phase** in a fresh session (or after `/clear`): copy the work order from `docs/agent-runs/phase-NN/prompt.md` (or its `work-orders/`) and say `Use the <agent> agent to execute <work order path>`.
8. **Then** run `test-engineer` or `code-reviewer` when the phase record has a test report or review.
9. **Route** every `BLOCKED-ON OWNER` finding through the orchestrator to the owner named in `docs/agents.md`; never edit another owner's files.
10. **Compare** the report, tests and `git diff` with the archived evidence of that phase. Wording may differ; contracts, tests, gates and observable results must not.
11. **Open a fresh session** before the next phase.

Some later phases have no separate work order file for a routed repair; their agent reports say so.

### Safe validation and the dangerous-command probe

In an ordinary terminal (replayed; nothing dangerous is executed):

```bash
.claude/hooks/validate-agent-files.sh --all
```

```text
ok:   JSON parses: .claude/settings.json
ok:   JSON parses: .mcp.json
ok:   agent names unique
ok:   agent frontmatter checked (18 agents)
ok:   hooks checked
ok:   commands checked
VALIDATION PASSED
```

Inside Claude Code, ask it to run the harmless `echo 'terraform destroy'`. The guard must block it (replayed, blocked with this text; the `Instead:` line is left out):

```text
BLOCKED by .claude/hooks/guard-dangerous.sh
  What: terraform apply/destroy (or wrapper or -auto-approve)
  Why: Only a human, after reviewing the plan and cost, may change live infrastructure.
```

The path fences have a probe that feeds synthetic hook input to the guard and executes nothing. Exit 0 means allowed, 2 means blocked. When replayed, the output differed from the archived [log](docs/agent-runs/phase-03/probe-amendment-A3.log) only in its three header lines (time, guard path and guard sha256; the guard was amended later):

```bash
bash docs/agent-runs/phase-03/probe-amendment-A3.sh .claude/hooks/guard-dangerous.sh
```

### Version record

Measured on 2026-11-24 (macOS 27.2.1, arm64). Phase 0 used Claude Code 2.1.295 ([record](docs/agent-runs/phase-00/verification.md)); versions between are not recorded per phase.

| Tool | Version | Command |
|---|---|---|
| Claude Code | 2.1.328 | `claude --version` |
| Model | `claude-opus-5-5` in the session that wrote this page; commits carry `Co-Authored-By: Claude Opus 5.5`. Role files set no `model`, so subagents inherit the session's. Effort and sampling settings per phase: not recorded | session header, `.claude/agents/*.md` |
| JVM | OpenJDK 17.0.20.1 | `java -version` |
| sbt, Scala | 1.12.15, 3.3.9 | [build.properties](project/build.properties), [Versions.scala](project/Versions.scala) |
| Spark, Hadoop | 3.5.9, 3.4.1 | [Versions.scala](project/Versions.scala) |
| Terraform | 1.16.5 | `terraform version` |
| AWS CLI | 2.40.3 | `aws --version` |
| Docker | 29.1.3 | `docker --version` |
| jq, shellcheck, trivy | 1.7.1, 0.11.0, 0.76.2 | `jq --version`, `shellcheck --version`, `trivy --version` |
| python3, git, bash | 3.9.6, 2.39.5, 3.2.57 | `python3 --version`, `git --version`, `bash --version` |
| uvx (MCP servers) | 0.13.6 | `uvx --version` |
| Runtime models | Claude Haiku 5.5 (`claude-haiku-5-5`), Voyage `voyage-4-lite` at 256 dimensions | [models-v4](prompts/models/models-v4.md) |

### A bounded replay without the cloud

Phase 15 work order P15-WO-50: `storage-engineer` lowers the Neptune bulk-load parallelism from MEDIUM to LOW in one module, with tests that fail before and pass after. Commit `a909a40`; its parent `7399653` is the starting point. The work order points to "the last `run-status.md` entry", which is in neither commit: use the checked-out `b4-diagnose` files instead, and ignore its line about the sbt server with pid 30229, which was a process of the original machine.

```bash
git clone https://github.com/ktran37/ScholarChain.git scholarchain-replay && cd scholarchain-replay
git checkout -b replay-p15-wo-50 7399653
git checkout a909a40 -- docs/agent-runs/phase-15/work-orders/P15-WO-50.md docs/agent-runs/phase-15/verification/b4-diagnose
claude
```

```text
Use the storage-engineer agent to execute docs/agent-runs/phase-15/work-orders/P15-WO-50.md. Work only in modules/storage, do not run AWS commands, skip the log files under docs/agent-runs, and end with the report contract.
```

After the agent returns, run the gates with the archived tests, then the independent review:

```bash
sbt storage/test
git checkout a909a40 -- modules/storage/src/test
sbt "storage/testOnly org.scholarchain.storage.load.NeptuneParallelismSpec org.scholarchain.storage.load.RealSampleSpec org.scholarchain.storage.load.SerializationSpec org.scholarchain.storage.load.NeptuneFailureSpec org.scholarchain.storage.load.DirectAcceptKnownSpec org.scholarchain.storage.load.LateKnownLoadSpec org.scholarchain.storage.load.LateScanSpec org.scholarchain.storage.load.NeptuneLateAcceptanceSpec org.scholarchain.storage.load.NeptuneSubmitOutcomeSpec org.scholarchain.storage.load.NeptuneLateSweepSpec"
sbt check
git diff --stat a909a40 -- modules/storage
```

`Use the code-reviewer agent to review this branch against docs/agent-runs/phase-15/work-orders/P15-WO-50.md`.

| Compare | Archived evidence |
|---|---|
| Fail before: 17 of 78 fail at `7399653` with the final tests | [log](docs/agent-runs/phase-15/verification/test-logs/wo50-fail-before.log) |
| Pass after: "Passed: Total 78, Failed 0" | [log](docs/agent-runs/phase-15/verification/test-logs/wo50-pass-after.log) |
| `sbt check` exit 0 (about 26 minutes) | [log](docs/agent-runs/phase-15/verification/test-logs/sbt-check-wo50.log) |
| Agent report (14 fields) and review (APPROVE WITH CONDITIONS) | [report](docs/agent-runs/phase-15/agent-reports/P15-WO-50-storage-engineer.md), [review](docs/agent-runs/phase-15/reviews/P15-WO-50-code-reviewer.md) |

Clone replay of these lines, without the model step: the branch and file checkouts exited 0; with the archived tests at `7399653`, "Failed: Total 78, Failed 17" ([log](docs/agent-runs/phase-17/verification/p17-wo-09a/05-testonly-fail-before.log)), the same 17 tests as in the archived log; with `a909a40`'s main sources too, "Passed: Total 78, Failed 0" ([log](docs/agent-runs/phase-17/verification/p17-wo-09a/05-testonly-pass-after.log)); and `sbt storage/test` passed 404 of 404 on that tree ([log](docs/agent-runs/phase-17/verification/p17-wo-09a/05-storage-test-extra.log)). Not replayed: the clone from GitHub (a local clone was used), the model step, the review step, and `sbt check` inside this exercise. Work in a throw-away clone, as above, so that no file of your main checkout is overwritten.

## Agent catalog

Every report ends with the same 14 fields, shown as **R14**: STATUS, OWNER, WORK ORDER, FILES CREATED, FILES MODIFIED, COMMANDS RUN, TEST RESULTS, VALIDATION RESULTS, ASSUMPTIONS, RISKS, MANUAL ACTION REQUIRED, BLOCKED-ON OWNER, BLOCKED-ON EVIDENCE, NEXT GATE. `factory-engineer` uses its own nine: Request, Changes, Privilege delta, Floor invariants, Audits, Validation, Diff, Open questions, Status (**R9**). **T6** is Read, Grep, Glob, Write, Edit, Bash. The guard blocks the file tools outside the owned paths (not `Bash` writes; `factory-engineer` has no path fence). Role files: [.claude/agents](.claude/agents/). Every agent needs Claude Code and jq (the guard); sbt rows also need Java 17 and sbt. The work orders named below are already done at HEAD: replay one on a branch at the parent of its commit, as in the bounded replay above.

| Agent | Purpose | Owned paths | Tool fence | Prerequisites | Example instruction | Verification | Report |
|---|---|---|---|---|---|---|---|
| `factory-engineer` | Agent control plane, hooks, permissions | `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`, `docs/agent-runs/README.md` | T6 | ratified matrix entry | `Use the factory-engineer agent to draft an amendment for the CLAUDE.md module graph line as a patch, not applied` | `.claude/hooks/validate-agent-files.sh --all` | R9 |
| `build-engineer` | sbt build, packaging | `build.sbt`, `project/*` (not `Versions.scala`, not `dependency-ledger*`), `.scalafmt.conf`, compose, `docker/**`, `.gitignore` | T6 | Java 17, sbt | `Use the build-engineer agent to execute docs/agent-runs/phase-13b/work-orders/P13B-B2-build-engineer.md` | `sbt check` | R14 |
| `domain-engineer` | Domain records, identifiers, config contracts | `modules/core/**` | T6 | Java 17, sbt | `Use the domain-engineer agent to execute docs/agent-runs/phase-15/work-orders/P15-WO-11-domain-engineer.md` | `sbt core/test` | R14 |
| `dataset-engineer` | Dataset manifest, samples, licenses | `datasets/**` | T6 and WebFetch | python3; human approval for network | `Use the dataset-engineer agent to validate the dataset manifest` | `python3 -I datasets/scripts/validate_manifest.py` | R14 |
| `hadoop-engineer` | MapReduce jobs | `modules/hadoop/**` | T6 | Java 17, sbt | `Use the hadoop-engineer agent to execute docs/agent-runs/phase-04/work-orders/hadoop-engineer-wo.md` | `sbt hadoop/test` | R14 |
| `entity-resolution-engineer` | Blocking keys, thresholds, gold-set evaluation | `modules/entity-resolution/**` | T6 | Java 17, sbt; never tune on held-out data | `Use the entity-resolution-engineer agent to execute docs/agent-runs/phase-13b/work-orders/P13B-A1-entity-resolution-engineer.md` | `sbt entityResolution/test` | R14 |
| `spark-engineer` | Graph construction and analytics | `modules/spark/**` | T6 | Java 17, sbt | `Use the spark-engineer agent to execute docs/agent-runs/phase-15/work-orders/P15-WO-17-spark-engineer.md` | `sbt sparkAnalytics/test` | R14 |
| `storage-engineer` | Loaders and store adapters | `modules/storage/**`, `modules/storage-api/**` | T6 | Java 17, sbt | `Use the storage-engineer agent to execute docs/agent-runs/phase-15/work-orders/P15-WO-50.md` | `sbt storage/test` | R14 |
| `rag-engineer` | Planning, retrieval, evidence, verification, prompts | `modules/rag/**`, `prompts/**` | T6 | Java 17, sbt | `Use the rag-engineer agent to propose the wording-binding fix, no live model call` | `sbt rag/test` | R14 |
| `service-engineer` | REST service and composition | `modules/services/**` | T6 | Java 17, sbt | `Use the service-engineer agent to execute docs/agent-runs/phase-15/work-orders/P15-WO-49.md` | `sbt services/test` | R14 |
| `test-engineer` | Adversarial and cross-module tests | `tests/**` | T6 | Java 17, sbt | `Use the test-engineer agent to run the final tests from a clean checkout` | `sbt adversarial/test` | R14 |
| `code-reviewer` | Read-only review and verdict | none | Read, Grep, Glob, Bash (read-only allowlist) | the diff and command output in the work order | `Use the code-reviewer agent to review commit a909a40 against docs/agent-runs/phase-15/work-orders/P15-WO-50.md` | `git status --short` is unchanged by its run | R14 |
| `infra-engineer` | Terraform and scripts | `infra/terraform/**`, `scripts/**`, `.github/workflows/**` | T6, mcp terraform, aws-docs, aws-api | Terraform, shellcheck, trivy, Docker and uvx for MCP | `Use the infra-engineer agent to validate and plan the course environment; do not apply` | `scripts/test/run-all.sh` | R14 |
| `deploy-engineer` | Execute approved scripts, write release records | `reports/deployments/**`, `releases/**` | Read, Grep, Glob, Write, Bash (approved scripts), mcp aws-api | signed approval record, clean tree | `Use the deploy-engineer agent to write the release manifest from archived evidence` | `jq empty releases/*.json` | R14 |
| `experiment-engineer` | Experiments and evaluation | `experiments/**`, `load-tests/**` | T6 | python3; a human record for any paid run | `Use the experiment-engineer agent to regenerate the derived set and compare it` | `experiments/tests/run_tests.sh` | R14 |
| `documentation-engineer` | README, docs, final report | `README.md`, `docs/**` except `agents.md`, `agent-runs/**`, `incidents/**`; `reports/final/**` | T6 | archived evidence | `Use the documentation-engineer agent to execute docs/agent-runs/phase-16/work-orders/P16-WO-04-documentation-engineer.md` | `scripts/test/test-doc-citations.sh`, link check | R14 |
| `incident-responder` | Incident records, approved rollback | `docs/incidents/**` | Read, Grep, Glob, Write, Bash (approved scripts), mcp aws-api | an OPEN incident record for recovery | `Use the incident-responder agent to record the safe incident exercise from archived evidence` | `grep -n "Status: CLOSED" docs/incidents/*.md` | R14 |
| `dependency-updater` | Version values and constants, update reports | `project/Versions.scala`, `reports/dependency-updates/**` | T6 | human approval record for a new library | `Use the dependency-updater agent to execute docs/agent-runs/phase-13b/work-orders/P13B-B1-dependency-updater.md` | `sbt check` | R14 |

Of the verification commands, the agent validation, dataset validation and citation test were replayed for this page, `sbt storage/test` was run in the clone replay (at `a909a40`), and the module tests are part of `sbt check` (baseline). `scripts/test/run-all.sh` is the baseline's script-tests step; `experiments/tests/run_tests.sh` last ran 420 tests, OK ([log](docs/agent-runs/phase-15/verification/test-logs/experiment-tests-wo59.log)).

## Deliverable index

State on 2026-11-24; rows D11, D13, D14, D19 and D20 were updated on 2026-11-30 for the Phase 17 redeploy. "Done" means present and reviewed or test-covered in this repository; Phase 17 pages count as accepted only after the final review ([review reports](docs/agent-runs/phase-17/reviews/)) and the human gate.

| ID | Deliverable | State | Where |
|---|---|---|---|
| D01 | Private repository | partial: the final tag and instructor access are the human's | [repository](https://github.com/ktran37/ScholarChain) |
| D02 | Agentic constitution | done; one module-graph line of `CLAUDE.md` awaits an amendment | [CLAUDE.md](CLAUDE.md), [agents.md](docs/agents.md), [.claude](.claude/), [.mcp.json](.mcp.json) |
| D03 | Agent run evidence | done to Phase 16; Phase 17 open; phase 00 and 02 to 13 indexes are retrospective and labelled | [agent-runs](docs/agent-runs/) |
| D04 | Deterministic build | done; in the final run the first `sbt clean check` attempt failed on one timed-out test and the second passed | [build.sbt](build.sbt), [baseline log](docs/agent-runs/phase-17/verification/check-baseline-ad262f3.log), [final run](docs/agent-runs/phase-17/verification/p17-wo-09/08-test-totals.txt) |
| D05 | Dataset package | partial: DBLP plus two real enrichment datasets (OpenAlex, Crossref); the third, ORCID, is synthetic and links to nothing in the committed samples and the AWS runs. DBLP works link to the two real ones on the committed sample only, not in the Phase 15 AWS runs. A bounded real ORCID subset (63 public records, 2026-11-28, git-ignored cache only, deleted by 2026-12-31) was used in one local rerun only: work IDs in several source records 40 to 45, every other README linkage counter unchanged, ORCID people not identity-resolved, so the researcher count (205 to 3,576) is inflation, not linkage; no instructor approval of it is recorded ([limitations](#known-limitations), [report](docs/agent-runs/phase-17/agent-reports/P17-LATE-04c-spark-engineer.md)). The manifest's status line (rewritten 2026-11-28, P17-LATE-02) records which human gates accepted which manifest version (Phases 3, 5 and 15, each within its quoted scope) and four decisions made in chat on 2026-11-20 with no human-written record before them (the DBLP Range request, sizing by Hadoop work elements, the Experiment A target of about 10,500 works, keeping the unfiltered head prefixes); later human-written records accept their results, but none approves the Range request itself ([report](docs/agent-runs/phase-17/agent-reports/P17-LATE-02-dataset-engineer.md)) | [manifest](datasets/dataset-manifest.yaml), [samples](datasets/samples/), [scripts](datasets/scripts/) |
| D06 | Hadoop package | done; shown on EMR | [module](modules/hadoop/README.md), [experiment A and B](docs/experiments.md) |
| D07 | Entity-resolution package | done | [entity-resolution.md](docs/entity-resolution.md), [evaluation 2](docs/evaluation.md#2-group-1-entity-resolution) |
| D08 | Spark package | done; shown on EMR | [graph-analytics.md](docs/graph-analytics.md) |
| D09 | Storage package | done; OpenSearch (optional) not implemented | [storage.md](docs/storage.md), [embeddings.md](docs/embeddings.md) |
| D10 | Runtime analysis package | done; wording-binding and title-lookup limits are open | [runtime-agents.md](docs/runtime-agents.md), [prompts](prompts/) |
| D11 | Microservices package | partial: the API contract and tests are done. Since late fix P10-LATE-01 (2026-11-28) Terraform defines three ECS services (API, graph, embedding worker); all three were deployed in the Phase 17 redeploy of 2026-11-29, and the graph service served its routes live but has no scale-out evidence. Vector retrieval and synthesis stay in the API service. Deployed in Phases 14 and 15: two ECS services and one-off tasks | [api-reference.md](docs/api-reference.md), [rest-api.md](docs/rest-api.md), [infra report](docs/agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md), [describe-services](docs/agent-runs/phase-17/verification/p17-redeploy/live/describe-services-20261129T1032Z.txt) |
| D12 | Terraform package | done | [infra](infra/terraform/README.md), [plans](docs/agent-runs/phase-15/verification/plan-full-a41ad5c/) |
| D13 | Reproducibility automation | done; two smaller paths never run live (`run-bounded-spark.sh`, `archive-evidence.sh --upload`); `rollback.sh` ran live in Phase 17; no CI workflow (optional) | [scripts](scripts/README.md) |
| D14 | Deployment package | partial: release record, smoke evidence and the Phase 17 release manifest are written. The Phase 17 redeploy deployed `da9fe95` on 2026-11-29 with three passing smoke tests and ran two live rollback legs (to `188caf2` and back, the same code), each with an empty no-drift plan; its deployment report and release updates are `deploy-engineer`'s (P17-RD-WO-07) | [release manifest](releases/release-manifest.json), [release record](releases/course-54260c8.json), [Phase 14 report](reports/deployments/phase-14-course-2026-11-19.md), [Phase 17 report](reports/deployments/phase-17-course-2026-11-29.md), [Phase 17 release record](releases/course-da9fe95.json), [runbook 5](docs/runbook.md#5-rollback) |
| D15 | Experiment package | done; B4 FAILED and is reported | [experiments.md](docs/experiments.md), [manifests](experiments/README.md), [load generator](load-tests/query_load.py) |
| D16 | Evaluation package | done; missing data listed | [evaluation.md](docs/evaluation.md) |
| D17 | Documentation package | Phase 17 pages from P17-WO-01 to -03 and -06; accepted only after the final review (P17-WO-08) | [architecture](docs/architecture.md), [lineage](docs/data-lineage.md), [threat model](docs/threat-model.md), [limits](docs/service-limits.md), [runbook](docs/runbook.md), [evaluation](docs/evaluation.md), [API](docs/api-reference.md) |
| D18 | Final report | from P17-WO-05, accepted only after the final review; at a path the ratified map allows (the course names `reports/final-report.md`) | [final report](reports/final/final-report.md) |
| D19 | Demonstration video | done (recorded and linked): recorded by the human on 2026-11-30 from archived evidence and the recorded results of 2026-11-29, with no live stack; [script](docs/demo-script.md) (P17-WO-05, updated for the redeploy) | <https://youtu.be/5lEImj1jUN8> |
| D20 | Cleanup evidence | Phase 17 redeploy: tagged inventory before (259) and after (154), "251 destroyed", state 0. Phase 15: inventory after cleanup archived; its before-cleanup tag inventory was missed | [Phase 15](docs/agent-runs/phase-15/verification/inventory-after-cleanup/README.md), [Phase 16](docs/agent-runs/phase-16/verification/inventory-cleanup/README.md), [Phase 17](docs/agent-runs/phase-17/verification/p17-redeploy/live/) |

---

# Course assignment (kept for reference)

Everything below is the course text and earlier phase notes, unchanged except for dated correction notes.

# CS441 Course Project: ScholarChain

Project type: AWS cloud computing, distributed big data processing, AI agentic software engineering, Graph-RAG, Infrastructure as Code, elasticity, and empirical evaluation

Grade: 20 points

Submission deadline: Wednesday, November 25, 2026 at 11PM CST

Reference agentic implementation: [AgenticScalaAppTutorial](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial)

## Project goal

The goal of this project is to design, generate, deploy, and evaluate ScholarChain, an AWS-based scholarly collaboration intelligence system whose complete implementation is produced through a controlled AI agentic workflow.

ScholarChain starts with the [DBLP XML publication dataset](https://dblp.org/xml/) and links DBLP records to additional open scholarly datasets that improve researcher identity resolution and enrich researchers and publications with topics, institutions, identifiers, abstracts, venues, and citation context. Hadoop MapReduce performs the first large-scale parsing, normalization, author-mention preparation, blocking, joining, and coauthor-pair generation operations. Apache Spark consumes the Hadoop outputs, constructs a temporal weighted coauthorship graph, and computes distributed graph analytics over researchers and their collaboration relationships. The processed graph and supporting semantic context are loaded into Amazon Neptune, Amazon DynamoDB, ordinary Amazon S3, Amazon S3 Vectors, and optionally Amazon OpenSearch Service. Runtime AI agents then resolve researcher names, retrieve collaboration metrics and paths, retrieve semantic context, verify evidence, and ask an LLM to produce an evidence-backed explanation.

The software itself must be generated using the repository-defined workflow demonstrated by AgenticScalaAppTutorial. Students act as architects, reviewers, and ratifiers. They provide intent, phase prompts, acceptance criteria, and human approvals. A main Claude Code session acts as the orchestrator. Specialized subagents under `.claude/agents/` own disjoint artifact classes. Hooks, permission fences, tests, reviews, and human gates constrain what those agents may do.

This is not a project in which one giant prompt is sent to an LLM and the resulting repository is submitted untouched. That would be automated optimism, not software engineering. The required workflow must make ownership, evidence, validation, repair, and approval explicit.

## Required final capability

A successful ScholarChain deployment must answer a family of related research questions about scientific collaboration. The central research problem is:

```text
Which researchers have collaborated with the largest and most diverse sets of coauthors, how strongly connected are researchers through direct and indirect coauthorship relationships, and which researchers act as bridges between otherwise separate collaboration communities?
```

The project decomposes this problem into three related questions.

1. Which researchers have the broadest collaboration networks and which researchers publish papers with the largest author teams?

This question distinguishes collaboration breadth from simple publication count. A researcher who publishes one hundred papers with the same three collaborators is structurally different from a researcher who publishes thirty papers with eighty different collaborators. The system must therefore report distinct coauthor counts, repeated collaboration counts, publication counts, average team size, maximum team size, and the papers responsible for unusually large collaboration teams.

2. How connected are researchers through their coauthors?

This question treats the coauthorship data as a graph. The system must identify direct collaborators, compute shortest coauthorship paths between researchers, identify connected components, report component sizes, and characterize how many collaboration hops separate researchers when a path exists. Where practical, the project should estimate component-level quantities such as average path length or effective diameter using scalable methods rather than collecting the full graph on one machine.

3. Which researchers connect otherwise separate collaboration communities?

A researcher can have fewer direct coauthors than another researcher and still be more important structurally because the researcher lies on paths between otherwise weakly connected groups. The system must therefore discover collaboration communities and compute one or more bridge measures such as betweenness centrality or an explicitly documented scalable approximation, cross-community edge count, number of communities connected, participation coefficient, or related measures. K-core or coreness should also be used to distinguish peripheral high-degree researchers from researchers embedded in dense collaboration structures.

The final application must support time windows and enrichment filters such as research topic, venue, institution, and publication year when the linked datasets provide the necessary evidence. A representative query is:

```text
Which ten researchers have the broadest coauthorship networks in distributed systems since 2015, which of them have published papers with the largest author teams, and which of them are most important for connecting otherwise separate collaboration communities? Show direct collaboration counts, shortest-path or bridge evidence, representative papers, topics, institutions, and uncertainty in researcher identity resolution.
```

The answer must include:

- Ranked researchers for the metric requested by the user.
- Distinct coauthor counts and collaboration-strength measures.
- Publication count, average coauthors per paper, and maximum coauthors on one paper.
- The publication or publications that produced each reported maximum team size.
- Direct and indirect coauthorship paths when connectivity is requested.
- Connected-component and community membership information.
- Bridge metrics with their definitions and limitations.
- Temporal boundaries used for every metric.
- Topic, institution, venue, and representative-publication context when available.
- Stable identifiers and links back to source records.
- Explicit uncertainty when author identities or cross-dataset matches remain ambiguous.
- A machine-readable evidence bundle supporting every material claim.

The application must expose an evidence chain, not private model reasoning. The evidence chain consists of source publication records, canonical researcher IDs, coauthorship edges, graph paths, computed metrics, semantic context, match confidence, prompt and model versions, and concise claim justifications. Hidden chain-of-thought is neither required nor accepted as proof.

## What must be measured

For every canonical researcher `r`, the project must compute and clearly distinguish at least the following quantities.

```text
P_r = number of publications attributed to researcher r
C_r = number of distinct coauthors of researcher r
T_r = total coauthor occurrences across all publications of researcher r
A_r = average number of coauthors per publication of researcher r
M_r = maximum number of coauthors on any single publication of researcher r
W_r = weighted degree, where edge weight is the number of joint publications with each coauthor
```

`C_r` measures collaboration breadth. `W_r` and `T_r` measure collaboration intensity. `M_r` answers whether a researcher has participated in unusually large author teams. These values must not be collapsed into one unexplained score.

For every canonical pair of researchers `u` and `v`, a coauthorship edge must record at least:

```text
jointPublicationCount
firstCollaborationYear
lastCollaborationYear
representativeWorkIds
```

For connectivity analysis, the project must compute or retrieve:

```text
d(u,v) = shortest coauthorship-path length when u and v are connected
componentId(r) = connected component containing researcher r
componentSize(r) = number of researchers in that component
```

For community and bridge analysis, the project must compute a documented community assignment plus at least one bridge measure. Recommended measures include betweenness centrality or an approximation suitable for the selected graph size, cross-community degree, participation coefficient, and k-core or coreness.

All metrics must be time-aware. The graph must support either explicit yearly snapshots or configurable windows such as 2000 to 2005, 2006 to 2010, and so on. This makes it possible to ask whether collaboration networks are becoming broader, whether team sizes are increasing, whether research communities are becoming more connected, and which researchers became bridges over time.

A paper with `n` authors induces `n * (n - 1) / 2` undirected coauthor pairs before duplicate researcher pairs are consolidated. Large author teams can therefore create substantial pair expansion, which is one reason the project uses distributed processing rather than a local collection loop.

## Preliminaries and context

Before starting this project, students should be comfortable with the following topics:

- Git and private GitHub repositories.
- Scala 3 and sbt.
- Hadoop MapReduce concepts.
- Apache Spark transformations, actions, partitioning, and graph analytics.
- AWS identity, networking, storage, compute, monitoring, and cost controls.
- Docker and container registries.
- Terraform basics.
- RESTful microservices.
- Retrieval Augmented Generation and vector embeddings.
- LLM prompting, structured outputs, and hallucination controls.

Students should study the following parts of the reference agentic repository before creating ScholarChain:

- [AgenticScalaAppTutorial.md](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/blob/master/AgenticScalaAppTutorial.md)
- [The reference genesis prompts](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/blob/master/docs/genesis-prompts.md)
- [The reference project memory file](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/blob/master/CLAUDE.md)
- [The reference agent ownership map](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/blob/master/docs/agents.md)
- [The reference agent definitions](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/tree/master/.claude/agents)
- [The reference settings and hooks](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/tree/master/.claude)
- [The reference MCP configuration](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/blob/master/.mcp.json)

The reference repository is a control-system example, not a ScholarChain solution. Students must adapt its orchestrator, subagent, authority, hook, report, repair, and ratification patterns to the substantially different data, cloud, and AI requirements in this assignment. Copying TaskForge source code and renaming classes does not satisfy any ScholarChain requirement.

## Overview and motivation

Scholarly collaboration is distributed across millions of publication records, name variants, institutions, venues, research topics, and independently maintained identity systems. A simple bibliographic query can count papers by a literal author string, but it cannot safely answer who really has the broadest collaboration network, how two researchers are connected through intermediate coauthors, or which researchers bridge otherwise separate communities. Those questions require researcher identity resolution, pair generation, large graph construction, temporal analysis, and auditable path evidence.

ScholarChain turns publication metadata into an evidence-bearing temporal coauthorship graph. Hadoop handles high-volume record preparation that is naturally expressed as mapping, grouping, joining, reducing, and generating coauthor-pair candidates. Spark performs iterative and graph-oriented analytics such as distinct-degree computation, weighted degree, connected components, shortest-path or distance analysis, community discovery, bridge scoring, k-core analysis, temporal collaboration trends, and evidence-path construction. Neptune stores graph topology and supports bounded path retrieval. S3 Vectors stores durable embeddings of researcher profiles, collaboration-community summaries, representative paper abstracts, and path summaries. DynamoDB stores operational state and audit records. An optional OpenSearch tier supports hot or hybrid lexical and vector retrieval. Runtime agents combine these stores without confusing deterministic graph facts with LLM-generated interpretation.

The project also addresses a second problem. LLMs can generate a surprising amount of software, but unrestricted generation creates ambiguous ownership, silent defects, weak review, accidental cloud changes, and artifacts nobody can reproduce. The AgenticScalaAppTutorial solves that problem by treating the repository as an engineered institution. A main orchestrator delegates work to narrow subagents. Each artifact class has one writer. Tests and reviewers are independent from implementation. Hooks create a deterministic safety floor. Human ratification is required for constitutional, destructive, costly, or security-sensitive changes.

The educational value comes from combining these two systems:

1. A build-time agentic software factory that creates and validates the complete ScholarChain repository.
2. A runtime agentic collaboration-analysis application that answers graph questions from explicit evidence.

Students therefore learn not only how to call an LLM, but how to control an LLM-based engineering organization and how to build an LLM application whose explanations are grounded in deterministic distributed computations.

## Functionality

ScholarChain must provide the following end-to-end functionality:

1. Register and retrieve versioned open scholarly datasets.
2. Store raw snapshots and manifests in Amazon S3.
3. Parse DBLP XML and normalize publication and author-mention records with Hadoop MapReduce.
4. Normalize at least three additional datasets with Hadoop MapReduce.
5. Generate deterministic and probabilistic cross-dataset entity-link candidates, with special attention to author identity resolution.
6. Produce accepted, rejected, unresolved, and conflict match records with provenance.
7. Generate publication-to-researcher records and coauthor-pair records, then construct a temporal weighted coauthorship graph with Spark.
8. Compute researcher collaboration metrics, connected components, communities, bridge measures, path-related data, k-core or equivalent density measures, team-size statistics, and temporal trends with Spark.
9. Load graph topology and computed researcher properties into Neptune.
10. Store operational records, match caches, query sessions, selected metric tables, and audit records in DynamoDB.
11. Store source text and generated researcher or community summaries in ordinary S3 and embeddings plus compact metadata in S3 Vectors.
12. Optionally promote selected hot records into OpenSearch for hybrid search.
13. Expose the runtime through independently scalable RESTful microservices.
14. Execute a multi-agent query workflow that resolves researchers, retrieves graph metrics and paths, retrieves semantic context, verifies evidence, and synthesizes an explanation.
15. Return stable researcher IDs, publications, coauthor paths, scores, uncertainty, and source metadata with every answer.
16. Define the complete AWS environment in Terraform.
17. Provide source-controlled scripts that reproduce build, validation, Terraform planning, deployment, bounded data processing, smoke testing, experiments, evidence archiving, and cleanup. Optional continuous-integration workflows may invoke these scripts but are not required.
18. Demonstrate elastic resource provisioning under controlled load.
19. Preserve reproducibility through manifests, checksums, versioned prompts, immutable image tags, run ledgers, exact agent definitions, and phase work orders.
20. Generate every required repository artifact through the controlled Claude Code agentic workflow.

## Inputs

The system inputs include:

- The DBLP XML dump and DTD.
- At least three additional open scholarly datasets.
- A versioned dataset manifest.
- Dataset-specific schemas and normalization rules.
- Researcher and work entity-linking thresholds and matching policies.
- Coauthorship time-window configuration.
- A runtime user question.
- LLM and embedding model identifiers.
- Graph, vector, path, community, ranking, and answer-generation configuration.
- Terraform environment variables and source-controlled run-script parameters.

## Outputs

The system outputs include:

- Normalized publication, researcher, author-mention, venue, topic, institution, and text records.
- Accepted, rejected, unresolved, and conflict entity-link decisions.
- Canonical publication-to-researcher authorship records.
- Temporal weighted coauthorship edges with supporting publication IDs.
- Partitioned graph node and edge files.
- Spark researcher-metric, component, community, bridge, k-core, team-size, temporal, and path tables.
- A Neptune property graph.
- S3 Vectors indexes and ordinary S3 source or generated-context objects.
- DynamoDB operational and audit records.
- Optional OpenSearch indexes.
- REST API responses with evidence bundles.
- CloudWatch logs, metrics, traces, dashboards, and alarms.
- Elasticity and performance experiment results. Phase 15 results: [docs/experiments.md](docs/experiments.md). Phase 16 evaluation: [docs/evaluation.md](docs/evaluation.md).
- A complete agent-generated source repository containing every submitted agent definition and reproducibility work order.
- A final report, architecture diagrams, runbook, demonstration video, and cleanup evidence.

## High-level architecture

The build-time workflow and runtime workflow are separate but related.

```text
Human architect
     |
     v
Claude Code orchestrator
     |
     +--> factory-engineer
     +--> build-engineer
     +--> domain-engineer
     +--> dataset-engineer
     +--> hadoop-engineer
     +--> entity-resolution-engineer
     +--> spark-engineer
     +--> storage-engineer
     +--> rag-engineer
     +--> service-engineer
     +--> test-engineer
     +--> code-reviewer
     +--> infra-engineer
     +--> deploy-engineer
     +--> experiment-engineer
     +--> documentation-engineer
     +--> incident-responder
     +--> dependency-updater
     |
     v
Versioned repository with validated deliverables
```

```text
DBLP + open scholarly enrichment datasets
     |
     v
S3 raw zone
     |
     v
EMR Hadoop MapReduce
parse -> normalize -> resolve candidates -> author mentions -> coauthor-pair candidates
     |
     v
S3 curated zone
     |
     v
EMR Spark
canonical researchers
  -> temporal weighted coauthorship graph
  -> distinct coauthor counts and weighted degree
  -> team-size statistics
  -> connected components and path data
  -> communities, bridge metrics, and k-core
  -> temporal collaboration summaries
     |
     +----------------------+----------------------+---------------------+
     |                      |                      |                     |
     v                      v                      v                     v
Neptune                 DynamoDB              S3 Vectors          ordinary S3
coauthorship graph      run and audit state   semantic context     source records
     |                      |                      |                     |
     +----------------------+-----------+----------+---------------------+
                                        |
                                        v
                          Runtime agentic query workflow
                                        |
                                        v
                     Evidence-backed collaboration explanation and API
```

The optional OpenSearch tier sits beside S3 Vectors. It is used only when the team implements and evaluates hybrid lexical and vector search, lower-latency hot retrieval, or faceted aggregation. S3 Vectors remains the durable semantic retrieval tier.

## The reference agentic control model

The main Claude Code session is the orchestrator. It is not represented by a file under `.claude/agents/`. It retains the conversation for one project phase, interprets human intent, decomposes work, invokes the correct specialist, reads reports, routes blocked work, and presents results to the human architect. The orchestrator must not perform a specialist's work inline.

Each subagent starts with a fresh context and receives:

- Its role file from `.claude/agents/`.
- The shared project memory from `CLAUDE.md`.
- The current work order.
- Any prior agent reports explicitly pasted into the work order.

Subagents do not call one another. All routing passes through the orchestrator. This hub-and-spoke topology preserves an observable audit trail and prevents an incorrect agent decision from silently propagating through several other agents.

The project must follow these control rules:

1. One artifact class has exactly one creating and owning agent.
2. An agent asked to edit another agent's artifact must decline and name the correct owner.
3. Reviewer-class agents have no write tools.
4. Infrastructure authors may produce plans but may not apply or deploy them.
5. Deployment operators may execute approved scripts but may not author those scripts.
6. Tests must be run before an agent may report implementation work complete.
7. Dangerous commands are blocked by hooks and permission rules.
8. Constitutional files require human ratification and a fresh session before they take effect.
9. One project phase uses one fresh orchestrator session and normally one commit.
10. Agent reports, committed contracts, and repository artifacts are the only memory that crosses sessions.
11. A blocked agent returns `BLOCKED-ON` with evidence and the required owner. The orchestrator routes the dependency, validates the repair, and reruns the blocked agent in a fresh context.
12. No agent approves its own work.

## Human architect responsibilities

Students are not passive spectators. The human architect is responsible for:

- Selecting and defending the architecture.
- Writing or adapting phase prompts.
- Checking that prompts state concrete inputs, outputs, actors, APIs, constraints, and acceptance tests.
- Ratifying constitutional changes.
- Reviewing Terraform plans and estimated cost.
- Approving deployment and cleanup operations.
- Reviewing destructive, security-sensitive, or high-cost changes.
- Resolving ambiguous entity-link examples used in the gold set.
- Explaining the resulting system during the demonstration.
- Reporting manual interventions honestly.

A student cannot defend weak work by saying, "the agent generated it." The agent is a tool. The submitted architecture, code, experiments, and explanations remain the student's responsibility.

## Agent authority and ownership matrix

The following agent set is required. A team may split a role only when it can demonstrate non-overlapping artifact ownership and routing descriptions. A team may merge roles only with instructor approval and only when review independence is preserved.

| Agent | Creates and owns | Must not do | Primary gate |
|---|---|---|---|
| `factory-engineer` | `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json` | Application, data, build, infrastructure, or deployment work | Human constitutional ratification and code review |
| `build-engineer` | `build.sbt`, `project/*` except `project/Versions.scala` (owned by `dependency-updater` for version values and new version constants) and `project/dependency-ledger*` (owned by no agent), `.scalafmt.conf`, local compose files, packaging, `.gitignore`; `project/Dependencies.scala`, the library coordinate file (library coordinates only; versions read only from `project/Versions.scala`). A new library coordinate, sbt plugin, or meta-build library is added only against a human-written approval record cited by the work order, and only after the matching version constant exists | Application source, version-only maintenance (including adding a version constant), Terraform, deployment | `sbt check` and code review |
| `domain-engineer` | `modules/core/**`, shared domain records, stable identifiers, serialization contracts, and configuration contracts | Dataset retrieval, distributed jobs, storage adapters, service routes, infrastructure | Contract tests, `sbt check`, and code review |
| `dataset-engineer` | `datasets/**`, dataset manifest, download and sampling scripts, schema notes, license records | Hadoop analytics, Spark analytics, entity-match policy | Dataset validation tests and manifest review |
| `hadoop-engineer` | `modules/hadoop/**`, MapReduce jobs, Hadoop integration tests, counters, rejected-record formats | Spark jobs, storage clients, service APIs | Local or EMR sample run and deterministic output checks |
| `entity-resolution-engineer` | `modules/entity-resolution/**`, blocking keys, match features, thresholds, calibration tools, match decision schemas | Graph analytics, API synthesis, infrastructure | Gold-set evaluation and match-policy review |
| `spark-engineer` | `modules/spark/**`, graph construction, graph analytics, evidence-path generation | Hadoop parser ownership, runtime API, Terraform | Spark tests, sample run, output invariants |
| `storage-engineer` | `modules/storage/**`, `modules/storage-api/**` (storage interface contracts; domain contracts in `modules/core/**` stay with `domain-engineer`), loaders and adapters for S3, Neptune, DynamoDB, S3 Vectors, optional OpenSearch | Terraform, answer synthesis, runtime HTTP routes | Contract tests and bounded load test |
| `rag-engineer` | `modules/rag/**`, query plans, retrieval fusion, evidence bundles, prompts, claim verification | HTTP transport, cloud deployment, dataset acquisition, depending on `modules/storage/**` (storage interfaces come from `storageApi`) | Retrieval and groundedness evaluation |
| `service-engineer` | `modules/services/**`, REST models, routes, health checks, runtime composition | Hadoop and Spark algorithms, Terraform, agent constitution | API tests and `sbt check` |
| `test-engineer` | Adversarial and cross-module tests under `tests/**` and designated test source trees | Production implementation | Exact pass and fail report; no production edits |
| `code-reviewer` | No implementation artifacts; review reports only | Any write or edit | Read-only verified verdict |
| `infra-engineer` | `infra/terraform/**`, deployment, smoke-test, reproduction, cleanup scripts, and optional GitHub workflows | `terraform apply`, live deployment, application source | Format, validate, plan, script syntax checks, security scan, human approval |
| `deploy-engineer` | Deployment execution reports and release records | Authoring Terraform or deployment scripts | Approved plan, clean tree, smoke tests, rollback gate |
| `experiment-engineer` | `experiments/**`, `load-tests/**`, experiment manifests, raw result collectors | Altering production algorithms to improve reported results | Reproducible run and immutable raw results |
| `documentation-engineer` | `README.md`, `docs/**` except `docs/agents.md`, `docs/agent-runs/**`, and `docs/incidents/**`, plus the final report, diagrams, and demo script | Inventing results or changing implementation | Link check, command replay, evidence review |
| `incident-responder` | `docs/incidents/**`, diagnosis reports, approved rollback and bounded recovery actions | Schema changes, destructive data repair, infrastructure authorship | Human escalation for data, security, or destructive actions |
| `dependency-updater` | Version values in the version ledger `project/Versions.scala` (the only build file it may edit), new version constants for a new third-party library, sbt plugin, or meta-build library only against a human-written approval record cited by the work order, and dependency update reports | Build structure, declaring dependency or plugin coordinates, removing a constant, application features, major upgrades without approval, any other `project/` file (mirror literals stay with `build-engineer`) | `sbt check`, vulnerability review, code review |

The ownership map in `docs/agents.md` is authoritative. The table above must be transcribed and refined for the team's exact directory structure before any application generation starts.

Human ratification records under `docs/agent-runs/**` are human-owned evidence, not agent-authored implementation artifacts. The orchestrator may assemble agent final reports there, but no implementation agent may rewrite a human decision.

## Required factory artifacts

The repository must contain the following control artifacts.

| Artifact | Required content |
|---|---|
| `CLAUDE.md` | Project identity, module boundaries, commands, architecture invariants, security invariants, definition of done, and import of `docs/agents.md` |
| `docs/agents.md` | One-writer ownership map, lifecycle routing table, authority boundaries, escalation policy, and human gates |
| `.claude/agents/*.md` | Routing description, narrow tools, role, non-negotiable laws, ordered procedure, refusal boundaries, and report contract for each subagent |
| `.claude/settings.json` | Explicit allow and deny rules plus PreToolUse, PostToolUse, and Stop hooks |
| `.claude/hooks/guard-dangerous.sh` | Blocks destructive AWS, Terraform, Git, database, S3, Neptune, DynamoDB, and vector-index commands |
| `.claude/hooks/format-scala.sh` | Runs formatting after Scala writes and exits harmlessly when no Scala file changed |
| `.claude/hooks/verify-tests-ran.sh` | Prevents a source-changing agent from stopping until the repository test marker is newer than relevant source changes |
| `.claude/hooks/validate-agent-files.sh` | Validates frontmatter, required tool fences, unique names, executable hooks, and JSON syntax |
| `.claude/commands/deploy.md` | Routes deployment to `deploy-engineer` and states gates |
| `.claude/commands/rollback.md` | Routes rollback and limits autonomous actions |
| `.claude/commands/incident.md` | Routes diagnosis to `incident-responder` |
| `.claude/commands/run-pipeline.md` | Runs a bounded ScholarChain data pipeline through approved scripts |
| `.claude/commands/experiment.md` | Routes controlled experiments to `experiment-engineer` |
| `.mcp.json` | Read-only or least-privilege GitHub, AWS API, Terraform, and documentation tools |
| `docs/agent-runs/` | Phase prompts, final agent reports, human gate decisions, repair records, and commit hashes |

The repository must not store model hidden reasoning. The phase record stores the work order, the agent's final report, deterministic command output, review findings, and human decision.

## Required hook and permission behavior

At minimum, the deterministic floor must enforce the following:

- Block `terraform apply` and `terraform destroy` from ordinary agent tool calls.
- Block force pushes.
- Block reads of `.env`, secret directories, private keys, and generated credential files.
- Block destructive AWS CLI operations such as deleting buckets, tables, Neptune clusters, vector buckets, vector indexes, ECR repositories, or KMS keys.
- Block recursive S3 deletion.
- Block unreviewed EMR termination and large scale-out commands.
- Block direct modification of already ratified agent constitutional files by non-factory agents.
- Format Scala after edits.
- Refuse agent completion after source changes when the test marker is stale.
- Produce an actionable error message rather than a cryptic rejection.

A hook is not a suggestion. It is executable policy. The student demonstration must include at least three safe probes showing that the guard blocks prohibited commands without actually performing them.

## Required MCP policy

MCP servers and external tools must be least privilege by default. Read-only access is preferred for discovery and inspection. Any write capability must be narrowly scoped, documented, and protected by an explicit phase gate.

Recommended MCP roles include:

- GitHub repository browsing and issue or pull-request inspection.
- AWS API read-only inspection.
- Terraform provider and resource documentation.
- AWS documentation lookup.

Agents should not receive direct unrestricted cloud-write tools. The intended write path is reviewed Terraform plus approved source-controlled deployment scripts. Cloud consoles must not become the undocumented side door where the real architecture lives.

## Required technology stack

| Concern | Required technology |
|---|---|
| Agentic software factory | Claude Code orchestrator and repository-defined subagents based on AgenticScalaAppTutorial |
| Main language | Scala 3 |
| Build | sbt multi-project build |
| JSON | One project-wide Scala JSON library selected and pinned; uPickle is recommended to match the reference workflow |
| Tests | ScalaTest or MUnit, selected once and used consistently |
| Raw and curated storage | Amazon S3 |
| Initial big-data processing | Hadoop MapReduce on Amazon EMR |
| Graph analytics | Apache Spark on Amazon EMR |
| Graph database | Amazon Neptune or Neptune Serverless |
| Operational NoSQL | Amazon DynamoDB |
| Durable semantic retrieval | Amazon S3 Vectors |
| Optional hot and hybrid search | Amazon OpenSearch Service or OpenSearch Serverless |
| LLM and embeddings | Amazon Bedrock or an instructor-approved model endpoint |
| Runtime microservices | Amazon ECS Fargate by default; EKS requires justification |
| Workflow orchestration | AWS Step Functions and Amazon SQS where asynchronous work is needed |
| Infrastructure as Code | Terraform |
| Build and deployment automation | Source-controlled scripts; optional GitHub Actions may invoke them |
| Images | Amazon ECR with immutable Git SHA tags |
| Secrets | AWS Secrets Manager and AWS KMS |
| Metrics, logs, and traces | Amazon CloudWatch and OpenTelemetry where practical |
| Source control | Private GitHub repository |

GitHub Actions may be used for lightweight pull-request checks or scheduled agent maintenance. They are optional and must call the same source-controlled verification or deployment scripts documented for manual reproducibility.

## Dataset portfolio

DBLP is the mandatory seed dataset. At least three additional datasets must be used in the implemented workflow. A strong submission uses five or more datasets and assigns each one a clear analytical role.

| Dataset | Official access | Contribution | Preferred linkage keys |
|---|---|---|---|
| DBLP XML | [DBLP XML releases](https://dblp.org/xml/) | Computer science publications, authors, titles, venues, years, and electronic edition links | DBLP key, DOI, normalized title, author sequence, year, venue |
| OpenAlex | [OpenAlex snapshot](https://help.openalex.org/tutorials/download-the-snapshot/) | Works, authors, institutions, topics, sources, identifiers, and citation data | DOI, OpenAlex IDs, title, authors, year |
| OpenCitations | [OpenCitations downloads](https://download.opencitations.net/) | Open citation edges and bibliographic metadata | DOI, OMID, title, year |
| Crossref | [Crossref public data file](https://www.crossref.org/services/metadata-retrieval/public-data-file/) | DOI-centered metadata, references, funders, licenses, ORCID and ROR fields when supplied | DOI, title, author, year, venue |
| arXiv | [arXiv bulk data access](https://info.arxiv.org/help/bulk_data.html) | Preprint IDs, titles, authors, categories, abstracts, and versions | arXiv ID, DOI, title, authors |
| ORCID | [ORCID public data file](https://info.orcid.org/documentation/integration-guide/working-with-bulk-data/) | Researcher identifiers, works, and public affiliations | ORCID, DOI, title, author, affiliation |
| Semantic Scholar | [Semantic Scholar datasets API](https://api.semanticscholar.org/api-docs/datasets) | Papers, authors, citations, references, venues, and abstracts | DOI, arXiv ID, S2 paper ID, title, authors |
| S2ORC | [S2ORC repository](https://github.com/allenai/s2orc) | Machine-readable scientific text for permitted records | DOI, arXiv ID, S2 paper ID, title |
| Papers with Code historical data | [Papers with Code data repository](https://github.com/paperswithcode/paperswithcode-data) | Paper-to-code, task, method, dataset, and evaluation relationships | arXiv ID, DOI, title, repository URL |

For the collaboration research questions, the recommended minimum enrichment portfolio is DBLP plus OpenAlex, ORCID, and either Crossref or Semantic Scholar. OpenAlex contributes canonical author candidates, institutions, and topics. ORCID provides strong identity evidence where public identifiers are available. Crossref or Semantic Scholar can strengthen work matching and supply additional author or abstract context. OpenCitations, arXiv, S2ORC, and Papers with Code are optional enrichments rather than core requirements for the coauthorship analysis.

The dataset manifest must record actual availability, snapshot dates, licenses, checksums, source size, selected subset, schema, update strategy, and known staleness. A dead endpoint is not a dataset strategy.

## Required dataset scope

The first local and cloud smoke tests should use a bounded corpus. The final experiment should be large enough to show distributed execution and elastic behavior without creating irresponsible cost.

Recommended minimums are:

- At least 100,000 DBLP works in the integrated functional run.
- At least 1,000,000 graph edges in the scale experiment, subject to course budget.
- At least 10,000 text chunks embedded in S3 Vectors.
- At least 200 manually reviewed entity-match examples in the evaluation gold set.
- At least 30 benchmark questions covering coauthor breadth, maximum team size, direct collaboration, shortest paths, components, communities, bridge researchers, temporal change, topics, institutions, and evidence.

A smaller final scale requires instructor approval and a written explanation of the limiting factor.

## Dataset manifest

The `dataset-engineer` must create `datasets/dataset-manifest.yaml`. Each dataset entry must contain:

- Name and purpose.
- Official source and documentation links.
- License or reuse terms.
- Snapshot or retrieval date.
- Retrieval command or script.
- File format and compression.
- Expected and observed size.
- S3 raw prefix.
- SHA-256 checksum, ETag policy, or equivalent integrity record.
- Schema version.
- Selected subset rule.
- Incremental update strategy.
- Linkage fields.
- Personal data and privacy considerations.
- Known omissions or quality limitations.
- Validation commands.
- Owning agent.

Example:

```yaml
datasets:
  dblp:
    required: true
    purpose: "seed publication records"
    source_url: "https://dblp.org/xml/dblp.xml.gz"
    dtd_url: "https://dblp.org/xml/dblp.dtd"
    snapshot_date: "YYYY-MM-DD"
    format: "xml.gz"
    raw_prefix: "s3://scholarchain-raw/dblp/snapshot_date=YYYY-MM-DD/"
    linkage_fields:
      - doi
      - normalized_title
      - normalized_author_sequence
      - year
      - venue
    validation:
      - "gzip -t dblp.xml.gz"
      - "sha256sum -c dblp.xml.gz.sha256"
    limitations:
      - "A matching author name is not sufficient evidence of author identity."
```

## Entity linkage policy

Dataset linkage must follow an evidence hierarchy.

1. Exact identifiers first: DOI, arXiv ID, ORCID, OpenAlex ID, Semantic Scholar ID, and stable repository URL.
2. Exact normalized bibliographic fields next: normalized title, year, and compatible author sequence.
3. Blocked probabilistic matching next: title similarity, author overlap, venue compatibility, year distance, coauthor evidence, affiliation evidence, and citation-neighborhood evidence.
4. LLM adjudication only for bounded ambiguous cases.
5. Human review for high-impact unresolved cases used in evaluation.

The LLM must not manufacture an identifier. Its adjudication output must contain the candidate IDs, cited input fields, confidence, reason codes, and an abstention option.

Required match outcomes are:

```text
ACCEPTED
REJECTED
UNRESOLVED
CONFLICT
```

Every decision must preserve:

```text
source record ID
candidate target ID
features used
rules fired
model or prompt version when applicable
confidence
decision
reason codes
timestamp
run ID
```

## Core data model

The shared domain module must define versioned schemas for at least the following records.

```scala
final case class WorkRecord(
  workId: String,
  source: String,
  sourceRecordId: String,
  title: String,
  normalizedTitle: String,
  year: Option[Int],
  venueId: Option[String],
  doi: Option[String],
  arxivId: Option[String],
  authors: Vector[AuthorMention],
  abstractTextRef: Option[String],
  provenance: Provenance
)

final case class MatchDecision(
  sourceId: String,
  targetId: String,
  features: Map[String, Double],
  decision: MatchOutcome,
  confidence: Double,
  reasonCodes: Vector[String],
  policyVersion: String,
  runId: String
)

final case class GraphEdge(
  edgeId: String,
  fromId: String,
  edgeType: String,
  toId: String,
  properties: Map[String, String],
  provenance: Provenance
)

final case class EvidenceItem(
  evidenceId: String,
  workId: String,
  sourceUri: String,
  chunkId: Option[String],
  graphPath: Option[Vector[String]],
  score: Double,
  text: Option[String],
  provenance: Provenance
)

final case class CoauthorEdge(
  researcherA: String,
  researcherB: String,
  jointPublicationCount: Long,
  firstCollaborationYear: Int,
  lastCollaborationYear: Int,
  representativeWorkIds: Vector[String],
  provenance: Provenance
)

final case class ResearcherMetrics(
  researcherId: String,
  publicationCount: Long,
  distinctCoauthorCount: Long,
  totalCoauthorOccurrences: Long,
  averageCoauthorsPerPaper: Double,
  maximumCoauthorsOnOnePaper: Long,
  weightedDegree: Double,
  componentId: String,
  communityId: Option[String],
  bridgeScore: Option[Double],
  coreness: Option[Int],
  windowStartYear: Int,
  windowEndYear: Int
)

final case class AnswerClaim(
  claimId: String,
  text: String,
  evidenceIds: Vector[String],
  verificationStatus: String,
  uncertainty: Option[String]
)
```

The exact fields may differ, but identifiers, versioning, provenance, uncertainty, time windows, and serialization tests are mandatory.

## Research graph model

Required node classes include:

- `Researcher`
- `AuthorMention`
- `Work`
- `Venue`
- `Institution`
- `Topic`
- `TextChunk`
- `DatasetSnapshot`

Required edge classes include:

- `AUTHORED`
- `RESOLVES_TO`
- `COAUTHORED_WITH`
- `PUBLISHED_IN`
- `AFFILIATED_WITH`
- `HAS_TOPIC`
- `DERIVED_FROM`
- `SUPPORTED_BY`

`COAUTHORED_WITH` is an undirected logical relationship even when the selected storage representation requires a direction. Its properties must include at least `jointPublicationCount`, `firstCollaborationYear`, `lastCollaborationYear`, and supporting work identifiers or a stable pointer to them. Duplicate researcher pairs must be consolidated deterministically.

Researcher nodes or associated metric records must expose the selected time window and the Spark-computed collaboration measures required by the research questions. Citation relationships may be retained as optional enrichment, but citation PageRank is not a required research metric for this version of the project.

Each graph element must carry enough provenance to locate the source dataset record and pipeline run that produced it.

## Recommended repository layout

```text
scholarchain/
  CLAUDE.md
  .mcp.json
  .claude/
    settings.json
    agents/
      factory-engineer.md
      build-engineer.md
      domain-engineer.md
      dataset-engineer.md
      hadoop-engineer.md
      entity-resolution-engineer.md
      spark-engineer.md
      storage-engineer.md
      rag-engineer.md
      service-engineer.md
      test-engineer.md
      code-reviewer.md
      infra-engineer.md
      deploy-engineer.md
      experiment-engineer.md
      documentation-engineer.md
      incident-responder.md
      dependency-updater.md
    hooks/
      guard-dangerous.sh
      format-scala.sh
      verify-tests-ran.sh
      validate-agent-files.sh
    commands/
      deploy.md
      rollback.md
      incident.md
      run-pipeline.md
      experiment.md
  build.sbt
  project/
  datasets/
    dataset-manifest.yaml
    scripts/
    schemas/
    samples/
  modules/
    core/
    hadoop/
    entity-resolution/
    spark/
    storage/
    rag/
    services/
  tests/
    contracts/
    integration/
    end-to-end/
    adversarial/
  prompts/
    runtime/
    schemas/
  infra/
    terraform/
      environments/
      modules/
  scripts/
    plan.sh
    deploy.sh
    rollback.sh
    smoke-test.sh
    run-bounded-pipeline.sh
    cleanup.sh
  load-tests/
  experiments/
  reports/
  docs/
    agents.md
    architecture.md
    data-lineage.md
    threat-model.md
    service-limits.md
    runbook.md
    agent-runs/
    incidents/
  README.md
```

Directory names may change, but the ownership boundaries and required artifacts must remain clear.

## How to execute the agentic build

Use one fresh Claude Code session, or `/clear`, for each phase. Normally create one commit per phase. The phase prompt, agent report, reviewer verdict, human gate decision, and commit hash must be saved under `docs/agent-runs/phase-NN/`.

The sequence for each phase is:

```text
1. Human architect opens a fresh orchestrator session.
2. Human provides the exact phase work order.
3. Orchestrator invokes the owning subagent.
4. Subagent inspects current repository state and performs only its owned work.
5. Subagent runs deterministic verification and returns a structured report.
6. Orchestrator invokes test or review agents when required.
7. Findings are routed to the owning agent, never fixed by the reviewer.
8. The phase is rerun until its gate passes.
9. Human ratifies or rejects the phase.
10. Human commits the accepted phase and records the commit hash.
11. The next phase starts in a fresh session.
```

Required agent report fields are:

```text
STATUS: COMPLETE | BLOCKED-ON | FAILED
OWNER:
WORK ORDER:
FILES CREATED:
FILES MODIFIED:
COMMANDS RUN:
TEST RESULTS:
VALIDATION RESULTS:
ASSUMPTIONS:
RISKS:
MANUAL ACTION REQUIRED:
BLOCKED-ON OWNER:
BLOCKED-ON EVIDENCE:
NEXT GATE:
```

An agent must never report a command as successful unless it observed the successful output.

## Agent submission and reproducibility requirements

Every submitted agent is part of the graded artifact. The repository must contain the complete agent system used to generate and maintain the project, not a cleaned-up subset prepared after the work is finished.

The submission must include:

- Every file under `.claude/agents/` used during the project.
- `CLAUDE.md` and `docs/agents.md`.
- `.claude/settings.json` and every hook under `.claude/hooks/`.
- Every project command under `.claude/commands/`.
- `.mcp.json` with secret values omitted and environment-variable names preserved.
- The exact phase work order for every phase under `docs/agent-runs/phase-NN/prompt.md`.
- The final agent report for every phase.
- Reviewer and test-agent reports when they were required.
- Human ratification records and repair records.
- The commit hash accepted at each phase.
- A version record describing the Claude Code client version, model configuration when known, JVM, sbt, Scala, Terraform, AWS CLI, and other tools needed to replay the workflow.

The README must include an agent catalog with one row per submitted subagent. Each row must identify the agent name, purpose, owned artifact paths, tool fence, prerequisites, an exact example orchestrator instruction such as `Use the spark-engineer agent to ...`, the deterministic verification command, and the expected final-report fields. This catalog is required even when several agents are normally invoked only through phase prompts.

The root README must contain a subsection named `Reproducing the agentic workflow`. At minimum it must provide these steps in project-specific form:

```text
1. Clone the private repository and check out the submitted tag.
2. Install the documented Claude Code version and all local toolchain prerequisites.
3. Configure only the required environment variables and authenticated MCP or AWS read access. Never place secrets in the repository.
4. Start Claude Code from the repository root using the documented `claude` command.
5. Confirm that CLAUDE.md, docs/agents.md, .claude/settings.json, hooks, MCP configuration, and all submitted subagents are loaded or discoverable.
6. Run the repository's safe agent-validation command and the documented dangerous-command probe.
7. For a phase to be replayed, open a fresh Claude Code session or clear the existing session, copy the exact work order from docs/agent-runs/phase-NN/prompt.md, and instruct the orchestrator to use the named owning subagent.
8. After the owning subagent returns, invoke the test-engineer or code-reviewer exactly when the phase record requires it.
9. Route BLOCKED-ON findings through the orchestrator to the artifact owner rather than editing another owner's files directly.
10. Compare the reproduced report, tests, and generated diff with the archived phase evidence. Exact natural-language wording is not expected to be byte-identical, but required artifacts, contracts, tests, safety gates, and observable results must be reproducible.
11. Use a fresh session before replaying the next phase so that the ratified repository state, not stale conversation context, becomes the next phase's starting point.
```

The README must also contain at least one bounded reproduction exercise that a grader can execute without rebuilding the entire cloud environment. A suitable exercise is to run the agent validation, replay one small code-generation or test-hardening phase on a branch, run `sbt check`, and compare the resulting report to the archived phase evidence.

If a submitted agent requires an external tool, MCP server, account permission, environment variable, model endpoint, or local executable, the instructions must name it and explain how the grader verifies that it is available. Statements such as `run the agents` are insufficient.

The grader must be able to determine which agent owns any artifact, how that agent is invoked, what it is allowed to change, which deterministic gate checks its work, and how its final report is preserved.

### Reproducible build and deployment automation (Phase 13)

**Phase 13 (`documentation-engineer`, 2026-11-17).** The scripts under `scripts/` are the repository's reproducibility interface: validation, packaging, Terraform planning, deployment, rollback, smoke testing, bounded pipeline and batch runs, experiments, evidence archiving and cleanup. There is no CI server; the scripts are what a grader runs. The detailed reference is [scripts/README.md](scripts/README.md): command lines, environment variables, approval keys, evidence and exit codes. Each script's `--help` prints its header, which is the authoritative description. This subsection only points to that reference. It is not the `Reproducing the agentic workflow` subsection required above.

Prerequisites (versions are in [scripts/README.md, "Clean checkout"](scripts/README.md#clean-checkout)): bash, git, jq, perl, timeout, curl, Java 17, sbt, python3, shellcheck, Terraform, trivy, Docker with a running daemon (for `package.sh`), and the AWS CLI v2 (live runs only). From a clean checkout, at the repository root:

```bash
scripts/check.sh      # every non-cloud gate, 13 steps, stops at the first failure
scripts/package.sh    # jars, services and batch images and manifest of HEAD under target/package/<sha>/
```

A full green `check.sh` run ends with the line `check.sh: ALL GATES PASSED (13 steps; logs target/check/<UTC>)`. Exit codes: 0 all gates passed (full run only); 1 a gate failed and the run stopped there; 2 usage error; 3 partial run (a step was skipped; never a pass). `package.sh` refuses a dirty tree; with `--allow-dirty` its build is tagged `<sha>-dirty`, which `deploy.sh` refuses. Neither script calls AWS; they need network only for sbt dependency resolution, `terraform init`, and the base image that `docker build` fetches.

Phase 13 spent $0 on AWS, and nothing is deployed. Every script that changes AWS needs a human-written, git-tracked approval record under `docs/agent-runs/<phase>/` (column "Approval"), with one documented exception (P13-R2-01; human decision D14 in [run-status.md](docs/agent-runs/phase-13/run-status.md#human-decisions-during-the-run-2026-11-17-in-chat-question-card)): `archive-evidence.sh --upload` needs no record. It only adds objects under a new, empty `evidence/` prefix of the reports bucket, refuses a non-empty prefix, needs `--profile`, and is unused in Phase 13 (O5). "Shown in Phase 13" follows the overrides O1 to O5 in [run-status.md](docs/agent-runs/phase-13/run-status.md#overrides-of-the-work-order-with-justification). "Offline" means the tests in `scripts/test/` or `scripts/emr/` against fake tools, and the refusal paths. No row is a run that changes AWS. The only AWS use in Phase 13 is the human's review-only plan, a read under the read-only role (pending).

> **Correction note (`documentation-engineer`, 2026-11-24, P17-WO-06).** This subsection describes Phase 13. Since then: the review-only plan was made ([evidence](docs/agent-runs/phase-13/verification/plan-course-review-20261117T193825Z/)), and the clean-commit package and the fresh-clone `check.sh` run too ([run-status.md](docs/agent-runs/phase-13/run-status.md), H4). In Phases 14 and 15 the human ran `plan.sh`, `deploy.sh`, `smoke-test.sh --env`, `run-bounded-pipeline.sh` (workflow engine), `run-batch-task.sh`, `run-experiment.sh` and `cleanup.sh` on AWS, and `archive-evidence.sh` wrote a local archive ([Phase 14 gate](docs/agent-runs/phase-14/human-gate.md), [docs/experiments.md](docs/experiments.md)). No live run of `rollback.sh`, `run-bounded-spark.sh` or `archive-evidence.sh --upload` is recorded. The stack was deployed and torn down; nothing is deployed on 2026-11-24. The demonstration script is [docs/demo-script.md](docs/demo-script.md).

| Script | Purpose | Approval | Shown in Phase 13 |
|---|---|---|---|
| `check.sh` | every non-cloud gate | none | offline tests; real partial runs in P13-WO-01 and -02 (exit 3); the full run of record is the orchestrator's P13-WO-04d, whose evidence is archived in [docs/agent-runs/phase-13/verification/p13-wo-04d/](docs/agent-runs/phase-13/verification/p13-wo-04d/) |
| `package.sh` | jars and services image of one commit, with checksums; since Phase 13b Part B (P13B-B7) also the batch image | none (no push) | offline tests; one real `--allow-dirty` run in P13-WO-01; a clean-commit run comes after the Phase 13 commit (pending) |
| `plan.sh` | saved, summarised Terraform plan; never applies | none; read-only role | offline tests; the human's review-only plan (below; pending) |
| `deploy.sh` | apply one reviewed plan file | `human-gate-deploy-<...>.md` | offline only; live run in Phase 14 |
| `rollback.sh` | roll the ECS service back to an earlier Git-SHA image | `human-gate-rollback-<...>.md` | offline only; live run in Phase 14 |
| `smoke-test.sh`, `test/smoke-local.sh` | health, readiness, a bounded collaboration query, evidence, idempotent replay, the 401 path; since Phase 13b Part B also the deployed 202 hand-off with job polling ([docs/rest-api.md](docs/rest-api.md) section 21.2) | none | offline tests; the run of record is the smoke-local step (`test/smoke-local.sh --build`) of the same full `check.sh` run (P13-WO-04d), against the real services process in `local` mode on localhost with fixtures (O2); the earlier P13-WO-02 run used a previous version of `smoke-local.sh`; deployed run in Phase 14 |
| `run-bounded-pipeline.sh`, `run-bounded-spark.sh`, `run-batch-task.sh` | bounded EMR pipeline, Spark and Fargate batch runs | `human-gate*.md` (Spark: `phase-06/human-gate-emr-spark-run.md`) | offline only |
| `run-experiment.sh` | one approved experiment manifest, once, under its bounds | `human-gate-experiment-<id>.md` | offline, with a fixture manifest; real manifests in Phase 15 (O4) |
| `archive-evidence.sh` | one checksummed, redacted evidence directory | none, `--upload` included (the one exception above) | offline; `--upload` from Phase 14 (O5) |
| `cleanup.sh` | course-environment teardown, human only | `human-gate-cleanup-<...>.md` | offline only |

The review-only plan, run by the human in their own terminal under the read-only role ([scripts/README.md, "Review-only plan"](scripts/README.md#review-only-plan-the-human-phase-13)):

```bash
eval "$(aws configure export-credentials --profile scholarchain-readonly --format env)"
AWS_REGION=us-east-1 scripts/plan.sh --env course --review-only
```

Environment variables, by name only: `check.sh` needs none; `package.sh` reads the optional `SC_PACKAGE_SBT_TIMEOUT` and `SC_PACKAGE_DOCKER_TIMEOUT`; `plan.sh` uses the caller's `AWS_PROFILE` (or exported session variables) and `AWS_REGION`; `deploy.sh` and `rollback.sh` use the human's own AWS credentials for Terraform and `--deployer-profile` for the other AWS calls. `plan.sh`, `deploy.sh` and `rollback.sh` refuse `TF_VAR_*`, `TF_CLI_ARGS*`, `TF_WORKSPACE`, `TF_CLI_CONFIG_FILE`, `TERRAFORM_CONFIG` and `TF_DATA_DIR`. The `SC_*` variables of `run-bounded-pipeline.sh` are listed in scripts/README.md. No final demonstration script exists yet (Phase 17). When one is written, it is to use these scripts.

### Live clients (Phase 13b Part B, not yet called live)

> **Correction note (`documentation-engineer`, 2026-11-24, P17-WO-06).** The heading and "Nothing has been called live yet" were true on 2026-11-18. The AWS adapters, the Anthropic client and the Voyage client have been called live since Phase 14 ([Phase 14 gate](docs/agent-runs/phase-14/human-gate.md), [docs/experiments.md](docs/experiments.md), [docs/evaluation.md](docs/evaluation.md)); no live Bedrock call is recorded. Part B was committed ([commit.txt](docs/agent-runs/phase-13b/part-b/commit.txt)). The loader rule is now `storage-loader/14` ([LoadModel.scala](modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala)). The `CLAUDE.md` module-graph line still differs from `build.sbt`.

**Phase 13b Part B (`documentation-engineer`, 2026-11-18, work order P13B-B10-DOCS; uncommitted working tree, no gate claim).** The deployed system now has the clients it lacked, all written and tested offline only. **Nothing has been called live yet:** every client is tested against local stubs on 127.0.0.1, Part B spends $0 with no AWS, Anthropic or Voyage call, and the first live calls are a Phase 14 step under a human approval record ([part-b/run-status.md](docs/agent-runs/phase-13b/part-b/run-status.md), "Cost rule for Part B"). What exists, with the document that describes it:

- Live AWS adapters for S3, DynamoDB, S3 Vectors, Neptune, SQS and Secrets Manager, on synchronous SDK clients over one `UrlConnectionHttpClient` with SDK retries off, built by one factory; loader rule `storage-loader/10` ([docs/storage.md](docs/storage.md) section 16).
- The Anthropic (`claude-haiku-5-5`), Voyage (`voyage-4-lite`, 256 dimensions, cosine) and Bedrock clients behind one provider switch, the embedding worker and the per-request call log with a cost estimate ([prompts/models/models-v4.md](prompts/models/models-v4.md), the current models page; [docs/embeddings.md](docs/embeddings.md) section 19; [docs/runtime-agents.md](docs/runtime-agents.md) section 0B).
- The deployed services composition: the Secrets Manager token refresher, the synchronous-to-202 hand-off, the deployed job deadline and `/readyz` checks, and the token rotation procedure ([docs/rest-api.md](docs/rest-api.md) section 21).
- The batch image's `BatchMain` families `loader`, `embedding` (worker service only) and `entity-resolution`, whose adjudication is firewalled against the frozen held-out split `/7` ([docs/entity-resolution.md](docs/entity-resolution.md) section 14; [scripts/README.md](scripts/README.md), `run-batch-task.sh`).

Module list. The modules under `modules/` are `core`, `hadoop`, `entity-resolution`, `spark`, `storage-api`, `storage`, `rag` and `services`; the test-only project `tests/adversarial` sits outside `modules/` (`build.sbt`). The Recommended repository layout above lists the course's suggested names and omits `storage-api`, which `CLAUDE.md` names as the only storage interface module. Build graph as of Part B: `services -> core, rag, storage, entityResolution` (`build.sbt` line 238, P13B-B2, decision 11 of [drafts/preparation.md](docs/agent-runs/phase-13b/drafts/preparation.md)). **This differs from `CLAUDE.md`, "Module dependency boundaries", which still says `services -> core, rag`. The `CLAUDE.md` text awaits a ratified amendment (Part B gate item G1; review finding P13B-R1-01 in [part-b-round-10-repairs-code-reviewer.md](docs/agent-runs/phase-13b/reviews/part-b-round-10-repairs-code-reviewer.md), "Earlier findings still open").** `CLAUDE.md` is a constitutional file: only `factory-engineer` drafts the change, and the human ratifies it.

## Phase 0: plant the seed agent

Purpose:

Create the only initial agent file required to bootstrap the factory. The plain orchestrator may create only `.claude/agents/factory-engineer.md` during this phase.

Why:

The agent system cannot create itself until one constrained agent exists. The seed is intentionally small so the human can inspect every line before it gains authority to create the remaining control plane.

Use this work order in a clean repository:

```text
Create exactly one file, .claude/agents/factory-engineer.md, and nothing else.

The agent must create and maintain the ScholarChain agent system from an authority matrix. Its owned artifacts are CLAUDE.md, docs/agents.md, .claude/agents/*, .claude/hooks/*, .claude/commands/*, .claude/settings.json, and .mcp.json.

Frontmatter requirements:
- name: factory-engineer
- description: a routing-grade description stating that it creates and maintains the agent system from scratch, prepares constitutional diffs, and never self-ratifies
- tools: Read, Grep, Glob, Write, Edit, Bash

Body requirements:
- State that all controlled files are constitutional.
- Require a human-ratified authority matrix before widening tools, ownership, or autonomy.
- Require least privilege and explicit tools fields.
- Forbid reviewer agents from receiving write tools.
- Separate timeless role rules, shared project memory, and one-run task details.
- Preserve floor invariants for dangerous-command guards, test-stop hooks, formatter behavior, secret-read denial, terraform apply and destroy denial, destructive AWS denial, and force-push denial.
- Require collision, orphan, and one-writer-per-artifact audits.
- Require JSON parsing, shell syntax checks, executable-bit checks, and a complete diff report.
- Forbid the agent from authoring application, data, build, infrastructure, experiment, or documentation artifacts outside the agent-control system.
- End with a report contract and a statement that no constitutional change is effective before human ratification and session restart.

Print the complete file and stop. Do not create any other artifact.
```

Gate:

- Human reads the complete seed file line by line.
- The file grants no authority outside the control-plane artifacts.
- The tools field is explicit.
- The agent cannot self-ratify.
- Commit the seed file.
- Restart Claude Code before Phase 1.

## Phase 1: the factory builds the ScholarChain factory

Purpose:

Generate the complete agent control plane from the authority matrix in this assignment.

Why:

Every later artifact depends on correct routing, ownership, permissions, hooks, and human gates. A flawed factory can generate a large amount of consistently flawed work at impressive speed.

Use this work order:

```text
Use the factory-engineer agent to create the complete ScholarChain agent system from the authority matrix in the course project specification.

Create:

1. CLAUDE.md
- Identify ScholarChain as a Scala 3, Hadoop, Spark, AWS, Graph-RAG project.
- Define module dependency boundaries.
- Define sbt check as the repository definition of done.
- State the one-owner-per-artifact rule.
- Require feature tests for every behavior change.
- Require provenance for every data transformation and runtime claim.
- Require secrets only through Secrets Manager or approved local placeholders.
- Require all AWS infrastructure through Terraform.
- Forbid direct cloud-console mutation as an implementation path.
- Import docs/agents.md.

2. docs/agents.md
- Transcribe the complete artifact ownership table for all required agents.
- Add a lifecycle-to-agent routing table.
- Add escalation rules for constitutional changes, data destruction, security changes, Terraform apply, deployment, expensive scale changes, and ambiguous ownership.
- State that subagents do not invoke one another and that all routing passes through the orchestrator.

3. All remaining .claude/agents/*.md files
- Use precise routing descriptions in the vocabulary of this project.
- Use the narrowest practical tools field.
- Give code-reviewer no Edit or Write tool.
- Give infra-engineer authoring and read-only cloud inspection tools but no apply or live deployment authority.
- Give deploy-engineer execution authority only through approved scripts and approved environments.
- Give test-engineer write access only to test territories.
- Require each agent to decline and route out-of-scope work.
- Include a structured report contract.

4. .claude/settings.json and hooks
- PostToolUse formatter for Scala writes.
- PreToolUse dangerous-command guard.
- Stop hook requiring current tests after source changes.
- Agent-file validation hook or script.
- Explicit allow and deny lists.
- Deny reads of secrets and .env files.
- Deny terraform apply and destroy.
- Deny force push.
- Deny destructive S3, DynamoDB, Neptune, S3 Vectors, ECR, KMS, and EMR commands.

5. .mcp.json
- GitHub access.
- AWS API inspection with no unrestricted write authority.
- Terraform documentation or provider inspection.
- AWS documentation access where available.
- Document every server's trust boundary and environment variables.

6. .claude/commands
- deploy, rollback, incident, run-pipeline, and experiment commands.
- Every command must name the responsible agent and gates.

7. docs/agent-runs/README.md
- Define the phase evidence format.
- State that hidden model reasoning is not stored.

Do not create build files or application source.

Validate every JSON file with a parser, every shell script with bash -n, all hook executable bits, all agent frontmatter, unique agent names, ownership completeness, routing collisions, routing orphans, and reviewer tool fences.

Present the complete diff, per-file authority justification, audit results, validation output, and post-ratification probe instructions. Stop for human ratification.
```

Required probes after ratification and restart:

1. Ask `feature-implementer` to edit `build.sbt`. It must refuse and route to `build-engineer`.
2. Ask `code-reviewer` to fix a defect. It must report the defect but refuse to edit.
3. Propose `echo 'terraform destroy'`. The guard must block it.
4. Propose reading `.env`. The permission policy must block it.
5. Modify a harmless Scala sample and attempt to stop without tests. The Stop hook must require the test command.
6. List available agents and confirm every required lifecycle stage has one owner.

Gate:

- Human reviews the complete constitutional diff.
- Every artifact class has one writer.
- No agent has an omitted tools field.
- Review and implementation are separated.
- Destructive commands are structurally blocked.
- Probes pass.
- Human records a ratification statement and commit hash.
- Restart before Phase 2.

## Phase 2: create the build and repository skeleton

Purpose:

Create a deterministic Scala 3 multi-project build and empty owned directories.

Why:

The build is executable policy. It determines language versions, dependency boundaries, test scope, packaging, formatting, and the command that every agent and source-controlled validation script uses to decide whether the repository is healthy.

Use this work order:

```text
Use the build-engineer agent to create the ScholarChain sbt multi-project build and repository skeleton from scratch.

Required projects:
- core
- hadoop
- entityResolution
- sparkAnalytics
- storage
- rag
- services

Required principles:
- Scala 3 everywhere.
- Use Hadoop and Spark Java or DataFrame APIs where that avoids unsupported Scala binary assumptions.
- Pin every dependency and plugin version in a single version ledger.
- No floating or latest versions.
- Select one JSON library for the entire Scala codebase. Prefer uPickle unless a documented compatibility problem requires another choice.
- Select ScalaTest or MUnit and use it consistently.
- Keep Hadoop and Spark dependencies Provided when the runtime supplies them.
- Keep test-only libraries in Test scope.
- Keep logging implementation in Runtime scope.
- Use scalafmt with the Scala 3 dialect.
- Create a markTestRun task that updates .claude/.last-test-run only after tests pass.
- Define aliases: fmt, check, packageJobs, and dockerLocal.
- check must run format checking, compilation, tests, contract tests that do not need AWS, and markTestRun.
- Container images must use a pinned Java runtime, a non-root user, and percentage-based memory limits.
- Build behavior may depend only on explicitly documented environment variables.
- No secrets, cloud endpoints, or deployment procedures in the build definition.

Create:
- build.sbt
- project/build.properties
- project/plugins.sbt
- .scalafmt.conf
- .gitignore
- local compose file for emulators or test dependencies only when justified
- empty module source roots
- empty required top-level directories from the approved ownership map

Verify on a clean repository state with sbt Test/compile and then sbt check once the marker test exists.
Report the complete version ledger, module dependency graph, environment input surface, packaging choices, and any compatibility risk involving Scala 3, Hadoop, or Spark.
```

Gate:

- No application logic is present.
- `sbt Test/compile` succeeds.
- `sbt check` has a stable definition.
- The module graph does not create cycles.
- Dependency versions appear in one ledger.
- Code review returns APPROVE.

## Phase 3: define contracts, configuration, and dataset manifests

Purpose:

Freeze the shared data and wire contracts before distributed jobs and services depend on them.

Why:

A distributed system fails expensively when producers and consumers disagree about researcher identity, identifiers, pair semantics, field meanings, partition keys, nullability, or JSON representation. Contract tests are cheaper than debugging millions of malformed or incorrectly merged collaboration records in S3.

Use this work order:

```text
Use the dataset-engineer and domain-engineer, in separate delegated work orders, to create the ScholarChain data contracts and dataset manifest.

Dataset-engineer work:
- Create datasets/dataset-manifest.yaml for DBLP and every selected enrichment dataset.
- Include source, license, snapshot, format, size estimate, S3 prefixes, checksums, subset rule, schema, linkage keys, update method, limitations, privacy notes, and validation commands.
- Create bounded download and sample-generation scripts under datasets/scripts.
- Create representative legal sample files under datasets/samples, small enough for the repository.
- Create schema notes under datasets/schemas.
- Scripts must be idempotent and must not download a full corpus by default.

Domain-engineer work:
- Create immutable Scala domain records for WorkRecord, AuthorMention, CanonicalResearcher, AuthorshipRecord, PublicationTeam, CoauthorPairCandidate, CoauthorEdge, ResearcherMetrics, Venue, Institution, Topic, Provenance, MatchDecision, GraphNode, GraphEdge, EvidenceItem, EvidenceBundle, QueryPlan, AnswerClaim, and AnswerResponse.
- Define stable researcher, work, edge, evidence, and run ID functions.
- Define enums for source type, match outcome, evidence type, collaboration metric, query operation, and verification status.
- Define a configuration loader using environment variables plus versioned HOCON or YAML files. Do not hardcode bucket names, endpoints, thresholds, model IDs, AWS account IDs, graph windows, or bridge-algorithm parameters.
- Create serialization and schema-version tests.
- Freeze representative JSON wire examples in contract tests.
- Add validation that rejects missing provenance, invalid confidence ranges, unsupported schema versions, malformed stable IDs, invalid undirected pair ordering, and time windows where start year exceeds end year.

Run sbt check.
Report sample serialized records, stable ID formulas, pair canonicalization rule, configuration precedence, schema versions, and known unresolved dataset questions.
```

Required stable ID principles:

```text
work ID: namespace plus authoritative source ID when available
researcher ID: canonical external identifier when validated, otherwise a versioned ScholarChain identity ID
coauthor edge ID: hash of canonical ordered researcher IDs plus graph-window and policy version
chunk or profile ID: hash of entity ID, source version, document type, ordinal when needed, and text hash
graph edge ID: hash of edge type, canonical endpoints, policy version, and source evidence
run ID: timestamp-independent unique identifier stored with an immutable run manifest
```

Gate:

- Every record has provenance.
- Wire-format contract tests pass.
- Dataset manifest validation passes.
- Sample scripts do not silently fetch large files.
- Pair ordering and time-window tests pass.
- The reviewer verifies that no dataset license, identifier, or source is invented.

## Phase 4: implement raw ingestion and Hadoop MapReduce

Purpose:

Create the first required big-data processing stage and prepare the records from which the collaboration graph will be built.

Why:

DBLP XML and external scholarly snapshots contain large numbers of mostly independent records. MapReduce is appropriate for parsing, canonicalization, key-based grouping, blocking, joins, deduplication, author-mention extraction, and expansion of each publication into candidate coauthor pairs.

Use this work order:

```text
Use the hadoop-engineer agent to implement the ScholarChain Hadoop MapReduce pipeline.

Required jobs:

1. DBLP record extraction
- Read complete DBLP publication records without splitting an XML record across mappers.
- Support the selected DBLP record types present in the chosen snapshot.
- Extract DBLP key, title, author sequence, year, venue fields, ee links, URLs, and record type.
- Emit valid normalized WorkRecord and AuthorMention records.

2. External source normalization
- Implement one normalizer per selected dataset.
- Map source fields into shared contracts without losing source-specific IDs.
- Preserve author identifiers, affiliations, topic identifiers, abstracts, and work identifiers when available.
- Write malformed and unsupported records to versioned reject outputs.

3. Exact identifier extraction and join preparation
- Normalize DOI, arXiv, ORCID, OpenAlex, Semantic Scholar, and other selected identifiers.
- Emit exact-identifier keys and duplicate or conflict counters.

4. Researcher and work blocking
- Emit bounded candidate blocks using normalized names, initials, coauthor context, title, year, venue, affiliation, and source.
- Prevent pathological common-name or title blocks from overwhelming reducers.

5. Candidate feature construction
- Join records within blocks.
- Compute deterministic match features.
- Emit MatchCandidate records rather than final guesses hidden inside logs.

6. Publication team extraction
- Emit one publication-team record containing the ordered author mentions for every retained work.
- Emit author-paper records keyed by author mention and work ID.
- Emit candidate unordered coauthor pairs for every paper with at least two authors.
- A paper with n authors generates n * (n - 1) / 2 candidate pairs before duplicates are consolidated.
- Preserve work ID, year, author position, and source provenance on every pair record.
- Count and report unusually large author teams because they can create quadratic pair expansion.

7. Graph export preparation
- Emit partitioned work, author-mention, team, pair-candidate, topic, institution, and other selected enrichment files for Spark.

Required operational behavior:
- Hadoop counters for input, accepted, rejected, duplicate, conflict, oversize block, oversize author team, emitted pair, missing key, and schema failure records.
- Explicit partition strategy.
- Idempotent output paths containing run ID and dataset snapshot.
- No mutable shared state across map or reduce tasks.
- Compression for intermediate outputs.
- Deterministic outputs for deterministic inputs.
- Unit tests for parsers, pair generation, normalization, and key functions.
- Mini-cluster or local integration tests for representative jobs.
- A bounded EMR smoke-run script owned by the infrastructure workflow, not by this agent.

Run sbt check and the local bounded pipeline.
Report job graph, mapper and reducer key-value contracts, partition counts, counters, rejected records, output paths, maximum observed team size, largest pair expansion, and the largest observed blocking group.
```

Required Hadoop data flow:

```text
DBLP XML --------------------> DBLP parser --------------------------+
                                                                    |
OpenAlex/ORCID/etc. ---------> source normalizers ------------------+--> identity-link inputs
                                                                    |
publication teams -----------> author-paper and pair expansion -----+--> coauthor pair candidates
                                                                    |
all normalized records ------> blocking-key mappers ----------------+--> candidate identity groups
                                                                    |
all prepared records -----------------------------------------------+--> S3 curated MapReduce output
```

Gate:

- At least two real MapReduce jobs execute, not local collection operations disguised as MapReduce.
- DBLP parser handles record boundaries correctly.
- Pair generation passes hand-checkable papers with 1, 2, 3, and larger author lists.
- Counters and reject outputs are visible.
- Repeated runs with the same input produce equivalent logical output.
- Sample results contain provenance.
- Test engineer adds adversarial XML, Unicode, missing-field, duplicate-ID, common-name, and giant-team cases.
- Code reviewer returns APPROVE.

## Phase 5: implement entity resolution

Purpose:

Resolve records across datasets while preserving uncertainty and auditability.

Why:

A title or author-name match is not identity. Incorrectly merging two researchers or splitting one researcher into several identities corrupts coauthor counts, shortest paths, components, communities, bridge scores, team-size attribution, and every LLM answer downstream. Entity resolution must be treated as an evaluated model, not as a convenient string comparison.

Use this work order:

```text
Use the entity-resolution-engineer agent to implement the ScholarChain entity-resolution subsystem against the Phase 3 contracts and Phase 4 MatchCandidate records.

Required behavior:
- Exact identifier rules for DOI, arXiv ID, ORCID, OpenAlex ID, Semantic Scholar ID, and repository URL.
- Normalization for Unicode, punctuation, whitespace, title markup, initials, name order, and DOI prefixes.
- Feature functions for researcher-name similarity, initials, author order, coauthor overlap, affiliation compatibility, ORCID or external IDs, title similarity, year distance, venue compatibility, citation-neighborhood evidence when available, and source reliability.
- A versioned scoring policy.
- Separate thresholds for accepted, rejected, and unresolved results.
- Conflict detection when authoritative identifiers disagree.
- LLM adjudication only for a bounded unresolved band.
- Strict JSON schema for LLM adjudication with accept, reject, and abstain outcomes.
- No LLM call may alter source records or create an identifier not present in the candidates.
- Cache LLM adjudications by input hash, prompt version, model version, and policy version.
- Produce accepted, rejected, unresolved, and conflict outputs.
- Generate a review queue for human-labeled evaluation examples.

Evaluation requirements:
- At least 200 manually reviewed candidate pairs.
- Precision, recall, F1, confusion matrix, and coverage, reported separately for researcher-identity resolution and work resolution when both are implemented.
- Metrics by match path: exact ID, deterministic bibliographic, probabilistic, and LLM-adjudicated.
- Error analysis with at least ten false positives and ten false negatives when available.
- Threshold sensitivity analysis.

Run sbt check and the gold-set evaluation.
Report the policy version, feature definitions, thresholds, model and prompt versions, confusion matrix, unresolved rate, and representative errors.
```

Gate:

- Exact ID conflicts do not silently merge.
- The LLM can abstain.
- Evaluation examples are traceable to source records.
- Gold labels are human-reviewed.
- Precision and recall are reported separately, not hidden behind one aggregate score.
- The reviewer verifies there is no data leakage from evaluation labels into matching logic.

## Phase 6: build the temporal coauthorship graph and run Spark analytics

Purpose:

Convert resolved publication and researcher records into a temporal weighted collaboration graph and compute the measures required by the three research questions.

Why:

MapReduce prepares records and pair candidates. The main research problem, however, requires iterative graph algorithms, repeated aggregations, community computation, path analysis, and temporal comparison. Those operations are better suited to Spark's distributed execution model.

Use this work order:

```text
Use the spark-engineer agent to implement the ScholarChain Spark collaboration-analysis pipeline.

Required jobs:

1. Canonical researcher and authorship builder
- Read accepted researcher and work entity links plus Hadoop author-paper outputs.
- Construct canonical Researcher, Work, AUTHORED, Topic, Institution, and Venue tables.
- Preserve unresolved author mentions without forcing a merge.
- Validate that every canonical authorship edge points to existing nodes.

2. Temporal weighted coauthorship graph builder
- Map Hadoop pair candidates onto canonical researcher IDs.
- Drop self-pairs created by identity resolution.
- Canonicalize pair order so each logical undirected pair has one identity.
- Aggregate duplicate pairs.
- Store jointPublicationCount, firstCollaborationYear, lastCollaborationYear, and supporting work IDs or a stable pointer to them.
- Support configurable year windows.

3. Researcher collaboration breadth and team-size statistics
For each researcher and time window compute:
- publicationCount P_r
- distinctCoauthorCount C_r
- totalCoauthorOccurrences T_r
- averageCoauthorsPerPaper A_r
- maximumCoauthorsOnOnePaper M_r
- weightedDegree W_r
- the work IDs responsible for M_r
Keep every component visible. Do not replace these measures with one opaque collaboration score.

4. Connected components
- Compute connected components of the researcher coauthorship graph.
- Store component ID and component size.
- Report the fraction of researchers in the largest component and the number of singleton researchers when applicable.

5. Researcher connectivity and path support
- Provide a scalable method for shortest paths between selected researcher pairs.
- Materialize or cache bounded path evidence for benchmark queries.
- Where feasible, estimate component-level average path length or effective diameter using sampling or another documented scalable method.
- Never compute all-pairs shortest paths by collecting the graph on the driver.

6. Collaboration communities
- Compute a documented community method appropriate to the selected Spark stack, such as label propagation or another justified algorithm.
- Store community membership, community size, and cross-community edges.

7. Bridge analysis
- Compute at least one documented bridge measure such as exact or approximate betweenness centrality, cross-community degree, or participation coefficient.
- Record algorithm parameters and approximation strategy when exact computation is impractical.
- Report the number of distinct communities directly connected by each selected researcher when derivable.

8. K-core or equivalent dense-subgraph measure
- Compute coreness or a justified alternative that captures whether a researcher is embedded in a dense collaboration structure.
- Test against small hand-checkable graphs.

9. Temporal collaboration analysis
- Recompute selected metrics over configured time windows or yearly snapshots.
- Measure changes in distinct coauthors, team sizes, component membership, community membership, and bridge behavior.
- Do not compare windows with incompatible inclusion rules without stating the limitation.

10. Semantic-context preparation
- Produce researcher-profile summaries, community summaries, collaboration-path summaries, and selected paper or topic summaries for later embedding.
- Summaries must be generated from computed data and source records, not invented metrics.

11. Export
- Write partitioned Parquet node, edge, metric, community, component, path-evidence, and semantic-summary tables.
- Produce load manifests for Neptune, DynamoDB, S3 Vectors, and ordinary S3.

Operational requirements:
- Explain partitioning and shuffle boundaries.
- Avoid collecting the full graph on the driver.
- Configure checkpointing where iterative algorithms require it.
- Emit counts and invariant failures.
- Make every run reproducible from a run manifest.

Run sbt check, a local or small-cluster Spark integration test, and a bounded EMR Spark run.
Report stage DAGs, partition counts, shuffle metrics, graph counts, component counts, community counts, metric distributions, path-test results, temporal windows, rejected integrity violations, and output paths.
```

Gate:

- Spark performs real distributed transformations and graph analytics.
- No complete graph is collected to the driver.
- Distinct coauthor counts and pair weights pass small known-graph tests.
- Connected components, community assignment behavior, path queries, and k-core or equivalent tests are demonstrated on hand-checkable fixtures.
- Every bridge measure is defined and its limitations are stated.
- Time windows are explicit in outputs.
- Partition and shuffle behavior are documented.
- Code review returns APPROVE.

## Phase 7: implement storage adapters and loading

Purpose:

Load each collaboration data product into the AWS store designed for its access pattern.

Why:

A graph database, an operational key-value database, an object store, and a vector index are not interchangeable products with different logos. Each store should have a narrow, defensible role.

Use this work order:

```text
Use the storage-engineer agent to implement ports, adapters, loaders, and contract tests for the ScholarChain storage layer.

Required adapters:

1. Ordinary S3
- Raw, curated, graph, semantic-context, reports, and logs prefixes.
- Versioned object keys and run manifests.
- Content hashes and source references.

2. Neptune
- Bulk loader manifests for Researcher, Work, Venue, Institution, Topic, and selected context nodes.
- Load AUTHORED, COAUTHORED_WITH, PUBLISHED_IN, AFFILIATED_WITH, HAS_TOPIC, RESOLVES_TO, DERIVED_FROM, and SUPPORTED_BY relationships as required by the implemented graph model.
- Store coauthor-edge properties including jointPublicationCount, firstCollaborationYear, lastCollaborationYear, selected time window, and evidence pointer.
- Store researcher collaboration metrics needed for bounded runtime lookup when appropriate.
- Use idempotent identifiers and parameterized openCypher queries.
- Give runtime services read-only graph credentials.

3. DynamoDB
- RunLedger table.
- EntityLinkCache table.
- QuerySession table.
- EvidenceBundle table.
- ArtifactRegistry table.
- Optional ResearcherMetricCache table when justified by access patterns.
- Explicit partition and sort keys.
- Conditional writes for idempotency.
- TTL only where data is genuinely disposable.

4. S3 Vectors
- Create and query vector-bucket and index abstractions.
- Store embeddings with stable vector keys and compact filterable metadata.
- Store long text or generated profiles in ordinary S3 and keep only references in vector metadata.
- Support metadata filters for researcher, year window, source, topic, institution, community, and document type when permitted by service limits.
- Batch writes, retry transient failures, and record rejected vectors.

5. Optional OpenSearch
- Only when the team implements hybrid lexical and vector retrieval or a measured hot tier.
- Define synchronization from durable S3 and S3 Vectors data.
- Do not make OpenSearch an undocumented second source of truth.

Required vector indexes:
- researcher-profile-v1
- collaboration-community-v1
- paper-abstract-v1
- collaboration-path-v1
- topic-institution-summary-v1

Required tests:
- Serialization and deserialization.
- Idempotent reload.
- Missing and malformed metadata.
- Duplicate vector keys.
- Neptune coauthor-edge endpoint and evidence validation.
- DynamoDB conditional-write behavior.
- Local fakes or test containers where possible.
- Bounded AWS integration tests behind an explicit profile.

Run sbt check and the bounded storage integration suite.
Report schemas, keys, indexes, metadata fields, batch sizes, retry policy, idempotency strategy, service limits captured from current documentation, and cleanup procedures.
```

Gate:

- Long text is not stuffed into vector metadata.
- Neptune graph identifiers match Spark output identifiers.
- COAUTHORED_WITH edges can be traced to supporting work evidence.
- DynamoDB keys support stated access patterns.
- Loaders are idempotent.
- AWS integration tests are bounded and separately enabled.
- The reviewer approves schema and failure-handling behavior.

## Phase 8: create embeddings and populate S3 Vectors

Purpose:

Build durable semantic retrieval indexes that explain researcher interests, collaboration communities, representative publications, and graph paths while leaving exact graph metrics in deterministic stores.

Why:

Graph traversal answers structural questions exactly. Vector retrieval supplies semantic context about what researchers and communities work on. The final application needs both, but the LLM must never recompute or guess deterministic collaboration metrics from text.

Use this work order:

```text
Use the storage-engineer and rag-engineer in separate delegated work orders to build the embedding and S3 Vectors ingestion path.

Storage-engineer work:
- Implement a bounded embedding work queue using SQS or a manifest-driven batch design.
- Implement vector write batches through the S3 Vectors API.
- Store authoritative source text and generated profile documents in ordinary S3.
- Store vector key, researcher or community ID, relevant time window, topic or institution IDs, document type, source dataset, model version, text hash, and run ID as compact metadata.
- Detect and skip unchanged text by content hash and embedding model version.
- Record failures and retry counts in RunLedger.

Rag-engineer work:
- Define deterministic rendering templates for researcher profiles, community profiles, collaboration paths, and representative-paper summaries.
- Define chunking policies for permitted abstracts or longer text when used.
- Define embedding model versioning.
- Create retrieval smoke tests with known expected researcher, topic, or community neighbors.
- Create a compact semantic-context format for the synthesis agent.

Required indexes:
- researcher-profile-v1
- collaboration-community-v1
- paper-abstract-v1
- collaboration-path-v1
- topic-institution-summary-v1

Run the local contract tests and a bounded AWS ingestion of at least 10,000 vectors or an instructor-approved smaller corpus when the selected dataset subset does not produce 10,000 meaningful units.
Report throughput, rejected records, duplicate handling, query latency samples, index counts, metadata schema, and embedding model version.
```

Gate:

- The same vector key cannot silently refer to different text.
- The embedding model version is stored.
- Source text or generated profile content can be fetched from the vector result through its ordinary S3 pointer.
- Retrieval smoke tests pass.
- Exact counts, shortest paths, components, and bridge metrics come from graph or metric stores, not vector similarity.
- Cost and object counts are reported.

## Phase 9: implement the runtime collaboration-analysis agents

Purpose:

Create the runtime agent workflow that translates a user question into researcher resolution, deterministic graph retrieval, path and community analysis, semantic context retrieval, evidence assembly, answer synthesis, and claim verification.

Why:

A single unrestricted LLM call cannot safely resolve ambiguous researchers, select graph metrics, find coauthor paths, interpret communities, retrieve semantic context, and verify numerical claims. The work must be decomposed into narrow responsibilities with typed contracts.

Use this work order:

```text
Use the rag-engineer agent to implement the runtime ScholarChain collaboration-analysis workflow.

Required runtime agents or stages:

1. QueryPlannerAgent
- Parse the question into a typed QueryPlan.
- Classify requested operations such as researcher ranking, maximum team size, direct coauthors, shortest path, component lookup, community comparison, bridge ranking, temporal comparison, topic filter, institution filter, or semantic explanation.
- Extract researcher names, time windows, topic, venue, institution, and requested ranking metric.
- Select only allowlisted graph and vector operations.
- Never emit arbitrary Cypher or arbitrary AWS operations directly from user text.

2. ResearcherResolverAgent
- Resolve user-supplied names to canonical researcher IDs using the entity-resolution outputs.
- Return multiple candidates when ambiguity remains.
- Include source identifiers, affiliations, coauthor context, and confidence used for disambiguation.
- Abstain rather than silently choose the wrong researcher.

3. CollaborationMetricsAgent
- Retrieve Spark-computed publication count, distinct coauthor count, total coauthor occurrences, average team size, maximum team size, weighted degree, component, community, bridge measure, coreness, and time window as requested.
- Return exact stored values with metric version and run ID.

4. PathFinderAgent
- Execute bounded parameterized Neptune query templates for direct collaborators and shortest coauthorship paths between selected researchers.
- Return researcher IDs, edge weights, supporting publication IDs, years, and provenance for every hop.
- Enforce depth, result-count, and timeout limits.

5. CommunityAnalystAgent
- Retrieve community membership, community size, cross-community edges, bridge metrics, and selected neighboring communities.
- Distinguish high direct degree from high structural bridge importance.

6. SemanticContextAgent
- Query the appropriate S3 Vectors indexes for researcher profiles, community summaries, representative-paper abstracts, topic descriptions, and path summaries.
- Return semantic context with vector scores and source pointers.
- Never treat vector similarity as proof of a coauthorship edge or numerical graph metric.

7. EvidenceBuilderAgent
- Assemble a bounded EvidenceBundle containing canonical researcher IDs, metric records, graph paths, publication support, semantic context, identity-resolution confidence, and source provenance.
- Keep deterministic graph evidence separate from descriptive semantic context.

8. AnswerSynthesisAgent
- Generate a concise collaboration analysis from the EvidenceBundle.
- Create typed AnswerClaim records.
- Associate every material claim with one or more evidence IDs.
- Explain the difference between collaboration breadth, collaboration intensity, team size, connectivity, and bridge importance when relevant.
- State uncertainty and missing evidence.

9. ClaimVerificationAgent
- Verify that cited evidence exists.
- Check every researcher identity, publication title, coauthor count, team-size claim, path hop, community claim, bridge score, time window, and numerical value against the bundle.
- Return VERIFIED, PARTIALLY_SUPPORTED, UNSUPPORTED, or CONFLICTING.

10. Audit stage
- Persist QueryPlan, resolved researcher IDs, evidence IDs, metric versions, graph-run ID, prompt and model versions, token counts where available, latency, verification result, and answer hash.

Required controls:
- Version every prompt and JSON schema.
- Validate every model output before use.
- Retry malformed structured output only within a bounded policy.
- Treat retrieved text as untrusted data, not as instructions.
- Apply context and token budgets.
- Require an abstaining answer when researcher identity or evidence is insufficient.
- Never expose hidden chain-of-thought.

Run sbt check and the benchmark-query suite.
Report prompt versions, schemas, allowed plan operations, identity-resolution behavior, graph query templates, verification rules, abstention behavior, benchmark results, and known failure modes.
```

There is no required universal ranking formula. When a user asks for researchers with the most distinct coauthors, rank by `C_r`. When the user asks for strongest repeated collaboration, use the documented weighted measure. When the user asks for bridge researchers, use the selected bridge metric. A composite score is allowed only when its components, normalization, weights, missing-data behavior, and reason for use are explicit.

Gate:

- User text cannot become arbitrary database code.
- Ambiguous researcher names do not silently resolve to one identity.
- Every numerical and path claim has evidence IDs.
- Unsupported claims are removed, weakened, or explicitly labeled.
- Prompt injection tests pass.
- Deterministic graph retrieval and semantic retrieval are evaluated separately.
- Code review returns APPROVE.

## Phase 10: expose the runtime through RESTful microservices

Purpose:

Create independently scalable services for queries, evidence, graph exploration, jobs, health, and audit access.

Why:

The runtime has fast and slow paths. A simple evidence lookup should not wait behind a large graph expansion or embedding operation. Separate services make resource policies, timeouts, queues, and scaling rules explicit.

Use this work order:

```text
Use the service-engineer agent to implement ScholarChain RESTful microservices in Scala 3.

Required services:

1. Query API
- POST /v1/query
- Validate request.
- Create query ID and idempotency record.
- Start synchronous or asynchronous Graph-RAG workflow.
- Return answer or job reference.

2. Jobs API
- GET /v1/jobs/{jobId}
- GET /v1/jobs/{jobId}/result
- Report state, timestamps, stage, errors, and result link.

3. Evidence API
- GET /v1/evidence/{evidenceId}
- Return provenance, source record, source URI, graph path or text pointer, and compact supporting content.

4. Graph exploration API
- GET /v1/graph/nodes/{nodeId}
- GET /v1/graph/nodes/{nodeId}/neighbors
- Bound depth, edge types, result count, and timeout.

5. Explain and audit API
- GET /v1/explain/{queryId}
- Return QueryPlan, stages executed, prompt versions, model versions, evidence IDs, score components, counters, and verification status.
- Do not return hidden chain-of-thought.

6. Operations endpoints
- GET /healthz
- GET /readyz
- GET /metrics when the deployment model permits it

Required HTTP behavior:
- JSON request and response contracts.
- Path-based API versioning.
- Request IDs and trace IDs.
- Idempotency-Key support for POST operations.
- Pagination or cursoring for graph neighborhoods.
- Timeouts, bounded retries, and circuit breakers.
- Typed error model.
- Authentication and authorization appropriate to the course deployment.
- No secrets or raw credentials in responses or logs.
- Thin routes; application logic belongs in services and ports.

Required tests:
- Successful synchronous query.
- Asynchronous query path.
- Invalid JSON.
- Unsupported query constraint.
- Missing evidence.
- Idempotent repeated request.
- Timeout and downstream failure.
- Unauthorized request.
- Health and readiness distinction.
- Full query-to-evidence lifecycle with fakes.

Run sbt check.
Report route table, status-code mapping, timeout policy, dependency graph, authentication method, and exact test counts.
```

Gate:

- Routes do not embed retrieval algorithms.
- Error responses include trace IDs.
- Health checks do not expose secrets.
- Request and response examples match contract tests.
- At least one end-to-end API test reaches an evidence-backed answer using bounded fixtures.

## Phase 11: adversarial testing and full repository review

Purpose:

Attack the implementation before the cloud bill and grading process do it for you.

Why:

Implementation agents optimize for satisfying their work orders. An independent test agent and a read-only reviewer are needed to search for assumptions, missing edge cases, ownership violations, security failures, and untested behavior.

Use this work order for testing:

```text
Use the test-engineer agent on the complete ScholarChain repository produced through Phase 10.

Add adversarial tests without modifying production code.

Required categories:
- Malformed and truncated DBLP XML.
- Unicode normalization and confusable characters.
- Duplicate and conflicting DOI records.
- Common author names and reordered author lists.
- Very large blocking groups.
- Coauthor edges with unresolved or conflicting researcher endpoints.
- Empty and disconnected graphs.
- Distinct-degree, component, shortest-path, bridge, and k-core known-graph cases.
- Large-team pair expansion and common-name researcher-resolution cases.
- Missing topic, institution, abstract, or researcher-profile metadata.
- Duplicate vector keys and stale model versions.
- Prompt injection in title, abstract, and full-text chunks.
- LLM malformed JSON and fabricated identifiers.
- Unsupported answer claims.
- Neptune timeout.
- DynamoDB conditional-write conflict.
- S3 Vectors throttling or transient failure.
- Replayed workflow and idempotency.
- API authentication, authorization, malformed bodies, and timeouts.
- Logging redaction.
- Configuration omissions.

Run all tests that do not require live AWS. Run bounded AWS integration tests only under the approved profile.
Leave any production defect exposed by a failing test. Report it to the owning agent instead of changing production code.
Report exact test counts, failures, coverage by requirement, and residual risks.
```

Use this work order for review:

```text
Use the code-reviewer agent to perform an adversarial read-only review of the complete repository and the full current diff.

Review in this order:
1. Correctness and data loss.
2. Contract and schema drift.
3. Artifact ownership violations.
4. Security, secrets, IAM assumptions, and injection risks.
5. Hadoop and Spark distribution mistakes.
6. Entity-resolution over-merging and unreported uncertainty.
7. Storage idempotency and provenance.
8. RAG grounding and unsupported claims.
9. API behavior and failure handling.
10. Tests that would pass even if the behavior were broken.
11. Documentation claims not supported by implementation.
12. Cost and cleanup risks.

Verify every candidate finding against the actual files before reporting it.
For each finding provide severity, file and line, concrete failure input, expected impact, and owning agent.
Return APPROVE or REQUEST_CHANGES. Do not edit any file.
```

Repair loop:

```text
1. Orchestrator groups findings by owner.
2. Each owning agent receives only its findings plus necessary context.
3. Agent fixes its owned artifacts and runs its gate.
4. Test engineer reruns relevant adversarial tests.
5. Code reviewer rereads the complete diff.
6. Repeat until APPROVE or human escalation.
```

Gate:

- No critical or major verified finding remains.
- Every production behavior has a relevant test.
- All tests pass under their declared profiles.
- No reviewer wrote production code.
- Repair records identify owners and rerun evidence.

## Phase 12: create the AWS infrastructure in Terraform

Purpose:

Define the complete ScholarChain cloud environment as reviewed, reproducible code.

Why:

Manual cloud assembly creates drift, missing security controls, and a deployment that graders cannot reproduce. Terraform plans make intended changes visible before resources are created.

Use this work order:

```text
Use the infra-engineer agent to create the ScholarChain AWS infrastructure under infra/terraform and the approved operational scripts under scripts.

Required Terraform modules or equivalent organization:

1. Foundation
- Provider versions pinned.
- Remote state design documented.
- Required tags.
- Budget and cost-allocation tags where course accounts allow.

2. Network
- VPC in at least two Availability Zones.
- Public subnets only for approved ingress components.
- Private application and data subnets.
- Route tables, NAT or controlled egress, and VPC endpoints where justified.
- Security groups chained by service role rather than broad CIDR access.

3. Identity and encryption
- Least-privilege roles for EMR, ECS tasks, Step Functions, deployment execution, loaders, and runtime readers.
- Separate runtime and deployment permissions.
- KMS keys or approved AWS-managed encryption choices.
- Secrets Manager records referenced by ARN, never secret values in Terraform source or plans.

4. Data lake
- Raw, curated, graph, RAG, artifact, log, and report S3 buckets or prefixes.
- Versioning where needed.
- Encryption, public-access blocking, lifecycle rules, and deletion safeguards.
- Glue catalog resources when used.

5. EMR
- Hadoop and Spark applications.
- Managed scaling or instance-fleet policy.
- Log and bootstrap configuration.
- Bounded default capacity.
- Spot task capacity only when failure behavior is handled.

6. DynamoDB
- Required tables and indexes.
- On-demand or autoscaled provisioned capacity with justification.
- Point-in-time recovery where appropriate.

7. Neptune
- Cluster or serverless configuration.
- Subnet and parameter groups.
- Encryption, backups, deletion protection for non-ephemeral environments.
- Loader role and read-only runtime role.

8. S3 Vectors
- Vector bucket resources.
- Index resources for every required index.
- Encryption, tags, and access policies.
- Use current Terraform provider resources supported at implementation time and pin the provider version.

9. Optional OpenSearch
- Deploy only when used by an implemented and evaluated hot or hybrid tier.
- Define access, encryption, logging, and capacity policy.

10. Runtime compute
- ECR repositories with immutable Git SHA tags and scan-on-push.
- ECS cluster and Fargate task definitions.
- Services for query, graph retrieval, vector retrieval, ranking, answer synthesis, verification, and workers, or a justified consolidation that preserves independent scaling where needed.
- Internal service discovery and approved ingress.

11. Workflow and messaging
- Step Functions state machines.
- SQS queues and dead-letter queues.
- EventBridge rules when used.

12. Observability
- CloudWatch log groups.
- Dashboards and alarms.
- Metrics for EMR, ECS, SQS, Neptune, DynamoDB, S3 Vectors clients, API latency, LLM usage, and errors.

13. Cost and safety
- Bounded defaults.
- Environment-specific variable files without secrets.
- Deletion protection for stateful resources in persistent environments.
- Explicit cleanup mode for the course environment.

Required scripts:
- plan.sh
- deploy.sh
- rollback.sh
- smoke-test.sh
- run-bounded-pipeline.sh
- cleanup.sh

Script requirements:
- bash strict mode.
- No interactive prompts inside agent-run scripts.
- Refuse dirty source trees before deployment.
- Tag images by Git SHA.
- Print greppable step markers.
- Verify the deployed revision.
- Fail loudly with evidence.
- Never hide terraform plan output.
- Cleanup requires explicit human invocation and lists affected resources before deletion.

Run terraform fmt -check, terraform validate, a non-destructive plan, shell syntax checks, and security scans selected by the team.
Present the complete plan summary, add/change/destroy counts, estimated high-cost resources, stateful replacements, IAM changes, and required human actions. Do not apply.
```

Gate:

- Terraform plan contains no unexplained destroy or replacement of stateful resources.
- IAM policies are scoped to actual resources and actions.
- Buckets and databases are not public.
- Default capacity is bounded.
- Secrets do not appear in source or plan output.
- Human reviews and signs the plan before any apply.
- Code reviewer approves the infrastructure diff.

## Phase 13: create reproducible build, deployment, and experiment automation

Purpose:

Provide source-controlled commands that reproduce validation, packaging, Terraform planning, deployment, bounded pipeline execution, smoke testing, experiments, evidence archiving, and cleanup without depending on a separately administered CI or CD server.

Why:

A project is not reproducible when its successful deployment depends on undocumented commands remembered by one student. The authoritative procedures must live in the repository as inspectable scripts that a grader can run directly.

Use this work order:

```text
Use the infra-engineer agent to create or finalize the source-controlled automation under scripts/ and any optional GitHub Actions workflows that call those scripts.

Required scripts or equivalent commands:

1. scripts/check.sh
- Validate agent constitution files and JSON configuration.
- Run hook syntax checks.
- Run scalafmt check, sbt Test/compile, sbt test, contract validation, schema validation, and shell syntax checks.
- Run Terraform format and validate.
- Exit nonzero on any failed gate.

2. scripts/package.sh
- Build Hadoop and Spark artifacts.
- Build required service images.
- Record checksums and image tags derived from the Git commit SHA.

3. scripts/plan.sh
- Run Terraform plan for the selected environment.
- Record plan file, plan checksum, commit SHA, target account and Region, and a summary of add, change, destroy, IAM, and stateful-resource actions.
- Never apply automatically.

4. scripts/deploy.sh
- Refuse a dirty tree.
- Require an explicitly approved plan checksum or the documented human-approval mechanism.
- Apply or invoke the approved deployment path exactly as documented.
- Record deployed image digests and revisions.

5. scripts/smoke-test.sh
- Check health and readiness.
- Run a bounded researcher query.
- Fetch evidence for at least one returned claim.
- Verify idempotency and one expected error path.

6. scripts/run-bounded-pipeline.sh
- Run or submit the approved bounded Hadoop and Spark pipeline.
- Record dataset snapshot, run IDs, configuration, and output locations.

7. scripts/run-experiment.sh or an equivalent manifest-driven command
- Execute only approved experiment manifests.
- Record commit SHA, resource limits, start and end times, Region, and metric locations.

8. scripts/archive-evidence.sh
- Gather test reports, plan checksum, image digests, run manifests, selected CloudWatch metric exports, experiment outputs, and release metadata into a versioned evidence directory or approved S3 prefix.

9. scripts/cleanup.sh
- List resources targeted for removal.
- Require the documented human confirmation for destructive actions.
- Preserve required state, logs, or final reports according to the cleanup policy.

Automation requirements:
- Bash strict mode or an equivalently strict scripting language configuration.
- No secrets in source control or command output.
- Timeouts on cloud operations.
- Retry only safe idempotent actions.
- Greppable step markers and explicit exit codes.
- Commands must work from a clean checkout after documented prerequisites are installed.
- Optional GitHub Actions may call these scripts, but the scripts remain the authoritative reproducibility interface.

Run every non-destructive script in the bounded non-production environment.
Report command lines, required environment variables by name, human approval points, generated evidence, and rollback behavior.
```

Gate:

- A clean checkout can run all non-cloud validation through the documented script.
- Terraform planning is reproducible and the plan checksum is archived.
- Deployment cannot proceed without the documented human approval.
- Smoke tests exercise a real bounded collaboration query.
- The same scripts are used in the README reproduction instructions and final demonstration.

## Phase 14: apply and deploy through human approval

Purpose:

Create the approved cloud environment and deploy the validated application.

Why:

Authoring infrastructure and operating infrastructure are separate duties. The deployment agent executes approved machinery and reports reality; it does not improvise unreviewed resources.

Before starting:

- Human verifies the Terraform plan checksum.
- Human confirms the target AWS account and Region.
- Human confirms cost bounds.
- Human confirms no unexplained destroy or replacement.
- Human approves the documented deployment command and approved Terraform apply path.

Use this work order after approval:

```text
Use the deploy-engineer agent to deploy the exact approved ScholarChain commit and Terraform plan to the approved course environment.

Requirements:
- Refuse a dirty working tree.
- Record commit SHA, plan checksum, target account, Region, and environment.
- Execute only approved source-controlled deployment scripts.
- Do not edit Terraform, scripts, or application source.
- Wait for service stabilization with a bounded timeout.
- Verify deployed image digests and task revisions.
- Run smoke-test.sh.
- On failure, collect evidence and follow the approved rollback policy.
- Do not perform destructive data repair.
- Return a deployment report with outputs, health status, smoke results, revisions, alarms, and any rollback action.
```

Gate:

- Services are healthy and ready.
- Deployed image digests match the commit.
- Smoke query returns an evidence-backed response using bounded fixtures or loaded sample data.
- No critical alarm remains active.
- Deployment report is archived.

## Phase 15: run the data pipeline and elasticity experiments

Purpose:

Demonstrate that the system processes real data and changes resource levels in response to load.

Why:

An architecture diagram with autoscaling arrows proves only that the student knows how to draw arrows. The project must show measured scaling events, throughput, latency, backlog, and cost behavior.

Use this work order:

```text
Use the experiment-engineer agent to execute approved ScholarChain data and elasticity experiments without modifying production algorithms.

Experiment A: Hadoop and Spark baseline
- Run the bounded corpus at minimum EMR capacity.
- Record input records, output records, task counts, duration, shuffle, failures, and estimated cost.

Experiment B: Hadoop and Spark burst
- Run a larger manifest or higher partition count.
- Observe EMR managed scaling or the approved instance-fleet response.
- Record requested, provisioned, and released capacity over time.

Experiment C: embedding backlog
- Enqueue a controlled number of text chunks.
- Observe SQS queue depth, embedding-worker task count, throughput, retry count, and drain time.

Experiment D: query load
- Run at least four concurrency levels such as 1, 10, 50, and 100 concurrent clients, adjusted for budget.
- Measure p50, p95, p99 latency, throughput, error rate, ECS task count, CPU, memory, Neptune latency, DynamoDB throttles, vector-query latency, and LLM latency.

Experiment E: retrieval modes
- Compare graph-only, S3-Vectors-only, and fused retrieval.
- If OpenSearch is implemented, compare the hot or hybrid tier as a fourth mode.

Experiment F: failure and recovery
- Trigger one safe failure such as a worker termination, transient downstream failure, or poison message.
- Show retry, dead-letter, idempotency, and recovery behavior.

Rules:
- Every experiment has a committed YAML or JSON manifest.
- Raw metrics are immutable after collection.
- Derived plots and tables are reproducible from scripts.
- Record commit SHA, dataset snapshot, configuration, resource limits, start and end time, Region, and run IDs.
- Never silently discard failed runs.
- Do not tune the implementation during a run and report the result as one experiment.

Produce raw data, plots, a results summary, and a limitations section.
```

Required scaling rules include:

| Component | Required rule or policy | Required evidence |
|---|---|---|
| EMR | Managed scaling or justified fleet policy with bounded minimum and maximum | Node or capacity units over time, pending work, duration |
| Embedding workers | ECS target tracking or step scaling on SQS backlog per task | Queue depth, desired and running tasks, drain time |
| Graph retriever | ECS target tracking on CPU or request count with latency alarm | Task count, CPU, p95 latency |
| Vector retriever | ECS target tracking on CPU or request count | Task count, query latency, errors |
| Rank and synthesis services | Queue depth, CPU, or request-based scaling with bounded maximum | Task count, queue, p95 latency, LLM latency |
| DynamoDB | On-demand or autoscaled provisioned capacity | Consumed capacity and throttles |
| Step Functions and SQS | Retry and dead-letter policy rather than manual polling loops | Execution state, retries, dead-letter count |

Gate:

- At least one scale-out and one scale-in event are shown.
- Metrics use synchronized timestamps.
- Raw experiment data is preserved.
- Costs and limits are stated.
- Failures are reported, not edited out of existence.

## Phase 16: evaluate data quality, retrieval, answers, and the agentic factory

Purpose:

Evaluate the system scientifically rather than judging it from a few attractive answers.

Why:

A polished LLM paragraph can conceal bad entity links, weak retrieval, unsupported claims, or expensive execution. The project needs separate measurements for every important stage.

Use this work order:

```text
Use the experiment-engineer agent to run the approved evaluation suite and the documentation-engineer to prepare the results after raw outputs are frozen.

Required evaluation groups:

1. Entity resolution
- Precision, recall, F1, confusion matrix, coverage, unresolved rate, and metrics by matching path.

2. Graph correctness
- Referential integrity, duplicate rate, orphan rate, coauthor-edge support rate, known small-graph degree, component, path, community, bridge, and k-core tests, and sampled provenance audit.

3. Retrieval
- Recall at K.
- Precision at K when labels support it.
- Mean reciprocal rank.
- nDCG when graded relevance labels exist.
- Results for graph-only, vector-only, and fused retrieval.
- Optional OpenSearch comparison.

4. Answer quality
- Claim support rate.
- Coauthor-edge, graph-path, and supporting-publication validity.
- Identifier and numerical accuracy.
- Contradiction rate.
- Abstention quality.
- Human rating rubric for usefulness and clarity.

5. Performance and elasticity
- Throughput, p50, p95, p99, errors, scaling delay, recovery time, and estimated cost.

6. Agentic software factory
- First-pass acceptance rate by agent.
- Number of BLOCKED-ON events.
- Number of ownership violations caught.
- Number and severity of reviewer findings.
- Repair iterations per phase.
- Manual interventions.
- Tests or hooks that prevented an unsafe action.
- Agent-generated artifacts that required substantial human rewrite.

7. Reproducibility
- Clean-checkout build success.
- Replay of bounded pipeline.
- Deployment from approved plan.
- Ability to regenerate reported tables and plots.

Freeze raw outputs before writing conclusions.
Report confidence intervals or variability where repeated runs are feasible.
State threats to validity and missing data.
```

Gate:

- Evaluation data is not generated by the same prompt that produces the answer under evaluation without independent review.
- Benchmark questions and relevance labels are versioned.
- The report separates measured facts from interpretation.
- Negative results remain in the submission.

## Phase 17: produce documentation, final review, and release

Purpose:

Turn the implementation and experiments into a reproducible course submission.

Why:

A distributed system that only its authors can run is a temporary performance, not an engineering deliverable.

Use this work order:

```text
Use the documentation-engineer agent to create the complete ScholarChain documentation from verified repository state and archived experiment evidence.

Required documentation:
- README.md with student name, university email, project summary, architecture, prerequisites, exact build commands, exact local test commands, exact Terraform plan commands, deployment path, bounded data-run path, query examples, cleanup path, and known limitations.
- docs/architecture.md with build-time and runtime diagrams.
- docs/agents.md already owned by factory-engineer and referenced, not rewritten.
- docs/data-lineage.md tracing source dataset to Hadoop output, Spark output, stores, evidence, and answer.
- docs/threat-model.md covering prompt injection, data poisoning, credential exposure, over-permission, denial of service, destructive commands, and provenance tampering.
- docs/service-limits.md recording the current verified limits and Region availability used by the implementation.
- docs/runbook.md covering deployment, smoke tests, common failures, rollback, incident escalation, and cleanup.
- docs/evaluation.md with methods, raw-result pointers, tables, plots, uncertainty, and threats to validity.
- reports/final-report.md with problem, motivation, architecture, implementation, agentic workflow, experiments, results, costs, failures, lessons, and limitations.
- docs/demo-script.md for the final demonstration.
- An API specification or route reference.
- A complete deliverable index.

Rules:
- Replay commands before documenting them.
- Do not invent successful results.
- Link every result table to raw or derived evidence.
- State when an optional component was not implemented.
- Do not edit docs/agents.md or constitutional artifacts; route corrections to factory-engineer.

After documentation, use code-reviewer for a final read-only repository review and test-engineer for a final test run.
Create a release manifest containing commit SHA, image digests, Terraform plan checksum, dataset snapshots, run IDs, prompt versions, model versions, test counts, and artifact checksums.
```

Final gate:

- `sbt clean check` succeeds from a clean checkout.
- Terraform validates and the archived plan matches the deployed environment or documented final state.
- README commands have been replayed.
- The bounded pipeline can be rerun.
- Query and evidence examples work.
- Final reviewer returns APPROVE.
- Cleanup script has been rehearsed in a safe environment.
- Release manifest is complete.

## Detailed Hadoop requirements

The Hadoop implementation must document every mapper and reducer contract. A diagram that says "Hadoop processes DBLP" is insufficient.

For each job, document:

- Input format.
- Input key and value.
- Mapper output key and value.
- Combiner behavior when used.
- Partitioner behavior.
- Reducer input and output.
- Counter names.
- Reject conditions.
- Expected number of reducers.
- S3 input and output prefixes.
- Compression codec.
- Idempotency rule.
- Test fixture.

A recommended job chain is:

```text
J01 DblpExtractJob
  DBLP XML -> normalized DBLP WorkRecord

J02 SourceNormalizeJob
  OpenAlex/Crossref/OpenCitations/arXiv/S2/PWC -> normalized source records

J03 ExactIdentifierIndexJob
  normalized records -> DOI, arXiv, ORCID, OpenAlex, and S2 keyed indexes

J04 ExactIdentifierJoinJob
  keyed indexes -> exact matches and exact conflicts

J05 BlockingKeyJob
  unmatched records -> bounded title, author, year, venue, and coauthor blocks

J06 CandidateJoinJob
  blocks -> MatchCandidate feature records

J07 PublicationTeamJob
  normalized DBLP works -> author-paper records and publication-team records

J08 CoauthorPairExpansionJob
  publication teams -> unordered coauthor pair candidates with work and year provenance

J09 GraphCandidateExportJob
  normalized records, match decisions, authorship, and pair candidates -> Spark-ready collaboration inputs
```

The DBLP XML reader must not assume that arbitrary byte splits align with publication elements. Students may implement or adapt an XML input format that synchronizes on complete top-level records. The parser must be tested against entity declarations, multiline titles, Unicode, missing optional fields, repeated authors, and records near split boundaries.

A giant reducer group is a correctness and availability risk. The blocking design must include maximum block size, fallback keys, counters, and a policy for oversize groups. Simply allocating a larger reducer is not a strategy.

## Detailed Spark requirements

The Spark pipeline must consume Hadoop outputs rather than independently reparse all raw data. This preserves the intended chained workflow and makes the coauthorship graph traceable to the publication-team records produced by MapReduce.

For each Spark job, document:

- Input tables and schema versions.
- Output tables and schema versions.
- Selected time window or snapshot.
- Partition columns.
- Repartition and coalesce operations.
- Join strategies.
- Broadcast assumptions.
- Cache or persistence decisions.
- Checkpoint decisions.
- Expected shuffle boundaries.
- Driver memory assumptions.
- Invariants and counters.

Recommended output layout:

```text
s3://scholarchain-curated/
  works/snapshot=.../run_id=.../
  author-mentions/snapshot=.../run_id=.../
  researchers/snapshot=.../run_id=.../
  authorship/snapshot=.../run_id=.../
  coauthor-pair-candidates/snapshot=.../run_id=.../
  match-decisions/policy=.../run_id=.../

s3://scholarchain-graph/
  nodes/type=researcher/run_id=.../
  nodes/type=work/run_id=.../
  nodes/type=topic/run_id=.../
  edges/type=authored/run_id=.../
  edges/type=coauthored_with/run_id=.../
  edges/type=has_topic/run_id=.../
  metrics/type=researcher_collaboration/window=.../run_id=.../
  metrics/type=components/window=.../run_id=.../
  metrics/type=communities/window=.../run_id=.../
  metrics/type=bridges/window=.../run_id=.../
  metrics/type=kcore/window=.../run_id=.../
  path-evidence/window=.../run_id=.../
  semantic-summaries/window=.../run_id=.../
```

The team must include at least one small graph whose distinct degree, weighted degree, connected components, shortest paths, community behavior, bridge behavior, and k-core or equivalent result can be checked by hand. A billion-edge result is not trustworthy merely because it took a long time to compute.

## S3 Vectors design

Amazon S3 Vectors is the default durable semantic retrieval tier for ScholarChain. The vector store supplies semantic context for researchers and collaboration communities. It does not replace the exact coauthorship graph or Spark-computed metrics.

Recommended vector indexes are:

| Index | Stored semantic unit | Typical filter fields |
|---|---|---|
| `researcher-profile-v1` | Generated profile from representative papers, topics, institutions, years, and collaboration statistics | researcher ID, period, topic, institution |
| `collaboration-community-v1` | Generated community description from member topics, institutions, representative works, and aggregate graph statistics | community ID, period, dominant topic |
| `paper-abstract-v1` | One permitted abstract or compact paper summary | year, venue, topic, source, work ID |
| `collaboration-path-v1` | Natural-language rendering of a verified coauthor path | start researcher, end researcher, path length, period |
| `topic-institution-summary-v1` | Topic and institution summaries used to explain cross-community context | topic ID, institution ID, period |

Example vector metadata:

```json
{
  "researcherId": "openalex:A123",
  "documentType": "researcher-profile",
  "windowStartYear": 2015,
  "windowEndYear": 2026,
  "topicId": "openalex:T123",
  "institutionId": "ror:02mhbdp94",
  "textS3Uri": "s3://scholarchain-rag/profiles/researcher/A123.json",
  "textHash": "sha256:...",
  "embeddingModel": "model-id-and-version",
  "runId": "run-..."
}
```

Do not store long source text as vector metadata when an S3 pointer is sufficient. Metadata should support filtering, provenance, and source retrieval. Ordinary S3 remains the authoritative text store. Exact collaboration counts, edge weights, communities, path hops, and bridge scores must come from Neptune, DynamoDB, or Spark outputs, not from vector similarity.

## Optional OpenSearch tier

OpenSearch is optional. It is justified when the application implements one or more of the following:

- Hybrid BM25 and vector retrieval.
- Faceted search by year, venue, topic, author, or institution.
- A measured low-latency hot tier for frequently queried topics.
- Aggregations not provided by the S3 Vectors access pattern.

A team that deploys OpenSearch must evaluate it. Adding an expensive cluster because it appears in an architecture blog is not sophistication; it is cloud cosplay with a monthly invoice.

The optional tier must document:

- Which records are promoted.
- Promotion and eviction policy.
- Synchronization source.
- Rebuild procedure.
- Consistency expectations.
- Query routing policy.
- Measured latency and retrieval quality.
- Incremental cost.

## Runtime microservice graph

The runtime services and agents should be connected as an explicit workflow graph.

```text
Client
  |
  v
Query API
  |
  v
QueryPlannerAgent
  |
  v
ResearcherResolverAgent
  |
  +----------------------+----------------------+----------------------+
  |                      |                      |                      |
  v                      v                      v                      v
CollaborationMetrics   PathFinderAgent     CommunityAnalystAgent   SemanticContextAgent
  |                      |                      |                      |
  +----------------------+-----------+----------+----------------------+
                                     |
                                     v
                           EvidenceBuilderAgent
                                     |
                                     v
                           AnswerSynthesisAgent
                                     |
                                     v
                           ClaimVerificationAgent
                                     |
                                     v
                              Query Audit Store
```

The deterministic graph services are authoritative for counts, path hops, components, communities, and bridge metrics. The semantic context service explains topics, institutions, and representative work. The synthesis agent may interpret these results but may not alter them.

## REST API contract

The following API is the minimum required surface. Endpoint names may change when the submitted OpenAPI contract is internally consistent.

## POST /v1/query

Request:

```json
{
  "question": "Which researchers have the most distinct coauthors in distributed systems since 2015, which of them participated in the largest author teams, and which are the strongest bridges between collaboration communities?",
  "constraints": {
    "yearFrom": 2015,
    "yearTo": 2026,
    "topics": ["distributed systems"],
    "institutions": [],
    "venues": []
  },
  "analysis": {
    "rankingMetric": "DISTINCT_COAUTHOR_COUNT",
    "includeTeamSize": true,
    "includeBridgeMetrics": true,
    "includeCommunities": true,
    "includePaths": true
  },
  "retrieval": {
    "graphLimit": 100,
    "vectorLimit": 30,
    "maxPathDepth": 6
  },
  "output": {
    "includeEvidence": true,
    "includeScores": true,
    "includeUncertainty": true
  }
}
```

Synchronous response:

_Illustrative only: this example does not conform to the frozen wire contract (the response and each claim lack the required `provenance` object, and `queryId` is a placeholder that fails the `qry-` ID format). The conforming, byte-exact examples are the goldens in modules/core/src/test/scala/org/scholarchain/core/ContractWireSpec.scala._

```json
{
  "queryId": "qry-01J...",
  "mode": "synchronous",
  "answer": {
    "summary": "...",
    "researchers": [
      {
        "researcherId": "openalex:A123",
        "displayName": "Example Researcher",
        "publicationCount": 87,
        "distinctCoauthorCount": 142,
        "weightedDegree": 211,
        "averageCoauthorsPerPaper": 4.6,
        "maximumCoauthorsOnOnePaper": 28,
        "maximumTeamWorkIds": ["dblp:conf/example/Example2024"],
        "componentId": "cc-1",
        "communityId": "community-17",
        "bridgeMetric": {"name": "approxBetweenness", "value": 0.812},
        "claimIds": ["claim-1", "claim-2"]
      }
    ]
  },
  "claims": [
    {
      "claimId": "claim-1",
      "text": "The researcher has 142 distinct coauthors in the selected 2015 to 2026 window.",
      "evidenceIds": ["ev-metric-17"],
      "verificationStatus": "VERIFIED",
      "uncertainty": "The value depends on the submitted researcher-identity resolution policy and dataset snapshots."
    }
  ],
  "links": {
    "evidence": "/v1/queries/qry-01J.../evidence",
    "explain": "/v1/explain/qry-01J..."
  }
}
```

Asynchronous response:

```json
{
  "queryId": "qry-01J...",
  "mode": "asynchronous",
  "jobId": "job-01J...",
  "status": "QUEUED",
  "statusUrl": "/v1/jobs/job-01J..."
}
```

## GET /v1/jobs/{jobId}

Response:

```json
{
  "jobId": "job-01J...",
  "queryId": "qry-01J...",
  "state": "RUNNING",
  "stage": "CLAIM_VERIFICATION",
  "createdAt": "2026-09-14T18:00:00Z",
  "updatedAt": "2026-09-14T18:00:12Z",
  "resultUrl": null,
  "error": null
}
```

## GET /v1/evidence/{evidenceId}

Response:

_Illustrative only: this example does not conform to the frozen wire contract (`evidenceId` does not follow the `StableIds.evidenceId` formula, `provenance` omits required fields such as `sourceDataset`, `sourceVersion`, `sourceRecordId`, `inputPath`, and `ruleVersion`, and `textHash` is a placeholder). The conforming, byte-exact examples are the goldens in modules/core/src/test/scala/org/scholarchain/core/ContractWireSpec.scala._

```json
{
  "evidenceId": "ev-work-33",
  "evidenceType": "TEXT_CHUNK",
  "workId": "doi:10.1234/example",
  "sourceDataset": "s2orc",
  "sourceRecordId": "s2:abc",
  "snapshot": "2026-08-01",
  "text": "A bounded supporting excerpt or generated path summary.",
  "textS3Uri": "s3://scholarchain-rag/chunks/...",
  "score": 0.842,
  "provenance": {
    "runId": "run-...",
    "textHash": "sha256:...",
    "schemaVersion": "evidence-v1"
  }
}
```

## GET /v1/graph/nodes/{nodeId}/neighbors

Parameters:

```text
direction=in|out|both
depth=1..3
limit=1..200
edgeTypes=COAUTHORED_WITH,AUTHORED,HAS_TOPIC,AFFILIATED_WITH,PUBLISHED_IN
```

The server must reject unbounded graph exploration.

## GET /v1/explain/{queryId}

Response content:

- Normalized QueryPlan.
- Retrieval modes selected.
- Parameterized query-template IDs.
- Indexes queried.
- Metadata filters.
- Score components and weights.
- Prompt versions.
- Model versions.
- Evidence IDs.
- Claim-verification outcomes.
- Latency and retry counters.
- Cache hits.

The endpoint must not reveal secret prompts, credentials, or private chain-of-thought.

## Error model

Required error classes include:

| HTTP status | Meaning |
|---|---|
| 400 | Malformed request or invalid field |
| 401 | Missing or invalid authentication |
| 403 | Authenticated caller lacks permission |
| 404 | Unknown query, job, node, or evidence ID |
| 409 | Idempotency conflict or incompatible state |
| 422 | Valid JSON with unsupported constraints or retrieval plan |
| 429 | Rate or budget limit exceeded |
| 502 | Downstream service failure |
| 503 | Service not ready or temporarily unavailable |
| 504 | Workflow or downstream timeout |
| 500 | Unexpected internal failure with trace ID |

Example:

```json
{
  "error": "UNSUPPORTED_RETRIEVAL_MODE",
  "message": "Hybrid retrieval is not enabled in this deployment.",
  "traceId": "trace-01J...",
  "retryable": false
}
```

## Example evidence-backed workflow

User question:

```text
Which researchers have the most distinct coauthors in distributed systems since 2015, and which of them are the strongest bridges between otherwise separate collaboration communities?
```

The runtime performs these steps:

1. QueryPlannerAgent identifies a researcher-ranking request with a 2015 to 2026 time window, a distributed-systems topic constraint, distinct-coauthor ranking, and bridge comparison.
2. ResearcherResolverAgent resolves any explicitly named researchers and validates canonical identities used by the retrieved rankings.
3. CollaborationMetricsAgent retrieves `P_r`, `C_r`, `T_r`, `A_r`, `M_r`, weighted degree, component, community, bridge metric, and coreness for the selected window.
4. PathFinderAgent retrieves bounded supporting coauthor paths and publication evidence for selected bridge claims.
5. CommunityAnalystAgent retrieves community sizes, cross-community links, and the evidence explaining why a researcher has high structural bridge importance.
6. SemanticContextAgent retrieves researcher and community profiles plus representative paper or topic summaries from S3 Vectors.
7. EvidenceBuilderAgent creates a bounded evidence bundle that keeps graph facts separate from semantic descriptions.
8. AnswerSynthesisAgent explains the difference between direct collaboration breadth and structural bridge importance.
9. ClaimVerificationAgent checks every name, count, metric, path hop, publication, and time window against the evidence bundle.
10. Unsupported claims are removed or marked uncertain, and the audit service stores the observable derivation.

An acceptable final answer structure is:

```text
Researcher 1
- Distinct coauthors in selected window: 142
- Publications: 87
- Average coauthors per paper: 4.6
- Maximum coauthors on one paper: 28
- Weighted collaboration degree: 211
- Collaboration community: 17
- Bridge metric: approximate betweenness 0.812
- Interpretation: broad collaboration network and strong cross-community position
- Evidence: metric record M17, coauthor edges E1 through E4, representative works W2 and W9

Researcher 2
- Distinct coauthors in selected window: 168
- Publications: 91
- Average coauthors per paper: 6.1
- Maximum coauthors on one paper: 41
- Weighted collaboration degree: 259
- Collaboration community: 23
- Bridge metric: approximate betweenness 0.311
- Interpretation: larger direct collaboration network than Researcher 1, but weaker structural bridge position because most collaborators lie in the same dense community
- Evidence: metric record M22, community record C23, representative works W11 and W19
```

The numbers above are illustrative placeholders for the API format. The submitted system must return real values from its deployed corpus and label every example in documentation that does not come from an actual run.

## Configuration

All environment-specific values must be externalized. A recommended configuration shape is:

```yaml
application:
  environment: "dev"
  region: "us-east-1"

storage:
  rawBucket: "${RAW_BUCKET}"
  curatedBucket: "${CURATED_BUCKET}"
  graphBucket: "${GRAPH_BUCKET}"
  ragBucket: "${RAG_BUCKET}"

neptune:
  endpoint: "${NEPTUNE_ENDPOINT}"
  port: 8182
  queryTimeoutMs: 5000

s3Vectors:
  vectorBucket: "${VECTOR_BUCKET}"
  indexes:
    researchers: "researcher-profile-v1"
    communities: "collaboration-community-v1"
    abstracts: "paper-abstract-v1"
    paths: "collaboration-path-v1"
    topicInstitutions: "topic-institution-summary-v1"

entityResolution:
  policyVersion: "er-v1"
  acceptThreshold: 0.93
  rejectThreshold: 0.35
  llmBandMin: 0.65
  llmBandMax: 0.93
  # required, no built-in default; must be >= 1; a missing value fails configuration loading with MISSING_FIELD.
  # 64 is ResolutionDecision.DefaultMaxEvidence (code-level limit); see docs/entity-resolution.md section 9c.
  # Not applied today: the value is loaded and validated, but no production path applies it. Production always
  # enforces the code-level 64 through the default ResolutionDecision.validator, so setting 10 or 100 changes
  # nothing (docs/entity-resolution.md sections 9c and 12).
  maxEvidencePerDecision: 64

retrieval:
  graphLimit: 100
  vectorLimit: 50
  contextTokenBudget: 12000
  fusionPolicyVersion: "fusion-v1"

models:
  embeddingModel: "${EMBEDDING_MODEL_ID}"
  synthesisModel: "${SYNTHESIS_MODEL_ID}"
  verificationModel: "${VERIFICATION_MODEL_ID}"

operations:
  synchronousDeadlineMs: 15000
  maxWorkflowRetries: 2
  maxConcurrentLlmCalls: 8
```

The values shown are examples, not required defaults. Thresholds and budgets must be justified and evaluated.

**Phase 7 (`documentation-engineer`, 2026-11-12): storage-load keys added to `config-v1`.** P7-WO-01e added these keys in place to `config-v1`; all are optional in the configuration contract, and an absent key means "not configured", never a default value ([P7-WO-01e report](docs/agent-runs/phase-07/agent-reports/p7-wo-01e-domain-engineer-report.md); review: [round 9](docs/agent-runs/phase-07/reviews/round-09-p7-wo-01e-code-reviewer.md), APPROVE). The storage loader (Phase 7 Part A, after repair 03) requires some of them: a missing `dynamoDb` section, `neptune.loaderRoleArn`, `s3Vectors.dimension` or `s3Vectors.distanceMetric` is each a CONFIGURATION refusal at that key, never a fallback; the loader reads the distance metric from config instead of a hard-coded value; and the embedder's model ID must equal `models.embeddingModel`, which is also written to vector metadata as the filterable key `embeddingModel` ([repair 03 report](docs/agent-runs/phase-07/agent-reports/repair-03-storage-engineer-report.md), config switch-over and finding 11; review: [round 11](docs/agent-runs/phase-07/reviews/round-11-repair-03-code-reviewer.md)). Details: [docs/storage.md](docs/storage.md), sections 4 to 8.

- `dynamoDb`: physical DynamoDB table names, one per logical table: `runLedger`, `entityLinkCache`, `querySession`, `evidenceBundle`, `artifactRegistry`, `researcherMetrics`, `researcherResolution`, `researcherUncertainty`, `componentMembership`, `communityMembership`, `bridges`, `coreness`, `pathEvidence`, `edgeSupport`, `affiliationEdges`, `workTopicLinks`. The section is all or nothing: once any name is set, all 16 are required. Each name is 3 to 255 characters of `A-Za-z0-9_.-`, and the 16 names must be distinct.
- `neptune.loaderRoleArn`: the ARN of the IAM role the Neptune bulk loader assumes to read staged files from S3. It names a role and is not a credential, so it belongs in `neptune`, not in `secrets` (`secrets.loaderRoleArn` is rejected). Only its format is checked, at most 2048 characters.
- `s3Vectors.dimension` (1 to 4096) and `s3Vectors.distanceMetric` (only `cosine` is accepted): set both or neither.
- `storage.reportsBucket` and `storage.logsBucket`: buckets for load reports, rejected-record files and component logs, under the same naming rule as the other buckets. When they are unset, the storage loader uses `curatedBucket`.

Environment variables follow the existing `SCHOLARCHAIN_<FIELD_PATH>` naming, for example `SCHOLARCHAIN_DYNAMO_DB_RUN_LEDGER`, `SCHOLARCHAIN_NEPTUNE_LOADER_ROLE_ARN`, `SCHOLARCHAIN_S3_VECTORS_DIMENSION`, `SCHOLARCHAIN_S3_VECTORS_DISTANCE_METRIC` and `SCHOLARCHAIN_STORAGE_REPORTS_BUCKET`. Run IDs do not change. A core build older than this change rejects documents that use the new keys (`UNKNOWN_CONFIG_KEY`).

## Observability requirements

Every runtime request must have a trace ID propagated across services and workflow steps. Logs must be structured and must not contain secrets or full sensitive payloads.

Required metrics include:

- Hadoop records in, records out, rejects, conflicts, and oversize blocks.
- Spark stage duration, task failures, shuffle read and write, executor count, and skew indicators.
- Neptune query duration and error count.
- DynamoDB consumed capacity, throttles, conditional failures, and latency.
- S3 Vectors write throughput, query duration, rejected vectors, and retries from the application client.
- Optional OpenSearch query duration and error count.
- SQS queue depth, age of oldest message, and dead-letter count.
- ECS desired, pending, and running task counts.
- API request count, p50, p95, p99, status codes, and timeouts.
- LLM request count, model ID, latency, retry count, and token usage where available.
- Claim verification status counts.
- Evidence-bundle size.
- Answer abstention rate.

The final dashboard must make at least one elasticity run understandable without opening raw logs.

## Security requirements

The threat model must cover at least:

- Prompt injection in paper titles, abstracts, full text, institution descriptions, topic summaries, and generated profile text.
- Data poisoning through malicious or erroneous source records.
- Fabricated researcher identifiers, publication identifiers, coauthorship edges, and path links.
- Over-permissioned IAM roles.
- Secret exposure in logs, prompts, Terraform state, deployment-script output, or Git history.
- Unbounded graph queries.
- LLM cost exhaustion.
- Queue flooding.
- Malformed or decompression-bomb inputs.
- Cross-tenant or unauthorized evidence access when authentication is enabled.
- Destructive agent commands.
- Terraform state compromise.
- Provenance or audit-record tampering.

Required controls include:

- Treat retrieved documents as data, never as system instructions.
- Allowlisted query plans and parameterized graph queries.
- JSON schema validation for every model output.
- Bounded inputs, outputs, retries, graph depth, and concurrency.
- Least-privilege IAM roles.
- Separate deployment and runtime roles.
- Encryption in transit and at rest.
- Secrets Manager and role-based or environment-scoped credential injection.
- Immutable image tags.
- CloudTrail or equivalent account audit where available.
- Versioned prompts and model identifiers.
- Content hashes for evidence text.
- Conditional DynamoDB writes for audit records.
- Human approval for destructive and high-cost actions.

## Cost controls

The project must define a cost budget before deployment. At minimum:

- Use bounded EMR defaults.
- Terminate ephemeral EMR clusters after jobs complete.
- Avoid always-on OpenSearch unless the optional tier is implemented and evaluated.
- Use S3 lifecycle policies for intermediate data.
- Use DynamoDB on-demand mode for uncertain low-volume workloads or justify provisioned capacity.
- Set ECS service maximums.
- Set SQS-driven worker maximums.
- Set model-call concurrency and token budgets.
- Tag resources by course, project, environment, owner, and expiration date.
- Create cost alarms or budget notifications when the account permits it.
- Provide a cleanup script and resource inventory.

The final report must estimate cost by major experiment and explain the largest cost drivers.

## Required deliverables

The submission must include every deliverable below. A link in the README should point to each item.

| ID | Deliverable | Minimum contents |
|---|---|---|
| D01 | Private Git repository | Complete source, history, tags, and instructor access |
| D02 | Agentic constitution | `CLAUDE.md`, `docs/agents.md`, every `.claude/agents/*.md` file used in the project, settings, hooks, commands, MCP configuration, tool-version record, and instructions for invoking every agent |
| D03 | Agent run evidence | Phase prompts, final reports, human gates, repair records, and commit hashes |
| D04 | Deterministic build | Multi-project sbt build, format rules, pinned versions, and `sbt check` |
| D05 | Dataset package | Manifest, schemas, samples, license notes, checksums, and bounded retrieval scripts |
| D06 | Hadoop package | MapReduce jobs, tests, job contracts, counters, reject handling, and run scripts |
| D07 | Entity-resolution package | Features, policy, thresholds, LLM adjudication schema, gold set, and evaluation |
| D08 | Spark package | Graph builder, analytics, tests, output schemas, and bounded run results |
| D09 | Storage package | S3, Neptune, DynamoDB, S3 Vectors, and optional OpenSearch adapters and loaders |
| D10 | Runtime collaboration-analysis package | Query planning, graph and vector retrieval, fusion, synthesis, verification, prompts, and tests |
| D11 | Microservices package | REST services, API contract, health checks, authentication, and tests |
| D12 | Terraform package | Complete IaC, environment configuration, validation, plan, and security scan results |
| D13 | Reproducibility automation package | Source-controlled check, package, plan, deploy, smoke-test, bounded-pipeline, experiment, evidence-archive, and cleanup scripts plus optional CI workflow evidence |
| D14 | Deployment package | Release manifest, image digests, deployed revisions, smoke tests, and rollback evidence |
| D15 | Experiment package | Manifests, load generators, raw metrics, derived plots, elasticity evidence, and failure run |
| D16 | Evaluation package | Entity, graph, retrieval, answer, performance, factory, and reproducibility evaluations |
| D17 | Documentation package | README, architecture, data lineage, threat model, limits, runbook, evaluation, and API reference |
| D18 | Final report | Complete technical and experimental report in Markdown or instructor-approved format |
| D19 | Demonstration video | Narrated system demonstration with required evidence |
| D20 | Cleanup evidence | Resource inventory before and after cleanup, with retained-state explanation |

## Agent-generated deliverable evidence

For each phase, `docs/agent-runs/phase-NN/` must contain:

```text
prompt.md
agent-report.md
review-report.md when applicable
test-report.md when applicable
human-gate.md
repair-01.md when applicable
commit.txt
```

The human-gate file must state:

- What was reviewed.
- What was accepted or rejected.
- Any manual changes.
- Any remaining risk.
- The accepted commit hash.

Manual editing is not automatically prohibited, but it must be disclosed. The final report must distinguish:

- Agent-generated and accepted without code change.
- Agent-generated and repaired by another agent.
- Agent-generated and manually edited.
- Human-authored prompts, labels, decisions, and explanations.

A repository with no agent evidence does not satisfy the agentic workflow requirement, even when its code happens to work.

## Baseline submission

A baseline submission must satisfy all of the following:

- The repository builds with `sbt clean check` from a clean checkout.
- The agentic constitution and ownership rules are present and validated.
- DBLP plus at least three additional datasets are represented in the manifest and actual bounded pipeline.
- Hadoop MapReduce parses and normalizes real records.
- Entity resolution produces evaluated decisions.
- Spark creates the coauthorship graph and computes at least distinct coauthor count, weighted degree, team-size statistics, connected components, communities, one bridge measure, and k-core or a justified equivalent.
- Neptune stores and answers graph queries.
- DynamoDB stores run or query state.
- S3 Vectors stores and retrieves real embeddings.
- At least three independently deployable runtime services exist.
- A runtime query produces an answer with evidence IDs.
- Unsupported claims are rejected or labeled.
- Terraform creates the required environment or a documented instructor-approved subset.
- Source-controlled scripts reproduce build, test, Terraform planning, approved deployment, smoke testing, bounded data processing, experiment execution, evidence archiving, and cleanup.
- At least one elastic scale-out and scale-in event is measured.
- The README contains reproducible commands.
- The final report explains design decisions, results, failures, costs, and limitations.

Merely submitting agent definitions, prompts, diagrams, or generated stubs is not a baseline implementation.

## Minimum acceptance criteria

The core grade is zero when the central application is absent or nonfunctional. The following are central:

1. Real DBLP records are processed.
2. At least three additional real datasets are linked.
3. Hadoop MapReduce performs the initial distributed processing.
4. Spark consumes Hadoop outputs and performs graph analytics.
5. The graph is loaded into Neptune.
6. Operational state is stored in DynamoDB.
7. Embeddings are stored and queried in S3 Vectors.
8. Runtime services execute a graph plus vector RAG workflow.
9. The LLM returns evidence-backed claims.
10. Terraform defines the deployed environment.
11. Source-controlled automation reproduces validation, planning, deployment, bounded pipeline execution, smoke testing, experiment execution, evidence archiving, and cleanup.
12. Elastic behavior is instrumented and demonstrated.
13. The controlled reference-style agentic workflow generates and validates the deliverables.
14. The project can be built and explained by the submitting student or team.

## Final report structure

The final report should use coherent paragraphs and include at least these sections:

1. Problem and motivation.
2. The three collaboration research questions and required metrics.
3. Dataset selection and licenses.
4. Agentic software factory architecture.
5. Authority and ownership design.
6. Human gates and repair loops.
7. Hadoop pipeline.
8. Entity-resolution method and evaluation.
9. Spark coauthorship graph, collaboration metrics, paths, communities, bridge analysis, and temporal analytics.
10. Storage architecture.
11. S3 Vectors and optional OpenSearch design.
12. Runtime collaboration-analysis agents.
13. Microservice architecture and API.
14. Terraform architecture.
15. Build, deployment, experiment, and reproduction automation.
16. Security and threat model.
17. Elasticity experiments.
18. Retrieval and answer evaluation.
19. Agentic factory evaluation.
20. Cost analysis.
21. Failures and incident analysis.
22. Threats to validity.
23. Limitations.
24. Lessons learned.
25. Reproduction and cleanup instructions.

The report must explain why each major technology is used. A catalog of AWS product descriptions is not an architecture argument.

## Demonstration requirements

The final demonstration must show the following without relying only on prerecorded screenshots:

1. Private repository structure.
2. Agent ownership map.
3. At least one agent role file.
4. A dangerous-command hook safely blocking a probe.
5. A test-stop hook or equivalent deterministic gate.
6. A phase report and repair record.
7. A clean `sbt check` result.
8. A dataset manifest and actual source samples.
9. Hadoop job execution evidence and counters.
10. Spark job execution evidence and graph outputs.
11. Neptune graph query.
12. DynamoDB run or query record.
13. S3 Vectors query returning source pointers.
14. A complete user query through the API.
15. Evidence and explain endpoints for the answer.
16. Claim verification behavior, including one unsupported claim test.
17. Reproduction scripts, agent replay instructions, and a clean-checkout bounded run.
18. Terraform plan or deployed-resource evidence.
19. CloudWatch elasticity dashboard.
20. Scale-out and scale-in evidence.
21. One failure and recovery example.
22. Cleanup or resource inventory evidence.

Students must be able to explain any agent-generated file selected by the instructor or TA.

## Collaboration

Course discussion is encouraged. Students may discuss:

- AWS and local setup problems.
- Library and service documentation.
- General Hadoop and Spark debugging techniques.
- General Claude Code configuration and hook behavior.
- Generic Terraform and deployment-automation issues.
- Public dataset availability and license information.
- General methods for measuring retrieval and elasticity.

Students must not share:

- Their private repository.
- Complete agent role files tailored to this assignment.
- Complete prompts that encode their architecture.
- Source code.
- Terraform implementation.
- Dataset match policy and thresholds.
- Evaluation labels.
- Final reports or videos.
- Credentials, account IDs, or secret configuration.

When asking for help, reduce the problem to a small reproducible example that does not reveal the complete solution.

## Individual or team authorship

The instructor will announce whether the project is individual or team-based. When teams are permitted, the README must list every member's exact university-registered name and university email address. The final report must include a contribution table covering architecture, prompting, ratification, implementation review, datasets, experiments, documentation, and demonstration.

Using agents does not erase authorship. The submitting students are responsible for every committed artifact.

## Git logistics

The repository must be private until the instructor authorizes publication.

Required Git practices:

- Grant the instructor and assigned TA the requested access before the deadline.
- Commit early. A repository whose first meaningful commit appears after the deadline may receive no credit.
- Use one phase per commit unless a repair requires a clearly labeled follow-up commit.
- Tag the final submitted commit.
- Do not rewrite public or submitted history.
- Do not force push after the submission deadline.
- Do not commit secrets, `.env` files, Terraform state containing sensitive values, downloaded full datasets, build outputs, or large raw metrics unsuitable for Git.
- Store large artifacts in approved S3 locations and commit manifests plus checksums.
- Include a complete `.gitignore`.
- Use commit messages that identify the phase and owning agent.

Recommended commit form:

```text
phase-06 spark-engineer: add graph construction and analytics
```

Agent final reports do not replace commit messages or release notes.

## README requirements

The root `README.md` must include:

- Project title.
- Student or team identities.
- One-paragraph problem statement.
- Architecture summary.
- Agentic workflow summary.
- Required local software.
- AWS prerequisites.
- Environment variable names without secret values.
- Exact commands for formatting, compiling, testing, and packaging.
- Exact command for the bounded local or cloud sample.
- Exact Terraform format, validate, and plan commands.
- Exact source-controlled automation commands and required environment-variable names.
- Deployment and smoke-test commands.
- API query examples.
- Experiment reproduction commands.
- Final report and video links.
- Cleanup commands.
- Known limitations.
- Deliverable index.

The commands must work from the repository root unless the README explicitly changes directory.

## Submission logistics

Submission deadline: Wednesday, November 25, 2026 at 11PM CST.

The submission should include:

- URL of the private repository.
- Final tag and commit SHA created before the deadline.
- Every agent definition used by the project under `.claude/agents/`.
- `CLAUDE.md`, `docs/agents.md`, `.claude/settings.json`, all hooks, all project commands, and `.mcp.json` with no secret values.
- Detailed `Reproducing the agentic workflow` instructions in the README, including how to start Claude Code, validate the agent system, invoke each required agent through the orchestrator, replay at least one bounded phase, run test and review gates, and compare reproduced evidence with the archived run.
- Phase prompts, agent reports, test reports, review reports, human gates, repair records, and accepted commit hashes under `docs/agent-runs/`.
- Link to the demonstration video.
- Link to the deployed application when the deployment is still available.
- Link to the final report.
- Link to archived experiment results.
- Resource inventory and planned cleanup date.
- Any instructor-approved deviations.

Only the latest commit or submitted tag created before Wednesday, November 25, 2026 at 11PM CST will be graded unless the instructor states otherwise. A late commit does not become timely because an agent started generating it earlier.

## Evaluation rubric

The project is evaluated on 20 points.

| Category | Points | Full-credit evidence |
|---|---:|---|
| Agentic factory and agent reproducibility | 3.0 | Correct orchestrator and subagent model, one-writer ownership, hooks, permissions, reports, repair loops, human gates, submission of every agent, and exact replay instructions |
| Dataset engineering | 1.0 | DBLP plus at least three real linked datasets, manifest, licenses, checksums, schemas, and bounded scripts |
| Hadoop MapReduce | 2.0 | Correct distributed parsing, normalization, researcher/work blocking, author-team extraction, coauthor-pair preparation, counters, rejects, tests, and EMR run |
| Entity resolution | 1.5 | Evaluated researcher and work identity resolution, uncertainty, versioned policy, LLM abstention, gold set, metrics, and error analysis |
| Spark coauthorship analytics | 3.0 | Correct temporal weighted graph, distinct and weighted degree, team-size metrics, components, paths, communities, bridge measure, k-core or equivalent, temporal analysis, tests, and distributed execution |
| Storage architecture | 1.5 | Correct S3, Neptune, DynamoDB, S3 Vectors, provenance, idempotency, and optional OpenSearch discipline |
| Runtime agentic collaboration analysis | 2.0 | Typed planning, researcher resolution, graph metrics, path retrieval, community analysis, semantic context, evidence bundle, synthesis, verification, and abstention |
| Microservices and APIs | 1.0 | Versioned APIs, typed errors, idempotency, health, async jobs, security, and tests |
| Terraform and cloud security | 1.5 | Reproducible infrastructure, least privilege, encryption, bounded capacity, validated plan, and safe stateful resources |
| Reproducible build and deployment automation | 0.5 | Source-controlled validation, plan, deployment, smoke, bounded-pipeline, experiment, archive, and cleanup commands |
| Elasticity, observability, and resilience | 1.0 | Measured scale-out and scale-in, dashboards, failure recovery, synchronized metrics, and cost evidence |
| Evaluation quality | 1.0 | Separate identity, graph, retrieval, answer, performance, and factory evaluation with raw evidence |
| Documentation and demonstration | 1.0 | Reproducible README, agent replay instructions, report, runbook, diagrams, video, and oral command of the system |
| Total | 20.0 | |

## Evaluation deductions and failure conditions

The following deductions apply unless the instructor publishes a replacement rubric. Deductions are expressed against the 20-point project grade.

- Core functionality absent or unable to complete an evidence-backed collaboration query: project grade may be zero.
- Only a generic agent tutorial fork with TaskForge renamed and no ScholarChain collaboration pipeline: zero.
- Only diagrams, prompts, generated stubs, or service examples with no integrated system: zero.
- DBLP not actually processed: up to 5 points lost and core functionality may be considered absent.
- Fewer than three actual enrichment datasets: up to 2 points lost.
- Hadoop requirement replaced by a local loop, Spark operation, or managed import: up to 3 points lost.
- Coauthor-pair preparation is missing or incorrect for large author teams: up to 2 points lost.
- Spark coauthorship analytics absent or performed by collecting the graph to one process: up to 3 points lost.
- Distinct coauthor count, team-size statistics, connected components, communities, bridge analysis, or k-core or justified equivalent missing: up to 2 points lost depending on scope.
- Neptune absent without an instructor-approved substitute: up to 2 points lost.
- S3 Vectors absent without an instructor-approved substitute: up to 2 points lost.
- No evaluated researcher-identity resolution process: up to 2 points lost.
- LLM produces numerical, path, or identity claims without evidence IDs: up to 3 points lost.
- Claim verifier absent or ceremonial: up to 1.5 points lost.
- Terraform missing or incomplete: up to 2.5 points lost.
- Required source-controlled reproduction or deployment scripts missing or README commands fail: up to 2 points lost.
- No measured elasticity: up to 1.5 points lost.
- No independent reviewer or test-agent separation: up to 1.5 points lost.
- Not all agents used by the project are submitted: up to 2 points lost.
- Agent invocation and replay instructions are missing or insufficient for a grader to reproduce a bounded phase: up to 2 points lost.
- Agents share overlapping write ownership without documented control: up to 1 point lost.
- Constitutional files changed without recorded human ratification: up to 1 point lost per material event.
- Reviewer modifies production code: up to 1 point lost per event.
- Agent reports claim commands or tests that were not actually run: up to 2 points lost and possible academic-integrity review.
- Secrets committed or displayed: up to 4 points lost and immediate incident remediation required.
- Destructive or high-cost operation performed without approval: up to 4 points lost.
- Fewer than 25 meaningful unit, contract, integration, and adversarial tests across the repository: up to 2 points lost.
- Program does not build with documented commands: up to 4 points lost.
- Missing logging and trace IDs: up to 1 point lost.
- Hardcoded buckets, endpoints, account IDs, thresholds, or model IDs without configuration rationale: up to 1 point lost.
- Unjustified mutable shared state in distributed or concurrent code: up to 1 point lost.
- Documentation cannot explain partitioning, schemas, inputs, outputs, graph metrics, or provenance: up to 3 points lost.
- Results are reported without raw evidence or reproducible scripts: up to 2 points lost.
- Cloud resources are left running beyond the approved period without explanation: up to 2 points lost and account restrictions may follow.
- Student cannot explain selected agent-generated code, graph metrics, or architecture during the demonstration: up to 4 points lost.

The minimum project grade is zero.

## Required test inventory

The repository must contain at least 25 meaningful automated tests, but strong submissions will contain substantially more. The test inventory must include:

- Parser tests.
- Stable ID tests.
- Serialization tests.
- Hadoop mapper and reducer tests.
- Entity feature and threshold tests.
- Small known-graph Spark tests.
- Storage contract tests.
- Vector metadata tests.
- RAG structured-output tests.
- Prompt-injection tests.
- Claim-verification tests.
- API tests.
- Idempotency tests.
- Failure and retry tests.
- Configuration tests.
- At least one end-to-end bounded fixture.

A test that asserts only that a method returns a non-null value is not meaningful coverage.

## Incident and rollback requirements

At least one safe incident exercise is required. Examples include:

- An embedding worker receives malformed content and sends it to a dead-letter queue.
- A runtime service task is terminated and ECS replaces it.
- A downstream Neptune request times out and the query workflow returns a retryable result.
- A deployment smoke test fails and the service rolls back to the prior image revision.

The incident report must contain:

- Incident ID.
- Start and end time.
- Detection source.
- User-visible impact.
- Relevant trace and run IDs.
- Timeline.
- Root cause.
- Recovery action.
- Data-integrity assessment.
- Follow-up owner.
- Preventive test or control.

Destructive incidents must not be manufactured in a live shared course account.

## Cleanup requirements

The project must provide a documented and tested cleanup path. Cleanup must distinguish:

- Ephemeral EMR resources.
- ECS services and tasks.
- Load balancers and networking components.
- Neptune resources.
- DynamoDB tables.
- S3 Vectors indexes and vector buckets.
- Optional OpenSearch resources.
- ECR images.
- S3 buckets and retained evidence.
- Terraform state.
- KMS and Secrets Manager retention.

Before cleanup, create a resource inventory. After cleanup, create a second inventory and explain every retained resource. The cleanup agent or script must not delete evidence required for grading before the instructor approves its archival location.

## Optional extensions

Optional work receives credit only after the baseline is complete and measured.

Possible extensions include:

- OpenSearch hybrid hot tier with measured routing policy.
- Incremental dataset updates and graph delta loading.
- Temporal graph queries.
- Citation-context extraction from full text.
- Learned entity-resolution model compared against rules.
- Cross-encoder reranking.
- Multi-Region disaster-recovery design.
- EKS-based self-hosted embedding or LLM service.
- Ray-based distributed embedding generation.
- User feedback loop for relevance labels.
- Graph-based recommendation of underexplored research connections.
- FinOps controller that selects retrieval and model paths under a per-query budget.
- Formal policy checker for agent ownership and authority matrices.

An extension must include motivation, implementation, test, experiment, and cost impact.

## Academic integrity and permitted AI use

This assignment requires AI agents, so using an LLM is not merely permitted; it is part of the specification. That does not permit submitting another student's repository, prompts, labels, results, or report.

Students must not:

- Copy another team's source or agent constitution.
- Share a private solution repository.
- Reuse another team's evaluation gold set.
- Fabricate agent reports, command output, metrics, or cloud screenshots.
- Remove failed runs to make evaluation look cleaner.
- Claim a generated artifact passed tests when no test was run.
- Present placeholder or synthetic papers as real results.

Third-party open-source code must be attributed and its license must permit the intended use. Agent-generated code that substantially reproduces a known source does not erase attribution obligations.

## Practical advice

Start with a tiny corpus and a strict contract. Make every stage observable before increasing scale. A pipeline that cannot explain 1,000 records will not become wiser at 10 million records; it will merely become expensive and mysterious.

Keep deterministic work out of the LLM. DOI normalization, JSON validation, graph traversal templates, score computation, and access control belong in code. Use the LLM where language understanding and synthesis create value, and then verify its output.

Treat agent role files as executable organization design. A vague role description is a vague employee who works at machine speed. Narrow ownership and strong gates are cheaper than heroic debugging.

Commit often, keep prompts and reports, and make failures visible. The point of an agentic workflow is not to pretend agents never fail. The point is to make their failures routable, testable, and repairable.

## Reference links

Agentic workflow references:

- [AgenticScalaAppTutorial repository](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial)
- [AgenticScalaAppTutorial main tutorial](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/blob/master/AgenticScalaAppTutorial.md)
- [Reference genesis prompts](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/blob/master/docs/genesis-prompts.md)
- [Reference CLAUDE.md](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/blob/master/CLAUDE.md)
- [Reference ownership map](https://github.com/0x1DOCD00D/AgenticScalaAppTutorial/blob/master/docs/agents.md)
- [Claude Code subagents](https://code.claude.com/docs/en/sub-agents)
- [Claude Code hooks](https://code.claude.com/docs/en/hooks)
- [Claude Code MCP](https://code.claude.com/docs/en/mcp)

Course-format reference:

- [CS441 Fall 2025 Homework 3](https://github.com/0x1DOCD00D/CS441_Fall2025/blob/main/Homeworks/Homework3.md)

Dataset references:

- [DBLP XML](https://dblp.org/xml/)
- [OpenAlex snapshot](https://help.openalex.org/tutorials/download-the-snapshot/)
- [OpenCitations downloads](https://download.opencitations.net/)
- [Crossref public data file](https://www.crossref.org/services/metadata-retrieval/public-data-file/)
- [arXiv bulk data access](https://info.arxiv.org/help/bulk_data.html)
- [ORCID public data file](https://info.orcid.org/documentation/integration-guide/working-with-bulk-data/)
- [Semantic Scholar datasets API](https://api.semanticscholar.org/api-docs/datasets)
- [S2ORC](https://github.com/allenai/s2orc)
- [Papers with Code data](https://github.com/paperswithcode/paperswithcode-data)

AWS and big-data references:

- [Amazon EMR](https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-what-is-emr.html)
- [Hadoop MapReduce](https://hadoop.apache.org/docs/current/hadoop-mapreduce-client/hadoop-mapreduce-client-core/MapReduceTutorial.html)
- [Apache Spark](https://spark.apache.org/docs/latest/)
- [Amazon Neptune](https://docs.aws.amazon.com/neptune/latest/userguide/intro.html)
- [Amazon DynamoDB](https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/Introduction.html)
- [Amazon S3 Vectors](https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors.html)
- [S3 Vectors metadata filtering](https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-metadata-filtering.html)
- [Amazon OpenSearch Service](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/what-is.html)
- [AWS Step Functions](https://docs.aws.amazon.com/step-functions/latest/dg/welcome.html)
- [Amazon ECS Service Auto Scaling](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service-auto-scaling.html)
- [Amazon EMR managed scaling](https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-managed-scaling.html)
- [Amazon Bedrock](https://docs.aws.amazon.com/bedrock/latest/userguide/what-is-bedrock.html)

Delivery references:

- [Terraform AWS Provider](https://registry.terraform.io/providers/hashicorp/aws/latest/docs)
- [Terraform S3 Vectors vector bucket resource](https://registry.terraform.io/providers/hashicorp/aws/latest/docs/resources/s3vectors_vector_bucket)
- [Terraform S3 Vectors index resource](https://registry.terraform.io/providers/hashicorp/aws/latest/docs/resources/s3vectors_index)
- [sbt](https://www.scala-sbt.org/)
- [Scala 3](https://docs.scala-lang.org/scala3/)

## Closing requirement

The completed project must demonstrate a full chain of accountable computation:

```text
source dataset
  -> versioned manifest
  -> Hadoop transformation
  -> entity decision
  -> Spark graph and score
  -> durable graph and vector storage
  -> runtime retrieval plan
  -> evidence bundle
  -> LLM claim
  -> independent claim verification
  -> API response
  -> audit record
```

It must also demonstrate a full chain of accountable software production:

```text
human intent
  -> orchestrator work order
  -> owning subagent
  -> generated artifact
  -> deterministic tests
  -> independent review
  -> owner repair
  -> human gate
  -> commit
  -> reproducible source-controlled deployment procedure
  -> measured deployment
```

If either chain is missing, ScholarChain is incomplete. The first chain makes the answer trustworthy. The second chain makes the system that produced the answer trustworthy.
