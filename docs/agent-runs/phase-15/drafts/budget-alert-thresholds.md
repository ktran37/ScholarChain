# Budget alert thresholds for `course.local.tfvars` (proposal; the human edits the file)

`infra/terraform/envs/course/course.local.tfvars` is gitignored (it holds the alert e-mail address, personal data). The orchestrator does not read or write it. The committed `course.tfvars` sets `budget_alert_thresholds_usd = [10, 15, 20]`; a line in the local file overrides it, because `plan.sh --var-file` loads the local file after `course.tfvars`.

From `drafts/budget-plan.md` section 5, stop rule 3, with S = $2.01 (spend re-read 2026-11-21, unchanged) and R = 25 - S - 0.50 = $22.49:

| Threshold | Formula | Value | Rounded |
|---|---|---|---|
| 1 | S + 0.5 x R | 13.255 | 13 |
| 2 | S + 0.75 x R | 18.88 | 19 |
| 3 | S + 0.9 x R | 22.25 | 22 |

Line to add (or change) in `course.local.tfvars`, next to the existing e-mail line:

```hcl
budget_alert_thresholds_usd = [13, 19, 22]
```

`budget_limit_usd` stays at its default 25. The thresholds are ACTUAL month-to-date spend from 1 November, so the monthly budgets count Phases 12-14 too. AWS Budgets see AWS only; Anthropic and Voyage are tracked from the call logs and consoles.

When: before the FULL plan (the bootstrap plan creates only the ECR repositories and does not read the budgets). The full plan is then made with `--var-file infra/terraform/envs/course/course.local.tfvars`, and the plan log records that file name.
