package org.scholarchain.adversarial.embedding

import java.util.Locale

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.TestLoad
import org.scholarchain.rag.embedding.{EmbeddingTemplates, TemplateRenderer}
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.api.schema.VectorIndexes.*
import org.scholarchain.storage.load.*

import P8Kit.*

/** P8-WO-03 gate property 4: retrieval smoke through the REAL loader. rag's query path runs over
  * the vectors and documents storage's `RunLoader` wrote (rag renderer and embedder, real Phase 7
  * sample), with the neighbour expectations rag-engineer set on its test-only `TestLoad` mirror
  * (`modules/rag/src/test/.../Fakes.scala`), and metadata filters on researcherId, window and the
  * other filterable keys. A separate test compares the mirror with the loader, summary by summary
  * (routing, metadata, stored document bytes, vector values), and prints every difference.
  */
class P8RetrievalThroughLoaderSpec extends FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private lazy val sample: (TestKit.Fakes, LoadReport) = loadedSample()
  private def f0 = sample._1

  private def textOf(s: SemanticSummary): String = TemplateRenderer.render(s).toOption.get.text
  private def of(k: SummaryKind) = summaries.filter(_.kind == k)
  private def window(s: SemanticSummary) =
    MetadataFilter.And(
      Vector(eqNum("windowStart", s.window.get.startYear), eqNum("windowEnd", s.window.get.endYear))
    )

  private def recallAt(
      k: Int,
      index: String,
      queries: Vector[(String, Option[MetadataFilter], SemanticSummary => Boolean)]
  ): (Int, Int) = {
    val misses =
      queries.filterNot((q, flt, ok) => nearest(f0, index, q, k, flt).exists(x => ok(x._2)))
    misses.foreach((q, flt, _) =>
      println(
        s"P8-WO-03 SMOKE miss@$k $index [$q] top=${nearest(f0, index, q, 2, flt).map(x => s"${x._1.distance} ${x._2.summaryId}").mkString(" | ")}"
      )
    )
    (queries.size - misses.size, queries.size)
  }

  private def say(name: String, r: (Int, Int), k: Int = 1): Unit =
    println(s"P8-WO-03 SMOKE (real loader) $name recall@$k = ${r._1}/${r._2}")

  test("G4a: index counts of the loaded vectors are 207 / 66 / 86 / 9 / 0 (as rag's mirror)") {
    assertEquals(
      specs.map(_.id).zip(counts(f0)),
      Vector(
        ResearcherProfile -> 207,
        CollaborationCommunity -> 66,
        PaperAbstract -> 86,
        CollaborationPath -> 9,
        TopicInstitutionSummary -> 0
      )
    )
  }

  test("G4b: researcher by display name recall@1 = 1.0, and by name with a window filter = 1.0") {
    val names = of(SummaryKind.RESEARCHER_PROFILE).map(fact(_, "displayName")).distinct
    val byName = recallAt(
      1,
      ResearcherProfile,
      names.map(n => (s"Researcher profile: $n.", None, s => fact(s, "displayName") == n))
    )
    say("researcher-name", byName)
    assertEquals(byName._1, byName._2)
    val profiles = of(SummaryKind.RESEARCHER_PROFILE)
    val byWindow = recallAt(
      1,
      ResearcherProfile,
      profiles.map(p =>
        (
          s"Researcher profile: ${fact(p, "displayName")}.",
          Some(window(p)),
          s => fact(s, "displayName") == fact(p, "displayName") && s.window == p.window
        )
      )
    )
    say("researcher-name+window", byWindow)
    assertEquals((byWindow._1, byWindow._2), (207, 207))
  }

  test(
    "G4c: community by anchor and window, path by its own text = 1.0; paper title baselines 78 / 85 / 86 of 86 hold"
  ) {
    val comms = of(SummaryKind.COMMUNITY)
    val cr = recallAt(
      1,
      CollaborationCommunity,
      comms.map(c =>
        (
          s"Collaboration community including ${fact(c, "anchorName")}.",
          Some(window(c)),
          s => fact(s, "anchorName") == fact(c, "anchorName") && s.window == c.window
        )
      )
    )
    say("community-anchor+window", cr)
    assertEquals((cr._1, cr._2), (66, 66))
    val paths = of(SummaryKind.COLLABORATION_PATH)
    val pr = recallAt(
      1,
      CollaborationPath,
      paths.map(p => (textOf(p), None, s => s.summaryId == p.summaryId))
    )
    say("path-own-text", pr)
    assertEquals((pr._1, pr._2), (9, 9))
    val papers = of(SummaryKind.PAPER_OR_TOPIC)
    def norm(s: SemanticSummary) = (fact(s, "title").toLowerCase(Locale.ROOT).trim, fact(s, "year"))
    val exact = papers.map(p =>
      (
        s"Representative paper: \"${fact(p, "title")}\".",
        None,
        (s: SemanticSummary) => s.summaryId == p.summaryId
      )
    )
    val same = papers.map(p =>
      (
        s"Representative paper: \"${fact(p, "title")}\".",
        None,
        (s: SemanticSummary) => norm(s) == norm(p)
      )
    )
    val e1 = recallAt(1, PaperAbstract, exact)
    val s1 = recallAt(1, PaperAbstract, same)
    val e3 = recallAt(3, PaperAbstract, exact)
    say("paper-title(exact summary)", e1)
    say("paper-title(same title and year)", s1)
    say("paper-title(exact summary)", e3, 3)
    assert(e1._1 >= 78, e1.toString)
    assert(s1._1 >= 85, s1.toString)
    assertEquals(e3._1, 86)
  }

  test(
    "G4d: a researcherId filter returns exactly that researcher's profiles; window filters pick one window"
  ) {
    val profiles = of(SummaryKind.RESEARCHER_PROFILE)
    profiles.groupBy(_.subjectIds.head).foreach { (rid, own) =>
      val got =
        nearest(f0, ResearcherProfile, "Researcher profile", 10, Some(eqStr("researcherId", rid)))
      assertEquals(got.map(_._2.summaryId).toSet, own.map(_.summaryId).toSet, rid)
      own.foreach { p =>
        val w = nearest(
          f0,
          ResearcherProfile,
          "Researcher profile",
          10,
          Some(MetadataFilter.And(Vector(eqStr("researcherId", rid), window(p))))
        )
        assertEquals(w.map(_._2.summaryId), Vector(p.summaryId), rid)
      }
    }
    // windowStart >= 2010 only returns profiles of windows starting in or after 2010
    val late = nearest(
      f0,
      ResearcherProfile,
      "Researcher profile",
      300,
      Some(MetadataFilter.Gte("windowStart", 2010))
    )
    assertEquals(
      late.map(_._2.summaryId).toSet,
      profiles.filter(_.window.get.startYear >= 2010).map(_.summaryId).toSet
    )
  }

  test(
    "G4e: storage-only filterable keys (communityId, componentId, source, venueId, researcherIds, pathStatus) select exactly the expected vectors"
  ) {
    val profiles = of(SummaryKind.RESEARCHER_PROFILE)
    profiles.flatMap(_.sourceEvidenceIds.find(IdFormat.isCommunityId)).distinct.take(20).foreach {
      c =>
        val got =
          nearest(f0, ResearcherProfile, "Researcher profile", 300, Some(eqStr("communityId", c)))
        assertEquals(
          got.map(_._2.summaryId).toSet,
          profiles.filter(_.sourceEvidenceIds.contains(c)).map(_.summaryId).toSet,
          c
        )
    }
    profiles.flatMap(_.sourceEvidenceIds.find(IdFormat.isComponentId)).distinct.take(20).foreach {
      c =>
        val got =
          nearest(f0, ResearcherProfile, "Researcher profile", 300, Some(eqStr("componentId", c)))
        assertEquals(
          got.map(_._2.summaryId).toSet,
          profiles.filter(_.sourceEvidenceIds.contains(c)).map(_.summaryId).toSet,
          c
        )
    }
    val papers = of(SummaryKind.PAPER_OR_TOPIC)
    papers.map(fact(_, "source")).distinct.foreach { src =>
      val got = nearest(f0, PaperAbstract, "Representative paper", 100, Some(eqStr("source", src)))
      assertEquals(
        got.map(_._2.summaryId).toSet,
        papers.filter(fact(_, "source") == src).map(_.summaryId).toSet,
        src
      )
    }
    papers.flatMap(_.sourceEvidenceIds.find(IdFormat.isVenueId)).distinct.foreach { v =>
      val got = nearest(f0, PaperAbstract, "Representative paper", 100, Some(eqStr("venueId", v)))
      assertEquals(
        got.map(_._2.summaryId).toSet,
        papers
          .filter(_.sourceEvidenceIds.find(IdFormat.isVenueId).contains(v))
          .map(_.summaryId)
          .toSet,
        v
      )
    }
    val paths = of(SummaryKind.COLLABORATION_PATH)
    paths.foreach { p =>
      val a = fact(p, "sourceResearcherId")
      val got = nearest(
        f0,
        CollaborationPath,
        "Collaboration path evidence",
        20,
        Some(eqStr("researcherIds", a))
      )
      assert(got.map(_._2.summaryId).contains(p.summaryId), a)
      assert(
        got.forall(x =>
          Set(fact(x._2, "sourceResearcherId"), fact(x._2, "targetResearcherId")).contains(a)
        ),
        a
      )
    }
    paths.map(fact(_, "status")).distinct.foreach { st =>
      val got = nearest(
        f0,
        CollaborationPath,
        "Collaboration path evidence",
        20,
        Some(eqStr("pathStatus", st))
      )
      assertEquals(
        got.map(_._2.summaryId).toSet,
        paths.filter(fact(_, "status") == st).map(_.summaryId).toSet,
        st
      )
    }
  }

  test(
    "G4f: rag's SemanticRetriever over the loader's vectors: a name query with a researcherId filter returns that researcher first, admitted, with fetchFrom"
  ) {
    val r = retriever(f0)
    val p0 = of(SummaryKind.RESEARCHER_PROFILE).head
    val across = r.retrieveInRun(
      "Researcher profile",
      TestKit.RunId,
      VectorIndexes.ids,
      5,
      Some(eqStr("researcherId", p0.subjectIds.head))
    )
    println(
      "P8-WO-03 OBSERVATION G4f: one researcherId filter over all five indexes gives " +
        across.fold(e => s"Left($e)", c => s"Right(${c.hits.size} hits)") +
        " (researcherId is declared only on the researcher and community indexes)"
    )
    of(SummaryKind.RESEARCHER_PROFILE).take(40).foreach { p =>
      val ctx = r
        .retrieveInRun(
          s"Researcher profile: ${fact(p, "displayName")}.",
          TestKit.RunId,
          Vector(ResearcherProfile, CollaborationCommunity),
          5,
          Some(eqStr("researcherId", p.subjectIds.head))
        )
        .fold(e => fail(e), identity)
      assertEquals(ctx.rejected, Vector.empty)
      assert(
        ctx.hits.exists(h => h.indexId == ResearcherProfile && h.subjectIds == p.subjectIds),
        p.summaryId
      )
      assert(ctx.hits.forall(_.fetchFrom.nonEmpty))
    }
  }

  test(
    "G4g: rag's TestLoad mirror and storage's loader agree on routing, document bytes and vector values; metadata differences are printed"
  ) {
    val f = f0
    val tl = new TestLoad(local, TemplateRenderer)
    assertEquals(tl.load(summaries), 368)
    val storageOnly = scala.collection.mutable.Map.empty[String, Int].withDefaultValue(0)
    val ragOnly = scala.collection.mutable.Map.empty[String, Int].withDefaultValue(0)
    val differing = Vector.newBuilder[String]
    summaries.foreach { s =>
      val spec = VectorLoad.route(s, specs).get
      assertEquals(tl.route(s).map(_.id), Some(spec.id), s.summaryId)
      val key = VectorLoad.vectorKey(TestKit.RunId, s.summaryId)
      val v = f.vectors.get(physical(spec.id), Vector(key)).toOption.get.head
      val doc = TemplateRenderer.render(s).toOption.get
      val ragKey =
        S3Layout.semanticContext(tl.storage, spec.id, s.provenance.runId, s.summaryId).toOption.get
      val ragMd = tl.metadata(spec, s, ragKey.uri, doc)
      val stoMd = v.metadata
      (stoMd.keySet -- ragMd.keySet).foreach(k => storageOnly(k) += 1)
      (ragMd.keySet -- stoMd.keySet).foreach(k => ragOnly(k) += 1)
      ragMd.keySet.intersect(stoMd.keySet).foreach { k =>
        (ragMd(k), stoMd(k)) match {
          case (MetadataValue.Str(a), MetadataValue.Str(b)) if k == "textRef" =>
            // the buckets are each side's test configuration; the object key must agree
            if (
              a.stripPrefix("s3://")
                .dropWhile(_ != '/') != b.stripPrefix("s3://").dropWhile(_ != '/')
            )
              differing += s"${s.summaryId} textRef $a vs $b"
          case (a, b) if a != b => differing += s"${s.summaryId} $k rag=$a storage=$b"
          case _                => ()
        }
      }
      // the stored document bytes are the same
      val ragBytes = tl.objects.get(ragKey).toOption.get.bytes.toVector
      assertEquals(
        TestKit.bytes(objectAt(f, str(stoMd, "textRef"))).toVector,
        ragBytes,
        s.summaryId
      )
      // and the vector values
      assert(tl.index.get(spec.id, Vector(key)).toOption.get.head.data == v.data, s.summaryId)
    }
    val diff = differing.result()
    println(
      s"P8-WO-03 DRIFT TestLoad vs RunLoader: storage-only metadata keys ${storageOnly.toVector.sorted.map((k, n) => s"$k(x$n)").mkString(", ")}"
    )
    println(
      s"P8-WO-03 DRIFT TestLoad vs RunLoader: rag-only metadata keys ${ragOnly.toVector.sorted.map((k, n) => s"$k(x$n)").mkString(", ")}"
    )
    println(
      s"P8-WO-03 DRIFT TestLoad vs RunLoader: differing values ${diff.size}${diff.take(5).mkString(": ", "; ", "")}"
    )
    // the mirror may hold fewer keys, never other values or keys storage does not write
    assertEquals(ragOnly.toMap, Map.empty[String, Int])
    assertEquals(diff, Vector.empty)
    assert(EmbeddingTemplates.all.nonEmpty)
  }
}
