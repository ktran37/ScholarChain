# P15-WO-01b hadoop-engineer (condensed excerpt of the final report; full text in the session transcript)

STATUS: DONE. `sbt check` exit 0 (1552 s; 1000/814 (1 skipped)/83/101/245/333/426/349/1317/127, 0 failed; log `scratchpad/wo01b-sbt-check.log`, 0 `[error]` lines, "Recorded passing gate"; the Stop gate passes, checked by the orchestrator). Paths `modules/hadoop/**` only.

- Item 1: package-private `Pass2Tap` / `NoTap` seam (every production entry passes `NoTap`); tests: a changed value in `works.jsonl` and a dropped row in `selected-works.jsonl` on pass 2 each give `Left`, no `export-manifest.json`, an empty output dir; identity-tap control gives `Right`. Shown sensitive by mutation (check disabled: the test fails at `Phase4JsonlExportSpec.scala:549`; mutation reverted).
- Item 2: `RunReader.checkEnd()` after the end marker requires decompressed EOF, a finished inflater, and no further raw bytes, so the Adler-32 trailer is always verified. Fail-before: flipped trailer byte and trailing byte returned `Right` on the old code (`ExternalRowSortSpec.scala:205`, `:220`).
- Item 3: `ExternalRowSort.release()` attempts every delete and returns leftovers; `close()` throws one `IOException` naming them; `withPrepared` reports `TEMPORARY FILES REMAIN: ...` (in the `Left` message on failure; on stderr on success, export not failed; on stderr then rethrow on exception); `ExportHeapProbe.runChild` deletes its scratch dir. Fail-before at `ExternalRowSortSpec.scala:245`, `Phase4JsonlExportSpec.scala:599`, `:619`.
- Item 4: scaladoc (lines 31-37, 45-52) and `modules/hadoop/README.md` Memory paragraph aligned with tested behaviour (comment only).
- Item 5: standalone re-export of run `run-7a6c2d581998bf286138ebe84007a7e8` on the final code; `cmp` of all five files against `target/local-pipeline/20261120T175603Z/phase4-jsonl/`: 5/5 IDENTICAL, re-checked independently by the orchestrator.
- Fail-before runs: unfixed code 36 tests / 5 failed; item-1 mutation 36 / 2 failed; final 36 / 0 (logs `scratchpad/wo01b-failbefore.log`, `wo01b-mutation.log`, `wo01b-after.log`).
- No algorithm, stream, counter, rule-version, export version (`hadoop-jsonl-export/2`) or run-ID change. No guard blocks.
- Assumptions for the reviewer: leftover temp files on a successful export are reported on stderr without failing the export; a second `close()` retries only leftovers.
- Leftover test temp dirs (`jsonl-spill-stuck-*`, `ext-sort-close*` under the OS temp dir) from the deliberate fail-before runs; harmless, optional human removal.
- Open by nature (review items 5-7): EMRFS probes, sort keys via `*-site.xml` on EMR, pre-change runs without frameworkCounters: covered by Experiment A's first-run checks.
