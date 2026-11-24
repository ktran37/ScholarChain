# P17-WO-01c documentation-engineer (repair round 1) (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P17-WO-01c, repair round 1 from review B: findings 2, 3 (architecture row), 7 (entity-resolution note) and 8. Text only.

Per-finding table:

| Finding | Evidence checked first | Change |
|---|---|---|
| 2 | `UnicodeAdversarialSpec.scala` lines 283 and 298; `Kit.scala` line 48 (`mapDblp` calls the map logic); `DblpRecordParser.scala` line 53 (`replaceAll("\\s+", " ")`); `XmlAdversarialSpec.scala` lines 437 to 480 (every split size; line breaks in tags, between elements and between records, none inside title text). Agreed. | `docs/data-lineage.md` 4.3 Fixture: the "No test name ... was found" sentence is gone. It now cites the test and states that no test puts a multiline title on a split boundary. |
| 3 | `course.tfvars` line 15 and the Phase 14 full plan log (10/15/20); Phase 15 full plan log `plan-full-a41ad5c` lines 3420 to 3510 (13/19/22 on both budgets); `run-status.md` line 93; `experiments.md` 4.3. The failed first apply did not create 11 resources, and no budget is among them (`plan-full-f7c5517/README.md`). Agreed. | `docs/architecture.md` line 184: deployed in Phase 15 = 13/19/22 from the gitignored `course.local.tfvars`; committed defaults = 10/15/20, also used by the Phase 14 full plan. Sources linked. |
| 7 (my part) | `run-bounded-pipeline.sh` lines 123 to 130; A1-r5 `export-manifest.json`; A2-r5 and B2 ended OK (`experiments.md` 2.1, 2.2). Agreed. | `docs/entity-resolution.md` line 1530: one dated note on the existing line. Line count unchanged at 1728. |
| 8 | Read `Counters.scala`, `Rejects.scala`, `DblpMapLogic`, `Records`, `SourceNormalizers`, `GroupResolver`, the five job classes, and the counter and reject calls in `TeamLogic`, `IdentifierJoinLogic` and `BlockingLogic`. Agreed. | `docs/data-lineage.md` 4.3 to 4.7: counter and reject lists rewritten, split into map and reduce, each read from code. `BAD_ID` added, "and others" removed, `NAME_CJK_*` and `CAP_*` expanded, `stats` streams added in 4.2 and 4.5 to 4.7. |

I also corrected one error of mine that the review did not name. Section 4.4 said its counters were "as 4.3 plus", which wrongly included DBLP-only counters.

FILES CREATED: none

FILES MODIFIED:
- docs/architecture.md (250 lines, unchanged)
- docs/data-lineage.md (332 lines, unchanged)
- docs/entity-resolution.md (1 line changed; 1728 lines)

All edits this round were made with the Edit tool. Nothing was staged or committed.

COMMANDS RUN:
- Read-only lookups with Read, `grep`, `sed -n`, `jq`, `find`, `wc`, `git status`, `git diff --stat` and `git ls-files`. Exit 0 except: two zsh glob errors, one `grep` regex error (exit 2), and a few searches with no match.
- `bash scripts/test/test-doc-citations.sh`: PASS, 3 checks.
- `linkcheck.py` (content confirmed first): exit 0, "links 148 bad 0".
- `python3 -I .../wo01c_countercheck.py`: exit 2, file not found, because the Write that would have created it was blocked (see RISKS).

TEST RESULTS: sbt, `scripts/check.sh` and Docker not run (common rules). `test-doc-citations.sh` printed "PASS: 3 checks". That test reads only `infra/terraform/README.md` and the scripts. It does not check line citations of `docs/entity-resolution.md`, so the unchanged line count is the protection there.

VALIDATION RESULTS:
- 148 relative links in architecture.md and data-lineage.md, 0 missing. The new entity-resolution link targets `experiments.md`, which exists.
- No absolute home path, 12-digit number or e-mail-like token in those two pages.
- Every counter of the enum and all 17 reason codes appear in sections 4.2 to 4.7. I compared them by eye, not by script.
- The plan logs and test file I now cite are tracked in git.

ASSUMPTIONS: "deployed" for the alert thresholds means the signed Phase 15 full plan at `a41ad5c` plus its apply. I did not re-read the budget values in the later Phase 15 plans.

RISKS:
- Guard block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh What: documentation-engineer may not write <scratchpad>/wo01c_countercheck.py (outside its owned territory) Why: One artifact class has exactly one owning agent; documentation-engineer owns only: ^(README\.md|docs/(?!(?i:agents\.md$|agent-runs/|incidents/))|reports/final/) Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it." I stopped that path and did not run the check another way.
- Correction to my first report. In that round I created `linkcheck.py` in the same scratchpad through a Bash heredoc, which is the known Bash gap 1A. Today's block shows the fence covers that folder, so that write got past it. I did not know this then, and I reported the script without naming the gap. Review B already notes my `python3 -I` edits of the two pages in that round. This round I ran `linkcheck.py` but did not write it. The human may judge whether the first-round write was acceptable.
- Not changed, outside this order: `docs/entity-resolution.md` 14.4 also says each input object is at most 64 MiB, which Phase 15 superseded (A2-r5 limit 805,306,368 bytes, B2 2,147,483,639).
- `docs/evaluation.md`, `docs/rest-api.md` and `README.md` also show as modified in the tree. Those are not my edits.

MANUAL ACTION REQUIRED: the Mermaid look on GitHub, as before.

BLOCKED-ON OWNER: none for this order. For a scripted counter check, an owner with a writable test area would be test-engineer.

BLOCKED-ON EVIDENCE: none

NEXT GATE: orchestrator check of the diff, then code-reviewer re-review of findings 2, 3, 7 and 8.
