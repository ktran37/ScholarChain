#!/usr/bin/env bash
# PreToolUse guard (constitutional file; owner: factory-engineer).
# Reads one hook JSON object on stdin. Exit 0 = allow. Exit 2 = block, with an
# actionable message on stderr. It matches command TEXT only and never executes
# or evaluates any part of the input.
#
# Rule families
#   1. Destructive shell, git, Terraform, AWS, database, S3, Neptune, DynamoDB,
#      S3 Vectors, ECR, KMS, EMR commands (floor invariants; never overridable).
#   2. Secret-material reads (.env*, keys, credentials, cloud credential dirs).
#   3. Path ownership: constitutional files, human evidence, the test marker,
#      and the write territories of narrow agents (needs `agent_type` in input).
#   4. Command allowlists: deploy-engineer and incident-responder (execution);
#      code-reviewer (read-only inspection only, family 4b).
#
# SCHOLARCHAIN_HUMAN_OVERRIDE=1 (set by a human when launching the session)
# relaxes family 3 path-ownership fences EXCEPT the unowned dependency-ledger
# block (3A), which applies even when the override is set. Families 1, 2, 4,
# and 4b have no override.
# Families 3, 4, and 4b need `agent_type` in the hook input. If the harness does
# not supply it, those rules cannot identify the caller (see docs/agents.md).
set -u

INPUT="$(cat)"

block() {
  printf 'BLOCKED by .claude/hooks/guard-dangerous.sh\n  What: %s\n  Why: %s\n  Instead: %s\n' "$1" "$2" "$3" >&2
  exit 2
}

if ! command -v jq >/dev/null 2>&1; then
  printf 'BLOCKED by guard-dangerous.sh: jq is not installed, so the guard cannot inspect the call.\n  Instead: install jq (for example: brew install jq) and retry. The guard fails closed.\n' >&2
  exit 2
fi

tool="$(jq -r '.tool_name // ""' <<<"$INPUT")"
agent="$(jq -r '.agent_type // ""' <<<"$INPUT")"
root="${CLAUDE_PROJECT_DIR:-$(jq -r '.cwd // ""' <<<"$INPUT")}"
[ -n "$root" ] || root="$PWD"

SECRET_PATH_RE='(^|/)\.env[^/]*$|\.(pem|key|p12|pfx|jks|keystore)$|(^|/)id_(rsa|dsa|ecdsa|ed25519)[^/]*$|(^|/)\.(aws|ssh|gnupg)(/|$)|(^|/)credentials(\.json)?$|(^|/)secrets?(/|$)|(^|/)\.netrc$'
CONST_RE='^(CLAUDE\.md|docs/agents\.md|\.mcp\.json|\.claude/.*)$'
EVIDENCE_RE='^docs/agent-runs/.*/(human-gate[^/]*\.md|ratification[^/]*\.md|commit\.txt)$'
MARKER_RE='(^|/)\.claude/\.last-test-run$'
# Reviewer-class agents whose Bash is limited to the read-only allowlist (family 4b).
# validate-agent-files.sh reads this variable: a reviewer may hold Bash only if listed here.
READ_ONLY_BASH_AGENTS=" code-reviewer "

rel() {
  local p="$1"
  p="${p#"$root"/}"
  p="${p#./}"
  printf '%s' "$p"
}

# ---------------------------------------------------------------- Bash tool
check_bash() {
  local raw cmd tok
  raw="$(jq -r '.tool_input.command // ""' <<<"$INPUT")"
  [ -n "$raw" ] || return 0
  cmd="$(printf '%s' "$raw" | tr -s '[:space:]' ' ')"
  # Terraform rules only: quotes (' " ) and backslashes are removed so that quoted or
  # escaped subcommands such as terraform 'apply' or terraform "destroy" are seen as plain
  # words. Other rules keep matching the original text. Octal: \047=' \042=" \134=\
  tfcmd="$(printf '%s' "$cmd" | tr -d '\047\042\134')"

  rule() { if grep -Eiq -- "$1" <<<"$cmd"; then block "$2" "$3" "$4"; fi; }
  rule_tf() { if grep -Eiq -- "$1" <<<"$tfcmd"; then block "$2" "$3" "$4"; fi; }

  # --- Terraform
  # The subcommand may end at any character that cannot continue the word (space,
  # quote, ;, |, &, ), ., or end of line), so `terraform destroy;x` and `(terraform apply)`
  # are caught. Quoted and echoed mentions are blocked on purpose: this is a text
  # matcher, and exempting quoted text would let `sh -c '...'` or `eval` through.
  rule_tf '(terraform|tofu|terragrunt)[^|;&]*[[:space:]](apply|destroy)([^[:alnum:]_-]|$)|(^|[[:space:]])terraform[[:space:]]+-chdir=[^[:space:]]+[[:space:]]+(apply|destroy)|-auto-approve|(^|[[:space:]])make[[:space:]]+[a-z-]*(apply|destroy)([[:space:]]|$)' \
    'terraform apply/destroy (or wrapper or -auto-approve)' \
    'Only a human, after reviewing the plan and cost, may change live infrastructure.' \
    'Ask infra-engineer for terraform fmt/validate/plan output; the human runs apply. Deployment goes through deploy-engineer and scripts/deploy.sh after approval.'
  rule_tf '(terraform|tofu)[[:space:]]+(state[[:space:]]+(rm|push|mv)|force-unlock|taint|untaint)' \
    'terraform state surgery' \
    'State edits can orphan or destroy real resources.' \
    'Escalate to the human architect with the plan output.'

  # --- Git
  rule 'git\b.*\bpush\b.*([[:space:]](-f|--force[a-z-]*|--mirror|--delete)([[:space:]=]|$)|[[:space:]]-[a-z]*f[a-z]*([[:space:]]|$)|[[:space:]]\+[^[:space:]]+|[[:space:]]:[^[:space:]]+)' \
    'git push with force, +refspec, delete, or mirror' \
    'Force pushes rewrite shared history and break the phase commit audit trail.' \
    'Push normally. If history truly must change, ask the human architect to do it.'
  rule 'git[[:space:]]+(reset[[:space:]]+(.*[[:space:]])?--hard|clean[[:space:]]+(.*[[:space:]])?-[a-z]*f|filter-branch|filter-repo|reflog[[:space:]]+expire|update-ref[[:space:]]+-d|gc[[:space:]]+.*--prune)' \
    'git reset --hard / clean -f / history rewrite' \
    'These discard uncommitted work or history irrecoverably.' \
    'Use git stash, git restore on named files, or ask the human architect.'
  rule 'git[[:space:]]+(checkout|restore)[[:space:]]+(.*[[:space:]])?\.([[:space:]]|$)' \
    'git checkout/restore of the whole tree' \
    'Discards all uncommitted changes.' \
    'Restore named files only.'

  # --- Filesystem and disk
  rule '(^|[[:space:];&|])rm[[:space:]]+(-[a-zA-Z-]+[[:space:]]+)*(-[a-zA-Z]*[rR][a-zA-Z]*|--recursive)([[:space:]]+-[a-zA-Z-]+)*[[:space:]]+(/|~|\$HOME|\$\{HOME\}|\*|\.|\.\.|/\*|\./\*|\.git|\.claude|docs|modules|infra|datasets|tests|scripts|experiments|project)/?([[:space:]]|$)' \
    'recursive rm on a broad or critical path' \
    'It can erase the repository, home directory, or another agent'"'"'s owned tree.' \
    'Delete specific named files inside your owned paths, or ask the owner agent.'
  rule 'chmod[[:space:]]+(-[a-zA-Z]*R[a-zA-Z]*|--recursive)[[:space:]]+(0?777|a\+rwx)|chown[[:space:]]+-R[[:space:]]+[^[:space:]]+[[:space:]]+/([[:space:]]|$)' \
    'recursive chmod 777 / chown on a broad path' 'It removes access control.' 'Set a specific minimal mode on specific files.'
  rule '(>|of=|tee[[:space:]]+)[[:space:]]*/dev/(sd|hd|nvme|disk|rdisk|mmcblk|xvd)|(^|[[:space:];&|])(mkfs[a-z.0-9]*|fdisk|parted|wipefs|diskutil[[:space:]]+(erase|partition|reformat))([[:space:]]|$)|dd[[:space:]]+[^|;&]*of=/dev/' \
    'write to a raw disk device or disk formatting' 'It destroys data outside the repository.' 'No agent task needs this. Escalate to the human.'
  rule '(^|[[:space:];&|])sudo([[:space:]]|$)' \
    'sudo' 'Agents must not escalate privileges.' 'Run without sudo or ask the human.'
  rule '(curl|wget)[^|;&]*\|[[:space:]]*(sudo[[:space:]]+)?(ba|z|da)?sh([[:space:]]|$)' \
    'download piped into a shell' 'Unreviewed remote code execution.' 'Download to a file, review it, and have build-engineer or infra-engineer own a script.'

  # --- AWS: destructive, secrets, scale-out
  rule '\baws\b.*[[:space:]](delete|terminate|purge|remove|deregister|release|revoke|reset|cancel-[a-z]+-delet)[a-z]*-[a-z0-9-]+' \
    'destructive AWS CLI verb (delete-*, terminate-*, purge-*, remove-*, deregister-*, reset-*)' \
    'This can delete buckets, tables, Neptune clusters/instances, S3 Vectors buckets/indexes, ECR repositories/images, or KMS aliases irrecoverably.' \
    'Express the removal as a reviewed Terraform change (infra-engineer) or escalate to the human. Incident cleanup goes to incident-responder with human approval.'
  rule '\baws\b.*[[:space:]]s3(api)?[[:space:]]+(rm|rb|mv)([[:space:]]|$)|\baws\b.*[[:space:]]s3[[:space:]]+sync[[:space:]].*--delete|\baws\b.*[[:space:]]s3[[:space:]]+.*--recursive[^|;&]*(rm|delete)|\baws\b.*[[:space:]]s3[[:space:]]+rm[[:space:]]+.*--recursive' \
    'destructive or overwriting S3 command (rm, rb, mv, sync --delete, recursive removal)' \
    'Raw, curated, and result data are the project'"'"'s evidence; S3 deletion is not recoverable without versioning.' \
    'Use lifecycle rules in Terraform or escalate to the human. Cleanup is run by the human via scripts/cleanup.sh.'
  rule '\baws\b.*[[:space:]]dynamodb[[:space:]]+(delete-table|delete-item|delete-backup|batch-write-item|update-table|restore-[a-z-]+|import-table)' \
    'DynamoDB delete, bulk write/overwrite or table-mutating CLI command' 'It can overwrite or remove run and audit state.' 'Use storage-engineer adapters through a bounded, reviewed load; escalate table changes to Terraform.'
  rule '\baws\b.*[[:space:]]kms[[:space:]]+(schedule-key-deletion|disable-key[a-z-]*|put-key-policy|decrypt|re-encrypt|generate-data-key[a-z-]*)' \
    'KMS key deletion/disable/policy/decrypt command' 'It can make data permanently unreadable or expose plaintext.' 'Key changes are Terraform plus human security review.'
  rule '\baws\b.*[[:space:]]emr[[:space:]]+(terminate-clusters|create-cluster|run-job-flow|add-instance-groups|modify-instance-(groups|fleet)|put-managed-scaling-policy|set-termination-protection|add-steps)|\baws\b.*--(instance-count|target-on-demand-capacity|target-spot-capacity)[[:space:]=]+[0-9]{2,}' \
    'EMR creation, termination, or scale-out command' 'Unreviewed EMR changes are the largest cost and data-loss risk in the project.' 'Describe the cluster size and cost in a work order; scripts/run-bounded-pipeline.sh (infra-engineer) executes bounded runs after human cost approval.'
  rule '\baws\b.*[[:space:]](secretsmanager[[:space:]]+(get-secret-value|batch-get-secret-value)|ssm[[:space:]]+get-parameters?(-by-path)?[^|;&]*--with-decryption|configure[[:space:]]+(export-credentials|get))' \
    'reading secret values or credentials through the AWS CLI' 'Secret material must never enter an agent context.' 'Reference the secret by ARN or name in configuration; the runtime resolves it from Secrets Manager.'
  rule '(boto3|botocore|aws-sdk|software\.amazon\.awssdk)[^|;&]*(\.|[[:space:]])(delete|terminate|purge|remove|deregister|schedule_key_deletion|reset)[A-Za-z_]*[[:space:](]' \
    'destructive AWS SDK call in an inline command' 'Same risk as the destructive CLI verbs.' 'Implement through storage-engineer code with tests, or escalate.'

  # --- Databases, graph, search, Hadoop FS
  rule '(^|[[:space:];&|])drop[[:space:]]+(table|database|schema|index)\b|truncate[[:space:]]+table|\.drop\(\)|detach[[:space:]]+delete|flush(all|db)\b|(curl|http)[^|;&]*(-X|--request)[[:space:]]*DELETE' \
    'destructive database, graph (Neptune/Gremlin/openCypher), or search-index command' 'It erases graph, table, or index contents.' 'Data repair goes through incident-responder with human approval; schema changes through domain-engineer and storage-engineer.'
  rule '(hdfs[[:space:]]+dfs|hadoop[[:space:]]+fs)[[:space:]]+(-rm|-rmr|-expunge|-delete)' \
    'HDFS recursive/permanent deletion' 'It destroys intermediate and curated data.' 'Write new output paths instead of deleting; escalate cleanup.'
  rule 'docker[[:space:]]+(system|volume|image)[[:space:]]+prune|docker[[:space:]]+rm[[:space:]]+-[a-z]*f' \
    'docker prune/force remove' 'It can delete local volumes holding test data.' 'Remove specific named containers without force.'

  # --- Secret material in command text (family 2)
  while IFS= read -r tok; do
    [ -n "$tok" ] || continue
    if grep -Eq -- "$SECRET_PATH_RE" <<<"$tok"; then
      block "command references secret material: $tok" \
        'Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context.' \
        'Use AWS Secrets Manager references, or an approved local placeholder such as config/local.conf.example. Report BLOCKED-ON OWNER or MANUAL ACTION REQUIRED if you need a human to supply a value.'
    fi
  done < <(printf '%s\n' "$raw" | tr -d "'\"" | tr ' \t;|&<>()=' '\n')

  # --- Test marker tamper
  if grep -Eq -- "\.last-test-run" <<<"$cmd" && grep -Eiq -- '(>|touch|tee|cp|mv|rm|install|truncate|sed[[:space:]]+-i|date[[:space:]]+-s)' <<<"$cmd"; then
    block 'writing the test marker .claude/.last-test-run directly' \
      'The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook.' \
      'Run `sbt check` and let the PostToolUse hook record it.'
  fi

  # --- Constitutional file mutation through the shell (family 3, best effort)
  if [ "${SCHOLARCHAIN_HUMAN_OVERRIDE:-0}" != "1" ] && [ "$agent" != "factory-engineer" ]; then
    if grep -Eq -- '(^|[[:space:]/"'"'"'])(CLAUDE\.md|docs/agents\.md|\.mcp\.json|\.claude/)' <<<"$cmd" \
       && grep -Eiq -- '(>|>>|[[:space:]]tee[[:space:]]|sed[[:space:]]+-i|perl[[:space:]]+-[a-z]*i|[[:space:]](cp|mv|rm|chmod|install|truncate|touch|ln|patch)[[:space:]]|git[[:space:]]+(checkout|restore|apply|rm)|python[0-9.]*[[:space:]]+-c|dd[[:space:]])' <<<"$cmd"; then
      block 'shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json)' \
        'Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session.' \
        'Return BLOCKED-ON OWNER: factory-engineer with the exact change you need.'
    fi
  fi

  # --- Read-only allowlist for reviewer agents (family 4b). Deny by default.
  case "${agent:+ $READ_ONLY_BASH_AGENTS }" in
    *" $agent "*)
      case "$raw" in
        *$'\n'*|*$'\r'*)
          block "multi-line command for $agent" \
            "$agent may run one read-only command per call." \
            'Issue a single plain command on one line.' ;;
      esac
      if grep -Eq -- '[;&`<>$\\]|\|\|' <<<"$cmd"; then
        block "compound, substituting, redirecting, or escaping command for $agent" \
          "$agent runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." \
          'Issue one plain read-only command (git status, git diff, git log, git show, ls, or validate-agent-files.sh --all), optionally piped to head, tail, grep, wc, cut, or jq.'
      fi
      local ro_first ro_rest ro_seg
      IFS='|' read -r ro_first ro_rest <<<"$cmd"
      ro_first="$(sed -E 's/^ +//; s/ +$//' <<<"$ro_first")"
      if ! grep -Eq -- '^(git (status|diff|log|show)|ls)( |$)|^(\./)?\.claude/hooks/validate-agent-files\.sh --all$' <<<"$ro_first"; then
        block "command not on the $agent read-only allowlist: $ro_first" \
          "$agent may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." \
          'Report the needed command as BLOCKED-ON EVIDENCE. The orchestrator runs it or routes it to the owner.'
      fi
      if grep -Eq -- '^git ' <<<"$ro_first" && grep -Eq -- '(^| )--(output|ext-diff|textconv|no-index|exec)([= ]|$)' <<<"$ro_first"; then
        block "git option that writes files, runs external programs, or reads outside the repository: $ro_first" \
          'Options such as --output, --ext-diff, --textconv, and --no-index can write files, run external drivers, or read paths outside the repository.' \
          'Use plain git status, git diff, git log, or git show without those options.'
      fi
      if [ -n "${ro_rest:-}" ]; then
        while IFS= read -r ro_seg; do
          ro_seg="$(sed -E 's/^ +//; s/ +$//' <<<"$ro_seg")"
          [ -n "$ro_seg" ] || continue
          grep -Eq -- '^(head|tail|grep|wc|cut|jq)( |$)' <<<"$ro_seg" \
            || block "piped command not allowed for $agent: $ro_seg" 'Pipes are limited to read-only filters.' 'Pipe only to head, tail, grep, wc, cut, or jq.'
        done < <(tr '|' '\n' <<<"$ro_rest")
      fi
      ;;
  esac

  # --- Command allowlist for execution-class agents (family 4)
  case "$agent" in
    deploy-engineer|incident-responder)
      if grep -Eq -- '(;|&&|\|\||`|\$\(|>|<\()' <<<"$cmd"; then
        block "compound, substituting, or redirecting command for $agent" \
          "$agent may run only single approved commands (optionally piped to jq, head, tail, grep, wc, sort, cut, uniq)." \
          'Issue one command per call, without ;, &&, ||, backticks, $( ), or redirects (including 2>&1).'
      fi
      local first rest seg i=0
      IFS='|' read -r first rest <<<"$cmd"
      first="$(sed -E 's/^ +//' <<<"$first")"
      if ! grep -Eq -- '^(\./)?scripts/(plan|deploy|rollback|smoke-test)\.sh( |$)|^git (status|diff|log|show|rev-parse|describe)( |$)|^(ls|cat|head|tail|grep|jq|wc|pwd|date)( |$)|^aws [a-z0-9-]+ (describe|list|get)-[a-z0-9-]+|^aws sts get-caller-identity|^terraform (show|output|version)( |$)' <<<"$first"; then
        block "command not on the $agent allowlist: $first" \
          "$agent has execution authority only through approved source-controlled scripts (scripts/plan.sh, deploy.sh, rollback.sh, smoke-test.sh) and read-only inspection." \
          'Ask the orchestrator to route authoring to infra-engineer, or use an approved script.'
      fi
      if [ -n "${rest:-}" ]; then
        while IFS= read -r seg; do
          seg="$(sed -E 's/^ +//' <<<"$seg")"
          [ -n "$seg" ] || continue
          grep -Eq -- '^(jq|head|tail|grep|wc|sort|cut|uniq)( |$)' <<<"$seg" \
            || block "piped command not allowed for $agent: $seg" 'Pipes are limited to read-only filters.' 'Pipe only to jq, head, tail, grep, wc, sort, cut, or uniq.'
          i=$((i + 1))
        done < <(tr '|' '\n' <<<"$rest")
      fi
      ;;
  esac
  return 0
}

# ------------------------------------------------- path-bearing tools
allowed_write_re() {
  case "$1" in
    build-engineer)            echo '^(build\.sbt|project/(?!(?i:Versions\.scala))(?!(?i:.*dependency-ledger)).*|\.scalafmt\.conf|\.gitignore|docker-compose[^/]*\.ya?ml|compose[^/]*\.ya?ml|packaging/.*|docker/.*)$' ;;
    domain-engineer)           echo '^modules/core/' ;;
    dataset-engineer)          echo '^datasets/' ;;
    hadoop-engineer)           echo '^modules/hadoop/' ;;
    entity-resolution-engineer) echo '^modules/entity-resolution/' ;;
    spark-engineer)            echo '^modules/spark/' ;;
    storage-engineer)          echo '^modules/(storage|storage-api)/' ;;
    rag-engineer)              echo '^(modules/rag/|prompts/)' ;;
    service-engineer)          echo '^modules/services/' ;;
    test-engineer)             echo '^tests/' ;;
    infra-engineer)            echo '^(infra/terraform/|scripts/|\.github/workflows/)' ;;
    deploy-engineer)           echo '^(reports/deployments/|releases/)' ;;
    experiment-engineer)       echo '^(experiments/|load-tests/)' ;;
    documentation-engineer)    echo '^(README\.md|docs/(?!(?i:agents\.md$|agent-runs/|incidents/))|reports/final/)' ;;
    incident-responder)        echo '^docs/incidents/' ;;
    dependency-updater)        echo '^(project/Versions\.scala$|reports/dependency-updates/)' ;;
    *) echo '' ;;
  esac
}

check_path_tool() {
  local mode="$1" p r
  p="$(jq -r '.tool_input.file_path // .tool_input.notebook_path // .tool_input.path // ""' <<<"$INPUT")"
  g="$(jq -r '.tool_input.glob // .tool_input.pattern // ""' <<<"$INPUT")"
  for cand in "$p" "$g"; do
    [ -n "$cand" ] || continue
    if grep -Eq -- "$SECRET_PATH_RE" <<<"$cand"; then
      block "$tool on secret material: $cand" \
        'Secrets (.env*, private keys, *.pem, *.key, cloud credential directories) must not enter agent context or be written by agents.' \
        'Use AWS Secrets Manager references or an approved local placeholder such as config/local.conf.example.'
    fi
  done
  [ "$mode" = write ] || return 0
  [ -n "$p" ] || return 0
  r="$(rel "$p")"
  case "$r" in *..*) block "path contains '..': $p" 'Traversal defeats ownership checks.' 'Use a normalized path inside your owned territory.' ;; esac

  if grep -Eq -- "$MARKER_RE" <<<"$r"; then
    block "write to the test marker $r" 'Only verify-tests-ran.sh records a passing sbt check.' 'Run `sbt check`.'
  fi
  # 3A: project/dependency-ledger* is unowned. No agent may write it, including
  # factory-engineer and the orchestrator (empty agent_type). Applies to every caller,
  # including SCHOLARCHAIN_HUMAN_OVERRIDE=1 (this block sits above the override return).
  if grep -Eiq -- 'dependency-ledger' <<<"$r"; then
    block "write to the unowned dependency ledger $r by '${agent:-orchestrator/unknown}'" \
      'project/dependency-ledger* has no owning agent (decision 3A). No agent may write it, including factory-engineer and the orchestrator.' \
      'Return BLOCKED-ON OWNER: UNASSIGNED with the path. The human assigns an owner or amends the matrix via factory-engineer.'
  fi

  [ "${SCHOLARCHAIN_HUMAN_OVERRIDE:-0}" = "1" ] && return 0

  if grep -Eiq -- "$EVIDENCE_RE" <<<"$r"; then
    block "write to human ratification evidence $r" 'Human gate decisions are human-owned evidence; no agent may rewrite them.' 'The human records the decision; the orchestrator may only assemble agent reports.'
  fi
  if grep -Eiq -- "$CONST_RE" <<<"$r" && [ "$agent" != "factory-engineer" ]; then
    block "write to constitutional file $r by '${agent:-orchestrator/unknown}'" \
      'CLAUDE.md, docs/agents.md, .claude/**, and .mcp.json are owned by factory-engineer and need human ratification plus a fresh session.' \
      'Return BLOCKED-ON OWNER: factory-engineer. If you are the factory-engineer and see this, the harness did not send agent_type; the human must relaunch with SCHOLARCHAIN_HUMAN_OVERRIDE=1 for the constitutional edit.'
  fi
  local allow
  allow="$(allowed_write_re "$agent")"
  if [ -n "$allow" ] && ! python3 -c 'import re,sys; sys.exit(0 if re.search(sys.argv[1], sys.argv[2]) else 1)' "$allow" "$r" 2>/dev/null; then
    block "$agent may not write $r (outside its owned territory)" \
      "One artifact class has exactly one owning agent; $agent owns only: $allow" \
      'Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it.'
  fi
  return 0
}

case "$tool" in
  Bash) check_bash ;;
  Write|Edit|MultiEdit|NotebookEdit) check_path_tool write ;;
  Read|Grep|Glob|NotebookRead) check_path_tool read ;;
esac
exit 0
