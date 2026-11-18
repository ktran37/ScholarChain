# Phase 13b Part A human gate

<!-- Orchestrator draft, 2026-11-18. Not a record. Ticked to the orchestrator's and reviewers'
     recommendations; change any box you disagree with. Copy it to
     docs/agent-runs/phase-13b/human-gate-part-a.md (agents cannot write human-gate* names), fill in
     Reviewer and Date, delete this comment and the "How to make this your record" section, and save.
     Do NOT edit docs/agent-runs/phase-13b/human-gate-er-split-v7.md: the frozen split pins its sha256. -->

Reviewer: <name>
Date: <date>

## Decision
- [x] ACCEPT WITH CONDITIONS. Part A is accepted as code plus a frozen split; no held-out evaluation has run, and it runs once, later, for the final configuration (H1).
- [ ] ACCEPT.
- [ ] REJECT (state what must change).

## Scope reviewed
- Authority: decisions 1-7 of `drafts/preparation.md` (sha256 `dfd9b3d95f656f21e6d2e4ba6c6cb123ac5bec7156b421d72309a76f685c39ab`, accepted in chat on 2026-11-17, "accept all decisions, implement bedrock client"); the professor's approval `human-gate-professor-approval-2026-11-17.md`, conditions 3 and 4; my split approval `human-gate-er-split-v7.md` (sha256 `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5`: D-A approve, D-B (a), D-C (b), D-D yes, D-E later); my question-card answers recorded in `run-status.md`: "Keep (b)" for D-C after its cost was stated, H1 "Freeze now, evaluate once later", H2 "Record relative location", H3 "Gitignored, commit manifest only".
- entity-resolution-engineer (`modules/entity-resolution/**`): split `entity-work-grouped-split/7` (seed `scholarchain-er-split-seed/v2`, stratified task × label × source, the 184-pair component divided by a seeded annealing search), dry run and freeze commands with the canonical approval record and the exact `APPROVED dry-run manifestSha256:` line, the calibration firewall (`CalibrationInputs`, `VerifiedSplit`), retirement of `evaluate` / `candidate-recall` (D-C (b)), `evaluate-held-out` and the held-out report `/2` (Wilson intervals, leak-free subset, ambiguous joins), label-correction tooling (`apply-corrections`, provenance replay, independence word rule), anchored production root with no absolute path recorded (H2); work orders P13B-A1, REPAIR-01, A3a, A3c, A3e.
- test-engineer (`tests/adversarial/.../erpipeline/**`): adversarial specs moved onto the `/7` path (TEST-01, A3b, A3d).
- code-reviewer: rounds 1, 2, 3, 4, 5a, 5b, 6 and the final P13B-A4 review (`reviews/`).
- $0: no AWS, Anthropic or Voyage call. No change outside `modules/entity-resolution/**`, `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/**` and `docs/agent-runs/phase-13b/**`; no change to `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`, `build.sbt`, `project/**`.

## Gate evidence
- Dry run of record (`verification/split-manifest-v7-dry-run.json` sha256 `2b2549bc38ed5193425f61d3b107245d7060dd6d5b8259662186288356b7a4fa`, `.md` `3641fa32fe4c7ea01e2044c2359ed57d4ab6cb57402a67c3e01b593401a49482`): 283 labels, CALIBRATION 169, HELD_OUT 114 (75 positive, 39 negative), every stratum on target (64 / 6 / 24 / 11 / 9), 15 shared keys, leak-free held-out 77. Byte-identical across every rerun after each code change.
- `sbt check` of record on the final tree (`verification/p13b-a3-sbt-check.txt`, sha256 `fbf540c918bed3bab3bd31ea8fb603f12a12c5cc2786ac3ddea1d787f9f7c2e7`): exit 0, 1,470 s, 4,216 tests, 0 failed, 1 skipped (pre-existing), 0 `==> X`; started after the last source edit.
- Freeze of record, 2026-11-18T04:45Z (`verification/split-manifest-v7.json`, sha256 `5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb`): Condition D (1)-(6) passed; the pre-measured code location `modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution_3-0.1.0-SNAPSHOT.jar` (anchor production) equals freeze line 4 and the recorded field; `freeze.approvalRecordSha256` is my record's; no `repositoryRoot` and no absolute path in the manifest; the frozen assignments equal the dry run's (`60ce79a801bf551df3217ab93d9b0c0d99f363fd50ba93d41e6c7389a2526cf4` for both); the post-freeze `check-split-v7` line matched verbatim. Logs `freeze-step0-premeasure.log`, `freeze-step1-freeze.log`, `freeze-step2-check.log`, `freeze-checks.txt`; all hashes in `verification/SHA256SUMS.txt`.
- Reviews: round 1 REQUEST CHANGES (2 HIGH, 2 MEDIUM, 4 LOW; all fixed in REPAIR-01); rounds 2-6 APPROVE WITH CONDITIONS, every blocking condition met; P13B-A4 APPROVE WITH CONDITIONS (condition A, evidence hygiene, done by the orchestrator; condition B is this record).
- No held-out metric, no resolver run, no `evaluate-held-out` on real data (H1).

## Professor conditions
| Condition | My finding |
|---|---|
| 3: stratified 60/40 by positives, negatives and hard negatives, about 113 held-out (75 positive, 38 negative) | [x] met: 114 held-out, 75 positive, 39 negative, each stratum on its 40 % target |
| 3: held-out never used for calibration, threshold selection or prompt optimization | [x] met by mechanism for this module's commands: only `evaluate-held-out` on a verified FROZEN `/7` reads held-out decisions; calibration inputs come only through `CalibrationInputs` on a `VerifiedSplit`; the old `/6` path is retired (D-C (b)). Residuals below (manual joins, Phase 5 reports) rest on routing discipline |
| 3: report precision, recall, F1, confusion matrix and sample-size limits | [x] report format built and tested on TEST-ONLY data; the real report comes from the one later run (H1), with G1 below |
| 4: label-correction audit trail; held-out corrections justified independently of predictions; results before and after | [x] tooling built and tested (`apply-corrections`, provenance replay, independence text rule, before/after section); no correction made (D-E) |

## Decisions at this gate
- **G1 (P13B-A4 finding 1).** The held-out report has cells per task only, so it cannot separate the 24 rule-2 hard negatives from the 6 other identity negatives, and it does not print my D-B (a) caveat.
  - [x] (a) Before the one held-out run, entity-resolution-engineer adds per-source cells (rule-2 hard negative vs 200-batch) and the fixed D-B (a) caveat sentence (report `/3`), reviewed and checked like the rest.
  - [ ] (b) Per-task cells are enough; the caveat goes into the final write-up only (documentation-engineer).
- **G2.** [x] I accept the consolidated residual risks 1-14 listed in `reviews/round-07-p13b-a4-final-code-reviewer.md` (summarised under "Remaining risks" below), including the shadow-root residual (round 5b finding 2) and test-engineer's sandbox-disabled sbt runs in A3b (round 5a finding 8).
- **G3.** [x] Committed sbt and freeze logs keep absolute local paths with my macOS user name (as in Phases 10-13; P13B-A4 finding 5). The frozen manifest itself records none (H2).
- **G4.** [x] Commit Part A now as one commit staged by path per `drafts/part-a-commit-plan.md`; Part B library-record drafts stay uncommitted for the Part B commit.

## Conditions I accept
1. [x] H1: no held-out evaluation in Part A. `evaluate-held-out` runs once, for the final configuration fixed from CALIBRATION only (after Part B), and never again after a policy, prompt or threshold change without a new human record.
2. [x] Before that run: G1 (a); the resolver run goes under `modules/entity-resolution/target/` and only its `manifest.json` and sha256 values are committed (H3); run integrity rests on the run directory not being edited (round 6 finding 7).
3. [x] `human-gate-er-split-v7.md` is now immutable: any edit makes `check-split-v7` refuse the frozen manifest.
4. [x] Every `/7` root-checking command runs as `sbt -batch "set ThisBuild / bgCopyClasspath := false" "entityResolution/runMain …"`; a later check compares the full verified line, because verify does not compare the recorded code location with the checkout's (a Scala or project version bump changes the jar name).
5. [x] The committed Phase 5 evaluation reports already contain CALIBRATION sections and per-pair outcomes for 92 of the 114 `/7` held-out pairs; they must not inform any threshold or prompt decision.
6. [x] Label-correction logs (D-E): decided when the first correction is needed; until then authorship is not enforced and the independence rule is a text rule.

## Process notes accepted
- [x] test-engineer ran its A3b sbt calls with the sandbox disabled after a sandboxed forked-test run hung, without work-order authority; one call waited about 27 minutes on a permission prompt. Later orders forbade it and A3d/A3e ran sandboxed without a hang. Optional follow-up: a ratified sandbox rule for sbt forked tests (factory-engineer).
- [x] The first post-repair `sbt check` failed (11 stale adversarial assertions, 3 Spark `sparkDriver` BindException from the host network); after my "Try again" the orchestrator routed the spec fix first, and the rerun passed.
- [x] Guard blocks were recorded verbatim in the reports and not worked around.
- [x] Agents ran some long sbt runs that the harness moved to the background; no two sbt ran at once.

## Manual changes made
- None. (Edit if you changed anything by hand.)

## Remaining risks (P13B-A4 consolidated list, accepted under G2)
- 0 of the 24 held-out identity hard negatives are leak-free; the leak-free identity cell (56 MATCH, 1 NON_MATCH) cannot measure false positives.
- The split search is a heuristic (15 shared keys, not a proven optimum).
- A constructed shadow root with a relocated target is not refused and is indistinguishable in the record; protection rests on `approvalRecordSha256` and on `check-split-v7` from the real root.
- The firewall covers this module's commands only; resolver decisions plus committed labels allow a manual join.
- Run directories are not hash-checked.
- Coverage moved to library code that no command calls (per-path, guard, sensitivity rules); any future `/7` threshold tool must restate the guarded in-band rule.
- Optional findings left open: absolute paths for files outside the root; `--out-dir .` / `--run-dir .` accepted; two ambiguous-join counts; a minor doc gap.
- Standing control-plane gaps (`docs/agents.md` Known gaps 1A, HIGH-3).

## Follow-ups (owner)
- G1 (a): per-source cells and the D-B (a) caveat in the held-out report (entity-resolution-engineer), before the held-out run.
- Part B, live clients (decisions 8-12): library records `human-gate-library-awsSdk-<artifact>.md` (me), then P13B-B1 to B10.
- Optional: sandbox rule for sbt forked tests (factory-engineer); permanent `bgCopyClasspath := false` for `entityResolution` (build-engineer, human review).

## Commit
- One commit, staged by path (`drafts/part-a-commit-plan.md`), then I record the hash in `docs/agent-runs/phase-13b/part-a/commit.txt` (the guard protects only the exact name `commit.txt`; the `part-a/` folder keeps it apart from Part B's).

---

How to make this your record:

```bash
cp docs/agent-runs/phase-13b/drafts/part-a-gate-record-proposal.md docs/agent-runs/phase-13b/human-gate-part-a.md
```

Then open it, check every box against your own view, fill in Reviewer and Date, delete the HTML comment and this last section, and save.
