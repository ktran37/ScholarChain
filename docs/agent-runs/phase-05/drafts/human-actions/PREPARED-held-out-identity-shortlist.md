# Held-out researcher-identity candidate shortlist

The expanded queue has 78 unlabeled researcher-identity pairs in held-out. Of these, 68 compare author mentions on the same work and 10 compare mentions across work records. No pairs in the expanded queue are tagged CJK.

The 10 cross-work candidates below belong to three grouped components. Every one links an original work to a separately identified correction or erratum and shows identical or compatible author names. A correction can be a distinct work while naming the same person. The local evidence here does not support using these candidates to supply researcher-identity non-matches.

## Cross-work candidates

Row numbers refer to the [expanded review sheet](../../../../../modules/entity-resolution/review-queue-expanded-v1/review-sheet.csv), with the header counted as row 1. The list is unreviewed.

| Row | Pair ID | Author names | DOI pair |
|---:|---|---|---|
| 23 | `pair-0d39d9deb9098ff847dc488a342c4b00` | F. Delduc / F. Delduc | `10.1063/1.531796` / `10.1063/1.531810` |
| 53 | `pair-1a97488023037a4f2728081be612397e` | Felix Schweizer / Felix E. Schweizer | `10.1038/1147` / `10.1038/229` |
| 54 | `pair-1af2f1c38d0e057eea123e34379163a5` | George Augustine / George J. Augustine | `10.1038/1147` / `10.1038/229` |
| 106 | `pair-350ebdd1ac2458eb7f828b595106caff` | E. Ivanov / E. Ivanov | `10.1063/1.531796` / `10.1063/1.531810` |
| 252 | `pair-7a12fad0b21886a2f4b8b60c5ae21b18` | Andrew Czernik / Andrew J. Czernik | `10.1038/1147` / `10.1038/229` |
| 260 | `pair-7cdea6f9deb34f042b7f26acc4cc2903` | Sabine Hilfiker / Sabine Hilfiker | `10.1038/1147` / `10.1038/229` |
| 330 | `pair-a1c3a7baeefa0f28a350ee369f9706c6` | Robert H. Gowdy / Robert H. Gowdy | `10.1063/1.531092` / `10.1063/1.531223` |
| 461 | `pair-d6436ac85547071cde5b062b6ec43514` | S. Krivonos / S. Krivonos | `10.1063/1.531796` / `10.1063/1.531810` |
| 500 | `pair-e744af96dd4585ae802a0f552e91d449` | Hung-Teh Kao / Hung-Teh Kao | `10.1038/1147` / `10.1038/229` |
| 520 | `pair-f7985498370be0ac1bce800becce9a57` | Paul Greengard / Paul Greengard | `10.1038/1147` / `10.1038/229` |

## Coverage needed

For a supplemental source set, look for distinct people with similar names backed by source-traceable evidence such as different validated ORCIDs or independently corroborated identities. Include CJK author records with usable source identifiers or corroborating bibliographic evidence. Check the grouped split again if the queue changes, since new pairs can join existing groups.

## Verification

Queue SHA-256 matched the [supplemental split manifest](../../verification/supplemental-evaluation/split-manifest.json). Recomputing the grouped partition over the whole queue reproduced all 229 recorded assignments and component keys. Candidate selection used queue membership and work keys. No resolver outcomes were used.
