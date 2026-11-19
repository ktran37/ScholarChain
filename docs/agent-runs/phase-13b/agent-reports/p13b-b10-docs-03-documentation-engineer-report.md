STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P13B-B10-DOCS-03. In `docs/entity-resolution.md` and `docs/runtime-agents.md`, change the ER version and admission text to match service-engineer's B6-REPAIR-03/04 report. The job version becomes `services-er-job/3` and the adapter becomes `services-er-adjudicator/4`. No call starts with less than one call's timeout plus the 60 s reserve left (435 + 60 = 495 s). Add what that means at `--max-seconds 495` and at `--max-minutes 11` (540 s). Record that the ER `promptVersion` now has one `sha256:` prefix (`<id>@sha256:<hex>`). Re-run the replay commands.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/docs/entity-resolution.md (section 14 header and sections 14.4, 14.5, 14.7):
  - The source header now cites the B6-REPAIR-03/04 report and both work orders.
  - 14.4: new text for the `/3` and `/4` bumps (`services-batch-main/3` unchanged). New bullet on the one-prefix prompt version: the fail-before value, and the change to the cache key, configuration digest and run ID (report ASSUMPTIONS 2).
  - 14.5: the admission rule now includes the reserve, with the code expression, the R11-01 human decision "Fix it now (Recommended)", and the boundary test (494999 ms gives 0 calls, 495000 ms gives 3) plus its fail-before.
  - 14.5: new bullet "At the exact floor no call starts". At 495 s no call starts in practice; 540 s leaves about 45 s (report ASSUMPTIONS 3).
  - 14.5: the version-bump line shows the old and the current versions.
  - 14.5: the test-evidence bullet now says REPAIR-03 `sbt -batch check` exited 0 (services 214), and that REPAIR-04 has no passing `sbt check` yet (exit 1, disk full; `services/test` 215 passed).
  - 14.7: replay block refreshed (see below).
- /Users/ktran/Downloads/cs441/ScholarChain/docs/runtime-agents.md (section 0B):
  - Header note for DOCS-03.
  - The ER per-call timeout bullet now has the reserve rule, what happens at 495 s and 540 s, the one-prefix `promptVersion`, the versions in force (`/4`, `/3`, `services-batch-main/3`), and the missing REPAIR-04 check.
  - New reference definition `[p13b6r34]` pointing to `agent-runs/phase-13b/agent-reports/p13b-b6-repair-03-04-service-engineer-report.md`.

COMMANDS RUN (all exit 0):
- Replayed every command in the 14.7 block, one plain command each, with absolute paths:
  - `shasum -a 256` on the firewall artifact and the split manifest: output unchanged.
  - `grep` for `PinnedArtifactSha256|FrozenManifestFileSha256`: unchanged.
  - `grep "val Names"`: unchanged.
  - `grep -F "[counts-only]"`: unchanged.
  - `grep` on the `ErCallTimeout` vals: the lines moved from 42/44/45/46 to 44/46/47/48, values unchanged. Doc updated.
  - `grep "val RuleVersion: String"` on `LanguageModelAdjudicator`: now `43: ... "services-er-adjudicator/4"`. Doc updated.
  - `grep` for the job `Version`: now `590: ... "services-er-job/3"`. Doc updated.
  - `grep "^readonly ER_"` on `scripts/run-batch-task.sh`: unchanged.
  - `shasum -a 256 prompts/models/models-v4.md`: unchanged, a2e16c29...cd44.
  - `grep "val CodeVersion: String"` on `BatchMain`: `354: ... "services-batch-main/3"`, unchanged.
- New replay commands, added to the block with their output:
  - `grep -n "def promptVersion"` gives line 46, `s"${prompt.id}@${prompt.sha256}"`.
  - `grep -n -F "\"sha256:\" + hex(digest)"` on `modules/core/.../Hashing.scala` gives line 50.
  - `grep -n "val needMs"` on `EntityResolutionJob.scala` gives line 272, `b.callTimeoutMs.toLong + ErCallTimeout.ReserveMs`.
- Read-only checks: `grep -rn "def sha256"` on rag main, `grep -rn "def textHash" -A3` on core main, `grep -rn "Fix it now"` on run-status and work orders.
- Stale-text grep on both docs: only historical `/2` and `/3` mentions remain, each labelled as history.
- `grep -rln` for the old versions in `docs/embeddings.md`, `docs/rest-api.md`, `docs/storage.md` and `README.md`: no matches.
- Path check `ls` on 7 cited paths: all exist.
- `bash scripts/test/test-doc-citations.sh`: exit 0.
- One failed call: a `grep` with `--include=*.scala` failed in zsh with "no matches found". It was rerun without the flag.

TEST RESULTS: `bash scripts/test/test-doc-citations.sh` printed "PASS: 3 checks (infra/terraform/README.md deployment-role citations; read-only)". sbt was not run, because the work order forbids it and the change is prose only.

VALIDATION RESULTS:
- Path check: all exist.
  - `docs/agent-runs/phase-13b/agent-reports/p13b-b6-repair-03-04-service-engineer-report.md`
  - `work-orders/P13B-B6-REPAIR-03-service-engineer.md`
  - `work-orders/P13B-B6-REPAIR-04-service-engineer.md`
  - `part-b/run-status.md`
  - `modules/services/target/p13b-b6-repair-03/sbt-check.log`
  - `modules/core/src/main/scala/org/scholarchain/core/Hashing.scala`
  - `ErCallTimeout.scala`
- The new `[p13b6r34]` link resolves relative to `docs/`.
- Every replayed output matches the doc text as now written.
- Claims that rest on the single B6-REPAIR-03/04 report, with no other source:
  - the boundary-test counts (494999 ms gives 0, 495000 ms gives 3) and the fail-before (3 obtained, 0 expected);
  - the R12-03 fail-before value `...@sha256:sha256:0c72e55b…3978`;
  - "at exactly 495 no call starts in practice" and "about 45 s at 540 s" (report ASSUMPTIONS 3, by reasoning, not by a test);
  - cache key, digest and run ID change (ASSUMPTIONS 2);
  - REPAIR-03 check exit 0 with services 214; REPAIR-04 `services/test` 215 and check exit 1 on a full disk.
- The versions, the reserve expression and the prompt-version code were also confirmed by replaying the code lines. The decision "Fix it now (Recommended)" was confirmed in `run-status.md` line 311 and in the REPAIR-03 work order.

ASSUMPTIONS:
1. The "540 s" for `--max-minutes 11` keeps the existing sourcing from B7-FOLLOW-06 ("BatchMain then gets 540 s appended"); the new report repeats it.
2. The old versions `/2` and `/3` stay in the text as labelled history, not deleted, so the version trail is still readable.
3. Adding the REPAIR-04 "no passing sbt check yet" state is part of reporting the evidence honestly. The work order did not ask for it, and it should be updated once a passing check exists.

RISKS:
- No guard or permission block.
- The only REPAIR-03 check log cited is a build-directory copy (`modules/services/target/...`). It can be cleaned, and it is not archived under `docs/agent-runs/phase-13b/part-b/verification/`; the doc says so. The REPAIR-04 check log is in a temp folder only (per the report).
- When rag-engineer edits `prompts/models/models-v4.md` for the reserve, its sha256 in the 14.7 replay block (a2e16c29...cd44) goes stale and must be replayed again.

MANUAL ACTION REQUIRED: none from this work order. The report's own items still stand: free disk space and rerun `sbt -batch check` for REPAIR-04, and archive the evidence logs.

BLOCKED-ON OWNER: none. Follow-ups outside my territory, for routing:
- rag-engineer: `prompts/models/models-v4.md:116` (reserve wording);
- orchestrator: archive `modules/services/target/p13b-b6-repair-03/` and `.../p13b-b6-repair-04/` under `part-b/verification/` so the docs can cite archived evidence.

BLOCKED-ON EVIDENCE: none for this doc change. There is no passing `sbt check` for B6-REPAIR-04 yet; the doc states this rather than claiming a pass.

NEXT GATE: link check, command replay and evidence review by the orchestrator and code-reviewer (documentation-engineer primary gate). Then the B10 check of record and the Part B human gate. I do not pass my own gate.
