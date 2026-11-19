#!/usr/bin/env bash
# stage1-iam-probe.sh - reproduce the Phase 14 loader permission gap in the emulator
# (BONUS-EMU-WO-01 item 5). THE HUMAN RUNS THIS (rail R7).
#
#   experiments/aws-emulator/bin/stage1-iam-probe.sh
#
# Real AWS (cited, not re-run): Phase 14 loader attempt 5 rejected every semantic summary with
# TEXT_STORE_FAILED "s3.PutObject: AccessDenied (HTTP 403)" (docs/agent-runs/phase-14/run-status.md:74);
# cause: the loader task role granted s3:PutObject only on graph/neptune-load/*, curated/embeddings/*
# and reports/load-{rejections,reports}/*, not on rag semantic-context/* (run-status.md:76). Fixed by
# P14-WO-01, commit 5e0242b; the PRE-fix policy is modules/runtime/main.tf at c6668b9 (s3_get.loader,
# s3_put.loader, s3_list.loader, lines 226-273 of that blob).
#
# Probe (standalone; it does not need Stage 1): four probe buckets standing in for graph, curated,
# reports and rag; a role carrying exactly the PRE-fix loader S3 statements (bucket ARNs replaced,
# List Sids renamed); assume it; then as the assumed role:
#   A  PutObject rag:semantic-context/researcher-profile-v1/<run>/<summary>.json  (AWS expected: 403 AccessDenied)
#   B  PutObject reports:reports/load-reports/<run>/probe.json                      (AWS expected: allowed)
#   C  GetObject of B's key                                                         (AWS expected: allowed)
#   D  PutObject rag:other/probe.json (no grant at all)                             (AWS expected: 403 AccessDenied)
# Deviation (recorded): the real role trusts ecs-tasks.amazonaws.com, which a person cannot assume;
# the probe role trusts arn:aws:iam::000000000000:root instead. The permission statements are the
# pre-fix ones. If the emulator cannot assume the role, that is recorded and A-D are not run.
# The emulator "doesn't evaluate ... IAM policies and resource-based policies the way AWS does"
# (what-is-service.html, Limitations), so a 200 on A is an emulator result, not evidence that the
# policy was right.
#
# Raw results: results/<UTC>/iam-probe/ (provenance.json preflight.json policy.json trust.json
# NN-<call>.{out,err} calls.tsv result.json counters.json SHA256SUMS). The temporary credentials
# from AssumeRole are used in memory only; assume-role.out is written redacted.
set -Cuo pipefail

BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
# shellcheck source=lib/common.sh
. "${BIN}/lib/common.sh"
[[ $# -eq 0 ]] || { [[ "$1" == "-h" || "$1" == "--help" ]] && { sed -n '2,8p' "${BASH_SOURCE[0]}"; exit 2; }; emu_usage_error "no arguments expected"; }
emu_require_tools aws jq curl

# shellcheck source=preflight.sh
. "${BIN}/preflight.sh" || exit 3

RES="$(emu_results_dir iam-probe)" || exit 2
emu_write_provenance "$RES" iam-probe
emu_preflight_record "$RES/preflight.json"

SFX="$(emu_rand_hex 4)"
RUN_ID="run-$(emu_rand_hex 16)"
P="scholarchain-emu-probe-${SFX}"
B_GRAPH="${P}-graph"
B_CURATED="${P}-curated"
B_REPORTS="${P}-reports"
B_RAG="${P}-rag"
ROLE="${P}-loader-prefix"
arn_b() { printf 'arn:aws:s3:::%s' "$1"; }

printf 'n\tcall\tidentity\texit\terror_code\texpected_on_aws\n' >"$RES/calls.tsv"
N=0
call() { # call <name> <identity> <expected> <aws args...>
  local name="$1" who="$2" exp="$3" rc code
  shift 3
  N=$((N + 1))
  local nn
  nn="$(printf '%02d' "$N")"
  emu_run "$RES/${nn}-${name}.out" "$RES/${nn}-${name}.err" aws --endpoint-url "$EMU_ENDPOINT" --region "$EMU_REGION" --output json "$@"
  rc=$?
  code="$(emu_error_code "$RES/${nn}-${name}.err")"
  printf '%s\t%s\t%s\t%s\t%s\t%s\n' "$nn" "$name" "$who" "$rc" "${code:--}" "$exp" >>"$RES/calls.tsv"
  emu_say "${nn} ${name} (${who}): exit ${rc}${code:+ ${code}}; on AWS: ${exp}"
  return "$rc"
}

# ---- setup as the emulator caller
for b in "$B_GRAPH" "$B_CURATED" "$B_REPORTS" "$B_RAG"; do
  call "create-bucket-${b##*-}" emulator-user "allowed" s3api create-bucket --bucket "$b" || true
done

# The PRE-fix loader S3 statements (c6668b9 modules/runtime/main.tf: s3_get.loader, s3_put.loader,
# s3_list.loader), rendered as the module's aws_iam_role_policy.task["loader"] renders them.
jq -n --arg g "$(arn_b "$B_GRAPH")" --arg c "$(arn_b "$B_CURATED")" --arg r "$(arn_b "$B_REPORTS")" --arg a "$(arn_b "$B_RAG")" '
  {Version: "2012-10-17", Statement: [
    {Sid: "GetObjects", Effect: "Allow", Action: "s3:GetObject", Resource: [
      ($g + "/graph/spark/*"), ($g + "/graph/neptune-load/*"), ($c + "/curated/hadoop/*"),
      ($c + "/curated/embeddings/*"), ($a + "/semantic-context/*"), ($r + "/reports/*")]},
    {Sid: "PutObjects", Effect: "Allow", Action: "s3:PutObject", Resource: [
      ($g + "/graph/neptune-load/*"), ($c + "/curated/embeddings/*"),
      ($r + "/reports/load-rejections/*"), ($r + "/reports/load-reports/*")]},
    {Sid: "ListGraph", Effect: "Allow", Action: "s3:ListBucket", Resource: $g,
     Condition: {StringLike: {"s3:prefix": ["graph/spark/*", "graph/neptune-load/*"]}}},
    {Sid: "ListCurated", Effect: "Allow", Action: "s3:ListBucket", Resource: $c,
     Condition: {StringLike: {"s3:prefix": ["curated/hadoop/*", "curated/embeddings/*"]}}},
    {Sid: "ListRag", Effect: "Allow", Action: "s3:ListBucket", Resource: $a,
     Condition: {StringLike: {"s3:prefix": ["semantic-context/*"]}}},
    {Sid: "ListReports", Effect: "Allow", Action: "s3:ListBucket", Resource: $r,
     Condition: {StringLike: {"s3:prefix": ["reports/*"]}}}]}' >"$RES/policy.json"
jq -n '{Version: "2012-10-17", Statement: [{Effect: "Allow",
  Principal: {AWS: "arn:aws:iam::000000000000:root"}, Action: "sts:AssumeRole"}]}' >"$RES/trust.json"

call create-role emulator-user "allowed" iam create-role --role-name "$ROLE" \
  --assume-role-policy-document "file://$RES/trust.json" || true
call put-role-policy emulator-user "allowed" iam put-role-policy --role-name "$ROLE" \
  --policy-name loader-s3-pre-fix --policy-document "file://$RES/policy.json" || true
ROLE_ARN="arn:aws:iam::000000000000:role/${ROLE}"

# ---- assume the role (credentials kept in memory; the written output is redacted)
ASSUMED="no"
creds=""
mkdir -p "$EMU_TARGET_ROOT"
ERR_TMP="${EMU_TARGET_ROOT}/assume-role.err.$$"   # gitignored scratch; redacted into results, then removed
rm -f "$ERR_TMP"
if creds="$(aws sts assume-role --endpoint-url "$EMU_ENDPOINT" --region "$EMU_REGION" --output json \
  --role-arn "$ROLE_ARN" --role-session-name emu-iam-probe 2>"$ERR_TMP")"; then
  ASSUMED="yes"
fi
emu_redact <"$ERR_TMP" >"$RES/assume-role.err"
rm -f "$ERR_TMP"
printf '%s\n' "$creds" | emu_redact >"$RES/assume-role.out"
printf '%s\tassume-role\temulator-user\t%s\t%s\tallowed (trust: account root)\n' "AR" \
  "$([[ "$ASSUMED" == yes ]] && echo 0 || echo 1)" "$(emu_error_code "$RES/assume-role.err")" >>"$RES/calls.tsv"

A_KEY="semantic-context/researcher-profile-v1/${RUN_ID}/emu-probe-summary.json"
B_KEY="reports/load-reports/${RUN_ID}/probe.json"
D_KEY="other/${RUN_ID}/probe.json"
printf '{"synthetic": true, "probe": "BONUS-EMU-WO-01 item 5"}\n' >"$RES/body.json"

rcA="-" rcB="-" rcC="-" rcD="-" whoami_arn=""
if [[ "$ASSUMED" == yes ]]; then
  AKID="$(printf '%s' "$creds" | jq -r '.Credentials.AccessKeyId // empty')"
  SKEY="$(printf '%s' "$creds" | jq -r '.Credentials.SecretAccessKey // empty')"
  STOK="$(printf '%s' "$creds" | jq -r '.Credentials.SessionToken // empty')"
  creds=""
  as_role() { AWS_ACCESS_KEY_ID="$AKID" AWS_SECRET_ACCESS_KEY="$SKEY" AWS_SESSION_TOKEN="$STOK" "$@"; }
  as_role call whoami assumed-role "assumed-role ARN" sts get-caller-identity || true
  whoami_arn="$(jq -r '.Arn // empty' "$RES/$(printf '%02d' "$N")-whoami.out" 2>/dev/null)"
  as_role call A-put-semantic-context assumed-role "403 AccessDenied (run-status.md:74)" \
    s3api put-object --bucket "$B_RAG" --key "$A_KEY" --body "$RES/body.json"
  rcA=$?
  as_role call B-put-load-reports assumed-role "allowed (PutObjects grant)" \
    s3api put-object --bucket "$B_REPORTS" --key "$B_KEY" --body "$RES/body.json"
  rcB=$?
  as_role call C-get-load-reports assumed-role "allowed (GetObjects grant)" \
    s3api get-object --bucket "$B_REPORTS" --key "$B_KEY" "$RES/C-object.json"
  rcC=$?
  as_role call D-put-ungranted-prefix assumed-role "403 AccessDenied (no grant)" \
    s3api put-object --bucket "$B_RAG" --key "$D_KEY" --body "$RES/body.json"
  rcD=$?
  AKID="" SKEY="" STOK=""
else
  emu_say "the emulator did not let the caller assume ${ROLE}: recorded in assume-role.err; calls A-D not run"
fi

codeA=""
for f in "$RES"/*-A-put-semantic-context.err; do
  [[ -f "$f" ]] && codeA="$(emu_error_code "$f")"
done
jq -n --arg assumed "$ASSUMED" --arg rcA "$rcA" --arg codeA "${codeA:-}" --arg rcB "$rcB" --arg rcC "$rcC" --arg rcD "$rcD" \
  --arg who "$(printf '%s' "$whoami_arn" | emu_redact)" --arg role "$ROLE_ARN" '
  {schema: "aws-emulator-iam-probe-v1",
   expectedOnAws: {A: "AccessDenied (HTTP 403)", source: "docs/agent-runs/phase-14/run-status.md:74 (loader attempt 5), :76 (cause); fix 5e0242b (P14-WO-01)"},
   emulator: {roleArn: $role, assumeRole: $assumed, callerAfterAssume: $who,
     A_putSemanticContext: {exit: $rcA, errorCode: $codeA,
       outcome: (if $assumed != "yes" then "NOT RUN (assume failed)" elif $rcA == "0" then "ALLOWED (emulator did not enforce the role policy)"
                 elif $codeA == "AccessDenied" then "DENIED AccessDenied (matches AWS)" else "ERROR " + $codeA end)},
     B_putLoadReports: {exit: $rcB}, C_getLoadReports: {exit: $rcC}, D_putUngrantedPrefix: {exit: $rcD}},
   deviation: "probe role trusts arn:aws:iam::000000000000:root, not ecs-tasks.amazonaws.com",
   note: "The emulator does not evaluate IAM policies the way AWS does (what-is-service.html, Limitations); its result is not a security test."}' \
  >"$RES/result.json"
emu_write_counters "$RES"
emu_write_checksums "$RES"
emu_say "IAM probe: $(jq -r '.emulator.A_putSemanticContext.outcome' "$RES/result.json"); AWS: AccessDenied 403 (cited). Results ${RES#"${EMU_REPO_ROOT}/"}"
exit 0
