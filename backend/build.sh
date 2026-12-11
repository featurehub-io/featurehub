#!/bin/bash
# make sure you have built all artifacts first
RELEASE_IMPORTS="$HOME/.featurehub/release-imports.sh"
if [ -f "$RELEASE_IMPORTS" ]; then
  echo "Loading $RELEASE_IMPORTS"
  # auto-export every variable it sets so mvn and other child processes see them
  set -a
  source "$RELEASE_IMPORTS"
  set +a
fi
if [ $# -eq 0 ]
  then
    VERSION=`cat ../current-rc.txt`
else
  VERSION=$1
fi
if [[ $VERSION == *"-"* ]]; then
  echo "Is RC, not also tagging latest"
else
  echo "Is not RC, tagging latest"
  BUILD_PARAMS="$BUILD_PARAMS -Djib.to.tags=latest"
fi
DOCKER_PREFIX="${OVERRIDE_DOCKER_PREFIX:-featurehub}"
mvn -f pom-packages.xml -Dmaven.gitcommitid.skip=true -DskipTests $BUILD_PARAMS -Dapp.baseimage.prefix=docker:// -Ddocker.project.prefix=$DOCKER_PREFIX -Ddocker-cloud-build=true -Dbuild.version=$VERSION clean install && git add ../infra/api-bucket/files

