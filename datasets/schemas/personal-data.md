# Personal data in the committed dataset samples, and the removal procedure

Owner: dataset-engineer. Responsible maintainer: the repository owner, GitHub user `ktran70`. Date: 2026-11-05.

This is a factual note, not legal advice and not a compliance statement. It does not decide whether any
data protection law applies to this project.

Placement: the manifest validator rejects any file directly under `datasets/` that is not accounted for,
and the only way to account for a notes file is a dataset `schema` block. This note therefore lives at
`schemas/personal-data.md` and is listed under `datasets.dblp.schema.reference_files` (with its sha256)
in `dataset-manifest.yaml`. It covers all four datasets.

## 1. What the samples contain

The samples under `datasets/samples/` exist only to test the pipeline (parsers, linkage, schemas). They
are small, bounded extracts. Counts below were recomputed on 2026-11-05 from the committed files with a
read-only `python3 -I` script (regex over `<author ...>` start tags for DBLP; JSON parsing of each line
for OpenAlex and Crossref) and match the figures in the manifest `privacy` entries.

The second and third columns count elements or authorship entries, not distinct people.

| Sample file | Real-person name entries (elements or authorships, not distinct people) | Entries carrying an ORCID iD of a real person | Source and licence (manifest entry) |
|---|---|---|---|
| `samples/dblp/dblp-2026-11-01-sample.xml` | 187 `<author>` elements (and 25 `<editor>` elements) | 46 `<author>` elements carry an `orcid` attribute | DBLP, CC0 1.0 (`datasets.dblp.license`; secondary ODC-By 1.0) |
| `samples/openalex/openalex-works-sample.jsonl` | 154 authorships (40 works) with author names and affiliation strings | 111 of 154 authorships have `author.orcid` set | OpenAlex, CC0 (`datasets.openalex.license`) |
| `samples/openalex/openalex-authors-sample.jsonl` | 30 author records with names, OpenAlex IDs, institutions | 22 of 30 have `orcid` set | OpenAlex, CC0 |
| `samples/crossref/crossref-works-sample.jsonl` | 154 author entries (40 works) with given/family names and affiliation strings | 26 of 154 author entries have `ORCID` set | Crossref metadata, described by Crossref as public-domain facts / CC0 (`datasets.crossref.license`) |
| `samples/expansion/crossref-works-expansion.jsonl` (Phase 5 stratum B, 30 works) | 146 author entries (30 works) with given/family names and affiliation strings (130 with an affiliation) | 0 of 146 author entries have `ORCID` set | Crossref metadata, same licence as the row above (`datasets.crossref.expansion`) |

The same people can appear in more than one file, so the rows must not be added together as a count of
distinct individuals. No distinct-person count was computed.

The ORCID sample (`samples/orcid/orcid-synthetic-*.xml`) is synthetic: three invented researchers with
placeholder names and iDs in the 9999-0000-0000-* range. It names no real person. `samples/orcid/source-record/`
holds Figshare metadata about the ORCID Public Data File, not ORCID person records.

No real ORCID record is committed. The ORCID iDs listed above are the ones that DBLP, OpenAlex
and Crossref themselves publish; no committed file expands them to ORCID profiles.

A bounded real subset is held in the git-ignored cache only, under the human-signed record
`docs/agent-runs/phase-17/human-gate-orcid-real-subset.md` (Decision: ACCEPTED, 2026-11-28). One anonymous
run on 2026-11-28 wrote 63 minimised public records (of 138 selected iDs; it stopped on the per-response
byte cap at request 64, and by human decision there is no second run) to `datasets/.cache/orcid/real-2026-11-28/`.
They keep names, employment organisation and country, and work titles, years, journals and self DOIs;
e-mails, addresses, keywords, biography, URLs, other names and every other section are dropped, and raw
response bodies are hashed, not stored. Only counts, run manifests and sha256 digests may be committed;
any run manifest is checked for names and iDs before commit. Deletion rule (from the record): the human
deletes `datasets/.cache/orcid/real-*` and the local run outputs that contain real ORCID data after the
course grade is final, and no later than 2026-12-31. Details: `datasets.orcid.subset_rule.integrated_run`
and `datasets.orcid.license.sample_redistribution` in the manifest.

## 2. Licence position, stated carefully

- CC0 on a dataset is a copyright and database-rights dedication by the publisher. It does not itself
  address personal-data rules, and it does not say that the people named have agreed to any use.
- The ORCID entry (`datasets.orcid.license`) records that the Public Data File is CC0 with the privacy and
  publicity rights of the individuals NOT waived. The ORCID Public Data File Use Policy is at
  https://info.orcid.org/public-data-file-use-policy/ (also in the manifest). The ORCID file is not
  redistributed here; the point is recorded because ORCID iDs from other sources identify the same people.
- The manifest `privacy` entries for each dataset say to treat ORCID iDs as personal identifiers, use them
  only for identity linkage within the research purpose, and not to treat a name match as proof of identity.

## 3. Local cache

`datasets/.cache/` is git-ignored and is not part of the repository. It may hold larger extracts with the
same kind of data (for example the DBLP head extract written by `fetch_dblp_sample.py --extract`; the
manifest records 235225 author-element lines, 116456 with an `orcid` attribute, as counted by line in that
extract; the file is about 44.7 MB). The cache also holds older copies of sample files whose names match
committed files but whose bytes differ from the committed ones (11 such files, per
`docs/agent-runs/phase-03/verification/cache-inventory/README.md`); the committed versions are the ones the
manifest hashes, and the reason for each difference is not established. Everything in the cache stays
ignored and must not be committed, copied into the repository, or published. (The pinned ORCID XSDs in
the cache are needed for validation; see `schemas/orcid.md`.)

## 4. Removal request: what the repository supports

The responsible maintainer is the repository owner, GitHub user `ktran70`. Requests go through an issue in
this repository's issue tracker. No email address or legal process is defined in this repository, and none
is invented here.

Do NOT post personal details publicly in the issue. Give only the minimum needed to identify the record,
for example a DBLP key, a DOI or an OpenAlex author id. Do not include contact details, documents, or an
ORCID iD together with personal information beyond what is already in the sample. If more detail is
needed, the maintainer will state a private follow-up route in the issue.

The maintainer decides and approves any change; this file does not. This note does not promise automatic
erasure, and it does not promise blanket exclusion of any person or record. A request is assessed on its
own facts. A request that involves git history needs a separate assessment (see the git history limitation
below).

Steps the repository supports once the owner has approved a removal:

1. Identify the record. Locate the person with a read-only search of `datasets/samples/**` and note
   file and record id:
   - DBLP: the enclosing record `key` attribute in `dblp-2026-11-01-sample.xml`; the DOI order file
     `dblp-2026-11-01-sample-dois.txt` lists the DOIs of the 40 linked `conf/` records.
   - OpenAlex works: the work `id`/`doi`; OpenAlex authors: the author `id` (`https://openalex.org/A...`).
   - Crossref: the work `DOI`.
2. Find the generator. Each sample's `*.provenance.json` records the script, selection rule and counters.
   The scripts are `datasets/scripts/fetch_dblp_sample.py`, `fetch_openalex_sample.py` and
   `fetch_crossref_sample.py` (listed in the manifest). The Phase 5 expansion sample
   `samples/expansion/crossref-works-expansion.jsonl` is generated by `datasets/scripts/fetch_expansion_sample.py`
   (its `commit` step reads the untracked cache written by its `stratum-b` step).
3. Regenerate without the record. Not supported today, see the limitation below.
4. After any regeneration that changes a sample, update that file's `sha256` and `bytes` (and `records`
   where it changes) in `dataset-manifest.yaml`, and the provenance sidecar written by the script.
5. Re-run `python3 -I datasets/scripts/validate_manifest.py --xml-checks` and `--self-test`; both must pass.

### Limitation: the scripts have no exclusion list

None of the three sampling scripts, and not the Phase 5 expansion script `fetch_expansion_sample.py`, has an
option to exclude a record, an author or a DOI (checked by reading their command-line options:
`--max-bytes`/`--max-works`/`--max-authors`/`--max-dois`, `--refresh`, `--verify`, `--extract`, `--dry-run`,
`--retrieval-date`; the expansion script has `stratum-b`, `commit` and `summary`). Consequences:

- Re-running a script with `--refresh` applies the same selection rule and will normally select the same
  record again. For DBLP the selection is a fixed prefix of a pinned release, so the record returns
  deterministically.
- The OpenAlex and Crossref samples are derived from the DBLP DOI order file; removing a DBLP conf record
  changes which DOIs are requested, and live API data can drift between runs, so hashes can change for
  reasons unrelated to the removal.
- Editing a sample file by hand would break its provenance sidecar and the manifest hash, and is not a
  supported procedure.

Making the procedure real needs a code change: an exclusion input (for example a file of DBLP keys, DOIs and
OpenAlex author ids) read by the three scripts, recorded in the provenance sidecar, and covered by tests.
That is a follow-up for the dataset-engineer under a new work order; it was not done here.

### Limitation: git history

A regenerated sample changes the working tree only. Earlier commits still contain the old file contents.
Whether and how to remove them from history needs a separate assessment by the maintainer and is outside
this procedure; no outcome is promised.
