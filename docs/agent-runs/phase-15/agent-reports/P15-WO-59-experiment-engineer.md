# P15-WO-59 experiment-engineer: EMR CPU from the post-run collection, experiment-derive/4 (final report, condensed by the orchestrator)

STATUS: DONE.

## Change
- `experiments/derive/derive_tables.py` (experiment-derive/4): a new `--post-run <collection>/<run>` option. It reads the read-only post-run collection (`verification/post-run/emr-ec2-cpu/`), checked against that collection's `SHA256SUMS`, and writes per EMR run:
  - `emr-cpu.csv`, with the columns cluster, instanceId, role, stat, at (UTC), atRaw and value;
  - `emr-cpu.svg`, one colour per instance, Average solid and Maximum dashed, with the role and the resolution note;
  - `provenance.emrCpu`, holding `collectedAfterRun`, `collectedAtUtc` and the per-instance peaks.

  Roles come from the raw `list-instance-fleets.json` and `list-instances.json`. It refuses with exit 2 and writes nothing on:
  - a sums mismatch;
  - an instance-list mismatch in either direction;
  - unpaired lists;
  - non-finite values (NaN, ±Infinity, 1e400);
  - a non-number value;
  - a repeated or bad label;
  - request and response labels that differ;
  - a repeated timestamp, or one without a zone;
  - a `NextToken`;
  - a bad `collection.json`.
- `experiments/derive/derive_all.py` (experiment-derive-all/3): `postRunDir` support. INDEX.json gains `postRunSource` and `postRunCollections`, marked as collected after the run. It refuses an `--out` inside a collection.
- `experiments/derive/final-runs.json`: `postRunDir` and `expectOutputs` for the 5 EMR runs. No run was added.
- Tests:
  - `test_wo59.py` and `wo59_logs.sh` are new;
  - mutants M272 to M312 are new, and M262, M268 and M270 are updated;
  - version updates in `test_wo55.py` and `test_wo57.py`.
- `experiments/README.md`.

## Tests
- Fail-before: 15 tests, 38 failures (subtests included), exit 1. 14 of the 15 tests fail; the experiment-derive/3 golden passes by design.
- Pass-after: 15 OK.
- Suite: 419 OK; 310 of 310 mutants killed; exit 0.
- No absolute local path in the logs.

## Trial
- 56 files (54 indexed), 12 steps, no chain problems. The replay is byte-identical.
- INDEX.json `adb46ac6e02ebc68b0533e0853eaf90d87d76fc85631ffcaa26ded1aa1b6de8f`.
- Against the committed set:
  - 10 new files;
  - 34 files byte-identical;
  - provenance and INDEX changes only as allowed.
- 98 points written, equal to the raw series lengths.

## Peaks (5-minute basic monitoring, UTC; Average / Maximum, %)
| Run | MASTER | CORE (original) | CORE (added by scale-out) |
|---|---|---|---|
| A1-r5 | 23.4 / 42.0 | 48.0 / 60.1 | none |
| A3-r5 | 25.6 / 46.3 | 44.4 / 85.5 | none |
| B1 raw-run-03 | 20.8 / 50.3 | 54.7 / 64.7 | 14.2 / 28.1 |
| B1 raw-run-04 | 19.2 / 48.2 | 48.6 / 69.0 | 8.9 / 21.3 |
| B3 | 22.1 / 46.0 | 70.8 / 89.0 | 22.6 / 53.9 |

## Open
WO-57 review finding 3 (`num()` accepts NaN) is fixed for the CPU input only; it stays open for `emr-metrics`.

No guard block.

## Repair round 1 (review findings 1 to 6 and 9)
- Each case below is refused with exit 2:
  1. a StatusCode other than `Complete`, or none (M313);
  2. a Namespace other than AWS/EC2, a MetricName other than CPUUtilization, a Label that does not match its instance dimension, or a repeated label (M314 to M317);
  3. a huge integer, OverflowError (M318);
  4. the previously untested branches, now tested, and inputs that are not objects (M321 to M327, M330, M331);
  5. a non-empty stderr.txt (M319).
- Finding 6: timestamps are now stated as period starts (`provenance.emrCpu.timestamps`, `observedPointSpacingSeconds` 300, and an SVG note).
- Finding 9: ROLES is MASTER or CORE only (M320).
- The changed collection is accepted. An extra listed file, `build_requests.py`, is not an input and is not refused.
- Tests:
  - fail-before: 16 tests, failures=60, exit 1;
  - pass-after: 16 OK;
  - suite: 420 OK, 329 of 329 mutants killed.
- Trial `phase-15-wo59r1-20261123T212318Z`: 56 files, and the replay is byte-identical. INDEX `d68055a2071cd8b59b1131b69c1d04e55913863eb3f8b2f6ca35c2365dbe766d`. `emr-cpu.csv` is unchanged from round 0; `emr-cpu.svg` gained the period note.
- Final sha256:
  - derive_tables.py `c39e93ad…`
  - derive_all.py `e0065602…`
  - final-runs.json `fd483d06…`
  - test_wo59.py `18f83402…`
  - mutants.py `ac9c9548…`
  - README `c7940e16…`
