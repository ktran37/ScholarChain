# Agent report: documentation-engineer, P5-WO-POST-ACCEPT-M2

Saved verbatim by the orchestrator on 2026-11-10 from the agent's final hand-back message (transcript aee80fe220ce80514). The text below the rule is the agent's own words, unedited.

---

I added three comment lines to the `README.md` config example next to `maxEvidencePerDecision`. They say the value is loaded and validated but no production path applies it, and that the code-level 64 is the limit actually enforced. Before writing, I checked the claim against the code and the docs. It is accurate. No `sbt` was run, as the work order asked.

**What I checked**
- In the main (non-test) sources, `evidenceLimitValidator` appears in only two places: its own definition (`ResolutionModel.scala` line 247) and a doc comment in `ConfigModel.scala` (line 65).
- Its only callers are two core tests: `EvidenceLimitSpec.scala` line 39 and `EvidenceLimitConfigSpec.scala` line 67.
- `ResolutionModel.scala` line 254 is `given validator: Validator[ResolutionDecision] = rules(DefaultMaxEvidence)`, both in the working tree and at `37bf476`. Line 238 sets `DefaultMaxEvidence` to 64.
- `docs/entity-resolution.md` already says the same: section 9c (lines 590-594) and section 12, "Known limits and open decisions" (lines 1016-1017).
- `git status` shows no uncommitted changes under `modules/`.

**Before** (`README.md` lines 2668-2670):
```
  # required, no built-in default; must be >= 1; a missing value fails configuration loading with MISSING_FIELD.
  # 64 is ResolutionDecision.DefaultMaxEvidence (code-level limit); see docs/entity-resolution.md section 9c.
  maxEvidencePerDecision: 64
```

**After** (`README.md` lines 2668-2673):
```
  # required, no built-in default; must be >= 1; a missing value fails configuration loading with MISSING_FIELD.
  # 64 is ResolutionDecision.DefaultMaxEvidence (code-level limit); see docs/entity-resolution.md section 9c.
  # Not applied today: the value is loaded and validated, but no production path applies it. Production always
  # enforces the code-level 64 through the default ResolutionDecision.validator, so setting 10 or 100 changes
  # nothing (docs/entity-resolution.md sections 9c and 12).
  maxEvidencePerDecision: 64
```

The new text does not mention the `config-v1` version question or any planned fix.

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P5-WO-POST-ACCEPT-M2: add a statement to the `README.md` config example saying `entityResolution.maxEvidencePerDecision` is required and validated but not applied by any production path, and that the code-level 64 is what takes effect; cite `docs/entity-resolution.md`.
FILES CREATED: none
FILES MODIFIED: /Users/ktran/Documents/GitHub/ScholarChain1/README.md (3 lines added after line 2669; edited with the Edit tool)
COMMANDS RUN:
- `grep -n "M2" -A30` on the review report: exit 0
- `grep -rn "evidenceLimitValidator|maxEvidencePerDecision|DefaultMaxEvidence" modules tests --include='*.scala'`, plus `sed -n` on `ResolutionModel.scala` 240-270 and on `docs/entity-resolution.md` 580-600 and 1010-1020: exit 0
- `grep -rln "evidenceLimitValidator" --exclude-dir=target --exclude-dir=.git .`; `git status --short modules/`; `git show 37bf476:.../ResolutionModel.scala | sed -n 254p`: exit 0
- `awk` to find the section heading that contains line 1017 (`## 12. Known limits and open decisions`); `sed -n` on the edited README lines; `git diff --stat README.md`: exit 0
- `git diff README.md`; `test -f docs/entity-resolution.md`: exit 0
TEST RESULTS: not run. This is a documentation-only change, and the work order said not to run `sbt` because another agent holds the sbt lock this round.
VALIDATION RESULTS:
- Claim checked against the code (see "What I checked" above): no production caller of `evidenceLimitValidator`; the default validator is bound to 64.
- Cited file `docs/entity-resolution.md` exists. Section 9c is the heading at line 570; section 12 is the heading at line 980 and covers line 1017.
- `git diff` shows only the 3 added comment lines inside the YAML block, so the code fence is unchanged.
- There are no documented commands to replay in this change.
ASSUMPTIONS:
1. "Today" means the current tree, which matches `37bf476` for `modules/`.
2. Calling the value "loaded and validated" rests on `ConfigSchema.scala` line 117 (required field), `ConfigValidator.scala` line 191 (must be at least 1), and the `MISSING_FIELD` behaviour that section 9c documents. I did not read `ConfigResolver.scala` myself.
RISKS: Another agent is editing `modules/entity-resolution/**` this round. If that work adds a production caller of `evidenceLimitValidator`, the new README text and `docs/entity-resolution.md` sections 9c and 12 both become out of date. No hook or permission block occurred.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Link check, command replay and evidence review by the orchestrator, `code-reviewer` re-review of finding M2, then the human gate.
