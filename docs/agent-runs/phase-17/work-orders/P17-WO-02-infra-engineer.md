# P17-WO-02 infra-engineer: verified service limits (evidence only, no file edits)

Common rules: `P17-COMMON-rules.md`.

From public AWS documentation only (the aws-docs MCP tools; no AWS API call), collect the limits and us-east-1 availability that matter for what this repository uses: S3, EMR (release 7.12.0, managed scaling), Neptune (the engine version and instance classes in `infra/terraform/**`, bulk loader), DynamoDB on-demand, S3 Vectors (dimensions, metadata, top-K, put batch), SQS, ECS Fargate (ARM64), ALB and CloudFront, Secrets Manager, KMS, CloudWatch, VPC endpoints. Also the limits the code itself enforces (read `modules/**`, `infra/terraform/**`, with file and line).

Return, in your final message, one table per service: limit, value, documentation URL, date read (2026-11-24), where the repository uses it (file:line), and whether the implementation stays inside it. Mark anything you could not verify as "not verified". Also list the provider limits recorded in the repository for Anthropic and Voyage, as recorded, with file and line. No file edits: the orchestrator saves your message as evidence.
