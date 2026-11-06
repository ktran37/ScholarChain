package org.scholarchain.hadoop

import org.scholarchain.core.*

/** Small ujson accessors. A JSON null is treated as absent. */
private[hadoop] object J {

  /** Parses one JSON text; any parse failure (uPickle wraps `ParseException` in a trace exception)
    * is a `Left` with a bounded message, never a thrown exception in a mapper.
    */
  def parsed(text: String): Either[String, ujson.Value] =
    try Right(ujson.read(text))
    catch {
      case scala.util.control.NonFatal(e) =>
        Left(RejectRecord.bound(Option(e.getCause).getOrElse(e).getMessage))
    }

  def get(v: ujson.Value, k: String): Option[ujson.Value] = v match {
    case o: ujson.Obj => o.value.get(k).filter(_ != ujson.Null)
    case _            => None
  }
  def at(v: ujson.Value, ks: String*): Option[ujson.Value] =
    ks.foldLeft(Option(v))((acc, k) => acc.flatMap(get(_, k)))
  def str(v: ujson.Value, ks: String*): Option[String] =
    at(v, ks*).collect { case ujson.Str(s) => s }
  def arr(v: ujson.Value, ks: String*): Vector[ujson.Value] =
    at(v, ks*).collect { case a: ujson.Arr => a.value.toVector }.getOrElse(Vector.empty)
  def int(v: ujson.Value, ks: String*): Option[Int] =
    at(v, ks*).collect { case ujson.Num(d) if d == d.floor && d.abs < 1e9 => d.toInt }
}

/** Shared builders for the entity records the normalisers emit. */
private[hadoop] object Entities {

  private val OpenAlexBase = "(?i)^https?://openalex\\.org/".r

  def bareOpenAlex(raw: String): String = OpenAlexBase.replaceFirstIn(raw.trim, "")

  /** Validates and emits an entity record into the shuffle. The `*_EMITTED` counter of the stream
    * is NOT counted here (`counter` is kept for the call sites' readability): the reducer counts it
    * once per distinct output record, after duplicate removal, so the counter equals the number of
    * output rows.
    */
  def emitEntity[T](
      ctx: Ctx,
      stream: String,
      id: String,
      rec: T,
      counter: ScholarChainCounters,
      offset: Long
  )(using ScholarPickler.ReadWriter[T], Validator[T]): Outcome =
    Contracts.write(rec) match {
      case Right(j) => Outcome.empty.emit(stream, id, j)
      case Left(vs) =>
        Outcome.empty
          .count(ScholarChainCounters.SCHEMA_FAILURE)
          .reject(ctx.reject(id, offset, ReasonCode.SchemaFailure, RejectRecord.detailOf(vs)))
    }

  /** An institution from an OpenAlex institution object (`id`, `display_name`, `ror`,
    * `country_code`). The ID is the normalised ROR when it is valid, otherwise `openalex:I...`. A
    * ROR that is not already in core form is kept as raw evidence (`ROR_RAW`); an invalid one as
    * `ROR_INVALID` evidence, and the ID falls back to OpenAlex.
    */
  def openAlexInstitution(ctx: Ctx, inst: ujson.Value, offset: Long, owner: String): Outcome = {
    val oaRaw = J.str(inst, "id").map(bareOpenAlex)
    val oaId = oaRaw.map("openalex:" + _).filter(IdFormat.isInstitutionId)
    val name = J.str(inst, "display_name").map(_.trim).getOrElse("")
    var out = Outcome.empty
    val rorRaw = J.str(inst, "ror").map(_.trim).filter(_.nonEmpty)
    val ror: Option[String] = rorRaw.flatMap { raw =>
      Ror.normalize(raw) match {
        case Right(n) =>
          if (!Ror.isCanonical(raw)) {
            out = out
              .count(ScholarChainCounters.ROR_NORMALIZED)
              .count(ScholarChainCounters.EVIDENCE_EMITTED)
              .emit(
                Streams.IdentifierEvidence,
                owner,
                ctx
                  .evidence(EvidenceLine.RorRaw, owner, raw, n, "ROR normalised to core form")
                  .toJson
              )
          }
          Some(n)
        case Left(why) =>
          out = out
            .count(ScholarChainCounters.ROR_INVALID)
            .count(ScholarChainCounters.EVIDENCE_EMITTED)
            .emit(
              Streams.IdentifierEvidence,
              owner,
              ctx.evidence(EvidenceLine.RorInvalid, owner, raw, "", why).toJson
            )
          None
      }
    }
    val id = ror.orElse(oaId)
    id match {
      case None =>
        out.reject(
          ctx.reject(
            owner,
            offset,
            ReasonCode.MissingId,
            "institution has no valid ROR or OpenAlex id"
          )
        )
      case Some(iid) =>
        if (name.isEmpty)
          out.reject(ctx.reject(owner, offset, ReasonCode.Other, s"institution $iid has no name"))
        else {
          val ext =
            oaRaw.filter(r => oaId.isDefined).map("openalex" -> _).toMap ++
              ror.map("ror" -> _.stripPrefix("ror:")).toMap
          val country = J.str(inst, "country_code").map(_.trim).filter(_.matches("^[A-Z]{2}$"))
          val rec = Institution(
            iid,
            name,
            TextNorm.fold(name),
            country,
            ext,
            ctx.prov(SchemaVersions.Institution, iid)
          )
          out ++ emitEntity(
            ctx,
            Streams.Institutions,
            iid,
            rec,
            ScholarChainCounters.INSTITUTIONS_EMITTED,
            offset
          )
        }
    }
  }

  /** The institution ID `openAlexInstitution` would emit for this object: the normalised ROR if
    * valid, else `openalex:I...`; `None` if neither is usable or the institution has no name (it
    * would be rejected, so a reference to it would dangle). Pure: no counters, no evidence.
    */
  def institutionIdOf(inst: ujson.Value): Option[String] = {
    val named = J.str(inst, "display_name").exists(_.trim.nonEmpty)
    val ror = J
      .str(inst, "ror")
      .map(_.trim)
      .filter(_.nonEmpty)
      .flatMap(r => Ror.normalize(r).toOption)
    val oa =
      J.str(inst, "id").map(bareOpenAlex).map("openalex:" + _).filter(IdFormat.isInstitutionId)
    Option.when(named)(ror.orElse(oa)).flatten
  }

  /** The topic ID `openAlexTopic` would emit for the topic object itself (id valid, label set). */
  def topicIdOf(t: ujson.Value): Option[String] =
    for {
      raw <- J.str(t, "id")
      _ <- J.str(t, "display_name").map(_.trim).filter(_.nonEmpty)
      id <- StableIds.openAlexTopicId(raw).toOption
    } yield id

  private def topicRec(
      ctx: Ctx,
      idRaw: Option[String],
      label: Option[String],
      parentRaw: Option[String],
      offset: Long
  ): Outcome =
    (idRaw, label.map(_.trim).filter(_.nonEmpty)) match {
      case (Some(raw), Some(lab)) =>
        StableIds.openAlexTopicId(raw) match {
          case Left(v) =>
            Outcome.empty.reject(ctx.reject(raw, offset, ReasonCode.BadId, v.toString))
          case Right(id) =>
            val parent = parentRaw.flatMap(p => StableIds.openAlexTopicId(p).toOption)
            val rec = Topic(
              id,
              lab,
              TextNorm.fold(lab),
              parent,
              Map("openalex" -> bareOpenAlex(raw)),
              ctx.prov(SchemaVersions.Topic, bareOpenAlex(raw))
            )
            emitEntity(ctx, Streams.Topics, id, rec, ScholarChainCounters.TOPICS_EMITTED, offset)
        }
      case _ => Outcome.empty
    }

  /** The topic and its domain > field > subfield chain from an OpenAlex topic object. */
  def openAlexTopic(ctx: Ctx, t: ujson.Value, offset: Long): Outcome = {
    def lvl(k: String): (Option[String], Option[String]) =
      (J.str(t, k, "id"), J.str(t, k, "display_name"))
    val (dId, dName) = lvl("domain")
    val (fId, fName) = lvl("field")
    val (sId, sName) = lvl("subfield")
    topicRec(ctx, dId, dName, None, offset) ++
      topicRec(ctx, fId, fName, dId, offset) ++
      topicRec(ctx, sId, sName, fId, offset) ++
      topicRec(ctx, J.str(t, "id"), J.str(t, "display_name"), sId.orElse(fId), offset)
  }

  /** A venue with a synthetic ID from its normalised name (sources without a venue identifier). */
  def syntheticVenue(ctx: Ctx, name: String, offset: Long): (Option[String], Outcome) = {
    val norm = TextNorm.fold(name)
    if (norm.isEmpty) (None, Outcome.empty)
    else
      StableIds.syntheticEntityId(GraphNodeType.Venue, norm) match {
        case Left(_)   => (None, Outcome.empty.count(ScholarChainCounters.VENUE_ID_INVALID))
        case Right(id) =>
          val rec = Venue(id, name.trim, norm, Map.empty, ctx.prov(SchemaVersions.Venue, id))
          (
            Some(id),
            emitEntity(ctx, Streams.Venues, id, rec, ScholarChainCounters.VENUES_EMITTED, offset)
          )
      }
  }
}

/** OpenAlex works (one JSON object per line). Source id: the bare `W...` id. */
final class OpenAlexWorksLogic {
  import Entities.*

  def map(ctx: Ctx, line: String, offset: Long): Outcome = {
    val base = Outcome.empty.count(ScholarChainCounters.INPUT_RECORDS)
    J.parsed(line) match {
      case Left(why) =>
        base.reject(ctx.reject("", offset, ReasonCode.JsonMalformed, why))
      case Right(w) =>
        J.str(w, "id").map(bareOpenAlex).filter(_.matches("^W[0-9]{1,15}$")) match {
          case None =>
            base
              .count(ScholarChainCounters.MISSING_KEY)
              .reject(ctx.reject("", offset, ReasonCode.MissingId, "no valid OpenAlex work id"))
          case Some(wid) =>
            base ++ fromWork(ctx, w, wid, offset, line.getBytes("UTF-8").length.toLong)
        }
    }
  }

  private def fromWork(
      ctx: Ctx,
      w: ujson.Value,
      wid: String,
      offset: Long,
      bytes: Long
  ): Outcome = {
    val authorships = J.arr(w, "authorships")
    val authors = authorships.map { a =>
      val name =
        J.str(a, "raw_author_name").orElse(J.str(a, "author", "display_name")).getOrElse("")
      val aff = (J.arr(a, "raw_affiliation_strings").collect { case ujson.Str(s) => s.trim } ++
        J.arr(a, "affiliations").flatMap(x => J.str(x, "raw_affiliation_string").map(_.trim)))
        .filter(_.nonEmpty)
        .distinct
      val oa = J.str(a, "author", "id").map(bareOpenAlex).filter(IdFormat.isBareOpenAlexAuthor)
      MentionIn(
        name,
        J.str(a, "author", "orcid"),
        oa.map("openalex" -> _).toMap,
        Option.when(aff.nonEmpty)(aff.mkString("; "))
      )
    }
    var out = Outcome.empty
    val venue = J.at(w, "primary_location", "source").flatMap { s =>
      val id = J.str(s, "id").map(bareOpenAlex).map("openalex:" + _).filter(IdFormat.isVenueId)
      val name = J.str(s, "display_name").map(_.trim).filter(_.nonEmpty)
      for { i <- id; n <- name } yield {
        val rec = Venue(
          i,
          n,
          TextNorm.fold(n),
          Map("openalex" -> bareOpenAlex(i.stripPrefix("openalex:"))),
          ctx.prov(SchemaVersions.Venue, i.stripPrefix("openalex:"))
        )
        out = out ++ emitEntity(
          ctx,
          Streams.Venues,
          i,
          rec,
          ScholarChainCounters.VENUES_EMITTED,
          offset
        )
        i
      }
    }
    val in = WorkIn(
      wid,
      "openalex",
      J.str(w, "title").orElse(J.str(w, "display_name")).getOrElse(""),
      J.int(w, "publication_year"),
      venue,
      J.str(w, "doi").orElse(J.str(w, "ids", "doi")),
      None,
      authors
    )
    val assembled = WorkAssembler.assemble(ctx, in, offset, bytes)
    out = out ++ assembled
    assembled.emissions.find(_.stream == Streams.Works).foreach { workEmission =>
      authorships.foreach(a =>
        J.arr(a, "institutions").foreach(i => out = out ++ openAlexInstitution(ctx, i, offset, wid))
      )
      val topics = J.arr(w, "topics")
      topics.foreach(t => out = out ++ openAlexTopic(ctx, t, offset))
      out = out ++ topicLinks(ctx, workEmission.key, wid, topics, offset)
    }
    out
  }

  /** One `WorkTopicLink` per distinct topic of the work (rank = zero-based position in the source
    * list, score as given when within [0, 1]). A topic without a valid ID or label is counted
    * `TOPIC_NO_ID` (no link, because the topic itself is not emitted); a repeated topic keeps the
    * first position and counts `DUPLICATE`; an out-of-range or non-finite score is dropped and
    * counted `SCORE_INVALID` (the link is kept without a score).
    */
  private def topicLinks(
      ctx: Ctx,
      workId: String,
      wid: String,
      topics: Vector[ujson.Value],
      offset: Long
  ): Outcome = {
    var out = Outcome.empty
    var seen = Set.empty[String]
    topics.zipWithIndex.foreach { (t, i) =>
      topicIdOf(t) match {
        case None                   => out = out.count(ScholarChainCounters.TOPIC_NO_ID)
        case Some(tid) if seen(tid) => out = out.count(ScholarChainCounters.DUPLICATE)
        case Some(tid)              =>
          seen += tid
          val raw = J.at(t, "score").collect { case ujson.Num(d) => d }
          val score = raw.filter(d => !d.isNaN && !d.isInfinite && d >= 0.0 && d <= 1.0)
          if (J.at(t, "score").isDefined && score.isEmpty)
            out = out.count(ScholarChainCounters.SCORE_INVALID)
          val link = WorkTopicLink(
            workId,
            tid,
            score,
            Some(i),
            ctx.prov(SchemaVersions.WorkTopicLink, wid, Map("rank" -> i.toLong))
          )
          out = out ++ emitEntity(
            ctx,
            Streams.WorkTopicLinks,
            s"$workId|$tid",
            link,
            ScholarChainCounters.WORK_TOPIC_LINKS_EMITTED,
            offset
          )
      }
    }
    out
  }
}

/** OpenAlex authors (enrichment). Institutions and topics (with their hierarchy) are emitted as
  * core `Institution` and `Topic` records, and each author as a core `AuthorEnrichment` (key
  * `(openalex, A<digits>)`). Rules (core `AuthorEnrichment` scaladoc, domain-engineer WO-04):
  *   - `displayName` is `display_name`, else `full_name`; neither: reject `BLANK_AUTHOR_NAME`
  *     (`NO_AUTHOR_NAME`), the author's institutions and topics are still emitted;
  *   - `nameAlternatives` = `display_name_alternatives`, trimmed, non-blank, distinct, source
  *     order;
  *   - `orcid` = bare canonical iD only when valid (`Orcid.classify`); an invalid one is kept as
  *     `invalid-orcid-evidence` and never enters the record;
  *   - institution IDs are the normalised ROR (else `openalex:I...`), distinct; an institution
  *     without a usable ID or name is dropped from the lists and counted `INSTITUTION_NO_ID`;
  *     `last_known_institutions: null` gives an empty vector;
  *   - `topicIds` = `topics[].id` via `StableIds.openAlexTopicId`, distinct, source order; a topic
  *     without a usable ID or label is dropped and counted `TOPIC_NO_ID`;
  *   - `affiliations` = one entry per institution, years merged, distinct, strictly ascending, kept
  *     to 1000..9999;
  *   - `worksCount`, `citedByCount` only when integral and not negative.
  */
final class OpenAlexAuthorsLogic {
  import Entities.*

  def map(ctx: Ctx, line: String, offset: Long): Outcome = {
    val base = Outcome.empty.count(ScholarChainCounters.INPUT_RECORDS)
    J.parsed(line) match {
      case Left(why) => base.reject(ctx.reject("", offset, ReasonCode.JsonMalformed, why))
      case Right(a)  =>
        J.str(a, "id").map(bareOpenAlex).filter(IdFormat.isBareOpenAlexAuthor) match {
          case None =>
            base
              .count(ScholarChainCounters.MISSING_KEY)
              .reject(ctx.reject("", offset, ReasonCode.MissingId, "no valid OpenAlex author id"))
          case Some(aid) =>
            var out = base
            val orcid: Option[String] = Orcid.classify(J.str(a, "orcid")) match {
              case OrcidStatus.Valid(c)   => Some(c)
              case OrcidStatus.Absent     => None
              case OrcidStatus.Invalid(r) =>
                out = out
                  .count(ScholarChainCounters.ORCID_INVALID)
                  .count(ScholarChainCounters.EVIDENCE_EMITTED)
                  .emit(
                    Streams.InvalidOrcid,
                    aid,
                    ctx
                      .evidence(
                        EvidenceLine.InvalidOrcid,
                        aid,
                        r,
                        "",
                        "invalid ORCID on OpenAlex author; never trusted"
                      )
                      .toJson
                  )
                None
            }
            val affInsts = J.arr(a, "affiliations")
            val lastKnown = J.arr(a, "last_known_institutions")
            (affInsts.flatMap(x => J.at(x, "institution")) ++ lastKnown).foreach(i =>
              out = out ++ openAlexInstitution(ctx, i, offset, aid)
            )
            val topics = J.arr(a, "topics")
            topics.foreach(t => out = out ++ openAlexTopic(ctx, t, offset))
            out ++ enrichment(ctx, a, aid, offset, orcid, affInsts, lastKnown, topics)
        }
    }
  }

  private def enrichment(
      ctx: Ctx,
      a: ujson.Value,
      aid: String,
      offset: Long,
      orcid: Option[String],
      affInsts: Vector[ujson.Value],
      lastKnown: Vector[ujson.Value],
      topics: Vector[ujson.Value]
  ): Outcome = {
    def nonBlank(s: Option[String]): Option[String] = s.map(_.trim).filter(_.nonEmpty)
    nonBlank(J.str(a, "display_name")).orElse(nonBlank(J.str(a, "full_name"))) match {
      case None =>
        Outcome.empty
          .count(ScholarChainCounters.NO_AUTHOR_NAME)
          .reject(
            ctx.reject(aid, offset, ReasonCode.BlankAuthorName, "author has no display_name")
          )
      case Some(name) =>
        var out = Outcome.empty
        def idOf(inst: ujson.Value): Option[String] = {
          val id = institutionIdOf(inst)
          if (id.isEmpty) out = out.count(ScholarChainCounters.INSTITUTION_NO_ID)
          id
        }
        val lastKnownIds = lastKnown.flatMap(idOf).distinct
        // one entry per institution, in order of first appearance; years merged
        val affs = affInsts
          .flatMap { x =>
            J.at(x, "institution").flatMap(idOf).map { iid =>
              val years = J
                .arr(x, "years")
                .collect { case ujson.Num(d) if d == d.floor && d >= 1000 && d <= 9999 => d.toInt }
              iid -> years
            }
          }
          .foldLeft(Vector.empty[(String, Set[Int])]) { case (acc, (iid, ys)) =>
            acc.indexWhere(_._1 == iid) match {
              case -1 => acc :+ (iid -> ys.toSet)
              case i  => acc.updated(i, iid -> (acc(i)._2 ++ ys))
            }
          }
          .map((iid, ys) => AuthorAffiliation(iid, ys.toVector.sorted))
        val topicIds = topics.flatMap { t =>
          val id = topicIdOf(t)
          if (id.isEmpty) out = out.count(ScholarChainCounters.TOPIC_NO_ID)
          id
        }.distinct
        def count(k: String): Option[Long] =
          J.at(a, k).collect { case ujson.Num(d) if d == d.floor && d >= 0 && d < 9e15 => d.toLong }
        val alternatives =
          J.arr(a, "display_name_alternatives")
            .collect { case ujson.Str(s) => s.trim }
            .filter(_.nonEmpty)
            .distinct
        val rec = AuthorEnrichment(
          SourceType.OPENALEX,
          aid,
          name,
          alternatives,
          orcid,
          lastKnownIds,
          topicIds,
          affs,
          count("works_count"),
          count("cited_by_count"),
          ctx.prov(
            SchemaVersions.AuthorEnrichment,
            aid,
            Map(
              "affiliations" -> affs.size.toLong,
              "topics" -> topicIds.size.toLong,
              "input_offset" -> offset
            )
          )
        )
        val emitted = emitEntity(
          ctx,
          Streams.Enrichment,
          aid,
          rec,
          ScholarChainCounters.AUTHOR_ENRICHMENT_EMITTED,
          offset
        )
        val okCount =
          if (emitted.rejects.isEmpty) Outcome.empty.count(ScholarChainCounters.ACCEPTED)
          else Outcome.empty
        out ++ emitted ++ okCount
    }
  }
}

/** Crossref works (one JSON object per line). Source id: the `DOI` as given. */
final class CrossrefWorksLogic {
  import Entities.*

  private def year(w: ujson.Value): Option[Int] =
    List("issued", "published", "published-print", "published-online", "created").iterator
      .flatMap { k =>
        J.arr(w, k, "date-parts")
          .headOption
          .collect { case a: ujson.Arr => a.value.headOption }
          .flatten
          .collect { case ujson.Num(d) => d.toInt }
      }
      .nextOption()

  def map(ctx: Ctx, line: String, offset: Long): Outcome = {
    val base = Outcome.empty.count(ScholarChainCounters.INPUT_RECORDS)
    J.parsed(line) match {
      case Left(why) => base.reject(ctx.reject("", offset, ReasonCode.JsonMalformed, why))
      case Right(w)  =>
        // not String.trim: it would drop an edge NUL/control char before core Doi.canonical
        // can reject it (H1). Blank = only ASCII space/tab/LF/CR.
        J.str(w, "DOI").filterNot(DoiResult.isAsciiBlank).map(DoiResult.stripAsciiWs) match {
          case None =>
            base
              .count(ScholarChainCounters.MISSING_KEY)
              .reject(ctx.reject("", offset, ReasonCode.MissingId, "no DOI"))
          case Some(doi) =>
            val authors = J.arr(w, "author").map { a =>
              val full = Seq(J.str(a, "given"), J.str(a, "family")).flatten
                .map(_.trim)
                .filter(_.nonEmpty)
                .mkString(" ")
              val name = if (full.nonEmpty) full else J.str(a, "name").getOrElse("")
              val aff = J
                .arr(a, "affiliation")
                .flatMap(x => J.str(x, "name").map(_.trim))
                .filter(_.nonEmpty)
                .distinct
              MentionIn(
                name,
                J.str(a, "ORCID"),
                Map.empty,
                Option.when(aff.nonEmpty)(aff.mkString("; "))
              )
            }
            val (venueId, venueOut) =
              J.arr(w, "container-title")
                .collectFirst { case ujson.Str(s) => s }
                .map(syntheticVenue(ctx, _, offset))
                .getOrElse((None, Outcome.empty))
            val in = WorkIn(
              doi,
              "crossref",
              J.arr(w, "title").collectFirst { case ujson.Str(s) => s }.getOrElse(""),
              year(w),
              venueId,
              Some(doi),
              None,
              authors
            )
            val assembled =
              WorkAssembler.assemble(ctx, in, offset, line.getBytes("UTF-8").length.toLong)
            val keepVenue = assembled.emissions.exists(_.stream == Streams.Works)
            base ++ assembled ++ (if (keepVenue) venueOut else Outcome.empty)
        }
    }
  }
}

/** ORCID record XML (synthetic samples only; whole file per call). The owner of the record becomes
  * the single author of each work listed in the record (`work-summary`): the ORCID record says who
  * claims the work, not the full author list. Employments become institutions (synthetic IDs from
  * the normalised name; ORCID gives no ROR here).
  */
final class OrcidXmlLogic {
  import Entities.*
  private val xml = new SecureXml()

  def map(ctx: Ctx, text: String, bytes: Long): Outcome = {
    val base = Outcome.empty.count(ScholarChainCounters.INPUT_RECORDS)
    xml.parse(text) match {
      case Left(f) =>
        base
          .count(ScholarChainCounters.XML_MALFORMED)
          .reject(ctx.reject("", 0L, f.reasonCode, f.detail))
      case Right(root) =>
        val owner = root
          .child("orcid-identifier")
          .flatMap(_.childText("path"))
          .orElse(root.attr("path").map(_.stripPrefix("/")))
        owner match {
          case None =>
            base
              .count(ScholarChainCounters.MISSING_KEY)
              .reject(ctx.reject("", 0L, ReasonCode.MissingId, "no ORCID iD in the record"))
          case Some(orcid) =>
            val details = root.descendants("name").find(_.child("family-name").isDefined)
            val credit = details.flatMap(_.childText("credit-name"))
            val givenNames = details.flatMap(_.childText("given-names")).getOrElse("")
            val family = details.flatMap(_.childText("family-name")).getOrElse("")
            val ownerName = credit.getOrElse(s"$givenNames $family".trim)
            val orgs = root.descendants("employment-summary").flatMap(_.child("organization"))
            val orgNames = orgs.flatMap(_.childText("name")).distinct
            var out = base // ACCEPTED counts works, one per work-summary (see WorkAssembler)
            orgs.foreach { o =>
              o.childText("name").foreach { n =>
                val norm = TextNorm.fold(n)
                StableIds.syntheticEntityId(GraphNodeType.Institution, norm).foreach { id =>
                  val cc = o
                    .child("address")
                    .flatMap(_.childText("country"))
                    .filter(_.matches("^[A-Z]{2}$"))
                  val rec = Institution(
                    id,
                    n,
                    norm,
                    cc,
                    Map.empty,
                    ctx.prov(SchemaVersions.Institution, orcid)
                  )
                  out = out ++ emitEntity(
                    ctx,
                    Streams.Institutions,
                    id,
                    rec,
                    ScholarChainCounters.INSTITUTIONS_EMITTED,
                    0L
                  )
                }
              }
            }
            root.descendants("work-summary").foreach { ws =>
              val put = ws.attr("put-code").getOrElse("")
              val rid = s"$orcid/work/$put"
              val title = ws.child("title").flatMap(_.childText("title")).getOrElse("")
              val yr =
                ws.child("publication-date").flatMap(_.childText("year")).flatMap(_.toIntOption)
              val doiRaw = ws
                .descendants("external-id")
                .find(_.childText("external-id-type").exists(_.equalsIgnoreCase("doi")))
                .flatMap(_.childText("external-id-value"))
              val (venueId, venueOut) = ws
                .childText("journal-title")
                .map(syntheticVenue(ctx, _, 0L))
                .getOrElse((None, Outcome.empty))
              val in = WorkIn(
                rid,
                "orcid-work",
                title,
                yr,
                venueId,
                doiRaw,
                None,
                Vector(
                  MentionIn(
                    ownerName,
                    Some(orcid),
                    Map.empty,
                    Option.when(orgNames.nonEmpty)(orgNames.mkString("; "))
                  )
                )
              )
              val assembled = WorkAssembler.assemble(ctx, in, 0L, bytes)
              out = out ++ assembled ++ (if (assembled.emissions.exists(_.stream == Streams.Works))
                                           venueOut
                                         else Outcome.empty)
            }
            out
        }
    }
  }
}
