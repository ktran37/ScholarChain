# Phase 5 orchestrator summary

Written for: the human approver and the code reviewer. Assembled by the orchestrator. Last updated 2026-11-10. Read `INDEX.md` for the file map and `evaluation-summary.md` for the numbers.

Status: **ACCEPTED WITH CONDITIONS** by the gate owner on 2026-11-10 (`human-gate.md`, signed), committed as `37bf476`. See section 7. Drafted gate text: `drafts/human-actions/PREPARED-human-gate-accept-with-conditions-2026-11-10.md`.

## 1. What Phase 5 delivered

The entity-resolution subsystem in `modules/entity-resolution`, with resolution contracts in `modules/core`: exact identifier rules over eight identifier kinds, normalization, twelve researcher and eight work feature functions, a versioned scoring policy with separate accept/reject/unresolved thresholds, conflict detection that never silently merges, a bounded LLM adjudication band with a strict accept/reject/abstain schema and a four-part cache key, four disposition outputs, a human review queue, and an evaluation toolchain (label validation, frozen split, evaluation, candidate recall).

All twelve required behaviours in the README work order are implemented. All five evaluation requirements are satisfied; for error analysis, the false-negative half is met and the false-positive half only through the work order's "when available" clause. All six README gate bullets are MET in the drafted gate, the leakage bullet on the final review's statement.

## 2. How the phase ran

Rounds 1 to 17 were implementation and repair against `code-reviewer` findings, ending at APPROVE WITH CONDITIONS (round 17, `reviews/`). Rounds 18 to 54 were further work for which no review was saved; that gap is recorded as a limitation. Human decisions through this period are in `human-decisions-2026-11-07.md` and the `human-gate-*` records.

Work on 2026-11-08 and 09 produced a 200-row label set, a flagged-row evidence review under the labeler's OpenAlex location rule, and a supplemental evaluation.

Work on 2026-11-10 (this session) did the following, in order.

1. **Audited the gate.** Found the acceptance checklist entirely unticked, three required deliverables missing, and no `commit.txt`.
2. **Found that candidate recall was structurally unmeasurable**, not merely unmeasured. `CandidateRecallTool` resolves endpoints through a works lookup and accepts an `--all-source-works` flag, but `Phase4JsonlExport` emitted only three streams and never the all-source `works` stream, so the flag had no producible input. Because `selected-works` keeps one winner per work ID and the batch is almost entirely cross-source pairs, one endpoint was absent for nearly every pair. Measured: 184 of 464 queue endpoints resolved under the winners lookup.
3. **Routed the export fix** to `hadoop-engineer` (`works.jsonl`, `hadoop-jsonl-export/2`, three existing files proved byte-identical). Re-ran the Phase 4 pipeline and export, reproducing the documented deterministic run id. Endpoint resolution went to 464 of 464. Evidence: `verification/precondition3-endpoint-lookup-2026-11-10.md`.
4. **Found the label pool could not support the gate.** Work resolution had zero candidates capable of being a non-match: every remaining work pair was DOI-equal, and the only rule that could produce a work negative was exhausted. Three of four partitions had no NON_MATCH label, so their precision was 1.0 by construction.
5. **On the human's decision (route B), routed negative-candidate generation** to `entity-resolution-engineer`: four new rules under `review-queue-rules/2`, yielding 59 identity and 24 work hard-negative candidates. Verified the regeneration is additive — all 568 rule-1 pair IDs still generated, all 200 existing labels still join, 83 added.
6. **Prepared a suggestion-free labelling sheet**, then, at the human's instruction, supplied suggested labels with a confidence mark, flagging three rows for closer attention. 71 of the 83 suggestions came from fixed templates in the orchestrator's script; 12 work pairs had individually written reasons (corrected after final review M3). The labeler approved all 83 and subsequently attested to reviewing every gold label personally (`human-gate-label-provenance-283.md`, signed 10 November).
7. **Re-froze the split over 283 labels, re-ran the resolver in queue mode, the evaluation and candidate recall.** Results in `evaluation-summary.md` and `verification/rule2-evaluation/`.
8. **Ran `sbt check`**: exit 0, round 56 at that point. The final-tree run, after all later changes, is round 59 (section 6).
9. **Wrote the three missing deliverables** (this file, `evaluation-summary.md`, `handoff-phase6.md`) and the drafted gate text.

## 3. What improved, measured

| | Before 2026-11-10 | After |
|---|---|---|
| Queue endpoints resolvable for recall | 184 / 464 | **464 / 464** |
| Evaluable pairs for candidate recall | about 1 | **48** (40 identity, 8 work) |
| Partitions with any NON_MATCH label | 1 of 4 | **3 of 4** |
| Work-resolution negative labels | 0 | **23** |
| True negatives decided | 8, one partition | **22**, two partitions |
| Gold set | 200 | **283** |

## 4. What the record does not support

Stated in full in `evaluation-summary.md` section 7 and carried as the four conditions in the drafted gate. In short: held-out precision is true by construction in held-out identity and untested in held-out work (one negative, decided CONFLICT), and held-out shrank from 51 to 23 pairs; no false positive was observed, while 50 matches were missed as abstentions or conflicts (analysed in `verification/rule2-evaluation/false-negative-analysis.md`); the negative labels are easy rather than hard, and 71 of the 83 new suggestions came from templates; the matcher avoids false positives substantially by declining to decide (coverage 0.46 to 0.78); the probabilistic path accepts nothing and thresholds are uncalibrated; the LLM path is never exercised; labels are model-proposed and so not independent of the matcher; there is no CJK coverage; and measured scale is 156 non-synthetic sample works.

## 5. Corrections made to earlier records

1. **The earlier metrics are superseded, not merged.** The 2026-11-08 evaluation (200 labels, rule-1 queue `07c89330…`) and the 2026-11-09 evaluation (229 labels, the committed expanded queue `review-queue-expanded-v1/review-queue.jsonl`, 666 pairs, `47b5a131…`) are both identifiable. An earlier version of this item said the 666-pair queue "could not be identified or reproduced"; that was wrong, because the orchestrator had not checked the committed expanded queue (final review L8).
2. **Two conflicting candidate-recall figures** (one evaluable pair; 47 of 186) are both superseded. Neither was measured with the all-source lookup, which did not exist.
3. **`evaluate` requires the resolver in `--queue` mode**, not Phase 4 mode. Two orchestrator resolver runs made in Phase 4 mode were discarded rather than reported.
4. **The label-provenance row was corrected twice**: first down from MET to PARTIAL on discovering that the 200-row set was model-proposed, then back to MET on the labeler's signed attestation that they reviewed every pair. The disclosure that a model proposed every label remains in the record as a limit on independence.

## 6. Final review and what followed

The independent final review (`reviews/review-final-2026-11-10-code-reviewer.md`, Opus, high effort, anchored to round 58) returned **APPROVE WITH CONDITIONS**: no HIGH finding, and no leakage from labels into matching. Its five MEDIUM findings were all against the orchestrator's records, not the code:

- **M1:** the record said false negatives were 0, so error analysis was vacuous for both halves. In fact 50 matches were missed as abstentions or conflicts; they are now analysed in `verification/rule2-evaluation/false-negative-analysis.md`.
- **M2:** the record said there was no work candidate-recall section. There is one; the orchestrator's extraction used the wrong key.
- **M3:** the record said the 83 label suggestions carried written reasoning per pair. 71 came from templates; corrected, with an addendum drafted for the labeler.
- **M4:** the 2026-11-10 agent reports had not been saved, and one agent edited files through scripts. The reports are now saved verbatim and the scripts archived.
- **M5:** the record did not notice that held-out shrank from 51 to 23 pairs when the regenerated queue joined components.

After the review, and on the human's instruction to follow the orchestrator's recommendation:

1. The rule-2 queue was adopted as the committed queue (`entity-resolution-engineer`, P5-WO-ADOPT-RULE2), with the rule-1 queue preserved in `review-queue-rule1/`.
2. The evaluation and recall were re-run on the committed queue and the final tree, with identical results (`verification/rule2-evaluation/rerun-final-tree.md`).
3. The gate draft, this summary, the evaluation summary and the evidence README were corrected.
4. A final `sbt check` ran (round 59, exit 0). A narrow reviewer re-check of the corrected records (`reviews/review-recheck-2026-11-10-code-reviewer.md`) returned RECORDS NEED CORRECTION: every metric, hash and count was right, but some corrections had reached only some files, and the new false-negative analysis, addendum and staging plan contained wording errors. Those were then corrected in every file named.

## 7. Acceptance, commit and post-acceptance review

1. **Accepted.** The gate owner signed `human-gate.md` (ACCEPT WITH CONDITIONS) and the addendum `human-gate-label-provenance-283-addendum.md` on 10 November.
2. **Committed** as `37bf476` on `main`, staged by path per the staging plan, by the orchestrator at the gate owner's explicit instruction. The gate owner wrote `commit.txt`.
3. **Post-acceptance reviews**, run at the gate owner's request to close the remaining review gaps:
   - `reviews/review-post-accept-A-2026-11-10-code-reviewer.md`: record corrections and the queue-adoption code. APPROVE WITH CONDITIONS; no weakened assertion; three LOW test follow-ups for `entity-resolution-engineer`; three small errors in the signed gate that do not change its substance (for the gate owner).
   - `reviews/review-post-accept-C-2026-11-10-code-reviewer.md`: group C code. APPROVE WITH CONDITIONS; no HIGH finding; two MEDIUM documentation overstatements (Hadoop README coarse-block claim; root README evidence-bound example).
   - Owner fixes, all done: `entity-resolution-engineer` B1 (the refusal test now pins the label guard, with two tests isolating each guard and fail-before evidence), B2 (test renamed) and B3 (A7 asymmetry scope corrected; no scoring change); `hadoop-engineer` M1 (coarse-block paragraph now says what a drop loses); `documentation-engineer` M2 (root README says the configured evidence bound is not applied). Reports in `agent-reports/report-2026-11-10-*-POST-ACCEPT-*.md`. The orchestrator corrected its own records (A1 to A4, N3, and its H1 misattribution in the staging plan and checklist).
   - `sbt check` after these fixes: exit 0, round 60 (`verification/round60-sbt-check-post-accept.txt`): 648 core, 682 entity-resolution (681 passed, 1 skipped; +2 for the new B1 tests), 292 Hadoop, 880 adversarial, 83 meta-build.
   - **Incident: 25 tracked test files deleted from the working tree.** During the B1 to B3 work, at about 17:23 local time, every file in `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/` except the one being edited (`Wo29ReviewSpec.scala`) was deleted from the working tree. The agent reported BLOCKED and did not restore them. The cause is unknown: the agent reports no deleting command in that window, the orchestrator's only concurrent command was a read-only wait loop, and five other Claude sessions were open on the repository, shown as idle. Nothing was lost; with the gate owner's approval the orchestrator restored exactly the 25 paths from `37bf476` (`git restore --source=HEAD --worktree --pathspec-from-file`), and they stayed present through the next full `sbt check`. The one edit lost with them (B2) was reapplied. **Open for the gate owner:** identify the cause before further work in this repository.
   - Decisions surfaced for the gate owner, not taken: whether `entityResolution.maxEvidencePerDecision` should be wired in and whether `config-v1` needs a version bump (group C review M2); whether an empty DBLP input directory should produce a successful empty run (L3); whether to make the name similarity symmetric (match-policy review, B3); three small wording errors in the signed gate that do not change its substance (review A, G1 to G4).
4. **`acceptance-checklist.md`** now records each item's real status: 12 MET, 3 PARTIAL, 1 NOT MET (the "exactly APPROVE" item, which the signed gate accepted with conditions instead).

## 8. Process notes

- Hub and spoke held: `hadoop-engineer`, `entity-resolution-engineer` and `test-engineer` were routed by the orchestrator and did not call each other. No agent approved its own work.
- No agent created or changed a label. The 83 suggestions were supplied as suggestions and the labeler decided them.
- Two guard blocks occurred and were reported rather than worked around: one on a heredoc whose document text contained a Terraform command name, one on a command that read the test marker's mtime with a shell redirect in it. A third was reported by `entity-resolution-engineer` on a probe whose text contained `.key`. All three were false positives on text matching, and all are consistent with the recorded "text matcher limit" gap in `docs/agents.md`.
- The working tree carries changes that predate this phase. The Phase 4 gate recorded a comparable situation as an accepted exception; anything the approver does not intend to accept should be excluded by path at staging.
