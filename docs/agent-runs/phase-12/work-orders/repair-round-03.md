# Phase 12 repair round 3 (P12-WO-05 round 3)

Source: `../reviews/round-03-p12-wo-04-code-reviewer.md` (REQUEST_CHANGES; 0 MAJOR, 4 MINOR, 6 NIT). Routed by the orchestrator on 2026-11-17. R3-10 is the orchestrator's (cosmetic: a duplicated label in an orchestrator log; the log stays as recorded).

Orchestrator choices where the reviewer offered alternatives (recorded for the human, who can reverse them at the gate):
- R3-02: keep item 23 literally (1->2 only at the backlog threshold), because Experiment C must show the scaling it claims.
- R3-04: add the server-side bound rather than ask the human to accept a client-side-only bound, because a runaway batch task (Anthropic or Voyage calls) threatens the $25 cap, and the pipeline already has server-side bounds.

## P12-REPAIR-03 (infra-engineer)

Same limits as the earlier rounds: write only `infra/terraform/**` and `scripts/**`; no AWS call; no apply, destroy, import or `--execute` against AWS; no sbt; no credential export; no account ID, e-mail or secret value in any file.

| Finding | Required |
|---|---|
| P12-R3-01 MINOR | `plan.sh`, `deploy.sh` and `rollback.sh` refuse when an ignored Terraform override or auto-loaded variable file exists under `infra/terraform` (`*override.tf`, `*override.tf.json`, `*.auto.tfvars`, `*.auto.tfvars.json`); tests both ways; correct the README claim |
| P12-R3-02 MINOR | Worker start policy: 0->1 only; 1->2 only at the backlog threshold (item 23). Cite the AWS docs (`mcp__aws-docs`) for cooldown and step-scaling behaviour you rely on; correct the two claims; add a test that one visible message with a starting worker does not reach 2 |
| P12-R3-03 MINOR | `rollback.sh` accepts `--var-file *.local.tfvars` exactly as `plan.sh`; test with a local tfvars file carrying budget e-mails (use an `example.com`-free placeholder that the e-mail hygiene grep does not match, or a fixture created at test time in a temp directory) |
| P12-R3-04 MINOR | Server-side bound for one-off batch tasks: run them through a Terraform-defined Step Functions state (`ecs:runTask.sync`) with `TimeoutSeconds`, or another server-side mechanism you justify with AWS docs; the batch approval record binds the command (for example `command-sha256:`) and the task-definition family; the deployment role's action list changes accordingly (each action still used by a script line, identity test updated); state the cost effect |
| P12-R3-05 NIT | Stale README and comment text |
| P12-R3-06 NIT | Narrow the deployer's `ecs:StopTask` if a condition key allows it (cite the service authorization reference); otherwise document the residual. If R3-04 moves the stop to Step Functions, drop StopTask from the deployer |
| P12-R3-07 NIT | Tests: time-bound path and INT/TERM in the batch runner (or its replacement); `--deployer-profile` with `--push-image`; single-change mutation for the SourceArn assertion; review-only refusal shown failing on its own |
| P12-R3-08 NIT | README step for staging the pipeline inputs with the human's own credentials; note the 14-day `bounded-run/` expiry |
| P12-R3-09 NIT | `deploy.sh` and `rollback.sh` refuse `ScholarChainReadOnly` and the deployment role as the Terraform identity, before any push; test |

Gate: rerun and paste fmt -check, validate, bash -n and shellcheck on every script, trivy `--exit-code 1`, `scripts/test/run-all.sh`, labelled hygiene counts, and the mock-plan counts. Report each finding fixed or justified with file:line, the deployment role's final action list, and any new resource with its cost.
