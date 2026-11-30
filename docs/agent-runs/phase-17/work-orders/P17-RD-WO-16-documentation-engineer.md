# P17-RD-WO-16 documentation-engineer: three final-report gaps

Orchestrator work order, 2026-11-30. Owner: `documentation-engineer`. File: `reports/final/final-report.md` only.

Decision (the human, in chat, 2026-11-30): "Yes, fix all three", after the orchestrator checked the report against the course "Final report structure" (`docs/course-assignment.md`). All 25 sections exist; these three content gaps remain.

## 1. Section 7: large teams (stale after P04-LATE-01)

Line 170 says "Oversized teams and blocks become overflow records with no pairs emitted." Late fix P04-LATE-01 (commit `0571b51`, 2026-11-28) changed the team rule. Read the evidence and state exactly what it shows: `modules/hadoop/README.md` (the `large-team-pairs` output and the overflow fields), `docs/agent-runs/phase-04/human-gate-late-fix-large-team-pairs.md`, `docs/agent-runs/phase-04/agent-reports/P04-LATE-01-hadoop-engineer.md` (or wherever the late reports are), and `git show 0571b51`. Facts in the commit message: for a team above `maxTeamSize` (default 100) the team-pair job also writes all n(n-1)/2 canonical pairs to `team-pair/large-team-pairs`, streamed, up to 10,000 members; above that only the overflow record is written and `LARGE_TEAM_PAIRS_SKIPPED` is counted; `pair-candidates`, the export and Spark are unchanged. Say where it was shown (tests, local) and that the AWS runs A and B and their counters predate it, if the evidence says so. Blocks keep their own rule; do not change what is said about blocks unless the evidence says it changed.

## 2. Section 3 and the summary row: the real ORCID subset

The report says ORCID is "three synthetic records only" and never mentions P17-LATE-04. Add, consistent with `README.md` (Known limitations, the dataset and linkage bullets, and Deliverable index row D05) and `datasets/dataset-manifest.yaml` `datasets.orcid.subset_rule.integrated_run`: four datasets in the manifest and pipeline (DBLP plus OpenAlex, Crossref, ORCID); ORCID synthetic and linking to nothing in the committed samples and every AWS run; a bounded real subset of 63 public records (2026-11-28, git-ignored cache only, deleted by 2026-12-31) used in one local rerun only (work IDs in several source records 40 to 45; ORCID people not identity-resolved, so researcher growth is inflation; no instructor approval recorded). Keep "No" in the summary row "Were three real enrichment datasets linked?"; add the subset in one clause. Update the section 3 dataset table row for ORCID likewise.

## 3. "Why each major technology"

The course says "The report must explain why each major technology is used." The report gives reasons for Hadoop (7), Spark (9), the four stores (10), the model (12) and Terraform (14), but not for EMR, Fargate (ECS), SQS, Step Functions, or the choice of Claude Haiku 5.5 and Voyage. Add a short paragraph or compact table in the most fitting section (section 4 or 13, your call) giving each one's reason and cost or limit, taken from `docs/architecture.md` section 5 ("Why each technology"), with a citation to it. No new claim beyond that table and its sources.

## Rules

Edit tool only. No other file. Link check over the report (0 bad, inline `python3 -I`, no file written). Do not commit. End with the report contract and the old and new text of each change.
