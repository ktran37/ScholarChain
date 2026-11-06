#!/usr/bin/env bash
# EMR bootstrap action: copy the pinned DBLP DTD from S3 to a local path on every node.
# The Hadoop PipelineDriver reads --dtd as a local file (SecureXml.load), never over the network.
# Args: <s3-uri-of-dtd> <local-path>. Runs on the cluster, not on a workstation.
set -euo pipefail
src="${1:?s3 uri of the DTD}"
dst="${2:?local destination path}"
[[ "$src" == s3://* ]] || { echo "source must be an s3:// URI" >&2; exit 1; }
aws s3 cp "$src" "$dst" --only-show-errors
