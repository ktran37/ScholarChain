# P14-WO-04 (rag-engineer): synthesis prompt v8 states the whole output format (gap S1)

Owner: rag-engineer. Paths: `modules/rag/**` and `prompts/**` only. Pins in other owners' files are reported as `BLOCKED-ON OWNER` with the exact change (expected: test-engineer `tests/adversarial` `P9Repair06Spec` R06-0; service-engineer `modules/services/src/test/resources/contract/explain-response.json` and any other services pin).

## Context

Builds on P14-WO-02 (uncommitted working tree; do not undo it): planner prompt v2, `ModelFailureLog`, the conformance spec and `MiniJsonSchema`. The deployed client sends no JSON schema (`structuredOutputs = false`), so the model sees only the system prompt. code-reviewer (`docs/agent-runs/phase-14/reviews/p14-wo-02-03-code-reviewer.md`, finding 1, MEDIUM) found that `rag-synthesis-prompt-v7` (`Prompts.scala:73-99`) never states the output shape `{"claims":[{"text","evidenceIds","assertions":[{"kind", ...}]}]}`, never names `researcherId`, `otherResearcherId`, `yearRange`, `workId`, never says `value` is a string or that `window`/`yearRange` match `^[0-9]{4}-[0-9]{4}$`, and never says no other key is allowed at any level; rule 3 ("with its kind, researcher, metric and window") invites a key named `researcher`. The P14-WO-02 S1 check counts a key as named when it appears as any English word, so it passes falsely. Human decision (chat, 2026-11-19): fix S1 before the next deploy.

## Do

1. Add `rag-synthesis-prompt-v8` (`prompts/synthesis/…-v8.md`, keeping v7 unchanged and pinned, the same way planner v2 keeps v1): v7 plus rules that state the complete `rag-synthesis-output-v1` format at every level: each key with its type, whether it may be null or empty, its bounds and patterns, which keys are required, that no other key is allowed anywhere, and the assertion `kind` values with the keys each kind uses. Fix rule 3's wording so it names the real keys. Do not change the output schema or its version unless a confirmed schema/decoder mismatch forces it (then say so).
2. Strengthen the conformance checks for BOTH the planner (v2) and synthesis (v8) prompts: each schema key must appear as an explicit key statement in the prompt's format rule (for example a `- key:` line or a backticked key with its type), not as an English word. The check must fail on v7 and pass on v8 (show the fail-before output), and must still pass on planner v2 (amend planner v2's rule 9 wording only if the stricter check shows a real omission; keep v1 pinned).
3. Add synthesis conformance fixtures: realistic schema-valid replies for the coauthors smoke question (claims with COAUTHOR-style assertions using `researcherId`/`otherResearcherId`/`yearRange`/`workId`, a string `value`) and for a ranking answer, validated against the schema file with `MiniJsonSchema` and decoded by the synthesis decoder. Also report whether a number in `value`, or a reply wrapped in a ```json fence or prose, is refused (do not loosen the decoder in this work order; report it as a finding with a proposed change).
4. Update every pin inside your paths (`PromptFilesSpec`, the descriptor-fallback audit pin, prompt-ID expectations, the models page only if a pinned constant changes). For pins outside your paths, give the exact values (prompt id, sha256, token estimates) in `BLOCKED-ON OWNER`.
5. Run `sbt -batch rag/test` in the foreground with real output; save raw logs under `modules/rag/target/p14-wo-04/` (fail-before, after). Run `sbt -batch check` only if no out-of-path pin is affected; otherwise report the expected failures exactly.

## Do not

- No live model, AWS or network call; no credentials; no change outside `modules/rag/**` and `prompts/**`.
- Do not loosen the synthesis decoder, the claim verifier, evidence-ID rules, or the unknown-key refusal; do not let model text reach a log or store.

## Report

The structured contract (STATUS ... NEXT GATE).
