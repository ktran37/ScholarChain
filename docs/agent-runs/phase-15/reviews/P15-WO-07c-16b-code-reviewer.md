# Re-review of P15-WO-07c (experiment-engineer) and P15-WO-16b (infra-engineer), code-reviewer (condensed excerpt; full text in the session transcript)

VERDICT: APPROVE WITH CONDITIONS. P15-WO-16b renderer: APPROVE (F6 closed: every case of `cloud-config-render/1` refused, only the seven tokens replaced, template must be tracked and equal to HEAD, `--out` absolute and gitignored or outside, mode 600, create-only, only sha256 values printed). P15-WO-07c: F1 (retry rule cannot slip a real change: only `A` status for `experiments/p15-*/manifest.json` of the same experiment, token-exact command after stripping the four free flags, same bounds, new outputDir) and F2 (never writes 0 for an unrecorded withheld count) CLOSED; F3 PARTIAL.

Findings:
1. MEDIUM (experiment-engineer; blocks A1 unless fixed or accepted before the commit): the ledger scans only `target/experiments/*/raw-run-*` while the retry rule accepts any new outputDir under `target/experiments/<id>/`, so a retry with outputDir `.../run-01` is invisible to the vector ledger and B's cap could push the total past 10,000. Fix: require the retry outputDir to match `OUT_RE` and have `run_dirs` include every run record's outputDir; test and mutant.
2. MEDIUM-LOW (before C): a C or F run without `summary.json` counts 0; count the upper bound from argv (`--count` for C, 3 for F).
3. LOW-MEDIUM (before C): C counts messages accepted, not sent; use max(written, messagesSent).
4. LOW (usability): a second retry of one stage can be refused (two unchanged originals); README `raw-run-02` vs `<id>-r2/raw-run-01` mismatch.
5. LOW (accepted by README statement): `sbt clean` would remove run records and raw dirs together, so the missing-raw-dir refusal catches only partial loss.
6. INFO: raw `loader.counters` keeps BatchMain's 0; cite the combined top-level `vectorsWithheldByCap`.
7. INFO: a writing pass without the withheld counter gives JSON null, not "not recorded".
8. INFO (infra): the renderer prints sha256 values but not the HEAD commit; `skip-worktree` could hide a template edit; the staged-object link is a human check plus the A3 record.
9. LOW process: experiment-engineer's disclosed python heredoc edit (no prior block).

Guard blocks (reviewer allowlist; quoted in the full report): six; one plain `grep -e` rerun after the guard read a regex `|` as a pipe, disclosed for the human.
