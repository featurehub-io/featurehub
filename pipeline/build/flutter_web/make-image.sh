#!/bin/sh
# Builds the image for linux/amd64 and linux/arm64, so it runs natively on both (Apple silicon included).
# With no argument it loads both into the local image store (Docker Desktop's containerd store is needed for that).
# "sh make-image.sh --push" builds and pushes both tags as multi-arch images instead: that needs the containerd store
# too, or a docker-container builder (see README.md).
VERSION=1.15
OUTPUT=--load
if [ "$1" = "--push" ]; then
  OUTPUT=--push
fi
# --pull starts from the current debian:trixie, and --no-cache reruns the apt-get upgrade even when that image hasn't
# changed, so each build picks up the Debian security fixes published since the last one
docker buildx build --platform linux/amd64,linux/arm64 --pull --no-cache $OUTPUT \
  -t featurehub/flutter_web:${VERSION} \
  -t us-central1-docker.pkg.dev/demohub-283022/demohub/build-images/flutter-build:${VERSION} .
