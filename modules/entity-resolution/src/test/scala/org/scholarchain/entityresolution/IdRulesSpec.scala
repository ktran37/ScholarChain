package org.scholarchain.entityresolution

import org.scholarchain.core.{IdentifierKind, ResolutionTask}
import org.scholarchain.entityresolution.ids.*

class IdRulesSpec extends munit.FunSuite {
  import IdentifierKind.*

  private def set(xs: (IdentifierKind, String)*) = IdentifierSet.parse(xs)
  private val R = ResolutionTask.RESEARCHER_IDENTITY
  private val W = ResolutionTask.WORK

  test("rule set is versioned") {
    assertEquals(IdRules.Version, "id-rules/2")
  }

  test("equal ORCID in different spellings agrees; raw is preserved") {
    val a = set(ORCID -> "https://orcid.org/0000-0002-1825-0097")
    val b = set(ORCID -> "0000-0002-1825-0097")
    val c = IdRules.compare(R, a, b)
    assertEquals(c.verdict, IdVerdict.AGREE)
    assertEquals(c.agreements.map(_.kind), Vector(ORCID))
    assertEquals(a.valid.head.raw, "https://orcid.org/0000-0002-1825-0097")
  }

  test("two different ORCIDs are a CONFLICT, never an agreement") {
    val c = IdRules.compare(
      R,
      set(ORCID -> "0000-0002-1825-0097"),
      set(ORCID -> "0000-0001-5109-3700")
    )
    assertEquals(c.verdict, IdVerdict.CONFLICT)
    assertEquals(c.conflicts.map(_.kind), Vector(ORCID))
  }

  test("a conflict in one authoritative kind beats an agreement in another") {
    val c = IdRules.compare(
      R,
      set(ORCID -> "0000-0002-1825-0097", OPENALEX_AUTHOR -> "A1"),
      set(ORCID -> "0000-0002-1825-0097", OPENALEX_AUTHOR -> "A2")
    )
    assertEquals(c.verdict, IdVerdict.CONFLICT)
    assertEquals(c.agreements.map(_.kind), Vector(ORCID))
  }

  test("OpenAlex author IDs: equal agrees, different conflicts, leading zeros are kept") {
    assertEquals(
      IdRules.compare(R, set(OPENALEX_AUTHOR -> "A123"), set(OPENALEX_AUTHOR -> "A123")).verdict,
      IdVerdict.AGREE
    )
    assertEquals(
      IdRules.compare(R, set(OPENALEX_AUTHOR -> "A0123"), set(OPENALEX_AUTHOR -> "A123")).verdict,
      IdVerdict.CONFLICT
    )
  }

  test("an exact WORK identifier never proves researcher identity") {
    val a = set(DOI -> "10.1000/x1", ARXIV -> "2101.00001")
    val b = set(DOI -> "10.1000/x1", ARXIV -> "2101.00001")
    val c = IdRules.compare(R, a, b)
    assertEquals(c.verdict, IdVerdict.NONE)
    assertEquals(c.agreements, Vector.empty[IdAgreement])
  }

  test("a researcher identifier is not evidence for the WORK task") {
    val c =
      IdRules.compare(W, set(ORCID -> "0000-0002-1825-0097"), set(ORCID -> "0000-0002-1825-0097"))
    assertEquals(c.verdict, IdVerdict.NONE)
  }

  test("work DOI: spellings agree, different DOIs conflict") {
    assertEquals(
      IdRules
        .compare(W, set(DOI -> "https://doi.org/10.1000/ABC"), set(DOI -> "doi:10.1000/abc"))
        .verdict,
      IdVerdict.AGREE
    )
    assertEquals(
      IdRules.compare(W, set(DOI -> "10.1000/abc"), set(DOI -> "10.1000/abd")).verdict,
      IdVerdict.CONFLICT
    )
  }

  test(
    "a preprint DOI (10.48550/arXiv.*) differing from a publisher DOI is not an authoritative conflict"
  ) {
    val c = IdRules.compare(W, set(DOI -> "10.48550/arXiv.2101.00001"), set(DOI -> "10.1000/abc"))
    assertEquals(c.verdict, IdVerdict.NONE)
    assertEquals(c.conflicts, Vector.empty[IdConflict])
  }

  test("arXiv versions of one e-print agree; different e-prints conflict") {
    assertEquals(
      IdRules.compare(W, set(ARXIV -> "arXiv:2101.00001v1"), set(ARXIV -> "2101.00001v2")).verdict,
      IdVerdict.AGREE
    )
    assertEquals(
      IdRules.compare(W, set(ARXIV -> "2101.00001"), set(ARXIV -> "2101.00002")).verdict,
      IdVerdict.CONFLICT
    )
  }

  test("repository URL agreement is weak: never AGREE alone, never a conflict") {
    val c = IdRules.compare(
      W,
      set(REPOSITORY_URL -> "https://github.com/a/b"),
      set(REPOSITORY_URL -> "https://github.com/a/b.git")
    )
    assertEquals(c.verdict, IdVerdict.NONE)
    assertEquals(c.weakAgreements.map(_.kind), Vector(REPOSITORY_URL))
    val d = IdRules.compare(
      W,
      set(REPOSITORY_URL -> "https://github.com/a/b"),
      set(REPOSITORY_URL -> "https://github.com/a/c")
    )
    assertEquals((d.verdict, d.conflicts), (IdVerdict.NONE, Vector.empty[IdConflict]))
  }

  test("repository URL weak key: .git, trailing slash and www are equivalent for comparison only") {
    val k = IdRules.weakRepoKey("https://github.com/a/b")
    assertEquals(IdRules.weakRepoKey("https://github.com/a/b.git"), k)
    assertEquals(IdRules.weakRepoKey("https://github.com/a/b/"), k)
    assertEquals(IdRules.weakRepoKey("https://www.github.com/a/b"), k)
    assert(IdRules.weakRepoKey("https://github.com/a/B") != k, "path case is significant")
  }

  test("invalid identifiers are kept as invalid and never compared") {
    val a = set(ORCID -> "0000-0002-1825-0098")
    assertEquals(a.valid, Vector.empty)
    assertEquals(a.invalid.size, 1)
    val c = IdRules.compare(R, a, set(ORCID -> "0000-0002-1825-0097"))
    assertEquals(c.verdict, IdVerdict.NONE)
  }

  test(
    "a record that carries two different identifiers of one authoritative kind is self-inconsistent"
  ) {
    val a = set(ORCID -> "0000-0002-1825-0097", ORCID -> "0000-0001-5109-3700")
    assertEquals(a.selfConflictKinds, Vector(ORCID))
    val c = IdRules.compare(R, a, set(ORCID -> "0000-0002-1825-0097"))
    assertEquals(c.verdict, IdVerdict.CONFLICT)
    assert(c.conflicts.head.selfInconsistent)
  }

  test("only one side with an identifier gives no verdict (missing is not agreement)") {
    val c = IdRules.compare(R, set(ORCID -> "0000-0002-1825-0097"), IdentifierSet.empty)
    assertEquals(c.verdict, IdVerdict.NONE)
  }

  test("a Semantic Scholar paper ID and an OpenAlex work ID are separate kinds") {
    val sha = "a" * 40
    assertEquals(
      IdRules.compare(W, set(SEMANTIC_SCHOLAR_PAPER -> sha), set(OPENALEX_WORK -> "W1")).verdict,
      IdVerdict.NONE
    )
    assertEquals(
      IdRules
        .compare(
          W,
          set(SEMANTIC_SCHOLAR_PAPER -> sha),
          set(SEMANTIC_SCHOLAR_PAPER -> sha.toUpperCase)
        )
        .verdict,
      IdVerdict.AGREE
    )
  }
}
