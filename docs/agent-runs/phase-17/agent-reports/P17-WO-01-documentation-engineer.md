# P17-WO-01 documentation-engineer (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE (both named files are written. The Mermaid diagrams were not rendered; see VALIDATION RESULTS.)

OWNER: documentation-engineer

WORK ORDER: P17-WO-01: write `docs/architecture.md` and `docs/data-lineage.md` from archived evidence.

The work order and `P17-COMMON-rules.md` did not exist when I started. I read them when they appeared, before writing either file, and followed them from then on.

FILES CREATED:
- docs/architecture.md (250 lines, 5 Mermaid diagrams). It covers:
  - the build-time and runtime architecture, the module graph with the G1 difference from `CLAUDE.md`, and the AWS topology
  - the argument for each technology, the IDs and observability, and scaling with what was measured
- docs/data-lineage.md (332 lines, 1 Mermaid diagram). It covers:
  - one traced coauthor edge, from question g11 of E-r2
  - the J01-J09 mapping, with contract tables for the 5 Hadoop jobs plus the export step
  - the Spark contracts, as shared settings plus two tables over jobs 1 to 13
  - entity resolution, stores, evidence, and counts that reconcile for A and B

FILES MODIFIED: none. Nothing was staged or committed.

COMMANDS RUN:
- All were read-only except the two document writes, a few in-place `python3 -I` replacements on those two documents, and a link-check script in the session scratchpad.
- Before the common rules existed I used compound and piped commands.
  - After reading the rules I mostly ran one plain command per call, through Bash and Read. The Grep tool was not available.
  - Several calls were inline or heredoc `python3 -I`.
- Not zero, or returned nothing useful:
  - one `ls` (bad flag)
  - three inline Python scripts (an IndexError and two partial-output errors)
  - several zsh "no matches found" globs
  - `which mmdc`: exit 1
- Replayed and quoted in data-lineage.md, with matching output:
  - `jq` select g11 on the E-r2 `queries.jsonl`: exit 0
  - `jq` provenanceAudit item in `graph-correctness.json`: exit 0
  - `shasum -a 256` of the local DBLP extract: exit 0, `8fbededa…61280`, equal to the A1 manifest
- Other checks, exit 0 unless noted:
  - `jq` on the A1 and B1 Hadoop manifests, the A3 and B3 Spark manifests and combined B
  - `grep -rn setCombinerClass modules/hadoop/src/main`: no match, so no combiner
  - `grep -rn "broadcast(" modules/spark/src/main/scala`: no match
  - `grep` for OpenTelemetry in `project/Dependencies.scala` and `project/Versions.scala`: no match
  - `git ls-files --error-unmatch` on the six cited manifests: all tracked
  - `git status --short` on the two files: both untracked

TEST RESULTS: not run. The common rules forbid sbt, `scripts/check.sh` and Docker builds here. architecture.md cites `docs/agent-runs/phase-17/verification/check-baseline-ad262f3.log` (ALL GATES PASSED, 13 steps).

VALIDATION RESULTS:
- Link check: 141 relative links in the two files, 0 missing targets. No anchors were used, so none needed checking.
- No absolute home path, 12-digit number or e-mail-like token in either file.
- Mermaid was not rendered, because `mmdc` is not installed. A render check on GitHub is needed.
- A and B counts were reconciled by hand from the manifests. Examples: 52,882 + 465,985 = 518,867; 370,176 - 1,408 = 368,768; 10,585 - 32 = 10,553.

ASSUMPTIONS:
1. The local P0 replay stands in for A1-r5 at record level. It has the same Hadoop run ID, and evaluation.md reports 81 of 82 compared rows equal. data-lineage.md labels it local. The P0 files are gitignored and cited by sha256.
2. The A3-r5 and B3 run manifests and the A1-r5 and B1 job counters are the current contract evidence.
3. Reducer, partition and prefix values describe the A and B runs.

RISKS:
- No guard block was hit on any command I ran.
- Discrepancies found between documents or evidence. The first four are stated in the new pages; none was corrected in another file:
  - `docs/entity-resolution.md` section 14.4 says nothing stages the Phase 4 export. Phase 15 superseded that.
  - `CLAUDE.md` says `services -> core, rag`; `build.sbt` adds `storage` and `entityResolution` (G1).
  - A's manifest reads its inputs from the artifact bucket's `bounded-run/` prefix, not the `raw/` zone in the key layout. data-lineage.md says the same of B, from the manifests and run log, but I read only A's `sourceInputs`.
  - B1 shows 47,705 accepted against 47,704 works. The manifest does not say which record differs. How the 421 `MERGED_WORK_NON_REPRESENTATIVE_RECORD` drops split between works and authorships is also not recorded.
  - `infra/terraform/README.md` still says deployed auth is not implemented; Phases 14 and 15 queried the live service. I did not repeat that sentence.
- No test whose name mentions multiline titles was found. README "Detailed Hadoop requirements" asks for one, and data-lineage.md says so. It may be covered under another name.
- Trace IDs stop at the HTTP layer. The `rag` module holds none, so this is correlation by query ID, not distributed tracing.

MANUAL ACTION REQUIRED: look at the six Mermaid diagrams once on GitHub.

BLOCKED-ON OWNER: none for this work order. Optional follow-ups:
- test-engineer or hadoop-engineer: point to, or add, a multiline-title test.
- documentation-engineer: refresh `docs/entity-resolution.md` section 14.4 (not in this work order).
- infra-engineer: the stale auth row in `infra/terraform/README.md`.

BLOCKED-ON EVIDENCE:
- Deployed DynamoDB and Neptune contents for the traced edge no longer exist (stack destroyed). The trace rests on the archived E-r2 response and the local replay.
- Nothing else was left unsupported. Values without evidence are written "not recorded" or "not implemented".

NEXT GATE: link check, command replay and evidence review by the orchestrator, then code-reviewer (P17-WO-08) and the human.
