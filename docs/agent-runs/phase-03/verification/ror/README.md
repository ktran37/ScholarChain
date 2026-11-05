# ROR identifier correction: evidence and review record

Assembled by the orchestrator on 2026-11-05. Not a human gate, ratification or approval record. The agent and reviewer reports are **condensed from hand-back messages that exist only in the session transcript**; the logs are raw and unedited.

## 1. What changed (modules/core only)

| Item | Where |
|---|---|
| `RorRe` now `^0[a-hj-km-np-tv-z0-9]{6}[0-9]{2}$` (the documentation's literal `\|` typo is deliberately not accepted) | `IdFormat.scala:58-60` |
| `CrockfordLower` alphabet; `rorChecksum(body6): Option[String]`; `rorChecksumOk(value9): Boolean` (public) | `IdFormat.scala` ~235-262 |
| Dispatch: `case "ror" => matches(RorRe, v) && rorChecksumOk(v)` | `IdFormat.scala:170` |
| New spec, 15 tests | `modules/core/src/test/scala/org/scholarchain/core/RorIdSpec.scala` |
| Fixture `ror:0exmpl000` replaced by the documented example `ror:02mhbdp94` | `NodeIdSpec.scala:50, 117, 118`; `StableIdsSpec.scala:327` |

No other ID family, wire format or golden changed. The internal `ror:` namespace is preserved. URL forms (`https://ror.org/...`, `ror.org/...`) and bare 9-character forms are **not** accepted by `IdFormat`; normalising them is a producer-side step and an open human decision.

## 2. Source of the rule

`ror-official-spec.md` in this folder: condensed from a web-fetch of https://ror.readme.io/docs/identifier and ROR's `generaterorid.py` (the checksum formula `98 - ((N*100) mod 97)` is from the generator source; the prose documentation names only ISO/IEC 7064:2003). It is **not a raw capture**.

## 3. Raw logs in this folder

| File | What | Result |
|---|---|---|
| `orchestrator-sbt-check-ror.log` | Orchestrator's `sbt -batch check` in the repository | exit 0; core 523, meta-build 81 (core was 508; +15 = `RorIdSpec`) |
| `clean-copy-sbt-check-after-ror.log` | Orchestrator's `sbt -batch check` on a clean scratch copy (no `.git`, `target`, `datasets`, `.claude`) | exit 0; core 523, meta-build 81; `RorIdSpec` 15 total, 0 failed |
| `dataset-validator-xml-checks-after-ror.log` | `validate_manifest.py --xml-checks`, no `--allow-skip` | exit 0; 29 passed, 0 failed, 0 skipped, 0 not run |
| `agent-baseline-green.log` | Agent: `core/testOnly *RorIdSpec *NodeIdSpec *StableIdsSpec` | 80 of 80 (15 + 21 + 44) |
| `agent-sbt-check-final.log` | Agent's final `sbt check` | exit 0 |
| `agent-sbt-check-attempt1-scalafmt-fail.log`, `agent-scalafmtcheck-attempt2.log` | First `scalafmtCheck` failure on `RorIdSpec.scala`, then pass after a hand edit | |
| `agent-mutation-a-98to97.log` | formula `98 -` to `97 -` | killed (11 of 80 fail) |
| `agent-mutation-a2-drop-times-100.log` | drop `* 100` | killed (9 fail) |
| `agent-mutation-b-widen-alphabet-base36.log` | alphabet widened to base 36 | killed (12 fail) |
| `agent-mutation-b2-regex-only-widen.log` | regex-only widening | **survived** (80 of 80 pass); judged an equivalent mutant (below) |
| `agent-mutation-c-drop-leading-zero.log` | drop leading-`0` requirement | killed (1 fails) |
| `agent-mutation-d-remove-checksum-check.log` | remove the checksum comparison | killed (3 fail) |

Also: `../final-gate/ror-checksum-probe.py` and `.log` (the orchestrator's earlier independent probe, before the change).

Executed by the orchestrator after the agent's run: the three restored lines (pattern, dispatch, `formatLocal` with `Locale.ROOT`) were read back; the repository and clean-copy builds passed; nothing staged.

## 4. Review record (`code-reviewer`, read-only, no sbt, no web access): APPROVE WITH CONDITIONS

| Requirement | State | Basis |
|---|---|---|
| Official pattern, `\|` rejected, leading `0`, i/l/o/u excluded, lower case only | Resolved | Executed: suite green; code reading: `matches()` requires a whole-string match, so a trailing newline is rejected; ASCII-only classes |
| Checksum formula over Crockford decode, no overflow (N below 2^30), no exception on arbitrary input | Resolved | Code reading of `IdFormat.scala`; executed: mutations a, a2, b show the values 93, 32 and 04 instead of 94 |
| Tests meaningful and not self-confirming | Resolved | Five hard-coded (id, checksum) pairs (`RorIdSpec.scala:16-22`) compared to literals, independent of the helper; excluded letters tested in all six positions with base-36-valid checksums |
| Mutation b2 is an equivalent mutant | Agreed | `rorChecksum` returns `None` for characters outside the alphabet, so the decoder still rejects i/l/o/u; widening both (mutation b) is killed |
| Disjointness and no regressions | Resolved with a limit | `ror` is reserved from work IDs; node-type tests pass. The reviewer did not read `ValidationSpec`, `CodecSpec`, `Fixtures` or `StableIdsSpec:327` line by line; a stale negative-use fixture would not show |
| Scope and ownership | Resolved | Only `modules/core` changed; URL forms not added; README and datasets reported, not edited |
| Process | Resolved | Edit/Write only; `sbt core/scalafmt` not run; the formatter failure was fixed by hand |

Findings: (1) LOW, add tests for a trailing newline (`ror:02mhbdp94\n`) and a surrogate pair (correct by code reading, not locked); (2) LOW, `rorChecksumOk` is public but does not check shape, and its comment says so; consider `private[core]`; (3) LOW, the mutation runs used a spec revision three comment lines longer than the final one (comments only); (4) INFO, b2 is an equivalent mutant.

## 5. Open items as first written (status after the closing round: see section 6)

- Producer-side normalisation of ROR values (URL form, upper case) before building `ror:` IDs, or accept the URL form in core: human decision. OpenAlex samples carry the URL form (`https://ror.org/...`).
- Confirm the rule directly against the ROR documentation and generator (this record is condensed from a fetch, and neither the reviewer nor the domain-engineer could fetch).
- Keep `rorChecksum` and `rorChecksumOk` public, or narrow them.
- `README.md:2318` shows `"institutionId": "ror:example"` (invalid under the old and new rule): `documentation-engineer`. `datasets/schemas/openalex/observed-fields.json` lines 185 and 939 describe the raw URL form and state no 9-character rule: `dataset-engineer`, only if normalisation is decided.
- Not verified by anyone: the reviewer could not grep widely, so other `ror:` values elsewhere in `modules/core` tests were checked only by the agent's search and the green build.

## 6. Closing round (2026-11-05, second ROR round)

Decisions by the human, recorded here by the orchestrator (not a human gate record): core IDs stay canonical `ror:<lower-case 9 characters>`; URL forms, bare 9-character forms and upper case are normalised by ingestion producers before the ID is built, with the raw identifier kept in provenance; observed dataset schemas under `datasets/` are not rewritten; the rule is to be checked first-hand; the two helpers become private to core unless used elsewhere; trailing-newline and surrogate-pair tests are added; the README placeholder goes to `documentation-engineer`.

| Condition | Done by | Result | Evidence |
|---|---|---|---|
| First-hand verification against ROR's pages and generator | orchestrator | Pattern, alphabet, checksum standard, canonical form, `\|` typo and the formula all match the condensed report | `raw-capture/` (raw files with sha256, `README.md` comparison table). Not checked: the ROR JSON schema `id` pattern, later generator versions |
| `rorChecksum`, `rorChecksumOk` made `private[core]`; no new public API | domain-engineer | Done (`IdFormat.scala:254`, `:268`). The agent searched `modules/*` and found no use outside `IdFormat.scala` and `RorIdSpec` (same package) | agent report; reviewer confirmation pending in section 7 |
| Canonical-form policy documented in the `IdFormat` scaladoc; no normaliser added | domain-engineer | Done | code reading |
| Tests: trailing newline and whitespace variants, surrogate pairs, lone surrogates, full-width and Arabic-Indic digits | domain-engineer | Done: 3 tests added, `RorIdSpec` now 18; core 526 | `orchestrator-sbt-check-ror-round2.log` (exit 0; core 526, meta-build 81) |
| README `ror:example` replaced by `ror:02mhbdp94` | documentation-engineer | Done: one line, `README.md:2318` | `git diff -- README.md` (1 insertion, 1 deletion), checked by the orchestrator |

Mutation findings of this round (executed, Edit only, restored; logs `agent2-mut*.log`):

- `agent2-mut1a-trim-ror-only.log`: trimming only in the `ror` branch **survives** (18 of 18 pass), because `split`/`ValueRe` already rejects a newline earlier. The newline test is protected by that earlier layer, not by `RorRe`.
- `agent2-mut1b-trim-ror-and-split.log`: trimming in the `ror` branch **and** in `split` fails the newline/whitespace test (1 of 18).
- `agent2-mut2-length-only.log`: the `ror` branch reduced to `length == 9` and `ValueRe` replaced by `nonEmpty` fails 10 of 18 (including the surrogate-pair and full-width-digit tests).
- So newline and non-ASCII rejection is **two independent layers** (`ValueRe`, then `RorRe`); the tests prove the combined behaviour, and a test that isolates `RorRe`'s own rejection of a trailing newline is not possible through the public API. By code reading, `RorRe` rejects it independently because `matches()` is a full-region match. This is for the reviewer's judgement (section 7).

Raw logs added: `orchestrator-sbt-check-ror-round2.log`, `agent2-check-final.log`, `agent2-check-final-restored.log`, `agent2-mut1a-trim-ror-only.log`, `agent2-mut1b-trim-ror-and-split.log`, `agent2-mut2-length-only.log`.

## 7. Focused reviewer confirmation

Reviewer (`code-reviewer`, read-only, no sbt, no web): **APPROVE WITH CONDITIONS**. Condensed from its hand-back report, which exists only in the session transcript.

| Condition | State | Basis |
|---|---|---|
| A. Canonical-form policy documented; no normaliser or URL acceptance in core | Closed | Code reading: `IdFormat.scala:38-44` (policy paragraph citing the ROR page); the only ROR code is `RorRe` (:68), dispatch (:178), the two helpers |
| A. `observed-fields.json` unchanged | Reviewer could not show it (`datasets/` is untracked, no baseline). **Orchestrator's evidence:** no file under `datasets/` was modified after 2026-11-05 14:00 local; the file's mtime is 2026-11-04 23:04; sha256 `b26cfbc42fd7a5c66b395a7c54ef2bec7cba48f5a3205b6ba5ec6706d9b7e695` recorded now. This is circumstantial, not a before/after hash | `orchestrator-ror-callers-and-datasets-check.log` |
| B. First-hand verification | Mostly closed. The reviewer read `generaterorid.py` and `raw-capture/README.md` but **not the large HTML**; the claims about the documentation page rest on the orchestrator's text extraction. Unverified (also in the README): the ROR JSON schema `id` pattern, the datacite Ruby original, the live API, later generator versions | code reading |
| C. Helpers `private[core]`; public validation enforces shape and checksum | Closed | `IdFormat.scala:254, :268`; dispatch `:178`. The reviewer's repo-wide grep was blocked by the guard (not worked around). **Orchestrator's own read-only grep** over `modules/**/*.scala`: callers only in `IdFormat.scala` and `RorIdSpec.scala`; no `ror` mention in any other module | `orchestrator-ror-callers-and-datasets-check.log` |
| D. New tests meaningful | Closed (seven newline/whitespace variants; seven surrogate cases with the length-9 assertion; full-width and Arabic-Indic digits; positive controls) | `RorIdSpec.scala:143-187`; mutation logs `agent2-mut*.log` |
| E. README one line only | Closed | `git diff -- README.md`: one hunk, one line |
| F. Orchestrator run | Closed | `orchestrator-sbt-check-ror-round2.log`: `RorIdSpec` 18 total / 0 failed, core 526, meta-build 81. The log has no explicit exit-code line (the `[success]` lines and the gate marker line show success); the orchestrator saw exit 0 when it ran it |

New reviewer findings: (1) LOW: the unchanged state of `observed-fields.json` cannot be shown by git (addressed above with circumstantial evidence); (2) LOW, optional: add `assert(!IdFormat.rorChecksumOk("02mhbdp94\n"))` so newline rejection does not rest on `ValueRe` alone (not exploitable today: `split` is the only entry and runs `ValueRe` first); (3) INFO: the documentation-page claims rest on the orchestrator's extraction.

Human decisions left for ROR: accept or order the optional newline test (finding 2); accept the circumstantial evidence for finding 1 or ask for a hash baseline taken by `dataset-engineer`.

## 8. Disposition of the optional helper-level newline test (third round)

The reviewer's optional finding 2 (a test that `IdFormat.rorChecksumOk` rejects newline and whitespace variants on its own) was built by `domain-engineer` after the orchestrator read the human's "accept all" as covering it. It was proven by a mutation (`agent3-mutation-rorChecksumOk-newline-removed-later.log`: 1 of 19 failed with the guard weakened) and the working tree passed with 527 core tests (`agent3-sbt-check-newline-test-added.log`). The human then decided to **skip the optional test for this gate** and keep it as a follow-up, and the test was **removed** (`RorIdSpec` is back to 18 tests; core 526). The logs are kept because they are the record of what was built and then withdrawn; they do not describe the final state. Final state: `../final-gate-2/sbt-check-working-tree.log` (exit 0, core 526, meta-build 81).

Observation retained as a follow-up (not coded): `rorChecksumOk` never inspects its first character, so a bad leading character passes the helper; the public path rejects it through `RorRe` and `ValueRe` (`IdFormat.scala:178, :268`). Narrowing the helpers to `private[core]` (done) limits who can call it.
