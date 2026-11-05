# Dataset licence and URL check against live sources

Done by the orchestrator on 2026-11-05 (UTC times in `capture-index.tsv`), at the human's request ("web verification of the dataset licences, URLs and sizes"). The files in `raw/` are **raw, unedited downloads** (curl, `--max-filesize 3000000`, redirects followed), with sha256 in `capture-index.tsv`. `extract-license-claims.py` and its output `extract-license-claims.log` strip tags and print the licence-related statements; the comparison below is the orchestrator's own reading. This is a first-hand check of **what the pages said on 2026-11-05**. It is not legal advice and not an independent audit; the human still decides whether to rely on it.

## Claim by claim

Manifest line numbers below were corrected on 2026-11-05 after the personal-data entry shifted later lines by three; if the manifest changes again, use the key names (`datasets.<name>.license`, `datasets.<name>.source`, evidence ids), not the line numbers.

| Manifest claim (`datasets/dataset-manifest.yaml`) | Live source captured | Result |
|---|---|---|
| DBLP release 2026-11-01 is under CC0 1.0 Universal (`datasets.dblp.license`, lines 85-86); landing page `https://drops.dagstuhl.de/entities/artifact/10.4230/dblp.xml.2026-11-01` (line 198) | `raw/dblp-dagstuhl-artifact-2026-11-01.html` (HTTP 200): "License: Creative Commons Zero v1.0 Universal", "Publication Date: 2026-11-01", DOI 10.4230/dblp.xml.2026-11-01. The collection page `raw/dblp-dagstuhl-collection.html` also shows CC0 | **Confirmed** for the Dagstuhl release. The manifest's additional ODC-By statement for dblp.org's service data rests on the dblp README captured earlier under `datasets/evidence/`, not on this re-capture |
| OpenAlex data is CC0 1.0 Universal (`datasets.openalex.license`, lines 231-232); `LICENSE.txt` is 7047 bytes with sha256 `6d489af6...` (line 237) | `raw/openalex-LICENSE.txt`: 7047 bytes, sha256 `6d489af6292662d9e36d34ce49423784984a5f6e41d7b58f49b01264df59fa03`, begins "Creative Commons Legal Code CC0 1.0 Universal". `raw/openalex-api-overview.html`: "all data is CC0" | **Confirmed, byte-identical** to the hash the manifest recorded a day earlier |
| ORCID Public Data File is CC0, with individuals' privacy and publicity rights not waived (`datasets.orcid.license`, lines 363-364); record `https://api.figshare.com/v2/articles/34697766` (line 357, 368), sha256 `ea541de4...` (line 428); summaries file 57 GB (line 403, 446); 1 summaries + 11 activities files (line 387) | `raw/orcid-figshare-article-34697766.json`: licence name "CC0" with the CC0 URL, title "ORCID Public Data File 2026", version 1, published 2026-10-22T08:03:59Z, modified 2026-10-27T19:39:02Z; sha256 `ea541de46f19b9b341aba157c367f9bdfc54d3858f3e3989232942795d3c0773`; `ORCID_2026_10_summaries.tar.gz` = 57,290,954,546 bytes; 11 `activities_*.tar.gz` files; all 12 sum to the article size 290,958,772,512. `raw/orcid-public-data-file-use-policy.html`: "available under a Creative Commons CC0 1.0 Universal public domain dedication", and "the underlying data elements remain subject to any rights of the individuals featured, including rights of privacy and publicity" | **Confirmed, byte-identical** to the committed Figshare record. The manifest's paraphrase ("privacy and publicity rights of the individuals not waived") matches the policy's wording |
| Crossref metadata that is facts is public domain (CC0); abstracts remain under publisher or author copyright (`datasets.crossref.license`, lines 503-504); file ~208 GB (line 530); `download_url` `https://doi.org/10.13003/nggf-vt1j` (`datasets.crossref` `download_url`, line 494), related `https://academictorrents.com/details/b5ee0e10...` (line 596) | `raw/crossref-retrieve-metadata.html`: "metadata is considered to be 'facts' which are not copyrightable and are thus in the public domain (CC0)", with abstracts subject to publisher or author copyright. `raw/crossref-public-data-file.html`: "this year the file weighs in at 208 GB and contains metadata for 180 million records ... up to and including part of March 2026". `raw/doi-10.13003-nggf-vt1j.html`: `doi.org/10.13003/nggf-vt1j` resolves (HTTP 200 after redirects) to `https://academictorrents.com/details/b5ee0e102689b3e67023dd024694c0f5f124646f`, "March 2026 Public Data File from Crossref" | **Confirmed** |

## Limits (what this does not show)

- Only the pages above were fetched. The other manifest URLs (OpenAlex help pages at lines 333/335, the ORCID integration guide at line 474, the Crossref REST pages at lines 595/597, the DTD and XSD sources) were **not** re-captured here.
- The full data files (the 1.1 GB DBLP release, the OpenAlex snapshot, the 57 GB ORCID file, the 208 GB Crossref file) were not downloaded; sizes come from page text, headers recorded earlier in `datasets/evidence/`, and the Figshare record.
- Page text can change after 2026-11-05; these captures record what it said on that date. `crossref-public-data-file.html` and `crossref-retrieve-metadata.html` carry site-wide text ("content of this site is licensed under CC BY 4.0") which concerns the website, not the data; do not read it as the data licence.
- The two HTML captures that are large were read through tag-stripped text, not rendered in a browser.
- Licence texts say what the publishers claim; whether the upstream publishers hold the rights is outside what a page capture can show.

## Your spot-check: official links beside the saved evidence (added 2026-11-05)

**Status: spot-check completed by Codex on 2026-11-05 under explicit user delegation.**
Codex opened the four official sources and compared the saved claims; the live OpenAlex
license was byte-identical. See [the gate record](../../human-gate.md) for attribution,
results and limits. This does not claim personal verification by the repository owner.

| Source | Official link to open | What to look for | Saved evidence (local `raw/` file; sha256 in `capture-index.tsv`) | Committed? |
|---|---|---|---|---|
| DBLP | https://drops.dagstuhl.de/entities/artifact/10.4230/dblp.xml.2026-11-01 | "License: Creative Commons Zero v1.0 Universal" | `raw/dblp-dagstuhl-artifact-2026-11-01.html`, 87,693 B, `db36001e246a5bef...` | No (large HTML) |
| OpenAlex | https://openalex.s3.amazonaws.com/LICENSE.txt | CC0 1.0 Universal legal code; 7,047 bytes | `raw/openalex-LICENSE.txt`, `6d489af6292662d9...` | **Yes** (7 KB) |
| ORCID | https://info.orcid.org/public-data-file-use-policy/ | CC0 plus "underlying data elements remain subject to any rights of the individuals ... privacy and publicity" | `raw/orcid-public-data-file-use-policy.html`, 129,623 B, `4f6bb1807c7a51a6...`; licence field also in `raw/orcid-figshare-article-34697766.json`, `ea541de46f19b9b3...` | HTML: No. Figshare JSON: **Yes** (11 KB) |
| Crossref | https://www.crossref.org/documentation/retrieve-metadata/ | Metadata facts public domain (CC0); abstracts under publisher or author copyright | `raw/crossref-retrieve-metadata.html`, 76,123 B, `29a586193b5793049...` | No (large HTML) |

## What is stored in the commit and what is not (human decision, 2026-11-05)

Only small, directly relevant licence evidence is staged: `raw/openalex-LICENSE.txt`, `raw/orcid-figshare-article-34697766.json`, `capture-index.tsv`, this README, `extract-license-claims.py` and `extract-license-claims.log`. The seven large publisher HTML captures (about 540 KB) **remain on the local disk, unchanged and not deleted, but are not staged or committed**:

`crossref-public-data-file.html`, `crossref-retrieve-metadata.html`, `dblp-dagstuhl-artifact-2026-11-01.html`, `dblp-dagstuhl-collection.html`, `doi-10.13003-nggf-vt1j.html`, `openalex-api-overview.html`, `orcid-public-data-file-use-policy.html`.

Consequences, stated plainly:

- In a clone of the commit, the comparison table's references to `raw/*.html` point to files that **are not there**. For those rows the committed evidence is the sha256 and byte size in `capture-index.tsv`, the tag-stripped statements in `extract-license-claims.log`, and this README. A reader can fetch the page again, but a changed page will hash differently; a differing hash means the page changed or the capture differs, not that this record is wrong.
- `extract-license-claims.log` contains text extracted from the HTML (short statements), not the pages themselves. It is a derived record, not a raw capture.
- Refetch (read-only, public pages; the same options as the original capture: `curl -sSL --max-filesize 3000000 -o <file> <url>`), then compare with `shasum -a 256 <file>` against `capture-index.tsv`. The URL for each file is the second column of `capture-index.tsv`. The two files that are committed (`openalex-LICENSE.txt`, the Figshare JSON) can be compared byte for byte.
- `verification/ror/raw-capture/` is treated the same way: the two ROR HTML pages (132,394 bytes each) are not staged; their URLs and sha256 are in that folder's README.
