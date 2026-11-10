# Agent report: hadoop-engineer, P5-WO-P3-EXPORT

Saved verbatim by the orchestrator on 2026-11-10 from the agent's final hand-back message (transcript a9d38710362402ecc). The text below the rule is the agent's own words, unedited. Saved late: the final review (finding M4) found these reports had not been saved when the work was done.

---

STATUS: DONE
OWNER: hadoop-engineer
WORK ORDER: P5-WO-P3-EXPORT — add the all-source `works` stream to `Phase4JsonlExport` as a fourth exported file `works.jsonl` (`WorkRecord`, `Streams.Works`), with a fails-before/passes-after test, a documented version decision, and README updates; the three existing `.jsonl` files stay byte-identical.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/hadoop/src/test/scala/org/scholarchain/hadoop/Phase4JsonlExportSpec.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/hadoop/README.md
(All three were untracked-but-pre-existing in this working tree; nothing outside `modules/hadoop/**` was touched. `modules/entity-resolution/**` was READ ONLY — only `.../phase4-sample/` listing and `grep` — and never edited.)

COMMANDS RUN:
- `sbt 'hadoop/testOnly org.scholarchain.hadoop.Phase4JsonlExportSpec'` — exit 1 (intentional: discovering the golden line count and the works digest), then exit 1 (the deliberate pre-change run), then exit 0
- `sbt hadoop/scalafmt hadoop/Test/scalafmt` — exit 0 (scalafmt reflowed comment lines in `Phase4JsonlExport.scala`; left as scalafmt wrote them)
- `sbt check` — exit 0 (first run exit 1 on `scalafmtCheck` before formatting; final run exit 0)
- `python3 -I <script>` edit scripts in the session scratchpad, `git status/diff`, `grep`, sample-overlap check with `python3 -I` — all exit 0
- NOT run (per the work order): `PipelineDriver`, `CandidateRecallTool`. Nothing written under `docs/agent-runs/**`.

TEST RESULTS:
Definition of done, `sbt check`, exit 0 (full log: /private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/03d3809f-a2ce-45ba-875a-bcd276e08c01/scratchpad/check.log):

```
Test run org.scholarchain.hadoop.Phase4JsonlExportSpec finished: 0 failed, 0 ignored, 20 total 3.693s
...
Test run org.scholarchain.hadoop.adversarial.DefectsSpec finished: 0 failed, 0 ignored, 9 total 52.233s
[info] Passed: Total 645, Failed 0, Errors 0, Passed 644, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 648, Failed 0, Errors 0, Passed 648
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880
[success] Total time: 293 s (0:04:53.0), completed Nov 10, 2026, 1:10:00 PM
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 83 total 0.137s
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[success] Total time: 1 s, completed Nov 10, 2026, 1:10:01 PM
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```
(Suite totals 645 / 292 / 648 / 880 across the aggregated projects plus 83 meta-build; `scalafmtCheck` clean.)

Fails-before evidence (implementation temporarily reverted to the three-spec `Specs` and `hadoop-jsonl-export/1`, then restored verbatim from a backup copy; the restore was byte-checked with `git diff --no-index`):
```
==> X ...Phase4JsonlExportSpec.golden: line counts and key digests over the committed samples
==> X ...Phase4JsonlExportSpec.running the export twice on one run gives identical bytes
        java.nio.file.NoSuchFileException: .../out/works.jsonl
==> X ...Phase4JsonlExportSpec.L3: a valid stream with part files but zero records exports as an empty file
==> X ...Phase4JsonlExportSpec.works.jsonl holds every source's WorkRecord, including both sides of a same-DOI work
        munit.FailException: ...:420 works.jsonl must be written
==> X ...Phase4JsonlExportSpec.works.jsonl is additive: the three earlier files keep their exact bytes
==> X ...Phase4JsonlExportSpec.the export manifest declares the works stream, its contract and the bumped version
==> X ...Phase4JsonlExportSpec.an invalid record in the works stream fails the whole export and writes nothing
Test run ...Phase4JsonlExportSpec finished: 7 failed, 0 ignored, 20 total
```
After the change: `Phase4JsonlExportSpec` 20 tests, 0 failed.

What changed in the spec (4 new tests, 3 existing ones extended):
- `works.jsonl holds every source's WorkRecord, including both sides of a same-DOI work`: the file is written; `FileInfo.lines` matches the file; every line starts with `{` and parses with `Contracts.read[WorkRecord]`; keys are the record `workId`s and are sorted; at least one `doi:` work ID is carried by ≥2 distinct `source` values; each such work ID appears exactly once in `selected-works.jsonl` (the collapse the tool hit); `winners.keySet ⊆ works keySet` (no selected endpoint missing from the lookup).
- `works.jsonl is additive: the three earlier files keep their exact bytes`: exports the same run twice, once with `Specs.take(3)` (the old output set) and once with the full `Specs`, and asserts the three `.jsonl` files are byte-equal between the two; `works.jsonl` absent in the first and present in the second; manifest `files` order is `selected-works, match-candidates, pair-candidates, works` and the legacy manifest's array equals the first three entries.
- `the export manifest declares the works stream, its contract and the bumped version`: schema `jsonl-export-v1`, `exportVersion` `hadoop-jsonl-export/2`, works entry `sourceStream=works`, `contract=WorkRecord`, `lines` and `sha256` matching the file on disk.
- `an invalid record in the works stream fails the whole export and writes nothing`: a hand-written SequenceFile row `{"workId":"doi:10.1/bad"}` gives `works: invalid WorkRecord (...)` and `!Files.exists(out)`.
- Extended: golden counts now `86 / 133 / 370 / 158`, plus a path-independent golden digest of `workId|source` per works line = `6f07e9489b94ee708ccb3755009be8dedc39f948f5a19b0133a790239a6ab70c`; the byte-identical-twice test now also covers `works.jsonl`; the L3 empty-stream expectation includes `works.jsonl -> 158`.

VALIDATION RESULTS:
- Determinism: `works.jsonl` is byte-identical across two exports of the same run (existing twice-identical test, extended to the new file); sort is the SequenceFile key then the JSON text, so repeated `workId`s (expected for an all-source stream) are still totally ordered. 158 lines vs 86 winners on the committed samples.
- Byte-identity of the three old files: proved mechanically by the additive test (same-run export with and without the new spec), not only by inspection. The new spec is APPENDED last, so neither file bytes nor manifest entry order for the old three change.
- All-source property is real in the committed samples (checked read-only with `python3 -I` over `datasets/samples`): 32 DOIs shared between the DBLP sample and the OpenAlex sample, 40 between DBLP and Crossref — so both endpoints of a cross-source same-DOI work are present in `works.jsonl` and only one in `selected-works.jsonl`.
- Behaviour preserved: bare JSON lines, no `key<TAB>`, every value through `Contracts.read` with one invalid value failing the whole export before any write, `_SUCCESS` + `run-manifest-v1` with matching `runId` required, non-empty output directory refused, `_SUCCESS`-less/partial/foreign runs refused, cleanup-on-write-failure semantics, exit 2 on failure — all still covered by the pre-existing tests, which pass unchanged.
- Provenance: the new file is enumerated in `export-manifest.json` with `sourceStream`, `contract`, `lines`, `sha256`, alongside the unchanged `inputRunId`, `inputRunDirectory`, `inputRunManifestSha256`, `datasetSnapshot`, `pipelineExecutor`, `ruleVersions`, `blockingRuleVersion`, `featureVersion` and sort rule.
- Formatting/lint: `scalafmtCheck` clean inside `sbt check`.

ASSUMPTIONS:
1. Version decision (constraint 4): manifest SCHEMA stays `jsonl-export-v1`; the exporter version is bumped `hadoop-jsonl-export/1` -> `hadoop-jsonl-export/2`. Reasoning: the manifest's field names, types and meanings are unchanged — `files` was already a self-describing list keyed by `file`/`sourceStream`/`contract`, so a consumer that reads the three older files, or looks an entry up by name, is unaffected; nothing was renamed, removed or redefined. That is an additive change, and a schema bump would force every reader (including the committed `export-manifest.json` fixture's documented schema string in entity-resolution, which I may not edit) to be revised for no semantic gain. What DID change is the output SET, and that is exactly what `exportVersion` identifies, so it is bumped: a three-file export is recognisable by `hadoop-jsonl-export/1`, a four-file one by `/2`. Applied consistently in code, the scaladoc, the README tables and the new manifest test. Nothing in the repo reads `exportVersion` programmatically (grep: only `modules/hadoop`, the fixture `SOURCE.txt`/`export-manifest.json`, and a Phase 5 report), so the bump breaks no consumer.
2. `works.jsonl` is appended LAST in `Specs` (not inserted alphabetically or first) so the three older files and their manifest entries keep their bytes and order.
3. One small production seam was added for the test: the existing `private[hadoop] exportRun(runDir, outDir, writer)` gained a defaulted `specs: Vector[Spec] = Specs` parameter, so the test can reproduce the former three-file output set and diff bytes. Public `exportRun(runDir, outDir)` and existing callers are unchanged; nothing outside the module can see it.
4. Duplicate `workId` lines in `works.jsonl` are intended, not a defect: the pipeline groups works per (source, id) and emits the plain work ID as the SequenceFile key, so one line per source survives. Documented in the scaladoc and README.
5. `modules/hadoop/README.md` has no section literally titled "Version bumps"; I kept the version-bearing statements accurate instead — the export output table (`jsonl-export-v1` / export `hadoop-jsonl-export/2`), the new explicit "Version decision" paragraph, the `works` row of the "Streams and schemas" table (now marked ALL-SOURCE), and the golden-test line `86 / 133 / 370 / 158`.
6. The documented 2026-11-06 local-run sha256 block in the README was left untouched and is now annotated as predating `works.jsonl`; I recorded the harness line count (158) and the path-independent key digest instead of inventing a sha256, since the work order forbids me running the pipeline. The local sha256 for `works.jsonl` must come from the orchestrator's pipeline run.
7. 158 lines and the works digest are pinned from the harness run over the committed samples; they are path-independent (work ID and source only), unlike the file sha256, which embeds the local `provenance.inputPath`.

RISKS:
- No hook or permission block occurred; nothing was blocked, rephrased or worked around. The Stop hook fired `BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes` while `sbt check` was still running; it cleared when the gate passed and the hook recorded `.claude/.last-test-run` itself. I did not touch the marker.
- `modules/entity-resolution/src/test/resources/phase4-sample/` is the committed 3-file export and now lags the exporter: it has no `works.jsonl` and its `export-manifest.json` says `hadoop-jsonl-export/1` with three `files` entries. That fixture is correct as a historical record of a `/1` export, so nothing is broken today, but `CandidateRecallTool --all-source-works` cannot be exercised from the committed fixture until its owner refreshes it. See BLOCKED-ON OWNER.
- `docs/entity-resolution.md:509` and `docs/agent-runs/phase-05/agent-reports/...` still describe a three-file export; both are outside my ownership.
- The export reads a whole stream into memory (pre-existing limitation). `works` is larger than `selected-works` (158 vs 86 lines on the samples; proportionally larger on real data), so the memory ceiling for a local export is now set by the all-source stream. Fine for local samples; unchanged recommendation not to use this for a full run.
- Two `sbt check` invocations overlapped early on (one had been auto-backgrounded); both finished exit 0 and the final captured log is a clean single run. No partial-state risk, but worth knowing why the first log is empty.
- `works.jsonl` carries one record per source, so a consumer must not assume `workId` is unique in it; a naive map-by-workId load silently keeps one endpoint. Documented in both the scaladoc and the README.

MANUAL ACTION REQUIRED: none from me. For the gate: the orchestrator runs `PipelineDriver` and then `Phase4JsonlExport --run-dir <run> --output <new dir>` and records the real `works.jsonl` line count and sha256 as Phase 5 evidence (I did not run either, as instructed).

BLOCKED-ON OWNER: `entity-resolution-engineer` — the committed export fixture `modules/entity-resolution/src/test/resources/phase4-sample/` needs a `works.jsonl` (and a refreshed `export-manifest.json` with the fourth `files` entry and `exportVersion` `hadoop-jsonl-export/2`) before `CandidateRecallTool --all-source-works` can be exercised against the committed sample; the documented sha256 values in `docs/entity-resolution.md` for the three existing files are unaffected because those files are byte-identical. I did not edit that directory or those docs. Also `documentation-engineer` for `docs/entity-resolution.md:509`, which still names a three-file export.

BLOCKED-ON EVIDENCE: none for this work order (`sbt check` output pasted above). The real local-run `works.jsonl` sha256 is pending the orchestrator's pipeline run, which the work order assigns to the orchestrator, not to me.

NEXT GATE: my primary gate — local or EMR sample run plus deterministic output checks (orchestrator runs `PipelineDriver` + `Phase4JsonlExport`, confirms `works.jsonl` carries both endpoints of a cross-source work and is byte-identical on a repeat export), then `code-reviewer` and the human. I do not pass my own gate.
