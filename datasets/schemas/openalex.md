# OpenAlex schema notes (dataset-engineer)

Schema notes version: `openalex-schema-notes/1`. No machine-readable OpenAlex schema was read, so every field below is derived from the committed sample (40 works, 30 authors; live API data retrieved 2026-11-04). The field inventory with per-path counts and JSON types is in `datasets/schemas/openalex/observed-fields.json`.

Scope: where linkage inputs live. Normalization and matching belong to `entity-resolution-engineer`; parsing to `hadoop-engineer`.

## Source format

- Snapshot: JSON Lines, gzip parts at `s3://openalex/data/jsonl/<entity>/updated_date=YYYY-MM-DD/part_NNNN.gz` (observed in the snapshot manifest). Snapshot date `2026-10-14`.
- Sample: API responses, one JSON object per line, keys sorted. `abstract_inverted_index` is `null` in every record (redacted by design).
- IDs are URLs: works `https://openalex.org/W...`, authors `https://openalex.org/A...`. The DOI field is a lower-case `https://doi.org/` URL.

## Works: fields used for linkage

| Path | Meaning | Domain field | Observed |
|---|---|---|---|
| `id`, `ids.openalex` | OpenAlex work ID | `WorkRecord.sourceRecordId` | 40 of 40 |
| `doi`, `ids.doi` | primary DOI (lower case URL) | `WorkRecord.doi` | 40 of 40 |
| `locations[].id` (`doi:10.1145/...`) | alias DOIs of merged duplicates | extra DOI evidence | 8 of 40 works carry the DBLP DOI only here |
| `title`, `display_name` | title | `title`, `normalizedTitle` | 40 of 40 |
| `publication_year` | year | `year` | 40 of 40 |
| `authorships[]` (ordered) | author mentions | `AuthorMention.ordinal` | 154 entries |
| `authorships[].author.id` | OpenAlex author ID | `AuthorMention.externalIds["openalex"]` | 146 of 154 (8 authorships have no author ID) |
| `authorships[].author.orcid` | ORCID iD (URL form) | `AuthorMention.orcid` | 111 of 154 |
| `authorships[].author.display_name`, `raw_author_name` | name as given | `rawName` | 154 of 154 |
| `authorships[].author_position` | `first` (40), `middle` (74), `last` (40) | ordering check | 154 of 154 |
| `authorships[].institutions[]` | resolved institutions | `AuthorMention.affiliationRaw` input, `Institution` | 124 of 154 |
| `authorships[].raw_affiliation_strings` | affiliation text as given | `affiliationRaw` | 135 non-empty of 154 |
| `primary_location.source` | venue (`Source`) | `WorkRecord.venueId` input, `Venue` | 39 of 40 |
| `topics[]` | topic (id, display_name, field, subfield, domain, score) | `Topic` | 40 of 40 |
| `referenced_works` | cited work IDs | optional citation edges | 36 of 40 non-empty |
| `updated_date`, `created_date` | record timestamps | change detection | range 2026-09-29 to 2026-11-04 |

`institutions` at the top level of a work is empty in all 40 records; institutions are on the authorships.

## Authors: fields used for linkage

`id`, `orcid`, `display_name`, `full_name`, `display_name_alternatives`, `raw_author_names`, `observed_orcids`, `block_key`, `works_count`, `last_known_institutions` (25 of 30 non-empty), `affiliations` (28 of 30 non-empty), `topics`, `updated_date`. 22 of 30 author records have an `orcid`. `block_key` is an OpenAlex-supplied field; it is not a ScholarChain blocking key and the entity-resolution policy decides whether to use it.

## Known traps for parser authors

- DOI aliasing: 8 of 40 DBLP DOIs (ACM `10.1145/...`) resolve to a work whose primary `doi` is another DOI (IEEE `10.1109/...`). Matching only on `doi` loses these; the requested DOI is in `locations[].id`.
- ORCID values are URLs (`https://orcid.org/0000-...`), not bare iDs.
- 8 of 154 authorships have no author ID, so they cannot be linked through `author.id`; their names remain in `raw_author_name`.
- `content_urls` is `null` here (the docs say the field exists only at serve time and is absent from the snapshot).
- A sample record can have a later `updated_date` than the 2026-10-14 snapshot; the sample is not byte-reproducible from the snapshot.
