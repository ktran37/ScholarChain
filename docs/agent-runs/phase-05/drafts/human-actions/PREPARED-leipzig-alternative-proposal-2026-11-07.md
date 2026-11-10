Written for: the human architect (approver). Verification record, one conditional proposal, the amendment it needs, and the fallback closure packet. Not a record. Nothing is downloaded, signed, committed or accepted.

Status: Medline outreach path STOPPED (by the human). Phase 5 NOT accepted. Gate "at least 200 manually reviewed candidate pairs" remains UNMET.
Access dates: 2026-11-07 (client date). Orchestrator reads on the sandbox clock were 2026-11-08 UTC (not externally verified).

---------------------------------------------------------------------

## 1. Verification matrix: Leipzig work-resolution benchmarks (primary sources)

| Item | Source read (primary) | Result | Verdict |
|---|---|---|---|
| Dataset description and sizes | Leipzig benchmark page, dbs.uni-leipzig.de/node/11455 (saved; sha256 3516d9cc1d039854) | DBLP-ACM: 2,614 + 2,294 entities, 2,224 matches. DBLP-Scholar: 2,616 + 64,263 entities, 5,347 matches. Each zip: two entity CSVs and one perfect-mapping CSV. Zip sizes not stated. | VERIFIED (page text) |
| License | Same page, dataset statement dated January 2019: "made available by the database group of Prof. Erhard Rahm under the Creative Commons license ... give proper credit ... the VLDB2010 paper". The phrase "Creative Commons license" links to creativecommons.org/licenses/by/4.0/. | License named as Creative Commons; hyperlink target CC BY 4.0; attribution required (VLDB 2010 paper). The page itself does not spell out the version in words. | PARTIALLY VERIFIED: CC BY 4.0 by link; confirm the version wording with the page owner only if needed. |
| Manual determination, DBLP-Scholar | PVLDB 3(1) 2010 paper, Köpcke, Thor, Rahm (saved; sha256 1524332423798f3d; text extracted from the PDF stream) | "To obtain the Scholar data we sent numerous queries on the publication title and venue names ... The perfect match result was determined manually." | VERIFIED for the Scholar side. |
| Manual determination, DBLP-ACM | Same paper: the two bibliographic sources "(DBLP, ACM digital library) ... are at least partially under manual curation". No statement of how the DBLP-ACM perfect mapping was built. Page: "Please refer to the papers to see how we determined the perfect mapping." | Source records are partly curated. The mapping method is not stated in the paper I could read. The cited method paper, Köpcke & Rahm, "Frameworks for Entity Matching: A Comparison", DKE 69(2), 2010 (doi 10.1016/j.datak.2009.10.003), was NOT readable: the Leipzig-hosted PDF returned HTTP 403 (saved; 239 bytes). | NOT VERIFIED. This is the blocking check. |
| Researcher identity | Both files | Bibliographic publication records only (title, authors, venue, year). No researcher-identity task. | Coverage gap (see section 4). |
| DBLP metadata license | Human-supplied FAQ excerpt (accepted as supporting evidence 2026-11-07, provenance recorded) and repo manifest entry | CC0 1.0 for metadata; ODC-BY 1.0 secondary. | SUPPORTED (human-supplied); the DBLP side of DBLP-ACM. |
| ACM digital library terms | Not read | The ACM-side titles, authors and venues come from ACM DL. Terms not checked. | NOT VERIFIED. |
| Terms of the Scholar-side source (DBLP-Scholar only) | Not read | The paper says the Scholar records came from "numerous queries" on titles and venues; the service is not named in the text I read. Terms not checked. | NOT VERIFIED; a risk for DBLP-Scholar. |
| ICPSR mirror (openICPSR DBLP-ACM) | Fetch returned HTTP 403 | Not used. | NOT VERIFIED; a mirror, not primary. |

Not read, and why: the DKE 2010 PDF (403); the ICPSR page (403). No challenge was bypassed.

## 2. The one proposal (conditional): DBLP-ACM as the work-resolution set

Why this one: smallest official file set with a clear CC BY 4.0 statement, a DBLP side with CC0 metadata (supplied excerpt), and a stated count of 2,224 matches. It is the only work-task candidate whose manual-mapping method can be verified in one more step.

Condition (blocking): a human reads the DKE 2010 paper (Leipzig PDF: https://old.dbs.uni-leipzig.de/file/FrameworksForEntityMatchingAComparison_dke.pdf; or the DOI 10.1016/j.datak.2009.10.003) and pastes the sentence(s) describing how the DBLP-ACM perfect mapping was built. If the mapping was produced by people judging record pairs (or verified by people pair by pair), the condition passes. If it was produced only by automatic matching or only by identifiers, DBLP-ACM is excluded and section 5 applies. The orchestrator will not treat the page sentence "please refer to the papers" as sufficient.

Scope if approved (acquisition authorization is NOT granted by this draft):
- One file: the DBLP-ACM zip from the Leipzig benchmark page, one anonymous HTTP request, one generic User-Agent, no account.
- Byte cap: 5,000,000 bytes for the zip (size not stated on the page; the cap stops the download). If the zip is larger, stop and report.
- Stop rules: any HTTP 429 or 403, challenge page, or cap exceeded.
- Ledger: URL, time (UTC), status, bytes, sha256.
- Committed subset: none in this step. Any committed subset needs its own approval, the licence attribution text, and a row limit set by the human.

Adapter work (after approval):
1. Parse the three CSVs. Assign each record a source key: source "leipzig-dblp-acm", source version "Jan 2019 release", record id from the file, record sha256.
2. Map each record to our work-record contract fields (title, authors, venue, year). DOI, if present, is mapped; if absent, the record is marked as having no DOI. Do not invent DOIs.
3. Work-key rules: use our work-version convention (separately identified corrections, comments and replies are distinct works; ambiguous relations are UNSURE). The DBLP-ACM labels were not made under this convention, so any pair the human judges against the convention is re-judged or excluded. No external label is used as truth without that check.
4. Negatives: the perfect mapping lists matches only. Any pair not in the mapping is NOT a human judgment. Treating unmapped pairs as NON_MATCH is a closed-world assumption and must be disclosed. Negative examples are produced by our own candidate path over the same records, and are reported separately, with a count of human-judged negatives (currently zero).
5. Leakage: group by title-and-year block and by record; each group goes wholly into calibration or held-out. Overlap check against the 666-row expanded queue (568 original rows plus 98 rows added by the expansion) and the frozen batch (by title and DBLP key where present). No threshold is tuned on held-out pairs.
6. Counts reported: entities read; matches in mapping; candidates generated; examples mapped; unmapped; UNSURE; human-judged negatives (zero unless re-judged).

Requirements this would satisfy: the work-resolution part of the gate, once the examples are judged or accepted under the amendment in section 3. It would NOT satisfy any researcher-identity requirement.

Remaining approvals: (a) the DKE check passes; (b) the amendment in section 3 is signed; (c) the acquisition authorization record is signed; (d) the licence attribution text is accepted.

## 3. Amendment needed (exact draft; NOT signed; does not reduce the 200 count)

Title: Evaluation gate by task, and external human-judged work pairs.

1. Requirement affected: README.md Phase 5 evaluation requirement "At least 200 manually reviewed candidate pairs", and the gate line "Gold labels are human-reviewed".
2. Per-task application: the 200-pair requirement applies to each task separately, researcher identity and work resolution. Each task is reported separately. Where a task has no reviewed examples, its gate line is UNMET and reported as such. The two counts are never added.
3. Work-resolution examples from an external benchmark count toward the work task only if: (a) the benchmark's documentation states how its reference pairs were built, and the statement shows that people judged the pairs or verified them pair by pair; (b) the licence is recorded from the source; (c) each example is mapped to our source-record keys and to our candidate path; (d) negatives are reported separately with their status (human-judged or closed-world).
4. Researcher identity: this amendment does not change the identity requirement. The identity task remains UNMET until an identity source is approved.
5. Closed-world negatives: examples not in an external reference set are not human judgments. They are reported as such and never counted in the human-judged total.
6. Not changed: the requirement that examples are traceable to source records; the prohibition on resolver output or AI labels as truth; the leakage rules.
7. Not authorized: any download, acquisition, commit, label entry, gate pass, or Phase 5 acceptance.

Signature: Name ______ Date ______ (human only)

## 4. Task coverage gap (stated, not inferred)

- The Leipzig benchmarks are publication-record matching (work resolution). They do not contain researcher identity pairs, and they cannot evaluate researcher identity. Work-task labels are not evidence for the identity task.
- Consequence: even if the work task reaches 200 examples, the identity task remains at zero reviewed examples. The gate is therefore PARTIALLY MET at best, and only if the work task passes. The gate line stays UNMET.

## 5. Fallback: close engineering, defer quality evaluation (draft; NOT signed)

Use this if the DKE check fails, or if you decline the proposal in section 2.

Status to record: engineering complete, quality evaluation DEFERRED. This is not Phase 5 acceptance. The evaluation gate stays UNMET.

Evidence to cite: `docs/agent-runs/phase-05/verification/round54-orchestrator-sbt-check.txt` (current tree, exit 0, fingerprint unchanged across the run). The round-46 reference is superseded and must not be cited.

Unsupported quality claims (must be stated in the final report):
1. Precision, recall and F1 against human labels, reported separately for researcher identity and work resolution.
2. Confusion matrices by task and by match path (exact ID, deterministic bibliographic, probabilistic, LLM-adjudicated).
3. Error analysis: at least 10 false positives and 10 false negatives on labels.
4. Threshold sensitivity on labels.
5. Calibration and held-out results on labels (the split design exists; no labeled results do).
6. Human-reviewed negative count: zero.
7. CJK and hard-negative coverage targets: CJK is zero in both tasks in the frozen batch; hard-negative coverage is short.
8. Real-model LLM adjudication metrics: NOT RUN.
9. Work-version convention compliance of any external labels: not tested.
10. Cross-dataset generalization: no external labels evaluated.

Signature: Name ______ Date ______ (human only)

## 6. Decisions requested (human only)

- DKE 2010 check: [ ] you read the DBLP-ACM mapping section in a browser and paste the sentence(s)  [ ] skip; go to section 5
- If the check passes: approve the acquisition scope in section 2 (one zip, 5,000,000-byte cap) and the adapter plan: [ ] yes  [ ] no  [ ] changes: ______
- Amendment in section 3: [ ] sign as drafted  [ ] edit  [ ] decline
- Fallback in section 5: [ ] close engineering with evaluation deferred  [ ] hold
- Licence attribution text for the DBLP-ACM subset: accept the CC BY 4.0 credit to the VLDB 2010 paper and the Leipzig page (pending the version check)  [ ] yes  [ ] changes: ______

Name ______ Date ______ (human only; not filled by the orchestrator)
