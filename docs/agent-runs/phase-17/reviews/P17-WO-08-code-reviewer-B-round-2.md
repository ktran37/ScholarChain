# P17-WO-08 code-reviewer, review B round 2 (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P17-WO-08 review B, round 2 (re-review of repairs, updated gate table)

# VERDICT: APPROVE WITH CONDITIONS

There are three conditions. C1 is one short text edit; C2 and C3 are the WO-09 and WO-10 outputs already planned. No BLOCKER or HIGH. When all three are closed I can give a plain APPROVE.

# 1. Conditions

| # | What | Owner |
|---|---|---|
| C1 (new, LOW, wrong fact; I missed it in round 1) | `docs/runbook.md:164` says "B4: both Neptune loads FAILED, `OUT_OF_MEMORY_ERROR`". The evidence is `experiments.md:161-166`. B4's passes kept no error text. The later diagnostic pass recorded OOM for the nodes load only. The relationships load ended `LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED`. In the same edit, align with the corrected `README.md:274` (class and LOW parallelism changed together, so the fix cannot be attributed to either): `architecture.md:182` and `:238`, `service-limits.md` finding 6, `threat-model.md:190`, `data-lineage.md:316`. The runbook row is the condition. The others are wording for consistency. | documentation-engineer |
| C2 (findings 5 and README D14) | WO-10 manifest as described in finding 5. It must also keep the local package digests apart from pushed registry digests: the `p17-wo-09a/06-package-manifest.json` values are `localImageId`, built at `ad262f3`, never pushed. | deploy-engineer |
| C3 (finding 12 and the gate) | WO-09 final run at the documentation commit: clone hash, `sbt clean check` with per-project totals, `scripts/check.sh` 13 steps with archived step logs and checksums, clean `git status` after. Also run the README "API query examples" blocks exactly as printed. Their token, `AUTH`, `ANSWER` and `jq` lines were added after the replay and only syntax-checked (`README.md:88`, `:202`). | test-engineer |

# 2. Findings from round 1

| # | State | Evidence |
|---|---|---|
| 1 | CLOSED | `phase-01/report.md` diff has 14 added lines and 0 removed. The FILES CREATED line is restored. Added lines are marked "Orchestrator addendum". "The agent's own text is unchanged" is now true. |
| 2 | CLOSED | `data-lineage.md:119` cites `UnicodeAdversarialSpec` line 298 and states the split-boundary limit. |
| 3 | CLOSED | `architecture.md:184`, `threat-model.md:182`, `runbook.md:71`. I checked the cited plan-log lines: 13/19/22 at 3420 to 3510 (Phase 15) and 10/15/20 at 3363 to 3453 (Phase 14), both on two budgets. |
| 4 | CLOSED | `api-reference.md:211` and `rest-api.md:303-304` corrected and dated. |
| 5 | OPEN, condition C2 | Waits for WO-10. |
| 6 | ACCEPTED LIMITATION | No objection. The false row stays at `infra/terraform/README.md:88`; the dated note in `rest-api.md` section 4 says the opposite. Still recommended as a later one-row edit. |
| 7 | CLOSED | Dated notes in `rest-api.md` section 4 and `entity-resolution.md` 14.4. Both are line-neutral in the diff. |
| 8 | CLOSED | Sections 4.2 to 4.7 rewritten. I compared the lists with the counter and reject calls in `DblpMapLogic`, `GroupResolver`, `BlockingLogic`, `TeamLogic` and `IdentifierJoinLogic` and found no mismatch. The 63-name check is the orchestrator's. |
| 9 | CLOSED | `api-reference.md:91` states the placeholder text. I did not open the cited `kept` body beyond its signature. |
| 10 | CLOSED | Pointer in `phase-04/agent-report.md:7`. |
| 11 | ACCEPTED LIMITATION | Stated in `threat-model.md:247`; a later Known-gaps bullet belongs to factory-engineer. |
| 12 | OPEN, condition C3 | Waits for WO-09. |
| 13 | CLOSED | `agent-reports/P17-WO-02-infra-engineer.md` has the full contract. |

# 3. New observations, not conditions

1. **I missed an unmet human condition in round 1.** Phase 13b Part A G1 (a) was required before the held-out run (`human-gate-part-a.md:34-35, 43, 69`) and was in the Part B follow-ups I had read. It is now disclosed in `evaluation.md` section 9 item 14, section 11 item 13, section 12, and `README.md:271`. It does not block the release, but the human must accept it knowingly at the gate.
2. **`docs/evaluation.md` changed after the Phase 16 gate.** It has an honest post-gate label and adds no measurement. The four release times equal `experiments.md` section 2.2. I did not check the other new numbers (review A scope). The human gate record should name this edit.
3. **`run-status.md` omits two WO-09a disclosures.** A `docker images` listing showed the AWS account ID in the agent's session (not in the evidence). Helper scripts and the in-place masking of logs were done through Bash outside `tests/**` (gap 1A). Add one line (orchestrator).
4. `entity-resolution.md` 14.4 still gives the 64 MiB input limit that Phase 15 superseded. WO-01c reported it. Limitation.

# 4. Final gate, updated

| Gate | State | Evidence and remainder |
|---|---|---|
| `sbt clean check` from a clean checkout | NOT YET (C3) | Baseline at `ad262f3` and Phase 16 fresh clone passed. Phase 17 has no change outside docs, README and evidence (`git status`). |
| Terraform validates; plan matches environment or documented final state | MET by the documented final state | `terraform-validate` PASSED; 0 resources. No archived plan log for `c7886db`; its sha256 is in the signed record. |
| README commands replayed | MET for local commands, except the printed API blocks (C3) | WO-09a: `sbt fmt` (empty status), `Test/compile`, PipelineDriver twice, `services/assembly`, curls, replay exercise 17 of 78 failed then 78 of 78 passed, `package.sh` with 3 checksums. `sbt check` and `check.sh` are in the baseline. Limitations, all labelled in the README: `run-experiment.sh` dry run, GitHub clone, model step, AWS commands. |
| Bounded pipeline can be rerun | MET locally | Same run ID `run-b0a79192...` twice, 4,531 records each, equal after masking the output root; not byte-identical, and the README says so. No cloud rerun without a redeploy. |
| Query and evidence examples work | MET locally | `api-http-status.txt`: readyz, query, evidence, bundle, explain, neighbors all 200; no token 401. Jar `2283b5df...458d4c` from `ad262f3` code. The bridge answer is weak, as the README says. No ranking was answered on AWS (`README.md:248`, `:272`). |
| Final reviewer returns APPROVE | NOT YET | C1 to C3. |
| Cleanup rehearsed safely | MET | Unchanged from round 1. |
| Release manifest complete | NOT YET (C2) | WO-10. |

# 5. Accepted limitations (no action before submission)

Findings 6 and 11; rag wording-binding; Phase 15 and 16 follow-ups; G1 module-graph line if amendment B is declined; G1 (a) held-out cells (human acceptance needed); one API service instead of three, two real enrichment datasets, and no live ranking answer (review A scope, all disclosed in the README); observation 4.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: `git status`, `git diff`, `git show` with grep, `ls`, and Read. All exit 0. No command was blocked this round.
TEST RESULTS: not run (law 14). Relied on the WO-09a logs I read: `05-testonly-pass-after.log`, `03-hadoop-run-1.log`, `03-hadoop-comparison.txt`, `06-package.log`, and the API files `04`, `06`, `11` and the status list. The 17 of 78 fail-before count is from the agent's report; I did not open that log.
VALIDATION RESULTS: link check, 63-counter check and evidence checksums are the orchestrator's, not re-run. The saved `P17-WO-08-code-reviewer-B.md` matches my round 1 report as I read it.
ASSUMPTIONS:
1. The WO-09a logs are masked copies, as disclosed, not raw bytes.
2. README lines outside 84 to 285, the final report, the demo script and the incident records are review A's scope.
3. Not checked: public AWS limit values, Mermaid rendering, the nine graph templates.
RISKS: the round 1 disclosures stand. Tight timing: any document edit after WO-09 starts needs a new clone run or a stated difference, so close C1 first.
MANUAL ACTION REQUIRED (human): confirm the Phase 14 pasted Anthropic key is deleted at the provider; accept or decline G1 (a) and amendment B; note the post-gate edit of `evaluation.md`; look at the Mermaid diagrams on GitHub; video, tag, instructor access.
BLOCKED-ON OWNER: documentation-engineer (C1); deploy-engineer (C2); test-engineer (C3); orchestrator (observation 3).
BLOCKED-ON EVIDENCE: WO-09 output and WO-10 manifest.
NEXT GATE: C1, then the documentation commit, WO-09, WO-10, a short re-check for APPROVE, then the human Phase 17 gate.
