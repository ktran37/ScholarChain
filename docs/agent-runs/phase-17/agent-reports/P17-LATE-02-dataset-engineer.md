# P17-LATE-02 dataset-engineer report (assembled by the orchestrator, 2026-11-28)

STATUS: DONE
OWNER: dataset-engineer
WORK ORDER: P17-LATE-02 (`../work-orders/P17-LATE-02-dataset-engineer.md`). Replace the "DRAFT" status value at `datasets/dataset-manifest.yaml:20` with an exact statement of which human record accepted which version, the limits it quotes, and any later changes no record covers; run the dataset validation tests; list README and docs lines that call the manifest DRAFT. Round 2 (orchestrator-authorized): rewrite the line 1 header comment so it no longer contradicts the status value.

FILES CREATED: none.

FILES MODIFIED: `datasets/dataset-manifest.yaml`, line 1 and line 20 only (`git diff --stat`: 2 insertions, 2 deletions). Line 1 now reads `# ScholarChain dataset manifest. Owner: dataset-engineer. Acceptance status: see the top-level status field below.` Line 20 (the `status` value) cites, by path and decision: Phase 03 `human-gate.md` (ACCEPTED, 5 Nov 2026, commit 6e6a5d3) with its limit sentence verbatim, its "Larger DBLP runs, a fifth dataset and real ORCID ingestion require separate scope and cost approval" line and its unticked manifest-URL check; Phase 05 `human-gate-data-expansion.md` ("It authorises nothing for later phases") and Phase 05 `human-gate.md` (ACCEPT WITH CONDITIONS, commit 37bf476; section 8 group C covers `datasets/`: "stage with Phase 5 and accept as a recorded exception"); Phase 15 `human-gate.md` (ACCEPT WITH CONDITIONS, 2026-11-22, commit 294d968), which accepts the commit by scope without naming a dataset-manifest item. It states that `phase-05/human-gate-expanded-manifest.md` approves the entity-resolution review-queue manifest, not this file, and names one gap no human-written record covers: the 2026-11-20 DBLP Range request, the sizing by Hadoop work elements and the 10,500 target for Experiment A, approved in chat only. Dated 2026-11-28 with the work order ID inside the value (the schema has no note field).

COMMANDS RUN: `git log --follow -- datasets/dataset-manifest.yaml` (three commits: 6e6a5d3 Phase 03, 37bf476 Phase 05, 5f9c399 Phase 15; nothing after 5f9c399); `git diff` between them and HEAD; `git merge-base --is-ancestor 5f9c399 294d968` (true); read-only reads of the phase-03, phase-05 and phase-15 gate records and `commit.txt` files; `git grep` for the old string and "DRAFT"; `python3 -I datasets/scripts/validate_manifest.py` (exit 0, rounds 1 and 2); `python3 -I datasets/scripts/validate_manifest.py --xml-checks` (exit 1); `python3 -I datasets/scripts/test_fetch_dblp_range.py` (exit 0); `python3 -I datasets/scripts/test_expansion_commit.py` (exit 1); `grep -n "DRAFT" datasets/dataset-manifest.yaml` (no match).

TEST RESULTS (quoted): `validate_manifest.py` "summary: 25 passed, 0 failed, 0 skipped, 1 not run, 37 NOT-OBSERVED values recorded" (as the README records; the one not run is the XML check). `--xml-checks` "summary: 26 passed, 1 failed, 1 skipped, 0 not run": "PASS [xml] DBLP sample is valid against dblp-2023-06-28.dtd"; "SKIP [xml] pinned ORCID XSD is not in the cache ... (run: python3 -I datasets/scripts/fetch_orcid_xsd.py, which needs network ...)"; "FAIL [skipped] 1 requested check(s) were SKIPPED". `test_fetch_dblp_range.py` "Ran 37 tests in 0.572s / OK". `test_expansion_commit.py` "Ran 13 tests / FAILED (errors=13)", all "FileNotFoundError: ... datasets/.cache/expansion/selection-log.json" (a gitignored cache file not on this machine; the tests do not read the manifest). No test pins the old status string. sbt not run (the manifest tests are Python).

VALIDATION RESULTS: the manifest parses under the validator's restricted YAML subset; every field, sample, schema, evidence, tree, command, bounds and linkage check passes; "DRAFT" no longer appears in the manifest.

ASSUMPTIONS: the date and work order ID go inside the status value (no note field); "approved" appears only in "not approved beyond their scopes" and the chat-approval wording.

RISKS: the Phase 15 gate accepts the manifest changes by commit scope, not by a manifest review (stated in the value). The `--xml-checks` ORCID XSD check and `test_expansion_commit.py` fail offline because the gitignored cache is missing; that predates this change, and restoring it needs a human-approved network fetch. No hook or permission block.

MANUAL ACTION REQUIRED: commit (not done, as instructed); decide whether to restore the dataset cache (network fetch).

BLOCKED-ON OWNER: documentation-engineer: `README.md:445` (D05) "The manifest's status line still says DRAFT" is now wrong. No other README or `docs/**` line (outside `docs/agent-runs/**`) calls the manifest DRAFT (`docs/rest-api.md:3` "Status: DRAFT" is about that document).

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer review of `deduction-fixes`, then the human's approval.

## Round 3 (2026-11-28): code-reviewer findings 1, 3, 4, 5

STATUS: DONE. Line 20 (the `status` value) rewritten; line 1 as in round 2; `git diff --stat` for the file still 2 insertions, 2 deletions. Finding 1: the value and item (4) now name the line 1 header comment. Finding 3: the four chat-only decisions of 2026-11-20 (the DBLP Range request, sizing by Hadoop work elements, the Experiment A target of about 10500 works, and `bias_decision` "Yes, keep them", finding 4) are stated as made in chat with no human-written record before the decision; later human-written records accept their results (`phase-15/human-gate-stage-p15-a.md` and `human-gate-stage-p15-b.md`, signed 2026-11-21, approve uploading the 10500-work and 50000-work prefixes by sha256; the Phase 15 gate states "A has about 10,500 works, B about 50,000" and accepts "dataset skew"); no human-written record approves the Range request itself. Finding 5: the Phase 03 record is noted as written by Codex under the owner's explicit delegation, not asserting a personal signature, with its accepted-commit line listing a7c24ad and 6e6a5d3; Phase 15 coverage is stated as coming from the gate's scope (P15-WO-01 to WO-58), which names no dataset-manifest item.

COMMANDS RUN (each exit 0): read-only reads of `phase-15/human-gate-stage-p15-a.md`, `human-gate-stage-p15-b.md` (first 20 lines), manifest lines 285-292, `phase-03/human-gate.md:150-153`, a grep of `phase-15/human-gate.md` for "10,500" and "dataset skew"; a `python3 -I -` line-20 replacement that asserted the old prefix and no inner double quote or backslash; `python3 -I datasets/scripts/validate_manifest.py`; `git diff --stat`.

TEST RESULTS: "summary: 25 passed, 0 failed, 0 skipped, 1 not run, 37 NOT-OBSERVED values recorded" (exit 0). No hook or permission block.
