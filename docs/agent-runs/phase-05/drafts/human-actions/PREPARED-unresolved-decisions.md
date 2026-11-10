# Unresolved decisions — PREPARED DRAFT

DRAFT — NOT APPROVED. Recommendations only. Leave the "Your decision" lines blank; the orchestrator does not select options. Written 2026-11-07.

Settled decisions are not repeated here (labeling wording, work-version convention, UNSURE handling, 60/40 grouped split, cross-script option b, HELD_OUT refusal default, Phase 4 JSON-lines intake, bounded expansion direction, DOI-conflict conservatism, real-model metrics NOT RUN). Those are recorded in [run-status.md](../../run-status.md).

## U1. Guarded pairs (RI-D1 / RI-D4)

- **Quoted behavior (code):** guarded pairs are not ACCEPTED or REJECTED by score; they stay UNRESOLVED unless a validated exact researcher identifier agrees with no authoritative conflict. Pinned tests still say "awaiting human decision" for RI-D1/RI-D4 (single constant `ResearcherRules.StructuralRules`).
- **Recommendation:** keep guarded pairs UNRESOLVED, and split the constant so RI-D1 and RI-D4 can be decided separately.
- **Consequence:** more UNRESOLVED outcomes and a lower automatic accept rate; no silent merges.
- **Your decision:** ______

## U2. Bridge-cluster characterization

- **Quoted state:** A-B merge by ORCID; B-C by score; A-C is guarded UNRESOLVED yet all three form one cluster.
- **Recommendation:** document it as a known transitive case and flag the cluster for review, rather than changing the clustering.
- **Consequence:** the cluster can carry an unresolved edge; Phase 6 must keep review flags (already required).
- **Your decision:** ______

## U3. Semantic Scholar author IDs in the qualifying list

- **Quoted state:** Semantic Scholar author ids are in the qualifying identifier list, but intake cannot carry them today.
- **Recommendation:** remove them from the qualifying list until intake carries them.
- **Consequence:** fewer guarded pairs can qualify on that identifier; no false merges introduced.
- **Your decision:** ______

## U4. RI-D3 retained provisionally

- **Quoted state:** RI-D3 retained provisionally (accuracy unestablished), per your 2026-11-06 item 6.
- **Recommendation:** keep it provisional until the final labeled evaluation measures it; report its metrics separately.
- **Consequence:** its accuracy is unproven until then.
- **Your decision:** ______

## U5. Directory-input contract (not yet in the repository)

No directory-input contract text exists in the repo or the Phase 5 drafts (checked 2026-11-07). Proposal for your decision:

- **Supported files:** `*.jsonl` and `*.json` only; other extensions are ignored and counted.
- **Traversal:** the named directory only; no recursion unless you choose it; symbolic links are not followed.
- **Ordering:** lexicographic by path, so output is deterministic.
- **Exclusions:** hidden files (leading dot) and files named `*label*`, `*.csv`, `*.tmp`.
- **Error behavior:** an unreadable or non-UTF-8 file fails the whole run with exit 2 and writes nothing; a malformed line fails the run and records its path and line number.
- **Recommendation:** adopt this, with recursion off.
- **Consequence:** a non-recursive scan may miss files placed in subdirectories; no partial output is written on error.
- **Your decision:** ______

## U6. Real-model LLM metrics

- **Quoted state:** real-model LLM metrics are NOT RUN unless separately authorized and measured.
- **Recommendation:** keep NOT RUN for this phase; if you want them, authorize a bounded run with its cost cap.
- **Consequence:** the LLM adjudication path is validated structurally only, not measured.
- **Your decision:** ______
