package org.scholarchain.spark

import scala.collection.mutable

import org.apache.spark.SparkContext
import org.apache.spark.scheduler.{
  SparkListener,
  SparkListenerJobEnd,
  SparkListenerJobStart,
  SparkListenerStageCompleted
}

/** Metrics of one completed stage (no timings: they are the only part that differs between runs by
  * nature and are left out).
  */
final case class StageMetric(
    stageId: Int,
    attempt: Int,
    group: String,
    name: String,
    tasks: Int,
    inputRecords: Long,
    shuffleReadBytes: Long,
    shuffleReadRecords: Long,
    shuffleWriteBytes: Long,
    shuffleWriteRecords: Long
)

/** Collects stage and shuffle metrics through a `SparkListener` (operational requirement: stage
  * DAG, partition counts and shuffle read/write metrics). Every pipeline job runs under a Spark job
  * group named after it (`SparkContext.setJobGroup`), so each stage is attributed to a pipeline
  * job. The listener holds metadata only (one row per stage), never data.
  */
final class StageMetricsListener extends SparkListener {

  private val stageGroup = mutable.Map.empty[Int, String]
  private val jobGroup = mutable.Map.empty[Int, String]
  private val ended = mutable.Set.empty[Int]
  private val stages = mutable.ArrayBuffer.empty[StageMetric]

  override def onJobStart(e: SparkListenerJobStart): Unit = synchronized {
    val g = Option(e.properties)
      .flatMap(p => Option(p.getProperty("spark.jobGroup.id")))
      .getOrElse("none")
    jobGroup.update(e.jobId, g)
    e.stageIds.foreach(s => stageGroup.update(s, g))
  }

  override def onJobEnd(e: SparkListenerJobEnd): Unit = synchronized { ended += e.jobId }

  override def onStageCompleted(e: SparkListenerStageCompleted): Unit = synchronized {
    val i = e.stageInfo
    val m = i.taskMetrics
    stages += StageMetric(
      i.stageId,
      i.attemptNumber(),
      stageGroup.getOrElse(i.stageId, "none"),
      i.name,
      i.numTasks,
      if (m == null) 0L else m.inputMetrics.recordsRead,
      if (m == null) 0L else m.shuffleReadMetrics.totalBytesRead,
      if (m == null) 0L else m.shuffleReadMetrics.recordsRead,
      if (m == null) 0L else m.shuffleWriteMetrics.bytesWritten,
      if (m == null) 0L else m.shuffleWriteMetrics.recordsWritten
    )
  }

  /** Waits (at most `timeoutMs`) until the listener has seen the end of every job the status
    * tracker knows, so the stage list is complete. Returns false on timeout.
    */
  def awaitQuiet(sc: SparkContext, timeoutMs: Long = 30000L): Boolean = {
    val deadline = System.currentTimeMillis() + timeoutMs
    def known: Set[Int] = synchronized(jobGroup.keySet.toSet)
    def done: Boolean =
      synchronized(known.subsetOf(ended.toSet)) && sc.statusTracker.getActiveJobIds().isEmpty
    while (!done && System.currentTimeMillis() < deadline) Thread.sleep(50)
    done
  }

  def snapshot: Vector[StageMetric] = synchronized(
    stages.toVector.sortBy(s => (s.stageId, s.attempt))
  )

  /** `_spark-metrics.json`: totals per pipeline job group and every stage. */
  def json(complete: Boolean, partitions: Map[String, Int]): String = {
    val s = snapshot
    val groups = s.groupBy(_.group).toVector.sortBy(_._1).map { (g, xs) =>
      ujson.Obj(
        "group" -> g,
        "stages" -> xs.size,
        "tasks" -> xs.map(_.tasks.toLong).sum.toDouble,
        "inputRecords" -> xs.map(_.inputRecords).sum.toDouble,
        "shuffleReadBytes" -> xs.map(_.shuffleReadBytes).sum.toDouble,
        "shuffleReadRecords" -> xs.map(_.shuffleReadRecords).sum.toDouble,
        "shuffleWriteBytes" -> xs.map(_.shuffleWriteBytes).sum.toDouble,
        "shuffleWriteRecords" -> xs.map(_.shuffleWriteRecords).sum.toDouble
      )
    }
    ujson.write(
      ujson.Obj(
        "complete" -> complete,
        "note" -> "Stage metrics from a SparkListener; stage IDs, names and byte counts depend on the Spark execution and are not part of the logical output.",
        // data files actually written per table (repair R3; before it, the input RDD partitions)
        "outputFiles" -> ujson.Obj.from(
          partitions.toVector.sortBy(_._1).map((k, v) => k -> ujson.Num(v))
        ),
        "groups" -> ujson.Arr.from(groups),
        "stages" -> ujson.Arr.from(
          s.map(x =>
            ujson.Obj(
              "stageId" -> x.stageId,
              "attempt" -> x.attempt,
              "group" -> x.group,
              "name" -> x.name,
              "tasks" -> x.tasks,
              "inputRecords" -> x.inputRecords.toDouble,
              "shuffleReadBytes" -> x.shuffleReadBytes.toDouble,
              "shuffleReadRecords" -> x.shuffleReadRecords.toDouble,
              "shuffleWriteBytes" -> x.shuffleWriteBytes.toDouble,
              "shuffleWriteRecords" -> x.shuffleWriteRecords.toDouble
            )
          )
        )
      ),
      indent = 2
    )
  }
}
