#!/usr/bin/env bash
# Test-marker hook (constitutional file; owner: factory-engineer).
#
#   verify-tests-ran.sh --record   PostToolUse(Bash): after a SUCCESSFUL `sbt ... check`
#                                  command, touch .claude/.last-test-run.
#   verify-tests-ran.sh            Stop / SubagentStop: refuse to finish while source
#                                  files have changed since the marker (or no marker).
#
# "Source" = *.scala, *.sc, *.sbt, *.java, build.properties, and anything under
# modules/, tests/, project/, prompts/. Changes only under .claude/, docs/, README.md,
# infra/, datasets/ do not require sbt check.
# Marker protection is LIMITED, not absolute. guard-dangerous.sh blocks only: Write/Edit to the
# exact lowercase path, and Bash commands that name the marker together with one of
# > touch tee cp mv rm install truncate, sed -i, or date -s (case-insensitive verbs; the
# marker path itself is case-sensitive). Interpreter writes are NOT matched (for example
# node or ruby file writes, awk piped to dd, and python -c writes whose text has no .claude/
# path), and a case-variant path is not matched. A forged marker lets the Stop hook pass
# without a real sbt check. See docs/agents.md Known gaps, F2 and F2b.
set -u

INPUT="$(cat)"
root="${CLAUDE_PROJECT_DIR:-$PWD}"
marker="$root/.claude/.last-test-run"

if [ "${1:-}" = "--record" ]; then
  command -v jq >/dev/null 2>&1 || exit 0
  cmd="$(jq -r '.tool_input.command // ""' <<<"$INPUT")"
  # Must be an sbt invocation whose targets include `check` (the definition of done).
  grep -Eq '^(cd [^;&|]+ && )?(\./)?sbt( [^;&|]*)?[[:space:]"]check[[:space:]"]*($|[[:space:]])' <<<"$cmd" || exit 0
  grep -Eq '(^|[^a-zA-Z])(echo|printf)[[:space:]]' <<<"$cmd" && exit 0
  resp="$(jq -r '.tool_response | tostring' <<<"$INPUT")"
  if grep -q '\[success\]' <<<"$resp" && ! grep -q '\[error\]' <<<"$resp"; then
    mkdir -p "$root/.claude" && touch "$marker"
  fi
  exit 0
fi

# ---- Stop mode
git -C "$root" rev-parse --is-inside-work-tree >/dev/null 2>&1 || exit 0

SRC_RE='(\.scala|\.sc|\.sbt|\.java)$|(^|/)build\.properties$|^(modules|tests|project|prompts)/'
changed="$(git -C "$root" status --porcelain=v1 -uall 2>/dev/null | sed -E 's/^.{3}//; s/.* -> //' | grep -E "$SRC_RE" | grep -Ev '^(\.claude|docs)/')"
[ -n "$changed" ] || exit 0

if [ ! -f "$marker" ]; then
  printf 'BLOCKED by verify-tests-ran.sh: source files changed but tests have not been run in this checkout.\n  Changed: %s\n  Run: sbt check   (the repository definition of done). Then report TEST RESULTS with the real output.\n  If sbt or the build does not exist yet, report BLOCKED-ON OWNER: build-engineer instead of claiming completion.\n' "$(printf '%s' "$changed" | head -5 | tr '\n' ' ')" >&2
  exit 2
fi

stale=""
while IFS= read -r f; do
  [ -n "$f" ] && [ -e "$root/$f" ] || continue
  if [ "$root/$f" -nt "$marker" ]; then stale="$stale $f"; fi
done <<<"$changed"

if [ -n "$stale" ]; then
  printf 'BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes.\n  Newer than last passing check:%s\n  Run: sbt check   and fix failures before stopping. Do not edit .claude/.last-test-run.\n' "$(printf '%s' "$stale" | cut -c1-300)" >&2
  exit 2
fi
exit 0
