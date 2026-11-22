# P15-WO-46 code-reviewer: B4 loader resume manifest r2 (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**. The manifest, retryReason, tests, mutants and log are correct. The condition is the commit and run sequence in finding 1.

## Checks

1. **Manifest diff: correct.** Compared field by field with `git show HEAD:experiments/p15-b4-loader-50k-r1/manifest.json`. They differ only in:
   - `id`;
   - `command[18]` (`--record`) and `resourceLimits.approvalRecordStage`: `human-gate-batch-p15-b-loader-r2.md`, which matches `RECORD_RE` (`stage_run.py:77`);
   - `outputDir` and `metricLocations[0]`: `target/experiments/p15-b4-loader-50k-r2/raw-run-01`, which matches `OUT_RE` (`stage_run.py:78`);
   - `resourceLimits.retryReason`.

   `retryOf` stays `p15-b4-loader-50k`. Every bound and flag is unchanged. `test_retry_b4_r2.py:62` checks the exact set of differing fields, and it passes. The r2 outputDir does not exist yet.
2. **retryReason facts: all match** the committed redacted evidence for B4 (run record, stage result, collected summary, batch task, events) and for r1 (run record, stage result, 16 head-object calls, 16 "not recorded" checksums, empty stage events). The code citations exist at HEAD.
   - `LoadModel.scala`: **:517 is correct and r1's :511 is wrong.** At HEAD, line 511 is `@param leaseSeconds`; line 517 holds the "pending load leaves the run PARTIAL" text. See finding 2.
3. **Retry rule, attempt check and ledger: accepted, by code reading.**
   - Chain from `3ef9398`: only `docs/agent-runs/**` plus the added r1 manifest. `retry_rule_problems` with `[A r1, A r2]` returns `[]`: both IDs map to the canonical `p15-b4-loader-50k` through `RETRY_SUFFIX_RE`, the stripped commands and bounds are equal, and the outputDirs are new.
   - Attempt check: equal to B3.
   - Ledger: r1 counts 0, so the Spark run's maximum stays 8,397. `pinned_cap` is 8,397; `loader_cap` for r2 is 1,603 + 8,397 = 10,000, so it returns 8,397.
4. **Tests and mutants: adequate.** The log header records the command, HEAD, the dirty files and the UTC time. 327 tests OK (313 + 14). 196 of 196 mutants killed (185 + M188-M198). `test_the_r1_facts_match_its_committed_evidence` reads the committed r1 evidence, which closes WO-45 finding 2 for r1.
5. **Commit order: confirmed** (finding 1).

## Findings

1. **MEDIUM (condition): commit and run sequence.** If either test file or the `mutants.py` change is in `3ef9398..HEAD`, `retry_rule_problems` refuses (`stage_run.py:288,291`) and `load_previous` exits 3 (479-482). r2's outputDir is then used, so an r3 would be needed. Left uncommitted, they fail the clean-tree check (`run-experiment.sh:107`). This is tested at `test_retry_b4_r2.py:328-336`. Required sequence:
   - (a) commit only the r2 manifest, plus `docs/agent-runs/` files;
   - (b) take `test_retry_b4_r1.py`, `test_retry_b4_r2.py` and the `mutants.py` change out of the working tree;
   - (c) the human signs and commits the r2 records;
   - (d) `aws login` immediately before the run, with a session that lasts at least the 3,600 s wall bound (r1's failure);
   - (e) restore and commit the tests only after B's loader reports COMPLETED.

   Until (e), the committed wo46 log names files that are not in the repository.
2. **LOW: wrong line citation in r1.** The r1 retryReason and the `test_retry_b4_r1.py:5` docstring cite `LoadModel.scala:511`; the text is at :517. LoadModel was last changed in `7adf538`, before `3ef9398`, so the citation was already wrong when r1 was written, and the WO-45 review missed it. The frozen r1 manifest cannot be edited. Fix the docstring at step (e).
3. **LOW (pre-existing; outside WO-46): the ledger does not read B's nested redacted copies.**
   - `sc_vectors.py:59` globs `verification/experiments/*`. A's copies keep their files directly there, but B's copies (b3, b4, b4-r1) keep them under `raw-run-01/`, so `counted()` (102-104) returns None for them.
   - B4's 8,397 is counted only from `target/experiments/p15-b4-loader-50k/raw-run-01`.
   - After an `sbt clean`, `missing_raw_dirs` (168) would excuse the missing raw dir. The ledger would drop to 1,603 and `pinned_cap` would be None. r2 would still get cap 8,397, but its ledger fields would be wrong.
   - **Precondition for r2: keep `target/experiments/**` (no `sbt clean`).** Follow-up for experiment-engineer after B's loader completes (`experiments/lib/**` is frozen until then).
4. **LOW (carried from WO-45 finding 2): B4 facts are hand-copied** in the tests. The reviewer checked them by hand, and they are correct.
5. **INFO: mutant coverage** is adequate, because the exact field-set comparison catches any change outside the retry fields (M195 shows that test killing a mutant).
6. **INFO: the r2 batch record.** The execution name is `<family>-a<attempt>-<record sha>` (`run-batch-task.sh:366`), so it is unique whatever the attempt value. r1 never started an execution. Following the A4-r5-r2 precedent (one attempt number per record of the command), r2 would carry `attempt: 3`. The human decides. B4's 900 s lease expired long ago.

## Guard blocks (reported, not worked around)

The reviewer used Read or a simpler `git show | grep` after each block.

- "command not on the code-reviewer read-only allowlist" for `git grep` (twice), `git ls-files`, `jq -c ".loader"`, `wc -l …/experiment-tests-wo46.log` and `tail -40 …/experiment-tests-wo46.log`.
- "piped command not allowed for code-reviewer" (twice), each caused by a `|` inside a grep pattern.
- "compound, substituting, redirecting, or escaping command for code-reviewer" (a `grep -o` with a `[^,]*` pattern).

## Sha256 (orchestrator, `shasum -a 256`; supplied for the reviewer's BLOCKED-ON EVIDENCE item)

- `experiments/p15-b4-loader-50k-r2/manifest.json`: `f25a11e1a44dc9c1bcfc42165f80b420cb25a8f17b6d12afeda49806cb1a7917`
- `experiments/p15-b4-loader-50k-r1/manifest.json`: `10d001cb0429d38e79d9f71aa69bc78286c69c455a3c5e9c40f85f311853ff6e` (unchanged)
- `experiments/tests/test_retry_b4_r1.py`: `b07a17f0a75159daef0b3027781cf3b103d527c4f221ef696204aaea432c366f` (unchanged from WO-45)
- `experiments/tests/test_retry_b4_r2.py`: `129dd627d3173004c60417822b6093cbce1c66b5c919e95b85e54275f361783d`
- `experiments/tests/mutants.py`: `5e768dc23fd14850bf8ee16878b97af3aa7b67f68197fd598001292f81c58110`
- `docs/agent-runs/phase-15/verification/test-logs/experiment-tests-wo46.log`: `557d5732eeb54d05d384b0cb7daf1574d8522eb86d362fb43cf49e255e159bf7`
