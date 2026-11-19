# Phase 14 work orders P14-WO-05a, P14-WO-05b, P14-WO-06, P14-WO-08 (orchestrator copies)

These four work orders were given to the agents inline (in the agent prompt) rather than as separate files. Their substance, as sent, is recorded here; the agents' reports are in `agent-reports/`.

## P14-WO-05a (service-engineer): synthesis v8 pin in the services contract example

Scope `modules/services/**`. Update `modules/services/src/test/resources/contract/explain-response.json`: the synthesis prompt entry `rag-synthesis-prompt-v7` → `rag-synthesis-prompt-v8` (prompts and models), sha256 `sha256:a6efa26a…846a` → `sha256:8bb3f46c19146fe018d0d48b9fa0cc8ce9766216dea849a6145a89813a4ac2da`, `counters.inputTokens` 5265 → 6322; verify each value against the code (`Prompts.Synthesis`, the `(utf8Bytes + 3) / 4` estimate); grep services for other v7 pins; run `sbt -batch services/test` in the foreground, waiting for any other sbt JVM; do not run `sbt check`; no AWS/model/network call.

## P14-WO-05b (test-engineer): synthesis v8 pin in the adversarial tests

Scope `tests/**`. In `tests/adversarial/.../runtime/P9Repair06Spec.scala` (R06-0) change the expected `rag-synthesis-prompt-v7` to `v8` and confirm the pin is still meaningful (it should pin `Prompts.Synthesis.id`, the id the runtime uses); update the matching `P9Kit.scala` doc comment; grep `tests/**` for other pins of synthesis v7 or planner v1 (id or hash); run only the affected suites in the foreground, waiting for any other sbt JVM; no production edits; no AWS/model/network call.

## P14-WO-06 (documentation-engineer): prompt ids in the docs (review condition C2)

Scope `docs/rest-api.md` and `docs/runtime-agents.md`. Update every statement naming planner v1 or synthesis v7 as the current prompt to v2 / v8 with file names and hashes recomputed from the files; keep historical passages with a short note citing P14-WO-02 and P14-WO-04; add link references; no other file; no invented results.

## P14-WO-08 (deploy-engineer): Phase 14 deployment report and release record

Write `reports/deployments/phase-14-course-2026-11-19.md` and a release record under `releases/` from the recorded local evidence only (run-status, approval records, `target/deployments`, plan records, package manifests, batch-task records, the passing smoke at `target/smoke/course-20261119T130155Z/`). No AWS call, no `--execute`. Mask the account as `********8009`; no full account ID, key, token, e-mail or IP address. Cover environment, release of record (`54260c8`), every apply with plan sha256, record and outcome, outputs, health, smoke results, loader runs, alarm states, rollback actions (none), the human's hand changes, follow-ups and risks, citing the source of every fact.
