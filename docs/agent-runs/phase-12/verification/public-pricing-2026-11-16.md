# Public pricing read for the Phase 12 cost estimate (orchestrator, 2026-11-16)

Public AWS pages and web search only; no AWS account call. US East (N. Virginia). "Example" means the figure was read from a worked example on the page because the rate table did not render. Unverified figures are marked.

| Item | Rate | Source | Status |
|---|---|---|---|
| Neptune db.t4g.medium, on-demand | about $0.073/hour (third party, June 2026); another third party says $0.093 with no region | https://www.usage.ai/blogs/aws/database-savings-plans/neptune-pricing/ ; https://www.spotsaas.com/product/amazon-neptune/pricing | UNVERIFIED: the AWS table did not render (https://aws.amazon.com/neptune/pricing/). Estimate uses $0.093 (upper) |
| Neptune storage / I/O / backup | $0.10/GB-month; $0.20 per million I/O; backup free up to 100% of storage, then $0.021/GB-month | https://aws.amazon.com/neptune/pricing/ (example 1) | example |
| Fargate Linux x86 | $0.04048/vCPU-hour, $0.004445/GB-hour | third-party guides (e.g. https://wring.co/blog/aws-fargate-pricing-guide) | consistent, not from the AWS table |
| Fargate Linux ARM | $0.03238/vCPU-hour, $0.00356/GB-hour | same | consistent, not from the AWS table |
| ALB | $0.0225/hour plus $0.008/LCU-hour | https://cloudburn.io/blog/aws-elastic-load-balancing-pricing | third party |
| Public IPv4 address | $0.005/hour, in use or idle | https://aws.amazon.com/vpc/pricing/ | AWS page |
| Gateway VPC endpoints (S3, DynamoDB) | no hourly or data-processing charge | https://aws.amazon.com/vpc/pricing/ (NAT section note) | AWS page |
| Interface VPC endpoint | not on the VPC page | (not fetched) | unknown; commonly $0.01/hour/AZ (UNVERIFIED) |
| EMR m5.xlarge | EC2 $0.192/hour; EMR fee about $0.048/hour (search model's recollection) | https://instances.vantage.sh/aws/ec2/m5.xlarge ; https://aws.amazon.com/emr/pricing/ (table did not render) | EMR fee UNVERIFIED |
| Secrets Manager | $0.40/secret/month; $0.05 per 10,000 API calls | https://aws.amazon.com/secrets-manager/pricing/ (examples) | example |
| CloudFront | always free: 1 TB out, 10M HTTP/HTTPS requests per month; flat-rate Free plan $0 | https://aws.amazon.com/cloudfront/pricing/pay-as-you-go/ ; https://aws.amazon.com/cloudfront/pricing/ | AWS page |
| S3 Vectors | storage $0.06/GB-month; PUT $0.20/GB (128 KB minimum per PUT); $2.50 per million queries plus data processed | https://aws.amazon.com/s3/pricing/ (examples 1, 2) | example |
| Step Functions Standard | $0.000025 per state transition; 4,000 free per month | https://aws.amazon.com/step-functions/pricing/ (examples) | example |
