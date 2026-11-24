# P17-WO-03d documentation-engineer (condition C1; two final reports, saved by the orchestrator; local paths made relative)

## Report 1

STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P17-WO-03d, condition C1 of review B round 2. Fix the B4 row in `docs/runbook.md` and align the B4 wording in four other pages with `README.md:274`.

Each edit was checked against `experiments.md:161-187` and `:275-280`, the B4 incident record, and `b4-diagnose/neptune-failure-steps.redacted.json`.

| Place | Change |
|---|---|
| `docs/runbook.md:164` (the condition) | Symptom is now "loader exit 5; both Neptune loads later found FAILED". B4's own passes kept no error text. Only the later diagnostic pass recorded one: `OUT_OF_MEMORY_ERROR` for the nodes load on the Researcher file, and `LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED` for the relationships load. Class and LOW parallelism changed together, so the fix cannot be attributed to either |
| `docs/architecture.md:182`, `:238` | FAILED on `db.t4g.medium`, one nodes load recorded the error, not attributable to either change |
| `docs/service-limits.md` finding 6 (line 58) | Same facts. Its bold sentence is also changed (see RISKS 1) |
| `docs/threat-model.md:190` | Same facts. The link now goes to the incident record instead of `experiments.md` section 5 |
| `docs/data-lineage.md:316` | Same facts; incident record link added |

FILES CREATED: none

FILES MODIFIED (Edit tool only):
- docs/runbook.md
- docs/architecture.md
- docs/service-limits.md
- docs/threat-model.md
- docs/data-lineage.md

COMMANDS RUN (one plain command per call, all exit 0): `grep -nE` on the five pages, `README.md` and `LoadModel.scala`; `wc -l` before and after; `ls` of the incident record; `git status --short`. The rest were Read calls.

TEST RESULTS: not run. Text only; rule 4 excludes sbt.

VALIDATION RESULTS:
- Line counts are identical before and after: runbook 295, architecture 250, service-limits 396, threat-model 255, data-lineage 332.
- The incident record link target exists, and the reference links used in finding 6 are defined in the page.
- "The committed setting" LOW was checked at `LoadModel.scala:629`.
- No automated link or anchor check was run.

ASSUMPTIONS: the OUT_OF_MEMORY step describes r3's load. That attribution comes from the diagnostic approval record, as the incident record states, not from the ledger step. The runbook row says so.

RISKS:
1. The old sentence in finding 6, "A redeploy as committed would not be expected to hold a load of B's size", relied on the class being the cause. It now says that a load of B's size on `db.t4g.medium` at LOW was never tested, so a redeploy should not be relied on to hold one. This follows from the correction, but the reviewer should read it.
2. Two related lines were outside the named list, so I left them unchanged:
   - `docs/architecture.md:204`: "memory-bound by instance class (B4)" states the attribution that is now withdrawn.
   - `docs/service-limits.md:219`: "db.t4g.medium ran out of memory at B's scale ... B's loaded on db.r6g.large" does not mention LOW.
   `docs/experiments.md` sections 2.2 and 2.3 also state instance memory as the recorded cause. They carry the LOW parenthesis, and I did not edit that page.
3. No guard block in this round.

MANUAL ACTION REQUIRED: none new.

BLOCKED-ON OWNER: none. If the orchestrator wants the two lines in RISKS 2 aligned, they need a one-line extension of this work order.

BLOCKED-ON EVIDENCE: none

NEXT GATE: code-reviewer re-check of C1, before the documentation commit and P17-WO-09.

## Report 2, the extension

STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P17-WO-03d extension. Align the B4 wording at `docs/architecture.md:204` and `docs/service-limits.md:219`.

| Place | Change |
|---|---|
| `docs/architecture.md:204` | "memory-bound by instance class (B4)" replaced. B4's loads FAILED on `db.t4g.medium`, one nodes load recorded `OUT_OF_MEMORY_ERROR`, and the later load succeeded after the class and LOW parallelism changed together, so the fix cannot be attributed to either. "Asynchronous" is kept |
| `docs/service-limits.md:219` | "ran out of memory at B's scale" and "B's loaded on db.r6g.large" replaced with the same wording. "A's scale fitted db.t4g.medium" is kept (`experiments.md:275`) |

FILES CREATED: none

FILES MODIFIED (Edit tool only):
- docs/architecture.md
- docs/service-limits.md

COMMANDS RUN (one plain command per call, exit 0): `wc -l` on the two pages; `grep -nE` for the old and new wording on the five pages. Two Read calls.

TEST RESULTS: not run. Text only; rule 4 excludes sbt.

VALIDATION RESULTS:
- Line counts unchanged: architecture 250, service-limits 396.
- "memory-bound" and "ran out of memory" no longer appear in architecture, service-limits, runbook, threat-model or data-lineage. The new wording appears at all eight places: runbook 164, architecture 182, 204 and 238, service-limits 58 and 219, threat-model 190, data-lineage 316.
- The edits add no link.
- `docs/experiments.md` was not touched.

ASSUMPTIONS: none new.

RISKS: none new. No guard block.

MANUAL ACTION REQUIRED: none new.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none

NEXT GATE: code-reviewer re-check of C1, before the documentation commit and P17-WO-09.
