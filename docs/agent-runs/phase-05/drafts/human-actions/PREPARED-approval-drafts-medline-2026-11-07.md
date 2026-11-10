Written for: the human architect (approver). Approval drafts. Not a record. Nothing here is posted, sent, downloaded, committed, signed or accepted.

Standing facts from the human (2026-11-07): supporting evidence accepted with provenance "assistant-verified web content accessed 2026-11-07, not personal browser verification"; DBLP FAQ excerpt accepted with the same provenance; this does NOT establish the Medline dataset license; outreach channel chosen: public GitHub issue on amorgani/AND, posted from the human's authenticated GitHub account; WhoIsWho deprioritized; no Medline download until permission and acquisition are authorized.

Blocked until the dataset license is clarified: any download of the Medline CSVs or PubMed records, any commit or redistribution, any calibration or evaluation use, and any gate amendment that depends on this set's use.

---------------------------------------------------------------------

## A. GitHub issue for final approval (exact title and body; NOT POSTED)

POSTING RESULT (2026-11-08 UTC): NOT POSTED. Approval was given by the human. Blocked by the environment: `gh` is not installed; the GitHub connector returned HTTP 401 "Bad credentials" on the read-only issue listing, so duplicate check and posting were not possible. No other credential was sought. No issue URL exists. Next action is the human's: post the text below from their own account, or fix GitHub authentication for this session and ask again.

Repository: amorgani/AND (issues are enabled; the repository is not archived; 1 open issue at read time, 2026-11-08 UTC).

TITLE:
Licence for the MEDLINE author-disambiguation pair files (1500_pairs_train.csv and 400_pairs_test.csv)

BODY:
Hello,

I am building an academic evaluation of author-name disambiguation methods and would like to use the pair files in this repository (1500_pairs_train.csv and 400_pairs_test.csv) as a reference. The repository's LICENSE file is GPL-3.0, and the README does not state a licence for the data files. I do not want to assume that the code licence covers the data.

Could you please clarify the following?

1. The licence, if any, that applies specifically to the dataset and its annotations (the Authorship labels).
2. Whether local academic evaluation of the files, including conversion to another format, is permitted.
3. Whether a small subset of the pairs may be redistributed in a public research repository, and under what conditions.
4. The attribution wording you require, and any other restrictions.

Until I have your answer, I will not redistribute any file and will not commit a copy of the data. Any use will cite the JAMIA 2019 paper (doi:10.1093/jamia/ocz028), as the README asks.

Thank you for the dataset and for your time.

---------------------------------------------------------------------

Notes on the issue (for your review; not part of the posted text):
- The issue is public and visible to everyone. It names no affiliation, no email address and no personal data.
- It does not claim an affiliation, a role or a sponsor. The posting account is your authenticated GitHub account.
- It asks only the licence questions. It does not ask for a copy of the data.
- After posting, the issue number and URL should be recorded. No further message is sent from the sandbox.

---------------------------------------------------------------------

## B. Narrow gate amendment: externally human-reviewed pairs (DRAFT; not signed; does not reduce the 200 count)

Scope: applies only to an external evaluation set whose pairs were each judged by human curators, and only after the set's license has been cleared for the use. It does not apply to identifier-derived, automatically derived, AI-generated or resolver-derived labels, which stay excluded. It does not apply to cluster-derived labels (see `PREPARED-gold-set-amendment-cluster-derived-2026-11-08.md`).

Conditions:
1. Human review: the source documentation states that each pair was judged by at least three named-role curators, with a stated aggregation rule (majority vote) and an agreement measure. Record the source text, the page or paper section, and the reading date.
2. Licence: the dataset's licence permits the use for which it is taken. No pair is used, copied or committed before this is recorded in a human-written record.
3. Mapping: each example is mapped to our own source-record keys and to our candidate path (section C). An example whose mapping is ambiguous is reported as UNMAPPED, not dropped silently.
4. Label derivation: MATCH and NON_MATCH are the source's labels as published. UNSURE applies where the source marks uncertainty or where mapping fails.
5. Work-version convention: separately identified corrections, comments or replies are NON_MATCH only where the source states it; otherwise UNSURE.
6. Traceability: each example records the source name and version, PMIDs, the mapping rule version, the output path, the counters (judged, mapped, unmapped, UNSURE) and the sha256 of the source files used.
7. Reporting: external-judged examples are reported separately from examples reviewed individually by our project. The count of individually reviewed examples remains zero until one exists. The two counts are never added into one number.
8. Not changed: the 200-pair requirement, the requirement that gold labels are human-reviewed, the requirement that examples are traceable to source records, and the prohibition on resolver output or AI labels.
9. Not authorized: any download, acquisition, outward contact, label entry, commit or claim that the gate is met.

Signature: Name ______ Date ______ Signature ______ (human only)

---------------------------------------------------------------------

## C. Author-pair mapping and leakage-check plan (DRAFT; blocked until licence and acquisition are authorized)

Unit of the source: a publication pair (PMID1, PMID2) in which both publications have an author with the same surname and first initial (the namespace). Each row names the author on each side by last name, initials and first name, and gives the judgment (YES = same person; NO = different persons).

Mapping steps (after authorization only):
1. PMID to our record: for each PMID, obtain the publication record from PubMed (a new source; see section D) and assign our source-record key: source name, source version, PMID, record hash.
2. Author mention: on each publication, find the author whose surname and initials match the row. If exactly one author position matches, the mention maps to that position. If zero or more than one position matches, the example is UNMAPPED with the reason recorded.
3. Same-record rule: two distinct author positions in the same record are never merged, even if they share an identifier (the decision of 2026-11-07 on F1). Repeated copies of the same author mention are deduplicated, not merged.
4. Author-record candidate: a pair of mapped mentions becomes an example only if our candidate path (blocking and features) produces it from the same records. Pairs produced only by the source and not by our candidate path are reported as external examples, not as our candidates, under condition 7 of section B.
5. Counts reported: rows read; mapped; unmapped by reason; UNSURE; YES and NO among the mapped.

Leakage checks (before any metric is computed):
1. Group key: surname-and-first-initial namespace, unioned with any shared publication or shared record across namespaces. Each group goes wholly into calibration or wholly into held-out.
2. Source split: the source's 1,500 development and 400 test pairs are kept as the source defined them until the human decides otherwise. Our own grouped split must not cross the source's test boundary without a recorded decision.
3. Overlap: check PMID and DOI overlap between the Medline set and our existing samples and expansion (666 queue pairs). Any overlap is reported, and the overlapping examples are excluded from held-out.
4. Tuning: thresholds are chosen on calibration only. No threshold, feature or model is changed after a held-out result is seen. The held-out set is opened once for the frozen configuration.
5. Matching logic: no Medline label or judgment is read by any matching code (source-scan test to be added).
6. Reporting: calibration and held-out results are reported separately, with the group count and the mapped count for each.

---------------------------------------------------------------------

## D. Personal-data handling (DRAFT; for the human's approval)

Data: surnames, first initials and first names of real authors, plus PMIDs, taken from public MEDLINE records. The source rows carry no email, affiliation, ORCID or contact data. The repository's personal-data note (`datasets/schemas/personal-data.md`) applies.

Rules:
1. Minimization: keep only the fields needed for mapping and evaluation (PMID, the author name fields and the judgment). Drop any other field.
2. No new identifiers: no ORCID, email or affiliation is added, and no profile is looked up for any person.
3. No inference: no gender, ethnicity or nationality is inferred from names.
4. Storage: raw files stay in the untracked cache, never committed unless the licence and this section both allow it. A committed subset is limited to the rows needed and to the number the licence permits.
5. Removal: the removal procedure in the personal-data note applies, with a record of any removal.
6. Use: evaluation only, for the stated project. No public display of individual pairs in any report or demonstration.
7. Attribution and retention follow the licence answer.

Signature: Name ______ Date ______ (human only)

---------------------------------------------------------------------

## E. Proposed external-source authorization and byte budget (DRAFT; BLOCKED until the licence is clarified and the human signs)

Sources and measured sizes:
- amorgani/AND, 1500_pairs_train.csv: 81,510 bytes (GitHub API, read 2026-11-08 05:01 UTC; not downloaded).
- amorgani/AND, 400_pairs_test.csv: 21,058 bytes (same read).
- Total repository CSV bytes: 102,568.

PubMed records (estimated, not measured): 1,900 pairs, up to 3,800 distinct publications. The per-record size is not measured. The budget below sets a hard cap, so the estimate does not decide the scope.

Proposed limits (for the human to approve or change):
1. Source files: the two CSV files only, from the named repository path, at most 102,568 bytes in total.
2. PubMed records: only the PMIDs in those two files, at most 3,800 records, at most 9,000,000 bytes in total. Requests sequential, one at a time, with a generic User-Agent (no email address).
3. Stop rules: stop and report on any HTTP 429 or 403, on any challenge page, and when the byte or record limit is reached. No bypass, no alternate endpoint, no second account.
4. Ledger: every request recorded with time (UTC), URL, status, bytes and sha256.
5. Cumulative budget: this is a separate source and does not share the Phase 5 expansion's 10,000,000-byte cap, which has 260,590 bytes recorded as used. The human decides whether the cap is shared.
6. Commit: nothing committed in this step. Any committed subset needs its own approval after the licence answer.
7. Blocked: all steps above wait for (a) the licence answer or the human's risk decision (option E2), and (b) a signed authorization record.

Signature: Name ______ Date ______ (human only)

---------------------------------------------------------------------

## F. Approval checklist (for the human; no step is authorized by this list)

| Item | Status | Needed from the human |
|---|---|---|
| Medline per-pair review evidence | Accepted as supporting evidence (provenance recorded) | none further |
| DBLP licence (CC0 1.0 metadata; ODC-BY secondary) | Accepted as supporting evidence (provenance recorded) | none further |
| Medline dataset licence | UNVERIFIED | Licence answer from the authors, or E2 risk decision |
| GitHub issue (section A) | Final text shown; NOT posted | Final approval to post, from your account |
| Narrow gate amendment (section B) | Draft; NOT signed | Your edits and signature |
| Mapping and leakage plan (section C) | Draft | Approval of the plan |
| Personal-data handling (section D) | Draft | Approval |
| External-source authorization and budget (section E) | Blocked by licence | Signature only after licence answer |
| WhoIsWho | Deprioritized; not repeated | none |
| Phase 5 completion | NOT granted | none |
