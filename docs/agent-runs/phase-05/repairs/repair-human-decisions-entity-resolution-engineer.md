# Human decisions of 2026-11-06, parts A and B: entity-resolution-engineer (CONDENSED by the orchestrator; AGENT-RAN claims)

STATUS: DONE (agent claim). Queue, batch and every file under `modules/entity-resolution/review-queue/` untouched (agent claims shasum equals round-7 list; orchestrator re-verifies). No label exists.

PART A
1. README labeling paragraph replaced with the human's verbatim text; meta-comment removed; "Work-version convention" subsection added (SAME WORK / DIFFERENT WORKS / UNSURE; different DOIs alone are never a label). Human should review that convention text before the batch is announced.
2. DOI handling consistent at record, pair and cluster level via `IdRules.doiSelfInconsistent` / `doiClash` (one preprint + one publisher DOI legitimate; two publisher DOIs or two different preprint DOIs conflict). `id-rules/1` -> `id-rules/2`. Behaviour change: two different preprint DOIs across records now CONFLICT at pair level. Tests `Round7DoiSpec` (9); fail-before recorded (Total 12, Failed 6). CONFLICT on different publisher DOIs documented as conservative automated outcome, not ground-truth NON_MATCH.
3. RI-D2 fires only for same-single-script alphabetic names; cross-script never RI-D2 rejects; held UNRESOLVED (CROSS_SCRIPT_NAME_NO_INDEPENDENT_EVIDENCE, RI-GUARD-CROSS-SCRIPT, recorded on DETERMINISTIC path with withheld REJECT as shadow). No person-specific case. `er-resolve/2` -> `/3`; policies `/1` -> `/2` (files renamed -2.json). RI-D3 unchanged, provisional. ResolveCli on queue, twice identical: old run-0f0da777... -> new run-37825dcb... (researcher rejected 9 -> 8, unresolved 75 -> 76; the moved pair is the former Kravets RI-D2 reject; work unchanged).
4. Split `entity-work-grouped-split/2`: UNSURE grouped with its component, excluded from calibration/metrics; manifest and report carry reviewed/decisive/UNSURE counts, per task/stratum/split coverage, reviewers list.
5. Production validator and CLIs reject TEST-ONLY/synthetic/fixture reviewers; test variant only `private[review]` (Scala visibility, not build-level separation).
6. README lists the seven acknowledged limitations.

PART B
1. Phase 4 fixture re-derived from real local run `run-b0a79192d40ed5333bdd078e11be8650` + `Phase4JsonlExport` (86/133/370 lines); SOURCE.txt rewritten. Provenance keeps absolute local paths (documented, unused).
2. End-to-end `ResolveCli --phase4-*` run, twice identical: run-2986e59e..., manifest sha256:98185cf3...; researcher input 95 (accepted 1, rejected 2, unresolved 43, invalid 49), work input 38 (conflict 36, invalid 2). Test added.
3. README: queue-path quality is not Phase 4 candidate-generation recall.
4. README records version/run-id changes.

Agent-run `sbt check` exit 0: core 632, entityResolution 364, hadoop 267, adversarial 257, build 83 (orchestrator run is evidence of record).
Stale outside module (documentation-engineer): `docs/entity-resolution.md` labeling wording (:391-395), id-rules/1 (:49, :63), RI-D2 (:114-121), hadoop-blocking/1 (:208, :561), hashes.
