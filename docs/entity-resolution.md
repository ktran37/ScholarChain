# Entity resolution (Phase 5)

Status: implemented and tested on synthetic fixtures; **uncalibrated and unevaluated**. (Phase 5 history: "No
human labels exist yet" was true in Phase 5 and is no longer current; human labels now exist and the split `/7` is
frozen, see the Phase 13b update below.) This document states no precision, recall, F1 or accuracy, and nothing here
is approved. Counters quoted below are run counts, not correctness measures. Every statement cites the file it comes
from (paths relative to the repository root).

**Phase 13b update (P13B-B10-DOCS, 2026-11-18; uncommitted working tree).** Two Phase 13b changes postdate the
statements below. (1) Part A (committed `9835ea9`) froze the stratified split `entity-work-grouped-split/7`
(CALIBRATION 169, HELD_OUT 114; frozen manifest `docs/agent-runs/phase-13b/verification/split-manifest-v7.json`,
sha256 `5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb`), and no held-out metric has been computed
(`docs/agent-runs/phase-13b/run-status.md`, Steps table and "Freeze of record"). So the "no human labels" and split
`/6` statements below are history for Phase 5. (2) Part B adds a firewalled live adjudication path for the deployed
`entity-resolution` batch job, described in section 14. **Nothing has been called live yet:** Part B is tested
offline only, with synthetic data and local stubs, at $0; the first live model call is Phase 14
(`docs/agent-runs/phase-13b/part-b/run-status.md`, "Cost rule for Part B"). The held-out evaluation stays one
separate, later run (human decision H1; section 14.6). Written by `documentation-engineer` under work order
P13B-B10-DOCS (prose only, no sbt). No gate claim.

**Phase 5 history, not current (P13B-B10-DOCS-02, 2026-11-18).** Every statement in this file that calls the split
`entity-work-grouped-split/6` "current", or says that no human label exists or that no split has been frozen (the
status line above, the version list below, the update history, and section 10), describes Phase 5 and is history.
The current split is the frozen `entity-work-grouped-split/7` (`SplitDesign.Version7` in
`modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/Split.scala`; `SplitDesign.Version`
there stays `/6`, kept readable for the Phase 5 rules). The human approved it in
`docs/agent-runs/phase-13b/human-gate-er-split-v7.md` (decision D-A, 2026-11-17; 283 human labels, CALIBRATION 169,
HELD_OUT 114), and the frozen manifest is `docs/agent-runs/phase-13b/verification/split-manifest-v7.json`
(`"splitVersion": "entity-work-grouped-split/7"`, `"status": "FROZEN"`; file sha256 as above). Under the same record's
decision D-C (b), `evaluate` and `candidate-recall` refuse pre-`/7` manifests; the Phase 5 results stay in the
committed reports (implemented by P13B-A3a, DONE in the Steps table of `docs/agent-runs/phase-13b/run-status.md`;
not re-checked in the code here). **No metric is given here:** no held-out evaluation has run (human decision H1; section 14.6).

Versions described (current, checked against the code on 2026-11-07; the resolver version, the run manifest
line and the canonical-link schema re-checked against the code on 2026-11-15 for Phase 11): resolver `er-resolve/10`
(`Resolver.CodeVersion`, `run/Resolver.scala:109`; `er-resolve/9` until Phase 11 repair P11-REPAIR-07, section 6a),
run manifest `resolution-manifest-v2` (`Resolver.ManifestSchema`, `run/Resolver.scala:110`), canonical link
`canonical-link-v2` (`SchemaVersions.CanonicalLink`, `core/SchemaVersions.scala` lines 72-73, re-read 2026-11-16; `canonical-link-v1`
stays readable), `id-rules/2`, `norm/1`, `features/1`, policies `researcher-identity-policy/2` and
`work-policy/2`, evaluation `er-evaluation/5` (`EvaluationTool.Version`, `review/Evaluation.scala:52`),
`er-candidate-recall/5` (`CandidateRecallTool.Version`, `review/CandidateRecallTool.scala:45`; P5-WO-30 all-source change, module README "Version bumps"),
`entity-work-grouped-split/6` (`review/Split.scala`, `SplitDesign.Version`; Phase 5 history: the current split is the frozen `/7`, see "Phase 5 history, not current" above), `labeling-batch/1`, `phase4-intake/2`
(`Phase4Intake.Version`, `run/Phase4Intake.scala:36`), `name-keys-cjk/1`, and the review tool `er-review-tooling/1` (artifact generation), with the label validator `review-label-validator/1` recorded separately (`review/Labels.scala` line 50, `LabelFile.ValidatorVersion`)
(`review/ReviewCli.scala:183`). The review tool version is NOT bumped for the reviewer-name change of 2026-11-07
(section 10.1). Figures from `er-resolve/3` to `er-resolve/8`, `resolution-manifest-v1`, `er-evaluation/4` and
earlier, `er-candidate-recall/4` and earlier, `phase4-intake/1`, and `entity-work-grouped-split/5` (still readable, no longer current) and `entity-work-grouped-split/4` and earlier are
marked SUPERSEDED where they are still quoted; do not use them. The run figures in sections 9 and 9b are for
`er-resolve/7` unless a sentence says `er-resolve/9`; the `er-resolve/9` replays are in section 11. No run under the
current `er-resolve/10` was replayed by `documentation-engineer` (section 6a), so no run figure in this document is an
`er-resolve/10` figure.

Evidence labels used below:

- **AGENT-RAN**: a claim of the module owner (`entity-resolution-engineer`) read from
  `modules/entity-resolution/README.md` or a repair record, not independently re-run by the orchestrator.
- **REPLAYED (documentation-engineer)**: a command re-run by `documentation-engineer` for this update
  (an orchestrator work order, referred to as P5-WO-13 in earlier drafts of this file; it is not listed in
  `docs/agent-runs/phase-05/work-orders/assignments.md`, which lists only P5-WO-00 to P5-WO-09; 2026-11-06, section 11). A replay is not an orchestrator-run check.
- **Code reading**: stated from the Scala source in the current working tree (the whole
  `modules/entity-resolution/` tree is untracked in git at the time of writing); not run.

Orchestrator-run `sbt check` evidence lives in `docs/agent-runs/phase-05/verification/` (human-owned evidence
directory; this document does not write there). This document quotes no test totals from those logs: which tree
state a given log covers must be read from the log itself, and the working tree and this file change after any
log. `documentation-engineer` did not run `sbt check` or `sbt entityResolution/test` for this update.

Update history: this file was first written under work order P5-WO-08 and refreshed after Phase 5 review rounds 1
to 4, the human decisions of 2026-11-06 (`docs/agent-runs/phase-05/run-status.md`), review rounds 7 to 9 and the
`er-resolve/6` change. The update of 2026-11-07 (P5-WO-32, `documentation-engineer`) refreshes it for `er-resolve/9`, the manifest
`resolution-manifest-v2`, the reviewer-name rule, the interim review-tool record and the evidence cap, from the code
(`resolve/Pipelines.scala`, `run/Resolver.scala`, `run/Phase4Intake.scala`, `review/Bindings.scala`,
`review/Evaluation.scala`, `review/EvaluateCli.scala`, `review/CliArgs.scala`, `review/CandidateRecallTool.scala`,
`review/ReviewCli.scala`, `review/Labels.scala`, `cluster/Clusterer.scala`, `run/Intake.scala`,
`core/ResolutionModel.scala`, `core/Violation.scala`, `core/config/*.scala`) and the module README ("Round 12
changes", "Round 15 decisions", "Reviewer name rules", "Round 15 changes"). The evaluation tooling was exercised only on
`TEST-ONLY` synthetic fixtures generated into temporary directories; it has never run on human labels. **No human
label exists, no metric exists, real-model metrics are NOT RUN, and no recall or quality claim is made.** (Phase 5
history for "no human label exists": see "Phase 5 history, not current" above. No held-out metric has been
computed (`docs/agent-runs/phase-13b/run-status.md`, "No held-out metric has been computed (H1)"), and this document
still makes no recall or quality claim.)

The update of 2026-11-15 (Phase 11 work order P11-REPAIR-DOCS-2, `documentation-engineer`) adds `er-resolve/10`,
`canonical-link-v2` and the cluster rejected-pair flag (review finding P11-R1-12; section 6a, section 9 outputs, the
canonical-link contract, section 12). Sources: the code in `modules/core` and `modules/entity-resolution`, the
module README ("Cluster rejected-pair flag"), `docs/agent-runs/phase-11/agent-reports/p11-repair-04-domain-engineer-report.md`,
`docs/agent-runs/phase-11/agent-reports/p11-repair-07-entity-resolution-engineer-report.md` and
`docs/agent-runs/phase-11/run-status.md` ("Human decisions in the repair loop"). No sbt command was run for it.

## 1. Purpose and the two separate tasks

Entity resolution decides which records refer to the same real-world entity. There are two tasks, each
with its own policy file, decisions, links and metrics
(`modules/entity-resolution/README.md`, "Resolution pipelines"; `modules/core/src/main/scala/org/scholarchain/core/ResolutionModel.scala`, `ResolutionTask`):

| Task | Question | Endpoints |
|---|---|---|
| `RESEARCHER_IDENTITY` | Are two author mentions (or researcher IDs) one person? | mention IDs (`am-v1:...`) or researcher IDs |
| `WORK` | Are two work records one work? | work IDs |

Matching code never imports the `review` package (labels, queue builder, split); `IndependenceSpec` enforces
it (`modules/entity-resolution/README.md`). The module depends on `core` only.

## 2. Exact-identifier rules and conflict semantics

Rules `id-rules/2` (bumped from `id-rules/1`; `IdRules.Version`; `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/ids/IdRules.scala`):

- Namespaces: a task compares only identifiers of its own namespace. Researcher task: ORCID,
  OpenAlex author, Semantic Scholar author. Work task: DOI, arXiv, OpenAlex work, Semantic Scholar paper,
  repository URL. A work identifier is never evidence for the researcher task (H5).
- Strength: all kinds are authoritative except `REPOSITORY_URL`, which is weak (recorded, never an
  agreement or conflict).
- Agreement: canonical sets of an authoritative kind intersect. arXiv versions of one e-print agree.
- Conflict: both records carry the kind and the canonical sets are disjoint; a record carrying two
  different values of one kind is self-inconsistent and conflicts on that kind. A conflict in any kind beats
  agreement in another. A conflict is never rejected, unresolved or merged.
- DOI (`id-rules/2`; helpers `IdRules.doiSelfInconsistent` and `IdRules.doiClash`): one record may carry one
  arXiv-preprint DOI (`10.48550/arxiv.`) plus one publisher DOI; that is legitimate (preprint and published
  version) and not self-inconsistent. Two non-preprint DOIs, or two different preprint DOIs, on one record are
  self-inconsistent. Between records: a shared DOI agrees; a preprint DOI against a publisher DOI gives no
  verdict on DOI (the pair falls to the bibliographic rules); two different publisher DOIs (for example
  proceedings and journal versions), or two different preprint DOIs, CONFLICT. **A CONFLICT on different
  publisher DOIs is an automated, conservative outcome, NOT a ground-truth NON_MATCH and not a claim of
  different works.** The evaluation counts CONFLICT as abstention/conflict, never as a predicted NON_MATCH
  (module README; tested, AGENT-RAN). The pair goes to human review. Core's `CanonicalLink` validator already
  allows one preprint DOI plus one other DOI per link; no core change was needed.
- Which kinds are actually wired depends on the input path; see section 9a. Not every rule above is
  operative for every input.
- Invalid identifiers are kept but never compared; an identifier on one side only gives no verdict.

Syntax and canonical forms per kind (`modules/core/src/main/scala/org/scholarchain/core/ExactIdentifiers.scala`):
the raw value is always preserved. DOI uses `Doi.canonical`; ORCID uses `StableIds.canonicalOrcid` (check
digit); OpenAlex IDs are `W`/`A` plus 1..15 digits (leading zeros kept); Semantic Scholar paper is 40 hex
characters, author is 1..15 digits; arXiv canonical excludes the version (`v2` is stored separately);
repository URL is non-destructive (only scheme and host lower-cased; `.git`, trailing slash and `www.` are
kept, so those variants are different canonicals; credentials in the URL are rejected). A valid identifier
proves syntax only.

## 2a. Two positions of one source record that share an identifier (`er-resolve/9`)

Human decision 1 of 2026-11-07 (FORBID; `docs/agent-runs/phase-05/human-decisions-2026-11-07.md`, item 1). Sources:
`modules/entity-resolution/README.md`, "Round 15 decisions", decision 1; `resolve/Pipelines.scala` lines 276-285 (the
`IdVerdict.AGREE if sameRecordDistinct` branch, `CONFLICT` at line 280, reason at line 283);
`cluster/Clusterer.scala` line 268 (hard cannot-link `SAME_SOURCE_RECORD_DIFFERENT_POSITIONS`); `run/Resolver.scala`
line 594 (review kind `SAME_RECORD`; line 554 before P11-REPAIR-07).

- Two distinct author positions of ONE source record are different people, even when they share an exact researcher
  identifier (ORCID, OpenAlex author id or Semantic Scholar author id). An identifier agreement between such a pair is
  a **CONFLICT for review**: path `EXACT_IDENTIFIER`, reason `SAME_RECORD_DISTINCT_POSITIONS_IDENTIFIER_AGREE`, the
  identifier-free shadow outcome `REJECTED`, and a disagreement flag. It is never ACCEPTED and never merged.
- Clustering enforces the same rule: two mentions of one source record are a hard cannot-link, so the clusterer keeps
  them apart and a merge that would join them is refused (section 6, rule (b)).
- An exact repeated copy of one author mention is a different case. It is one endpoint pair; a second pair with the
  same endpoints is refused at intake as `DUPLICATE_PAIR` (`run/Intake.scala` line 404; `run/Resolver.scala` line 217;
  line 206 before P11-REPAIR-07).
  **This is de-duplication of a repeated input line. It is NOT the identity rule**: it says nothing about whether two
  distinct positions are one person, and the identity rule above is not a dedup.
- Version: decisions from `er-resolve/9` carry `er-resolve/9` in their `ruleVersion` string (replayed 2026-11-07, see
  section 11); the module README states that a run made with `er-resolve/8` decides these pairs differently. Do not
  mix outputs of the two versions in one evaluation.
- Not measured: how many pairs in any run this rule changes. The replayed `er-resolve/9` counts equal the
  `er-resolve/7` counts (section 9); this document does not claim that no individual decision changed.

## 3. Normalisation

`norm/1` (`.../entityresolution/norm/Normalizer.scala`): two forms are kept distinct. `exactKey` is NFKC,
case-folded, whitespace-collapsed, control and format characters removed, diacritics kept. `looseKey` adds a
script-aware fold (marks removed only from Latin, Greek and Cyrillic; a fixed table for `ß æ œ ø đ ð þ ł ı`).
The loose form finds a match; the exact form says how strong it is. Over-long (names 512, titles 4096) or
ill-formed text is refused.

## 4. Features and the missing-evidence rule

`features/1` (`.../features/FeatureDefs.scala`). Every feature is emitted for every pair as `PRESENT`
(value in [0, 1]) or `MISSING` with a reason and no value. A missing feature is never 0 and never agreement.

- Researcher task: `name.similarity`, `name.exact`, `name.initials`, `author.order`, `coauthor.overlap`,
  `affiliation.compatibility`, `external.ids`, `title.similarity`, `year.distance`, `venue.similarity`,
  `citation.neighbourhood`, `source.reliability`. For example `author.order` and `coauthor.overlap` are
  MISSING for mentions of different works / the same work respectively (the shared work is not independent
  evidence, H5).
- Work task: `title.similarity`, `year.distance`, `venue.similarity`, `author.overlap`, `author.count`,
  `external.ids`, `citation.neighbourhood`, `source.reliability`.
- `citation.neighbourhood` is MISSING on the current inputs, which carry no citation data
  (`FeatureDefs.scala`). `source.reliability` is not agreement evidence; it enters only through the
  policy's `reliabilityShrink`.

## 5. Policy and thresholds (UNCALIBRATED defaults)

Policy files: `modules/entity-resolution/src/main/resources/policy/researcher-identity-policy-2.json` and
`.../work-policy-2.json` (policy versions `researcher-identity-policy/2` and `work-policy/2`, each naming `id-rules/2`; renamed from `-1`). Both state `"calibration": {"status": "UNCALIBRATED"}` and describe the values as
"INITIAL DEFAULTS chosen by hand before any human label existed ... not calibrated and not validated".

- Thresholds in both: accept 0.80, reject 0.30, neutral score 0.5. A score between is `UNRESOLVED`.
- Weights, parameters (`yearWindow`, `orderPenalty`, `nameHardRejectBelow`, `minSharedCoauthors`, ...),
  source reliabilities, bounds (`maxPairs` 100000, `maxItems` 200000, `maxPairsPerItem` 200,
  `maxClusterSize` 500) and the LLM block (`enabled: false`) are in those files.
- A policy may become `CALIBRATED` only with the labels hash, split manifest hash and partition
  `CALIBRATION` named in the file; `HELD_OUT` is never used to tune (policy `note`;
  `modules/entity-resolution/README.md`).
- The policy file version and sha256 of its bytes are written into every run manifest.

Decision paths (`ResolutionPath`): `EXACT_IDENTIFIER`, `DETERMINISTIC_BIBLIOGRAPHIC`, `PROBABILISTIC`,
`LLM_ADJUDICATED`. Deterministic rules are documented in
`.../resolve/Pipelines.scala`: researcher `RI-D1` (same record, different positions: rejected), `RI-D4`
(both DBLP with differing homonym suffixes: rejected), `RI-D3` (same DOI work, same one-based position, equal
known author count, equal surname, compatible given names: accepted), `RI-D5` (different works, equal exact
full name with a non-initial given name and enough shared coauthors: accepted), `RI-D2` (clearly different
surnames: rejected); work `WK-D1` (equal title keys, years within gap, equal first-author surname and
author count: accepted), `WK-D2` (title similarity below `titleHardRejectBelow`: rejected). A shared work or
position alone never fires an accepting rule. `RI-D2` fires only when both names are alphabetic and written in
the same single script (`ResearcherRules.sameScriptClass`: Latin with Latin, Greek with Greek, Cyrillic with
Cyrillic); it is never a cross-script rule.

`RI-D3` is retained provisionally for testing and evaluation. **Its accuracy is unestablished**: no accuracy has
been measured, no label exists, and nothing in this repository records that `RI-D3` is human-validated or
accurate. Its acceptability stays a human question (open).

### 5.1 Cross-script safety guard, introduced in `er-resolve/7`, in force in `er-resolve/9` (H3 option b)

Sources: `modules/entity-resolution/README.md`, "Round 15 changes"; `resolve/Pipelines.scala` (`ScriptGuard`,
`ResearcherRules.scriptGuard`, `ResearcherRules.StructuralRules`, `Engine`); `run/Resolver.scala` (LLM stage,
counters, persisted `knownLimits`). Claims below were read in the code; the behaviour tests are
`GuardOptionBSpec`, `HeldOutRefusalSpec` and `Round15ReviewSpec` (module owner's tests, not run by this agent). The
safety rule is not a measured one: no accuracy of the guard, of any rule or of any threshold is established.

**Scope.** The guard applies to RESEARCHER_IDENTITY pairs, in all scripts. A script difference is transliteration
or translation uncertainty, not evidence about identity: script difference alone never forces a rejection, and a
score (or a rule that rests on the shared work or position) alone never accepts a guarded pair. The scripts of a
name are the letter scripts of the NFKC-cleaned name (`ResearcherRules.letterScripts`); `Common`, `Inherited`
and `Unknown` letters are not scripts (`effectiveScripts`; for example the Katakana prolonged sound mark does not
make a Katakana name differ from another Katakana name).

**Guard classes** (`ScriptGuard`, evaluated in this order by `ResearcherRules.scriptGuard`):

| Class | Condition | Examples pinned in `GuardOptionBSpec` ("scriptGuard classifies by the sets of classifiable letter scripts") |
|---|---|---|
| `UNKNOWN_SCRIPT` | at least one name has no classifiable letter script (digits, symbols, emoji, only Common or Inherited letters) | `12345` vs `Alice Smith`; `Alice Smith` vs `★☆`; `ー` vs `山田 太郎` |
| `DIFFERENT_SCRIPT_SETS` | the sets of classifiable letter scripts of the two names differ | `Alice Smith` vs `山田 太郎`; Latin vs Cyrillic; Han vs Hiragana (`山田 太郎` vs `やまだ たろう`); Han vs Hangul; `山田 Taro` vs `鈴木 次郎`; `Wei Wang 王伟` vs `Wei Wang`; Greek-letter-lookalike vs Latin |
| `MIXED_ALPHABETIC_SCRIPT` | both names are alphabetic (Latin, Greek or Cyrillic class), the two script sets are equal and hold more than one script (homoglyph risk; kept from `er-resolve/3`) | `Аlice Smith` (Cyrillic A) vs itself |
| not guarded | the script sets are equal and the mixed-alphabetic condition does not hold | Latin vs Latin; Han vs Han; `Wei Wang 王伟` vs `Li Si 李四` (Han+Latin vs Han+Latin) |

Kanji plus kana against a Han-only name has the script sets `{Han, Hiragana}` and `{Han}`, so it is
`DIFFERENT_SCRIPT_SETS` by code reading (no test among those read pins this exact pair; the table above pins Han vs
Hiragana). **Han vs Han and other same-set pairs are not guarded: they are scored and may still be REJECTED by
score.**

**Qualifying identifiers (exact list).** Only an AGREEMENT of one of the exact researcher identifiers that `IdRules`
already compares decides a guarded pair: (1) a checksum-valid ORCID (an ORCID that fails its checksum is an invalid
identifier and is never compared), (2) an OpenAlex author id, (3) a Semantic Scholar author id, with no
authoritative identifier conflict. Nothing was added to the identifier rules (`id-rules/2` is unchanged). A work
identifier (DOI, arXiv, OpenAlex work id, ...) is never researcher evidence; a shared work DOI plus an equal author
position is not researcher identity.

**Outcome table** (RESEARCHER_IDENTITY; `Engine.resolve`, `ResearcherRules`):

| Pair | Decision |
|---|---|
| authoritative identifier CONFLICT (for example two different valid ORCIDs), any script | `CONFLICT` on `EXACT_IDENTIFIER`; precedence over everything |
| exact researcher identifier AGREE, guarded or not | `ACCEPTED` on `EXACT_IDENTIFIER` (the only way a guarded pair is accepted) |
| guarded, `RI-D1` (distinct positions of one source record) or `RI-D4` (different DBLP homonym suffixes) | `REJECTED` on `DETERMINISTIC_BIBLIOGRAPHIC` (structural rules, not held; see below) |
| guarded, `RI-D3` or `RI-D5` fires | `UNRESOLVED`, rule `RI-GUARD-CROSS-SCRIPT`, the withheld rule recorded as `guard.withheld=ACCEPTED(RI-D3)` (or `RI-D5`) |
| guarded, no rule, score at or above accept or at or below reject | `UNRESOLVED` on `DETERMINISTIC_BIBLIOGRAPHIC` (`RI-GUARD-CROSS-SCRIPT`), withheld outcome `guard.withheld=<OUTCOME>(score)` and in the shadow outcome |
| guarded, no rule, score strictly inside the band | `UNRESOLVED` on `PROBABILISTIC` (reason `SCORE_IN_UNRESOLVED_BAND`), counted by `crossScriptInBand` |
| not guarded | scored; rules and LLM stage as for any pair |

Guarded decisions are recorded on the deterministic path because the core contract requires a PROBABILISTIC
UNRESOLVED score to lie strictly inside the band (comment in `Pipelines.scala`). `RI-D2` cannot fire on a guarded
pair: it needs equal single-script sets, which is the not-guarded case (code reading).

**`RI-D1` and `RI-D4` still REJECT guarded pairs.** They are kept in one constant, `ResearcherRules.StructuralRules
= Set("RI-D1", "RI-D4")`, because they do not rest on names (the code comment: a structural rejection of distinct
positions of one author list, or a DBLP curation claim). Whether that exception should stand is **awaiting a human
decision**; the status is recorded in `modules/entity-resolution/README.md` (the guard table row: "OPEN for a human
decision") and in the code comment on `ResearcherRules.StructuralRules` in `resolve/Pipelines.scala` ("OPEN for a
human decision; this set is the current behaviour, not a ruling"). `RI-D1` also feeds the hard cannot-link in clustering (section 6).

**Decision record.** A held decision carries `rulesFired` = `RI-GUARD-CROSS-SCRIPT`, `guard.class=<class>`,
`guard.withheld=<OUTCOME>(<rule or score>)` (plus the common `policy.sha256=...` and feature-version entries) and
`reasonCodes` = `RULE_RI-GUARD-CROSS-SCRIPT`, `CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE`, `GUARD_<class>`
(`Engine.guardedDecision`). The identifier-free audit (shadow) outcome applies the same guard, so a held pair has
shadow `UNRESOLVED` and an identifier-decided cross-script pair raises no `EVIDENCE_DISAGREEMENT` from the guard.

**LLM stage.** A guarded UNRESOLVED decision and an in-band cross-script UNRESOLVED decision are never offered to
an adjudicator, whatever the adjudicator and with `--llm-policy-override`: `adjudication/adjudications.jsonl` gets a
`SKIPPED` record with code `CROSS_SCRIPT_GUARD_NO_LLM` and no adjudicator call is made (`run/Resolver.scala`). A model
verdict is not independent evidence for such a pair and cannot turn it into ACCEPTED or REJECTED. The adjudicator
only ever sees `UNRESOLVED` decisions, so an identifier-decided pair is not asked either. Only deterministic test
doubles exist; real-model behaviour is NOT RUN.

**WORK task: not script-guarded (a limit).** The guard applies to the names of RESEARCHER_IDENTITY mentions only.
Work titles and author lists are compared by `title.similarity`, `author.overlap` and the WORK rules (`WK-D1`,
`WK-D2`) whatever their script, and a work pair is decided by work identifiers, those rules and the score. This is a
limit, not a finding that cross-script work titles are safe; no work-title script guard exists
(`GuardOptionBSpec`, "WORK task: the name guard does not apply").

**Manifest and counters.** Per-task counters in `manifest.json`: `crossScriptGuarded` (guarded decisions held on the
deterministic path, withheld ACCEPT or REJECT), `crossScriptGuardWithheldAccept` (guarded decisions whose withheld
outcome was ACCEPTED, by score or by RI-D3/RI-D5), `crossScriptInBand`, `crossScriptGuardSkippedLlm`,
`crossScriptInBandSkippedLlm`. The persisted `knownLimits` entry states the scope, the qualifying identifiers, the
RI-D1/RI-D4 exception and that no accuracy is established; it no longer says "pending human confirmation H3".

**What `er-resolve/7` replaced (SUPERSEDED, history).** `er-resolve/3`: `RI-D2` restricted to same-single-script
alphabetic pairs, would-be probabilistic rejects of Latin/Greek/Cyrillic cross-script pairs held. `er-resolve/4`:
the hold extended to every script (script sets of the raw name). `er-resolve/5`: guarded pairs skip the LLM stage,
the audit shadow applies the guard, script sets on the cleaned name, initials counted by code point, counters
`crossScriptGuarded` and `crossScriptGuardSkippedLlm`. `er-resolve/6`: in-band cross-script pairs skip the LLM stage
too, counters `crossScriptInBand` and `crossScriptInBandSkippedLlm`, `policies.<TASK>.calibration` in the manifest.
Through `er-resolve/6` the guard covered only the reject and in-band cases, so a cross-script pair scoring at or above
accept could still be ACCEPTED by score and `RI-D3`/`RI-D5` could accept a pair across scripts; `er-resolve/7` closes
both and adds `UNKNOWN_SCRIPT` and the Common/Inherited rule. These statements are summarised from the module README
and the previous text of this document; the versions are not re-run.

Determinism: scores are rounded to 6 decimals, pair order is canonical, ties follow a fixed rule order
(`modules/entity-resolution/README.md`).

These rules are hand-written and not validated against labels
(`docs/agent-runs/phase-05/agent-reports/entity-resolution-engineer-wo03-report.md`;
`modules/entity-resolution/README.md`, "Review decisions of 2026-11-06 (part A)").

## 6. Clustering safety, hard cannot-link and canonical ID stability (`er-resolve/9`)

Source for this section: `modules/entity-resolution/README.md`, "Clustering rules (`er-resolve/2`)" (the module
README records these rules as unchanged in `er-resolve/3` to `er-resolve/7`; the `er-resolve/8` and `/9` changes are
pair-level, see sections 2a, 5.1 and 9, and the clusterer was not re-read against them here), "Canonical ID stability
policy", "Review decisions of 2026-11-06"; repair report F2, F3, F9, F10, F11.

Resolver code version is `er-resolve/10` (`run/Resolver.scala`, `CodeVersion`, line 109; version history in the module
README). `er-resolve/10` was bumped from `er-resolve/9` in Phase 11 for the cluster rejected-pair flag (section 6a):
the clusterer and every decision outcome are unchanged, but the link bytes and the manifest counters differ, so the
run ID and `ruleVersion` differ (`run/Resolver.scala` lines 102-108; the change does not touch `cluster/Clusterer.scala`,
P11-REPAIR-07 report). The rules in this section therefore apply unchanged under `er-resolve/10`. `er-resolve/9` was bumped from `er-resolve/8` for the same-record identifier rule (section 2a): the module
README states that a run made with `er-resolve/8` decides those pairs differently. `er-resolve/8` was bumped from
`er-resolve/7` for the `GUARD_<class>` reason code on held in-band cross-script decisions (round 12, module README
"Round 12 changes"). `er-resolve/7` was bumped from `er-resolve/6` because persisted bytes and guard behaviour changed (section 5.1);
earlier bumps: `er-resolve/6` (in-band cross-script counters, `policies.<TASK>.calibration`), `er-resolve/5`
(guarded-pair LLM skip, audit shadow), `er-resolve/4` (all-scripts guard), `er-resolve/3` (`id-rules/2` DOI handling,
RI-D2 script restriction), `er-resolve/2`. Run IDs differ between all of these versions.
Accepted pairs are merged in the order (priority, score descending, ids ascending): priority 0 exact
identifier, 1 rules and scores, 2 LLM-accepted (lowest, so a model verdict never pre-empts an identifier or a
rule). A merge is refused when:

- (a) the clusters carry incompatible authoritative IDs: the pair is re-issued as `CONFLICT`
  (`CHAIN_AUTHORITATIVE_CONFLICT`), keeps its originating decision path (also recorded in
  `chain-conflict.from=`), and the clusters stay separate;
- (b) a hard cannot-link would end up in one cluster, directly or transitively: two mentions of the same
  source record (different positions of one author list), or a pair REJECTED by `RI-D1`, `RI-D2` or `RI-D4`.
  Counter `clusterMergesRefusedCannotLink`, review reasons `CLUSTER_CANNOT_LINK` plus
  `CLUSTER_CANNOT_LINK:<kind>` where kind is `RI-D1`, `RI-D2`, `RI-D4` or `SAME_RECORD` (round 3, R3-4); the
  pair stays ACCEPTED pairwise and the clusters stay apart;
- (c) the cluster would exceed `maxClusterSize` (`CLUSTER_SIZE_LIMIT`).

Preprint-DOI cluster rule (`id-rules/2`): one preprint DOI (`10.48550/arxiv.`) and one publisher DOI may share a
cluster (as in `IdRules` and the core link validator); a second publisher DOI, or a second different preprint
DOI, is a conflict. One helper (`IdRules.doiSelfInconsistent` / `doiClash`) serves the pair rules, the
self-consistency check and the clusterer, so a pair accepted pairwise is not later refused as a chain conflict
for the same reason. A link may carry at most one distinct canonical value per authoritative kind unless it is
`CONFLICTED`, with the DOI exception of one preprint plus one other DOI (`ResolutionModel.scala`,
`CanonicalLink`).

Effect of the cannot-link on the committed queue (history, round 2, AGENT-RAN): 1 RI-D3 ACCEPTED edge (Crossref
`10.1145/996566.996691#1` with DBLP `conf/dac/KravetsK04#1`) was refused as a cluster join because of an RI-D2
Latin/Cyrillic reject. Since `er-resolve/3` RI-D2 no longer rejects cross-script pairs (section 5), so that
refusal no longer arises from script difference alone (module README, "Review decisions of 2026-11-06"; test
in `ResolverRepairSpec`, AGENT-RAN).

Canonical ID uniqueness invariant (round-2 finding N1, `modules/entity-resolution/README.md`, "Canonical ID
stability policy"): one canonical ID maps to exactly one cluster. Two clusters kept apart by a cannot-link or
size refusal that share one external identifier (ORCID, DOI, OpenAlex work id, ...) would otherwise both get
`orcid:X`. The fallback: each such cluster WITHHOLDS the shared external-ID basis and uses the cluster-unique
smallest-member-ID basis instead (counter `canonicalBasisWithheldCollision`, 1 per affected cluster, per task).
The invariant is asserted at run time (the run returns an error if it is violated) and is written to the run
manifest as `canonicalIdUniqueness`. Consequence: a withheld-basis canonical ID is run-scoped (see below). A collision therefore makes even the
ORCID- or DOI-bearing cluster lose its external-ID canonical id too: both colliding clusters get a run-scoped
smallest-member-ID canonical id (round-3 reviewer note on N1, `reviews/review-round-3.md`).

Canonical ID stability policy: a canonical ID rests on a single external identifier when the cluster has one
(researcher: ORCID, OpenAlex or Semantic Scholar author id; work: DOI or OpenAlex work id) and is then stable
under added members. Otherwise it is derived from the smallest member ID and is RUN-SCOPED: it changes when a
lower-sorting member joins, and every `cl-v1` link ID of the cluster changes with it. Do not treat such IDs as
stable across runs; persist member IDs (mention and source-record work IDs) instead. The link provenance
counter `canonicalBasisExternalId` (1/0) and the manifest key `canonicalIdPolicy` say which applies.

## 6a. Cluster rejected-pair flag (`er-resolve/10`, Phase 11)

Sources: review finding P11-R1-12 (MINOR, `docs/agent-runs/phase-11/reviews/round-01-p11-wo-03-code-reviewer.md`);
the human decision in `docs/agent-runs/phase-11/run-status.md`, "Human decisions in the repair loop"; the reports
`docs/agent-runs/phase-11/agent-reports/p11-repair-04-domain-engineer-report.md` (core contract, PART 2) and
`docs/agent-runs/phase-11/agent-reports/p11-repair-07-entity-resolution-engineer-report.md` (resolver); the module
README, "Cluster rejected-pair flag"; and the code cited below (code reading, working tree of 2026-11-15, not run by
`documentation-engineer`).

**Finding.** A cluster is formed transitively through ACCEPTED decisions. The reviewer's input: A~B ACCEPTED, B~C
ACCEPTED, A~C REJECTED, all by score. Under `er-resolve/9` A and C ended in one cluster, every member got
`LinkStatus.LINKED`, and the link records carried no uncertainty; only the review queue signalled it (P11-R1-12).

**Human decision.** For P11-R1-12 the human selected "Flag it (Recommended)": entity-resolution-engineer marks the
links of a cluster that contains a score-rejected pair as uncertain, without changing clustering; domain-engineer
adds the core field first (`run-status.md`, "Human decisions in the repair loop", recorded there under 2026-11-16).

**Core contract, `canonical-link-v2` (P11-REPAIR-04, domain-engineer).** `CanonicalLink` gains a last parameter
`uncertainty: Vector[LinkUncertainty] = Vector.empty` (`core/ResolutionModel.scala` line 467), with
`LinkUncertainty(reason, decisionIds)` (line 90) and the single reason `LinkUncertaintyReason.CLUSTER_CONTAINS_REJECTED_PAIR`
(lines 67-76). The schema version is `canonical-link-v2`; `canonical-link-v1` stays readable
(`core/SchemaVersions.scala` lines 67-73, re-read 2026-11-16, an "additive, read-compatible bump"). The contract rules are in the
canonical-link contract below (section 9).

**What the resolver does (`er-resolve/10`, P11-REPAIR-07).** `Resolver.rejectedInCluster` (`run/Resolver.scala` lines
418-432) collects, per cluster, the REJECTED decisions whose two endpoints are in that cluster (distinct, ascending).
Every LINKED link of such a cluster carries one entry `LinkUncertainty(CLUSTER_CONTAINS_REJECTED_PAIR, <those
decision IDs>)`, the same entry on every link of the cluster, and those IDs are removed from the link's `decisionIds`
(lines 668-703). The member's other decisions stay in `decisionIds`, including REJECTED decisions with a member
outside the cluster. SINGLETON, UNRESOLVED and CONFLICTED links are never flagged (lines 685-687). The run fails if the
number of flagged links differs from the number of members of flagged clusters (lines 732-736).

**Clustering is unchanged.** The clusterer does not split the cluster and no decision outcome changes; the pair stays a
`CLUSTER_NEGATIVE_EDGE` review item, as before (`run/Resolver.scala` lines 625-628; P11-REPAIR-07 report AFTER).

**Which decision paths can produce the flag** (P11-REPAIR-07 report "DECISION PATHS"; `run/Resolver.scala` lines
403-417; module README, "Cluster rejected-pair flag"):

| Path | Flag possible? | Why | Evidence |
|---|---|---|---|
| `RI-D1`, `RI-D2`, `RI-D4` (hard rules) | No | They are cannot-links (`HardRejectRules`, `run/Resolver.scala` line 403; `RI-D1` is also a same-record refusal), so their pair never shares a cluster (section 6 (b)) | `RI-D2` case tested ("a hard-rule rejection (RI-D2) is a cannot-link") |
| `EXACT_IDENTIFIER` | No | It never rejects; an identifier disagreement is `CONFLICT` | code reading |
| Guarded cross-script pair | No | It is UNRESOLVED, not REJECTED (section 5.1) | code reading |
| PROBABILISTIC rejection, either task | Yes | score at or below the reject threshold | tested |
| `LLM_ADJUDICATED` rejection (verdict REJECT), either task | Yes | a model verdict is not a cannot-link | code reading only (report RISKS) |
| WORK `WK-D2` (unrelated titles, `DETERMINISTIC_BIBLIOGRAPHIC` path) | Yes | `WK-D2` is not in `HardRejectRules` | tested ("WORK: a WK-D2 rejection (not a cannot-link) inside a cluster is flagged too") |

**WK-D2 correction.** The finding and the human's wording speak of a score-rejected pair. Not every in-cluster
rejection is a score rejection: a WORK `WK-D2` rejection is a deterministic rule rejection and is flagged too, because
the code flags every REJECTED decision inside a cluster, whatever its path (P11-REPAIR-07 report "Correction to the
work order's premise"). Whether `WK-D2` should become a WORK cannot-link is left to the human (report MANUAL ACTION
REQUIRED). The module owner also states that a triangle whose three decisions are all PROBABILISTIC is not expected
under the current hand-set weights (an accept needs a feature mean of about 0.92 or more, a reject about 0.22 or less);
this is the owner's reasoning, not a measurement. The tested researcher case is A~B by ORCID, B~C PROBABILISTIC
ACCEPTED, A~C PROBABILISTIC REJECTED.

**Counters and manifest block.** Per task, in `TaskCounters` (`run/Resolver.scala` lines 44-46) and in the manifest
`counters` (lines 914-916): `clustersWithRejectedPair`, `linksFlaggedRejectedPair` (equal to the members of those
clusters) and `rejectedDecisionsInCluster`. The manifest block `linkUncertainty` (lines 1065-1075) holds `reason`,
`linkSchema` (`SchemaVersions.CanonicalLink.current`, so `canonical-link-v2`), `definition` and `counters`.

**Tests and run evidence (AGENT-RAN; the orchestrator read the logs).** `ClusterRejectedPairFlagSpec`
(`modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/ClusterRejectedPairFlagSpec.scala`,
10 tests; the report says 9, the file and the gate log say 10): before the fix "Failed: Total 54, Failed 9, Errors 0,
Passed 45" (`docs/agent-runs/phase-11/verification/p11-repair-07/before.log` line 140); in the repair gate the spec
ran 10 with 0 failed (`gate.log` line 365), entityResolution "Passed: Total 692, Failed 0, Errors 0, Passed 691,
Skipped 1" (line 1088), sparkAnalytics 88/0 (line 1131), the adversarial subset "Passed: Total 717, Failed 0" (line
1218) and `GATE_EXIT=0` (line 1220). Core contract tests: `CanonicalLinkUncertaintySpec` 11 tests, 0 failed
(`docs/agent-runs/phase-11/verification/p11-repair-04/gate.log` line 8). `documentation-engineer` ran no sbt command
for this section.

**Phase 5 item U2.** The Phase 5 draft `docs/agent-runs/phase-05/drafts/human-actions/PREPARED-unresolved-decisions.md`
(U2, "Bridge-cluster characterization") recommended "flag the cluster for review, rather than changing the
clustering"; it was left open at the Phase 5 gate (`run-status.md`, P11-R1-12 decision). The human's Phase 11
decision implements that recommendation for clusters that contain a REJECTED pair. Limit: U2's quoted state has an
A-C edge that is "guarded UNRESOLVED", not REJECTED, and the flag counts REJECTED decisions only
(`rejectedInCluster`, `run/Resolver.scala` line 423), so a cluster whose only in-cluster negative edge is UNRESOLVED
carries no uncertainty entry. Whether U2 is closed is for the human (P11-REPAIR-07 report, MANUAL ACTION REQUIRED).

**Not done (recorded; historical for the downstream part).** At the time of P11-REPAIR-07 this section said:
"Nothing downstream reads `uncertainty` yet: Spark treats LINKED as certain, and rag and services do not surface it"
(sources: P11-REPAIR-04 report "FOR SPARK-ENGINEER"; P11-REPAIR-07 report RISKS). The Spark side was routed as P11-REPAIR-09 (`run-status.md`). That
statement no longer holds for analytics and rag; see "Carried downstream" below. Older reader binaries refuse v2 records (unknown keys are refused),
so writer and reader must be deployed together (P11-REPAIR-04 report RISKS). Run IDs change for every input
resolved under `er-resolve/9`; stored `er-resolve/9`, `canonical-link-v1` fixtures stay readable but are historical
(P11-REPAIR-07 report RISKS). The `code-reviewer` re-review of P11-R1-12 is the next gate; no review verdict on this
change is recorded here. (Update, P11-REPAIR-DOCS-5, docs review P11-D1-06: that re-review is done. Code review
round 2 lists R1-12 as "CLOSED ("Flag it", "Carry it through", "Abstain")" with verdict APPROVE with conditions;
its one new spark item, P11-R2-06 (`researcher-profile/1` now renders a flagged-merge clause and stays at version
1), is a decision for the human ([round 2 review](agent-runs/phase-11/reviews/round-02-p11-wo-03-code-reviewer.md),
closure table row R1-12 and finding P11-R2-06).)

**Carried downstream (Phase 11, after P11-REPAIR-09; added 2026-11-16 under P11-REPAIR-DOCS-3).** P11-REPAIR-09
reported that Spark ignores the flag. The human then answered "Carry it through (Recommended)": domain-engineer adds
a field to the analytics resolution contract, and spark-engineer sets it so that flagged merges count as uncertain in
researcher-resolution and researcher-uncertainty (`docs/agent-runs/phase-11/run-status.md`). Since then:

- **Analytics** (P11-REPAIR-10, domain-engineer; P11-REPAIR-12, spark-engineer).
  - `researcher-resolution-v2` adds `rejectedPairDecisionIds`. A LINKED node whose links carry
    `CLUSTER_CONTAINS_REJECTED_PAIR` lists the REJECTED decision IDs there and is `isUncertain`. It keeps the status
    `LINKED` and is not split.
  - `researcher-uncertainty-v2` adds three flagged-merge fields and counts flagged coauthors in its shares.
  - Disclosure 3, the known-limitation advice and `researcher-profile/1` name flagged merges.
  - Details: `docs/graph-analytics.md`, section 16.
  - Still open: the Neptune researcher node has no flag column, and a flagged WORK link is still merged like any
    LINKED WORK link (`docs/agent-runs/phase-11/agent-reports/p11-repair-12-spark-engineer-report.md`, RISKS;
    `modules/spark/README.md`, "Flagged links").
- **Storage** (P11-REPAIR-11). The loader accepts both versions of both contracts and stores each line verbatim, so
  the v2 fields reach the DynamoDB items (`docs/storage.md`, section 6.2).
- **rag** (P11-REPAIR-13). A flagged merge is an uncertain identity: status factor 0.5.
  - A question that names a flagged merge abstains with the candidates, the reason and the rejected decision IDs,
    by the human's "Abstain (Recommended)".
  - A flagged merge listed in an answer is marked "(identity unresolved)".
  - Evidence facts carry it as `MergeUncertainty` (`rag-evidence-fact-v4`).
  - Details: `docs/runtime-agents.md`, section 0.
- **Services.** Not described here. service-engineer's P11-REPAIR-14 regenerated the services golden examples
  that pin rag outputs (three contract files changed, the other 10 byte-identical;
  `docs/agent-runs/phase-11/agent-reports/p11-repair-14-service-engineer-report.md`, GOLDEN-EXAMPLE DIFF), after
  rag-engineer's P11-REPAIR-13 had routed that work
  (`docs/agent-runs/phase-11/agent-reports/p11-repair-13-rag-engineer-report.md`, BLOCKED-ON OWNER). Details:
  `docs/rest-api.md`, section 17 (corrected in P11-REPAIR-DOCS-5, docs review P11-D1-04).
- **Input versions.** None of the recorded runs used `canonical-link-v2` input. The Phase 11 Spark sample run read
  `canonical-link-v1` links (nothing flagged; 15 LINKED positions not assessed), so a flagged merge downstream is
  shown on test fixtures only (P11-REPAIR-12 report, VALIDATION RESULTS).

## 7. H2: CJK name blocking keys and their limits

Key policy `name-keys-cjk/1`. The pure reference is `.../blocking/CjkNameKeys.scala`; the Hadoop blocking job
carries a copy with no code dependency (`modules/hadoop/README.md`, "CJK name keys (H2, `name-keys-cjk/1`)").
For a raw name with a CJK code point: NFKC, keep CJK letters only, n = code points kept.

| blockType | key | when |
|---|---|---|
| `NAME_CJK_WHOLE` | whole kept string | 1 <= n <= 16 |
| `NAME_CJK_PREFIX2` | first 2 code points | n >= 3 |
| `NAME_CJK_SUFFIX2` | last 2 code points | n >= 3 |
| `NAME_CJK_FIRST1_LEN` | `<first>:<n>` | n >= 2, coarse |

At most 4 keys per name, each at most 64 UTF-16 units. A coarse block of more than 200 members is dropped
(counter `NAME_CJK_COARSE_BLOCKS_DROPPED`, a `COARSE_BLOCK_DROPPED` row in `block-overflow`); the same names
remain in the other blocks. Limits stated in `modules/hadoop/README.md`: simplified and traditional forms,
romanised and kana spellings are different keys; names above 16 code points get no key; **recall on real data
is unmeasured, and the committed samples contain no CJK author names** (the review-queue manifest also
reports `mentionsWithCjkName: 0` and `CJK: 0` pairs, `modules/entity-resolution/review-queue/review-queue-manifest.json`).
Recall hooks exist (`eval/CandidateRecall`, `eval/ClassificationRecall` in `.../eval/Eval.scala`; the
`candidate-recall` command can read a real Phase 4 `match-candidates` export) but have not been run on labels
or real data.

Parity status: the Hadoop and entity-resolution copies of the key policy are tied only by the golden vectors
`modules/entity-resolution/golden/cjk-name-keys-golden-1.jsonl` (27 vectors; drift-checked by this module's
tests). The Hadoop-side test `modules/hadoop/src/test/scala/org/scholarchain/hadoop/CjkGoldenParitySpec.scala`
(28 tests, added by `hadoop-engineer`) loads the same file; all 27 vectors match Hadoop's `CjkNameKeys`
(per the module README and `modules/hadoop/README.md`, AGENT-RAN; not replayed by `documentation-engineer`). Parity covers these
vectors only; CJK recall on real data is NOT RUN. The Phase 4 rule version was bumped `hadoop-blocking/1` ->
`hadoop-blocking/2` on 2026-11-06 (human decision 3, closing review finding F7), so every Phase 4 run id
changes (section 9b; `modules/hadoop/README.md`, "Rule version `hadoop-blocking/2`").

## 8. Bounded LLM adjudication (test doubles only)

Interface plus strict JSON schema (`adjudication-prompt/1`, `adjudication-response/1`), applied only to the
`UNRESOLVED` band, **off by default** (`"llm": {"enabled": false}` in both policies). It may accept, reject or
abstain; IDs and evidence must be the candidate's; size, call and time bounds apply (`maxCalls` 100,
`maxFieldChars` 200, `maxPromptChars` 6000, `timeoutMillis` 10000); malformed or unavailable output leaves
the pair `UNRESOLVED`; an authoritative conflict is never sent. Cache key = canonical input hash plus prompt,
model and policy version; failures are not cached. Only deterministic local doubles ship
(`--adjudicator none|double:abstain|double:threshold`). Doubles do not demonstrate model accuracy.
Policy flag behavior: the `llm` block is honored. `maxCalls`, `maxFieldChars`, `maxPromptChars` and
`timeoutMillis` bound the adjudicator (the stricter of the two task policies applies) and are recorded per task
in the manifest. With the shipped `enabled=false`, `--adjudicator` is a usage error (exit 2) unless
`--llm-policy-override` is given, which the manifest records (`llm.policyOverride`). No adjudicator runs by
default. LLM-accepted edges merge last (priority 2). A cross-script pair held by the guard, or inside the band, is
never offered to an adjudicator, and a model verdict is never independent evidence for it (section 5.1).
**Real-model metrics: NOT RUN.** (`modules/entity-resolution/README.md`, "LLM adjudication".)
Phase 13b: a real model is reachable only through the firewalled services batch job, and the CLI accepts test
doubles only (section 14); still no real-model metric and no live call.

## 9. Outputs, conventions, counters, invariants

Run directory `modules/entity-resolution/resolution-output/run-<runId>/` by default
(`modules/entity-resolution/README.md`):

| Path | Content |
|---|---|
| `decisions/task=T/outcome=O/decisions.jsonl` | core `resolution-decision-v1`, sorted by (leftId, rightId); all 8 task/outcome files always exist |
| `links/task=T/canonical-links.jsonl` | core `canonical-link-v2` (written since `er-resolve/10`; `canonical-link-v1` files stay readable), one per endpoint; a LINKED link may carry `uncertainty` `CLUSTER_CONTAINS_REJECTED_PAIR` (section 6a) |
| `review/resolution-review-queue.jsonl` | `resolution-review-v1` items (unresolved, conflicts, chain conflicts, evidence disagreements, LLM-decided, size-refused); label fields empty |
| `invalid/invalid-input.jsonl`, `overflow/overflow-input.jsonl`, `adjudication/adjudications.jsonl` | non-decided input lines with reason codes; LLM calls |
| `manifest.json` | versions, policy hashes, input sha256, counters, invariants, output sha256, known limits; since `er-resolve/10` the `linkUncertainty` block and three flag counters per task (section 6a) |

Decision fields are defined by `ResolutionDecision` in `ResolutionModel.scala` (`decisionId`, `task`,
`leftId < rightId`, `path`, `outcome`, `score`, `thresholds`, `evidence`, `rulesFired`, `reasonCodes`,
`policyVersion`, `featureVersion`, `modelVersion`/`promptVersion` for LLM only, `decidedAt`, `runId`,
`provenance`). Validator invariants: accepted, rejected and conflict decisions need at least one `PRESENT`
evidence entry; a probabilistic outcome must fit the band its score implies (conflict allowed at any score);
evidence feature names are distinct. A conflict is a distinct outcome, never overridden by a score.

Run invariant, per task, asserted at run time and in tests:
`input = accepted + rejected + unresolved + conflict + overflow + invalid`.

Exit codes: 0 ok, 1 processing error, 2 usage error. Replay is idempotent: the same input and configuration
give the same run directory and byte-identical files; an existing run directory with different content is
never overwritten.

**`er-resolve/9` (REPLAYED by `documentation-engineer`, 2026-11-07; the current code until Phase 11, SUPERSEDED as the
current version by `er-resolve/10`, section 6a).** No `er-resolve/10` run of this queue is recorded: the module owner
states that clustering and every decision outcome are unchanged by `er-resolve/10` (AGENT-RAN, P11-REPAIR-07 report),
but the run id, link bytes and manifest hash differ and were not replayed. `ResolveCli --out-dir <scratch>`
run twice into two fresh scratchpad directories, exit 0 each, `diff -r` of the two output directories identical (15
files each). Run `run-d5b096f6e1416874d9a46f7484cbf73f`, manifest
`sha256:fa6bcd870218f22d72638c65fb36d6cda377911613e69acc97742e69f4a282fb`, `manifestSchemaVersion`
`resolution-manifest-v2`. Counts, quoted as run counts and **not** as correctness: researcher 457 = accepted 369 +
rejected 8 + unresolved 76 + conflict 4; work 111 = accepted 104 + conflict 7; reviewItems 94; `invalid=0` and
`overflow=0` for both tasks. These equal the `er-resolve/7` counts below; the run id and manifest hash differ because
both depend on the code version.

Observed counters on the 568-pair queue, quoted as run counts and **not** as correctness. The paragraphs below
describe the `er-resolve/7` run (`run-75d4f9e2896b1b91f330b5a56f6d3804`, manifest
`sha256:c21772155fad01fb8e8fc1eaebc33581061e771cf7c02e9d2ab70ea0d6e2bbf4`): researcher 457 = accepted 369 +
rejected 8 + unresolved 76 + conflict 4; work 111 = accepted 104 + conflict 7; reviewItems 94. The entity-resolution
engineer's claim for this run id and manifest hash is AGENT-RAN (the orchestrator work order named in the Update history; module README, "Round 15
changes"); **REPLAYED (documentation-engineer, 2026-11-06)**: `ResolveCli --out-dir <scratch>` run twice into two
fresh scratchpad directories, exit 0 each, same run id and manifest hash as above, `diff -r` of the two output
directories identical (section 11). Not yet independently re-run by the orchestrator. Manifest counters in that run
(read from `manifest.json`): `crossScriptGuarded` 0, `crossScriptGuardSkippedLlm` 0, `crossScriptGuardWithheldAccept`
0 for both tasks; `crossScriptInBand` 1 for `RESEARCHER_IDENTITY` and 0 for `WORK`; `crossScriptInBandSkippedLlm` 0
for both (no adjudicator runs by default). So the committed queue holds exactly one in-band cross-script pair and zero
guarded decisions; that pair stays `UNRESOLVED` and its truth is unknown. Counting the replayed decision files (a
documentation-engineer tally, not a measure of correctness): of the 369 researcher accepts, 286 carry rule `RI-D3`,
12 carry `RI-D5`, and 71 are `EXACT_IDENTIFIER` agreements (69 ORCID, 1 OpenAlex author id, 1 both). The earlier
"298 deterministic accepts" figure equals 286 + 12 and is a path count; it is not an accuracy figure.

SUPERSEDED as the current version: `er-resolve/7` `run-75d4f9e2896b1b91f330b5a56f6d3804` (manifest
`sha256:c21772155fad01fb8e8fc1eaebc33581061e771cf7c02e9d2ab70ea0d6e2bbf4`, the run described above) and `er-resolve/8`
`run-6e6708078a0b7994feb76c7e05c666c1` (manifest `sha256:d6ac0f19bd632d41b4b400af8f0246071fa186925c37f85c584b517093542d96`;
module README, "Round 12 changes", AGENT-RAN, counts stated there as unchanged from `er-resolve/7`). Also SUPERSEDED,
the earlier runs: `er-resolve/6` `run-d6c20e8fc15fd6643b130a7d6dfc146f` (manifest
`sha256:df18d1585b95d1f593c18c47f125cac7b6a17b4e7b4ee4b27709572b839039f3`), `er-resolve/5`
`run-89ca96992481b63b08d29e209feb4112`, `er-resolve/4` `run-2acd2a379dc58250e2380a4400350489` and `er-resolve/3`
`run-37825dcbe2a20812dada7c7b9667beaf` (the run id changes with each version bump). Before the 2026-11-06
human-decision changes (`er-resolve/2`, `run-0f0da7774a5faee9d2f99aa67207c910`, module README/repair record):
researcher accepted 369 / rejected 9 / unresolved 75 / conflict 4, 95 review items; the one pair that moved from
REJECTED to UNRESOLVED is the cross-script (Latin vs Cyrillic) pair formerly rejected by RI-D2. None of
this is validated against labels. These figures describe the sample inputs only. The unchanged counts across the
version bumps mean only that the committed queue holds no pair that the newer guard classes would change.

### 9a. The real input boundary

Two input paths exist (`modules/entity-resolution/README.md`, "Run it" and "Phase 4 intake"):

1. Default: the module's own `review-queue-v1` JSON lines (`modules/entity-resolution/review-queue/review-queue.jsonl`),
   read for source facts only (categories, features, evidence text, labels and suggestions are never read).
   Its sides carry DOI, ORCID, OpenAlex author id and the record's own OpenAlex work id; no arXiv, repository
   or Semantic Scholar fields. Pair generation rule R1 mirrors `RI-D3`, so a measurement on queue pairs says
   nothing about pair-generation recall (review finding F4).
2. Phase 4 intake (`phase4-intake/2`, `--phase4-works`, `--phase4-match-candidates`, optionally
   `--phase4-pair-candidates` and `--phase4-include-coauthor-pairs`), which replaces `--queue`. It reads JSON
   lines through the core contracts (`WorkRecord`, `MatchCandidate`, `CoauthorPairCandidate` v2; v1 refused).
   **SequenceFile parts are not read** (no Hadoop dependency): export them to text first (a `hadoop fs -text`
   line, `key<TAB>json`, is accepted).

Work-ID kinds wired in the Phase 4 intake: DOI (`WorkRecord.doi`), arXiv (`WorkRecord.arxivId`), OpenAlex work
id (an OpenAlex record's `sourceRecordId`), Semantic Scholar paper id (a Semantic Scholar record's 40-hex
`sourceRecordId`); researcher kinds: ORCID, OpenAlex author id (`externalIds.openalex` of an OpenAlex mention).
NOT carried by the Phase 4 records, so missing and never invented: venue NAME (only `venueId`), repository URLs,
and Semantic Scholar IDs in the sample. Repository-URL evidence therefore reaches no decision from Phase 4
input. Phase 4 intake refusals: `AMBIGUOUS_MENTION_ID`, `DUPLICATE_PAIR`, `INVALID_MENTION`, `INVALID_WORK`
(`INVALID_MENTION` / `INVALID_WORK` cover the synthetic `orcid:<iD>/work/<n>` source records). The test fixture `src/test/resources/phase4-sample/` is now the
FULL JSON-lines export (86 / 133 / 370 lines) of the real local Phase 4 run
`run-b0a79192d40ed5333bdd078e11be8650` (`hadoop-blocking/2`), made with the committed `Phase4JsonlExport`
(its `SOURCE.txt` records the commands; the earlier fixture, a decoded subset whose decode command was never
recorded, is replaced). SequenceFile reading and a full Phase 4 pipeline hook remain deferred (section 9b).

### 9b. Phase 4 end-to-end intake (JSON lines)

Human decision 8 of 2026-11-06 (`run-status.md`): the JSON-lines Phase 4 intake is accepted for this phase;
native SequenceFile reading is deferred. Commands, from the Phase 4 job to the resolver (run from the repository root; the first command is the
`modules/hadoop/README.md` "Command line" form: sbt forks the job with `modules/hadoop` as its working
directory, so every relative input path starts with `../../`, and sbt keeps quotes, so the `--orcid-xml` glob is
passed UNQUOTED, because a quoted glob reaches the job with the quote characters and matches 0 files; paths
without `../../` fail with `InvalidInputException: Input path does not exist` (exit 2); `<out>`
and `<jsonl>` are new scratch directories; `<runId>` is printed by the first command; sources:
`modules/hadoop/README.md` "JSON-lines export" and `modules/entity-resolution/src/test/resources/phase4-sample/SOURCE.txt`):

```text
sbt "hadoop/Test/runMain org.scholarchain.hadoop.PipelineDriver --local --output-root <out> \
  --snapshot snapshot-2026-11-05 --dtd ../../datasets/schemas/dblp/dblp-2023-06-28.dtd \
  --dblp ../../datasets/samples/dblp/dblp-2026-11-01-sample.xml \
  --openalex-works ../../datasets/samples/openalex/openalex-works-sample.jsonl \
  --openalex-authors ../../datasets/samples/openalex/openalex-authors-sample.jsonl \
  --crossref-works ../../datasets/samples/crossref/crossref-works-sample.jsonl \
  --orcid-xml ../../datasets/samples/orcid/orcid-synthetic-9999-0000-0000-00*.xml \
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC \
  --reducers 2 --max-team-size 100 --max-block-size 500 --attempt 1"
sbt "hadoop/Test/runMain org.scholarchain.hadoop.Phase4JsonlExport \
  --run-dir <out>/snapshot-2026-11-05/<runId> --output <jsonl>"
sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli \
  --phase4-works <jsonl>/selected-works.jsonl --phase4-match-candidates <jsonl>/match-candidates.jsonl \
  --phase4-pair-candidates <jsonl>/pair-candidates.jsonl --out-dir <resolution-output>"
```

`Phase4JsonlExport` (exporter version `hadoop-jsonl-export/2`) writes four `.jsonl` files and a manifest:
`selected-works.jsonl` (`WorkRecord`, one per work ID), `match-candidates.jsonl` (`MatchCandidate`),
`pair-candidates.jsonl` (`CoauthorPairCandidate` v2), `works.jsonl` (`WorkRecord`, ALL-SOURCE: one per (source,
work ID), so two lines may share a `workId`; use it only as an endpoint lookup, never as a map keyed by work ID)
and `export-manifest.json` (`jsonl-export-v1`, written last). Sources: `Phase4JsonlExport.Specs` and `Version` in
`modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala`; `modules/hadoop/README.md`,
"JSON-lines export"; and the Phase 6 regeneration log
`docs/agent-runs/phase-06/verification/p6-wo-00-regenerate-inputs.log` (lines 12-16: 86, 133, 370 and 158 lines,
exit 0). An export with three files and `exportVersion` `hadoop-jsonl-export/1` predates `works.jsonl`; the
committed fixture `modules/entity-resolution/src/test/resources/phase4-sample/` is such an export (Phase 5 handoff,
section 5). This paragraph was corrected on 2026-11-11 by `documentation-engineer` (P6-WO-08); it previously listed
three `.jsonl` files. Lines are
bare JSON (no `key<TAB>` prefix), every value is validated with `Contracts.read`, order is deterministic, and
the command needs `_SUCCESS` and a matching `run-manifest-v1`, refuses a non-empty output directory and exits 2
on failure (module README). It reads each stream whole into memory: fine for local samples, not for large runs.

Known limitation of the export (`modules/hadoop/README.md`, "JSON-lines export"): `export-manifest.json` records
`inputRunDirectory` as the local ABSOLUTE path of the Phase 4 run directory, and the exported records carry
`provenance.inputPath` as written by the pipeline run, also a local absolute path. The manifest and the
`.jsonl` files (four under `hadoop-jsonl-export/2`) are therefore byte-identical (and have equal sha256 values) only for the same run directory under
the same root; the same run generated or copied under another root gives different bytes. The format is
deliberately unchanged because the entity-resolution fixtures and documented hashes depend on it. The hashes
quoted in this document for the committed fixture are tied to that fixture's bytes, not to the Phase 4 run
as such.

`ResolveCli --phase4-*` over the committed fixture `modules/entity-resolution/src/test/resources/phase4-sample/`
under `er-resolve/9` (result below; the `er-resolve/7` result follows it). Command, repository root, with repository-relative fixture paths
(`F=modules/entity-resolution/src/test/resources/phase4-sample`):

```text
sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli \
  --phase4-works $F/selected-works.jsonl --phase4-match-candidates $F/match-candidates.jsonl \
  --phase4-pair-candidates $F/pair-candidates.jsonl --out-dir <scratch>"
```

**Result under `er-resolve/9` (REPLAYED by `documentation-engineer`, 2026-11-07; exit 0 on two fresh scratch runs, `diff -r`
identical, 15 files each):** run `run-26f057f378782be96f244eb8f41b891c`, manifest
`sha256:6bd9b743fb1cf6082ff6e5ecbf40eb3c6d6f9dd589a35a8dc45359c33dab9823`; RESEARCHER_IDENTITY input=95 accepted=1
rejected=2 unresolved=43 conflict=0 overflow=0 invalid=49; WORK input=38 accepted=0 rejected=0 unresolved=0 conflict=36
overflow=0 invalid=2; reviewItems=79. This was the current version until Phase 11; no fixture run under the current
`er-resolve/10` is recorded (module README, the HISTORICAL paragraph on the fixture run, says the same).

Result under `er-resolve/7` (not re-run; superseded as the current version): run `run-be0dc2aa21e8e8ea2830a16bb2143d2d`, manifest
`sha256:3a912a40829d2e35ceb13ae1fad172838a5ec5a5425a89af54581a54bbdce061`; RESEARCHER_IDENTITY input=95 accepted=1
rejected=2 unresolved=43 conflict=0 overflow=0 invalid=49; WORK input=38 accepted=0 rejected=0 unresolved=0
conflict=36 overflow=0 invalid=2; reviewItems=79; all five `crossScript*` counters are 0 for both tasks. The
run id and manifest hash are the entity-resolution engineer's claim (AGENT-RAN; module README, "Round 15 changes");
**REPLAYED (documentation-engineer, 2026-11-06)**: run twice into fresh scratchpad directories, exit 0 each, same run id,
counters and manifest hash, `diff -r` identical. Not yet independently re-run by the orchestrator. **The manifest hash
depends on the input paths as given**: under `er-resolve/4`, absolute fixture paths gave the same run id and counters
but a different manifest hash; that was not re-measured under later versions, so compare manifest hashes only for
runs made with the same (repository-relative) paths. The counts equal those measured under `er-resolve/3` to `/6`.
SUPERSEDED, not current: `er-resolve/6` `run-f59ffeb2fea5b5ff70cfdb22cc4db35b` (manifest
`sha256:44d06b830a2712e9e269babe56b10fbba3b834694bede979d1729bc9abe971b8`), `er-resolve/5`
`run-726e19ba14e028fd62c6401e1e3a7bef`, `er-resolve/4` `run-037ac26881fc2792f959867f9ed7ca7d` and `er-resolve/3`
`run-2986e59e5724de71549a338c0393bef4`. The 36 WORK conflicts are different DOIs of the same normalised pair: an
automated conservative outcome, not a claim of different works. The test `Phase4IntakeSpec` ("Phase 4 end-to-end
intake") asserts the exit code, the invariants, the 133-candidate accounting and identical outputs on a repeat
(module README; not run by this agent). The `PipelineDriver` run `run-b0a79192d40ed5333bdd078e11be8650` and the
export line counts 86 / 133 / 370 are recorded by the module README and fixture `SOURCE.txt` (AGENT-RAN; the
`PipelineDriver` and `Phase4JsonlExport` commands were NOT re-run by `documentation-engineer`).

Version change (`modules/hadoop/README.md`, "Rule version `hadoop-blocking/2`"): the Phase 4 rule version
`hadoop-blocking/1` became `hadoop-blocking/2` because the CJK name keys add `NAME_CJK_*` block types. The rule
version is a line of the run-id configuration digest, so **every Phase 4 run id changes**, not only runs over
CJK data: on the committed samples the old run `run-c9388290e8065f09adda6c98c98a9af5` became
`run-b0a79192d40ed5333bdd078e11be8650`. `blocking-features-v1` is not bumped. After masking run id, input path
and rule string the three export files are byte-identical before and after (hadoop report, AGENT-RAN). Every
Phase 4 output made by `hadoop-blocking/1` is superseded; do not mix the two in one evaluation.

Limit: this is a local JSON-lines path only. Phase 4 SequenceFile parts are not read; the Phase 4 records carry no
venue name or repository URL (above).

### 9c. Run manifest schema and evidence cap (`er-resolve/9`)

**Run manifest (human decision 4, 2026-11-07).** The run manifest schema is `resolution-manifest-v2`
(`run/Resolver.scala` line 110, `ManifestSchema`; written as `manifestSchemaVersion`, line 925; lines 99 and 857
before P11-REPAIR-07). The reader in
`review/Evaluation.scala` (`runManifestShape`, line 156; schema check at lines 174-183), used by `evaluate` and by
`candidate-recall --run-dir` (`review/CandidateRecallTool.scala` line 354), accepts v2 only. A `resolution-manifest-v1`
run is REFUSED with a message to re-run `resolve`; it is not migrated.

**Evidence cap (human decision F11, 2026-11-07; follow-up decision: option (a), REQUIRED, no implicit configuration
default).** There are two different limits. Do not confuse them.

| Limit | Value | Where | Effect |
|---|---|---|---|
| Configuration field `entityResolution.maxEvidencePerDecision` | required integer, at least 1, NO built-in default | `core/config/ConfigModel.scala` lines 61-73; `core/config/ConfigSchema.scala` line 117 (`field` defaults to `required = true`, line 88; "No built-in default", line 70); `core/config/ConfigValidator.scala` line 191 (`atLeast` 1) | A missing value fails configuration loading with `MISSING_FIELD` (`core/config/ConfigResolver.scala` line 247). |
| Code-level safety limit `ResolutionDecision.DefaultMaxEvidence` | 64 | `core/ResolutionModel.scala` line 238; enforced by the given `ResolutionDecision.validator` (line 254) | The default validator is used by decision building in production (`resolve/Pipelines.scala` line 165) and by `Contracts.read[ResolutionDecision]` (`review/Evaluation.scala` line 210). |

- Oversized evidence (more entries than the bound) is REJECTED with `EVIDENCE_LIMIT_EXCEEDED` (`core/Violation.scala`
  line 57; `core/ResolutionModel.scala` lines 294-301, message "rejected, not truncated"). It is never truncated.
- A configured bound becomes a validator only through `ResolutionDecision.evidenceLimitValidator(n)`
  (`core/ResolutionModel.scala` line 247; `n < 1` is refused with `INVALID_VALUE`).
- **Which callers use the configured value: none in production.** A search of the `modules/` main sources found no
  caller of `evidenceLimitValidator`. Its callers are the core tests `core/src/test/.../EvidenceLimitSpec.scala`
  (line 39) and `core/src/test/.../config/EvidenceLimitConfigSpec.scala` (line 67). So a loaded
  `entityResolution.maxEvidencePerDecision` does not change any production decision in the current tree; production
  applies the code-level 64. Wiring the configured value into a runtime path is not present in the current tree.

### Canonical-link contract for Phase 6

`canonical-link-v2` (`ResolutionModel.scala`, `CanonicalLink`, lines 423-468; written since `er-resolve/10`;
`canonical-link-v1` was the contract through `er-resolve/9` and stays readable, `SchemaVersions.scala` lines 67-73, re-read 2026-11-16):
one link per `(task, canonicalId, memberId, policyVersion)`; `linkId` is `StableIds.canonicalLinkId(...)` and does not
depend on `uncertainty`. Fields:
`canonicalId` (researcher ID for the researcher task, work ID for the work task), `memberId` (mention ID or
work ID), `sourceQualifiedIds` (strictly ascending, at least one), `exactIdentifiers` (raw preserved, only the
task's namespace), `decisionIds` (strictly ascending; at least one for `LINKED` and `CONFLICTED`),
`linkStatus`, `policyVersion`, `provenance`, and (v2, last field) `uncertainty`. Status semantics: `LINKED` (merged by an accepted decision),
`SINGLETON` (its own entity), `UNRESOLVED` (kept, not merged or dropped), `CONFLICTED` (an authoritative
conflict keeps it out of the merge). Phase 6 must treat `UNRESOLVED` and `CONFLICTED` links as not merged and
must not assume a `LINKED` link is human-verified.

`uncertainty` rules (Phase 11, P11-REPAIR-04; `ResolutionModel.scala` lines 423-454 and `uncertaintyRules`, lines
502-550, re-read 2026-11-16; P11-REPAIR-DOCS-2 cited lines 481-529, and P11-REPAIR-10 then added two derived methods to `CanonicalLink`): allowed only on a `LINKED` link; reasons distinct and in `LinkUncertaintyReason` declaration order; each
entry needs a reason and at least one valid, strictly ascending decision ID; no listed decision may also be in
`decisionIds` (a rejected pair does not support the link); a `canonical-link-v1` record must not carry an
uncertainty. On the wire the field is always written, `"uncertainty":[]` when empty, last in the JSON; a null field,
a null entry, an unknown reason or an unknown key is refused (P11-REPAIR-04 report, PART 2). A v1 record reads with
`uncertainty` empty, which for v1 means NOT ASSESSED; in a v2 record an empty list means assessed, with no
uncertainty found (`ResolutionModel.scala` lines 429-432). The only reason today is `CLUSTER_CONTAINS_REJECTED_PAIR`
(section 6a). A consumer must not treat a `LINKED` link with a non-empty `uncertainty` as certain. At P11-REPAIR-04
the Spark side still did (P11-REPAIR-04 report "FOR SPARK-ENGINEER"; routed as P11-REPAIR-09,
`docs/agent-runs/phase-11/run-status.md`). That is historical. Since P11-REPAIR-12, Spark carries the flag into
`researcher-resolution-v2` and `researcher-uncertainty-v2` for researcher identity links (section 6a, "Carried
downstream").

**Phase 6 must build entities from `CanonicalLink`s, never from `ACCEPTED` decisions** (round-2 finding N9;
`docs/agent-runs/phase-05/reviews/review-round-2.md`). An `ACCEPTED` pairwise decision can have its two
endpoints in DIFFERENT canonical entities: the pair stays `ACCEPTED` while the merge is refused by a hard
cannot-link (`CLUSTER_CANNOT_LINK`) or by the cluster size limit (`CLUSTER_SIZE_LIMIT`) (section 6). Taking the
connected components of ACCEPTED decisions would re-merge what the clusterer deliberately kept apart. Group
members by `canonicalId`; the invariant that one `canonicalId` maps to one cluster (manifest
`canonicalIdUniqueness`) makes that grouping safe, with the withheld-external-ID fallback described in
section 6 for clusters that share an external identifier.

**Resolver member-key convention (observed; added 2026-11-11 by `documentation-engineer`, P6-WO-08).** The
resolver names a member by its SOURCE RECORD, not by the Phase 4 work ID. A Phase 6 consumer that joins links to
Phase 4 mentions must compute this key; the Phase 4 mention ID `StableIds.mentionId(workId, ordinal)` never
matches it. What the code does (current tree):

- Every link is built from one view `v` with `memberId = v.id` and `sourceQualifiedIds = Vector(v.sourceQualified)`
  (`modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/Resolver.scala`, the
  `CanonicalLink(` call, lines 696-701; lines 643-648 before P11-REPAIR-07). So each link has exactly one
  `sourceQualifiedIds` entry.
- RESEARCHER_IDENTITY: a mention view's ID is `MentionIds.mentionId(source, recordId, position)`
  (`model/Views.scala` line 23), which is `StableIds.mentionId(StableIds.workId(source.id, recordId), position - 1)`;
  its `sourceQualified` is `<source id>:<sourceRecordId>#<position>`, with a one-based position (`Views.scala`
  line 82). Both intakes (`run/Intake.scala`, queue mode, and `run/Phase4Intake.scala`) build mentions through
  `MentionView.build`, the only constructor call site in main code.
- WORK: a work view's ID is `StableIds.workId(source.id, recordId)` (`Views.scala` line 201) and its
  `sourceQualified` is `<source id>:<sourceRecordId>` (line 42).
- Core contract (since P6-WO-01b): `StableIds.resolverMemberMentionId(source, sourceRecordId, position)`
  (`modules/core/src/main/scala/org/scholarchain/core/StableIds.scala`, one-based position) computes the same
  `mentionId(workId(source.id, sourceRecordId), position - 1)`, so the record ID is normalized exactly as the
  resolver normalizes it (surrounding whitespace trimmed, percent-encoding, an `http(s)://openalex.org/` prefix
  stripped for `openalex`). Its scaladoc states that it mirrors `MentionIds.mentionId` and that a change there is a
  contract change. Spark uses it for mentions (`Keys.resolverMentionId`) and `StableIds.workId(source.id,
  sourceRecordId)` for WORK members (`Keys.resolverWorkMemberId`) since P6-WO-04 (P6-WO-04 report, decision 1;
  `ExportSpec` tests a record ID with an OpenAlex URL prefix and one with surrounding whitespace).
- History: the P6-WO-02 Spark code used the shorthand `StableIds.mentionId("<source>:<sourceRecordId>", ordinal)`,
  which equals the formula above only when `workId` leaves the record ID unchanged. The draft of this note
  recorded that limit; the P6-WO-04 change above replaced the shorthand.
- Observed on `run-0109b636da94fba846cb97d3dc893c64`: all 464 identity links have `memberId` equal to
  `StableIds.mentionId("<source>:<sourceRecordId>", position - 1)`, with the key and position taken from their
  `sourceQualifiedIds` entry, and all 130 WORK links have `memberId` equal to their `sourceQualifiedIds` entry.
  First found by `spark-engineer` (P6-WO-02 report, decision 1); replayed independently by
  `documentation-engineer` with the read-only check in `docs/graph-analytics.md`, "Read-only checks replayed"
  (output `464 464 130 130`). On this run no record ID is changed by normalization, so the shorthand and the core
  helper give the same keys here.

## 10. Review queue, labels and split

**Phase 5 history (P13B-B10-DOCS-02, 2026-11-18).** This section describes Phase 5. Where it calls split `/6`
"current", or says that no label exists, that the queue awaits human labels or that no split has been frozen, it is
history. The current split is the frozen `entity-work-grouped-split/7`, approved in
`docs/agent-runs/phase-13b/human-gate-er-split-v7.md` (decision D-A) and recorded in the frozen manifest
`docs/agent-runs/phase-13b/verification/split-manifest-v7.json` (see "Phase 5 history, not current" at the top of
this file, and section 14.1 for the held-out firewall derived from it). No held-out evaluation has run (H1, section
14.6), so no metric is given.

All of this is human review tooling; **nothing in it is a label** (`modules/entity-resolution/README.md`,
"Human review tooling").

- Queue files in `modules/entity-resolution/review-queue/`: `review-queue.jsonl`, `review-sheet.csv`
  (read-only context), `labels-template.csv` (pair IDs only; copy and fill), `review-queue-synthetic-excluded.jsonl`
  and `review-queue-manifest.json` (provenance with input sha256, counters, per-category counts). Every entry
  is `UNREVIEWED`. The manifest records 568 main-queue pairs (457 researcher, 111 work) and 3 synthetic pairs
  excluded, against a target of 200 human-reviewed pairs
  (`review-queue-manifest.json`, `counts`). Review finding F6: this queue alone is unsuitable for a 200-pair
  stratified requirement (it has 0 CJK pairs, 0 work HARD_NEGATIVE pairs, and its pairs collapse to 34
  independent components), hence the frozen batch below. The queue state is "awaiting human labels"
  (`docs/agent-runs/phase-05/run-status.md`).
- Pair generation rules `review-queue-rules/1`: researcher `R1`, `R1B`, `R2`, `R3`, `R4`; work `W1`, `W2`.
  Categories include `POSITIVE_CANDIDATE`, `HARD_NEGATIVE`, `AMBIGUITY`, `COMMON_NAME`, `CJK`,
  `CONFLICTING_IDS`, `CROSS_SOURCE_DUPLICATE`. A category says why a pair was proposed, not what the answer is.
- Label file `review-labels-v1` (CSV, UTF-8), header exactly
  `pairId,label,reviewer,reviewedAt,adjudicationStatus,notes`. `label` is `MATCH`, `NON_MATCH` or `UNSURE`;
  `adjudicationStatus` is `SINGLE_REVIEWER`, `ADJUDICATED` or `DISPUTED`; reviewer names that denote a tool or
  agent are rejected; partly filled rows, unknown or duplicate IDs, and extra columns are rejected. The
  validator checks form only; reviewer authenticity is a human gate decision. `UNSURE` is excluded from
  calibration and evaluation.
- Labeling instructions: the section "Labeling instructions (for the human reviewer)" of
  `modules/entity-resolution/README.md`, with its subsection "Work-version convention", is the single source;
  follow it there and do not copy it from this document. The labeling instruction and the work-version convention
  were adopted by the human on 2026-11-06.
  Do not copy any agent suggestion into a label.
- Split `entity-work-grouped-split/6` (current in Phase 5, now history; the current split is the frozen `/7`, see the note at the top of this section; `review/Split.scala`, `SplitDesign.Version`; the description below was written for
  `/3`; the `/4` and `/5` changes, and the `/6` field `labelValidatorVersion` (`Split.scala` lines 50-62), are in the module README and in section 10.1): seed `scholarchain-er-split-seed/v1`,
  `calibrationPercent` 60. Pairs that share any group key (work, ORCID, OpenAlex author, folded name) across
  both tasks form one connected component assigned together by SHA-256 bucket (< 60 CALIBRATION, else
  HELD_OUT), so no entity or work spans both splits. The split is not stratified; class balance and empty
  strata are reported. `check-split` recomputes hashes, assignments and leakage. The 60/40 grouped-split design
  was accepted by the human on 2026-11-06 (`run-status.md`, decision 7: frozen before calibration, leakage
  verified); no split has been frozen because no label exists. Version 2 (module README, "UNSURE handling"):
  `UNSURE` counts as human-reviewed but is excluded from binary calibration and metrics; an UNSURE pair takes
  part in grouping and is assigned with its component (version 1 left UNSURE out of the split). Version 3 (round 11): `freeze-split --batch-manifest FILE` may record
  `batchManifestSha256` (sha256 of that file's bytes; absent when not supplied); assignments are unchanged.
  `freeze-split`, `check-split` and `evaluate` report separately the total reviewed, the decisive (MATCH +
  NON_MATCH) and the UNSURE counts, per task, partition and stratum (zero strata as 0 counts and `null` ratios),
  plus task and stratum coverage (`labelCoverage`); `evaluate` also lists the distinct reviewer values
  (`reviewers`). Over about 34 components a 60/40 hash split gives coarse, possibly empty held-out strata.
- Stratified labeling batch `labeling-batch/1` (`ReviewCli freeze-batch`; manifest
  `modules/entity-resolution/review-queue/batch-manifest.json`, read by `documentation-engineer`): selected from
  the queue only, before any label exists, seed `scholarchain-er-batch-seed/v1`. 200 distinct pairs out of 568
  eligible: RESEARCHER_IDENTITY 173 (10 trivial controls, 33 components), WORK_RESOLUTION 27 (10 controls, 17
  components). All 34 independent components are covered, so the **effective independent sample size is 34**,
  not 200 (largest component 12% of the batch). Hashes of the
  CURRENT generation are listed below in this section (the `sha256:06cbbf48...` manifest hash and queue
  `800186d6...` of the first generation are SUPERSEDED, not current). Shortfalls named in the manifest:
  no CJK pair in either task; no work HARD_NEGATIVE, COMMON_NAME or OTHER_NON_TRIVIAL pair (only 17
  non-trivial work pairs exist). Files: `batch-manifest.json`, `batch-labeling-sheet.csv`,
  `batch-labels-template.csv`. The batch is not a split and not a label; the human decides expansion.
- Regeneration history (findings N2 and R3-1; sources: repair-round-2 and repair-round-3 records). The queue
  and batch were regenerated BEFORE any label existed (no label file exists; the repair record states the
  agent checked `git status --untracked-files=all` and the guard found no non-empty label cell). Pair IDs and
  the batch's pair selection are unchanged (200 pairs, 34 components, 5 shortfalls per the repair record).
  `regeneration-log.jsonl` holds 7 lines after the round-4 regeneration (appended, never replaced; the first log line uses the key
  `newQueueSha256`, later lines `newSha256`).
  **SUPERSEDED, not current (all earlier generations):** the first generation (queue `800186d6ab26...`,
  batch manifest hash `sha256:06cbbf48...`); the round-2 generation (queue `3accd9678837...`, batch-manifest
  file `aacf6315...`, batch manifest hash `sha256:a3f5b6a9...`, sheets `853aa29e...` and `8ba58d6a...`, queue
  manifest `a303622f...`); and the round-3 generation (queue `a81fe29f...`, batch-manifest file
  `817d28ed...`, batch manifest hash `sha256:ea98b295...`, sheets `9b85016c...` and `ad581954...`). Do not
  use any of them.
  **CURRENT values** (round-4 generation, regenerated before any label existed), recomputed by
  `documentation-engineer` on 2026-11-06 with `shasum -a 256` on the files under
  `modules/entity-resolution/review-queue/`; the prefixes and suffixes given in the round-4 repair record
  match. Re-run on 2026-11-06 for P5-WO-08b (`shasum -a 256 modules/entity-resolution/review-queue/*`), every value
  below was unchanged:
  - `review-queue.jsonl` `07c893309520da22e7dfc93063daba3edea7fd0ee96bd1788c68906a352836b3`;
  - `review-queue-manifest.json` `092b1bff0804b127e9ceb223c73dcd7d377aa005e8a2188b5531627b52b6c439`;
  - `review-queue-synthetic-excluded.jsonl` `72e66961464c9b86f2888a116255c7e7b6e246e1dedbc41ed12b4e80d37a80db`;
  - `review-sheet.csv` `ab81f1539c27a846e751aa21733e4f9c55c9ce1e0962076f482b5b1df57e006f`;
  - `batch-manifest.json` file `80dc698fbe9200a6c26c238339d15c0a722109597786f6da39446c043b4ee65e` (its
    internal `manifestSha256` is `sha256:20da008dfe089c1d943a19bb3403ca332b7a6c2bf27df37043ffc01e610a44ee`);
  - `batch-labeling-sheet.csv` `4dc682daa709b40c05645a1165d9d0fd136c3a6b68692c413c3224dd4d5371d0`;
  - `labels-template.csv` `5b4352d27b9d0ce98810fe1bdc75767be888f8be59c6bbdd40f5e896aa6cd6f8` (empty template, unchanged);
  - `batch-labels-template.csv` `5678da85103ba2aad81fc98a3871be79db00adf6bcfbe1ab63fe45fd903f39be` (empty template, unchanged);
  - `regeneration-log.jsonl` `04b45feb64ab261a59e1e2fc7f4d5e42dd9a9b695c3cdb72df21af3249f23645` (7 lines; this log
    grows by appending, so its hash changes on every forced regeneration).
  Human-facing sheets (`review-sheet.csv`, `batch-labeling-sheet.csv`) carry no `categories` column and no
  verdict wording; the batch sheet header is `pairId,task,sideA,sideB,evidence`. Since round 3 (R3-1) the
  evidence column holds plain facts only, and since round 4 (R4-1) the researcher "Names" line is data only:
  `Names: 'raw A' vs 'raw B'. Name words after case and accent folding: [hugo de man] vs [h de man]`, with
  no equality verdict and nothing printed across scripts (the earlier "surname tokens X vs Y (equal / not
  equal ...)" sentence took the last word as the surname and could be false, and "A shared work and
  position is not by itself an identity decision." was deleted from the evidence column). Raw ORCID,
  OpenAlex author id and DOI values, equal / not equal wording for work keys, titles (after case, accent and
  punctuation folding) and years, and position numbers remain, as plain tool computations the round-4
  reviewer accepted; no tool enum token appears (`modules/entity-resolution/README.md`; tests pin it, and the
  round-4 repair record reports the removed wording is pinned too).
  Labeling instruction and work-version convention: adopted by the human on 2026-11-06; the wording is in
  `modules/entity-resolution/README.md` only (see the first bullet of this list), not copied here.
  The machine queue `review-queue.jsonl` keeps `categories`, marked by a `categoriesStatus` field as
  "tool-generated, unreviewed, not a label". Matching code never reads categories (source-scan tests,
  finding N12).
- Regeneration and label guard (findings N6 and R3-2): `ReviewCli queue` refuses to overwrite the queue when a
  batch or split manifest binds a different queue hash (exit 1). `--force-regenerate` overrides that binding,
  and appends a line to `modules/entity-resolution/review-queue/regeneration-log.jsonl`. Label guard: `queue`
  and `freeze-batch` exit 1 when a label file beside them has a non-empty `label` cell (labelling has
  begun), and `--force-regenerate` does NOT override that. Round 4 (R4-3, repair record, AGENT-RAN): the
  guard is BEST EFFORT. It reads `*label*.csv` files (any case) in the queue directory as strict UTF-8,
  matches a `label` header case-insensitively, handles single-column `;`-separated files, and FAILS CLOSED
  (blocks) on an unparseable or non-UTF-8 label-like file. A byte-identical rerun of `queue` is a no-op and
  succeeds even when label files exist. A label file saved elsewhere or under another name is not seen
  (`modules/entity-resolution/README.md`). `freeze-batch --force-regenerate` is now also
  appended to `regeneration-log.jsonl` (it was stdout-only before round 3; repair-round-3 record).

### 10.1 Reviewer names and the review-tool version (2026-11-07)

Human decision 3 (NARROW) and the follow-up decision on the review-tool version (`docs/agent-runs/phase-05/human-decisions-2026-11-07.md`).
Sources: `review/Labels.scala` (line numbers as of the current file): `ToolIdentityTokens` lines 52-81 (TEST-ONLY tokens
lines 75-80); `PlaceholderValues` lines 88-109; `AgentRoleWords` line 133; `AgentNameWords` from line 134 (`build` at
line 136, `code` at line 147); `FixtureTokens` line 231; `RoleWords` lines 242-266 (includes `engineer`, `updater`,
`responder`); `AgentSuffixWords` lines 274-284; `prefixedAgentToken` lines 286-292; `ProjectWords` line 298;
`versionToken` line 301; `namesTool` lines 306-330 (`standaloneTool` lines 310-314; `entirelyTool` lines 316-319;
fixture tokens line 320; single-token agent suffix rule line 322; multi-token agent-name rule lines 324-325;
`AgentSlug` line 326; test with only line 327; `testonly` substring and `entityresolution` whole value line 328;
placeholders line 329); `reviewerProblem` lines 332-345; `modules/entity-resolution/README.md`, "Reviewer name rules"
and "Round 15 decisions", decision 3.

**Rule as the code has it.** A reviewer value is tested after removing invisible characters, folding case, Cyrillic and
Greek lookalikes (`Confusables`) and combining marks (`reviewerProblem`, `Labels.scala` lines 332-345).

- REFUSED when the whole value is one of the following.
  1. A standalone tool or model identity (`standaloneTool`, lines 310-314; examples in the module README: `Claude`,
     `Mistral`, `GPT-4`, `Mistral 7B`, `agent-1`).
  2. A value made only of tool words and version tokens (`entirelyTool`, lines 316-319): at least one token is a tool or
     model word, and every token is a tool or model word, a role word (`RoleWords`, lines 242-266: for example `judge`,
     `evaluator`, `system`, `model`, `reviewer`), a project word (`ProjectWords`, line 298: `entity`, `resolution`,
     `review`) or a version token (`versionToken`, line 301). The module README example is `Claude 3 Opus`.
  3. A single token that is a tool, model, agent, project or agent-name word followed by an agent suffix word (`prefixedAgentToken`,
     lines 286-292, checked at line 322). The suffixes (`AgentSuffixWords`, lines 274-284) are `engineer`, `reviewer`,
     `updater`, `responder`, `agent`, `bot`, `assistant`, `judge`, `evaluator`, `grader`, `annotator` and `oracle`.
     Examples refused: `buildengineer`, `codereviewer`, `agentengineer`. Multi-token values are not affected by this
     rule.
  4. An agent slug such as `build-engineer` (`AgentSlug`, line 326).
  5. Two or more tokens whose last token is an agent role word and whose earlier token is in `AgentNameWords` (lines
     324-325; the module README example is `entity resolution engineer`). A value of tool or model words plus a generic
     role word, for example `Claude Engineer`, is refused as the whole value by the `entirelyTool` rule (item 2), because
     `engineer`, `updater` and `responder` are in `RoleWords` (lines 242-266).
  6. A bare placeholder (`PlaceholderValues`, checked on the whole value at line 329: for example `unknown`, `n a`,
     `tbd`, `test`, `human`, `placeholder`, `entity`, `resolution`).
- ACCEPTED when a real name merely contains such a word, for example `Anna Mistral`, `Mistral Kim`, `Dana Opus`; a name
  with a project word but no tool word, for example `Resolution Kim` and `Ellen Entity`; and, under the single-token
  suffix rule, `Abbot` (`ab` plus `bot`, and `ab` is not a tool or name word), `Kim`, `Lee`, `Judge` alone and
  `Ilia Judge` (module README, "Reviewer name rules"; the suffix examples are from entity-resolution-engineer's report).
- TEST-ONLY, synthetic and fixture markers are REFUSED as before: any token `synthetic`, `fixture`, `fixtures`, `mock`
  or `dummy` as a whole token of the value (token equality, not a substring; `FixtureTokens`, line 231; `tokens.exists`,
  line 320, so `Mockingbird` and `Fixturella` are accepted); both tokens `test` and `only` (line 327); a joined value
  containing the substring `testonly` (line 328; this one is a substring rule).
- **Project-name rule, as the code has it.** `entity resolution` and `EntityResolution` are refused because the joined
  value equals `entityresolution` (line 328, whole-value equality). The code has no rule that refuses a value merely
  because it contains the tokens `entity` or `resolution`. The only unconstrained substring rule is `testonly`
  (line 328); the `standaloneTool` check (lines 310-314) is a prefix match that also requires a version suffix, so it is
  constrained, and the single-token suffix rule (`prefixedAgentToken`, lines 286-292) requires a tool, model, agent or
  project or agent-name word before an agent suffix word, so it is constrained too. This document records the code as it is; it is not a documented exception.
- **Open human decision (surname policy), not decided here.** Some real surnames and given names coincide with words the rules above refuse as a whole value: Na, Bard, Opus, Haiku, Human, Model, Name, System, Test, Auto, Entity, Resolution, and also (whole value) Claude, Mistral, Bot, Agent, Tool, Gemini, Copilot, and (any whole token) Mock, Dummy, Synthetic, Fixture. The first twelve are in `PlaceholderValues` (lines 88-109), `ModelFamilies` (lines 117-127) or `ToolIdentityTokens` (lines 52-81), `RoleWords` or `ProjectWords` (line 298), so a single-word value equal to one of them is refused today. Whether these stay refused as whole values is a policy decision for the human; this document does not decide it.
- Known gap F-NEW-1 (open human decision; behaviour unchanged): `AI Bot` is REFUSED, because `bot` is a tool word and `ai` is a role word, so `entirelyTool` refuses the whole value. `AIBot`, `AIEngineer` and `AI Engineer` are ACCEPTED, because `ai` is not a tool, project or agent-name word for the single-token prefix rule (`ai` appears only in `RoleWords`, `Labels.scala` line 243). Whether `ai` counts as a tool word is for the human to decide.
- **Limit: name validation is a best-effort guard and CANNOT prove that a reviewer is a human.** It checks the spelling
  of the reviewer value only. Human authenticity of every reviewer is a manual gate decision. The validator checks
  form only (module README, "Human review tooling").

**Review-tool version: interim (human follow-up decision, 2026-11-07: RECORD now, BUMP at the planned post-expansion
regeneration).**

- The reviewer-validation rule changed in Phase 5 under the review-tool version `er-review-tooling/1`
  (`review/ReviewCli.scala` line 183, `QueueBuilder.ToolVersion`; recorded as `toolVersion` in
  `modules/entity-resolution/review-queue/review-queue-manifest.json`, line 3). That version is NOT bumped yet.
- The committed review-queue files were produced before this change and are NOT regenerated. Evidence: their sha256
  values equal the values recorded in section 10 on 2026-11-06 (`review-queue.jsonl`, `review-queue-manifest.json`,
  `review-queue-synthetic-excluded.jsonl`, `review-sheet.csv`, `batch-manifest.json`, `regeneration-log.jsonl`; replayed
  by `documentation-engineer` on 2026-11-07), and their file times are 2026-11-06.
- Labels accepted from now on follow the new reviewer rule. No current artifact is described here as using a newer
  tool version than it does. The version will be bumped at the planned regeneration after data expansion.

**Validator identifier and split manifest `entity-work-grouped-split/6` (P5-WO-42).** The label validator has its own identifier, `review-label-validator/1` (`LabelFile.ValidatorVersion`, `review/Labels.scala` line 50). It is recorded separately from the artifact `toolVersion`, which stays `er-review-tooling/1` (`review/ReviewCli.scala` line 183): the validator version is reported on its own and is never the `toolVersion` (`review/ReviewCli.scala` line 710 comment, and line 711 prints `validatorVersion=`). The split manifest `entity-work-grouped-split/6` (`review/Split.scala` line 64) adds the field `labelValidatorVersion`, the validator version the labels were accepted with (`Split.scala` lines 50-62 and 231-236). Seed, percentage, bucket function, component key and every assignment are unchanged from `/5`, as the `Split.scala` comment states (lines 50-62). A `/5` manifest stays readable and verifies; it records no validator version, and `labelValidatorVersion` reports "validator version not recorded" (`Split.scala` line 66, `SplitDesign.NotRecorded`; `validatorVersionOf`, lines 297-303). A `/6` manifest must carry the field, and a value other than the current `LabelFile.ValidatorVersion` is reported as a problem (`Split.scala` lines 365-371).

## 10a. Evaluation command and its guarantees

Source: `modules/entity-resolution/README.md`, "Evaluation"; `review/Evaluation.scala`, `review/EvaluateCli.scala`
(in the review package because it reads labels; `IndependenceSpec` was extended for this).

```text
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli evaluate \
  --queue <queue.jsonl> --labels <labels.csv> --split-manifest <split-manifest.json> \
  --run-dir <resolution-output>/run-<runId> --out-dir <evaluation-dir> \
  [--sensitivity-partition CALIBRATION] [--batch-manifest <batch-manifest.json>]
```

Report version `er-evaluation/5` (current; `review/Evaluation.scala`, `EvaluationTool.Version`). `er-evaluation/4` and
earlier are SUPERSEDED. The report-key list below was written for `er-evaluation/4`; the `/5` change is in the module
README ("Round 12 changes"). Sources: `review/Evaluation.scala`
(`EvaluationTool`), `review/Bindings.scala` (`PolicyBinding`, `BatchBinding`), `review/EvaluateCli.scala`,
`modules/entity-resolution/README.md` ("Round 11 changes", "Round 15 changes"); module owner's tests
`Round11ReviewSpec`, `HeldOutRefusalSpec`, `Round15ReviewSpec` (not run by this agent).

Report keys: per task `policyCalibration` (status, recorded and bundled policy hash, recorded binding, evaluated
labels and split hashes, `bindingMatchesInputs`, `invalidReason`) and `heldOutValid`; on every HELD_OUT section
`valid` and `invalidReason`; top-level `status` (`VALID` or `INVALID`), `invalidReasons`, `warnings` (also printed to
stderr) and `batchBinding`; per partition and task `crossScriptGuardHeld` and `byPathExcludingCrossScriptGuard`
(`byPath` still holds guarded in-band pairs, which are PROBABILISTIC); `counts.pairsInSplit` (every assigned pair
including UNSURE) and `counts.decisivePairsInSplit` (MATCH + NON_MATCH).

**HELD_OUT refusal by default.** When the HELD_OUT binding is not valid, `evaluate` REFUSES: exit 1, the reasons on
stderr, nothing written (no overall, by-path, error-list or prediction artifact). The binding is invalid when, per
task: the run manifest records no policy status or an unknown one; a `CALIBRATED` policy's `labelsSha256` or
`splitManifestSha256` is missing or differs from the evaluated labels or split, or its recorded `partition` is not
`CALIBRATION`; the policy hash recorded in the run manifest is absent or is not the hash of the policy bundled with
this build; or, with `--batch-manifest`, the supplied batch manifest binds another queue or the split was frozen
without a batch manifest. Separately, a supplied batch manifest whose sha256 differs from the `batchManifestSha256`
the split recorded is a hard error (exit 1, `Evaluation.scala`). Labelled pairs outside the supplied batch are
reported in `batchBinding` (`labelledPairsOutsideBatch`, listed up to 100), never refused.

**`--allow-invalid-held-out`** is the only way to get output for an invalid binding. It writes only
`evaluation-report.INVALID.json` and `predictions.INVALID.jsonl` (never the ordinary names), the report has
`status = INVALID` and `invalidReasons`, metrics nodes and error lists carry the same two fields (`markInvalid`),
every line of `predictions.INVALID.jsonl` (header included) carries `status = INVALID` and `invalidReasons` (per
README; the header stamp was read in `Evaluation.scala`), and the exit code is 3
(`EvaluationTool.InvalidDiagnosticExit`). A valid report has `status = VALID`. With a valid binding the flag changes
nothing. `EvaluationTool.passesGate(report)` is the only gate predicate: it passes only when `status` is exactly
`VALID`, `heldOutValid` is present and is the JSON boolean `true`, and `invalidReasons` is absent or an empty array
(`Evaluation.scala`, `passesGate`, read by `documentation-engineer`); INVALID, a missing `status`, a missing
`heldOutValid`, `heldOutValid` of any other value or type, a non-empty `invalidReasons` and any parse error all fail. `candidate-recall --run-dir` follows the same rule (`candidate-recall-report.INVALID.json`, exit 3,
`er-candidate-recall/5` (current; `/4`, `/3` and `/2` SUPERSEDED). `/5` is the P5-WO-30 all-source change: the optional `--all-source-works` lookup, and the report keys `lookupSource`, `allSourceRecords`, `inputs.allSourceWorks`, `endpointNotInWorksByReason`, `endpointNotInWorksPairs` and `goldMatchPairsNotInQueue` (module README, "Version bumps"). Without `--run-dir` no run is bound.

**Limits of the binding check (stated in the code and README, on purpose):**

- It compares RECORDED metadata. The run manifest is a file; a forged manifest that records the right hashes
  passes. The check catches mistakes (another policy, labels or split), not tampering.
- The policy is re-hashed against the policy bundled with THIS build, not against the policy file the run actually
  used.
- `calibration.splitManifestSha256` is compared with the split manifest's `manifestSha256` field (the body hash
  `SplitDesign.verify` recomputes), not with the sha256 of the split manifest file bytes.
- Numbers a `CALIBRATED` policy records under `CALIBRATION` are in-sample, never an accuracy estimate.
- An `UNCALIBRATED` policy has no calibration to bind, so only the re-hash applies. Both shipped policies are
  `UNCALIBRATED` (the replayed manifests show `{"status": "UNCALIBRATED"}`).
- No accuracy is established by any of this, and no valid HELD_OUT number exists.

**Strict command lines (exit 2).** Every `ReviewCli` command, `evaluate`, `candidate-recall` and `ResolveCli`
treats a value flag without its value, an unknown `--flag` and a stray positional argument as a usage error
(exit 2) instead of ignoring them (`review/CliArgs.scala`; module README, "Remaining LOW findings"). `freeze-split
--batch-manifest FILE` refuses (exit 2, nothing written) a batch manifest whose `queueSha256` is not the queue's
(`ReviewCli.scala`). A wrong-typed `batchManifestSha256`, `splitVersion` or assignment field in a re-hashed split
manifest is a clean error (exit 1). `QueueIO.read` is strict: a missing or mistyped `synthetic`,
`countsTowardTarget`, `categories` or `groupKeys` fails the read. None of this has run on a human label; the tests use
`TEST-ONLY` fixtures.

- Scope: these are PAIRWISE decision metrics, NOT cluster metrics. Nothing evaluates final clusters or
  canonical links (round-2 finding N5; the report header `metricScope` states "PAIRWISE DECISION METRICS ...
  NOT cluster metrics", per the repair record and `modules/entity-resolution/README.md`). Because
  ACCEPTED decisions can span different canonical entities (section 9a), pairwise accuracy does not imply
  entity accuracy.
- Labels come from the validated label file (finding N4): `evaluate` takes labels from the label file, not the
  split manifest, and `SplitDesign.verify` fails on any mismatch between the manifest's frozen labels and the
  label file, including a hand-edited manifest with a recomputed `manifestSha256`.
- Misses list (finding N5): false positives are ACCEPTED decisions on gold NON_MATCH pairs, false negatives are
  REJECTED decisions on gold MATCH pairs. A gold MATCH pair that ended `UNRESOLVED` or `CONFLICT` is listed
  apart as `abstainOrConflictMisses` and is not counted as a false negative; it also stays in the recall
  denominator.
- Join key: a decision joins a queue pair and its label through `provenance.sourceRecordId == pairId`.
- Calibration and held-out are reported per partition and never pooled; per task and per path (a
  chain-converted conflict is attributed to its ORIGINATING path).
- Every rate carries its numerator and denominator; an empty denominator is `null`, never 0 (empty strata).
- `--sensitivity-partition HELD_OUT` is refused (exit 1); the sensitivity code accepts CALIBRATION labels only
  and PROBABILISTIC decisions only.
- Also refused (exit 1): a label file with rejected rows, a split manifest that does not verify against these
  labels and queue, a run made from a different queue, an `--out-dir` inside a `review-queue` directory, an
  existing different output file.
- Outputs: `evaluation-report.json` and `predictions.jsonl` (first line a header with the queue, labels,
  split-manifest, run-manifest and policy hashes; one line per labelled pair). False positives and false
  negatives are listed (cap 100) with true counts.
- `candidate-recall` is the separate command for candidate-generation recall against a real Phase 4
  `match-candidates` export; it is not run.

No metric is stated in this document: no human label exists. The tooling was tested only with obviously
synthetic `TEST-ONLY` labels generated into temporary directories (`modules/entity-resolution/README.md`).

### Queue-path quality is NOT Phase 4 candidate-generation recall

Quality measured on the review-queue path (pairs generated by this module's own rules R1, R1B, R2, W1, W2, ...)
is **NOT** Phase 4 candidate-generation recall and must not be presented as such
(`modules/entity-resolution/README.md`, "Documentation boundary"). Candidate-generation recall is measured only
by the `candidate-recall` command against real Phase 4 `match-candidates` output, and it needs human labels.
Phase 4 pairs cannot be evaluated against queue labels: their pair ids are `mc-v1:...` and the input hash
differs from the queue's, so `evaluate` refuses such a run. The `candidateGeneration` block of the evaluation
report only says whether a labelled MATCH pair reached the classifier.

## 11. Reproduction commands

Copied from `modules/entity-resolution/README.md`; run from the repository root. The classes exist at
`.../review/ReviewCli.scala` and `.../run/ResolveCli.scala`. `ResolveCli` and `ReviewCli queue` accept
`--out-dir`; the `queue` command rewrites the committed review-queue files by default, so always pass
`--out-dir` elsewhere unless you intend to regenerate them.

```text
# Resolve (default input: modules/entity-resolution/review-queue/review-queue.jsonl)
sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli"
#   options: --repo-root DIR --queue PATH --out-dir DIR --decided-at ISO --adjudicator none|double:abstain|double:threshold
#            --llm-policy-override --phase4-works F --phase4-match-candidates F [--phase4-pair-candidates F] [--phase4-include-coauthor-pairs]

# Review tooling
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli queue"
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli validate-labels --queue modules/entity-resolution/review-queue/review-queue.jsonl --labels <your-labels.csv> [--batch-manifest <batch-manifest.json>]"
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli freeze-split --queue ... --labels ... --out <split-manifest.json> [--batch-manifest <batch-manifest.json>]"
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli check-split --queue ... --labels ... --manifest <split-manifest.json>"
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli freeze-batch --queue modules/entity-resolution/review-queue/review-queue.jsonl --out-dir <dir> [--size 200]"
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli evaluate --queue ... --labels ... --split-manifest ... --run-dir <resolution-output>/run-<runId> --out-dir <evaluation-dir> [--batch-manifest <batch-manifest.json>] [--allow-invalid-held-out]"
sbt "entityResolution/runMain org.scholarchain.entityresolution.review.ReviewCli candidate-recall --queue ... --labels ... --split-manifest ... --works <works.jsonl> --match-candidates <mc.jsonl> --out-dir <dir> [--run-dir <resolution-output>/run-<runId>] [--allow-invalid-held-out]"

# Tests and definition of done
sbt entityResolution/test
sbt check
```

`ReviewCli` exit codes (module README and code): 0 ok; 1 validation, leakage or refusal (including an invalid
HELD_OUT binding without `--allow-invalid-held-out`); 2 usage or input error (a flag without its value, an unknown
flag and a stray argument are usage errors in every command line); 3 `evaluate` or `candidate-recall
--allow-invalid-held-out` wrote an INVALID diagnostic (never a valid pass). `freeze-batch` also refuses to overwrite
a different frozen batch (exit 1).

Replays by `documentation-engineer` on 2026-11-06 for the same orchestrator work order (working tree with uncommitted changes;
scratch output directories under the session scratchpad, nothing written under `modules/`):

- `sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli --out-dir <scratch>"` (exit 0, run
  twice into two fresh directories, `diff -r` identical) created `run-75d4f9e2896b1b91f330b5a56f6d3804`
  (`er-resolve/7`): researcher input=457 accepted=369 rejected=8 unresolved=76 conflict=4; work input=111
  accepted=104 conflict=7; reviewItems=94; `manifestSha256=sha256:c21772155fad01fb8e8fc1eaebc33581061e771cf7c02e9d2ab70ea0d6e2bbf4`.
  Run id, counters and manifest hash equal the values given in that work order and the module README ("Round 15
  changes"): no difference found.
- `ResolveCli --phase4-works ... --phase4-match-candidates ... --phase4-pair-candidates ...` over the committed
  fixture with repository-relative paths (exit 0, run twice, `diff -r` identical; section 9b): run
  `run-be0dc2aa21e8e8ea2830a16bb2143d2d`, manifest
  `sha256:3a912a40829d2e35ceb13ae1fad172838a5ec5a5425a89af54581a54bbdce061`; equal to the work order and the module
  README: no difference found.
- NOT re-run by `documentation-engineer`: `sbt check`, `sbt entityResolution/test`, `PipelineDriver`,
  `Phase4JsonlExport`, `evaluate`, `candidate-recall` (the last two need human labels and a valid binding), the
  `--allow-invalid-held-out` path, and the strict command-line exit-2 paths.

Replays by `documentation-engineer` on 2026-11-07 (P5-WO-32, `er-resolve/9`; scratch output directories under the session
scratchpad, nothing written under `modules/`; `sbt` was run only for these two commands, not `sbt check`):

- `sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli --out-dir <scratch>"`, run twice
  (exit 0 each; `diff -r` identical): `run-d5b096f6e1416874d9a46f7484cbf73f`, `resolution-manifest-v2`,
  `manifestSha256=sha256:fa6bcd870218f22d72638c65fb36d6cda377911613e69acc97742e69f4a282fb`; counts as in section 9.
- `ResolveCli --phase4-works ... --phase4-match-candidates ... --phase4-pair-candidates ...` over the committed fixture
  with repository-relative paths, run twice (exit 0 each; `diff -r` identical): `run-26f057f378782be96f244eb8f41b891c`,
  `sha256:6bd9b743fb1cf6082ff6e5ecbf40eb3c6d6f9dd589a35a8dc45359c33dab9823`; counts as in section 9b.
- Not replayed in this update: `sbt check`, `sbt entityResolution/test`, `PipelineDriver`, `Phase4JsonlExport`, `evaluate`,
  `candidate-recall`, the `--allow-invalid-held-out` path, the strict exit-2 paths. The `er-resolve/7` replays of
  2026-11-06 above are historical.

Orchestrator-run evidence: `sbt check` logs are kept in `docs/agent-runs/phase-05/verification/`. The latest read by
`documentation-engineer` is `round17-orchestrator-sbt-check.txt` (header: ORCH-RAN, HEAD d8d3bff, after the review
round 11 repairs; it ends with `SBT_EXIT_STATUS=0`). This document quotes no test totals, because the tree and this
file change after any log; read the totals and the tree fingerprints in the log itself. A log covers only the tree
fingerprinted in it, so confirm that the log matches the current tree before relying on it. The module owner's claims
for `er-resolve/9`, `er-evaluation/5` and `er-candidate-recall/5` (the module README; its version table and round notes do not
agree on every version, and the code constants were used here) are AGENT-RAN except where such
a log covers them.

## 12. Known limits and open decisions

Limits (from `modules/entity-resolution/README.md`, the WO-03 report and `review-queue-manifest.json`):

- No human label exists, no metric exists and no recall or quality claim is made. Policies are UNCALIBRATED;
  no accuracy figure exists for any path (`RI-D3` is retained provisionally for testing and evaluation, accuracy
  unestablished).
- Real-model (LLM) metrics: NOT RUN.
- The samples contain no CJK author names and no work hard negatives; H2 recall is unmeasured. The labeling
  batch cannot cover CJK or work HARD_NEGATIVE strata (section 10).
- Input boundary (section 9a): Phase 4 SequenceFiles must be exported to text; Phase 4 records carry no venue
  name or repository URL; queue pair generation mirrors `RI-D3`.
- Effective independent sample size of the labeling batch is 34, not 200.
- Canonical IDs without a single external identifier are run-scoped (section 6).
- Scale (F13, review finding R4-2): the clusterer alone ran at full bounds in about 1 s on the development
  machine (module README, `ScaleBoundsSpec`; the README owns the measured wording). Round 4 indexed decisions by id in
  the resolver; the repair record and `modules/entity-resolution/README.md` report one measurement at 30,000
  disjoint synthetic pairs (60,000 mentions): 6.2 s with the index versus 25.2 s with the removed per-view
  scan, one machine, one run each (single measurement quoted from the module README and a test comment / repair record;
  no raw log file exists). 100,000 pairs / 200,000 items and memory were NOT measured, and no memory
  budget is claimed; acceptance of the scale run is a human item.
- Evaluation denominators (R4-4): overall `coverage`, `unresolvedRate` and `conflictRate` count labelled
  pairs with no decision (overflow, invalid, absent) in the denominator; per path they use the pairs with a
  decision on that path (README).
- Review finding F5 (no independent adversarial coverage of this module): the build edge was approved and added (section 13); independent module-level suites now exist under `tests/adversarial` (section 13); this document makes no quality claim from them.
- Different publisher DOIs (or two different preprint DOIs) are `CONFLICT` by design under `id-rules/2`. This is
  an automated, conservative outcome, NOT a ground-truth NON_MATCH and not a claim of different works (the
  Phase 4 end-to-end replay yields 36 WORK conflicts of this kind, section 9b). One preprint DOI plus one publisher
  DOI is legitimate and gives no DOI verdict.
- Names are parsed Western-style for the review tooling; a spaceless CJK name is one token there.
- Cross-work ORCID evidence in the queue is read from the representative record only; the OpenAlex authors
  file is inventory only.
- LLM adjudication is test doubles only; real providers are refused; real-model metrics NOT RUN.
- Reviewer authenticity is not provable by the validator.
- Reviewer-name check (2026-11-07): a best-effort spelling guard; it cannot prove that a reviewer is a human. Its only
  unconstrained substring rule is `testonly` (`Labels.scala` line 328), which the module README lists (section 10.1).
- Evidence cap (2026-11-07): the configured `entityResolution.maxEvidencePerDecision` is required, but no production
  caller applies it in the current tree; production applies the code-level limit of 64 (section 9c).
- Review-tool version (2026-11-07): the reviewer-name change is under `er-review-tooling/1`, not yet bumped; the
  committed review-queue files predate the change and are not regenerated (section 10.1).
- Cross-record bridge (N3, pinned limit; manifest `knownLimits`; `RepairRound2Spec` pins the behaviour): the
  cannot-link between two positions is keyed on the source record. The same work, different positions, in
  different source records can join through a cross-work bridge; no work+position cannot-link is enforced
  because author positions are not comparable across sources. Work-task `WK-D2` rejects are not cannot-links: they
  are `CLUSTER_NEGATIVE_EDGE` review items and, since `er-resolve/10` (Phase 11, P11-R1-12), they also flag every
  LINKED link of the cluster with `CLUSTER_CONTAINS_REJECTED_PAIR`; the cluster is still not split (section 6a). Since round 3 a cluster holding two mentions of one work key at
  different positions in different source records raises the review reason `CLUSTER_SAME_WORK_MULTI_POSITION`
  (a review item, not a refusal; the repair record reports none raised on the sample run); the human still
  acknowledges the limit.
- Transitive merge across a rejected pair (Phase 11 finding P11-R1-12; human decision "Flag it (Recommended)"): such a
  cluster is flagged on its LINKED links (`CLUSTER_CONTAINS_REJECTED_PAIR`, `canonical-link-v2`), not split (section
  6a). Limits: at P11-REPAIR-07, nothing downstream read the flag (Spark, rag, services). That is historical: by the
  human's "Carry it through (Recommended)", analytics (P11-REPAIR-10, -12) and rag (P11-REPAIR-13) now carry it for
  researcher identity, and services is not described (section 6a, "Carried downstream"). An in-cluster pair that is UNRESOLVED (for
  example a guarded cross-script pair, the Phase 5 U2 shape) is not flagged; the `LLM_ADJUDICATED` reject path is
  covered by code reading only (P11-REPAIR-07 report RISKS).
- Latent DOI limit (R4-6): FIXED by `id-rules/2` (section 2). A record carrying one arXiv-preprint DOI plus one
  publisher DOI is no longer self-inconsistent. Two non-preprint DOIs, or two different preprint DOIs, on one
  record still are.
- Cross-script guard (introduced in `er-resolve/7`, in force in `er-resolve/9`; H3 option b, section 5.1): covers every script by comparing the sets of
  classifiable letter scripts of the two NFKC-cleaned names, plus `MIXED_ALPHABETIC_SCRIPT` and `UNKNOWN_SCRIPT`. A
  guarded pair is decided only by an exact researcher identifier agreement (valid ORCID, OpenAlex author id,
  Semantic Scholar author id) or an identifier conflict; otherwise it is UNRESOLVED (or REJECTED only by the
  structural rules `RI-D1`/`RI-D4`). Limits and gaps:
  - `RI-D1`/`RI-D4` still reject guarded pairs through the single constant `ResearcherRules.StructuralRules`; the
    exception is OPEN for a human decision (module README; comment in `resolve/Pipelines.scala`).
  - The WORK task is not script-guarded; cross-script work titles are compared by the ordinary WORK rules and score.
  - Same-set pairs (Han vs Han, Han+Latin vs Han+Latin) are not guarded and are scored; they can still be REJECTED by
    score or accepted by rule.
  - The guard is a safety rule, not a measured one; whether any held pair is the same person is unknown, and
    transliteration accuracy is unmeasured. No label is invented for any person (including Kravets).
  - Coverage: the committed queue holds one in-band cross-script pair and zero guarded decisions, and the Phase 4
    fixture holds none, so no run on the committed data exercises a guarded decision; the guard's behaviour is shown
    only by the module owner's synthetic tests (`GuardOptionBSpec`, not run by this agent). Real-model behaviour on
    guarded pairs is NOT RUN (they are never sent to a model).
  - Script classification uses Java `UnicodeScript` letter properties; its fitness for any real name collection is
    unmeasured.
- Evaluation binding (`er-evaluation/5`, section 10a): the HELD_OUT check compares recorded metadata only, re-hashes
  the policy against the bundled one rather than the run's own, compares the body hash field of the split manifest,
  and CALIBRATION numbers of a CALIBRATED policy are in-sample. It catches mistakes, not tampering. The refusal and
  the `--allow-invalid-held-out` diagnostic path have never run on a human label.
- `RI-D2` script scope (formerly R4-5; resolved by the 2026-11-06 human decision): `RI-D2` fires only when both
  names are alphabetic and in the same single script, and is never a cross-script rule.
- Kravets example (history, superseded): in the round-2 run `run-3ca7597d65f2616c55a06720096fc1e4` the refused
  edge between Crossref `10.1145/996566.996691#1` and DBLP `conf/dac/KravetsK04#1` was an RI-D3 ACCEPTED pair
  refused by a `CLUSTER_CANNOT_LINK` from an `RI-D2` Latin/Cyrillic reject (reading in the round-2 repair
  record: a transliteration false negative of `RI-D2`). Under `er-resolve/3` and later the cross-script pair is no longer
  rejected by script difference alone; the one researcher pair that moved from REJECTED to UNRESOLVED on the
  committed queue is that cross-script pair (module README; AGENT-RAN, queue run replayed in section 11).
- TEST-ONLY reviewer (N7; corrected after review round 7 finding 1): the production label validator REFUSES
  synthetic reviewers. `Labels.scala` refuses a reviewer value containing any token `synthetic`, `fixture`, `fixtures`,
  `mock` or `dummy` as a whole token (token equality, not a substring, so `Mockingbird` and `Fixturella` are accepted;
  `FixtureTokens`, line 231; `tokens.exists`, line 320), and normalises before
  comparing (invisible characters removed, then NFKC, `stripInvisible`, line 213; Confusables folding, line 338; accents removed by NFKD followed by removal of combining marks, `unmarked`, lines 220-223, not by NFKC; the README
  states that `TEST-ONLY` / synthetic / fixture reviewers are rejected by `validate-labels`, `freeze-split`,
  `check-split`, `evaluate` and `candidate-recall`). Tests use a library-level variant (`private[review]`
  `validateWith`) that no CLI entry point or flag reaches; that is Scala visibility, not a build-level
  separation. Agent-name bypasses are refused in these forms (`Labels.scala`, `namesTool` lines 306-330): (1) a single token that is a tool, model, agent, project or agent-name word followed by an agent suffix word (`prefixedAgentToken`, lines 286-292, checked at line 322; for example `buildengineer`, `codereviewer`, `agentengineer`); (2) two or more tokens whose last token is an agent role word and whose earlier token is in `AgentNameWords` (lines 324-325; for example `build engineer`); (3) a value made only of tool or model words, role words, project words and version tokens, with at least one tool or model word, refused as the whole value (`entirelyTool`, lines 316-319; for example `Claude Engineer`, `LLM Engineer`, `Mistral Engineer`, `Assistant Engineer`, `claude_engineer`, `Claude.Engineer`; `engineer`, `updater` and `responder` are in `RoleWords`, lines 242-266); (4) an agent slug (`AgentSlug`, line 326; for example `build-engineer`); (5) tool or model words with version tokens (`standaloneTool`, lines 310-314); (6) accented or combining-mark forms: accents are removed by NFKD followed by removal of combining marks (`unmarked`, lines 220-223); the NFKC step (`stripInvisible`, line 213) only removes invisible characters and does not remove accents. Accepted examples: `Ilia Engineer` (no tool word), `Ilia Judge`, `Anna Mistral`, `Abbot`, `Kim`, `Lee`, and `Judge` alone. Known gap: a surname whose prefix is itself a tool, model, agent or name word followed by an agent suffix word is refused by rule (1). No such surname is known in the current data, but this class is a known gap, not a checked absence. Known gap F-NEW-1 (open human decision; behaviour unchanged): `AI Bot` is REFUSED, because `bot` is a tool word and `ai` is a role word, so `entirelyTool` refuses the whole value. `AIBot`, `AIEngineer` and `AI Engineer` are ACCEPTED, because `ai` is not a tool, project or agent-name word for the single-token prefix rule (`ai` appears only in `RoleWords`, `Labels.scala` line 243). Whether `ai` counts as a tool word is for the human to decide. The surname-policy question is an open human decision (section 10.1). Authenticity remains a human gate. (Homoglyph handling was not independently checked by
  `documentation-engineer`; only the code comments and the README were read.)
- Fixture provenance gap (N10): the decode of the Phase 4 SequenceFiles into
  `modules/entity-resolution/src/test/resources/phase4-sample/` was never recorded as a command; none was
  invented. `SOURCE.txt` in that directory records file hashes, line counts and the `hadoop fs -text`
  re-export route.

Open decisions (`docs/agent-runs/phase-05/run-status.md`, "HUMAN DECISIONS RECEIVED 2026-11-06" and "Human
actions pending"; nothing here is approved): the human labels themselves (none exist); the bounded data
expansion for CJK, work hard negatives and common surnames was CHOSEN by the human but NO DATA IS FETCHED until
the human saves the approval record (`run-status.md` item 4); the final batch announcement after any
regeneration; acceptability of rule `RI-D3` (retained provisionally for testing and evaluation, accuracy
unestablished); whether `RI-D1`/`RI-D4` should keep rejecting cross-script-guarded pairs
(`ResearcherRules.StructuralRules`; OPEN for a human decision per the module README and the code comment); the human gate record itself. Decided on 2026-11-06 and no longer open
(`run-status.md`): the labeling instruction and the work-version convention (adopted by the human, section 10); the build edge `adversarial -> entityResolution` (approved, section 13); the
`hadoop-blocking/1` -> `/2` bump (done); the DOI-conflict policy (conservative automated CONFLICT, section 2);
RI-D2 cross-script treatment (section 5); the cross-script guard scope, option (b), implemented in `er-resolve/7`
(section 5.1; `run-status.md`, top block: "cross-script option (b) = `er-resolve/7`", and the "H3 detail" line marks the
earlier wording SUPERSEDED by that decision); the 60/40 grouped-split design and UNSURE handling (section 10);
JSON-lines Phase 4 intake for this phase (section 9b). Nothing in this document is approved.

Phase 11 (`docs/agent-runs/phase-11/run-status.md`, "Human decisions in the repair loop"): decided, the transitive
merge across a score-rejected pair (P11-R1-12) is flagged, not split ("Flag it (Recommended)", section 6a). Open for
the human (P11-REPAIR-07 report, MANUAL ACTION REQUIRED): whether `WK-D2` should become a WORK cannot-link, and
whether Phase 5 item U2 is now closed (section 6a, U2 limit).

Open for the human, not decided by this document (surname policy; section 10.1, reviewer names). The rules refuse these words today, and a real surname or given name equal to one of them would be refused: (a) as the whole value: Na, Bard, Opus, Haiku, Human, Model, Name, System, Test, Auto, Entity, Resolution, Claude, Mistral, Bot, Agent, Tool, Gemini, Copilot (sets: `PlaceholderValues` lines 88-109, `ModelFamilies` lines 117-127, `ToolIdentityTokens` lines 52-81, `RoleWords` lines 242-266, `ProjectWords` line 298); (b) as any whole token of the value: Mock, Dummy, Synthetic, Fixture (`FixtureTokens`, `Labels.scala` line 231; token equality, so `Mockingbird` and `Fixturella` are accepted). Whether these stay refused is a policy decision for the human.

### Acknowledged limitations of the local evaluation (human decisions, 2026-11-06)

Seven limitations the human acknowledged (`docs/agent-runs/phase-05/run-status.md`, decision 9; wording from
`modules/entity-resolution/README.md`, "Acknowledged limitations of the local evaluation"). They are part of
the known limits above.

1. Canonical IDs are run-scoped (a colliding external-ID cluster gets a run-scoped min-member ID too).
2. The label guard of `queue` / `freeze-batch` is best effort (name, location and header based).
3. Reviewer authenticity is a manual check: the validator checks form; `evaluate` lists the reviewers. A
   `TEST-ONLY` or synthetic reviewer is rejected by the production validator and CLIs and must never enter the
   real gold set; the test-only variant is `private[review]` (Scala visibility, not a build-level separation).
   (This agrees with the limits list above.)
4. Cross-record bridge review flags (`CLUSTER_SAME_WORK_MULTI_POSITION`, `CLUSTER_CANNOT_LINK:<kind>`,
   `CLUSTER_NEGATIVE_EDGE`) are review items, not refusals. (Phase 11 note, not part of the 2026-11-06
   acknowledgement; wording from the module README's current item 4: since `er-resolve/10`, P11-R1-12, a
   `CLUSTER_NEGATIVE_EDGE` cluster is also flagged on its links, `uncertainty` `CLUSTER_CONTAINS_REJECTED_PAIR`,
   section 6a; it is still not split.)
5. Measured scale limit: 30,000 pairs (60,000 mentions) resolved in 6.2 s on one machine, one run (single measurement quoted from the module README; no raw log file); 100,000
   pairs, 200,000 items and memory are NOT measured.
6. Phase 6 must consume `CanonicalLink`s (never ACCEPTED decisions: accepted pairs can have endpoints in
   different canonical entities) and must retain the review flags.
7. Real-model (LLM) metrics are NOT RUN; only deterministic doubles exist.

## 12a. Unsupported claims (approval packet, 2026-11-08)

Source: `docs/agent-runs/phase-05/human-decisions-2026-11-07.md`, "Approval packet choices (human, 2026-11-08)", choice
`b` (evaluation-requirement amendment). The human decided that the final report must state the following as UNSUPPORTED.
Nothing in this document, its replays or the committed artifacts supports them:

- Precision, recall and F1 against human labels: not measured. No human-labelled evaluation exists (section 10; the
  labelling of pairs has not been done).
- Confusion matrices by task and by decision path: not produced.
- Error analysis, 10 false positives and 10 false negatives: not produced.
- Threshold sensitivity on labels: not produced.
- Calibration and held-out split on labels: not produced. Both policies remain `UNCALIBRATED`
  (`policy/researcher-identity-policy-2.json`, `policy/work-policy-2.json`).
- Human-reviewed negative count: zero. No human-reviewed NON_MATCH label is recorded.
- CJK and hard-negative coverage targets: not met. The batch manifest's `shortfalls` list states that the queue has no
  `RESEARCHER_IDENTITY/CJK` pair, no `WORK_RESOLUTION/CJK` pair and no `WORK_RESOLUTION/HARD_NEGATIVE` pair
  (`modules/entity-resolution/review-queue/batch-manifest.json`, lines 149-155); human review has not covered them.
- Real-model LLM metrics: NOT RUN (sections 8 and 12).

The evaluation requirement was amended by the human (option b). The amendment record is human-written and protected; no
agent wrote it, and this document does not quote or restate its content beyond the list above. The approval does NOT
authorize labels, a batch freeze, or any claim that the gate is met.

## 13. Test edge `adversarial -> entityResolution`

The human approved the build edge `adversarial -> entityResolution` for independent module-level tests on
2026-11-06 (`run-status.md`, decision 2; the approval was a session message, not a written record file, per
`docs/agent-runs/phase-05/agent-reports/build-engineer-adversarial-edge-report.md`). `build.sbt` now declares
`adversarial` `dependsOn(core, hadoop, entityResolution)` with `compile->compile;test->test`
(`build.sbt` line 12 comment: `adversarial -> core, hadoop, entityResolution`), and
`project/src/test/scala/VersionLedgerSpec.scala` expects the same edge set. `adversarial` is a test-only
project; the edge adds no cycle (entityResolution depends on `core` only) and no library or version change.
(Phase 13b note: Part B added the edge `services -> entityResolution`, section 14; `build.sbt` line 238 now reads
`.dependsOn(core, rag, storage, entityResolution)` for `services`.)
Adversarial suites for this module exist under `tests/adversarial` (for example `ErDecisionAdversarialSpec` and `ErpCrossScriptGuardSpec`, both source files exist in the current tree; whether they match `er-resolve/9` behaviour was not checked here); this document makes no quality claim from them and cites no test totals. Risk recorded by the build report: `CLAUDE.md` and `docs/agents.md` do not list the `adversarial`
project or this edge; recording it there is a separate `factory-engineer` change needing human ratification and
was not made here.

## 14. Firewalled live adjudication (Phase 13b Part B)

Written by `documentation-engineer` on 2026-11-18 under work order P13B-B10-DOCS (prose only, no sbt). Sources,
all under `docs/agent-runs/phase-13b/`: entity-resolution-engineer's reports
`agent-reports/p13b-er1-entity-resolution-engineer-report.md` (ER1) and
`agent-reports/p13b-er1-repair-01-entity-resolution-engineer-report.md` (ER1-REPAIR-01); service-engineer's
`agent-reports/p13b-b6-er-01-service-engineer-report.md` (B6-ER-01); code review rounds 9 and 10
(`reviews/part-b-round-09-er-firewall-code-reviewer.md`, `reviews/part-b-round-10-repairs-code-reviewer.md`); the
work order `work-orders/P13B-B6-REPAIR-02-service-engineer.md`; the Part B run log `part-b/run-status.md`; the
Part A gate record `human-gate-part-a.md`; `infra/terraform/README.md`; and the code lines replayed in section 14.7.
Updated on 2026-11-18 under work order P13B-B10-DOCS-02 (prose only, no sbt) with the ER per-call timeout, from
service-engineer's `agent-reports/p13b-b6-repair-02-service-engineer-report.md` (B6-REPAIR-02), infra-engineer's
`agent-reports/p13b-b7-follow-06-infra-engineer-report.md` (B7-FOLLOW-06), rag-engineer's
`agent-reports/p13b-b5-repair-03-rag-engineer-report.md` (B5-REPAIR-03) and the current models page
`prompts/models/models-v4.md`. Updated again on 2026-11-18 under work order P13B-B10-DOCS-03 (prose only, no sbt)
with the call-admission reserve and the single-prefix prompt version, from service-engineer's
`agent-reports/p13b-b6-repair-03-04-service-engineer-report.md` (B6-REPAIR-03/04; work orders
`work-orders/P13B-B6-REPAIR-03-service-engineer.md` and `work-orders/P13B-B6-REPAIR-04-service-engineer.md`).
Updated again on 2026-11-18 under work order P13B-B10-DOCS-04 (prose only, no sbt) with the new `models-v4.md`
sha256 after rag-engineer's in-place edit of that page, from `agent-reports/p13b-b5-repair-04-rag-engineer-report.md`
(B5-REPAIR-04). Updated again on 2026-11-18 under work order P13B-B10-DOCS-05 (prose only, no sbt) with the
passing `sbt check` evidence for B6-REPAIR-04 in section 14.5, from the archived logs
`part-b/verification/p13b-b5-repair-04-b6-repair-04-sbt-check.txt` and
`part-b/verification/p13b-b8-repair-01-sbt-check.txt`, the RESUMED entry of `part-b/run-status.md` and
test-engineer's `agent-reports/p13b-b8-repair-01-test-engineer-report.md` (B8-REPAIR-01).

**Nothing in this section has been called live.** No model was called, no label file was read and no metric was
computed: the work used synthetic pairs, the committed `phase4-sample` export and the bundled firewall artifact only
(ER1 VALIDATION RESULTS; B6-ER-01 VALIDATION RESULTS, "Condition 3"). Part B spends $0; the first live model call is
a Phase 14 step under a human approval record (`part-b/run-status.md`, "Cost rule for Part B").

### 14.1 The held-out firewall

- **Artifact.** `modules/entity-resolution/src/main/resources/firewall/adjudication-firewall-split-v7.json`, bundled
  in the module jar, sha256 `5d9c8052983b1b6d9bd477fbd36f66707eeda0cbd7b9f87d2d4ca7218a032caf`, pinned as
  `AdjudicationFirewall.PinnedArtifactSha256`; schema `adjudication-firewall-v1`, code `adjudication-firewall/1`. It
  holds 283 pairs (169 CALIBRATION, 114 HELD_OUT), each row only `pairId`, `endpointKey` and `partition`: no label
  field and no label value (ER1 ARTIFACT; check 14.7).
- **Derived from the frozen split `/7`.** `ReviewCli firewall-artifact-v7` derives it from the frozen manifest
  `docs/agent-runs/phase-13b/verification/split-manifest-v7.json` (file sha256
  `5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb`, pinned as
  `FirewallArtifact.FrozenManifestFileSha256`) and the review queue (sha256
  `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e`); the approval record it checks has sha256
  `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5` (ER1 ARTIFACT and COMMANDS RUN). A test
  recomputes the artifact from the frozen manifest and finds it byte-equal to the bundled one; a tampered artifact is
  refused, also after a content rehash (ER1 TEST RESULTS). The binding is the pinned manifest sha256, not a full split
  verification, which would need the label files (ER1 ASSUMPTIONS 3).
- **Load.** `AdjudicationFirewall.load()` reads only the bundled class-path resource and checks the pinned sha256,
  the schema, `contentSha256`, that the split is FROZEN `entity-work-grouped-split/7`, and the frozen manifest's file
  sha256. It needs no repository, label file, approval record or S3 read, so it works inside the container (ER1 "API
  THAT SERVICE-ENGINEER WILL CALL").
- **Matching rule** (ER1 MATCHING RULE). Rule 1, pair ID: the same `review-pair/v1` pair ID as a gold pair. Rule 2,
  endpoint key: `ek-v1:` + hash32(`adjudication-firewall-endpoint/v1`, task, min endpoint ID, max endpoint ID), over
  the resolver's view IDs, computed by the same `Intake.readQueue` code a production run uses; it catches a gold pair
  under another pair ID, in either orientation, or with a reference spelling that the ID rules normalise. The resolver
  gate applies rule 2 only, because candidates carry no pair ID; Phase 4 pair IDs are `mc-v1:` IDs, so only rule 2
  protects the batch path (ER1-REPAIR-01 VALIDATION RESULTS).
- **Endpoint-key agreement** (review P13B-R9-02, ER1-REPAIR-01): 7 synthetic tests show equal keys on the queue path
  and the Phase 4 export path for DBLP vs OpenAlex and DBLP vs Crossref (RESEARCHER_IDENTITY) and DBLP vs Crossref
  (WORK), with swapped orientation and a URL-prefixed OpenAlex ID. A counts-only run of the real firewall over the
  committed `phase4-sample` printed `[counts-only] phase4-sample: candidatePairs=82 coauthorPairs=370
  endpointKeyMatches: candidate CALIBRATION=1 HELD_OUT=1; coauthor CALIBRATION=0 HELD_OUT=0; gateRefused=1`
  (`part-b/verification/p13b-er1-repair-01-sbt-check.txt` line 769; check 14.7). It shows that rule 2 matches real
  Phase 4 pairs and that the gate refuses the one HELD_OUT match; it does not show that every gold pair would be
  caught, because most gold pairs are not in that 82-pair sample (ER1-REPAIR-01 TEST RESULTS).

### 14.2 HELD_OUT pairs are skipped, never sent to a model

`BoundedAdjudicator.firewalled(cfg, provider, cache, firewall)` checks every pair with the firewall gate first. A
refused pair, or a gate that throws, is `Skipped("HELD_OUT_FIREWALL")` **before any prompt, cache read or provider
call**; the pair stays UNRESOLVED, and the skip is recorded in `adjudications.jsonl` and in the manifest's
`llm.counts`. The firewall descriptor is part of `describe`, so it reaches the configuration digest, the run ID and
the manifest's `llm.provider` (ER1 API section). `ResolveEntry.runInMemory` refuses an adjudicator that is not
firewalled (`ResolveEntry.UnfirewalledRefusal`). Code review round 9 found "no production path where a HELD_OUT gold
pair reaches a model call or cache read" (`part-b/run-status.md`, review round 9 entry; condition 3), and round 10
confirmed that the counts-only run reads only the artifact and the `phase4-sample` files and prints only counts
(round 10 verdict).

Two policy points are Part B gate items for the human (ER1 ASSUMPTIONS 1 and 2, MANUAL ACTION REQUIRED; B6-ER-01
ASSUMPTIONS 1): a production pair counts as a gold pair only when both endpoints match (a pair that shares one
endpoint or a group key with a HELD_OUT pair is admitted); and a HELD_OUT pair is skipped and the run continues,
rather than the whole run being refused.

### 14.3 The ER CLI accepts test doubles only

`ResolveCli --adjudicator` accepts exactly `none`, `double:abstain` and `double:threshold` (`Doubles.Names`); its
path is not firewalled, so a real provider comes only through `BoundedAdjudicator.firewalled`, which the services
batch job uses. Any other name (`provider:anthropic`, `anthropic`, `bedrock`, `claude`, `double:scripted`, and more
than 100 names and near-misses in `ResolveCliDoublesOnlySpec`) exits 2 and writes nothing, with or without
`--llm-policy-override`; the refusal comes before any input is read, and the usage error ends with the
`ResolveCli.AdjudicatorScope` statement (ER1-REPAIR-01 FILES MODIFIED and VALIDATION RESULTS; round 10 R9-03 row;
check 14.7). Section 8 above still describes the doubles.

### 14.4 The `entity-resolution` batch job (services)

- **Command** (B6-ER-01 VALIDATION RESULTS, "The family as built"): `entity-resolution --snapshot <S> --run-id <R>
  [--max-pairs 1..10000, default 100] [--max-seconds 1..86400, default 3600]`, through the batch image's
  `BatchMain`. `--run-id` is the Hadoop run whose Phase 4 export is read, a `run-<32 hex>` ID.
- **Order.** Nothing is built before two checks: the deployed provider check (`llmProvider` anthropic or bedrock,
  else exit 3), which B6-REPAIR-01 item 4 says runs before the firewall refusal ([`rest-api.md`](rest-api.md)
  section 21.1); and the firewall load, which exits 6 (REFUSED) with nothing built, no port call and no model call if
  the firewall does not load (B6-ER-01 WORK ORDER and ErBatchJobSpec item 3).
- **Input:** `s3://<curatedBucket>/curated/hadoop/<S>/<R>/phase4-jsonl/`: `export-manifest.json` (`jsonl-export-v1`,
  from Hadoop's `Phase4JsonlExport`), `selected-works.jsonl`, `match-candidates.jsonl` and `pair-candidates.jsonl` if
  listed; each object at most 64 MiB. The manifest's `inputRunId` must equal `--run-id` and its `datasetSnapshot`
  `--snapshot`, and every file is checked against the manifest's sha256 and line count; any mismatch or a missing file
  exits 6 with nothing written. Coauthor pairs are validated but not resolved (B6-ER-01).
- **Output, create-only, `manifest.json` last:** `s3://<curatedBucket>/curated/entity-resolution/<S>/<erRunId>/`,
  the exact bytes of the resolver's in-memory run, written with `putIfAbsent`, `manifest.json` last; a folder without
  `manifest.json` is incomplete. A key that already holds other bytes exits 6 with nothing overwritten and no
  manifest; a rerun into a finished folder exits 0 with every object Unchanged. The ER run ID is the resolver's,
  derived from the input digest, the adjudicator and firewall descriptors and `decidedAt` (B6-ER-01; storage layout in
  [`storage.md`](storage.md) section 16.1).
- **Exit codes:** 0 OK; 2 usage; 3 configuration, provider check or policies; 4 ports not built or no language model;
  5 transient read or upload failure; 6 firewall, input, resolver or output conflict; 7 timeout; 8 internal
  (B6-ER-01).
- **No producer stages the input yet.** Nothing writes `curated/hadoop/<S>/<R>/phase4-jsonl/` to S3 today, so a live
  run today ends REFUSED (exit 6) at no model cost; who stages it is UNASSIGNED (review P13B-R9-05, a human gate
  item) (B6-ER-01 RISKS; `infra/terraform/README.md` batch image row). **Note, 2026-11-24 (P17-WO-01c): superseded by Phase 15.** The Hadoop step now writes that export (`--export-jsonl-root`, `scripts/run-bounded-pipeline.sh`; `modules/hadoop/README.md`), and A2-r5 and B2 read it on AWS and ended OK ([`experiments.md`](experiments.md) sections 2.1 and 2.2). The paragraph above is Phase 13b history.
- **IAM** (no change to the role): `s3:GetObject` on `curated/hadoop/*` and `curated/entity-resolution/*`,
  `s3:PutObject` on `curated/entity-resolution/*`, `s3:ListBucket` on those prefixes, `secretsmanager:GetSecretValue`
  on the Anthropic secret only, Bedrock only when that provider is chosen; no DynamoDB, S3 Vectors, SQS or Neptune
  (B6-ER-01 "IAM actions"; confirmed by reading in round 10, "ER role IAM").
- **Provenance:** one `batch_run` summary as the last log line, with the static values (snapshot, run ID, input and
  output paths, rule, job and resolver versions) and, after a run, the source export, input and manifest sha256
  values, `decidedAt`, model and prompt versions, client and firewall descriptors, the ER run ID and manifest sha256,
  and counters including `adjudicationCallBudget`, `adjudicationProviderCalls` and `pairsSkippedHeldOutFirewall`
  (B6-ER-01 "Summary provenance", "Summary counters"). The versions in force at B6-ER-01 were `services-er-job/1`,
  `er-resolve-entry/1` and `services-er-adjudicator/2`. P13B-B6-REPAIR-02 bumped them to `services-er-job/2`
  (`EntityResolutionJob.Version`) and `services-er-adjudicator/3` (`LanguageModelAdjudicator.RuleVersion`), and the
  dispatcher to `services-batch-main/3` (`BatchMain.CodeVersion`; new `BatchFamily.argumentProblems` hook, exit 2);
  the summary now also records `adjudicationCallTimeoutMs`, `adjudicationCallTimeoutRule`,
  `adjudicationModelCallsStarted`, `adjudicationCallsNotStarted` and the worst-case counters of section 14.5
  (B6-REPAIR-02 "What changed" items 1, 3 and 4; check 14.7). P13B-B6-REPAIR-03 then bumped the job to
  **`services-er-job/3`** (the call-admission reserve of section 14.5), and P13B-B6-REPAIR-04 bumped the adapter to
  **`services-er-adjudicator/4`** (the single-prefix prompt version below); `services-batch-main/3` is unchanged
  (B6-REPAIR-03/04 "REPAIR-03, what changed" and "REPAIR-04, what changed"; check 14.7).
- **Prompt version: one `sha256:` prefix.** The ER `promptVersion` is now `<id>@sha256:<hex>`, built as
  `s"${prompt.id}@${prompt.sha256}"`, because `PromptSpec.sha256` already returns `sha256:<hex>`. Before
  P13B-B6-REPAIR-04 (review P13B-R12-03) it carried the prefix twice, `<id>@sha256:sha256:<hex>`; the fail-before
  test obtained `rag-er-adjudication-prompt-v1@sha256:sha256:0c72e55b…3978` (B6-REPAIR-03/04 "REPAIR-04, what
  changed"; check 14.7). Because `promptVersion` changed, the ER cache key, the configuration digest and so the ER
  run ID change; nothing persists them yet (B6-REPAIR-03/04 ASSUMPTIONS 2).

### 14.5 Call budget and per-call timeout

- **Budget:** `min(100, --max-pairs)` counted calls, where 100 is the task policies' `llm.maxCalls`; a larger
  `--max-pairs` has no further effect (B6-ER-01 "Call budget" and ASSUMPTIONS 4). Each counted call is one
  `model.complete`, inside which the Anthropic client sends **up to 3 HTTP requests** (1 + `models.maxRetries` 2),
  each of up to 2048 output tokens (adjudication's own budget, which the deployed 16000 cap does not lift) (review
  P13B-R10-01; `prompts/models/models-v4.md`, "Output budgets under the deployed cap"). So at most 100 × 3 × 2048 =
  614400 output tokens per run, with input tokens on top; infra-engineer prices that at $0.31 of output at the
  `model-price-table/2` Haiku output rate (`infra/terraform/README.md` batch image row; a calculation, not a
  measurement). A request abandoned at the per-call timeout may still be billed (review P13B-R10-01, fix (c)).
- **Per-call timeout: rule `services-er-call-timeout/1`, 435 s at the deployed settings.** Human decision of
  2026-11-18 on review P13B-R10-01, verbatim "Derive from model budget (Recommended)"
  (`work-orders/P13B-B6-REPAIR-02-service-engineer.md`; `part-b/run-status.md`, R10-01 decision). service-engineer's
  `ErCallTimeout` derives the per-call timeout of a live adjudication (`anthropic` or `bedrock`; the local provider
  keeps the policy's `timeoutMillis`, section 8) as `(1 + maxRetries) × (requestTimeoutMs + 10000) + Σ max(20000,
  backoff) + 5000` ms, the sum taken over each retry. The 10000 covers connect time beyond `requestTimeoutMs`, 20000
  is the longest `retry-after` the client honours, and 5000 is a safety margin. At the deployed settings
  (`models.requestTimeoutMs` 120000, `models.maxRetries` 2, the default) that is 3 × 130000 + 2 × 20000 + 5000 =
  **435000 ms (435 s)** (B6-REPAIR-02 "The rule" and "Derived values"; `prompts/models/models-v4.md`, "Time bounds at
  the deployed values"; check 14.7). By code reading and offline tests only; not run live.
- **`--max-seconds` floor: at least 495, or the job exits 2.** One 435 s call plus a 60 s reserve for reading the
  input, resolving and uploading gives 495 s. A smaller `--max-seconds` exits **2 (USAGE)** after the configuration
  loads and before the firewall check, so no client is built, no input is read and no model call is made; the
  default 3600 passes (B6-REPAIR-02 "What changed" item 2). `scripts/run-batch-task.sh` refuses such a run before any
  AWS call: for `entity-resolution`, `--max-minutes` must be at least **11** (BatchMain then gets 540 s appended)
  and a given `--max-seconds` at least 495 (B7-FOLLOW-06 "The floor"; `scripts/README.md`, `run-batch-task.sh`
  section; check 14.7). The script constants hold only for the deployed settings (`requestTimeoutMs` 120000,
  `maxRetries` 2) and must change with them (B7-FOLLOW-06 RISKS; `infra/terraform/README.md`, "Model output budget"
  row).
- **No call is started that cannot finish.** Right before each model call the job sends no request if the job
  thread has been interrupted (`--max-seconds` passed) or if less job time is left than one call's timeout plus the
  60 s reserve (435 + 60 = **495 s** at the deployed settings; in code `leftMs >= callTimeoutMs +
  ErCallTimeout.ReserveMs`, 435000 + 60000 = 495000 ms). Such a pair fails closed as `LLM_UNAVAILABLE: not started`
  and still uses one slot of the call budget; the counters `adjudicationModelCallsStarted` and
  `adjudicationCallsNotStarted` count it, and the refusal reason names the reserve (B6-REPAIR-02 "What changed" item
  3 and ASSUMPTIONS 5; B6-REPAIR-03/04 "REPAIR-03, what changed"). The reserve in the admission rule is
  P13B-B6-REPAIR-03, review P13B-R11-01, on the human's decision "Fix it now (Recommended)"
  (`work-orders/P13B-B6-REPAIR-03-service-engineer.md`; `part-b/run-status.md`, R11-01 decision); before it, a call
  could start with only one call's timeout (435 s) left. The simulated-clock boundary test, run with `--max-seconds
  495`, starts 0 calls with 494999 ms left (`adjudicationCallsNotStarted` 3) and 3 calls with exactly 495000 ms left;
  fail-before, with the job unchanged, it obtained 3 calls where 0 were expected (B6-REPAIR-03/04 "REPAIR-03, what
  changed"). At 435 s per call, 100 calls do not fit in a 3600 s run; the job stops starting calls instead
  (B6-REPAIR-02 RISKS, "Wall-clock bound").
- **At the exact floor no call starts.** Because the admission need (495 s) equals the `--max-seconds` floor, a run
  at exactly `--max-seconds 495` will in practice start no model call: some milliseconds pass before the first call.
  It ends exit 0 with every pair `LLM_UNAVAILABLE: not started` (B6-REPAIR-03/04 ASSUMPTIONS 3; the floor
  `minMaxSeconds` stays 495 per the work order). The script floor `--max-minutes 11` gives BatchMain 540 s, which
  leaves about 45 s (540 − 495) for reading the input before the first call (B6-REPAIR-03/04 ASSUMPTIONS 3). By code
  reading and offline tests only; not run live.
- **Worst case per 100 counted calls: 300 HTTP requests and 614,400 output tokens** (100 × 3 requests of up to 2048
  output tokens each), with input tokens on top. The summary carries them as `adjudicationWorstCaseRequests` 300 and
  `adjudicationWorstCaseOutputTokens` 614400 (B6-REPAIR-02 "Derived values"; `prompts/models/models-v4.md`, "Time
  bounds at the deployed values").
- **A call abandoned at the bound may still be billed** (B6-REPAIR-02 "Billed calls and the cost log"; by code
  reading, not tested). This should happen only if a response body stalls after its headers arrive or the host
  stalls. The ER module records `LLM_TIMEOUT` and cancels without interrupting, so the HTTP request keeps running in
  the background and may be billed; any `model_call` line written after the run's `GatedLog` closes is dropped.
  Whether the JDK HTTP client cancels an interrupted request on the server side was not verified.
- **Where the value is recorded.** The adapter's name ends with `;callTimeoutMs=435000;services-er-call-timeout/1`,
  and that string reaches the ER manifest (`llm.provider`, `llm.descriptor`), the configuration digest and the ER run
  ID; the summary records `adjudicationCallTimeoutMs` and `adjudicationCallTimeoutRule` (B6-REPAIR-02 "What changed"
  items 1 and 4). The ER manifest's `policies.<task>.llm.timeoutMillis` still shows the policy value 10000
  (B6-REPAIR-02 RISKS).
- **Version bumps:** `services-er-adjudicator/3`, `services-er-job/2`, `services-batch-main/3` at B6-REPAIR-02;
  now `services-er-adjudicator/4`, `services-er-job/3`, `services-batch-main/3` after B6-REPAIR-03/04 (section 14.4;
  check 14.7). `ErCallTimeout.RuleVersion` stays `services-er-call-timeout/1` (B6-REPAIR-03/04 "REPAIR-03, what
  changed").
- **Current models page: `prompts/models/models-v4.md`.** It replaces the `models-v3.md` ER bullet ("no job
  deadline", "9 × 120 s"), which review P13B-R10-01 found wrong; `models-v3.md` and `models-v2.md` are kept unchanged
  as history (B5-REPAIR-03 "What v4 changes" and "Pins"; check 14.7). rag-engineer then edited v4 in place, before
  it was first committed, under P13B-B5-REPAIR-04: its ER bullet now states the admission rule of
  `services-er-job/3` (435 s + 60 s = 495 s left), that no call starts in practice at exactly `--max-seconds 495`,
  the `--max-minutes 11` floor giving 540 s and so 45 s for reading the input, and the versions
  `services-er-job/3` and `services-er-adjudicator/4` with the single-prefix `promptVersion`; v3 and v2 are
  unchanged (B5-REPAIR-04 "Changes to `models-v4.md`"). That changed the page's sha256 (check 14.7).
- **Test evidence** (agent-run, not re-run here): services 213 tests, 0 failed, and `sbt -batch check` exit 0
  (`part-b/verification/p13b-b6-repair-02-sbt-check.txt` line 3011 "Passed: Total 213, Failed 0" and line 3014
  "[success] Total time: 1484 s"); B7-FOLLOW-06's script tests passed 99 checks in `test-run-batch-task.sh` and
  killed 42 of 42 mutants (B7-FOLLOW-06 TEST RESULTS). For B6-REPAIR-03: `sbt -batch check` exit 0, services 214
  tests, 0 failed (log copy `modules/services/target/p13b-b6-repair-03/sbt-check.log`, a build directory, not
  archived evidence). For B6-REPAIR-04: `services/test` passed 215, 0 failed, but service-engineer's own
  `sbt -batch check` exited 1 because the disk filled up ("No space left on device") (B6-REPAIR-03/04 TEST RESULTS
  and BLOCKED-ON EVIDENCE). **A later full `sbt check` covers B6-REPAIR-04.** It ran on the tree that holds both
  B6-REPAIR-04 and B5-REPAIR-04, started at 18:17:57 and exited 0 at 18:42:02 on 2026-11-18
  (`part-b/verification/p13b-b5-repair-04-b6-repair-04-sbt-check.txt` line 3042 "[success] Total time: 1444 s
  (0:24:04.0), completed Nov 18, 2026, 6:42:02 PM"). Services passed 215 (line 3037 "Passed: Total 215, Failed 0")
  and rag 399 (line 3039 "Passed: Total 399, Failed 0"); every module line (3033 to 3041) shows Failed 0, and the
  meta-build passed 127 (line 3049). The module names come from the run log, because the log lines carry totals
  only (`part-b/run-status.md`, RESUMED entry: "core 977, storageApi 69, hadoop 101, spark 299, storage 323, rag
  399, services 215, entityResolution 814 (1 skipped), adversarial 1315, all Failed 0"). **No Part B agent started
  that run:** another Claude process on this machine did, not this session, and the orchestrator archived its log
  and let it stand as the check for B5-REPAIR-04 and B6-REPAIR-04 (`part-b/run-status.md`, RESUMED entry; the
  orchestrator note at the top of `agent-reports/p13b-b5-repair-04-rag-engineer-report.md`). test-engineer's later
  `sbt -batch check` under P13B-B8-REPAIR-01 also covers this tree: exit 0 at 19:27:59, every module Failed 0, and
  adversarial 1317 (`part-b/verification/p13b-b8-repair-01-sbt-check.txt` line 3048 "Passed: Total 1317, Failed 0"
  and line 3049 "[success] Total time: 1464 s (0:24:24.0), completed Nov 18, 2026, 7:27:59 PM";
  `agent-reports/p13b-b8-repair-01-test-engineer-report.md` TEST RESULTS and BLOCKED-ON EVIDENCE). Neither is the
  B10 check of record, which the orchestrator runs on the final tree.

### 14.6 The held-out evaluation stays one separate, later run

Nothing in Part B evaluates the held-out set. The human's decision H1, "Freeze now, evaluate once later
(Recommended)", stands: `evaluate-held-out` runs once, for the final configuration fixed from CALIBRATION only, after
Part B, and never again after a policy, prompt or threshold change without a new human record (`human-gate-part-a.md`,
item 1; `run-status.md`, "Human decisions 2026-11-17"). The firewall only keeps HELD_OUT pairs away from the model;
it computes no metric.

### 14.7 Tests and read-only checks

- Module totals: entityResolution 786 → 803 (ER1) → 814 (ER1-REPAIR-01), 1 skipped each time; services 194 → 203
  (B6-ER-01). The ER1-REPAIR-01 gate log shows services "Passed: Total 203" (line 3006), entityResolution "Passed:
  Total 814, ... Skipped 1" (line 3010) and `[success] Total time: 1419 s` (line 3013)
  (`part-b/verification/p13b-er1-repair-01-sbt-check.txt`).
- ER1 has no mutation fail-before: the temporary edit was denied by the permission classifier and not retried (ER1
  RISKS). The firewall mutants are test-engineer's B8 item 9 (review R9-06; round 10 open list).

Replayed by `documentation-engineer` on 2026-11-18 against the uncommitted working tree, one plain command each,
with the absolute form of each path (no `cd`); every command exited 0 and printed the lines shown (paths shown
relative to the repository root). The whole block was replayed again under P13B-B10-DOCS-03, after B6-REPAIR-03/04;
the `ErCallTimeout` lines moved (42-46 to 44-48), the adapter and job versions changed, and the `promptVersion`,
`Hashing.scala` and `needMs` lines are new. Under P13B-B10-DOCS-04 the `models-v4.md` sha256 line was replayed again
after B5-REPAIR-04 (it changed from `a2e16c29…cd44`), and the `PromptFilesSpec` pin line is new.

```bash
shasum -a 256 modules/entity-resolution/src/main/resources/firewall/adjudication-firewall-split-v7.json docs/agent-runs/phase-13b/verification/split-manifest-v7.json
# 5d9c8052983b1b6d9bd477fbd36f66707eeda0cbd7b9f87d2d4ca7218a032caf  modules/entity-resolution/src/main/resources/firewall/adjudication-firewall-split-v7.json
# 5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb  docs/agent-runs/phase-13b/verification/split-manifest-v7.json
grep -n -E "val PinnedArtifactSha256|val FrozenManifestFileSha256" modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/AdjudicationFirewall.scala
# 68:  val FrozenManifestFileSha256 = "5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb"
# 418:  val PinnedArtifactSha256 = "5d9c8052983b1b6d9bd477fbd36f66707eeda0cbd7b9f87d2d4ca7218a032caf"
grep -n "val Names" modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/adjudicate/Adjudication.scala
# 478:  val Names: Vector[String] = Vector("none", "double:abstain", "double:threshold")
grep -n -F "[counts-only]" docs/agent-runs/phase-13b/part-b/verification/p13b-er1-repair-01-sbt-check.txt
# 769:[counts-only] phase4-sample: candidatePairs=82 coauthorPairs=370 endpointKeyMatches: candidate CALIBRATION=1 HELD_OUT=1; coauthor CALIBRATION=0 HELD_OUT=0; gateRefused=1
grep -n "val RuleVersion\|val PerRequestOverheadMs\|val MarginMs\|val ReserveMs" modules/services/src/main/scala/org/scholarchain/services/er/ErCallTimeout.scala
# 44:  val RuleVersion: String = "services-er-call-timeout/1"
# 46:  val PerRequestOverheadMs: Long = 10000L
# 47:  val MarginMs: Long = 5000L
# 48:  val ReserveMs: Long = 60000L
grep -n "val RuleVersion: String" modules/services/src/main/scala/org/scholarchain/services/er/LanguageModelAdjudicator.scala
# 43:  val RuleVersion: String = "services-er-adjudicator/4"
grep -n "def promptVersion" modules/services/src/main/scala/org/scholarchain/services/er/LanguageModelAdjudicator.scala
# 46:  def promptVersion(prompt: PromptSpec): String = s"${prompt.id}@${prompt.sha256}"
grep -n -F "\"sha256:\" + hex(digest)" modules/core/src/main/scala/org/scholarchain/core/Hashing.scala
# 50:    "sha256:" + hex(digest)
grep -n "val Version: String = \"services-er-job" modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala
# 590:  val Version: String = "services-er-job/3"
grep -n "val needMs" modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala
# 272:              val needMs = b.callTimeoutMs.toLong + ErCallTimeout.ReserveMs
grep -n "val CodeVersion: String" modules/services/src/main/scala/org/scholarchain/services/batch/BatchMain.scala
# 354:  val CodeVersion: String = "services-batch-main/3"
grep -n "^readonly ER_" scripts/run-batch-task.sh
# 124:readonly ER_POLICY_MAX_CALLS=100
# 125:readonly ER_DEFAULT_MAX_PAIRS=100
# 126:readonly ER_MAX_OUTPUT_TOKENS=2048
# 130:readonly ER_HTTP_REQUESTS_PER_CALL=3
# 140:readonly ER_CALL_TIMEOUT_SECONDS=435
# 141:readonly ER_MIN_BATCH_MAX_SECONDS=495
# 144:readonly ER_MIN_MAX_MINUTES=$(((ER_MIN_BATCH_MAX_SECONDS + STOP_MARGIN_SECONDS + 59) / 60))
shasum -a 256 prompts/models/models-v4.md
# e0399dcd7acc60e282550955611407fa3b0d918734a38e23c38a4e74bd22ab54  prompts/models/models-v4.md
grep -n -F "\"prompts/models/models-v4.md\" ->" modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala
# 382:    "prompts/models/models-v4.md" -> "e0399dcd7acc60e282550955611407fa3b0d918734a38e23c38a4e74bd22ab54",
```

Six commands were added under P13B-B10-DOCS-02 (`ErCallTimeout`, the adjudicator, job and `BatchMain` versions, the
`ER_` constants in `run-batch-task.sh`, and the `models-v4.md` sha256), three under P13B-B10-DOCS-03
(`promptVersion`, `Hashing.scala`, `needMs`) and one under P13B-B10-DOCS-04 (the `PromptFilesSpec` pin). The line
numbers they print are those of the working tree on 2026-11-18 and may move; the text cites the names (`ErCallTimeout.RuleVersion`,
`LanguageModelAdjudicator.RuleVersion`, `EntityResolutionJob.Version`, `BatchMain.CodeVersion`), not the lines. The
`models-v4.md` sha256 equals the pin in `PromptFilesSpec`'s `currentPins` (the last command above), as rag-engineer
reports after the in-place edit (B5-REPAIR-04 "Result"); the earlier pin `a2e16c29…cd44` (B5-REPAIR-03 "Pins") no
longer holds.
