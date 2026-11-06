PASTE-READY COPY, NOT THE GATE. This file decides nothing and is not at the required path. To make it the gate: copy everything BELOW the line into `docs/agent-runs/phase-04/human-gate.md` yourself, review every statement, fill the two marked blanks (BLANK 1: Phase 4 accepted Yes/No with date; BLANK 2: signature), delete this top paragraph, and save. Prepared by the orchestrator, 2026-11-06, from the evidence in `docs/agent-runs/phase-04/`. Nothing is staged or committed.

---

# Phase 4 human gate: raw ingestion and Hadoop MapReduce

Gate owner: ktran70 (repository Git display name; confirm)
Prepared date: 2026-11-06 (America/Chicago)
Status: UNSIGNED DRAFT until the blanks below are filled by the owner.

## 1. Decision

Phase 4 accepted: ______ (Yes / No), on ______ (date)   <-- BLANK 1

Acceptance, if given, covers exactly the scope and exceptions in sections 2 to 5, and none of section 6.

## 2. Evidence the decision rests on

Authoritative index: `docs/agent-runs/phase-04/INDEX.md`; summary: `orchestrator-summary.md` (section 0f is the latest state). Labels: ORCH-RAN = the orchestrator ran it and saved raw output; DOC = read from a public page; HUMAN = a decision of the owner.

| Gate item | Status | Evidence |
|---|---|---|
| At least two real MapReduce jobs execute | MET for Hadoop's LOCAL, in-process job runner only (five jobs; 3 `LocalJobRunnerSpec` tests); NOT shown on a distributed runner | ORCH-RAN `sbt check`; `verification/final3-orchestrator-sbt-check.txt` |
| DBLP record boundaries correct | MET in tests (documented limit: markup older than the 8 KiB split lookback is not seen) | hadoop tests, adversarial suite |
| Pair generation hand-checked | MET (teams 0..5, 10, 100; overflow above the bound) | `PipelineSpec`, `TeamLogicSpec` |
| Counters and reject outputs visible | MET | module README, final3 log |
| Repeat runs equivalent | MET (harness and local runner) | `PipelineSpec`, `LocalJobRunnerSpec` |
| Provenance on samples | MET | asserted on every stream |
| Adversarial cases (test-engineer) | MET, inside `sbt check` (205 tests; one known STRICT-mode failure, spaceless CJK, tracked as H2) | adversarial project |
| `sbt check` | MET, ORCH-RAN: adversarial 205, hadoop 216, core 600, build 83 (final3); dataset validator 29 passed; EMR timeout-cleanup test PASS | `verification/final3-orchestrator-sbt-check.txt`, `final-orchestrator-dataset-validator.txt`, `emr-change-timeout-test.txt` |
| Library approval for `hadoop-mapreduce-client-common` | MET: HUMAN-written record `human-gate-library-hadoop-hadoop-mapreduce-client-common.md` (sha256 `2b1eff5757bc86e940ff6725b860125aebd73b95754e1db6c4b61f23830ea7a9`), verified against `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1`, `modules/hadoop`, `Provided` | `reviews/review-final-gate.md` |
| `code-reviewer` | APPROVE WITH CONDITIONS (overall); library item MET | `reviews/review-final.md`, `review-closure.md`, `review-reread.md`, `review-emr-change.md`, `review-final-gate.md` |
| Bounded EMR smoke-run script | AUTHORED, NEVER EXECUTED; dry-run by default; default release `emr-7.12.0`; bash -n, shellcheck, dry-run (no AWS call) and timeout test pass | `verification/emr-change-script-checks.txt` |

## 3. Exceptions I accept (HUMAN decision relayed in the session on 2026-11-06; effective only when I sign this file)

Each is accepted as a documented exception. The history stays in the evidence files and is not rewritten. Accepting them does NOT authorise any future deviation.

1. The `adversarial` module-graph change: `adversarial -> core, hadoop` (`compile->compile;test->test` on both), project directory `tests/adversarial`, ninth aggregate member, `Test / javaOptions += -Xmx3g`, `Test / parallelExecution := false`, about 4 minutes added to the gate. `CLAUDE.md` does not list this edge; recording it there would be a separate `factory-engineer` constitutional change needing ratification and a restart, and is NOT done by this gate.
2. The recorded Bash source edits by Claude subagents (including the domain-engineer's Bash python comment edit in `modules/core`) and the out-of-matrix edits made by the separate Codex session to build files, `modules/core`, `modules/hadoop`, tests and scripts, without the guard.
3. The dependency-ordering deviation, already accepted in the library record: `hadoop-mapreduce-client-common` was added to `build.sbt` and `project/Dependencies.scala` before its approval record existed.
4. The orchestrator's single `sbt scalafmtAll` run on `modules/core` (formatting only).

## 4. Process facts preserved

- `docs/agent-runs/phase-04/commit.txt` also exists and is EMPTY (0 bytes, created 2026-11-06 00:36, not by an agent); it is left untouched, excluded from the main commit, and is for me to fill with the hash after the commit.
- `docs/agent-runs/phase-04/ratification.md` is EMPTY (0 bytes), its origin is unknown, and it is left untouched. It is not a library record, is excluded from staging, and no agent wrote it knowingly.
- `scripts/` was untracked, so there is no git baseline for the EMR default-release edit; the three-line claim rests on infra-engineer's before/after report and the reviewer's full read.
- Scope of the library record: local Phase 4 use only; not production approval; no AWS execution authorised.
- `docs/agent-runs/phase-03/human-gate.md` is modified (human-owned) and is NOT part of this commit unless I decide otherwise.

## 5. Tracked follow-ups (none resolved by this gate)

From `docs/agent-runs/phase-04/handoff-phase5.md`:
- **H1 DOI normalization** (`Doi.scala`: edge `trim`; NBSP, U+2028, U+2029 inside a DOI): FIX before Phase 5 uses DOI-based work IDs; regenerate Phase 4 output afterwards. Owner: domain-engineer.
- **H2 Spaceless CJK blocking:** Phase 5 recall issue; the STRICT adversarial test stays a visible known failure. Owner: entity-resolution-engineer.
- **H3** pair positions are one-based, ordinals zero-based; use `AuthorPosition.fromOrdinal/toOrdinal`. **H4** `coauthor-pair-candidate` v1 to v2 is breaking. **H5** provisional identities and cross-source mention-id collisions.
- **H6** EMR: see section 6.
- Low items open: README wording "never the raw values" vs scaladoc "should"; `AuthorPositionSpec` does not assert the violation path; `TeamLogicSpec` uses `.toOption.get`; invalid UTF-8 JSON lines counted under `XML_MALFORMED`; one team's pair rows are held in memory (bounded by the 1,000 ceiling); the DBLP reader fails the task on a UTF-16/32 file.
- Phase 6: `Versions.spark` 3.5.9 is newer than EMR 7.12.0's Spark 3.5.6-amzn-1; the project builds with Scala 3.3.9 while EMR's Scala is 2.12.18; the `Versions.scala` comment "aligned with the EMR 7.x runtime line" should be revisited.

## 6. NOT verified, NOT accepted, NOT authorised by this gate

- **Cluster behaviour is UNVERIFIED.** Nothing ran on a distributed Hadoop cluster or on AWS. Not verified: behaviour of the 3.4.1 build on EMR 7.12.0 (Hadoop 3.4.1-amzn-4), that the MapReduce client jars are present on the cluster, acceptance of the `emr-7.12.0` label in the region and account, distributed-shuffle behaviour (value reuse, merge order, spill), scale (the samples are small: 76 DBLP records).
- No EMR run, Terraform apply, deployment or other AWS action is authorised. A bounded smoke run needs its own human-written approval record in the format in `scripts/emr/README.md` (git-tracked, with `max-cost-usd`), and Terraform for the bucket, roles, subnet and security configuration does not yet exist.
- Not audited: licences of transitive jars, PGP signatures, the exact jar delta of the new artifact, OSV coverage of ~137 of 153 jars and reachability of the flagged findings (jackson-databind, guava, zookeeper, avro, jetty-server, which `hadoop-common` already pulls in). Remediation is tracked separately.
- EMR 7.5.0's standard support ends 2026-11-20; the chosen `emr-7.12.0` has standard support until 2027-11-21 (DOC).

## 7. Staging and commit (human actions; nothing is staged or committed by agents)

Use `drafts/PREPARED-closure-steps.md` (not run). Exclude: `docs/agent-runs/phase-04/ratification.md`, everything under `docs/agent-runs/phase-03/`, the test marker file, and build outputs (`target/`). After the commit, I write the hash into the existing empty `commit.txt` myself.

Signature: ______________________   <-- BLANK 2
