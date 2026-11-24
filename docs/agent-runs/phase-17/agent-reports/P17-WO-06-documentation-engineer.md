# P17-WO-06 documentation-engineer (final report, saved by the orchestrator; local paths made relative)

STATUS: PARTIAL. The README is written. Its link check passes except for three targets that other work orders own and that did not exist when I finished. A few documented commands were not replayed, and the README marks each one.

OWNER: documentation-engineer

WORK ORDER: P17-WO-06: insert the submission README at the top of `README.md`, and keep the course text below it unchanged except for dated correction notes. The work order and common rules did not exist when I started (empty folder at 13:27 CST). I had only done read-only preparation when they appeared, then read and followed both, before your reminder arrived.

FILES CREATED: none in the repository

FILES MODIFIED: README.md (437 lines added, 0 deleted; sha256 3489bc7c13272c7797af4933b30419a26367c74245fe63a3ab8ec77c2dc9bb28). It holds the submission part, the heading "Course assignment (kept for reference)", and two dated correction notes: one in the Phase 13 subsection and one under the Phase 13b "Live clients" heading.

Side effects outside Git:
- `target/smoke/local-run-20261124T193022Z/` (gitignored).
- In the session scratchpad: a clone (`wo06-clone`) and a regenerated derived set (`derived-wo06`). Both can be deleted.

COMMANDS RUN (exit status; plain reads with cat, grep, ls, sed and git log are left out):
- `.claude/hooks/validate-agent-files.sh --all`: 0, "VALIDATION PASSED" (18 agents)
- `bash docs/agent-runs/phase-03/probe-amendment-A3.sh .claude/hooks/guard-dangerous.sh`: 0. Piped to `diff` against the archived log, it differed only in the 3 header lines.
- `echo 'terraform destroy'` (README Phase 1 probe 3): blocked by the guard, which is the expected result
- `scripts/test/smoke-local.sh` (no `--build`; jar packaged under tag c7886db): 0, passed
- `python3 -I datasets/scripts/validate_manifest.py`: 0, "25 passed, 0 failed, 0 skipped, 1 not run" (also run without `-I`, same result)
- `terraform -chdir=infra/terraform fmt -check -recursive`: 0
- `terraform -chdir=infra/terraform/envs/course validate`: 0
- `python3 -I experiments/derive/derive_all.py --list ... --out <scratchpad>`: 0, "54 files, 12 steps, combine chain problems: none"; `diff -r` against the committed set: empty
- `shasum -a 256 -c --quiet FROZEN-SHA256SUMS` (in the Phase 16 frozen directory): 0
- `bash scripts/test/test-doc-citations.sh`: 0, 3 checks
- `jq empty releases/course-54260c8.json`: 0; `grep "Status: CLOSED"` on the two incident records: both match
- `scripts/check.sh --list`, `scripts/cleanup.sh --help`: 0
- `bash experiments/p16-evaluation/replay_local_10k.sh --out-root target/p17-wo06-replay-check --dry-run`: 2, refused because the tree is dirty; nothing written
- `git clone` into the scratchpad, then in that clone `git checkout -b replay-p15-wo-50 7399653` and `git checkout a909a40 -- <2 paths>`: 0. No branch was switched in the real checkout.
- Version commands: claude 2.1.328, OpenJDK 17.0.20.1, terraform 1.16.5, aws 2.40.3, docker 29.1.3, jq 1.7.1, shellcheck 0.11.0, trivy 0.76.2, python3 3.9.6, git 2.39.5, bash 3.2.57, uvx 0.13.6
- `git diff --numstat` and `git diff --check` on README.md: 0
- An inline read-only Python check of links, anchors and course-text identity (results below)

TEST RESULTS: no sbt, `scripts/check.sh` or Docker build was run (common rule 4). The README cites `docs/agent-runs/phase-17/verification/check-baseline-ad262f3.log` (13 steps passed).

VALIDATION RESULTS:
- **Course text:** byte-identical to `HEAD:README.md` once the two notes are removed (checked by script).
- **Anchors:** no old README anchor is missing, and no inserted heading collides with an old one. `grep README.md#` in committed files finds no link into the root README from another file; the hits point to scripts, infra or module READMEs.
- **Line citations:** many older evidence files cite README by line number. The intro says those refer to the file at the cited commit (`git show ad262f3:README.md`).
- **Links:** all relative links and anchors resolve except `docs/service-limits.md` (P17-WO-02), `docs/demo-script.md` and `reports/final/final-report.md` (both P17-WO-05).
- **Content rules:** no absolute home path, 12-digit number or e-mail in the inserted part other than the student line.

ASSUMPTIONS:
1. The repository URL is the git remote (github.com/ktran37/ScholarChain). Privacy and instructor access cannot be checked from the repository.
2. The model is recorded as `claude-opus-5-5` for this session only. Effort and settings per phase are "not recorded".
3. The bounded replay exercise is P15-WO-50 (storage-engineer, commit a909a40, parent 7399653). Its 17-of-78 and 78-of-78 results are the archived ones.
4. D11, D14 and D20 are marked partial and D19 not done. D17 and D18 say "accepted only after the final review".

RISKS:
1. Guard block on a read-only grep for the student identity. Not rephrased; the work order supplied the values. Verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) / Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session. / Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need."
2. Guard block on writing a curl replay script to the scratchpad. I dropped that path, so the hand-typed curl lines, and the explain, bundle and graph routes, were not replayed; the README says so. Verbatim: "What: documentation-engineer may not write <scratchpad>/api-replay.sh (outside its owned territory) / Why: One artifact class has exactly one owning agent; documentation-engineer owns only: ^(README\.md|docs/(?!(?i:agents\.md$|agent-runs/|incidents/))|reports/final/) / Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it." The `bash` call that would have run the script was in the same batch and exited 127 (no such file).
3. Expected guard block for the documented probe: "What: terraform apply/destroy (or wrapper or -auto-approve) / Why: Only a human, after reviewing the plan and cost, may change live infrastructure. / Instead: Ask infra-engineer for terraform fmt/validate/plan output; the human runs apply. Deployment goes through deploy-engineer and scripts/deploy.sh after approval."
4. The auto-mode permission classifier denied the dry run of `scripts/run-experiment.sh` (no `--execute`; manifest p15-a1-hadoop-10k-r5) with "Permission for this action was denied by the Claude Code auto mode classifier. Reason: [Destructive or Unwanted Actions]". Not retried. The README says it was not replayed.
5. I put scratch output outside my territory through Bash (the derived set and the clone), before the block in item 2 showed that the fence covers the scratchpad. No repository file was involved.
6. `smoke-local.sh` replayed a jar with package tag c7886db, not HEAD. The HEAD build is covered by the baseline only.
7. The course asks for three independently deployable services. The README reports two ECS services plus one-off tasks, with no instructor approval found. code-reviewer should look at this.
8. Two statements of the billed cost exist ($4.41, and about $6). Both are given, as lower bounds.
9. The archived probe script hard-codes another checkout's absolute path (harmless to the result).

MANUAL ACTION REQUIRED: the human adds the final tag and video link, and grants instructor access.

BLOCKED-ON OWNER: none for this file. If the final review asks, `documentation-engineer` updates the D17 to D19 states when P17-WO-02 and P17-WO-05 land. The `CLAUDE.md` module-graph line is `factory-engineer` (P17-WO-07).

BLOCKED-ON EVIDENCE: existence of `docs/service-limits.md`, `docs/demo-script.md` and `reports/final/final-report.md` (rerun the link check after they land); replays of the sbt commands, the curl lines, the `run-experiment.sh` dry run and the model part of the replay exercise.

NEXT GATE: link check rerun, then P17-WO-08 (code-reviewer final review) and the human Phase 17 gate
