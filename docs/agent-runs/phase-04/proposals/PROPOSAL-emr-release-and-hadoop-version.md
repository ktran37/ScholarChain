# PROPOSAL, NOT IMPLEMENTED: EMR release and Hadoop build version

Written by the orchestrator, 2026-11-06. **STATUS UPDATE: the human chose option A (emr-7.12.0, Hadoop 3.4.1) on 2026-11-06; the script change (items 1 to 3) was then applied by infra-engineer; see reviews/review-emr-change.md. The text below is the original proposal.** Originally: nothing in this file had been applied. It carries no approval authority. Phase 4 is not accepted and the library approval draft stays unsigned. Sources are AWS documentation pages read through the AWS documentation tool (**DOC**) and repo files read by the orchestrator (**REPO**). Nothing was run on AWS.

## 1. Verified facts

**EMR 7.5.0 support dates (DOC, `emr-750-release.html`):** initial release 2024-11-21; standard support until **2026-11-20**; end of support **2026-11-21**; end of life 2027-11-21. Today is 2026-11-06, so standard support ends in 14 days. The earlier "about 16 days" in the draft was counted from 2026-11-05; the date itself is confirmed. Policy (DOC, `emr-standard-support.html`): each minor release gets 24 months of standard support from its release date.

**Candidate releases (DOC: `emr-release-app-versions-7.x.html` and each release's lifecycle section):**

| EMR release | Hadoop | Spark | Released | Standard support until | End of support |
|---|---|---|---|---|---|
| 7.5.0 (current script default) | 3.4.0-amzn-1 | 3.5.2-amzn-1 | 2024-11-21 | 2026-11-20 | 2026-11-21 |
| 7.11.0 | 3.4.1-amzn-3 | 3.5.6-amzn-0 | 2025-11-03 | 2027-11-03 | 2027-11-04 |
| **7.12.0** | **3.4.1-amzn-4** | 3.5.6-amzn-1 | 2025-11-21 | **2027-11-21** | 2027-11-22 |
| 7.13.0 | 3.4.2-amzn-0 | 3.5.6-amzn-2 | 2026-04-21 | 2028-04-21 | 2028-04-22 |
| 7.14.0 (newest listed) | 3.4.2-amzn-2 | 3.5.8-amzn-0 | 2026-09-08 | 2028-09-08 | 2028-09-09 |

Repo (REPO): `Versions.hadoop = "3.4.1"`, `Versions.spark = "3.5.9"`, Scala 3.3.9, `javacOptions --release 17`, local JDK 17.0.20.1. EMR 7.x defaults to Amazon Corretto 17 (DOC, standard-support page), which matches `--release 17`.

## 2. Recommendation

**EMR `emr-7.12.0` with the Hadoop build version unchanged at 3.4.1.**

- Its Hadoop is the 3.4.1 line (3.4.1-amzn-4), so the build version, the artifact coordinate `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1`, and the evidence already collected in the approval draft (POM and JAR sha1, licence, OSV queries) stay valid. The human's record can name the coordinate as it is.
- Standard support runs to 2027-11-21, about 12 months, which covers the course timeline with margin.
- It removes the 3.4.0-versus-3.4.1 mismatch. The remaining difference is an AWS patch suffix (`-amzn-4`) on the same upstream line, which is a smaller risk than a minor-version skew.

**Alternative, if the human wants the longest support: `emr-7.14.0` with Hadoop 3.4.2.** That needs a version bump `Versions.hadoop` 3.4.1 to 3.4.2 (dependency-updater, then `sbt check`), the draft's POM, JAR and OSV evidence repeated for 3.4.2, and the record written for 3.4.2. It extends support to 2028-09, but 7.14.0 is two months old and has had less time in the field. Because the approval record names `group:artifact:version`, this choice must be made BEFORE the human writes the record.

Not recommended: 7.5.0 (support ends in 14 days), and 7.13.0 (3.4.2 with a shorter support window than 7.14.0 and no advantage over 7.12.0 for this repo).

## 3. Exact proposed changes (none applied)

Under the recommendation (7.12.0, Hadoop 3.4.1):

| # | File | Change | Owner |
|---|---|---|---|
| 1 | `scripts/run-bounded-pipeline.sh` line 71 | comment `(default emr-7.5.0)` becomes `(default emr-7.12.0)` | infra-engineer |
| 2 | `scripts/run-bounded-pipeline.sh` line 160 | `RELEASE="${SC_EMR_RELEASE:-emr-7.5.0}"` becomes `...:-emr-7.12.0}"` | infra-engineer |
| 3 | `scripts/run-bounded-pipeline.sh` line 167 | error text example `emr-7.5.0` becomes `emr-7.12.0` (the regex `^emr-[0-9]+\.[0-9]+\.[0-9]+$` already accepts it) | infra-engineer |
| 4 | `scripts/emr/test-timeout-cleanup.sh` | none expected (no release label found by grep); re-run it to confirm | infra-engineer |
| 5 | `project/Versions.scala` | none (stays `hadoop = "3.4.1"`) | none |
| 6 | approval draft, section 6 | replace the "EMR 7.5.0 ships 3.4.0-amzn-1" discussion with the 7.12.0 / 3.4.1-amzn-4 finding; keep it unsigned | orchestrator |
| 7 | `handoff-phase5.md` H6 | mark the version mismatch as proposed-resolved pending human decision | orchestrator |

Under the 7.14.0 alternative the same script edits apply with `emr-7.14.0`, plus `Versions.hadoop = "3.4.2"` (dependency-updater), re-collected dependency evidence, and a re-run of `sbt check`.

No Terraform exists yet, so no infrastructure file references the release.

## 4. Compatibility checks to run (before and after implementing)

| Check | How | Status now |
|---|---|---|
| Build still passes unchanged | `sbt check` (no Scala change under the recommendation) | already green on 3.4.1 (final3 log) |
| Script syntax and dry-run | `bash -n scripts/run-bounded-pipeline.sh` and a dry-run (no AWS call; dry-run exits before any call) and `scripts/emr/test-timeout-cleanup.sh` | to run after edit |
| Java level | `--release 17` vs Corretto 17 on EMR 7.x | consistent (REPO, DOC) |
| Hadoop API drift 3.4.1 vs 3.4.1-amzn-4 | AWS patches on the same upstream line; the real check is the smoke run's `hadoop version` output and job success | NOT VERIFIED; only the human-approved bounded EMR run can show it |
| MapReduce client jars on the cluster | confirm `hadoop-mapreduce-client-common` / `-core` jars are in the EMR Hadoop install during the smoke run | NOT VERIFIED (expected) |
| Release label accepted by EMR in the chosen region/account | read-only AWS listing or the first approved run | NOT VERIFIED (no AWS access used) |
| Spark | `Versions.spark = 3.5.9` is newer than every listed EMR Spark (3.5.6-amzn-1 on 7.12.0; 3.5.8-amzn-0 on 7.14.0) and EMR's Scala is 2.12.18 while the project builds with Scala 3.3.9 | OUT OF SCOPE for Phase 4 (Spark module is Phase 6); flagged for the Phase 6 build decision: Spark must be `Provided` and the Scala binary compatibility with the cluster must be checked |
| Approval record names the same version | reviewer checks record against `Versions.hadoop` | after the human writes the record |

## 5. Decision needed

Choose: (A) emr-7.12.0 with Hadoop 3.4.1 (recommended), (B) emr-7.14.0 with Hadoop 3.4.2, or (C) keep emr-7.5.0 and accept that its standard support ends 2026-11-20. Then, if A or B, authorise the script edit (infra-engineer) and, for B, the version bump. Nothing is applied until you decide.
