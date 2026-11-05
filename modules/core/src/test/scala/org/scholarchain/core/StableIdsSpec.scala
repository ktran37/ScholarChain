package org.scholarchain.core

import munit.FunSuite

import ViolationCode.*

/** Frozen stable-ID formulas. The golden values were computed with an independent Python
  * implementation of the documented formula (see `Hashing`), not with this module, so a drift in
  * either implementation fails here.
  */
class StableIdsSpec extends FunSuite with TestSupport {

  private val W = "dblp:conf/example/Example2024"
  private val A = "openalex:A123"
  // ORCID's documented example iD; its check digit 7 is verified by `orcid` below.
  private val B = "orcid:0000-0002-1825-0097"
  private val TextHash = "sha256:6778ec8c1d707ebe19e49d2dd60c679293691ba6358387044dd1409dce91d0be"

  // ---- hashing ---------------------------------------------------------------------------------

  test("hash32 is 32 lowercase hex characters and deterministic") {
    val h = Hashing.hash32("tag/v1", "a", "b")
    assertEquals(h.length, 32)
    assert(h.matches("[0-9a-f]{32}"), h)
    assertEquals(Hashing.hash32("tag/v1", "a", "b"), h)
  }

  test("hash32 length-prefixes every part so part boundaries cannot be forged") {
    assertNotEquals(Hashing.hash32("t", "ab", "c"), Hashing.hash32("t", "a", "bc"))
    assertNotEquals(Hashing.hash32("t", "", "x"), Hashing.hash32("t", "x", ""))
  }

  test("hash32 separates formulas by tag") {
    assertNotEquals(Hashing.hash32("a/v1", "x"), Hashing.hash32("b/v1", "x"))
  }

  test("textHash is sha256 with a prefix (known answer)") {
    assertEquals(Hashing.textHash("A bounded supporting excerpt."), TextHash)
  }

  // ---- work IDs --------------------------------------------------------------------------------

  test("work ID is namespace plus authoritative source ID") {
    assertEquals(ok(StableIds.workId("dblp", "conf/example/Example2024")), W)
  }

  test("work ID lowercases DOIs and percent-encodes characters outside the ID alphabet") {
    assertEquals(ok(StableIds.workId("doi", "10.1234/EXAMPLE")), "doi:10.1234/example")
    assertEquals(ok(StableIds.workId("doi", "10.1002/a,b")), "doi:10.1002/a%2Cb")
    assertEquals(ok(StableIds.workId("dblp", "a%b")), "dblp:a%25b")
  }

  test("work ID rejects a bad namespace and an empty or oversize source ID") {
    assertEquals(codeOf(StableIds.workId("DBLP", "x")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workId("", "x")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workId("a b", "x")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workId("dblp", "")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workId("dblp", "   ")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workId("dblp", "x" * 600)), MALFORMED_ID)
  }

  test("fallback work ID is a hash of normalized title, year, and first author key (golden)") {
    assertEquals(
      ok(StableIds.workIdFromTitle("a title", Some(2024), "smith j")),
      "scw-v1:a9683c1a31b12397580947017e967aa4"
    )
    assertEquals(
      ok(StableIds.workIdFromTitle("a title", None, "smith j")),
      "scw-v1:f00ecc14776b9967689d7d45ecbf2e33"
    )
    assertEquals(codeOf(StableIds.workIdFromTitle("", Some(2024), "smith j")), MALFORMED_ID)
  }

  // ---- researcher IDs --------------------------------------------------------------------------

  test("ORCID researcher ID validates the ISO 7064 mod 11-2 check digit") {
    assertEquals(ok(StableIds.orcidId("0000-0002-1825-0097")), B)
    // Synthetic iD whose check digit is X.
    assertEquals(ok(StableIds.orcidId("0000-0000-0000-001X")), "orcid:0000-0000-0000-001X")
    assertEquals(ok(StableIds.orcidId("0000-0000-0000-001x")), "orcid:0000-0000-0000-001X")
    assertEquals(codeOf(StableIds.orcidId("0000-0002-1825-0098")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.orcidId("0000000218250097")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.orcidId("0000-0002-1825-009")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.orcidId("")), MALFORMED_ID)
  }

  test("OpenAlex and Semantic Scholar researcher IDs accept only their own shapes") {
    assertEquals(ok(StableIds.openAlexResearcherId("A123")), A)
    assertEquals(codeOf(StableIds.openAlexResearcherId("W123")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.openAlexResearcherId("a123")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.openAlexResearcherId("123")), MALFORMED_ID)
    assertEquals(ok(StableIds.semanticScholarResearcherId("1741101")), "s2author:1741101")
    assertEquals(codeOf(StableIds.semanticScholarResearcherId("abc")), MALFORMED_ID)
  }

  test("ScholarChain identity ID is versioned and hashes the anchor key (golden)") {
    val m0 = ok(StableIds.mentionId(W, 0))
    assertEquals(ok(StableIds.identityId(m0)), "scid-v1:ddb5114d2dff694034fa90ae01a6d9e2")
    assertEquals(codeOf(StableIds.identityId("")), MALFORMED_ID)
  }

  test("author mention ID hashes work ID and ordinal (golden)") {
    assertEquals(ok(StableIds.mentionId(W, 0)), "am-v1:e3907d1510507de34b4425081a97c17c")
    assertEquals(ok(StableIds.mentionId(W, 1)), "am-v1:67b6447164b6248c71bda1c4fcbff566")
    assertEquals(codeOf(StableIds.mentionId(W, -1)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.mentionId("not a work id", 0)), MALFORMED_ID)
  }

  // ---- edge IDs --------------------------------------------------------------------------------

  private val Window = TimeWindow(2015, 2026)

  test("coauthor edge ID hashes canonical ordered IDs, graph window, and policy (golden)") {
    assertEquals(
      ok(StableIds.coauthorEdgeId(A, B, Window, "coauthor-v1")),
      "coedge-v1:0f6040a2acf3a29174aa85c7479aca13"
    )
  }

  test("coauthor edge ID is independent of argument order") {
    assertEquals(
      ok(StableIds.coauthorEdgeId(B, A, Window, "coauthor-v1")),
      ok(StableIds.coauthorEdgeId(A, B, Window, "coauthor-v1"))
    )
  }

  test("coauthor edge ID changes with the window and the policy version") {
    val base = ok(StableIds.coauthorEdgeId(A, B, Window, "coauthor-v1"))
    assertNotEquals(ok(StableIds.coauthorEdgeId(A, B, TimeWindow(2015, 2025), "coauthor-v1")), base)
    assertNotEquals(ok(StableIds.coauthorEdgeId(A, B, Window, "coauthor-v2")), base)
  }

  test("coauthor edge ID rejects a self pair and a malformed researcher ID") {
    assertEquals(codeOf(StableIds.coauthorEdgeId(A, A, Window, "coauthor-v1")), INVALID_PAIR_ORDER)
    assertEquals(codeOf(StableIds.coauthorEdgeId(A, "nope", Window, "coauthor-v1")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.coauthorEdgeId(A, B, Window, "")), MALFORMED_ID)
  }

  test("graph edge ID hashes type, endpoints, policy, and sorted source evidence (golden)") {
    assertEquals(
      ok(StableIds.graphEdgeId(GraphEdgeType.COAUTHORED_WITH, A, B, "graph-v1", Vector(W))),
      "ge-v1:7f3237ba28eaa563bfd2df6e977602b5"
    )
    assertEquals(
      ok(StableIds.graphEdgeId(GraphEdgeType.AUTHORED, A, W, "graph-v1", Vector(W))),
      "ge-v1:0bc81316939249de19ed7d7caa54852c"
    )
  }

  test("graph edge ID canonicalizes endpoints of undirected edge types only") {
    val fwd = ok(StableIds.graphEdgeId(GraphEdgeType.COAUTHORED_WITH, A, B, "graph-v1", Vector(W)))
    val rev = ok(StableIds.graphEdgeId(GraphEdgeType.COAUTHORED_WITH, B, A, "graph-v1", Vector(W)))
    assertEquals(fwd, rev)
    val dirFwd = ok(StableIds.graphEdgeId(GraphEdgeType.AUTHORED, A, W, "graph-v1", Vector(W)))
    val dirRev = ok(StableIds.graphEdgeId(GraphEdgeType.AUTHORED, W, A, "graph-v1", Vector(W)))
    assertNotEquals(dirFwd, dirRev)
  }

  test("graph edge ID ignores source-evidence order and duplicates but not content") {
    val w2 = "dblp:conf/example/Other2023"
    val one = ok(StableIds.graphEdgeId(GraphEdgeType.COAUTHORED_WITH, A, B, "g", Vector(W, w2)))
    val two = ok(StableIds.graphEdgeId(GraphEdgeType.COAUTHORED_WITH, A, B, "g", Vector(w2, W, W)))
    assertEquals(one, two)
    val other = ok(StableIds.graphEdgeId(GraphEdgeType.COAUTHORED_WITH, A, B, "g", Vector(W)))
    assertNotEquals(one, other)
  }

  test("graph edge ID changes with edge type and policy version") {
    val base = ok(StableIds.graphEdgeId(GraphEdgeType.AUTHORED, A, W, "graph-v1", Vector(W)))
    assertNotEquals(
      ok(StableIds.graphEdgeId(GraphEdgeType.DERIVED_FROM, A, W, "graph-v1", Vector(W))),
      base
    )
    assertNotEquals(
      ok(StableIds.graphEdgeId(GraphEdgeType.AUTHORED, A, W, "graph-v2", Vector(W))),
      base
    )
  }

  test("graph edge ID rejects an undirected self pair and empty endpoints") {
    assertEquals(
      codeOf(StableIds.graphEdgeId(GraphEdgeType.COAUTHORED_WITH, A, A, "g", Vector(W))),
      INVALID_PAIR_ORDER
    )
    assertEquals(
      codeOf(StableIds.graphEdgeId(GraphEdgeType.AUTHORED, "", W, "g", Vector(W))),
      MALFORMED_ID
    )
  }

  // ---- evidence, chunk, bundle, and run IDs ----------------------------------------------------

  test("evidence ID is ev-<type slug>-<hash> over type, dataset, record, snapshot, text hash") {
    assertEquals(
      ok(
        StableIds.evidenceId(
          EvidenceType.TEXT_CHUNK,
          SourceType.DBLP,
          "conf/example/Example2024",
          "2026-08-01",
          TextHash
        )
      ),
      "ev-text-chunk-23dd6d0f322777cd66536531914f0de2"
    )
  }

  test("evidence ID rejects a text hash that is not sha256-prefixed lowercase hex") {
    assertEquals(
      codeOf(StableIds.evidenceId(EvidenceType.TEXT_CHUNK, SourceType.DBLP, "r", "s", "md5:abc")),
      MALFORMED_ID
    )
    assertEquals(
      codeOf(StableIds.evidenceId(EvidenceType.TEXT_CHUNK, SourceType.DBLP, "", "s", TextHash)),
      MALFORMED_ID
    )
  }

  test("chunk or profile ID hashes entity, source version, document type, ordinal, text (golden)") {
    assertEquals(
      ok(StableIds.chunkId(W, "2026-08-01", "abstract", Some(0), TextHash)),
      "chunk-v1:9ccc9dfee23d792288b4b3ef0f01f469"
    )
    assertEquals(
      ok(StableIds.chunkId(W, "2026-08-01", "abstract", None, TextHash)),
      "chunk-v1:d79ba8b36c3d1792064fd3f2e5ff1966"
    )
    assertEquals(
      codeOf(StableIds.chunkId(W, "2026-08-01", "abstract", Some(-1), TextHash)),
      MALFORMED_ID
    )
  }

  test("bundle ID hashes the query ID and the sorted evidence IDs (golden)") {
    val ev = "ev-text-chunk-23dd6d0f322777cd66536531914f0de2"
    assertEquals(
      ok(StableIds.bundleId("qry-0123456789ABCDEFGHJKMNPQRS", Vector(ev))),
      "eb-2c55b730dd937e278c81953cc1c3781e"
    )
  }

  test("run ID is a timestamp-independent hash of the manifest key (golden)") {
    assertEquals(
      ok(StableIds.runId("DblpExtractJob", "git-abc1234", "sha256:aaaa", "sha256:bbbb", 1)),
      "run-085ea38cc16fcc8aa08f3268dfdf6c92"
    )
  }

  test("run ID differs per attempt and rejects empty manifest fields") {
    val first = ok(StableIds.runId("J", "c", "i", "f", 1))
    assertNotEquals(ok(StableIds.runId("J", "c", "i", "f", 2)), first)
    assertEquals(codeOf(StableIds.runId("J", "c", "i", "f", 0)), MALFORMED_ID)
    assertEquals(codeOf(StableIds.runId("", "c", "i", "f", 1)), MALFORMED_ID)
  }

  test("synthetic venue, institution, and topic IDs are versioned hashes (golden)") {
    assertEquals(
      ok(StableIds.syntheticEntityId(GraphNodeType.Venue, "example conference")),
      "venue-v1:746379fc8572fa505d56e5d71d63f106"
    )
    assertEquals(
      codeOf(StableIds.syntheticEntityId(GraphNodeType.Work, "example conference")),
      MALFORMED_ID
    )
  }

  // ---- format predicates -----------------------------------------------------------------------

  test("format predicates accept generated IDs and reject malformed ones") {
    assert(IdFormat.isWorkId(W))
    assert(IdFormat.isWorkId("doi:10.1234/example"))
    assert(!IdFormat.isWorkId("DBLP:x"))
    assert(!IdFormat.isWorkId("no-namespace"))
    assert(!IdFormat.isWorkId("dblp:has space"))
    assert(!IdFormat.isWorkId("dblp:bad%zz"))
    assert(!IdFormat.isWorkId("dblp:"))

    assert(IdFormat.isResearcherId(A))
    assert(IdFormat.isResearcherId(B))
    assert(IdFormat.isResearcherId("scid-v1:ddb5114d2dff694034fa90ae01a6d9e2"))
    assert(IdFormat.isResearcherId("s2author:1741101"))
    assert(!IdFormat.isResearcherId("orcid:0000-0002-1825-0098"))
    assert(!IdFormat.isResearcherId("scid-v1:XYZ"))
    assert(!IdFormat.isResearcherId("scid-v2:ddb5114d2dff694034fa90ae01a6d9e2"))
    assert(!IdFormat.isResearcherId("researcher-1"))
    assert(!IdFormat.isResearcherId(""))

    assert(IdFormat.isMentionId("am-v1:e3907d1510507de34b4425081a97c17c"))
    assert(!IdFormat.isMentionId("am-v1:E3907D1510507DE34B4425081A97C17C"))
    assert(IdFormat.isCoauthorEdgeId("coedge-v1:0f6040a2acf3a29174aa85c7479aca13"))
    assert(IdFormat.isGraphEdgeId("ge-v1:7f3237ba28eaa563bfd2df6e977602b5"))
    assert(IdFormat.isChunkId("chunk-v1:9ccc9dfee23d792288b4b3ef0f01f469"))
    assert(IdFormat.isRunId("run-085ea38cc16fcc8aa08f3268dfdf6c92"))
    assert(!IdFormat.isRunId("run-..."))
    assert(!IdFormat.isRunId("run-085ea38cc16fcc8aa08f3268dfdf6c9"))
    assert(IdFormat.isBundleId("eb-2c55b730dd937e278c81953cc1c3781e"))
  }

  test("README placeholder IDs are not stable IDs") {
    // The README wire examples use illustrative placeholders such as ev-work-33; stable evidence
    // IDs are hashes, so a placeholder is rejected.
    assert(!IdFormat.isEvidenceId("ev-work-33"))
    assert(!IdFormat.isEvidenceId("ev-metric-17"))
    assert(IdFormat.isEvidenceId("ev-text-chunk-23dd6d0f322777cd66536531914f0de2"))
    assert(IdFormat.isEvidenceId("ev-metric-record-23dd6d0f322777cd66536531914f0de2"))
  }

  test("query and claim IDs follow the documented token shapes") {
    assert(IdFormat.isQueryId("qry-0123456789ABCDEFGHJKMNPQRS"))
    assert(!IdFormat.isQueryId("qry-"))
    assert(!IdFormat.isQueryId("qry-01J..."))
    assert(IdFormat.isClaimId("claim-1"))
    assert(IdFormat.isClaimId("claim-12"))
    assert(!IdFormat.isClaimId("claim-0"))
    assert(!IdFormat.isClaimId("claim-01"))
    assert(!IdFormat.isClaimId("claim-"))
  }

  test("node ID format is checked per node type") {
    assert(IdFormat.isNodeId(GraphNodeType.Researcher, A))
    assert(!IdFormat.isNodeId(GraphNodeType.Researcher, W.replace("dblp", "Dblp")))
    assert(IdFormat.isNodeId(GraphNodeType.Work, W))
    assert(IdFormat.isNodeId(GraphNodeType.AuthorMention, "am-v1:e3907d1510507de34b4425081a97c17c"))
    assert(!IdFormat.isNodeId(GraphNodeType.AuthorMention, A))
    assert(IdFormat.isNodeId(GraphNodeType.TextChunk, "chunk-v1:9ccc9dfee23d792288b4b3ef0f01f469"))
    assert(IdFormat.isNodeId(GraphNodeType.Venue, "venue-v1:746379fc8572fa505d56e5d71d63f106"))
    assert(IdFormat.isNodeId(GraphNodeType.Institution, "ror:02mhbdp94"))
    assert(IdFormat.isNodeId(GraphNodeType.DatasetSnapshot, "snapshot:dblp@2026-08-01"))
    assert(!IdFormat.isNodeId(GraphNodeType.DatasetSnapshot, "dblp@2026-08-01"))
  }

  test("researcher ID inputs accept the documented URL prefixes") {
    assertEquals(ok(StableIds.orcidId("https://orcid.org/0000-0002-1825-0097")), B)
    assertEquals(ok(StableIds.openAlexResearcherId("https://openalex.org/A123")), A)
    assertEquals(codeOf(StableIds.orcidId(null)), MALFORMED_ID)
  }

  test("snapshot IDs are the dataset ID and the percent-encoded version") {
    assertEquals(
      ok(StableIds.snapshotId(SourceType.DBLP, "2026-08-01")),
      "snapshot:dblp@2026-08-01"
    )
    assertEquals(ok(StableIds.snapshotId(SourceType.S2ORC, "a b")), "snapshot:s2orc@a%20b")
    assertEquals(codeOf(StableIds.snapshotId(SourceType.DBLP, " ")), MALFORMED_ID)
    assert(
      IdFormat.isNodeId(
        GraphNodeType.DatasetSnapshot,
        ok(StableIds.snapshotId(SourceType.DBLP, "2026-08-01"))
      )
    )
  }

  test("every ID function is a pure function of its arguments (repeat calls agree)") {
    val first = (
      StableIds.coauthorEdgeId(A, B, Window, "p"),
      StableIds.runId("j", "c", "i", "f", 1),
      StableIds.graphEdgeId(GraphEdgeType.AUTHORED, A, W, "p", Vector(W))
    )
    val second = (
      StableIds.coauthorEdgeId(A, B, Window, "p"),
      StableIds.runId("j", "c", "i", "f", 1),
      StableIds.graphEdgeId(GraphEdgeType.AUTHORED, A, W, "p", Vector(W))
    )
    assertEquals(first, second)
  }

  test("any node ID format is accepted for a graph path and malformed ones are not") {
    assert(IdFormat.isAnyNodeId(A))
    assert(IdFormat.isAnyNodeId(W))
    assert(IdFormat.isAnyNodeId("am-v1:e3907d1510507de34b4425081a97c17c"))
    assert(!IdFormat.isAnyNodeId("x"))
    assert(!IdFormat.isAnyNodeId(""))
  }

  // ---- F2 / F18: one DOI canonicalizer, one OpenAlex URL rule ----------------------------------

  test("work ID: URL, percent-encoded, and plain forms of one DOI give one ID") {
    val plain = ok(StableIds.workId("doi", "10.1002/(sici)1097-4571"))
    assertEquals(plain, "doi:10.1002/(sici)1097-4571")
    assertEquals(ok(StableIds.workId("doi", "10.1002/%28sici%291097-4571")), plain)
    assertEquals(ok(StableIds.workId("doi", "10.1002/%28SICI%291097-4571")), plain)
    assertEquals(ok(StableIds.workId("doi", "https://doi.org/10.1002/%28sici%291097-4571")), plain)
    assertEquals(ok(StableIds.workId("doi", "http://dx.doi.org/10.1002/(SICI)1097-4571")), plain)
    assertEquals(ok(StableIds.workId("doi", "  HTTPS://DOI.ORG/10.1002/(sici)1097-4571  ")), plain)
  }

  test("work ID: a DOI is percent-decoded once, then encoded for the ID alphabet") {
    assertEquals(ok(StableIds.workId("doi", "10.1234/a%2Cb")), "doi:10.1234/a%2Cb")
    assertEquals(ok(StableIds.workId("doi", "10.1234/a,b")), "doi:10.1234/a%2Cb")
    // A second decoding must never happen: %2541 decodes once to %41, which is rejected.
    assertEquals(codeOf(StableIds.workId("doi", "10.1234/%2541")), MALFORMED_ID)
    assertEquals(codeOf(StableIds.workId("doi", "10.1234/a%25b")), MALFORMED_ID)
  }

  test("work ID: a DOI that is not of the shape 10.<4-9 digits>/<suffix> is rejected") {
    Seq(
      "11.1234/x",
      "10.123/x",
      "10.1234567890/x",
      "10.1234/",
      "10.1234",
      "x",
      "",
      "   ",
      "10.1234/a b",
      "10.1234/%zz",
      "10.1234/%ff",
      "10.1234/50%",
      "doi:doi:10.1234/x",
      "doi:",
      "doi:11.1234/x"
    ).foreach(d => assertEquals(codeOf(StableIds.workId("doi", d)), MALFORMED_ID, d))
    assertEquals(codeOf(StableIds.workId("doi", null)), MALFORMED_ID)
    assertEquals(ok(StableIds.workId("doi", "10.1234/x")), "doi:10.1234/x")
    assertEquals(ok(StableIds.workId("doi", "10.123456789/x")), "doi:10.123456789/x")
  }

  test(
    "work ID: doi:, bare, and doi.org URL forms of a real OpenAlex DOI give one ID (decision D1)"
  ) {
    // datasets/samples/openalex/openalex-works-sample.jsonl line 1, locations[0].id.
    val expected = "doi:10.1145/337292.337434"
    assertEquals(ok(StableIds.workId("doi", "doi:10.1145/337292.337434")), expected)
    assertEquals(ok(StableIds.workId("doi", "DOI:10.1145/337292.337434")), expected)
    assertEquals(ok(StableIds.workId("doi", "10.1145/337292.337434")), expected)
    assertEquals(ok(StableIds.workId("doi", "https://doi.org/10.1145/337292.337434")), expected)
    assertEquals(
      ok(StableIds.workId("doi", "doi:10.1145/337292.337434")),
      ok(StableIds.workId("doi", "https://doi.org/10.1145/337292.337434"))
    )
  }

  test("isWorkId stays strict: only the canonical doi:<bare doi> is a DOI work ID") {
    assert(IdFormat.isWorkId("doi:10.1145/337292.337434"))
    assert(!IdFormat.isWorkId("doi:doi:10.1145/337292.337434"))
    assert(!IdFormat.isWorkId("doi:DOI:10.1145/337292.337434"))
    assert(!IdFormat.isWorkId("doi:https://doi.org/10.1145/337292.337434"))
  }

  test("work ID: an upper-case or non-canonical DOI work ID is not a work ID") {
    assert(!IdFormat.isWorkId("doi:10.1234/EXAMPLE"))
    assert(!IdFormat.isWorkId("doi:10.1002/%28sici%29"))
    assert(!IdFormat.isWorkId("doi:11.1234/x"))
    assert(!IdFormat.isWorkId("doi:10.1234/"))
    assert(!IdFormat.isWorkId("doi:https://doi.org/10.1234/x"))
    assert(IdFormat.isWorkId("doi:10.1002/(sici)"))
    assert(IdFormat.isWorkId("doi:10.1234/a%2Cb"))
    assert(IdFormat.isWorkId("doi:10.1234/example"))
  }

  test("percent-encoding in a work ID must be canonical: only characters outside the alphabet") {
    assert(!IdFormat.isWorkId("dblp:a%41"))
    assert(!IdFormat.isWorkId("dblp:a%28"))
    assert(IdFormat.isWorkId("dblp:a%2C"))
    assert(IdFormat.isWorkId("dblp:a%25b"))
  }

  test("OpenAlex work IDs strip the openalex.org URL prefix like researcher IDs do") {
    assertEquals(ok(StableIds.workId("openalex", "https://openalex.org/W1")), "openalex:W1")
    assertEquals(ok(StableIds.workId("openalex", "http://openalex.org/W1")), "openalex:W1")
    assertEquals(ok(StableIds.workId("openalex", "W1")), "openalex:W1")
    assertEquals(codeOf(StableIds.workId("openalex", "https://openalex.org/A1")), MALFORMED_ID)
    assertEquals(ok(StableIds.openAlexResearcherId("http://openalex.org/A123")), A)
  }
}
