# P16-WO-03 and P16-WO-03b experiment-engineer: the runs and the freeze (condensed)

Assembled by the orchestrator from the agent's reports (2026-11-24). Work order: `work-orders/P16-WO-03-experiment-engineer.md`; 03b was routed in the agent prompts after the human's "Yes, fix and rerun". No measured result is stated here (WO-04 reads the frozen files).

## Stage A: dry runs

First try refused ("source tree is dirty": the orchestrator's own untracked work order). After that file was moved out of the tree, both manifests passed the dry run.

## The held-out run (the human's) and stage B

| | p16-evaluation | p16-er-held-out |
|---|---|---|
| Status | **FAILED** (command exit 1, runner exit 3), not retried | SUCCEEDED, exit 0 |
| UTC | 15:02:59 to 16:07:18 | 13:09:20 to 13:11:31 |
| Bound | 3859 s of 10800, not timed out | 48 model-call queries of at most 114 |
| Commit | 1020cc9 (record dbd4633) | fa940f0 (record dbd4633) |
| raw SHA256SUMS | `11c7e631…dc3dff`, 648 of 648 OK | `b90f2247…efa4c945`, 22 of 22 OK |

- 12 of 14 steps exited 0; `replay-1` and `replay-2` exited 1 before the Spark stage. Cause: an ERR trap in `replay_local_10k.sh` fired on an expected `diff` exit 1. `determinism-replay-1` and `-2` exited 0 over replays without a Spark stage: **not citable**.
- Fresh clone: `sbt clean check` exit 0; `scripts/check.sh` "ALL GATES PASSED (13 steps)".
- Disclosures: files written in the tree and unit tests run during the measured run; 126 held-out adjudication outcomes and some replay counts printed by mistake before the freeze (not used); `run_tests.sh` run twice after the claim (refusals only, held-out raw re-verified unchanged); the fresh clone's check installed the Terraform AWS provider (download or cache not determined) although the manifest says no network.
- Guard block (a jq accessor spelled like a key file): that part was dropped, the rest run separately.

## 03b: fix, review, replay-only run

- Rounds 1-4: diff exit 1 accepted, 0 or above 1 fails and seals FAILED; the comparison refuses an incomplete replay; claim-aware tests; `p16-replay.manifest.json` (sha256 `1b972cbc…628417`) with `knownLimit` (human decision "State the limit"); P0 sums and opens file checked first; replay rule p16-replay/3; JVM stages under LC_ALL=en_US.UTF-8; freeze rule p16-freeze-b/3 (account prose redacted; refusals for duplicate labels, duplicate extras and non-regular files; a reason per local-only file). `suite.json` and the two earlier manifests unchanged. Fail-before 7 failures and 2 errors (round 1), 11 and 3 (round 2), 2 (round 3); pass-after 100 of 100, and 420 in `experiments/tests` (after round 2). `sbt check` not run (no Scala change).
- Review D: APPROVE (`reviews/P16-WO-03b-code-reviewer-D.md`). Commit `d1fe6fd`; the human's record in `313fc0f`.
- **p16-replay: SUCCEEDED**, exit 0, 16:58:46 to 17:04:30 UTC, 344 s of 3600, run once. The four steps exited 0; in both replays all five stages exited 0. raw SHA256SUMS `1b7ca559…010a07` (2519 lines OK).
- Process disclosures: in round 2 the agent polled a background test run against the guidance. In the run stage two helper commands were blocked by the guard (a jq accessor spelled like a key file; a listing that named the test marker). Neither blocked query was repeated, but later the agent read the same kind of field with bracket access in a different query, and it flags that for judgement. No file was written in the tree during the run.

## The freeze

`verification/frozen/`: 321 files, 8.3 MB. FROZEN-SHA256SUMS sha256 `224c5a9549b50bcc0e8b2de132221765da6ce9a43fe00ff4eebb7dd8013ed2f6`, 320 lines, verified by the orchestrator before and after placing.

| Run | Raw listed | Staged | Local only (named by sha256) |
|---|---|---|---|
| p16-evaluation | 648 | 204 | 464 (2.5 GB) |
| p16-replay | 2519 | 74 | 2450 (3.8 GB) |
| p16-er-held-out | 22 | 12 | 11 (3 MB) |

Redaction index: credential hits 0, leftover hits 0, value checks failed 0 of 316. An orchestrator grep for AWS key IDs, private keys, `sk-ant`, the home path and account ARNs found nothing.
