# P10-WO-01 domain-engineer report

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed. Orchestrator verification is at the end.

STATUS: DONE

OWNER: domain-engineer

WORK ORDER: P10-WO-01. Add a REST API bearer-token Secrets Manager reference (a name or ARN, never a value) to core's `SecretsConfig`, with the same validation, schema/env/codec wiring and redaction as the existing references, plus contract tests. Change only `modules/core/**`; run module tests and `sbt check` with the log at `modules/core/target/p10-wo-01/sbt-check.log`.

## Contract (for service-engineer)

- Field: `SecretsConfig.apiTokenSecretId: Option[String] = None`, third field after `modelEndpointSecretId` and `openSearchSecretId`. Config key `secrets.apiTokenSecretId`; environment variable `SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID`.
- Optional, typed default `None` ("not configured", never a substitute token). Existing `config-v1` documents and callers unaffected; positional `SecretsConfig(a, b)` and `SecretsConfig()` still compile; no other module edited. Scaladoc: a deployment serving authenticated `/v1` routes from Secrets Manager must set it, and the consumer must refuse to start those routes without it (service-engineer enforces).
- Validation (`ConfigValidator.secretRef`, same rule as the other two references; checked only when set): must be a JSON string, else `INVALID_VALUE` ("must be a string"); must match a name `^[A-Za-z0-9/_+=.@-]{1,512}$` or an ARN `^arn:aws[a-z-]*:secretsmanager:[a-z0-9-]+:[0-9]{12}:secret:[A-Za-z0-9/_+=.@-]+$`, else `INVALID_VALUE` at `secrets.apiTokenSecretId` with "must be a Secrets Manager secret name or secret ARN (never a secret value)"; the rejected value is never echoed. Rejects empty, over 512 characters, whitespace, `:` outside an ARN, quotes, braces, `%`, `&`, `,`, `;`, non-ASCII (so `Bearer ...`, `Authorization: ...`, `user:pass`, `k=v&...`, JSON, PEM headers, URLs). JSON `null` and an empty environment variable mean unset. No other value-looking check existed, so none was added (RISKS 1).
- Unknown keys: `secrets.apiToken`, `secrets.apiTokenValue`, `secrets.bearerToken` are `UNKNOWN_CONFIG_KEY`.
- Codec: `macroRW`; the key is always written (`null` when unset).
- Redaction: `toString` is `SecretsConfig(modelEndpointSecretId=<set|unset>, openSearchSecretId=<set|unset>, apiTokenSecretId=<set|unset>)`. Equality unchanged.
- Example config: core ships none; test fixtures use the placeholder name `scholarchain/dev/api-token`.

FILES CREATED:
- `modules/core/src/test/scala/org/scholarchain/core/config/ApiTokenReferenceSpec.scala`
- `modules/core/target/p10-wo-01/sbt-check.log`, `before-core-test.log`, `core-test.log`, `mutation-no-validator.log`

FILES MODIFIED:
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala` (field, scaladoc, `toString`)
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigSchema.scala` (`field("secrets.apiTokenSecretId", Text, required = false)`)
- `modules/core/src/main/scala/org/scholarchain/core/config/ConfigValidator.scala` (`secretRef("secrets.apiTokenSecretId", ...)`)
- `modules/core/src/test/scala/org/scholarchain/core/config/ConfigFixtures.scala` (`p10AddedKeysUnset`, `sampleApiTokenSecretId`; `fullSample`/`fullSampleJson` set the field; `sample`/`sampleJson` unchanged as a pre-P10 document)
- `modules/core/src/test/scala/org/scholarchain/core/config/ConfigResolverSpec.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/ConfigSchemaSpec.scala`
- `modules/core/src/test/scala/org/scholarchain/core/config/StorageLoadConfigSpec.scala`

COMMANDS RUN:
1. Read-only reads and greps of run status, assignments, core config sources and tests, and consumers in rag, storage, spark: exit 0 (one grep blocked by the hook, RISKS 4).
2. `sbt -batch core/test` before the implementation (`before-core-test.log`): exit 1, test compilation failed with 19 errors (for example "value apiTokenSecretId is not a member of ... SecretsConfig").
3. `sbt -batch core/test` after (`core-test.log`): exit 0.
4. Mutation: new `secretRef` line replaced with `Vector.empty`; `sbt -batch "core/testOnly org.scholarchain.core.config.ApiTokenReferenceSpec"` (`mutation-no-validator.log`): exit 1, 4 of 19 failed; line restored, confirmed with `git diff`.
5. `sbt -batch check` first run: exit 1, `scalafmtCheck` failed on `ApiTokenReferenceSpec.scala` and `ConfigFixtures.scala`.
6. `sbt -batch core/Test/scalafmt core/scalafmt`: exit 0 (line wrapping only).
7. `sbt -batch check` final (`sbt-check.log`): `SBT_CHECK_EXIT=0`, 2295 lines, "[info] Recorded passing gate".
8. Polling loops on that log: exit 0 (one summary command blocked by the hook, RISKS 4).

TEST RESULTS:
- Before: test compilation failed (19 errors). After: `core/test` "Passed: Total 886, Failed 0, Errors 0, Passed 886"; `ApiTokenReferenceSpec` 19 total, 0 failed. Mutant: 4 of 19 failed (empty, malformed, value-looking, no-echo).
- `sbt check` per test task: 25; 886 (core); 682 (681 passed, 1 skipped); 168; 267; 88; 292; 1176; 93. Overall 3677 tests, 0 failed, 0 errors, 1 skipped.

VALIDATION RESULTS: schema-to-type check passes with the new key; round trips pass for `SecretsConfig` (all set, default, only the API token set) and for `fullSample` and `sample` through codec and resolver; pre-P10 `sampleJson` decodes to `sample` with `apiTokenSecretId = None`; HOCON loader reads the key; scalafmt passes. No new library, no secret value, no `.env*`, no edit outside `modules/core/**`, nothing written under `docs/`.

ASSUMPTIONS:
1. Name `apiTokenSecretId` follows the `*SecretId` pattern.
2. Optional (`None`) matches the other references; requiring it when `/v1` runs is the consumer's job.
3. "Whatever value-looking rejection already exists" means the existing character-set and ARN rule; no stricter heuristic added.
4. Adding the key to `config-v1` without a schema-version bump is additive, as in P7-WO-01e.
5. Test reference values are fictional placeholders (`scholarchain/dev/api-token`, `fake-placeholder-0000`, the AWS documentation account ID).

RISKS:
1. A pasted token made only of `A-Za-z0-9/_+=.@-` (base64url, JWT) passes the shape check, as for the existing references; pinned by a test. Tightening is a deliberate contract change.
2. Additive contract change: every encoded config gains `"apiTokenSecretId": null`. `modules/rag` `RagSettings.from` hashes the whole config into `configDigest`, which goes into query run IDs, so the digest of an otherwise identical config changes; no rag test pins a value. `modules/storage` (uses `copy`) and `modules/spark` (`Pipeline.configDigest` hashes only graph, bridge and Spark settings) unaffected. No hadoop or entity-resolution consumers found.
3. A two-argument pattern match on `SecretsConfig(a, b)` would no longer compile; none found.
4. Hook blocks, verbatim, not retried or reworded:
   - Read-only `grep -i` with the guarded word in the pattern: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command references secret material: secret / Why: Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context." Sources read with the Read tool instead.
   - Read-only summary including `ls -la` of the marker path: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: writing the test marker .claude/.last-test-run directly / Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook." Marker not touched; this was a read-only `ls`, so the rule may be broader than its message (for factory-engineer to review).
5. The Stop hook fired three times while the final `sbt check` ran in the background; the run then finished with exit 0.

MANUAL ACTION REQUIRED: none for this work order. Later: the Secrets Manager entry (Terraform, infra-engineer) and the token value (human).

BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: none.

NEXT GATE: `code-reviewer` verdict on `modules/core/**`; human gate; service-engineer uses `secrets.apiTokenSecretId`, checks `Some` before serving `/v1`, keeps the `*.example` placeholder local; rag-engineer notes the `configDigest` change.

## Orchestrator verification (2026-11-15)

- `modules/core/target/p10-wo-01/sbt-check.log` ends `SBT_CHECK_EXIT=0`; 0 `[error]` lines; the nine `Passed: Total` lines match the table above (sum 3677). Copied with `SHA256SUMS` to `verification/p10-wo-01/`.
- `git status`: only the seven `modules/core` files above modified plus `ApiTokenReferenceSpec.scala` new.
- Hook-block RISKS 4 second item matches the Phase 9 orchestrator observation (a guard false positive on a read-only command naming the marker); recorded for the human, no change routed.
