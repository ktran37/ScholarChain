#!/usr/bin/env bash
# Offline tests of scripts/archive-evidence.sh (decision D6; README Phase 13 work order item 8):
# redaction of 12-digit account IDs (AWS's public ELB account 127311923021 and the documentation
# example 111122223333 survive; a 13-digit number is not touched) and of AROA unique IDs, in file
# contents and destination paths; e-mail addresses (P13-R1-02) in contents and paths, counted in
# INDEX.md; state, plan, plan-JSON (every writer's name, and plan or state JSON under any name by
# content, P13-R1-01), .env, token and .terraform files, symlinks and files that are not text
# (P13-R1-03) are never copied and are listed as excluded; a plan file's sha256 is recorded without
# copying it; absent items are listed; INDEX.md and SHA256SUMS match the files; a non-empty or
# nested --out, a missing --metrics file and usage errors are refused; --upload (fake aws) refuses
# a non-empty prefix, reports an upload failure with exit 3 and is the only AWS use.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
HEAD_SHA="$(head_of)"
ACCT="1234""56789012" # assembled at run time, so no account-like literal sits in this file
AROA_ID="AROA""EXAMPLEID12345678"

# ---------------------------------------------------------------- the evidence sources
mkdir -p target/check/20261117T000000Z target/plans/course target/deployments/course-1/.terraform/providers \
  target/smoke/local-run-1/responses target/package/abc/jars target/experiments/fixture-echo/20261117T000000Z \
  experiments/out-1
cat >target/check/20261117T000000Z/summary.txt <<EOF
check.sh: ALL GATES PASSED (13 steps)
role arn:aws:iam::${ACCT}:role/scholarchain-course-deployer
elb account 127311923021 and documentation account 111122223333
unique id ${AROA_ID}
thirteen digits 1${ACCT} stay
EOF
echo "log for ${ACCT}" >"target/check/20261117T000000Z/report-${ACCT}.txt"
ln -s /etc/hosts target/check/20261117T000000Z/link.txt
echo "plan bytes" >target/plans/course/course-abc-infra-20261117T000000Z.tfplan
echo "Plan: 1 to add (account ${ACCT})" >target/plans/course/course-abc-infra-20261117T000000Z.plan.log
echo '{"sensitive": "value"}' >target/plans/course/course-abc-infra-20261117T000000Z.plan.json
echo '{"planSha256": "x", "region": "us-east-1"}' >target/plans/course/course-abc-infra-20261117T000000Z.plan-record.json
echo '{"version": 4}' >target/plans/course/terraform.tfstate
echo '{"imageDigest": "sha256:00"}' >target/deployments/course-1/deployment.json
echo '{"sensitive": "value"}' >target/deployments/course-1/plan.json # deploy.sh writes this file
echo '{"version": 4}' >target/deployments/course-1/terraform.tfstate
echo "plan bytes" >target/deployments/course-1/copy.tfplan
echo 'X=1' >target/deployments/course-1/.env.local
echo 'provider' >target/deployments/course-1/.terraform/providers/p
echo 'not a real token' >target/smoke/local-run-1/api-token
echo '{"status":"UP"}' >target/smoke/local-run-1/responses/healthz.body
jq -n '{tag: "abc", image: {reference: "scholarchain-services:abc", localImageId: "sha256:1111", platform: "linux/arm64"}}' >target/package/abc/manifest.json
echo "aaaa  jars/x.jar" >target/package/abc/SHA256SUMS
echo "jar" >target/package/abc/jars/x.jar
jq -n '{experimentId: "fixture-echo", outputDir: "experiments/out-1"}' >target/experiments/fixture-echo/20261117T000000Z/run-record.json
echo "result" >experiments/out-1/result.txt
# P13-R1-01: plan JSON written by rollback.sh (no-drift.json) and cleanup.sh ("$1.json" of
# preview.destroy.tfplan and destroy.tfplan), excluded by name (their content here is not plan-shaped,
# so only the name rule can catch them); plan and state JSON under harmless names, caught by content.
mkdir -p target/rollbacks/course-1 target/cleanup/course-1/preserved/log-exports
echo '{"targetSha": "x"}' >target/rollbacks/course-1/rollback.json
echo '{"sensitive": "value"}' >target/rollbacks/course-1/no-drift.json
echo '{"sensitive": "value"}' >target/cleanup/course-1/preview.destroy.tfplan.json
echo '{"sensitive": "value"}' >target/cleanup/course-1/destroy.tfplan.json
jq -n '{format_version: "1.2", terraform_version: "1.16.5", prior_state: {values: {root_module: {}}}, planned_values: {}}' \
  >target/deployments/course-1/renamed-plan.txt
jq -n '{format_version: "1.0", terraform_version: "1.16.5", values: {root_module: {}}}' >target/deployments/course-1/show-state.json
jq -n '{version: 4, terraform_version: "1.16.5", serial: 3, lineage: "0000", resources: []}' >target/deployments/course-1/state-copy.json
echo '{"version": 4}' >target/cleanup/course-1/terraform.tfstate-before-cleanup # *.tfstate*, not *.tfstate.*
# P13-R1-02: an SNS e-mail subscription in a plan log and in a cleanup DESTROY line, and an e-mail
# address in a file name (assembled at run time: no e-mail literal in this file).
EMAIL_ADDR="budget.owner""@""example.com"
printf '%s\n' "  # module.foundation.aws_sns_topic_subscription.email[\"${EMAIL_ADDR}\"] will be created" \
  "      + endpoint = \"${EMAIL_ADDR}\"" >>target/plans/course/course-abc-infra-20261117T000000Z.plan.log
printf 'DESTROY\t-\taws_sns_topic_subscription\tmodule.foundation.aws_sns_topic_subscription.email["%s"]\n' "$EMAIL_ADDR" \
  >target/cleanup/course-1/destroy-list.txt
echo "sent" >"target/cleanup/course-1/alerts=${EMAIL_ADDR}=sent.txt"
# P13-R1-03: a real gzip export (its bytes hold the account ID compressed), a text file named .gz,
# a binary file with a NUL byte, and an empty file (text: copied).
printf 'log line for account %s\n' "$ACCT" | gzip -n -c >target/cleanup/course-1/preserved/log-exports/api-final.json.gz
echo "plain text under a .gz name" >target/cleanup/course-1/preserved/log-exports/text-named.gz
printf 'head\000account %s\n' "$ACCT" >target/cleanup/course-1/blob.bin
: >target/cleanup/course-1/empty.log
# P13-R2-05: `terraform show -json` output inside a log, next to other text (not JSON as a whole,
# so only the text rule can catch it): one with the key prior_state (compact JSON), one with the
# keys format_version and resource_changes only (pretty-printed, one key per line), one with white
# space between each key and its colon; a log holding the JSON key format_version without
# resource_changes (`terraform providers schema -json` output) is still copied. P13-R3-01: logs that
# name the keys in prose, quoted but with no colon after them (as this test's own log lines once
# did), are gathered. And a text file whose only NUL byte comes after about 289 KB of lines (BSD
# grep -I reads the first buffer only and calls it text).
{
  echo "::step:: show the plan"
  jq -cn '{format_version: "1.2", terraform_version: "1.16.5", prior_state: {values: {}}}'
  echo "::ok:: shown"
} >target/deployments/course-1/show-in-log.log
{
  echo "plan shown below"
  jq -n '{format_version: "1.2", resource_changes: []}'
} >target/deployments/course-1/changes-in-log.log
printf '%s\n' "plan shown by another JSON printer" '{ "format_version" : "1.2", "resource_changes" : [] }' \
  >target/deployments/course-1/spaced-in-log.log
{
  echo 'the record has no "format_version" key'
  echo "::step:: provider schema"
  jq -cn '{format_version: "1.0", provider_schemas: {}}'
} >target/deployments/course-1/names-format-version.log
echo 'ok - a log holding "prior_state" (quoted, in prose) is never copied' >target/deployments/course-1/prose-prior-state.log
echo 'ok - a log holding "format_version" with "resource_changes" (quoted, in prose) is never copied' \
  >target/deployments/course-1/prose-format-changes.log
perl -e 'print "log line $_\n" for 1..20000; print "\0tail\n"' >target/cleanup/course-1/late-nul.log
echo "{\"metric\": \"CPUUtilization\", \"account\": \"${ACCT}\"}" >"${T}/cw-metrics.json"
OUT="${T}/evidence"
A=(bash scripts/archive-evidence.sh)

# ---------------------------------------------------------------- positive run
reset_fake_logs
out="${T}/archive.out"
run_ok "archive" "$out" "${A[@]}" --out "$OUT" --metrics "${T}/cw-metrics.json"
has "$out" "evidence archived in ${OUT}"
[[ -f "${OUT}/INDEX.md" && -f "${OUT}/SHA256SUMS" ]] || fail "INDEX.md or SHA256SUMS missing"
(cd "$OUT" && shasum -a 256 -c SHA256SUMS >"${T}/sums.out" 2>&1) || fail "SHA256SUMS does not verify: $(cat "${T}/sums.out")"
[[ "$(grep -c . "${OUT}/SHA256SUMS")" == "$(find "$OUT" -type f ! -name SHA256SUMS | wc -l | tr -d ' ')" ]] || fail "SHA256SUMS does not list every file"
ok "INDEX.md and SHA256SUMS are written; SHA256SUMS lists and verifies every file of the archive"
no_aws_calls "archive without --upload"
ok "without --upload no AWS call is made"

# Redaction.
# A standalone 12-digit run (the 13-digit number that contains it is kept on purpose).
if grep -rqE "(^|[^0-9])${ACCT}([^0-9]|$)" "$OUT"; then fail "an account ID survived: $(grep -rlE "(^|[^0-9])${ACCT}([^0-9]|$)" "$OUT")"; fi
S="${OUT}/test-reports/target/check/20261117T000000Z/summary.txt"
has "$S" "arn:aws:iam::<ACCOUNT-ID>:role/scholarchain-course-deployer"
has "$S" "elb account 127311923021 and documentation account 111122223333"
has "$S" "unique id AROA<REDACTED>"
hasnt "$S" "$AROA_ID"
has "$S" "thirteen digits 1"
if grep -qF "1<ACCOUNT-ID>" "$S"; then fail "a 13-digit number was cut by the redaction"; fi
[[ -f "${OUT}/test-reports/target/check/20261117T000000Z/report-ACCOUNT-ID.txt" ]] || fail "the destination path was not redacted: $(find "$OUT" -name 'report-*')"
has "${OUT}/metrics/cw-metrics.json" '"account": "<ACCOUNT-ID>"'
ok "12-digit account IDs are redacted in contents, metric exports and destination paths; 127311923021 and 111122223333 survive; AROA IDs are masked; a 13-digit number is untouched"
grep -qF "| target/check/20261117T000000Z/summary.txt | test-reports/target/check/20261117T000000Z/summary.txt | $(shasum -a 256 "$S" | cut -c1-64) | 2 | 0 |" "${OUT}/INDEX.md" ||
  fail "INDEX.md row for summary.txt: $(grep summary.txt "${OUT}/INDEX.md")"
ok "INDEX.md lists source, destination, sha256 after redaction, the redaction count (2 in summary.txt: one account ID, one AROA ID) and the e-mail count (0)"

# P13-R1-02: e-mail addresses.
if grep -rqF "$EMAIL_ADDR" "$OUT"; then fail "an e-mail address survived: $(grep -rlF "$EMAIL_ADDR" "$OUT")"; fi
if find "$OUT" -name '*@*' | grep -q .; then fail "an e-mail address survived in a path: $(find "$OUT" -name '*@*')"; fi
PL="${OUT}/plans/target/plans/course/course-abc-infra-20261117T000000Z.plan.log"
has "$PL" 'module.foundation.aws_sns_topic_subscription.email["<EMAIL>"] will be created'
has "$PL" '+ endpoint = "<EMAIL>"'
DL="${OUT}/deployments/target/cleanup/course-1/destroy-list.txt"
has "$DL" 'module.foundation.aws_sns_topic_subscription.email["<EMAIL>"]'
[[ -f "${OUT}/deployments/target/cleanup/course-1/alerts=EMAIL=sent.txt" ]] || fail "the destination path was not redacted: $(find "$OUT" -name 'alerts=*')"
grep -qF "| target/plans/course/course-abc-infra-20261117T000000Z.plan.log | plans/target/plans/course/course-abc-infra-20261117T000000Z.plan.log | $(shasum -a 256 "$PL" | cut -c1-64) | 3 | 2 |" "${OUT}/INDEX.md" ||
  fail "INDEX.md row for the plan log: $(grep 'plan.log' "${OUT}/INDEX.md")"
grep -qF "| target/cleanup/course-1/destroy-list.txt | deployments/target/cleanup/course-1/destroy-list.txt | $(shasum -a 256 "$DL" | cut -c1-64) | 1 | 1 |" "${OUT}/INDEX.md" ||
  fail "INDEX.md row for the destroy list: $(grep 'destroy-list' "${OUT}/INDEX.md")"
grep -qF "| target/cleanup/course-1/alerts=<EMAIL>=sent.txt | deployments/target/cleanup/course-1/alerts=EMAIL=sent.txt |" "${OUT}/INDEX.md" ||
  fail "INDEX.md row for the e-mail-named file: $(grep 'alerts=' "${OUT}/INDEX.md")"
grep -qE '^- Files: [0-9]+; redactions: [0-9]+, of which e-mail addresses: 3 ' "${OUT}/INDEX.md" || fail "INDEX.md summary: $(grep '^- Files' "${OUT}/INDEX.md")"
ok "P13-R1-02: e-mail addresses (an SNS subscription in a plan log, a cleanup DESTROY line, a file name) become <EMAIL> in contents and EMAIL in paths; INDEX.md counts them per file (plan log 3 redactions, 2 e-mail) and in total (3 in contents)"
grep -qF "| (--metrics) cw-metrics.json | metrics/cw-metrics.json |" "${OUT}/INDEX.md" || fail "metrics row: $(grep metrics "${OUT}/INDEX.md")"
if grep -rqF "$T" "${OUT}/INDEX.md"; then fail "INDEX.md shows the absolute path of a file outside the repository"; fi
ok "a --metrics file outside the repository is named by its basename only"

# Exclusions.
found="$(find "$OUT" \( -name '*.tfstate' -o -name '*.tfplan' -o -name '*.plan.json' -o -name '.env*' -o -name 'api-token' -o -name '.terraform' -o -name link.txt -o -type l \) -print)"
[[ -z "$found" ]] || fail "excluded files were copied: ${found}"
for row in "| target/deployments/course-1/terraform.tfstate | Terraform state |" "| target/deployments/course-1/plan.json | plan JSON" \
  "| target/deployments/course-1/copy.tfplan | plan file" \
  "| target/deployments/course-1/.env.local | environment file |" "| target/deployments/course-1/.terraform/providers/p | .terraform directory |" \
  "| target/smoke/local-run-1/api-token | token, key, secret or credential file |" "| target/check/20261117T000000Z/link.txt | symlink (not followed) |"; do
  grep -qF -- "$row" "${OUT}/INDEX.md" || fail "INDEX.md lacks the excluded row '${row}'"
done
ok "state, plan JSON, .env, token, .terraform files and symlinks are never copied, and each is listed with its rule"
# P13-R1-01: every plan JSON writer's name, and plan or state JSON under any name.
for f in no-drift.json preview.destroy.tfplan.json destroy.tfplan.json renamed-plan.txt show-state.json state-copy.json terraform.tfstate-before-cleanup; do
  [[ -z "$(find "$OUT" -name "$f")" ]] || fail "${f} was copied into the archive"
done
for row in "| target/rollbacks/course-1/no-drift.json | plan JSON by name" \
  "| target/cleanup/course-1/preview.destroy.tfplan.json | plan JSON by name" "| target/cleanup/course-1/destroy.tfplan.json | plan JSON by name" \
  "| target/deployments/course-1/renamed-plan.txt | Terraform plan or state JSON by content" \
  "| target/deployments/course-1/show-state.json | Terraform plan or state JSON by content" \
  "| target/deployments/course-1/state-copy.json | Terraform state by content" \
  "| target/cleanup/course-1/terraform.tfstate-before-cleanup | Terraform state |"; do
  grep -qF -- "$row" "${OUT}/INDEX.md" || fail "INDEX.md lacks the excluded row '${row}'"
done
[[ -f "${OUT}/deployments/target/rollbacks/course-1/rollback.json" ]] || fail "rollback.json (not plan JSON) was not gathered"
ok "P13-R1-01: no-drift.json, preview.destroy.tfplan.json and destroy.tfplan.json (by name) and plan or state JSON under other names (by content) are never copied; each is listed under Excluded"
# P13-R2-05: plan or state JSON inside a text file.
for f in show-in-log.log changes-in-log.log spaced-in-log.log; do
  [[ -z "$(find "$OUT" -name "$f")" ]] || fail "${f} (terraform show -json output inside a log) was copied into the archive"
  grep -qF -- "| target/deployments/course-1/${f} | Terraform plan or state JSON inside a text file" "${OUT}/INDEX.md" ||
    fail "INDEX.md lacks the excluded row for ${f}: $(grep -F "$f" "${OUT}/INDEX.md" || true)"
done
[[ -f "${OUT}/deployments/target/deployments/course-1/names-format-version.log" ]] ||
  fail "a log holding the JSON key format_version without resource_changes was not gathered"
ok "P13-R2-05: a log holding terraform show -json output (the JSON key prior_state, or the keys format_version and resource_changes; compact, pretty-printed, or with white space before the colon) is never copied and is listed under Excluded; a log holding format_version without resource_changes is gathered"
# P13-R3-01: keys named in prose (quoted, no colon after them) are not JSON keys.
for f in prose-prior-state.log prose-format-changes.log; do
  [[ -f "${OUT}/deployments/target/deployments/course-1/${f}" ]] ||
    fail "${f} (names the keys in prose, no JSON) was not gathered: $(grep -F "$f" "${OUT}/INDEX.md" || true)"
done
ok "P13-R3-01: a log that names the keys prior_state, or format_version and resource_changes, in quoted prose with no colon after them is gathered, not excluded"
# P13-R1-03: files that are not text are listed as not redactable, with their sha256, and not copied.
for f in api-final.json.gz text-named.gz blob.bin; do
  [[ -z "$(find "$OUT" -name "$f")" ]] || fail "${f} was copied into the archive"
done
for row in "| target/cleanup/course-1/preserved/log-exports/api-final.json.gz | not redactable: compressed or archive file (sha256 $(shasum -a 256 target/cleanup/course-1/preserved/log-exports/api-final.json.gz | cut -c1-64)) |" \
  "| target/cleanup/course-1/preserved/log-exports/text-named.gz | not redactable: compressed or archive file" \
  "| target/cleanup/course-1/blob.bin | not redactable: not a text file (sha256 $(shasum -a 256 target/cleanup/course-1/blob.bin | cut -c1-64)) |"; do
  grep -qF -- "$row" "${OUT}/INDEX.md" || fail "INDEX.md lacks the excluded row '${row}'"
done
[[ -f "${OUT}/deployments/target/cleanup/course-1/empty.log" ]] || fail "an empty (text) file was not gathered"
ok "P13-R1-03: a .gz export, a file named .gz and a binary file are never copied unredacted; each is listed as not redactable with its sha256; an empty file is still gathered"
# P13-R2-05: the whole file is read for NUL bytes, not only the first buffer.
[[ -z "$(find "$OUT" -name late-nul.log)" ]] || fail "late-nul.log (a NUL byte after about 289 KB of text) was copied into the archive"
grep -qF -- "| target/cleanup/course-1/late-nul.log | not redactable: not a text file (sha256 $(shasum -a 256 target/cleanup/course-1/late-nul.log | cut -c1-64)) |" "${OUT}/INDEX.md" ||
  fail "INDEX.md lacks the not-redactable row for late-nul.log: $(grep -F late-nul "${OUT}/INDEX.md" || true)"
ok "P13-R2-05: a file whose only NUL byte comes after about 289 KB of text lines is not text: never copied, listed as not redactable"
has "${OUT}/plans/plan-checksums.txt" "$(shasum -a 256 target/plans/course/course-abc-infra-20261117T000000Z.tfplan | cut -c1-64)  target/plans/course/course-abc-infra-20261117T000000Z.tfplan"
[[ -f "${OUT}/plans/target/plans/course/course-abc-infra-20261117T000000Z.plan.log" && -f "${OUT}/plans/target/plans/course/course-abc-infra-20261117T000000Z.plan-record.json" ]] ||
  fail "plan log or plan record not gathered"
ok "the plan file's sha256 is recorded (plans/plan-checksums.txt) without copying it; plan log and plan record are gathered"
has "${OUT}/package/image-ids.txt" "abc	scholarchain-services:abc	sha256:1111	linux/arm64"
[[ -f "${OUT}/package/target/package/abc/manifest.json" && ! -e "${OUT}/package/target/package/abc/jars" ]] || fail "package gathering"
[[ -f "${OUT}/deployments/target/deployments/course-1/deployment.json" ]] || fail "deployment record not gathered"
[[ -f "${OUT}/runs/target/experiments/fixture-echo/20261117T000000Z/run-record.json" && -f "${OUT}/runs/experiments/out-1/result.txt" ]] ||
  fail "experiment run record or its outputDir outside target/ not gathered"
[[ -f "${OUT}/test-reports/target/smoke/local-run-1/responses/healthz.body" ]] || fail "smoke evidence not gathered"
ok "package manifests and image IDs, deployment records, experiment run records and outputs, and smoke evidence are gathered"
for a in "script test logs: target/script-tests" "sbt test reports:" "pipeline runs:" "batch task runs:"; do
  grep -qF -- "- ${a}" "${OUT}/INDEX.md" || fail "INDEX.md does not list the absent item '${a}'"
done
ok "every absent item (script tests, sbt reports, pipeline and batch records) is listed under Absent"
jq -e --arg h "$HEAD_SHA" '.headSha == $h and .tree == "dirty" and .changedPaths >= 1 and (.tools | has("bash") and has("git") and has("jq"))' \
  "${OUT}/release/release.json" >/dev/null || fail "release.json: $(cat "${OUT}/release/release.json")"
has "${OUT}/release/git-status.txt" "?? experiments/"
ok "release metadata: HEAD, tree state with git status --porcelain, tool versions"

# ---------------------------------------------------------------- refusals
run_refused "non-empty --out" "is not empty; evidence directories are never overwritten" "${A[@]}" --out "$OUT"
run_refused "--out inside a gathered directory" "--out may not be inside target/check/" "${A[@]}" --out target/check/evidence-x
[[ ! -e target/check/evidence-x ]] || fail "the refused nested --out was left behind"
run_refused "missing --metrics file" "--metrics file not found" "${A[@]}" --out "${T}/e2" --metrics "${T}/none.json"
for args in "" "--out" "--out ${T}/e3 --upload s3://scholarchain-course-reports-abc123/evidence/x/" \
  "--out ${T}/e3 --upload s3://scholarchain-course-reports-abc123/other/ --profile p" \
  "--out ${T}/e3 --upload s3://scholarchain-course-reports-abc123/evidence/x --profile p" "--out ${T}/e3 --frobnicate"; do
  st=0
  # shellcheck disable=SC2086 # word lists on purpose
  "${A[@]}" $args >"${T}/usage.out" 2>&1 || st=$?
  [[ "$st" == 2 ]] || fail "usage '${args}': exit ${st}, expected 2: $(cat "${T}/usage.out")"
done
ok "usage errors exit 2: no --out, --upload without --profile, an upload prefix outside evidence/ or without a trailing /"
no_aws_calls "refusals"

# ---------------------------------------------------------------- --upload (fake aws)
URI="s3://scholarchain-course-reports-abc123/evidence/run-1/"
reset_fake_logs
rm -f "${FAKE_DIR}/uploaded" "${FAKE_DIR}/existing-count"
run_ok "upload" "$out" "${A[@]}" --out "${T}/e-up" --upload "$URI" --profile scholarchain-deployer
[[ "$(aws_calls | head -n 1)" == "--profile scholarchain-deployer s3api list-objects-v2 --bucket scholarchain-course-reports-abc123 --prefix evidence/run-1/ --max-keys 1 --query KeyCount --output text" ]] ||
  fail "first AWS call: $(aws_calls)"
[[ "$(aws_calls | sed -n 2p)" == "--profile scholarchain-deployer s3 cp --recursive ${T}/e-up/ ${URI} --only-show-errors" ]] || fail "upload call: $(aws_calls)"
[[ "$(aws_calls | grep -c .)" == 2 ]] || fail "expected exactly 2 AWS calls: $(aws_calls)"
if ! { grep -qxF "${URI}INDEX.md" "${FAKE_DIR}/uploaded" && grep -qxF "${URI}SHA256SUMS" "${FAKE_DIR}/uploaded"; }; then
  fail "uploaded: $(cat "${FAKE_DIR}/uploaded")"
fi
ok "--upload lists the prefix (read-only), then copies the finished archive once with the given profile"
echo 1 >"${FAKE_DIR}/existing-count"
reset_fake_logs
st=0
"${A[@]}" --out "${T}/e-up2" --upload "$URI" --profile scholarchain-deployer >"${T}/up2.out" 2>&1 || st=$?
[[ "$st" == 3 ]] || fail "upload to a non-empty prefix: exit ${st}, expected 3"
has "${T}/up2.out" "already holds objects"
if aws_calls | grep -q ' s3 cp '; then fail "copied onto a non-empty prefix"; fi
[[ -f "${T}/e-up2/INDEX.md" ]] || fail "the local archive is missing after a refused upload"
rm -f "${FAKE_DIR}/existing-count"
ok "a prefix that already holds objects is refused with exit 3 (never overwritten); the local archive stays"
st=0
FAKE_S3_UPLOAD_RC=1 "${A[@]}" --out "${T}/e-up3" --upload "$URI" --profile scholarchain-deployer >"${T}/up3.out" 2>&1 || st=$?
[[ "$st" == 3 ]] || fail "failed upload: exit ${st}, expected 3"
has "${T}/up3.out" "failed or timed out (not retried)"
[[ "$(aws_calls | grep -c ' s3 cp ')" == 1 ]] || fail "the upload was retried: $(aws_calls)"
ok "a failed upload exits 3 and is not retried"
st=0
FAKE_AWS_FAIL="s3api list-objects-v2" "${A[@]}" --out "${T}/e-up4" --upload "$URI" --profile scholarchain-deployer >"${T}/up4.out" 2>&1 || st=$?
[[ "$st" == 3 ]] || fail "listing denied: exit ${st}, expected 3"
hasnt "${T}/up4.out" "AccessDenied"
ok "a denied listing exits 3 without showing the CLI error"

echo "PASS: ${PASS} checks (scripts/archive-evidence.sh; offline, fake aws only)"
