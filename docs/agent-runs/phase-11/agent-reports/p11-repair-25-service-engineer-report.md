# P11-REPAIR-25 service-engineer report

Saved by the orchestrator from the agent's final report (condensed; every claim kept). Evidence copied from `target/p11-repair-25/` to `../verification/p11-repair-25/` (load-summary, both hash files, 20 per-run plain logs, SHA256SUMS). Orchestrator check: recomputed the code hash after the run (`776001d6…b6f1`), `pgrep -x yes` empty.

```text
STATUS: DONE
OWNER: service-engineer
WORK ORDER: P11-REPAIR-25 (evidence only). Rerun the P11-REPAIR-21 fixed-load method (ReviewRound4Spec, P11Repair21Spec, JobLifecycleSpec; 20 runs; 12x CPU load) on the final bytes; code hash before and after must match; stop all load processes even on failure; logs in target/p11-repair-25/; no source edits. Answers code-reviewer finding P11-R3-05.
FILES CREATED: target/p11-repair-25/fixed-load-run1..20.log, load-summary.txt (sha256 c39d4a1f25f6c965d1a6c6a8391146f883253e5f289fb31c5a9aefb6de4b4efc), hash-before.txt, hash-after.txt, load-pids.txt (12 load pids). Outside the repository: the run script p11r25-load.sh in the session scratchpad.
FILES MODIFIED: none in the repository (hash before = after).
COMMANDS RUN: 1. code-hash command from the repository root: 776001d6…b6f1 (expected value). 2. read-only checks: earlier evidence read; no scalafmtOnCompile set; no sbt or `yes` running; hw.ncpu 12; target/ ignored. 3. hash-before.txt at 2026-11-16T23:32:52Z. 4. p11r25-load.sh (bash -n OK): 12 `yes > /dev/null`, trap on EXIT/INT/TERM/HUP kills them; 20 fresh sbt processes one after another, each `sbt "services/testOnly org.scholarchain.services.ReviewRound4Spec org.scholarchain.services.P11Repair21Spec org.scholarchain.services.JobLifecycleSpec"`; summary in the REPAIR-21 format. 5. hash-after.txt at 23:43:34Z. 6. afterwards: no `yes` and no sbt process (pgrep exit 1); "compiling" in no run log.
TEST RESULTS: started 2026-11-16T23:32:56Z; runs 1-20 each exit=0 "[info] Passed: Total 19, Failed 0, Errors 0, Passed 19" failedAt=[]; "finished=2026-11-16T23:43:27Z RESULT pass=20 fail=0 of 20"; none retried or skipped.
VALIDATION RESULTS: hash before = after = 776001d69ca2b77abfd225f94873ed2cdf9d6783f112beabac50bcf052f1b6f1 (HEAD 134f8a36fc7ea2bb1b308776d5711640d83db8f7); "load stopped: 0 yes processes remain" plus a separate pgrep; no sbt left; no "compiling" in any run log, so the tests ran against classes built from the hashed bytes.
ASSUMPTIONS: 1. The REPAIR-21 command line was not recorded; rebuilt from its logs (fresh sbt per run, `services/testOnly` with the three classes, 12 `yes` processes). 2. failedAt would list `Class.testName|` from munit "==> X" lines (moot). 3. A pass = sbt exit 0 and "Failed 0, Errors 0".
RISKS: 1. The run script is in the session scratchpad, outside territory (Known gap 1A); not in the repository. 2. No hook or permission block. 3. Old `tail -f target/p11-repair-07/sbt-check.log` processes from an earlier session are still running; not touched; they write nothing. 4. Evidence was in target/ only (the orchestrator copied it).
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator gate assembly; human gate.
```
