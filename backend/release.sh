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
echo mvn -f pom-packages.xml -DskipTests $BUILD_PARAMS -Ddocker.project.prefix=$DOCKER_PREFIX -Dcloud-build=true -Dbuild.version=$VERSION clean install
while true; do
    read -p "Are you sure you wish to release (y/n): " yn
    case $yn in
        [Yy]* ) mvn -f pom-packages.xml -DskipTests $BUILD_PARAMS -Ddocker.project.prefix=$DOCKER_PREFIX -Dcloud-build=true -Dbuild.version=$VERSION -Dgib.disable=true -Dmaven.gitcommitid.skip=true clean install; git add ../infra/api-bucket/files; break;;
        [Nn]* ) exit;;
        * ) echo "Please answer yes or no.";;
    esac
done


