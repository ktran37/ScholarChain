import io
p="modules/hadoop/README.md"
s=io.open(p,encoding="utf-8").read()
def rep(a,b):
    global s
    assert s.count(a)==1,(a,s.count(a))
    s=s.replace(a,b)

# Streams table: make the all-source nature of `works` explicit.
rep("| `works` | SequenceFile | core `WorkRecord` (authors and their mentions inside, in order) | workId |",
    "| `works` | SequenceFile | core `WorkRecord` (authors and their mentions inside, in order); ALL-SOURCE: one record per (source, work ID), so a cross-source work appears once per source | workId |")

# Export output table + semantics.
rep("""| `pair-candidates.jsonl` | `pair-candidates` | `CoauthorPairCandidate` v2 | `researcherA\\|researcherB\\|workId` |
| `export-manifest.json` | | `jsonl-export-v1` | written last |""",
"""| `pair-candidates.jsonl` | `pair-candidates` | `CoauthorPairCandidate` v2 | `researcherA\\|researcherB\\|workId` |
| `works.jsonl` | `works` | `WorkRecord`, ALL-SOURCE (one per (source, work ID)) | workId, then the JSON text |
| `export-manifest.json` | | `jsonl-export-v1` (export `hadoop-jsonl-export/2`) | written last |

`works.jsonl` (added by P5-WO-P3-EXPORT) is the ALL-SOURCE works stream, the fourth exported file.
`selected-works.jsonl` keeps ONE winner per work ID, so for a cross-source work (a DBLP record and
an OpenAlex or Crossref record for the same DOI) only one side survives there and the other endpoint
is absent. A consumer that needs an endpoint lookup covering every source - entity-resolution's
`CandidateRecallTool --all-source-works` - reads `works.jsonl`. Consequence of the all-source
semantics: two or more lines of `works.jsonl` may share a `workId` (on the committed samples 158
lines against 86 winners); they are ordered by the SequenceFile key (the work ID) and then by the
JSON text, so the order is still deterministic. Every line is validated with `Contracts.read` like
the other streams, and one invalid value fails the whole export before anything is written.

Version decision for the added file (P5-WO-P3-EXPORT): the manifest SCHEMA stays `jsonl-export-v1`
and the exporter version is bumped to `hadoop-jsonl-export/2`. The manifest's field names, types and
meanings are unchanged; `files` gains one entry, appended last, and the three earlier entries keep
their order and content. A consumer that reads the three earlier files, or looks a file up in
`files` by name, is unaffected, which is why this is an additive change and not a schema break; the
output SET did change, which is what the bumped `exportVersion` records. An export made before this
change is recognisable by `exportVersion` `hadoop-jsonl-export/1` and by having three files.""")

rep("""pipeline run, also a local absolute path. So `export-manifest.json` and the three `.jsonl` files are""",
    """pipeline run, also a local absolute path. So `export-manifest.json` and the four `.jsonl` files are""")

rep("""hash). The manifest format is deliberately unchanged (entity-resolution fixtures and documented
hashes depend on it).""",
"""hash). The manifest FORMAT is deliberately unchanged (entity-resolution fixtures and documented
hashes depend on it): adding `works.jsonl` added one entry at the end of `files` and left the three
earlier files byte-identical and the three earlier `files` entries unchanged (pinned by
`Phase4JsonlExportSpec`, "works.jsonl is additive").""")

rep("""golden test (86 / 133 / 370 lines and key digests over the committed samples, byte-identical twice,
manifest checks, failure cases).""",
"""golden test (86 / 133 / 370 / 158 lines and key digests over the committed samples, byte-identical
twice, manifest checks, the all-source and additive checks for `works.jsonl`, failure cases).""")

rep("""selected-works.jsonl   86 lines  sha256=864958fb720ad124241be1f768c2ce4a4c6c22e96f936c236700acadcc4abc86
match-candidates.jsonl 133 lines sha256=7355cddd71a7fae6132aebdc9f007ebb767b5fc2851e25c3d6daa2273eca33b5
pair-candidates.jsonl  370 lines sha256=088fedd9a7be1c85eb9e4da329f45699190b393a9caf19a8eb211cb8f195fdf7
```""",
"""selected-works.jsonl   86 lines  sha256=864958fb720ad124241be1f768c2ce4a4c6c22e96f936c236700acadcc4abc86
match-candidates.jsonl 133 lines sha256=7355cddd71a7fae6132aebdc9f007ebb767b5fc2851e25c3d6daa2273eca33b5
pair-candidates.jsonl  370 lines sha256=088fedd9a7be1c85eb9e4da329f45699190b393a9caf19a8eb211cb8f195fdf7
```

That run predates `works.jsonl`; no sha256 for it is recorded here. Its line count on the committed
samples is 158 (harness run, `Phase4JsonlExportSpec`), and its path-independent key digest
(`workId|source` per line) is
`6f07e9489b94ee708ccb3755009be8dedc39f948f5a19b0133a790239a6ab70c`. The local sha256 of the file
comes from the Phase 5 pipeline run evidence, not from this module's tests.""")

io.open(p,"w",encoding="utf-8").write(s)
print("ok")
