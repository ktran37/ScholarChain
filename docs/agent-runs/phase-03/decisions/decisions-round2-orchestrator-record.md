# Phase 03 decisions after review round 2 (orchestrator's record of the human's answers)

**This is not a human-written record.** It is the orchestrator's note of four answers the human gave in the session to four questions the orchestrator asked (the AskUserQuestion tool, 2026-11-05). It is not a human gate, a ratification or an approval record, and it does not stand in for `human-gate.md`. The human can correct it or replace it with their own record. Reserved human-written names (`human-gate*.md`, `ratification*.md`, `commit.txt`) are deliberately not used here.

Source of the questions: `reviews/review-phase3-round2.md`, findings 1 and 2 and the open items F9 and F7 carried from `reviews/review-phase3-round1.md`.

| # | Question (short) | Options offered | Human's answer |
|---|---|---|---|
| D1 | Should the core DOI canonicalizer accept a leading `doi:`? (Real OpenAlex alias DOIs are written `doi:10.1145/337292.337434`; 8 of 40 sample works carry the DBLP DOI only in that form.) | Accept `doi:` (recommended by the orchestrator); Reject `doi:` and make every parser strip it | **Accept `doi:`** |
| D2 | How should Phase 3 handle the OpenAlex topic hierarchy (`subfields/1708`, `fields/17`, `domains/3`), concept IDs, keywords and publishers, which no node-ID grammar accepts? | Hierarchy levels only (recommended); Out of scope for now; Model all of them | **Hierarchy levels only.** Concepts, keywords and publishers are an explicit open question for later phases |
| D3 | Schema upgrades: keep lockstep (one codec per type, version inside provenance) or build per-version decoders now? | Keep lockstep (recommended); Versioned decoders now | **Keep lockstep** |
| D4 | `EvidenceItem.score`: one normalised [0, 1] score, or add a raw score field? | One normalised score (recommended); Add a raw score field | **One normalised score** |

All four answers match the option the orchestrator recommended. The orchestrator routed them to the domain-engineer as work items R1 (D1), R2 (D2), and scaladoc wording changes for D3 and D4 (no behaviour change).

## Not asked, so not decided

These remain open and are not covered by the answers above:

- F11: strict or lenient numeric strings in the JSON reader (the pinned lenient behaviour stays; open question recorded in `agent-reports/domain-engineer-rework-1-report.md`).
- The three domain-engineer assumptions the human was asked to confirm: a DOI containing a literal `%` is rejected (assumption 1); `ror:` values are 9 lower-case alphanumeric characters and the OpenAlex S/I/T prefix letters (assumption 3, partly supported by real sample values per the round 2 review); the placeholder allowlist of nine README names (assumption 6). Also the invented `<name>-venue/-institution/-topic` namespace convention (assumption 4), which the round 2 review says is unconfirmed.
- Whether a producer drops the ORCID or the mention when an ORCID has an invalid check digit (belongs to the entity-resolution owner).
- Privacy of the real author names and ORCID iDs in the committed DBLP, OpenAlex and Crossref samples.
- The fate of the unknown-origin material in `datasets/.cache/` (about 44 MB, now git-ignored, not deleted).
- Whether the domain-engineer's switch from a blocked Bash command to the Edit and Write tools is acceptable, and whether `factory-engineer` should narrow the guard's secret-word rule (a constitutional change). The round 2 reviewer read it as legitimate and left the decision to the human.
- The HOCON or YAML library approval record (blocks the config file reader).
- README illustrative JSON and ID examples that fail the new contract by design (documentation-engineer's file).
- Web verification of dataset licenses, URLs and sizes (the reviewer has no web access).
- Whether to commit, how to stage (by path, never `git add -A`), and the Phase 3 human gate itself.
