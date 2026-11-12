package org.scholarchain.adversarial.spark

import scala.util.{Failure, Success, Try}

import org.scholarchain.core.*
import org.scholarchain.entityresolution.model.MentionIds
import org.scholarchain.spark.{InputFixture, Keys}

/** Repair R5 (Phase 6 review round 1, finding 10): pins the core resolver member keys that Spark
  * joins on to the entity-resolution module's OWN key functions, over hostile record IDs and
  * positions, for every `SourceType`.
  *
  *   - mention members: core `StableIds.resolverMemberMentionId(source, recordId, position)` and
  *     Spark `Keys.resolverMentionId(work, ordinal = position - 1)` against entity-resolution
  *     `MentionIds.mentionId(source, recordId, position)`;
  *   - WORK members: core `StableIds.workId(source.id, recordId)` and Spark
  *     `Keys.resolverWorkMemberId(work)` against `MentionIds.sourceWorkId(source, recordId)`.
  *
  * Agreement means: equal `Right` values, or a refusal on both sides (`Left`, or for the Spark
  * helpers `None`). Violation codes are NOT compared: core reports a bad position as
  * `MALFORMED_ID`, the resolver as `AuthorPosition`'s `INVALID_VALUE`; both refuse. A thrown
  * exception is recorded as its own outcome, so a throw on one side only is a disagreement.
  */
class ResolverMemberKeyPropertySpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private def outcome(f: => Either[Violation, String]): String = Try(f) match {
    case Success(Right(id)) => s"Right($id)"
    case Success(Left(_))   => "Left"
    case Failure(e)         => s"Throw(${e.getClass.getName})"
  }

  private def outcomeOpt(f: => Option[String]): String = Try(f) match {
    case Success(Some(id)) => s"Right($id)"
    case Success(None)     => "Left"
    case Failure(e)        => s"Throw(${e.getClass.getName})"
  }

  /** A WorkRecord carrying only what `Keys` reads (source, raw record ID); the rest is filler. */
  private def record(source: SourceType, recordId: String): WorkRecord =
    WorkRecord(
      "dblp:conf/adv/filler",
      source,
      recordId,
      "filler",
      "filler",
      Some(2001),
      None,
      None,
      None,
      Vector.empty,
      None,
      InputFixture.prov(SchemaVersions.Work, source, "filler")
    )

  // ---- hostile record IDs ---------------------------------------------------------------------

  private val Whitespace =
    Vector("", " ", "\t", "\n", "\r\n", "  \t ", " ", " ", "​", "﻿")
  private val Prefixes = Vector(
    "",
    "https://openalex.org/",
    "HTTPS://OPENALEX.ORG/",
    "Http://OpenAlex.Org/",
    "http://openalex.org/",
    "https://openalex.org",
    "openalex.org/",
    "https://openalex.org/https://openalex.org/",
    "https://doi.org/",
    "HTTPS://DX.DOI.ORG/",
    "doi:",
    "DOI: ",
    "https://orcid.org/"
  )
  private val Cores = Vector(
    "W4400000001",
    "w4400000001",
    "10.1145/3292500.3330701",
    "10.1145/ABC(def)<ghi>[x]{y}",
    "10.1000/a b c",
    "conf/kdd/Smith19",
    "journals/corr/abs-2101.00001",
    "2101.00001v2",
    "a/b?c=d&e=f#frag",
    "100%",
    "100%25",
    "%E2%9C%93",
    "+:;,=@$!*'",
    "\"quoted\"\\back",
    "é",
    "Ünïcödé-Ω",
    "漢字/論文",
    "🙂🚀",
    "\u0000ctl\u0007",
    "../..",
    ":",
    "W",
    "x" * 300,
    "y" * 5000
  )

  private val Fixed: Vector[String] =
    (for {
      ws <- Vector("", " ", "\t\n", " ")
      p <- Prefixes
      c <- Cores
    } yield s"$ws$p$c$ws") ++ Vector("", " ", "\t", "\n\n", " ", "  ", "   \t  ")

  /** Seeded generated IDs: random concatenations of the pieces above plus random code points. */
  private val Generated: Vector[String] = {
    val rnd = new scala.util.Random(6007L)
    def pick[T](v: Vector[T]): T = v(rnd.nextInt(v.size))
    (0 until 3000).toVector.map { _ =>
      val extra = (0 until rnd.nextInt(4)).map { _ =>
        val cp = rnd.nextInt(4) match {
          case 0 => 0x20 + rnd.nextInt(0x5f) // printable ASCII
          case 1 => 0xa0 + rnd.nextInt(0x700) // Latin-1 .. Cyrillic
          case 2 => 0x4e00 + rnd.nextInt(0x500) // CJK
          case _ => 0x1f600 + rnd.nextInt(0x50) // emoji (outside the BMP)
        }
        new String(Character.toChars(cp))
      }.mkString
      pick(Whitespace) + pick(Prefixes) + pick(Cores).take(1 + rnd.nextInt(40)) + extra +
        pick(Whitespace)
    }
  }

  private val RecordIds: Vector[String] = (Fixed ++ Generated).distinct

  private val Positions =
    Vector(1, 2, 7, 1000, 65536, Int.MaxValue - 1, Int.MaxValue, 0, -1, -7, Int.MinValue)

  // ---- properties -----------------------------------------------------------------------------

  test("R5: core resolverMemberMentionId and Spark Keys agree with resolver MentionIds.mentionId") {
    val disagreements = Vector.newBuilder[String]
    var compared = 0L
    var rights = 0L
    for {
      source <- SourceType.values.toVector
      rid <- RecordIds
      position <- Positions
    } {
      compared += 1
      val er = outcome(MentionIds.mentionId(source, rid, position))
      val core = outcome(StableIds.resolverMemberMentionId(source, rid, position))
      // Spark passes the zero-based ordinal of a WorkRecord author; Int.MinValue has no ordinal.
      val spark =
        if (position == Int.MinValue) er
        else outcomeOpt(Keys.resolverMentionId(record(source, rid), position - 1))
      if (er.startsWith("Right")) rights += 1
      if (er != core || er != spark)
        disagreements += s"$source | ${rid.take(60).replace("\n", "\\n")} (len ${rid.length}) | " +
          s"pos $position | resolver $er | core $core | spark $spark"
      if (position <= 0 && (er != "Left" || core != "Left"))
        disagreements += s"$source | pos $position must refuse | resolver $er | core $core"
    }
    val d = disagreements.result()
    System.err.println(
      s"[R5 mention keys] sources=${SourceType.values.length} recordIds=${RecordIds.size} " +
        s"positions=${Positions.size} compared=$compared resolverRights=$rights disagreements=${d.size}"
    )
    assert(d.isEmpty, s"${d.size} disagreements of $compared; first: ${d.take(10).mkString("\n")}")
    // not vacuous: most inputs give an ID somewhere
    assert(rights > compared / 10, s"only $rights of $compared comparisons gave an ID")
  }

  test(
    "R5: core workId and Spark Keys agree with resolver MentionIds.sourceWorkId (WORK members)"
  ) {
    val disagreements = Vector.newBuilder[String]
    var rights = 0L
    for {
      source <- SourceType.values.toVector
      rid <- RecordIds :+ null
    } {
      val er = outcome(MentionIds.sourceWorkId(source, rid))
      val core = outcome(StableIds.workId(source.id, rid))
      val spark = outcomeOpt(Keys.resolverWorkMemberId(record(source, rid)))
      if (er.startsWith("Right")) rights += 1
      if (er != core || er != spark)
        disagreements += s"$source | ${String.valueOf(rid).take(60)} | resolver $er | core $core | spark $spark"
    }
    val d = disagreements.result()
    assert(d.isEmpty, s"${d.size} disagreements; first: ${d.take(10).mkString("\n")}")
    assert(rights > 0)
  }

  test("R5 control: the same harness detects a drifted key formula (the pre-R2 raw-ID formula)") {
    // mentionId("<source>:<raw record ID>", ordinal): differs from the resolver whenever
    // normalization changes the record ID (prefix, whitespace, percent-encoding).
    val drift = for {
      source <- SourceType.values.toVector
      rid <- RecordIds
      er = outcome(MentionIds.mentionId(source, rid, 1))
      old = outcome(StableIds.mentionId(s"${source.id}:$rid", 0))
      if er != old
    } yield rid
    System.err.println(s"[R5 control] drifted-formula disagreements=${drift.size}")
    assert(
      drift.size > 100,
      s"the harness found only ${drift.size} disagreements with a known-wrong formula"
    )
  }

  test("R5: null record ID and null source: both sides agree") {
    val positions = Vector(1, 0)
    val d = for {
      source <- SourceType.values.toVector
      p <- positions
      er = outcome(MentionIds.mentionId(source, null, p))
      core = outcome(StableIds.resolverMemberMentionId(source, null, p))
      if er != core
    } yield s"$source pos $p: resolver $er core $core"
    assert(d.isEmpty, d)
    // core refuses a null source (the resolver cannot be called without one)
    assertEquals(outcome(StableIds.resolverMemberMentionId(null, "W1", 1)), "Left")
  }

  test("R5: hand anchors (independent of the shared helpers)") {
    // OpenAlex: URL prefix stripped case-insensitively and trimmed; position 1 -> ordinal 0.
    val expected = StableIds.mentionId("openalex:W4400000001", 0).toOption.get
    Vector(
      "W4400000001",
      " https://openalex.org/W4400000001",
      "HTTPS://OPENALEX.ORG/W4400000001\t",
      "\nhttp://openalex.org/W4400000001 "
    ).foreach { rid =>
      assertEquals(MentionIds.mentionId(SourceType.OPENALEX, rid, 1), Right(expected), rid)
      assertEquals(
        StableIds.resolverMemberMentionId(SourceType.OPENALEX, rid, 1),
        Right(expected),
        rid
      )
    }
    // A raw record ID with a URL prefix is NOT the old "<source>:<raw id>" formula.
    assert(StableIds.mentionId("openalex:https://openalex.org/W4400000001", 0).isLeft)
    // Two sources never share a key for one record ID and position (H5).
    val a = StableIds.resolverMemberMentionId(SourceType.DBLP, "conf/x/Y", 1)
    val b = StableIds.resolverMemberMentionId(SourceType.CROSSREF, "conf/x/Y", 1)
    assert(a.isRight && b.isRight && a != b, (a, b))
    // Position k and k+1 differ; positions 0 and -1 refuse.
    val p1 = StableIds.resolverMemberMentionId(SourceType.DBLP, "conf/x/Y", 1)
    val p2 = StableIds.resolverMemberMentionId(SourceType.DBLP, "conf/x/Y", 2)
    assert(p1 != p2)
    assert(StableIds.resolverMemberMentionId(SourceType.DBLP, "conf/x/Y", 0).isLeft)
    assert(MentionIds.mentionId(SourceType.DBLP, "conf/x/Y", -1).isLeft)
    // The reserved researcher namespace refuses on both sides.
    assert(MentionIds.mentionId(SourceType.ORCID, "0000-0002-1825-0097", 1).isLeft)
    assert(StableIds.resolverMemberMentionId(SourceType.ORCID, "0000-0002-1825-0097", 1).isLeft)
  }
}
