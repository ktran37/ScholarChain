# M1 source-established notice/original relationships — DRAFT

Prepared 2026-11-08. Documentation only; no signature or evaluation acceptance.

Authority: [recorded human choices](../../human-decisions-2026-11-07.md), “Approval packet choices”, M1: record the 12 notice/original pairs as source-established relationships only, not labels. This draft documents that existing instruction; it is not a new human decision record.

Local evidence: [expanded queue](../../../../../modules/entity-resolution/review-queue-expanded-v1/review-queue.jsonl) and [captured Crossref records](../../../../../datasets/samples/expansion/crossref-works-expansion.jsonl). Each listed notice title begins “Erratum:”, its `update-to` points to the original DOI, and the original's `updated-by` points back to the notice. All 12 reciprocal links were checked against the local capture when preparing this draft. No network verification was performed.

Relationship annotation for every row: **notice of original, source-established**. The adopted work-version policy treats a separately identified notice as a distinct work, but this annotation supplies no MATCH/NON_MATCH/UNSURE label and counts as zero human-reviewed evaluation pairs. HARD_NEGATIVE is a queue category, not ground truth. All listed queue label, reviewer, reviewedAt and adjudicationStatus fields remain blank.

Line locators below refer to the captured Crossref JSONL, starting at 1.

| Queue pair ID | Notice DOI / source locator | Original DOI / source locator |
|---|---|---|
| `pair-0622bbf775734a3252f9847557b0d5df` | `10.1063/1.872620` (line 28) | `10.1063/1.871604` (line 27) |
| `pair-15d0373695803149f25adb63dbe3ec92` | `10.1063/1.529562` (line 15) | `10.1063/1.529488` (line 14) |
| `pair-2286e61878f60639dd34f3486e81a4bd` | `10.1063/1.1148454` (line 6) | `10.1063/1.1147584` (line 5) |
| `pair-26b289cdad400061b665aae791933b4a` | `10.1063/1.125853` (line 10) | `10.1063/1.124934` (line 9) |
| `pair-5cf0c427a9919ec970c7b9c258207303` | `10.1063/1.533313` (line 26) | `10.1063/1.532859` (line 25) |
| `pair-67b78d1b7762f4b52b0506989f2fd17b` | `10.1063/1.874221` (line 30) | `10.1063/1.874176` (line 29) |
| `pair-784fb6f59d45d42210e3f9d6102aa2d6` | `10.1063/1.531955` (line 24) | `10.1063/1.531858` (line 23) |
| `pair-a7793f10fbf3bf45680e072ced8e9763` | `10.1063/1.468520` (line 12) | `10.1063/1.467170` (line 11) |
| `pair-a8c6ae6b2bf26e8eeec83ef766ced38c` | `10.1063/1.1149732` (line 8) | `10.1063/1.1149416` (line 7) |
| `pair-c1a1adca1edf08e89d40615f754db978` | `10.1063/1.531022` (line 18) | `10.1063/1.530561` (line 17) |
| `pair-d7e9f7e55e26168e2572c6993bc819cd` | `10.1063/1.531223` (line 20) | `10.1063/1.531092` (line 19) |
| `pair-ec1999d3d296bfb89b252ddae44d4701` | `10.1063/1.529908` (line 16) | `10.1063/1.527663` (line 13) |

Local artifact SHA-256 at preparation:

- Crossref capture: `c09dec1bd8ee5f13477b6e903cac856b936215eae4b49874299da296c048dd59`.
- Expanded queue: `47b5a131ef247d8f8f21adc8dd308d6237ca794a1f24ad7ac4166e606db38bb7`.

The last pair concerns an erratum to a comment; the 1985 paper discussed by that comment is outside this pair and was reported absent from the sample in the earlier WO-44 summary. This draft establishes only the reciprocal links listed above.

No labels, batch freeze, acquisition, gate acceptance or Phase 6 execution is authorized by this draft.
