# DBLP schema notes (dataset-engineer)

Schema notes version: `dblp-schema-notes/1`. Upstream schema: `dblp-2023-06-28.dtd` (committed in `datasets/schemas/dblp/`, sha256 `03ec35cb...f897d`, md5 `96e4283e71886dec2173718957293648` equals the md5 Dagstuhl publishes). The DOCTYPE of release `2026-11-01` names that DTD.

Scope: what the raw files contain and where the linkage inputs live. Parsing and normalization belong to `hadoop-engineer`; match policy belongs to `entity-resolution-engineer`.

## Source format

- One XML file, gzip compressed. Root `dblp`. The DTD declares these record elements: `article`, `inproceedings`, `proceedings`, `book`, `incollection`, `phdthesis`, `mastersthesis`, `www`, `person`, `data`.
- XML header declares `ISO-8859-1`. Characters outside Latin-1 and many accented letters appear as entity references (`&uuml;`, `&#8230;`) that the DTD declares. A parser must load the DTD or resolve entities itself; `xmllint --valid --path datasets/schemas/dblp` does.
- The real file writes `</rec><nextrec ...>` on one physical line. Line-oriented splitters must not assume a record starts at a line start. The committed sample puts the closing tag and the next opening tag on separate lines (this is the only normalization applied).

## Fields used for linkage (observed in the 76-record sample)

| DBLP location | Meaning | Domain field it feeds (README core data model) | Observed in sample |
|---|---|---|---|
| `@key` on the record element | DBLP key, `conf/dac/...` | `WorkRecord.sourceRecordId` | 76 of 76 |
| `@mdate` on the record element | last modification date | provenance / change detection | 76 of 76 |
| `title` | title text (often ends with a period) | `WorkRecord.title`, `normalizedTitle` | 76 of 76 (the 3 stubs have a title only) |
| `author` (ordered) | author mention; document order is the author sequence | `AuthorMention.ordinal`, `rawName` | 187 elements |
| `author/@orcid` | ORCID iD asserted by DBLP | `AuthorMention.orcid` | 46 of 187 |
| trailing 4-digit suffix in author text (`Manish Singh 0001`) | DBLP homonym disambiguation, part of the raw name | `rawName` (kept raw) | present |
| `ee` | electronic edition URL; a DOI when it starts with `https://doi.org/` | `WorkRecord.doi` | 44 of 44 `inproceedings` have one |
| `year` | publication year | `WorkRecord.year` | 73 of 76 (the 3 stubs have none) |
| `booktitle` | venue for `inproceedings`, `incollection`, `proceedings` | `WorkRecord.venueId` input | 44 of 44 `inproceedings` |
| `journal` | venue for journal articles | `WorkRecord.venueId` input | NOT-OBSERVED in the sample (its 3 `article` records are stubs) |
| `crossref` | key of the parent `proceedings` record (a DBLP key, not the Crossref service) | link work to venue record | 44 of 44 `inproceedings` |
| `pages`, `volume`, `series`, `publisher`, `isbn` | bibliographic detail | not core fields | varies |

`WorkRecord.arxivId` has no DBLP field in the sample; arXiv identifiers, if present, would be inside `ee` URLs (NOT-OBSERVED in the sample).

## Record shapes in the sample

Per record element: `inproceedings` 44, `incollection` 6, `book` 6, `proceedings` 8, `article` 3 (dblpnote stubs with only a title), `phdthesis` 3, `mastersthesis` 3, `data` 3. Full counts of attributes and child elements are in `observed-fields.json` (derived by `datasets/scripts/gen_observed_schema.py`; the input sha256 is recorded inside).

## Known traps for parser authors

- Stubs: keys under `dblpnote/` are placeholder `article` records (`(was never published)`, `(error)`). They are not works with authors.
- `ee` can hold several URLs per record and non-DOI URLs; pick DOIs by prefix, do not assume the first `ee` is a DOI.
- DOI case varies (`10.1109/DAC18072.2020.9218559`). OpenAlex returns lower case. Compare after the entity-resolution policy's normalization, not here.
- `www` and `person` records (author pages, aliases, the usual home of person-level ORCID data) are not in the sample; the head of the file holds none.
- The sample is a head sample of one venue (`conf/dac`) plus the first records of other groups; see the manifest for limitations.
