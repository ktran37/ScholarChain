#!/usr/bin/env bash
# PostToolUse formatter (constitutional file; owner: factory-engineer).
# Formats a Scala file after Write/Edit/MultiEdit. Exits 0 harmlessly when the
# changed file is not Scala, no longer exists, or the formatter is not yet
# installed/configured (before the build skeleton exists in Phase 2).
# Exit 2 (feedback to the agent) only when scalafmt runs and fails.
set -u

INPUT="$(cat)"
command -v jq >/dev/null 2>&1 || exit 0

file="$(jq -r '.tool_input.file_path // ""' <<<"$INPUT")"
[ -n "$file" ] || exit 0

case "$file" in
  *.scala|*.sc|*.sbt) ;;
  *) exit 0 ;;
esac

[ -f "$file" ] || exit 0

root="${CLAUDE_PROJECT_DIR:-$(jq -r '.cwd // ""' <<<"$INPUT")}"
[ -n "$root" ] || root="$PWD"
conf="$root/.scalafmt.conf"

if [ ! -f "$conf" ]; then
  echo "format-scala.sh: no .scalafmt.conf yet (build-engineer creates it in Phase 2); skipped formatting $file" >&2
  exit 0
fi
if ! command -v scalafmt >/dev/null 2>&1; then
  echo "format-scala.sh: scalafmt not on PATH; skipped $file. 'sbt check' still enforces formatting. Install scalafmt (for example: cs install scalafmt) to format on every edit." >&2
  exit 0
fi

if ! out="$(scalafmt --non-interactive --config "$conf" "$file" 2>&1)"; then
  printf 'format-scala.sh: scalafmt failed on %s (likely a syntax error). Fix the file; do not disable the formatter.\n%s\n' "$file" "$out" >&2
  exit 2
fi
exit 0
