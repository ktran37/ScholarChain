# P15-WO-04a (storage-engineer): repair of the P15-WO-04 review

Owner: storage-engineer. Paths: `modules/storage/**`, `modules/storage-api/**`. Input: `docs/agent-runs/phase-15/reviews/P15-WO-04-code-reviewer.md`. Runs AFTER P15-WO-05, which makes the services `BatchMainSpec` rule-version pin follow storage's `LoaderRuleVersion` constant, so this bump does not break the services suite.

## Do

1. Finding 1: bump `LoaderRuleVersion` to `storage-loader/11` with a history entry (embedCalls meaning, INTERRUPTED refusal, PARTIAL on stop, batching). Fix every storage-owned test that pins `/10`; if anything outside your paths still pins the literal, stop with BLOCKED-ON OWNER naming the file.
2. Finding 2: make `embedCalls` count the provider requests actually made (one per batched request, plus each single-text call in the HTTP 400 fallback and each per-text call in the default `embedAll`), or rename and define it precisely; the report text says which. Test both the batched and the fallback case.
3. Finding 3: retry the lease release once after clearing the flag again if the first release attempt is interrupted; test a second interrupt during the release.
4. Finding 4: tests for an interrupt during the Neptune phase (graph-writer lease released) and for a renewal storage error with the lease still held. Paste the fail-before output of at least one new lease test.
5. Finding 5: key `EmbedLimits` by model ID (voyage-4-lite: 1,000 inputs, 1M tokens as quoted in P13B-B5), with a conservative default for an unknown model.

## Do not

No change to what is loaded; no AWS call. sbt in the foreground, `pgrep -f sbt-launch` first; finish with `sbt check`, paste the real summary. Structured report contract.

## Added 2026-11-20: item 6, shared evidence lookup schema

6. After P15-WO-11 lands, add the storage-api `TableSchema` `EvidenceLookup` (hash `lookupKey`, attributes `bundleId`, `expiresAt`, `schemaVersion`; write rule IfAbsentOrEqual(bundleId); disposable; access pattern `GetItem(lookupKey)`) to `Tables` and the registry, using core's `lookupKey` function, exactly as `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md` fixes it; adapter support if the generic table adapter does not already cover it; contract tests.
