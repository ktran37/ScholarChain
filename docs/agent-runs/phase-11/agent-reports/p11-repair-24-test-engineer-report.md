# P11-REPAIR-24 test-engineer report

Saved by the orchestrator from the agent's final report (condensed; every claim kept). Evidence: `../verification/p11-repair-24/` (plain logs, the final spec, SHA256SUMS).

```text
STATUS: DONE
OWNER: test-engineer
WORK ORDER: P11-REPAIR-24 (P11-R3-04 NIT). R19-b1 in P11LateAcceptanceSpec classifies residuals by the current storage-loader guarantee (window (a) only), citing the P11-REPAIR-20 EXACT GUARANTEE and REMAINING WINDOW text; assert residualLoadsInNoReport == inFlightAtEnd; keep the provenance lines. tests/** only.
FILES CREATED: none
FILES MODIFIED: tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11LateAcceptanceSpec.scala (untracked P11-REPAIR-19 file, 260 lines, sha256 09022965bb0ebef72b6d9459a4cd66994037793a1959ba0602bc5b9222993d21):
- 9-49 class scaladoc: quotes the guarantee (storage-loader/8, kept by /9 per P11-REPAIR-22 RISKS 3) and window (a); window (b) cannot occur in this fault model (LateLoader registers inside listLoads, before that listing answers); window (c), listing order, not modelled; what is asserted and why the rule version is printed, not asserted.
- 115-128 `Outcome`: windowA, duplicateFolders, lateRefused; residualFolders removed.
- 133-198 runCase: endOfPasses (144); windowA (156-157) = late loads registered by `drain` after every pass; old submit-order set renamed duplicateSources (162), now only exempts a folder from "exactly one load" (both loads must still be reported); `unreported` covers every load; `guarded` (180) = every late load outside window (a), each must be polled.
- 202-259 test body: per-case and summary provenance lines kept (adds duplicateFolders, loadsInNoReport, lateRefused, inFlightAtEnd, casesWithDuplicateFolder); new per-case checks: a load in no report must be a window (a) load; every window (a) load is in no report; unreported.size == inFlightAtEnd; existing checks kept; line 258 assertEquals(residualLoadsInNoReport, inFlightAtEndTotal).
COMMANDS RUN: pgrep for sbt/java (none at start or end; only stale tail shells); gate attempt 1 `sbt -Dsbt.color=false "adversarial/Test/scalafmtCheck" "adversarial/testOnly org.scholarchain.adversarial.p11.* org.scholarchain.adversarial.storage.*"` exit 1 ("1 files must be formatted"; gate-attempt1.log); `sbt -Dsbt.color=false "adversarial/Test/scalafmt"` exit 0 ("Reformatted 1 Scala sources"; scalafmt.log); gate attempt 2 (same command) exit 0 (gate.log); read-only grep/sed/shasum/wc/git diff --stat.
TEST RESULTS (gate.log): scalafmtCheck "[success] ... 2:54:33 PM"; "[info] Passed: Total 148, Failed 0, Errors 0, Passed 148" (2:56:03 PM); P11LateAcceptanceSpec "0 failed, 0 ignored, 1 total"; summary "P11 PROVENANCE R19-b1 summary: cases=18 casesInResidualWindow=10 residualLoadsInNoReport=13 inFlightAtEnd=13 casesWithDuplicateFolder=14 violations=0". Per case (log lines 71-88; all rule=storage-loader/9, every run COMPLETED, unpolledLateLoads=0, lateRefused=0): late 1 after 0-3: 0/0; late 1 after 4,5,6,8,12: 1/1 (nodes load-0003); late 2 after 0-3: 0/0; late 2 after 4,5: 1/1 (nodes load-0004); late 2 after 6,8,12: 2/2 (load-0003, load-0004). Matches the P11-REPAIR-20 measurement (13 = inFlightAtEnd); no DEFECT test left. Under /7 the owner measured 19 (p11-repair-19 gate); the new assertion would have failed there (owner's evidence, not re-run).
VALIDATION RESULTS: scalafmtCheck passes; `grep -rn --include='*.scala' "storage-loader/" tests/` finds one match (a scaladoc citation, line 22); rule version deliberately unasserted (a bump that keeps the guarantee must not fail the suite; one that breaks it fails on behaviour; printed in every provenance line).
ASSUMPTIONS: 1. "After the final listing of the pass that completes the run" = every event after the last RunLoader.load returns (registrations by `drain`); the last pass is separately asserted COMPLETED. 2. The checks compare all loads in no report, not only late ones (stricter; data meets it). 3. Folders where a later submit was sent before the late load registered can hold two loads (no loader client token; P11-REPAIR-17 RISKS 1); not a residual-report window.
RISKS: 1. Known gap 1A: `sbt adversarial/Test/scalafmt` from Bash rewrote only the edited spec; other edits by Edit. 2. No hook or permission block. 3. Pre-existing working-tree diffs in tests/adversarial/.../runtime/P9*.scala are not from this run. 4. The fake counts time in listings; window (a)'s real width is unmeasured (Phase 12).
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: the orchestrator's full sbt check.
NEXT GATE: full sbt check (G3); code-reviewer re-review of P11-R3-04; human gate.
```
