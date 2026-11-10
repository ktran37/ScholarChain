Written for: the human architect (approver). Addendum to `PREPARED-gold-set-verification-2026-11-08.md`. Not a record. Not signed. No acquisition or Phase 5 acceptance is authorized.

# Addendum: Medline gold standard, license and per-pair review — status 2026-11-07

## A. Per-pair human-review evidence (supplied in chat, not received as text)

- The chat message says primary-paper evidence now supports per-pair human review for the Medline gold standard. The findings themselves (quotes, page URLs, reading dates) were NOT included in the message. Nothing in this addendum relies on them.
- Access method: the assistant-verified web evidence was not read by the orchestrator. The PMC route is a known access limitation: in this environment PMC returned a reCAPTCHA challenge, PubMed returned a challenge, and academic.oup.com returned a Cloudflare challenge (HTTP 403). The DOI resolver returned HTTP 406. The orchestrator therefore could not read the JAMIA paper itself.
- Status: per-pair review is "supported by supplied evidence, not yet verified in the record". To count it, the quotes and URLs must be pasted into the record.
- Access date: recorded as 2026-11-07, using the client date supplied in the message. The sandbox clock reads 2026-11-08 05:01 UTC when the GitHub checks were run; 2026-11-07 is the same instant in US local time. Both are noted; the UTC instant of each read is recorded in section C.

## B. Dataset license and compatibility (orchestrator-verified; read-only GitHub API)

Repository: `github.com/amorgani/AND` (GitHub API, read at 2026-11-08 05:01 UTC):
- Repository license field: GNU GPL v3.0 (SPDX GPL-3.0). This is the repository license. It is NOT used to infer the data license, per your instruction.
- Repository description: "Author Name Disambiguation". Last push: 2021-09-10.
- README (saved, read earlier): the data are `1500_pairs_train.csv` and `400_pairs_test.csv`; fields PMID1/2, Last_name1/2, Initials1/2, First_name1/2, Authorship (YES or NO). It states no data license. It asks users to cite the JAMIA 2019 paper.
- Other files in the repository (names and sizes only; not downloaded): AuthoringNER.zip, AuthoringTool.zip, JournalDescriptor.7z, Merger.zip, Modeler.zip, YearLang.zip, nameSpacer.zip. None of them is described in the README as data under a stated license. They are out of scope unless a human chooses them.

Result: the data license is NOT STATED. Verdict on compatibility:
- Redistribution: not permitted by default. With no license stated, copying the CSVs into the repository or sharing them is not cleared. A copy must not be committed.
- Local use for evaluation: not cleared either. The use needs a human decision on the risk of using unlicensed third-party data for an academic evaluation.
- Attribution: the README asks for a citation of the JAMIA paper. This is a stated request, not a license.
- Personal data: the file carries author last names and initials and first names, and PMIDs for public MEDLINE records. These are bibliographic names of real people. The repository's personal-data note applies: names only from public records, no contact data, no ORCID expansion. A human should confirm this is acceptable.

## C. Read record (UTC instants of the orchestrator's reads)

| Item | Source | UTC read instant | Result |
|---|---|---|---|
| Repo license field and metadata | api.github.com/repos/amorgani/AND | 2026-11-08 05:01 | GPL-3.0 (repository); no data license |
| Repo contents listing | api.github.com/repos/amorgani/AND/contents | 2026-11-08 05:01 | file names and sizes only; no data downloaded |
| JAMIA article page | academic.oup.com (article 26/8-9/852) | 2026-11-08 05:01 | HTTP 403, Cloudflare challenge; not read |
| DOI resolver | doi.org/10.1093/jamia/ocz028 | 2026-11-08 05:01 | HTTP 406; not read |
| PMC (earlier) | pmc.ncbi.nlm.nih.gov/articles/PMC7647200 | 2026-11-08 ~04:48 | reCAPTCHA challenge; not read |

## D. Remaining checks before any approval packet

1. Medline data license: NOT verified. A human-readable statement from the dataset provider or the paper's data-availability section is needed. Options are below.
2. Medline per-pair review: supported by supplied evidence only; the quotes and URLs must be pasted into the record.
3. DBLP license (check i): not yet done by the human.
4. WhoIsWho data terms (check iii): not yet done by the human.

## E. Options for the Medline data license (choose one; none is authorized yet)

- E1: Ask the dataset's authors for an explicit data license (an outward contact; needs your approval for the message and sender). No data is taken until a license answer is received.
- E2: Accept the unlicensed risk for local evaluation only, not redistribution. The repository would hold no copy of the CSVs; the approval packet would then need the download to stay outside the repository, with a record of the risk. This is a human risk decision.
- E3: Drop the Medline set and use another candidate once its license passes (DBLP-ACM work set, or a WhoIsWho subset after check iii).

My recommendation: E1 first, since it is the only option that makes the data clearly usable. If the authors do not answer, E3.

Decision: [ ] E1  [ ] E2  [ ] E3   Name: ______ Date: ______ (human only)

## F. What is not claimed

- No data license is verified for the Medline set.
- No per-pair human review is verified in the record.
- No acquisition, download, commit, label, or gate change is authorized. Phase 5 is not accepted.
