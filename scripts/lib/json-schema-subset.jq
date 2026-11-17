# scripts/lib/json-schema-subset.jq - validates the input JSON against a JSON Schema (2020-12)
# that uses only a small keyword subset (owner: infra-engineer; used by scripts/run-experiment.sh
# with scripts/experiment-manifest.schema.json). No third-party validator is needed: jq only.
#
# Usage: jq -r --slurpfile schema <schema.json> -f scripts/lib/json-schema-subset.jq <doc.json>
# Prints "OK", or one "<JSON path>: <problem>" line per problem.
#
# Supported keywords (any other keyword in the schema is itself reported as a problem, so the
# subset can never silently ignore a rule): $schema $id $comment title description type const
# pattern minLength maxLength minimum maximum exclusiveMinimum minItems maxItems items prefixItems
# required properties additionalProperties minProperties. As in 2020-12, "items" applies to the
# elements after those that "prefixItems" covers; "integer" is a number without a fraction.

def known: ["$schema", "$id", "$comment", "title", "description", "type", "const", "pattern", "minLength",
  "maxLength", "minimum", "maximum", "exclusiveMinimum", "minItems", "maxItems", "items", "prefixItems",
  "required", "properties", "additionalProperties", "minProperties"];

def jtypes: if type == "number" and . == floor then ["number", "integer"] else [type] end;

def typeok($t): ($t | if type == "array" then . else [.] end) as $want | any(jtypes[]; . as $x | $want | index($x) != null);

def check($s; $p):
  if ($s | type) != "object" then ["\($p): schema is not an object"]
  elif (($s | keys) - known | length) > 0 then ["\($p): unsupported schema keyword(s) \(($s | keys) - known | join(", "))"]
  elif ($s | has("type")) and (typeok($s.type) | not) then
    ["\($p): must be of type \($s.type | if type == "array" then join(" or ") else . end)"]
  else
    [
      (if ($s | has("const")) and (. != $s.const) then "\($p): must be \($s.const | tojson)" else empty end),
      (if type == "string" then
        ((if ($s | has("minLength")) and (length < $s.minLength) then "\($p): shorter than \($s.minLength) characters" else empty end),
         (if ($s | has("maxLength")) and (length > $s.maxLength) then "\($p): longer than \($s.maxLength) characters" else empty end),
         (if ($s | has("pattern")) and (test($s.pattern) | not) then "\($p): does not match \($s.pattern)" else empty end))
      else empty end),
      (if type == "number" then
        ((if ($s | has("minimum")) and (. < $s.minimum) then "\($p): below the minimum \($s.minimum)" else empty end),
         (if ($s | has("maximum")) and (. > $s.maximum) then "\($p): above the maximum \($s.maximum)" else empty end),
         (if ($s | has("exclusiveMinimum")) and (. <= $s.exclusiveMinimum) then "\($p): must be greater than \($s.exclusiveMinimum)" else empty end))
      else empty end),
      (if type == "array" then
        ((if ($s | has("minItems")) and (length < $s.minItems) then "\($p): fewer than \($s.minItems) item(s)" else empty end),
         (if ($s | has("maxItems")) and (length > $s.maxItems) then "\($p): more than \($s.maxItems) item(s)" else empty end),
         (($s.prefixItems // []) as $pre | . as $a | range(0; length) as $i | $a[$i]
           | if $i < ($pre | length) then check($pre[$i]; "\($p)[\($i)]")[]
             elif ($s | has("items")) then check($s.items; "\($p)[\($i)]")[]
             else empty end))
      else empty end),
      (if type == "object" then
        (. as $o
         | ((($s.required // [])[] | select(. as $k | $o | has($k) | not) | "\($p).\(.): is required"),
            (if ($s | has("minProperties")) and (length < $s.minProperties) then "\($p): fewer than \($s.minProperties) propert(ies)" else empty end),
            (to_entries[] | .key as $k | .value
              | if ($s.properties // {}) | has($k) then check($s.properties[$k]; "\($p).\($k)")[]
                elif $s.additionalProperties == false then "\($p): unknown field '\($k)'"
                elif ($s.additionalProperties | type) == "object" then check($s.additionalProperties; "\($p).\($k)")[]
                else empty end)))
      else empty end)
    ]
  end;

check($schema[0]; "$") | if length == 0 then "OK" else .[] end
