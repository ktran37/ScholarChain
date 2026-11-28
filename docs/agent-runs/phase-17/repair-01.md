# Phase 17 repair 01: documents after the final review (2026-11-24)

Assembled by the orchestrator from `run-status.md`, the agent reports and the reviews. No code changed.

| # | Defect (evidence) | Owner | Fix | Review |
|---|---|---|---|---|
| 1 | README overstated authorship; dataset linkage, ER coverage and the missing AWS ranking were overclaimed or left out (review A findings 1, 2, 4, 5) | documentation-engineer (P17-WO-06b, -05b) | Statements rewritten with denominators and the negative results up front | A round 2 |
| 2 | Unmet human condition: Phase 13b Part A G1 (a), per-source held-out cells, never implemented and not disclosed (A finding 3) | documentation-engineer | Disclosed in README, final report and `docs/evaluation.md` (dated note); no rerun of the held-out set; left to the human gate | A round 2 |
| 3 | README commands not replayed as printed (A finding 6) | test-engineer (P17-WO-09a, P17-WO-09), documentation-engineer (P17-WO-06c, -05c) | Clone replays; five lines that differed as printed corrected; final run at `b84f7ba` | P17-WO-12 |
| 4 | Cause of the B4 failure worded as proven; unsupported lesson; uncited local results; smaller contradictions (A findings 7 to 13, B findings 2 to 5) | documentation-engineer (P17-WO-01c, -03c, -03d, -05b, -06b) | Corrected or labelled | A round 3, B round 2 |
| 5 | The restored Phase 01 report changed the agent's own FILES CREATED list (B finding 1) | orchestrator | Line restored; added lines marked as an orchestrator addendum | B round 2 |
| 6 | No enrichment record joins a DBLP work in the A and B runs (A round 2, R2-1 HIGH; confirmed by `verification/doi_overlap.py`) | documentation-engineer (P17-WO-06d, -05d) | Stated as 0 shared DOIs; linkage claimed only for the committed sample, locally | A round 3 |
| 7 | False sentences about dry-run scripts and signed records (R2-2, R2-3); local ranking without a caveat (R2-4) | documentation-engineer (P17-WO-05d, -06d) | Corrected | A round 3 |
| 8 | Final `sbt clean check`, attempt 1, FAILED on one timeout while the machine slept | none: no defect proven | Not repaired. Attempt 2 passed at the same commit; both are reported. `spark-engineer` may raise the test's limit later | P17-WO-12 |
| 9 | Release manifest with abbreviated digests and no final test counts | deploy-engineer (P17-WO-10b) | Full digests from the local deployment records; `tests.final` with both attempts | P17-WO-12 |

Process repairs: P17-WO-04 was rerun in a fresh context after the orchestrator issued it without its files (BLOCKED-ON EVIDENCE); the first P17-WO-09 agent ended on a connection error and a fresh agent ran its last steps.
