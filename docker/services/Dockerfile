# Local services image (owner: build-engineer).
# Pins: Temurin JRE 17.0.20_8 on Ubuntu noble, by tag and digest (mirrored in project/Versions.scala).
# Runs as numeric non-root UID/GID 10001. Heap is a percentage of the container memory limit.
# `java -jar` starts the assembly manifest's Main-Class, org.scholarchain.services.Main (the HTTP
# service). build.sbt sets it for services (Compile / mainClass and assembly / mainClass), because sbt
# discovers two mains there; the batch image runs batch.BatchMain with -cp instead.
FROM eclipse-temurin:17.0.20_8-jre-noble@sha256:39d618b8fda3408cfe792db2b666c0e3db8ea4ae263ab4d0c3805933e5355f45

RUN groupadd --gid 10001 scholarchain \
 && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin scholarchain

WORKDIR /opt/scholarchain
COPY --chown=10001:10001 services.jar /opt/scholarchain/services.jar

USER 10001:10001

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=25.0 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /opt/scholarchain/services.jar"]
