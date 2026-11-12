# Code review round 3: P7-WO-01b (HAS_TOPIC, AFFILIATED_WITH, AffiliationEdge)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE.** Nothing blocks P7-WO-01b. 4 LOW and 4 NIT, mostly for downstream orders.

## Checks

1. Layouts correct: system columns NeptuneCsv.scala:150; types on the captured list (p7-wo-00-service-limits.md:41); empty optionals (:70). Source in `hasTopicEdgeId` is right (WorkTopicLink key `(workId, topicId, provenance.sourceDataset)`, WorkModel.scala:172-174; graphEdgeId sorts and de-duplicates, StableIds.scala:380; no key collision). Pointer in the AFFILIATED_WITH ID is sound (AuthorEnrichment validator makes affiliations and institutionIds distinct, Validator.scala:575-582; test GraphEdgeLayoutsSpec.scala:228). Pointer unambiguous (Percent.scala:13-23). Edge type directed (Enums.scala:115). Cross-field checks NeptuneCsv.scala:809-828, :830-896, :792-800, :1231-1242. Nothing invented (AffiliationModel.scala:35-36, :69-73, :170-188).
2. AffiliationEdge: validator AffiliationModel.scala:193-234 (provenance :233); byte-for-byte round-trip for all three bases (GraphEdgeLayoutsSpec.scala:97-111); unknown basis refused (:243-253). In `graphEdges` and `allKnown`, not `all` (SchemaVersions.scala:173, :186-187; `all` = 23, :263). Hadoop folds only `all` (PipelineDriver.scala:148); Spark run IDs from input and config digests only (Pipeline.scala:38-49, :76-81). Existing manifests validate.
3. Round-2 finding 1 closed; **the `>= 0` deviation is correct.** Work authorCount column is `w.authors.size` (NeptuneCsv.scala:436); WorkRecord validator sets no minimum (Validator.scala:236-270). The `>= 1` rule quoted in round 2 belongs to `PublicationTeam.authorCount` (Validator.scala:327), which has no layout; the round-2 wording was wrong. No human decision needed. Ranges at NeptuneCsv.scala:678-710 (tests GraphEdgeLayoutsSpec.scala:497-542). `private[core]` on ArxivRe and CountryRe (Validator.scala:162, :168) is core-only.
4. Round-2 finding 2 closed: NeptuneCsv.scala:341-342 (doc :92-93); test GraphEdgeLayoutsSpec.scala:546-570; mutation R1(a) caught (mutation-r1.log:102-110).
5. Upstream guidance accurate but incomplete (finding 1): export streams exist (hadoop README.md:355-360, :49-50; Inputs.scala:136); CanonicalTablesJob.scala:515 writes `Vector.empty`.
6. 17 tests with exact `(code, path)` negatives; R1, R4, R5 logs opened and match; independent hash reproduces `ge-v1:cc7a0ed6...`; check started after last edit, `SBT_CHECK_EXIT=0`. Only modules/core changed. Logs written under modules/core/target/ stay in the agent's territory; the blocked scratchpad write was not retried in another form; the guard was not worked around.

## Findings

1. **LOW.** Enrichment-to-researcher join undefined; edges missed silently. CanonicalTablesJob.scala:501-505 fills `externalIds` only from the canonical ID's own namespace, so a join on `externalIds("openalex")` reaches only `openalex:A...` researchers; `orcid:`, `s2author:`, `scid-v1` lose affiliations. Enrichment institution IDs may differ from exported Institution node IDs (e.g. `ror:`). Spark should count unjoined enrichments and unmatched institutions and write drop records. Owner: orchestrator (rule in P7-WO-02; human if it affects identity), spark-engineer.
2. **LOW.** HAS_TOPIC accepts source `derived` (NeptuneCsv.scala:692-694; Validator.scala:121-124): re-keyed links with derived provenance share one `:ID`; Neptune keeps one at random. Fix: keep original `sourceDataset` when re-keying; de-duplicate. Owner: spark-engineer; optionally domain-engineer refuses DERIVED as AffiliationModel.scala:133-134 does.
3. **LOW.** AFFILIATED_WITH evidence pointer resolves nowhere (AffiliationModel.scala:95-108); no loaded table is keyed by `author-enrichment/<source>/<id>`. Owner: orchestrator (P7-WO-02, P7-WO-05).
4. **LOW.** Year semantics: NeptuneCsv.scala:292-298 suggests range filters, but `years` lists observed years, not an interval; several edges per pair by design, so counts need DISTINCT. Owner: rag-engineer, documentation-engineer (P7-WO-07); domain-engineer may reword.
5. **NIT.** `CanonicalResearcher.affiliationIds` has no distinct rule (Validator.scala:301): future duplicate RESEARCHER_RECORD rows share an `:ID`. Owner: spark-engineer.
6. **NIT.** Stale scaladoc SparkManifestModel.scala:674 (lists 8 layouts, now 10). Owner: domain-engineer.
7. **NIT.** Bool value rule and comma-joined `years` not captured. Owner: orchestrator. **Closed:** addendum 2 of `verification/p7-wo-00-service-limits.md`.
8. **NIT.** No hash ties copied logs to originals. Owner: orchestrator. **Closed:** `verification/p7-wo-01b-hashes.md` (all 15 copies byte-identical; the 4 core files equal baseline.sha256).

Still open, routed elsewhere: round-1 finding 7 (spark-engineer, P7-WO-02), finding 8 (orchestrator, P7-WO-06).

## Blocks (verbatim; not rephrased)

- "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 status --short"
- "command not on the code-reviewer read-only allowlist: grep -rn -e "WorkTopicLink" -e "AuthorEnrichment" -e "AuthorAffiliation" -e "affiliationIds" .../WorkModel.scala ..."
- "compound, substituting, redirecting, or escaping command for code-reviewer" (twice; reissued without the backslash)
- "git option that writes files, runs external programs, or reads outside the repository: git diff --no-index --stat /dev/null /dev/null" (reviewer's own error; not retried)
