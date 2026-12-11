#!/bin/bash
# Runs the Admin UI browser tests in the e2e build. The build's server-urls.sh gives FEATUREHUB_BASE_URL, where MR
# (and so the Admin UI) is. Reports go to /app/logs, which the build keeps.
if [ -f /opt/config/server-urls.sh ]; then
  source /opt/config/server-urls.sh
fi
export FEATUREHUB_ADMIN_URL=${FEATUREHUB_ADMIN_URL:-$FEATUREHUB_BASE_URL}
echo "Admin UI browser tests against $FEATUREHUB_ADMIN_URL"
mkdir -p /app/logs
PLAYWRIGHT_HTML_OUTPUT_DIR=/app/logs/report pnpm exec playwright test --reporter=list,html --output=/app/logs/test-results
