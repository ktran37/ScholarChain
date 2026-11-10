import io
p="modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala"
s=io.open(p,encoding="utf-8").read()
def rep(a,b):
    global s
    assert s.count(a)==1,(a,s.count(a))
    s=s.replace(a,b)

rep("""  /** As above with an injectable file writer (tests use it to fail part-way). */
  private[hadoop] def exportRun(
      runDir: Path,
      outDir: Path,
      writer: (Path, Array[Byte]) => Unit
  ): Either[String, ExportResult] =
    try exportRunUnchecked(runDir, outDir, writer)""",
"""  /** As above with an injectable file writer (tests use it to fail part-way) and an injectable spec
    * list (tests use it to reproduce the earlier three-file output set and compare bytes).
    */
  private[hadoop] def exportRun(
      runDir: Path,
      outDir: Path,
      writer: (Path, Array[Byte]) => Unit,
      specs: Vector[Spec] = Specs
  ): Either[String, ExportResult] =
    try exportRunUnchecked(runDir, outDir, writer, specs)""")

rep("""  private def exportRunUnchecked(
      runDir: Path,
      outDir: Path,
      writer: (Path, Array[Byte]) => Unit
  ): Either[String, ExportResult] = {""",
"""  private def exportRunUnchecked(
      runDir: Path,
      outDir: Path,
      writer: (Path, Array[Byte]) => Unit,
      specs: Vector[Spec]
  ): Either[String, ExportResult] = {""")

rep("        else exportChecked(runDir, outDir, m, runId.get, sha256(manifestBytes), writer)",
    "        else exportChecked(runDir, outDir, m, runId.get, sha256(manifestBytes), writer, specs)")

rep("""      manifestSha: String,
      writer: (Path, Array[Byte]) => Unit
  ): Either[String, ExportResult] = {""",
"""      manifestSha: String,
      writer: (Path, Array[Byte]) => Unit,
      specs: Vector[Spec]
  ): Either[String, ExportResult] = {""")

rep("      Specs.foldLeft[Either[String, Vector[(Spec, Vector[String])]]](Right(Vector.empty)) {",
    "      specs.foldLeft[Either[String, Vector[(Spec, Vector[String])]]](Right(Vector.empty)) {")
io.open(p,"w",encoding="utf-8").write(s)
print("ok")
