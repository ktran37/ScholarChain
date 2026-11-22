# P15-WO-48 storage-engineer: keep a FAILED Neptune load's cause (final report, condensed by the orchestrator)

STATUS: DONE. The first hand-back ("Interim note is not allowed; waiting.") was sent by mistake. This is the final report, obtained by the orchestrator's follow-up message.

## Design

1. **Durable failure record.** The loader writes a create-only RunLedger step `neptune-failure#<kind>#<loadId>`.
   - Contents: status FAILED, contentHash set to the staged set hash, the failed load ID, and detail as `NeptuneFailureRecord` JSON (schema `neptune-load-failure-v1`): runId, kind, loadId, setHash, source, status, bounded errors, bounded detail, observedBy, recordedAt, ruleVersion.
   - It is written by the new `RunLedger.create` (get, then put with `IfAbsent`) and never written again. It is keyed by load ID, so writing it again does nothing.
   - Order in `poll`: create the failure step, then set the Neptune step FAILED, then emit the event, then resubmit with RESUME. If the failure step cannot be written, nothing is resubmitted.
   - A storage-loader/12 FAILED step gets a failure step built from its stored text before its RESUME. A late load that the final sweep finds FAILED is also recorded. The schema change is additive.
2. **Neptune Get-Status fields relied on.**
   - Request: `details`, `errors`, `page`, `errorsPerPage`, sent as true, true, 1, 10. The builder methods were confirmed with javap on neptunedata 2.57.8.
   - Response: `overallStatus` (status, fullUri, totalRecords, parsingErrors, datatypeMismatchErrors, insertErrors); `failedFeeds[]`, returned only with details=true; `errors.{startIndex,endIndex,errorLogs[].{errorCode,errorMessage,fileName,recordNum}}`.
   - Bounds: 10 logs, 10 feeds, 300 characters per field, 15,300 characters for the detail; the summary is at most 1,000 characters.
   - Sources (public AWS pages, fetched with curl; no account call): `docs.aws.amazon.com/neptune/latest/userguide/` `load-api-reference-status-requests.html`, `-status-response.html`, `-status-examples.html`, `-error-logs-examples.html`. They are cited in the `Graph.scala` and `NeptuneGraph.scala` comments and in the `LoadModel.scala` storage-loader/13 header.
3. **Optional switch.** `LoadSettings.resubmitFailedLoads: Boolean = true`. Set to false, a FAILED load is polled and recorded but never resubmitted. No CLI flag is wired.

## Other changes

- **Event.** One `"event":"neptune_load_failed"` JSON line per newly recorded failure, and one per failure that could not be recorded. It goes through a new `LoadEvents` sink, a defaulted fourth `RunLoader` parameter, which writes to System.err (as `LogSink.stderr` does). The entry report detail carries the bounded summary and the failure step name.
- **Port.** `GraphLoadStatus.failure: Option[GraphLoadErrorDetail] = None`, plus the types `GraphLoadErrorDetail`, `GraphLoadFeed` and `GraphLoadErrorLog`. Additive.
- **Rule version.** `storage-loader/13`. Storage test literals that pinned /12 were updated.

## Files (sha256)

Created:

| File | sha256 |
|---|---|
| `modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneFailure.scala` | `abfeaec169d2808e107a169f7471aece1ca263410099aa9a5f93a1b1433f5e4a` |
| `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneFailureSpec.scala` | `23c37749d0662558d27c49cb700d545cb7ee89178b7822ba7d5fda1085094290` |
| `docs/agent-runs/phase-15/verification/test-logs/sbt-check-wo48.log` | `caed019df0289aa47e2fe6f139d8600025b193c16dad0041151bc56fb8875882` |

Modified:

| File | sha256 |
|---|---|
| `modules/storage-api/src/main/scala/org/scholarchain/storage/api/Graph.scala` | `0e69fce1dc053c643bad7840a6e19fcfb0233457c0ba9b2e6ba0d2075cec113a` |
| `modules/storage/src/main/scala/org/scholarchain/storage/aws/NeptuneGraph.scala` | `f33b5c7ccec8b549e417a03e74582239eccb6b2baad93304c62083945641b027` |
| `modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala` | `6ff612620d2278e82108fa93160722a827c63adc58a233554e7adfdf9af78d65` |
| `modules/storage/src/main/scala/org/scholarchain/storage/load/RunLedger.scala` | `6e4304338b9fafc1cb4e4722b4bf42d2c32ca1191b7ac3d54de3dded033cd71f` |
| `modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala` | `e49790440b3ec2f2dc4a67d990d3dd82df697285a7e43d1953c250474b95487b` |
| `modules/storage/src/test/scala/org/scholarchain/storage/aws/NeptuneGraphSpec.scala` | `42872629ff0cfbea7b30582ed89c668fc5290c247df356310ccaa277f48f68b3` |
| `modules/storage/src/test/scala/org/scholarchain/storage/fake/InMemoryVectorIndex.scala` | `bb86a895f1fdf8824e44c66157e223d370c618f0cdc7d1190a22a37d7ea7e2c4` |
| `modules/storage/src/test/scala/org/scholarchain/storage/load/TestKit.scala` | `3de7823a27f6af2dd6f67db9ae4aa563be70338f6a96146cbb890091011f28a9` |
| `modules/storage/src/test/scala/org/scholarchain/storage/load/DirectAcceptKnownSpec.scala` | `3eef3bcc42b64728533dee6398578270ebd1fa2b5971b7b7408c1ef359d20b7a` |
| `modules/storage/src/test/scala/org/scholarchain/storage/load/LateKnownLoadSpec.scala` | `05817b2b1fbad1949e13e44b4f5aa54489c813e0c946d6923e32f6622c49fcfb` |
| `modules/storage/src/test/scala/org/scholarchain/storage/load/LateScanSpec.scala` | `ddff0dcd67454c1c05f48595b81ad82c48a347d47291ea95263a3ef370b9fde4` |
| `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneLateAcceptanceSpec.scala` | `8904c95c5c11d4e4c6f979a67cb6c2e86cc82d503afa0ef46a5bcddda5c5f930` |
| `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneLateSweepSpec.scala` | `524fe66b98e5bf8a60810c4c86d2ea379baed1bf7c6409770b4296c17827c38c` |
| `modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneSubmitOutcomeSpec.scala` | `4dec26170e4f49a784661c2467401ca20dc8be390d3b3cfa9a5158eb11b8c13d` |

The orchestrator recomputed these with `shasum -a 256`, and all match.

## Commands and results

- `df -h .`: 103 Gi free.
- The running sbt server (pid 30229, sbt 2.0.10 launcher) was left alone. Each `sbt` call started its own sbt 1.12.15, and builds ran one at a time.
- `sbt "storageApi/Test/compile; storage/Test/compile"`: exit 0.
- `sbt storage/test`: exit 0 (Passed 399, Failed 0).
- **Mutation check (fail-before evidence).**
  - Change: made `recordFailure` return `Right(true)` without writing.
  - Run: `sbt "storage/testOnly org.scholarchain.storage.load.NeptuneFailureSpec"`.
  - Result: exit 1 ("Failed: Total 10, Failed 7").
  - The file was restored, with the same sha256 `671956a1…` before and after.
  - On the pre-change code, the new tests do not compile, because they use the new port fields.
- `scalafmtCheckAll` found 5 unformatted files. `scalafmtAll` fixed them, and the recheck exited 0.
- `sbt check` exit 0. It started 20:36Z and finished 21:03:00Z; `[success] Total time: 1583 s`. Every module shows Failed 0, and "Recorded passing gate".

## Risks and follow-ups reported

- The event bypasses the GatedLog. Follow-up for service-engineer: `new RunLoader(..., Sleeper.real, json => log.line(json))` in `LoaderFamily.run` (`BatchMain.scala`).
- Tests that use the default sink print the event lines to stderr (14 in the log). These are noise, not failures.
- The ledger and the log now hold Neptune error text, which can include S3 URIs and failing row values. Evidence copies must be redacted.
- Each pass still resubmits a FAILED load once unless the switch is off.
- Verified against fakes and a local stub only, never a live Neptune.
- No AWS API command, deploy, package, commit, stash, reset or branch switch. No guard block.
