# P17-WO-13 (documentation-engineer) and P17-WO-10c (deploy-engineer): wording after the final review

Rules: `P17-COMMON-rules.md`. Only these lines; line counts unchanged; no other edit (`reviews/P17-WO-12-code-reviewer.md`, findings F2 and F3).

- **P17-WO-13**: `README.md` line 203 and `docs/demo-script.md` line 64. README: "block 2 and the `rm -r` line with exit 0" instead of "both blocks as printed ... with exit 0" (both blocks still ran as printed; block 1 ended with 143 because the service was stopped by its own process ID); "Deviations: ..." with the curl configuration file that wrote the HTTP codes. Demo line 64: the service block has no exit 0 for the same reason.
- **P17-WO-10c**: `releases/release-manifest.json` line 108 (`notInTheList`): replace "was not checked" by the recorded reasons, with their sources: phase-14 run-status lines 29-30 (denied, nothing created), 52 (expired session), 53 and 87 (`8758b71`, `0f7a9e8`: read what they say), phase-15 run-status line 95 (`a41ad5c`). Read each line first; state only what it says. Valid JSON. Rewrite nothing else.

Report contract.
