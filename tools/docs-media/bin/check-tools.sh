#!/bin/bash
# Checks this Mac has what bin/run.sh needs, and says how to get what is missing. It installs nothing itself.
MISSING=0
need() { # command, how to get it
  if ! command -v "$1" >/dev/null 2>&1; then echo "Missing $1: $2"; MISSING=1; fi
}
cd "$(dirname "$0")/.."
need node "brew install node"
need pnpm "brew install pnpm"
need uv "brew install uv"
need ffmpeg "brew install ffmpeg"
need curl "it comes with macOS"
need docker "install Docker Desktop from https://docs.docker.com/desktop/setup/install/mac-install/"
if command -v docker >/dev/null 2>&1 && ! docker info >/dev/null 2>&1; then echo "Docker is not running: start Docker Desktop"; MISSING=1; fi
if command -v ffmpeg >/dev/null 2>&1 && ! ffmpeg -hide_banner -encoders 2>/dev/null | grep -q libx264; then
  echo "This ffmpeg can't make H.264 video: brew install ffmpeg"; MISSING=1
fi
if [ -d node_modules ] && ! node -e "process.exit(require('fs').existsSync(require('@playwright/test').chromium.executablePath()) ? 0 : 1)" 2>/dev/null; then
  echo "Missing Playwright's browser: pnpm exec playwright install chromium"; MISSING=1
fi
exit $MISSING
