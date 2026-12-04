#!/bin/sh
BRANCH=$(git rev-parse --abbrev-ref HEAD)
# the Dockerfile builds the javascript SDK from this branch, or main if it has none. Its commit is passed in so docker
# rebuilds the SDK when it changes, rather than reusing the cached clone.
JSSDK_REPO=https://github.com/featurehub-io/featurehub-javascript-sdk.git
JSSDK_SHA=$(git ls-remote "$JSSDK_REPO" "refs/heads/$BRANCH" | cut -f1)
if [ -z "$JSSDK_SHA" ]; then
  JSSDK_SHA=$(git ls-remote "$JSSDK_REPO" refs/heads/main | cut -f1)
fi
echo "javascript sdk commit: ${JSSDK_SHA:-unknown}"
docker build --build-arg branch=${BRANCH} --build-arg jssdk_sha=${JSSDK_SHA:-unknown} -t featurehub/e2e-adk:1.0 --progress=plain .
