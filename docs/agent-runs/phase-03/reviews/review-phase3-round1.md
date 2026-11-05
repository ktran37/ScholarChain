# Phase 03 review (project Phase 3: contracts, configuration, dataset manifest)

Review round 1. Reviewer: `code-reviewer` (read-only: Read, Grep, Glob, and an allowlisted Bash). Assembled by the orchestrator from the reviewer's final report; text is the reviewer's, with layout adjusted and the A-to-K responses kept in the reviewer's order. This file is named `reviews/review-phase3-round1.md` because `review.md` in this directory is the committed amendment A review (see "Orchestrator note on this file name" at the end).

## Verdict

CHANGES REQUIRED (in the role file's vocabulary: APPROVE WITH CONDITIONS). The reviewer found nothing that warrants REJECT.

- Finding 1 blocks the commit.
- Findings 2 to 8 are cheap to fix now and expensive once Hadoop, Spark and storage persist data in these formats. Fix them before the consumers start, or have the human accept them explicitly.
- Findings 9 to 19 are accept-or-fix.

Gate status against the six gate items (reviewer's account):

1. Provenance: types require it, and the validators reject null, absent and blank provenance on all 19 non-Provenance contracts. Enforcement is boundary-only (finding 4).
2. Wire tests: 21 byte-exact goldens, read back to equal records. They pass per the orchestrator's evidence.
3. Manifest validation: passes per the orchestrator's rerun.
4. Bounded scripts: confirmed by reading every script.
5. Pair order and time-window tests: present and passing per the orchestrator's evidence.
6. Nothing invented: only consistency is verified (see H).

## Ranked findings

**1. HIGH. Staging hazard from `datasets/.cache`.** Location: `.gitignore:1-22` (no `datasets/.cache` entry); `datasets/.cache/**`.
- Defect: `git status` shows the whole of `datasets/` as `??`, which includes about 44.7 MB of untracked material: `dblp/extract/dblp-2026-11-01-head-8388608.xml` (44,654,124 bytes, 85,720 DBLP records with real author names and ORCID iDs); two copies of the ORCID XSDs (`.cache/orcid/xsd` and `.cache/orcid/xsd-cc7e9f18`); an old `dblp.dtd` and duplicate samples; several items of unrecorded origin, created 15:03-15:17 local on 4 Nov, before this work order (their provenance names a script, `datasets/scripts/lib/orcid_synthetic.py`, that does not exist).
- Scenario: `git add datasets/` or `git add -A` commits all of it. That would commit the XSDs that `fetch_orcid_xsd.py:3-8` and `schemas/orcid.md:3` deliberately keep out (MIT-style header, no SPDX), roughly 1,000 times more real-person data than the 76-record sample the manifest describes, and break `repository_sample_limits` (3,000,000 bytes) without the validator noticing (`validate_manifest.py:491-495` scans only `samples/`).
- Fix: build-engineer adds `datasets/.cache/` to `.gitignore`, and the human stages by path. Deleting the unknown-origin items is a human decision (data destruction is human-only).

**2. HIGH. Work ID and DOI normalization is incomplete, so one work can get two IDs.** Locations: `StableIds.scala:66-86` (esp. 75-78), `IdFormat.scala:85-90`, `Validator.scala:212` and `217-220`, `StableIdsSpec.scala:43-60`.
- Defects: (a) `workId("doi", x)` lower-cases and percent-encodes but does not strip a doi.org URL, does not percent-decode, and applies no Locale. (b) `IdFormat.isWorkId("doi:10.1234/EXAMPLE")` is true, and `workValidator` does not tie `workId` to doi, source or sourceRecordId. (c) The DOI-shape branch (`StableIds.scala:77-78`) has no test.
- Scenarios: a DOI taken from a URL form (`schemas/dblp.md:39` says "pick DOIs by prefix" and gives no decoding rule) as `10.1002/%28sici%29` becomes `doi:10.1002/%2528sici%2529`; the same DOI from Crossref becomes `doi:10.1002/(sici)`. A producer that skips StableIds writes `doi:10.1234/EXAMPLE` and passes validation. Mention IDs (`am-v1`) hash the work ID, so they diverge too.
- Fix (domain-engineer): one DOI canonicalizer in core; make `isWorkId` enforce it for the `doi` namespace; add tests.

**3. MEDIUM. The malformed-ID rule has gaps, and node ID namespaces are not disjoint.** Locations: `IdFormat.scala:109-113` (isEntityId), `:133-140`, `:143`; `Validator.scala:411`.
- Defect: Venue, Institution and Topic accept any namespaced ID except orcid, s2author and snapshot. That includes researcher IDs (`openalex:A123`), mention IDs (`am-v1:<hex>`), edge IDs and DOI work IDs. `MatchDecision.sourceId` and `targetId` are only checked for non-blank.
- Scenario: `GraphNode(nodeType=Venue, nodeId="openalex:A123")` validates. Neptune node IDs are global, so a venue upsert merges into or overwrites a researcher node. An ER job can emit `MatchDecision(sourceId="garbage")` without a violation.
- Fix: per-kind prefix or shape rules, and `isAnyNodeId` checks for MatchDecision ends. Add tests.

**4. MEDIUM. The provenance guarantee is opt-in, and the violation code is inconsistent.** Locations: `ScholarPickler.scala:15` (public object); `WorkModel.scala:47` and the sibling `given rw` lines; `Contracts.scala:84-89`; `Violation.scala:9-10`; `ValidationSpec.scala:49` and `96-100`.
- Defects: `ScholarPickler.read` and `write` skip every validator, and the codecs are public, so a Hadoop mapper or Spark writer using them bypasses all six rules. Records can be built with `provenance = null` (the tests do it themselves). `Contracts.translate` returns MISSING_PROVENANCE only when the missing key is exactly `provenance`; a missing inner key such as `provenance.runId` becomes MISSING_FIELD (by code reading, not run), contradicting the ViolationCode doc, so reject counters keyed by code will split. No test covers an absent inner provenance key or JSON `"provenance": null`.
- Fix: map keys under `provenance.` to MISSING_PROVENANCE, add the two tests, consider narrowing ScholarPickler visibility. test-engineer should add a cross-module test that each stage boundary runs the validators.

**5. MEDIUM. The config seam can produce no configuration until a parser exists** (separate from the known library blocker). Locations: `ConfigSchema.scala:75` (schemaVersion required, envOverridable=false); `ConfigResolver.scala:51` and `72`; `ConfigLoader.scala:50-62`; `ConfigLoaderSpec.scala:84-87`.
- Defect: `load(Vector.empty, Unavailable, completeEnv)` always returns `Left(MISSING_FIELD schemaVersion)`. There is no env-only success path and no test of one. The empty-input test asserts only `contains(MISSING_FIELD)`.
- Scenario: service-engineer, rag-engineer and storage-engineer cannot obtain a `ScholarChainConfig`, even in tests, until a library is approved. A workaround exists (call `ConfigResolver.resolve` with one in-code layer `{"schemaVersion":"config-v1"}`) but is undocumented.
- Fix: default or inject the version when zero documents are supplied, or add an env-only entry point, and add a full-environment test.

**6. MEDIUM. Locale-dependent case mapping inside ID functions**, against the "output depends only on arguments" promise. Locations: `StableIds.scala:75` (`toLowerCase`), `:109` (`toUpperCase`), `:316` (`kind.toString.toLowerCase`); `Enums.scala:44` (`slug`); `Validator.scala:218`.
- Scenario: under a Turkish default locale, `PUBLICATION.slug` becomes "publıcatıon", so evidence IDs fail the `[a-z]+` pattern (`IdFormat.scala:35`); `syntheticEntityId(Institution, ..)` yields "ınstitution-v1", which fails the namespace regex. No test covers it.
- Fix: `Locale.ROOT` everywhere, plus one test run with a Turkish default locale.

**7. MEDIUM, needs a decision. `EvidenceItem.score` is restricted to [0,1].** Locations: `Validator.scala:610`; `AnswerModel.scala:9-11`.
- Scenario: `Contracts.write` refuses any item whose score is a raw cosine similarity (negative values), a BM25 score above 1, or an S3 Vectors distance. S3 Vectors returns a distance when asked (from the reviewer's memory; should be checked in the AWS docs). rag and storage must normalize.
- Verdict on G: acceptable only if the normalization rule is written down for rag-engineer and storage-engineer, with a test in rag. Otherwise relax to a finite number plus a separate normalized field. Decide before rag starts.

**8. MEDIUM. Test adequacy and CLAUDE.md rule 2.**
- Rule 2 evidence: the config tests were not run red before implementation. The substitute is nine mutation checks, which exist only as the agent's claim (`agent-reports/domain-engineer-report.md`). Scratch scripts and logs are not in the repo, and the orchestrator did not reproduce them. Indirect support for restoration: each mutation was caught by at least one test and the final `sbt check` is green, so a surviving mutation would have failed.
- Strong tests: precedence order, unknown keys, placeholder no-echo, no-defaults, the six named rules (each has a rejecting and an accepting case), pair order, and the wire goldens.
- Weak or vacuous tests: `CodecSpec.scala:15-35` — the enum round-trip compares `wire(v)` with the same `toString` the codec uses, so renaming `QueryOperation.SHORTEST_PATH` passes every test while breaking stored data; only MatchOutcome, VerificationStatus, GraphEdgeType and GraphNodeType have their value sets pinned (SourceType, EvidenceType, QueryOperation and CollaborationMetric do not). `ConfigSchemaSpec.scala:64-67` checks length 4 and one substring only. `StableIdsSpec.scala:353-365` (purity) cannot detect locale dependence.
- Missing boundaries: config thresholds are never tested as accepted at exactly 0.0 and 1.0 (`ConfigResolverSpec.scala:348-356`, rejecting cases only); bucket length 3 and 63 accept cases, an IP-like bucket name, and a 253-character host are untested (`ConfigResolverSpec.scala:314-337`); `TimeWindowSpec.scala:32-36` tests years 999 and 10000 rejected but never 1000 and 9999 accepted; the bundle `identityConfidence` 0 and 1 accept cases (`ValidationSpec.scala:197-212`) are missing.
- Fix: freeze all enum value sets with literal strings, and add the boundary and rule-branch tests above. The orchestrator should reproduce at least three mutations before accepting.

**9. MEDIUM-LOW. The schema-version mechanism is inert.** Locations: `SchemaVersions.scala:8-10`; `Validator.scala:114`; `ScholarPickler.scala:19`.
- Defect: the version lives inside `provenance`, there is one codec per type, and unknown keys are rejected. The `readable` set therefore cannot dispatch to an older decoder.
- Scenario: a work-v2 writer cannot be read by v1 readers; v1 files already on S3 cannot be read by a v2 codec if fields differ.
- Fix: read `provenance.schemaVersion` first and pick the codec, or document lockstep upgrades before Hadoop writes data lake files.

**10. MEDIUM-LOW. Constructors that throw.** Locations: `TimeWindow.scala:9-13`; `CollaborationModel.scala:20-24`, `62-65`.
- Judgement: acceptable for TimeWindow (use `TimeWindow.of`) and for CoauthorEdge. CoauthorPairCandidate is the highest-volume record (all-pairs expansion per work).
- Scenario: `new CoauthorPairCandidate(a, b, ...)` or `.copy` inside a mapper throws on a bad pair, so the task retries and the job fails with no reject counter.
- Condition: work orders for hadoop and spark must require `canonical`, `build` or `Contracts.read`, with an adversarial test from test-engineer.

**11. MEDIUM-LOW. Numeric-string leniency in the reader** (domain assumption 8). Scenario: `"year":"2024"` or `"confidence":"0.5"` is silently accepted and re-serialized. No test pins the behavior (`CodecSpec.scala:146` covers only `true`), so a uPickle upgrade can change it unnoticed. Judgement: acceptable to ship only if pinned by a test; prefer strict for a frozen wire format.

**12. LOW-MEDIUM. ORCID handling.** Locations: `Validator.scala:184-187` and `232`.
- Defects: `AuthorMention.orcid` accepts a URL or lower-case x and stores it raw. The dataset notes show DBLP gives bare iDs while OpenAlex and Crossref give URLs, so exact-string blocking will split one iD into several keys. `CanonicalResearcher.externalIds` values are never validated and are not tied to `researcherId`.
- Design notes, not defects: researcher IDs are stable only within a policy and snapshot (`scid-v1` becomes `orcid:` when an iD is found, and no alias record exists); there is no precedence between orcid and openalex IDs when both exist; the "run manifest" that run IDs refer to has no record type, and `inputDigest` and `configDigest` have no defined algorithm.

**13. LOW-MEDIUM. The dataset validator reports skipped checks as PASS.** Locations: `validate_manifest.py:672-674` and `685-687`.
- Defect: when `xmllint` is absent, or the pinned XSD cache (untracked) is missing, the line is `PASS [xml] ... SKIPPED` and the exit code is 0. The dataset-engineer report says the opposite ("rather than silently passing").
- Scenario: a fresh clone passes `--xml-checks` having validated nothing.

**14. LOW-MEDIUM. Observed dataset facts have no retained raw evidence.** Saved in the repo: the DTD, the Figshare record, and each sample with its provenance sidecar. Not saved: DBLP HEAD response and md5; the OpenAlex `manifest.json` (672 KB, scratch only, only its sha256 recorded); `LICENSE.txt`; WebFetch page summaries. Examples: `dataset-manifest.yaml:89, 104-107, 208, 228-229, 237`. Consequence: these claims rest on the agent's transcript. Fix: save small HEAD or response captures under `datasets/`, or cite a re-runnable command.

**15. LOW. Contact e-mail disclosure differs from the documentation.** Locations: `sc_common.py:76-79` and `133`; `fetch_dblp_sample.py:78-85`; `fetch_crossref_sample.py:18-19` and `70-72`; `dataset-manifest.yaml:526`. If `SCHOLARCHAIN_CONTACT_EMAIL` is set, `mailto:` is sent in the User-Agent to every host (Dagstuhl, Figshare, GitHub, OpenAlex), not only Crossref. The Crossref URL with `mailto=` appears in error text. Not written to any file. Update the documentation or the code.

**16. LOW. Year truncation in GraphEdge property checks.** `Validator.scala:463` and `467` (`y.toInt` on a Long). Scenario: `firstCollaborationYear = "4294969296"` truncates to 2000 and passes.

**17. LOW. Config secrets and placeholders.** `ConfigValidator.scala:20`; `ConfigResolver.scala:38` and `202-221`. The secret-name pattern admits credential-shaped tokens (`A-Za-z0-9/_+=.@-`), so "never a secret value" is not enforced. `${NAME}` placeholders can read any environment variable, not only `SCHOLARCHAIN_*`, and a case class `toString` would print it. A future HOCON parser has its own `${X}` substitution; the interaction with this resolver must be settled when the parser lands.

**18. LOW. OpenAlex work IDs.** `StableIds.scala:66-86` against `:118-124`. `openAlexResearcherId` strips `https://openalex.org/`, but `workId` does not, and the OpenAlex samples carry URLs (`schemas/openalex.md:11`). `workId("openalex", "https://openalex.org/W1")` returns Left.

**19. LOW. README examples and the SourceType/manifest tie.** The README's illustrative claim and evidence JSON (`ev-work-33`, `run-...`, no provenance) fail the contract by design, and `CodecSpec.scala:227-241` documents it. A service-engineer who copies the README produces invalid output; documentation-engineer should update the examples. Nothing mechanical ties SourceType ids to manifest `source_type_id`; the orchestrator's check was a manual string comparison.

## Responses to the review checks A to K

- **A. Coverage.** All 20 records exist (Provenance, WorkModel, CollaborationModel, GraphModel, AnswerModel). Six named enums plus GraphNodeType and GraphEdgeType. ID functions: work, researcher (orcid, openalex, s2author, scid), mention, coauthor edge, graph edge, evidence, chunk/profile, bundle, run, venue/institution/topic, snapshot. Serialization and schema-version tests, 21 frozen goldens, and all six validation rules. Partly done: the config loader (environment layer, precedence, schema and value checks are complete; the file-reading half is the known library blocker, and finding 5 adds an env-only gap). No run-manifest record (finding 12).
- **B. Provenance.** Every top-level record has a non-Option `provenance: Provenance`. The validators check required fields, schema version of its own kind, run ID format, text hash, output path and counters, and also validate nested records. Not true as stated: provenance cannot be null on construction (tests do it), and enforcement is only at Contracts (finding 4).
- **C. Boundary.** Core imports only `java.*`, `scala.*`, `upickle` and `ujson`. No Hadoop, Spark or AWS SDK type and no other ScholarChain module. `git diff` is empty, so `build.sbt`, `project/*`, `.scalafmt.conf` and `.gitignore` are untouched and no dependency was added. `build.sbt` gives core only upickle plus the shared munit and log4j.
- **D. Hardcoding.** Main code has no bucket, endpoint, account ID, threshold, model ID, window or bridge parameter default. The only defaults are two `None` secret references. Fixtures use `example-*` names, the `.invalid` host, the AWS documentation account ID `123456789012`, and a synthetic ARN suffix. Credential scan: the reviewer could not grep untracked file contents (no allowed command) and did not scan the sample data. All code, scripts and the manifest it read are clean. The dataset agent's own credential scan was also blocked, so it is unverified for the JSON samples.
- **E.** See finding 8.
- **F. IDs.** The hash construction is sound: length-prefixed parts (`Hashing.scala:35-45`), and a tag per formula. No clock or randomness found, apart from the locale issue (finding 6). The coauthor edge ID canonicalizes via PairOrder (`StableIds.scala:179`) and is order independent (tested at `StableIdsSpec.scala:120-125`). Canonical pair order is case-sensitive code-unit order; self pairs are rejected. Encoding is injective, and the snapshot ID is unambiguous. Same logical input getting two IDs: findings 2, 12 and 18. Different inputs sharing an ID space: finding 3. Cross-source work IDs (`dblp:` versus `doi:`) are by design different, and no precedence rule exists. Golden values come from a Python script the reviewer could not run or reproduce.
- **G.** See findings 5 (loader), 7 (score), 10 (constructors), 11 (leniency), 19 (README). The README illustrative JSON failing validation is acceptable once the README is updated.
- **H. Datasets, verified from repo-local evidence only.** All 17 README fields present for each of the four datasets. Bytes in the manifest match `ls` for all 9 samples; per-dataset sums (38,768; 807,239; 31,608; 204,832) match. Every sample sha256 in the manifest equals the string in its sidecar, and the DOI-file sha256 matches across the OpenAlex and Crossref sidecars (the reviewer did not recompute any sha256; the orchestrator's validator rerun covers that). Verbatim quotes checked against saved files: the DTD header CC0 sentence matches `schemas/dblp/dblp-2023-06-28.dtd` lines 4-5; the Figshare CC0 sentence, license "CC0", dates, version 1, file size 57,290,954,546 with md5 a55a16fe..., and total size 290,958,772,512 match the saved record. Date arithmetic holds (Tuesday 3 Nov 2026; second Wednesdays 14 Oct 2026 and 13 Jan 2027). The check digits of the three synthetic ORCID iDs are valid by the reviewer's calculation. No ScholarChain S3 bucket, account ID or endpoint is invented (`raw_bucket` is NOT-OBSERVED at manifest line 20; `s3://openalex` is OpenAlex's public bucket). Scripts: every network read has a byte cap; the DBLP read is a Range request that must return 206 and a pinned total size, with a 64 MiB ceiling; OpenAlex makes 2 calls and Crossref at most 40, both with response and output caps; no credentials are sent (finding 15); outputs are written only when bytes change and a rerun is offline when the sidecar matches; `sample_all.sh` passes no `--refresh` or `--extract`; it may fetch the 25 pinned XSD files (about 190 KB) on a fresh clone, which is bounded.
  - Needs a human or web check (consistency only here, truth not verifiable): licenses (DBLP CC0 and ODC-By, OpenAlex CC0, the ORCID Use Policy privacy caveat, the Crossref terms); URLs, DOIs and IDs (the Dagstuhl artifact URLs, `10.4230/dblp.xml.*`, `10.13003/nggf-vt1j`, Figshare 34697766, the ORCID commit cc7e9f18 with its XSD hashes); sizes and counts (DBLP 1,116,142,729 bytes, OpenAlex 755,513,952,946 bytes and 586,176,148 records, Crossref 223 GB and 180 million); checksums and dates (upstream md5 values, the OpenAlex manifest sha256, release dates). The DBLP size can be re-checked by running `fetch_dblp_sample.py --verify`, which checks Content-Range.
- **I. Privacy (human decision, no ruling).** The manifest privacy fields accurately state real names, DBLP/OpenAlex/Crossref ORCID counts (46 of 187; 111 of 154 authorships and 22 of 30 authors; 26 of 154), and affiliation strings. Possible under-description: CC0 on metadata is stated, but CC0 does not address personal-data rules; OpenAlex fields such as `display_name_alternatives` and affiliation histories are not itemized; the e-mail regex scan result is recorded only for DBLP; no removal or retention procedure is given; the untracked DBLP extract (finding 1) holds far more. The ORCID entry correctly says no real ORCID record is committed.
- **J. Ownership.** `git status` shows only `modules/core/src/{main,test}/scala/org/` and `datasets/` as new, consistent with both authors staying in their paths. No constitutional file or tracked file changed, and `validate-agent-files.sh --all` passes (18 agents). No `human-gate-library-*.md` exists. `docs/agent-runs/phase-03/commit.txt` (22:11) is untracked and pre-dated this review; the reviewer cannot verify its author (the guard does not cover Bash writes). The other new evidence files are orchestrator-assembled reports.
- **K. Seam.** Sound: pure trait with no I/O, violations carry the document name, Unavailable is reported once, parse failures stop before resolve, and the test-only JSON parser exercises the path. Gaps: finding 5 (env-only impossible), finding 17 (HOCON `${}` collision, to be settled when the parser lands), and the JSON tree type couples implementers to uPickle (acceptable, already a core dependency).

## Reviewer's list of orchestrator gaps in verification.md

1. The sbt log is only a grep extract; the full log is in the scratchpad, not the repo.
2. No scalafmt line for modules/core appears. The domain-engineer's own run shows "Checking 6 Scala sources", which is incremental, so formatting of all 33 files is not shown.
3. The build was incremental, so no clean-compile evidence.
4. `--self-test` and `--cross-check-ruby` were not rerun.
5. Mutation results and the red-before-green runs are unverified.
6. The SourceType/manifest check is manual, not a test (finding 19).
7. The dataset report claims skipped XML checks are not silently passed, which is wrong (finding 13). The orchestrator did not catch it.
8. The orchestrator did not catch finding 5, even though its own test shows that an empty input fails.
9. Nothing was done about the `.cache` staging risk beyond noting it.

## Reviewer's commands, risks and blockers

Commands: `git status --short`, `git diff --stat` (empty), `git log --oneline -5 --stat`, `git show HEAD:README.md | grep -n -i "dataset manifest"`, `.claude/hooks/validate-agent-files.sh --all` (exit 0, 18 agents), `ls`/`ls -laR` on core, test, datasets and phase-03, and about 45 Read calls. Tests were not run (sbt is outside the reviewer's allowlist); the reviewer counted tests in five spec files by reading and they match the reported counts (StableIdsSpec 36, PairOrderSpec 7, TimeWindowSpec 8, ConfigSchemaSpec 7, ConfigLoaderSpec 8).

Hook block, verbatim. The command was `git show HEAD:README.md | grep -n -i -E "privacy|license|sample"`:

```text
PreToolUse:Bash hook error: ["$CLAUDE_PROJECT_DIR"/.claude/hooks/guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh
  What: piped command not allowed for code-reviewer: license
  Why: Pipes are limited to read-only filters.
  Instead: Pipe only to head, tail, grep, wc, cut, or jq.
```

The guard read the `|` inside the quoted regular expression as a pipe. The reviewer stopped that path and read the README sections with the Read tool instead.

BLOCKED-ON OWNER (reviewer's routing): build-engineer, `.gitignore` (finding 1); domain-engineer, findings 2, 3, 4, 5, 6, 7 (decision), 8, 9, 10, 11, 12, 16, 17, 18; dataset-engineer, findings 13, 14, 15 and privacy wording once the human decides; documentation-engineer, README illustrative JSON and ID examples (finding 19); test-engineer, a cross-module test tying SourceType ids to manifest `source_type_id`, and the CoauthorPairCandidate adversarial test (findings 10 and 19).

BLOCKED-ON EVIDENCE (reviewer's list): reproduction of at least three of the nine config mutation checks; independent sha256 and md5 recomputation of samples and the DTD; a credential and e-mail scan of the JSON samples with an allowed tool; web verification of the dataset facts in H; an independent check of the Python-computed ID golden values; a clean-build `sbt check` log showing the scalafmt line for all of modules/core.

NEXT GATE: rework by the owners named above, and a re-review by `code-reviewer`. The human then passes the Phase 3 gate. Do not commit `datasets/` until the `.gitignore` change is made or the human stages by path.

## Orchestrator note on this file name

This text was first written to `docs/agent-runs/phase-03/review.md` by mistake. That path already held the amendment A review, committed in `a7c24ad` and listed in the first directory listing of this session. The orchestrator wrote without reading the existing file first, and the write tool reported "updated" rather than "created", so the amendment A review text was overwritten in the working tree (never staged or committed).

Repair, done by the orchestrator in the same session: this text was copied to `reviews/review-phase3-round1.md` (this file), and `review.md` was restored from the commit with `git show a7c24ad:docs/agent-runs/phase-03/review.md > docs/agent-runs/phase-03/review.md`. Afterwards `git status --short -- review.md` printed nothing and `git diff --stat -- review.md` was empty, so `review.md` is byte-identical to the committed amendment A review. The Phase 3 review lives only in this file. Nothing else in `docs/agent-runs/phase-03/` was overwritten: the other new files (`prompt.md`, `verification.md`, `agent-reports/domain-engineer-report.md`, `agent-reports/dataset-engineer-report.md`) were created, not updated.
