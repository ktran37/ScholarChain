# Phase 03 orchestrator summary for the human gate

**Gate finalized:** see [human-gate.md](human-gate.md) for the ACCEPTED decision written
by Codex under explicit user delegation on 2026-11-05. That record settles the pending
choices below, including the four-source license spot-check and accepted reviewer limits.
Earlier pending labels are retained as handoff history; the gate is authoritative.

Written by the orchestrator, 2026-11-05, as the single place that answers the "Report ..." line of the Phase 3 work order and lists what the human has to decide. It is not a human gate, a ratification or an approval, and it does not replace `human-gate.md`. Every number below comes from a file in this folder; where a claim is an agent's and not something the orchestrator re-ran, it says so.

**Update 2026-11-05 (HOCON addendum).** After this summary was first written, you wrote the library approval record and the config file reader was built and reviewed. Sections 1, 3, 4 and 6 below are updated; the new section 5A records the addendum. The raw logs, the condensed review record and the process deviations are in `verification/hocon-evidence/README.md`.

**Final handoff, 2026-11-05 (second update).** The evidence folder was reorganised (navigation: `INDEX.md`; old-to-new paths and record types: `RELOCATIONS.md`) and verification was refreshed. **Read section 0 first**; it is the current state. Sections 1 to 7 are the earlier summary, kept with path updates, and where they disagree with section 0, section 0 wins.

## 0. Final handoff

### 0.1 Verification (the orchestrator's own runs)

Latest state is the first block (final round, `verification/final-gate-2/`). Older blocks are kept because earlier text refers to them; each says what superseded it.

**Final round (current)**

| Check | Result | Raw log (repository) |
|---|---|---|
| `sbt -batch check` in the working tree | **Exit 0.** Core `Passed: Total 526, Failed 0`; meta-build `Passed: Total 81, Failed 0` | `verification/final-gate-2/sbt-check-working-tree.log` |
| `sbt -batch check` on a **clean scratch copy** of the current tree (no `.git`, `target`, `datasets`, `.claude`) | **Exit 0.** Core 526, meta-build 81; scalafmt checks passed | `verification/final-gate-2/clean-copy-sbt-check.log` |
| Dataset validator, `python3 -I datasets/scripts/validate_manifest.py --xml-checks`, no `--allow-skip`, with the new personal-data note listed in the manifest | **Exit 0.** `29 passed, 0 failed, 0 skipped, 0 not run, 35 NOT-OBSERVED`. **Zero skips** | `verification/final-gate-2/dataset-validator-xml-checks.log` |
| Dataset validator `--self-test` | **Exit 0.** `self-test result: PASS (0 expectation(s) missed)` | `verification/final-gate-2/dataset-validator-self-test.log` |
| Nothing staged | `git diff --cached` is empty. Tracked changes: `.gitignore`, `README.md`, `build.sbt`, `project/Versions.scala`, `project/src/test/scala/VersionLedgerSpec.scala` | (command output) |

Core count: 526 = 508 (after HOCON) + 15 (`RorIdSpec`) + 3 (newline, surrogate and digit tests). An optional helper-level ROR test briefly made it 527 and was removed at your instruction, so it is 526 again. The final round changed only comments in `Doi.scala`, `ScholarPickler.scala` and `CodecSpec.scala`, removed that test, and changed `README.md` and `datasets/` (documentation and a manifest entry), which is why the working-tree and clean-copy `sbt check` and the validator were all re-run. The clean-copy builds resolve dependencies from the local cache, so they show that the sources build and pass from scratch, not that dependencies download fresh. The eleven mutation checks in section 3 were not repeated. The validator's ORCID XSD check reads the ignored cache (see `verification/cache-inventory/README.md`).

**ROR closing round (superseded by the final round)**

| Check | Result | Raw log (repository) |
|---|---|---|
| `sbt -batch check` in the working tree | Exit 0. Core 526, meta-build 81 (core was 523; +3 tests) | `verification/ror/orchestrator-sbt-check-ror-round2.log` |

**After the first ROR change (superseded)**

| Check | Result | Raw log (repository) |
|---|---|---|
| `sbt -batch check` in the working tree | **Exit 0.** Core `Passed: Total 523, Failed 0`; meta-build `Passed: Total 81, Failed 0` (core was 508; +15 = `RorIdSpec`) | `verification/ror/orchestrator-sbt-check-ror.log` |
| `sbt -batch check` on a **clean scratch copy** of the current tree (no `.git`, `target`, `datasets`, `.claude`) | **Exit 0.** Core 523, meta-build 81, `RorIdSpec` 15 total / 0 failed; scalafmt checks passed | `verification/ror/clean-copy-sbt-check-after-ror.log` |
| Dataset validator, `python3 -I datasets/scripts/validate_manifest.py --xml-checks`, no `--allow-skip` | **Exit 0.** `29 passed, 0 failed, 0 skipped, 0 not run, 35 NOT-OBSERVED`. **Zero skips** | `verification/ror/dataset-validator-xml-checks-after-ror.log` |
| Nothing staged | `git diff --cached` is empty; tracked changes are `.gitignore`, `build.sbt`, `project/Versions.scala`, `project/src/test/scala/VersionLedgerSpec.scala` | (command output, not saved) |

The clean-copy builds resolve dependencies from the local cache, so they show that the sources build and pass from scratch, not that dependencies download fresh. The eleven mutation checks in section 3 were not repeated.

**After the reorganisation, before the ROR change (superseded)**

| Check | Result | Raw log |
|---|---|---|
| Clean-copy `sbt check` | Exit 0; core 508, meta-build 81 | `verification/final-gate/clean-copy-sbt-check.log` |
| Dataset validator `--xml-checks` | Exit 0; 29 passed, 0 skipped (the log has 30 `PASS` lines because line 1297 of the script prints one `PASS [parse]` line outside the counted list) | `verification/final-gate/dataset-validator-xml-checks.log` |
| Local link check, first run (30 markdown links, 37 staging paths) | 0 broken | `verification/final-gate/link-check.log` (overwritten by the re-run below) |
| Local link check, re-run after the ROR update | (result in 0.9) | `verification/final-gate/link-check.log` |

### 0.2 ROR grammar and checksum correction: **COMPLETE (review: APPROVE WITH CONDITIONS)**

Earlier today this was reported as an unresolved gate item: the rule was `^[0-9a-z]{9}$` (`IdFormat.scala:58`) with no checksum, and the fixture `ror:0exmpl000` was not a real ROR shape. It is now implemented and reviewed.

- **Rule source:** `verification/ror/ror-official-spec.md`, condensed from a web-fetch of https://ror.readme.io/docs/identifier and ROR's generator source (the checksum formula `98 - ((N*100) mod 97)` is from the generator, not the prose docs). It is not a raw capture.
- **Code:** `IdFormat.scala:58-60` `RorRe = ^0[a-hj-km-np-tv-z0-9]{6}[0-9]{2}$` (the docs' literal `|` typo is not accepted); `rorChecksum` / `rorChecksumOk` (~235-262); dispatch `IdFormat.scala:170` `matches(RorRe, v) && rorChecksumOk(v)`. The internal `ror:` namespace and lower-case form are preserved.
- **Tests:** new `RorIdSpec.scala` (15 tests): valid IDs, length 8/10/empty, leading character, i/l/o/u in all six positions (with checksum-valid base-36 IDs so the regex or decoder is what rejects them), upper case, pipe, checksum format, wrong checksum, swapped characters, checksums 00/01/99, prefix required, institution-only; five hard-coded (id, checksum) pairs from real sources (`RorIdSpec.scala:16-22`).
- **Fixtures:** `ror:0exmpl000` replaced by the documented example `ror:02mhbdp94` at `NodeIdSpec.scala:50, 117, 118` and `StableIdsSpec.scala:327`. No golden changed.
- **Mutation proof (executed):** formula `97`, drop `*100`, base-36 alphabet, drop leading `0`, remove checksum comparison: all killed. Regex-only widening survived and is an equivalent mutant (the decoder also rejects the excluded letters); the reviewer agreed. Logs: `verification/ror/agent-mutation-*.log`.
- **Record and review:** `verification/ror/README.md`.
- **Conditions left:** see 0.6 items 1 to 3 (producer-side normalisation, direct spec confirmation, helper visibility) and the two LOW test gaps.

### 0.3 Completed work

Phase 3 work-order items except YAML (section 1); the six gate-item evidence lines (section 2) with the earlier caveats; the HOCON addendum (section 5A): approval, constant, coordinate, parser, N1 to N6; the reorganisation (INDEX, RELOCATIONS); the ROR grammar and checksum correction (0.2); the refreshed verification (0.1).

### 0.4 Accepted residual risks and recorded deviations (you accepted them in chat, 2026-11-05; recorded here by the orchestrator, not as a human gate record)

- **HOCON-only satisfies "HOCON or YAML".** YAML stays unsupported and is deferred, not a gate blocker.
- **N7:** substitution-path segments (`${a.b.c...}`) are not bounded; acceptable for operator-supplied configuration only. Follow-up before untrusted configuration is supported.
- **Supported-subset changes:** triple-quoted strings and keys over 64 dot-separated segments are rejected.
- **Bash deviations:** the verified comment-only `ConfigLoader.scala` heredoc edit (accepted) and the `sbt core/scalafmt` run through Bash (recorded). Neither authorises future Bash edits or guard workarounds.
- **Process deviations are recorded, not authorised.** You accepted the verified code, with the process deviations recorded. In particular, an agent that switched tools after a false-positive block on a Bash command (the earlier config-edit episode) is a deviation; the reviewer's reading that it was legitimate is the reviewer's opinion, not an authorisation, and bypassing a false-positive block is **not** characterised here as authorised. Guard changes are deferred to `factory-engineer`.
- **One-off exception (this session).** The orchestrator's own Bash command that would have written `handoff/later-phase-notices.md` was blocked by the same kind of false positive (nothing ran; the orchestrator did not rephrase or split it). You then explicitly authorised creating that one file with the Write tool. That is your exception for that single file, recorded in the file itself; it is not a precedent and the guard was not changed.
- **Bounded samples kept, personal-data note added** (`datasets/schemas/personal-data.md`, DRAFT for your review). Its removal procedure is not executable today: none of the three sampling scripts has an exclusion option (follow-up for `dataset-engineer`).
- **`datasets/.cache/` kept, ignored, not deleted.** Origin inventory done (`verification/cache-inventory/README.md`). It is not entirely unused: 25 pinned ORCID XSD files in it are read by the validator's XSD check.
- **Security evidence is the dated OSV result and the dependency record, with stated limits** (`verification/security-check/README.md`): OSV `{}` is not proof of no vulnerability; Apache-2.0 is licence evidence, not security evidence; NVD, the GitHub Advisory Database, release notes, jar signatures and fat-jar conflicts were not checked.
- **Lenient numeric strings kept**; tightening later is a compatibility change. **DOI percent rejection** is a ScholarChain limitation, not a universal DOI rule (scaladoc in `Doi.scala`).
- **Optional ROR newline test: skipped for this gate** (built, mutation-proven, then removed); retained as a follow-up.

### 0.5 Deferred work (not blocking)

YAML support; review 1 findings 6 and 7; N7 (substitution-path bound) before untrusted configuration; the optional ROR helper test and the helper's first-character observation; a `Contracts.parse` null test for value objects and services-side validation (required before the services module starts); an exclusion input for the sampling scripts; regeneration of the README examples; guard and role-prompt changes and the evidence-layout reconciliation (`factory-engineer`); larger DBLP prefix, a fifth dataset, real ORCID ingestion. Owners and sources: `handoff/later-phase-notices.md`.

### 0.6 Your decisions of 2026-11-05 and what remains for you

Recorded by the orchestrator from your message in chat; not a human gate record. Section 6 items 2 to 11 below are the earlier wording of the same questions; this table supersedes them.

| # | Question | Your decision | State |
|---|---|---|---|
| 1 | Value-object nulls | Use the existing public `Contracts.parse[T]`; no duplicate entry point; services-side validation and focused tests required before services starts | Recorded in the scaladoc and in `handoff/later-phase-notices.md`. **A probe (executed) found that `Contracts.parse` lets a null string, collection, list element, enum or nested record through as `Right` holding a null; it reports only null numbers and booleans** (`verification/parse-null-probe/`). Comments now say so. Closing it needs a new decision from you (item 5 below). The tests and services validation are **not done** |
| 2 | Assumptions | Accept; document DOI percent rejection as a ScholarChain limitation | Documented in `Doi.scala` |
| 3 | Numeric strings | Keep lenient; future tightening is a compatibility change | Documented in `ScholarPickler.scala` and `CodecSpec.scala` |
| 4 | Samples and privacy | Keep bounded samples; add personal-data note and removal/regeneration procedure | Note written (`datasets/schemas/personal-data.md`, DRAFT, **for your review**); procedure is honest that removal is not executable without script changes |
| 5 | `datasets/.cache/` | Keep ignored and unused; do not delete; inventory origin; identify schemas needed for verification | Inventory done. **Open choice** (item 3 below) |
| 6 | Dataset licences and URLs | Save raw captures, reuse existing evidence, present the four official licence sources for your spot-check | Captures and comparison done (`verification/web-check/`). **Your spot-check is the remaining step** (below) |
| 7 | Guard episodes | Accept verified code with recorded deviations; do not call bypassing a false-positive block authorised; defer guard changes to `factory-engineer` | Recorded in 0.4 and `handoff/later-phase-notices.md` |
| 8 | README examples | Defer regeneration; label nonconforming examples as illustrative | Two verified nonconforming blocks labelled; the other json blocks are services-owned or not core records and were **not verified** |
| 9 | Later-phase notices | Accept | `handoff/later-phase-notices.md` |
| 10 | Vulnerability sign-off | Accept the dated OSV result and dependency evidence as the current security check; record limits | `verification/security-check/` |
| 11 | Larger ingestion, fifth dataset | Defer pending scope and cost approval | Recorded |
| - | Optional ROR newline test | Skip for this gate; keep as follow-up | Removed; follow-up recorded |
| - | Folder layout | Keep the grouped layout; ask `factory-engineer` to reconcile layout guidance later | Recorded (`INDEX.md`, `RELOCATIONS.md`, notices) |

**What remains for you**

1. **Spot-check the four official licence sources** (what each page said on 2026-11-05 is saved in `verification/web-check/raw/`; the comparison table is `verification/web-check/README.md`):
   - DBLP: https://drops.dagstuhl.de/entities/artifact/10.4230/dblp.xml.2026-11-01 (expect "License: Creative Commons Zero v1.0 Universal"); raw `dblp-dagstuhl-artifact-2026-11-01.html`.
   - OpenAlex: https://openalex.s3.amazonaws.com/LICENSE.txt (expect the CC0 1.0 legal code); raw `openalex-LICENSE.txt`, sha256 matches the manifest.
   - ORCID: https://info.orcid.org/public-data-file-use-policy/ (expect CC0 plus the sentence that the underlying data elements remain subject to individuals' rights of privacy and publicity); raw `orcid-public-data-file-use-policy.html`; the Figshare record `orcid-figshare-article-34697766.json` shows licence CC0.
   - Crossref: https://www.crossref.org/documentation/retrieve-metadata/ (expect metadata facts in the public domain CC0, abstracts under publisher or author copyright); raw `crossref-retrieve-metadata.html`.
2. **Review the DRAFT personal-data note** (`datasets/schemas/personal-data.md`) and the README labels.
3. **Choose the cache/XSD handling** (decision 5): leave as is; document the XSD fetch as a prerequisite of the zero-skip validator run; or later have `dataset-engineer` commit the 25 pinned XSDs (about 140 KB). Do not delete the cache before this is settled, or the next `--xml-checks` run will SKIP its ORCID XSD check.
4. **Decide how to close the `Contracts.parse` null-reference gap** (new, found by the final-round reviewer and confirmed by an executed probe; `verification/parse-null-probe/agent-probe-contracts-parse-nulls.log`). Your decision 1 says services validate value objects through the existing `Contracts.parse[T]` with no new API. But `parse` runs no null scan, so for example `{"topics": null}` on `QueryConstraints` parses to `Right` with a null `Vector`, which would fail later with a null-pointer error. The options the `domain-engineer` listed: (a) make `parse` run the null scan (a behaviour change to a public function, affects every consumer module, and `read` would scan twice); (b) have services scan every value object after `parse` (needs a public or services-side null scan, which is new API); (c) accept the risk, keep the comments, and rely on the services-side tests that decision 1 already requires. I recommend **(c) for the Phase 3 gate**, because nothing consumes `parse` yet, the limit is now documented in code, and the services-side tests are a precondition of the services module; decide (a) or (b) when the services work order is written. Not done: no code change, no new test.
5. **Other items the final reviewer listed for you:** who receives personal-data removal requests (the note names only "the project owner") and whether the history question needs a decision; whether to commit the third-party raw captures under `verification/web-check/raw/` (about 560 KB of publisher HTML including a 129 KB ORCID page); whether the manifest's `webfetch_summary_only` labels should now cite the raw captures (`dataset-engineer` territory, not required for the gate).
6. **Record in `human-gate.md`** the one-off Write-tool exception you gave for `handoff/later-phase-notices.md`, your acceptance of this round's process deviations, and your decisions above; the reviewer noted that nothing human-written records them yet.
7. **Write `human-gate.md`** (reviewer name, what was reviewed, decision, manual changes, remaining risks, checklist: `docs/agent-runs/README.md`), stage by path from section 6.13, commit, then write `commit.txt`. All yours; the orchestrator has staged and committed nothing.

### 0.6A Human decisions of 2026-11-05 (second message) and their state

Recorded by the orchestrator from the human's message in chat; not a human gate record.

| # | Decision | State |
|---|---|---|
| 1 | Licence spot-check stays with the human | **PENDING, not marked complete.** Links beside saved evidence: `verification/web-check/README.md`, section "Your spot-check" |
| 2 | `Contracts.parse`: option (c) | Recorded as a **blocking services requirement** (reject all required null references and primitive nulls before requests reach planners, with regression tests) in `handoff/later-phase-notices.md`; explicitly supersedes the earlier claim that `parse` alone suffices. No code change in Phase 3 |
| 3 | ORCID XSD | Fetch documented as a prerequisite of zero-skip `--xml-checks` in `datasets/schemas/orcid.md`; cache kept; committing the XSDs deferred until their redistribution licence is verified (`verification/cache-inventory/README.md`). Re-run: validator `--xml-checks` without `--allow-skip` 29 passed, 0 skipped; `--self-test` PASS |
| 4 | Personal-data note | Finalised by `dataset-engineer`: maintainer `ktran70`, repository issues as channel, no public personal details, git-history requests assessed separately, no promise of erasure or blanket exclusion. Manifest hash updated (`702bd489...`). The removal procedure is still **not executable** (no exclusion option in the scripts) |
| 5 | Large third-party HTML | Not staged; local captures kept; hashes and refetch instructions kept; unstored captures labelled in `verification/web-check/README.md`. 7 web-check pages (about 540 KB) and 2 ROR pages (264 KB) are excluded from the staging list (section 6.13) |
| 6 | Focused `code-reviewer` check (null documentation, probe evidence, current `IdFormat.scala`) | Done: APPROVE WITH CONDITIONS, see 0.12 |

### 0.12 Focused `code-reviewer` check of 2026-11-05 (null documentation, probe, `IdFormat.scala`)

Verdict: **APPROVE WITH CONDITIONS**; no claim in the reviewed docs is contradicted by the code; no code change required. The reviewer read `IdFormat.scala` as it is now (no comparison with an earlier state, none being possible): ROR grammar and checksum correct (hand-recomputed `02mhbdp` gives 94), no mutation or experiment residue, null-safe. It did not run tests (the logs show 526 core tests passing).

| Finding | State |
|---|---|
| 1. Test lists omit null list elements, null primitives inside lists/maps, null map values, root `null` | **Fixed in `handoff/later-phase-notices.md`** (the services requirement now lists them). `ScholarPickler.scala:37-41` still lists fewer categories; that is `domain-engineer` code-comment territory and was **not changed** (needs `sbt check`); the notices row is the authority |
| 2. Claims the probe does not show (first-null-only, `MISSING_PROVENANCE` for a primitive null under a provenance, null map values, root null) | **Open, stated here.** They rest on code reading, not on the executed probe. Not softened in code comments (domain-engineer) |
| 3. Stale line reference and "not yet covered" wording in notices row 11 | **Fixed** |
| 4. The probe log is not reproducible from the tree (the probe harness was a temporary test and was removed; the probe saw 13 `NullPrimitiveSpec` tests, the later check 12) | **Open.** The probe source and run command are not saved; the log is raw output of a removed harness. Recorded, not reconstructed |
| 5. Cosmetic comment layout in `ScholarPickler.scala` | Not changed |

Not verified by the reviewer: other files under `modules/core` for leftover mutations; `ror-official-spec.md` is condensed, not a raw capture. A guard block on one reviewer `grep` was reported and not worked around.

### 0.7 Unverified (nothing below was run or checked)

- The stale-text search over `ConfigSchema`, `ViolationCode` docs, `README.md` and `docs/agents.md` (blocked by the guard; not worked around). The final-round reviewer checked specific files only.
- Library behaviour recalled from memory (quoted strings across lines, key-then-newline, triple-quote handling); a long `${...}` path (N7); the unsaved `PROBE` run output.
- The ROR JSON schema's own `id` pattern and later generator versions; the datacite Ruby original; the live ROR API.
- Dataset licences: only the pages and files in `verification/web-check/` were captured. Other manifest URLs (OpenAlex help pages, the ORCID integration guide, Crossref REST pages, DTD/XSD sources) were not re-captured, and the full data files were not downloaded. Whether upstream publishers hold the rights is outside what page captures can show.
- Security: NVD, the GitHub Advisory Database, release notes, jar signatures, OWASP-style scan, fat-jar conflicts (`verification/security-check/README.md`).
- README json blocks that are services-owned or not core records (vector metadata, request, async, job, error): not verified against a frozen contract.
- Removal procedure for personal data: not executable (no exclusion option in the scripts).
- Origin of the 11 same-name-different-bytes files and the older XSD copy in `datasets/.cache/`.
- No `Contracts.parse` test on a value object with a null number or boolean (code reading only); `rorChecksumOk` does not inspect its first character (public path does).
- R4 revert, R7 benchmark numbers, F2 ties, venue/institution grammar branches, F8 boundary tests, F17 redaction, as in earlier rounds.

### 0.8 Folder layout (`docs/agent-runs/phase-03/`)

```text
INDEX.md  RELOCATIONS.md  orchestrator-summary.md
work-orders/prompt.md
decisions/decisions-round2-orchestrator-record.md
agent-reports/   (6 files)
reviews/         (3 files)
verification/
  verification.md
  final-gate/     (clean-copy sbt log, validator log, ROR probe + log, link check)
  hocon-evidence/ (README + 7 logs)
  ror/            (README, ror-official-spec.md, raw-capture/ [raw ROR pages + generator + README], orchestrator and agent logs, both rounds)
  web-check/      (README, capture-index.tsv, raw/ licence pages, extract script + log)
  cache-inventory/ (README, inventory script + log, XSD pin check)
  security-check/ (README, raw OSV, POM, metadata)
  final-gate-2/   (final-round sbt, clean-copy and validator logs; agent logs)
handoff/later-phase-notices.md   (owners, compatibility policy, deferred follow-ups)
gate-assessment-evidence/   (not created by the orchestrator; left in place)
ratification.md  commit.txt  human-gate-library-typesafeConfig.md      (human-owned, in place)
amendment-A-*  probe-amendment-A3.*  review.md  factory-engineer-report.md  documentation-engineer-report.md   (committed history, in place)
```

### 0.9 Link check after the ROR update

`python3 -I docs/agent-runs/phase-03/verification/final-gate/link-check.py` (log: `verification/final-gate/link-check.log`): 33 markdown links and 54 staging paths checked, **0 broken, 0 missing**. It also lists 40 backticked names it could not resolve (old file names kept on purpose in `RELOCATIONS.md`, bare names relative to other folders, files that do not exist yet such as `human-gate.md`, `.claude/hooks/guard-dangerous.sh`); those are informational. The script covers `INDEX.md`, `RELOCATIONS.md`, this summary, and the two READMEs/records under `verification/hocon-evidence/` and `verification/ror/`, not the older agent reports and reviews (see `RELOCATIONS.md` section 3).

### 0.10 ROR closing round: result and review

Work: first-hand source capture (orchestrator); `rorChecksum` and `rorChecksumOk` narrowed to `private[core]` (`IdFormat.scala:254, :268`), canonical-form policy in the scaladoc (`:38-44`), three tests added (`RorIdSpec` 18 tests; core 523 to 526) (`domain-engineer`); README one-line fix (`documentation-engineer`). Executed: `sbt -batch check` exit 0, core 526, meta-build 81 (`verification/ror/orchestrator-sbt-check-ror-round2.log`). No file under `datasets/` was modified during the round; `observed-fields.json` is untouched (sha256 recorded; circumstantial, there is no git baseline: `verification/ror/orchestrator-ror-callers-and-datasets-check.log`). Orchestrator's grep: the helpers have no caller outside `IdFormat.scala` and `RorIdSpec.scala`.

Reviewer verdict: **APPROVE WITH CONDITIONS**; conditions A, C, D, E, F closed; B closed except the items nobody could check (ROR JSON schema, later generator versions; the reviewer did not read the HTML itself). Detail and the table: `verification/ror/README.md` section 7.

Two optional LOW items from that review: (1) a defence-in-depth test `assert(!IdFormat.rorChecksumOk("02mhbdp94\n"))` so newline rejection does not rest on `ValueRe` alone. **Decided: skipped for this gate** (it was built and mutation-proven in the working tree, then removed; it stays a follow-up). (2) Whether the circumstantial evidence for the untouched `observed-fields.json` is enough (no git baseline exists). Neither blocks the gate.

### 0.11 Final-round review and the `Contracts.parse` finding

A `code-reviewer` reviewed this round (comment-only changes in `modules/core`, the README labels, the personal-data note and manifest entry, and the evidence records): **APPROVE WITH CONDITIONS**, no blocking defect. Its conditions and how each stands:

| Condition | State |
|---|---|
| 1. `ScholarPickler`'s claim that null references are "caught by Contracts (NullScan)" | **Confirmed wrong for `Contracts.parse` by an executed probe** (19 cases, `verification/parse-null-probe/`): `parse` returns `Right` holding a null for a null string, collection, list element, enum or nested record; it reports only null numbers and booleans. Comments in `ScholarPickler.scala` and `Contracts.scala:57` now say this and widen the required services-side tests. **No code change.** The decision on how to close it is item 4 above |
| 2. `orchestrator-summary.md` section 0.6 and `INDEX.md` stale | **Fixed.** Some of the staleness the reviewer read had already been fixed while it was reading; the final text is what this file now says |
| 3. Record decision 7 and the Write exception in a human-written gate record | **Yours** (item 6 above) |
| 4. Explain why `IdFormat.scala` has a 15:20 modification time | `IdFormat.scala` was touched by the optional-newline-test experiment (mutated for the mutation proof, restored by Edit, read back by the agent). I checked the restored lines: `rorChecksumOk` (`IdFormat.scala:268-270`) is `value.length != 9` and `.contains(value.substring(7))`; a search for `startsWith`, `length < 9`, `trim` and `exists(` finds only the unrelated uses at lines 124, 129, 135, 197, 227 and 273. This is read-back evidence; there is no git baseline for the untracked file, and a leftover mutation would not necessarily fail the suite (the mutation made one test fail, not all) |

Low-severity items the reviewer found and their disposition: README label 1 is not marked non-exhaustive and the notices wording on the request block (both now stated in `handoff/later-phase-notices.md`); personal-data note wording ("Real people named" holds counts of elements, the cache section does not mention the older sample copies with different bytes; the removal channel is undefined); manifest line numbers in `web-check/README.md` (corrected); cache group table (corrected); `webfetch_summary_only` labels in the manifest (not required). The README labels remain a documentation-engineer matter and the personal-data wording a dataset-engineer matter; neither was changed again.

This last change (probe, scaladoc, README and notice wording) was **not** re-reviewed by a `code-reviewer`: it is comment-only in `modules/core` and was verified by the executed probe, the green `sbt check` (`verification/final-gate-2/`), and the orchestrator's read-back.

Phase 3 work order: `work-orders/prompt.md`. Project Phase 3 = "define contracts, configuration, and dataset manifests". This folder also holds the committed amendment A evidence (`ratification.md`, `review.md`, the amendment-A files, `documentation-engineer-report.md`, `factory-engineer-report.md`, `probe-amendment-A3.*`), which is not part of this phase's work.

## 1. Status

| Work-order item | State |
|---|---|
| Dataset manifest for DBLP and the selected enrichment datasets (OpenAlex, ORCID, Crossref), with all README fields | Done. 4 datasets, 35 `NOT-OBSERVED` values each with a reason |
| Bounded, idempotent download and sample scripts under `datasets/scripts` | Done. Every network read has a byte cap; no script defaults to a full download |
| Legal sample files under `datasets/samples`; schema notes under `datasets/schemas` | Done. About 1.08 MB of samples; schema notes for all 4 datasets |
| 20 immutable domain records, each with mandatory provenance | Done (`modules/core`) |
| Stable researcher, work, edge, evidence and run ID functions (plus chunk, graph-edge, mention, bundle, node IDs) | Done |
| Enums: source type, match outcome, evidence type, collaboration metric, query operation, verification status (plus graph node and edge types) | Done. Wire values frozen by tests |
| Configuration loader: environment variables plus versioned HOCON or YAML files | **Done for HOCON; YAML not done.** The typed config, validation, precedence and an environment-only entry point (`ConfigLoader.fromEnvironment`) exist. `HoconDocumentParser` reads HOCON documents (library `com.typesafe:config:1.4.9`, your approval record `human-gate-library-typesafeConfig.md`), within a documented supported subset (section 5A). **YAML is still unsupported** (the work order says "HOCON or YAML"; no YAML library is approved). You accepted HOCON-only as satisfying "HOCON or YAML"; YAML is deferred, not a gate blocker. `ConfigDocumentParser.Unavailable` is kept for callers with no parser |
| Serialization and schema-version tests; frozen JSON wire examples | Done. 21 byte-exact goldens |
| Validation: missing provenance, confidence range, unsupported schema version, malformed stable ID, undirected pair order, start year after end year | Done, each with rejecting and accepting tests |
| `sbt check` | Passes (section 3) |

## 2. The six Phase 3 gate items

| Gate item | Evidence | Caveat |
|---|---|---|
| Every record has provenance | Types require it; validators reject null, absent and blank provenance on all 19 non-Provenance contracts; a null number or boolean can no longer default into a valid record | Enforced at `Contracts.read` and `write` only; see 6.4 (value-object nulls) |
| Wire-format contract tests pass | 21 goldens, `ContractWireSpec`; `sbt check` exit 0 | Goldens and hash values did not change during the rework |
| Dataset manifest validation passes | `validate_manifest.py --xml-checks`: 29 passed, 0 failed, 0 skipped, exit 0; `--self-test` passes | Checks internal consistency, not that a license or URL is true |
| Sample scripts do not silently fetch large files | Static check in the validator plus reviewer reading of every script; default workflow reads the first 8 MiB of the DBLP release, 2 OpenAlex calls, up to 40 Crossref calls | |
| Pair ordering and time-window tests pass | `PairOrderSpec` (7), `TimeWindowSpec` (9), plus validation tests | |
| The reviewer verifies that no dataset license, identifier or source is invented | Three review rounds (`reviews/review-phase3-round1.md`, `-round2.md`, `-round3.md`); verdict of round 3: APPROVE WITH CONDITIONS, no defect that changes the gate result | **The reviewer has no web access.** It checked consistency (every claim cites a saved file or is marked `NOT-OBSERVED`), not truth. Checking the license and URL claims against the official pages is a human step (6.7) |

## 3. Final verified state (orchestrator's own runs, see `verification/verification.md`)

- **Current gate (after the HOCON addendum): `sbt -batch check` in the repository, exit 0. Core `Passed: Total 523` (508 before the ROR correction), meta-build (`VersionLedgerSpec`) `Passed: Total 81`, no failures.** Raw log: `verification/ror/orchestrator-sbt-check-ror.log`. Earlier logs (core 482, 495, 508) are in `verification/hocon-evidence/`.
- Before the addendum (the figures the rest of this section was written against): core 464, meta-build 76. The difference is 44 core tests (`HoconDocumentParserSpec`) and 5 meta-build tests.
- The clean-scratch-copy gate and the dataset validator were **re-run after the HOCON addendum and the reorganisation** (section 0.1; both pass). The eleven mutation checks below were run before the addendum and were not repeated.
- The same gate in a clean scratch copy (no `target`, no `.git`): exit 0; formatter checked 40 core Scala files.
- Dataset validator: 29 passed. `git add --dry-run datasets/` lists 49 files and none under the ignored cache.
- Eleven mutation checks on the newest core code, all caught by tests. These are second-party reproductions of mutations the domain-engineer also ran, not independent probes (`verification/verification.md` 8.3).
- Tracked files changed: `.gitignore` (before the addendum) and, with the addendum, `build.sbt`, `project/Versions.scala` and `project/src/test/scala/VersionLedgerSpec.scala`.

## 4. What the work order asked to be reported

Details are in `agent-reports/domain-engineer-report.md` (sections A to G, from before the rework) and the two rework reports; this section states the current rule where the rework changed it.

**Sample serialized records.** `agent-reports/domain-engineer-report.md` section B shows CoauthorEdge, EvidenceItem, MatchDecision and AnswerClaim (synthetic data). All 20 records have a byte-exact golden in `ContractWireSpec`. Wire rules: `None` is written as `null`; defaults are always written; map keys ascending, fields in declaration order; unknown keys and unknown enum strings are rejected.

**Stable ID formulas.** Common construction: `hash32(tag, p1..pn)` = lower-case hex of the first 16 bytes of SHA-256 over length-prefixed UTF-8 parts (no clock, no randomness). Table (unchanged by the rework unless noted):

| ID | Formula |
|---|---|
| work | `<ns>:<percent-encoded sourceId>`. **DOI** (`doi:` namespace): the source ID goes through `Doi.canonical`: trim; strip a `doi.org` or `dx.doi.org` URL prefix or a leading `doi:` scheme (any case) once; percent-decode once as strict UTF-8; lower-case with `Locale.ROOT`; shape `10.<4-9 digits>/<suffix>` with no whitespace or `%`. **OpenAlex** work IDs strip `https://openalex.org/`. Fallback `scw-v1:hash32("work-fallback/v1", normalizedTitle, year-or-"-", firstAuthorKey)` |
| researcher | `orcid:NNNN-NNNN-NNNN-NNNX` (bare, upper-case X, ISO 7064 mod 11-2 check digit; URL and lower-case input are normalised by `StableIds.canonicalOrcid`), `openalex:A<digits>`, `s2author:<digits>`, or the ScholarChain identity `scid-v1:hash32("scid/v1", anchorKey)` |
| mention | `am-v1:hash32("mention/v1", workId, ordinal)` |
| coauthor edge | `coedge-v1:hash32("coauthor-edge/v1", a, b, "<start>-<end>", policyVersion)` with (a, b) in canonical order |
| graph edge | `ge-v1:hash32("graph-edge/v1", edgeType, from, to, policyVersion, n, e1..en)`; endpoints canonicalised for COAUTHORED_WITH only; evidence keys sorted and de-duplicated |
| evidence | `ev-<type slug>-hash32("evidence/v1", type, datasetId, sourceRecordId, snapshot, textHash)` |
| chunk or profile | `chunk-v1:hash32("chunk/v1", entityId, sourceVersion, documentType, ordinal-or-"-", textHash)` |
| bundle | `eb-hash32("bundle/v1", queryId, n, sorted evidence IDs)` |
| run | `run-hash32("run/v1", jobName, codeVersion, inputDigest, configDigest, attempt)`; a rerun is `attempt+1` |
| venue | `venue-v1:<32 hex>`, `openalex:S<digits>`, or `<name>-venue:<value>` |
| institution | `institution-v1:<32 hex>`, `ror:<9 lower-case alphanumerics>`, `openalex:I<digits>`, or `<name>-institution:<value>` |
| topic | `topic-v1:<32 hex>`, `openalex:T<digits>`, `openalex:subfields/<n>`, `openalex:fields/<n>`, `openalex:domains/<n>`, or `<name>-topic:<value>` |

Validators recompute edge, graph-edge, evidence, bundle and mention IDs from the record fields; a well-formed ID that does not match is MALFORMED_ID. Node-ID namespaces are disjoint (a venue field cannot hold a researcher, mention, edge or DOI ID). Percent-encoding inside an ID must be canonical, and an unpaired surrogate is rejected. The `<name>-venue` / `-institution` / `-topic` convention and the `ror:` 9-character shape are the domain-engineer's and are only partly confirmed by real sample values (6.3).

**Pair canonicalization rule.** A pair (a, b) is canonical if and only if `a.compareTo(b) < 0`: UTF-16 code-unit lexicographic order, case-sensitive and not numeric (`openalex:A10` sorts before `openalex:A9`); equal IDs are a self pair and invalid. Enforced by the `CoauthorPairCandidate` and `CoauthorEdge` constructors (they throw `ContractViolationException`), by the GraphEdge validator for COAUTHORED_WITH, and by the ID functions. Producers use `CoauthorPairCandidate.canonical`, `CoauthorEdge.build` or `Contracts.read`; the raw constructor, `apply` and `copy` throw.

**Configuration precedence, highest first.** (1) `SCHOLARCHAIN_<FIELD_PATH>` environment variable per field (an empty value counts as unset; `schemaVersion` is not overridable); (2) a later document over an earlier one (objects deep-merge, a list replaces whole, `null` unsets); (3) an earlier document; (4) no built-in default: a required field still unset is MISSING_FIELD naming the variable that can supply it. `${NAME}` placeholders in document strings may read only `SCHOLARCHAIN_*` variables and nine README example names (`RAW_BUCKET`, `CURATED_BUCKET`, `GRAPH_BUCKET`, `RAG_BUCKET`, `NEPTUNE_ENDPOINT`, `VECTOR_BUCKET`, `EMBEDDING_MODEL_ID`, `SYNTHESIS_MODEL_ID`, `VERIFICATION_MODEL_ID`). 38 fields are required, with no default for any bucket name, endpoint, AWS account ID, threshold, model ID, graph window or bridge parameter. Violations never echo a value; `SecretsConfig.toString` prints `<set>` or `<unset>`.

**Schema versions** (in `provenance.schemaVersion`): `work-v1`, `author-mention-v1`, `researcher-v1`, `authorship-v1`, `publication-team-v1`, `coauthor-pair-candidate-v1`, `coauthor-edge-v1`, `researcher-metrics-v1`, `venue-v1`, `institution-v1`, `topic-v1`, `match-decision-v1`, `graph-node-v1`, `graph-edge-v1`, `evidence-v1`, `evidence-bundle-v1`, `query-plan-v1`, `answer-claim-v1`, `answer-response-v1`, and `config-v1`. Each kind accepts only its own version. **Upgrades are lockstep** (your decision D3).

**Known unresolved dataset questions.** The full lists are in `agent-reports/domain-engineer-report.md` section G and `agent-reports/dataset-engineer-report.md` assumptions 1 to 10 (and `agent-reports/dataset-engineer-rework-1-report.md`). The ones that matter most:
- The manifest dataset keys now equal the core `SourceType` wire ids for the four selected datasets (checked by string comparison, not a test).
- The 35 `NOT-OBSERVED` values (for example full-file checksums, uncompressed sizes, record counts, Crossref file-level terms, next release dates, the bucket name).
- The DBLP head sample (8 MiB) holds 55,089 publication records and one venue for the `conf/` records; the README minimum of 100,000 DBLP works needs a larger prefix, and its yield is `NOT-OBSERVED`. No cost bound is approved for a larger run.
- ORCID is implemented at the identifier-evidence and parser-contract level only (three synthetic records plus real ORCID iDs found in other samples). Real ORCID ingestion (a 57 GB archive and the Use Policy's privacy terms) is your decision.
- Four datasets, not the "five or more" of a strong submission. Semantic Scholar's license and key requirement are `NOT-OBSERVED`.
- OpenAlex and Crossref samples are live API data from 2026-11-04, not the snapshot; a refresh can change the bytes.

## 5. What changed after the first agent reports

Review round 1 found 19 items. All were closed or documented, and are listed in `agent-reports/domain-engineer-rework-1-report.md`, `agent-reports/dataset-engineer-rework-1-report.md` and `agent-reports/build-engineer-report.md`. The ones that changed behaviour: one DOI canonicalizer and disjoint node-ID namespaces; provenance-key mapping and JSON-null handling; locale-independent case mapping; an environment-only config entry point; placeholders limited to an allowlist; the dataset validator now fails on skipped checks, checks a tree of expected files, and the contact e-mail goes only to `api.crossref.org`; raw evidence captures under `datasets/evidence/`; `datasets/.cache/` git-ignored. Round 2 added your four decisions, the `doi:` prefix, topic hierarchy levels, null rejection for required numbers and booleans (found by the orchestrator's probe), ASCII-only percent-decoding, and `__pycache__/` ignored. Round 3 added documentation of limits.

## 5A. HOCON addendum (library approval, reader, review)

**Completed.** Routed in amendment A order: `dependency-updater` added `Versions.typesafeConfig = "1.4.9"` (update report `reports/dependency-updates/typesafe-config-1.4.9.md`); `build-engineer` created `project/Dependencies.scala` (one coordinate, `Versions.*` reference only), wired it into `core` only and extended `VersionLedgerSpec`; `domain-engineer` built `HoconDocumentParser` and `HoconDocumentParserSpec` (44 tests) in `modules/core`. Approval reference: `docs/agent-runs/phase-03/human-gate-library-typesafeConfig.md` (written by you; no agent wrote it). Module graph unchanged; `core` gained a library dependency only (no runtime dependencies of its own; three test-scope ones in its POM).

**What the parser accepts and rejects** (full list in the `HoconDocumentParser` scaladoc, pinned by tests): it parses only the string it is given (`parseString`, no `load`, no `resolve`, no system properties, no environment, no files). Accepted: objects, arrays, scalars, comments (`#`, `//`), dotted and unquoted keys, quoted strings, `=` / `:` / `{` shorthand, trailing commas, duplicate-key merge, string and number concatenation. Rejected with `INVALID_VALUE` and a fixed message (no value echoed): every `include` form, `+=`, unquoted substitutions that survive, **triple-quoted strings**, **keys over 64 dot-separated segments**, bracket nesting over 64, documents over 1 MiB. A quoted `"${NAME}"` is a plain string handed to the existing allowlisted resolver. Integers beyond 2^53 come back from the parser as +Infinity and are rejected by the resolver with the field path. Precedence rules are unchanged.

**Resolutions.**

| Finding | State |
|---|---|
| Review 1 (deep nesting, `StackOverflowError`) | Fixed; N1 and N2 below closed the remaining gaps |
| Review 2 (`ConfigLoader.scala` edit not provable as comment-only) | Closed: non-comment lines identical to the earlier snapshot (orchestrator check) |
| Review 3 (`Long.MinValue` range check) | Fixed; boundary test fails if reverted |
| Review 4 (missing tests), 5 (stale comments) | Fixed |
| N1 triple-quoted strings desynchronise the scan | Resolved: `"""` outside a quote is rejected; executed mutation shows the test bites |
| N2 dotted-key depth; untested overflow catch | Resolved for keys (`MaxKeySegments` = 64); overflow catch now covered through a `private[config]` seam; executed mutation shows the test bites |
| N3, N4 documentation | Resolved: scaladoc separates parser behaviour, parser non-rejections and resolver validation (for example an overridden `${X}` is dropped, never read) |
| N5 include tests, N6 long-number test | Resolved: nine include forms against nonexistent targets assert our exact policy message; the 100,000-digit number has a specific expected result |
| **N7 substitution-path segments are not bounded** | **Open. Accepted by you as a documented residual risk, limited to operator-supplied configuration.** Follow-up before untrusted configuration is supported: bound `${...}` path segments (dot check at `}` plus a test); owner `domain-engineer`. Unrun: whether a long substitution path overflows anything, which is unverified |
| N8, N9 (seam visibility, doc nits) | Information only, no action |
| Findings 6 and 7 of review 1 (YAML-name exclusion, saved Maven/OSV output) | **Deferred by you** |

Final reviewer verdict: **APPROVE WITH CONDITIONS**, no blocking defect; the open conditions are N7 (accepted) and the acknowledgements below.

**Acknowledged by you (in chat, 2026-11-05; recorded here by the orchestrator, not a human-written gate record):** the supported-subset changes (triple-quoted strings and keys over 64 segments are rejected); the `sbt core/scalafmt` run through Bash, verified comment-only (reviewer's code reading of the pre-format copy; `scalafmtCheck` passes in the final log); the earlier `ConfigLoader.scala` Bash edit, whose process-deviation record is preserved. Neither deviation authorises future Bash edits or guard workarounds.

**Evidence in the repository:** `verification/hocon-evidence/README.md` (index, review record, deviations); `verification/hocon-evidence/orchestrator-sbt-check-n1-n6.log` (the current gate); `verification/hocon-evidence/mutation1-triplequote-revert.log`, `verification/hocon-evidence/mutation2-stackoverflow-catch-removed.log`; `reports/dependency-updates/typesafe-config-1.4.9.md`; `human-gate-library-typesafeConfig.md`.

## 6. What you have to decide or do

Decided by you this session (the orchestrator's record is `decisions/decisions-round2-orchestrator-record.md`): D1 accept `doi:`; D2 topic hierarchy levels only; D3 lockstep schema upgrades; D4 one normalised score.

Open, in rough order of when they bite:

1. **~~HOCON library approval record~~ Done** (section 5A). **YAML: decided.** You accepted HOCON-only as satisfying "HOCON or YAML"; YAML is deferred, and a later YAML library would need its own approval record (`human-gate-library-<constant>.md`; the `VersionLedgerSpec` JSON check already tolerates artifacts with "yaml" in the name, which is the deferred finding 6). Also still open from the addendum: the **N7 follow-up** (bound `${...}` substitution-path segments) before untrusted configuration is supported, and the **deferred** optional findings 6 and 7.
2. **Value-object nulls (round 3 C3).** `ScholarPickler.read` of a JSON null in a number or boolean field of a value object (for example `QueryAnalysis`, `QueryConstraints`) now throws, and `Contracts.translate` is not public. Decide before the services module is built: a validator-free public `Contracts` entry point, or a public `translate`. Documented in the `ScholarPickler` scaladoc.
3. **Confirm the domain-engineer's assumptions:** a DOI whose decoded form contains a literal `%` is rejected; the `ror:` shape is now **closed** (official pattern and checksum, 0.2 and 0.10); the OpenAlex `S`/`I`/`T` prefix letters (real sample values agree, per round 2); the `<name>-venue/-institution/-topic` convention (invented, unconfirmed); the nine-name placeholder allowlist.
4. **F11:** whether the JSON reader should reject numeric strings (`"year":"2024"`). Today it accepts them; a test pins that. Strictness is not a small change.
5. **Privacy.** The committed DBLP, OpenAlex and Crossref samples contain real author names and ORCID iDs (per the agents' counts: 46 ORCID iDs among 187 DBLP authors; 111 of 154 OpenAlex authorships and 22 of 30 OpenAlex authors; 26 ORCID iDs in the Crossref sample, whose denominator the orchestrator did not verify). The sources are described as CC0, but CC0 does not address personal-data rules, and there is no removal procedure.
6. **`datasets/.cache/`** (about 44 MB, now git-ignored, not deleted). It holds an 85,720-record DBLP extract with real names and ORCID iDs, ORCID schema copies with no recorded license header, and files of unrecorded origin that predate this work order (their provenance names a script that does not exist). Deleting data is a human action.
7. **Web verification of the dataset claims.** Licenses (DBLP CC0 and ODC-By, OpenAlex CC0, ORCID CC0 with the privacy caveat, Crossref terms), URLs, sizes and checksums. The evidence index has 13 entries (11 stored files under `datasets/evidence/`, plus an indexed sample file and a refetch command for a file too large to store) and the validator checks their hashes against the index, not against the live sources; the `webfetch_summary_only` claims are model summaries of pages, not captured files.
8. **Two guard episodes to rule on.** (a) The domain-engineer's Bash command was blocked because it named config fields containing the word "Secret" (a text-matcher false positive); it then made the same edits with the Edit and Write tools. The round 2 reviewer reads that as legitimate (the reviewer's opinion; recorded here as a process deviation, **not** as an authorisation; see 0.4); the guard's rule is a `.claude/**` matter (`factory-engineer`, ratification, restart). (b) In rework 2 the same agent rewrote one test file with a Python heredoc through Bash, though told to use Edit or Write; the guard does not fence Bash writes (Known gap 1A). The reviewer saw nothing wrong with the result. (c) In the HOCON addendum the same pattern recurred twice: a Python heredoc edit of `ConfigLoader.scala` (comment-only, verified; **accepted by you**) and an `sbt core/scalafmt` run through Bash (comment-only reflow; **recorded at your request**). Three Bash-edit episodes by `domain-engineer` in one phase, despite explicit instructions each time, is a pattern worth a routing or role-prompt decision (a `factory-engineer` matter).
9. **README example JSON** still fails the contract for other reasons (missing provenance, placeholder IDs); only the invalid `ror:example` value was fixed (0.10). That is `documentation-engineer`'s file and a spec change.
10. **Later-phase owners to tell:** storage-engineer must check against the AWS documentation whether S3 Vectors returns a distance or a similarity (needed for the score mapping); test-engineer later: a cross-module test that committed sample IDs go through the core ID functions, the SourceType-to-manifest tie, and a `CoauthorPairCandidate` adversarial test; entity-resolution: what to do with an ORCID that has a bad check digit; hadoop and spark: use `Contracts.read` or `CoauthorPairCandidate.canonical`, never the raw constructor, and never their own codec for a core record.
11. **Fifth dataset / larger DBLP prefix / real ORCID ingestion:** each needs a decision and, for the larger runs, an approved cost bound.
12. **Unverified checks that remain** (nothing below was run; do not read the summary as covering them):
    - **Stale-text search, blocked.** The orchestrator's repo-wide read-only search for stale "pending approval" wording over `modules/core/src`, `README.md` and `docs/agents.md` was blocked by `guard-dangerous.sh` (a false positive on the path `docs/agents.md` in a read-only search). It was not worked around. `ConfigSchema`, `ViolationCode` docs, `README.md` and `docs/agents.md` are unchecked for stale text.
    - **Library behaviour from memory, no probe:** quoted strings cannot span lines; a key followed by a newline is an error; the library's triple-quote handling; a long `${...}` path (N7). The `PROBE` run output was not saved.
    - **Vulnerability review:** only an OSV query (asserted, raw output not saved) and a Maven Central existence check; NVD, the GitHub Advisory Database, release notes and fat-jar conflicts in spark/services were not checked. The sign-off is yours.
    - **Dataset licenses, URLs, sizes** (item 7), the **R4 revert**, the **R7 benchmark numbers**, the **F2 ties**, the **venue/institution grammar branches**, the **F8 boundary tests** and **F17 redaction**, as in earlier rounds.
    - The clean-scratch-copy build and the dataset validator were re-run after the addendum and the reorganisation and pass (section 0.1). The mutation checks were not repeated.
13. **The Phase 3 gate itself, the commit and `commit.txt`.** `human-gate.md` and `commit.txt` are yours to write. The explicit staging list is below, by path, **not run by the orchestrator** (never `git add -A`; nothing is staged now). Lines marked NEW were added by the HOCON addendum or the reorganisation; the paths are the final ones after the reorganisation.

```text
# build, version ledger, library (HOCON addendum)
git add .gitignore build.sbt project/Versions.scala project/Dependencies.scala project/src/test/scala/VersionLedgerSpec.scala
git add reports/dependency-updates/typesafe-config-1.4.9.md

# source and datasets (core now includes HoconDocumentParser, the ROR rule and RorIdSpec; datasets includes schemas/personal-data.md)
git add modules/core/src/main/scala/org modules/core/src/test/scala/org
git add datasets                                   # none from the ignored cache

# README: one ror line and two 'Illustrative only' labels (documentation-engineer)
git add README.md

# evidence (every untracked file under docs/agent-runs/phase-03 except the human-owned records and gate-assessment-evidence)
D=docs/agent-runs/phase-03
git add $D/INDEX.md $D/RELOCATIONS.md $D/orchestrator-summary.md
git add $D/agent-reports/build-engineer-report.md $D/agent-reports/dataset-engineer-report.md $D/agent-reports/dataset-engineer-rework-1-report.md
git add $D/agent-reports/domain-engineer-report.md $D/agent-reports/domain-engineer-rework-1-report.md $D/agent-reports/domain-engineer-rework-2-report.md
git add $D/decisions/decisions-round2-orchestrator-record.md
git add $D/handoff/later-phase-notices.md
git add $D/reviews/review-phase3-round1.md $D/reviews/review-phase3-round2.md $D/reviews/review-phase3-round3.md
git add $D/verification/final-gate-2-agent-sbt-check-after-ror-test-removal.txt $D/verification/verification.md
git add $D/verification/cache-inventory/README.md $D/verification/cache-inventory/cache-inventory.log $D/verification/cache-inventory/cache-inventory.py
git add $D/verification/cache-inventory/xsd-pin-check.log
git add $D/verification/final-gate/clean-copy-sbt-check.log $D/verification/final-gate/dataset-validator-xml-checks.log $D/verification/final-gate/link-check.log
git add $D/verification/final-gate/link-check.py $D/verification/final-gate/make-staging-list.py $D/verification/final-gate/ror-checksum-probe.log
git add $D/verification/final-gate/ror-checksum-probe.py
git add $D/verification/final-gate-2/agent-dataset-engineer-xml-checks.out $D/verification/final-gate-2/agent-personal-data-count.py $D/verification/final-gate-2/agent-sbt-check-after-newline-test-removal.txt
git add $D/verification/final-gate-2/agent-sbt-check-after-scaladoc-fix.log $D/verification/final-gate-2/clean-copy-sbt-check.log $D/verification/final-gate-2/dataset-validator-self-test.log
git add $D/verification/final-gate-2/dataset-validator-xml-checks.log $D/verification/final-gate-2/sbt-check-working-tree.log
git add $D/verification/hocon-evidence/README.md $D/verification/hocon-evidence/final-sbt-check.log $D/verification/hocon-evidence/mutation1-triplequote-revert.log
git add $D/verification/hocon-evidence/mutation2-stackoverflow-catch-removed.log $D/verification/hocon-evidence/orchestrator-sbt-check-hocon-fixes-round1.log $D/verification/hocon-evidence/orchestrator-sbt-check-hocon-initial.log
git add $D/verification/hocon-evidence/orchestrator-sbt-check-n1-n6.log $D/verification/hocon-evidence/scalafmt.log
git add $D/verification/parse-null-probe/agent-probe-contracts-parse-nulls.log $D/verification/parse-null-probe/agent-sbt-check-after-scaladoc.log
git add $D/verification/ror/README.md $D/verification/ror/agent-baseline-green.log $D/verification/ror/agent-mutation-a-98to97.log
git add $D/verification/ror/agent-mutation-a2-drop-times-100.log $D/verification/ror/agent-mutation-b-widen-alphabet-base36.log $D/verification/ror/agent-mutation-b2-regex-only-widen.log
git add $D/verification/ror/agent-mutation-c-drop-leading-zero.log $D/verification/ror/agent-mutation-d-remove-checksum-check.log $D/verification/ror/agent-sbt-check-attempt1-scalafmt-fail.log
git add $D/verification/ror/agent-sbt-check-final.log $D/verification/ror/agent-scalafmtcheck-attempt2.log $D/verification/ror/agent2-check-final-restored.log
git add $D/verification/ror/agent2-check-final.log $D/verification/ror/agent2-mut1a-trim-ror-only.log $D/verification/ror/agent2-mut1b-trim-ror-and-split.log
git add $D/verification/ror/agent2-mut2-length-only.log $D/verification/ror/agent3-mutation-rorChecksumOk-newline-removed-later.log $D/verification/ror/agent3-sbt-check-newline-test-added.log
git add $D/verification/ror/clean-copy-sbt-check-after-ror.log $D/verification/ror/dataset-validator-xml-checks-after-ror.log $D/verification/ror/orchestrator-ror-callers-and-datasets-check.log
git add $D/verification/ror/orchestrator-sbt-check-ror-round2.log $D/verification/ror/orchestrator-sbt-check-ror.log $D/verification/ror/ror-official-spec.md
git add $D/verification/ror/raw-capture/README.md $D/verification/ror/raw-capture/capture-notes.txt $D/verification/ror/raw-capture/generaterorid.py
# NOT staged (large third-party HTML, kept locally): ror/raw-capture/ror-docs-identifier.html and ror-docs-v2-identifier.html
git add $D/verification/security-check/README.md $D/verification/security-check/capture-notes.txt $D/verification/security-check/config-1.4.9.pom
git add $D/verification/security-check/maven-metadata.xml $D/verification/security-check/osv-query-com.typesafe-config-1.4.9.json
git add $D/verification/web-check/README.md $D/verification/web-check/capture-index.tsv $D/verification/web-check/extract-license-claims.log
git add $D/verification/web-check/extract-license-claims.py
git add $D/verification/web-check/raw/openalex-LICENSE.txt $D/verification/web-check/raw/orcid-figshare-article-34697766.json
# NOT staged (large third-party HTML, kept locally, hashes in capture-index.tsv): the seven web-check/raw/*.html files
git add $D/work-orders/prompt.md

# yours to stage (human-written; the orchestrator does not list these as staged work)
git add $D/human-gate-library-typesafeConfig.md    # your approval record
# git add $D/human-gate.md                          # when you write it
# git add $D/commit.txt                             # only after you record this phase's hash

# optional: not created by the orchestrator; stage only if you want it committed
# git add $D/gate-assessment-evidence
```

`docs/agent-runs/phase-03/commit.txt` was already untracked when this session started (it records the amendment A commit hash) and is deliberately left out. `git add datasets` stages 49 files and none from the ignored cache. No constitutional file (`CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`) was changed in this phase, so no ratification or restart is needed for it.

## 7. Process record: what went wrong in this phase

- **Overwrite of `review.md`.** The orchestrator saved the round 1 review to `review.md`, which already held the committed amendment A review, without reading it first. It was restored from `a7c24ad` (`git status` shows it unmodified) and the Phase 3 review lives in `reviews/review-phase3-round1.md`. Explained in that file's closing note.
- **Misleading process monitor.** For a while the orchestrator reported "two sbt JVMs running" for the domain-engineer; the check matched its own shell. It was corrected when noticed; the agent was in fact working.
- **Overstated independence of the mutation checks, and an invalid harness label.** The first set was described as independent when six of seven matched the agent's own list (corrected, `verification/verification.md` 7.3 and 8.3). Two later attempts did not compile and the harness had labelled any non-zero exit as "caught"; the harness was fixed and those two were redone (8.3).
- **Rate limit.** The first `dataset-engineer` run stopped on an API rate limit and was resumed from its saved transcript.
- **The orchestrator did not catch** that the dataset validator printed PASS for skipped checks (the agent's report said the opposite) until the reviewer did.
- **HOCON addendum.** (1) I wrote the first staging list before the addendum and had to extend it; the NEW lines in 6.13 are the difference. (2) My blocked stale-text search is recorded as unverified rather than redone another way. (3) The agent reports and the three HOCON review reports exist only in the session transcript; `verification/hocon-evidence/README.md` is a condensed record, not a verbatim copy. (4) I accepted a `domain-engineer` claim that the first `sbt check` failure was formatting only after reading its log summary, then re-ran the full gate myself each round (482, 495, 508).
- **`sbt` use.** The agents were told to run sbt one at a time, and the orchestrator did not start a competing sbt while an agent was working; it waited, with the stop hook blocking the whole time because the test marker was stale.
