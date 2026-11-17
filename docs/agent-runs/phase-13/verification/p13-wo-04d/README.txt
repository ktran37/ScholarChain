P13-WO-04d attempt 2 = run of record.
Raw: target/check/20261117T191020Z and target/p13-wo-04e/ (attempt-2 working directory).
code-files-at-start.sha256 lists the 44 changed or new code paths under scripts/, infra/ and README.md, hashed before the run with:
  git ls-files -z -m -o --exclude-standard -- scripts infra README.md | xargs -0 shasum -a 256
Re-checked after the run with: shasum -a 256 -c code-files-at-start.sha256 (0 changed).
sha256 of code-files-at-start.sha256: 2b12aa979ebb96a091119bf592021f15540b00e731313096377e73de0d09b223
