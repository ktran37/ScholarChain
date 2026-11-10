# P5-WO-02 entity-resolution-engineer report (CONDENSED by the orchestrator from the agent's final message; AGENT-RAN claims except where marked)

STATUS: DONE (queue, instructions, label schema/validator, split design). No labels exist; no metrics claimed.

Created: `modules/entity-resolution/README.md`; `src/main/.../entityresolution/review/{TextNorm,SourceRecords,ReviewPairs,Csv,QueueIO,Labels,Split,ReviewCli}.scala`; tests `ReviewQueueSpec`, `LabelsAndSplitSpec`, `TestSupport`; generated `modules/entity-resolution/review-queue/{review-queue.jsonl, review-sheet.csv, labels-template.csv, review-queue-synthetic-excluded.jsonl, review-queue-manifest.json}`. The `given` keyword variable names were renamed and the module formatted.

Agent-claimed: `entityResolution/test` 44 passed; generation run 3 times, sha256 of the 5 outputs identical between consecutive runs; `sbt check` exit 0. ORCH-RAN mid-flight `sbt check`: exit 0 (core 631, adversarial 205, hadoop 219, build 83; the agent reports 44 for entityResolution).

Queue (non-synthetic, distinct, source-traceable): 568 pairs = researcher identity 457 + work resolution 111. Categories (researcher / work): POSITIVE_CANDIDATE 400/96, HARD_NEGATIVE 55/0, AMBIGUITY 53/17, COMMON_NAME 137/0, CJK 0/0, CONFLICTING_IDS 6/15, CROSS_SOURCE_DUPLICATE 414/104. Synthetic ORCID pairs (3) excluded.

Suitability caveat (agent's analysis, orchestrator to verify): the raw count 568 exceeds 200, but about 358 researcher pairs are trivial same-work/same-position exact-name pairs; about 97 researcher pairs and about 32 work pairs are question-bearing. Under the split grouping all pairs collapse into 34 independent components (largest 105 pairs), so held-out sizes will be coarse. There are NO CJK authors or titles in any committed sample (H2 recall unmeasurable on real data) and NO similar-title/different-DOI work hard negatives.

Smallest proposed expansion (needs dataset-engineer plus human approval; not done): (1) a second multi-source DBLP/OpenAlex/Crossref sample incl. common-surname authors; (2) about 150 records with CJK-script author names; (3) about 30 similar-title different-DOI works.

Assumptions: queue built from committed samples directly (no Hadoop import; no MatchCandidate fixtures are committed); representative-source rule DBLP > OpenAlex > Crossref; 60/40 calibration/held-out default, human may change before freeze; title-Jaccard heuristics are queue generators, not match thresholds.
Risks: pairs are highly correlated; names parsed Western-style (spaceless CJK is one token, the H2 gap); reviewer deny-list is a heuristic and cannot prove reviewer identity.
Manual action: human labels a copy of `labels-template.csv` (UNSURE when ambiguous), decides the data expansion, confirms or changes 60/40 and the common-surname list before `freeze-split`.
