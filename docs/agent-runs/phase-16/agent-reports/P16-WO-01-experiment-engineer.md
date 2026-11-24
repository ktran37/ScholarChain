# P16-WO-01 experiment-engineer: the Phase 16 evaluation suite (condensed, rounds 1-4)

Assembled by the orchestrator from the agent's reports (2026-11-23 to 2026-11-24). Scope: `experiments/p16-evaluation/**`; the P0 freeze was staged in `target/` and placed by the orchestrator in `../verification/p0-local-preflight/`. No AWS call, no model call, no network; `evaluate-held-out` and the replays were never run.

## Round 1 (PARTIAL)

- Built `suite.json` (metric definitions written before any count, 50 input pins, benchmark version, bootstrap splitmix64 seed 16016 x 10,000, Wilson and percentile rules, factory counting rules), both manifests (experiment-manifest-v1), one script per README group, runners, tests.
- `build_manifest.py` rebuild byte-identical; `jq ... json-schema-subset.jq`: "OK" for both manifests; `run_suite.py verify-inputs`: "::ok:: 62 checks, 0 failed".
- P0 freeze: first run exit 3 ("would need redaction ({'hostName': 1})", a false match on `spark-analytics.local-checkpoint.conf`); pattern fixed with a test (fail-before "FAILED (failures=1)"); rerun "::ok:: froze 16 P0 files (+ SHA256SUMS of 1281 files)"; frozen scan for home paths, login, host, private addresses, ARNs, access-key IDs, PEM headers: no hits; `shasum -a 256 -c FROZEN-SHA256SUMS` all OK.
- `tests/run_tests.sh`: "Ran 41 tests ... OK".
- Blocked on: the held-out command (WO-01b); the held-out report lacked `byPath` and a per-pair error list; schema cannot express an offline experiment (workarounds: region us-east-1 unused, cost bound 0.01, maxTotalQueries 1).
- Guard blocks: the word "secret" in a scan pattern (dropped); a write outside its territory (builder moved into its own folder).

## Round 2

- `run_er_held_out.sh` runs exactly the WO-01b/WO-01d entry; refusals before anything runs (output dir, existing claim, call cap 114, provider, key ID, embedding provider, endpoint overrides, another sbt); exit code from the summary line; `counters.json` from `modelCallsStarted`; output sealed read-only.
- Replay rule p16-replay/2 without `--phase4-include-coauthor-pairs`.
- "Ran 48 tests ... OK".

## Round 3 (Review B findings 1-9; Review A finding 1)

- Factory repair marker p16-factory/2; retrieval strata p16-retrieval/2 (connection reported apart, pooled figures labelled); label-rule text and `selectionEffects`; false abstentions p16-answer-quality/2; rerun comparison with no absolute paths; held-out report binding p16-er/2 (only `er-held-out-report/3`); answered queries p16-performance/2 (D-r1: 58 synchronous `[200, null, null]` rows, which the old rule would have counted as errors); `notInLocalGraph` p16-evidence-check/2; replay citations; the held-out argv starts with `"set ThisBuild / bgCopyClasspath := false"`.
- Fail-before: "Ran 61 tests ... FAILED (failures=11, errors=4)"; bgCopyClasspath fail-before "FAILED (failures=3)"; pass-after "Ran 60 tests in 6.943s / OK"; final "OK (skipped=2)" (two fake-sbt tests skip while another sbt runs).
- Rebuild byte-identical; `verify-inputs` "factory.scanDigest OK 679 files / ::ok:: 62 checks, 0 failed".

## Round 4 (Review B N1)

- `classpath_check.py` (rule p16-classpath/1). Measured offline:

```
===== Compile/fullClasspath vs P0 classpath/*.cp
er p0 15 export 15 sameSet True sameOrder True onlyInP0 0 onlyInExport 0
hadoop p0 148 export 148 sameSet True sameOrder True onlyInP0 0 onlyInExport 0
spark p0 158 export 158 sameSet True sameOrder True onlyInP0 0 onlyInExport 0
allSameSet True
===== Runtime/fullClasspath vs P0 classpath/*.cp
hadoop p0 148 export 15 sameSet False ... onlyInP0 133
spark p0 158 export 15 sameSet False ... onlyInP0 143
allSameSet False
```

- `replay_local_10k.sh` uses Compile and a `classpath-check` stage before Hadoop. "Ran 65 tests in 6.640s / OK", none skipped.

## Final sha256 values

| File | sha256 |
|---|---|
| `suite.json` | `ac2fe879b6ca992e538e0517d635c3b4a3f6c580eae88c34a1fa408e66facf80` |
| `p16-evaluation.manifest.json` | `85f0fa7c32f7196dedd3d4611fcc9a925ca351572f3671404d94b81d1a93a092` |
| `p16-er-held-out.manifest.json` | `137444b7db77e66771ef1c35634149e9ba2a15a0da73c2821adcd5032cbce76f` |

The wrapper and replay scripts are not pinned by the manifests; the records' `git-sha` binds them.
