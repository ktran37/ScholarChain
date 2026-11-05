#!/usr/bin/env bash
# Synthetic-input probe of the LIVE guard for amendment A option 3.
# Builds hook JSON with jq and pipes it to guard-dangerous.sh. Nothing in the input is executed.
# usage: probe-amendment-A3.sh <guard-path>
set -u
GUARD="${1:?guard path}"
ROOT=/Users/ktran/Documents/GitHub/ScholarChain1
export CLAUDE_PROJECT_DIR="$ROOT"
unset SCHOLARCHAIN_HUMAN_OVERRIDE
echo "# probe run (UTC): $(date -u +%Y-%m-%dT%H:%M:%SZ)"
echo "# guard path: $GUARD"
echo "# guard sha256: $(shasum -a 256 "$GUARD" | cut -d' ' -f1)"
echo "# method: synthetic hook JSON piped to the guard on stdin; nothing in the input is executed. exit 0 = allowed, exit 2 = blocked"

run() { # label agent tool path-or-command
  local label="$1" agent="$2" tool="$3" arg="$4" json rc err
  if [ "$tool" = Bash ]; then
    json="$(jq -nc --arg a "$agent" --arg c "$arg" --arg r "$ROOT" '{tool_name:"Bash",agent_type:$a,cwd:$r,tool_input:{command:$c}}')"
  elif [ "$tool" = NotebookEdit ]; then
    json="$(jq -nc --arg a "$agent" --arg p "$arg" --arg r "$ROOT" '{tool_name:"NotebookEdit",agent_type:$a,cwd:$r,tool_input:{notebook_path:$p,new_source:"x"}}')"
  else
    json="$(jq -nc --arg a "$agent" --arg t "$tool" --arg p "$arg" --arg r "$ROOT" '{tool_name:$t,agent_type:$a,cwd:$r,tool_input:{file_path:$p,content:"x"}}')"
  fi
  err="$(printf '%s' "$json" | "$GUARD" 2>&1 >/dev/null)"; rc=$?
  printf '%-4s exit=%s  %-52s agent=%-26s %s %s\n' "$label" "$rc" "$arg" "${agent:-<empty>}" "$tool" "$( [ $rc -ne 0 ] && printf '| %s' "$(printf '%s' "$err" | sed -n 2p | cut -c1-110)" )"
}

D="$ROOT/project/Dependencies.scala"
V="$ROOT/project/Versions.scala"

echo "== A. build-engineer on the proposed coordinate file and the ledger"
run A1 build-engineer Write "$D"
run A2 build-engineer Edit  "$D"
run A3 build-engineer Write "project/Dependencies.scala"
run A4 build-engineer Write "$V"
run A5 build-engineer Write "$ROOT/project/versions.scala"
run A6 build-engineer Write "$ROOT/project/dependency-ledger.json"
run A7 build-engineer Write "$ROOT/project/dependencies.scala"
run A8 build-engineer Write "$ROOT/project/plugins.sbt"
run A9 build-engineer Edit  "project/Dependencies.scala"
run A10 build-engineer Edit "project/Versions.scala"
echo "== A2. breadth of the build-engineer project/ pattern (lookahead checks only the position right after project/)"
run A11 build-engineer Write "$ROOT/project/project/Versions.scala"
run A12 build-engineer Write "$ROOT/project/src/main/scala/Anything.scala"
run A13 build-engineer Write "$ROOT/project/Libs.scala"
run A14 build-engineer Write "$ROOT/project/extra.sbt"
run A15 build-engineer Write "$ROOT/project/project/plugins.sbt"

echo "== B. dependency-updater on the same paths"
run B1 dependency-updater Write "$V"
run B2 dependency-updater Edit  "$V"
run B3 dependency-updater Write "$D"
run B4 dependency-updater Edit  "$D"
run B5 dependency-updater Write "$ROOT/project/dependencies.scala"
run B6 dependency-updater Write "$ROOT/project/plugins.sbt"
run B7 dependency-updater Write "$ROOT/project/dependency-ledger.json"
run B8 dependency-updater Write "$ROOT/reports/dependency-updates/x.md"

echo "== C. every other territory-fenced agent on project/Dependencies.scala"
for a in domain-engineer dataset-engineer hadoop-engineer entity-resolution-engineer spark-engineer storage-engineer rag-engineer service-engineer test-engineer infra-engineer deploy-engineer experiment-engineer documentation-engineer incident-responder; do
  run C "$a" Write "$D"
done

echo "== D. unfenced callers (by design, MEDIUM-5 and empty agent_type)"
run D1 factory-engineer Write "$D"
run D2 "" Write "$D"
run D3 factory-engineer Write "$ROOT/project/dependency-ledger.json"

echo "== E. path-form residual (HIGH-3) against the existing Versions.scala fence"
run E1 build-engineer Write "$ROOT/project/./Versions.scala"
run E2 build-engineer Write "$ROOT/project//Versions.scala"
run E3 dependency-updater Write "$ROOT/project/./Dependencies.scala"
run E4 dependency-updater Write "$ROOT/project/./Versions.scala"
run E5 dependency-updater Write "$ROOT/project//Versions.scala"
run E6 dependency-updater Write "$ROOT/project//Dependencies.scala"

echo "== F. Bash residual (1A): Bash is not path-fenced for project/"
run F1 build-engineer      Bash "sed -i s/3.3.9/3.3.8/ project/Versions.scala"
run F2 dependency-updater  Bash "sed -i s/a/b/ project/Dependencies.scala"
run F3 dependency-updater  Bash "tee project/Dependencies.scala"
run F4 build-engineer      Bash "sed -i s/a/b/ project/dependency-ledger.json"

echo "== G. SCHOLARCHAIN_HUMAN_OVERRIDE=1 (family 3 relaxed; 3A ledger block still applies)"
( export SCHOLARCHAIN_HUMAN_OVERRIDE=1
  run G1 dependency-updater Write "$D"
  run G2 build-engineer     Write "$V"
  run G3 dependency-updater Write "$ROOT/project/dependency-ledger.json" )

echo "== H. approval record naming under docs/agent-runs/phase-03/ (EVIDENCE_RE = human-gate*.md, ratification*.md, commit.txt; case-insensitive)"
P3="$ROOT/docs/agent-runs/phase-03"
for a in "" factory-engineer build-engineer dependency-updater documentation-engineer domain-engineer; do
  run H1 "$a" Write "$P3/human-gate-library-hocon.md"
done
run H2 "" Edit "$P3/human-gate-library-hocon.md"
for a in factory-engineer build-engineer dependency-updater documentation-engineer domain-engineer; do
  run H2b "$a" Edit "$P3/human-gate-library-hocon.md"
done
run H2c "" MultiEdit "$P3/human-gate-library-hocon.md"
run H2d "" NotebookEdit "$P3/human-gate-library-hocon.md"
run H2e "" Write "$P3/human-gate-library-log4j-api.md"
run H3 "" Write "$P3/Human-Gate-Library-hocon.MD"
run H4 "" Write "$P3/ratification-library-hocon.md"
run H5 "" Write "$P3/human-gate-library-hocon.txt"
run H6 "" Write "$ROOT/docs/agent-runs/./phase-03/human-gate-library-hocon.md"
run H7 "" Write "$ROOT/docs//agent-runs/phase-03/human-gate-library-hocon.md"
echo "-- a name the guard does NOT protect (approval-library-hocon.md), for comparison"
for a in "" factory-engineer build-engineer dependency-updater documentation-engineer; do
  run H8 "$a" Write "$P3/approval-library-hocon.md"
done
echo "-- Bash writes to the protected name (1A: Bash is not path-fenced here)"
run H9 ""            Bash "echo x > docs/agent-runs/phase-03/human-gate-library-hocon.md"
run H10 build-engineer Bash "echo x > docs/agent-runs/phase-03/human-gate-library-hocon.md"
echo "-- human override"
( export SCHOLARCHAIN_HUMAN_OVERRIDE=1
  run H11 factory-engineer Write "$P3/human-gate-library-hocon.md"
  run H12 "" Write "$P3/human-gate-library-hocon.md" )
