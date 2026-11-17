# Correction note for the P11-REPAIR-14 report (finding P11-D1-10)

Written by the orchestrator on 2026-11-16 at the human's request ("Yes, do both", after the orchestrator recommended a correction note for D1-10). The saved report `p11-repair-14-service-engineer-report.md` is evidence and is not edited; this note records what it gets wrong. Source of the finding: `../reviews/docs-round-01-p11-wo-03-code-reviewer.md`, P11-D1-01 and P11-D1-10.

## What the report says (line 11)

"no answer text, claim text, status code, verificationStatus, field set or count changed; sizes unchanged: sync 8,196, explain 8,661, evidence 2,050 bytes"

## What is true

Checked by the orchestrator on 2026-11-16 with `git show HEAD:<file> | wc -c`, `wc -c <file>` and `grep -c mergeUncertainty` on `modules/services/src/test/resources/contract/`:

| File | Bytes at HEAD `134f8a3` | Bytes now | `mergeUncertainty` at HEAD | `mergeUncertainty` now |
|---|---|---|---|---|
| `evidence-response.json` | 1,930 | 2,050 | 0 | 1 |
| `query-response-sync.json` | 8,196 | 8,196 | 0 | 0 |
| `explain-response.json` | 8,661 | 8,661 | 0 | 0 |

- `evidence-response.json` grew by 120 bytes: the identity fact gained a new `mergeUncertainty` object (P11-REPAIR-13 evidence-fact v4). So its field set did change, and its size did not stay the same. The report's "2,050" is the size after the change, not an unchanged size.
- The key was absent at HEAD, so any "mergeUncertainty null -> {...}" reading of the change is also wrong: it was added, not filled in.
- The other two sizes are correct as stated, and the rest of the report (answer text, claim text, status codes, verificationStatus and counts unchanged) was not contradicted by the review.

## Where the correct values are used

`docs/rest-api.md` section 17 (fixed by P11-REPAIR-DOCS-5 for P11-D1-01; closed in code-reviewer round 3). The contract tests (`ContractExamplesSpec`) compare the example files byte for byte, and they pass in the run of record P11-WO-07.
