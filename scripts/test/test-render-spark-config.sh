#!/usr/bin/env bash
# Offline tests of scripts/render-spark-config.sh (P15-WO-16b, rule cloud-config-render/1): the
# committed template modules/spark/conf/course/application.conf rendered with a fake `terraform
# output -json` (scripts/test/fakes/terraform). Happy path (dry run writes nothing; --execute
# writes exactly the template with the seven tokens replaced, mode 600, sha256 printed; --replace;
# a gitignored target/ path), no value on stdout, and every refusal (empty or missing value,
# malformed value, missing token, a remaining "${", neptune_port, index names, a modified or
# untracked template, --out inside the repository, an existing --out, unknown environment).
# shellcheck disable=SC2016 # the "${...}" strings below are literal template tokens
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
TPL_REL="modules/spark/conf/course/application.conf"
mkdir -p "$(dirname "$TPL_REL")"
cp "${REAL_ROOT}/${TPL_REL}" "$TPL_REL"
commit_all "the template" >/dev/null
ACCT="2109""87654321"            # assembled at run time, so no account-like literal sits here
SUFFIX="9f3c2a1b"
ENDPOINT="scholarchain-course-graph.cluster-cabcdefghijk.us-east-1.neptune.amazonaws.com"
# outputs <jq filter applied to the good outputs>: writes the fake terraform outputs.
outputs() {
  write_outputs
  jq --arg a "$ACCT" --arg s "$SUFFIX" --arg e "$ENDPOINT" '. + {
    bucket_names: {raw: "scholarchain-course-\($s)-raw", curated: "scholarchain-course-\($s)-curated", graph: "scholarchain-course-\($s)-graph",
      rag: "scholarchain-course-\($s)-rag", reports: "scholarchain-course-\($s)-reports", logs: "scholarchain-course-\($s)-logs",
      artifact: "scholarchain-course-\($s)-artifact"},
    neptune_endpoint: $e, neptune_port: 8182, vector_bucket_name: "scholarchain-course-\($s)-vectors",
    vector_index_names: {"collaboration-community-v1": "collaboration-community-v1", "collaboration-path-v1": "collaboration-path-v1",
      "paper-abstract-v1": "paper-abstract-v1", "researcher-profile-v1": "researcher-profile-v1",
      "topic-institution-summary-v1": "topic-institution-summary-v1"},
    pipeline_state_machine_arn: "arn:aws:states:us-east-1:\($a):stateMachine:scholarchain-course-bounded-pipeline"} | '"${1:-.}" \
    "${FAKE_DIR}/outputs.json" >"${FAKE_DIR}/o.tmp"
  mv "${FAKE_DIR}/o.tmp" "${FAKE_DIR}/outputs.json"
}
PRIV="${T}/private"
mkdir -m 700 "$PRIV"
R=(bash scripts/render-spark-config.sh --env course)
# The expected rendering, built independently of the script (sed on the same seven tokens).
sed -e "s/\${RAW_BUCKET}/scholarchain-course-${SUFFIX}-raw/" -e "s/\${CURATED_BUCKET}/scholarchain-course-${SUFFIX}-curated/" \
  -e "s/\${GRAPH_BUCKET}/scholarchain-course-${SUFFIX}-graph/" -e "s/\${RAG_BUCKET}/scholarchain-course-${SUFFIX}-rag/" \
  -e "s/\${NEPTUNE_ENDPOINT}/${ENDPOINT}/" -e "s/\${VECTOR_BUCKET}/scholarchain-course-${SUFFIX}-vectors/" \
  -e "s/\${SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID}/${ACCT}/" "$TPL_REL" >"${T}/expected.conf"
EXPECTED_SHA="$(shasum -a 256 "${T}/expected.conf" | cut -c1-64)"
no_values() { # no_values <output file>: no rendered value reaches stdout or stderr
  local f="$1" v
  for v in "$ACCT" "$SUFFIX" "$ENDPOINT"; do
    if grep -qF "$v" "$f"; then fail "a value appeared in the output: $(basename "$f")"; fi
  done
}

# ---------------------------------------------------------------- happy path
outputs
reset_fake_logs
out="${T}/dry.out"
run_ok "dry run" "$out" "${R[@]}" --out "${PRIV}/application.conf"
has "$out" "DRY RUN: nothing was written"
has "$out" "rendered $(wc -c <"${T}/expected.conf" | tr -d ' ') bytes, sha256 ${EXPECTED_SHA} (content not shown"
[[ ! -e "${PRIV}/application.conf" ]] || fail "the dry run wrote the file"
no_aws_calls "dry run"
no_values "$out"
ok "the dry run checks everything, prints the rendered sha256 and writes nothing; no AWS call; no value shown"
out="${T}/exec.out"
run_ok "execute" "$out" "${R[@]}" --out "${PRIV}/application.conf" --execute
cmp -s "${PRIV}/application.conf" "${T}/expected.conf" || fail "the rendered file differs from the template with the seven tokens replaced"
[[ -n "$(find "${PRIV}/application.conf" -maxdepth 0 -type f -perm 600 -print)" ]] || fail "the rendered file is not mode 600"
has "$out" "wrote ${PRIV}/application.conf (sha256 ${EXPECTED_SHA}; template sha256 $(shasum -a 256 "$TPL_REL" | cut -c1-64); rule cloud-config-render/1)"
has "$out" "put_in ${PRIV}/application.conf config/application.conf"
if grep -qF '${' "${PRIV}/application.conf"; then fail "a token remained"; fi
grep -qF "awsAccountId = \"${ACCT}\"" "${PRIV}/application.conf" || fail "the account ID was not rendered"
no_aws_calls "execute"
no_values "$out"
[[ -z "$(find "$PRIV" -name '.application.conf.*' -print)" ]] || fail "a temporary file was left behind"
ok "--execute writes exactly the template with the seven tokens replaced (byte for byte against an independent sed), mode 600, and prints its sha256 and the template's; no value on stdout"
run_refused "existing --out" "--out already exists (create-only); rerun with --replace" "${R[@]}" --out "${PRIV}/application.conf" --execute
SUFFIX="7e7e7e7e"
outputs
run_ok "replace" "${T}/replace.out" "${R[@]}" --out "${PRIV}/application.conf" --replace --execute
grep -qF "scholarchain-course-7e7e7e7e-graph" "${PRIV}/application.conf" || fail "--replace did not re-render"
SUFFIX="9f3c2a1b"
outputs
mkdir -p target/spark-config
run_ok "under gitignored target/" "${T}/target.out" "${R[@]}" --out "${REPO}/target/spark-config/application.conf" --execute
cmp -s "${REPO}/target/spark-config/application.conf" "${T}/expected.conf" || fail "the target/ rendering differs"
[[ -z "$(git status --porcelain)" ]] || fail "the rendered file shows in git status: $(git status --porcelain)"
ok "create-only (an existing --out is refused), --replace re-renders after a re-apply, and a gitignored <repo>/target/ path is accepted and stays out of git status"

# ---------------------------------------------------------------- refusals (nothing written)
refuse_with() { # refuse_with <label> <jq filter on the good outputs> <message>
  outputs "$2"
  rm -f "${PRIV}/r.conf"
  run_refused "$1" "$3" "${R[@]}" --out "${PRIV}/r.conf" --execute
  [[ ! -e "${PRIV}/r.conf" ]] || fail "${1}: a file was written"
  no_values "${T}/refused.out"
}
refuse_with "empty graph bucket" '.bucket_names.graph = ""' 'the value for ${GRAPH_BUCKET} is empty'
refuse_with "no rag bucket" 'del(.bucket_names.rag)' 'the value for ${RAG_BUCKET} is empty'
refuse_with "no Neptune endpoint output" 'del(.neptune_endpoint)' "no Terraform output neptune_endpoint"
refuse_with "empty vector bucket" '.vector_bucket_name = ""' 'the value for ${VECTOR_BUCKET} is empty'
refuse_with "a bucket name with a quote" '.bucket_names.raw = "raw\"x"' 'the value for ${RAW_BUCKET} is not a bucket name'
refuse_with "an endpoint with a dollar sign" '.neptune_endpoint = "a${b}.example.com"' 'the value for ${NEPTUNE_ENDPOINT} is not a host name'
refuse_with "an ARN without an account" '.pipeline_state_machine_arn = "arn:aws:states:us-east-1::stateMachine:x"' 'the value for ${SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID} is empty'
refuse_with "an ARN with a short account field" '.pipeline_state_machine_arn = "arn:aws:states:us-east-1:12345:stateMachine:x"' "is not a 12-digit account ID"
refuse_with "neptune_port 8183" '.neptune_port = 8183' "neptune_port is 8183, not 8182"
refuse_with "an index name missing" 'del(.vector_index_names["paper-abstract-v1"])' "vector_index_names differ from the template's s3Vectors.indexes names"
refuse_with "an extra index name" '.vector_index_names["extra-v1"] = "extra-v1"' "vector_index_names differ"
refuse_with "a renamed index" '.vector_index_names["paper-abstract-v1"] = "paper-abstract-v2"' "vector_index_names differ"
no_aws_calls "refusals"
ok "refused with nothing written and no value shown: an empty or missing bucket, endpoint or vector bucket; a quote or dollar sign in a value; a missing or short account field; neptune_port 8183; a missing, extra or renamed index"
outputs
# A token the rule does not name, and a template without one of the seven tokens (each committed).
printf '# extra\nother = "${OTHER_VALUE}"\n' >>"$TPL_REL"
commit_all "template with a foreign token" >/dev/null
run_refused "a remaining dollar-brace" 'a ${ remains after rendering' "${R[@]}" --out "${PRIV}/r.conf" --execute
git_repo checkout -q HEAD~1 -- "$TPL_REL"
commit_all "template restored" >/dev/null
sed 's/"\${RAG_BUCKET}"/"fixed-rag"/' "$TPL_REL" >"${T}/t.conf" && cp "${T}/t.conf" "$TPL_REL"
commit_all "template without the rag token" >/dev/null
run_refused "a template without a token" 'the template has no ${RAG_BUCKET} token' "${R[@]}" --out "${PRIV}/r.conf" --execute
git_repo checkout -q HEAD~1 -- "$TPL_REL"
commit_all "template restored again" >/dev/null
echo "# local edit" >>"$TPL_REL"
run_refused "a modified template" "the template differs from HEAD" "${R[@]}" --out "${PRIV}/r.conf" --execute
git_repo checkout -q -- "$TPL_REL"
git_repo rm -q --cached -- "$TPL_REL"
run_refused "an untracked template" "the template is not tracked by git (commit it first)" "${R[@]}" --out "${PRIV}/r.conf" --execute
git_repo add -- "$TPL_REL"
[[ ! -e "${PRIV}/r.conf" ]] || fail "a template refusal wrote a file"
ok "a template with a foreign dollar-brace token, without one of the seven tokens, modified from HEAD, or untracked is refused"
run_refused "--out inside the repository" "is inside the repository and not gitignored" "${R[@]}" --out "${REPO}/application.conf" --execute
run_refused "relative --out" "--out must be an absolute path" "${R[@]}" --out application.conf
run_refused "missing directory" "must exist and be a real directory" "${R[@]}" --out "${T}/nope/application.conf"
ln -s "${PRIV}/application.conf" "${PRIV}/link.conf"
run_refused "symlink --out" "--out is a symlink" "${R[@]}" --out "${PRIV}/link.conf" --replace --execute
run_refused "unknown environment" "unknown environment 'prod'" bash scripts/render-spark-config.sh --env prod --out "${PRIV}/x.conf"
set +e
bash scripts/render-spark-config.sh --env course >/dev/null 2>&1
st=$?
set -e
[[ "$st" == 2 ]] || fail "a missing --out exits ${st}, not 2"
[[ ! -e "${REPO}/application.conf" ]] || fail "a refused run wrote into the repository"
ok "--out inside the repository (not gitignored), relative, in a missing directory or a symlink is refused; unknown environment refused; a missing --out is a usage error (exit 2)"
# The real committed template carries the seven tokens and the five index names (the test above
# copies it, so a template change that breaks the rule fails here first).
for t in RAW_BUCKET CURATED_BUCKET GRAPH_BUCKET RAG_BUCKET NEPTUNE_ENDPOINT VECTOR_BUCKET SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID; do
  [[ "$(grep -cF "\${${t}}" "${REAL_ROOT}/${TPL_REL}")" == 1 ]] || fail "the committed template does not hold \${${t}} exactly once"
done
[[ "$(grep -cF '${' "${REAL_ROOT}/${TPL_REL}")" == 7 ]] || fail "the committed template holds a dollar-brace other than the seven tokens"
ok "the repository's template holds each of the seven tokens exactly once and no other dollar-brace"

echo "PASS: ${PASS} checks (render-spark-config.sh; offline, fake terraform only)"
