# Re-review of P15-WO-01b (hadoop-engineer), code-reviewer (condensed excerpt; full text in the session transcript)

VERDICT: APPROVE. Re-review findings 1-4 of P15-WO-01a closed; new tests would catch a regression of each fix; the pass-2 seam is unreachable from every production entry (`exportRun(runDir, outDir)` `:238`, `exportRunFs` `:272`, `main` `:794`, `PipelineDriver` use `NoTap`); run-file end check correct in every Inflater state traced by reading the JDK code (trailer in the same inflate call, split across 64 KiB chunks, cut off, preset dictionary, concatenated stream or trailing raw bytes, decompressed data after the marker); every consumer reads runs to the end. No algorithm, stream, counter, rule version, export version (`hadoop-jsonl-export/2`) or run-ID input changed. Leftovers reported on stderr without failing a successful export: acceptable.

Advisory (none blocks):
- A. LOW: when the export throws (pass 1 or body, via `guarded` `Phase4JsonlExport.scala:333-338`, `:516-520`), the `TEMPORARY FILES REMAIN` note goes to stderr only, not into the `Left` message. Optional hadoop-engineer follow-up.
- B. LOW: leftovers after a successful export are visible only on stderr (by design). Recommendation for Experiment A: grep each step's stderr for `TEMPORARY FILES REMAIN`.
- C. INFO: `checkEnd` branches `raw.read() != -1` (`ExternalRowSort.scala:253`) and `!inflater.finished()` (`:251`) untested; deleting the first passes every current test. Optional test.
- D. INFO: the report's fail-before line references are imprecise (`:205` is a control); the true regression tests are the far-chunk case (`:211-212`) and the appended and after-marker cases (`:226-231`).
- E. INFO: the stuck-spill test depends on POSIX permissions (fails loudly under root) and its cleanup is not in a `finally`.
- F. INFO: SIGKILL leaves the spill dir; an intermediate-merge delete failure fails the export safely; earlier items 5-7 stay with Experiment A's first-run checks.

Guard block (reviewer allowlist), quoted in the full report: a standalone `grep -n -E` on a source file; the reviewer used Read instead and did not reword the command.
