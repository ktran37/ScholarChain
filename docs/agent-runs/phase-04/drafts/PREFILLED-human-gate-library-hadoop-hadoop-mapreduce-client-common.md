PASTE-READY COPY, NOT A RECORD. This file approves nothing and is not at the required path. To make it the record: copy everything BELOW the line into a new file at exactly
`docs/agent-runs/phase-04/human-gate-library-hadoop-hadoop-mapreduce-client-common.md`,
fill the three marked blanks yourself (name/date, and the Yes/No decisions), delete this top paragraph, save, and confirm the file is non-empty. Prepared by the orchestrator from the evidence in `verification/dependency-evidence/` and `drafts/DRAFT-library-approval-hadoop-mapreduce-client-common.md`.

---

# Human gate: library approval, hadoop-mapreduce-client-common

Prepared for: ktran70 (repository Git display name; confirm before signing)
Prepared date: 2026-11-06 (America/Chicago)
Status: UNSIGNED DRAFT. The proposed decisions below take effect only upon the owner's personal confirmation and signature.

## Approved coordinate

- Library: `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1`
- Version constant: `Versions.hadoop` (existing, 3.4.1; no new constant)
- Module: `modules/hadoop`
- Scope: `Provided`
- Declared in: `project/Dependencies.scala` (`hadoopMapReduceClientCommon`), wired in `build.sbt` for `hadoop`
- Purpose: Hadoop's local job runner (`LocalClientProtocolProvider`, `LocalJobRunner`) so the Phase 4 MapReduce jobs run through `Job.waitForCompletion` during `sbt check` and local sample runs.

## Evidence supplied for owner review (orchestrator-collected, 2026-11-05/06)

- POM and JAR sha1 match Maven Central; the JAR contains the local runner classes.
- Licence: Apache-2.0, inherited from the `hadoop-main` 3.4.1 POM; the JAR bundles the Apache 2.0 text.
- OSV (16 of 153 resolved versions queried): no records for the artifact itself; findings on jackson-databind 2.12.7.1, guava 27.1-jre, zookeeper 3.8.4, avro 1.9.2 and jetty-server 9.4.53, all of which `hadoop-common` (already in the build) declares directly.
- `Provided` scope: the reported assembly classpath has 13 jars, none from Hadoop; this supports exclusion from the job jar, which was not independently inspected in that check.
- Target runtime: EMR `emr-7.12.0` (Hadoop 3.4.1-amzn-4, AWS standard support until 2027-11-21) with the build version unchanged at 3.4.1.

## Stated uncertainties I accept or reject

Not audited or not verified: licences of the transitive jars; PGP signatures; the exact set of jars this artifact adds (inferred from POMs, not diffed); OSV coverage of the other ~137 jars and reachability of the findings above; behaviour of the 3.4.1 build on EMR 7.12.0 (3.4.1-amzn-4), the MapReduce client jars on the cluster, and acceptance of the release label in the region and account (all only verifiable at a human-approved bounded smoke run).

## Proposed decisions for personal confirmation

1. Approve the coordinate, module and scope above: Yes, for local Phase 4 use.
2. Accept the process deviation (the dependency was added to `build.sbt` and `project/Dependencies.scala` before this record existed): Yes, as a recorded exception; preserve the deviation without claiming the original sequencing was compliant.
3. Accept the reported existing exposure in the five libraries named above and track remediation separately: Yes, for local Phase 4 use only. Attribution to existing `hadoop-common` exposure is inferred from POMs, not a measured classpath delta. This is not production approval or a finding that the libraries are safe.
4. Accept that cluster behaviour on EMR 7.12.0 is unverified until the bounded smoke run: Yes. No AWS execution is authorized here.

## Conditions

- Any change to the coordinate, version or scope needs a new record.
- This record does not accept Phase 4, approve the `adversarial` module-graph change, approve any recorded deviation other than item 2, or approve any EMR run.

Signature: ______________________   <-- BLANK 3: your signature line or initials
