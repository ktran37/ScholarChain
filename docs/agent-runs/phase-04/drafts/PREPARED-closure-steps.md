# PREPARED, NOT RUN: Phase 4 closure steps

Prepared by the orchestrator, 2026-11-06. Nothing here has been executed, staged or committed, and none of it is approval. Run these yourself, in order, only after steps 1 and 2 are true.

## 1. Preconditions (human)

1. Your signed record exists, non-empty, at `docs/agent-runs/phase-04/human-gate-library-hadoop-hadoop-mapreduce-client-common.md`.
2. The orchestrator has checked it against `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1`, module `modules/hadoop`, scope `Provided`, and `code-reviewer` has given the final gate review.
3. DECIDED by you on 2026-11-06 (relayed in the session): the `adversarial` module-graph change and the recorded deviations (dependency added before its record, Bash edits, the Codex session's out-of-matrix edits, the Bash comment edit in core) are accepted as documented exceptions; the empty `ratification.md` stays untouched and unstaged.
4. You have reviewed and signed `docs/agent-runs/phase-04/human-gate.md` yourself (a prepared copy is `drafts/PREPARED-human-gate.md`).

## 2. Staging by path (never `git add -A`)

```text
git add docs/agent-runs/phase-04/ ':!docs/agent-runs/phase-04/ratification.md' ':!docs/agent-runs/phase-04/commit.txt'
git add build.sbt project/Dependencies.scala project/src/test/scala/VersionLedgerSpec.scala
git add modules/core/src/main/scala/org/scholarchain/core/AuthorPosition.scala
git add modules/core/src/main/scala/org/scholarchain/core/CollaborationModel.scala
git add modules/core/src/main/scala/org/scholarchain/core/Doi.scala
git add modules/core/src/main/scala/org/scholarchain/core/Enums.scala
git add modules/core/src/main/scala/org/scholarchain/core/IdFormat.scala
git add modules/core/src/main/scala/org/scholarchain/core/SchemaVersions.scala
git add modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
git add modules/core/src/main/scala/org/scholarchain/core/Validator.scala
git add modules/core/src/main/scala/org/scholarchain/core/WorkModel.scala
git add modules/core/src/test/scala/org/scholarchain/core/AuthorPositionSpec.scala
git add modules/core/src/test/scala/org/scholarchain/core/CodecSpec.scala
git add modules/core/src/test/scala/org/scholarchain/core/ContractWireSpec.scala
git add modules/core/src/test/scala/org/scholarchain/core/DoiSpec.scala
git add modules/core/src/test/scala/org/scholarchain/core/Fixtures.scala
git add modules/core/src/test/scala/org/scholarchain/core/MatchCandidateSpec.scala
git add modules/core/src/test/scala/org/scholarchain/core/NewContractsSpec.scala
git add modules/core/src/test/scala/org/scholarchain/core/NullPrimitiveSpec.scala
git add modules/core/src/test/scala/org/scholarchain/core/PairPositionSpec.scala
git add modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
git add modules/hadoop/README.md modules/hadoop/src/main/scala/org/scholarchain/hadoop/ modules/hadoop/src/test/scala/org/scholarchain/hadoop/
git add scripts/run-bounded-pipeline.sh scripts/emr/
git add tests/adversarial/
git status --short
```

Do NOT stage: `docs/agent-runs/phase-04/ratification.md` (empty, origin unknown; the pathspec above excludes it), anything under `docs/agent-runs/phase-03/` (modified `human-gate.md`, `gate-assessment-evidence/`, the HTML captures), the test marker file, any `target/` or build output. Check `git status --short` shows none of those staged. Optional: leave out `docs/agent-runs/phase-04/drafts/` if you do not want the drafts kept.

## 3. Before committing

Run `sbt check` once more on the staged tree if anything changed after `verification/final3-orchestrator-sbt-check.txt` (exit 0; adversarial 205, hadoop 216, core 600, build 83).

## 4. Commit message (your command; the project's attribution line is included)

```text
Phase 04: Hadoop MapReduce raw ingestion, local job runner, adversarial suite

Five MapReduce jobs (dblp-extract, source-normalize, identifier-join, team-pair,
blocking), PipelineDriver, local job runner tests, adversarial test project,
core contracts (match-candidate, work-topic-link, author-enrichment,
coauthor-pair-candidate-v2 with one-based positions, AuthorPosition helper),
bounded EMR smoke-run script (default emr-7.12.0; never executed), and the
hadoop-mapreduce-client-common 3.4.1 (Provided) dependency under the human
approval record human-gate-library-hadoop-hadoop-mapreduce-client-common.md.

Recorded deviations: dependency added before its record; Bash and out-of-matrix
edits; scalafmtAll run on modules/core by the orchestrator. Not verified: EMR
cluster behaviour. Tracked for later phases: handoff-phase5.md.

Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>
```

## 5. After the commit (human)

Note (2026-11-06): an EMPTY `docs/agent-runs/phase-04/commit.txt` (0 bytes, created 00:36, not by the orchestrator) already exists. It is excluded from the main commit above; fill it with the commit hash yourself afterwards (Phase 3 recorded its hash in a separate follow-up commit). Do not stage it empty.


Write `docs/agent-runs/phase-04/commit.txt` with the commit hash yourself, as in the earlier phases. Push only if you decide to.
