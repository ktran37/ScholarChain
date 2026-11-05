# Phase 03 ratification: amendment A (version ledger split, option 3)

Decided by: Kim Ngan Tran
Date: 4 November 2026

I ratify the change shown by `git diff -- docs/agents.md docs/agent-runs/README.md`,
which I reviewed, together with these two staged files. I computed both sha256
values myself with `shasum -a 256`:

- docs/agent-runs/phase-03/amendment-A-role-patch.patch
  sha256 f587f8271cea8632f3a44f221269ce0ed4b1cce45f1d892f9faad77436c68bbe
- docs/agent-runs/phase-03/amendment-A-readme-rows.md
  sha256 3fbd407faa2c6640e65fcf542cd4d208fee1089d2c5163693a21f172d6039890

I accept knowingly:
- No guard change is needed. This differs from my Phase 02 gate wording.
- The Known-gaps "Version ledger split: fence limits" bullet moves from
  "not accepted" to accepted.
- Removing a version constant is a human-only action.
- The approval requirement, exact x.y.z, "library coordinates only",
  "Versions.* only" and "never removes a constant" are enforced by role prose
  only until VersionLedgerSpec is extended by build-engineer.
- The approval record is protected from agent Write/Edit by the guard only;
  Bash writes, `docs//` paths, a `.txt` name and the human override are not.
- A version that is not an exact x.y.z (4-part, -RC, -M) cannot be added by
  dependency-updater and needs my decision.
- The F1, F2, F2b and F9 label hunk records my Phase 02 acceptance.

Sequence: factory-engineer verifies both hashes against this statement, applies
the patch and flips every PROPOSED, draft or "today" label; the README rows go
in the same commit; code-reviewer re-reviews the final text and compares the
applied rows to the staged file; one commit, files staged by path, datasets/
excluded; I record commit.txt; then restart.
