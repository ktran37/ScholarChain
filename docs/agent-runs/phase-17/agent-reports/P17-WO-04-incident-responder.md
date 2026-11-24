# P17-WO-04 incident-responder, round 2 (final report, saved by the orchestrator; repository paths made relative)

STATUS: DONE
OWNER: incident-responder
WORK ORDER: P17-WO-04 (Round 2). Write two CLOSED incident records under docs/incidents/ from archived evidence only: the planned Experiment F poison-message exercise and the unplanned B4 Neptune out-of-memory failure.
FILES CREATED:
- docs/incidents/INC-2026-11-21-embedding-poison-message.md
- docs/incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md
FILES MODIFIED: none outside the two new files. Each was written twice with the Write tool; the second version corrects citations and wording.
COMMANDS RUN: none (Read and Write tools only). Three Reads returned "File does not exist": `summary.json` and `stages/loader/stage-result.json` under the B4 raw-run-01 copy, and `docs/incidents/README.md`. Neither record cites them.
TEST RESULTS: not run. These are documentation records, and P17-COMMON rule 4 forbids sbt, check.sh and Docker builds here.
VALIDATION RESULTS:
- Both records have all the fields the work order lists, plus provenance. Unsupported items say "not recorded". I took the field list from the work order and did not read README "Incident and rollback requirements".
- Link targets: I opened every linked file with Read, so each path exists. Some were opened only in part. No link checker was run. The three heading anchors into docs/experiments.md were derived by hand from the headings.
- Derived values were worked out by hand and are labelled derived: durations, alarm delays, 14 of 18 worker runs without messages, ledger version sequence.
- Both files were written without an account ID, secret, e-mail, home path or personal name; not scanned.
Points a reviewer should know:
- Incident 2 root cause is stated as hypotheses. H1 (out of memory on db.t4g.medium) is "supported"; a data error is "not supported".
- H3 is "open". The diagnostic pass's failed nodes load reached totalRecords 581,200, and its only listed failed feed is `Work/part-00000.csv`, not Researcher. So further RESUME passes might have completed on the same instance; this was never tested. `run-status.md` line 449, "Every RESUME pass failed the same way", is not shown for passes before storage-loader/13.
- H4 (parallelism alone was the fix) is "not shown", because parallelism and instance class changed together.
- Incident 2 user impact is "not recorded". By code reading of the current tree, graph reads do not filter on the active run (`NeptuneLoad.scala` lines 458-461), so partly loaded B elements could have been visible. No post-load Neptune count check, and no active-pointer read after completion, is in the evidence read.
- Incident 1: the archived worker summaries count `invalid` but do not carry the code `EMBEDDING_JOB_TEXT_HASH`, so the exact code is "not recorded" for that run. The unit test asserts a refusal, not that code.
ASSUMPTIONS:
1. Besides the listed paths I read closely related repository evidence: r1 to r3 run records, approval records, Terraform, code and tests, reviews, and the derived timeline. Round 2 says it "names every evidence path"; I read that as the minimum, not a limit.
2. Incident 2 start is the B4 stage window start, because the first load failure instant is not recorded.
3. The r3 attribution of load `988a657f…` comes from the diagnostic approval record; the ledger step does not name its submitter.
4. Code statements describe the current tree, not a replay of the deployed images.
RISKS:
- No hook or permission block occurred.
- Both records cite `run-status.md` line numbers, and would need updating if that file is edited.
- Follow-ups marked "no work order found in the evidence read" reflect only the files I read; I had no search tool.
- `docs/embeddings.md` was read in part, for context only, and neither record cites it.
MANUAL ACTION REQUIRED: none to finish this work order. The human or orchestrator decides whether to route the follow-ups marked "open, proposed by this record": worker cycling during a poison message, a named-code unit test, DLQ inspection and redrive steps in the runbook, and a Neptune memory or FAILED-load alarm. Prompt decision D2 (no production code change) suggests listing the code and infrastructure ones as known limitations.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (gaps are written as "not recorded" in the records)
NEXT GATE: P17-WO-08 code-reviewer final read-only review, then the human Phase 17 gate. I do not pass my own gate.
