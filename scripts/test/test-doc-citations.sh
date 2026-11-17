#!/usr/bin/env bash
# Offline test of the least-privilege table in infra/terraform/README.md, section "Deployment
# role" (P13-R1-04; the P12-R2-01 evidence): every action of the deployment role is cited as
#   `scripts/<script>.sh` step "<step name>": `<call text>`
# or `scripts/<script>.sh` function "<function>": `<call text>`, never by line number. For each
# citation this test checks that the script has that ::step:: (a `step "<step name>...` line) or
# function, and that the call text occurs inside it: between that step line and the next step
# line, or between `<function>() {` and the closing `}`. So a moved or renamed call fails here
# instead of leaving a stale citation. Also: every table row has at least one citation and the
# section holds no `.sh:<line>` reference. Reads the README and the scripts only.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

README="${REAL_ROOT}/infra/terraform/README.md"
[[ -f "$README" ]] || fail "missing ${README}"
SECTION="${T}/section.md"
sed -n '/^Every action the role holds/,/^Not held, so done/p' "$README" >"$SECTION"
[[ -s "$SECTION" ]] || fail "the Deployment role table was not found in infra/terraform/README.md"

if grep -nE '\.sh:[0-9]+' "$SECTION"; then fail "the table still cites line numbers (above)"; fi
ok "the least-privilege table cites no script line numbers"

rows="$(grep -c '^| `' "$SECTION" || true)"
[[ "$rows" == 12 ]] || fail "expected the 12 action rows of the deployment role, found ${rows}"
while IFS= read -r row; do
  [[ "$row" == *'`scripts/'*'.sh` '*' "'*'": `'* ]] || fail "a row without a step or function citation: ${row}"
done < <(grep '^| `' "$SECTION")
ok "each of the 12 action rows cites at least one script step or function"

# One citation per line: script, kind, name, call text.
perl -ne 'while (/`scripts\/([A-Za-z0-9._\/-]+\.sh)` (step|function) "([^"]+)": `([^`]+)`/g) { print "$1\t$2\t$3\t$4\n" }' \
  "$SECTION" >"${T}/citations.tsv"
n="$(grep -c . "${T}/citations.tsv" || true)"
((n >= 12)) || fail "expected at least 12 citations, found ${n}"

# in_section <file> <step|function> <name> <call text>: 0 found inside, 1 not inside, 2 no such
# step or function.
in_section() {
  perl -e '
    my ($file, $kind, $name, $frag) = @ARGV;
    open(my $fh, "<", $file) or exit 3;
    my ($in, $seen, $found) = (0, 0, 0);
    while (my $line = <$fh>) {
      if ($kind eq "step") {
        if ($line =~ /^\s*step "/) {
          $in = index($line, "step \"$name") >= 0 ? 1 : 0;
          $seen ||= $in;
          next;
        }
      } else {
        if ($line =~ /^\Q$name\E\(\) \{/) { $in = 1; $seen = 1; next }
        $in = 0 if $in && $line =~ /^\}/;
      }
      $found = 1 if $in && index($line, $frag) >= 0;
    }
    exit($seen ? ($found ? 0 : 1) : 2);
  ' "$@"
}

while IFS=$'\t' read -r script kind name call; do
  f="${SCRIPTS_SRC}/${script#scripts/}"
  [[ -f "$f" ]] || fail "cited script ${script} does not exist"
  st=0
  in_section "$f" "$kind" "$name" "$call" || st=$?
  case "$st" in
    0) ;;
    2) fail "${script} has no ${kind} \"${name}\" (cited in infra/terraform/README.md)" ;;
    *) fail "${script} ${kind} \"${name}\" does not contain \`${call}\` (cited in infra/terraform/README.md)" ;;
  esac
done <"${T}/citations.tsv"
ok "each of the ${n} citations names an existing step or function that contains the cited call"

echo "PASS: ${PASS} checks (infra/terraform/README.md deployment-role citations; read-only)"
