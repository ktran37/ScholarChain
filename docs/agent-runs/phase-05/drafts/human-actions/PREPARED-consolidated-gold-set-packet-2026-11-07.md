Written for: the human architect (approver). Consolidated evidence packet with blockers and a draft outreach message. Not a record. Nothing is signed, sent, downloaded, committed or accepted.

# Consolidated gold-set packet (Medline candidate) — 2026-11-07 — DRAFT — NOT APPROVED

Access date recorded as 2026-11-07 (client date supplied by the human). Orchestrator reads were on 2026-11-08 UTC (sandbox clock, not externally verified). Phase 5 is NOT accepted. The 200-pair gate is UNMET.

## 1. Status by question

| Question | Status | Basis |
|---|---|---|
| Per-pair human review (Medline) | SUPPORTED BY SUPPLIED EVIDENCE; not verified by the orchestrator | Excerpt and results supplied by the human from an assistant-verified copy of PMC PMC7647200. Orchestrator could not open PMC (reCAPTCHA), OUP (Cloudflare 403) or the DOI (406). |
| Medline dataset license | UNVERIFIED (no data license stated) | GitHub API for amorgani/AND: repository license GPL-3.0 (not used for the data); README states no data license. Not inferred from the article or code license. |
| Medline compatibility with our contracts | NOT ESTABLISHED (blockers, section 3) | PubMed/MEDLINE is a new source; unit is publication pairs, not our author-record candidates. |
| DBLP license | SUPPLIED; orchestrator check BLOCKED | Supplied FAQ excerpt: "all of dblp's metadata has been released under the CC0 1.0 Public Domain Dedication license", ODC-BY 1.0 secondary. Orchestrator fetch of the FAQ returned an automated-access challenge (HTTP 202). DBLP is already an approved source; this does not cover third-party annotations. |
| WhoIsWho data terms | UNVERIFIED | README states no data license; biendata page unreachable (connection failed); AMiner data page (read) shows no license text in the HTML captured. Not described as completed. No permission is inferred. |

## 2. Medline evidence (supplied; recorded as supporting, not as verified)

- Source: Vishnyakova, Rodriguez-Esteban, Rinaldi, "A new approach and gold standard toward author disambiguation in MEDLINE", JAMIA 2019, 26(10):1037–1045. DOI 10.1093/jamia/ocz028. URL https://pmc.ncbi.nlm.nih.gov/articles/PMC7647200/
- Quoted (Materials and Methods): "Each randomly selected publication pair was evaluated ('judged') by 3 curators."
- Results, paraphrased: 1,900 publication pairs; 5,700 expert judgments; majority-vote labels; Fleiss' kappa 0.96; 1,500 development pairs plus a 400-pair final test set.
- Sampling, paraphrased: pairs sampled within surname-and-first-initial namespaces; namespace selection weighted by size, then random pair selection, with filtering rules in Methods.
- Caveat: these are the human's supplied words. The exact text should be re-read by a human in a normal browser and the quotes checked before the record is written.

What this supports: per-pair human judgment by three curators, with a stated agreement measure. It is evidence for the review process, not a license.

## 3. Blockers before any approval packet

1. License (blocking): the dataset license is not stated. Redistribution is not cleared. Local use is not cleared. The answer must come from the dataset authors or the publisher's data-availability statement (not read).
2. Unit mismatch: the Medline units are publication pairs sharing an author name in a surname-initial namespace. Our RESEARCHER_IDENTITY candidates are author-record pairs from our own pipeline. A bridge is needed: PMIDs mapped to our source-record keys, and our candidate generation run over those records. Otherwise an amendment must say these pairs are external evaluation examples, not our candidates.
3. New source (blocking under current approvals): PubMed/MEDLINE is not one of the approved Phase 5 sources (DBLP, OpenAlex, Crossref). Acquisition needs a new approval record and a byte budget.
4. Gate wording (decision): the gate says "manually reviewed candidate pairs" and "gold labels are human-reviewed". External human-judged pairs need an amendment clarifying that they count as examples (similar to the cluster-derived draft `PREPARED-gold-set-amendment-cluster-derived-2026-11-08.md`, which covers clusters, not pairs). This does not reduce the 200 count.
5. Personal data (decision): the file holds real authors' surnames and initials from public MEDLINE records; the repo's personal-data policy must be applied, and a human should confirm it.
6. Attribution: the README asks for a citation of the JAMIA paper. The license may add terms.

## 4. Outreach (E1): recipient and channel

- Corresponding author: NOT identified. The ZORA deposit page (read) shows only that the paper is in the University of Zurich repository; no contact is shown. The publisher page and PMC were not readable. Do not guess an email address.
- Public channel: the repository `amorgani/AND` (public GitHub repo, owner account "amorgani"). An issue or discussion there is public and visible to everyone. Using it is an outward post and needs your approval.
- Alternative: the corresponding author's email, once you find it on the published article's first page (a human can read it in a browser). The sender would be you, using your own email identity, and only with your approval.
- Sender identity: NOT chosen. You decide. The orchestrator does not use your email identity.

## 5. Draft outreach message (for your approval; NOT SENT)

Subject: Licensing question about the MEDLINE author-disambiguation gold standard (AND repository, JAMIA 2019)

Dear authors of "A new approach and gold standard toward author disambiguation in MEDLINE" (doi 10.1093/jamia/ocz028),

We are building an academic entity-resolution evaluation for a university project (ScholarChain). We use the 1,500-pair development and 400-pair test files in the `amorgani/AND` repository as a potential evaluation reference. The repository's license applies to its code, and the README does not state a license for the data files, so we would like to ask about the terms.

Could you please clarify:
1. The license that applies specifically to the dataset and its annotations, if any.
2. Whether local academic evaluation and format conversion are permitted.
3. Whether a small subset, with attribution, may be redistributed in a public research repository, and in what form.
4. Any required attribution wording and any restrictions.

We would not redistribute any file until we have your answer. If you prefer, we can take this question to a different channel.

Thank you for the gold standard, and for your time.

[Sender name — to be supplied by the human]
[Affiliation or role — to be supplied by the human]
[Contact channel — to be chosen by the human]

## 6. Decisions requested (human only; the orchestrator does not act on them)

- Outreach channel: [ ] public GitHub issue on amorgani/AND  [ ] email to the corresponding author (you supply the address after reading the article)  [ ] none yet
- Sender identity: ______ (human only)
- Approval to send the message above: [ ] yes, with edits: ______  [ ] no
- Medline per-pair evidence: [ ] accept as supporting evidence (quotes to be re-checked by you in a browser)  [ ] hold
- DBLP check: [ ] accept supplied excerpt as supporting evidence (orchestrator could not reproduce it)  [ ] hold
- WhoIsWho: remains UNVERIFIED; next action: [ ] you try a normal browser on whoiswho.biendata.xyz and aminer.cn data pages and paste any license text  [ ] drop

## 7. Not authorized by this packet

No outward contact, message sending, email, GitHub post, dataset download, acquisition, account, payment, Git commit, label entry, gate change or Phase 5 acceptance.
