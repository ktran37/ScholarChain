# P17-WO-06 documentation-engineer: submission README

File: `README.md` only. Common rules: `P17-COMMON-rules.md`. Insert the submission README at the top; keep the course text below it unchanged (D4), under a clear heading such as "Course assignment (kept for reference)"; do not touch the ratified matrix or the Phase 13 and 13b subsections except to correct a statement that Phases 14 to 16 made false, by a dated note.

Contents, in this order, short:

1. Title; student name and university email (Kim Ngan Tran, ktran70@uic.edu; from the gate records and git author); one-paragraph problem statement; project summary.
2. Architecture summary (one Mermaid diagram) and agentic workflow summary.
3. Required local software and AWS prerequisites; environment variable names without values.
4. Exact commands: format, compile, test, package; bounded local sample; Terraform fmt, validate, plan; scripts; deploy and smoke test; API query examples; experiment reproduction; cleanup. From the repository root.
5. Results in brief, with links; costs; known limitations; instructor-approved deviations; resource inventory and cleanup date; links to the final report (`reports/final/final-report.md`), archived experiment results, and the video ("to be added by the human").
6. `Reproducing the agentic workflow` (exact heading): the 11 steps in project-specific form (README "Agent submission and reproducibility requirements"), a version record (measured with commands you run: Claude Code, model configuration, JVM, sbt, Scala, Terraform, AWS CLI, Docker, jq, shellcheck, trivy, python3), the safe agent validation and the dangerous-command probe with expected output, and one bounded replay exercise a grader can run without the cloud (name the phase, the exact work order file, branch command, owning agent instruction, gate commands, and how to compare with the archived evidence).
7. Agent catalog: one row per agent (18): name, purpose, owned paths, tool fence (from each role file), prerequisites, exact example instruction, deterministic verification command, expected report fields.
8. Deliverable index D01 to D20 with links, and the state of each (done, partial, not done).

Other agents write at the same time: `docs/architecture.md`, `docs/data-lineage.md`, `docs/service-limits.md`, `docs/threat-model.md`, `docs/runbook.md`, `docs/api-reference.md`, `docs/demo-script.md`, `docs/incidents/`, `reports/final/final-report.md`; link to those names.
