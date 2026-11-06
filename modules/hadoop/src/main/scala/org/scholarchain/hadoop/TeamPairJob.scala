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
  * `TeamLogic.resolve`. Reducers: `RunConfig.reducersFor(Name)`. Output:
  * `<root>/<snapshot>/<runId>/team-pair/{teams,author-papers,pair-candidates,team-overflow,
  * conflicts,rejects,stats}/part-*`.
  */
object TeamPairJob {
  val Name = "team-pair"
  val Streams_ : Seq[String] = Seq(
    Streams.SelectedWorks,
    Streams.Teams,
    Streams.AuthorPapers,
    Streams.PairCandidates,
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
    }

    override def reduce(key: Text, values: java.lang.Iterable[Text], context: RedCtx): Unit = {
      val (o, s) =
        TeamLogic.resolve(key.toString, values.iterator().asScala.map(_.toString), params)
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
