# Phase 11 AWS profile approval

Approved by: Kim Ngan Tran
Date: [2026-11-15]

- Profile name: scholarchain-readonly (assumes IAM role ScholarChainReadOnly, AWS managed policy ReadOnlyAccess)
- Project account: ending 8009
- Region: us-east-1
- Allowed actions: read-only describe/list/get calls only
- Allowed resources: none deployed yet
- Cost bound: $0
- Valid until: [2026-12-30]
- Not approved: the scholarchain profile (project admin), terraform apply, any write or delete
- Note: role created by hand in the console as account bootstrap; to be codified in Terraform in Phase 12