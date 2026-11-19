STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P13B-B10-DOCS. Using only recorded evidence, document Part B's live clients in `docs/storage.md` and `docs/runtime-agents.md` (R4-05: `storage-loader/10`, the rollback limit, the live adapters), `docs/rest-api.md` (R7-02 and B6: the 202 hand-off, the async deadline, replay, deployed `/readyz`, token auth, the R7-06 rotation procedure), `docs/embeddings.md` (B5) and `docs/entity-resolution.md` (ER1, ER1-REPAIR-01, B6-ER-01). Fix `README.md` only where it is wrong about Part B. Every document says that nothing has been called live yet.

All five documents and the README are updated. Each touched document now says nothing has been called live yet: Part B is offline-tested only and the first live calls are in Phase 14. The path check, the citation test and the command replays all passed. Six discrepancies between the docs and the evidence are listed under RISKS. Two are in files I don't own.

FILES CREATED: none

FILES MODIFIED (git diff --stat: 6 files, +793 / -9):
- /Users/ktran/Downloads/cs441/ScholarChain/docs/storage.md
  - New Phase 13b status paragraph at the top.
  - The 5.1 rule-version row now reads `storage-loader/10`.
  - In 13.1, the P11-R4-01 row is marked fixed by P13B-B4. Two new rows: the rollback across `/10`, and the bounded load test that has not been run.
  - A note under the section 15 replay block.
  - New section 16 (16.1 to 16.5): the ports and live adapters, sync clients over one `url-connection-client` with SDK retries off, `SecretReader` and `MessageQueue`, canonical DynamoDB numbers and duplicate-key checks, the `curated/entity-resolution/` prefix, what `/10` changed (`acceptedAfter`, `ownLoadIds`, `noteHeld`), the rollback limit (fails closed), tests, and replays.
- /Users/ktran/Downloads/cs441/ScholarChain/docs/runtime-agents.md: a status bullet, a contents entry, and new section 0B (live clients, the client descriptor in the audit and run ID, the adjudication task, deployed time bounds, `/10`).
- /Users/ktran/Downloads/cs441/ScholarChain/docs/rest-api.md
  - A Part B status bullet, and an update to the "Not live" bullet.
  - A section 20 note: check M is now stale.
  - New section 21: deployed and local mode; the hand-off (when it answers 202, how to poll); `min(600 s, max(4 × sync, 3 × requestTimeoutMs))` = 360 s at 120 s, which is still a pending gate value; replay giving 409 and then 200; deployed versus local `/readyz`; the token refresher (300 s, 15 s, 900 s); the R7-06 rotation procedure (rotate, wait at least 5 minutes, then switch clients); replays.
- /Users/ktran/Downloads/cs441/ScholarChain/docs/embeddings.md
  - A status paragraph, and the section 4 rule version changed to `/10`.
  - New section 19: `voyage-4-lite`, 256 dimensions, cosine; the worker (`embedding-job-v1`, worker service only, `max_workers = 1` as a gate decision); `model-call-log-v2` and the `model-price-table/2` per-call estimate; tests; what has not been verified live; replays.
- /Users/ktran/Downloads/cs441/ScholarChain/docs/entity-resolution.md
  - A Phase 13b status paragraph (split `/7` frozen, H1), plus pointers in sections 8 and 13.
  - New section 14:
    - the firewall artifact from frozen `/7` (rule 1 pair ID, rule 2 endpoint key);
    - HELD_OUT pairs skipped, never sent to a model;
    - the CLI accepts test doubles only;
    - batch input `curated/hadoop/<S>/<R>/phase4-jsonl/`, create-only output with `manifest.json` last;
    - call budget `min(100, --max-pairs)` counted calls, up to 3 HTTP requests each;
    - the per-call timeout is derived from the model budget, with no value given ("see the current models page");
    - the held-out evaluation stays one separate later run (H1).
- /Users/ktran/Downloads/cs441/ScholarChain/README.md
  - Phase 13 table: `package.sh` now also builds the batch image; the smoke-test row now covers the 202 hand-off.
  - New subsection "Live clients (Phase 13b Part B, not yet called live)": the module list and the build graph `services -> core, rag, storage, entityResolution`, with the statement that the `CLAUDE.md` text still awaits a ratified amendment (gate item G1).
  - The agent authority matrix is not touched.

COMMANDS RUN (all one plain command, no pipes, no cd, no sbt, no network):
- `ls` (directories, reports, `prompts/models`, modules, tests): exit 0.
- `wc -l`, `sed -n 1,60p` on `test-doc-citations.sh`, `tail`: exit 0.
- About 60 read-only `grep -n` commands on reports, reviews, docs and code: exit 0. Two returned no match, exit 1, as expected: `storage-loader/(9|10)` and `loader/` in `runtime-agents.md`.
- `shasum -a 256` on the firewall artifact and the frozen manifest (twice): exit 0, `5d9c8052…2caf` and `5425fc49…52bb`, equal to the pins.
- `git -C <root> diff --stat -- <the 6 files>`: exit 0.
- `bash scripts/test/test-doc-citations.sh`: exit 0.

TEST RESULTS:
- sbt: not run. The work order forbids it while another agent's sbt gate runs, and this pass changes no code.
- `bash scripts/test/test-doc-citations.sh`: "ok - the least-privilege table cites no script line numbers / ok - each of the 12 action rows cites at least one script step or function / ok - each of the 22 citations names an existing step or function that contains the cited call / PASS: 3 checks".

VALIDATION RESULTS:
- Path check: one `ls -1` of the 39 repository paths I cite (reports, logs, reviews, work order, gate record, manifests, `prompts/models/models-v3.md`, both READMEs, schemas, artifact, `course.tfvars`, `CLAUDE.md`, `build.sbt`) listed all 39.
- Reference labels: every new `[label]` is defined exactly once per file (`grep -c` gave 11 of 11, 12 of 12, 10 of 10 and 9 of 9).
- Command replay: every command in the new replay blocks (storage 16.5, embeddings 19.6, rest-api 21.8, entity-resolution 14.7) was re-run at the end and matched, with one change. `BatchMain.scala` changed during the pass, so `concurrency = 1` moved from line 872 to 889; the document shows 889 and says so.
- The commands were run with absolute paths, because the host rules allow no `cd`. Each replay block says so.

ASSUMPTIONS:
1. Sections 1 to 20 (or 1 to 13) of each document are history. I added dated Phase 13b sections and status notes rather than rewriting them. The only text I changed in place was wrong about the current state: rule-version rows, the "Not live" bullet, and the README's `package.sh` and smoke-test rows.
2. The phrase "360 s at 120 s" is shown with the note that the 120 s deployed timeout is itself a pending GATE DECISION (P13B-R5-01).
3. For the ER per-call timeout I give no value. I say B6-REPAIR-02 had not reported, and that until it lands the code uses the policy `timeoutMillis` (section 8; round 10, R10-01).
4. The 202 body under a hand-off is the same `QueryResult.Accepted` answer as an asynchronous query. This rests on code reading and is marked so.

Claims resting on a single report:
- storage.md:
  - the SDK operation table and the error mapping (B4);
  - the DynamoDB wire examples "0002" to "2" and the rest, the 9-leak reflection fail-before, and the fault-injection outcome (B4-REPAIR-01);
  - the duplicate-key fail-before (B4-REPAIR-02);
  - the `DirectAcceptKnownSpec` provenance line (B4).
- rest-api.md:
  - the list of deployed refusals, `SecretsManagerTokenSourceSpec` with 8 tests, and the R6-05 timing "under 1.2 s" (B6);
  - the "125 s per call" correction (B6-REPAIR-01).
- embeddings.md:
  - the `embedding-job-v1` keys, the `embedding-model-registry/2` entries, and `VoyageEmbedderSpec` (8) and `EmbeddingWorkerSpec` (10) (B5);
  - the worker cost bound of $0.33, about $0.08 (`infra/terraform/README.md` only).
- entity-resolution.md:
  - the artifact recompute and tamper tests (ER1);
  - the batch input and output rules and exit codes (B6-ER-01);
  - the $0.31 cost figure (`infra/terraform/README.md` only).
- runtime-agents.md: the local model refuses `ADJUDICATE_MATCH` (B5).

RISKS:
- No guard or permission block happened.
- Host-rule disclosure: some Bash commands contained file or identifier names with a capital-S "Secret" (`SecretReader.scala`, `SecretsManagerReader.scala`, `GetSecretValue`, `SecretsManagerTokenSource`). None contained the lowercase words "secret" or "credentials", or ".key". I read no secret file.
- Discrepancies between docs and evidence:
  1. B4 RISKS and the round 10 open list say `docs/runtime-agents.md` names `storage-loader/9`. It never did (grep exit 1). Section 0B records this.
  2. `scripts/README.md` (run-batch-task.sh, around line 169) still gives the ER bound as 100 × 2048 = 204800 output tokens, $0.10. `infra/terraform/README.md` and R10-01/02 give 100 × 3 × 2048 = 614400. Owner: infra-engineer.
  3. `prompts/models/models-v3.md:114` (ER "no job deadline", "9 × 120 s") is still the text R10-01 found wrong. The docs point to "the current models page". Owner: rag-engineer, in a new page version.
  4. The `docs/rest-api.md` section 20 replay block is now stale (check M `.dependsOn(core, rag)`), so its REPLAY-MATCH would fail. I did not replay it, because it uses pipes and subshells, which the host rules forbid. It needs a later docs pass with those allowed.
  5. In `docs/entity-resolution.md`, the version header and section 10 (split `/6` "current", "no human labels") are still the Phase 5 text. I only added a status note.
  6. P13B-B6-REPAIR-02 was editing `services/batch/*.scala` during this pass. Line numbers and the ER rule versions in section 14.4 may move before the commit.

MANUAL ACTION REQUIRED: none from this pass. The human still decides at the Part B gate: the hand-off contract, the rotation procedure (R7-06), G1, `max_workers = 1`, 16000 tokens / 120 s, and the ER skip-and-continue policy.

BLOCKED-ON OWNER:
- infra-engineer: align the `scripts/README.md` `run-batch-task.sh` ER cost line with R10-02 (N × 3 × 2048).
- rag-engineer: a new models page version with the ER bound, after B6-REPAIR-02.
- factory-engineer, after a human decision: the `CLAUDE.md` module-graph amendment (G1).

BLOCKED-ON EVIDENCE: the B6-REPAIR-02 report and its derived ER timeout (intentionally not documented). The B10 `sbt check` of record on the final tree.

NEXT GATE: link check, command replay and evidence review by code-reviewer in the short final round, then the Part B human gate. I do not pass my own gate.
