# Batch image (owner: build-engineer). Phase 13b, decision 11: the services assembly jar is the
# composition root for the batch entry points (loader, embedding worker, ER adjudication).
# Pins: Temurin JRE 17.0.20_8 on Ubuntu noble, by tag and digest (mirrored in project/Versions.scala).
# Runs as numeric non-root UID/GID 10001. Heap is a percentage of the container memory limit.
# Contract (review P13B-R1-06): java always runs the fixed dispatcher main class
# org.scholarchain.services.batch.BatchMain (defined by service-engineer, P13B-B6). The ECS task
# gives the run-time arguments as containerOverrides.command, which is appended to ENTRYPOINT and
# reaches BatchMain as "$@", after the main class, so no run-time argument is read as a JVM option.
# command[0] is the job family. BatchMain (in the services jar) allowlists exactly the families
# loader, embedding (run only as the embedding-worker ECS service) and entity-resolution, and exits
# non-zero on anything else, including no arguments. sh expands only $JAVA_OPTS; "$@" passes the
# run-time arguments through unchanged (no word splitting, no globbing). "scholarchain-batch" is
# $0 for sh. No CMD.
FROM eclipse-temurin:17.0.20_8-jre-noble@sha256:39d618b8fda3408cfe792db2b666c0e3db8ea4ae263ab4d0c3805933e5355f45

RUN groupadd --gid 10001 scholarchain \
 && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin scholarchain

WORKDIR /opt/scholarchain
COPY --chown=10001:10001 services.jar /opt/scholarchain/services.jar

USER 10001:10001

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=25.0 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -cp /opt/scholarchain/services.jar org.scholarchain.services.batch.BatchMain \"$@\"", "scholarchain-batch"]
