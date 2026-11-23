# Phase 01 late fix: ratification of the guard DynamoDB rule

Late fix, made on 2026-11-23, after Phase 1 was accepted (accepted commit in `commit.txt`: `b37c1e0`). It is not part of the original Phase 1 work.

Change: `.claude/hooks/guard-dangerous.sh`, lines 121-122. The DynamoDB rule now also names `delete-table`, `delete-item` and `delete-backup`, and its message mentions delete. No other line changed.

Effect: the set of blocked commands is unchanged. Those three deletes were already blocked by the generic AWS destructive-verb rule, which runs first. Read-only DynamoDB commands are still allowed.

Author: factory-engineer. Review: code-reviewer, APPROVE WITH NITS (scope, regex, no over-matching and rule order checked by reading the code).

Known gap, not addressed here: DynamoDB writes such as `put-item`, `update-item`, `transact-write-items` and `execute-statement` are not matched by any guard rule.

I reviewed the diff. Decision: ratified.

Name: Kim Ngan Tran   Date: 2026-11-23   Signature: KNT
