# ScholarChain

ScholarChain is a Scala 3, Hadoop, Spark, AWS, Graph-RAG project. It ingests DBLP plus open scholarly enrichment datasets, resolves author identities, builds a temporal coauthorship graph, and answers collaboration questions with evidence-backed Graph-RAG over Neptune, S3 Vectors, DynamoDB, and S3. Build-time work is done by a hub-and-spoke set of Claude Code subagents; the main session is the orchestrator.

This file is shared project memory and a constitutional file. It contains conventions, not per-run instructions. The authority matrix is the "Agent authority and ownership matrix" section of `README.md`.

@docs/agents.md

## Stack

Scala 3 on an sbt multi-project build; Hadoop MapReduce and Spark on Amazon EMR; S3, Neptune, DynamoDB, S3 Vectors (optional OpenSearch); Bedrock or an instructor-approved model endpoint; ECS Fargate; Step Functions and SQS where asynchronous; Terraform; Secrets Manager and KMS; CloudWatch and OpenTelemetry. One JSON library and one test framework are chosen once and used everywhere.

## Module dependency boundaries

Modules live under `modules/`. Dependencies point only in this direction, with no cycles:

```text
core                       (depends on nothing in the project)
hadoop              -> core
entity-resolution   -> core
spark               -> core
storageApi          -> core             (directory modules/storage-api; the only storage interface module)
storage             -> core, storageApi
rag                 -> core, storageApi
services            -> core, rag
```

- `core` holds domain records, stable identifiers, serialization and configuration contracts. It has no Hadoop, Spark, or AWS SDK types.
- `hadoop`, `entity-resolution`, and `spark` do not depend on each other. They exchange data through contracts in `core` and curated files in S3, not through code.
- Only `storage` talks to S3, Neptune, DynamoDB, S3 Vectors, or OpenSearch from application code.
- `storageApi` (directory `modules/storage-api/`) is the only storage interface module and depends only on `core`. `rag` depends on `storageApi` and must not depend on `storage`. `storage` depends on `storageApi`.
- Only `services` exposes HTTP. Only `rag` plans, retrieves, synthesizes, and verifies.
- A change to this graph is a `build-engineer` change and needs human review.

## Definition of done

`sbt check` is the repository definition of done. It compiles every module, checks formatting, and runs every test. Work is not complete until `sbt check` passes with real output pasted in the report. The Stop hook enforces this for source changes.

## Rules for every agent

1. **One owner per artifact.** Every artifact path has exactly one owning agent, listed in `docs/agents.md`. An agent asked to edit another agent's artifact declines and names the owner. Reviewer-class agents have no write tools.
2. **Feature tests for every behavior change.** No behavior change without a test that fails before and passes after. Module owners write module tests; `test-engineer` writes adversarial and cross-module tests under `tests/**`.
3. **Provenance.** Every data transformation records source dataset and version, input path, rule or code version, output path, and counters. Every runtime claim in an answer links to an evidence identifier. Experiment and documentation claims cite raw results or reports.
4. **Secrets.** Secrets live only in AWS Secrets Manager (encrypted with KMS) or in approved local placeholders (`*.example` files). Never read, print, commit, or paste a secret. Never use `.env*` files.
5. **Terraform only.** All AWS infrastructure is created and changed through Terraform in `infra/terraform/**`. Direct cloud-console mutation, ad-hoc CLI mutation, and SDK-based infrastructure changes are forbidden as an implementation path. The cloud is inspected read-only.
6. **Humans apply and approve.** `terraform apply` and `destroy`, live deployment, data destruction, security changes, and expensive scale changes need explicit human approval. Agents may plan, not apply.
7. **Hooks are policy.** `.claude/hooks/*` and `.claude/settings.json` are executable policy. A blocked command is reported, never worked around.
8. **Constitutional files** (`CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`) are written only by `factory-engineer`, take effect only after human ratification and a fresh session, and may never be self-ratified.
9. **Hub and spoke.** Subagents do not invoke each other. All routing passes through the orchestrator. A blocked agent returns `BLOCKED-ON OWNER` or `BLOCKED-ON EVIDENCE`.
10. **No self-approval.** No agent approves its own work. Review is by `code-reviewer`; gates are passed by the human.
11. **Memory layers.** Role rules live in `.claude/agents/*.md`; shared memory in this file and `docs/agents.md`; one-run details in the work order or `docs/agent-runs/`. Hidden model reasoning is never stored.
12. **One phase, one session.** One project phase uses one fresh orchestrator session (or `/clear`) and normally one commit; a clearly labelled late-fix or repair commit is the exception. This is a process rule; no hook enforces it.

## Commands

- `sbt check`: definition of done.
- `.claude/hooks/validate-agent-files.sh --all`: validate the agent control plane.
- Slash commands in `.claude/commands/`: `/deploy`, `/rollback`, `/incident`, `/run-pipeline`, `/experiment`.
