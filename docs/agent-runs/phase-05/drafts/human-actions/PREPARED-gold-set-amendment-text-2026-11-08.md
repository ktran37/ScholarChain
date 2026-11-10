Written for: the human architect, who writes and signs the amendment record. Draft text only; not a record.

# Draft text for a human-written evaluation-requirement amendment — DRAFT — NOT APPROVED, NOT SIGNED

Protected record note: the amendment record must be written by the human at `docs/agent-runs/phase-05/human-gate-evaluation-amendment.md` (or the path the human chooses). No agent writes it. This draft exists only so the human can edit and sign it. It takes effect only when the human signs it.

## Amendment (proposed wording; Option 1 of `PREPARED-gold-set-proposal-2026-11-08.md`)

1. Requirement affected: README.md, Phase 5 evaluation requirement "At least 200 manually reviewed candidate pairs" and the Required dataset scope item "At least 200 manually reviewed entity-match examples in the evaluation gold set."
2. Decision: [human to choose: (a) defer the human-reviewed gold set to a later phase; or (b) reduce the requirement to N = ____ manually reviewed pairs, with the limitation stated].
3. Reason: no suitable human-reviewed external gold set was found that meets the license, per-pair review, identifier, and work-version criteria; the repository holds no human labels; the human has stated it will not supply the labels for the 200-pair batch.
4. Effect on the gate: the Phase 5 quality-evaluation gate is recorded as UNMET (or PARTIAL under option b). Phase 5 acceptance, if any, is an engineering acceptance with this gate open. Nothing here marks the gate as passed.
5. Claims that remain UNSUPPORTED in the final report (must be stated in full):
   - precision, recall and F1 against human labels, for researcher identity and for work resolution, reported separately;
   - confusion matrices by task and by match path (exact ID, deterministic bibliographic, probabilistic, LLM-adjudicated);
   - error analysis (10 false positives and 10 false negatives on labels);
   - threshold sensitivity on labels;
   - calibration and held-out split results on labels (the split design is in place; no labeled results exist);
   - the human-reviewed negative count (zero);
   - CJK and hard-negative coverage targets (CJK 0 in both tasks in the frozen batch);
   - real-model LLM adjudication metrics (NOT RUN).
6. Claims that remain SUPPORTED: deterministic reproduction of the review queue and frozen batch from recorded rules and hashes; provenance and hashes for each source record; candidate-generation counts (candidates, not truth); validator and split mechanisms and their compatibility tests; source-established relationships recorded as documentation (not labels).
7. Not authorized by this amendment: labels of any kind, a batch freeze, any download or acquisition, any cost, any commit, any deployment, or Phase 6.
8. Signature: Name: ______ Date: ______ Signature: ______ (human only)
