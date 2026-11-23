# P15-WO-54 code-reviewer: storage follow-ups (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**.
- The code change is correct, and nothing on the COMPLETED path changed.
- The mutant is killed, and the fail-before and pass-after evidence is sound.
- Keeping `storage-loader/14` matches the project's rule-version convention.

## Condition, closed by the orchestrator

- **C1 (sha256).** The hashes of the 6 storage files must match the `sbt-check-wo54.log` header. The orchestrator checked all 6 with `shasum -a 256`, and all 6 are "OK" (`verification/test-logs/wo54-orchestrator-evidence.log`):
  - RunLoader `a6d3b08a…6716`
  - NeptuneLoad `2629816a…6682`
  - LoadModel `b2111ec6…3886`
  - NeptuneParallelismSpec `15676128…3967`
  - RunLedgerCreateSpec `182f54df…a393`
  - NeptuneFailureEdgeSpec `10624860…f283`

## Checks

1. **No rule-version bump: acceptable.**
   - The convention (`LoadModel.scala:21-140`) is to bump when what a pass writes changes. P15-WO-41 (`:96-98`) is a stronger precedent with no bump.
   - WO-54 changes only the throwing-builder path. For every input that does not throw, all writes are byte-identical, and no known input throws.
2. **Correctness.**
   - `emit` by name (`RunLoader.scala:121-123`) evaluates the line once, inside the try.
   - `NonFatal` still lets `InterruptedException` through, so `releasedWhenStopped` is unaffected.
   - All three `logFailure` call sites (poll, `failedBefore`, late sweep) get the fix.
   - The new parameter's type matches `NeptuneFailure.event`. BatchMain passes 4 arguments, so it uses the default.
   - services and tests/adversarial recompiled and passed.
   - The COMPLETED branch is untouched, and `NeptuneFailureEdgeSpec` test 4 pins it.
3. **Comments: accurate, and the caveat is stated.**
   - They match `b4-diagnose` (LOAD_CANCELLED_DUE_TO_ERRORS, OUT_OF_MEMORY_ERROR, totalRecords 61752, insertErrors 2, Researcher/part-00000.csv, /13).
   - They match `b4-rerun` (both Neptune steps LOADED at v10, run COMPLETED at v228).
   - The class-change caveat appears in both files.
   - The test-1 doc is correct: HEAD line 100.
4. **Tests: adequate.**
   - The mutant is killed at `NeptuneFailureEdgeSpec.scala:162` (version 1→2). RunLoader `a6d3b08a…` before, `5e6e85c6…` as the mutant, and `a6d3b08a…` after the restore.
   - Fail-before fails exactly the two builder-throws tests (Total 10, Failed 2, exit 1). The variant is described fairly.
   - Pass-after: 25/25, exit 0.
   - RunLedgerCreateSpec pins the WO-48 F1 cases against `RunLedger.scala:175-200` and `ConditionalPut:41-43`.
5. **`sbt check`.**
   - The header and footer are complete: 01:18:48Z to 01:45:45Z, exit 0.
   - 9 module totals, all Failed 0. Storage went from 404 to 414 (+10) and every other total is the same as WO-50.
   - VersionLedgerSpec 127/127. The passing gate was recorded.

## Findings (LOW / INFO, none blocking)

1. **LOW: incomplete citation.** "At LOW on a `db.r6g.large` instance" (`NeptuneLoad.scala:436-438`, spec 17-18) cites only `b4-rerun/`, and those files do not name the class or the parallelism. The support is `run-status.md:479-497` and commits `c7886db`/`eb18836`. Optional fix for storage-engineer: also cite run-status.
2. **INFO: missing context.** The completed load was a RESUME at LOW of a set first partly loaded at MEDIUM on t4g. Rerun pass 1 also recorded a nodes failure `3652c5e4…` (LOAD_FAILED, no log); run-status attributes it to the class change, which is an inference. The existing caveat covers this.
3. **LOW: wording in the LoadModel note** (`:136-139`). "Crash after the failure step was written" is not true on the unrecordable path. Suggested: "for any input that does not throw, nothing a pass writes changes." This does not change the no-bump judgement.
4. **INFO:** the mutation run covered only the 4 named classes, not the full storage suite.
5. **INFO:** the throwing builder is tested on the poll path only. Late-sweep and `failedBefore` share `emit`.
6. **INFO:** the test seam is a public constructor parameter. Optional: a `private[load]` auxiliary constructor.
7. **INFO:** WO-53's Python files changed after the `sbt check` started. They are outside sbt; C1 covers the storage files.

## Guard blocks (reported, not worked around)

The reviewer used Read for these.
- "compound, substituting, redirecting, or escaping command for code-reviewer", twice: a grep with `\|`, and a grep with `^1\.`.
- "command not on the code-reviewer read-only allowlist" for `wc -l …/sbt-check-wo54.log`.
