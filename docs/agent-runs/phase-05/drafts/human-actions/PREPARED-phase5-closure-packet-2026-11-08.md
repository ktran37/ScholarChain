Written for: the human architect (approver). Closure packet for Phase 5 engineering with quality evaluation deferred. Not a record. Nothing here is signed, committed, accepted or authorized beyond what the human approves.

# Phase 5 closure packet: engineering complete, quality evaluation deferred — DRAFT — NOT APPROVED

Status now: Phase 5 is NOT accepted. The original evaluation gate is UNMET and is not described as satisfied. The phrase "engineering complete, evaluation deferred" may be used only after you sign the scope amendment in section 5.

## 1. Current-tree test evidence (verified by the orchestrator)

- [Round 55 log](../../verification/round55-orchestrator-sbt-check-frozen-split.txt) started on 9 November 2026 at 15:55 UTC. `sbt check` ran with `ER_FROZEN_SPLIT_MANIFEST` set and recorded `SBT_EXIT_STATUS=0`.
- Test totals were 648 core, 645 entity-resolution, 288 Hadoop, 880 adversarial, and 83 build. All reported zero failures and zero errors.
- `QueueSplitSpec` ran nine tests with zero failures and zero ignored. The suite includes the frozen-split cross-check. The log reports suite counts without listing individual test names.
- [Round 54](../../verification/round54-orchestrator-sbt-check.txt) retains the earlier run and its before-and-after tree fingerprints. Round 55 is the source for the totals above.
- This run provides engineering verification. Evaluation status is tracked in section 3.

## 2. Independent technical review (read-only code-reviewer agent)

Verdict: APPROVE WITH CONDITIONS, for engineering only (quality evaluation excluded).

Requirement status from the review (summary; full table in the review):
- Exact ID rules, normalization, features, versioned policy, separate accept/reject/unresolved thresholds, conflict detection without silent merge, LLM only in the bounded unresolved band, strict accept/reject/abstain schema, cache key, four output dispositions, review queue, dependency boundary: IMPLEMENTED.
- LLM cannot alter records or create IDs: IMPLEMENTED with a limit. The identifier check is a fixed regex list, so unlisted identifier shapes are not policed (N2, LOW).
- No label leakage into matching: IMPLEMENTED with a limit. The leakage scan is by type name and quoted JSON key (N3, LOW).
- Same-record distinct author positions never merged, even with a shared ORCID (human decision F1): IMPLEMENTED (CONFLICT, never ACCEPTED).
- Evidence cap (F11): code bound 64, reject not truncate. The configured value is required but not wired into production, as decided under D5.
- Reviewer names (D3, N/A): IMPLEMENTED. See open decision N4 below.
- Manifest versions (splitVersion 6, validatorVersion, resolution-manifest-v2): IMPLEMENTED.
- Evaluation engine (precision, recall, F1, confusion, per path, sensitivity): ENGINE IMPLEMENTED; RESULTS NOT PRODUCED (deferred).
- 200 human-reviewed pairs: MISSING (by design; gate UNMET). Label templates are blank: 568, 200 and 666 blank rows, confirmed by byte count and a partial read.

Conditions and open items:
- N1 (MEDIUM; the expansion provenance claim): RESOLVED on the evidence. The reviewer saw a mismatch message with hash `9ee90f…` in the test log. The orchestrator checked the cause: `ExpansionQueueSpec.scala` line 224 appends one space to a temporary copy of the expansion file as a tamper test. The sha256 of the file with one space appended is `9ee90f4732909fb5…`, which confirms the cause. The real file `datasets/samples/expansion/crossref-works-expansion.jsonl` hashes to `c09dec1bd8ee5f13477b6e903cac856b936215eae4b49874299da296c048dd59` today, matching the manifest. The provenance JSON was not re-verified in this packet.
- N4 (LOW; decision needed): the compound reviewer value "entity resolution" is refused as a whole value (`Labels.scala:330`). The human's D3 decision lists single words only. Entity-resolution-engineer to confirm the intended reading. Decision in section 7.
- N2, N3 (LOW): identifier regex list and name-based leakage scan. Not blocking; record as known limits.
- R17-N3 (LOW): cross-file ordering; a two-file test is not confirmed. Not blocking.
- Review coverage limit: the review file list was partial; the rounds 18–54 reports were not read by the reviewer. No saved review exists for rounds 18–54, so the latest independent review on record is round 17 plus this review.
- Requirement for final acceptance: the checklist asks for an independent full Phase 5 reviewer verdict exactly APPROVE on the final tree with no unresolved conditions. This review is engineering-only and returned APPROVE WITH CONDITIONS, so that checklist item is NOT met.

## 3. Original gate items: status

| Original gate item (README Phase 5, and acceptance checklist) | Status |
|---|---|
| Exact ID conflicts do not silently merge | Implemented and tested (round 54 suites) |
| The LLM can abstain | Implemented and tested; no live provider (see section 6) |
| Evaluation examples traceable to source records | PARTIAL: manifest level; the queue rows were not read individually by the reviewer |
| Gold labels are human-reviewed | UNMET: zero human-reviewed labels; templates blank |
| Precision and recall reported separately, not hidden in one aggregate | Engine implemented; results NOT PRODUCED |
| No data leakage from evaluation labels into matching logic | Implemented with a name-based scan (N3); evaluation not run |
| At least 200 manually reviewed candidate pairs | UNMET (0 reviewed) |
| Frozen calibration/held-out split on labels | UNMET (split tooling implemented; no labeled split) |
| Separate task/path precision, recall, F1, confusion matrices, coverage, unresolved and conflict rates | UNMET (not produced) |
| Sensitivity analysis and representative FP/FN with honest counts | UNMET (not produced) |
| Repeat local runs deterministic, bounded, provenance complete; Phase 6 links documented | PARTIAL (queue determinism shown; evaluation determinism not shown) |
| Feature and adversarial tests, dataset checks, current-tree sbt check pass with raw logs | MET for the current tree (round 55 sbt check) |
| Independent full Phase 5 reviewer verdict exactly APPROVE on the final tree | UNMET (engineering-only review: APPROVE WITH CONDITIONS) |
| Summary, evaluation report, Phase 6 handoff, human worksheet complete | UNMET (evaluation report and handoff not finalized) |
| Human acceptance received separately | UNMET (no acceptance recorded) |
| Phase 4 prerequisite accepted | MET (`docs/agent-runs/phase-04/human-gate.md`: Status ACCEPT, Nov 6) |

## 4. Unsupported quality claims (must appear in the final Phase 5 report)

From the signed evaluation amendment (`docs/agent-runs/phase-05/human-gate-evaluation-amendment.md`), plus items added by this review:
1. Precision, recall and F1 against human-reviewed labels, for researcher identity and work resolution separately.
2. Confusion matrices by task and by match path (exact ID, deterministic bibliographic, probabilistic, LLM-adjudicated).
3. Error analysis: at least 10 false positives and 10 false negatives.
4. Threshold sensitivity on human labels.
5. Calibration and held-out results on human labels. Both policies remain uncalibrated.
6. The human-reviewed negative count (zero).
7. CJK and hard-negative coverage targets (CJK is zero in both tasks; hard-negative target not met by human review).
8. Real-model LLM metrics (not run; no live provider).
9. Added: external-label quality and work-version convention compliance (no external labels evaluated).
10. Added: the DBLP-ACM and Medline external sets are not used, so no external-benchmark performance is claimed.
11. Added: production determinism of evaluation results (no evaluation run).

## 5. Exact scope amendment (DRAFT; NOT signed; the human writes and signs it)

Title: Phase 5 scope amendment: engineering closure with quality evaluation deferred.

1. Requirement affected: the Phase 5 evaluation requirements in README.md, including "At least 200 manually reviewed candidate pairs", the gate line "Gold labels are human-reviewed", and the per-task reporting items listed in the Phase 5 acceptance checklist.
2. Decision: Phase 5 engineering is accepted as complete for the scope in section 2 of the closure packet, on the evidence in rounds 54 and 55 and the review in section 2. The quality-evaluation items in section 3 of the closure packet are DEFERRED to: [human to name the later phase or record; no phase is named by the orchestrator].
3. The original evaluation requirements are NOT reduced, waived or satisfied. Each stays UNMET until a later record shows otherwise. The 200-pair requirement is unchanged.
4. Status label permitted after signature: "engineering complete, evaluation deferred". Not permitted: "Phase 5 accepted", "gate met", or "evaluation complete".
5. Unsupported claims: the list in section 4 of the closure packet must be carried verbatim into the final report.
6. Phase 6 consumption: section 6 of the closure packet applies. Phase 6 may consume only the items listed there, and must label them experimental.
7. Conditions carried forward: N4 decision recorded (section 7); N2 and N3 recorded as known limits; expansion provenance (N1) recorded as resolved by the evidence in section 2, with the provenance JSON not re-verified.
8. Not authorized by this amendment: any labels, label entry, batch freeze, dataset download, network acquisition, outward contact, cost, deployment, Git commit or staging, Phase 6 execution, or any claim that the evaluation gate is met.
9. Signature: Name ______ Date ______ Signature ______ (human only)

Recording mechanism: the amendment and the acceptance decision are human-written records. The protected file `docs/agent-runs/phase-05/human-gate.md` is currently empty (0 bytes). The orchestrator will not write or sign it. You may write it, or direct the orchestrator to draft it for you to copy.

## 6. What Phase 6 may safely consume, and what remains experimental

May consume (labelled EXPERIMENTAL, not validated):
- The versioned contracts: MatchCandidate, ResolutionModel, the stable identifier rules (`id-rules/2`), and the output shapes for accepted, rejected, unresolved and conflict dispositions.
- Conflict records and unresolved records as they are. Phase 6 must keep them separate and must not merge them to make graph metrics look complete.
- Provenance fields: source dataset and version, input paths, rule versions, output paths, counters.
- The rule that same-record distinct positions are never merged.

Must NOT consume as truth:
- Any match-probability, threshold decision or accepted link as a validated fact. Thresholds are uncalibrated (signed amendment item 5), and no precision or recall is established.
- LLM adjudication output. No real provider is configured (`Adjudication.scala:35-36`); LLM results are not used.
- Any metric from the evaluation engine. None has been produced.
- The review queue, batch or expansion rows as labelled data. All labels are blank.
- The expansion provenance as verified beyond the hash match in section 2 (N1).

Phase 6 handoff requirements (before any Phase 6 run, separately approved): a sensitivity note saying results depend on uncalibrated thresholds; the unresolved and conflict rates reported with their denominators once computed; a statement that graph results carry the uncertainty of the resolution step.

Phase 6 is NOT authorized by this packet.

## 7. Decisions requested (human only)

1. Closure: [ ] sign the scope amendment in section 5 (engineering complete, evaluation deferred)  [ ] request changes: ______  [ ] hold; keep Phase 5 open.
2. Deferral target: the later phase or record that owns the evaluation: ______ (the orchestrator will not name one).
3. N4 (reviewer names): [ ] refuse "entity resolution" as a compound whole value (entity-resolution-engineer to implement and test)  [ ] accept it  [ ] defer; decide with D3 wording.
4. Known limits N2, N3 and R17-N3: [ ] accept as recorded limits  [ ] require a fix first.
5. Approve the Phase 6 consumption rules in section 6: [ ] yes  [ ] changes: ______.
6. Recording: [ ] you write `human-gate.md` yourself  [ ] you ask the orchestrator to draft the text for you to copy.

Name ______ Date ______ (human only; not filled by the orchestrator)

## 8. Not authorized

No benchmark download, network acquisition, Git commit or staging, cost, deployment, label entry, outward contact, gate pass, Phase 5 acceptance, or Phase 6 execution.
