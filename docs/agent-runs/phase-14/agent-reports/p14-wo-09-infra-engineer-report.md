# P14-WO-09 infra-engineer report (final message, saved by the orchestrator; condensed excerpt, the full text is in the session transcript)

STATUS: DONE. OWNER: infra-engineer.

ROOT CAUSE (proven on Terraform v1.16.5, scratch copy of the state, no AWS call): the `state rm` never ran. In `preview_destroy` the check `terraform state list -state=<copy> 2>/dev/null | grep -qxF "$a"` runs under `set -o pipefail`; `grep -q` exits at its first match and Terraform dies of SIGPIPE on its next write (measured `terraform=141 grep=0`, 4 of 4 tries per address), so the `if` was false for both addresses, the copy kept them, and `plan -destroy` hit `prevent_destroy`. The `-state` deprecation warning comes from `plan` and does not affect `state rm`; `state rm -state=<copy>` works (both removed, 258 → 256). `-backup=-` is not honoured on 1.16.5 (a timestamped backup is still written); `-backup=<path>` is. The execute path (`state rm` on the real state) had the same pipe bug and would have failed safely at the real destroy plan.

FIX (`scripts/cleanup.sh`): `state_addresses` (state list to a file, no pipe, fatal on a list failure); `remove_keep_addresses` (list before, one `state rm` of the present role addresses with an explicit `-backup=<path>` on the copy, exit-code check, list after, die if either address remains or anything else changed, every failure says whether anything changed); used by the preview and by execute step 5; the final "remaining state" check is now fatal on a list failure; header comments updated.

FILES MODIFIED: `scripts/cleanup.sh`, `scripts/test/fakes/terraform` (models the SIGPIPE and a no-op `state rm`), `scripts/test/test-cleanup.sh`.

TEST RESULTS: fail-before (new test and fake against the unchanged script) reproduces the live failure ("Error: Instance cannot be destroyed … prevent_destroy set (fake)", `::fail:: terraform plan -destroy failed`); after: `test-cleanup.sh` "PASS: 47 checks"; `scripts/test/run-all.sh` "script test files failed: 0"; `bash -n` and `shellcheck -x` clean. A real-Terraform replay of the fixed sequence on a fresh scratch copy: list 0, rm 0, after = before minus the two, 0 role addresses left.

RISKS: a guard block on a scratchpad Write (outside territory) reported verbatim, not worked around; some scratch and `target/` files written by Bash (recorded gap 1A). Real state hash unchanged (`52b29f58…6dc8`). No AWS call, no `--execute`.

MANUAL ACTION REQUIRED: code-reviewer; the human reruns list mode (expect an "::ok:: the state copy no longer holds the 2 read-only role address(es)" line and no `prevent_destroy` error); optionally delete the stale `target/cleanup/course-20261119T133622Z/preview.tfstate`.
