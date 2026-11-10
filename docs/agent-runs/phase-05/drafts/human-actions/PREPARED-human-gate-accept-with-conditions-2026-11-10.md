# Phase 5 human gate, ACCEPT WITH CONDITIONS — PREPARED DRAFT — NOT APPROVED

Written for: the human approver (gate owner). Drafted by the orchestrator; rewritten on 2026-11-10 after the final review (`reviews/review-final-2026-11-10-code-reviewer.md`, APPROVE WITH CONDITIONS), with every correction it required folded in. A draft for you to copy and sign; no decision field is filled.

**Destination:** `docs/agent-runs/phase-05/human-gate.md` (protected; agents cannot write it). Replace that file's whole content with the text below the rule; do not merge with what is there.

**Before you sign:** sign the addendum `PREPARED-label-provenance-283-addendum-2026-11-10.md` (copy it to `human-gate-label-provenance-283-addendum.md`), and read the reviewer re-check of these corrected records (section 4).

---

# Phase 5 human gate: entity resolution

Gate owner: ktran70
Prepared date: 2026-11-10 (America/Chicago)
Status: ____________  (ACCEPT WITH CONDITIONS / NOT ACCEPTED)

## 1. Decision (choose exactly one; delete the other)

- [ ] **ACCEPT WITH CONDITIONS.** Phase 5 is accepted against the Phase 5 gate in `README.md`. Every required behaviour is implemented, every evaluation requirement is satisfied as stated in section 3, and the conditions in section 5 are carried forward as tracked follow-ups. Acceptance covers exactly sections 2 to 5 and none of section 6.
- [ ] **NOT ACCEPTED. Hold open.** Reason: ____________

A full pass without conditions is not supported by the record: the independent review returned APPROVE WITH CONDITIONS, not APPROVE.

## 2. The Phase 5 gate in README.md

Labels: ORCH-RAN = run by the orchestrator, raw output saved; HUMAN = a decision or attestation of the gate owner; CODE = read from source and tests; REVIEW = the independent final review.

| README gate bullet | Status | Evidence |
|---|---|---|
| Exact ID conflicts do not silently merge | MET | CODE: conflicting authoritative identifiers yield CONFLICT, never ACCEPTED; same-record distinct author positions are never merged even on a shared ORCID (human decision F1). ORCH-RAN run `run-0109b636da94fba846cb97d3dc893c64`: 30 conflicts raised (5 identity, 25 work); canonical-ID uniqueness holds. Transitive, cluster-level merges are not evaluated (`metricScope`; run manifest `knownLimits`). |
| The LLM can abstain | MET, condition 1 | CODE: strict accept/reject/abstain schema, bounded unresolved band, cache keyed by input hash, prompt, model and policy version. No live provider is configured, so `LLM_ADJUDICATED` is empty everywhere. |
| Evaluation examples are traceable to source records | MET | Source locators for both sides of every pair in the queue and the labelling sheets; `verification/flagged-label-evidence-worksheet.csv`; the split manifest binds each pair ID to a queue row. |
| Gold labels are human-reviewed | MET | HUMAN: `human-gate-label-provenance-283.md` (signed 10 November) attests that the labeler reviewed all 283 labels against the source records. The addendum corrects how the 83 part-2 suggestions were produced (71 of 83 from fixed templates). That bears on independence (condition 4), not on whether review took place. |
| Precision and recall reported separately, not hidden behind one aggregate | MET, condition 2 | ORCH-RAN `verification/rule2-evaluation/evaluation-report.json`, `status VALID`, `heldOutValid true`: per task and partition with denominators, plus all four match paths. Section 3. |
| The reviewer verifies no data leakage from evaluation labels into matching logic | MET, with stated limits | REVIEW, quoted from part 1 of the final review: "I found no path, by import or by file path, from evaluation labels, label types, split manifests or evaluation output into matching code. The evaluated run (`run-0109b636da94fba846cb97d3dc893c64`, queue mode) could not have used a label. Its queue carries label fields that are always empty, and the resolver's intake reads none of those fields. Limits: the split check is exact-key only and the code scan is by name; nine matching files were checked only through the automated scan; no hash of the code or policy from before labelling is on record." `ResolveCli` has no `--labels` or `--split` flag; the run manifest records `labelsRead: false`. ORCH-RAN `check-split` on the final tree: "split verified: no leakage, hashes match". |

## 3. Results

Evaluated over the committed queue `modules/entity-resolution/review-queue/review-queue.jsonl` (651 pairs, `review-queue-rules/2`, sha256 `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e`). Labels: 283 (187 MATCH, 96 NON_MATCH, 0 UNSURE), sha256 `b02dc5e4cca0688aa16cd0fa0b190fe683acb61fd3f9e819d29e86fb24d21d16`. Split: `entity-work-grouped-split/6`, bound by `manifestSha256` `0e4ea72939e2829a83482e973c06cff9fde3591c6da19a178dfeeacf23776175` (file bytes `b532ff17a589c692763022e9252147e1f8de7dfc99211ba91dcf16005e1cf58d`).

**Reproduced on the final tree** (`verification/rule2-evaluation/rerun-final-tree.md`): the same run id; all 1,408 resolver records identical; evaluation and recall `results` identical to the first run.

| Partition / task | n | Precision | Recall | F1 | TP | FP | TN | Missed | Coverage |
|---|---:|---|---|---|---:|---:|---:|---:|---|
| CALIBRATION / RESEARCHER_IDENTITY | 214 | 1.0 (103/103) | 0.7305 (103/141) | 0.8443 | 103 | 0 | 19 | 38 | 0.5701 |
| CALIBRATION / WORK | 46 | 1.0 (18/18) | 0.75 (18/24) | 0.8571 | 18 | 0 | 3 | 6 | 0.4565 |
| HELD_OUT / RESEARCHER_IDENTITY | 18 | 1.0 (14/14) | 0.7778 (14/18) | 0.875 | 14 | 0 | 0 | 4 | 0.7778 |
| HELD_OUT / WORK | 5 | 1.0 (2/2) | 0.5 (2/4) | 0.6667 | 2 | 0 | 0 | 2 | 0.4 |

"Missed" counts labelled MATCH pairs left UNRESOLVED or raised as CONFLICT. None was REJECTED, so the report's narrow FN count is 0.

**Candidate-generation recall** (all-source lookup): calibration identity 0.758 (25/33); held-out identity 1.0 (7/7); calibration work 0.667 (4/6); held-out work 1.0 (2/2). `endpointNotInWorks` is 0 everywhere. Most work MATCH pairs are same-DOI and collapse to one Phase 4 work ID, so only 8 are evaluable. One calibration work miss is `pair-af876276253d819eb3d0c1fa359127f2`, the only MATCH among the 83 new candidates.

### Evaluation requirements from the work order

| Requirement | Status |
|---|---|
| At least 200 manually reviewed candidate pairs | MET: 283 |
| Precision, recall, F1, confusion matrix, coverage, per task | MET: the table above |
| Metrics by match path | MET: `byPath` for all four partitions. The probabilistic path accepts nothing; `LLM_ADJUDICATED` is empty; work runs on exact-identifier equality plus 3 deterministic decisions |
| Error analysis, at least ten false positives and ten false negatives when available | **FN half MET; FP half satisfied only by "when available".** `verification/rule2-evaluation/false-negative-analysis.md` analyses all 50 missed matches with 14 worked examples, in five causes: every work miss is an ACM and IEEE DOI pair for one paper raised as CONFLICT (8); same paper and position with a name that is not exact or is initials only (14); same name across works with no shared identifier (17); one record whose sources disagree on the author list (8); specified behaviour, two conflicting ORCIDs and one cross-script guard (3). No false positive exists under any definition, so that half has nothing to analyse. |
| Threshold sensitivity analysis | MET: `calibrationThresholdSensitivity`, both tasks; no threshold change made |

### Required behaviour

All twelve implemented: exact identifier rules (eight `IdentifierKind` cases), normalization, the twelve researcher and eight work features listed in the work order, versioned policy, separate accept/reject/unresolved thresholds, conflict detection, bounded LLM band, strict schema, candidate-bound identifiers, four-part cache key, four disposition outputs, review queue. Semantic Scholar identifiers and repository URLs are implemented but never exercised; the samples contain neither.

## 4. Verification

| Item | Status | Evidence |
|---|---|---|
| Final-tree `sbt check` | MET | ORCH-RAN `verification/round59-orchestrator-sbt-check-final.txt` (sha256 `6f103e40e78b4061e3cbe48812aca2e899c1483ddebe320e8dae8a15d2e20f8e`), `SBT_EXIT_STATUS=0`, 317 s, completed 2026-11-10 16:33, run after the rule-2 queue adoption and after all code changes. Totals: 648 core, 680 entity-resolution (679 passed, 1 skipped), 292 Hadoop, 880 adversarial, 83 meta-build; 0 failed, 0 errors; `scalafmtCheck` clean. Entity-resolution grew by 19 tests with the adoption work order; the agent could not reconcile its per-spec counts to that figure exactly (it counted 20), and the real output is authoritative. |
| Independent review | APPROVE WITH CONDITIONS | `reviews/review-final-2026-11-10-code-reviewer.md`, anchored to round 58. No HIGH finding, no leakage. Its five MEDIUM and eight LOW findings are dispositioned in section 5. A narrow re-check of the corrected records, `reviews/review-recheck-2026-11-10-code-reviewer.md`, returned RECORDS NEED CORRECTION: every metric, hash and count was right; text residues and new wording errors were found and then corrected in every file it named. It did not review code; the queue-adoption test changes (10 entity-resolution specs) have `sbt check` evidence but no code review (section 5). |
| Rule-2 queue adopted as the committed queue | MET | `agent-reports/report-2026-11-10-entity-resolution-engineer-ADOPT-RULE2.md`. Built by the committed builder, byte-equal to the evaluated queue (`33532e28…`). The rule-1 queue is preserved byte for byte in `modules/entity-resolution/review-queue-rule1/` (`07c89330…`). |
| Signed labels untouched | MET | `batch-labels-reviewed.csv` sha256 `14bd319c…` before and after; now pinned by a test. |
| Agent reports saved | MET | Six 2026-11-10 agent reports in `agent-reports/` and the final review in `reviews/`, each extracted verbatim from the agent's final message. Scripts the review cited are archived in `verification/scratch-scripts-2026-11-10/`. |
| Phase 4 prerequisite | MET | `docs/agent-runs/phase-04/human-gate.md`, ACCEPT, 6 November |

## 5. Conditions I accept (tick each, or strike it and say what you require instead)

1. **LLM adjudication is never exercised.** It is implemented and tested, but no live provider is configured and no real-model metric exists. Accept: [ ] yes [ ] no
2. **Held-out evidence is thin, and this phase made it thinner.** HELD_OUT / RESEARCHER_IDENTITY has no NON_MATCH label, so its precision is true by construction. HELD_OUT / WORK has one NON_MATCH label, decided CONFLICT rather than REJECTED, so precision there is untested in practice though not vacuous. Precision is measured only in the two calibration partitions (73 and 22 negatives; 19 and 3 decided as true negatives). Regenerating the queue added pairs that joined previously separate components, so held-out fell from 51 pairs (2026-11-08 split) to 23, which is 8.1% of labels against a 60/40 design (arithmetic across two records; the 2026-11-08 split file is not on record, so this was not checked pair by pair). The split was frozen once and not re-run to recover pairs. Accept: [ ] yes [ ] no
3. **No false positives were observed, and the negatives are easy.** Every one of the 82 new negatives differs in given name, or in DOI, title and author list (the 14 earlier negatives were not checked for this); the matcher decides on identifier and DOI equality. 71 of the 83 new suggestions came from templates keyed on the same differences the generating rules selected on, so the calibration true negatives largely measure agreement between two name- or DOI-difference rules (addendum). Accept: [ ] yes [ ] no
4. **The matcher avoids errors largely by abstaining, and the labels are not independent of it.** 50 of 187 labelled matches were missed, all as abstentions or conflicts; coverage is 0.46 to 0.78; the probabilistic path accepts nothing at the uncalibrated 0.80 threshold. The false-negative analysis finds two causes that look like specific policy gaps (one paper with two DOIs; same paper and position with a non-exact name). Both are inferred from outcomes, not traced in code, and are routed to match-policy review to confirm, not fixed here. Every label began as a model suggestion. Accept: [ ] yes [ ] no

### Fixed during this phase

Round-17 findings N1, N2, N3, N5 (`modules/entity-resolution`) and N4 plus three siblings (`tests/adversarial`), each with a test that can fail, confirmed by the final review (N4's three siblings were not located by the reviewer). Final-review findings M1, M2, M5, L1 to L6 and L8 are corrections to the record, made in this draft, `evaluation-summary.md`, `orchestrator-summary.md` and `verification/rule2-evaluation/README.md`. M3 is corrected by the addendum. M4 is addressed by saving the reports and archiving the scripts; its edit route is the exception below.

### Accepted as recorded limits, not resolved

- **Exception (final review M4):** `hadoop-engineer` edited its own files through Python scripts rather than the Write and Edit tools, which bypasses the path fences and the scalafmt hook (known gap 1A). Ownership held, formatting was restored and `sbt check` passes. The adoption work order also placed queue data files by shell copy, because exact bytes of a 1.75 MB file cannot reasonably go through the Write tool. Accept as a recorded exception, not a precedent: [ ] yes [ ] no
- **The queue-adoption test changes were not code-reviewed.** Work order P5-WO-ADOPT-RULE2 changed 10 entity-resolution test specs and their pinned values after the final review; they pass `sbt check` (round 59) and the records re-check confirmed the adoption records agree, but no reviewer read the pin changes. Accept as a recorded limit: [ ] yes [ ] no, review them first
- **Residuals on the round-17 fixes:** N2 leaves one assertion that compares two identical constructions (final review I1); N5 counts a refusal reason for `SafeJson` refusals but not for a line that fails `ujson` parsing (I2), and `TOO_LARGE` is untested; the N3 file rank is a prose-documented constant; the conflicting-endpoint message names a line but not its file, and one sort uses the file-name string rather than the rank (L7, cosmetic, `entity-resolution-engineer`).
- **Seven weak-assertion sites under `tests/**`** of the N4 class, recorded with file and line in `agent-reports/report-2026-11-10-test-engineer-R17-N4b.md`. Accept: [ ] yes [ ] no
- **Side-order name scores:** on the adopted queue, two new `R5` pairs (`pair-59f95d9e46ea759fd9727e5f22e69782`, `pair-d6b926826513eb3dcefbf5a1b8314278`) get a name score that depends on side order. No decision changes, because the pipeline orders sides by id. Pinned by test.
- **`review-queue-rule1/` is not protected by the CLI's `--out-dir` refusal**, so a mistaken queue command could overwrite it; the `HistoricalFixturesSpec` hash pins would detect it but not prevent it.
- **Untested boundaries** on the new queue rules: year delta exactly 5, Jaccard exactly 0.2, `R5` corroborated by venue alone. `works.jsonl` count and digest are characterisation pins.
- The identifier check is a fixed regex list; the leakage scan is by name and exact key; no CJK coverage; single reviewer, no adjudication; the labeler and the approver are the same person; measured scale is 156 non-synthetic sample works; the Crossref expansion data contributed nothing.

## 6. NOT verified, NOT accepted, NOT authorized

- No cluster or EMR run, no live infrastructure change, deployment, AWS mutation, network acquisition or cost. Infrastructure changes remain human-only after a reviewed plan and cost estimate.
- No accepted link, match probability or threshold decision is a validated fact outside the two calibration partitions. No LLM output is usable.
- Phase 6 execution is NOT authorized. Phase 6 may consume the versioned contracts, the four disposition outputs with conflict and unresolved records kept separate and unmerged, and the provenance fields, each labelled EXPERIMENTAL (`handoff-phase6.md`).
- No external benchmark performance is claimed.

## 7. Decisions for me to record

1. **Batch files.** The adoption kept `batch-manifest.json`, `batch-labels-template.csv` and the batch labelling sheet in `review-queue/`, unchanged, as the record of the 200-pair batch selected from the rule-1 queue; that binding resolves to the preserved copy in `review-queue-rule1/`, and supplying it with the adopted queue is refused. [ ] confirm [ ] change: ____________
2. **Where the 83 new labels live.** `verification/rule2-evaluation/rule2-labels-approved.csv` and the combined `combined-labels-283.csv`, not in `review-queue/`, so the signed 200-row file stays untouched. [ ] leave as is [ ] place a combined gold-set file at ____________
3. **Reviewer authenticity**, since the labeler and the approver are the same person: [ ] accept as a recorded limit [ ] require an independent check
4. **Addendum signed** (`human-gate-label-provenance-283-addendum.md`): [ ] yes

## 8. Staging and commit (human actions; nothing is staged or committed by agents)

Stage BY PATH, never `git add -A`, using `drafts/human-actions/PREPARED-staging-plan-2026-11-10.md`. It splits the 74 changed paths into four groups, with the review coverage on record for each. Decide group C (other Phase 5-era changes in `modules/core`, `modules/hadoop`, `tests/adversarial`, `README.md` and `datasets/`, with `sbt check` evidence and partial or unestablished review coverage; rounds 1 and 2 reviewed the Hadoop CJK work and the adversarial suite):
[ ] stage with Phase 5 and accept as a recorded exception (recommended: `sbt check` has only been run with them present, and the entity-resolution code depends on the core contract changes)
[ ] have them reviewed first
[ ] leave unstaged
Do not stage group D (earlier phases' records). After the commit, create `docs/agent-runs/phase-05/commit.txt` and write the hash into it yourself.

Name: ____________
Date: ____________
Signature: ____________
