#!/usr/bin/env bash
# Offline tests of scripts/stage-dblp-prefix.sh (P15-WO-06; P15-WO-02 item 2): the dry run makes no
# AWS call and prints the sha256, byte count and record lines; --execute needs a matching
# git-tracked human record, uploads create-only (put-object --if-none-match "*") with the SHA-256
# checksum S3 verifies, reads the object back, and writes stage-record.json; a rerun with the same
# file writes nothing; an existing object with other content, a denied head and a failed put are
# refused. Fake aws only (scripts/test/fakes): no AWS call, no credential.
set -euo pipefail
# shellcheck source=scripts/test/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

setup_repo
cd "$REPO"
S=(bash scripts/stage-dblp-prefix.sh)
OBJ="dblp-2026-11-01-prefix-10k.xml"
KEY="bounded-run/course/inputs/dblp/${OBJ}"
mkdir -p "${T}/cache"
printf '<?xml version="1.0"?>\n<dblp>\n<article key="journals/x/1"><title>t</title></article>\n</dblp>\n' >"${T}/cache/prefix.xml"
SHA="$(shasum -a 256 "${T}/cache/prefix.xml" | cut -c1-64)"
BYTES="$(wc -c <"${T}/cache/prefix.xml" | tr -d ' ')"
B64="$(openssl dgst -sha256 -binary "${T}/cache/prefix.xml" | base64)"
ENVV=(SC_ARTIFACT_BUCKET=example-artifact-bucket SC_AWS_REGION=us-east-1)

write_record docs/agent-runs/test/human-gate-stage-10k.md "approval: stage-input" "environment: course" "object: ${OBJ}" "sha256: ${SHA}" "bytes: ${BYTES}"
write_record docs/agent-runs/test/human-gate-stage-other.md "approval: stage-input" "environment: course" "object: ${OBJ}" "sha256: $(printf '%064d' 0)" "bytes: ${BYTES}"
commit_all "human: stage records" >/dev/null
REC=docs/agent-runs/test/human-gate-stage-10k.md

# ---------------------------------------------------------------- dry run
reset_fake_logs
out="${T}/dry.out"
run_ok "dry run" "$out" env "${ENVV[@]}" "${S[@]}" --env course --file "${T}/cache/prefix.xml" --object "$OBJ"
no_aws_calls "dry run"
has "$out" "DRY RUN (no AWS call made)"
has "$out" "target object    : s3://example-artifact-bucket/${KEY} (create-only; never overwritten or deleted)"
has "$out" "record lines     : approval: stage-input / environment: course / object: ${OBJ} / sha256: ${SHA} / bytes: ${BYTES}"
has "$out" "--dblp-object ${OBJ} --dblp-sha256 ${SHA}"
ok "dry run: no AWS call; prints the object, the sha256 (${SHA:0:12}...), the byte count and the record lines"
run_ok "dry run with the record" "$out" env "${ENVV[@]}" "${S[@]}" --env course --file "${T}/cache/prefix.xml" --object "$OBJ" --approval-record "$REC"
has "$out" "approval record docs/agent-runs/test/human-gate-stage-10k.md"
no_aws_calls "dry run with the record"
ok "dry run with a matching record: the record is checked locally, no AWS call"

# ---------------------------------------------------------------- refusals before any AWS call
F=(--env course --file "${T}/cache/prefix.xml")
run_refused "unknown env" "unknown environment 'dev'" "${S[@]}" --env dev --file "${T}/cache/prefix.xml" --object "$OBJ"
run_refused "object of another release" "--object must match" "${S[@]}" "${F[@]}" --object dblp-2026-12-01-prefix.xml
run_refused "object with a path" "--object must match" "${S[@]}" "${F[@]}" --object "sub/${OBJ}"
ln -s "${T}/cache/prefix.xml" "${T}/cache/link.xml"
run_refused "symlinked file" "--file must not be a symlink" "${S[@]}" --env course --file "${T}/cache/link.xml" --object "$OBJ"
: >"${T}/cache/empty.xml"
run_refused "empty file" "--file is empty" "${S[@]}" --env course --file "${T}/cache/empty.xml" --object "$OBJ"
run_refused "record sha256 differs" "record sha256 differs from the local file's ${SHA}" env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" \
  --approval-record docs/agent-runs/test/human-gate-stage-other.md --execute
run_refused "record object differs" "record object differs from --object" env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object dblp-2026-11-01-prefix-50k.xml \
  --approval-record "$REC" --execute
run_refused "execute without a record" "--approval-record is required" env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --execute
run_refused "execute without the bucket" "unset environment variable: SC_ARTIFACT_BUCKET" env SC_AWS_REGION=us-east-1 "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --execute
echo "an uncommitted change" >>"$REC"
run_refused "record modified after the commit" "approval record differs from HEAD" env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --execute
git_repo checkout -q -- "$REC"
no_aws_calls "refusals"
ok "every refusal above came before any AWS call"

# ---------------------------------------------------------------- execute: create-only upload
rm -f "${FAKE_DIR}"/{head-objects.json,existing-keys,put-objects.log}
echo "$KEY" >"${FAKE_DIR}/missing-keys"
reset_fake_logs
out="${T}/exec.out"
run_ok "execute" "$out" env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r1" --execute
has "$out" "staged s3://example-artifact-bucket/${KEY} (sha256 ${SHA}, ${BYTES} bytes)"
[[ "$(grep -c '^s3api put-object ' "${FAKE_DIR}/aws.log")" == 1 ]] || fail "expected one put-object: $(aws_calls)"
grep -qxF "s3api put-object --region us-east-1 --bucket example-artifact-bucket --key ${KEY} --body ${T}/cache/prefix.xml --if-none-match * --checksum-sha256 ${B64} --output json" "${FAKE_DIR}/aws.log" ||
  fail "put-object arguments: $(aws_calls)"
cmp -s "${FAKE_DIR}/put-1" "${T}/cache/prefix.xml" || fail "the uploaded body is not the local file"
[[ "$(grep -c '^s3api head-object .*--checksum-mode ENABLED' "${FAKE_DIR}/aws.log")" == 2 ]] || fail "expected a head before and after: $(aws_calls)"
if aws_calls | grep -Ev '^s3api (head-object|put-object) ' | grep -q .; then fail "unexpected AWS call: $(aws_calls)"; fi
jq -e --arg sha "$SHA" --argjson n "$BYTES" --arg uri "s3://example-artifact-bucket/${KEY}" --arg head "$(head_of)" '
  .schema == "stage-input-v1" and .source == {dataset: "dblp", release: "2026-11-01", localFile: .source.localFile, sha256: $sha, bytes: $n}
  and .output == {uri: $uri, checksumSha256: $sha, createOnly: true} and .result == "uploaded"
  and .writtenByThisInvocation == true and .existingObject == null and .counters == {objectsWrittenByThisInvocation: 1}
  and .approvalRecord == "docs/agent-runs/test/human-gate-stage-10k.md" and .gitHead == $head and .environment == "course"' \
  "${T}/r1/stage-record.json" >/dev/null || fail "stage-record.json: $(cat "${T}/r1/stage-record.json")"
ok "execute: head (404), ONE create-only put-object with --if-none-match * and the SHA-256 S3 checks, head again; stage-record.json holds the provenance"

# Idempotent rerun: same file, the object exists with the same checksum: nothing is written.
reset_fake_logs
out="${T}/rerun.out"
run_ok "rerun" "$out" env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r2" --execute
has "$out" "already present, identical"
has "$out" "this invocation wrote nothing; writer not known"
if grep -q '^s3api put-object' "${FAKE_DIR}/aws.log"; then fail "the rerun wrote again: $(aws_calls)"; fi
# P15-WO-06b (re-review R3): the same record whether the object came from the first run above, an
# own earlier run whose put timed out after S3 stored it, or another writer: the record says what
# this invocation did and that the stored object equals the approved record, never who wrote it.
jq -e '.result == "already-present" and .writtenByThisInvocation == false and .counters == {objectsWrittenByThisInvocation: 0}
  and .existingObject.foundBy == "head-object-before-put" and .existingObject.writer == "unknown"
  and .existingObject.storedSha256EqualsRecord == true and .existingObject.storedBytesEqualRecord == true
  and (.existingObject.note | contains("this invocation wrote nothing") and contains("who wrote it is not known"))
  and (has("counters") and (.counters | has("objectsWritten") | not))' "${T}/r2/stage-record.json" >/dev/null ||
  fail "rerun record: $(cat "${T}/r2/stage-record.json")"
ok "R3: a rerun over an identical object writes nothing and records already-present, writtenByThisInvocation false, 0 objects written by this invocation, writer unknown"
# An own earlier upload that timed out on the client after S3 had stored it: the timed-out run says
# so, and the next run records the object as already present without naming a writer.
rm -f "${FAKE_DIR}"/{head-objects.json,existing-keys,put-objects.log}
echo "$KEY" >"${FAKE_DIR}/missing-keys"
mkdir -p "${T}/slowput"
# shellcheck disable=SC2016 # the wrapper's own $@ expands when it runs
printf '#!/usr/bin/env bash\n[[ "$1 $2" != "s3api put-object" ]] || { %q "$@" >/dev/null; exit 124; }\nexec %q "$@"\n' \
  "${TEST_LIB_DIR}/fakes/aws" "${TEST_LIB_DIR}/fakes/aws" >"${T}/slowput/aws"
chmod +x "${T}/slowput/aws"
reset_fake_logs
run_refused "own put timed out after S3 stored it" "timed out after 1800 s (exit 124); not retried; a single PUT stores nothing unless it completes, but S3 may have completed it after the timeout" \
  env PATH="${T}/slowput:${PATH}" "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r2t" --execute
[[ ! -e "${T}/r2t/stage-record.json" ]] || fail "the timed-out run wrote a stage record"
reset_fake_logs
run_ok "rerun after the own timed-out put" "${T}/r2b.out" env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r2b" --execute
if grep -q '^s3api put-object' "${FAKE_DIR}/aws.log"; then fail "the rerun after the timeout wrote again: $(aws_calls)"; fi
jq -e '.result == "already-present" and .writtenByThisInvocation == false and .existingObject.writer == "unknown"
  and .counters.objectsWrittenByThisInvocation == 0' "${T}/r2b/stage-record.json" >/dev/null || fail "record after the timeout: $(cat "${T}/r2b/stage-record.json")"
ok "R3: after an own put that timed out once S3 had stored the object, the rerun records already-present (written by this invocation: no; writer: unknown), not a write it did not make"

# An existing object with other content is never overwritten.
jq -n --arg k "$KEY" '{($k): {ContentLength: 3, ChecksumSHA256: "ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0="}}' >"${FAKE_DIR}/head-objects.json"
reset_fake_logs
run_refused "existing object, other content" "already exists with another content, size or no SHA-256 checksum; it is never overwritten" \
  env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r3" --execute
if grep -q '^s3api put-object' "${FAKE_DIR}/aws.log"; then fail "an existing object was overwritten"; fi
# A head that fails for another reason than 404 is not read as "absent".
reset_fake_logs
run_refused "denied head" "failed (not a 404: denied, throttled or timed out); nothing written" \
  env "${ENVV[@]}" FAKE_AWS_FAIL="s3api head-object" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r4" --execute
if grep -q '^s3api put-object' "${FAKE_DIR}/aws.log"; then fail "uploaded after a denied head"; fi
# A refused conditional write (the key appeared between the head and the put) is not retried.
rm -f "${FAKE_DIR}"/{head-objects.json,put-objects.log}
echo "$KEY" >"${FAKE_DIR}/missing-keys"
echo "$KEY" >"${FAKE_DIR}/existing-keys"
reset_fake_logs
run_refused "conditional write refused" "was refused with 412 PreconditionFailed: the key exists and does not hold this file" \
  env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r5" --execute
[[ "$(grep -c '^s3api put-object' "${FAKE_DIR}/aws.log")" == 1 ]] || fail "the put was retried"
# The read-back must match: a stored checksum that differs is refused.
rm -f "${FAKE_DIR}"/{head-objects.json,existing-keys,put-objects.log}
echo "$KEY" >"${FAKE_DIR}/missing-keys"
reset_fake_logs
run_refused "stored checksum differs" "was written but its stored SHA-256 or size does not match the local file" \
  env "${ENVV[@]}" FAKE_S3_PUT_STORED_SHA="ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r6" --execute
ok "refused: an existing object with other content, a denied head, a refused conditional write (not retried), and a read-back that does not match"

# ---------------------------------------------------------------- P15-WO-06a (review findings 3, 4, 5)
# The put is ONE request: AWS CLI retries off (AWS_MAX_ATTEMPTS=1), under its own 1800 s timeout.
REAL_TIMEOUT="$(command -v timeout)"
mkdir -p "${T}/shim"
# shellcheck disable=SC2016 # the shim's own $* and $@ expand when it runs
printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >>"${FAKE_DIR}/timeout.log"\nexec %q "$@"\n' "$REAL_TIMEOUT" >"${T}/shim/timeout"
chmod +x "${T}/shim/timeout"
rm -f "${FAKE_DIR}"/{head-objects.json,existing-keys,put-objects.log,timeout.log}
echo "$KEY" >"${FAKE_DIR}/missing-keys"
reset_fake_logs
run_ok "execute (retries off)" "${T}/r7.out" env PATH="${T}/shim:${PATH}" "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r7" --execute
[[ "$(cut -f4 "${FAKE_DIR}/put-objects.log")" == "AWS_MAX_ATTEMPTS=1" ]] || fail "the put ran with CLI retries: $(cat "${FAKE_DIR}/put-objects.log")"
grep -q '^--foreground -k 30 1800 env AWS_MAX_ATTEMPTS=1 aws s3api put-object ' "${FAKE_DIR}/timeout.log" || fail "put timeout: $(cat "${FAKE_DIR}/timeout.log")"
[[ "$(grep -c '^--foreground -k 30 120 aws s3api head-object ' "${FAKE_DIR}/timeout.log")" == 2 ]] || fail "head timeouts: $(cat "${FAKE_DIR}/timeout.log")"
ok "the put runs once with AWS_MAX_ATTEMPTS=1 under a 1800 s timeout (KILL 30 s later); the heads keep 120 s"
# A 412 after a lost first answer (the object was stored): read back, same content -> already present.
rm -f "${FAKE_DIR}"/{head-objects.json,existing-keys,put-objects.log}
echo "$KEY" >"${FAKE_DIR}/missing-keys"
reset_fake_logs
out="${T}/r8.out"
run_ok "412 after a lost answer" "$out" env FAKE_S3_PUT_LOST_RESPONSE=1 "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r8" --execute
has "$out" "(412 PreconditionFailed); this invocation wrote nothing; writer not known"
jq -e '.result == "already-present" and .writtenByThisInvocation == false and .existingObject.foundBy == "read-back-after-412"
  and .existingObject.writer == "unknown" and .counters.objectsWrittenByThisInvocation == 0' "${T}/r8/stage-record.json" >/dev/null ||
  fail "412 record: $(cat "${T}/r8/stage-record.json")"
[[ "$(grep -c '^s3api put-object' "${FAKE_DIR}/aws.log")" == 1 ]] || fail "the put was retried after the 412"
ok "a 412 is compared with a head-object first: the same sha256 and size is reported as already present (not a failure)"
# A composite (multipart) checksum is refused with a message, never decoded.
jq -n --arg k "$KEY" --argjson n "$BYTES" '{($k): {ContentLength: $n, ChecksumSHA256: "ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=-3"}}' >"${FAKE_DIR}/head-objects.json"
rm -f "${FAKE_DIR}/missing-keys"
reset_fake_logs
run_refused "composite checksum" "has a composite (multipart) SHA-256 checksum 'ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=-3', which cannot be compared" \
  env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r9" --execute
if grep -q '^s3api put-object' "${FAKE_DIR}/aws.log"; then fail "uploaded over a composite-checksum object"; fi
# P15-WO-06b (re-review R4): a malformed checksum that is not composite (wrong length, a character
# outside base64, a non-numeric suffix) is never decoded and never read as "identical": refused,
# nothing written. Each value is a corruption of THIS file's checksum, so a lenient decoder would
# otherwise find it equal.
for bad in "${B64%=}" "${B64}=" "${B64:0:20}!${B64:21}" "${B64}-x"; do
  jq -n --arg k "$KEY" --argjson n "$BYTES" --arg c "$bad" '{($k): {ContentLength: $n, ChecksumSHA256: $c}}' >"${FAKE_DIR}/head-objects.json"
  reset_fake_logs
  run_refused "malformed checksum '${bad}'" "already exists with another content, size or no SHA-256 checksum; it is never overwritten" \
    env "${ENVV[@]}" "${S[@]}" "${F[@]}" --object "$OBJ" --approval-record "$REC" --report-dir "${T}/r9m" --execute
  if grep -q '^s3api put-object' "${FAKE_DIR}/aws.log"; then fail "uploaded over a malformed-checksum object"; fi
  [[ ! -e "${T}/r9m/stage-record.json" ]] || fail "a malformed checksum produced a stage record"
done
ok "R4: malformed non-composite checksums (no padding, extra padding, a non-base64 character, a non-numeric suffix; each a corruption of this file's value) are refused, never decoded, nothing written"
# The 64 MiB bound: exactly 64 MiB is accepted (dry run), one byte more is refused before any AWS call.
dd if=/dev/zero of="${T}/cache/at-cap.xml" bs=1 count=0 seek=67108864 2>/dev/null
dd if=/dev/zero of="${T}/cache/over-cap.xml" bs=1 count=0 seek=67108865 2>/dev/null
reset_fake_logs
run_ok "a 64 MiB file" "${T}/cap.out" "${S[@]}" --env course --file "${T}/cache/at-cap.xml" --object "$OBJ"
has "${T}/cap.out" "67108864 bytes"
run_refused "a file one byte above 64 MiB" "--file has 67108865 bytes, above the bound 67108864 (64 MiB)" \
  "${S[@]}" --env course --file "${T}/cache/over-cap.xml" --object "$OBJ"
no_aws_calls "size bound"
ok "a composite checksum is refused with a clear message; the 64 MiB bound accepts 67108864 bytes and refuses 67108865, before any AWS call"

# ---------------------------------------------------------------- ties to run-bounded-pipeline.sh
grep -qF 'readonly DBLP_RELEASE="2026-11-01"' scripts/stage-dblp-prefix.sh || fail "release constant"
[[ "$(grep -F 'readonly DBLP_OBJECT_RE=' scripts/stage-dblp-prefix.sh)" == "$(grep -F 'readonly DBLP_OBJECT_RE=' scripts/run-bounded-pipeline.sh)" &&
  "$(grep -F 'readonly DBLP_RELEASE=' scripts/stage-dblp-prefix.sh)" == "$(grep -F 'readonly DBLP_RELEASE=' scripts/run-bounded-pipeline.sh | sed 's/ *#.*//')" ]] ||
  fail "the object rule or the release differs from run-bounded-pipeline.sh --dblp-object"
ok "the object rule and the DBLP release equal run-bounded-pipeline.sh's (--dblp-object, --sv dblp=)"

echo "PASS: ${PASS} checks (scripts/stage-dblp-prefix.sh; offline, fake aws only)"
