# Prepared Phase 5 human review worksheet

DRAFT ONLY. Not approval, not a human-written gate record. Evidence references are filled by the orchestrator during execution; decisions and signature are for the human.

## Status of the packet (orchestrator, 2026-11-06; see `run-status.md`, which is authoritative)

- Implementation/tree reviewed: round 6 reviewed tree-id `4ed64a93...ea35` and returned code APPROVE (technical only); a final `sbt check` after one docs pointer edit is recorded in `verification/round7-orchestrator-sbt-check.txt`.
- Independent full-gate APPROVE report: NONE. Rounds 1 to 4 returned REQUEST CHANGES; round 5 code APPROVE WITH CONDITIONS / gate REQUEST CHANGES; round 6 code APPROVE / gate REQUEST CHANGES (`reviews/review-round-1.md` to `-6.md`). Gate APPROVE is impossible without human labels and decisions.
- Current `sbt check` and adversarial evidence: orchestrator-run `sbt check` logs in `verification/` (latest: `round7-orchestrator-sbt-check.txt` when present, else `round6-orchestrator-sbt-check.txt`, each with tree-id before and after). Module-level adversarial coverage of the entity-resolution module is MISSING (build edge not approved).
- Gold-set version, manual reviewer provenance and reviewed pair count: NONE. 0 human labels. A 200-pair stratified batch exists but is UNREVIEWED (effective independent sample size 34; no CJK pair; no work hard negatives).
- Researcher/work metrics and leakage review: NOT RUN.
- Policy/threshold/prompt/model versions: policies `researcher-identity-policy/1` and `work-policy/1` UNCALIBRATED (accept 0.80, reject 0.30); LLM adjudication = deterministic local test doubles only, real-model metrics NOT RUN, real calls disabled.
- Phase 4 prerequisite resolution and H1-H5 disposition: see `run-status.md` baseline and `reviews/`; H2 key policy implemented in `modules/hadoop` and `modules/entity-resolution`, real-data CJK recall NOT RUN.
- Known limitations: `docs/entity-resolution.md` section 12.
- Reproduction instructions and output hashes: `docs/entity-resolution.md` section 11 and the module README; review-queue file hashes are in `verification/round6-orchestrator-sbt-check.txt` and `docs/entity-resolution.md` section 10.

## Decisions only the human can make (all OPEN)

0. Wording of the labeling instruction in `modules/entity-resolution/README.md` (lines 106-110; the meta-parenthetical at 108-110 must be removed once the wording is settled): the current two-sided wording is a proposal; settle it before labeling. A one-directional wording ("do not infer identity from a shared work or position alone") would bias labels on the rule-RI-D3 pairs.
1. Labels: at least 200 distinct human-reviewed pairs on the corrected batch (do not start until the orchestrator announces the batch is final), with real reviewer identity and timestamps. The human checks reviewer authenticity: the tool cannot prove who a reviewer is, and the production validator accepts the TEST-ONLY synthetic fixture reviewer name (accepted limit N7). Read the distinct reviewer values the evaluation report lists.
2. Whether UNSURE labels count toward the 200.
3. Build edge `adversarial -> entityResolution` (finding F5), required for independent module-level adversarial tests.
4. `hadoop-blocking/1` rule version: bump (new run IDs) or accept identical-ID limitation (finding F7).
5. Data expansion (CJK, work hard negatives, common surnames): `drafts/PREPARED-data-expansion-request.md`.
6. DOI-conflict policy (two different DOIs on one work are an authoritative CONFLICT except arXiv DOIs) and acceptability of deterministic rule RI-D3.
7. How to treat an ORCID-linked, name-rejected pair such as Latin/Cyrillic "Kravets" (RI-D2 does not transliterate; one RI-D3 edge on the committed queue is refused because of it).
8. Calibration/held-out split: 60/40 by default; only 34 independent components exist.
9. Scope of the Phase 4 intake adapter (JSON-lines only; SequenceFiles need export; the Phase 4 path cannot be evaluated against labels).
10. Acknowledge accepted limits: N3 (same work at different positions in different source records can join through a cross-work bridge), N7, the best-effort label guard (`queue`/`freeze-batch` refuse to regenerate when a filled label-like CSV sits beside them; files saved elsewhere or under another name are not seen), R4-6 (a record carrying both an arXiv DOI and a publisher DOI conflicts with everything on DOI; latent, no current input), the cross-script RI-D2 hard reject (Latin, Greek and Cyrillic are one script class for that rule), the scale run (30,000 pairs measured; 100,000 pairs / 200,000 items and memory NOT measured), run-scoped canonical IDs for clusters whose external ID collided (N1; Phase 6 must not assume `orcid:`/`doi:` canonical IDs and must build entities from CanonicalLinks, not from ACCEPTED decisions).

Human-only decision: NOT GIVEN.
Human reviewer/date/signature: NOT GIVEN.

After reviewing the completed packet, the human personally records ACCEPTED, REJECTED or CHANGES REQUIRED in `docs/agent-runs/phase-05/human-gate.md`. Agents do not create that record. Any commit remains subject to the user's instruction; the human records its actual hash only after it exists.
