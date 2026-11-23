# P15-WO-58 documentation-engineer: `docs/experiments.md` for EMR pending work (final report, condensed by the orchestrator)

STATUS: DONE.

## Change
`docs/experiments.md` has 74 insertions and 19 deletions. Its sha256 is `309479c4c8bd32631a35e85d79286ab8a621597ea036804623308f24ee3537c6`.
- **§1.4:** 44 files plus INDEX.json and SHA256SUMS; INDEX `f977e799…`; rules experiment-derive/3 and experiment-derive-all/2; the final generation log. The WO-56 replay is kept as history (`b4e9caed…` at `862c02c`, confirmed with `git show`).
- **§3, EMR row:** pending work is now derived. It links `emr-metrics.csv` and `.svg` for A1-r5, A3-r5, B1 raw-run-03 and raw-run-04, and B3.
- **§2.2:** one sentence with 3 links to B's pending-work plots.
- **§6, item 16:** marked resolved by P15-WO-57, with its number kept.
  - It states "CloudWatch Maximum per 60 s period" (`collect_pipeline.py:111-114`, verified), not levels or averages.
  - ContainerPending peaks: A1-r5 12, A3-r5 16, B1 attempt 7 14, B1 attempt 8 12, B3 32, with their UTC times.
  - AppsPending peaks at 1 in A1-r5 and in both B1 attempts, and is 0 throughout A3-r5 (10 of 10 points) and B3 (21 of 21).
  - It lists the labels with 0 points.
- **§8 Sources:** 11 new reference definitions.

## Validation
- Link check over the whole file: 44 reference definitions and 39 inline links resolve, with 0 missing.
- The §1.4 command was replayed into the scratchpad: exit 0, 44 files, and `diff -r` against `verification/derived/` was empty.

## Risk
The page says "Every number cites a committed source". That holds only once WO-57, WO-58 and the regenerated derived set are committed together with this file.

No guard block.

## Repair round 1 (review findings 1, 2, 4, 5)
- Lines 84-86: "committed at `78c4609` … and replayed at HEAD `862c02c`".
- Lines 187-188: cites `collect_pipeline.py` lines 111-114 [cp].
- Lines 647-649: "a plotted label with no points". TotalNodesRequested, TotalNodesRunning and TaskNodesRunning are not plotted (a grep found 0 of them in all 5 SVGs).
- Lines 650-652: rewrapped.
- New sha256 `9f776b2e1b9e4aacd88a205236e5f55d2e5f3d4abe7b517e3b6915d7b95984b0`. Link check: 0 missing.
