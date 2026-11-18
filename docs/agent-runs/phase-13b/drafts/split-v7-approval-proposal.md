# Split approval: ER split entity-work-grouped-split/7 (DRY RUN)

Approved by: Kim Ngan Tran   Date: 2026-11-17

APPROVED dry-run manifestSha256: aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872

(`freeze-split-v7` refuses unless this record is at exactly `docs/agent-runs/phase-13b/human-gate-er-split-v7.md`, is a regular file, not a link, and its text contains this hash. Keep the line above as written.)

## What I reviewed

- Dry-run manifest `docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json`, sha256 `2b2549bc38ed5193425f61d3b107245d7060dd6d5b8259662186288356b7a4fa`
- Dry-run report `docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.md`, sha256 `3641fa32fe4c7ea01e2044c2359ed57d4ab6cb57402a67c3e01b593401a49482`
- Inputs: queue `33532e28…6bc2e`, labels `combined-labels-283.csv` `b02dc5e4…d21d16`, rule-2 labels `41c32191…7ec11`
- Reviews: `reviews/round-01-p13b-a1-code-reviewer.md` (REQUEST CHANGES; all 8 findings fixed in REPAIR-01), `reviews/round-02-p13b-a1-code-reviewer.md` (APPROVE WITH CONDITIONS; all 8 round-1 findings verified fixed), `reviews/round-03-p13b-a1-test-01-code-reviewer.md` (APPROVE WITH CONDITIONS, test change)
- `sbt check` of record: `verification/p13b-a1-test-01-sbt-check.txt` (sha256 `e3b3bd3180ec98e5567eff56c363291e365b76d6a9ff8572d200f8dce694ef73`): exit 0, 4,173 tests, 0 failed, 1 skipped
- Status page: `run-status.md`, section "Waiting for the human"

## The split (from the dry-run report)

- Seed `scholarchain-er-split-seed/v2`; algorithm `stratified-divided-component-anneal/1`; strata task × label × source; target round-half-up(40 % of n).
- 283 labels: CALIBRATION 169, HELD_OUT 114 (75 positive, 39 negative); every stratum on target (64 / 6 / 24 / 11 / 9).
- The 184-pair component is divided 143 / 41; the other 19 components stay whole.
- 15 group keys are on both sides (7 entity, 8 work), listed in the report. Leak-free HELD_OUT subset: 77 of 114 (identity 57, work 20), with **0 of the 24 identity hard negatives** and 1 of 6 other identity negatives leak-free.

## Decisions

- [x] **D-A. Approve the split** as the frozen calibration/held-out split for Phase 13b and later. (If not ticked: not approved; say what to change.)
- **D-B. Leak-free hard negatives (round 1 RISK 1)**, choose one:
  - [x] (a) Accept. Hard-negative and other negative results are reported on all held-out pairs, with the caveat that every held-out identity hard negative shares a name or work key with calibration pairs; the leak-free subset measures matches only. *(orchestrator recommendation: meets professor condition 3 as written, no further work)*
  - [ ] (b) Not yet: ask for a new algorithm version that keeps whole homonym name clusters together for rule-2 negatives (or sets a minimum leak-free count per stratum), and a new dry run. This split is then not approved.
  - [ ] (c) Accept, and also exclude every CALIBRATION pair that carries a shared key from calibration and prompt inputs (up to 145 pairs with overlaps; cost not measured).
- **D-C. Old `/6` split HELD_OUT listings (round 2 finding 1; 22 of the 23 `/6` HELD_OUT pairs are `/7` HELD_OUT)**, choose one:
  - [ ] (a) Keep as history, with the rule that `evaluate` / `candidate-recall` on `/5`-`/6` manifests are run only to reproduce the recorded Phase 5 run.
  - [x] (b) Make both commands refuse pre-`/7` manifests outright (Phase 5 results stay in the committed reports). *(orchestrator recommendation: mechanical, not a prose rule)*
  - [ ] (c) Keep the HELD_OUT numbers but withhold per-pair listings and scores.
- [x] **D-D. Before freezing (P13B-A3), fix the recommended review items**: round 2 finding 2 (anchor the approval root), finding 3 (require the fixed `APPROVED dry-run manifestSha256:` line), finding 5 (test gaps), round 3 findings 1-2 (test-engineer: positive control for the report-text absence check, a module-independent check for the HELD_OUT row pin), and D-C (b). *(orchestrator recommendation: yes; $0, module-local)*
- **D-E. Label-correction logs (round 2 finding 4)**: [x] decide later, when a correction is first needed (no correction is planned now). *(orchestrator recommendation)*

## Limits I accept

- The search is a heuristic (best 15 shared keys over 8 restarts; not a proven optimum).
- The held-out independence rule for corrections is a text rule; I am the authority on independence.
- The firewall covers this module's commands only; resolver run directories hold scores for every pair, and a manual join is prevented only by routing discipline.
- No held-out metric was computed in P13B-A1. Held-out evaluation runs only after the freeze, through `evaluate-held-out`.

---

How to make this your record (agents cannot write `human-gate*` names):

```bash
cp docs/agent-runs/phase-13b/drafts/split-v7-approval-proposal.md docs/agent-runs/phase-13b/human-gate-er-split-v7.md
```

Then open it, tick your choices, fill in name and date, delete the HTML comment and this last section, and save. Keep the `APPROVED dry-run manifestSha256:` line unchanged.
