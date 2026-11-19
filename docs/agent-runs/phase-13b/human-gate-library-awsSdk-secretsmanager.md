# Library approval: software.amazon.awssdk:secretsmanager:2.57.8

Approved by: Kim Ngan Tran
Date: 2026-11-17

Coordinate: software.amazon.awssdk:secretsmanager:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: storage
Purpose: SecretReader adapter for AWS Secrets Manager: the API token (services), the Anthropic key and the Voyage key (rag and the batch entry points), read at run time with the task role; never printed or logged (Phase 13b, P13B-B4)
Release: 2.57.8 published on Maven Central 2026-10-30 (checked 2026-11-17; the newest, 2.59.2, was 1 day old and not chosen).
Conditions: AWS SDK for Java v2 with url-connection-client as the only HTTP client (Netty and Apache clients excluded); dependency-updater runs the vulnerability review before adding the constant; build-engineer declares the coordinate in project/Dependencies.scala only after the constant exists.
Basis: Phase 13b preparation (docs/agent-runs/phase-13b/drafts/preparation.md, decisions 8-11, accepted 2026-11-17).
