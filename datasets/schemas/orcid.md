# ORCID schema notes (dataset-engineer)

Schema notes version: `orcid-schema-notes/1`. Upstream schema: ORCID record 3.0 XSDs, pinned by SHA-256 in `datasets/schemas/orcid/xsd-pins.json` (25 files from `ORCID/orcid-model` at commit `cc7e9f18b72307a7861c8e0e6f641d83aaa01a63`; restored into `datasets/.cache/orcid/xsd-cc7e9f18/` by `fetch_orcid_xsd.py`, not committed because the files carry an "MIT-Style License" header and the repository reports no SPDX license).

Scope: record shape and linkage inputs. Parsing belongs to `hadoop-engineer`. No real ORCID record is committed. A bounded real subset is held in the git-ignored cache only: `fetch_orcid_public_records.py` ran once on 2026-11-28 under the human-signed record `docs/agent-runs/phase-17/human-gate-orcid-real-subset.md` and wrote 63 minimised record-3.0 XML files (from `https://pub.orcid.org/v3.0/<iD>/record`; 138 iDs selected, stopped on the per-response cap at request 64) to `datasets/.cache/orcid/real-2026-11-28/records/orcid-real-<iD>.xml`. They keep the original element names and namespaces and only the fields the Hadoop ORCID parser reads (rule `orcid-record-minimise/1`; see the script docstring). Deletion rule (from the record): the human deletes `datasets/.cache/orcid/real-*` and the local run outputs holding real ORCID data after the course grade is final, and no later than 2026-12-31. See the manifest, `subset_rule.integrated_run`, `license.sample_redistribution` and `privacy`.

## Prerequisite of a zero-skip `validate_manifest.py --xml-checks` run

The ORCID XSD check in `python3 -I datasets/scripts/validate_manifest.py --xml-checks` reads the pinned XSDs from `datasets/.cache/orcid/xsd-cc7e9f18/`. That directory is git-ignored and is populated by:

`python3 -I datasets/scripts/fetch_orcid_xsd.py`

This needs network access, fetches 25 files (about 140 KB) and verifies each against `datasets/schemas/orcid/xsd-pins.json` (upstream commit `cc7e9f18`). Without it the ORCID XSD check is reported as SKIP, and a SKIP fails the run unless `--allow-skip` is given. A zero-skip run on a fresh clone therefore needs this fetch first.

The XSDs are NOT committed, because their redistribution license has not been verified (the files carry an "MIT-Style License" header and the upstream repository reports no SPDX license). Human decision of 2026-11-05: defer committing them until the license is verified. Until then `datasets/.cache/orcid/xsd-cc7e9f18/` must not be deleted (if it is, re-run the fetch before validating). The DBLP DTD check uses the committed `schemas/dblp/dblp-2023-06-28.dtd` and does not need the cache.

## Real Public Data File layout (from the Figshare record `samples/orcid/source-record/figshare-article-34697766.json`)

- Release `ORCID_2026_10`, snapshot "as of October 13, 2026", published 2026-10-22, license CC0 1.0.
- `ORCID_2026_10_summaries.tar.gz` (57290954546 bytes; 919.19 GB uncompressed): `summaries/[3 digits]/[iD].xml`. The 3 digits are the last three characters of the iD without hyphens (the record's own example: iD `0000-0001-5727-2427` is at `summaries/427/0000-0001-5727-2427.xml`).
- `ORCID_2026_10_activities_{0..9,X}.tar.gz` (11 files, about 20 to 23 GB each, 4,466 GB uncompressed in total): `[checksum]/[3 digits]/[iD]/[activity type]/[iD]_[activity_type]_[putcode].xml`, where the first level is the iD's check character.
- Format is XML only (the bulk-data page says XML only since 2018).

## Synthetic sample (committed)

Three records, one XML file each: `9999-0000-0000-0000` (Ada Synthetica), `9999-0000-0000-0019` (Bao Placeholder), `9999-0000-0000-0027` (Chidi Example). They are invented, carry a `SYNTHETIC` marker in an XML comment and in every `common:source-name`, and validate against the pinned `record-3.0.xsd` with `xmllint --schema`. They are `record:record` documents with a `person:person` block and an `activities:activities-summary` block (employments and works). Shapes covered on purpose:

| Case | Where |
|---|---|
| credit name and other names | record 0 (`A. Synthetica`, `Ada B. Synthetica`), record 2 (two other names) |
| current and ended employment | record 1 (ended 2023 at Institute B, current at University A) |
| a work shared by two iDs with the same DOI | `10.SYNTHETIC/scholarchain-orcid-0002` in records 0 and 1 |
| a work with no external identifier | record 2 (title-only linkage) |
| a non-resolvable DOI | `10.SYNTHETIC/...` (non-numeric prefix; a DOI normalizer should reject it) |
| a record with no employment | record 2 |

## Fields used for linkage

| XML location (local names) | Meaning | Domain field |
|---|---|---|
| `record/orcid-identifier/path` | the iD, 16 characters with hyphens, last may be `X` | `CanonicalResearcher.externalIds["orcid"]`, `AuthorMention.orcid` |
| `person/name/given-names`, `family-name`, `credit-name` | names | `rawName` inputs |
| `other-names/other-name/content` | name variants | `nameVariants` |
| `activities/employments/affiliation-group/employment-summary/organization/name`, `address/*` | affiliation | `affiliationRaw`, `Institution` |
| `employment-summary/start-date/year`, `end-date/year` | affiliation period | time-aware affiliation evidence |
| `activities/works/group/external-ids/external-id` (`external-id-type` = `doi`) | work identifier | `WorkRecord.doi` |
| `work-summary/title/title` | work title | `WorkRecord.title` |
| `work-summary/type`, `publication-date/year`, `journal-title` | type, year, venue | `year`, `venueId` input |

## Rules a consumer must respect

- iD check digit: ISO 7064 MOD 11-2 over the first 15 digits (implemented in `gen_orcid_synthetic.py`; all three synthetic iDs pass it). The ORCID page that documents the structure returned HTTP 403, so the reserved or assigned ranges are NOT-OBSERVED; `9999-` is an assumption chosen to stay outside iDs seen in the other samples.
- The same iD appears elsewhere in other forms: DBLP `author/@orcid` (bare iD), OpenAlex `author.orcid` and Crossref `author[].ORCID` (both `https://orcid.org/...` URLs). Compare iDs after stripping the URL prefix; that normalization is entity-resolution policy.
- Only `visibility="public"` data exists in the Public Data File. No e-mail data is modelled: the XSD requires an `emails` element, which the synthetic records leave empty.
