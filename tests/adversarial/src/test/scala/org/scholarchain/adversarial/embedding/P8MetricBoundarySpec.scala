package org.scholarchain.adversarial.embedding

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.context.{MetricPointers, SemanticContext}
import org.scholarchain.rag.embedding.TemplateRenderer
import org.scholarchain.storage.api.*
import org.scholarchain.storage.api.schema.*
import org.scholarchain.storage.load.*

import P8Kit.*

/** P8-WO-03 gate property 5: exact counts, shortest paths, components and bridge metrics never come
  * from the semantic layer. Checked on real loader output (rag renderer and embedder in storage's
  * loader, the real Phase 7 sample):
  *   - the embedded text and the vector metadata carry no INTEGER or DECIMAL fact value;
  *   - the semantic-context JSON that rag builds from the loader's vectors carries numbers only in
  *     its ranking fields, no metric value in any string, and every INTEGER/DECIMAL fact of a hit
  *     is a withheld fact with a `fetchFrom` pointer;
  *   - each DynamoDB pointer names a real loader table with its real key attributes, and resolves
  *     to an item that the same load wrote.
  */
class P8MetricBoundarySpec extends FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private lazy val sample: (TestKit.Fakes, LoadReport) = loadedSample()
  private def f0 = sample._1

  private def textOf(s: SemanticSummary): String = TemplateRenderer.render(s).toOption.get.text

  private val Metric = Set(FactValueType.INTEGER, FactValueType.DECIMAL)
  private val Stated = Set(FactValueType.TEXT, FactValueType.YEAR, FactValueType.WINDOW)
  private val NumberToken = "[0-9]+(?:\\.[0-9]+)?".r

  /** Number tokens of `text` that no stated (TEXT, YEAR, WINDOW) value of `s` contains. */
  private def unexplainedNumbers(s: SemanticSummary, text: String): Vector[String] = {
    val stated = s.facts.filter(x => Stated.contains(x.valueType)).map(_.value)
    NumberToken.findAllIn(text).toVector.filterNot(t => stated.exists(_.contains(t)))
  }

  test(
    "G5a: the embedded text of all 368 vectors states no number that is not part of a stated name, title, year or window"
  ) {
    val f = f0
    val bad = vectors(f).flatMap { (_, v) =>
      val s = byId(str(v.metadata, "summaryId"))
      val text = SemanticContextDocument
        .read(objectAt(f, str(v.metadata, "textRef")))
        .toOption
        .get
        .document
        .text
      unexplainedNumbers(s, text).map(t => s"${v.key}: '$t' in '$text'")
    }
    assertEquals(bad, Vector.empty)
    val metricFacts = summaries.map(_.facts.count(x => Metric.contains(x.valueType))).sum
    println(
      provenance(
        "P8MetricBoundarySpec.G5a",
        s"vectors=368 metricFactsWithheld=$metricFacts unexplainedNumbers=0"
      )
    )
  }

  test(
    "G5b: vector metadata holds no metric: numbers only for window, year and template version; no key is a metric fact key"
  ) {
    val f = f0
    val allowedNum = Set("templateVersion", "windowStart", "windowEnd", "year")
    vectors(f).foreach { (_, v) =>
      val s = byId(str(v.metadata, "summaryId"))
      val metricKeys = s.facts.filter(x => Metric.contains(x.valueType)).map(_.key).toSet
      val nums = v.metadata.collect { case (k, MetadataValue.Num(_)) => k }.toSet
      assert(nums.subsetOf(allowedNum), s"${v.key}: ${nums -- allowedNum}")
      assert(
        v.metadata.keySet.intersect(metricKeys).isEmpty,
        s"${v.key}: ${v.metadata.keySet.intersect(metricKeys)}"
      )
      val metricValues = s.facts.filter(x => Metric.contains(x.valueType)).map(_.value).toSet
      v.metadata.foreach {
        case (k, MetadataValue.Str(x)) => assert(!metricValues.contains(x), s"${v.key} $k=$x")
        case _                         => ()
      }
    }
  }

  /** The semantic contexts rag builds for every summary's own text over all five indexes. */
  private lazy val contexts: Vector[(SemanticSummary, SemanticContext)] = {
    val r = retriever(f0)
    summaries.map(s =>
      s -> r
        .retrieveInRun(textOf(s), TestKit.RunId, VectorIndexes.ids, 8)
        .fold(e => fail(e), identity)
    )
  }

  test(
    "G5c: the semantic-context JSON built from the loader's vectors carries numbers only in ranking fields and no metric value in any string"
  ) {
    val allowedNumeric =
      Set("rank", "templateVersion", "retrievalDistance", "omittedHits", "omittedRejected")
    var hitsSeen = 0
    contexts.foreach { (q, ctx) =>
      assertEquals(ctx.rejected, Vector.empty, q.summaryId)
      val json = SemanticContext.write(ctx).fold(vs => fail(vs.mkString), identity)
      val tree = ujson.read(json)
      // every number in the JSON is one of the ranking/format fields
      def walk(v: ujson.Value, field: String): Unit = v match {
        case ujson.Obj(m)  => m.foreach((k, x) => walk(x, k))
        case ujson.Arr(xs) => xs.foreach(walk(_, field))
        case ujson.Num(_)  =>
          assert(allowedNumeric.contains(field), s"${q.summaryId}: number in '$field'")
        case _ => ()
      }
      walk(tree, "")
      tree("hits").arr.foreach { h =>
        hitsSeen += 1
        val s = byId(h("summaryId").str)
        val metricValues = s.facts.filter(x => Metric.contains(x.valueType)).map(_.value).toSet
        def strings(v: ujson.Value): Vector[String] = v match {
          case ujson.Obj(m)  => m.values.toVector.flatMap(strings)
          case ujson.Arr(xs) => xs.toVector.flatMap(strings)
          case ujson.Str(x)  => Vector(x)
          case _             => Vector.empty
        }
        strings(h).foreach(x =>
          assert(!metricValues.contains(x), s"${s.summaryId}: string '$x' is a metric value")
        )
        assertEquals(unexplainedNumbers(s, h("excerpt").str), Vector.empty, s.summaryId)
      }
    }
    assert(hitsSeen > 368, hitsSeen.toString)
    println(provenance("P8MetricBoundarySpec.G5c", s"contexts=${contexts.size} hits=$hitsSeen"))
  }

  test(
    "G5d: every INTEGER/DECIMAL fact of every hit is withheld and answered by a fetchFrom pointer to a graph or metric store"
  ) {
    val stores = Set(MetricPointers.DynamoDb, MetricPointers.Neptune, MetricPointers.GraphTables)
    contexts.foreach { (_, ctx) =>
      ctx.hits.foreach { h =>
        val s = byId(h.summaryId)
        val metricKeys = s.facts.filter(x => Metric.contains(x.valueType)).map(_.key)
        metricKeys.foreach { k =>
          assert(h.withheldFacts.contains(k), s"${h.summaryId}: $k not withheld")
          assert(h.fetchFrom.exists(_.answers.contains(k)), s"${h.summaryId}: $k has no pointer")
        }
        assert(h.fetchFrom.nonEmpty)
        assert(h.fetchFrom.forall(p => stores.contains(p.store)), h.fetchFrom.toString)
      }
    }
  }

  test(
    "G5e: every DynamoDB fetchFrom pointer names a storage loader table with its real key attributes and resolves to an item the same load wrote"
  ) {
    val f = f0
    var resolved, missing = 0
    val misses = Vector.newBuilder[String]
    val seen = scala.collection.mutable.HashSet.empty[(String, Map[String, String])]
    contexts.foreach { (_, ctx) =>
      ctx.hits.flatMap(_.fetchFrom).filter(_.store == MetricPointers.DynamoDb).foreach { p =>
        val t = Tables.loaderTable(p.table)
        assert(t.isDefined, s"${p.table} is not a loader table")
        val schema = t.get
        assertEquals(
          p.keys.keySet,
          Set(schema.partitionKey.name) ++ schema.sortKey.map(_.name),
          p.toString
        )
        if (seen.add((p.table, p.keys))) {
          val key = ItemKey(
            schema.partitionKey.name -> AttributeValue.S(p.keys(schema.partitionKey.name)),
            schema.sortKey.map(k => k.name -> AttributeValue.S(p.keys(k.name)))
          )
          f.tables.get(TestKit.physical(schema), key).fold(e => fail(e.message), identity) match {
            case Some(_) => resolved += 1
            case None    => missing += 1; misses += s"${p.table} ${p.keys}"
          }
        }
      }
    }
    val ms = misses.result()
    println(
      s"P8-WO-03 G5e DynamoDB pointers: distinct=${resolved + missing} resolved=$resolved missing=$missing"
    )
    ms.groupBy(_.takeWhile(_ != ' '))
      .foreach((t, xs) => println(s"P8-WO-03 G5e missing $t: ${xs.size}, e.g. ${xs.head}"))
    assert(resolved > 0)
    assertEquals(ms, Vector.empty)
  }

  test(
    "G5f: a withheld metric is fetched exactly from the metric store: publicationCount of each researcher profile equals the researcher-metrics record"
  ) {
    val f = f0
    val schema = Tables.loaderTable("researcher-metrics").get
    val profiles = summaries.filter(_.kind == SummaryKind.RESEARCHER_PROFILE)
    profiles.foreach { s =>
      val p = MetricPointers
        .forSummary(s, Vector.empty)
        .find(x => x.table == "researcher-metrics")
        .get
      val item = f.tables
        .get(
          TestKit.physical(schema),
          ItemKey(
            "researcherId" -> AttributeValue.S(p.keys("researcherId")),
            Some(Tables.RunKey -> AttributeValue.S(p.keys(Tables.RunKey)))
          )
        )
        .toOption
        .flatten
        .getOrElse(fail(s"${s.summaryId}: no researcher-metrics item for ${p.keys}"))
      val record = ujson.read(item.string("record").get)
      def find(v: ujson.Value, k: String): Vector[ujson.Value] = v match {
        case ujson.Obj(m)  => m.get(k).toVector ++ m.values.toVector.flatMap(find(_, k))
        case ujson.Arr(xs) => xs.toVector.flatMap(find(_, k))
        case _             => Vector.empty
      }
      val got = find(record, "publicationCount").map(x => BigDecimal(x.toString).toLong.toString)
      assert(
        got.contains(fact(s, "publicationCount")),
        s"${s.summaryId}: $got vs ${fact(s, "publicationCount")}"
      )
    }
    println(
      provenance(
        "P8MetricBoundarySpec.G5f",
        s"profiles=${profiles.size} publicationCount matched from researcher-metrics"
      )
    )
  }
}
