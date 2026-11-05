# Phase evidence format

`docs/agent-runs/` is the evidence record of the agentic build. Agent reports, committed contracts, and repository artifacts are the only memory that crosses sessions.

Hidden model reasoning is not stored. A record contains the work order, the agent's final report, deterministic command output, review findings, and the human decision. It never contains chain-of-thought, scratch reasoning, or secrets.

## Layout

```text
docs/agent-runs/phase-NN/
  prompt.md            work order(s) given to the orchestrator or agents
  <agent>-report.md    each agent's final report, in the report contract
  verification.md      deterministic command output (test, validate, probe results)
  review.md            code-reviewer verdict and findings
  repair-NN.md         repair records: defect, owner, fix commit, re-review
  human-gate.md        the human decision: ACCEPTED / REJECTED / CHANGES REQUIRED
  commit.txt           accepted commit hash (recorded after the commit exists)
```

## Required content

- `prompt.md`: phase number, purpose, exact work order text, inputs, and acceptance tests.
- Agent report: STATUS, OWNER, WORK ORDER, FILES CREATED, FILES MODIFIED, COMMANDS RUN, TEST RESULTS, VALIDATION RESULTS, ASSUMPTIONS, RISKS, MANUAL ACTION REQUIRED, BLOCKED-ON OWNER, BLOCKED-ON EVIDENCE, NEXT GATE.
- `human-gate.md`: reviewer name, what was reviewed, decision, manual changes made, remaining risks, checklist, and for constitutional phases a ratification statement and the restart note.
- Probe results state the exact prompt, the observed behavior, and pass or fail.

## Ownership and rules

- The human owns `human-gate.md`, ratification statements, and `commit.txt`. Hooks block agent writes to them.
- The orchestrator may assemble agent final reports and command output here; it may not edit a human decision.
- Amendment A, option 3 (ratified in `docs/agent-runs/phase-03/ratification.md`): `docs/agent-runs/<phase>/human-gate-library-<constant>[-<artifact>].md` is the human-written approval record for a new library, sbt plugin, or meta-build library; it is human-owned like `human-gate.md`, and agents never write it.
- One project phase uses one fresh orchestrator session and normally one commit.
- No agent approves its own work. Manual interventions are recorded honestly.
- Authorship note: this file was drafted by `factory-engineer` in Phase 1 at the explicit direction of the work order. Ownership of `docs/agent-runs/**` is not assigned to an agent in the matrix; see the open question in the Phase 1 report.
