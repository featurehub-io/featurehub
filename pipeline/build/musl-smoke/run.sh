#!/bin/sh
# Runs MuslSmoke.java inside the pinned Alpine (musl) Temurin JDK image against the party-server runtime classpath,
# which is a superset of every other server image's native libraries (NATS, Kafka, Pub/Sub, DB drivers).
#
# Requires backend/party-server to have been built (mvn install). Usage:
#   sh pipeline/build/musl-smoke/run.sh [linux/amd64|linux/arm64]
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
PLATFORM=${1:-}
# keep in step with app.baseimage.name in backend/tile-app/tile.xml (same Temurin release, JDK variant so we can
# launch a .java source file directly)
IMAGE=${MUSL_SMOKE_IMAGE:-eclipse-temurin:25-jdk-alpine@sha256:22edbb1021420ae6e248519d1af07577742314d67d4c60fcbb2e285b7e47fa78}
LIB=$(mktemp -d)
trap 'rm -rf "$LIB"' EXIT

(cd "$ROOT/backend/party-server" && mvn -q -B dependency:copy-dependencies -Dgib.disable=true \
  -DincludeScope=runtime -DoutputDirectory="$LIB")
echo "$(ls "$LIB" | wc -l | tr -d ' ') runtime jars"
# snappy-java is pinned in backend/eventing-kafka/pom.xml because the version kafka-clients brings has no x86_64 musl
# native library. Fail if something else resolved, keep this in step with that pom.
SNAPPY=1.1.10.12
if [ ! -f "$LIB/snappy-java-$SNAPPY.jar" ]; then
  echo "expected snappy-java-$SNAPPY.jar on the runtime classpath, found: $(cd "$LIB" && echo snappy-java-*.jar)" >&2
  exit 1
fi
echo "snappy-java $SNAPPY resolved"
# lz4-java is pinned in the same pom because the version kafka-clients brings has fixable CVEs.
LZ4=1.11.4
if [ ! -f "$LIB/lz4-java-$LZ4.jar" ]; then
  echo "expected lz4-java-$LZ4.jar on the runtime classpath, found: $(cd "$LIB" && echo lz4-java-*.jar)" >&2
  exit 1
fi
echo "lz4-java $LZ4 resolved"

PLATFORM_ARG=""
if [ -n "$PLATFORM" ]; then PLATFORM_ARG="--platform $PLATFORM"; fi

# same JVM flag the images use, see tile-app/tile.xml
docker run --rm $PLATFORM_ARG -v "$LIB:/lib-smoke:ro" -v "$HERE:/smoke:ro" "$IMAGE" \
  java -Dorg.bouncycastle.native.cpu_variant=java -cp '/lib-smoke/*' /smoke/MuslSmoke.java
