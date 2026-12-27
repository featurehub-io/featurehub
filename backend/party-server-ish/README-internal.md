# FeatureHub Party Server-ish, for networks without internet access

> **Deprecated.** `party-server-ish` will be removed in the next minor release. Use
> [`party-server-internal`](https://hub.docker.com/r/featurehub/party-server-internal) instead: it is the same single
> container, with the Dacha2 cache and streaming Edge as well as REST.

This is the [`party-server-ish`](https://hub.docker.com/r/featurehub/party-server-ish) image for people whose
browsers can't reach the internet.
It is the all-in-one, REST-only FeatureHub deployment: the Admin web app, the Management Repository and Edge-REST in one
container.

The Admin web app in the normal image gets part of itself from Google the first time a browser needs it: the engine that
draws the pages, and the fonts for languages such as Thai, Chinese, Japanese and Korean, and for symbols and emoji. In this
image it has all of these in it. Everything else is the same: the configuration, the ports, the user it runs as and the
version tags.

If your browsers can reach the internet, use
[`party-server-ish`](https://hub.docker.com/r/featurehub/party-server-ish), which is smaller.

Full documentation: **https://docs.featurehub.io**

## Running

```sh
docker run -p 8085:8085 -v featurehub-party:/db featurehub/party-server-ish-internal:latest
```

Open http://localhost:8085. This uses an embedded H2 database written to `/db`, which is for evaluation only.

## Configuration, ports and health checks

These are the same as for the normal image. See its page:
[`party-server-ish`](https://hub.docker.com/r/featurehub/party-server-ish).

Don't set `web.asset.location=/var/www/html/intranet`, which older versions needed. If it is still set, the server
ignores it and logs a warning.

## More information

- [Networks without internet access](https://docs.featurehub.io/featurehub/latest/installation.html#_no_internet_access)
- [Changing to this image from an older version](https://docs.featurehub.io/featurehub/latest/breaking-changes.html)
- [Configuration reference](https://docs.featurehub.io/featurehub/latest/configuration.html)
- [Source code](https://github.com/featurehub-io/featurehub)

License: Apache 2 with Commons Clause.
