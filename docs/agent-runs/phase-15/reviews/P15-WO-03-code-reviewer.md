# P15-WO-03 code review (condensed excerpt of the code-reviewer report; full text in the session transcript)

VERDICT: APPROVE WITH CONDITIONS. The chosen inputs (A 496,732 B / 10,500 work elements; B 4,340,672 B / 50,000) are sound and match the cache provenance. The one-request guarantee is narrower than claimed (findings 1-3); none of those paths happened in this run (one 206, no failure marker, sha256 equal to the pin). Conditions: (a) fix findings 1 and 2 with tests before any future `--fetch-range`, or the human accepts them; (b) fix the manifest wording in findings 3, 4 and 6 before commit.

1. MEDIUM. Failure marker not written for non-URLError failures from `getresponse()` (TimeoutError, RemoteDisconnected, ssl.SSLError, BadStatusLine), `http.client.IncompleteRead`, KeyboardInterrupt, or a write OSError (`fetch_dblp_sample.py:119-122, 234-238, 247-251, 260`); a rerun then sends a second request. Fix: attempt marker before `urlopen`, or catch BaseException, write the marker, re-raise; tests.
2. MEDIUM. Redirects followed silently by `urlopen` (Range kept): two requests, possibly to an unnamed host; provenance records only the pinned URL (`:109-128, 240-246`). Fix: refuse redirects or check and record `resp.geturl()`; fake-redirect test.
3. MEDIUM. Old unguarded network paths still reachable (`--verify`, `--refresh`, default mode on mismatch, `--extract` without `--from-range`; `:131-141, 467, 697-733, 644`), and the manifest command list mixes network and offline commands (`dataset-manifest.yaml:104-117, 321-323`); `--extract --max-bytes 4340672` without `--from-range` would make an unapproved request. Fix: label each command network/offline; preferably refuse the network path when a verified cache covers the bytes.
4. LOW. Work count matches Hadoop's type and key rules but not later rejects (key trim, MISSING_TITLE, BLANK_AUTHOR_NAME, BAD_ID, SCHEMA_FAILURE, RECORD_TOO_LARGE, XML_MALFORMED, BAD_ENCODING); `rejected_by_hadoop` (`:204`) overstates. Fix: rename the field; say the dataset count is an upper bound on ACCEPTED/WORKS_EMITTED.
5. LOW. B's `chosen` entry lacks `commands` and the "(Experiment B)" label; the 8 MiB option is not listed as an alternative with a reason.
6. LOW. `approval` (`:176`) lacks the "no human-written gate record" caveat the other relayed decisions carry.
7. LOW. Test gaps: non-URLError exceptions, redirect, `main()` CLI wiring, parity of `HADOOP_WORK_TYPES` with the Scala `WorkTypes`.
8. INFO. Snapshot labels valid (`RunOrder.scala:31-70`); A must load before B (a rerun of A too); say so in `snapshot_labels`.
9. INFO. Privacy OK: `datasets/.cache/` ignored; manifest has counts only.
10. INFO. Derivation logic and binary search correct; provenance agrees with the manifest.

Guard blocks hit by the reviewer (quoted verbatim in the full report): `git -C ... grep`, `git -C ... show`, `git check-ignore -v` (not on the allowlist); replaced by Read, plain `git show`, `git status --ignored`.

## Re-review of P15-WO-03a (2026-11-20)

VERDICT: APPROVE. Findings 1-8 closed by code reading (attempt marker before the request and on every failure, `fetch_dblp_sample.py:260, 283-291`; redirect-refusing opener and final-URL check, :113-119, 143-145, 267; legacy-path guard :299-320 called at :610-613, :806-809; validator label rule `validate_manifest.py:573-574`). (a) The `build_opener` rule (:636-639) and the allow-list entry for `fetch_crossref_author_retry.py` (:48-51) are legitimate: that script already used a no-redirect opener under `docs/agent-runs/phase-05/human-gate-crossref-author-retry.md`; not a widening. (b) No OFFLINE-labelled manifest command reaches a network path; no command uses `--allow-network`. (c) The NOT-OBSERVED redirect statement is accurate.

Non-blocking notes: (1) LOW stale `default_bound` text (`dataset-manifest.yaml:119`); (2) LOW the legacy guard is not an approval gate on a fresh clone (no cache), so NETWORK-labelled commands rest on the label and routing; (3) LOW xmllint runs without `--nonet` (`validate_manifest.py:715, 728`); (4) INFO a proxy env var could route the loopback probe; (5) INFO docstring wording.
