# PREPARED text for the Phase 5 data-expansion approval record (DRAFT; NOT a record; NOT authority)

Prepared by the orchestrator, 2026-11-06, from your session decisions of the same day. **You review, edit and personally save the text below** as `docs/agent-runs/phase-05/human-gate-data-expansion.md`. That name matches the guard's protected pattern `human-gate*.md`, so agents (including me) cannot write it. A file saved under any other name is not a record. Until that file exists, no agent fetches, downloads or samples any data and no sample, manifest or hash changes.

Everything between the two lines `=== BEGIN RECORD TEXT ===` and `=== END RECORD TEXT ===` is the proposed record. The only fields left blank are the approver's name, date and signature, which only you can supply. No bound is a placeholder.

=== BEGIN RECORD TEXT ===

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

=== END RECORD TEXT ===

## Notes for your review (not part of the record)

- Decisions I took in drafting that you may want to change: the committed-sample total (current 3 MB limit versus the raw 10 MB cap: raw downloads are not committed, so I made the committed total a separate number for you to set); counting every response byte, including retries, toward the 10 MB cap; the stop-on-429/403 rule; the order of reduction if the strata exceed the caps (C, then A, B kept).
- DBLP counterparts: the pinned DBLP release is a large dump that the project reads only by bounded range (manifest: bounded Range request of the first 8 MiB; full file 1.04 GiB is never downloaded). Finding the DBLP record for a given DOI therefore may not be possible inside the 10 MB cap; the text says "where obtainable" and the agent must report if it is not.
- The earlier request draft (`PREPARED-data-expansion-request.md`) is superseded by your decision; its acceptance targets were carried into section 4.
- The guard protects `human-gate*.md`; the exact filename above is the one named in the earlier request draft. If you prefer a different phase-specific suffix, keep the `human-gate` prefix.

## Measured committed-sample sizes (orchestrator, 2026-11-06; not part of the record)

- Committed samples now total 1,091,230 bytes; the largest file is `openalex-works-sample.jsonl` at 528,307 bytes for 40 works (about 13.2 KB per work); `crossref-works-sample.jsonl` is 204,832 bytes for 40 works (about 5.1 KB per work).
- At that density, one OpenAlex plus one Crossref record is about 18.3 KB per work. The remaining headroom under the 3,000,000-byte total (1,908,770 bytes) fits about 100 additional works, not 400. The 1,000,000-byte per-file limit is met by splitting into several files.
- So the 400-work ceiling cannot be fully committed under the 3 MB total without trimmed projections. 400 untrimmed works would need about 7.3 MB of new samples (about 8.4 MB total). The agent is told to report the measured shortfall and the smallest necessary increase rather than raise the limit. Selecting field-trimmed records is a design choice for you; this record does not authorize it.
