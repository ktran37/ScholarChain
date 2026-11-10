Written for: the human architect (approver). Decision packet with verified documentation facts, not a record.

# Phase 5 gold set: documentation-only verification and consolidated recommendation — DRAFT — NOT APPROVED

Prepared 2026-11-08 (sandbox clock, UTC 04:51; the clock is not externally verified). Supersedes the option list in `PREPARED-gold-set-proposal-2026-11-08.md` for the verification questions; that file remains the record of the options.

Scope of this work: read public documentation, license pages and papers only. No dataset file was downloaded. No account, payment, cloud call or code change. Fetched pages were saved outside the repository (scratchpad `docs/`) with SHA-256 values in section 8.

Gate status: UNMET. Not changed, not reduced, not signed. Phase 5 is NOT accepted.

## 1. Bottom line

- No candidate has been verified as suitable under our current approvals. Verified facts show the investigated sources can be made suitable only with further steps, each needing your approval.
- The strongest researcher-identity candidate is WhoIsWho (human annotation is described in detail), but its data license is not stated in the materials I could read, and the official download route is a third-party Baidu link with a password.
- The strongest work-resolution candidate is the Leipzig DBLP-ACM file set (small, official, CC licensed). Its manual-verification method is not stated in the paper text I could read, and it is a new source.
- Human-reviewed entity clusters CAN yield pair labels, but only with an explicit amendment that states it. Pairs derived from clusters are not pairs an annotator reviewed (see section 4).
- Two items I could not verify because the sites block automated reads: DBLP's license page, and the Medline JAMIA paper (PMC and PubMed). These are "not verified yet", not "unsuitable".

## 2. Verified facts by candidate

### 2a. WhoIsWho / OAG-Bench (AMiner), researcher identity
Sources read: `THUDM/WhoIsWho` README (saved), arXiv 2302.11848 (KDD 2023) full text (saved), `zfjsail/OAG-Bench` README and LICENSE (saved).

Verified:
- Annotation process: "10+ professional annotators were employed ... each of them spending about 24 working months" (paper, section 1). Annotators "label paper-author affiliations under a single name"; "annotators label all the papers of authors under the same name together"; each annotator must retain at least 80% of an author's papers (Clean, Validate, Add and Split/Merge steps, Table 1).
- Majority voting over three annotators for operations; the paper also states "each paper is examined by at least 10 skilled annotators" (section 2.1.2). This is the authors' claim; I did not verify it.
- Accuracy check: 1,000 randomly sampled papers, each verified by three annotators with majority voting (paper, accuracy section).
- Real NIL cases are manually labeled (paper, RND section).
- Seed data: AMiner author profiles filtered by H-index (at least 5). Profiles may be self-maintained by authors. Noise is reduced by filtering, not eliminated.
- Scale: over 1,000 names, 70,000 authors, 1,000,000 papers.
- Label unit: paper-to-author assignment under a name (clusters). Pair labels follow from cluster membership, not from a per-pair decision.
- Identifiers: AMiner author IDs and paper IDs. Adapter required.
- Licence: the OAG-Bench LICENSE is MIT (copyright Fanjin Zhang); this covers the OAG-Bench code. The WhoIsWho LICENSE file returns 404 (not present). The WhoIsWho README states no data license. UNVERIFIED for the dataset.
- Access: the README gives Baidu pan links with passwords for NA_Demo (a small subset "based on WhoIsWho v3") and for full v3 data; the toolkit has `download_data`. The NA_Demo file's exact size and sha256 are not stated.
- Official subset: NA_Demo is described as the representative small subset. Its hosting is a third-party consumer file service, which is not an approved source under the current expansion record.

Assessment: strong human annotation description. Not verified suitable: license unknown, hosting unofficial for the subset, and the labels are cluster-level.

### 2b. S2AND (Semantic Scholar), researcher identity
Sources read: `allenai/S2AND` README and `docs/data.md` (saved), `LICENSE` (saved), arXiv 2103.07534 full text (saved).

Verified:
- Eight constituent datasets, each with its own curation. Per the paper: Aminer (manually disambiguated); ArnetMiner (manually disambiguated by affiliations, emails and webpages); INSPIRE (records claimed by authors; "verified automatically based on persistent identifiers or manually by professional curators"; about 13% claimed); KISTI (DBLP mentions manually disambiguated using web search); Medline (randomly sampled; pairwise classification only, no full clusters); PubMed (first-author records, annotated by identifying each author's publication list via web search); QIAN (union, manually de-duplicated and corrected); SCAD-zbMATH (community-curated).
- Alignment to Semantic Scholar is semi-automatic, with manual checks on samples. Where two datasets disagree on a pair, the pair is excluded.
- Dataset license per the repo README: "The released dataset is under ODC-BY." Package metadata is MIT; root LICENSE is CC-BY-4.0. Read from the repo README (saved). The dataset-level ODC-BY text itself is not in the repo files I could read (`LICENSE-DATA.md` returns 404).
- Access: anonymous AWS S3 sync (`aws s3 sync --no-sign-request`). Arrow release about 10.1 GiB; legacy JSON/pickle release about 55.5 GiB. Per-dataset prefixes are not confirmed; checking them would need a read of the bucket listing (a cloud request), which needs your authorization.
- Identifiers: Semantic Scholar paper and author IDs. Adapter required.

Assessment: identity-only; mixed provenance (some manual, some automatic, some cluster-level); AWS sync is an AWS action that the Phase 5 expansion record forbids; size is far above the 10 MB download cap. Not verified suitable.

### 2c. Medline pairwise gold standard (Vishnyakova et al., JAMIA 2019), researcher identity
Sources read: `amorgani/AND` README (saved) and GPL-3 LICENSE (saved). The JAMIA paper could not be read: PMC and PubMed returned a browser challenge page (saved, not used). The arXiv record found is LAGOS-AND (a different dataset; see 2e).

Verified:
- Repository files: `1500_pairs_train.csv` and `400_pairs_test.csv`. Pairs of MEDLINE publications sharing an author with the same last name and first initial. Field "Authorship": YES (same person) or NO. Total 1,900 pairs. The README cites the JAMIA paper (doi 10.1093/jamia/ocz028).
- The S2AND paper describes Medline as "randomly sampled Medline publications ... pairwise classification dataset" (S2AND paper, dataset list).
- License: the repository's LICENSE is GPL-3.0 (applies to the code). The README states no data license. UNVERIFIED for the data.
- The annotation method (who labeled, how, agreement) is not verified: the primary paper was not readable.

Assessment: a pairwise researcher-identity set of the right type and size (1,900 pairs), with labels in the right format. Not verified suitable until the paper's annotation method and the data license are read. This is the most promising identity candidate if those two checks pass.

### 2d. Leipzig DBLP-ACM and DBLP-Scholar (Köpcke, Thor, Rahm), work resolution
Sources read: the Leipzig benchmark page (saved) and the PVLDB 2010 paper, `vol3/E04.pdf` (saved; text extracted locally from the PDF stream, so tables are partly garbled).

Verified:
- Benchmark page: "Please refer to the papers to see how we determined the perfect mapping." DBLP-ACM: 2,614 + 2,294 entities, 2,224 matches. DBLP-Scholar: 2,616 + 64,263 entities, 5,347 matches. Each zip has two entity CSVs and one perfect-mapping CSV.
- License on the page: "made available ... under the Creative Commons license", with a credit request (VLDB 2010 paper). The page also links CC BY 4.0. The dataset-specific version is not stated, so CC BY 4.0 is probable, not confirmed.
- Manual verification: the paper says of DBLP-Scholar's Scholar side: "The perfect match result was determined manually." The paper's e-commerce text says the perfect match was built from UPC codes. For DBLP-ACM I did not find the method in the text I could read. UNVERIFIED for DBLP-ACM.
- The Scholar records came from "numerous queries on the publication title and venue names" to a web search service. Terms for that data source were not checked. Risk to flag, not verified.
- Work-level only. No researcher identity.
- Labels predate our work-version convention; the paper does not address corrections, comments or replies.
- Size of the zip files: not stated.
- Identifiers: no DOIs stated for every record. Adapter required.

Assessment: a credible work-resolution file set with a clear license page, but the DBLP-ACM manual-verification claim is not verified, the source is new (outside the three approved Phase 5 sources), and it does not cover researcher identity.

### 2e. LAGOS-AND (arXiv 2104.01821), excluded
Abstract (read from arXiv): built "automatically ... by leveraging the authoritative academic resources, ORCID and DOI". Identifier-derived. Excluded under your instruction.

### 2f. Crossref and Retraction Watch (notice relationships; not a gold set)
- Crossref metadata: "All Crossref metadata is open and available for reuse without restriction." (Crossref metadata-retrieval page, saved.) This supports source traceability for our existing samples.
- Retraction Watch Database: Crossref says it acquired the database and "will make it completely open and freely available" (RW page, saved). No license text was found on the RW page or on Crossref's RW page. The RW page states the notices are collected by Retraction Watch and that many were not reported by members. UNVERIFIED license.
- Use: source evidence for notice/original relationships (as in the M1 record). Not match labels.

### 2g. DBLP license (already on record in the repo)
- The repo manifest records DBLP as CC0 1.0, with ODC-BY 1.0 as a secondary statement (`datasets/dataset-manifest.yaml`, `datasets.dblp.license`). The DBLP FAQ page returned a bot challenge when I tried to read it (saved, not used). The existing manifest entry stands; it is not re-verified here.

## 3. Coverage by task

| Candidate | Researcher identity | Work resolution | Pair count (per public description) | Human annotation described | License verified |
|---|---|---|---|---|---|
| WhoIsWho | Yes (cluster labels) | No | 1,000+ names, 1,000,000+ papers | Yes (detailed) | No |
| S2AND | Yes (cluster labels; Medline pairwise) | No | 8 datasets; large | Mixed | Partial (ODC-BY per repo README) |
| Medline gold (1,900 pairs) | Yes (pairwise) | No | 1,500 train + 400 test | Not verified | No |
| DBLP-ACM / DBLP-Scholar | No | Yes (pairwise) | 2,224 / 5,347 matches | Scholar side yes; ACM not stated | Partial (CC, version not stated) |
| Retraction Watch | No (notice relations) | Partial (not match labels) | — | Curated | No |

No single candidate covers both tasks. The gate counts 200 pairs in total and reports each task separately, so two sources would be needed to cover both tasks, or the gate would be reported with one task empty.

## 4. Can human-reviewed clusters yield pair labels? Does this need an amendment?

Technical answer: yes. Two records in the same human-annotated cluster give MATCH; records in different clusters under the same name give NON_MATCH. This is how WhoIsWho and S2AND are evaluated.

Gate answer: it needs an explicit amendment, for four reasons.
1. The gate says "manually reviewed candidate pairs" and "manually reviewed entity-match examples". A cluster-derived label is a tool-computed consequence of a human cluster decision. No annotator reviewed that pair.
2. Your own standard (2026-11-07 decision): approval of a policy is not individual pair review. Cluster-derived labels are a similar case unless the amendment says otherwise.
3. The gate says "candidate pairs". External pairs are not from our candidate generation. They need our resolver's candidate path run over those records, or a stated amendment that treats them as evaluation examples.
4. Traceability: each pair needs source record IDs, the cluster ID, the annotation version, and the rule that derives the label.

So: a narrowly scoped amendment (text in `PREPARED-gold-set-amendment-cluster-derived-2026-11-08.md`) would be needed before any cluster-derived pairs could count. It does not reduce the 200-pair count.

## 5. Acquisition limits and approvals needed

Current approvals (`human-gate-data-expansion.md`, Crossref retry record, decisions of 2026-11-07 and 2026-11-08) cover only DBLP, OpenAlex and Crossref, with a 10,000,000-byte download cap and anonymous public endpoints only. They forbid AWS actions, new sources, and any further network acquisition without a new record.

| Candidate | Needs for acquisition | Limit issue |
|---|---|---|
| WhoIsWho | License verification; official download source; a bounded subset | Baidu hosting with password; new source; size of full v3 |
| S2AND | License verification; per-dataset subset availability; adapter | AWS sync is an AWS action; Arrow 10.1 GiB vs 10 MB cap; new source |
| Medline gold | Paper's annotation method; data license | New source; file size small (not stated) |
| DBLP-ACM | Manual-verification method; CC version; adapter | New source; file size not stated; Scholar side has scraping-terms risk |

## 6. Work-version convention and leakage-safe evaluation

- Work-version convention (README, Phase 5): corrections, comments, replies and separate parts are NON_MATCH; ambiguous cases UNSURE. None of the external candidates applies this convention. The Leipzig labels predate it; WhoIsWho and S2AND cover researchers only; Medline is researcher-only.
- Leakage: the existing `entity-work-grouped-split/6` (60/40, grouped by independent component, seed unchanged) would be applied to any new set. For cluster-derived labels, group by cluster. Check for overlap with the 666-pair expansion and the frozen 200-pair batch before splitting. No threshold may be tuned on held-out labels.

## 7. Consolidated recommendation (choose one)

Verified finding: no investigated option is verified suitable under current approvals. The investigated options cannot be made suitable within current approvals; each requires a new approval, and some require checks I could not complete from documentation alone.

Option R1 (recommended next step): human-assisted license and method check, then decide.
- You open three pages in a browser (the site blocked automated reads): (i) the DBLP license FAQ (`dblp.org`, license of DBLP data); (ii) the Medline JAMIA paper, section on the gold standard (doi 10.1093/jamia/ocz028); (iii) any data-use terms for WhoIsWho, from `github.com/THUDM/WhoIsWho` (file list and any LICENSE or terms file), `whoiswho.biendata.xyz`, or the AMiner data page. Each takes a few minutes.
- Cost: none. No acquisition.
- Then I will write a single approval packet for the one candidate that passes, with exact scope, byte limits, the cluster-derived amendment if needed, and the adapter plan.

Option R2: approve the Medline pairwise gold standard as the first candidate, subject to R1 checks (i) and (ii) passing. Scope would be the two CSV files (1,900 pairs), one GitHub download from a named URL, byte limits, and the annotation-method record. Gate effect: researcher identity only; work resolution remains unmet.

Option R3: approve the DBLP-ACM work file set as the work-resolution candidate, subject to a check of the manual-verification method and the CC version. Scope: two entity CSVs and one mapping CSV from the Leipzig page. Gate effect: work resolution only.

Option R4: amendment now (defer or reduce the gate). Not recommended yet: you asked not to take this step until the verification is complete.

## 8. Unsupported quality claims (listed explicitly; all remain UNSUPPORTED until labels exist)

- Precision, recall and F1 against human labels, reported separately for researcher identity and work resolution.
- Confusion matrices by task and by match path (exact ID, deterministic bibliographic, probabilistic, LLM-adjudicated).
- Error analysis: at least 10 false positives and 10 false negatives on labels.
- Threshold sensitivity on labels.
- Calibration and held-out results on labels (the split exists; no labeled results do).
- Human-reviewed negative count: zero.
- CJK and hard-negative coverage targets: CJK is 0 in both tasks in the frozen batch.
- Real-model LLM adjudication metrics: NOT RUN.
- Cross-dataset generalization: no external labels evaluated.
- Work-version convention compliance of any external labels: not tested.
- External-label quality: not assessed, because no external label has been checked against our convention.

## 9. Engineering status versus acceptance

- Engineering: `sbt check` round 46 exit 0 on the current tree (per the 2026-11-08 packet, evidence `docs/agent-runs/phase-05/verification/round46-orchestrator-sbt-check.txt`). Not re-run here: no code changed in this step.
- Evaluation: deferred or unmet, depending on the option chosen. Engineering complete with the evaluation gate open is a different status from full Phase 5 acceptance. Phase 5 acceptance is NOT granted by this packet.

## 10. Source record (saved outside the repository; not committed)

Folder: scratchpad `docs/` under the session scratchpad (not in the repository). Retrieval: UTC 2026-11-08 ~04:50 (sandbox clock).

| File | Source | SHA-256 (first 16 hex) |
|---|---|---|
| s2and/README.md | github.com/allenai/S2AND README | f1cc97d1d741d332 |
| s2and-lic/LICENSE | github.com/allenai/S2AND LICENSE | ee8790799bd0e807 |
| s2and/data.md | github.com/allenai/S2AND docs/data.md | 6ba6f975bc925775 |
| s2and/paper.pdf | arXiv 2103.07534 PDF | fb8528da8901302e |
| s2and/paper.html | arXiv 2103.07534 HTML | 4f6bfdc2455e42d4 |
| whoiswho/README.md | github.com/THUDM/WhoIsWho README | 53ab1fb15eff143e |
| whoiswho/paper.pdf | arXiv 2302.11848 PDF | 477d453085c4375e |
| whoiswho/paper.html | arXiv 2302.11848 HTML | e976763b04935ae7 |
| oag/README.md | github.com/zfjsail/OAG-Bench README | d36b5af33b4ceb6e |
| oag/LICENSE | github.com/zfjsail/OAG-Bench LICENSE (MIT) | dce6928a83ae3eef |
| leipzig/page.html | dbs.uni-leipzig.de benchmark page | 3516d9cc1d039854 |
| leipzig/vldb2010.pdf | vldb.org PVLDB vol 3 E04 | 1524332423798f3d |
| crossref/metadata-plus.html | crossref.org Metadata Plus | 4a66d04186438ab6 |
| crossref/metadata-retrieval.html | crossref.org metadata retrieval | 58d1f5cc72b6cd58 |
| crossref/tips.html | crossref.org REST API tips | 2264edfc758fb789 |
| rw/page.html | retractionwatch.com database page | 5f18e481fd85611f |
| rw/crossref-rw.html | crossref.org Retraction Watch page | e518a6442dd6d9e7 |
| medline/readme.md | github.com/amorgani/AND README | 2d78b0aec856b2b6 |
| medline/LICENSE | github.com/amorgani/AND LICENSE (GPL-3.0) | 3972dc9744f6499f |
| medline/arxiv.html | arXiv 2104.01821 (LAGOS-AND) abstract page | e214cbf936333398 |

Not used (blocked by a challenge page, not bypassed): DBLP license FAQ (HTTP 202), PMC and PubMed for the Medline paper (challenge), WhoIsWho LICENSE (HTTP 404), S2AND LICENSE-DATA.md (HTTP 404).

## 11. Decision requested

Choose one (the orchestrator will not act on a choice until you pick it):

- [ ] R1 (recommended): you complete the three browser checks; then I prepare one candidate approval packet.
- [ ] R2: approve Medline pairwise gold as the first candidate, conditional on R1 checks (i) and (ii).
- [ ] R3: approve the Leipzig DBLP-ACM set as the work-resolution candidate, conditional on the manual-verification check.
- [ ] R4: amendment now (not recommended yet).

Name: ______  Date: ______  Signature: ______ (human only; not filled by the orchestrator)
