# Phase 14 human gate

Reviewer: Kim Ngan Tran
Date: 2026-11-19

## Decision
- [x] ACCEPT WITH CONDITIONS. The course environment is deployed from approved commits and plans; the API serves an evidence-backed answer through CloudFront using loaded **sample** data (the Phase 7 sample run), not the Phase 15 pipeline output.
- [ ] ACCEPT.
- [ ] REJECT (state what must change).

## Scope reviewed
- Work order: README "Phase 14: apply and deploy through human approval" (`work-orders/prompt.md`, README lines 2004-2047 verbatim, sha256 `62163c3c…57dd`). Chronology: `run-status.md`.
- Approval records I wrote and signed (each committed before its run): bootstrap `human-gate-deploy-bootstrap-a65e9df.md`, `-02871ee.md`, `-50822d1.md`; full `human-gate-deploy-full-3b59a0c.md`, `-8758b71.md`; fix `human-gate-deploy-fix-0f7a9e8.md`; prompts `human-gate-deploy-prompts-54260c8.md`; loader `human-gate-batch-loader-a1.md` to `-a6.md`.
- Repairs during the phase, each with work order, report, review and evidence: P14-WO-01 (infra-engineer: loader may write `rag/semantic-context/*`), P14-WO-02 and -04 (rag-engineer: planner prompt v2, synthesis prompt v8, `ModelFailureLog`), P14-WO-03 and -05a (service-engineer: failure-log line, contract pins), P14-WO-05b (test-engineer: adversarial pin), P14-WO-06 (documentation-engineer: prompt ids in docs), P14-WO-07 (infra-engineer: smoke script expects `"asynchronous"`), P14-WO-08 (deploy-engineer: deployment report and release record).
- code-reviewer: `reviews/p14-wo-01-code-reviewer.md`, `p14-wo-02-03-…`, `p14-wo-04-05-…`, `p14-wo-07-…`, `p14-final-gate-code-reviewer.md` (all APPROVE WITH CONDITIONS; conditions met or carried below).

## Gate evidence
- Release of record: commit `54260c8` (planner v2, synthesis v8, failure log), applied with plan `cd5c23df…b5ff` under `human-gate-deploy-prompts-54260c8.md`; images services `sha256:d09960db…8d16`, batch `sha256:8ac36d46…d817`, read back from ECR by `deploy.sh` and equal to the clean package's image IDs (`dirty: false`); task definition `services:4`; `target/deployments/course-20261119T123806Z/deployment.json` (archived). Deployment report `reports/deployments/phase-14-course-2026-11-19.md`; release record `releases/course-54260c8.json`.
- Full `scripts/check.sh` before the last code commit: ALL GATES PASSED, 4,673 tests, 0 failed (`verification/p14-wo-02-05-check/`); script tests after P14-WO-07: all 17 files pass (`verification/p14-wo-07/`).
- Smoke test of record, 2026-11-19T13:01:55Z, against `https://dyixl71492p4.cloudfront.net`: HTTP→HTTPS 301; healthz UP; readyz READY (all 8 checks ok); query "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" handed off (202, mode asynchronous), job `job-1795093317166cc99068c8d070629` SUCCEEDED; 3 claims, all VERIFIED, with evidence IDs; evidence fetch 200; Idempotency-Key replay `Idempotency-Replayed: true`; no token 401; "smoke test passed" (`target/smoke/course-20261119T130155Z/`, archived).
- Evidence archive `verification/evidence-20261119T130329Z/` (`scripts/archive-evidence.sh`, 987 files, 952 redactions; `INDEX.md`, `SHA256SUMS`); orchestrator scan of the archive and the three documents: no public IP, unredacted account ID, e-mail address, access key, Anthropic or Voyage key, or private key.

## README gate items
| Gate item | My finding |
|---|---|
| Services are healthy and ready | [x] met: healthz UP, readyz READY (smoke of record); `deploy.sh` services-stable and revision check passed |
| Deployed image digests match the commit | [x] met: ECR digests read back by `deploy.sh` equal the clean `54260c8` package's image IDs; immutable tags; running revision `54260c8` |
| Smoke query returns an evidence-backed response using bounded fixtures or loaded sample data | [x] met with loaded sample data (Phase 7 sample run `run-9e35908d…`, `snapshot-2026-11-05`): 3 verified claims with evidence |
| No critical alarm remains active | [x] met: my read-only `describe-alarms` check after the smoke test: 11 of 12 alarms OK; `scholarchain-course-embedding-queue-empty` in ALARM, which is the designed scale-in alarm holding the embedding worker at 0 (missing data counts as breaching; `infra/terraform/README.md:150`), not a fault |
| Deployment report is archived | [x] met by this commit: `reports/deployments/phase-14-course-2026-11-19.md`, `releases/course-54260c8.json`, and the evidence archive committed in full (condition 1) |

## Confirmations
- [x] Deploy of record command: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file … --approval-record docs/agent-runs/phase-14/human-gate-deploy-prompts-54260c8.md --push-image --skip-smoke --execute`. My record named `--push-image --execute`; I added `--skip-smoke` because the built-in smoke uses the default question ("distributed systems"), which the sample data cannot answer. I accept this as within the record's intent (the record binds the plan, not the flags). The separate smoke test then failed twice (12:42Z HTTP 504 store timeout; 12:43Z the smoke script's "async" check refused a correct 202) and I chose to fix forward (P14-WO-07, commit `b0a51ff`) rather than roll back; the smoke test passed at 13:01:55Z.
- [x] Hand changes I made during the phase (outside Terraform, each recorded in `run-status.md` and the records): Paid Plan; advanced features activated (irreversible; removed every spend limit); the organization region SCP `p-3wxhh0vz` edited to remove `UsEast1Partitional` (on the organization Root); inline policy `ScholarChainPlanReadS3Vectors` on `ScholarChainReadOnly`; the `scholarchain-tf` CLI profile; the three runtime values put in Secrets Manager from local files; the sample run uploaded to S3.
- [x] The two small inaccuracies in my own records are noted, not changed: the prompts record says the 12:34Z plan attempt stopped "before writing a plan" (a plan file `65c6ea22…0836` exists, never approved or applied); loader record a6's prose says `loader:2` / `8758b71` while its binding field correctly says `loader:3`.
- [ ] I deleted the Anthropic key that was pasted in chat (`sk-ant-usr-1bR…`) in the Claude Console. (Tick only if done.)
- [ ] I confirmed the AWS budget alert subscription e-mail. (Tick only if done.)

## Conditions I accept
1. The evidence archive `verification/evidence-20261119T130329Z/` is committed in full (force-added past the `target/` ignore rule) and verified with `shasum -a 256 -c SHA256SUMS` in a fresh clone after the commit. The lasting fix to `archive-evidence.sh` is a follow-up.
2. The deployment report's corrections (registry digest recorded; HEAD `91d1bc0` also adds the draft) are made by deploy-engineer before this commit (P14-WO-08a).
3. The data served is the Phase 7 sample run, not real DBLP at the approved scales; the report and final write-up keep sample, local and AWS-real results apart.
4. Teardown / cost decision (choose one):
   - [x] Tear down now with `scripts/cleanup.sh` under its own record, after this gate is committed; redeploy for Phase 15 from the documented order (about 45-60 minutes).
   - [ ] Keep the stack up for Phase 15 (about $0.14/hour, about $3.40/day); the full-deploy record's $5 maximum is reached around 2026-11-20 midday UTC.

## Follow-ups (owner)
- infra-engineer: codify `ScholarChainPlanReadS3Vectors` in `modules/foundation`; document the `credential_process` profile and the persistent-terminal pitfall; record the region-SCP cause and correct "Deploy order" step 2 in `infra/terraform/README.md`; let `deploy.sh` pass a smoke question; fix `archive-evidence.sh` (`target/` segments, nested `SHA256SUMS`, optionally redact organization and session IDs); optionally record the embedding-worker revision and running digests; P14-WO-01 LOW 1, P14-WO-07 LOW 1-2.
- storage-engineer: the loader does not release its 900 s run lease on exit.
- service-engineer: the evidence index is held in memory per API task (404 risk with more than one task); P14-WO-02/03 leftovers.
- rag-engineer: a gap note when a requested ranking limit is lowered; P14-WO-04/05 INFO items.
- Phase 15 (orchestrator routes to hadoop-engineer and infra-engineer): nothing stages `curated/hadoop/<S>/<R>/phase4-jsonl/`; the workflow's Hadoop output location; Phase 15 runs need a snapshot later than `snapshot-2026-11-05`; batch the loader's Voyage calls (one input per request today).

## Process notes accepted
- [x] Each failed live step was stopped before damage (stale-plan and identity refusals, lease refusals with nothing written, tainted resources replaced only under `allow-destructive: yes` for exactly those two); no rollback and no data repair was needed.
- [x] Agent reports and reviews are saved as condensed excerpts; the full texts are in the session transcript.
- [x] Guard blocks were recorded verbatim by the agents and not worked around.

## Manual changes made
- None to repository files by me other than signing the approval records and this record.

## Remaining risks
- A cold store answered after about 10 s on the first query after the Neptune writer replacement (HTTP 504, retryable); not proven; to watch.
- The evidence index is per task: with more than one API task the evidence lookup can return 404.
- Advanced features are irreversible and no spend limit exists; the AWS Budgets ($10/$15/$20) only alert. The region-SCP edit applies to every account in the organization.
- The $25 ceiling includes credit-covered AWS usage and Anthropic and Voyage calls.

## Commit
- One commit, staged by path: `reports/deployments/phase-14-course-2026-11-19.md`, `releases/course-54260c8.json`, `docs/agent-runs/phase-14/` (this record, run status, reports, reviews, work orders, drafts, verification including the force-added evidence archive). Then I record the hash in `docs/agent-runs/phase-14/commit.txt`.

Accepted commit: 224d41ba70e812c689ac063157fa2f6faa5b81d6
