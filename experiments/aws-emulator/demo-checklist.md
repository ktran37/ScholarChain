# Demo checklist: AWS Emulator rehearsal video (BONUS-EMU-WO-01 item 10)

This is the shot list for the human's recording. Every command is run by the human (rail R7). Before you record:

- The live course stack is not running.
- The image is built (README.md step 3).
- Terminal fonts are large enough to read.

Never show the contents of the `~/.aws/emulator/9297/` files on screen. Never `cat` the credentials file.

| # | Shot | Command (terminal) | What the viewer should see |
|---|---|---|---|
| 1 | Title | none | "ScholarChain: AWS Emulator rehearsal, $0, no AWS account calls". Say what is NOT claimed: no AWS performance or cost numbers |
| 2 | Pinned version | `docker run --rm -e EMULATOR_TELEMETRY=off aws-emulator-scholarchain:1.0.523 --telemetry off -v` (T1) | the Version, Release date and Commit lines |
| 3 | Emulator start | `docker run --rm --name aws-emulator --memory=2g --memory-swap=2g -p 127.0.0.1:9297:9297 -e HOME="$HOME" -e EMULATOR_TELEMETRY=off -v "$HOME/.aws/emulator:$HOME/.aws/emulator" aws-emulator-scholarchain:1.0.523 -p 9297 --telemetry off --idle-timeout 3600` (T1) | the startup line (`emulator server information`) and the telemetry notice saying telemetry is off |
| 4 | Health | `curl --cacert ~/.aws/emulator/9297/ca.pem https://127.0.0.1:9297/__admin/health` (T2) | `ok` |
| 5 | Shell exports | the exports and the `unset` line from README.md step 6 (T2) | the export lines (paths only) |
| 6 | Preflight refusal | `env -u AWS_ENDPOINT_URL experiments/aws-emulator/bin/preflight.sh; echo "exit $?"` (T2) | `PREFLIGHT REFUSED [P02]`, `Nothing was run.`, `exit 3` |
| 7 | Preflight pass | `experiments/aws-emulator/bin/preflight.sh` (T2) | `PREFLIGHT PASSED: endpoint https://127.0.0.1:9297, account 000000000000, ...` |
| 8 | Session ID | `export EMU_RUN_UTC="$(date -u +%Y%m%dT%H%M%SZ)"` (T2) | none |
| 9 | Stage 1 apply | `experiments/aws-emulator/bin/stage1-apply.sh` (T2) | the step lines (plan exit, apply exit, ERROR summaries with 501 where they occur) and the final status counts |
| 10 | Stage 1 inventory | `column -t -s $'\t' experiments/aws-emulator/results/$EMU_RUN_UTC/stage1/inventory.tsv \| cut -c1-200 \| less -S` (T2) | CREATED, FAILED (HTTP status and error code) and NOT ATTEMPTED rows. Point at one 501 |
| 11 | IAM probe | `experiments/aws-emulator/bin/stage1-iam-probe.sh` (T2) | call A (PutObject to `semantic-context/`) and its outcome next to "on AWS: 403 AccessDenied (run-status.md:74)" |
| 12 | Queue inputs | the `Q`, `D`, `QA`, `DA` lines and the `SUB`, `WRK` line from README.md section 2 (T2 and T3) | none |
| 13 | C: collector | `bin/c-depth-collector.sh ... --stop-when-drained` (T3, README.md section 2) | depth lines every 2 s |
| 14 | C: backlog | `bin/c-enqueue.sh ... --count 200 --as-role "$SUB"` (T2) | `identity: assumed ...submitter`, then `enqueue done: 200 sent, 0 failed, 20 batches`; T3 shows the backlog rise |
| 15 | C: drain | `bin/c-standin-consumer.sh ... --rate 5 --as-role "$WRK" --visibility-timeout-seconds 10` (T2) | the STAND-IN label and `batch 10`; T3 shows the backlog fall to 0 and `queue drained`. Say: the emulator does not evaluate the queue policy like AWS |
| 16 | F: poison | `bin/f-poison.sh ... --send-as-role "$SUB" --as-role "$WRK"` (T2, README.md section 2) | the `identities:` line (send: submitter, receive-delete: worker, both policyNamed true; attributes and move task: emulator caller), then receive 1, 2, 3 with ApproximateReceiveCount, "in the DLQ", the move task status and "back" (a failure is shown as `FAILED at <step>` and kept) |
| 17 | Tables | `bin/analyse.sh experiments/aws-emulator/results/$EMU_RUN_UTC` then open `summary.md` (T2) | the Stage 1 table, the IAM row with its real-AWS citation, the C drain table, the F table |
| 18 | Comparison | `summary.md` sections side by side with the "Expected on AWS" cells | emulator vs AWS, each AWS cell cited (Phase 14 run-status, or "pending Phase 15") |
| 19 | Redaction check | `bin/redact-check.sh experiments/aws-emulator/results/$EMU_RUN_UTC` (T2) | `redact-check: no finding` |
| 20 | Stop | Ctrl+C in T1 | the clean stop. Say that all emulated resources are gone |

After recording:

- Do not edit any file under `results/<UTC>/` (raw results are immutable).
- Commit by path, separate from every Phase 14 and Phase 15 commit, after `code-reviewer` has reviewed Part 1 and you have confirmed the prefix `bonus-emulator experiment-engineer: ...`.
- `target/aws-emulator/` (state, plans, scratch) is gitignored and is never committed.
