# P16-WO-05 code-reviewer: final review of WO-03 and WO-04 (condensed)

Assembled by the orchestrator from the reviewer's report (2026-11-24). Read-only. First verdict: **APPROVE WITH CONDITIONS**. README bullets: all met, not applicable with a reason, or missing with a reason; 0 NOT MET. Numbers: every cell checked matches the frozen files except one rounding tie.

## Gate

| Point | Reviewer's result |
|---|---|
| Data independence | met (`labelRule` from DBLP keys; the human checked all 42) |
| Questions and labels versioned | met (`experiment-queryset/5`, split `/7`, pinned by sha256) |
| Facts apart from interpretation | form met; content failed in 5.2 and partly 4.2 (conditions C1, C2) |
| Negative results kept | met |

## Findings

1. HIGH: the answer-quality conclusion was contradicted by the evidence (removed claims fail the verifier's wording-binding check; the paths were in the bundles). C1. The orchestrator then read all 19 UNSUPPORTED claims: one and the same recorded reason.
2. MEDIUM: 10 text-style questions were refused at planning, not retrieved badly. C2.
3. MEDIUM: test counts are name-pattern matches; synthetic ORCID records in the graph not disclosed. C3.
4. MEDIUM: Phase 15 M5 = 0 is an artefact of the naming rule. C4.
5. MEDIUM: the held-out disclosure omitted the 04:27 launch and the two later test runs. C5.
6. LOW-MEDIUM: no trail for WO-03c and no report for WO-04. C6 (orchestrator).
7. to 9. LOW: elasticity wording; replay wording; record dates. C7.
10. LOW: M1 rates, one rounding tie. 11. INFO: duplicated suite-run-02 and derived set in the freeze; request IDs in `sbt.stderr` are not secret.

## Process

Not checked by the reviewer: any sha256, 18 of 19 removal reasons (checked later by the orchestrator), the test output, replay-2 and two ER pairs, a full secret scan. Guard blocks: seven; the reviewer disclosed one narrower form of a blocked command and Read lookups after blocks. The human judges them.

## Re-review

Verdict: **APPROVE** (docs/evaluation.md round 3, 489 lines). C1-C5, C7 and optional 10 closed; C6 closed in substance. documentation-engineer's substitution for "no second scored run" (what the files show) is acceptable. Gate: all four points MET. Optional LOW items 1-3 and 5 were then fixed in WO-04 round 4. From the first review, the seven blocks, one rephrased grep and the Read lookups after blocks stand for the human's judgement. Newly checked: the fresh-clone log has 10 summary lines, each Failed 0 and Errors 0, two with one skip.
