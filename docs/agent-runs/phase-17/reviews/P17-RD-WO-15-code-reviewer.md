# P17-RD-WO-15 code-reviewer: README D05 reword

Saved by the orchestrator from the agent's final report, 2026-11-30.

**Verdict: APPROVE WITH CONDITIONS.** D05 stays "partial"; no number added; ORCID is not called real-and-linked, and "three real datasets" is not claimed. Condition: finding 1.

## Findings

1. **MEDIUM (fact lost):** the old cell said synthetic ORCID "links to nothing in the committed samples and the AWS runs"; the new opening dropped it. Evidence: `datasets/dataset-manifest.yaml` `datasets.orcid.subset_rule.sample` ("They deliberately reference no real DBLP, OpenAlex or Crossref work"), README line 20 and line 269. With the new opening ("three enrichment sources in the manifest and pipeline") a reader may assume ORCID links. Owner: documentation-engineer.
2. **LOW:** "DBLP works link to the real sources" follows the real ORCID clause and may read as including ORCID; say "the two real ones (OpenAlex, Crossref)". Optional.
3. **INFO:** every other clause matches manifest line 40, README lines 20 and 269 to 271, and `subset_rule.integrated_run`; later sentences and links unchanged.
4. **INFO:** the dateline at README line 437 does not list D05. Orchestrator's call.

## Report contract (abridged)

- STATUS: DONE. OWNER: code-reviewer. FILES CREATED/MODIFIED: none.
- RISKS: two commands blocked by the reviewer allowlist (`git -C`, an escaped grep pattern), reissued as plain allowlisted commands.
- BLOCKED-ON EVIDENCE: the documentation-engineer link-check line was not supplied to the review.
- NEXT GATE: finding 1 fixed, re-review, then the commit.

## Round 1 (2026-11-30)

documentation-engineer restored "is synthetic and links to nothing" (finding 1), changed "the real sources" to "the two real ones (OpenAlex, Crossref)" (finding 2) and added D05 to the line 437 dateline (finding 4); link check "links 225 bad 0". Read by the orchestrator; not re-reviewed by code-reviewer.

## Round 2 (2026-11-30)

On the human's decision in chat ("Add it, then commit"), documentation-engineer changed the D05 opening to "four datasets in the manifest and pipeline, DBLP plus three enrichment sources (OpenAlex, Crossref, ORCID)" (manifest line 40); link check "links 225 bad 0". Read by the orchestrator; not re-reviewed by code-reviewer.
