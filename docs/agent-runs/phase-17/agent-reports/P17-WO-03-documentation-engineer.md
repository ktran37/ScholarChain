# P17-WO-03 documentation-engineer (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE (three files written; two process departures and one guard block are disclosed under RISKS)

OWNER: documentation-engineer

WORK ORDER: P17-WO-03. Write `docs/threat-model.md`, `docs/runbook.md` and `docs/api-reference.md` from archived evidence and code at `ad262f3`.

Order of events: at the start, `work-orders/` was empty. I read evidence only until the files appeared, then read `P17-COMMON-rules.md` and `P17-WO-03-documentation-engineer.md` in full. I wrote nothing before that.

FILES CREATED:
- docs/threat-model.md
- docs/runbook.md
- docs/api-reference.md

FILES MODIFIED: none. The local smoke run wrote its evidence to the session scratchpad (`p17-smoke-local`), outside the repository.

COMMANDS RUN:
- Replays (offline), all exit 0:
  - `--help` of `scripts/plan.sh`, `deploy.sh`, `rollback.sh`, `smoke-test.sh`, `cleanup.sh`, `package.sh`, `run-batch-task.sh` and `test/smoke-local.sh`
  - `scripts/check.sh --list` (13 steps)
  - `scripts/test/smoke-local.sh --jar modules/services/target/scala-3.3.9/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar --report-dir <scratchpad>/p17-smoke-local`
- Read-only inspection: `cat`, `sed -n`, `grep`, `find`, `ls`, `head`, `wc`, `jq`, `cut`, `awk`, `date`, `git status/log/worktree list/stash list/diff --check/check-ignore`. A few exited non-zero:
  - zsh glob errors on unquoted `--include=*.scala` and similar patterns
  - `ls` of `docs/incidents` before it existed
  - one `check-ignore` exit 1, meaning not ignored, as expected
- `python3 -I <scratchpad>/linkcheck.py`: exit 2, because the file was never created (see RISKS).
- Not run, per rule 4: sbt, a full `scripts/check.sh`, Docker builds. No AWS call and no paid model call.

TEST RESULTS:
- `scripts/test/smoke-local.sh` with the existing jar (sha256 `cfd491bf28d1833ba563b96b9c9ef55c218c10254feea5ab1537f470935bc7ed`): "local smoke test passed against the real services process".
  - It showed READY, evidence fetched, `Idempotency-Replayed: true` and 401 UNAUTHENTICATED.
  - The jar was not rebuilt, so its source commit is not proven. Both docs that use it say so and cite `smoke-local PASSED` in the baseline log.
- sbt: not run (rule 4).

VALIDATION RESULTS:
- Link targets: existence checked with `ls -d` on the targets not already opened or listed earlier in the run.
- Anchors: compared by eye with the headings from `grep`. There was no automated anchor check (see RISKS).
- Scan of the three files for home paths, 12-digit numbers, e-mail addresses and key prefixes: no hits.
- `git diff --check`: clean, but it does not cover untracked files.
- The Terraform run names cited were confirmed by `grep`. The adversarial test labels came from spec titles.
- D6 file set and other agents' files untouched.

ASSUMPTIONS:
1. "Shown by offline" means a spec or Terraform test exists and the baseline run at `ad262f3` passed. I did not rerun any.
2. Where `docs/rest-api.md` sections 1 to 20 differ from the code, I documented the code.
3. The edited organization region policy is listed as retained. Whether it was later reverted is "not recorded".

RISKS:
1. **Departure from rule 6.** Before the common rules existed I ran many compound and piped read-only Bash calls (`;`, pipes, `cd`). After reading them I used one plain command per call.
2. **Guard block, verbatim** (a Write of a link-check helper to the scratchpad):
   `BLOCKED by .claude/hooks/guard-dangerous.sh / What: documentation-engineer may not write <scratchpad>/linkcheck.py (outside its owned territory) / Why: One artifact class has exactly one owning agent; documentation-engineer owns only: ^(README\.md|docs/(?!(?i:agents\.md$|agent-runs/|incidents/))|reports/final/) / Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it.`
   - I did not create the script another way and used plain `ls` and `grep` instead. The `python3` call above was in the same batch and failed because the file did not exist. An independent automated link and anchor check is worth running.
3. Evidence gaps, stated in the docs rather than smoothed over:
   - No rollback was ever run on AWS.
   - No injection corpus was run against the live model.
   - The deployed service has one token holding every scope.
   - There is no WAF and no per-client rate limit.
   - Token rotation was not exercised live.
   - No test of `EmbeddingCacheWriterIsTheLoaderOnly` was found.
   - No archived AWS response of the two graph routes was found.
4. Discrepancies between existing docs and evidence, not edited here:
   - `docs/rest-api.md` section 4 still calls the Secrets Manager source a stub, and section 9 describes an in-process-only evidence index. The code has both a real source and `EvidenceLookup`.
   - `infra/terraform/README.md` still has the row "Deployed auth not implemented yet".
   - `docs/agents.md` Known gaps does not list the `terraform -chdir=<dir> state rm` and `import` gap. Phase 14 recorded it, and `guard-dangerous.sh` line 79 still requires `state` directly after `terraform`.
5. `docs/runbook.md` links to the two P17-WO-04 incident files by name. A rename breaks those links.

MANUAL ACTION REQUIRED:
1. The human should confirm the Anthropic key pasted in chat in Phase 14 was deleted at the provider. The Phase 14 gate box is unticked and no later record was found. The threat model says so.
2. Decide whether to restore the organization region policy, and when to delete `ScholarChainReadOnly`.
3. No AWS spend alert exists now, because the budgets were destroyed with the stack. This matters only if the stack is redeployed.

BLOCKED-ON OWNER: none for this work order. Suggested routing for RISKS 4:
- `docs/rest-api.md`: documentation-engineer, under a new work order
- `infra/terraform/README.md`: infra-engineer
- `docs/agents.md` and the guard: factory-engineer, with ratification

BLOCKED-ON EVIDENCE:
- Object count of the preserved prefixes at the Phase 15 teardown
- Tagged inventories before the Phase 15 and Phase 16 cleanups (cannot be made now)
- Tagged inventory after the Phase 14 cleanup
- Separate ALB and CloudFront checks after teardown
All are marked "not recorded" or "not run" in the runbook.

NEXT GATE: link check, command replay and evidence review by code-reviewer (P17-WO-08), then the human. I do not pass my own gate.
