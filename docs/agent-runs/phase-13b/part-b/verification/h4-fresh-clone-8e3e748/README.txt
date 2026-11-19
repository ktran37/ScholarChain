Phase 13b Part B fresh-clone check of record (gate follow-up "After the commit: ... a fresh-clone scripts/check.sh", as in Phase 13 H4).
Clone: git clone /Users/ktran/Downloads/cs441/ScholarChain <scratch>/h4-clone at HEAD 8e3e748b249315184b76cf609b761a68d38fcaea (code identical to the Part B commit c6668b9; 8e3e748 adds only part-b/commit.txt); no target/ and no .terraform/ before the run (find, maxdepth 3/4, printed nothing).
Command (in the clone): bash scripts/check.sh
Start: 2026-11-19T03:04:24Z (start.txt). Logs: target/check/20261119T030431Z in the clone, copied here with cp.
Result: CHECK_EXIT=0, "check.sh: ALL GATES PASSED (13 steps; logs target/check/20261119T030431Z)".
  sbt-check 1,528 s; 4,514 module tests, 0 failed, 1 skipped (the pre-existing skip), plus meta-build 127/127; 0 [error] lines; httpClientFence: passed.
  The ten "Passed: Total" lines equal the B10 run of record (p13b-b10-check/05-sbt-check.log) line for line; only their order differs.
  smoke-local PASSED (7 s); terraform-init 8 s; script-tests 112 s.
After the run: git status --porcelain in the clone shows 0 changed tracked files.
Note: the services jar the clone assembled for smoke-local (sha256 d4dee514...7fc9) differs from the jar in the clean-commit package in the main checkout (386beb64...a4f1, also equal to the B10 package jar). The same difference appeared in Phase 13 H4 (clone 423a480e... vs package 5cd88f59...), so the assembly jar is reproducible within one checkout but not across checkout paths; not investigated.
Logs contain local absolute paths (accepted in Phase 13 H8).
