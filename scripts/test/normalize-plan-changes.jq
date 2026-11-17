# normalize-plan-changes.jq (owner: infra-engineer; P12-R4-01, P12-R6-02). Input: the
# `terraform test -json` stream of tests/image_tag_change.tftest.hcl. Output: the changed resources
# of the plan of ONE run, named by `--arg run <run name>` ("test_plan" message of that run), in the
# shape rollback.sh reads from `terraform show -json` (.resource_changes[]: address, type,
# change.actions, change.before, change.after, change.after_unknown). An entry counts as changed
# when its action is not no-op/read OR it imports a resource (change.importing set; P12-R6-05),
# the same rule rollback.sh applies. The mock provider's computed values are random strings, so
# each value is replaced by "same" (equal in before and after) or "before"/"after" (different);
# the keys, the actions and the unknown attributes are kept. The result is deterministic, and the
# rollback filter's equality checks give the same answer on it as on the real values.
# Run with `jq -s --arg run <name>` (the stream as one array). Fails (error) when the stream has no
# plan for that run, so a renamed or removed run cannot pass as "no changes".
([ .[] | select(.type == "test_plan" and .["@testrun"] == $run) ] | if length == 1 then . else error("expected exactly one test_plan message for run \($run), found \(length)") end)
| [ .[0].test_plan.resource_changes[]
  | select((.change.actions != ["no-op"] and .change.actions != ["read"]) or .change.importing != null)
  | (.change.before // {}) as $b | (.change.after // {}) as $a
  | {
      address,
      type,
      change: ({
        actions: .change.actions,
        before: (if .change.before == null then null else ($b | with_entries(.value = (if $a[.key] == .value then "same" else "before" end))) end),
        after: (if .change.after == null then null else ($a | with_entries(.value = (if $b[.key] == .value then "same" else "after" end))) end),
        after_unknown: ((.change.after_unknown // {}) | with_entries(select(.value == true)))
      } + (if .change.importing != null then {importing: .change.importing} else {} end))
    }
] | sort_by(.address)
