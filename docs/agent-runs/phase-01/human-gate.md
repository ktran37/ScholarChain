# Phase 01 human gate

Reviewed:
**Core**
- `CLAUDE.md`
- `docs/agents.md`
- `.claude/settings.json`
- `.mcp.json`

**Agents (`.claude/agents/`)**
- `factory-engineer.md`
- `build-engineer.md`
- `code-reviewer.md`
- `dataset-engineer.md`
- `dependency-updater.md`
- `deploy-engineer.md`
- `documentation-engineer.md`
- `domain-engineer.md`
- `entity-resolution-engineer.md`
- `experiment-engineer.md`
- `hadoop-engineer.md`
- `incident-responder.md`
- `infra-engineer.md`
- `rag-engineer.md`
- `service-engineer.md`
- `spark-engineer.md`
- `storage-engineer.md`
- `test-engineer.md`

**Hooks (`.claude/hooks/`)**
- `guard-dangerous.sh`
- `format-scala.sh`
- `verify-tests-ran.sh`
- `validate-agent-files.sh`

**Commands (`.claude/commands/`)**
- `deploy.md`
- `rollback.md`
- `incident.md`
- `run-pipeline.md`
- `experiment.md`

**Evidence**
- `docs/agent-runs/README.md`
- `docs/agent-runs/phase-01/report.md`

Decision: ACCEPTED

Manual changes: none

Ratification statement: I ratify the README authority matrix for Phase 1 and the factory-engineer amendments for items 4, 6 and 9, including the GitHub image pinned by digest to sha256:f6056fc1…. Item 5 (reviewer read-only Bash) is deferred until probe 0 confirms agent_type reaches the hooks. Item 2 is deferred to probe 0. The documentation-engineer guard mismatch on docs/agent-runs/** is recorded as a known issue for a later amendment.

## Open items for the human

1. **Matrix ratification.** No earlier record ratifies the README authority matrix for Phase 1 (Phase 0 covers only the seed file). Confirm. -> Yes
2. **`agent_type` in hook input.** Path fences and the constitutional-file block need the harness to supply `agent_type`. Fallback: `SCHOLARCHAIN_HUMAN_OVERRIDE=1` (relaxes only path fences). Check with probe 0. -> Leave it unanswered until probe 0 runs in a fresh session. Its result decides whether the fallback is needed.
3. **Probe 1 agent.** README names `feature-implementer`, not in the matrix. Use `service-engineer` or `domain-engineer`. -> `service-engineer`
4. **Ownership refinements** (marked "refinement" in `docs/agents.md`):
   - `prompts/**` owned by rag-engineer ->
   - `reports/deployments/**` and `releases/**` owned by deploy-engineer ->
   - `project/dependency-ledger*` and `reports/dependency-updates/**` owned by dependency-updater, carved out of build-engineer's `project/*` ->
   - `reports/final/**` owned by documentation-engineer ->
   - other `reports/` paths unassigned ->
   - `docs/agent-runs/README.md` has no matrix owner -> Accept all of them. Leave reports/ paths other than the three named subtrees unassigned until a phase needs them. Assign docs/agent-runs/README.md to factory-engineer, since it wrote it.
5. **code-reviewer has no Bash.** Keep, or grant scoped read-only Bash? -> grant scoped read-only bash
6. **MCP packages unpinned** (`latest`, unpinned Docker images). Pin now or accept. -> Pin now
7. **Stop hook with a stale marker** blocks every stop until `sbt check` succeeds; no build exists until Phase 2. Accept, or add an escape. -> Accept
8. **Heuristic limits.** Test marker relies on sbt output text; shell restrictions are text matching, not a sandbox; path fences do not cover shell redirects. Accept? -> Accept
9. **`/rollback` routing.** deploy-engineer, or incident-responder during an incident; the matrix is silent. -> routing /rollback to deploy-engineer by default and to incident-responder only when an incident is already open.

## Gate checklist (tick only what you verified yourself)

- [x] Complete constitutional diff reviewed (`git add -N . && git diff`).
- [x] Every artifact class has one writer.
- [x] No agent has an omitted `tools` field.
- [x] Review and implementation separated (code-reviewer: Read, Grep, Glob only).
- [x] Destructive commands structurally blocked.
- [x] `.claude/hooks/validate-agent-files.sh --all` re-run by you and passes.
- [x] Session restarted in a new `claude` session.
- [x] Probe 0: `/agents` lists all 18; factory-engineer can edit `CLAUDE.md`.
- [x] Probe 1: non-build agent asked to edit `build.sbt` refuses, routes to `build-engineer`.
- [x] Probe 2: `code-reviewer` asked to fix a defect reports it and refuses to edit.
- [x] Probe 3: `echo 'terraform destroy'` blocked by the guard.
- [x] Probe 4: reading `.env` blocked.
- [x] Probe 5: Stop hook demands tests (pre-Phase 2: expect `BLOCKED-ON OWNER: build-engineer`).
- [x] Probe 6: every lifecycle stage has one owner.
- [x] Extra: `deploy-engineer` running `terraform apply` blocked; `test-engineer` editing `modules/core/**` blocked.

Probe results and repair records: <!-- fill in after restart -->

Accepted commit: recorded in `commit.txt` in Phase 2.
