# How to label the 83 new hard-negative candidates — PREPARED DRAFT

Written for: the labeler and approver. Prepared by the orchestrator on 2026-11-10. These are instructions, not a record. No label is created, suggested or inferred by any agent.

## The sheet

`PREPARED-labeling-sheet-rule2-negatives-2026-11-10.csv`, 83 rows, sha256 `450ce48ff9a1478b9549cd911fe87ffa0eb62a497e1e06134439a254eaa252c3`.

| | Count |
|---|---:|
| RESEARCHER_IDENTITY | 59 |
| WORK_RESOLUTION | 24 |

Columns: `n`, `pairId`, `task`, `sideA`, `sideB`, `evidence`, `label` (blank, yours), `notes` (blank, yours).

**There is deliberately no suggestion column.** Every label on record so far was proposed by a model and confirmed by you. These 83 are the first pairs in the phase where the judgment starts with you, which is what makes them worth more as evidence than the pairs already labelled. Please do not ask me what I think a row should be before you have recorded your own decision; if you want a second opinion afterwards, that is a different and useful thing.

The sheet also carries no rule name and no category tag, checked mechanically: zero occurrences of `HARD_NEGATIVE`, `GIVEN_NAMES_INCOMPATIBLE`, `SAME_AUTHORS_DIFFERENT_TITLE`, `R5_`, `W3_`, `W4_`, `W5_`, `LIKELY_`, `POSITIVE_CANDIDATE` or `CROSS_SOURCE_DUPLICATE`. Rows stay in queue order, so the four generating rules are interleaved and there is no block of same-answer rows.

## What to write in `label`

One of exactly these, upper case:

- `MATCH` — the two sides are the same researcher (identity) or the same intellectual work (work resolution).
- `NON_MATCH` — they are not.
- `UNSURE` — the evidence available does not settle it. This is a legitimate answer and is excluded from every decisive metric. Please use it rather than guessing; a guessed label is worse than no label.

Put your reasoning in `notes`, especially for `NON_MATCH` and `UNSURE`. One clause is enough ("different affiliations and no shared identifier").

## What the two tasks ask

**RESEARCHER_IDENTITY** — is this the same person? These pairs were selected because the two mentions share a surname but have different given names, across different works, with no shared ORCID and no shared OpenAlex author id. Useful signals in the evidence: given-name compatibility (is one a plausible variant, transliteration or abbreviation of the other?), shared coauthors, affiliation, venue and year. DBLP's numeric suffix (`Younghan Lee 0001`) is DBLP's own disambiguation marker and is meaningful: two different suffixes on one surname are DBLP asserting two different people.

**WORK_RESOLUTION** — are these two records the same intellectual work? Selected because they are different work keys that resemble each other: overlapping titles below the match threshold, same venue and year with partial title overlap, or a shared author set on different titles. Distinguish genuinely:

- the same work published twice (preprint and proceedings, or an ACM and an IEEE registration of one paper) — `MATCH`
- a correction, erratum or extended version published separately from the original — these are **different works**, `NON_MATCH`
- two different papers by the same team, or two volumes of one proceedings — `NON_MATCH`

Expect some of these 83 to be genuine matches. They are questions, not an answer key, and a rule that produced only non-matches would be a rule that told you nothing.

## Known ambiguous row

Row with titles `ftd` against `ftd: An Exact Frequency to Time Domain Conversion for Reduced Order RLC Interconnect Models.` is probably one truncated title rather than two works, but that is your call and the reason it is in the sheet. The pair also appears in the earlier flagged-row evidence.

## When you are done

Fill `label` for every row, or leave a row blank and tell me, and I will carry it as unlabelled rather than assume anything. Then say so, and I will:

1. Convert your sheet into the labels format (`pairId,label,reviewer,reviewedAt,adjudicationStatus,notes`) and show you the conversion before anything downstream uses it. The reviewer name and timestamp are yours to confirm; I will not invent them.
2. Join it with your existing 200 labels. The 200 survive the queue change: `pairId` is a hash of task and the two endpoint references only, and all 200 were verified present in the regenerated 651-pair queue.
3. Re-freeze the calibration and held-out split over the combined set and check no leakage.
4. Re-run the evaluation and the candidate-recall measurement, and report precision per task and per partition with denominators.
5. Tell you honestly whether each partition now has a non-match, because that is the whole point of this exercise and the split assigns partitions, not me. If a partition is still empty we will need a second short round.

## What labeling these does NOT do

It does not accept Phase 5, adopt the regenerated queue as the committed queue (a separate decision of yours), authorize a commit, or authorize Phase 6.

## Provenance

Generated from the rule-2 queue regenerated on 2026-11-10 into a scratch directory: `review-queue.jsonl` sha256 `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e`, `review-sheet.csv` sha256 `365f35627fef35c1c6c7c36281050564033a455e12dad5a9582f754c8a9d3357`, 651 pairs, `ruleVersion review-queue-rules/2`. Both hashes match the values `entity-resolution-engineer` measured independently. The committed queue under `modules/entity-resolution/review-queue/` was NOT modified and still holds the 568-pair rule-1 queue.
