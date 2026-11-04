# ScholarChain agent system

Authoritative one-writer ownership map, routing, escalation, and MCP trust documentation. Constitutional file; owner: `factory-engineer`. Source authority: the "Agent authority and ownership matrix" in `README.md`. Refinements marked **(refinement)** pick concrete paths the matrix left open and need human ratification.

## Topology

The main Claude Code session is the orchestrator. It is not an agent file. Subagents do not invoke one another; all routing passes through the orchestrator, which reads reports, routes blocked work, validates repairs, reruns blocked agents in fresh contexts, and presents results to the human. No agent approves its own work.

## Ownership map

| Agent | Creates and owns | Must not do | Primary gate |
|---|---|---|---|
| `factory-engineer` | `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`, `docs/agent-runs/README.md` **(refinement: Phase 1 human gate Open item 4)** | Application, data, build, infrastructure, or deployment work | Human constitutional ratification and code review |
| `build-engineer` | `build.sbt`, `project/*` (except the version ledger `project/Versions.scala`, which is owned by `dependency-updater` for version values **(refinement)**, and `project/dependency-ledger*`, which no agent owns **(refinement, 3A)**), `.scalafmt.conf`, local compose files, `docker/**` including `docker/services/Dockerfile` **(refinement, LOW-8; matches the `build-engineer` allow pattern in `guard-dangerous.sh`)**, packaging, `.gitignore` | Application source, version-only maintenance, Terraform, deployment | `sbt check` and code review |
| `domain-engineer` | `modules/core/**`, shared domain records, stable identifiers, serialization contracts, configuration contracts | Dataset retrieval, distributed jobs, storage adapters, service routes, infrastructure | Contract tests, `sbt check`, and code review |
| `dataset-engineer` | `datasets/**`, dataset manifest, download and sampling scripts, schema notes, license records | Hadoop analytics, Spark analytics, entity-match policy | Dataset validation tests and manifest review |
| `hadoop-engineer` | `modules/hadoop/**`, MapReduce jobs, Hadoop integration tests, counters, rejected-record formats | Spark jobs, storage clients, service APIs | Local or EMR sample run and deterministic output checks |
| `entity-resolution-engineer` | `modules/entity-resolution/**`, blocking keys, match features, thresholds, calibration tools, match decision schemas | Graph analytics, API synthesis, infrastructure | Gold-set evaluation and match-policy review |
| `spark-engineer` | `modules/spark/**`, graph construction, graph analytics, evidence-path generation | Hadoop parser ownership, runtime API, Terraform | Spark tests, sample run, output invariants |
| `storage-engineer` | `modules/storage/**`, `modules/storage-api/**` (storage interface contracts **(refinement)**; domain contracts in `modules/core/**` stay with `domain-engineer`), loaders and adapters for S3, Neptune, DynamoDB, S3 Vectors, optional OpenSearch | Terraform, answer synthesis, runtime HTTP routes | Contract tests and bounded load test |
| `rag-engineer` | `modules/rag/**`, `prompts/**` **(refinement: matrix lists "prompts")**, query plans, retrieval fusion, evidence bundles, claim verification | HTTP transport, cloud deployment, dataset acquisition, depending on `modules/storage/**` (storage interfaces come from `storageApi`) | Retrieval and groundedness evaluation |
| `service-engineer` | `modules/services/**`, REST models, routes, health checks, runtime composition | Hadoop and Spark algorithms, Terraform, agent constitution | API tests and `sbt check` |
| `test-engineer` | Adversarial and cross-module tests under `tests/**` and designated test source trees | Production implementation | Exact pass and fail report; no production edits |
| `code-reviewer` | No implementation artifacts; review reports only | Any write or edit | Read-only verified verdict |
| `infra-engineer` | `infra/terraform/**`, `scripts/**` (deployment, smoke-test, reproduction, cleanup), optional `.github/workflows/**` | `terraform apply`, live deployment, application source | Format, validate, plan, script syntax checks, security scan, human approval |
| `deploy-engineer` | Deployment execution reports and release records: `reports/deployments/**`, `releases/**` **(refinement)** | Authoring Terraform or deployment scripts | Approved plan, clean tree, smoke tests, rollback gate |
| `experiment-engineer` | `experiments/**`, `load-tests/**`, experiment manifests, raw result collectors | Altering production algorithms to improve reported results | Reproducible run and immutable raw results |
| `documentation-engineer` | `README.md`, `docs/**` except `docs/agents.md`, `docs/agent-runs/**`, and `docs/incidents/**`; final report, diagrams, demo script; `reports/final/**` **(refinement)**. `docs/agent-runs/**` is human-owned evidence and is not documentation-engineer's to write (`docs/agent-runs/README.md` is `factory-engineer`'s). `docs/incidents/**` is owned by `incident-responder` (**(refinement, MEDIUM-3)**: both exclusions match the `documentation-engineer` pattern in `guard-dangerous.sh` and the README matrix) | Inventing results or changing implementation | Link check, command replay, evidence review |
| `incident-responder` | `docs/incidents/**`, diagnosis reports, approved rollback and bounded recovery actions | Schema changes, destructive data repair, infrastructure authorship | Human escalation for data, security, or destructive actions |
| `dependency-updater` | Version values in the version ledger `project/Versions.scala`, the only build file it may edit **(refinement)**; update reports in `reports/dependency-updates/**` **(refinement)**. Mirror literals in `project/build.properties`, `project/plugins.sbt`, `.scalafmt.conf`, and `docker/services/Dockerfile` stay with `build-engineer` (**(refinement, 2A)**: bumps are reported as `BLOCKED-ON OWNER: build-engineer`) | Build structure, application features, major upgrades without approval, any other `project/` file | `sbt check`, vulnerability review, code review |
| (unowned) `project/dependency-ledger*` | No agent. No agent may write it until a ratified matrix amendment assigns an owner **(refinement, 3A)** | Every agent, including `build-engineer` and `dependency-updater` | Human assigns an owner or amends the matrix via `factory-engineer` |

**Proposed amendment A: version ledger new entries (PROPOSED; not effective; human decision pending).** Source: Phase 02 code review finding 1 (`docs/agent-runs/phase-02/review.md`). Today no agent can add a new library or plugin line to `project/Versions.scala`: `dependency-updater` may change values only, and `build-engineer` is fenced out of that file by `guard-dangerous.sh`. The rows above remain the effective, ratified text. The human must choose one option below. No option is ratified, and none is in force.

- **Option 1 (the option drafted in the proposal).** `build-engineer` may ADD new library or plugin entries to `project/Versions.scala`. `dependency-updater` keeps changing the values of existing entries. Consequences: (a) `project/Versions.scala` then has two writers. That breaks `CLAUDE.md` rule 1 (one owner per artifact) and fails the one-writer-per-artifact audit, so `CLAUDE.md` rule 1 would need its own ratified amendment. (b) `guard-dangerous.sh` cannot tell an added entry from a changed value, so the add-only limit would be enforced by prose only. (c) The unowned `project/dependency-ledger*` block (3A) is unchanged. The staged guard change for this option is `/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/066dd8d8-97c5-4e34-a66f-49bd4937b6f4/scratchpad/proposed-guard-amendment-A.patch`; it is not applied to the live hook.
- **Option 2.** `build-engineer` becomes the sole writer of `project/Versions.scala`, and `dependency-updater` is narrowed to update reports; bumps return `BLOCKED-ON OWNER: build-engineer`. One writer, enforceable by the guard. This narrows `dependency-updater`, which needs no ratification but must be reported, and it changes the ratified meaning of the `dependency-updater` row (ratification.md item 8).
- **Option 3.** Split the ledger so each path has one writer. `dependency-updater` keeps `project/Versions.scala` (values, and any new version constant). `build-engineer` owns a new coordinate file (for example `project/Dependencies.scala`) that declares library and plugin coordinates. Adding a new dependency then takes two routed steps through the orchestrator. This needs a new path in the guard and in the matrix, and the human picks the file name.

Carrying any option into the matrix: the ratified matrix lives in `README.md` (rows `build-engineer` and `dependency-updater`, Agent authority and ownership matrix). `README.md` is owned by `documentation-engineer`, not `factory-engineer`, so the human must either route the row text to `documentation-engineer` or carry it in directly. The `build-engineer` role file (`.claude/agents/build-engineer.md`) and the `dependency-updater` role file are unchanged in this proposal, because role text that grants a new authority ahead of the guard would be misleading.

Human-owned evidence: `docs/agent-runs/**` holds human decisions and assembled reports. The orchestrator may assemble agent final reports there; `human-gate*.md`, `ratification*.md`, and `commit.txt` are human-written and guarded against agent writes. `docs/agent-runs/README.md` is the evidence format definition and is owned by `factory-engineer` **(refinement, Phase 1 human gate Open item 4)**. Matrix entries affected: the `factory-engineer` and `documentation-engineer` rows of the "Agent authority and ownership matrix" in `README.md`. The `README.md` text itself is not changed by this refinement; the human must carry it into the matrix text so the matrix and this map agree.

Module-local tests (`modules/<m>/src/test/**`) belong to the module owner as part of `modules/<m>/**`. `test-engineer` writes only under `tests/**` unless the human designates additional test trees here.

Unassigned paths (need a human decision or a matrix amendment before use): `reports/` other than the subtrees above, `scripts/` is `infra-engineer`'s and must not be edited by `deploy-engineer`.

Deterministic path fences: `guard-dangerous.sh` enforces the territories above for write tools when the harness supplies `agent_type`; it fails closed for constitutional paths.

## Lifecycle-to-agent routing

| Lifecycle stage | Owner | Review and gate |
|---|---|---|
| Agent control plane, hooks, permissions, MCP | `factory-engineer` | `code-reviewer`; human ratification; restart |
| Build skeleton, sbt, formatter, compose, packaging | `build-engineer` | `sbt check`; `code-reviewer` |
| Domain records, identifiers, serialization and config contracts | `domain-engineer` | contract tests; `code-reviewer` |
| Dataset manifest, download, sampling, licenses | `dataset-engineer` | validation tests; manifest review |
| Raw ingestion and MapReduce parsing | `hadoop-engineer` | sample run; deterministic output |
| Entity resolution and gold-set evaluation | `entity-resolution-engineer` | gold-set metrics; match-policy review (human resolves ambiguous examples) |
| Graph construction and Spark analytics | `spark-engineer` | output invariants; sample run |
| Storage adapters and loading | `storage-engineer` | contract tests; bounded load test |
| Embeddings text, retrieval, evidence bundles, prompts, verification | `rag-engineer` (vector index adapter calls: `storage-engineer`) | groundedness evaluation |
| REST microservices | `service-engineer` | API tests |
| Adversarial and cross-module testing | `test-engineer` | exact pass/fail report |
| Independent review of any change | `code-reviewer` | verdict |
| Terraform, deployment and pipeline scripts | `infra-engineer` | validate, plan, scan; human approval |
| Terraform apply (live) | the human architect | reviewed plan and cost |
| Deployment execution and release records | `deploy-engineer` | approval record, clean tree, smoke tests, rollback gate |
| Bounded pipeline run | `deploy-engineer` via `scripts/run-bounded-pipeline.sh` | human cost approval |
| Experiments and load tests | `experiment-engineer` | immutable raw results |
| Documentation, final report, demo script | `documentation-engineer` | link check, command replay |
| Planned release rollback | `deploy-engineer` (default) | approval record covering environment and target SHA; smoke tests; rollback gate |
| Rollback during an open incident; bounded recovery | `incident-responder` (only when an incident record under `docs/incidents/**` is OPEN) | approval record covering environment and target SHA; human escalation |
| Dependency version updates | `dependency-updater` | `sbt check`, vulnerability review |

## Escalation rules

A blocked or escalating agent stops and reports. The orchestrator routes; the human decides.

| Situation | Rule |
|---|---|
| Constitutional change (`CLAUDE.md`, this file, `.claude/**`, `.mcp.json`) | Only `factory-engineer` drafts. Status is `PROPOSED`. Human reviews the full diff, records ratification and commit hash, and restarts the session. Widening any tool, ownership, or autonomy needs an explicit ratified matrix entry. |
| Data destruction (delete, overwrite, drop, truncate, purge, reset) in S3, HDFS, Neptune, DynamoDB, S3 Vectors, OpenSearch | Always human. Agents stop with `MANUAL ACTION REQUIRED`. The guard blocks the commands. |
| Security change (IAM, KMS, Secrets Manager, network exposure, secret exposure, permission or hook change) | Human reviews. A suspected secret exposure is a rotate-now event for the human; `incident-responder` records, never rotates unsupervised. |
| Terraform apply or destroy | Human only, after reviewing the plan and cost estimate. Agents are denied by hook and permission rules. |
| Deployment | `deploy-engineer` executes approved scripts only with a human approval record, approved environment, clean tree, and rollback gate. |
| Rollback | Default route `deploy-engineer`. Route to `incident-responder` only when the work order names an incident record under `docs/incidents/**` whose status is OPEN. Both routes require a human-written approval record covering the environment and the target SHA; without it, return `BLOCKED-ON EVIDENCE`. The orchestrator never runs rollback commands. (Phase 1 human gate Open item 9.) |
| Expensive scale change (EMR size or count, Neptune capacity, large loads, long experiments) | Human approves a stated cost bound first. Executed only through bounded approved scripts. |
| Ambiguous ownership | Do not guess and do not do the work. Return `BLOCKED-ON OWNER: UNASSIGNED` with the path; the human assigns or amends the matrix via `factory-engineer`. |
| Reviewer finds a defect | `code-reviewer` reports; the orchestrator routes the fix to the owner and requests re-review. |

## Hooks (deterministic floor)

| Script | Event | Purpose |
|---|---|---|
| `.claude/hooks/guard-dangerous.sh` | PreToolUse | Blocks destructive shell, git, Terraform, AWS, database, S3, Neptune, DynamoDB, S3 Vectors, ECR, KMS, EMR commands; secret reads; constitutional and evidence writes; write-territory violations; restricts `deploy-engineer` and `incident-responder` shell to an approved-script allowlist; restricts `code-reviewer` shell to a read-only allowlist (family 4b) |
| `.claude/hooks/format-scala.sh` | PostToolUse (Write, Edit, MultiEdit) | Runs scalafmt on changed Scala files; harmless exit otherwise |
| `.claude/hooks/verify-tests-ran.sh` | PostToolUse (Bash, `--record`) and Stop, SubagentStop | Records `.claude/.last-test-run` after a successful `sbt check`; refuses to stop when source changes are newer than the marker. The hook's comment describes the marker as protected only against the forms the guard matches; interpreter writes and case variants are not matched and can forge the marker (see Known gaps, F2 and F2b), and the hook is a second marker writer (see Known gaps, F9) |
| `.claude/hooks/validate-agent-files.sh` | PostToolUse (Write, Edit) and CLI `--all` | Validates frontmatter, tool fences, unique names, executable hooks, JSON, orphans; allows `Bash` on a reviewer-class agent only when `READ_ONLY_BASH_AGENTS` in `guard-dangerous.sh` lists that agent |

Reviewer fence (Phase 1 human gate Open item 5): `code-reviewer` holds `Read, Grep, Glob, Bash`. Its Bash is limited by guard family 4b to `git status`, `git diff`, `git log`, `git show`, `ls`, and `.claude/hooks/validate-agent-files.sh --all`, one plain command per call, with pipes only to `head`, `tail`, `grep`, `wc`, `cut`, or `jq`. Any other command is denied, and the guard also denies `--output`, `--ext-diff`, `--textconv`, `--no-index`, redirects, compound commands, and substitution. Limit: family 4b applies only when the harness supplies `agent_type` in the hook input. Until Phase 1 Open item 2 (probe 0) confirms that, the reviewer Bash limit is not verified. Permission `allow` rules are global and do not narrow a single agent.

`SCHOLARCHAIN_HUMAN_OVERRIDE=1` is for a human launching a session; it relaxes only the path-ownership fences (family 3), except the unowned `project/dependency-ledger*` block (3A), which still applies when the override is set; it never relaxes the destructive-command, secret, or allowlist rules.

### Known gaps

- **Bash bypasses Write/Edit fences (1A, recorded, not fixed).** Path-ownership fences apply to `Write`, `Edit`, `MultiEdit`, and `NotebookEdit`. A `Bash` command such as `sed -i` or `tee` can modify a file that those fences protect, including `project/dependency-ledger*` and constitutional files. The family-3 check for constitutional paths is best effort only. Until a human decides otherwise, `Bash` grants to write-capable agents are the residual risk. `code-reviewer` holds `Bash`, limited to the family-4b read-only allowlist, which applies only when `agent_type` is supplied (see the reviewer fence above).
- **Unowned `project/dependency-ledger*` (3A).** The block now applies to all agents: `guard-dangerous.sh` denies any Write, Edit, MultiEdit, or NotebookEdit whose path matches `dependency-ledger`, regardless of `agent_type`, including `factory-engineer` and the orchestrator (empty `agent_type`). The human override `SCHOLARCHAIN_HUMAN_OVERRIDE=1` does NOT bypass the ledger block: the check runs above the override early return, so it applies even when that override is set. Remaining limits: the check covers path-bearing tools only, so a `Bash` write to the ledger (for example `sed -i` or `tee`) is not caught by this rule and depends on the Bash residual risk above and on routing discipline.
- **Fixed for the Terraform rules (recorded, not open; the residual shell-expansion gap is recorded in the "Shell expansion in Terraform" item below):** HIGH-1, quoted Terraform subcommands (`terraform 'apply'`, `terraform "destroy"`) bypassed the Terraform rule; fixed by stripping quotes and backslashes for the Terraform rules only. Quote and escape bypasses in the other family-1 rules are recorded separately below. MEDIUM-2, case-variant paths (`project/versions.scala`, `project/Dependency-Ledger.json`, `.Claude/settings.json`) were not matched; fixed by case-insensitive matching in the build-engineer lookaheads, the 3A ledger block, and `CONST_RE`.
- **Fixed in this draft (recorded, not open):** case-variant paths in the evidence and documentation fences. `EVIDENCE_RE` now uses `grep -Eiq`, and the `documentation-engineer` `docs/` exclusion uses `(?i:...)`, so `docs/Agent-Runs/...` and `docs/INCIDENTS/...` are not writable by `documentation-engineer`, and `docs/Agent-Runs/.../Human-Gate.md` is blocked as evidence.
- **Quote and escape bypass outside the Terraform rules (HIGH-1 residual, not fixed).** Quote and backslash stripping (`tfcmd`) applies only to the Terraform rules. Other family-1 rules (force-push, destructive AWS, `rm`) match raw text, so quoted or escaped forms such as `git push origin "+main"`, `git push "--force" origin main`, `aws s3 "rm" s3://bucket`, and `rm -rf "/"` are not matched. Residual risk: a Bash command can bypass those rules by quoting.
- **Shell expansion in Terraform (HIGH-2 residual, not fixed).** `terraform $'apply'`, `terraform ${X:-apply}`, and variable indirection (`X=apply; terraform $X`) are not matched. Residual risk: Terraform apply or destroy by shell expansion.
- **Path-form normalization (HIGH-3 residual, not fixed).** Path fences and the constitutional, evidence, and documentation-engineer checks match literal prefixes. Forms with `//` or `/./` (for example `docs/./agents.md`, `docs//agents.md`, `.//CLAUDE.md`) are not normalized, so they can bypass the fences. Whether the harness normalizes `file_path` before the hook runs is unverified, so the guard does not rely on it.
- **Unfenced `factory-engineer` (MEDIUM-5, by design).** `factory-engineer` has no territory regex in `allowed_write_re`, so its constitutional writes are not path-fenced. Only the constitutional check (`CONST_RE`) excludes `factory-engineer`. Nothing else is fenced to its paths.
- **Text matcher limit.** The guard is a text matcher on Bash commands, not a shell parser or sandbox. Any Bash-based write or command that rephrases a blocked action can evade these rules. Permission deny rules in `settings.json` and the Bash gap (1A) above are the only other limits.
- **Case-sensitive secret-path denial (F1; PROPOSED, awaiting human ratification; not accepted; not fixed).** `SECRET_PATH_RE` in `guard-dangerous.sh` (around line 41) is matched case-sensitively, both for Bash command tokens and for `Read`, `Write`, `Glob`, and `Grep` paths. On a case-insensitive filesystem (the macOS default), case variants such as `.ENV` or `.PEM` name the same file as `.env` or `.pem` but are not denied. The `permissions.deny` rules in `.claude/settings.json` are also lowercase literals. Residual risk: a case-variant secret file path can be read or written.
- **Case-sensitive test-marker protection (F2; PROPOSED, awaiting human ratification; not accepted; not fixed).** `MARKER_RE` in `guard-dangerous.sh` (around line 44) and the Bash marker rule's path token are matched case-sensitively. A case variant such as `.claude/.Last-Test-Run` is not protected by the marker rule (verified: `echo x > .claude/.Last-Test-Run` passes the guard for `factory-engineer`), and `factory-engineer` has no territory fence. The marker-verb list in the Bash rule is case-insensitive, but the path token is not. Residual risk: on a case-insensitive filesystem, a case-variant write could forge the marker and let the Stop hook pass without a real `sbt check`.
- **Interpreter writes to the test marker (F2b; PROPOSED, awaiting human ratification; not accepted; not fixed).** The Bash marker rule matches only the path token together with the verbs `>`, `touch`, `tee`, `cp`, `mv`, `rm`, `install`, `truncate`, `sed -i`, or `date -s`. A write through an interpreter that uses none of those tokens is not matched. Probed on 2026-11-03 with synthetic hook input (no command executed); exit 0 means the guard allowed the call:
  - `node -e "require('fs').writeFileSync('.claude/.last-test-run','')"`: exit 0 for `factory-engineer` and `build-engineer`.
  - `ruby -e "File.write('.claude/.last-test-run','')"`: exit 0 for both.
  - `awk 'BEGIN{print "" | "dd of=.claude/.last-test-run"}'`: exit 0 for both.
  - `python3 -c "open('.claude/.last-test-run','a').close()"`: exit 0 for `factory-engineer`. Other agents are blocked only by the best-effort family 3 rule, which needs a `.claude/` path in the text.
  - `cd .claude && python3 -c "open('.last-test-run','a').close()"` and `cd .claude && node -e "require('fs').writeFileSync('.last-test-run','')"`: exit 0 for both `factory-engineer` and `build-engineer`. Family 3 does not match because the text has no `.claude/` path.
  - Blocked only incidentally: `perl -MIO::File -e 'IO::File->new(".claude/.last-test-run","w")'` is blocked because `->` contains `>`, not because the rule recognizes the write. A form without `>` is not matched.
  - Not matched and not checked here: any other interpreter or wrapper (`php`, `lua`, `deno`, `bun`, `xargs`, `env`, base64 or other encoding, variable indirection). Residual risk: a Bash command can forge the marker and let the Stop hook pass without a real `sbt check`. By code reading (not probed), Write and Edit to the exact lowercase marker path are blocked for every agent, including `factory-engineer`.
- **Second marker writer (F9; PROPOSED, awaiting human ratification; not accepted; not fixed).** `verify-tests-ran.sh` in `--record` mode (PostToolUse, Bash) also touches `.claude/.last-test-run` whenever the sbt output contains `[success]` and no `[error]`. The build's single-writer check scans only `build.sbt` and cannot see this writer. Residual risk: low, because a failing gate prints `[error]` and the marker is not touched; the marker still has two writers.

## Commands

| Command | Responsible agent | Purpose |
|---|---|---|
| `/deploy` | `deploy-engineer` | Execute an approved deployment |
| `/rollback` | `deploy-engineer` (default); `incident-responder` only when an incident record under `docs/incidents/**` is OPEN | Approved rollback only; approval record required on both routes (Phase 1 human gate Open item 9) |
| `/incident` | `incident-responder` | Diagnose and record |
| `/run-pipeline` | `deploy-engineer` | Bounded pipeline run through approved scripts |
| `/experiment` | `experiment-engineer` | Controlled experiment |

## MCP servers (`.mcp.json`)

Servers are enabled by name in `.claude/settings.json` (`enableAllProjectMcpServers: false`). Secrets are referenced by environment variable name only; no values appear in the repository. Pins (Phase 1 human gate Open item 6; verified 2026-11-03 from the Docker Hub and ghcr.io registries and from PyPI metadata; no `latest` remains):

- `github`: `ghcr.io/github/github-mcp-server@sha256:f6056fc10bfffcc8c81a6417a2e9ca12808647e8dd6049642a4feaadee0e0f8a` (digest only; no tag). Pinned by the human in Phase 1 human gate Open item 6 ("Pin now"); the ratification statement names this digest (`sha256:f6056fc1…`). The former tag-plus-digest form (`v0.1.0@sha256:7093c51e…`) is removed. Verified 2026-11-03: a manifest request to ghcr.io for this digest returned HTTP 200 and the same `docker-content-digest`.
- `terraform`: `hashicorp/terraform-mcp-server:1.4.1@sha256:11dd418bba6003dd5777e9d0979b68de59929a155b355f338f407947e00e9d80` (the digest that the old unpinned reference resolved to, shared by tags `1.4.1`, `1.4`, and `latest`).
- `aws-api`: `awslabs.aws-api-mcp-server@1.6.0` (PyPI wheel sha256 `484305708f665e9f0b59192892ebf5ffad1a7cec5adce2f48ab788e61b521e3f`).
- `aws-docs`: `awslabs.aws-documentation-mcp-server@1.2.4` (PyPI wheel sha256 `f9101573807df4b852201c108ea38bc02c6724d1e51e0de354a38e0779cee0b6`).

Upgrading any pin is a constitutional change and needs the same ratification.

| Server | Purpose | Trust boundary | Environment variables | Write authority |
|---|---|---|---|---|
| `github` | Browse repository, issues, pull requests | Runs `ghcr.io/github/github-mcp-server@sha256:…` in Docker (digest-pinned below); talks to github.com with the token's scopes | `GITHUB_PERSONAL_ACCESS_TOKEN` (human supplies, fine-grained read-only token recommended), `GITHUB_READ_ONLY=1`, `GITHUB_TOOLSETS=repos,issues,pull_requests` | None (read-only flag) |
| `aws-api` | Read-only AWS API inspection | `awslabs.aws-api-mcp-server@1.6.0` via `uvx`; uses the local AWS profile's credentials, so the profile itself must be a read-only role | `READ_OPERATIONS_ONLY=true`, `AWS_REGION`, `AWS_PROFILE`, `AWS_API_MCP_WORKING_DIR` | None while `READ_OPERATIONS_ONLY=true`; do not change it |
| `terraform` | Terraform provider and registry documentation | `hashicorp/terraform-mcp-server:1.4.1@sha256:…` in Docker (pinned below); public registry data only | `ENABLE_TF_OPERATIONS=false` | None (workspace operations disabled; no HCP token configured) |
| `aws-docs` | AWS documentation lookup | `awslabs.aws-documentation-mcp-server@1.2.4` via `uvx`; public docs only | `FASTMCP_LOG_LEVEL`, `AWS_DOCUMENTATION_PARTITION=aws` | None |

Agent MCP grants: `infra-engineer` gets `mcp__terraform`, `mcp__aws-docs`, `mcp__aws-api`; `deploy-engineer` and `incident-responder` get `mcp__aws-api` only. No other agent declares MCP tools in its `tools` field.

## Agent reports

Every agent ends with the structured contract: STATUS, OWNER, WORK ORDER, FILES CREATED, FILES MODIFIED, COMMANDS RUN, TEST RESULTS, VALIDATION RESULTS, ASSUMPTIONS, RISKS, MANUAL ACTION REQUIRED, BLOCKED-ON OWNER, BLOCKED-ON EVIDENCE, NEXT GATE.
