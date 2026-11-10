# Phase 5 supplemental local source scan

The search used the checked-in local samples. It screened work author mentions for a shared normalized surname and given-name initial, distinct ORCIDs, and no existing queue pair carrying the same two ORCIDs. The screen yielded four distinct ORCID combinations. Three duplicate identities already represented in the reviewed baseline through other source records.

| Candidate | Source positions in the OpenAlex works sample | Existing review |
|---|---|---|
| Fangxin Liu and Fangzhou Liu | Line 12 author 1 and line 17 author 2 | Baseline CSV row 111, NON_MATCH |
| Zhezhi He and Zhuolun He | Line 12 author 6 and line 17 author 4 | Baseline CSV row 195, NON_MATCH |
| Zongwu Wang and Zeke Wang | Line 12 author 3 and line 40 author 3 | Baseline CSV row 96, NON_MATCH |
| Yongbiao Chen and Yan-Jen Chen | Line 12 author 4 and line 38 author 4 | Expanded review-sheet row 184, UNSURE on the DBLP-only evidence |

The Chen pair has stronger source evidence than the DBLP-only comparison. OpenAlex records Yongbiao Chen as `A5034303334`, ORCID `0000-0002-7727-5489`, affiliated with Shanghai Jiao Tong University, and Yan-Jen Chen as `A5014397591`, ORCID `0009-0006-8401-5884`, affiliated with National Taiwan University. The confirmed UNSURE label remains in the supplemental file.

Applying the existing grouping keys and bucket rule to each proposed pairing individually gives bucket 51, which is in calibration. This is a projection against the current queue. Recompute the grouped split if the queue changes.

No CJK-script characters were found in the author names scanned from the local Crossref and OpenAlex work samples, Crossref expansion, and OpenAlex author sample names and aliases, or in the DBLP XML sample. The scan used the repository's real bibliographic samples for this review. The ORCID synthetic fixtures are outside that scope.

Sources are the [OpenAlex works sample](../../../../datasets/samples/openalex/openalex-works-sample.jsonl), [baseline evidence note](flagged-label-supporting-evidence.md), and [frozen supplemental split](supplemental-evaluation/split-manifest.json).
