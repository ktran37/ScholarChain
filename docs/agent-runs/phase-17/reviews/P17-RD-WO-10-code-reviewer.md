# P17-RD-WO-10 code-reviewer: video link change

Saved by the orchestrator from the agent's final report, 2026-11-30.

**Verdict: APPROVE WITH CONDITIONS.** Condition: finding 1. Findings 2 and 3 optional wording; 4 and 5 notes.

## Findings

1. **CONDITION:** `docs/demo-script.md:5` links to `verification/p17-redeploy/live/demo-check/`, untracked; commit it in the same commit, with the WO-09 and WO-10 work orders.
2. **LOW:** `docs/demo-script.md:3`: "9 min 50 s, covering all 22 items" next to the new "The human recorded the video ..." reads as a claim about the video's length and coverage. Say it describes the plan. Owner: documentation-engineer.
3. **INFO:** `docs/demo-script.md:5`: "The API responses shown for 2026-11-29" could read as "shown in the video"; "recorded on 2026-11-29" avoids it.
4. **INFO:** the nine demo-check JSON files: no account ID, ARN, e-mail address, home path, token or secret. The full RAG bucket name in `query-evidence.json` and the sample ORCID iDs (Phase 7 committed sample) are already committed elsewhere.
5. **INFO:** every changed place (`README.md:3`, `:268`, `:302`, `:459`; `reports/final/final-report.md:164`, `:442`; `docs/experiments.md:810-813`; `docs/demo-script.md:3`, `:5`, `:247`) matches the WO-09 facts; no duration or coverage claim added; no "not recorded yet" video statement left; course assignment text and matrix unchanged; no instructor quotation; relative links resolve (demo-check once committed); the two appended `run-status.md` lines match the facts.

## Report contract (abridged)

- STATUS: DONE. OWNER: code-reviewer. FILES CREATED/MODIFIED: none.
- RISKS: four commands blocked by the reviewer allowlist (`git -C`, a quoted `|` in a grep pattern, two backslash forms), rerun in allowed forms.
- MANUAL ACTION REQUIRED: the human confirms the YouTube link is the intended video and viewable (public or unlisted).
- NEXT GATE: commit by path with the demo-check folder and the two work orders.

## Round 1 (2026-11-30)

documentation-engineer fixed findings 2 and 3 in `docs/demo-script.md:3` and `:5` (link check "relative links checked: 79, bad: 0"). Read by the orchestrator; not re-reviewed by code-reviewer. Finding 1 is met by the commit, which stages the demo-check folder.
