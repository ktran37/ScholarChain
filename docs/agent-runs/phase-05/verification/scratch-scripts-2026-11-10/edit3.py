import io
p="modules/hadoop/src/test/scala/org/scholarchain/hadoop/Phase4JsonlExportSpec.scala"
s=io.open(p,encoding="utf-8").read()
def rep(a,b):
    global s
    assert s.count(a)==1,(a,s.count(a))
    s=s.replace(a,b)

# 1. golden counts
rep("""        "selected-works.jsonl" -> 86,
        "match-candidates.jsonl" -> 133,
        "pair-candidates.jsonl" -> 370
      )
    )
    def ids(f: String, k: String) =""",
"""        "selected-works.jsonl" -> 86,
        "match-candidates.jsonl" -> 133,
        "pair-candidates.jsonl" -> 370,
        "works.jsonl" -> WORKSLINES
      )
    )
    def ids(f: String, k: String) =""")

# 2. determinism file list
rep("""      "pair-candidates.jsonl",
      Phase4JsonlExport.ManifestName
    )""",
"""      "pair-candidates.jsonl",
      "works.jsonl",
      Phase4JsonlExport.ManifestName
    )""")

# 3. L3 empty-stream expected list
rep("""        "selected-works.jsonl" -> 86,
        "match-candidates.jsonl" -> 0,
        "pair-candidates.jsonl" -> 370
      )""",
"""        "selected-works.jsonl" -> 86,
        "match-candidates.jsonl" -> 0,
        "pair-candidates.jsonl" -> 370,
        "works.jsonl" -> WORKSLINES
      )""")

# 4. new tests, inserted before the final helper
rep("""  private def listNames(d: Path): Vector[String] =""",
'''  /** P5-WO-P3-EXPORT: the all-source `works` stream is the endpoint lookup for candidate recall. */
  test("works.jsonl holds every source's WorkRecord, including both sides of a same-DOI work") {
    val (out, r) = exported()
    val worksFile = out.resolve("works.jsonl")
    assert(Files.isRegularFile(worksFile), "works.jsonl must be written")
    assertEquals(
      r.files.find(_.file == "works.jsonl").map(_.lines),
      Some(lines(worksFile).size)
    )
    val all = lines(worksFile)
    assert(all.nonEmpty)
    val recs = all.map { l =>
      assert(l.startsWith("{"), l.take(80))
      Contracts.read[WorkRecord](l).fold(e => fail(s"$e\\n$l"), identity)
    }
    // Sorted by the SequenceFile key (workId), then the JSON text; duplicates are expected.
    val keys = all.map(l => ujson.read(l)("workId").str)
    assertEquals(keys, keys.sorted)
    assertEquals(keys, recs.map(_.workId))

    // The case selected-works collapses: one work ID carried by more than one source.
    val bySource = recs.groupBy(_.workId).view.mapValues(_.map(_.source.id).distinct).toMap
    val crossSource = bySource.filter((_, srcs) => srcs.size > 1)
    assert(
      crossSource.nonEmpty,
      s"the committed samples must contain a cross-source work: ${bySource.take(3)}"
    )
    val doiCross = crossSource.keys.filter(_.startsWith("doi:"))
    assert(doiCross.nonEmpty, s"expected a shared-DOI work ID: ${crossSource.keys.take(5)}")

    // Both endpoints are present here and only one of them survives into selected-works.
    val winners = lines(out.resolve("selected-works.jsonl"))
      .map(l => ujson.read(l)("workId").str)
      .groupBy(identity)
      .view
      .mapValues(_.size)
      .toMap
    doiCross.foreach { id =>
      assertEquals(winners.get(id), Some(1), s"$id must be a single winner")
      assert(bySource(id).size >= 2, id)
    }
    // Every selected work ID is covered by the all-source lookup (no endpoint is missing).
    assert(winners.keySet.subsetOf(bySource.keySet))
  }

  test("works.jsonl is additive: the three earlier files keep their exact bytes") {
    val legacy = fresh("jsonl-legacy")
    val full = fresh("jsonl-full")
    val plain: (Path, Array[Byte]) => Unit = (p, b) => { Files.write(p, b); () }
    assert(
      Phase4JsonlExport.exportRun(run, legacy, plain, Phase4JsonlExport.Specs.take(3)).isRight
    )
    assert(Phase4JsonlExport.exportRun(run, full, plain).isRight)
    Vector("selected-works.jsonl", "match-candidates.jsonl", "pair-candidates.jsonl").foreach { n =>
      assertEquals(
        Files.readAllBytes(full.resolve(n)).toVector,
        Files.readAllBytes(legacy.resolve(n)).toVector,
        n
      )
    }
    assert(!Files.exists(legacy.resolve("works.jsonl")))
    assert(Files.isRegularFile(full.resolve("works.jsonl")))
    // The manifest keeps the three earlier entries, in order, with works appended last.
    def files(d: Path) =
      ujson
        .read(Files.readString(d.resolve(Phase4JsonlExport.ManifestName)))("files")
        .arr
        .map(f => f("file").str)
        .toVector
    assertEquals(
      files(full),
      Vector(
        "selected-works.jsonl",
        "match-candidates.jsonl",
        "pair-candidates.jsonl",
        "works.jsonl"
      )
    )
    assertEquals(files(legacy), files(full).take(3))
  }

  test("the export manifest declares the works stream, its contract and the bumped version") {
    val (out, _) = exported()
    val m = ujson.read(Files.readString(out.resolve(Phase4JsonlExport.ManifestName)))
    assertEquals(m("exportManifestSchemaVersion").str, "jsonl-export-v1")
    assertEquals(m("exportVersion").str, "hadoop-jsonl-export/2")
    val w = m("files").arr.find(f => f("file").str == "works.jsonl").getOrElse(fail("no entry"))
    assertEquals(w("sourceStream").str, "works")
    assertEquals(w("contract").str, "WorkRecord")
    assertEquals(w("lines").num.toInt, lines(out.resolve("works.jsonl")).size)
    assertEquals(w("sha256").str, sha(Files.readAllBytes(out.resolve("works.jsonl"))))
  }

  test("an invalid record in the works stream fails the whole export and writes nothing") {
    val copy = runWithStream("works", emptyParts = 1)
    val conf = new Configuration()
    conf.set("fs.defaultFS", "file:///")
    val part = copy.resolve("works").resolve("part-r-00000")
    Files.delete(part)
    val w = org.apache.hadoop.io.SequenceFile.createWriter(
      conf,
      org.apache.hadoop.io.SequenceFile.Writer.file(new org.apache.hadoop.fs.Path(part.toUri)),
      org.apache.hadoop.io.SequenceFile.Writer.keyClass(classOf[org.apache.hadoop.io.Text]),
      org.apache.hadoop.io.SequenceFile.Writer.valueClass(classOf[org.apache.hadoop.io.Text])
    )
    w.append(
      new org.apache.hadoop.io.Text("doi:10.1/bad"),
      new org.apache.hadoop.io.Text("""{"workId":"doi:10.1/bad"}""")
    )
    w.close()
    val out = fresh("jsonl-bad-works")
    val r = Phase4JsonlExport.exportRun(copy, out)
    assert(r.left.exists(_.contains("works: invalid WorkRecord")), r.toString)
    assert(!Files.exists(out), "nothing may be written")
  }

  private def listNames(d: Path): Vector[String] =''')
io.open(p,"w",encoding="utf-8").write(s)
print("ok")
