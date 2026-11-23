# P15-WO-57 code-reviewer review (condensed by the orchestrator)

**VERDICT: APPROVE WITH CONDITIONS.**
- The code is correct.
- experiment-derive/2 bytes are preserved: 24 of 24 old data files have identical hashes, and the golden test pins HEAD.
- Raw data is untouched, only the standard library is used, and all mutants are killed.

## Findings
1. **LOW-MEDIUM, provenance (the condition).** The EMR values come from GetMetricData with `"Period": 60` and `"Stat": "Maximum"` (`experiments/pipeline/collect_pipeline.py:111-114`). Nothing in emr-metrics.csv, provenance.emrMetrics or the README says so.
   - Condition: wherever pending work is reported, state "CloudWatch Maximum per 60 s" and cite collect_pipeline.py:111-114.
2. **LOW.** For a series that is 0 throughout, firstMaxAt is the first point's time. AppsPending is 0 throughout in A3-r5 and B3, so the docs must say "0 throughout", not give a peak time.
3. **LOW.** `num()` accepts NaN and Infinity (derive_tables.py:88-89). The current raw data has none.
4. **LOW, test gaps.** None of these occur in the current runs:
   - a metrics file where every label has 0 points (fail-closed, but no test pins it);
   - one raw directory with both emr/hadoop and emr/spark;
   - repeated timestamps within one label are not refused.
5. **LOW.** A missing provenance.json in derive_all.py:225-226 would show a traceback with exit 1 instead of a clean refusal. It is not reachable today.
6. **INFO.** The non-UTC sweep skips atRaw in any CSV, while the docstring says only two CSVs. This predates WO-57.
7. **INFO.** TZ_NOTE_EMR names capacity.csv even when collected-summary.json is absent. No current run is like that.
8. **INFO.** wo57-fail-before.log contains `/Users/…` and `/var/folders/…` traceback paths. This has a precedent: the committed wo55-fail-before.log has 31 such lines. The human decides whether to commit it as it is.

## Guard blocks during the review (not worked around)
- `grep -n "def \|raise\|^RULE\|import" …/derived_output.py` was blocked as a "compound, substituting, redirecting, or escaping command for code-reviewer".
- `git grep -n "ContainerPending" -- experiments scripts load-tests` was blocked as "not on the code-reviewer read-only allowlist".

The reviewer used Read or a `git show | grep` pipe instead, within the allowlist.

## Next gate
1. The orchestrator regenerates `verification/derived/`.
2. documentation-engineer updates `docs/experiments.md` (condition 1, finding 2).
3. The human gate.

Findings 3 to 7 are optional experiment-engineer follow-ups.
