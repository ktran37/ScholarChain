# P15-WO-59 code-reviewer review (condensed by the orchestrator)

**VERDICT: APPROVE WITH CONDITIONS.** No high-severity code defect was found.

## Verified
- UTC conversion is +6 h, with `atRaw` kept.
- Every point is written: 98 rows across the 5 runs, equal to the responses.
- Roles were checked against the raw fleets for B3 and A1, and peaks are the first maximum in time.
- Every listed refusal exits 2 before any write, and each is tested and killed by a mutant (M276 to M289).
- Against HEAD's derived set: 34 files are byte-identical, 10 are new, and only provenance and INDEX.json differ, in the allowed fields. The replay INDEX is `adb46ac6…`.
- INDEX labels the post-run source as collected after the run.
- An `--out` inside the raw directory or inside the collection is refused. Only the standard library is used.
- The logs are on the final text (the golden test pins HEAD).
- Ownership: experiments/** plus the 3 logs.
- Privacy: none found.

## Findings
1. **MEDIUM.** `derive_tables.py:605`: a series StatusCode other than `Complete` (Forbidden, InternalError, PartialData) is recorded but not refused, so missing data is indexed as clean.
2. **MEDIUM.** `derive_tables.py:550-553`: the request check is the only link between the values and `AWS/EC2 CPUUtilization`, and it has no test and no mutant. A NetworkIn request would be plotted as CPU.
3. **LOW.** `derive_tables.py:129`: a 400-digit JSON integer raises OverflowError, so it exits 1, not 2. It still fails closed.
4. **LOW.** Untested refusal branches:
   - a malformed SHA256SUMS line;
   - a missing run file;
   - the fleets file missing;
   - no Instances list;
   - a repeated instance ID;
   - no list-instances.json.

   A top level that is not a dict, or a MetricStat that is not a dict, raises AttributeError, so it exits 1.
5. **LOW.** `derive_tables.py:499`: a non-empty stderr.txt is accepted. Only its byte count is recorded.
6. **LOW.** Not stated in the output: CloudWatch timestamps are period starts, so a peak time is the start of a 5-minute period.
7. **LOW.** Three peaks in the condensed agent report were mis-rounded: A1 CORE Maximum 60.1, B1-03 original CORE Average 54.7, B1-03 added CORE Average 14.2.
8. **LOW.** `collection.json`:
   - its `command` omits `2> <run>/stderr.txt`;
   - `exitCodes` has no supporting file;
   - the request builder is not recorded.

   The other claims check out: the period, the window, the instance set, the resolution, `collectedAtUtc` (the last response's mtime) and the sums.
9. **INFO.** `ROLES` admits TASK; the brief says MASTER or CORE.

## Conditions before the commit
- **C1.** Commit `verification/post-run/emr-ec2-cpu/` with `final-runs.json`. Without it, derive_all refuses on a fresh checkout.
- **C2.** Replacing `verification/derived/` is a separate, recorded step.
- **C3.** Stage by path, excluding unrelated dirty files.
- **C4.** The orchestrator confirms the working-tree hashes of the test files, the README and the logs against the log headers.

## Guard blocks (not worked around)
- `git -C … diff --stat`: "command not on the code-reviewer read-only allowlist".
- `grep -n … derived_output.py`: "compound, substituting, redirecting, or escaping command for code-reviewer".

## Re-review after repair round 1: **APPROVE WITH CONDITIONS** (commit-time only)
- Findings 1 to 9 are closed, each with a subtest and a killed mutant where it applies (M313 to M331).
- Logs: suite 420 OK, 329 of 329 mutants killed; pass-after 16 OK; fail-before 15 of 16 tests fail (the GOLDEN_V3 test passes against HEAD by design).
- The 34 existing outputs are byte-identical to HEAD's set, and `emr-cpu.csv` is identical to round 0. The replay INDEX is `d68055a2…`.
- INFO:
  - `observedPointSpacingSeconds` is the smallest gap, so a single missing point is not flagged;
  - `build_requests.py` is listed but not checked, by design;
  - WO-57 finding 3 stays open for emr-metrics.
- Conditions:
  - **C1:** commit the post-run collection (17 files) with `final-runs.json`;
  - **C2:** a recorded replacement of `verification/derived/`;
  - **C3:** stage by path, excluding the unrelated dirty files in phase-01, phase-14 and phase-15.

  C4 was met by the orchestrator.
- Guard block (not worked around; the reviewer used Read): `grep -n "Repair round 1" …`, "command not on the code-reviewer read-only allowlist".
