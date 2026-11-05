# HOCON parser addendum: evidence and review record

Assembled by the orchestrator on 2026-11-05. This is **not** a human gate, ratification or approval record. The agent and reviewer reports below are **condensed** from the hand-back messages (the full text is in the session transcript, not in the repository); every number in the table of logs comes from a raw log in this folder.

Approval record (human-written, not touched by any agent): `../../human-gate-library-typesafeConfig.md` (com.typesafe:config:1.4.9, `Versions.typesafeConfig`, scope modules/core, Compile).

## 1. Routing (amendment A option 3, in order)

| Step | Owner | Result | Executed evidence |
|---|---|---|---|
| 1. Version constant `Versions.typesafeConfig = "1.4.9"` | dependency-updater | Done. Report: `reports/dependency-updates/typesafe-config-1.4.9.md` | `git diff project/Versions.scala` (one added constant) |
| 2. Coordinate in new `project/Dependencies.scala`, wired into `core` only; `VersionLedgerSpec` extended (76 to 81 tests) | build-engineer | Done | `git diff build.sbt` (one line) |
| 3. `HoconDocumentParser` behind `ConfigDocumentParser` in `modules/core`, plus `HoconDocumentParserSpec` | domain-engineer | Done in three rounds (initial, review fixes 1/3/4/5, remediation N1 to N6) | logs below |

## 2. Raw logs in this folder (unedited)

| File | What it is | Core / meta-build result |
|---|---|---|
| `orchestrator-sbt-check-hocon-initial.log` | Orchestrator's `sbt -batch check` after the first HOCON parser | exit 0; core 482, meta-build 81 |
| `orchestrator-sbt-check-hocon-fixes-round1.log` | Orchestrator's run after review findings 1, 3, 4, 5 | exit 0; core 495, meta-build 81 |
| `orchestrator-sbt-check-n1-n6.log` | **Orchestrator's final run**, after N1 to N6 | **exit 0; core 508, meta-build 81** |
| `final-sbt-check.log` | The domain-engineer's own final run (second full run, after the formatter pass; the first failed `scalafmtCheck` and was overwritten) | exit 0; core 508, meta-build 81 |
| `mutation1-triplequote-revert.log` | Triple-quote rejection disabled | `HoconDocumentParserSpec`: 44 total, 1 failed (the triple-quote test) |
| `mutation2-stackoverflow-catch-removed.log` | `StackOverflowError` catch case removed | `HoconDocumentParserSpec`: 44 total, 1 failed (the overflow test) |
| `scalafmt.log` | `sbt core/scalafmt` run (see section 5) | |

Orchestrator checks after the agent's run (executed): both mutations were restored in `HoconDocumentParser.scala` (no `if (false`; the `case _: StackOverflowError | NonFatal(_)` catch present); `grep -c 'test('` on the spec = 44.

Test count reconciliation: 464 (Phase 3 baseline) + 18 (first parser spec) + 13 (round 1) + 13 (N1 to N6) = 508. The spec grew from 18 to 31 to 44 `test(` declarations.

## 3. Review record (reviewer: `code-reviewer`, read-only, cannot run sbt)

### Round H1: review of the library addition and parser. Verdict APPROVE WITH CONDITIONS

| # | Severity | Finding | Final state |
|---|---|---|---|
| 1 | MEDIUM | No depth/size bound; `NonFatal` does not catch `StackOverflowError` | Fixed (rounds H2, H3) |
| 2 | MEDIUM (process) | `ConfigLoader.scala` Bash edit not provably comment-only | Closed: the orchestrator compared non-comment lines against the earlier snapshot, identical. The Bash use is a recorded, human-accepted deviation (section 5) |
| 3 | LOW | `Math.abs(Long.MinValue)` is negative | Fixed (round H2) |
| 4 | LOW | Test gaps (`include required`, `+=`, deep nesting, long number) | Fixed (rounds H2, H3) |
| 5 | LOW | Stale "pending approval" comments | Fixed in `ConfigLoaderSpec`, `ConfigLoader` (round H2) |
| 6 | LOW | YAML-name exclusion in `VersionLedgerSpec` bypassable by name; ledger map still hand-written | **Deferred by the human** |
| 7 | LOW | No raw Maven/OSV output saved for the vulnerability review | **Deferred by the human.** The orchestrator separately re-checked that 1.4.9 exists on Maven Central (HTTP 200) and that its POM runtime dependencies are none (three test-scope only); that output was not saved either |
| 8 | INFO | Approval flow matches the record exactly; containment by code reading | No action |

### Round H2: re-review of fixes to 1, 3, 4, 5. Verdict APPROVE WITH CONDITIONS

Findings 3 and 5 resolved; 1 and 4 partly. New: N1 (MEDIUM, triple-quoted strings desynchronise the nesting pre-scan), N2 (MEDIUM, no test reaches the `StackOverflowError` catch; dotted keys create depth without brackets), N3 and N4 (LOW, scaladoc blurs parser and resolver behaviour), N5 and N6 (LOW, weak include and long-number tests).

### Round H3: final re-review of N1 to N6. Verdict APPROVE WITH CONDITIONS, no blocking defect

| # | State | Basis |
|---|---|---|
| N1 | Resolved: any `"""` outside a quote is rejected by the pre-scan | Executed: mutation 1 fails 1 of 44. Code reading: an out-of-quote `"""` is always a raw-string opener; a lone quote fails closed |
| N2a | Resolved for keys: `MaxKeySegments` = 64 | Executed: 44 pass. Code reading: bypass attempts (spaces, mixed quoting, arrays, `,`, `+=`) failed |
| N2b | Resolved: `private[config] parseWith` seam; tests inject `StackOverflowError` and a `NonFatal` exception | Executed: mutation 2 fails 1 of 44 |
| N3, N4 | Resolved: scaladoc separates parser rejections, parser behaviour that is not a rejection, and resolver validation | Executed: the tests pass |
| N5 | Resolved: nine include forms against nonexistent targets assert the exact fixed policy message | Executed: pass. Code reading: the library's own includer would have produced a different result |
| N6 | Resolved: a 100,000-digit number is a plain string at parser level; the resolver rejects it for `bridge.randomSeed` and `application.region`, no digits echoed | Executed: pass |
| N7 | **Open, accepted by the human as a documented residual risk** (section 4) | Code reading only; no probe was run |
| N8 | INFO: `private[config]` is public in bytecode; no action | |
| N9 | INFO: doc nits (`never read` test name is stronger than its assertion; `${?X}` not tested for the merge case; "always the same fixed text" for includes holds only when no earlier rule fires) | No action |

## 4. N7: accepted residual risk and follow-up

- **What it is.** `MaxKeySegments` counts dots in keys but not inside `${a.b.c...}` substitution paths: the scan treats `${` as a plain `{` and resets the counter at `}` without checking it. A document of up to 1 MiB containing `x = ${k1.k2....k100000}` is not stopped by the pre-scan. An unresolved reference is rejected anyway, and any `StackOverflowError` in parse or convert is caught by the backstop. Whether the library or the converter recurses on a long substitution path is **unverified** (code reading only).
- **Decision (human, in chat, 2026-11-05):** accepted as a documented residual risk, limited to operator-supplied configuration.
- **Follow-up (tracked, not done):** bound substitution-path segments (check the dot count at `}`, plus a regression test) **before untrusted configuration is supported**. Owner: domain-engineer.

## 5. Process deviations (recorded; neither authorises future Bash edits or guard workarounds)

1. **`ConfigLoader.scala` edited through a Python heredoc in Bash** (first HOCON parser round), against the orchestrator's instruction (Known gap 1A). No guard block occurred. Verified comment-only by the orchestrator. Accepted by the human as a process deviation.
2. **`sbt core/scalafmt` run through Bash** (N1 to N6 round) after the first `sbt check` failed `scalafmtCheck` on comment reflow in the parser's scaladoc. It is the project's own formatter. The domain-engineer kept a pre-format copy; the reviewer compared it to the final file: code lines, imports and signatures identical, only doc-comment wrapping differs (code reading). `scalafmtCheck` passes in the final logs (executed). Recorded at the human's request.
3. **Earlier, unchanged:** the rework-2 Python heredoc edit of one test file and the "Secret" guard block, recorded in `../../orchestrator-summary.md` section 6, item 8.

## 6. Supported-subset changes the human acknowledged (2026-11-05, in chat)

- Triple-quoted strings are rejected (`INVALID_VALUE`, fixed message).
- A key with more than 64 dot-separated segments is rejected (`INVALID_VALUE`, fixed message).
- Also new limits: documents over 1 MiB (`MaxDocumentChars`) and bracket nesting over 64 (`MaxNestingDepth`) are rejected. `INVALID_VALUE` is used for parse, include and substitution errors (no new `ViolationCode`). `ConfigDocumentParser.Unavailable` is kept; its test-only use is accepted.
- Only `modules/core` uses the parser today.

## 7. Unverified, and a search that was blocked

- The reviewer and the domain-engineer's probe conclusions that depend on library behaviour from memory (quoted strings cannot span lines, a key followed by a newline is an error, the library's triple-quote handling) were **not run**; a probe test would settle them.
- N7 (long substitution path) and the cost of path parsing and merging for many repeated keys within 1 MiB were **not measured**.
- The domain-engineer's temporary `PROBE` run output was only filtered in a terminal and **not saved**.
- **Blocked search, not worked around:** the orchestrator's read-only repo-wide `grep` for stale "pending approval" wording over `modules/core/src`, `README.md` and `docs/agents.md` was blocked by `guard-dangerous.sh` (the text matcher treated `docs/agents.md` in a read-only search as a constitutional write). The check of `ConfigSchema`, `ViolationCode` docs, `README.md` and `docs/agents.md` for stale text therefore remains **unverified**. The reviewers read `ConfigLoader.scala`, `ConfigLoaderSpec.scala` and `HoconDocumentParser*` only. Whether to narrow that guard rule is a `factory-engineer` matter and needs ratification (summary section 6, item 8).
- The OSV query (`{}`) and the Maven Central existence check for 1.4.9 by the dependency-updater were asserted, with no saved raw output (deferred finding 7). NVD, the GitHub Advisory Database and release notes were not checked by anyone; the vulnerability sign-off is the human's.
