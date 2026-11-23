# P15-WO-60 documentation-engineer: `docs/experiments.md` for EMR CPU (final report, condensed by the orchestrator)

STATUS: DONE.

## Change
`docs/experiments.md` has 103 insertions and 16 deletions. Its sha256 is `107e4b77d12980ee0b4b64ca9ae90c7cb20e327219c3284530f3e7f869f39088`.
- **Intro:** names the post-run CPU collection.
- **§1.4:**
  - the second source: `collectedAfterRun` true, `collectedAtUtc` 2026-11-23T20:27:28Z, `build_requests.py`, INDEX `postRunCollections`;
  - the current set: experiment-derive/4 and derive-all/3; 54 files plus the 2 index files; INDEX `d68055a2…`; 10 new files, 34 byte-identical;
  - the WO-57 set (`f977e799…`, 44 files, `294d968`) kept as history and cited to `human-gate.md` line 30;
  - a stale phrase corrected: `78c4609` was the first commit of the derived INDEX, `294d968` the second.
- **§2.2:** B's CPU.
  - B3 original CORE: 70.840 % average and 88.978 % maximum, at 14:50Z.
  - Nodes added by scale-out: 14.247 %, 8.864 % and 22.641 %. "Added" was checked against the raw creation times.
- **§3, the EMR row:** CPU is derived per instance, with links to `emr-cpu.csv` and `.svg` for the 5 runs. It states basic monitoring (5-minute points), timestamps as period starts, and read-only collection after the run.
- **§6, new item 18:** collected after the run; 5-minute resolution (2 to 6 points per instance, 98 rows); peak times are period starts; a 13-row peak table.
- **§8:** 9 new reference keys.

## Validation
- Link check: 52 inline links and 53 reference definitions; 0 missing, 0 undefined, 0 unused.
- Replay of the §1.4 command: byte-identical to `verification/derived/`, INDEX `d68055a2…`.
- Rounding: Decimal ROUND_HALF_UP from the full-precision values.

## Risks noted
- INDEX.json has no top-level `postRunSource`. It appears per entry, so only `postRunCollections` is cited.
- The intro's "committed source" holds only after the post-gate evidence commit.

No guard block.

## Repair round 1 (review findings 1, 2, 3, 5, 6)
1. The unsupported "Replay for P15-WO-60" paragraph is removed; [final59] is already cited for the same result.
2. Lines 93-96 now list what changed: 10 `provenance.json` files, `INDEX.json` and `SHA256SUMS`.
3. §2.2 (lines 217-226) is now per run, comparing Averages (original against added):
   - B1 attempt 7: 54.749 against 14.247;
   - B1 attempt 8: 48.620 against 8.864;
   - B3: 70.840 against 22.641.

   It adds B3's added-node Maximum of 53.874.
4. The work-order note is removed from item 18.
5. "(raw -06:00, converted to UTC)" is added.

[r60] is added to §8. The new sha256 is `330b4b253e590ea9d47bd394f60ee321095d089a7500c7caf436795722d73338`. Link check: 52 inline links and 54 reference definitions, 0 missing.
