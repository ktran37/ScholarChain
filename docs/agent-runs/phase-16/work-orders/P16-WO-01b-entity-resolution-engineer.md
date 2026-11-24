# P16-WO-01b entity-resolution-engineer: evaluation-only LLM path for the single held-out run

Issued by the orchestrator on 2026-11-23. Authority: `docs/agent-runs/phase-16/prompt.md`, D2 and D2b (human, chat 2026-11-23: "Accept, with D2b", then "i can quick deploy").

## Goal

`evaluate-held-out` runs exactly once (Phase 13b H1). In that one run, the held-out pairs (114, split `/7`, FROZEN) that the rule path leaves UNRESOLVED are also sent to the model adjudicator (Claude Haiku 5.5 through the existing Anthropic client), so the report's `byPath` metrics get a real LLM row. Nothing is tuned afterwards and no output feeds calibration.

## What to build (your territory `modules/entity-resolution/**`)

1. An explicitly named evaluation-only entry, separate from every production and calibration path. The Phase 13b firewall (`AdjudicationFirewall`, `BoundedAdjudicator.firewalled`, "HELD_OUT pairs make 0 provider calls") stays in force for every other path; prove that with tests (production and calibration paths still make 0 provider calls on HELD_OUT pairs).
2. A once-only guard: the entry refuses to run without a human-written approval record path (`docs/agent-runs/phase-16/human-gate-experiment-p16-er-held-out.md`, git-tracked; amended 2026-11-23, the run goes through `scripts/run-experiment.sh`; give the exact command line of the entry in your report) and refuses a second run (the existing held-out once-only mechanism, or an equivalent you name).
3. Frozen inputs: the adjudication prompt version, model ID, thresholds and call bounds are fixed in config before the run and recorded in the report; at most 114 calls; fail-closed and abstention recorded as their own outcomes in `byPath`.
4. Fail-before and pass-after tests with test doubles only. NO real model call, no network, no credential in any test.

## Boundary you must respect

`entity-resolution` depends only on `core` (CLAUDE.md module graph). The real Anthropic client and the Secrets Manager key reader live in `rag` and `services` (`modules/services/.../er/LanguageModelAdjudicator.scala`, `batch/EntityResolutionJob.scala`, `modules/rag/.../clients/ModelClients.scala`: the key is read ONLY from Secrets Manager). Do not add a dependency on `rag` or `services` and do not edit them. Define in `entity-resolution` the interface and the evaluation entry the composition needs, and state in your report the exact services-side change (class, method, wiring, config keys) as `BLOCKED-ON OWNER: service-engineer`. The orchestrator routes it.

## Limits

- No AWS call, no model call, no network. Never run `evaluate-held-out` (WO-03 runs it once, after the human's record).
- Write only under `modules/entity-resolution/**`.
- `sbt check` must pass with real output pasted; check `pgrep -f sbt-launch` first (another agent may be running sbt: wait, do not run two).
- Report with the standard contract (STATUS ... NEXT GATE).
