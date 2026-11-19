# Library approval: software.amazon.awssdk:url-connection-client:2.57.8

Approved by: Kim Ngan Tran
Date: 2026-11-17

Coordinate: software.amazon.awssdk:url-connection-client:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: storage, rag
Purpose: The single HTTP client for every AWS SDK client (Phase 13b, P13B-B2, P13B-B4, P13B-B5)
Release: 2.57.8 published on Maven Central 2026-10-30 (checked 2026-11-17; the newest, 2.59.2, was 1 day old and not chosen).
Conditions: AWS SDK for Java v2 with url-connection-client as the only HTTP client (Netty and Apache clients excluded); dependency-updater runs the vulnerability review before adding the constant; build-engineer declares the coordinate in project/Dependencies.scala only after the constant exists.
Basis: Phase 13b preparation (docs/agent-runs/phase-13b/drafts/preparation.md, decisions 8-11, accepted 2026-11-17).
