# Phase 5 requirement traceability — 2026-11-07

Written by the orchestrator. Sources: README.md "Phase 5: implement entity resolution" (lines 1200-1248), the work-order gate, and [acceptance-checklist.md](acceptance-checklist.md). Status key: IMPLEMENTED (code exists, tests exist, verified by a captured `sbt check`), REVIEWED (a technical verdict exists), HUMAN-INPUT (waits on you), PENDING (not started or needs evidence). A file existing does not satisfy a requirement; each row names what was inspected.

Verification evidence for the current tree: [round 20](verification/round20-orchestrator-sbt-check.txt), exit 0 captured, fingerprint `3e296015…`.
Review evidence: latest saved reviews are [review round 9-10](reviews/review-round-9-and-10.md) (technical APPROVE WITH CONDITIONS; gate REQUEST CHANGES). A fresh review on the current tree is in progress.

| # | Requirement | Source | Artifact | Owner | Validation / evidence | Status | Next action |
|---|---|---|---|---|---|---|---|
| R1 | Exact ID rules: DOI, arXiv, ORCID, OpenAlex, Semantic Scholar, repo URL | README P5 WO | modules/entity-resolution/src/main/** (identifier rules) | entity-resolution-engineer | adversarial and module specs; round 20 tests pass | IMPLEMENTED | none unless review finds a defect |
| R2 | Normalization: Unicode, punctuation, whitespace, markup, initials, name order, DOI prefixes | README P5 WO | normalization code, module README | entity-resolution-engineer | specs in tests/adversarial erpipeline | IMPLEMENTED | fresh review |
| R3 | Feature functions (name, initials, author order, coauthor overlap, affiliation, IDs, title, year, venue, citation evidence, source reliability) | README P5 WO | feature code; module README feature definitions | entity-resolution-engineer | specs; docs/entity-resolution.md | IMPLEMENTED (citation-neighborhood evidence: only when available; check in review) | confirm in review whether citation evidence is implemented or absent |
| R4 | Versioned scoring policy | README P5 WO | policy version constants (er-resolve/7) | entity-resolution-engineer | policy-version tests | IMPLEMENTED | none |
| R5 | Separate thresholds for accepted, rejected, unresolved | README P5 WO | threshold config | entity-resolution-engineer | sensitivity tests | IMPLEMENTED | sensitivity analysis needs labels (R13) |
| R6 | Conflict detection when authoritative IDs disagree | README P5 WO; acceptance | conflict logic | entity-resolution-engineer | Erp* conflict specs | IMPLEMENTED | none |
| R7 | LLM adjudication only in bounded unresolved band | README P5 WO | LLM boundary code | entity-resolution-engineer | LLM boundary tests | IMPLEMENTED structurally | none |
| R8 | Strict JSON schema for LLM with accept, reject, abstain | README P5 WO | schema code | entity-resolution-engineer | schema tests | IMPLEMENTED | none |
| R9 | No LLM call alters source records or creates IDs outside candidates | README P5 WO | candidate-bound check | entity-resolution-engineer | adversarial LLM tests | IMPLEMENTED | none |
| R10 | Cache LLM adjudications by input hash, prompt, model, policy version | README P5 WO | cache key code | entity-resolution-engineer | cache-key tests | IMPLEMENTED | review to confirm invalidation |
| R11 | Accepted, rejected, unresolved, conflict outputs | README P5 WO | output writers | entity-resolution-engineer | resolve tests | IMPLEMENTED | none |
| R12 | Review queue for human-labeled examples | README P5 WO | review-queue/** | entity-resolution-engineer | queue manifest hashes | IMPLEMENTED (queue is UNREVIEWED; no labels) | regenerate once after expansion |
| R13 | At least 200 manually reviewed candidate pairs | README eval; acceptance | batch-labeling-sheet, final batch | human | none | HUMAN-INPUT | expansion record, one regeneration, human labels |
| R14 | Precision, recall, F1, confusion matrix, coverage, separate identity and work tasks | README eval | er-evaluation/5 tooling | entity-resolution-engineer | evaluation tests | IMPLEMENTED (tooling); metrics PENDING | needs labels |
| R15 | Metrics by match path (exact ID, deterministic bibliographic, probabilistic, LLM) | README eval | evaluation report | entity-resolution-engineer | tests | IMPLEMENTED (tooling); metrics PENDING | needs labels |
| R16 | Error analysis: at least 10 FP and 10 FN when available | README eval | evaluation report | entity-resolution-engineer | none yet | PENDING | after labels |
| R17 | Threshold sensitivity analysis | README eval | evaluation report | entity-resolution-engineer | none yet | PENDING | after labels |
| R18 | Run sbt check and the gold-set evaluation; report policy, features, thresholds, model/prompt versions, confusion matrix, unresolved rate, errors | README P5 WO | sbt check captured; evaluation-summary.md | orchestrator; entity-resolution-engineer | round 20 for sbt; evaluation not run | PARTIAL | evaluation after labels |
| R19 | Gate: exact ID conflicts do not silently merge | README gate | conflict logic | entity-resolution-engineer | specs | IMPLEMENTED | review confirms |
| R20 | Gate: LLM can abstain | README gate | schema | entity-resolution-engineer | specs | IMPLEMENTED | none |
| R21 | Gate: evaluation examples traceable to source records | README gate | queue source references | entity-resolution-engineer | queue tests | IMPLEMENTED | none |
| R22 | Gate: gold labels human-reviewed | README gate | labels | human | none | HUMAN-INPUT | labels |
| R23 | Gate: precision and recall reported separately | README gate | evaluation report | entity-resolution-engineer | tooling | PENDING (metrics) | after labels |
| R24 | Gate: reviewer verifies no leakage from labels into matching | README gate | leakage check | code-reviewer | fresh review in progress | PENDING | final review |
| R25 | Labeling instruction (human-adopted text) | human decision 2026-11-06 | modules/entity-resolution/README.md | entity-resolution-engineer | wording restored (round 19/20 tree) | IMPLEMENTED; human wording check PENDING | you confirm wording |
| R26 | Work-version convention | human decision 2026-11-06 | same README | entity-resolution-engineer | same | IMPLEMENTED; human wording check PENDING | you confirm wording |
| R27 | Bounded data expansion (400 works, 10 MB payload, 1 MB per file, 3 MB committed) | human decision item 4 | datasets/** | dataset-engineer | not started | HUMAN-INPUT | you save expansion record |
| R28 | Frozen calibration/held-out split, 60/40 grouped, leakage verified | human decision item 7 | split tooling | entity-resolution-engineer | split tests | IMPLEMENTED (tooling); split PENDING | after labels |
| R29 | Repeat local runs deterministic, provenance complete | acceptance | run manifests | entity-resolution-engineer | replay tests | PARTIAL (determinism shown for queue; evaluation pending) | replay after labels |
| R30 | Phase 6 handoff: CanonicalLinks, review flags, links/schemas | human decision item 8 | handoff-phase6.md | documentation-engineer | not written | PENDING | write after evaluation |
| R31 | Phase 4 intake JSON-lines, export reproducible | human decision item 8 | hadoop export, er intake | hadoop-engineer | round 14 notes | IMPLEMENTED; end-to-end replay pending | replay |
| R32 | Real-model LLM metrics NOT RUN unless authorized | human decision item 9 | evaluation report | orchestrator | NOT RUN | NOT RUN (by design) | your authorization if wanted |
| R33 | Summary, evaluation report, Phase 6 handoff, human worksheet | acceptance | orchestrator-summary.md, evaluation-summary.md, handoff-phase6.md, drafts | orchestrator; documentation-engineer | worksheet drafted; others not written | PARTIAL | write after evaluation |
| R34 | Independent full Phase 5 reviewer verdict exactly APPROVE on final tree | acceptance | reviews/ | code-reviewer | fresh review pending | PENDING | repair loop |
| R35 | Human acceptance | acceptance | docs/agent-runs/phase-05/human-gate.md | human only | — | HUMAN-INPUT | you decide |

## Caveat on IMPLEMENTED rows

Rows marked IMPLEMENTED rest on the owning agent's reports and on the captured `sbt check` totals, not on a line-by-line inspection by the orchestrator. The fresh code-reviewer pass is the independent check for them; any row it contradicts reverts to PENDING.

## Distinct statuses (never merged)

- Implementation delivered: R1–R12, R19–R21, R25–R26 (module code and tests), subject to review.
- Technical review APPROVE: NOT YET on the current tree. Latest saved verdict is APPROVE WITH CONDITIONS (round 9-10).
- Human-reviewed labels available: NO (R13, R22).
- Evaluation and leakage review complete: NO (R14–R17, R23–R24, R28).
- Full-gate independent review APPROVE: NO.
- Human acceptance: NO (R35).
