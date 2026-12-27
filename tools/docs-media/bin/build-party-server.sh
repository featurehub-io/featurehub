#!/bin/sh
# Builds the party server image the scenarios run against, from this checkout: featurehub/party-server:docs-media, for
# this Mac's own processor. Needs the "Building the image" tools in the README. Set MAVEN_REPO to a folder to keep the
# build's artifacts out of ~/.m2/repository, for example when another checkout is being built at the same time.
set -e
cd "$(dirname "$0")/../../.."
VERSION=${DOCS_MEDIA_VERSION:-$(sed 's/-.*//' current-rc.txt)}
case "$(uname -m)" in arm64|aarch64) PLATFORM=linux/arm64 ;; *) PLATFORM=linux/amd64 ;; esac
REPO=
if [ -n "$MAVEN_REPO" ]; then REPO="-Dmaven.repo.local=$MAVEN_REPO"; fi

# the build writes the published API files again, which only a release may change: put them back, unless they already had
# changes of yours
if [ -z "$(git status --porcelain infra/api-bucket)" ]; then
  ROOT=$PWD
  trap 'cd "$ROOT" && git checkout -q -- infra/api-bucket && git clean -fdq infra/api-bucket' EXIT
fi

(cd backend && mvn -q $REPO -f pom-first.xml install)
mvn $REPO -T4C -DskipTests -Dgib.disable=true clean install
# the version is what the Admin UI shows in its top bar, so the recordings show the release they are for
cd backend
mvn $REPO -f pom-packages.xml -pl ../admin-frontend,party-server -DskipTests -Dgib.disable=true \
  -Dmaven.gitcommitid.skip=true -Ddocker-cloud-build=true -Dapp.internal-image.skip=true \
  -Djib.from.platforms=$PLATFORM -Djib.to.image=featurehub/party-server:docs-media \
  -Dbuild.version="$VERSION" clean install
echo "Built featurehub/party-server:docs-media, showing version $VERSION"
