#!/bin/sh
# Updates the pinned eclipse-temurin multi-arch index digests used by every FeatureHub server image
# (backend/tile-app, backend/tile-app-with-ui, pipeline/build/base_party) and by the musl smoke test (JDK variant of
# the same release). If base_party changes, bump its tag and push it (see pipeline/build/base_party/README.adoc).
# Prints the new JRE digest, or nothing changes if they are already current.
#
# Usage: sh bump-temurin-digest.sh [<jre digest> <jdk digest>]
# Without arguments it resolves the current digests of the tags, which requires docker buildx. The weekly workflow
# passes the digests it scanned and smoke tested so the pull request contains exactly those.
set -e
ROOT=$(cd "$(dirname "$0")/../.." && pwd)

digest() {
  docker buildx imagetools inspect "$1" --format '{{.Manifest.Digest}}'
}

JRE=${1:-$(digest eclipse-temurin:25-jre-alpine)}
JDK=${2:-$(digest eclipse-temurin:25-jdk-alpine)}
for d in "$JRE" "$JDK"; do
  echo "$d" | grep -Eq '^sha256:[a-f0-9]{64}$' || { echo "not a sha256 digest: '$d'" >&2; exit 1; }
done

for tile in "$ROOT/backend/tile-app/tile.xml" "$ROOT/backend/tile-app-with-ui/tile.xml" \
  "$ROOT/pipeline/build/base_party/Dockerfile"; do
  sed -i.bak "s#eclipse-temurin:25-jre-alpine@sha256:[a-f0-9]*#eclipse-temurin:25-jre-alpine@$JRE#" "$tile" && rm "$tile.bak"
done
SMOKE="$ROOT/pipeline/build/musl-smoke/run.sh"
sed -i.bak "s#eclipse-temurin:25-jdk-alpine@sha256:[a-f0-9]*#eclipse-temurin:25-jdk-alpine@$JDK#" "$SMOKE" && rm "$SMOKE.bak"

echo "$JRE"
