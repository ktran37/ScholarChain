# P15-WO-53 code-reviewer: experiment follow-ups (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**. No blocking defect.
- Both code changes fail closed.
- The tests fail before and pass after.
- 219 of 219 mutants are killed.
- No committed manifest or evidence changed.
- The conditions are evidence the reviewer could not produce with its allowlist.

## Checks

1. **stage_run** (`stage_run.py:528-551`).
   - An unreadable read (`rc != 0`, or output that is not a JSON object) goes to `unreadable`; a differing checksum goes to `differences`. Each gets its own message.
   - Any problem raises exit 3. M214 is killed.
   - Tests assert exit 3 and no script for: all reads failing, a 404, output that is not JSON, and mixed cases (`test_wo53.py:86-147`). R1ReplayTest replays B4-r1 and gets "16 … could not be read".
   - `input-checksum-check.json` keeps `compared` and `differences` and adds `read` and `unreadable`. Only tests read it.
2. **sc_vectors.**
   - Both layouts are counted (`redacted_dirs`, lines 67-76).
   - No double count. B passes are keyed by Spark run. A pass with no Spark run is keyed by `(experimentId, startedAt)`: merging two such passes is not possible in practice, merging keeps the maximum, and if the key is missing each directory is counted on its own.
   - `has_redacted_copy` (lines 179-190) matches the same `raw-run-NN` (M218).
   - From the copies alone the count is 9,700 = A 1,000 + B 8,397 + C-r3 300 + F 3, confirmed. The 300 gap is C-r2's missing copy, confirmed by listing.
3. **Citation test** (`test_wo53.py:309-431`).
   - Robust. It checks each citation at the manifest's adding commit through `git show`, and checks working-tree citations by content.
   - Spot checks: at 2fc9483 the text is at LoadModel 517, so r1's `:511` was wrong; at 45b644d it is at 556, with `statusPolls` at 628-629.
   - The stale citations are documented in the docstring and in `experiments/README.md`.
4. **Tests.**
   - Fail-before: "Ran 19 … FAILED (failures=12, errors=2)", exit 1.
   - Pass-after: "Ran 19 … OK", exit 0.
   - Suite: "Ran 363 … OK", 219/219 killed.
   - All three headers show HEAD 45b644d and the same ten sha256 values. File times come before the run start.
5. **No committed manifest or evidence changed.** `git diff --stat HEAD -- docs experiments/p15-…` is empty.
6. **Process.** The three logs written by Bash redirect are exactly the paths the work order named (gap 1A, authorized). Moving the helper into `experiments/tests/` after the guard blocked the scratchpad write is acceptable: it is in the engineer's own territory and nothing was rephrased.

## Conditions, closed by the orchestrator

All three are in `verification/test-logs/wo53-orchestrator-evidence.log`:
- **C1 (sha256).** `shasum -a 256` of the ten files matches the `experiment-tests-wo53.log` header ("OK" for all 10).
- **C2 (ledger).** Offline `sc_vectors.ledger(repo root)` prints `{"ledgerVersion": "experiment-vector-ledger/3", "used": 10000}`, exit 0.
- **C3 (citation test after WO-54).** `python3 -m unittest test_wo53`, rerun on the final WO-54 storage text: "Ran 19 tests … OK".

## Findings (LOW / INFO, none blocking)

1. LOW: sha256 values were not independently checked by the reviewer (closed, C1).
2. LOW: no saved artifact for the 10,000 ledger (closed, C2).
3. LOW: the working-tree citation check reads files that other agents own: storage's RunLoader and LoadModel, and infra's `run-experiment.sh`. A future storage rewording breaks the experiment suite, and storage's `sbt check` does not run that suite. Rerun after WO-54 (closed, C3).
4. LOW/INFO: this is the first experiment test that needs real git history. It fails closed on a shallow clone (`test_wo53.py:35`).
5. INFO: a read that exits 0 with empty output or no `ChecksumSHA256` is still reported as a difference. It still refuses.
6. INFO, existing: the ledger from copies alone under-counts by 300 (C-r2 has no committed copy). The Phase 15 report should state this.
7. INFO, existing: a flat copy still excuses any missing raw dir of its experiment.
8. INFO: no mutant targets `_err_head`, the experiment-ID check in `has_redacted_copy`, or the `read` count.

## Guard blocks (reported, not worked around)

The reviewer used Read instead in each case.

- "command not on the code-reviewer read-only allowlist" for `git grep -n "input-checksum-check" …`.
- "compound, substituting, redirecting, or escaping command for code-reviewer" for a `git show … | grep -o -E "…(scala|py|sh)…"`.
- "command not on the code-reviewer read-only allowlist" for `grep -n -i -e "10000" …`.
- A compound-command block for a `git show … | grep -F -e … "$id …"`. That path was not pursued, so the RunLoader line numbers in the docstring were not checked independently.
