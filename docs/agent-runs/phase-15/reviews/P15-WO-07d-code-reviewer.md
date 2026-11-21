# Re-check of P15-WO-07d (experiment-engineer), code-reviewer (condensed excerpt; full text in the session transcript)

VERDICT: APPROVE. Findings 1, 2, 3, 4 and 7 of `reviews/P15-WO-07c-16b-code-reviewer.md` CLOSED; nothing reviewed blocks the A1 record. Carried for the human gate (not new): finding 5 (accepted by README statement), 6, 8, 9.

- 1 CLOSED: retry outputDir must match `OUT_RE` and its own `target/experiments/<id>/` (`stage_run.py:269`, `:59`); `run_dirs` also counts every run record's outputDir (`sc_vectors.py:58-63`); M56, M57 killed.
- 2 CLOSED: C/F without `summary.json` count `--count` / 3 from run-context argv (`sc_vectors.py:110-117`); M59.
- 3 CLOSED: C counts max(written, messagesSent, accepted) (`sc_vectors.py:101`); M60.
- 4 CLOSED: retries `-r<N>` compared with the canonical manifest only (`stage_run.py:250-258`); README retry form matches; M58.
- 7 CLOSED: null or missing withheld counter "not recorded" (`sc_summarize.py:462-463`, `combine_stages.py:63-71`, `writing_pass`); M61.
- N1 LOW (README only, fails closed): a failed A1 restart "with `--attempt 2`" works only if all four A retry manifests are committed before rerunning A1 (`--attempt` is not a free flag); the README should say so.
- N2 INFO: a malformed `--vector-cap` or `--count` in argv raises a Python error rather than `ExperimentError`; the ledger still fails closed.

Evidence read: `scratchpad/exp-tests-07d-final.log` (119 tests OK; 59/59 mutants), newer than every reviewed file. Guard blocks (reviewer allowlist), quoted in the full report; one own error (`git diff --no-index`), denied, disclosed.
