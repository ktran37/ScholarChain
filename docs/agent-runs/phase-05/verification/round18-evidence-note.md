# Evidence note: round 18 orchestrator sbt check

Written by the orchestrator, 2026-11-07. This note does not modify the original log.

Log under review: [round18-orchestrator-sbt-check.txt](round18-orchestrator-sbt-check.txt)

## Header discrepancy (recorded, not corrected in the log)

The log's first line reads `# round 17 ORCH-RAN sbt check`. The file name, the run order in [run-status.md](../run-status.md) and the phase's sequence of checks all identify this run as round 18. The log's own timestamp is 2026-11-07T06:07:35Z start, 2026-11-07T06:12:39Z end. Its header text is wrong, so do not cite it as "round 17". The original file is preserved byte for byte.

## What the log shows (checked directly by the orchestrator)

| Item | Value in log | Expected | Result |
|---|---|---|---|
| `SBT_EXIT_STATUS` | `0` (line 1209) | 0 | match |
| tree-before fingerprint | `e9dbdd3d4dc0e33026328090d8be5c537e524ffe50f3abdda9e49dcb9803d5bd` | e9dbdd3d... | match |
| tree-after fingerprint | `e9dbdd3d4dc0e33026328090d8be5c537e524ffe50f3abdda9e49dcb9803d5bd` | same as before | match |
| core total | `Total 632, Failed 0, Errors 0, Passed 632` | 632 | match |
| entityResolution total | `Total 537, Failed 0, Errors 0, Passed 537` | 537 | match |
| hadoop total | `Total 288, Failed 0, Errors 0, Passed 288` | 288 | match |
| adversarial total | `Total 880, Failed 0, Errors 0, Passed 880` | 880 | match |
| build total | `Total 83, Failed 0, Errors 0, Passed 83` | 83 | match |

The log also contains one `Recorded passing gate` line from the Stop-hook marker writer (`verify-tests-ran.sh --record`), which is the normal operation of the hook.

## Fingerprint method (recomputed)

The orchestrator recomputed the fingerprint on 2026-11-07 with the method named in the log header (sha256 of the sorted per-file sha256 list over `modules tests build.sbt project datasets docs/entity-resolution.md`, excluding `target`, `.bsp` and `.cache`). Result: `e9dbdd3d4dc0e33026328090d8be5c537e524ffe50f3abdda9e49dcb9803d5bd`. That equals the round 18 tree-before and tree-after values, so the source tree had not changed since that run at the time of this check. HEAD is `d8d3bffba58d7507df7c39962daa1e9ea073cf2e`.

## What this evidence covers and does not cover

- Covers: the tree whose fingerprint is `e9dbdd3d...`, which is the tree as it was at round 18 and as it was when this note was written.
- Does not cover: any later edit. The labeling-wording restoration (P5-WO-28, documentation-only, in `modules/entity-resolution/README.md`) changes the tree fingerprint and will need a new orchestrator `sbt check` only if it touches Scala or build files; it does not, so the orchestrator will record a fingerprint for it instead of a new check if the README is the only change. Record this distinction in the next evidence file.
- Does not cover: the independent review verdict. Round 18 is an `sbt check` result, not a review.
