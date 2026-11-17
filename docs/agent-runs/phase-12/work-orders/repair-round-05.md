# Phase 12 repair round 5 (P12-WO-05 round 5)

Source: `../reviews/round-05-p12-wo-04-code-reviewer.md` (APPROVE, conditional; 1 MINOR routed to the human, 5 NIT). Human decision on P12-R5-01, asked in chat on 2026-11-17, selected answer verbatim: "Fix it, one more round (Recommended)": route P12-R5-01 and NITs R5-02 to -06 to infra-engineer in one pass. Routed by the orchestrator on 2026-11-17.

## P12-REPAIR-05 (infra-engineer)

Same limits as the earlier rounds: write only `infra/terraform/**` and `scripts/**`; no AWS call; no apply, destroy, import or `--execute` against AWS (mock-provider `terraform test` applies are fine); no sbt; no credential export; no account ID, e-mail or secret value in any file.

| Finding | Required |
|---|---|
| P12-R5-01 MINOR | Before the rollback plan, `rollback.sh` plans HEAD at the currently deployed `image_tag` (read from state or outputs) and refuses unless that plan is empty (no unapplied drift between HEAD and what is deployed); only then plans the target tag through the existing by-address filter. Correct the overstated claims (`rollback.sh` header and `:45-47`, README `:289-296`) to what the code guarantees. Tests: a drift case refused (mock or fixture), the no-drift case passing, and a mutant that skips the pre-check failing |
| P12-R5-02 NIT | `require_no_tf_env` also refuses `TF_WORKSPACE`, `TF_CLI_CONFIG_FILE`, `TF_DATA_DIR` (and any other Terraform environment input you find that changes a plan; cite the doc), or the README names each remaining one as a residual; tests |
| P12-R5-03 NIT | `require_no_ignored_tf_inputs` fails closed when `git ls-files` fails; `cleanup.sh` lists `git` in `require_tools`; test with a failing fake git |
| P12-R5-04 NIT | Execution backstop covers the RunTask-error lookup path at every allowed bound (raise the margin or the minimum bound); assertion for that path |
| P12-R5-05 NIT | Stale text in `image_tag_change.tftest.hcl` and `cleanup.sh`; a refusal case for the second clause of `only_definition_changes` |
| P12-R5-06 NIT | A routine redeploy (new image tag: the 5 task-definition replacements) does not need `allow-destructive: yes`; the flag still guards every delete or replace of any other type, especially stateful ones; tests both ways |

Gate: rerun and paste fmt -check, init `-lockfile=readonly`, validate, bash -n and shellcheck on every script, trivy `--exit-code 1`, `scripts/test/run-all.sh`, labelled hygiene counts, mock-plan counts, and mutation evidence. Report each finding fixed or justified with file:line.
