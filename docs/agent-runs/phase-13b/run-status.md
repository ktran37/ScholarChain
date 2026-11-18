# Phase 13b run status

Assembled by the orchestrator. Evidence only, no gate claim.

## Request (2026-11-17)

Part A (ER stratified re-split) was started from a brief relayed by the orchestrator session that prepared Phase 13b (`local_2dc2383c…`), on behalf of the human. Human decisions: 1-12 of `drafts/preparation.md` "Decisions proposed", accepted by the human in chat on 2026-11-17, verbatim: "accept all decisions, implement bedrock client". Part A is decisions 1-7. Binding condition: the professor's approval, recorded by the human in `human-gate-professor-approval-2026-11-17.md` (condition 3: stratified 60/40, about 113 held-out, 75 positive, 38 negative; held-out never used for calibration, thresholds or prompts; condition 4: label-correction audit trail).

Limits for Part A: $0 (no AWS, Anthropic or Voyage call); dry run only (no held-out metric until the human approves the split in `human-gate-er-split-v7.md`); no commit; the orchestrator writes no `human-gate*`, `ratification*` or `commit.txt`.

## Baseline (P13B-A0), 2026-11-17T20:54Z

| Item | Result |
|---|---|
| HEAD | `cd05e3f` on `main` ("phase-13 orchestrator: post-commit evidence (H4)"); tree clean except untracked `docs/agent-runs/phase-13b/` |
| `drafts/preparation.md` | sha256 `dfd9b3d95f656f21e6d2e4ba6c6cb123ac5bec7156b421d72309a76f685c39ab` |
| `human-gate-professor-approval-2026-11-17.md` | sha256 `28045152b69b9ba93aa4788d10b43bafa8f1e7ff4e745c0fbb5600dea4ec0291` |
| Queue `modules/entity-resolution/review-queue/review-queue.jsonl` | sha256 `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e` (matches the Phase 5 rule-2 README) |
| Labels `phase-05/verification/rule2-evaluation/combined-labels-283.csv` | sha256 `b02dc5e4cca0688aa16cd0fa0b190fe683acb61fd3f9e819d29e86fb24d21d16` (matches) |
| Rule-2 labels `rule2-labels-approved.csv` | sha256 `41c321917d6560a131c9838515002faac461e575f530cc04b525d5e97e87ec11` (matches) |
| Old split `split-manifest-283.json` (`/6`) | sha256 `b532ff17a589c692763022e9252147e1f8de7dfc99211ba91dcf16005e1cf58d` (matches) |
| Host | Java 17.0.20.1. MCP `aws-api` failed to connect (not needed: $0) |

Commands: `git rev-parse --short HEAD`; `shasum -a 256 <file>` per row.

## Steps

| Step | Owner | Status | Record |
|---|---|---|---|
| P13B-A0 baseline | orchestrator | DONE 2026-11-17T20:54Z | this file |
| P13B-A1 split /7 dry run, firewall, correction tooling, report format | entity-resolution-engineer | DONE (agent claim) 2026-11-17 | [work-orders/P13B-A1-entity-resolution-engineer.md](work-orders/P13B-A1-entity-resolution-engineer.md); report [agent-reports/p13b-a1-entity-resolution-engineer-report.md](agent-reports/p13b-a1-entity-resolution-engineer-report.md) |
| Dry-run re-run of record into `verification/` | orchestrator | DONE 2026-11-17T20:30Z local 15:30; byte-identical to the engineer's run | [verification/split-manifest-v7-dry-run.json](verification/split-manifest-v7-dry-run.json), [.md](verification/split-manifest-v7-dry-run.md), [log](verification/dry-run-of-record.log) |
| `sbt check` (P13B-A1 tree) | orchestrator | PASSED, exit 0, 1,118 s, 4,156 tests, 0 failed, 1 skipped | [verification/p13b-a1-sbt-check.txt](verification/p13b-a1-sbt-check.txt) (sha256 `6fa7014d…f854`) |
| code-reviewer round 1 | code-reviewer | REQUEST CHANGES (2 HIGH, 2 MEDIUM, 4 LOW); dry-run assignments judged sound | [reviews/round-01-p13b-a1-code-reviewer.md](reviews/round-01-p13b-a1-code-reviewer.md) |
| P13B-A1-REPAIR-01 findings 1-8 | entity-resolution-engineer | DONE (agent claim: all 8 FIXED; module 759 tests, 0 failed) | [work-orders/P13B-A1-REPAIR-01-entity-resolution-engineer.md](work-orders/P13B-A1-REPAIR-01-entity-resolution-engineer.md); report [agent-reports/p13b-a1-repair-01-entity-resolution-engineer-report.md](agent-reports/p13b-a1-repair-01-entity-resolution-engineer-report.md) |
| Dry-run byte re-check after repair | orchestrator | DONE: repair rerun json `2b2549bc…` and md `3641fa32…` equal the record; inputs unchanged | `shasum -a 256` (log entry below) |
| `sbt check` (repair tree) | orchestrator | FAILED, exit 1, 2,217 s: adversarial 14 failed of 1,243 (11 `ErpRound11BindingSpec` `key not found: CALIBRATION`; 3 Spark `sparkDriver` BindException in `beforeAll`) | [verification/p13b-a1-repair-01-sbt-check.txt](verification/p13b-a1-repair-01-sbt-check.txt) (sha256 `83c1c755…5ff8`) |
| code-reviewer round 2 | code-reviewer | APPROVE WITH CONDITIONS (A: green `sbt check`; B: human decides on `/6` HELD_OUT listings); all 8 round-1 findings VERIFIED FIXED | [reviews/round-02-p13b-a1-code-reviewer.md](reviews/round-02-p13b-a1-code-reviewer.md) |
| P13B-A1-TEST-01 adversarial spec update | test-engineer | DONE (agent claim: spec 84/84, `erpipeline` 623/623, no test deleted) | [work-orders/P13B-A1-TEST-01-test-engineer.md](work-orders/P13B-A1-TEST-01-test-engineer.md); report [agent-reports/p13b-a1-test-01-test-engineer-report.md](agent-reports/p13b-a1-test-01-test-engineer-report.md) |
| code-reviewer round 3 (TEST-01) | code-reviewer | APPROVE WITH CONDITIONS (A: green `sbt check`, met below; findings 1-3 LOW/INFO, non-blocking) | [reviews/round-03-p13b-a1-test-01-code-reviewer.md](reviews/round-03-p13b-a1-test-01-code-reviewer.md) |
| **`sbt check` of record** | orchestrator | **PASSED, exit 0, 1,171 s, 4,173 tests, 0 failed, 1 skipped; 0 `==> X` lines** | [verification/p13b-a1-test-01-sbt-check.txt](verification/p13b-a1-test-01-sbt-check.txt) (sha256 `e3b3bd3180ec98e5567eff56c363291e365b76d6a9ff8572d200f8dce694ef73`) |
| Split-gate draft for the human | orchestrator | DONE (draft only) | [drafts/split-v7-approval-proposal.md](drafts/split-v7-approval-proposal.md) |
| P13B-A2 approve the split (`human-gate-er-split-v7.md`) | human | DONE 2026-11-17 local 19:21 (record sha256 `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5`) | `human-gate-er-split-v7.md` |
| P13B-A3a module fixes (D-C (b), D-D) and module spec migration | entity-resolution-engineer | DONE | [work order](work-orders/P13B-A3a-entity-resolution-engineer.md), [report](agent-reports/p13b-a3a-entity-resolution-engineer-report.md), [review 4](reviews/round-04-p13b-a3a-code-reviewer.md) |
| P13B-A3b adversarial spec migration | test-engineer | DONE | [work order](work-orders/P13B-A3b-test-engineer.md), [report](agent-reports/p13b-a3b-test-engineer-report.md), [review 5a](reviews/round-05a-p13b-a3b-code-reviewer.md) |
| P13B-A3c no absolute path (H2), round 4 fixes | entity-resolution-engineer | DONE | [work order](work-orders/P13B-A3c-entity-resolution-engineer.md), [report](agent-reports/p13b-a3c-entity-resolution-engineer-report.md), [review 5b](reviews/round-05b-p13b-a3c-code-reviewer.md) |
| P13B-A3d adversarial follow-up | test-engineer | DONE | [work order](work-orders/P13B-A3d-test-engineer.md), [report](agent-reports/p13b-a3d-test-engineer-report.md) |
| P13B-A3e measure the code location, round 5b fixes | entity-resolution-engineer | DONE | [work order](work-orders/P13B-A3e-entity-resolution-engineer.md), [report](agent-reports/p13b-a3e-entity-resolution-engineer-report.md), [review 6](reviews/round-06-p13b-a3d-a3e-code-reviewer.md) |
| `sbt check` of record (final tree) | orchestrator | PASSED, exit 0, 4,216 tests, 0 failed | [verification/p13b-a3-sbt-check.txt](verification/p13b-a3-sbt-check.txt) |
| P13B-A3 freeze of split /7 | orchestrator | DONE 2026-11-18T04:45Z, Condition D (1)-(6) passed | [verification/split-manifest-v7.json](verification/split-manifest-v7.json), freeze logs, [freeze-checks.txt](verification/freeze-checks.txt), [SHA256SUMS.txt](verification/SHA256SUMS.txt) |
| Held-out evaluation | entity-resolution-engineer, orchestrator | DEFERRED by the human (H1): one run, for the final configuration fixed from CALIBRATION only, after Part B | |
| P13B-A4 final review | code-reviewer | APPROVE WITH CONDITIONS (A: evidence hygiene, done; B: human) | [reviews/round-07-p13b-a4-final-code-reviewer.md](reviews/round-07-p13b-a4-final-code-reviewer.md) |
| Part A gate and commit | human | WAITING | below |

## Log

- 2026-11-17T20:54Z: baseline recorded; work order P13B-A1 written and routed to entity-resolution-engineer.
- 2026-11-17 (local 15:2x): entity-resolution-engineer reported DONE; report saved verbatim. Module tests (agent run): 743 total, 0 failed, 1 skipped (pre-existing skip in QueueSplitSpec, to be confirmed by review). Host-rule deviation reported by the agent: one `cd … && sbt` command.
- 2026-11-17 local 15:30: orchestrator re-ran the dry run of record (command below; exit 0). Output bytes equal the engineer's run: `split-manifest-v7-dry-run.json` sha256 `2b2549bc38ed5193425f61d3b107245d7060dd6d5b8259662186288356b7a4fa`, `split-manifest-v7-dry-run.md` sha256 `3641fa32fe4c7ea01e2044c2359ed57d4ab6cb57402a67c3e01b593401a49482`, `manifestSha256` `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`. No metric computed.

  ```text
  sbt -batch "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli dry-run-split-v7 --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels docs/agent-runs/phase-05/verification/rule2-evaluation/combined-labels-283.csv --rule2-labels docs/agent-runs/phase-05/verification/rule2-evaluation/rule2-labels-approved.csv --out docs/agent-runs/phase-13b/verification/split-manifest-v7-dry-run.json"
  ```

- 2026-11-17 local 15:30-15:48: `sbt -batch check` (output captured to `verification/p13b-a1-sbt-check.txt`), exit 0, `[success] Total time: 1118 s`. Per-project totals: 933, 209, 47, 743 (entityResolution; 1 skipped, a pre-existing environment-conditional `assume` in QueueSplitSpec per the reviewer), 101, 145, 319, 299, 1267, 93 = 4,156 tests, 0 failed (4,105 at Phase 13 plus the 51 new ER tests).
- 2026-11-17 (in parallel with sbt): code-reviewer round 1, REQUEST CHANGES. Finding 1 HIGH: the approval-record check accepts any file named `human-gate-er-split-v7.md` anywhere (agents can write one outside `docs/agent-runs/`), and a FROZEN manifest can be forged. Finding 2 HIGH: `evaluate` with the old `/6` manifest still writes CALIBRATION sections and the threshold-sensitivity grid over `/6` CALIBRATION, which holds at least 91 of the 114 `/7` HELD_OUT pairs. Findings 3-4 MEDIUM (self-hashing manifests accepted by the calibration firewall; correction provenance trusted, not replayed); 5-8 LOW. The reviewer states that no finding changes the dry-run assignments.
- 2026-11-17T21:50Z: P13B-A1-REPAIR-01 routed to entity-resolution-engineer (all eight findings; the dry-run JSON must stay byte-identical). RISK 1 is not routed: it is the human's decision.
- 2026-11-17 (local ~16:25): REPAIR-01 reported DONE; report saved verbatim. Notable: `freeze-split-v7` now accepts only `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` (no symlink, no hard link) and only if its text contains the full dry-run `manifestSha256` `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`; `/6` evaluate and candidate-recall now emit HELD_OUT history only (tool versions `er-evaluation/6`, `er-candidate-recall/6`); exact overlap measured on assignments only: 92 of the 114 `/7` HELD_OUT pairs are `/6` CALIBRATION, 22 are `/6` HELD_OUT. Orchestrator check: `shasum -a 256` of the repair's dry-run rerun (`modules/entity-resolution/target/p13b-repair-dry-run/`) and of the record give json `2b2549bc…b7a4fa` and md `3641fa32…49482` for both; queue `33532e28…`, labels `b02dc5e4…`, `/6` split `b532ff17…` unchanged. `sbt check` and code-reviewer round 2 started in parallel.
- 2026-11-17 local 16:24-17:01: `sbt -batch check` FAILED, exit 1 (`[error] Total time: 2217 s`). Per-project totals before the failure: 933, 759 (entityResolution, 1 skipped), 319, 47, 101, 299, 209, 145 passed; `adversarial` `Failed: Total 1243, Failed 14`. Causes: (1) 11 tests in `ErpRound11BindingSpec` throw `NoSuchElementException: key not found: CALIBRATION`, because REPAIR-01 finding 2 removed the CALIBRATION section from `/6` evaluate output and this `tests/**` spec still reads it (owner test-engineer); (2) `P11GraphSpec`, `SparkIdentityAdversarialSpec`, `P7LoaderContentionSpec` failed in `beforeAll` with `sparkDriver` BindException (host network, known pitfall; rerun). Nothing outside `modules/entity-resolution/**` and `docs/agent-runs/phase-13b/` is modified (`git status`).
- 2026-11-17: code-reviewer round 2, APPROVE WITH CONDITIONS; saved verbatim. Recommended before P13B-A3: finding 2 (anchor the approval root; LOW), finding 3 (fixed "APPROVED … manifestSha256:" line; LOW), finding 5 (test gaps; LOW). Human decisions: finding 1 (`/6` HELD_OUT per-pair listings include 22 `/7` HELD_OUT pairs) and finding 4 (where human-written correction logs live).
- 2026-11-17: the human said "Try again" in chat. Because 11 of the 14 failures come from a stale `tests/**` expectation, a plain rerun would fail again; P13B-A1-TEST-01 routed to test-engineer first, then the full `sbt check` is rerun.
- 2026-11-17 local ~18:30: TEST-01 reported DONE (one file, `ErpRound11BindingSpec.scala`, +144 / -15; 83 → 84 tests); report saved verbatim. Full `sbt check` rerun started, and code-reviewer round 3 on the test change in parallel (read-only).
- 2026-11-17 local ~18:40: code-reviewer round 3, APPROVE WITH CONDITIONS (condition A: green `sbt check`); saved verbatim. Non-blocking: the report-text absence check may test nothing if the fixture has no CALIBRATION errors (predictions check does test); `HeldOutRowsPin = 20` is a self-derived regression pin; misleading refusal wording in the module.
- 2026-11-17 local 18:34-18:53 (2026-11-18T00:54Z): `sbt -batch check` PASSED, exit 0, `[success] Total time: 1171 s`. Per-project totals: 933, 47, 759 (entityResolution, 1 skipped), 209, 145, 319, 101, 299, 1268 (adversarial), 93 = 4,173 tests, 0 failed (4,156 at P13B-A1 + 16 module + 1 adversarial). `grep -c '==> X'` = 0. `Test run org.scholarchain.adversarial.erpipeline.ErpRound11BindingSpec finished: 0 failed, 0 ignored, 84 total`. The three Spark specs that hit BindException in the previous run passed. Dry-run of record unchanged (`2b2549bc…`, `3641fa32…`). `git status`: changes only under `modules/entity-resolution/**`, `tests/adversarial/.../ErpRound11BindingSpec.scala` and `docs/agent-runs/phase-13b/`. Nothing committed.
- 2026-11-18T00:54Z: Part A step P13B-A1 complete. Waiting on the human (below). No held-out metric has been computed; no split is frozen.

## Waiting for the human

### Question (P13B-A3 / Part A gate, 2026-11-18): accept Part A?

**State:** split `/7` is FROZEN (`verification/split-manifest-v7.json`, sha256 `5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb`), assignments identical to the dry run you approved; `sbt check` of record green (4,216 tests, 0 failed); code-reviewer rounds 1-6 and the final P13B-A4 review approve with conditions, all orchestrator conditions met. No held-out metric has been computed (H1). Nothing is committed.

**Do not edit `human-gate-er-split-v7.md` any more** (P13B-A4 finding 4): the freeze pins its sha256 (`439596a8…aad5`), so any change, including deleting its leftover "How to make this your record" section, makes `check-split-v7` refuse the frozen manifest. The professor-approval record is not pinned and can still be cleaned up.

Decisions for the Part A gate (P13B-A4 condition B):

| # | Decision | Options | Orchestrator recommendation |
|---|---|---|---|
| G1 | P13B-A4 finding 1: the held-out report has cells per task only, so it cannot separate the 24 rule-2 hard negatives from the 6 other identity negatives, and it does not print your D-B (a) caveat | (a) entity-resolution-engineer adds per-source cells and the fixed caveat (report `/3`) before the one held-out run; (b) per-task cells plus the caveat in the final write-up are enough | (a), as part of the pre-evaluation work after Part B |
| G2 | Accept the consolidated residual risks 1-14 in `reviews/round-07-p13b-a4-final-code-reviewer.md` (incl. the shadow-root residual and the A3b sandbox-disabled sbt runs) | accept / reject item n | accept |
| G3 | Absolute local paths (with the account name) in the committed sbt and freeze logs (P13B-A4 finding 5; HEAD already has the same pattern) | accept / redact before commit (changes the recorded hashes) | accept |
| G4 | Part A commit: one commit by path (`modules/entity-resolution/**`, the four `tests/adversarial/.../erpipeline/` files, `docs/agent-runs/phase-13b/**`), Part B library-record drafts included as drafts | commit now / wait | commit after you sign the Part A gate record |

The Part A gate record is yours to write (`docs/agent-runs/phase-13b/human-gate-part-a.md` or similar; agents cannot write `human-gate*`). The orchestrator can draft a ticked proposal under `drafts/` on request.

### Question (P13B-A2, answered 2026-11-17 by the record): approve split `/7` or not?

**Do you approve the dry-run split `entity-work-grouped-split/7` (seed `scholarchain-er-split-seed/v2`, dry-run `manifestSha256` `aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`; CALIBRATION 169, HELD_OUT 114 = 75 positive + 39 negative, every stratum on target; 15 shared keys; leak-free held-out 77, with 0 of the 24 held-out identity hard negatives leak-free) as the frozen calibration/held-out split?**

- If yes: copy the draft to your record and edit it (the guard blocks agents from that name):

  ```bash
  cp docs/agent-runs/phase-13b/drafts/split-v7-approval-proposal.md docs/agent-runs/phase-13b/human-gate-er-split-v7.md
  ```

  The record must stay at exactly that path (regular file, no link) and keep the line `APPROVED dry-run manifestSha256: aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872`, or `freeze-split-v7` refuses.
- If no: say what to change (most likely D-B (b): a new algorithm version that keeps homonym name clusters together so some hard negatives are leak-free, and a new dry run).

Decisions that go with it (in the draft, with the orchestrator's recommendations marked):

| # | Decision | Options | Recommendation |
|---|---|---|---|
| D-B | Leak-free hard negatives (round 1 RISK 1) | (a) accept with caveat; (b) new algorithm and dry run; (c) accept and drop shared-key pairs from calibration | (a) |
| D-C | Old `/6` HELD_OUT listings: 22 of the 23 `/6` HELD_OUT pairs are `/7` HELD_OUT (round 2 finding 1) | (a) history, by rule; (b) refuse pre-`/7` manifests; (c) withhold per-pair listings | (b) |
| D-D | Fix review LOW items before freeze: round 2 findings 2 (anchor the approval root), 3 (require the fixed APPROVED line), 5 (test gaps); round 3 findings 1-2 (test-engineer, advisory) | yes / no | yes |
| D-E | Where human-written label-correction logs live (round 2 finding 4) | decide now / decide when first needed | when first needed |

After your record exists: P13B-A3 (entity-resolution-engineer) does the D-C and D-D fixes if chosen, freezes the split with `freeze-split-v7`, and runs the held-out evaluation with `evaluate-held-out` (all held-out and leak-free subset; precision, recall, F1, confusion matrix, Wilson intervals, limitations), then P13B-A4 review, the Part A gate and the commit.

### P13B-A2 result (2026-11-17 local 19:21)

The human created `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` (copied from `drafts/split-v7-approval-proposal.md` after editing it; at the time of the copy both files had sha256 `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5`, 5,071 bytes, a regular file). Orchestrator read-only check (`ls -l`, `shasum -a 256`, `grep`): "Approved by" and "Date" filled; the line `APPROVED dry-run manifestSha256: aa49b8fdae929d5966294fba25bcd2ca08ed7ed32512c71691d791e1efa19872` present; ticked: D-A approve, D-B (a), D-C (b), D-D yes, D-E decide later. The draft's "How to make this your record" section is still at the end of the record (harmless for the freeze check; the human may delete it, which changes the record's sha256 before the freeze records it). Not yet done: the D-C (b) and D-D fixes, the freeze, and the held-out evaluation (P13B-A3).

### P13B-A3 (started 2026-11-17, "Start P13B-A3")

- Record re-checked before routing: sha256 `439596a8…aad5` unchanged; the "How to make this your record" section is still in it. `freeze-split-v7` records the record's sha256, so any later edit to the record makes `check-split-v7` refuse the frozen manifest; edit it (if at all) before the freeze.
- Impact found before routing D-C (b): about 140 call sites of the old `/6` `evaluate` / `candidate-recall` path in 16 spec files (13 module, 3 adversarial; `grep -cE '"evaluate"|EvaluateCli\.run|"candidate-recall"|evalCli\('`). Asked the human; answer (question card, 2026-11-17): "Keep (b) (Recommended)".
- Order: P13B-A3a entity-resolution-engineer (D-C (b), round 2 findings 2, 3, 5, round 3 finding 3, module spec migration) → P13B-A3b test-engineer (adversarial spec migration, round 3 findings 1-2) → `sbt check` + code-reviewer → orchestrator freezes with `freeze-split-v7` → resolver run + `evaluate-held-out` of record → review → Part A gate.
- P13B-A3a routed: [work-orders/P13B-A3a-entity-resolution-engineer.md](work-orders/P13B-A3a-entity-resolution-engineer.md).
- P13B-A3a reported DONE (all 6 fixes; module 773 tests, 0 failed, 1 skipped): [agent-reports/p13b-a3a-entity-resolution-engineer-report.md](agent-reports/p13b-a3a-entity-resolution-engineer-report.md). `evaluate` and `candidate-recall` are refusing stubs for every call; `/7` is evaluated only by `evaluate-held-out`; the approval root is anchored to the code location and the repo markers; the exact approval line is required. Orchestrator check (`shasum -a 256`, `grep -cE '^APPROVED dry-run manifestSha256: [0-9a-f]{64}[[:space:]]*$'`): record `439596a8…aad5` unchanged, exactly 1 approval line; the A3a dry-run rerun is byte-identical (`2b2549bc…`, `3641fa32…`); changes only under `modules/entity-resolution/**`, `tests/.../ErpRound11BindingSpec.scala` (TEST-01) and `docs/agent-runs/phase-13b/`. Implementer RISK 5: the frozen manifest and held-out report would record the absolute local repository path (contains the username); sent to review.
- P13B-A3b routed to test-engineer ([work-orders/P13B-A3b-test-engineer.md](work-orders/P13B-A3b-test-engineer.md)) and code-reviewer round 4 on A3a started, in parallel (the reviewer is read-only and runs no sbt).
- code-reviewer round 4 on A3a: APPROVE WITH CONDITIONS ([reviews/round-04-p13b-a3a-code-reviewer.md](reviews/round-04-p13b-a3a-code-reviewer.md)). No defect lets a retired command compute or write; conditions: green `sbt check` (A), human decisions on findings 1, 6, 7 (B, C), freeze-output checks before any evaluation (D). Optional: findings 2 (anchor shadowing), 3, 4, 8, 9.
- **Human decisions 2026-11-17 (question card, verbatim choices):**
  - H1, round 4 finding 1, when the held-out evaluation runs: "Freeze now, evaluate once later (Recommended)". Part A freezes and verifies the split only; `evaluate-held-out` runs once, for the final configuration fixed from CALIBRATION only (after Part B). This changes the P13B-A3 plan in `drafts/preparation.md` ("freeze; held-out evaluation") as the human chose.
  - H2, round 4 finding 6 (implementer RISK 5): "Record relative location (Recommended)". Before the freeze, the frozen manifest and held-out report record the code location relative to the root instead of the absolute path (also narrows finding 2).
  - H3, round 4 finding 7: "Gitignored, commit manifest only (Recommended)". When the resolver runs for the held-out evaluation, its run goes under `modules/entity-resolution/target/`; only its `manifest.json` and sha256 values are committed.
- P13B-A3b reported DONE: `erpipeline` 636 tests, 0 failed (ReviewTools 88, Round11Binding 85, Round15Evaluation 94); new `ErpV7Kit.scala`; only `tests/**` changed; report [agent-reports/p13b-a3b-test-engineer-report.md](agent-reports/p13b-a3b-test-engineer-report.md). test-engineer ran its sbt calls with the sandbox disabled after a sandboxed run hung (forked test JVM could not connect); one such call waited about 27 minutes on a permission prompt for the human.
- P13B-A3c routed to entity-resolution-engineer: [work-orders/P13B-A3c-entity-resolution-engineer.md](work-orders/P13B-A3c-entity-resolution-engineer.md) (H2 plus round 4 findings 3, 4, 8, 9 and A3b RISKS 4, 6).
- code-reviewer round 5a on A3b: APPROVE WITH CONDITIONS ([reviews/round-05a-p13b-a3b-code-reviewer.md](reviews/round-05a-p13b-a3b-code-reviewer.md)); follow-ups 1-2 (the `repositoryRoot` read; the batch-mismatch case) go to test-engineer after A3c. Finding 8: test-engineer's sandbox-disabled sbt runs were not authorized by the work order; the human is asked to accept or not at the Part A gate.
- P13B-A3c reported DONE (all 6 FIXED; module 783 tests, 0 failed, 1 skipped): [agent-reports/p13b-a3c-entity-resolution-engineer-report.md](agent-reports/p13b-a3c-entity-resolution-engineer-report.md). No absolute path in the freeze record or held-out report (`codeLocationRelativeToRoot` instead); a shadow root is refused. **Consequence:** every `/7` root-checking command must run as `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain …"` (plain `runMain` runs a jar copy under `target/bg-jobs/`, which the new rule refuses). Orchestrator check: the A3c dry-run rerun is byte-identical (`2b2549bc…`, `3641fa32…`). Two adversarial assertions now fail (7 tests), as reported.
- P13B-A3d routed to test-engineer ([work-orders/P13B-A3d-test-engineer.md](work-orders/P13B-A3d-test-engineer.md)); code-reviewer round 5b on A3c started in parallel.
- code-reviewer round 5b on A3c: APPROVE WITH CONDITIONS ([reviews/round-05b-p13b-a3c-code-reviewer.md](reviews/round-05b-p13b-a3c-code-reviewer.md)). Blocking before the freeze: the expected code location (`…/classes`) was never measured and is probably the module jar under `runMain`; measure it first and compare freeze line 4 with the measurement. Residual (human to accept): the prefix rule refuses the simple shadow root but not a constructed one with a relocated target; protection then rests on `approvalRecordSha256` and on `check-split-v7` from the real root.
- P13B-A3d reported DONE: `erpipeline` 639 tests, 0 failed, sandboxed, no hang; only `tests/**` changed; report [agent-reports/p13b-a3d-test-engineer-report.md](agent-reports/p13b-a3d-test-engineer-report.md).
- P13B-A3e routed to entity-resolution-engineer ([work-orders/P13B-A3e-entity-resolution-engineer.md](work-orders/P13B-A3e-entity-resolution-engineer.md)): print and measure the code location on the dry-run check, correct docs, round 5b findings 2, 4, 5.
- P13B-A3e reported DONE (4 FIXED; module 786 tests, 0 failed, 1 skipped; adversarial `erpipeline` 639/0 on this code): [agent-reports/p13b-a3e-entity-resolution-engineer-report.md](agent-reports/p13b-a3e-entity-resolution-engineer-report.md). **Measured pre-freeze** (agent run, `check-split-v7` on the dry run of record with the real record, exit 0): the freeze will record anchor `production` and `codeLocationRelativeToRoot` `modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar` (not `classes`). Dry run still byte-identical.
- Full `sbt check` (A3 tree) started in the background (`verification/p13b-a3-sbt-check.txt`); code-reviewer round 6 on A3d + A3e started in parallel.
- **Condition D (rewritten per round 5b conditions 1 and 3), checked by the orchestrator at the freeze:** (1) immediately before the freeze, the orchestrator re-runs the pre-freeze `check-split-v7` measurement itself and its last line equals `code location modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar relative to the repository root (anchor: production)`; (2) freeze line 3 names record sha256 `439596a8…aad5`, dry-run file sha256 `2b2549bc…`, approved `aa49b8fd…`; (3) freeze line 4 equals the measured line; (4) the frozen manifest's `freeze.approvalRecordSha256` is `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5` and `freeze.codeLocationRelativeToRoot` equals the measured value; (5) the post-freeze `check-split-v7 --approval-record` from the real root exits 0 and its result line equals verbatim `split verified: entity-work-grouped-split/7 status FROZEN; listed shared keys equal the recomputed keys; no refused leak; approval record docs/agent-runs/phase-13b/human-gate-er-split-v7.md verified (path, sha256 439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5, approval line for the dry-run manifestSha256, root anchored production, code location modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar relative to the root; frozen with code location modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar)` (round 6 finding 1); (6) every command line and its full output are captured in `verification/` with sha256 values. Preconditions (round 6 finding 1): no measurement or freeze while any other sbt runs; `pwd` captured and equal to the repository root; the command lines exactly as in the A3e report (one `set ThisBuild / bgCopyClasspath := false`, nothing else); record, dry-run json, queue, labels and rule-2 labels re-hashed first. No `evaluate-held-out` runs in Part A (H1).
- code-reviewer round 6 on A3d + A3e: APPROVE WITH CONDITIONS ([reviews/round-06-p13b-a3d-a3e-code-reviewer.md](reviews/round-06-p13b-a3d-a3e-code-reviewer.md)); every round-5a/5b fix verified, no test weakened; condition B (tighten D(5)) applied above; condition C for the human at the gate (shadow-root residual; A3b sandbox-disabled runs). Info for the later held-out run (finding 7): run directories are not hash-checked, so run integrity then rests on the run directory not being edited.
- **`sbt check` of record (A3 tree), 2026-11-17 local 22:20-22:44:** `sbt -batch check`, exit 0, `[success] Total time: 1470 s`. Per-project totals: 933, 47, 786 (entityResolution, 1 skipped), 319, 209, 101, 145, 299, 1284 (adversarial), 93 = **4,216 tests, 0 failed**; `grep -c '==> X'` = 0. [verification/p13b-a3-sbt-check.txt](verification/p13b-a3-sbt-check.txt), sha256 `fbf540c918bed3bab3bd31ea8fb603f12a12c5cc2786ac3ddea1d787f9f7c2e7`. It started after the last source edit (round 6).
- **Freeze of record (P13B-A3, orchestrator), 2026-11-18T04:45Z, all Condition D checks passed:**
  - Preconditions: no java process (`pgrep` exit 1); `pwd` = `git rev-parse --show-toplevel` = the repository root; record `439596a8…aad5`, dry-run json `2b2549bc…`, md `3641fa32…`, queue `33532e28…`, labels `b02dc5e4…`, rule-2 labels `41c32191…` unchanged.
  - D(1) pre-measure (`check-split-v7` on the dry run with the record), exit 0, last line `code location modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar relative to the repository root (anchor: production)`: [verification/freeze-step0-premeasure.log](verification/freeze-step0-premeasure.log) (`7c33d906…f5`).
  - Freeze (`freeze-split-v7`), exit 0: `status FROZEN: wrote docs/agent-runs/phase-13b/verification/split-manifest-v7.json`; `sha256 5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb  split-manifest-v7.json`; line 3 names record `439596a8…aad5`, dry-run file `2b2549bc…`, approved `aa49b8fd…` (D(2)); line 4 equals the D(1) line (D(3)): [verification/freeze-step1-freeze.log](verification/freeze-step1-freeze.log) (`32dc1bbd…dd`).
  - D(4) (`jq`): `status FROZEN`, `freeze.approvalRecordSha256` `439596a8…aad5`, `freeze.codeLocationRelativeToRoot` the measured jar path, anchor `production`, no `repositoryRoot` key anywhere, no `/Users/` string in the file. Frozen `.assignments` canonical hash equals the dry run's (`60ce79a8…26cf4`, `jq -cS '.assignments' | shasum -a 256`): CALIBRATION 169, HELD_OUT 114, unchanged from what the human approved.
  - D(5) post-freeze `check-split-v7 --approval-record` from the real root, exit 0, result line equal verbatim to the expected line (`grep -xF`): [verification/freeze-step2-check.log](verification/freeze-step2-check.log) (`1761e40a…29`).
  - Frozen manifest: [verification/split-manifest-v7.json](verification/split-manifest-v7.json), sha256 `5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb`.
  - No `evaluate-held-out`, no resolver run, no metric (H1).
- P13B-A4 (final code-reviewer pass over the freeze evidence and Part A as a whole) started.
- P13B-A4 final review: APPROVE WITH CONDITIONS; saved verbatim. Condition A (orchestrator) done 2026-11-18T04:57Z: full sha256 values of every evidence file and input are in [verification/SHA256SUMS.txt](verification/SHA256SUMS.txt) (written with `shasum -a 256 … > SHA256SUMS.txt`); the D(4) `jq` outputs, the assignment hashes (`60ce79a801bf551df3217ab93d9b0c0d99f363fd50ba93d41e6c7389a2526cf4` for both dry run and frozen) and the exact freeze command lines are captured in [verification/freeze-checks.txt](verification/freeze-checks.txt) (re-captured after the freeze with the same read-only commands); the Steps table above is current. The precondition outputs (`pgrep` exit 1, `pwd` = `git rev-parse --show-toplevel`, input hashes) were not saved to a file at 04:45Z; they are quoted in the "Freeze of record" entry, and the input hashes are re-recorded in `SHA256SUMS.txt`.
- (Superseded planning line kept for history:) after A3b, P13B-A3c (entity-resolution-engineer: H2 plus round 4 findings 3, 4, 8, 9), then `sbt check`, code-reviewer round 5 (A3b + A3c), then the freeze (steps 1-2 only, with condition D checks).

### Other items for the human

- Your `human-gate-professor-approval-2026-11-17.md` still contains its own "How to make this your record" section (lines 53-61), which its instructions say to delete (round 1 review, MANUAL ACTION). Agents cannot edit that file.
- Nothing is committed. Part A commits after the Part A gate (decision 1).

## Dry-run result (split /7, DRY_RUN, not frozen)

| Stratum | Total | Target | Achieved | Leak-free held-out |
|---|---:|---:|---:|---:|
| Identity MATCH | 159 | 64 | 64 | 56 |
| Identity NON_MATCH, 200-batch | 14 | 6 | 6 | 1 |
| Identity NON_MATCH, rule-2 hard negative | 59 | 24 | 24 | **0** |
| Work MATCH (27 + 1 rule-2) | 28 | 11 | 11 | 11 |
| Work NON_MATCH, rule-2 hard negative | 23 | 9 | 9 | 9 |
| **All** | 283 | 114 | **114 (75 positive, 39 negative)** | 77 |

CALIBRATION 169, HELD_OUT 114. The 184-pair component (`name:andrzej j strojwas`) is divided 143 / 41; the other 19 components stay whole. 15 group keys are shared between the splits (7 entity, all `name:… liu …` plus one ORCID; 8 work DOIs), listed with pair counts in the report. The search is a seeded annealing heuristic (8 restarts, best 15 shared keys, range 15-21), not a proven optimum.
