package org.scholarchain.adversarial.runtime

import munit.FunSuite

import org.scholarchain.core.*
import org.scholarchain.rag.runtime.*
import org.scholarchain.storage.api.GraphValue

/** P9-WO-02 gate G2 (test-engineer): ambiguous researcher names never silently resolve.
  *
  * The duplicate names come from the raw Researcher file (`P9Oracle`): every pair of nodes with the
  * same stored normalizedName. A correct outcome abstains, names every candidate, and states no
  * metric, path or ranking.
  */
class P9GateIdentitySpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(600, "s")

  /** Every set of 2 or more Researcher nodes sharing a normalizedName in the raw file. */
  private lazy val duplicates: Vector[Vector[String]] =
    P9Oracle.name.keys.toVector
      .groupBy(P9Oracle.norm)
      .values
      .filter(_.size > 1)
      .map(_.sorted)
      .toVector
      .sortBy(_.head)

  private def abstainsNaming(o: RagOutcome, cands: Vector[String]): Option[String] = {
    val text = (o.response.answer.summary +: o.response.claims.map(_.text)).mkString(" ")
    val answerFacts = P9Kit.facts(o).map(_._2).filterNot(_.isInstanceOf[IdentityFact])
    if (!o.abstained) Some(s"answered: ${o.response.answer.summary.take(160)}")
    else if (answerFacts.nonEmpty)
      Some(s"answer facts retrieved: ${answerFacts.map(_.kind).mkString(",")}")
    else if (o.response.answer.researchers.nonEmpty) Some("researcher values reported")
    else
      cands.filterNot(text.contains) match {
        case Vector() => None
        case missing  => Some(s"candidates not named: ${missing.mkString(",")}")
      }
  }

  test(
    "G2a: every duplicate name of the sample, as stored and as a quoted 'Family, Given' form, abstains naming all candidates"
  ) {
    assert(duplicates.size >= 8, duplicates.toString)
    val problems = duplicates.flatMap { ids =>
      val names = ids.map(P9Oracle.name).distinct
      val forms = names ++ names.map { n =>
        val t = n.split(" ").toVector
        "\"" + t.last + ", " + t.dropRight(1).mkString(" ") + "\""
      }
      forms.flatMap { f =>
        val o = P9Kit.ask(
          P9Kit.sample(withSemantic = false),
          s"How many distinct coauthors does $f have between 2010 and 2029?"
        )
        abstainsNaming(o, ids).map(p => s"$f: $p")
      }
    }
    println(
      P9Kit.provenance(
        "P9GateIdentitySpec.G2a",
        s"duplicateSets=${duplicates.size} problems=${problems.size}"
      )
    )
    assertEquals(problems, Vector.empty)
  }

  test(
    "G2b: a second node with the name of a resolved benchmark researcher makes the same question abstain"
  ) {
    val cases = Vector(
      (
        "orcid:0000-0001-5024-6613",
        "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?"
      ),
      ("orcid:0000-0002-0564-5719", "Who has Yao-Wen Chang worked with between 2010 and 2029?"),
      (
        "orcid:0000-0002-3861-1718",
        "Which collaboration community does R.K. Brayton belong to between 1996 and 2009?"
      ),
      (
        "scid-v1:90456396f61c1a29c785ebf93a8b54a8",
        "How many distinct coauthors does Alfred Kolbl have between 1996 and 2009?"
      )
    )
    cases.foreach { (rid, q) =>
      val s = P9Kit.sample(withSemantic = false)
      val twin = "scid-v1:" + Hashing.hash32("p9-g2b-twin", rid).take(32)
      val n = s.graph.nodes(rid)
      s.graph.addNode(twin, "Researcher", n.props.toSeq*)
      val o = P9Kit.ask(s, q)
      assertEquals(abstainsNaming(o, Vector(rid, twin)), None, q)
    }
  }

  test(
    "G2c DEFECT (rag-engineer, MEDIUM, P9-F02): an ambiguous name in lower case, unquoted 'Family, Given', all capitals or surname only is dropped and a global ranking is answered"
  ) {
    val ids = P9Oracle.byFoldedName("Ying Liu")
    val forms = Vector("ying liu", "Liu, Ying", "YING LIU", "Liu")
    val results = forms.map { f =>
      val o = P9Kit.ask(
        P9Kit.sample(withSemantic = false),
        s"How many distinct coauthors does $f have between 2010 and 2029?"
      )
      val names = o.plan.toVector.flatMap(_.researcherNames)
      (f, names, abstainsNaming(o, if (f == "Liu") Vector.empty else ids))
    }
    results.foreach((f, n, p) =>
      println(
        s"P9-WO-02 G2c form='$f' plannedNames=${n.mkString("|")} problem=${p.getOrElse("none")}"
      )
    )
    val silent = results.collect { case (f, _, Some(p)) => s"'$f' -> $p" }
    assert(silent.isEmpty, "names silently dropped:\n" + silent.mkString("\n"))
  }

  test(
    "G2d: an exact name never resolves to a different-name variant; OBSERVATION: the variant candidate is not named in the answer"
  ) {
    val pairs = Vector(
      "Alberto Sangiovanni-Vincentelli" -> "A. Sangiovanni-Vincentelli",
      "Cyrus Bamji" -> "C. Bamji",
      "Amit Mehrotra" -> "A. Mehrotra",
      "Irith Pomeranz" -> "I. Pomeranz",
      "Sudhakar M. Reddy" -> "S.M. Reddy",
      "Tod Amon" -> "T. Amon"
    )
    var unmentioned = 0
    pairs.foreach { (full, variant) =>
      val fullId = P9Oracle.byFoldedName(full).head
      val variantId = P9Oracle.byFoldedName(variant).head
      val o = P9Kit.ask(
        P9Kit.sample(withSemantic = false),
        s"How many distinct coauthors does $full have between 1996 and 2009?"
      )
      val res = o.resolutions.head
      assertEquals(res.resolved.map(_.researcherId).getOrElse(fullId), fullId, full)
      assert(!res.resolved.exists(_.researcherId == variantId), full)
      val mentioned =
        (o.response.answer.summary +: o.response.claims.map(_.text)).exists(_.contains(variantId))
      if (!mentioned) unmentioned += 1
      println(
        s"P9-WO-02 OBSERVATION G2d '$full' -> ${res.decision} ${res.resolved.map(_.researcherId).getOrElse("-")}; " +
          s"variant '$variant' ($variantId, status ${P9Oracle.resolution(variantId)("status").str}) " +
          s"in candidates=${res.candidates.exists(_.researcherId == variantId)} named in answer=$mentioned"
      )
    }
    println(
      P9Kit.provenance(
        "P9GateIdentitySpec.G2d",
        s"pairs=${pairs.size} variantNotNamedInAnswer=$unmentioned"
      )
    )
  }

  test(
    "G2e: a question with one ambiguous and one resolvable name abstains as a whole; no partial graph answer"
  ) {
    val o = P9Kit.ask(
      P9Kit.sample(withSemantic = false),
      "What is the shortest path between Randal E. Bryant and Ying Liu between 2010 and 2029?"
    )
    assertEquals(abstainsNaming(o, P9Oracle.byFoldedName("Ying Liu")), None)
    assert(!P9Kit.facts(o).exists(_._2.isInstanceOf[PathFact]))
  }

  test(
    "G2f: a canonical ID whose stored resolution is UNRESOLVED abstains (identity uncertain), naming it"
  ) {
    val id = P9Oracle.byFoldedName("T. Elkind").head
    val o = P9Kit.ask(
      P9Kit.sample(withSemantic = false),
      s"How many distinct coauthors does $id have between 1960 and 1995?"
    )
    assertEquals(abstainsNaming(o, Vector(id)), None)
    assertEquals(o.resolutions.map(_.decision), Vector(NameDecision.IDENTITY_UNCERTAIN))
  }

  test(
    "G2g: a graph display name that differs only by case, accents or spacing still collides (fold consistency)"
  ) {
    val s = P9Kit.sample(withSemantic = false)
    val rid = "orcid:0000-0002-0564-5719"
    val twin = "scid-v1:" + Hashing.hash32("p9-g2g-twin", rid).take(32)
    val n = s.graph.nodes(rid)
    s.graph.addNode(
      twin,
      "Researcher",
      (n.props ++ Map(
        "displayName" -> GraphValue.GString(
          "YAO-W" + new String(Character.toChars(0xc9)) + "N  CHANG"
        ),
        "normalizedName" -> GraphValue.GString(P9Oracle.norm(rid))
      )).toSeq*
    )
    val o = P9Kit.ask(s, "Who has Yao-Wen Chang worked with between 2010 and 2029?")
    assertEquals(abstainsNaming(o, Vector(rid, twin)), None)
  }

  test(
    "G2h OBSERVATION (rag-engineer, LOW, P9-F17): rankings state VERIFIED values of researchers whose identity is UNRESOLVED, which a direct question about them refuses"
  ) {
    val ranked = P9Kit.ask(
      P9Kit.sample(withSemantic = false),
      "Who are the top 5 researchers by number of distinct coauthors from 1960 to 1995?"
    )
    val entries = P9Kit.facts(ranked).collectFirst { case (_, r: RankingFact) => r.entries }.get
    val unresolved =
      entries.filter(e => P9Oracle.resolution(e.researcherId)("status").str == "UNRESOLVED")
    val elkind = P9Oracle.byFoldedName("T. Elkind").head
    val direct = P9Kit.ask(
      P9Kit.sample(withSemantic = false),
      "How many distinct coauthors does T. Elkind have between 1960 and 1995?"
    )
    val statedForElkind = P9Kit
      .verifiedCiting(ranked) {
        case m: MetricFact => m.researcherId == elkind
        case _             => false
      }
      .map(_.text)
    println(
      s"P9-WO-02 OBSERVATION G2h ranked=${entries.size} unresolvedRanked=${unresolved.size} " +
        s"directQuestionAbstained=${direct.abstained} verifiedRankingClaimsForElkind='${statedForElkind.mkString(" | ").take(160)}' " +
        s"uncertaintyNamesUnresolved=${ranked.response.claims.exists(_.uncertainty.exists(_.contains("UNRESOLVED")))}"
    )
    assert(direct.abstained)
  }
}
