#!/bin/sh
# Default dataset workflow: regenerate or verify every committed sample, then validate the manifest.
#
# Safe by default and idempotent:
#   * each step is offline when its committed output already matches its provenance sidecar;
#   * a missing sample is fetched with the step's own hard bounds (see each script's --help);
#   * nothing here passes --refresh or --extract, and no step can fetch a full corpus.
# Needs: python3 (3.9+, stdlib only) and xmllint (libxml2): the last step validates the samples with it and
# FAILS, rather than skipping, when xmllint or the pinned ORCID XSD cache is missing. (ruby is only needed for
# the optional --cross-check-ruby flag of the validator, which this script does not use.)
# Order matters: the DBLP step writes the DOI order file that the OpenAlex and Crossref steps read, and the
# ORCID source-metadata step writes the Figshare record that the evidence step indexes.
# A fresh clone needs network only for the 25 pinned ORCID XSD files (about 140 KB) because the samples,
# the evidence files and their indexes are committed; the steps above are offline when those match.
set -eu

here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
cd "$repo"

python3 -I datasets/scripts/fetch_dblp_sample.py
python3 -I datasets/scripts/fetch_openalex_sample.py
python3 -I datasets/scripts/fetch_crossref_sample.py
python3 -I datasets/scripts/fetch_orcid_source_metadata.py
python3 -I datasets/scripts/capture_evidence.py
python3 -I datasets/scripts/fetch_orcid_xsd.py
python3 -I datasets/scripts/gen_orcid_synthetic.py --validate
python3 -I datasets/scripts/gen_observed_schema.py
python3 -I datasets/scripts/validate_manifest.py --xml-checks
