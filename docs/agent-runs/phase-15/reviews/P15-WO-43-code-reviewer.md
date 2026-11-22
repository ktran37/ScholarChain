# P15-WO-43 code-reviewer: ER overflow fix (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**.

Scope (read-only): the fix for B2's `in-memory resolution failed: NegativeArraySizeException`. It covers:

- chunked UTF-8 encoding and hashing in `run/LargeText.scala`, and where it is wired in;
- the richer refusal detail;
- `ResolveEntry.Version` `/2`;
- the new tests.

## Conditions

- **C1.** `sbt check` passes, with its real output pasted.
  - Orchestrator: see `verification/test-logs/sbt-check-er.log`.
- **C2.** The size test in `LargeInputOverflowSpec` ran and was not skipped.
  - Orchestrator: cleared. In `verification/test-logs/p15-wo-43/er-test2.log`:
    - line 119: `LargeInputOverflowSpec finished: 0 failed, 0 ignored, 6 total 4.239s`;
    - the only skipped test is at line 363: `==> s org.scholarchain.entityresolution.review.QueueSplitSpec.queue-only partition reproduces every pair of the frozen split manifest skipped`. It is an existing test that P15-WO-43 did not touch.

## Findings (most severe first)

1. **LOW: the refusal detail can now carry text derived from the input.**
   - `ResolveEntry.scala:200-201` appends up to 120 characters of `root.getMessage`. Services cuts this to 300 characters (`EntityResolutionJob.scala:365`) and writes it to the batch_run log line.
   - JDK or Scala messages can include internal IDs or DBLP field text, for example `key not found: <key>` or `For input string: "..."`. They hold no secrets and no file paths.
   - This departs from the services rule that messages are fixed texts (`EntityResolutionJob.scala:773-774`). The data is public bibliographic data.
   - Decision needed: the human accepts this, or asks entity-resolution-engineer to keep only the exception class and stack frames.
   - Cosmetic: U+2028 and U+2029 are not replaced, and `.take(300)` can split a surrogate pair.
2. **LOW, advisory, outside ER: services decode limit.**
   - `EntityResolutionJob.scala:545` decodes with `new String(b, UTF_8)`. On JDK 17 that is limited to 1,073,741,823 characters when the file has any non-Latin-1 character.
   - B2's largest file is 812,970,409 bytes, so B2 is safe.
   - Owner: service-engineer.
   - core `Hashing.textHash` is unchanged (owner: domain-engineer). No ER call on B2's path still passes it a large text.
3. **LOW, informational: unbounded chunk extension.**
   - `LargeText.chunkEnd` (line 39) keeps extending a chunk while it ends on a high surrogate, with no upper bound.
   - Only a run of 715,827,883 or more unpaired high surrogates would overflow. That cannot happen with real data; B's export has 10 non-Latin-1 characters.
4. **LOW: the tests are credible.**
   - `fail-before.log`: 4 of 6 tests fail against the reverted code, including the size test (`NegativeArraySizeException: -2147483647`).
   - `LargeTextSpec` checks chunk sizes 1 to 7 on surrogate and byte-width edge cases, plus 300 random strings, against `getBytes` and `Hashing.textHash`.
   - The size test needs 3 GiB and calls `assume` below that. The ER module has no `-Xmx`, so the size test relies on the forked JVM's default heap, which is a quarter of RAM. The C2 note above covers this.
   - Minor: the over-bound output path had no separate fail-before run.
5. **INFO: chunked output is byte-identical to the whole-text calls.**
   - No surrogate pair is split. An unpaired surrogate becomes `?` in both versions.
   - `a-before.sha` and `a-after.sha` are identical for all 15 files, including `manifest.json`.
6. **INFO: the gold-set firewall and the match policy are untouched.**
   - `IndependenceSpec` adds `run/LargeText.scala` to the matching-side list, which puts it under the leakage checks.
   - There are no policy, threshold, feature, clustering or adjudication changes. The only Resolver change is `sha` (`Resolver.scala:119-120`).
7. **INFO: memory.**
   - Local B resolve: 13.2 GB max RSS. The live set after garbage collection is at most about 6.7 GB, against the task's 24,159,191,040-byte heap.
   - The services path at B's size was not run. Restarting B will exercise it.
8. **INFO: provenance.**
   - `ResolveEntry.Version` `/2` and `LargeText.Version` `/1` appear in no output manifest, which agrees with finding 5.
   - Every change is inside `modules/entity-resolution/**`.
   - At commit time, stage the 3 untracked files by path.

## Commands blocked by the guard (reported, not worked around)

The reviewer used Read instead.

- `git grep -n "runInMemory\|take(300)\|textHash\|getBytes" -- modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala`
  - Blocked as a compound or escaping command for code-reviewer.
- `git grep -n "ResolveEntry.Version"`
  - Blocked: not on the code-reviewer read-only allowlist.

## Next gate

1. The orchestrator confirms C1.
2. The human decides on finding 1.
3. Commit, staged by path.
4. Plan and deploy.
5. Restart B from B1 at attempt 8.
