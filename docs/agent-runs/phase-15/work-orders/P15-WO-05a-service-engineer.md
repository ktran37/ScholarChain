# P15-WO-05a (service-engineer): repair of the P15-WO-05 review

Owner: service-engineer. Paths: `modules/services/**`. Input: `docs/agent-runs/phase-15/reviews/P15-WO-05-code-reviewer.md`. Context: the human chose a larger ER task (1 vCPU / 8 GB, P15-WO-09, about 6 GB heap). Queued after P15-WO-04a (one Scala writer at a time).

## Do

1. Finding 1: rerun the `ErHeapProbe` sweep points that define the limit (at least 256m, 768m, 1536m, and one point at about 6 GB heap if the local machine allows it) and save the raw output lines in `docs/agent-runs/phase-15/verification/er-heap-sweep/` (orchestrator assembles; give the exact text in your report if you cannot write there); reconcile the `HeapPerInputByte` doc with the measured range; keep factor 8 or justify a change.
2. Finding 2: add one candidate-heavy probe point (larger blocks, more match candidates per byte) and state the mix assumption in the rule doc.
3. Findings 3-5: assert the 404 `EVIDENCE_NOT_FOUND` explicitly in the KNOWN GAP test; assert zero model calls in the refusal tests; test a release longer than `stopWaitMs`.

## Do not

No change to ER matching, thresholds, adjudication, prompts, the firewall or the call budget; no AWS call. sbt in the foreground, `pgrep -f sbt-launch` first; finish with `sbt check`. Structured report contract.

## Added 2026-11-20: item 4, shared evidence lookup

4. After P15-WO-04a item 6 lands: write the `EvidenceLookup` item next to `evidence.put` in `QueryService.execute` (one per evidence ID of an answered query, the caller's principal, `expiresAt` = the job TTL), and on an `EvidenceIndex` miss in `EvidenceService.item` resolve through `EvidenceLookup` -> `EvidenceBundle`, then 404 only if both miss. Authorization stays as today (a caller sees only its own evidence). Turn the KNOWN GAP `.fail` test into a passing test, and keep the unknown-ID 404 test. Design: `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`.
