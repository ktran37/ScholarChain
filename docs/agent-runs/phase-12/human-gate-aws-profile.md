# Phase 12 AWS profile approval

Approved by: Kim Ngan Tran
Date: 2026-11-16

- Profile: scholarchain-readonly (role ScholarChainReadOnly, ReadOnlyAccess)
- Region: us-east-1
- Allowed: terraform init/validate/plan and read-only describe/list/get calls
- Not approved: terraform apply/destroy/import execution, any write or delete, the scholarchain admin profile
- Cost bound: $0
- Valid until: 2026-12-30
