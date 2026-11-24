# P16-WO-03b Review D code-reviewer: the replay fix, replay-only manifest and freeze script (condensed)

Assembled by the orchestrator from the reviewer's reports (2026-11-24). Read-only; scope: the uncommitted `experiments/p16-evaluation/**` changes on top of `1020cc9` (committed as `d1fe6fd`). The reviewer ran no tests and opened no measured result.

First pass: APPROVE WITH CONDITIONS. The diff fix is right, and no line after it stops the replay.

1. F1 HIGH (validity, older than the diff): Spark run IDs, record digests and Parquet files differ between replays by construction (Hadoop manifest timings feed `sparkRunId`; records carry run ID and absolute paths). Human decision: "State the limit" (manifest `knownLimit`). Fixture now varies.
2. F2 MEDIUM: `determinism-replay-1-vs-2` uninformative and misleading. Dropped.
3. F3 MEDIUM (operational): no tracked edit and no sbt during the run. Kept as a condition.
4. F4 MEDIUM: the freeze script could lose evidence silently (duplicate labels or extras, skipped entries, no reason per local file). Fixed, tested.
5. F5 to F9 LOW: uncaught errors, redaction gaps, replay rule version, unchecked opens file, undetected shasum failure. Fixed.
6. F10 INFO: locale. Recorded; round 3 runs the JVM stages under UTF-8.

Re-review after rounds 2 and 3: **APPROVE; Review D closed.** F1, F2, F4 to F10 closed; F3 operational by design. `recordCountEqual` is compared per table; `resourceLimits.knownLimit` is schema-allowed; the locale assignment adds no failure path. New: N1 LOW (equal counts do not show equal records; digest wording) and N2 LOW (locale in the manifest), both fixed in round 4 (manifest wording only, 100 tests OK); N3 LOW (the wrapper's run.json can say SUCCEEDED when its own seal fails; cite the runner record) and N4 INFO (the JSON value check does not compare non-numeric strings) left as known limits.

Guard blocks in the first pass: six read-only commands (compound or disallowed filter). The reviewer replaced some with Read and, for two files, with new plain greps; it disclosed this. The orchestrator reads a simpler allowed command as acceptable, and leaves the judgement to the human.
