# P17-WO-06d and P17-WO-05d documentation-engineer: repair round 2

Source: `docs/agent-runs/phase-17/reviews/P17-WO-08-code-reviewer-A-round-2.md`. Common rules: `P17-COMMON-rules.md`. Text only; Edit or Write tools for edits.

Orchestrator check for R2-1: `docs/agent-runs/phase-17/verification/doi_overlap.py` and its output `doi-overlap.txt`: the A input (`head-496732`) and the B input (`head-4340672`) share 0 DOIs with the OpenAlex and Crossref samples (the extracts' sha256 equal the A and B manifests' input checksums, hex against base64); the committed DBLP sample shares 40. **Scope of the claim:** "none" is about DBLP works joined by DOI in the Phase 15 A and B pipeline runs. Phase 14 loaded the Phase 7 local pipeline output (the committed sample, which does link) into the AWS stores; check `releases/course-54260c8.json` and the Phase 14 report before writing, and keep the two apart. Linkage is shown locally on the committed real DBLP sample; cite its archived evidence.

- **WO-06d: `README.md`, `docs/data-lineage.md` (line 305 label only), `docs/evaluation.md` (R2-6 wording only).** R2-1, R2-4 (README:204), R2-5 (exact instructions in the catalog, naming committed work orders), R2-6.
- **WO-05d: `reports/final/final-report.md`, `docs/demo-script.md`.** R2-1, R2-2, R2-3, R2-4 (demo-script:174).

After this round the documents freeze for the commit: no other edits. Finish with the report contract and a per-finding table.
