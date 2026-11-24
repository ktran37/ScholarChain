# P17 common rules (part of every P17 work order)

Issued by the orchestrator, 2026-11-24. Read `docs/agent-runs/phase-17/prompt.md` first; its decisions apply.

1. Write only the files your work order names. Other agents write other files at the same time. Do not stage, commit, stash or switch branches.
2. Evidence first. Every number, run ID, hash and "it worked" statement links to a file in the repository (raw or derived evidence, a report, or code with a line). If you cannot find evidence, write "not recorded" or "not implemented". Never invent a result. Failures and negative results stay in.
3. Keep apart: shown on fixtures or locally; shown on AWS with real data; designed but not exercised. State optional components that were not built (for example OpenSearch).
4. Replay a command before documenting it when it is safe and offline. Commands that change AWS, call a paid model or need the live stack are documented from their archived run and marked "archived run, not replayed". Do not run sbt, `scripts/check.sh` or Docker builds (the orchestrator schedules them); cite `docs/agent-runs/phase-17/verification/check-baseline-ad262f3.log` or say the final run covers it.
5. No AWS call. No account ID, secret value, e-mail address (other than the README student line) or absolute home path in any file.
6. If a guard hook blocks a command, do not rephrase it; report it. Prefer the Read, Grep and Glob tools, and Write or Edit for files. Run one plain command per Bash call (no `;`, `&&` or pipes where avoidable), in the foreground.
7. Write for a grader: short paragraphs and tables, coherent prose, diagrams in Mermaid. Link to the long module references instead of copying them. Check that every relative link and anchor you write resolves.
8. Phases 15 and 16 superseded earlier statements such as "nothing has been called live yet"; check `docs/experiments.md` and `docs/evaluation.md` before repeating an older sentence.
9. End with the report contract: STATUS, OWNER, WORK ORDER, FILES CREATED, FILES MODIFIED, COMMANDS RUN, TEST RESULTS, VALIDATION RESULTS, ASSUMPTIONS, RISKS, MANUAL ACTION REQUIRED, BLOCKED-ON OWNER, BLOCKED-ON EVIDENCE, NEXT GATE. List only commands you really ran.
