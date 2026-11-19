# Work order P13B-B10-DOCS: Part B live-client documentation (documentation-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Sources: `reviews/part-b-round-04-b4-b7r-b1r-code-reviewer.md` P13B-R4-05; `reviews/part-b-round-07-b6-code-reviewer.md` P13B-R7-02 and P13B-R7-06; `reviews/part-b-round-10-repairs-code-reviewer.md` (open list). Everything you write must come from recorded evidence: the agent reports in `docs/agent-runs/phase-13b/agent-reports/p13b-b*.md` and `p13b-er1*.md`, the reviews, `prompts/models/models-v3.md`, `infra/terraform/README.md`, `scripts/README.md`, and the code. Invent no number. Where a value is still pending, say "see the current models page" instead of giving a number.

Territory: `docs/**` except `docs/agents.md`, `docs/agent-runs/**` and `docs/incidents/**`, plus `README.md`. Do not edit code, `prompts/**`, `infra/**`, `scripts/**` or any constitutional file.

## Changes

1. **R4-05: `docs/storage.md` and `docs/runtime-agents.md`.**
   - Change `storage-loader/9` to `storage-loader/10`. Describe what `/10` changed (`acceptedAfter`, `ownLoadIds`; the P11-R4-01 fix) from the B4 report.
   - Rollback limit: a pre-`/10` loader cannot read `/10` attempt records, so a rollback across `/10` blocks open loader runs, failing closed.
   - The live adapters, from the B4 / B4-REPAIR-01 / B4-REPAIR-02 reports:
     - sync clients over the one `url-connection-client`, SDK retries off;
     - `SecretReader` and `MessageQueue`;
     - canonical DynamoDB numbers and duplicate-key checks;
     - the `curated/entity-resolution/` prefix.
2. **R7-02 and B6: `docs/rest-api.md`.**
   - The deployed sync-to-202 hand-off: when it answers 202 and how to poll.
   - The async deadline rule `min(600 s, max(4 × sync, 3 × requestTimeoutMs))`, which is 360 s at 120 s.
   - Replay after the hand-off: 409, then 200.
   - How deployed `/readyz` differs from local.
   - Token auth through the Secrets Manager refresher.
   - **R7-06 rotation procedure:** only `AWSCURRENT` is read, every 300 s. After a rotation the new token gets 401 and the old one keeps working, each for up to 300 s. So: rotate, wait at least 5 minutes, then switch clients.
3. **`docs/embeddings.md`.** Document from the B5 reports and `models-v3.md`:
   - Voyage `voyage-4-lite`, 256 dimensions, cosine;
   - the embedding worker (`embedding-job-v1`; it runs only as the worker service; `max_workers = 1`, a gate decision);
   - `model-call-log-v2` and the per-call cost estimate (`model-price-table/2`).
4. **`docs/entity-resolution.md`.** Document from the ER1, ER1-REPAIR-01 and B6-ER-01 reports:
   - the firewalled live adjudication path: the bundled artifact derived from the frozen split `/7`; rule 1 pair ID, rule 2 endpoint key; HELD_OUT pairs skipped and never sent to a model;
   - the ER CLI accepts test doubles only;
   - the batch job's input (`curated/hadoop/<S>/<R>/phase4-jsonl/`) and its create-only output, with `manifest.json` last;
   - the call budget `min(100, --max-pairs)` counted calls, each up to 3 HTTP requests;
   - the per-call timeout: derived from the model budget (human decision 2026-11-18, P13B-B6-REPAIR-02); give no value, point to the current models page.
   - Say plainly that the held-out evaluation stays a separate single later run (Part A H1).
5. **`README.md`.** Only where it is now wrong about Part B. Examples: a line saying no live clients exist; the module list. The module graph in `README.md` must not contradict `CLAUDE.md` without saying so. If you describe the build graph `services -> core, rag, storage, entityResolution`, add that the `CLAUDE.md` text still awaits a ratified amendment (gate item G1). Do not edit the agent authority matrix.

Say in every doc touched that nothing has been called live yet (Part B is offline-tested; first live calls are Phase 14).

## Limits

- $0, no network.
- One plain Bash command per call (no `;`, `&&`, pipes, redirects, no `cd`). Never put the words "secret", "credentials" or ".key" in a Bash command; use Read and Grep tools for files that contain them.
- No sbt: another agent's sbt gate is running, and the final check of record runs later.

## Verification and report

- Run a link and path check: every repository path you cite exists (Glob or `ls`).
- Run `bash scripts/test/test-doc-citations.sh` (it reads `infra/terraform/README.md` and the scripts only).
- End with the report contract (STATUS ... NEXT GATE). List every claim that rests on a single report.
