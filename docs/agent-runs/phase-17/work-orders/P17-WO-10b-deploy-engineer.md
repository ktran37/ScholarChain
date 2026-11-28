# P17-WO-10b deploy-engineer: release manifest, second pass

Files: `releases/release-manifest.json` and `releases/README.md` (edit only what changes). Rules: `P17-COMMON-rules.md` and `P17-WO-10-deploy-engineer.md`. No script, no AWS call. Your shell is limited: use Read and Write.

1. `tests.final`: from `docs/agent-runs/phase-17/verification/p17-wo-09/` at `b84f7ba` (files `08-test-totals.txt`, `03-`, `04-`, `05-`, `steps/summary.txt`, `06-original-sha256.txt`). Keep three parts apart: attempt 1 (exit 1, failed, the failing test, its limit, the sleep note as a likely and unproven cause), attempt 2 (exit 0, ten totals in log order, Total 4977, Passed 4975, Failed 0, Skipped 2), `scripts/check.sh` (exit 0, 13 steps, seconds). Name each source. Do not hide attempt 1.
2. Full registry digests and plan sha256 from `docs/agent-runs/phase-17/verification/deployment-digests.tsv` (14 recorded applies). Replace every abbreviated digest it covers, and every "not recorded" it closes; keep the rest. State that the file was saved by the orchestrator from the local deployment records.
3. `constitution`: unchanged (amendment B PROPOSED, not applied).
4. Valid JSON. No account ID, secret, home path. List every remaining "not recorded" and abbreviated value in the report.
5. The orchestrator recomputes all file checksums after you.

End with the report contract.
