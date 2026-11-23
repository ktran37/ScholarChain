# P15-WO-52 infra-engineer: revert the Neptune class after teardown (final report, condensed by the orchestrator)

STATUS: DONE.

## Files changed

- `infra/terraform/envs/course/course.tfvars` (`c843ae69…d731`)
  - `neptune_instance_class = "db.t4g.medium"` (was `db.r6g.large`).
  - The WO-51 comment is replaced by a P15-WO-52 note. It says this is back to the Phase 12 default ($0.093/h); that B-scale bulk loads (about 86k Researcher rows in one CSV) hit `OUT_OF_MEMORY_ERROR` on db.t4g.medium; that B4 loaded on db.r6g.large ($0.3287/h; evidence in `verification/b4-diagnose/` and `b4-rerun/`); and to scale up only for such a load and back down afterwards.
- `infra/terraform/modules/neptune/main.tf` (`5094cedb…a072`)
  - The header now reads "One writer of class var.instance_class (required; no module default, the caller sets it), no replicas".
  - It carries no class value. The module variable has no default (`:16`); the default is in `envs/course/variables.tf:420-424`. This addresses WO-51 finding 6.
- `infra/terraform/README.md` (`e5a5e7ac…dae8`), line 70, "Bounded default capacity":
  - Neptune: `db.t4g.medium`, with the B4 note.
  - EMR: "at most 3 nodes and an execution worst case of 8940 s with `course.tfvars`, under the 9000 s cap". This was checked against `modules/workflow/main.tf:111-130, 418` and addresses WO-51 finding 9.

## Checks (`verification/test-logs/terraform-checks-wo52.log`, `74c158bf…6615`)

- Header: HEAD `4986f8a`, the dirty files, UTC 2026-11-23T01:04:00Z, offline only.
- `terraform fmt -check -recursive`: exit 0.
- `terraform -chdir=envs/course validate`: "Success! The configuration is valid.", exit 0.
- `bash scripts/test/test-terraform-offline.sh`: exit 0, "PASS: 124 terraform test runs" (124 pass, 0 fail).
- No plan, apply or AWS call was made. No guard block.

## Risks reported

- The prices in the tfvars comment were carried over from WO-51 and not re-checked.
- Two local state backups in `envs/course` still record `db.r6g.large` (historical; not read, not changed).
- A future B-scale Neptune load on db.t4g.medium is expected to hit `OUT_OF_MEMORY_ERROR` again unless the class is raised for that load.
