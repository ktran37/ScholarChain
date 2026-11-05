# Proposed README matrix rows: amendment A, option 3 (PROPOSED; not ratified; not applied)

Source: the final `factory-engineer` draft of amendment A option 3 (`docs/agents.md`, "Amendment A, option 3: version ledger split"). `README.md` is owned by `documentation-engineer`; `factory-engineer` did not edit it. Apply these two rows in the SAME commit as the ratified role patch and the label flip in `docs/agents.md`.

These rows replace the `build-engineer` and `dependency-updater` rows of the "Agent authority and ownership matrix" in `README.md`. The `dependency-updater` change is a widening (it gains the authority to add version constants), so it needs an explicit ratified matrix entry. It is a matrix amendment, not a refinement.

Approval record (defined in `docs/agents.md`): a human-written file `docs/agent-runs/<phase>/human-gate-library-<constant>[-<artifact>].md` that names `group:artifact:version` and scope (for a plugin: `organization:name:version`). The `-<artifact>` part is used when several artifacts share one constant. The work order cites its path. No agent writes it.

## Row: build-engineer

```
| `build-engineer` | `build.sbt`, `project/*` except `project/Versions.scala` (owned by `dependency-updater` for version values and new version constants) and `project/dependency-ledger*` (owned by no agent), `.scalafmt.conf`, local compose files, packaging, `.gitignore`; `project/Dependencies.scala`, the library coordinate file (library coordinates only; versions read only from `project/Versions.scala`). A new library coordinate, sbt plugin, or meta-build library is added only against a human-written approval record cited by the work order, and only after the matching version constant exists | Application source, version-only maintenance (including adding a version constant), Terraform, deployment | `sbt check` and code review |
```

## Row: dependency-updater

```
| `dependency-updater` | Version values in the version ledger `project/Versions.scala` (the only build file it may edit), new version constants for a new third-party library, sbt plugin, or meta-build library only against a human-written approval record cited by the work order, and dependency update reports | Build structure, declaring dependency or plugin coordinates, removing a constant, application features, major upgrades without approval, any other `project/` file (mirror literals stay with `build-engineer`) | `sbt check`, vulnerability review, code review |
```
