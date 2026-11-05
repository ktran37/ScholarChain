# Phase 03 dataset-engineer rework 1 report (review round 1: F13, F14, F15)

Assembled by the orchestrator from the agent's final report for the rework requested after `reviews/review-phase3-round1.md`. The agent's text is kept in substance; repeated command output is shortened and marked. Orchestrator verification notes are at the end and are marked as such. This report is the agent's claim, not an approval.

```text
STATUS: DONE
OWNER: dataset-engineer
WORK ORDER: Phase 3 review round 1, dataset-engineer findings F13, F14, F15, inside datasets/** only.
F13: skipped validator checks must not pass. F14: retain raw evidence for observed facts. F15: the
contact e-mail may go only to Crossref. Also add one privacy sentence about the DBLP extract in
.cache. Do not run sbt. Do not touch datasets/.cache. Report what a fresh clone needs.
```

## Finding to disposition (each verified against the code first; none disputed)

| Finding | Verified against code | Disposition |
|---|---|---|
| F13 skipped checks reported as PASS | Confirmed. `check_xml` called `rep.ok("... SKIPPED ...")` for both a missing xmllint and a missing XSD cache, and exited 0. The agent's earlier report said the opposite, so that report was wrong. | FIXED. A requested check that cannot run prints `SKIP`. The summary counts skipped separately. `--xml-checks` exits non-zero on any skip unless `--allow-skip` is given. A default run prints `NOT-RUN [xml] XML validation ... was NOT performed`. |
| F13 optional: unlisted files | An optional strengthening. | DONE without false positives (see below). |
| F14 observed facts without retained evidence | Confirmed. The cited manifest lines rested on the agent's transcript. | FIXED. Raw captures are under `datasets/evidence/`, indexed with URL, UTC time and sha256, cited as `[ev:id]`, and verified by the validator. WebFetch-only facts are listed separately. |
| F15 contact e-mail sent to every host | Confirmed. `user_agent()` appended `mailto:` for every host. The Crossref URL with `mailto=` appeared in `http_get` error text. The manifest and docs said "only Crossref". | FIXED in the code: the address now goes only to `api.crossref.org`. |
| Privacy wording (review item I) | Waiting for the human. | Only the one requested factual sentence was added. |

## What changed, by finding

**F13 (`validate_manifest.py`)**

- The report model has four states: PASS, FAIL, SKIP, NOT-RUN.
- With `--xml-checks`, a missing `xmllint` gives 2 SKIP lines (DTD and XSD). A missing XSD cache gives 1 SKIP line with the exact fix command. Either way the validator exits 1.
- `--allow-skip` makes the skip non-fatal. The SKIP lines are still printed, and the summary reads `N passed, N failed, N skipped, N not run`.
- `--cross-check-ruby` follows the same rule: a missing ruby is a SKIP, fatal without `--allow-skip`.
- New `check_tree`: every file under `datasets/` must be accounted for. `samples/` files must be listed in the manifest; `schemas/` files referenced by a dataset's schema block; `evidence/` files in the evidence index; `scripts/` only `.py` or `.sh`. Anything else (for example `datasets/extra/x.jsonl` or `datasets/stray.csv`) FAILs. Ignored on purpose: `.cache/` (untracked scratch, not scanned), `__pycache__`, `*.pyc`, `.DS_Store`. A self-test case proves the ignores do not trip.

**F14 (new `scripts/capture_evidence.py` and `datasets/evidence/`)**

- All requests are anonymous. Responses are capped at 4 KB to 64 KB, except the OpenAlex manifest at 2 MiB, which is not stored.
- Captured, with `[ev:id]` citations in the manifest:
  - `dblp-release-head`: HEAD of the release file (Content-Length 1116142729, ETag, Last-Modified).
  - `dblp-release-range0`: a 1-byte Range probe returning 206 with Content-Range total 1116142729. This is a probe, not the sampler's original 8 MiB request; the sampler enforces the same total.
  - `dblp-release-md5` and `dblp-dtd-md5`.
  - `dblp-readme`: the full dblp README, so the CC0 and ODC-BY sentences are verbatim from a captured file.
  - `openalex-license` and `openalex-s3-listing` (shows `data/jsonl/manifest.json` LastModified 2026-10-14T18:27:44Z).
  - `openalex-manifest-summary`: derived figures from the 672 KB manifest. The manifest itself is not stored; `openalex-manifest-full` records its URL, the exact command `curl -sS https://openalex.s3.amazonaws.com/data/jsonl/manifest.json | shasum -a 256`, 671964 bytes and sha256 2b3d611b.... The capture script refetched it and the hash matched the one cited earlier.
  - `orcid-figshare-record`: the existing sample file, now indexed.
  - `orcid-model-commit-summary` and `orcid-model-license-summary`: derived, because the raw GitHub JSON contains committer e-mail addresses and is deliberately not stored.
  - `crossref-pdf-doi-redirect`: HEAD with the redirect not followed, showing the Location header that holds the AcademicTorrents infohash.
- Header captures keep an allowlist of headers; Cloudflare telemetry headers such as `Report-To` are dropped. The index records this.
- Each dataset in the manifest has a new `evidence` block: `captured` ids, and `webfetch_summary_only` claims with their URLs. Those claims are not backed by a captured file and the manifest says so. Examples: the Dagstuhl artifact pages' "CC0" and "1.03 GB"; OpenAlex "all data is CC0" and the quarterly schedule; the ORCID Use Policy wording; Crossref's 208 GB, 223.05 GB, 180 million records and rate limits.
- The validator checks, for each indexed entry: the file exists; sha256 and bytes match; URL is https; UTC time format is valid; non-stored entries carry a refetch command naming the URL and shasum. Every `[ev:id]` in the manifest must resolve, belong to its own dataset, and be listed under that dataset's `evidence.captured`. Every captured id must be cited. Every index entry must be captured by some dataset. No unindexed file may sit in `evidence/`.
- Bound: `evidence/` is 27,605 bytes including `index.json` (12 files). New `repository_evidence_limits` is 50,000 per file and 100,000 total. The sample bound is unchanged (1,000,000 per file, 3,000,000 total; actual 1,082,447).

**F15 (`sc_common.py`, `fetch_crossref_sample.py`, manifest)**

- `user_agent()` is identical for every host and never contains the address.
- New `with_polite_mailto(url)` is the single enforcement point. It adds `mailto` only when the scheme is https, the host is exactly `api.crossref.org`, and the variable is set. `http_get`, `http_head` and `http_range_probe` all route through it.
- New `redact()` strips the address (raw, URL-encoded, or as a `mailto=` parameter). It is applied to `log`, `fail` and `http_get` error text.
- `fetch_crossref_sample.py` no longer reads or builds the address at all.
- The Crossref privacy line in the manifest now states the real behavior.
- Validator static check: `contact_email()` may be called only in `with_polite_mailto` and `redact`; the env-var literal and any `mailto` literal are allowed only in `sc_common`; `user_agent` must not touch the environment; `log`, `fail` and `http_get` must redact; `with_polite_mailto` must compare against `CROSSREF_HOST`.
- Validator behavior check, run on every validation: sets a probe address, then confirms the User-Agent is clean, 10 non-Crossref or lookalike URLs are unchanged (including `api.crossref.org.evil.example` and `http://api.crossref.org`), the Crossref URL gets exactly the expected parameter, `redact` removes it, unsetting the variable adds nothing, and a real request to a loopback server carries no address.
- End-to-end check with the variable set: `fetch_dblp_sample.py --verify` succeeded; the output contained 0 occurrences of the address; no committed file contains it.

**Privacy sentence** added to the DBLP privacy field, measured by line count: the `.cache` extract holds 235,225 author-element lines, 116,456 with an `orcid` attribute, against 187 and 46 in the committed sample, and `.cache` is untracked and not for commit.

## FILES CREATED (under `datasets/`)

`scripts/capture_evidence.py`; `evidence/index.json`; `evidence/dblp/{release-head.headers.txt, release-range-0-0.headers.txt, dblp-2026-11-01.xml.gz.md5, dblp-2023-06-28.dtd.md5, README.txt}`; `evidence/openalex/{LICENSE.txt, s3-listing-data-jsonl.xml, manifest-summary.json}`; `evidence/orcid/{orcid-model-commit-summary.json, orcid-model-license-summary.json}`; `evidence/crossref/public-data-file-doi-redirect.headers.txt`.

## FILES MODIFIED (under `datasets/`)

`dataset-manifest.yaml`; `scripts/validate_manifest.py`; `scripts/lib/sc_common.py`; `scripts/fetch_crossref_sample.py`; `scripts/sample_all.sh`.

## COMMANDS RUN (agent's account; exit 0 unless noted)

Read the review file (read-only); grep and sed of the cited code and manifest lines; `python3 -I` smoke tests of the new `http_head` and `http_range_probe` helpers; `capture_evidence.py --dry-run`, then a real run; captured-file reads and comparisons; line counts on the `.cache` extract (read-only); `validate_manifest.py` default, `--xml-checks --cross-check-ruby`, and `--self-test`; `SCHOLARCHAIN_CONTACT_EMAIL=probe-address@example.invalid python3 -I fetch_dblp_sample.py --verify` (identical, no address in output); `sh datasets/scripts/sample_all.sh`; a fresh-clone simulation in the scratchpad (tar copy without `.cache`); `git status`, `find` and `du` scope checks. No sbt. Nothing deleted. `datasets/.cache` not modified. No hook block this round.

## TEST RESULTS

`python3 -I datasets/scripts/validate_manifest.py --xml-checks --cross-check-ruby`, exit 0 (agent's run, ending):

```text
PASS [evidence] 13 evidence entries verified (sha256, bytes, URL, UTC time); 13 manifest citations resolve; evidence files total 27605 bytes (bound 100000)
PASS [tree] every file under datasets/ outside .cache is accounted for (0 generated or OS files ignored)
PASS [contact-address] contact address: read only in sc_common.contact_email, used only by with_polite_mailto and redact; user_agent, log, fail and http_get error text are clean; no other script builds a mailto value
PASS [contact-address] contact address: never in the User-Agent; added only for https://api.crossref.org (10 lookalike or other hosts unchanged); redacted from error text; a real request to a loopback host carried none
PASS [xml] DBLP sample is valid against dblp-2023-06-28.dtd
PASS [xml] orcid-synthetic-9999-0000-0000-0000.xml validates against the pinned ORCID record-3.0 XSD
PASS [xml] orcid-synthetic-9999-0000-0000-0019.xml validates against the pinned ORCID record-3.0 XSD
PASS [xml] orcid-synthetic-9999-0000-0000-0027.xml validates against the pinned ORCID record-3.0 XSD
summary: 29 passed, 0 failed, 0 skipped, 0 not run, 35 NOT-OBSERVED values recorded
```

(The earlier PASS lines for parse, fields, selection, samples, schema and commands were unchanged and are shown in `agent-reports/dataset-engineer-report.md` and `verification.md`; the commands lines now read 8, 7, 7 and 6 commands.)

Default run without `--xml-checks`, exit 0, last two lines:

```text
NOT-RUN [xml] XML validation (DBLP DTD, ORCID XSD) was NOT performed: --xml-checks was not given
summary: 25 passed, 0 failed, 0 skipped, 1 not run, 35 NOT-OBSERVED values recorded
```

`--self-test`, exit 0, `self-test result: PASS (0 expectation(s) missed)`. The 24 earlier cases still pass. New cases, all OK: 8 skipped-path cases (xmllint missing gives 2 SKIP lines and a FAIL, no PASS line claims XML validity, `--allow-skip` gives 0 errors and 2 skips, an absent XSD cache gives a SKIP and a FAIL and is accepted with `--allow-skip`, a default run states XML validation was NOT performed); 7 unlisted-file cases (new top-level folder; stray file under `datasets/`; under `schemas/`; under `evidence/`; a data file under `scripts/`; under `samples/`; and the no-false-positive case for `.cache` and `.DS_Store`); 8 evidence cases (file changed after capture; file deleted; non-stored entry lacking a refetch command; an unknown `[ev:id]`; another dataset's evidence; no evidence block; per-file bound; total bound); 7 contact-address cases (three static: a script calling `contact_email()`, reading the env var itself, or building a `mailto` value; and behavior plus static for two broken copies of `sc_common`, one whose `user_agent` carries the address and one whose `with_polite_mailto` skips the host check).

Idempotence: `sh datasets/scripts/sample_all.sh`, exit 0. Hashes of all 49 committable files (including `evidence/`) were compared before and after: identical. The evidence index reported `rewritten=False, files changed=0`.

Fresh-clone simulation (tar copy without `.cache`): (A) `--xml-checks` gave `PASS [xml] DBLP sample is valid ...`, `SKIP [xml] pinned ORCID XSD is not in the cache ...`, `FAIL [skipped] 1 requested check(s) were SKIPPED, not passed ...`, `26 passed, 1 failed, 1 skipped, 0 not run`, exit 1. (B) with `--allow-skip`, the SKIP is printed and counted, exit 0. (C) after `fetch_orcid_xsd.py` (`ok: 25 fetched, 0 already verified`), all 4 XML checks PASS, `29 passed, 0 failed, 0 skipped`, exit 0.

## VALIDATION RESULTS

- Evidence values re-confirmed by direct reading of the captured files: DBLP HEAD Content-Length 1116142729, ETag "4286fc89-65f5b814192e5", Last-Modified Tue, 03 Nov 2026 09:01:15 GMT; Range probe 206 and `Content-Range: bytes 0-0/1116142729`; md5 files 18ad5db59592406ec74289975c4b44cb (release) and 96e4283e71886dec2173718957293648 (DTD); README CC0 1.0 sentence and ODC-BY 1.0 secondary sentence; OpenAlex LICENSE.txt sha256 6d489af6...; S3 listing shows manifest.json LastModified 2026-10-14T18:27:44.000Z and its refetch sha256 equals the cited 2b3d611b... (671964 bytes); doi.org answers 302 with Location naming the AcademicTorrents infohash b5ee0e10...; orcid-model commit cc7e9f18... (committer date 2025-08-26), repository license other / NOASSERTION.
- Python syntax and AST checks pass for all 10 scripts. YAML parse equals Ruby Psych.
- Manifest corrections: the DBLP license note now quotes the captured README verbatim; ODC-By is described as "stated in the captured dblp README"; command lists now include `capture_evidence.py` and the OpenAlex manifest re-hash command.

## ASSUMPTIONS

1. Evidence captures were taken at 2026-11-05T05:3x UTC, which is local 2026-11-04. The manifest calls the DBLP HEAD observation "2026-11-04".
2. The Range evidence is a 1-byte probe, not a capture of the sampler's actual 8 MiB request.
3. Evidence headers are an allowlist, not the full response; the index says which headers were kept.
4. The OpenAlex `manifest.json` hash is valid only while OpenAlex has not replaced that file. The summary file preserves the figures if it does.
5. The derived GitHub summaries replace the raw JSON on purpose (committer e-mails). The raw hash and byte count are recorded in the summary.
6. The loopback test assumes the machine can bind 127.0.0.1. If it cannot, the check reports SKIP (fatal without `--allow-skip`), not PASS.
7. Facts that remain WebFetch-summary-only are listed per dataset in the manifest. They are not captured files.
8. All earlier assumptions and unresolved dataset questions still stand (ORCID real-record ingestion is a human decision, the fifth-dataset gap, the 35 NOT-OBSERVED values).

## RISKS

- No hook block this round.
- The 43 MB DBLP extract in `datasets/.cache/dblp/extract/` still exists and was not touched. The agent saw `.gitignore` modified in `git status` but did not read or verify that change (the orchestrator did; see below).
- The e-mail is sent in the Crossref request URL as the documented `mailto` parameter, so it reaches Crossref by design and could appear in a Crossref-side log. It is never in the User-Agent, other hosts, logs, errors or files.
- A skipped check now fails the build by default. A grader without xmllint or the XSD cache gets a non-zero exit until they install xmllint, restore the cache, or pass `--allow-skip`.
- The tree check ignores `__pycache__`, `*.pyc`, `.DS_Store` and `.cache` by design, so stray files in those places are not caught.

## MANUAL ACTION REQUIRED

- Fresh clone, to reproduce the validation: python3 3.9 or newer (tested on 3.9.6), standard library only (no PyYAML), run with `python3 -I`; `xmllint` (libxml2) for `--xml-checks`; `ruby` only for the optional `--cross-check-ruby`; network once for `python3 -I datasets/scripts/fetch_orcid_xsd.py` (25 pinned files, about 140 KB, from raw.githubusercontent.com), which restores `datasets/.cache/orcid/xsd-cc7e9f18/`. Everything else is committed and offline in default mode. Run `sh datasets/scripts/sample_all.sh` (ends with `validate_manifest.py --xml-checks`) or `python3 -I datasets/scripts/validate_manifest.py --xml-checks --self-test`. Without xmllint or the XSD cache the validator exits 1 deliberately; `--allow-skip` accepts the gap and still prints it.
- Human: the privacy-wording decision (review item I) is still open. Only the one factual sentence was added.
- Optional: set `SCHOLARCHAIN_CONTACT_EMAIL` to use the Crossref polite pool.

## BLOCKED-ON OWNER

none new. The `.gitignore` line for `datasets/.cache/` was routed to build-engineer.

## BLOCKED-ON EVIDENCE

none. `sbt check` was not run, by instruction.

## NEXT GATE

Re-review of F13, F14 and F15 by the reviewer (reproduce with `python3 -I datasets/scripts/validate_manifest.py --xml-checks --self-test`), then the orchestrator's `sbt check`, then the Phase 3 human gate.

## Orchestrator verification notes (not part of the agent's report)

Run by the orchestrator after the report arrived:

- `python3 -I datasets/scripts/validate_manifest.py --xml-checks`: exit 0, last line `summary: 29 passed, 0 failed, 0 skipped, 0 not run, 35 NOT-OBSERVED values recorded`.
- Default run: last two lines are the `NOT-RUN [xml] ...` line and `25 passed, 0 failed, 0 skipped, 1 not run`, matching the report.
- `--self-test`: exit 0, `self-test result: PASS (0 expectation(s) missed)`.
- E-mail-shaped strings in committable `datasets/` files: one, in `scripts/validate_manifest.py`, the validator's own test placeholder `probe-address@example.invalid` (reserved `.invalid` domain). Nothing in `datasets/evidence/`. Credential-shaped token scan over `datasets/` and `modules/core/src`: no match (patterns: AWS key IDs, GitHub, Slack, `sk-` and bearer tokens; not exhaustive).
- 49 committable files under `datasets/` (36 before, plus 13 evidence files) and about 1.44 MB. `git add --dry-run datasets/` lists 49 paths, none under `.cache`. The only modified tracked file in the repository is `.gitignore` (build-engineer's change, verified separately in `agent-reports/build-engineer-report.md`).
- Not rerun by the orchestrator: `--cross-check-ruby`, `sample_all.sh` idempotence, the fresh-clone simulation, and any network capture. Not verified: that the captured evidence files match the live sources, or that any license claim is true. The `webfetch_summary_only` claims remain unverified model summaries of pages.
