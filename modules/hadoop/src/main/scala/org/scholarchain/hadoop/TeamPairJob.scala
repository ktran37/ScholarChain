package org.scholarchain.hadoop

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.Text
import org.apache.hadoop.mapreduce.{Job, Mapper, Reducer}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, SequenceFileInputFormat}
import org.apache.hadoop.mapreduce.lib.output.MultipleOutputs

/** Job 5: publication teams, author-paper rows and candidate coauthor pairs (`TeamLogic` has the
  * full contract, including the pre-resolution identity policy and the oversized-team policy).
  *
  * Input (`RunConfig.inputPaths("works")`, comma-separated stream directories of earlier jobs):
  * `SequenceFile<workId, WorkRecord JSON>`. Map: identity on (workId, JSON). Shuffle key = work ID
  * (`HashPartitioner`), so every source record of one work reaches one reducer. Reduce:
  * `TeamLogic.resolve` with a `JobSupport.HadoopSink`. Reducers: `RunConfig.reducersFor(Name)`.
  * Output: `<root>/<snapshot>/<runId>/team-pair/{selected-works,teams,author-papers,
  * pair-candidates,large-team-pairs,team-overflow,conflicts,rejects,stats}/part-*`.
  *
  * Streams and bound policy: `pair-candidates` holds the pairs of teams with at most `maxTeamSize`
  * distinct members (the only pair stream that the export and Spark read). A team above
  * `maxTeamSize` is counted `OVERSIZED_TEAM` and gets a `team-overflow` record; its full pair set
  * (same `CoauthorPairCandidate` record, key and provenance) is written to `large-team-pairs`
  * (SequenceFile, counted `LARGE_TEAM_PAIRS_EMITTED`), streamed through the sink one row at a time,
  * so the reducer holds the team's member list and not its pairs; every `TeamLogic.ProgressEvery`
  * rows the sink calls `context.progress()` so `mapreduce.task.timeout` does not kill the task.
  * Above `TeamLogic.LargeTeamMemberCeiling` distinct members only the overflow record is written
  * (`largeTeamPairsSkipped: true`, counted `LARGE_TEAM_PAIRS_SKIPPED`). `large-team-pairs` is a job
  * stream only: it is not in `PipelineDriver.ExportMap`. As every stream is written lazily, a run
  * with no oversized team has no `large-team-pairs` directory.
  */
object TeamPairJob {
  val Name = "team-pair"
  val Streams_ : Seq[String] = Seq(
    Streams.SelectedWorks,
    Streams.Teams,
    Streams.AuthorPapers,
    Streams.PairCandidates,
    Streams.LargeTeamPairs,
    Streams.TeamOverflow,
    Streams.Conflicts,
    Streams.Rejects,
    Streams.Stats
  )

  type MapCtx = Mapper[Text, Text, Text, Text]#Context
  type RedCtx = Reducer[Text, Text, Text, Text]#Context

  final class WorkMapper extends Mapper[Text, Text, Text, Text] {
    override def map(key: Text, value: Text, context: MapCtx): Unit = {
      context.getCounter(ScholarChainCounters.INPUT_RECORDS).increment(1L)
      context.write(key, value)
    }
  }

  final class TeamReducer extends Reducer[Text, Text, Text, Text] {
    private var params: TeamParams = _
    private var mos: MultipleOutputs[Text, Text] = _
    private var largePairs: Sink = _
    private var stats = TeamStats()

    override def setup(context: RedCtx): Unit = {
      val rc = JobSupport.readRunConfig(context.getConfiguration)
      params = TeamParams(
        rc.runId,
        rc.datasetSnapshot,
        rc.inputPaths.getOrElse("works", ""),
        rc.maxTeamSize
      )
      mos = new MultipleOutputs[Text, Text](context)
      largePairs = new JobSupport.HadoopSink(context, mos)
    }

    override def reduce(key: Text, values: java.lang.Iterable[Text], context: RedCtx): Unit = {
      // large-team-pairs rows are written through `largePairs` while the work is processed
      val (o, s) = TeamLogic.resolve(
        key.toString,
        values.iterator().asScala.map(_.toString),
        params,
        largePairs
      )
      stats = stats.merge(s)
      JobSupport.write(o, context, mos, shuffle = false)
    }

    override def cleanup(context: RedCtx): Unit = {
      JobSupport.writeStats(
        mos,
        ujson.write(
          ujson.Obj(
            "statsSchemaVersion" -> "stats-v1",
            "job" -> Name,
            "works" -> ujson.Num(stats.works.toDouble),
            "maxTeamSize" -> stats.maxTeamSize,
            "maxPairExpansion" -> ujson.Num(stats.maxPairExpansion.toDouble),
            "maxEmittedPairs" -> ujson.Num(stats.maxEmittedPairs.toDouble)
          )
        )
      )
      mos.close()
    }
  }

  def configure(conf: Configuration, rc: RunConfig): Job = {
    JobSupport.putRunConfig(conf, rc)
    val job = Job.getInstance(conf, s"$Name-${rc.runId}")
    job.setJarByClass(TeamPairJob.getClass)
    job.setInputFormatClass(classOf[SequenceFileInputFormat[Text, Text]])
    rc.inputPaths.get("works").toSeq.flatMap(JobSupport.splitPaths).foreach { p =>
      FileInputFormat.addInputPath(job, new Path(p))
    }
    job.setMapperClass(classOf[WorkMapper])
    job.setReducerClass(classOf[TeamReducer])
    JobSupport.configureOutputs(job, rc, Name, Streams_)
    job
  }
}
