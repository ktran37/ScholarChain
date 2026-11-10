import io
p="modules/hadoop/src/test/scala/org/scholarchain/hadoop/Phase4JsonlExportSpec.scala"
s=io.open(p,encoding="utf-8").read()
assert s.count('"works.jsonl" -> -1')==2
s=s.replace('"works.jsonl" -> -1','"works.jsonl" -> 158')
a='''      "6d0326fae8143e36dab40f916832e1d4e0b990bd44266345f39ba7837f4e160d"
    )
  }'''
b='''      "6d0326fae8143e36dab40f916832e1d4e0b990bd44266345f39ba7837f4e160d"
    )
    // The all-source stream: `workId|source`, so the digest does not depend on the local paths.
    assertEquals(
      digest(
        lines(out.resolve("works.jsonl")).map { l =>
          val v = ujson.read(l)
          s"${v("workId").str}|${v("source").str}"
        }
      ),
      "WORKSDIGEST"
    )
  }'''
assert s.count(a)==1
s=s.replace(a,b)
io.open(p,"w",encoding="utf-8").write(s)
print("ok")
