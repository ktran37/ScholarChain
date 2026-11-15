package org.scholarchain.rag.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.storage.api.GraphValue

/** Stage 2 on the real Phase 7 sample, and the fail-closed run-scoped reads it depends on. */
class ResearcherResolverSpec extends FunSuite {

  private val run = ActiveRun(RuntimeFixtures.Run, RuntimeFixtures.Snapshot)

  private def resolver(s: RuntimeFixtures.Sample = RuntimeFixtures.sample(withSemantic = false)) = {
    val store = new RunScopedStore(s.store, s.settings.tables)
    (
      new ResearcherResolver(
        new BoundedGraph(s.graph, 2000, () => System.nanoTime()),
        store,
        s.settings.limits
      ),
      store
    )
  }

  private def one(
      name: String,
      s: RuntimeFixtures.Sample = RuntimeFixtures.sample(withSemantic = false)
  ) =
    resolver(s)._1.resolve(Vector(name), run).toOption.get.head

  test(
    "a unique exact name resolves, with identifiers, status, affiliations and coauthor context"
  ) {
    val r = one("Randal E. Bryant")
    assertEquals(r.decision, NameDecision.RESOLVED)
    val f = r.resolved.get
    assertEquals(f.researcherId, "orcid:0000-0001-5024-6613")
    assertEquals((f.matchKind, f.matchScore, f.decision), ("EXACT", 1.0, "RESOLVED"))
    assertEquals(f.sourceIdentifiers, Vector("orcid:0000-0001-5024-6613"))
    assert(Set("LINKED", "UNLINKED").contains(f.resolutionStatus))
    assert(f.mentionCount >= 1 && f.canonicalLinkIds.nonEmpty)
    assert(f.topCoauthors.nonEmpty, f.toString)
    assertEquals(f.graphRunId, RuntimeFixtures.Run)
    assert(r.confidence.exists(c => c > 0.8 && c <= 1.0))
    // name forms fold to the stored normalizedName
    assertEquals(one("Bryant, Randal E.").decision, NameDecision.RESOLVED)
    assertEquals(one("RANDAL E BRYANT").decision, NameDecision.RESOLVED)
  }

  test("an ID resolves by ID; an unknown name or ID is NOT_FOUND") {
    assertEquals(one("orcid:0000-0001-5024-6613").resolved.map(_.matchKind), Some("ID"))
    assertEquals(one("Nobody Atall").decision, NameDecision.NOT_FOUND)
    assertEquals(one("orcid:0000-0002-1825-0097").decision, NameDecision.NOT_FOUND)
    assertEquals(one("!!!").decision, NameDecision.NOT_FOUND)
  }

  test("two researchers with the same name are AMBIGUOUS: both returned, none chosen") {
    val r = one("Ying Liu")
    assertEquals(r.decision, NameDecision.AMBIGUOUS)
    assertEquals(r.resolved, None)
    assertEquals(
      r.candidates.map(_.researcherId).toSet,
      Set("scid-v1:15a56ba15e31b6db44e9bc4129da99f7", "scid-v1:e44d1132b3f49a0824d1a7158418500c")
    )
    assert(r.candidates.forall(c => c.matchKind == "EXACT" && c.decision == "CANDIDATE"))
    assert(r.reason.contains("2 researchers match"))
    // context to tell them apart is present on each candidate
    assert(r.candidates.forall(c => c.mentionCount >= 0 && c.resolutionPolicyVersion.nonEmpty))
  }

  test("initials, surname only and partial matches never resolve silently") {
    assertEquals(one("Y. Liu").decision, NameDecision.AMBIGUOUS)
    val surname = one("Liu")
    assertEquals(surname.decision, NameDecision.AMBIGUOUS)
    assert(surname.candidates.forall(_.matchKind == "SURNAME_ONLY"))
    assert(surname.candidates.size >= 2)
    val partial = one("R. Bryant")
    assertEquals(partial.decision, NameDecision.AMBIGUOUS, partial.toString)
    assertEquals(
      partial.candidates.map(c => (c.researcherId, c.matchKind)),
      Vector(("orcid:0000-0001-5024-6613", "COMPATIBLE"))
    )
  }

  test("a stored status UNRESOLVED, or no run-scoped resolution record, is IDENTITY_UNCERTAIN") {
    assertEquals(one("T. Elkind").decision, NameDecision.IDENTITY_UNCERTAIN)
    val s = RuntimeFixtures.sample(withSemantic = false)
    val physical = s.settings.tables
      .of(org.scholarchain.storage.api.schema.Tables.loaderTable("researcher-resolution").get)
      .toOption
      .get
    s.store.tables(physical).filterInPlace((k, _) => k._1 != "orcid:0000-0001-5024-6613")
    val r = one("Randal E. Bryant", s)
    assertEquals(r.decision, NameDecision.IDENTITY_UNCERTAIN)
    assertEquals(r.candidates.head.resolutionStatus, "NO_RUN_SCOPED_RECORD")
  }

  test("a duplicate node added to the graph makes a resolved name ambiguous") {
    val s = RuntimeFixtures.sample(withSemantic = false)
    s.graph.addNode(
      "scid-v1:" + "a" * 32,
      "Researcher",
      "displayName" -> GraphValue.GString("Randal E. Bryant"),
      "normalizedName" -> GraphValue.GString("randal e bryant"),
      "identityConfidence" -> GraphValue.GDouble(0.0),
      "resolutionPolicyVersion" -> GraphValue.GString("researcher-identity-policy/2"),
      "runId" -> GraphValue.GString(RuntimeFixtures.Run)
    )
    val r = one("Randal E. Bryant", s)
    assertEquals(r.decision, NameDecision.AMBIGUOUS)
    assertEquals(r.candidates.size, 2)
  }

  test("run-scoped reads fail closed: other run, tampered hash, missing pointer") {
    val s = RuntimeFixtures.sample(withSemantic = false)
    val (_, store) = resolver(s)
    val rid = "orcid:0000-0001-5024-6613"
    assert(
      store
        .get[ResearcherResolution]("researcher-resolution", rid, None, run)
        .toOption
        .flatten
        .isDefined
    )
    // an item whose runId attribute is another run is not used
    val other = ActiveRun("run-" + "b" * 32, RuntimeFixtures.Snapshot)
    assertEquals(
      store.get[ResearcherResolution]("researcher-resolution", rid, None, other).toOption.flatten,
      None
    )
    val line = RuntimeFixtures.lines("researcher-resolution").find(_.contains(rid)).get
    s.store.loader(
      "researcher-resolution",
      rid,
      RuntimeFixtures.Run,
      line,
      RuntimeFixtures.Run,
      hash = Some(Hashing.textHash("tampered"))
    )
    assertEquals(
      store.get[ResearcherResolution]("researcher-resolution", rid, None, run).toOption.flatten,
      None
    )
    assert(store.faults.exists(_.contains("contentHash")), store.faults.toString)
    // an item stored under the active run whose record names another run is not used
    val foreign = line.replace(RuntimeFixtures.Run, other.runId)
    s.store.loader("researcher-resolution", rid, RuntimeFixtures.Run, foreign, RuntimeFixtures.Run)
    assertEquals(
      store.get[ResearcherResolution]("researcher-resolution", rid, None, run).toOption.flatten,
      None
    )
    assert(store.faults.exists(_.contains("another run")), store.faults.toString)
    val none = RuntimeFixtures.sample(withSemantic = false, activate = false)
    assert(
      new RunScopedStore(none.store, none.settings.tables)
        .activeRun()
        .left
        .exists(_.contains("no active run pointer"))
    )
  }

  test("batchGet retries unprocessed keys and reports them when they stay unprocessed") {
    val s = RuntimeFixtures.sample(withSemantic = false)
    val store = new RunScopedStore(s.store, s.settings.tables)
    val ids = RuntimeFixtures
      .lines("researcher-resolution")
      .take(5)
      .map(l => ujson.read(l)("researcherId").str)
    s.store.unprocessedOnce = 2
    assertEquals(
      store.batchGet[ResearcherResolution]("researcher-resolution", ids, None, run).map(_.size),
      Right(5)
    )
    s.store.unprocessedOnce = 1000
    assert(store.batchGet[ResearcherResolution]("researcher-resolution", ids, None, run).isLeft)
  }
}
