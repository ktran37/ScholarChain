# PROPOSED H7: document the `adversarial` test project and its dependency edges

Status: PROPOSED. Not ratified, not applied, not committed. Drafted by `factory-engineer` under work order P5-WO-11. Ratification is a human act.

Patch: `docs/agent-runs/phase-05/drafts/PROPOSED-H7-adversarial-project-amendment.patch`
sha256: `90dbd6fee6bb99591ae714f76207502a165566c4b9e4c64599b1805382050bd6` (`shasum -a 256`)
`git apply --check` against the current tree (no files modified): exit 0, no output. Redrafted under work order P5-WO-19 (review round 11): the `CLAUDE.md` bullet no longer claims `adversarial` is the only project depending on more than one module's code (false: `storage` and `rag` also do); the previous sha256 `bff1dd03...` is superseded.

## Facts derived from build.sbt (not from any summary)

- `lazy val adversarial = (project in file("tests/adversarial"))`.
- `dependsOn(core, hadoop, entityResolution)`, each with `"compile->compile;test->test"`.
- Adds `hadoopCommon` and `hadoopMapReduce` (Provided) itself; `publish / skip := true`; `Test / javaOptions += "-Xmx3g"`; `Test / parallelExecution := false`.
- Listed in `root.aggregate(...)`, so the `test` step in `gateCommands` (and so `sbt check`) runs it.
- No production project depends on it. It does not depend on `sparkAnalytics`, `storageApi`, `storage`, `rag` or `services`.

## What changes

`CLAUDE.md` (Module dependency boundaries): adds a separate test-only block showing `adversarial -> core, hadoop, entity-resolution` (compile->compile;test->test), and one bullet stating it is test-only, aggregated into `check`, the only project that depends on production modules that are otherwise independent of each other (`hadoop` and `entity-resolution`), that no production module (indeed no project) may depend on it, and that adding other edges needs an amendment.

`docs/agents.md` (Module-local tests note, which already scopes `test-engineer` to `tests/**`): one sentence stating the project is owned by `test-engineer`, its `build.sbt` definition stays with `build-engineer`, and its edges and `check` aggregation.

## How the existing rule is treated

"`hadoop`, `entity-resolution`, and `spark` do not depend on each other" is unchanged. It concerns production modules. `adversarial` depends on `hadoop` and `entity-resolution` but they do not depend on each other, so the rule is not violated in fact. The new bullet states in text that the independence rule does not cover the test-only `adversarial` project, and the graph block is kept separate so the module graph stays as is.

## Why

build.sbt (header comment and definition) already declares this project and edges; CLAUDE.md and agents.md do not mention them, so the shared memory understates what the build does. No agent's tools, ownership or autonomy is widened. `test-engineer` already owns `tests/**`.

## Guard and validate script

No change needed (not made). `guard-dangerous.sh` already maps `test-engineer` to `^tests/` (line 247), which covers `tests/adversarial/**`. `validate-agent-files.sh` does not reference module edges or `tests/`. Not checked mechanically: "no production module may depend on `adversarial`" rests on prose and review; `VersionLedgerSpec` does not test project edges. Note: `build.sbt` edits remain `build-engineer`'s, and the guard's `^tests/` pattern lets `test-engineer` also write `tests/adversarial/target` build output only incidentally (not a new right).

## What the human must do

1. Review the patch diff in full.
2. Write the ratification record yourself (`docs/agent-runs/<phase>/ratification*.md`, naming the patch path and the sha256 above). No agent writes it.
3. Apply it (`git apply docs/agent-runs/phase-05/drafts/PROPOSED-H7-adversarial-project-amendment.patch`); re-run `git apply --check` first if the tree changed, and recompute the sha256.
4. Commit by path (the two constitutional files plus the draft, explanation and record), then record the commit hash yourself.
5. Restart the Claude Code session so the new CLAUDE.md and docs/agents.md load.
