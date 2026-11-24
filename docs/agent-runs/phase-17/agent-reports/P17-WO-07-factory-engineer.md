# P17-WO-07 factory-engineer: amendment B (condensed by the orchestrator from the final report)

STATUS: DONE (draft only). PROPOSED, awaiting human ratification. Not applied.
OWNER: factory-engineer
WORK ORDER: P17-WO-07, amendment patch, PROPOSED, not applied

## Patch

`docs/agent-runs/phase-17/amendment-B.patch`, sha256 `66ce56604ee0a0fb2fc5c5f149838fbfc59d7339b8484e77fbbeec726e9ed88c`; 4 files, 5 insertions, 4 deletions.

| Hunk | Effect |
|---|---|
| `CLAUDE.md` | `services -> core, rag, storage, entity-resolution`. No tool, ownership or permission change; the text catches up with `build.sbt:238` (G1 (a)). Stands alone. |
| `docs/agents.md` row | Widened for documentation-engineer by one exact path, `reports/final-report.md` |
| `guard-dangerous.sh` pattern | Widened by the same path, case-sensitive, anchored at both ends; nothing removed |
| `documentation-engineer.md` role file | Lists the same path |

Expected sha256 after applying: `CLAUDE.md` `32262475…8b3a4`, `docs/agents.md` `24559c8b…42aba7e`, `guard-dangerous.sh` `545a463c…dc3309`, `documentation-engineer.md` `409dda4a…017aa0e` (full values below).

- `CLAUDE.md` 32262475e9d02819c649a3cbca9f36f1181e3d3c8c8b901305fd5ffe0648b3a4
- `docs/agents.md` 24559c8b306e62f352160db9345ae865436a85057275483f2ddc5472942aba7e
- `.claude/hooks/guard-dangerous.sh` 545a463c77d6d67d280e14fe70b9b9cebadbd5ba82461c03fa78e0cf8edc3309
- `.claude/agents/documentation-engineer.md` 409dda4a2cce2005b35ff6f78e60110bf31a711ede9bc5b9a9da98874017aa0e

FILES CREATED: none in the repository by the agent (the orchestrator saved the patch)
FILES MODIFIED: none
COMMANDS RUN: `git archive HEAD` into a scratch copy, edits and `git diff` there, `git apply --check` (exit 0 at `ad262f3`; reverse check exit 1), `git apply --whitespace=error-all` on a fresh extract (exit 0), `bash -n`, `test -x`, `jq`, shellcheck, `validate-agent-files.sh --all` (VALIDATION PASSED) on the scratch copy, and synthetic hook probes
TEST RESULTS: not run (common rule 4); the patch touches no Scala or sbt file
VALIDATION RESULTS: for `reports/final-report.md`, documentation-engineer goes from exit 2 to exit 0; the 15 other fenced agents stay at 2; 15 near-miss paths stay at 2; floor probes (destructive shell, git reset, secret read, Terraform, AWS deletes, force push) stay at 2 before and after. `permissions.deny` was not probed.
ASSUMPTIONS: the record will be `docs/agent-runs/phase-17/ratification.md`; HEAD stays `ad262f3` for the 4 files
RISKS: by code reading the guard line takes effect as soon as it is applied, before any restart, so it must not be applied before ratification. Before the rules file existed the agent used compound and piped commands that rule 6 asks to avoid. The role file does not list `reports/final/**` (pre-existing). The test-only `adversarial` project is not in the `CLAUDE.md` graph (pre-existing). No hook block was reported by the agent.
MANUAL ACTION REQUIRED: ratify or decline; commit hash; restart
BLOCKED-ON OWNER: none for the draft. If ratified: documentation-engineer updates `README.md` (the Phase 13b module list note) and `docs/rest-api.md` (near lines 3622 and 3655), which say the amendment is awaited
BLOCKED-ON EVIDENCE: the human ratification record
NEXT GATE: code-reviewer on the patch, then human ratification

Open questions for the human: ratify both items, the graph line only, or neither; whether the README matrix phrase names the path; whether the role file should also list `reports/final/**` (a new draft).
