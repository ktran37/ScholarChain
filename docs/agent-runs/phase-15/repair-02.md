# Phase 15 repair 02: Experiment B at about 50,000 works (2026-11-22)

This record was assembled by the orchestrator from `run-status.md`, the work orders, the reviews and the approval records.

B was prepared under these work orders:
- hadoop-engineer P15-WO-38: a Hadoop per-block candidate cap of K=5;
- infra-engineer P15-WO-39: bounds for B and the ER and loader task sizes;
- experiment-engineer P15-WO-40: the B manifests;
- storage-engineer P15-WO-41: the loader per-file limit raised to 1 GiB.

These were deployed under `human-gate-deploy-repair-7adf538.md`. Every B attempt is one experiment across B1 to B4, so a fix in an earlier stage restarts B at a new attempt number. Failed attempts were kept and labelled.

| # | Failure (evidence) | Cause | Repair (owner, work order) | Deployed under | Result |
|---|---|---|---|---|---|
| 1 | **B1 attempt 1 refused before any AWS write** (run-status:226) | the Hadoop output root is keyed by attempt number only, and A had already used attempts 1 to 5 (`out/attempt-1/` not empty) | B renumbered to attempt 6 | none | no cluster, no cost |
| 2 | **B1 attempt 6 FAILED in 2 s**, no cluster: `CreateClusterManaged` returned "The instance fleet (SpotTask) should have a value of one or greater …" (run-status:228) | the managed-capacity path created a Spot task fleet with target capacity 0 | infra-engineer, P15-WO-42 (a managed shape without a task fleet; managed scaling grows the on-demand core fleet 1→2); experiment-engineer, P15-WO-40c (attempt-7 manifests) | `human-gate-deploy-repair-a64c4ac.md` | **B1 attempt 7 SUCCEEDED** (run-status:237). EMR managed scaling went out 2→3 and back in, the EMR scale-out and scale-in evidence |
| 3 | **B2 attempt 7 FAILED**: ER task outcome REFUSED, exit 6, "in-memory resolution failed: NegativeArraySizeException" at 1,249,220,325 input bytes (run-status:238) | a 32-bit array-size overflow in in-memory resolution at B's input size | entity-resolution-engineer, P15-WO-43 (ER overflow fix); experiment-engineer, P15-WO-44 (attempt-8 manifests) | `human-gate-deploy-repair-3bdbe31.md` | **B1, B2 and B3 attempt 8 SUCCEEDED** (run-status:249, 251, 262). B3's EMR scaled out 2→3 |
| 4 | **B4 attempt 8 ended PARTIAL** | see `repair-03.md` | | | |

Every repair passed `sbt check` (`sbt-check-wo38.log`, `sbt-check-b.log`, `sbt-check-er.log`) and the experiment suite (`experiment-tests-wo40*.log`, `experiment-tests-wo44.log`). code-reviewer reviewed each one: `P15-WO-38-39-40-code-reviewer.md`, `P15-WO-40b-…`, `P15-WO-42-40c-…`, `P15-WO-43-…` and `P15-WO-44-…`.
