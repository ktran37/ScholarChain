# P16-WO-01 experiment-engineer: the Phase 16 evaluation suite

Issued by the orchestrator on 2026-11-23. Authority: `docs/agent-runs/phase-16/prompt.md` (decisions accepted by the human in chat on 2026-11-23). Read the prompt first; D1-D12 and D9b are the specification. This work order BUILDS the suite; it does NOT run the evaluation (that is WO-03, after review and the human's signed record).

## Build, under `experiments/p16-evaluation/` (your territory)

1. `manifest.json`: suite ID and version; one section per README group 1-7 (D2-D8) naming each metric, its exact definition, its input (path and sha256 of the frozen Phase 15 file, or the P0 file), and its output file; the benchmark version (E query set `experiments/p15-e-retrieval-modes-r2/queryset.json`, rule `experiment-queryset/5`, sha256; ER gold set and split `/7` by their manifest sha256); the counting rule for each of the eight factory metrics (D7), written before any count; the bootstrap settings (seed, resamples) and the Wilson interval rule; cost bound $0 (no AWS, no model call).
2. Scripts (Python 3 standard library, run with `python3 -I`, deterministic, write-new-only output dirs, no network):
   - retrieval metrics from the frozen E-r2 lists (D4): Recall@K, P@K, MRR per mode, bootstrap intervals; graded nDCG "not applicable"; binary nDCG labelled as an extra;
   - answer-quality checks on the 42 frozen E-r2 answers (D5): claim support, edge/path/publication validity, identifier and number accuracy, contradiction rate, abstention quality; plus an empty human rating sheet (1-5 usefulness and clarity) for the answered questions;
   - graph correctness (D3) on the local 10k Spark output named by `target/p16-local-preflight/SHA256SUMS`: referential integrity, duplicate, orphan and edge-support rates; the list of existing Spark module tests for degree, components, paths, communities, bridges, k-core (cite test names and paths, do not copy); a seeded sample of 20 E-r2 evidence items for the provenance audit;
   - performance and elasticity tables (D6) from the frozen Phase 15 C, C-r2, C-r3, D-r1, F, B1 and B3 data: throughput, p50/p95/p99, errors, scaling delay, recovery time, estimated cost; the spread across repeated runs;
   - factory metrics counter (D7) over `docs/agent-runs/**`, read-only;
   - a determinism comparer for the two extra local 10k replays (D8) against P0.
   - For ER (D2), the suite only CALLS the existing `evaluate-held-out` once in WO-03; do not run it now and do not add any calibration path. Coverage and unresolved rate come from A2-r5, B2 and P0 counters.
3. Tests for every script (fail-before and pass-after where it fixes behaviour; fixtures under `experiments/p16-evaluation/`), runnable offline.
4. Freeze the small P0 files into `docs/agent-runs/phase-16/verification/p0-local-preflight/`: `manifest.json`, `hadoop/compare-phase15.json`, `spark/compare-phase15.json`, `stage-times.json`, the `logs/` stdout and stderr trimmed, `spark/config/derivation.diff`, and `SHA256SUMS` of the full 1.7 GB tree (the raw output stays in `target/`). Check that nothing frozen holds an account ID, ARN, secret or local home path; redact and record the redaction rule. (The orchestrator assigns this one path to you for this work order.)

## Amendment (2026-11-23, README experiment rules)

Two manifests, each valid against `scripts/experiment-manifest.schema.json` and run through `scripts/run-experiment.sh`: `p16-evaluation` (offline suite; you run it in WO-03) and `p16-er-held-out` (the single held-out run with the D2b LLM path; the human runs `--execute`, you do the dry run, collect and freeze). Each records the benchmark version, commit SHA, configuration, resource and cost limits, start and end times, Region where AWS is used and run IDs. The held-out command comes from WO-01b; leave it as a marked placeholder until then. A schema or script gap is `BLOCKED-ON OWNER: infra-engineer`; do not edit `scripts/**`. The section below is superseded: D2b is no longer on hold.

## Open item (superseded)

D2b (an LLM row for the held-out run) is ON HOLD. Make the ER part of the manifest work without it: the `byPath` LLM row is reported as missing data unless the human later decides otherwise.

## Limits

- No AWS call, no model call, no network. No credentials.
- Write only under `experiments/p16-evaluation/` and `docs/agent-runs/phase-16/verification/p0-local-preflight/`. Do not touch `modules/**`, `scripts/**`, `infra/**`, `docs/` outside that path, or `target/p16-local-preflight/` (read only).
- Never run `evaluate-held-out` (exactly once, in WO-03, after the human's record).
- Run `sbt check` only if you change anything sbt builds; otherwise say so. Run the suite's own tests and paste the output.
- Report with the standard contract (STATUS ... NEXT GATE), with real command output.
