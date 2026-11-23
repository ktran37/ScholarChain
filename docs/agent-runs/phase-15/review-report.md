# Phase 15 review report (assembled by the orchestrator)

code-reviewer reviewed every Phase 15 code, infrastructure, experiment and documentation change. The reviewer is read-only and has no write tools. The orchestrator saved each verdict as a condensed excerpt under [`reviews/`](reviews/). No agent approved its own work.

Every verdict ended as APPROVE, or as APPROVE WITH CONDITIONS with each condition closed by a repair work order, by evidence the orchestrator pasted, or by an explicit human decision. Two rounds began as REQUEST CHANGES and were repaired before the commit.

| Review file | Work orders | Final verdict |
|---|---|---|
| `P15-WO-01-code-reviewer.md`, `P15-WO-01b-code-reviewer.md` | Hadoop export, plus repairs 01a and 01b | APPROVE (after APPROVE WITH CONDITIONS) |
| `P15-WO-03-code-reviewer.md` | Dataset prefixes | APPROVE WITH CONDITIONS |
| `P15-WO-04-code-reviewer.md` | Loader lease and Voyage batching, plus 04a | APPROVE WITH CONDITIONS |
| `P15-WO-05-code-reviewer.md` | Shared evidence lookup and batch embedder, plus 05a | APPROVE WITH CONDITIONS |
| `P15-WO-06-code-reviewer.md` | Infrastructure build pass, plus 06b | APPROVE WITH CONDITIONS |
| `P15-WO-EV-code-reviewer.md` | Shared evidence-lookup design | APPROVE WITH CONDITIONS |
| `P15-WO-07-16-code-reviewer.md`, `P15-WO-07c-16b-code-reviewer.md`, `P15-WO-07d-code-reviewer.md` | Experiment package and run-day scripts | **REQUEST CHANGES**, repaired by 07b, 07c, 07d, 16a and 16b; final APPROVE |
| `P15-WO-12-08-code-reviewer.md` | Run-ID goldens (WO-12); `/build/` gitignore (WO-08) | APPROVE |
| `P15-WO-13-14-code-reviewer.md` | Evidence-lookup write rule and writer | APPROVE WITH CONDITIONS |
| `P15-WO-15-17-18-final-code-reviewer.md` | Capped vector load, Spark cloud configuration, vector-cap wiring | **REQUEST CHANGES**, repaired in the same file's later rounds; accepted |
| `P15-WO-19-code-reviewer.md` | Pipeline state machine (live-day repair) | APPROVE WITH CONDITIONS |
| `P15-WO-21a-22-code-reviewer.md` | Per-task embedding model; A attempt-2 manifests | APPROVE WITH CONDITIONS |
| `P15-WO-24-25-code-reviewer.md` | Spark 3.5.9 on EMR; A attempt-3 manifests | APPROVE WITH CONDITIONS |
| `P15-WO-26-27-code-reviewer.md` | Spark `copyFile` FileSystem fix (WO-26); C and F send, ledger, redaction check, A-r4 and C-r2 manifests (WO-27) | APPROVE WITH CONDITIONS |
| `P15-WO-32-33-code-reviewer.md` | C collector and sender fixes | APPROVE WITH CONDITIONS |
| `P15-WO-37-code-reviewer.md` | D and E preparation | APPROVE WITH CONDITIONS |
| `P15-WO-38-39-40-code-reviewer.md`, `P15-WO-40b-code-reviewer.md` | B at ~50k: Hadoop candidate cap, bounds and task sizes, B manifests | APPROVE WITH CONDITIONS |
| `P15-WO-42-40c-code-reviewer.md` | Managed EMR capacity; B attempt-7 manifests | APPROVE WITH CONDITIONS |
| `P15-WO-43-code-reviewer.md` | ER overflow fix (`NegativeArraySizeException` at B's input size; led to the B restart) | APPROVE WITH CONDITIONS |
| `P15-WO-44-code-reviewer.md` | B attempt-8 manifests | APPROVE WITH CONDITIONS |
| `P15-WO-45-code-reviewer.md`, `P15-WO-46-code-reviewer.md`, `P15-WO-47-code-reviewer.md` | B4 resume manifests r1, r2 and r3 | APPROVE WITH CONDITIONS (commit order) |
| `P15-WO-48-code-reviewer.md` | storage-loader/13: Neptune failure detail kept | APPROVE WITH CONDITIONS |
| `P15-WO-49-code-reviewer.md` | Loader events through the GatedLog | APPROVE WITH CONDITIONS |
| `P15-WO-50-code-reviewer.md` | storage-loader/14: parallelism LOW | APPROVE WITH CONDITIONS |
| `P15-WO-51-code-reviewer.md` | Neptune writer `db.r6g.large` for the B4 reload | APPROVE WITH CONDITIONS |
| `P15-WO-52-code-reviewer.md` | Neptune class back to `db.t4g.medium` after teardown | APPROVE |
| `P15-WO-53-code-reviewer.md` | Unreadable inputs, ledger copy layouts, citation test | APPROVE WITH CONDITIONS |
| `P15-WO-54-code-reviewer.md` | `emit` hardening; ledger and failure-path tests | APPROVE WITH CONDITIONS |
| `P15-WO-55-code-reviewer.md` | Derived tables and plots, UTC, masking, `derive_all` | APPROVE (re-check after one round of conditions) |
| `P15-WO-56-code-reviewer.md` | Phase 15 results report | APPROVE WITH CONDITIONS (commit set; closed) |
| `P15-WO-57-code-reviewer.md` | EMR pending work in the derived set (experiment-derive/3) | APPROVE WITH CONDITIONS (condition 1: state "CloudWatch Maximum per 60 s"; routed to P15-WO-58) |
| `P15-WO-58-code-reviewer.md` | `docs/experiments.md` for EMR pending work | APPROVE WITH CONDITIONS, then **APPROVE** on re-check (commit set condition) |
| `P15-WO-59-code-reviewer.md` (post-gate) | EMR CPU from the post-run collection (experiment-derive/4) | APPROVE WITH CONDITIONS; 9 findings repaired in round 1; re-check APPROVE WITH CONDITIONS (commit-time C1 to C3) |
| `P15-WO-60-code-reviewer.md` (post-gate) | `docs/experiments.md` for EMR CPU | APPROVE WITH CONDITIONS; 5 findings repaired in round 1; re-check APPROVE WITH CONDITIONS (commit set) |

## How conditions were closed

- **Evidence conditions** (hashes, logs, replays): the orchestrator pasted the evidence into the review file or a test log, for example:
  - `verification/test-logs/wo53-orchestrator-evidence.log`;
  - `wo54-orchestrator-evidence.log`;
  - `terraform-checks-wo51.log`;
  - `derive-all-replay-wo56.log`.
- **Code conditions:** a repair work order to the owning agent, then a re-review.
- **Process conditions:** recorded in `run-status.md` and kept by staging commits by path. Examples are the commit order for B4's resume manifests, whose tests were held out of the tree and restored after B's loader ended, and the WO-51 C3 deploy-record contents.
- **Optional LOW findings that are still open** are listed as follow-ups in the gate record draft.

## Guard blocks

Each review file quotes, verbatim, every command that the guard blocked for the reviewer, and records how the reviewer proceeded. In each case the reviewer used the Read tool or a plain allowlisted command, and never reworded the blocked command to get around the block.
