# P17-WO-10 deploy-engineer: release manifest

Files: `releases/release-manifest.json` and a short `releases/README.md` (what each file in `releases/` is). Common rules: `P17-COMMON-rules.md`. No script run, no AWS call, no approval record is needed because nothing is deployed. Use Read and Write (your shell is limited).

README Phase 17: "Create a release manifest containing commit SHA, image digests, Terraform plan checksum, dataset snapshots, run IDs, prompt versions, model versions, test counts, and artifact checksums." Review B finding 5 and condition C2 (`reviews/P17-WO-08-code-reviewer-B.md` and `-round-2.md`) bind you. Every value names its source file; a value without a source is the string "not recorded"; an abbreviated value is marked abbreviated. Keep apart:

- **release**: the documentation commit `b84f7bac9633dadbd28f7cabd5bde0875b7ed2dd`; the final submitted commit and tag are "set by the human after this file"; the code under `modules/`, `project/`, `build.sbt`, `infra/`, `scripts/` is unchanged since `ad262f3` (state how it was checked: `git diff --name-only ad262f3 b84f7ba`, run by the orchestrator, pasted in the work order below).
- **lastDeployed**: `c7886db` (Phase 15): plan sha256 from `phase-15/human-gate-deploy-repair-c7886db.md`, image digests as recorded; **measured** revisions (A `a5be899`, B `3bdbe31`, with their records); **phase14** release `54260c8` (existing `releases/course-54260c8.json`, unchanged).
- **finalState**: 0 resources; the two cleanups and inventories; retained items.
- **localPackage**: the `p17-wo-09a/06-package-manifest.json` and checksums, labelled built at `ad262f3`, never pushed; `localImageId` is not a registry digest.
- **datasets**: snapshots, pins and sha256 from `datasets/dataset-manifest.yaml` and the A and B inputs; ORCID labelled synthetic.
- **runs**: Hadoop, ER, Spark, loader run IDs for A and B, E, D, C, F, Phase 16 runs, with manifest paths.
- **prompts and models**: versions and ids from `prompts/**`, `modules/rag` settings and `docs/runtime-agents.md`.
- **experiments**: query set, split and frozen checksums (`FROZEN-SHA256SUMS` sha256, derived `INDEX.json` sha256).
- **tests**: the baseline and Phase 16 counts with their sources; `final` = "pending P17-WO-09" (a second pass fills it).
- **constitution**: sha256 is not required; state that amendment B is PROPOSED, not applied, with the patch sha256.

Files unchanged since `ad262f3` outside documentation and evidence, as printed by the orchestrator: see `run-status.md`, entry "code unchanged check".

Valid JSON. No account ID beyond the masked form already committed, no secret value, no home path. End with the report contract and a list of every "not recorded" value.
