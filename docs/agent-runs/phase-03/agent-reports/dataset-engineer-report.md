# Phase 03 dataset-engineer report (project Phase 3: dataset manifest)

Assembled by the orchestrator from the agent's final report. Text is the agent's, copied without a change of meaning; only layout was adjusted. Orchestrator verification notes are at the end and are marked as such. This report is the agent's claim, not an approval.

Run history: the first run stopped on an API rate limit (HTTP 429) after creating the scripts, samples and two schema files. The same agent was resumed with its transcript and finished the work. Both parts are covered by this report.

```text
STATUS: DONE
OWNER: dataset-engineer
WORK ORDER: Phase 3 dataset-engineer part. Create datasets/dataset-manifest.yaml for DBLP and the
selected enrichment datasets with every README-required field. Add bounded, idempotent download and
sample scripts, small legal samples, schema notes, and a manifest validation command. Re-verify the
pre-existing datasets/.cache material. Stay inside datasets/**, run no sbt.
```

## FILES CREATED

All under `datasets/`; 36 committable files, about 1.1 MB of samples, largest file 528,307 bytes.

- `dataset-manifest.yaml`
- `scripts/lib/sc_common.py`
- `scripts/fetch_dblp_sample.py` (head sample, `--verify`, and a bounded `--extract` mode that writes only to `.cache`)
- `scripts/fetch_openalex_sample.py`, `scripts/fetch_crossref_sample.py`, `scripts/fetch_orcid_source_metadata.py`, `scripts/fetch_orcid_xsd.py`, `scripts/gen_orcid_synthetic.py`, `scripts/gen_observed_schema.py`
- `scripts/validate_manifest.py` (the gate)
- `scripts/sample_all.sh` (default workflow)
- `samples/dblp/`: `dblp-2026-11-01-sample.xml`, `dblp-2026-11-01-sample-dois.txt`, `dblp-2026-11-01-sample.provenance.json`
- `samples/openalex/`: `openalex-works-sample.jsonl`, `openalex-authors-sample.jsonl`, and a `.provenance.json` for each
- `samples/crossref/`: `crossref-works-sample.jsonl` and `.provenance.json`
- `samples/orcid/`: `orcid-synthetic-9999-0000-0000-{0000,0019,0027}.xml`, `orcid-synthetic-sample.provenance.json`, `source-record/figshare-article-34697766.json` and `.provenance.json`
- `schemas/`: `dblp.md`, `openalex.md`, `orcid.md`, `crossref.md`; `schemas/dblp/dblp-2023-06-28.dtd`; `schemas/{dblp,openalex,orcid,crossref}/observed-fields.json`; `schemas/orcid/xsd-pins.json`

Untracked, not committable, created by the agent's scripts:

- `datasets/.cache/dblp/extract/` (43 MB; see RISKS)
- `datasets/.cache/orcid/xsd-cc7e9f18/` (188 KB)

## FILES MODIFIED

None outside what the agent created. Nothing deleted. Nothing in the pre-existing `datasets/.cache` files was altered. The agent overwrote only its own first-attempt DBLP output.

## COMMANDS RUN (agent's account; exit 0 unless noted)

- Read `prompt.md` and the README sections.
- Many WebFetch calls on official pages only (dblp.org/xml, dblp README.txt, Dagstuhl artifact and collection pages, OpenAlex help pages, ORCID bulk-data and Use Policy pages, Crossref pages, Semantic Scholar datasets page). Some returned 403, 404 or a redirect (see ASSUMPTIONS).
- curl HEAD and small GETs, anonymous and bounded: DBLP release HEAD and its `.md5`; DBLP DTDs; OpenAlex `LICENSE.txt`; OpenAlex S3 listing; OpenAlex `data/jsonl/manifest.json` (672 KB, scratch only); Figshare article JSON (11 KB); GitHub API commit and repo metadata; ORCID XSD raw files.
- `shasum`, `cmp`, `diff`, `xmllint` on cache items and samples.
- One Bash call was blocked by the hook (verbatim in RISKS); the agent stopped that path.
- `python3 -I fetch_dblp_sample.py`: first run exit 0 but wrong (a 4.2 MB sample, because the real file writes `</rec><nextrec ...>` on one line and the record splitter missed the boundary). Splitter fixed, rerun with `--refresh`: 37,809 bytes, sha256 7c74327a... Also ran `--verify`, `--dry-run`, and `--extract --max-bytes 8388608`.
- `python3 -I fetch_openalex_sample.py`, `fetch_crossref_sample.py`, `fetch_orcid_source_metadata.py`, `fetch_orcid_xsd.py --pin` and default, `gen_observed_schema.py`.
- `python3 -I gen_orcid_synthetic.py --validate`: first run failed XSD validation (exit 1) because the record 3.0 XSD requires an `emails` element; fixed, rerun exit 0, all 3 records valid.
- `sh datasets/scripts/sample_all.sh` (exit 0).
- `python3 -I datasets/scripts/validate_manifest.py` (several runs; one run found 13 manifest wording defects, fixed; final exit 0).
- `validate_manifest.py --self-test` (exit 0).

## TEST RESULTS

The sbt gate was deliberately not run by the agent (the orchestrator runs `sbt check`). The agent's gate is the manifest validator. Final run in the agent's session, `python3 -I datasets/scripts/validate_manifest.py --xml-checks --cross-check-ruby`, exit 0:

```text
PASS [parse] dataset-manifest.yaml parsed (4 dataset entries)
PASS [parse] identical to Ruby Psych YAML.safe_load
PASS [fields] dblp: all required fields present
PASS [fields] openalex: all required fields present
PASS [fields] orcid: all required fields present
PASS [fields] crossref: all required fields present
PASS [selection] dblp + 3 enrichment datasets selected and implemented: ['dblp', 'openalex', 'orcid', 'crossref']
PASS [not-observed] 35 NOT-OBSERVED markers, each with a reason
PASS [samples] dblp: 2 sample files verified, 38768 bytes (bound 150000)
PASS [samples] openalex: 2 sample files verified, 807239 bytes (bound 1200000)
PASS [samples] orcid: 4 sample files verified, 31608 bytes (bound 100000)
PASS [samples] crossref: 1 sample files verified, 204832 bytes (bound 900000)
PASS [samples] all dataset samples total 1082447 bytes (repository bound 3000000)
PASS [schema] dblp: schema notes, observed fields and 1 reference files verified
PASS [schema] openalex: schema notes, observed fields and 0 reference files verified
PASS [schema] orcid: schema notes, observed fields and 1 reference files verified
PASS [schema] crossref: schema notes, observed fields and 0 reference files verified
PASS [commands] dblp: 7 commands reference existing scripts and defined flags
PASS [commands] openalex: 5 commands reference existing scripts and defined flags
PASS [commands] orcid: 6 commands reference existing scripts and defined flags
PASS [commands] crossref: 5 commands reference existing scripts and defined flags
PASS [bounds] 9 python scripts checked statically: every http_get has max_bytes, 5 network scripts have --dry-run, every --max-* default is within bounds, no downloader call in shell, no full_corpus_default
PASS [linkage] OpenAlex and Crossref provenance reference the committed DBLP DOI order file by sha256
PASS [xml] DBLP sample is valid against dblp-2023-06-28.dtd
PASS [xml] orcid-synthetic-9999-0000-0000-0000.xml validates against the pinned ORCID record-3.0 XSD
PASS [xml] orcid-synthetic-9999-0000-0000-0019.xml validates against the pinned ORCID record-3.0 XSD
PASS [xml] orcid-synthetic-9999-0000-0000-0027.xml validates against the pinned ORCID record-3.0 XSD
summary: 25 checks passed, 0 failed, 35 NOT-OBSERVED values recorded
```

Mutation self-test, `validate_manifest.py --self-test`, exit 0. 17 broken-manifest cases were each caught and the unmutated manifest gave 0 errors: missing license block; missing linkage fields; wrong sample sha256; NOT-OBSERVED used as a sample sha256; wrong record count; wrong byte size; sample over the per-file bound; dataset total over its bound; repository bound exceeded; missing sample file; NOT-OBSERVED without a reason; too few enrichment datasets; `full_corpus_default` enabled; bucket name in S3 prefix; real sample under a synthetic-only license; command with an undefined flag; wrong reference-file hash. Six static bound checks on a synthetic bad script were also caught: `http_get` without `max_bytes`; an oversized `--max-bytes` default; no `--dry-run`; a `--refresh` in a shell workflow; a downloader call; a subprocess import.

Idempotence: `sh datasets/scripts/sample_all.sh` was run. All 36 committable files were byte-identical before and after (diff of sha256 lists clean). Four steps reported "nothing to do (offline)". Network re-derivation, writing nothing: `fetch_dblp_sample.py --verify` (xml identical=True, dois identical=True), `fetch_openalex_sample.py --verify` (identical=True), `fetch_crossref_sample.py --verify` (identical=True).

## VALIDATION RESULTS

- Schema: the manifest has every one of the 17 README fields for each of the 4 datasets, plus analytical role and linkage fields. The validator enforces this.
- XML: the DBLP sample is valid against the pinned DTD (`xmllint --valid`). All 3 synthetic ORCID records validate against the pinned record-3.0 XSD at orcid-model commit cc7e9f18.
- Parse: the agent's restricted YAML parser output equals Ruby Psych `YAML.safe_load` output.
- Checksums: every sample sha256, byte count and record count matches its file. Every provenance sidecar's `output_sha256` equals the manifest sha256.
- Source-integrity values verified directly: the DBLP release md5 18ad5db5... equals the md5 Dagstuhl publishes; the DBLP DTD md5 96e4283e... equals the Dagstuhl-published md5; the Figshare record sha256 equals a fresh fetch.
- Redactions: `abstract_inverted_index` is null in all 40 OpenAlex works. The Crossref `abstract` field is absent in all records.
- Sample size bounds: each file is at most 528,307 bytes. Total is 1,082,447 bytes against a 3,000,000-byte repository bound.
- Defaults are bounded: DBLP reads the first 8 MiB of 1,116,142,729 bytes via a Range request (refuses anything but HTTP 206 and refuses a changed total size; ceiling 64 MiB). OpenAlex makes 2 API calls (40 works, 30 authors). Crossref makes 40 sequential calls. ORCID synthetic makes no network call. The 291 GB ORCID data files and the OpenAlex and Crossref bulk files are never fetched.

## Pre-existing `datasets/.cache` (agent's findings)

Its origin is unrecorded. Its provenance files name a script, `datasets/scripts/lib/orcid_synthetic.py`, and output paths under `datasets/samples` that did not exist. The agent treated it as unverified and re-derived every item independently. It deleted nothing, modified nothing in it, and only added new directories beside it.

- DBLP sample xml and DOI list: the agent's script reproduced both byte-for-byte (sha256 7c74327a... and f3c50256..., same counters). Correction to the cache provenance: "byte-for-byte" is not literally true, because the source has `</rec><next>` on one line and the sample splits it; the agent's provenance states this accurately.
- Crossref sample: byte-identical to a fresh API fetch (fff0caf7...). Verified.
- OpenAlex works: all 40 records are byte-identical per record; only the order differs (the agent's order is deterministic DOI-file order). Authors: 22 of 30 records are identical; the other 8 differ because which authors come first depends on works order, so the committed hashes differ from the cache. Defect found and fixed in the agent's first version: 8 of the 40 DBLP DOIs are answered by a work with a different primary DOI (ACM versus IEEE alias); matching now uses `locations[].id` as an alias.
- Figshare article JSON: byte-identical to a fresh fetch (ea541de4...). Verified; the script now writes its own copy under `samples/orcid/source-record/`.
- DTD defect: the cache file `dblp-2023-06-28.dtd` is actually the dblp.org `dblp.dtd` (sha256 2d864498..., header date "May 10, 2023"). The real Dagstuhl 2023-06-28 DTD has sha256 03ec35cb... and differs only in that header line. The agent committed the correct Dagstuhl file after checking the published md5.
- ORCID synthetic XML (3 files): they happen to validate against the XSD, but were made by a script that is not in the tree. The agent regenerated from its own script (different bytes) and did not reuse them.
- ORCID XSDs: 3 of 25 files were compared against the pinned upstream commit. record and work match; `common-3.0.xsd` differs (cache 4b197ae3..., upstream 6541f009...). The agent did not reuse the cache XSDs; it uses `datasets/.cache/orcid/xsd-cc7e9f18/`.

## ASSUMPTIONS and unresolved dataset questions

1. Selected set: DBLP plus OpenAlex, ORCID and Crossref. That is the recommended four and exactly the README minimum of three enrichments, so the manifest has four datasets, not the five or more the README says a strong submission uses. Crossref was chosen over Semantic Scholar because Semantic Scholar's key requirement and license are NOT-OBSERVED (the page fetched had navigation only). OpenCitations, arXiv, S2ORC and Papers with Code are recorded under `not_selected`, with licenses NOT-OBSERVED.
2. ORCID is implemented at the identifier-evidence and parser-contract level only. Real ORCID iDs are available as evidence in the other samples (46 in DBLP, 111 of 154 authorships in OpenAlex, 26 in Crossref), and a synthetic XML record shape is frozen. No script ingests real ORCID records. The ORCID Use Policy keeps individuals' privacy and publicity rights outside the CC0 waiver. Real ingestion would be a 57 GB sequential gzip pass plus a privacy decision, so it is left to a human.
3. Synthetic ORCID iDs use the 9999- range with valid check digits. ORCID does not document a reserved test range (the structure page returned HTTP 403), so this is an assumption. The synthetic DOIs use the non-resolvable prefix `10.SYNTHETIC` and reference no real work.
4. OpenAlex and Crossref samples are live API data from 2026-11-04, not the 2026-10-14 snapshot or the March 2026 data file. The committed sha256 pins the committed bytes, and a refresh can change them. Some OpenAlex sample works have `updated_date` after the snapshot date.
5. All 44 `conf/` records in the DBLP head sample are the single venue conf/dac. The 8 MiB head extract holds only 55,089 publication records (85,720 records in total), mostly `incollection` and `data`. The README minimum of 100,000 DBLP works therefore needs a larger prefix, and its yield is NOT-OBSERVED. The sample is not representative.
6. Recorded as NOT-OBSERVED in the manifest: full-file SHA-256 for DBLP, ORCID and Crossref (files not downloaded); uncompressed sizes and record counts for the full files; the Crossref public data file's file-level terms; an exact Crossref byte count (223.05 GB on AcademicTorrents versus 208 GB on the Crossref page, which agree only if 208 is binary GiB); the OpenAlex docs mention a "September 2026 release" that conflicts with the observed manifest date 2026-10-14 and the quarterly statement (the agent used the observed date); next-release dates; OpenAlex author-ID quality.
7. License evidence from WebFetch is a model summary of each page, not a verbatim copy, and the manifest says so. Verbatim quotes come only from files the agent hashed: the DTD header, the Figshare record, and OpenAlex `LICENSE.txt` (sha256 6d489af6...).
8. The S3 bucket name does not exist yet; it is NOT-OBSERVED in the manifest. Prefixes are `<dataset>/snapshot_date=<date>/` or `<dataset>/retrieval_date=<date>/`.
9. The manifest `date_basis` uses the local date 2026-11-04. Server clocks were already 2026-11-05 UTC; provenance files carry `retrieved_at_utc`.
10. PII scans: the DBLP, Crossref and OpenAlex samples were scanned for e-mail addresses and none were found. They were not scanned for credentials (see RISKS), but every fetch is anonymous, so no credential was sent or could be echoed.

## RISKS

Hook block, verbatim (a Bash call that pattern-matched the committed sample files for credential-like keywords):

```text
PreToolUse:Bash hook error: ["$CLAUDE_PROJECT_DIR"/.claude/hooks/guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh
  What: command references secret material: secret
  Why: Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context.
  Instead: Use AWS Secrets Manager references, or an approved local placeholder such as config/local.conf.example. Report BLOCKED-ON OWNER or MANUAL ACTION REQUIRED if you need a human to supply a value.
```

The agent stopped that path and did not retry or rephrase the scan. It ran only a separate e-mail privacy scan.

- `datasets/.cache` is untracked and not in `.gitignore`, and now holds 43 MB of files from the agent's `--extract` measurement run, under `.cache/dblp/extract/`. A `git add -A` would stage them. Stage `datasets/` by path without `.cache`, or have build-engineer add the ignore line. The agent cannot delete the files (data destruction is human-only).
- `.gitignore` belongs to build-engineer, so the agent did not edit it.
- Real author names and ORCID iDs are committed in the DBLP, OpenAlex and Crossref samples. They come from CC0 or public-domain-described sources and are noted in the manifest privacy fields, but a human should confirm this is acceptable.
- XML and Ruby cross-checks need `xmllint` and `ruby`, which exist on this macOS machine. Where `xmllint` is absent the validator reports SKIPPED rather than silently passing.
- No `sbt check` was run by the agent, by instruction. Nothing outside `datasets/` was touched.

## MANUAL ACTION REQUIRED

- Human decision: whether to ingest real ORCID records. That means downloading the 57 GB summaries archive and accepting the privacy obligations in the Use Policy. Until then the workflow uses ORCID iDs found in the other samples and the synthetic record shape.
- Human decision: approve a cost bound for the integrated functional run (README minimum 100,000 DBLP works). That means a larger DBLP prefix (the script ceiling is 64 MiB) and any larger OpenAlex or Crossref batches. No bound is approved, so no larger run exists.
- Human decision: whether to add a fifth dataset (for example OpenCitations or Semantic Scholar). Licenses for these are NOT-OBSERVED and need to be read first.
- Optional: set the environment variable `SCHOLARCHAIN_CONTACT_EMAIL` to use the Crossref polite pool. It is never written to a file.
- Licenses to review (all recorded in the manifest): DBLP CC0 1.0 (ODC-By 1.0 secondary); OpenAlex CC0 1.0; Crossref metadata as public-domain facts, with abstracts under publisher or author copyright and removed from the samples; ORCID CC0 1.0 for the Public Data File, with individuals' privacy and publicity rights not waived, and the committed samples synthetic only.

## BLOCKED-ON OWNER

build-engineer: add the line `datasets/.cache/` to `.gitignore` (or `datasets/.cache/` plus `!datasets/.cache/.gitkeep` if a keep file is wanted). It is untracked, 43 MB, and already contains the agent's extract output. Not blocking the dataset work.

## BLOCKED-ON EVIDENCE

None for the dataset gate. Not run by instruction: `sbt check`.

## NEXT GATE

Manifest review by the orchestrator and the human. The reviewer should check, against the cited official pages and the files the agent hashed, that no license, identifier or source is invented; the 35 NOT-OBSERVED values are the only claims the agent marks as unverified. The orchestrator then runs `sbt check`, and `python3 -I datasets/scripts/validate_manifest.py --xml-checks` is the dataset validation gate to rerun.

## Orchestrator verification notes (not part of the agent's report)

- Rerun by the orchestrator after the report arrived: `python3 -I datasets/scripts/validate_manifest.py --xml-checks` gave 25 PASS, 0 failed, exit 0 (output in `verification.md`). `--cross-check-ruby` and `--self-test` were not rerun.
- `git status --short` shows the dataset work only as the untracked `datasets/` tree. No tracked file changed. 36 committable files under `datasets/` (excluding `.cache`) and 44 MB under `datasets/.cache`.
- The manifest dataset keys (`dblp`, `openalex`, `orcid`, `crossref`) equal the corresponding `SourceType` wire ids in `modules/core/src/main/scala/org/scholarchain/core/Enums.scala`. This closes the domain-engineer's item G.1 for these four datasets.
- Not verified by the orchestrator: any license, URL, identifier, checksum or size in the manifest against its official source. That is the `code-reviewer`'s gate and then the human's.
