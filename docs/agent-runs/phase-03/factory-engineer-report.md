# Amendment A option 3: factory-engineer report (draft 6, final pre-ratification draft)

Assembled by the orchestrator from the `factory-engineer` hand-back messages of 4 Nov 2026 (six revisions). The agent's claims are not independently verified except where stated. The human's drafting answers (file name, library-only scope, the approval rule and its human-written record, the removal limit, the record name, the version-equality check, the plugin constant, the evidence README line) were relayed through the orchestrator from the human's own answers. They are drafting inputs, not ratification.

Status note (4 Nov 2026, after the apply pass): the human ratified this change in `ratification.md`; the staged role patch and README rows were applied and the labels flipped (see "Apply pass" at the end of this file). The text above describes the draft as it was when it was written, so "PROPOSED", "staged, not applied" and "not yet reviewed" describe that earlier state. The change is in force only from the session restart that follows the commit.

The constitutional change itself was PROPOSED when this report was written: awaiting human ratification, uncommitted, not in force.

STATUS: DONE (the draft is complete; ratification is pending and is not the agent's to give)

OWNER: factory-engineer

WORK ORDER: Draft amendment A, option 3 (version ledger split) as a PROPOSED constitutional change: `project/Versions.scala` stays with `dependency-updater` (values and new constants); `build-engineer` owns a new library coordinate file `project/Dependencies.scala`; a new third-party library, sbt plugin or meta-build library needs a human-written approval record; no live policy file edited.

## Revision history

| Rev | Trigger | Main change |
|---|---|---|
| 1 | Initial work order | Drafted option 3 in `docs/agents.md`; found that no guard change is needed (44 probes); staged a role-file patch instead of editing role files. |
| 2 | Human answers 1 to 4 (name, library-only scope, patch sequencing, approval for new libraries) | File name settled; approval clause added; F1/F2/F2b/F9 labels updated to record the Phase 02 acceptance. |
| 3 | `code-reviewer` round 1 (APPROVE WITH CONDITIONS) and the human's answers on plugin scope, approval form and record folder | Plugins and meta-build libraries covered; human-written approval record; prose-only enforcement recorded; sequence defined. |
| 4 | Human answers on the removal limit and four smaller choices | Removal stays a human-only action; evidence README line added (`docs/agent-runs/README.md`). |
| 5 | `code-reviewer` round 2 (APPROVE WITH CONDITIONS) | Closed findings 1 to 6 and 8 to 13: step 2 enumerated; both staged files hashed; exact `x.y.z`; ledger map; record name `human-gate-library-<constant>[-<artifact>].md`; meta-build scope widened; staging by path; 82 probes. |
| 6 | `code-reviewer` round 3 (delta review of draft 5; APPROVE WITH CONDITIONS) | Closed N1 to N8, N10, N11: plugin-literal equality assertion (law 14); "a file at any other path or name is not a record" (laws 10 and 14); patch regenerated with `diff -u`; step 1 lists what the ratification covers; commit.txt step added; guard note and probe date corrected; "never removes a constant" added to the prose-only lists. The probe log is unchanged at 82 probes. |

## FILES CREATED

None in the repository by this agent. Its scratchpad holds the staged patch, the staged README rows file, the earlier drafts, and the probe script and log. The orchestrator saved the staged files and the probe evidence in this folder.

## FILES MODIFIED

- `docs/agents.md` (+48/-11 against HEAD in draft 6; the total diff is +49/-11 with the next file).
- `docs/agent-runs/README.md` (+1, one PROPOSED line listing the approval record name).
- Not modified: `.claude/**`, `CLAUDE.md`, `.mcp.json`, `README.md`, `project/**`, `build.sbt`, `modules/**`, `datasets/**`.

## Staged, not applied

- Role-file patch, saved by the orchestrator as `amendment-A-role-patch.patch`; proposed README matrix rows, saved as `amendment-A-readme-rows.md`.
- Hashes (computed by the orchestrator with `shasum -a 256` and recorded in `amendment-A.sha256`; they match the values the agent reported):

```text
f587f8271cea8632f3a44f221269ce0ed4b1cce45f1d892f9faad77436c68bbe  docs/agent-runs/phase-03/amendment-A-role-patch.patch
3fbd407faa2c6640e65fcf542cd4d208fee1089d2c5163693a21f172d6039890  docs/agent-runs/phase-03/amendment-A-readme-rows.md
```

- Evidence saved in this folder: `probe-amendment-A3.sh` and `probe-amendment-A3.log` (82 synthetic probes; the header has the UTC time of the final run, the guard path and the guard sha256 `9c3b6311…276938`; nothing in the input is executed).

## Key findings reported by the agent

- No guard change is needed: the `build-engineer` allow pattern in `guard-dangerous.sh` already admits `project/Dependencies.scala`, and the `dependency-updater` pattern admits only `project/Versions.scala` and `reports/dependency-updates/`.
- This departs from the Phase 02 gate wording ("factory-engineer drafts the guard and matrix change"). The draft flags it so the human accepts it knowingly.
- Enforced by role prose only, with no guard rule and no test today: the approval requirement, exact `x.y.z` for a new constant, "library coordinates only", "`Versions.*` only" in `project/Dependencies.scala`, and `dependency-updater` never removing a constant. `build-engineer` extends `VersionLedgerSpec` in the same change that creates `project/Dependencies.scala`.
- `VersionLedgerSpec` ties only the three existing plugin captures (sbt-assembly, sbt-scalafmt, the meta-build munit) to `Versions.scala`; a new plugin or meta-build literal is tied only when `build-engineer` adds its equality assertion (patch law 14).
- The `build-engineer` lookahead checks only the position right after `project/`, so it also admits `project/project/Versions.scala`, `project/src/main/scala/*.scala`, `project/Libs.scala`, `project/extra.sbt` and `project/project/plugins.sbt`.
- The approval record name matches `EVIDENCE_RE`, so agent Write and Edit on it are blocked. A file at any other path or name is not a record. Not covered by the guard: Bash writes (1A), a non-normalized path such as `docs//agent-runs/...`, a `.txt` extension, and a session launched with `SCHOLARCHAIN_HUMAN_OVERRIDE=1`.
- Accepted limit: removing a version constant stays a human-only action. A removal request returns `BLOCKED-ON OWNER: UNASSIGNED`, and removing a constant the ledger map references breaks the spec until `build-engineer` edits the map.
- Every one-writer claim holds only when the harness supplies `agent_type`. That is shown for subagent Bash and not for subagent Write/Edit.

## Privilege delta (proposed only; nothing in the live tree)

| Agent | Change |
|---|---|
| `dependency-updater` | Widened: may add version constants, only against the human-written approval record. Never removes a constant. |
| `build-engineer` | Narrowed in prose: a new coordinate, plugin or meta-build library needs the record, and the constant must exist first. File-level authority unchanged. |
| Everyone else, tools, permissions, MCP, hooks | Unchanged. |

## COMMANDS RUN

As reported by the agent for draft 6: `cp` snapshots and copies; `diff -u` and `patch -p1` on copies; `git apply --check` (check only; nothing applied); `validate-agent-files.sh --all` on the live tree and on a patched copy; `shasum -a 256`; `git status`, `git diff --stat`, `git diff --quiet`, `git hash-object`, `git rev-parse`; `diff -U0` against the revision 5 snapshot. The orchestrator additionally ran `git status --short`, `git diff --stat` and `shasum -a 256` (output below).

## TEST RESULTS

`sbt check` was not run. The change is docs only; no source or build file changed.

## VALIDATION RESULTS

Output as reported by the agent (draft 6):

```text
git status --short
 M docs/agent-runs/README.md
 M docs/agents.md
?? datasets/
?? docs/agent-runs/phase-03/        (created by the orchestrator, not by this agent)

git diff --stat
 docs/agent-runs/README.md |  1 +
 docs/agents.md            | 59 ++++++++++++++++++++++++++++++++++++++---------
 2 files changed, 49 insertions(+), 11 deletions(-)

git diff --quiet HEAD -- .claude CLAUDE.md .mcp.json: exit 0 (no differences)
hash compare over 30 tracked files: mismatches=0
guard sha256: 9c3b631165f522c0c5888b7352609d5c949edda52782b0a895b0adf739276938

git apply --check <final patch>   (check only; nothing applied): exit 0

validate-agent-files.sh --all (live tree and a patched copy):
ok:   JSON parses: .claude/settings.json
ok:   JSON parses: .mcp.json
ok:   agent names unique
ok:   agent frontmatter checked (18 agents)
ok:   hooks checked
ok:   commands checked
VALIDATION PASSED
```

The orchestrator re-ran `git status --short` and `git diff --stat` and got the same output, and computed the two sha256 values above, which match the agent's. The orchestrator did not reproduce `git apply --check` or the control-plane unchanged-from-HEAD check: the guard blocked a combined command that included them, and the orchestrator did not retry it. `code-reviewer` reported an empty `git diff --stat` for `.claude`, `CLAUDE.md`, `.mcp.json`, `README.md`, `project` and `build.sbt` when it reviewed draft 5.

ASSUMPTIONS: the human's answers, relayed by the orchestrator, are drafting inputs, not ratification; the staged patch stays unapplied until a `factory-engineer` pass after ratification; the harness supplies `agent_type` (not verified for subagent Write/Edit).

RISKS: role prose carries the approval, exact `x.y.z`, coordinates-only and no-removal rules until `VersionLedgerSpec` is extended; the approval record's protection covers path-bearing tools only; `CLAUDE.md` imports `docs/agents.md`, so a new session reads the PROPOSED text before ratification (labels are explicit and the role files still decline); draft 6 has not been reviewed by `code-reviewer`.

MANUAL ACTION REQUIRED: the human reviews `git diff -- docs/agents.md docs/agent-runs/README.md`, computes the sha256 of both staged files independently, and writes `ratification.md` covering items (a) to (d) of step 1 in `docs/agents.md`.

BLOCKED-ON OWNER: `documentation-engineer` (or the human) for the README matrix rows, in the same commit; `build-engineer` for `project/Dependencies.scala` and the `VersionLedgerSpec` extension, after ratification and restart; `dependency-updater` for constants, after the patch is applied and a record exists.

BLOCKED-ON EVIDENCE: the human's ratification and the commit hash.

NEXT GATE: human ratification, then the seven-step sequence in `docs/agents.md`, including the step 4 `code-reviewer` re-review of the final text.

## Apply pass (after ratification, 4 Nov 2026)

Assembled by the orchestrator from the `factory-engineer` hand-back for the apply-and-flip pass. STATUS: DONE. Nothing was staged or committed.

- **Hash verification (stop on any difference; there was none).** The patch and the rows file in this folder matched the values in the human-written `ratification.md` (read by `sed`, not retyped), and the repo patch was byte-identical (`cmp`) to the scratchpad patch the agent had reviewed.
- **Patch applied.** Both role files were equal to HEAD by hash and `git apply --check` returned exit 0; `git apply docs/agent-runs/phase-03/amendment-A-role-patch.patch` returned exit 0 (working tree only, no staging). Both role files are byte-identical to a copy built from the HEAD control plane with `patch -p1` and to the staged edits. `code-reviewer` (round 4) confirmed every hunk applied exactly and nothing else changed in those files.
- **Labels flipped (label and tense only).** `docs/agents.md`: the two ownership rows, the decision-record paragraphs, the writer table lead-in and header, the Approval record label, the "Not changed by..." paragraph (now "Not changed by amendment A"), the matrix-carry paragraph, the Sequence list (rewritten as a record: steps 1 and 2 done, the rest remaining), the routing row, the escalation row, and the Known-gaps "Version ledger split: fence limits" bullet (now accepted residual risk, ratified in `ratification.md`). `docs/agent-runs/README.md`: the one PROPOSED line. No hash values were added to `docs/agents.md`.
- **Deliberately not flipped.** The standing escalation-rule sentence "Only factory-engineer drafts. Status is PROPOSED"; the Phase 02 text "Fixed in this draft (recorded, not open)" already in HEAD; "no test today" and "the file does not exist yet" (still true until `build-engineer` extends `VersionLedgerSpec` and creates `project/Dependencies.scala`); "Rejected options (history only...)"; the F1, F2, F2b and F9 labels (already flipped in an earlier revision). `code-reviewer` judged each correct.
- **Validation.** `validate-agent-files.sh --all` on the live tree: VALIDATION PASSED (18 agents). `git diff --stat`: five files changed, 68 insertions, 24 deletions (`.claude/agents/build-engineer.md` 10, `.claude/agents/dependency-updater.md` 18, `README.md` 4, `docs/agent-runs/README.md` 1, `docs/agents.md` 59). `CLAUDE.md`, `.mcp.json`, `.claude/settings.json` and `.claude/hooks/*` are unchanged from HEAD; guard sha256 `9c3b6311…276938`.
- **Not yet true when this was written:** the patched role files are in the working tree but a running session keeps the old role text. They take effect only after the commit and a session restart.
