# Phase 03 review, round 2 (project Phase 3: contracts, configuration, dataset manifest)

**Reviewer:** `code-reviewer` (read-only; allowlisted Bash; no Grep or Glob tool in this run, so it read every changed main file in full instead of grepping).
**Assembled by:** the orchestrator, from the reviewer's final report. The reviewer's text is kept in substance; only the layout changed.
**Related files:** round 1 is `reviews/review-phase3-round1.md`; round 3 is `reviews/review-phase3-round3.md`. `review.md` in this directory is the older amendment A review and is unrelated.
**Orchestrator notes** are in the last section and are marked as such.

## Contents

1. [Verdict](#1-verdict)
2. [Findings at a glance](#2-findings-at-a-glance)
3. [Findings in detail](#3-findings-in-detail)
4. [Round 1 findings, rechecked](#4-round-1-findings-rechecked)
5. [Real-data cross-check](#5-real-data-cross-check-against-datasetssamples)
6. [Decisions the human must make](#6-decisions-the-human-must-make)
7. [The guard-block episode](#7-the-domain-engineers-guard-block-episode)
8. [Routing and next gate](#8-routing-and-next-gate)
9. [Appendix: reviewer's commands, assumptions, limits, hook block](#9-appendix-reviewers-commands-assumptions-limits)
10. [Orchestrator notes](#10-orchestrator-notes-not-part-of-the-reviewers-report)

---

## 1. Verdict

**APPROVE WITH CONDITIONS.**

- All six Phase 3 gate items hold from repo-local evidence. Item 6 (nothing invented) is a consistency check only.
- Round 1 findings F1 to F6, F8 and F11 to F17 are fixed in code. F7, F9 and F10 are documentation only, with no behaviour change. No round 1 finding is still open.

The conditions are cheap now and costly once Hadoop, Spark and storage persist data in these formats:

| Finding | Condition | Owner |
|---|---|---|
| 1 and 2 | Code change plus a human decision | domain-engineer, human |
| 3 | A probe test | domain-engineer |
| 4 | Correct the record | orchestrator |
| 6 | Ignore `__pycache__/` | build-engineer |

## 2. Findings at a glance

| # | Severity | Finding | Location | Routed to |
|---|---|---|---|---|
| 1 | MEDIUM | `Doi.canonical` rejects the `doi:` prefix, the real OpenAlex form | `Doi.scala:23` | domain-engineer + human |
| 2 | MEDIUM | No grammar for OpenAlex topic hierarchy, concept, keyword, publisher IDs | `IdFormat.scala:44-45, 160-168`; `Validator.scala:464` | human decision, then domain-engineer |
| 3 | MEDIUM-LOW | Null-handling test pins "no throw" only; primitive nulls unverified | `ValidationSpec.scala:140-150`; `Contracts.scala:134-145` | domain-engineer |
| 4 | LOW-MEDIUM | `verification.md` 7.3 overstates independence; some sections stale | `verification.md` | orchestrator |
| 5 | LOW | One F16 assertion is vacuous | `ValidationSpec.scala:1251-1255` | domain-engineer |
| 6 | LOW | `__pycache__` not git-ignored; tree check ignores it | `.gitignore:23-25`; `validate_manifest.py:869` | build-engineer |
| 7 | LOW | `LocaleSpec` relies on build settings it cannot enforce | `LocaleSpec.scala:14-33` | build-engineer (optional) |
| 8 | LOW | `NullScan` cost unmeasured | `Contracts.scala:119-146` | domain-engineer |
| 9 | LOW | `Percent.decode` is not strict ASCII | `Percent.scala:35-36, 42-43` | domain-engineer |
| 10 | LOW | `IdFormat.isEntityId` re-opens the cross-kind overlap | `IdFormat.scala:171` | domain-engineer |
| 11 | INFO | Evidence checks cover hash and size only, not the live source | `validate_manifest.py:795-798` | none (not defects) |

Status of each finding after later work is recorded in `reviews/review-phase3-round3.md` and `orchestrator-summary.md`, not here.

## 3. Findings in detail

### Finding 1. MEDIUM. `Doi.canonical` rejects the `doi:` prefix

- **Where:** `Doi.scala:23` (the URL prefix strips only `http(s)://[dx.]doi.org/`). `DoiSpec.scala:50` and `StableIdsSpec.scala:409` pin `"doi:10.1234/x"` as rejected.
- **Real counter-example:** `datasets/samples/openalex/openalex-works-sample.jsonl` line 1 has `locations[0].id` and `primary_location.id` equal to `doi:10.1145/337292.337434`. `schemas/openalex.md:19` says the alias DOIs live exactly there, and 8 of the 40 sample works carry the DBLP DOI only as such an alias.
- **Scenario:** a Hadoop OpenAlex parser calling `StableIds.workId("doi", locations[].id)` gets MALFORMED_ID for the very records that need alias matching, so work linkage silently drops them.
- **Fix:** strip a leading `doi:` (any case) in `Doi.canonical` and add a test using this real value, or make it a documented parser pre-strip step. A human must choose.

### Finding 2. MEDIUM, decision needed. No home for real OpenAlex topic hierarchy and related IDs

- **Where:** `IdFormat.scala:44-45` and `160-168` (`isTopicId` accepts `openalex:T<digits>` only); `Validator.scala:464` (`parentTopicId` must satisfy `isTopicId`).
- **Real values that no grammar accepts** (works sample line 1, authors sample line 3):
  - `https://openalex.org/subfields/1708`, `.../fields/17`, `.../domains/3` (the real parents of topic T10904)
  - concept IDs such as `.../C41008148` (and bare `41008148` in `x_concepts`)
  - `.../keywords/embedded-system-design`
  - publisher `.../P4310319798`
- **Scenario:** the OpenAlex topic to subfield to field to domain hierarchy cannot be loaded as `Topic.parentTopicId` or as Topic nodes; the records are rejected.
- **Decision:** model these (for example `openalex:subfields/1708`) or declare them out of scope, before spark and storage design the topic graph.
- **Assumptions 3 and 4 in the domain report** (S/I/T letters, `ror:` 9 characters, the invented `<name>-venue/-institution/-topic` convention) are from the agent's knowledge. The real values confirm the letters and the ROR shape; the invented convention is unconfirmed.

### Finding 3. MEDIUM-LOW. The F4 null-handling test pins "no throw" only

- **Where:** `ValidationSpec.scala:140-150`; `Contracts.scala:134-145` (NullScan sees only reference nulls).
- **Defect:** the test passes if `Contracts.read` returns any Left or any Right. It does not say what a JSON null does to a non-Option Int, Long, Double or Boolean field.
- **Scenario:** if uPickle reads such a null as 0 (the reviewer could not determine this), then `"confidence": null`, `"score": null` or `"identityConfidence": null` become 0.0 and validate as a valid record. NullScan cannot see it because the value is no longer null.
- **Fix:** add a probe test per non-Option primitive field that asserts a violation or pins the accepted behaviour.
- **Also:** the tests null only top-level fields. Nested nulls (`authors[0].rawName`, map values) are handled by NullScan but untested.

### Finding 4. LOW-MEDIUM. `verification.md` overstates independence, and some sections are stale

- **Section 7.3** says the seven mutations were "chosen by the orchestrator, not taken from the domain-engineer's list". Its closing line says it reproduces seven of the agent's claims "or equivalents". Six of the seven (pair order, confidence bound, time window, SourceType id, evidence slug locale, placeholder allowlist) match mutations in the agent's round 1 or round 2 tables. Only the DOI lower-casing one is new.
- **Coverage gap:** none of the seven touches the riskiest new code: NullScan, the F4 provenance mapping, the F3 grammars, the Percent canonical check, ORCID canonicalization, `fromEnvironment`, F16 and the F2 work-ID ties. The 13 or so agent claims on those remain unreproduced.
- **Stale sections:** sections 1 and 3 (305 tests, `.gitignore` unmodified, `.cache` "not ignored") are stale. Section 7 says it supersedes them only for core, and section 5 does not say it supersedes section 3.
- **Harness location:** the mutation harness is in the scratchpad, not the repository.
- **Fine as is:** section 7.2 (clean copy without `.git`, `target`, `datasets/`, `.claude`) is a valid from-source build and says its dependencies came from the local cache.

### Finding 5. LOW. One assertion in the F16 test is vacuous

- **Where:** `ValidationSpec.scala:1251-1255` (`first = 4294969296`).
- It also trips the "first exceeds last" ordering rule (`Validator.scala:538`), so it fails with or without truncation.
- The test as a whole is still meaningful: the `last` and both-big assertions (lines 1256-1265) fail under truncation.

### Finding 6. LOW. `__pycache__` is not git-ignored, and the tree check ignores it

- **Where:** `.gitignore:23-25`; `validate_manifest.py:869`.
- `python3 -I` ignores `PYTHON*` variables, and the documented commands lack `-B`, so a normal run of the fetch scripts would create `datasets/scripts/lib/__pycache__/*.pyc`. `git add datasets/` would stage those files and the validator would wave them through. No `__pycache__` exists now.
- **Fix:** build-engineer adds `__pycache__/`, or the scripts set `sys.dont_write_bytecode`.

### Finding 7. LOW. `LocaleSpec` relies on build settings it cannot enforce

- **Where:** `LocaleSpec.scala:14-33`.
- The lock serializes only LocaleSpec against itself. Safety rests on `build.sbt` (`Test / fork := true`, no `testForkedParallel`) giving sequential suites in the forked JVM; projects run in separate JVMs.
- It restores the locale in a `finally` and asserts its own premise (`"I".toLowerCase == "ı"`), so it is not vacuous. Acceptable now.
- **Optional fix:** a build contract assertion (in the style of VersionLedgerSpec) that `testForkedParallel` stays off.

### Finding 8. LOW. `NullScan` cost is unmeasured

- **Where:** `Contracts.scala:119-146`.
- It is reflection-free (case-class `productElementNames`, no `java.lang.reflect`) and runs once per read and per write. It builds a path string for every field and a Vector for every nested collection, even on valid input. The "small cost" claim in the domain report is an estimate.
- **Fix:** benchmark it on the all-pairs record (CoauthorPairCandidate) before the Hadoop pair-expansion job calls `Contracts.read` per pair.
- **Minor:** standalone `Contracts.read[Provenance]` reports a null inner field as MISSING_FIELD (no "provenance" path segment).

### Finding 9. LOW. `Percent.decode` is not strict ASCII

- **Where:** `Percent.scala:35-36` and `42-43`.
- `Character.digit(_, 16)` accepts Unicode digits (for example fullwidth), so `%４１` decodes to `A`. A lone surrogate is silently encoded as `?`. No real-data impact seen.
- **Fix:** use an ASCII-only hex test.

### Finding 10. LOW. `IdFormat.isEntityId` is retained as the union of the three kinds

- **Where:** `IdFormat.scala:171`.
- It re-opens the cross-kind overlap for any caller who uses it instead of `isVenueId`, `isInstitutionId` or `isTopicId`.
- **Fix:** remove or deprecate it.

### Finding 11. INFORMATION (not defects)

- The validator checks that each evidence file matches its index hash and size (`validate_manifest.py:795-798`), not that it matches the live source.
- The derived GitHub summaries cannot be refetched to the same bytes.
- The `webfetch_summary_only` claims stay unverified model summaries.
- Only 3 real ORCID iDs were hand-checked.

## 4. Round 1 findings, rechecked

The reviewer's check of each round 1 finding against code and tests.

| Round 1 finding | Result | Evidence and residual |
|---|---|---|
| **F1** `.gitignore` | Fixed | `.gitignore:23-25` adds only `datasets/.cache/`. `git status -uall datasets` lists 49 files, none under `.cache`. Residual: the 44 MB stays on disk (human decision), and `git add -f` still bypasses it. |
| **F2, F18** DOI and OpenAlex work IDs | Fixed | `Doi.scala` is the single canonicalizer, and `workId("doi", x)` uses it. `IdFormat.scala:112` makes `isWorkId` for `doi:` require the canonical decoded form. `Validator.scala:270-286` ties `workId` to the `doi` field and to the source record (only the `doi` namespace and the source's own namespace). OpenAlex URLs are stripped (`StableIds.scala:38` and `70`). Gap: finding 1. |
| **F3** node-ID grammars | Fixed | `isVenueId`, `isInstitutionId` and `isTopicId` are kind-specific (`IdFormat.scala:137-168`). Namespaces `ror` and `*-venue/-institution/-topic` are barred from work IDs. MatchDecision ends use `isAnyNodeId` (`Validator.scala:470-472`). NodeIdSpec has a real matrix, so it is not vacuous. Gaps: finding 2, and `isAnyNodeId` still treats an unknown namespace as a work ID (weak but acceptable). |
| **F4** provenance mapping, null JSON, NullScan | Fixed for what it covers | A missing key under any `provenance` segment becomes MISSING_PROVENANCE. JSON `"provenance": null` and nested nulls are caught. `ValidationSpec.scala:118-130` asserts the exact `(code, path)` for every mandatory key on all 19 records. A map key named "provenance" would be classified MISSING_PROVENANCE, which is harmless. Misses: findings 3 and 8. |
| **F5** `ConfigLoader.fromEnvironment` | Fixed | `ConfigLoader.scala:67-76` injects the `config-v1` layer and applies the env overlay, with no change to `load`. `ConfigLoaderSpec.scala:118-156` builds the environment from `ConfigSchema.fields` and asserts exact equality with `sample`, the exact missing set, and that `SCHOLARCHAIN_SCHEMA_VERSION` is ignored. Meaningful. |
| **F6** `Locale.ROOT` | Fixed | No remaining case mapping without `Locale.ROOT` in the changed core main files (`StableIds.scala:110` and `320`, `Doi.scala:36` and `44`, `Enums.scala:44`). `Validator` no longer lower-cases. ConfigSchema's `c.toUpper` is `Character.toUpperCase`, which is locale-free. The reviewer read the files rather than grepping them. LocaleSpec asserts its premise. |
| **F7, F9, F10** documentation only | No behaviour change | The `score` range check is unchanged (`Validator.scala:678`); `SchemaVersions` logic is unchanged; the pair-order constructors are unchanged. The scaladoc matches the code. |
| **F8** test strengthening | Fixed | The eight enums are pinned by literal wire strings in order (`CodecSpec.scala:467-577`), which fixes the earlier tautology. The boundary tests are real. Weak spots: findings 3 and 5. |
| **F11** pinned numeric strings | Pinned; decision open | `CodecSpec.scala:581-617` pins accept for `"year":"2024"` and `"confidence":"0.5"` with rewrite to numbers, and rejection for out-of-range and non-numeric strings. The strict-versus-lenient decision stays open. |
| **F12** ORCID canonicalization, externalIds | Fixed | `StableIds.canonicalOrcid` (`StableIds.scala:105-116`) strips https and http, upper-cases with ROOT, and checks the digit. `AuthorMention.orcid` must equal its canonical form (`Validator.scala:218-226`). `externalIds` for `orcid` and `openalex` are validated and tied to `researcherId` (`Validator.scala:177-205`). Real ORCID forms work. |
| **F13** skip handling, tree check | Fixed | `validate_manifest.py:702-732` gives SKIP, not PASS, and the run exits non-zero unless `--allow-skip` is given. `check_tree` (842-887) rejects unlisted files outside `.cache/`. Residual: finding 6. |
| **F14** evidence captures | Fixed | All 11 stored files match the byte sizes in `index.json`. Captured values match the manifest: Content-Length 1116142729, ETag, Last-Modified, the Content-Range total, the release md5 18ad5db5... and the DTD md5 96e4283e..., the dblp README CC0 and ODC-BY text (quoted verbatim), the OpenAlex per-entity totals (authors 101066311, works 464765485, meta 586176148), and the doi.org 302 with the infohash Location. The manifest cites each id and marks WebFetch-only claims separately. Limits: finding 11. |
| **F15** contact address | Fixed (read only) | `sc_common.py:81-116`: the User-Agent is identical for every host and never carries the address. `with_polite_mailto` adds `mailto` only for `https` and host exactly `api.crossref.org`. `redact` strips it from `log`, `fail` and the `http_get`, `http_head` and `http_range_probe` error text. `fetch_crossref_sample.py` no longer reads it. Verified by reading only. |
| **F16** Long year | Fixed | `TimeWindow.scala:66-74` range-checks the Long before narrowing, and `Validator.scala:531` and `535` pass the Long. Test caveat: finding 5. |
| **F17** placeholder allowlist, `toString` | Fixed | The nine allowlisted names equal the README config example exactly (`README.md:2639-2674`): RAW_BUCKET, CURATED_BUCKET, GRAPH_BUCKET, RAG_BUCKET, NEPTUNE_ENDPOINT, VECTOR_BUCKET, EMBEDDING_MODEL_ID, SYNTHESIS_MODEL_ID, VERIFICATION_MODEL_ID. `SCHOLARCHAIN_*` is also readable. Violations name only the variable. `SecretsConfig.toString` prints `<set>` or `<unset>`; equality is unchanged. |

## 5. Real-data cross-check against `datasets/samples`

IDs only, no names.

**Accepted by the new rules**

| Kind | Values |
|---|---|
| Work | `https://openalex.org/W2040559498` becomes `openalex:W2040559498` |
| Researcher authors | `A5110371381`, `A5096891158`, `A5023877407`, `A5059613666` (10 digits; the limit is 15) |
| ORCID | `0000-0003-3175-3913` (OpenAlex, https URL form); `0000-0002-4144-4957` and `0000-0002-4833-5921` (DBLP, bare, on an `<editor>` and an `<author>` element). The reviewer computed the ISO 7064 mod 11-2 check digit by hand for all three; all valid. This is 3 of about 180 ORCID values in the samples; the other 26 Crossref author-supplied iDs, the likeliest to carry bad check digits, were not checked. |
| Institutions | `I161318765`, `I188760350`, `I4210127325` |
| ROR (9 lower-case alphanumeric characters) | `046rm7j60`, `03bea9k73`, `035gt5s03`. There is no helper that strips `https://ror.org/`. |
| Venue source | `S4210231368` |
| Topics | `T10904`, `T11522`, `T12941`, `T11417`, `T10323` |
| DOIs | All 40 in the DBLP DOI file canonicalize (registrants 1145 and 1109, no `%`, no whitespace; mixed case such as `DAC18072` lower-cases). Also `10.3233/SSW200006-mono`, `10.1007/978-3-642-31674-6_19`, `10.1109/dac63849.2025.11132843`, funder `10.13039/100017155` and mixed-case Crossref reference DOIs. |
| DBLP keys | `reference/vision/X14bd`, `series/ssw/Vougiouklis20` and `series/sapere/2013-5` become valid `dblp:` work IDs |

**Rejected or unrepresentable**

- The `doi:10.1145/337292.337434` form (finding 1).
- The topic hierarchy, concept, keyword and publisher IDs (finding 2).
- No sample value is rejected by the percent-encoding tightening, because none contains `%`. This is evidence of absence in 40 DOIs and a few dozen keys only, not proof.

## 6. Decisions the human must make

**Accept-to-reject changes that are acceptable now** (no consumer yet; they are the intent of round 1):

- whitespace in a DOI is rejected
- non-canonical DOI work IDs and percent forms are rejected
- the `ror:0example00` fixture is invalid (it was test data)
- foreign-kind IDs on venue, institution and topic fields are rejected
- MatchDecision ends must be node IDs
- a mention ORCID must be bare and upper-case
- the placeholder restriction (matches the README names)
- the general canonical-percent-encoding rule

**Accept-to-reject changes that need a human decision before consumers are built:**

| | Decision | Notes |
|---|---|---|
| (a) | The `doi:` input prefix | Finding 1 |
| (b) | Whether a DOI containing a literal `%` must be rejected | Domain assumption 1. Incidence cannot be established from the 40-DOI sample; counting such DOIs in the DBLP extract and Crossref data would inform it. |
| (c) | The topic hierarchy and OpenAlex concept and keyword IDs, and confirmation of assumptions 3 and 4 | Finding 2 |
| (d) | What a producer does when an ORCID has an invalid check digit: drop the iD or drop the mention | Belongs to the entity-resolution owner |
| (e) | The open F7, F9 and F11 decisions and the allowlist confirmation | As the domain report lists them |

**Other human actions** (reviewer's MANUAL ACTION REQUIRED):

- F7 (score field), F9 (lockstep schema versions), F11 (strict numeric strings).
- The privacy question about real names and ORCID iDs in the samples.
- The fate of `datasets/.cache`.
- The guard-block question (next section).
- The library approval record for the HOCON or YAML parser.
- Web verification of dataset licenses and URLs.
- Optionally, someone with a tool that can scan the DBLP extract counts DOIs containing `%` to inform decision (b).

## 7. The domain-engineer's guard-block episode

The reviewer's reading. The decision is not the reviewer's.

**What happened**

- The domain report quotes the hook text. The Bash command contained identifiers such as `SecretsConfig` and `modelEndpointSecretId`, and the guard matched the word "secret" in the command text.
- That is a false positive of the text matcher, the same class as the reviewer's own blocks on `|` and `$` inside a regular expression. The core contract necessarily has such identifiers, so it will recur for domain-engineer, rag, storage and services.

**Reviewer's assessment**

- The agent reported the block verbatim and stopped that Bash path, as law 7 requires. It did not retry or reword that command, and it states it verified nothing was applied.
- It then made the same source edits with the Edit and Write tools, which are the dedicated, sanctioned way to edit files in its owned territory. The guard evaluates those by path, not by content. The policy the rule protects (no secret material entering context or files) is not defeated.
- The reviewer read the resulting ConfigModel, ConfigValidator, ConfigResolver and test fixtures: references and synthetic example values (the AWS documentation account ID, `AbCdEf`), no credential.
- Law 7 forbids rephrasing, splitting, encoding or scripting the blocked command to get the same effect. Switching to a different permitted tool for the same file edit is not any of those, so the reviewer reads it as a legitimate use of the edit tools.

**What the reviewer cannot see**

- The blocked command itself. The report also says the agent's later Bash edits "did not contain the word". If any later Bash command was reshaped to avoid the matcher, that would be closer to evading it. The repository cannot show this; the agent transcript's Bash command list can.
- The agent's mutation scripts also write source through Bash, which the guard cannot fence (Known gap 1A).

**Who decides:** the human (policy owner), with `factory-engineer` drafting any change. Options:

1. Accept as legitimate.
2. Have `factory-engineer` narrow the secret rule so identifiers like `SecretsConfig` do not trip it (a `.claude/**` change that needs ratification and a fresh session).
3. Require Bash needs that name such identifiers to be routed through the orchestrator.

## 8. Routing and next gate

**BLOCKED-ON OWNER (reviewer's routing)**

| Owner | Work |
|---|---|
| domain-engineer | Finding 1 (`doi:` prefix and test with the real value); finding 3 (probe tests for primitive nulls and nested nulls); findings 8 (benchmark), 9 and 10 |
| build-engineer | Add `__pycache__/` to `.gitignore` (finding 6); optionally a build contract that `testForkedParallel` stays off (finding 7) |
| orchestrator | Correct `verification.md` as in finding 4 and, if it wants independent evidence, reproduce the NullScan, F4 mapping, F3 grammar, F16 and F12 mutations |
| test-engineer | A cross-module test that runs the committed `datasets/samples` IDs (the real values in section 5) through the core ID functions, and the SourceType-to-manifest tie |
| documentation-engineer | README illustrative examples (open by design) |
| storage-engineer | The S3 Vectors distance check (open by design) |

**Next gate.** The domain-engineer and orchestrator close findings 1, 3 and 4 and the human makes the decisions in section 6. Then the human passes the Phase 3 gate. A re-review is needed only if the grammar in finding 2 changes.

## 9. Appendix: reviewer's commands, assumptions, limits

**Commands run**

- `git status --short` (` M .gitignore` plus untracked paths only)
- `git diff` (only the 3 added `.gitignore` lines)
- `git status --short -uall datasets` (49 files, none under `.cache`)
- `git show HEAD:README.md | grep -n BUCKET`
- `ls` and `ls -laR` on core, test, `datasets/scripts`, `datasets/scripts/lib` and `datasets/evidence`
- About 40 Read calls
- Tests were not run (sbt is outside the allowlist). The reviewer relied on `verification.md` section 7 and checked that the per-suite counts (42, 5, 7, 13, 9, 206, 14, 7, 53, 6, 48, 21) sum to 431.

**Assumptions**

- `verification.md` output is authentic (its git facts were confirmed by the reviewer's own commands).
- The sample ORCID and DOI values could not be run through the Scala code, so "accepted" results come from reading the grammars and hand-computed check digits.
- uPickle's behaviour for JSON null into primitives is unknown to the reviewer (finding 3).
- The S3 Vectors distance question is unchanged and assigned to storage-engineer.

**Unchanged limits.** The reviewer cannot recompute hashes, scan sample contents for secrets, run sbt, or verify any license, URL, size or checksum against its official source. Dataset statements are consistency checks only. The 44 MB in `datasets/.cache` remains on disk.

**Hook block, verbatim.** The command was `git show HEAD:README.md | grep -n -E "\\$\{[A-Z_]+\}"`:

```text
PreToolUse:Bash hook error: ["$CLAUDE_PROJECT_DIR"/.claude/hooks/guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh
  What: compound, substituting, redirecting, or escaping command for code-reviewer
  Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things.
  Instead: Issue one plain read-only command (git status, git diff, git log, git show, ls, or validate-agent-files.sh --all), optionally piped to head, tail, grep, wc, cut, or jq.
```

The reviewer stopped that form, ran the plain `grep -n BUCKET`, and read the README config section with the Read tool.

## 10. Orchestrator notes (not part of the reviewer's report)

- **Finding 4 is correct.** The orchestrator described the seven mutations as independent; six of them are mutations the domain-engineer had also run. `verification.md` is being corrected.
- **Finding 3 was probed** by the orchestrator in the scratch copy (not the repository). Result in `verification.md` section 7.5: of 106 number and boolean fields across the 19 records, a JSON null was accepted by `Contracts.read` in 32, rejected in 74, and made the reader throw in none. Several non-optional fields were silently read as `0` or `false`, including `MatchDecision.confidence` (0.99 to 0), `EvidenceItem.score`, `AuthorshipRecord.resolutionConfidence` and `ResearcherMetrics.publicationCount`. So finding 3 is a confirmed defect, not only a gap in the tests.
