# P17-LATE-03 documentation-engineer report (assembled by the orchestrator, 2026-11-28)

Work order (sent by the orchestrator as a message, recorded here): on branch `deduction-fixes`, fix README D05 now that the dataset manifest no longer says DRAFT (P17-LATE-02); replace the clause with a short accurate statement from the P17-LATE-02 report; keep D05 "partial"; check nothing else in the README top part or `docs/**` calls the manifest DRAFT. Prose only, no sbt, no commit.

STATUS: DONE
OWNER: documentation-engineer

FILES MODIFIED: `README.md` line 445 (D05, last clause of the State cell). Removed: "The manifest's status line still says DRAFT". New: "The manifest's status line (rewritten 2026-11-28, P17-LATE-02) records which human gates accepted which manifest version (Phases 3, 5 and 15, each within its quoted scope) and one gap with no human-written record: the 2026-11-20 DBLP Range request and the Experiment A sizing were approved in chat only ([report](docs/agent-runs/phase-17/agent-reports/P17-LATE-02-dataset-engineer.md))". The row still starts "partial:"; the ORCID shortfall text is unchanged.

COMMANDS RUN (each exit 0): `git branch --show-current` (`deduction-fixes`); reads of the P17-LATE-02 report and manifest lines 1 and 18-22 (line 20 begins "ACCEPTED WITH LIMITS by human gate records; ..."); `git status --short README.md docs/`; a unique-match `python3` replacement; DRAFT searches (`awk 'NR<462 && /DRAFT/'` over README.md: none; manifest-and-draft grep over `docs/*.md`, `reports/final/*.md`, `README.md`: none; `grep -rn "DRAFT" docs/*.md reports/final/*.md`: only `docs/rest-api.md:3`, the status of that document); link check on README.md.

VALIDATION RESULTS: "links checked: 4, broken: 0" (manifest, samples, scripts, the P17-LATE-02 report).

ASSUMPTIONS: "Phases 3, 5 and 15, each within its quoted scope" summarises the status value; the Phase 15 nuance is in the linked report. The agent's note that its P10-LATE-01c README edits are not on this branch is not correct: `deduction-fixes` was cut from `main` at `e021ac2`, which contains `b3466a9` (orchestrator note); the change is independent of them either way.

RISKS: the linked P17-LATE-02 report must be staged in the same commit; the Deliverable index header still says "State on 2026-11-24" (D05 dates its change inline). No hook or permission block.

NEXT GATE: code-reviewer review of `deduction-fixes`, then the human's approval.

## Round 2 (2026-11-28): code-reviewer findings 3 and 4

STATUS: DONE. `README.md` line 445 (D05): "and one gap with no human-written record: the 2026-11-20 DBLP Range request and the Experiment A sizing were approved in chat only (" replaced by "and four decisions made in chat on 2026-11-20 with no human-written record before them (the DBLP Range request, sizing by Hadoop work elements, the Experiment A target of about 10,500 works, keeping the unfiltered head prefixes); later human-written records accept their results, but none approves the Range request itself (". The rest of the row is unchanged. The agent read manifest line 20 itself and checked the wording against it. Link check: "links checked: 4, broken: 0". No hook block, no sbt, no commit.
