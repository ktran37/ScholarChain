# Stage 1 emulator root (BONUS-EMU-WO-01 item 3). Same pins as infra/terraform/envs/course/versions.tf
# (Terraform >= 1.16.0, < 1.17.0; hashicorp/aws = 6.73.0; fact 5). The provider lock file in this
# directory is a byte copy of infra/terraform/envs/course/.terraform.lock.hcl (committed at a2e262c),
# and bin/stage1-apply.sh runs `terraform init -lockfile=readonly`, so the downloaded provider must
# match the hashes the project already records.
#
# Rail R3: separate root, separate state. The local backend path is given at init time by
# bin/stage1-apply.sh (-backend-config=path=target/aws-emulator/<UTC>/terraform.tfstate), and
# TF_DATA_DIR puts .terraform/ under target/aws-emulator/<UTC>/ too (gitignored by the existing
# target/ rule). Nothing here reads or writes the course state.
terraform {
  required_version = ">= 1.16.0, < 1.17.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "= 6.73.0"
    }
  }

  backend "local" {}
}
