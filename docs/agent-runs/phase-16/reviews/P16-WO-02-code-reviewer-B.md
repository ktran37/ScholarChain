# P16-WO-02 Review B code-reviewer: suite, label rule, P0 freeze, WO-01c re-review (condensed)

Assembled by the orchestrator from the reviewer's report (2026-11-23). Read-only.

VERDICT: APPROVE WITH CONDITIONS.

Gate 1 holds: the E labels are produced by a fixed rule from DBLP records (`experiments/retrieval/build_queryset.py`); no label comes from the answer prompt or any model output. WO-01c findings 1, 4 and 5 are resolved (by reading). The P0 freeze is clean in every file read.

Conditions before commit 1: findings 1 and 2 (definition changes, so `suite.json` and both manifest sha256 values change), findings 4, 5, 6, the text fix in 3, and the decision in 10. Findings 7, 8, 9 may be documented limitations.

1. MEDIUM `factory_metrics.py:73, :167` (`suite.json:690`): `R_REPAIR` contains `update` and matches whole file names; `p13b-b1-dependency-updater-report.md` and two others count as repairs (dependency-updater M1 null, M5 over-counted).
2. MEDIUM `build_queryset.py:374-378` with `modes.py:152-154`, `retrieval_metrics.py:123-127`: connection-form labels are the question's two subjects with substring relevance, so connection questions (p01..p08, c02) are near-true by construction and are pooled into the graph-style and all strata (`retrieval_metrics.py:182-187`). Separate strata; describe as "the subjects' evidence was retrieved".
3. LOW (gate 1 disclosure): question selection depends on system behaviour (rule /4 resolver-resolvable names and passed forms, smoke controls; rule /5 loaded vector targets); labels stay rule-derived; `suite.json:51` wrongly says "DBLP records only". Carry into threats to validity.
4. LOW `answer_quality.py:195`: designed "likely abstain" text-style questions counted as false abstentions in the headline.
5. LOW `run_suite.py:119-120`: absolute paths in `run.json` and `RUN-SHA256SUMS` make the D8 rerun comparison never identical.
6. LOW `er_summary.py:88-90`: `splitManifestBound` computed but not enforced; no schema-version check; loose `find_key("errors")`; `/2` citations at `suite.json:390`, `er_summary.py:97`.
7. LOW `performance.py:103`: a missing `jobState` treated as SUCCEEDED.
8. LOW `evidence_checks.py:215, :133-150`, `answer_quality.py:111-114`: GRAPH_PATH hops and identifier checks through the 9 model-adjudicated pairs counted invalid.
9. LOW (provenance) `replay_local_10k.sh:11-16`: cites a P0 report and round-2 text not saved under `phase-16/`. The key flag is supported by the evidence (P0 ER `input.lines` 518,867; pair candidates left out).
10. LOW `suite.json:680`: the factory scan set includes the untracked `phase-15/README.md` and `phase-15/approval-records-index.md`; commit both in commit 1 or remove them before the final rebuild.
11. INFO `retrieval_metrics.py:64`: binary nDCG's ideal ranking uses only retrieved relevant items; keep the "extra" label prominent.

Sound by reading: groups 1-7 against README Phase 16 and D2-D8; graded nDCG not applicable, OpenSearch MISSING; inputs pinned by sha256; no label parsed by the suite; bootstrap (splitmix64, seed 16016, 10,000 resamples), Wilson, nearest-rank percentiles; create-only, read-only outputs; `run_er_held_out.sh` refusals and bounds; WO-01c findings 1, 4, 5.

Risk noted: the P0 raw tree and `target/spark-config/application.conf` live only in gitignored `target/`; run `sbt clean` only in the fresh clone.

Guard blocks (4, quoted in the reviewer's report): two commands not on the code-reviewer allowlist (`git -C ... log`, `git ls-files`) and two refused as compound or escaping; each replaced by a plain allowlisted command.

Re-review 1 (2026-11-24): APPROVE WITH CONDITIONS. Findings 1-9 FIXED, each with a fail-before test; Review A finding 1's argv change correct. New N1 MEDIUM: the replay exported `Runtime/fullClasspath`, P0 used `Compile`; N2 INFO: absent IDs get no verdict (WO-04: unverified).

Re-review 2 (2026-11-24): APPROVE; Review B closed. N1 fixed: `Compile` equals P0's three classpaths (15/148/158 entries, same set and order), `Runtime` lacks the Provided jars; `classpath-check` stage before Hadoop; 65 tests OK. INFO: order reported, not enforced.

Routed (2026-11-23): findings 1-9 to experiment-engineer (WO-01 repair round 3); finding 9's saved reports by the orchestrator (`agent-reports/`, `reviews/`); finding 10 to the human; findings 3, 8, 11 to WO-04 threats to validity.
