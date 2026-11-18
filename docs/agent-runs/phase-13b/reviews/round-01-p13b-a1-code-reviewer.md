# Review round 1, P13B-A1 (code-reviewer)

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (the reviewer has no write tools).

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Review round 1 of P13B-A1 (entity-resolution-engineer): the stratified split /7 dry run, firewall, label-correction tooling, held-out report format, tests and README in modules/entity-resolution (uncommitted on main vs cd05e3f). Verdict with numbered findings.

VERDICT: REQUEST CHANGES (equivalent to REJECT under law 11), because of findings 1 and 2.

The dry-run split itself is sound. It is deterministic, meets every stratum target exactly and is byte-reproducible. The orchestrator's rerun (`dry-run-of-record.log`) gives json `2b2549bc…b7a4fa`, md `3641fa32…49482` and manifestSha256 `aa49b8fd…19872`, the same as the implementer's report. None of the findings below changes the dry-run assignments, so the human can review the dry run now. The code must be fixed before `freeze-split-v7` or any calibration, threshold or prompt work (P13B-A3). If a fix changes `dryRunBody`, the dry run must be run again and compared again.

FINDINGS (most severe first)

1. HIGH: the approval-record check can pass without a human record.
   - Where: `SplitV7Cli.scala:306-327` (`approval`), used at `:353` (freeze) and `:575` (evaluate-held-out); `StratifiedSplit.scala:807-822` (FROZEN branch of `verify`).
   - What it checks: only that the path is a regular file (symlinks are followed) whose file name is `human-gate-er-split-v7.md`.
   - What it does not check: which directory the file is in (the constant `ApprovalRecordPath` at `StratifiedSplit.scala:61` is never compared), the file's content, or whether it mentions the dry run being approved. `verify` never checks `freeze.approvalRecordPath`.
   - The guard does not cover this. `EVIDENCE_RE` (`guard-dangerous.sh:43`) protects `human-gate*.md` only under `^docs/agent-runs/`.
   - Failure scenario: entity-resolution-engineer writes an empty `modules/entity-resolution/target/x/human-gate-er-split-v7.md`, which is inside its territory. It then runs `freeze-split-v7 --approval-record` on that file, and `evaluate-held-out` with the same file computes real held-out metrics with no human gate.
   - Forgery variant: edit a DRY_RUN to `status: FROZEN` and add a `freeze` object. Its `dryRunManifestSha256` can be computed because the dry run is deterministic, and its approval sha256 is that of any same-named file. Rehash it, and `verify` and `evaluate-held-out` both accept it.
   - Fix: require the canonical path, repo-relative, normalized, real path and not a symlink, in `freeze`, in `verify` (FROZEN) and in `evaluate-held-out`. Tests would inject the root. Optionally also require the record text to contain the dry-run `manifestSha256` it approves. Add tests for an off-path record, a symlink and a forged FROZEN manifest.
   - Owner: entity-resolution-engineer.

2. HIGH: the /6 threshold-sensitivity path reads /7 HELD_OUT pairs, and the firewall inventory is wrong.
   - Where: `Evaluation.scala:390-400` lets every /6 manifest through. `prepare` then builds `CalibrationLabels.from` (`:629`) and the threshold-sensitivity grid (`:771-799`) from the /6 CALIBRATION partition.
   - Size of the overlap: the /6 manifest has 260 CALIBRATION and 23 HELD_OUT pairs (I listed the 23 from `split-manifest-283.json` at HEAD). So at least 91 of the 114 /7 HELD_OUT pairs are /6 CALIBRATION pairs.
   - The report (inventory item for `Evaluation.scala:264/629/785`) and the README "Firewall" section present this path as a firewall. Under /7 it is not one.
   - Failure scenario: after the freeze, `evaluate --split-manifest split-manifest-283.json` (default `--sensitivity-partition CALIBRATION`) writes a threshold grid plus CALIBRATION false-positive lists with scores, covering about 91 /7 held-out pairs. That is exactly the threshold-selection input that professor condition 3 forbids.
   - Partial mitigation: `PolicyBinding` refuses a CALIBRATED policy whose `splitManifestSha256` is the /6 one. It cannot catch thresholds chosen by reading /6 tables and then recorded against /7.
   - Fix: refuse or omit the CALIBRATION sections and the sensitivity table for /6 manifests, or filter them through `CalibrationInputs` with the frozen /7. Add a test. Correct the inventory.
   - Fact for the human: the CALIBRATION sections and sensitivity tables of the Phase 5 evaluation reports already cover most /7 HELD_OUT pairs. They must not inform any threshold or prompt decision.
   - Owner: entity-resolution-engineer.

3. MEDIUM: the calibration firewall and `apply-corrections` accept any manifest that hashes to itself.
   - Where: `CalibrationInputs.scala:29-40` and `SplitV7Cli.scala:428-437` check only `structureProblems` and `hashIntact`. `manifestSha256` is an unkeyed hash, so anyone who edits the file can recompute it.
   - Failure scenarios:
     - Flip HELD_OUT rows to CALIBRATION in the frozen manifest and rehash: `calibration-inputs` returns held-out labels as calibration labels.
     - The same rehashed manifest lets a HELD_OUT correction claim `split = CALIBRATION` and skip the independence rule.
   - The test at `CalibrationFirewallSpec.scala:42-45` checks only a tamper that was not rehashed, so it gives false assurance. The implementer's RISK 5 names this limit; it is not fixed.
   - Fix: run full `StratifiedSplit.verify` here (add `--rule2-labels` and `--approval-record`), or pin the frozen manifest's sha256. Add a rehashed-tamper test.

4. MEDIUM: `evaluate-held-out` trusts the provenance JSON instead of replaying the corrections.
   - Where: `SplitV7Cli.scala:583-610` checks only three hashes in the provenance file (`output.sha256`, `splitManifest.sha256`, `originalLabelsSha256`).
   - Failure scenario: hand-edit the labels CSV and hand-write a provenance file with those three hashes. The label changes are then evaluated and reported as "after corrections", without any log row ever passing `LabelCorrections.validate`: no independence rule, no split check, no oldLabel check.
   - The test named "...refuses ... an unbound correction" (`SplitV7CliSpec.scala:270-284`) only hits the usage error when one of the two flags is given alone (exit 2). `LabelCorrectionsSpec.scala:268-274` covers only a hash mismatch.
   - Fix: read each log named in the provenance chain (path and sha256), validate and apply it again, require byte equality with `--corrected-labels`, and follow `previousProvenance` back to the original. Add a test with a forged provenance file.

5. LOW: the dry-run file bytes are not checked at freeze time.
   - `freeze` records `sha(dt)` (`SplitV7Cli.scala:373-378`) without checking that it equals `render(regenerated)`.
   - `verify` later requires that equality (`StratifiedSplit.scala:810-812`). So a dry run that was reformatted but has equal fields freezes successfully and then never verifies.
   - Fix: refuse at freeze when the bytes differ.
   - Info: `verify` takes `inputs.*.path` from the manifest itself (`:800`), so the recorded paths are not checked. The hashes are.

6. LOW: the limitations paragraph has gaps (`HeldOutReport.scala:151-182`).
   - "labelled by one reviewer" (`:180`) is hard-coded. It is true today (all 283 rows have one reviewer and SINGLE_REVIEWER; I checked with `cut`), but it should be derived from the data.
   - It does not say that pairs are clustered. Wilson intervals assume independent trials, but pairs share entities and components. 73 of the 77 leak-free pairs come from 14 whole components, so the intervals are optimistic.
   - The "one pair moves up to X points" figure ignores the leak-free denominators, which are smaller.
   - What is correct: the Wilson formula and z. I hand-checked 8/10 → [0.490162, 0.943318], 0/10 → upper 0.277533 and 1/2 → [0.094531, 0.905469]. The denominators (precision TP+FP; recall with UNRESOLVED and CONFLICT counted as misses; end-to-end recall), the leak-free cells and the /6 history line are also correct.

7. LOW: the independence word list (`LabelCorrections.scala:50-62`) does not cover model and product names such as `claude`, `haiku`, `gpt`, `voyage`, `embedding`, `similarity` or `confidence`.
   - `LabelFile.ModelFamilies` already lists these families and could be reused.
   - The other rules match D3: pairId exists and appears once; oldLabel equals the current label; newLabel is valid and different; ISO date not in the future; reviewer rule; split equals the manifest; nothing is written over an input or an existing file; the provenance fields are present. It is correctly stated as a text rule.

8. LOW: tests that are weaker than their names (see findings 3 and 4). There is also no test that a forged FROZEN manifest or an off-path approval record is refused (finding 1). The "fail before" claim is shown only for `heldOutMetricsRefusal` (3 tests failed when it was disabled); the new APIs could not have passed before they existed.

CHECKS THAT PASSED (by code reading)
- (1) Stratification and search:
  - Targets `(80n+100)/200` give 64/6/24/11/9 = 114 (75 positive, 39 negative), the same as the work-order table.
  - Annealing moves keep the per-stratum counts. The local cost delta is computed correctly.
  - Ordering is deterministic (sorted collections, seeded `java.util.Random`, `StrictMath`).
  - `check-split-v7` regenerates the whole body and compares every field (including extra fields and the listed shared keys), so a rehashed tamper of assignments or shared keys fails (apart from finding 5's path info).
  - Leaks outside the divided component, pairs assigned twice and swapped-orientation duplicates are still refused (`StratifiedSplit.scala:405-451`), in both the dry run and `verify`.
- (2) DRY_RUN refusal: `evaluate`, `candidate-recall` and `evaluate-held-out` each refuse it before writing anything, and so do `calibration-inputs` and `apply-corrections`.
- (5) /5 and /6 manifests: no `status` field, so `SplitDesign.verify` runs unchanged. A /7 manifest relabelled as /6 fails on its seed. The existing skipped QueueSplitSpec test is an earlier environment-conditional `assume`.
- (6) Boundaries: only `modules/entity-resolution/**` changed, plus orchestrator evidence under `docs/agent-runs/phase-13b/`. No new dependencies, no other module touched, and the inputs under phase-05 are unmodified (git status).
- (7) No real held-out metric was computed. There is no frozen /7 manifest and no held-out report under `target/` or `verification/`. The exploration scripts (`target/p13b-explore/{explore,proto,sa}.py`) read only the queue, labels and rule-2 ids, never runs or predictions. The tests use TEST-ONLY synthetic labels.

RISK 1 (facts for the human, not a fix)
- All 59 identity hard negatives are inside the divided component. All 24 held-out ones carry a key that is also on a CALIBRATION pair. The 7 shared entity keys are six `name:… liu…` keys and one ORCID.
- These are homonym clusters. A hard negative is leak-free only if every labelled pair carrying its name key is HELD_OUT, which means moving whole name clusters. The objective weights keys equally across strata and does not aim for that. Whether another objective could meet the targets with some leak-free hard negatives has not been tested.
- The leak-free identity cell is 56 MATCH and 1 NON_MATCH. It cannot measure false-positive behaviour, so negatives, including every hard negative, can be judged only on the leaky held-out set (30 identity NON_MATCH).
- The leak-free subset is essentially the 14 whole held-out components (73 of its 77 pairs).
- The leak matters only once calibration or prompt work uses CALIBRATION pairs that carry those keys. Today every policy is UNCALIBRATED.
- Options for the human, none recommended here:
  - (a) Accept, and report hard-negative results on all held-out pairs with this caveat.
  - (b) Ask for a new algorithm version (for example, keep whole name clusters together for rule-2 negatives, or set a minimum leak-free count per stratum), with a new dry run.
  - (c) Keep the split but exclude CALIBRATION pairs that carry a shared key from all calibration and prompt inputs. The listed per-key calibration counts add up to 145 (with overlaps); the cost to calibration has not been computed.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git diff --stat`: 0
- `git diff modules/entity-resolution/src`: 0
- `git diff modules/entity-resolution/README.md`: 0
- `git status --short --untracked-files=all`: 0
- `git show HEAD:…/Evaluation.scala | grep -n -e …`: 0
- `git show HEAD:…/Labels.scala | grep -n -i -e …`: 0
- `git show HEAD:…/CandidateRecallTool.scala | grep -n -e …`: 0
- `git show HEAD:…/Bindings.scala | grep -n -e …`: 0
- `git show HEAD:…/QueueSplitSpec.scala | grep -n -e …`: 0
- `git show HEAD:.claude/hooks/guard-dangerous.sh | grep -n -e "EVIDENCE_RE="`: 0
- `git show HEAD:…/split-manifest-283.json | jq -c '.assignments[]' | grep HELD_OUT`: 0
- `git show HEAD:…/combined-labels-283.csv | cut -d, -f3,5 | head -3`: 0
- `… | cut -d, -f3,5 | grep -c -v "<reviewer>,SINGLE_REVIEWER"`: output 1 (the header only)
- `ls` on the phase-13b, verification, review, target and p13b-* directories: 0
- Six commands were blocked by the guard (see RISKS).
TEST RESULTS: not run (the reviewer may not run sbt). When I read `p13b-a1-sbt-check.txt` it had 1711 lines, was still being written, and had no final result.
VALIDATION RESULTS:
- Dry-run byte comparison: the orchestrator's log equals the implementer's report (json `2b2549bc…`, md `3641fa32…`, manifestSha256 `aa49b8fd…`).
- Stratum counts in the dry-run `.md` match the work-order table exactly.
- Wilson values hand-checked (finding 6).
ASSUMPTIONS:
1. The reviewer name in the label file is personal data, so I did not repeat it.
2. "At least 91" in finding 2 is the lower bound 114 − 23; I did not compute the exact overlap.
3. In finding 1, I read the guard's EVIDENCE_RE but did not probe it.
RISKS: guard blocks, verbatim:
- `grep -n "^#\|Decision\|decision" …/preparation.md`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer"
- `git -C /Users/ktran/Downloads/cs441/ScholarChain diff --stat`: "What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain diff --stat"
- `git -C … diff <three files>`: "What: command not on the code-reviewer read-only allowlist"
- `git show …Evaluation.scala | grep -n "object PolicyBinding\|…"`: "What: compound, substituting, redirecting, or escaping command for code-reviewer"
- `… | jq -c "[… select(.split == \"HELD_OUT\") …]"`: "What: compound, substituting, redirecting, or escaping command for code-reviewer"
- `… | jq -c '[.assignments[] | select(.split == "HELD_OUT") | .pairId] | sort'`: "What: piped command not allowed for code-reviewer: select(.split == "HELD_OUT")"
I then used plain allowed forms.
MANUAL ACTION REQUIRED:
- The human decides on RISK 1 (options a, b or c) at the split gate.
- The human's file `docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md` still contains the "How to make this your record" section (lines 53-61) that its own instructions say to delete. Agents cannot write that file.
BLOCKED-ON OWNER: entity-resolution-engineer, findings 1-8. The required changes before freeze are findings 1 and 2, then 3 and 4; findings 5-8 are recommended.
BLOCKED-ON EVIDENCE: the final `sbt check` output (`p13b-a1-sbt-check.txt` was incomplete when read).
NEXT GATE: the orchestrator routes the fixes to entity-resolution-engineer, then `code-reviewer` round 2 and the completed `sbt check` output. The human split gate `docs/agent-runs/phase-13b/human-gate-er-split-v7.md` comes before any `freeze-split-v7` or held-out evaluation (P13B-A3).
