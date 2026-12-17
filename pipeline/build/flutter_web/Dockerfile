FROM debian:trixie

# image mostly inspired from https://github.com/GoogleCloudPlatform/cloud-builders-community/blob/770e0e9/flutter/Dockerfile

LABEL io.featurehub.flutter.name="debian linux image for Flutter web" \
      io.featurehub.flutter.license="MIT" \
      io.featurehub.flutter.vcs-type="git" \
      io.featurehub.flutter.vcs-url="https://github.com/featurehubio/featurehub/pipeline/flutter_web_dev"

WORKDIR /

RUN apt-get update -y && apt-get upgrade -y
# Only what a web build needs: nothing here is for Android or the Linux desktop, so the image builds for arm64 as well
# as amd64 (lib32stdc++6, for the 32-bit Android SDK tools, exists only for amd64).
RUN apt-get install -y \
  git \
  wget \
  curl \
  unzip \
  lcov

ARG cachebust=1
# Install Flutter.
ENV FLUTTER_ROOT="/opt/flutter"
ENV FLUTTER="/opt/flutter"
ARG FLUTTER_VERSION=3.50.3
RUN git clone --depth=1 --single-branch --branch $FLUTTER_VERSION https://github.com/flutter/flutter "${FLUTTER_ROOT}"
ENV PATH="${FLUTTER_ROOT}/bin:${PATH}"

# Disable analytics and crash reporting on the builder, and turn off the platforms a web build doesn't use, so that
# precache downloads only the web artifacts (and the Dart SDK and host tools every build needs).
RUN flutter config --no-analytics --enable-web --no-enable-android --no-enable-ios --no-enable-linux-desktop \
  --no-enable-macos-desktop --no-enable-windows-desktop --no-enable-fuchsia
RUN flutter precache --web

# Perform a doctor run.
RUN flutter doctor -v
ENV PATH=$PATH:/flutter/bin/cache/dart-sdk/bin:/flutter/bin

COPY build.sh /opt/app/build.sh
RUN chmod ugo+x /opt/app/build.sh


