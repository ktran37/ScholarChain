package org.scholarchain.adversarial.erpipeline

import org.scholarchain.entityresolution.review.Task
import org.scholarchain.entityresolution.run.ResolveOutput

/** P5-WO-12 fixtures for the round-15 cross-script guard (`er-resolve/7`, option b). All data is
  * TEST-ONLY synthetic and built from the documented `review-queue-v1` line format, independent of
  * the module's own fixtures. Nothing here is a label.
  */
object Erp15Kit {
  import ErpKit.*

  /** Two checksum-valid ORCID iDs (the ORCID documentation samples). */
  val O1 = "0000-0002-1825-0097"
  val O2 = "0000-0001-5109-3700"

  /** ORCID check digit (ISO 7064 11,2), computed here independently of the module. */
  def orcidCheck(base15: String): Char = {
    val total = base15.foldLeft(0)((t, c) => (t + (c - '0')) * 2)
    val r = (12 - total % 11) % 11
    if (r == 10) 'X' else ('0' + r).toChar
  }

  /** The first valid ORCID iD (from a fixed counter) whose check digit is X. */
  lazy val orcidWithX: String = {
    val base = Iterator
      .from(1)
      .map(i => f"0000000$i%08d")
      .find(b => orcidCheck(b) == 'X')
      .get
    s"${base.substring(0, 4)}-${base.substring(4, 8)}-${base.substring(8, 12)}-${base.substring(12)}X"
  }

  def withCheck(base15: String): String = {
    val b = base15.replace("-", "")
    s"${b.substring(0, 4)}-${b.substring(4, 8)}-${b.substring(8, 12)}-${b.substring(12)}${orcidCheck(b)}"
  }

  /** One mention side with every feature controllable. */
  def m(
      src: String,
      rec: String,
      pos: Int,
      name: String,
      doi: String,
      orcid: Option[String] = None,
      oa: Option[String] = None,
      authorCount: Int = 3,
      coauthors: Seq[String] = Nil,
      title: String = "A synthetic adversarial title",
      year: Int = 2020,
      venue: Option[String] = None,
      affiliations: Seq[String] = Nil
  ): ujson.Obj = {
    val o = mentionSide(
      src,
      rec,
      pos,
      name,
      s"doi:$doi",
      Some(doi),
      authorCount,
      orcid,
      coauthors,
      title,
      year
    )
    oa.foreach(x => o("sourceAuthorId") = x)
    venue.foreach(v => o("work")("venue") = v)
    if (affiliations.nonEmpty)
      o("affiliations") = ujson.Arr.from(affiliations.map(a => ujson.Str(a): ujson.Value))
    o
  }

  /** Low-score pair: different works, titles, years, venues, affiliations and coauthors, so the
    * name (and identifiers) are the only thing a decision can rest on.
    */
  def low(
      nameA: String,
      nameB: String,
      idx: Int,
      orcidA: Option[String] = None,
      orcidB: Option[String] = None,
      srcA: String = "DBLP",
      srcB: String = "OPENALEX",
      oaA: Option[String] = None,
      oaB: Option[String] = None
  ): (ujson.Obj, ujson.Obj) =
    (
      m(
        srcA,
        if (srcA == "OPENALEX") s"W65000$idx" else s"conf/k/A$idx",
        1,
        nameA,
        s"10.5555/ka$idx",
        orcidA,
        oaA,
        coauthors = Seq("1. P One", "2. P Two", "3. P Three"),
        title = "Quantum chromodynamics on a lattice",
        year = 1990,
        venue = Some("Phys Rev D"),
        affiliations = Seq("Dept of Physics, Univ A")
      ),
      m(
        srcB,
        s"W66000$idx",
        1,
        nameB,
        s"10.5555/kb$idx",
        orcidB,
        oaB,
        coauthors = Seq("1. Q One", "2. Q Two", "3. Q Three"),
        title = "Graph neural networks for logistics",
        year = 2022,
        venue = Some("ICML"),
        affiliations = Seq("Institute of Logistics, B")
      )
    )

  /** High-score pair: two DIFFERENT works with equal title, year, venue, affiliation and coauthors,
    * so only the name (and identifiers) can differ.
    */
  def hi(
      nameA: String,
      nameB: String,
      idx: Int,
      orcidA: Option[String] = None,
      orcidB: Option[String] = None,
      sameCoauthors: Boolean = true
  ): (ujson.Obj, ujson.Obj) = {
    val co = Seq("1. P One", "2. P Two", "3. P Three")
    val co2 = if (sameCoauthors) co else Seq("1. Q One", "2. Q Two", "3. Q Three")
    def one(
        src: String,
        rec: String,
        name: String,
        doi: String,
        orcid: Option[String],
        c: Seq[String]
    ) =
      m(
        src,
        rec,
        1,
        name,
        doi,
        orcid,
        coauthors = c,
        title = "Quantum chromodynamics on a lattice",
        year = 1990,
        venue = Some("Phys Rev D"),
        affiliations = Seq("Dept of Physics, Univ A")
      )
    (
      one("DBLP", s"journals/k/H$idx", nameA, s"10.4444/ha$idx", orcidA, co),
      one("OPENALEX", s"W77000$idx", nameB, s"10.4444/hb$idx", orcidB, co2)
    )
  }

  def rline(a: ujson.Obj, b: ujson.Obj): String = line(Task.RESEARCHER_IDENTITY, a, b)
  def rid(a: ujson.Obj, b: ujson.Obj): String = pairIdOf(Task.RESEARCHER_IDENTITY, a, b)

  /** Resolve one pair; returns its decision JSON. */
  def decide(a: ujson.Obj, b: ujson.Obj): ujson.Value =
    decisionFor(resolve(rline(a, b)), rid(a, b))

  def outcome(d: ujson.Value): String = d("outcome").str
  def guardFired(d: ujson.Value): Boolean = d.toString.contains("RI-GUARD-CROSS-SCRIPT")

  def queue(pairs: Seq[(ujson.Obj, ujson.Obj)]): String =
    pairs.map((a, b) => rline(a, b)).mkString("\n") + "\n"

  def silently[T](body: => T): T =
    Console.withErr(new java.io.ByteArrayOutputStream)(
      Console.withOut(new java.io.ByteArrayOutputStream)(body)
    )

  def counters(o: ResolveOutput): ujson.Value =
    ujson.read(o.manifestJson)("counters")("RESEARCHER_IDENTITY")
}
