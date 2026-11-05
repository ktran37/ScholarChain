# `datasets/.cache/` origin inventory (read-only)

Done by the orchestrator on 2026-11-05 at the human's request ("keep the cache ignored and unused pending an origin inventory; do not delete it yet; identify schemas needed for verification first"). Nothing was deleted, moved or modified. The script (`cache-inventory.py`) reads file names, sizes and sha256 only and compares each file with the committed copy of the same name; its output is `cache-inventory.log`; `xsd-pin-check.log` checks the pinned XSDs. The cache is git-ignored (`.gitignore`) and not part of any commit.

## What is in it (68 files, 46,046,225 bytes)

Group sizes: 25 + 25 + 1 + 3 + 11 + 3 = 68.

| Group | Files | Origin and status |
|---|---|---|
| `orcid/xsd-cc7e9f18/**` (ORCID record 3.0 XSDs) | 25 | **Needed by verification.** Fetched by `datasets/scripts/fetch_orcid_xsd.py` against `datasets/schemas/orcid/xsd-pins.json` (upstream commit `cc7e9f18`); all 25 files match their pinned sha256 (`xsd-pin-check.log`: 25 match, 0 mismatch, 0 missing). Used by `validate_manifest.py --xml-checks` (`check_xml`, lines 721-726 for the cache lookup and skip) and `gen_orcid_synthetic.py` (line 244) |
| `orcid/xsd/**` | 25 | Older copy of the same XSD set from an earlier run (2026-11-04 15:14; `common-3.0.xsd` differs from the pinned copy by one byte: 37064 vs 37063). **No script reads this directory** (scripts use `xsd-<commit8>`). Origin: an earlier fetch, not recorded |
| `dblp/extract/dblp-2026-11-01-head-8388608.xml` | 1 | The 44,654,124-byte DBLP head extract with real names and ORCID iDs, written by `fetch_dblp_sample.py --extract` (documented in the manifest, line 120 and 184). Regenerable; not used by the validator. This is the large real-person-data file |
| Copies byte-identical to committed samples | 3 | `crossref/crossref-works-sample.jsonl`, `dblp/dblp-2026-11-01-sample-dois.txt`, `dblp/dblp-2026-11-01-sample.xml` |
| Same file name as a committed file but **different bytes** | 11 | The OpenAlex works and authors samples and their provenance files, the Crossref, DBLP and ORCID provenance files, the three ORCID synthetic XML files, and `dblp/dblp-2023-06-28.dtd` (the committed DTD is under `schemas/dblp/`). These are earlier-run outputs; the committed versions are the ones the manifest hashes. Reason for each difference not established |
| No committed counterpart by name | 3 | `dblp/dblp.dtd` (same bytes as the cached `dblp-2023-06-28.dtd`), `dblp/extract/dblp-2026-11-01-head-8388608.provenance.json`, `orcid/figshare-article.json` (sha256 `ea541de46f19b9b3...`, the same hash as the committed `samples/orcid/source-record/figshare-article-34697766.json` and as today's live capture, `../web-check/`) |

All files are dated 2026-11-04 (15:03 to 23:05 local). That the 25 pinned XSD files and the DBLP extract come from the documented scripts is supported by the pins, hashes and manifest. For the 'different bytes' and 'older XSD' groups the generating run is **not recorded**, so their origin is still unestablished; this is the 'unknown origin' item in `orchestrator-summary.md` section 6.

## Finding: a gate check depends on the cache

`validate_manifest.py --xml-checks` validates the synthetic ORCID records against the pinned XSD **in the cache**. If `datasets/.cache/orcid/xsd-cc7e9f18/` is missing, that check is reported as SKIP, which is fatal without `--allow-skip`. So on a fresh clone the 'zero skips' validator run passes only after `python3 -I datasets/scripts/fetch_orcid_xsd.py` (network; 25 files, about 140 KB; hash-verified against the pins). The DBLP DTD check uses the committed `schemas/dblp/dblp-2023-06-28.dtd` and does not need the cache.

Consequences for the human decision 'keep the cache ignored and unused':

- 'Unused' is not fully true today: the 25 pinned XSD files in `orcid/xsd-cc7e9f18/` are used by verification. Everything else in the cache is unused by any script or check.
- Deleting the whole cache now would make the next `--xml-checks` run SKIP (and fail) until the XSD fetch is re-run.
- Safe ordering if the cache is ever cleaned: keep or re-fetch `orcid/xsd-cc7e9f18/` (re-fetchable, hash-pinned); the other 43 files (44 MB, mostly the DBLP extract) are not needed for verification.

Not done, by instruction: no deletion; no change to scripts, the validator or the manifest. Open choice for the human (not decided here): leave the cache as is; document the XSD fetch as a prerequisite of the zero-skip validator run (a `dataset-engineer` or `documentation-engineer` note); or later have `dataset-engineer` commit the 25 pinned XSDs under `schemas/orcid/` (about 140 KB) so verification does not depend on an ignored directory.


## Decision (human, 2026-11-05)

The XSD fetch is documented as a prerequisite of a zero-skip `--xml-checks` run (see `datasets/schemas/personal-data.md` and the dataset-engineer's note named in `orchestrator-summary.md` section 0.6). The cache is kept and must not be deleted. Committing the 25 pinned XSDs is **deferred until their redistribution license is verified** (no license header is recorded for the copies). The origin of the 'different bytes' files and the older XSD copy stays unknown; they remain ignored and unused.
