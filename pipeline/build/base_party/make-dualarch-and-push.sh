#!/bin/sh
# Builds and pushes featurehub/base_party for amd64 and arm64. Bump the tag together with app.baseimage in
# backend/party-server/pom.xml whenever the Dockerfile changes.
set -e
cd "$(dirname "$0")"
docker buildx create --use  --name party-builder
docker buildx build $DOCKER_OPTS --platform linux/amd64,linux/arm64 . -t featurehub/base_party:2.3 --push
docker buildx rm party-builder
