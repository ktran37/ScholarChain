# P14-WO-08 deploy-engineer report (final message, saved by the orchestrator; condensed excerpt, the full text is in the session transcript)

STATUS: DONE. OWNER: deploy-engineer. No AWS call, no `--execute`.

FILES CREATED: `reports/deployments/phase-14-course-2026-11-19.md` (the Phase 14 deployment report: environment, masked account `********8009`, Region, every apply with its plan sha256, record and outcome, outputs, health, smoke results, loader runs, alarms, rollback (none), the human's hand changes, follow-ups and risks; each fact cited); `releases/course-54260c8.json` (a new `release-record-v1`, since the repo defines no release format: commit, image digests, task-definition revisions, plan sha256, approval record, deployment.json, smoke report, timestamp).

VALIDATION: the seven approved plans' sha256 agree across plan records, `deployment.json`, the approval records and the archive's `plan-checksums.txt`; the revision of record `54260c8` agrees across `deployment.json`, the package manifest (`dirty: false`), the plan record and the apply output; smoke: query `qry-1795093317166cc99068c8d070629`, job SUCCEEDED, 3 claims (all VERIFIED) with 1, 2 and 2 evidence IDs, evidence 200, replay same query with `idempotency-replayed: true`, no token 401; alarm citations checked; masking: 0 account IDs, AKIA/ASIA prefixes or "@" in either file; the JSON parses.

ASSUMPTIONS: no release-record format exists (introduced `release-record-v1`); deployment directories with only `plan.txt` are dry runs or the refused identity run; the `065043Z` batch directory is a dry run.

RISKS: guard blocks (pipes in regexes, `shasum`, `git -C`, `cmp`) quoted verbatim, not worked around. Approval-record wording: `human-gate-deploy-prompts-54260c8.md` names `--push-image --execute`; the run added `--skip-smoke` (the smoke test was run separately and passed). `deployment.json` records `imageDigest` equal to the local image ID; no registry-side digest is recorded locally. Not available locally: the new embedding-worker task-definition revision, loader attempt 6 counters.

MANUAL ACTION REQUIRED: the human confirms the `--skip-smoke` point at the gate; decides the teardown; writes `human-gate.md` and `commit.txt`. The two new files postdate the 13:04:05Z evidence archive.
