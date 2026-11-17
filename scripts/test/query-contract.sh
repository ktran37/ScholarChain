#!/usr/bin/env bash
# query-contract.sh <QueryCommand.scala> - prints, as JSON, the POST /v1/query body contract that
# QueryCommand.parse enforces, read from the Scala source (owner: infra-engineer; used by the
# smoke-test tests so the fake service validates requests by the code's own rules, not by a copy):
#   top                      the TopKeys set
#   sections.<name>.allowed  the objectAt(..., Set(...)) keys of section(top, "<name>")
#   sections.<name>.bool_required / bool_optional    bool(o, p, "<k>", None) / Some(...)
#   sections.<name>.int_required  / int_optional     int(o, ..., "<k>", ..., nullable = false / true)
# It exits non-zero when a part cannot be found, so a refactor of QueryCommand.scala breaks the
# test loudly instead of letting it pass on an empty contract.
set -euo pipefail

src="${1:?usage: query-contract.sh <QueryCommand.scala>}"
[[ -f "$src" ]] || { echo "query-contract: no such file ${src}" >&2; exit 2; }
flat="$(tr '\n' ' ' <"$src" | tr -s ' ')"

names() { { grep -o '"[A-Za-z]*"' || true; } | tr -d '"' | jq -R -s 'split("\n") | map(select(length > 0))'; }

top="$(printf '%s' "$flat" | sed -n 's/.*private val TopKeys = Set(\([^)]*\)).*/\1/p' | names)"
[[ "$(jq length <<<"$top")" -gt 0 ]] || { echo "query-contract: TopKeys not found" >&2; exit 3; }

sections='{}'
for s in constraints analysis retrieval output; do
  block="$(printf '%s' "$flat" | awk -v s="section(top, \"${s}\")" '{
    i = index($0, s); if (i == 0) exit 1
    rest = substr($0, i); j = index(rest, "} yield"); if (j == 0) exit 1
    print substr(rest, 1, j) }')" || { echo "query-contract: section ${s} not found" >&2; exit 3; }
  allowed="$(printf '%s' "$block" | sed -n 's/^[^S]*Set( *\([^)]*\)).*/\1/p' | names)"
  # grep finds nothing for an empty list; `|| true` keeps the pipeline status at 0.
  breq="$({ printf '%s' "$block" | grep -o 'bool(o, p, "[A-Za-z]*", None)' || true; } | names)"
  bopt="$({ printf '%s' "$block" | grep -o 'bool(o, p, "[A-Za-z]*", Some(' || true; } | names)"
  # int(o, <path>, "<key>", lo, hi, nullable = ...): the key is the first quoted plain name.
  ireq="$({ printf '%s' "$block" | grep -o 'int(o, [^,]*, "[A-Za-z]*",[^)]*nullable = false)' || true; } | sed 's/^int(o, [^,]*, //' | names)"
  iopt="$({ printf '%s' "$block" | grep -o 'int(o, [^,]*, "[A-Za-z]*",[^)]*nullable = true)' || true; } | sed 's/^int(o, [^,]*, //' | names)"
  [[ "$(jq length <<<"$allowed")" -gt 0 ]] || { echo "query-contract: allowed keys of ${s} not found" >&2; exit 3; }
  sections="$(jq --arg s "$s" --argjson a "$allowed" --argjson br "$breq" --argjson bo "$bopt" \
    --argjson ir "$ireq" --argjson io "$iopt" \
    '. + {($s): {allowed: $a, bool_required: $br, bool_optional: $bo, int_required: $ir, int_optional: $io}}' <<<"$sections")"
done
jq -n --argjson top "$top" --argjson sections "$sections" '{top: $top, sections: $sections}'
