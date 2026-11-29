# P17-LATE-04f documentation-engineer: document the bounded real ORCID subset

Issued by the orchestrator on 2026-11-28. Branch `orcid-real-subset`. Prose only; write strictly from recorded evidence.

## Evidence

- `../human-gate-orcid-real-subset.md` (signed 2026-11-28): one bounded anonymous fetch, cache only, local only, deletion by 2026-12-31.
- `../agent-reports/P17-LATE-04a-dataset-engineer.md` (terms, selection: 138 distinct iDs already published in the committed samples), `P17-LATE-04b` (the human ran the fetch once; S-CAP stop at request 64; 63 records kept; 75 not fetched), `P17-LATE-04d` (resume option written and tested, not run: the human skipped r2), `P17-LATE-04c-spark-engineer.md` (local rerun: counters table, interpretation, privacy check).
- `../verification/p17-late-04/` (12 privacy-checked run files).
- `datasets/dataset-manifest.yaml` (`datasets.orcid`, being finished in parallel by dataset-engineer; read it after it settles or cite the reports).

## Required (owner: documentation-engineer; `README.md` top part and `docs/**` except `docs/agents.md`, `docs/agent-runs/**`, `docs/incidents/**`)

1. README Known limitations, "Datasets: two real enrichment sources, not three": rewrite to the new state. Real: OpenAlex, Crossref, and now a bounded real ORCID subset (63 public records fetched anonymously from pub.orcid.org on 2026-11-28 for iDs the committed samples already publish), held in the git-ignored cache only (no profile committed; counts, run manifests and digests committed), processed only in a local rerun of the committed-sample pipeline, not on AWS. The Phase 15 cloud runs used the synthetic ORCID input and were not rerun. No instructor approval of this subset is recorded (the bounded-ORCID ruling was to classmates).
2. README "Where linkage is shown" and D05: add the local real-ORCID rerun result honestly: work IDs in several source records 40 to 45 (5 ORCID DOIs match works in the sample); every other README linkage counter unchanged; no identity resolution of ORCID people (the resolver reads the committed review queue), so researcher and component counts rise (205 to 3,576 researchers) as inflation, not better linkage; blocking candidates 133 to about 1.18 M. D05 stays "partial".
3. `docs/graph-analytics.md` section 13 (the local sample run) and `docs/data-lineage.md` (ORCID source): a short dated note on the real-ORCID local rerun, its run IDs and evidence folder, and the same caveats. Do not rewrite the committed synthetic run's description.
4. Any other line in the README top part or `docs/**` (outside the excluded paths) that says ORCID is synthetic-only or that no real ORCID record is ingested: update it, or list it if unsure.
5. State the cache deletion rule (after the grade is final, no later than 2026-12-31) where the data-handling is described.

Run your link check and `bash scripts/test/test-doc-citations.sh`; paste the output. No sbt, no AWS, no commit. End with the standard report contract with every changed line.
