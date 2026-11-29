# Real ORCID subset (P17-LATE-04): human approval

Approval for a bounded, anonymous fetch of real public ORCID records, cache only, made on 2026-11-28 after P17-LATE-01 to 03 (branch `orcid-real-subset`). Design and terms: `agent-reports/P17-LATE-04a-dataset-engineer.md`.

Before signing, I opened and read:
- [x] ORCID Public APIs Terms of Service (last updated 23 October 2024): https://info.orcid.org/public-client-terms-of-service/
- [x] ORCID API limits FAQ: https://info.orcid.org/ufaqs/what-are-the-api-limits/
- [x] ORCID Terms of Use (last updated 14 October 2026): https://info.orcid.org/terms-of-use/
- [x] ORCID Public Data File Use Policy: https://info.orcid.org/public-data-file-use-policy/

Scope. I approve one bounded, anonymous run of `datasets/scripts/fetch_orcid_public_records.py` (sha256 `b9b1ff64c4bff910f62b68b145220a21b4803a08336b14ae4e86473bc6ca1e64`) against `https://pub.orcid.org/v3.0/<iD>/record`, for at most 138 ORCID iDs selected by rule `orcid-real-by-sample-ids/1` from the iDs that the committed DBLP, OpenAlex and Crossref samples already publish, with `--max-records 138`, `--max-response-bytes 4194304` and `--max-total-bytes 50331648`, one request per second, no retry, stopping on 429, 503 or any redirect. No credentials are used. Use is non-commercial (course project), under the ORCID terms above.

Data handling. Output stays in the git-ignored `datasets/.cache/orcid/real-<date>/`. Only minimised records are written (names; employment organisation and country; work titles, years, journals and self DOIs); raw response bodies are hashed, not stored. One local linkage rerun with this cache is covered (the `docs/graph-analytics.md` section 13 commands with the cache as `--orcid-xml`; outputs under git-ignored `target/`). The repository may receive code, counts, run manifests and sha256 digests only; no ORCID name, employment, work, or iD list is committed, and any run manifest is checked for names and iDs before commit. EMR, S3 upload and any AWS call are not covered.

Decision: ACCEPTED.
- [x] The scope and caps above.
- [x] Cache only: no real ORCID profile, name or iD list enters git.
- [x] The cache under `datasets/.cache/orcid/real-*` and the local run outputs that contain real ORCID data are deleted by me after the course grade is final, and no later than 2026-12-31.
- [x] Real record sizes are not known in advance; the run stops at the byte caps.

Name: Kim Ngan Tran   Date: 2026-11-28   Signature: KNT
