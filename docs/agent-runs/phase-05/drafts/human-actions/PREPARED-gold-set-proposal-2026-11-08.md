Written for: the human architect (approver). Decision packet, not a record.

# Phase 5 gold-set proposal: 200 human-reviewed pairs — DRAFT — NOT APPROVED

Status: prepared by the orchestrator. Nothing here authorizes labels, a download, a commit, a cost, a batch freeze, or any claim that the Phase 5 evaluation gate is met. Phase 5 is NOT accepted. No data was downloaded for this packet; the external facts below come from public web search results, and every item marked UNVERIFIED still needs a primary-source read before anyone relies on it.

## 1. The requirement (exact text)

README.md, "Required dataset scope": "At least 200 manually reviewed entity-match examples in the evaluation gold set."

README.md, Phase 5 evaluation requirements: "At least 200 manually reviewed candidate pairs." Phase 5 gate: "Gold labels are human-reviewed." and "Evaluation examples are traceable to source records."

Human decision on 2026-11-08 (`docs/agent-runs/phase-05/human-decisions-2026-11-07.md`): the human will NOT label a CSV and does NOT supply 200 labels. Policy approval is not human review of individual pairs. Blanket approval is not individual pair review.

## 2. What exists in the repository today (checked 2026-11-07)

| Set | Pairs | RESEARCHER_IDENTITY | WORK_RESOLUTION | Human-reviewed labels | Notes |
|---|---|---|---|---|---|
| `modules/entity-resolution/review-queue/review-queue.jsonl` | 568 | 457 | 111 | 0 (all `UNREVIEWED`, reviewer empty) | Source of the frozen 200-pair batch |
| Frozen batch `batch-manifest.json` | 200 | 173 | 27 | 0 | 34 independent components; CJK 0 in both tasks |
| `modules/entity-resolution/review-queue-expanded-v1/review-queue.jsonl` | 666 | 541 | 125 | 0 (all `UNREVIEWED`) | Expansion from approved Crossref, OpenAlex, DBLP samples; not frozen as a batch |
| Label templates | 0 filled | — | — | 0 | `labels-template.csv` and `batch-labels-template.csv` are empty |

Synthetic and fixture rows are excluded by the tool (3 per queue). `countsTowardTarget` is True for all rows, but that field counts candidates, not human labels.

Human-reviewed negatives: 0. Distinct usable pairs with human-review evidence: 0.

Conclusion: the repository holds candidate pairs and provenance. It holds no human judgments. The gate is unmet.

## 3. Official external sources checked (public search results only)

Labeled as: VERIFIED (confirmed in a source's own text), PARTIAL (some claims confirmed), UNVERIFIED (not confirmed from a primary source).

### 3a. S2AND (Semantic Scholar AND benchmark), researcher identity
- Source: arXiv 2103.07534 (JCDL 2021); code repo `allenai/S2AND` and IESL fork; PyPI `s2and`.
- License: code Apache 2.0; dataset ODC-BY (per the IESL README). PARTIAL. The ODC-BY attribution terms still need a read from the dataset's own license file.
- Labeling provenance: the paper says it unions eight AND datasets. Some constituents were manually disambiguated (Aminer/ArnetMiner; KISTI via manual web search; QIAN manually de-duplicated and corrected); SCAD-zbMATH is community-curated; Medline is pairwise only with no full clusters. Where two constituents disagreed, the paper excludes the pair, citing manual inspection. PARTIAL. Per-pair human review is NOT established for every pair.
- Size: PyPI page states about 10.1 GiB; an older README states 50.4 GiB. CONFLICTING. Either way, orders of magnitude above the 10,000,000-byte download cap in the approved expansion record.
- Identifiers: Semantic Scholar author and paper IDs. Not our `ResearcherId`/source-record keys; an adapter is required.

### 3b. WhoIsWho / OAG-Bench (AMiner, THUDM), researcher identity
- Source: arXiv 2302.11848 (KDD 2023); `THUDM/WhoIsWho`; `zfjsail/OAG-Bench`; `aminer.cn/data`.
- Labeling: described as labels built through an interactive annotation process over paper-author affiliations under ambiguous names. PARTIAL: "human" is described, per-pair review evidence is not confirmed.
- License: UNVERIFIED. Search did not surface a data license for WhoIsWho or OAG-Bench.
- Scale: 1,000+ names, 70,000+ authors, 1,000,000+ papers (per the paper). Large; would need a bounded subset.
- Language and identifiers: Chinese-language platform terms likely apply; identifiers are AMiner author IDs, requiring an adapter.

### 3c. DBLP-ACM and DBLP-Scholar (Leipzig database group), work resolution
- Source: `dbs.uni-leipzig.de` benchmark pages; Köpcke, Thor, Rahm, PVLDB 3(1), 2010 (`vldb.org/pvldb/vol3/E04.pdf`); openICPSR mirror of DBLP-ACM.
- Labeling: the site says the "perfect mapping" is documented in the papers. The search did not confirm how the mapping was built or verified. UNVERIFIED for manual review.
- License: described as Creative Commons, variant not confirmed. PARTIAL.
- Sizes: DBLP-ACM 2,614 + 2,294 records, 2,224 matches. DBLP-Scholar 2,616 + 64,263 records, 5,347 matches. Confirmed by a 2026 arXiv paper's table, not from the primary source.
- Limits: work-level only (no researcher identity task). Old (2003-era) bibliographic records. A 2023 critique (Papadakis et al.) argues these are easy tasks. The labels were made under a different work-version convention, so they cannot be assumed to follow ours (correction, comment and reply handling).
- Identifiers: no DOI guarantee for every record; adapter required.

### 3d. Retraction Watch database (now owned by Crossref)
- Use: human-curated notices (retractions, corrections, expressions of concern). Could support the notice/original relationship evidence in the M1 record.
- Not a gold set: it labels retractions, not match decisions between two records.
- License: CONFLICTING. A EurekAlert caption says CC0; CASRAI lists CC BY 4.0; a commentator says the final terms were awaited. Crossref's own terms must be read. UNVERIFIED.

### 3e. Excluded by instruction
- ORCID-derived labels (for example, Kim and Owen-Smith; LAGOS-AND): labels are identifier-derived, not human-reviewed. Not usable as human review.
- OpenAlex, Crossref, DBLP-derived links: identifier-derived. Not human review.
- Any AI-generated label: not human review.

## 4. Assessment against the requirement

| Criterion | S2AND | WhoIsWho/OAG-Bench | DBLP-ACM / DBLP-Scholar | Retraction Watch |
|---|---|---|---|---|
| Official source found | Yes | Yes | Yes | Yes |
| License verified from primary source | PARTIAL | NO | PARTIAL | NO (conflicting) |
| Per-pair human review evidence | NO (mixed constituents) | PARTIAL (described) | NO (claimed in papers, unread) | n/a (not pair labels) |
| ≥200 pairs with usable labels | Likely (not counted) | Likely (not counted) | Yes by count (2,224 and 5,347 matches; non-matches not counted) | No |
| Identity task | Yes | Yes | No (work only) | No |
| Work task | No | No | Yes | Partial |
| Compatible with our identifiers and work-version convention | Needs adapter; convention unknown | Needs adapter; convention unknown | Needs adapter; convention differs | No |
| Fits the 10 MB download cap | No | No | Probably (small), unverified | Unknown |

Result: NO external set meets all criteria on the evidence available. No suitable dataset is confirmed.

## 5. Options (choose one; nothing is authorized until you choose)

### Option 1 (RECOMMENDED): explicit evaluation-requirement amendment
- The requirement "at least 200 manually reviewed pairs" is not met. You record a deferral or reduced scope in a human-written amendment record. The gate is marked UNMET, not passed.
- Cost: zero. Acquisition: none. Labels: none.
- Effect: Phase 5 can be accepted only as engineering with the quality-evaluation gate open and the unsupported claims listed (draft text in `PREPARED-gold-set-amendment-text-2026-11-08.md`).
- Note: this is not the same as meeting the gate. The Phase 6 handoff must carry the open gate.

### Option 2: no-cost verification read (no data download)
- The orchestrator reads primary license pages and the annotation sections of the S2AND, WhoIsWho/OAG-Bench, Leipzig benchmark, and Crossref pages, then writes a verified matrix. Only public documentation is fetched. No dataset file is downloaded.
- Cost: zero. Acquisition: none. Output: a verified license and labeling-provenance matrix that resolves the UNVERIFIED and CONFLICTING items above.
- Use: needed before Option 4 or any decision that depends on a license.

### Option 3: human per-pair review workflow
- The human reviews each pair individually and records the decision with notes, in a protected per-pair decision record the human writes (not a bulk CSV). Target: 200 pairs from the frozen batch, or a smaller N.
- Blocker: the human has stated they will not label a CSV and will not supply 200 labels. This option therefore needs the human to change that decision. Not recommended unless the human chooses it.
- Cost: human time only. No data acquisition.

### Option 4: adopt an external human-reviewed set
- Requires, in order: (a) Option 2 verification; (b) confirmation that per-pair labels in the chosen subset were human-reviewed, not derived from identifiers; (c) a separate acquisition approval with byte and file limits (the S2AND full size exceeds the 10 MB cap by orders of magnitude, so a bounded subset would need to be defined); (d) an adapter (external IDs mapped to source-record keys with dataset and version provenance, no new identifier formats without `domain-engineer` approval); (e) a leakage check against the 666-pair expansion; (f) a work-version relabeling if the labels use another convention.
- Recommended candidate for this option, if any: DBLP-ACM (work task, small, count sufficient), but it does not cover researcher identity, so it would not satisfy the identity gate on its own.
- Cost: unknown until Option 2 completes.

## 6. Compatibility and traceability (applies to any option that uses external data)

- Identifiers: external identifiers (S2 IDs, AMiner IDs, Leipzig record IDs) must be stored as source-record keys with `sourceDataset`, `sourceVersion`, `sourceRecordId`, `inputPath`, and a SHA-256, per the Phase 3 provenance rules. No new identifier formats without `domain-engineer`.
- Work-version convention (README, Phase 5 labeling instructions): a correction, erratum, comment, or reply is a distinct work; updated originals are not separate notices; ambiguous cases are UNSURE. External labels made under other conventions must be relabeled or excluded.
- Leakage-safe grouping: the existing `entity-work-grouped-split/6` (60/40 calibration/held-out, grouped by independent component, seed and assignments unchanged) would be applied to any new set. External sets must be checked for overlap with the 666-pair expansion and with the frozen batch before splitting.
- Calibration vs held-out: no tuning on held-out labels. Thresholds are set on the calibration partition only.

## 7. Adapter work and acquisition limits (per option)

- Option 1: none. Acquisition: none.
- Option 2: none for data. Documentation reads only.
- Option 3: a per-pair decision record format and a validator path already exist in the repo (`validate-labels`, reviewer name rules). No new acquisition.
- Option 4: an adapter from external records to our source-record contract; a bounded extraction script with a request or byte ledger; license terms recorded in the dataset manifest; a new approval record covering limits.

## 8. Does this satisfy the original gate?

No. None of the options satisfies the "200 manually reviewed pairs" gate today. Option 1 changes the requirement by explicit human decision, which must be recorded by the human. Option 4 satisfies it only if Option 2 verifies the license and per-pair human review and the human approves the acquisition. Option 3 satisfies it only if the human reviews the pairs.

## 9. Decision requested

Choose one. The orchestrator will not act on any option until it is chosen.

- [ ] Option 1 (recommended): record the amendment; the gate is open.
- [ ] Option 2 first: authorize documentation-only verification (no data download), then decide.
- [ ] Option 3: human per-pair review (requires your decision to label individually).
- [ ] Option 4: adopt an external set; verification (Option 2) first.

Name: ______  Date: ______  Signature: ______ (human only; not filled by the orchestrator)

## 10. What is not claimed

- No human-reviewed label exists in the repository.
- No external dataset is confirmed as human-reviewed per pair.
- No license is confirmed from a primary source for any candidate.
- No claim of Phase 5 acceptance or of the gate being met.
- The counts in section 3 are from public descriptions and are not verified by download.
