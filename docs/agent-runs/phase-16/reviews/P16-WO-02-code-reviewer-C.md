# P16-WO-02 Review C code-reviewer: the held-out run with only the key store (condensed)

Assembled by the orchestrator from the reviewer's reports (2026-11-24). Read-only. Scope: working-tree changes on top of `a7ac013`: storage reader-only factory (WO-01e), services `MinimalEnv` and `OnlyAnthropicKey` (WO-01d rounds 2-3), the wrapper and `held_out_env.py` (WO-01 rounds 5-6).

First pass: APPROVE WITH CONDITIONS. By reading: the ten wrapper values equal `MinimalEnv` exactly; 3 x (120000 + 10000) + 2 x 20000 + 5000 = 435000 equals the frozen timeout; values match `runtime/main.tf` task limits, `course.tfvars` and the identity module's key name; the composed config passes `ConfigValidator`, `DeployedRules` and `ModelClients.build`; no SDK type in services; precheck before the key read and the key read before the claim; error texts hold no value.

1. MEDIUM (fixed): the SDK has no sts, sso or signin module, so an assume-role or `aws login` profile cannot be resolved, and `ScholarChainReadOnly` lacks GetSecretValue. Exit 4 before the claim (no spend), but a wasted launch.
2. MEDIUM (manual action, not a regression): the key is sent as stored; a JSON-shaped or wrong value fails with 401 only after the once-only claim. The human stores the plain key as `SecretString`.
3. LOW (fixed): an inherited `AWS_ENDPOINT_URL*` could redirect the read.
4. LOW (fixed): "derived" overstated; 4 values are read from files, 6 are constants.
5. LOW (fixed): the output did not record how the environment was built.
6. INFO: the deployed reader branch and laptop credentials are not exercised by any test.
7. INFO: a reader can leak if `ModelClients.build` throws (the JVM exits).
8. Condition (met): test output and hashes pasted (Python suite 68 OK; `suite.json` sha256 equals both occurrences in `p16-evaluation.manifest.json`; `sbt check` EXIT=0 at 04:16:47 over all `modules/**` changes).
INFO: `CLAUDE.md` lists `services -> core, rag`; the build has `services -> core, rag, storage, entityResolution` (pre-existing; owner factory-engineer).

Re-review: **APPROVE; Review C closed.** Findings 1, 3, 4, 5 fixed; 8 met; 2 stays a manual action. New INFO only: only `AWS_ACCESS_KEY_ID` is checked (a partial export fails at exit 4 before the claim); a JVM-property endpoint is not refused; `datetime.utcnow()` deprecation warning; whether any `sbt check` step reads `experiments/**` (orchestrator checked: no `.scala` or `.sbt` file under `modules`, `tests`, `project` or `build.sbt` names `experiments/`); other test files call the wrapper only with `--print-command`.

Incident at about 04:27 (WO-01 round 6, a test reached the real `sbt ... evaluate-held-out-llm`): confirmed safe by code reading. Clients are built only on `Right` from the precheck (`HeldOutLlmEvaluationMain.scala:521-533`); `SplitV7Cli.llmPrecheck` refuses at `ApprovalRecord.loadAt` (`:1458-1466`) on the missing evaluation record, before the git, claim and dry-run steps; entity-resolution depends only on `core`. A second barrier: no usable credentials. No claim exists.
