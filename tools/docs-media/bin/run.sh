#!/bin/bash
# Makes the documentation's screenshots and videos, each time from an empty party server that is thrown away after.
#
#   bin/run.sh                         everything: screenshots in both themes, then the videos
#   bin/run.sh screenshots             only the screenshots
#   bin/run.sh videos features         only the videos of one area (a folder in scenarios/)
#   bin/run.sh screenshots features/02 only the scenarios whose path contains this
#
# DOCS_MEDIA_IMAGE    the party server to use (default featurehub/party-server:docs-media, from bin/build-party-server.sh)
# DOCS_MEDIA_VIDEOS   where the videos go (default $HOME/projects/fh/videos)
# DOCS_MEDIA_KEYCLOAK_IMAGE  the Keycloak to use for single sign-on (default: see src/settings.ts)
# DOCS_MEDIA_PORT     the first of the ports to use: light, dark and video have one each (default 18085),
#                     and others one, two and three thousand higher
set -euo pipefail
cd "$(dirname "$0")/.."

WHAT=all
case "${1:-}" in screenshots|videos|all) WHAT=$1; shift ;; esac
FILTER=("$@")
IMAGE=${DOCS_MEDIA_IMAGE:-featurehub/party-server:docs-media}
PORT=${DOCS_MEDIA_PORT:-18085}
LOGS=$(mktemp -d)

bin/check-tools.sh
docker image inspect "$IMAGE" >/dev/null 2>&1 || { echo "There is no image $IMAGE: run bin/build-party-server.sh first"; exit 1; }
[ -d node_modules ] || pnpm install --frozen-lockfile

# what the scenarios about single sign-on start themselves has this label
export DOCS_MEDIA_RUN=$$ DOCS_MEDIA_IMAGE=$IMAGE

# only ever the containers this run started
STARTED=()
cleanup() {
  for C in ${STARTED[@]+"${STARTED[@]}"} $(docker ps -aq --filter "label=docs-media-run=$$"); do docker rm -fv "$C" >/dev/null 2>&1 || true; done
  for N in $(docker network ls -q --filter "label=docs-media-run=$$"); do docker network rm "$N" >/dev/null 2>&1 || true; done
  for V in $(docker volume ls -q --filter "label=docs-media-run=$$"); do docker volume rm "$V" >/dev/null 2>&1 || true; done
  rm -rf "$LOGS"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

start() { # mode port
  local NAME="docs-media-$1-$$"
  STARTED+=("$NAME")
  # what it sends to other systems goes to the stand-in for them, src/receiver.ts, which listens while a scenario needs it
  docker run -d --name "$NAME" -p "127.0.0.1:$2:8085" --add-host host.docker.internal:host-gateway \
    -e "JAVA_TOOL_OPTIONS=-Dhttp.proxyHost=host.docker.internal -Dhttp.proxyPort=$(($2 + 1000))" \
    -e "webhooks.encryption.password=docs-media-only" -e "mr.scheduled-rollout.test-tick-now=true" \
    -e "testing-api-enabled=true" "$IMAGE" >/dev/null
}

ready() { # mode port
  for _ in $(seq 1 120); do
    if curl -fsS -o /dev/null "http://localhost:$2/mr-api/initialize" 2>/dev/null \
      || [ "$(curl -s -o /dev/null -w '%{http_code}' "http://localhost:$2/mr-api/initialize")" = 404 ]; then return 0; fi
    sleep 0.5
  done
  echo "The $1 party server did not start:"; docker logs --tail 40 "docs-media-$1-$$"; return 1
}

play() { # mode port
  ready "$1" "$2"
  DOCS_MEDIA_MODE=$1 FEATUREHUB_ADMIN_URL="http://localhost:$2" \
    pnpm exec playwright test --output "test-results/$1-$2" ${FILTER[@]+"${FILTER[@]}"}
}

FAILED=0
if [ "$WHAT" != videos ]; then start light "$PORT"; start dark $((PORT + 1)); fi
if [ "$WHAT" != screenshots ]; then start video $((PORT + 2)); fi

if [ "$WHAT" != videos ]; then
  # both themes at once, each with a server of its own
  play light "$PORT" >"$LOGS/light" 2>&1 & LIGHT=$!
  play dark $((PORT + 1)) >"$LOGS/dark" 2>&1 & DARK=$!
  wait $LIGHT || FAILED=1
  echo "== Screenshots, light"; cat "$LOGS/light"
  wait $DARK || FAILED=1
  echo "== Screenshots, dark"; cat "$LOGS/dark"
fi
if [ "$WHAT" != screenshots ]; then
  # on its own, so nothing else makes the recording stutter
  echo "== Videos"; play video $((PORT + 2)) || FAILED=1
fi
exit $FAILED
