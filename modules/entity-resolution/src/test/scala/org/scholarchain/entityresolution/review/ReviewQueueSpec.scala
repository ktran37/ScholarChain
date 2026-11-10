package org.scholarchain.entityresolution.review

import TestSupport.*

class TextNormSpec extends munit.FunSuite {
  test("fold removes diacritics and case") {
    assertEquals(TextNorm.tokens("Sünke Mehrgardt"), Vector("sunke", "mehrgardt"))
  }
  test("DBLP suffix is split and kept as a separate claim") {
    val n = NameKey.parse("Jiawei Liu 0006", dblp = true)
    assertEquals(n.dblpSuffix, Some("0006"))
    assertEquals(n.full, "jiawei liu")
    assertEquals(NameKey.parse("Jiawei Liu 0006", dblp = false).dblpSuffix, None)
  }
  test("name relations") {
    def r(a: String, b: String) = NameKey.relation(NameKey.parse(a, false), NameKey.parse(b, false))
    assertEquals(r("Walden C. Rhines", "walden c rhines"), NameRelation.EXACT)
    assertEquals(r("Buschmann Daniel", "Daniel Buschmann"), NameRelation.ORDER_VARIANT)
    assertEquals(r("W. Rhines", "Walden Rhines"), NameRelation.INITIALS_COMPATIBLE)
    assertEquals(r("Yu Zhang", "Yan Zhang"), NameRelation.SAME_SURNAME_INITIAL)
    assertEquals(r("Yu Zhang", "Wei Chen"), NameRelation.DIFFERENT)
    assertEquals(r("", "Wei Chen"), NameRelation.DIFFERENT)
  }
  test("CJK is detected; a spaceless CJK name is one token with no given-name split") {
    assert(TextNorm.hasCjk("王小明"))
    assert(!TextNorm.hasCjk("Wang Xiaoming"))
    val n = NameKey.parse("王小明", dblp = false)
    assertEquals(n.givenNames, Vector.empty[String])
    assertEquals(n.surname, "王小明")
  }
  test("Jaccard of empty titles is 0, not agreement") {
    assertEquals(TextNorm.jaccard("", ""), 0.0)
  }
}

class CsvSpec extends munit.FunSuite {
  test("quotes, commas, embedded newlines and BOM") {
    val rows = Vector(Vector("a", "b,c", "d\"e", "f\ng"))
    assertEquals(Csv.parse("﻿" + Csv.render(rows)), Right(rows))
  }
  test("CRLF records and an unquoted empty trailing field") {
    assertEquals(Csv.parse("a,b\r\nc,\r\n"), Right(Vector(Vector("a", "b"), Vector("c", ""))))
  }
  test("malformed quoting is an error") {
    assert(Csv.parse("a,\"b").isLeft)
    assert(Csv.parse("a,b\"c\"").isLeft)
    assert(Csv.parse("\"a\"x,b").isLeft)
  }
}

class SourceRecordsSpec extends munit.FunSuite {
  test("committed samples load with the inventoried counts") {
    val dblp = SourceRecords
      .loadDblp(
        root.resolve(QueueBuilder.DblpXml),
        root.resolve(QueueBuilder.DblpDtd),
        QueueBuilder.DblpXml
      )
      .toOption
      .get
    assertEquals(dblp.works.size, 76)
    assertEquals(dblp.works.flatMap(_.authors).size, 187)
    assertEquals(dblp.works.count(_.doi.isDefined), 64)
    assert(
      dblp.works.flatMap(_.authors).exists(_.rawName == "Sünke Mehrgardt"),
      "named entity must be resolved"
    )
    val cr = SourceRecords
      .loadCrossref(root.resolve(QueueBuilder.Crossref), QueueBuilder.Crossref)
      .toOption
      .get
    assertEquals(cr.works.size, 40)
    val oa = SourceRecords
      .loadOpenAlexWorks(root.resolve(QueueBuilder.OpenAlexWorks), QueueBuilder.OpenAlexWorks)
      .toOption
      .get
    assertEquals(oa.works.size, 40)
  }
  test("a wrong DTD hash is refused") {
    assert(SourceRecords.dblpEntityTable("not the dtd".getBytes("UTF-8")).isLeft)
  }
  test("synthetic ORCID records load as synthetic and have no valid DOI") {
    val p = root.resolve(QueueBuilder.OrcidDir + "/orcid-synthetic-9999-0000-0000-0019.xml")
    val r = SourceRecords.loadOrcidSynthetic(p, "x").toOption.get
    assert(r.works.nonEmpty && r.works.forall(_.synthetic))
    assert(r.works.forall(_.doi.isEmpty))
  }
}

class PairBuilderSpec extends munit.FunSuite {
  private val a1 = author(1, "Ana Silva", Some("0000-0002-1825-0097"))
  private val dblp = work(
    SourceKind.DBLP,
    "k1",
    Some("10.1/x"),
    "Graph methods for authors",
    Some(2020),
    Vector(a1, author(2, "Bo Chen"))
  )
  private val oa = work(
    SourceKind.OPENALEX,
    "W1",
    Some("10.1/x"),
    "Graph methods for authors",
    Some(2020),
    Vector(author(1, "Ana Silva", Some("0000-0002-1825-0097")), author(2, "Bo Chen"))
  )

  test("same DOI gives a canonical cross-source work pair and aligned mention pairs") {
    val ps = PairBuilder.build(Vector(oa, dblp), withSuggestions = false)
    val wp = ps.filter(_.task == Task.WORK_RESOLUTION)
    assertEquals(wp.size, 1)
    assert(wp.head.a.ref < wp.head.b.ref)
    assert(wp.head.categories.contains("CROSS_SOURCE_DUPLICATE"))
    assertEquals(ps.count(_.task == Task.RESEARCHER_IDENTITY), 2)
  }
  test("pair order does not depend on input order; ids are unique") {
    val x = PairBuilder.build(Vector(oa, dblp), false).map(_.pairId)
    val y = PairBuilder.build(Vector(dblp, oa), false).map(_.pairId)
    assertEquals(x, y)
    assertEquals(x.distinct.size, x.size)
  }
  test("differing ORCIDs at the same position are a conflict, kept as a question, never merged") {
    val other = oa.copy(authors =
      Vector(author(1, "Ana Silva", Some("0000-0001-5109-3700")), author(2, "Bo Chen"))
    )
    val p = PairBuilder.build(Vector(other, dblp), false).filter(_.task == Task.RESEARCHER_IDENTITY)
    val c = p.find(_.categories.contains("CONFLICTING_IDS")).get
    assert(c.categories.contains("HARD_NEGATIVE"))
    assertEquals(c.features("orcidRelation").str, "DIFFERENT")
  }
  test("same surname and initial in different works is a hard negative candidate") {
    val w2 = work(
      SourceKind.DBLP,
      "k2",
      Some("10.1/y"),
      "Other topic entirely",
      Some(2018),
      Vector(author(1, "Yu Zhang"), author(2, "Wei Lee"))
    )
    val w3 = work(
      SourceKind.DBLP,
      "k3",
      Some("10.1/z"),
      "Another subject",
      Some(2019),
      Vector(author(1, "Yan Zhang"))
    )
    val p = PairBuilder.build(Vector(w2, w3), false).filter(_.task == Task.RESEARCHER_IDENTITY)
    assertEquals(p.size, 1)
    assert(p.head.categories.contains("HARD_NEGATIVE") && p.head.categories.contains("COMMON_NAME"))
  }
  test("DBLP homonym suffix difference is tagged and not forced") {
    val w2 = work(
      SourceKind.DBLP,
      "k2",
      Some("10.1/y"),
      "Topic one",
      Some(2018),
      Vector(author(1, "Kang Liu 0017", dblp = true))
    )
    val w3 = work(
      SourceKind.DBLP,
      "k3",
      Some("10.1/z"),
      "Topic two",
      Some(2019),
      Vector(author(1, "Kang Liu", dblp = true))
    )
    val p = PairBuilder.build(Vector(w2, w3), false).filter(_.task == Task.RESEARCHER_IDENTITY).head
    assert(p.categories.contains("DBLP_HOMONYM_SUFFIX"))
  }
  test(
    "similar titles with different DOIs become work hard negatives or conflicts, with no label"
  ) {
    val w2 = work(
      SourceKind.DBLP,
      "k2",
      Some("10.1/y"),
      "Graph methods for authors part two",
      Some(2010),
      Vector.empty
    )
    val p = PairBuilder.build(Vector(dblp, w2), false).filter(_.task == Task.WORK_RESOLUTION)
    assertEquals(p.size, 1)
    assert(p.head.categories.contains("HARD_NEGATIVE"))
  }
  test("a missing DOI on one side with near-identical title and year is a near duplicate") {
    val noDoi = dblp.copy(recordId = "k9", doi = None, doiRaw = None)
    val p = PairBuilder.build(Vector(noDoi, oa), false).filter(_.task == Task.WORK_RESOLUTION)
    assert(p.head.categories.contains("NEAR_DUPLICATE_NO_SHARED_DOI"))
    assert(p.head.categories.contains("MISSING_DOI_ONE_SIDE"))
  }
  test("a CJK name is tagged CJK") {
    val w2 =
      work(SourceKind.DBLP, "k2", Some("10.1/y"), "T one", Some(2018), Vector(author(1, "王小明")))
    val w3 =
      work(SourceKind.OPENALEX, "W3", Some("10.1/y"), "T one", Some(2018), Vector(author(1, "王小明")))
    val p = PairBuilder.build(Vector(w2, w3), false).filter(_.task == Task.RESEARCHER_IDENTITY)
    assert(p.head.categories.contains("CJK"))
  }
  test("synthetic records never reach the counted pairs") {
    val syn = dblp.copy(source = SourceKind.ORCID_SYNTHETIC, recordId = "s1", synthetic = true)
    val ps = PairBuilder.build(Vector(syn, dblp), false)
    assert(ps.nonEmpty && ps.forall(_.synthetic))
  }
}

class CommittedSamplesQueueSpec extends munit.FunSuite {
  private lazy val out = samples
  private lazy val main = out.pairs.filterNot(_.synthetic)

  test("no duplicate pairs, canonical order, stable ids") {
    assertEquals(main.map(_.pairId).distinct.size, main.size)
    assert(main.forall(p => p.a.ref < p.b.ref))
    assert(main.forall(p => p.pairId == ReviewPair.idOf(p.task, p.a.ref, p.b.ref)))
  }
  test("queue is UNREVIEWED with empty label fields and no suggestions by default") {
    val lines = out.files("review-queue.jsonl").linesIterator.map(ujson.read(_)).toVector
    assert(lines.forall(o => o("state").str == "UNREVIEWED"))
    assert(
      lines.forall(o =>
        Seq("label", "reviewer", "reviewedAt", "adjudicationStatus").forall(f => o(f).str.isEmpty)
      )
    )
    assert(lines.forall(o => o("agentSuggestionUnreviewed") == ujson.Null))
  }
  test("suggestions, when requested, sit only in the marked unreviewed field") {
    val s = QueueBuilder.run(root, withSuggestions = true).toOption.get
    val o = ujson.read(s.files("review-queue.jsonl").linesIterator.next())
    assertEquals(o("agentSuggestionUnreviewed")("status").str, "UNREVIEWED_AGENT_SUGGESTION")
    assertEquals(o("label").str, "")
  }
  test("every side cites a source path and record id; paths exist") {
    main.foreach { p =>
      Seq(p.a, p.b).foreach { s =>
        assert(s.json("sourceRecordId").str.nonEmpty)
        assert(
          java.nio.file.Files.isRegularFile(root.resolve(s.json("sourcePath").str)),
          s.json("sourcePath").str
        )
      }
    }
  }
  test("synthetic ORCID inputs are listed as synthetic and excluded from the main queue") {
    assert(
      main.forall(p =>
        !p.a.json("source").str.contains("ORCID") && !p.b.json("source").str.contains("ORCID")
      )
    )
    val inputs = out.manifest("inputs").arr.filter(_.obj.contains("synthetic"))
    assertEquals(inputs.size, 3)
  }
  test("generation is deterministic") {
    val again = QueueBuilder.run(root, false).toOption.get
    assertEquals(again.files, out.files)
    assertEquals(ujson.write(again.manifest), ujson.write(out.manifest))
  }
  test("the queue reads back and the template contains only pair ids") {
    val entries = QueueIO.read(out.files("review-queue.jsonl")).toOption.get
    assertEquals(entries.size, main.size)
    val rows = Csv.parse(out.files("labels-template.csv")).toOption.get
    assertEquals(rows.head, LabelFile.Header)
    assert(rows.tail.forall(r => r.tail.forall(_.isEmpty)))
    assertEquals(rows.tail.size, main.size)
  }
  test("the counted pairs match the manifest and the CJK category is reported as zero") {
    val c = out.manifest("counts")
    assertEquals(c("mainQueueTotal").num.toInt, main.size)
    assertEquals(c("RESEARCHER_IDENTITY")("byCategory")("CJK").num.toInt, 0)
    assertEquals(
      c("RESEARCHER_IDENTITY")("distinctPairs").num.toInt + c("WORK_RESOLUTION")(
        "distinctPairs"
      ).num.toInt,
      main.size
    )
  }
  test("a tampered queue is rejected") {
    val line = out.files("review-queue.jsonl").linesIterator.next()
    val bad = ujson.read(line); bad("label") = "MATCH"
    assert(QueueIO.read(ujson.write(bad)).isLeft)
    val badId = ujson.read(line); badId("pairId") = "pair-00000000000000000000000000000000"
    assert(QueueIO.read(ujson.write(badId)).isLeft)
    assert(QueueIO.read(line + "\n" + line).isLeft)
  }
}
