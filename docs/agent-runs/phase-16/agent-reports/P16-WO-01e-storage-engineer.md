# P16-WO-01e storage-engineer: reader-only key factory for the held-out run (condensed)

Assembled by the orchestrator from the agent's report (2026-11-24). Scope: `modules/storage/**`; `modules/storage-api/**`, `build.sbt` and `modules/services/**` not touched. Tests use doubles and a 127.0.0.1 stub only; no AWS call.

Work order (routed by the orchestrator; brief in the agent prompt, no separate file): the held-out entry (WO-01d round 2) builds no storage client, but the only deployed factory built every client and needed the full stack's settings; the Secrets Manager SDK is approved for `modules/storage` only (`docs/agent-runs/phase-13b/human-gate-library-awsSdk-secretsmanager.md`). Add a factory that builds only a Secrets Manager reader.

- `LiveClients.secretReader(region: String): Either[StorageError, LiveSecretReader]`, `final class LiveSecretReader extends SecretReader with AutoCloseable`; offline twin `LiveClients.stubbedSecretReader` (loopback endpoints only).
- Order: Region must match `^[a-z]{2}(?:-[a-z]+)+-[0-9]$`; the deployed path refuses while MUnit is on the class path; then one `SecretsManagerClient` (UrlConnection HTTP client, `DefaultCredentialsProvider`, retries off, API call timeout 40 s, empty profile file, regional endpoint, no override). No call when built; close idempotent; a read after close is refused with no request. `create` refactored into shared private helpers, behaviour unchanged (12 `LiveClientsFactorySpec` tests pass).
- Fail-before: "Not found: type LiveSecretReader ... 14 errors found", exit 1. Pass-after: `SecretReaderFactorySpec` 10 of 10, "Passed: Total 22, Failed 0".
- First `sbt check` failed only at storage scalafmtCheck; after `storage/scalafmt`, `sbt -batch check` exit 0: per module Passed 116, 1000, 424, 854 (+1 skipped), 344, 84, 426, 283, 1317, 127; "[success] Total time: 1696 s ... completed Nov 24, 2026, 3:44:33 AM", "Recorded passing gate".
- Guard blocks: the token "credentials" in a Bash edit of Scala source (edit made with Edit instead); the marker path in a read-only `ls` (rerun without it). Neither was rephrased in shell.
- Not proven by any test (deployed path refused under MUnit by design): lazy credential resolution, closing the deployed provider, regional endpoint resolution.

Files: `LiveClients.scala` `b11308373639a73f95956028a6cd6db977e34ecc4f5aadc2eb065f2319f51da0` (HEAD `48bc5348…13f1`); new `LiveSecretReader.scala` `64cfd42281040a743a5da2ae3440c0551813acc35056c9b570c8ebdb79a14036`; new `SecretReaderFactorySpec.scala` `f5dc4852581713101b70a45787db4f3d032efb748aa20302cc450b34f06485fa`.
