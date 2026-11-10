# Phase 5 human gate, full-pass draft — PREPARED DRAFT — NOT APPROVED

Written for: the human approver (gate owner). Drafted by the orchestrator on 2026-11-10 at the approver's request for a full-pass route. This file is a draft for you to copy; it is not the gate and it authorizes nothing. No decision field is filled.

**Destination:** `docs/agent-runs/phase-05/human-gate.md` (the protected `human-gate*` name; agents cannot write it).
**Only you fill:** the decision box, name, date, signature.

Status of the full-pass route as of 2026-11-10: **NOT SIGNABLE YET.** Six preconditions in section 7 are open. This draft is the target document: close section 7, fill the PENDING rows with the resulting evidence, then tick ACCEPT. Ticking ACCEPT while section 7 rows are open would record a claim the evidence does not support.

---

# Phase 5 human gate: entity resolution

Gate owner: ktran70
Prepared date: 2026-11-10 (America/Chicago)
Status: ____________  (ACCEPT / ACCEPT WITH CONDITIONS / NOT ACCEPTED)

## 1. Decision (choose exactly one; delete the others)

- [ ] **ACCEPT — full pass.** Phase 5 is accepted against the Phase 5 gate in `README.md`. Every precondition in section 7 is closed and every row in section 2 reads MET. Acceptance covers exactly the scope and exceptions in sections 2 to 5, and none of section 6.
- [ ] **ACCEPT WITH CONDITIONS.** Accepted against the gate, with the conditions listed here carried forward as tracked follow-ups: ____________
- [ ] **Engineering complete, evaluation deferred.** The quality-evaluation items are deferred; the original requirements are not reduced or satisfied. Requires the scope amendment and the deferral target named in `human-gate-evaluation-amendment.md`. Permitted label: "engineering complete, evaluation deferred". Not permitted: "Phase 5 accepted" or "gate met".
- [ ] **NOT ACCEPTED. Hold open.** Supplemental evaluation required before acceptance. Reason: ____________

Acceptance, if given, covers exactly the scope and exceptions in sections 2 to 5, and none of section 6.

## 2. The Phase 5 gate in README.md, item by item

The authoritative gate is the six-bullet "Gate" list under "Phase 5: implement entity resolution" in `README.md`. The evaluation requirements in the same work order are tracked in section 3.

Labels: ORCH-RAN = the orchestrator ran it and saved raw output; HUMAN = a decision or attestation of the gate owner; CODE = read from source and tests.

| README gate bullet | Status | Evidence |
|---|---|---|
| Exact ID conflicts do not silently merge | MET | CODE: conflicting authoritative identifiers yield CONFLICT, never ACCEPTED; same-record distinct author positions never merged even on a shared ORCID (human decision F1). Round 17 review confirms IMPLEMENTED. Diagnostic run: 4 identity conflicts, 21 work conflicts, 0 silent merges |
| The LLM can abstain | MET, with a documented limit | CODE: strict accept/reject/abstain schema, bounded unresolved band, cache keyed by input hash, prompt version, model version, policy version. Limit: no live provider is configured (`Adjudication.scala:35-36`), so no real-model metric exists. Recorded in section 5 |
| Evaluation examples are traceable to source records | MET | `verification/flagged-label-evidence-worksheet.csv` (39 rows) carries source locators for both sides; `verification/flagged-label-supporting-evidence.md` cites DBLP, OpenAlex and Crossref sample lines per row; split manifest binds pair IDs to queue rows |
| Gold labels are human-reviewed | **PARTIAL: human-confirmed, model-proposed** (corrected 2026-11-10) | HUMAN: `modules/entity-resolution/review-queue/batch-labels-reviewed.csv`, sha256 `14bd319cd2ec448e48267e9b8fc7062b62419b755e8cf067f0a32977e71c1c9c`, 200 rows, 186 MATCH / 14 NON_MATCH / 0 UNSURE, single reviewer, unadjudicated. Attestation `human-gate-label-provenance.md`, signed 8 Nov. **Method, now disclosed:** for every pair a model proposed a label and the reviewer confirmed or overrode it in conversation after checking archived source records (`drafts/human-actions/REVIEW-21-200.md`, `drafts/human-actions/ai-assisted-review-01/REVIEW-01.md`). For pairs 21–200 the proposals were 149 MATCH, 6 NON_MATCH, 25 UNSURE; 25 UNSURE proposals were resolved to definite labels. No agent wrote a label to a file. The 8 Nov attestation did not describe the proposal step. See section 5 item 10 and precondition 1 |
| Precision and recall reported separately, not hidden behind one aggregate | ____________ (PENDING precondition 1) | Reported separately per task and per partition today; see section 3. The reported precision is not yet informative in three of four partitions. Fill after precondition 1 |
| The reviewer verifies no data leakage from evaluation labels into matching logic | ____________ (PENDING precondition 4) | Split freeze reports `split verified: no leakage, hashes match` (`validatorVersion review-label-validator/1`); round 17 found no violation in the changed files. Limit: the check is exact-key only (folded `work:`, `orcid:`, `oaauthor:`, `name:` keys, queue components, duplicate pairs), and the leakage scan is by type name and quoted JSON key. Needs the final-tree reviewer statement |

## 3. Evaluation requirements from the work order

| Requirement | Status | Evidence |
|---|---|---|
| At least 200 manually reviewed candidate pairs | MET | 200 rows, single reviewer; hash and attestation in section 2 |
| Precision, recall, F1, confusion matrix, coverage, per task | REPORTED; informative in one partition of four | `verification/corrected-evaluation-report.md` section 3. Calibration identity: n 128, TP 77, FP 0, TN 8, FN 0, P 1.0, R 0.675 (77/114), F1 0.806. Calibration work: n 21, TP 16, FP 0, P 1.0, R 0.762 (16/21), F1 0.865. Held-out identity: n 45, TP 40, FP 0, P 1.0, R 0.889 (40/45), F1 0.941. Held-out work: n 6, TP 4, FP 0, P 1.0, R 0.667 (4/6), F1 0.800 |
| Metrics by match path (exact ID, deterministic bibliographic, probabilistic, LLM-adjudicated) | MET (precondition 2 closed 2026-11-10) | `verification/supplemental-evaluation/diagnostic-evaluation-report.json`, `results.<partition>.<task>.byPath`, plus a `byPathExcludingCrossScriptGuard` view. Extracted below. **Calibration identity:** EXACT_IDENTIFIER n 27, P 1.0 (25/25), R 0.926 (25/27), F1 0.962, 2 conflict-match; DETERMINISTIC_BIBLIOGRAPHIC n 72, P 1.0 (64/64), R 1.0 (64/64), F1 1.0, TN 8; PROBABILISTIC n 41, P n/a (0/0), R 0 (0/35), all 41 UNRESOLVED (35 match-labelled, 6 non-match-labelled); LLM_ADJUDICATED n 0, empty. **Calibration work:** EXACT_IDENTIFIER n 33, P 1.0 (16/16), R 0.762 (16/21), F1 0.865, 5 conflict-match, 12 conflict-non-match; other three paths empty. **Held-out identity:** EXACT_IDENTIFIER n 3, P 1.0 (3/3), R 1.0; DETERMINISTIC_BIBLIOGRAPHIC n 37, P 1.0 (37/37), R 1.0; PROBABILISTIC n 5, P n/a, R 0 (0/5), all 5 UNRESOLVED; LLM_ADJUDICATED n 0, empty. **Held-out work:** EXACT_IDENTIFIER n 8, P 1.0 (4/4), R 0.667 (4/6), F1 0.8, 2 conflict-match, 2 conflict-non-match; other three paths empty. **Three findings to carry into the final report:** (a) the PROBABILISTIC path accepts nothing in any partition, so the shipped scoring policy contributes zero accepted decisions; (b) LLM_ADJUDICATED is empty everywhere, consistent with no live provider; (c) work resolution runs on EXACT_IDENTIFIER alone, so it is DOI equality only. **Source-set caveat:** these figures come from the 229-row combined set, not the signed 200-row file; see precondition 1 |
| Error analysis, at least 10 false positives and 10 false negatives when available | ____________ (PENDING precondition 1) | No false positive is observable in any partition today: FP 0 everywhere, and three partitions contain no NON_MATCH label, so FP is impossible there by construction. "When available" currently resolves to zero available FPs |
| Threshold sensitivity analysis | REPORTED as a diagnostic | `corrected-evaluation-report.md` section 6: the shipped identity policy (accept 0.80, reject 0.30) accepts none of the 41 calibration probabilistic decisions; maximum score 0.753; 35 MATCH-labelled and 6 NON_MATCH-labelled pairs fall UNRESOLVED. Routed to match-policy review. No threshold change is recommended or made |
| Frozen calibration/held-out split, label provenance, independent no-leakage review | MET for the freeze; review PENDING (precondition 4) | `verification/supplemental-evaluation/validate-and-freeze.log`: accepted 229, rejected 0, unlabelled rows 0, queue pairs without a row 437; `split-manifest.json` frozen; split verified, hashes match |
| Unresolved and conflict rates with denominators | MET | `verification/supplemental-evaluation/diagnostic-evaluation.log`. RESEARCHER_IDENTITY: input 541, accepted 379, rejected 8, unresolved 150, conflict 4, overflow 0, invalid 0. WORK: input 125, accepted 104, rejected 0, unresolved 0, conflict 21, overflow 0, invalid 0. Review items 182; manifest sha256 `sha256:b57585a2dbffccbddd0d27e2e47388c4dad215d18058573c9ef8df3e81978031` |
| Candidate recall | ____________ (PENDING precondition 3) | Two figures are on record and disagree: `corrected-evaluation-report.md` section 4 reports one evaluable pair across the batch (the batch-specific export is missing at least one endpoint for 113 of 114 calibration identity MATCH pairs, all 21 calibration work pairs, all 45 held-out identity pairs and all 6 held-out work pairs); the earlier gate text reports 47 evaluable pairs of 186. Reconcile and record one number with its denominator |
| Repeat local runs deterministic, bounded, provenance complete | PARTIAL | Queue determinism shown; evaluation determinism not yet shown across repeat runs |
| Feature and adversarial tests, dataset checks, current-tree `sbt check` with raw logs | ____________ (PENDING precondition 5) | Latest captured: ORCH-RAN round 55, `verification/round55-orchestrator-sbt-check-frozen-split.txt`, `SBT_EXIT_STATUS=0`, totals 648 core, 645 entity-resolution, 288 Hadoop, 880 adversarial, 83 build, 0 failed. Round 55 predates the 11-09 supplemental-evaluation work; a current-tree run is required |
| Independent full-Phase-5 reviewer verdict exactly APPROVE on the final tree | ____________ (PENDING precondition 4) | Latest on record: round 17, APPROVE WITH CONDITIONS (`reviews/review-round-17-code-reviewer.md`). No saved review exists for rounds 18 to 54 |
| Summary, evaluation report, Phase 6 handoff, human worksheet complete | ____________ (PENDING precondition 6) | `orchestrator-summary.md`, `evaluation-summary.md` and `handoff-phase6.md` do not exist |
| Phase 4 prerequisite accepted | MET | `docs/agent-runs/phase-04/human-gate.md`: Status ACCEPT, signed 6 Nov |

## 4. Process facts preserved

- The labels are single-reviewer and unadjudicated: 200 rows SINGLE_REVIEWER, 0 ADJUDICATED, 0 DISPUTED. The labeler and the gate owner are the same person; reviewer authenticity is therefore a self-attestation. Section 5 item 4 records how you decide to treat that.
- The flagged-row evidence review was carried out on 2026-11-09 under your OpenAlex location rule (`human-direction-2026-11-09-location-rule.md`, `verification/openalex-location-rule-2026-11-09.md`). No label was changed by it.
- A decisive row marked DISPUTED is excluded from every decisive metric and counted in `labelCounts.disputedExcluded`. The batch has 0 DISPUTED rows, so no number changes.
- Split counts: the request to exclude DISPUTED rows from decisive class counts while keeping them in partition membership needs a split-format version change and your approval. Not made. No DISPUTED rows exist today.
- The earlier closure packet `PREPARED-phase5-closure-packet-2026-11-08.md` is superseded: it records the labels as MISSING and the templates as blank, which was true on 8 November and is no longer true.
- `docs/agent-runs/phase-05/commit.txt` does not exist. You create it and write the hash yourself after the commit; no agent writes it.

## 5. Exceptions and known limits I accept (fill or delete each)

Accepting a limit does not authorize any future deviation. The history stays in the evidence files and is not rewritten.

1. **No live LLM provider.** LLM adjudication is structurally complete and bounded but never exercised against a real model. No real-model metric is claimed. Accept: [ ] yes [ ] no
2. **Identifier policing is a fixed regex list** (round 17 N2, LOW). Unlisted identifier shapes are not policed. Accept as a recorded limit: [ ] yes [ ] require a fix first
3. **Leakage scanning is name-based and exact-key** (round 17 N3, LOW; `corrected-evaluation-report.md` section 4). It is not a general no-leakage proof. Accept as a recorded limit: [ ] yes [ ] require a fix first
4. **Reviewer authenticity is a self-attestation.** The labeler and the approver are the same person, and no independent check exists. Accept as a recorded limit: [ ] yes [ ] no, I require an independent check
5. **Cross-file ordering** (round 17 N3 / R17-N3, LOW): conflict and dedupe order sorts by (line, pairId) across two files with independent line numbering, so the kept ID and its provenance can differ while the outcome is the same. Accept as a recorded limit: [ ] yes [ ] require a fix first
6. **Uncalibrated thresholds.** The shipped identity policy accepts none of the calibration probabilistic decisions (maximum score 0.753 against an accept threshold of 0.80). Both policies remain uncalibrated. Accept: [ ] yes [ ] no
7. **CJK coverage is zero** in both tasks, and the hard-negative coverage target is not met by human review. Accept: [ ] yes [ ] no, I will label CJK pairs (see precondition 1)
8. **Crossref timing relative to the stop decision** is unresolved on the record. Accept as a recorded limit: [ ] yes [ ] no, resolve first
9. **Measured scale is small.** The samples are small; nothing ran at scale or on a cluster. Accept: [ ] yes [ ] no
10. **Labels are model-proposed and human-confirmed, not independently produced** (found 2026-11-10; applies to BOTH the 200-row batch and the 29 supplemental rows). A model proposed every label; the reviewer confirmed or overrode each after checking archived sources. A confirmation step shares the anchor of the proposal it reviews, so agreement between the labels and the matcher is not fully independent evidence. Accept as a recorded limit: [ ] yes [ ] no, I require an independently labelled subset
11. **UNSURE proposals were resolved to definite labels** (25 of 180 in pairs 21–200). The 0 UNSURE count in the signed batch should not be read as every pair being clear-cut. Accept as a recorded limit: [ ] yes [ ] no

## 6. NOT verified, NOT accepted, NOT authorized by this gate

- No distributed or cluster run, no EMR run, no live infrastructure change, no deployment, no AWS mutation, no network acquisition and no cost is authorized. Infrastructure changes remain human-only after a reviewed plan and cost estimate, as the escalation rules require.
- No match probability, threshold decision or accepted link is a validated fact. Thresholds are uncalibrated and no precision figure is informative outside calibration researcher identity until precondition 1 closes.
- No LLM adjudication output is usable; no real provider is configured.
- Phase 6 execution is NOT authorized by this gate. Phase 6 may consume the versioned contracts (`MatchCandidate`, `ResolutionModel`, `id-rules/2`, the four disposition output shapes), the conflict and unresolved records kept separate and unmerged, and the provenance fields — each labelled EXPERIMENTAL. Phase 6 must not merge unresolved or conflict records to make graph metrics look complete, and must carry a note that graph results inherit the uncertainty of the resolution step.
- No label is created, changed or inferred by any agent. No batch is re-frozen and no replacement batch is produced by this gate.
- External benchmark sets (DBLP-ACM, Medline) are not used, so no external-benchmark performance is claimed.

## 7. Preconditions for ticking ACCEPT

Each row must be closed and its section 2 or 3 row filled with the resulting evidence before the full-pass box is signed. Owners are from the matrix in `README.md`.

| # | Precondition | Who | Why it blocks a full pass |
|---|---|---|---|
| 1 | **Settle which label set is official, then make one evaluation rest on it.** Two sets exist: the signed 200-row `batch-labels-reviewed.csv` (186 MATCH / 14 NON_MATCH / 0 UNSURE, sha256 `14bd319c…`) and the 229-row `combined-labels.csv` used by the 11-09 run (198 / 28 / 3 UNSURE, sha256 `39c5c294…`), which adds 29 rows including the 14 non-matches that give work resolution and held-out any non-match at all. Both sets are model-proposed and human-confirmed (section 5 item 10), so no provenance distinction separates them. Recommended route: sign `human-gate-label-provenance-229.md` from `drafts/human-actions/PREPARED-label-provenance-229-2026-11-10.md`, making the 229-row set official, then rerun the evaluation on it so section 2 and section 3 cite one set throughout. Alternative: keep the 200-row set official, cite the 229-row run only as a diagnostic, and label fresh non-matches for held-out identity and work resolution from the 437 unlabelled queue pairs | you (labeler and approver) | Without a non-match label in a partition, precision there is 1.0 by construction and no false positive can exist, so the README bullet "precision and recall reported separately" reports a number that cannot fail and the 10-FP error analysis has nothing to draw on. The 229-row set fixes that; the 200-row set does not. Mixing figures from the two sets in one record would misstate the evidence |
| 2 | ~~Per-match-path metrics~~ **CLOSED 2026-11-10.** Already implemented and produced; extracted into the section 3 row. No code change was needed | — | Was listed as missing; the engine computes `byPath` over all four paths and the 11-09 run emitted it |
| 3 | Candidate recall reconciled to one number with its denominator. Regenerate the batch-specific Hadoop export so both endpoints of the batch pairs are present, then rerun the recall tool | `hadoop-engineer`, then orchestrator | Two figures disagree on record (1 evaluable pair against 47 of 186). A gate cannot rest on an unreconciled metric |
| 4 | A full independent `code-reviewer` pass on the final tree returning **exactly APPROVE**, with an explicit no-leakage statement. Round 17 findings N1, N2, N3, N4, N5 fixed or accepted as limits in section 5 first | `entity-resolution-engineer`, `test-engineer`, then `code-reviewer` | The acceptance checklist requires exactly APPROVE with no unresolved conditions. The latest review is APPROVE WITH CONDITIONS and does not cover rounds 18 to 54 |
| 5 | A fresh current-tree `sbt check` with raw log saved, after preconditions 1 to 4 land | orchestrator | Round 55 predates the 11-09 supplemental work and the tree has changed since |
| 6 | `orchestrator-summary.md`, `evaluation-summary.md` and `handoff-phase6.md` written; README fixes complete | orchestrator, `documentation-engineer` | All three are required deliverables and none exists |

Two further items are yours alone and are not preconditions, but must be recorded somewhere in this file before signature:
- **N4 reading:** the compound reviewer value "entity resolution" is refused as a whole value at `Labels.scala:330`, while your D3 decision lists single words only. Decide: [ ] refuse the compound value (entity-resolution-engineer implements and tests) [ ] accept it [ ] defer with D3 wording.
- **Unresolved flagged pair IDs:** list any flagged row whose evidence you consider still unresolved after the 11-09 review, or write "none". ____________

## 8. Staging and commit (human actions; nothing is staged or committed by agents)

Stage BY PATH, never `git add -A`. Expected paths: `modules/entity-resolution/**`, the new `modules/core` resolution sources and specs, `docs/entity-resolution.md`, `docs/agent-runs/phase-05/**`, `README.md`, and the Phase 5 build and test changes. Exclude the test marker file, build outputs (`target/`), and any unrelated untracked tree. After the commit you create `docs/agent-runs/phase-05/commit.txt` and write the hash into it yourself.

Name: ____________
Date: ____________
Signature: ____________
