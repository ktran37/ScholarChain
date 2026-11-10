# Phase 5 supplemental review worksheet

Use this worksheet to start the human review for full Phase 5 acceptance. The existing 200 labels remain the baseline. This shortlist contains unreviewed candidates drawn from the existing expanded queue. Selection uses queue metadata and does not establish ground truth.

## Baseline coverage

| Task | Partition | MATCH | NON_MATCH |
|---|---|---:|---:|
| Researcher identity | Calibration | 114 | 14 |
| Researcher identity | Held out | 45 | 0 |
| Work resolution | Calibration | 21 | 0 |
| Work resolution | Held out | 6 | 0 |

Counts are from the round 55 frozen split tied to the signed labels. The baseline split file SHA-256 is `45201c7041e369436c8c1cad75e224d537b4ccfac2a05ac8d424299a309476e3`.

## Supplemental pairs

Find each pair ID in the [expanded review sheet](../../../../../modules/entity-resolution/review-queue-expanded-v1/review-sheet.csv). Use the underlying source evidence to decide each label. Enter your decisions and reviewer metadata in a separate copy of the [expanded labels template](../../../../../modules/entity-resolution/review-queue-expanded-v1/labels-template.csv). The candidate list does not establish which partition a pair will enter or guarantee sufficient coverage.

| Task | Pair ID | Review sheet row |
|---|---|---:|
| WORK_RESOLUTION | `pair-0622bbf775734a3252f9847557b0d5df` | 544 |
| WORK_RESOLUTION | `pair-15d0373695803149f25adb63dbe3ec92` | 553 |
| WORK_RESOLUTION | `pair-2286e61878f60639dd34f3486e81a4bd` | 558 |
| WORK_RESOLUTION | `pair-26b289cdad400061b665aae791933b4a` | 561 |
| WORK_RESOLUTION | `pair-5cf0c427a9919ec970c7b9c258207303` | 581 |
| WORK_RESOLUTION | `pair-67b78d1b7762f4b52b0506989f2fd17b` | 586 |
| WORK_RESOLUTION | `pair-784fb6f59d45d42210e3f9d6102aa2d6` | 593 |
| WORK_RESOLUTION | `pair-a7793f10fbf3bf45680e072ced8e9763` | 616 |
| WORK_RESOLUTION | `pair-a8c6ae6b2bf26e8eeec83ef766ced38c` | 617 |
| WORK_RESOLUTION | `pair-b126e1cdb0830c73244fbc6599f023b0` | 623 |
| WORK_RESOLUTION | `pair-c1a1adca1edf08e89d40615f754db978` | 632 |
| WORK_RESOLUTION | `pair-cba94c3163517788fbf7965a7e74890e` | 639 |
| WORK_RESOLUTION | `pair-d7e9f7e55e26168e2572c6993bc819cd` | 652 |
| WORK_RESOLUTION | `pair-ec1999d3d296bfb89b252ddae44d4701` | 661 |
| RESEARCHER_IDENTITY | `pair-0464925daee81bcf69006367d86e069f` | 12 |
| RESEARCHER_IDENTITY | `pair-0de63b7c85aeb50ed8af8df99198388e` | 27 |
| RESEARCHER_IDENTITY | `pair-10a7bc2be7d16fdcacdee86c9876c014` | 32 |
| RESEARCHER_IDENTITY | `pair-2f5bf65c09229b6a3efbb1e2b3d85aa9` | 89 |
| RESEARCHER_IDENTITY | `pair-596002d8c64bd34da6d6264b5d2e1738` | 184 |
| RESEARCHER_IDENTITY | `pair-7d59cb2fab0a9a297c8d58aa0e68e338` | 261 |
| RESEARCHER_IDENTITY | `pair-7ff23b13f362ba186a593fe609ed49c2` | 268 |
| RESEARCHER_IDENTITY | `pair-8a6d8907762d4277068fb2b7ae27571b` | 285 |
| RESEARCHER_IDENTITY | `pair-94d363c26dd1bc3eff309b16735a7be1` | 304 |
| RESEARCHER_IDENTITY | `pair-a3070f1f07ee43785c3d5e5fcb58bf89` | 340 |
| RESEARCHER_IDENTITY | `pair-b5e99245b2ba4f325932cb446f6ba4e1` | 386 |
| RESEARCHER_IDENTITY | `pair-bddc6223cc8086a341697681558e264d` | 406 |
| RESEARCHER_IDENTITY | `pair-cb273badad06d4a70d5ed1badf8dff3c` | 433 |
| RESEARCHER_IDENTITY | `pair-d021969bdd96ad515ef413ec336929bd` | 448 |
| RESEARCHER_IDENTITY | `pair-e114a6b9f14fe74aec9e44e10b3dd974` | 482 |

## Fresh review for item 3

Review the three pairs against the [supporting evidence](../../verification/flagged-label-supporting-evidence.md) and the [signed OpenAlex rule](../../human-direction-2026-11-09-location-rule.md). Record the disposition and source rationale for each pair. CSV row numbers count the header as row 1.

| Baseline CSV row | Pair ID | Reviewer disposition and rationale |
|---|---|---|
| 28 | `pair-3eedee75b3fa65dd488dfae8bf28928a` | Retain MATCH |
| 69 | `pair-c7ce3901c72488f1022c72449a000221` | Retain MATCH |
| 178 | `pair-f9a63488dfecc63adcdd8cf49a8c6f12` | Retain MATCH |

The user confirmed these dispositions in chat on 2026-11-09. The supporting evidence note documents the shared OpenAlex author ID `A5104065501` across the two papers.

## After human review

Validate the supplemental labels against the exact queue, reconcile the signed baseline and any adjudications, and freeze a new grouped split with a separate manifest. Check coverage by task and partition before using held-out results. The shortlist is an initial review set. Check CJK coverage and candidate-generation endpoint coverage separately.

Use calibration data for policy selection and hold the held-out data for final evaluation. Save bound evaluation and recall results with denominators, sensitivity and error analysis, deterministic replay evidence, and the Phase 6 handoff. Then obtain an independent final-tree review and record human acceptance separately.
