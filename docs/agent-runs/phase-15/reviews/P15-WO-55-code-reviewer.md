# P15-WO-55 code-reviewer: derived tables, plots, UTC, masking (final reports, condensed by the orchestrator)

## Round 1: APPROVE WITH CONDITIONS

- **What passed.**
  - The `--no-raw-sums` mode is explicit and keeps every value check. Without the flag, the redaction path behaves as before.
  - Spot checks against the committed redacted evidence all match:
    - D `levels.csv` (10 clients: p50 31018, p95 37467, p99 49654, 0.3113 q/s);
    - E `modes.csv` (11 groups × graph-only, vectors-only and fused) and `answers.csv` (unsupported row: 8 queries, 8 abstained, 0 with claims);
    - B1 raw-run-03 `capacity.csv` (scale-out 2→3 at 06:51:02Z/06:53:26Z, then 3→2 at 06:54:38Z and 0 at 06:59:12Z).
  - The UTC conversion is correct and keeps `atRaw`.
  - Masking passes: 1 known ID, 34 files.
  - The output is reproducible: one script, a committed list, byte-identical reruns.
- **Finding 1 (MEDIUM, condition).** Combined B priced the loader at the default $0.0283/h, but the B4-r3 manifest (`:33`) states $0.12672/h, so the cost was about $0.004 low. The ER change to $0.24132 (B2 `:52`) was justified.
- **Finding 2 (LOW).** The `test_wo53` expected value (9,700, or 10,000 once the C-r2 copy exists) is legitimate, not a weakening. It should be pinned to 10,000 after the C-r2 copy is committed (deferred).
- **Finding 3 (LOW).** FAILED labels were recorded only in INDEX `steps`; `files[]` and the per-run provenance carried no status.
- **Finding 4 (LOW).** The output did not state which attempts were left out of the set.
- **Finding 5 (LOW).** A partial `--out` is left if the raw data changes mid-run under `--no-raw-sums`. The run fails closed (no index is written), so such output must not be committed (deferred).
- **Finding 6 (LOW, test gaps).** No tests for the directory-symlink refusal or for `derive_tables --out` inside `--raw`, and no golden test of the default redaction (deferred).
- **Finding 7 (INFO).** Keeping bare 12-digit values that are not the known account ID is acceptable.
- **Finding 8 (INFO).** In the capacity plot, "provisioned" is the cumulative count of provisioned events.

## Round 2 (re-check of conditions 1 to 4): APPROVE

1. **Loader price, met.** `final-runs.json:32` passes `--loader-task-usd-per-hour 0.12672`, quoted from B4-r3 `:33`.
   - ER (B2 `:52`), A1-r5 `:33` (0.193) and A2-r5 `:33` (0.06586) are quoted and match HEAD.
   - `defaultsUsed` is accurate.
   - `derive_all.py:98-100` refuses args that differ from what the cited sources state (test and M247). CommittedListTest checks the quotes (M251, M252).
   - Combined B costs **$0.4083**, which is +0.044 h × (0.12672 − 0.0283) over the previous figure. Combined A is unchanged at $0.1695.
2. **Run status, met.** Every INDEX `files[]` entry has `runStatus`, and combined-b shows B4-r3 FAILED. Each per-run `provenance.json` has a `runRecord` (C-r2: FAILED, exit code 3, the run-record sha256). `derive_tables.py:354-361` refuses a run record that does not match (M246).
3. **Run selection, met.** There are 9 entries, and every attempt directory under `target/experiments` is either in the derived set or in `runSelection`.
4. **Logs, met.**
   - Fail-before: 27 tests, failures 20 and errors 5, exit 1.
   - Pass-after: 27 OK.
   - Full suite: 390 OK, mutants 250/250 killed.
   - The hashes in the logs and the INDEX equal the final file hashes.
- **Regressions.** None. The tables and plots are byte-identical to the round-1 set; only the provenance files, combined-b and INDEX changed. `mutants.py` changed by additions only.
- **R1 (LOW).** The C attempt 1 redacted copy cited in `runSelection` does not exist yet.
  - **Closed by the orchestrator.** `redact_raw.py --no-raw-sums` wrote `verification/experiments/p15-c-embedding-backlog/raw-run-01/`: "files 7; copied 7; value checks failed 0", with the note "raw SHA256SUMS absent (runner cut off); sums computed at redaction time". The copy contains no account number and no e-mail.

## Final generation (orchestrator)

- Command: `python3 -I experiments/derive/derive_all.py --list experiments/derive/final-runs.json --out docs/agent-runs/phase-15/verification/derived`
- Result: "34 files, 12 steps, combine chain problems: none".
- INDEX.json `b4e9caed…` and SHA256SUMS `43b417b6…` are the same as the reviewed review-1 output. Every other file is byte-identical to review-1, and all 35 checksums verify.
- The set contains no account number, no e-mail and no `/Users/` path.

## Guard blocks (reported, not worked around)

- Round 1: "command not on the code-reviewer read-only allowlist" for `git grep` and for `jq`. "Compound, substituting, redirecting, or escaping command for code-reviewer" for several `git show | grep` patterns that contained `\|` or `.\{…\}`.
- Round 2: the compound-command block for `git diff … | grep -A3 -B3 "run.record\|…"`.
- In each case the reviewer used Read instead.
