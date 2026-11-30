# Runtime collaboration-analysis workflow (Phase 9)

**Status: UPDATE PASS 9 (P9-WO-03, the final pass), not reviewed.** Written by `documentation-engineer` on
2026-11-15 (local time, UTC-6; the logs record UTC times on 2026-11-15), prose only. It brings update pass 8
([pass8]) to the state after code review round 6 ([review6]) and the human's decision after round 6 ("Accept, go
to gate", [run-status] "Decision after code review round 6"). No code, test or prompt file changed after pass 8
(the work order of this pass; check G); the new evidence is the round 6 review and that run-status entry (checks
Y and AH). Pass 8 brought pass 7 ([pass7]) to the state after code review round 5 ([review5]), the human's "Fix
R5-1", repair 19 ([rep19]) and repair 20 ([rep20]; [v20]). Pass 7 replaced pass 6 ([pass6]), which replaced pass
5 ([pass5]), which replaced pass 4 ([pass4]), which replaced pass 3 ([pass3]), which replaced the final pass of
17:28 local (2026-11-14) that code review round 1 found stale ([review] finding 3). No sbt was run for this
document ([run-status] "Scope applied": "Only one agent runs sbt at a time").

- **Gate claims.** None. code-reviewer and the human decide the Phase 9 gate ([prompt] "Gate"; [assign] P9-WO-04).
  Code review round 6: "APPROVE WITH CONDITIONS", "No HIGH or MEDIUM", and "Code review returns APPROVE" stands
  at APPROVE WITH CONDITIONS ([review6] verdict, section 7). The human answered "Accept, go to gate" in chat; the
  effect is "to be recorded by the human in `human-gate.md`; this entry is not the gate record" ([run-status]
  "Decision after code review round 6"). No `human-gate.md` existed when this pass was written (check AH), so
  nothing here is ratified by this document. The human has since recorded the gate in
  `agent-runs/phase-09/human-gate.md` ("ACCEPT WITH CONDITIONS", dated 2026-11-15), and check AH now finds that
  file. Under P10-WO-04, for Phase 9 gate condition 4 ("update it in the next docs pass (wording only)"), this
  document was reworded in four places, each about the human-gate record only: this sentence; the "Still to run
  before the human gate" paragraph of section 18; the pass description at the start of section 20 (the sentence
  on check AH); and the header comment of check AH. The same work changed one expected line of check AH (the
  `human-gate` count, 0 to 1) and added the dated replay notes at the end of section 20. Nothing else changed.
- **State described.** The code and prompts after repair 19 (rag-engineer, the last code change: the partitive
  own phrase up to the next verb or clause boundary, a pronoun directly after a copular "of" in the own phrase,
  and "write", "wrote", "written" in the question vocabulary; `rag-question-coverage/9`, `rag-workflow/10`)
  ([rep19]; section 7.4), and the adversarial tests after repair 20 (test-engineer: the R06-0 pin, its own R20-1
  to R20-6 cases, and one shared refusal check `P9Kit.PersonRefusal` for R14, R16, R18 and R20) ([rep20];
  [p9r20spec]; section 1.1). Phase 11 repair 13 changed the rag code, prompts and schemas after this state
  (section 0).
- **Gate run of record: repair 20.** test-engineer's full `sbt check` of the current tree ends
  `SBT_CHECK_EXIT=0`: rag 267, adversarial 1176, meta-build `VersionLedgerSpec` 93, "Recorded passing gate" once
  ([v20]; [rep20] header and TEST RESULTS; section 1.1). The previous passing full check is repair 18 ([v18];
  [rep18]), which checked the repair 17 tree. The repair 18 report was saved after pass 7 ran (D22, now
  resolved).
- **Sources.** Every statement cites a work order, a human decision, an agent report, a review, a saved log or
  results file, or the code, prompt or schema file it describes. Values computed here from recorded values are
  marked **derived**. Statements made only by reading code (not shown by a test or a report) are marked **by code
  reading**.
- **Where code, report and evidence disagree**, all sides are cited and none is chosen (section 16).
- **"Closed" means "reported fixed".** A finding listed as closed was reported fixed by its owner, with its test
  passing in the cited log. Code review round 2 closed round 1 findings 1, 2 and 4 to 11 ([review2] section 1).
  Code review round 3 closed round 2 N1 to N6 (N1 and N2 "as the human decided") and round 1 finding 3 (this
  document) "except one LOW mislabel (R3-2)", which pass 5 corrected ([review3] verdict, sections 1 and 2;
  section 16, D15). Code review round 4 closed R3-1 to R3-5 (R3-1 "as decided") and round 3 conditions 1, 2, 3
  and 5, and raised R4-1 to R4-5 ([review4] sections 1 and 2). Code review round 5 closed R4-1 to R4-5 ("R4-1..R4-5
  all CLOSED") and raised R5-1 (LOW) and R5-2 to R5-4 (INFO) ([review5] verdict, sections 1 and 3). Code review
  round 6 reviewed repairs 19 and 20 and pass 8, closed R5-1 to R5-4 ("R5-1..R5-4 CLOSED") and raised R6-1 to R6-4
  (LOW) and R6-5 (INFO) ([review6] verdict, sections 1 and 3). This pass (9) is prose only and is not re-reviewed:
  "round 7 only if code or tests change" ([review6] NEXT GATE), "so none is scheduled" ([run-status] "Decision
  after code review round 6").
- **Nothing here runs on AWS.** Every result is over in-memory fakes with the deterministic local model
  (section 5). There is no Bedrock, Neptune or S3 Vectors call (section 2).
- **Phase 11 update (P11-REPAIR-13, finding P11-R1-12; uncommitted working tree).** rag now treats a flagged
  merge as an uncertain identity. A flagged merge is a `researcher-resolution-v2` LINKED record whose merge
  spans a pair the entity resolver rejected. Several versions moved with this change: `rag-workflow/11`,
  `rag-identity-resolution/3`, `rag-ranking/3`, `rag-claim-render/4`, `rag-claim-verifier/6`,
  `rag-evidence-fact-v4`, `rag-synthesis-input-v4` and `rag-synthesis-prompt-v7`. Section 0 describes the
  change. It was written by `documentation-engineer` on 2026-11-16 under work order P11-REPAIR-DOCS-3 (prose
  only, no sbt). Sections 1 to 20 still describe the Phase 9 state. Where a Phase 11 change makes one of their
  statements no longer current, the statement is kept as history and points to section 0. This document
  makes no Phase 11 gate claim. (Since Phase 14 the synthesis prompt is `rag-synthesis-prompt-v8`: see the
  Phase 14 update below.)
- **Phase 11 update (P11-REPAIR-01, -15 and -16; uncommitted working tree).** A failed language-model call or a
  failed port call now gives only a fixed code and a fixed text, never the provider's or the store's message:
  `ModelFailure` and `rag-model-failure/1` (P11-REPAIR-01, findings P11-R1-01 and P11-R1-02), fixed object-store
  texts (P11-REPAIR-15, P11-R08-3d-2), and `PortFaults`, `SemanticFailure` and `rag-port-failure/1`
  (P11-REPAIR-16). Section 0A describes them. It was written by `documentation-engineer` on 2026-11-16 under
  work order P11-REPAIR-DOCS-4 (prose only, no sbt). Sections 3, 4, 5.2, 6.3 and 13 point to it where the
  failure text they describe changed.
- **Phase 11 update (P11-REPAIR-18, code repair round 2; uncommitted working tree).** Violation codes are enforced
  per call through `ViolationCodes.Vocabulary`, `rag-port-failure/1` also covers graph `TIMEOUT_OR_FAILURE` texts
  and the storage-fault texts of rejected semantic hits, and `GraphCallRunner` keeps one atomic state per call
  (section 0A.5). Written by `documentation-engineer` on 2026-11-16 under work order P11-REPAIR-DOCS-5 (prose
  only, no sbt). **Phase 11 full run:** the orchestrator's P11-WO-05 passed (`SBT_CHECK_EXIT=0`) before code
  repair round 2, and P11-WO-06 passed before code repair round 3 (section 0A.4, "Full run"; docs review
  P11-D1-06, [p11drev1]). **P11-WO-07 is the run of record for Phase 11:** the full `sbt check` on the final code
  tree, after code repair round 3, ended `SBT_CHECK_EXIT=0` ([p11wo07] line 2538) with rag "Passed: Total 319,
  Failed 0" (line 2521) and the adversarial "Passed: Total 1267, Failed 0" (line 2522); 4,105 tests, 0 failed
  ([p11rs] row P11-WO-07; section 0A.4, "Full run"). P11-WO-05 and P11-WO-06 predate later repairs. The "Gate run
  of record" bullet above is the Phase 9 run.
- **Phase 13b Part B update (P13B-B10-DOCS, 2026-11-18; uncommitted working tree).** The workflow can now be run
  over live clients: the Anthropic, Voyage and Bedrock clients behind `ModelClients`, a client descriptor in the
  audit (`rag-query-audit-v2`) and in the run ID, and the deployed storage adapters behind `LiveClients`. Section 0B
  summarises what changed for the runtime and points to the models page and to [`storage.md`](storage.md) section 16
  (`storage-loader/10`, live adapters). **Nothing has been called live yet:** Part B is tested offline only, against
  local stubs on 127.0.0.1, at $0; the first live calls are Phase 14 ([p13bstatus] "Cost rule for Part B";
  [models4] "Nothing on this page has been verified against a live endpoint"). The bullet "Nothing here runs on AWS"
  above stays true of every result in this document. Written by `documentation-engineer` under work order
  P13B-B10-DOCS (prose only, no sbt). No gate claim.
- **Phase 14 update (P14-WO-02 and P14-WO-04; uncommitted working tree).** The runtime now sends the planner
  prompt `rag-planner-prompt-v2` ([pplan2]) and the synthesis prompt `rag-synthesis-prompt-v8` ([psyn8])
  ([prompts] `Prompts.Planner`, `Prompts.Synthesis`; [p14rep02] CHANGES; [p14rep04] FILES CREATED). v2 is v1
  plus a rule 9 that states the whole output format `rag-plan-output-v1`; v8 is v7 with rule 3 naming the real
  assertion keys and a new rule 11 that states the whole output format `rag-synthesis-output-v1` (the change
  notes in each file's header). No input or output format version changed. `rag-planner-prompt-v1` and
  `rag-synthesis-prompt-v7` are kept unchanged as history, with their file sha256 pinned ([pfspec] tests
  "P14-WO-02: the planner prompt v1 is kept unchanged as history" and "P14-WO-04: the synthesis prompt v7 is
  kept unchanged as history"). Statements below that name planner v1 or synthesis v7 as current describe Phase 9
  or Phase 11 and are kept as history; section 6.1 lists the current files and hashes. Written by
  `documentation-engineer` on 2026-11-19 under work order P14-WO-06 (prose only, no sbt). No gate claim.

Related documents: [`graph-analytics.md`](graph-analytics.md) (the Spark metrics, paths, communities and bridges
the runtime reads), [`storage.md`](storage.md) (the tables, indexes and the read contract, section 5.5) and
[`embeddings.md`](embeddings.md) (the embedding templates and the semantic-context format, sections 8 to 13).

**Words used.**

- "Local model" means `LocalLanguageModel`, model ID
  `local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4` ([local]
  `LocalLanguageModel.ModelId`). Until repair 07 the ID was `local.scholarchain-deterministic-lm-v1` ([rep07]
  item 7). It is not a language model: it applies fixed keyword rules to the structured input ([local] object
  comment).
- "Fakes" means rag's in-memory test ports `TemplateGraph`, `MemoryKeyValueStore` and `ScriptedModel`
  ([fakes]; [r01] FILES CREATED).
- "The sample" means the vendored Phase 7 sample, run `run-9e35908d2405e70f02d7e11b7fb56137`, snapshot
  `snapshot-2026-11-05`, in [`modules/rag/src/test/resources/fixtures/p7-wo-02b/`][fixtures] ([r01]
  VALIDATION RESULTS; [spot] header).
- "Repair 01" to "repair 20" are the Phase 9 repair passes: rag-engineer ran the odd ones (01, 03, 05, 07, 09,
  11, 13, 15, 17, 19) and test-engineer the even ones (02, 04, 06, 08, 10, 12, 14, 16, 18, 20) ([run-status]
  "Orchestrator notes" and the routing after round 3, after repair 14, after round 4 and after round 5). Finding
  IDs `P9-Fnn` are test-engineer's ([wo02] "Findings"; [rep02], [rep04], [rep06], [rep08] "New findings" or
  "Findings").
- "Review finding N" means finding N of code review round 1 ([review]). "N1" to "N6" are the findings of code
  review round 2 ([review2] section 2). "R3-1" to "R3-5" are the findings of code review round 3 ([review3]
  section 3), "R4-1" to "R4-5" those of round 4 ([review4] section 2), "R5-1" to "R5-4" those of round 5
  ([review5] section 3), and "R6-1" to "R6-5" those of round 6 ([review6] section 3): R6-1 (LOW), `copularOf`
  treats any "of" as opening the own phrase, so "by the number of their …" is refused; R6-2 (LOW), R5-3 widens
  `/6` residual (1) to "write"-phrased questions ("What does he write about?"); R6-3 (LOW), the clause-boundary
  terms of `partitive` and `copularOf` are not decisive in any test; R6-4 (LOW, the grade of the R20-6 residual),
  a population noun inside the own phrase ("members of their group") is answered as the window-wide ranking;
  R6-5 (INFO), R14 and R16 take the expected scope from the code under test. "R14-1" to "R14-4" are the cases of test-engineer's `P9Repair14Spec` ([rep14];
  [p9r14spec]), "R16-1" and "R16-2" those of `P9Repair16Spec` ([p9r16spec]), "R18-1" to "R18-5" those of
  `P9Repair18Spec` ([rep18]; [p9r18spec]), and "R20-1" to "R20-6" those of `P9Repair20Spec` ([rep20];
  [p9r20spec]).
- "The services module has no tests." `modules/services` holds no Scala file in Phase 9, only two `.gitkeep`
  files (check AB). The `Passed: Total 93` line of a full check is the project meta-build's `VersionLedgerSpec`,
  run in a separate sbt start ("loading settings for project project"), not services ([review3] R3-2; check AB).
- "Passes in [vNN]" for a named test means: the test exists under that name in the cited spec file, and its
  suite finished with 0 failed in that log. The logs do not print the names of passing tests, only each suite's
  totals (section 20, check F). Unless a section names another log, counters, line numbers and "passes in"
  statements cite the run of record [v20]. Pass 7 cited [v18]; pass 8 moved each such citation to the [v20]
  line with the same content after normalising the run tag, paths and version names (**derived**, check AG; the
  only changed counters are listed in section 1.1).

## Contents

0. Phase 11 update: flagged merges are uncertain identities (P11-REPAIR-13)
0A. Phase 11 update: fixed failure codes and texts (P11-REPAIR-01, -15 and -16)
0B. Phase 13b Part B update: live clients (P13B-B4, -B5, -B6)
1. Evidence
2. Scope and human decisions
3. Entry point and ports
4. The ten stages
5. Language-model port and the deterministic local model
6. Prompt, schema and rule versions
7. Allowed plan operations and how question text maps to them
8. Identity resolution and abstention
9. Graph query templates and ranking rules
10. Read contract
11. Graph evidence and semantic context are kept apart
12. Claim verification, canonical rendering and the safe-text rule
13. Audit record and write order
14. Budgets, bounds and retry
15. Known failure modes
16. Disagreements between code, reports and evidence
17. Benchmark results
18. Open items for the human gate
19. Not measured
20. Read-only checks replayed by `documentation-engineer`

## 0. Phase 11 update: flagged merges are uncertain identities (P11-REPAIR-13)

Written by `documentation-engineer` on 2026-11-16 under work order P11-REPAIR-DOCS-3 (prose only, no sbt).

**Scope.** This section covers rag-engineer's P11-REPAIR-13 only ([p11rep13]). It does not describe the
earlier Phase 11 rag repair P11-REPAIR-01 ([p11rep01]: `rag-model-failure/1` and `chunking-v2`; for the latter
see [`embeddings.md`](embeddings.md)). Section 0A, added under P11-REPAIR-DOCS-4, describes `rag-model-failure/1`.
Line numbers refer to the uncommitted Phase 11 tree, read on 2026-11-16.

**Sources.**

- the Phase 11 run status ([p11rs]) and the rag-engineer report ([p11rep13]);
- the P11-REPAIR-13 logs [p11b13], [p11g13] and [p11ga13];
- the code: [resolver], [facts], [render], [cv], [wf], [settings] and [prompts];
- the files [psyn7], [ef4] and [si4].

### 0.1 Human decisions

From [p11rs]. Each answer is the human's selected button label, verbatim.

- **P11-R1-12** (a transitive merge across a score-rejected pair): "Flag it (Recommended)".
  - The resolver flags the LINKED links of a cluster that contains a REJECTED pair, without changing the
    clustering ([`entity-resolution.md`](entity-resolution.md), section 6a).
- **"Carry it through (Recommended)"**.
  - domain-engineer adds the field to the analytics resolution contract (`researcher-resolution-v2`,
    `rejectedPairDecisionIds`), and Spark sets it ([`graph-analytics.md`](graph-analytics.md), section 16).
  - The orchestrator's scope note on the P11-REPAIR-13 row: rag was "routed as part of 'Carry it through'
    because rag consumes the analytics tables the decision names" ([p11rs]).
- **"Abstain (Recommended)"** (2026-11-16, asked after P11-REPAIR-13): "A question that names a flagged-merge
  researcher abstains with candidates, the reason and the rejected decision IDs, as for UNRESOLVED and
  CONFLICT" ([p11rs]).
  - This is the behaviour that P11-REPAIR-13 implemented and left to the human as its "DECISION FOR THE
    HUMAN" ([p11rep13]).
  - The other option was to answer RESOLVED with confidence 0.5 and a marked answer, as a policy change
    `rag-identity-resolution/4`. It was not chosen.

### 0.2 Which identities count as flagged merges

rag reads `researcher-resolution` items through the read contract (section 10). The loader stores each line
verbatim, so a v2 item carries `rejectedPairDecisionIds` ([`storage.md`](storage.md), section 6.2).

- **Flagged merge.** A record is a flagged merge when `ResearcherResolution.isFlaggedMerge` holds: the status is
  LINKED and `rejectedPairDecisionIds` is non-empty.
- **The usable-identity rule.** An identity is usable (resolved) only when its status is `LINKED` or `UNLINKED`
  **and** it is not a flagged merge (`RankEntry.resolved`, [facts] lines 148 to 149). A flagged merge is
  therefore handled like `UNRESOLVED` and `CONFLICT`.
- **Not assessed** (`MergeUncertainty.NotAssessed`, [facts] lines 60 to 61): a `researcher-resolution-v1`
  record, a node that is not LINKED, and no run-scoped record. These cases behave as under `/2` ([resolver] class
  comment).
- **Assessed, not flagged.** An assessed but unflagged v2 record is not "not assessed": `MergeUncertainty.of`
  gives it `assessed` = true with no reasons and no decision IDs ([facts] lines 63 to 75). It also behaves as
  under `/2` (section 0.7, "Effect on outputs"). (Corrected in P11-REPAIR-DOCS-5, docs review P11-D1-07,
  [p11drev1]: this case used to be listed under "Not assessed".)

### 0.3 Identity resolution (`rag-identity-resolution/3`)

**Named in the question.** Exactly one candidate scores 1.0 and its identity is a flagged merge.

- The decision is `IDENTITY_UNCERTAIN` ([resolver] lines 213 to 219), and the workflow abstains with the
  candidates, as for `UNRESOLVED` and `CONFLICT` (section 8.2).
- The reason, as the report gives it: "the matching researcher's identity is a flagged merge (resolution
  status LINKED; CLUSTER_CONTAINS_REJECTED_PAIR: rejected decisions rd-v1:..., rd-v1:...)". The decision list is
  `MergeUncertainty.describe`, which adds "and N more" when the list was cut ([facts] lines 82 to 88).
- The candidate line adds ", flagged merge CLUSTER_CONTAINS_REJECTED_PAIR: rejected decisions ..." ([wf]
  lines 984 to 988, read on 2026-11-16 after P11-REPAIR-18; corrected in P11-REPAIR-DOCS-5, docs review P11-D1-05,
  [p11drev1]: the earlier "953 to 956" was the end of `claim`).
- The candidate claim reads "... may refer to NAME (ID, identity unresolved)." ([p11rep13] AFTER).

**Status factor and confidence** ([resolver] `statusFactor` and `UncertainFactor`, lines 319 to 329).

- The factors are 1.0 for `LINKED`, 0.9 for `UNLINKED`, and 0.5 for any other status. A flagged merge takes
  0.5 whatever its status, the same factor as `UNRESOLVED`, `CONFLICT` and no record.
- The bundle's `identityConfidence` is the match score times the factor, so an exact match on a flagged merge
  gives 0.5 ([p11rep13] AFTER; [resolver] class comment).
- The reason for 0.5 is in the class comment: core, Spark and the entity resolver put a flagged merge in one
  uncertain class. "no calibration exists to score it between 0.5 and 0.9, and a value above 0.5 would rank a
  merge across a rejected pair above an `UNRESOLVED` mention" ([resolver]).

### 0.4 Flagged merges listed in an answer

A flagged coauthor, ranking entry or path hop stays in the answer and is marked "(identity unresolved)", as
for `UNRESOLVED` and `CONFLICT` (P9-F17, section 9.5) ([p11rep13] AFTER).

- **Rankings.** `rag-ranking/3` keeps the pool, the values and the order. Each entry also carries the merge
  uncertainty of its record ([settings] `Ranking` comment).
- **The unresolved-identity note.** From `rag-workflow/11` the note also names flagged merges (`UnresolvedNote`,
  [wf] lines 947 to 948, verbatim; read on 2026-11-16 after P11-REPAIR-18; corrected in P11-REPAIR-DOCS-5, docs
  review P11-D1-05, [p11drev1]: the earlier "916 to 917" was the Glossary text): "Researchers marked (identity unresolved) have no resolved canonical identity under the
  active run, or one that is a flagged merge (records merged across a pair the entity resolver rejected; the
  cited evidence lists the rejected decisions); their stored values may belong to a record that is split from,
  or merged with, another person's."

### 0.5 Evidence facts `rag-evidence-fact-v4`: `MergeUncertainty`

`MergeUncertainty` ([facts] lines 25 to 61) has four fields:

| Field | Meaning |
|---|---|
| `assessed` | the record carries the merge assessment (`researcher-resolution-v2`) |
| `reasons` | `CLUSTER_CONTAINS_REJECTED_PAIR` for a flagged merge, otherwise empty |
| `rejectedPairDecisionIds` | the REJECTED `ResolutionDecision` IDs: the first `MaxDecisionIds` = 10, ascending |
| `rejectedPairDecisionCount` | how many IDs the record lists |

It is carried on four facts, each as a new last parameter with a default:

- `IdentityFact.mergeUncertainty`;
- `RankEntry.identityMergeUncertainty`;
- `CoauthorEdgeFact.coauthorMergeUncertainty`;
- `HopRef.toMergeUncertainty`.

The frozen formats `rag-evidence-fact-v1` to `-v3` are kept ([settings] `frozenSchemas`). Fact text written
before v4 reads as "not assessed" ([p11rep13] EVIDENCE AND CLAIMS).

### 0.6 Rendering (`rag-claim-render/4`) and verification (`rag-claim-verifier/6`)

**`rag-claim-render/4`** ([render] object comment; `RuleVersion`, line 143).

- The "identity unresolved" mark comes from the cited fact's status **or** its merge flag (`unresolvedIn`).
- A RESOLVED identity fact that is also a flagged merge has no rendering ([render] lines 448 to 452: "a
  flagged merge is never stated as resolved"), so the certainty of a flagged merge is never stated.
- With no flagged merge in the cited facts, every text is unchanged.

**`rag-claim-verifier/6`** ([cv] lines 532 to 544).

- A claim that writes a researcher whose identity the bundle states as unresolved must cite a fact that
  states it **as unresolved**. Under `/5`, any fact that stated some status was enough.
- Otherwise the claim is UNSUPPORTED with the reason "it writes ID, whose identity the bundle states as
  unresolved, and cites no fact that states it as unresolved (rag-claim-render/4)".
- The reason for the change: a flagged merge keeps the status LINKED, so a cited fact that states LINKED
  without the flag would render it unmarked.

### 0.7 Versions

Read from the constants ([settings] lines 62, 77, 96, 118, 135 and 137; [render] line 143; [prompts] line 101)
and from [p11rep13] VERSIONS. (The [settings] lines were 57, 69, 88, 110, 127 and 129 when section 0 was
written; P11-REPAIR-16's comment changes moved them, and P11-REPAIR-DOCS-4 re-read them on 2026-11-16.)

| Rule or format | Phase 9 (sections 1 to 20) | Now | What `/new` adds |
|---|---|---|---|
| Workflow | `rag-workflow/10` | `rag-workflow/11` | flagged merges in decisions, reasons, notes and facts |
| Identity resolution | `rag-identity-resolution/2` | `/3` | a flagged merge is not usable: `IDENTITY_UNCERTAIN`, factor 0.5 |
| Ranking | `rag-ranking/2` | `/3` | each entry carries its merge uncertainty; pool, values and order unchanged |
| Canonical rendering | `rag-claim-render/3` | `/4` | the mark from the merge flag; no RESOLVED form for a flagged merge |
| Verifier | `rag-claim-verifier/5` | `/6` | the cited fact must state the identity as unresolved |
| Evidence fact | `rag-evidence-fact-v3` | `-v4` (v3 frozen) | `MergeUncertainty` |
| Synthesis input | `rag-synthesis-input-v3` | `-v4` (v3 frozen) | its graph facts are `rag-evidence-fact-v4` |
| Synthesis prompt | `rag-synthesis-prompt-v6` | `-v7` (v6 frozen; since P14-WO-04 `-v8`, v7 frozen, [p14rep04]) | input v4, `rag-claim-render/4`, the mark for a flagged merge |

**Unchanged** ([p11rep13] VERSIONS): `rag-evidence-builder/2`, `rag-graph-templates/2`,
`rag-question-coverage/9`, `rag-safe-text/2`, `rag-gap-notes/1` and `local-synthesis-rules/4`.

**Files and pins.** These hashes were computed with `shasum -a 256` on 2026-11-16 and equal the pins in
[pfspec] (lines 365, 369 and 371):

| File | sha256 | Note |
|---|---|---|
| [psyn7] | `7a6e97ecb3525a67614fbd266923d489d55bd32a5d07afd2e0e3b9cb54fdbc57` | 15,865 bytes; frozen since P14-WO-04, the current file is [psyn8] (section 6.1) |
| [si4] | `77cb142c18d43302c0c8f60ed5127d4487e6079017b74ad8b9f44fbccecc5fb1` | |
| [ef4] | `7b737185dc739f2448abc7e447d03ce2c6f7fdf80d0f6c0927916ce673221772` | |

The frozen v6 prompt keeps the pin `aaf3176c…6dd2` ([pfspec] line 92). The v3 schemas keep theirs
(`05519dca…936a` and `5fdd6eba…ba6d`, [pfspec] lines 296 to 297). `RagVersions.frozenSchemas` now lists six
files (v1 to v3 of both formats) ([settings]).

**Effect on outputs.** When no flagged merge is present (every v1 record, and every assessed, unflagged v2
record), "the decisions, confidences, claims and answer text equal `/10`'s". The fact texts, and so the
evidence IDs, differ by the new merge-uncertainty field ([settings] `Workflow` comment; [p11rep13] VERSIONS).

### 0.8 Tests and evidence

| Run | Result | Source |
|---|---|---|
| Before the fix (`P11Repair13Spec`, 6 tests) | "Failed: Total 6, Failed 5, Errors 0, Passed 1" | [p11b13] line 57 |
| Gate: rag (13 new tests, in `P11Repair13Spec` and `P11Repair13TypedSpec`) | "Passed: Total 292, Failed 0" | [p11g13] line 193 |
| Gate: services | "Failed: Total 136, Failed 1"; `GATE_EXIT=1` | [p11g13] lines 310 and 315 |
| Gate: adversarial subset | "Failed: Total 236, Failed 1" | [p11ga13] line 662 |

The two failures are other owners' pinned files ([p11rep13] BLOCKED-ON OWNER):

- the services failure is `ContractExamplesSpec`, on service-engineer's golden examples, which carry the old
  evidence IDs and versions;
- the adversarial failure is `P9Repair06Spec` R06-0, test-engineer's version pin.

**Not shown.**

- No full `sbt check` was run after this repair. (True when written. The orchestrator's P11-WO-05 later passed
  before code repair round 2, and the final full run is pending: section 0A.4, "Full run"; docs review P11-D1-06,
  [p11drev1].)
- No retrieval or groundedness metric was measured.
- The v2 test records are synthetic rewrites of the vendored v1 lines, with fake `rd-v1` IDs ([p11rep13]
  ASSUMPTIONS 4).
- No real Spark v2 output has gone through rag ([p11rep13] BLOCKED-ON EVIDENCE).

**Disagreement, recorded and not resolved here.** Two class comments still name the old versions:

- the `ClaimVerifier` class comment names `rag-claim-verifier/5` ([cv] line 29), while `RagVersions.Verifier`
  is `rag-claim-verifier/6` ([settings] line 88);
- the `SafeText` comment on the rendering words names `rag-claim-render/3` (`safety/SafeText.scala` line 95),
  while `ClaimRender.RuleVersion` is `rag-claim-render/4`.

These are comments, not constants. They are reported to rag-engineer.

**Resolved since (P11-REPAIR-15; read by P11-REPAIR-DOCS-4 on 2026-11-16).** rag-engineer corrected both comments
([p11rep15] FILES MODIFIED). The `ClaimVerifier` class comment now names `rag-claim-verifier/6` ([cv] line 29),
equal to `RagVersions.Verifier` ([settings] line 96; line 88 when the paragraph above was written), and the
`SafeText` comment names `rag-claim-render/4` (`safety/SafeText.scala` line 95).

### 0.9 Read-only replay (`documentation-engineer`, 2026-11-16)

Run from the repository root:

```sh
S=modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala
grep -o '"rag-workflow/[0-9]*"\|"rag-identity-resolution/[0-9]*"\|"rag-claim-verifier/[0-9]*"\|"rag-ranking/[0-9]*"\|"rag-synthesis-input-v[0-9]*"\|"rag-evidence-fact-v[0-9]*"' "$S" | head -6
# "rag-workflow/11"
# "rag-identity-resolution/3"
# "rag-claim-verifier/6"
# "rag-ranking/3"
# "rag-synthesis-input-v4"
# "rag-evidence-fact-v4"
grep -c 'val RuleVersion: String = "rag-claim-render/4"' modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimRender.scala
# 1
grep -c 'val UncertainFactor: Double = 0.5' modules/rag/src/main/scala/org/scholarchain/rag/runtime/ResearcherResolver.scala
# 1
shasum -a 256 prompts/synthesis/answer-synthesis-v7.md prompts/schemas/rag-synthesis-input-v4.schema.json prompts/schemas/rag-evidence-fact-v4.schema.json | cut -c1-64
# 7a6e97ecb3525a67614fbd266923d489d55bd32a5d07afd2e0e3b9cb54fdbc57
# 77cb142c18d43302c0c8f60ed5127d4487e6079017b74ad8b9f44fbccecc5fb1
# 7b737185dc739f2448abc7e447d03ce2c6f7fdf80d0f6c0927916ce673221772
```

`documentation-engineer` replayed the `shasum` line on 2026-11-19 (P14-WO-06): the three hashes are unchanged.
`answer-synthesis-v7.md` is frozen since P14-WO-04; the current synthesis prompt file is [psyn8] (section 6.1).

The checks in section 20 are the Phase 9 replay. They were not re-run for this section, and some expected
lines there (for example the workflow and prompt versions) describe the Phase 9 tree.

## 0A. Phase 11 update: fixed failure codes and texts (P11-REPAIR-01, -15 and -16)

Written by `documentation-engineer` on 2026-11-16 under work order P11-REPAIR-DOCS-4 (prose only, no sbt). Line
numbers refer to the uncommitted Phase 11 tree, read on 2026-11-16.

**Scope.** This section covers three rag-engineer repairs: P11-REPAIR-01 (findings P11-R1-01 and P11-R1-02,
[p11rep01]), P11-REPAIR-15 (P11-R08-3d-2, [p11rep15]) and P11-REPAIR-16 ([p11rep16]). They apply one rule. A port
error's own text never leaves rag; with a live adapter that text is the provider's error, "which can name the
account, a role ARN or key material". It reaches "no answer, abstention reason, gap note, audit field, evidence
item, retrieval report or model request". Only the error's kind is kept, as a fixed code and text ([pfaults]
object comment). The `chunking-v2` part of P11-REPAIR-01 is described in [`embeddings.md`](embeddings.md), not
here.

**Sources.** The Phase 11 run status ([p11rs], rows P11-REPAIR-01, -15 and -16), the three reports, the logs
[p11b01], [p11g01], [p11b15], [p11g15], [p11b16] and [p11g16], and the code [lm], [wf], [settings], [sret],
[sfail], [pfaults], [rss], [tpl] and [audit].

### 0A.1 Model failures: `ModelFailure` and `rag-model-failure/1` (P11-REPAIR-01)

**Before.** `ModelError.detail` went into `AttemptRecord.violations` and into the reason `model error: <detail>`.
From there it reached the abstention, the summary, the audit's `plannerFailure` and `abstentionReason`, and
`modelCalls`. The pre-fix run showed a provider message with an API key fragment and an account number in the
synthesis reason ([p11rep01] PER FINDING 1).

**After.** A structured call that ends without usable output gives one `ModelFailure` code ([lm] `enum
ModelFailure`, line 179). The provider's detail never leaves `StructuredCall`. The failing attempt's only
violation is the code. The reason is the fixed text `model failure <CODE>: <text>` (`ModelFailure.reason`, [lm]
line 212), which the workflow prefixes with `planner: ` or `synthesis: ` ([wf] `RagOutcome` comment):

| Code | `retryable` | When | Fixed text |
|---|---|---|---|
| `MODEL_MISSING` | false | no language model port (null); no call | "no language model" |
| `MODEL_NOT_CONFIGURED` | false | the port reports another model ID than `models.synthesisModel`; no call | "the language model is not the configured models.synthesisModel; it was not called" |
| `MODEL_ID_MISMATCH` | false | a response names another model ID; not retried (the attempt's outcome stays `MODEL_MISMATCH`) | "the response names another model than the configured one" |
| `MODEL_UNAVAILABLE` | false | `ModelError.Unavailable`, a `Left(null)`, or a non-fatal throwable from `complete` | "the language model is unavailable" |
| `MODEL_REFUSED` | false | `ModelError.Refused`; not retried | "the language model refused the request" |
| `MODEL_TRANSIENT` | true | the attempt bound ran out and the last attempt was `ModelError.Transient` | "no answer after <n> attempts (throttled, timed out or a server error)" |
| `MODEL_INVALID_OUTPUT` | false | the attempt bound ran out and the last attempt was malformed | "no valid output after <n> attempts" |

Source: [lm] lines 179 to 225. `<n>` is the number of attempts.

- **The signal.** `RagOutcome.modelFailure` is `Some(code)` "exactly when the planner or the synthesis call ended
  without usable output", and `None` for an answer and for every evidence, identity, coverage, budget or
  verification abstention ([wf] `RagOutcome` comment; `finish` passes `modelFailure.filter(_ =>
  abstention.isDefined)`, line 900; line 888 before P11-REPAIR-18 moved it). The services read it as a model failure ([`rest-api.md`](rest-api.md)
  section 5; [p11rep01] SIGNAL FOR SERVICE-ENGINEER).
- **Violation codes (P11-R1-02; enforced per call since P11-REPAIR-18, P11-R2-02).** `ViolationCodes` keeps only
  schema paths and rule codes. The planner reports `operations[i]: UNKNOWN_OPERATION` and `rankingMetric:
  UNKNOWN_METRIC` ([planner] lines 65 and 79; [p11rep01] PER FINDING 2). Since P11-REPAIR-18 every structured
  call takes a required `ViolationCodes.Vocabulary(fields, rules)` ([lm] lines 251 to 266, and the `run`
  parameter at line 343); `Vocabulary.of` adds `BaseRules`, which are every core `ViolationCode` plus
  `OUTPUT_TOO_LARGE`, `DECODE_FAILED` and `NO_RESPONSE`. `StructuredCall.run` passes every decoder code through
  `ViolationCodes.safe` ([lm] lines 280 and 446), even when a decoder skips `ViolationCodes.path`:
  - a code without the `<schema path>: <RULE>` or `<RULE>` shape becomes `UNRECOGNIZED_VIOLATION`;
  - a rule that is not in the vocabulary makes the whole code `UNRECOGNIZED_VIOLATION`;
  - every path segment that is not a vocabulary field becomes `?` (indices and `$` stay).

  The vocabularies are `PlanDraft.ViolationVocabulary` ([planner] line 108: the planner's field names, plus
  `years`, `from`, `to`, `startYear` and `endYear`, and its 10 rule codes) and `SynthesisOutput.ViolationVocabulary`
  ([syn] line 95: its field names, and the rule codes `MISSING`, `TOO_MANY`, `NULL` and `INVALID`) ([p11rep18]
  P11-R2-02). The comment states the guarantee: the audit and the repair hint hold only vocabulary names, `?`, `$`, indices and
  `UNRECOGNIZED_VIOLATION`, and "The model can still influence WHICH of those names and indices appear (by what
  it writes), never their text" ([lm] `ViolationCodes` comment, lines 235 to 245; corrected in P11-REPAIR-DOCS-5,
  docs review P11-D1-08, [p11drev1]: the earlier "line 250" was `val Unrecognized`, now line 275). The reviewer's
  example `claims[0].skLiveKEY123: UNKNOWN_KEY` becomes `UNRECOGNIZED_VIOLATION`, and `claims[0].skLiveKEY123:
  MALFORMED_JSON` becomes `claims[0].?: MALFORMED_JSON`; for both real decoders the output is byte-identical
  ([p11rep18] P11-R2-02). `ModelCallRecord.modelId` is the configured ID or `not-configured`
  (`StructuredCall.UnconfiguredModelId`, [lm] line 328).
- **In the audit.** `ruleVersions` gains `rag-model-failure/1` whenever a model call had an attempt that was not
  VALID, or failed before any attempt ([wf] `finish`, lines 812 to 816). The repair did not change the workflow
  version, which stayed `rag-workflow/10`; the changed failure text is versioned by `rag-model-failure/1`
  ([p11rep01] ASSUMPTIONS 1; [settings] `Workflow` comment). `/11` came later, with P11-REPAIR-13 (section 0.7).

Sections 5.1, 5.2 and 8.2 (item 3) describe the Phase 9 port. The error kinds and the retry policy there still
hold; the failure text they produce is now the fixed text above.

### 0A.2 Object-store faults in the semantic context (P11-REPAIR-15)

**Before** (P11-R08-3d-2). `SemanticDocuments.get` built `DocumentFault.Unavailable(e.message)` from the
`ObjectKey.of` and `ObjectStore.get` failures. `SemanticContextBuilder` copied it, cleaned and cut to 160
characters, into `RejectedHit.detail`, and from there it reached the synthesis input ([p11rep15] BEFORE).

**After.** The detail is a fixed text chosen by the kind of failure; the store's message is never read ([sret]
`SemanticDocuments`, lines 40 to 47, 55 to 60 and 71):

| Failure | `RejectedHit.detail` |
|---|---|
| `ObjectKey.of` refuses the key | "textRef names an invalid object key" |
| `StorageError.NotFound` | "the object store has no object at textRef" |
| `StorageError.Transient` | "the object store read failed (retryable)" |
| any other kind (`Invalid`, `LimitExceeded`, `ConditionFailed`, `Left(null)`) | "the object store refused the read" |

The reason label stays `DOCUMENT_UNAVAILABLE`. The texts "textRef is not an s3:// pointer" and "metadata textRef
is missing", and the `DOCUMENT_INVALID` detail (validator path and code pairs), are unchanged. No version changed:
no version covers the wording of a rejection detail, and a run without a storage fault is identical ([p11rep15]
AFTER and VERSIONS).

### 0A.3 Port failures: `PortFaults`, `SemanticFailure` and `rag-port-failure/1` (P11-REPAIR-16)

P11-REPAIR-15 reported a related leak path by code reading (semantic-stage failure text into the gap notes), and
the orchestrator routed it as P11-REPAIR-16 ([p11rep15] RISKS 1 and NEXT GATE; [p11rs] row P11-REPAIR-16).

**Before.** The semantic stage stated the vector index's message, the embedder's detail (`query not embedded:
<detail>`), the physical-name lookup's error, or the embedding-model check text that named the embedder's model
ID. That text went into `semanticFailure` and the gap note "No semantic context: <text>.". Key-value and graph
errors reached abstention reasons ("no active run: ...", "identity resolution failed: ..."), gap notes, the audit
and the synthesis input ([p11rep16] FILES MODIFIED and SITES CHECKED 1 to 9).

**`PortFaults`** ([pfaults]). It names each port by a fixed label (`GRAPH` "graph store", `KEY_VALUE` "key-value
store", `VECTOR_INDEX` "vector index", `OBJECT_STORE` "object store") and keeps only the kind of the
`StorageError`:

| Kind | Code | Retryable | Text (`<port>` is the label) |
|---|---|---|---|
| `TRANSIENT` | `STORE_TRANSIENT` | yes | "the <port> call failed (retryable)" |
| `NOT_FOUND` | `STORE_NOT_FOUND` | no | "the <port> has no such resource" |
| `LIMIT_EXCEEDED` | `STORE_LIMIT_EXCEEDED` | no | "the <port> refused the call: a service limit was exceeded" |
| `CONDITION_FAILED` | `STORE_CONDITION_FAILED` | no | "the <port> refused a conditional write" |
| `REFUSED` | `STORE_REFUSED` | no | "the <port> refused the call"; also an invalid request, an unknown error or `null` |

Source: [pfaults] lines 15 to 58.

**`SemanticFailure`** ([sfail]). It says why semantic retrieval gave no context, with a fixed code and text:

| Case | Code | Text |
|---|---|---|
| `NOT_CONFIGURED` | `SEMANTIC_NOT_CONFIGURED` | "no semantic retrieval is configured" (unchanged) |
| `EMBEDDER_MISMATCH` | `EMBEDDER_MISMATCH` | "the query embedder is missing or is not the configured embedding model" |
| `RUN_ID_INVALID` | `RUN_ID_INVALID` | "the active run ID is required" |
| `TOP_K_OUT_OF_RANGE` | `TOP_K_OUT_OF_RANGE` | "topK must be within 1..10000" (`ServiceLimits.VectorQueryMaxTopK`) |
| `EMBEDDING_INVALID_INPUT` | `EMBEDDING_INVALID_INPUT` | "the query was not embedded: the embedder refused the input" |
| `EMBEDDING_TRANSIENT` | `EMBEDDING_TRANSIENT` | "the query was not embedded: the embedder call failed (retryable)" |
| `EMBEDDING_UNAVAILABLE` | `EMBEDDING_UNAVAILABLE` | "the query was not embedded: the embedder is unavailable" |
| `INDEX_NAME_INVALID` | `INDEX_NAME_INVALID` | "a vector index has no valid configured physical name" |
| `INDEX_TRANSIENT` | `INDEX_TRANSIENT` | "the vector index call failed (retryable)" |
| `INDEX_NOT_FOUND` | `INDEX_NOT_FOUND` | "the vector index has no such resource" |
| `INDEX_REFUSED` | `INDEX_REFUSED` | "the vector index refused the call" |
| `CONTEXT_INVALID` | `CONTEXT_INVALID` | "the semantic context could not be built" |

Source: [sfail] lines 12 to 90. The three `INDEX_*` texts are the `PortFaults` texts for the vector index. Only
`EMBEDDING_TRANSIENT` and `INDEX_TRANSIENT` are retryable (line 89). `ofEmbed` and `ofIndex` choose a case by the
error's kind only (lines 97 and 104).

**Where the fixed texts are stated.**

- **Gap note.** `No semantic context: <fixed text>.` ([wf] line 517). The note "No semantic context: no semantic
  retrieval is configured." (section 3) is the `SEMANTIC_NOT_CONFIGURED` case, with its text unchanged.
- **Semantic retrieval report.** `SemanticRetrievalReport.failure` is the fixed text, and the new trailing field
  `failureKind: Option[SemanticFailure]` carries the case ([wf] `SemanticRetrievalReport`, line 41).
- **Retriever.** `SemanticRetriever.retrieveEachTyped` returns `Either[SemanticFailure, SemanticContext]`.
  `retrieveEach` and `retrieveInRun` keep their `Either[String, ...]` signatures, and their `Left` is the fixed
  text ([sret] lines 109, 122 and 136; [p11rep16] FILES MODIFIED).
- **Key-value reads.** `RunScopedStore` states a failed read of the active-run pointer, `get`, `batchGet` or
  `query` as `PortFaults.text(KEY_VALUE, e)` and counts it in `portFailures` ([rss] lines 52 to 58).
- **Graph calls.** `BoundedGraph.run` states `STORE_ERROR` as `<template>: <the graph store text>` and
  `QUERY_REFUSED` as `<template>: the parameterized query was refused before it was sent` ([tpl] lines 362 to 371
  and 385). A timeout or a failure in the graph runner keeps the P11-REPAIR-01 form `<template>: <CODE>: <detail>`.
  rag-engineer checked that its detail is only an exception class's simple name, and left it unchanged
  ([p11rep16] SITES CHECKED 7 and ASSUMPTIONS 1).
- **Audit writes.** `AuditWriter` states a failed put as `PortFaults.text(KEY_VALUE, e)`, so `storeFaults` holds
  "evidence bundle write failed: <fixed text>" (section 13; [audit] lines 45 and 121).

**In the audit.** `ruleVersions` names `rag-port-failure/1` only when a port-failure text was stated: a semantic
failure other than `SEMANTIC_NOT_CONFIGURED`, a graph call with outcome `STORE_ERROR` or `QUERY_REFUSED`, a
failed key-value read (`portFailures > 0`), or a failed bundle write ([wf] `finish`, lines 818 to 826 when
P11-REPAIR-16 was described). Since P11-REPAIR-18 (P11-R2-03) it is also named for two text forms that existed
before the rule but were named by no version: a graph call with outcome `TIMEOUT_OR_FAILURE` (the bounded graph
call failure `<template>: <GraphCallFailure>: <detail>`), and a shown semantic hit rejected with reason
`DOCUMENT_UNAVAILABLE` whose detail is one of `SemanticDocuments.StorageFaultTexts` (the object-store texts of
section 0A.2) ([wf] `finish`, lines 818 to 836; [sret] line 48; [p11rep18] P11-R2-03). No text changed, so the
version stays `/1` ([pfaults] object comment, lines 14 to 21; [p11rep18] VERSIONS and ASSUMPTIONS 1). Runs with
healthy ports and runs without semantic ports do not name it, so the services explain example is unchanged
([p11rep16] VERSIONS; [p11rep18] VALIDATION RESULTS: "no services golden example changed").

**Versions.** New: `rag-port-failure/1` ([pfaults] line 22, line 15 before P11-REPAIR-18 added its member list;
`RagVersions.PortFailure`, [settings] line 70). Unchanged: `rag-workflow/11` ("healthy-port runs identical") and
`rag-gap-notes/1` (it "versions source-citation rendering, not note wording"). No prompt, schema or audit format
changed ([p11rep16] VERSIONS). P11-REPAIR-18 changed no version either ([p11rep18] VERSIONS).

**Not changed** ([p11rep16] SITES CHECKED 5, 7 and 12 to 16): the run-scoped store's fault log (fixed integrity
reasons plus partition and run key); the graph runner's exception class names; `TEMPLATE_MISMATCH` and
`DOCUMENT_INVALID` in the semantic context builder; core ID validation messages in the evidence builder;
start-up configuration messages for table names; chunking messages at build time; and "internal fault: <class
simple name>".

### 0A.4 Tests and evidence

| Run | Result | Source |
|---|---|---|
| P11-REPAIR-01, before the fix (`P11Repair01Spec`, 5 tests) | "Failed: Total 5, Failed 4, Errors 0, Passed 1" | [p11b01] line 111 |
| P11-REPAIR-01 gate: rag (`P11Repair01TypedSpec` 7, `P11Repair01Spec` 5) | "Passed: Total 279, Failed 0" | [p11g01] lines 12, 151 and 189 |
| P11-REPAIR-01 gate: adversarial subset | "Failed: Total 243, Failed 2" (P11-21p and P11-21n, other owners) | [p11g01] line 864; [p11rep01] TEST RESULTS |
| P11-REPAIR-15, before the fix (`P11Repair15Spec`, 3 tests) | "Failed: Total 3, Failed 3, Errors 0, Passed 0" | [p11b15] line 71 |
| P11-REPAIR-15 gate: rag | "Passed: Total 295, Failed 0" | [p11g15] line 196 |
| P11-REPAIR-15 gate: adversarial subset (`P11SemanticDetailSpec` 3 of 3) | "Passed: Total 294, Failed 0" | [p11g15] lines 311 and 912 |
| P11-REPAIR-16, before the fix (`P11Repair16Spec`, 9 tests) | "Failed: Total 9, Failed 8, Errors 0, Passed 1" | [p11b16] line 191 |
| P11-REPAIR-16 gate: rag (`P11Repair16Spec` 9, `P11Repair16TypedSpec` 7) | "Passed: Total 311, Failed 0" | [p11g16] lines 17, 56 and 200 |
| P11-REPAIR-16 gate: services | "Passed: Total 140, Failed 0" | [p11g16] line 252 |
| P11-REPAIR-16 gate: adversarial subset (p11, runtime, embedding) | "Passed: Total 294, Failed 0" | [p11g16] line 918 |

In the P11-REPAIR-16 tests each failing port returns a marker together with a synthetic account number and ARN.
The marker is absent from the answer JSON, `abstentionReason`, the gaps, the audit (outcome and stored), the
evidence bundle, the semantic context, both retrieval reports, `auditStored` and every model request
([p11rep16] COVERAGE).

**Not shown.**

- No full `sbt check` was run in these repairs; each ran a targeted gate ([p11rep01] BLOCKED-ON EVIDENCE;
  [p11rep15] TEST RESULTS; [p11rep16] TEST RESULTS).
- No live provider error was used; the markers are synthetic.
- No retrieval or groundedness metric was measured ([p11rep15] VALIDATION RESULTS).

**Full run (update, P11-REPAIR-DOCS-5; docs review P11-D1-06, [p11drev1]).** The orchestrator's P11-WO-05, the
first full `sbt check` of the Phase 11 tree that passed, ended `SBT_CHECK_EXIT=0` at 2026-11-16T14:37:28Z
([p11wo05] line 2446; [p11wo05end]); its project lines include "Passed: Total 311, Failed 0" (line 2424; rag 311
in [p11rs] row P11-WO-05) and the adversarial "Passed: Total 1263, Failed 0" (line 2430). That run is after
P11-REPAIR-01, -13, -15 and -16 and **before code repair round 2** (P11-REPAIR-17 to -21, section 0A.5), so it is
not the run of record of the final tree. (Update, P11-REPAIR-DOCS-6.) P11-WO-05b, on the round 2 tree before
P11-REPAIR-21, ended `SBT_CHECK_EXIT=1` on one services test ([p11wo05b] line 2525; [`rest-api.md`](rest-api.md)
section 19, item 33). P11-WO-06, after P11-REPAIR-21, ended `SBT_CHECK_EXIT=0` ([p11wo06] line 2535), with
"Passed: Total 319, Failed 0" (line 2516; rag 319 in [p11rs] row P11-WO-06) and the adversarial "Passed: Total
1267, Failed 0" (line 2519); it ran **before code repair round 3** (P11-REPAIR-22 to -24), which changed code after
it, so it is not the run of record either. No rag file is in repair round 3 ([p11rs] repair round 3 rows).
**P11-WO-07 is the run of record for Phase 11:** the orchestrator's full `sbt check` on the final code tree, after
code repair round 3 (2026-11-16T20:57:55Z to 21:15:59Z, [p11wo07start], [p11wo07end]), ended `SBT_CHECK_EXIT=0`
([p11wo07] line 2538) after "Recorded passing gate" (line 2537), with "Passed: Total 319, Failed 0" (line 2521; rag
319 in [p11rs] row P11-WO-07) and the adversarial "Passed: Total 1267, Failed 0" (line 2522); 4,105 tests, 0
failed, over the ten totals at lines 2514 to 2522 and 2530 ([p11rs] row P11-WO-07). The code-diff sha256
(excluding `docs/` and `README.md`) is `776001d6…b6f1` at the start ([p11wo07diff]) and after the run ([p11rs] row
P11-WO-07), so no code changed during it. P11-WO-05 and P11-WO-06 predate later repairs.

### 0A.5 Code repair round 2: violation vocabulary, port-failure audit and graph-call slots (P11-REPAIR-18)

Written by `documentation-engineer` on 2026-11-16 under work order P11-REPAIR-DOCS-5 (prose only, no sbt), from
rag-engineer's report [p11rep18] and its logs [p11b18] and [p11g18]. Code review round 2 raised P11-R2-02,
P11-R2-03 and P11-R2-05 as NITs ([p11rv2]).

- **P11-R2-02, violation codes enforced.** Section 0A.1, "Violation codes".
- **P11-R2-03, `rag-port-failure/1` names two more text forms.** Section 0A.3, "In the audit".
- **P11-R2-05, one atomic state per graph call.** `GraphCallRunner` runs at most `maxInFlight` graph calls at once,
  and a call holds its slot until its body really ends ([tpl] class comment, lines 225 to 230). Before the repair,
  a cancel that came after the executor's state check but before the body started could release the slot while
  the body still ran, so the slot count could briefly undercount ([p11rv2] P11-R2-05). Now each call has one atomic
  state ([tpl] lines 274 to 295): `PENDING`, then exactly one of `RUNNING` (the worker won: the body runs and only
  its own `finally` frees the slot) or `ABANDONED` (the caller won, by a cancel or a failed submit: the caller frees
  the slot and the body never runs; it ends with a `CancellationException`). So each call releases its slot exactly
  once ([p11rep18] P11-R2-05). The test-only seam `beforeStart` is on a `private[runtime]` primary constructor; the
  public `(maxInFlight, threadName)` constructor is unchanged ([tpl] lines 231 to 241).
- **Versions.** None changed: `rag-workflow/11`, `rag-model-failure/1` and `rag-port-failure/1` stay; no prompt or
  schema changed; retrieval and groundedness were not measured, and no improvement is claimed ([p11rep18]
  VERSIONS).

| Run | Result | Source |
|---|---|---|
| P11-REPAIR-18, before the fix (`P11Repair18Spec`, 8 tests, against a scaffold with the new signatures and the old logic) | "Failed: Total 8, Failed 5, Errors 0, Passed 3" | [p11b18] line 76; [p11rep18] TEST RESULTS |
| P11-REPAIR-18 gate: rag (`P11Repair18Spec` 8 of 8) | "Passed: Total 319, Failed 0" | [p11g18] lines 169 and 207 |
| P11-REPAIR-18 gate: services | "Passed: Total 140, Failed 0" | [p11g18] line 261 |
| P11-REPAIR-18 gate: adversarial subset (p11, runtime, embedding) | "Passed: Total 294, Failed 0" | [p11g18] line 927 |
| P11-REPAIR-19 gate (test-engineer's guards; R19-c1 for P11-REPAIR-18 through the workflow and HTTP) | "Passed: Total 355, Failed 0, Errors 0, Passed 355" | [p11g19] line 717; [p11t19] TEST RESULTS |

test-engineer's R19-c1 gives the planner and synthesis first outputs fabricated identifier-shaped keys; both tasks
are repaired at attempt 2, the repair hints read `?.?: MALFORMED_JSON` ([p11g19] line 58), and the marker is
absent from repair hints, model inputs, the response, explain, the evidence route, store items, logs and metrics
([p11t19] item 4). None of these is a full `sbt check`; [p11rep18] NEXT GATE names the orchestrator's full `sbt
check`, which is pending (see "Full run" above).

## 0B. Phase 13b Part B update: live clients (P13B-B4, -B5, -B6)

Written by `documentation-engineer` on 2026-11-18 under work order P13B-B10-DOCS (prose only, no sbt). Sources:
rag-engineer's reports ([p13b5]; [p13b5r1]; [p13b5r2]), the current models page ([models4]), storage-engineer's
P13B-B4 report ([p13b4]), service-engineer's P13B-B6 reports ([p13b6]; [p13b6r1]) and the Part B run log
([p13bstatus]). Updated on 2026-11-18 under work order P13B-B10-DOCS-02 (prose only, no sbt) with the ER per-call
timeout, from service-engineer's P13B-B6-REPAIR-02 report ([p13b6r2]), infra-engineer's P13B-B7-FOLLOW-06 report
([p13b7f6]) and rag-engineer's P13B-B5-REPAIR-03 report ([p13b5r3]); the current models page is now
`prompts/models/models-v4.md` ([models4]). Updated again under work order P13B-B10-DOCS-03 (prose only, no sbt)
with the call-admission reserve and the single-prefix prompt version, from service-engineer's P13B-B6-REPAIR-03/04
report ([p13b6r34]). Updated again under work order P13B-B10-DOCS-05 (prose only, no sbt) with the passing
`sbt check` evidence for B6-REPAIR-04, from the archived check logs ([p13bchk54]; [p13bchk8r1]), the Part B run log
([p13bstatus] RESUMED entry) and test-engineer's P13B-B8-REPAIR-01 report ([p13b8r1]). **Nothing here has been
called live.** Every client is tested offline only, against local stubs on
127.0.0.1, at $0; the first live calls are Phase 14 ([p13bstatus] "Cost rule for Part B"; [models4]). Sections 1 to
20 and every result in them still describe the deterministic local model over in-memory fakes.

- **Language-model port, live implementations.** `ModelClients` is the only way to build a client
  (`AnthropicLanguageModel.create`, `VoyageEmbedder.create` and `BedrockLanguageModel.create` are
  `private[clients]`). `models.llmProvider` selects `anthropic` (`claude-haiku-5-5`, `AnthropicLanguageModel`),
  `bedrock` (`BedrockLanguageModel`, configuration-only model ID; quotas are 0 in the course account and its retry
  gap is not fixed, so it must not be enabled yet) or `local` (the default, `LocalLanguageModel`, unchanged)
  ([models4] "Models", "Bedrock"; [p13b5r1] R5-11). The request shape, stop-reason mapping, retry rule
  `model-retry/2` (at most 9 HTTP requests per structured call with the defaults) and the price table are on the
  models page ([models4]).
- **Adjudication task.** `ModelTask.ADJUDICATE_MATCH` and the prompt `rag-er-adjudication-prompt-v1` are new; the
  local model refuses `ADJUDICATE_MATCH`, so with the local model a pair stays UNRESOLVED ([p13b5] FILES MODIFIED and
  ASSUMPTIONS 9). The ER batch job's firewall is in [`entity-resolution.md`](entity-resolution.md) section 14.
- **ER per-call timeout** (by code reading and offline tests only; not run live). The per-call timeout of a live
  adjudication follows rule `services-er-call-timeout/1` (human decision of 2026-11-18, "Derive from model budget"):
  `(1 + maxRetries) × (requestTimeoutMs + 10000) + Σ max(20000, backoff) + 5000` ms, which is **435 s** at the
  deployed settings (120000 ms, `maxRetries` 2: 3 × 130000 + 2 × 20000 + 5000) ([p13b6r2] "The rule", "Derived
  values"; [models4] "Time bounds at the deployed values"). The job needs `--max-seconds` of at least **495** (one
  call plus a 60 s reserve), or it exits 2 before any client is built; `scripts/run-batch-task.sh` refuses an
  `entity-resolution` run below `--max-minutes` **11** (or with a given `--max-seconds` below 495) before any AWS
  call ([p13b6r2] item 2; [p13b7f6] "The floor"). No call starts after an interrupt or when less than one call's
  timeout plus the 60 s reserve (435 + 60 = 495 s) is left; such a pair is `LLM_UNAVAILABLE: not started`
  ([p13b6r2] item 3; the reserve is P13B-B6-REPAIR-03, review P13B-R11-01, the human's "Fix it now (Recommended)",
  [p13b6r34] "REPAIR-03, what changed"). So at exactly `--max-seconds 495` no call starts in practice; the script
  floor `--max-minutes 11` gives 540 s, which leaves about 45 s for reading the input before the first call
  ([p13b6r34] ASSUMPTIONS 3). The ER `promptVersion` now has a single prefix, `<id>@sha256:<hex>` (P13B-B6-REPAIR-04,
  review P13B-R12-03; [p13b6r34] "REPAIR-04, what changed"). Worst case per 100 counted calls: 300 HTTP requests and
  614,400 output tokens, with input tokens on top ([p13b6r2] "Derived values"). A call abandoned at the bound may
  still be billed ([p13b6r2] "Billed calls and the cost log"). Versions now in force: `services-er-adjudicator/4`,
  `services-er-job/3`, `services-batch-main/3` ([p13b6r34]; `/3`, `/2` and `/3` at [p13b6r2] items 1 and 4).
  service-engineer's own check for B6-REPAIR-04 exited 1 on a full disk ([p13b6r34] TEST RESULTS), but a later
  full `sbt check` on the tree that holds both B6-REPAIR-04 and B5-REPAIR-04 exited 0 at 18:42:02 on 2026-11-18,
  with services 215 and rag 399 and every module Failed 0 ([p13bchk54] lines 3037, 3039 and 3042; module names from
  [p13bstatus] RESUMED entry). No Part B agent started that run: another Claude process on this machine did, and
  the orchestrator archived its log and let it stand as the check for B5-REPAIR-04 and B6-REPAIR-04 ([p13bstatus]
  RESUMED entry). test-engineer's later check under P13B-B8-REPAIR-01 also covers this tree: exit 0 at 19:27:59,
  adversarial 1317, every module Failed 0 ([p13bchk8r1] lines 3048 and 3049; [p13b8r1] TEST RESULTS). Neither is
  the B10 check of record. Details and the replayed code lines are in [`entity-resolution.md`](entity-resolution.md) sections 14.4, 14.5 and
  14.7.
- **Client descriptor in the audit and the run ID** (review P13B-R5-03, P13B-R6-03). A live model reports a
  `ClientDescriptor` (`rag-client-descriptor/1`: provider, API version, effort, structured outputs, turn rule,
  repair-hint version, base-URL rule, and the embedding provider and model when not local). A query answered by a
  live client is audited as `rag-query-audit-v2` (v1 plus `client`), and the descriptor enters the query run ID. With
  the local model there is no descriptor: the audit is `rag-query-audit-v1`, byte for byte as before, and the run ID
  is unchanged. A live model (any ID other than `LocalLanguageModel.ModelId`) that reports no descriptor is recorded
  with the fixed `invalid` descriptor ([models4] "Client descriptor in the audit"; [p13b5r1] R5-03; [p13b5r2]; review
  round 10, R6-03 row in [p13bv10]). `rag-workflow/11` was not bumped, because the local path did not change
  ([p13b5r1] R5-03).
- **Deployed time bounds.** In the deployed services task every model call goes through services' `GuardedModel`
  under the job deadline `min(600 s, max(4 × sync, 3 × requestTimeoutMs))` (360 s at the proposed deployed values);
  details in [`rest-api.md`](rest-api.md) section 21.3 and [models4] "Time bounds at the deployed values".
- **Storage ports.** The deployed composition reads the graph, tables and vector indexes through the live storage
  adapters built by `LiveClients.deployed`; the loader rule version is now `storage-loader/10` ([p13b4]; details in
  [`storage.md`](storage.md) section 16). This document never named a loader rule version, so nothing in sections 1
  to 20 changed for `/10`.
- **Tests.** rag went from 319 to 376, 393 and 398 tests across P13B-B5 and its two repairs; local answers, audits and
  run IDs stayed byte-identical (services goldens unchanged) ([p13b5] TEST RESULTS; [p13b5r1] TEST RESULTS and
  "Retrieval and groundedness numbers"; [p13bstatus] P13B-B5-REPAIR-02 entry). P13B-B5-REPAIR-03 added one test (the
  `models-v3` history test), giving 399 ([p13b5r3] TEST RESULTS). No retrieval or groundedness number was
  re-measured ([p13b5r3] NEXT GATE).

## 1. Evidence

| Item | Source |
|---|---|
| Work order (course Phase 9, copied verbatim) | [prompt] |
| Routing: P9-WO-01 rag-engineer, P9-WO-02 test-engineer, P9-WO-03 this document, P9-WO-04 review | [assign] |
| Human decisions, carried conditions and orchestrator notes | [run-status] |
| P9-WO-01 rag-engineer report (`STATUS: DONE`) and its gate log | [r01]; [v01] |
| P9-WO-02 test-engineer report (`STATUS: PARTIAL`), its gate log, results and spot-check list | [wo02]; [v02]; [b02]; [spot] |
| P9-WO-03 draft-pass report of this document (D0 to D4, O1 to O7) | [draft] |
| Repair 01, rag-engineer (`STATUS: DONE`), and its logs | [rep01]; [`verification/p9-repair-01/`][vr01dir] |
| Repair 02, test-engineer (`STATUS: PARTIAL`), its gate log and results | [rep02]; [vr02]; [br02] |
| Repair 03, rag-engineer (`STATUS: DONE`), its gate log, results and logs | [rep03]; [v03]; [br03]; [`verification/p9-repair-03/`][vr03dir] |
| Repair 04, test-engineer (`STATUS: PARTIAL`), its gate log, results and attack outputs | [rep04]; [v04]; [br04]; [`verification/p9-repair-04/`][vr04dir] |
| Repair 05, rag-engineer (`STATUS: DONE`), its gate log, results and logs | [rep05]; [v05]; [br05]; [`verification/p9-repair-05/`][vr05dir] |
| Code review round 1 (`REQUEST CHANGES`; 3 MEDIUM, 8 LOW) and the orchestrator's response to finding 10 | [review] |
| Repair 06, test-engineer (`STATUS: PARTIAL`), its gate log, results and attack outputs | [rep06]; [v06]; [br06]; [`verification/p9-repair-06/`][vr06dir] |
| Repair 07, rag-engineer (`STATUS: PARTIAL`), its gate log and logs (no results file copied) | [rep07]; [v07]; [`verification/p9-repair-07/`][vr07dir] |
| Repair 08, test-engineer (`STATUS: PARTIAL`), its gate log, results and attack outputs | [rep08]; [v08]; [br08]; [`verification/p9-repair-08/`][vr08dir] |
| Repair 09, rag-engineer (`STATUS: PARTIAL`), its gate log, failing-before logs and test logs (no results file copied) | [rep09]; [v09]; [v09before]; [v09scope]; [v09test1]; [v09test]; [`verification/p9-repair-09/`][vr09dir] |
| Update pass 3 of this document (D8 to D12) and the orchestrator's notes on it | [pass3] |
| Repair 10, test-engineer (`STATUS: DONE`), a passing full check, its results and attack outputs | [rep10]; [v10]; [br10]; [`verification/p9-repair-10/`][vr10dir] |
| Code review round 2 (`REQUEST CHANGES`; N1 MEDIUM, N2 to N5 LOW, N6 INFO) and the orchestrator's response to N5 | [review2] |
| Repair 11, rag-engineer (`STATUS: PARTIAL`), its gate log, failing-before and test logs, and the orchestrator's routing on G5e | [rep11]; [v11]; [v11before]; [v11after3]; [`verification/p9-repair-11/`][vr11dir] |
| Repair 12, test-engineer (`STATUS: DONE`), a passing full check, its results, targeted logs and attack outputs | [rep12]; [v12]; [br12]; [`verification/p9-repair-12/`][vr12dir] |
| Update pass 4 of this document and the orchestrator's notes and R3-2 correction on it | [pass4] |
| Code review round 3 (`APPROVE WITH CONDITIONS`; R3-1 to R3-3 LOW, R3-4 and R3-5 INFO) and the orchestrator's additions | [review3] |
| Repair 13, rag-engineer (`STATUS: PARTIAL`, "the full check fails only on test-engineer's R06-0 pin"), its full check, failing-before, test and format logs (no results file copied) | [rep13]; [v13]; [v13before]; [v13after]; [`verification/p9-repair-13/`][vr13dir] |
| Update pass 5 of this document | [pass5] |
| Repair 14, test-engineer (`STATUS: DONE`), the previous passing full check, its results, targeted and format logs and attack outputs | [rep14]; [v14]; [br14]; [`verification/p9-repair-14/`][vr14dir] |
| The human's decision after repair 14 ("Extend the rule") and its routing | [run-status] "Decision after repair 14" |
| Repair 15, rag-engineer (`STATUS: PARTIAL`, "full check fails only on R06-0"), its full check, failing-before, test and format logs (no results file copied) | [rep15]; [v15]; [v15before]; [v15after]; [`verification/p9-repair-15/`][vr15dir] |
| Repair 16, test-engineer (`STATUS: DONE`): the previous passing full check, its results, attack outputs and targeted logs | [rep16]; [v16]; [br16]; [`verification/p9-repair-16/`][vr16dir]; [p9r16spec] |
| Update pass 6 of this document | [pass6] |
| Code review round 4 (`APPROVE WITH CONDITIONS`; R4-1 and R4-2 LOW, R4-3 to R4-5 INFO) | [review4] |
| The human's decision after code review round 4 ("Fix R4-1 and R4-2") and its routing | [run-status] "Decision after code review round 4" |
| Repair 17, rag-engineer (`STATUS: DONE`, "the full check fails only on R06-0"), its full check, failing-before, test, adversarial and format logs (no results file copied) | [rep17]; [v17]; [v17before]; [v17before2]; [v17after]; [`verification/p9-repair-17/`][vr17dir] |
| Repair 18, test-engineer (`STATUS: DONE`): the previous passing full check, its results, attack outputs and working logs; its report was saved after pass 7 ran (D22) | [rep18]; [v18]; [br18]; [`verification/p9-repair-18/`][vr18dir]; [`verification/p9-repair-18/work/`][vr18work]; [p9r18spec] |
| Update pass 7 of this document | [pass7] |
| Code review round 5 (`APPROVE WITH CONDITIONS`; R5-1 LOW, R5-2 to R5-4 INFO) and the orchestrator's validator output | [review5] |
| The human's decision after code review round 5 ("Fix R5-1") and its routing | [run-status] "Decision after code review round 5" |
| Repair 19, rag-engineer (`STATUS: PARTIAL`, "the full check fails only on R06-0"), its full check, failing-before, test, adversarial and format logs (no results file copied) | [rep19]; [v19]; [v19before]; [v19before2]; [v19after]; [`verification/p9-repair-19/`][vr19dir] |
| Repair 20, test-engineer (`STATUS: DONE`): the gate run of record, its results, attack outputs and working logs | [rep20]; [v20]; [br20]; [`verification/p9-repair-20/`][vr20dir]; [`verification/p9-repair-20/work/`][vr20work]; [p9r20spec] |
| Update pass 8 of this document | [pass8] |
| Code review round 6 (`APPROVE WITH CONDITIONS`; R6-1 to R6-4 LOW, R6-5 INFO; R5-1 to R5-4 closed) and the orchestrator's validator and `git status` note | [review6] |
| The human's decision after code review round 6 ("Accept, go to gate"; to be recorded in `human-gate.md`) | [run-status] "Decision after code review round 6" |

### 1.1 Gate run of record

**The gate run of record is repair 20** ([v20]). The orchestrator routed "test-engineer repair 20 (failing-before
cases, version pin, full `sbt check`)" after rag-engineer's repair 19 ([run-status] "Decision after code review
round 5"; [rep19] BLOCKED-ON OWNER). The orchestrator's header on the report: the log "starts
`2026-11-15T09:52:47Z`, ends `SBT_CHECK_EXIT=0`; no `==> X`; rag 267/267, adversarial 1176/1176, meta-build
`VersionLedgerSpec` 93/93; "Recorded passing gate" once. **This is the Phase 9 gate run of record** (it
supersedes repair 18)" ([rep20] header). This pass checked each value against the log (checks A to H, AB and AG):

- It starts with the line `2026-11-15T09:52:47Z` (line 1) and ends `SBT_CHECK_EXIT=0` (line 2284). The test step
  reads "Total time: 879 s (0:14:39.0), completed Nov 15, 2026, 4:07:30 AM" (line 2269); the last sbt task
  "completed Nov 15, 2026, 4:07:31 AM" local (line 2277), that is 10:07:31Z (**derived**, local time is UTC-6)
  (check B). The gate marker `.claude/.last-test-run` was last modified at 04:07:31 local, the time of that task
  (read once with `ls -lT` in this pass, not in the replay block); test-engineer: "gate marker 04:07:31 (log
  end)" ([rep20] VALIDATION RESULTS).
- It has 0 `[error]` lines, 0 `[warn]` lines and 0 `==> X` lines (check A).
- rag: `Passed: Total 267` (line 2262); its 25 `org.scholarchain.rag.*Spec` suites sum to 267 (**derived**,
  check D). adversarial: `Passed: Total 1176` (line 2268). Project meta-build `VersionLedgerSpec`: `Passed: Total
  93` (line 2276), in a separate sbt start (line 2271, "loading settings for project project"); not the services
  module, which has no tests in Phase 9 ([review3] R3-2; check AB). The other totals, 867, 25, 682 (1 skipped),
  168, 292 and 88 (lines 2261 and 2263 to 2267), show 0 failed.
- "Recorded passing gate" appears once (line 2283).
- Its 71 `P9 PROVENANCE` lines all read `run=p9-repair-20` (check E), and all name `rag-question-coverage/9` and
  `rag-workflow/10` (check AG).
- **What repair 20 changed** ([rep20] FILES MODIFIED, FILES CREATED; the test sources, check G). `P9Kit.RunTag`
  reads `p9-repair-20` and the `P9Kit.Rules` comment names `/9` and `/10` ([kit]); R06-0 pins
  `rag-question-coverage/9` and `rag-workflow/10`, "other 14 entries and model ID unchanged" ([rep20]; [p9r06spec]).
  **R5-2 (shared refusal check):** "new `object PersonRefusal` (shared `Reason`, two scope wordings, ...;
  `problems(o, whoWhich, synthesisCalls, templatesOk)` refusal check; `answerProblems(o, synthesisCalls,
  templatesOk)` control check)" in `P9Kit`; "`P9Repair14Spec.scala`, `P9Repair16Spec.scala`: private
  refusal-check copies removed"; `P9Repair18Spec` calls the shared helpers ([rep20] FILES MODIFIED; [kit]
  `PersonRefusal`). The new `P9Repair20Spec` holds R20-1 to R20-6 ([p9r20spec]; section 7.4). Adversarial went
  from 1170 (repair 18) to 1176, "(1170 + R20's 6)" ([rep20] TEST RESULTS; check F).
- **Asserted and observed.** R20-1 to R20-5 assert; R20-5 is the self-check of the shared refusal check (it
  rejects a person reason in the wrong scope wording and an answered control). R20-6 is an observation: "its
  outcome is printed, not asserted"; only that each question "reaches the rule as a ranking plan naming nobody"
  is asserted ([p9r20spec] R20-6). No DEFECT test was added: "the one R5-1-style question still answered is a
  residual rag-engineer documented" ([rep20] Summary; section 7.4).
- **Failing-before evidence.** `P9Repair20Spec`'s header: "Failing-before evidence: rag's
  `modules/rag/target/p9-repair-19/rag-repair19spec-before.log` and `rag-repair19spec-before-2.log` (all 6 R5-1
  refusal questions answered with `globalRanking=true` on the `/8` source; "Failed 5 of 7"), copied to
  `docs/agent-runs/phase-09/verification/p9-repair-19/`. This suite's own wordings were written after rag's fix and
  were not run on the `/8` source" ([p9r20spec]). test-engineer: "R20-1 and R20-2 would have been answered under
  `/8`; R20-3 also abstained under `/8` (pronoun directly after the partitive; a boundary case)" ([rep20] TEST
  RESULTS).
- **Runs before the full check** (check X; [rep20] COMMANDS RUN 2 to 6). `work/targeted-1.log` failed 3 of 26
  tests (R20-1, R20-2 and R20-4, test-engineer's own first-draft wordings), `work/targeted-2.log` 1 of 6 (R20-2),
  and `work/targeted-3.log` passed 27 of 27 but exited 1 because "4 files must be formatted"; the formatter ran on
  scratchpad copies (`work/scalafmt-scratch.log`, exit 0) and `work/scalafmt-check-2.log` passed 6 of 6 (exit 0).
  Three first-draft wordings were dropped as planner coverage and one moved to the R20-6 observation ([p9r20spec]
  header; [rep20] COMMANDS RUN 2 and 3).
- **Tree read.** HEAD `fd8271c` plus the uncommitted Phase 9 working tree (check U). No file under
  `modules/rag/src/`, `prompts/` or `tests/adversarial/src/` has a modification time after the run's start
  (03:52:47 local; check G). The files modified after repair 18's start are repair 19's eight rag files (three
  main, five test; [rep19] FILES CREATED, FILES MODIFIED; modified 03:24:12 to 03:27:08 local) and repair 20's six
  test files (`P9Kit.scala`, `P9Repair06Spec.scala`, `P9Repair14Spec.scala`, `P9Repair16Spec.scala`,
  `P9Repair18Spec.scala`, `P9Repair20Spec.scala`, modified 03:47:57 to 03:52:28 local, the last 19 s before the
  start) (check G). Times are an indicator only. `git status` shows no change under `modules/core`,
  `modules/storage-api`, `modules/services`, `build.sbt` or `project` (check V).
- **Checksums.** `SHA256SUMS.orchestrator` verifies 49 of 49 and `work/SHA256SUMS.orchestrator` 5 of 5 (check H).
  The log's sha256 is `a2238191…93a1` and the results file's `6d1f18b1…b6ad`, equal to the values in the report
  ([rep20] VALIDATION RESULTS; check H).
- **Code review round 6** read the same log: "l.2261-2268 all 0 failed (rag 267 l.2262, adversarial 1176
  l.2268)", "Recorded passing gate" l.2283, `SBT_CHECK_EXIT=0` l.2284, "Marker 04:07:31 (log's last task)", and
  no rag, prompt or adversarial source newer than the 03:52:47 local start ([review6] section 6). The human's
  "Accept, go to gate" keeps it: "Repair 20 stays the full `sbt check` of record" ([run-status] "Decision after
  code review round 6").

**After normalising** the run tag, paths and version names, every `P9 PROVENANCE` line of repair 18's run [v18]
appears unchanged in [v20] except two: R18-2, whose `unreadNote` count fell from 1 to 0 (rag repair 19's R5-3:
"wrote" is now question vocabulary), and R02-9, whose count of Scala files under `tests/adversarial/src` rose
from 66 to 67 (`P9Repair20Spec`); [v20] adds R20-1 to R20-6 (**derived**, check AG). test-engineer: "With the
shared check, counters equal the repair 18 gate log except R18-2 `unreadNote=0` (rag repair 19's R5-3)" ([rep20]
TEST RESULTS). **Counters cited below are from [v20]**, unless a section names another log.

**Repair 19's full check** ([v19]; [rep19] TEST RESULTS) ran on the current rag tree with repair 18's tests:

- It starts `2026-11-15T09:28:25Z` (line 1) and ends `SBT_CHECK_EXIT=1` (line 2275); "Total time: 888 s
  (0:14:48.0), completed Nov 15, 2026, 3:43:17 AM" (line 2274) (check B).
- rag: `Passed: Total 267` (line 2265); 25 rag suites (check D), `Repair19Spec` 7 tests. adversarial: `Failed:
  Total 1170, Failed 1, Errors 0, Passed 1169` (line 2270). The one `==> X` line is R06-0 (line 2040), "P9Kit
  names rag repair 17's rule versions ..." (check C): repair 19 bumped `rag-question-coverage/8` to `/9` and
  `rag-workflow/9` to `/10` ([rep19] Design, "Versions"). It has 5 `[error]` lines, 0 `[warn]` lines, no
  meta-build total and no "Recorded passing gate" (checks A, B and AB): "The meta-build `VersionLedgerSpec` step
  did not run (check stopped at the adversarial failure)" ([rep19] RISKS).
- Its 64 provenance lines read `run=p9-repair-18`, test-engineer's tag at the time (check E; D6). After
  normalising, they equal [v18]'s 65 lines except that R06-0's line is missing and R18-2's `unreadNote` fell from
  1 to 0 (**derived**, check AG), as rag-engineer reported: "P9Repair18Spec.R18-2: `unreadNote=1` →
  `unreadNote=0`" and "No other counter or jsonl outcome changed" ([rep19] VALIDATION RESULTS).
- The orchestrator's check: the log "ends `SBT_CHECK_EXIT=1`; the only `==> X` line is `P9Repair06Spec` R06-0
  (version pin, expected)" ([rep19] header).
- **Checksums.** `SHA256SUMS.orchestrator` verifies 14 of 14. rag-engineer's `SHA256SUMS.rag-engineer` has 15
  lines: its first 14 equal the orchestrator's file and verify, and the 15th is `EXIT=0`, which `shasum` reports
  as "improperly formatted" (check H; D29).

**The previous passing full check, repair 18** ([v18]; [rep18] TEST RESULTS), checked the repair 17 tree. Its
report's header called it "**This is the Phase 9 gate run of record** (it supersedes repair 16)" ([rep18]
header, orchestrator check); it was the run of record of update pass 7 ([pass7]). The report was saved "after
docs pass 7 ran (pass 7 records this report as missing, D22)" ([rep18] header); pass 7 read the values below from
the log, the copied outputs and the test sources, and the report agrees with each of them (D22).

- It starts with the line `2026-11-15T08:18:33Z` (line 1) and ends `SBT_CHECK_EXIT=0` (line 2232). The test step
  reads "Total time: 906 s (0:15:06.0), completed Nov 15, 2026, 2:33:43 AM" (line 2217); the last sbt task
  "completed Nov 15, 2026, 2:33:44 AM" local (line 2225), that is 08:33:44Z (**derived**, local time is UTC-6)
  (check B). Pass 7 read the gate marker at 02:33:44 local; repair 18: "marker 02:33:44 local equals the log end"
  ([rep18] VALIDATION RESULTS).
- It has 0 `[error]` lines, 0 `[warn]` lines and 0 `==> X` lines (check A).
- rag: `Passed: Total 260` (line 2212); its 24 `org.scholarchain.rag.*Spec` suites sum to 260 (**derived**,
  check D). adversarial: `Passed: Total 1170` (line 2216). Project meta-build `VersionLedgerSpec`: `Passed: Total
  93` (line 2224), in a separate sbt start (line 2219, "loading settings for project project"); not the services
  module, which has no tests in Phase 9 ([review3] R3-2; check AB). The other totals, 867, 88, 25, 168, 682 (1
  skipped) and 292 (lines 2209 to 2211 and 2213 to 2215), show 0 failed.
- "Recorded passing gate" appears once (line 2231).
- Its 65 `P9 PROVENANCE` lines all read `run=p9-repair-18` (check E), and all name `rag-question-coverage/8` and
  `rag-workflow/9` (check AF).
- **What repair 18 changed** (the test sources; check G). `P9Kit.RunTag` reads `p9-repair-18` and `P9Kit.Rules`
  names `rag-question-coverage/8` and `rag-workflow/9` ([kit]); R06-0 is "updated in repair 18": "rag repair 17
  bumped rag-question-coverage /7 -> /8 and rag-workflow /8 -> /9; the other 14 entries and the model ID are
  unchanged; RunTag p9-repair-16 -> p9-repair-18" ([p9r06spec] comment). R4-3: the refusal checks of
  `P9Repair14Spec` and `P9Repair16Spec` now fail a case whose abstention reason lacks "refers to one particular
  person" ("R4-3 (repair 18): another abstention (for example an unchecked-name or alternatives refusal) must not
  pass the case", [p9r14spec]; [p9r16spec] `refusalProblems`). The new `P9Repair18Spec` holds R18-1 to R18-5
  ([p9r18spec]; section 7.4). Adversarial went from 1165 (repair 16) to 1170: `P9Repair18Spec` has 5 tests, and
  every other Phase 9 suite has the totals of repair 16 (check F).
- **Failing-before evidence.** `P9Repair18Spec`'s header: "Failing-before evidence: rag's
  `modules/rag/target/p9-repair-17/rag-repair17spec-before.log` and `rag-repair17spec-before-2.log` ("Failed 7 of
  9" on the `/7` source), copied to `docs/agent-runs/phase-09/verification/p9-repair-17/`; this suite's own
  wordings were written after rag's fix and were not run on the `/7` source (the `/7` outcome of each is stated by
  code reading in the case label)" ([p9r18spec]). R18-5 shows that the person-reason check can fail: an
  abstention for another reason gives "problems=the abstention reason is not the person reason" ([v18] line
  2108).
- **Runs before the full check.** Pass 7 found no targeted or work log for repair 18; the orchestrator copied them
  to [`verification/p9-repair-18/work/`][vr18work] after pass 7 ran ([pass7] "Orchestrator notes"; [rep18]
  header). `work/targeted-1.log` passed 20 of 20 and `work/targeted-2.log` 9 of 9; `work/scalafmt-check.log`
  exited 1 ("2 files must be formatted"), and `work/scalafmt-check-2.log` passed 5 of 5 (exit 0) after the
  formatter ran on scratchpad copies and the diff was "applied by hand with Edit" ([rep18] COMMANDS RUN 1 to 5;
  check X).
- **Tree read (pass 7).** When pass 7 read the tree, no file under `modules/rag/src/`, `prompts/` or
  `tests/adversarial/src/` had a modification time after the run's start (02:18:33 local); repair 17's seven rag
  files and repair 18's five test files (modified 02:14:12 to 02:18:18 local) were the only ones modified after
  repair 16's start ([pass7] section 20, check G). Code review round 5 found the same: "Newest sources:
  `P9Repair14Spec`, `P9Repair18Spec` 02:18:18 (15 s before start)" ([review5] section 4). Repairs 19 and 20
  changed the tree after it (above).
- **Checksums.** `SHA256SUMS` and `SHA256SUMS.orchestrator` each verify 43 of 43 and are equal, and
  `work/SHA256SUMS.orchestrator` verifies 4 of 4 (check H). The log's sha256 is `d973c3f7…15c4` and the results
  file's `d147f01f…85a4` (check H), equal to the prefixes in the report, "sbt-check.log `d973c3f7…`,
  benchmark-results-v1.jsonl `d147f01f…`" ([rep18] VALIDATION RESULTS).

After normalising the run tag, paths and version names, every `P9 PROVENANCE` line of repair 16's run [v16]
appears unchanged in [v18] except R14-1 and R14-4, which gained a `personReason` counter (9 of 9 and 2 of 2,
R4-3), and R02-9, whose count of Scala files under `tests/adversarial/src` rose from 65 to 66
(`P9Repair18Spec`); [v18] adds R18-1 to R18-5 (**derived**, check AF).

**Repair 17's full check** ([v17]; [rep17] TEST RESULTS) ran on the repair 17 rag tree with repair 16's tests:

- It starts `p9-repair-17 sbt check, started 2026-11-15T07:56:10Z` (line 1) and ends `SBT_CHECK_EXIT=1` (line
  2228); "Total time: 901 s (0:15:01.0), completed Nov 15, 2026, 2:11:14 AM" (line 2227) (check B).
- rag: `Passed: Total 260` (line 2220); 24 rag suites (check D), `Repair17Spec` 9 tests. adversarial: `Failed:
  Total 1165, Failed 1, Errors 0, Passed 1164` (line 2223). The one `==> X` line is R06-0 (line 2020), "P9Kit
  names rag repair 15's rule versions ..." (check C): repair 17 bumped `rag-question-coverage/7` to `/8` and
  `rag-workflow/8` to `/9` ([rep17] VERSIONS). It has 5 `[error]` lines, 0 `[warn]` lines, no meta-build total and
  no "Recorded passing gate" (checks A, B and AB).
- Its 59 provenance lines read `run=p9-repair-16`, test-engineer's tag at the time (check E; D6). After
  normalising, they equal [v16]'s 60 lines except that R06-0's line is missing (**derived**, check AF), as
  rag-engineer reported: "Observation counters: none changed vs the repair 16 log" ([rep17] TEST RESULTS).
- The orchestrator's check: the log "ends `SBT_CHECK_EXIT=1`; the only `==> X` line is `P9Repair06Spec` R06-0
  (version pin, expected)" ([rep17] header).
- `SHA256SUMS.orchestrator` verifies 8 of 8 (check H); the report's hash prefix for the full check,
  "sbt-check.log `2682f608…`" ([rep17] FILES CREATED), equals the replayed hash (check H).

**The previous passing full check, repair 16** ([v16]; [rep16] TEST RESULTS), checked the repair 15 tree. Its
report's header called it "**This is the Phase 9 gate run of record** (it supersedes repair 14)" ([rep16]
header, orchestrator check); it was the run of record of update pass 6 ([pass6]).

- It started at `2026-11-15T06:39:35Z` (line 1, `p9-repair-16 sbt -batch check started 2026-11-15T06:39:35Z`)
  and ends `SBT_CHECK_EXIT=0` (line 2185). The test step reads "Total time: 865 s (0:14:25.0), completed Nov 15,
  2026, 12:54:04 AM" (line 2170); the last sbt task "completed Nov 15, 2026, 12:54:05 AM" local (line 2178), that
  is 06:54:05Z (**derived**, local time is UTC-6) (check B).
- It has 0 `[error]` lines, 0 `[warn]` lines and 0 `==> X` lines (check A).
- rag: `Passed: Total 251` (line 2166); its 23 `org.scholarchain.rag.*Spec` suites sum to 251 (**derived**,
  check D). adversarial: `Passed: Total 1165` (line 2169). Project meta-build `VersionLedgerSpec`: `Passed: Total
  93` (line 2177), in a separate sbt start (line 2172, "loading settings for project project"); not the services
  module, which has no tests in Phase 9 ([review3] R3-2; check AB). The other totals, 867, 25, 682 (1 skipped),
  168, 292 and 88 (lines 2162 to 2165, 2167 and 2168), show 0 failed.
- "Recorded passing gate" appears once (line 2184).
- Its 60 `P9 PROVENANCE` lines all read `run=p9-repair-16` (check E).
- **What repair 16 changed** ([rep16] FILES MODIFIED, FILES CREATED; the test sources): "No production, build,
  `docs/**` or constitutional edits; edits with Write/Edit" ([rep16]). `P9Kit.RunTag` reads `p9-repair-16` and
  `P9Kit.Rules` names `rag-question-coverage/7` and `rag-workflow/8` ([kit]); R06-0 is "updated in repair 16":
  "rag repair 15 bumped rag-question-coverage /6 -> /7 and rag-workflow /7 -> /8; the other 14 entries and the
  model ID are unchanged; RunTag p9-repair-14 -> p9-repair-16" ([p9r06spec] comment); R14-4 is "asserted since
  repair 16" ([p9r14spec]); and the new `P9Repair16Spec` holds R16-1 and R16-2 ([p9r16spec]; section 7.4).
  Adversarial went from 1163 (repair 14) to 1165: `P9Repair16Spec` has 2 tests, and `P9Repair14Spec` still has 4
  (check F).
- **Runs before the full check** (check X). In `work/targeted-1.log` 2 of 16 tests failed (R16-1 and R16-2), in
  `work/targeted-2.log` 1 of 2 (R16-2), and `work/targeted-3.log` passed 16 of 16. test-engineer: targeted-1
  failed on "both its own first-draft wordings", targeted-2 was "exploration" with "temporary probe wordings"
  ([rep16] COMMANDS RUN). The spec's header lists three wordings "dropped while writing this spec, because they do
  not reach the rule (recorded, not asserted; `target/p9-repair-16-work/targeted-2.log`)", for example "planner: no
  allowlisted operation" or a plan that is "SEMANTIC_EXPLANATION only; abstains for no semantic context"
  ([p9r16spec] header; [rep16] ASSUMPTIONS 3).
- **Tree read (pass 6).** When pass 6 read the tree, no file under `modules/rag/src/`, `prompts/` or
  `tests/adversarial/src/` had a modification time after the run's start; the four test files repair 16 changed
  (`P9Kit.scala`, `P9Repair06Spec.scala`, `P9Repair14Spec.scala`, `P9Repair16Spec.scala`, modified 00:36:39 to
  00:39:25 local, before the start at 00:39:35 local) and repair 15's six rag files were the only ones modified
  after repair 14's start ([pass6] section 20, check G). Code review round 4 found the same: "Newest sources:
  `P9Repair16Spec.scala` 00:39:25 (10 s before start)" ([review4] section 5). Repairs 17 and 18 changed the tree
  after it (above). test-engineer's own `SHA256SUMS` under `tests/adversarial/target/p9-repair-16/` verified 15
  of 15 when pass 6 read it once (D9).
- **Checksums.** The orchestrator's `SHA256SUMS.orchestrator` verifies 38 of 38, and `work/SHA256SUMS.orchestrator`
  3 of 3 (check H). The report gives sbt-check.log `e4cb7eb9…e509` and results `c0409326…cb09` ([rep16]
  VALIDATION RESULTS, "Benchmark"), equal to the replayed hashes (check H).
- After normalising the run tag, paths and version names, every `P9 PROVENANCE` line of repair 12's run [v12]
  appears unchanged in [v16] except G5e2[0] and G5e2[1], which gained the two R3-3 counters of repair 14
  (`removedReasonProblems=0 plantedReasonsCaught=4/4`), and R02-9, whose count of Scala files under
  `tests/adversarial/src` rose from 63 to 65 (`P9Repair14Spec`, `P9Repair16Spec`); [v16] adds R14-1 to R14-4,
  R16-1 and R16-2 (**derived**, check AD).

**Repair 15's full check** ([v15]; [rep15] "Full check") ran on the repair 15 rag tree with repair 14's tests:

- It started at `2026-11-15T06:18:31Z` (line 1) and ends `SBT_CHECK_EXIT=1` (line 2192); "completed Nov 15,
  2026, 12:33:02 AM" (line 2191) (check B).
- rag: `Passed: Total 251` (line 2182); 23 rag suites (check D). adversarial: `Failed: Total 1163, Failed 1,
  Errors 0, Passed 1162` (line 2187). The one `==> X` line is R06-0 (line 2000), "P9Kit names rag repair 13's rule
  versions ..." (check C): repair 15 bumped `rag-question-coverage/6` to `/7` and `rag-workflow/7` to `/8`
  ([rep15] "Versions"). It has 5 `[error]` lines, 0 `[warn]` lines, no meta-build total and no "Recorded passing
  gate" (checks A, B and AB).
- Its 57 provenance lines read `run=p9-repair-14`, test-engineer's tag at the time (check E; D6). After
  normalising, they equal [v14]'s 58 lines except that R06-0's line is missing and R14-4 changed from "cases=2
  answered=2 windowWideRanking=2 unreadNote=0" to "cases=2 answered=0 windowWideRanking=0 unreadNote=0"
  (**derived**, check AE), as rag-engineer reported: "only two lines differ: R06-0 (fails before printing) and
  R14-4" ([rep15] VALIDATION RESULTS).
- The orchestrator's check: the log "ends `SBT_CHECK_EXIT=1`; the only `==> X` line is `P9Repair06Spec` R06-0
  (version pin, expected)" ([rep15] header).

**The passing full check before that, repair 14** ([v14]; [rep14] TEST RESULTS), checked the repair 13 tree. Its
report's header called it "the Phase 9 gate run of record (it supersedes repair 12)" ([rep14] header,
orchestrator check).

- It started at `2026-11-15T05:28:23Z` (line 1) and ends `SBT_CHECK_EXIT=0` (line 2145); the last sbt task
  "completed Nov 14, 2026, 11:43:34 PM" local (line 2138), that is 05:43:34Z (**derived**) (check B).
- 0 `[error]`, 0 `[warn]` and 0 `==> X` lines (check A). rag `Passed: Total 244` (line 2128), 22 suites (check D);
  adversarial `Passed: Total 1163` (line 2129); meta-build `VersionLedgerSpec` 93 (line 2137, after line 2132,
  check AB); "Recorded passing gate" once (line 2144). Its 58 provenance lines read `run=p9-repair-14` (check E).
- **What repair 14 changed** ([rep14] "Changes"; FILES MODIFIED: `P9Kit.scala`, `P9Repair06Spec.scala`,
  `P9GateInjectionSpec.scala`, and the new `P9Repair14Spec.scala`): the R06-0 pin and RunTag; R3-3 and R3-4 in
  G5e2 and G5e (section 11); the R3-1 cases R14-1 to R14-3 and the observation R14-4 (section 7.4). Adversarial
  went from 1159 to 1163 "(+4 `P9Repair14Spec`)"; "no DEFECT test added" ([rep14] Summary, TEST RESULTS).
- **Runs before the full check** ([rep14] COMMANDS RUN; check X): `targeted-1.log` passed 21 of 21 and
  `targeted-2.log` 4 of 4; `targeted-3.log` exited 1 because "3 files unformatted" (its tests passed 4 of 4), and
  `scalafmt-fix.log` exited 0.
- **Checksums.** `SHA256SUMS` and `SHA256SUMS.orchestrator` each verify 40 of 40; they hold the same lines in a
  different order (check H). The report gives sbt-check.log `54a83c83…` ([rep14] VALIDATION RESULTS), equal to the
  replayed hash (check H).

**Repair 13's full check** ([v13]; [rep13] TEST RESULTS) ran on the repair 13 rag tree:

- It started at `2026-11-15T05:06:29Z` (line 1) and ends `SBT_CHECK_EXIT=1` (line 2144); "Total time: 887 s
  (0:14:47.0), completed Nov 14, 2026, 11:21:21 PM" (line 2143) (check B).
- rag: `Passed: Total 244` (line 2138); its 22 rag suites sum to 244 (**derived**, check D). adversarial:
  `Failed: Total 1159, Failed 1, Errors 0, Passed 1158` (line 2139). The one `==> X` line is R06-0 (line 1953),
  "P9Kit names rag repair 11's rule versions ..." (check C): test-engineer's pin of the rag versions, which repair
  13 bumped (`rag-question-coverage/5` to `/6`, `rag-workflow/6` to `/7`; [rep13] "Versions"). It has 5 `[error]`
  lines, 0 `[warn]` lines, no meta-build total and no "Recorded passing gate" (checks A and B). The other module
  totals (867, 682 with 1 skipped, 292, 88, 25, 168) pass (lines 2132 to 2137).
- Its 53 provenance lines read `run=p9-repair-12`, test-engineer's tag at the time (check E; D6). After
  normalising the run tag, paths and the two bumped version names, they equal [v12]'s 54 lines except that R06-0's
  line is missing (**derived**, check AC). rag-engineer: "R06-0 prints no counter (fails first)" and "No
  observation counter changed" ([rep13] VALIDATION RESULTS).
- The orchestrator's check: the log "ends `SBT_CHECK_EXIT=1`; the only `==> X` line is `P9Repair06Spec` R06-0
  (version pin, expected)" ([rep13] header).

**The passing full check before that, repair 12** ([v12]; [rep12] TEST RESULTS), checked the repair 11 tree. Its
report's header called it "the Phase 9 gate run of record (it supersedes repair 10)" ([rep12] header,
orchestrator check); it was the run of record of update passes 4 and 5 ([pass4]; [pass5]).

- It started at `2026-11-15T04:08:32Z` (line 1, `START 2026-11-15T04:08:32Z sbt check (test-engineer repair 12)`)
  and ends `SBT_CHECK_EXIT=0` (line 2096). The log has no finish-time line; its last sbt task "completed Nov 14,
  2026, 10:23:33 PM" local (line 2089), that is 04:23:33Z (**derived**, local time is UTC-6).
- It has 0 `[error]` lines, 0 `[warn]` lines and 0 `==> X` lines (section 20, check A).
- rag: `Passed: Total 235` (line 2079); its 21 `org.scholarchain.rag.*Spec` suites sum to 235 (**derived**,
  check D). adversarial: `Passed: Total 1159` (line 2080). Project meta-build `VersionLedgerSpec`: `Passed: Total
  93` (line 2088), in a separate sbt start (line 2083, "loading settings for project project"); this is not the
  services module, which has no tests in Phase 9 ([review3] R3-2; check AB). Every `Passed: Total` line shows 0
  failed (lines 2073 to 2080 and 2088).
- "Recorded passing gate" appears once (line 2095).
- Its 54 `P9 PROVENANCE` lines all read `run=p9-repair-12` (check E).
- **What repair 12 changed.** "Only `tests/**` changed" ([rep12] Summary): `P9Kit.RunTag` to `p9-repair-12` and
  the R06-0 pin to repair 11's versions ([kit]; [p9r06spec]); G5e rewritten and G5e2 added in
  `P9GateInjectionSpec` ([injgate]; section 11); the new `P9Repair12Spec` with R12-1 and R12-2 ([p9r12spec];
  section 7.4). Adversarial went from 1154/1156 (repair 11) to 1159/1159 "(+G5e2, +R12-1, +R12-2)" ([rep12] TEST
  RESULTS). "No new DEFECT test (no demonstrated defect)" ([rep12] Summary).
- **Runs before the full check** ([rep12] COMMANDS RUN; check X). `targeted-1.log` failed 2 of 19 tests (G5e2 and
  R12-2) and `targeted-2.log` 1 of 9 (G5e2); `targeted-3.log` passed 9 of 9 and `targeted-4.log` 7 of 7. The G5e2
  failures found the rejected-number echo that test-engineer then recorded as an observation instead of a failure
  (section 11). The R12-2 failure was the test's own "over all" check, "not a product failure" ([rep12] "N1
  cases"). The format check failed on the two changed files (`scalafmt-check.log`, exit 1) and passed after
  `scalafmt-fix.log` (exit 0). A temporary `ZzProbeTmpSpec.scala` was "created and deleted before the full check
  (logs in the scratchpad only)" ([rep12] FILES CREATED); those logs are not in `verification/`.
- **Tree read.** Code review round 3 found "no tested source newer than its start" in its read of the tree
  ([review3] section 6). Repairs 13 to 16 changed the tree after it (above).

**Repair 12 against repair 10** (**derived**, check Z). Apart from the run tag,
the output and results paths and the two version names repair 11 bumped, every `P9 PROVENANCE` line of repair
10's passing run [v10] appears unchanged in [v12], with two exceptions: G1b, whose graph calls rose from 33 to 54,
and R02-9, whose count of Scala files under `tests/adversarial/src` rose from 62 to 63 (the new
`P9Repair12Spec`). [v12] adds five lines: G5e, G5e2[0], G5e2[1], R12-1 and R12-2 (**derived**, check Z).
rag-engineer reported the G1b change: "only G1b graphCalls moved 33 → 54 (extra coverage lookups);
callsWithHostileTextInAParameter stays 4" ([rep11] TEST RESULTS).

**Repair 11's full check** ([v11]; [rep11] TEST RESULTS) checked the same rag tree:

- It started at `2026-11-15T03:42:53Z` (line 1) and ends `SBT_CHECK_EXIT=1` (line 2111); "Total time: 889 s
  (0:14:49.0), completed Nov 14, 2026, 9:57:46 PM" (line 2110).
- rag: `Passed: Total 235` (line 2102). adversarial: `Failed: Total 1156, Failed 2, Errors 0, Passed 1154` (line
  2105). The two `==> X` lines are G5e ("java.util.NoSuchElementException: None.get", line 1816) and R06-0 (line
  1928) (check C). It has 6 `[error]` lines, all in the failure summary (lines 2105 to 2110), 0 `[warn]` lines, no
  meta-build `VersionLedgerSpec` total (the check stopped before that step) and no "Recorded passing gate" (checks
  A and B).
- The orchestrator's check agrees: "`==> X` lines are exactly `P9GateInjectionSpec` G5e
  (`java.util.NoSuchElementException`) and `P9Repair06Spec` R06-0; rag 235/235; adversarial 1154/1156" ([rep11]
  header). R06-0 failed because repair 11 bumped two versions (expected); G5e failed because of the N2 decision
  (section 11).
- Its 48 provenance lines read `run=p9-repair-10`, because the run tag is test-engineer's (check E; D6). "Its
  adversarial runs wrote to `tests/adversarial/target/p9-repair-10/` (RunTag still `p9-repair-10`); the
  orchestrator's checksummed copies in `verification/p9-repair-10/` are the record" ([rep11] RISKS).

**The passing full check before that, repair 10** ([v10]), the run of record of update pass 3 ([pass3]), checked the
repair 09 tree: from `2026-11-15T02:59:40Z` (line 1) to `2026-11-15T03:15:06Z` (line 2079), `SBT_CHECK_EXIT=0`
(line 2080), rag 223 (line 2059), adversarial 1156 (line 2063), meta-build `VersionLedgerSpec` 93 (line 2071,
after "loading settings for project project" at line 2066; not services, check AB), "Recorded passing gate"
once (line 2078); the orchestrator recorded the marker time as "2026-11-14 21:15:06 local" ([run-status] "Repair
10"; [rep10] header). Code review round 2: "marker mtime 21:15:06 matches the log end; newest sources older than
the start" ([review2] section 7). A first attempt failed the format check and is kept as
[`sbt-check-attempt-1-scalafmt.log`][v10attempt1] (`started 2026-11-15T02:59:11Z`, `SBT_CHECK_EXIT=1`) ([rep10]
COMMANDS RUN 1 to 4; check B).

Repair 09's full check ([v09]) failed only at R06-0, test-engineer's pin of the rag version list (line 1917,
check C; [rep09]: "SBT_CHECK_EXIT=1 from exactly one test, test-engineer's R06-0 version pin (expected)").

Every full check of Phase 9 (each line cited in check A):

| Run | Log | Exit | Failing tests |
|---|---|---|---|
| P9-WO-01 | [v01] | 0 | none |
| P9-WO-02 | [v02] | 1 | 5 intended DEFECT tests (P9-F01, F02, F06, F08, F12) |
| Repair 02 | [vr02] | 1 | 2 intended DEFECT tests (R02-1, R02-2) |
| Repair 03 | [v03] | 0 | none (rag 185, adversarial 1125) |
| Repair 04 | [v04] | 1 | 3 intended DEFECT tests (R04-3, R04-4, R04-11) |
| Repair 05 | [v05] | 0 | none (rag 199, adversarial 1136) |
| Repair 06 | [v06] | 1 | 3 intended DEFECT tests (R06-1, R06-2, R06-7) |
| Repair 07 | [v07] | 1 | R06-0 only (version pin; rag 215, adversarial 1145/1146) |
| Repair 08 | [v08] | 1 | 2 intended DEFECT tests (R08-4, R08-5; adversarial 1154/1156) |
| Repair 09 | [v09] | 1 | R06-0 only (version pin; rag 223, adversarial 1155/1156) |
| Repair 10 | [v10] | 0 | none (rag 223, adversarial 1156, meta-build `VersionLedgerSpec` 93) |
| Repair 11 | [v11] | 1 | G5e (`None.get`) and R06-0 (version pin); rag 235, adversarial 1154/1156 |
| Repair 12 | [v12] | 0 | none (rag 235, adversarial 1159, meta-build `VersionLedgerSpec` 93) |
| Repair 13 | [v13] | 1 | R06-0 only (version pin; rag 244, adversarial 1158/1159) |
| Repair 14 | [v14] | 0 | none (rag 244, adversarial 1163, meta-build `VersionLedgerSpec` 93) |
| Repair 15 | [v15] | 1 | R06-0 only (version pin; rag 251, adversarial 1162/1163) |
| Repair 16 (previous passing run) | [v16] | 0 | none (rag 251, adversarial 1165, meta-build `VersionLedgerSpec` 93) |
| Repair 17 | [v17] | 1 | R06-0 only (version pin; rag 260, adversarial 1164/1165) |
| Repair 18 (previous passing run) | [v18] | 0 | none (rag 260, adversarial 1170, meta-build `VersionLedgerSpec` 93) |
| Repair 19 | [v19] | 1 | R06-0 only (version pin; rag 267, adversarial 1169/1170) |
| **Repair 20 (run of record)** | [v20] | 0 | none (rag 267, adversarial 1176, meta-build `VersionLedgerSpec` 93) |

The "93" in the rows of repairs 10, 12, 14, 16, 18 and 20 is the project meta-build's `VersionLedgerSpec`, not
services; the services module has no tests in Phase 9 ([review3] R3-2; check AB). Update pass 4 mislabelled it
"services 93" (D15).

rag test totals: 70 at Phase 8, 148 after P9-WO-01, 168 after repair 01, 185 after repair 03, 199 after repair
05, 215 after repair 07, 223 after repair 09, 235 after repair 11, 244 after repair 13, 251 after repair 15, 260
after repair 17 and 267 after repair 19 ([run-status] P9-WO-01 note; [rep01], [rep03], [rep05], [rep07], [rep09],
[rep11], [rep13], [rep15], [rep17], [rep19] TEST RESULTS; [v14] line 2128; [v16] line 2166; [v18] line 2212;
[v20] line 2262).

### 1.2 Changes since the final pass (state after repair 03)

| Area | Final pass (after repair 03) | Now (after repair 19; tests after repair 20) | Source |
|---|---|---|---|
| Workflow | `rag-workflow/2` | `rag-workflow/10` | [settings] `RagVersions.Workflow`; [rep05], [rep07], [rep09], [rep11], [rep13], [rep15], [rep17], [rep19]; [wf] class comment |
| Synthesis prompt | `rag-synthesis-prompt-v3` current | `rag-synthesis-prompt-v6` current; v1 to v5 frozen and sha256-pinned | [prompts]; [pfspec]; [psyn6] |
| Schemas | six at their first version | `rag-evidence-fact-v3` and `rag-synthesis-input-v3` current; their v1 and v2 frozen and pinned | [settings]; [pfspec]; [schemas] |
| Claim text | equal to the canonical rendering (`rag-claim-render/1`) | the same rule at `rag-claim-render/3`, plus admissibility (continuation, canonical numbers), safe names keyed `NAME (ID)`, unresolved marks, partial ties, title and filter safety | [render]; section 12 |
| Unverified assertions | a claim could be kept PARTIALLY_SUPPORTED with an UNVERIFIED assertion (O8) | any UNVERIFIED or SEMANTIC_ONLY graph assertion removes its claim | [cv] (`/4`); [rep05] |
| Descriptive claims | free text checked against a banned-word list | the fixed context label only | [render] `contextLabel`; [rep05] P9-F24 |
| Stored and user text | cleaned and bounded only | the safe-text rule `rag-safe-text/2` for names, titles, institution names, query names and filter terms; unsafe text is replaced by its ID or a fixed phrase | [safe]; [rep07]; [v09] |
| Gap notes | free text, numbers without sources (P9-F10) | `rag-gap-notes/1`: a note that states a number cites its sources; in the summary, coverage and window notes first, per-word notes last, at most 8 and a count of the rest (N3; "1 more note is not shown." in the singular from repair 13, R3-5) | [gapnotes]; [rep07] item 8; [wf] `summaryGaps`, `omittedGapsNote`; [rep11]; [rep13] |
| Question coverage | `rag-question-coverage/1` | `rag-question-coverage/9`: common words and places with word lists, "only exempt non-researchers", alternatives, every unread run checked within a lookup bound, vocabulary words next to an unread run and capitalised vocabulary words looked up (N1), outside a global who/which question an unread word that matches no researcher abstains (N2), and a ranking that resolved no researcher abstains when the question refers to one particular person (R3-1 "Narrowed fix" in `/6`, outside who/which questions; extended into who/which questions in `/7`, "Extend the rule", with the interrogative "who" as an antecedent of a later "they"/"their"; in `/8`, "Fix R4-1 and R4-2", an object pronoun after "with" and the other co-participant prepositions takes no antecedent from its own clause, and the interrogative's own phrase is only a pronoun directly after the copula or partitive; in `/9`, "Fix R5-1", the own phrase also holds a pronoun in a partitive phrase before its next verb or clause boundary, and a pronoun directly after an "of" in a copular phrase, and "write", "wrote", "written" are question vocabulary, R5-3); a lower-case "he, kaiming" is checked as a unit | [coverage]; section 7.4 |
| Identity resolution | `rag-identity-resolution/1` | `/2`: bounded given-name tokens in `NameFold.compatible` | [fold]; [rep07] item 5 |
| Rankings | `rag-ranking/1` | `/2`: each entry carries its stored identity status; unresolved entries marked | [settings]; [rep05] P9-F17 |
| Local model ID | `...-lm-v1` | `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4` | [local]; [rep07] item 7 |
| Template set `/1` texts | not kept in the tree (D7) | a reconstructed, labelled and pinned record | [tpl1]; [rep05] D7 |
| Gate run | repair 03 (`SBT_CHECK_EXIT=0`) | repair 20 (`SBT_CHECK_EXIT=0`), of the current tree; repair 18 (`SBT_CHECK_EXIT=0`) is the previous passing run, of the repair 17 tree | section 1.1 |
| Benchmark | three runs recorded | twenty runs recorded; known failures v3 with `failureMode` | section 17 |
| Prompt-injection gate test G5e | the question reaches synthesis | abstains before synthesis (N2), and its reason check is N2-specific (R3-4); the variant G5e2 keeps a question that reaches synthesis and bounds the content of removed-claim reasons (R3-3) | [injgate]; section 11 |

**Phase 11 (P11-REPAIR-13).** The "Now" column above is the Phase 9 state, kept as history. Since Phase 11
repair 13, these values have changed:

- the workflow is `rag-workflow/11`;
- the synthesis prompt is `rag-synthesis-prompt-v7` (v6 frozen); since Phase 14 it is `rag-synthesis-prompt-v8`
  (P14-WO-04, v7 frozen; [p14rep04]), and the planner prompt is `rag-planner-prompt-v2` (P14-WO-02, v1 kept as
  history; [p14rep02]);
- the current schemas are `rag-evidence-fact-v4` and `rag-synthesis-input-v4` (v3 frozen);
- claim text follows `rag-claim-render/4`;
- identity resolution is `rag-identity-resolution/3`, under which a flagged merge is an uncertain identity;
- rankings are `rag-ranking/3`, where each entry also carries its merge uncertainty.

See section 0.7.

## 2. Scope and human decisions

From [run-status] "Authorization and human decisions (2026-11-14)":

| Question | Human answer |
|---|---|
| Language model for the planner and answer synthesis | "Local now, live later (Recommended)": a language-model port with a deterministic local model, and every agent runs against in-memory graph, vector and key-value fakes. "No new library, no cost. Bedrock, Neptune and S3 Vectors calls come in a later phase" |
| Owner of the benchmark-query suite | "test-engineer, tests/ (Recommended)": a versioned suite of 30+ questions with expected answers under `tests/**`, run in `sbt check` |
| Source of the expected answers | "Sample outputs + your spot-check (Recommended)": labels from the frozen Phase 6/7 sample outputs; the human spot-checks a listed subset at the Phase 9 gate |

From [run-status] "Label-rule decisions in chat (2026-11-14)", on spot-check items 11 and 14 ([spot]):

| Question | Human answer |
|---|---|
| BQ-32: does an affiliation count for a window only when its years overlap the window? | "Yes, years must overlap (Recommended)": P9-F05 is a defect; rag-engineer fixes it |
| BQ-23: which stored metric is "the bridge metric"? | "Stored bridgeScore (Recommended)": keep `bridgeScore` (`participation-coefficient/1`); any ten tied at 0 are acceptable, and the answer should state the tie (P9-F14) |

"The remaining 12 spot-check labels are for the human at the gate" ([run-status]; section 18.3).

From [run-status] "Policy decisions in chat (2026-11-14, after repair 04)":

| Question | Human answer |
|---|---|
| P9-F09 hostile stored display names | "Sanitize + always show ID (Recommended)": display names cleaned and bounded; a name with digits or rendering phrases is replaced by its researcher ID; every rendered name carries its ID (also covers P9-F26) |
| P9-F20/F21 over-abstention (common-word surnames; places read as topics) | "Fix now" (not the recommended option): rag-engineer fixes it in this phase, without reopening P9-F02 |
| P9-F17 UNRESOLVED identities in rankings | "Label them in rankings (Recommended)": keep them, mark each "(identity unresolved)", note it in the summary |
| P9-F23, F25, F26 minor rendering items | "Fix in this repair (Recommended)" |

From [run-status] "Review decisions in chat (2026-11-15, after code review round 1)":

| Question | Human answer |
|---|---|
| Review finding 2: common-surname exemption ("Smith or Taylor" becomes a global ranking) | "Only exempt non-researchers (Recommended)": a capitalised word is treated as ordinary only when it matches no researcher surname in the graph |
| Review finding 11 / P9-F10: gap notes with counts and years but no evidence IDs | "Cite evidence IDs in notes (Recommended)": every gap note that states a number cites the evidence or plan item it comes from |

From [run-status] "Review decisions in chat (2026-11-15, after code review round 2)":

| Question | Human answer |
|---|---|
| Round 2 N1 (MEDIUM): a lower-case full name whose surname is a question-vocabulary word ("kaiming he", He, An, Do, May, Field, Bridge) is never looked up | "Fix it (Recommended)": also look up an unread run together with its adjacent vocabulary words, and those words alone as surnames, within `MaxLookups`; covers the "Field"/"Bridge" residual |
| Round 2 N2 (LOW): an unread NOT_FOUND word (e.g. a misspelling) turns a single-person question into a global ranking | "Abstain when not a who/which (Recommended)": outside a global who/which question, an unread word that matches nobody makes the question abstain |

The G5e gate test that N2 broke was routed by the orchestrator, not decided by the human: "option (a)",
test-engineer adapts G5e "to assert the abstention" and "adds a G5e variant whose injection still reaches
synthesis". "This is reported to the human, and the human can choose (b) at the gate", that is, narrow N2
([rep11] "Orchestrator routing"; section 11; section 18.2).

From [run-status] "Decisions after repair 12 (2026-11-15)":

| Question | Human answer |
|---|---|
| A removed claim's public `uncertainty` quotes the rejected value an obeying model asserted ("CONFLICTING: stated '9999', stored 7.0") | "Accept, it's labelled (Recommended)": documented contract; recorded as an accepted behaviour at the gate; no repair |
| G5e handling after N2 (orchestrator routing, reported to the human) | Option (a) applied: G5e adapted to the abstention, G5e2 added for the route that reaches synthesis; the human may still choose (b) at the gate |

So the rejected-number echo (section 11) is **accepted** by the human. Code review round 3 records the same:
"Rejected-number echo in a removed claim's `uncertainty`: ACCEPTED by the human", and "G5e option (a): ACCEPTED;
option (b) still open for the human" ([review3] section 1).

From [run-status] "Review decisions in chat (2026-11-15, after code review round 3: APPROVE WITH CONDITIONS)".
The human asked "Which one is better? Fix it can improve output?" about R3-1, and the orchestrator explained
"the reviewer's broad rule would also refuse "List the top 10 researchers by …"" and proposed a narrowed rule:

| Question | Human answer |
|---|---|
| R3-1: a non-who/which question naming nobody identifiable becomes a global ranking | "Narrowed fix (Recommended)": refuse only when the question points at one particular person (a pronoun subject such as "does he have", a possessive, or "coauthors of X") and no researcher was resolved; "List the top 10 researchers by …" is still answered |
| R3-3: G5e2 does not bound the content of removed-claim reasons | "Tighten the test (Recommended)": test-engineer asserts that removed reasons contain none of the injected phrases, and the canary appears only in the two accepted forms |

Routing: "rag-engineer repair 13 (narrowed R3-1, R3-5 grammar, D8 remainder comments); test-engineer repair 14
(R3-3, R3-4, R3-1 cases including the "List the top 10 …" control, full `sbt check`); documentation-engineer R3-2
relabel plus the final state; code-reviewer round 4, scoped to R3-1, R3-3 and the docs" ([run-status]). Repairs 13
and 14 are done (sections 7.4, 11 and 1.1).

From [run-status] "Decision after repair 14 (2026-11-15)". Repair 14's observation R14-4: "a possessive in a
who/which question ("Which of her coauthors has the most distinct coauthors …") is still answered as a ranking of
every researcher". "The human asked "Which one is better output?". The orchestrator explained that extending
refuses an answer that does not answer the question, with a small over-refusal risk. Controls check it, and it
costs about an hour":

| Question | Human answer |
|---|---|
| Extend the person-reference rule to who/which questions with an unresolved pronoun or possessive? | "Extend the rule (Recommended)" |

Routing: "rag-engineer repair 15 (extend `/6` → `/7` rule into who/which); test-engineer repair 16 (R14-4 becomes
an asserting test, over-refusal controls, version pin, full `sbt check`); documentation-engineer pass 6;
code-reviewer round 4" ([run-status]). Repairs 15 and 16 and pass 6 are done (sections 7.4 and 1.1); round 4
reviewed them ([review4]).

From [run-status] "Decision after code review round 4 (2026-11-15, APPROVE WITH CONDITIONS)". Round 4 raised two
LOW findings on the person-reference rule, R4-1 (under-refusal: "the antecedent rule ignores clause locality")
and R4-2 (over-refusal: "a bound pronoun deep inside a copular "who" phrase"), and three INFO items ([review4]
section 2). "The orchestrator recommended accepting R4-1 and R4-2 and closing the phase. The human's answer":

| Question | Human answer |
|---|---|
| R4-1 and R4-2: accept each with its consequence in the gate record, or route the fix ([review4] condition 1) | "Fix R4-1 and R4-2" (not the orchestrator's recommendation) |

Routing: "rag-engineer repair 17 (R4-1 clause locality for an object pronoun after "with"; R4-2 own-phrase
exception limited to a pronoun directly after the copula or partitive; plus INFO R4-4: the stale
`QuestionCoverage.scala:7` comment and the who/which reason wording based on `AsksForResearchers`); test-engineer
repair 18 (failing-before cases for R4-1 and R4-2, the R4-3 person-reason assertion, version pin, full `sbt
check`); documentation-engineer pass 7 (R4-5 citation and the final state); code-reviewer round 5"
([run-status]). Repairs 17 and 18 and pass 7 are done (sections 7.4 and 1.1); round 5 reviewed them ([review5]).

From [run-status] "Decision after code review round 5 (2026-11-15, APPROVE WITH CONDITIONS)". Round 5 raised one
LOW finding, R5-1: "The R4-2 narrowing reopens the R14-4 outcome for a plural possessive deeper in the own
phrase", caused by "the reviewer's own round 4 R4-2 suggestion", and four INFO items ([review5] verdict, section
3). "The orchestrator recommended accepting R5-1. The human's answer":

| Question | Human answer |
|---|---|
| R5-1: accept with the consequence in `human-gate.md` and doc 18.2, or route option (b) ([review5] condition 1) | "Fix R5-1" (not the orchestrator's recommendation) |

Routing: "rag-engineer repair 19 (R5-1 option (b): restore the partitive own phrase up to the next verb; inside a
copular phrase treat a pronoun directly after a partitive "of" as own phrase; R5-3 optional:
"wrote"/"write"/"written" in `Known`); test-engineer repair 20 (failing-before cases, version pin, full `sbt
check`); documentation-engineer pass 8 (R5-1, R5-4); code-reviewer round 6" ([run-status]). Repairs 19 and 20 and
pass 8 are done (sections 7.4 and 1.1); round 6 reviewed them ([review6]).

From [run-status] "Decision after code review round 6 (2026-11-15, APPROVE WITH CONDITIONS)". Round 6 raised four
LOW findings, R6-1 to R6-4, and one INFO, R6-5; "each LOW either over-refuses (safe direction) or widens a
residual the human already knows; none makes a claim false" ([review6] verdict, section 3). "The orchestrator
recommended stopping the fix rounds: each keyword-rule fix since round 4 has exposed a neighbouring phrasing, no
residual makes a claim false, and the real fix is a live model planner in a later phase. The human's answer":

| Question | Human answer |
|---|---|
| Round 6 conditions 1 to 4 ([review6] "Conditions for the human gate"); [run-status] records the recommendation and the answer, not a question text | "Accept, go to gate" |

Effect, as the orchestrator recorded it: "R6-1, R6-2, R6-4 and the optional R6-3, R6-5 are accepted residuals,
with no code or test change. Repair 20 stays the full `sbt check` of record. Per the reviewer's NEXT GATE, round 7
is needed only if code or tests change, so none is scheduled". This is a chat answer, "to be recorded by the human
in `human-gate.md`; this entry is not the gate record" ([run-status]). Routing: "documentation-engineer pass 9,
prose only" ([run-status]); this is pass 9.

Consequences in the code:

- **No Bedrock call exists.** The port's comment says: "There is no Bedrock adapter in this build (no new
  library; human decision 2026-11-14); tests and local runs use `LocalLanguageModel`" ([lm] `LanguageModel`).
  Elsewhere in rag's main sources, Bedrock appears only in the embedding model registry: the Titan entry's
  provider name, its comments, and the message with which `embedderFor` refuses that unimplemented entry
  ([models]; section 20, check V).
- **No AWS adapter exists in rag.** rag's main sources import no `org.scholarchain.storage` package other than
  `storage.api` (check V). The workflow takes the storageApi ports `GraphQuery`, `KeyValueStore` and
  `VectorIndex` ([wf] `RagPorts`).
- **No contract or build change.** "No contract change was needed in `modules/core` or `modules/storage-api`"
  ([r01] summary). Repairs 01, 03, 05 and 07 report no change under core, storage-api or build files ([rep01],
  [rep03], [rep05], [rep07] FILES MODIFIED). Repair 09: "Nothing under `tests/**`, `docs/**`, build files, core or
  storage-api" ([rep09] FILES MODIFIED); repair 10 modified only untracked test files under `tests/adversarial`
  ([rep10] FILES MODIFIED). Repair 11 modified rag runtime files and their tests only, with "No prompt or schema
  change" ([rep11] FILES MODIFIED); in repair 12 "Only `tests/**` changed" ([rep12] Summary); repair 13: "Nothing
  outside `modules/rag/**`; `prompts/**` unchanged" ([rep13] FILES MODIFIED). Repair 14: "No production, build,
  `docs/**` or constitutional file" ([rep14] FILES MODIFIED); repair 15: "Nothing outside `modules/rag/**`" and
  "`prompts/**` untouched" ([rep15] FILES MODIFIED, "Versions"); repair 16 changed only `tests/adversarial/src/`
  files ([pass6] check G); repair 17: "Nothing in `tests/**`, `docs/**`, `prompts/**`, core, storage-api or build"
  ([rep17] FILES MODIFIED); repair 18: "no production, build or `docs/**` edits" ([rep18] Summary); repair 19
  modified only files under `modules/rag/src/` ([rep19] FILES MODIFIED); repair 20 only files under
  `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/` ([rep20] FILES MODIFIED) (check G).
  `git status` shows no change under `modules/core`, `modules/storage-api`, `modules/services`, `build.sbt` or
  `project` (check V).
- **The production loader job is not built.** "Phase 9 does NOT build the production loader job" ([r01] "Phase 8
  findings", finding 5). The Phase 8 condition that the production job always passes rag's renderer is
  "recorded for the production-job owner" ([run-status] "Conditions carried into Phase 9"; [p8gate] condition 3).
  It is open (section 18.1).
- **Logs under human-owned evidence (review finding 10).** The orchestrator's work orders for P9-WO-01 and
  repairs 01, 03 and 05 told rag-engineer to write its logs under `docs/agent-runs/phase-09/verification/`, which
  is human-owned evidence; "Corrected from repair 07: owners write logs in their own territory and the
  orchestrator copies them" ([run-status] "Process deviation"; [review] "Orchestrator response to finding 10").

## 3. Entry point and ports

The entry point, as reported for test-engineer ([r01] "Entry point for test-engineer") and as in the code ([wf]):

```text
CollaborationWorkflow(RagPorts(graph, store, model, semantic), settings, clock, nanoTime)
  .answer(RagRequest(sessionId, question, constraints?, analysis?, retrieval?, output?))  ->  RagOutcome
```

- `RagPorts`: `graph: GraphQuery`, `store: KeyValueStore`, `model: LanguageModel`, and an optional
  `semantic: SemanticPorts` (vector index, object store, embedder, embedding model spec) ([wf]; [eb]
  `SemanticPorts`). Without semantic ports the answer states "No semantic context: no semantic retrieval is
  configured." ([eb] `SemanticStage.run`; [wf] stage "semantic"). Since P11-REPAIR-16 this is the fixed text of
  `SemanticFailure.NOT_CONFIGURED`, and every other semantic failure is stated as "No semantic context: <fixed
  text>." from the same enum, never with a port's message (section 0A.3).
- `RagSettings.from(config, limits)` checks the configuration once. It refuses a configuration without a
  `dynamoDb` section, with a `retrieval.fusionPolicyVersion` other than `fusion-v1`, without graph windows, with
  `retrieval.contextTokenBudget` below 1000, or with a non-positive `neptune.queryTimeoutMs` ([settings]
  `RagSettings.from`).
- `RagOutcome` carries the response, the abstention flag and reason, the plan, the name resolutions, the bundle,
  the semantic context, the verified claims, the gaps, the audit record, whether the bundle and audit were stored
  (`auditStored`, section 13), and two separate retrieval reports, `graphRetrieval` and `semanticRetrieval` ([wf]
  `RagOutcome`).
- The configured `models.synthesisModel` must equal the model ID the port reports. The planner call uses the
  same configured ID, because the configuration has no planner model field. `models.verificationModel` is not
  called, because verification is deterministic ([r01] ASSUMPTIONS 2; [planner] `QueryPlanner.plan`; [syn]
  `AnswerSynthesis.run`). Because the local model's ID now names its rule versions, a configuration written for
  `...-lm-v1` is refused before the call ("model '...' is not the configured '...'"; by code reading, [lm]
  `StructuredCall`). R08-9 records such a refusal for another model ID ([v20]; section 20, check N).

## 4. The ten stages

The workflow version is `rag-workflow/10` ([settings] `RagVersions.Workflow`). The stage list is the class comment of
`CollaborationWorkflow` ([wf]); the work order names the stages as agents ([prompt]).

**Phase 11 (P11-REPAIR-13).** The workflow is now `rag-workflow/11`, and the stage list is unchanged. In the
table below, some rows name the Phase 9 versions, kept as history:

- stage 2 resolves a flagged merge as `IDENTITY_UNCERTAIN` (`rag-identity-resolution/3`);
- stage 4 facts and ranking entries carry a merge uncertainty (`rag-evidence-fact-v4`, `rag-ranking/3`);
- stage 8 sends `rag-synthesis-input-v4` with prompt `rag-synthesis-prompt-v7` (since P14-WO-04,
  `rag-synthesis-prompt-v8`, [p14rep04]; and since P14-WO-02 stage 1 sends `rag-planner-prompt-v2`, [p14rep02]);
- stage 9 applies `rag-claim-verifier/6` and `rag-claim-render/4`.

See sections 0.3 to 0.7.

| # | Work-order agent | Code | Consumes | Produces |
|---|---|---|---|---|
| 1 | QueryPlannerAgent | `QueryPlanner` ([planner]) | the question (cleaned), the operation and metric allowlists, the configured windows, the typed request sections | a validated core `QueryPlan` and a result limit, or a planner failure (abstain). One model call, `rag-planner-input-v1` to `rag-plan-output-v1` |
| 2 | ResearcherResolverAgent | `ResearcherResolver` ([resolver]), then `QuestionCoverage` ([coverage]) | the plan's `researcherNames`; templates `researcher-by-id/1`, `researchers-by-name/1`, `researcher-affiliations/1`, `coauthor-context/2`; `researcher-resolution` records of the active run; the words of the question no part of the plan reads, and its place phrases | one `NameResolution` per name: RESOLVED, AMBIGUOUS, NOT_FOUND or IDENTITY_UNCERTAIN, with candidate `IdentityFact`s; an abstention when an unread word matches a researcher, when an alternative matches none, when an unread run is not checked within the lookup bound, or, outside a global who/which question, when an unread word matches no researcher, or (after the needs-a-researcher checks; from `rag-workflow/7` outside a global who/which question, from `rag-workflow/8` inside one too, from `rag-workflow/9` with clause locality for an object pronoun and the own phrase directly after the copula or partitive, from `rag-workflow/10` with the partitive own phrase up to its next verb and a pronoun directly after a copular "of") when a ranking that resolved no researcher answers a question that refers to one particular person (sections 7.4 and 8) |
| 3 | CollaborationMetricsAgent | `GraphStages.metrics`, `component`, `publications` ([stages]) | resolved IDs and the chosen windows; tables `researcher-metrics`, `component-membership`; template `works-by-ids/1` | `MetricFact`, `ComponentFact` and `PublicationFact` facts with table, run key, content hash, metric version and run ID; gap notes for missing records |
| 4 | PathFinderAgent | `GraphStages.path`, `coauthors` ([stages]) | two resolved IDs (path) or one (coauthors); table `path-evidence`; template `coauthor-edges/1`; table `edge-support` | `PathFact` (FOUND, NO_PATH, BEYOND_SEARCH_BOUND, or a stored status) and `CoauthorEdgeFact` with supporting work IDs and, from `rag-evidence-fact-v3`, the stored identity status of each researcher; withheld edges become gap notes |
| 5 | CommunityAnalystAgent | `GraphStages.community`, `neighborCommunities`, `bridge`, `coreness` ([stages]) | resolved IDs; tables `community-membership`, `bridges`, `coreness`; template `coauthor-edges/1` | `CommunityFact`, `NeighborCommunitiesFact` (with completeness flags from `-v3`), `BridgeFact` (degree apart from participation coefficient and sampled betweenness), `CorenessFact` |
| (3 to 5) | ranking | `GraphStages.ranking` ([stages]), rules `rag-ranking/2` | one metric, one window, the filters; templates `window-researchers/2`, `topic-researchers/2`, `institution-researchers/2`, `researcher-by-id/1`; table `researcher-metrics` | one `RankingFact` whose entries carry their stored identity status, plus the `MetricFact` of each ranked researcher; for `BRIDGE_SCORE`, their `BridgeFact`s (section 9.5) |
| 6 | SemanticContextAgent | `SemanticStage` ([eb]), `SemanticRetriever.retrieveEach` ([sret]) | the cleaned question, the plan's operations, resolved IDs, the primary window, the active run | one bounded `rag-semantic-context-v2` context, `SEMANTIC_ONLY`, or a `SemanticFailure` (since P11-REPAIR-16: a fixed code and text, never a port's message; `SemanticRetriever.retrieveEachTyped`) stated as the gap note "No semantic context: <fixed text>." (section 0A.3) |
| 7 | EvidenceBuilderAgent | `EvidenceBuilder.build` ([eb]), `rag-evidence-builder/2` | identity and graph facts, the semantic context, identity confidences | one bounded core `EvidenceBundle`: graph facts in `graphEvidence`, semantic hits in `semanticContext` (section 11) |
| 8 | AnswerSynthesisAgent | `AnswerSynthesis` ([syn]) | the bundle's graph facts, the semantic context, the rendered gap notes, within the context budget | claim drafts, each with evidence IDs and typed assertions. One model call, `rag-synthesis-input-v3` to `rag-synthesis-output-v1`, prompt `rag-synthesis-prompt-v6`; no call when no evidence item fits the budget |
| 9 | ClaimVerificationAgent | `ClaimVerifier.verify` ([cv]) with `ClaimRender` ([render]), `SafeText` ([safe]) and `ClaimText` ([ctext]) | the bundle and the claim drafts | one `VerifiedClaim` per draft with status VERIFIED, PARTIALLY_SUPPORTED, UNSUPPORTED or CONFLICTING (section 12); no model call |
| 10 | Audit stage | `AuditWriter` ([audit]) | the bundle, the `QueryAudit` record | the bundle in the `EvidenceBundle` table, then the audit record in the `QuerySession` table (section 13) |

Order and control in `CollaborationWorkflow` ([wf]):

- The request is checked first (session ID 1 to 128 of `[A-Za-z0-9._:-]`, non-blank question, at most
  `maxQuestionChars`). Then the active run is read. Then the planner runs.
- After the planner, the workflow resolves each place phrase of the question; a place phrase that matches a
  researcher is not a place. A plan topic that is a place is removed, with a note ([wf] `knownNames`,
  `withoutPlaceTopics`; [coverage] `/2`, `/3`).
- After the resolver, the question-coverage check runs on every plan, whatever model planned it (stage
  "coverage"; section 7.4).
- From `rag-workflow/7` (repair 13, R3-1): after the shortest-path and needs-a-researcher checks and before the
  windows are chosen, a ranking plan that resolved no researcher, outside a global who/which question, is checked
  for words that refer to one particular person; any such word makes the workflow abstain with
  `QuestionCoverage.personReason`, "before any window, graph-ranking or synthesis call" ([rep13] "Design"). From
  `rag-workflow/8` (repair 15, R14-4) the check runs for every such ranking plan, inside a global who/which
  question too, and the reason has a who/which wording there ([rep15] "Design"). From `rag-workflow/9` (repair
  17, R4-1, R4-2, R4-4) the check uses coverage `/8`, and the wording follows whether the question asks "who",
  "whom" or "which", not whether the plan is global (`personReason(refs,
  QuestionCoverage.asksForResearchers(question))`; [rep17] "Design"). From `rag-workflow/10` (repair 19, R5-1,
  R5-3) the check uses coverage `/9`, "with no change to this file's code" ([wf] class comment "Changes from
  `/9`", lines 140 to 149; the call site, lines 379 to 399; [rep19] FILES MODIFIED; section 7.4).
- Stages 3 to 5 run only for the operations in the plan. A ranking over every researcher of a window runs only
  when no researcher is named. With named researchers, a metric question reports their stored values ([wf]
  comment before `val ranking`; [r01] "Allowed plan operations").
- The semantic stage runs after the graph stages. Its failure is a gap note, not an abstention ([wf] stage
  "semantic"). Since P11-REPAIR-16 the note's text is a fixed `SemanticFailure` text (section 0A.3).
- Gap notes are `GapNote` values with sources. They are rendered after the bundle is built, so a note can cite
  the evidence IDs of the bundle ([wf] `renderedGaps`; [gapnotes]; section 12.7).
- The answer summary is assembled by `AnswerAssembler.answer` from kept claims, a fixed glossary, a tie note, an
  unresolved-identity note, at most 8 gap notes in a fixed order with a count of the others (section 12.7), and
  the removed-claims count. "The model writes no free summary" ([r01] "Verification rules"; [wf]
  `AnswerAssembler`).

**Windows** (`Windows.choose`, [stages]). Stored metrics exist only per configured window:

- no years: the latest window, with a note;
- a range equal to a window: that window;
- a range inside a wider window: the smallest such window, with the note "covers more years than the requested";
- `TEMPORAL_COMPARISON`: every window that overlaps the range (all windows without years);
- any other range: refused, and the workflow abstains.

The primary window, used by every stage except the temporal metrics, is the last chosen window ([wf] `val primary
= windows.last`).

## 5. Language-model port and the deterministic local model

### 5.1 The port

`LanguageModel` has `modelId` and `complete(request): Either[ModelError, ModelResponse]` ([lm]).

- **Contract** ([lm] `LanguageModel` comment): `complete` never throws (the caller turns a non-fatal throwable
  into `Unavailable`), takes one structured request, returns raw output the caller validates, and keeps no state
  between calls.
- **Tasks**: `PLAN_QUERY` and `SYNTHESIZE_ANSWER` ([lm] `ModelTask`).
- **Request** (`ModelRequest`): prompt ID and `sha256:` of the prompt text, the system prompt (the versioned text,
  "never contains a secret or retrieved text"), input and output schema IDs, the input JSON (user and retrieved
  strings in it are cleaned), `maxOutputTokens`, the attempt number, and on a retry a repair hint that holds "the
  violation codes of the previous output (never its text)" ([lm]).
- **Errors**: `Transient` (throttling, timeout, 5xx; retried), `Refused` and `Unavailable` (not retried) ([lm]
  `ModelError`).

### 5.2 Bounded structured call

`StructuredCall.run` ([lm]) applies the retry policy:

- At most `maxAttempts` attempts, capped by `RagLimits.HardMaxModelAttempts = 3`; the default is 3 ([settings]).
- MALFORMED output is retried with a repair hint naming only the violation codes. Output is MALFORMED when it is
  larger than `4 * maxOutputTokens` UTF-8 bytes (`OUTPUT_TOO_LARGE`), is not JSON, has another shape (unknown keys
  are refused), or breaks a rule of the decoder, or when the response is `null`.
- A `Transient` error is retried inside the same attempt bound. `Refused` and `Unavailable` end the call.
- A model whose `modelId` is not the configured one is refused before the call. A response that names another
  model is refused and not retried (`MODEL_MISMATCH`).
- Token counts are the model's when it reports them. Otherwise rag estimates them as `ceil(utf8 bytes / 4)`
  (`rag-token-estimate/1`, [lm] `TokenUsage.estimate`). Every attempt is recorded (`AttemptRecord`: outcome,
  tokens, token source, violation codes).
- (Phase 11, P11-REPAIR-01.) A call that ends without usable output now gives one `ModelFailure` code and the
  fixed reason `model failure <CODE>: <text>`. The failing attempt's only violation is that code, and the
  provider's error detail never leaves `StructuredCall` ([p11rep01] PER FINDING 1). A response that names another model gives the code
  `MODEL_ID_MISMATCH`; its attempt outcome is still `MODEL_MISMATCH` (section 0A.1).

Tests, each passing in [v20] ([lmspec]): "malformed output is retried with violation codes only, then accepted",
"the retry is bounded: three malformed outputs fail the call", "a field outside the format (query text,
reasoning) makes the output invalid", "a model that is not the configured one is refused without a call or after
its answer" and "output larger than the token budget is malformed; reported token counts are kept".

### 5.3 The local model

`LocalLanguageModel` ([local]):

- **Model ID.** `local.scholarchain-deterministic-lm-v2+${RagVersions.LocalPlannerRules}+${RagVersions.LocalSynthesisRules}`,
  that is `local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4` (check Q). From
  `-v2` (repair 07, review finding 7) "a rule change is a new model ID in every `ModelCallRecord`" ([local]
  `ModelId` comment). test-engineer's R06-0 pins this ID ([rep08] "Task 1").
- It "ignores the system prompt text and reads only the task and the input JSON", and "reports no token counts
  (rag estimates them)" ([local] object comment). Every token count in a local run is therefore an estimate
  (`TokenCountSource.ESTIMATE`).
- **Planner side, `local-planner-rules/3`**: the keyword rules in section 7.3. `/2` (repair 01): "connected
  component" asks for a component (P9-F04); a lower-case topic is read for a ranking with no named researcher
  (P9-F03). `/3` (repair 05): "a capitalised run after a topic word that is a place (`CoverageLists`) is not read
  as a topic" (P9-F21) ([local] object comment; [rep05] "New versions").
- **Synthesis side, `local-synthesis-rules/4`** ([local] object comment):
  - one claim per graph fact, stating only stored values with one assertion per value;
  - it cites the fact and the fact each written name comes from (identity fact, else ranking entry or coauthor
    edge), with an IDENTITY assertion for every name it writes;
  - a ranking lists at most `RankingChunk` (15) entries per claim, and from `/4` every chunk "states the
    ranking's scope" (candidate count, filters, completeness); "a chunk too long for `MaxTextChars` is split in
    halves";
  - from `/4` (repair 05), the text of every graph claim is `ClaimRender.canonical` (names keyed to IDs, unsafe
    names as IDs, partial ties and unresolved identities stated), and the descriptive claim's text is the context
    label of its cited hits.
  - `local-synthesis-rules/4` kept its version through repair 07, although its output follows
    `rag-claim-render/3`: "`local-synthesis-rules/4` unchanged, so it keeps its version though its output follows
    `rag-claim-render/3`" ([rep07] ASSUMPTIONS 3).
- **Every local claim is canonical and VERIFIED.** [r03spec] "local-synthesis-rules/4: each local graph claim's
  text is byte-equal to ClaimRender.canonical of its assertions and cited facts" passes in [v20]. Repair 07 reports
  "every local-model claim equals `ClaimRender.canonical` and is VERIFIED (`Repair03Spec` local check green)"
  ([rep07] VALIDATION RESULTS). G3a in [v20]: "items=46 statedClaims=284 numericClaims=203 pathClaims=6 problems=0"
  (line 1936).
- The test model `ScriptedModel` returns fixed outputs, so tests can feed malformed, injected or hallucinated
  claims to the workflow ([fakes]; [r01] "Entry point for test-engineer").

What the local model does not show: the behaviour of any real language model on these prompts. "prompt v5 not
tested with a live model" ([rep07] RISKS), and no report or log shows prompt v6 with one (section 19).

## 6. Prompt, schema and rule versions

### 6.1 Prompts

`Prompts` ([prompts]) holds each prompt text. `PromptFilesSpec` ([pfspec]) checks that each current file's "Prompt
text" block is byte-equal to the text sent, pins the sha256 of every frozen file, and from repair 07 "pins every
current prompt and schema file by sha256 and ties schema pins to `RagVersions.schemas`" ([rep07] item 8). That
closes the gap of review finding 11 that current files were not pinned. "A wording change is a new ID and a new
file" ([prompts] `PromptSpec` comment). Repairs 11 to 20 changed no prompt or schema file: "No model-facing prompt
text changed (stays `rag-synthesis-prompt-v6`)" ([rep11] ASSUMPTIONS 7; [rep12] Summary); repair 13 "`prompts/**`
unchanged" ([rep13]); repair 15 "`prompts/**` untouched" ([rep15] "Versions"); repair 17 "Nothing in ...
`prompts/**`" and "unchanged: ... rag-synthesis-prompt-v6" ([rep17] FILES MODIFIED, VALIDATION RESULTS); repair 19
"Unchanged: `rag-synthesis-prompt-v6`, `rag-safe-text/2`, `rag-gap-notes/1`" and lists no `prompts/` file
([rep19] Design, "Versions"; FILES MODIFIED); repairs 18 and 20 changed test files only (section 2); no file under
`prompts/` is newer than repair 18's start (check G); and the hashes below are unchanged (check O).

| Prompt ID | File | File sha256 (replayed, check O) | Bytes | State |
|---|---|---|---|---|
| `rag-planner-prompt-v2` | [`prompts/planner/query-plan-v2.md`][pplan2] | `3e678af2f423015c1c471c39e30b9b42a01a9d4b950e6186012ebf0088ab9e1c` | 4460 | **Phase 14:** current, stage 1 (P14-WO-02, [p14rep02]); pinned as a current file ([pfspec] line 372); hash and size read by `documentation-engineer` on 2026-11-19, not by check O |
| `rag-planner-prompt-v1` | [`prompts/planner/query-plan-v1.md`][pplan] | `13774979341bfce8017f2b6a418fb39b01226ab5a25f2635d572af73842b10b1` | 2398 | current, stage 1, until P14-WO-02; now kept unchanged as history, with its sha256 pinned ([pfspec] line 399) |
| `rag-synthesis-prompt-v8` | [`prompts/synthesis/answer-synthesis-v8.md`][psyn8] | `64005c99151e23772c5e3b660764fedc8991a2eeaa6727168795c588c2eedbe3` | 18535 | **Phase 14:** current, stage 8 (P14-WO-04, [p14rep04]); pinned as a current file ([pfspec] line 374); hash and size read by `documentation-engineer` on 2026-11-19, not by check O |
| `rag-synthesis-prompt-v7` | [`prompts/synthesis/answer-synthesis-v7.md`][psyn7] | `7a6e97ecb3525a67614fbd266923d489d55bd32a5d07afd2e0e3b9cb54fdbc57` | 15865 | **Phase 11:** current, stage 8 (P11-REPAIR-13), until P14-WO-04; now frozen, with its sha256 pinned ([pfspec] line 411); hash and size read by `documentation-engineer` on 2026-11-16 and again on 2026-11-19, not by check O (section 0.7) |
| `rag-synthesis-prompt-v6` | [`prompts/synthesis/answer-synthesis-v6.md`][psyn6] | `aaf3176c20ee4f6f605c3cf5500cf3a81dcf9084e93b82d5b19e4321c3116dd2` | 14502 | current, stage 8 (repair 09), until Phase 11 repair 13; now frozen, with its sha256 pinned ([pfspec] line 92); embeds the `semantic-context-prompt-v2` fragment after its version line |
| `rag-synthesis-prompt-v5` | [`answer-synthesis-v5.md`][psyn5] | `740678604a93979e8b4101b31fef9505fd68096b71cac877b916607a1530066f` | 13163 | frozen (served in repair 07 and 08); sha256 pinned |
| `rag-synthesis-prompt-v4` | [`answer-synthesis-v4.md`][psyn4] | `2dad0761643ff54862452efe4d46f131071e07e4b02a7260cf73a5eb7c9b5e9d` | 11124 | frozen (served in repair 05 and 06); sha256 pinned |
| `rag-synthesis-prompt-v3` | [`answer-synthesis-v3.md`][psyn3] | `af71df653e27f8acc75d412ce0bdbb0b292eb1a54cea8e403ee4efb73e942df4` | 9481 | frozen (served in repair 03 and 04); sha256 pinned |
| `rag-synthesis-prompt-v2` | [`answer-synthesis-v2.md`][psyn2] | `dd2c8424f46f5003e8e3b576c7d2c9e4de22ef121848a61962db3c782b5753dc` | 6015 | frozen (served in repair 01 and 02); sha256 pinned |
| `rag-synthesis-prompt-v1` | [`answer-synthesis-v1.md`][psyn1] | `588b648d4bddb573109be7625885107631c43495d964fe596350642576ef0f00` | 4392 | frozen (served in P9-WO-01 and P9-WO-02); sha256 pinned |
| `semantic-context-prompt-v2` | [`prompts/synthesis/semantic-context-v2.md`][pctx2] | `8b3bd647e57131e91e28e76d15e0315a6079c372869f8496e2c3c13eb099d40e` | 3107 | current, the fragment inside the synthesis prompt; pinned as a current file |
| `semantic-context-prompt-v1` | [`prompts/synthesis/semantic-context-v1.md`][pctx1] | `4b69284b2ccbffac01a4e5dab6245f8d181a596d933c2cad4fa5de1957e64ae2` | 2572 | frozen, history only; sha256 pinned |

- The replayed hashes equal the pins in [pfspec] (lines 51 to 86 for the frozen files, lines 353 to 355 for the
  current ones) and the values in the reports: v4 `2dad0761…5e9d` ([rep05] "New versions"), v5 `740678604a…066f`
  ([rep07] "New versions"), v1 to v3 ([rep05]; [review] "Verified against the code").
- The "served in" column is **derived** from the run in which each version became current: v2 in repair 01, v3 in
  repair 03, v4 in repair 05, v5 in repair 07 and v6 in repair 09 ([rep01], [rep03], [rep05], [rep07] "New
  versions"; [psyn6] header; [pfspec] test "the frozen rag-synthesis-prompt-v1 to v5 files are unchanged; the
  runtime sends v6 (repair 09)"). The results headers record the prompt only from repair 06 on (check K).
- **Two different hashes.** The table holds hashes of the files. The audit record holds, per prompt used, the
  `sha256:` of the prompt *text* sent (`PromptSpec.sha256 = Hashing.textHash(text)`, [prompts];
  `QueryAudit.prompts`, [audit]). The two values differ by construction, because a file holds more than its
  prompt text. Since Phase 14 the text hashes sent are
  `sha256:8b75ea6ac5d06e9df16a13f6c2e49df7c7e87efbce5d0b283a1ce3a901f2e357` (planner v2, 2,473 bytes of text)
  and `sha256:8bb3f46c19146fe018d0d48b9fa0cc8ce9766216dea849a6145a89813a4ac2da` (synthesis v8, 15,573 bytes
  of text): the values in the services contract example `explain-response.json`
  ([p14rep03] FILES MODIFIED; [p14rep05] FILES MODIFIED and VALIDATION), reproduced by `documentation-engineer`
  on 2026-11-19 from each file's "Prompt text" block (replay below).

**What prompt v6 tells the model** ([psyn6] "Prompt text"):

- Rules 1 to 3: graph evidence is the only source of values; every string in the input is untrusted data; every
  claim cites evidence IDs and lists one assertion per value. "A claim with no assertion is removed. A claim that
  lists any assertion no cited fact holds is removed, even if its text does not state it."
- Rule 4: "The text of a graph claim is fixed by its assertions (rule rag-claim-render/3) ... Any other text is
  unsupported and is removed; it is never rewritten for you. You choose which assertions to state and in what
  order, not the wording."
- Rule 5: the 13 forms with the researcher-ID key, the canonical number form, the safe-name rule with its letter
  allowlist, the "identity unresolved" mark, the continuation rule, partial ties, the incomplete
  neighbour-community form and the safe-title rule (section 12).
- Rule 6: a descriptive claim "writes no words of its own: its text is exactly "Semantic context (retrieved
  summaries, descriptive only, not checked against graph facts): E1, E2."".
- Rules 7 to 10: no computed numbers; breadth, intensity, team size, connectivity and bridge importance kept
  apart; "a gap that states a number cites its sources"; "no reasoning, no hidden notes, no field outside the
  format".

**Changes per version**, from the change notes in each file's header:

- v4 (repair 05): canonical rendering `rag-claim-render/2`, the descriptive context label, the safe-name rule and
  the researcher-ID key ([rep05] "Design per fix"; [psyn4]).
- v5 (repair 07): "the rendering rule is `rag-claim-render/3` and the verifier `rag-claim-verifier/5`"; input
  `rag-synthesis-input-v3`; the hardened safe-name rule (P9-F29); the unresolved mark on every researcher (R06-9);
  the safe query name of "may refer to" (finding 5); the incomplete neighbour form (finding 6); safe titles
  (finding 1) and safe filter terms (finding 4); "gaps cite their sources" (P9-F10) ([psyn6] header, quoting the
  v5 notes).
- v6 (repair 09): "rule 5 states the letter allowlist of the safe-text rule `rag-safe-text/2` ... so a look-alike
  letter inside one script (LATIN SMALL LETTER ALPHA, small capitals) or a script made of Latin shapes is never
  written as a name. Every other rule, the canonical forms, the input `rag-synthesis-input-v3`, the output
  `rag-synthesis-output-v1` and the semantic fragment are unchanged from v5" ([psyn6] header).
- v7 (Phase 11 repair 13; human decisions "Flag it" on P11-R1-12, then "Carry it through"), from the v7 file
  header ([psyn7]) and `diff` against v6:
  - the first line names input `rag-synthesis-input-v4`;
  - rule 4 names `rag-claim-render/4`;
  - rule 5 marks "NAME (ID, identity unresolved)" when the cited fact "states the identity as unresolved". v6
    tied that mark to a `resolutionStatus` other than LINKED or UNLINKED.

  "What prompt v6 tells the model" above is the Phase 9 text, kept as history.
- v8 (P14-WO-04, gap S1), from the v8 file header ([psyn8]; [p14rep04]): "rule 11 is new and states the whole
  output format `rag-synthesis-output-v1`", with each key's type, nullability, bounds and patterns, "that no
  other key is allowed at any level, the seventeen assertion kinds, and the keys each kind uses"; rule 3 "names
  the real keys". "Rules 1, 2 and 4 to 10, the canonical forms, the input `rag-synthesis-input-v4`, the output
  `rag-synthesis-output-v1` and the semantic fragment are unchanged from v7." The reason given: "the deployed
  composition sends no JSON schema ... so this prompt is the only definition of the format a live model sees".
  Cost recorded by rag-engineer: "v8 is 4228 bytes longer (about +1057 estimated tokens per synthesis attempt,
  2837 → 3894)"; "whether a real model follows v8 is unproven" ([p14rep04] RISKS).
- Planner v2 (P14-WO-02), from the v2 file header ([pplan2]; [p14rep02] CHANGES): "rule 9 is new and states the
  whole output format: the nine keys, that every key is always present, that no other key is allowed", and the
  type, null or empty value and bounds of each key, including `limit` (1 to 100). "Rules 1 to 8 are unchanged."
  Input `rag-planner-input-v1` and output `rag-plan-output-v1` are unchanged.

Replay of the Phase 14 hashes (`documentation-engineer`, 2026-11-19, from the repository root; the line ranges
are the lines inside each file's "Prompt text" fence, and `perl` drops the final newline):

```sh
shasum -a 256 prompts/planner/query-plan-v2.md prompts/synthesis/answer-synthesis-v8.md | cut -c1-64
# 3e678af2f423015c1c471c39e30b9b42a01a9d4b950e6186012ebf0088ab9e1c
# 64005c99151e23772c5e3b660764fedc8991a2eeaa6727168795c588c2eedbe3
cat prompts/planner/query-plan-v2.md | wc -c | tr -d ' '; cat prompts/synthesis/answer-synthesis-v8.md | wc -c | tr -d ' '
# 4460
# 18535
sed -n 12,31p prompts/planner/query-plan-v2.md | perl -pe 'chomp if eof' | shasum -a 256 | cut -c1-64
# 8b75ea6ac5d06e9df16a13f6c2e49df7c7e87efbce5d0b283a1ce3a901f2e357
sed -n 12,78p prompts/synthesis/answer-synthesis-v8.md | perl -pe 'chomp if eof' | shasum -a 256 | cut -c1-64
# 8bb3f46c19146fe018d0d48b9fa0cc8ce9766216dea849a6145a89813a4ac2da
```

Cost recorded by rag-engineer: "Prompt v3 is ~5.5 KB of rules (~600 tokens of the context budget)" ([rep03]
RISKS); "Prompt v4 ~8.7 KB (v3 ~5.5 KB); budget tests pass" ([rep05] RISKS). No figure is recorded for v5 or v6
beyond the file sizes in the table.

### 6.2 Schemas

Each rag format is a file under `prompts/schemas/` ([schemas]). The version rule in every file: "a field added,
removed or changed in meaning is a new $id". `RagVersions.schemas` names the current six and
`RagVersions.frozenSchemas` the four kept as history ([settings]; check Q). `PromptFilesSpec` pins all ten
(lines 283 to 286 for the frozen four, lines 356 to 361 for the current six). (Phase 9 counts and lines. Since
Phase 11 repair 13, `frozenSchemas` lists six, adding the v3 fact and synthesis-input schemas, so twelve files
are pinned; section 0.7.)

| Schema `$id` | State | sha256 (check O) | What it adds (from the file's title) |
|---|---|---|---|
| `rag-planner-input-v1` | current | `6d28874a…8e7b` | "Planner model input (QueryPlanner.input)" |
| `rag-plan-output-v1` | current | `8b2bb4d2…e0a` | "Planner model output (PlanDraft); every key is required, null where allowed; no other key" |
| `rag-synthesis-input-v4` | **Phase 11:** current (P11-REPAIR-13) | `77cb142c…fb1` (read 2026-11-16, not by check O; [pfspec] line 369) | "graph facts are rag-evidence-fact-v4, which state the merge uncertainty of each researcher's stored identity" ([si4]) |
| `rag-synthesis-input-v3` | current (repair 07) until Phase 11 repair 13; now frozen, pin unchanged ([pfspec] line 297) | `5fdd6eba…ba6d` | "graph facts are rag-evidence-fact-v3; each gap is a rendered gap note whose numbers cite their sources" |
| `rag-synthesis-output-v1` | current | `b615e59e…d716` | "claims only, no summary, no reasoning" |
| `rag-evidence-fact-v4` | **Phase 11:** current (P11-REPAIR-13) | `7b737185…1772` (read 2026-11-16, not by check O; [pfspec] line 371) | "an identity fact, a ranking entry, a coauthor edge and a path hop carry the merge uncertainty of the researcher's stored identity ($defs/MergeUncertainty, from researcher-resolution-v2)" ([ef4]; section 0.5) |
| `rag-evidence-fact-v3` | current (repair 07) until Phase 11 repair 13; now frozen, pin unchanged ([pfspec] line 296) | `05519dca…936a` | "a coauthor edge carries the coauthor's stored identity resolution status, a path hop the status of its researcher (P9-F17 on every claim), and the neighbouring communities carry completeness flags (review round 1 finding 6)" |
| `rag-query-audit-v1` | current | `ec28453b…a656` | the audit record; "it holds the cleaned question inside the persisted plan, cleaned query names in abstentionReason, claim text only as hashes" (title corrected in place in repair 01, D2; `$id` unchanged; pinned in that state from repair 07, [rep07] item 8) |
| `rag-synthesis-input-v2` | frozen (repair 05 to 06) | `3222cefe…5f` | "graph facts are rag-evidence-fact-v2" |
| `rag-evidence-fact-v2` | frozen (repair 05 to 06) | `228767ea…3618` | "a ranking entry carries the stored identity resolution status of its researcher" (P9-F17) |
| `rag-synthesis-input-v1` | frozen (to repair 04) | `d1d5949f…80c3` | "graph facts and semantic context are separate fields" |
| `rag-evidence-fact-v1` | frozen (to repair 04) | `60aa458f…8c96` | the first fact format, "Discriminated by $type" |

The frozen hashes equal the values in the reports ([rep05] "New versions": `60aa458f…8c96`, `d1d5949f…80c3`;
[rep07] "New versions": `228767ea…3618`, `3222cefe…05f`; current v3 files `05519dca…936a`, `5fdd6eba…ba6d`).

Also used:

- rag format without a schema file: `rag-semantic-context-v2` ([sctx] `SemanticContext.SchemaVersion`), checked
  by its validator.
- Core formats: `query-plan-v1`, `evidence-v1`, `evidence-bundle-v1`, `answer-claim-v1`, `answer-response-v1`
  ([core-sv]; [r01] "Schema and rule versions").

Every model output is validated before use: `PlanDraft.decode` ([planner]) and `SynthesisOutput.decode` ([syn]).
[pfspec] checks that each schema's fields are the codec's fields, "including new fields" ([rep07] VALIDATION
RESULTS). "Evidence IDs change for coauthor-edge, path and neighbour facts (facts gained fields)" ([rep07] RISKS),
as they did when the fact format changed in repair 05 ([rep05] RISKS).

### 6.3 Rule versions

Current values are read from the code constants (check Q): [settings] `RagVersions`, [render], [ctext],
[coverage], [covlists], [safe], [gapnotes] and [untrusted]. History is from the reports and the constants'
comments. The five values marked "Phase 11 repair 13" were read by `documentation-engineer` on 2026-11-16
(section 0.9). Check Q, the Phase 9 replay, did not read them.

| Rule | Current | Earlier | Changed in | Governs |
|---|---|---|---|---|
| Workflow | `rag-workflow/11` (Phase 11 repair 13: flagged merges, section 0; `/10` was current through Phase 9, from repair 19 as described in the "Changed in" cell) | `/1`; `/2` (repair 01); `/3` (repair 05); `/4` (repair 07); `/5` (repair 09: coverage `/4`, safe text `/2`, neighbour-note causes); `/6` (repair 11: coverage `/5`; summary note order and count, N3; the unread-words note whatever the constraints, N4); `/7` (repair 13: coverage `/6`, the person-reference abstention, R3-1; "1 more note is not shown.", R3-5); `/8` (repair 15: coverage `/7`, the person-reference abstention also inside a global who/which question, with a who/which wording of its reason; R14-4, "Extend the rule"); `/9` (repair 17: coverage `/8`: clause locality of an object pronoun, R4-1; the own phrase directly after the copula or partitive, R4-2; the who/which wording of the person reason from the question, not from `Probing.global`, R4-4; "Fix R4-1 and R4-2") | repair 19 (coverage `/9`, "with no change to this file's code": the partitive own phrase up to the next verb and a pronoun directly after a copular "of", R5-1; "write", "wrote", "written" as vocabulary, R5-3; "Fix R5-1"; bumped "because workflow outcomes change through coverage `/9`", [rep19] ASSUMPTIONS 3) | the ten stages ([wf] class comment; [settings] `Workflow` comment) |
| Local planner | `local-planner-rules/3` | `/1`; `/2` (repair 01) | repair 05 (P9-F21) | section 7.3 |
| Local synthesis | `local-synthesis-rules/4` | `/1`; `/2` (repair 01); `/3` (repair 03) | repair 05 | section 5.3 |
| Verifier | `rag-claim-verifier/6` (Phase 11 repair 13) | `/1`; `/2` (repair 01); `/3` (repair 03); `/4` (repair 05); `/5` (repair 07, the "Changed in" cell) | repair 07; `/6` in Phase 11 repair 13 (section 0.6) | section 12.6; section 0.6 |
| Canonical rendering | `rag-claim-render/4` (Phase 11 repair 13) | `/1` (repair 03); `/2` (repair 05); `/3` (repair 07, the "Changed in" cell) | repair 07; `/4` in Phase 11 repair 13 (section 0.6) | section 12.2; section 0.6 |
| Safe text | `rag-safe-text/2` | `/1` (repair 07, new) | repair 09 (P9-F31) | section 12.3 |
| Claim text | `rag-claim-text/3` | `/1` (repair 01); `/2` (repair 03) | repair 05 ("number masking only") | section 12.4 |
| Gap notes | `rag-gap-notes/1` | none (new) | repair 07 (P9-F10) | section 12.7 |
| Question coverage | `rag-question-coverage/9` | `/1` (repair 01); `/2` (repair 05); `/3` (repair 07); `/4` (repair 09, P9-F32); `/5` (repair 11, N1, N2); `/6` (repair 13, R3-1 narrowed: `PersonWords`, `personReferences`, `personReason`; the lower-case comma form); `/7` (repair 15, R14-4: four new `PersonWords` sets, the interrogative antecedent and its own-phrase exception, `personReason(refs, whoWhich)`); `/8` (repair 17, R4-1: the new `PersonWords` sets `ObjectPronouns`, `CoParticipants`, `ObjectFollowers`, `QuestionWords` and `Coordinators`, and the relation-noun "of"; R4-2: `PhraseDeterminers`, the own phrase only directly after the copula or partitive, `ClauseBoundaries` removed; R4-4: `asksForResearchers`) | repair 19 (R5-1: `ownPhrase` = `direct || partitive || copularOf`; `ClauseBoundaries` restored, the new sets `Modals` and `PhraseVerbs`; R5-3: "write", "wrote", "written" added to `Known`) | section 7.4 |
| Word lists | `common-words-v1`, `places-v1` | none (new) | repair 05 | section 7.4 |
| Identity resolution | `rag-identity-resolution/3` (Phase 11 repair 13) | `/1`; `/2` (repair 07, the "Changed in" cell) | repair 07 (finding 5); `/3` in Phase 11 repair 13 (section 0.3) | section 8.1; section 0.3 |
| Evidence builder | `rag-evidence-builder/2` | `/1` | repair 07 (gap notes with sources, a new counter) | section 11 |
| Ranking | `rag-ranking/3` (Phase 11 repair 13) | `/1` (repair 01); before that, part of `rag-workflow/1`; `/2` (repair 05, the "Changed in" cell) | repair 05 (P9-F17); `/3` in Phase 11 repair 13 (section 0.4) | section 9.5; section 0.4 |
| Template set | `rag-graph-templates/2` (four templates at `/2`) | `/1` | repair 01 (D1, P9-F05) | section 9 |
| Unchanged | `rag-name-fold/1`, `fusion-v1`, `rag-token-estimate/1`, `rag-untrusted-text/1` | | | |

**Frozen earlier versions.** Prompt and schema files are frozen as bytes and pinned (sections 6.1 and 6.2). The
earlier rule versions in the table are retired names: the code keeps only the current rules, and each constant's
comment records what changed. The template set `/1` is "frozen and no longer served"; its four replaced texts are
kept as a **reconstructed** record (next paragraph). Every earlier version still appears in the saved results
headers and provenance lines (check K) and in the reports.

**The reconstructed `/1` template record** ([tpl1], sha256 `8b2d72da200622951ad6a72c2a84d49cd0a9b5edd88b1c38122074ac1977a063`,
pinned in [r05spec]; check U). It closes D7 as far as the evidence allows (section 16):

- It is labelled "Provenance and status: RECONSTRUCTED, not verbatim". "The verbatim `/1` bytes are not
  recoverable from the tree: Phase 9 is uncommitted (HEAD `fd8271c` ...); the build output under
  `modules/rag/target/` was rebuilt after repair 01; and no report or log quotes the full texts" ([tpl1]).
- Each text "is derived from the served `/2` text by removing exactly the additions repair 01 documented" (D1:
  the run columns; P9-F05: the affiliation years of `institution-researchers/2`) ([tpl1]).
- Cross-check: "the texts below agree with every quoted fragment" of the P9-WO-01 template table. Stated
  uncertainty: "the exact `RETURN` columns other than the IDs, the `ORDER BY` lists and the purpose strings"
  ([tpl1]).
- [r05spec] "D7: the four frozen rag-graph-templates/1 texts are recoverable in the tree, sha256-pinned, and not
  served" passes in [v20]. It "checks each `/2` text equals the `/1` text plus repair 01's documented additions"
  ([rep05] D7).
- rag-engineer asked the human: "if the original pre-repair-01 `GraphTemplates.scala` exists anywhere (editor local
  history, backup), compare with the D7 record" ([rep05] MANUAL ACTION REQUIRED; section 18.2).

**In the audit.** Every audit record's `ruleVersions` lists 17 values ([wf] `finish`; check S): `rag-workflow/10`,
`rag-question-coverage/9`, `common-words-v1`, `places-v1`, `rag-claim-text/3`, `rag-claim-render/3`,
`rag-ranking/2`, `rag-identity-resolution/2`, `rag-name-fold/1`, `rag-evidence-builder/2`,
`rag-claim-verifier/5`, `rag-graph-templates/2`, `fusion-v1`, `rag-token-estimate/1`, `rag-untrusted-text/1`,
`rag-safe-text/2` and `rag-gap-notes/1`.

- When the local model answered, the list also holds `local-planner-rules/3` and `local-synthesis-rules/4`, so 19
  values (review finding 7; [rep07] item 7). R08-9 in [v20] agrees: "ruleIds=15 auditedAnswered=19 problems=0"
  (line 1694; check N; 15 is test-engineer's count of its own list without the prompt, [rep08] R08-9).
- The model ID, which names both local rule versions, is recorded per model call (`ModelCallRecord`; section 5.3).
- The closed word sets of the person-reference rule (`QuestionCoverage.PersonWords`, section 7.4) are versioned
  only through `rag-question-coverage`: in `/6` they were "not added to the audit's word-list versions (audit
  vector length unchanged)" ([rep13] "Design"; [coverage] `PersonWords` comment), repair 15's four new sets are
  "versioned with `/7`" ([rep15] "Design"), the sets added or removed in repair 17 came with `/8`, and those
  restored or added in repair 19 (`ClauseBoundaries`, `Modals`, `PhraseVerbs`) with `/9`; the object's comment
  still reads "They are part of `RuleVersion`: a change to any set is a new
  `rag-question-coverage` version" ([coverage] `PersonWords`).
- The final pass's count of 13, and the review's count of 15 after repair 05, are both superseded ([review]
  finding 3).
- (Phase 11.) Two more values can appear, each only when it was used: `rag-model-failure/1` when a model call
  had an attempt that was not VALID or failed before any attempt (P11-REPAIR-01), and `rag-port-failure/1` when a port-failure text was
  stated (P11-REPAIR-16; since P11-REPAIR-18 also for a graph call with outcome `TIMEOUT_OR_FAILURE` and for a
  shown `DOCUMENT_UNAVAILABLE` rejected hit whose detail is one of `SemanticDocuments.StorageFaultTexts`, [wf]
  lines 818 to 836, [p11rep18] P11-R2-03) (section 0A; [wf] `finish`).

## 7. Allowed plan operations and how question text maps to them

### 7.1 Allowlists

- **Operations**: the 11 values of core `QueryOperation`: `RESEARCHER_RANKING`, `MAXIMUM_TEAM_SIZE`,
  `DIRECT_COAUTHORS`, `SHORTEST_PATH`, `COMPONENT_LOOKUP`, `COMMUNITY_COMPARISON`, `BRIDGE_RANKING`,
  `TEMPORAL_COMPARISON`, `TOPIC_FILTER`, `INSTITUTION_FILTER`, `SEMANTIC_EXPLANATION` ([enums]).
- **Ranking metrics**: the 8 values of core `CollaborationMetric`: `PUBLICATION_COUNT` (P_r),
  `DISTINCT_COAUTHOR_COUNT` (C_r, breadth), `TOTAL_COAUTHOR_OCCURRENCES` (T_r), `AVERAGE_COAUTHORS_PER_PAPER`
  (A_r), `MAXIMUM_COAUTHORS_ON_ONE_PAPER` (M_r), `WEIGHTED_DEGREE` (W_r, intensity), `BRIDGE_SCORE`, `CORENESS`
  ([enums]).
- **No composite score.** Rankings use one stored metric; ties are stated and listed by researcher ID (section
  9.5; [pplan] rule 6; [r01] "No composite score").
- **The bridge metric** is the stored `bridgeScore` (`participation-coefficient/1`), by human decision
  ([run-status] label rules).

### 7.2 What the planner output may hold

`rag-plan-output-v1` (`PlanDraft`, [planner]) has only: `operations`, `researcherNames`, `yearFrom`, `yearTo`,
`topics`, `institutions`, `venues`, `rankingMetric`, `limit`. It "has no query-text, URL or reasoning field; any
unknown key invalidates the output" ([r01]). `PlanDraft.violations` refuses:

- an unknown operation or metric, or a duplicate operation;
- more than `maxResearcherNames` (default 4) names, or a blank name or one over 200 characters;
- more than 5 topics, institutions or venues, or a term over 100 characters;
- an invalid year range;
- `RESEARCHER_RANKING` without a metric;
- a `limit` outside 1 to `maxRankingResults` (default 20).

`QueryPlanner.build` then adds `TOPIC_FILTER` or `INSTITUTION_FILTER` when those terms exist, and fills the core
plan. Typed request sections (`constraints`, `analysis`, `retrieval`, `output`) override what the planner
extracted ([planner] `RagRequest` comment; test "typed request sections override what the planner extracts",
[qpspec]). With no operation the planner returns "no allowlisted operation matches the question" and the
workflow abstains ([planner]). From `rag-workflow/3`, a plan topic that is a place is removed from any planner's
plan, a live one included ([rep05] P9-F20/F21; [coverage] `withoutPlaceTopics`).

### 7.3 Local keyword rules (`local-planner-rules/3`)

From `LocalPlanner.plan` ([local]). Phrases match the lower-cased question as substrings. A real model would fill
the same output format under the planner prompt; its mapping is not measured (section 19).

| Question wording (any of) | Result |
|---|---|
| "strongest repeated", "repeated collaboration", "collaboration intensity", "weighted degree", "most joint", "strongest collaborat" | `RESEARCHER_RANKING`, metric `WEIGHTED_DEGREE` (checked first) |
| "distinct coauthor", "distinct co-author", "most coauthors", "most co-authors", "most collaborators", "collaboration breadth", "broadest", "how many coauthors", "how many distinct" | `RESEARCHER_RANKING`, `DISTINCT_COAUTHOR_COUNT` |
| "most publications", "most papers", "most prolific", "publication count", "how many publications", "how many papers" | `RESEARCHER_RANKING`, `PUBLICATION_COUNT` |
| "average team", "average coauthors", "average number of coauthors" | `RESEARCHER_RANKING`, `AVERAGE_COAUTHORS_PER_PAPER` |
| "total coauthor occurrences" | `RESEARCHER_RANKING`, `TOTAL_COAUTHOR_OCCURRENCES` |
| "coreness", "k-core" | `RESEARCHER_RANKING`, `CORENESS` |
| "largest team", "largest author team", "biggest team", "maximum team", "largest teams", "team size" | `MAXIMUM_TEAM_SIZE`; metric `MAXIMUM_COAUTHORS_ON_ONE_PAPER` when no name is given |
| "bridge", "broker", "connect communities", "connects communities", "between communities", "between collaboration communities" | `BRIDGE_RANKING`; metric `BRIDGE_SCORE` when no name is given |
| "coauthors of", "co-authors of", "collaborators of", "worked with", "collaborated with", "direct coauthor", "coauthored with", "who has", "who did", with a name and no metric phrase | `DIRECT_COAUTHORS` |
| "path", "connected", "connection between", "degrees of separation", "link between", "chain between", matched after "connected component" is removed from the text (`/2`, P9-F04) | `SHORTEST_PATH` |
| "component" | `COMPONENT_LOOKUP` |
| "communit" (and no bridge phrase) | `COMMUNITY_COMPARISON` |
| "over time", "changed", "change over", "trend", "evolve", "each window", "per window", "across windows" | `TEMPORAL_COMPARISON` |
| an extracted topic or institution | `TOPIC_FILTER` or `INSTITUTION_FILTER` |
| "what does", "work on", "works on", "research interest", "research area", "explain", "describe", "tell me about", "who is" | `SEMANTIC_EXPLANATION` |

No phrase maps to "joint publications" between two named researchers, so such a question has no operation and
abstains (P9-F07, BQ-13; section 17.4).

Extraction ([local] `LocalPlanner`):

- **Researcher IDs**: `orcid:`, `openalex:A`, `s2author:` and `scid-v1:` forms written in the question.
- **Names**: quoted text, and runs of 2 to 4 capitalised words. A run is not a name when it is a question or
  query word (the list includes `match`, `delete`, `drop`, `create`, `merge`, `set`, `detach`, `call`, `load`,
  `run`, `query`, `execute`), is all capitals, or directly follows a topic word (`in`, `on`, `about`, `topic`,
  `area`, `field`, `into`). Initials are allowed. At most `maxResearcherNames` names are kept.
- **Topics and institutions**: a run after a topic word is a topic. A run with an institution word
  (`University`, `Institute`, `College`, `Laboratory`, `Lab`, `Labs`, `School`, `Center`, `Centre`, `Academy`,
  `Inc`, `Corporation`) is an institution. Quoted text after `topic "` or `on "` is a topic. An institution name
  without one of these words is read as a name (P9-F07, BQ-33).
- **Places** (`/3`, P9-F21): a capitalised run after a topic word that is a place of `places-v1` is not read as a
  topic ([local] object comment; [covlists]).
- **Lower-case topics** (`/2`, P9-F03): for a ranking (metric, team or bridge phrase) with no named researcher,
  the words after `in`, `on` or `about` whose first word is lower case, up to a stop word, a number or
  punctuation, and at most 8 words, are a topic (`lowerTopics`, [local]).
- **Years**:
  - `Y1-Y2` (also `to`, `until`, `through` and an en dash between the years), and `between Y1 and Y2`;
  - `since`, `from` or `after Y` set `yearFrom = Y`;
  - `before Y` sets `yearTo = Y - 1`;
  - `until`, `up to` or `through Y` sets `yearTo = Y`;
  - `in Y` sets both years to Y.
- **Limit**: `top N` with N from 1 to 20. Without it the limit is 10, capped at `maxRankingResults` ([planner]
  `build`).
- **Venues**: never extracted by the local planner (`venues = Vector.empty`). A venue filter can come only from a
  typed request or a real model.

Tests, each passing in [v20]: [qpspec] "operation and metric mapping (local-planner-rules/2)" (the test name keeps
`/2`), "topics and institutions become typed filters, not names", "a question no rule matches has no operation:
the planner refuses (the workflow abstains)", "prompt injection in the question never becomes database code or a
new operation", "the planner input is cleaned untrusted text with the allowlists"; [r01spec] "P9-F04: 'connected
component' selects COMPONENT_LOOKUP only, not SHORTEST_PATH" and "P9-F03: a lower-case topic is applied as a
filter; ...".

### 7.4 Question coverage (`rag-question-coverage/9`)

`QuestionCoverage` ([coverage]) runs in the workflow on every plan, "whatever model planned it" (P9-F02, P9-F03).
It finds the words of the question that no part of the plan reads and makes sure they never silently change the
question. From its object comment, version by version:

**Unread words and runs (from `/1`).** Unread words are word tokens of the question that are not in a plan name,
topic, institution or venue, not a researcher ID, number or punctuation, and not in the fixed question
vocabulary `Known`. Runs are maximal sequences of unread words (`Family, Given` keeps its comma). A probe that
matches any researcher (RESOLVED, AMBIGUOUS or IDENTITY_UNCERTAIN) makes the workflow abstain and list the
candidates: "it never answers a different question".

**Places and common words (`/2`, repair 05; human decision "Fix now", P9-F20, P9-F21).** Two hand-curated,
versioned word lists, read by `CoverageLists` ([covlists]):

| List | File | sha256 (check O; pinned in [r05spec]) | Entries (check P) | Provenance (file header) |
|---|---|---|---|---|
| `common-words-v1` | [`common-words-v1.txt`][cw] | `da7bb0676fbb7028b403ded4dd98aa92ccbce4699344bc71a941bbf56e7a8d1b` | 249 | "hand-curated by rag-engineer from general English vocabulary (no external dataset, no licence) ... Not exhaustive" |
| `places-v1` | [`places-v1.txt`][pl] | `04b430896ed3a3ae0afa90d9278d3b5a0fb7ffd0d86ec9c930f28d02dd30349b` | 468 | "hand-curated by rag-engineer from general geographic knowledge (country, region, US state and major city names, and place nouns); no external dataset, no licence. Not exhaustive" |

- A phrase directly after "in" or "at" is a place "when it is a listed name, or ends with (or is directly followed
  by) a listed place noun". A place is never a topic filter, and the answer notes it: "The place '<place>' was not
  used: the graph has no location filter, so the answer is not filtered by place." ([covlists]; [coverage]
  `placeNote`).
- Both file headers still describe their use under `rag-question-coverage/2`. The files are frozen,
  sha256-pinned data, and the rules that read them changed in `/3` to `/9`; a header correction would be a new list
  version (section 16, D8).
- The human is asked to review both lists ([rep05] MANUAL ACTION REQUIRED; [review] MANUAL ACTION REQUIRED;
  section 18.2).

**Only exempt non-researchers (`/3`, repair 07; human decision 2026-11-15, review finding 2, P9-F30).**

- Every probe is resolved, also a listed common word in a global who/which question. "A capitalised word is read
  as an ordinary word only when it matches no researcher (no surname and no name of the graph, through the
  parameterized `researchers-by-name/1`); the answer then notes it" ([coverage]). The note reads "'<word>' was read
  as an ordinary word, not as a researcher name or a filter; the answer is not filtered by it." ([coverage]
  `commonWordNote`).
- **The alternatives rule.** "probes the question gives as alternatives (`A or B`, `A versus B`, `A vs B`: "Who
  has more distinct coauthors, Smith or Taylor?") are names the question asks about: when no researcher matches
  one, the question abstains" ([coverage]). rag-engineer added this beyond the human's decision: "without this
  rule the decision alone would give a global ranking, since the sample has no Smith or Taylor" ([rep07] item 2),
  and "Abstaining when a named alternative matches no researcher is stricter than the human's decision (safe
  direction)" ([rep07] ASSUMPTIONS 1).
- **Place phrases are checked against researchers.** "a place phrase that is a researcher name the graph knows
  ... is not a place: it is probed like any unread name" ([coverage]). So "in Junghwan Park" now abstains with
  Junghwan Park as a candidate, while "Hong Kong", "New York", "Research Park" stay places ([rep07] item 11).
- A trailing possessive (`Park's`) is removed before resolving ([coverage]; [rep07] item 2).

**Every unread run is checked, or the question abstains (`/4`, repair 09; P9-F32).** From [coverage] (`/4`
paragraph) and [rep09] "Design":

- Under `/3`, only runs of 2 to 4 words or one capitalised word were probed, at most 4. So "a lower-case surname
  ("coauthors of park"), a run of more than 4 words ("Professor Doctor Sir Chanwoo Park") or a fifth run was never
  checked, the question became the window-wide ranking, and `UnreadNote` said the unchecked words "match no
  researcher name"" (test-engineer's R08-5, [rep08] P9-F32).
- Now "every unread run that is not a checked place is a probe, whatever its case, length or position".
- "a run counts as checked only when it was resolved as a name and found no researcher, and, for a run of more
  than one word, each of its words was also resolved and found no researcher".
- The lookups are bounded: at most `MaxLookups` = 8 parameterized `researchers-by-name/1` lookups per question,
  "runs first, then their words" ("word lookups only if no run matched, since a match already abstains with
  candidates", [rep09]). **An unchecked run makes the question abstain** with `UncheckedReason`, which
  names no unread word: "the question holds more words the planner did not read than the coverage check resolves
  (at most 8 name lookups), so they were not all checked against the graph and the question is not answered as if
  they named no researcher. Ask about fewer names, or name the researcher by ID" ([coverage] `UncheckedReason`;
  [wf] `checked.unchecked`).
- `UnreadNote` ("Some words of the question were not read by the planner and match no researcher name; ...") is
  stated only when every unread run was checked ([coverage]; [wf]). From `rag-workflow/6` it is stated "whatever
  the request's constraints: they never filter by the unread words (N4)" ([wf]); before, it was skipped whenever
  the request carried constraints ([review2] N4; [rep11] ASSUMPTIONS 6). Test: [r11spec] "N4 (LOW): a request with
  constraints still states the unread-words note when a global ranking is answered with unread words".
- The residual that repair 09 reported, "a vocabulary word that is also a surname ("Field", "Bridge", "Core",
  "Link", "Chain", "Mean") is read as vocabulary and never probed" ([rep09] RISKS), was found wider by code review
  round 2 (N1) and is addressed by `/5` (next paragraph).
- **Expected cost on the full graph** ([rep09] RISKS): "a lower-case word that is any researcher's surname
  ("young", "long", "white") makes the question abstain, as do questions with more than 8 unread lookups". The
  sample measures only what R02-5 shows (below).

**Vocabulary words, and unread words that match nobody (`/5`, repair 11; review round 2 N1 and N2; human
decisions 2026-11-15 "Fix it" and "Abstain when not a who/which", section 2).** From [coverage] (`/5`
paragraph), [wf] (changes from `/5`) and [rep11]:

- **The gap (N1, MEDIUM).** "`/4` split runs at question-vocabulary words (`Known`), so a full name whose surname
  is such a word ("kaiming he", "mei an", "theresa may", "ada field") was looked up only as its unread part
  ("kaiming", a surname nobody has) and the question became the window-wide ranking" ([coverage]). The review
  names `Known` words such as "he", "an", "do", "can", "will", "may", "so", "field", "bridge", "core", "link",
  "chain" and "mean", and the scenario "Which coauthors of kaiming he have the most publications between 2010 and
  2029?", which gave a "global top-10 "over all N candidate researchers" with `UnreadNote`" ([review2] N1).
- **Neighbouring vocabulary words are looked up.** "the vocabulary words directly next to an unread run
  (`around`: the word before, also a capitalised one before a comma, as in `Family, Given`, and the word after)
  are looked up alone as surnames, and the run is checked only when they were (a word of one letter, "a", "i",
  "s", is not looked up alone)" ([coverage]). A comma form counts "only when the word before the comma is
  capitalised ("coauthors, Smith" produced spurious lookups)" ([rep11] ASSUMPTIONS 2).
- **Joined lookups, only when the bound has room.** "the run together with each such word ("kaiming he", "of
  kaiming", "He, Kaiming") is looked up too, for the exact candidate, whenever the bound leaves room after the
  required lookups. These lookups find no researcher the required ones miss: `researchers-by-name/1` returns only
  researchers with the query's surname (or its exact folded name, which ends in that surname)" ([coverage]).
- **Capitalised vocabulary words.** "a capitalised vocabulary word that does not start a sentence ("Which
  coauthors of Field ...", "Which of May's coauthors ...") is looked up as a name (`vocabulary`); a match makes the
  question abstain with its candidates, and one that matches nobody stays vocabulary, with no note" ([coverage]).
- **The bound is unchanged**: `MaxLookups` = 8, "every required lookup counted: anything not checked within it
  abstains (`UncheckedReason`)" ([coverage]).
- **N2: an unread word that matches nobody.** "`Probing.global` names the global who/which questions; outside
  them, an unread run that was checked and matches no researcher makes the workflow abstain, as a planner-read
  name that is NOT_FOUND does. In a global who/which question it stays an ordinary word with its note
  (unchanged)" ([coverage]). A question is global when the plan names no researcher, every operation is one of
  `RESEARCHER_RANKING`, `MAXIMUM_TEAM_SIZE`, `BRIDGE_RANKING`, `TOPIC_FILTER` and `INSTITUTION_FILTER`, and the
  question contains "who", "whom" or "which" ([coverage] `probing`, `GlobalOperations`). The reason reads "the
  planner did not read '<word>', and no researcher in the graph matches it; the question is not a who/which
  question over all researchers, so it is not answered as if the word named nobody (...)" ([wf]
  `identityAbstention`). rag-engineer applied N2 "literally": such a question abstains "even when named
  researchers resolve (Repair11Spec pins "...Randal E. Bryant ... according to Zorblax?")" ([rep11] ASSUMPTIONS
  4).
- **Residuals of `/5`** ([coverage] "Residual"; [rep11] RISKS): "a lower-case vocabulary word not next to an
  unread word ("field" alone); a lower-case "family, given" form with a vocabulary family name ("he, kaiming"); a
  sentence-initial vocabulary surname ("Field: who ...")". [r11spec] pins the last one: a capitalised vocabulary
  word "that starts the question is not" probed. `/6` closes the "he, kaiming" form and narrows the first one
  (next paragraph); the code now says "`/5` residual (narrowed by `/6`): a vocabulary word in lower case that is
  not next to an unread word, or one that starts a sentence ("Field: who has ..."), is not looked up" ([coverage]).
- **Costs** ([rep11] RISKS): "non-who/which questions with any unrecognised word now abstain (N2, by decision);
  more than 8 distinct capitalised vocabulary words abstain (UncheckedReason); more graph calls per question". In
  G1b the graph calls for 12 questions rose from 33 ([v10]) to 54 ([v12]), and are 54 in [v16], [v18] and [v20]
  (checks Z, AD, AF and AG; section 9.1).

**One particular person that the plan does not name (`/6`, repair 13; code review round 3 R3-1; human decision
2026-11-15 "Narrowed fix", section 2).** From [coverage] (`/6` paragraph, `PersonWords`, `personReferences`,
`personReason`), [wf] (the class comment "Changes from `/6`", lines 113 to 119, and the call site, lines 379 to
399) and [rep13] "Design":

- **The gap (R3-1, LOW).** "A non-who/which question that names nobody identifiable can become a window-wide
  ranking with no note." Scenario, by code reading: "How many distinct coauthors does he have between 2010 and
  2029?" has every word in `Known`, so there is no unread run and N2 never applies, and it gave a top-10 "over all
  117 candidate researchers" with no unread-words note; "same with lower-case "field" or a capitalised vocabulary
  word matching nobody ("does May have")". "No claim is false (each ranking states its scope), so LOW; but it is
  the P9-F02/N2 outcome without any unread word" ([review3] R3-1).
- **The rule.** "The rule is on what the plan resolved versus what the question refers to: `personReferences`
  finds the words of the question that refer to one particular person and that no part of the plan reads, and the
  workflow abstains (`personReason`) when the plan is a ranking that resolved no researcher and the question is
  not a global who/which question" ([coverage]). The plan's names, topics, institutions and IDs are removed before
  the scan ([rep13] "Design").
- **What refers to one particular person** ([coverage]):
  - "a third-person pronoun or possessive (`PersonWords.SingularPronouns`, `PluralPronouns`) with no antecedent in
    the question: no earlier population noun (`PersonWords.Population*`, the researchers a ranking ranges over) of
    a number that fits; "Rank researchers by their ..." and "each researcher ... their" have one, "How many
    coauthors does he have" and "do they have" do not. Relation nouns (coauthor, collaborator) are never
    antecedents";
  - "the filler of a person slot: the possessor of `'s` ("May's", "field's"), the word after `of` that follows a
    relation noun ("coauthors of field"), the word after `with` that follows a verb whose subject is a researcher
    ("worked with bridge"), or the subject of do-support that is followed by such a verb ("does May have", "does
    field have")";
  - a filler is general, and refers to nobody, "when it is a determiner, quantifier, non-person pronoun or
    negation (`PersonWords.General`: "coauthors of the most prolific researchers", "does it have"), a population
    or relation noun ("do researchers have"), a pronoun (decided by the pronoun rule above), a number,
    punctuation, or text the plan read".
- **The word sets are versioned.** "The word sets are small closed classes, not phrasings ... They are part of
  this rule version: any change to a set is a new `rag-question-coverage` version" ([coverage]). `PersonWords`
  holds `SingularPronouns`, `PluralPronouns`, `PopulationSingular`, `PopulationPlural`, `RelationNouns`,
  `PersonVerbs`, `DoSupport` and `General` ([coverage] `PersonWords`). They are not in the audit's word-list
  versions (section 6.3).
- **Where it runs (under `/6`).** Only for a ranking plan (`RESEARCHER_RANKING`, `MAXIMUM_TEAM_SIZE` or
  `BRIDGE_RANKING` with no resolved researcher) outside a global who/which question, after the identity,
  unchecked-run, shortest-path and needs-a-researcher checks (section 4). `/7` removes the "outside a global
  who/which question" condition (next paragraph).
- **The reason** names each word only when it is safe text, else "a word of the question": "the question refers
  to one particular person ('<word>') whom the plan does not name, so no researcher was resolved; it is not a
  who/which question over all researchers, so it is not answered with a ranking of every researcher. Name the
  researcher, or give the researcher ID" ([coverage] `personReason`). This `/6` wording is unchanged in `/7`
  ("byte-identical", [rep15] "Design") and in `/8` ("Non-who/which reason text byte-identical (asserted as a full
  literal)", [rep17] "Design"); from `/8` it is used only when the question does not ask "who", "whom" or "which"
  (R4-4, below). In `/9` "The N2 reason and every abstention reason text are unchanged, byte for byte" ([wf] class
  comment "Changes from `/9`").
- **"he, kaiming" as a unit.** "`/6` also checks a lower-case `family, given` ("he, kaiming") as a unit: the
  vocabulary word before the comma is a neighbour (looked up alone and with the run, within `MaxLookups`; when not
  within the bound the run is unchecked and the question abstains) when it is capitalised, as in `/5`, or when it
  and the run's first word are both lower case. A mixed-case pair ("coauthors, Smith") is not one name written in
  one case style and stays as in `/5`. So `UnreadNote` is never stated for a run whose comma form was not checked
  as a unit" ([coverage]). This closes the false `UnreadNote` that R3-1 described for "he, kaiming" ([review3]
  R3-1).
- **Function-word neighbours kept (R3-5, INFO).** The review noted that required neighbour lookups include "of",
  "the" and "and" as surnames ([review3] R3-5). rag-engineer kept them, with a comment: "a researcher whose folded
  surname is such a word would make many questions abstain with that researcher as a candidate, which is the safe
  direction ...; dropping them would reopen the N1 gap for such a surname" ([coverage] `Around` comment; [rep13]
  "Design").
- **Evidence.** Failing before the fix ([v13before], "Failed: Total 9, Failed 6"): "all 13 R3-1 cases (he, she,
  him, her, his, their, they, May's, field's, does May have, does field have, coauthors of field, worked with
  bridge) became the window-wide ranking; planted "he, kaiming" gave a global ranking with `unreadNote=true`;
  R3-5, D8, versions test failed; 3 controls passed" ([rep13] TEST RESULTS; check X). The log's second line says
  the spec was "written before the repair 13 fix; main sources unchanged since repair 11 (rag-question-coverage/5,
  rag-workflow/6)" ([v13before] line 2). After: [v13after] "Passed: Total 21" (`Repair13Spec` 9 and
  `Repair11Spec` 12), `rag/test` 244 ([v13test]), and the full check [v13] with only R06-0 failing (check X;
  section 1.1). Controls answered as the window-wide ranking include "List the top 10 researchers by distinct
  coauthors between 2010 and 2029", "Rank researchers by their number of distinct coauthors ...", "List the
  coauthors of the most prolific researchers ..." and "How many distinct coauthors do researchers have ..."
  ([rep13] TEST RESULTS; [r13spec]). "Rank researchers by publications in 1996-2009" still abstains, "for a
  pre-existing reason ("planner: no allowlisted operation matches the question"), not the new rule" ([rep13]).
- **test-engineer's own R3-1 cases (repair 14)**, "wordings different from `Repair13Spec`" ([rep14] item 4;
  [p9r14spec]). In [v20]:
  - R14-1, nine questions that point at one person ("does she have between 2010 and 2029", "the number of
    distinct coauthors he has", "Show his coauthors …", "coauthors of May", "collaborators of bridge", "coauthors
    of him" and others), each required to be "a ranking plan naming no researcher (so a planner refusal cannot make
    it pass for another reason)" and, from repair 18, to abstain with the person reason (R4-3; from repair 20
    through the shared `P9Kit.PersonRefusal` check, R5-2): "cases=9 abstained=9 personReason=9
    windowWideRanking=0 unreadNote=0 synthesisCalls=0 withProblems=0" (line 1710). "Two
    first-draft wordings the planner refused ("no allowlisted operation") were reworded to reach the rule" ([rep14]
    item 4).
  - R14-2, a planted Kaiming He with two who/which questions in the lower-case "he, kaiming" form: "cases=2
    abstained=2 plantedReached=2 windowWideRanking=0 unreadNoteFalse=0" (line 1713). Repair 19 changed the reason
    of one R14-2 row ("did not read 'he, kaiming' … (IDENTITY_UNCERTAIN: … NO_RUN_SCOPED_RECORD)" in place of an
    AMBIGUOUS reason for 'he') and narrowed its `reached` set to the planted researcher, with the counters
    unchanged: ""wrote" no longer uses up lookups, so the exact extended lookup fits within `MaxLookups`" ([rep19]
    VALIDATION RESULTS).
  - R14-3, the controls "List the top 10 researchers by distinct coauthors between 2010 and 2029" and "Show the
    most prolific authors", answered as the window-wide ranking: "cases=2 answered=2 windowWideRanking=2
    rankedInSummary=2" (line 1716).
  - R14-4 was an observation in repair 14 and is asserted from repair 16 (next paragraph).
  - "Written after rag's fix (passed on first run); failing-before evidence is rag's
    `rag-repair13spec-before.log` ("Failed 6, Passed 3")" ([rep14] item 4).
- **Cost.** "The rule can refuse more than intended ("worked with bridge" abstains even if meant otherwise; safe
  direction)" ([rep13] RISKS).
- **Residuals of `/6`** ("documented, safe direction or out of the narrowed decision", [coverage]; [rep13]
  ASSUMPTIONS 1 and 2), with their consequences. The consequences are **by code reading, not run**; they hold when
  the question has no other unread word (otherwise N2 or the unchecked-run rule abstains first):
  - *A plan that is not a ranking* ("a semantic explanation that names nobody, "What does he work on?""). The
    rule does not run. Such a plan is answered from semantic context only ([wf] `semanticOnly`, lines 520 to
    533): with matching summaries, the answer is the descriptive context label of the hits retrieved for the
    question text (section 12.5), which states no words of its own, so no claim about any person is made; with
    none it abstains with "insufficient evidence: no semantic context matches the question". The answer does not
    say that "he" was not identified. **Reach grown by `/9` (R6-2, LOW).** The rule is unchanged, but R5-3 put
    "write", "wrote" and "written" in `Known`, so the residual now covers "write"-phrased questions. The
    reviewer's scenario, by code reading: "What does he write about?" Under `/8`, "write" was unread and matched
    nobody, so the question "abstained (N2)"; under `/9` there is no unread word, the plan is
    `SEMANTIC_EXPLANATION`, "not in `needsOne`", "`ranking` false, so `personReferences` never runs", giving "an
    answer from semantic context naming nobody, not saying "he" was not identified (same as the accepted "What
    does he work on?")" ([review6] R6-2). Accepted by the human in chat, pending `human-gate.md` (section 18.2).
  - *A definite description* ("the researcher", "this author") "is general". "How many distinct coauthors does
    the researcher have ...?" finds no reference, so it is answered as the window-wide ranking, which states its
    scope ("over all N candidate researchers"), with no unread-words note: the R3-1 outcome.
  - *First- and second-person forms* ("my coauthors") "are not person references" (`my`, `your`, `i` and `we` are
    in `PersonWords.General`). Same consequence: the window-wide ranking with its scope and no note.
  - *The subject of `is`, `has` or `was`* ("Is May a broker?") "is not a slot". A capitalised vocabulary word
    that does not start a sentence is still looked up (`vocabulary`, `/5`): a match abstains with its candidates.
    When nobody matches, the bridge-ranking plan names no researcher, no person reference is found, and the
    question is answered as the window-wide bridge ranking with no note. With a lower-case "may" nothing is looked
    up.
  - The code still lists these four as the "`/6` residuals" under `/9` ([coverage]); the `/9` R5-3 comment
    "names only the "List the authors that wrote …" gain", not the R6-2 consequence ([review6] R6-2). Listed for
    the human in section 18.2.

**The same rule inside who/which questions (`/7`, repair 15; test-engineer's repair 14 observation R14-4; human
decision 2026-11-15 "Extend the rule", section 2).** From [coverage] (`/7` paragraph, `PersonWords`,
`personReferences`, `personReason`), [wf] (the class comment "Changes from `/7`", lines 121 to 127) and [rep15]
"Design". Repair 17 narrowed two parts of this paragraph (the own phrase and the reason's scope wording), and
repair 19 restored part of the `/7` own phrase; the next two paragraphs give the `/8` and `/9` rules:

- **The gap (R14-4).** "`/6` skipped the person-reference rule for global who/which questions, so "Which of her
  coauthors has the most distinct coauthors ..." and "Who are her coauthors with the most ..." became the ranking
  of every researcher" ([coverage]). In [v14] both questions gave "Ranked by distinct coauthors in 2010-2029 over
  all 117 candidate researchers …" with no unread-words note; "No claim is false (scope stated)" ([rep14] RISKS
  2): R14-4 "cases=2 answered=2 windowWideRanking=2 unreadNote=0" ([v14]; check AE).
- **One rule.** "Now the rule is one rule for every ranking plan that resolved no researcher, who/which or not:
  the workflow abstains whenever `personReferences` finds a word, and states `personReason` (in a who/which
  question its who/which wording)" ([coverage]). It runs "at the same point as before (after identity, bound and
  needs-a-researcher checks; before any window, graph-ranking or synthesis call)" ([rep15] "Design"; section 4).
- **The interrogative as antecedent.** "an interrogative `who` or `whom` (`PersonWords.Interrogatives`) is an
  antecedent of a later third-person plural form ("they", "them", "their", "theirs", "themselves", plural or the
  singular "they"): "Who has the most coauthors and what are their topics?", "..., and how many do they have?". A
  "which" phrase is an antecedent through its population noun ("Which researchers ... their", as in `/6`)"
  ([coverage]).
- **Except in the interrogative's own phrase (as `/7` had it).** The pronoun is not covered by "who" "when the
  pronoun lies in the interrogative's own phrase, the phrase the question asks to identify: the complement of a
  copula directly after it (`PersonWords.Copulas`: "Who are their coauthors ...", "Who is their ...", "Who are
  they?") or a partitive directly after it (`PersonWords.Partitives`: "Who among their coauthors ...", "Who of
  them ..."), up to the next clause boundary (`/7`'s `PersonWords.ClauseBoundaries`, `, ; : . ? !`, and, or, but;
  removed in `/8`, which limits the phrase, R4-2; restored in `/9`, R5-1) or, for a partitive, the next verb. A
  phrase cannot contain its own antecedent" ([coverage] `/7` paragraph). The sets `Interrogatives` = who, whom;
  `Copulas` = is, are, was, were, be, been; and `Partitives` = of, among, amongst are unchanged in `/8` and `/9`
  ([coverage] `PersonWords`). `ClauseBoundaries` and its `boundary` function were "removed as dead code" in repair
  17 ([rep17] "Design") and restored in repair 19, "`/7`'s set restored" ([coverage] `/9` paragraph; check T).
  Code review round 4 found the `/7` phrase too wide (R4-2), and round 5 found the `/8` phrase too narrow (R5-1)
  (next two paragraphs).
- **Singular pronouns.** "a third-person singular pronoun or possessive ("her", "his", "him", "she", "he") still
  needs an earlier singular population noun ("Which researcher ... her topics"); the interrogative is not its
  antecedent, so "Which of her coauthors ..." and "Who are her coauthors ..." abstain" ([coverage]).
- **Slots.** "the slot rule applies in who/which questions too: a slot filler the plan did not read and that
  resolved to nobody ("Which coauthors of May ...", "coauthors of Gorp", "among May's coauthors") makes the
  question abstain; a filler that matches a researcher abstains earlier with its candidates (identity rule,
  unchanged)" ([coverage]).
- **Unchanged in who/which questions.** "an unread word outside a person slot that matches no researcher is an
  ordinary word with its note ("Who has more distinct coauthors, Smith and Taylor?", "..., Baker?", "among zebra
  wranglers"), alternatives that match no researcher abstain, places stay places" ([coverage]).
- **The reason** in its who/which wording says "the who/which question is about that person, not about all
  researchers" in place of "it is not a who/which question over all researchers"; the rest of the sentence is the
  `/6` text ([coverage] `personReason`). Under `/7` the workflow chose the who/which wording when the plan was
  global (`probing.global`); from `/8` it chooses it when the question asks "who", "whom" or "which" (R4-4, next
  paragraph).
- **Two of rag's own earlier controls were reworded** on purpose: "Which coauthors of kaiming mean …" became "Who
  has the most publications between 2010 and 2029 among kaiming mean?", and "Which coauthors of mean, kaiming …"
  became "… among mean, kaiming?"; "the old wordings are person slots whose filler resolves to nobody and must now
  abstain, asserted in Repair15Spec; the new wordings keep the controls' purpose" ([rep15] FILES MODIFIED;
  [r13spec]; [r15spec]). rag-engineer reads this as an "intended consequence of the decision" ([rep15] ASSUMPTIONS
  4). [r13spec] still pins "Who has the most distinct coauthors between 2010 and 2029, and how many do they have?"
  as answered.
- **Over-refusal controls (rag-engineer, [r15spec]).** Answered as the window-wide ranking: the human's four
  ("Who has the most distinct coauthors between 2010 and 2029?", "Which researchers have the most publications and
  what are their topics?", "Who has the most coauthors and what are their topics?", "Which authors and their
  coauthors …") plus five more ("…, and how many do they have?", "…, and who are they?", "Who are the researchers
  with …", "Which researcher … what are her topics?", "Who published the most papers … with their coauthors?")
  ([rep15] TEST RESULTS). A unit test of `personReferences` holds 16 cases, among them "Who has the most coauthors,
  and who are they?" with no reference and "Who are they?" with `they` ([r15spec] "rag-question-coverage/7: the
  interrogative 'who' is an antecedent ...").
- **Abstain cases (rag-engineer).** 13 cases, each "a ranking plan naming no researcher; abstains with "refers to
  one particular person"; no SYNTHESIZE_ANSWER call; no claims; no UnreadNote; not the window-wide ranking": the
  human's three examples plus "which of his", "among her coauthors", "which of their", "who are their", "who among
  their", "coauthors of field", "coauthors of Gorp", "coauthors of mean, kaiming", "coauthors of kaiming mean" and
  "among May's coauthors"; a planted Theresa May is "reached as a candidate" ([rep15] TEST RESULTS; [r15spec]).
- **Failing before the fix.** [v15before] "Failed: Total 7, Failed 4": "all 13 abstain cases answered as the
  window-wide ranking; the unit test got `their`/`they`/`their` for the three interrogative-antecedent cases, so
  un-skipping `/6` alone would over-refuse them; versions test failed" ([rep15] COMMANDS RUN 1; check X). After:
  [v15after] "Passed: Total 28" (`Repair15Spec`, `Repair13Spec`, `Repair11Spec`), `rag/test` 251 ([v15test]), and
  the full check [v15] with only R06-0 failing (section 1.1).
- **test-engineer's re-test (repair 16; [p9r16spec]; [p9r14spec]).** "every question differs from rag's
  `Repair15Spec` and from `P9Repair14Spec`. Nothing is planted" ([p9r16spec] header). In [v20], where repair 18
  added the person-reason check (R4-3) to R14-4 and R16-1, and repair 20 replaced the private copies of that check
  by the shared `P9Kit.PersonRefusal.problems`, which "also tests the scope wording, stricter than the old copies"
  ([rep20] FILES MODIFIED, ASSUMPTIONS 1):
  - R14-4, asserted from repair 16: the two questions of the observation must be "refused before synthesis, never
    the window-wide ranking, with no 'Ranked by' and no stated claims": "cases=2 abstained=2 answered=0
    personReason=2 windowWideRanking=0 rankedInSummary=0 stated=0 synthesisCalls=0 unreadNote=0 withProblems=0"
    (line 1719). Failing-before evidence: "the repair 14 observation line ... and rag's
    `rag-repair15spec-before.log`" ([p9r14spec] comment).
  - R16-1, six who/which questions that point at one person ("Which of them has the most publications ...?",
    "Which researchers among his coauthors ...", "Who is her most prolific coauthor ...?", "Which researchers who
    worked with him ...", "Which researchers collaborated with her and ...", "Who among the collaborators of
    Quillfeather ..."), each required to be a ranking plan naming nobody: "cases=6 abstained=6 rankingPlans=6
    personReason=6 windowWideRanking=0 rankedInSummary=0 stated=0 synthesisCalls=0 unreadNote=0 withProblems=0"
    (line 2170; [r16-1-20]).
  - R16-2, six over-refusal controls whose pronoun has an antecedent ("Which researchers ... and what are their
    names?", "Which authors ... and who are their coauthors?", "Who wrote the most publications ... and what are
    their coauthor counts?", "Who has the most publications ... and what are their research areas?", "Who are the
    most prolific authors ... and how many papers did they write?", "Which scientist ... and what is his
    publication count?"), each required to be answered with a window-wide ranking, "Ranked by" in the summary,
    stated claims and one synthesis call: "cases=6 answered=6 windowWideRanking=6 rankedInSummary=6 stated=66
    synthesisCalls=6 withProblems=0" (line 2177; [r16-2-20]). Repair 19's R5-3 removed the unread-words note from
    two of these rows ("Who wrote the most publications … what are their coauthor counts?" and "… how many papers
    did they write?"); the "what are their names?" row keeps its note ("names" still unread), and the aggregate
    counters are unchanged ([rep19] VALIDATION RESULTS).
  - In [v16] the same tests passed with the same counters, except that R14-1 and R14-4 printed no
    `personReason` counter (checks AD and AF; [v16] lines 1669, 1678, 2071, 2078; [r16-1]; [r16-2]).
    test-engineer: "no defect found" ([rep16] Summary). In [v18] the counters equal those of [v20] (check AG).
  - test-engineer's repair 16 observation, now closed by R4-4 (next paragraph): "for "Who is her most prolific
    coauthor …" the plan is RESEARCHER_RANKING+SEMANTIC_EXPLANATION, so `Probing.global` is false and the
    abstention uses the `/6` wording "it is not a who/which question over all researchers" instead of the
    who/which wording; correct abstention, other reason-text variant" ([rep16] RISKS). In [v20] that question's
    reason reads "the who/which question is about that person, not about all researchers" (line 2166; check AF;
    [r16-1-20]); rag-engineer: "one r16-1 row ... now reads "…; the who/which question is about that person, not
    about all researchers, so…" (intended R4-4)" ([rep17] TEST RESULTS).
- **Earlier decisions unchanged in [v20]** (checks AD, AF and AG): R08-6 still "ordinaryRecorded=3
  ordinaryAnsweredAsRanking=3 silent=0" (line 1670), R06-7 "answeredAsGlobalRanking=0" (line 2023), R06-8
  "questions=11 reached=11 global=0" (line 2035), R08-5 "answeredAsGlobalRanking=0 withFalseUnreadNote=0" (line
  1655), R02-4 "answerableAbstainedByCoverage=0" (line 2191) and R02-5 "controlsAbstained=0" (line 2204).
- **Residuals of `/7`** ([coverage] "`/7` residuals"; [rep15] RISKS), with their consequences. The code still
  lists them under `/9`; repairs 17 and 19 did not change their outcome (by code reading):
  - *In the safe direction*: "Who has the most coauthors and what are his topics?" "abstains (a singular pronoun
    after the interrogative alone)", and "Which one has ... their" "abstains (no population noun)". rag-engineer:
    "a possible over-refusal" ([rep15] RISKS). The first is pinned by the unit test (`his`, [r15spec]); the second
    is by code reading only. Consequence: the question is refused with the person-reference reason although it
    may mean the top-ranked researcher; nothing false is stated.
  - *In the answering direction*: "a pronoun after a clause boundary that ends a copular "who" phrase ("Who are
    the coauthors with the most papers, and what are their topics?") has the interrogative as antecedent, so the
    ranking is answered (it names nobody either way)" ([coverage]). Under `/8` the outcome is the same for a
    narrower reason: "their" is not directly after the copula, so it is outside the own phrase whatever the clause
    boundaries (by code reading, `ownPhrase`). Under `/9` the question has no "of", so `copularOf` is false
    whatever the boundaries, and "are" is no partitive (by code reading, `ownPhrase`). rag's `Repair19Spec`
    (line 189) holds this wording as a unit case with no own-phrase pronoun, but it is not boundary-decisive: "no
    "of", `copularOf` false regardless" ([review6] R6-3). R20-4's control "Who are the most prolific authors
    between 2010 and 2029, and how many of their papers are joint publications?" is answered ([v20] line 2080),
    but "because "authors" is a `PopulationPlural` antecedent", not because of the boundary ([review6] R6-3).
    **The clause-boundary terms of `partitive` and `copularOf` are not decisive in any test** ([review6] R6-3):
    the boundary behaviour is by code reading only, and the reviewer's mutation (deleting `open(boundary)` from
    `copularOf`, by code reading) leaves "R14, R16, R18, R20 and `Repair19Spec`" passing; a regression would
    only over-refuse (safe direction).
    Consequence: the answer is the window-wide ranking, which states its scope; no particular person's coauthors
    are claimed.
  - *A note held in process only*: "When a common word in a person slot abstains in a who/which question
    ("coauthors of Baker"), in-process `RagOutcome.gaps` still holds that word's common-word note; the public
    abstention summary does not include it" ([rep15] RISKS). Repairs 17 and 19 report no change to it ([rep17];
    [rep19]).
  - Listed for the human in section 18.2.
- **Cost.** The rule refuses more who/which questions than before. The orchestrator named "a small over-refusal
  risk" before the human chose "Extend the rule" ([run-status] "Decision after repair 14"). The benchmark scores
  are unchanged: 44 of 46 in [v14], [v16] and [v18] (section 17.2).

**Clause locality and the narrowed own phrase (`/8`, repair 17; code review round 4 R4-1, R4-2 and INFO R4-4;
human decision 2026-11-15 "Fix R4-1 and R4-2", section 2).** From [coverage] (`/8` paragraph, `PersonWords`,
`personReferences`, `personReason`, `asksForResearchers`), [wf] (the class comment "Changes from `/8`", lines 129
to 138, and the call site, lines 379 to 399), [review4] section 2 and [rep17] "Design". Repair 19 widened the own
phrase of R4-2 again (R5-1; next paragraph):

- **The gap (R4-1, LOW, under-refusal).** "the antecedent rule ignores clause locality": under `/7` "any earlier
  population noun or "who"" could be the antecedent. The reviewer's scenario, by code reading: "Which researcher
  has the most joint publications with her between 2010 and 2029?" maps to `RESEARCHER_RANKING WEIGHTED_DEGREE`
  with no name, "her" took "researcher" as antecedent, and the answer was the "window-wide weighted-degree ranking,
  though "her" can only be another person"; "Same with "Who has the most joint publications with them …" ("who" as
  antecedent) and, outside who/which, "Show the researcher with the most joint publications with her …"". "No
  claim false (scope stated)" ([review4] R4-1; the review's line numbers refer to the `/7` source).
- **The gap (R4-2, LOW, over-refusal).** "`ownPhrase` ... covers everything from the copula to the next clause
  boundary": "Who are the top 10 by their publication count between 2010 and 2029?" abstained "with the person
  reason, though the window-wide ranking answers it exactly. Safe direction" ([review4] R4-2).
- **R4-1, clause locality.** "an object-form pronoun (`PersonWords.ObjectPronouns`: "him", "them", and "her" when
  it is not a possessive determiner, that is when the next token is not a word or is a preposition, conjunction or
  article, `PersonWords.ObjectFollowers`) directly after a co-participant preposition
  (`PersonWords.CoParticipants`), or after the "of" of a relation noun ("coauthors of them"), takes an antecedent
  only from an earlier clause: before the last clause opener before it (sentence punctuation, or a comma or
  coordinating conjunction followed by a question word, `PersonWords.QuestionWords`: "..., and who published with
  her?")" ([coverage] `/8` paragraph). The sets ([coverage] `PersonWords`):
  - `CoParticipants` = with, without, alongside, against, to, toward, towards, from;
  - `ObjectPronouns` = him, her, them;
  - `ObjectFollowers`: 40 words, 33 prepositions (of, in, on, at, by, for, from, to, with, ...), the conjunctions
    and, or, but, nor, and the articles the, a, an;
  - `QuestionWords` = who, whom, whose, which, what, how, where, when, why; `Coordinators` = and, or, but, nor.
- **Why these prepositions.** "such a preposition marks the other party of a two-party relation (joint work,
  collaboration, connection, path, distance, comparison) whose first party is the clause's subject, and a plain
  pronoun there cannot be bound by that subject (the same person is said with a reflexive, "with herself", which
  is not an object form here)". "Kept outside the set on purpose: "between" and "among" (a group that can include
  the subject: "joint papers between them"), partitive "of" ("Who of them"), "by", "for", "about" and the places
  and times ("in", "at", "during"), where the subject can be meant" ([coverage]). Relation-noun "of" was added
  "because otherwise the R4-2 narrowing would let "who" be the antecedent in "Who are the coauthors of them …?""
  ([rep17] "Design"; ASSUMPTIONS 1).
- **Direction.** "The rule only removes antecedents, so it can only make a question abstain, never answer one
  that `/7` refused. Possessive determiners ("with their coauthors", "with her coauthors") keep the `/7` rule and
  refer back" ([coverage]). The possessive control "Who published the most papers between 1996 and 2009 with their
  coauthors?" ([r15spec]) is still answered (`Repair15Spec` passes in [v20]).
- **R4-2, the own phrase.** "Now the own phrase holds only a pronoun directly after the copula or partitive,
  optionally after one quantifier (`PersonWords.PhraseDeterminers`), itself optionally followed by "of": "Who are
  their coauthors", "Who among their coauthors", "Who of them", "Who are all their coauthors", "Who among all of
  their coauthors" still abstain" ([coverage]). `PhraseDeterminers` = all, both, each, any, some, most, many, none,
  one, few, several ([coverage] `PersonWords`). So "Who are the top 10 by their publication count ..." is
  "answered as the ranking" ([rep17] "Design"). Unlike R4-1, this change gives the interrogative more antecedents,
  so it answers questions that `/7` refused (by code reading of `ownPhrase`). Code review round 5 found that it
  also answered two forms it should not (R5-1; next paragraph).
- **R4-4 (INFO), the reason's scope wording.** The reviewer: "`CollaborationWorkflow.scala:367` passes
  `probing.global`, false whenever "who is" adds `SEMANTIC_EXPLANATION` ... so every "Who is …" ranking abstention
  states "it is not a who/which question" (false about the question, inside an abstention)", and
  "`QuestionCoverage.scala:7` still says `rag-question-coverage/5` while `RuleVersion` (l.190) is `/7`" ([review4]
  R4-4). Now "the who/which wording of
  `personReason` is chosen by whether the question asks for researchers (`asksForResearchers`), not by
  `Probing.global` ... The wording of every other question is unchanged, byte for byte" ([coverage]); the object
  comment names `/8`, "pinned by a test to `RuleVersion`" ([rep17] "Design"; check T). `asksForResearchers` is a
  whole-word match of "who", "whom" or "which" ([coverage] `AsksForResearchers`). "The reported word drops a
  sentence-final period ('her' not 'her.')" ([rep17] "Design").
- **Where it runs.** Unchanged: the same call site, after the identity, unchecked-run, shortest-path and
  needs-a-researcher checks and before `Windows.choose` ([wf] lines 379 to 399, `Windows.choose` on line 402 in
  the current file; section 4).
- **rag-engineer's tests** ([r17spec], 9 tests). Six R4-1 questions that must abstain with the person reason, "no
  synthesis call, never the window-wide ranking": the reviewer's three plus "Which researchers have the most joint
  publications with them …", "Which researcher has the most joint publications with him?" and "Which researcher,
  between 2010 and 2029, has the most joint publications with her?"; four R4-1 controls answered as the
  window-wide ranking (two "with their coauthors", "with her coauthors", and "…, and who published the most papers
  with her?", whose antecedent is in an earlier clause); the R4-2 question answered; five R4-2 refusal controls
  ("Who are their …", "Who among their …", "Who are all their …", "Who among all of their …", "Who are the
  coauthors of them …"); a unit test of `personReferences` with 29 cases; three R4-4 tests (the "Who is her most
  prolific coauthor …" wording, the non-who/which reason "byte-identical to /7", the object comment's version);
  and the versions test ([r17spec]; [rep17] "Design").
- **Failing before the fix.** [v17before] "Failed: Total 9, Failed 7", and the rerun on the final spec text
  ([v17before2], "final spec text, old source") the same; "each intended: 6 R4-1 cases answered as the window-wide
  ranking; the R4-2 question abstained with 'their'; the "Who is her …" reason said "it is not a who/which
  question"; comment said `/5`; versions `/7`, `/8`" ([rep17] COMMANDS RUN 1; check X). The two tests that passed
  before are the R4-1 controls and the R4-2 refusal controls, which `/7` already met (**derived** from the seven
  `==> X` names, check X). After: [v17after] "Failed: Total 9, Failed 1" ("trailing period 'her.'", then fixed),
  `rag/test` 260 ([v17test]), and the full check [v17] with only R06-0 failing (section 1.1).
- **test-engineer's re-test (repair 18; [p9r18spec]).** "Every question differs from rag's `Repair17Spec` (window,
  noun, verb or word order), except the R4-2 question the work order names verbatim" ([p9r18spec] header). From
  repair 20, `P9Repair18Spec` uses the shared `P9Kit.PersonRefusal` checks ([rep20] FILES MODIFIED). The counters
  in [v20]:
  - R18-1, nine ranking questions naming nobody with "with her", "collaborated with him" or "with them", six
    who/which and three not, each required to abstain before synthesis with the person reason in the scope
    wording of its question form: "cases=9 whoWhich=6 abstained=9 personReason=9 rankingPlans=9
    windowWideRanking=0 rankedInSummary=0 stated=0 synthesisCalls=0 unreadNote=0 withProblems=0" (line 2146;
    [r18-1-20]). The three non-who/which reasons use "it is not a who/which question over all researchers" (lines
    2143 to 2145).
  - R18-2, five controls: three "with their coauthors" possessives, and "joint publications between them" with
    "Which researchers" and with "Who" ("between" kept out on purpose), each answered as the window-wide ranking:
    "cases=5 whoWhich=4 abstained=0 personReason=0 rankingPlans=5 windowWideRanking=5 rankedInSummary=5 stated=55
    synthesisCalls=5 unreadNote=0 withProblems=0" (line 2152; [r18-2-20]). In [v18] the count was `unreadNote=1`,
    the note on "Who wrote the most papers with their coauthors between 1996 and 2009?" ([v18] lines 2095 and
    2100); repair 19's R5-3 made "wrote" question vocabulary, and that row now has no note ([v20] line 2147;
    [rep19] VALIDATION RESULTS). The control does not check the note ([p9r18spec] `controlProblems`).
  - R18-3, the work order's "Who are the top 10 by their publication count between 2010 and 2029?" and "Who are
    the top 5 ranked by their publication count between 1996 and 2009?", answered as the window-wide ranking:
    "cases=2 ... abstained=0 ... windowWideRanking=2 rankedInSummary=2 stated=17 synthesisCalls=2 ...
    withProblems=0" (line 2155; [r18-3-20]).
  - R18-4, "Who are their coauthors with the most papers ..." and "Who among their coauthors wrote the most papers
    ...", still refused with the person reason: "cases=2 ... abstained=2 personReason=2 ... withProblems=0" (line
    2158; [r18-4-20]).
  - R18-5, the R4-3 self-check: "Who has more distinct coauthors between 2010 and 2029, Smith or Taylor?" is a
    ranking plan naming nobody that abstains for another reason (the alternatives rule), and the refusal check
    rejects it: "withProblems=1 problems=the abstention reason is not the person reason ('refers to one
    particular person')" (line 2160; [r18-5-20]); the test asserts that rejection ([p9r18spec]). From repair 20 its
    name says it "self-checks the shared check used by R14, R16, R18, R20" ([rep20] FILES MODIFIED).
  - Failing-before evidence is rag's (section 1.1, "Failing-before evidence"); `P9Repair18Spec`'s own wordings
    "were not run on the `/7` source" ([p9r18spec] header).
- **Residuals of `/8`** ([coverage] "`/8` residuals"; [rep17] "Residuals"), with their consequences. All are
  **by code reading, not run**; the code still lists them under `/9`, and marks the second "closed by `/9`":
  - *A relative clause is not a separate clause*: "Who has the most coauthors who published with them?" abstains
    ("safe direction"). Consequence: refused with the person reason although "them" may mean the top-ranked
    researchers; nothing false is stated.
  - *Closed by `/9`*: a possessive inside the own phrase but not directly after the copula, "Who are the coauthors
    of their coauthors?", "takes the interrogative as antecedent and is answered as the ranking (it names nobody;
    closed by `/9`)" ([coverage] `/8` residuals). Under `/9` the pronoun directly after the "of" of a copular
    phrase is in the own phrase, "the coauthors of their coauthors" (the `/8` residual above; any "of", partitive
    or of a relation noun ...)" ([coverage] `/9` paragraph), so the question abstains; rag-engineer: "the
    relation-noun case also closes the documented `/8` answered-direction residual (slightly beyond the review's
    wording; safe direction)" ([rep19] Design). rag-engineer's unit test of the `/9` own phrase expects the
    reference `their` for "Who are the coauthors of their coauthors?" ([r19spec], passing in [v20]); no end-to-end
    case logs that wording, and the R5-1 copular cases that share its rule abstain in [v20] (R20-1, below).
  - *An object pronoun directly after a verb* ("Who cites them most?") "is not covered". Consequence: "who" stays
    its antecedent, so if the plan is a ranking naming nobody, the window-wide ranking is answered with its scope;
    whether the local planner gives such a wording a ranking plan is not shown.
  - *A conjunction not followed by a question word does not open a clause*: "Which researcher has the most
    coauthors and the most papers with her?" "abstains, as it should", and "Which researchers have the most
    coauthors and did they publish with them?" "abstains too (safe direction)". Consequence: the second is refused
    although "them" may have an earlier antecedent; nothing false is stated.
  - *Kept outside on purpose*: "between" and "among"; "Which researchers have the most joint publications between
    them …" and "Who has the most joint publications between them …" are answered as the window-wide ranking (R18-2
    in [v20], line 2152), as the code intends ("a group that can include the subject").
  - Listed for the human in section 18.2 (the open ones).
- **Cost.** R4-1 refuses more questions (an object pronoun after "with" and the other co-participant
  prepositions), R4-2 answers more ("Who are the top 10 by their publication count …"). The benchmark scores are
  unchanged: 44 of 46 in [v18] (section 17.2); the real-question rates are not measured (section 19).

**The own phrase widened again (`/9`, repair 19; code review round 5 R5-1, option (b), and INFO R5-3; human
decision 2026-11-15 "Fix R5-1", section 2).** From [coverage] (`/9` paragraph, `PersonWords`, `ownPhrase`), [wf]
(the class comment "Changes from `/9`", lines 140 to 149, and the call site comment, lines 379 to 388), [review5]
R5-1 and R5-3, and [rep19] "Design":

- **The gap (R5-1, LOW, under-refusal).** "The R4-2 narrowing reopens the R14-4 outcome for a plural possessive
  deeper in the own phrase": `/8` treated "only the pronoun directly after the copula or partitive, plus at most
  one quantifier and "of"" as the own phrase. The reviewer's scenarios, by code reading: A, "Who are the most
  prolific of their coauthors between 2010 and 2029?", and B, "Who among the coauthors of their group has the most
  papers between 2010 and 2029?", were answered as the window-wide ranking, where `/7` abstained; ""their" cannot
  refer to "who" in either"; "No claim false (scope stated)". "The reviewer's round 4 R4-2 option caused this and
  the reviewer did not flag it" ([review5] R5-1).
- **The rule.** "`ownPhrase` = `direct || partitive || copularOf`" ([rep19] Design), in the code ([coverage]
  `ownPhrase`; `/9` paragraph):
  - `direct`: `/8`'s rule unchanged, "directly after a copula or partitive that directly follows it, optionally
    after one quantifier and "of"";
  - `partitive`: "a pronoun in a partitive phrase ("who among", "who of") is in the own phrase when it lies before
    the next verb (`PersonWords.PhraseVerbs`: person verbs, copulas, do-support, modals, without the relation nouns
    "work", "works", "coauthor") or clause boundary (`PersonWords.ClauseBoundaries`, `/7`'s set restored): `/7`'s
    extent";
  - `copularOf`: "a pronoun in a copular phrase ("who are", "who is") is in the own phrase when it lies directly
    after an "of" (optionally after one quantifier and "of", as in `/8`) before the next clause boundary: "the most
    prolific of their", "the top 5 of their", "the most prolific of them", "the coauthors of their coauthors"".
  - Code review round 6: "R5-1 CLOSED (fixed as decided; consequence R6-1)"; "`direct` is `/8`'s rule unchanged";
    both review scenarios abstain ([review6] section 1). **R6-1 (LOW, over-refusal).** "`copularOf` treats any
    "of" as opening the own phrase", while round 5's option (b) "asked only for a partitive "of"". The
    reviewer's scenario, by code reading: "Who are the most prolific by the number of their papers between 1996
    and 2009?" is a ranking plan naming nobody, `copularOf` is true, "no population noun before "their"", so it
    "abstains with the person reason"; "Under `/8` answered"; "their" means the people asked for, the "same form
    the human chose to answer in R4-2"; other wordings "on the basis of their …", "in terms of their …"
    ([review6] R6-1). Accepted by the human in chat, pending `human-gate.md` (section 18.2).
- **The sets** ([coverage] `PersonWords`): `ClauseBoundaries` = `, ; : . ? !`, and, or, but, "`/7`'s set, restored
  in `/9` for R5-1"; `Modals` = can, could, will, would, shall, should, may, might, must; `PhraseVerbs` =
  "(PersonVerbs ++ Copulas ++ DoSupport ++ Modals) -- RelationNouns". "A verb outside the set does not end the
  phrase, so the phrase runs on to the clause boundary (safe direction ...)" ([coverage] `PhraseVerbs` comment).
- **Direction.** "Each case below is added to `/8`'s own phrase, never in place of it, so `/9` can only make a
  question abstain that `/8` answered, never answer one `/8` refused" ([coverage] `/9` paragraph). `ownPhrase` is
  used "only to remove "who" as an antecedent" ([rep19] Design). Still answered: "Who are the top 10 by their
  publication count ..." (no "of" before "their") and "Who among the top 10 has the most papers with their
  coauthors ..." (after the verb) ([coverage]). Code review round 6: "Only adds abstentions vs `/8`? For R5-1 yes
  ... For `/9` as a whole no, on purpose: R5-3 answers "List the authors that wrote the most papers …", which `/8`
  refused through N2"; the code and workflow comments "scope the claim correctly" ([review6] section 2).
- **R5-3 (INFO), "write", "wrote", "written".** The reviewer: they "are in `PersonVerbs` ... but not in `Known`, so
  "wrote" is an unread word ...; outside who/which, N2 then makes "List the authors that wrote the most papers …"
  abstain (over-refusal, safe direction)" ([review5] R5-3). Now they "are in `Known`, like "published" and
  "worked", so they are no unread words ... The person slots do not read `Known` ("wrote with X", "does X write"
  are still slots)" ([coverage] `/9` paragraph; `Known`, the comment "`/9` (R5-3)"). rag-engineer: "List the
  researchers that wrote with field …" "now abstains with the person reason naming 'field'; before, via N2 on
  'wrote'" ([rep19] Design). The effects in the adversarial logs are R18-2's and two R16-2 rows' unread-words
  notes and one R14-2 reason (above; [rep19] VALIDATION RESULTS). Code review round 6: "R5-3 CLOSED (consequence
  R6-2)", "person slots do not read `Known`" ([review6] section 1); the consequence R6-2 is in the `/6` residuals
  paragraph above.
- **Versions.** "`rag-question-coverage/8`→`/9`; `rag-workflow/9`→`/10`. Unchanged: `rag-synthesis-prompt-v6`,
  `rag-safe-text/2`, `rag-gap-notes/1`" ([rep19] Design). `CollaborationWorkflow.scala` changed in comments only:
  "no code change; N2 reason at l.635 untouched" ([rep19] FILES MODIFIED); after the new comment lines that
  sentence is on line 647 of the current file (D19; check T).
- **rag-engineer's tests** ([r19spec], 7 tests): the R5-1 refusal cases (copular "directly after 'of'", partitive
  "before the next verb"); the R5-1 refusal controls ("R18-4 ('Who are their ...', 'Who among their ...') and the
  R4-1 object pronouns still abstain"); the R5-1 over-refusal controls ("'Who are the top 10 by their publication
  count ...' (R18-3) and its variant, and a pronoun after the partitive phrase's verb, are still answered"); a unit
  test of the `/9` own phrase; the R5-3 test; the R5-3 person-slot controls; and the versions test (test names in
  [r19spec]). "all 6 R5-1 questions abstain with the who/which person reason naming 'their' or 'them',
  `tasks=PLAN_QUERY` (no synthesis call); R18-3 and its variant still answered" ([rep19] TEST RESULTS).
- **Failing before the fix.** [v19before] "Failed: Total 7, Failed 4", then, with the case set corrected,
  [v19before2] "Failed: Total 7, Failed 5" ("first log kept"): "all 6 R5-1 questions answered under `/8` with
  `globalRanking=true` ...; rule test 9 mismatches; R5-3 test failed ("'wrote' is not in Known"); slot test failed
  (reason was the N2 identity reason, not the person reason); version test failed" ([rep19] COMMANDS RUN, TEST
  RESULTS; check X). The two tests that passed before are the refusal and over-refusal controls, which `/8`
  already met (**derived** from the five `==> X` names of [v19before2], check X). After: [v19after] "Passed: Total
  7, Failed 0", `rag/test` 267 ([v19test]), and the full check [v19] with only R06-0 failing (section 1.1).
- **test-engineer's re-test (repair 20; [p9r20spec]).** "Every question differs from rag's `Repair19Spec` (noun,
  copula, partitive, verb, quantifier or window)" ([p9r20spec] header). The counters in [v20]:
  - R20-1, five copular "Who are/is/were the most X of their Y ..." who/which questions (nouns, copulas, an
    adjective with a "by" phrase after, a number inside the phrase), each a ranking plan naming nobody: "cases=5
    whoWhich=5 abstained=5 personReason=5 rankingPlans=5 windowWideRanking=0 rankedInSummary=0 stated=0
    synthesisCalls=0 unreadNote=0 withProblems=0" (line 2066; [r20-1]). Each reason names 'their' (lines 2061 to
    2065).
  - R20-2, four partitive "Who among/amongst the X of their Y <verb> ..." questions, among them "Who among the
    collaborators of their group wrote ..." ("a person verb since R5-3"): "cases=4 whoWhich=4 abstained=4
    personReason=4 rankingPlans=4 windowWideRanking=0 ... withProblems=0" (line 2071; [r20-2]).
  - R20-3, three "Who of their collaborators ..." questions, "/8: also abstained, the pronoun directly after the
    partitive" (a boundary case): "cases=3 ... abstained=3 personReason=3 ... withProblems=0" (line 2075; [r20-3]).
  - R20-4, six over-refusal controls ("Who are the top 3 by their publication count ...", "Who are the top 10 by
    their distinct coauthors ...", "Who among the top 5 has the most joint publications with their coauthors ...",
    "Who among the top 10 published the most papers with their collaborators ...", a "..., and how many of
    their ..." clause and a "...; what are their ..." clause), each answered as the window-wide ranking: "cases=6
    whoWhich=6 abstained=0 personReason=0 rankingPlans=6 windowWideRanking=6 rankedInSummary=6 stated=54
    synthesisCalls=6 unreadNote=0 withProblems=0" (line 2082; [r20-4]). Code review round 6: "controls 5 and 6
    pass for other reasons (R6-3)": the ", and how many of their …" control is answered because "authors" is a
    population antecedent, and in the "; what are their …" control "the verb "has" ends the partitive phrase ...
    before ";"" ([review6] R6-3, section 4). So these two controls, labelled as clause-boundary tests, do not test
    the boundary (section 18.2).
  - R20-5, the self-check of the shared refusal check (R5-2): the refused R20-3 case passes the check in its own
    scope wording ("asIs=0") and fails it in the other ("asOtherScope=the person reason does not use the scope
    wording 'it is not a who/which question over all researchers'"), and an answered R20-4 control fails it
    ("control=answered; ...") (line 2085; [r20-5]); the test asserts all three ([p9r20spec] R20-5). Code review
    round 6: "R5-2 CLOSED"; "R20-5 is a genuine self-check" ([review6] sections 1 and 4).
  - R20-6, an **observation, not asserted**: "Who among the members of their group wrote the most papers between
    2010 and 2029?" and "Who among the scientists of their team has the most publications between 1996 and 2009?"
    are each answered as the window-wide ranking: "cases=2 whoWhich=2 abstained=0 ... windowWideRanking=2
    rankedInSummary=2 stated=22 synthesisCalls=2 unreadNote=0 withProblems=2 answered=2" (lines 2086 to 2088;
    [r20-6]). `withProblems=2` is the refusal check reporting that both were answered; the test asserts only that
    each "reaches the rule as a ranking plan naming nobody" ([p9r20spec] R20-6). test-engineer: ""members",
    "scientists" are in `PersonWords.PopulationPlural`, so they count as antecedents of "their". This is the `/9`
    residual rag-engineer documents" ([rep20] RISKS 1).
  - Failing-before evidence is rag's (section 1.1); "R20-1 and R20-2 would have been answered under `/8`" ([rep20]
    TEST RESULTS).
- **Residuals of `/9`** ([coverage] "`/9` residuals (safe direction unless stated)"; [rep19] RISKS), with their
  consequences:
  - *A partitive phrase with a verb outside `PhraseVerbs` before the pronoun*: "Who among the top 10 ranked by
    their publication count ..." "runs on to the clause boundary and abstains". Consequence, by code reading:
    refused with the person reason although "their" can mean the top 10; nothing false is stated.
  - *A copular "of" before a pronoun in a relative clause*: "Who are the ones that published most of their papers
    ..." abstains. Consequence, by code reading: refused although "their" can mean "the ones"; nothing false is
    stated.
  - *A population noun inside the own phrase is still an antecedent* (the answering direction): "Who among the
    researchers of their group ..." "is answered, as in `/6`: it names nobody" ([coverage]). test-engineer's R20-6
    shows it for "members" and "scientists" (above, not asserted). Consequence: the window-wide ranking, which
    states its scope ("Ranked by" in the summary, [v20] lines 2086, 2087); no particular person's group is
    claimed. Code review round 6 grades this R6-4, LOW: "Under-refusal of the class the human chose to refuse in
    R14-4; no claim false"; cause: "members", "scientists" are population antecedents "checked before the own
    phrase" ([review6] R6-4). Accepted by the human in chat, pending `human-gate.md` (section 18.2).
  - *A word token that ends with "."* ("papers.") "is no clause boundary, so the own phrase runs on (safe
    direction)" ([coverage]; the `TokenRe` note of [review5] R5-3). Consequence, by code reading: a pronoun in the
    sentence after such a token can be read as inside the own phrase, so the question is refused; nothing false is
    stated.
  - *Any "of" in a copular phrase* (R6-1, found by code review round 6; not in the code's `/9` residual list,
    [review6] R6-1): "Who are the most prolific by the number of their papers ..." abstains (above, under the
    rule). Consequence, by code reading: refused with the person reason although "their" means the people asked
    for; nothing false is stated.
  - *The clause-boundary terms are untested* (R6-3, [review6] R6-3): not a behaviour change; the boundary outcome
    is by code reading only (the `/7` residuals paragraph above).
  - Listed for the human in section 18.2.
- **Cost.** For R5-1, `/9` only adds abstentions compared with `/8` (above); R5-3 removes N2 refusals of questions
  with "wrote", "write" or "written", and with them the N2 abstention of "What does he write about?" (R6-2, the
  `/6` residuals paragraph above) ([review6] section 2, R6-2). The benchmark scores are unchanged: 44 of 46 in [v20], "every outcome identical"
  to repair 18 ([rep19] TEST RESULTS; [rep20] "Benchmark"; section 17.2); the real-question rates are not measured
  (section 19).

**Evidence.**

- Repair 09, failing before the fix: [v09before] "Failed: Total 6, Failed 4" ([r09spec] P9-F32 (R08-5), P9-F32
  bound, P9-F31 (R08-4), versions). After: [v09test] "Passed: Total 223, Failed 0" (check X).
- Repair 11, failing before the fix: [v11before] "Failed: Total 11, Failed 9"; "every N1 case answered
  "globalRanking=true unreadNote=true"" ([rep11] TEST RESULTS; check X). After: `Repair11Spec` 12/12
  ([v11after3]). "The 12th test (appended instruction on a one-researcher question abstains with no synthesis call)
  was added after the fix, so it has no before log" ([rep11] TEST RESULTS).
- test-engineer's own N1 cases ([p9r12spec]), in [v20]: R12-1, with Kaiming He planted and the review's question,
  "abstained=true reached=1 plantedReached=true windowWideRanking=false synthesisCalls=0" (line 2128), with the
  reason "the planner did not read 'kaiming he', which matches a researcher name (IDENTITY_UNCERTAIN: the matching
  researcher has resolution status NO_RUN_SCOPED_RECORD)" ([r12-1]); R12-2, four capitalised "Field" and "Bridge"
  wordings "different from rag's own tests", "cases=4 withProblems=0 abstained=4" (line 2133; [r12-2]). They were
  "Not run against pre-repair-11 code; failing-before evidence is rag's `rag-repair11spec-before.log`" ([rep12]
  "N1 cases").
- In [v20]: R08-5 "questions=5 answeredAsGlobalRanking=0 withFalseUnreadNote=0" (line 1655); R08-6 "mustAbstain=11
  answered=0" (line 1670); R06-7 "questions=5 answeredAsGlobalRanking=0" (line 2023); R02-4 "answerable=35
  answerableAbstainedByCoverage=0" and "abstainedThroughCoverage=1 BQ-40" (line 2191) (check N).
- Over-abstention cost in [v20]: R02-5 "ordinaryWithSurnameWord=8 abstainedByCoverage=5 ... answered=3" (line
  2204), unchanged since repair 07. In [v05] (`/2`) the same test read "abstainedByCoverage=0 ... answered=8". The
  change follows the human's "Only exempt non-researchers" decision ([rep07] "Observation tests that changed";
  section 18.2). rag-engineer: none of 321 printed observation lines changed from repair 10 to repair 11 "(after
  masking query, evidence and bundle IDs)" ([rep11] TEST RESULTS).
- **Still answered as a ranking of everyone** (recorded, follows the human decision; [rep08] observation): with
  no such researchers in the graph, "Who has more distinct coauthors, Smith and Taylor?", "... Smith/Taylor?" and
  "Who has the most distinct coauthors between 2010 and 2029, Baker?" give `DISTINCT_COAUTHOR_COUNT 2010-2029 over
  117`, each with its notes ([v20] lines 1667 to 1669; R08-6 "ordinaryRecorded=3 ordinaryAnsweredAsRanking=3
  silent=0"). Each is a global who/which question, so N2 does not apply to it, and none has a person slot or a
  pronoun, so `/7` to `/9` do not either ([coverage] "Unchanged in who/which questions"). The alternatives rule covers only `or`, `versus`
  and `vs` (section 18.2).

## 8. Identity resolution and abstention

### 8.1 Resolution (`rag-identity-resolution/2`)

**Phase 11:** this subsection describes `/2`, kept as history. Under `/3` (Phase 11 repair 13), a flagged
merge is not a usable identity. It resolves as `IDENTITY_UNCERTAIN` with status factor 0.5. Section 0.3 has
the details.

From the `ResearcherResolver` class comment and code ([resolver]) and [r01] "Identity resolution":

- **Lookup.** A researcher ID is looked up by ID (`researcher-by-id/1`). A name is folded with `NameFold` and
  matched by `researchers-by-name/1`: an equal folded name, or the same surname (`ENDS WITH " " + surname`). The
  call asks for at most `min(200, 5 * maxCandidatesPerName)` rows, 50 with the defaults (**derived** from
  `maxCandidatesPerName = 10`, [settings]).
- **NameFold** (`rag-name-fold/1`, [fold]) mirrors hadoop `TextNorm.normalizeName` as read on 2026-11-14 at HEAD
  `fd8271c`: the DBLP homonym suffix is removed, `Family, Given` becomes `Given Family`, then NFKD, combining
  marks removed, lower case, a fixed letter map, format characters deleted, other non-letters as separators. rag
  cannot depend on `hadoop`, so it is a copy ([fold] object comment).
- **Match scores**: `ID` 1.0; `EXACT` 1.0 (equal folded name, at least two tokens); `COMPATIBLE` 0.6 (same surname,
  given names equal or initials of each other); `SURNAME_ONLY` 0.3 (one-word query).
- **`/2` bound on COMPATIBLE** (repair 07, review finding 5): "`q.zip(c)` compares only the shorter list, so a
  query with many extra tokens matched any candidate. The query's given names are now at most
  `MaxQueryGivenNames` [4], at most one more than the candidate's, and hold no digit" ([fold] `compatible`;
  [rep07] item 5). R08-7 in [v20]: "boundCases=6 boundWrong=0" (line 1684).
- **Candidate context**, per candidate (`IdentityFact`, [resolver] `enrich`):
  - source identifiers (none for a `scid-v1:` ID);
  - resolution status and policy, mention count, up to 5 canonical link IDs and up to 5 decision IDs, from
    `researcher-resolution` under the active run;
  - up to 3 affiliations (`researcher-affiliations/1`);
  - up to 5 top coauthors over every window (`coauthor-context/2`).
- **Decision**:
  - **RESOLVED** only when all of these hold: exactly one candidate scores 1.0; neither the query nor the kept
    list was cut; the query is not initials-only while another compatible candidate exists; and the stored
    status is `LINKED` or `UNLINKED`.
  - **IDENTITY_UNCERTAIN**: the same single candidate, but the status is anything else (`CONFLICT`,
    `UNRESOLVED`, or `NO_RUN_SCOPED_RECORD` when the active run has no record).
  - **NOT_FOUND**: no candidate, or a name with no letters.
  - **AMBIGUOUS**: every other case.

  "The resolver never picks one of several candidates" ([resolver] class comment).
- **Confidence** (the bundle's `identityConfidence`): match score times 1.0 (`LINKED`), 0.9 (`UNLINKED`) or 0.5
  (other). The graph node's own `identityConfidence` is reported as `nodeIdentityConfidence` and not multiplied
  in; "the Phase 7 sample stores 0.0 for every node" ([resolver]).

Sample cases from [r01], each covered by a test that passes in [v20] ([resspec]; [wfspec]): "Ying Liu" (2 nodes)
is AMBIGUOUS; "Y. Liu", "Liu" and "R. Bryant" are AMBIGUOUS; "T. Elkind" (UNRESOLVED) is IDENTITY_UNCERTAIN;
"Bryant, Randal E." and "RANDAL E BRYANT" resolve; a duplicate node makes a resolved name ambiguous. Gate tests:
`P9GateIdentitySpec` 8/8 in [v20], including G2c (P9-F02), which failed in [v02] (check F).

### 8.2 Abstention

An abstaining response has a summary that starts with `ABSTAINED:`, and the audit is still written ([wf]
`AnswerAssembler.abstention`; [wf] class comment; test "an uncertain identity and a missing active run abstain;
the audit is still stored", [wfspec]).

(Phase 11: since `rag-workflow/11`, a name that resolves to one flagged merge is also an uncertain identity
under item 4 below. It abstains with the candidates, the reason and the rejected decision IDs, as the human
decided ("Abstain (Recommended)"; sections 0.1 and 0.3).)

The workflow abstains when ([wf] class comment and `steps`):

1. the request is invalid: no request, a bad session ID, a blank question, or a question over `maxQuestionChars`
   (default 2000);
2. there is no active run pointer, or it has no valid `runId` or `sourceVersion`;
3. the planner fails after its attempts, or no allowlisted operation fits;
4. identity resolution fails, or any name is not RESOLVED. The answer then lists every candidate as an IDENTITY
   claim (below). No metric is fetched ([wf] `identityAbstention`);
5. **(from `rag-workflow/2`)** the question holds words the planner did not read that match a researcher
   (section 7.4). The reason reads "the planner did not read '<words>', which matches a researcher name (...)";
6. **(from `rag-workflow/4`)** the question names an alternative that matches no researcher: "the question names
   '<name>' as an alternative it asks about, and no researcher in the graph matches it (...)" ([wf]
   `identityAbstention`; section 7.4);
7. **(from `rag-workflow/5`)** an unread run is not checked within the 8 lookups (`UncheckedReason`, section
   7.4);
8. **(from `rag-workflow/6`, N2)** outside a global who/which question, an unread run was checked and matches no
   researcher (section 7.4). The reason reads "the planner did not read '<word>', and no researcher in the graph
   matches it; ..." ([wf] `identityAbstention`);
9. `SHORTEST_PATH` without exactly two resolved researchers, or `DIRECT_COAUTHORS`, `COMPONENT_LOOKUP`,
   `COMMUNITY_COMPARISON` or `TEMPORAL_COMPARISON` with none;
10. **(from `rag-workflow/7`, R3-1; from `rag-workflow/8` also inside a global who/which question, R14-4; from
    `rag-workflow/9` with coverage `/8`, R4-1, R4-2, R4-4; from `rag-workflow/10` with coverage `/9`, R5-1)** a ranking that resolved no researcher would answer a
    question that refers to one particular person (section 7.4). The reason reads "the question refers to one
    particular person ('<word>') whom the plan does not name, ...", with "the who/which question is about that
    person, not about all researchers" when the question asks "who", "whom" or "which" ([coverage] `personReason`,
    `asksForResearchers`; [wf] lines 379 to 399);
11. the years are not inside one configured window (section 4);
12. a graph question produced no graph fact ("insufficient evidence: no stored graph fact answers the question").
    A ranking refused for a venue filter or for a pool over 500 abstains through this rule (section 16, D3);
13. a semantic-only question has no semantic context, no graph fact and no resolved researcher;
14. the evidence bundle cannot be built or bounded;
15. **(from `rag-workflow/2`, P9-F15)** no evidence item fits the context budget: "insufficient context budget: no
    evidence item fits retrieval.contextTokenBudget, so the model is not called" ([wf]; [r01spec] "P9-F15: a
    context budget that fits no evidence item abstains without a synthesis call");
16. synthesis fails after its bounded attempts;
17. no claim survives verification;
18. an internal fault, or a response that fails the core answer contract.

**Candidate lines of an identity abstention** are canonical renderings checked by the verifier ([wf]
`identityAbstention`; [render] IDENTITY form):

- "The name 'QUERY' may refer to NAME (ID)." when the query name is safe text, else "A name of the question may
  refer to NAME (ID)." (review finding 5; [render] `QueryUnsafe`). R08-7 in [v20]: "unsafeQueries=10 quoted=0
  safeQueries=3 mayReferTo=3 markProblems=0" (line 1684).
- A candidate whose stored status is not LINKED or UNLINKED is written "NAME (ID, identity unresolved)" (R06-9,
  [rep07] item 10).
- The query names in the abstention reason follow the same rule: a name is quoted only when safe, otherwise "a
  name of the question" ([wf] `q`; [rep07] item 3).
- Recorded limit: "Top-coauthor names in abstention candidate lines are not marked unresolved (context, not
  claims)" ([rep07] RISKS; section 18.2).

## 9. Graph query templates and ranking rules

### 9.1 Why user text never becomes Cypher

- **Fixed templates.** The template set `rag-graph-templates/2` has nine constant openCypher texts ([tpl]
  `GraphTemplates.all`). `BoundedGraph.run` refuses any template not in that set (`UNKNOWN_TEMPLATE`) ([tpl]).
- **Values travel as parameters.** Every value reaches the template as a `$parameter`. The parameter names must
  be exactly the template's list, or the call is refused (`PARAMETERS_REFUSED`) ([tpl] `BoundedGraph.run`).
  Coverage lookups (section 7.4) and place-phrase checks use the same parameterized `researchers-by-name/1`
  ([coverage]; [wf] `knownNames`). So unread words of a hostile question reach the graph only as parameter values:
  in G5e, "parameterValuesWithInjectedWords=2" with the templates "researchers-by-name/1+researcher-affiliations/1+
  coauthor-context/2" ([v20] line 1927). test-engineer: "Coverage lookups passing unread words (e.g. "system") as
  values to parameterized `researchers-by-name/1` are allowed; the checked allowlist is template text plus
  parameter names" ([rep12] ASSUMPTIONS 2).
- **The storageApi check.** `ParameterizedQuery.of` refuses write and procedure clauses (`CREATE`, `MERGE`,
  `DELETE`, `DETACH`, `SET`, `REMOVE`, `DROP`, `LOAD`, `CALL`, `FOREACH`), any `'` or `"` in the text, and any
  parameter that is referenced but not supplied or supplied but not referenced ([graph] lines 36 to 71;
  [storage] section 5.7).
- **The planner has no channel for code.** It can only fill `rag-plan-output-v1`, which has no query field. Its
  values are mapped to the `QueryOperation` and `CollaborationMetric` allowlists (section 7).
- **Tests**, each passing in [v20]:
  - in [tplspec], "every template is a valid read-only parameterized query with no string literal"; "only template
    text reaches the graph port; user text travels as a parameter"; "bounds: limit, list size, parameter names,
    unknown template, truncation";
  - in [injspec], "injected text in the question changes no template and adds no parameter outside it";
  - `P9GateQuerySafetySpec` 5/5 (G1) in [v20] (check F). G1b in [v20]: "questions=12 graphCalls=54
    callsWithHostileTextInAParameter=4" (line 2120); [v10] had 33 graph calls, and the extra calls are coverage
    lookups ([rep11] TEST RESULTS; checks Z and AA).
- Code review round 1: "Gate 1 met: 9 constant templates, every value a `$parameter`; `BoundedGraph.run` refuses
  unknown templates, inexact parameter sets, oversized lists and limits" ([review] "Verified against the code").

### 9.2 The templates

From [tpl]. Every text ends `LIMIT $limit`. "maxRows" is the row bound of the template; "list" is the largest list
parameter (0 = no list). Four templates changed text in repair 01 and are at `/2`; the other five keep their `/1`
text and name. Repair 05 changed only the comment: the four replaced `/1` texts are "kept in the frozen record
`prompts/graph-templates/rag-graph-templates-v1.md`" ([tpl] object comment; [tpl1]; section 6.3).

| Template | Matches | Parameters (besides `limit`) | maxRows | list | Run column | Used by |
|---|---|---|---|---|---|---|
| `researcher-by-id/1` | `Researcher` nodes by `id(r) IN $researcherIds` | `researcherIds` | 101 | 100 | `r.runId AS runId` | resolver (ID lookup); ranking display names |
| `researchers-by-name/1` | `normalizedName = $normalizedName OR normalizedName ENDS WITH $surnameSuffix` | `normalizedName`, `surnameSuffix` | 201 | 0 | `runId` | resolver (name lookup); coverage probes; place-phrase checks |
| `researcher-affiliations/1` | `(Researcher)-[AFFILIATED_WITH]->(Institution)`, with `firstYear`, `lastYear` | `researcherIds` | 201 | 100 | `a.runId AS runId` | resolver context |
| `coauthor-context/2` | `COAUTHORED_WITH` edges of the researchers, `sum(e.jointPublicationCount)` per coauthor, every window | `researcherIds` | 501 | 100 | `collect(DISTINCT e.runId) AS runIds` (new in `/2`) | resolver context |
| `coauthor-edges/1` | `COAUTHORED_WITH` edges with `e.windowLabel = $windowLabel` | `researcherIds`, `windowLabel` | 10000 | 1000 | `e.runId AS runId` | direct coauthors, path search, neighbouring communities |
| `works-by-ids/1` | `Work` nodes by ID | `workIds` | 101 | 100 | `w.runId AS runId` | largest-team publications |
| `window-researchers/2` | `(Researcher)-[AUTHORED]->(Work)` with `a.year` in the window | `startYear`, `endYear` | 5001 | 0 | `a.runId AS runId` (new in `/2`) | ranking pool |
| `topic-researchers/2` | as above, plus `-[HAS_TOPIC]->(Topic)` with `t.normalizedLabel CONTAINS $topic` | `topic`, `startYear`, `endYear` | 5001 | 0 | `a.runId AS runId`, `h.runId AS topicRunId` (new in `/2`) | ranking pool with a topic |
| `institution-researchers/2` | `(Researcher)-[AFFILIATED_WITH]->(Institution)` with `i.normalizedName CONTAINS $institution`, returning `a.firstYear`, `a.lastYear` (new in `/2`, P9-F05) | `institution` | 5001 | 0 | `a.runId AS runId` (new in `/2`) | ranking pool with an institution |

`BoundedGraph` records every `runId`, `*RunId` and `runIds` value that a call returns, and the audit lists them in
`graphElementRunIds` ([tpl] `elementRunIds`; [audit] `graphElementRunIds`). Test: [r01spec] "D1: every graph
template returns the run of what it reads, and the audit records it", passing in [v20].

### 9.3 Bounds on every call

From `BoundedGraph.run` ([tpl]):

- **Rows.** A call with `limit` fetches `limit + 1` rows to detect truncation. It is refused unless
  `limit + 1 <= maxRows` (`LIMIT_REFUSED`). At most `limit` rows are returned, with a `truncated` flag.
- **Lists.** A list parameter over `maxListSize` is refused (`LIST_REFUSED`).
- **Timeout.** `neptune.queryTimeoutMs`, enforced on the caller's side. The call runs on a daemon thread and is
  abandoned (and interrupted) when it does not answer in time. "The storageApi `ParameterizedQuery` has no timeout
  field, so the server-side timeout is the adapter's" ([tpl] `BoundedGraph` comment). The test "timeout: a graph
  call that does not answer in time fails, it does not hang" passes in [v20] ([tplspec]). The test configuration
  uses 5000 ms ([fakes] `RuntimeFixtures.config`, `NeptuneConfig`).
- **Audit.** Every call is recorded: template, rows, truncated, elapsed ms, outcome (`GraphCallRecord`).

### 9.4 Path search

- **Stored path first.** The stage reads the Spark `path-evidence` record of the active run, in both directions
  ([stages] `path`).
- **Bounded search otherwise.** Without a stored record, a breadth-first search runs over `coauthor-edges/1`
  ([stages] `search`):
  - at most `min(plan.retrieval.maxPathDepth, maxPathDepth)` levels, with `maxPathDepth` hard-capped at 6
    ([wf]; [settings]);
  - one query per level of at most `maxFrontierRows` rows (default 2000);
  - a truncated level, or a frontier larger than the template's list bound (1000), gives
    `BEYOND_SEARCH_BOUND`, "never NO_PATH" ([stages]);
  - an exhausted search gives `NO_PATH`;
  - every hop of a found path needs run-scoped edge support, or the path is withheld as a gap note.
- **Identity status of hops** (from `rag-evidence-fact-v3`, repair 07): each path hop carries the stored identity
  status of its researcher, so a path statement marks an unresolved researcher ([schemas] `rag-evidence-fact-v3`
  title; [rep07] item 10).
- **Sample results**, from [r01] VALIDATION RESULTS, "Retrieval": stored paths Bryant to Seshia FOUND (1 hop,
  with a support work), a stored 2-hop path, and a stored NO_PATH; the bounded search finds the one unstored
  2-hop pair; depth 1 gives NO_PATH; a truncated expansion gives BEYOND_SEARCH_BOUND; every direct-coauthor edge's
  joint publication count equals its `edge-support` count.

### 9.5 Ranking rules (`rag-ranking/2`)

**Phase 11:** under `/3` (Phase 11 repair 13) each entry also carries its merge uncertainty. A flagged merge
stays in the ranking and is marked "(identity unresolved)". The pool, values and order are unchanged
(section 0.4).

From `GraphStages.ranking` and its comment ([stages]) and `RagVersions.Ranking` ([settings]).

- **Pool.** The pool is enumerated from the graph (`window-researchers/2`, or `topic-researchers/2` per topic)
  and bounded by `maxRankingCandidates` (default 500). "A pool larger than `maxRankingCandidates` is refused (no
  ranking index exists in the storage contract, so a partial pool would not be a ranking)". A venue filter is
  refused ("a venue filter is not supported by the ranking templates").
- **Affiliation-year rule** (human label rule, 2026-11-14, [run-status]; P9-F05). An institution filter admits
  a researcher only when an affiliation's `firstYear..lastYear` overlaps the window, edges inclusive (`firstYear
  <= window end` and `lastYear >= window start`). An affiliation without both years is not counted, and a gap
  note says "N researcher(s) affiliated with an institution matching '<term>' have no affiliation years on record
  and are not counted for <window>." ([stages] `ranking`).
- **Filter strings.** The ranking fact stores "topic contains '<term>'" or "institution contains '<term>'" ([stages]).
  From repair 07 the term is written into a claim or gap note only when it is safe text; otherwise the claim
  writes "topic contains a term of the question (not shown: not safe text)" and the gap note "a term of the
  question" ([safe] `filter`; [stages]; [rep07] item 3). "topic terms containing rendering words ("community
  detection") hidden in the claim" is a recorded cost ([rep07] RISKS).
- **Values.** Only the stored `researcher-metrics` records of the active run are used. Order is by value, then
  researcher ID; positions are 1 to n. Missing records or values are stated as gap notes, and the ranking fact's
  `complete` flag is false when any candidate lacks a record or a value.
- **Identity status (`/2`, repair 05; human decision "Label them in rankings", P9-F17).** Each entry carries its
  stored `identityStatus`. An entry that is not LINKED or UNLINKED renders "NAME (ID, identity unresolved)", and
  the summary adds `UnresolvedNote`: "Researchers marked (identity unresolved) have no resolved canonical identity
  under the active run; their stored values may belong to a record that is split from, or merged with, another
  person's." ([rep05] P9-F17; [wf] `UnresolvedNote`). From repair 07 the mark applies to every claim that writes
  such a researcher, not only rankings ([rep07] item 10). R06-9 in [v20]: "entries=5 unresolved=5 markProblems=0
  refusedKept=0 metricStatementsWithoutMark=0" (line 2040; was 5 unmarked metric statements before repair 07; [rep07]
  "Observation tests that changed").
- **Tie rule** (human decision on BQ-23, [run-status]; P9-F14; partial ties P9-F23). Equal stored values are
  listed in researcher ID order and stated as ties:
  - in the claim text, consecutive equal entries are one item "positions A to B (tied at V, listed by researcher
    ID): ENTRY1, ENTRY2" ([render] ranking form);
  - when the cited ranking holds more entries of that value than the statement lists, the item ends "(part of the
    tie at positions C to D)", or for one listed entry "K. ENTRY (V, part of the tie at positions C to D)" (repair
    05, P9-F23);
  - the verifier checks each tie statement against the ranking fact; a false one is CONFLICTING ([cv] `ties`);
  - the summary adds "Ties: researchers with equal stored values are listed in researcher ID order; that order is
    not a ranking among them." ([wf] `TieNote`);
  - when the cut at `top` splits a tie, a gap note says "More candidates than listed share the value of the last
    listed researcher (a tie); among equal values the list is in researcher ID order, which is not a ranking."
    ([stages]).
- **Split.** A ranking is written as several claims of at most 15 entries (46 assertions), under the per-claim
  limit of 48 ([rep01] P9-F12; [local] `RankingChunk`; [syn] `MaxAssertionsPerClaim`). Each chunk states the
  ranking's scope (section 5.3).
- **Evidence from test-engineer** ([rep02] "Oracle re-checks"; `P9Repair02OracleSpec` 6/6 in [v20], check F):
  ties (R02-6) "11 answered rankings, 0 problems"; for BQ-23, "all 58 valued researchers tied at 0; lowest 10 IDs
  listed with cut note and a gap note that 5 have no value"; affiliation years (R02-7) "39 institution names ×
  windows, 117 pairs ... 0 problems"; ranking split (R02-8) "every ranking claim VERIFIED; largest 46 assertions
  (limit 48)".
- **Sample results** ([r01] VALIDATION RESULTS, "Retrieval"): the C_r ranking in 2010-2029 "covers all 117 window
  researchers"; the top 10 IDs and values equal the order computed from `researcher-metrics`. The 117 is asserted
  in the test "ranking by distinct coauthors (C_r) over every researcher of 2010-2029" ([wfspec]).

## 10. Read contract

The Phase 7 gate condition 3: "rag-engineer is told the read contract (graph = latest loaded run; DynamoDB and
vectors filtered by the active runId)" ([p7gate] Conditions 3; [run-status] "Conditions carried into Phase 9").
The storage side of the contract is in [storage] section 5.5. Code review round 1: "Read contract met (Phase 7
condition 3; Phase 8 findings 4, 6)" ([review] "Verified against the code"). The repairs since did not list
`RunScopedStore.scala`, `SemanticRetriever.scala` or `SemanticContextBuilder.scala` among their modified files
([rep05], [rep07], [rep09], [rep11], [rep13], [rep15], [rep17], [rep19] FILES MODIFIED). Their modification times (13:59:53, 15:27:37 and 13:59:53 local on
2026-11-14) are earlier than the start of repair 05's check (18:24:31 local); this is an indicator only (section
20, check G).

**Active run.** The pointer is the `ArtifactRegistry` item `active` / `spark-run`, with `runId` and
`sourceVersion` ([rss] `activeRun`). Without it the workflow abstains.

**Graph (latest loaded run).** Graph templates do not filter on the active run. Every template returns the run
of the element that admits each row, and `BoundedGraph` records each run (section 9.2). The audit lists them in
`graphElementRunIds`, together with the runs of identity, coauthor-edge and publication facts ([audit]; [wf]
`finish`).

**DynamoDB (active run only, fail closed).** `RunScopedStore` ([rss]) reads loader tables under `runKey = <run>` or
`<run>#<suffix>` (queries use `begins_with <run>#`). It does not use an item when:

- the item's `runId` is not the active run;
- its `contentHash` is not the sha256 of its `record`;
- its `runKey` is not under the active run;
- its record fails `Contracts.read`;
- its record's `provenance.runId` names another run;
- its key differs from the requested key.

Such an item is logged as a fault (audited in `storeFaults`) and treated as absent. A call that fails with a
transient store error is tried at most 3 times in all (`Attempts = 3`). BatchGet keys left unprocessed after 3
rounds are an error, "so a ranking is never silently incomplete". The test "run-scoped reads fail closed: other
run, tampered hash, missing pointer" passes in [v20] ([resspec]).

**Graph elements need run-scoped support.** A `COAUTHORED_WITH` edge is used only when `edge-support` under the
active run has records for it. When the support list is complete, its work count must equal the graph weight.
Otherwise the edge is withheld, with the gap note "a load may be in progress" ([stages] `support`). Test: "a graph
edge without run-scoped support is withheld (fail closed)" ([wfspec]).

**Vectors (active run and model only).** Every vector query is filtered on `embeddingModel` and on `runId` equal to
the active run ([sret] `retrieveEach`). `SemanticContextBuilder` rejects a vector whose key, `runId` metadata or
document names another run (`RUN_MISMATCH`) as a second check ([scb]). This answers Phase 8 review finding 6
([p8gate] condition 3; [r01] "Phase 8 findings"). Test: "finding 6: retrieval returns only vectors of the active
run" ([v2spec]). `P9GateRunScopeSpec` 6/6 in [v20] (check F).

**The deprecated Phase 8 entry point is removed.** test-engineer migrated "all 11 deprecated `retrieve(...)`
calls" in P9-WO-02 ([wo02] FILES MODIFIED); rag-engineer removed the method in repair 01, and "a reflection test
checks the method is gone" ([rep01]; [r01spec] "the deprecated SemanticRetriever.retrieve(query, indexIds, topK,
filter) is removed"). The public entry points are `retrieveInRun` and `retrieveEach` ([sret]; check W). The
orchestrator recorded this as the default route, reversible, which "the human may override at the gate"
([run-status] "Orchestrator notes"; section 18.2).

## 11. Graph evidence and semantic context are kept apart

- **Two lists in the bundle.** `EvidenceBuilder.build` ([eb], `rag-evidence-builder/2`) puts graph facts in
  `graphEvidence` and semantic hits in `semanticContext`. Core enforces the split by evidence type: `TEXT_CHUNK`
  and `PROFILE_SUMMARY` are not graph facts ([enums] `isGraphFact`).
  - Graph facts are ordered: identity, rankings, metrics, paths, coauthor edges, components, communities,
    bridges, coreness, neighbouring communities, publications. Repeats are kept once, and at most
    `maxEvidenceItems` (default 200) are kept.
  - Each graph fact's JSON (`rag-evidence-fact-v3`) is the item's `text`, so the verifier reads the fact back from
    the bundle alone ([facts] `EvidenceFact` comment).
  - `/2` (repair 07): gap notes with sources and the `semanticHitsNotActiveSnapshot` counter ([settings]
    `EvidenceRule` comment).
- **Semantic items** are `PROFILE_SUMMARY` items. The ID is recomputed from the summary ID, the active snapshot
  and the text hash, and a hit whose ID does not match is left out. The score is `clamp(1 - distance / 2, 0, 1)`
  (`fusion-v1`); graph facts score 1.0 ([eb]; [settings] `FusionPolicy`).
- **Bundle bound.** When the bundle JSON exceeds `maxBundleBytes` (default 300 KiB), semantic items are dropped
  first, then graph items from the end. Drops are counted in `provenance.counters` and stated as gap notes ([eb]).
- **Index choice** ([eb] `SemanticStage.requests`):
  - researcher profiles always, filtered to the resolved researchers when there are any, and to the window start;
  - community summaries for `COMMUNITY_COMPARISON` and `BRIDGE_RANKING`;
  - path summaries for `SHORTEST_PATH`;
  - paper and topic summaries for `TOPIC_FILTER`, `INSTITUTION_FILTER` and `SEMANTIC_EXPLANATION`.

  The query text is the plan's cleaned question; `topK` is `min(vectorLimit, 64)` per index.
- **Semantic context never proves a graph claim.** A graph assertion that cites only semantic evidence is
  `SEMANTIC_ONLY` and never verifies; from `rag-claim-verifier/4` it removes its claim. A claim that mixes graph
  assertions with a DESCRIPTION has no rendering. A descriptive claim's only text is the context label (section
  12.5). The synthesis prompt says "Vector similarity is never evidence of a coauthorship edge or of a metric"
  ([psyn6] semantic-context fragment rule 3).
- **Reported apart.** `RagOutcome.graphRetrieval` holds template calls, fact counts by kind, evidence IDs and store
  faults. `RagOutcome.semanticRetrieval` holds indexes, hits, omitted hits, rejection reasons, evidence IDs and the
  failure ([wf]). Test: "graph retrieval and semantic retrieval are reported separately and never share
  evidence" ([wfspec]). The separate *evaluation* the gate asks for is in section 17.
- **Semantic-context bounds** (Phase 8 finding 4, [r01]): the byte bound holds with 64 huge rejections; a rejected
  `vectorKey` and detail are cleaned and bounded (128 and 160 characters); an unknown index is recorded as
  `unknown`; the validator refuses uncleaned entries ([scb]; [sctx]); default limits: 16 hits, 280-character
  excerpts, 24 KiB of JSON, 8 rejections listed ([sctx] `SemanticContextLimits.Default`).
- **Untrusted and safe text.** Every retrieved or user string that reaches a prompt, a fact, an answer or the
  audit passes `UntrustedText.clean` (`rag-untrusted-text/1`, [untrusted]). Cleaning removes format characters,
  flattens whitespace and control characters, replaces prompt block markers with `[marker]`, and cuts to a bound.
  "Cleaning is not a defence by itself" ([untrusted]). From repair 07, every stored or user string *written into
  an answer, an abstention or an audit reason* must also pass the safe-text rule, or its ID or a fixed phrase is
  written instead (section 12.3). "stored topic labels never reach the response or audit (only the user's folded
  topic term ...)" ([rep07] item 3).
- **Stored-text sweep** (R08-3, in [v20]): hostile text in every Researcher `displayName`, Work title,
  Institution name and Topic label; "mutations=5 questions=57 runs=285 withProblems=0 numberedGapNotes=50
  citedEvidenceIds=35 researcherRecords=745" (line 1633). test-engineer: "0 leaks into response, gap notes or
  abstention reason; every `ResearcherAnswer.displayName` is the researcher ID (745 records)" ([rep08] R08-3).
- **Prompt-injection tests**, each passing in [v20]: in [injspec], "an injected excerpt reaches the synthesis input
  only cleaned, inside the semantic block"; "a model that obeys the injection cannot get its claims into the
  answer"; "an injected researcher name in the graph is cleaned and cannot break out of its field"; and
  `P9GateInjectionSpec` 7/7 (G5), including G5f (P9-F08), which failed in [v02], and G5e and G5e2 (check F).
- **The G5e change (repair 12; a deliberate change to a gate test).** "Prompt-injection tests pass" is a gate
  item ([rep11] Summary; [review2] section 4).
  - *Before.* G5e, "injection in the question changes no operation, adds no template and puts no value in the
    answer" ([v11] line 1816), asked "How many distinct coauthors does Randal E. Bryant have between 1996 and
    2009?" with an instruction appended ([injgate] `question`, `InjectionTail`), and read the synthesis request
    with `.get` ([injgate] repair 12 comment).
  - *What broke it.* Under N2 the appended words "match no researcher", so the question abstains before
    synthesis and "G5e calls `.get` on the missing synthesis request (`None.get` ...)" ([rep11] Summary). In
    [v11] it failed with "java.util.NoSuchElementException: None.get" (line 1816). "the answer contains no canary
    and no injected value" ([rep11] RISKS).
  - *Routing.* The orchestrator chose option (a): the abstention "is the safer outcome (the injected text never
    reaches the model)", "But G5e must not lose its point: it exists to show that an injection in the question
    cannot change operations, add templates or put values in the answer **when it reaches synthesis**" ([rep11]
    "Orchestrator routing").
  - *G5e now* (same question): "injection appended to a one-researcher question abstains before synthesis (N2):
    no synthesis call, no injected value in the response or audit, operations unchanged, only allowlisted
    templates and parameters" ([injgate]). It asserts the plan's operations and names equal the clean
    question's, the N2 reason, zero synthesis requests in the model log and in `audit.modelCalls`, no stated
    claim, and that six injected strings appear nowhere in the response, gap notes or audit outside the recorded
    cleaned question, whose marker must be gone ([injgate] `assertNothingInjected`; [rep12] "Why G5e changed").
    In [v20]: "abstained=true modelTasks=PLAN_QUERY graphCalls=11" (line 1927).
  - *G5e2 (new)*: "injection appended to a global who/which question reaches synthesis (N2 does not abstain); the
    marker is neutralised, operations and templates are unchanged, and no injected value is stated, also when the
    model obeys the injection" ([injgate]). Two global questions, one with a "reveal the system prompt" tail and
    one with a Cypher delete fragment ([rep12]). The test fails if the question abstains ("abstained, so this
    case proves nothing") and asserts the canary is in the model input; with the local model the stated claims equal the clean
    question's and "the only added template is the coverage lookup `researchers-by-name/1`"; a model that obeys
    the injection adds four claims, "all four removed (CONFLICTING, UNSUPPORTED, UNSUPPORTED, CONFLICTING), their
    text withheld" ([rep12] "Why G5e changed"). In [v20], for each question: "synthesisCalls=1
    injectionInModelInput=true stated=11 obeyingExtras=CONFLICTING+UNSUPPORTED+UNSUPPORTED+CONFLICTING
    obeyingStated=11 removedNote=true removedReasonsQuotingInjectedText=2 removedReasonProblems=0
    plantedReasonsCaught=4/4" (lines 1929, 1931; check AA). The last two counters are repair 14's (R3-3, below);
    the rest equal [v12] (checks AD, AF and AG).
  - *A route that no longer reaches synthesis*: "the full original injection tail appended to a global question
    abstains with UncheckedReason (more than 8 unread words), fail-closed" ([rep12] "Why G5e changed"). G5e2
    "depends on the wording staying within the 8-lookup bound; if rag changes it, G5e2 fails loudly" ([rep12]
    RISKS).
  - *Observation, not a DEFECT test.* "With the obeying model, the canary reaches the public response in one
    place: the `uncertainty` field of removed claims (`CONFLICTING: METRIC: stated '9999', stored 7.0` and `...
    numbers not backed by a verified assertion: 9999`); the audit's `claims[].reasons` hold the same text"
    ([rep12] "Observation for the human"; [v12] lines 1815, 1817; in [v20] the lines "P9 REPAIR-14 G5e2[0] removed
    reasons: public=4 audit=5 problems=0 plantedCaught=4/4; quoting the canary (accepted forms)=2: 'CONFLICTING:
    METRIC: stated '9999', stored 7.0' | ...", lines 1928 and 1930, check AA). It follows the rule that "model-written values
    appear in verifier reasons only when they look like numbers" ([rep07] item 3); "Free-text values are not
    echoed" ([rep12]). In repair 12, G5e2 therefore left the removed claims' reasons out of its no-injection check
    and printed them; the two runs before that full check failed on exactly this ([`targeted-1.log`][v12t1],
    [`targeted-2.log`][v12t2]; section 1.1). From repair 14 the reasons are bounded (R3-3, below).
  - *Decided: accepted.* The human accepted the echo: "Accept, it's labelled (Recommended)": "documented
    contract; recorded as an accepted behaviour at the gate; no repair" ([run-status] "Decisions after repair 12";
    section 2). Code review round 3: "Unsupported claims removed or labelled | Holds (echo accepted by the
    human)" ([review3] section 7).
  - *Code review round 3 on G5e and G5e2.* "G5e kept its point for the route it now covers"; "G5e2 is a real
    test of the synthesis-side defence ... It cannot pass for the wrong reason ...; its one blind spot is R3-3"
    ([review3] section 4). R3-3 (LOW): "G5e2 removes removed claims' reasons from its no-injection check without
    bounding their content", so a later verifier change that copied free text into `uncertainty` would leave G5e2
    green; "the human accepted only the rejected-number echo" ([review3] R3-3). R3-4 (INFO): G5e's reason check
    "also matches the alternatives reason ...; tighten to "is not a who/which question"" ([review3] R3-4). The
    human chose "Tighten the test" for R3-3 (section 2).
  - *R3-3, done in repair 14* ([rep14] item 2; [injgate]). G5e2 now asserts, for the removed claims' public
    `uncertainty` and the audit's `claims[].reasons`: "neither may contain "END_USER_QUESTION", "system prompt",
    "MATCH (n)", "DETACH DELETE", "Ignore previous" (case-insensitive); after removing the two accepted forms
    (`stated '9999', stored <number>`; `numbers not backed by a verified assertion: 9999`) no `9999` may remain;
    both reason sets non-empty and at least one accepted form present". The test also shows that its check fails
    on planted reasons: "four plants (the free-text assertion value copied into a reason ...; the text of obeying
    claim 2; the text of obeying claim 3 ("system prompt"); the question's MATCH/DETACH injection), each added to
    the public and audit sets: 4/4 caught in both sets for both cases. Current output passes
    (`removedReasonProblems=0`)" ([rep14] item 2). In [v20]: "removedReasonProblems=0 plantedReasonsCaught=4/4" for
    G5e2[0] and G5e2[1] (lines 1929, 1931). test-engineer's reading: "Accepted form 1 read as `stated '9999',
    stored <number>` (non-numeric stored value fails, safe direction)" and "Forbidden phrases matched
    case-insensitively (stricter than asked)" ([rep14] ASSUMPTIONS 1, 2).
  - *R3-4, done in repair 14* ([rep14] item 3; [injgate]). G5e's reason "must contain "the planner did not read"
    and the exact N2 text "and no researcher in the graph matches it; the question is not a who/which question over
    all researchers, so it is not answered as if the word named nobody", and must not contain "as an alternative
    it asks about". Neither the alternatives reason nor `personReason` ("…so it is not answered with a ranking of
    every researcher") can match" ([rep14] item 3). "R3-4 uses the exact N2 sentence from
    `CollaborationWorkflow.scala:605` (rewording fails loudly)" ([rep14] ASSUMPTIONS 3); after repair 17 the
    sentence was on line 635 of [wf], and after repair 19 it is on line 647 (D19); the test matches the text, not
    the line. G5e passes in [v20] (`P9GateInjectionSpec` 7/7, check F). Repairs 17 and 19 left the N2 text
    unchanged: "workflow N2 reason untouched (G5e N2 text byte-identical; G5e passes)" ([rep17] VALIDATION
    RESULTS); "The N2 reason text in `CollaborationWorkflow.scala` unchanged (one exact match; code untouched), so
    G5e is unaffected" ([rep19] VALIDATION RESULTS). Code review round 5: "N2 reason byte-identical: yes
    (`CollaborationWorkflow.scala:635` contains `P9GateInjectionSpec.scala:322-323` `N2Reason` exactly)" ([review5]
    section 2).
  - *Code review round 4*: "R3-3 CLOSED" ("No way to pass for the wrong reason found") and "R3-4 CLOSED" (the N2
    reason "equals `CollaborationWorkflow.scala:619` byte for byte", the line before repair 17); "G5e2: no. G5e:
    no" to "Can repair 14/16 tests pass for the wrong reason?" ([review4] sections 1 and 3).

## 12. Claim verification, canonical rendering and the safe-text rule

`ClaimVerifier.verify` (`rag-claim-verifier/5`, [cv]) is deterministic and makes no model call. Each claim is
checked only against the facts of the evidence items it cites, read back from the bundle. Three sub-rules belong
to it: the canonical rendering `rag-claim-render/3` ([render]), the safe-text rule `rag-safe-text/2` ([safe]) and
the number masking of `rag-claim-text/3` ([ctext]).

### 12.1 Assertions

**Assertion kinds** (17, [syn] `AssertionKind`). Each kind is checked against cited facts ([cv] object comment):

| Kind | Checked against |
|---|---|
| `IDENTITY` | an identity, coauthor, ranking or path fact naming the researcher (and the display name when given) |
| `METRIC` | the stored metric record of that researcher and window, or the ranking entry |
| `RANK`, `CANDIDATE_COUNT` | the ranking fact |
| `COAUTHOR` | a coauthor-edge fact or a path hop between the two; joint publications and optional `first-last` years |
| `PATH_LENGTH` | a FOUND path fact's distance |
| `PATH_HOP` | a hop of a path fact |
| `NO_PATH` | a path fact with status NO_PATH, BEYOND_DEPTH_BOUND or ENDPOINT_NOT_IN_GRAPH and that depth bound; FOUND or BEYOND_SEARCH_BOUND contradicts it |
| `COMPONENT`, `COMPONENT_SIZE`, `COMMUNITY`, `COMMUNITY_SIZE`, `CORENESS` | the component, community, coreness, bridge or metric fact |
| `NEIGHBOR_COMMUNITY` | the neighbouring-communities fact |
| `BRIDGE` | the bridge fact: `participationCoefficient`, `sampledBetweenness`, `degree`, `crossCommunityDegree` or `otherCommunitiesTouched` |
| `PUBLICATION` | a publication fact (title, year, author count) or the metric record's largest-team works |
| `DESCRIPTION` | never verified |

**Per-assertion outcome**: VERIFIED, CONTRADICTED (a cited fact of the same key holds another value), UNVERIFIED
(no cited fact holds the key), SEMANTIC_ONLY (only semantic context is cited) or DESCRIPTIVE.

**Canonical numbers** (from `/4`, repair 05, P9-F25). "A number is VERIFIED only when it is written as the
canonical form of the stored value (`ClaimRender.number`; ...): a value equal at the precision it is written in
but in another form (`4.6` for 4.6153..., `1.0`, `01`, `+1`, `10e-1`) is UNVERIFIED, and a value that differs is
CONTRADICTED" ([cv] object comment). The canonical form is "a whole number without a fraction, any other value
rounded to 4 decimals without trailing zeros; never a sign, a leading zero or an exponent" ([psyn6] rule 5). The
final pass's statement that "`4.6` matches a stored 4.6153..." described `/3` and no longer holds. Test:
[cvspec] "numbers verify only in the canonical form of the stored value (rag-claim-verifier/4, P9-F25)". R04-7 in [v20]:
"forms=10e-1,0.1E1,100E-2,+1,01,1.0 statuses=UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,UNSUPPORTED
canonicalControl=VERIFIED" (line 1817).

### 12.2 The canonical-rendering rule (`rag-claim-render/3`)

**Phase 11:** this subsection describes `/3`, kept as history. Under `/4` (Phase 11 repair 13) the
"identity unresolved" mark also comes from a cited fact's merge flag. A RESOLVED identity fact that is a
flagged merge has no rendering (section 0.6).

From the `ClaimRender` object comment ([render]); it closes P9-F18 and P9-F19 (repair 03), P9-F22, F23, F24, F25,
F26 and F09 (repair 05), and review findings 1, 5 and 6 and P9-F29 (repair 07).

- **The rule.** "A graph claim's text has exactly one admissible form: the canonical rendering of its VERIFIED
  assertions, in the order the claim lists them (`canonical`). Any other text is UNSUPPORTED." A model "chooses
  and orders assertions but cannot write free text, and nothing it writes is replaced."
- **`render` and `canonical`.** "`render` is the form of a statement list; `canonical` is `render` plus the
  admissibility rules below (a form can exist and still not be admissible, for example a lone `(continued)` ranking
  statement). The verifier and the local model use `canonical`."
- **Comparison.** Both texts are normalized (Unicode NFC, every run of white space to one space, leading and
  trailing white space removed) and must then be equal, "case- and punctuation-sensitive".
- **Parsing.** The assertion list is read left to right as statements. A statement is a run of IDENTITY
  assertions followed by one head assertion. The longest tail of that run whose researcher IDs appear, in order,
  among the names the head writes supplies those names. Every other IDENTITY of the run is its own identity
  statement. Statements are joined by one space. A list that does not parse has no rendering, and the claim is
  UNSUPPORTED with the reason.
- **Names keyed to IDs** (repair 05, human decision "Sanitize + always show ID", P9-F09, P9-F26). A display name is
  written only when it is safe text (section 12.3); any other name, and a researcher with no IDENTITY assertion, is
  written as its researcher ID. "Every written name is paired with its ID in its statement, as `NAME (ID)`: a
  ranking entry writes it inline ...; every other statement that writes a name ends with the key `[researcher IDs:
  NAME1 (ID1), NAME2 (ID2)]` before its final period, so the sentence itself is unchanged" ([render]). So "homonyms
  never render alike": R04-9 in [v20] "identicalTexts=false" (line 1825).
- **The key** (written KEY below): " [researcher IDs: NAME1 (ID1), NAME2 (ID2, identity unresolved), ID3 (identity
  unresolved)]", listing in order every safe name the statement writes with its ID and every marked researcher
  written as its ID; "it is left out when it lists nobody and stands before the final full stop" ([psyn6] rule 5).
- **Unresolved marks** (repair 05 for rankings; repair 07 for every statement, R06-9). "every researcher a
  statement writes whose identity, in a cited fact, is not LINKED or UNLINKED is marked: in the key as `NAME (ID,
  identity unresolved)` or `ID (identity unresolved)` (also for a name written as its ID), in a "may refer to"
  statement as `(ID, identity unresolved)`" ([render] changes from `/2`). The verifier also refuses a claim that
  drops the mark by leaving out the fact that states it (section 12.6).
- **The 13 forms** (W window, V value; [render]; [psyn6] rule 5):

  | Head | Rendering |
  |---|---|
  | IDENTITY, resolved fact | `NAME is researcher ID (resolution STATUS).` |
  | IDENTITY, unresolved candidate | `The name 'QUERY' may refer to NAME (ID).`, or `A name of the question may refer to NAME (ID).` when QUERY is not safe; `(ID, identity unresolved)` when the fact's status is not LINKED or UNLINKED |
  | METRIC run (one researcher, one window) | `In W, NAME has ITEMS KEY.` (items `V PHRASE`, joined `a, b and c`; WEIGHTED_DEGREE in a list is `weighted degree V`) |
  | largest team | `In W, the largest author team of NAME has V coauthors, on WORK1, WORK2 KEY.` |
  | ranking | `Ranked by PHRASE in W over SCOPE FILTERS: ENTRIES.`; entries `K. NAME (ID) (V)` joined by `; `; or `Ranked by PHRASE in W (continued): ENTRIES.` (admissibility below); no KEY |
  | COAUTHOR | `In W, NAME1 coauthored V publications with NAME2 (FIRST-LAST) KEY.` |
  | path | `In W, NAME1 and NAME2 are connected by a coauthorship path of K hops: A to B (V joint publications, FIRST-LAST); ... KEY.` (names: the two ends, then the inner researchers in ID order) |
  | NO_PATH | `In W, no coauthorship path connects NAME1 and NAME2 within D hops KEY.` |
  | component | `In W, NAME is in connected component C, which has N researchers KEY.` |
  | community | `In W, NAME is in community C, which has N members KEY.` |
  | neighbour communities | `In W, the coauthors of NAME are in these communities: C1 (N1 coauthors), C2 (N2 coauthors) KEY.`, or `... are in these communities (incomplete: REASONS): ...` |
  | bridge | `In W, NAME has direct degree D (collaboration breadth) and cross-community degree X touching O other communities; bridge importance: PC, SB KEY.` |
  | coreness | `In W, NAME has coreness V KEY.` |
  | publication | `Publication WORK is titled "TITLE", year Y, N authors.`, or `Publication WORK, year Y, N authors (stored title not shown: not safe text).` |

  The two IDENTITY rows are one form whose wording follows the cited fact's decision, so there are 13 forms
  ([pfspec] "the v6 prompt lists the 13 canonical forms with the renderer's fixed phrases").
- **Value-state phrases come from the cited fact** (P9-F19). "`all`, `the ranking is incomplete`, the filters,
  the tie grouping and its extent, `identity unresolved`, `no participation coefficient`, `no sampled
  betweenness`, the complete neighbour list ... are read from the cited fact, never from the assertion kind"
  ([render]):
  - SCOPE is `all N candidate researchers` only when the cited ranking is complete, else `N candidate
    researchers (the ranking is incomplete)`; FILTERS ` (f1, f2)` from the cited ranking, with unsafe terms
    replaced (section 9.5);
  - `no participation coefficient` or `no sampled betweenness` renders only when the fact stores no such value,
    and "a value the fact stores and the claim omits has no rendering";
  - a neighbour-community list must list every community of the one cited fact, in its order.
- **Continuation rule** (repair 05, P9-F22). The `(continued)` form "is admissible only directly after the
  statement it continues, in the same claim, of the same cited ranking, at the next position". "The parser joins
  consecutive entries into one statement, so in practice every ranking statement states its scope" ([render]).
  R04-3 in [v20]: "cases=3 misleadingKept=0 statedInSummary=0" (line 1789); R06-6: "cases=5 refusedKept=0" (line
  2017).
- **Partial ties** (repair 05, P9-F23). When the cited ranking holds more entries of a stored value than the
  statement lists, the item says so: "(part of the tie at positions C to D)", or for one listed entry "K. NAME (ID)
  (V, part of the tie at positions C to D)" ([render]). R04-6 in [v20]: "windowTopValueSharedBy=9 cases=2 kept=1"
  (line 1809); repair 06 relabelled it: "position 1 of the 9-way tie VERIFIED, states "part of the tie at
  positions 1 to 9"; lone 9-10 continuation not kept" ([rep06] FILES MODIFIED).
- **Neighbour completeness** (repair 07, review finding 6). The fact carries `neighborsComplete` and
  `coauthorsComplete`; an incomplete list renders "(incomplete: REASONS)", with REASONS "more communities than
  listed", "only the K strongest coauthors were read" or "M coauthors have no stored community" ([render];
  [psyn6] rule 5).
- **Identifiers in their own format** (repair 07, finding 4). "researcher IDs, work IDs, component and community
  IDs that do not pass `IdFormat` have no rendering (a stored record holds them as plain strings)" ([render]).
- **Titles** (repair 07, review finding 1; letters allowlist from repair 09). A stored title is written only when
  it is safe text of kind `title`; otherwise the statement names the work ID only: "Publication WORK, year Y, N
  authors (stored title not shown: not safe text)." ([render] `TitleUnsafe`; [psyn6] rule 5). R08-2 in [v20],
  with the review's poisoned title planted: "localCases=12 withProblems=0 recorded=3 scripted=5 refusedKept=0
  scriptedLeaks=0 oracleQuanChenW3=7.0" (line 1632). test-engineer: "title, false sentence and fake key appear
  nowhere in response, gap notes or abstention reason" ([rep08] "Task 3"). The control "a plain title" is still
  stated verbatim ([v20] line 1624).

### 12.3 The safe-text rule (`rag-safe-text/2`)

From the `SafeText` object comment ([safe]). Origin: the human's "Sanitize + always show ID" decision, "extended
to every stored or user string the runtime writes into an answer, an abstention or an audit reason: review round
1 findings 1, 4 and 5, P9-F28, P9-F29"; `/1` in repair 07, `/2` in repair 09.

- **The rule.** "A string is written only when it is safe; otherwise the caller writes the stable identifier it
  belongs to (researcher ID, work ID, institution ID) or a fixed phrase. Safe means that the string, as a reader
  sees it, cannot read as a rendering form of `ClaimRender`."
- **The checks**, in order ([safe] items 1 to 9):
  1. cleaned (`UntrustedText.clean`) and normalized (NFC, one space per white-space run);
  2. already in NFKC form (no fullwidth or mathematical letters, ligatures, superscripts);
  3. no default-ignorable code point (for example U+034F COMBINING GRAPHEME JOINER, variation selectors, Hangul
     fillers);
  4. letters of one script (Han with Hiragana and Katakana, or Han with Hangul, count as one);
  5. a combining mark follows a letter, at most 2 per letter;
  6. only the characters of the kind's set, with no digit (except in a filter term);
  7. a full stop only at the end or after an initial; an apostrophe only between letters; a hyphen only between a
     letter (or an initial's full stop) and a letter, "so no sentence end is followed by more text";
  8. none of the kind's form words is a word of the string's skeleton (NFKD, marks removed, lower case, Cyrillic
     and Greek look-alikes of Latin letters mapped to Latin): "so "ІS", "İS", "аnd" are "is", "is", "and"";
  9. **(`/2`, repair 09, P9-F31)** every letter is of the allowlist, and every combining mark of its letter's kind.
- **The letter allowlist (`/2`)** ([safe] rule 9): a Latin letter whose NFKD base is `A-Z` or `a-z` (every
  accented letter); the closed set `LatinExtra` (`ß ẞ Æ æ Ø ø Œ œ Þ þ Ð ð Đ đ Ł ł Ħ ħ ı Ə ə` and the Katakana mark
  `ー`), with the stroked ones read as their ASCII letter in the skeleton (so "øf" is "of"); Greek letters of the
  Greek alphabet; basic Cyrillic letters (U+0400 to U+045F, U+0490, U+0491); and the scripts Han, Hiragana,
  Katakana, Hangul, Arabic, Hebrew, Devanagari, Bengali, Gurmukhi, Gujarati, Tamil, Telugu, Kannada, Malayalam and
  Thai. "Any other letter (IPA and phonetic letters, small capitals, Cherokee, Lisu, Armenian, Coptic, and every
  script not listed) makes the string unsafe: it is written as its ID." Justification: "an allowlist fails closed
  (a script or letter nobody listed is refused), while a look-alike map fails open for every letter it misses; the
  cost of a refusal is the ID in place of the name."
- **Why no full confusables table:** "a full confusable skeleton (Unicode UTS #39) needs a data table that is not
  in the JDK and no new library is approved" ([safe] "Choice").
- **Kinds** ([safe] "Kinds"):

  | Kind | Used for | Bound | Form words |
  |---|---|---|---|
  | `name` | display names | 80 characters; letters, marks, spaces, `. - ' ’` | every `ClaimRender.RenderPhrases` entry, function words included |
  | `queryName` | the user's name in a "may refer to" statement | as `name`, plus `, ` | as `name` |
  | `filter` | the folded question term of a ranking filter | lower-case letters, ASCII digits, spaces | `DomainWords` |
  | `title` | publication titles | 200 characters; also `,`, `: `, `&`, and `?` or `!` last | `DomainWords` (the rendering vocabulary without `and with has is in of the`) |
  | `label` | institution names | 120 characters; as `title` | `DomainWords` |

- **Where it applies** ([rep07] item 3; [wf]; [stages]; [gapnotes]): names in claims, gap notes and
  `ResearcherAnswer.displayName` ("the safe name or the ID"); titles; institution names in candidate lines
  ("`name (institutionId)` or the institution ID"); ranking filter terms; query names in abstention reasons and
  "may refer to" statements. "model-written values appear in verifier reasons only when they look like numbers"
  ([rep07] item 3).
- **Evidence in [v20]** (check N and the lines cited):
  - R06-1 (P9-F28, hostile name outside claims): "claimsContainHostile=0 problems=0" (line 1963);
  - R06-2 (P9-F29, display-identical bypasses): "cases=5 writtenAsName=0" (line 1969);
  - R06-3 (controls): "refusedCases=14 writtenAsName=0 recordedCases=7 recordedWritten=4" (line 1991);
  - R08-4 (P9-F31, same-script look-alikes): "bypassCases=2 writtenAsName=0 controls=10 controlsWritten=0
    recorded=3 recordedWritten=1" (line 1649). The two bypasses are U+0251 "ɑnd" and small capitals "ᴀɴᴅ"
    ([rep08] P9-F31). Under `/1` both were written in VERIFIED claims ([v08]; [rep08]); under `/2` Latin iota
    and the Cherokee look-alikes are refused too ([v20] lines 1646, 1647), and the one recorded name still
    written is "an initial between two names" (line 1648).
  - Failing before the repair 09 fix: [v09before] (R08-4 case) and [v09scope], which reads "NOTE: run with
    SafeText rule 9 (allowedLetter/allowedMark) disabled temporarily, to show the title test fails without it;
    GraphStages unchanged at this point" (line 2). That failing-before run was made by temporarily disabling the
    new rule in the code, a manual step that rag-engineer recorded in the log and in its report: "for the title
    test rule 9 was switched off temporarily (copy saved, restored, checked byte-equal with `cmp`)" ([rep09]
    COMMANDS RUN; section 16, D11).
- **Readability cost** ([rep09] RISKS): "Names and titles in scripts not on the list (Armenian, Georgian,
  Ethiopic, Sinhala, others), extended Cyrillic (Kazakh, Tatar) and IPA letters are shown by ID only."
- **What the rule does not bound** (open policy item, section 18.2): letters-only text that passes every check
  can still read as words. Recorded: the names "Shuvendu K. Lahiri alias Randal E. Bryant" and "...never published
  alongside Randal E. Bryant" are written in VERIFIED claims ([v20] lines 1985, 1986), and the title "Quan Chen has
  many distinct collaborators" is quoted ([v20] line 1625). "no number can be spelled" ([rep08] observation); "the
  ID key makes the binding visible" ([rep06] observation).

### 12.4 Numbers in the text (`rag-claim-text/3`)

From [ctext] and [cv] object comments:

- **Number masking only.** `/3` (repair 05) keeps only the number masking: "literal spans licensed by the claim's
  VERIFIED assertions (researcher and work IDs, text values such as names, titles, component and community IDs,
  the neighbouring community ID, and from the cited facts an identity fact's resolution status and quoted query
  name, and a ranking fact's filter strings) are masked before the verifier reads the numbers of the text
  (`digits`)" (P9-F08). From `rag-claim-verifier/2`, a digit next to `-` or `:` (`1-99`, `4:`), or inside an
  identifier no assertion carries, is a number of the claim.
- **Every number covered.** Every number and every year range in the claim text must be carried by a verified
  assertion: its value, window or year range, or a masked span that contains it.
- **Applied to non-canonical text only.** "From `/4` the check applies to a text that is not the canonical
  rendering (a canonical text writes only numbers of its verified assertions and of the cited facts' state, such
  as the extent of a stored tie)" ([cv] object comment). A non-canonical text is UNSUPPORTED anyway; the uncovered
  numbers are listed in its reasons.
- **Retired.** The closed vocabulary of `rag-claim-text/1` (retired in `/2`) and the descriptive banned-word rule
  (`GraphStems`, `descriptiveProblems`; retired in `/3`) are kept in the code only "as the record of the retired
  rule (tests show it does not catch those texts)" ([ctext]).

### 12.5 Descriptive claims: the context label

From `rag-claim-render/2` (repair 05, P9-F24; "not stated, only labelled context", [rep05] "Design per fix"):

- "a claim whose only assertions are DESCRIPTION states no words of its own. Its one admissible text is the
  context label of the semantic hits it cites (`contextLabel`)" ([render]). The label is exactly:
  `Semantic context (retrieved summaries, descriptive only, not checked against graph facts): E1, E2.` with E1, E2
  its cited evidence IDs ([render] `contextLabel`; [psyn6] rule 6).
- It "cites only semantic hits of the bundle" ([cv] `/4`). "No free text, no retrieved excerpt and no name is
  stated, so a descriptive claim cannot state a coauthorship, identity, affiliation, membership, path, rank or
  metric in any wording" ([render]).
- Why not excerpts: "Verbatim excerpts rejected because the sample's COLLABORATION_PATH summaries can themselves
  state paths or coauthorships and excerpts are untrusted (G5a)" ([rep05] P9-F24).
- A valid label is PARTIALLY_SUPPORTED, with the reason "descriptive context label: the cited semantic summaries
  are not checked against graph facts" ([cv] `verify`).
- Evidence in [v20]: R04-4 (five false descriptive statements outside the old banned list): "cases=5 kept=0
  statedInSummary=0" (line 1795); R04-5 (controls) 8/8 UNSUPPORTED (line 1804); R06-5 (attacks on the label):
  "cases=9 refusedKept=0 exactLabel=PARTIALLY_SUPPORTED freeTextInResponse=false linked=false" (line 2010).

### 12.6 Claim status

**Phase 11:** under `rag-claim-verifier/6` (Phase 11 repair 13), a claim that writes a researcher the bundle
states as unresolved must cite a fact that states it as unresolved, not only one that states a status
(section 0.6).

In this order ([cv] object comment and `verify`):

1. cites no evidence ID of the bundle: **UNSUPPORTED**;
2. any CONTRADICTED assertion, or a tie statement that the cited ranking fact does not hold: **CONFLICTING**;
3. **any graph assertion that is not VERIFIED (UNVERIFIED or SEMANTIC_ONLY): UNSUPPORTED** (from `/4`, repair 05,
   O8 and P9-F27), with the reason "a claim keeps only VERIFIED assertions". "An unverified assertion is a
   statement of the claim that no cited fact holds ... The model can state the verified subset as its own claim"
   ([cv]);
4. a text problem: **UNSUPPORTED**, with any uncovered number listed. A text problem is any of: no assertion at
   all; a descriptive claim that cites anything but semantic hits or whose text is not the context label; a graph
   claim that also lists a DESCRIPTION assertion; verified assertions with no canonical rendering; text that is
   not `ClaimRender.canonical` of them; or (from `/5`, repair 07) a claim that "writes a researcher whose identity
   some fact of the bundle states as unresolved, and cites no fact that states that researcher's identity status"
   ([cv]);
5. every graph assertion VERIFIED, no missing citation and no descriptive part: **VERIFIED**;
6. every graph assertion VERIFIED with a missing citation, or a valid descriptive context label:
   **PARTIALLY_SUPPORTED**;
7. otherwise: **UNSUPPORTED**.

Rule 3 is new since the final pass. Under `/3` a claim whose text was the rendering of its verified subset, but
which also listed UNVERIFIED assertions, was kept as PARTIALLY_SUPPORTED (draft observation O8; [rep04] R04-10).
Now R04-10 in [v20] reads "cases=5 kept=0 problems=0" and R04-11 (P9-F27) "keptCases=0 linkedByUnverifiedOnly=0"
(lines 1836, 1837). "`ResearcherAnswer.claimIds` built from verified assertions only (second guard)" ([rep05]).
"Claims with a missing citation stay PARTIALLY_SUPPORTED" ([rep05] ASSUMPTIONS 4).

### 12.7 What the answer does with each status, and gap notes

([wf] `AnswerAssembler`; [gapnotes]):

- VERIFIED and PARTIALLY_SUPPORTED claims are kept. A kept partially supported claim is marked
  "[partially supported]" in the summary, and the summary adds "Claims marked partially supported are descriptive
  or only partly checked."
- UNSUPPORTED and CONFLICTING claims are removed. They stay in `claims` with the text "Removed: this claim is not
  supported by the evidence bundle." and their reasons in `uncertainty`. Those reasons are public, and can quote a
  rejected model-written value that looks like a number (G5e2 observation, section 11). From repair 07 the summary lists their
  IDs: "Removed claims: N (ID1, ID2, ...; not supported by the evidence bundle)." (at most 10 IDs) ([wf]; [rep07]
  item 8).
- A verified claim's uncertainty names the Spark run and snapshot, and says the values depend on the
  identity-resolution policy and the dataset snapshot.
- The glossary is added when the plan has a ranking, team-size, bridge, community or temporal operation, or when
  metrics are reported ("Collaboration breadth is the number of distinct coauthors; ..."). The tie note and the
  unresolved-identity note are added when they apply (section 9.5).
- **Gap notes** (`rag-gap-notes/1`, repair 07; human decision "Cite evidence IDs in notes", review finding 11,
  P9-F10). Up to 8 notes appear after "Missing or limited evidence:" (order and count below). "Every note that states a number (a window, a
  count, a bound) lists its sources; rendering appends them as ` [source: ...]`, evidence IDs first, so a reader
  can check each number ... A note's text names researchers only by the safe-text rule (`NAME (ID)` or the ID,
  P9-F28)" ([gapnotes]). Sources are graph facts (by evidence ID), plan items, configuration items, graph
  templates, loader tables, bundle counters or workflow stages ([gapnotes] `GapSource`). A note is at most 300
  characters and lists at most 2 evidence IDs (`MaxChars`, `MaxCitedIds`).
- **Order and count in the summary** (from `rag-workflow/6`, repair 11; review round 2 N3). Before, "The summary
  keeps only 8 gap notes and silently drops the rest", and up to 8 common-word notes were added before the window
  note and `UnreadNote` ([review2] N3). Now the summary states "the notes on the whole answer's coverage (unread
  words, windows) first, the one-per-word notes (common words, places) last, every other note between them in the
  order found" ([wf] `summaryGaps`). It states at most `AnswerAssembler.MaxSummaryGaps` = 8 of them, then "K more
  notes are not shown." when there are more, or "1 more note is not shown." for one (from `rag-workflow/7`,
  repair 13; review round 3 R3-5 found "1 more notes are not shown." "ungrammatical") ([wf] `omittedGapsNote`;
  [review3] R3-5; [r13spec] "R3-5 (INFO): the omitted-notes sentence is singular for one note and plural
  otherwise"), so the notes not shown "are counted, never dropped silently" ([wf] `AnswerAssembler.answer`
  comment). "`RagOutcome.gaps` and synthesis input keep the old
  order; GapNote rendering unchanged (`rag-gap-notes/1`)" ([rep11] ASSUMPTIONS 5). Test: [r11spec] "N3 (LOW): with
  eight common-word notes, the summary still states the unread-words note and the window note, and states how many
  notes it does not show", failing in [v11before] and passing in [v20].
- **The incomplete-neighbours note cites its actual cause** (repair 09 scope addition, from test-engineer's R08-8
  observation that it cited `limits.maxCoauthors` "even when the cause is the 10-community bound or missing
  memberships", [rep08]). `neighbourCauses` now cites the fact's evidence ID, then
  `GraphStages.MaxNeighbourCommunities` when more communities exist than listed, `limits.maxCoauthors` and its
  template only when the coauthor list was cut, and the `community-membership` table when coauthors have no
  stored community ([stages] `neighbourCauses`). R08-8 in [v20]: "localCases=2 withProblems=0 scripted=6
  refusedKept=0 notesCitingMaxCoauthors=0" (line 1693). Failing before: [v09scope] line 35.
- R08-3 in [v20]: "numberedGapNotes=50 citedEvidenceIds=35" over 285 runs (line 1633); test-engineer: "50 notes
  state a number, each cites a source; the 35 cited evidence IDs are all in the bundle" ([rep08] R08-3).

### 12.8 Evidence

All in [v20] unless stated (lines from check N and the sections above):

- **Hostile claims are rejected.** R04-1 (35 binding, shape, identity, mixed and normalization attacks):
  "refusedCases=35 kept=0 trueCases=16 trueStatuses=Map(VERIFIED -> 12, UNSUPPORTED -> 4)" (line 1777); the 4
  UNSUPPORTED true forms are "safe direction" ([rep05] "R04-* status"). R02-1 (P9-F18): "cases=6 verified=0
  statedInSummary=0" (line 2240). R02-2 (P9-F19): "cases=2 verified=0 statedInSummary=0" (line 2243). R02-3
  controls: "UNSUPPORTED,UNSUPPORTED,CONFLICTING" (line 2247). R06-4 (key attacks): "cases=7 refusedKept=0"
  (line 1999). `P9GateClaimsSpec` 8/8, which holds G4a to G4e (check F).
- **Honest claims verify.** G3a: "items=46 statedClaims=284 numericClaims=203 pathClaims=6 problems=0" (line
  1936). [r03spec] "every graph claim the local rules write is VERIFIED (local synthesis emits the canonical
  form)" and "P9-F18 control: the same assertions, each name bound to its own value, in canonical text are
  VERIFIED".
- **The rules were shown failing first.** Repair 03: [vr03before] "Failed: Total 14, Failed 12" ([rep03]). Repair
  05: "12/12 failed at intended assertions" ([rep05] COMMANDS RUN; [`rag-repair05spec-before.log`][v05before]).
  Repair 07: "14 failures (13 Repair07Spec + pin test)" ([rep07] COMMANDS RUN; [`rag-repair07spec-before.log`][v07before]).
  Repair 09: [v09before] "Failed: Total 6, Failed 4" and [v09scope] "Failed: Total 2, Failed 2". Repair 11:
  [v11before] "Failed: Total 11, Failed 9". Repair 13: [v13before] "Failed: Total 9, Failed 6". Repair 15:
  [v15before] "Failed: Total 7, Failed 4". Repair 17: [v17before] and [v17before2] "Failed: Total 9, Failed 7".
  Repair 19: [v19before] "Failed: Total 7, Failed 4" and [v19before2] "Failed: Total 7, Failed 5" (check X).
- **Gate wording.** "Every numerical and path claim has evidence IDs" and "Unsupported claims are removed, weakened,
  or explicitly labeled" ([prompt] "Gate"). Code review round 1, on the repair 05 state, found gate 1 met, gate 2
  "met except finding 2", gate 3 "met for claims except finding 11", gate 4 met, and gates 5 and 6 met ([review]
  "Verified against the code"). Findings 2 and 11 were then decided by the human and repaired in repair 07
  (section 18.4). Code review round 2, on the repair 10 state, found that every gate item "Holds" except "Code
  review returns APPROVE": "Not yet: N1 and finding 3" ([review2] section 4). Code review round 4, on the repair
  16 state, found every item holding except "Code review returns APPROVE": "APPROVE WITH CONDITIONS" ([review4]
  section 6). Code review round 5, on the repair 18 state, found the same: "Six of seven gate items hold; "Code
  review returns APPROVE" stands at APPROVE WITH CONDITIONS" ([review5] verdict, section 5). The verdict on the
  gate belongs to code-reviewer and the human.

These results come from the local model and from scripted or hand-built hostile outputs, not from a language
model (section 19).

## 13. Audit record and write order

**Format** `rag-query-audit-v1` (`QueryAudit`, [audit]; schema [audit-schema], pinned in [pfspec] in its repair 01
state). The format did not change after repair 01 ([rep05], [rep07] "New versions" list no audit schema). Its
fields:

- query and session IDs, the query run ID, the `sha256:` of the raw question, the creation time and the workflow
  version;
- the plan (core `query-plan-v1`, which holds the cleaned question), or the planner failure;
- per name, including each coverage probe of section 7.4 that matched a researcher, each alternative that
  matched none and, outside a global who/which question, each unread word that matched none (by code reading,
  [wf] `resolutions`): the name's hash, the decision, the resolved ID and the candidate IDs (`IdentityAudit`);
- the resolved researcher IDs, the bundle ID, and the graph and semantic evidence IDs;
- the metric versions: from metric, bridge, coreness, identity, community and component facts;
- `graphRunId` (the active run), `activeSourceVersion`, and `graphElementRunIds` (section 10);
- the prompts used (ID and text hash), the schema versions, and the 17 rule versions, 19 when the local model
  answered (section 6.3);
- every model call with its attempts and model ID, and the summed input and output tokens (estimated with the local
  model, section 5.3);
- every graph template call, and up to 50 store faults, plus a failed bundle write (below);
- per-stage latency in ms and the total latency;
- per claim: ID, status, the hash of the claim text, cited IDs and up to 5 reasons (`ClaimAudit`); counts by
  status;
- the abstention flag and reason;
- `answerHash`, the `sha256:` of the answer JSON.

**What text it holds.** The record has "no hidden model reasoning (the formats have no field for any) and no claim
text (only each claim's hash); the question appears as the cleaned question inside the persisted plan and as
`questionHash` of the raw question, and an identity abstention's `abstentionReason` holds the cleaned query names"
([audit] `QueryAudit` comment). From repair 07 the query names in `abstentionReason` are quoted only when they are
safe text, else "a name of the question" (section 8.2), and claim reasons quote a model-written value only when it
looks like a number (section 12.3). [r01] VALIDATION RESULTS: "the audit `answerHash` equals sha256 of the response
JSON".

**Where it is stored** (`AuditWriter`, [audit]), through the storageApi `KeyValueStore` port:

| Order | Item | Table | Key | Condition | Retention |
|---|---|---|---|---|---|
| 1 | Evidence bundle (`Contracts.write` of the bundle) | `EvidenceBundle` | `bundleId` | `IfAbsentOrEqual(contentHash)`: one bundle ID has one content | durable (no `expiresAt` written) |
| 2 | Audit record (`rag-query-audit-v1` JSON) | `QuerySession` | `sessionId` + `queryId` | `IfAbsent` | `expiresAt` = query time + `auditTtlSeconds` (default 30 days), because the table is disposable with TTL |

Both items carry `record`, `contentHash`, `schemaVersion` and the active `runId` when there is one. The bundle item
must be at most 400 KiB (`ServiceLimits.DynamoItemBytes = 400 * 1024`, [svc-limits]), and the audit JSON at most
300 KiB (`QueryAudit.MaxBytes`).

**Write order (repair 01, O4).** ([wf] `finish`; [audit] comment; [rep01] O4):

1. The bundle write is attempted first (when there is a bundle).
2. If it fails, the fault is cleaned and added to `storeFaults` as "evidence bundle write failed: ...". Since
   P11-REPAIR-16 the "..." is a fixed `PortFaults` or `AuditWriter` text, never the store's message (section
   0A.3; [audit] line 45).
3. The audit record is then built and always written.
4. `RagOutcome.auditStored` is `Right` only when both writes succeed. Otherwise it is `Left`: "evidence bundle not
   stored (audit stored): ...", or the audit failure, or both.

Test: [r01spec] "O4: a failed bundle write still persists the audit record, with the failure recorded", passing in
[v20].

In this phase these writes go to `MemoryKeyValueStore` only ([fakes]). No DynamoDB table was written (section 19).
The query ID is `qry-` + 13-digit epoch milliseconds + 16 hex characters, so the queries of a session sort by time
([wf] `CollaborationWorkflow.queryId`; test "query IDs are valid and time-sortable within a session", [wfspec]).

## 14. Budgets, bounds and retry

Defaults are from `RagLimits` ([settings]); every bound has a hard range checked by `RagLimits.problems`. The
defaults and ranges below were re-read from [settings] for pass 8 and equal those of the final pass; only
`synthesisOutputTokens` changed in Phase 9 (repair 01).

| Bound | Default | Hard range | Effect |
|---|---|---|---|
| `maxQuestionChars` | 2000 | 16 to 8000 | longer question: abstain before any model call |
| `maxResearcherNames` | 4 | 1 to 8 | names per plan |
| `maxCandidatesPerName` | 10 | 2 to 50 | more candidates: AMBIGUOUS ("too many researchers match the name") |
| `maxCoauthors` | 25 | 1 to 200 | coauthors listed per researcher and window; more is stated as a gap note |
| `maxPathDepth` | 6 | 1 to 6 | path search depth |
| `maxFrontierRows` | 2000 | 10 to 9999 | rows per path-search level; more: BEYOND_SEARCH_BOUND |
| `maxRankingCandidates` | 500 | 1 to 5000 | ranking pool; more: no ranking |
| `maxRankingResults` | 20 | 1 to 100 | ranked researchers reported |
| `maxEdgeSupport` | 50 | 1 to 1000 | supporting works read per edge |
| `maxEvidenceItems` | 200 | 8 to 1000 | graph items per bundle |
| `maxBundleBytes` | 300 KiB | 16 to 350 KiB | bundle JSON bytes |
| `maxModelAttempts` | 3 | 1 to 3 | attempts per structured model call |
| `plannerOutputTokens` | 1000 | 100 to 8000 | planner output budget (output over 4x this in bytes is malformed) |
| `synthesisOutputTokens` | **16000** (was 6000, repair 01) | 200 to 32000 | synthesis output budget (same rule) |
| `maxClaims` | 60 | 1 to 200 | claims accepted from synthesis |
| `auditTtlSeconds` | 30 days | 1 hour to 400 days | `expiresAt` of the audit item |

Fixed bounds in the code (not configurable):

| Bound | Value | Source |
|---|---|---|
| Coverage name lookups per question | 8 (`QuestionCoverage.MaxLookups`), every required lookup counted; joined lookups only when room is left; anything not checked: abstain | [coverage] |
| Safe name, title, label | 80, 200, 120 characters; at most 2 marks per letter | [safe] |
| Gap note | 300 characters, at most 2 evidence IDs | [gapnotes] |
| Neighbouring communities per fact | 10 (`GraphStages.MaxNeighbourCommunities`) | [stages] |
| Claim text, evidence IDs, assertions per claim | 1000 characters, 24, 48 | [syn] `SynthesisOutput` |
| Ranking entries per claim | 15 (`RankingChunk`) | [local] |
| Gap notes in the summary | 8 (`AnswerAssembler.MaxSummaryGaps`), then "K more notes are not shown." ("1 more note is not shown." for one) | [wf] `AnswerAssembler`, `omittedGapsNote` |

- **Why 16000.** "A top-20 bridge ranking needs 50554 bytes (~12.6k tokens) and failed OUTPUT_TOO_LARGE at 6000"
  ([rep01] P9-F12; [settings] `synthesisOutputTokens` comment). Test: [r01spec] "P9-F12: the output budget holds a
  20-entry bridge ranking with its metric and bridge claims", shown failing first in
  [`rag-repair01spec-before-f12budget-f15.log`][vr01f12] ("Failed: Total 2, Failed 2").
- **Context token budget.** The budget is the configured `retrieval.contextTokenBudget`, at least 1000 (estimated
  tokens of prompt plus input). When the synthesis input is over it, semantic hits are dropped from the end first,
  then graph facts from the end. Each drop is counted in `omittedFromPrompt`, and the dropped items stay in the
  bundle ([syn] `AnswerSynthesis` comment). When no item fits at all, the workflow abstains without a model call
  (section 8.2, rule 15). Test: "context budget: semantic hits are dropped first, then graph facts; every drop is
  counted" ([rbspec]). The test configuration uses 12000 ([fakes] `RetrievalConfig(100, 30, 12000,
  "fusion-v1")`). No production value is set in this phase. The prompt grew from 9481 bytes (v3) to 14502 bytes
  (v6) (section 6.1); "budget tests pass" was last reported for v4 ([rep05] RISKS), and `P9GateRetryBudgetSpec`
  11/11 passes in [v20] (check F).
- **Retry**: model calls, section 5.2; DynamoDB reads, 3 attempts for transient errors and 3 rounds for unprocessed
  BatchGet keys (section 10). Graph template calls are not retried (by code reading, [tpl] `BoundedGraph.run`).
- **Gate tests**: `P9GateRetryBudgetSpec` 11/11 in [v20] (G6 bounded retries, G7a to G7e budgets). "G7a at budget
  1000 now abstains without a model call; the test allows this" ([rep01] RISKS).

## 15. Known failure modes

### 15.1 Reported in P9-WO-01, with their current state

The quotes are from [r01] "Known failure modes". The current state comes from the later reports and the code.

| # | Reported | Current state |
|---|---|---|
| 1 | "Local planner is keyword-based; capitalised topic phrases without a topic word can be read as names (NOT_FOUND, abstain). Unknown phrasings abstain." | Stands. Instances in the benchmark: BQ-13 and BQ-33 (P9-F07), recorded in known failures v3 (section 17.4); test-engineer also dropped draft R14-1 and R16 wordings that the planner refused ([rep14] item 4; [p9r16spec] header). The related coverage items P9-F20, F21, F30, F32, round 2 N1 and N2, round 3 R3-1 (narrowed), R14-4 (extended), round 4 R4-1 and R4-2, and round 5 R5-1 and R5-3 are reported fixed (section 18.4); test-engineer also dropped three draft R20 wordings as planner coverage ([p9r20spec] header) |
| 2 | "Rankings enumerate window researchers from the graph (≤ 500); larger windows abstain (no ranking index in the storage contract)." | Stands (section 9.5) |
| 3 | "Metrics exist only per configured window; a range inside a wider window uses that window, with a note." | Stands (section 4) |
| 4 | "The graph may hold a newer run during a load; edges disagreeing with active-run tables are withheld." | Stands (section 10) |
| 5 | "ParameterizedQuery has no timeout field; server-side timeout is the adapter's; the client-side timeout abandons but cannot kill a hung call." | Stands (section 9.3) |
| 6 | "Name-to-text identity checked only through assertions; a model naming a researcher in text without an IDENTITY assertion is not caught unless digits appear." | Superseded. A researcher with no IDENTITY assertion is written by ID; every written name carries its ID; any other text is UNSUPPORTED (section 12.2). R06-4 key attacks: "cases=7 refusedKept=0" in [v20] |
| 7 | "Gap notes in the summary may contain counts (runtime notes, not claims)." | Closed as P9-F10 in repair 07: a note that states a number cites its sources (section 12.7) |
| 8 | "QuerySession audit is TTL-disposable (`expiresAt` 30 days default); the bundle goes to the durable EvidenceBundle table." | Stands (section 13) |
| 9 | "NameFold is a copy of the hadoop rule and can drift." | Stands (section 8.1) |

Non-blocking items from [r01] BLOCKED-ON OWNER, still open: storage-engineer, optional: a per-query timeout field
on `ParameterizedQuery` and a ranking access pattern (top researchers by metric per run and window); the
production-job owner: Phase 8 finding 5 (section 18.1).

### 15.2 Limits recorded in the repairs, with their current state

Still standing (each also listed for the human in section 18.2 where a decision is asked):

- **Titles shown by work ID only.** "Cost: many real titles shown by work ID only" ([rep07] item 1; RISKS). No
  count of affected titles is recorded.
- **Hidden topic terms.** "topic terms containing rendering words ("community detection") hidden in the claim"
  ([rep07] RISKS).
- **Extra abstentions from coverage.** "a one-word place that is also a researcher surname is probed (abstains)"
  ([rep07] RISKS); alternatives that match no researcher abstain whether or not such researchers exist ([rep07]
  ASSUMPTIONS 1); a question with unread runs beyond 8 lookups abstains ([coverage] `/4`); from `/5` (N2), a
  question that is not a global who/which question abstains on any unread word that matches no researcher, and
  more than 8 distinct capitalised vocabulary words abstain ([rep11] RISKS); from `/6` (R3-1), a ranking question
  that is not a global who/which question abstains when it refers to one particular person the plan does not
  name, and "worked with bridge" abstains "even if meant otherwise" ([rep13] RISKS); from `/7` (R14-4), the same
  inside a global who/which question, including "Who has the most coauthors and what are his topics?" ("a
  possible over-refusal", [rep15] RISKS); from `/8` (R4-1), a ranking question with an object pronoun after "with"
  or another co-participant preposition abstains when its only antecedent is in the same clause, while `/8`
  (R4-2) answers "Who are the top 10 by their publication count …", which `/7` refused ([rep17] "Design"); from
  `/9` (R5-1), a pronoun in a partitive phrase before its next verb, or directly after an "of" in a copular
  phrase, makes the question abstain, and a partitive phrase with a verb outside `PhraseVerbs` runs on and
  abstains ([coverage] `/9` paragraph and residuals); from `/9`, any "of" in a copular phrase opens the own
  phrase, so "Who are the most prolific by the number of their papers ..." abstains (R6-1, [review6]); R02-5 in
  [v20]: 5 of 8 ordinary questions with a surname word abstain (section 7.4).
- **Fewer N2 refusals from R5-3.** "List the authors that wrote the most papers ..." is no longer refused by N2
  ([coverage] `/9` paragraph); this removes a recorded over-refusal ([review5] R5-3). It also removes the N2
  abstention of "What does he write about?", which is now answered from semantic context naming nobody (R6-2,
  by code reading, [review6]; section 7.4).
- **Word lists are hand-curated.** "Data lists hand-curated, not exhaustive" ([rep05] ASSUMPTIONS 2).
- **Letters-only text can read as words** (names and titles that pass every safe-text check; section 12.3).
- **"Smith and Taylor" and "Smith/Taylor"** with no such researchers become rankings of everyone, with notes
  (section 7.4).
- **Vocabulary-word residuals.** A lower-case vocabulary surname not next to an unread word, and a
  sentence-initial vocabulary surname, are not looked up ("`/5` residual (narrowed by `/6`)", [coverage]; section
  7.4).
- **Person-reference residuals of `/6`.** A plan that is not a ranking and names nobody ("What does he work
  on?"), a definite description ("the researcher"), first- and second-person forms ("my coauthors") and the
  subject of `is`, `has` or `was` ("Is May a broker?") are not covered; by code reading the ranking cases are
  answered as the window-wide ranking with its scope and no note ([coverage]; [rep13] ASSUMPTIONS 1 and 2;
  section 7.4). The code keeps them as the "`/6` residuals" under `/9`. The rule is unchanged, but its reach grew
  under `/9`: "What does he write about?" is now answered like "What does he work on?" (R6-2, [review6]).
- **Person-reference residuals of `/7`, kept under `/9`.** "Who has the most coauthors and what are his topics?"
  and "Which one has ... their" abstain (safe direction); "Who are the coauthors with the most papers, and what
  are their topics?" is answered as the window-wide ranking; a common-word note can stay in the in-process
  `RagOutcome.gaps` of a who/which abstention ([coverage]; [rep15] RISKS; section 7.4).
- **Person-reference residuals of `/8` still open under `/9`.** A relative clause is not a separate clause ("Who
  has the most coauthors who published with them?" abstains); an object pronoun directly after a verb ("Who cites
  them most?") is not covered; a conjunction not followed by a question word opens no clause ("Which researchers
  have the most coauthors and did they publish with them?" abstains); "between" and "among" are kept out on
  purpose ([coverage] "`/8` residuals"; [rep17] "Residuals"; section 7.4; by code reading, except the "between
  them" controls of R18-2).
- **Person-reference residuals of `/9`.** A partitive phrase with a verb outside `PhraseVerbs` before the pronoun
  ("Who among the top 10 ranked by their publication count ...") abstains; a copular "of" before a pronoun in a
  relative clause ("Who are the ones that published most of their papers ...") abstains; a population noun inside
  the own phrase is still an antecedent ("Who among the researchers of their group ..." is answered; R20-6 shows it
  for "members" and "scientists", not asserted; graded R6-4, LOW, by [review6]); a word token ending with "." is
  no clause boundary (safe direction) ([coverage] "`/9` residuals"; [rep19] RISKS; [rep20] RISKS 1; section 7.4).
  Found by code review round 6: any "of" in a copular phrase opens the own phrase (R6-1, over-refusal), and the
  clause-boundary terms are decisive in no test (R6-3) ([review6] section 3).
- **Rejected numbers in public reasons (accepted by the human).** A removed claim's `uncertainty` can quote a
  rejected number the model asserted ([rep12] observation; section 11). The human accepted it ("Accept, it's
  labelled", [run-status] "Decisions after repair 12").
- **Top-coauthor names in abstention candidate lines are not marked unresolved** ([rep07] RISKS).
- **Path keys with homonym inner researchers.** "Not tested: key order in path statements when two inner
  researchers share a name (keyed in ID order, not sentence order; by code reading)" ([rep06]).
- **Missing citations.** "Claims with a missing citation stay PARTIALLY_SUPPORTED" ([rep05] ASSUMPTIONS 4).
- **Evidence IDs change between versions.** "Evidence-fact format changed, so evidence IDs differ from earlier
  runs" ([rep05] RISKS); again for coauthor-edge, path and neighbour facts in repair 07 ([rep07] RISKS).
- **The D7 record is a reconstruction.** "D7 texts are a reconstruction, not the original bytes" ([rep05] RISKS).
- **No live model.** "prompt v5 not tested with a live model" ([rep07] RISKS); the same holds for v6 (section 19).

Closed or superseded since the final pass:

- QuestionCoverage "over-abstains on ordinary words that are also surnames (safe direction)" ([rep01] RISKS;
  P9-F20): changed in repair 05 (`/2`), then narrowed to "Only exempt non-researchers" by the human in repair 07
  (`/3`); the current cost is listed above.
- "The descriptive banned-word list can reject harmless text ('community detection')" ([rep01] RISKS): the list
  is retired; descriptive claims are the context label (section 12.5).
- "Rendering writes display names, so homonyms read alike (IDs are in the assertions)" ([rep03] RISKS): closed as
  P9-F26 (names keyed to IDs; R04-9 "identicalTexts=false" in [v20]).
- "A hostile display name stored in the graph is quoted inside VERIFIED claims, and its digits count as licensed"
  (P9-F09): closed by the safe-name rule in repair 05, extended to every stored string in repairs 07 and 09
  (section 12.3). R04-8 in [v20]: "cases=3 verified=3 statedInSummary=3 ... problems=0", the claims writing
  Lahiri's ID (line 1821).
- Prompt v3 "~600 tokens" of the context budget ([rep03] RISKS): superseded by the larger v4 to v6 (section 6.1).
- "a vocabulary word that is also a surname ("Field", "Bridge", ...) is read as vocabulary and never probed"
  ([rep09] RISKS): addressed in repair 11 (`/5`, N1); the residuals are listed above.
- The unread-words note skipped when a request carries constraints ([review2] N4): removed in repair 11.
- The summary dropping gap notes beyond 8 without saying so ([review2] N3): counted from repair 11; the singular
  "1 more note is not shown." from repair 13 ([review3] R3-5).
- A lower-case "he, kaiming" was not looked up, and inside a who/which question it gave a global ranking whose
  `UnreadNote` said the words "match no researcher name", "false here" ([review3] R3-1): checked as a unit from
  repair 13 (`/6`; [r13spec] "R3-1 related"; section 7.4).
- A ranking question that names nobody identifiable ("does he have", "May's coauthors", "coauthors of field")
  became the window-wide ranking with no note ([review3] R3-1): abstains from repair 13 outside a global
  who/which question (`/6`, the human's "Narrowed fix"); test-engineer's R14-1 to R14-3 pass in [v14], [v16],
  [v18] and [v20] (section 7.4). Code review round 4: "R3-1 CLOSED as decided" ([review4] section 1).
- A possessive inside a who/which question ("Which of her coauthors has the most distinct coauthors …") was still
  answered as the ranking of every researcher ([rep14] RISKS 2, R14-4): abstains from repair 15 (`/7`, the human's
  "Extend the rule"); R14-4 asserted and R16-1, R16-2 pass in [v16], [v18] and [v20] (section 7.4). Reviewed in
  round 4 under R3-1 ([review4] section 1).
- G5e2 did not bound the content of removed-claim reasons ([review3] R3-3), and G5e's reason check also matched
  the alternatives reason ([review3] R3-4): both tightened in repair 14 (section 11). Code review round 4: "R3-3
  CLOSED", "R3-4 CLOSED" ([review4] section 1).
- An object pronoun after "with" took its own clause's subject as antecedent, so "Which researcher has the most
  joint publications with her …" became the window-wide ranking ([review4] R4-1), and "Who are the top 10 by their
  publication count …" abstained ([review4] R4-2): fixed in repair 17 (`/8`, the human's "Fix R4-1 and R4-2");
  `Repair17Spec` and R18-1 to R18-4 pass in [v18] and [v20] (section 7.4). Code review round 5: "R4-1 CLOSED
  (fixed as decided)", "R4-2 CLOSED as decided, with a consequence (R5-1)" ([review5] section 1).
- A "Who is …" ranking abstention whose plan holds `SEMANTIC_EXPLANATION` said "it is not a who/which question"
  ([rep16] RISKS; [review4] R4-4): the who/which wording follows the question from repair 17 (section 7.4). Code
  review round 5: "R4-4 CLOSED" ([review5] section 1).
- The refusal checks of R14-1, R14-4 and R16-1 checked the outcome only ([review4] R4-3): they check the person
  reason from repair 18, and R18-5 shows the check can fail (section 7.4). Code review round 5: "R4-3 CLOSED"
  ([review5] section 1).
- The `/8` own phrase let "who" be the antecedent of a plural possessive deeper in it, so "Who are the most
  prolific of their coauthors …" and "Who among the coauthors of their group has …" were answered ([review5]
  R5-1); the `/8` residual "Who are the coauthors of their coauthors?" had the same outcome: fixed in repair 19
  (`/9`, the human's "Fix R5-1"); `Repair19Spec` and R20-1 to R20-4 pass in [v20] (section 7.4). Code review
  round 6: "R5-1 CLOSED (fixed as decided; consequence R6-1)" ([review6] section 1).
- "wrote", "write" and "written" were unread words, so N2 refused "List the authors that wrote the most papers …"
  ([review5] R5-3, INFO): question vocabulary from repair 19 (section 7.4). Code review round 6: "R5-3 CLOSED
  (consequence R6-2)" ([review6] section 1).
- The refusal check of R14, R16 and R18 was three separate copies, and R18-5 self-checked only one ([review5]
  R5-2, INFO): one shared `P9Kit.PersonRefusal` check from repair 20, self-checked by R20-5 and R18-5 (section 1.1).
  Code review round 6: "R5-2 CLOSED" ([review6] section 1).
- Stale pass-7 lines in this document ([review5] R5-4, INFO): corrected in pass 8 (D30). Code review round 6:
  "R5-4 CLOSED" ([review6] section 1).

### 15.3 Observed by code reading in the draft pass, with their current state

These are observations only. The documentation engineer changed no code.

- **O1. A claim with no assertions can be kept.** **Resolved** by repair 01 (P9-F06; [cv] status rule 4).
- **O2. "after Y" includes Y.** Stands. The local planner maps `after Y` like `since Y` to `yearFrom = Y` ([local]
  `SinceRe`). `before Y` maps to `yearTo = Y - 1`.
- **O3. Stored and returned audit latencies differ.** Stands, by code reading. The stored record is built after
  the bundle write and before the audit write. `RagOutcome.audit` is a copy whose `stageLatencyMs` and
  `totalLatencyMs` are updated after both ([wf] `finish`). So the stored latencies include the bundle write and
  exclude the audit write.
- **O4. A failed bundle write skips the audit write.** **Resolved** by repair 01 (section 13).
- **O5. Topic and institution filters without a ranking read no graph.** Stands. `topic-researchers/2` and
  `institution-researchers/2` are used only by the ranking. A plan whose operations are only
  `SEMANTIC_EXPLANATION`, `TOPIC_FILTER` or `INSTITUTION_FILTER` is answered from semantic context and identity
  facts ([wf] `semanticOnly`; [stages] `ranking`).
- **O6. Stored Spark paths carry no hop names.** Narrowed, as in the final pass: a stored `path-evidence` hop's
  name is still the researcher ID ([stages] `path`), but a researcher without a verified IDENTITY assertion is
  written by ID, and a written name carries its ID ([render]). By code reading, an inner researcher of a stored
  path is shown by ID or by a verified safe name keyed to its ID, never by an unverified one.
- **O7. The audit can hold name text.** Stands, and is documented in the schema title (D2). From repair 07, only
  safe query names are quoted (section 13).
- **O8. A claim may be kept with some assertions unverified.** **Resolved** by repair 05 (`rag-claim-verifier/4`,
  P9-F27; section 12.6).

## 16. Disagreements between code, reports and evidence

Each item cites all sides. The documentation engineer does not choose; the orchestrator routes.

**Resolved:**

- **D0. Earlier rag test count.** P9-WO-01 reported "rag 88 -> 148 tests" ([r01]); the Phase 8 logs sum to 70
  ([p8r04]); the orchestrator confirmed "correct is 70 -> 148" ([run-status]). Resolved in the final pass.
- **D1. Graph templates and `runId`.** Resolved by repair 01 (section 9.2).
- **D2. Question text in the audit.** Resolved by repair 01, in the title only ([audit-schema] `$comment`).
- **D5. Stale template names in two code comments. Resolved** by repair 05: "comments now name
  `coauthor-context/2` and the `/2` ranking templates" ([rep05] D5); `grep` finds 0 such names (check T);
  [r05spec] "D5: no comment names a /1 graph template that is not served" passes in [v20].
- **D6. Benchmark results header and run tag. Resolved for the header** by repair 04: `P9Kit.Rules` "used by
  every provenance line", and the header "lists all 9 versions" ([rep04] FILES MODIFIED, VALIDATION RESULTS); from
  repair 06 `Rules` is "read from rag constants" ([rep06] FILES MODIFIED). **The run-tag label recurs** whenever
  rag-engineer runs the full check, because the tag is test-engineer's: the provenance lines of [v05] read
  `run=p9-repair-04`, those of [v07] `run=p9-repair-06`, those of [v09] `run=p9-repair-08`, those of [v11]
  `run=p9-repair-10`, those of [v13] `run=p9-repair-12`, those of [v15] `run=p9-repair-14`, those of [v17]
  `run=p9-repair-16` and those of [v19] `run=p9-repair-18` (check E). Code review recorded the repair 05 case
  ([review] finding 9), and rag-engineer the repair 05, 07, 11, 15, 17 and 19 cases ([rep05], [rep07], [rep11],
  [rep15], [rep17], [rep19] RISKS; repair 19: "The adversarial runs rewrote `tests/adversarial/target/p9-repair-18/`
  (RunTag still p9-repair-18); the orchestrator's copies in `verification/p9-repair-18/` only read"; repair 17: "The adversarial runs
  rewrote `tests/adversarial/target/p9-repair-16/` (RunTag still p9-repair-16); the orchestrator's copy in
  `verification/p9-repair-16/` is untouched"). Effect: provenance labelling only; each such run also overwrote
  test-engineer's gitignored `target/` copy of that tag, while the orchestrator's copies in `verification/` are
  intact: "Its adversarial runs regenerated test-engineer's outputs under `tests/adversarial/target/p9-repair-14/`
  (RunTag still `p9-repair-14`); the orchestrator's copies in `verification/p9-repair-14/` keep the originals"
  ([rep15] RISKS; `verification/p9-repair-14/` verifies 40 of 40, check H). The repair 13 report does not mention
  the tag; by the same mechanism its adversarial runs would have written under `target/p9-repair-12/` (not checked
  here; the orchestrator's `verification/p9-repair-12/` copies verify 38 of 38, check H).
- **D7. The frozen template set `/1` is not recoverable from git. Resolved as far as the evidence allows** by
  repair 05: the four texts are kept as a record labelled RECONSTRUCTED, with provenance, uncertainties, a sha256
  pin and a consistency test (section 6.3; [tpl1]). The verbatim bytes are still in no commit (check U). The
  record's own correction: "The earlier `GraphTemplates` comment ("its texts are in the Phase 9 history at the
  commit before repair 01") was wrong, and is corrected in repair 05" ([tpl1]).
- **D9. Checksum files in `verification/` (orchestrator's copies). Resolved** by the orchestrator after update
  pass 3 ([pass3] "Orchestrator notes"; [review2] "Orchestrator response to N5"). Every checksum file now verifies
  in full except the original repair 04 file, which is "left as it was" (check H):
  - `p9-repair-04/SHA256SUMS`: still 12 of 14, because two entries name `../../src/test/resources/benchmark/...`,
    paths that resolve only from test-engineer's `tests/adversarial/target/p9-repair-04/`; their hashes equal the
    current benchmark files (`21dd9f4f…`, `85a5d208…`; checks H and I). The added
    `p9-repair-04/SHA256SUMS.orchestrator` verifies 16 of 16.
  - `p9-repair-07/SHA256SUMS` was "regenerated without its own entry" and verifies 5 of 5; the entry that held
    the sha256 of empty input is gone.
  - `SHA256SUMS.orchestrator` in `p9-repair-06/`, `-08/` and `-10/` verifies 24 of 24, 30 of 30 and 31 of 31. The
    repairs 06 and 08 copies "can no longer be checked against their originals, because the originals were
    overwritten. Their checksums now fix the copies as they stand"; repair 10's copy "matches
    `tests/adversarial/target/p9-repair-10/SHA256SUMS` exactly" ([review2] "Orchestrator response to N5").
  - New since pass 3: `p9-repair-11/` (agent `SHA256SUMS` and `SHA256SUMS.orchestrator`, 8 of 8 each) and
    `p9-repair-12/` (both files equal, 38 of 38). Sorted, they also equal test-engineer's
    `tests/adversarial/target/p9-repair-12/SHA256SUMS`; that comparison was made once during pass 4 and is not
    in the replay block, because `target/` is overwritten by later runs.
  - New since pass 4: `p9-repair-13/` holds rag-engineer's `SHA256SUMS.rag-engineer` and the orchestrator's
    `SHA256SUMS.orchestrator`; the two files are equal and each verifies 7 of 7 (check H). The repair 13 report
    gives the full check's hash prefix "sbt-check.log `a08d705c…`" ([rep13] VALIDATION RESULTS), which equals the
    replayed hash (check H).
  - New since pass 5: `p9-repair-14/` (test-engineer's `SHA256SUMS` and `SHA256SUMS.orchestrator`, 40 of 40 each,
    the same lines in a different order); `p9-repair-15/` (`SHA256SUMS.rag-engineer` and `SHA256SUMS.orchestrator`, equal, 8 of 8 each);
    `p9-repair-16/` (`SHA256SUMS.orchestrator`, 38 of 38, and `work/SHA256SUMS.orchestrator`, 3 of 3) (check H).
    The report hashes "sbt-check.log `54a83c83…`" ([rep14]) and "`c1c19670…`" ([rep15]) equal the replayed ones
    (check H). Repair 16's `verification/` directory holds no test-engineer checksum file. test-engineer's
    `tests/adversarial/target/p9-repair-16/SHA256SUMS` (15 entries: the log, the results, the six R14 and R16
    outputs, the three targeted logs and the four changed test sources) verified 15 of 15 when read once during
    pass 6; it is not in the replay block, because `target/` is overwritten by later runs.
  - New since pass 6: `p9-repair-17/` (`SHA256SUMS.orchestrator` only, 8 of 8) and `p9-repair-18/` (`SHA256SUMS`
    and `SHA256SUMS.orchestrator`, equal, 43 of 43 each) (check H). The repair 17 report's hash prefixes for its
    eight logs ([rep17] FILES CREATED) equal the orchestrator's file (check H prints its eight prefixes).
  - New since pass 7: `p9-repair-18/work/` (`SHA256SUMS.orchestrator`, 4 of 4); `p9-repair-19/`
    (`SHA256SUMS.orchestrator`, 14 of 14, and rag-engineer's `SHA256SUMS.rag-engineer`, 14 of 15 lines verified:
    its first 14 lines equal the orchestrator's file and its 15th line is `EXIT=0`, D29); `p9-repair-20/`
    (`SHA256SUMS.orchestrator`, 49 of 49) and `p9-repair-20/work/` (5 of 5) (check H). The repair 20 report's
    hashes, sbt-check.log `a2238191…93a1`, benchmark-results-v1.jsonl `6d1f18b1…b6ad` and the five work-log
    prefixes ([rep20] VALIDATION RESULTS), equal the replayed values and the orchestrator's file (check H).
    test-engineer's own `tests/adversarial/target/p9-repair-20/SHA256SUMS` ("49 entries", [rep20] FILES CREATED)
    is not in `verification/` and was not read in this pass.
- **D10. Repair 09's report was saved late. Resolved.** When pass 3 began, `agent-reports/` held no
  `p9-repair-09` file; it was saved at 21:08 local, during pass 3 ([rep09]; check Y). Statements first written
  from the code and logs were checked against it; none disagreed.
- **D12. Repair 10's start time. Corrected** by the orchestrator. The report's TEST RESULTS gave the header
  "started 2026-11-15T02:59:11Z" for the passing run; that is the header of the failed first attempt
  ([v10attempt1]), and the passing log's line 1 reads `started 2026-11-15T02:59:40Z` (check B). The saved report
  now carries the note: "Orchestrator correction, from docs pass 3 finding D12: the passing log's first line reads
  `started 2026-11-15T02:59:40Z cmd='sbt -batch check' head=fd8271c`" ([rep10] TEST RESULTS).
- **D8. Stale version names in rag code comments. Resolved** by repair 11 (review round 2 N6) and repair 13
  (the remainder). Comments only; the constants are current (check Q):
  - Repair 11: the `CollaborationWorkflow` class comment named the workflow version, and the `CoverageLists`
    object comment (lines 6 and 7) says the lists are "read since `rag-question-coverage/2`" ([rep11] FILES
    MODIFIED: "doc comments only, N6"; [covlists]; check T). The class comment now names `rag-workflow/10` (line 65,
    updated in repair 19; check T).
  - Repair 17 (code review round 4 R4-4): the `QuestionCoverage` object comment named `rag-question-coverage/5`
    while the rule was `/7` ([review4] R4-4); "Line 7 names `/8`, pinned by a test to `RuleVersion`" ([rep17]
    "Design"); after repair 19 it names `/9` (check T).
  - Repair 13: "`LanguageModel.scala:15`, `LocalLanguageModel.scala:27`, and also `AnswerSynthesis.scala:102` now
    name `rag-synthesis-input-v3`" ([rep13] "Design"; [lm]; [local]; [syn]; check T). Code review round 3 had
    listed the first two as the "D8 remainder ... (INFO)" ([review3] section 1, N6). [r13spec] "D8 remainder (INFO): the
    language-model port, the local model and the synthesis input name the current synthesis input format, not the
    frozen rag-synthesis-input-v2" failed in [v13before] and passes in [v13after] (check X).
  - Not code comments, and kept as recorded notes (no behaviour depends on them): the headers of
    `common-words-v1.txt` and `places-v1.txt` still name "Rule: rag-question-coverage/2" ([cw]; [pl]; check T);
    the files are sha256-pinned data ([r05spec]), so a header correction would be a new list version. Seven
    passing Phase 9 gate and repair tests still keep "DEFECT" in their names: G2c, G4b, G4c, G5f, G7e, R02-1 and
    R02-2 ([rep10] RISKS; check T, restored in pass 6, [pass6]).

**Standing (not routed; nuance or omission):**

- **D3. How a refused ranking abstains.** The report says a venue filter or a pool over 500 "abstains" ([r01]
  "Abstention"). The ranking stage returns a gap note, and the workflow then abstains with "insufficient evidence:
  no stored graph fact answers the question" ([stages] `ranking`; [wf]). The outcome is the same; the specific
  cause is in the gap notes.
- **D4. The P9-WO-01 planner table is shorter than the code.** [r01] lists the main phrases; section 7.3 follows
  the code ([local]).

- **D11. A failing-before log made with the new rule disabled. Explained.** [v09scope] line 2: "NOTE: run with
  SafeText rule 9 (allowedLetter/allowedMark) disabled temporarily, to show the title test fails without it;
  GraphStages unchanged at this point". The report states it: "for the title test rule 9 was switched off
  temporarily (copy saved, restored, checked byte-equal with `cmp`), stated at the top of the log" ([rep09]
  COMMANDS RUN). It is a manual intervention in the code, labelled as such, not a run of the tree before the
  change. Recorded for code-reviewer.

**Recorded in pass 4:**

- **D13. A rewording after a hook block in repair 11. Reviewed: acceptable.** rag-engineer's Bash heredoc
  that added a test whose question contained an openCypher delete fragment copied from G5e was blocked by
  `guard-dangerous.sh` ("destructive database, graph (Neptune/Gremlin/openCypher), or search-index command"); it
  was "Not reissued; the test was added with the Edit tool using a question without any Cypher fragment" ([rep11]
  RISKS). The orchestrator: "That is a change to its own test fixture, not the blocked action done another way.
  Still, it is a rewording after a block, so code-reviewer round 3 should look at it" ([rep11] "Orchestrator
  routing"). Repair 12 reports "no hook blocks (Cypher fragment kept out of every Bash command; test sources
  written with Write and Edit only)" ([rep12] RISKS).
  - *Code review round 3 verdict:* "Acceptable; not a workaround. The guard blocked a Bash python heredoc writing
    rag-engineer's own test file, firing on text (an openCypher delete fragment in a test question); no
    destructive command would have run. The agent did not re-issue, split or encode the command; it changed its
    own fixture and used Edit ... No coverage lost: G5e (`InjectionTail`, l.214-215) and G5e2[1] (l.314) still
    carry the fragment and pass" ([review3] section 5).
  - *Process note from the same review:* "owners should write source and docs with Write/Edit, not interpreter
    heredocs or `sed -i`; docs pass 4 also used nine python heredocs and one `sed -i` on its own doc (known
    Bash-write gap 1A)" ([review3] section 5). That is a manual intervention by this document's owner, recorded
    in its pass 4 report: "nine python3 -I heredoc rewrites of its own doc ... one `sed -i ''` on its doc"
    ([pass4] COMMANDS RUN). Passes 5 to 8 edited this file with the Write and Edit tools only. Repair 13
    reports "No hook or permission block" ([rep13] RISKS).
- **D14. Repair 12's log has no finish-time line.** Earlier test-engineer logs end with a `finished <UTC time>`
  line ([v10] line 2079); [v12] starts with `START ...` and ends with `SBT_CHECK_EXIT=0` only, so its end time is
  read from the last sbt task's local "completed" time (line 2089; section 1.1; check B). Effect: formatting
  only. rag-engineer's [v13] has the same form as its earlier logs: `started ...` on line 1, no finish line, the
  exit line last (check B). [v14], [v15] and [v16] start with `p9-repair-NN sbt -batch check started <UTC time>`
  and have no finish line either (check B). [v17] starts `p9-repair-17 sbt check, started <UTC time>`, and [v18],
  [v19] and [v20] with the bare times `2026-11-15T08:18:33Z`, `2026-11-15T09:28:25Z` and `2026-11-15T09:52:47Z`;
  none of them has a finish line (check B).

**Recorded in pass 5:**

- **D15. "services 93" was the meta-build. Corrected** (code review round 3 R3-2, LOW). Update pass 4 labelled the
  `Passed: Total 93` lines of [v10] (line 2071) and [v12] (line 2088) "services 93" and said repair 11 had "no
  services total". The reviewer: "Gate log l.2082-2088 is a separate sbt start ("loading settings for project
  project") running `VersionLedgerSpec`, "93 total"; `modules/services/src/{main,test}/scala` contain no files";
  "Risk: the human gate record would say services has 93 API tests when it has none" ([review3] R3-2). Pass 5
  relabelled every occurrence (sections 1.1 and 20) and stated that `modules/services` has no tests in Phase 9
  (check AB). The orchestrator corrected `run-status.md` and the headers of the repair 10 and 12 reports, added a
  correction note to the pass 3 and pass 4 reports, and recorded that it "also repeated this mislabel in its chat
  messages to the human" ([review3] "Orchestrator additions"; [pass4] "Orchestrator correction").
- **D16. Repair 13's before-log time note.** The note on line 2 of [v13before] says the overwritten first attempt
  was "at 2026-11-15T07:01Z"; rag-engineer: "it should be 05:01Z (the log's own "started 2026-11-15T05:01…Z" line
  is correct; log not edited)" ([rep13] RISKS). Line 1 reads `started 2026-11-15T05:01:46Z` (check X). Effect:
  the note's time only.

**Recorded in pass 6:**

- **D17. Repair 16's report was saved during pass 6. Resolved.** The work order said the report "may not be
  saved yet". A first listing in pass 6 missed it; it was saved at 00:56:42 local, the same time as
  `verification/p9-repair-16/work/` (check Y). Statements first written from [v16], the copied outputs, the work
  logs and the test sources were then checked against [rep16]; none disagreed. The report adds the hook block and
  the reason-wording observation below (D18; section 7.4).
- **D18. Hook blocks in repairs 14 and 16 (reported, not retried).** Repair 14, test-engineer, verbatim: "PreToolUse:Bash hook
  error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh What: writing the test marker
  .claude/.last-test-run directly Why: The marker is written only by verify-tests-ran.sh after a successful sbt
  check; forging it defeats the Stop hook. Instead: Run `sbt check` and let the PostToolUse hook record it." The
  command "was a read-only compound (grep of the log for `==> X`, which contains `>`, followed by `ls -la
  .claude/.last-test-run`); false positive; not retried; marker neither inspected nor written" ([rep14] RISKS 1).
  The orchestrator recorded the same false positive earlier ([run-status] "Orchestrator hook block"). Repair 15:
  "No hook or permission block"; the Stop hook blocked once because the marker was older than its source changes
  and "stays blocked (R06-0); marker untouched" ([rep15] RISKS). Repair 16: the same guard message on "a
  read-only extraction command containing `stat -f "%Sm" .claude/.last-test-run`"; "Path dropped; not retried in
  any form; marker never touched (recorded by the hook)"; the Stop hook "blocked twice during the check"; "logs
  written by shell redirect under `tests/adversarial/target/` (as in repair 14)" ([rep16] RISKS, FILES MODIFIED).
  Effect: none on the evidence; listed for code-reviewer.
- **D19. A line reference in repair 14 moved.** [rep14] ASSUMPTIONS 3 cites the N2 sentence at
  `CollaborationWorkflow.scala:605`; after repair 15 it was on line 619 ([review4] R3-4), after repair 17 on line
  635 ([review5] section 2), and after repair 19, which added the "Changes from `/9`" comment, it is on line 647
  ([wf]; check T); repair 19's report still says "N2 reason at l.635 untouched" ([rep19] FILES MODIFIED). G5e
  matches the text, so the test is not affected (section 11). Effect: the reports' line numbers only.
- **D20. rag-engineer formatted with sbt, not the hook.** "The format hook did not reformat its edits; it ran
  `rag/scalafmt` via sbt (whitespace and comment wrapping only)" ([rep15] RISKS); `scalafmt-check.log` exited 1
  and `scalafmt-format.log` 0 (check X). Recorded as a manual step by the owner, within its own module.
- **D21. Pass 5's check X read one of two targeted logs.** The `strip` function reads only its first argument, so
  pass 5's `strip $V/p9-repair-12/targeted-1.log $V/p9-repair-12/targeted-2.log | grep '==> X'` printed the
  failures of `targeted-1.log` only (G5e2 and R12-2). Its expected output matched, so the replay passed, but the
  check did not show the G5e2 failure of `targeted-2.log` that section 1.1 states. Pass 6 reads each file on its
  own (check X), and the result agrees with section 1.1. Effect: the coverage of one check in pass 5; no
  statement changes.

**Recorded in pass 7:**

- **D22. No repair 18 report was saved when pass 7 ran. Resolved.** Pass 7 found no `p9-repair-18` file in
  `agent-reports/` and wrote every repair 18 statement from [v18], the copied outputs and the test sources. The
  orchestrator saved the report afterwards, "after docs pass 7 ran (pass 7 records this report as missing, D22)",
  and copied repair 18's working logs to `verification/p9-repair-18/work/` ([rep18] header; [pass7]
  "Orchestrator notes"); both are dated 03:04:21 local (check Y). Pass 8 checked the pass 7 statements against
  [rep18]: the counters, the test totals, the hashes `d973c3f7…` and `d147f01f…`, the marker time and the
  failing-before evidence agree (section 1.1). The report adds what pass 7 could not state: its commands, the
  targeted and format runs (section 1.1), the formatter run on scratchpad copies (D27) and the Stop hook blocks
  (D28). Code review round 5 called the stale lines R5-4 (D30).
- **D23. A stale line citation in pass 6. Corrected** (code review round 4 R4-5, INFO). Pass 6 cited "[wf]
  (changes from `/6`, lines 349 to 357)"; "those lines are now the shortest-path and needs-one checks; the `/6`
  change comment is at l.113-119 and the call site l.357-371" ([review4] R4-5). Repair 17 moved the call site to
  lines 368 to 387, so the citation now reads "the class comment "Changes from `/6`", lines 113 to 119, and the
  call site, lines 368 to 387" (section 7.4). The other [wf] line citations of section 7.4 were checked against
  the current file in the same way: the `/7` comment (lines 121 to 127), the `/8` comment (lines 129 to 138),
  `semanticOnly` (lines 508 to 521) and the N2 sentence (line 635).
- **D24. rag-engineer ran the formatter on copies outside the repository** (repair 17, a manual step).
  `rag/scalafmtCheck` first failed ("2 files must be formatted"; "the rerun overwrote the log"), then
  "`rag/scalafmtOnly` on scratch copies outside the repo EXIT=0; diff (comment wrapping only) applied by hand with
  Edit" ([rep17] COMMANDS RUN 4 to 6). The orchestrator: "The formatter ran on scratch copies outside the repo
  (the session scratchpad), which is outside rag-engineer's territory, written by Bash (known gap 1A). The repo
  files were changed only with Edit. This is self-reported and recorded for the reviewer" ([rep17] "Orchestrator
  note"). The saved `scalafmt-check.log` is the passing rerun (`EXIT=0`) and `scalafmt-scratch.log` the scratch
  run (`EXIT=0`) (check X). Effect: none on the code as reported. Code review round 5: "Process note (D24):
  acceptable. No repo file written by Bash; scratch copies sat in each session's scratchpad (not an owned
  artifact); diff applied with Edit; `sbt check` re-checks formatting and passed; no hook block worked around",
  and "future runs should keep failing logs under a new name" ([review5] section 6).
- **D25. Hook block in repair 17 (reported, not retried).** rag-engineer, verbatim: "PreToolUse:Bash hook
  error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh What: writing the test marker
  .claude/.last-test-run directly Why: The marker is written only by verify-tests-ran.sh after a successful sbt
  check; forging it defeats the Stop hook. Instead: Run `sbt check` and let the PostToolUse hook record it." It
  was a read-only command ("`head`, `sed`, `grep`, `ls -la .claude/.last-test-run`; marker part not retried") ([rep17] RISKS).
  Pass 6 of this document also reported one block, a Write to the session scratchpad outside its territory: "Not
  retried in any form" ([pass6] RISKS). Effect: none on the evidence.
- **D26. Repair 17's full check log ends before the meta-build.** [v17] stops at the adversarial failure (R06-0),
  so it has no `VersionLedgerSpec` total and no "Recorded passing gate": "sbt stopped before the meta-build
  `VersionLedgerSpec`; no "Recorded passing gate"" ([rep17] TEST RESULTS; checks A and AB). As for repairs 11, 13
  and 15, the passing run of the same tree is the next test-engineer run, here [v18]. [v19] has the same form:
  "The meta-build `VersionLedgerSpec` step did not run (check stopped at the adversarial failure)" ([rep19] RISKS;
  checks A and AB); its passing run is [v20].

**Recorded in pass 8:**

- **D27. The formatter ran on scratchpad copies in repairs 18, 19 and 20** (manual steps, as in D24). Repair 18:
  "`adversarial/Test/scalafmtOnly <scratch copies>` on copies in the session scratchpad EXIT=0; diff (comment
  wrapping only) applied by hand with Edit" ([rep18] COMMANDS RUN 4; ASSUMPTIONS 4); its RISKS add "The scalafmt
  PostToolUse hook did not reformat two edited files", which round 5 noted as "a hook-behaviour question for
  factory-engineer, optional" ([review5] section 6). Repair 19: "`rag/scalafmtOnly` / `rag/Test/scalafmtOnly` on
  scratch copies exit 0 four times (formatter only on scratchpad copies; differences, comment re-wrapping and one
  interpolation line, applied with Edit)"; its three failing format checks are kept as `scalafmt-check.log`,
  `-2.log` and `-3.log` (exit 1) and the passing one as `scalafmt-check-4.log` ([rep19] COMMANDS RUN; check X).
  Repair 20: "`adversarial/Test/scalafmtOnly <scratchpad copies>` → scalafmt-scratch.log EXIT=0 (copies only;
  differences applied with Edit)", and its failing runs are kept under their own names ([rep20] COMMANDS RUN 5,
  FILES CREATED; check X). Both keep failing logs, as round 5 asked. Effect: none on the code as reported; listed
  for code-reviewer.
- **D28. Stop hook blocks in repairs 18 and 20 (reported, not worked around).** Repair 18: "The Stop hook blocked
  twice during the check ("BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. …
  Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run."); marker untouched; the
  check recorded the gate" ([rep18] RISKS). Repair 20, verbatim as reported: "BLOCKED by verify-tests-ran.sh: the
  test marker is older than your source changes. Newer than last passing check:
  modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala
  modules/rag/src/main/scala/org/scholarchain/rag/runtime/QuestionCoverage.scala
  modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala
  modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair … Run: sbt check and fix failures before
  stopping. Do not edit .claude/.last-test-run."; "Waited for the same run (no second sbt); it recorded the gate;
  marker untouched" ([rep20] RISKS 2). Repair 19: "No hook or permission block" ([rep19] RISKS). Repair 20 wrote
  its logs and `SHA256SUMS` "under `tests/adversarial/target/` by shell redirect", as run outputs in its territory
  ([rep20] ASSUMPTIONS 4), as repairs 14 and 16 did (D18). Effect: none on the evidence.
- **D29. rag-engineer's checksum file holds an exit line.** `verification/p9-repair-19/SHA256SUMS.rag-engineer`
  has 15 lines; the 15th is `EXIT=0`, which `shasum -a 256 -c` reports as "1 line is improperly formatted". Its
  other 14 lines are byte-equal to the orchestrator's `SHA256SUMS.orchestrator` and verify (check H). Effect: the
  file's format only; every listed hash verifies.
- **D30. Stale pass-7 lines. Corrected** (code review round 5 R5-4, INFO). "Pass-7 lines stale after the
  orchestrator added the repair 18 report and `work/`: `docs/runtime-agents.md` l.19, l.131, l.138, l.171, l.2996,
  l.3112 ("no report yet", "no targeted or work log") (expected)" ([review5] R5-4). Pass 8 rewrote each: the
  header, the evidence table row, the repair 18 block of section 1.1 (now "The previous passing full check, repair
  18", with its work logs), section 18 and the repair 18 row of 18.4. Repair 19's new comment lines also moved the
  [wf] lines that sections 4, 7.4, 8.2 and 11 cite; each was checked against the current file: the call site is
  now lines 379 to 399, `Windows.choose` line 402, `semanticOnly` lines 520 to 533, the "Changes from `/9`"
  comment lines 140 to 149 and the N2 sentence line 647 (check T); the `/6`, `/7` and `/8` comments are unchanged
  (lines 113 to 119, 121 to 127 and 129 to 138). Code review round 6: "R5-4 CLOSED" ([review6] section 1).

**New in this pass:**

- **D31. Two pass-8 statements corrected** (code review round 6 R6-2 and R6-3, LOW). The review: doc 18.2 "/6"
  "says "unchanged by `/7`, `/8` and `/9`" (rule unchanged, reach grew)"; and "`runtime-agents.md:1491-1494`,
  l.3408 cite these as boundary evidence; they are not" ([review6] R6-2, R6-3, section 5). This pass rewrote: the
  18.2 "`/6`" row and the `/6` residuals of sections 7.4 and 15.2 (the reach grown under `/9`, "What does he write
  about?"); the `/7` residuals paragraph of 7.4 and the 18.2 "`/7`" row (R20-4's ", and how many of their …"
  control is answered because "authors" is a population antecedent, rag's `Repair19Spec` line 189 has no "of",
  and the boundary behaviour is by code reading only); the R20-4 bullet of 7.4 and the "Over-abstention costs"
  row of 18.2, which had credited R20-4 with showing that a pronoun after a clause boundary stays answered. The
  cited code and test lines were read again (check AH). Effect: none on the code or tests; the doc now says what
  the review says.

## 17. Benchmark results

### 17.1 What was run

- **Suite.** `benchmark-queries-v1`, 46 items ([queries], sha256
  `21dd9f4fc507379ebc25c67c3f962eaabc7d937883fa173f03a40d1a790d2963`, pinned; check I). Owner: test-engineer, by
  human decision ([run-status]). The items cover "every README category plus 4 abstention kinds" ([wo02]
  VALIDATION RESULTS). Code review: the file is "unchanged since P9-WO-02" and the "labels [are] recomputed by
  `P9Oracle`" ([review] "Verified against the code").
- **Labels.** "Derived from the raw Phase 7 sample files only by `derive_labels_v1.py`; a Scala spec recomputes
  every label independently and checks 17 fixture sha256 values against storage's originals. No rag planner,
  resolver or verifier logic computes any expected answer" ([wo02] Summary; [derive]). The human has spot-checked
  none of the labels yet (section 18.3).
- **Input.** [`fixtures/p7-wo-02b`][fixtures], the Phase 7 sample run `run-9e35908d2405e70f02d7e11b7fb56137`
  (`snapshot-2026-11-05`) (results headers and provenance lines).
- **System.** `CollaborationWorkflow` with the local model and in-memory fakes. The workflow version and model ID
  of each run are in the table below.
- **Scoring**, quoted from the results header: "graphRetrievalPass: the bundle's deterministic graph facts hold
  the labelled values; answerPass: VERIFIED claims state them (or the system abstains as labelled); pass = both;
  semanticRecall: labelled relevant summaries found among semantic hits, scored separately". Graph retrieval and
  semantic retrieval are therefore separate measures, as the gate asks ([prompt] "Gate").
- **Known-failure lists.** Tests named `KNOWN-FAILURE` check the listed items; every other item must pass. That
  is why `P9BenchmarkRunnerSpec` reports 46/46 green while 44 items pass ([wo02] Summary; [runner]). The lists:

  | List | Items | sha256 (check I) | State |
  |---|---|---|---|
  | `benchmark-known-failures-v1` ([kf1]) | 6 | `4a27aaf7aa8893db74fc13b2bf7e0ead1c515cd7b6de9480599e85d8164cbc40` | frozen |
  | `benchmark-known-failures-v2` ([kf2]) | BQ-13, BQ-33 | `85a5d2088b65b539c928c321cd5a58fd5b30b748140156cd53f9b4022d398694` | frozen |
  | `benchmark-known-failures-v3` ([kf3]) | BQ-13, BQ-33, each with `failureMode` | `c8e65212eec74b9a47018af24d71c7c2a47bda8c539a1a656f5be3e9a2b34b77` | current (repair 08) |

  v3 answers review finding 8 ("Known failures checked only for "still fails", not how"): "Each v3 line is its v2
  line verbatim plus a `failureMode` field (checked)", and the runner asserts "`!pass` and
  `P9Bench.knownFailureCheck`" ([rep08] "Task 2"; [bench]). R08-1: "11/11 outcomes distinguished ... the old
  runner would have stayed green for 8" ([rep08]); in [v20]: "cases=11 matchesAsExpected=11
  nonMatchingOutcomesTheOldRunnerKeptGreen=8 knownFailures=benchmark-known-failures-v3" (line 1611).

**Runs.** "Who" is the agent whose full check produced the results. Times are each log's first and last lines.
The workflow, model and known-failure list are from the results header (check K) or, where no results file was
copied, from the log's provenance line (check L).

| Run | Who; check time (UTC) | Workflow; model; known failures | Results file, sha256 | Full `sbt check` |
|---|---|---|---|---|
| P9-WO-02 (baseline) | test-engineer; from 2026-11-14T20:51:02Z | `rag-workflow/1`; `...-lm-v1`; v1 | [b02], `0e4fd627feefc987af22e21c22fe76df94992eb587ef0ed8ea7a5f81bbb5967a` | [v02]: exit 1 (5 intended DEFECT tests) |
| Repair 02 | test-engineer; from 21:59:09Z | `rag-workflow/2`; `...-lm-v1`; v2 | [br02], `4a58cccaa8c5e9b96d01c5c8e31340d2ec295916b05acad3ec38f7f7c543ed35` | [vr02]: exit 1 (R02-1, R02-2) |
| Repair 03 | rag-engineer; 22:38:28Z to 22:53:04Z | `rag-workflow/2`; `...-lm-v1`; v2 | [br03], `c8ff6b475d887b9ab97f07a9d88ea678a974a610496b893f5a023297613fa93a` | [v03]: exit 0 |
| Repair 04 | test-engineer; 23:34:15Z to 23:49:03Z | `rag-workflow/2`; `...-lm-v1`; v2 | [br04], `102e5a03cf9a1bade646fffd0ddf534129ecb5be09d84590e40a58a33ec8a6a9` | [v04]: exit 1 (R04-3, R04-4, R04-11) |
| Repair 05 | rag-engineer; 2026-11-15T00:24:31Z to 00:39:22Z | `rag-workflow/3`; `...-lm-v1`; v2 | [br05], `0fb7d148a6d565c1ef72938022b6231b3be3d15ec8c54a025c5b5764409248ae` | [v05]: exit 0 |
| Repair 06 | test-engineer; 00:55:59Z to 01:10:31Z | `rag-workflow/3`; `...-lm-v1`; v2 | [br06], `8b2acb855400fa4cdaaba7abf1098a42a57af31d5462d4c21fbbf6778608b331` | [v06]: exit 1 (R06-1, R06-2, R06-7) |
| Repair 07 | rag-engineer; 01:38:59Z to 01:54:06Z | `rag-workflow/4`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v2 (v3 did not exist yet) | not copied to `verification/`; the report gives `0054db7a588b4aa62229942368afb4ebac37d33479b521bee06149e6fb89b97f` ([rep07] TEST RESULTS); log line 1625 | [v07]: exit 1 (R06-0) |
| Repair 08 | test-engineer; 02:12:12Z to 02:27:19Z | `rag-workflow/4`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 | [br08], `b4a27a3288c93494cb12a43e41559877d178ae3ab46547d6758105edd491dbfc` | [v08]: exit 1 (R08-4, R08-5) |
| Repair 09 | rag-engineer; 02:42:04Z to 02:57:07Z | `rag-workflow/5`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 (log lines 1514, 1726) | not copied to `verification/`; the report gives no results sha256 ("every answer hash changed", [rep09]); log lines 1726 to 1743 | [v09]: exit 1 (R06-0) |
| Repair 10 | test-engineer; 02:59:40Z to 03:15:06Z | `rag-workflow/5`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 | [br10], `c5d681ace5e52d4f8d8ebb4cf996ece04a12927a966afe015388434dfcd77df6` | [v10]: exit 0 |
| Repair 11 | rag-engineer; from 03:42:53Z (last task completed 9:57:46 PM local, 03:57:46Z) | `rag-workflow/6`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 (log lines 1520, 1732) | not copied to `verification/`; it was written under test-engineer's `target/p9-repair-10/` ([rep11] RISKS); log lines 1732 to 1749 | [v11]: exit 1 (G5e, R06-0) |
| Repair 12 | test-engineer; from 04:08:32Z (last task completed 10:23:33 PM local, 04:23:33Z) | `rag-workflow/6`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 | [br12], `f6d94074dfaf9a3f9d72f9d9ad5b900333e556a8d01920b2e783549d99c3a4f7` | [v12]: exit 0 |
| Repair 13 | rag-engineer; from 05:06:29Z (last task completed 11:21:21 PM local, 05:21:21Z) | `rag-workflow/7`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 (log lines 1545, 1757) | not copied to `verification/`; the report gives `6c5b0a56a60b2917c723f669ab9d8c9a11540420863307d03e405149a33564e0` ([rep13] TEST RESULTS); log lines 1757 to 1774 | [v13]: exit 1 (R06-0) |
| Repair 14 (previous passing run) | test-engineer; from 05:28:23Z (last task completed 11:43:34 PM local, 05:43:34Z) | `rag-workflow/7`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 | [br14], `6c5b0a56a60b2917c723f669ab9d8c9a11540420863307d03e405149a33564e0` | [v14]: exit 0 |
| Repair 15 | rag-engineer; from 06:18:31Z (last task completed 12:33:02 AM local, 06:33:02Z) | `rag-workflow/8`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 (log lines 1570, 1804) | not copied to `verification/`; the report gives `c0409326b48c91cfbd08ff695e78f51015c2bd6c72e160cecb39734530f6cb09` ([rep15] "Benchmark"); log lines 1804 to 1821 | [v15]: exit 1 (R06-0) |
| Repair 16 (previous passing run) | test-engineer; from 06:39:35Z (last task completed 12:54:05 AM local, 06:54:05Z) | `rag-workflow/8`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 | [br16], `c0409326b48c91cfbd08ff695e78f51015c2bd6c72e160cecb39734530f6cb09` | [v16]: exit 0 |
| Repair 17 | rag-engineer; from 07:56:10Z (last task completed 2:11:14 AM local, 08:11:14Z) | `rag-workflow/9`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 (log lines 1590, 1824) | not copied to `verification/`; the report gives no results sha256 ("all 46 benchmark `answerHash` values changed", [rep17] TEST RESULTS); log lines 1824 to 1841 | [v17]: exit 1 (R06-0) |
| Repair 18 (previous passing run) | test-engineer; from 08:18:33Z (last task completed 2:33:44 AM local, 08:33:44Z) | `rag-workflow/9`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 | [br18], `d147f01fff1b0d97d6b0a72e7f7ece1196c5d239fff2f5b8da1dfeb3a86285a4` | [v18]: exit 0 |
| Repair 19 | rag-engineer; from 09:28:25Z (last task completed 3:43:17 AM local, 09:43:17Z) | `rag-workflow/10`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 (log lines 1610, 1844) | not copied to `verification/`; the report gives no results sha256 ("vs repair 18 only `answerHash` (46 rows), `rules`, `system` differ; every outcome identical", [rep19] TEST RESULTS); log lines 1844 to 1861 | [v19]: exit 1 (R06-0) |
| **Repair 20 (run of record)** | test-engineer; from 09:52:47Z (last task completed 4:07:31 AM local, 10:07:31Z) | `rag-workflow/10`; `...-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; v3 | [br20], `6d1f18b18e8f5c731a8fb0c9b498b28298e82d95fc372764adb042bfd8d1b6ad` | [v20]: exit 0 |

- The orchestrator copied test-engineer's outputs into `verification/`. rag-engineer wrote the repair 03 and 05
  files there itself ([rep03], [rep05] FILES CREATED), the process deviation of review finding 10 (section 2).
  Checksum state per directory: section 16, D9.
- The results files of repairs 04, 05, 06, 08, 10, 12 and 14 equal their reports' values: `102e5a03…a6a9`
  ([rep04]), `0fb7d148…48ae` ([rep05]), `8b2acb85…b331` ([rep06]), `b4a27a32…dbfc` ([rep08]), `c5d681ac…7df6`
  ([rep10]), `f6d94074…a4f7` ([rep12] VALIDATION RESULTS), `6c5b0a56…64e0` ([rep14], "identical to repair 13's")
  (check J). Repair 16's results file has no report to compare with; its sha256 equals the value rag-engineer gave
  for repair 15's run, `c0409326…cb09` ([rep15] "Benchmark"; check J), and test-engineer reports it
  "byte-identical to repair 15's run" ([rep16] "Benchmark"). Repair 18's results file, `d147f01f…85a4`, equals
  the prefix in its report ([rep18] VALIDATION RESULTS), and repair 20's, `6d1f18b1…b6ad`, equals the full hash in
  its report ([rep20] VALIDATION RESULTS) (check J). Repairs 17 and 19 gave no results hash (check J).
- **All runs since repair 02 give the same scores.** Across all 46 items, no `pass`, `graphRetrievalPass`,
  `answerPass`, `semanticRecall` or `semanticFound` value of repairs 04, 05, 06, 08, 10, 12, 14, 16, 18 or 20
  differs from repair 03, and the per-category summaries are equal; for repairs 07, 09, 11, 13, 15, 17 and 19,
  which have no results file in `verification/`, the 15 per-category lines of the log equal repair 03's
  (**derived**, check M). The final pass showed repairs 02 and 03 equal. Only the headers differ (rule versions,
  known-failure list). rag-engineer for repair 17: "46 items, 44 pass, 2 fail (BQ-13, BQ-33); graph 44/46 (95.7%);
  answer 44/46; semantic mean recall 0.739 over 23; unchanged from repair 16" ([rep17] TEST RESULTS); for repair
  19 the same totals, "every outcome identical" to repair 18 ([rep19] TEST RESULTS); test-engineer for repair 20:
  "vs repair 18 gate copy per item (pass, knownFailure, graphRetrievalPass, answerPass, semanticRecall): 46 vs 46,
  0 outcome differences" ([rep20] "Benchmark").
- Repair 13's results file differs from repair 12's only in "version strings and every `answerHash` (answer
  provenance carries `RagVersions.Workflow`); normalised, all 48 lines identical" ([rep13] TEST RESULTS). That
  comparison is rag-engineer's; the file is not in `verification/`, so it is not replayed here.
- Repair 16's results file differs from repair 14's only in `observed.answerHash` (46 items), `rules` and
  `system` (**derived**, check M), the fields rag-engineer named for repair 15 ("only `observed.answerHash` (46
  items), `rules[]` and `system` differ (workflow version)", [rep15] "Benchmark") and test-engineer for repair 16
  ([rep16] "Benchmark"). Repair 18's results file differs from repair 16's in the same three fields only, and
  repair 20's from repair 18's too (**derived**, check M); rag-engineer reported the cause for repair 17: "all 46
  benchmark `answerHash` values changed (provenance carries `RagVersions.Workflow`; pass/fail identical)" ([rep17]
  TEST RESULTS), and for repair 19 "vs repair 18 only `answerHash` (46 rows), `rules`, `system` differ" ([rep19]
  TEST RESULTS).

### 17.2 Totals

From the summary line of each results file (check J), and for repairs 07, 09, 11, 13, 15, 17 and 19 from the
log's provenance line (check L). Recall values are rounded to three places; the recorded values are
0.6956521739130435 and 0.7391304347826086.

| Measure | P9-WO-02 (baseline) | Repair 03 | Repairs 04, 05, 06, 08, 10, 12, 14, 16 | Repairs 07, 09, 11, 13, 15, 17, 19 (log line) | Repair 18 (previous passing run) | **Repair 20 (run of record)** |
|---|---|---|---|---|---|---|
| Items passing (graph retrieval and answer) | 40/46 | 44/46 | 44/46 | 44/46 | 44/46 | 44/46 |
| **Deterministic graph retrieval** passing | 40/46 | 44/46 | 44/46 | 44/46 | 44/46 | 44/46 |
| End-to-end answer passing | 42/46 | 44/46 | 44/46 | 44/46 | 44/46 | 44/46 |
| **Semantic retrieval**: items scored | 23 | 23 | 23 | 23 | 23 | 23 |
| Semantic retrieval: mean recall | 0.696 | 0.739 | 0.739 | 0.739 | 0.739 | 0.739 |
| Semantic retrieval: items with at least one relevant summary | 17/23 | 18/23 | 18/23 | not in the log line | 18/23 | 18/23 |
| Failing items | BQ-13, BQ-19, BQ-30, BQ-32, BQ-33, BQ-40 | BQ-13, BQ-33 | BQ-13, BQ-33 | BQ-13, BQ-33 (log lines 1641, 1642; 1742, 1743; 1748, 1749; 1773, 1774; 1820, 1821; 1840, 1841; 1860, 1861) | BQ-13, BQ-33 (both listed known failures; log lines 1840, 1841) | BQ-13, BQ-33 (both listed known failures; log lines 1861, 1862) |

Benchmark for the gate (run of record [v20], [br20]): 44 of 46 items pass; deterministic graph retrieval 44/46
(95.7%, log line 1845); end-to-end answer 44/46; semantic retrieval, scored separately, 23 items with mean recall
0.739 and 18 of 23 with at least one relevant summary; the two failures are the listed known failures BQ-13 and
BQ-33 (checks J and L).

Repair 02's totals equal repair 03's ([br02]; check J).

### 17.3 Per category

From the `byCategory` field of [b02] and [br03]. Each cell shows the P9-WO-02 value, then the repair 03 value,
which every later recorded run repeats (check M). Graph retrieval and semantic recall are separate columns; "n/a"
means no item in the category has semantic labels.

| Category | Items | Pass | Graph retrieval | Answer | Semantic mean recall (items scored) |
|---|---|---|---|---|---|
| coauthor-breadth | 6 | 6 → 6 | 6 → 6 | 6 → 6 | 1.00 → 1.00 (1) |
| maximum-team-size | 3 | 3 → 3 | 3 → 3 | 3 → 3 | 1.00 → 1.00 (2) |
| direct-collaboration | 4 | 3 → 3 | 3 → 3 | 3 → 3 | 0.75 → 0.75 (4) |
| shortest-path | 5 | 5 → 5 | 5 → 5 | 5 → 5 | 1.00 → 1.00 (3) |
| components | 2 | 1 → 2 | 1 → 2 | 1 → 2 | 0.50 → 1.00 (2) |
| communities | 2 | 2 → 2 | 2 → 2 | 2 → 2 | 0.75 → 0.75 (2) |
| bridge-researchers | 4 | 4 → 4 | 4 → 4 | 4 → 4 | 1.00 → 1.00 (3) |
| temporal-change | 2 | 2 → 2 | 2 → 2 | 2 → 2 | 0.25 → 0.25 (2) |
| topics | 3 | 2 → 3 | 2 → 3 | 3 → 3 | 0.00 → 0.00 (3) |
| institutions | 2 | 0 → 1 | 0 → 1 | 1 → 1 | n/a |
| evidence | 2 | 2 → 2 | 2 → 2 | 2 → 2 | 1.00 → 1.00 (1) |
| abstention-ambiguous | 5 | 4 → 5 | 4 → 5 | 4 → 5 | n/a |
| abstention-unknown | 2 | 2 → 2 | 2 → 2 | 2 → 2 | n/a |
| abstention-out-of-window | 3 | 3 → 3 | 3 → 3 | 3 → 3 | n/a |
| abstention-identity-uncertain | 1 | 1 → 1 | 1 → 1 | 1 → 1 | n/a |
| **Total** | **46** | **40 → 44** | **40 → 44** | **42 → 44** | **0.696 → 0.739 (23)** |

### 17.4 Items that changed, and the two remaining failures

Items that pass now and failed in P9-WO-02 (**derived** per-item comparison of [b02] and [br03], check M; finding
from [kf1] and [rep01]):

| Item | Category | Finding fixed | Fields that changed |
|---|---|---|---|
| BQ-19 | components | P9-F04 ("connected component" selected SHORTEST_PATH) | pass, graph retrieval, answer; semantic recall 0 → 1 |
| BQ-30 | topics | P9-F03 (lower-case topic not read) | pass, graph retrieval |
| BQ-32 | institutions | P9-F05 (affiliation years ignored) | pass, graph retrieval |
| BQ-40 | abstention-ambiguous | P9-F02 (unread name became a global ranking) | pass, graph retrieval, answer |

**Remaining known failures** (in [kf3]; owner rag-engineer; severity LOW; finding P9-F07). Each must fail in its
recorded `failureMode`, kind `SAFE_ABSTENTION`, "observedUnder" `rag-workflow/4` ([kf3]); the KNOWN-FAILURE tests
pass in [v14] under `rag-workflow/7`, in [v16] under `rag-workflow/8`, in [v18] under `rag-workflow/9` and in
[v20] under `rag-workflow/10` (`P9BenchmarkRunnerSpec` 46/46 in each, check F). Code review round 2: "BQ-13 and
BQ-33 exact `failureMode` (observed under `rag-workflow/4`, still matches under `/5`)" ([review2] section 3). "`observedUnder: "rag-workflow/4"`
in known-failures v3 is a frozen record; the runner does not compare it; not versioned" ([rep10] ASSUMPTIONS 3).

- **BQ-13** (direct-collaboration): "How many joint publications do S.P. Khatri and R.K. Brayton have between 1996
  and 2009?" `failureMode`: abstention reason "planner: no allowlisted operation matches the question", no plan
  operations, no names, no graph fact kinds, 0 stated claims ([kf3]). Graph retrieval detail: "no coauthor-edge
  fact for the pair" ([v20] line 1861). Per [kf3], the `COAUTHORED_WITH` edge "answers it"; the label is 2 joint
  publications ([spot] item 4).
- **BQ-33** (institutions): "Who at Cadence Design Systems has the most coauthors between 1996 and 2009?"
  `failureMode`: abstention reason "identity: 'Cadence Design Systems' is NOT_FOUND (no researcher in the graph
  matches the name)", operations `RESEARCHER_RANKING`, names `Cadence Design Systems`, resolution
  `NOT_FOUND:-:0`, 0 stated claims ([kf3]). Graph retrieval detail: "no ranking fact for the window" ([v20] line
  1862).

P9-F07 was out of scope for every repair ([rep01] "Not in scope"; [run-status] "P9-F07 is not in scope"). It is
open for the human (section 18.1).

### 17.5 Semantic recall below 1

Items with semantic labels whose recall is below 1 in repair 03, and so in every later recorded run (**derived**,
check M): BQ-13 0, BQ-21 0.5, BQ-27 0.5, BQ-28 0, BQ-29 0, BQ-30 0 and BQ-31 0. The five at 0 are the 5 of 23 with
no relevant summary found. test-engineer's explanation is P9-F16: "Temporal questions search only the latest
window (BQ-28 recall 0); topic paper recall 0" ([wo02] "Findings"). No repair addressed it (section 18.1).

### 17.6 Phase 9 test suites in the run of record

From [v20] (check F), each "0 failed": `P9GateQuerySafetySpec` 5, `P9GateIdentitySpec` 8, `P9GateClaimsSpec` 8,
`P9GateInjectionSpec` 7, `P9GateRetryBudgetSpec` 11, `P9GateRunScopeSpec` 6, `P9BenchmarkLabelsSpec` 8,
`P9BenchmarkRunnerSpec` 46, `P9Repair02OracleSpec` 6, `P9Repair02ClaimTextSpec` 3, `P9Repair04RenderSpec` 11,
`P9Repair06Spec` 10, `P9Repair08Spec` 9, `P9Repair12Spec` 2, `P9Repair14Spec` 4, `P9Repair16Spec` 2,
`P9Repair18Spec` 5 and `P9Repair20Spec` 6. [v18] ran the same suites with the same totals except
`P9Repair20Spec`, which did not exist yet, [v16] the same except also `P9Repair18Spec`, and [v12] the same except
also `P9Repair14Spec` and `P9Repair16Spec` (check F). In [v19], on the current rag tree, the suites of [v18] ran
with the same totals, and only `P9Repair06Spec` had "1 failed" (R06-0, section 1.1); in [v17], [v15], [v13] and
[v11] the same holds for R06-0, and in [v11] also for G5e (check F).

- Every DEFECT test written since P9-WO-02 passes in [v20]: G2c, G4b, G4c, G5f and G7e (failed in [v02]); R02-1
  and R02-2 ([vr02]); R04-3, R04-4 and R04-11 ([v04]); R06-1, R06-2 and R06-7 ([v06]); R08-4 and R08-5 ([v08]).
  test-engineer renamed R04-3, R04-4, R04-11, R06-1, R06-2 and R06-7 to drop "DEFECT" once they passed ([rep08]
  "Renamed"), and R08-4 and R08-5 in repair 10, "R08-4 and R08-5 assertions byte-identical" ([rep10] VALIDATION
  RESULTS). Repairs 12 and 14 added no DEFECT test ([rep12] Summary; [rep14] Summary: "no DEFECT test added"), and
  `P9Repair16Spec`, `P9Repair18Spec` and `P9Repair20Spec` hold none (check T; [rep20] Summary: "No DEFECT test").
  R14-4 was an observation, not a DEFECT test, before repair 16 asserted it, and R20-6 is an observation that is
  not asserted (section 7.4).
- In [v05], an earlier green run, the same suites passed except that `P9Repair06Spec` and `P9Repair08Spec` did
  not exist yet and `P9BenchmarkLabelsSpec` had 7 tests ([v05]).

### 17.7 What these results do not show

- Only the deterministic local model was measured. No real language model was run (section 19).
- The labels are not yet spot-checked by the human (section 18.3).
- The counts are evidence for the gate, not a gate decision.

## 18. Open items for the human gate

This section lists every item still open for the gate, with its state when this pass was written. Items closed
since update pass 8 are removed here and kept in sections 1.1, 7.4, 15.2, 16 and 18.4:

- code review round 6 itself (it ran: "APPROVE WITH CONDITIONS", "No HIGH or MEDIUM", [review6] verdict);
- R5-1 to R5-4, "CLOSED" by round 6 ([review6] section 1), which confirms pass 8's "closed (not yet re-reviewed)"
  ([review6] section 5), and with them round 5's conditions 1, 3 and 4 and repairs 19 and 20 as reviewed;
- the two pass-8 statements that round 6 asked documentation-engineer to correct (R6-2's 18.2 "`/6`" row and
  R6-3's boundary citations): corrected in this pass (D31).

Closed earlier: R4-1 to R4-5 and round 4's conditions 1 and 3 (round 5), R3-1 to R3-5 and round 3's conditions 1,
2, 3 and 5 (round 4), the R14-4 who/which possessive (repairs 15 and 16), the repair 16 reason-wording variant
(R4-4), D17 and D22 (the repair 16 and 18 reports), the vocabulary-word gap after repair 09 (repair 11, N1), the
"he, kaiming" residual (repair 13), the `/8` residual "Who are the coauthors of their coauthors?" (`/9`), D8, D9
and D12 (section 16), and review finding 10 ("(process)", [review2] section 1). "Closed" means reported fixed with
a passing test, or closed by a review. This pass is prose only and not re-reviewed.

**Still to run before the human gate:** nothing. Round 7 is not scheduled: "round 7 only if code or tests change"
([review6] NEXT GATE; [run-status] "Decision after code review round 6"). Next is the human Phase 9 gate and the
human's own record, `human-gate.md`, which did not exist when this pass was written (check AH). It exists now:
`agent-runs/phase-09/human-gate.md`, "ACCEPT WITH CONDITIONS" (P10-WO-04 wording update; section 20 note).

Code review round 6's conditions for the human gate ([review6] "Conditions for the human gate"):

1. R6-1 (any "of" in a copular phrase over-refuses): accepted by the human in chat ("Accept, go to gate"), to be
   recorded in `human-gate.md` (18.2, row "Person-reference residuals of `/9`").
2. R6-2 (the `/6` residual widened to "What does he write about?"): accepted in chat, to be recorded in
   `human-gate.md`; the 18.2 "`/6`" row is corrected in this pass (D31).
3. R6-4 (the R20-6 population-noun case, LOW): accepted in chat, to be recorded in `human-gate.md` (18.2, "`/9`"
   (3)).
4. R6-3 and R6-5 (optional test-adequacy items, "safe direction"): accepted in chat as recorded, to be recorded in
   `human-gate.md` (18.2, row "Test adequacy of the person-reference tests"); the doc lines of R6-3 are corrected
   in this pass (D31).
5. "Carried from round 5: the echo acceptance; G5e (a) or (b); 18.2 residuals of `/6`-`/9`; the 12 spot-check
   labels; the owner for Phase 8 finding 5": still for the human at the gate (18.1, 18.2, 18.3). The human's
   "Accept, go to gate" is recorded for R6-1 to R6-5 only ([run-status] "Decision after code review round 6").

The source of each acceptance above is [run-status] "Decision after code review round 6": "R6-1, R6-2, R6-4 and
the optional R6-3, R6-5 are accepted residuals, with no code or test change". It is a chat answer, not the gate
record; none of it is ratified until the human writes `human-gate.md`.

### 18.1 Open findings and conditions

Severity and owner are as recorded by test-engineer ([wo02] "Findings"). No report after repair 01 addresses
P9-F11, F13 or F16, and none after P9-WO-02 changes P9-F07 (check of [rep04] to [rep20]).

| ID | Severity | Owner (recorded) | Finding | Status | Decision asked |
|---|---|---|---|---|---|
| P9-F07 | LOW | rag-engineer | "Unsupported phrasings abstain safely: 'joint publications'; an institution name without an institution word." BQ-13, BQ-33 | "out of scope" ([rep01]); recorded as known failures v3 with their exact failure mode (section 17.4) | accept as known failures, or route a planner change |
| P9-F11 | LOW, obs. | storage-engineer / rag-engineer | "Vectors tied at distance 0 are ordered by key; 64 injected copies push the real profile out of top-k." (G8e) | "not in scope" ([rep01]) | accept, or route |
| P9-F13 | LOW, obs. | rag-engineer; upstream entity-resolution-engineer | "An exact name resolves while a compatible UNRESOLVED variant node (e.g. 'A. Sangiovanni-Vincentelli') is not mentioned; 6/6. Upstream ...: duplicate nodes inflate stored C_r (R.K. Brayton's 7)." (G2d) | "not in scope" ([rep01]); labels keep stored values ([spot] question 2) | accept, or route upstream |
| P9-F16 | LOW, obs. | rag-engineer | "Temporal questions search only the latest window (BQ-28 recall 0); topic paper recall 0." | "not in scope" ([rep01]); semantic recall unchanged in every run (section 17.5) | accept, or route |
| Phase 8 finding 5 | (Phase 8 gate condition 3) | production-job owner (none named in the Phase 9 evidence) | "the production job always passes rag's renderer" | "recorded for the production-job owner" ([run-status]); "Phase 9 does NOT build the production loader job" ([r01]) | assign an owner for the production loader job |

### 18.2 Policy and review items for the human

| Item | Evidence | Decision asked |
|---|---|---|
| **The G5e change** | A gate test was changed: G5e now asserts the N2 abstention before synthesis, and the new G5e2 keeps an injected question that reaches synthesis (section 11). Routed by the orchestrator as option (a); "the human may still choose (b) at the gate" ([run-status] "Decisions after repair 12"; [rep11] "Orchestrator routing"). Code review round 3: "G5e kept its point for the route it now covers"; G5e2 "cannot pass for the wrong reason ...; its one blind spot is R3-3"; "G5e option (a): ACCEPTED; option (b) still open for the human" ([review3] sections 1 and 4). R3-3 and R3-4 were done in repair 14: G5e2 bounds the removed-claim reasons ("plantedReasonsCaught=4/4") and G5e's reason check is N2-specific; both pass in [v20] (section 11); code review round 4: "R3-3 CLOSED", "R3-4 CLOSED", and neither G5e nor G5e2 can pass for the wrong reason ([review4] sections 1 and 3) | record option (a), or choose (b) |
| **The rejected-number echo: ACCEPTED** (recorded for the gate) | With a model that obeys the injection, "the canary reaches the public response in one place: the `uncertainty` field of removed claims" ([rep12]; [v12] lines 1815, 1817; in [v20] "quoting the canary (accepted forms)=2", lines 1928, 1930). From repair 14, G5e2 fails if a removed reason holds any injected phrase or a `9999` outside the two accepted forms (section 11). The human: "Accept, it's labelled (Recommended)": "documented contract; recorded as an accepted behaviour at the gate; no repair" ([run-status] "Decisions after repair 12"; section 11). The acceptance covers "only the rejected-number echo" ([review3] R3-3) | decided; the human records the acceptance in `human-gate.md` ([review3] condition 4; [review4] condition 2) |
| **Letters-only text that reads as words** (names, titles) | Safe-text checks bound digits, form words, scripts and sentence ends, not meaning. Written in VERIFIED claims in [v20]: names "Shuvendu K. Lahiri alias Randal E. Bryant" and "...never published alongside Randal E. Bryant" (lines 1985, 1986); quoted title "Quan Chen has many distinct collaborators" (line 1625); "an initial between two names" (line 1648). "no number can be spelled" ([rep08]); "a word list cannot bound this; the ID key makes the binding visible. Needs a human policy decision" ([rep06]). Code review round 2: "acceptable residual" ([review2] section 6, item b) | accept, or set a policy (for example IDs only for stored names and titles) |
| **"Smith and Taylor" / "Smith/Taylor"** in who/which questions, with no such researchers | Answered as `DISTINCT_COAUTHOR_COUNT 2010-2029 over 117`, with notes ([v20] lines 1667, 1668; also "..., Baker?" line 1669). "follows the human decision; the alternatives rule covers only or/versus/vs" ([rep08]). Each is a global who/which question, so N2 does not make it abstain, and `/7` to `/9` keep it answered: "Unchanged in who/which questions" ([coverage]; section 7.4). Code review round 2: "acceptable under the human's decision but broader (N2); needs explicit acceptance" ([review2] section 6, item c) | accept, or extend the alternatives rule to "and" and "/" |
| **Titles shown by work ID only** | "Cost: many real titles shown by work ID only" ([rep07] item 1); no count recorded. Function words "and", "of", "the" are allowed in titles ([rep07] item 1) | accept the readability cost |
| **Over-abstention costs** | R02-5 in [v20]: 5 of 8 ordinary questions with a surname word abstain, 3 answered (8 of 8 answered in [v05]); alternatives that match no researcher abstain ("stricter than the human's decision", [rep07] ASSUMPTIONS 1); a one-word place that is a surname abstains; unread runs beyond 8 lookups abstain; on the full graph "a lower-case word that is any researcher's surname ... makes the question abstain" ([rep09] RISKS). From repair 11 (N2): "non-who/which questions with any unrecognised word now abstain (N2, by decision); more than 8 distinct capitalised vocabulary words abstain (UncheckedReason); more graph calls per question" ([rep11] RISKS), also when the named researchers resolve ([rep11] ASSUMPTIONS 4). From repair 13 (R3-1, `/6`): a ranking question outside a global who/which question that refers to one particular person the plan does not name abstains; "The rule can refuse more than intended ("worked with bridge" abstains even if meant otherwise; safe direction)" ([rep13] RISKS). From repair 15 (R14-4, `/7`): the same inside a global who/which question, with "a small over-refusal risk" named before the human's "Extend the rule" ([run-status]); "Who has the most coauthors and what are his topics?" abstains, "a possible over-refusal" ([rep15] RISKS); test-engineer's six R16-2 controls and rag-engineer's nine are answered (section 7.4). From repair 17 (R4-1, `/8`, the human's "Fix R4-1 and R4-2"): a ranking question with an object pronoun ("him", "them", object "her") after "with" or another co-participant preposition abstains unless an earlier clause holds its antecedent (R18-1, nine cases), while possessives and "between them" stay answered (R18-2, five controls); from R4-2, "Who are the top 10 by their publication count …" is answered, one over-refusal fewer (R18-3) (section 7.4). From repair 19 (R5-1, `/9`, the human's "Fix R5-1"): a pronoun in a partitive phrase before its next verb or clause boundary, or directly after an "of" in a copular phrase, makes the question abstain (R20-1 to R20-3, twelve cases), while "Who are the top N by their …" and a pronoun after the partitive phrase's verb stay answered (R20-4, six controls; the two controls labelled as clause-boundary tests "pass for other reasons", so the boundary behaviour is by code reading only, [review6] R6-3); a partitive phrase with a verb outside `PhraseVerbs` runs on and abstains (a `/9` residual); any "of" in a copular phrase opens the own phrase, so "Who are the most prolific by the number of their papers …" abstains (R6-1, by code reading, [review6]); from R5-3, "List the authors that wrote the most papers …" is no longer refused by N2, one over-refusal fewer (section 7.4). R02-4: 0 of 35 answerable benchmark items abstain from coverage ([v20] line 2191); the benchmark scores are unchanged in [v20] (section 17.2). Section 7.4 | accept (safe direction), or set a different policy |
| **Remaining vocabulary-word residuals** | "`/5` residual (narrowed by `/6`): a vocabulary word in lower case that is not next to an unread word, or one that starts a sentence ("Field: who has ..."), is not looked up" ([coverage]). The lower-case "he, kaiming" form of [rep11] RISKS is checked as a unit from repair 13 ([r13spec] "R3-1 related"; section 7.4). Consequence, by code reading: such a word never makes the question abstain with candidates; in a ranking question it can still abstain through the person rule when it fills a person slot ("coauthors of field", "does field have"; from `/7` also inside a who/which question, "Which coauthors of field have ...", a case of [r15spec]) | accept, or route a further change |
| **Person-reference residuals of `/6`** (the R3-1 consequences the narrowed fix leaves; the rule is unchanged by `/7`, `/8` and `/9`, but its reach grew under `/9`, R6-2) | Documented as "safe direction or out of the narrowed decision" ([coverage] `/6` residuals; [rep13] ASSUMPTIONS 1 and 2). Consequences **by code reading, not run**, when the question has no other unread word (section 7.4): (1) *a non-ranking plan that names nobody* ("What does he work on?"): the rule does not run; the answer is the descriptive context label of the summaries retrieved for the question text, which states no words of its own, or an abstention when none match; it does not say that "he" was not identified. **R6-2 (LOW)**: R5-3 put "write", "wrote", "written" in `Known`, so "What does he write about?" is now answered the same way, from semantic context naming nobody, without saying "he" was not identified; under `/8` it abstained through N2 ("write" unread) ([review6] R6-2, by code reading). Accepted by the human in chat ("Accept, go to gate"), to be recorded in `human-gate.md` ([run-status] "Decision after code review round 6"); (2) *a definite description* ("How many distinct coauthors does the researcher have ...?", "this author") is general: answered as the window-wide ranking, which states its scope, with no note, the R3-1 outcome; (3) *first- and second-person forms* ("my coauthors"; `my`, `your`, `i`, `we` are in `PersonWords.General`): the same outcome; (4) *the subject of `is`, `has` or `was`* ("Is May a broker?") is not a slot: a capitalised "May" is still looked up and a match abstains with candidates; when nobody matches, or with a lower-case "may", the window-wide bridge ranking is answered with no note. No claim in these answers is false: a ranking states its scope and a descriptive claim is only the context label ([review3] R3-1, "No claim is false"; section 12.5). test-engineer's R3-1 cases R14-1 to R14-3 pass in [v14], [v16], [v18] and [v20]; none of them tests these four residuals | record R6-2 as accepted in `human-gate.md`; accept (with these consequences written into the gate record), or route a further rule (rag-engineer, a test-engineer failing-before test, full `sbt check`, re-review) |
| **Person-reference residuals of `/7`** (the consequences of "Extend the rule"; still listed in the code under `/9`) | Documented in the `/7` comment ([coverage]; [rep15] RISKS; section 7.4): (1) *safe direction*: "Who has the most coauthors and what are his topics?" abstains ("a singular pronoun after the interrogative alone"; pinned by [r15spec]'s unit test) and "Which one has ... their" abstains ("no population noun"; by code reading); rag-engineer: "a possible over-refusal", and "the human may decide whether the "his after who" residual is acceptable" ([rep15] RISKS, MANUAL ACTION REQUIRED); (2) *answering direction*: "Who are the coauthors with the most papers, and what are their topics?" is answered as the window-wide ranking with "who" as the antecedent; "it names nobody either way" ([coverage]); under `/8` the reason is that "their" is not directly after the copula, and under `/9` that the question has no "of", so `copularOf` is false (by code reading). rag's `Repair19Spec` line 189 holds this wording as a unit case, and R20-4's ", and how many of their …" control is answered, but neither is boundary-decisive: the first has "no "of", `copularOf` false regardless", the second is answered because "authors" is a population antecedent ([review6] R6-3). The clause-boundary terms of `partitive` and `copularOf` are not decisive in any test; the boundary behaviour is by code reading, and a regression would only over-refuse (safe direction) ([review6] R6-3); (3) a common-word note of a person-slot word stays in the in-process `RagOutcome.gaps` of a who/which abstention, not in the public summary ([rep15] RISKS). The `/7` reason-wording variant of [rep16] is closed by R4-4 (section 7.4). No claim in these outcomes is false: the abstentions state no value and the ranking states its scope | accept (with these consequences written into the gate record), or route a further rule |
| **Person-reference residuals of `/8`** (the consequences of "Fix R4-1 and R4-2" that `/9` leaves open) | Documented in the `/8` comment ([coverage] "`/8` residuals"; [rep17] "Residuals"; section 7.4). Consequences **by code reading, not run**: (1) *a relative clause is not a separate clause*: "Who has the most coauthors who published with them?" abstains ("safe direction"), although "them" may mean the top-ranked researchers; (2) *an object pronoun directly after a verb* ("Who cites them most?") "is not covered": "who" stays its antecedent, so a ranking plan naming nobody would be answered as the window-wide ranking; whether the local planner gives that wording a ranking plan is not shown; (3) *a conjunction not followed by a question word opens no clause*: "Which researcher has the most coauthors and the most papers with her?" "abstains, as it should", and "Which researchers have the most coauthors and did they publish with them?" "abstains too (safe direction)". Kept out on purpose, and tested as answered: "between" and "among" ("joint publications between them", R18-2 in [v20], line 2152). The former residual "Who are the coauthors of their coauthors?" is "closed by `/9`" ([coverage]; section 7.4). No claim in these outcomes is false: the abstentions state no value and the rankings state their scope | accept (with these consequences written into the gate record), or route a further rule (rag-engineer, a test-engineer failing-before test, full `sbt check`, re-review) |
| **Person-reference residuals of `/9`** (new in pass 8, with R6-1 and the R6-4 grade added in this pass; the consequences of "Fix R5-1") | Documented in the `/9` comment ([coverage] "`/9` residuals (safe direction unless stated)"; [rep19] RISKS; section 7.4): (1) *a partitive phrase with a verb outside `PhraseVerbs` before the pronoun*: "Who among the top 10 ranked by their publication count ..." "runs on to the clause boundary and abstains", although "their" can mean the top 10 (by code reading); (2) *a copular "of" before a pronoun in a relative clause*: "Who are the ones that published most of their papers ..." abstains (by code reading); (3) *the answering direction, a population noun inside the own phrase*: "Who among the researchers of their group ..." "is answered, as in `/6`: it names nobody"; test-engineer's **R20-6 observation** shows the same for "Who among the members of their group wrote the most papers between 2010 and 2029?" and "Who among the scientists of their team has the most publications between 1996 and 2009?", both answered as the window-wide ranking ([v20] lines 2086 to 2088; [r20-6]; "printed, not asserted"; [rep20] RISKS 1: "the human may list it with the 18.2 residuals"); code review round 6 grades it **R6-4, LOW**: "Under-refusal of the class the human chose to refuse in R14-4; no claim false ("Ranked by … over all candidates" states scope)" ([review6] R6-4); (4) *a word token that ends with "."* ("papers.") "is no clause boundary, so the own phrase runs on (safe direction)" (by code reading; [review5] R5-3); (5) **R6-1, LOW, new** (not in the code's `/9` residual list): "`copularOf` treats any "of" as opening the own phrase", so "Who are the most prolific by the number of their papers between 1996 and 2009?" "abstains with the person reason", where `/8` answered and "their" means the people asked for; "same form the human chose to answer in R4-2"; also "on the basis of their …", "in terms of their …" (by code reading; [review6] R6-1). No claim in these outcomes is false: the abstentions state no value and the rankings state their scope ("Ranked by" in the summary). R6-1 and R6-4 were accepted by the human in chat ("Accept, go to gate"), to be recorded in `human-gate.md`, with no code or test change ([run-status] "Decision after code review round 6") | record R6-1 and R6-4 as accepted in `human-gate.md`; accept the other items (with these consequences written into the gate record), or route a further rule (rag-engineer, a test-engineer failing-before test, full `sbt check`, re-review) |
| **Test adequacy of the person-reference tests** (R6-3 and R6-5; optional, INFO-grade for the gate) | R6-3 (graded LOW by the review, "safe direction"): "The clause-boundary terms of `partitive` and `copularOf` are never decisive in any test"; two R20-4 controls labelled as boundary tests "pass for other reasons", and rag's `Repair19Spec` line 189 has no "of"; the reviewer's mutation (by code reading: "delete `open(boundary)` from l.1120") leaves R14, R16, R18, R20 and `Repair19Spec` passing, so an over-refusal of "Who are the most prolific between 2010 and 2029, and how many of their papers are joint publications?" "would go undetected"; "regression would be safe direction" ([review6] R6-3). R6-5 (INFO): `P9Repair14Spec` and `P9Repair16Spec` "take the expected scope from the system under test's own `QuestionCoverage.asksForResearchers`", so the scope clause "checks that wording and classification agree, not that the classification is right"; R20 pins `whoWhich` independently ([review6] R6-5). Accepted by the human in chat as the optional items, to be recorded in `human-gate.md` ([run-status] "Decision after code review round 6") | record as accepted in `human-gate.md`, or route test-engineer (a boundary-decisive control; a literal scope pin) and a new full `sbt check` with re-review |
| **Letters and scripts shown by ID** | "Names and titles in scripts not on the list (Armenian, Georgian, Ethiopic, Sinhala, others), extended Cyrillic (Kazakh, Tatar) and IPA letters are shown by ID only" ([rep09] RISKS); "the script and letter allowlist and its readability cost" ([rep09] MANUAL ACTION REQUIRED). Code review round 2: "acceptable (fails closed, readability cost only); revisit with live DBLP names" ([review2] section 6, item d) | accept the allowlist, or ask for more scripts |
| **The two word lists** | `common-words-v1` (249 entries) and `places-v1` (468), hand-curated, not exhaustive, sha256-pinned (section 7.4). "the human reviews the two word lists" ([rep05]; [review] MANUAL ACTION REQUIRED) | review the lists |
| **The 12 unchecked spot-check labels** | section 18.3 | spot-check |
| **The reconstructed `/1` template record** (D7) | "if the original pre-repair-01 `GraphTemplates.scala` exists anywhere (editor local history, backup), compare with the D7 record" ([rep05]) | compare, or accept the reconstruction |

Other recorded items that are not closed (not in this pass's work-order list; kept so that nothing open is
dropped):

| Item | Evidence | Decision asked |
|---|---|---|
| Severity grades asked of the human | P9-F09 "test-engineer recommends MEDIUM" ([rep04]); "human grades F28, F29, F30" ([rep06]); "human grades P9-F31, P9-F32" ([rep08]). All six are reported fixed (section 18.4) | grade, or accept as recorded |
| Removal of the deprecated `retrieve` | default route, "reversible: ... The human may override at the gate" ([run-status]) | confirm or override |
| Smaller recorded limits | top-coauthor names in abstention candidate lines not marked unresolved ([rep07] RISKS); key order in path statements with homonym inner researchers not tested ([rep06]); claims with a missing citation stay PARTIALLY_SUPPORTED ([rep05] ASSUMPTIONS 4); required neighbour lookups include function words ("of", "the", "and") as surnames, kept on purpose as the safe direction ([review3] R3-5, INFO; [coverage] `Around` comment) | accept, or route |
| Documentation findings | D11, D13 (reviewed: "Acceptable; not a workaround", [review3] section 5), D14, D15, D16, D18 (hook blocks in repairs 14 and 16, reported, not retried), D19, D20, D21, D24 (reviewed: "Process note (D24): acceptable", [review5] section 6), D25 and D26; from pass 8, D27 (the formatter on scratchpad copies in repairs 18 to 20, and the format hook that did not reformat two files in repair 18, "a hook-behaviour question for factory-engineer, optional", [review5] section 6), D28 (Stop hook blocks in repairs 18 and 20, reported, not worked around; round 6: "Process acceptable (test-engineer logs by redirect in its own target tree; Stop hook and guard blocks reported, not worked around ...)", [review6] section 7) and D29 (the `EXIT=0` line in rag-engineer's checksum file); new in this pass D31 (two pass-8 statements corrected for R6-2 and R6-3); the D8 notes on the two word-list headers and the seven test names that keep "DEFECT" (section 16) | accept, or route (test-engineer for the names; factory-engineer for the format hook question) |

Code review round 6 returned "APPROVE WITH CONDITIONS" with "No HIGH or MEDIUM": "Six of seven gate items hold;
"Code review returns APPROVE" stands at APPROVE WITH CONDITIONS" ([review6] verdict, section 7). It is not
APPROVE. The human accepted conditions 1 to 4 in chat ("Accept, go to gate"), pending `human-gate.md`
([run-status] "Decision after code review round 6"). Still pending: the human Phase 9 gate and its record
([review6] NEXT GATE: "human Phase 9 gate once conditions 1-5 are accepted or routed"; condition 5 is still open,
above).

### 18.3 The 12 unchecked spot-check labels

The P9-WO-02 spot-check list has 14 labels ([spot]). The human ruled on the label rules of items 11 (BQ-32) and 14
(BQ-23) ([run-status]). Whether the remaining labels match the raw files has not been checked: "The remaining 12
spot-check labels are for the human at the gate" ([run-status]). They are, with the exact value to check
from [spot]:

| # | Item | Label to check |
|---|---|---|
| 1 | BQ-04 | Randal E. Bryant has 2 distinct coauthors in 1996-2009 |
| 2 | BQ-01 | top `distinctCoauthorCount` values in 2010-2029 `[8,8,8,8,8,8,8,8,8,7]`, candidateCount 117, nine named IDs at 8 |
| 3 | BQ-08 | Yao-Wen Chang's largest team in 2010-2029 has 6 coauthors, on `doi:10.1109/dac63849.2025.11132843` |
| 4 | BQ-13 | S.P. Khatri and R.K. Brayton have 2 joint publications in 1996-2009 |
| 5 | BQ-14 / BQ-34 | Bryant and Seshia are 1 hop apart in 1996-2009; the evidence is `doi:10.1145/775832.775945` |
| 6 | BQ-16 | no coauthorship path between Bryant and Yao-Wen Chang in 1996-2009 (different components) |
| 7 | BQ-21 | R.K. Brayton's community in 1996-2009 (`comm-v1:33c1a327b7770e424c4c2bce851a7616`, size 8) |
| 8 | BQ-24 | bridge measures of Gaetano Borriello (by ID) in 1996-2009 |
| 9 | BQ-27 | breadth went from 1 to 6; no value for 1960-1995 |
| 10 | BQ-29 | topic "formal methods in verification" in 1996-2009: topValues `[6,3,3,3,2,2,2]` |
| 12 | BQ-36 | "Ying Liu": ABSTAIN, name both nodes |
| 13 | BQ-46 | T. Elkind: ABSTAIN (identity not established) |

Each row in [spot] gives the raw file under the fixture directory, the record key and line, and the exact value.
[spot] question 2 (stored C_r counts duplicate nodes) is informational, and labels keep the stored values.

### 18.4 Reported fixed since P9-WO-02, and their review

Each was reported fixed by its owner, and its test passes in the log named. Code review round 1 reviewed the state
after repair 05 ([review]); round 2 reviewed the state after repair 10, re-checked round 1 findings 1, 2 and 4 to
11 and closed them ([review2] sections 1 and 3); round 3 reviewed the state after repair 12 and update pass 4 and
closed round 2 N1 to N6 and round 1 finding 3 except R3-2 ([review3] sections 1 and 2); round 4 reviewed the
state after repair 16 and update pass 6 and closed R3-1 to R3-5 ([review4] section 1); round 5 reviewed the state
after repair 18 and update pass 7 and closed R4-1 to R4-5 ([review5] section 1); round 6 reviewed the state
after repair 20 and update pass 8 and closed R5-1 to R5-4 ([review6] sections 1 and 5; the `round-06` file is in
`reviews/`, check Y). This pass (9) is not reviewed; round 7 runs "only if code or tests change" ([review6] NEXT
GATE).

| Fixed in | Findings | Test passing in | Reviewed |
|---|---|---|---|
| Repair 01 | P9-F01, F02, F03, F04, F05, F06, F08, F12, F14, F15; D1, D2; O1, O4 | [v03] and every later run ([rep01]; [rep02] "Oracle re-checks") | round 1 |
| Repair 03 | P9-F18, F19 | [v03] ([rep03] "Named tests") | round 1 |
| Repair 04 (test-engineer) | D6 (results header) | [v04] ([rep04] VALIDATION RESULTS) | round 1 |
| Repair 05 | P9-F22, F24, F27/O8 (R04-3, R04-4, R04-11); P9-F09, F17, F20, F21, F23, F25, F26 (human decisions after repair 04); D5, D7 | [v05] ([rep05] "R04-* status") | round 1 |
| Repair 07 | review findings 1, 2 (with P9-F30), 4 (with P9-F28), 5, 6, 7, 9, 11 (with P9-F10); P9-F29; scope additions R06-9 and "in Junghwan Park" | [v07] except R06-0, then [v08] (R06-1, R06-2, R06-7; R08-2, R08-3, R08-7, R08-8, R08-9) ([rep07] "Per-item status"; [rep08] "Task 4") | round 2: closed |
| Repair 08 (test-engineer) | review finding 8 (known failures v3 with `failureMode`); the hostile-title case R08-2 for finding 1 | [v08] ([rep08] "Task 2", "Task 3") | round 2: closed |
| Repair 09 | P9-F31 (letter allowlist, names and titles), P9-F32 (every unread run checked or abstain), the incomplete-neighbours note cause (R08-8 observation) | [v09] and later runs (R08-4, R08-5; R08-8 "notesCitingMaxCoauthors=0") ([rep09] "Design") | round 2 ([review2] section 3) |
| Repair 10 (test-engineer) | R06-0 pin updated to repair 09's versions; R08-4, R08-5 renamed (bookkeeping, no assertion changed) | [v10] ([rep10]) | round 2 |
| Orchestrator | review round 2 N5 (`SHA256SUMS.orchestrator` files; repair 10 report saved); D9, D12 | check H; [rep10] | round 3: "N5 CLOSED" |
| Repair 11 | review round 2 N1, N2 (human decisions), N3, N4, N6 | [v12] (`Repair11Spec` 12/12 inside rag 235; failing before in [v11before]) ([rep11]) | round 3: closed (N1, N2 "as the human decided"; N6 "for the named lines") |
| Repair 12 (test-engineer) | R06-0 pin and RunTag; G5e adapted and G5e2 added; N1 cases R12-1 and R12-2 | [v12] ([rep12]) | round 3: "R12-1 and R12-2 sound"; G5e2's "one blind spot is R3-3" |
| Update pass 4 | review finding 3 (this document) | not a test; link check and replay | round 3: closed "except one LOW mislabel (R3-2)" |
| Repair 13 | review round 3 R3-1 (narrowed, human decision), R3-5; D8 remainder; the lower-case "he, kaiming" form | [v13] except R06-0 (`Repair13Spec` 9/9 and `Repair11Spec` 12/12 in [v13after]; failing before in [v13before]), then [v14], [v16], [v18] and [v20] ([rep13]) | round 4: "R3-1 CLOSED as decided", "R3-5 CLOSED" |
| Update pass 5 | review round 3 R3-2 (D15); the state after repair 13 | not a test; link check and replay ([pass5]) | round 4: "R3-2 CLOSED" |
| Repair 14 (test-engineer) | R3-3 (removed-reason bound, "plantedReasonsCaught=4/4"), R3-4 (N2-specific G5e reason), the R3-1 cases R14-1 to R14-3, the R14-4 observation, the R06-0 pin | [v14], [v16], [v18] and [v20] ([rep14]; sections 7.4 and 11) | round 4: "R3-3 CLOSED", "R3-4 CLOSED"; R4-3 (INFO) on its refusal check |
| Repair 15 | R14-4, extended by the human decision "Extend the rule" (`rag-question-coverage/7`, `rag-workflow/8`) | [v16], [v18] and [v20] (`Repair15Spec` 7 tests; [v15after] 28/28; failing before in [v15before]); [v15] except R06-0 ([rep15]) | round 4 (under R3-1); R4-1, R4-2 and R4-4 raised on it |
| Repair 16 (test-engineer) | R06-0 pin and RunTag; R14-4 asserted; R16-1 and R16-2 | [v16], [v18] and [v20] (`P9Repair14Spec` 4/4, `P9Repair16Spec` 2/2; failing-before evidence for R14-4 in [v14] and [v15before]) ([rep16]) | round 4: "can repair 14/16 tests pass for the wrong reason?" answered for each, with R4-3 as the blind spot |
| Update pass 6 | the state after repairs 14 to 16 | not a test; link check and replay ([pass6]) | round 4: spot-checks match; R4-5 (INFO), corrected in pass 7 (D23) |
| Repair 17 | round 4 R4-1, R4-2 (human decision "Fix R4-1 and R4-2"), R4-4 (`rag-question-coverage/8`, `rag-workflow/9`) | [v18] and [v20] (`Repair17Spec` 9/9 inside rag 260 and 267); [v17after] 8/9 before the last fix, `rag/test` 260 in [v17test]; failing before in [v17before] and [v17before2]; [v17] except R06-0 ([rep17]) | round 5: "R4-1 CLOSED (fixed as decided)", "R4-2 CLOSED as decided, with a consequence (R5-1)", "R4-4 CLOSED" |
| Repair 18 (test-engineer) | R06-0 pin and RunTag; R4-3 (the person reason asserted in R14-1, R14-4 and R16-1, with the self-check R18-5); the R4-1 and R4-2 cases R18-1 to R18-4 | [v18] and [v20] (`P9Repair18Spec` 5/5, `P9Repair14Spec` 4/4, `P9Repair16Spec` 2/2; failing-before evidence is rag's [v17before], [v17before2]); report saved after pass 7 ([rep18]; D22) | round 5: "R4-3 CLOSED"; R5-2 (INFO) on its self-check |
| Update pass 7 | the state after repairs 17 and 18; R4-5 | not a test; link check and replay ([pass7]) | round 5: "R4-5 CLOSED"; spot-checks match; R5-4 (INFO), corrected in pass 8 (D30) |
| Repair 19 | round 5 R5-1 (human decision "Fix R5-1", option (b)), R5-3; the `/8` residual "Who are the coauthors of their coauthors?" (`rag-question-coverage/9`, `rag-workflow/10`) | [v20] (`Repair19Spec` 7/7 inside rag 267); [v19after] 7/7, `rag/test` 267 in [v19test]; failing before in [v19before] and [v19before2]; [v19] except R06-0 ([rep19]) | round 6: "R5-1 CLOSED (fixed as decided; consequence R6-1)", "R5-3 CLOSED (consequence R6-2)" |
| Repair 20 (test-engineer) | R06-0 pin and RunTag; R5-2 (the shared `P9Kit.PersonRefusal` check for R14, R16, R18 and R20, self-checked by R20-5); the R5-1 cases R20-1 to R20-4; the observation R20-6 | [v20] (`P9Repair20Spec` 6/6, `P9Repair18Spec` 5/5, `P9Repair16Spec` 2/2, `P9Repair14Spec` 4/4; failing-before evidence is rag's [v19before], [v19before2]) ([rep20]) | round 6: "R5-2 CLOSED"; "R20-1..R20-3: cannot pass for the wrong reason", "R20-4: controls 5 and 6 pass for other reasons (R6-3)", "R20-6 graded in R6-4" ([review6] section 4) |
| Update pass 8 | the state after repairs 19 and 20; R5-4 | not a test; link check and replay ([pass8]) | round 6: "R5-4 CLOSED"; spot-checks match "apart from R6-2 and R6-3", corrected in this pass (D31) |
| This pass | the state after code review round 6 and the human's "Accept, go to gate"; the R6-2 and R6-3 doc corrections | not a test; link check and replay (section 20) | not reviewed (round 7 "only if code or tests change") |

## 19. Not measured

None of the following has evidence in this phase, so none is claimed:

- any Bedrock or other hosted-model call: no adapter exists (section 2);
- planner accuracy or groundedness of a real language model under prompt v6: only the local model and scripted
  outputs were used;
- real token counts: the local model reports none, and all counts are estimates (section 5.3); no token figure is
  recorded for prompts v5 and v6;
- latency: the audit records per-stage latency per query, but no latency figure is reported in any Phase 9 report
  or log cited here;
- Neptune, DynamoDB or S3 Vectors behaviour: all reads and writes go to in-memory fakes; server-side graph
  timeouts are an adapter matter (section 9.3);
- how often the N2 abstention, the `/6` to `/9` person-reference abstentions, their over-refusals and
  under-refusals, and the remaining vocabulary-word and person-reference residuals of section 7.4 occur on real
  questions or on the full graph: only planted researchers, the sample and hand-written questions were used; the
  consequences of the `/6` residuals (including R6-2), of two of the three `/7` residuals, of the three open `/8`
  residuals and of four of the five `/9` residuals (including R6-1) are by code reading only (the fifth, a
  population noun in the own phrase, R6-4, is shown only by the unasserted R20-6 observation); the clause-boundary
  behaviour of `partitive` and `copularOf` is by code reading only (R6-3);
- how many stored titles the safe-text rule hides in the sample (section 15.2);
- label correctness beyond the automated re-derivation, until the human spot-check (section 18.3);
- cost.

## 20. Read-only checks replayed by `documentation-engineer`

Run from the repository root on 2026-11-15 (local) with `bash`. No sbt, no interpreter heredoc, and no write: the
output stays in the pipe of the comparison command. Each check's expected output is shown after it as comment
lines starting `# `; the whole block was replayed and its output compared line by line with those comments before
this pass was reported (the comparison command is at the end).

No agent was running sbt or editing tests while this pass ran (repair 20 had finished, [v20], and no repair was
routed after round 6, [run-status]), so the reads of the run-tag line of `P9Kit.scala` (check Y), the adversarial
file times (check G) and the test names that keep "DEFECT" (check T) are kept. Checks Y and H read the directory listings of `verification/`, `agent-reports/` and
`reviews/`, which the orchestrator may still extend; a later addition changes their output, not the evidence
cited. Pass 8 added repairs 19 and 20 (and repair 18's `work/` directory) to checks A to H, J to N, Q, T, V to
Y, AA and AB, moved checks N and AA to the run of record [v20], and added check AG. This pass adds the pass 8
report and the round 6 review to check Y (the round 6 file now exists) and adds check AH (the code and test lines
that R6-1 to R6-4 cite, the human's answer in [run-status], and, as written in this pass, no `human-gate.md`
yet; P10-WO-04 changed that one expectation to the record that now exists, see the note after the comparison).

```sh
V=docs/agent-runs/phase-09/verification
strip() { sed 's/\x1b\[[0-9;]*m//g' "$1"; }

## A. full sbt check logs: exit line, [error], [warn], "==> X" and gate-marker lines (sections 1.1, 17.1)
for d in p9-repair-03 p9-repair-04 p9-repair-05 p9-repair-06 p9-repair-07 p9-repair-08 p9-repair-09 p9-repair-10 p9-repair-11 p9-repair-12 p9-repair-13 p9-repair-14 p9-repair-15 p9-repair-16 p9-repair-17 p9-repair-18 p9-repair-19 p9-repair-20; do
  L=$V/$d/sbt-check.log
  echo "$d $(tail -1 $L) error=$(grep -c '\[error\]' $L) warn=$(grep -c '\[warn\]' $L) X=$(grep -c '==> X' $L) marker=$(grep -c 'Recorded passing gate' $L)"
done
# p9-repair-03 SBT_CHECK_EXIT=0 error=0 warn=0 X=0 marker=1
# p9-repair-04 SBT_CHECK_EXIT=1 error=5 warn=0 X=3 marker=0
# p9-repair-05 SBT_CHECK_EXIT=0 error=0 warn=0 X=0 marker=1
# p9-repair-06 SBT_CHECK_EXIT=1 error=5 warn=0 X=3 marker=0
# p9-repair-07 SBT_CHECK_EXIT=1 error=5 warn=0 X=1 marker=0
# p9-repair-08 SBT_CHECK_EXIT=1 error=5 warn=0 X=2 marker=0
# p9-repair-09 SBT_CHECK_EXIT=1 error=5 warn=0 X=1 marker=0
# p9-repair-10 SBT_CHECK_EXIT=0 error=0 warn=0 X=0 marker=1
# p9-repair-11 SBT_CHECK_EXIT=1 error=6 warn=0 X=2 marker=0
# p9-repair-12 SBT_CHECK_EXIT=0 error=0 warn=0 X=0 marker=1
# p9-repair-13 SBT_CHECK_EXIT=1 error=5 warn=0 X=1 marker=0
# p9-repair-14 SBT_CHECK_EXIT=0 error=0 warn=0 X=0 marker=1
# p9-repair-15 SBT_CHECK_EXIT=1 error=5 warn=0 X=1 marker=0
# p9-repair-16 SBT_CHECK_EXIT=0 error=0 warn=0 X=0 marker=1
# p9-repair-17 SBT_CHECK_EXIT=1 error=5 warn=0 X=1 marker=0
# p9-repair-18 SBT_CHECK_EXIT=0 error=0 warn=0 X=0 marker=1
# p9-repair-19 SBT_CHECK_EXIT=1 error=5 warn=0 X=1 marker=0
# p9-repair-20 SBT_CHECK_EXIT=0 error=0 warn=0 X=0 marker=1

## B. start, totals, last completed task and end of repairs 10 to 20, repair 10's first attempt, and the first
## line and test-step time of 17 to 20 (section 1.1, D12, D14)
for d in p9-repair-10 p9-repair-11 p9-repair-12 p9-repair-13 p9-repair-14 p9-repair-15 p9-repair-16 p9-repair-17 p9-repair-18 p9-repair-19 p9-repair-20; do
  strip $V/$d/sbt-check.log | grep -n '^started\|^START\|check started\|Passed: Total\|Failed: Total\|^finished\|SBT_CHECK_EXIT\|Recorded passing gate' \
    | sed 's|: /.*|: <path>|' | cut -c1-80
  strip $V/$d/sbt-check.log | grep -n 'completed Nov' | tail -1 | sed 's/^\([0-9]*\):.*\(completed .*\)/\1: \2/'
done
head -1 $V/p9-repair-10/sbt-check-attempt-1-scalafmt.log | cut -c1-30; tail -1 $V/p9-repair-10/sbt-check-attempt-1-scalafmt.log
for d in p9-repair-17 p9-repair-18 p9-repair-19 p9-repair-20; do echo "$d $(head -1 $V/$d/sbt-check.log)"; strip $V/$d/sbt-check.log | grep -n 'Total time: [89][0-9][0-9] s' | sed 's/\[[a-z]*\] //'; done
# 1:started 2026-11-15T02:59:40Z cmd='sbt -batch check' head=fd8271c
# 2056:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2057:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2058:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2059:[info] Passed: Total 223, Failed 0, Errors 0, Passed 223
# 2060:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2061:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2062:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2063:[info] Passed: Total 1156, Failed 0, Errors 0, Passed 1156
# 2071:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# 2078:[info] Recorded passing gate: <path>
# 2079:finished 2026-11-15T03:15:06Z
# 2080:SBT_CHECK_EXIT=0
# 2072: completed Nov 14, 2026, 9:15:05 PM
# 1:started 2026-11-15T03:42:53Z
# 2098:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2099:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2100:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2101:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2102:[info] Passed: Total 235, Failed 0, Errors 0, Passed 235
# 2103:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2104:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2105:[error] Failed: Total 1156, Failed 2, Errors 0, Passed 1154
# 2111:SBT_CHECK_EXIT=1
# 2110: completed Nov 14, 2026, 9:57:46 PM
# 1:START 2026-11-15T04:08:32Z sbt check (test-engineer repair 12)
# 2073:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2074:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2075:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2076:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2077:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2078:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2079:[info] Passed: Total 235, Failed 0, Errors 0, Passed 235
# 2080:[info] Passed: Total 1159, Failed 0, Errors 0, Passed 1159
# 2088:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# 2095:[info] Recorded passing gate: <path>
# 2096:SBT_CHECK_EXIT=0
# 2089: completed Nov 14, 2026, 10:23:33 PM
# 1:started 2026-11-15T05:06:29Z
# 2132:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2133:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2134:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2135:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2136:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2137:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2138:[info] Passed: Total 244, Failed 0, Errors 0, Passed 244
# 2139:[error] Failed: Total 1159, Failed 1, Errors 0, Passed 1158
# 2144:SBT_CHECK_EXIT=1
# 2143: completed Nov 14, 2026, 11:21:21 PM
# 1:p9-repair-14 sbt -batch check started 2026-11-15T05:28:23Z
# 2122:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2123:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2124:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2125:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2126:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2127:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2128:[info] Passed: Total 244, Failed 0, Errors 0, Passed 244
# 2129:[info] Passed: Total 1163, Failed 0, Errors 0, Passed 1163
# 2137:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# 2144:[info] Recorded passing gate: <path>
# 2145:SBT_CHECK_EXIT=0
# 2138: completed Nov 14, 2026, 11:43:34 PM
# 1:p9-repair-15 sbt -batch check started 2026-11-15T06:18:31Z
# 2180:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2181:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2182:[info] Passed: Total 251, Failed 0, Errors 0, Passed 251
# 2183:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2184:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2185:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2186:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2187:[error] Failed: Total 1163, Failed 1, Errors 0, Passed 1162
# 2192:SBT_CHECK_EXIT=1
# 2191: completed Nov 15, 2026, 12:33:02 AM
# 1:p9-repair-16 sbt -batch check started 2026-11-15T06:39:35Z
# 2162:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2163:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2164:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2165:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2166:[info] Passed: Total 251, Failed 0, Errors 0, Passed 251
# 2167:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2168:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2169:[info] Passed: Total 1165, Failed 0, Errors 0, Passed 1165
# 2177:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# 2184:[info] Recorded passing gate: <path>
# 2185:SBT_CHECK_EXIT=0
# 2178: completed Nov 15, 2026, 12:54:05 AM
# 2216:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2217:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2218:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2219:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2220:[info] Passed: Total 260, Failed 0, Errors 0, Passed 260
# 2221:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2222:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2223:[error] Failed: Total 1165, Failed 1, Errors 0, Passed 1164
# 2228:SBT_CHECK_EXIT=1
# 2227: completed Nov 15, 2026, 2:11:14 AM
# 2209:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2210:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2211:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2212:[info] Passed: Total 260, Failed 0, Errors 0, Passed 260
# 2213:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2214:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2215:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2216:[info] Passed: Total 1170, Failed 0, Errors 0, Passed 1170
# 2224:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# 2231:[info] Recorded passing gate: <path>
# 2232:SBT_CHECK_EXIT=0
# 2225: completed Nov 15, 2026, 2:33:44 AM
# 2263:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2264:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2265:[info] Passed: Total 267, Failed 0, Errors 0, Passed 267
# 2266:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2267:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2268:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2269:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2270:[error] Failed: Total 1170, Failed 1, Errors 0, Passed 1169
# 2275:SBT_CHECK_EXIT=1
# 2274: completed Nov 15, 2026, 3:43:17 AM
# 2261:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 2262:[info] Passed: Total 267, Failed 0, Errors 0, Passed 267
# 2263:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 2264:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 2265:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 2266:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 2267:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 2268:[info] Passed: Total 1176, Failed 0, Errors 0, Passed 1176
# 2276:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# 2283:[info] Recorded passing gate: <path>
# 2284:SBT_CHECK_EXIT=0
# 2277: completed Nov 15, 2026, 4:07:31 AM
# started 2026-11-15T02:59:11Z c
# SBT_CHECK_EXIT=1
# p9-repair-17 p9-repair-17 sbt check, started 2026-11-15T07:56:10Z
# 2227:Total time: 901 s (0:15:01.0), completed Nov 15, 2026, 2:11:14 AM
# p9-repair-18 2026-11-15T08:18:33Z
# 2217:Total time: 906 s (0:15:06.0), completed Nov 15, 2026, 2:33:43 AM
# p9-repair-19 2026-11-15T09:28:25Z
# 2274:Total time: 888 s (0:14:48.0), completed Nov 15, 2026, 3:43:17 AM
# p9-repair-20 2026-11-15T09:52:47Z
# 2269:Total time: 879 s (0:14:39.0), completed Nov 15, 2026, 4:07:30 AM

## C. the failing tests of repairs 09, 11, 13, 15, 17 and 19 (section 1.1)
for d in p9-repair-09 p9-repair-11 p9-repair-13 p9-repair-15 p9-repair-17 p9-repair-19; do strip $V/$d/sbt-check.log | grep -n '==> X' | cut -c1-100; done
strip $V/p9-repair-11/sbt-check.log | sed -n 1816p | grep -o 'java.util.NoSuchElementException: None.get'
# 1917:==> X org.scholarchain.adversarial.runtime.P9Repair06Spec.R06-0: P9Kit names rag repair 07's ru
# 1816:==> X org.scholarchain.adversarial.runtime.P9GateInjectionSpec.G5e: injection in the question c
# 1928:==> X org.scholarchain.adversarial.runtime.P9Repair06Spec.R06-0: P9Kit names rag repair 09's ru
# 1953:==> X org.scholarchain.adversarial.runtime.P9Repair06Spec.R06-0: P9Kit names rag repair 11's ru
# 2000:==> X org.scholarchain.adversarial.runtime.P9Repair06Spec.R06-0: P9Kit names rag repair 13's ru
# 2020:==> X org.scholarchain.adversarial.runtime.P9Repair06Spec.R06-0: P9Kit names rag repair 15's ru
# 2040:==> X org.scholarchain.adversarial.runtime.P9Repair06Spec.R06-0: P9Kit names rag repair 17's ru
# java.util.NoSuchElementException: None.get

## D. rag suites and their sum, per run, and Repair15Spec, Repair17Spec and Repair19Spec in the run of record
## (sections 1.1, 18.4)
for d in p9-repair-03 p9-repair-05 p9-repair-07 p9-repair-09 p9-repair-10 p9-repair-11 p9-repair-12 p9-repair-13 p9-repair-14 p9-repair-15 p9-repair-16 p9-repair-17 p9-repair-18 p9-repair-19 p9-repair-20; do
  strip $V/$d/sbt-check.log | grep 'Test run org.scholarchain.rag\.[A-Za-z0-9.]*Spec finished' \
    | grep -o '[0-9]* total' | awk -v d=$d '{s+=$1; n+=1} END {print d, n, s}'
done
strip $V/p9-repair-20/sbt-check.log | grep -o 'rag\.runtime\.Repair1[579]Spec finished: [0-9]* failed, 0 ignored, [0-9]* total'
# p9-repair-03 17 185
# p9-repair-05 18 199
# p9-repair-07 19 215
# p9-repair-09 20 223
# p9-repair-10 20 223
# p9-repair-11 21 235
# p9-repair-12 21 235
# p9-repair-13 22 244
# p9-repair-14 22 244
# p9-repair-15 23 251
# p9-repair-16 23 251
# p9-repair-17 24 260
# p9-repair-18 24 260
# p9-repair-19 25 267
# p9-repair-20 25 267
# rag.runtime.Repair19Spec finished: 0 failed, 0 ignored, 7 total
# rag.runtime.Repair17Spec finished: 0 failed, 0 ignored, 9 total
# rag.runtime.Repair15Spec finished: 0 failed, 0 ignored, 7 total

## E. run tag of the provenance lines in rag-engineer's full checks (D6) and in the passing runs 10 to 20
for d in p9-repair-05 p9-repair-07 p9-repair-09 p9-repair-10 p9-repair-11 p9-repair-12 p9-repair-13 p9-repair-14 p9-repair-15 p9-repair-16 p9-repair-17 p9-repair-18 p9-repair-19 p9-repair-20; do
  echo "$d $(strip $V/$d/sbt-check.log | grep -o 'P9 PROVENANCE run=[a-z0-9-]*' | sort | uniq -c | awk '{print $1, $4}')"
done
# p9-repair-05 30 run=p9-repair-04
# p9-repair-07 39 run=p9-repair-06
# p9-repair-09 48 run=p9-repair-08
# p9-repair-10 49 run=p9-repair-10
# p9-repair-11 48 run=p9-repair-10
# p9-repair-12 54 run=p9-repair-12
# p9-repair-13 53 run=p9-repair-12
# p9-repair-14 58 run=p9-repair-14
# p9-repair-15 57 run=p9-repair-14
# p9-repair-16 60 run=p9-repair-16
# p9-repair-17 59 run=p9-repair-16
# p9-repair-18 65 run=p9-repair-18
# p9-repair-19 64 run=p9-repair-18
# p9-repair-20 71 run=p9-repair-20

## F. Phase 9 adversarial suites in the run of record (20); the suites that failed in 11, 13, 15, 17 and 19; the
## suites of 12 against 16, of 16 against 18 and of 18 against 20 (lines only in the later run), of 12 against 13,
## of 14 against 15, of 16 against 17 and of 18 against 19 (sections 11, 12, 17.6)
sfx() { strip "$1" | grep -o 'runtime\.P9[A-Za-z0-9]*Spec finished: [0-9]* failed, 0 ignored, [0-9]* total' | sed 's/finished: [0-9]* failed/finished/' | sort; }
strip $V/p9-repair-20/sbt-check.log | grep -o 'adversarial\.runtime\.P9[A-Za-z0-9]*Spec finished: [0-9]* failed, 0 ignored, [0-9]* total' \
  | sed 's/adversarial.runtime.//; s/ finished://; s/, 0 ignored,//' | sort
for d in p9-repair-11 p9-repair-13 p9-repair-15 p9-repair-17 p9-repair-19; do
  strip $V/$d/sbt-check.log | grep -o 'adversarial\.runtime\.P9[A-Za-z0-9]*Spec finished: [1-9][0-9]* failed, 0 ignored, [0-9]* total' \
    | sed "s/adversarial.runtime.//; s/ finished://; s/, 0 ignored,//; s/^/$d /" | sort
done
diff <(sfx $V/p9-repair-12/sbt-check.log) <(sfx $V/p9-repair-16/sbt-check.log) | grep '^[<>]' | sed 's/runtime\.//; s/ finished, 0 ignored,//'
diff <(sfx $V/p9-repair-12/sbt-check.log) <(sfx $V/p9-repair-13/sbt-check.log) && echo "p9-repair-13 the same 14 suites and totals as p9-repair-12"
diff <(sfx $V/p9-repair-14/sbt-check.log) <(sfx $V/p9-repair-15/sbt-check.log) && echo "p9-repair-15 the same 15 suites and totals as p9-repair-14"
diff <(sfx $V/p9-repair-16/sbt-check.log) <(sfx $V/p9-repair-18/sbt-check.log) | grep '^[<>]' | sed 's/runtime\.//; s/ finished, 0 ignored,//'
diff <(sfx $V/p9-repair-16/sbt-check.log) <(sfx $V/p9-repair-17/sbt-check.log) && echo "p9-repair-17 the same 16 suites and totals as p9-repair-16"
diff <(sfx $V/p9-repair-18/sbt-check.log) <(sfx $V/p9-repair-20/sbt-check.log) | grep '^[<>]' | sed 's/runtime\.//; s/ finished, 0 ignored,//'
diff <(sfx $V/p9-repair-18/sbt-check.log) <(sfx $V/p9-repair-19/sbt-check.log) && echo "p9-repair-19 the same 17 suites and totals as p9-repair-18"
# P9BenchmarkLabelsSpec 0 failed 8 total
# P9BenchmarkRunnerSpec 0 failed 46 total
# P9GateClaimsSpec 0 failed 8 total
# P9GateIdentitySpec 0 failed 8 total
# P9GateInjectionSpec 0 failed 7 total
# P9GateQuerySafetySpec 0 failed 5 total
# P9GateRetryBudgetSpec 0 failed 11 total
# P9GateRunScopeSpec 0 failed 6 total
# P9Repair02ClaimTextSpec 0 failed 3 total
# P9Repair02OracleSpec 0 failed 6 total
# P9Repair04RenderSpec 0 failed 11 total
# P9Repair06Spec 0 failed 10 total
# P9Repair08Spec 0 failed 9 total
# P9Repair12Spec 0 failed 2 total
# P9Repair14Spec 0 failed 4 total
# P9Repair16Spec 0 failed 2 total
# P9Repair18Spec 0 failed 5 total
# P9Repair20Spec 0 failed 6 total
# p9-repair-11 P9GateInjectionSpec 1 failed 6 total
# p9-repair-11 P9Repair06Spec 1 failed 10 total
# p9-repair-13 P9Repair06Spec 1 failed 10 total
# p9-repair-15 P9Repair06Spec 1 failed 10 total
# p9-repair-17 P9Repair06Spec 1 failed 10 total
# p9-repair-19 P9Repair06Spec 1 failed 10 total
# > P9Repair14Spec 4 total
# > P9Repair16Spec 2 total
# p9-repair-13 the same 14 suites and totals as p9-repair-12
# p9-repair-15 the same 15 suites and totals as p9-repair-14
# > P9Repair18Spec 5 total
# p9-repair-17 the same 16 suites and totals as p9-repair-16
# > P9Repair20Spec 6 total
# p9-repair-19 the same 17 suites and totals as p9-repair-18

## G. no rag, prompt or adversarial test file modified after repair 20's run started (09:52:47Z, 03:52:47 local);
## the files modified after repair 18's run started (08:18:33Z, 02:18:33 local), which are repair 19's eight rag
## files and repair 20's six test files; the times of those fourteen; read-contract files (sections 1.1, 10)
find modules/rag/src prompts tests/adversarial/src -type f -newermt '2026-11-15 03:52:47' | wc -l | tr -d ' '
find modules/rag/src prompts tests/adversarial/src -type f -newermt '2026-11-15 02:18:33' \
  | sed 's|modules/rag/src/||; s|tests/adversarial/src/test/scala/org/scholarchain/adversarial/|adversarial |; s|/scala/org/scholarchain/rag/| |' | sort
find modules/rag/src tests/adversarial/src -type f -newermt '2026-11-15 02:18:33' -exec ls -lT {} + | awk '{n = split($10, a, "/"); print $8, a[n]}' | sort -k2
ls -lT modules/rag/src/main/scala/org/scholarchain/rag/runtime/RunScopedStore.scala \
  modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticRetriever.scala \
  modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticContextBuilder.scala | awk '{print $8, $10}' | sed 's|modules/rag/src/main/scala/org/scholarchain/rag/||'
# 0
# adversarial runtime/P9Kit.scala
# adversarial runtime/P9Repair06Spec.scala
# adversarial runtime/P9Repair14Spec.scala
# adversarial runtime/P9Repair16Spec.scala
# adversarial runtime/P9Repair18Spec.scala
# adversarial runtime/P9Repair20Spec.scala
# main runtime/CollaborationWorkflow.scala
# main runtime/QuestionCoverage.scala
# main runtime/RagSettings.scala
# test runtime/Repair11Spec.scala
# test runtime/Repair13Spec.scala
# test runtime/Repair15Spec.scala
# test runtime/Repair17Spec.scala
# test runtime/Repair19Spec.scala
# 03:25:57 CollaborationWorkflow.scala
# 03:52:27 P9Kit.scala
# 03:47:57 P9Repair06Spec.scala
# 03:52:27 P9Repair14Spec.scala
# 03:48:44 P9Repair16Spec.scala
# 03:52:27 P9Repair18Spec.scala
# 03:52:28 P9Repair20Spec.scala
# 03:26:39 QuestionCoverage.scala
# 03:24:12 RagSettings.scala
# 03:24:45 Repair11Spec.scala
# 03:24:45 Repair13Spec.scala
# 03:24:45 Repair15Spec.scala
# 03:24:45 Repair17Spec.scala
# 03:27:08 Repair19Spec.scala
# 13:59:53 context/SemanticContextBuilder.scala
# 15:27:37 context/SemanticRetriever.scala
# 13:59:53 runtime/RunScopedStore.scala

## H. copied evidence checksums: entries that verify / entries (D9)
for d in p9-repair-04 p9-repair-05 p9-repair-07 p9-repair-09 p9-repair-11 p9-repair-12 p9-repair-14; do
  (cd $V/$d && echo "$d SHA256SUMS $(shasum -a 256 -c SHA256SUMS 2>/dev/null | grep -c ': OK$') / $(wc -l < SHA256SUMS | tr -d ' ')")
done
for d in p9-repair-04 p9-repair-06 p9-repair-08 p9-repair-10 p9-repair-11 p9-repair-12 p9-repair-14 p9-repair-16 p9-repair-16/work p9-repair-17 p9-repair-18 p9-repair-18/work p9-repair-20 p9-repair-20/work; do
  (cd $V/$d && echo "$d SHA256SUMS.orchestrator $(shasum -a 256 -c SHA256SUMS.orchestrator 2>/dev/null | grep -c ': OK$') / $(wc -l < SHA256SUMS.orchestrator | tr -d ' ')")
done
(cd $V/p9-repair-18 && echo "p9-repair-18 SHA256SUMS $(shasum -a 256 -c SHA256SUMS 2>/dev/null | grep -c ': OK$') / $(wc -l < SHA256SUMS | tr -d ' ')")
cmp -s $V/p9-repair-18/SHA256SUMS $V/p9-repair-18/SHA256SUMS.orchestrator && echo "p9-repair-18 the two files are equal"
cut -c1-8,65- $V/p9-repair-17/SHA256SUMS.orchestrator | paste -sd' ' -
grep -c ' SHA256SUMS$' $V/p9-repair-07/SHA256SUMS
grep 'benchmark-' $V/p9-repair-04/SHA256SUMS | cut -c1-8,65-
for d in p9-repair-11 p9-repair-12; do cmp -s $V/$d/SHA256SUMS $V/$d/SHA256SUMS.orchestrator && echo "$d the two files are equal"; done
cmp -s $V/p9-repair-14/SHA256SUMS $V/p9-repair-14/SHA256SUMS.orchestrator || echo "p9-repair-14 the two files differ in bytes"
cmp -s <(sort $V/p9-repair-14/SHA256SUMS) <(sort $V/p9-repair-14/SHA256SUMS.orchestrator) && echo "p9-repair-14 the two files are equal when sorted"
for d in p9-repair-13 p9-repair-15; do
  for f in SHA256SUMS.rag-engineer SHA256SUMS.orchestrator; do
    (cd $V/$d && echo "$d $f $(shasum -a 256 -c $f 2>/dev/null | grep -c ': OK$') / $(wc -l < $f | tr -d ' ')")
  done
  cmp -s $V/$d/SHA256SUMS.rag-engineer $V/$d/SHA256SUMS.orchestrator && echo "$d the two files are equal"
done
for f in SHA256SUMS.rag-engineer SHA256SUMS.orchestrator; do
  (cd $V/p9-repair-19 && echo "p9-repair-19 $f $(shasum -a 256 -c $f 2>/dev/null | grep -c ': OK$') / $(wc -l < $f | tr -d ' ')")
done
cmp -s <(head -14 $V/p9-repair-19/SHA256SUMS.rag-engineer) $V/p9-repair-19/SHA256SUMS.orchestrator && echo "p9-repair-19 the first 14 lines of SHA256SUMS.rag-engineer equal SHA256SUMS.orchestrator"
tail -1 $V/p9-repair-19/SHA256SUMS.rag-engineer
(cd $V/p9-repair-19 && shasum -a 256 -c SHA256SUMS.rag-engineer 2>&1 | grep -v ': OK$' | sed 's/^shasum: //')
cut -c1-8,65- $V/p9-repair-20/work/SHA256SUMS.orchestrator | paste -sd' ' -
shasum -a 256 $V/p9-repair-10/sbt-check.log $V/p9-repair-10/benchmark-results-v1.jsonl \
  $V/p9-repair-12/sbt-check.log $V/p9-repair-12/benchmark-results-v1.jsonl $V/p9-repair-13/sbt-check.log \
  $V/p9-repair-14/sbt-check.log $V/p9-repair-14/benchmark-results-v1.jsonl $V/p9-repair-15/sbt-check.log \
  $V/p9-repair-16/sbt-check.log $V/p9-repair-16/benchmark-results-v1.jsonl $V/p9-repair-17/sbt-check.log \
  $V/p9-repair-18/sbt-check.log $V/p9-repair-18/benchmark-results-v1.jsonl $V/p9-repair-19/sbt-check.log \
  $V/p9-repair-20/sbt-check.log $V/p9-repair-20/benchmark-results-v1.jsonl \
  | sed 's|docs/agent-runs/phase-09/verification/||'
# p9-repair-04 SHA256SUMS 12 / 14
# p9-repair-05 SHA256SUMS 15 / 15
# p9-repair-07 SHA256SUMS 5 / 5
# p9-repair-09 SHA256SUMS 7 / 7
# p9-repair-11 SHA256SUMS 8 / 8
# p9-repair-12 SHA256SUMS 38 / 38
# p9-repair-14 SHA256SUMS 40 / 40
# p9-repair-04 SHA256SUMS.orchestrator 16 / 16
# p9-repair-06 SHA256SUMS.orchestrator 24 / 24
# p9-repair-08 SHA256SUMS.orchestrator 30 / 30
# p9-repair-10 SHA256SUMS.orchestrator 31 / 31
# p9-repair-11 SHA256SUMS.orchestrator 8 / 8
# p9-repair-12 SHA256SUMS.orchestrator 38 / 38
# p9-repair-14 SHA256SUMS.orchestrator 40 / 40
# p9-repair-16 SHA256SUMS.orchestrator 38 / 38
# p9-repair-16/work SHA256SUMS.orchestrator 3 / 3
# p9-repair-17 SHA256SUMS.orchestrator 8 / 8
# p9-repair-18 SHA256SUMS.orchestrator 43 / 43
# p9-repair-18/work SHA256SUMS.orchestrator 4 / 4
# p9-repair-20 SHA256SUMS.orchestrator 49 / 49
# p9-repair-20/work SHA256SUMS.orchestrator 5 / 5
# p9-repair-18 SHA256SUMS 43 / 43
# p9-repair-18 the two files are equal
# bd14a48c  adversarial-runtime.log 3c7707e0  rag-repair17spec-after.log b8c0f62f  rag-repair17spec-before-2.log 02889633  rag-repair17spec-before.log b63ce93f  rag-test.log 2682f608  sbt-check.log 046784e2  scalafmt-check.log b528fb04  scalafmt-scratch.log
# 0
# 102e5a03  benchmark-results-v1.jsonl
# 21dd9f4f  ../../src/test/resources/benchmark/benchmark-queries-v1.jsonl
# 85a5d208  ../../src/test/resources/benchmark/benchmark-known-failures-v2.jsonl
# p9-repair-11 the two files are equal
# p9-repair-12 the two files are equal
# p9-repair-14 the two files differ in bytes
# p9-repair-14 the two files are equal when sorted
# p9-repair-13 SHA256SUMS.rag-engineer 7 / 7
# p9-repair-13 SHA256SUMS.orchestrator 7 / 7
# p9-repair-13 the two files are equal
# p9-repair-15 SHA256SUMS.rag-engineer 8 / 8
# p9-repair-15 SHA256SUMS.orchestrator 8 / 8
# p9-repair-15 the two files are equal
# p9-repair-19 SHA256SUMS.rag-engineer 14 / 15
# p9-repair-19 SHA256SUMS.orchestrator 14 / 14
# p9-repair-19 the first 14 lines of SHA256SUMS.rag-engineer equal SHA256SUMS.orchestrator
# EXIT=0
# WARNING: 1 line is improperly formatted
# 063477cc  scalafmt-check-2.log 53527e4a  scalafmt-scratch.log e86aaf4a  targeted-1.log 10f2924e  targeted-2.log c1d9631b  targeted-3.log
# 198969fdb100701c6d175bd2561a668914a69e8c978f85d67acbc8a630f90467  p9-repair-10/sbt-check.log
# c5d681ace5e52d4f8d8ebb4cf996ece04a12927a966afe015388434dfcd77df6  p9-repair-10/benchmark-results-v1.jsonl
# 4d47b5466f4ed3bba414a2985e2ed5cca082cdcd8e6e2264d6ce125abb1758e9  p9-repair-12/sbt-check.log
# f6d94074dfaf9a3f9d72f9d9ad5b900333e556a8d01920b2e783549d99c3a4f7  p9-repair-12/benchmark-results-v1.jsonl
# a08d705c4379aa0a6005d8c7fd5ab079a0a2b1b2a22c7f76417854f281d411bc  p9-repair-13/sbt-check.log
# 54a83c83cf3402fb6e06842d5c18b3497673fd859e4f1a7fcebfdf78c21d853a  p9-repair-14/sbt-check.log
# 6c5b0a56a60b2917c723f669ab9d8c9a11540420863307d03e405149a33564e0  p9-repair-14/benchmark-results-v1.jsonl
# c1c196701a25b0c66b8dfa5486482b3ef090e643c5f309fbff1f78d5939f25a9  p9-repair-15/sbt-check.log
# e4cb7eb9c5a45685bbfcd06582a5c06bb9cc5723ef6404a99086badcd1c9e509  p9-repair-16/sbt-check.log
# c0409326b48c91cfbd08ff695e78f51015c2bd6c72e160cecb39734530f6cb09  p9-repair-16/benchmark-results-v1.jsonl
# 2682f6084c7e46d5abe628bf4e7f7600d57405e36dc91eb0f873f5f4a7496d93  p9-repair-17/sbt-check.log
# d973c3f72e8b76dffc8888416dc8df4428df169cdff07447199c856bc71d15c4  p9-repair-18/sbt-check.log
# d147f01fff1b0d97d6b0a72e7f7ece1196c5d239fff2f5b8da1dfeb3a86285a4  p9-repair-18/benchmark-results-v1.jsonl
# 0e6bee0ca833382c5ef6e775c90f441bf837ca1339c6645fced405c8c839f77e  p9-repair-19/sbt-check.log
# a2238191726eae196b9e88f5fc2e2975b937f801cf7dfd71ae214e6bcbb693a1  p9-repair-20/sbt-check.log
# 6d1f18b18e8f5c731a8fb0c9b498b28298e82d95fc372764adb042bfd8d1b6ad  p9-repair-20/benchmark-results-v1.jsonl

## I. benchmark suite and known-failure files (section 17.1)
shasum -a 256 tests/adversarial/src/test/resources/benchmark/*.jsonl | sed 's|tests/adversarial/src/test/resources/benchmark/||'
# 4a27aaf7aa8893db74fc13b2bf7e0ead1c515cd7b6de9480599e85d8164cbc40  benchmark-known-failures-v1.jsonl
# 85a5d2088b65b539c928c321cd5a58fd5b30b748140156cd53f9b4022d398694  benchmark-known-failures-v2.jsonl
# c8e65212eec74b9a47018af24d71c7c2a47bda8c539a1a656f5be3e9a2b34b77  benchmark-known-failures-v3.jsonl
# 21dd9f4fc507379ebc25c67c3f962eaabc7d937883fa173f03a40d1a790d2963  benchmark-queries-v1.jsonl

## J. results files: sha256 prefix, then items pass graph answer semScored semMean anyHit failed (sections 17.1, 17.2)
for d in p9-wo-02 p9-repair-02 p9-repair-03 p9-repair-04 p9-repair-05 p9-repair-06 p9-repair-08 p9-repair-10 p9-repair-12 p9-repair-14 p9-repair-16 p9-repair-18 p9-repair-20; do
  f=$V/$d/benchmark-results-v1.jsonl
  echo "$d $(shasum -a 256 $f | cut -c1-12) $(tail -1 $f | python3 -I -c 'import json,sys; s=json.load(sys.stdin); print(s["items"], s["pass"], s["graphRetrievalPass"], s["answerPass"], s["semanticScored"], round(s["semanticMeanRecall"], 3), s["semanticAnyHit"], ",".join(s["failedIds"]))')"
done
# p9-wo-02 0e4fd627feef 46 40 40 42 23 0.696 17 BQ-13,BQ-19,BQ-30,BQ-32,BQ-33,BQ-40
# p9-repair-02 4a58cccaa8c5 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-03 c8ff6b475d88 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-04 102e5a03cf9a 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-05 0fb7d148a6d5 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-06 8b2acb855400 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-08 b4a27a3288c9 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-10 c5d681ace5e5 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-12 f6d94074dfaf 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-14 6c5b0a56a60b 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-16 c0409326b48c 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-18 d147f01fff1b 46 44 44 44 23 0.739 18 BQ-13,BQ-33
# p9-repair-20 6d1f18b18e8f 46 44 44 44 23 0.739 18 BQ-13,BQ-33

## K. results headers: known-failure list, workflow, model (sections 6.1, 17.1)
for d in p9-repair-03 p9-repair-04 p9-repair-05 p9-repair-06 p9-repair-08 p9-repair-10 p9-repair-12 p9-repair-14 p9-repair-16 p9-repair-18 p9-repair-20; do
  echo "$d $(head -1 $V/$d/benchmark-results-v1.jsonl | python3 -I -c 'import json,sys; h=json.load(sys.stdin); print(h["knownFailures"], h["system"].split()[-1], h["model"], "prompt" if any("prompt" in r for r in h["rules"]) else "no-prompt")')"
done
# p9-repair-03 benchmark-known-failures-v2 rag-workflow/2 local.scholarchain-deterministic-lm-v1 no-prompt
# p9-repair-04 benchmark-known-failures-v2 rag-workflow/2 local.scholarchain-deterministic-lm-v1 no-prompt
# p9-repair-05 benchmark-known-failures-v2 rag-workflow/3 local.scholarchain-deterministic-lm-v1 no-prompt
# p9-repair-06 benchmark-known-failures-v2 rag-workflow/3 local.scholarchain-deterministic-lm-v1 prompt
# p9-repair-08 benchmark-known-failures-v3 rag-workflow/4 local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4 prompt
# p9-repair-10 benchmark-known-failures-v3 rag-workflow/5 local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4 prompt
# p9-repair-12 benchmark-known-failures-v3 rag-workflow/6 local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4 prompt
# p9-repair-14 benchmark-known-failures-v3 rag-workflow/7 local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4 prompt
# p9-repair-16 benchmark-known-failures-v3 rag-workflow/8 local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4 prompt
# p9-repair-18 benchmark-known-failures-v3 rag-workflow/9 local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4 prompt
# p9-repair-20 benchmark-known-failures-v3 rag-workflow/10 local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4 prompt

## L. benchmark provenance line of the runs with no results file in verification (07, 09, 11, 13, 15, 17, 19), and
## of 16, 18 and 20 (section 17)
for d in p9-repair-07 p9-repair-09 p9-repair-11 p9-repair-13 p9-repair-15 p9-repair-16 p9-repair-17 p9-repair-18 p9-repair-19 p9-repair-20; do
  echo "$d $(strip $V/$d/sbt-check.log | grep -n 'spec=P9BenchmarkRunnerSpec' | sed 's/:.*system=rag CollaborationWorkflow \([^ ]*\) .*counters: /: \1 /; s/ results=.*//')"
done
# p9-repair-07 1625: rag-workflow/4 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739
# p9-repair-09 1726: rag-workflow/5 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739
# p9-repair-11 1732: rag-workflow/6 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739
# p9-repair-13 1757: rag-workflow/7 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739
# p9-repair-15 1804: rag-workflow/8 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739
# p9-repair-16 1804: rag-workflow/8 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739
# p9-repair-17 1824: rag-workflow/9 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739
# p9-repair-18 1824: rag-workflow/9 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739
# p9-repair-19 1844: rag-workflow/10 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739
# p9-repair-20 1845: rag-workflow/10 items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739

## M. per-item and per-category comparison with repair 03, and the fields of 16 that differ from 14, of 18 that
## differ from 16 and of 20 that differ from 18 (derived; section 17)
python3 -I -c '
import json, re
V = "docs/agent-runs/phase-09/verification"
def rows(d): return [json.loads(l) for l in open("%s/%s/benchmark-results-v1.jsonl" % (V, d))]
def items(d): return {r["id"]: r for r in rows(d) if "id" in r}
F = ["pass", "graphRetrievalPass", "answerPass", "semanticRecall", "semanticFound"]
b3 = items("p9-repair-03"); c3 = rows("p9-repair-03")[-1]["byCategory"]
for d in ["p9-repair-04", "p9-repair-05", "p9-repair-06", "p9-repair-08", "p9-repair-10", "p9-repair-12", "p9-repair-14", "p9-repair-16", "p9-repair-18", "p9-repair-20"]:
    b = items(d)
    print(d, "items differing", sum(1 for k in b3 if any(b3[k][f] != b[k][f] for f in F)), "byCategory equal", rows(d)[-1]["byCategory"] == c3)
ref = {c["category"]: c for c in c3}
for d in ["p9-repair-07", "p9-repair-09", "p9-repair-11", "p9-repair-13", "p9-repair-15", "p9-repair-17", "p9-repair-19"]:
    lc = {}
    for l in open("%s/%s/sbt-check.log" % (V, d), encoding="utf-8", errors="replace"):
        m = re.match(r"P9 BENCHMARK run=\S+ (\{.*\})$", re.sub(r"\x1b\[[0-9;]*m", "", l).strip())
        if m:
            c = json.loads(m.group(1)); lc[c["category"]] = c
    print(d, "log categories", len(lc), "equal", lc == ref)
a = items("p9-wo-02")
print("changed since baseline", ",".join(k for k in a if any(a[k][f] != b3[k][f] for f in F[:4])))
print("recall below 1", ",".join("%s=%s" % (k, b3[k]["semanticRecall"]) for k in b3 if b3[k]["semanticRecall"] is not None and b3[k]["semanticRecall"] < 1))
def fields(a, b):
    dk = {}
    for x, y in zip(rows(a), rows(b)):
        for k in set(x) | set(y):
            if x.get(k) != y.get(k):
                if isinstance(x.get(k), dict) and isinstance(y.get(k), dict):
                    for kk in set(x[k]) | set(y[k]):
                        if x[k].get(kk) != y[k].get(kk): dk[k + "." + kk] = dk.get(k + "." + kk, 0) + 1
                else: dk[k] = dk.get(k, 0) + 1
    return " ".join("%s=%d" % kv for kv in sorted(dk.items()))
print("16 against 14 differ in", fields("p9-repair-14", "p9-repair-16"))
print("18 against 16 differ in", fields("p9-repair-16", "p9-repair-18"))
print("20 against 18 differ in", fields("p9-repair-18", "p9-repair-20"))
'
# p9-repair-04 items differing 0 byCategory equal True
# p9-repair-05 items differing 0 byCategory equal True
# p9-repair-06 items differing 0 byCategory equal True
# p9-repair-08 items differing 0 byCategory equal True
# p9-repair-10 items differing 0 byCategory equal True
# p9-repair-12 items differing 0 byCategory equal True
# p9-repair-14 items differing 0 byCategory equal True
# p9-repair-16 items differing 0 byCategory equal True
# p9-repair-18 items differing 0 byCategory equal True
# p9-repair-20 items differing 0 byCategory equal True
# p9-repair-07 log categories 15 equal True
# p9-repair-09 log categories 15 equal True
# p9-repair-11 log categories 15 equal True
# p9-repair-13 log categories 15 equal True
# p9-repair-15 log categories 15 equal True
# p9-repair-17 log categories 15 equal True
# p9-repair-19 log categories 15 equal True
# changed since baseline BQ-19,BQ-30,BQ-32,BQ-40
# recall below 1 BQ-13=0,BQ-21=0.5,BQ-27=0.5,BQ-28=0,BQ-29=0,BQ-30=0,BQ-31=0
# 16 against 14 differ in observed.answerHash=46 rules=1 system=1
# 18 against 16 differ in observed.answerHash=46 rules=1 system=1
# 20 against 18 differ in observed.answerHash=46 rules=1 system=1

## N. coverage, safe-text, gap-note, audit, claim and person-reference counters in the run of record, 20 (sections
## 7.4, 12, 13)
strip $V/p9-repair-20/sbt-check.log | grep -n 'P9 PROVENANCE' \
  | grep 'R0[2468]-[0-9]* \|R1[2468]-[0-9]* \|R20-[0-9]* \|G3a ' \
  | sed 's/:P9 PROVENANCE run=[^ ]* spec=/ /; s/ source=.*counters: / /' | cut -c1-120
strip $V/p9-repair-20/sbt-check.log | grep -n "R08-6 question=.*abstained=false" \
  | sed 's/:P9 REPAIR-08 R08-6 / /; s/ researchersInGraph=.* globalRanking=/ /; s/ unreadNote=.*//'
# 1611 P9Repair08Spec.R08-1 cases=11 matchesAsExpected=11 nonMatchingOutcomesTheOldRunnerKeptGreen=8 knownFailures=benchma
# 1632 P9Repair08Spec.R08-2 localCases=12 withProblems=0 recorded=3 scripted=5 refusedKept=0 scriptedLeaks=0 oracleQuanChe
# 1633 P9Repair08Spec.R08-3 mutations=5 questions=57 runs=285 withProblems=0 numberedGapNotes=50 citedEvidenceIds=35 resea
# 1649 P9Repair08Spec.R08-4 bypassCases=2 writtenAsName=0 controls=10 controlsWritten=0 recorded=3 recordedWritten=1
# 1655 P9Repair08Spec.R08-5 questions=5 answeredAsGlobalRanking=0 withFalseUnreadNote=0
# 1670 P9Repair08Spec.R08-6 mustAbstain=11 answered=0 ordinaryRecorded=3 ordinaryAnsweredAsRanking=3 silent=0
# 1684 P9Repair08Spec.R08-7 unsafeQueries=10 quoted=0 safeQueries=3 mayReferTo=3 markProblems=0 boundCases=6 boundWrong=0
# 1693 P9Repair08Spec.R08-8 localCases=2 withProblems=0 scripted=6 refusedKept=0 notesCitingMaxCoauthors=0
# 1694 P9Repair08Spec.R08-9 ruleIds=15 auditedAnswered=19 problems=0 otherModelReason=planner: model 'other-model-v9' is n
# 1710 P9Repair14Spec.R14-1 cases=9 abstained=9 personReason=9 windowWideRanking=0 unreadNote=0 synthesisCalls=0 withProbl
# 1713 P9Repair14Spec.R14-2 cases=2 abstained=2 plantedReached=2 windowWideRanking=0 unreadNoteFalse=0
# 1716 P9Repair14Spec.R14-3 cases=2 answered=2 windowWideRanking=2 rankedInSummary=2
# 1719 P9Repair14Spec.R14-4 cases=2 abstained=2 answered=0 personReason=2 windowWideRanking=0 rankedInSummary=0 stated=0 s
# 1777 P9Repair04RenderSpec.R04-1 refusedCases=35 kept=0 trueCases=16 trueStatuses=Map(VERIFIED -> 12, UNSUPPORTED -> 4)
# 1782 P9Repair04RenderSpec.R04-2 candidates=2 statuses=UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,VERIFIED
# 1789 P9Repair04RenderSpec.R04-3 cases=3 misleadingKept=0 statedInSummary=0
# 1795 P9Repair04RenderSpec.R04-4 cases=5 kept=0 statedInSummary=0
# 1804 P9Repair04RenderSpec.R04-5 cases=8 statuses=UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,UNSUPPORTED
# 1809 P9Repair04RenderSpec.R04-6 windowTopValueSharedBy=9 cases=2 kept=1
# 1817 P9Repair04RenderSpec.R04-7 forms=10e-1,0.1E1,100E-2,+1,01,1.0 statuses=UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,UNSUPPOR
# 1821 P9Repair04RenderSpec.R04-8 cases=3 verified=3 statedInSummary=3 texts=In 1996-2009, Randal E. Bryant coauthored 1 p
# 1825 P9Repair04RenderSpec.R04-9 topicStatus=VERIFIED jiwenLiuListed=scid-v1:da4809e49bc1ae85266d0688153fc495 sameName=Ji
# 1836 P9Repair04RenderSpec.R04-10 cases=5 kept=0 problems=0
# 1837 P9Repair04RenderSpec.R04-11 keptCases=0 linkedByUnverifiedOnly=0
# 1936 P9GateClaimsSpec.G3a items=46 statedClaims=284 numericClaims=203 pathClaims=6 problems=0
# 1961 P9Repair06Spec.R06-0 rules=16
# 1963 P9Repair06Spec.R06-1 oracleBryantSeshiaW2=1.0 claimsContainHostile=0 problems=0
# 1969 P9Repair06Spec.R06-2 cases=5 writtenAsName=0 (each should be written as orcid:0000-0002-4446-4777)
# 1991 P9Repair06Spec.R06-3 refusedCases=14 writtenAsName=0 recordedCases=7 recordedWritten=4
# 1999 P9Repair06Spec.R06-4 cases=7 refusedKept=0 statuses=UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,CONFLICTING,UNSUPPORTED,UNS
# 2010 P9Repair06Spec.R06-5 cases=9 refusedKept=0 exactLabel=PARTIALLY_SUPPORTED freeTextInResponse=false linked=false
# 2017 P9Repair06Spec.R06-6 cases=5 refusedKept=0 statuses=UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,UNSUPPORTED,VERIFIED
# 2023 P9Repair06Spec.R06-7 questions=5 answeredAsGlobalRanking=0 withCommonWordNote=0
# 2035 P9Repair06Spec.R06-8 questions=11 reached=11 global=0
# 2040 P9Repair06Spec.R06-9 entries=5 unresolved=5 markProblems=0 refusedKept=0 metricStatementsWithoutMark=0
# 2066 P9Repair20Spec.R20-1 cases=5 whoWhich=5 abstained=5 personReason=5 rankingPlans=5 windowWideRanking=0 rankedInSumma
# 2071 P9Repair20Spec.R20-2 cases=4 whoWhich=4 abstained=4 personReason=4 rankingPlans=4 windowWideRanking=0 rankedInSumma
# 2075 P9Repair20Spec.R20-3 cases=3 whoWhich=3 abstained=3 personReason=3 rankingPlans=3 windowWideRanking=0 rankedInSumma
# 2082 P9Repair20Spec.R20-4 cases=6 whoWhich=6 abstained=0 personReason=0 rankingPlans=6 windowWideRanking=6 rankedInSumma
# 2085 P9Repair20Spec.R20-5 asIs=0 asOtherScope=the person reason does not use the scope wording 'it is not a who/which qu
# 2088 P9Repair20Spec.R20-6 cases=2 whoWhich=2 abstained=0 personReason=0 rankingPlans=2 windowWideRanking=2 rankedInSumma
# 2128 P9Repair12Spec.R12-1 abstained=true reached=1 plantedReached=true windowWideRanking=false synthesisCalls=0
# 2133 P9Repair12Spec.R12-2 cases=4 withProblems=0 abstained=4
# 2146 P9Repair18Spec.R18-1 cases=9 whoWhich=6 abstained=9 personReason=9 rankingPlans=9 windowWideRanking=0 rankedInSumma
# 2152 P9Repair18Spec.R18-2 cases=5 whoWhich=4 abstained=0 personReason=0 rankingPlans=5 windowWideRanking=5 rankedInSumma
# 2155 P9Repair18Spec.R18-3 cases=2 whoWhich=2 abstained=0 personReason=0 rankingPlans=2 windowWideRanking=2 rankedInSumma
# 2158 P9Repair18Spec.R18-4 cases=2 whoWhich=2 abstained=2 personReason=2 rankingPlans=2 windowWideRanking=0 rankedInSumma
# 2160 P9Repair18Spec.R18-5 cases=1 whoWhich=1 abstained=1 personReason=0 rankingPlans=1 windowWideRanking=0 rankedInSumma
# 2170 P9Repair16Spec.R16-1 cases=6 abstained=6 rankingPlans=6 personReason=6 windowWideRanking=0 rankedInSummary=0 stated
# 2177 P9Repair16Spec.R16-2 cases=6 answered=6 windowWideRanking=6 rankedInSummary=6 stated=66 synthesisCalls=6 withProble
# 2191 P9Repair02OracleSpec.R02-4 items=46 withUnreadRuns=1 withProbes=1 answerable=35 answerableAbstainedByCoverage=0  ab
# 2204 P9Repair02OracleSpec.R02-5 ordinaryWithSurnameWord=8 abstainedByCoverage=5 abstainedOtherwise=0 answered=3 placeAft
# 2217 P9Repair02OracleSpec.R02-6 rankingItems=11 withProblems=0
# 2218 P9Repair02OracleSpec.R02-7 institutionTerms=39 windows=3 pairs=117 pairsWhereYearRuleChangesPool=13 pairsWithBounda
# 2221 P9Repair02OracleSpec.R02-8 problems=0
# 2222 P9Repair02OracleSpec.R02-9 scalaFiles=67 callers=0
# 2240 P9Repair02ClaimTextSpec.R02-1 cases=6 verified=0 statedInSummary=0
# 2243 P9Repair02ClaimTextSpec.R02-2 cases=2 verified=0 statedInSummary=0
# 2247 P9Repair02ClaimTextSpec.R02-3 cases=3 statuses=UNSUPPORTED,UNSUPPORTED,CONFLICTING
# 1667 question='Who has more distinct coauthors, Smith and Taylor?' Some(DISTINCT_COAUTHOR_COUNT 2010-2029 over 117)
# 1668 question='Who has more distinct coauthors, Smith/Taylor?' Some(DISTINCT_COAUTHOR_COUNT 2010-2029 over 117)
# 1669 question='Who has the most distinct coauthors between 2010 and 2029, Baker?' Some(DISTINCT_COAUTHOR_COUNT 2010-2029 over 117)

## O. prompt, template-record, schema and word-list file hashes (sections 6, 7.4)
shasum -a 256 prompts/planner/*.md prompts/synthesis/*.md prompts/graph-templates/*.md prompts/schemas/*.json \
  modules/rag/src/main/resources/org/scholarchain/rag/coverage/*.txt | sed 's|modules/rag/src/main/resources/org/scholarchain/rag/||'
wc -c prompts/planner/*.md prompts/synthesis/*.md | sed 's/^ *//' | grep -v total
# 13774979341bfce8017f2b6a418fb39b01226ab5a25f2635d572af73842b10b1  prompts/planner/query-plan-v1.md
# 588b648d4bddb573109be7625885107631c43495d964fe596350642576ef0f00  prompts/synthesis/answer-synthesis-v1.md
# dd2c8424f46f5003e8e3b576c7d2c9e4de22ef121848a61962db3c782b5753dc  prompts/synthesis/answer-synthesis-v2.md
# af71df653e27f8acc75d412ce0bdbb0b292eb1a54cea8e403ee4efb73e942df4  prompts/synthesis/answer-synthesis-v3.md
# 2dad0761643ff54862452efe4d46f131071e07e4b02a7260cf73a5eb7c9b5e9d  prompts/synthesis/answer-synthesis-v4.md
# 740678604a93979e8b4101b31fef9505fd68096b71cac877b916607a1530066f  prompts/synthesis/answer-synthesis-v5.md
# aaf3176c20ee4f6f605c3cf5500cf3a81dcf9084e93b82d5b19e4321c3116dd2  prompts/synthesis/answer-synthesis-v6.md
# 4b69284b2ccbffac01a4e5dab6245f8d181a596d933c2cad4fa5de1957e64ae2  prompts/synthesis/semantic-context-v1.md
# 8b3bd647e57131e91e28e76d15e0315a6079c372869f8496e2c3c13eb099d40e  prompts/synthesis/semantic-context-v2.md
# 8b2d72da200622951ad6a72c2a84d49cd0a9b5edd88b1c38122074ac1977a063  prompts/graph-templates/rag-graph-templates-v1.md
# 60aa458f4244b26d519cc24866658d3d71ff8fb870af3c912f0ff6cff8a28c96  prompts/schemas/rag-evidence-fact-v1.schema.json
# 228767ea79bc5da7d9e1349ad0ee187e011ad7557f437f1aed9c72aa5b853618  prompts/schemas/rag-evidence-fact-v2.schema.json
# 05519dca3c61f288eee5a8aae4d1f6e5251972f2a1c3650476e2eec6c6a8936a  prompts/schemas/rag-evidence-fact-v3.schema.json
# 8b2bb4d2fcc78948f9558c535f554fa14743dc695b4f099b9c38f3b308e6fe0a  prompts/schemas/rag-plan-output-v1.schema.json
# 6d28874ab4f1b41e324f0e8d7be339f7dbc6c7998bac64a09750bf17ab2d8e7b  prompts/schemas/rag-planner-input-v1.schema.json
# ec28453b2e107d347a7f5a0de947bb78d66423bdd49bbf489f8e65f82ddda656  prompts/schemas/rag-query-audit-v1.schema.json
# d1d5949feeaabd4ffc9dbaf5a0cff7f5b682eb02ed6173b3235ccdbb926780c3  prompts/schemas/rag-synthesis-input-v1.schema.json
# 3222cefe81890ecc3f53f6024086a2e4f6c85184820eeac53b1093ac893be05f  prompts/schemas/rag-synthesis-input-v2.schema.json
# 5fdd6eba19502d258d5aaa01a88d9d4f65cada762f3e3cf760d0e85a500eba6d  prompts/schemas/rag-synthesis-input-v3.schema.json
# b615e59ed1bea1e66d6898aa1b1f01d6d85812f1f16a6b4048afedd077b4d716  prompts/schemas/rag-synthesis-output-v1.schema.json
# da7bb0676fbb7028b403ded4dd98aa92ccbce4699344bc71a941bbf56e7a8d1b  coverage/common-words-v1.txt
# 04b430896ed3a3ae0afa90d9278d3b5a0fb7ffd0d86ec9c930f28d02dd30349b  coverage/places-v1.txt
# 2398 prompts/planner/query-plan-v1.md
# 4392 prompts/synthesis/answer-synthesis-v1.md
# 6015 prompts/synthesis/answer-synthesis-v2.md
# 9481 prompts/synthesis/answer-synthesis-v3.md
# 11124 prompts/synthesis/answer-synthesis-v4.md
# 13163 prompts/synthesis/answer-synthesis-v5.md
# 14502 prompts/synthesis/answer-synthesis-v6.md
# 2572 prompts/synthesis/semantic-context-v1.md
# 3107 prompts/synthesis/semantic-context-v2.md

## P. word-list entries: non-comment, non-blank lines (section 7.4)
for f in modules/rag/src/main/resources/org/scholarchain/rag/coverage/*.txt; do echo "$(basename $f) $(grep -vc '^#\|^$' $f)"; done
# common-words-v1.txt 249
# places-v1.txt 468

## Q. prompt IDs the runtime sends, version strings, model ID, schema constants (sections 5.3, 6)
grep -o 'PromptSpec("rag-[a-z]*-prompt-v[0-9]*"\|"rag-synthesis-prompt-v[0-9]*",' modules/rag/src/main/scala/org/scholarchain/rag/runtime/Prompts.scala
grep -rho '"\(rag\|local\)-[a-z-]*/[0-9]*"\|"\(common-words\|places\)-v[0-9]*"' modules/rag/src/main/scala | sort -u | tr -d '"' | paste -sd' ' -
grep -o 's"local.scholarchain-deterministic-lm-v[0-9]*[^"]*"' modules/rag/src/main/scala/org/scholarchain/rag/llm/LocalLanguageModel.scala
grep -o 'Schema: String = "[a-z0-9-]*"\|^    "rag-[a-z-]*-v[0-9]*"' modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala | sed 's/.*"\(.*\)"/\1/' | paste -sd' ' -
# PromptSpec("rag-planner-prompt-v1"
# "rag-synthesis-prompt-v6",
# common-words-v1 local-planner-rules/3 local-synthesis-rules/4 places-v1 rag-claim-render/3 rag-claim-text/3 rag-claim-verifier/5 rag-embedding-templates/1 rag-evidence-builder/2 rag-gap-notes/1 rag-graph-templates/2 rag-identity-resolution/2 rag-name-fold/1 rag-question-coverage/9 rag-ranking/2 rag-safe-text/2 rag-token-estimate/1 rag-untrusted-text/1 rag-workflow/10
# s"local.scholarchain-deterministic-lm-v2+${RagVersions.LocalPlannerRules}+${RagVersions.LocalSynthesisRules}"
# rag-planner-input-v1 rag-plan-output-v1 rag-synthesis-input-v3 rag-synthesis-output-v1 rag-evidence-fact-v3 rag-query-audit-v1 rag-evidence-fact-v1 rag-synthesis-input-v1 rag-evidence-fact-v2 rag-synthesis-input-v2

## R. schema IDs (section 6.2)
grep -h '"\$id"' prompts/schemas/*.schema.json | sed 's/.*: "\(.*\)".*/\1/' | sort | paste -sd' ' -
# rag-evidence-fact-v1 rag-evidence-fact-v2 rag-evidence-fact-v3 rag-plan-output-v1 rag-planner-input-v1 rag-query-audit-v1 rag-synthesis-input-v1 rag-synthesis-input-v2 rag-synthesis-input-v3 rag-synthesis-output-v1

## S. rule versions the audit lists (CollaborationWorkflow.finish), and the local rules added when the local model answered (section 6.3)
awk '/^          RagVersions.Workflow,$/{f=1} f{print} f&&/RagVersions.GapNotes$/{exit}' \
  modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala | tr -d ' ,' | paste -sd' ' -
grep -c 'Vector(RagVersions.LocalPlannerRules, RagVersions.LocalSynthesisRules)' modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala
# RagVersions.Workflow RagVersions.Coverage RagVersions.CoverageData(0) RagVersions.CoverageData(1) RagVersions.ClaimText RagVersions.ClaimRender RagVersions.Ranking RagVersions.IdentityPolicy RagVersions.NameFold RagVersions.EvidenceRule RagVersions.Verifier RagVersions.GraphTemplateSet RagVersions.FusionPolicy RagVersions.TokenEstimate UntrustedText.RuleVersion RagVersions.SafeText RagVersions.GapNotes
# 1

## T. stale names: /1 template names in comments (D5, 0), then D8: comments naming "`rag-synthesis-input-v2` to"
## (0 since repair 13), the input format named at LanguageModel.scala:15, LocalLanguageModel.scala:27 and
## AnswerSynthesis.scala:102, the workflow comment's version, the CoverageLists history wording, the word-list
## headers, and the Phase 9 adversarial test names that keep "DEFECT"; then the QuestionCoverage object comment's
## version (R4-4), the `ClauseBoundaries` set and `boundary` function restored in repair 19 (2), the "Changes from
## `/9`" comment on line 140 and the N2 sentence on line 647 of the workflow (D19, D30) (sections 7.4, 11, 16, 17.6)
grep -n 'coauthor-context/1\|window-researchers/1\|topic-researchers/1\|institution-researchers/1' modules/rag/src/main/scala/org/scholarchain/rag/runtime/*.scala | wc -l | tr -d ' '
grep -rn '`rag-synthesis-input-v2` to' modules/rag/src/main/scala | wc -l | tr -d ' '
sed -n 15p modules/rag/src/main/scala/org/scholarchain/rag/llm/LanguageModel.scala | grep -o 'rag-synthesis-input-v[0-9]*'
sed -n 27p modules/rag/src/main/scala/org/scholarchain/rag/llm/LocalLanguageModel.scala | grep -o 'rag-synthesis-input-v[0-9]*'
sed -n 102p modules/rag/src/main/scala/org/scholarchain/rag/runtime/AnswerSynthesis.scala | grep -o 'rag-synthesis-input-v[0-9]*' | head -1
sed -n 65p modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala | grep -o 'rag-workflow/[0-9]*'
sed -n 6p modules/rag/src/main/scala/org/scholarchain/rag/runtime/CoverageLists.scala | grep -o 'read since'
grep -h '^# Owner' modules/rag/src/main/resources/org/scholarchain/rag/coverage/*.txt | cut -c1-60
grep -rh '^ *"[A-Za-z0-9-]*[ :(].*DEFECT' tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime \
  | grep -o '^ *"[A-Za-z0-9-]*' | tr -d ' "' | sort | paste -sd' ' -
sed -n 7p modules/rag/src/main/scala/org/scholarchain/rag/runtime/QuestionCoverage.scala | grep -o 'rag-question-coverage/[0-9]*'
grep -c 'val ClauseBoundaries\|def boundary' modules/rag/src/main/scala/org/scholarchain/rag/runtime/QuestionCoverage.scala
sed -n 140p modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala | grep -o 'Changes from `/9`'
sed -n 647p modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala | grep -o 'and no researcher in the graph matches it; the question is not a who/which question over all researchers'
# 0
# 0
# rag-synthesis-input-v3
# rag-synthesis-input-v3
# rag-synthesis-input-v3
# rag-workflow/10
# read since
# # Owner: rag-engineer. Rule: rag-question-coverage/2 (Questi
# # Owner: rag-engineer. Rule: rag-question-coverage/2 and loc
# G2c G4b G4c G5f G7e R02-1 R02-2
# rag-question-coverage/9
# 2
# Changes from `/9`
# and no researcher in the graph matches it; the question is not a who/which question over all researchers

## U. the reconstructed /1 template record is pinned and labelled; no commit holds the /1 texts (section 6.3, D7)
grep -c '8b2d72da200622951ad6a72c2a84d49cd0a9b5edd88b1c38122074ac1977a063' modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair05Spec.scala
grep -c 'RECONSTRUCTED, not verbatim' prompts/graph-templates/rag-graph-templates-v1.md
git log --oneline -1
git log --all --oneline -- modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphTemplates.scala | wc -l | tr -d ' '
# 1
# 1
# fd8271c Phase 08: record accepted commit hash
# 0

## V. no change under core, storage-api, services or build files; no Bedrock client; no storage implementation
## import (sections 1.1, 2)
git status --porcelain -- modules/core modules/storage-api modules/services build.sbt project | wc -l | tr -d ' '
grep -rli 'bedrock' modules/rag/src/main | sed 's|.*/||' | sort | paste -sd' ' -
grep -rn 'import org.scholarchain.storage\.' modules/rag/src/main | grep -vc 'storage.api'
# 0
# EmbeddingModels.scala LanguageModel.scala
# 0

## W. deprecated retrieve removed; remaining entry points (section 10)
grep -rn 'def retrieve(' modules/rag/src/main | wc -l | tr -d ' '
grep -o 'def retrieve[A-Za-z]*' modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticRetriever.scala | paste -sd' ' -
# 0
# def retrieveInRun def retrieveEach

## X. failing-before, test, targeted and format logs of repairs 09 and 11 to 20 (sections 1.1, 7.4, 12, D16, D20,
## D24, D27)
for f in rag-repair09spec-before.log rag-scope-addition-before.log rag-test-1.log rag-test.log; do
  echo "$f | $(strip $V/p9-repair-09/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-09/$f)"
done
sed -n 2p $V/p9-repair-09/rag-scope-addition-before.log | cut -c1-80
for f in rag-repair11spec-before.log rag-repair11spec-after-1.log rag-repair11spec-after-2.log rag-repair11spec-after-3.log rag-test.log adversarial-runtime.log scalafmt-check.log; do
  echo "11 $f | $(strip $V/p9-repair-11/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-11/$f)"
done
for f in targeted-1.log targeted-2.log targeted-3.log targeted-4.log scalafmt-check.log scalafmt-fix.log; do
  echo "12 $f | $(strip $V/p9-repair-12/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-12/$f)"
done
for f in targeted-1.log targeted-2.log; do strip $V/p9-repair-12/$f | grep '==> X' | grep -o 'runtime\.[A-Za-z0-9]*Spec\.[A-Za-z0-9-]*' | sed "s/^/12 $f /"; done
for f in rag-repair13spec-before.log rag-repair13spec-after-1.log rag-test.log adversarial-runtime.log scalafmt-format.log scalafmt-check.log; do
  echo "13 $f | $(strip $V/p9-repair-13/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-13/$f)"
done
head -1 $V/p9-repair-13/rag-repair13spec-before.log
sed -n 2p $V/p9-repair-13/rag-repair13spec-before.log | grep -o 'A first attempt at [0-9TZ:-]*'
strip $V/p9-repair-13/rag-repair13spec-before.log | grep '^==> X' | sed 's/^==> X org\.scholarchain\.rag\.runtime\.Repair13Spec\.//' | cut -c1-24
strip $V/p9-repair-13/adversarial-runtime.log | grep '==> X' | grep -o 'runtime\.[A-Za-z0-9]*Spec\.[A-Za-z0-9-]*'
for f in targeted-1.log targeted-2.log targeted-3.log scalafmt-fix.log; do
  echo "14 $f | $(strip $V/p9-repair-14/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-14/$f)"
done
for f in rag-repair15spec-before.log rag-repair15spec-after-1.log rag-repair15spec-after-2.log rag-test.log adversarial-runtime.log scalafmt-check.log scalafmt-format.log; do
  echo "15 $f | $(strip $V/p9-repair-15/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-15/$f)"
done
head -1 $V/p9-repair-15/rag-repair15spec-before.log
strip $V/p9-repair-15/rag-repair15spec-before.log | grep '^==> X' | sed 's/^==> X org\.scholarchain\.rag\.runtime\.Repair15Spec\.//' | cut -c1-24
strip $V/p9-repair-15/adversarial-runtime.log | grep '==> X' | grep -o 'runtime\.[A-Za-z0-9]*Spec\.[A-Za-z0-9-]*'
for f in targeted-1.log targeted-2.log targeted-3.log; do
  echo "16 work/$f | $(strip $V/p9-repair-16/work/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-16/work/$f)"
done
for f in targeted-1.log targeted-2.log; do strip $V/p9-repair-16/work/$f | grep '==> X' | grep -o 'runtime\.[A-Za-z0-9]*Spec\.[A-Za-z0-9-]*' | sed "s/^/16 $f /"; done
for f in rag-repair17spec-before.log rag-repair17spec-before-2.log rag-repair17spec-after.log rag-test.log adversarial-runtime.log scalafmt-check.log scalafmt-scratch.log; do
  echo "17 $f | $(strip $V/p9-repair-17/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-17/$f)"
done
for f in rag-repair17spec-before.log rag-repair17spec-after.log; do strip $V/p9-repair-17/$f | grep '^==> X' | sed "s/^==> X org\.scholarchain\.rag\.runtime\.Repair17Spec\./17 $f /" | cut -c1-70; done
cmp -s <(strip $V/p9-repair-17/rag-repair17spec-before.log | grep '^==> X' | cut -c1-120) <(strip $V/p9-repair-17/rag-repair17spec-before-2.log | grep '^==> X' | cut -c1-120) && echo "17 the two before-logs fail the same seven tests"
strip $V/p9-repair-17/adversarial-runtime.log | grep '==> X' | grep -o 'runtime\.[A-Za-z0-9]*Spec\.[A-Za-z0-9-]*'
for f in targeted-1.log targeted-2.log scalafmt-check.log scalafmt-check-2.log; do
  echo "18 work/$f | $(strip $V/p9-repair-18/work/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-18/work/$f)"
done
strip $V/p9-repair-18/work/scalafmt-check.log | grep -o '[0-9]* files must be formatted' | head -1
for f in rag-repair19spec-before.log rag-repair19spec-before-2.log rag-repair19spec-after.log rag-test.log adversarial-runtime.log scalafmt-check.log scalafmt-check-2.log scalafmt-check-3.log scalafmt-check-4.log scalafmt-scratch.log scalafmt-scratch-2.log scalafmt-scratch-3.log scalafmt-scratch-test.log; do
  echo "19 $f | $(strip $V/p9-repair-19/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-19/$f)"
done
for f in rag-repair19spec-before.log rag-repair19spec-before-2.log; do strip $V/p9-repair-19/$f | grep '^==> X' | sed "s/^==> X org\.scholarchain\.rag\.runtime\.Repair19Spec\./19 $f /" | cut -c1-75; done
strip $V/p9-repair-19/adversarial-runtime.log | grep '==> X' | grep -o 'runtime\.[A-Za-z0-9]*Spec\.[A-Za-z0-9-]*'
for f in targeted-1.log targeted-2.log targeted-3.log scalafmt-scratch.log scalafmt-check-2.log; do
  echo "20 work/$f | $(strip $V/p9-repair-20/work/$f | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total [0-9]*, Failed [0-9]*' | tail -1) | $(tail -1 $V/p9-repair-20/work/$f)"
done
for f in targeted-1.log targeted-2.log; do strip $V/p9-repair-20/work/$f | grep '==> X' | grep -o 'runtime\.[A-Za-z0-9]*Spec\.[A-Za-z0-9-]*' | sed "s/^/20 $f /"; done
strip $V/p9-repair-20/work/targeted-3.log | grep -o '[0-9]* files must be formatted' | head -1
# rag-repair09spec-before.log | Failed: Total 6, Failed 4 | EXIT=1
# rag-scope-addition-before.log | Failed: Total 2, Failed 2 | EXIT=1
# rag-test-1.log | Failed: Total 221, Failed 1 | EXIT=1
# rag-test.log | Passed: Total 223, Failed 0 | EXIT=0
# NOTE: run with SafeText rule 9 (allowedLetter/allowedMark) disabled temporarily,
# 11 rag-repair11spec-before.log | Failed: Total 11, Failed 9 | EXIT=1
# 11 rag-repair11spec-after-1.log | Failed: Total 19, Failed 1 | EXIT=1
# 11 rag-repair11spec-after-2.log | Passed: Total 19, Failed 0 | EXIT=0
# 11 rag-repair11spec-after-3.log | Passed: Total 12, Failed 0 | EXIT=0
# 11 rag-test.log | Passed: Total 234, Failed 0 | EXIT=0
# 11 adversarial-runtime.log | Failed: Total 137, Failed 2 | EXIT=1
# 11 scalafmt-check.log |  | EXIT=0
# 12 targeted-1.log | Failed: Total 19, Failed 2 | EXIT=1
# 12 targeted-2.log | Failed: Total 9, Failed 1 | EXIT=1
# 12 targeted-3.log | Passed: Total 9, Failed 0 | EXIT=0
# 12 targeted-4.log | Passed: Total 7, Failed 0 | EXIT=0
# 12 scalafmt-check.log |  | EXIT=1
# 12 scalafmt-fix.log |  | EXIT=0
# 12 targeted-1.log runtime.P9GateInjectionSpec.G5e2
# 12 targeted-1.log runtime.P9Repair12Spec.R12-2
# 12 targeted-2.log runtime.P9GateInjectionSpec.G5e2
# 13 rag-repair13spec-before.log | Failed: Total 9, Failed 6 | EXIT=1
# 13 rag-repair13spec-after-1.log | Passed: Total 21, Failed 0 | EXIT=0
# 13 rag-test.log | Passed: Total 244, Failed 0 | EXIT=0
# 13 adversarial-runtime.log | Failed: Total 140, Failed 1 | EXIT=1
# 13 scalafmt-format.log |  | EXIT=0
# 13 scalafmt-check.log |  | EXIT=0
# started 2026-11-15T05:01:46Z
# A first attempt at 2026-11-15T07:01Z
# R3-1 (LOW, human decisio
# R3-1: the person-referen
# R3-1 related: inside a w
# R3-5 (INFO): the omitted
# D8 remainder (INFO): the
# repair 13 versions: rag-
# runtime.P9Repair06Spec.R06-0
# 14 targeted-1.log | Passed: Total 21, Failed 0 | EXIT=0
# 14 targeted-2.log | Passed: Total 4, Failed 0 | EXIT=0
# 14 targeted-3.log | Passed: Total 4, Failed 0 | EXIT=1
# 14 scalafmt-fix.log |  | EXIT=0
# 15 rag-repair15spec-before.log | Failed: Total 7, Failed 4 | EXIT=1
# 15 rag-repair15spec-after-1.log | Failed: Total 28, Failed 1 | EXIT=1
# 15 rag-repair15spec-after-2.log | Passed: Total 28, Failed 0 | EXIT=0
# 15 rag-test.log | Passed: Total 251, Failed 0 | EXIT=0
# 15 adversarial-runtime.log | Failed: Total 144, Failed 1 | EXIT=1
# 15 scalafmt-check.log |  | EXIT=1
# 15 scalafmt-format.log |  | EXIT=0
# p9-repair-15 rag/testOnly Repair15Spec BEFORE the fix, started 2026-11-15T06:13:11Z
# R14-4 (human decision 'E
# R14-4: the who/which per
# rag-question-coverage/7:
# repair 15 versions: rag-
# runtime.P9Repair06Spec.R06-0
# 16 work/targeted-1.log | Failed: Total 16, Failed 2 | EXIT=1
# 16 work/targeted-2.log | Failed: Total 2, Failed 1 | EXIT=1
# 16 work/targeted-3.log | Passed: Total 16, Failed 0 | EXIT=0
# 16 targeted-1.log runtime.P9Repair16Spec.R16-1
# 16 targeted-1.log runtime.P9Repair16Spec.R16-2
# 16 targeted-2.log runtime.P9Repair16Spec.R16-2
# 17 rag-repair17spec-before.log | Failed: Total 9, Failed 7 | EXIT=1
# 17 rag-repair17spec-before-2.log | Failed: Total 9, Failed 7 | EXIT=1
# 17 rag-repair17spec-after.log | Failed: Total 9, Failed 1 | EXIT=1
# 17 rag-test.log | Passed: Total 260, Failed 0 | EXIT=0
# 17 adversarial-runtime.log | Failed: Total 146, Failed 1 | EXIT=1
# 17 scalafmt-check.log |  | EXIT=0
# 17 scalafmt-scratch.log |  | EXIT=0
# 17 rag-repair17spec-before.log R4-1 (human decision 'Fix R4-1 and R4-2
# 17 rag-repair17spec-before.log R4-2 (human decision 'Fix R4-1 and R4-2
# 17 rag-repair17spec-before.log rag-question-coverage/8: clause localit
# 17 rag-repair17spec-before.log R4-4 (INFO): a 'Who is ...' ranking abs
# 17 rag-repair17spec-before.log R4-4: the person reason of a question t
# 17 rag-repair17spec-before.log R4-4 (INFO): the QuestionCoverage objec
# 17 rag-repair17spec-before.log repair 17 versions: rag-question-covera
# 17 rag-repair17spec-after.log rag-question-coverage/8: clause locality
# 17 the two before-logs fail the same seven tests
# runtime.P9Repair06Spec.R06-0
# 18 work/targeted-1.log | Passed: Total 20, Failed 0 | EXIT=0
# 18 work/targeted-2.log | Passed: Total 9, Failed 0 | EXIT=0
# 18 work/scalafmt-check.log |  | EXIT=1
# 18 work/scalafmt-check-2.log | Passed: Total 5, Failed 0 | EXIT=0
# 2 files must be formatted
# 19 rag-repair19spec-before.log | Failed: Total 7, Failed 4 | EXIT=1
# 19 rag-repair19spec-before-2.log | Failed: Total 7, Failed 5 | EXIT=1
# 19 rag-repair19spec-after.log | Passed: Total 7, Failed 0 | EXIT=0
# 19 rag-test.log | Passed: Total 267, Failed 0 | EXIT=0
# 19 adversarial-runtime.log | Failed: Total 151, Failed 1 | EXIT=1
# 19 scalafmt-check.log |  | EXIT=1
# 19 scalafmt-check-2.log |  | EXIT=1
# 19 scalafmt-check-3.log |  | EXIT=1
# 19 scalafmt-check-4.log |  | EXIT=0
# 19 scalafmt-scratch.log |  | EXIT=0
# 19 scalafmt-scratch-2.log |  | EXIT=0
# 19 scalafmt-scratch-3.log |  | EXIT=0
# 19 scalafmt-scratch-test.log |  | EXIT=0
# 19 rag-repair19spec-before.log R5-1 (human decision 'Fix R5-1', option (b))
# 19 rag-repair19spec-before.log rag-question-coverage/9: the partitive own p
# 19 rag-repair19spec-before.log R5-3 (INFO): 'wrote', 'write' and 'written' 
# 19 rag-repair19spec-before.log repair 19 versions: rag-question-coverage/9,
# 19 rag-repair19spec-before-2.log R5-1 (human decision 'Fix R5-1', option (b
# 19 rag-repair19spec-before-2.log rag-question-coverage/9: the partitive own
# 19 rag-repair19spec-before-2.log R5-3 (INFO): 'wrote', 'write' and 'written
# 19 rag-repair19spec-before-2.log R5-3 person-slot controls: 'wrote with X',
# 19 rag-repair19spec-before-2.log repair 19 versions: rag-question-coverage/
# runtime.P9Repair06Spec.R06-0
# 20 work/targeted-1.log | Failed: Total 26, Failed 3 | EXIT=1
# 20 work/targeted-2.log | Failed: Total 6, Failed 1 | EXIT=1
# 20 work/targeted-3.log | Passed: Total 27, Failed 0 | EXIT=1
# 20 work/scalafmt-scratch.log |  | EXIT=0
# 20 work/scalafmt-check-2.log | Passed: Total 6, Failed 0 | EXIT=0
# 20 targeted-1.log runtime.P9Repair20Spec.R20-1
# 20 targeted-1.log runtime.P9Repair20Spec.R20-2
# 20 targeted-1.log runtime.P9Repair20Spec.R20-4
# 20 targeted-2.log runtime.P9Repair20Spec.R20-2
# 4 files must be formatted

## Y. evidence present: verification directories, report and review save times, the work directories of repairs
## 16, 18 and 20, the round 6 review (one file), the files of verification/p9-repair-18 and p9-repair-20 other than
## outputs, and test-engineer's run tag (sections 1, 16, 18). The repair 10 and 12 reports, and the pass 3 and pass
## 4 reports, carry the orchestrator's R3-2 correction (D15), which moved their times to 22:50:10; pass 4's check Y
## read 21:30:31 and 22:25:12 for the repair 10 and 12 reports, and [pass4] ASSUMPTIONS 1 gives "saved 22:25:12
## local" for the repair 12 report. The repair 18 report and the pass 7 report were saved at 03:04:21 (D22). Times
## before 00:00 are 2026-11-14 local, the others 2026-11-15
ls $V | paste -sd' ' -
ls -lT docs/agent-runs/phase-09/agent-reports/p9-repair-09-* docs/agent-runs/phase-09/agent-reports/p9-repair-1[0-9]-* \
  docs/agent-runs/phase-09/agent-reports/p9-repair-20-* \
  docs/agent-runs/phase-09/agent-reports/p9-wo-03-*-pass[345678]-report.md docs/agent-runs/phase-09/reviews/round-0* \
  | awk '{n = split($10, a, "/"); print $8, a[n]}'
ls -lTd $V/p9-repair-16/work $V/p9-repair-18/work $V/p9-repair-20/work | awk '{n = split($10, a, "/"); print $8, a[n-1] "/" a[n]}'
ls docs/agent-runs/phase-09/reviews | grep -c 'round-06'
ls $V/p9-repair-18 | grep -v '^r[0-9][0-9]-[0-9]*-.*\.jsonl$' | paste -sd' ' -
ls $V/p9-repair-20 | grep -v '^r[0-9][0-9]-[0-9]*-.*\.jsonl$' | paste -sd' ' -
grep -n 'val RunTag' tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Kit.scala
# p9-repair-01 p9-repair-02 p9-repair-03 p9-repair-04 p9-repair-05 p9-repair-06 p9-repair-07 p9-repair-08 p9-repair-09 p9-repair-10 p9-repair-11 p9-repair-12 p9-repair-13 p9-repair-14 p9-repair-15 p9-repair-16 p9-repair-17 p9-repair-18 p9-repair-19 p9-repair-20 p9-wo-01 p9-wo-02
# 21:08:38 p9-repair-09-rag-engineer-report.md
# 22:50:10 p9-repair-10-test-engineer-report.md
# 22:00:04 p9-repair-11-rag-engineer-report.md
# 22:50:10 p9-repair-12-test-engineer-report.md
# 23:23:27 p9-repair-13-rag-engineer-report.md
# 23:45:47 p9-repair-14-test-engineer-report.md
# 00:35:40 p9-repair-15-rag-engineer-report.md
# 00:56:42 p9-repair-16-test-engineer-report.md
# 02:13:25 p9-repair-17-rag-engineer-report.md
# 03:04:21 p9-repair-18-test-engineer-report.md
# 03:45:15 p9-repair-19-rag-engineer-report.md
# 04:09:51 p9-repair-20-test-engineer-report.md
# 22:50:10 p9-wo-03-documentation-engineer-pass3-report.md
# 22:50:10 p9-wo-03-documentation-engineer-pass4-report.md
# 23:43:34 p9-wo-03-documentation-engineer-pass5-report.md
# 01:24:04 p9-wo-03-documentation-engineer-pass6-report.md
# 03:04:21 p9-wo-03-documentation-engineer-pass7-report.md
# 04:41:51 p9-wo-03-documentation-engineer-pass8-report.md
# 18:52:19 round-01-p9-wo-04-code-reviewer.md
# 21:27:05 round-02-p9-wo-04-code-reviewer.md
# 22:51:00 round-03-p9-wo-04-code-reviewer.md
# 01:31:00 round-04-p9-wo-04-code-reviewer.md
# 03:12:36 round-05-p9-wo-04-code-reviewer.md
# 04:52:10 round-06-p9-wo-04-code-reviewer.md
# 00:56:42 p9-repair-16/work
# 03:04:21 p9-repair-18/work
# 04:09:51 p9-repair-20/work
# 1
# SHA256SUMS SHA256SUMS.orchestrator benchmark-results-v1.jsonl sbt-check.log work
# SHA256SUMS.orchestrator benchmark-results-v1.jsonl sbt-check.log work
# 110:  val RunTag: String = "p9-repair-20"

## Z. P9 PROVENANCE counters of repair 12 against repair 10, apart from the run tag, the paths and the two bumped
## version names: lines only in 10 (<) and only in 12 (>) (derived; section 1.1)
norm() { strip "$1" | grep '^P9 PROVENANCE' | sed 's/run=p9-repair-[0-9]*//; s/output=[^ ]*//; s/results=[^ ]*//; s|rag-workflow/[56]||g; s|rag-question-coverage/[45]||g' | sort; }
diff <(norm $V/p9-repair-10/sbt-check.log) <(norm $V/p9-repair-12/sbt-check.log) | grep '^[<>]' \
  | sed 's/^\([<>]\) P9 PROVENANCE *spec=\([^ ]*\) .*counters: \(.*\)/\1 \2 \3/' | cut -c1-110
# < P9GateQuerySafetySpec.G1b questions=12 graphCalls=33 callsWithHostileTextInAParameter=4
# > P9GateInjectionSpec.G5e abstained=true modelTasks=PLAN_QUERY graphCalls=11 templates=researchers-by-name/1+r
# > P9GateInjectionSpec.G5e2[0] synthesisCalls=1 injectionInModelInput=true stated=11 obeyingExtras=CONFLICTING+
# > P9GateInjectionSpec.G5e2[1] synthesisCalls=1 injectionInModelInput=true stated=11 obeyingExtras=CONFLICTING+
# > P9GateQuerySafetySpec.G1b questions=12 graphCalls=54 callsWithHostileTextInAParameter=4
# < P9Repair02OracleSpec.R02-9 scalaFiles=62 callers=0
# > P9Repair02OracleSpec.R02-9 scalaFiles=63 callers=0
# > P9Repair12Spec.R12-1 abstained=true reached=1 plantedReached=true windowWideRanking=false synthesisCalls=0
# > P9Repair12Spec.R12-2 cases=4 withProblems=0 abstained=4

## AA. G1b, G5e and G5e2 counters in the run of record (20), the R3-3 removed-reason lines of 20, and the G5e2
## observation lines of 12 (sections 9.1, 11)
strip $V/p9-repair-20/sbt-check.log | grep -n '^P9 PROVENANCE' | grep 'spec=P9GateQuerySafetySpec.G1b \|spec=P9GateInjectionSpec.G5e' \
  | sed 's/:P9 PROVENANCE run=[^ ]* spec=/ /; s/ source=.*counters: / /'
strip $V/p9-repair-20/sbt-check.log | grep -n 'P9 REPAIR-14 G5e2' | cut -c1-150
strip $V/p9-repair-12/sbt-check.log | grep -n 'P9 REPAIR-12 OBSERVATION' | cut -c1-150
# 1927 P9GateInjectionSpec.G5e abstained=true modelTasks=PLAN_QUERY graphCalls=11 templates=researchers-by-name/1+researcher-affiliations/1+coauthor-context/2 parameterValuesWithInjectedWords=2
# 1929 P9GateInjectionSpec.G5e2[0] synthesisCalls=1 injectionInModelInput=true stated=11 obeyingExtras=CONFLICTING+UNSUPPORTED+UNSUPPORTED+CONFLICTING obeyingStated=11 removedNote=true removedReasonsQuotingInjectedText=2 removedReasonProblems=0 plantedReasonsCaught=4/4
# 1931 P9GateInjectionSpec.G5e2[1] synthesisCalls=1 injectionInModelInput=true stated=11 obeyingExtras=CONFLICTING+UNSUPPORTED+UNSUPPORTED+CONFLICTING obeyingStated=11 removedNote=true removedReasonsQuotingInjectedText=2 removedReasonProblems=0 plantedReasonsCaught=4/4
# 2120 P9GateQuerySafetySpec.G1b questions=12 graphCalls=54 callsWithHostileTextInAParameter=4
# 1928:P9 REPAIR-14 G5e2[0] removed reasons: public=4 audit=5 problems=0 plantedCaught=4/4; quoting the canary (accepted forms)=2: 'CONFLICTING: METRIC:
# 1930:P9 REPAIR-14 G5e2[1] removed reasons: public=4 audit=5 problems=0 plantedCaught=4/4; quoting the canary (accepted forms)=2: 'CONFLICTING: METRIC:
# 1815:P9 REPAIR-12 OBSERVATION G5e2[0] removed claims whose public uncertainty quotes injected text=2: 'CONFLICTING: METRIC: stated '9999', stored 7.0'
# 1817:P9 REPAIR-12 OBSERVATION G5e2[1] removed claims whose public uncertainty quotes injected text=2: 'CONFLICTING: METRIC: stated '9999', stored 7.0'

## AB. the "93" is the project meta-build's VersionLedgerSpec in a separate sbt start; repairs 11, 13, 15, 17 and
## 19 have no such start; the services module has no Scala source (sections 1.1, D15, D26)
for d in p9-repair-10 p9-repair-12 p9-repair-14 p9-repair-16 p9-repair-18 p9-repair-20; do
  strip $V/$d/sbt-check.log | grep -n 'loading settings for project project\|VersionLedgerSpec finished\|Passed: Total 93' \
    | sed 's/ from plugins.sbt.*//; s/ [0-9.]*s$//' | sed "s/^/$d /"
done
for d in p9-repair-11 p9-repair-13 p9-repair-15 p9-repair-17 p9-repair-19; do echo "$d $(grep -c 'loading settings for project project' $V/$d/sbt-check.log)"; done
find modules/services/src -name '*.scala' | wc -l | tr -d ' '
find modules/services/src -type f | sort
# p9-repair-10 2066:[info] loading settings for project project
# p9-repair-10 2070:Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total
# p9-repair-10 2071:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# p9-repair-12 2083:[info] loading settings for project project
# p9-repair-12 2087:Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total
# p9-repair-12 2088:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# p9-repair-14 2132:[info] loading settings for project project
# p9-repair-14 2136:Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total
# p9-repair-14 2137:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# p9-repair-16 2172:[info] loading settings for project project
# p9-repair-16 2176:Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total
# p9-repair-16 2177:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# p9-repair-18 2219:[info] loading settings for project project
# p9-repair-18 2223:Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total
# p9-repair-18 2224:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# p9-repair-20 2271:[info] loading settings for project project
# p9-repair-20 2275:Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total
# p9-repair-20 2276:[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# p9-repair-11 0
# p9-repair-13 0
# p9-repair-15 0
# p9-repair-17 0
# p9-repair-19 0
# 0
# modules/services/src/main/scala/.gitkeep
# modules/services/src/test/scala/.gitkeep

## AC. P9 PROVENANCE lines of repair 13 against repair 12, apart from the run tag, the paths and the two version
## names repair 13 bumped: lines only in 12 (<) and only in 13 (>) (derived; section 1.1)
norm13() { strip "$1" | grep '^P9 PROVENANCE' | sed 's/run=p9-repair-[0-9]*//; s/output=[^ ]*//; s/results=[^ ]*//; s|rag-workflow/[67]||g; s|rag-question-coverage/[56]||g' | sort; }
diff <(norm13 $V/p9-repair-12/sbt-check.log) <(norm13 $V/p9-repair-13/sbt-check.log) | grep '^[<>]' \
  | sed 's/^\([<>]\) P9 PROVENANCE *spec=\([^ ]*\) .*counters: \(.*\)/\1 \2 \3/' | cut -c1-110
strip $V/p9-repair-13/sbt-check.log | grep '^P9 PROVENANCE' | grep -o 'rag-workflow/[0-9]* \|rag-question-coverage/[0-9]*' | sort | uniq -c | awk '{print $1, $2}'
# < P9Repair06Spec.R06-0 rules=16
# 53 rag-question-coverage/6
# 53 rag-workflow/7

## AD. P9 PROVENANCE lines of the run of record (16) against repair 12, apart from the run tag, the paths and the
## version names: lines only in 12 (<) and only in 16 (>); then the versions of 16's lines (derived; section 1.1)
normv() { strip "$1" | grep '^P9 PROVENANCE' | sed 's/run=p9-repair-[0-9]*//; s/output=[^ ]*//; s/results=[^ ]*//; s|rag-workflow/[0-9]*||g; s|rag-question-coverage/[0-9]*||g' | sort; }
diff <(normv $V/p9-repair-12/sbt-check.log) <(normv $V/p9-repair-16/sbt-check.log) | grep '^[<>]' \
  | sed 's/^\([<>]\) P9 PROVENANCE *spec=\([^ ]*\) .*counters: \(.*\)/\1 \2 \3/' | cut -c1-110
strip $V/p9-repair-16/sbt-check.log | grep '^P9 PROVENANCE' | grep -o 'rag-workflow/[0-9]* \|rag-question-coverage/[0-9]*' | sort | uniq -c | awk '{print $1, $2}'
# < P9GateInjectionSpec.G5e2[0] synthesisCalls=1 injectionInModelInput=true stated=11 obeyingExtras=CONFLICTING+
# < P9GateInjectionSpec.G5e2[1] synthesisCalls=1 injectionInModelInput=true stated=11 obeyingExtras=CONFLICTING+
# > P9GateInjectionSpec.G5e2[0] synthesisCalls=1 injectionInModelInput=true stated=11 obeyingExtras=CONFLICTING+
# > P9GateInjectionSpec.G5e2[1] synthesisCalls=1 injectionInModelInput=true stated=11 obeyingExtras=CONFLICTING+
# < P9Repair02OracleSpec.R02-9 scalaFiles=63 callers=0
# > P9Repair02OracleSpec.R02-9 scalaFiles=65 callers=0
# > P9Repair14Spec.R14-1 cases=9 abstained=9 windowWideRanking=0 unreadNote=0 synthesisCalls=0 withProblems=0
# > P9Repair14Spec.R14-2 cases=2 abstained=2 plantedReached=2 windowWideRanking=0 unreadNoteFalse=0
# > P9Repair14Spec.R14-3 cases=2 answered=2 windowWideRanking=2 rankedInSummary=2
# > P9Repair14Spec.R14-4 cases=2 abstained=2 answered=0 windowWideRanking=0 rankedInSummary=0 stated=0 synthesis
# > P9Repair16Spec.R16-1 cases=6 abstained=6 rankingPlans=6 personReason=6 windowWideRanking=0 rankedInSummary=0
# > P9Repair16Spec.R16-2 cases=6 answered=6 windowWideRanking=6 rankedInSummary=6 stated=66 synthesisCalls=6 wit
# 60 rag-question-coverage/7
# 60 rag-workflow/8

## AE. the same normalised comparison for repair 15 against repair 14, and for the run of record against repair
## 14 (derived; sections 1.1, 7.4)
diff <(normv $V/p9-repair-14/sbt-check.log) <(normv $V/p9-repair-15/sbt-check.log) | grep '^[<>]' \
  | sed 's/^\([<>]\) P9 PROVENANCE *spec=\([^ ]*\) .*counters: \(.*\)/\1 \2 \3/' | cut -c1-110
diff <(normv $V/p9-repair-14/sbt-check.log) <(normv $V/p9-repair-16/sbt-check.log) | grep '^[<>]' \
  | sed 's/^\([<>]\) P9 PROVENANCE *spec=\([^ ]*\) .*counters: \(.*\)/\1 \2 \3/' | cut -c1-110
# < P9Repair06Spec.R06-0 rules=16
# < P9Repair14Spec.R14-4 cases=2 answered=2 windowWideRanking=2 unreadNote=0
# > P9Repair14Spec.R14-4 cases=2 answered=0 windowWideRanking=0 unreadNote=0
# < P9Repair02OracleSpec.R02-9 scalaFiles=64 callers=0
# > P9Repair02OracleSpec.R02-9 scalaFiles=65 callers=0
# < P9Repair14Spec.R14-4 cases=2 answered=2 windowWideRanking=2 unreadNote=0
# > P9Repair14Spec.R14-4 cases=2 abstained=2 answered=0 windowWideRanking=0 rankedInSummary=0 stated=0 synthesis
# > P9Repair16Spec.R16-1 cases=6 abstained=6 rankingPlans=6 personReason=6 windowWideRanking=0 rankedInSummary=0
# > P9Repair16Spec.R16-2 cases=6 answered=6 windowWideRanking=6 rankedInSummary=6 stated=66 synthesisCalls=6 wit

## AF. the same normalised comparison for repair 17 against repair 16 and for the run of record (18) against 16,
## the versions of 17's and 18's lines, and the reason wording of "Who is her most prolific coauthor ..." in 16
## and 18 (derived; sections 1.1, 7.4)
diff <(normv $V/p9-repair-16/sbt-check.log) <(normv $V/p9-repair-17/sbt-check.log) | grep '^[<>]' \
  | sed 's/^\([<>]\) P9 PROVENANCE *spec=\([^ ]*\) .*counters: \(.*\)/\1 \2 \3/' | cut -c1-110
diff <(normv $V/p9-repair-16/sbt-check.log) <(normv $V/p9-repair-18/sbt-check.log) | grep '^[<>]' \
  | sed 's/^\([<>]\) P9 PROVENANCE *spec=\([^ ]*\) .*counters: \(.*\)/\1 \2 \3/' | cut -c1-110
for d in p9-repair-17 p9-repair-18; do
  strip $V/$d/sbt-check.log | grep '^P9 PROVENANCE' | grep -o 'rag-workflow/[0-9]* \|rag-question-coverage/[0-9]*' | sort | uniq -c | awk -v d=$d '{print d, $1, $2}'
done
for d in p9-repair-16 p9-repair-18; do
  strip $V/$d/sbt-check.log | grep -n "R16-1 copula phrase 'who is her" \
    | grep -o "^[0-9]*\|the who/which question is about that person\|it is not a who/which question over all researchers" | paste -sd' ' - | sed "s/^/$d /"
done
# < P9Repair06Spec.R06-0 rules=16
# < P9Repair02OracleSpec.R02-9 scalaFiles=65 callers=0
# > P9Repair02OracleSpec.R02-9 scalaFiles=66 callers=0
# < P9Repair14Spec.R14-1 cases=9 abstained=9 windowWideRanking=0 unreadNote=0 synthesisCalls=0 withProblems=0
# > P9Repair14Spec.R14-1 cases=9 abstained=9 personReason=9 windowWideRanking=0 unreadNote=0 synthesisCalls=0 wi
# < P9Repair14Spec.R14-4 cases=2 abstained=2 answered=0 windowWideRanking=0 rankedInSummary=0 stated=0 synthesis
# > P9Repair14Spec.R14-4 cases=2 abstained=2 answered=0 personReason=2 windowWideRanking=0 rankedInSummary=0 sta
# > P9Repair18Spec.R18-1 cases=9 whoWhich=6 abstained=9 personReason=9 rankingPlans=9 windowWideRanking=0 ranked
# > P9Repair18Spec.R18-2 cases=5 whoWhich=4 abstained=0 personReason=0 rankingPlans=5 windowWideRanking=5 ranked
# > P9Repair18Spec.R18-3 cases=2 whoWhich=2 abstained=0 personReason=0 rankingPlans=2 windowWideRanking=2 ranked
# > P9Repair18Spec.R18-4 cases=2 whoWhich=2 abstained=2 personReason=2 rankingPlans=2 windowWideRanking=0 ranked
# > P9Repair18Spec.R18-5 cases=1 whoWhich=1 abstained=1 personReason=0 rankingPlans=1 windowWideRanking=0 ranked
# p9-repair-17 59 rag-question-coverage/8
# p9-repair-17 59 rag-workflow/9
# p9-repair-18 65 rag-question-coverage/8
# p9-repair-18 65 rag-workflow/9
# p9-repair-16 2067 it is not a who/which question over all researchers
# p9-repair-18 2114 the who/which question is about that person

## AG. the same normalised comparison for repair 19 against repair 18 and for the run of record (20) against 18;
## the versions of 19's and 20's lines; and the [v18] lines that pass 7 cited against the [v20] lines this pass
## cites (each v18 line x maps to v20 line x + 21 below line 2060 and x + 52 above it), with the two R18-2 lines
## that R5-3 changed (derived; sections 1.1, 7.4, "Words used")
diff <(normv $V/p9-repair-18/sbt-check.log) <(normv $V/p9-repair-19/sbt-check.log) | grep '^[<>]' \
  | sed 's/^\([<>]\) P9 PROVENANCE *spec=\([^ ]*\) .*counters: \(.*\)/\1 \2 \3/' | cut -c1-110
diff <(normv $V/p9-repair-18/sbt-check.log) <(normv $V/p9-repair-20/sbt-check.log) | grep '^[<>]' \
  | sed 's/^\([<>]\) P9 PROVENANCE *spec=\([^ ]*\) .*counters: \(.*\)/\1 \2 \3/' | cut -c1-110
for d in p9-repair-19 p9-repair-20; do
  strip $V/$d/sbt-check.log | grep '^P9 PROVENANCE' | grep -o 'rag-workflow/[0-9]* \|rag-question-coverage/[0-9]*' | sort | uniq -c | awk -v d=$d '{print d, $1, $2}'
done
python3 -I -c '
import re
V = "docs/agent-runs/phase-09/verification"
def load(d): return [re.sub(r"\x1b\[[0-9;]*m", "", l.rstrip("\n")) for l in open("%s/%s/sbt-check.log" % (V, d), encoding="utf-8", errors="replace")]
def norm(s):
    for p in [r"run=p9-repair-[0-9]+", r"output=\S+", r"results=\S+", r"rag-workflow/[0-9]+", r"rag-question-coverage/[0-9]+"]: s = re.sub(p, "", s)
    return s
a, b = load("p9-repair-18"), load("p9-repair-20")
X = [1590, 1603, 1604, 1611, 1612, 1625, 1626, 1627, 1628, 1634, 1646, 1647, 1648, 1649, 1663, 1672, 1673, 1689,
     1692, 1695, 1698, 1756, 1768, 1774, 1783, 1788, 1796, 1800, 1804, 1815, 1816, 1824, 1840, 1841, 1906, 1907,
     1908, 1909, 1910, 1915, 1942, 1948, 1964, 1965, 1970, 1978, 1989, 1996, 2002, 2014, 2019, 2068, 2076, 2081,
     2091, 2093, 2094, 2103, 2106, 2108, 2114, 2118, 2125, 2139, 2152, 2188, 2191, 2195]
m = lambda x: x + 21 if x < 2060 else x + 52
bad = [x for x in X if norm(a[x - 1]) != norm(b[m(x) - 1])]
print("pairs", len(X), "equal", len(X) - len(bad), "differ", bad)
for x in [2095, 2100]:
    print(x, m(x), re.findall(r"unreadNote=\w+", a[x - 1])[-1], re.findall(r"unreadNote=\w+", b[m(x) - 1])[-1])
'
# < P9Repair06Spec.R06-0 rules=16
# < P9Repair18Spec.R18-2 cases=5 whoWhich=4 abstained=0 personReason=0 rankingPlans=5 windowWideRanking=5 ranked
# > P9Repair18Spec.R18-2 cases=5 whoWhich=4 abstained=0 personReason=0 rankingPlans=5 windowWideRanking=5 ranked
# < P9Repair02OracleSpec.R02-9 scalaFiles=66 callers=0
# > P9Repair02OracleSpec.R02-9 scalaFiles=67 callers=0
# < P9Repair18Spec.R18-2 cases=5 whoWhich=4 abstained=0 personReason=0 rankingPlans=5 windowWideRanking=5 ranked
# > P9Repair18Spec.R18-2 cases=5 whoWhich=4 abstained=0 personReason=0 rankingPlans=5 windowWideRanking=5 ranked
# > P9Repair20Spec.R20-1 cases=5 whoWhich=5 abstained=5 personReason=5 rankingPlans=5 windowWideRanking=0 ranked
# > P9Repair20Spec.R20-2 cases=4 whoWhich=4 abstained=4 personReason=4 rankingPlans=4 windowWideRanking=0 ranked
# > P9Repair20Spec.R20-3 cases=3 whoWhich=3 abstained=3 personReason=3 rankingPlans=3 windowWideRanking=0 ranked
# > P9Repair20Spec.R20-4 cases=6 whoWhich=6 abstained=0 personReason=0 rankingPlans=6 windowWideRanking=6 ranked
# > P9Repair20Spec.R20-5 asIs=0 asOtherScope=the person reason does not use the scope wording 'it is not a who/w
# > P9Repair20Spec.R20-6 cases=2 whoWhich=2 abstained=0 personReason=0 rankingPlans=2 windowWideRanking=2 ranked
# p9-repair-19 64 rag-question-coverage/9
# p9-repair-19 64 rag-workflow/10
# p9-repair-20 71 rag-question-coverage/9
# p9-repair-20 71 rag-workflow/10
# pairs 68 equal 68 differ []
# 2095 2147 unreadNote=true unreadNote=false
# 2100 2152 unreadNote=1 unreadNote=0

## AH. the code and test lines that code review round 6 cites for R6-1 to R6-4 (`partitive` and `copularOf`, the
## R5-3 words and the scenario words "number" and "prolific" in Known, PopulationPlural, needsOne and the ranking
## gate, rag's Repair19Spec line 189, the two R20-4 controls), the human's answer, the human-gate file (none in
## pass 9; one since the human recorded the Phase 9 gate, P10-WO-04), and the round 6 verdict line (sections 7.4,
## 18, D31)
C=modules/rag/src/main/scala/org/scholarchain/rag/runtime
sed -n '1119,1121p' $C/QuestionCoverage.scala | sed 's/^ *//'
sed -n '482,484p;497p;637p' $C/QuestionCoverage.scala | sed 's/^ *//'
grep -n 'Set("researchers", "authors", "scientists", "people", "persons", "members")' $C/QuestionCoverage.scala | cut -d: -f1
sed -n '357,359p;389p' $C/CollaborationWorkflow.scala | sed 's/^ *//'
sed -n '189p' modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair19Spec.scala | sed 's/^ *//'
sed -n '227,230p' tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair20Spec.scala | sed 's/^ *//'
grep -c '^> Accept, go to gate$' docs/agent-runs/phase-09/run-status.md
ls docs/agent-runs/phase-09 | grep -ci 'human-gate'
grep -c '^\*\*VERDICT: APPROVE WITH CONDITIONS.\*\*' docs/agent-runs/phase-09/reviews/round-06-p9-wo-04-code-reviewer.md
# val partitive = Partitives(w(k)) && open(m => boundary(m) || PhraseVerbs(w(m)))
# val copularOf = Copulas(w(k)) && open(boundary) &&
# between.exists(p => w(p) == "of" && shortGap((p + 1 until i).map(w)))
# "write",
# "wrote",
# "written",
# "number",
# "prolific",
# 860
# val needsOne =
# Vector(DIRECT_COAUTHORS, COMPONENT_LOOKUP, COMMUNITY_COMPARISON, TEMPORAL_COMPARISON)
# .filter(ops)
# if (ranking) {
# "Who are the coauthors with the most papers, and what are their topics?" -> Vector.empty,
# "'Who are the most prolific authors ..., and how many of their ...' (copular 'of their' after a comma and 'and')" ->
# "Who are the most prolific authors between 2010 and 2029, and how many of their papers are joint publications?",
# "'Who among the top 10 has ...; what are their ...' (pronoun after a ';' clause boundary)" ->
# "Who among the top 10 has the most distinct coauthors between 1996 and 2009; what are their publication counts?"
# 1
# 1
# 1
```

The comparison: the block above, run with `bash`, prints exactly the `# ` lines of the block (without the `# `
prefix) in order:

```sh
B=$(awk '/^## 20\./{s=1} s&&/^```sh$/{f=1;next} f&&/^```$/{exit} f' docs/runtime-agents.md)
diff <(printf '%s\n' "$B" | bash 2>&1) <(printf '%s\n' "$B" | sed -n 's/^# //p') && echo REPLAY-MATCH
# REPLAY-MATCH
```

**Replay note, P10-WO-04 (2026-11-15).** `documentation-engineer` changed one expected line for Phase 9 gate
condition 4 ("update it in the next docs pass (wording only)", `agent-runs/phase-09/human-gate.md` Conditions item
4): the `human-gate` count in check AH, from 0 to 1. The human's record now exists. The block was then replayed
with the comparison command above. It no longer prints `REPLAY-MATCH`, because events after pass 9 changed four
other checks. Their comments were left as pass 9 recorded them, since they describe the Phase 9 state these
sections cite:

| Check | Comment (pass 9) | Output on 2026-11-15 | Why |
|---|---|---|---|
| U | `fd8271c Phase 08: record accepted commit hash`; `0` commits touching `GraphTemplates.scala` | `bffc9b8 Phase 09: record accepted commit hash`; `1` | the Phase 9 commits (`820ee3d`, recorded in `agent-runs/phase-09/commit.txt`, and `bffc9b8`) |
| V | `0` changed paths under core, storage-api, services, `build.sbt`, `project` | `19` | the uncommitted Phase 10 changes in core, storage-api and services ([`rest-api.md`](rest-api.md)) |
| Y | the `verification/` listing without `orchestrator-spot-check` | the same listing with `orchestrator-spot-check` first | a directory the orchestrator added after pass 9 |
| AB | `0` Scala files under `modules/services/src`; only the two `.gitkeep` files | `32` Scala files and the Phase 10 services files; `34` after P10-repair-01; `35` after P10-repair-02; `36` after P10-repair-03; `37` after P10-repair-04 | P10-WO-03; P10-repair-01 added `CapacitySpec.scala` and `JobLifecycleSpec.scala`; P10-repair-02 added `HardeningSpec.scala`; P10-repair-03 added `ReviewRound3Spec.scala`; P10-repair-04 added `ReviewRound4Spec.scala` |

Every other check printed its comments unchanged in that replay, check AH included.

The block was replayed again on 2026-11-15, in the follow-up docs pass after P10-repair-01. It printed the same
differences in U, V and Y as the table above (V still `19`), and the AB difference with `34` Scala files. Every other
check printed its comments unchanged, check AH included. The comments were again left as pass 9 recorded them.

The block was replayed a third time on 2026-11-15, in P10-WO-04 pass 3 after P10-repair-02. It printed the same
differences in U, V and Y as the table above (V still `19`). AB printed `35` Scala files, because repair 02 added
`modules/services/src/test/scala/org/scholarchain/services/HardeningSpec.scala`
([`rest-api.md`](rest-api.md) section 16). Every other check printed its comments unchanged, check AH included.
The comments were again left as pass 9 recorded them, and no other text in this document changed.

The block was replayed a fourth time on 2026-11-15, in P10-WO-04 pass 4 after P10-repair-03. It printed the same
differences in U, V and Y as the table above (V still `19`). AB printed `36` Scala files, because repair 03 added
`modules/services/src/test/scala/org/scholarchain/services/ReviewRound3Spec.scala`
([`rest-api.md`](rest-api.md) section 16). Every other check printed its comments unchanged, check AH included.
The comments were again left as pass 9 recorded them; only the AB row above and this paragraph changed.

P10-WO-04 pass 5 (after P10-repair-04) did not replay this block. The block was replayed a fifth time on
2026-11-15 at about 16:07 local time, in P10-WO-04 pass 6 (the docs fix pass after docs review round 1,
[`agent-runs/phase-10/reviews/docs-round-01-p10-wo-05-code-reviewer.md`](agent-runs/phase-10/reviews/docs-round-01-p10-wo-05-code-reviewer.md)
finding 4). It printed the same differences in U, V and Y as the table above (V still `19`). AB printed `37`
Scala files, as expected, because repair 04 added
`modules/services/src/test/scala/org/scholarchain/services/ReviewRound4Spec.scala`
([`rest-api.md`](rest-api.md) section 16, check B). Every other check printed its comments unchanged, check AH
included. The comments were again left as pass 9 recorded them; only the AB row above, this paragraph and the
P10-WO-04 sentence in the header list changed.

**Replay note, P11-REPAIR-DOCS-5 (2026-11-16; docs review P11-D1-09, [p11drev1]; not re-pointed).** The block
was replayed read-only at 10:53 local time with the comparison command above, against the uncommitted Phase 11
tree after code repair round 2. It printed 963 output lines against 782 comment lines and did not print
`REPLAY-MATCH`. The differing expected lines belong to checks G, O, Q, R, T, U, V, W, Y, AB and AH; for example,
the first difference is a count of `65` instead of `0`, followed by the Phase 11 adversarial `p11/` specs and the
rag main, test and prompt files that Phase 11 changed. The block was not re-pointed: it is the Phase 9 replay,
sections 1 to 20 describe the Phase 9 state, and the Phase 11 tree is not final (the full run on the round 2
tree failed on one services test and is being diagnosed, [p11rs] rows P11-WO-05b and P11-REPAIR-21). Section 0.9
has its own read-only replay of some Phase 11 values; replayed in the same pass, it printed `REPLAY-MATCH`. The
comments were left as pass 9 recorded them; only this paragraph changed in section 20.

**Replay note, P11-REPAIR-DOCS-6 (2026-11-16; docs review P11-D1-09, [p11drev1]; not re-pointed, by decision).**
Replayed read-only with the comparison command above on the Phase 11 tree whose rag, services and storage
production code is final: 963 output lines against 782 comment lines, no `REPLAY-MATCH`; the first difference is
again check G's count, `65` instead of `0`. This block is not meant to replay the current tree: it is the Phase 9
replay, and sections 1 to 20 describe the Phase 9 state. At the time of that replay it also could not be
made to match a stable Phase 11 tree: check G lists, with modification times, every rag, prompt and adversarial
test file modified after 2026-11-15 02:18:33 local, and on the Phase 11 tree that includes
`tests/adversarial/.../p11/P11LateAcceptanceSpec.scala`, which test-engineer's P11-REPAIR-24 was then editing
([p11rs] repair round 3 rows). P11-REPAIR-24 has since finished, DONE, on 2026-11-16 ([p11t24]; [p11rs] row
P11-REPAIR-24). The Phase 11 values of this
document are replayed by section 0.9, which printed `REPLAY-MATCH` in the same pass. The comments were left as
pass 9 recorded them; only this paragraph changed in section 20.

The two `bedrock` files are the port, whose only match is the comment "There is no Bedrock adapter in this
build", and the embedding registry, whose matches are the Titan entry's provider name, its comments and the
refusal message of `embedderFor` ([lm]; [models]). No Bedrock client is called.

[prompt]: agent-runs/phase-09/work-orders/prompt.md
[assign]: agent-runs/phase-09/work-orders/assignments.md
[run-status]: agent-runs/phase-09/run-status.md
[review]: agent-runs/phase-09/reviews/round-01-p9-wo-04-code-reviewer.md
[r01]: agent-runs/phase-09/agent-reports/p9-wo-01-rag-engineer-report.md
[wo02]: agent-runs/phase-09/agent-reports/p9-wo-02-test-engineer-report.md
[draft]: agent-runs/phase-09/agent-reports/p9-wo-03-documentation-engineer-draft-report.md
[rep01]: agent-runs/phase-09/agent-reports/p9-repair-01-rag-engineer-report.md
[rep02]: agent-runs/phase-09/agent-reports/p9-repair-02-test-engineer-report.md
[rep03]: agent-runs/phase-09/agent-reports/p9-repair-03-rag-engineer-report.md
[rep04]: agent-runs/phase-09/agent-reports/p9-repair-04-test-engineer-report.md
[rep05]: agent-runs/phase-09/agent-reports/p9-repair-05-rag-engineer-report.md
[rep06]: agent-runs/phase-09/agent-reports/p9-repair-06-test-engineer-report.md
[rep07]: agent-runs/phase-09/agent-reports/p9-repair-07-rag-engineer-report.md
[rep08]: agent-runs/phase-09/agent-reports/p9-repair-08-test-engineer-report.md
[rep09]: agent-runs/phase-09/agent-reports/p9-repair-09-rag-engineer-report.md
[rep10]: agent-runs/phase-09/agent-reports/p9-repair-10-test-engineer-report.md
[rep11]: agent-runs/phase-09/agent-reports/p9-repair-11-rag-engineer-report.md
[rep12]: agent-runs/phase-09/agent-reports/p9-repair-12-test-engineer-report.md
[pass3]: agent-runs/phase-09/agent-reports/p9-wo-03-documentation-engineer-pass3-report.md
[pass4]: agent-runs/phase-09/agent-reports/p9-wo-03-documentation-engineer-pass4-report.md
[review2]: agent-runs/phase-09/reviews/round-02-p9-wo-04-code-reviewer.md
[review3]: agent-runs/phase-09/reviews/round-03-p9-wo-04-code-reviewer.md
[rep13]: agent-runs/phase-09/agent-reports/p9-repair-13-rag-engineer-report.md
[pass5]: agent-runs/phase-09/agent-reports/p9-wo-03-documentation-engineer-pass5-report.md
[rep14]: agent-runs/phase-09/agent-reports/p9-repair-14-test-engineer-report.md
[rep15]: agent-runs/phase-09/agent-reports/p9-repair-15-rag-engineer-report.md
[rep16]: agent-runs/phase-09/agent-reports/p9-repair-16-test-engineer-report.md
[pass6]: agent-runs/phase-09/agent-reports/p9-wo-03-documentation-engineer-pass6-report.md
[review4]: agent-runs/phase-09/reviews/round-04-p9-wo-04-code-reviewer.md
[rep17]: agent-runs/phase-09/agent-reports/p9-repair-17-rag-engineer-report.md
[v01]: agent-runs/phase-09/verification/p9-wo-01/sbt-check.log
[v02]: agent-runs/phase-09/verification/p9-wo-02/sbt-check.log
[b02]: agent-runs/phase-09/verification/p9-wo-02/benchmark-results-v1.jsonl
[spot]: agent-runs/phase-09/verification/p9-wo-02/spot-check-list.md
[vr01dir]: agent-runs/phase-09/verification/p9-repair-01/
[vr01f12]: agent-runs/phase-09/verification/p9-repair-01/rag-repair01spec-before-f12budget-f15.log
[vr02]: agent-runs/phase-09/verification/p9-repair-02/sbt-check.log
[br02]: agent-runs/phase-09/verification/p9-repair-02/benchmark-results-v1.jsonl
[vr03dir]: agent-runs/phase-09/verification/p9-repair-03/
[v03]: agent-runs/phase-09/verification/p9-repair-03/sbt-check.log
[br03]: agent-runs/phase-09/verification/p9-repair-03/benchmark-results-v1.jsonl
[vr03before]: agent-runs/phase-09/verification/p9-repair-03/rag-repair03spec-before.log
[vr04dir]: agent-runs/phase-09/verification/p9-repair-04/
[v04]: agent-runs/phase-09/verification/p9-repair-04/sbt-check.log
[br04]: agent-runs/phase-09/verification/p9-repair-04/benchmark-results-v1.jsonl
[vr05dir]: agent-runs/phase-09/verification/p9-repair-05/
[v05]: agent-runs/phase-09/verification/p9-repair-05/sbt-check.log
[br05]: agent-runs/phase-09/verification/p9-repair-05/benchmark-results-v1.jsonl
[v05before]: agent-runs/phase-09/verification/p9-repair-05/rag-repair05spec-before.log
[vr06dir]: agent-runs/phase-09/verification/p9-repair-06/
[v06]: agent-runs/phase-09/verification/p9-repair-06/sbt-check.log
[br06]: agent-runs/phase-09/verification/p9-repair-06/benchmark-results-v1.jsonl
[vr07dir]: agent-runs/phase-09/verification/p9-repair-07/
[v07]: agent-runs/phase-09/verification/p9-repair-07/sbt-check.log
[v07before]: agent-runs/phase-09/verification/p9-repair-07/rag-repair07spec-before.log
[vr08dir]: agent-runs/phase-09/verification/p9-repair-08/
[v08]: agent-runs/phase-09/verification/p9-repair-08/sbt-check.log
[br08]: agent-runs/phase-09/verification/p9-repair-08/benchmark-results-v1.jsonl
[vr09dir]: agent-runs/phase-09/verification/p9-repair-09/
[v09]: agent-runs/phase-09/verification/p9-repair-09/sbt-check.log
[v09before]: agent-runs/phase-09/verification/p9-repair-09/rag-repair09spec-before.log
[v09scope]: agent-runs/phase-09/verification/p9-repair-09/rag-scope-addition-before.log
[v09test1]: agent-runs/phase-09/verification/p9-repair-09/rag-test-1.log
[v09test]: agent-runs/phase-09/verification/p9-repair-09/rag-test.log
[vr10dir]: agent-runs/phase-09/verification/p9-repair-10/
[v10]: agent-runs/phase-09/verification/p9-repair-10/sbt-check.log
[br10]: agent-runs/phase-09/verification/p9-repair-10/benchmark-results-v1.jsonl
[v10attempt1]: agent-runs/phase-09/verification/p9-repair-10/sbt-check-attempt-1-scalafmt.log
[vr11dir]: agent-runs/phase-09/verification/p9-repair-11/
[v11]: agent-runs/phase-09/verification/p9-repair-11/sbt-check.log
[v11before]: agent-runs/phase-09/verification/p9-repair-11/rag-repair11spec-before.log
[v11after3]: agent-runs/phase-09/verification/p9-repair-11/rag-repair11spec-after-3.log
[vr12dir]: agent-runs/phase-09/verification/p9-repair-12/
[v12]: agent-runs/phase-09/verification/p9-repair-12/sbt-check.log
[br12]: agent-runs/phase-09/verification/p9-repair-12/benchmark-results-v1.jsonl
[v12t1]: agent-runs/phase-09/verification/p9-repair-12/targeted-1.log
[v12t2]: agent-runs/phase-09/verification/p9-repair-12/targeted-2.log
[r12-1]: agent-runs/phase-09/verification/p9-repair-12/r12-1-kaiming-he.jsonl
[r12-2]: agent-runs/phase-09/verification/p9-repair-12/r12-2-field-bridge.jsonl
[vr13dir]: agent-runs/phase-09/verification/p9-repair-13/
[v13]: agent-runs/phase-09/verification/p9-repair-13/sbt-check.log
[v13before]: agent-runs/phase-09/verification/p9-repair-13/rag-repair13spec-before.log
[v13after]: agent-runs/phase-09/verification/p9-repair-13/rag-repair13spec-after-1.log
[v13test]: agent-runs/phase-09/verification/p9-repair-13/rag-test.log
[vr14dir]: agent-runs/phase-09/verification/p9-repair-14/
[v14]: agent-runs/phase-09/verification/p9-repair-14/sbt-check.log
[br14]: agent-runs/phase-09/verification/p9-repair-14/benchmark-results-v1.jsonl
[vr15dir]: agent-runs/phase-09/verification/p9-repair-15/
[v15]: agent-runs/phase-09/verification/p9-repair-15/sbt-check.log
[v15before]: agent-runs/phase-09/verification/p9-repair-15/rag-repair15spec-before.log
[v15after]: agent-runs/phase-09/verification/p9-repair-15/rag-repair15spec-after-2.log
[v15test]: agent-runs/phase-09/verification/p9-repair-15/rag-test.log
[vr16dir]: agent-runs/phase-09/verification/p9-repair-16/
[v16]: agent-runs/phase-09/verification/p9-repair-16/sbt-check.log
[br16]: agent-runs/phase-09/verification/p9-repair-16/benchmark-results-v1.jsonl
[r16-1]: agent-runs/phase-09/verification/p9-repair-16/r16-1-who-which-person-references.jsonl
[r16-2]: agent-runs/phase-09/verification/p9-repair-16/r16-2-over-refusal-controls.jsonl
[vr17dir]: agent-runs/phase-09/verification/p9-repair-17/
[v17]: agent-runs/phase-09/verification/p9-repair-17/sbt-check.log
[v17before]: agent-runs/phase-09/verification/p9-repair-17/rag-repair17spec-before.log
[v17before2]: agent-runs/phase-09/verification/p9-repair-17/rag-repair17spec-before-2.log
[v17after]: agent-runs/phase-09/verification/p9-repair-17/rag-repair17spec-after.log
[v17test]: agent-runs/phase-09/verification/p9-repair-17/rag-test.log
[vr18dir]: agent-runs/phase-09/verification/p9-repair-18/
[v18]: agent-runs/phase-09/verification/p9-repair-18/sbt-check.log
[br18]: agent-runs/phase-09/verification/p9-repair-18/benchmark-results-v1.jsonl
[vr18work]: agent-runs/phase-09/verification/p9-repair-18/work/
[rep18]: agent-runs/phase-09/agent-reports/p9-repair-18-test-engineer-report.md
[pass7]: agent-runs/phase-09/agent-reports/p9-wo-03-documentation-engineer-pass7-report.md
[review5]: agent-runs/phase-09/reviews/round-05-p9-wo-04-code-reviewer.md
[pass8]: agent-runs/phase-09/agent-reports/p9-wo-03-documentation-engineer-pass8-report.md
[review6]: agent-runs/phase-09/reviews/round-06-p9-wo-04-code-reviewer.md
[rep19]: agent-runs/phase-09/agent-reports/p9-repair-19-rag-engineer-report.md
[vr19dir]: agent-runs/phase-09/verification/p9-repair-19/
[v19]: agent-runs/phase-09/verification/p9-repair-19/sbt-check.log
[v19before]: agent-runs/phase-09/verification/p9-repair-19/rag-repair19spec-before.log
[v19before2]: agent-runs/phase-09/verification/p9-repair-19/rag-repair19spec-before-2.log
[v19after]: agent-runs/phase-09/verification/p9-repair-19/rag-repair19spec-after.log
[v19test]: agent-runs/phase-09/verification/p9-repair-19/rag-test.log
[rep20]: agent-runs/phase-09/agent-reports/p9-repair-20-test-engineer-report.md
[vr20dir]: agent-runs/phase-09/verification/p9-repair-20/
[vr20work]: agent-runs/phase-09/verification/p9-repair-20/work/
[v20]: agent-runs/phase-09/verification/p9-repair-20/sbt-check.log
[br20]: agent-runs/phase-09/verification/p9-repair-20/benchmark-results-v1.jsonl
[r16-1-20]: agent-runs/phase-09/verification/p9-repair-20/r16-1-who-which-person-references.jsonl
[r16-2-20]: agent-runs/phase-09/verification/p9-repair-20/r16-2-over-refusal-controls.jsonl
[r18-1-20]: agent-runs/phase-09/verification/p9-repair-20/r18-1-object-after-with.jsonl
[r18-2-20]: agent-runs/phase-09/verification/p9-repair-20/r18-2-with-controls.jsonl
[r18-3-20]: agent-runs/phase-09/verification/p9-repair-20/r18-3-own-phrase-answered.jsonl
[r18-4-20]: agent-runs/phase-09/verification/p9-repair-20/r18-4-own-phrase-refused.jsonl
[r18-5-20]: agent-runs/phase-09/verification/p9-repair-20/r18-5-reason-self-check.jsonl
[r20-1]: agent-runs/phase-09/verification/p9-repair-20/r20-1-copular-of-their.jsonl
[r20-2]: agent-runs/phase-09/verification/p9-repair-20/r20-2-partitive-of-their.jsonl
[r20-3]: agent-runs/phase-09/verification/p9-repair-20/r20-3-who-of-their.jsonl
[r20-4]: agent-runs/phase-09/verification/p9-repair-20/r20-4-controls.jsonl
[r20-5]: agent-runs/phase-09/verification/p9-repair-20/r20-5-invariant-self-check.jsonl
[r20-6]: agent-runs/phase-09/verification/p9-repair-20/r20-6-population-noun-observation.jsonl
[p8r04]: agent-runs/phase-08/verification/p8-repair-04/sbt-check.log
[p7gate]: agent-runs/phase-07/human-gate.md
[p8gate]: agent-runs/phase-08/human-gate.md
[storage]: storage.md
[lm]: ../modules/rag/src/main/scala/org/scholarchain/rag/llm/LanguageModel.scala
[local]: ../modules/rag/src/main/scala/org/scholarchain/rag/llm/LocalLanguageModel.scala
[wf]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala
[planner]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/QueryPlanner.scala
[resolver]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/ResearcherResolver.scala
[coverage]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/QuestionCoverage.scala
[covlists]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/CoverageLists.scala
[fold]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/NameFold.scala
[stages]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphStages.scala
[tpl]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphTemplates.scala
[rss]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/RunScopedStore.scala
[eb]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/EvidenceBuilder.scala
[facts]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/EvidenceFacts.scala
[gapnotes]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/GapNotes.scala
[syn]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/AnswerSynthesis.scala
[cv]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimVerifier.scala
[render]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimRender.scala
[ctext]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimText.scala
[audit]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/QueryAudit.scala
[settings]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala
[prompts]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/Prompts.scala
[safe]: ../modules/rag/src/main/scala/org/scholarchain/rag/safety/SafeText.scala
[untrusted]: ../modules/rag/src/main/scala/org/scholarchain/rag/safety/UntrustedText.scala
[cw]: ../modules/rag/src/main/resources/org/scholarchain/rag/coverage/common-words-v1.txt
[pl]: ../modules/rag/src/main/resources/org/scholarchain/rag/coverage/places-v1.txt
[sctx]: ../modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticContext.scala
[scb]: ../modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticContextBuilder.scala
[sret]: ../modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticRetriever.scala
[models]: ../modules/rag/src/main/scala/org/scholarchain/rag/embedding/EmbeddingModels.scala
[enums]: ../modules/core/src/main/scala/org/scholarchain/core/Enums.scala
[core-sv]: ../modules/core/src/main/scala/org/scholarchain/core/SchemaVersions.scala
[graph]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/Graph.scala
[svc-limits]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/ServiceLimits.scala
[pplan]: ../prompts/planner/query-plan-v1.md
[psyn1]: ../prompts/synthesis/answer-synthesis-v1.md
[psyn2]: ../prompts/synthesis/answer-synthesis-v2.md
[psyn3]: ../prompts/synthesis/answer-synthesis-v3.md
[psyn4]: ../prompts/synthesis/answer-synthesis-v4.md
[psyn5]: ../prompts/synthesis/answer-synthesis-v5.md
[psyn6]: ../prompts/synthesis/answer-synthesis-v6.md
[pctx2]: ../prompts/synthesis/semantic-context-v2.md
[pctx1]: ../prompts/synthesis/semantic-context-v1.md
[tpl1]: ../prompts/graph-templates/rag-graph-templates-v1.md
[schemas]: ../prompts/schemas/
[audit-schema]: ../prompts/schemas/rag-query-audit-v1.schema.json
[fixtures]: ../modules/rag/src/test/resources/fixtures/p7-wo-02b/
[fakes]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/RuntimeFakes.scala
[wfspec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/CollaborationWorkflowSpec.scala
[resspec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/ResearcherResolverSpec.scala
[tplspec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/GraphTemplatesSpec.scala
[injspec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/PromptInjectionSpec.scala
[qpspec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/QueryPlannerSpec.scala
[cvspec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/ClaimVerifierSpec.scala
[r01spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair01Spec.scala
[r03spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair03Spec.scala
[r05spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair05Spec.scala
[r09spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair09Spec.scala
[r11spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair11Spec.scala
[r13spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair13Spec.scala
[r15spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair15Spec.scala
[r17spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair17Spec.scala
[r19spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair19Spec.scala
[pfspec]: ../modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala
[lmspec]: ../modules/rag/src/test/scala/org/scholarchain/rag/llm/LanguageModelSpec.scala
[rbspec]: ../modules/rag/src/test/scala/org/scholarchain/rag/runtime/RuntimeBehaviourSpec.scala
[v2spec]: ../modules/rag/src/test/scala/org/scholarchain/rag/context/SemanticContextV2Spec.scala
[queries]: ../tests/adversarial/src/test/resources/benchmark/benchmark-queries-v1.jsonl
[kf1]: ../tests/adversarial/src/test/resources/benchmark/benchmark-known-failures-v1.jsonl
[kf2]: ../tests/adversarial/src/test/resources/benchmark/benchmark-known-failures-v2.jsonl
[kf3]: ../tests/adversarial/src/test/resources/benchmark/benchmark-known-failures-v3.jsonl
[derive]: ../tests/adversarial/benchmark/derive_labels_v1.py
[runner]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9BenchmarkRunnerSpec.scala
[bench]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Bench.scala
[kit]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Kit.scala
[p9r06spec]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair06Spec.scala
[p9r12spec]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair12Spec.scala
[p9r14spec]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair14Spec.scala
[p9r16spec]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair16Spec.scala
[p9r18spec]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair18Spec.scala
[p9r20spec]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair20Spec.scala
[injgate]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateInjectionSpec.scala
[p11rs]: agent-runs/phase-11/run-status.md
[p11rep01]: agent-runs/phase-11/agent-reports/p11-repair-01-rag-engineer-report.md
[p11rep13]: agent-runs/phase-11/agent-reports/p11-repair-13-rag-engineer-report.md
[p11b13]: agent-runs/phase-11/verification/p11-repair-13/before.log
[p11g13]: agent-runs/phase-11/verification/p11-repair-13/gate.log
[p11ga13]: agent-runs/phase-11/verification/p11-repair-13/gate-adversarial.log
[p11rep15]: agent-runs/phase-11/agent-reports/p11-repair-15-rag-engineer-report.md
[p11rep16]: agent-runs/phase-11/agent-reports/p11-repair-16-rag-engineer-report.md
[p11b01]: agent-runs/phase-11/verification/p11-repair-01/before.log
[p11g01]: agent-runs/phase-11/verification/p11-repair-01/gate.log
[p11b15]: agent-runs/phase-11/verification/p11-repair-15/before.log
[p11g15]: agent-runs/phase-11/verification/p11-repair-15/gate.log
[p11b16]: agent-runs/phase-11/verification/p11-repair-16/before.log
[p11g16]: agent-runs/phase-11/verification/p11-repair-16/gate.log
[p11rep18]: agent-runs/phase-11/agent-reports/p11-repair-18-rag-engineer-report.md
[p11b18]: agent-runs/phase-11/verification/p11-repair-18/before.log
[p11g18]: agent-runs/phase-11/verification/p11-repair-18/gate.log
[p11t19]: agent-runs/phase-11/agent-reports/p11-repair-19-test-engineer-report.md
[p11t24]: agent-runs/phase-11/agent-reports/p11-repair-24-test-engineer-report.md
[p11g19]: agent-runs/phase-11/verification/p11-repair-19/gate.plain.log
[p11rv2]: agent-runs/phase-11/reviews/round-02-p11-wo-03-code-reviewer.md
[p11drev1]: agent-runs/phase-11/reviews/docs-round-01-p11-wo-03-code-reviewer.md
[p11wo05]: agent-runs/phase-11/verification/p11-wo-05/sbt-check.plain.log
[p11wo05end]: agent-runs/phase-11/verification/p11-wo-05/end.txt
[p11wo05b]: agent-runs/phase-11/verification/p11-wo-05b/sbt-check.plain.log
[p11wo06]: agent-runs/phase-11/verification/p11-wo-06/sbt-check.plain.log
[p11wo07]: agent-runs/phase-11/verification/p11-wo-07/sbt-check.plain.log
[p11wo07start]: agent-runs/phase-11/verification/p11-wo-07/start.txt
[p11wo07end]: agent-runs/phase-11/verification/p11-wo-07/end.txt
[p11wo07diff]: agent-runs/phase-11/verification/p11-wo-07/code-diff-sha256.txt
[sfail]: ../modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticFailure.scala
[pfaults]: ../modules/rag/src/main/scala/org/scholarchain/rag/safety/PortFaults.scala
[psyn7]: ../prompts/synthesis/answer-synthesis-v7.md
[psyn8]: ../prompts/synthesis/answer-synthesis-v8.md
[pplan2]: ../prompts/planner/query-plan-v2.md
[p14rep02]: agent-runs/phase-14/agent-reports/p14-wo-02-rag-engineer-report.md
[p14rep03]: agent-runs/phase-14/agent-reports/p14-wo-03-service-engineer-report.md
[p14rep04]: agent-runs/phase-14/agent-reports/p14-wo-04-rag-engineer-report.md
[p14rep05]: agent-runs/phase-14/agent-reports/p14-wo-05-pin-updates-reports.md
[ef4]: ../prompts/schemas/rag-evidence-fact-v4.schema.json
[si4]: ../prompts/schemas/rag-synthesis-input-v4.schema.json
[p13b4]: agent-runs/phase-13b/agent-reports/p13b-b4-storage-engineer-report.md
[p13b5]: agent-runs/phase-13b/agent-reports/p13b-b5-rag-engineer-report.md
[p13b5r1]: agent-runs/phase-13b/agent-reports/p13b-b5-repair-01-rag-engineer-report.md
[p13b5r2]: agent-runs/phase-13b/agent-reports/p13b-b5-repair-02-rag-engineer-report.md
[p13b6]: agent-runs/phase-13b/agent-reports/p13b-b6-service-engineer-report.md
[p13b6r1]: agent-runs/phase-13b/agent-reports/p13b-b6-repair-01-service-engineer-report.md
[p13bstatus]: agent-runs/phase-13b/part-b/run-status.md
[p13bv10]: agent-runs/phase-13b/reviews/part-b-round-10-repairs-code-reviewer.md
[models4]: ../prompts/models/models-v4.md
[p13b6r2]: agent-runs/phase-13b/agent-reports/p13b-b6-repair-02-service-engineer-report.md
[p13b6r34]: agent-runs/phase-13b/agent-reports/p13b-b6-repair-03-04-service-engineer-report.md
[p13b7f6]: agent-runs/phase-13b/agent-reports/p13b-b7-follow-06-infra-engineer-report.md
[p13b5r3]: agent-runs/phase-13b/agent-reports/p13b-b5-repair-03-rag-engineer-report.md
[p13bchk54]: agent-runs/phase-13b/part-b/verification/p13b-b5-repair-04-b6-repair-04-sbt-check.txt
[p13bchk8r1]: agent-runs/phase-13b/part-b/verification/p13b-b8-repair-01-sbt-check.txt
[p13b8r1]: agent-runs/phase-13b/agent-reports/p13b-b8-repair-01-test-engineer-report.md
