# P17-WO-02 infra-engineer (report contract, copied from the end of its final message; the tables are in `../verification/service-limits-evidence.md`)

```text
STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P17-WO-02, verified service limits and us-east-1 availability from public AWS documentation plus code-enforced limits and recorded provider limits (evidence only)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
 - Bash, read-only: cat, sed -n, grep, ls, find, wc, date, tail, jq (one saved tool result), git rev-parse HEAD, git status --short, git log, git stash list, git worktree list. Not every command's exit status was recorded individually.
 - Failed or partial: the first two cat commands for the work-order files (the first call exit 1; files not created yet); five greps ended "no matches found" because zsh globbed an unquoted --include (two were compound commands at the start; three were rerun quoted); one grep pattern held $(...) in double quotes, so the shell tried to run "and|or|in|eq|gte|lte" ("command not found", no effect) and the pattern was not the intended one.
 - aws-docs MCP: read_documentation, read_sections, search_table, search_documentation. Four calls returned an error or no row (secretsmanager.html, a KMS row search, two section-title misses); replaced by other pages where possible.
 - No terraform, sbt, Docker, script or AWS CLI command.
TEST RESULTS: not run (no file change; rule 4)
VALIDATION RESULTS: no Terraform change, so no fmt, validate, plan or scan; no plan means no cost estimate and no destroyed or replaced resources. git status --short for infra, scripts and modules: empty.
ASSUMPTIONS:
 1. Documentation defaults stand in for applied quotas.
 2. "Ran on AWS" statements rest on docs/experiments.md and Phase 14/15 records; raw AWS output was not re-checked.
 3. The vCPU and Step Functions history figures are my arithmetic from configuration.
 4. Elided paths (modules/x/.../File.scala) are under src/main/scala/org/scholarchain/<module package>.
RISKS:
 - Guard or permission blocks: none.
 - Order of work: I started before the work-order files existed and used prompt.md and the task message; on the coordinator's note I read both files and followed them. Before that, several Bash calls were compound (rule 6 asks for one plain command). Nothing was written.
 - Some long pages were read in part, so a limit not listed here may exist. Line numbers are at ad262f3; a few cite a block rather than the exact line.
 - Findings 1, 2, 3, 6, 7 and 8 are known limitations. ServiceLimits.scala and docs/storage.md section 11 state the CLASSIC S3 Vectors values without naming the mode.
MANUAL ACTION REQUIRED: only before a redeploy, the human reads the applied EC2 Standard vCPU and Fargate On-Demand vCPU quotas and the AZ IDs of us-east-1a and us-east-1b.
BLOCKED-ON OWNER: none for this work order. Optional later corrections: storage-engineer (ServiceLimits.scala scaladoc: index mode, ENHANCED values, 100 filter constraints); documentation-engineer (docs/storage.md section 11, FIFO now documented).
BLOCKED-ON EVIDENCE: applied account quotas; AZ name-to-ID mapping; S3 Vectors index mode of the former indexes; Neptune class availability per Region from a documentation page; CloudWatch alarm and dashboard count limits; current Anthropic and Voyage rate limits.
NEXT GATE: orchestrator saves this as verification/service-limits-evidence.md; documentation-engineer writes docs/service-limits.md; code-reviewer (P17-WO-08).
```
