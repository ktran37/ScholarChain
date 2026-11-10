# Phase 5 data-expansion approval (human-written record)

Approver: Kim Ngan Tran
Date: 7 Nov
Signature: KNT
Scope of this record: ScholarChain Phase 5 only (entity-resolution evaluation data). It authorises nothing for later phases.

## 1. Decision

I approve ONE bounded data expansion of the entity-resolution evaluation samples, executed by `dataset-engineer`, before any label is collected, under the limits and conditions below. Where the limits cannot meet the targets, the agent reports the shortfall and does NOT expand further.

## 2. Hard limits (all must hold; stop and report on the first violation)

1. At most **400 works** in total across all sources and strata (a work counted once even if several sources describe it).
2. At most **10 MB (10,000,000 bytes)** of downloaded record payloads in total, counted as the sum of response body bytes of every request that returns record data (including retries, discarded and cache-miss responses). The agent keeps the byte ledger and stops before exceeding the cap.
3. **No paid access, no API key purchase, no account sign-up, no cloud service or cloud cost, no AWS action.** Anonymous public endpoints only. No credentials or secrets are used, read or written.
4. **No ORCID expansion.** No new ORCID records, no calls to the ORCID API, no new ORCID sample files. (ORCID identifiers that appear inside OpenAlex, Crossref or DBLP records are kept as they come, nothing else.)
5. Sources limited to the four already in `datasets/dataset-manifest.yaml`: DBLP, OpenAlex, Crossref (and not ORCID). No new source is added (Semantic Scholar, arXiv, OpenCitations and others stay out).
6. Polite use: sequential requests, a generic client name in the User-Agent (no personal e-mail address, no personal data), honour rate limits and `Retry-After`, and stop and report on HTTP 429/403 instead of working around it. No scraping of pages that are not documented APIs or dumps.
7. Raw downloads stay under untracked `datasets/.cache/` and are not committed. Only the selected subset (the works that enter the evaluation samples) may be committed, subject to a limit of **1,000,000 bytes per committed file** and **3,000,000 bytes in total** across all committed samples (`repository_sample_limits` in `datasets/dataset-manifest.yaml`, unchanged by this record). These committed-sample limits are separate from the 10,000,000-byte downloaded-payload cap in item 2. The agent measures actual committed sizes. If the committed limits prevent useful coverage, it stops, reports the measured shortfall and the smallest necessary increase, and does NOT raise any limit itself.

## 3. Coverage requested (selection strata; cap 400 works in total)

| Stratum | Target works (upper bound) | What |
|---|---|---|
| A. CJK author names | about 150 | OpenAlex works having at least one authorship whose author display name contains Han, Kana or Hangul characters, with the Crossref record for each DOI present and, where obtainable, the DBLP record for the same DOI. |
| B. Work hard negatives | about 30 | Pairs of works that share a venue or series and a similar title but have different DOIs (multi-part papers, erratum, comment or reply pairs, proceedings front matter), with both works retrieved. |
| C. Common surnames | about 100 | Works whose authors share common surname blocks (for example Wang, Li, Zhang, Liu, Chen, Kim, Lee) across at least two sources, so common-name researcher pairs have non-trivial context. |

If the strata together exceed 400 works or 10 MB, reduce stratum C first, then A, and keep B (smallest and hardest to find). The exact queries are chosen by `dataset-engineer` inside these limits and must be recorded (section 5).

## 4. Targets (testable; used only to judge shortfall)

After regeneration of the queue and the stratified batch: at least 60 independent components (now 34); at least 30 CJK researcher pairs and at least 10 CJK work pairs; at least 20 work hard negatives (similar title, different DOI); at least 40 non-trivial work pairs (now 17). If a target is not met within sections 2 and 3, the evaluation summary reports the shortfall; no further expansion is authorised by this record.

## 5. Conditions on the work

1. `dataset-engineer` first verifies and records, from the sources' own terms, the licence and terms of use of each endpoint used (OpenAlex, Crossref, DBLP), whether redistribution of the committed subset is permitted, and any attribution requirement. The agent confirms the terms from each source's own published terms and does not rely on the manifest's current statements. If any term forbids redistribution or the use, the agent stops and reports; nothing is committed from that source.
2. For every selected work the agent records in the dataset manifest and in a provenance sidecar: source, endpoint and exact query or filter, retrieval timestamp (UTC), response sizes, record id, record sha256, selection stratum, and the selection rule and a fixed seed, so the selection can be reproduced. A request ledger lists every request with bytes and status. The ledger total must be at most 10,000,000 bytes.
3. `python3 -I datasets/scripts/validate_manifest.py --xml-checks` must pass on the result and its output is saved.
4. Selection must not use any label, resolver prediction or entity-resolution output. Selection criteria are the strata in section 3 only.
5. Personal data: names and identifiers already in public bibliographic records only; follow `datasets/schemas/personal-data.md`; no e-mail addresses, no data about private individuals beyond bibliographic metadata, no ORCID expansion.
6. After the fetch, the orchestrator routes: entity-resolution-engineer regenerates the review queue and the stratified batch deterministically (before any label exists); a fresh independent review follows; the orchestrator announces the final hashed batch once.

## 6. Not authorised by this record

Any data beyond sections 2 and 3, any ORCID expansion, any paid or cloud action, any new source, any change to Phase 4 or Phase 6 scope, any final Phase 5 acceptance, any commit, and any use of the expanded data for tuning against held-out labels.

Signed: KNT

