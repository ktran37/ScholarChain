# P15-WO-58 code-reviewer review (condensed by the orchestrator)

**VERDICT: APPROVE WITH CONDITIONS.**
- Every checked number matches `provenance.json` `emrMetrics`, `emr-metrics.csv`, the INDEX.json diff and the logs.
- WO-57 conditions 1 and 2 are met in §3 and §6 item 16.
- All new links resolve.
- History is kept and nothing is invented.
- Scope: only `docs/experiments.md`.

## Findings
1. **LOW, condition.** `docs/experiments.md:84` says the experiment-derive/2 set was "committed at `862c02c`". Its only commit is `78c4609`; `862c02c` is the HEAD at which it was replayed. Fix: "committed at `78c4609`, replayed at HEAD `862c02c`".
2. **LOW, condition.** `docs/experiments.md:186` (§2.2) says "CloudWatch Maximum per 60 s" without citing `collect_pipeline.py:111-114`.
3. **LOW, condition (commit).** "Every number cites a committed source" (line 5) holds only if one commit carries this file together with:
   - `verification/derived/**` (including the 10 new `emr-metrics.*` files);
   - `derive-all-final-wo57.log`;
   - the WO-57 and WO-58 work orders, reports and reviews;
   - the `experiments/**` changes.
4. **INFO.** Line 645: the "(0 points)" legend applies only to plotted labels. TotalNodesRequested and TotalNodesRunning are not plotted.
5. **INFO.** Line 647 is longer than the file's usual wrap.
6. **INFO.** The reviewer could not hash the working-tree INDEX.json; the orchestrator's hash closes this.

## Guard blocks during the review (not worked around)
- `git -C … diff docs/experiments.md`: "command not on the code-reviewer read-only allowlist".
- `grep -h AppsPending <two csv paths>`: "command not on the code-reviewer read-only allowlist".
- `git diff …/INDEX.json | grep -n -i "rule\|derive\|filesChecked"`: "compound, substituting, redirecting, or escaping command for code-reviewer".

## Next gate
documentation-engineer repairs findings 1 and 2; code-reviewer re-checks lines 84 and 186; then the human gate.

## Re-check after repair round 1: **APPROVE**
- Findings 1, 2, 4, 5 and 6 are closed:
  - lines 84-86: committed at `78c4609`, replayed at `862c02c`;
  - lines 187-188: `[cp]` cited;
  - lines 647-649: the legend sentence now covers plotted labels only;
  - lines 650-652: rewrapped;
  - the INDEX hash was confirmed by the orchestrator.
- WO-57 condition 1 is met wherever pending work is reported: lines 187-188, 417 and 627-630.
- Finding 3 remains a commit condition for the human: one commit carries `docs/experiments.md` with the regenerated derived set, `derive-all-final-wo57.log`, the WO-57 and WO-58 work orders, reports and reviews, and the `experiments/**` changes.
