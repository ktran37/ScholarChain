# Phase 4 gate assessment against the final tree (final8)

Written by the orchestrator, 2026-11-06, at the human's request. It is an assessment, not an approval: the `code-reviewer` gives the verdict (rule 10: no agent approves its own work) and the human passes the gate. Requirements are NOT changed. Sources: `work-orders/prompt.md` ("Gate (README)", "Operational", "Constraints"), `README.md` section "Phase 4" (required jobs, required operational behaviour, run report), `docs/agents.md`, `CLAUDE.md`.

Final tree: `verification/final8-orchestrator-sbt-check.txt` (`sbt check` exit 0, recorded gate: hadoop 219, core 605, adversarial 205, build 83, 0 failed, 0 ignored; no source, build or script file newer than it). Dataset validator rerun on the final tree: `verification/final9-dataset-validator.txt` (29 passed, 0 failed, 0 skipped, 0 not run; no dataset file is newer than the final8 log). Timeout-cleanup test and dry-run rerun: PASS, exit 0, no AWS call, `emr release : emr-7.12.0`.

## 1. Technical criteria

| # | Phase 4 requirement (source) | Status | Evidence |
|---|---|---|---|
| T1 | At least two real MapReduce jobs execute (prompt Gate) | MET, scoped as the prompt scopes it (local only) | Five jobs run through Hadoop's `Job` API via the local job runner: `LocalJobRunnerSpec` 3 tests (executor `hadoop-job-runner`), part of final8. Not shown on a distributed runner (prompt constraint: local only) |
| T2 | DBLP record boundaries correct, including across input splits (Gate) | MET | Scanner cut at every offset, real `FileInputFormat.getSplits` at several sizes, comment/CDATA/PI cases; documented limit: markup older than the 8 KiB lookback is not seen (pinned by a test) |
| T3 | Pair generation hand-checked for 1, 2, 3 and larger teams (Gate) | MET | Teams 0..5, 10, 100 give 0,0,1,3,6,10,45,4,950 pairs; 101, 1000, 1001 overflow (would-be 5,050 / 499,500 / 500,500), nothing silently dropped; `TeamLogicSpec`, `PipelineSpec`, adversarial `GiantTeamSpec` |
| T4 | Counters and reject outputs visible (Gate; README required counters: input, accepted, rejected, duplicate, conflict, oversize block, oversize team, emitted pair, missing key, schema failure) | MET | All present; this pass added `BAD_ENCODING`, `MENTIONS_WITHOUT_NAME_KEY`, `MENTIONS_WITHOUT_ANY_KEY`; control-only JSON lines are now counted rejects (A1); reject/overflow/conflict formats in the module README |
| T5 | Repeat runs give equivalent logical output (Gate) | MET | `PipelineSpec` and `LocalJobRunnerSpec` test 2 (two runs, reducers 3 vs 2, splits 20000 vs 7000, equal exports/counters after normalising run id and root) |
| T6 | Sample results carry provenance (Gate) | MET | Asserted on every stream |
| T7 | `test-engineer` adds adversarial XML, Unicode, missing-field, duplicate-ID, common-name and giant-team cases (Gate) | MET | Eight adversarial spec classes plus the `Kit.scala` helper (six required categories; `CrossModuleSpec` and `DefectsSpec` are extra), 205 tests, inside `sbt check`. One documented STRICT-mode expected failure (spaceless CJK) remains: the CASE exists and runs; the policy gap it documents is deferred (see D1) |
| T8 | `sbt check` passes with real output (Gate; CLAUDE.md definition of done) | MET | final8 |
| T9 | Dataset validator with XML checks, zero skips (Gate) | MET | final9: 29 passed, 0 skipped |
| T10 | `code-reviewer` returns APPROVE (Gate) | MET FOR THE TREE: latest code verdict APPROVE (`reviews/review-followup.md`); the reviewer's gate verdict carries only human-action conditions (section 2). A fresh technical-gate confirmation is requested in section 4 | `reviews/review-followup.md` |
| T11 | README required operational behaviour: explicit key/value contracts and partition counts; compressed intermediates; idempotent run/snapshot paths; no mutable shared state; deterministic outputs; unit tests for parsers, pair generation, normalization, key functions; local integration tests; bounded memory | MET | Module README (job graph, contracts, partitioning, compression, idempotency, bounds), 219 hadoop tests, `LocalJobRunnerSpec`; memory bounded by `maxTeamSize` ceiling 1,000 and `maxBlockSize` ceiling 20,000 (documented) |
| T12 | Constraint: no new library without the approval workflow | MET | Human-written record `human-gate-library-hadoop-hadoop-mapreduce-client-common.md` matches the coordinate, version, module, scope; the dependency-before-record deviation is accepted by the human in the signed gate |
| T13 | Constraint: the EMR smoke-run script is routed to infra-engineer and NOT executed (prompt); README: "A bounded EMR smoke-run script owned by the infrastructure workflow" | MET | Script authored, never executed; dry-run default; timeout test and dry-run pass; no AWS call made in the entire phase |
| T14 | Run report: job graph, key/value contracts, partition counts, counters, rejects, output paths, maximum observed team size, largest pair expansion, largest blocking group (README) | MET | Orchestrator summary sections 2 to 4: max team 9, largest pair expansion 36, largest blocking group size 4 (`borriello|g`), oversized blocks 0, peak members buffered 4 |

Technical criteria not met: NONE found by the orchestrator. (The independent reviewer found the control-only-line defect A1 and earlier defects; all are fixed and covered by final8.)

## 2. Remaining conditions, each against the requirement

### 2a. Owner-acceptance paperwork (procedural; not a Phase 4 technical criterion)
| Condition | Requirement it relates to | Unmet technical requirement? | Owner / action |
|---|---|---|---|
| P1 The signed `human-gate.md` (7701 bytes) describes the earlier tree (cites final3; lists H1 and the BAD_ENCODING item as open) | CLAUDE.md rule 10 and `docs/agents.md`: the human passes gates; the signed text says acceptance covers "exactly the scope and exceptions in sections 2 to 5" | NONE | Human: apply `drafts/PROPOSED-corrections-human-gate.md` and re-sign, or keep the record and accept the delta |
| P2 New process deviations of the quality pass (summary 0j) are not covered by the deviations the human accepted | CLAUDE.md rules 1 and 7; the signed gate says acceptance does not authorise future deviations | NONE (all edits are in owners' own paths, reviewed, and covered by final8) | Human: accept or reject |
| P3 `ratification.md` and `commit.txt` are empty, origin unknown, untouched, excluded from staging | `docs/agents.md`: evidence files `ratification*.md`, `commit.txt` are human-written | NONE | Human: decide what they are; write the hash into `commit.txt` after the commit |
| P4 Nothing is committed (HEAD is the Phase 3 hash commit); `scripts/` has no git baseline | Phase 3 pattern (commit, then record the hash) | NONE (no gate criterion requires a commit) | Human: stage by path and commit (`drafts/PREPARED-closure-steps.md`) |
| P5 Optional wording nits in the signed library record | Amendment A record format (`group:artifact:version`, scope, human-written, exact path): satisfied | NONE | Human, optional: `drafts/PROPOSED-corrections-library-record.md` |

### 2b. Deferred Phase 5/6 work (explicitly outside Phase 4)
| Item | Why it is not a Phase 4 requirement | Tracked in |
|---|---|---|
| D1 Spaceless/single-token name BLOCKING KEY POLICY (H2). Phase 4 now counts such mentions | prompt scope: "no final identity policy"; `docs/agents.md`: blocking keys and thresholds belong to `entity-resolution-engineer` (Phase 5); README Phase 4 item 4 requires candidate blocks from the listed bases, which multi-token names and the other keys satisfy | `handoff-phase5.md` H2; STRICT-mode adversarial test stays visible |
| D2 H3 position convention, H4 v1 to v2 break, H5 provisional identities / mention-id collisions | Conventions and design notes for downstream consumers; documented | H3 to H5 |
| D3 Phase 6: Spark 3.5.9 vs EMR Spark 3.5.6-amzn-1; Scala 3.3.9 vs EMR Scala 2.12.18 | Spark stage is Phase 6; `modules/spark` is a stub | H6 |
| D4 Cluster behaviour of EMR 7.12.0 / Hadoop 3.4.1-amzn-4, MapReduce client jars on the cluster, label acceptance, distributed-shuffle behaviour, scale | prompt constraint "local only; no EMR"; the gate list contains no smoke-run item. UNVERIFIED and must stay disclosed | signed gate section 6; H6 |

### 2c. Optional advice (non-blocking)
Script hardening before any `--execute` (bound checked only between polls and AWS CLI calls without timeout; approval record only needs to be git-tracked, compare to HEAD; misleading message when no run directory; log URI/bucket not shape-validated; `fetch-dtd.sh` has no DTD checksum; `TERMINATED_WITH_ERRORS` accepted when the step COMPLETED); literal invisible characters left in `RepairPassSpec.scala`; a loose `>= 3` assertion in a `DefectsSpec` ORCID test; transitive-licence audit, PGP verification and a full OSV scan before production use.

## 3. Verdict structure requested by the human

- **Technical gate: APPROVE** (independent `code-reviewer` verdict, [reviews/review-technical-gate.md](reviews/review-technical-gate.md)); no unmet Phase 4 technical requirement and no acceptance condition. T10 is satisfied by that report, not by the orchestrator.
- **Procedural acceptance:** OPEN (P1 and P2 are the human's; P3 and P4 are the human's after the commit). The human's signature of 2026-11-06 stands for the earlier tree.
