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

## Round 5 (after commit 1: the minimal held-out environment)

- New `held_out_env.py` (rule p16-held-out-env/1): derives the ten `SCHOLARCHAIN_*` values of the entry's allowlist (WO-01d round 2) and fails closed (exit 2) on disagreement. The wrapper runs `env <the ten values> sbt ...` and refuses (exit 2, names only) any inherited `SCHOLARCHAIN_*` or an unset `AWS_PROFILE`; `--print-env` prints the ten non-secret lines. The command line is unchanged.
- Fail-before "Ran 68 tests ... FAILED (failures=2, errors=2)" (`--print-env` unknown; the old wrapper refused); pass-after "Ran 68 tests in 6.844s / OK"; rebuild byte-identical; both manifests "OK".

## Round 6 (Review C findings 1, 3, 4, 5)

- F1: the text states that the Java SDK has no sts, sso or signin module, so the human exports short-lived environment credentials (`aws configure export-credentials --profile <own apply profile> --format env`) from a principal allowed GetSecretValue on the key store (not `ScholarChainReadOnly`); the wrapper refuses an unset `AWS_ACCESS_KEY_ID` by name. F3: refuses an inherited `AWS_ENDPOINT_URL*` by name. F4: wording says 4 values are read from files and 6 are constants. F5: `held-out-env.json` (rule p16-held-out-env/2) written into the output before the run. A tripwire fake `sbt` is first on PATH in every refusal test.
- Fail-before "Ran 68 tests in 13.725s, FAILED (failures=1, errors=1)"; pass-after "Ran 68 tests in 6.965s, OK", none skipped. Orchestrator rerun: "Ran 68 tests in 7.093s / OK / ::ok:: Phase 16 suite tests passed".
- Incident (about 04:27 local): in the round-6 fail-before run, the `AWS_ACCESS_KEY_ID` refusal case met the old wrapper, which did not refuse, and no fake `sbt` was on PATH, so the real `sbt ... evaluate-held-out-llm` ran once with the ten allowlist values, `AWS_PROFILE=test-profile-name` (no such profile) and no access values. sbt exit 1; its output was deleted by the test's tearDown (the sbt global log holds only the Exec line). No claim and no evaluation record existed. code-reviewer confirmed by code reading that the precheck refuses on the missing evaluation approval record before any client, key read or claim, and entity-resolution has no AWS dependency (`reviews/P16-WO-02-code-reviewer-C.md`). The tripwire prevents a repeat.

## Final sha256 values (round 6; earlier values void)

| File | sha256 |
|---|---|
| `suite.json` | `3a730617400d20048bdf315ab937b696c355797d04bbb4efa05f9a89a1f9b17a` |
| `p16-evaluation.manifest.json` | `3a15bbbac9cc5f31fd11549ecc3211b0804dfd8e22921abd2aa9a16041cc4da9` |
| `p16-er-held-out.manifest.json` | `7b999e0d24299dd827cb27586e9bc7c9e5966383aa00a70b4058cf06fee0653d` |
| `run_er_held_out.sh` | `abeefbc7b2eb8e0821fe1b8e71cd61ac10b5801d7826f25d524daa2425f6b5f1` |
| `held_out_env.py` | `a726cae4c7d996966bb9f41b914be473e9d2c1b0bd9761b9e740b93bdcd13bb7` |

The wrapper and replay scripts are not pinned by the manifests; the records' `git-sha` binds them. `p16-evaluation.manifest.json` carries the `suite.json` sha256 twice (checked by the orchestrator).
