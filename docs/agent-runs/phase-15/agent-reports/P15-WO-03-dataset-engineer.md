# P15-WO-03 dataset-engineer, rerun (condensed excerpt of the final report; full text in the session transcript)

STATUS: PARTIAL (all work-order items done; the pre-existing `test_expansion_commit.py` fails because its gitignored input `datasets/.cache/expansion/selection-log.json` no longer exists; not touched, recreating it needs an unapproved fetch).

- Script: `datasets/scripts/fetch_dblp_sample.py` gains `--fetch-range` (rule `dblp-range-cache/1`: one request, no retry, refuses wrong status / Content-Range / short read / sha256 mismatch, writes a `*.request-failed.json` marker so a rerun makes no request), `--from-range` (offline derivation), `--find-min-records N --measure publication|work` (binary search confirmed by the real parser), extra extract counters. New `datasets/scripts/test_fetch_dblp_range.py`: 16 tests OK. `validate_manifest.py`: 25 passed, 0 failed; `--self-test` PASS.
- The ONE approved request (2026-11-20): HTTP 206, `bytes 0-8388607/1116142729`, sha256 `8227bd6e…def9` equal to the pinned `input_range_sha256`; Last-Modified and ETag equal to the captured HEAD; the committed sample reproduces byte for byte from the cache.
- Manifest: `subset_rule.phase_15_prefixes` (work definition, method, decision as relayed by the orchestrator, chosen, alternative not chosen, proposed snapshot labels, bias).

| Target / measure | max-bytes | Records | By type | Work elements | Publication | Prefix sha256 | Extract |
|---|---|---|---|---|---|---|---|
| ~10k work (CHOSEN) | 470210 | 10000 | book 53, incollection 9946, proceedings 1 | 10000 | 10000 | 006df426…f7ec35c | `dblp-2026-11-01-head-470210.xml` (sha256 706505ad…8f0, 4,222,826 B) |
| ~50k work (CHOSEN) | 4340672 | 50000 | book 113, data 21916, incollection 27963, mastersthesis 6, proceedings 2 | 50000 | 28084 | d04b226c…0e951 | `dblp-2026-11-01-head-4340672.xml` (sha256 2411bd77…60c9, 25,315,029 B) |
| ~50k publication (alt., not chosen) | 7804478 | 80631 | incl. data 30631 | 80628 | 50000 | 9ba496c7…3319 | `dblp-2026-11-01-head-7804478.xml` |

All under the gitignored `datasets/.cache/dblp/` (range file `range/dblp-2026-11-01.xml.gz.bytes-0-8388607`, 8,388,608 B). Hadoop reject counts (missing key, www, person) 0 in all three; DOI repeats 0, 1, 1.

- Risks: both prefixes are heavily skewed (10k: 99.5% incollection, all `reference/` keys; 50k: 55.9% incollection, 43.8% `data/`, no article/inproceedings, no conf/ or journals/); the cache holds real-person data (author names, ORCID attributes), never committed. One guard block: Write of a helper script into the scratchpad (outside `datasets/`), quoted verbatim, not worked around; an earlier Bash `cp` backup of the script to the scratchpad succeeded (gap 1A, disclosed).

## Orchestrator checks (2026-11-20)

- `shasum -a 256` of the range cache: `8227bd6ea9a25c9776eda3e53a118a55b72a458e03820bbb9dcbf1986c05def9`, equal to the pinned value in `datasets/samples/dblp/*.provenance.json`.
- Key prefixes in the 50k extract: `reference/` 28078, `data/` 21916, `ms/` 6.
- Author structure (awk count of `<author` per work record; an approximation, not the Hadoop counter): 10k: 2,471 works with at least 2 authors, 4,423 single-author, 3,106 with none, 6,353 author-pair occurrences. 50k: 22,244 with at least 2 authors, 14,610 single, 13,146 none, 1,131,527 author-pair occurrences before the `--max-team-size 100` cap and deduplication (large `data/` author lists). The ~50k graph may therefore be far larger in pairs than the 10k one; the Hadoop `EMITTED_PAIRS` counter and the Spark edge count are the figures of record.

## Follow-up round (2026-11-20; decisions "Run A = 10,500 works" and "Yes, keep them")

STATUS: DONE, offline from the range cache (no request; range sha256 unchanged). New chosen A input: first 496,732 compressed bytes = exactly 10,500 Hadoop work elements (10,499 at 496,731): incollection 10444, book 55, proceedings 1; all `reference/` keys; 11,515 author lines (569 with ORCID). Prefix sha256 `ca939b8a…21bd48`; extract `datasets/.cache/dblp/extract/dblp-2026-11-01-head-496732.xml`, sha256 `8fbededa…1280`, 4,446,033 B. Manifest: chosen A = 496,732 B, B = 4,340,672 B; alternatives not chosen 470,210 B and 7,804,478 B; `bias_decision` records the keep decision (neither prefix has a conf/ or journals/ key; book and proceedings records carry `reference/` keys). `validate_manifest.py` 25 passed 0 failed; `test_fetch_dblp_range.py` 16 OK. No guard block.

Orchestrator check: `shasum -a 256` of the new extract `8fbededa485f1415ea13f98b7130b1c518be993d786b88a3bcb4ab3f15c61280` (matches); ` key="` lines 10,500.

## P15-WO-03a repair round (2026-11-20; review findings 1-8)

STATUS: DONE, offline, no network request; range cache sha256 unchanged (`8227bd6e…def9`), no attempt or failure marker. Files: `datasets/scripts/fetch_dblp_sample.py`, `test_fetch_dblp_range.py`, `validate_manifest.py`, `datasets/dataset-manifest.yaml`.
- F1: `<range>.request-attempt.json` written before the request, removed only after bytes and provenance are written; any BaseException rewrites it and re-raises; tests for TimeoutError, RemoteDisconnected, BadStatusLine, IncompleteRead, KeyboardInterrupt, write OSErrors.
- F2: redirect-refusing opener; final URL must equal the pin; `http.final_url` recorded; tests through the real urllib opener over a fake HTTPS handler.
- F3: legacy network paths refuse while a range cache or attempt marker exists unless `--allow-network` (human approval); all 41 manifest commands labelled `# OFFLINE` or `# NETWORK (needs human approval)`; the validator fails an unlabelled command (self-test mutation).
- F4: `rejected_by_hadoop_type_and_key_rules`; `hadoop_work_elements` stated as an UPPER BOUND on `ACCEPTED`/`WORKS_EMITTED`.
- F5: B labelled, commands for A, B and alternatives; full 8 MiB range (85,717 work elements upper bound) listed as an alternative not chosen.
- F6: approval caveat added. F7: CLI wiring tests and Scala parity tests. F8: load order (A before B; a rerun of A needs a label between the last A label and `snapshot-2026-11-25`).
- `--find-min-records`: 10500 -> min_bytes 496732, count 10500, count at n-1 10499; 50000 -> 4340672, 50000, 49999.
- Tests: `test_fetch_dblp_range.py` 37 OK; `validate_manifest.py` 25 passed 0 failed; `--self-test` PASS.
- Risks: whether the 2026-11-20 request was redirected is NOT-OBSERVED (old code; content still equals the pinned sha256, Content-Range, Last-Modified and ETag); the validator now treats `build_opener` as network use and `fetch_crossref_author_retry.py` (P5-WO-36) was added to its allow-list, for the reviewer.

## Follow-ups after the APPROVE re-review (2026-11-20; notes 1, 3, 5)

DONE, offline. `default_bound` describes the attempt marker, redirect refusal, final-URL check and legacy guard; both xmllint calls use `XMLLINT_BASE_ARGS = ("--nonet", "--noout")` with a self-test check ("4 calls, 4 with --nonet"); test docstring names `_build_range_opener`. `test_fetch_dblp_range.py` 37 OK; `validate_manifest.py` 25 passed 0 failed; `--self-test` PASS; `--xml-checks`: DBLP DTD PASS, ORCID XSD SKIP (cache `datasets/.cache/orcid/` missing; restoring it is a NETWORK command needing approval), exit 1 by design. Range cache sha256 unchanged. Orchestrator check: `--nonet` present in `validate_manifest.py`; range sha256 prefix `8227bd6ea9a25c97`.
