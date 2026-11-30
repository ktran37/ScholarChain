# Storage adapters and loading (Phase 7, with the Phase 8 vector changes)

**Phase 15 note (`documentation-engineer`, 2026-11-23, P15-WO-56).** The loader rule version is now
`storage-loader/14` ([model] line 142), and the paragraph below is history: the loader ran live in Phase 15 on the
course stack. The `/11` to `/14` changes are in the "Loader rule version" row of section 5.1. The live loads,
including Experiment B's Neptune out-of-memory failure and its fix, are in [experiments.md](experiments.md),
sections 2.1 and 2.2.

**Phase 13b Part B status (P13B-B4, -B4-REPAIR-01 and -B4-REPAIR-02, storage side; uncommitted working tree).**
The live AWS adapters now exist: S3, DynamoDB, S3 Vectors, Neptune (openCypher queries and the bulk loader), SQS and
Secrets Manager, built by one factory `LiveClients` over the configuration, plus two new `storageApi` ports,
`SecretReader` and `MessageQueue` ([p13b4] WORK ORDER and the port table). The loader rule version is now
`storage-loader/10`: it closes P11-R4-01 with the new optional attempt-record field `acceptedAfter` ([p13b4]
ASSUMPTIONS 1; [model] line 67). **Nothing has been called live yet.** Part B is tested offline only, against local
stubs on 127.0.0.1, at $0; the first live calls are a Phase 14 step under a human approval record ([p13bstatus] "Cost
rule for Part B"; [p13b4] VALIDATION RESULTS). Details, the rollback limit across `/10` and the replayed checks are
in section 16. Written by `documentation-engineer` on 2026-11-18 under work order P13B-B10-DOCS (prose only, no
sbt). No gate claim: the Part B human gate is open ([p13brv10] verdict and NEXT GATE).

**Phase 11 status (P11-REPAIR-06, storage side; uncommitted working tree).** Phase 11 code review finding P11-R1-07
(MINOR) showed that a Neptune bulk-load submit whose response is lost after Neptune accepted it was retried blindly, so
the accepted load was never recorded or polled ([p11rv1]). storage-engineer's repair records every submit with an
unknown outcome in a new ledger step `neptune-submit#<kind>#<nnn>`, moves the Neptune step to `SUBMIT_UNKNOWN`,
reconciles through a load listing before any retry, lists every attempt in `LoadReport.neptuneSubmitAttempts`, adds
the backward-compatible port method `GraphBulkLoader.listLoads`, and raises the loader rule version to
`storage-loader/6` ([p11s06] DESIGN; [model] line 39 at the time). These changes are in sections 5.1, 5.3 (new subsection 5.3.1),
9.3, 10, 11 and 13.1; the read-only checks are replayed in section 15. Open: the Neptune listing order for loads that are not queued is not confirmed by AWS documentation
(section 5.3.1). Written by `documentation-engineer` on 2026-11-15 under work order P11-REPAIR-DOCS-2 (prose only, no
sbt). This document makes no Phase 11 gate claim; the `code-reviewer` re-review of P11-R1-07 is pending ([p11s06]
NEXT GATE). (Update, P11-REPAIR-DOCS-5, docs review P11-D1-06: code review round 2 then marked P11-R1-07 "CLOSED,
residual R2-01" and raised P11-R2-01, late acceptance ([p11rv2] closure table and findings). Update,
P11-REPAIR-DOCS-6: the loader rule version is now `storage-loader/9`, see the next two status paragraphs.)

**Phase 11 status (P11-REPAIR-22, storage side of findings P11-R3-01 and P11-R3-02; uncommitted working tree).**
Code review round 3 closed P11-R2-01 "with residuals" and found that the late-load scan took loads held only by
RECONCILED attempt steps for unrecorded ones (P11-R3-01, MINOR), and that a scaladoc said a superseded set's found
load "is not polled" while the final sweep polls it (P11-R3-02, NIT) ([p11rv3] closure table and findings).
storage-engineer's P11-REPAIR-22 fixed both and raised the rule version to `storage-loader/9` ([p11s22] RULE
VERSION; [model] line 60). It also found a related open case, a load accepted directly that can still be mislabelled
as a late load (its RISKS 2; a human gate item). Details are in section 5.3.1, "Late acceptance". Written by
`documentation-engineer` on 2026-11-16 under work order P11-REPAIR-DOCS-6 (prose only, no sbt). No gate claim: the
`code-reviewer` re-review of P11-R3-01 and -02 at `storage-loader/9` is saved as round 4 (2026-11-16): verdict
APPROVE, no CRITICAL or MAJOR finding, both CLOSED, and RISKS 2 confirmed as P11-R4-01 (MINOR, proposed as a human
gate item) ([p11rv4] verdict, findings and closure table). **P11-WO-07
is the run of record for Phase 11:** the orchestrator's full `sbt check` on the final code tree, after code repair
round 3 including P11-REPAIR-22 (2026-11-16T20:57:55Z to 21:15:59Z, [p11wo07start], [p11wo07end]), ended
`SBT_CHECK_EXIT=0` ([p11wo07] line 2538) after "Recorded passing gate" (line 2537), with storageApi "Passed: Total
47, Failed 0" (line 2514), storage "Passed: Total 209, Failed 0" (line 2517) and the adversarial "Passed: Total
1267, Failed 0" (line 2522); 4,105 tests, 0 failed, over the ten totals at lines 2514 to 2522 and 2530 (module names
and total in [p11-status] row P11-WO-07). The code-diff sha256 (excluding `docs/` and `README.md`) is
`776001d6…b6f1` at the start ([p11wo07diff]) and after the run ([p11-status] row P11-WO-07), so no code changed
during it. P11-WO-05 and P11-WO-06 predate later repairs.

**Phase 11 status (P11-REPAIR-17 and P11-REPAIR-20, storage side of finding P11-R2-01; uncommitted working
tree).** Code review round 2 found that a load Neptune accepts late, after the reconciliation listing, was never
recorded or polled and its folder was submitted again, and that a `SUBMIT_UNKNOWN` step of another set hash was
never reconciled ([p11rv2] P11-R2-01). storage-engineer's P11-REPAIR-17 added a late-acceptance check before each
submit of a folder and the superseded-set reconciliation (`storage-loader/7`, [p11s17]). test-engineer's R19-b1
guard then measured a remaining window: a late load whose folder was already resubmitted could still end a run
COMPLETED and missing from the load report ([p11t19] RISKS 1 and the orchestrator note). P11-REPAIR-20 therefore
checks every load listing against the open attempts of every folder, adds a final sweep after the pass's last
submit, polls every late load, and raises the rule version to `storage-loader/8` ([p11s20] DESIGN and VERSION;
[model] lines 44 to 52, the `/8` note). Details, the exact guarantee and the remaining windows (a) to (c) are in section 5.3.1. Written by
`documentation-engineer` on 2026-11-16 under work order P11-REPAIR-DOCS-5 (prose only, no sbt). No gate claim:
the `code-reviewer` re-review of P11-R2-01 at `storage-loader/8` is pending ([p11s20] NEXT GATE), and the only
full `sbt check` of the Phase 11 tree that passed (P11-WO-05, [p11wo05]) ran before P11-REPAIR-17 to -20; the
final full run is pending. (Update, P11-REPAIR-DOCS-6: the re-review is done, P11-R2-01 "CLOSED, with residuals"
([p11rv3] closure table). P11-WO-06, a full `sbt check` after P11-REPAIR-17 to -21, ended `SBT_CHECK_EXIT=0` with
storage "Passed: Total 207, Failed 0" ([p11wo06] lines 2514 and 2535; storage 207 in [p11-status] row P11-WO-06);
it ran before P11-REPAIR-22 changed the loader, so it is not the run of record. P11-WO-07, after P11-REPAIR-22, is
the run of record for Phase 11: `SBT_CHECK_EXIT=0`, storageApi 47, storage 209 and adversarial 1267 passed, 0
failed ([p11wo07] lines 2538, 2514, 2517 and 2522; 4,105 tests in [p11-status] row P11-WO-07); P11-WO-05 and
P11-WO-06 predate later repairs.)

**Phase 11 status (P11-REPAIR-11, storage side of finding P11-R1-12; uncommitted working tree).** Two contracts
gained a v2 under the human's "Carry it through (Recommended)" decision on P11-R1-12 ([p11-status]):
`researcher-resolution-v2` and `researcher-uncertainty-v2` (P11-REPAIR-10). The loader pinned their v1 names, so it
refused every fresh Spark run. storage-engineer's repair makes three changes ([p11s11]):

- each loader table now names its core contract, and the loader accepts every version that the contract can read,
  with no version literal;
- each JSON line's own version must equal its entry's version;
- items are unchanged, so the v2 fields are stored verbatim.

Details are in sections 6.2 and 8. Written by `documentation-engineer` on 2026-11-16 under work order
P11-REPAIR-DOCS-3 (prose only, no sbt). No gate claim.

**Line references re-read (P11-REPAIR-DOCS-4, 2026-11-16).** The uncommitted Phase 11 edits moved some lines of
`RunLoader.scala` and `Tables.scala`. P11-REPAIR-DOCS-3 reported the drift and left it as written ([p11docs3]
DISCREPANCIES 2). This pass re-read the cited code. Each corrected reference keeps its old number in brackets: in
section 5.3.1, `[loader]` 769 to 776 and 885 to 1101, 939 and 1100 (twice); in section 5.5, `[loader]` 409 to 416
and 417 to 460; in section 6.1, `[tables]` 158 to 173; in section 8, `[loader]` 434 to 443. The `[loader]` lines 37
to 41 in section 5.5 still hold. No statement changed.

**Phase 8 status (P8-WO-01 and repair 03, storage side).** Phase 8 changed the vector path: the `Embedder` and a new
`DocumentRenderer` port now live in `storageApi`; embeddings run in manifest-driven batches tracked in the
RunLedger; embeddings are reused by text hash, model and dimension under `curated/embeddings/`; vector metadata has
four more filterable keys; and the loader rule version is `storage-loader/5` ([p8s01] "Phase 7 behaviour changed by
this order"; `LoadModel.scala` line 34). These changes are in sections 4, 5.1, 5.5, 7, 8, 9, 10, 12 and 13. Measured
local results and the Phase 8 cost and object counts are in [`embeddings.md`](embeddings.md).

Gate history:

- The storage engineer's own P8-WO-01 `sbt -batch check` ended `SBT_CHECK_EXIT=1`. The only failure was the
  Spark `ExportSpec` timeout, outside storage ([p8v01] lines 1481 to 1492). Spark repair 01 makes that suite pass
  when run alone (6/6) ([p8rep01] TEST RESULTS).
- P8-WO-03a added the test-only build edge `tests/adversarial -> rag` (section 7.4).
- test-engineer's P8-WO-03 cross-module tests ([p8t03]) led to two storage changes in **storage repair 03**
  ([p8rp03]):
  - a non-fatal throw from the embedder or renderer no longer escapes the load (sections 7.4 and 9.3);
  - the GetVectors conflict check now runs before the embedder (sections 7.5 and 7.7).
- **Gate run of record:** P8-REPAIR-04's `sbt -batch check` on the current uncommitted tree ended
  `SBT_CHECK_EXIT=0`. Results: storageApi 25/25, storage 168/168, adversarial 1019/1019 ([p8v04] lines 1534,
  1537, 1540 and 1556).

Live AWS ingestion is **NOT RUN** (human decision, [p8-status]). Phase 8 sections were written by
`documentation-engineer` under P8-WO-04 (prose only, no sbt): passes 1 and 2 on 2026-11-12, pass 3 on 2026-11-13.
rag's templates, registry, smoke tests and the cross-module gate tests are in [`embeddings.md`](embeddings.md)
sections 8 to 14. This document makes no Phase 8 gate claim.

**Status: Phase 7 Part A (ports, loaders, in-memory fakes) as repaired by repair 03, repair 04 and repair 05; Part B
(AWS SDK adapters, bounded AWS integration suite) not authorized: NOT WRITTEN and NOT RUN ([run-status] "Scope
applied").** The P7-WO-08 combined-tree gate run **PASSED**: test-engineer's step 2 is DONE and `sbt -batch check`
ended `[success] Total time: 910 s` and `SBT_CHECK_EXIT=0`, every suite with 0 failed ([s06b]; [v06b]; section 14).
Still open: the conditions before Part B (section 13.1, including P7-WO-06b-1 and the BatchWriteItem limit) and the
human Phase 7 gate ([s06b] NEXT GATE). The final review approved it: round 15, "**VERDICT: APPROVE.** Nothing HIGH
or MEDIUM", round 14 C2 closed, four LOW findings recorded as conditions before Part B, "none blocks the Phase 7
Part A gate" ([r15]). The `code-reviewer` re-review of repair 05 is done: round 14, APPROVE ([r14]).

Written by `documentation-engineer` on 2026-11-12 under work order P7-WO-07 (prose only, no sbt); updated the same
day in a P7-WO-07 follow-up for repair 05 ([s05]) and review round 13 findings 1 and 2 ([r13]), again for review
round 14 findings 1 and 2 ([r14]), and again for test-engineer's step 2, the P7-WO-08 gate run and review round 15
([s06b]; [v06b]; [r15]).

- **Basis.** The storage-engineer reports for Part A ([05a]), repair 03 ([s03]), repair 04 ([s04]) and repair 05
  ([s05]); test-engineer's step 2 report and the P7-WO-08 gate log ([s06b]; [v06b]); code reviews round 8 ([r8]),
  round 11 ([r11]), round 12 ([r12]), round 13 ([r13]), round 14 ([r14]) and round 15 ([r15]); the human
  decisions in [run-status]; the conditions in the P7-WO-05 work order ([wo05]); the service limits record
  ([limits]); and the domain-engineer and spark-engineer reports listed in section 1. Where a later report changes
  an earlier one, the later one is described and the change is named.
- **Review status.** Round 12 verdict on repair 04: "APPROVE WITH CONDITIONS", nothing HIGH or MEDIUM; three LOW
  items close before Part B or any live load and "do not block the Part A gate" ([r12]). Round 13 reviewed
  test-engineer's P7-WO-06 adversarial tests: "REQUEST CHANGES", with two MEDIUM storage findings (1 and 2) sent to
  repair 05 ([r13]). Round 14 re-reviewed repair 05: "**VERDICT: APPROVE** (storage side)", closing D1 and round 13
  findings 1 and 2, "nothing at MEDIUM or above", five LOW or INFO findings ([r14]). Its condition C1 (sha256 of the
  tree against baseline-2) was **closed by the orchestrator**: `shasum -a 256 -c
  modules/storage/target/p7-wo-05a-r5/baseline-2.sha256` gives 39 OK, 0 not OK ([r14] Conditions). Both parts of its condition C2
  (test-engineer step 2, then the combined-tree `sbt check`) have run: step 2 STATUS DONE, and the P7-WO-08 gate run
  ended `SBT_CHECK_EXIT=0` ([r14] Conditions; [s06b]; [v06b]); round 15 records C2 as closed ([r15]). Findings 1
  and 2 are carried into sections 9.1, 12 and 13.1. Round 15 (final) reviewed step 2 and the gate run: "**VERDICT:
  APPROVE.** Nothing HIGH or MEDIUM", round 13 findings 1, 2, 3, 4, 5, 7 and all NITs closed, and "The gate log is a
  full passing combined-tree `sbt check`, started after the last edit"; its findings 1 to 4 are LOW conditions
  before Part B ([r15]). Round 15's final README gate table is in section 13.2. This document makes no gate claim; the human decides the Phase 7 gate.
- **Sources.** Every number is quoted from a report, a manifest, a test source, or a read-only command replayed
  in section 15. Nothing was rounded. Values computed here from recorded numbers are marked **derived**.

## Contents

1. Evidence
2. Purpose and store roles
3. Input contract (load manifest, part files, CSV layouts, IDs)
4. S3 key layout
5. Neptune bulk load
6. DynamoDB tables
7. S3 Vectors indexes
8. Validation and refusal rules
9. Idempotency and retry
10. Rejected records, load report and provenance
11. Service limits
12. Cleanup procedures (human only)
13. Not done yet
14. Reproduction
15. Read-only checks replayed by `documentation-engineer`
16. Live AWS adapters (Phase 13b Part B)

## 1. Evidence

| Label | File | What it gives |
|---|---|---|
| [prompt] | `agent-runs/phase-07/work-orders/prompt.md` | Course Phase 7 work order ([course assignment](course-assignment.md#phase-7-implement-storage-adapters-and-loading)), report fields, gate |
| [run-status] | `agent-runs/phase-07/run-status.md` | Human decisions and scope |
| [assign] | `agent-runs/phase-07/work-orders/assignments.md` | Work-order routing (Part A and Part B) |
| [wo05] | `agent-runs/phase-07/work-orders/p7-wo-05-storage-engineer.md` | Storage work order; "Conditions before Part B and any live load" |
| [05a] | `agent-runs/phase-07/agent-reports/p7-wo-05a-storage-engineer-report.md` | Storage Part A: schemas, keys, indexes, metadata, batches, retry, idempotency, cleanup, sample counts |
| [r8] | `agent-runs/phase-07/reviews/round-08-p7-wo-05a-code-reviewer.md` | Review of Part A: findings 1 to 12 |
| [rep03] | `agent-runs/phase-07/repairs/repair-03-p7-wo-05a-review-round-8.md` | What repair 03 was asked to change |
| [s03] | `agent-runs/phase-07/agent-reports/repair-03-storage-engineer-report.md` | Repair 03 result: Neptune status, staged-set folders, run lease, ordering, retries, config switch-over, fixture refresh |
| [r11] | `agent-runs/phase-07/reviews/round-11-repair-03-code-reviewer.md` | Review of repair 03: findings N1 to N7; active-pointer options |
| [rep04] | `agent-runs/phase-07/repairs/repair-04-repair-03-review-round-11.md` | What repair 04 was asked to change |
| [s04] | `agent-runs/phase-07/agent-reports/repair-04-storage-engineer-report.md` | Repair 04 result: activation, high-water mark, graph-writer lease, read-back, UNREGISTERED, memory bound |
| [r12] | `agent-runs/phase-07/reviews/round-12-repair-04-code-reviewer.md` | Review of repair 04: findings 1 to 7; gate table re-judged |
| [r13] | `agent-runs/phase-07/reviews/round-13-p7-wo-06-code-reviewer.md` | Review of the P7-WO-06 adversarial tests: finding 1 (DynamoDB added keys), finding 2 (D1, same-run changed content) |
| [s05] | `agent-runs/phase-07/agent-reports/repair-05-storage-engineer-report.md` | Repair 05 result: run content binding, RUN_CONTENT_CHANGED, COMPLETED-with-another-hash rule, `storage-loader/4` |
| [r14] | `agent-runs/phase-07/reviews/round-14-repair-05-code-reviewer.md` | Review of repair 05: APPROVE (storage side); findings 1 (pre-`storage-loader/4` ledger) and 2 (run ID and input paths); conditions C1 (closed) and C2 |
| [v05] | `agent-runs/phase-07/verification/p7-wo-05a-r5/sbt-check.log` | Repair 05 `sbt -batch check` log (copied by the orchestrator, [s05] orchestrator checks) |
| [s06b] | `agent-runs/phase-07/agent-reports/p7-wo-06b-test-engineer-report.md` | test-engineer step 2 (P7-WO-06 step 2) and the P7-WO-08 combined-tree gate run: STATUS DONE; defect P7-WO-06b-1; BatchWriteItem documented limit |
| [v06b] | `agent-runs/phase-07/verification/p7-wo-06b/sbt-check.log` | P7-WO-08 gate `sbt -batch check` log (copied by the orchestrator, [s06b] orchestrator checks): `SBT_CHECK_EXIT=0` |
| [r15] | `agent-runs/phase-07/reviews/round-15-p7-wo-06b-code-reviewer.md` | Final review of step 2 and the P7-WO-08 gate run: APPROVE; LOW findings 1 to 4 (conditions before Part B); final README Phase 7 gate table |
| [r9] | `agent-runs/phase-07/reviews/round-09-p7-wo-01e-code-reviewer.md` | Config review; finding 2 routed into repair 03 |
| [r10] | `agent-runs/phase-07/reviews/round-10-p7-wo-02b-code-reviewer.md` | Finding 1: invariant-presence check; finding 2: Spark shuffle |
| [limits] | `agent-runs/phase-07/verification/p7-wo-00-service-limits.md` | AWS limits with URLs, addenda 1 to 4 |
| [01] | `agent-runs/phase-07/agent-reports/p7-wo-01-domain-engineer-report.md` | Graph audit; first 8 CSV layouts; ID rules |
| [rep01] | `agent-runs/phase-07/agent-reports/repair-01-domain-engineer-report.md` | Cross-field checks; `representativeWorkIdsRef` rename; strict UTF-8 |
| [01b] | `agent-runs/phase-07/agent-reports/p7-wo-01b-domain-engineer-report.md` | HAS_TOPIC and AFFILIATED_WITH layouts; `AffiliationEdge` |
| [01c] | `agent-runs/phase-07/agent-reports/p7-wo-01c-domain-engineer-report.md` | AFFILIATED_WITH join basis (19 columns) |
| [stepC] | `agent-runs/phase-07/agent-reports/repair-02-step-c-domain-engineer-report.md` | Join basis required; sample file check |
| [01e] | `agent-runs/phase-07/agent-reports/p7-wo-01e-domain-engineer-report.md` | Optional config-v1 storage keys |
| [02] | `agent-runs/phase-07/agent-reports/p7-wo-02-spark-engineer-report.md` | Spark loader-ready exports (first run, superseded) |
| [02r2] | `agent-runs/phase-07/agent-reports/repair-02-step-b-spark-engineer-report.md` | Graph-backed AFFILIATED_WITH join; sample counts |
| [02b] | `agent-runs/phase-07/agent-reports/p7-wo-02b-spark-engineer-report.md` | Work-position author-ID invariant; current sample run |
| [lm] | `agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_load-manifest.json` | Load manifest of the current sample run |

Phase 8 evidence (P8-WO-01, repair 01, P8-WO-03, repairs 03 and 04):

| Label | File | What it gives |
|---|---|---|
| [p8-prompt] | `agent-runs/phase-08/work-orders/prompt.md` | Course Phase 8 work order and gate |
| [p8-status] | `agent-runs/phase-08/run-status.md` | Human decisions of 2026-11-12 (local now, live later; Titan Text Embed V2; manifest batches; ports in storageApi); baseline |
| [p8-assign] | `agent-runs/phase-08/work-orders/assignments.md` | Phase 8 routing (P8-WO-00 to P8-WO-05) |
| [p8s01] | `agent-runs/phase-08/agent-reports/p8-wo-01-storage-engineer-report.md` | P8-WO-01 storage report: ports, metadata schema, batches and retry policy, measured item 7, Phase 7 behaviour changed |
| [p8ev] | `agent-runs/phase-08/verification/p8-wo-01/p8-evidence.txt` | `P8-EVIDENCE` lines of the run with `P8_EVIDENCE_DIR` set (same lines as [p8st]) |
| [p8st] | `agent-runs/phase-08/verification/p8-wo-01/storage-test.log` | `storageApi/test storage/test` log: storageApi 25/25, storage 163/163 |
| [p8v01] | `agent-runs/phase-08/verification/p8-wo-01/sbt-check.log` | P8-WO-01 `sbt -batch check` log: `SBT_CHECK_EXIT=1` (Spark `ExportSpec` timeout only) |
| [p8rep01] | `agent-runs/phase-08/agent-reports/p8-repair-01-spark-engineer-report.md` | Spark repair 01: `ExportSpec` timeout 300 s, 6/6 when run alone; full `sbt check` not run |
| [p8r02] | `agent-runs/phase-08/agent-reports/p8-wo-02-rag-engineer-report.md` | P8-WO-02 rag report: `TemplateRenderer` and `LocalHashEmbedder` implement the storageApi ports |
| [p8v02] | `agent-runs/phase-08/verification/p8-wo-02/sbt-check.log` | P8-WO-02 `sbt -batch check` log: `SBT_CHECK_EXIT=0` (line 1534) |
| [p8b03a] | `agent-runs/phase-08/agent-reports/p8-wo-03a-build-engineer-report.md` | P8-WO-03a build report: test-scope edge `adversarial -> rag` |
| [p8v03a] | `agent-runs/phase-08/verification/p8-wo-03a/sbt-check.log` | P8-WO-03a `sbt -batch check` log: `EXIT=0` (line 1536) |
| [p8t03] | `agent-runs/phase-08/agent-reports/p8-wo-03-test-engineer-report.md` | P8-WO-03 cross-module tests: rag's renderer and embedder through the real `RunLoader`; observations G7f and G1b |
| [p8tt03] | `agent-runs/phase-08/verification/p8-wo-03/targeted.log` | P8-WO-03 targeted run: the pre-repair G7f and G1b observations (lines 38 to 41, 54) |
| [p8rp03] | `agent-runs/phase-08/agent-reports/p8-repair-03-storage-engineer-report.md` | Storage repair 03: port-fault guard, conflict check before embedding, DEFERRED detail, evidence label |
| [p8fb03] | `agent-runs/phase-08/verification/p8-repair-03/fail-before.log` | Repair 03 fail-before: "Failed: Total 7, Failed 5" (line 113) |
| [p8st03] | `agent-runs/phase-08/verification/p8-repair-03/storage-tests-2.log` | Repair 03 after: storageApi 25 (line 16), storage 168 (line 87) |
| [p8rp04] | `agent-runs/phase-08/agent-reports/p8-repair-04-test-engineer-report.md` | Test repair 04: adversarial G2d, G1b and G7f updated to the repair 03 contract; the gate run |
| [p8tt04] | `agent-runs/phase-08/verification/p8-repair-04/targeted.log` | Repair 04 targeted run: 66/66 (line 83); the post-repair G7f and G1b observations (lines 38 to 41, 48) |
| [p8v04] | `agent-runs/phase-08/verification/p8-repair-04/sbt-check.log` | **Phase 8 gate run of record**: `sbt -batch check`, `SBT_CHECK_EXIT=0` (line 1556) |
| [p8r1] | `agent-runs/phase-08/reviews/round-01-p8-wo-05-code-reviewer.md` | P8-WO-05 review round 1 (code and build): APPROVE; findings 1 to 10 are LOW or INFO conditions |
| [p8r2] | `agent-runs/phase-08/reviews/round-02-p8-wo-05-docs-code-reviewer.md` | P8-WO-05 review round 2 (docs): CHANGES REQUIRED, applied in this revision |

Phase 11 evidence (P11-REPAIR-06):

| Label | File | What it gives |
|---|---|---|
| [p11-status] | `agent-runs/phase-11/run-status.md` | Phase 11 run status: P11-REPAIR-06 row; live AWS integration tests not run in Phase 11 |
| [p11rv1] | `agent-runs/phase-11/reviews/round-01-p11-wo-03-code-reviewer.md` | Phase 11 code review round 1: finding P11-R1-07 (MINOR, storage-engineer), lost submit response |
| [p11s06] | `agent-runs/phase-11/agent-reports/p11-repair-06-storage-engineer-report.md` | Storage repair P11-REPAIR-06: design, port change, tests, risks; the orchestrator's AWS-docs check of the Neptune listing |
| [p11b06] | `agent-runs/phase-11/verification/p11-repair-06/before.log` | P11-REPAIR-06 fail-before: "Failed: Total 4, Failed 3, Errors 0, Passed 1" (line 68) |
| [p11g06] | `agent-runs/phase-11/verification/p11-repair-06/gate.log` | P11-REPAIR-06 repair gate: storageApi 44/0 (line 15), storage 183/0 (line 86), `GATE_EXIT=1` (line 424), only the 15c observation failing |
| [p11rv2] | `agent-runs/phase-11/reviews/round-02-p11-wo-03-code-reviewer.md` | Phase 11 code review round 2: P11-R1-07 "CLOSED, residual R2-01"; finding P11-R2-01 (MINOR, storage-engineer), late acceptance |
| [p11s17], [p11b17], [p11a17], [p11g17] | `agent-runs/phase-11/agent-reports/p11-repair-17-storage-engineer-report.md` and `verification/p11-repair-17/` `before.log`, `after-targeted.log`, `gate.log` | Storage repair P11-REPAIR-17 (`storage-loader/7`): late-acceptance check, superseded `SUBMIT_UNKNOWN`; fail-before 21/5 (line 82), after 21/0 (line 22), gate storage 193/0 (line 104) |
| [p11t19] | `agent-runs/phase-11/agent-reports/p11-repair-19-test-engineer-report.md` | test-engineer P11-REPAIR-19: guard R19-b1 measuring the `/7` window (14 of 18 cases, 19 loads in no report) |
| [p11s20], [p11b20], [p11a20], [p11s20scan], [p11g20] | `agent-runs/phase-11/agent-reports/p11-repair-20-storage-engineer-report.md` and `verification/p11-repair-20/` `before.log`, `after-targeted.log`, `after-scan.log`, `gate.log` | Storage repair P11-REPAIR-20 (`storage-loader/8`): per-listing scan, final sweep, guarantee, windows (a) to (c); fail-before 28/7 (line 143), after 28/0 (line 63), gate storage 207/0 (line 142) |
| [p11wo05] | `agent-runs/phase-11/verification/p11-wo-05/sbt-check.plain.log` | P11-WO-05, the first full `sbt check` of the Phase 11 tree that passed (`SBT_CHECK_EXIT=0`, line 2446), before code repair round 2 |
| [p11rv3] | `agent-runs/phase-11/reviews/round-03-p11-wo-03-code-reviewer.md` | Phase 11 code review round 3: P11-R2-01 "CLOSED, with residuals"; findings P11-R3-01 (MINOR, storage-engineer), P11-R3-02 (NIT); docs findings P11-D2-02 and -03 |
| [p11s22], [p11b22], [p11a22], [p11g22], [p11gf22], [p11probe22] | `agent-reports/p11-repair-22-storage-engineer-report.md` and `verification/p11-repair-22/` `before-fix.plain.log`, `after-targeted.plain.log`, `gate.plain.log`, `gate-final.plain.log`, `probe-direct-accept.plain.log` (all under `agent-runs/phase-11/`) | Storage repair P11-REPAIR-22 (`storage-loader/9`): the late-scan `known` set from every attempt step; fail-before 2/2 (line 57), after 2/0 (line 21), gate on the final bytes storage 209/0 (line 147); the RISKS 2 probe (line 10) |
| [p11wo06] | `agent-runs/phase-11/verification/p11-wo-06/sbt-check.plain.log` | P11-WO-06, full `sbt check` after P11-REPAIR-21, before P11-REPAIR-22 (`SBT_CHECK_EXIT=0`, line 2535; storage 207, line 2514) |
| [p11wo07], [p11wo07start], [p11wo07end], [p11wo07diff] | `agent-runs/phase-11/verification/p11-wo-07/` `sbt-check.plain.log`, `start.txt`, `end.txt`, `code-diff-sha256.txt` | P11-WO-07, the run of record for Phase 11: full `sbt check` after code repair round 3 (`SBT_CHECK_EXIT=0`, line 2538; storageApi 47, line 2514; storage 209, line 2517) |
| [p11drev1] | `agent-runs/phase-11/reviews/docs-round-01-p11-wo-03-code-reviewer.md` | Phase 11 docs review round 1: findings P11-D1-01 to -10 |

Phase 11 code cited directly (read, not run, by `documentation-engineer`; uncommitted working tree of 2026-11-15):
[submit] = `modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneSubmit.scala`; [svclimits] =
`modules/storage-api/src/main/scala/org/scholarchain/storage/api/ServiceLimits.scala`; [p11spec] =
`modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneSubmitOutcomeSpec.scala`; and [graph], [model],
[loader] and [ledger] as named above and below, at their 2026-11-15 line numbers in section 5.3.1. (Update,
P11-REPAIR-DOCS-6: every `[loader]`, `[submit]`, `[model]` and `[ledger]` line in section 5.3.1 and in the
section 15 Phase 11 block was re-read on 2026-11-16 against the tree after P11-REPAIR-22; a changed number keeps
its old value in brackets.)

Code cited directly (read, not run, by `documentation-engineer`): [graph] =
`modules/storage-api/src/main/scala/org/scholarchain/storage/api/Graph.scala`; [tables] =
`modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/Tables.scala`; [sample] =
`modules/storage/src/test/scala/org/scholarchain/storage/load/RealSampleSpec.scala`. [sample] and the
`StorageApiSpec` tests ran in the repair 04 gate (storageApi 17/17, storage 130/130, [s04] TEST RESULTS) and again in
repair 05 (storageApi 17/17, storage 143/143, [s05] TEST RESULTS; [v05]). Repair 05's tests for run content binding
are in `modules/storage/src/test/scala/org/scholarchain/storage/load/SameRunChangeSpec.scala` (13 tests, [s05] FILES
CREATED).

Phase 8 code cited directly (read, not run, by `documentation-engineer`; working tree of 2026-11-12, not committed):
[emb] = `modules/storage-api/src/main/scala/org/scholarchain/storage/api/Embedding.scala`; [vi] =
`modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/VectorIndexes.scala`; [layout] =
`modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/S3Layout.scala`; [model] =
`modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala`; [loader] =
`modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala`; [vload] =
`modules/storage/src/main/scala/org/scholarchain/storage/load/VectorLoad.scala`; [vbatch] =
`modules/storage/src/main/scala/org/scholarchain/storage/load/VectorBatches.scala`; [cache] =
`modules/storage/src/main/scala/org/scholarchain/storage/load/EmbeddingCache.scala`; [ledger] =
`modules/storage/src/main/scala/org/scholarchain/storage/load/RunLedger.scala`; [p8spec] =
`modules/storage/src/test/scala/org/scholarchain/storage/load/Phase8IngestionSpec.scala`. The new tests ran in
[p8st] and [p8v01]: `EmbeddingPortsSpec` 8, `VectorBatchSpec` 18 and `Phase8IngestionSpec` 2 ([p8st]). Repair 03
added `PortFaultSpec` (3 tests, `modules/storage/src/test/scala/org/scholarchain/storage/load/PortFaultSpec.scala`)
and 2 `VectorBatchSpec` tests. In the gate run they pass as `PortFaultSpec` 3, `VectorBatchSpec` 20,
`Phase8IngestionSpec` 2 and `EmbeddingPortsSpec` 8 ([p8v04] lines 1352, 1390, 1381 and 106). The code was re-read on
2026-11-13 after repairs 02 to 04; line numbers are those of that tree.

The first P7-WO-02 sample run (`verification/p7-wo-02/`) is superseded and is cited here for history only
([run-status], "Superseded evidence").

## 2. Purpose and store roles

Purpose (course Phase 7, [prompt]): load each collaboration data product into the AWS store designed for its
access pattern, with a narrow role per store.

| Store | Role in ScholarChain | Source |
|---|---|---|
| Ordinary S3 | Raw, curated, graph, semantic-context, reports and logs prefixes; versioned keys, run manifests, content hashes; long text and generated profiles; Neptune staging files | [prompt]; key layout in [05a] "Schemas", [s03] and [s04] README fields |
| Neptune | The graph: 5 node labels and 5 relationship types loaded with the openCypher bulk loader (section 5) | [01], [01b], [run-status] "Graph-scope decision" |
| DynamoDB | 5 control tables and 11 Spark loader tables with explicit keys and conditional writes (section 6) | [05a] "Keys"; [01e] |
| S3 Vectors | 5 vector indexes with compact filterable metadata; text kept in S3 (section 7) | [prompt]; [05a] "Indexes", "Metadata" |
| OpenSearch | **Not used.** Human decision: "Skip it (Recommended)" | [run-status], "Authorization and human decisions" |

Relationship types: the course assignment lists eight ([prompt]). Only AUTHORED, PUBLISHED_IN, COAUTHORED_WITH,
HAS_TOPIC and AFFILIATED_WITH are exported and loaded. The human chose to add HAS_TOPIC and AFFILIATED_WITH
("Yes, add both") and not to load RESOLVES_TO, DERIVED_FROM and SUPPORTED_BY in Phase 7, because they need
AuthorMention or provenance nodes; edge evidence is reachable through the COAUTHORED_WITH support pointer
([run-status], "Graph-scope decision"). Researcher collaboration metrics are per window and live in
DynamoDB, not on the Researcher node ([01], AUDIT).

Module boundary: `storage-api` imports only `java.*` and `org.scholarchain.core.*`; no AWS, Spark, Hadoop
or new library; `rag` sees only `storageApi`; the in-memory fakes live in the storage test tree ([05a]
VALIDATION RESULTS; [r8] "Other checks"; [s03] and [s04] VALIDATION RESULTS). Storage stays free of Parquet and
Hadoop jars because Spark exports loader-ready files (human decision "Spark exports loader files
(Recommended)", [run-status]).

## 3. Input contract

### 3.1 Load manifest entries by target and format

The loader reads the Spark run's `_load-manifest.json` (`load-manifest-v1`). The current sample run,
`run-9e35908d2405e70f02d7e11b7fb56137`, graph policy `coauthor-v1`, source version `snapshot-2026-11-05`, has 79
entries ([lm]; [02b] VALIDATION RESULTS; replayed in section 15):

| Target | Format | Entries | Selected by the loader |
|---|---|---|---|
| NEPTUNE | CSV (`neptune-opencypher-csv-v1`) | 10 | yes |
| NEPTUNE | PARQUET | 10 | no |
| DYNAMODB | JSON_LINES | 11 | yes |
| DYNAMODB | PARQUET | 11 | no |
| S3_VECTORS | JSON_LINES | 1 (`semantic-summaries`) | yes |
| S3_VECTORS | PARQUET | 1 | no |
| S3 | PARQUET | 32 | no |
| S3 | JSON_LINES | 3 | no |

Selection is by target and format: on the sample, 22 entries are selected and 57 are NOT_SELECTED (PARQUET
and S3) ([05a] VALIDATION RESULTS). A manifest may list one table in two formats, so loaders must select by
format ([01] RISKS). Manifest paths are rebased on the path segment equal to the run ID ([05a] ASSUMPTIONS 2).
Repair 04 added a cross-check: `provenance.sourceVersion` must agree with the run location's snapshot, otherwise
the run is refused with RUN_MISMATCH ([s04] LOW notes and README fields "Refusals").

Selected entries and record counts on the sample ([lm]; [02b]; [02r2] VALIDATION RESULTS):

| Target | Entry (path under the run) | Records |
|---|---|---|
| NEPTUNE CSV | `neptune/Researcher` | 205 |
| NEPTUNE CSV | `neptune/Work` | 86 |
| NEPTUNE CSV | `neptune/Venue` | 33 |
| NEPTUNE CSV | `neptune/Topic` | 101 |
| NEPTUNE CSV | `neptune/Institution` | 239 |
| NEPTUNE CSV | `neptune/AUTHORED` | 220 |
| NEPTUNE CSV | `neptune/PUBLISHED_IN` | 68 |
| NEPTUNE CSV | `neptune/COAUTHORED_WITH` | 360 |
| NEPTUNE CSV | `neptune/HAS_TOPIC` | 120 |
| NEPTUNE CSV | `neptune/AFFILIATED_WITH` | 50 |
| DYNAMODB JSON_LINES | `jsonl/researcher-metrics` | 207 |
| DYNAMODB JSON_LINES | `jsonl/researcher-resolution` | 205 |
| DYNAMODB JSON_LINES | `jsonl/researcher-uncertainty` | 207 |
| DYNAMODB JSON_LINES | `jsonl/component-membership` | 207 |
| DYNAMODB JSON_LINES | `jsonl/community-membership` | 207 |
| DYNAMODB JSON_LINES | `jsonl/bridges` | 207 |
| DYNAMODB JSON_LINES | `jsonl/coreness` | 207 |
| DYNAMODB JSON_LINES | `jsonl/path-evidence` | 9 |
| DYNAMODB JSON_LINES | `jsonl/edge-support` | 370 |
| DYNAMODB JSON_LINES | `jsonl/affiliation-edges` | 50 |
| DYNAMODB JSON_LINES | `jsonl/work-topic-links` | 120 |
| S3_VECTORS JSON_LINES | `jsonl/semantic-summaries` | 368 |

AFFILIATED_WITH was 142 edges in the superseded first run and is 50 after the human's "Graph-backed only"
join rule (8 researchers, 39 institutions; join basis CANONICAL_ID 23, MENTION_MAPPING 27) ([02r2]
VALIDATION RESULTS; [run-status], "AFFILIATED_WITH join rule").

The run manifest of this sample has `invariantFailures []` and 109 invariants checked, one of which carries the
Work-position phrase the loader requires (section 5.6) ([02b] VALIDATION RESULTS; replayed in section 15).

### 3.2 Part-file selection

Each `neptune/<layout>/` and `jsonl/<table>/` directory holds `part-*` data files plus `_SUCCESS`,
`._SUCCESS.crc` and `.part-*.crc` ([02r2], orchestrator checks; replayed in section 15). The loader reads
only the explicit part files: on the sample each selected entry read 1 part file and left out 3 markers
([05a] VALIDATION RESULTS). Accepting non-part files is a killed mutation ([05a] M12).

### 3.3 Neptune openCypher CSV layouts (`neptune-opencypher-csv-v1`)

Ten layouts, owned by core (`NeptuneCsv`). Header order as recorded in [01] (eight layouts), [rep01]
(column `evidencePointer` renamed to `representativeWorkIdsRef`), [01b] (HAS_TOPIC) and [01c]
(AFFILIATED_WITH, 19 columns). Each header below was compared with the first line of the part file in the
storage test fixture and in the Spark sample output (section 15).

| Layout | Header |
|---|---|
| Researcher | `:ID,:LABEL,displayName:String,normalizedName:String,identityConfidence:Double,resolutionPolicyVersion:String,runId:String` |
| Work | `:ID,:LABEL,title:String,normalizedTitle:String,year:Int,source:String,sourceRecordId:String,venueId:String,doi:String,arxivId:String,abstractTextRef:String,authorCount:Int,runId:String` |
| Venue | `:ID,:LABEL,name:String,normalizedName:String,runId:String` |
| Institution | `:ID,:LABEL,name:String,normalizedName:String,countryCode:String,runId:String` |
| Topic | `:ID,:LABEL,label:String,normalizedLabel:String,parentTopicId:String,runId:String` |
| AUTHORED | `:ID,:START_ID,:END_ID,:TYPE,mentionId:String,authorOrdinal:Int,teamSize:Int,year:Int,resolutionConfidence:Double,policyVersion:String,runId:String` |
| PUBLISHED_IN | `:ID,:START_ID,:END_ID,:TYPE,policyVersion:String,sourceEvidence:String,runId:String` |
| COAUTHORED_WITH | `:ID,:START_ID,:END_ID,:TYPE,jointPublicationCount:Long,firstCollaborationYear:Int,lastCollaborationYear:Int,windowStartYear:Int,windowEndYear:Int,windowLabel:String,policyVersion:String,representativeWorkIds:String,representativeWorkIdsRef:String,runId:String` |
| HAS_TOPIC | `:ID,:START_ID,:END_ID,:TYPE,score:Double,rank:Int,source:String,policyVersion:String,runId:String` |
| AFFILIATED_WITH | `:ID,:START_ID,:END_ID,:TYPE,basis:String,source:String,sourceAuthorId:String,researcherJoin:String,joinMentionId:String,joinLinkId:String,joinDecisionIds:String,inAffiliationHistory:Bool,lastKnown:Bool,firstYear:Int,lastYear:Int,years:String,sourceEvidence:String,policyVersion:String,runId:String` |

File rules ([01] CONTRACT; [rep01] findings 2, 4; [01b] finding 2): UTF-8, no BOM, unpaired surrogates
refused, strict decoder; quote exactly when a field contains comma, quote, CR or LF, or starts or ends with
a character at or below U+0020 or other whitespace; inner quotes doubled; LF ends a record (the parser
accepts CRLF); an absent optional value is an empty field; doubles via `java.lang.Double.toString`. The
matching Neptune format facts (empty field means no value, quoted CR/LF, exponent form, LF terminators
partly evidenced for openCypher, Bool values) are in [limits] addenda 1 and 2. A Bool other than `true`
loads as false in Neptune, so the core check accepts only `true`, `false` or empty ([limits] addendum 2).
`years` (AFFILIATED_WITH) is one quoted comma-joined String, not a list, and holds observed years, not an
interval ([limits] addendum 2; [01c] DECISIONS).

### 3.4 ID rules

From [01] CONTRACT, [01b] DECISIONS and [01c] DECISIONS:

- Node `:ID` is the record's `StableIds` value, the same as in Parquet. No ID spaces are used; node IDs of
  the 5 labels are disjoint by format, so the stored ID equals the `:ID` value and runtime lookup needs no
  translation ([01]).
- COAUTHORED_WITH `:ID` = `CoauthorEdge.edgeId` (`coedge-v1`); `:START_ID` researcherA, `:END_ID`
  researcherB in canonical pair order, matched without direction; `representativeWorkIdsRef` =
  `EdgeSupportRecord.pointer(edgeId)` ([01]; [rep01] findings 1, 3).
- PUBLISHED_IN `:ID` = `GraphEdge.edgeId` via `StableIds.publishedInEdgeId` ([01]).
- AUTHORED `:ID` = `StableIds.authoredEdgeId(researcherId, workId, mentionId, policy)`, one ID per mention
  ([01]).
- HAS_TOPIC `:ID` = `StableIds.hasTopicEdgeId` = `graphEdgeId(HAS_TOPIC, workId, topicId, policy, [workId,
  source.id])` ([01b]).
- AFFILIATED_WITH `:ID` = `StableIds.affiliatedWithEdgeId` = `graphEdgeId(AFFILIATED_WITH, researcherId,
  institutionId, policy, [pointer])`; `sourceEvidence` = `author-enrichment/<source id>/<encoded
  sourceAuthorId>` or `researcher/<researcherId>` ([01b]). The edge ID formula did not change when the join
  basis was added ([01c]).
- Every relationship `policyVersion` equals the load manifest's `graphPolicyVersion` ([rep01] ASSUMPTIONS 2;
  [02] VALIDATION RESULTS).

AFFILIATED_WITH join basis (human decisions "Graph-backed only (Recommended)" and "Yes, record it
(Recommended)", [run-status]): `researcherJoin` is CANONICAL_ID (researcher ID equals
`AffiliationEdge.canonicalResearcherId(source, sourceAuthorId)`, OpenAlex only, no join fields) or
MENTION_MAPPING (a job-1 mention mapping already in the graph, with `joinMentionId`, `joinLinkId` and
ascending `joinDecisionIds`); canonical takes precedence, then the smallest `joinMentionId` ([01c]
DECISIONS). The basis is required on every AUTHOR_ENRICHMENT edge ([stepC] DECISIONS). The sample file:
50 rows, CANONICAL_ID 23, MENTION_MAPPING 27, 0 without a basis ([stepC] VALIDATION RESULTS).

## 4. S3 key layout

Buckets come from config-v1 `StorageConfig` ([05a] "Schemas"; [s03] config switch-over):

| Bucket | Key layout |
|---|---|
| rawBucket | `raw/<source>/<sourceVersion>/<path>` |
| curatedBucket | `curated/hadoop/<snapshot>/<hadoopRun>/<table>/<part>` (keeps the Hadoop enrichment export so the AFFILIATED_WITH `sourceEvidence` pointer resolves; round 4 finding 5, [run-status]) |
| graphBucket | `graph/spark/<snapshot>/<sparkRun>/<run-relative path>` |
| graphBucket (Neptune staging) | `graph/neptune-load/<run>/<nodes\|relationships>/<set tag16>/<layout>/<file>` (section 5.2) |
| ragBucket | `semantic-context/<indexId>/<run>/<summaryId>.json` (Phase 8: a `semantic-context-v1` document when a renderer is used, else the summary line, section 7.3) |
| curatedBucket (Phase 8) | `curated/embeddings/<model id>/<dimension>/<text sha256 hex>.f32` (embedding reuse, section 7.6; the model ID is percent-encoded as one segment, so `amazon.titan-embed-text-v2:0` becomes `amazon.titan-embed-text-v2%3A0`, [layout] `embeddingCache`) |
| reportsBucket, else curatedBucket | `reports/load-rejections/<run>/<target>/<name>.<format>.<sha16>.jsonl` |
| reportsBucket, else curatedBucket | `reports/load-reports/<run>/load-report.<tag16>.json` (content-addressed; [s03] finding 7) |
| logsBucket, else curatedBucket | `logs/<component>/<run>/<name>` |

Key segments are percent-encoded outside `[A-Za-z0-9._=-]`; every key carries a snapshot or source version
and a run ID ([05a] "Schemas"). Objects are create-only (If-None-Match) ([05a] "Idempotency" (5)). A
double-encoding bug in summary IDs (`sum-v1%253A`) was found by the tests and fixed ([05a] COMMANDS RUN).

Reports and logs: `S3Layout` uses `storage.reportsBucket` and `storage.logsBucket` when they are set and falls
back to `curatedBucket` otherwise ([s03] config switch-over and README fields "S3"; config keys from [01e]).
The Terraform for the two buckets is routed to `infra-engineer` ([s03] BLOCKED-ON OWNER).

## 5. Neptune bulk load

### 5.1 Format and loader settings

Format `opencypher` (RFC 4180 CSV, UTF-8, nodes and relationships in separate files under one S3 prefix)
([limits]). Settings as of repair 04 ([05a] "Idempotency" (6); [s03] findings 1, 2 and ASSUMPTIONS 8; [s04]
N3 and README fields "Settings"):

| Setting | Value | Why (source) |
|---|---|---|
| IDs | user-provided `:ID` on nodes and edges; `userProvidedEdgeIds` TRUE | Explicit relationship IDs let a failed load resume and detect duplicates ([limits]); [05a] M11 |
| `mode` | NEW for a new staging folder; RESUME only to retry a FAILED load of the same folder; never AUTO | [s03] finding 2; [graph] `LoadMode` doc. Replaces Part A's AUTO ([r8] finding 2) |
| `failOnError` | TRUE | [05a] |
| `parallelism` | LOW since `storage-loader/14` (P15-WO-50; MEDIUM before) | openCypher loads can hit `LOAD_DATA_DEADLOCK`, fixed by lowering parallelism (the default is HIGH) ([limits]). Lowered to LOW after Experiment B's nodes load ran out of memory (`OUT_OF_MEMORY_ERROR`) on `db.t4g.medium` at MEDIUM; LOW and MEDIUM may both mean one thread on a 2-vCPU instance, and B's load completed at LOW on `db.r6g.large` ([model] lines 119 to 133, 546 to 549 and 629; [p15s50]; [experiments.md](experiments.md) section 2.2) |
| `updateSingleCardinalityProperties` | TRUE | Kept by the human's "Latest run wins" decision (section 5.4) |
| Requests | one load per kind (nodes, relationships); relationships wait on a pending nodes load and are not submitted if nodes failed | [s03] finding 1; 64-job queue limit ([limits]) |
| Status polls | `statusPolls` default 1, wait `statusPollMillis` | [s03] finding 1, ASSUMPTIONS 8 |
| Run lease | `leaseSeconds` default 900 (allowed 60 to 86400) | [s03] ASSUMPTIONS 8 |
| Poll-versus-lease check | settings refused when `statusPollMillis + 5 x retry.maxTotalDelayMillis + 30 s >= leaseSeconds` | [s04] N3; see the round 12 finding 1 condition below |
| Credential | IAM role (`iamRoleArn`); config key `neptune.loaderRoleArn` | `iamRoleArn` is recommended, access keys are deprecated ([limits]); [01e] |
| Loader rule version | `storage-loader/14` (Phase 15, P15-WO-50: the default Neptune bulk-load `parallelism` is LOW instead of MEDIUM; no schema change); was `storage-loader/13` (P15-WO-48: a FAILED Neptune load's error detail is kept in a create-only RunLedger step `neptune-failure#<kind>#<loadId>`, one `neptune_load_failed` log line per failure; the opt-in is `resubmitFailedLoads = false`, a diagnosis-only pass that polls and records a FAILED load without resubmitting it, while the default `true` resubmits it once with RESUME; no CLI flag; additive schema only ([model] lines 115-116 and 598-604)); `storage-loader/12` (P15-WO-15: an opt-in total vector cap of a run, rule `vector-cap-v1`, the rest recorded `WITHHELD_BY_CAP`, so a capped run COMPLETEs); `storage-loader/11` (P15-WO-04 with P15-WO-04a: batched embedding requests, `embedCalls` counts provider requests, `RefusalCode.INTERRUPTED`); was `storage-loader/10` (Phase 13b, P13B-B4, finding P11-R4-01: a load ID that a submit returns directly while the folder has a NOT_ACCEPTED attempt is recorded in that attempt's optional `acceptedAfter` and is the run's own for every later scan; section 16.2; P13B-B4-REPAIR-01 kept `/10`, because no record shape changed); was `storage-loader/9` (Phase 11, P11-REPAIR-22, finding P11-R3-01: the late-acceptance scan takes the load IDs of every attempt step of the run, RECONCILED ones included, as the run's own; no schema change; section 5.3.1); was `storage-loader/8` after P11-REPAIR-20 (continuation of finding P11-R2-01: every load listing checked against the open attempts of every folder, a final sweep after the pass's last submit, every late load polled, the attempt record's optional `checkedThrough`), `storage-loader/7` after P11-REPAIR-17 (P11-R2-01: late-acceptance check before each submit of a folder, superseded `SUBMIT_UNKNOWN` reconciled against its own folder), `storage-loader/6` after P11-REPAIR-06 (finding P11-R1-07: unknown-outcome Neptune submits recorded and reconciled before any retry, `SUBMIT_UNKNOWN`, `neptune-submit#<kind>#<nnn>`, `neptuneSubmitAttempts`), `storage-loader/5` after Phase 8 (P8-WO-01: embedding batches, renderer, embedding reuse, four new metadata keys), `storage-loader/4` after repair 05 and `storage-loader/3` after repair 04 | [model] lines 68 to 142 (the `/11` to `/14` notes and `LoaderRuleVersion`, Phase 15); [p15s50]; [p15s48]; [p15s15]; [p15s04]; [p13b4] FILES MODIFIED and ASSUMPTIONS 1; [p13b4r1] P13B-R4-04; [model] lines 59 to 67 (P13B-B10-DOCS); [p11s22] RULE VERSION; [p11s20] VERSION; [p11s17] VERSION; [p11s06] DESIGN; [model] lines 17 to 60 [were 17 to 54] (Phase 11); [p8s01] "Phase 7 behaviour changed" item 1; [s05] DESIGN; [s04] README fields "Load report" |

The loader builds its settings from config-v1 (`LoadSettings.fromConfig(cfg, loaderId, clock)`). A missing
`neptune.loaderRoleArn` is a CONFIGURATION refusal at that key, never a fallback; the role-ARN rule is core's,
with a 2,048-character cap ([s03] config switch-over; [r11] "R9 F2 config refusals", "R9 F3 role ARN").

Condition before Part B (round 12 finding 1, LOW): the check's `5` undercounts; the FAILED-then-RESUME path has
up to 8 retried calls, and call latency is not counted. Defaults are safe (8 x 1.5 s = 12 s, within the 30 s
margin), but a large retry policy can pass the check and outlive the lease. Fix: count the worst path or cap the
retry policy relative to `leaseSeconds` ([r12] finding 1; [wo05] "Conditions before Part B").

### 5.2 Staging and staged-set folders

The loader stages Spark's bytes unchanged under a folder per kind and per staged set:
`graph/neptune-load/<run>/<nodes|relationships>/<16-hex set tag>/<layout>/<file>`. The set hash is the sha256 of
the sorted lines `<layout>/<file>\t<sha256>`. A new set is a new folder, loaded with NEW; RESUME is used only for
a FAILED load of the same folder; AUTO is never used ([s03] finding 2 and README fields "S3", "Idempotency").
The tag comes after the kind, so a change in one kind never reloads the other; round 11 judged this "sound,
better than the suggested layout" (no cross-kind reloads; no prefix capture; a tag collision fails closed)
([r11] "Judgments").

This closes round 8 finding 2: with one mutable folder and AUTO, a file added later might never load, a table
staged and later withheld left a permanent STAGING_MISMATCH, and after a human graph repair AUTO reloaded nothing
([r8] finding 2). Tests: "adding a staged table stages a new folder, loaded with NEW" and "removing a staged
table stages a new folder instead of a permanent mismatch" ([s03] finding 2; killing mutations A2, B3).

On the sample, 10 files are staged (5 node and 5 relationship layouts, AFFILIATED_WITH included), and every
staged file is in the fake graph ([sample] lines 72 to 75). Part A staged 9, because it withheld
AFFILIATED_WITH ([05a] VALIDATION RESULTS).

Residual (round 11 "2C"): after a human graph repair, the ledger still says LOADED; the remedy is a human ledger
reset described in the repair runbook ([r11] "R8 F2"; [s04] LOW notes). No such runbook exists under `docs/`
yet (section 13).

### 5.3 Neptune status step

Round 8 finding 1 (HIGH) was that Part A counted SUBMITTED as complete and registered the run without calling
`GraphBulkLoader.status` ([r8]). As repaired ([s03] finding 1, ASSUMPTIONS 4 to 6):

- SUBMITTED is not complete. The stored load IDs are polled; a Neptune step becomes LOADED only on Neptune
  COMPLETED. Any adapter status other than COMPLETED, QUEUED or IN_PROGRESS maps to FAILED ([graph] doc).
- A FAILED load is recorded and resubmitted once per pass with RESUME on the same folder; a second failure in
  the same pass stays FAILED until the next pass. FAILED is not terminal ([s03] README fields "Keys").
- A permanent status-poll error (for example NotFound) leaves the entry FAILED and the run PARTIAL without
  resubmission; a stuck load ID needs a human.
- A crash between submit and recording SUBMITTED makes the next pass submit the same folder as NEW; with
  user-provided IDs and identical data that changes nothing.
- The fake models QUEUED, IN_PROGRESS, FAILED, dependency failure, NEW/RESUME/AUTO and the 64-load cap ([r11]
  "Judgments").

Tests: `NeptuneStatusSpec` (8 tests: "a submitted load is not complete", "a FAILED load reopens...", "bounded
polls", "transient status error" and others), killing mutations A1, B1, B2 ([s03]). Not modelled and accepted for
Part A: a FAILED Neptune job is modelled as loading nothing (a real one may commit partly; harmless with stable
IDs), load-status retention is assumed forever, and the conservative RESUME reading is unverified against live
Neptune ([r11] "Judgments"; [s03] RISKS).

#### 5.3.1 Unknown submit outcome: reconcile before retry (Phase 11, `storage-loader/6` to `storage-loader/9`)

This subsection first describes `storage-loader/6` (P11-REPAIR-06), as written on 2026-11-15 and re-read by
P11-REPAIR-DOCS-4 on 2026-11-16. P11-REPAIR-17 (`storage-loader/7`), P11-REPAIR-20 (`storage-loader/8`) and
P11-REPAIR-22 (`storage-loader/9`) then changed what happens after a NOT_ACCEPTED result and on every later
listing; that is in "Late acceptance" at the end of this subsection. Those repairs also moved code lines.
P11-REPAIR-DOCS-6 re-read every `[loader]`, `[submit]`, `[ledger]` and `[model]` line of this subsection on
2026-11-16 against the tree after P11-REPAIR-22. In the `/6` part a changed number keeps the P11-REPAIR-DOCS-4
number in brackets (`DOCS-4:`); where the code that did a `/6` step has since moved into a later function, the
current function is named.

Finding P11-R1-07 (MINOR, storage-engineer): `RunLoader` retried a transient submit error, but the Neptune loader API
takes no client token. When the submit response was lost after Neptune accepted the job, the same folder was
submitted twice with mode NEW, and the first accepted load ID was never recorded in the RunLedger or the load report
and never polled (observed submits=3, folders=2, unreportedAcceptedLoads=1). The final graph state was not affected;
provenance missed a Neptune load ([p11rv1] P11-R1-07).

Repair P11-REPAIR-06 chose option (a), reconcile before any retry, with every unknown attempt recorded ([p11s06]
DESIGN). What the loader does now ([loader] `attemptStepsOf`, lines 749 to 766, and `neptuneSet`, lines 945 to
1456 [DOCS-4: 769 to 776 and 885 to 1101]; [submit]; [ledger] lines 62 to 64, 423 to 452 [DOCS-4: 423 to 448]):

- **Listing before every submit.** Before each submit the loader takes one load listing of at most
  `ServiceLimits.NeptuneLoadListMax` = 100 IDs (`SubmitReconcile.listing`; since `storage-loader/7` the call is in
  `lateCheck`, [loader] line 1114 [DOCS-4: 939]; [svclimits] line 99).
- **Unknown outcome.** A transient error from `submit` means the outcome is unknown: Neptune may have accepted the job.
  It is never retried blindly. The attempt is written to its own ledger step `neptune-submit#<kind>#<nnn>`
  (`RunLedger.neptuneSubmitStep`, [ledger] line 452 [DOCS-4: 448]; numbered from 1 per kind, at most 999 steps,
  `MaxSubmitAttemptSteps`, line 451 [DOCS-4: 447]). The step's `detail` is a `SubmitAttemptRecord` JSON: the attempt,
  the request as sent and the listing taken before the submit ([submit] lines 65 to 81 [DOCS-4: 60 to 68]; since
  `/8` also the optional `checkedThrough`). The Neptune step moves to `SUBMIT_UNKNOWN` (`RunLedger.SubmitUnknown`,
  [ledger] line 432 [DOCS-4: 428]) and keeps its earlier load ID, if any.
- **Reconcile.** `SubmitReconcile.reconcile` ([submit] lines 126 to 201, with `check` and `decide` [DOCS-4: 75 to
  157]; called from `resolve`, [loader] lines 1053 to 1086) takes one listing after the failed submit. The
  loads newer than the submit are the IDs before the first one already known to the ledger for that folder or present
  in the "before" listing; each is attributed by `status(...).source`. Its three results:

| Result | When | Recorded as | What happens next |
|---|---|---|---|
| Found | one or more newer loads have the folder as source | attempt step `RECONCILED` with the load ID | the accepted ID(s) are recorded, reported and polled like a returned ID |
| NotAccepted | no newer load is from the folder, and the listing provably reaches back past the submit: it is shorter than the limit (the whole history), or it holds a known or "before" ID | attempt step `NOT_ACCEPTED` | the folder is submitted again after the same backoff and within the same attempt limit |
| Unresolved | the listing failed or is unsupported, or a newer load's status fails or carries no source, or a full listing does not reach back to the submit | the step stays `SUBMIT_UNKNOWN` | the set becomes FAILED and the run PARTIAL; the folder is not submitted again; the next pass reconciles the stored attempt, with its stored "before" listing, before it submits anything for the folder ([loader] line 1442 [DOCS-4: 1100]) |

- **Load report.** `LoadReport.neptuneSubmitAttempts` ([model] line 377 [DOCS-4: 356]) lists every submit attempt of
  the pass, and every earlier unknown-outcome attempt the pass reconciled, with outcome `ACCEPTED`, `REFUSED`,
  `UNKNOWN`, `RECONCILED` or `NOT_ACCEPTED` ([submit] lines 6 to 23 [DOCS-4: 6 to 18]). An accepted ID is added to `neptuneLoadIds` even if
  recording it in the ledger fails ([p11s06] DESIGN). A load report stored before `storage-loader/6` (no
  `neptuneSubmitAttempts`) still reads ([p11spec] test "a load report stored before storage-loader/6 ... still reads").
- **Port change in `storageApi`, backward compatible.** `GraphBulkLoader.listLoads(limit)` ([graph] lines 166 to 174)
  returns load IDs most recent first, queued jobs included; its default returns a permanent `Invalid`, so existing
  implementations compile unchanged. `GraphLoadStatus.source: Option[String] = None` ([graph] lines 135 to 146) carries
  the job's source folder (Neptune `overallStatus.fullUri`). rag and services do not use `GraphBulkLoader` ([p11s06]
  STORAGEAPI PORT CHANGE).
- **Unchanged** ([p11s06] DESIGN): the ledger on the normal path, resume, RESUME after FAILED, polling, leases and
  content binding; the 168 storage tests that existed before the repair pass without edits.

Tests and run evidence (AGENT-RAN; the orchestrator read the gate log, [p11s06]): `NeptuneSubmitOutcomeSpec` ([p11spec])
ran 15 tests with 0 failed ([p11g06] line 20; the report's FILES CREATED says 14). Before the fix, the 4 tests that use
the old API gave "Failed: Total 4, Failed 3, Errors 0, Passed 1" ([p11b06] line 68): a lost response gave 3 submits
(the nodes folder twice) and COMPLETED. After: 2 submits, one per folder. The 15c mirror line reads "P11-REPAIR-06
15c-mirror: submits=2 folders=2 maxSubmitsPerFolder=1 loadIdsReported=2 unreportedAcceptedLoads=0" ([p11g06] line 17).
Repair gate: storageApi "Passed: Total 44, Failed 0" (line 15), storage "Passed: Total 183, Failed 0" (line 86), rag
279/0 (line 267), services 136/0 (line 314); adversarial "Failed: Total 120, Failed 1, Errors 0, Passed 119" (line
419), the one failure being the observation test P11FaultSpec P11-15c, whose fault wrapper does not forward
`listLoads` (routed to test-engineer); `GATE_EXIT=1` (line 424). A full `sbt check` was not run by storage-engineer
([p11s06] TEST RESULTS).

**Open item: Neptune listing order (not confirmed).** The reconcile rule relies on `listLoads` listing most recent
first ([submit] lines 90 to 98 [DOCS-4: 77 to 85]). storage-engineer wrote the Neptune behaviour from memory ([p11s06] ASSUMPTIONS 1):
[svclimits] lines 94 to 98 mark the listing limit as not captured through the aws-docs server and to be verified
before the live adapter is written, and the port doc ([graph] lines 166 to 172) states the order without a source. The orchestrator checked it against AWS documentation (aws-docs
MCP, read as recorded in [p11s06]; https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-status-requests.html
and https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-status-examples.html):

| Premise | Result of the check |
|---|---|
| `limit` is 1 to 100, default 100 | CONFIRMED |
| `overallStatus.fullUri` carries the load's source URI | CONFIRMED (example response) |
| queued (`LOAD_IN_QUEUE`) load IDs come first, sorted from most recent to earliest | CONFIRMED, for queued loads only |
| order of the load IDs that are not queued | NOT CONFIRMED: not stated on these pages |

So the "most recent first" premise rests on documentation only for queued loads. This stays open for the live adapter
(Phase 12 or later) ([p11s06] orchestrator check; [p11-status] P11-REPAIR-06 row). `documentation-engineer` did not
read these pages for this pass.

Residual risks ([p11s06] RISKS, BLOCKED-ON EVIDENCE):

- Any loader that cannot list leaves an unknown-outcome submit unresolved: the run stays PARTIAL and the folder is
  not resubmitted until a listing-capable loader reconciles it or a human acts. (Corrected in P11-REPAIR-DOCS-5,
  docs review P11-D1-03, [p11drev1]: this bullet used to say "including every current test wrapper". Since test-engineer's
  P11-REPAIR-08 the adversarial wrapper `LossyBulkLoader(inner, listing)` forwards `listLoads` when `listing` is
  true ([p11fault] lines 130 to 148): P11-15c uses it and asserts COMPLETED, two submits, one per folder, and no
  accepted load missing from the report (lines 153 to 183); P11-15c' uses `listing = false` and asserts PARTIAL
  and one submit (lines 185 to 213). In P11-WO-05 `P11FaultSpec` finished "0 failed, 0 ignored, 14 total"
  ([p11wo05] line 1660).)
- One extra `listLoads` call before every submit.
- Not covered: a crash after Neptune accepts but before the ledger records (the existing crash bullet above).
- A `SUBMIT_UNKNOWN` step whose set hash differs from the current set is not reconciled; its attempt stays recorded
  ([loader] line 1442 [DOCS-4: 1100] checks `e.contentHash == set.setHash`). (`storage-loader/6` only: from
  `storage-loader/7` such a step is reconciled against its own folder first; see "Late acceptance" below.)
- No bounded load test against a real environment: no live adapter, no approved environment, no AWS call.
- Manual action, only if a live run stays unresolved: a human checks the Neptune loads for the folder named in the
  `neptune-submit#...` step (`incident-responder` with human approval) ([p11s06] MANUAL ACTION REQUIRED).

**Late acceptance (`storage-loader/7` to `storage-loader/9`; findings P11-R2-01 and P11-R3-01).** Added by
P11-REPAIR-DOCS-5 on 2026-11-16 from the saved reports [p11s17] and [p11s20] and their logs; P11-REPAIR-DOCS-6 added
`storage-loader/9` from [p11s22] and its logs and re-read every code line on 2026-11-16 after P11-REPAIR-22 (a
changed number keeps its P11-REPAIR-DOCS-5 value in brackets, `DOCS-5:`).

Finding P11-R2-01 (MINOR, storage-engineer; code review round 2): a submit times out on the client while the
request is still in flight, and Neptune registers the load a moment later. The reconciliation listing does not show
it yet, so the result is `NotAccepted`, and the folder is submitted again; the first accepted load is never recorded
in the RunLedger or the load report and never polled. Second part: a `SUBMIT_UNKNOWN` step whose set hash differs
was never reconciled ([p11rv2] P11-R2-01).

`storage-loader/7` (P11-REPAIR-17, [p11s17] PART 1 DESIGN, PART 2 DESIGN, VERSION):

- **Late-acceptance check before a submit.** If the folder has a NOT_ACCEPTED attempt, its newest one is reconciled
  again on a fresh listing. A load found is recorded in that attempt step (RECONCILED, "accepted late: ..."),
  reported, adopted as the Neptune step's load ID and polled; the folder is not submitted. A check that cannot
  decide submits nothing: the set is FAILED and the run PARTIAL. Nothing found: the submit goes ahead, with the
  check's listing stored as that attempt's `listedBefore`.
- **Superseded `SUBMIT_UNKNOWN`.** A `SUBMIT_UNKNOWN` Neptune step of another set hash is reconciled against its own
  folder, `listedBefore` and set hash first (`supersededUnknown`, [loader] line 1342, dispatched at line 1444
  [DOCS-5: 1322 and 1424]). Found:
  RECONCILED with the old hash, the IDs reported, and the current set submitted NEW. NOT_ACCEPTED or already
  RECONCILED: the current set submitted NEW. Unresolved or unreadable: nothing submitted, the set FAILED, the run
  PARTIAL, and the Neptune step keeps `SUBMIT_UNKNOWN` with the old hash so the next pass retries.
- Evidence: `NeptuneLateAcceptanceSpec` (6 tests) and `NeptuneSubmitOutcomeSpec` before the fix "Failed: Total 21,
  Failed 5, Errors 0, Passed 16" ([p11b17] line 82), after "Passed: Total 21, Failed 0" ([p11a17] line 22); repair
  gate storageApi 47/0 (line 18) and storage "Passed: Total 193, Failed 0" ([p11g17] line 104). No schema change.
- test-engineer's R19-b1 guard (`P11LateAcceptanceSpec`, the real `RunLoader`, 18 cases) then measured the window
  `/7` left: from `after` = 2 on, the late load registers after the resubmit, and the run still reaches COMPLETED
  with a duplicate nodes load that is in no load report, in 14 of 18 cases, 19 such loads ([p11t19] RISKS 1). The
  orchestrator routed that to storage-engineer as P11-REPAIR-20 ([p11t19] orchestrator note).

`storage-loader/8` (P11-REPAIR-20, [p11s20] DESIGN, VERSION; [model] lines 44 to 52, the `/8` history note):

1. **One listing checked against every watched attempt.** `SubmitReconcile.scan` ([submit] line 242 [DOCS-5: 241];
   `Watched` at line 213) checks one listing against every watched attempt. An attempt's window is the part of the
   listing before its first anchor; the anchors are its `listedBefore` plus its `checkedThrough`. A load the run
   already knows (any folder) is skipped and does not end the window. Under `/8` "known" meant the IDs noted in the
   pass (the Neptune steps' load IDs as read at the start of the Neptune phase, and every ID accepted or adopted
   since) and the IDs of the open attempt steps only; `/9` widens it to every attempt step (below; [loader] lines
   786 to 792 and 830 to 837). Each other load's status is read once, and a load whose source is
   the attempt's folder is a late acceptance. Found loads of one folder are shared newest first, one per attempt
   whose window holds them, with the extras going to the newest such attempt. None found: NotAccepted if the
   listing is shorter than 100 or holds an anchor, else Unresolved. A status failure in a folder's window makes every
   attempt of that folder Unresolved. The scan takes no listing of its own and makes at most 100 status calls, each
   retried.
2. **Before any submit** (`lateCheck`, [loader] line 1103 [DOCS-5: 1093]). One listing is scanned against every
   open (UNKNOWN or NOT_ACCEPTED) attempt of the run: both kinds, every set hash, superseded folders included. Every
   load found is recorded (RECONCILED, "accepted late: found in the load listing taken before the submit of
   <folder>", [loader] lines 876 and 1131 [DOCS-5: 868 and 1115]) and added to the current set's reported attempts
   and load IDs. A load found for the folder
   being submitted is adopted (the newest that is not FAILED) and the submit is skipped. The submit stops (set
   FAILED, run PARTIAL) when a NOT_ACCEPTED attempt of that folder cannot be decided, an open step is unreadable,
   or the ledger fails. Undecided attempts of other folders do not stop it; the final sweep decides them.
3. **Final sweep** (`lateSweep`, [loader] line 1589, called after the sets at line 1735 [DOCS-5: 1569 and 1709]).
   It reads only, unless open attempts exist; then it renews the leases and takes one listing. Loads found are
   recorded ("... found in the final load listing of the pass"). Each NOT_ACCEPTED attempt that the listing decided
   gets that listing as its `checkedThrough` ([submit] line 80; `LateWatch.checked`, [loader] line 910 [DOCS-5:
   902]). A failed listing, or an Unresolved NOT_ACCEPTED attempt, makes the run failure "Neptune late-acceptance
   sweep: ..." ([loader] line 1591 [DOCS-5: 1571]), so the run is PARTIAL.
4. **Polling of late loads.** Every late load that is not a set's load of record is polled up to `statusPolls`
   times (`pollLate`, [loader] line 1658 [DOCS-5: 1632]; the sweep polls every RECONCILED attempt step's load
   that is not a set's load of record, superseded sets included, lines 1643 to 1650); its end state is added to the
   attempt detail and its ID to
   `neptuneLoadIds`. A late load still queued or running, or whose status read fails, keeps the run PARTIAL, and it
   is polled again next pass. **A FAILED late load is reported and does not block COMPLETED** (it is never a set's
   load of record, and blocking would leave a run stuck PARTIAL). This is a design choice that the human has not
   yet decided ([p11s20] ASSUMPTIONS 2 and MANUAL ACTION REQUIRED, "optionally decide ASSUMPTIONS 2"; open item). An
   UNKNOWN attempt is recorded only when its load shows: its set is already FAILED, and the next pass adopts the load
   through `resumeUnknown` ([loader] line 1287 [DOCS-5: 1270]).
5. **The COMPLETED condition.** A run is COMPLETED only if the final listing of that pass reached back past the
   anchors of every NOT_ACCEPTED attempt (or held the whole history) and showed no unrecorded load of its folder
   ([p11s20] EXACT GUARANTEE).
6. **Schema.** The attempt record (the ledger step detail) gains the optional `checkedThrough` (null when `None`;
   older records read as `None`, tested). No load-report field is added ([p11s20] VERSION).

The exact guarantee, quoted from [p11s20] EXACT GUARANTEE (`storage-loader/8`): "within a pass, every listing taken
after an unknown-outcome submit is checked (the reconciliation listing, the listing before every submit of any
folder, the final listing after the last submit). A late load (a load of folder F, newer than an open attempt of
F's anchors, not yet recorded) is recorded in an attempt step of F (RECONCILED, "accepted late"), reported in
neptuneLoadIds and neptuneSubmitAttempts of that pass, and polled until Neptune reports COMPLETED or FAILED; until
then the run is PARTIAL. Found before a submit of F, it is adopted instead of the submit, unless Neptune already
reports it FAILED. A run is COMPLETED only if the final listing of that pass reached back past the anchors of every
NOT_ACCEPTED attempt (or held the whole history) and showed no unrecorded load of its folder."

**Difference between the report and the code (docs review P11-D2-02, [p11rv3]).** The quoted guarantee lists "the
reconciliation listing" among the listings that are checked. In the code that listing is checked only against the
attempt's own folder: `resolve` calls `SubmitReconcile.reconcile` for the one attempt being reconciled ([loader]
lines 1053 to 1086; [submit] lines 126 to 201), and it is not `scan`ned against the open attempts of other
folders. Only the listing taken before a submit (`lateCheck`) and the final listing (`lateSweep`) are scanned
against every open attempt. The code's own scaladoc says exactly that ([loader] lines 967 to 971, which the review
cites as 959 to 963, before P11-REPAIR-22 moved them). The code is described here. The review finds "no practical
effect below 100 loads between listings" ([p11rv3] P11-D2-02).

The remaining windows, quoted from [p11s20] REMAINING WINDOW:

- (a) "a load Neptune registers after the final listing of the pass that completes the run: in no report, never
  polled (a bounded quiet-period wait before the final listing would narrow it; needs a settings change and a Phase
  12 measurement of real registration delay)."
- (b) "a load registering between a listing and the submit right after it: that submit still goes ahead (a
  duplicate), but the load is found by the next listing or the final sweep."
- (c) "every rule assumes Neptune lists loads most recent first (Phase 12 live check)."

Evidence (AGENT-RAN; [p11s20] TESTS and TEST RESULTS):

- Before the fix (the unchanged `/7` loader with the new `NeptuneLateSweepSpec` and the two existing specs): "Failed:
  Total 28, Failed 7, Errors 0, Passed 21" ([p11b20] line 143), grid "cases=26 bad=2" (line 38). After: "Passed:
  Total 28, Failed 0" ([p11a20] line 63), grid "cases=26 bad=0 casesWithLoadAfterFinalListing=18" (line 47).
  `LateScanSpec` (7 tests, added after the fix): "Passed: Total 7, Failed 0" ([p11s20scan] line 15).
- Repair gate ([p11g20]): storageApi "Passed: Total 47, Failed 0" (line 18), storage "Passed: Total 207, Failed 0"
  (line 142), adversarial p11.* and storage.* "Passed: Total 148, Failed 0" (line 258). The first gate attempt
  failed on `DynamoLoadSpec` (216 mutations instead of 214, because the sweep renewed both leases every pass); the
  sweep was changed to renew only with open attempts or per poll, and that log is kept as `gate-attempt1.log`
  ([p11s20] COMMANDS RUN). A full `sbt check` was not run by storage-engineer.
- R19-b1 on `/8`: "cases=18 casesInResidualWindow=14 residualLoadsInNoReport=13 violations=0" ([p11g20] line
  228), against 19 such loads on `/7`; all 18 provenance lines show `unreportedLateLoads=0` (orchestrator check in
  [p11s20]). The report states that all 13 remaining loads register after the final listing, window (a), and equal
  `inFlightAtEnd` exactly ([p11s20] BEFORE/AFTER ON R19-b1).

Costs and risks ([p11s20] VALIDATION RESULTS, RISKS): runs without attempt steps make no extra writes; each sweep
adds 2 ledger reads, and each pre-submit check 1; with open attempts each sweep adds 1 listing, at most 100 status
calls, at most one ledger write per open NOT_ACCEPTED attempt, and at most `statusPolls` polls per late load per
pass. Risks: windows (a) to (c); NOT_ACCEPTED attempts are never closed (bounded by passes and 999 steps per kind);
an unreadable open attempt step of any folder stops every submit of the pass. P11-REPAIR-17 RISKS 2 and 3 (only the
newest late load polled; a superseded set's found load not polled) are closed, because the sweep polls every late
load. The `/8` mislabelling risk that [p11s20] RISKS 2 stated ("no longer any step's load ID") is replaced by the
two cases below (docs review P11-D2-03, [p11rv3]; [p11s22] RISKS 1 and 2). The comment difference that this
paragraph recorded for `/8` is closed: since P11-REPAIR-22 the `supersededUnknown` scaladoc says that the final
sweep polls a superseded set's found load ([loader] lines 1331 to 1335 [DOCS-5: line 1315]), as the sweep does
([loader] lines 1643 to 1650 [DOCS-5: 1617 to 1624]; finding P11-R3-02, [p11rv3]).

`storage-loader/9` (P11-REPAIR-22, findings P11-R3-01 and P11-R3-02; [p11s22] VALIDATION RESULTS, RULE VERSION;
[model] lines 52 to 60):

- **Finding P11-R3-01 (MINOR, storage-engineer; code review round 3).** Under `/8` the scan built its "known" set
  from the open attempt steps only, so a load held only by a RECONCILED attempt step was taken for an unrecorded one
  once no Neptune step held it (the set superseded, or the load FAILED and replaced by a RESUME load). Failure input:
  folder F has attempt #1 NOT_ACCEPTED and attempt #2 RECONCILED with load L; the final sweep of a pass sets no
  `checkedThrough` on #1; the Neptune step stops holding L. In the next pass L lies in #1's window, so #1 is also
  recorded RECONCILED "accepted late" with L ([p11rv3] P11-R3-01).
- **Fix.** `LateWatch.scan` now takes `all`, every attempt step of the run as `attempts()` reads it, RECONCILED ones
  included, and passes `known(all) ++ alsoKnown` to `SubmitReconcile.scan` ([loader] lines 830 to 866; `attempts`,
  lines 801 to 812). Both callers pass it: `lateCheck` ([loader] lines 1108 to 1110 and 1126 to 1128) and
  `lateSweep` ([loader] lines 1600 to 1618). `SubmitReconcile.scan` says where `known` comes from ([submit] lines
  224 to 227). The `neptuneSet` guarantee now names what counts as recorded: "held by a Neptune step at the start
  of the pass, accepted or adopted in the pass, or held by ANY attempt step of the run, RECONCILED ones included"
  ([loader] lines 973 to 977). No schema change; no report field is added; no ledger read or write is added
  ([p11s22] VALIDATION RESULTS; [model] lines 52 to 59).
- **Rule version.** `storage-loader/9`: the same input now gives other ledger statuses, load IDs and report
  attempts, so evidence produced under `/8` (P11-REPAIR-20, P11-WO-06) stays distinguishable ([p11s22] RULE
  VERSION; [model] line 60). The `/8` history note is kept ([model] lines 44 to 52).
- **Finding P11-R3-02 (NIT).** The `supersededUnknown` scaladoc is corrected (above).
- **Tests and evidence (AGENT-RAN).** New `LateKnownLoadSpec`, 2 tests: the final sweep, and the pre-submit check of
  a RESUME. Before the fix: "Failed: Total 2, Failed 2, Errors 0, Passed 0" ([p11b22] line 57), both at
  `assertEquals(claimedTwice(f), Map.empty)` with `load-0001` claimed by `neptune-submit#nodes#001` and `#002`, and
  provenance `rule=storage-loader/8 ... loadsClaimedTwice=1` (lines 8 and 9). After: "Passed: Total 2, Failed 0"
  ([p11a22] line 21), `rule=storage-loader/9 ... loadsClaimedTwice=0` (lines 16 and 17). The rule-version
  assertions of `LateScanSpec`, `NeptuneLateAcceptanceSpec`, `NeptuneLateSweepSpec` and `NeptuneSubmitOutcomeSpec`
  moved from `/8` to `/9` ([p11s22] FILES MODIFIED). Gate on the final bytes ([p11gf22]): storageApi "Passed:
  Total 47, Failed 0" (line 18), storage "Passed: Total 209, Failed 0" (line 147; 207 plus the 2 new tests), the
  grid "cases=26 bad=0" (line 84), R19-b1 "cases=18 casesInResidualWindow=14 residualLoadsInNoReport=13
  violations=0" (line 233), adversarial p11.* and storage.* "Passed: Total 148, Failed 0" (line 263) and
  `GATE_EXIT=0` (line 265). An earlier gate on the same change, before a temporary probe test was run and removed,
  also ended `GATE_EXIT=0` ([p11g22] line 266). A full `sbt check` was not run by storage-engineer ([p11s22] TEST
  RESULTS).
- **Risk 1, fixed in `/9`** ([p11s22] RISKS 1, which corrects [p11s20] RISKS 2): before `/9` the scan ignored
  loads held by RECONCILED attempt steps once no Neptune step held them. Impact: one load claimed by two attempt
  steps, reported and polled again; the older attempt wrongly closed RECONCILED, so its real later registration
  would go unwatched; in the pre-submit check of a RESUME after the load of record FAILED, a non-FAILED (for
  example COMPLETED) late load held only by a RECONCILED step could be adopted instead of the submit. It needed a
  failed or skipped final sweep, a crash or a lost lease, and a superseded set or a replaced FAILED load.
- **Risk 2, open under `/9`** ([p11s22] RISKS 2, a new MINOR finding from a probe, [p11probe22] line 10): the same
  mislabel for a load the run accepted DIRECTLY (the submit returned the ID, so no attempt step held it) once the
  Neptune step stops holding it (the load FAILED and was resubmitted with RESUME, or the set was superseded). In
  the probe, nodes attempt #1 is NOT_ACCEPTED, attempt 2 returns `load-0001`, `load-0001` FAILED, a RESUME gives
  `load-0002`, and the final listing of pass 1 is unavailable; in pass 2 `neptune-submit#nodes#001` becomes
  RECONCILED with `load-0001`, "accepted late: found in the final load listing of the pass: load-0001; polled:
  Neptune FAILED". It needs no lost reply, so it is more likely than the R3-01 case. Impact: a wrong attribution of
  `load-0001`, one extra poll, and attempt #1 closed early, so its real late registration would go unwatched. By
  code reading no wrong adoption is possible (such a load is FAILED, or belongs to a superseded folder that is not
  submitted again). The `/9` fix cannot cover it, because no ledger record holds the ID. Closing it needs a durable
  record of replaced load IDs, for example a new optional `SubmitAttemptRecord` field: a record-schema change with
  a write-ordering choice, which would change the ledger mutation counts that `DynamoLoadSpec` asserts. Not done;
  the orchestrator did not route it ("not a cheap fix; schema change"), and it is an open human gate item: accept
  it as residual, or order the schema change in a new work order ([p11s22] MANUAL ACTION REQUIRED; [p11-status]
  P11-REPAIR-22 row and open human items).
- Windows (a), (b) and (c) of `/8` are unchanged, and a failed final listing still leaves NOT_ACCEPTED attempts
  without `checkedThrough` (bounded) ([p11s22] RISKS 3 and 4).

### 5.4 Cross-run policy: latest run wins

One shared Neptune graph holds the union of every loaded run, and every load replaces the single-cardinality
properties (including `runId`) of the elements it writes ([tables] `ActiveType` doc). Two human decisions apply
([run-status]):

1. "Latest run wins (Recommended)" (from round 8): keep `updateSingleCardinalityProperties` TRUE; refuse to
   load an older run; stale leftover elements need a human repair (recorded as a known risk).
2. "Loader on completion (Recommended)" (from round 11): the loader writes the active-run pointer when a run
   reaches COMPLETED, together with a "newest run that started writing the graph" guard and one graph-wide
   writer lease. "The graph read contract becomes 'latest loaded run'; DynamoDB tables and vectors stay filtered
   by run." This replaces decision 1's "runtime answers filter on `runId`" for graph reads (section 5.5).

How "older" is defined ([s03] finding 3, ASSUMPTIONS 2; [s04] LOW notes): by the load manifest's
`provenance.sourceVersion` (`snapshot-YYYY-MM-DD`), the only run-metadata field that orders runs (run IDs are
content hashes; manifests carry no timestamp). A run of the same snapshot, or an unparsable one, is refused
(fail closed); same-snapshot re-runs are refused permanently, and "a human-authorized override naming the
expected run ID is a possible later addition". The code version is ignored, so newer data built by older code
wins. Round 11 judged this "sound fail-closed order" ([r11] "Judgments").

High-water mark and graph-writer lease ([s04] N1, N2 and ASSUMPTIONS 1 to 4; [tables] graph-writer doc):

- One ArtifactRegistry item, `artifactType` `graph-writer`, `artifactId` `neptune`, written only by the storage
  loader. `highWaterRunId` and `highWaterSourceVersion` name the newest run that has started writing the graph;
  `leaseOwner`, `leaseRunId` and `leaseExpiresAt` (epoch seconds) hold the one graph-wide writer lease;
  `version` drives IfAbsent then IfVersion.
- Before planning, a pre-check refuses any run not newer than the mark with RUN_NOT_NEWER_THAN_GRAPH, with
  nothing written (this replaces repair 03's RUN_NOT_NEWER_THAN_ACTIVE). A same-snapshot run or a malformed
  item is refused.
- `GraphWriter.acquire` re-checks, then moves the mark and takes the lease in one IfAbsent or IfVersion put,
  before staging or any graph write. The lease covers staging through the Neptune phase and is then released;
  the mark stays. DynamoDB and vectors (run-scoped) are written after its release.
- Lease busy, refused or lost: nothing more is written; the run lease is released PARTIAL with the reason. The
  next pass of a superseded run returns REFUSED. A run older than the mark is refused even for its run-scoped
  entries.
- Both leases are renewed before every Neptune submit and every status poll; a lost lease stops polling
  ([s04] N3).

Tests: `LoadGuardSpec` (older refused, same snapshot refused, the reviewer's scenario 2 with active A 11-01, N
11-10 started and M 11-05 refused, race lost to a newer mark, mark under lease at each submit, malformed item
refuses every run, "while another loader holds the graph-writer lease, nothing reaches the graph", "a
graph-writer lease lost in the Neptune phase stops every later write"), killing mutations M1 to M7 ([s04]; [r12]
"Routed items").

Activation of the active-run pointer ([s04] "Loader on completion"; [tables] `ActiveType` doc; [r12] "Routed
items"):

- The pointer is the ArtifactRegistry item `active` / `spark-run`. The loader writes it only after the load
  report and the `spark-run-load/<run>` record are stored and the run step is released COMPLETED.
- The first pointer is written with IfAbsent (version 1), every later one with IfVersion. Fields written:
  `runId`, `sourceVersion`, `contentHash`, `reportRef`, `activatedAt`, `ruleVersion` ([s04]). Round 12 notes that
  the `Tables.scala` doc lists fewer attributes than `ActiveRun.scala` writes ([r12] finding 7, wording).
- A lost race re-reads the pointer, re-checks the order and retries, at most 5 rounds, then NOT_ACTIVATED; the
  next load retries. The pointer never moves to an older run, a same-snapshot run, or past a malformed pointer.
- The outcome is in `LoadReport.activation`: ACTIVATED, ALREADY_ACTIVE, or NOT_ACTIVATED with a detail. The
  stored report is written before activation and holds None; the outcome is only in the returned report ([s04];
  [r12] finding 7).
- A PARTIAL run is never activated. A registered ALREADY_LOADED run is activated if the pointer lags; nothing is
  written if the pointer already names it. A COMPLETED run whose registration check fails is UNREGISTERED and is
  never activated (section 9.1).
- Activation checks only the pointer's order, not whether the run is still the high-water run, so a completed
  run A can become active while a newer run B is mid-load ([s04] ASSUMPTIONS 5). Round 12 accepted this ("tables
  and vectors never ahead of the graph; pointer never backwards"), "bounded in kind but not time" ([r12]
  "Regressions", finding 6).

Tests: `ActivationSpec` (8 tests), killing mutations M12 to M16 and M19 ([s04]).

Accepted consequences of "Loader on completion", as stated to the human ([run-status]; [s04] RISKS): no human
review before a run is served; the graph cannot be returned to an older run; during a load the graph can show the
new run while tables and vectors still answer for the active run.

Known risks that remain ([r8] finding 3; [s03] and [s04] RISKS; [r12] finding 2):

- Optional properties can never be cleared by a reload.
- Elements dropped by a newer run remain in the graph with their old `runId`. Removing them is destructive
  repair and human only ([05a] "Cleanup").
- A crash holding a lease blocks the run (run lease) or every graph writer (graph-writer lease) until expiry,
  default 900 s.
- The lease is not a fencing token for Neptune. The lease is released while SUBMITTED jobs still run (normal
  with `statusPolls = 1`), so order then depends on Neptune running queued loads first in, first out, which is
  unverified; and a loader paused for at least `leaseSeconds` between its hold and the submit can queue an older
  set after a newer one. The code comment "A load never reverts newer values..." overclaims. This is a condition
  before Part B (round 12 finding 2; section 13).

### 5.5 Runtime read contract

As restated in repair 04 ([s04] README fields "Runtime read contract"; [tables] `ActiveType` doc):

- **Graph (Neptune):** serves the latest LOADED run. Graph reads do **not** filter on the pointer's `runId`; they
  read the graph as it is. An element that a newer run no longer has stays with its old `runId` until a human
  graph repair.
- **DynamoDB loader tables** (sort key `runKey` starts with the run ID) and **vectors** (metadata `runId`, key
  `<runId>/<summaryId>`): run-scoped, and filtered by the active pointer's `runId`.
- **Consistency:** every key-value read is strongly consistent by contract (`ConsistentRead`), and TTL readers
  filter expired items ([s03] finding 4; `KeyValueStore.scala` doc). Part B adapters must set `ConsistentRead =
  true` ([r11] "Judgments").
- **rag:** the saved repair 04 report carries a notice of this contract for rag-engineer in Phase 9 ([s04]
  orchestrator checks; [s04] BLOCKED-ON OWNER, "rag-engineer (informational)"). Round 12
  adds that rag must fail closed when a graph element has no run-scoped evidence under the active `runId` ([r12]
  finding 6).
- **Phase 7 had no active run (history).** In Phase 7 no embedder existed, so S3_VECTORS was DEFERRED, no real
  run reached COMPLETED, and the pointer was never written ([r12] finding 6; [r11] N1). The sample tests that
  completed a run used a SHA-256 stand-in embedder, which is not a real embedding ([05a] ASSUMPTIONS 6).
- **Phase 8: a run can reach COMPLETED once an embedder is supplied.** The rule in the code is unchanged.
  `LoadInputs.embedder` is still an `Option[Embedder]`, default `None`. With `None`, the S3_VECTORS entry is
  DEFERRED with the detail "no embedder given: an S3_VECTORS load needs LoadInputs.embedder", so the run stays
  PARTIAL ([loader] lines 37 to 41 and 409 to 416 [was 406 to 413]). Repair 03 changed this wording. Before it, the detail read "no
  embedder: embeddings are produced in Phase 8" ([p8rp03] FILES MODIFIED). With an embedder whose `modelId` and
  `dimension` match the configuration, the vector entry can be LOADED. The run is then COMPLETED when every other
  selected entry is LOADED, ALREADY_LOADED or NOT_SELECTED ([loader] lines 417 to 460 [was 414 to 456] and the
  `complete` rule after
  the vector phase). The Phase 8 tests show
  this with stand-in embedders. On the real sample, `Phase8IngestionSpec` asserts `RunStatus.COMPLETED` and then
  ALREADY_LOADED on reload. On the synthetic run, pass 2 is COMPLETED ([p8spec] lines 162, 191, 265). A vector
  entry is also DEFERRED (run PARTIAL) when batches are left over for the next pass by `maxVectorsPerLoad`
  (section 7.5; [model] lines 177 to 180). What is still missing is a production embedder and the composition that
  supplies one. rag-engineer implements the ports in P8-WO-02 without the Bedrock SDK, and "the production job
  that wires both comes in a later phase, tests wire them now" ([p8-status], fourth decision; [p8-assign]
  P8-WO-02). test-engineer's P8-WO-03 tests wire rag's renderer and embedder into this loader over the fakes and
  reach COMPLETED ([p8t03]; [`embeddings.md`](embeddings.md) section 14). No run has been loaded into a real
  store, so no real active pointer exists. The loader still accepts `renderer = None`, which embeds Spark's
  metric-stating text, so the later composition root must always pass rag's renderer (P8-WO-03 observation G3i,
  [`embeddings.md`](embeddings.md) section 14.3).

### 5.6 AFFILIATED_WITH

Part A withheld AFFILIATED_WITH (and `affiliation-edges`) when the run had no `works` JSON-lines entry ([05a]
ASSUMPTIONS 3). Human decision "Spark checks it (Recommended)": spark-engineer adds `externalIds(source) ==
sourceAuthorId` for the named Work position to the job-12 invariants; the loader refuses any run with invariant
failures; no `works` export ([run-status]). Spark did this in P7-WO-02b: 27 MENTION_MAPPING edges checked, 0
violations ([02b] VALIDATION RESULTS).

As repaired ([s03] "Spark checks it" and "Round 10 finding 1"):

- The WITHHELD-for-no-works path is removed. The `:START_ID` / AUTHORED re-check, which needs no works file, is
  kept. AFFILIATED_WITH loads when the run has no invariant failures.
- Invariant presence: before AFFILIATED_WITH and `affiliation-edges` load, `invariantsChecked` must contain a
  passed "loader-edges" invariant that includes "Work position carries externalIds(source) == sourceAuthorId".
  Otherwise both are WITHHELD with WORK_POSITION_CHECK_MISSING. The phrase is one constant,
  `NeptuneLoad.SparkWorkPositionInvariantPhrase`, commented as mirroring Spark's
  `LoaderEdgesJob.MentionMappingInvariant`. This answers round 10 finding 1: a run from older Spark code also has
  `invariantFailures []` but never ran the check ([r10] finding 1).
- If Spark rewords its invariant, the mirrored constant must change; otherwise AFFILIATED_WITH is withheld (fails
  closed) ([s03] RISKS). A shared core constant is an optional later domain-engineer item ([s03] BLOCKED-ON OWNER).

On the real P7-WO-02b sample, AFFILIATED_WITH loads 50 records and `affiliation-edges` writes 50 items ([sample]
lines 37 to 51). A manifest rebuilt with exactly the repair-02 invariant text withholds AFFILIATED_WITH only
([s03] "Round 10 finding 1").

### 5.7 Runtime graph queries

Course Phase 7 asks for parameterized openCypher queries and read-only graph credentials ([prompt]).

- **Parameterized, read-only queries (done in Part A, in the port).** `ParameterizedQuery.of` in [graph] refuses
  any write or procedure clause (`CREATE`, `MERGE`, `DELETE`, `DETACH`, `SET`, `REMOVE`, `DROP`, `LOAD`, `CALL`,
  `FOREACH`; whole words, any case); any string literal (`'` or `"` anywhere in the text), "so every value
  reaches the query as a parameter and never by string concatenation"; a parameter referenced but not supplied,
  or supplied but not referenced; `maxRows` outside 1 to 10,000; and text longer than `16 * 1024` characters.
  The runtime port `GraphQuery.run` accepts only a `ParameterizedQuery`. The clause check is a text match, and
  [graph] calls it "the first fence, not the only one". Tests: three `ParameterizedQuery` tests in
  `StorageApiSpec` (lines 18 to 69), which ran in the repair 04 gate ([s04] storageApi 17/17).
- **Read-only graph credentials (not done; Part B and Terraform).** [graph] states: "The runtime adapter also
  connects with read-only graph credentials; this check is the first fence, not the only one." No adapter exists
  yet ([wo05] Part B item 5), and the read-only runtime graph role is routed to `infra-engineer` ([05a]
  BLOCKED-ON OWNER). See section 13.

## 6. DynamoDB tables

### 6.1 Control tables

From [05a] "Keys", with the repair 03 and repair 04 changes ([s03] README fields "Keys"; [s04] README fields
"Keys"; [tables]):

| Table | Partition key | Sort key | TTL | Write condition |
|---|---|---|---|---|
| RunLedger | `runId` | `step` | none | IfAbsent, then IfVersion(version+1); run step COMPLETED is terminal; Neptune steps SUBMITTED, then LOADED or FAILED (not terminal); run step lease `leaseOwner`, `leaseExpiresAt` (epoch seconds); `content` step (repair 05): status PINNED, created once with IfAbsent right after the run lease and before any data write, never changed; holds the run's text-content hash and its entry lines (section 9.1) ([s05] DESIGN; [tables] RunLedger write rule). A DynamoDB or vector entry step COMPLETED with another hash is FAILED and not written ([s05] DESIGN) |
| EntityLinkCache | `sourceRef` | `policyVersion` | `expiresAt` | IfAbsentOrEqual(contentHash) |
| QuerySession | `sessionId` | `queryId` | `expiresAt` | IfAbsent |
| EvidenceBundle | `bundleId` | none | none | IfAbsentOrEqual |
| ArtifactRegistry | `artifactType` | `artifactId` | none | artifact records IfAbsentOrEqual(contentHash); the active pointer and the graph-writer item IfAbsent when first written, then IfVersion(version) |

ArtifactRegistry items and access patterns ([tables] lines 158 to 173, the `ArtifactRegistry` table schema [was
lines 143 to 151]; [s03]; [s04]):

| Item | Written by | Read by |
|---|---|---|
| `spark-run-load` / `<run>` (adds `sourceVersion`) | storage loader, before the run step is COMPLETED | `Query(artifactType)` or `GetItem` |
| `active` / `spark-run` (pointer) | storage loader on COMPLETED (section 5.4) | runtime services, `GetItem(active, spark-run)`; the loader |
| `graph-writer` / `neptune` (high-water mark and graph-writer lease) | storage loader only | storage loader only, `GetItem(graph-writer, neptune)` |

ResearcherMetricCache is not defined: `researcher-metrics` answers with one GetItem ([05a] "Keys").
QuerySession ordering needs a time-sortable `queryId` ([r8] finding 12).

Run lease (closes round 8 finding 4; [s03] finding 4): the run step lease is acquired with IfAbsent, or taken
over with IfVersion when it is free, expired or the caller's own. Held by another loader or a lost race is
LOAD_IN_PROGRESS_ELSEWHERE before any write. It is renewed with IfVersion before each write phase; a failed
renewal is LEASE_LOST and stops later writes; release frees it. Default 900 s; `loaderId` comes from the
composition root ([s03] ASSUMPTIONS 8). Tests: `LoadGuardSpec` (held and expired lease, IfAbsent race, lease lost
mid-load) and `PortContractSpec` lease and consistency tests ([s03]).

Every RunLedger, graph-writer and pointer call goes through `ConditionalPut` (retries with read-back, section
9.3) ([s04] N5).

### 6.2 Spark loader tables

From [05a] "Keys": sort key `runKey` (`<run>`, `<run>#<window>` or `<run>#<workId>`), no TTL. Partition
keys:

| Partition key | Tables |
|---|---|
| `researcherId` | researcher-metrics, researcher-resolution, researcher-uncertainty, component-membership, community-membership, bridges, coreness |
| `pathId` | path-evidence |
| `edgeId` | edge-support; affiliation-edges (= AFFILIATED_WITH `:ID`); work-topic-links (= `StableIds.hasTopicEdgeId` = HAS_TOPIC `:ID`) |

Access pattern: one GetItem or one Query with `begins_with run#`; window labels equal core
`TimeWindow.label` ([r8] gate table). Reads are filtered by the active run (section 5.5). There is no
community-to-members lookup; it is not a stated pattern ([r8] finding 12).

Writes: BatchGet first, then write only absent items; an identical item is unchanged; a different
existing item is rejected and never overwritten ([05a] "Keys", "Idempotency" (4)). This rule covers keys that
already exist only; it did **not** protect a DynamoDB entry whose content changed under the same run ID. Before
repair 05, an entry step COMPLETED with another hash fell through to the table writer, which wrote every absent
key; `RunLedger.record` refused the new hash only after that write, and the entry was still reported LOADED, so a
same-run re-run that added lines wrote the new items and the run could never reach COMPLETED without human repair
([r13] finding 1, which found the earlier "DynamoDB entries are protected (proven)" claim overstated). Since repair
05 such a pass is refused for the whole run before any write (RUN_CONTENT_CHANGED, section 9.1), and as defence in
depth a DynamoDB entry step COMPLETED with another hash is FAILED and not written ([s05] DESIGN; module test with
mutation M9). "Never overwritten" for existing keys also rests on the run lease, because BatchWriteItem carries no
condition ([r13] finding 7, LOW). Since test-engineer's step 2, `P7LoaderContentionSpec` pins this as documented
behaviour: a foreign write between an entry's BatchGetItem and its BatchWriteItem is overwritten silently, the entry
is LOADED and the run COMPLETED; the test is killed by mutation B2a, which emulates a conditional write ([s06b]
P7LoaderContentionSpec, RISKS "DOCUMENTED LIMIT"). A conditional-write fix is therefore a condition before Part B
that must be routed together with test-engineer (section 13.1; [wo05]). [limits] notes that
BatchWriteItem has no condition expression, so conditional idempotent writes need PutItem or
TransactWriteItems. Neptune `:ID` equals the DynamoDB key for HAS_TOPIC and AFFILIATED_WITH ([05a] M17;
[r8]).

Sample result as repaired: all 11 DYNAMODB JSON_LINES entries LOADED, each with items written equal to its
`recordCount` and 0 rejected, and the table holding exactly `recordCount` items ([sample] lines 57 to 68). From
the manifest, those 11 record counts sum to 1,996 items (**derived**; replayed in section 15): the 10 Part A tables
with 1,946 items ([05a] VALIDATION RESULTS) plus `affiliation-edges` 50. Each of the 360 COAUTHORED_WITH edges has
exactly `jointPublicationCount` edge-support items, and the 120 HAS_TOPIC `:ID`s equal the work-topic-links keys
([05a]).

**Record versions per loader table (Phase 11, P11-REPAIR-11).**

- **Before.** The loader tables pinned `researcher-resolution-v1` and `researcher-uncertainty-v1` as literals. The
  DynamoDB table check required the load entry's `schemaVersion` to equal that literal. So a run of the current
  Spark, which writes v2 since P11-REPAIR-10, was refused with ENTRY_SCHEMA_MISMATCH ([p11s11]). The fail-before
  run shows "ENTRY_SCHEMA_MISMATCH at entries[33].schemaVersion: researcher-resolution holds
  researcher-resolution-v1, the entry says researcher-resolution-v2" ([p11b11] line 14).
- **Now** ([tables] lines 27 to 53 and 298 to 385):
  - `TableSchema.recordContract: Option[SchemaVersion]` holds the core contract object and replaces the version
    string.
  - All 11 loader tables name `SchemaVersions.<contract>`, and no version literal is left.
  - `readableRecordVersions` lists the contract's readable set, and `readsRecordVersion(v)` is an exact match
    against it.
  - `recordSchemaVersion` now means the version that a writer emits now (`recordContract.current`). It is not the
    version of every stored item.
- **The DynamoDB entry check** ([loader] lines 261 to 272) uses `readsRecordVersion`. For example,
  `researcher-resolution` and `researcher-uncertainty` take both v1 (stored runs) and v2.
  - An entry carrying another contract's version is refused before any write. The refusal is
    ENTRY_SCHEMA_MISMATCH, with the detail "<table> holds <v1> or <v2>, the entry says <v>".
  - A version that core cannot read at all (for example v3) is refused earlier, with MANIFEST_INVALID /
    UNSUPPORTED_SCHEMA_VERSION.
  - For every loader table, `readsRecordVersion` accepts exactly the core contract's readable set. It refuses
    other versions, case variants, padded, empty and null values ([p11s11] VALIDATION RESULTS).
- **The S3_VECTORS entry check** ([loader] lines 419 to 429) uses `SchemaVersions.SemanticSummary.supports`. That
  contract has one readable version, so the behaviour is unchanged.
- **Items are unchanged.** Each line is stored verbatim as `record`. A v2 item therefore holds every v2 field,
  including `rejectedPairDecisionIds` and the three flagged-merge fields of `researcher-uncertainty-v2`. The
  item's `schemaVersion` attribute is the entry's version, which the per-line check (section 8) makes equal to the
  line's own. The keys are unchanged ([p11s11] ITEMS AND RUNTIME VISIBILITY; `LoaderItems.scala` lines 45 to 49).
- **On the read side**, rag decodes `record` with `Contracts.read`, which reads v1 and v2, and never compares the
  `schemaVersion` attribute ([p11s11]). What rag does with the v2 fields is in
  [`runtime-agents.md`](runtime-agents.md), section 0.
- **Neptune.** The `Researcher` node is unchanged: it has no flag property ([p11s11]).
- **CanonicalLink.** No loader table uses `CanonicalLink`. Its only entry, S3 `resolution-non-linked-links`, is
  NOT_SELECTED ([p11s11] CHANGES).

**Tests and evidence** ([p11s11] TEST RESULTS).

- New tests: `RecordVersionSpec` (storage, 4 tests) and `LoaderVersionsSpec` (storageApi, 3 tests).
- Before the fix:
  - `RecordVersionSpec`: "Failed: Total 4, Failed 2, Errors 0, Passed 2" ([p11b11] line 41);
  - `LoaderVersionsSpec`: "12 errors found", a compile failure on the missing API (line 162).
- After the fix: 3/3 and 4/4 ([p11a11] lines 25 and 34).
- Gate:

  | Suite | Result | [p11g11] line |
  |---|---|---|
  | storageApi | 47/0 | 18 |
  | storage | 187/0 | 92 |
  | rag | 279/0 | 277 |
  | services | 136/0 | 341 |
  | adversarial subset | "Failed: Total 120, Failed 1" (P11-15c, test-engineer's observation test) | 445 |
  | gate exit | `GATE_EXIT=1` | 450 |

- The v2 test run is the real p7-wo-02b sample rewritten through core `Contracts.write`, so its v2 records are
  synthetic, not Spark output ([p11s11] ASSUMPTIONS 1). It COMPLETES with 205 and 207 lines LOADED and 0
  rejected.
- Not run: a real Spark v2 run through the loader, a bounded load test, and a full `sbt check` ([p11s11]
  BLOCKED-ON EVIDENCE).

Config: physical table names come from the config-v1 `dynamoDb` section through
`TableNames.of(dynamoDb.physicalByLogicalId)`; a missing `dynamoDb` section is a CONFIGURATION refusal; a
storage-api test checks that `DynamoDbConfig.LogicalTableIds` equals the `Tables.all` IDs; no literal table names
in main sources ([s03] config switch-over and VALIDATION RESULTS; [01e]).

### 6.3 TTL

TTL is used only where data is disposable: QuerySession and EntityLinkCache ([05a] "Keys"; [r8] "Other
checks"), and since Phase 10 also the two query runtime tables QueryJob and IdempotencyKey (section 6.4). Caveat ([limits] addendum 3): the TTL attribute must be a Number in Unix epoch seconds; expired
items are deleted "typically within a few days after their expiration", so readers must filter expired
items (the port contract requires it, [s03] finding 4), and an expired item can still be updated before
deletion (use a condition expression). Enabling or disabling TTL is allowed once per table per hour and can take
up to one hour.

### 6.4 Query runtime tables (Phase 10, P10-WO-02)

`storage-engineer` added two table schemas to storage-api for the asynchronous query path (human decision D3,
[p10-status]; [p10s02]; [p10jobs]; [p10idem]; [tables] "query runtime tables"). The full `sbt check` after this
change ended `SBT_CHECK_EXIT=0` with 3,695 tests, 0 failed, 1 skipped; storageApi 43, of which 18 are the new
`QueryRuntimeTablesSpec` ([p10v02]; [p10s02] TEST RESULTS).

| Table | Partition key | Sort key | TTL | Write condition |
|---|---|---|---|---|
| QueryJob (`query-job-v1`) | `jobId` | none | `expiresAt`, 60 s to 30 days, fixed at creation | created QUEUED at version 1 with IfAbsent; every move IfVersion(version) writing version + 1 under `JobState.Allowed`; a refused IfVersion is re-read and decided again, never retried blind |
| IdempotencyKey (`idempotency-key-v1`) | `scopedKey` = `<routeId>#<principal>#<clientKey>` | none | `expiresAt`, 60 s to 7 days | IfAbsent only; never rewritten or replaced, even after expiry |

- **Not in `Tables.all`.** Both tables are in `Tables.queryRuntime` and `Tables.defined` (`all ++ queryRuntime`).
  `Tables.all` still equals core's sixteen `DynamoDbConfig.LogicalTableIds`, so the config cross-check above is
  unchanged. `TableNames.of` accepts any logical ID in `Tables.defined`. config-v1 has no physical names for the two
  tables yet: that is a follow-up for domain-engineer, then storage-engineer, then infra-engineer for the
  Terraform, before live DynamoDB. It was not routed in Phase 10 ([p10s02] BLOCKED-ON OWNER; [p10-status]
  routing decision).
- **Readers.** A reader treats an item with `expiresAt <= now` as absent (the read filter; `liveAt` is
  `now.getEpochSecond < expiresAt`, [p10idem] line 44). `decide` does not: for IdempotencyKey it reports such an
  item, while it is still stored, as `ExpiredNotPurged` ([p10idem] line 271), not as `Absent`, and the services
  answer that with 409 `IDEMPOTENCY_KEY_EXPIRED` ([p10qs] `withKey`; `HttpTypes.scala` line 31, `ErrorCode(409,
  false)`). `IdempotencyRecord.decide` returns one
  of four decisions, `Absent`, `Replay` (same digest), `Conflict` (other digest) or `ExpiredNotPurged` (expired
  item still stored) (`IdempotencyDecision`, [p10idem] lines 50 to 73), or `Left(StorageError.Invalid)` for a
  malformed scope, digest or stored item, or a stored item of another scope ([p10idem] lines 245 to 274).
  `Invalid` is not a decision. The services answer it with 500 `INTERNAL_ERROR` on the key lookup, and on the
  re-read after an ambiguous key write handle it like a failed re-read (code reading of [p10qs] `withKey` and
  `decideCreation`; details in [`rest-api.md`](rest-api.md) section 7).
- **No adapter.** No loader or adapter in `modules/storage` uses these tables ([p10s02] FILES MODIFIED). The
  Phase 10 services use them through a services-local in-memory `KeyValueStore` (human decision D4). The REST
  behaviour, including the HTTP status of each idempotency decision, is in [`rest-api.md`](rest-api.md) sections 7
  and 8.
- **TTL emulation in the services-local store (P10-repair-01).** Since service-engineer's repair 01, that
  in-memory store emulates DynamoDB's eventual TTL deletion. A sweep removes every item whose TTL attribute
  (epoch seconds) is `<= now`, in each table that has one: QueryJob, IdempotencyKey, QuerySession and
  EntityLinkCache. It runs on a write at most once every 60 s, and always before a write is refused for capacity.
  An expired item that has not been swept is still returned, so the reader rule above still applies. The store
  also has a cap of 500,000 items or 512 MiB over all tables. A write beyond it is refused with
  `LimitExceeded("MemoryStoreCapacity")`, which the services answer with 503 `CAPACITY_EXCEEDED`. Items in tables
  without a TTL are never evicted ([p10memkv]; [p10rr01] finding 6; `CapacitySpec`, 6 tests; the gate run
  [p10vr01] ends `SBT_CHECK_EXIT=0` with 3,775 tests; details and limits in [`rest-api.md`](rest-api.md) section
  13). This is services code, not a storage adapter. The storage-api contract of the two tables is unchanged
  ([p10rr01] FILES MODIFIED names nothing outside `modules/services/**`).
- **Store changes in P10-repair-02 (services code; review round 2 finding 2).** service-engineer changed the same
  services-local store again ([p10rr02] finding 2 row; [p10memkv]; [p10comp]). Checked in the code on
  2026-11-15:
  - *Local retention.* `EvidenceBundle` (no TTL in the storage-api contract) and `QuerySession` items are also
    removed by the sweep one job TTL (24 h) after they were written, or at their TTL if that is earlier. Every
    route that reaches them answers 404 once their job has expired, so nothing reachable is removed. Before this
    change a long-running process could fill the store with bundles. A durable store keeps the contract TTLs
    ([p10rr02] Assumption 2).
  - *Sweep cost and triggers.* Items with an expiry sit in an expiry-ordered index, so a sweep visits only expired
    items, and a capacity refusal with nothing expired does not sweep. A sweep runs at most once per 60 s of store
    time, started by a write or by a `/readyz` readiness check (new), and at once before a capacity refusal when
    some item has expired.
  - *Cap.* At most 500,000 items, and accounted bytes (item bytes plus 256 per item, an estimate) of at most
    `min(512 MiB, max heap / 8)`; before, a fixed 512 MiB. Readiness reports `store-capacity` false above 90 %
    fill, and `/metrics` has `scholarchain_store_fill_percent`, `scholarchain_store_bytes` and
    `scholarchain_store_capacity_bytes`.
  - *Expired idempotency keys.* The human decided "Accept the sweep (Recommended)": 409 `IDEMPOTENCY_KEY_EXPIRED`
    "applies only until the item is purged, then the key is free"; this "resolves the earlier open item
    (storage-engineer Assumption 3) for the in-memory store" ([p10-status], "Human decisions, review round 2").
    The item is deleted by the sweep, never rewritten, so the table rule above ("IfAbsent only; never rewritten
    or replaced") still holds; after the purge a new item can be created under the same key. With steady writes
    or probes the 409 lasts about 60 s; DynamoDB deletes expired items later (section 6.3).

  The gate run after this change, [p10vr02], ends `SBT_CHECK_EXIT=0` with 3,795 tests, 0 failed, 1 skipped
  (services 100; `HardeningSpec` "finding 2: ..." tests). The storage-api contract and `modules/storage` are
  unchanged: [p10rr02] FILES MODIFIED names nothing outside `modules/services/**`, and the storage-api files
  under `modules/storage-api/src` are not newer than that gate log (`rest-api.md` check K). Details in
  [`rest-api.md`](rest-api.md) sections 7, 9, 12 and 13.
- **Store changes in P10-repair-03 (services code; review round 3 R3-6 and R3-8).** service-engineer changed the
  services-local store and its composition again ([p10rr03] R3-6 and R3-8 rows; [p10memkv]; [p10comp]). Checked in
  the code on 2026-11-15:
  - *Sweep cap and backlog.* One sweep removes at most 10,000 expired index entries (`DefaultMaxSweepRemovals`),
    so one write or readiness check holds the store's lock for a bounded time. When expired entries remain, the
    store marks a backlog, and the next write or readiness check sweeps again at once instead of waiting for the
    60 s interval, until the backlog is gone. Stated risk: with a backlog and a full store, a write can still be
    refused while expired items remain beyond the cap ([p10rr03] RISKS).
  - *Retention validated.* The composition refuses a local retention shorter than the job TTL, so a bundle or
    audit record cannot be removed while its job still answers, and a settings check refuses a job TTL that is not
    longer than the asynchronous deadline plus 60 s (more than 120 s with the local 60 s deadline).
  - *Expired keys.* Unchanged: the item is deleted by a sweep, never rewritten, so the IdempotencyKey rule
    ("IfAbsent only; never rewritten or replaced") still holds.

  The gate run after this change, [p10vr03], ends `SBT_CHECK_EXIT=0` with 3,808 tests, 0 failed, 1 skipped
  (services 113, of which 13 in the new `ReviewRound3Spec`). The storage-api contract and `modules/storage` are
  unchanged: [p10rr03] FILES MODIFIED names nothing outside `modules/services/**`, and no file under
  `modules/storage-api/src` is newer than that gate log (`rest-api.md` check K). The unmeasured byte cap and the
  24 h in-memory audit retention remain for the human at the gate (review round 3 R3-7). Details in
  [`rest-api.md`](rest-api.md) sections 9, 13 and 18.
- **Store comment in P10-repair-04 (services code; comment only).** Repair 04 changed no store behaviour. Its one
  store change is the [p10memkv] class comment on local retention, which now states each route's read order:
  `/v1/queries/{queryId}/evidence` and `/v1/explain/{queryId}` read the job first (404 `QUERY_NOT_FOUND`), and
  `/v1/evidence/{evidenceId}` reads the caller's evidence index, then the bundle, then the bundle's job (404
  `EVIDENCE_NOT_FOUND` when the bundle is gone or its job is absent) ([p10rr04] "Orchestrator addition" row). The
  previous comment said that every such route "reads the job first", which did not hold for the evidence route.
  The retention rule itself is unchanged: bundles and audit records are kept at least one job TTL, so the answer
  after a job expires is 404 on every route. The gate run after this change, [p10vr04], ends `SBT_CHECK_EXIT=0`
  with 3,813 tests, 0 failed, 1 skipped (services 118). The storage-api contract and `modules/storage` are
  unchanged: [p10rr04] FILES MODIFIED names nothing outside `modules/services/**`, and no file under
  `modules/storage-api/src` is newer than that gate log (`rest-api.md` check K). Details in
  [`rest-api.md`](rest-api.md) sections 9 and 19 (item 21).
- **Not run.** No bounded load test was run, because there is no adapter and no approved environment ([p10s02]
  BLOCKED-ON EVIDENCE).

## 7. S3 Vectors indexes

### 7.1 The five indexes

Defined by `VectorIndexes.definitions(dimension, metric)` ([05a] "Indexes"; metric from config since [s03]):

| Index | Summary kind | Vectors on the sample (Part A test, stand-in embedder) |
|---|---|---|
| researcher-profile-v1 | RESEARCHER_PROFILE | 207 |
| collaboration-community-v1 | COMMUNITY | 66 |
| paper-abstract-v1 | PAPER_OR_TOPIC with a work subject | 86 |
| collaboration-path-v1 | COLLABORATION_PATH | 9 |
| topic-institution-summary-v1 | PAPER_OR_TOPIC with a topic subject | 0 (none in the sample; core has no institution summary kind) |

The per-index counts are the report's "368 (207 / 66 / 86 / 9 / 0 across the five indexes)", given in
the order the report lists the indexes; 368 semantic-context objects were written alongside ([05a]
VALIDATION RESULTS). The repaired loader still writes 368 vectors with 0 rejected on the sample ([sample] lines
69 to 70). In Phase 7 there was no embedder: without one vectors are DEFERRED, and the tests used a SHA-256 stand-in
that is not a real embedding ([05a] ASSUMPTIONS 6). Phase 8 keeps the same per-index counts on the real sample at
1,024 dimensions with a stand-in embedder and the stand-in renderer: researcher-profile-v1 207,
collaboration-community-v1 66, paper-abstract-v1 86, collaboration-path-v1 9, topic-institution-summary-v1 0
([p8ev] "(a) index counts"; [p8spec] lines 168 to 175). A run with an embedder can now complete (section 5.5).

Vector key `<run>/<summaryId>`. Dimension is a parameter (1 to 4096; tests use 8) ([05a] "Indexes"). Phase 8's
`Phase8IngestionSpec` uses 1,024, the Titan Text Embeddings V2 size ([p8spec] line 34). S3 Vectors
supports cosine or euclidean, set at creation and immutable; config-v1 accepts `cosine` only ([limits] addendum 4;
[01e]). The loader reads the metric from config: `DistanceMetric.fromConfig` maps only "cosine", it replaces the
hard-coded COSINE, and a missing `s3Vectors.dimension` or `s3Vectors.distanceMetric` is a CONFIGURATION refusal
([s03] config switch-over, ASSUMPTIONS 7).

Embedding happens in the write phase, after the lease is held, and never for a vector step that is already
COMPLETED (round 11 N4, [s04] N4). A vector step COMPLETED with another hash is FAILED and not written (repair 05,
defence in depth; [r13] finding 1 said vectors were "likely the same" as DynamoDB; [s05] DESIGN, mutation M10).
Phase 8 keeps both rules and extends them to batches. An embedding batch already COMPLETED is never embedded
again, and neither is a text whose embedding is stored. A lease lost before a batch means no embedding ([p8s01]
ASSUMPTIONS 1; [loader] comment "Round 11 N4" before `VectorLoad.prepare`). Round 11 N4 was carried into Phase 8
as an open LOW item ([p8-status] baseline). The storage engineer judged it already closed by repair 04 and added
batch-level tests ([p8s01] ASSUMPTIONS 1). P8-WO-05 round 1 approved the Phase 8 code and build. It does not name
N4, but it verified that the batch step is written STARTED before any embedding and that a resume skips
COMPLETED batches ([p8r1] "What I verified" item 1).

### 7.2 Metadata fields

Phase 7 (history): from [05a] "Metadata", with the repair 03 addition ([s03] finding 11 and README fields
"Metadata"). Filterable keys were `documentType`, `runId`, `windowStart`, `windowEnd`, `researcherId` /
`researcherIds`, `communityId`, `componentId`, `workId`, `year`, `source`, `venueId`, `topicId`, `institutionId`,
`pathId` and `pathStatus`. Repair 03 added `embeddingModel` on every index, at most 128 bytes, taken from
`models.embeddingModel`. The four non-filterable keys were `summaryId`, `textRef`, `textHash` and `schemaVersion`.

Phase 8 (P8-WO-01) adds four filterable keys to every index: `sourceDataset`, `sourceVersion`, `templateId` and
`templateVersion`. The non-filterable keys are unchanged ([p8s01] "Metadata schema (every index)"; [vi] lines 103 to
121). Common keys on every index, as in the code:

| Key | Type, bound (UTF-8 bytes) | Filterable | Source of the value |
|---|---|---|---|
| `documentType` | string, 40 | yes | the index |
| `runId` | string, 40 | yes | the run |
| `embeddingModel` | string, 128 | yes | `models.embeddingModel`, which must equal `Embedder.modelId` |
| `sourceDataset` (Phase 8) | string, 32 | yes | summary `provenance.sourceDataset` |
| `sourceVersion` (Phase 8) | string, 128 | yes | summary `provenance.sourceVersion` (the dataset snapshot) |
| `templateId` (Phase 8) | string, 64 | yes | the embedded document (`EmbeddingDocument.templateId`) |
| `templateVersion` (Phase 8) | number | yes | the embedded document (`EmbeddingDocument.templateVersion`) |
| `summaryId` | string, 48 | no | the summary |
| `textRef` | string, 256 | no | `s3://<rag bucket>/semantic-context/<index>/<run>/<summaryId>.json` |
| `textHash` | string, 71 | no | sha256 of the embedded text |
| `schemaVersion` | string, 40 | no | format of the object at `textRef`: `semantic-context-v1` with a renderer, `semantic-summary-v1` without |

Keys per index, added to the common keys, all filterable ([p8s01]; [vi] `definitions`):

| Index | Extra keys |
|---|---|
| researcher-profile-v1 | `windowStart`, `windowEnd` (number); `researcherId` (128), `communityId` (48), `componentId` (48) |
| collaboration-community-v1 | `windowStart`, `windowEnd`; `communityId` (48), `researcherId` (128) |
| paper-abstract-v1 | `workId` (256), `year` (number), `source` (32), `venueId` (128) |
| collaboration-path-v1 | `windowStart`, `windowEnd`; `pathId` (48), `pathStatus` (32), `researcherIds` (string list, at most 2 items of 128) |
| topic-institution-summary-v1 | `topicId` (128), `institutionId` (128), `source` (32) |

Every string is at most 256 bytes and within its key bound, and undeclared keys are refused. Long text never goes
into metadata, and `checkMetadata` is unchanged ([p8s01]; [vi] `MaxMetadataString`). The storage engineer computed
the bounds below and all five definitions pass `specViolations`. The values are filterable bound / total bound, in
bytes: researcher-profile 816/1,268; collaboration-community 757/1,209; paper-abstract 969/1,421; collaboration-path
923/1,375; topic-institution 836/1,288. The limits are 2,048 filterable and 40,960 total. Each index has at most 16
keys (limit 50) and 4 non-filterable keys (limit 10, unchanged) ([p8s01] VALIDATION RESULTS). The new filterable
keys need no change to the index definition, because only the non-filterable set is fixed at index creation ([vi]
doc; [limits] "Non-filterable choice").

Model rules (repair 03): the embedder's `modelId` must equal the configured model (CONFIGURATION refusal);
re-embedding with another model is EXISTING_VECTOR_CONFLICT, not "unchanged"; a missing `textHash` is rejected
(core already requires it) ([s03] finding 11). An embedding-model change keeps the run PARTIAL; it needs a new
index version or a human ([r11] N7).

Round 8 confirmed 4 non-filterable keys, at most 11 keys per vector, and filterable metadata well under 2 KB
([r8] "Other checks"). That count predates the `embeddingModel` key. The Phase 8 count is the "at most 16 keys
per index" above ([p8s01]). The Terraform for the new filterable key is routed to `infra-engineer` ([s03]
BLOCKED-ON OWNER).

### 7.3 Long text kept in S3

Long text stays in `semantic-context/` in the rag bucket; vector metadata holds only references (`textRef`,
`textHash`) ([05a] "Metadata"). The gate item "Long text not in vector metadata" is PASS in rounds 8, 11 and 12
([r8]; [r11]; [r12]).

Phase 8 defines what that object is ([emb] `SemanticContextDocument`; [vload] object comment; [p8s01]
ASSUMPTIONS 3):

- **With a renderer:** a `SemanticContextDocument`, schema `semantic-context-v1`, with fields `schemaVersion`,
  `vectorKey`, `indexId`, `runId`, `document` (the `EmbeddingDocument` that was embedded) and `summary` (the
  `SemanticSummary` with its facts and provenance, verbatim). It is validated on read and on write: the schema
  version, a run ID, the key `<runId>/<summaryId>`, a known index, and a valid document of a valid summary.
- **Without a renderer** (the Phase 7 behaviour): the summary's own `semantic-summary-v1` JSON line, whose
  `renderedText` is the embedded text.
- A reader tells the two apart by the vector's `schemaVersion` metadata. In both, `textHash` is the sha256 of
  the embedded text. Both forms are kept because the adversarial spec, which storage-engineer does not own, reads
  the object at `textRef` as a `SemanticSummary` ([p8s01] ASSUMPTIONS 3).

### 7.4 Embedding ports in `storageApi` (Phase 8)

Human decision "Move hook to storageApi (Recommended)": the `Embedder` hook moves from `modules/storage` to
`storageApi`, and a text-renderer hook is added there. rag-engineer implements both, so the production module
graph does not change ([p8-status], fourth decision). rag implements them as `TemplateRenderer` and
`LocalHashEmbedder` ([p8r02]; [`embeddings.md`](embeddings.md) sections 8 and 11). Later the human approved one
test-only edge, `tests/adversarial -> rag` (test scope, 2026-11-12, [p8-status] section "Module-graph decision:
tests/adversarial -> rag (test scope)"). build-engineer added it as `rag % "compile->compile;test->test"` on the
`adversarial` project, and `VersionLedgerSpec` pins it ([p8b03a]). No production module depends on `storage`, and
`rag` does not depend on `storage` ([p8b03a] VALIDATION RESULTS; [`embeddings.md`](embeddings.md) section 4.1).
The human confirms the edge at the Phase 8 gate ([p8b03a] MANUAL ACTION REQUIRED). The Phase 7 `Embedder` was at `LoadModel.scala:314`, which `rag` could not
see ([p8-status] baseline). Signatures, package `org.scholarchain.storage.api` ([emb]; [p8s01] "Port signatures
as written"):

- `trait Embedder { def modelId: String; def dimension: Int; def embed(text: String): Either[EmbedError, Vector[Float]] }`.
  Contract: `modelId` equals `models.embeddingModel`, otherwise the run is refused, and it is stored on every
  vector and in the reuse key. `dimension` equals `s3Vectors.dimension`. Each vector has exactly `dimension` finite
  values, not all zero, otherwise EMBEDDING_INVALID. `embed` never throws, and an adapter wraps every SDK exception.
  Since repair 03, as a guard only, the loader takes a non-fatal throwable from `embed` as `Unavailable`
  (EMBEDDING_FAILED; the batch stays FAILED, and the next load retries it) and never catches a fatal one ([emb]
  lines 46 to 49; [vload] lines 216 to 233).
- `EmbedError`: `InvalidInput` (the summary is rejected as EMBEDDING_INPUT_INVALID); `Transient` (`retryable =
  true`, retried); `Unavailable` (not retried in the pass; the batch stays FAILED).
- `trait DocumentRenderer { def render(summary: SemanticSummary): Either[RenderError, EmbeddingDocument] }`.
  Contract: pure and deterministic, with no model call, clock or I/O. Every stated value comes from the summary's
  `facts`. It never throws. Since repair 03, as a guard only, the loader takes a non-fatal throwable, checked
  exceptions included, as `RenderError.Failed` (RENDER_FAILED). Before the repair it caught only
  `RuntimeException` ([emb] lines 163 to 165; [vload] lines 301 to 312).
- `RenderError`: `InvalidInput` (RENDER_INPUT_INVALID, counted as invalid input); `Failed` (RENDER_FAILED; the
  batch stays FAILED).
- `EmbeddingDocument(summaryId, templateId, templateVersion, text, textHash)`. `templateId` matches
  `[a-z][a-z0-9-]{0,63}`, `templateVersion` is at least 1, and `text` is non-blank, at most 8,192 characters
  (`MaxTextLength`), with no unpaired surrogate. `textHash` is `Hashing.textHash(text)`. A document that breaks
  `EmbeddingDocument.problems` is DOCUMENT_INVALID, a renderer fault.
- Wiring: `LoadInputs(embedder: Option[Embedder] = None, enrichmentSource, renderer: Option[DocumentRenderer] =
  None)` ([loader] lines 37 to 41). The first two positions are unchanged, so the adversarial callers still
  compile ([p8s01]).

Renderer determinism is a contract, not something the code enforces. A non-deterministic renderer gets new batch
IDs on every pass and ends FAILED. That is safe, but the run never completes ([p8s01] RISKS).

**Port faults (P8-WO-03 observation G7f; repair 03).** Before repair 03, two throws escaped `RunLoader.load`
([p8tt03] lines 38 to 41; [p8t03] Observations):

- A renderer throwing a checked `IOException` escaped.
- An embedder throwing `IllegalStateException` escaped too. Another loader was then REFUSED
  LOAD_IN_PROGRESS_ELSEWHERE until the 900 s lease expired.

After the repair, the same tests give "PARTIAL Vector(RENDER_FAILED)", and the next load by the same loader
COMPLETES. The embedder case gives "PARTIAL Vector(EMBEDDING_FAILED)", and another loader then COMPLETES
([p8tt04] lines 38 to 41). `PortFaultSpec` pins this. Its two G7f tests failed on the old code ([p8fb03]; lines
9 and 29) and pass now ([p8st03]).

**Not guarded, by design.** These still escape with the run lease held until it expires (900 s):

- a fatal error (for example a `LinkageError`) from the embedder or renderer;
- any throw from the other ports.

Adversarial `P7LoaderContentionSpec` test 5 models a crashed process this way. A general guard in `RunLoader.write`
broke that test, so repair 03 removed it ([p8rp03] ASSUMPTIONS 3, RISKS).

### 7.5 Manifest-driven embedding batches (Phase 8)

Human decision "Manifest batches (Recommended)": fixed batches tracked in the RunLedger, resumable, with retries
counted, and no new library or AWS resource. No SQS is used ([p8-status], third decision; [vbatch] object comment).

- **Plan.** The vector entry's summary lines are taken in manifest order (part files sorted by name, lines in file
  order) and cut into consecutive slices of `vectorBatchSize` lines ([vbatch] `plan`).
- **Batch size.** `vectorBatchSize`: default 50, allowed 1 to 500 (`ServiceLimits.VectorsPerPut`). A size is also
  refused when the batch time the code computes is not below the lease. The computed value is `5n + min(n,5) +
  n/100 + min(n,5) + n/500 + 7` retried calls, times (1.5 s retry wait + 0.2 s latency allowance), plus 30 s. For
  50 this is 267 calls x 1.7 s + 30 s = 483.9 s against the default 900 s lease. The code notes that a size of
  about 100 or more needs a longer lease ([model] lines 383 to 388 and 575 to 595; [p8s01] "Batches and retry
  policy").
  - **Not an upper bound (P8-WO-05 round 1 finding 1).** The code calls this a worst case, but it is not. It counts
    the 200 ms call-time allowance once per retried call, while `Retry.runWith` can make up to 5 attempts per call.
    Nothing enforces the 200 ms either, because the ports have no timeout ([p8r1] finding 1).
  - **True worst case at the defaults.** 267 x (1.5 s + 5 x 0.2 s) + 30 s = 697.5 s (**derived**, as in [p8r1]).
    That is still under the 900 s lease.
  - **Failure scenario.** A slow live embedder, or a larger `vectorBatchSize` that passes the check, could make a
    batch outlive the lease. Another loader could then take the run while GetVectors and PutVectors are in flight.
  - **Condition before the Bedrock adapter.** See section 13.1.
- **Per-pass budget.** `maxVectorsPerLoad`: default 10,000, allowed from `vectorBatchSize` up to 1,000,000. Batches
  beyond it are left for the next pass. The vector entry is then DEFERRED and its ledger step PARTIAL ([model]
  lines 389 to 391 and 546 to 549; [loader] vector-phase status rule; [p8s01]).
- **Batch ID.** `vb-<5-digit position>-<16 hex>`. The hex is the start of the batch content hash, a sha256 over
  the plan version `vector-batch-plan-v1`, the embedding model and dimension, and, per line, its file and number,
  the sha256 of the line, and what preparation made of it: the index, key, template, text hash and stored-object
  hash; or the rejection reason; or the line it folds into ([vbatch] `PlanVersion`, `signature`, `plan`). The
  same run content, renderer and model always give the same IDs. Any change gives new IDs, so a COMPLETED batch is
  never mistaken for different content. A changed renderer or template version means new IDs, and the old vectors
  then refuse the new text key by key ([p8s01] ASSUMPTIONS 5).
- **RunLedger rows.** One step per batch, `vector-batch#<batch id>` ([ledger] `VectorBatchPrefix`). It is created
  with IfAbsent and moved with IfVersion, from STARTED to FAILED or COMPLETED; COMPLETED is terminal. It stores
  `attempts`, cumulative `retries`, `members`, the written / unchanged / rejected / embedded / reused counts of the
  last attempt, and `failureReasons` (`REASON=n` joined by commas, sorted) ([ledger] `BatchEntry`; [tables]
  RunLedger write rule; [p8s01]). Only the holder of the run lease writes them ([ledger] lines 57 to 60).
- **Status flow per pass** ([vbatch] object comment):
  1. A batch that the RunLedger holds COMPLETED is skipped. Nothing is read, embedded or written.
  2. The run lease is renewed before each processed batch. If it is lost, nothing more is processed.
  3. The batch step is written STARTED (attempt n) before any embedding, so a crash leaves it unfinished.
  4. What exists is read first: GetVectors for the batch's keys (`VectorLoad.existing`). A key whose stored
     vector has other metadata (EXISTING_VECTOR_CONFLICT), or whose state is unknown (READ_FAILED), is refused
     here. It costs no embedder call and leaves no reuse object (repair 03, below).
  5. For each distinct text hash of the remaining lines, the stored embedding is reused if there is one (section
     7.6). Otherwise the embedder is called and its result stored for reuse before any vector is written.
  6. The documents and vectors are written with the same GetVectors result (section 7.7).
  7. The step is written COMPLETED when every line was stored, unchanged, folded, or rejected as plainly invalid
     input. Otherwise it is written FAILED with its not-input reasons and counts.

  **Conflict check before embedding (P8-WO-03 observation G1b; repair 03).** Before repair 03, step 5 ran before
  the GetVectors conflict check. In P8-WO-03 G1b, a changed renderer over a PARTIAL run "made 357 embedder calls
  and was refused for 367 keys" ([p8tt03] line 54). The embedder ran for the texts of keys that were then refused.
  In a live run that would be Bedrock cost ([p8t03] Observations). Now the same scenario makes 1 embedder call, for the one key absent after pass
  1 ([p8tt04] line 48).

  - **Refusals unchanged.** The refusal reasons and detail text are the same ([p8rp03] VALIDATION RESULTS).
  - **One lookup per batch.** The lookup is passed to `write`, so GetVectors runs once per batch, not twice.
    `apiCalls` and `retries` include it ([vbatch] lines 31 to 33 and 139 to 156; [vload] lines 499 to 578;
    [p8rp03] FILES MODIFIED).
  - **Unchanged keys.** A key stored with the same metadata still goes through embedding reuse as before ([p8rp03]
    ASSUMPTIONS 2). `process` never checks `look.holds`. So when the reuse object is missing, the embedder is
    called for a vector that will not be written. That happens on a resume after a crash between PutVectors and
    the COMPLETED write, or after a human deleted reuse objects ([p8r1] finding 2; [vbatch] lines 149 to 191).
    This wastes Bedrock calls. With a model that is not bit-for-bit deterministic, the new reuse object can also
    differ from the stored vector. This is an open condition (section 13.1).
  - **Rejection order within a batch.** Input rejections come first, then embedding rejections, then the early
    refusals, then document and PutVectors failures ([p8rp03] ASSUMPTIONS 4).
  - **Tests.** Two new `VectorBatchSpec` G1b tests failed on the old code: "Obtained 368, expected 50" and
    "(10, 10), expected (0, 0)" ([p8fb03] lines 80 to 110). They pass now ([p8st03]).
  - **Call counts unchanged.** The `P8-EVIDENCE` call counts in the gate run, including GetVectors 29 and 2,020,
    are identical to P8-WO-01's, so the change costs no call when no key is refused ([`embeddings.md`](embeddings.md)
    sections 5.1 and 18.3).
  - **Accepted window.** More time now passes between GetVectors and PutVectors within one batch. storage-engineer
    accepts this as a bounded window, because keys are run-scoped and the run lease is renewed before each batch
    ([p8rp03] RISKS).
- **Retries and resume.** `RetryPolicy.Default`: 5 attempts, 100 ms doubling to at most 5 s, so at most 1.5 s of
  waiting per call. Transient embedder and storage errors are retried; `Unavailable` and permanent errors are
  not. The next pass retries a FAILED or STARTED batch with attempt + 1 and skips a COMPLETED batch. Retried calls
  accumulate in the step's `retries` ([p8s01]; [vbatch]).
- **Counters in the load report.** `EntryReport.vectorBatches` (`VectorBatchCounters`) is a new optional field
  with `batchSize`, `planned`, `completed`, `skipped`, `failed`, `left`, `embedded`, `embedCalls`, `reused` and
  `cacheWritten` ([model] lines 192 to 230; [p8s01] "Phase 7 behaviour changed" item 7).
- **Measured** (fakes, synthetic run): 201 batches of 50, 197 at attempt 1 and 4 at attempt 2. The resume
  skipped 197 and completed 4 ([p8ev]). See [`embeddings.md`](embeddings.md) section 5.

### 7.6 Embedding reuse (Phase 8)

The embedding of a (text hash, embedding model, dimension) is stored once in ordinary S3 and reused by every later
batch and run while that object exists ([cache] object comment; [p8s01] ASSUMPTIONS 2). Unchanged text is
therefore not embedded twice while its reuse object exists. The exception is a missing reuse object for a key
whose vector is already stored: the embedder is called again (P8-WO-05 round 1 finding 2; section 7.5):

- **Key:** `curated/embeddings/<model id>/<dimension>/<text sha256 hex>.f32` in the curated bucket. The key holds
  the whole identity, and the model ID is percent-encoded as one segment ([layout] `embeddingCache`).
- **Format:** `embedding-f32le-v1`: raw IEEE-754 float32, little-endian, nothing else. That is 4,096 bytes at 1,024
  dimensions. `ObjectMeta` holds `schemaVersion` = the format, `sha256` of the bytes, `runId` of the run that
  computed it, and `sourceRef` = the `textRef` of the text (provenance) ([cache] `Format`, `keep`).
- **Create-only:** written with `putIfAbsent`. An identical object counts as unchanged. If another writer stored
  first, its embedding wins and is used, so the cache and the vectors written in that pass agree. That does not
  hold after a missing reuse object is recomputed for an already-stored vector by a model that is not bit-for-bit
  deterministic (round 1 finding 2, [p8r1]). A stored object of the wrong format,
  size or hash is EMBEDDING_CACHE_INVALID and is never replaced: a human inspects it. A read or write that still
  fails after retries is EMBEDDING_CACHE_FAILED ([cache] `lookup`, `keep`, `decode`).
- **Why S3, not DynamoDB:** a new table would need a new logical table in core's `config-v1` contract
  (`DynamoDbConfig.LogicalTableIds`, owned by domain-engineer) and a Terraform table. The trade-off is one GetObject
  per distinct text per pass, because S3 has no batch read ([cache]; [p8s01] ASSUMPTIONS 2).
- **No TTL, not scoped to a run:** the cache grows. Cleanup is a human action (section 12) ([p8s01] RISKS).
- **Effect on Phase 7 behaviour:** identical text is embedded once. On the real sample without a renderer
  (`LoadGuardSpec`), the round 11 N4 expectation changed from "at least 368" to exactly 362 embedder calls for 362
  distinct texts ([p8s01] "Phase 7 behaviour changed" item 2; `LoadGuardSpec.scala` line 153 comment). With the
  stand-in renderer the 368 texts are all distinct, so there are 368 calls ([p8spec] line 166).
- **Measured** (fakes): a second run over the same 10,000 synthetic texts made 0 embedder calls and reused 10,000
  ([p8ev] "(b) second run").
- **Terraform follow-up:** the loader role needs `s3:GetObject` and `s3:PutObject` on `curated/embeddings/`. This
  is routed to `infra-engineer` for Phase 12 ([p8s01] BLOCKED-ON OWNER). **Condition (P8-WO-05 round 1 finding
  8):** write access to `curated/embeddings/` must be limited to the loader role. The sha256 in the object
  metadata comes from the same writer, so it catches corruption, not a well-formed wrong vector ([p8r1] finding
  8).

### 7.7 Write order per index (Phase 8)

GetVectors runs first, in groups of 100 keys, so a conflicting key is refused before its document is touched.
Since repair 03 it also runs before any embedding (section 7.5, step 4), and `write` reuses that result. Then come
the document puts at `textRef`, then PutVectors for the absent vectors, in groups of at most 500 vectors and 20 MiB.
Phase 7 wrote the documents first ([vload] comment "P8-WO-01 order; Phase 7 wrote the documents first", line 614;
[p8s01] "Phase 7 behaviour changed" item 6).

- A stored vector with the same metadata (same run, text hash, template and embedding model) is `unchanged`.
- A stored vector with other metadata is EXISTING_VECTOR_CONFLICT and is never replaced. Examples are other text
  under the same key, or another embedding model. The detail names the keys that differ ([vload] object comment).
- In one input, two summaries with the same key are folded when their lines are identical. Otherwise the later one
  is DUPLICATE_VECTOR_KEY ([vload]). Measured on the synthetic run: 20 identical repeats folded, 10 same-key lines
  with other text rejected ([p8ev]).
- PutVectors and GetVectors calls are split per batch per index. In the synthetic run, with routes interleaved,
  that came to 2,004 PutVectors calls of at most 10 vectors for 20,000 vectors. In the real sample's grouped order
  it was at most 32 per call ([p8s01] RISKS; [p8ev] "calls"). This is relevant to live throughput, not to
  correctness.

### 7.8 Local measurements (Phase 8)

The measured runs over the in-memory fakes, the stand-in embedder and the stand-in renderer are in
[`embeddings.md`](embeddings.md) section 5. They are not AWS measurements.

## 8. Validation and refusal rules

A failed run-wide check refuses the whole run before any write; item-level problems become rejected
records ([05a] ASSUMPTIONS 4).

Checks from Part A, confirmed present in [r8] ("All loader checks present"), with the Part A mutation that shows
each one is tested ([05a] TEST RESULTS):

| Check | Mutation ([05a]) |
|---|---|
| Run with invariant failures refused | M2 |
| Duplicate `:ID` across files of a table | M3 |
| COAUTHORED_WITH support count equals `jointPublicationCount`; a run without edge-support is refused ([r8]) | M6 |
| AFFILIATED_WITH MENTION_MAPPING `:START_ID` re-check | M4 |
| `userProvidedEdgeIds` TRUE | M11 |
| Only part files accepted | M12 |
| Content hash verified | M16 |
| HAS_TOPIC key from the core rule | M13 |
| Neptune `:ID` equals DynamoDB key | M17 |
| Long-text rule in vector metadata | M8 |
| Markers not counted as data | M1 |
| Different existing item not overwritten | M7 |

Part A's AFFILIATED_WITH Work-position `externalIds` check (M5) was removed with the WITHHELD path and replaced by
the Spark invariant and the invariant-presence check (section 5.6) ([s03] "Spark checks it").

Checks added by repair 03, repair 04 and repair 05. Mutation labels are per report: [s03] uses rounds A to D (for
example A1), [s04] uses M1 to M19, [s05] uses M1 to M10 (M1 and M2 were run on a superseded per-table design; M3 to
M10 on the final design).

| Check | Outcome | Mutation |
|---|---|---|
| Missing `dynamoDb`, `neptune.loaderRoleArn`, `s3Vectors.dimension` or `s3Vectors.distanceMetric` | CONFIGURATION refusal at that key | [s03] A7, C8, C9, D2 |
| Embedder `modelId` differs from the configured model | CONFIGURATION refusal | [s03] C4, C5 (listed for finding 11 as a whole) |
| One-sided `idSets` pair (AFFILIATED_WITH / affiliation-edges, HAS_TOPIC / work-topic-links) | ID_SET_MISMATCH refusal | [s03] C4, C5 (listed for finding 11 as a whole) |
| Work-position invariant missing from `invariantsChecked` | AFFILIATED_WITH and affiliation-edges WITHHELD (WORK_POSITION_CHECK_MISSING) | [s03] A6 |
| Run not newer than the graph high-water mark | RUN_NOT_NEWER_THAN_GRAPH, nothing written | [s04] M1 |
| `provenance.sourceVersion` disagrees with the location snapshot | RUN_MISMATCH | [s04] M18 |
| Run lease held by another loader | LOAD_IN_PROGRESS_ELSEWHERE before any write | [s03] A3, B5, B6, D5 |
| Lease renewal fails | LEASE_LOST, later writes stop | [s03]; [s04] M4, M5 |
| Status-poll wait not well below `leaseSeconds` | settings refused | [s04] M7 |
| Enrichment export file above `maxFileBytes` | FILE_TOO_LARGE, before the file is read | [s04] M17 |
| Enrichment export hash checked before any copy | refused on mismatch | [s03] A5 |
| A later pass of the same run ID whose CSV or JSON-lines content differs from the RunLedger `content` step | RUN_CONTENT_CHANGED, whole run REFUSED before any Neptune, DynamoDB or vector write (section 9.1) | [s05] M3, M4, M5, M6, M7, M8 |
| DynamoDB or vector entry step COMPLETED with another hash | entry FAILED, nothing written | [s05] M9 (DynamoDB), M10 (vectors) |

Checks added in Phase 8 (P8-WO-01). The report ran no mutation round: "I did not run a mutation round" ([p8s01]
TEST RESULTS). The tests are in `VectorBatchSpec` (18) and `Phase8IngestionSpec` (2), plus `EmbeddingPortsSpec`
(8) in storageApi ([p8st]). The rows marked "(repair 03)" were added by storage repair 03, with fail-before runs
([p8fb03]) and tests in `PortFaultSpec` (3) and `VectorBatchSpec` (now 20) ([p8st03]; [p8v04]).

| Check | Outcome | Source |
|---|---|---|
| `vectorBatchSize` outside 1 to 500, or its computed batch time (`vectorBatchGapMillis`; 483.9 s at the defaults) not below `leaseSeconds`. Not a true upper bound: call time is counted once per call, not once per attempt; the true worst case at the defaults is 697.5 s (section 7.5) | CONFIGURATION refusal at `vectorBatchSize` | [model] `check`, lines 575 to 595; [p8r1] finding 1 |
| `maxVectorsPerLoad` outside `vectorBatchSize` to 1,000,000 | CONFIGURATION refusal at `maxVectorsPerLoad` | [model] `check` |
| Embedder `dimension` differs from `s3Vectors.dimension` | CONFIGURATION refusal at `vectorDimension` | [loader] lines 434 to 443 [was 430 to 439] |
| Renderer cannot render a summary | RENDER_INPUT_INVALID (invalid input) | [model] `RejectReason`; [emb] `RenderError` |
| Renderer fault, or a document that breaks `EmbeddingDocument.problems` | RENDER_FAILED or DOCUMENT_INVALID; batch FAILED | [model]; [emb] |
| Stored embedding unreadable after retries, or of the wrong format, size or hash | EMBEDDING_CACHE_FAILED or EMBEDDING_CACHE_INVALID; batch FAILED; never replaced | [cache]; [model] |
| Embedder returns a vector of the wrong size, a non-finite value, or all zeros | EMBEDDING_INVALID; batch FAILED | [model]; [emb] `Embedder` contract |
| (repair 03) Embedder throws a non-fatal throwable, outside its contract | EMBEDDING_FAILED (as `Unavailable`); batch FAILED; lease not left held | [vload] `embedded`; `PortFaultSpec` |
| (repair 03) Renderer throws a non-fatal throwable, checked exceptions included | RENDER_FAILED; batch FAILED | [vload] `rendered`; `PortFaultSpec` |
| (repair 03) A key whose stored vector has other metadata, or whose GetVectors state is unknown | EXISTING_VECTOR_CONFLICT or READ_FAILED before any embedding or reuse object (same reason and detail as before) | [vbatch] `process`; [vload] `existing`; `VectorBatchSpec` G1b tests |

Checks changed or added in Phase 11 (P11-REPAIR-11; [p11s11]; tests `RecordVersionSpec` and `LoaderVersionsSpec`,
section 6.2). The report ran no mutation round.

| Check | Outcome | Source |
|---|---|---|
| A DYNAMODB entry's `schemaVersion` is not a version that its table's core contract reads (`TableSchema.readsRecordVersion`; before P11-REPAIR-11, the entry had to equal one pinned literal) | ENTRY_SCHEMA_MISMATCH refusal before any write, detail "<table> holds <v1> or <v2>, the entry says <v>" | [loader] lines 261 to 272; [p11b11] line 14 (the v2 refusal before the fix) |
| A JSON line whose own `provenance.schemaVersion` is not its entry's `schemaVersion` (new) | the line is a rejected record, RECORD_INVALID, detail "the record is <v>, the entry says <v'>: every line of an entry carries the entry's schemaVersion"; the other lines load | `LoaderItems.scala` lines 143 to 152; "a line whose version is not the entry's is a rejected record" in `RecordVersionSpec` |

The per-line check closes a gap. After P11-REPAIR-10, a v1 entry holding a v2 line was loaded and labelled v1
([p11s11] CHANGES). Rejecting such a line, rather than refusing the run, follows the invalid-line policy (section
10; [p11s11] ASSUMPTIONS 2). Before the fix, the test got items 1, 2 and 3 where it expected 1 and 3 ([p11s11]
TEST RESULTS).

Neptune part files go through the core file check (`NeptuneCsv.validateFile` with the run's
`graphPolicyVersion`: strict UTF-8, header, value ranges, cross-field rules, duplicate `:ID` within a file)
([05a] WORK ORDER "strict UTF-8 core file check"; [rep01] findings 1, 4, 5 and RISKS).

Memory bound (round 8 finding 6, a condition, not fixed; [s03] finding 6; [s04] "Finding 6 omission"): each data
file is held up to `maxFileBytes` (256 MiB, configurable), and `maxFileBytes` now also applies to enrichment
export files. But the whole run's selected files, parsed rows, the whole enrichment export and every embedding
(dimension x 4 bytes per summary) are held at once, so whole-run memory is unbounded beyond the per-file cap.
Sample: selected files sum to 2,652,473 bytes, largest 771,724 (`semantic-summaries`) ([s03] finding 6; re-summed
by [r11]). Streaming or set-based checks are needed before full scale (section 13). Phase 8 changes the vector
part of this. The load still holds every prepared summary with its stored document bytes. Embeddings are held
for one batch at a time (`vectorBatchSize` x `dimension` x 4 bytes) instead of all at once. Whole-run memory is
still unbounded beyond the per-file cap ([model] lines 393 to 400; [p8s01] RISKS).

## 9. Idempotency and retry

### 9.1 Idempotency strategy

From [05a] "Idempotency", as changed by repair 03 and repair 04 ([s03] and [s04] README fields "Idempotency"):

1. RunLedger run step COMPLETED with the same load-manifest sha256: ALREADY_LOADED. It writes nothing when the
   pointer already names the run, and activates the run when the pointer lags ([s04]).
2. A COMPLETED run whose report or registry record is missing, or whose registration check fails, is
   UNREGISTERED with the refusal text: nothing written, never activated ([s04] N6). A still-failing registry or
   S3 read also yields UNREGISTERED (fails closed; the "a human repairs the registration" doc wording is round
   12 finding 4, INFO).
3. Entry step COMPLETED with the same contentHash is skipped. A DynamoDB or vector entry step COMPLETED with
   another hash is FAILED and not written; before repair 05 it was written and reported LOADED ([s05] DESIGN;
   [r13] finding 1).
4. Neptune: a set already LOADED with the same hash is not resubmitted; SUBMITTED is polled; FAILED is
   resubmitted with RESUME; a new set is a new folder loaded with NEW (sections 5.2, 5.3).
5. Items and vectors are read first: absent written, identical unchanged, different rejected.
6. Objects are create-only (If-None-Match); rejection files and the load report are content-addressed.
7. Neptune user-provided `:ID`s, mode NEW or RESUME (never AUTO), failOnError TRUE, parallelism LOW (MEDIUM before `storage-loader/14`),
   updateSingleCardinalityProperties TRUE.
8. Unchanged ledger state writes nothing. A resume of an incomplete run writes the lease and ledger steps.
9. Embeddings are computed only for a vector step that is not COMPLETED ([s04]). Since Phase 8 they are also
   never computed for an embedding batch already COMPLETED, or for a text whose embedding is stored (sections 7.5,
   7.6; [p8s01] ASSUMPTIONS 1). Since repair 03 they are also never computed for a key that GetVectors refuses
   (section 7.5, step 4; [p8rp03]).
10. A later pass of the same run ID whose CSV or JSON-lines content differs is refused with RUN_CONTENT_CHANGED
    before any write (repair 05; below).
11. (Phase 8) Each embedding batch is a RunLedger step `vector-batch#<id>` whose ID names its exact content. A
    COMPLETED batch is skipped, and a FAILED or STARTED batch is retried with attempt + 1 (section 7.5).
12. (Phase 8) An embedding is stored once per (text hash, model, dimension), create-only, and reused (section 7.6).

Phase 8 measurements over the fakes: on the synthetic run, pass 3 was ALREADY_LOADED with 0 writes. On the real
sample, a reload was ALREADY_LOADED with no mutations ([p8ev]; [p8spec] lines 190 to 191, 268 to 270).

Run content binding (repair 05; [s05] DESIGN, ASSUMPTIONS; [r13] findings 1 and 2):

- **Why.** Round 13 found two MEDIUM defects. Finding 2 (D1): the Neptune phase submits a NEW load whenever a staged
  set hash differs and runs before DynamoDB, so a same-run re-run that changed COAUTHORED_WITH and `edge-support`
  together gave the graph new edge properties while the evidence stayed old, "breaking 'COAUTHORED_WITH edges can be
  traced to supporting work evidence'" ([r13] finding 2). Finding 1: a changed DynamoDB table with added keys was
  partly written (section 6.2) ([r13] finding 1).
- **What is bound.** `RunContent.lines`: one line per CSV or JSON_LINES manifest entry,
  `<target>/<name>/<format>[/<start>-<end>]\t<contentHash>`, sorted. Parquet entries and every path are left out.
  `RunContent.hash` is the sha256 of these lines. JSON_LINES entries that are not selected for loading (target S3)
  are bound too. The entries of the load manifest are bound, not what one pass loads, and the run manifest is not
  bound ([s05] DESIGN, ASSUMPTIONS 2).
- **The `content` step.** A RunLedger step `content`, status PINNED, holds the hash; its detail holds the lines, so a
  refusal can name the changed entries (about 30 lines, about 3 KB, [s05] RISKS). It is written by `bindContent`
  once, with IfAbsent, right after the run lease is acquired and before any data write, and is never changed
  ([s05] DESIGN; [tables] RunLedger write rule).
- **Order of a pass.** Validation; then `checkContent`, a read-only check before the run lease; then the run lease
  (`acquire`); then `bindContent`; then the data writes. The content step was first written before the lease, which
  broke the `LoadGuardSpec` test "a run leased by another loader ... nothing written"; it was moved after the lease,
  with the read-only check before it ([s05] COMMANDS RUN, test-2).
- **Refusal.** If the content step exists with another hash, the pass is REFUSED with RUN_CONTENT_CHANGED and nothing
  of it is written: no Neptune, DynamoDB or vector write. The remedy is to re-run Spark under a new run ID (attempt + 1,
  see "How to get a new run ID" below), or a human ledger reset per the repair runbook (section 13.1: not written yet). After a Spark code fix, a re-run under
  the same run ID is refused permanently; the report calls this intended ([s05] DESIGN, RISKS). The refusal text,
  as quoted in [s05] DESIGN: "RUN_CONTENT_CHANGED at RunLedger <run>/content: an earlier pass of run <run> bound it to
  text content sha256:...; this load manifest differs in 2 CSV or JSON-lines entries (DYNAMODB/edge-support/JSON_LINES
  changed, NEPTUNE/COAUTHORED_WITH/CSV changed). CSV and JSON-lines output is deterministic per Spark run ID, so
  nothing of this pass is written: re-run Spark under a new run ID (Parquet hashes and absolute paths are not
  compared)".
- **How to get a new run ID** ([r14] finding 2, LOW). The Spark run ID includes `attempt`:
  `RunContext.runId(inputDigest, configDigest, attempt)` passes it to `StableIds.runId` with the code version and
  the input and config digests (`modules/spark/src/main/scala/org/scholarchain/spark/SparkSupport.scala` lines 204 to
  211). So a deliberate re-run of the same inputs and configuration uses attempt + 1. In `LocalRun` this is the
  `--attempt N` flag, which defaults to 1 (`modules/spark/src/main/scala/org/scholarchain/spark/LocalRun.scala` lines
  87 to 90; read, not run, by `documentation-engineer`).
- **Same run ID, other input location** ([r14] finding 2). "Deterministic per run ID" holds only if Spark reads its
  inputs from the same paths: the input path is written into the text output as `provenance.inputPath` ([r14] cites
  `RunOutputs.scala` lines 66 to 71 and `SparkSupport.scala` lines 179 to 196). A same-input re-run from another
  location may keep the run ID but change the CSV or JSON-lines bytes; the loader then refuses it with
  RUN_CONTENT_CHANGED, which is a safe refusal. Re-run with attempt + 1 instead.
- **Race.** If `bindContent` finds another hash already there (a race between the check and the lease), the run lease
  is released PARTIAL; the next pass is REFUSED ([s05] DESIGN, ASSUMPTIONS 4).
- **Accepted resumes** (not refused): a pass where only Parquet hashes or absolute paths differ; a table withheld
  in pass 1 that loads in pass 2 (for example AFFILIATED_WITH withheld because enrichment was not curated); and the
  Work-position resume, where AFFILIATED_WITH was withheld for a missing Work-position check and only the run
  manifest differs ([s05] DESIGN, MODULE TESTS). A run step with no content step (a crash between `acquire` and the
  pin, before any data write) is bound by its next pass ([s05] ASSUMPTIONS 3).
- **Ledgers written before `storage-loader/4`** ([r14] finding 1, LOW). A run ledger written by an earlier loader
  version has no `content` step, so it is bound by whichever pass runs next: a `storage-loader/3` PARTIAL run
  followed by a changed Neptune table under the same run ID would still reach the graph ([r14] cites
  `RunLedger.scala` lines 54 to 55 and `RunLoader.scala` lines 479 to 483). Before resuming any pre-`/4` run, a human
  resets or inspects its ledger (section 12). Impact today: none, because no pre-`/4` ledger exists outside tests
  ([r14] finding 1).
- **Rejected designs** ([s05] DESIGN): per-table Neptune pins (protect Neptune only); refusing a takeover with a
  different manifest (Parquet hashes and paths change the manifest sha, so legitimate resumes would be refused).
- **Premise.** The design assumes CSV and JSON-lines output is deterministic per Spark run ID, and that only Parquet
  bytes and the export folder may differ on a legitimate resume ([s05] ASSUMPTIONS 1).
- **Tests.** `SameRunChangeSpec`, 13 tests: a changed Researcher table after PARTIAL is REFUSED and nothing is
  written; finding 2's COAUTHORED_WITH edge dropped with its edge-support record is REFUSED and the reason names
  both entries; finding 1's coreness table with an added key is REFUSED and the new key is never written; the race;
  the three accepted resumes; the DynamoDB and vector COMPLETED-with-another-hash cases. Killing mutations: M3
  `checkContent` never refuses (5/13), M4 `bindContent` accepts another hash (1/13), M5 Parquet kept (3/13), M6 paths
  added (3/13), M7 withheld entries left out (2/13), M8 run manifest sha bound (3/13), M9 DynamoDB skip disabled
  (1/13), M10 vector skip disabled (1/13) ([s05] MODULE TESTS; counts re-checked against the mutation logs in the
  [s05] orchestrator checks).
- **Cross-module status.** In the repair 05 `sbt check`, the adversarial suite has exactly 2 failures, both in
  `P7ExportToLoaderSpec` and both expected: the pinned D1 test now passes ("expected failure but test passed"), and
  the per-entry DynamoDB test fails because the whole run is now REFUSED ([s05] orchestrator checks, TEST RESULTS,
  BLOCKED-ON OWNER; [v05]). Round 13 finding 4 makes "no `.fail` in tests/adversarial" a condition of the P7-WO-08
  run ([r13]). test-engineer's step 2 closed both: `.fail` is removed from the D1 test, which now asserts REFUSED
  with a refusal starting "RUN_CONTENT_CHANGED at RunLedger <run>/content: "; the DynamoDB test is rewritten to
  expect REFUSED RUN_CONTENT_CHANGED with stored records equal to pass 1's; 10 tests were added (adversarial 959 to
  969, storage specs 47 to 57, none removed); and the orchestrator found no munit `.fail` tag in tests/adversarial
  ([s06b] orchestrator checks, PER NEW OR CHANGED TEST). In the P7-WO-08 gate run the adversarial suite passed
  969/969 ([v06b] line 1449).

On the sample, an identical reload writes nothing and makes no status calls ([r11] "No regressions"; [r12]
"Regressions"; [sample] lines 275 to 287 per [r12]). Part A: a second load made 0 mutations, and a variant with
only the 23 CANONICAL_ID rows went COMPLETED, then ALREADY_LOADED with 0 mutations ([05a] VALIDATION RESULTS).
Round 12 judged "Loaders idempotent" PASS locally, including cross-run ordering; live RESUME and the Neptune
queue order are unverified ([r12] gate table).

### 9.2 Batch sizes

From [05a] "Batch sizes" and [s03] README fields "Batch sizes": DynamoDB BatchGetItem at most 100 keys and a
16 MB response, BatchWriteItem at most 25 items and 16 MB; S3 Vectors GetVectors 100, PutVectors 500 and at most
20 MiB per call; Neptune 2 queued requests per run, one per kind ([05a]), a FAILED one resubmitted once per pass
([s03] ASSUMPTIONS 4); S3 listing 1,000 keys per page, at most
10,000 pages; in-memory validation files up to 256 MiB (configurable).

Phase 8: an embedding batch is `vectorBatchSize` summaries, default 50 and at most 500. One pass processes at most
`maxVectorsPerLoad` summaries, default 10,000. GetVectors and PutVectors are issued per batch per index, within
the 100 and 500 limits above (section 7.7; [model]; [p8s01]). The `LoadGuardSpec` N3 test now sets
`vectorBatchSize = 1` under its 60 s lease ([p8s01] "Phase 7 behaviour changed" item 3; `LoadGuardSpec.scala`
line 118).

### 9.3 Retry policy

From [05a] "Retry": `RetryPolicy.Default`, 5 attempts, 100 ms doubling, capped at 5 s (at most 1.5 s of total
waits); transient errors only; unprocessed items or keys retried on the same schedule, then rejected
(UNPROCESSED_AFTER_RETRIES); a permanent error rejects the batch (WRITE_FAILED); delays are deterministic.
Retrying permanent errors is a killed mutation ([05a] M14).

Added by repair 03 and repair 04:

- Retry also covers manifest reads, part-file head and get, listings, Neptune status polls, the embedder
  (`EmbedError.Transient`), and the registry put ([s03] findings 7, 10 and README fields "Retry").
- A permanent BatchGetItem or GetVectors error is READ_FAILED with its message; other permanent storage errors
  are STORAGE_FAILURE with the message (closes round 8 finding 10) ([s03] finding 10).
- Embedder errors are `EmbedError.InvalidInput`, `Transient` (retried) or `Unavailable`. Only plainly invalid
  input (RECORD_INVALID, KEY_INVALID, ITEM_TOO_LARGE, DUPLICATE_KEY_CONFLICT, VECTOR_METADATA_INVALID,
  DUPLICATE_VECTOR_KEY, NO_INDEX_FOR_SUMMARY, EMBEDDING_INPUT_INVALID) may leave an entry LOADED with rejections;
  any other rejection (including EXISTING_ITEM_CONFLICT and EMBEDDING_FAILED) leaves the entry FAILED and the
  run PARTIAL, and the next load retries (closes round 8 finding 5) ([s03] finding 5). Phase 8 adds
  RENDER_INPUT_INVALID to the invalid-input list. The other new reasons (RENDER_FAILED, DOCUMENT_INVALID,
  EMBEDDING_CACHE_FAILED, EMBEDDING_CACHE_INVALID) keep the batch FAILED ([model] `RejectReason`; [p8s01] "Phase 7
  behaviour changed" item 4).
- Phase 8 retries at batch level: the next pass retries a FAILED or STARTED embedding batch with attempt + 1, and
  the step's `retries` accumulates the retried calls over all attempts. An `EmbedError.Unavailable` is not retried
  within the pass (section 7.5; [emb]; [p8s01]). Since repair 03 a non-fatal throwable from the embedder is taken
  as `Unavailable`, so it is not retried within the pass either ([p8rp03] ASSUMPTIONS 1; section 7.4).
- Every RunLedger call (get, record, acquire, renew, release) and every graph-writer and pointer call goes through
  `ConditionalPut`. A retried attempt that its own condition refuses reads the item back, and if the item is this
  call's item, the put counts as done (a lost response). A refusal on the first attempt is a real conflict and is
  never re-read ([s04] N5; tests in `ActivationSpec`, mutations M9, M10).
- Phase 11 (P11-REPAIR-06, `storage-loader/6`): a transient error from a Neptune `submit` is no longer retried
  blindly, because the loader API takes no client token. The attempt is recorded and reconciled through the load
  listing first; only a proven non-acceptance is submitted again, after the same backoff and within the same attempt
  limit (section 5.3.1; [p11s06] DESIGN).
- Phase 11 (P11-REPAIR-17, `storage-loader/7`): before each submit of a folder with a NOT_ACCEPTED attempt, that
  attempt is reconciled again on a fresh listing, so a load Neptune accepted late is adopted and polled instead of
  being submitted again; a `SUBMIT_UNKNOWN` step of a superseded set hash is reconciled against its own folder first
  ([p11s17] PART 1 DESIGN and PART 2 DESIGN). P11-REPAIR-20 (`storage-loader/8`) checks every listing (before any
  submit, and a final listing after the pass's last submit) against the open attempts of every folder, and polls
  every late load (section 5.3.1, "Late acceptance"; [p11s20] DESIGN). P11-REPAIR-22 (`storage-loader/9`) takes
  the load IDs of every attempt step, RECONCILED ones included, as the run's own in those checks ([p11s22]).

Condition before Part B (round 12 finding 3, LOW): read-back is safe only if `loaderId` is unique per process; it
breaks if two processes share a `loaderId` under a coarse or fixed clock. Fix: state the precondition in
`ConditionalPut.scala`, and the Part B composition root appends a random nonce to `loaderId` ([r12] finding 3;
[wo05]).

## 10. Rejected records, load report and provenance

Rejected records go to `reports/load-rejections/<run>/<target>/<name>.<format>.<sha16>.jsonl` (content-addressed)
([05a] "Schemas", "Idempotency" (5)). The reviewer confirmed that rejected records carry provenance ([r8] "Other
checks"). The reports do not list the provenance fields of a rejected record, so this document does not list
them.

Rejection and refusal codes named in the evidence: UNPROCESSED_AFTER_RETRIES, WRITE_FAILED ([05a]); READ_FAILED,
STORAGE_FAILURE, EMBEDDING_FAILED, EMBEDDING_INPUT_INVALID, EXISTING_ITEM_CONFLICT, EXISTING_VECTOR_CONFLICT,
ID_SET_MISMATCH, WORK_POSITION_CHECK_MISSING, LOAD_IN_PROGRESS_ELSEWHERE, LEASE_LOST ([s03]); RUN_NOT_NEWER_THAN_GRAPH,
RUN_MISMATCH, FILE_TOO_LARGE ([s04]); RUN_CONTENT_CHANGED ([s05], `RefusalCode.RUN_CONTENT_CHANGED`). STAGING_MISMATCH ([r8] finding 2) belonged to Part A's single staging folder,
which repair 03 replaced (section 5.2).

New in Phase 8 ([model] `RejectReason`; [p8s01] "Phase 7 behaviour changed" item 4): RENDER_INPUT_INVALID
(invalid input), plus RENDER_FAILED, DOCUMENT_INVALID, EMBEDDING_CACHE_FAILED and EMBEDDING_CACHE_INVALID (not
invalid input; the batch stays FAILED). EMBEDDING_INVALID (an unusable vector) and TEXT_STORE_FAILED were already
in the enum at commit `608973e` (`git show HEAD:.../LoadModel.scala`, section 15), although the Phase 7 reports
above do not name them. A vector rejection's detail is `<index> [<batch id>]: <detail>` ([loader] `rejectedLines` call in the vector
phase). After a lost lease the vector rejection object is not written; the batch rows already hold the counts and
reasons ([loader]; [p8s01] "Phase 7 behaviour changed" item 11).

Load report ([s03] finding 7; [s04] README fields "Load report"): content-addressed at
`reports/load-reports/<run>/load-report.<tag16>.json` and, with the `spark-run-load` registry record, stored
**before** the run step is COMPLETED; a failure leaves the run PARTIAL, and ALREADY_LOADED checks that both exist.
Repair 04 added the field `activation`, the status UNREGISTERED and rule version `storage-loader/3`; repair 05 raised
the rule version to `storage-loader/4` ([s05] DESIGN). Phase 8 raised it to `storage-loader/5` and added the
optional entry field `vectorBatches` ([model] lines 26 to 34 and 254; [p8s01] items 1 and 7). Phase 11
(P11-REPAIR-06) raised it to `storage-loader/6` and added the report field `neptuneSubmitAttempts`; a report stored
before `storage-loader/6` still reads (section 5.3.1; [model] lines 32 to 39 and 356 at the time; [p11s06] DESIGN).
P11-REPAIR-17 raised it to `storage-loader/7` with no schema change ([p11s17] VERSION). P11-REPAIR-20 raised it to
`storage-loader/8`: the attempt record in the ledger step detail gains the optional `checkedThrough` (older records
read as `None`), and no load-report field is added ([p11s20] VERSION; [model] lines 37 to 54 at the time; [submit]
line 80). P11-REPAIR-22 raised it to `storage-loader/9` with no schema change and no report field ([p11s22] RULE
VERSION; [model] lines 52 to 60).
Round 11
notes a crash after register and before release writes a second report, while the registry still points at the
first (LOW) ([r11] "Judgments").

Provenance of the curated enrichment copy on the sample:
`sha256:38221ffe0b72f9e1227559a787b230791c8e505bb4a15f388aa2473c6ea89ffa`, equal to run input
"hadoop-enrichment" ([05a] VALIDATION RESULTS). Since repair 03 the export's `ContentHash.ofFiles` is checked
before any put (closes round 8 finding 8), and since repair 04 each export file is checked with `head` against
`maxFileBytes` before it is read ([s03] finding 8; [s04] "Finding 6 omission").

Test fixtures: the real sample is vendored into
`modules/storage/src/test/resources/fixtures/p7-wo-02b/run-9e35908d2405e70f02d7e11b7fb56137/` (46 files), with a
per-file sha256 list in `modules/storage/src/test/resources/fixtures/SOURCE.txt`. Repair 03 refreshed it from the
P7-WO-02b run: the 22 data files are byte-identical to the earlier `p7-wo-02-r2/` copy; only the two manifests
changed (`_load-manifest.json` `ddf45938...`, `_run-manifest.json` `f0fb67b6...`) ([s03] "Fixtures"; [r11]
"fixture 46/46 sha256 equal SOURCE.txt"; replayed in section 15). It must be regenerated when a CSV layout or
record contract changes ([05a]; [r8] "Other checks").

## 11. Service limits

Captured by the orchestrator on 2026-11-12 through the `aws-docs` MCP server ([limits]). Values the loader
relies on:

| Service | Limit | Value | URL |
|---|---|---|---|
| S3 Vectors | Dimension | 1 to 4,096 | https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-limitations.html |
| S3 Vectors | Total metadata per vector | up to 40 KB | same |
| S3 Vectors | Metadata keys per vector | up to 50 | same |
| S3 Vectors | Filterable metadata per vector | up to 2 KB | same |
| S3 Vectors | Non-filterable metadata keys per index | up to 10 | same |
| S3 Vectors | Vectors per PutVectors / DeleteVectors call | up to 500 | same |
| S3 Vectors | Vectors per GetVectors call | up to 100 | same |
| S3 Vectors | Request payload | up to 20 MiB | same |
| S3 Vectors | PutVectors + DeleteVectors requests per second per index | up to 1,000 | same |
| S3 Vectors | Vectors inserted + deleted per second per index | up to 2,500 | same |
| S3 Vectors | ListVectors page | up to 1,000; up to 16 parallel segments | same |
| S3 Vectors | Non-filterable choice | fixed at index creation; names at most 63 characters | https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-metadata-filtering.html |
| S3 Vectors | Distance metric | cosine or euclidean, set at creation, immutable | https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-create-index.html (from a search summary, addendum 4) |
| Neptune | Load modes | RESUME, NEW, AUTO (default AUTO) | https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-load.html |
| Neptune | Queued load jobs | up to 64 with `queueRequest` TRUE | same |
| Neptune | Duplicate IDs in openCypher data | same node ID merged, one property value chosen non-deterministically; same relationship ID loads one, chosen non-deterministically | same |
| Neptune | openCypher CSV format | RFC 4180, UTF-8; `:ID`, `:LABEL`, `:START_ID`, `:END_ID`, `:TYPE`; header names without space, comma, CR or LF | https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-opencypher.html |
| Neptune | Line endings | `\n` or `\r\n` (stated on the Gremlin CSV page; partly evidenced for openCypher) | https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-gremlin.html |
| DynamoDB | BatchWriteItem | 1 to 25 requests, at most 16 MB; no condition expression | https://docs.aws.amazon.com/amazondynamodb/latest/APIReference/API_BatchWriteItem.html |
| DynamoDB | BatchGetItem | at most 100 items, at most 16 MB | https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/Constraints.html |
| DynamoDB | Item size | at most 400 KB | same |
| DynamoDB | Key values | partition key 1 to 2048 bytes; sort key 1 to 1024 bytes | same |
| DynamoDB | Query and Scan | at most 1 MB per call | same |
| DynamoDB | On-demand table throughput (default) | 40,000 read and 40,000 write request units (adjustable) | https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/ServiceQuotas.html |
| DynamoDB | TTL | Number in epoch seconds; deletion typically within a few days | https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/TTL.html |

Part A marked the DynamoDB Constraints values UNVERIFIED-HERE in code because storage-engineer could not fetch
the page; the orchestrator confirmed them in [limits] addendum 3, and repair 03 removed the markers and added the
16 MB BatchGet and BatchWrite limits ([05a] RISKS; [s03] "DynamoDB UNVERIFIED-HERE markers removed").

Still unverified against live AWS: S3 Vectors key character rules ([05a] RISKS); the conservative reading of
Neptune RESUME (files added later are not picked up) ([s03] RISKS); and whether Neptune runs queued loads first in,
first out ([r12] finding 2). The loader no longer uses AUTO, so Part A's open question about AUTO and added files
no longer applies (section 5.2).

Phase 11 (P11-REPAIR-06): the Neptune load listing (`GET /loader`) that `storageApi` now models as
`GraphBulkLoader.listLoads` uses `ServiceLimits.NeptuneLoadListMax` = 100 ([svclimits] line 99). The orchestrator's
AWS-docs check confirmed the `limit` range 1 to 100 (default 100), `overallStatus.fullUri` as the load's source and
the order of queued loads (most recent first); it did NOT confirm the order of loads that are not queued, which the
reconcile rule relies on. That stays open (section 5.3.1; [p11s06] orchestrator check).

## 12. Cleanup procedures (human only)

None has been run. Each needs human approval and runs through `infra-engineer` scripts or
`incident-responder` ([05a] "Cleanup"). The storage ports have no delete operation ([r8] "Other checks").
Data destruction is always a human decision ([agents], Escalation rules).

| Target | Procedure |
|---|---|
| Neptune staging | Remove old `graph/neptune-load/<run>/<kind>/<tag>/` folders after the run is COMPLETED ([s03] README fields "Cleanup"); they accumulate otherwise ([r11] N7) |
| DynamoDB loader items | Remove an old run's items: scan on `runId` plus BatchWriteItem deletes (a full-table Scan, [r8] finding 12) ([05a]) |
| S3 Vectors | Remove an old run's vectors: ListVectors and DeleteVectors (at most 500 per call), keys starting `<run>/` ([05a]) |
| Semantic context | Remove `semantic-context/<index>/<run>/` ([05a]) |
| Embedding reuse store (Phase 8) | `curated/embeddings/` has no TTL and is not scoped to a run, so it grows. Removing old models' or unused embeddings is a human action. A corrupted object (EMBEDDING_CACHE_INVALID) is never replaced by the loader; a human inspects and removes it ([p8s01] RISKS; [cache]) |
| RunLedger `vector-batch#<id>` rows (Phase 8) | One row per batch per run, kept with the run's ledger; no procedure is given in the evidence ([p8s01]) |
| reports/ and logs/ | Retention through Terraform lifecycle rules ([05a]) |
| QuerySession, EntityLinkCache | Expire by TTL (section 6.3 caveat) ([05a]) |
| Stale Neptune elements | Destructive repair, human only (section 5.4) ([05a]) |
| RunLedger after a human graph repair | Human ledger reset, because the ledger still says LOADED (residual 2C; section 5.2) ([r11]; [s04]) |
| RunLedger `content` step of a refused run | Human ledger reset is the alternative to re-running Spark under a new run ID (attempt + 1, section 9.1) after RUN_CONTENT_CHANGED ([s05] DESIGN, RISKS; [r14] finding 2) |
| RunLedger of a run written before `storage-loader/4` (no `content` step) | Before resuming such a run, a human resets or inspects its ledger, because the next pass binds whatever content it brings (section 9.1). None exists outside tests today ([r14] finding 1) |

## 13. Not done yet

### 13.1 Open items

| Item | Status | Source |
|---|---|---|
| Part B: AWS SDK adapters (`s3`, `dynamodb`, `s3vectors`, `neptunedata`, SDK 2.57.4 chosen by the human) | Not started and not authorized. Needs P7-WO-03 and P7-WO-04, which need the four human-written records `docs/agent-runs/phase-07/human-gate-library-awsSdk-{s3,dynamodb,s3vectors,neptunedata}.md`; status NOT YET WRITTEN, and none of the four files exists | [assign]; [run-status] "Approval records needed"; [s04] MANUAL ACTION REQUIRED; `ls` in section 15 |
| Bounded AWS integration suite | **NOT WRITTEN** and **NOT RUN**. The human chose "Write now, run later (Recommended)" (tagged `aws`, explicit opt-in profile, excluded from `sbt check`), but writing it is Part B, which is blocked on the four approval records above; none exists. Live AWS work is deferred by the human to Phase 11. Round 15: "no suite exists"; [run-status] carries the correction of an earlier "written, tagged `aws`" line ([r15] finding 4) | [run-status] "Scope applied"; [r15] finding 4 and gate table; [wo05] Part B item 6; [s04] BLOCKED-ON EVIDENCE; [s06b] BLOCKED-ON EVIDENCE |
| Bounded load test | Not run (no approved AWS environment, no cost approval) | [s03] and [s04] BLOCKED-ON EVIDENCE |
| Read-only runtime graph credentials | Not done: Part B adapter plus the Terraform read-only runtime graph role. Parameterized read-only queries exist in the port (section 5.7) | [graph]; [wo05] Part B item 5; [05a] BLOCKED-ON OWNER |
| Conditions before Part B and any live load (round 12) | Open: finding 1 (count the worst retried-call path, up to 8 calls plus latency, or cap the retry policy relative to `leaseSeconds`); finding 2 (qualify the "a load never reverts newer values" wording; after each submit re-read the graph-writer item and cancel if the holder changed; verify Neptune loader-queue FIFO in the bounded suite); finding 3 (state the unique-`loaderId` precondition; the composition root appends a random nonce). Also wording items: findings 4 and 7 | [r12] findings 1 to 4, 7; [wo05] "Conditions before Part B" |
| Condition before the Bedrock adapter: vector-batch time bound (P8-WO-05 round 1 finding 1, LOW, owner storage-engineer) | Open. `vectorBatchGapMillis` counts the 200 ms call allowance once per retried call, but `Retry.runWith` can make up to 5 attempts per call, and no port has a timeout. At the defaults the computed 483.9 s is really up to 697.5 s, still under the 900 s lease (section 7.5). Fix: multiply the call time by `maxAttempts`, and give the adapter a per-call timeout no longer than that allowance. This is the same kind of issue as round 12 finding 1 in the row above | [p8r1] finding 1; [model] lines 575 to 595 |
| Condition before the Bedrock adapter: unchanged keys still reach the embedder (P8-WO-05 round 1 finding 2, LOW, owner storage-engineer) | Open. `VectorBatches.process` drops only refused keys and never checks `look.holds`. A resume after a crash between PutVectors and COMPLETED, or after reuse objects were deleted, calls the embedder for vectors that will not be written (Bedrock cost). With a model that is not bit-for-bit deterministic, the new reuse object can differ from the stored vector. Fix: skip embedding for units where `look.holds` is true | [p8r1] finding 2; [vbatch] lines 149 to 191 |
| Full-scale memory condition | Open: whole-run memory is unbounded beyond the per-file cap (section 8); streaming or set-based checks before full scale. Spark's job-12 author-position shuffle must be narrowed before full scale (round 10 finding 2) | [s03] finding 6; [s04]; [wo05]; [r10] |
| No active run in Phase 7 | Phase 7 history: without an embedder vectors were DEFERRED, so no run reached COMPLETED and the active pointer was never written. Phase 8: with an embedder supplied a run can reach COMPLETED (tests with stand-in embedders do). No production embedder or composition exists yet, so no real run is active (section 5.5) | [r12] finding 6; [r11] N1; [loader]; [p8spec]; [p8-status] |
| Terraform | Buckets (including reports and logs), tables, vector bucket and 5 indexes (with the `embeddingModel` filterable key), Neptune loader role, read-only runtime graph role: routed to `infra-engineer`, Phase 12; no Terraform in Phase 7 scope | [05a] and [s03] BLOCKED-ON OWNER; [run-status] "Scope applied" |
| Repair runbook (ledger reset after a human graph repair, or after RUN_CONTENT_CHANGED; reset or inspection of a pre-`storage-loader/4` ledger before resuming it) | Not written; no runbook under `docs/` | [r11] "R8 F2"; [s04] LOW notes; [s05] RISKS; [r14] finding 1 |
| Pre-`storage-loader/4` run ledgers (no `content` step) | Open, LOW: the next pass binds whatever content it brings, so a human resets or inspects such a ledger before resuming the run (sections 9.1, 12). Impact today none: no pre-`/4` ledger exists outside tests. Owners named by the reviewer: storage-engineer and documentation-engineer | [r14] finding 1 |
| Condition before Part B: P7-WO-06b-1 (LOW, owner storage-engineer) | Open. After a loader's run lease expires mid-entry and another loader takes over and completes the run, the late loader still stores its own load-report object saying "status COMPLETED", while its own result is PARTIAL with LEASE_LOST, because `register` runs without a lease renewal ([s06b] RISKS, which cites `RunLoader.scala` around lines 1250 to 1254). In the observed ordering that report is unreferenced (2 load-report objects; registry, active pointer, items and vectors correct, [s06b] RISKS). In a narrow ordering (the late loader reaches `register` before the taker) that report becomes the registry record while the taker activates with its own report reference, so the registry and the active pointer name different reports: a provenance error; the data stays correct (by code reading, [r15] finding 2, which cites `RunLoader.scala` lines 1251 to 1260; [wo05]). Fix: renew the run lease (or re-read the run step) before `register`, and stop on LEASE_LOST; this covers both orderings ([s06b] BLOCKED-ON OWNER; [r15] finding 2; [wo05]). Routed together with test-engineer: a regression test for the taker-paused-before-register ordering, and [r15] finding 1 (`registryNamesTaker` must assert the named report is the taker's) ([wo05]; [r15] finding 1). Reproduce: `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.storage.P7LoaderContentionSpec -- *mid-entry*"` ([s06b]; not replayed, no sbt in this pass) | [s06b] RISKS, BLOCKED-ON OWNER; [r15] findings 1 and 2; [wo05] "Conditions before Part B" |
| Condition before Part B: BatchWriteItem limit (round 13 finding 7, LOW) | Open. BatchWriteItem silently overwrites an item that another writer stored between BatchGetItem and the write; "never overwritten" rests on the run lease (section 6.2). Re-check against real DynamoDB in the bounded suite. Any conditional-write fix must be routed together with test-engineer: `P7LoaderContentionSpec` pins the current overwrite as expected behaviour (killed by mutation B2a, a conditional write), so a storage-only fix would turn the adversarial suite red in a check storage-engineer cannot repair ([r15] finding 3; [wo05]) | [s06b] RISKS "DOCUMENTED LIMIT", P7LoaderContentionSpec; [r15] finding 3; [wo05] "Conditions before Part B"; [r13] finding 7; [limits] |
| test-engineer step 2 | Done (STATUS DONE); round 15 APPROVE, round 13 findings 1, 2, 3, 4, 5, 7 and all NITs closed ([r15]). `.fail` removed from the D1 test (REFUSED RUN_CONTENT_CHANGED); the DynamoDB same-run test rewritten (REFUSED RUN_CONTENT_CHANGED); round 13 findings 1, 2, 3 and 5 tests and NITs added; adversarial 959 to 969, none removed; test-side mutation round B "Failed: Total 57, Failed 12" (12 expected), every revert matching its baseline (39/39); production sources unchanged (167/167) | [s06b] TEST RESULTS, COMMANDS RUN, VALIDATION RESULTS, orchestrator checks; [r15] |
| Combined-tree `sbt check` (P7-WO-08 gate run) | **PASSED**; round 15: "a full passing combined-tree `sbt check`, started after the last edit" ([r15]). `sbt -batch check` after the last edit: `[success] Total time: 910 s (0:15:10.0)`, `Recorded passing gate`, `SBT_CHECK_EXIT=0`, 0 `[error]` lines; 0 Scala files newer than `sbt-check.started` (2026-11-12T16:36:57Z); storage sources equal the repair 05 baseline-2 (0 not OK). Totals in section 14 | [s06b] orchestrator checks, TEST RESULTS; [v06b] lines 1443 to 1465; [r15] Checks "Gate (P7-WO-08)" |
| Repair 05 re-review | Done: round 14, APPROVE (storage side). C1 closed by the orchestrator (39 OK, 0 not OK); C2 closed (step 2 DONE; P7-WO-08 `SBT_CHECK_EXIT=0`; recorded closed by round 15) | [s05] NEXT GATE; [r14]; [s06b]; [v06b]; [r15] |
| Review round 15 (step 2 tests and the gate run; final) | Done: "**VERDICT: APPROVE.** Nothing HIGH or MEDIUM"; findings 1 to 4 LOW, recorded as conditions before Part B (rows above); findings 5 to 7 INFO (finding 6 routed this update of `docs/storage.md`) | [r15] |
| Phase 7 human gate | Not decided | [s04] NEXT GATE; [s05] NEXT GATE; [s06b] NEXT GATE |
| Phase 8: passing `sbt check` | **Passed on the current tree.** The P8-WO-01 run ended `SBT_CHECK_EXIT=1`: one Spark test, `ExportSpec` "end to end on the minimized real copy", timed out at 33.626 s against 30 s; storageApi 25/25, storage 163/163 and adversarial 969/969 passed. Spark repair 01 set a 300 s timeout (6/6 alone). Later runs: P8-WO-02 `SBT_CHECK_EXIT=0`; P8-WO-03a `EXIT=0`; P8-WO-03 `SBT_CHECK_EXIT=1` (the 2 rag DEFECT tests, fixed by rag repair 02); repair 03 `SBT_CHECK_EXIT=1` (only adversarial G2d, which pinned the old cost behaviour; updated by test repair 04). **Gate run of record:** P8-REPAIR-04, `[success] Total time: 929 s`, `SBT_CHECK_EXIT=0`, storageApi 25/25, storage 168/168, adversarial 1019/1019, on the combined uncommitted tree | [p8v01] lines 1201, 1481 to 1492; [p8s01] TEST RESULTS; [p8rep01] TEST RESULTS; [p8v02] lines 1511 to 1534; [p8v03a] lines 1511 to 1536; [p8t03] TEST RESULTS; [p8rp03] TEST RESULTS; [p8v04] lines 1533 to 1556 |
| Phase 8: live AWS ingestion of at least 10,000 vectors and the bounded AWS load test | **NOT RUN.** Human decision "Local now, live later": the course item is NOT MET. No AWS SDK adapters (Part B deferred), and no AWS resources before Terraform | [p8-status] first decision, "Scope applied"; [p8s01] RISKS, BLOCKED-ON EVIDENCE |
| Phase 8: production embedder and renderer | Not in storage. rag-engineer implemented both ports in P8-WO-02 for local use only: `TemplateRenderer` and the lexical `LocalHashEmbedder` (`local.scholarchain-feature-hash-v1`). The Titan target is registered but not implemented, and `embedderFor` refuses it. The Bedrock call is not written until a human approves the Bedrock runtime SDK library. The production job that wires them comes later. P8-WO-03 wires both into this loader in tests (50 adversarial tests, all passing in [p8v04]). The composition root must always pass rag's renderer, because the loader accepts `renderer = None` (observation G3i) | [p8-status]; [p8-assign] P8-WO-02, P8-WO-03; [p8r02] VALIDATION RESULTS; [p8t03]; [`embeddings.md`](embeddings.md) sections 11 and 14 |
| Phase 8: loader role permission on `curated/embeddings/` | Routed to `infra-engineer` (Phase 12): `s3:GetObject` and `s3:PutObject`. The vector indexes need no change. **Condition (round 1 finding 8, LOW):** write access to `curated/embeddings/` is limited to the loader role, because reuse-cache integrity rests on bucket access alone (the object's sha256 comes from the same writer) | [p8s01] BLOCKED-ON OWNER; [p8r1] finding 8 |
| Phase 8: embedding reuse store growth | Open, by design: no TTL and not scoped to a run, so the store grows. Cleanup is a human action (section 12) | [p8s01] RISKS |
| Phase 8: renderer determinism | A contract the code does not enforce. A non-deterministic renderer gets new batch IDs every pass and ends FAILED (safe, but the run never completes) | [p8s01] RISKS |
| Phase 8: PutVectors call count | Calls are split per batch per index: 2,004 calls of at most 10 vectors for 20,000 synthetic vectors. Relevant to live throughput | [p8s01] RISKS; [p8ev] |
| Phase 8: wording of the no-embedder detail | **Fixed in repair 03.** The DEFERRED detail now reads "no embedder given: an S3_VECTORS load needs LoadInputs.embedder" ([loader] line 411; [p8rp03] gives line 413, the end of the same `Right(...)`). The "transient" label on the injected `EmbedError.Unavailable` evidence line is corrected too ([`embeddings.md`](embeddings.md) section 5.3) | [p8rp03] FILES MODIFIED; [loader] |
| Phase 8: embedder or renderer throw escaping the load (P8-WO-03 G7f) | **Fixed in repair 03:** a non-fatal throw becomes EMBEDDING_FAILED or RENDER_FAILED, and the lease is not left held (section 7.4). Still escaping, by design: fatal errors and throws from the other ports, pinned by `P7LoaderContentionSpec`. The future Bedrock adapter must wrap every SDK exception | [p8rp03]; [p8tt04] lines 38 to 41; [p8t03] RISKS |
| Phase 8: embedder calls for keys that are then refused (P8-WO-03 G1b) | **Fixed in repair 03:** the GetVectors conflict check runs before the embedder; G1b went from 357 calls to 1 (section 7.5) | [p8tt03] line 54; [p8tt04] line 48; [p8rp03] |
| Phase 8: review | **Code and build: done.** P8-WO-05 round 1 reviewed P8-WO-01 to P8-REPAIR-04: "**Verdict: APPROVE**". Findings 1 to 10 are LOW or INFO conditions, and the storage ones are rows in this table. **Docs:** round 2 asked for changes; this revision applies them, and a re-review of the changed lines is pending | [p8r1]; [p8r2] |
| Phase 11: Neptune listing order for loads that are not queued (P11-R1-07 follow-up) | Open, for the live adapter (Phase 12 or later). The reconcile rule assumes `listLoads` is most recent first; AWS documentation confirms that only for queued loads (section 5.3.1) | [p11s06] orchestrator check, ASSUMPTIONS 1, BLOCKED-ON EVIDENCE; [p11-status] P11-REPAIR-06 row |
| Phase 11: observation test P11-15c (test-engineer) | **Closed by test-engineer's P11-REPAIR-08** (docs review P11-D1-03). History: on the P11-REPAIR-06 tree its lossy wrapper forwarded only `submit` and `status`, so the accepted ID could not be found and the run stayed PARTIAL (expected COMPLETED, obtained PARTIAL). Now `LossyBulkLoader(inner, listing)` forwards `listLoads` when `listing` is true; 15c asserts COMPLETED, two submits, one per folder, and no orphaned load, and the new 15c' (no listing) asserts PARTIAL with one submit and the `SUBMIT_UNKNOWN` step (section 5.3.1, residual risks). `P11FaultSpec` "0 failed, 0 ignored, 14 total" in P11-WO-05 | [p11s06] WHAT 15c PRINTS NOW, BLOCKED-ON OWNER 1; [p11g06] lines 324 and 419; [p11fault] lines 130 to 213; [p11wo05] line 1660; [p11drev1] P11-D1-03 |
| Phase 11: re-review of P11-R1-07 and a bounded load test | Re-review of P11-R1-07 **done**: code review round 2, "CLOSED, residual R2-01" (docs review P11-D1-06). Re-review of P11-R2-01 at `storage-loader/8` **done**: code review round 3, "CLOSED, with residuals", with new findings P11-R3-01 and -02 (P11-REPAIR-DOCS-6). **Pending**: the `code-reviewer` re-review of P11-R3-01 and -02 at `storage-loader/9` (P11-REPAIR-22); no bounded load test (no live adapter, no approved environment, no AWS call) | [p11s06] NEXT GATE, BLOCKED-ON EVIDENCE; [p11rv2] closure table, row R1-07; [p11rv3] closure table, row R2-01; [p11s22] NEXT GATE |
| Phase 11: late loads after the final listing and FAILED late loads (`storage-loader/8`; unchanged in `/9`) | Open. Windows (a) to (c) remain (section 5.3.1, "Late acceptance"); the real registration delay and the listing order need a Phase 12 live check. Whether a FAILED late load may let a run end COMPLETED is a design choice for the human | [p11s20] REMAINING WINDOW, ASSUMPTIONS 2, MANUAL ACTION REQUIRED, BLOCKED-ON EVIDENCE; [p11s22] RISKS 3 |
| Phase 11: a load accepted directly mislabelled as a late load (`storage-loader/9`, P11-REPAIR-22 RISKS 2; added by P11-REPAIR-DOCS-6) | **Fixed in Phase 13b by P13B-B4 (`storage-loader/10`)**, with the `SubmitAttemptRecord` schema change: the directly returned load ID is written into the open NOT_ACCEPTED attempts' `acceptedAfter`; P13B-B4-REPAIR-01 (review P13B-R4-04) closed the window in which that note write could fail, with `noteHeld()` before any listing is scanned (section 16.2). History: Open, MINOR, a human gate item: accept as residual, or a `SubmitAttemptRecord` schema change in a new work order. No wrong adoption by code reading (section 5.3.1, "Late acceptance", Risk 2) | [p13b4] ASSUMPTIONS 1 and COMMANDS RUN 1; [p13b4r1] P13B-R4-04; [p11s22] RISKS 2, MANUAL ACTION REQUIRED; [p11probe22] line 10; [p11-status] P11-REPAIR-22 row |
| Phase 13b: rollback of the batch image across `storage-loader/10` (review P13B-R4-05) | Open, LOW, documented (section 16.3): a pre-`/10` loader cannot read a `/10` attempt record, so a rollback across `/10` blocks every loader run with open Neptune attempts, failing closed | [p13brv4] P13B-R4-05; [scriptsreadme] `rollback.sh`, "Loader rule across a rollback" |
| Phase 13b: bounded load test against real AWS | Not run: Part B is $0 with no AWS call; the storage gate's bounded load test needs Phase 14 | [p13b4] NEXT GATE; [p13b4r1] VALIDATION RESULTS |

### 13.2 Course Phase 7 gate items: final table of round 15

Quoted from [r15] "Final README Phase 7 gate table" (evidence column condensed to its sources). This is the
reviewer's judgment, not a gate decision; the human decides the Phase 7 gate.

| Gate item | Status (round 15) | Evidence named by round 15 |
|---|---|---|
| Long text is not stuffed into vector metadata | PASS (fakes) | `P7VectorMetadataSpec`; mutation B2d |
| Neptune graph identifiers match Spark output identifiers | PASS (fakes, real Spark export) | `P7ExportToLoaderSpec` |
| COAUTHORED_WITH edges can be traced to supporting work evidence | PASS (fakes) | `P7ExportToLoaderSpec`; same-run split refused |
| DynamoDB keys support stated access patterns | PASS | round 12; storage sources unchanged since baseline-2 |
| Loaders are idempotent | PASS locally | `P7ExportToLoaderSpec` 3a/3b, contention suite, gate log; open before Part B: P7-WO-06b-1, BatchWriteItem limit, live Neptune RESUME and queue order |
| AWS integration tests are bounded and separately enabled | **NOT MET** | Part B not authorized; the four `human-gate-library-awsSdk-{s3,dynamodb,s3vectors,neptunedata}.md` records do not exist; no suite written; bounded suite not run |
| The reviewer approves schema and failure-handling behavior | PARTIAL | Part A approved (rounds 12, 14, 15) with the conditions in [wo05]; Part B adapters do not exist |
| Work order: "Run sbt check and the bounded storage integration suite" | sbt check PASS; suite NOT RUN | [v06b] lines 1443 to 1465 |

So every Part A item is PASS (the first five rows, and `sbt check` PASS); the reviewer row is PARTIAL only because
the Part B adapters do not exist, with Part A approved; the AWS integration row is NOT MET because Part B is not
authorized and the four approval records do not exist; the bounded storage integration suite is NOT WRITTEN and NOT
RUN ([r15]; [run-status] "Scope applied"; `ls` in section 15).

History: round 12 judged the same items earlier ([r12] gate table: the first five PASS, the AWS row NOT MET, the
reviewer row "PASS for Part A with conditions (findings 1-3); PARTIAL overall"). Round 13 then found that a
same-run-ID re-run with changed content could break "COAUTHORED_WITH traces to works" and partly write a changed
DynamoDB table ([r13] findings 1 and 2); repair 05 fixed it (section 9.1), round 14 approved the fix on the storage
side ([r14]), and round 15 re-judged the table after the P7-WO-08 gate run ([r15]).

## 14. Reproduction

Commands as given in the reports. **Not replayed by `documentation-engineer`**: the work order forbids sbt
runs in this pass.

Phase 8 (P8-WO-01, [p8s01] COMMANDS RUN; [p8rep01] COMMANDS RUN; repair 03 and 04, [p8rp03] and [p8rp04] COMMANDS
RUN). `P8_EVIDENCE_DIR` makes `Phase8IngestionSpec`
write the synthetic input and the `P8-EVIDENCE` lines into that folder ([p8spec] object comment):

```bash
# storage-api and storage tests with the Phase 8 evidence written out
# ([p8st]: storageApi 25/25, storage 163/163)
P8_EVIDENCE_DIR=modules/storage/target/p8-wo-01 \
  sbt -batch storageApi/scalafmtAll storage/scalafmtAll storageApi/test storage/test

# Spark repair 01 check ([p8rep01]: 6/6, exit 0)
sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.ExportSpec"

# storage after repair 03 ([p8st03]: storageApi 25/25, storage 168/168)
sbt -batch storageApi/test storage/test

# the cross-module gate tests and the contention suite (repair 04, [p8tt04]: 66/66)
sbt -batch "adversarial/testOnly org.scholarchain.adversarial.embedding.* org.scholarchain.adversarial.storage.P7LoaderContentionSpec"

# the repository definition of done (gate run of record: SBT_CHECK_EXIT=0, [p8v04])
sbt -batch check
```

Phase 7 commands:

```bash
# storage-api and storage tests ([s05]: test-4 exit 0, storageApi 17/17, storage 143/143, 0 warnings)
sbt -batch storageApi/test storage/test

# the repository definition of done (P7-WO-08 gate run, [s06b]: SBT_CHECK_EXIT=0;
# log in verification/p7-wo-06b/sbt-check.log, [v06b])
sbt -batch check
```

Recorded results of the P7-WO-08 combined-tree gate run, **PASSED** ([s06b] TEST RESULTS and orchestrator checks;
[v06b] lines 1443 to 1465; the sbt start-up and `VersionLedgerSpec` progress lines (1451 to 1456, 1458 to 1463) are
left out; 0 lines start with `[error]`, re-counted in section 15). The run started
at 2026-11-12T16:36:57Z (`sbt-check.started`), after test-engineer's last edit:

```text
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 17, Failed 0, Errors 0, Passed 17
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 143, Failed 0, Errors 0, Passed 143
[info] Passed: Total 969, Failed 0, Errors 0, Passed 969
[success] Total time: 910 s (0:15:10.0), completed Nov 12, 2026, 10:52:12 AM
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Recorded passing gate: .claude/.last-test-run
SBT_CHECK_EXIT=0
```

The `Recorded passing gate` line is shortened here: the log gives the absolute path to `.claude/.last-test-run`.
The aggregate lines do not name their module. **Derived** in section 15 by summing the per-spec "finished: ... N total"
lines of [v06b] by package: core 867, storage-api 17, hadoop 292, entity-resolution 682 (the skipped test is
`org.scholarchain.entityresolution.review.QueueSplitSpec`, [v06b] line 340), spark 88, storage 143, adversarial 969
(includes `org.scholarchain.hadoop.adversarial.DefectsSpec`), and meta-build 88 (`VersionLedgerSpec`). Each test
package matches its module directory.

Earlier recorded results after repair 05 (history; [s05] TEST RESULTS; [v05] lines 1463 to 1474; orchestrator
checks in [s05]: 5 `[error]` lines, 0 `[warn]` lines, `SBT_CHECK_EXIT=1`, as predicted). Storage was 143/143 and
every module suite passed; the adversarial suite had 2 failures in `P7ExportToLoaderSpec`, both expected and both
closed by test-engineer's step 2 (section 9.1, "Cross-module status"). That run was **not** a passing gate.

```text
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 143, Failed 0, Errors 0, Passed 143
[info] Passed: Total 17, Failed 0, Errors 0, Passed 17
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[error] Failed: Total 959, Failed 2, Errors 0, Passed 957
[error] Failed tests:
[error]   org.scholarchain.adversarial.storage.P7ExportToLoaderSpec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 925 s (0:15:25.0), completed Nov 12, 2026, 10:03:16 AM
SBT_CHECK_EXIT=1
```

Earlier recorded results, after repair 04 (history; [s04] TEST RESULTS; orchestrator checks in [s04]: 0 `[error]`
lines, 0 `[warn]` lines, `[success] Total time: 867 s`, `SBT_CHECK_EXIT=0`):

```text
[info] Passed: Total 17, Failed 0, Errors 0, Passed 17
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 130, Failed 0, Errors 0, Passed 130
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 912, Failed 0, Errors 0, Passed 912
[success] Total time: 867 s (0:14:27.0), completed Nov 12, 2026, 8:13:05 AM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
```

Test counts: storageApi 13 (Part A) to 16 (repair 03) to 17 (repair 04 and repair 05); storage 68 to 111 to 130 to
143 (repair 05) ([s03]; [s04]; [s05]). Mutations: repair 03, 31 killed across rounds A to D ([s03]); repair 04, 7/7
in round A, 6 of 7 in round B (M8 was broken and disclosed), 6/6 in round C including the corrected M8 ([s04]; [r12]
"M8 disclosure honest"); repair 05, M1 to M10 each `SBT_EXIT=1` with every revert matching its baseline (M1 and M2
on the superseded design) ([s05] COMMANDS RUN, VALIDATION RESULTS). The repair 04 gate predates build-engineer's
parallel edit; the combined tree needed a fresh `sbt check` ([r12] "Gate evidence"), which the P7-WO-08 gate run
supplied (`SBT_CHECK_EXIT=0`, [v06b]). Storage test count is unchanged by step 2 (143), and storage sources equal
the repair 05 baseline-2 ([s06b] orchestrator checks); test-engineer's step 2 changed only test sources under
`tests/adversarial/**` ([s06b] FILES MODIFIED).

## 15. Read-only checks replayed by `documentation-engineer`

Replayed on 2026-11-12 from the repository root. Outputs matched the cited reports.

Load manifest summary ([lm]); matches [02b] and the [02] orchestrator check (8 target-format groups, 79
entries), and the record counts in section 3.1:

```bash
jq -r '.runId, .graphPolicyVersion, (.entries|length), .provenance.sourceVersion' \
  docs/agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_load-manifest.json
# run-9e35908d2405e70f02d7e11b7fb56137
# coauthor-v1
# 79
# snapshot-2026-11-05
jq -r '.entries | group_by(.target + " " + .format) | map("\(.[0].target) \(.[0].format) \(length)") | .[]' \
  docs/agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_load-manifest.json
# DYNAMODB JSON_LINES 11 / DYNAMODB PARQUET 11 / NEPTUNE CSV 10 / NEPTUNE PARQUET 10
# S3 JSON_LINES 3 / S3 PARQUET 32 / S3_VECTORS JSON_LINES 1 / S3_VECTORS PARQUET 1
```

DynamoDB JSON-lines entries and their record-count sum (the **derived** 1,996 in section 6.2):

```bash
jq -r '[.entries[] | select(.target=="DYNAMODB" and .format=="JSON_LINES")] | "\(length) \(map(.recordCount)|add)"' \
  docs/agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_load-manifest.json
# 11 1996
```

Run manifest invariant failures, and the Work-position phrase the loader requires (section 5.6); matches [02b]
("invariantFailures []", 109 invariants):

```bash
jq -r '.invariantFailures, .runId, (.invariantsChecked|length)' \
  docs/agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_run-manifest.json
# []
# run-9e35908d2405e70f02d7e11b7fb56137
# 109
jq -r '.invariantsChecked[]' \
  docs/agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_run-manifest.json \
  | grep -c "Work position carries externalIds(source) == sourceAuthorId"
# 1
```

Load manifest hashes; match the prefixes in [02b] (new `ddf45938...`, repair-02 `50077363...`):

```bash
shasum -a 256 docs/agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_load-manifest.json \
  docs/agent-runs/phase-07/verification/p7-wo-02-r2/sample-run-manifests/_load-manifest.json
# ddf45938c772cf68139bb7c5ba7d6d9ff3ff661ede00d1733f97493c42a1a678  .../p7-wo-02b/...
# 500773632bf0e843ec853f0750190aea3a31fe23c0b500ffb9799d9d94aced76  .../p7-wo-02-r2/...
```

Storage test fixture: file count and manifest hashes; match [s03] "Fixtures" and `SOURCE.txt`:

```bash
F=modules/storage/src/test/resources/fixtures/p7-wo-02b/run-9e35908d2405e70f02d7e11b7fb56137
find "$F" -type f | wc -l
# 46
shasum -a 256 "$F/_load-manifest.json" "$F/_run-manifest.json"
# ddf45938c772cf68139bb7c5ba7d6d9ff3ff661ede00d1733f97493c42a1a678  .../_load-manifest.json
# f0fb67b65732883347237421895c09ce38d1dbd17c9b5b07f270afd4294a1d96  .../_run-manifest.json
```

CSV headers and directory markers. All ten headers equal section 3.3 in both the fixture and the gitignored Spark
sample output (the second works only where that run exists). The Spark AFFILIATED_WITH directory holds
`_SUCCESS`, `._SUCCESS.crc`, `.part-00000.csv.crc` and `part-00000.csv`; the fixture holds `_SUCCESS` and
`part-00000.csv` only, because sbt's resource copy leaves out hidden files (`SOURCE.txt`):

```bash
for base in modules/storage/src/test/resources/fixtures/p7-wo-02b/run-9e35908d2405e70f02d7e11b7fb56137 \
            modules/spark/target/p7-wo-02b/sample-run/run-9e35908d2405e70f02d7e11b7fb56137; do
  for d in Researcher Work Venue Institution Topic AUTHORED PUBLISHED_IN COAUTHORED_WITH HAS_TOPIC AFFILIATED_WITH; do
    printf '%s\t' "$d"; head -1 "$base/neptune/$d/part-00000.csv"; done
  ls -a "$base/neptune/AFFILIATED_WITH"
done
```

Approval records for Part B (section 13.1); none exists:

```bash
ls docs/agent-runs/phase-07/ | grep -c '^human-gate-library-awsSdk'
# 0
```

Repair 05 recorded totals (section 14) and rule version (section 5.1); match [s05] TEST RESULTS and DESIGN:

```bash
grep -n "Passed: Total\|Failed: Total\|SBT_CHECK_EXIT" \
  docs/agent-runs/phase-07/verification/p7-wo-05a-r5/sbt-check.log
# 1463:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 1464:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 1465:[info] Passed: Total 143, Failed 0, Errors 0, Passed 143
# 1466:[info] Passed: Total 17, Failed 0, Errors 0, Passed 17
# 1467:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 1468:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 1469:[error] Failed: Total 959, Failed 2, Errors 0, Passed 957
# 1474:SBT_CHECK_EXIT=1
grep -n 'LoaderRuleVersion: String\|case RUN_CONTENT_CHANGED' \
  modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala
# 28:val LoaderRuleVersion: String = "storage-loader/4"
# 47:  case RUN_CONTENT_CHANGED
grep -c 'test("' modules/storage/src/test/scala/org/scholarchain/storage/load/SameRunChangeSpec.scala
# 13
```

P7-WO-08 gate run totals and exit (section 14); match [s06b] TEST RESULTS and orchestrator checks:

```bash
L=docs/agent-runs/phase-07/verification/p7-wo-06b/sbt-check.log
grep -n 'Passed: Total\|Failed: Total\|Total time: 910\|SBT_CHECK_EXIT' "$L"
# 1443:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 1444:[info] Passed: Total 17, Failed 0, Errors 0, Passed 17
# 1445:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 1446:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 1447:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 1448:[info] Passed: Total 143, Failed 0, Errors 0, Passed 143
# 1449:[info] Passed: Total 969, Failed 0, Errors 0, Passed 969
# 1450:[success] Total time: 910 s (0:15:10.0), completed Nov 12, 2026, 10:52:12 AM
# 1457:[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
# 1465:SBT_CHECK_EXIT=0
grep -c '^\[error\]' "$L"
# 0
cat docs/agent-runs/phase-07/verification/p7-wo-06b/sbt-check.started
# 2026-11-12T16:36:57Z
```

Per-module totals (the **derived** module names in section 14): per-spec "finished" lines of [v06b], with ANSI
colour codes removed, summed by package (a package containing `adversarial` counts as the adversarial suite; an
unqualified spec name is the meta-build):

```bash
sed 's/\x1b\[[0-9;]*m//g' "$L" | grep -E '^Test run .* finished: ' \
  | sed -E 's/^Test run ([^ ]+) finished: ([0-9]+) failed, ([0-9]+) ignored, ([0-9]+) total.*/\1 \2 \4/' \
  | awk '{n=split($1,p,"."); k=(n==1)?"meta-build":p[3]; if(p[3]=="storage"&&p[4]=="api")k="storage-api";
          if(p[3]=="adversarial"||p[4]=="adversarial")k="adversarial"; t[k]+=$3; f[k]+=$2}
         END{for(k in t) print k, t[k], "failed=" f[k]}' | sort
# adversarial 969 failed=0
# core 867 failed=0
# entityresolution 682 failed=0
# hadoop 292 failed=0
# meta-build 88 failed=0
# spark 88 failed=0
# storage 143 failed=0
# storage-api 17 failed=0
sed 's/\x1b\[[0-9;]*m//g' "$L" | grep -n '^==> s '
# 340:==> s org.scholarchain.entityresolution.review.QueueSplitSpec.queue-only partition reproduces every pair ...
```

Review round 15 record ([r15], sections 13.1 and 13.2); saved by the orchestrator, and it is the latest review
record for Phase 7:

```bash
ls docs/agent-runs/phase-07/reviews/ | grep -c 'round-15'
# 1
ls docs/agent-runs/phase-07/reviews/ | tail -1
# round-15-p7-wo-06b-code-reviewer.md
grep -c 'VERDICT: APPROVE' docs/agent-runs/phase-07/reviews/round-15-p7-wo-06b-code-reviewer.md
# 1
```

Phase 8 (P8-WO-04, replayed on 2026-11-12 and again on 2026-11-13 in pass 3, from the repository root against the
uncommitted working tree; outputs matched [p8s01], [p8rp03] and the sections cited, except that [p8rp03] puts the
DEFERRED detail at line 413, where the string itself is at line 411):

```bash
V=docs/agent-runs/phase-08/verification/p8-wo-01
# rule version (sections 5.1, 10)
grep -n 'LoaderRuleVersion: String' modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala
# 34:val LoaderRuleVersion: String = "storage-loader/5"
# the evidence file holds exactly the P8-EVIDENCE lines of the storage test log
grep '^P8-EVIDENCE ' $V/storage-test.log | sed 's/^P8-EVIDENCE //' | diff - $V/p8-evidence.txt && echo identical
# identical
# P8-WO-01 gate totals and exit (section 13.1)
grep -n 'Passed: Total\|Failed: Total\|SBT_CHECK_EXIT' $V/sbt-check.log
# 1481:[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
# 1482:[error] Failed: Total 88, Failed 1, Errors 0, Passed 87
# 1485:[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
# 1486:[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# 1487:[info] Passed: Total 163, Failed 0, Errors 0, Passed 163
# 1488:[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
# 1489:[info] Passed: Total 969, Failed 0, Errors 0, Passed 969
# 1492:SBT_CHECK_EXIT=1
# the no-embedder path is still in the loader, with the repair 03 wording (sections 5.5, 13.1)
grep -n 'no embedder' modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala
# 411:                Vector(e -> "no embedder given: an S3_VECTORS load needs LoadInputs.embedder")
# EMBEDDING_INVALID and TEXT_STORE_FAILED already existed at HEAD 608973e (section 10)
git show HEAD:modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala \
  | grep -c 'EMBEDDING_INVALID extends\|TEXT_STORE_FAILED extends'
# 2
# the four new filterable keys (section 7.2)
grep -n 'str("sourceDataset"\|str("sourceVersion"\|str("templateId"\|num("templateVersion")' \
  modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/VectorIndexes.scala
# 113:    str("sourceDataset", 32),
# 114:    str("sourceVersion", 128),
# 115:    str("templateId", MaxTemplateIdBytes),
# 116:    num("templateVersion"),
# batch defaults and the per-pass limit (section 7.5)
grep -n 'vectorBatchSize: Int = \|maxVectorsPerLoad: Int = \|MaxVectorsPerLoadLimit: Int' \
  modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala
# 422:    vectorBatchSize: Int = 50,
# 423:    maxVectorsPerLoad: Int = 10000
# 573:  val MaxVectorsPerLoadLimit: Int = 1000000
# reuse format, plan version, ledger step prefix (sections 7.5, 7.6)
grep -n 'val Format\|val PlanVersion\|val VectorBatchPrefix' \
  modules/storage/src/main/scala/org/scholarchain/storage/load/{EmbeddingCache,VectorBatches,RunLedger}.scala | sort
# modules/storage/src/main/scala/org/scholarchain/storage/load/EmbeddingCache.scala:99:  val Format: String = "embedding-f32le-v1"
# modules/storage/src/main/scala/org/scholarchain/storage/load/RunLedger.scala:436:  val VectorBatchPrefix: String = "vector-batch#"
# modules/storage/src/main/scala/org/scholarchain/storage/load/VectorBatches.scala:47:  val PlanVersion: String = "vector-batch-plan-v1"
# repair 03: the guards and the early conflict check (sections 7.4, 7.5, 8)
grep -n 'case NonFatal' modules/storage/src/main/scala/org/scholarchain/storage/load/VectorLoad.scala
# 231:        case NonFatal(t) =>
# 312:          catch { case NonFatal(e) => Left(RenderError.Failed(e.toString)) }
grep -n 'val look = VectorLoad.existing\|Some(look))' \
  modules/storage/src/main/scala/org/scholarchain/storage/load/VectorBatches.scala
# 143:    val look = VectorLoad.existing(
# 200:    val w = VectorLoad.write(objects, index, candidates, runId, settings, sleeper, Some(look))
# repair 03 and 04 results (sections 7.4, 7.5, 13.1)
P=docs/agent-runs/phase-08/verification
grep -h 'Failed: Total\|Passed: Total' $P/p8-repair-03/fail-before.log $P/p8-repair-03/storage-tests-2.log
# [error] Failed: Total 7, Failed 5, Errors 0, Passed 0, Skipped 2
# [info] Passed: Total 25, Failed 0, Errors 0, Passed 25
# [info] Passed: Total 168, Failed 0, Errors 0, Passed 168
grep -n 'SBT_CHECK_EXIT\|Passed: Total 168\|Passed: Total 1019' $P/p8-repair-04/sbt-check.log
# 1537:[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
# 1540:[info] Passed: Total 1019, Failed 0, Errors 0, Passed 1019
# 1556:SBT_CHECK_EXIT=0
grep -h 'OBSERVATION G1b' $P/p8-wo-03/targeted.log $P/p8-repair-04/targeted.log | cut -c1-80 | sed 's/ *$//'
# P8-WO-03 OBSERVATION G1b: pass 2 (renderer changed) made 357 embedder calls and
# P8-WO-03 OBSERVATION G1b: pass 2 (renderer changed) made 1 embedder calls and wa
```

Phase 11 (P11-REPAIR-DOCS-2, replayed on 2026-11-15 from the repository root against the uncommitted working tree;
every command exited 0 and the outputs matched [p11s06] and section 5.3.1). P11-REPAIR-DOCS-5 replayed it again on
2026-11-16 after P11-REPAIR-17 and -20 (every command exited 0). Four expected lines changed and were re-pointed:
the rule version is now `storage-loader/8` at `LoadModel.scala` line 54 (was `storage-loader/6`, line 39),
`neptuneSubmitAttempts` is at line 371 (was 356), and the two `RunLedger.scala` lines are at 432 and 452 (were 428
and 448). Every other expected line was unchanged. The commands after the `storage-loader/7` and `/8` comment were
added in that pass; their output was compared with the expected lines and matched. P11-REPAIR-DOCS-6 replayed it on
2026-11-16 after P11-REPAIR-22 (every command exited 0). Eight expected lines changed and were re-pointed: the rule
version is now `storage-loader/9` at `LoadModel.scala` line 60 (was `/8`, line 54), `neptuneSubmitAttempts` is at
line 377 (was 371), `def scan(` in `NeptuneSubmit.scala` at line 242 (was 241), and the five `RunLoader.scala`
lines at 1103, 1342, 1589, 1658 and 1735 (were 1093, 1322, 1569, 1632 and 1709). Every other expected line was
unchanged. The commands after the `storage-loader/9` comment were added in that pass; their output was compared
with the expected lines and matched.

```bash
# rule version and report field (sections 5.1, 5.3.1, 10)
grep -n 'LoaderRuleVersion: String\|neptuneSubmitAttempts: Vector' \
  modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala
# 60:val LoaderRuleVersion: String = "storage-loader/9"
# 377:    neptuneSubmitAttempts: Vector[NeptuneSubmitAttempt] = Vector.empty
# ledger status and attempt step name (section 5.3.1)
grep -n 'val SubmitUnknown\|def neptuneSubmitStep' \
  modules/storage/src/main/scala/org/scholarchain/storage/load/RunLedger.scala
# 432:  val SubmitUnknown: String = "SUBMIT_UNKNOWN"
# 452:  def neptuneSubmitStep(kind: String, n: Int): String = f"$NeptuneSubmitPrefix$kind#$n%03d"
# the port change and the listing limit (sections 5.3.1, 11)
grep -n 'def listLoads\|source: Option\[String\] = None' \
  modules/storage-api/src/main/scala/org/scholarchain/storage/api/Graph.scala
# 145:    source: Option[String] = None
# 173:  def listLoads(limit: Int): Either[StorageError, Vector[String]] =
grep -n 'NeptuneLoadListMax: Int' modules/storage-api/src/main/scala/org/scholarchain/storage/api/ServiceLimits.scala
# 99:  val NeptuneLoadListMax: Int = 100
# repair gate totals and the fail-before run (section 5.3.1; ANSI colour codes removed)
P=docs/agent-runs/phase-11/verification/p11-repair-06
grep -n 'Passed: Total\|Failed: Total\|GATE_EXIT\|15c-mirror' $P/gate.log | sed 's/\x1b\[[0-9;]*m//g'
# 15:[info] Passed: Total 44, Failed 0, Errors 0, Passed 44
# 17:P11-REPAIR-06 15c-mirror: submits=2 folders=2 maxSubmitsPerFolder=1 loadIdsReported=2 unreportedAcceptedLoads=0
# 86:[info] Passed: Total 183, Failed 0, Errors 0, Passed 183
# 267:[info] Passed: Total 279, Failed 0, Errors 0, Passed 279
# 314:[info] Passed: Total 136, Failed 0, Errors 0, Passed 136
# 419:[error] Failed: Total 120, Failed 1, Errors 0, Passed 119
# 424:GATE_EXIT=1
grep -n 'Failed: Total' $P/before.log | sed 's/\x1b\[[0-9;]*m//g'
# 68:[error] Failed: Total 4, Failed 3, Errors 0, Passed 1
# storage-loader/7 and /8 (section 5.3.1, "Late acceptance"; added by P11-REPAIR-DOCS-5)
L=modules/storage/src/main/scala/org/scholarchain/storage/load
grep -n 'checkedThrough: Option\|def scan(\|final case class Watched' $L/NeptuneSubmit.scala
# 80:    checkedThrough: Option[Vector[String]] = None
# 213:  final case class Watched(step: String, source: String, anchors: Set[String])
# 242:  def scan(
grep -n 'def lateCheck(\|def supersededUnknown(\|def lateSweep(\|def pollLate(\|lateSweep(watch, outcomes' $L/RunLoader.scala
# 1103:    def lateCheck(
# 1342:    def supersededUnknown(e: LedgerEntry): KindOutcome = {
# 1589:    def lateSweep(watch: LateWatch, outcomes: Vector[KindOutcome]): Unit = {
# 1658:    def pollLate(id: String, n: String, r: SubmitAttemptRecord, problem: String => Unit): Unit = {
# 1735:          lateSweep(watch, outcomes.values.toVector)
Q=docs/agent-runs/phase-11/verification
grep -n 'Failed: Total' $Q/p11-repair-17/before.log | sed 's/\x1b\[[0-9;]*m//g'
# 82:[error] Failed: Total 21, Failed 5, Errors 0, Passed 16
grep -n 'Passed: Total' $Q/p11-repair-17/gate.log | sed 's/\x1b\[[0-9;]*m//g'
# 18:[info] Passed: Total 47, Failed 0, Errors 0, Passed 47
# 104:[info] Passed: Total 193, Failed 0, Errors 0, Passed 193
# 300:[info] Passed: Total 311, Failed 0, Errors 0, Passed 311
# 350:[info] Passed: Total 140, Failed 0, Errors 0, Passed 140
# 494:[info] Passed: Total 194, Failed 0, Errors 0, Passed 194
grep -n 'Failed: Total\|grid summary' $Q/p11-repair-20/before.log | sed 's/\x1b\[[0-9;]*m//g'
# 38:P11-REPAIR-20 PROVENANCE grid summary: cases=26 bad=2 casesWithLoadAfterFinalListing=21
# 143:[error] Failed: Total 28, Failed 7, Errors 0, Passed 21
grep -n 'Passed: Total\|grid summary\|R19-b1 summary' $Q/p11-repair-20/gate.log | sed 's/\x1b\[[0-9;]*m//g'
# 18:[info] Passed: Total 47, Failed 0, Errors 0, Passed 47
# 79:P11-REPAIR-20 PROVENANCE grid summary: cases=26 bad=0 casesWithLoadAfterFinalListing=18
# 142:[info] Passed: Total 207, Failed 0, Errors 0, Passed 207
# 228:P11 PROVENANCE R19-b1 summary: cases=18 casesInResidualWindow=14 residualLoadsInNoReport=13 violations=0
# 258:[info] Passed: Total 148, Failed 0, Errors 0, Passed 148
# storage-loader/9 (section 5.3.1, "Late acceptance"; added by P11-REPAIR-DOCS-6)
grep -n 'def attempts()\|known(all) ++ alsoKnown' $L/RunLoader.scala
# 802:    def attempts(): Either[String, Vector[(String, LedgerEntry, Option[SubmitAttemptRecord])]] =
# 866:        known(all) ++ alsoKnown
for f in before-fix after-targeted; do echo "$f $(grep -o 'rule=storage-loader/[0-9]*\|loadsClaimedTwice=[0-9]*' $Q/p11-repair-22/$f.plain.log | paste -sd' ' -)"; done
# before-fix rule=storage-loader/8 loadsClaimedTwice=1 rule=storage-loader/8 loadsClaimedTwice=1
# after-targeted rule=storage-loader/9 loadsClaimedTwice=0 rule=storage-loader/9 loadsClaimedTwice=0
grep -n 'Failed: Total' $Q/p11-repair-22/before-fix.plain.log
# 57:[error] Failed: Total 2, Failed 2, Errors 0, Passed 0
grep -n 'Passed: Total' $Q/p11-repair-22/after-targeted.plain.log
# 21:[info] Passed: Total 2, Failed 0, Errors 0, Passed 2
grep -n 'Passed: Total\|grid summary\|R19-b1 summary\|GATE_EXIT' $Q/p11-repair-22/gate-final.plain.log
# 18:[info] Passed: Total 47, Failed 0, Errors 0, Passed 47
# 84:P11-REPAIR-20 PROVENANCE grid summary: cases=26 bad=0 casesWithLoadAfterFinalListing=18
# 147:[info] Passed: Total 209, Failed 0, Errors 0, Passed 209
# 233:P11 PROVENANCE R19-b1 summary: cases=18 casesInResidualWindow=14 residualLoadsInNoReport=13 violations=0
# 263:[info] Passed: Total 148, Failed 0, Errors 0, Passed 148
# 265:GATE_EXIT=0
grep -c 'accepted late: found in the final load listing of the pass: load-0001; polled: Neptune FAILED' $Q/p11-repair-22/probe-direct-accept.plain.log
# 1
(cd $Q/p11-repair-22 && shasum -a 256 -c SHA256SUMS 2>/dev/null | grep -c ': OK$')
# 7
```

**Phase 13b note (P13B-B10-DOCS, 2026-11-18).** The first expected line of the block above no longer holds:
P13B-B4 raised the rule version to `storage-loader/10`, which was then at `LoadModel.scala` line 67 (historical;
since Phase 15 `LoaderRuleVersion` is `storage-loader/14`, at line 142), and
`neptuneSubmitAttempts` moved to line 384. The Phase 11 block is kept as history; the current lines are replayed in
section 16.5. The other lines of this block were not replayed in this pass.

## 16. Live AWS adapters (Phase 13b Part B)

Written by `documentation-engineer` on 2026-11-18 under work order P13B-B10-DOCS (prose only, no sbt). Sources:
storage-engineer's reports P13B-B4 ([p13b4]), P13B-B4-REPAIR-01 ([p13b4r1]) and P13B-B4-REPAIR-02 ([p13b4r2]);
code review rounds 4, 6 and 10 ([p13brv4]; [p13brv6]; [p13brv10]); the Part B run log ([p13bstatus]); the code
lines replayed in section 16.5. Statements marked **(code reading)** were checked only by reading the code.

**Nothing in this section has been called live.** Every adapter is tested offline against local stubs on 127.0.0.1;
no test resolved a real AWS endpoint or used the default credentials chain ([p13b4] VALIDATION RESULTS). Part B
spends $0 with no AWS, Anthropic or Voyage call; the first live call is a Phase 14 step under its own human approval
record ([p13bstatus] "Cost rule for Part B"). No bounded load test was run ([p13b4] NEXT GATE).

### 16.1 Ports and the live adapters

`storageApi` gains two ports ([p13b4] FILES CREATED; check 16.5):

- `SecretReader.read(secretId)` returns a `Redacted` value or a `SecretError`. A `Redacted` value prints without its
  content through `toString`, interpolation, collections and the JSON writer; error texts carry only the service
  error code, never the service message or the ID ([p13b4] VALIDATION RESULTS, "Secret hygiene").
- `MessageQueue` has `send`, `receive`, `delete` and `changeVisibility`, with the SQS input rules checked before any
  request. `send` on a standard queue is not idempotent: a Transient send may deliver the message twice, as the port
  documents ([p13b4] RISKS).

Their in-memory implementations (`InMemorySecretReader`, `InMemoryMessageQueue`) live in `storageApi` main sources
under `org.scholarchain.storage.api.memory`, so other modules and the tests can use them without a build change; they
must never be wired into a deployed composition ([p13b4] "Ports that stay fixture-only").

Every storage port now has a live class in `org.scholarchain.storage.aws` ([p13b4] port table):

| Port | Live class | SDK operations ([p13b4]) |
|---|---|---|
| `ObjectStore` | `S3ObjectStore` | PutObject (`If-None-Match: *`, `x-amz-checksum-sha256`), GetObject, HeadObject, ListObjectsV2 |
| `KeyValueStore` | `DynamoKeyValueStore` | PutItem (conditional), GetItem, BatchGetItem, BatchWriteItem (puts only), Query; every read with `ConsistentRead=true` |
| `VectorIndex` | `S3VectorsIndex` | GetIndex, PutVectors, GetVectors, QueryVectors (`nextToken` capped at 10 pages) |
| `GraphQuery` | `NeptuneGraphQuery` | ExecuteOpenCypherQuery |
| `GraphBulkLoader` | `NeptuneBulkLoader` | StartLoaderJob, GetLoaderJobStatus, ListLoaderJobs |
| `MessageQueue` | `SqsMessageQueue` | SendMessage, ReceiveMessage, DeleteMessage, ChangeMessageVisibility |
| `SecretReader` | `SecretsManagerReader` | GetSecretValue of `AWSCURRENT`, `SecretString` only (check 16.5) |

How every client is built ([p13b4] "How every client is built"; [p13b4r1] P13B-R4-03; check 16.5):

- **Sync clients over one HTTP client.** Every SDK client is a synchronous client on one shared
  `UrlConnectionHttpClient` (connect timeout 5 s; socket timeout the larger of 30 s and `neptune.queryTimeoutMs` + 5
  s), in `application.region`. The build's `httpClientFence` step checks that no other HTTP client is on the class
  path ([p13b4] TEST RESULTS, "httpClientFence: passed"; [p13bstatus] P13B-B2 entry).
- **SDK retries are off** (`AwsRetryStrategy.doNotRetry`). Callers retry idempotent calls with `load/Retry`; an SDK
  retry could also let a timed-out `StartLoaderJob` start a second load. The factory spec shows exactly one request
  per call, even on a 500 ([p13b4] VALIDATION RESULTS).
- The SDK profile file is an empty in-memory file, so `~/.aws` is not read for client settings.
- **Two ways to build.** `LiveClients.deployed(config)` refuses to build while MUnit is on the class path.
  `LiveClients.stubbed(config, identity = StubIdentity.Default)` requires every storage endpoint override to be an
  `http://127.0.0.1` or `http://localhost` URL and signs with a storage-owned `StubIdentity` (key ID pattern
  `AKIDSTUB` plus 12 of `[A-Z0-9]`); no AWS SDK type appears in this public API, shown by a reflection test that
  failed before the repair with 9 leaks ([p13b4r1] P13B-R4-03).
- Error mapping: 404 is NotFound; a 400 validation or access error is Invalid; 429, throttling codes, 5xx and a
  client-side failure are Transient (retryable) ([p13b4], the paragraph after the port table).

**Canonical DynamoDB numbers and duplicate keys** ([p13b4r1] P13B-R4-06; [p13b4r2]):

- `AttributeValue.canonicalNumber` (storageApi) trims leading and trailing zeroes, writes plain notation and returns
  zero as "0"; text that is not a number, or is outside DynamoDB's 38 digits or the range 1E-130 to 9.99E+125, is
  sent unchanged, so DynamoDB refuses it as before. `DynamoKeyValueStore` sends every N value in canonical form, in
  items at any depth and in keys, and `ConditionalPut.put` compares `stored.canonical == item.canonical`. So a
  retried put whose response was lost no longer reports ConditionFailed for a non-canonical number. On the wire,
  "0002" is sent as "2", "1.50" as "1.5", "-0040.10" as "-40.1" and "0.0" as "0" ([p13b4r1]). DynamoDB's stored form
  for exponent input and a leading "+" is assumed, not verified against the service ([p13b4r1] ASSUMPTIONS 4).
- BatchGetItem and BatchWriteItem refuse keys that are equal in canonical form ("1" and "1.0") as duplicates, with
  `StorageError.Invalid("duplicate keys in one BatchGetItem")` or `"BatchWriteItem"`, before any request is sent; both
  tests failed before the change (1 request sent, expected 0) ([p13b4r2] COMMANDS RUN 2 and TEST RESULTS). No
  configured table has an N key attribute today ([p13b4r2] ASSUMPTIONS 1).

**The `curated/entity-resolution/` prefix.** `S3Layout.curatedEntityResolutionRun(storage, snapshot, runId)` is the
folder `curated/entity-resolution/<snapshot>/<run>/`, and `S3Layout.curatedEntityResolution(storage, snapshot,
runId, path)` one file in it, written create-only (`ObjectStore.putIfAbsent`) ([p13b4] FILES MODIFIED; [layout]
lines 132 to 164). It is the output root of one entity-resolution run; its writer is the services
`entity-resolution` batch family ([`entity-resolution.md`](entity-resolution.md) section 14).

### 16.2 Loader rule `storage-loader/10` (P11-R4-01 fixed)

- **What `/10` changed** ([p13b4] ASSUMPTIONS 1; [model] lines 59 to 67). When a submit returns a load ID directly
  while the folder has NOT_ACCEPTED attempts that the check before that submit left open, that ID is written into
  each of those attempt records, in the new optional field `SubmitAttemptRecord.acceptedAfter`. Every later scan then
  treats the ID as the run's own: `SubmitAttemptRecord.ownLoadIds` is the attempt's load IDs plus `acceptedAfter`, and
  the late-acceptance scan's known IDs include `ownLoadIds` ([p13b4] FILES MODIFIED). So after the Neptune step
  moves on to another load (the direct load FAILED and the folder was resubmitted with RESUME), the scan never records
  the direct load as a late load of that attempt. Older records read the field as `None`; no load-report field is
  added.
- **Fail-before** ([p13b4] COMMANDS RUN 1): with `noteAccepted` made a no-op, `DirectAcceptKnownSpec` failed with
  "obtained RECONCILED, expected NOT_ACCEPTED" for `neptune-submit#nodes#001`, the P11-R4-01 failure itself; the
  probe edit was reverted. Provenance line: `source=dblp-derived Phase 7 sample run
  run-9e35908d2405e70f02d7e11b7fb56137 (TestKit.realFiles) rule=storage-loader/10 output=in-memory fakes only
  counters=passes=PARTIAL,COMPLETED submitsAccepted=3 listings=6` ([p13b4] VALIDATION RESULTS).
- **The note-write window (review P13B-R4-04, P13B-B4-REPAIR-01).** A new `noteHeld()` runs first for each set,
  before any listing is scanned: it takes the load ID the Neptune step holds and, when no attempt step of that kind
  owns it, notes it in the `acceptedAfter` of every open NOT_ACCEPTED attempt of the same kind and set hash. A ledger
  error or a lost lease fails the set before anything is submitted. The fault-injection test (5 refused note writes,
  a FAILED load, a RESUME) failed before the repair with a RECONCILED misattribution and passes after it: passes
  PARTIAL, PARTIAL, COMPLETED, nothing RECONCILED, 3 submits. The rule version stays `/10`, because no record shape
  changed ([p13b4r1] P13B-R4-04 and TEST RESULTS).

### 16.3 Rollback limit across `/10` (review P13B-R4-05)

Every `/10` attempt record carries `"acceptedAfter": null`, because the core pickler writes defaults and refuses
unknown keys. A loader from before `/10` cannot parse such a record: `LateWatch.open` then reports that the run
"holds no attempt record" and stops every submit of that run ([p13brv4] P13B-R4-05). So a rollback of the batch
image to a SHA from before `storage-loader/10` blocks every loader run that has open Neptune attempt records. This
**fails closed**: the loader stops instead of submitting. Those runs continue only after the batch image is rolled
forward. Do such a rollback only when no loader run is open; `rollback.sh` does not check this, and the human checks
it before writing the rollback approval record ([scriptsreadme] `rollback.sh`, "Loader rule across a rollback").
Reading old (`/9`) records under `/10` works and is tested (`DirectAcceptKnownSpec.scala` lines 95 to 103, [p13brv4]
P13B-R4-05).

### 16.4 Tests and gate evidence

- Module totals: storageApi went from 47 to 63 tests (P13B-B4), 69 (P13B-B4-REPAIR-01); storage from 209 to 309,
  321 and 323 (P13B-B4-REPAIR-02) ([p13b4] TEST RESULTS; [p13b4r1] TEST RESULTS; [p13b4r2] TEST RESULTS).
- The latest saved storage gate log: `sbt -batch check` in P13B-B4-REPAIR-02, "Passed: Total 69, Failed 0" (line
  3008), "Passed: Total 323, Failed 0" (line 3013), `[success] Total time: 1421 s (0:23:41.0), completed Nov 18,
  2026, 12:22:30 PM` (line 3016), "Recorded passing gate" (line 3030) ([p13bv4r2]; check 16.5). It is not the Part B
  check of record: that runs on the final combined tree (B10) ([p13brv10] Conditions).
- IAM actions each adapter needs are listed in [p13b4] "IAM actions each adapter needs"; the comparison against the
  Terraform roles is infra-engineer's ([p13bstatus] P13B-B7-FOLLOW-01 entry; `infra/terraform/README.md`).
- Open for Phase 14 live checks: whether Neptune lists loads most recent first, and the exact error codes Neptune and
  S3 Vectors return ([p13b4] RISKS; ASSUMPTIONS 6). Over plain HTTP the S3 SDK signs the payload in aws-chunked
  framing, which the stub decodes; deployed HTTPS behaviour is not exercised offline ([p13b4] RISKS).

### 16.5 Read-only checks replayed by `documentation-engineer`

Replayed on 2026-11-18 against the uncommitted working tree, one plain command each; every command exited 0 and
printed the lines shown. The host rules of this pass allowed no `cd`, so each command was run with the absolute form
of the repository-relative path shown; the two-file grep therefore printed absolute file names, shown here relative
to the repository root. Nothing else differed.

```bash
grep -n "LoaderRuleVersion: String\|neptuneSubmitAttempts: Vector" modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala
# 67:val LoaderRuleVersion: String = "storage-loader/10"
# 384:    neptuneSubmitAttempts: Vector[NeptuneSubmitAttempt] = Vector.empty
grep -n "acceptedAfter: Option\|def ownLoadIds" modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneSubmit.scala
# 88:    acceptedAfter: Option[Vector[String]] = None
# 92:  def ownLoadIds: Vector[String] = attempt.loadIds ++ acceptedAfter.toVector.flatten
grep -n "def noteHeld\|def noteAccepted\|def noteIn" modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala
# 1295:    def noteAccepted(): Either[String, Unit] = {
# 1306:    def noteIn(a: OpenAttempt, id: String): Either[String, Unit] = {
# 1339:    def noteHeld(): Either[String, Unit] =
grep -n "doNotRetry()\|val ConnectTimeout\|def deployed(\|def stubbed(" modules/storage/src/main/scala/org/scholarchain/storage/aws/LiveClients.scala
# 105:  val ConnectTimeout: Duration = Duration.ofSeconds(5)
# 117:  def deployed(config: ScholarChainConfig): Either[StorageError, LiveClients] =
# 123:  def stubbed(
# 231:      .retryStrategy(AwsRetryStrategy.doNotRetry())
grep -n "def canonicalKey\|def hasDuplicateKeys" modules/storage/src/main/scala/org/scholarchain/storage/aws/DynamoKeyValueStore.scala
# 96:  private def canonicalKey(k: ItemKey): ItemKey =
# 102:  private def hasDuplicateKeys(ks: Vector[ItemKey]): Boolean =
grep -n "def curatedEntityResolution" modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/S3Layout.scala
# 138:  def curatedEntityResolutionRun(
# 151:  def curatedEntityResolution(
grep -n "^trait SecretReader\|^trait MessageQueue" modules/storage-api/src/main/scala/org/scholarchain/storage/api/SecretReader.scala modules/storage-api/src/main/scala/org/scholarchain/storage/api/MessageQueue.scala
# modules/storage-api/src/main/scala/org/scholarchain/storage/api/SecretReader.scala:98:trait SecretReader {
# modules/storage-api/src/main/scala/org/scholarchain/storage/api/MessageQueue.scala:53:trait MessageQueue {
grep -n "AWSCURRENT" modules/storage/src/main/scala/org/scholarchain/storage/aws/SecretsManagerReader.scala
# 19:  * SDK operation: `GetSecretValue` of the `AWSCURRENT` version (no version stage or ID is sent).
grep -n -E "Passed: Total 69,|Passed: Total 323|Total time: 1421|Recorded passing gate" docs/agent-runs/phase-13b/part-b/verification/p13b-b4-repair-02-sbt-check.txt
# 3008:[info] Passed: Total 69, Failed 0, Errors 0, Passed 69
# 3013:[info] Passed: Total 323, Failed 0, Errors 0, Passed 323
# 3016:[success] Total time: 1421 s (0:23:41.0), completed Nov 18, 2026, 12:22:30 PM
# 3030:[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run
```

[p13b4]: agent-runs/phase-13b/agent-reports/p13b-b4-storage-engineer-report.md
[p13b4r1]: agent-runs/phase-13b/agent-reports/p13b-b4-repair-01-storage-engineer-report.md
[p13b4r2]: agent-runs/phase-13b/agent-reports/p13b-b4-repair-02-storage-engineer-report.md
[p13bv4r2]: agent-runs/phase-13b/part-b/verification/p13b-b4-repair-02-sbt-check.txt
[p13bstatus]: agent-runs/phase-13b/part-b/run-status.md
[p13brv4]: agent-runs/phase-13b/reviews/part-b-round-04-b4-b7r-b1r-code-reviewer.md
[p13brv6]: agent-runs/phase-13b/reviews/part-b-round-06-repairs-code-reviewer.md
[p13brv10]: agent-runs/phase-13b/reviews/part-b-round-10-repairs-code-reviewer.md
[scriptsreadme]: ../scripts/README.md

[p11-status]: agent-runs/phase-11/run-status.md
[p11rv1]: agent-runs/phase-11/reviews/round-01-p11-wo-03-code-reviewer.md
[p11s06]: agent-runs/phase-11/agent-reports/p11-repair-06-storage-engineer-report.md
[p11b06]: agent-runs/phase-11/verification/p11-repair-06/before.log
[p11g06]: agent-runs/phase-11/verification/p11-repair-06/gate.log
[p11s11]: agent-runs/phase-11/agent-reports/p11-repair-11-storage-engineer-report.md
[p11b11]: agent-runs/phase-11/verification/p11-repair-11/before.log
[p11a11]: agent-runs/phase-11/verification/p11-repair-11/after-new.log
[p11g11]: agent-runs/phase-11/verification/p11-repair-11/gate.log
[p11docs3]: agent-runs/phase-11/agent-reports/p11-repair-docs-3-documentation-engineer-report.md
[p11rv2]: agent-runs/phase-11/reviews/round-02-p11-wo-03-code-reviewer.md
[p11drev1]: agent-runs/phase-11/reviews/docs-round-01-p11-wo-03-code-reviewer.md
[p11s17]: agent-runs/phase-11/agent-reports/p11-repair-17-storage-engineer-report.md
[p11b17]: agent-runs/phase-11/verification/p11-repair-17/before.log
[p11a17]: agent-runs/phase-11/verification/p11-repair-17/after-targeted.log
[p11g17]: agent-runs/phase-11/verification/p11-repair-17/gate.log
[p11t19]: agent-runs/phase-11/agent-reports/p11-repair-19-test-engineer-report.md
[p11s20]: agent-runs/phase-11/agent-reports/p11-repair-20-storage-engineer-report.md
[p11b20]: agent-runs/phase-11/verification/p11-repair-20/before.log
[p11a20]: agent-runs/phase-11/verification/p11-repair-20/after-targeted.log
[p11s20scan]: agent-runs/phase-11/verification/p11-repair-20/after-scan.log
[p11g20]: agent-runs/phase-11/verification/p11-repair-20/gate.log
[p11wo05]: agent-runs/phase-11/verification/p11-wo-05/sbt-check.plain.log
[p11wo06]: agent-runs/phase-11/verification/p11-wo-06/sbt-check.plain.log
[p11wo07]: agent-runs/phase-11/verification/p11-wo-07/sbt-check.plain.log
[p11wo07start]: agent-runs/phase-11/verification/p11-wo-07/start.txt
[p11wo07end]: agent-runs/phase-11/verification/p11-wo-07/end.txt
[p11wo07diff]: agent-runs/phase-11/verification/p11-wo-07/code-diff-sha256.txt
[p11rv3]: agent-runs/phase-11/reviews/round-03-p11-wo-03-code-reviewer.md
[p11rv4]: agent-runs/phase-11/reviews/round-04-p11-wo-03-code-reviewer.md
[p11s22]: agent-runs/phase-11/agent-reports/p11-repair-22-storage-engineer-report.md
[p11b22]: agent-runs/phase-11/verification/p11-repair-22/before-fix.plain.log
[p11a22]: agent-runs/phase-11/verification/p11-repair-22/after-targeted.plain.log
[p11g22]: agent-runs/phase-11/verification/p11-repair-22/gate.plain.log
[p11gf22]: agent-runs/phase-11/verification/p11-repair-22/gate-final.plain.log
[p11probe22]: agent-runs/phase-11/verification/p11-repair-22/probe-direct-accept.plain.log
[p11fault]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11FaultSpec.scala
[submit]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneSubmit.scala
[svclimits]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/ServiceLimits.scala
[p11spec]: ../modules/storage/src/test/scala/org/scholarchain/storage/load/NeptuneSubmitOutcomeSpec.scala
[p8-prompt]: agent-runs/phase-08/work-orders/prompt.md
[p8-status]: agent-runs/phase-08/run-status.md
[p8-assign]: agent-runs/phase-08/work-orders/assignments.md
[p8s01]: agent-runs/phase-08/agent-reports/p8-wo-01-storage-engineer-report.md
[p8ev]: agent-runs/phase-08/verification/p8-wo-01/p8-evidence.txt
[p8st]: agent-runs/phase-08/verification/p8-wo-01/storage-test.log
[p8v01]: agent-runs/phase-08/verification/p8-wo-01/sbt-check.log
[p8rep01]: agent-runs/phase-08/agent-reports/p8-repair-01-spark-engineer-report.md
[p8r02]: agent-runs/phase-08/agent-reports/p8-wo-02-rag-engineer-report.md
[p8v02]: agent-runs/phase-08/verification/p8-wo-02/sbt-check.log
[p8b03a]: agent-runs/phase-08/agent-reports/p8-wo-03a-build-engineer-report.md
[p8v03a]: agent-runs/phase-08/verification/p8-wo-03a/sbt-check.log
[p8t03]: agent-runs/phase-08/agent-reports/p8-wo-03-test-engineer-report.md
[p8tt03]: agent-runs/phase-08/verification/p8-wo-03/targeted.log
[p8rp03]: agent-runs/phase-08/agent-reports/p8-repair-03-storage-engineer-report.md
[p8fb03]: agent-runs/phase-08/verification/p8-repair-03/fail-before.log
[p8st03]: agent-runs/phase-08/verification/p8-repair-03/storage-tests-2.log
[p8rp04]: agent-runs/phase-08/agent-reports/p8-repair-04-test-engineer-report.md
[p8tt04]: agent-runs/phase-08/verification/p8-repair-04/targeted.log
[p8v04]: agent-runs/phase-08/verification/p8-repair-04/sbt-check.log
[p8r1]: agent-runs/phase-08/reviews/round-01-p8-wo-05-code-reviewer.md
[p8r2]: agent-runs/phase-08/reviews/round-02-p8-wo-05-docs-code-reviewer.md
[emb]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/Embedding.scala
[vi]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/VectorIndexes.scala
[layout]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/S3Layout.scala
[model]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala
[p15s04]: agent-runs/phase-15/agent-reports/P15-WO-04-storage-engineer.md
[p15s15]: agent-runs/phase-15/agent-reports/P15-WO-15-storage-engineer.md
[p15s48]: agent-runs/phase-15/agent-reports/P15-WO-48-storage-engineer.md
[p15s50]: agent-runs/phase-15/agent-reports/P15-WO-50-storage-engineer.md
[loader]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala
[vload]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/VectorLoad.scala
[vbatch]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/VectorBatches.scala
[cache]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/EmbeddingCache.scala
[ledger]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/RunLedger.scala
[p8spec]: ../modules/storage/src/test/scala/org/scholarchain/storage/load/Phase8IngestionSpec.scala
[prompt]: agent-runs/phase-07/work-orders/prompt.md
[run-status]: agent-runs/phase-07/run-status.md
[assign]: agent-runs/phase-07/work-orders/assignments.md
[wo05]: agent-runs/phase-07/work-orders/p7-wo-05-storage-engineer.md
[05a]: agent-runs/phase-07/agent-reports/p7-wo-05a-storage-engineer-report.md
[r8]: agent-runs/phase-07/reviews/round-08-p7-wo-05a-code-reviewer.md
[rep03]: agent-runs/phase-07/repairs/repair-03-p7-wo-05a-review-round-8.md
[s03]: agent-runs/phase-07/agent-reports/repair-03-storage-engineer-report.md
[r11]: agent-runs/phase-07/reviews/round-11-repair-03-code-reviewer.md
[rep04]: agent-runs/phase-07/repairs/repair-04-repair-03-review-round-11.md
[s04]: agent-runs/phase-07/agent-reports/repair-04-storage-engineer-report.md
[r12]: agent-runs/phase-07/reviews/round-12-repair-04-code-reviewer.md
[r13]: agent-runs/phase-07/reviews/round-13-p7-wo-06-code-reviewer.md
[s05]: agent-runs/phase-07/agent-reports/repair-05-storage-engineer-report.md
[r14]: agent-runs/phase-07/reviews/round-14-repair-05-code-reviewer.md
[v05]: agent-runs/phase-07/verification/p7-wo-05a-r5/sbt-check.log
[s06b]: agent-runs/phase-07/agent-reports/p7-wo-06b-test-engineer-report.md
[v06b]: agent-runs/phase-07/verification/p7-wo-06b/sbt-check.log
[r15]: agent-runs/phase-07/reviews/round-15-p7-wo-06b-code-reviewer.md
[r9]: agent-runs/phase-07/reviews/round-09-p7-wo-01e-code-reviewer.md
[r10]: agent-runs/phase-07/reviews/round-10-p7-wo-02b-code-reviewer.md
[limits]: agent-runs/phase-07/verification/p7-wo-00-service-limits.md
[01]: agent-runs/phase-07/agent-reports/p7-wo-01-domain-engineer-report.md
[rep01]: agent-runs/phase-07/agent-reports/repair-01-domain-engineer-report.md
[01b]: agent-runs/phase-07/agent-reports/p7-wo-01b-domain-engineer-report.md
[01c]: agent-runs/phase-07/agent-reports/p7-wo-01c-domain-engineer-report.md
[stepC]: agent-runs/phase-07/agent-reports/repair-02-step-c-domain-engineer-report.md
[01e]: agent-runs/phase-07/agent-reports/p7-wo-01e-domain-engineer-report.md
[02]: agent-runs/phase-07/agent-reports/p7-wo-02-spark-engineer-report.md
[02r2]: agent-runs/phase-07/agent-reports/repair-02-step-b-spark-engineer-report.md
[02b]: agent-runs/phase-07/agent-reports/p7-wo-02b-spark-engineer-report.md
[lm]: agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_load-manifest.json
[graph]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/Graph.scala
[tables]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/Tables.scala
[sample]: ../modules/storage/src/test/scala/org/scholarchain/storage/load/RealSampleSpec.scala
[agents]: agents.md
[p10-status]: agent-runs/phase-10/run-status.md
[p10s02]: agent-runs/phase-10/agent-reports/p10-wo-02-storage-engineer-report.md
[p10v02]: agent-runs/phase-10/verification/p10-wo-02/sbt-check.log
[p10jobs]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/QueryJobs.scala
[p10idem]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/IdempotencyKeys.scala
[p10memkv]: ../modules/services/src/main/scala/org/scholarchain/services/ports/MemoryKeyValueStore.scala
[p10rr01]: agent-runs/phase-10/agent-reports/p10-repair-01-service-engineer-report.md
[p10vr01]: agent-runs/phase-10/verification/p10-repair-01/sbt-check.log
[p10rr02]: agent-runs/phase-10/agent-reports/p10-repair-02-service-engineer-report.md
[p10vr02]: agent-runs/phase-10/verification/p10-repair-02/sbt-check.log
[p10rr03]: agent-runs/phase-10/agent-reports/p10-repair-03-service-engineer-report.md
[p10vr03]: agent-runs/phase-10/verification/p10-repair-03/sbt-check.log
[p10rr04]: agent-runs/phase-10/agent-reports/p10-repair-04-service-engineer-report.md
[p10vr04]: agent-runs/phase-10/verification/p10-repair-04/sbt-check.log
[p10comp]: ../modules/services/src/main/scala/org/scholarchain/services/ServiceComposition.scala
[p10qs]: ../modules/services/src/main/scala/org/scholarchain/services/app/QueryService.scala
