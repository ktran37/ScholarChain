import io,sys
p="modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala"
s=io.open(p,encoding="utf-8").read()
def rep(a,b):
    global s
    assert s.count(a)==1, (a, s.count(a))
    s=s.replace(a,b)

rep("""  * export streams `selected-works` (`WorkRecord`), `match-candidates` (`MatchCandidate`) and
  * `pair-candidates` (`CoauthorPairCandidate` v2), all `SequenceFile<Text, Text>`. Every value is
  * parsed through `Contracts.read`; one invalid value fails the export (nothing is skipped).""",
"""  * export streams `selected-works` (`WorkRecord`), `match-candidates` (`MatchCandidate`),
  * `pair-candidates` (`CoauthorPairCandidate` v2) and `works` (`WorkRecord`), all
  * `SequenceFile<Text, Text>`. Every value is parsed through `Contracts.read`; one invalid value
  * fails the export (nothing is skipped).
  *
  * `works` is the ALL-SOURCE stream: it holds one record per (source, work ID), so both sides of a
  * cross-source work (for example a DBLP and an OpenAlex record for the same DOI) are present.
  * `selected-works` keeps only the one winner per work ID, so a consumer that needs an endpoint
  * lookup covering every source (entity-resolution candidate-recall measurement) reads `works.jsonl`
  * and not `selected-works.jsonl`. Two lines of `works.jsonl` may therefore share a `workId`; they
  * are ordered by the SequenceFile key, then by the JSON text.""")

rep("""  * that fails, their path is reported): `selected-works.jsonl`, `match-candidates.jsonl`,
  * `pair-candidates.jsonl` and `export-manifest.json` (`jsonl-export-v1`, written last). Lines are""",
"""  * that fails, their path is reported): `selected-works.jsonl`, `match-candidates.jsonl`,
  * `pair-candidates.jsonl`, `works.jsonl` and `export-manifest.json` (`jsonl-export-v1`, written
  * last). Lines are""")

rep('''  val Version = "hadoop-jsonl-export/1"
  val ManifestSchema = "jsonl-export-v1"''',
'''  /** Bumped to /2 when `works.jsonl` was added (the output SET changed). The manifest SCHEMA stays
    * `jsonl-export-v1`: no field was added, removed or redefined, and the change is additive for a
    * consumer that reads the three older files or iterates `files` by name.
    */
  val Version = "hadoop-jsonl-export/2"
  val ManifestSchema = "jsonl-export-v1"''')

rep('''    Spec("pair-candidates.jsonl", Streams.PairCandidates, "CoauthorPairCandidate")
  )''',
'''    Spec("pair-candidates.jsonl", Streams.PairCandidates, "CoauthorPairCandidate"),
    // Appended last on purpose: the three files above keep their bytes and their manifest order.
    Spec("works.jsonl", Streams.Works, "WorkRecord")
  )''')

rep("    // Read and validate everything first; write only when all three streams are valid.",
    "    // Read and validate everything first; write only when every stream is valid.")
io.open(p,"w",encoding="utf-8").write(s)
print("ok")
