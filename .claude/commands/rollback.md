---
description: Route an approved ScholarChain rollback to deploy-engineer (default) or incident-responder (only when an incident is open); limits autonomous actions
argument-hint: <environment> <approval-record-path> <rollback-target-sha> [incident-record-path]
---

Routing (ratified Phase 1 Open item 9; see `docs/agents.md`):

1. Default route: `deploy-engineer` (planned release rollback).
2. Route to `incident-responder` only when an incident is open. An incident is open only when the work order names an incident record under `docs/incidents/**` whose status is OPEN. The orchestrator does not infer an incident from the request text. If no open incident record is named, use the default route.
3. The orchestrator must not run rollback commands itself, on either route.

Arguments: $ARGUMENTS

Gates (required on both routes):

1. Approval record: a human-written approval record path is passed in the arguments. It must cover rollback for this environment and name the target SHA. The orchestrator does not write or assemble it. If the human approves only in chat, stop and ask the human to write the record. Without the record, the agent returns `BLOCKED-ON EVIDENCE`.
2. Target: the rollback target is a previously deployed immutable Git SHA tag, named in the work order and in the approval record.
3. Scope: the agent may run `scripts/rollback.sh <env>` and `scripts/smoke-test.sh <env>` and read-only inspection only.

Autonomous actions are limited to application rollback to a known-good image tag. The agent must stop and escalate to the human for: data deletion or repair, schema changes, security exposure, infrastructure destruction, and any action outside the script. Rollback does not run `terraform destroy`.

After the run: require smoke-test results and a record under `releases/**` (deploy route) or `docs/incidents/**` (incident route). Route root-cause analysis to `/incident`.
