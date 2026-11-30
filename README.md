# ScholarChain

**Student:** Kim Ngan Tran, ktran70@uic.edu. **Course:** CS441. **Repository:** <https://github.com/ktran37/ScholarChain> (privacy and instructor access are set by the human). **Final tag:** `final` (marks the submitted commit; `git rev-list -n 1 final` shows it). **Video:** <https://youtu.be/5lEImj1jUN8> (recorded by the human on 2026-11-30 from archived evidence, no live stack).

This README is the submission. The [course assignment](docs/course-assignment.md#course-assignment-kept-for-reference) was moved to `docs/course-assignment.md` on 2026-11-30, unchanged except for two dated correction notes and link fixes; the ratified [authority matrix](#agent-authority-and-ownership-matrix) stays at the end of this file. Earlier evidence cites this file by line number; those numbers refer to the file at the commit cited there (`git show ad262f3:README.md` shows the last version before this part; `git show a384234:README.md` the last version that held the course text).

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
| Elasticity | EMR 2 to 3 nodes and back (B1); embedding worker 0 to 1 to 0 (C, F). The API never scaled out in D; **in Phase 17's G it scaled out 1 to 3 and back in to 1**, at about 247 requests per minute against its target of 60 per task. **The graph service did not scale** in G (CPU average at most 48.0 % against its 60 % target) | AWS | [experiments 3](docs/experiments.md#3-elasticity-the-course-scaling-table-against-what-was-built-and-shown), [experiments 2.8](docs/experiments.md#28-experiment-g-api-and-graph-service-elasticity-phase-17) |
| Query load | 154 of 154 answered at 1, 3, 5, 10 clients; p50 12,162 ms at 1 client, 31,018 ms at 10 | AWS | [experiments 2.5](docs/experiments.md#25-experiment-d-query-load-1-3-5-and-10-clients) |
| Retrieval, 34 labelled questions | 15 coauthor questions: recall@1 1.0 (graph-only and fused). 10 title questions: refused at planning, 0. Fused added nothing measurable over graph-only | AWS run, scored offline | [evaluation 4](docs/evaluation.md#4-group-3-retrieval) |
| Answers, 42 questions | Returned claims supported: 41 of 53. Unsupported questions refused: 8 of 8. False abstentions: 3 of 24 | AWS run, scored offline | [evaluation 5](docs/evaluation.md#5-group-4-answer-quality) |
| Rankings and bridges (research questions) | Computed by Spark at both scales, but **the live system answered no ranking question**: one 504, then five abstentions, on the smoke script's default "most collaborative researchers in distributed systems" since 2015 and variants without the topic. No live bridge question is recorded | AWS | [run status, smoke tests after A4](docs/agent-runs/phase-15/run-status.md), [responses](docs/agent-runs/phase-15/verification/smoke-after-a4/) |
| Failure and recovery | Poison message dead-lettered after 3 receives, queue recovered (planned). B4 FAILED (unplanned): one Neptune load recorded `OUT_OF_MEMORY_ERROR` on `db.t4g.medium` | AWS | [incident records](docs/incidents/), [experiments 5](docs/experiments.md#5-failures-and-attempts) |
| Reproducibility | Fresh-clone build passes (in the [final run](#format-compile-test-and-package) only at the second attempt); derived set byte-identical. The first local replay suite FAILED and is kept; the rerun succeeded with equal counts, not equal files | local | [evaluation 8](docs/evaluation.md#8-group-7-reproducibility) |

**Costs** ([experiments 4](docs/experiments.md#4-costs-and-limits), [evaluation 12](docs/evaluation.md#12-cost-summary-and-missing-data)), against a $25 cumulative cap:

| Line | Billed, read 2026-11-23 (a lower bound) | Billed, read 2026-11-30 (a lower bound) |
|---|---|---|
| AWS | $3.78 | $6.18 |
| Anthropic | $0.63 | $0.71 |
| Voyage | $0 | $0 |
| Total | $4.41 | $6.89 (27.56 % of the cap) |

Both readings are spend to date, read from the bills by the human; no agent made a cost call ([experiments 4.1](docs/experiments.md#41-billed-amounts-read-by-the-human), [run status](docs/agent-runs/phase-17/run-status.md), 2026-11-30 entry). A second statement by the human on 2026-11-23 gave about $6 billed and $8 to $10 in total, as an estimate. Phase 16 added $0.0157 of model calls (per-call estimate) and a key store estimated at $0.02. The Phase 17 redeploy, up about 21 hours, is estimated at about $3.5 to $4.4 from public prices; the billed change from 2026-11-23 to 2026-11-30 is +$2.48 (derived), which also covers anything else billed in between, and billing lags by up to about a day ([experiments 4.4](docs/experiments.md#44-phase-17-redeploy-window-an-estimate-and-the-billed-change)). A final bill is not recorded.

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

1. **Clone and check out.** `git clone https://github.com/ktran37/ScholarChain.git`, then check out the submitted tag `final` (`git checkout final`; `git rev-list -n 1 final` shows its commit).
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

State on 2026-11-24; rows D11, D13, D14, D19 and D20 were updated on 2026-11-30 for the Phase 17 redeploy, and rows D01, D03, D17 and D18 on 2026-11-30 after the final review and the Phase 17 gates and before the final tag was placed, and D05 reworded on 2026-11-30. "Done" means present and reviewed or test-covered in this repository. The Phase 17 pages passed the final review ([P17-WO-12](docs/agent-runs/phase-17/reviews/P17-WO-12-code-reviewer.md), APPROVE; [review reports](docs/agent-runs/phase-17/reviews/)) and the [Phase 17 human gate](docs/agent-runs/phase-17/human-gate.md) (2026-11-28, ACCEPT WITH CONDITIONS, accepted commit `b1425ab`); the redeploy edits are covered by the [redeploy results gate](docs/agent-runs/phase-17/human-gate-redeploy-results.md) (2026-11-30, ACCEPT WITH CONDITIONS).

| ID | Deliverable | State | Where |
|---|---|---|---|
| D01 | Private repository | partial: the final tag `final` marks the submitted commit (header line); privacy and instructor access are set by the human, and the repository holds no evidence of them | [repository](https://github.com/ktran37/ScholarChain) |
| D02 | Agentic constitution | done; one module-graph line of `CLAUDE.md` awaits an amendment | [CLAUDE.md](CLAUDE.md), [agents.md](docs/agents.md), [.claude](.claude/), [.mcp.json](.mcp.json) |
| D03 | Agent run evidence | done to Phase 17: the Phase 17 human gate is signed (2026-11-28, ACCEPT WITH CONDITIONS, accepted commit `b1425ab`), and the redeploy results have their own gate (2026-11-30, ACCEPT WITH CONDITIONS); phase 00 and 02 to 13 indexes are retrospective and labelled | [agent-runs](docs/agent-runs/), [Phase 17 gate](docs/agent-runs/phase-17/human-gate.md), [redeploy results gate](docs/agent-runs/phase-17/human-gate-redeploy-results.md) |
| D04 | Deterministic build | done; in the final run the first `sbt clean check` attempt failed on one timed-out test and the second passed | [build.sbt](build.sbt), [baseline log](docs/agent-runs/phase-17/verification/check-baseline-ad262f3.log), [final run](docs/agent-runs/phase-17/verification/p17-wo-09/08-test-totals.txt) |
| D05 | Dataset package | partial: four datasets in the manifest and pipeline, DBLP plus three enrichment sources (OpenAlex, Crossref, ORCID); OpenAlex and Crossref are real bounded samples used on AWS; ORCID is synthetic and links to nothing in the committed samples and every AWS run, and real only as a bounded 63-record subset in one local rerun; DBLP works link to the two real ones (OpenAlex, Crossref) on the committed sample only, not in the Phase 15 AWS runs. The real ORCID subset (63 public records, 2026-11-28, git-ignored cache only, deleted by 2026-12-31) was used in one local rerun only: work IDs in several source records 40 to 45, every other README linkage counter unchanged, ORCID people not identity-resolved, so the researcher count (205 to 3,576) is inflation, not linkage; no instructor approval of it is recorded ([limitations](#known-limitations), [report](docs/agent-runs/phase-17/agent-reports/P17-LATE-04c-spark-engineer.md)). The manifest's status line (rewritten 2026-11-28, P17-LATE-02) records which human gates accepted which manifest version (Phases 3, 5 and 15, each within its quoted scope) and four decisions made in chat on 2026-11-20 with no human-written record before them (the DBLP Range request, sizing by Hadoop work elements, the Experiment A target of about 10,500 works, keeping the unfiltered head prefixes); later human-written records accept their results, but none approves the Range request itself ([report](docs/agent-runs/phase-17/agent-reports/P17-LATE-02-dataset-engineer.md)) | [manifest](datasets/dataset-manifest.yaml), [samples](datasets/samples/), [scripts](datasets/scripts/) |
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
| D17 | Documentation package | done: Phase 17 pages from P17-WO-01 to -03 and -06, reviewed in P17-WO-08 (A: REQUEST CHANGES, then [APPROVE WITH CONDITIONS](docs/agent-runs/phase-17/reviews/P17-WO-08-code-reviewer-A-round-3.md) in round 3; [B](docs/agent-runs/phase-17/reviews/P17-WO-08-code-reviewer-B.md): APPROVE WITH CONDITIONS) and the final review ([P17-WO-12](docs/agent-runs/phase-17/reviews/P17-WO-12-code-reviewer.md), APPROVE), accepted with conditions in the [Phase 17 gate](docs/agent-runs/phase-17/human-gate.md); the redeploy edits are covered by the [redeploy results gate](docs/agent-runs/phase-17/human-gate-redeploy-results.md) | [architecture](docs/architecture.md), [lineage](docs/data-lineage.md), [threat model](docs/threat-model.md), [limits](docs/service-limits.md), [runbook](docs/runbook.md), [evaluation](docs/evaluation.md), [API](docs/api-reference.md) |
| D18 | Final report | done: from P17-WO-05, passed the final review ([P17-WO-12](docs/agent-runs/phase-17/reviews/P17-WO-12-code-reviewer.md), APPROVE) and accepted with conditions in the [Phase 17 gate](docs/agent-runs/phase-17/human-gate.md); the redeploy edits are covered by the [redeploy results gate](docs/agent-runs/phase-17/human-gate-redeploy-results.md); at a path the ratified map allows (the course names `reports/final-report.md`) | [final report](reports/final/final-report.md) |
| D19 | Demonstration video | done (recorded and linked): recorded by the human on 2026-11-30 from archived evidence and the recorded results of 2026-11-29, with no live stack; [script](docs/demo-script.md) (P17-WO-05, updated for the redeploy) | <https://youtu.be/5lEImj1jUN8> |
| D20 | Cleanup evidence | Phase 17 redeploy: tagged inventory before (259) and after (154), "251 destroyed", state 0. Phase 15: inventory after cleanup archived; its before-cleanup tag inventory was missed | [Phase 15](docs/agent-runs/phase-15/verification/inventory-after-cleanup/README.md), [Phase 16](docs/agent-runs/phase-16/verification/inventory-cleanup/README.md), [Phase 17](docs/agent-runs/phase-17/verification/p17-redeploy/live/) |

---

The ratified agent authority matrix below is kept from the [course assignment](docs/course-assignment.md), which now holds the rest of the course text; `CLAUDE.md` and `docs/agents.md` name this README section as the authority.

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

