#!/usr/bin/env bash
# Offline tests of scripts/deploy.sh (P12-R1-03; P12-WO-02b items 21, 29): the positive path the
# reviewer found impossible (P12-R1-01: a record committed AFTER the plan, so HEAD is one commit
# past the approved source); the item 29 deploy order (bootstrap plan of the ECR repositories
# first; the image pushed, or proved present, BEFORE the full plan's apply; a full plan without
# the repositories refused); dry run and --execute with image push, revision check and the smoke
# test, whose token comes from Secrets Manager (item 21); plus every refusal: inputs, dirty tree,
# record checks, source binding, plan checks, destructive and protected-role plans (P12-R1-10),
# scale-down (P12-R1-04), the full plan shown before apply (P12-R1-12) and init
# -lockfile=readonly (P12-R1-13). Fakes only: aws, terraform, docker, sbt, curl.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
use_fake_java # package.sh (deploy.sh --push-image builds through it, decision D4) records java -version
SRC="$(head_of)" # the commit the human planned and approves
write_outputs "$SRC"
# --execute runs Terraform under the human's own credentials (P12-R3-09): the fake caller is a
# human administrator role here; the refusals of the read-only and the deployment role are below.
HUMAN_ARN="arn:aws:sts::111122223333:assumed-role/HumanAdmin/someone"
echo "$HUMAN_ARN" >"${FAKE_DIR}/caller-arn"
STS_CALL="sts get-caller-identity --query Arn --output text"
bash "${TEST_LIB_DIR}/query-contract.sh" "${REAL_ROOT}/modules/services/src/main/scala/org/scholarchain/services/app/QueryCommand.scala" \
  >"${FAKE_DIR}/contract.json"
export FAKE_TOKEN="smoke-token-0123456789abcdef0123456789abcdef"
printf '%s\n' "$FAKE_TOKEN" >"${FAKE_DIR}/secret-string"

PLANS="${REPO}/target/plans/course"
CREATES='[{"address":"module.data_lake.aws_s3_bucket.this[\"raw\"]","type":"aws_s3_bucket","change":{"actions":["create"],"before":null,"after":{}}}]'
SERVICE='[{"address":"module.runtime.aws_ecs_service.services","type":"aws_ecs_service","change":{"actions":["create"],"before":null,"after":{"desired_count":1}}}]'
BOOT='[{"address":"module.runtime.aws_ecr_repository.this[\"services\"]","type":"aws_ecr_repository","change":{"actions":["create"],"before":null,"after":{}}},
  {"address":"module.runtime.aws_ecr_lifecycle_policy.this[\"services\"]","type":"aws_ecr_lifecycle_policy","change":{"actions":["create"],"before":null,"after":{}}}]'
make_plan "${PLANS}/bootstrap.tfplan" "$SRC" "$BOOT" no
make_plan "${PLANS}/infra.tfplan" "$SRC" "$CREATES"
make_plan "${PLANS}/service.tfplan" "$SRC" "$SERVICE"
make_plan "${PLANS}/no-repos.tfplan" "$SRC" "$SERVICE" no
sha() { shasum -a 256 "$1" | cut -c1-64; }
REPO_URL="111122223333.dkr.ecr.us-east-1.amazonaws.com/scholarchain-course/services"
BATCH_URL="111122223333.dkr.ecr.us-east-1.amazonaws.com/scholarchain-course/batch"

echo 0 >"${T}/record-count"
# record <git-sha> <plan file> [allow-destructive] [allow-scale-down] [estimated] [max] [approval]:
# writes and COMMITS a new deploy record (the human's step after the plan); prints its path. The
# counter is a file because callers run it in a command substitution (a subshell).
record() {
  local n rel
  n=$(($(cat "${T}/record-count") + 1))
  echo "$n" >"${T}/record-count"
  rel="docs/agent-runs/test/human-gate-deploy-${n}.md"
  write_record "$rel" "approval: ${7:-deploy}" "environment: course" "git-sha: $1" "plan-sha256: $(sha "$2")" \
    "allow-destructive: ${3:-no}" "allow-scale-down: ${4:-no}" "estimated-cost-usd: ${5:-2.50}" "max-cost-usd: ${6:-5}"
  commit_all "human: deploy record ${n}" >/dev/null
  printf '%s' "$rel"
}
line_of() { grep -n -F -- "$1" "${FAKE_DIR}/events.log" | head -n 1 | cut -d: -f1; }

# ---------------------------------------------------------------- positive: dry run (P12-R1-01)
REC="$(record "$SRC" "${PLANS}/infra.tfplan")"
[[ "$(head_of)" != "$SRC" ]] || fail "setup: HEAD should be past the approved source"
reset_fake_logs
out="${T}/dry.out"
run_ok "dry run" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/infra.tfplan" --approval-record "$REC"
has "$out" "approved source ${SRC}; HEAD $(head_of) differs from it only under docs/agent-runs/"
has "$out" "DRY RUN: nothing built, pushed or applied"
has "$out" "require <services repository>:${SRC} and <batch repository>:${SRC} to exist in ECR (read-only); refuse otherwise"
has "$out" "FAKE FULL PLAN TEXT"
no_aws_calls "dry run"
no_apply "dry run"
ok "dry run: record committed after the plan (HEAD = source + record commit) is accepted; full plan shown; no AWS call, no apply"
tf_calls | grep -q -- '-lockfile=readonly' || fail "init without -lockfile=readonly"
if tf_calls | grep -q '^WARN init without'; then fail "an init ran without -lockfile=readonly: $(tf_calls)"; fi
ok "terraform init uses -lockfile=readonly (P12-R1-13)"

# ---------------------------------------------------------------- item 29 deploy order: bootstrap
REC="$(record "$SRC" "${PLANS}/bootstrap.tfplan")"
reset_fake_logs
out="${T}/boot.out"
run_ok "bootstrap execute" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/bootstrap.tfplan" --approval-record "$REC" \
  --report-dir "${T}/boot" --execute
has "$out" "applied (bootstrap plan)"
hasnt "$out" "smoke test"
[[ ! -s "${FAKE_DIR}/docker.log" ]] || fail "bootstrap built or pushed an image"
if aws_calls | grep -q '^ecs \|^secretsmanager '; then fail "bootstrap touched ECS or the token: $(aws_calls)"; fi
[[ "$(jq -r .planKind "${T}/boot/deployment.json")" == bootstrap ]] || fail "deployment.json planKind"
ok "bootstrap plan (ECR repositories only): applied without an image, a revision check or a smoke test"
run_refused "--push-image with the bootstrap plan" "--push-image goes with the full plan" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/bootstrap.tfplan" --approval-record "$REC" --push-image
run_refused "full plan before the bootstrap apply" "apply the bootstrap plan first (plan.sh --bootstrap)" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/no-repos.tfplan" --approval-record "$(record "$SRC" "${PLANS}/no-repos.tfplan")"

# ---------------------------------------------------------------- item 29: image before apply
REC="$(record "$SRC" "${PLANS}/service.tfplan")"
reset_fake_logs
: >"${FAKE_DIR}/ecr-tags"
run_refused "full plan, image not in ECR, no --push-image" "is not in ECR; nothing was applied (pass --push-image)" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" --report-dir "${T}/r0" --execute
no_apply "image missing"
# P13B-B7: the batch image must exist too (the batch task definitions and the worker run it).
printf '%s\n' "scholarchain-course/services:${SRC}" >"${FAKE_DIR}/ecr-tags"
reset_fake_logs
run_refused "full plan, only the services image in ECR, no --push-image" \
  "batch image scholarchain-course/batch:${SRC} is not in ECR; nothing was applied (pass --push-image)" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" --report-dir "${T}/r0b" --execute
no_apply "batch image missing"
: >"${FAKE_DIR}/ecr-tags"
ok "a full plan is never applied before both of its images exist"

HEAD_NOW="$(head_of)"
TD="$(jq -r .services_task_definition_arn "${FAKE_DIR}/outputs.json")"
GRAPH_TD="$(jq -r .graph_task_definition_arn "${FAKE_DIR}/outputs.json")" # P10-LATE-01b
printf '%s\n' "$TD" >"${FAKE_DIR}/live-task-definition"
printf '%s\n' "$GRAPH_TD" >"${FAKE_DIR}/live-task-definition-graph"
printf '%s:%s\n' "$REPO_URL" "$SRC" >"${FAKE_DIR}/live-image"
reset_fake_logs
out="${T}/exec.out"
run_ok "execute" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" \
  --push-image --report-dir "${T}/report" --execute
has "$out" "deployed revision ${SRC}"
has "$out" "smoke test passed"
# P10-LATE-01b: the graph retrieval service is waited for and checked like the API service, after it.
has "$out" "service services: deployed revision ${SRC} (${TD})"
has "$out" "service graph: deployed revision ${SRC} (${GRAPH_TD})"
for call in "ecs wait services-stable --cluster scholarchain-course --services graph" \
  "ecs describe-services --cluster scholarchain-course --services graph --query services[0].taskDefinition --output text" \
  "ecs describe-task-definition --task-definition ${GRAPH_TD} " \
  "ecs list-tasks --cluster scholarchain-course --service-name graph --desired-status RUNNING" \
  "tasks[?taskDefinitionArn!='${GRAPH_TD}'].taskArn"; do
  aws_calls | grep -qF -- "$call" || fail "deploy.sh did not call: ${call}: $(aws_calls)"
done
api_wait="$(aws_calls | grep -nF -- 'ecs wait services-stable --cluster scholarchain-course --services services' | head -n 1 | cut -d: -f1)"
graph_wait="$(aws_calls | grep -nF -- 'ecs wait services-stable --cluster scholarchain-course --services graph' | head -n 1 | cut -d: -f1)"
if [[ -z "$api_wait" || -z "$graph_wait" ]] || ((api_wait >= graph_wait)); then
  fail "expected the API wait before the graph wait: $(aws_calls)"
fi
jq -e --arg g "$GRAPH_TD" '.graphTaskDefinition == $g' "${T}/report/deployment.json" >/dev/null ||
  fail "deployment.json lacks graphTaskDefinition: $(cat "${T}/report/deployment.json")"
grep -qF "https://d1234abcd.cloudfront.net/v1/graph/nodes/" "${FAKE_DIR}/curl.log" ||
  fail "the smoke test after the deploy did not call the graph route: $(cat "${FAKE_DIR}/curl.log")"
ok "P10-LATE-01b: deploy.sh waits for the graph service after the API, checks its live task definition, image tag and running tasks, records graphTaskDefinition, and the smoke test calls /v1/graph/nodes"
jq -e --arg s "$SRC" --arg h "$HEAD_NOW" --arg td "$TD" --arg d "sha256:$(printf '%s' "$SRC" | shasum -a 256 | cut -c1-64)" '
  .planKind == "full" and .gitSha == $s and .headSha == $h and .taskDefinition == $td and .imageDigest == $d
  and .batchImageDigest == $d
  and .region == "us-east-1" and (.planSha256 | test("^[0-9a-f]{64}$"))' "${T}/report/deployment.json" >/dev/null ||
  fail "deployment.json: $(cat "${T}/report/deployment.json")"
ok "execute: applies the approved plan, verifies revision ${SRC:0:12}, runs the smoke test, records source, HEAD, plan sha256, Region and the ECR digests of both images at the tag"
push_line="$(line_of "docker push ${REPO_URL}:${SRC}")"
batch_push_line="$(line_of "docker push ${BATCH_URL}:${SRC}")"
apply_line="$(line_of "terraform apply ${PLANS}/service.tfplan")"
if [[ -z "$push_line" || -z "$batch_push_line" || -z "$apply_line" ]] || ((push_line >= apply_line || batch_push_line >= apply_line)); then
  fail "the images were not pushed before the apply: $(cat "${FAKE_DIR}/events.log")"
fi
ok "deploy order: docker push of the services and batch images ${SRC:0:12} happens before terraform apply (item 29, P13B-B7)"
grep -q -- "^build --platform linux/arm64 --label org.opencontainers.image.revision=${SRC} --label org.scholarchain.dirty=false -t scholarchain-services:${SRC} " "${FAKE_DIR}/docker.log" ||
  fail "docker build: $(cat "${FAKE_DIR}/docker.log")"
grep -q -- "^build --platform linux/arm64 --label org.opencontainers.image.revision=${SRC} --label org.scholarchain.dirty=false -t scholarchain-batch:${SRC} " "${FAKE_DIR}/docker.log" ||
  fail "docker build of the batch image: $(cat "${FAKE_DIR}/docker.log")"
grep -qx -- "tag scholarchain-services:${SRC} ${REPO_URL}:${SRC}" "${FAKE_DIR}/docker.log" || fail "docker tag: $(cat "${FAKE_DIR}/docker.log")"
grep -qx -- "tag scholarchain-batch:${SRC} ${BATCH_URL}:${SRC}" "${FAKE_DIR}/docker.log" || fail "docker tag of the batch image: $(cat "${FAKE_DIR}/docker.log")"
grep -qxF -- "image inspect --format {{json .Config.Labels}} scholarchain-batch:${SRC}" "${FAKE_DIR}/docker.log" || fail "the batch image labels were not read"
[[ "$(grep -c '^login ' "${FAKE_DIR}/docker.log")" == 1 ]] || fail "expected one registry login: $(cat "${FAKE_DIR}/docker.log")"
ok "both images are built by package.sh, labelled and tagged with the approved source SHA (not HEAD), label-checked, then tagged for their ECR repositories (one login)"
# Decision D4: one build path. deploy.sh ran scripts/package.sh --source-sha (one sbt call with
# the three assemblies) and recorded its manifest.
grep -qx -- '-batch -no-colors print hadoop/assembly print sparkAnalytics/assembly print services/assembly' "${FAKE_DIR}/sbt.log" ||
  fail "sbt was not called through package.sh: $(cat "${FAKE_DIR}/sbt.log")"
[[ "$(grep -c . "${FAKE_DIR}/sbt.log")" == 1 ]] || fail "more than one sbt call: $(cat "${FAKE_DIR}/sbt.log")"
has "$out" "::step:: package (scripts/package.sh --source-sha ${SRC} --platform linux/arm64)"
PKG_M="${REPO}/target/package/${SRC}/manifest.json"
jq -e --arg s "$SRC" --arg h "$HEAD_NOW" '.commitSha == $s and .headSha == $h and .dirty == false and .tag == $s' "$PKG_M" >/dev/null ||
  fail "package manifest: $(cat "$PKG_M")"
jq -e --arg m "target/package/${SRC}/manifest.json" --arg id "$(jq -r .image.localImageId "$PKG_M")" --arg bid "$(jq -r .batchImage.localImageId "$PKG_M")" \
  '.packageManifest == $m and .localImageId == $id and .batchLocalImageId == $bid' "${T}/report/deployment.json" >/dev/null ||
  fail "deployment.json lacks the package: $(cat "${T}/report/deployment.json")"
ok "D4: deploy.sh --push-image builds through scripts/package.sh (commit ${SRC:0:12}, HEAD ${HEAD_NOW:0:12}) and records the manifest and local image ID"
show_line="$(tf_calls | grep -n "^show -no-color ${PLANS}/service.tfplan$" | head -n 1 | cut -d: -f1)"
tf_apply_line="$(tf_calls | grep -n "^apply -input=false -no-color ${PLANS}/service.tfplan$" | head -n 1 | cut -d: -f1)"
if [[ -z "$show_line" || -z "$tf_apply_line" ]] || ((show_line >= tf_apply_line)); then
  fail "full plan not shown before apply: $(tf_calls)"
fi
ok "the full plan (terraform show) is shown before the apply of the same file (P12-R1-12)"
aws_calls | grep -q '^secretsmanager get-secret-value --secret-id arn:aws:secretsmanager:' || fail "the smoke test did not read the token from Secrets Manager"
if grep -rF "$FAKE_TOKEN" "${FAKE_DIR}/curl.log" "${FAKE_DIR}/aws.log" "${FAKE_DIR}/terraform.log" "$out" "${T}/report" >/dev/null; then
  fail "the token appeared in a command line, the output or the report"
fi
ok "the smoke test reads the token from Secrets Manager; it never appears on a command line or in the output (item 21)"

reset_fake_logs
out="${T}/exec2.out"
run_ok "execute again" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" \
  --push-image --skip-smoke --report-dir "${T}/report2" --execute
has "$out" "both images already exist (immutable tags); not built or pushed again"
[[ ! -s "${FAKE_DIR}/docker.log" ]] || fail "an existing tag was pushed again"
ok "idempotent image step: existing immutable tags are not rebuilt or pushed"

# P13B-B7: only the services image is in ECR (for example a tag pushed before the batch image
# existed): --push-image pushes the batch image only; the services tag is not pushed again.
printf '%s\n' "scholarchain-course/services:${SRC}" >"${FAKE_DIR}/ecr-tags"
reset_fake_logs
out="${T}/exec-batch-only.out"
run_ok "execute, only the batch image missing" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" \
  --push-image --skip-smoke --report-dir "${T}/report-batch-only" --execute
has "$out" "image scholarchain-course/services:${SRC} already exists (immutable tag); not pushed again"
grep -qx -- "push ${BATCH_URL}:${SRC}" "${FAKE_DIR}/docker.log" || fail "the batch image was not pushed: $(cat "${FAKE_DIR}/docker.log")"
if grep -q "^push ${REPO_URL}:" "${FAKE_DIR}/docker.log"; then fail "the existing services tag was pushed again"; fi
grep -qx -- "scholarchain-course/batch:${SRC}" "${FAKE_DIR}/ecr-tags" || fail "ecr-tags: $(cat "${FAKE_DIR}/ecr-tags")"
ok "P13B-B7: with the services tag present, --push-image pushes only the missing batch image, then applies"
reset_fake_logs
run_ok "execute without --push-image, image present" "${T}/exec3.out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" \
  --approval-record "$REC" --skip-smoke --report-dir "${T}/report3" --execute
[[ ! -s "${FAKE_DIR}/docker.log" ]] || fail "built without --push-image"
ok "without --push-image an existing image is accepted (checked read-only before the apply)"

# ---------------------------------------------------------------- Phase 14 follow-up: a smoke question
Q="Who are the coauthors of Randal E. Bryant between 1996 and 2009?"
reset_fake_logs
rm -f "${FAKE_DIR}/last-query.json"
out="${T}/exec-smoke-q.out"
run_ok "execute with a smoke question" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" \
  --approval-record "$REC" --smoke-question "$Q" --smoke-year-from 1996 --smoke-year-to 2009 --smoke-no-topic \
  --report-dir "${T}/report-smoke-q" --execute
has "$out" "smoke test passed"
jq -e --arg q "$Q" '.question == $q and .constraints == {yearFrom: 1996, yearTo: 2009}' "${FAKE_DIR}/last-query.json" >/dev/null ||
  fail "the smoke query did not carry the question and years: $(cat "${FAKE_DIR}/last-query.json" 2>/dev/null)"
jq -e --arg q "$Q" '.smoke == {skipped: false, arguments: ["--question", $q, "--year-from", "1996", "--year-to", "2009", "--no-topic"]}' \
  "${T}/report-smoke-q/deployment.json" >/dev/null || fail "deployment.json smoke: $(jq .smoke "${T}/report-smoke-q/deployment.json")"
ok "Phase 14 follow-up: --smoke-question/--smoke-year-from/--smoke-year-to/--smoke-no-topic reach the smoke query and are recorded in deployment.json"
for bad in "--smoke-year-from 1996" "--smoke-year-from 2010 --smoke-year-to 2009" "--smoke-year-from 96 --smoke-year-to 2009" \
  "--smoke-topic bad;topic" "--smoke-topic x --smoke-no-topic" "--smoke-question" "--skip-smoke --smoke-no-topic"; do
  reset_fake_logs
  st=0
  # shellcheck disable=SC2086 # word lists on purpose
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" $bad \
    --report-dir "${T}/r-smoke-bad" --execute >"${T}/smoke-bad.out" 2>&1 || st=$?
  [[ "$st" != 0 ]] || fail "smoke options '${bad}' were accepted"
  no_apply "smoke options '${bad}'"
  [[ ! -s "${FAKE_DIR}/docker.log" ]] || fail "smoke options '${bad}': built before refusing"
  if grep -q '^ecr ' "${FAKE_DIR}/aws.log" 2>/dev/null; then fail "smoke options '${bad}': an ECR call before refusing"; fi
done
long_q="$(printf 'q%.0s' {1..501})"
run_refused "smoke question of 501 characters" "--smoke-question must be 1..500 characters" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" --smoke-question "$long_q"
# The rules are smoke-test.sh's own (a test ties them): question length, years, topic pattern.
if ! { grep -qF "((\${#QUESTION} >= 1 && \${#QUESTION} <= 500))" scripts/smoke-test.sh && grep -qF "topic_re='^[A-Za-z0-9 ._-]{1,100}\$'" scripts/smoke-test.sh &&
  grep -qF "smoke_topic_re='^[A-Za-z0-9 ._-]{1,100}\$'" scripts/deploy.sh && grep -qF '^(19|20)[0-9]{2}$' scripts/smoke-test.sh &&
  grep -qF '^(19|20)[0-9]{2}$' scripts/deploy.sh; }; then
  fail "deploy.sh's smoke option rules differ from smoke-test.sh's"
fi
ok "bad smoke options are refused before any build, ECR call or apply; the rules equal smoke-test.sh's"

# ---------------------------------------------------------------- P12-R2-01: credentials split
reset_fake_logs
rm -f "${FAKE_DIR}/terraform-env.log"
out="${T}/exec-profile.out"
run_ok "execute with --deployer-profile" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" \
  --approval-record "$REC" --deployer-profile scholarchain-deployer --report-dir "${T}/report4" --execute
has "$out" "smoke test passed"
[[ -s "${FAKE_DIR}/aws.log" ]] || fail "no AWS CLI call was made"
# The one call without the profile is the Terraform-identity check (P12-R3-09): it must see the
# caller's own credentials, which Terraform uses.
[[ "$(aws_calls | grep -c -v '^--profile scholarchain-deployer ')" == 1 && "$(aws_calls | head -n 1)" == "$STS_CALL" ]] ||
  fail "an AWS CLI call other than the identity check ran without the deployment-role profile: $(aws_calls | grep -v '^--profile scholarchain-deployer ')"
if aws_calls | grep -v '^--profile scholarchain-deployer ' | grep -vxF "$STS_CALL" | grep -q .; then
  fail "an AWS CLI call ran without the deployment-role profile: $(aws_calls | grep -v '^--profile scholarchain-deployer ')"
fi
DEPLOYER_OPS="ecr describe-images|ecs describe-services|ecs describe-task-definition|ecs describe-tasks|ecs list-tasks|ecs wait|secretsmanager get-secret-value"
if aws_calls | grep '^--profile scholarchain-deployer ' | sed 's/^--profile scholarchain-deployer //' | grep -Ev "^(${DEPLOYER_OPS}) " | grep -q .; then
  fail "an AWS CLI call outside the deployment role's actions: $(aws_calls)"
fi
ok "every AWS CLI call but the identity check (image lookup, revision read-back, smoke token) runs under --profile scholarchain-deployer and is a deployer action"
if grep -q 'scholarchain-deployer' "${FAKE_DIR}/terraform.log" "${FAKE_DIR}/terraform-env.log"; then
  fail "Terraform saw the deployment-role profile"
fi
grep -q '^apply ' "${FAKE_DIR}/terraform.log" || fail "no apply"
ok "terraform init, show, apply and output run under the caller's own credentials, never the deployment profile"
# P12-R3-07: --push-image with --deployer-profile; the ECR login (ecr get-login-password) and the
# image lookups run under the profile, the build and push under the local docker.
: >"${FAKE_DIR}/ecr-tags"
reset_fake_logs
# P13-R1-10: a logging shim in front of the real timeout records how each call is bounded.
REAL_TIMEOUT="$(command -v timeout)"
mkdir -p "${T}/tshim"
# shellcheck disable=SC2016 # $* expands in the shim, not here
printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >>"${FAKE_DIR}/timeout.log"\nexec %q "$@"\n' "$REAL_TIMEOUT" >"${T}/tshim/timeout"
chmod +x "${T}/tshim/timeout"
rm -f "${FAKE_DIR}/timeout.log"
out="${T}/exec-profile-push.out"
run_ok "execute with --deployer-profile and --push-image" "$out" env PATH="${T}/tshim:${PATH}" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" \
  --approval-record "$REC" --deployer-profile scholarchain-deployer --push-image --skip-smoke --report-dir "${T}/report5" --execute
for want in "--foreground -k 30 120 aws --profile scholarchain-deployer ecr get-login-password" \
  "-k 30 120 docker login --username AWS --password-stdin ${REPO_URL%%/*}" "-k 30 1800 docker push ${REPO_URL}:${SRC}" \
  "-k 30 1800 docker push ${BATCH_URL}:${SRC}" \
  "-k 30 3600 sbt -batch -no-colors print hadoop/assembly print sparkAnalytics/assembly print services/assembly" \
  "-k 30 60 docker info --format {{.ServerVersion}}"; do
  grep -qxF -- "$want" "${FAKE_DIR}/timeout.log" || fail "not bounded as '${want}': $(cat "${FAKE_DIR}/timeout.log")"
done
if grep -v '^--foreground -k 30 [0-9]* aws ' "${FAKE_DIR}/timeout.log" | grep -q -- '--foreground'; then
  fail "--foreground on a call that is not an AWS CLI call: $(cat "${FAKE_DIR}/timeout.log")"
fi
ok "P13-R1-10: every bounded call has -k 30; only the AWS CLI calls keep --foreground (MFA prompt); docker login and push, sbt and docker info are signalled as a process group"
aws_calls | grep -qx -- '--profile scholarchain-deployer ecr get-login-password' || fail "ECR login not under the profile: $(aws_calls)"
if aws_calls | grep -q '^ecr '; then fail "an ECR call ran without the profile: $(aws_calls)"; fi
grep -q "^push ${REPO_URL}:${SRC}$" "${FAKE_DIR}/docker.log" || fail "no docker push: $(cat "${FAKE_DIR}/docker.log")"
login_line="$(line_of "aws --profile scholarchain-deployer ecr get-login-password")"
push_line="$(line_of "docker push ${REPO_URL}:${SRC}")"
apply_line="$(line_of "terraform apply ${PLANS}/service.tfplan")"
if [[ -z "$login_line" || -z "$push_line" || -z "$apply_line" ]] || ((login_line >= push_line || push_line >= apply_line)); then
  fail "order of login, push and apply: $(cat "${FAKE_DIR}/events.log")"
fi
ok "--push-image with --deployer-profile: ecr get-login-password and every ECR lookup run under the profile; login, push, then apply"
run_refused "bad deployer profile name" "--deployer-profile must be 1..64" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" \
  --approval-record "$REC" --deployer-profile 'x;y'

# ---------------------------------------------------------------- D4: --package-manifest and dirty builds
REC_PKG="$(record "$SRC" "${PLANS}/service.tfplan")"
reset_fake_logs
run_ok "package.sh for the approved source" "${T}/pkg.out" bash scripts/package.sh --source-sha "$SRC"
PKG_M="${REPO}/target/package/${SRC}/manifest.json"
PKG_ID="$(jq -r .image.localImageId "$PKG_M")"
DP=(bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC_PKG" --push-image --skip-smoke)
reset_fake_logs
run_ok "dry run with --package-manifest" "${T}/dry-pkg.out" "${DP[@]}" --package-manifest "$PKG_M"
has "${T}/dry-pkg.out" "push scholarchain-services:${SRC} and scholarchain-batch:${SRC} (package target/package/${SRC}/manifest.json) as <services repository>:${SRC} and <batch repository>:${SRC}"
no_aws_calls "dry run with --package-manifest"
: >"${FAKE_DIR}/ecr-tags"
reset_fake_logs
out="${T}/exec-pkg.out"
run_ok "execute with --package-manifest" "$out" "${DP[@]}" --package-manifest "$PKG_M" --report-dir "${T}/report-pkg" --execute
[[ ! -s "${FAKE_DIR}/sbt.log" ]] || fail "--package-manifest rebuilt the jars: $(cat "${FAKE_DIR}/sbt.log")"
if grep -q '^build ' "${FAKE_DIR}/docker.log"; then fail "--package-manifest rebuilt the image"; fi
grep -qx -- "push ${REPO_URL}:${SRC}" "${FAKE_DIR}/docker.log" || fail "no push: $(cat "${FAKE_DIR}/docker.log")"
grep -qx -- "push ${BATCH_URL}:${SRC}" "${FAKE_DIR}/docker.log" || fail "no batch push: $(cat "${FAKE_DIR}/docker.log")"
jq -e --arg id "$PKG_ID" --arg bid "$(jq -r .batchImage.localImageId "$PKG_M")" '.localImageId == $id and .batchLocalImageId == $bid' \
  "${T}/report-pkg/deployment.json" >/dev/null || fail "deployment.json localImageId"
has "$out" "image labels: org.scholarchain.dirty=false, org.opencontainers.image.revision=${SRC}"
grep -qxF -- "image inspect --format {{json .Config.Labels}} scholarchain-services:${SRC}" "${FAKE_DIR}/docker.log" ||
  fail "the image labels were not read: $(cat "${FAKE_DIR}/docker.log")"
ok "D4: --package-manifest reuses a package.sh build (no sbt, no docker build), checks the image's labels (P13-R1-11) and pushes its image"
run_refused "--package-manifest without --push-image" "--package-manifest goes with --push-image and a full plan" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC_PKG" --package-manifest "$PKG_M"

# A dirty build: package.sh --allow-dirty from a dirty tree, then a clean tree for deploy.sh.
echo "# local edit" >>infra/terraform/envs/course/course.tfvars
run_ok "package.sh --allow-dirty" "${T}/pkg-dirty.out" bash scripts/package.sh --allow-dirty
DIRTY_M="${REPO}/target/package/$(head_of)-dirty/manifest.json"
[[ -f "$DIRTY_M" ]] || fail "no -dirty package manifest"
git_repo checkout -q -- infra/terraform/envs/course/course.tfvars
: >"${FAKE_DIR}/ecr-tags"
reset_fake_logs
run_refused "a -dirty package" "is a -dirty build (package.sh --allow-dirty); deploy.sh never deploys a dirty build" \
  "${DP[@]}" --package-manifest "$DIRTY_M" --report-dir "${T}/r-dirty" --execute
# Variants of the clean package, each copied with its jars under target/package/.
variant() { # variant <name> <jq filter>: prints the variant manifest path
  local d="${REPO}/target/package/${SRC}-${1}"
  rm -rf "$d"
  cp -R "${REPO}/target/package/${SRC}" "$d"
  jq "$2" "${REPO}/target/package/${SRC}/manifest.json" >"${d}/manifest.json"
  printf '%s' "${d}/manifest.json"
}
run_refused "a manifest that says dirty: true" "the package manifest says dirty: true" "${DP[@]}" --package-manifest "$(variant d '.dirty = true')"
run_refused "a package of another commit" "is not of the approved source ${SRC}" \
  "${DP[@]}" --package-manifest "$(variant o '.commitSha = "0123456789abcdef0123456789abcdef01234567" | .tag = .commitSha | .image.tag = .commitSha')"
run_refused "a package for another platform" "is not the plan's linux/arm64" "${DP[@]}" --package-manifest "$(variant p '.image.platform = "linux/amd64"')"
# P13B-B7: the batch image in the manifest.
run_refused "a version 1 manifest (no batch image)" "the package manifest is version '1', not 2" \
  "${DP[@]}" --package-manifest "$(variant v1 '.manifestVersion = 1 | del(.batchImage)')"
run_refused "a manifest without the batch image" "the package manifest lacks the services image or the batch image" "${DP[@]}" --package-manifest "$(variant nb 'del(.batchImage)')"
run_refused "a batch image for another platform" "the package batch image platform 'linux/amd64' is not the plan's linux/arm64" \
  "${DP[@]}" --package-manifest "$(variant bp '.batchImage.platform = "linux/amd64"')"
run_refused "a -dirty batch image tag" "is a -dirty build (package.sh --allow-dirty)" \
  "${DP[@]}" --package-manifest "$(variant bd ".batchImage.tag = \"${SRC}-dirty\"")"
run_refused "a batch image of another commit" "is not of the approved source ${SRC}" \
  "${DP[@]}" --package-manifest "$(variant bo '.batchImage.tag = "0123456789abcdef0123456789abcdef01234567"')"
run_refused "the services image named as the batch image" "unexpected package batch image reference 'scholarchain-services:${SRC}'" \
  "${DP[@]}" --package-manifest "$(variant bs '.batchImage.reference = .image.reference')"
run_refused "one image ID for both images" "the package's services and batch images have the same image ID" \
  "${DP[@]}" --package-manifest "$(variant bi '.batchImage.localImageId = .image.localImageId')"
TAMPERED="$(variant j '.')"
echo "tampered" >>"$(dirname "$TAMPERED")/$(jq -r '.jars[2].path' "$TAMPERED")"
run_refused "a packaged jar that differs from the manifest" "differs from the manifest's sha256" "${DP[@]}" --package-manifest "$TAMPERED"
cp "$PKG_M" "${T}/manifest.json"
run_refused "a manifest outside target/package/" "must be under target/package/" "${DP[@]}" --package-manifest "${T}/manifest.json"
# The local image changed after packaging (another build under the same tag): refused at execute.
printf 'scholarchain-services:%s\tsha256:%s\n' "$SRC" "$(printf other | shasum -a 256 | cut -c1-64)" >>"${FAKE_DIR}/docker-images"
reset_fake_logs
run_refused "local image differs from the manifest" "not the manifest's ${PKG_ID}" "${DP[@]}" --package-manifest "$PKG_M" --report-dir "${T}/r-img" --execute
if grep -q '^push ' "${FAKE_DIR}/docker.log" 2>/dev/null; then fail "pushed a refused package"; fi
no_apply "refused packages"
printf 'scholarchain-services:%s\t%s\n' "$SRC" "$PKG_ID" >>"${FAKE_DIR}/docker-images"
# P13B-B7: the same checks for the batch image, all before anything is pushed.
BATCH_PKG_ID="$(jq -r .batchImage.localImageId "$PKG_M")"
printf 'scholarchain-batch:%s\tsha256:%s\n' "$SRC" "$(printf other-batch | shasum -a 256 | cut -c1-64)" >>"${FAKE_DIR}/docker-images"
reset_fake_logs
run_refused "local batch image differs from the manifest" "the local image scholarchain-batch:${SRC} is sha256:" "${DP[@]}" --package-manifest "$PKG_M" --report-dir "${T}/r-bimg" --execute
has "${T}/refused.out" "not the manifest's ${BATCH_PKG_ID}"
if grep -q '^push ' "${FAKE_DIR}/docker.log" 2>/dev/null; then fail "pushed although the batch image was refused"; fi
printf 'scholarchain-batch:%s\t%s\n' "$SRC" "$BATCH_PKG_ID" >>"${FAKE_DIR}/docker-images"
BATCH_LABELS="$(awk -F '\t' -v i="$BATCH_PKG_ID" '$1 == i { print $2; exit }' "${FAKE_DIR}/docker-labels")"
printf '%s\t%s\n' "$BATCH_PKG_ID" "{\"org.scholarchain.dirty\":\"true\",\"org.opencontainers.image.revision\":\"${SRC}\"}" >>"${FAKE_DIR}/docker-labels"
reset_fake_logs
run_refused "batch image labelled dirty" "the local image scholarchain-batch:${SRC} has the label org.scholarchain.dirty='true', not false" \
  "${DP[@]}" --package-manifest "$PKG_M" --report-dir "${T}/r-blab" --execute
if grep -q '^push ' "${FAKE_DIR}/docker.log" 2>/dev/null; then fail "pushed the services image although the batch image labels were refused"; fi
printf '%s\t%s\n' "$BATCH_PKG_ID" "$BATCH_LABELS" >>"${FAKE_DIR}/docker-labels"
no_apply "refused packages"
ok "D4: deploy.sh refuses a -dirty build, dirty: true, another commit or platform, a tampered jar, a manifest outside target/package/, a manifest without the batch image (or of version 1), and a changed or dirty-labelled local services or batch image; nothing is pushed or applied"

# P13-R1-11: the image's own labels tie it to the source. (a) The -dirty build's image (labels
# dirty=true, revision = the HEAD it was built at), retagged scholarchain-services:<git-sha>, with a
# hand-edited copy of the clean manifest that names its image ID: every manifest check passes, the
# labels refuse it. (b) Labels of a clean build of another commit. (c) No labels at all.
DIRTY_ID="$(jq -r .image.localImageId "$DIRTY_M")"
ORIG_LABELS="$(awk -F '\t' -v i="$PKG_ID" '$1 == i { print $2; exit }' "${FAKE_DIR}/docker-labels")"
[[ "$(jq -r '.["org.scholarchain.dirty"]' <<<"$ORIG_LABELS")" == false ]] || fail "package.sh did not label the clean image: ${ORIG_LABELS}"
printf 'scholarchain-services:%s\t%s\n' "$SRC" "$DIRTY_ID" >>"${FAKE_DIR}/docker-images"
reset_fake_logs
run_refused "a retagged -dirty image under a hand-edited manifest" "has the label org.scholarchain.dirty='true', not false" \
  "${DP[@]}" --package-manifest "$(variant r ".image.localImageId = \"${DIRTY_ID}\"")" --report-dir "${T}/r-lab1" --execute
printf 'scholarchain-services:%s\t%s\n' "$SRC" "$PKG_ID" >>"${FAKE_DIR}/docker-images"
printf '%s\t%s\n' "$PKG_ID" '{"org.scholarchain.dirty":"false","org.opencontainers.image.revision":"0123456789abcdef0123456789abcdef01234567"}' >>"${FAKE_DIR}/docker-labels"
run_refused "an image labelled with another commit" "has the label org.opencontainers.image.revision='0123456789abcdef0123456789abcdef01234567', not the approved source ${SRC}" \
  "${DP[@]}" --package-manifest "$PKG_M" --report-dir "${T}/r-lab2" --execute
printf '%s\tnull\n' "$PKG_ID" >>"${FAKE_DIR}/docker-labels"
run_refused "an image without labels" "has the label org.scholarchain.dirty='', not false" \
  "${DP[@]}" --package-manifest "$PKG_M" --report-dir "${T}/r-lab3" --execute
if grep -q '^push ' "${FAKE_DIR}/docker.log" 2>/dev/null; then fail "pushed an image whose labels were refused"; fi
no_apply "label refusals"
printf '%s\t%s\n' "$PKG_ID" "$ORIG_LABELS" >>"${FAKE_DIR}/docker-labels"
printf '%s\n' "$SRC" >"${FAKE_DIR}/ecr-tags"
ok "P13-R1-11: deploy.sh refuses an image whose labels say dirty, another revision, or nothing, even when the manifest and image ID match; nothing is pushed or applied"

# ---------------------------------------------------------------- P12-R6-03: selected workspace
echo "empty" >"${FAKE_DIR}/workspace"
reset_fake_logs
run_refused "deploy in a non-default workspace" "the selected Terraform workspace is 'empty', not 'default'" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC_PKG" --skip-smoke --report-dir "${T}/r-ws" --execute
if tf_calls | grep -Eq '^(show|apply|output) '; then fail "deploy went on in a non-default workspace: $(tf_calls)"; fi
no_aws_calls "non-default workspace"
rm "${FAKE_DIR}/workspace"
ok "P12-R6-03: deploy.sh refuses a non-default workspace after init, before showing, pushing or applying the plan"

# ---------------------------------------------------------------- P12-R2-03: a review-only plan is refused
make_plan "${PLANS}/review.tfplan" "$SRC" "$SERVICE"
jq '.variables.plan_review_only = {value: true}' "${PLANS}/review.tfplan" >"${T}/review.json" && mv "${T}/review.json" "${PLANS}/review.tfplan"
reset_fake_logs
run_refused "a plan.sh --review-only plan" "made with plan.sh --review-only (from a dirty tree); it can be read, never applied" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/review.tfplan" --approval-record "$(record "$SRC" "${PLANS}/review.tfplan")" \
  --push-image --report-dir "${T}/r-review" --execute
no_apply "review-only plan"
[[ ! -s "${FAKE_DIR}/docker.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "a review-only plan reached a push or an AWS call"
ok "a review-only plan is refused before any push, AWS call or apply, even with a matching signed record"

# ---------------------------------------------------------------- refusals
REC_OK="$(record "$SRC" "${PLANS}/infra.tfplan")"
D=(bash scripts/deploy.sh --env course --plan-file "${PLANS}/infra.tfplan" --skip-smoke)
reset_fake_logs
run_refused "no --env" "--env is required" bash scripts/deploy.sh --plan-file "${PLANS}/infra.tfplan" --approval-record "$REC_OK" --skip-smoke
run_refused "unknown environment" "unknown environment 'prod'" bash scripts/deploy.sh --env prod --plan-file "${PLANS}/infra.tfplan" --approval-record "$REC_OK" --skip-smoke
run_refused "missing plan file" "--plan-file is required and must exist" bash scripts/deploy.sh --env course --plan-file "${PLANS}/none.tfplan" --approval-record "$REC_OK" --skip-smoke
run_refused "the removed --token-file option" "unknown argument: --token-file" "${D[@]}" --approval-record "$REC_OK" --token-file /tmp/x
run_refused "unknown argument" "unknown argument: --force" "${D[@]}" --approval-record "$REC_OK" --force
# P12-R4-05: Terraform environment inputs.
run_refused "TF_VAR_ set" "Terraform environment inputs are set" env TF_VAR_api_min_tasks=0 "${D[@]}" --approval-record "$REC_OK"
has "${T}/refused.out" "  TF_VAR_api_min_tasks"
run_refused "TF_CLI_ARGS_apply set" "Terraform environment inputs are set" env TF_CLI_ARGS_apply=-parallelism=1 "${D[@]}" --approval-record "$REC_OK"
touch scripts/stray-file
run_refused "dirty tree" "source tree is dirty" "${D[@]}" --approval-record "$REC_OK"
rm scripts/stray-file
# P12-R3-01: an ignored override or auto.tfvars would join the apply's configuration.
mkdir -p infra/terraform/modules/runtime
echo '# local' >infra/terraform/modules/runtime/debug_override.tf
reset_fake_logs
run_refused "ignored *_override.tf" "gitignored Terraform files that Terraform loads automatically exist" "${D[@]}" --approval-record "$REC_OK"
has "${T}/refused.out" "  infra/terraform/modules/runtime/debug_override.tf"
rm infra/terraform/modules/runtime/debug_override.tf
echo '# local' >infra/terraform/envs/course/x.auto.tfvars
run_refused "ignored *.auto.tfvars" "gitignored Terraform files that Terraform loads automatically exist" "${D[@]}" --approval-record "$REC_OK"
rm infra/terraform/envs/course/x.auto.tfvars
[[ ! -s "${FAKE_DIR}/terraform.log" && ! -s "${FAKE_DIR}/aws.log" ]] || fail "the ignored-file refusal called terraform or aws"
ok "deploy.sh refuses an ignored override or auto.tfvars before any Terraform or AWS call"
printf 'budget_alert_emails = ["%s@%s"]\n' "ops" "example.org" >infra/terraform/envs/course/budget.local.tfvars
run_ok "a *.local.tfvars file is not refused" "${T}/local-ok.out" "${D[@]}" --approval-record "$REC_OK"
rm infra/terraform/envs/course/budget.local.tfvars
ok "a gitignored *.local.tfvars (not auto-loaded) does not block deploy.sh"
write_record docs/agent-runs/test/human-gate-deploy-untracked.md "approval: deploy"
run_refused "untracked record" "source tree is dirty" "${D[@]}" --approval-record docs/agent-runs/test/human-gate-deploy-untracked.md
rm docs/agent-runs/test/human-gate-deploy-untracked.md
run_refused "record for another plan file" "record plan-sha256 differs from the plan file" \
  "${D[@]/infra.tfplan/service.tfplan}" --approval-record "$REC_OK"
run_refused "wrong approval kind" "record lacks 'approval: deploy'" "${D[@]}" \
  --approval-record "$(record "$SRC" "${PLANS}/infra.tfplan" no no 1 2 rollback)"
run_refused "estimate above the ceiling" "estimated-cost-usd 6 exceeds max-cost-usd 5" "${D[@]}" \
  --approval-record "$(record "$SRC" "${PLANS}/infra.tfplan" no no 6 5)"
run_refused "bad allow-destructive value" "allow-destructive must be yes or no" "${D[@]}" \
  --approval-record "$(record "$SRC" "${PLANS}/infra.tfplan" maybe)"
write_record docs/agent-runs/test/human-gate-deploy-old-format.md "approval: deploy" "environment: course" "git-sha: ${SRC}" \
  "plan-sha256: $(sha "${PLANS}/infra.tfplan")" "allow-destructive: no" "estimated-cost-usd: 1" "max-cost-usd: 2"
commit_all "old-format record" >/dev/null
run_refused "record without allow-scale-down" "exactly one 'allow-scale-down:' line (found 0)" "${D[@]}" \
  --approval-record docs/agent-runs/test/human-gate-deploy-old-format.md
make_plan "${PLANS}/empty.tfplan" "$SRC" '[]'
run_refused "a plan that changes nothing" "the plan changes nothing" bash scripts/deploy.sh --env course --plan-file "${PLANS}/empty.tfplan" \
  --approval-record "$(record "$SRC" "${PLANS}/empty.tfplan")"

OTHER="0123456789abcdef0123456789abcdef01234567"
make_plan "${PLANS}/other-tag.tfplan" "$OTHER" "$CREATES"
run_refused "plan image_tag is not the approved source" "plan image_tag ${OTHER} is not the approved source ${SRC}" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/other-tag.tfplan" --skip-smoke \
  --approval-record "$(record "$SRC" "${PLANS}/other-tag.tfplan")"
run_refused "record git-sha unknown" "is not a commit in this repository" bash scripts/deploy.sh --env course --skip-smoke \
  --plan-file "${PLANS}/other-tag.tfplan" --approval-record "$(record "$OTHER" "${PLANS}/other-tag.tfplan")"

DEL='[{"address":"module.network.aws_security_group.this[\"alb\"]","type":"aws_security_group","change":{"actions":["delete","create"],"before":{},"after":{}}}]'
make_plan "${PLANS}/destructive.tfplan" "$SRC" "$DEL"
run_refused "destructive plan with allow-destructive: no" "deletes or replaces 1 resource(s) and the record says allow-destructive: no" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/destructive.tfplan" --skip-smoke \
  --approval-record "$(record "$SRC" "${PLANS}/destructive.tfplan" no)"
out="${T}/destructive-yes.out"
run_ok "destructive plan with allow-destructive: yes" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/destructive.tfplan" \
  --skip-smoke --approval-record "$(record "$SRC" "${PLANS}/destructive.tfplan" yes)"
ok "destructive plan passes the dry run only with allow-destructive: yes"

# P12-R5-06: a routine redeploy (a new image tag: the 6 task-definition replacements, with the
# graph task definition since P10-LATE-01b, the
# services and the state machine updated; the plan this configuration really makes, from the
# rollback fixture) needs no allow-destructive: yes. Any other delete or replace still does.
REDEPLOY="$(cat "${TEST_LIB_DIR}/fixtures/rollback-image-tag-plan.json")"
make_plan "${PLANS}/redeploy.tfplan" "$SRC" "$REDEPLOY"
out="${T}/redeploy.out"
run_ok "routine redeploy with allow-destructive: no" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/redeploy.tfplan" \
  --skip-smoke --approval-record "$(record "$SRC" "${PLANS}/redeploy.tfplan" no)"
has "$out" "task-definition replacements: 6"
has "$out" "destructive entries: 0"
ok "P12-R5-06: a new image tag (6 task-definition replacements) passes without allow-destructive: yes"
for extra in '{"address":"module.data_lake.aws_s3_bucket.this[\"raw\"]","type":"aws_s3_bucket","change":{"actions":["delete","create"],"before":{},"after":{}}}' \
  '{"address":"module.dynamodb.aws_dynamodb_table.this[\"RunLedger\"]","type":"aws_dynamodb_table","change":{"actions":["delete"],"before":{},"after":null}}' \
  '{"address":"module.runtime.aws_ecs_task_definition.services","type":"aws_ecs_task_definition","change":{"actions":["delete"],"before":{},"after":null}}'; do
  make_plan "${PLANS}/redeploy-plus.tfplan" "$SRC" "$(jq --argjson e "$extra" '. + [$e]' <<<"$REDEPLOY")"
  run_refused "redeploy plus $(jq -r '.change.actions | join(",")' <<<"$extra") of $(jq -r .type <<<"$extra")" \
    "deletes or replaces 1 resource(s) and the record says allow-destructive: no" \
    bash scripts/deploy.sh --env course --plan-file "${PLANS}/redeploy-plus.tfplan" --skip-smoke \
    --approval-record "$(record "$SRC" "${PLANS}/redeploy-plus.tfplan" no)"
done
ok "P12-R5-06: a stateful replace or delete, or a task definition deleted without a replacement, still needs allow-destructive: yes"

RO='[{"address":"module.foundation.aws_iam_role.readonly","type":"aws_iam_role","change":{"actions":["delete"],"before":{"name":"ScholarChainReadOnly"},"after":null}}]'
make_plan "${PLANS}/readonly.tfplan" "$SRC" "$RO"
run_refused "plan deleting ScholarChainReadOnly, even with allow-destructive: yes" "no approval record can allow that" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/readonly.tfplan" --skip-smoke \
  --approval-record "$(record "$SRC" "${PLANS}/readonly.tfplan" yes yes)"
# P15-WO-06a (review finding 8): deleting the role's inline policy is refused with a message that
# names it.
RO_INLINE='[{"address":"module.foundation.aws_iam_role_policy.readonly_s3vectors","type":"aws_iam_role_policy","change":{"actions":["delete"],"before":{"role":"ScholarChainReadOnly","name":"ScholarChainPlanReadS3Vectors"},"after":null}}]'
make_plan "${PLANS}/readonly-inline.tfplan" "$SRC" "$RO_INLINE"
run_refused "plan deleting the read-only role's inline policy" \
  "the plan deletes or replaces the hand-made ScholarChainReadOnly role, its policy attachment or its inline policy (1 entries); no approval record can allow that" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/readonly-inline.tfplan" --skip-smoke \
  --approval-record "$(record "$SRC" "${PLANS}/readonly-inline.tfplan" yes yes)"

# Item 29 keeps the scale-down refusal (P12-R1-04): lowering api_min/api_max on a running service.
DOWN='[{"address":"module.runtime.aws_appautoscaling_target.services","type":"aws_appautoscaling_target",
  "change":{"actions":["update"],"before":{"min_capacity":1,"max_capacity":3},"after":{"min_capacity":1,"max_capacity":2}}}]'
make_plan "${PLANS}/scale-down.tfplan" "$SRC" "$DOWN"
run_refused "plan that lowers api_max_tasks on the running service" "lowers a running service's capacity" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/scale-down.tfplan" --skip-smoke \
  --approval-record "$(record "$SRC" "${PLANS}/scale-down.tfplan" no no)"
out="${T}/scale-yes.out"
run_ok "scale-down with allow-scale-down: yes" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/scale-down.tfplan" \
  --skip-smoke --approval-record "$(record "$SRC" "${PLANS}/scale-down.tfplan" no yes)"
has "$out" "module.runtime.aws_appautoscaling_target.services"
ok "a scale-down passes only with allow-scale-down: yes, and is listed"

# A later commit outside docs/agent-runs/ makes every record of SRC stale.
REC_STALE="$(record "$SRC" "${PLANS}/infra.tfplan")"
git_repo checkout -q -b later
echo "# later change" >>infra/terraform/envs/course/course.tfvars
commit_all "infra change after the plan" >/dev/null
run_refused "HEAD changed Terraform after the approved plan" "differs from the approved source ${SRC} outside docs/agent-runs/" \
  "${D[@]}" --approval-record "$REC_STALE"
git_repo checkout -q main
git_repo branch -q -D later
no_apply "refusals"
ok "no refusal reached terraform apply"

# ---------------------------------------------------------------- P12-R3-09: Terraform identity
REC="$(record "$SRC" "${PLANS}/service.tfplan")"
: >"${FAKE_DIR}/ecr-tags"
for role in ScholarChainReadOnly scholarchain-course-deployer; do
  echo "arn:aws:sts::111122223333:assumed-role/${role}/someone" >"${FAKE_DIR}/caller-arn"
  reset_fake_logs
  run_refused "execute with Terraform as ${role}" "Terraform would run as the ${role} role, which cannot apply" \
    bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" \
    --push-image --deployer-profile scholarchain-deployer --skip-smoke --report-dir "${T}/r-id-${role}" --execute
  [[ "$(aws_calls)" == "$STS_CALL" ]] || fail "AWS calls besides the identity check: $(aws_calls)"
  [[ ! -s "${FAKE_DIR}/docker.log" && ! -s "${FAKE_DIR}/sbt.log" ]] || fail "built or pushed before the identity refusal"
  no_apply "identity ${role}"
done
ok "--execute refuses Terraform as ScholarChainReadOnly or the deployment role before any build, push, ECR call or apply"
reset_fake_logs
run_ok "dry run as the read-only role" "${T}/dry-ro.out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC"
no_aws_calls "dry run as the read-only role"
ok "a dry run (no AWS call) is not refused for the read-only role"
echo "$HUMAN_ARN" >"${FAKE_DIR}/caller-arn"
printf '%s\n' "$SRC" >"${FAKE_DIR}/ecr-tags"

# ---------------------------------------------------------------- execute failures
export FAKE_TF_APPLY_RC=1
run_refused "apply fails" "terraform apply failed (exit 1)" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" \
  --approval-record "$REC" --skip-smoke --report-dir "${T}/r3" --execute
unset FAKE_TF_APPLY_RC
printf '%s:%s\n' "$REPO_URL" "$OTHER" >"${FAKE_DIR}/live-image"
run_refused "service runs another image" "is not tagged ${SRC}" bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" \
  --approval-record "$REC" --skip-smoke --report-dir "${T}/r4" --execute
printf '%s:%s\n' "$REPO_URL" "$SRC" >"${FAKE_DIR}/live-image"

# P10-LATE-01b: the graph service is refused the same way as the API service.
printf '%s\n' "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-graph:3" >"${FAKE_DIR}/live-task-definition-graph"
run_refused "graph service runs an older task definition" \
  "service graph runs arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-graph:3, expected ${GRAPH_TD}" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" --skip-smoke --report-dir "${T}/r5" --execute
printf '%s\n' "$GRAPH_TD" >"${FAKE_DIR}/live-task-definition-graph"
export FAKE_ECS_WAIT_FAIL_SERVICE=graph
run_refused "graph service does not become stable" "service graph did not become stable" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" --skip-smoke --report-dir "${T}/r6" --execute
unset FAKE_ECS_WAIT_FAIL_SERVICE
jq 'del(.graph_service_name)' "${FAKE_DIR}/outputs.json" >"${T}/o.json" && cp "${FAKE_DIR}/outputs.json" "${T}/outputs.keep" && cp "${T}/o.json" "${FAKE_DIR}/outputs.json"
run_refused "no graph_service_name output" "no graph_service_name or graph_task_definition_arn output after the apply" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/service.tfplan" --approval-record "$REC" --skip-smoke --report-dir "${T}/r7" --execute
cp "${T}/outputs.keep" "${FAKE_DIR}/outputs.json"
ok "P10-LATE-01b: deploy.sh refuses a graph service on another task definition, one that does not become stable, and a state without the graph outputs"

# ---------------------------------------------------------------- P16-WO-01c: anthropic-secret plan
# A plan of plan.sh --anthropic-secret: applied like the bootstrap plan (no image, no push, no
# revision check, no smoke test) under the same record checks; the plan must create exactly the
# Anthropic key entry with recovery_window_in_days = 0. The repositories are not in state (no URL).
ANTH_ADDR='module.identity.aws_secretsmanager_secret.this["anthropic"]'
anth_rc() { # anth_rc <actions JSON> <recovery window>
  jq -cn --arg a "$ANTH_ADDR" --argjson act "$1" --argjson w "$2" \
    '[{address: $a, type: "aws_secretsmanager_secret", change: {actions: $act, before: (if $act == ["create"] then null else {} end),
       after: (if $act == ["delete"] then null else {name: "scholarchain-course/anthropic", recovery_window_in_days: $w} end)}}]'
}
make_plan "${PLANS}/anthropic.tfplan" "$SRC" "$(anth_rc '["create"]' 0)" no
REC="$(record "$SRC" "${PLANS}/anthropic.tfplan")"
reset_fake_logs
out="${T}/anth-dry.out"
run_ok "anthropic-secret dry run" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic.tfplan" --approval-record "$REC"
has "$out" "anthropic-secret plan for ${SRC}"
has "$out" "anthropic-secret plan: create ${ANTH_ADDR} only (recovery window 0 days, AWS-managed key aws/secretsmanager)"
has "$out" "1. terraform apply ${PLANS}/anthropic.tfplan (anthropic-secret: the metadata of ${ANTH_ADDR} only; no image, no service, no smoke test)"
no_aws_calls "anthropic-secret dry run"
no_apply "anthropic-secret dry run"
ok "P16-WO-01c: an anthropic-secret plan is recognised by its content; the dry run names the one entry, makes no AWS call and applies nothing"
reset_fake_logs
out="${T}/anth-exec.out"
run_ok "anthropic-secret execute" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic.tfplan" --approval-record "$REC" \
  --report-dir "${T}/anth" --execute
has "$out" "applied (anthropic-secret plan)"
has "$out" "the entry scholarchain-course/anthropic exists with no value; the human puts the key in place now"
hasnt "$out" "smoke test"
[[ ! -s "${FAKE_DIR}/docker.log" && ! -s "${FAKE_DIR}/sbt.log" ]] || fail "the anthropic-secret deploy built or pushed an image"
[[ "$(aws_calls)" == "$STS_CALL" ]] || fail "anthropic-secret execute AWS calls (only the identity check is expected): $(aws_calls)"
grep -qxF "terraform apply ${PLANS}/anthropic.tfplan" "${FAKE_DIR}/events.log" || fail "the reviewed anthropic-secret plan was not applied: $(cat "${FAKE_DIR}/events.log")"
jq -e --arg s "$SRC" '.planKind == "anthropic-secret" and .gitSha == $s and .smoke == null and .imageDigest == "n/a" and .taskDefinition == "n/a"' \
  "${T}/anth/deployment.json" >/dev/null || fail "anthropic-secret deployment.json: $(cat "${T}/anth/deployment.json")"
ok "P16-WO-01c: --execute applies the reviewed anthropic-secret plan with no image, no ECR, ECS or Secrets Manager call and no smoke test, and records planKind anthropic-secret"
run_refused "--push-image with the anthropic-secret plan" "--push-image goes with the full plan; an anthropic-secret plan creates no service and runs no image" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic.tfplan" --approval-record "$REC" --push-image
run_refused "--smoke-question with the anthropic-secret plan" "the --smoke-* options go with the full plan; an anthropic-secret plan has no service to smoke-test" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic.tfplan" --approval-record "$REC" --smoke-question "Who collaborates with whom?"
# The same record checks as every plan: plan sha256, git-sha, cost bounds.
make_plan "${PLANS}/anthropic-other.tfplan" "$SRC" "$(anth_rc '["create"]' 0)" no
echo '{"padding": true}' >>"${PLANS}/anthropic-other.tfplan"
run_refused "anthropic-secret plan that is not the reviewed file" "record plan-sha256 differs from the plan file" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic-other.tfplan" --approval-record "$REC"
REC_COST="$(record "$SRC" "${PLANS}/anthropic.tfplan" no no 2.00 1.00)"
run_refused "anthropic-secret plan over its cost bound" "estimated-cost-usd 2.00 exceeds max-cost-usd 1.00" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic.tfplan" --approval-record "$REC_COST"
make_plan "${PLANS}/anthropic-window.tfplan" "$SRC" "$(anth_rc '["create"]' 7)" no
REC_W="$(record "$SRC" "${PLANS}/anthropic-window.tfplan")"
reset_fake_logs
run_refused "anthropic-secret plan with a 7-day recovery window" "would have recovery_window_in_days = 7, not 0" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic-window.tfplan" --approval-record "$REC_W" --execute
no_apply "anthropic-secret plan with a 7-day recovery window"
make_plan "${PLANS}/anthropic-delete.tfplan" "$SRC" "$(anth_rc '["delete"]' 0)" no
REC_D="$(record "$SRC" "${PLANS}/anthropic-delete.tfplan")"
run_refused "anthropic-secret delete under allow-destructive: no" "the plan deletes or replaces 1 resource(s) and the record says allow-destructive: no" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic-delete.tfplan" --approval-record "$REC_D" --execute
REC_D="$(record "$SRC" "${PLANS}/anthropic-delete.tfplan" yes)"
reset_fake_logs
run_refused "anthropic-secret delete under allow-destructive: yes" "only create or an in-place update is allowed (removal is scripts/cleanup.sh --anthropic-secret)" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic-delete.tfplan" --approval-record "$REC_D" --execute
no_apply "anthropic-secret delete"
ok "P16-WO-01c: an anthropic-secret plan is refused with --push-image or a smoke option, when it is not the reviewed file, over its cost bound, with a recovery window other than 0, or when it deletes the entry (allow-destructive no or yes)"
# prior_plan <plan file> <prior managed addresses JSON array>: adds .prior_state (terraform show -json shape).
prior_plan() {
  jq --argjson p "$2" '. + {prior_state: {values: {root_module: {child_modules: [{address: "module.x",
    resources: [$p[] | {address: ., mode: "managed"}]}]}}}}' "$1" >"$1.tmp" && mv "$1.tmp" "$1"
}
# Review finding 1: an UNTARGETED plan of a deployed environment whose only change is an update of
# the Anthropic entry is a full plan: the image, services-stable, revision and smoke checks stay.
make_plan "${PLANS}/anthropic-on-deployed.tfplan" "$SRC" "$(anth_rc '["update"]' 0)"
prior_plan "${PLANS}/anthropic-on-deployed.tfplan" "[\"${ANTH_ADDR//\"/\\\"}\", \"module.runtime.aws_ecs_service.services\", \"module.runtime.aws_ecr_repository.this[\\\"services\\\"]\"]"
REC_DEP="$(record "$SRC" "${PLANS}/anthropic-on-deployed.tfplan")"
reset_fake_logs
out="${T}/anth-deployed.out"
run_ok "Anthropic-entry-only plan of a deployed environment (dry run)" "$out" \
  bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic-on-deployed.tfplan" --approval-record "$REC_DEP"
has "$out" "full plan for ${SRC}"
has "$out" "require <services repository>:${SRC} and <batch repository>:${SRC} to exist in ECR (read-only); refuse otherwise"
has "$out" "scripts/smoke-test.sh --env course"
hasnt "$out" "anthropic-secret"
ok "P16-WO-01c review finding 1: an untargeted plan whose only change is the Anthropic entry, on a deployed state, is a full plan (image check, revision check and smoke test kept)"
# Review finding 5: an in-place update of the entry (the state holds only it) is applied as the anthropic-secret kind.
make_plan "${PLANS}/anthropic-update.tfplan" "$SRC" "$(anth_rc '["update"]' 0)" no
prior_plan "${PLANS}/anthropic-update.tfplan" "[\"${ANTH_ADDR//\"/\\\"}\"]"
REC_UPD="$(record "$SRC" "${PLANS}/anthropic-update.tfplan")"
reset_fake_logs
out="${T}/anth-update.out"
run_ok "anthropic-secret in-place update, execute" "$out" bash scripts/deploy.sh --env course --plan-file "${PLANS}/anthropic-update.tfplan" \
  --approval-record "$REC_UPD" --report-dir "${T}/anth-upd" --execute
has "$out" "anthropic-secret plan: update ${ANTH_ADDR} only (recovery window 0 days, AWS-managed key aws/secretsmanager)"
has "$out" "applied (anthropic-secret plan)"
[[ "$(aws_calls)" == "$STS_CALL" ]] || fail "anthropic-secret update AWS calls: $(aws_calls)"
[[ "$(jq -r .planKind "${T}/anth-upd/deployment.json")" == anthropic-secret ]] || fail "update deployment.json planKind"
ok "P16-WO-01c review finding 5: an in-place update of the Anthropic entry (state holds only it) is applied as anthropic-secret, no image or smoke test"

echo "PASS: ${PASS} checks (scripts/deploy.sh; offline, fakes only)"
