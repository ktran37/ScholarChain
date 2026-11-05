# Crossref schema notes (dataset-engineer)

Schema notes version: `crossref-schema-notes/1`. No machine-readable Crossref schema was read, so the fields below are derived from the committed sample (40 works, all `proceedings-article`, live REST API data retrieved 2026-11-04). The per-path inventory with counts and JSON types is in `datasets/schemas/crossref/observed-fields.json`.

Scope: where linkage inputs live. Normalization and matching belong to `entity-resolution-engineer`; parsing to `hadoop-engineer`.

## Source format

- Sample: the `message` object of `GET https://api.crossref.org/works/{doi}`, one JSON object per line, keys sorted. The `abstract` field is removed from every record (none was present in this sample).
- Public data file (not fetched): JSON Lines in `.tar.gz` archives; the file is the "March 2026 Public Data File" (records registered up to and including part of March 2026), about 180 million records.

## Fields used for linkage (observed in the sample)

| Path | Meaning | Domain field | Observed |
|---|---|---|---|
| `DOI` | DOI as registered (case varies) | `WorkRecord.doi`, `sourceRecordId` | 40 of 40 |
| `title[]` | title (array of strings) | `title`, `normalizedTitle` | 40 of 40 non-empty |
| `author[]` (ordered) | author mentions | `AuthorMention.ordinal` | 154 entries |
| `author[].given`, `family` | split name | `rawName` | given 154, family 154 of 154 |
| `author[].sequence` | `first` or `additional` | ordering check | present |
| `author[].ORCID` | `https://orcid.org/...` URL | `AuthorMention.orcid` | 26 of 154 |
| `author[].authenticated-orcid` | whether the iD was authenticated | evidence strength input | key present on 26 of 154 authors (26 of the 26 with ORCID) |
| `author[].affiliation[]` | affiliation name objects | `affiliationRaw` | non-empty for 92 of 154 |
| `issued.date-parts[0][0]` | year | `year` | 40 of 40 |
| `container-title[]` | venue (proceedings title) | `venueId` input | 40 of 40 non-empty |
| `type` | work type | filter | all `proceedings-article` |
| `reference[]` | cited references | optional citation edges | 26 of 40 records |
| `funder[]` | funders | optional | 8 of 40 |
| `license[]` | license objects | optional | 37 of 40 |
| `indexed.date-time` | Crossref index time | change detection | 2024-08-06 to 2026-10-31 |

## Known traps for parser authors

- Titles and container titles are arrays, not strings.
- `DOI` case is not normalized by the source; OpenAlex returns lower case.
- `author[].ORCID` is a URL, not a bare iD.
- Abstracts are intentionally absent; do not expect an `abstract` field in committed data.
- A DOI registered with another agency (for example DataCite) returns HTTP 404 from this API; none occurred in the sample.
- The sample is live API data, not the March 2026 public data file.
