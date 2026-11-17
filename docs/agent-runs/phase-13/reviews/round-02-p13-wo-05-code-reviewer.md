# P13-WO-05 round 2: code-reviewer report (saved by the orchestrator)

Saved by the orchestrator from the reviewer's final message (2026-11-17T14:47Z); the reviewer has no write tools. Text as returned, in Markdown; the report-contract section is lightly condensed.

**Verdict: APPROVE WITH CONDITIONS. No change is required before the commit.** In the code and tests on this tree, all 11 round-1 findings are closed. I did not take the owner's word for it: I read every fix and every new test, and all 91 mutants exist in `scripts/test/mutants.sh` and were killed in a run made after the last edit. The repair adds no MAJOR defect. There are 1 MINOR and 4 NIT new findings, and none blocks the commit.

Two conditions:
- **C1.** The full `scripts/check.sh` run of record P13-WO-04b (`target/check/20261117T142624Z`, started 14:26:24Z) must end with `CHECK_EXIT=0` and `check.sh: ALL GATES PASSED (13 steps; ...)`. Its smoke-local step must show the `--build` path: `smoke-local/sbt-assembly.log` and `smoke-local.json` under that log directory. When I last looked, it had passed agent-files, json-config, shell-syntax and shell-lint and was still in sbt-check (log growing, last written 14:35Z). I could not see the result.
- **C2.** documentation-engineer refreshes the "(pending)" cells of `README.md` after that run (P13-R2-03).

## Round-1 closure (each checked in code and tests)

| ID | Status | Evidence |
|---|---|---|
| R1-01 MAJOR | closed | Name rules at `archive-evidence.sh:169-171`: `*.tfstate*`, `*.plan.json`, `*.tfplan.json`, `plan.json`, `no-drift.json`. Content rules at `:152-153` and `:176-183`, with `jq -s` checking every top-level value. Every plan-JSON writer is covered: `plan.sh` `.plan.json`, `deploy.sh`/`rollback.sh` `plan.json`, `rollback.sh` `no-drift.json`, `cleanup.sh` `*.tfplan.json`. Tests at `test-archive-evidence.sh:53-65,144-157` use non-plan content under the writer names (so only the name rule can catch them), plus renamed plan, show-state and state JSON. Mutants N1-N5, A4 and A10 are killed. |
| R1-02 MAJOR | closed | `REDACT_EMAIL` (`:193`) is applied to file contents (`:198`), to destination paths (`:205-206`), and to INDEX.md as a whole (`:409`), so source paths are covered too. Per-file and total e-mail counts at `:215` and `:376`. Tests at `:66-73,113-129` cover an SNS subscription in a plan log, a DESTROY line, and a file name. Mutants N6-N8 are killed. The residual is named at `scripts/README.md:14`. |
| R1-03 MINOR | closed | Compressed names (`:174`) and NUL-byte files (`:157,:184`) are excluded and listed with their sha256. Tests at `:74-79,158-168` (real gzip, a text file named `.gz`, a binary, an empty file still copied). Mutants N9-N10 are killed. |
| R1-04 MINOR | closed | All 12 rows at `infra/terraform/README.md:381-394` now cite a step or function plus the call text. `test-doc-citations.sh` checks containment and that no `.sh:<line>` citation remains. Mutant N11 is killed. |
| R1-05 NIT | closed in text; the evidence is C1 | `scripts/README.md:139,220,234`. |
| R1-06 NIT | closed | `check.sh:180-183`; `test-check.sh:236-243`; mutant N12 is killed. |
| R1-07 NIT | closed | 28 WO-01 + 40 WO-02 + 23 REPAIR = 91 mutants. `target/p13-repair-01/mutants-final/g1..g5/summary.txt`: 18+15+12+26+20 killed, every baseline PASS. Run at about 14:16-14:22Z, after the last source edit (14:12Z). |
| R1-08 NIT | closed | `test-check.sh` and `test-package.sh` are now mode 755. |
| R1-09 NIT | closed | `cleanup.sh` `prefix_count` uses JSON plus jq, leaves out `/` keys, and refuses a listing that is not a key list. `file_count` is NUL-separated. The fake aws models spaces and folder markers. Mutants N13-N14 are killed. |
| R1-10 NIT | closed | `-k 30` is on every client-side timeout I found. `--foreground` is kept only on AWS CLI calls (`common.sh:103-105`, the EMR `aws()` functions, the cleanup and archive S3 copies). The new `run_timed` (`common.sh:118-141`) is reviewed below. Tests at `test-common.sh:262-312` use the real `timeout`; also `test-check.sh:127-135` and `test-deploy.sh:193-212`. Mutants N15-N20 and N23 are killed. |
| R1-11 NIT | closed | `deploy.sh:247-258` checks the labels and is called at `:317`, after the image-ID check and before login. Tests in `test-deploy.sh` cover a retagged dirty image under a hand-edited manifest, another revision, and no labels. Mutants N21-N22 are killed. |
| Doc (a)-(c) | closed | `check.sh:60`; `scripts/README.md:5,28,164-165`. |

## Review of the repair diff

- **`run_timed`: correct by reading and by test.** The perl reset of INT and QUIT before `exec timeout` keeps the same PID, so `$!`, `wait` and the group kill all target timeout. The `wait`/`kill -0` loop handles a wait that a trapped signal interrupts. The trap is restored from `$(trap -p INT TERM)`. Exit codes are 124/137 at the bound and 143 for a forwarded TERM; a forwarded signal also arms timeout's `-k` stage. It works inside pipelines (`tf_plan_t | tee` uses `PIPESTATUS[0]`) and in subshells. TTY concern: in a terminal, the timed group would be a background process group; every `run_timed` caller sends its output to a log or a pipe, except the docker push, whose progress output does not change terminal settings; no SIGTTOU/SIGTTIN path found. Residuals accepted: nested groups at the outer KILL stage (owner RISKS); a theoretical PID-reuse race in `kill -0`; the host uses macOS `/usr/bin/timeout` (`drafts/preparation.md:22`), so GNU coreutils behaviour is shown by reading only; whether the bash on the test PATH is 3.2 is not recorded.
- **Archive rules.** No path found by which a plan or state JSON from a current writer, or an e-mail in contents or paths, reaches the archive. No false exclusion of required evidence: `plan-record.json`, `deployment.json`, `rollback.json`, `run-summary.json` and the check logs have no top-level `format_version`.
- **`cleanup.sh` `prefix_count`.** Correct and fail-closed: `null` or `[]` gives 0, and a non-list refuses. Odd keys that collapse locally make the counts differ, so cleanup refuses rather than proceeds.
- **`deploy.sh` `check_image_labels`.** Correct. A consistency check, not a signature; documented.
- **`check.sh` datasets rule.** Correct, including a checkout without `.git`.
- **`test-doc-citations.sh`.** Sound. Step matching is by prefix; both "push the services image" steps are covered correctly.

## New findings

**P13-R2-01 MINOR (owner infra-engineer for `scripts/README.md`; documentation-engineer for `README.md`)**
- Where: `scripts/README.md:16` and `README.md:855` both say "every script that changes AWS needs a human-written, git-tracked approval record".
- Conflict: `archive-evidence.sh --upload` (`:416-435`) writes S3 objects with only `--profile` and no record (`scripts/README.md:187`: "none locally").
- Failure scenario: a reader, or deploy-engineer in Phase 14, takes `--upload` to be record-gated when it is not.
- Fix: name the exception in both texts (an S3 object write to a new `evidence/` prefix, refused when not empty). Alternatively, the human decides to require a record for `--upload`. It does not block Phase 13, because `--upload` is unused there (O5).

**P13-R2-02 NIT (owner infra-engineer)**
- Where: `check.sh:65-69` says "Every step has a timeout (... others 600 s) under run_timed", and `scripts/README.md:12` lists "the check.sh steps" under `run_timed`.
- Conflict: json-config (`:130-138`), shell-syntax (`:140-148`), shell-lint (`:150-165`, shellcheck unbounded) and terraform-fmt (`:194-198`) run without a timeout. `test-check.sh:127-133` asserts only the 9 bounded steps, so only the text is wrong.
- Fix: bound those four steps, or reword to "every step that runs sbt, terraform init/validate/test, trivy, python3, the agent validator or the test suites".

**P13-R2-03 NIT (owner documentation-engineer; this is condition C2)**
- `README.md:859` (check.sh "full run of record is P13-WO-04 (pending)") and `:864` (smoke row "a real run in P13-WO-02") are stale. `scripts/README.md:139` now says the WO-02 run used an earlier `smoke-local.sh` and that the run of record is the smoke-local step of WO-04.
- `:855` says "No row is a live AWS run", but `:861` cites the human's review-only plan, an AWS read that is still pending.
- Fix after WO-04b: cite `target/check/20261117T142624Z` (or its archived copy) in both rows, and reword `:855`.

**P13-R2-04 NIT (owner infra-engineer): test gaps in the new controls**
- (a) INT forwarding by `run_timed` (`common.sh:130`) is untested. `test-common.sh:288-299` sends only TERM, so removing INT from the trap list survives every test. In the GNU process-group case, that leaves Ctrl-C unforwarded and the timed group running until its bound.
- (b) No mutant isolates the dirty-label condition at `deploy.sh:253`. N21 removes the whole call and N22 only the revision check. The test exists, so such a mutant would be killed.
- Fix: add an INT case (INT to a script inside `run_timed` gives 143 and the child is gone) with a mutant, plus a dirty-label mutant.

**P13-R2-05 NIT, optional (owner infra-engineer)**
- The content rule (`archive-evidence.sh:176-183`) only catches files that are entirely JSON. A log that holds `terraform show -json` output next to other text is copied. No current writer does this.
- `is_text` relies on `grep -I`, which on BSD grep looks at the first buffer only. A NUL byte late in a file counts as text, and perl then substitutes over bytes.
- Optional fix: also exclude text files that contain `"prior_state"`, or `"format_version"` together with `"resource_changes"`.

## README Phase 13 work order and gate

| Item | Status |
|---|---|
| 1 `check.sh` | met in code and offline. Partial run 141352Z: every step that ran PASSED; script-tests 17 files, 0 failed. Full run: C1. R2-02. |
| 2 `package.sh` | met; the clean-commit run is H4 |
| 3 `plan.sh` | met in code; H1 |
| 4 `deploy.sh` | met offline (labels added) |
| 5 `smoke-test.sh` | met locally under O2; the current script's run is C1 |
| 6 `run-bounded-pipeline.sh` | met offline |
| 7 `run-experiment.sh` | met offline |
| 8 `archive-evidence.sh` | met now (R1-01 to R1-03 closed); R2-01, R2-05 |
| 9 `cleanup.sh` | met offline; H2 |
| Strict mode; step markers and exit codes; retry only idempotent actions | met |
| No secrets in source or output | met for source and the archive; the terminal and log residual needs the human (open item 8) |
| Timeouts on cloud operations | met; `terraform apply` left unbounded by design (H3) |
| Clean checkout | met on this tree once C1 holds; a fresh-clone run after the commit is still evidence to collect |
| Gate: a clean checkout runs all non-cloud validation | C1 |
| Gate: planning reproducible, checksum archived | met in code; H1 |
| Gate: no deployment without approval | met |
| Gate: smoke uses a real bounded query | met under O2; C1 |
| Gate: the same scripts in the README and the demo | README half met (R2-03); demo is Phase 17 |

## Decisions and overrides

- D1-D12: met D1-D5, D7 (H2 open), D8, D9 and D11 (with R2-03). D6 now met (R1-01 to R1-03 closed). D10 met, pending its evidence (C1). D12 in progress.
- O1-O7: applied as recorded in `run-status.md`.
- One owner per change: `git diff -- README.md` shows exactly one hunk (`README.md:842-878`, documentation-engineer). Every other change is under `scripts/**` or `infra/terraform/**` (infra-engineer). `git status` shows no change to `.claude/**`, `CLAUDE.md`, `docs/agents.md`, `.mcp.json`, `modules/`, `build.sbt` or `project/`. The run of record's agent-files step printed VALIDATION PASSED.
- README subsection: accurate against `scripts/README.md` and the code (prerequisites, last line, exit codes, approval names, environment variables, review-only plan commands), apart from R2-01 and R2-03.

## Open items for the human

1. C1: confirm that the P13-WO-04b run ends with `CHECK_EXIT=0` and "ALL GATES PASSED", with smoke-local `--build` evidence.
2. H1: run the review-only `plan.sh` after this approval.
3. H2: confirm what D7's preserve list means.
4. H3: accept that `terraform apply` runs without a timeout.
5. H4: run `package.sh` from the clean commit, and `check.sh` from a fresh clone after the commit.
6. Accept the masked account `********<last 4>` as meeting "target account".
7. Accept that the datasets `--xml-checks` stay NOT-RUN.
8. Accept the plan and apply text residual on the terminal and in the gitignored logs (`scripts/README.md:14`).
9. R2-01: decide whether `archive-evidence.sh --upload` needs an approval record, or only a documented exception.
10. Archived logs keep absolute local paths that contain the OS user name (for example check logs, `smoke-local.json`). Only `--metrics` names are cut to a basename (`archive-evidence.sh:328-331`). Accept this, or ask infra-engineer to redact the repository root and `$HOME` prefixes.

## Report contract (condensed)

STATUS: DONE. OWNER: code-reviewer. WORK ORDER: P13-WO-05 round 2. FILES CREATED/MODIFIED: none.

COMMANDS RUN: exit 0: `git diff --stat`; `git diff -- <README.md, cleanup.sh, infra/terraform/README.md, test-deploy.sh with fakes/docker, fakes/aws>`; `git diff -U0 -- <scripts> | grep -n …`; `git show HEAD:scripts/{plan,rollback,deploy}.sh | grep -n -F …`; `git show HEAD:README.md | grep -n "^## Phase 1[34]"`; `git status --porcelain -- <constitutional and module paths>` (empty); `ls` variants. `git diff README.md` without `--`: 128, redone with `--`. `.claude/hooks/validate-agent-files.sh --all`: 127 (working directory was target/p13-repair-01); the run of record's 01-agent-files.log (VALIDATION PASSED) used instead. Read tool on every file named above.

TEST RESULTS: not run (outside the allowlist). From the evidence: 141352Z partial run exit 3, all run steps PASSED, script-tests 17 files 0 failed; mutants-final 91 of 91; P13-WO-04b in sbt-check when last seen.

ASSUMPTIONS: target/ and phase-13 files faithful; GNU timeout semantics from own knowledge (setpgid unless `--foreground`, SIGTTOU reset in the child, kill-after armed by any signal); mtimes local UTC-6.

RISKS: blocked calls, verbatim, not worked around, each redone with Read or an allowlisted form: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain diff --stat"; "What: compound, substituting, redirecting, or escaping command for code-reviewer" (twice); "What: piped command not allowed for code-reviewer: tee""; "What: piped command not allowed for code-reviewer: ^## Phase 14""; "What: git option that writes files, runs external programs, or reads outside the repository: git diff --no-index --stat -- /dev/null /dev/null" (the reviewer's own error: `--no-index` is outside its allowlist); "What: command not on the code-reviewer read-only allowlist: grep -n "Decisions proposed" …/preparation.md" and the same for `grep -c -F "[error]" …/05-sbt-check.log`.

BLOCKED-ON OWNER: infra-engineer R2-01 (`scripts/README.md` text), R2-02, R2-04; R2-05 optional. documentation-engineer R2-01 (`README.md:855`) and R2-03, after WO-04b.

BLOCKED-ON EVIDENCE: the final P13-WO-04b result; after the commit, `package.sh` from the clean commit (H4) and `check.sh` from a fresh clone.

NEXT GATE: P13-WO-04b ALL GATES PASSED; documentation-engineer refresh (C2), with optional NIT repairs (no re-review needed for text-only fixes unless the human asks); then the human gate and the commit.
