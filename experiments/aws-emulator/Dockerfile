# AWS Emulator image for the ScholarChain bonus rehearsal (BONUS-EMU-WO-01).
#
# This is an experiment harness under experiments/ (owner: experiment-engineer), NOT project
# packaging (docker/** is build-engineer's). The human builds and runs it; no agent does.
#
# Source: the documented Dockerfile in "Getting started with Docker",
#   https://docs.aws.amazon.com/emulator/latest/userguide/getting-started-docker.html
# with ONE change: the package is pinned to an exact version instead of the floating
# LTS/latest/aws-emulator-<arch>.rpm, using the versioned file name documented in "Versions and
# compatibility", "Finding and installing a specific version":
#   https://docs.aws.amazon.com/emulator/latest/userguide/versioning.html
#   RPM package (aarch64) - .../LTS/aws-emulator-<version>-1-aarch64.rpm
#   RPM package (x86_64)  - .../LTS/aws-emulator-<version>-1-x86_64.rpm
#
# Pinned version: 1.0.523, the newest release on https://github.com/aws/aws-emulator/releases when
# this file was written (tag v1.0.523, published 2026-11-19T12:09:08Z). Not verified by the agent:
# that this version is listed in https://downloads.aws.com/aws-emulator/packages/aws-emulator/LTS/versions.json
# (the human checks it before building; README.md step 2). A different version is a build argument,
# and the human records the version actually built (README.md step 3).
#
# Architecture: the default is aarch64 (Apple silicon, the machine this was written on reports
# arm64). On an Intel machine build with --build-arg EMULATOR_ARCH=x86_64.
#
# Downloads at build time (the human approves them knowingly, README.md):
#   - the base image public.ecr.aws/amazonlinux/amazonlinux:2023-minimal (tag, not digest-pinned)
#   - the emulator RPM from downloads.aws.com
FROM public.ecr.aws/amazonlinux/amazonlinux:2023-minimal

ARG EMULATOR_VERSION=1.0.523
ARG EMULATOR_ARCH=aarch64
# Optional: the expected sha256 of the RPM. Empty skips the comparison (the hash is still printed).
ARG EMULATOR_RPM_SHA256=

ADD https://downloads.aws.com/aws-emulator/packages/aws-emulator/LTS/aws-emulator-${EMULATOR_VERSION}-1-${EMULATOR_ARCH}.rpm /tmp/aws-emulator.rpm

# Rail R6 at build time too (review BONUS-EMU-WO-01 R1 finding 8): the `aws-emulator -v` below runs
# with telemetry off ("Set EMULATOR_TELEMETRY to off before you start the emulator", telemetry.html).
# The run commands in README.md still pass --telemetry off and -e EMULATOR_TELEMETRY=off as well.
ENV EMULATOR_TELEMETRY=off

# As documented, plus: print the RPM hash, compare it when EMULATOR_RPM_SHA256 is given, and print
# the installed version (aws-emulator -v) so the build log records what was installed.
RUN set -e; \
    if command -v sha256sum >/dev/null 2>&1; then \
      actual="$(sha256sum /tmp/aws-emulator.rpm | cut -d' ' -f1)"; \
      echo "aws-emulator rpm sha256 ${actual}"; \
      if [ -n "${EMULATOR_RPM_SHA256}" ] && [ "${actual}" != "${EMULATOR_RPM_SHA256}" ]; then \
        echo "rpm sha256 mismatch: expected ${EMULATOR_RPM_SHA256}" >&2; exit 1; \
      fi; \
    fi; \
    rpm -i /tmp/aws-emulator.rpm && rm /tmp/aws-emulator.rpm \
    && mkdir -p /home/emulator && chown 1000 /home/emulator \
    && aws-emulator -v

USER 1000
ENV HOME=/home/emulator
EXPOSE 9297
ENTRYPOINT ["aws-emulator", "-b", "0.0.0.0"]
