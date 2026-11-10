package org.scholarchain.hadoop

import org.scholarchain.core.*

/** H2: CJK name keys (`name-keys-cjk/1`): key policy, bounds, counters, determinism, coarse drop.
  */
class CjkBlockingSpec extends munit.FunSuite {
  import ScholarChainCounters.*

  private def cp(i: Int): String = new String(Character.toChars(i))
  private def han(n: Int, from: Int = 0x4e00): String = (0 until n).map(i => cp(from + i)).mkString

  private def kv(name: String): Vector[(String, String)] =
    CjkNameKeys.keys(name).keys.map(k => (k.blockType, k.key))

  private def params(max: Int = 500) =
    BlockParams(TestSupport.TestRunId, "snap-test", "/in/works", max, 100)

  private def mkWork(i: Int, names: Seq[String]): WorkRecord = {
    val in = WorkIn(
      s"cjk-$i",
      "dblp",
      s"A distinct title number $i about subject$i",
      Some(2020),
      None,
      Some(s"10.1000/cjk$i"),
      None,
      names.toVector.map(n => MentionIn(n))
    )
    val o = WorkAssembler.assemble(TestSupport.ctx(SourceType.DBLP), in, 0L, -1L)
    val e = o.emissions.find(_.stream == Streams.Works).getOrElse(fail(s"no work: ${o.rejects}"))
    Contracts.read[WorkRecord](e.value).fold(vs => fail(vs.toString), identity)
  }

  private def shuffle(ws: Seq[WorkRecord], p: BlockParams): Vector[(String, Vector[String])] =
    ws.map(BlockingLogic.mapWork(_, p))
      .flatMap(_.emissions)
      .filter(_.stream == BlockingLogic.ShuffleStream)
      .map(e => e.copy(key = Streams.shuffleKey(e.stream, e.key)))
      .sortBy(_.key)
      .groupBy(e => BlockingLogic.groupOf(e.key))
      .toVector
      .sortBy(_._1)
      .map((g, es) => g -> es.map(_.value).toVector)

  private def reduceAll(ws: Seq[WorkRecord], p: BlockParams) = {
    val sink = new CollectingSink
    val per = shuffle(ws, p).map((g, vs) => g -> BlockingLogic.reduce(g, vs.iterator, p, sink))
    (sink.outcome, per)
  }

  // ---- key policy -------------------------------------------------------------------------

  test("key policy: lengths 1, 2, 3 and 4") {
    assertEquals(kv("王"), Vector(CjkNameKeys.Whole -> "王"))
    assertEquals(
      kv("王伟"),
      Vector(CjkNameKeys.Whole -> "王伟", CjkNameKeys.First1Len -> "王:2")
    )
    assertEquals(
      kv("王小明"),
      Vector(
        CjkNameKeys.Whole -> "王小明",
        CjkNameKeys.Prefix2 -> "王小",
        CjkNameKeys.Suffix2 -> "小明",
        CjkNameKeys.First1Len -> "王:3"
      )
    )
    assertEquals(
      kv("欧阳小明"),
      Vector(
        "NAME_CJK_WHOLE" -> "欧阳小明",
        "NAME_CJK_PREFIX2" -> "欧阳",
        "NAME_CJK_SUFFIX2" -> "小明",
        "NAME_CJK_FIRST1_LEN" -> "欧:4"
      )
    )
    assertEquals(CjkNameKeys.keys("王小明").keys.map(_.coarse), Vector(false, false, false, true))
  }

  test("key policy: spaced and spaceless spellings share the WHOLE key") {
    assertEquals(kv("王 小明"), kv("王小明"))
    assertEquals(kv("山田 太郎"), kv("山田太郎"))
    assertEquals(kv("Wang 王小明"), kv("王小明")) // Latin text is ignored
  }

  test("key policy: NFKC, interpuncts, controls, half-width kana, Hangul") {
    assertEquals(kv("ジョン・スミス").head, CjkNameKeys.Whole -> "ジョンスミス")
    assertEquals(kv("ジョン·スミス"), kv("ジョン・スミス"))
    assertEquals(kv("ｼﾞｮﾝ･ｽﾐｽ"), kv("ジョンスミス")) // half-width forms incl. U+FF65
    assertEquals(kv("王​小\u0007明"), kv("王小明"))
    assertEquals(kv("김철수").head, CjkNameKeys.Whole -> "김철수")
    assertEquals(kv("ー"), Vector(CjkNameKeys.Whole -> "ー")) // U+30FC alone is kept
  }

  test("key policy: no CJK means no key and no reason") {
    assertEquals(CjkNameKeys.keys("Ann Smith"), CjkKeyResult(Vector.empty, None))
    assertEquals(CjkNameKeys.keys(""), CjkKeyResult(Vector.empty, None))
    assertEquals(CjkNameKeys.keys("・·"), CjkKeyResult(Vector.empty, None))
    assert(!CjkNameKeys.hasCjk("Ann Smith"))
    assert(CjkNameKeys.hasCjk("Ann 王"))
  }

  test("bounds: 16 code points are keyed, 17 are not; at most 4 keys of at most 64 units") {
    val n16 = han(16)
    val r16 = CjkNameKeys.keys(n16)
    assertEquals(r16.reason, None)
    assertEquals(r16.keys.size, 4)
    assert(r16.keys.size <= CjkNameKeys.MaxKeysPerName)
    assertEquals(CjkNameKeys.keys(han(17)), CjkKeyResult(Vector.empty, Some("NAME_TOO_LONG")))
    // supplementary-plane Han: 16 code points = 32 UTF-16 units, still within 64
    val sup = han(16, 0x20000)
    assert(CjkNameKeys.keys(sup).keys.forall(_.key.length <= CjkNameKeys.MaxKeyChars))
    assertEquals(CjkNameKeys.keys(sup).keys.size, 4)
    // a raw string above 512 units is refused before normalization
    assertEquals(
      CjkNameKeys.keys("王" * 513),
      CjkKeyResult(Vector.empty, Some("NAME_TOO_LONG"))
    )
    assertEquals(
      CjkNameKeys.keys("王\ud800小"),
      CjkKeyResult(Vector.empty, Some("INVALID_TEXT"))
    )
  }

  test("every key of every length is a valid core block type and key") {
    (1 to 16).foreach { n =>
      CjkNameKeys.keys(han(n)).keys.foreach { k =>
        assert(MatchCandidate.isValidBlockType(k.blockType), k.toString)
        assert(k.key.nonEmpty && k.key.length <= 64 && !k.key.contains('\u0001'))
        assert(k.key.length <= MatchCandidate.MaxBlockKeyLength)
      }
    }
    CjkNameKeys.BlockTypes.foreach(t => assert(MatchCandidate.isValidBlockType(t), t))
  }

  // ---- map side: counters -----------------------------------------------------------------

  test("map side: CJK keys are emitted, counted, and the Latin keys are unchanged") {
    val o = BlockingLogic.mapWork(mkWork(1, Seq("王小明", "Ann Smith")), params())
    val keys = o.emissions.filter(_.stream == BlockingLogic.ShuffleStream).map(_.key).toSet
    Seq(
      "NAME_CJK_WHOLE\u0001王小明",
      "NAME_CJK_PREFIX2\u0001王小",
      "NAME_CJK_SUFFIX2\u0001小明",
      "NAME_CJK_FIRST1_LEN\u0001王:3"
    ).foreach(k => assert(keys.exists(_.startsWith(k)), k))
    assertEquals(o.counts.get(NAME_KEYS_CJK_EMITTED), 4L)
    assertEquals(o.counts.get(NAME_CJK_NAME_TOO_LONG), 0L)
    assertEquals(o.counts.get(NAME_CJK_INVALID_TEXT), 0L)
    // a spaceless CJK mention now has a name key and some key: not counted as keyless
    assertEquals(o.counts.get(MENTIONS_WITHOUT_NAME_KEY), 0L)
    assertEquals(o.counts.get(MENTIONS_WITHOUT_ANY_KEY), 0L)
    // BLOCKING_KEYS_EMITTED includes the 4 CJK keys: 2 initials/token (Ann) + 4 + 1 title
    assert(o.counts.get(BLOCKING_KEYS_EMITTED) >= 4L)
  }

  test("map side: too long and invalid CJK names are counted, never silently ignored") {
    val long = BlockingLogic.mapWork(mkWork(2, Seq(han(17))), params())
    assertEquals(long.counts.get(NAME_CJK_NAME_TOO_LONG), 1L)
    assertEquals(long.counts.get(NAME_KEYS_CJK_EMITTED), 0L)
    assertEquals(long.counts.get(MENTIONS_WITHOUT_NAME_KEY), 1L)
    assertEquals(long.counts.get(MENTIONS_WITHOUT_ANY_KEY), 1L)
    // a long CJK name that also has a Latin key keeps the Latin key and is not name-keyless
    val mixed = BlockingLogic.mapWork(mkWork(3, Seq("Ann Smith " + han(17))), params())
    assertEquals(mixed.counts.get(NAME_CJK_NAME_TOO_LONG), 1L)
    assertEquals(mixed.counts.get(MENTIONS_WITHOUT_NAME_KEY), 0L)
    // unpaired surrogate in the raw name: built directly (the assembler may refuse such text)
    val w = mkWork(4, Seq("王小明"))
    val bad = w.copy(authors = w.authors.map(a => a.copy(rawName = "王\ud800小明")))
    val o = BlockingLogic.mapWork(bad, params())
    assertEquals(o.counts.get(NAME_CJK_INVALID_TEXT), 1L)
    assertEquals(o.counts.get(NAME_KEYS_CJK_EMITTED), 0L)
  }

  test("map side: non-CJK names emit no CJK key and no CJK counter") {
    val o = BlockingLogic.mapWork(mkWork(5, Seq("Ann Smith", "Bob Jones", "Plato")), params())
    assert(!o.emissions.exists(_.key.contains("NAME_CJK")))
    assertEquals(o.counts.get(NAME_KEYS_CJK_EMITTED), 0L)
    assertEquals(o.counts.get(NAME_CJK_NAME_TOO_LONG), 0L)
    assertEquals(o.counts.get(NAME_CJK_INVALID_TEXT), 0L)
  }

  // ---- candidates, determinism ------------------------------------------------------------

  test("two spaceless CJK mentions of one name become candidates with valid core types") {
    val ws = Seq(mkWork(10, Seq("王小明")), mkWork(11, Seq("王 小明")), mkWork(12, Seq("李雷")))
    val (out, _) = reduceAll(ws, params())
    val cands = out.emissions.filter(_.stream == Streams.MatchCandidates)
    assert(cands.nonEmpty, "no candidates for the same CJK name")
    val parsed = cands.map(e =>
      Contracts.read[MatchCandidate](e.value).fold(vs => fail(vs.toString), identity)
    )
    // WHOLE, PREFIX2, SUFFIX2 and FIRST1_LEN each link the two 王小明 mentions: 4 candidates
    assertEquals(parsed.map(_.blockType).toSet, CjkNameKeys.BlockTypes.toSet)
    assertEquals(parsed.size, 4)
    parsed.foreach { c =>
      assert(MatchCandidate.isValidBlockType(c.blockType))
      assert(c.blockKey.length <= MatchCandidate.MaxBlockKeyLength)
      assertEquals(c.featureVersion, BlockingLogic.FeatureVersion)
    }
    assertEquals(out.counts.get(REJECTED), 0L)
    assertEquals(out.counts.get(SCHEMA_FAILURE), 0L)
  }

  test("determinism: map emissions and reduce output do not depend on input order") {
    val ws = (0 until 8).map(i => mkWork(20 + i, Seq(if (i % 2 == 0) "王小明" else "王小红", "李雷")))
    val a = reduceAll(ws, params())._1
    val b = reduceAll(ws.reverse, params())._1
    assertEquals(
      a.emissions.map(e => (e.stream, e.key, e.value)).sorted,
      b.emissions.map(e => (e.stream, e.key, e.value)).sorted
    )
    assertEquals(a.counts.toString, b.counts.toString)
    val m1 = ws.map(BlockingLogic.mapWork(_, params()))
    val m2 = ws.map(BlockingLogic.mapWork(_, params()))
    assertEquals(m1.map(_.emissions), m2.map(_.emissions))
  }

  // ---- coarse block -----------------------------------------------------------------------

  private def coarseWorks(n: Int): Seq[WorkRecord] =
    (0 until n).map(i => mkWork(100 + i, Seq("王" + cp(0x4e00 + i)))) // 王X, all FIRST1_LEN 王:2

  test("coarse block: exactly 200 members is kept, 201 is dropped and counted") {
    val (ok, _) = reduceAll(coarseWorks(200), params())
    assertEquals(ok.counts.get(NAME_CJK_COARSE_BLOCKS_DROPPED), 0L)
    val okCands = ok.emissions
      .filter(_.stream == Streams.MatchCandidates)
      .map(e => Contracts.read[MatchCandidate](e.value).fold(vs => fail(vs.toString), identity))
    assertEquals(okCands.count(_.blockType == CjkNameKeys.First1Len), 200 * 199 / 2)

    val (dropped, per) = reduceAll(coarseWorks(201), params())
    assertEquals(dropped.counts.get(NAME_CJK_COARSE_BLOCKS_DROPPED), 1L)
    assertEquals(dropped.counts.get(OVERSIZED_BLOCK), 0L)
    val cands = dropped.emissions
      .filter(_.stream == Streams.MatchCandidates)
      .map(e => Contracts.read[MatchCandidate](e.value).fold(vs => fail(vs.toString), identity))
    assert(
      !cands.exists(_.blockType == CjkNameKeys.First1Len),
      "a dropped block emitted candidates"
    )
    // the drop is visible, not silent: one summary row with the reason and the size
    val rows = dropped.emissions
      .filter(_.stream == Streams.BlockOverflow)
      .map(e => ujson.read(e.value))
    assertEquals(rows.size, 1)
    assertEquals(rows.head("reasonCode").str, BlockingLogic.CoarseDroppedReason)
    assertEquals(rows.head("blockType").str, CjkNameKeys.First1Len)
    assertEquals(rows.head("size").num.toLong, 201L)
    assertEquals(rows.head("candidatesEmitted").num.toInt, 0)
    // memory bound: the reducer never buffered more than the cap for that block
    val coarse = per.collect { case (g, s) if g.contains(CjkNameKeys.First1Len) => s }
    assertEquals(coarse.map(_.peakBuffered).max, CjkNameKeys.CoarseBlockSizeCap)
    assertEquals(coarse.map(_.oversizedBlocks).sum, 0L)
  }

  test("coarse block: a smaller maxBlockSize lowers the bound, never raises it") {
    val (o, _) = reduceAll(coarseWorks(30), params(max = 20))
    assertEquals(o.counts.get(NAME_CJK_COARSE_BLOCKS_DROPPED), 1L)
    val big = reduceAll(coarseWorks(250), params(max = 20000))._1
    assertEquals(big.counts.get(NAME_CJK_COARSE_BLOCKS_DROPPED), 1L)
  }

  test("non-coarse CJK blocks use the ordinary maxBlockSize overflow") {
    val ws = (0 until 12).map(i => mkWork(400 + i, Seq("王小明")))
    val (o, _) = reduceAll(ws, params(max = 10))
    // WHOLE, PREFIX2, SUFFIX2 are ordinary blocks above 10: overflow; FIRST1_LEN (cap min(10,200)) is dropped
    assertEquals(o.counts.get(OVERSIZED_BLOCK), 3L)
    assertEquals(o.counts.get(NAME_CJK_COARSE_BLOCKS_DROPPED), 1L)
    assertEquals(o.counts.get(MATCH_CANDIDATES_EMITTED), 0L)
  }
}
