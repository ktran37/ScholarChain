# P12-WO-01 build-engineer report (saved by the orchestrator, verbatim)

STATUS: DONE
OWNER: build-engineer
WORK ORDER: P12-WO-01. Add a commented "Terraform" block to `.gitignore` with the patterns listed in `docs/agent-runs/phase-12/work-orders/assignments.md`. Do not ignore `.terraform.lock.hcl`, and keep `<env>.tfvars` trackable. Change no other file.
FILES CREATED: none
FILES MODIFIED: /Users/ktran/Downloads/cs441/ScholarChain/.gitignore (18 lines added at the end: a 4-line comment and 14 patterns, lines 30-46 plus one blank separator line; no existing line changed)
COMMANDS RUN:
- `grep -n "P12-WO-01" -A 40 docs/agent-runs/phase-12/work-orders/assignments.md`, `cat .gitignore`: exit 0
- `tail -c 50 .gitignore | od -c; git status --short; ls infra`: exit 1. The `ls infra` part failed because `infra/` does not exist yet. This was expected, since infra-engineer is creating it in parallel.
- `git check-ignore -v <path>` on 14 paths that should be ignored and 6 that should not (loop, real output below): exit 0 for each ignored path, exit 1 for each path that must stay trackable
- `git ls-files -ci --exclude-standard; git status --short; git diff --stat`: exit 0
TEST RESULTS: sbt not run, as the work order directs (the orchestrator runs the full `sbt check` in P12-WO-03). No source or build file changed. Real `git check-ignore -v` output (D=infra/terraform/envs/course):
```
.gitignore:34:.terraform/	infra/terraform/envs/course/.terraform/x                           exit=0
.gitignore:34:.terraform/	infra/terraform/envs/course/.terraform/providers/registry.terraform.io/hashicorp/aws/x  exit=0
.gitignore:35:*.tfstate	infra/terraform/envs/course/terraform.tfstate                      exit=0
.gitignore:36:*.tfstate.*	infra/terraform/envs/course/terraform.tfstate.backup               exit=0
.gitignore:37:*.tfplan	infra/terraform/envs/course/plan.tfplan                            exit=0
.gitignore:38:crash.log	infra/terraform/envs/course/crash.log                              exit=0
.gitignore:39:crash.*.log	infra/terraform/envs/course/crash.1700000000.log                   exit=0
.gitignore:40:override.tf	infra/terraform/envs/course/override.tf                            exit=0
.gitignore:41:override.tf.json	infra/terraform/envs/course/override.tf.json                       exit=0
.gitignore:42:*_override.tf	infra/terraform/envs/course/x_override.tf                          exit=0
.gitignore:43:*_override.tf.json	infra/terraform/envs/course/x_override.tf.json                     exit=0
.gitignore:44:*.auto.tfvars	infra/terraform/envs/course/local.auto.tfvars                      exit=0
.gitignore:45:*.local.tfvars	infra/terraform/envs/course/my.local.tfvars                        exit=0
.gitignore:46:.terraform.tfstate.lock.info	infra/terraform/envs/course/.terraform.tfstate.lock.info  exit=0
--- must NOT be ignored ---
infra/terraform/envs/course/.terraform.lock.hcl exit=1
infra/terraform/.terraform.lock.hcl exit=1
infra/terraform/envs/course/course.tfvars exit=1
infra/terraform/envs/course/main.tf exit=1
infra/terraform/envs/course/variables.tf exit=1
infra/terraform/modules/network/main.tf exit=1
```
(The output was column-aligned for readability; the content is verbatim.)
VALIDATION RESULTS:
- Every listed pattern matches a representative path (exit 0), and each match comes from the intended line.
- `.terraform.lock.hcl` is not ignored, both at the root level and in the env directory (exit 1).
- `course.tfvars` and ordinary `.tf` files are not ignored (exit 1).
- `git ls-files -ci --exclude-standard` printed nothing, so the new patterns hide no file that is already tracked.
- `git diff --stat`: `.gitignore | 18 ++++++++++++++++++`, 1 file changed. That is the only change; `docs/agent-runs/phase-12/` was already untracked before this run, and I did not touch it.
ASSUMPTIONS:
1. The patterns are unanchored (no leading `/`), so they apply at any depth, including `infra/terraform/envs/*/` and `infra/terraform/modules/*/`. This is intended.
2. `*.tfstate.*` also matches `.terraform.tfstate.lock.info`. Git reports the last matching line (46). The explicit line is kept because the work order lists it.
3. `crash.*.log` was tested with a timestamp-style name (`crash.1700000000.log`).
RISKS:
- `*.tfvars` is deliberately not ignored, so `<env>.tfvars` stays trackable. A tfvars file holding e-mail addresses is ignored only if it is named `*.auto.tfvars` or `*.local.tfvars`. A differently named local tfvars file (for example `secrets.tfvars`) would be trackable. Keeping committed env tfvars free of e-mail addresses is up to infra-engineer and the reviewer.
- No hook or permission block was hit.
- The module dependency graph is unchanged.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: P12-WO-03: the orchestrator reruns the checks and the full `sbt check`. Then P12-WO-04: code-reviewer reviews the change.
