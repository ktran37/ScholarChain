# P11-REPAIR-21 service-engineer report

Saved by the orchestrator on 2026-11-16 after the pause. The agent's final report was given in chat before the pause and its full text was not kept, so this file is the orchestrator's summary, made from the summary recorded in `../run-status.md` ("Later update (still paused)") and from the evidence in `../verification/p11-repair-21/` (copied from `target/p11-repair-21/`, `SHA256SUMS` included). Where a line below is not in that evidence, it says "per the agent's summary".

```text
STATUS: DONE
OWNER: service-engineer
WORK ORDER: P11-REPAIR-21. Diagnose the services ReviewRound4Spec R4-1 failure in P11-WO-05b (a job ended FAILED DOWNSTREAM_TIMEOUT instead of TIMED_OUT; ReviewRound4Spec.scala:122): test timing under load, or a production race. Fix if a production race, with a fail-before test. modules/services/** only.
DIAGNOSIS (per the agent's summary): a real production race. After a job deadline two reconcile paths compete: the watchdog writes TIMED_OUT, and the worker's late FAILED (DOWNSTREAM_TIMEOUT) could land after it and replace it. Not a test-only timing artifact; CPU load only widens the window.
FIX (per the agent's summary): QueryService "decision in force" rule: once the deadline's TIMED_OUT, or shutdown's FAILED NOT_READY, has been decided, it overrides any decision that has not yet landed; WorkflowRunner gains a beforeInterrupt hook so the decision is recorded before the worker is interrupted.
FILES CREATED: modules/services/src/test/scala/org/scholarchain/services/P11Repair21Spec.scala (5 tests; copy and sha256 in verification/p11-repair-21/).
FILES MODIFIED: modules/services/src/main/scala/org/scholarchain/services/app/QueryService.scala; modules/services/src/main/scala/org/scholarchain/services/app/WorkflowRunner.scala (verification/p11-repair-21/diff.patch).
COMMANDS RUN: P11Repair21Spec before the fix (before-fix-r21*.log; 5 of 5 failed per the agent's summary); ReviewRound4Spec 20 times under 12x CPU load with the pre-fix QueryService (prefix-r4-load-summary.txt), then the fixed file restored; ReviewRound4Spec + P11Repair21Spec + JobLifecycleSpec 20 times under 12x load with the fix (fixed-load-summary.txt); gate (gate.plain.log; a first gate attempt failed at scalafmt, gate-attempt1-scalafmt-fail.log in target/, then formatted and rerun).
TEST RESULTS: pre-fix under load: "RESULT pass=11 fail=9 of 20" (every failure R4-1). Fixed under load: "RESULT pass=20 fail=0 of 20" (19 tests per run). Gate: services "Passed: Total 145, Failed 0, Errors 0, Passed 145"; adversarial API subset "Passed: Total 16, Failed 0, Errors 0, Passed 16"; GATE_EXIT=0 (2026-11-16 11:18 local).
VALIDATION RESULTS: scalafmt passes in the second gate attempt. No services file changed after the gate log (orchestrator check on resume: no source file newer than gate.plain.log; P11Repair21Spec.scala sha256 equals the evidence copy).
ASSUMPTIONS (per the agent's summary): a TIMED_OUT or NOT_READY decision is final for the client even if the worker's own outcome arrives later.
RISKS / DISCLOSURES (per the agent's summary): 1. Three scratch files written to the session scratchpad, outside the agent's territory (Known gap 1A; not in the repository). 2. One python edit of QueryService.scala (Bash write, Known gap 1A), used to swap in the pre-fix file for the load run; the fixed file was restored ("fixed QueryService restored", prefix-r4-load-summary.txt).
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: code-reviewer (review the decision-in-force rule); documentation-engineer (docs/rest-api.md terminal-state rule).
BLOCKED-ON EVIDENCE: the final full sbt check.
NEXT GATE: orchestrator full sbt check; code-reviewer re-read.
```
