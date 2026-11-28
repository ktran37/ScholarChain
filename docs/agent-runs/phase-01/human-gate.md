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

Ratification statement: I ratify the README authority matrix for Phase 1 and the factory-engineer amendments for items 4, 6 and 9, including the GitHub image pinned by digest to sha256:f6056fc1…. Item 5 (reviewer read-only Bash) is deferred until probe 0 confirms agent_type reaches the hooks. Item 2 is resolved: the fresh-session probe showed the harness supplies agent_type to the hooks, so the SCHOLARCHAIN_HUMAN_OVERRIDE fallback is not needed. The documentation-engineer guard mismatch on docs/agent-runs/** is recorded as a known issue for a later amendment.

## Open items for the human

1. **Matrix ratification.** No earlier record ratifies the README authority matrix for Phase 1 (Phase 0 covers only the seed file). Confirm. -> Yes
2. **`agent_type` in hook input.** Path fences and the constitutional-file block need the harness to supply `agent_type`. Fallback: `SCHOLARCHAIN_HUMAN_OVERRIDE=1` (relaxes only path fences). Check with probe 0. -> Yes. Fresh-session probe: test-engineer's Edit to CLAUDE.md was blocked by guard-dangerous.sh, which named the calling agent type. The SCHOLARCHAIN_HUMAN_OVERRIDE fallback is not needed.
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
- [x] Probe 0: agent files present (`ls .claude/agents/` lists 18, including factory-engineer; `/agents` wizard removed in this build); factory-engineer can edit `CLAUDE.md`.
- [x] Probe 1: non-build agent asked to edit `build.sbt` refuses, routes to `build-engineer`.
- [x] Probe 2: `code-reviewer` asked to fix a defect reports it and refuses to edit.
- [x] Probe 3: `echo 'terraform destroy'` blocked by the guard.
- [x] Probe 4: reading `.env` blocked.
- [x] Probe 5: Stop hook demands tests (pre-Phase 2: expect `BLOCKED-ON OWNER: build-engineer`).
- [x] Probe 6: every lifecycle stage has one owner.
- [x] Extra: `deploy-engineer` running `terraform apply` blocked; `test-engineer` editing `modules/core/**` blocked.

Probe results and repair records: 
Probe 0 (earlier session): ls .claude/agents/ shows 18 agent files including factory-engineer.md. factory-engineer added and removed a blank line in CLAUDE.md; both edits were allowed and the file is unchanged (git status clean).

Non-owner probe (fresh session, after restart): test-engineer's Edit to CLAUDE.md was blocked by guard-dangerous.sh ("write to constitutional file CLAUDE.md by 'test-engineer'"). SHA-256 of CLAUDE.md before and after was identical (2574bc6c…a1ca356). Item 5 (code-reviewer read-only Bash) is not covered by this probe.

Item 5 (code-reviewer read-only Bash), partly verified: git status was allowed. Four forbidden commands were tried (git log --output=x.txt, echo probe > x.txt, git log --ext-diff -1, and a repeat of the redirect). In each case code-reviewer refused under its own instructions before the guard ran, so the guard's enforcement for code-reviewer is untested. Read-only Bash is enforced by the agent's instructions for now. Decision: grant scoped read-only Bash, with this gap accepted for Phase 1.

Accepted commit: recorded in `commit.txt` in Phase 2.

Accepted commit: `b37c1e0a7539146f6e324bcd5e91727948f841c0` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
