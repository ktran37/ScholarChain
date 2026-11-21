# Public price check, us-east-1 (orchestrator, 2026-11-20)

Read from the AWS public price files that the aws.amazon.com pricing pages load (`https://b0.p.awsstatic.com/pricing/2.0/meteredUnitMaps/<service>/USD/current/...`), fetched in the in-app browser on 2026-11-20. Public data only: no AWS account call, no credentials. These close most of the UNVERIFIED rows in `infra/terraform/README.md` "Phase 15 price inputs" (infra-engineer owns that file; the values are for the budget plan).

| Item | Price | Source file (under meteredUnitMaps/) | Status |
|---|---|---|---|
| EC2 m6g.xlarge on-demand, Linux | $0.154 per hour | `ec2/USD/current/ec2-ondemand-without-sec-sel/US East (N. Virginia)/Linux/index.json` ("Instance Type": "m6g.xlarge", "price": "0.1540000000") | verified |
| EMR uplift, m6g.xlarge | $0.039 per hour | `elasticmapreduce/USD/current/elasticmapreduce-ec2/US East (N. Virginia)/index.json` ("General purpose m6g xlarge", "price": "0.0390000000") | verified (infra table said about $0.0385) |
| EMR node, on-demand total | $0.193 per hour per node | sum of the two rows above | derived |
| Spot m6g.xlarge (task node) | market price; bounded above by on-demand $0.154 plus uplift $0.039 | no static file | upper bound used |
| Neptune db.t4g.medium (standard) | $0.093 per hour | `neptune/USD/current/neptune.json` ("Neptune General purpose Current Generation db t4g.medium" 0.0930000000; I/O-optimized 0.125) | verified |
| Neptune I/O | $0.20 per million | not found in the file by name | record (Phase 12) |
| Fargate ARM | $0.03238 per vCPU-hour, $0.00356 per GB-hour | `ecs/USD/current/ecs.json` ("ARM perCPU per hour", "ARM perGB per hour") | verified |
| Public IPv4 | $0.005 per hour | `vpc/USD/current/vpc.json` | verified |
| DynamoDB on-demand | $0.625 per million write request units, $0.125 per million read request units | `dynamodb/USD/current/dynamodb.json` ("PayPerRequest Write Request Units" 0.000000625, "PayPerRequest Read Request Units" 0.000000125) | verified |
| EBS gp3 | $0.08 per GB-month | `ec2/USD/current/ebs.json` | verified |
| S3 Vectors queries | $2.50 per million requests (plus data processed) | `s3/USD/current/s3.json` ("Query Vectors API Requests" 0.0000025) | verified (request part) |
| S3 Vectors other API requests | $0.055 per thousand | `s3/USD/current/s3.json` ("Tier1/Tier2 Vectors API Requests" 0.000055) | verified; the PUT data charge ($0.20/GB, 128 KB minimum) is from the Phase 12 record |
| CloudWatch metrics | $0.30 per metric-month (first 10,000) | `cloudwatch/USD/current/cloudwatch.json` | verified |
| CloudWatch GetMetricData | $0.01 per 1,000 metrics requested | same file ("API Request GetMetricData" 0.00001) | verified |
| CloudWatch Logs ingest | $0.50 per GB | same file ("Ingested Log Otel" 0.50; Logs Insights $0.005/GB scanned) | verified (standard class) |
| SQS standard, Step Functions Standard | $0.40 per million after 1M free; $0.025 per 1,000 transitions after 4,000 free | no file found at the guessed paths | record / UNVERIFIED; Phase 15 volumes are inside the free tiers |

Idle-stack floor check (Phase 14 figure about $0.14/hour): Neptune $0.093 + ALB about $0.0225 (record) + API task 0.25 vCPU / 1 GB ARM $0.0117 + one public IPv4 $0.005 = about $0.132/hour before alarms, extra dashboards, Secrets Manager and logs, consistent with $0.14/hour.
