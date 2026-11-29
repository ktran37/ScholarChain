package org.scholarchain.services

import java.nio.file.Paths as JPaths

import org.scholarchain.core.config.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.services.api.ServiceRole
import org.scholarchain.services.app.{LogSink, ServiceSettings}
import org.scholarchain.services.auth.{LocalFileTokenSource, SecretsManagerTokenSource, TokenSource}
import org.scholarchain.services.deployed.{Access, DeployedComposition, DeployedRules}
import org.scholarchain.services.http.HttpHost
import org.scholarchain.storage.api.SecretReader

/** How the process is started (environment, read once by `Main`):
  *   - `SCHOLARCHAIN_SERVICES_MODE`: `local` or `deployed` (default `deployed`, the fail-closed
  *     choice).
  *   - `local`: configuration `services-local.conf` (classpath) with the `SCHOLARCHAIN_*` overlay;
  *     token from the file named by `SCHOLARCHAIN_API_TOKEN_FILE` (a copy of
  *     `modules/services/local/api-token.example` kept outside the repository); binds `127.0.0.1`
  *     by default.
  *   - `deployed`: configuration from `SCHOLARCHAIN_*` variables only (the provider switches
  *     default to `anthropic` and `voyage` when unset, `DeployedRules`); token from Secrets Manager
  *     by `secrets.apiTokenSecretId`. Without that reference the process refuses to start the
  *     authenticated routes and exits. `DeployedComposition` builds the live ports and model
  *     clients after the deployed refusals (no endpoint override, default base URLs only, no
  *     localhost queue URL). Binds `0.0.0.0` by default.
  *   - `SCHOLARCHAIN_SERVICES_ROLE` (P10-LATE-01a): `all`, `api` or `graph` (default `all` when
  *     unset or empty), the routes this process serves (`api.ServiceRole`, `Routes.forRole`). The
  *     same image runs as two ECS services: `api` (every route except
  *     `GET /v1/graph/nodes/{nodeId}` and `GET /v1/graph/nodes/{nodeId}/neighbors`) and `graph`
  *     (only those two, plus `/healthz`, `/readyz` and `/metrics`). A route the role does not serve
  *     answers like an unknown route (404 `ROUTE_NOT_FOUND`). Authentication, scopes, readiness,
  *     the probe listener, the error model and the metrics are the same in every role. Any other
  *     value is refused at startup (`RoleRefusal`), checked right after the mode. The `started`
  *     line names the role.
  *   - `SCHOLARCHAIN_SERVICES_HOST`, `SCHOLARCHAIN_SERVICES_PORT` (default 8080).
  *   - `SCHOLARCHAIN_SERVICES_PROBE_PORT` (optional, no default): a second listener that serves
  *     only `/healthz` and `/readyz`, for probes that must not share threads with client
  *     connections (P10-repair-02 finding 1). Unset: probes are served on the main port. A probe
  *     port equal to the main port (other than 0, an ephemeral port) is refused at startup.
  *   - `SCHOLARCHAIN_SERVICES_PROBE_HOST` (optional): the probe listener's bind address (default:
  *     the main host), for example a private address the clients cannot reach (P10-repair-03,
  *     R3-2). Only read together with a probe port.
  *   - A listener that cannot be bound (address in use, unknown host) is refused like any other
  *     startup problem: one `startup_refused` line with a fixed reason, exit 2, no stack trace, and
  *     no listener left bound.
  */
object Startup {

  enum Mode {
    case local, deployed
  }

  def mode(env: Map[String, String]): Either[String, Mode] =
    env.get("SCHOLARCHAIN_SERVICES_MODE").filter(_.nonEmpty).getOrElse("deployed") match {
      case "local"    => Right(Mode.local)
      case "deployed" => Right(Mode.deployed)
      case _          => Left("SCHOLARCHAIN_SERVICES_MODE must be local or deployed")
    }

  val RoleRefusal: String = "SCHOLARCHAIN_SERVICES_ROLE must be all, api or graph"

  /** The process role (`SCHOLARCHAIN_SERVICES_ROLE`); unset or empty is `all`. */
  def role(env: Map[String, String]): Either[String, ServiceRole] =
    env.get("SCHOLARCHAIN_SERVICES_ROLE").filter(_.nonEmpty).getOrElse("all") match {
      case "all"   => Right(ServiceRole.all)
      case "api"   => Right(ServiceRole.api)
      case "graph" => Right(ServiceRole.graph)
      case _       => Left(RoleRefusal)
    }

  /** The `started` log line (`Main`): the bound port, the probe port (or null) and the role. */
  def startedLine(port: Int, probePort: Option[Int], role: ServiceRole): String =
    ujson.write(
      ujson.Obj(
        "event" -> "started",
        "port" -> port,
        "probePort" -> probePort.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
        "role" -> role.toString
      )
    )

  def config(mode: Mode, env: Map[String, String]): Either[String, ScholarChainConfig] =
    mode match {
      case Mode.local    => ServiceComposition.localConfig(env)
      case Mode.deployed =>
        ConfigLoader
          .fromEnvironment(DeployedRules.withServiceProviderDefaults(env))
          .left
          .map(vs =>
            "configuration invalid: " + vs.take(5).map(v => s"${v.path} ${v.code}").mkString("; ")
          )
    }

  /** The token source of a mode. Deployed without `secrets.apiTokenSecretId`: refused (the
    * authenticated `/v1` routes never start without the reference; no substitute token).
    */
  def tokenSource(
      mode: Mode,
      config: ScholarChainConfig,
      env: Map[String, String],
      secrets: Option[SecretReader] = None
  ): Either[String, TokenSource] =
    mode match {
      case Mode.local =>
        env
          .get("SCHOLARCHAIN_API_TOKEN_FILE")
          .filter(_.nonEmpty)
          .map(p => new LocalFileTokenSource(JPaths.get(p)))
          .toRight("local mode needs SCHOLARCHAIN_API_TOKEN_FILE (a copy of api-token.example)")
      case Mode.deployed =>
        config.secrets.apiTokenSecretId
          .toRight(DeployedTokenRefusal)
          .flatMap(id =>
            secrets
              .toRight("deployed mode reads the API token through the storage secret reader")
              .map(r => new SecretsManagerTokenSource(id, r))
          )
    }

  /** The optional probe port (`SCHOLARCHAIN_SERVICES_PROBE_PORT`, 0..65535). */
  def probePort(env: Map[String, String]): Either[String, Option[Int]] =
    env.get("SCHOLARCHAIN_SERVICES_PROBE_PORT").filter(_.nonEmpty) match {
      case None    => Right(None)
      case Some(v) =>
        v.toIntOption
          .filter(p => p >= 0 && p <= 65535)
          .map(Some(_))
          .toRight("SCHOLARCHAIN_SERVICES_PROBE_PORT must be 0..65535")
    }

  /** The optional probe listener: (bind host, port). The host is `SCHOLARCHAIN_SERVICES_PROBE_HOST`
    * when set, else `None` (the main host). A port equal to `mainPort` (other than 0) is refused.
    */
  def probeListener(
      env: Map[String, String],
      mainPort: Int
  ): Either[String, Option[(Option[String], Int)]] =
    probePort(env).flatMap {
      case None                               => Right(None)
      case Some(p) if p != 0 && p == mainPort =>
        Left("SCHOLARCHAIN_SERVICES_PROBE_PORT must differ from SCHOLARCHAIN_SERVICES_PORT")
      case Some(p) =>
        Right(Some((env.get("SCHOLARCHAIN_SERVICES_PROBE_HOST").filter(_.nonEmpty), p)))
    }

  /** Binds a composed runtime; on a refused bind the runtime is stopped and the fixed reason
    * returned (`Main` logs it as `startup_refused` and exits 2).
    */
  def serve(
      rt: ServiceRuntime,
      host: String,
      port: Int,
      probe: Option[(Option[String], Int)]
  ): Either[String, Int] =
    rt.bind(host, port, probe.map(_._2), probe.flatMap(_._1)).left.map { why =>
      rt.stop(); why
    }

  def bind(mode: Mode, env: Map[String, String]): Either[String, (String, Int)] = {
    val host = env
      .get("SCHOLARCHAIN_SERVICES_HOST")
      .filter(_.nonEmpty)
      .getOrElse(if (mode == Mode.local) "127.0.0.1" else "0.0.0.0")
    env.get("SCHOLARCHAIN_SERVICES_PORT").filter(_.nonEmpty).getOrElse("8080").toIntOption match {
      case Some(p) if p >= 0 && p <= 65535 => Right((host, p))
      case _                               => Left("SCHOLARCHAIN_SERVICES_PORT must be 0..65535")
    }
  }

  /** Composes a runtime for `env`; the error is a fixed text without values.
    *
    * Order of the checks (the first failing one is reported): mode, role, configuration, the token
    * source, the bind address and port, the probe listener, then the composition. The token source
    * comes before the bind parsing in both modes, as before P13B-B6 (review P13B-R7-08): local mode
    * checks `SCHOLARCHAIN_API_TOKEN_FILE`; deployed mode checks that `secrets.apiTokenSecretId` is
    * configured (the Secrets Manager source itself is built by `DeployedComposition` over the
    * storage secret reader, after the deployed refusals).
    *
    * `access` is a test seam (P10-LATE-01a, review condition C1): the deployed composition's client
    * access, `Access.Deployed` unless a test passes `Access.Stub` (local stubs only). `Main` never
    * sets it. Local mode ignores it.
    */
  def compose(
      env: Map[String, String],
      log: LogSink,
      access: Access = Access.Deployed
  ): Either[String, (ServiceRuntime, String, Int, Option[(Option[String], Int)])] =
    for {
      m <- mode(env)
      r <- role(env)
      c <- config(m, env)
      localTokens <- m match {
        case Mode.local    => tokenSource(m, c, env).map(Some(_))
        case Mode.deployed =>
          c.secrets.apiTokenSecretId.map(_ => None).toRight(DeployedTokenRefusal)
      }
      hp <- bind(m, env)
      pp <- probeListener(env, hp._2)
      rt <- localTokens match {
        case Some(tokens) =>
          ServiceComposition.build(
            RuntimeInputs(c, ServiceSettings.from(c), tokens, log = log, role = r)
          )
        // P13B-B6: the live ports, the model clients and the Secrets Manager token source; the
        // deployed refusals run before any client is built
        case None => DeployedComposition.compose(c, access, log, role = r)
      }
    } yield (rt, hp._1, hp._2, pp)

  val DeployedTokenRefusal: String =
    "refusing to start the authenticated /v1 routes: secrets.apiTokenSecretId is not configured"
}

/** Process entry point (the assembly's `Main-Class`). */
object Main {
  private def refuse(why: String): Nothing = {
    LogSink.stderr.line(ujson.write(ujson.Obj("event" -> "startup_refused", "reason" -> why)))
    sys.exit(2)
  }

  def main(args: Array[String]): Unit = {
    Startup.compose(sys.env, LogSink.stderr) match {
      case Left(why)                      => refuse(why)
      case Right((rt, host, port, probe)) =>
        // JDK httpserver connection bounds from the settings (read by the JDK when its first
        // server is created, so set before `start`): a slow client cannot hold a connection
        // forever, and a queued request is answered before `maxReqTime` (LOW 7)
        val s = rt.settings
        HttpHost
          .jdkLimitProperties(s.httpMaxRequestSeconds, s.httpMaxResponseSeconds, s.httpIdleSeconds)
          .foreach((k, v) => System.setProperty(k, v))
        val bound = Startup.serve(rt, host, port, probe).fold(refuse, identity)
        LogSink.stderr.line(Startup.startedLine(bound, rt.probePort, rt.role))
        Runtime.getRuntime.addShutdownHook(new Thread(() => rt.stop(), "services-shutdown"))
        Thread.currentThread().join()
    }
  }
}
