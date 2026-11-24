# Phase 17 prompt: produce documentation, final review, and release

Assembled by the orchestrator on 2026-11-24 from the human's start prompt (chat, 2026-11-24: "Start phase 17 follow work order in readme"; then "Yes, continue"). One prompt per phase. Submission deadline: Wednesday 2026-11-25, 11 PM CST.

## README work order (verbatim, README.md "Phase 17")

```text
Use the documentation-engineer agent to create the complete ScholarChain documentation from verified repository state and archived experiment evidence.

Required documentation:
- README.md with student name, university email, project summary, architecture, prerequisites, exact build commands, exact local test commands, exact Terraform plan commands, deployment path, bounded data-run path, query examples, cleanup path, and known limitations.
- docs/architecture.md with build-time and runtime diagrams.
- docs/agents.md already owned by factory-engineer and referenced, not rewritten.
- docs/data-lineage.md tracing source dataset to Hadoop output, Spark output, stores, evidence, and answer.
- docs/threat-model.md covering prompt injection, data poisoning, credential exposure, over-permission, denial of service, destructive commands, and provenance tampering.
- docs/service-limits.md recording the current verified limits and Region availability used by the implementation.
- docs/runbook.md covering deployment, smoke tests, common failures, rollback, incident escalation, and cleanup.
- docs/evaluation.md with methods, raw-result pointers, tables, plots, uncertainty, and threats to validity.
- reports/final-report.md with problem, motivation, architecture, implementation, agentic workflow, experiments, results, costs, failures, lessons, and limitations.
- docs/demo-script.md for the final demonstration.
- An API specification or route reference.
- A complete deliverable index.

Rules:
- Replay commands before documenting them.
- Do not invent successful results.
- Link every result table to raw or derived evidence.
- State when an optional component was not implemented.
- Do not edit docs/agents.md or constitutional artifacts; route corrections to factory-engineer.

After documentation, use code-reviewer for a final read-only repository review and test-engineer for a final test run.
Create a release manifest containing commit SHA, image digests, Terraform plan checksum, dataset snapshots, run IDs, prompt versions, model versions, test counts, and artifact checksums.
```

## README final gate (verbatim)

Final gate:

- `sbt clean check` succeeds from a clean checkout.
- Terraform validates and the archived plan matches the deployed environment or documented final state.
- README commands have been replayed.
- The bounded pipeline can be rerun.
- Query and evidence examples work.
- Final reviewer returns APPROVE.
- Cleanup script has been rehearsed in a safe environment.
- Release manifest is complete.

## Inputs

- Repository at `ad262f3` (Phase 16 accepted commit `7ab9d62`). Fresh-clone `scripts/check.sh` at `ad262f3` on 2026-11-24: ALL GATES PASSED, 13 steps.
- Phase evidence `docs/agent-runs/phase-00` to `phase-16`; results in `docs/experiments.md` and `docs/evaluation.md`; references `docs/rest-api.md`, `docs/storage.md`, `docs/runtime-agents.md`, `docs/embeddings.md`, `docs/entity-resolution.md`, `docs/graph-analytics.md`, `modules/hadoop/README.md`, `scripts/README.md`, `infra/terraform/README.md`, `experiments/README.md`.
- No live stack (torn down 2026-11-23; the Phase 16 key store removed 2026-11-24).
- Carried from Phases 15 and 16: the demonstration; the Phase 15 follow-ups (D10); rag-engineer's wording-binding check; `CLAUDE.md` module graph (Phase 13b Part B gate, G1 (a)).

## Decisions (orchestrator defaults; the human accepts or changes them in chat)

- **D1 No AWS call by any agent.** Service limits come from public AWS documentation only. A demonstration redeploy is a human decision and is not assumed.
- **D2 No production code change.** The release is the code that Phases 14 to 16 measured. Carried follow-ups are listed as known limitations unless code-reviewer calls one a release blocker.
- **D3 Final report path.** The work order names `reports/final-report.md`; the ratified map gives documentation-engineer `reports/final/**` only. It is drafted at `reports/final/final-report.md`, with links that also hold at the named path recorded in the report. factory-engineer drafts an amendment (a patch file, not applied) for the named path and the `CLAUDE.md` graph line; the human ratifies or declines it.
- **D4 README.** The submission README is added at the top of `README.md`; the course text, with the ratified authority matrix, is kept below it unchanged.
- **D5 Demonstration.** `docs/demo-script.md` covers all 22 README items with a local run and archived AWS evidence, and marks which items a live stack would show better. Recording and the link are the human's.
- **D6 Retrospective evidence indexes.** Top-level `agent-report.md` and `prompt.md` files for phases 00 and 02 to 13, assembled after the phases closed and labelled so, plus label additions to the phase 01, 14 and 15 reports (orchestrator; no new claim).
- **D7 Commits.** Commit 1: documentation, incident record, evidence indexes (and the ratified amendment, if any, in its own commit). Commit 2: release manifest, final reviews and test run, reports, gate record. Then the human's `commit.txt` and tag.

## Work orders issued

| ID | Owner | Deliverable |
|---|---|---|
| P17-WO-01 | documentation-engineer | `docs/architecture.md`, `docs/data-lineage.md` |
| P17-WO-02 | infra-engineer (evidence), then documentation-engineer | `verification/service-limits-evidence.md` (saved by the orchestrator), `docs/service-limits.md` |
| P17-WO-03 | documentation-engineer | `docs/threat-model.md`, `docs/runbook.md`, `docs/api-reference.md` |
| P17-WO-04 | incident-responder | `docs/incidents/` record of the safe incident exercise |
| P17-WO-05 | documentation-engineer | final report, `docs/demo-script.md` |
| P17-WO-06 | documentation-engineer | `README.md` submission part |
| P17-WO-07 | factory-engineer | amendment patch (PROPOSED, not applied) |
| P17-WO-08 | code-reviewer | final read-only repository review |
| P17-WO-09 | test-engineer | final test run from a clean checkout |
| P17-WO-10 | deploy-engineer | release manifest under `releases/` |
