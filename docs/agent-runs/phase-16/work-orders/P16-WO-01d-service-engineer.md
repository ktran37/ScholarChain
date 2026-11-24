# P16-WO-01d service-engineer: services entry for the evaluation-only held-out LLM run

Issued by the orchestrator on 2026-11-23. Authority: `docs/agent-runs/phase-16/prompt.md`, D2b. Routed from P16-WO-01b (entity-resolution-engineer, BLOCKED-ON OWNER: service-engineer).

## Context

entity-resolution-engineer built `HeldOutLlmEvaluation` (`modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/HeldOutLlmEvaluation.scala`; frozen config `modules/entity-resolution/src/main/resources/evaluation/held-out-llm-evaluation-p16.json`, sha256 `e075b239…7c71`, pinned as `HeldOutLlmEvaluation.PinnedConfigSha256`) and the CLI command `evaluate-held-out-llm`. `entity-resolution` cannot reach the real model client, so the composition belongs in `services`, as for the existing batch ER job (`batch/EntityResolutionJob.scala`, `er/LanguageModelAdjudicator.scala`, `er/ErCallTimeout.scala`).

## Build (your territory `modules/services/**`)

Add `org.scholarchain.services.er.HeldOutLlmEvaluationMain` in `modules/services/src/main/scala/org/scholarchain/services/er/`. Its `main(args)`:

1. Requires `args(0) == "evaluate-held-out-llm"`; otherwise exits with a usage error.
2. Loads `ScholarChainConfig` the way the batch dispatcher does and builds `ModelClients.deployed(config, secretReader, sink)`. The key comes ONLY from `secrets.anthropicApiKeySecretId` (Secrets Manager, through the existing `SecretReader`); provider `models.llmProvider = anthropic`, `models.anthropic.modelId = claude-haiku-5-5`. Nothing prints, logs or stores the key.
3. `val b = ErCallTimeout.derive(config.models)`; `val adapter = new LanguageModelAdjudicator(clients.languageModel, callTimeoutMs = Some(b.callTimeoutMs))` (no `admit`, or one that only refuses after interruption).
4. `val c = adapter.config(AdjudicationConfig.disabled)`; `val code = HeldOutLlmEvaluation.run(args.toVector.drop(1), EvaluationProvider(adapter, c.modelVersion, c.promptVersion, c.timeoutMillis))`.
5. Records the model-call log as the batch job does, closes the clients, then `sys.exit(code)`.
6. No change to `EntityResolutionJob`: its firewalled path stays exactly as it is.

Check the class and method names above against the code; entity-resolution-engineer proposed them. If anything does not fit, keep the behaviour and report the difference.

## Tests (doubles only)

- Fail-before and pass-after for the new entry.
- `AdjudicationProvenance.promptVersion(Prompts.Adjudication)` equals `HeldOutLlmEvaluation.FrozenConfig.bundled.toOption.get.promptVersion`.
- The derived call timeout at the deployed course config is 435000 ms (the frozen value).
- A wrong first argument, a missing key ID, and a non-Anthropic provider are refused before any call.
- No real model call, no network, no AWS call, no credential in any test.

## Limits

- Write only under `modules/services/**`. Do not edit `modules/entity-resolution/**`; report any needed change there as BLOCKED-ON OWNER.
- Never run the entry for real (the human runs it once, in WO-03).
- `sbt check` must pass with real output pasted. Check `pgrep -f sbt-launch` first; the orchestrator may be running sbt: wait, never run two.
- Give the exact command line in your report (expected: `sbt -batch "services/runMain org.scholarchain.services.er.HeldOutLlmEvaluationMain evaluate-held-out-llm ..."` from the repository root, with the arguments listed in WO-01b's report).
- Report with the standard contract (STATUS ... NEXT GATE).
