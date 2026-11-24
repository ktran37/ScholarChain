# P16-WO-03c experiment-engineer: ER field comparison, post hoc (condensed)

Assembled by the orchestrator from the agent's report (2026-11-24). Work order (routed by the orchestrator in the agent prompt): the frozen `p16-replay` comparison lists ER files as DIFFERENT from P0 with an open cause; make the orchestrator's read-only look a recorded, tested measurement. It is **post hoc**: it was defined after the replay comparison was seen, is not in `suite.json`, and changes no definition.

- `experiments/p16-evaluation/er_field_compare.py` (sha256 `5dbecc50…e8783db`) and `tests/test_er_field_compare.py` (sha256 `6ebc6c63…579d0`), rule p16-er-fields/1. It verifies the input SHA256SUMS first (1281 P0 files, 2519 replay files) and refuses private text in its output.
- Run once, exit 0, 22 s. Output: `verification/er-replay-fields/er-field-compare.json` (sha256 `85415482…42dd0db`, checked against its SHA256SUMS after placing).
- Result, the same for P0/replay-1, P0/replay-2 and replay-1/replay-2: 14 JSONL files, 5 equal raw and 9 different; 641,631 lines per side, 506,711 equal raw and 134,920 different raw; 0 lines differ outside {runId, provenance.runId, provenance.sourceVersion, provenance.inputPath}; order equal in 14 of 14; the manifest differs in runId, input.path, input.sha256 and outputs[].sha256.
- Limit stated by the agent: `provenance.sourceVersion` is derived from `input.sha256`, which differs, so this shows neither that the ER inputs were equal nor why they differ. Inputs are local-only.
- Fail-before 9 of 9 tests; after 9 of 9; 10 of 10 scratch mutants caught; `tests/run_tests.sh`: "Ran 109 tests in 46.248s OK". The orchestrator's rerun: "Ran 109 tests in 46.467s OK". `sbt check` not run (no Scala change). Guard blocks: none.
