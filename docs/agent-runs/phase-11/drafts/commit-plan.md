# Phase 11 commit plan (draft for the human)

Prepared by the orchestrator on 2026-11-16, following README "Git logistics": one phase per commit; the message names the phase and the owning agents; stage by path, never `git add -A`; no secrets, `.env`, Terraform state, full datasets or build outputs (`target/`); no history rewrite or force push. Nothing is committed until you say so, after you have written `human-gate.md`.

## Before committing

1. You write `docs/agent-runs/phase-11/human-gate.md` (for example from `drafts/gate-record-completed-proposal.md`), sign it, and save it.
2. Confirm the tree is the one P11-WO-07 tested (prints the same value twice; see `verification/p11-wo-07/code-diff-command.txt`):

```bash
cat docs/agent-runs/phase-11/verification/p11-wo-07/code-diff-sha256-after.txt
```

```bash
(git diff HEAD -- . ':!docs' ':!README.md'; git ls-files --others --exclude-standard -- . ':!docs' | sort | xargs cat) | shasum -a 256
```

## Commit 1: the phase

Stage by path (dry run on 2026-11-16 after the drafts were written: 421 paths (after P11-REPAIR-25 and the D1-10 note), equal to every entry in `git status --short --untracked-files=all`, 0 under `target/`; your `human-gate.md` adds one more):

```bash
git add -- build.sbt project/src/test/scala/VersionLedgerSpec.scala modules/core/src modules/hadoop/src modules/entity-resolution/README.md modules/entity-resolution/src modules/spark/README.md modules/spark/src modules/storage-api/src modules/storage/src modules/rag/src prompts modules/services/src scripts/run-bounded-pipeline.sh scripts/emr tests/adversarial/src docs/embeddings.md docs/entity-resolution.md docs/graph-analytics.md docs/rest-api.md docs/runtime-agents.md docs/storage.md docs/agent-runs/phase-11
```

Check before committing (expect `0`; after the commit, `git status --short` should be empty):

```bash
git diff --cached --name-only | grep -cE 'target/|\.env|tfstate'
```

Paths by owner:
- build-engineer: `build.sbt` (adversarial -> services test-scope edge, P11-WO-01), `project/src/test/scala/VersionLedgerSpec.scala`
- domain-engineer: `modules/core/src` (Long bound; CanonicalLink v2; researcher-resolution-v2, researcher-uncertainty-v2)
- hadoop-engineer: `modules/hadoop/src` (per-job reducers)
- entity-resolution-engineer: `modules/entity-resolution/src`, `modules/entity-resolution/README.md` (er-resolve/10 flag)
- spark-engineer: `modules/spark/src`, `modules/spark/README.md` (flagged merges uncertain)
- storage-engineer: `modules/storage-api/src`, `modules/storage/src` (storage-loader/6 to /9)
- rag-engineer: `modules/rag/src`, `prompts` (model-failure and port-failure texts, prompt v7, schema v4)
- service-engineer: `modules/services/src` (model error codes, readiness, startup refusal, decision-in-force rule)
- infra-engineer: `scripts/run-bounded-pipeline.sh`, `scripts/emr` (EMR step timeout, idle termination)
- test-engineer: `tests/adversarial/src` (p11 specs; P9 spec updates)
- documentation-engineer: `docs/embeddings.md`, `docs/entity-resolution.md`, `docs/graph-analytics.md`, `docs/rest-api.md`, `docs/runtime-agents.md`, `docs/storage.md`
- evidence (orchestrator-assembled; your `human-gate.md` and `human-gate-aws-profile.md`): `docs/agent-runs/phase-11` (about 12 MB, mostly ten `sbt check` logs of about 0.5 MB each; Phase 10 committed 17 MB)

Message (save as a file and use `git commit -F`, or paste):

```text
phase-11 test-engineer, code-reviewer: adversarial tests and full review; repairs by owners

Adversarial tests for the 21 README categories (tests/adversarial p11 specs,
test-engineer) and a read-only full-repository review in four rounds
(code-reviewer). Repairs, each by the owning agent:
- build-engineer: adversarial -> services test-scope edge
- domain-engineer: exact Long config bound; canonical-link-v2,
  researcher-resolution-v2, researcher-uncertainty-v2
- hadoop-engineer: per-job reducer validation
- entity-resolution-engineer: flag clusters with a score-rejected pair (er-resolve/10)
- spark-engineer: flagged merges uncertain in the analytics tables
- storage-engineer: Neptune submit reconciliation and late acceptance
  (storage-loader/9); loader tables read every readable contract version
- rag-engineer: fixed model-failure and port-failure texts, violation-code
  vocabulary, flagged-merge abstention, chunking-v2, prompt v7
- service-engineer: MODEL_* error codes, readiness states, startup refusal,
  one decision in force per job
- infra-engineer: EMR step timeout and idle auto-termination in the bounded pipeline
- documentation-engineer: rest-api, storage, runtime-agents, embeddings,
  entity-resolution, graph-analytics

Run of record: P11-WO-07, sbt check SBT_CHECK_EXIT=0, 4,105 tests, 0 failed
(docs/agent-runs/phase-11/verification/p11-wo-07/). No live AWS test.
Human gate: docs/agent-runs/phase-11/human-gate.md.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```

## Commit 2: the hash record (yours)

```bash
git rev-parse HEAD > docs/agent-runs/phase-11/commit.txt
```

```bash
git add -- docs/agent-runs/phase-11/commit.txt
```

```bash
git commit -m "phase-11 human: record accepted commit hash"
```

Optional, if Phase 11 is a submission point (README: "Tag the final submitted commit"): tag only the final submitted commit, not each phase.
