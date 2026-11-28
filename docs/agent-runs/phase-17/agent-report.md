# Phase 17 agent report (assembled by the orchestrator from the agents' final reports)

The combined Phase 17 report, in the report contract. Each work order's report is under `agent-reports/`; the chronology is [`run-status.md`](run-status.md).

STATUS: COMPLETE for the work orders, with a FAILED first attempt of the final `sbt clean check` kept. The demonstration video, tag, push, instructor access and amendment B are the human's and are open.

OWNER: documentation-engineer, incident-responder, infra-engineer, factory-engineer, test-engineer, deploy-engineer, code-reviewer
- `code-reviewer` reviewed only. `factory-engineer` drafted amendment B, which is PROPOSED and not applied. `infra-engineer` read public AWS pages only and wrote no file.

WORK ORDER: README "Phase 17: produce documentation, final review, and release" (`prompt.md`), as P17-WO-01 to P17-WO-12 (`work-orders/`).

The file lists are from git (`git diff --name-status ad262f3` and the untracked files), without the evidence folders of the agent runs.

FILES CREATED:
- `docs/api-reference.md`
- `docs/architecture.md`
- `docs/data-lineage.md`
- `docs/demo-script.md`
- `docs/incidents/INC-2026-11-21-embedding-poison-message.md`
- `docs/incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md`
- `docs/runbook.md`
- `docs/service-limits.md`
- `docs/threat-model.md`
- `reports/final/final-report.md`
- `releases/README.md`
- `releases/release-manifest.json`

FILES MODIFIED:
- `README.md`
- `docs/entity-resolution.md`
- `docs/evaluation.md`
- `docs/rest-api.md`

COMMANDS RUN: see `test-report.md` and the agents' reports. No agent ran an AWS, paid model or deployment command.

TEST RESULTS: see [`test-report.md`](test-report.md). At `b84f7ba`: `sbt clean check` attempt 1 exit 1 (1 test timed out; 4,847 of 4,850 passed, 2 skipped), attempt 2 exit 0 (4,977 tests, 4,975 passed, 0 failed, 2 skipped); `scripts/check.sh` exit 0, ALL GATES PASSED (13 steps).

VALIDATION RESULTS: see [`review-report.md`](review-report.md). README API blocks and the local demo blocks ran as printed. Links and anchors: 0 bad. Release manifest: valid JSON, 23 of 23 file checksums equal.

ASSUMPTIONS: the deployment digests equal the local deployment records they were copied from; attempt 1's sleep cause is likely, not proven; the final report stays at `reports/final/final-report.md`, the path the ownership map allows, until amendment B is decided.

RISKS:
- No ranking, community or bridge question was answered on AWS.
- 0 shared DOIs between the A and B DBLP inputs and the enrichment samples; ORCID input is synthetic.
- Two long-running services and one-off tasks, not three services.
- Phase 13b Part A condition G1 (a) was not met.
- `RepairR2Spec` can time out on a machine that sleeps.
- The release commit was never deployed; a rollback was tested offline only.

MANUAL ACTION REQUIRED: the human's gate (`human-gate.md`), `commit.txt`, the tag, the push, instructor access, the video and its link, the decision on amendment B, confirmation that the key pasted in Phase 14 was deleted at the provider, and the removal of the demo directory in the home folder.

BLOCKED-ON OWNER: none for the gate. Optional, later: `spark-engineer` (test limit), `rag-engineer` (wording-binding check).

BLOCKED-ON EVIDENCE: none for the gate; values with no source are listed as "not recorded" in the release manifest.

NEXT GATE: the human's Phase 17 gate.

## Note on file paths named in the agents' own reports (added 2026-11-28)

The agents' own reports under `docs/agent-runs/phase-NN/agent-reports/` (and `reviews/`, `repairs/`) were written at the time and are kept unchanged. Some paths they name do not appear, as written, in that phase's commits. The orchestrator checked these paths against the git history on 2026-11-28, and code-reviewer checked a sample of more than 30 (`reviews/P17-WO-15-code-reviewer.md`). Each falls into one of these kinds:

- **Shortened paths.** A path written relative to a module or with `...`, for example `app/QueryService.scala` or `.../review/Wo29ReviewSpec.scala`. The full file exists in the repository (for example `modules/services/src/main/scala/org/scholarchain/services/app/QueryService.scala`).
- **Ranges of names.** One entry that names several files, for example `run-1/2.log`, `mutation-M1/M2.log` or `M01..M22.log`.
- **Local build logs.** Raw logs under `target/`, which `.gitignore` excludes by design. Several reports name the copy they saved under the phase's `verification/` folder.
- **Folders or files that another phase committed.** An agent listed a folder such as `scripts` or `tests`, or a file it read or extended, that a commit of a different phase changed.
- **Files never committed, on purpose.** Temporary probes that their reports say were created and deleted during the run (Phase 05, `ProbeTmpSpec.scala`; Phase 09, `ZzProbeTmpSpec.scala` and `P9Repair06ExploreSpec.scala`); third-party JDK source kept under the gitignored `modules/services/target/` (Phase 10, `jdk17-src/...`, excluded from the evidence copy as GPL source; `agent-reports/p10-repair-03-service-engineer-report.md`); a scratch helper kept outside the repository (Phase 17, `wo02b/check.py`).
- **Absolute paths into the checkout used at the time.** Several reports and reviews of phases 05 to 08 name files by their full path in an earlier local clone of this repository. Apart from paths under `target/` (see Local build logs), the files are committed; only the folder prefix differs.
- **A required path that was never written.** Phase 06's Spark script requires `docs/agent-runs/phase-06/human-gate-emr-spark-run.md`. The run was deferred by the human on 2026-11-11, so the record was never written (`phase-06/run-status.md`).
- **A proposed path.** `reports/final-report.md` is the path the README work order names. The report is at `reports/final/final-report.md` (decision D3 in `prompt.md`). Amendment B (`amendment-B.patch`, PROPOSED, not ratified) would allow that path.

Every such path found by the orchestrator or in the reviewer's sample fits one of these kinds, and none names work that is missing from the repository.
