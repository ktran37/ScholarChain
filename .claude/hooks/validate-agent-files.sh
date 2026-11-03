#!/usr/bin/env bash
# Agent-system validator (constitutional file; owner: factory-engineer).
#   validate-agent-files.sh --all      full validation (CLI use, CI, factory-engineer)
#   <hook JSON on stdin>               PostToolUse(Write|Edit): runs full validation only
#                                      when the edited path is a control-plane file.
# Exit 0 = valid. Exit 2 = invalid (messages on stderr/stdout).
set -u

ROOT="${CLAUDE_PROJECT_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
cd "$ROOT" || exit 2

if [ "${1:-}" != "--all" ]; then
  INPUT="$(cat)"
  if [ -n "$INPUT" ] && command -v jq >/dev/null 2>&1; then
    p="$(jq -r '.tool_input.file_path // ""' <<<"$INPUT")"
    case "$p" in
      */.claude/*|*/.mcp.json|*/docs/agents.md|*/CLAUDE.md) ;;
      *) exit 0 ;;
    esac
  fi
fi

rc=0
fail() { echo "FAIL: $*" >&2; rc=2; }
ok() { echo "ok:   $*" >&2; }

REQUIRED_AGENTS="factory-engineer build-engineer domain-engineer dataset-engineer hadoop-engineer entity-resolution-engineer spark-engineer storage-engineer rag-engineer service-engineer test-engineer code-reviewer infra-engineer deploy-engineer experiment-engineer documentation-engineer incident-responder dependency-updater"
REQUIRED_COMMANDS="deploy rollback incident run-pipeline experiment"
REQUIRED_HOOKS="guard-dangerous.sh format-scala.sh verify-tests-ran.sh validate-agent-files.sh"
KNOWN_TOOLS=" Read Grep Glob Write Edit MultiEdit NotebookEdit Bash WebFetch WebSearch "
WRITE_TOOLS=" Write Edit MultiEdit NotebookEdit Bash "

command -v jq >/dev/null 2>&1 || { echo "FAIL: jq required"; exit 2; }

# --- JSON
for j in .claude/settings.json .mcp.json; do
  if [ -f "$j" ] && jq . "$j" >/dev/null 2>&1; then ok "JSON parses: $j"; else fail "JSON missing or invalid: $j"; fi
done

# --- Agents
names=""
for f in .claude/agents/*.md; do
  [ -f "$f" ] || { fail "no agent files"; break; }
  fm="$(awk 'NR==1 && $0!="---"{exit 1} NR>1 && $0=="---"{exit} NR>1{print}' "$f")" || { fail "$f: missing frontmatter"; continue; }
  name="$(sed -n -E 's/^name:[[:space:]]*(.+)$/\1/p' <<<"$fm" | head -1)"
  desc="$(sed -n -E 's/^description:[[:space:]]*(.+)$/\1/p' <<<"$fm" | head -1)"
  tools_line="$(grep -E '^tools:' <<<"$fm" | head -1)"
  base="$(basename "$f" .md)"
  [ -n "$name" ] || fail "$f: missing name"
  [ "$name" = "$base" ] || fail "$f: name '$name' != filename '$base'"
  [ "${#desc}" -ge 60 ] || fail "$f: description missing or too short"
  [ -n "$tools_line" ] || { fail "$f: tools field omitted (forbidden: inherits everything)"; continue; }
  tools="$(sed -E 's/^tools:[[:space:]]*//; s/,/ /g' <<<"$tools_line")"
  [ -n "$(tr -d ' ' <<<"$tools")" ] || fail "$f: tools field empty"
  for t in $tools; do
    case "$t" in mcp__*) continue ;; esac
    case "$KNOWN_TOOLS" in *" $t "*) ;; *) fail "$f: tool '$t' not permitted (unknown, or Agent/Task which would let a subagent call another)";; esac
  done
  case "$name" in
    *review*|*audit*|*critic*|*verif*)
      for t in $tools; do
        case "$WRITE_TOOLS" in *" $t "*) ;; *) continue ;; esac
        # Bash is tolerated only for an agent that guard-dangerous.sh lists in READ_ONLY_BASH_AGENTS
        # (its Bash is then restricted to a read-only allowlist). Every other write-capable tool fails.
        if [ "$t" = "Bash" ] && grep -Eq "^READ_ONLY_BASH_AGENTS=.*[[:space:]]${name}[[:space:]]" .claude/hooks/guard-dangerous.sh 2>/dev/null; then
          continue
        fi
        fail "$f: reviewer-class agent has write-capable tool '$t'"
      done ;;
  esac
  grep -q '^## Report contract' "$f" || [ "$name" = "factory-engineer" ] || fail "$f: no '## Report contract' section"
  grep -q 'BLOCKED-ON OWNER' "$f" || [ "$name" = "factory-engineer" ] || fail "$f: no decline-and-route language"
  names="$names $name"
done
dups="$(tr ' ' '\n' <<<"$names" | sed '/^$/d' | sort | uniq -d)"
[ -z "$dups" ] && ok "agent names unique" || fail "duplicate agent names: $dups"
for r in $REQUIRED_AGENTS; do [ -f ".claude/agents/$r.md" ] || fail "required agent missing: $r"; done
for f in .claude/agents/*.md; do
  b="$(basename "$f" .md)"; case " $REQUIRED_AGENTS " in *" $b "*) ;; *) fail "agent not in matrix: $b";; esac
done
ok "agent frontmatter checked ($(wc -w <<<"$names" | tr -d ' ') agents)"

# --- Hooks
for h in $REQUIRED_HOOKS; do
  p=".claude/hooks/$h"
  [ -f "$p" ] || { fail "hook missing: $p"; continue; }
  [ -x "$p" ] || fail "hook not executable: $p"
  bash -n "$p" 2>/dev/null || fail "hook syntax error: $p"
  grep -q "$h" .claude/settings.json 2>/dev/null || fail "hook not referenced in settings.json: $h"
done
for p in .claude/hooks/*.sh; do
  b="$(basename "$p")"; case " $REQUIRED_HOOKS " in *" $b "*) ;; *) fail "unregistered hook script: $b";; esac
done
for ref in $(grep -o '\.claude/hooks/[A-Za-z0-9_.-]*' .claude/settings.json 2>/dev/null | sort -u); do
  [ -x "$ref" ] || fail "settings.json references missing or non-executable hook: $ref"
done
ok "hooks checked"

# --- Commands: exist and name an existing agent
for c in $REQUIRED_COMMANDS; do
  f=".claude/commands/$c.md"
  [ -f "$f" ] || { fail "command missing: $f"; continue; }
  ag="$(grep -oE '`[a-z-]+-(engineer|reviewer|responder|updater)`' "$f" | tr -d '`' | sort -u)"
  [ -n "$ag" ] || fail "$f: names no responsible agent"
  for a in $ag; do [ -f ".claude/agents/$a.md" ] || fail "$f: names unknown agent $a"; done
  grep -qi 'gate' "$f" || fail "$f: states no gates"
done
ok "commands checked"

# --- Orphans against docs/agents.md
if [ -f docs/agents.md ]; then
  for r in $REQUIRED_AGENTS; do grep -q "\`$r\`" docs/agents.md || fail "agent not listed in docs/agents.md: $r"; done
  for h in $REQUIRED_HOOKS; do grep -q "$h" docs/agents.md || fail "hook not listed in docs/agents.md: $h"; done
  for c in $REQUIRED_COMMANDS; do grep -q "/$c" docs/agents.md || fail "command not listed in docs/agents.md: /$c"; done
else
  fail "docs/agents.md missing"
fi
grep -q '@docs/agents.md' CLAUDE.md 2>/dev/null || fail "CLAUDE.md does not import docs/agents.md"

[ "$rc" -eq 0 ] && echo "VALIDATION PASSED" >&2 || echo "VALIDATION FAILED" >&2
exit "$rc"
