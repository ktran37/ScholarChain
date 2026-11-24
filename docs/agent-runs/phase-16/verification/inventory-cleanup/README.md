# Phase 16 inventory around cleanup (2026-11-24, D2b window)

The only AWS resource of Phase 16 was one Secrets Manager entry, `scholarchain-course/anthropic`, in us-east-1. The human put the Anthropic key in it for the single held-out run and removed it the same day. It existed from about 13:08Z (`target/deployments/course-20261124T130831Z/`) to 13:13Z (`target/cleanup/course-20261124T131313Z/`). The human ran every command.

## Evidence

| File | Source | Result |
|---|---|---|
| `state-before-list-mode-131205Z.txt` | Terraform state list in the list-mode run, 13:12:05Z | 1 resource: `module.identity.aws_secretsmanager_secret.this["anthropic"]` |
| `state-before-execute-131313Z.txt` | Terraform state list before the removal, 13:13:13Z | the same 1 resource |
| `state-after-execute-131313Z.txt` | Terraform state list after the removal | empty (0 bytes): 0 resources |
| `tagged-secrets-after.json` | resource tagging API, read-only, limited to Secrets Manager | `[]` |
| `secret-names-after.json` | Secrets Manager list, read-only, names only | `[]` |

## Retained resources

- The hand-made `ScholarChainReadOnly` role (as in Phase 15): free, kept for read-only inspection, not in this Terraform state.
- Stale tag entries of Phase 15 (terminated EMR clusters, inactive ECS task definitions) are explained in `docs/agent-runs/phase-15/verification/inventory-after-cleanup/README.md` and were not listed again here.
- The human deleted the local key file after the run.

## Gap

No account-wide inventory was run **before** the cleanup, and it cannot be made afterwards. The two Terraform state lists and the list-mode run stand in for it. The after checks cover Secrets Manager only, not every service.
