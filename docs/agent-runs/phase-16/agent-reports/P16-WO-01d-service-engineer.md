# P16-WO-01d service-engineer: services entry for the held-out LLM run (condensed, rounds 0-3)

Assembled by the orchestrator from the agent's reports (2026-11-23 to 2026-11-24). Scope: `modules/services/**`. Tests use doubles only; the entry was never run for real.

## Round 0

- New `er/HeldOutLlmEvaluationMain.scala` and `HeldOutLlmEvaluationMainSpec.scala`. Config from `ConfigLoader.fromEnvironment(sys.env)` as `BatchMain`; clients from `ProcessClients.build(..., Access.Deployed, ..., withModels = true)` (calls `ModelClients.deployed`); `ErCallTimeout.derive`; `LanguageModelAdjudicator` with the derived timeout; `HeldOutLlmEvaluation.run`.
- Pre-checks before any client (exit 3): deployed rules, provider anthropic, model `claude-haiku-5-5` for all three roles, key ID non-empty, embedding provider local (so only the Anthropic key is read), derived timeout 435000, frozen prompt version, bundled config loads. Exit codes: 2 usage, 3 config, 4 dependency, 8 internal; the evaluation's 0, 1, 2 pass through.
- Fail-before (main moved aside): "[error] 18 errors found", EXIT=1. Pass-after: "HeldOutLlmEvaluationMainSpec finished: 0 failed, 0 ignored, 14 total"; `services/test` "Passed: Total 271, Failed 0"; `sbt -batch check` EXIT=0, 0 errors ("Recorded passing gate").

## Round 1 (Review A F1, F2)

- F2: `HeldOutLlmEvaluation.precheck(args.drop(1))` runs after the entry's config refusals and before any client or key read; a Left or a throw is exit 1 `PRECHECK_REFUSED`, 0 key reads. `CodeVersion` `services-er-held-out-llm-main/2`.
- F1: `SbtSetting = "set ThisBuild / bgCopyClasspath := false"` in the Scaladoc and the usage text.
- Fail-before (the precheck call reverted): "[error] Failed: Total 18, Failed 3, Errors 0, Passed 15". Pass-after: "Passed: Total 18, Failed 0". `sbt -batch check` EXIT=0, 0 errors, services 275 passed.
- Guard block on its own heredoc (the Scala identifier `secrets` matched the secret-material rule); not rephrased in shell; the same edit made with Edit.

## Round 2 (after commit 1: the entry needs only the Anthropic key store)

Reason: the orchestrator found that the round-1 entry read the full config-v1 environment (`ConfigLoader.fromEnvironment`), which needs Neptune, bucket and queue values that exist only with the full stack; the targeted deploy creates only the key store.

- `MinimalEnv.compose` validates a strict allowlist of ten `SCHOLARCHAIN_*` variables (provider anthropic; the three model IDs `claude-haiku-5-5`; request timeout 120000 ms and 2 retries, which derive the frozen 435000 ms; max output tokens 16000; Region us-east-1; the key ID, a name or a same-Region ARN; embedding provider local) onto the bundled `services-local.conf`, then `ConfigValidator` and the existing checks. Any other set `SCHOLARCHAIN_*` variable, a missing or wrong value, or another-Region ARN is exit 3 before the precheck and before any reader; only names are printed.
- Clients: one key reader for the Region, narrowed by `OnlyAnthropicKey` to the Anthropic ID, then rag `ModelClients.build`; no storage client; the source names no `ProcessClients`, `LiveClients` builder, `ConfigLoader` or `software.amazon` type (tested). Code version `/3`.
- Blocked: no storage factory built a key reader alone (routed to storage-engineer, P16-WO-01e).
- Fail-before "Failed: Total 19, Failed 17"; pass-after "Passed: Total 26, Failed 0". First `sbt check` failed on a host literal in its own test (adversarial R5-11, fixed with `AnthropicModelConfig.DefaultBaseUrl`); second `sbt -batch check` EXIT=0, 0 errors.

## Round 3 (wiring P16-WO-01e)

- `deployedReaders` calls `LiveClients.secretReader(region)`; code version `/4`. `build.sbt` already has `services.dependsOn(core, rag, storage, entityResolution)`.
- Tests: under MUnit the deployed path reaches the storage factory and is refused (exit 4, 0 key reads); over `stubbedSecretReader` a loopback stub sees exactly one `GetSecretValue` of the Anthropic ID and the key never reaches the log; the source names exactly one `LiveClients.` member, `secretReader(`.
- Fail-before "Failed: Total 27, Failed 3"; pass-after "Passed: Total 27, Failed 0", `P13bSourceBoundarySpec` 13 of 13. `sbt -batch check` EXIT=0, 0 `[error]` lines; per module Passed 1000, 84, 854 (+1 skipped), 344, 116, 424, 284, 426, 1317, 127; "[success] ... completed Nov 24, 2026, 4:16:47 AM", "Recorded passing gate".
- Guard block on a read-only grep (the identifier `val secrets`); not rephrased in shell; the file was read with Read.

Files (after round 3): main `f3845fa07683f3a84564df1cc09cafebd05192dd66b85fff035256b2d4cac368`; `HeldOutLlmEvaluationMainSpec.scala` `599ab7b2145fa1da299acf5ab574f4fbc3d24e488792e62034dc18b92182edf7`; new `HeldOutLlmEvaluationMinimalEnvSpec.scala` `ca26688272fc02a46df689ce2c8f6ad1d9db330ee00ee8137e2b29465444457a`.
