/** Resolved-classpath fence for the AWS SDK modules (owner: build-engineer).
  *
  * Run by the `httpClientFence` step of `gateCommands` over the resolved Runtime classpaths of the
  * modules; tested in project/src/test/scala/VersionLedgerSpec.scala. Pure functions over classpath
  * entries (file name plus the module sbt attached to it), so the tests need no resolution.
  *
  * Rules (Phase 13b library records, docs/agent-runs/phase-13b/human-gate-library-awsSdk-*.md:
  * url-connection-client is the only HTTP client; Netty and Apache clients excluded; review
  * P13B-R1-04 and P13B-R1-08):
  *   - storage, rag and services: no Netty, no AWS SDK artifact named `*-client` other than
  *     url-connection-client, no artifact of the AWS Common Runtime (CRT) organization, no Apache
  *     HttpComponents, no Mockito, and url-connection-client is present.
  *   - storage, rag and services: no jar other than url-connection-client registers an AWS SDK HTTP
  *     service (`httpServiceInterfaces`) under META-INF/services, whatever its organization or
  *     name, and url-connection-client registers exactly the synchronous one (review P13B-R3-09).
  *     The rule reads the jar, so a third-party HTTP client (for example an OkHttp adapter) is
  *     caught by what it plugs into, not by a name pattern.
  *   - every other production module: no artifact of the AWS SDK organization or any of its
  *     sub-organizations, and no jar that registers an AWS SDK HTTP service.
  *   - every module: each classpath entry carries a moduleID; an entry without one is a problem (it
  *     cannot be classified, so it is not skipped).
  *
  * This file names the AWS SDK organization once, in `awsOrg`, and declares no coordinate;
  * VersionLedgerSpec checks both.
  */
object ClasspathFence {

  /** A resolved module. Printed as organization:name:revision, the fence provenance line. */
  final case class Module(organization: String, name: String, revision: String) {
    override def toString: String = s"$organization:$name:$revision"
  }

  /** One Runtime classpath entry: its file name, the module sbt attached to it, if any, and the AWS
    * SDK HTTP service interfaces its jar registers (`httpServices`).
    */
  final case class Entry(file: String, module: Option[Module], httpServices: Seq[String])

  /** The modules whose Runtime classpath may carry the AWS SDK, with the forbidden-artifact rule.
    */
  val fencedModules: Seq[String] = Seq("storage", "rag", "services")

  /** The production modules whose Runtime classpath must carry no AWS SDK artifact. */
  val awsFreeModules: Seq[String] =
    Seq("core", "storageApi", "entityResolution", "hadoop", "sparkAnalytics")

  /** The AWS SDK for Java v2 organization. */
  val awsOrg: String = "software.amazon.awssdk"

  /** The AWS Common Runtime organization (native HTTP client and its bindings). */
  val crtOrg: String = awsOrg + ".crt"

  /** The one AWS SDK HTTP client allowed on a fenced Runtime classpath. */
  val requiredHttpClientName: String = "url-connection-client"

  /** The service-loader interface of a synchronous AWS SDK HTTP client. */
  val syncHttpService: String = awsOrg + ".http.SdkHttpService"

  /** The service-loader interface of an asynchronous AWS SDK HTTP client. */
  val asyncHttpService: String = awsOrg + ".http.async.SdkAsyncHttpService"

  /** The interfaces through which an HTTP client plugs into the AWS SDK at run time. */
  val httpServiceInterfaces: Seq[String] = Seq(syncHttpService, asyncHttpService)

  /** The interfaces of `httpServiceInterfaces` that the jar or class directory at `file` registers
    * under META-INF/services. A path that is neither a file nor a directory, or a file that is not
    * a zip archive, throws, so the fence fails rather than skipping it.
    */
  def httpServices(file: java.io.File): Seq[String] = {
    def path(i: String): String = "META-INF/services/" + i
    if (file.isDirectory) httpServiceInterfaces.filter(i => new java.io.File(file, path(i)).isFile)
    else if (file.isFile) {
      val zip = new java.util.zip.ZipFile(file)
      try httpServiceInterfaces.filter(i => zip.getEntry(path(i)) != null)
      finally zip.close()
    } else throw new IllegalArgumentException(s"classpath entry $file does not exist")
  }

  private def inOrg(org: String, root: String): Boolean = org == root || org.startsWith(root + ".")

  /** True for an artifact of the AWS SDK organization or one of its sub-organizations. */
  def isAwsSdk(m: Module): Boolean = inOrg(m.organization, awsOrg)

  /** True for url-connection-client of the AWS SDK organization, at any revision. */
  def isRequiredHttpClient(m: Module): Boolean =
    m.organization == awsOrg && m.name == requiredHttpClientName

  /** Why `m` is forbidden on a fenced Runtime classpath, or None. */
  def forbidden(m: Module): Option[String] = {
    val org = m.organization
    if (inOrg(org, "io.netty")) Some("Netty")
    else if (inOrg(org, crtOrg)) Some("AWS Common Runtime (CRT)")
    else if (org == awsOrg && m.name.endsWith("-client") && m.name != requiredHttpClientName)
      Some(s"AWS SDK HTTP client other than $requiredHttpClientName")
    else if (org.startsWith("org.apache.httpcomponents")) Some("Apache HttpComponents")
    else if (inOrg(org, "org.mockito")) Some("Mockito")
    else None
  }

  /** The modules of the entries that carry one. */
  def modules(entries: Seq[Entry]): Seq[Module] = entries.flatMap(_.module)

  /** One problem per entry without a moduleID. */
  def unidentifiedProblems(project: String, entries: Seq[Entry]): List[String] =
    entries.collect { case Entry(file, None, _) =>
      s"$project: classpath entry $file has no moduleID attribute"
    }.toList

  /** True for an entry whose module is url-connection-client of the AWS SDK organization. */
  private def isRequiredEntry(e: Entry): Boolean = e.module.exists(isRequiredHttpClient)

  /** One problem per entry, other than url-connection-client, that registers an AWS SDK HTTP
    * service; and one when url-connection-client does not register exactly the synchronous one
    * (then the scan itself cannot be trusted).
    */
  def httpServiceProblems(project: String, entries: Seq[Entry]): List[String] = {
    val providers = entries.collect {
      case e @ Entry(file, m, services) if services.nonEmpty && !isRequiredEntry(e) =>
        s"$project: $file (${m.fold("no moduleID")(_.toString)}) registers the AWS SDK HTTP " +
          s"service(s) ${services.mkString(", ")}; only $awsOrg:$requiredHttpClientName may"
    }
    val required = entries.collect {
      case e @ Entry(file, _, services) if isRequiredEntry(e) && services != Seq(syncHttpService) =>
        s"$project: $file registers $services, expected exactly $syncHttpService"
    }
    (providers ++ required).toList
  }

  /** Problems on the Runtime classpath of one fenced module. */
  def fencedProblems(project: String, entries: Seq[Entry]): List[String] = {
    val ms = modules(entries).distinct
    val bad = ms.flatMap(m => forbidden(m).map(why => s"$project: $m ($why)"))
    val missing =
      if (ms.exists(isRequiredHttpClient)) Nil
      else List(s"$project: $awsOrg:$requiredHttpClientName is not on the Runtime classpath")
    unidentifiedProblems(project, entries) ++ bad ++ missing ++ httpServiceProblems(
      project,
      entries
    )
  }

  /** Problems on the Runtime classpath of one module that must stay free of the AWS SDK. */
  def awsFreeProblems(project: String, entries: Seq[Entry]): List[String] =
    unidentifiedProblems(project, entries) ++
      modules(entries).distinct
        .filter(isAwsSdk)
        .map(m =>
          s"$project: $m is an AWS SDK artifact; only storage, rag and services carry it"
        ) ++
      entries.collect {
        case Entry(file, _, services) if services.nonEmpty =>
          s"$project: $file registers the AWS SDK HTTP service(s) ${services.mkString(", ")}; " +
            "only storage, rag and services carry an AWS SDK HTTP client"
      }

  /** Every problem over the given classpaths, keyed by project name. A project named in
    * `fencedModules` or `awsFreeModules` that has no classpath entry is itself a problem.
    */
  def problems(
      fenced: Map[String, Seq[Entry]],
      awsFree: Map[String, Seq[Entry]]
  ): List[String] = {
    val absent = fencedModules.filterNot(fenced.contains).map(p => s"$p: not checked") ++
      awsFreeModules.filterNot(awsFree.contains).map(p => s"$p: not checked")
    absent.toList ++
      fencedModules.flatMap(p => fenced.get(p).toList.flatMap(fencedProblems(p, _))) ++
      awsFreeModules.flatMap(p => awsFree.get(p).toList.flatMap(awsFreeProblems(p, _)))
  }

  /** The provenance log for one project: a count line, then one `organization:name:revision` line
    * per distinct module (sorted), then one line per entry without a moduleID, then one line per
    * AWS SDK HTTP service registration (entry file and interface).
    */
  def report(project: String, entries: Seq[Entry]): List[String] = {
    val ms = modules(entries).distinct
    val header = s"httpClientFence: $project Runtime has ${entries.size} classpath entries, " +
      s"${ms.size} distinct modules"
    val lines = ms.map(_.toString).sorted.map(m => s"httpClientFence: $project module $m")
    val unknown = entries.collect { case Entry(file, None, _) =>
      s"httpClientFence: $project entry $file has no moduleID"
    }
    val services = entries.flatMap { e =>
      e.httpServices.map(i => s"httpClientFence: $project entry ${e.file} registers $i")
    }
    header :: (lines ++ unknown ++ services).toList
  }
}
