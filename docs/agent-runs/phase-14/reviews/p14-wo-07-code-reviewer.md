# P14-WO-07 code-reviewer review (final message, saved by the orchestrator; condensed excerpt, the full text is in the session transcript)

VERDICT: APPROVE WITH CONDITIONS.

Conditions: C1 save the raw logs of `test-smoke-test.sh`, `run-all.sh`, `bash -n`, `shellcheck -x` and the fail-before run (met: `verification/p14-wo-07/`); C2 the live smoke re-run is the real gate for the 202 path (see finding 3 for an evidence 404).

Findings (none blocks): 1 LOW: the `Views.scala` drift check in `test-smoke-test.sh:169` is a substring grep (the `QueryCommand.scala` read at :166 fails closed; :167 pins the documented value). 2 LOW: no new mutant for the mode check; existing smoke mutants S7-S18 still apply. 3 LOW (outside this change; service-engineer/infra-engineer): the evidence index is held in memory per task (`QueryService.scala:142-158`, filled after the SUCCEEDED write on the job path, :813-819); with more than one API task the evidence GET could reach a task that did not run the job and get 404; with one task the window is milliseconds. 4 INFO: a comment cites `docs/rest-api.md:2074` (the request example; 596 and 2084 are the response).

Verified: the script requires exactly `"asynchronous"`, with everything else in the hand-off, polling, result, evidence, replay and 401 steps unchanged; the new checks pass by hand on the captured live 202 body and Location header (`target/smoke/course-20261119T124307Z/`); the fake reads the mode from the code; refusal cases meaningful; no other `"async"` mode assumption in `scripts/**`; the job route, job view (`Views.jobJson`), states, result shape, replay and caching match what the script parses; ownership `scripts/**` only.
