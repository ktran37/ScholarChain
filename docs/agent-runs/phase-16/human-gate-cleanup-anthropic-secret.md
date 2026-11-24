# Phase 16 cleanup approval: remove the Anthropic key store (end of the D2b window)

approval: cleanup
environment: course
scope: anthropic-secret
destroy-count: 1
data-loss-acknowledged: yes

## What this approves

One run of `scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record docs/agent-runs/phase-16/human-gate-cleanup-anthropic-secret.md`, the same day as the deploy, after the held-out run.

- It destroys only `module.identity.aws_secretsmanager_secret.this["anthropic"]` (`scholarchain-course/anthropic`) and its stored key. With a recovery window of 0 days, the deletion is immediate and cannot be undone.
- The script refuses unless the state holds exactly that entry. Its saved destroy plan must name only that address, delete only, with `recovery_window_in_days = 0`. The state must be empty afterwards.
- Kept: the local Terraform state file, this run's logs under `target/cleanup/`, the `ScholarChainReadOnly` role (not in this state), and the held-out run's output.

## My checks

- [x] The destroy list is known from the deploy plan: 1 entry. Before `--execute` I run list mode (`scripts/cleanup.sh --env course --anthropic-secret`), and I stop unless it prints DESTROY count 1, recovery window 0 days, and "nothing changed".
- [x] I accept that the key store and its value are deleted with no recovery. I keep my own copy of the key outside the repository.
- [x] I run `--execute` with `AWS_PROFILE=scholarchain-tf`, after unsetting the exported keys, not as `ScholarChainReadOnly`.

Approved by: Kim Ngan Tran
Date:2026-11-22
