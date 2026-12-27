# FeatureHub flutter_web

`featurehub/flutter_web` is the **build image for the FeatureHub Admin web app**, the Flutter admin console that ships
inside the [`mr`](https://hub.docker.com/r/featurehub/mr),
[`party-server`](https://hub.docker.com/r/featurehub/party-server),
[`party-server-ish`](https://hub.docker.com/r/featurehub/party-server-ish) and
[`maintenance-responder`](https://hub.docker.com/r/featurehub/maintenance-responder) images.

It is a build tool, not a runtime image. It lets you build the Admin app without installing Flutter locally, and it
pins the Flutter version so CI and developer builds produce the same output.

To run FeatureHub, see the documentation at **https://docs.featurehub.io**.

## Contents

Image `1.15` and later are multi-arch: `linux/amd64` and `linux/arm64`, so the image runs natively on Apple silicon
and other arm64 machines.

- Debian (`trixie`), with all packages upgraded when the image is built, plus `git`, `curl`, `wget`, `unzip`, `zip`,
  `xz-utils`, `file` and `lcov`
- `brotli`, so the build can write `.br` copies of the web assets next to the `.gz` ones
- git set to trust every directory, so it works on mounted sources that belong to another user
- the **Flutter SDK** (pinned by the `FLUTTER_VERSION` build argument: `3.50.3` in image `1.15`) at `/opt/flutter`, with
  only web support enabled, the web artifacts precached, and analytics turned off
- the Dart SDK bundled with Flutter, on the `PATH`

## Usage

The FeatureHub build uses this image automatically when `flutter` is not on your `PATH`:

```sh
cd admin-frontend
sh build-frontend.sh <version>      # for example: sh build-frontend.sh 1.11.0
```

This mounts the unpacked frontend sources at `/opt/app` and runs the repository's
[`admin-frontend/build/build.sh`](https://github.com/featurehub-io/featurehub/blob/main/admin-frontend/build/build.sh).
That script builds both the standard version of the Admin app (`target/admin-ui`) and the one for networks without internet
access (`target/admin-ui-internal`), which has CanvasKit and the fonts for other languages in it. You can do
the same by hand:

```sh
docker run --rm -e BUILD_VERSION=1.11.0 -v $PWD:/opt/app --entrypoint /bin/bash \
  featurehub/flutter_web:1.15 -c "cd /opt/app && ./build.sh"
```

## Tags

Tags are build image versions (for example `1.14`), not FeatureHub or Flutter versions. The tag the build uses is set
in `admin-frontend/build-frontend.sh`.

## Building

The source is in [`pipeline/build/flutter_web`](https://github.com/featurehub-io/featurehub/tree/main/pipeline/build/flutter_web).

```sh
cd pipeline/build/flutter_web
sh make-image.sh          # builds both architectures and loads them locally
sh make-image.sh --push   # builds both architectures and pushes both tags
```

`make-image.sh` uses `docker buildx` for both platforms at once. Docker's default builder can only do that with
Docker Desktop's containerd image store turned on, for loading and pushing alike. Without it, push through a
`docker-container` builder instead, which can push a multi-arch image but not load one:

```sh
docker buildx create --name multiarch --driver docker-container --use
sh make-image.sh --push
```

To upgrade Flutter, change `FLUTTER_VERSION` in the `Dockerfile`, bump `VERSION` in `make-image.sh`, and update the
tag in `admin-frontend/build-frontend.sh` once it is pushed.
Rebuild with a new tag regularly even without a Flutter change: the weekly image CVE scan reports the Debian fixes a
rebuild would pick up. `make-image.sh` builds with `--pull --no-cache`, so a rebuild always reruns the package upgrade
rather than reusing a cached layer from an earlier build.

## More information

- [Contributing to FeatureHub](https://docs.featurehub.io/featurehub/latest/developers.html)
- [Source code](https://github.com/featurehub-io/featurehub)
