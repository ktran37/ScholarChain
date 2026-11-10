# Phase 5 human decisions received 2026-11-07

Orchestrator transcription of the human's message, verbatim in substance. Not an approval of the gate; not a ratification; not a commit authorization.

1. F1 (identity): FORBID merging distinct author positions within the same source record, even when they share an ORCID. Treat that identifier inconsistency as a conflict requiring review. Enforce consistently in pair decisions and clustering. Do not confuse this with deduplicating repeated copies of the same author mention.
2. F11 (evidence): CAP evidence items. domain-engineer defines a documented, configurable bound with a safe default and boundary tests. Never silently truncate evidence: reject oversized input explicitly, or preserve overflow through an auditable reference.
3. Reviewer names: NARROW IT. After normalization, reject obvious tool, model or placeholder names when they are the entire reviewer value, rather than names containing those words. Add positive tests for real-looking names such as "Anna Mistral" and negative tests for standalone tool identities. State clearly that name validation cannot prove human authenticity.
4. Manifest format: YES, bump the applicable format or schema version and update readers, compatibility handling, tests and documentation. Avoid unrelated version bumps.
5. Adversarial test dependency: KEEP adversarial -> entityResolution as a test-only dependency. This confirms the implementation choice. It does NOT ratify the unseen H7 patch and does NOT authorize a commit. The exact patch and verified hash stay in the prepared ratification draft.

Follow-up decisions (human, 2026-11-07, second message; not final acceptance, not a commit or deployment authorization):
- Resolver version: YES, keep er-resolve/9.
- Review tool: RECORD the reviewer-validation change now; bump the applicable review-tool version at the planned post-expansion regeneration. Document the interim difference so current artifacts are not misrepresented as using the new version.
- Evidence-cap configuration: option (a), REQUIRED with no implicit configuration default. Keep the bounded code-level safety limit and document the distinction.
- Working method: approval-only workflow; prepare complete decision packets; never fabricate human-reviewed labels; no protected-record bypass; consolidate remaining approvals into one packet after independent work.

Acceptance of the consolidated packet recommendations (human, 2026-11-07, message "accpet" after the orchestrator's recommendations):
- D1 data expansion: A (approve as drafted; committed-sample bounds unchanged). The expansion record must still be saved by the human at docs/agent-runs/phase-05/human-gate-data-expansion.md; no agent writes it.
- D2 labels: A (the human will label the final 200-pair batch).
- D3 surname policy: B (narrow). STOP refusing as whole values: Na, Bard, Auto, Entity, Resolution, System, Model. KEEP refusing as whole values: Test, Human, Name, Unknown; Claude, Mistral, Bot, Agent, Tool, Gemini, Copilot; Opus and Haiku (AI model names; a residual cost is recorded: a real person with one of these surnames cannot sign labels until a human-override process exists). FixtureTokens (Mock, Dummy, Synthetic, Fixture) stay token-level. Name validation stays best-effort.
- D4 "ai" as a tool word: A (keep the documented known limit).
- D5 configured evidence bound: A (keep informational; no production wiring in this phase).
- Acceptance is NOT the gate, NOT a commit, NOT a deployment, NOT a cost approval, and NOT Phase 6.
- "N/A" (human, 2026-11-07, choice A): keep the raw placeholder "N/A" REFUSED; the surname "Na" stays ACCEPTED (D3). Implemented as a rule on the raw value before folding.

Expansion decision (human, 2026-11-07, pasted instruction): choose (b). Defer the final queue regeneration; prepare a bounded OpenAlex retry work order. Keep all limits unchanged. Count previous downloads (260,337 bytes) toward the cumulative 10,000,000-byte budget (remaining 9,739,663). Honor Retry-After and stop rules; no bypass, no alternate credentials or endpoints. DBLP stays excluded until its terms are verified normally. Approved: title overlap >= 0.5 plus the same venue as a candidate-selection heuristic for Crossref pairs, provided the exact similarity calculation, venue comparison and provenance are documented; this is NOT a NON_MATCH label. Report separately: works retrieved; candidate pairs generated; independently human-reviewed negatives (none yet). Do not claim the hard-negative target is met from 30 works / 15 proposed pairs. "Committed sample files" means repository sample files under datasets/samples, NOT a Git commit; no Git commit is authorized. Not final acceptance; no increased limits, costs, deployment or Phase 6.

Gold-set choice (human, 2026-11-07, message "A"): Option A in drafts/human-actions/PREPARED-evaluation-requirement-options.md — keep the requirement of at least 200 distinct manually reviewed pairs; the human labels the final batch. No requirement change; no external gold set. The packet's signature block is NOT filled by the orchestrator.

Expansion fallback choice (human, 2026-11-07, message "3"): option 3 = Crossref author-name queries for strata A and C, inside the already-approved Crossref source. Before ANY query: re-verify Crossref terms (record condition 5.1) and present a scope packet for approval. No fetch is authorized by this choice alone. OpenAlex retry attempt (P5-WO-34) ended BLOCKED (HTTP 429, Retry-After 31 s; cumulative 260,590 bytes).

Crossref retry packet (P5-WO-35): human chat reply "i accept" (2026-11-07) = acceptance of the orchestrator's recommended defaults D1 to D10. The authorizing record for network queries must be a human-written file: docs/agent-runs/phase-05/human-gate-crossref-author-retry.md (not yet saved at the time of this entry). No query has been sent.

Expansion shortfall decision (human, 2026-11-07, message "a"): option (a) accept the shortfall. Coverage stays at 30 committed works (stratum B). The CJK author-name and common-surname targets are reported as UNMET. No further OpenAlex or Crossref retry is authorized. The retry script is not run again.

Queue and versioning decisions (human, 2026-11-07, pasted):
1. Keep the existing queue and frozen batch unchanged. Do not regenerate merely to change a version label. This does NOT confirm manual labeling or that the evaluation requirement is satisfied.
2. Do not leave changed reviewer-validation behaviour permanently unversioned. Distinguish the artifact-generation version from the current validation-tool version; prepare a consistent versioning solution without altering frozen pair IDs or hashes unnecessarily.
3. Perform the read-only integrity check (reproduce in a separate temporary directory only; compare complete queue, batch membership, ordering, manifests and hashes against recorded generation rules and versions; distinguish reproducibility with the original generator from compatibility with current code; report differences before changing anything).
Also: investigate the future retrieval date from logs and response metadata (correct only if the true date can be established; otherwise mark unverified; never invent a date); explain why the 30 expansion works do not reach the queue builder (implementation gap against the approved record, or approved scope limitation); if integration would change the frozen batch, prepare one concrete proposal with benefit, affected artifacts and migration, overwriting nothing. No network acquisition, Git commit, cost, deployment or Phase 6. Acceptance of shortfalls does not waive the evaluation gate.

Consolidated packet decisions (human, 2026-11-08, pasted; implementation decisions, NOT Phase 5 acceptance):
1. Validator version: bump NOW; must not rewrite the frozen queue or batch.
2. Split manifest: splitVersion 6 for the metadata/provenance change; document compatibility; test reader/writer; do not alter split assignments.
3. toolVersion: YES, retained as the artifact-generation version; record validatorVersion separately.
4. First validator version: review-label-validator/1 unless it already exists (verify uniqueness; document its behaviour).
5. Hash tests: YES, pin existing queue and batch hashes as HISTORICAL reproducibility fixtures, not invariants for future datasets; new expansion outputs get their own manifests and hashes.
6. Snapshot: prepare a complete local archival snapshot before modifying the generator (done: ~/Documents/ScholarChain1-archive/snapshot-20261108T015334Z, outside the repository, with SHA-256 inventory, git HEAD d8d3bff, git status and restoration guide). No staging or commit authorized; any committed baseline needs a separate approval request.
7. Expansion integration: APPROVED engineering repair so the 30 acquired works reach the queue builder, in a NEW directory modules/entity-resolution/review-queue-expanded-v1/. Preserve the existing queue and batch. Verify no labels exist for the new output first. No further network acquisition. Record provenance, deduplication, source and candidate counts, selection rules and hashes; test that the expansion records affect the intended candidate path; report actual coverage (not assume true negatives). Freeze the replacement batch only after integration, provenance validation and relevant review.
8. Retrieval date: approve only with evidence. Evidence: the request ledger records explicit UTC timestamps (2026-11-08T00:04:17Z to 00:07:54Z). Keep "2026-11-08", state timezone UTC and the window, and record the caveat that the clock is the machine clock (not externally verified). No local-to-UTC conversion. Quarantine not required because the instant is established by the log.

Ledger row 8 records the Crossref correction-notice probe at `2026-11-08T00:04:17Z`. The probe is part of the broader request history and falls outside the manifest’s `00:07:07Z`–`00:07:54Z` UTC window, which is based on the two candidate-pool list pages and the 30 committed-record requests. Whether the eight Crossref requests occurred before or after the stop decision remains unresolved.

Workflow: no protected-record bypass; no fabricated labels or signatures; the re-frozen batch does not satisfy the human-label requirement; the gold-set proposal remains open.

Split-version decision (human, message "A"): keep the stricter behaviour. A split manifest with an unknown splitVersion (for example "x") is refused by evaluate, check-split and candidate-recall, and the pinned adversarial test (ErpRound15EvaluationSpec, D5) is updated to expect that refusal with a stated reason. This supersedes the earlier pinned characterization that accepted "x".

Match-policy and labeling message (human, 2026-11-08, pasted): (1) Work-version policy for expansion pairs: a separately identified correction, erratum, retraction notice, comment or reply is a distinct work from the original; different versions of the same intellectual work may MATCH when source evidence establishes that relationship; an updated original record is not automatically a separate notice; ambiguous relationships remain UNSURE. This is the policy, NOT blanket approval of labels for the 98 pairs; candidate categories such as HARD_NEGATIVE are not ground-truth labels. (2) The human will NOT manually label a CSV and does not supply 200 labels; approval of policy is not human review of individual pairs. Prepare one proposal: (a) a suitably licensed, source-traceable existing human-reviewed gold set, or (b) an explicit evaluation-requirement amendment stating which claims and gates remain unsupported. No additional data acquisition without authorization; no fabricated reviewers, timestamps or labels. (3) N/A reviewer: not inferred from this message; quote the field, its meaning and the proposed behaviour in the packet. (4) Retrieval date: check 2026-11-08 UTC against the request-log timestamps and their reliability; explain the future-looking date, or mark unverified and disclose its effect on provenance. (5) Complete independent review of WO-41, WO-42, WO-43, verify round-44 evidence; no staging, commit, further network acquisition, cost, deployment or Phase 6.

Approval packet choices (human, 2026-11-08, message "1 M1, 2 b, 3 N1, 4 D1, 5 B1"):
- M1: record the 12 notice/original pairs as source-established relationships only (documentation record, not labels). No label is written.
- b: evaluation-requirement amendment. The human writes the amendment record (protected; not written by agents). The final report must state the unsupported claims: precision, recall and F1 against human labels; confusion matrices by task and path; error analysis (10 FP and 10 FN); threshold sensitivity on labels; calibration and held-out split on labels; the human-reviewed negative count (zero); the CJK and hard-negative coverage targets; real-model LLM metrics (NOT RUN). Approval does NOT authorize labels, a batch freeze, or any claim that the gate is met.
- N1: keep the raw reviewer value "N/A" refused (Labels.scala RawPlaceholders, lines 333-344). No code change.
- D1: accept the retrieval date 2026-11-08 in UTC, with the machine-clock caveat stated in the sidecar. No change.
- B1: keep the original frozen batch. Do not freeze the expansion queue or any replacement batch.
Not approved by this record: final Phase 5 acceptance, staging, commits, network acquisition, costs, deployment or Phase 6.

Routing (orchestrator, 2026-11-08): 1 and 3 and 4 to entity-resolution-engineer; 2 to domain-engineer then test-engineer; 5 recorded, no agent action beyond the existing edge.
