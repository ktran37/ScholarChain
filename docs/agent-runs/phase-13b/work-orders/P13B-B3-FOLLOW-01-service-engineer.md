# Work order P13B-B3-FOLLOW-01: contract golden files after the config change (service-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `docs/agent-runs/phase-13b/agent-reports/p13b-b3-domain-engineer-report.md` (STATUS PARTIAL, BLOCKED-ON OWNER service-engineer).

P13B-B3 added optional config fields in `modules/core`. rag's `RagSettings.configDigest` (`modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala:332`) hashes the whole serialized configuration with defaults included, so every query `runId` moved. `sbt check` now fails only on `org.scholarchain.services.ContractExamplesSpec` (`query-response-sync.json`: `run-639895bdf30bff14b0b154a7fa055e75` became `run-840b3ea831e298c77e84972888aded7a`; `explain-response.json` likely holds the same old value).

Orchestrator decision: the digest is provenance of the configuration, so a new configuration shape is expected to move it; the golden files are updated, and `configDigest` is not changed.

$0; territory `modules/services/**`; no other change.

## Change

Regenerate or update the `runId` values (and anything else derived only from the config digest) in the contract golden files under `modules/services/src/test/resources/contract/` to the values the current code produces. Change nothing else in those files. If any difference other than digest-derived values appears, stop and report it (do not update it).

## Amendment 1 (2026-11-18, after the first report)

The first pass updated the 8 `runId` values; `explain-response.json` then differed only in `answerHash` (line 321), and the auto-mode permission check denied that edit. The human answered in chat on 2026-11-18, choosing "Yes, update it (Recommended)" to the question whether service-engineer may update that value. Authorized change: in `modules/services/src/test/resources/contract/explain-response.json`, `answerHash` `sha256:d56f97c29d429369e2404ef31930b9fcc066f9670382d444af803b6fcc82e8ad` becomes `sha256:f5f63d6b2745a7f24eb7705a7c9d04d8a084aab96b078927c1c3f8c40a136a46` (1 occurrence). Then rerun; if a later golden file (node, neighbors, error files, health, readiness) differs, stop and report the diff without editing it.

## Verification and report

`sbt -batch services/test`, then one `sbt -batch check` in the foreground (one sbt at a time). Paste real counts and exit codes and the exact before/after values you changed (file, occurrences). Report contract (STATUS ... NEXT GATE).

Host rules: one plain Bash command per call (no `;`, `&&`, `|` or redirects); sbt in the foreground; never `dangerouslyDisableSandbox`; no Bash command containing "secret", "credentials" or ".key".
