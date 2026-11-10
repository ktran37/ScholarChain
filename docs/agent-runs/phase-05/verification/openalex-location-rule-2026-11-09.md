# OpenAlex location evidence rule for this batch (recorded 2026-11-09)

Status: evidence rule recorded at the labeler's direction. It is NOT part of the signed label provenance record (`human-gate-label-provenance.md`), and it does not change any signed label.

Written for: the human approver and the code reviewer.

The labeler confirmed this direction on 2026-11-09 in the [signed direction record](../human-direction-2026-11-09-location-rule.md).

## Rule (as directed by the labeler, 2026-11-09)

1. For this batch, two DOIs that both appear in the `locations` of one OpenAlex work count as same-work evidence when the bibliographic details corroborate that relationship (title, year, venue or pages, and author list agree).
2. For RESEARCHER_IDENTITY pairs, the rule is not enough on its own. The records must also identify the same author, by an identifier shared across the records (ORCID or OpenAlex author ID) or by a corroborated name, position and coauthor set on the same paper.
3. Where an author order differs between sources, the difference must be disclosed in the evidence note, and identity across positions must be explained.

## Scope

- Applies to the flagged-label rows covered in `flagged-label-supporting-evidence.md` (clarifications dated 2026-11-09) and the worksheet `flagged-label-evidence-worksheet.csv`.
- Does not apply to any future batch without its own recorded decision.

## Application to reviewed rows

- Row 168 (`pair-4559aee798e0aac9d6d75f1859ba7f56`, NON_MATCH): support is weaker. Jiawei Liu and Jiwen Liu have different given names and affiliations, but no identifier ties Jiwen Liu to any local record. The signed label is retained; the weaker support is recorded here for the human decision.
- Rows 28, 69, 178 and 65 rest on OpenAlex author ID A5104065501 linking two papers (cross-paper identity). The [supporting evidence note](flagged-label-supporting-evidence.md) documents the two paper-level matches and the shared author ID supporting all four rows.
- Row 45: OpenAlex lists both DOI locations, and the title, year, venue and author order corroborate the same-work match. DBLP lists pages 315–320, OpenAlex lists 315–315, and Crossref lists 315. The cause of the pagination difference remains unverified.
- Row 84: the two records list the same five authors in a different order. DBLP lists Otten fourth and OpenAlex fifth. The initial-compatible name and shared coauthor roster support the identity across positions. The position difference is documented in the supporting evidence note.

## Signed labels

The 200 signed labels in `batch-labels-reviewed.csv` are unchanged. The provenance attestation (`human-gate-label-provenance.md`) covers the labels file by its hash and does not cover this rule.
