package org.scholarchain.hadoop

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.Text
import org.apache.hadoop.mapreduce.{Job, Mapper, Reducer}
import org.apache.hadoop.mapreduce.lib.input.{MultipleInputs, SequenceFileInputFormat}
import org.apache.hadoop.mapreduce.lib.output.MultipleOutputs
import org.scholarchain.core.*

/** Job 3: exact-identifier join (`IdentifierJoinLogic` has the full contract).
  *
  * Inputs (`RunConfig.inputPaths`, comma-separated stream directories of earlier jobs): `works`
  * (`SequenceFile<workId, WorkRecord JSON>`, mentions are read from inside the works),
  * `institutions` and `enrichment`. Mappers: one per input kind, key = `<kind>\u0001<id key>`,
  * value = a small JSON row. Partitioner `HashPartitioner` on the shuffle key, so all rows of one
  * key reach one reducer. Reducers: `RunConfig.reducersFor(Name)`. Output:
  * `<root>/<snapshot>/<runId>/identifier-join/{identifier-links,conflicts,rejects,stats}/part-*`.
  */
object IdentifierJoinJob {
  val Name = "identifier-join"
  val InputKeys: Seq[String] = Seq("works", "institutions", "enrichment")
  val Streams_ : Seq[String] =
    Seq(Streams.IdentifierLinks, Streams.Conflicts, Streams.Rejects, Streams.Stats)

  type MapCtx = Mapper[Text, Text, Text, Text]#Context
  type RedCtx = Reducer[Text, Text, Text, Text]#Context

  abstract class RowMapper extends Mapper[Text, Text, Text, Text] {
    private var rc: RunConfig = _
    private var mos: MultipleOutputs[Text, Text] = _
    protected def rowKind: String
    protected def fromJson(json: String): Either[Vector[Violation], Outcome]

    override def setup(context: MapCtx): Unit = {
      rc = JobSupport.readRunConfig(context.getConfiguration)
      mos = new MultipleOutputs[Text, Text](context)
    }

    override def map(key: Text, value: Text, context: MapCtx): Unit = {
      val ctx = Ctx(
        rc.runId,
        SourceType.DERIVED,
        rc.datasetSnapshot,
        JobSupport.inputPath(context.getInputSplit),
        IdentifierJoinLogic.RuleVersion,
        Name
      )
      val base = Outcome.empty.count(ScholarChainCounters.INPUT_RECORDS)
      val outcome = fromJson(value.toString) match {
        case Right(o) => base ++ o.count(ScholarChainCounters.ACCEPTED)
        case Left(vs) =>
          base
            .count(ScholarChainCounters.SCHEMA_FAILURE)
            .reject(
              ctx.reject(key.toString, -1L, ReasonCode.SchemaFailure, RejectRecord.detailOf(vs))
            )
      }
      JobSupport.write(outcome, context, mos, shuffle = true, None, IdentifierJoinLogic.Shuffled)
    }

    override def cleanup(context: MapCtx): Unit = mos.close()
  }

  final class WorksMapper extends RowMapper {
    protected def rowKind = "works"
    protected def fromJson(json: String) =
      Contracts.read[WorkRecord](json).map(IdentifierJoinLogic.fromWork)
  }
  final class InstitutionsMapper extends RowMapper {
    protected def rowKind = "institutions"
    protected def fromJson(json: String) =
      Contracts.read[Institution](json).map(IdentifierJoinLogic.fromInstitution)
  }
  final class EnrichmentMapper extends RowMapper {
    protected def rowKind = "enrichment"
    protected def fromJson(json: String) =
      Contracts.read[AuthorEnrichment](json).map(IdentifierJoinLogic.fromEnrichment)
  }

  final class LinkReducer extends Reducer[Text, Text, Text, Text] {
    private var rc: RunConfig = _
    private var mos: MultipleOutputs[Text, Text] = _
    private var keys = 0L
    private var links = 0L

    override def setup(context: RedCtx): Unit = {
      rc = JobSupport.readRunConfig(context.getConfiguration)
      mos = new MultipleOutputs[Text, Text](context)
    }

    override def reduce(key: Text, values: java.lang.Iterable[Text], context: RedCtx): Unit = {
      val o = IdentifierJoinLogic.reduce(
        key.toString,
        values.iterator().asScala.map(_.toString),
        rc.runId,
        rc.maxLinkMembers
      )
      keys += 1
      links += o.counts.get(ScholarChainCounters.IDENTIFIER_LINKS_EMITTED)
      JobSupport.write(o, context, mos, shuffle = false)
    }

    override def cleanup(context: RedCtx): Unit = {
      JobSupport.writeStats(
        mos,
        ujson.write(
          ujson.Obj(
            "statsSchemaVersion" -> "stats-v1",
            "job" -> Name,
            "groups" -> ujson.Num(keys.toDouble),
            "links" -> ujson.Num(links.toDouble)
          )
        )
      )
      mos.close()
    }
  }

  def configure(conf: Configuration, rc: RunConfig): Job = {
    JobSupport.putRunConfig(conf, rc)
    val job = Job.getInstance(conf, s"$Name-${rc.runId}")
    job.setJarByClass(IdentifierJoinJob.getClass)
    def add(key: String, mapper: Class[? <: Mapper[Text, Text, Text, Text]]): Unit =
      rc.inputPaths
        .get(key)
        .toSeq
        .flatMap(JobSupport.splitPaths)
        .foreach(p =>
          MultipleInputs
            .addInputPath(job, new Path(p), classOf[SequenceFileInputFormat[Text, Text]], mapper)
        )
    add("works", classOf[WorksMapper])
    add("institutions", classOf[InstitutionsMapper])
    add("enrichment", classOf[EnrichmentMapper])
    job.setReducerClass(classOf[LinkReducer])
    JobSupport.configureOutputs(job, rc, Name, Streams_)
    job
  }
}
