# P15-WO-03 (dataset-engineer): Phase 15 snapshot and the ~10k / ~50k DBLP prefixes

Owner: dataset-engineer. Paths: `datasets/**`. Phase prompt: `docs/agent-runs/phase-15/prompt.md` (amendments 1 and 2).

Status: APPROVED by the human in chat on 2026-11-20 ("Yes, fetch it") for exactly this download (one HTTP Range request of the first 8,388,608 bytes of the pinned DBLP release, the URL in `datasets/dataset-manifest.yaml`, through `datasets/scripts/fetch_dblp_sample.py`; no other download).

## Context

- The pinned release stays DBLP 2026-11-01 (`datasets/dataset-manifest.yaml:95-122`). The local cache `datasets/.cache/dblp/` no longer exists, so the prefix must be fetched again.
- Rule `dblp-head-extract/1`: every complete record in a bounded compressed prefix. 8 MiB gave 55,089 publication records (manifest line 120). The human accepted keeping this rule (amendment 2); the head's skew goes into the limitations.
- Phase 15 needs a pipeline snapshot label later than `snapshot-2026-11-05` (the Phase 14 load's label; amendment 1), over the same pinned release.

## Do

1. Fetch the 8 MiB prefix once with the existing script and verify it against the recorded `input_range_sha256` / Content-Range total (the script refuses a changed total size). If the bytes differ from the recorded hash, STOP and report BLOCKED-ON EVIDENCE.
2. From that one prefix, derive two prefix sizes by bytes, measured not forecast: the smallest compressed byte count whose complete-record extract holds at least about 10,000 publication records, and the 8 MiB (or the byte count nearest to about 50,000 publication records, your call, justified). Record for each: max-bytes, total records, publication records by type, `data` records, sha256 of the prefix bytes, and the output file names under `datasets/.cache/` (gitignored, never committed).
3. Say exactly what the Hadoop pipeline will count as a "work" for these inputs (read `modules/hadoop/**` read-only), so the experiment reports can state target versus actual. Do not change Hadoop code.
4. Propose the snapshot label(s) for Experiments A and B and check, by reading the loader's run-order rule read-only (`modules/storage/src/main/scala/org/scholarchain/storage/load/RunLedger.scala`, `RunLoader.scala`), that they sort after `snapshot-2026-11-05` and do not collide with each other. Say whether A and B should use one label with two run IDs or two labels.
5. Update `datasets/dataset-manifest.yaml` (integrated_run section) with the two rules, the observed counts, the hashes and the commands, and the bias note (incollection share, title-only stubs). Run `python3 -I datasets/scripts/validate_manifest.py` and the dataset tests, in the foreground, with real output.

## Do not

- No download other than the one Range request above; no full-file download; no AWS call; no upload (staging to S3 is a live step later). No edits outside `datasets/**`.

## Report

The structured contract (STATUS ... NEXT GATE) with the item-2 table.
