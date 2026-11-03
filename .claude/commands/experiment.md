---
description: Route a controlled ScholarChain experiment to experiment-engineer
argument-hint: <hypothesis> <parameters> <cost-bound> <approval-record-path>
---

Route this experiment to the `experiment-engineer` subagent.

Arguments: $ARGUMENTS

Gates:

1. The work order states the hypothesis, parameters, dataset version, commit SHA, environment, and a cost bound approved by the human. Expensive scale changes need a recorded human approval before any run.
2. The experiment has a manifest under `experiments/**` or `load-tests/**` and runs through approved scripts only.
3. Raw results are stored immutably and unmodified, including failed runs, with checksums.
4. `experiment-engineer` must not change production algorithms to improve results. A discovered defect is reported under `BLOCKED-ON OWNER` to the module owner.

After the run: ask `code-reviewer` to review the manifest and raw-result integrity; route written analysis to `documentation-engineer`, which cites the raw results.
