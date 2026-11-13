package org.scholarchain.rag.embedding

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.Fixtures
import org.scholarchain.rag.Fixtures.*
import org.scholarchain.storage.api.{EmbeddingDocument, RenderError}

/** P8-WO-02 items 1 and 2: the five embedding templates, golden text per template, determinism, the
  * number policy (no collaboration metric in embedding text) and refusals.
  */
class EmbeddingTemplatesSpec extends FunSuite {

  private val w1019 = TimeWindow(2010, 2019)
  private val w1029 = TimeWindow(2010, 2029)

  private val alice = researcher(
    "Alice Moreau",
    w1019,
    topics = Seq("Graph neural networks", "Representation learning"),
    venues = Seq("NeurIPS"),
    institutions = Seq("Example University")
  )
  private val gnnCommunity =
    community(
      "gnn",
      "Alice Moreau",
      w1029,
      Seq("Chen Wei", "Alice Moreau"),
      Seq("Graph neural networks")
    )
  private val aliceToBao = path("a-b", "Alice Moreau", "Bao Tran", w1029)
  private val unnamedPath = path("a-b-ids", "Alice Moreau", "Bao Tran", w1029, None, named = false)
  private val molecules =
    paper("mp", "Message passing on molecular graphs", Some(2021), Some("NeurIPS"))
  private val queryOpt = topic(
    "qo",
    Seq("Query optimization", "Database systems"),
    institutions = Seq("Example University", "Institute of Data")
  )

  private val fixtures = Vector(alice, gnnCommunity, aliceToBao, unnamedPath, molecules, queryOpt)

  private def rendered(s: SemanticSummary): Rendering =
    EmbeddingTemplates.render(s).fold(e => fail(s"not rendered: ${e.detail}"), identity)

  test("every fixture is a valid semantic-summary-v1 record") {
    fixtures.foreach(s =>
      assertEquals(summon[Validator[SemanticSummary]].validate(s), Vector.empty)
    )
  }

  test("five templates with distinct IDs, version 1, and a declared source template") {
    assertEquals(
      EmbeddingTemplates.all.map(_.label),
      Vector(
        "embed-researcher-profile/1",
        "embed-collaboration-community/1",
        "embed-collaboration-path/1",
        "embed-representative-paper/1",
        "embed-topic-institution/1"
      )
    )
    assertEquals(EmbeddingTemplates.SourceTemplate.keySet, EmbeddingTemplates.all.toSet)
    assertEquals(EmbeddingTemplates.RuleVersion, "rag-embedding-templates/1")
  }

  // Golden texts. A failing golden means the wording changed: bump that template's version.
  private val goldens: Vector[(SemanticSummary, TemplateRef, String)] = Vector(
    (
      alice,
      EmbeddingTemplates.ResearcherProfile,
      "Researcher profile: Alice Moreau. Coauthorship window 2010-2019. Topics: Graph neural " +
        "networks; Representation learning. Venues: NeurIPS. Institutions: Example University."
    ),
    (
      gnnCommunity,
      EmbeddingTemplates.CollaborationCommunity,
      "Collaboration community including Alice Moreau, Chen Wei. Coauthorship window 2010-2029. " +
        "Topics: Graph neural networks."
    ),
    (
      aliceToBao,
      EmbeddingTemplates.CollaborationPath,
      "Collaboration path evidence between Alice Moreau and Bao Tran. Coauthorship window 2010-2029."
    ),
    (
      unnamedPath,
      EmbeddingTemplates.CollaborationPath,
      s"Collaboration path evidence between researcher ${researcherId("Alice Moreau")} and " +
        s"researcher ${researcherId("Bao Tran")}. Coauthorship window 2010-2029."
    ),
    (
      molecules,
      EmbeddingTemplates.RepresentativePaper,
      "Representative paper: \"Message passing on molecular graphs\". Published 2021. Venues: NeurIPS."
    ),
    (
      queryOpt,
      EmbeddingTemplates.TopicInstitution,
      "Topic summary: Query optimization. Related topics: Database systems. Institutions: Example " +
        "University; Institute of Data."
    )
  )

  goldens.foreach { (s, t, text) =>
    test(s"golden ${t.label}: ${text.take(48)}") {
      val r = rendered(s)
      assertEquals(r.document.text, text)
      assertEquals(r.template, t)
      assertEquals((r.document.templateId, r.document.templateVersion), (t.id, t.version))
      assertEquals(r.document.summaryId, s.summaryId)
      assertEquals(r.document.textHash, Hashing.textHash(text))
      assertEquals(EmbeddingDocument.problems(r.document, s), Vector.empty)
      assertEquals(TemplateRenderer.render(s), Right(r.document))
    }
  }

  test("golden on the real Phase 7 sample: one summary of each kind") {
    val byKind = Fixtures.realSample.groupBy(_.kind).view.mapValues(_.head).toMap
    val texts = Vector(
      SummaryKind.RESEARCHER_PROFILE,
      SummaryKind.COMMUNITY,
      SummaryKind.COLLABORATION_PATH,
      SummaryKind.PAPER_OR_TOPIC
    ).map(k => rendered(byKind(k)).document.text)
    assertEquals(
      texts,
      Vector(
        "Researcher profile: Paolo Rech. Coauthorship window 2010-2029.",
        "Collaboration community including Bei Yu. Coauthorship window 2010-2029.",
        "Collaboration path evidence between Gaetano Borriello and Yao-Wen Chang. Coauthorship " +
          "window 1996-2009.",
        "Representative paper: \"ftd\". Published 1998. Venues: ACM/IEEE Design Automation " +
          "Conference (DAC)."
      )
    )
  }

  test("deterministic: the same summary, and its JSON round trip, render to the same document") {
    fixtures.foreach { s =>
      val a = rendered(s)
      val json = Contracts.write(s).toOption.get
      val b = rendered(Contracts.read[SemanticSummary](json).toOption.get)
      assertEquals(a, b)
      assertEquals(rendered(s), a)
    }
    val all1 = Fixtures.realSample.map(rendered(_).document)
    val all2 = Fixtures.realSample.reverse.map(rendered(_).document).reverse
    assertEquals(all1, all2)
  }

  test("real sample: all 368 render, by template, and every document is valid") {
    val docs = Fixtures.realSample.map(s => s -> rendered(s))
    assertEquals(docs.size, 368)
    assertEquals(
      docs.groupBy(_._2.template.label).view.mapValues(_.size).toMap,
      Map(
        "embed-researcher-profile/1" -> 207,
        "embed-collaboration-community/1" -> 66,
        "embed-collaboration-path/1" -> 9,
        "embed-representative-paper/1" -> 86
      )
    )
    docs.foreach((s, r) => assertEquals(EmbeddingDocument.problems(r.document, s), Vector.empty))
    // Pinned digest of every rendered text hash in file order: any wording change shows here.
    val digest = Hashing.textHash(docs.map(_._2.document.textHash).mkString("\n"))
    assertEquals(digest, RealSampleDigest)
  }

  private val RealSampleDigest =
    "sha256:58ba1e1b6900b54bd8bd4ec2ecf2aa8fc9e44ad3a03083c691cb4ef750916168"

  private val Boilerplate = Set(
    "Researcher",
    "profile",
    "Coauthorship",
    "window",
    "Collaboration",
    "community",
    "including",
    "path",
    "evidence",
    "between",
    "and",
    "researcher",
    "Representative",
    "paper",
    "Published",
    "Venues",
    "Topics",
    "Institutions",
    "Topic",
    "summary",
    "Related",
    "topics"
  )

  /** The text left after removing every stated value: only template wording may remain. */
  private def residue(s: SemanticSummary, r: Rendering): String = {
    val values = r.statedFacts
      .flatMap(k => s.facts.find(_.key == k))
      .map(f => EmbeddingTemplates.clean(f.value))
    values.sortBy(-_.length).foldLeft(r.document.text)((t, v) => t.replace(v, " "))
  }

  test("rendered only from facts: after removing stated values only template wording is left") {
    (fixtures ++ Fixtures.realSample).foreach { s =>
      val r = rendered(s)
      val left = residue(s, r)
      val words = left.split("[^A-Za-z0-9]+").filter(_.nonEmpty).toSet
      assert(
        words.subsetOf(Boilerplate),
        s"${s.summaryId}: unexpected words ${words -- Boilerplate}"
      )
    }
  }

  test("number policy: no INTEGER or DECIMAL fact is stated; only YEAR and WINDOW values") {
    (fixtures ++ Fixtures.realSample).foreach { s =>
      val r = rendered(s)
      val stated = r.statedFacts.flatMap(k => s.facts.find(_.key == k))
      assert(
        !stated.exists(f =>
          f.valueType == FactValueType.INTEGER || f.valueType == FactValueType.DECIMAL
        ),
        s.summaryId
      )
      // After removing stated values no digit remains: every digit came from a name, a year or a
      // window, never from a metric.
      assert(!residue(s, r).exists(_.isDigit), s"${s.summaryId}: ${r.document.text}")
      val metricKeys = s.facts
        .filter(f => f.valueType == FactValueType.INTEGER || f.valueType == FactValueType.DECIMAL)
        .map(_.key)
      assert(metricKeys.forall(r.withheldFacts.contains), s.summaryId)
    }
  }

  test("number policy: distinctive metric values never appear in the fixture texts") {
    val metrics = Vector(
      "7919",
      "104729",
      "7907",
      "3.1416",
      "4111",
      "6007",
      "5003",
      "8761",
      "1931",
      "2617",
      "1409",
      "3571",
      "2287",
      "9973"
    )
    fixtures.foreach(s => metrics.foreach(m => assert(!rendered(s).document.text.contains(m), m)))
    assertEquals(
      rendered(alice).withheldFacts,
      Vector(
        "averageCoauthorsPerPaper",
        "componentSize",
        "coreness",
        "distinctCoauthorCount",
        "maximumCoauthorsOnOnePaper",
        "publicationCount",
        "resolutionStatus",
        "weightedDegree"
      )
    )
    assertEquals(
      rendered(aliceToBao).withheldFacts,
      Vector(
        "depthBound",
        "distance",
        "hop1.firstYear",
        "hop1.jointPublicationCount",
        "hop1.lastYear",
        "hop1.toName",
        "status"
      )
    )
  }

  test("descriptors: suffix order, duplicates once, at most 16 per family, the rest withheld") {
    val many = (1 to 20).map(i => s"Topic $i")
    val s = researcher("Dana Kowalski", w1019, topics = many :+ "Topic 3")
    val r = rendered(s)
    assert(r.document.text.contains("Topics: Topic 1; Topic 2; Topic 3; Topic 4;"))
    assert(r.document.text.contains("Topic 16."))
    assert(!r.document.text.contains("Topic 17"))
    assert(r.withheldFacts.contains("topicName.17") && r.withheldFacts.contains("topicName.20"))
    assert(!r.withheldFacts.contains("topicName.21"), "a duplicate of a stated value is stated")
  }

  test("whitespace and control characters in a value become one space") {
    val s = researcher("Alice\n  Moreau\t", w1019)
    assertEquals(
      rendered(s).document.text,
      "Researcher profile: Alice Moreau. Coauthorship window 2010-2019."
    )
  }

  // P8-REPAIR-02 (P8-WO-03 finding 2, adversarial G7c). The source stays ASCII: every hostile
  // character is built from its code point (an editor can turn a unicode escape into the raw
  // character, which in source would itself be hostile).
  private def cp(points: Int*): String = points.map(_.toChar).mkString
  private val Nel = cp(0x0085)
  private val LineSep = cp(0x2028)
  private val ParaSep = cp(0x2029)
  private val Rlo = cp(0x202e)

  /** Characters that must never survive `clean`: C0, DEL, C1 (U+0080-U+009F, NEL included), the
    * Unicode line and paragraph separators, and the bidi controls.
    */
  private val Bidi: Vector[Char] =
    (Vector(0x061c, 0x200e, 0x200f) ++ (0x202a to 0x202e) ++ (0x2066 to 0x2069)).map(_.toChar)
  private def forbidden(c: Char): Boolean =
    Character.getType(c) == Character.CONTROL ||
      Character.getType(c) == Character.LINE_SEPARATOR ||
      Character.getType(c) == Character.PARAGRAPH_SEPARATOR || Bidi.contains(c)

  test("C1 controls (NEL), U+2028, U+2029 become one space; bidi controls are removed") {
    val s = researcher(s"Ann${Nel}Lee${LineSep}Line two${ParaSep}Para${Rlo}reversed", w1019)
    val text = rendered(s).document.text
    assertEquals(
      text,
      "Researcher profile: Ann Lee Line two Parareversed. Coauthorship window 2010-2019."
    )
    assert(!text.exists(forbidden), text)
  }

  test("clean: every C0, DEL, C1, line, paragraph and bidi control, alone or in runs") {
    val separators = ((0x00 to 0x1f) ++ (0x7f to 0x9f) ++ Vector(0x2028, 0x2029)).map(_.toChar)
    assertEquals(separators.size, 32 + 33 + 2)
    separators.foreach { c =>
      assertEquals(EmbeddingTemplates.clean(s"a${c}b"), "a b", f"U+${c.toInt}%04X")
      assertEquals(EmbeddingTemplates.clean(s"${c}a $c$c b$c"), "a b", f"U+${c.toInt}%04X")
    }
    Bidi.foreach { c =>
      assertEquals(EmbeddingTemplates.clean(s"a${c}b"), "ab", f"U+${c.toInt}%04X")
      assertEquals(EmbeddingTemplates.clean(s"a $c b$c"), "a b", f"U+${c.toInt}%04X")
    }
    // A value of nothing but such characters is blank, so a required fact is refused as input.
    assert(isInvalid(EmbeddingTemplates.render(researcher(s"$Nel$Rlo$LineSep", w1019))))
    // Kept: letters with diacritics, ordinary non-ASCII text and the zero-width joiner of
    // emoji and Indic scripts (it is not a bidi control and carries no line structure).
    val kept = "Bj" + cp(0xf6) + "rn " + cp(0xc7) + "elik " + cp(0x5f20, 0x4f1f) + " " + cp(
      0x0915,
      0x094d,
      0x200d,
      0x0937
    )
    assertEquals(EmbeddingTemplates.clean(kept), kept)
  }

  private def isInvalid(r: Either[RenderError, Rendering]): Boolean =
    r.left.exists(_.isInstanceOf[RenderError.InvalidInput])

  private def withFacts(s: SemanticSummary, facts: Vector[SummaryFact]): SemanticSummary =
    Fixtures.summary(
      s.kind,
      (s.templateId, s.templateVersion),
      s.window,
      s.subjectIds,
      facts,
      s.sourceEvidenceIds
    )

  test("refused as input: another Spark template version, an invalid summary, a null") {
    val v2 = Fixtures.summary(
      alice.kind,
      ("researcher-profile", 2),
      alice.window,
      alice.subjectIds,
      alice.facts,
      alice.sourceEvidenceIds
    )
    assert(isInvalid(EmbeddingTemplates.render(v2)))
    val badHash =
      alice.copy(provenance = alice.provenance.copy(textHash = Some(Hashing.textHash("x"))))
    assert(isInvalid(EmbeddingTemplates.render(badHash)))
    assert(isInvalid(EmbeddingTemplates.render(null)))
    assert(TemplateRenderer.render(null).isLeft)
  }

  test("refused as input: a missing or mistyped required fact, a window that disagrees") {
    val noName = withFacts(alice, alice.facts.filterNot(_.key == "displayName"))
    assert(isInvalid(EmbeddingTemplates.render(noName)))
    val intName = withFacts(
      alice,
      alice.facts.map(f => if (f.key == "displayName") int("displayName", 5) else f)
    )
    assert(isInvalid(EmbeddingTemplates.render(intName)))
    val otherWindow = withFacts(
      alice,
      alice.facts.map(f => if (f.key == "window") win(TimeWindow(1990, 1999)) else f)
    )
    assert(isInvalid(EmbeddingTemplates.render(otherWindow)))
    val noTopic = withFacts(queryOpt, queryOpt.facts.filterNot(_.key.startsWith("topicName")))
    assert(isInvalid(EmbeddingTemplates.render(noTopic)))
  }

  test("refused as input: PAPER_OR_TOPIC subjects that mix works and topics") {
    val mixed = Fixtures.summary(
      SummaryKind.PAPER_OR_TOPIC,
      ("paper-or-topic", 1),
      None,
      Vector(workId("m"), topicId("m")),
      Vector(text("title", "Mixed")),
      Vector(workId("m"), topicId("m"))
    )
    assert(isInvalid(EmbeddingTemplates.render(mixed)))
  }

  test("an over-long summary (renderedText above the core bound) is refused as input") {
    // A valid summary states every value in its own renderedText (at most 8,192 characters), and
    // the embedding text states a subset with shorter wording, so the embedding text stays within
    // EmbeddingDocument.MaxTextLength; an over-long summary is refused before rendering.
    val long = (1 to 16).map(i => s"T$i " + ("x" * 600))
    val s = researcher("Long Topics", w1019, topics = long)
    assert(s.renderedText.length > EmbeddingDocument.MaxTextLength)
    assert(isInvalid(EmbeddingTemplates.render(s)))
  }
}
