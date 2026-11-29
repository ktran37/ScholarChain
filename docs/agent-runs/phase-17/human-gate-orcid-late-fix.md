# Phase 17 late fix P17-LATE-04 (bounded real ORCID subset): human approval

Late fix, made on 2026-11-28 and 2026-11-29 (branch `orcid-real-subset`, from `68c7a07`), against the README deduction "Fewer than three actual enrichment datasets". The fetch itself was approved separately in `human-gate-orcid-real-subset.md`; this record accepts the result and the commit.

What was done:
- One anonymous fetch of real public ORCID records from pub.orcid.org, run once by me: 64 requests, 63 records kept, stopped at request 64 on the 4 MiB cap; 75 of the 138 selected iDs not fetched. I chose not to run a second (r2) fetch.
- Records held only in the git-ignored cache; one local rerun of the committed-sample pipeline with them. Result: work IDs in several source records 40 to 45; no identity resolution of ORCID people, so researcher and component counts are inflated; blocking candidates 133 to about 1.18 M. No AWS run; the cloud runs keep the synthetic ORCID.
- Committed: the fetch script (with a one-run gate and per-record caps) and 40 offline tests, the manifest and privacy notes, the docs (README limitation now "two real enrichment sources in every committed and AWS run; real ORCID only as a 63-record local, unresolved subset"), the privacy-checked run files and fetch counts, the reports and reviews. No ORCID iD, name, employment or work from the subset is committed.

Evidence: `sbt check` exit 0, 4,998 tests, 0 failed, 1 skipped (`verification/p17-late-04/sbt-check-totals.txt`; the full log is kept out of the repository because its test output prints public fixture names and iDs); `test_fetch_orcid_public_records.py` "Ran 40 tests … OK"; `validate_manifest.py` "25 passed, 0 failed"; iD-shape scan of `verification/p17-late-04/` 14 files, 0 matches; code-reviewer APPROVE WITH CONDITIONS, conditions met (`reviews/P17-LATE-04-code-reviewer.md`).

Decision: ACCEPTED.
- [x] I accept the result as documented: a bounded local subset, not a third real source in the committed samples or the AWS runs; no instructor approval of it is recorded.
- [x] I acknowledge that one real surname with an initial (a blocking key) was printed once in an agent's tool output during the local rerun; it is in no file but passed through the model transcript.
- [x] I accept that the one-run gate lives in the cache: after I delete the cache, the used record would pass the script's gate again; I will not rerun it without a new record.
- [x] I will delete `datasets/.cache/orcid/real-*` and the local `target/` outputs with real ORCID data after the grade is final, no later than 2026-12-31.

Name: Kim Ngan Tran    Date: 2026-11-28  Signature: KNT
