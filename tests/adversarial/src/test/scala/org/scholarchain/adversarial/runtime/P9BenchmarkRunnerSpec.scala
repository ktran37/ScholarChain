package org.scholarchain.adversarial.runtime

import munit.FunSuite

import org.scholarchain.rag.llm.LocalLanguageModel
import org.scholarchain.rag.runtime.RagVersions

/** P9-WO-02 (test-engineer): runs every `benchmark-queries-v1` question through rag's end-to-end
  * entry point (`CollaborationWorkflow.answer`, local deterministic model, in-memory fakes over the
  * Phase 7 sample) and reports, per item, deterministic graph retrieval and the end-to-end answer,
  * and semantic retrieval as a separate score.
  *
  * Tolerated failures: an item listed in `benchmark-known-failures-v3` (versioned, pinned by
  * `P9BenchmarkLabelsSpec`, each entry with owner, severity, finding and recorded `failureMode`) is
  * a real failure of the current system. Its test is named `KNOWN-FAILURE` and asserts that the
  * item STILL fails AND fails exactly in its recorded mode (repair 08, code review round 1 finding
  * 8: `P9Bench.knownFailureCheck`, a safe abstention with the recorded reason), so a fix, or a
  * regression from the safe abstention to an answer (right or wrong) or to another abstention,
  * fails the suite and changes the list deliberately. Every other item must pass. Labels are never
  * changed to match the system.
  *
  * Raw per-item results: `tests/adversarial/target/<P9Kit.RunTag>/benchmark-results-v1.jsonl`
  * (header line, one JSON line per item, one summary line).
  */
class P9BenchmarkRunnerSpec extends FunSuite {

  override val munitTimeout = scala.concurrent.duration.Duration(900, "s")

  private lazy val results: Vector[ItemResult] = P9Bench.items.map(P9Bench.run)
  private def result(id: String): ItemResult = results.find(_.item.id == id).get

  P9Bench.items.foreach { it =>
    val known = P9Bench.knownIds(it.id)
    val name =
      if (known)
        s"${it.id} [${it.category}] KNOWN-FAILURE (${P9Bench.KnownFailuresVersion}): still fails, as a safe abstention with its recorded reason"
      else s"${it.id} [${it.category}] ${it.question.take(70)}"
    test(name) {
      val r = result(it.id)
      val why =
        s"graph: ${r.graph.detail} | answer: ${r.answer.detail} | abstained=${r.outcome.abstained} " +
          s"reason=${r.outcome.abstentionReason.getOrElse("-")} ops=${r.outcome.plan.map(_.operations.mkString(",")).getOrElse("-")}"
      if (known) {
        assert(!r.pass, s"${it.id} now passes; update ${P9Bench.KnownFailuresVersion} deliberately")
        val how = P9Bench.knownFailureCheck(it.id, r.outcome)
        assert(
          how.pass,
          s"${it.id} no longer fails in its recorded mode (${P9Bench.KnownFailuresVersion}): ${how.detail}"
        )
      } else assert(r.pass, why)
    }
  }

  override def afterAll(): Unit = {
    val rs = results
    def pct(n: Int, d: Int) = if (d == 0) "n/a" else f"${100.0 * n / d}%.1f%%"
    val byCat = rs.groupBy(_.item.category).toVector.sortBy(_._1).map { (c, xs) =>
      val sem = xs.flatMap(_.semanticRecall)
      ujson.Obj(
        "category" -> c,
        "items" -> xs.size,
        "pass" -> xs.count(_.pass),
        "graphRetrievalPass" -> xs.count(_.graph.pass),
        "answerPass" -> xs.count(_.answer.pass),
        "semanticScored" -> sem.size,
        "semanticMeanRecall" -> (if (sem.isEmpty) ujson.Null else ujson.Num(sem.sum / sem.size))
      )
    }
    val sem = rs.flatMap(_.semanticRecall)
    val header = ujson.Obj(
      "results" -> "benchmark-results-v1",
      "suite" -> P9Bench.Version,
      "suiteSha256" -> P9Oracle.sha256(P9Bench.bytes),
      "knownFailures" -> P9Bench.KnownFailuresVersion,
      "knownFailuresSha256" -> P9Oracle.sha256(P9Bench.knownBytes),
      "system" -> s"rag CollaborationWorkflow ${RagVersions.Workflow}",
      "model" -> LocalLanguageModel.ModelId,
      "rules" -> P9Kit.Rules,
      "input" -> s"modules/rag/src/test/resources/fixtures/p7-wo-02b (${P9Oracle.Run}, ${P9Oracle.Snapshot})",
      "scoring" -> ("graphRetrievalPass: the bundle's deterministic graph facts hold the labelled values; " +
        "answerPass: VERIFIED claims state them (or the system abstains as labelled); pass = both; " +
        "semanticRecall: labelled relevant summaries found among semantic hits, scored separately")
    )
    val summary = ujson.Obj(
      "summary" -> true,
      "items" -> rs.size,
      "pass" -> rs.count(_.pass),
      "fail" -> rs.count(!_.pass),
      "failedIds" -> rs.filterNot(_.pass).map(_.item.id),
      "knownFailureIds" -> P9Bench.knownIds.toVector.sorted,
      "graphRetrievalPass" -> rs.count(_.graph.pass),
      "answerPass" -> rs.count(_.answer.pass),
      "semanticScored" -> sem.size,
      "semanticMeanRecall" -> (if (sem.isEmpty) ujson.Null else ujson.Num(sem.sum / sem.size)),
      "semanticAnyHit" -> sem.count(_ > 0),
      "byCategory" -> byCat
    )
    val file = P9Kit.write(
      "benchmark-results-v1.jsonl",
      (ujson.write(header) +: rs.map(P9Bench.resultJson)) :+ ujson.write(summary)
    )
    println(
      P9Kit.provenance(
        "P9BenchmarkRunnerSpec",
        s"items=${rs.size} pass=${rs.count(_.pass)} fail=${rs.count(!_.pass)} " +
          s"graph=${rs.count(_.graph.pass)}/${rs.size} (${pct(rs.count(_.graph.pass), rs.size)}) " +
          s"answer=${rs.count(_.answer.pass)}/${rs.size} semanticScored=${sem.size} " +
          f"semanticMeanRecall=${if (sem.isEmpty) 0.0 else sem.sum / sem.size}%.3f results=${file.getPath}"
      )
    )
    byCat.foreach(c => println(s"P9 BENCHMARK run=${P9Kit.RunTag} ${ujson.write(c)}"))
    rs.filterNot(_.pass)
      .foreach(r =>
        println(
          s"P9 BENCHMARK run=${P9Kit.RunTag} FAIL ${r.item.id}: graph=${r.graph.detail} | answer=${r.answer.detail}"
        )
      )
  }
}
