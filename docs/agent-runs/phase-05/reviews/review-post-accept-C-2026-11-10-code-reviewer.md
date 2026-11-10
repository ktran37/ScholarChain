# Review: code-reviewer, P5-WO-POST-ACCEPT-C (group C code review)

Saved verbatim by the orchestrator on 2026-11-10 from the reviewer's final hand-back message (transcript a4d16a5c5418ea24d). The text below the rule is the reviewer's own words, unedited. Reviewed range: d8d3bff..37bf476.

---

VERDICT: APPROVE WITH CONDITIONS

Short answer: I found nothing in group C that should make the gate owner reconsider accepting it. There are no HIGH findings. There are two MEDIUM findings, both about documentation that claims more than the code does, and should be fixed. The code changes are tested, stay inside module boundaries, and the provenance version bumps are recorded. Data expansion stayed within the approval bounds as far as the committed evidence can show.

Direct answers to the work order:
- **H1 (DOI normalization):** group C does NOT implement H1. `docs/agent-runs/phase-04/handoff-phase5.md` line 7 marks H1 "RESOLVED IN PHASE 4 (2026-11-06)" with DoiSpec, RepairPassSpec, EdgeCasesSpec and MissingFieldSpec. `git diff --stat d8d3bff 37bf476` shows no change to `Doi.scala` or `DoiSpec.scala`, so the staging plan's guess ("Likely the H1 DOI fix", line 17) is wrong. What the group C core changes actually are:
  - the F11 evidence-limit contract (`EVIDENCE_LIMIT_EXCEEDED`, `entityResolution.maxEvidencePerDecision`);
  - the `rd-v1` and `cl-v1` ID grammar and `StableIds` functions;
  - the `resolution-decision-v1` and `canonical-link-v1` schema versions, kept outside `SchemaVersions.all` so Phase 4 run IDs do not change.
  - The only DOI-related group C change is in the adversarial suite: `CrossModuleSpec` lines 156 and 193 drop the `|| d.contains('%')` escape, so the DOI assertions are stricter.
- **H2 (spaceless CJK blocking):** implemented in hadoop (`CjkNameKeys.scala`, `BlockingLogic.scala` 268-287 and 381-518). It is tested by `CjkBlockingSpec` (key policy, bounds, counters, determinism, coarse drop at 200/201) and the retargeted `UnicodeAdversarialSpec` test. The rule version was bumped to `hadoop-blocking/2`, pinned in `PipelineSpec`, with the run-ID change recorded in `modules/hadoop/README.md`.
- **Duplicate `CjkNameKeys` (round 1 F7/F8):** two copies remain, and they can drift. See L1.

## Findings (most severe first)

**M1 MEDIUM. Hadoop README overstates what a coarse-block drop loses.**
- Where: `modules/hadoop/README.md`, "CJK name keys" section, coarse-block paragraph.
- Owner: `hadoop-engineer`.
- The README says: "Nothing is lost: the same names remain in the WHOLE/PREFIX2/SUFFIX2 blocks."
- That is false for pairs linked only by `NAME_CJK_FIRST1_LEN`:
  - A 2-code-point name has no PREFIX2 or SUFFIX2 key (`CjkNameKeys.scala` lines 100-104). The coarse key is its only link to any differently spelled name, for example the simplified/traditional pair 王伟/王偉 that the README lists as a known limit.
  - For n >= 3, names that share only the first character and the length (for example 王小明 and 王大红) are linked only by the coarse key.
- When a coarse block passes 200 members, `BlockingLogic.scala` lines 446-450 and 457-478 drop it and emit no candidates. The drop is counted and gets a summary row, but those candidate pairs are lost. For common surnames (王, 李, 张) at real DBLP/OpenAlex scale the `X:2` and `X:3` blocks will very likely pass 200, so the coarse key will rarely produce candidates.
- To close: reword to say the drop removes the pairs that only the coarse key links, and keep the "recall unmeasured" statement next to it.

**M2 MEDIUM. The configured evidence bound is required but nothing reads it, and the root README does not say so.**
- Where: `README.md` lines 2668-2670; `ConfigModel.scala` (`maxEvidencePerDecision`); `ConfigSchema.scala` line 117; `ConfigValidator.scala` line 191.
- Owners: `documentation-engineer` (README text); the human decides whether to wire the value in (`entity-resolution-engineer`).
- Nothing in production calls `evidenceLimitValidator`. `git log -S evidenceLimitValidator` and `git log -S maxEvidencePerDecision` list no `modules/entity-resolution` file. Production always applies the code-level 64 through the default `ResolutionDecision.validator` (`ResolutionModel.scala` line 254), so a deployment that sets 10 or 100 changes nothing.
- `docs/entity-resolution.md` lines 590-594 and 1016-1017 disclose this. The README config example does not: it reads as if the value takes effect.
- The new required field is also an incompatible change to `config-v1`: a v1 document that was valid at `d8d3bff` now fails with `MISSING_FIELD`, and `SchemaVersions.Config` is still `config-v1`. This was recorded in `run-status.md` ("This is a breaking config change (config-v1)"), the human chose option (a), and no committed config file breaks (`git log -S llmBandMax` lists only core and README). The version itself was not bumped.
- To close: add one line to the README saying the loaded value is not applied by any production path today; record whether `config-v1` needs a bump (human or `domain-engineer`).

**L1 LOW. The two `CjkNameKeys` copies remain and parity is only partly checked.**
- Where: `modules/hadoop/.../CjkNameKeys.scala` and `modules/entity-resolution/.../blocking/CjkNameKeys.scala`.
- Owners: `hadoop-engineer`, `entity-resolution-engineer`, `test-engineer`.
- The `keys()` logic is identical today.
- What is checked: `CjkGoldenParitySpec` checks hadoop against the 27 golden vectors, and the entity-resolution `GoldenVectorsSpec` ("no drift", line 114) ties the entity-resolution copy to the same file.
- What is not checked:
  - The `hasCjk` and `isCjkCp` routing predicate (hadoop has its own copy; entity-resolution uses `NameParser.isCjkCp`). Round 2 already noted this.
  - The constants: `CoarseBlockSizeCap = 200`, `MaxRawChars = 512` (entity-resolution hard-codes 512).
  - Any input outside the 27 vectors.
- `CjkNameKeys.Version` (`name-keys-cjk/1`) appears in no provenance or producer-version line (`PipelineDriver.scala` lines 136-148). A future policy change is visible only if someone also bumps `hadoop-blocking`.
- Hadoop's test reads a file inside `modules/entity-resolution/golden/`. That couples the two modules through test data, not code; `build.sbt` lines 126-127 and 139-140 show both depend only on `core`.

**L2 LOW. The download-cap evidence for the data expansion is not committed.**
- Where: `datasets/samples/expansion/crossref-works-expansion.provenance.json`, `datasets/scripts/lib/sc_common.py` lines 219-251, `datasets/scripts/expansion_ledger.py` lines 71-114.
- Owner: `dataset-engineer`.
- The request ledger is untracked and the sidecar has no downloaded-bytes counter. The 10,000,000-byte cap is supported only by agent claims in `run-status.md` (260,337 to 260,590 bytes after P5-WO-33/34, then 361,900 cumulative after P5-WO-36).
- Small accounting gaps:
  - On a truncated response, `ledgered_request_with_headers` reads `cap+1` bytes but records `cap`.
  - An exception outside the caught classes (for example `http.client.IncompleteRead`) escapes before the ledger row is appended.
  - Redirect bodies are not counted (`fetch_crossref_author_retry.py` disables redirects; `sc_common` does not).
- Bounds checked against `human-gate-data-expansion.md`:

| Bound | Limit | Observed |
|---|---|---|
| Works committed | 400 | 30 |
| Committed file size | 1,000,000 bytes | 160,669 |
| Committed total | 3,000,000 bytes | 1,269,773 claimed |
| Crossref sample total (`sample_limits`) | 900,000 bytes | 365,501 (= 204,832 + 160,669, matches the manifest) |

  - No ORCID or new source; DBLP not used.
  - Generic User-Agent (`sc_common.py` line 83); no mailto.
  - It stopped on 429 and did not retry.
- Personal data: the committed JSONL has no `@`, `email`, `ORCID`, `abstract`, `mailto`, `token` or `api_key` strings. Author entries hold only affiliation, family, given, role and sequence, which fits `personal-data.md`.
- Still open, as the human noted in `human-gate-expanded-manifest.md` lines 16-17: whether the eight Crossref requests happened before or after the stop decision.

**L3 LOW. The adversarial suite now pins an empty input directory as a successful empty run.**
- Where: `tests/adversarial/.../DuplicateIdSpec.scala`, the test starting near line 381.
- Owners: `test-engineer` and `hadoop-engineer`; human to confirm.
- The new test is stronger than before in one way: a missing input file must now be `Left`, where the old assertion was `isLeft || empty`.
- It also pins that an empty DBLP directory produces a complete run with zero works. An empty S3 prefix would then yield a "successful" empty run. Confirm that is intended.

**L4 LOW. The hostile-XML evidence test does not use the production parser settings.**
- Where: `modules/hadoop/.../SecureXmlHostileSpec.scala` lines 72-92.
- Owner: `hadoop-engineer`.
- The "raw JDK throws only XMLStreamException" test builds a factory with only `SUPPORT_DTD=false`. Production (`SecureXml.scala` lines 111-128) also sets external-entities off, entity replacement, coalescing and more. The test asserts at least 30 inputs fail, while the comment says 44 of 53.
- Parsing safety is not weakened: the `SecureXml` change is comment-only, and the second test runs the 53 inputs through the production `SecureXml.parse` and fails on any escaping `Throwable`. The production factory is `newDefaultFactory()` (JDK built-in), so Woodstox on the Hadoop classpath is not picked up.

**I1 INFO. `rd-v1:` and `cl-v1:` became reserved namespaces.**
- Where: `IdFormat.scala` lines 96-97 and 107-108.
- `rd-v1:` and `cl-v1:` strings were accepted as generic work IDs before and are rejected now. Tested in `ResolutionContractsSpec` lines 807-817. Phase 4 data has no such namespace. I saw no doc note for this tightening.

**I2 INFO. The "`all` is unchanged" test is weaker than its name.**
- Where: `ResolutionContractsSpec` line 794.
- It checks only that `all` and `resolution` do not overlap, not that `all` equals the Phase 3 set. Phase 4 run-ID stability depends on `all` (`PipelineDriver.scala` line 148).

**I3 INFO. The stricter `PipelineDriver` argument parsing is safe for the existing script.**
- Every flag `scripts/run-bounded-pipeline.sh` passes (lines 189-203) is in `ValueFlags`. A malformed `--sv`, which was silently dropped before, is now exit 2.
- Tested by `PipelineDriverArgsSpec`, including a subprocess test of exit 2 and nothing written.
- No output-format change, so leaving `hadoop-pipeline/2` unbumped is correct.

**I4 INFO. STRICT mode is gone and the last expected-fail test is now a normal test.**
- `run-adversarial.sh` is now a wrapper around `sbt adversarial/test`; STRICT mode and `expectedFail` were removed.
- `git log -S expectedFail` shows the only expected-fail test was the CJK one, which is now an ordinary test that passes. The retarget was disclosed as round 1 judgment 3.
- The hadoop adversarial diffs otherwise turn `>=` assertions into exact equalities (`CommonNameSpec`, `DefectsSpec`, `DuplicateIdSpec`) and replace invisible literal characters with `\u` escapes. Spot check: the old NBSP at `UnicodeAdversarialSpec` line 289 did not match an ASCII-space grep, which fits the new ` `.

**I5 INFO. No fail-before evidence for the H2 tests.**
- The `hadoop-engineer` report (`agent-reports/hadoop-engineer-wo04-report.md` line 11) says the H2 tests were written after the code. The tests can fail (exact keys, counters, 200/201 boundary), but there is no fail-before evidence (CLAUDE.md rule 2).

## Boundaries, ownership, provenance
- **Module boundaries:** the core changes add no Hadoop, Spark or AWS types (only `java.util.regex` and `java.time`). `hadoop` and `entityResolution` each depend only on `core` (`build.sbt` lines 126-127 and 139-140).
- **Ownership:** every changed path sits in its owner's territory per `docs/agents.md`: `modules/core/**` domain-engineer, `modules/hadoop/**` hadoop-engineer, `tests/**` test-engineer, `README.md` documentation-engineer, `datasets/**` dataset-engineer. Per-file authorship cannot be proven from git (one commit); I relied on the condensed agent reports.
- **Provenance:**
  - `hadoop-blocking/2` bump recorded with before/after run IDs.
  - `FeatureVersion` left unchanged with a stated reason.
  - `SchemaVersions.all` kept unchanged.
  - The expansion sidecar records per-record seq, URL, sha256, rule version and seed.
  - Gaps: M2 (`config-v1` not bumped) and L2 (byte total not committed).

## Coverage
- **Read the full diff (`d8d3bff..37bf476`):**
  - core: `IdFormat`, `SchemaVersions`, `StableIds`, `Validator`, `Violation`, `ConfigModel`, `ConfigSchema`, `ConfigValidator`, `ConfigFixtures`, `HoconDocumentParserSpec`;
  - hadoop: `BlockingLogic`, `Counters`, `SecureXml`, `PipelineDriver`, `BlockingLogicSpec`, `PipelineSpec`, `modules/hadoop/README.md`;
  - adversarial: `run-adversarial.sh` and all 8 hadoop adversarial spec diffs;
  - root: `README.md`;
  - datasets: `dataset-manifest.yaml`, `personal-data.md`, `sc_common.py`.
- **Read in full:**
  - specs and code: `EvidenceLimitSpec`, `EvidenceLimitConfigSpec`, hadoop `CjkNameKeys`, `CjkBlockingSpec`, `CjkGoldenParitySpec`, `PipelineDriverArgsSpec`, `SecureXmlHostileSpec`, entity-resolution `CjkNameKeys`;
  - scripts: `expansion_ledger.py`, `openalex_retry_attempt.py`;
  - records: the three human-gate records (data-expansion, crossref-author-retry, expanded-manifest), the staging plan, the Phase 4 handoff, review rounds 1 and 2, the `hadoop-engineer` wo04 report and the `build-engineer` adversarial-edge report.
- **Sampled:**
  - code: `ResolutionModel.scala` lines 1-80 and 185-305 (group A, for F11 context); `ResolutionContractsSpec` lines 790-826; `IdFormat` lines 60-169; `BlockingLogic` lines 225-519;
  - scripts: `fetch_crossref_author_retry.py` lines 1-300; `fetch_expansion_sample.py` lines 344-463 plus a grep; `test_expansion_commit.py` lines 1-60;
  - data: the sidecar lines 1-120 and 380-445; the expansion JSONL through jq and grep;
  - docs and records: `docs/entity-resolution.md` lines 576-597 and 1012-1019; `run-bounded-pipeline.sh` lines 185-204 and 374-389; the round-59 sbt log tail; greps of `run-status.md` and `human-decisions-2026-11-07.md`; the `build.sbt` `dependsOn` lines; the `SecureXml.scala` factory lines.
- **Not read:**
  - the rest of `fetch_crossref_author_retry.py`, the `stratum_b` selection in `fetch_expansion_sample.py`, and the rest of `test_expansion_commit.py`;
  - the `SecureXml.scala` body and `ConfigResolver`;
  - the untracked ledger and validator output;
  - all group A entity-resolution and erpipeline adversarial specs.

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P5-WO-POST-ACCEPT-C, read-only review of the Phase 5 group C changes (core contract changes, hadoop H2 and related, Hadoop adversarial suite, root README, datasets expansion) between `d8d3bff` and `37bf476`.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN (exit 0 unless noted):
- `git diff --stat` over the scope;
- `git show 37bf476 --stat`;
- `git diff` on each group C path set;
- `git diff --stat` on Doi paths (empty);
- `ls` on the module directories (exit 1 for the nonexistent `config` and `resources` directories);
- `git log -S` for `llmBandMax`, `maxEvidencePerDecision`, `evidenceLimitValidator`, `hadoop-blocking/1`, `hadoop-blocking/2`, `PipelineDriver`, `expectedFail`, `ledger_total_bytes`;
- `git show <file> | grep`, `git show <file> | cut`, `git show <file> | jq`, `git show <file> | tail` for single-pattern lookups.
TEST RESULTS: not run. `sbt` is outside the reviewer allowlist. I read the committed log `docs/agent-runs/phase-05/verification/round59-orchestrator-sbt-check-final.txt` tail: `SBT_EXIT_STATUS=0`; 648 / 880 / 680 (1 skipped) / 292 passed, build 83 passed. I did not verify that this log matches the tree at `37bf476`.
VALIDATION RESULTS: by reading: module graph intact; core free of Hadoop, Spark and AWS types; `SchemaVersions.all` unchanged; script flags compatible with the strict parser; expansion within the stated bounds (agent-reported byte totals); no secrets or e-mail addresses in the committed expansion JSONL.
ASSUMPTIONS:
1. The condensed agent reports correctly say who authored each file.
2. The round-59 log was produced on the tree that was committed.
3. The byte totals in `run-status.md` are accurate (the ledger is untracked).
RISKS: Seven of my Bash calls were blocked by the guard, all for my own syntax. Verbatim:
- (a) "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer" (twice, for a `\|` or `\.` in a grep pattern);
- (b) "piped command not allowed for code-reviewer: evidenceLimit";
- (c) "piped command not allowed for code-reviewer: 9c\"";
- (d) "piped command not allowed for code-reviewer: resolutionDecisionId";
- (e) "piped command not allowed for code-reviewer: keys]";
- (f) "command not on the code-reviewer read-only allowlist: git grep -n expectedFail d8d3bff -- tests".
After each block I issued a different plain allowlisted command, as the guard's "Instead" text directs: single-pattern greps with `-e`, `git log -S`, or the Read tool. I did not encode or split a blocked command. The orchestrator may judge whether that counts as acceptable.
MANUAL ACTION REQUIRED:
- The human decides whether the M2 evidence bound should be wired in or documented as having no effect, and whether `config-v1` needs a version bump.
- The human confirms whether L3 (an empty input directory gives a successful empty run) is intended.
BLOCKED-ON OWNER:
- `hadoop-engineer`: M1 README wording; L4 test factory settings (optional).
- `documentation-engineer`: M2 README line.
- `dataset-engineer`: L2, add a downloaded-bytes counter to the sidecar (optional).
- `hadoop-engineer`, `entity-resolution-engineer`, `test-engineer`: L1 parity of `hasCjk` and the constants (optional).
BLOCKED-ON EVIDENCE: none for this verdict. To confirm L2 mechanically, the untracked request ledger would be needed.
NEXT GATE: the human gate owner decides whether to record the M1 and M2 conditions against the accepted group C exception; then the owner fixes are routed and re-reviewed.
