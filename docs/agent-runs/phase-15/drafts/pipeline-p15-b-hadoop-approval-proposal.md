# Phase 15 pipeline approval: Experiment B stage 1 (Hadoop step at about 50,000 works, managed capacity, candidate cap K=5)

approval: bounded-pipeline-run
environment: course
engine: workflow
capacity: managed
max-instances: 3
max-minutes: 150
instance-type: m6g.xlarge
estimated-cost-usd: 0.30
max-cost-usd: 0.76
hadoop-max-candidates-per-member: 5

## What this approves

The Hadoop step of Experiment B (`experiments/p15-b1-hadoop-50k/manifest.json`, `--attempt 7`, snapshot `snapshot-2026-11-25`; attempt 1 was refused before any AWS write because Experiment A's attempts 1-5 already used the attempt-keyed Hadoop output roots, P15-WO-40b; attempt 6 failed at EMR cluster creation on a zero-target Spot task fleet, no cluster and no cost, fixed in P15-WO-42 and deployed in `a64c4ac`) on the staged prefix `dblp-2026-11-01-head-4340672.xml` (sha256 `2411bd77…60c9`, 25,315,029 bytes; staged with `human-gate-stage-p15-b.md`), with EMR managed scaling (primary 1 + on-demand core fleet 1 -> 2, at most 3 nodes, m6g.xlarge; deployed definition checked read-only), on the deployed commit `a64c4ac` (Hadoop step bound 2,880 s; execution bound 8,940 s; the Hadoop jar `ffae77af…` restaged after the deploy). Values printed by `next_record.py` at HEAD `c0477e1`; instance type from the Terraform output `emr_bounds.instance_type`.

**Policy deviation I accept (K=5 candidate cap, rule `blocking-candidate-cap/1`):** uncapped, B's entity-resolution input is about 4.30 GB, above the code's 2,147,483,639-byte ceiling, so B could not run at the approved scale. With `--max-candidates-per-member 5` each member keeps at most 2K = 10 candidates per name block (a block of 11 or fewer members is unchanged); measured locally: 774,173 candidate lines kept and 3,193,055 dropped of 3,967,228, in 9,011 capped blocks (214,859 member-block entries); ER input about 1.25 GB (58 % of the ceiling). Two mentions in a capped block that are not ring neighbours are never compared, so **recall for common names drops, by a measured-only-by-count amount (no gold-set recall at K=5)**; B's candidates, ER decisions and graph are not comparable one-for-one with A's (uncapped). The run records the cap in its provenance (blocking rule version `hadoop-blocking/2+blocking-candidate-cap/1`, `maxCandidatesPerMember` 5), and stage_run fails the stage if it is not recorded.

## My checks

- [x] Cost: one EMR execution with managed capacity up to 3 x m6g.xlarge; the cluster lifetime is bounded server-side at 4,500 s (provision 840 + Hadoop Task 3,060 + terminate 600) at about $0.6050 per cluster-hour (`verification/public-pricing-2026-11-20.md`), at most $0.76. Expected: Hadoop about 4.2x A's job time (measured locally), so roughly 25-35 minutes of cluster time; estimate $0.30; maximum $0.76.
- [x] The Terraform output `emr_bounds.execution_timeout_seconds` is 8940 (checked after the apply; stage_run refuses a capped run otherwise).
- [x] From B1 until B4 ends: no change outside `docs/agent-runs/` and no apply; a failure means a full B restart or an added retry manifest under stage_run's retry rule.
- [x] Running cost before this run plus B's total bound ($6.36) stays below $25 minus the 30 % reserve.

Approved by:Kim Ngan Tran
Date:2026-11-22
