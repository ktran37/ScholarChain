# P16-WO-01d service-engineer: services entry for the held-out LLM run (condensed, rounds 0-1)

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

Files: main sha256 `17500f96611aec8251ea5e3e8a3db312f37f485014eef2370aaf3f5404ee790f`; spec `5a51cf74f9e2d545b3da348fd2cff72763053989598220b4a9fae23bd783fa2d` (as reported after round 1).
