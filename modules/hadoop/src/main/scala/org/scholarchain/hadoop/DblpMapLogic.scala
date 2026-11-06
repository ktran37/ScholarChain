package org.scholarchain.hadoop

import org.scholarchain.core.*

/** The pure map-side logic of `DblpExtractJob`: one record fragment in, an `Outcome` out. */
final class DblpMapLogic(parser: DblpRecordParser) {
  import DblpRecordParser.*

  private val KeyAttr = "key\\s*=\\s*\"([^\"]{1,200})\"".r

  private def sniffKey(fragment: String): String =
    KeyAttr.findFirstMatchIn(fragment.take(400)).map(_.group(1)).getOrElse("")

  /** @param offset
    *   byte offset of the record start in the input file
    * @param bytes
    *   byte length of the record in the file
    */
  def map(ctx: Ctx, fragment: String, offset: Long, bytes: Long): Outcome = {
    val base = Outcome.empty.count(ScholarChainCounters.INPUT_RECORDS)
    parser.parse(fragment) match {
      case Left(f) =>
        // every parse failure (malformed, unknown entity, DTD in record) is counted as XML_MALFORMED
        base
          .count(ScholarChainCounters.XML_MALFORMED)
          .reject(ctx.reject(sniffKey(fragment), offset, f.reasonCode, f.detail))
      case Right(rec) => fromRecord(ctx, rec, offset, bytes, base)
    }
  }

  private def fromRecord(
      ctx: Ctx,
      rec: DblpRecord,
      offset: Long,
      bytes: Long,
      base: Outcome
  ): Outcome =
    if (rec.key.isEmpty)
      base
        .count(ScholarChainCounters.MISSING_KEY)
        .reject(ctx.reject("", offset, ReasonCode.MissingKey, s"${rec.recordType} has no key"))
    else if (rec.key.startsWith("dblpnote/"))
      base
        .count(ScholarChainCounters.DBLPNOTE_STUB)
        .reject(ctx.reject(rec.key, offset, ReasonCode.DblpNoteStub, "dblpnote placeholder"))
    else if (!WorkTypes.contains(rec.recordType))
      base
        .count(ScholarChainCounters.UNSUPPORTED_RECORD_TYPE)
        .reject(
          ctx.reject(
            rec.key,
            offset,
            ReasonCode.UnsupportedRecordType,
            s"${rec.recordType} is not a publication record (author pages are a later-phase input)"
          )
        )
    else {
      val (doiUrl, extraDois) = doiLinks(rec.ee)
      val arxiv = rec.ee.iterator.flatMap(Arxiv.fromUrl).nextOption()
      var out = base.count(ScholarChainCounters.EDITORS_NOT_AUTHORS, rec.editors.size.toLong)
      // A year that is not an integer (`abc`, `20x0`, `2020a`) is counted YEAR_INVALID and the work
      // is emitted without a year, as for an out-of-range year (WorkAssembler); never dropped silently.
      val yearRaw = rec.year.map(_.trim).filter(_.nonEmpty)
      val year = yearRaw.flatMap(_.toIntOption)
      if (yearRaw.isDefined && year.isEmpty) out = out.count(ScholarChainCounters.YEAR_INVALID)
      // A work gets a `venueId` only when a Venue row is exported for it: the record has a venue
      // name (`journal` / `booktitle`) and the Venue passes the core contract. Records without one
      // (book series, reference works, data) carry no `venueId`: nothing is invented from the key,
      // so no work points at a venue that was never exported.
      val venueKeyOpt = venueKey(rec.key)
      val venueIdOpt = venueKeyOpt.map("dblp-venue:" + _).filter(IdFormat.isVenueId)
      if (venueKeyOpt.isDefined && venueIdOpt.isEmpty)
        out = out.count(ScholarChainCounters.VENUE_ID_INVALID)
      // The Venue is validated BEFORE anything is emitted. A name that cannot be a valid Venue (for
      // example punctuation only, so the folded name is empty) is not a reject: the work stays
      // accepted without a `venueId`, the record is counted once (ACCEPTED), and VENUE_UNUSABLE
      // makes the skipped venue visible. So ACCEPTED + REJECTED == INPUT_RECORDS always holds.
      val venueRow: Option[(String, String)] = for {
        id <- venueIdOpt
        name <- rec.venue.filter(_.trim.nonEmpty)
        vkey <- venueKeyOpt
        json <- {
          val folded = TextNorm.fold(name)
          val written =
            if (folded.trim.isEmpty) None
            else
              Contracts
                .write(
                  Venue(id, name, folded, Map.empty, ctx.prov(SchemaVersions.Venue, vkey))
                )
                .toOption
          if (written.isEmpty) out = out.count(ScholarChainCounters.VENUE_UNUSABLE)
          written
        }
      } yield (id, json)
      val venueId = venueRow.map(_._1)
      val in = WorkIn(
        sourceRecordId = rec.key,
        fallbackNamespace = "dblp",
        title = rec.title,
        year = year,
        venueId = venueId,
        doiRaw = doiUrl,
        arxivId = arxiv,
        authors = rec.authors.map(p => MentionIn(p.name, p.orcid))
      )
      val assembled = WorkAssembler.assemble(ctx, in, offset, bytes)
      out = out ++ assembled
      // Extra DOI links are kept as evidence, never as identifiers.
      extraDois.foreach { d =>
        out = out
          .count(ScholarChainCounters.EVIDENCE_EMITTED)
          .emit(
            Streams.IdentifierEvidence,
            rec.key,
            ctx
              .evidence(EvidenceLine.ExtraDoi, rec.key, d, "", "additional DOI link in ee")
              .toJson
          )
      }
      // A venue record only for an accepted work.
      val accepted = assembled.emissions.exists(_.stream == Streams.Works)
      if (accepted)
        venueRow.foreach { (id, json) =>
          out = out.emit(Streams.Venues, id, json) // VENUES_EMITTED is counted by the reducer
        }
      out
    }
}
