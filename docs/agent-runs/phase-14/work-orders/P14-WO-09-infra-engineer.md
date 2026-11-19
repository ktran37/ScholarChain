# P14-WO-09 (infra-engineer): cleanup.sh preview does not remove the read-only role from its state copy

Owner: infra-engineer. Paths: `scripts/**` only (and `infra/terraform/README.md` if its cleanup text must change).

## Evidence (live, 2026-11-19T13:36Z, after the Phase 14 gate)

`( eval "$(aws configure export-credentials --profile scholarchain-readonly --format env)" && AWS_REGION=us-east-1 scripts/cleanup.sh --env course )` (list mode) failed: "Plan: 0 to add, 0 to change, 242 to destroy" followed by "Error: Instance cannot be destroyed … module.foundation.aws_iam_role_policy_attachment.readonly has lifecycle.prevent_destroy set" and `::fail:: terraform plan -destroy failed (exit 1)`. The run directory `target/cleanup/course-20261119T133622Z/` holds `preview.tfstate` (the copy, not deleted because the script died first), `preview.plan.log`, `init.log`. The copy still contains both `KEEP_ADDRESSES` (`module.foundation.aws_iam_role.readonly`, `module.foundation.aws_iam_role_policy_attachment.readonly`); the real state `infra/terraform/envs/course/terraform.tfstate` is unchanged (124 managed resources). `terraform -chdir=infra/terraform/envs/course state list -state=<abs copy>` does list both addresses (checked by the orchestrator on a scratch copy), so the `grep -qxF` in `preview_destroy` (`scripts/cleanup.sh` about 225-235) should match; the following `terraform state rm -no-color "-state=${copy}" -backup=- "$a" >/dev/null` evidently did not remove them, and nothing checks its result. The plan log starts with "Warning: Deprecated flag: -state … Use the "path" attribute within the "local" backend"; Terraform v1.16.5. The offline tests use a fake `terraform`, so this path never ran for real.

## Do

1. Reproduce offline on a scratch copy of the state (never the real state; no AWS call): find why the `state rm` on the copy does not take effect (exit code, stderr, which file it writes, whether `-state`/`-backup` behave differently on 1.16 with a local backend), and fix `preview_destroy` so the copy really loses exactly the two addresses. Prefer a mechanism that does not depend on the deprecated `-state` flag if that is the cause (for example editing a scratch working directory whose local backend path points at the copy, or `terraform state rm -state-out`, whichever is documented and works on 1.16.5; cite the Terraform docs you rely on).
2. Make the step fail loudly: after trimming, verify (by `state list` on the copy) that neither address remains and that every other address is unchanged; die with a clear message otherwise. Never let a failure here fall through to the plan.
3. Check the execute path (`--execute`, step 5, `terraform state rm` of the two addresses on the REAL state, about line 335) for the same problem and the same missing check; make it verify its result too. Do not run it.
4. Update the offline test and its fake so the fake reproduces this failure mode (a `state rm` that does not remove) and the new check catches it (fail-before shown); keep the existing cleanup tests passing.
5. Run `bash -n`, `shellcheck -x` and `scripts/test/run-all.sh` in the foreground with real output. If a real `terraform` run on a scratch copy is needed to prove the fix, do it only against a copy under the scratchpad or `target/`, with no backend change to `infra/terraform/envs/course` and no AWS call.

## Do not

- No AWS call, no `cleanup.sh --execute`, no change to the real state file, no `terraform apply`/`destroy`, no credentials. No change outside `scripts/**` (and `infra/terraform/README.md` if needed).

## Report

The structured contract (STATUS … NEXT GATE), with the root cause stated as proven or inferred.
