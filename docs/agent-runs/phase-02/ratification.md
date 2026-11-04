# Phase 02 ratification

Commit: e745c6b877a503d5b0916131dc49fe591aed79e5
Decided by: Kim Ngan Tran
Date: 3 November 2026

I ratify:
- The CLAUDE.md and docs/agents.md drafts: module graph with storageApi; project/Versions.scala owned by dependency-updater for version values; modules/storage-api/** owned by storage-engineer.
- The hook and role-file drafts in .claude/hooks/guard-dangerous.sh and .claude/agents/*, including the 3A block on project/dependency-ledger* for every agent, including under the human override.
- The README ownership matrix rows, as committed in this commit.
- The Terraform guard fix in .claude/hooks/guard-dangerous.sh line 66, blocking quoted and echoed terraform apply/destroy mentions, as committed in be9a2de.
- The guard hardening in .claude/hooks/guard-dangerous.sh and docs/agents.md, as committed in 38e2773: quoted Terraform subcommands, case-insensitive protection of constitutional, ledger, and evidence paths, the documentation-engineer docs/ exclusion, and the docs/agents.md ownership and known-gaps updates. Decision on docs/incidents/**: removed from documentation-engineer and owned by incident-responder.
- The docs/agents.md known-gaps update, as committed in fde02ad: the residual guard gaps (quote and escape bypass outside the Terraform rules, shell expansion in Terraform, path-form normalization, unfenced factory-engineer, and the text matcher limit) are recorded as known gaps and accepted as residual risk under Option A. guard-dangerous.sh is unchanged.


Decisions:
- Bash write gap: recorded as a known gap (1A), not fixed.
- Mirror literals: stay with build-engineer (2A).
- Unowned ledger: no agent may write project/dependency-ledger* (3A).

Restart Claude Code after this commit.
