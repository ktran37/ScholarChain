# P15-WO-01b (hadoop-engineer): advisory findings from the P15-WO-01a re-review

Owner: hadoop-engineer. Paths: `modules/hadoop/**`. Input: `docs/agent-runs/phase-15/reviews/P15-WO-01-code-reviewer.md`, section "Re-review of P15-WO-01a". Queued after P15-WO-04 and P15-WO-05 (one Scala writer at a time); must land before Experiment A so the EMR evidence is of the final code.

## Do

1. Finding 1: a package-private seam so a test can make pass 2 differ from pass 1; assert `Left` and no `export-manifest.json`.
2. Finding 2: after the run-file end marker, read until EOF and fail on any extra byte, so the zlib trailer is always verified; test a flipped byte and a trailing byte.
3. Finding 3: `ExternalRowSort.close` attempts every delete and reports leftovers instead of stopping at the first failure; `withPrepared` reports them; the heap probe cleans its tmp dir.
4. Finding 4: align the scaladoc at `Phase4JsonlExport.scala:31-34, 45-46` with the README and tested behaviour.
5. Byte identity again on the final code (`cmp` of all five files against `target/local-pipeline/20261120T175603Z/phase4-jsonl/`).

## Do not

No algorithm, stream, counter or run-ID change; no AWS call. sbt in the foreground, `pgrep -f sbt-launch` first; finish with `sbt check` and paste the real summary. Structured report contract.
