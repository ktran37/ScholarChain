# P15-WO-50 storage-engineer: Neptune bulk-load parallelism LOW (final report, condensed by the orchestrator)

STATUS: DONE.

**Caveat (engineer's).** In the AWS docs, LOW is vCPUs / 8 threads and MEDIUM is vCPUs / 2; the rounding is not stated. If `db.t4g.medium` has 2 vCPUs (general knowledge; no page read states the count), both probably mean 1 thread, and the OUT_OF_MEMORY_ERROR would repeat. No public page says that a lower `parallelism` fixes OUT_OF_MEMORY_ERROR; that is an inference. Options 2 (split the Researcher file) and 3 (a larger instance) remain the fallbacks.

## Change

- `LoadModel.scala` (`4c1ed1a3…`): the `LoadSettings.parallelism` default is now `LoadParallelism.LOW`, with a new `@param parallelism` entry. `LoaderRuleVersion` is `storage-loader/14`, with a header paragraph.
- `NeptuneLoad.scala` (`5a8f06f2…`): the `request` doc comment only, with no code change. It gives the reason (OUT_OF_MEMORY_ERROR on `db.t4g.medium` at MEDIUM, `Researcher/part-00000.csv`, 86,395 rows), the citations, the inference label and the thread-rounding limit.
- Test literals: `/13` → `/14` in DirectAcceptKnownSpec, LateKnownLoadSpec, LateScanSpec, NeptuneFailureSpec, NeptuneLateAcceptanceSpec, NeptuneLateSweepSpec and NeptuneSubmitOutcomeSpec. RealSampleSpec now expects LOW, and SerializationSpec `"parallelism":"LOW"`.
- New: `NeptuneParallelismSpec.scala` (`c570ecdb…`), 5 tests.

## RESUME analysis (no fix needed; no loader logic changed)

- The set hash covers staged file names and hashes only, so a MEDIUM set is the same set at LOW.
- `requestFromJson` is used only by tests; no loader path parses or compares the stored request.
- The reconcile, late-scan and sweep paths match on `source`, load IDs and `listedBefore`.
- `RunLedger.record` refuses only a COMPLETED step whose hash changed.
- `neptune-failure#` steps are create-only.
- A RESUME resubmit rebuilds the request from settings, so it is sent at LOW.

## Evidence

- Public AWS pages fetched with curl into the scratchpad (no account call): `load-api-reference-load.html`, `load-api-reference-status-response.html`, `bulk-load-optimize.html`, `loader-message.html`, `instance-types.html`.
- Fail-before (`verification/test-logs/wo50-fail-before.log`; main sources at HEAD `7399653`, restored with `git show HEAD:<file> > <file>`, then the engineer's versions copied back from scratchpad backups; final test text): "Failed: Total 78, Failed 17", sbt exit 1. NeptuneParallelismSpec failed 5 of 5; the other 12 failures are the `/13` and MEDIUM literals.
- Pass-after (`wo50-pass-after.log`, same test sha256s): "Passed: Total 78, Failed 0", exit 0.
- `sbt check` (`sbt-check-wo50.log`): 22:40:15Z to 23:06:29Z, exit code 0. All module totals Failed 0 (storage 404). VersionLedgerSpec 127/127. Passing gate recorded.
- The engineer wrote the three logs under `docs/agent-runs/` at the paths the work order named.

## Risks reported

1. LOW may equal MEDIUM (1 thread) on a 2-vCPU instance.
2. No bounded-load evidence: only a real rerun shows the effect.
3. An adopted MEDIUM attempt keeps naming the MEDIUM request (intended).
4. No hook or permission block. The Stop hook fired four times during `sbt check`, and the engineer waited for the one run.
