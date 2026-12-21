# Build image for the FeatureHub Admin web app (Flutter). Built for linux/amd64 and linux/arm64 by make-image.sh.
# image originally inspired by https://github.com/GoogleCloudPlatform/cloud-builders-community/blob/770e0e9/flutter/Dockerfile
FROM debian:trixie

LABEL io.featurehub.flutter.name="debian linux image for Flutter web" \
      io.featurehub.flutter.license="MIT" \
      io.featurehub.flutter.vcs-type="git" \
      io.featurehub.flutter.vcs-url="https://github.com/featurehub-io/featurehub/tree/main/pipeline/build/flutter_web"

WORKDIR /

# Flutter's own requirements (bash, curl, file, git, unzip, xz-utils, zip; which comes from debianutils), lcov for test
# coverage and brotli so admin-frontend/build/build.sh can write .br copies of the web assets next to the .gz ones.
# Upgrade everything the base image ships with so each rebuild picks up the Debian security fixes. Nothing here is for
# Android or the Linux desktop, so the image builds for arm64 as well as amd64 (lib32stdc++6, for the 32-bit Android
# SDK tools, exists only for amd64).
RUN apt-get update \
  && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y \
  && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    bash \
    brotli \
    ca-certificates \
    curl \
    file \
    git \
    lcov \
    unzip \
    wget \
    xz-utils \
    zip \
  && rm -rf /var/lib/apt/lists/*

# Install Flutter.
ENV FLUTTER_ROOT="/opt/flutter"
ENV FLUTTER="/opt/flutter"
ARG FLUTTER_VERSION=3.50.3
# --system safe.directory '*': the sources are mounted from the host, so they belong to another user than the build
RUN git clone --depth=1 --single-branch --branch "${FLUTTER_VERSION}" https://github.com/flutter/flutter "${FLUTTER_ROOT}" \
  && git config --system --add safe.directory '*'
ENV PATH="${FLUTTER_ROOT}/bin:${FLUTTER_ROOT}/bin/cache/dart-sdk/bin:${PATH}"

# Disable analytics and crash reporting on the builder, then precache the web artifacts so that no extra assets need
# to be downloaded on demand during a build.
RUN flutter --disable-analytics \
  && dart --disable-analytics \
  && flutter config --no-analytics --no-cli-animations --enable-web \
    --no-enable-android --no-enable-ios --no-enable-linux-desktop --no-enable-macos-desktop --no-enable-windows-desktop \
    --no-enable-fuchsia \
  && flutter precache --web \
  && flutter doctor -v

COPY build.sh /opt/app/build.sh
RUN chmod ugo+x /opt/app/build.sh
