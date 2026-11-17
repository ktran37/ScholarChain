# normalize-plan-changes.jq (owner: infra-engineer; P12-R4-01). Input: the `terraform test -json`
# stream of tests/image_tag_change.tftest.hcl. Output: the changed resources of its plan run
# ("test_plan" message), in the shape rollback.sh reads from `terraform show -json`
# (.resource_changes[]: address, type, change.actions, change.before, change.after,
# change.after_unknown). The mock provider's computed values are random strings, so each value
# is replaced by "same" (equal in before and after) or "before"/"after" (different); the keys,
# the actions and the unknown attributes are kept. The result is deterministic, and the
# rollback filter's equality checks give the same answer on it as on the real values.
# Run with `jq -s` (the stream as one array).
[ .[] | select(.type == "test_plan") | .test_plan.resource_changes[]
  | select(.change.actions != ["no-op"] and .change.actions != ["read"])
  | (.change.before // {}) as $b | (.change.after // {}) as $a
  | {
      address,
      type,
      change: {
        actions: .change.actions,
        before: (if .change.before == null then null else ($b | with_entries(.value = (if $a[.key] == .value then "same" else "before" end))) end),
        after: (if .change.after == null then null else ($a | with_entries(.value = (if $b[.key] == .value then "same" else "after" end))) end),
        after_unknown: ((.change.after_unknown // {}) | with_entries(select(.value == true)))
      }
    }
] | sort_by(.address)
