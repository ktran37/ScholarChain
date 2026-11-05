# Amendment A option 3: code-reviewer reports

Reviewer: `code-reviewer` (read-only; no files written by the reviewer). Assembled into this file by the orchestrator from the reviewer's two final reports (4 Nov 2026). The verdicts and findings are the reviewer's. The reviewer's verdict is advisory; ratification is the human's. The orchestrator has not verified the findings beyond reading them and, where stated, re-running the diff and hash checks.

Subject: the change "amendment A, option 3: version ledger split" (`docs/agents.md`, a role-file patch, README matrix rows).

Status note (4 Nov 2026, after round 4): the human ratified this change in `ratification.md`; the role patch and the README rows were applied and the labels flipped; the change is in force only from the session restart that follows the commit. Rounds 1 to 3 below describe the draft as it was at the time, so the words "PROPOSED", "not ratified" and "staged" in them describe that earlier state.

Round 1 reviewed draft 2 of the change. Round 2 reviewed draft 4 (after three revisions). Round 3 reviewed draft 5. Draft 6, which closes the round 3 findings N1 to N8, N10 and N11, was the final pre-ratification draft. It was first reviewed in round 4 (the step 4 re-review of the applied, final text), together with the applied role files, README rows and flipped labels.

## Round 1: verdict APPROVE WITH CONDITIONS

Nothing live was widened; the split design is sound; the guard claim held ("no guard change needed"). No HIGH defect.

| # | Severity | Finding (short) | Owner |
|---|---|---|---|
| 1 | MEDIUM | Enforcement is prose-only (approval requirement, exact `x.y.z`, "coordinates only", "`Versions.*` only") and the Known-gaps record did not say so. `VersionLedgerSpec` has a hand-written 10-entry `ledger` map, reads `build.sbt` only for the no-literal and dependency checks, and nothing restricts which artifact a `Versions.*` constant is attached to. Failure scenarios: a new constant `"1.4.+"` with no approval passes `sbt check`; `build-engineer` declares a new artifact using the existing `Versions.log4j`. | factory-engineer; build-engineer (spec) |
| 2 | MEDIUM | After ratification the text still says "PROPOSED, not in force"; the label flip is a second unreviewed constitutional edit; the README rows were only in a report; `dependency-updater` gains authority, which is a widening needing an explicit matrix entry. Sequence undefined. | factory-engineer; human; documentation-engineer |
| 3 | MEDIUM | The staged role patch existed only in the session scratchpad; its sha256 was in no repository file. | orchestrator; factory-engineer |
| 4 | MEDIUM | New plugins and meta-build libraries (`project/plugins.sbt`) stay ungated; patch law 13 contradicted `plugins.sbt` literals. | human decision, then factory-engineer |
| 5 | MEDIUM | Approval sat "in the work order" (orchestrator-written), weaker than the human-written rollback precedent; it did not pin group:artifact, scope or module; no audit trail. | factory-engineer |
| 6 | LOW-MEDIUM | Unclear whether `build-engineer` needs the approval and what it returns when absent. | factory-engineer |
| 7 | LOW | Patch differed from the docs: removal wording, "features" dropped from the `dependency-updater` description, vacuous "new constants require `sbt check`". | factory-engineer |
| 8 | LOW | Guard paragraph overstated: the `build-engineer` lookahead checks only the position right after `project/` (admits `project/project/Versions.scala`, `project/src/main/scala/*.scala`, `project/Libs.scala`); probe log had no header and covered Edit with an absolute path only. | factory-engineer |
| 9 | INFO | "No guard change" departs from the Phase 02 gate wording ("factory-engineer drafts the guard and matrix change"); the human should accept it knowingly. | human |
| 10 | INFO | `VersionLedgerSpec` follow-up specifics: `expectedScopes`, scope/family checks, `jsonPattern` (matches the words json, pickle, circe, jackson and gson) flagging a YAML library, the `ledger` map. | build-engineer |
| 11 | INFO | Stale header comments in `project/Versions.scala:1` and `project/plugins.sbt:1` that no fenced agent can fix (pre-existing). | out of scope |
| 12 | INFO | Redundant PROPOSED marker on an already-forbidden write. | factory-engineer |

Verified by the reviewer: only `docs/agents.md` changed; `.claude/**`, `CLAUDE.md`, `.mcp.json`, `README.md`, `project/**`, `build.sbt` unchanged from HEAD; every new authority clause marked PROPOSED; one writer per path from the guard patterns; the F1/F2/F2b/F9 label hunk changed only labels and the acceptance exists in `docs/agent-runs/phase-02/human-gate.md`; `validate-agent-files.sh --all` passed; probe outcomes re-derived from the guard regexes.

Could not verify: the README row text (only in a report), `git apply --check` and the patch sha256 (outside the reviewer's allowlist), harness `agent_type` and path normalization.

Guard note recorded by the reviewer: three of its own commands were blocked for malformed backslash alternations; it re-issued plain single-pattern greps as the guard's message directed and disclosed this.

## Round 2: verdict APPROVE WITH CONDITIONS

All ten round 1 conditions CLOSED. No HIGH defect; nothing live widened. The reviewer reported `git status` with two modified tracked files (`docs/agents.md` +47/-11, `docs/agent-runs/README.md` +1) and an empty diff for `.claude`, `CLAUDE.md`, `.mcp.json`, `README.md`, `project`, `build.sbt`.

| # | Severity | Finding (short) | Owner | Closed in draft 5? (per factory-engineer; not re-reviewed) |
|---|---|---|---|---|
| 1 | MEDIUM | Sequence step 2 understates the pass ("status only"); it also misses the PROPOSED line in `docs/agent-runs/README.md`. | factory-engineer | claimed closed |
| 2 | MEDIUM | The README rows file has no recorded hash although it becomes the ratified matrix. | orchestrator; factory-engineer | claimed closed; `amendment-A.sha256` now covers both files |
| 3 | LOW | Patch `dependency-updater` law 10 never says "exact `x.y.z`". | factory-engineer | claimed closed |
| 4 | LOW | Nobody is assigned to add each later constant to the hand-written `ledger` map. | factory-engineer; build-engineer | claimed closed |
| 5 | LOW | Scenario 2 contradicts the approval rule; record name undefined when artifacts share a constant; "meta-build library" too narrow. | factory-engineer | claimed closed |
| 6 | LOW | The F1/F2/F2b/F9 label flip rides in the diff but is not mentioned in the draft. | factory-engineer; human | claimed closed |
| 7 | LOW | Probe script, log and review reports exist only in the session scratchpad (CLAUDE.md rule 3). | orchestrator; factory-engineer | probe script and log saved in this folder; this file saved |
| 8 | LOW | No step says who verifies the patch sha256. | factory-engineer | claimed closed |
| 9 | LOW | Step 5 does not name the files to stage; `git add -A` would pull in `datasets/`. | factory-engineer | claimed closed |
| 10 | INFO | Two probe claims go beyond the log (`project//Versions.scala` for `dependency-updater`; Edit on the record name for non-orchestrator callers). | factory-engineer | claimed closed (new probes) |
| 11 | INFO | Wording differs between the ownership-map rows and the README rows file. | factory-engineer | claimed closed |
| 12 | INFO | Removal: `BLOCKED-ON OWNER: UNASSIGNED` reused for a path that has an owner; "human-only" is not guard-enforced; the accepted limit was orchestrator-relayed, not a human-written record (the human should confirm); removing a referenced constant breaks the spec. | human | sentence added in draft 5 |
| 13 | INFO | Every one-writer claim holds only when the harness supplies `agent_type`; shown for subagent Bash, not for Write/Edit. | factory-engineer | claimed closed |
| 14 | INFO | `CLAUDE.md` imports `docs/agents.md`, so a new session reads the PROPOSED text from the working tree before ratification. Labels are explicit and role files still decline. | none | out of scope |

Verified by the reviewer in round 2: the patch hunks against the current role files by reading (frontmatter `tools:` unchanged, `## Report contract` and `BLOCKED-ON OWNER` kept); the proposed README rows against HEAD (`README.md` lines 331 and 347; each row has 4 cells); `EVIDENCE_RE` at `guard-dangerous.sh:43` matches the approval record name and is applied case-insensitively at `:289`; the stale-phrase scan; the ownership audit.

Could not verify in round 2: the patch sha256 (compared the recorded string only); `git apply --check`; the guard sha256 in the probe header; a re-run of the probes; `MultiEdit`/`NotebookEdit` on the record name (code reading only); whether the harness supplies `agent_type` for subagent Write/Edit.

Guard note recorded by the reviewer: two commands were blocked because a `|` inside a quoted grep pattern was read as a pipe (family 4b); this fails closed. The reviewer ran a plain single-pattern command instead.

## Round 3: verdict APPROVE WITH CONDITIONS (delta review of draft 5)

All 13 round 2 findings CLOSED. No HIGH or MEDIUM defect; nothing live widened. The reviewer reported `git diff --stat -- .claude CLAUDE.md .mcp.json README.md project build.sbt` empty, `validate-agent-files.sh --all` passing on the live tree, patch hunks correct by reading, and every Known-gaps probe claim matching the 82-probe log (re-derived from the guard regexes). New findings were all LOW or INFO. The reviewer marked N5, N6 and N7 BLOCKING RATIFICATION only because they change a staged hash, and said none is an authority or safety defect.

| # | Severity | Finding (short) | Status after draft 6 (per factory-engineer; not re-reviewed) |
|---|---|---|---|
| N1 | LOW | `docs/agents.md` said the guard fences `build-engineer` out of "any `project/` file named `Versions.scala`"; probe A11 shows `project/project/Versions.scala` is admitted. | reworded to the literal prefix |
| N2 | LOW | "Probed on 2026-11-04" vs log header 2026-11-05T03:20:26Z (UTC). | both stated |
| N3 | LOW | The step 2 flip list was not exhaustive (writer-table header, "Approval record (PROPOSED)." label, present-tense "gains"). | list widened |
| N4 | LOW | Step 1 did not say what the ratification statement covers; no step for `commit.txt`. | step 1 lists (a) to (d); step 6 records `commit.txt` |
| N5 | LOW, hash-changing | A new plugin or meta-build literal can drift from its constant and `sbt check` still passes; the spec ties only three existing captures. | patch laws 13 and 14 changed |
| N6 | LOW, hash-changing | The record's required name appeared only in a parenthetical; a record at an unprotected name would be writable by the orchestrator and `factory-engineer`. | patch laws 10 and 14 state "a file at any other path or name is not a record" |
| N7 | INFO, hash-changing (cosmetic) | Hunk header `@@ -11,7 +12,8 @@`; "revision 3" in the rows file. | patch regenerated with `diff -u`; `factory-engineer` could not reproduce `+12` (hunk 2 reads `@@ -11,7 +11,8 @@`); rows file no longer carries a revision number |
| N8 | INFO | Routing row said "in that order" even when a constant is reused. | "when the constant is new" added |
| N9 | INFO | Orchestrator: this file said draft 5 was unreviewed; `factory-engineer-report.md` used a non-contract STATUS and lacked FILES CREATED, FILES MODIFIED, COMMANDS RUN and VALIDATION RESULTS headings. | closed by the orchestrator in this update |
| N10 | INFO | "Removal is human-only" is role prose only; the guard allows `dependency-updater` Edit on `project/Versions.scala`. | added to the prose-only lists |
| N11 | INFO | Law 10 allows an exact `x.y.z` only, so a 4-part or `-RC`/`-M` release can never be added. | docs sentence added (needs a human decision) |

Could not verify in round 3: `git apply --check` and the sha256 values (outside the reviewer's allowlist; it compared the recorded strings only); a re-run of the probes; whether the harness supplies `agent_type` for subagent Write/Edit.

Guard notes recorded by the reviewer: several of its commands were blocked (a `|` inside a quoted grep pattern read as a pipe; a standalone `grep` not on the allowlist; backslash and semicolon in grep patterns). It used `Read` or re-issued plain single-pattern greps, as the block message directs, and disclosed this.

## Round 4: verdict APPROVE WITH CONDITIONS (final re-review of the applied text, step 4)

Scope: the applied role files, the applied README rows, the flipped labels, the phase-03 evidence, and draft 6 (never reviewed before this round). The reviewer found the applied text faithful to what the human ratified and ready for one commit. Nothing was marked BLOCKING COMMIT: no finding requires changing the role patch or the rows file whose hashes the human signed. The conditions are record-keeping in files that are not hash-bound.

| Check | Result | Evidence (reviewer) |
|---|---|---|
| 1 Applied role files match the ratified patch | PASS | Every hunk of the patch matches `git diff` of the two role files (build-engineer `-1,6 +1,6`, `-11,7 +11,8`, `-21,7 +22,8`, `-41,6 +43,8`; dependency-updater `-1,16 +1,16`, `-19,7 +19,9`, `-35,14 +37,14`); nothing else changed; frontmatter unchanged; laws 1 to 14 and 1 to 12; `validate-agent-files.sh --all` passed (18 agents). |
| 2 N1 to N11 closed in the applied text | PASS | All eleven closed (N9 with finding 2 below). |
| 3 README rows match the staged rows file | PASS | `README.md` lines 331 and 347 equal the staged code-fence lines 12 and 18; exactly two hunks. |
| 4 Label flip is label and tense only | PASS, with notes | No ownership, authority or enforcement claim changed; no hash values added to `docs/agents.md`; "in force from the session restart that follows the commit" is accurate. The deliberately unflipped items were each judged correct. |
| 5 Scope | PASS | Five expected modified files; `CLAUDE.md`, `.mcp.json`, `.claude/settings.json`, `.claude/hooks`, `project`, `build.sbt`, `modules`, `tests`, `infra` unchanged. |
| 6 Commit readiness | PASS | `phase-03/` held exactly the eight expected files at review time. |
| 7 Things a human could miss | PASS | No agent text tells an agent to do something the guard blocks; nothing stalls Phase 3. The Stop hook does not count `.claude/` or `docs/`, so this commit needs no `sbt check`. |

Findings and what the orchestrator did:

| # | Severity | Finding (short) | Owner | Disposition |
|---|---|---|---|---|
| 1 | LOW | Sequence status words are stale in `docs/agents.md`: step 3 is not marked Done although the README rows are applied; step 4 says "Remaining" but this review is that step. | orchestrator (record) | Not edited (no third constitutional edit). Recorded here and to be stated in the commit message: steps 3 and 4 are done as of this round. |
| 2 | LOW | `review.md` and `factory-engineer-report.md` still said PROPOSED / not ratified / not reviewed. | orchestrator | Done: dated status notes added to both, this round 4 entry added, apply-pass section added to the report. |
| 3 | INFO | `amendment-A-readme-rows.md` header still reads "PROPOSED; not ratified; not applied". | none | Not edited: editing it would change the signed hash and block the commit. Treat it as history; `ratification.md` is the authority. |
| 4 | INFO | `dependency-updater.md` law 10 ("exact `x.y.z` only") read literally could refuse a bump of the existing `temurinTag` / `temurinDigest` constants, which are not `x.y.z`. | factory-engineer, later | Patch is hash-bound, left as is. State the intent in the work order when a Temurin bump comes; clarify at the next constitutional pass. |
| 5 | INFO | `docs/agents.md` grew from 28,801 bytes at HEAD to 49,504 bytes; it is imported into `CLAUDE.md`, so it is always loaded into context. The reviewer recalled a roughly 40k-character memory warning but did not verify it. | factory-engineer and human | Follow-up: move the long Known-gaps detail into a non-imported document in a later constitutional change. |
| 6 | INFO | "today ties only the three existing captures" (`build-engineer.md`) and "no test today" (`docs/agents.md`) go stale once `build-engineer` extends `VersionLedgerSpec`; `build-engineer` cannot edit either file. | factory-engineer | Schedule the touch-up in the phase that extends the spec. |
| 7 | INFO | The human ratified the diff she reviewed before the flip; the flipped `docs/agents.md` differs at lines 14, 30, 33, 35, 37, 39, 46, 59, 61, 63 to 71, 108, 123 and 144. The reviewer found no change of authority and recommends the human skim the flipped diff once more. | human | Pending: human skim before the commit. |
| 8 | INFO | No record of who applied the README rows. | orchestrator | Done: `documentation-engineer-report.md` saved in this folder. |
| 9 | INFO | `phase-03/` has no `human-gate.md`, `prompt.md` or `verification.md`. | none | `ratification.md` is the decision record; the others belong to the Phase 3 work itself. |

Staging list given by the reviewer (by path, never `git add -A`): `.claude/agents/build-engineer.md`, `.claude/agents/dependency-updater.md`, `README.md`, `docs/agents.md`, `docs/agent-runs/README.md`, `docs/agent-runs/phase-03/`. `datasets/` is not staged. `commit.txt` is recorded by the human in a follow-up after the commit, as in Phase 02.

Could not verify in round 4: sha256 values (string comparison only), `git apply --check`, a re-run of the 82 probes, whether the harness supplies `agent_type` for subagent Write/Edit, and the reviewer's own earlier round 1 to 3 reports against this file (they were not in its context).

Guard note recorded by the reviewer: a standalone `wc -l` was blocked as not on the read-only allowlist; it used `Read` instead.

## Evidence the orchestrator added

Hashes computed by the orchestrator (`shasum -a 256`, 4 Nov 2026) for the draft 6 files now saved in this folder, recorded in `amendment-A.sha256`:

```text
f587f8271cea8632f3a44f221269ce0ed4b1cce45f1d892f9faad77436c68bbe  amendment-A-role-patch.patch
3fbd407faa2c6640e65fcf542cd4d208fee1089d2c5163693a21f172d6039890  amendment-A-readme-rows.md
```

These match the values reported by `factory-engineer` for revision 6. Earlier hashes (draft 4: `fdbc6b48…e233` and `9707ac3b…1107`; draft 5: `54868242…899e` and `6ba97e83…af92`) are superseded and must not be used. The `git apply --check` result for the patch (exit 0) and the `validate-agent-files.sh --all` results on the live tree and on a patched copy (both VALIDATION PASSED) are `factory-engineer`'s reported output. The orchestrator could not reproduce `git apply --check`: the guard blocked a combined command that included it, and the orchestrator did not retry it.
