# P15-WO-52 code-reviewer: Neptune class revert after teardown (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE**.
- The revert is exact.
- Every fact checked holds against the source.
- No text that describes the current setting still says db.r6g.large.
- All three check steps log exit 0.

## Checks

1. **Revert.**
   - `course.tfvars` has one hunk (lines 64-68): a new comment and `neptune_instance_class = "db.t4g.medium"`.
   - Compared with the pre-WO-51 blob `82964f7`, the only difference is the 4 comment lines. The value line is identical to the original.
2. **Facts.**
   - Variable default: `envs/course/variables.tf:420-424` sets `db.t4g.medium`.
   - Module variable: `modules/neptune/main.tf:16` has no default. The new header at `:2` is accurate, which closes WO-51 finding 6.
   - EMR bounds, as stated in the README row: at most 3 nodes (`modules/workflow/main.tf:115-118`); the 9000 s cap (`:125-128`, `:418`); 8940 s worst case (`:424-427` with the course.tfvars values; `:417`; `course.tfvars:82`). This closes WO-51 finding 9.
   - The README's "Step timeouts" section exists (`:294`).
   - The $0.093/h price matches `verification/public-pricing-2026-11-20.md:11`.
   - The evidence directories exist, and `b4-diagnose/neptune-failure-steps.redacted.json:41-43` shows `OUT_OF_MEMORY_ERROR`.
3. **Stale text.** `git log -S "r6g"` and `-S "60 minutes worst case"` find the strings only in the three infra files and in `docs/agent-runs/**` history. Nothing stale is left.
4. **Check log.** `terraform-checks-wo52.log`:
   - fmt: `# exit: 0`;
   - validate: "Success!", `# exit: 0`;
   - offline suite: "PASS: 124 terraform test runs", `# exit: 0`.

## Findings (none blocking)

1. **LOW.** `course.tfvars:64-67` gives no source for "about 86k Researcher rows". The figure comes from `agent-reports/P15-WO-51-infra-engineer.md:16`; `b4-diagnose` shows `totalRecords 61752` processed before the OOM. "As AWS bulk-load guidance advises" names no page. Optional infra-engineer follow-up.
2. **LOW (cosmetic).** The comment re-wrap at `modules/neptune/main.tf:3` is uneven.
3. **INFO.** The r6g price ($0.3287/h) is still not checked independently. It is historical comment text.
4. **INFO.** The log time `01:04:00Z` looks rounded and falls inside the teardown window. The checks are offline, so this has no effect. The reviewer cannot re-run terraform.

## Guard blocks (reported, not worked around)

The reviewer used Read and `git show` after each block.
- "command not on the code-reviewer read-only allowlist" for `grep -n -A8 … variables.tf`.
- "command not on the code-reviewer read-only allowlist" for `git grep -n -e "86k" …`.
- "compound, substituting, redirecting, or escaping command for code-reviewer" for a `git show | grep` whose pattern held `"<= 3"`.
