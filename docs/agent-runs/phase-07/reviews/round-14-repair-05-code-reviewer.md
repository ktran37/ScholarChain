# Code review round 14: repair 05 (storage-engineer run-level content binding)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE** (storage side). Binding placed correctly; closes D1 and round 13 findings 1 and 2; legitimate resumes accepted. No regression; nothing at MEDIUM or above. Five LOW/INFO findings; one evidence condition (C1). The gate stays red only for the two expected adversarial tests (test-engineer's edits, C2).

## Checks

1. Binding coverage: `RunContent.lines` (RunLoader.scala:1333-1345) keeps CSV and JSON_LINES only, drops Parquet and paths; entry `contentHash` covers relative part names and file sha256 only (Export.scala:171-180); Spark UUID part names renamed before hashing (Export.scala:119-123, 199-217); the loader recomputes the hash from bytes read and refuses on mismatch (RunFiles.scala:131-133, 170-191).
2. Ordering, no unbound write: orderGuard, plan, checkContent, acquire, bindContent, write (RunLoader.scala:635-650); orderGuard and plan read only (CuratedEnrichment.keep(None, ...) only lists, heads, gets, CuratedEnrichment.scala:132-160); only the run step precedes the pin; every data write after `hold()` (RunLoader.scala:931, 1032, 1078, 1156); a failed pin releases PARTIAL, nothing else written (:653-664); SameRunChangeSpec.scala:80-92.
3. Races: `pin` IfAbsent with re-read (RunLedger.scala:159-189); only one hash can bind; a run COMPLETED between check and lease refused by `acquire` (:224-225); malformed content step fails closed (RunLedger.scala:92-94; RunLoader.scala:480).
4. Legitimate resumes: Parquet-only or path-only (SameRunChangeSpec.scala:192-205); withheld AFFILIATED_WITH loads in pass 2 (:207-225, M7); run manifest not bound, so the Work-position resume (:227-242, M8) and an invariants-only run-manifest change are accepted; window part of the line (:340-345; Spark emits `window = None`, RunOutputs.scala:400).
5. DynamoDB and vector COMPLETED-with-another-hash: FAILED, nothing written, before any `hold()` (RunLoader.scala:1067-1077, 1145-1155); tests :295-325; M9, M10.
6. RunLedger doc correct (RunLedger.scala:26-28, 45-55, 293-296); Tables.scala:95-99, LoadModel.scala:17-28, 43-47 consistent.
7. Gate log (sbt-check.log:1378-1400, 1463-1474): six suites 0 failures (storage 143, storageApi 17); adversarial exactly 2 failures in P7ExportToLoaderSpec: :508 "expected failure but test passed" (proof; P7ExportToLoaderSpec.scala:499-507) and :531 "no entry DYNAMODB path-evidence JSON_LINES in Vector()" (premise obsolete). Formatting passes (:6-11).
8. Mutations M3 5, M4 1, M5 3, M6 3, M7 2, M8 3, M9 1, M10 1 of 13, SBT_EXIT=1; revert-M10.log 39/39 OK. baseline-0 vs baseline-2: only Tables.scala, LoadModel.scala, RunLedger.scala, RunLoader.scala changed plus the new SameRunChangeSpec; TestKit, fakes and existing specs byte-identical (no test weakened).
9. Earlier guarantees hold: identical reload writes nothing (RunLoader.scala:604-621 before content code; same-hash pin writes nothing, SameRunChangeSpec.scala:103-104, 359-364); activation only after COMPLETED (RunLoader.scala:1255-1259); refused passes leave the pointer at None (:73); high-water mark unchanged (GraphWriter.scala same hash in both baselines); leases unchanged, LoadGuardSpec, ActivationSpec, P7LoaderContentionSpec unchanged and passing.

## Findings

1. **LOW.** A pre-loader/4 ledger is bound by whichever pass runs next (RunLedger.scala:54-55; RunLoader.scala:479-483): a /3 PARTIAL run then a changed Neptune table under the same run ID would still reach the graph. Impact today none (no /3 ledger outside tests). Owner: storage-engineer and documentation-engineer (runbook line: reset or inspect any pre-/4 run before resuming).
2. **LOW.** "Deterministic per run ID" holds only if Spark reads inputs from the same paths (`provenance.inputPath`, RunOutputs.scala:66-71; SparkSupport.scala:179-196): a same-input re-run from another location may keep the run ID but change text bytes, giving RUN_CONTENT_CHANGED (safe refusal). Remedy: `attempt` is in the run ID (SparkSupport.scala:204-211). Owner: documentation-engineer ("new run ID = attempt + 1").
3. **INFO (pre-existing).** A Parquet-only re-export of a COMPLETED run gets RUN_MISMATCH, not ALREADY_LOADED (RunLoader.scala:622-632).
4. **INFO (pre-existing, latent).** `entryStep` ignores the window (RunLedger.scala:307-308) while `keyOf` and `RunContent` include it; two windowed entries of one table would share a step. No windowed entries today. Owner: storage-engineer when introduced.
5. **INFO.** S3-target JSON_LINES pass-through entries are bound by the manifest's claim (not selected, so not verified against files); harmless and conservative.
NIT: no mutation shows that moving `bindContent` after a data write is caught (SameRunChangeSpec.scala:80-92 would catch it).

## Conditions

- **C1** (sha256 of the tree against baseline-2): **closed by the orchestrator**: `shasum -a 256 -c modules/storage/target/p7-wo-05a-r5/baseline-2.sha256` gives 39 OK, 0 not OK.
- **C2**: test-engineer edits P7ExportToLoaderSpec (remove `.fail` at :480; rewrite :510-536 to expect REFUSED RUN_CONTENT_CHANGED with items unchanged); then the combined-tree `sbt check` must pass. **In progress (test-engineer step 2).**

## Blocks (verbatim; Read used instead)

Six guard blocks on `git -C ... status`, grep with backslash alternations, `grep -n "contentHash" .../RunFiles.scala`, and grep for "==> X" (twice).
