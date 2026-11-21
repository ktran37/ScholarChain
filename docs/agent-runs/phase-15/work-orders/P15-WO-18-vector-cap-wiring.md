# P15-WO-18 (three owners in parallel): wire the loader's `--vector-cap` through services, the batch script and the A4/B4 manifests

Source: `agent-reports/P15-WO-15-storage-engineer.md` (BLOCKED-ON OWNER). storage-api/storage carry `LoadSettings.vectorCap: Option[Int]`, `LoadReport.vectorsWithheldByCap`, `LoadReport.vectorCap`, rule `vector-cap-v1`, `LoaderRuleVersion = "storage-loader/12"` (uncommitted, full `sbt check` passed 2026-11-21 00:16).

## service-engineer (`modules/services/**`)

In `modules/services/src/main/scala/org/scholarchain/services/batch/BatchMain.scala` `LoaderFamily`: (a) `ArgSpec("--vector-cap", required = false, range = Some((1L, 100000L)))`, no default, passed as `vectorCap = args.get("--vector-cap").map(_.toInt)`; (b) batch_run counters `vectorsWithheldByCap` (always) and `vectorCap` (the cap, or absent when no cap: never 0 for "no cap"); (c) the `--max-vectors` doc says per-pass budget; (d) BatchMainSpec tests (flag passed through, counters present, out-of-range refused, no flag = unchanged), with fail-before. Module-scoped tests only (`sbt services/test`); do NOT run the full `sbt check`: the orchestrator runs one after this work order and P15-WO-17 (spark-engineer, `modules/spark/**`, running at the same time; avoid two sbt runs at once: check `pgrep -f sbt-launch` plus `lsof -a -p <pid> -d cwd`, wait and retry).

## infra-engineer (`scripts/**`)

`scripts/run-batch-task.sh` (about lines 33 and 183): add `"--vector-cap":{"min":1,"max":100000}` to the loader argument spec, with a test (accepted in range, refused outside), fail-before; offline checks (`scripts/test/run-all.sh`, shellcheck, mutants for the new check). Edit/Write only.

## experiment-engineer (`experiments/**`)

A4 and B4 loader manifests pass `--vector-cap <cap>` (A 1,000; B the pre-flight value, at most 8,600) together with `--max-vectors` at least the cap; the collectors read `vectorsWithheldByCap` and `vectorCap` from the batch_run counters (no longer "expected per P15-WO-15"); `next_record.py` and the pre-flight use `--vector-cap` as the run's vector total. Tests and mutants updated; rerun `run_tests.sh --mutants`; re-validate the manifests.

## All

Offline, no AWS. Never touch the test marker. If the Stop hook blocks you because another agent's Scala change is pending, run in the foreground `python3 -I /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/f0ab18b3-b94c-4ac6-bfc7-f1f7e7f229c3/scratchpad/wait_gate.py 570` (read-only; repeat up to 8 times) and then stop. Structured report contract.
