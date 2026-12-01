#!/bin/sh
# Builds featurehub/flutter_web.
#   sh make-image.sh        build for this machine's platform only and load it into the local Docker, for testing
#   sh make-image.sh push   build linux/amd64 and linux/arm64 and push both, as one tag, to Docker Hub and the
#                           demohub registry
# --pull always starts from the current debian:trixie, so each release picks up the Debian security fixes.
set -e
VERSION=1.15
PLATFORMS=linux/amd64,linux/arm64
IMAGE=featurehub/flutter_web:${VERSION}
GCP_IMAGE=us-central1-docker.pkg.dev/demohub-283022/demohub/build-images/flutter-build:${VERSION}
cd "$(dirname "$0")"

if [ "$1" = "push" ]; then
  # a multi-platform push needs a builder that supports it (Docker Desktop with the containerd image store, or one
  # made with: docker buildx create --name fh-multiarch --driver docker-container --use)
  docker buildx build --platform "$PLATFORMS" --pull -t "$IMAGE" -t "$GCP_IMAGE" --push .
  docker buildx imagetools inspect "$IMAGE"
else
  docker buildx build --pull -t "$IMAGE" --load .
fi
