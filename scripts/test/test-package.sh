#!/usr/bin/env bash
# Offline tests of scripts/package.sh (decision D4; README Phase 13 work order item 2): one sbt
# call builds the Hadoop, Spark and services assemblies; the services image is built from
# docker/services/Dockerfile and the batch image from docker/batch/Dockerfile (P13B-B7; the same
# services jar) for the platform, each tagged with the full Git SHA and labelled; the
# manifest (commit, dirty flag, UTC time, sbt/java/docker versions, each jar with size and sha256,
# image tag and local image ID) and SHA256SUMS are written to target/package/<tag>/; a dirty tree
# is refused unless --allow-dirty, which tags <sha>-dirty; --source-sha binds an ancestor that
# differs only under docs/agent-runs/; nothing is pushed and no AWS call is made. Fakes: sbt,
# docker, java (test-local); real git, jq, shasum.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
use_fake_java
HEAD_SHA="$(head_of)"
PKG="${REPO}/target/package/${HEAD_SHA}"

# ---------------------------------------------------------------- positive
reset_fake_logs
out="${T}/pkg.out"
run_ok "package" "$out" bash scripts/package.sh
M="${PKG}/manifest.json"
[[ -f "$M" ]] || fail "no manifest at ${M}"
has "$out" "manifest    : ${M}"
has "$out" "package built; nothing was pushed"
jq -e --arg s "$HEAD_SHA" '.manifestVersion == 2 and .commitSha == $s and .headSha == $s and .dirty == false and .tag == $s
  and (.builtAt | test("^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$"))' "$M" >/dev/null || fail "manifest identity: $(cat "$M")"
ok "manifest: commit = HEAD = tag (full 40-hex SHA), dirty false, UTC build time"
jq -e --arg sbt "$(sed -n 's/^sbt.version=//p' "${REAL_ROOT}/project/build.properties")" \
  '.tools.sbt == $sbt and (.tools.java | contains("17.0.0-fake")) and .tools.dockerClient == "29.1.3-fake" and .tools.dockerServer == "29.1.3-fake"' \
  "$M" >/dev/null || fail "manifest tools: $(jq .tools "$M")"
ok "manifest: tool versions (sbt from project/build.properties, java -version, docker client and server)"
[[ "$(jq -r '[.jars[].module] | join(",")' "$M")" == "hadoop,sparkAnalytics,services" ]] || fail "jar modules: $(jq -c '[.jars[].module]' "$M")"
while IFS=$'\t' read -r path bytes sum; do
  [[ -f "${PKG}/${path}" ]] || fail "packaged jar missing: ${path}"
  [[ "$(shasum -a 256 "${PKG}/${path}" | cut -c1-64)" == "$sum" ]] || fail "sha256 of ${path}"
  [[ "$(wc -c <"${PKG}/${path}" | tr -d ' ')" == "$bytes" ]] || fail "size of ${path}"
done < <(jq -r '.jars[] | "\(.path)\t\(.bytes)\t\(.sha256)"' "$M")
(cd "$PKG" && shasum -a 256 -c SHA256SUMS) >"${T}/sums.out" 2>&1 || fail "SHA256SUMS does not verify: $(cat "${T}/sums.out")"
[[ "$(grep -c ': OK$' "${T}/sums.out")" == 3 ]] || fail "SHA256SUMS should list 3 jars: $(cat "${T}/sums.out")"
ok "three jars (hadoop, sparkAnalytics, services) copied with size and sha256; SHA256SUMS verifies with shasum -c"
grep -qx -- '-batch -no-colors print hadoop/assembly print sparkAnalytics/assembly print services/assembly' "${FAKE_DIR}/sbt.log" ||
  fail "sbt call: $(cat "${FAKE_DIR}/sbt.log")"
[[ "$(grep -c . "${FAKE_DIR}/sbt.log")" == 1 ]] || fail "expected one sbt call"
ok "one sbt invocation assembles hadoop, sparkAnalytics and services (build.sbt project ids)"
grep -q -- "^build --platform linux/arm64 --label org.opencontainers.image.revision=${HEAD_SHA} --label org.scholarchain.dirty=false -t scholarchain-services:${HEAD_SHA} ${REPO}/target/package/.build-" \
  "${FAKE_DIR}/docker.log" || fail "docker build: $(cat "${FAKE_DIR}/docker.log")"
IMAGE_ID="$(awk -F '\t' -v r="scholarchain-services:${HEAD_SHA}" '$1 == r { id = $2 } END { print id }' "${FAKE_DIR}/docker-images")"
jq -e --arg s "$HEAD_SHA" --arg id "$IMAGE_ID" '.image.reference == ("scholarchain-services:" + $s) and .image.tag == $s
  and .image.platform == "linux/arm64" and .image.localImageId == $id and .image.dockerfile == "docker/services/Dockerfile"' "$M" >/dev/null ||
  fail "manifest image: $(jq .image "$M")"
[[ "$(jq -r .image.dockerfileSha256 "$M")" == "$(shasum -a 256 docker/services/Dockerfile | cut -c1-64)" ]] || fail "Dockerfile sha256"
ok "image built from docker/services/Dockerfile for linux/arm64, tagged scholarchain-services:<full sha>, labelled with the revision; local image ID recorded"

# P13B-B7: the batch image, from docker/batch/Dockerfile with the same services jar, same platform.
grep -q -- "^build --platform linux/arm64 --label org.opencontainers.image.revision=${HEAD_SHA} --label org.scholarchain.dirty=false -t scholarchain-batch:${HEAD_SHA} ${REPO}/target/package/.build-" \
  "${FAKE_DIR}/docker.log" || fail "docker build of the batch image: $(cat "${FAKE_DIR}/docker.log")"
[[ "$(grep -c '^build ' "${FAKE_DIR}/docker.log")" == 2 ]] || fail "expected two docker builds: $(cat "${FAKE_DIR}/docker.log")"
BATCH_ID="$(awk -F '\t' -v r="scholarchain-batch:${HEAD_SHA}" '$1 == r { id = $2 } END { print id }' "${FAKE_DIR}/docker-images")"
[[ "$BATCH_ID" =~ ^sha256:[0-9a-f]{64}$ && "$BATCH_ID" != "$IMAGE_ID" ]] || fail "batch image ID '${BATCH_ID}'"
SERVICES_SUM="$(jq -r '.jars[] | select(.module == "services") | .sha256' "$M")"
jq -e --arg s "$HEAD_SHA" --arg id "$BATCH_ID" --arg sum "$SERVICES_SUM" --arg df "$(shasum -a 256 docker/batch/Dockerfile | cut -c1-64)" '
  .batchImage.name == "scholarchain-batch" and .batchImage.reference == ("scholarchain-batch:" + $s) and .batchImage.tag == $s
  and .batchImage.platform == "linux/arm64" and .batchImage.localImageId == $id
  and .batchImage.dockerfile == "docker/batch/Dockerfile" and .batchImage.dockerfileSha256 == $df
  and .batchImage.servicesJarSha256 == $sum and .image.servicesJarSha256 == $sum
  and .batchImage.servicesJar == .image.servicesJar and (.batchImage.servicesJar | startswith("jars/"))
  and .logs == ["sbt.log", "docker-build.log", "docker-build-batch.log"]' "$M" >/dev/null ||
  fail "manifest batchImage: $(jq '{image, batchImage, logs}' "$M")"
[[ -s "${PKG}/docker-build-batch.log" && -s "${PKG}/docker-build.log" ]] || fail "docker build logs"
has "$out" "batch image : scholarchain-batch:${HEAD_SHA} ${BATCH_ID}"
ok "batch image built from docker/batch/Dockerfile with the same services jar (sha256 recorded for both images), for linux/arm64, tagged scholarchain-batch:<full sha>, labelled; recorded next to the services image"
if grep -Eq '^(push|login|tag) ' "${FAKE_DIR}/docker.log"; then fail "package.sh pushed, logged in or tagged for a registry: $(cat "${FAKE_DIR}/docker.log")"; fi
no_aws_calls "package"
[[ -z "$(git_repo status --porcelain --untracked-files=normal)" ]] || fail "package.sh left the tree dirty"
ok "no push, no registry login, no AWS call; the source tree stays clean (output only under gitignored target/)"

# Idempotent: a rebuild of the same tag replaces the package directory; no temporary directory remains.
before_sums="$(jq -c '[.jars[].sha256]' "$M")"
before_at="$(jq -r .builtAt "$M")"
echo "stale" >"${PKG}/stale-file"
reset_fake_logs
sleep_until_next_second() { local s; s="$(date -u +%S)"; while [[ "$(date -u +%S)" == "$s" ]]; do :; done; }
sleep_until_next_second
run_ok "package again" "${T}/pkg2.out" bash scripts/package.sh
[[ "$(jq -c '[.jars[].sha256]' "$M")" == "$before_sums" ]] || fail "jar hashes changed on a rebuild of the same commit"
[[ "$(jq -r .builtAt "$M")" != "$before_at" ]] || fail "the manifest was not rewritten"
[[ ! -e "${PKG}/stale-file" ]] || fail "the old package directory was not replaced"
[[ -z "$(find "${REPO}/target/package" -maxdepth 1 -name '.build-*')" ]] || fail "a temporary build directory was left behind"
[[ "$(find "${REPO}/target/package" -mindepth 1 -maxdepth 1 -type d | wc -l | tr -d ' ')" == 1 ]] || fail "more than one package directory"
ok "rebuilding the same tag replaces target/package/<sha>/ and leaves no temporary directory"

run_ok "package --platform linux/amd64" "${T}/pkg3.out" bash scripts/package.sh --platform linux/amd64
[[ "$(jq -r .image.platform "$M")" == linux/amd64 && "$(jq -r .batchImage.platform "$M")" == linux/amd64 ]] || fail "platform not recorded"
[[ "$(grep -c -- '^build --platform linux/amd64 ' "${FAKE_DIR}/docker.log")" == 2 ]] || fail "docker build platform"
ok "--platform linux/amd64 is passed to both docker builds and recorded for both images"

# ---------------------------------------------------------------- dirty tree
echo "# local edit" >>infra/terraform/envs/course/course.tfvars
reset_fake_logs
run_refused "dirty tree" "source tree is dirty (above); commit first, or pass --allow-dirty" bash scripts/package.sh
[[ ! -s "${FAKE_DIR}/sbt.log" && ! -s "${FAKE_DIR}/docker.log" ]] || fail "a dirty-tree refusal built something"
ok "a dirty tree is refused before any sbt or docker call"
run_ok "package --allow-dirty" "${T}/dirty.out" bash scripts/package.sh --allow-dirty
DM="${REPO}/target/package/${HEAD_SHA}-dirty/manifest.json"
jq -e --arg s "$HEAD_SHA" '.dirty == true and .tag == ($s + "-dirty") and .commitSha == $s and .image.tag == ($s + "-dirty") and .batchImage.tag == ($s + "-dirty")' "$DM" >/dev/null ||
  fail "dirty manifest: $(cat "$DM")"
grep -q -- "--label org.scholarchain.dirty=true -t scholarchain-services:${HEAD_SHA}-dirty " "${FAKE_DIR}/docker.log" || fail "dirty image tag"
grep -q -- "--label org.scholarchain.dirty=true -t scholarchain-batch:${HEAD_SHA}-dirty " "${FAKE_DIR}/docker.log" || fail "dirty batch image tag"
has "${T}/dirty.out" "DIRTY build: tag ${HEAD_SHA}-dirty; deploy.sh refuses it"
ok "--allow-dirty builds <sha>-dirty with dirty: true in the manifest and the image label"
run_refused "--allow-dirty with --source-sha" "--allow-dirty cannot be combined with --source-sha" bash scripts/package.sh --allow-dirty --source-sha "$HEAD_SHA"
git_repo checkout -q -- infra/terraform/envs/course/course.tfvars

# ---------------------------------------------------------------- --source-sha (the deploy.sh path)
write_record docs/agent-runs/test/human-gate-deploy-x.md "approval: deploy"
commit_all "human: record" >/dev/null
reset_fake_logs
run_ok "package --source-sha <parent>" "${T}/src.out" bash scripts/package.sh --source-sha "$HEAD_SHA"
jq -e --arg s "$HEAD_SHA" --arg h "$(head_of)" '.commitSha == $s and .tag == $s and .headSha == $h' "$M" >/dev/null || fail "source-sha manifest: $(cat "$M")"
ok "--source-sha <sha>: HEAD differs only under docs/agent-runs/, so the build is tagged <sha> and records HEAD"
echo "# change" >>scripts/README-package-test.txt
commit_all "code change" >/dev/null
run_refused "--source-sha with a code change after it" "differs from the approved source ${HEAD_SHA} outside docs/agent-runs/" bash scripts/package.sh --source-sha "$HEAD_SHA"
run_refused "--source-sha not a sha" "record git-sha must be a 40-character lowercase Git SHA" bash scripts/package.sh --source-sha main

# ---------------------------------------------------------------- failures and inputs
reset_fake_logs
export FAKE_DOCKER_DAEMON_DOWN=1
run_refused "docker daemon down" "the docker daemon is not reachable" bash scripts/package.sh
[[ ! -s "${FAKE_DIR}/sbt.log" ]] || fail "sbt ran although docker is down"
unset FAKE_DOCKER_DAEMON_DOWN
ok "a stopped docker daemon is refused before the sbt build"
NEW="${REPO}/target/package/$(head_of)"
export FAKE_SBT_RC=1
run_refused "sbt fails" "sbt assembly failed (exit 1" bash scripts/package.sh
unset FAKE_SBT_RC
export FAKE_SBT_SKIP_PRINT=services
run_refused "sbt prints only two jar paths" "expected 3 assembly jar paths from sbt, got 2" bash scripts/package.sh
unset FAKE_SBT_SKIP_PRINT
export FAKE_DOCKER_BUILD_RC=1
run_refused "docker build fails" "docker build of scholarchain-services failed (exit 1" bash scripts/package.sh
unset FAKE_DOCKER_BUILD_RC
export FAKE_DOCKER_BUILD_FAIL_NAME=scholarchain-batch
run_refused "only the batch image build fails" "docker build of scholarchain-batch failed (exit 1" bash scripts/package.sh
unset FAKE_DOCKER_BUILD_FAIL_NAME
# The batch Dockerfile is required (P13B-B7); a missing one is refused before any build.
git_repo rm -q docker/batch/Dockerfile
commit_all "no batch Dockerfile" >/dev/null
reset_fake_logs
run_refused "no docker/batch/Dockerfile" "missing ${REPO}/docker/batch/Dockerfile" bash scripts/package.sh
[[ ! -s "${FAKE_DIR}/sbt.log" && ! -s "${FAKE_DIR}/docker.log" ]] || fail "built something without the batch Dockerfile"
git_repo revert --no-edit HEAD >/dev/null
ok "a missing batch Dockerfile is refused before any sbt or docker call"
[[ ! -e "$NEW" ]] || fail "a failed build left target/package/<sha>/"
[[ -z "$(find "${REPO}/target/package" -maxdepth 1 -name '.build-*')" ]] || fail "a failed build left a temporary directory"
ok "a failed sbt or docker build leaves no package directory and no temporary directory"
run_refused "bad --platform" "--platform must be linux/arm64 or linux/amd64" bash scripts/package.sh --platform linux/386
run_refused "unknown argument" "unknown argument: --push" bash scripts/package.sh --push
run_ok "--help" "${T}/help.out" bash scripts/package.sh --help
has "${T}/help.out" "Exit codes: 0 package built and manifest written; 1 refused or failed"
has "${T}/help.out" "Never pushes (ECR push is deploy.sh's), never calls AWS"
ok "--help documents exit codes and what is never done"
no_aws_calls "package tests"

echo "PASS: ${PASS} checks (scripts/package.sh; offline, fakes only)"
