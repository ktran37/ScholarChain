# Phase 17 test report (assembled by the orchestrator)

No code, Terraform, script, test, dataset or prompt file changed in Phase 17 (`git diff --name-only ad262f3` lists only `README.md`, `docs/**`, `reports/final/**` and `releases/**`). Every run below was local, in throw-away clones, with no AWS call and no paid model call.

## Final run at the documentation commit `b84f7ba` (P17-WO-09, test-engineer)

Evidence: [`verification/p17-wo-09/`](verification/p17-wo-09/) (138 files and EVIDENCE-SHA256SUMS, verified by the orchestrator after the copy); report [`agent-reports/P17-WO-09-test-engineer.md`](agent-reports/P17-WO-09-test-engineer.md).

| Run | Exit | Seconds | Result |
|---|---|---|---|
| `sbt clean check`, attempt 1 | **1** | 3,685 | **FAILED.** Nine project totals, 4,850 tests: 4,847 passed, 1 failed, 2 skipped. `RepairR2Spec` F3 timed out (75.774 s; limit 30 s). `VersionLedgerSpec` did not run. |
| `sbt clean check`, attempt 2 | 0 | 1,751 | Passed. 855 + 1,000 + 84 + 116 + 344 + 424 + 426 + 284 + 1,317 + 127 = 4,977 tests: 4,975 passed, 0 failed, 2 skipped |
| `scripts/check.sh` | 0 | 2,408 | ALL GATES PASSED (13 steps); its own `sbt check` step gives the same totals |

Attempt 1: the machine slept repeatedly during the Spark tests (power log lines in the evidence). Sleep is the likely cause and is not proven; no controlled rerun with sleep was made. The attempt stays a failed attempt. The test can time out again on a machine that sleeps.

- README API blocks, as printed: 200 on readiness, query, evidence, bundle, explain and neighbours; 401 without a token.
- Local demo blocks, as printed: every line exit 0 except the service block, whose service was stopped by its own process ID (README block 1 ended with 143 for the same reason); the same jar sha256 and the same Hadoop run ID as printed. Not run: the hook probes of item 4, the Neptune console, section 3 (live AWS), and the last line `rm -rf "$HOME/sc-demo"` (denied by the permission classifier in the agent's session).
- `git status --short` of the clone: 0 lines before and after.

## Baseline and replays at `ad262f3`

| Run | Result | Evidence |
|---|---|---|
| `scripts/check.sh` in a fresh clone (orchestrator) | exit 0, ALL GATES PASSED (13 steps) | [`verification/check-baseline-ad262f3.log`](verification/check-baseline-ad262f3.log) |
| README command replays (P17-WO-09a) | `sbt fmt`, `sbt Test/compile`, the Hadoop command twice (same run ID), the hand-started service, `package.sh` (no push) | [`verification/p17-wo-09a/`](verification/p17-wo-09a/) |
| Bounded replay exercise, as printed | 17 of 78 failed at the faulty parent, then 78 of 78 passed at the fix, as archived | same |

## Document checks (orchestrator)

Relative links and anchors: 851 checked at the freeze before commit 1, 0 bad; 329 in the three files changed after it, 0 bad. Release manifest: valid JSON; 23 file checksums recomputed, 23 equal. DOI overlap of the enrichment samples with the DBLP inputs: [`verification/doi-overlap.txt`](verification/doi-overlap.txt) (0 shared in the A and B inputs, 40 in the committed sample).

## Not run

No Terraform plan against AWS (nothing is deployed and agents make no AWS call; `check.sh` validated and tested the Terraform offline), no deployment, no cleanup run, no bounded pipeline on AWS. Those rest on the Phase 14 to 16 records.
