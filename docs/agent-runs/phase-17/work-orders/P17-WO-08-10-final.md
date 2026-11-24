# P17-WO-08 code-reviewer, P17-WO-09 test-engineer, P17-WO-10 deploy-engineer

Common rules: `P17-COMMON-rules.md`.

- WO-08: final read-only repository review of the Phase 17 tree: evidence behind the claims, links, one-owner violations, secrets or account IDs, README commands, the README Phase 17 final gate point by point, and the carried follow-ups (Phase 15 and 16 gates): which, if any, block the release. Verdict APPROVE, APPROVE WITH CONDITIONS or REQUEST CHANGES.
- WO-09: final test run from a fresh clone of the Phase 17 documentation commit: `sbt clean check`, `scripts/check.sh`, the local bounded pipeline replay, exact pass and fail counts. No production edits.
- WO-10: release manifest under `releases/`: commit SHA, image digests, Terraform plan checksum, dataset snapshots, run IDs, prompt versions, model versions, test counts, artifact checksums; each value with its source file; "not recorded" where there is none.
