package org.scholarchain.entityresolution

import org.scholarchain.core.{DecisionEvidence, FeatureStatus, SourceType}
import org.scholarchain.entityresolution.features.*
import org.scholarchain.entityresolution.policy.PolicyLoader
import org.scholarchain.core.ResolutionTask

class FeaturesSpec extends munit.FunSuite {
  import Fixtures.*

  private val params = FeatureParams(
    yearWindow = 10,
    orderPenalty = 0.9,
    sourceReliability = Map("dblp" -> 0.9, "crossref" -> 0.9, "openalex" -> 0.8)
  )

  private def rf(a: model.MentionView, b: model.MentionView) =
    ResearcherFeatures.compute(a, b, params).map(e => e.feature -> e).toMap

  private def present(e: DecisionEvidence): Double = {
    assertEquals(e.status, FeatureStatus.PRESENT)
    e.value.get
  }

  test("feature set is versioned and names are fixed") {
    assertEquals(FeatureDefs.Version, "features/1")
    assertEquals(
      FeatureDefs.ResearcherFeatures.toSet,
      Set(
        "name.similarity",
        "name.exact",
        "name.initials",
        "author.order",
        "coauthor.overlap",
        "affiliation.compatibility",
        "external.ids",
        "title.similarity",
        "year.distance",
        "venue.similarity",
        "citation.neighbourhood",
        "source.reliability"
      )
    )
    assertEquals(
      FeatureDefs.WorkFeatures.toSet,
      Set(
        "title.similarity",
        "year.distance",
        "venue.similarity",
        "author.overlap",
        "author.count",
        "external.ids",
        "citation.neighbourhood",
        "source.reliability"
      )
    )
  }

  test("every defined feature is emitted exactly once, as PRESENT or MISSING") {
    val fs = ResearcherFeatures.compute(
      mention(),
      mention(source = SourceType.OPENALEX, recordId = "W1"),
      params
    )
    assertEquals(fs.map(_.feature).sorted, FeatureDefs.ResearcherFeatures.sorted)
    val w =
      WorkFeatures.compute(work(), work(source = SourceType.CROSSREF, recordId = "10.1/x"), params)
    assertEquals(w.map(_.feature).sorted, FeatureDefs.WorkFeatures.sorted)
  }

  test("missing evidence is MISSING with a reason and no value; it is never 0") {
    val a = mention(affiliations = Vector.empty, coauthors = Vector.empty)
    val b = mention(source = SourceType.OPENALEX, recordId = "W1", affiliations = Vector("MIT"))
    val f = rf(a, b)
    assertEquals(f("affiliation.compatibility").status, FeatureStatus.MISSING)
    assertEquals(f("affiliation.compatibility").value, None)
    assert(f("affiliation.compatibility").missingReason.exists(_.nonEmpty))
    assertEquals(f("citation.neighbourhood").status, FeatureStatus.MISSING)
    assertEquals(f("external.ids").status, FeatureStatus.MISSING)
  }

  test("name features: exact, initials, order variant, different") {
    val a = mention(name = "Alice Example")
    assertEquals(present(rf(a, mention(name = "Alice Example"))("name.exact")), 1.0)
    assertEquals(present(rf(a, mention(name = "Alice Example"))("name.similarity")), 1.0)
    // diacritics: same loose name, different exact name
    val m1 = mention(name = "José Núñez")
    val m2 = mention(name = "Jose Nunez")
    val f = rf(m1, m2)
    assertEquals(present(f("name.exact")), 0.0)
    assert(present(f("name.similarity")) > 0.99)
    // initials compatible, full given name vs initial
    val g = rf(mention(name = "Alice Example"), mention(name = "A. Example"))
    assert(present(g("name.initials")) > 0.0 && present(g("name.initials")) < 1.0)
    // different first initial
    assertEquals(
      present(rf(mention(name = "Alice Example"), mention(name = "Bob Example"))("name.initials")),
      0.0
    )
    // order variant is penalised, not equal to in-order
    val o = rf(mention(name = "Wang Wei"), mention(name = "Wei Wang"))
    assertEquals(present(o("name.similarity")), params.orderPenalty)
    // clearly different
    assert(
      present(
        rf(mention(name = "Alice Example"), mention(name = "Zed Quux"))("name.similarity")
      ) < 0.6
    )
  }

  test("name.initials is MISSING when a side has no given name") {
    val f = rf(mention(name = "Plato"), mention(name = "Plato"))
    assertEquals(f("name.initials").status, FeatureStatus.MISSING)
  }

  test("author order: same work compares one-based positions; different works are not comparable") {
    val a = mention(position = 2)
    val b = mention(source = SourceType.OPENALEX, recordId = "W1", position = 2)
    assertEquals(present(rf(a, b)("author.order")), 1.0)
    val c = mention(source = SourceType.OPENALEX, recordId = "W1", position = 3)
    assertEquals(present(rf(a, c)("author.order")), 0.0)
    val d = mention(recordId = "other", workKey = "doi:10.1000/other", position = 2)
    assertEquals(rf(a, d)("author.order").status, FeatureStatus.MISSING)
  }

  test(
    "H5: shared work is not independent evidence, so coauthor overlap, title, year, venue are MISSING"
  ) {
    val a = mention(coauthors = Vector("Bob Other", "Carol Third"))
    val b = mention(
      source = SourceType.OPENALEX,
      recordId = "W1",
      coauthors = Vector("Bob Other", "Carol Third")
    )
    val f = rf(a, b)
    for (n <- Seq("coauthor.overlap", "title.similarity", "year.distance", "venue.similarity"))
      assertEquals((n, f(n).status), (n, FeatureStatus.MISSING))
    assert(f("coauthor.overlap").missingReason.exists(_.toLowerCase.contains("same work")))
  }

  test("different works: coauthor overlap uses surname + first initial keys") {
    val a = mention(coauthors = Vector("Bob Other", "Carol Third"))
    val b = mention(
      recordId = "o",
      workKey = "doi:10.1000/o",
      coauthors = Vector("B. Other", "Dan Fourth")
    )
    val f = rf(a, b)
    // shared: bob/b other ; union: {b other, c third, d fourth}
    assertEqualsDouble(present(f("coauthor.overlap")), 1.0 / 3.0, 1e-6)
  }

  test("different works: year distance, venue and title use the policy window") {
    val a = mention(year = Some(2020), title = Some("Widgets in depth"), venue = Some("J. Widgets"))
    val b = mention(
      recordId = "o",
      workKey = "doi:10.1000/o",
      year = Some(2025),
      title = Some("Widgets in depth"),
      venue = Some("J Widgets")
    )
    val f = rf(a, b)
    assertEqualsDouble(present(f("year.distance")), 0.5, 1e-9) // 1 - 5/10
    assertEquals(present(f("title.similarity")), 1.0)
    assertEquals(present(f("venue.similarity")), 1.0)
    assertEquals(
      rf(a, b.copy(year = None))("year.distance").status,
      FeatureStatus.MISSING
    )
  }

  test("affiliations: best token overlap across the two lists") {
    val a = mention(affiliations = Vector("Carnegie Mellon University, Pittsburgh"))
    val b = mention(
      source = SourceType.OPENALEX,
      recordId = "W1",
      affiliations = Vector("Univ of Elsewhere", "Carnegie Mellon University")
    )
    assert(present(rf(a, b)("affiliation.compatibility")) >= 0.5)
  }

  test(
    "external ids feature: agreement is PRESENT 1.0, conflict is PRESENT 0.0, one-sided is MISSING"
  ) {
    val o1 = "0000-0002-1825-0097"
    val o2 = "0000-0001-5109-3700"
    val same = rf(
      mention(orcid = Some(o1)),
      mention(source = SourceType.OPENALEX, recordId = "W1", orcid = Some(o1))
    )
    assertEquals(present(same("external.ids")), 1.0)
    val diff = rf(
      mention(orcid = Some(o1)),
      mention(source = SourceType.OPENALEX, recordId = "W1", orcid = Some(o2))
    )
    assertEquals(present(diff("external.ids")), 0.0)
    val one = rf(mention(orcid = Some(o1)), mention(source = SourceType.OPENALEX, recordId = "W1"))
    assertEquals(one("external.ids").status, FeatureStatus.MISSING)
  }

  test("citation neighbourhood is computed only when both sides carry citation data") {
    val a = mention(
      recordId = "a",
      workKey = "doi:10.1000/a",
      cited = Some(Vector("doi:10.1/1", "doi:10.1/2"))
    )
    val b = mention(
      recordId = "b",
      workKey = "doi:10.1000/b",
      cited = Some(Vector("doi:10.1/2", "doi:10.1/3"))
    )
    assertEqualsDouble(present(rf(a, b)("citation.neighbourhood")), 1.0 / 3.0, 1e-6)
    assertEquals(
      rf(a, b.copy(citedWorkIds = None))("citation.neighbourhood").status,
      FeatureStatus.MISSING
    )
    // present-but-empty on both sides is not evidence either
    assertEquals(
      rf(a.copy(citedWorkIds = Some(Vector.empty)), b.copy(citedWorkIds = Some(Vector.empty)))(
        "citation.neighbourhood"
      ).status,
      FeatureStatus.MISSING
    )
  }

  test("source reliability uses the weaker source and is MISSING for an unknown source") {
    val a = mention()
    val b = mention(source = SourceType.OPENALEX, recordId = "W1")
    assertEqualsDouble(present(rf(a, b)("source.reliability")), 0.8, 1e-9)
    val c = mention(source = SourceType.S2ORC, recordId = "x")
    assertEquals(rf(a, c)("source.reliability").status, FeatureStatus.MISSING)
  }

  test("work features: title, year, venue, author overlap, author count") {
    val a = work(authors = Vector("Alice Example", "Bob Other"))
    val b = work(
      source = SourceType.CROSSREF,
      recordId = "10.1/x",
      title = "A Study of Widgets.",
      authors = Vector("A. Example", "Bob Other", "Carol Third")
    )
    val f = WorkFeatures.compute(a, b, params).map(e => e.feature -> e).toMap
    assertEquals(present(f("title.similarity")), 1.0)
    assertEquals(present(f("year.distance")), 1.0)
    assertEqualsDouble(present(f("author.overlap")), 2.0 / 3.0, 1e-6)
    assertEquals(present(f("author.count")), 0.0)
    assertEquals(f("external.ids").status, FeatureStatus.MISSING)
  }

  test("work features: weak repository URL agreement is PRESENT but below 1") {
    val a = work(repo = Vector("https://github.com/a/b"))
    val b = work(
      source = SourceType.CROSSREF,
      recordId = "10.1/x",
      repo = Vector("https://github.com/a/b.git")
    )
    val f = WorkFeatures.compute(a, b, params).map(e => e.feature -> e).toMap
    assert(present(f("external.ids")) < 1.0)
  }

  test("work with markup in the title compares equal to the plain title") {
    val a = work(title = "Bounds for <i>p</i>-adic numbers")
    val b =
      work(source = SourceType.CROSSREF, recordId = "10.1/x", title = "Bounds for p-adic numbers")
    val f = WorkFeatures.compute(a, b, params).map(e => e.feature -> e).toMap
    assertEquals(present(f("title.similarity")), 1.0)
  }

  test("params come from the policy file") {
    val p = PolicyLoader.load(ResolutionTask.RESEARCHER_IDENTITY).toOption.get
    val fp = FeatureParams.from(p.policy)
    assert(fp.sourceReliability.contains("dblp"))
  }

  test("an exact feature value is always finite and within [0, 1]") {
    val fs = ResearcherFeatures.compute(
      mention(name = "A", year = Some(1900)),
      mention(recordId = "o", workKey = "doi:10.1/o", name = "B", year = Some(2100)),
      params
    )
    fs.filter(_.status == FeatureStatus.PRESENT).foreach { e =>
      assert(e.value.get >= 0.0 && e.value.get <= 1.0 && !e.value.get.isNaN, e.toString)
    }
  }
}
