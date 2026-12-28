# Documentation screenshots and videos

Plays scenarios in the Admin UI of an empty party server, and makes from them:

- the screenshots in `docs/modules/ROOT/images`, each in the light and the dark theme;
- videos that show how to do things, from simple to complex, with English speech and an `.srt` subtitle file.

It is one script for each scenario. The same script takes the screenshots and records the video, so the two always agree.
It runs on a Mac.

## Setting up a Mac

Install [Homebrew](https://brew.sh) and [Docker Desktop](https://docs.docker.com/desktop/setup/install/mac-install/), and
start Docker Desktop. Then:

```sh
brew install node pnpm uv ffmpeg
cd tools/docs-media
pnpm install
pnpm exec playwright install chromium
bin/check-tools.sh
```

`check-tools.sh` prints nothing if all is well, and otherwise says what is missing.

| Tool | What it is for |
|---|---|
| Docker Desktop | runs the party server |
| Node 24 or later, pnpm | run Playwright, which uses the Admin UI |
| ffmpeg | makes the video from the recorded pictures and the speech |
| uv | runs the speech with its own Python, so the Mac's Python does not matter |
| [Kokoro](https://huggingface.co/hexgrad/Kokoro-82M) | the speech. There is nothing to install: uv gets it the first time, and its model (about 350 MB) is downloaded once to `~/.cache/featurehub-docs-media` and checked |

The speech is made on the Mac. An internet connection is needed the first time, and for the fonts of other languages,
which the Admin UI gets from Google.

### Building the image

The scenarios need a party server built from this checkout, so they show what is about to be released:

```sh
brew install maven gnu-sed brotli
brew install --cask temurin@25
```

[Flutter](https://docs.flutter.dev/get-started/install/macos) has to be on the `PATH`, with `FLUTTER` set to its folder.
Then:

```sh
bin/build-party-server.sh
```

It makes `featurehub/party-server:docs-media`. The Admin UI shows the version in `current-rc.txt` without its `-RC`; set
`DOCS_MEDIA_VERSION` for another. To use a published image instead, set `DOCS_MEDIA_IMAGE`, for example to
`featurehub/party-server:latest`.

## Making them

```sh
bin/run.sh                          # everything
bin/run.sh screenshots              # both themes
bin/run.sh videos features          # one area: a folder in scenarios/
bin/run.sh videos features/02       # one scenario
bin/run.sh videos 'features/0[1-3]' # some: keep the quotes
```

Every run starts new, empty party servers on ports 18085 to 18087 and removes them at the end, so nothing is left from
one run to the next. It does not touch any other FeatureHub on the Mac.

**Screenshots** go straight into `docs/modules/ROOT/images`. One that looks the same as before is not written, so
`git status` shows what has really changed. A picture with a time in it is written every time: if that is all that is
different, put the old one back with `git checkout`.

**Videos** are never kept in the repository. They go to `$HOME/projects/fh/videos`, or `DOCS_MEDIA_VIDEOS`:

```
features/01-create-a-flag/features-01-create-a-flag_20270131-101500.mp4
features/01-create-a-flag/features-01-create-a-flag_20270131-101500.srt
```

The newest three of each are kept. A video takes as long to record as it does to watch. Videos are recorded one at a time,
and it is best to leave the Mac alone meanwhile: when it is busy the Admin UI is slower, and there are silences in the
video. A silence of more than 4 seconds is reported, with where it is.

| Variable | Meaning |
|---|---|
| `DOCS_MEDIA_VOICE` | a [Kokoro voice](https://huggingface.co/hexgrad/Kokoro-82M/blob/main/VOICES.md), `af_heart` by default. Those starting with `b` are British |
| `DOCS_MEDIA_SPEED` | how fast it speaks, `1` by default |
| `DOCS_MEDIA_PORT` | the first of the three ports, `18085` by default. Each also needs the ports one, two and three thousand higher, for the stand-ins |
| `DOCS_MEDIA_KEYCLOAK_IMAGE` | the Keycloak to use for single sign-on. Docker fetches it (250 MB) the first time |

If it says a word wrongly, add it to `speech/pronunciations.json`. The subtitles keep the normal spelling. Abbreviations
such as API and SDK are read letter by letter as they are: written as "A P I", the A is read as the word "a".

## Light and dark in the documentation

A page names only the light picture:

```
image::fh_create_feature-light.png[Create Feature, 700]
```

In the dark theme, `docs/supplemental_ui/js/theme.js` shows `fh_create_feature-dark.png` instead. A picture whose name does
not end in `-light.png` is the same in both.

## What is not shown yet

```sh
pnpm run coverage          # fails if a picture or a page of the Admin UI is neither shown nor listed
pnpm run coverage --todo   # also lists what is still to do
```

`coverage.json` has those lists. When a new page is added to the Admin UI, this check fails until it has a scenario or is
listed.

## Changing or adding a scenario

[AGENTS.md](AGENTS.md) has the rules, for people and for AI agents.

```sh
pnpm run typecheck && pnpm test && pnpm run coverage
```

If a scenario fails, Playwright's picture of the page and its trace are in `test-results/`.
