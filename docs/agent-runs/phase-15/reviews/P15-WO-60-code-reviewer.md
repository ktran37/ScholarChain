# P15-WO-60 code-reviewer review (condensed by the orchestrator)

**VERDICT: APPROVE WITH CONDITIONS.** There are 0 high-severity findings, 1 medium, 4 low and 1 info.

## Verified correct
- All 13 peak rows (Average, Maximum and first max time) match `emrCpu`, rounded correctly.
- 98 points.
- The original and added-by-scale-out CORE labels match the raw creation times for B1 attempt 7, B1 attempt 8 and B3.
- The collection, INDEX (54 files checked, rules /4 and /3) and the final log all match.
- The caveats (collected after the run, 5-minute resolution, period starts) are stated wherever CPU is reported.
- The WO-57 history (`f977e799…`, cited by the signed gate) is kept.
- All new links exist on disk.
- Scope: only `docs/experiments.md` changed.

## Findings
1. **MEDIUM.** `docs/experiments.md:98-101`, the "Replay for P15-WO-60" paragraph, quotes command output that no saved log supports.
2. **LOW.** Lines 93-94 say only provenance and INDEX differ; `SHA256SUMS` changed too.
3. **LOW.** Lines 225-228 compare B3's original node with B1's added nodes and leave out B1's original peaks. "Ran low" holds only for the Average: B3's added node reached a Maximum of 53.874.
4. **LOW, at commit.** The new citation targets are untracked. Commit them together (WO-59 conditions C1 to C3).
5. **LOW.** Lines 692-693 are a work-order note, not a limitation.
6. **INFO.** Lines 728-729: add "(raw -06:00, converted to UTC)".

## Guard blocks (not worked around; the reviewer used Read)
- `git -C … diff -- docs/experiments.md`: "command not on the code-reviewer read-only allowlist".
- `jq .emrCpu …/provenance.json`: "command not on the code-reviewer read-only allowlist".
- `grep -n "emrCpu" …/provenance.json`: "command not on the code-reviewer read-only allowlist".

## Re-check after repair round 1: **APPROVE WITH CONDITIONS** (commit-time only)
- Findings 1, 2, 3, 5 and 6 are closed, and `[r60]` is correct. The repaired values match `emrCpu` and the raw creation times.
- Finding 4 is met at commit: `docs/experiments.md` goes in one commit, staged by path, with every untracked file it cites, leaving out the other session's dirty files.
