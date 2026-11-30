# P17-RD-WO-14 code-reviewer: assignment move and billed cost reading

Saved by the orchestrator from the agent's final report, 2026-11-30.

**Verdict: APPROVE WITH CONDITIONS.** No HIGH or MEDIUM. Condition: finding 1. Findings 2 and 3 recommended; 4 to 6 notes.

## Findings

1. **LOW, condition:** `docs/demo-script.md:13` still says "The README asks that the demonstration not rely only on prerecorded screenshots"; that text is now in `docs/course-assignment.md` ("Demonstration requirements"). Owner: documentation-engineer.
2. **LOW:** `docs/experiments.md:588-590` (4.1): "The last reading may not include the final day's usage" now reads as the 2026-11-30 reading; say "That reading". Owner: documentation-engineer.
3. **LOW:** `README.md:437` ("State on ...") and D18 (`:458`) cite only P17-WO-12 and the 2026-11-28 gate, but the final report was edited after that gate (covered by `human-gate-redeploy-results.md`); D17 cites it, D18 does not. Owner: documentation-engineer.
4. **LOW (provenance):** the human's "Move to docs file" decision was recorded only in the WO-12 work order, not in `run-status.md`. Owner: orchestrator.
5. **INFO:** `scripts/README.md:1795` says "the root README subsection (documentation-engineer, P13-WO-03)"; that subsection is now in `docs/course-assignment.md`. Plain text, no broken link. Owner: infra-engineer, optional.
6. **INFO:** final report section 20 "actual bill is not recorded" became "not recorded separately" (defensible); `docs/experiments.md:586` label "after the Phase 17 redeploy and cleanup" is inferred (the human did not state the time of the reading); `README.md` ends with a blank line (kept for matrix byte identity).

## Verified

- Verbatim move: 3,341 lines and 171,438 bytes, matching the old range minus the matrix body, plus the intro and stub, minus the link-prefix edits, exactly; all 37 relative links rebased; both correction notes kept. Inferred from arithmetic and reading every link line; a direct diff was outside the reviewer allowlist.
- Matrix: `git diff` hunk boundaries show old lines 790 to 819 unchanged at new 465 to 494.
- Inbound links: all 15 new `course-assignment.md#...` anchors resolve; history pickaxe searches found no other file linking to removed or renamed anchors.
- README requirements: all items still in the submission part.
- Cost: 4.41, 6.89, 27.56 %, +2.40, +0.08, +2.48 consistent across README, experiments 4.1 and 4.4, final report; each reading a lower bound; the change "also holds anything else billed".
- D01, D03, D17: match the tag, both Phase 17 gates and the review verdicts.

## Report contract (abridged)

- STATUS: DONE. OWNER: code-reviewer. FILES CREATED/MODIFIED: none.
- RISKS: five commands blocked by the reviewer allowlist (`git -C`, backslash or dollar patterns, a quoted `|`), reissued as other plain read-only commands.
- NEXT GATE: owner fix of finding 1, re-check, then the human and the commit.

## Round 1 (2026-11-30)

documentation-engineer fixed findings 1, 2 and 3 and the finding 6 row label (`docs/demo-script.md:13`, `docs/experiments.md:586` and `:589`, `README.md:437` and `:458`; link check "3 files, 452 links, 451 relative (60 with anchors), 0 bad"). The orchestrator recorded the move decision in `run-status.md` (finding 4). Finding 5 (`scripts/README.md`, infra-engineer) left as plain text. Round 1 read by the orchestrator; not re-reviewed by code-reviewer.
