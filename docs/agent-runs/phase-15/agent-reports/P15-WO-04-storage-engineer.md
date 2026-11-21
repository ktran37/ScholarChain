# P15-WO-04 storage-engineer (condensed excerpt of the final report; full text in the session transcript)

STATUS: DONE. `sbt check` exit 0 (1504 s; suites 977/76/101/326/814 (1 skipped)/338/220/426/1317/127, 0 failed; "Recorded passing gate"; log `scratchpad/wo04-sbt-check.log`, 0 `[error]` lines, checked by the orchestrator). No AWS or network call; no guard block.
- Lease: `RunLedger.releaseHeld` releases only while the lease is still this holder's; `RunLoader` tracks held run and graph-writer leases and releases both when an interrupt (the `--max-seconds` stop: `BatchMain` `fut.cancel(true)`) or InterruptedException ends a pass, and after a failed renewal. A crash on a non-interrupted thread still keeps the lease until expiry (deliberate: `tests/adversarial/.../P7LoaderContentionSpec.scala` test 5 asserts it). Fail-before: `LeaseReleaseSpec` 3 of 6 failed on the unchanged loader.
- Batching: storage-api `Embedder.embedAll` (default: one `embed` per text), `Embedder.batching(single, batch)`, `EmbedLimits` (1,000 inputs, 1,000,000 UTF-8 bytes per request, from https://docs.voyageai.com/reference/embeddings-api as quoted in P13B-B5); `LoadSettings.embedBatchSize` default 50 (1..1000); `VectorBatches` embeds cache misses in bounded requests; failed request -> EMBEDDING_FAILED per text; HTTP 400 -> re-embed one at a time; `--max-vectors` exact. 10,000 summaries take about 200 requests instead of 10,000. Same vectors, keys, metadata, order and counters as the one-by-one path at batch sizes 1, 7, 50, 1000.
- `embedCalls` now counts requests; lease-time bound per default batch 485.6 s (900 s lease). `LoaderRuleVersion` stays `storage-loader/10` (pinned by `BatchMainSpec`).
- New tests: `LeaseReleaseSpec` (8), `EmbedBatchSpec` (7), `EmbedAllSpec` (7).

## Wiring for P15-WO-05

`modules/services/src/main/scala/org/scholarchain/services/batch/BatchMain.scala:767`: `LoadInputs(embedder = ports.documentEmbedder, ...)` -> `LoadInputs(embedder = ports.documentEmbedder.map(e => Embedder.batching(e, e.embedBatch)), renderer = Some(TemplateRenderer))`; optional `settings.copy(embedBatchSize = ...)` flag.
