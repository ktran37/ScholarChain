# Repair R4: BridgeRecord scaladoc on betweenness exactness (review round 1, finding 8, LOW)

| Field | Value |
|---|---|
| Owner | domain-engineer |
| Change | Scaladoc text only in `modules/core/.../AnalyticsModel.scala` (`@param sampledBetweenness`); no behaviour, validator, field or schema change |
| Validation | `sbt -batch core/scalafmt core/scalafmtCheck core/compile` EXIT 0 (as the repair order limited it). The full `sbt check` runs after R3 |
| Re-review | round 2 |

Agent report, verbatim:

---

STATUS: DONE
OWNER: domain-engineer
WORK ORDER: Repair R4 (Phase 6 review round 1, finding 8, LOW). Align the `BridgeRecord.sampledBetweenness` scaladoc in modules/core AnalyticsModel.scala with spark-engineer's corrected BridgesJob scaladoc (exact only when every node is a source and no BFS was truncated). Text only; run `sbt -batch core/scalafmtCheck core/compile` only.

Summary: the scaladoc no longer claims sampled betweenness is "never exact". It now says when the value is exact and when it is an estimate, matching the Spark doc. Text only, and the core format check and compile pass. sbt is free for spark-engineer.

Change, in /Users/ktran/Documents/GitHub/ScholarChain1/modules/core/src/main/scala/org/scholarchain/core/AnalyticsModel.scala, `@param sampledBetweenness` (lines 701-708). The old text was "It is an estimate with sampling error, never exact betweenness". The new text:
```
optional betweenness computed from sampled sources, not negative; present exactly when
`betweennessAlgorithm` is, which must record `seed` and `sampleSize`. It equals exact (total,
unnormalised) betweenness only when every node of the window is a source (`sampleSize` covers
all `n` nodes) and no BFS was truncated (`betweennessAlgorithm.converged = true`); otherwise
it is an estimate with sampling error, of order `1 / sqrt(sampleSize)` relative, which is not
reported per researcher. This contract does not check which case applies; the producer states
it next to the output
```
This matches modules/spark `CommunitiesJob.scala` lines 247-250 (read only). No behaviour, validator, field or schema-version change.

FILES CREATED: none

FILES MODIFIED: modules/core/src/main/scala/org/scholarchain/core/AnalyticsModel.scala (scaladoc only)

COMMANDS RUN:
- `grep` reads of AnalyticsModel.scala and CommunitiesJob.scala: exit 0
- `sbt -batch core/scalafmtCheck core/compile`: exit 1. scalafmtCheck reported that AnalyticsModel.scala needed reformatting after my edit (the format hook had not reflowed it), so compile did not run.
- `sbt -batch core/scalafmt core/scalafmtCheck core/compile`: exit 0 (1 file reformatted, then the check and compile succeeded)

TEST RESULTS: not run. The work order limits this repair to `core/scalafmtCheck core/compile`, and the change is documentation only, with no behaviour to test. spark-engineer runs the full `sbt check` after its repair.

VALIDATION RESULTS:
```
[info] scalafmt: Reformatted 1 Scala sources
[success] Total time: 1 s, completed Nov 11, 2026, 2:27:14 AM   (core/scalafmt)
[success] Total time: 0 s, completed Nov 11, 2026, 2:27:14 AM   (core/scalafmtCheck)
[success] Total time: 4 s, completed Nov 11, 2026, 2:27:18 AM   (core/compile)
EXIT=0
```

ASSUMPTIONS:
1. "`sampleSize` covers all `n` nodes" is the core-side wording of the Spark `k = n` condition. `BridgeRecord` has no per-window node count field, so the contract states the condition but cannot check it.

RISKS:
- No hook or permission block.
- No contract change, so no consumer is affected.
- The Stop hook's marker may now be older than this source edit until spark-engineer's full `sbt check` runs. That is the order the work order set.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none for this text change. The full `sbt check` is deferred to spark-engineer's run, as instructed.

NEXT GATE: spark-engineer's repair and full `sbt -batch check`, then the code-reviewer re-review (round 2) of finding 8.
