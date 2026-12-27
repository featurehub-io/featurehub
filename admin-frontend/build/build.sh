#!/bin/bash
echo started
ls -l
set -exo pipefail
echo flutter home is $FLUTTER
#echo "1.21.0-8.0.pre.110" > $FLUTTER_ROOT/version
#ls -la $FLUTTER
HERE=${PWD}

# The two versions of the Admin app this makes. Each goes into Docker images of its own, so neither folder may ever be
# inside the other: that would put both versions in one image. Flutter itself always builds into build/web, so each is
# moved here as soon as it is finished.
NORMAL=$HERE/admin-ui
INTERNAL=$HERE/admin-ui-internal
rm -rf "$NORMAL" "$INTERNAL"

cd ${FLUTTER}
VERSION=`git tag`
cd $HERE
DVERSION=`cat $FLUTTER/bin/cache/dart-sdk/version`
echo Flutter version is $VERSION dart version is $DVERSION
echo FLUTTER: Cleaning up after last build

cd app_mr_layer && flutter pub get
echo "Flutter App will be version: ${BUILD_VERSION}"
cd ../open_admin_app && echo "final appVersion = '${BUILD_VERSION}';" > lib/version.dart && flutter clean && flutter pub get

sed_in_place() {
  if [[ "$OSTYPE" == 'darwin'* ]]; then
    gsed -i "$@"
  else
    sed -i "$@"
  fi
}

# index.html is never cached, everything else is cached for days: so each file index.html leads to is given a name from
# its content. index.html loads flutter_bootstrap.js, which loads main.dart.js (and its deferred parts when needed), or
# for a WebAssembly build main.dart.mjs and main.dart.wasm where the browser supports it.
rename_main_dart() {
  cd build/web
  # main.dart.js names its deferred parts (main.dart.js_1.part.js, ...), so they are renamed first
  for PART in main.dart.js_*.part.js; do
    if test -f "$PART"; then
      SHA=`sha256sum $PART | awk '{print $1}'`
      RENAMED="main-part-$SHA.js"
      echo Renaming $PART to $RENAMED
      sed_in_place "s/\"$PART\"/\"$RENAMED\"/g" main.dart.js
      mv $PART $RENAMED
      if test -f "$PART.map"; then
        mv $PART.map $RENAMED.map
      fi
    fi
  done
  for FILE in main.dart.js main.dart.mjs main.dart.wasm; do
    if test -f "$FILE"; then
      SHA=`sha256sum $FILE | awk '{print $1}'`
      RENAMED="main-$SHA.${FILE#main.dart.}"
      echo Renaming $FILE to $RENAMED
      sed_in_place "s/\"$FILE\"/\"$RENAMED\"/g" flutter_bootstrap.js
      mv $FILE $RENAMED
      if test -f "$FILE.map"; then
        mv $FILE.map $RENAMED.map
      fi
    fi
  done
  BOOTSTRAP_SHA=`sha256sum flutter_bootstrap.js | awk '{print $1}'`
  BOOTSTRAP="flutter_bootstrap-$BOOTSTRAP_SHA.js"
  sed_in_place s/flutter_bootstrap.js/$BOOTSTRAP/ index.html
  mv flutter_bootstrap.js $BOOTSTRAP
  cd ../..
}

# For text its own fonts can't draw (Thai, Chinese, symbols, emoji...) the app gets a Google Noto font when it first needs
# one, from fonts.gstatic.com. Where that can't be reached the text would be drawn as empty boxes, so this puts the fonts
# in with the app, and has the app get them from there. They are the ones this version of Flutter asks for, by the same
# names, and each is still only fetched by a browser that needs it.
add_fallback_fonts() {
  # each command for hundreds of fonts would swamp the build log
  set +x
  FONT_LIST=$FLUTTER/bin/cache/flutter_web_sdk/lib/_engine/engine/font_fallback_data.dart
  # each is a NotoFont with a name and an address, such as 'notosansthai/v29/iJWnBXeUZi_OHPqn4wq6h....woff2'
  WANTED=`grep -cE "NotoFont\(('|$)" $FONT_LIST`
  echo "FLUTTER: adding the $WANTED fallback fonts"
  grep -oE "'[a-z0-9]+/v[0-9]+/[^/']+\.woff2'" $FONT_LIST | tr -d "'" | while read -r FONT; do
    printf 'url = "https://fonts.gstatic.com/s/%s"\noutput = "build/web/fallback-fonts/%s"\n' $FONT $FONT
  done > build/fallback-fonts.txt
  curl --silent --show-error --fail --fail-early --retry 5 --create-dirs --parallel --parallel-max 16 \
    --config build/fallback-fonts.txt
  GOT=`find build/web/fallback-fonts -name '*.woff2' -size +0 | wc -l`
  if [ "$WANTED" -eq 0 ] || [ "$GOT" -ne "$WANTED" ]; then
    echo "Flutter lists $WANTED fallback fonts in $FONT_LIST, but there are $GOT"
    exit 1
  fi
  set -x
  sed_in_place "s#_flutter.loader.load();#_flutter.loader.load({config: {fontFallbackBaseUrl: 'fallback-fonts/'}});#" \
    build/web/flutter_bootstrap.js
  grep -q fontFallbackBaseUrl build/web/flutter_bootstrap.js
}

# Precompress static assets so the server (AdminAppStaticHttpHandler) can send them with a Content-Encoding
# rather than compressing per request. index.html is skipped as the server rewrites it in memory. Source maps
# are skipped as they are large and rarely fetched. Brotli is optional, gzip is always produced. This runs after
# rename_main_dart, so the variants carry the hashed names (flutter_bootstrap-*.js, main-*.js/.mjs/.wasm and the
# main-part-*.js deferred parts) that index.html and the bootstrap refer to.
precompress() {
  echo FLUTTER: precompressing web assets
  HAVE_BROTLI=0
  if which brotli >/dev/null 2>&1; then
    HAVE_BROTLI=1
  else
    echo "brotli not found, only producing gzip assets"
  fi
  # two commands for each of the assets would swamp the build log
  set +x
  find build/web -type f -size +1k \( -name '*.js' -o -name '*.mjs' -o -name '*.wasm' -o -name '*.css' \
    -o -name '*.json' -o -name '*.svg' -o -name '*.ttf' -o -name '*.otf' \) | while read -r f; do
    gzip -9 -n -k -f "$f"
    if [ "$HAVE_BROTLI" = "1" ]; then
      brotli -q 11 -k -f "$f"
    fi
  done
  set -x
}

# Everything both versions need once Flutter has built one: finish it, then move it out of Flutter's folder to $1, leaving
# nothing behind for the next build to pick up
finish() {
  rename_main_dart
  precompress
  mv build/web "$1"
  rm -rf build
}

echo "FLUTTER: building the normal version"
flutter build web --target=lib/deploy_main.dart --release
finish "$NORMAL"

echo "FLUTTER: building the internal version, for networks without internet access: it has CanvasKit and the fonts in it"
# Flutter already downloads Canvaskit, this just lets us use what it has already downloaded (the bootstrap loader
# takes it from --no-web-resources-cdn, the engine from FLUTTER_WEB_CANVASKIT_URL)
flutter build web --no-web-resources-cdn --dart-define=FLUTTER_WEB_CANVASKIT_URL=canvaskit/ --target=lib/deploy_main.dart --release
# before it is finished, as it changes flutter_bootstrap.js, which is then renamed
add_fallback_fonts
finish "$INTERNAL"

# one index.html in each, or a version has ended up in the other's images
for VERSION_DIR in "$NORMAL" "$INTERNAL"; do
  if [ "`find "$VERSION_DIR" -name index.html`" != "$VERSION_DIR/index.html" ]; then
    echo "$VERSION_DIR should have one version of the Admin app in it"
    exit 1
  fi
done

echo FLUTTER: finished building
exit 0
