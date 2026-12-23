#!/bin/bash
# Runs the admin app's static analysis and tests. It runs inside the featurehub/flutter_web image, with admin-frontend
# mounted at /opt/app, and is used by .github/workflows/admin-frontend-tests.yml. Generate the Dart API clients first
# (app_mr_layer and releases_api, with Maven). Locally:
#
#   docker run --rm -v $PWD/admin-frontend:/opt/app --entrypoint /bin/bash featurehub/flutter_web:<tag> /opt/app/build/test.sh
set -euo pipefail
cd /opt/app

flutter --version

for pkg in app_mr_layer releases_api; do
  if [ ! -f "$pkg/lib/api.dart" ]; then
    echo "$pkg/lib/api.dart is missing: generate the Dart API clients with Maven first" >&2
    exit 1
  fi
done

(cd app_mr_layer && flutter pub get)
(cd releases_api && flutter pub get)

# the copies of third-party packages the app depends on by path (third_party/README.md) are checked too
for pkg in third_party/*/; do
  (cd "$pkg" && flutter pub get && flutter analyze --no-fatal-infos --no-fatal-warnings)
done

cd open_admin_app
flutter pub get

# errors fail the build; warnings and infos are reported but don't, until the existing ones are cleaned up
flutter analyze --no-fatal-infos --no-fatal-warnings
flutter test --reporter expanded
