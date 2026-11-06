# Phase 04 evidence index (navigation entry point)

Refreshed by the orchestrator, 2026-11-05, after the Codex session's edits and the final review. Start with [orchestrator-summary.md](orchestrator-summary.md) (gate status per item, job graph, counters, maxima, open decisions, staging paths) and [reviews/review-final.md](reviews/review-final.md).

## CURRENT STATE (2026-11-06; read this first)

- **Acceptance:** the human signed `human-gate.md` ("Phase 4 accepted: Yes, on Nov 6", signature KNT, sha256 `49a3df42...9a84`, 7701 bytes) on the tree of `sbt check` final3/final4. After signing, further Phase 4 fixes were made at the human's request (DOI normalization H1, name-key visibility counters, `BAD_ENCODING` counter, control-only JSON-line rejects A1, test hygiene). The signed file describes the earlier tree. Proposed corrections, for the human to accept or reject (the orchestrator did not edit signed files): [drafts/PROPOSED-corrections-human-gate.md](drafts/PROPOSED-corrections-human-gate.md), [drafts/PROPOSED-corrections-library-record.md](drafts/PROPOSED-corrections-library-record.md).
- **Library approval:** `human-gate-library-hadoop-hadoop-mapreduce-client-common.md` (sha256 `2b1eff57...ea7a9`, 3146 bytes) matches `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1`, `modules/hadoop`, `Provided` ([reviews/review-final-gate.md](reviews/review-final-gate.md)).
- **Current authoritative check:** [verification/final8-orchestrator-sbt-check.txt](verification/final8-orchestrator-sbt-check.txt): `sbt check` exit 0, recorded gate; hadoop 219, core 605, adversarial 205, build 83; no source, build or script file newer than it. Earlier runs (final2 to final7) are history; final5 and final6 failed on old-behaviour pins and a real pre-trim defect and are kept as evidence.
- **Reviews:** the latest review of the FINAL tree is [reviews/review-followup.md](reviews/review-followup.md): **code quality APPROVE; Phase 4 gate APPROVE WITH CONDITIONS, with every remaining condition a human action (B1 re-sign or keep `human-gate.md` and decide this pass's process deviations; B2 CJK limit acknowledgement)**; no tree defect remains. The review before it was [reviews/review-independent.md](reviews/review-independent.md) (found A1, now fixed). Classification of every remaining condition: [classification-remaining-conditions.md](classification-remaining-conditions.md).
- **Technical gate: APPROVE** ([reviews/review-technical-gate.md](reviews/review-technical-gate.md); criterion-by-criterion in [gate-assessment-final8.md](gate-assessment-final8.md)). **Procedural acceptance: OPEN.**
- **Open, human only:** re-sign or keep `human-gate.md` (B1) and accept or reject the new process deviations of this pass (summary 0j); nothing is committed or staged; `ratification.md` and `commit.txt` are empty and untouched (excluded from staging).
- **Unverified and outside the Phase 4 gate list:** EMR 7.12.0 / Hadoop 3.4.1-amzn-4 cluster behaviour (no AWS run; a bounded smoke run is not a Phase 4 gate item); script hardening advice. **Tracked for Phase 5/6:** [handoff-phase5.md](handoff-phase5.md) (H1 resolved, H2 key policy, H3 to H6, Spark/Scala vs EMR).

Everything below this line is navigation or HISTORY. Statements below that the approval record is absent, that Phase 4 is not accepted, or that a gate run is "current" are superseded by this block.

Labels: **ORCH-RAN** = the orchestrator ran it and saved raw output; **AGENT-RAN** = an agent's account; **CONDENSED** = assembled by the orchestrator from an agent's final message (the guard blocks agents from writing under `docs/agent-runs/`).

| Group | Where | What it holds |
|---|---|---|
| Entry points | [orchestrator-summary.md](orchestrator-summary.md), this file | Orchestrator-authored |
| Work orders | [work-orders/prompt.md](work-orders/prompt.md), [work-orders/hadoop-engineer-wo.md](work-orders/hadoop-engineer-wo.md) | Phase scope and gate; the stage A / B work order. Later work orders (P4-WO-01 MatchCandidate, WO-04 enrichment contracts, WO-05 fix pass, WO-06 adversarial defects, WO-07 Doi, WO-08 test follow-up, WO-09 round-2 fixes, WO-10 script hardening, and the infra and test-engineer orders) were given as agent prompts; their content is in the reports |
| Agent reports (CONDENSED) | [agent-reports/](agent-reports/) | domain-engineer (`domain-engineer-report.md`, `-wo04-report.md`, `-wo07-report.md`); hadoop-engineer (`-stage-A-report.md`, `-stage-B-report.md`, `-fix-pass-report.md`, `-repair-2-report.md`); test-engineer (`test-engineer-report.md`, `-followup-report.md`); infra-engineer (`infra-engineer-report.md`). The hadoop-engineer P4-WO-09 report (venue accounting, README Doi note, JSON-lines BOM) and the infra-engineer P4-WO-10 report (script hardening) were not written to files; they are summarised in review-round2/final and the summary |
| Reviews (CONDENSED) | [reviews/review-round2.md](reviews/review-round2.md), [reviews/review-final.md](reviews/review-final.md) | `code-reviewer` round 2 (APPROVE WITH CHANGES code / REQUEST CHANGES gate) and the final review of the combined tree (APPROVE WITH CONDITIONS code / REJECT gate, blocked on the dependency approval). Round 1 was not saved by the read-only reviewer |
| Reviews, later (CONDENSED) | [review-followup.md](reviews/review-followup.md), [review-closure.md](reviews/review-closure.md), [review-reread.md](reviews/review-reread.md), [review-emr-change.md](reviews/review-emr-change.md), [review-final-gate.md](reviews/review-final-gate.md), [review-fresh.md](reviews/review-fresh.md), [review-independent.md](reviews/review-independent.md) | Later `code-reviewer` passes; see CURRENT STATE for the latest |
| Classification | [classification-remaining-conditions.md](classification-remaining-conditions.md) | Each remaining condition classified 1 to 4 with the supporting Phase 4 requirement |
| Verification, closure (ORCH-RAN) | [verification/final2-orchestrator-sbt-check.txt](verification/final2-orchestrator-sbt-check.txt) | `sbt check` after the closure edits; supersedes the core 597 count below |
| Verification, final before closure (ORCH-RAN) | [verification/final-orchestrator-sbt-check.txt](verification/final-orchestrator-sbt-check.txt), [final-orchestrator-dataset-validator.txt](verification/final-orchestrator-dataset-validator.txt), [final-orchestrator-emr-timeout-test.txt](verification/final-orchestrator-emr-timeout-test.txt) | The authoritative runs on the final tree |
| Verification, earlier (ORCH-RAN) | [verification/](verification/) | `orchestrator-sbt-check-*.txt`, `dataset-validator-xml-checks.txt`, `orchestrator-adversarial-runner-gate-mode.txt`, `orchestrator-pipelinespec-run.txt`: runs BEFORE the Codex edits (superseded numbers: hadoop 214 with 3 skipped, core 594, build 81) |
| Verification, agent claims (AGENT-RAN) | [verification/hadoop-engineer-stage-A-sbt-check.txt](verification/hadoop-engineer-stage-A-sbt-check.txt), `hadoop-engineer-stage-A-sbt-hadoop-test.txt`, `codex-sbt-check.txt`, `codex-sbt-check-final.txt`, `codex-dataset-validator.txt`, `codex-emr-timeout-test.txt` | Written by the agents through shell redirection or by the Codex session; kept as claims, not relied on by the reviewer |
| Draft approval (NOT a record) | [drafts/DRAFT-library-approval-hadoop-mapreduce-client-common.md](drafts/DRAFT-library-approval-hadoop-mapreduce-client-common.md) | Starting text for the human to review, correct, and personally save as `human-gate-library-hadoop-hadoop-mapreduce-client-common.md`; lists what is NOT verified. Carries no authority |
| Module documentation | [modules/hadoop/README.md](../../../modules/hadoop/README.md) | Job graph, key/value contracts, schemas, counters, partitioning, compression, idempotency, Spark consumption, local run, known limits (hadoop-owned) |
| Adversarial suite | [tests/adversarial/](../../../tests/adversarial/) | Eight spec classes (plus the `Kit.scala` helper) and `run-adversarial.sh`; now an sbt project inside `sbt check` (module-graph change awaiting the human's review) |
| EMR smoke-run script | [scripts/run-bounded-pipeline.sh](../../../scripts/run-bounded-pipeline.sh), [scripts/emr/](../../../scripts/emr/) | Authored, NEVER executed; dry-run by default; approval-record format in `scripts/emr/README.md` |

## Follow-up pass additions (HISTORY)

- [handoff-phase5.md](handoff-phase5.md): tracked items H1 (DOI normalization, fix before Phase 5 uses DOI-based work IDs) and H2 (spaceless-CJK blocking, Phase 5 recall issue), plus conventions and open decisions.
- [verification/final3-orchestrator-sbt-check.txt](verification/final3-orchestrator-sbt-check.txt): current `sbt check` (exit 0; adversarial 205, hadoop 216, core 600, build 83) after replacing the raw `+ 1` conversions.
- [verification/dependency-evidence/](verification/dependency-evidence/): POMs, resolved jar lists, OSV request and response behind the updated (still unsigned) approval draft.
- [reviews/review-reread.md](reviews/review-reread.md): `code-reviewer` re-review of the follow-up edits: code APPROVE, gate REJECT (approval record absent).
- [proposals/PROPOSAL-emr-release-and-hadoop-version.md](proposals/PROPOSAL-emr-release-and-hadoop-version.md): EMR 7.5.0 support end verified (standard support ends 2026-11-20); recommendation emr-7.12.0 with Hadoop 3.4.1 build; the human chose option A (emr-7.12.0, Hadoop 3.4.1) and the script default was changed; review in [reviews/review-emr-change.md](reviews/review-emr-change.md); checks in `verification/emr-change-script-checks.txt` and `emr-change-timeout-test.txt`. Cluster behaviour of 7.12.0 is NOT verified.
- (History: final3 was the authoritative run at that time; see CURRENT STATE for the current one.)

## Approval record check (2026-11-06, earlier; SUPERSEDED: the record now exists)

The record the human said was saved was NOT found at `human-gate-library-hadoop-hadoop-mapreduce-client-common.md` (or anywhere in the repo); `ratification.md` is still 0 bytes. No verification or final gate review was possible. See orchestrator-summary section 0e.

## Unresolved before acceptance (HISTORY; see CURRENT STATE)

1. Human-written dependency approval record (absent). Process deviation recorded: the coordinate was added to `build.sbt` and `project/Dependencies.scala` before any record existed.
2. Human review of the `adversarial` module-graph change and of the recorded Bash / out-of-matrix edits.
3. Tracked, not fixed: DOI trim/NBSP and spaceless CJK names (summary section 5). (F3 and F4 are done; see the follow-up section.)

## Not in this folder (and why)

- Human-written files: `human-gate.md` and `human-gate-library-hadoop-hadoop-mapreduce-client-common.md` now EXIST (see CURRENT STATE). `commit.txt` and `ratification.md` exist but are EMPTY (0 bytes, origin unknown, untouched, excluded from staging); the human decides what they are.
- Any run on a distributed Hadoop cluster or AWS: none was done.
- A full STRICT adversarial pass: not run by the orchestrator (one expected failure, the spaceless-CJK test, is known and tracked as H2; the human must acknowledge it as a Phase 5 recall limit, which the signed gate already states).
