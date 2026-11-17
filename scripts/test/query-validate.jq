# query-validate.jq - validates a POST /v1/query body against the contract printed by
# scripts/test/query-contract.sh (read from QueryCommand.scala). Input: the body. $c: the contract
# (--slurpfile c). Output: "OK" or the first error, worded like QueryCommand's INVALID_FIELD
# messages ("<path>: is required", "<path>: unknown field '<k>'").
. as $b
| $c[0] as $c
| if ($b | type) != "object" then "$: must be an object"
  else
    ([$b | keys[] | select(. as $k | $c.top | any(. == $k) | not)]) as $unknown
    | if ($unknown | length) > 0 then "$: unknown field '\($unknown[0])'"
      elif ($b.question | type) != "string" or ($b.question | test("^\\s*$")) then "$.question: is required"
      else
        [ $c.sections | to_entries[] | .key as $s | .value as $r | $b[$s] as $v
          | if $v == null then empty
            elif ($v | type) != "object" then "$.\($s): must be an object"
            else
              ([$v | keys[] | select(. as $k | $r.allowed | any(. == $k) | not)] | map("$.\($s): unknown field '\(.)'") | .[]),
              ($r.bool_required[] | select(($v[.] | type) != "boolean") | "$.\($s).\(.): is required"),
              ($r.bool_optional[] | select(. as $k | $v | has($k)) | select(($v[.] | type) != "boolean") | "$.\($s).\(.): must be true or false"),
              ($r.int_required[] | select(($v[.] | type) != "number") | "$.\($s).\(.): is required"),
              ($r.int_optional[] | select(. as $k | $v | has($k)) | select(($v[.] | type) != "number" and $v[.] != null) | "$.\($s).\(.): must be a whole number")
            end ]
        | if length > 0 then .[0] else "OK" end
      end
  end
