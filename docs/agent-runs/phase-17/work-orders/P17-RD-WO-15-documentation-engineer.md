# P17-RD-WO-15 documentation-engineer: D05 opening

Orchestrator work order, 2026-11-30. Owner: `documentation-engineer`.

Decision (the human, in chat, 2026-11-30): "Yes, reword D05". The human first said "i think i uesed 3" (datasets). The row stays "partial"; only its opening changes so that it leads with what was built.

## Do

In `README.md`, Deliverable index row D05, rewrite only the opening of the State cell so it reads, in substance: partial: three enrichment sources in the manifest and pipeline (OpenAlex, Crossref, ORCID); OpenAlex and Crossref are real bounded samples used on AWS; ORCID is synthetic in the committed samples and every AWS run, and real only as a bounded 63-record subset in one local rerun; DBLP works link to the real sources on the committed sample only, not in the Phase 15 AWS runs. Keep every later sentence and fact of the cell (the real ORCID subset details, the manifest status line, the links) unchanged, removing only what the new opening now repeats. No new number or claim; do not say "three real datasets" or "linked" for ORCID. Edit tool only; no other row or file. Link check over `README.md` (0 bad). Do not commit. End with the report contract and the old and new cell text.
