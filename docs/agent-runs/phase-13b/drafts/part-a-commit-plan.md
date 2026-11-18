# Phase 13b Part A commit plan (orchestrator draft)

Run only after the human writes and signs `docs/agent-runs/phase-13b/human-gate-part-a.md` and says "Commit now". One commit, staged BY PATH (never `git add -A` or `git add .`). README "Git logistics": one phase per commit (Part A and Part B are separate commits under Phase 13b decision 1); the message names the phase and the owning agents; nothing under `target/`, no secrets, no `.env`.

## Paths to stage (orchestrator count 2026-11-18: 77 paths plus the human's gate record)

Tracked, modified:
- `modules/entity-resolution/README.md` (entity-resolution-engineer)
- `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/`: `Bindings.scala`, `CandidateRecallTool.scala`, `EvaluateCli.scala`, `Evaluation.scala`, `ReviewCli.scala`, `Split.scala` (entity-resolution-engineer)
- `modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/`: `CandidateRecallToolSpec.scala`, `EvaluationSpec.scala`, `HeldOutRefusalSpec.scala`, `RepairRound2ReviewSpec.scala`, `Round11ReviewSpec.scala`, `Round12ReviewSpec.scala`, `Round15ReviewSpec.scala`, `Round7ReviewSpec.scala`, `TestSupport.scala`, `Wo17ReviewSpec.scala`, `Wo22ReviewSpec.scala`, `Wo29ReviewSpec.scala` (entity-resolution-engineer)
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/`: `ErpReviewToolsSpec.scala`, `ErpRound11BindingSpec.scala`, `ErpRound15EvaluationSpec.scala` (test-engineer)

New, entity-resolution-engineer:
- main: `CalibrationInputs.scala`, `HeldOutReport.scala`, `LabelCorrections.scala`, `SplitV7Cli.scala`, `StratifiedSplit.scala`
- test: `CalibrationFirewallSpec.scala`, `HeldOutReportSpec.scala`, `LabelCorrectionsSpec.scala`, `P13bA3cSpec.scala`, `P13bA3eSpec.scala`, `SplitV7CliSpec.scala`, `StratifiedSplitSpec.scala`, `V7TestFixtures.scala`

New, test-engineer:
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpV7Kit.scala`

Evidence (orchestrator-assembled, plus the human's records):
- `docs/agent-runs/phase-13b/run-status.md`, `work-orders/` (8), `agent-reports/` (8), `reviews/` (8), `verification/` (13 files, including the frozen `split-manifest-v7.json` and `SHA256SUMS.txt`)
- `docs/agent-runs/phase-13b/drafts/preparation.md`, `drafts/professor-approval-record-proposal.md`, `drafts/split-v7-approval-proposal.md`, `drafts/part-a-gate-record-proposal.md`, `drafts/part-a-commit-plan.md`
- human: `human-gate-professor-approval-2026-11-17.md`, `human-gate-er-split-v7.md`, `human-gate-part-a.md`

NOT staged (Part B):
- `docs/agent-runs/phase-13b/drafts/library-records/` (8 library-record drafts; they go with the Part B commit)

## Commands (orchestrator, after "Commit now"; one per call)

```bash
git add -- modules/entity-resolution/README.md modules/entity-resolution/src
```

```bash
git add -- tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline
```

```bash
git add -- docs/agent-runs/phase-13b/run-status.md docs/agent-runs/phase-13b/work-orders docs/agent-runs/phase-13b/agent-reports docs/agent-runs/phase-13b/reviews docs/agent-runs/phase-13b/verification
```

```bash
git add -- docs/agent-runs/phase-13b/drafts/preparation.md docs/agent-runs/phase-13b/drafts/professor-approval-record-proposal.md docs/agent-runs/phase-13b/drafts/split-v7-approval-proposal.md docs/agent-runs/phase-13b/drafts/part-a-gate-record-proposal.md docs/agent-runs/phase-13b/drafts/part-a-commit-plan.md
```

```bash
git add -- docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md docs/agent-runs/phase-13b/human-gate-er-split-v7.md docs/agent-runs/phase-13b/human-gate-part-a.md
```

Checks before committing: `git diff --cached --stat` lists only the paths above; `git status --short` shows only `drafts/library-records/` untracked; the split record still hashes to `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5` and the frozen manifest to `5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb`.

Message:

```text
phase-13b entity-resolution-engineer, test-engineer, code-reviewer: Part A stratified ER split /7 (frozen), calibration firewall, label-correction tooling, held-out report format

- entity-resolution-engineer: split entity-work-grouped-split/7 (seed scholarchain-er-split-seed/v2), dry run and freeze with the canonical approval record, CalibrationInputs firewall, retired evaluate/candidate-recall (D-C b), evaluate-held-out and report /2, apply-corrections with provenance replay, anchored root with no absolute path (H2)
- test-engineer: adversarial ER specs moved onto the /7 path
- code-reviewer: rounds 1-6 and the final P13B-A4 review
- frozen split: verification/split-manifest-v7.json (169 calibration, 114 held-out); no held-out metric computed (H1)
- human: split approval human-gate-er-split-v7.md; Part A gate human-gate-part-a.md
```

Afterwards the human records the hash in `docs/agent-runs/phase-13b/part-a/commit.txt` and commits it as `phase-13b human: record accepted Part A commit hash`.
