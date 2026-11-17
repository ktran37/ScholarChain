#!/usr/bin/env bash
# package.sh - build the ScholarChain artifacts of one Git commit, locally (owner: infra-engineer).
#
# Usage:
#   scripts/package.sh [--source-sha <40-hex>] [--platform linux/arm64|linux/amd64] [--allow-dirty]
#   scripts/package.sh --help
#
# What it builds (decision D4; README Phase 13 work order item 2), from the repository root:
#   - the Hadoop, Spark and services assembly jars: one sbt invocation,
#     `sbt -batch -no-colors "print hadoop/assembly" "print sparkAnalytics/assembly" "print services/assembly"`
#     (project ids from build.sbt: hadoop, sparkAnalytics, services; `print` prints each jar path);
#   - the services image from docker/services/Dockerfile (read only) with the services jar as
#     services.jar, for --platform (default linux/arm64, the course environment's cpu_architecture
#     ARM64 in infra/terraform/envs/course/course.tfvars), tagged scholarchain-services:<tag> and
#     labelled org.opencontainers.image.revision=<commit>.
# The batch image does not exist yet (build-engineer, Phase 13b; run-status.md override O3).
#
# Tag: the full 40-character Git SHA of the source commit. The source commit is HEAD, or
# --source-sha <sha> when HEAD is a descendant of <sha> whose only changes are under
# docs/agent-runs/ (the approval-record commit; deploy.sh passes the approved git-sha this way;
# lib/common.sh require_source_sha).
#
# Dirty tree: refused (tracked changes or untracked files outside gitignored paths). With
# --allow-dirty the build runs and is tagged <HEAD sha>-dirty, the manifest says "dirty": true,
# and deploy.sh refuses any -dirty tag or dirty manifest. --allow-dirty cannot be combined with
# --source-sha.
#
# Output (gitignored target/): target/package/<tag>/
#   manifest.json   commitSha, headSha, dirty, tag, builtAt (UTC), tools (sbt from
#                   project/build.properties, java, docker client and server), each jar
#                   (module, sbt output path, packaged path, size in bytes, sha256), the image (name,
#                   tag, platform, local image ID, Dockerfile sha256) and the build logs;
#   SHA256SUMS      sha256 of every packaged jar (check with: cd target/package/<tag> && shasum -a 256 -c SHA256SUMS);
#   jars/           copies of the three assembly jars;
#   sbt.log, docker-build.log.
# An existing target/package/<tag>/ is replaced (rebuilding the same tag is idempotent).
#
# Never pushes (ECR push is deploy.sh's), never calls AWS, never prints a secret. Network use is
# only what sbt (dependency resolution) and docker build (the pinned base image) fetch.
# Timeouts: sbt SC_PACKAGE_SBT_TIMEOUT seconds (default 3600), docker build
# SC_PACKAGE_DOCKER_TIMEOUT seconds (default 1800), docker info 60 s; KILL 30 s after the TERM.
# sbt and docker build run under lib/common.sh run_timed (no --foreground: the whole process
# group, java included, is stopped at the bound; Ctrl-C is forwarded to it). A timeout fails the
# build. No retries.
#
# Prerequisites: git, jq, sbt, java, docker (daemon running), shasum or sha256sum, timeout, perl
# (lib/common.sh run_timed).
#
# Exit codes: 0 package built and manifest written; 1 refused or failed (the "::fail::" line says
# why; nothing under target/package/<tag>/ is left half-written).
#
# Step markers: "::step:: <name>", "::ok:: <what>", "::note:: <what>", "::fail:: <why>".
set -euo pipefail

# shellcheck source=scripts/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

usage() { sed -n '2,/^set -euo pipefail/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }

SOURCE_ARG=""
PLATFORM="linux/arm64"
ALLOW_DIRTY=0
readonly IMAGE_NAME="scholarchain-services"
# build.sbt project ids, in this order; the jar list in the manifest follows it.
readonly SBT_PROJECTS=(hadoop sparkAnalytics services)

while [[ $# -gt 0 ]]; do
  case "$1" in
    --source-sha) SOURCE_ARG="${2:-}"; shift 2 ;;
    --platform) PLATFORM="${2:-}"; shift 2 ;;
    --allow-dirty) ALLOW_DIRTY=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
done

step "check inputs"
require_tools git jq sbt java docker timeout
case "$PLATFORM" in
  linux/arm64 | linux/amd64) ;;
  *) die "--platform must be linux/arm64 or linux/amd64 (got '${PLATFORM}')" ;;
esac
((ALLOW_DIRTY == 0)) || [[ -z "$SOURCE_ARG" ]] || die "--allow-dirty cannot be combined with --source-sha (a dirty build is never deployable)"
SBT_TIMEOUT="${SC_PACKAGE_SBT_TIMEOUT:-3600}"
DOCKER_TIMEOUT="${SC_PACKAGE_DOCKER_TIMEOUT:-1800}"
[[ "$SBT_TIMEOUT" =~ ^[1-9][0-9]{0,5}$ && "$DOCKER_TIMEOUT" =~ ^[1-9][0-9]{0,5}$ ]] ||
  die "SC_PACKAGE_SBT_TIMEOUT and SC_PACKAGE_DOCKER_TIMEOUT must be whole seconds"
DOCKERFILE="${SC_REPO_ROOT}/docker/services/Dockerfile"
[[ -f "$DOCKERFILE" ]] || die "missing ${DOCKERFILE}"
BUILD_PROPS="${SC_REPO_ROOT}/project/build.properties"
[[ -f "$BUILD_PROPS" ]] || die "missing ${BUILD_PROPS} (the sbt version of the build)"
HEAD="$(head_sha)"

step "check source tree"
STATUS="$(git -C "$SC_REPO_ROOT" status --porcelain --untracked-files=normal)" || die "git status failed"
DIRTY=false
if [[ -n "$STATUS" ]]; then
  printf '%s\n' "$STATUS" | sed -n '1,40p' >&2
  ((ALLOW_DIRTY == 1)) || die "source tree is dirty (above); commit first, or pass --allow-dirty for a <sha>-dirty build that deploy.sh refuses"
  DIRTY=true
fi
if [[ -n "$SOURCE_ARG" ]]; then
  require_source_sha "$SOURCE_ARG"
  COMMIT="$SC_SOURCE_SHA"
else
  COMMIT="$HEAD"
fi
TAG="$COMMIT"
if [[ "$DIRTY" == true ]]; then
  TAG="${COMMIT}-dirty"
  note "DIRTY build: tag ${TAG}; deploy.sh refuses it"
else
  ok "clean source tree; commit ${COMMIT} (HEAD ${HEAD})"
fi

PKG_BASE="${SC_REPO_ROOT}/target/package"
PKG="${PKG_BASE}/${TAG}"
mkdir -p "$PKG_BASE"
WORK="$(mktemp -d "${PKG_BASE}/.build-${TAG}.XXXXXX")"
cleanup_work() { [[ -z "${WORK:-}" || ! -d "$WORK" ]] || rm -rf "$WORK"; }
trap cleanup_work EXIT
mkdir -p "${WORK}/jars" "${WORK}/docker-context"

step "record tool versions"
SBT_BUILD_VERSION="$(sed -n 's/^[[:space:]]*sbt\.version[[:space:]]*=[[:space:]]*//p' "$BUILD_PROPS" | tr -d '\r' | sed -n '1p')"
[[ -n "$SBT_BUILD_VERSION" ]] || die "no sbt.version in ${BUILD_PROPS}"
JAVA_VERSION="$(java -version 2>&1 | sed -n '1p' | tr -d '\r')"
DOCKER_CLIENT="$(docker version --format '{{.Client.Version}}' 2>/dev/null | tr -d '\r' || true)"
DOCKER_SERVER="$(timeout -k "$SC_TIMEOUT_KILL_AFTER" 60 docker info --format '{{.ServerVersion}}' 2>/dev/null | tr -d '\r')" ||
  die "the docker daemon is not reachable (docker info failed); start Docker and retry"
[[ -n "$DOCKER_SERVER" ]] || die "the docker daemon is not reachable (no server version)"
ok "sbt ${SBT_BUILD_VERSION}; ${JAVA_VERSION}; docker client ${DOCKER_CLIENT:-unknown}, server ${DOCKER_SERVER}"

step "sbt assembly (hadoop, sparkAnalytics, services)"
sbt_args=(-batch -no-colors)
for p in "${SBT_PROJECTS[@]}"; do sbt_args+=("print ${p}/assembly"); done
set +e
(cd "$SC_REPO_ROOT" && run_timed "$SBT_TIMEOUT" sbt "${sbt_args[@]}") >"${WORK}/sbt.log" 2>&1
rc=$?
set -e
if ((rc != 0)); then
  tail -n 60 "${WORK}/sbt.log" >&2
  ((rc != 124 && rc != 137)) || die "sbt assembly timed out after ${SBT_TIMEOUT} s (exit ${rc}; log above)"
  die "sbt assembly failed (exit ${rc}; log above)"
fi
# `print <project>/assembly` prints each jar's absolute path on a line of its own, in command order.
JARS=()
while IFS= read -r line; do JARS+=("$line"); done < <(tr -d '\r' <"${WORK}/sbt.log" | grep -E '^/.+\.jar$' || true)
((${#JARS[@]} == ${#SBT_PROJECTS[@]})) || {
  tail -n 40 "${WORK}/sbt.log" >&2
  die "expected ${#SBT_PROJECTS[@]} assembly jar paths from sbt, got ${#JARS[@]} (log above)"
}
jar_json="[]"
: >"${WORK}/SHA256SUMS"
for i in "${!SBT_PROJECTS[@]}"; do
  jar="${JARS[$i]}"
  [[ -f "$jar" ]] || die "sbt printed ${jar} for ${SBT_PROJECTS[$i]}/assembly, but no such file exists"
  name="$(basename "$jar")"
  cp "$jar" "${WORK}/jars/${name}"
  sum="$(sha256_of "${WORK}/jars/${name}")"
  size="$(wc -c <"${WORK}/jars/${name}" | tr -d ' ')"
  printf '%s  jars/%s\n' "$sum" "$name" >>"${WORK}/SHA256SUMS"
  rel="${jar#"${SC_REPO_ROOT}/"}"
  jar_json="$(jq -c --arg m "${SBT_PROJECTS[$i]}" --arg src "$rel" --arg p "jars/${name}" --arg s "$sum" --argjson b "$size" \
    '. + [{module: $m, sbtOutput: $src, path: $p, bytes: $b, sha256: $s}]' <<<"$jar_json")"
  ok "${SBT_PROJECTS[$i]}: jars/${name} ${size} bytes sha256 ${sum}"
done

step "docker build ${IMAGE_NAME}:${TAG} (${PLATFORM})"
SERVICES_JAR="${WORK}/jars/$(basename "${JARS[2]}")"
cp "$SERVICES_JAR" "${WORK}/docker-context/services.jar"
cp "$DOCKERFILE" "${WORK}/docker-context/Dockerfile"
set +e
run_timed "$DOCKER_TIMEOUT" docker build --platform "$PLATFORM" \
  --label "org.opencontainers.image.revision=${COMMIT}" --label "org.scholarchain.dirty=${DIRTY}" \
  -t "${IMAGE_NAME}:${TAG}" "${WORK}/docker-context" >"${WORK}/docker-build.log" 2>&1
rc=$?
set -e
if ((rc != 0)); then
  tail -n 60 "${WORK}/docker-build.log" >&2
  ((rc != 124 && rc != 137)) || die "docker build timed out after ${DOCKER_TIMEOUT} s (exit ${rc}; log above)"
  die "docker build failed (exit ${rc}; log above)"
fi
IMAGE_ID="$(docker image inspect --format '{{.Id}}' "${IMAGE_NAME}:${TAG}" 2>/dev/null | tr -d '\r')" ||
  die "docker image inspect ${IMAGE_NAME}:${TAG} failed after the build"
[[ "$IMAGE_ID" =~ ^sha256:[0-9a-f]{64}$ ]] || die "unexpected local image ID '${IMAGE_ID}'"
ok "image ${IMAGE_NAME}:${TAG} ${IMAGE_ID}"
rm -rf "${WORK}/docker-context"

step "write manifest"
jq -n --arg commit "$COMMIT" --arg head "$HEAD" --argjson dirty "$DIRTY" --arg tag "$TAG" \
  --arg at "$(date -u +%Y-%m-%dT%H:%M:%SZ)" --arg sbt "$SBT_BUILD_VERSION" \
  --arg java "$JAVA_VERSION" --arg dc "${DOCKER_CLIENT:-unknown}" --arg ds "$DOCKER_SERVER" --argjson jars "$jar_json" \
  --arg image "$IMAGE_NAME" --arg platform "$PLATFORM" --arg id "$IMAGE_ID" --arg df "$(sha256_of "$DOCKERFILE")" \
  '{manifestVersion: 1, commitSha: $commit, headSha: $head, dirty: $dirty, tag: $tag, builtAt: $at,
    tools: {sbt: $sbt, java: $java, dockerClient: $dc, dockerServer: $ds},
    jars: $jars,
    image: {name: $image, tag: $tag, reference: ($image + ":" + $tag), platform: $platform, localImageId: $id,
            dockerfile: "docker/services/Dockerfile", dockerfileSha256: $df},
    logs: ["sbt.log", "docker-build.log"], sha256sums: "SHA256SUMS"}' >"${WORK}/manifest.json"
# Replace the package directory of this tag in one step (a rebuild of the same tag is idempotent).
if [[ -d "$PKG" ]]; then
  [[ "$PKG" == "${SC_REPO_ROOT}/target/package/"?* ]] || die "refusing to replace ${PKG}"
  rm -rf "$PKG"
fi
mv "$WORK" "$PKG"
WORK=""
ok "manifest ${PKG}/manifest.json"
echo "package dir : ${PKG}"
echo "manifest    : ${PKG}/manifest.json"
echo "image       : ${IMAGE_NAME}:${TAG} ${IMAGE_ID}"
echo "commit      : ${COMMIT} (dirty ${DIRTY})"
ok "package built; nothing was pushed"
