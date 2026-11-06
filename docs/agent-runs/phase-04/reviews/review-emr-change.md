# code-reviewer review: EMR default release change (emr-7.5.0 to emr-7.12.0)

CONDENSED by the orchestrator from the reviewer's final message, 2026-11-06. Read-only review; the reviewer re-ran nothing (script execution is outside its allowlist) and read the orchestrator's logs `verification/emr-change-script-checks.txt` and `verification/emr-change-timeout-test.txt`.

## Verdicts
(a) The script change: **APPROVE**. (b) Gate acceptance: **REJECT**, unchanged: the human-written dependency approval record is absent and Phase 4 is not accepted anywhere.

## Findings
1. LOW, CONFIRMED: `scripts/` is untracked, so there is no git baseline; "only three lines changed" is not provable by diff. By reading lines 1-440: lines 71, 160, 167 are as claimed, the regex `^emr-[0-9]+\.[0-9]+\.[0-9]+$` accepts `emr-7.12.0`, the label flows only to `--release-label` (line 397) and the dry-run print, dry-run exits before any `aws` call, and the execute branch still needs the approval record and the `aws` binary.
2. MEDIUM, CONFIRMED (FIXED by the orchestrator after the review): stale statements in the draft (line 51, options (b)/(c), uncertainty 4), summary (items citing 7.5.0 vs 3.4.0, "NOT implemented") and INDEX. None said 7.12.0 was verified.
3. LOW, CONFIRMED (FIXED): this review file was cited before it existed.
4. LOW: Hadoop 3.4.1-amzn-4 on a cluster is untested; no document overstates it. Proposal, draft and handoff mark it NOT VERIFIED.
5. INFO: `project/Versions.scala` comments say versions are aligned with the EMR 7.x runtime line; Spark 3.5.9 is newer than EMR 7.12.0's 3.5.6-amzn-1 (Phase 6). Not edited.

## Checks
- No `emr-7.5.0` or `3.4.0` in the four files under `scripts/`.
- Approval state: `human-gate-library-hadoop-hadoop-mapreduce-client-common.md` absent; draft unsigned ("DRAFT, NOT A RECORD"); no `human-gate.md` or `commit.txt`; `ratification.md` empty and not a library record; no document claims acceptance.
- Ownership: script edit by infra-engineer via Edit; docs by the orchestrator; `Versions.hadoop` still 3.4.1; no constitutional file changed.
- Reviewer's process note: one `grep` was blocked by its allowlist and not worked around.
