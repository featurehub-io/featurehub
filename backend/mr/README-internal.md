# FeatureHub Management Repository (MR), for networks without internet access

This is the [`mr`](https://hub.docker.com/r/featurehub/mr) image for people whose
browsers can't reach the internet.
It is the FeatureHub admin server, for when you split FeatureHub into separate services: it serves the Admin web app and
the admin API.

The Admin web app in the normal image gets part of itself from Google the first time a browser needs it: the engine that
draws the pages, and the fonts for languages such as Thai, Chinese, Japanese and Korean, and for symbols and emoji. In this
image it has all of these in it. Everything else is the same: the configuration, the ports, the user it runs as and the
version tags.

If your browsers can reach the internet, use
[`mr`](https://hub.docker.com/r/featurehub/mr), which is smaller.

Full documentation: **https://docs.featurehub.io**

## Running

```sh
docker run -p 8085:8085 \
  -e db.url=jdbc:postgresql://db:5432/featurehub -e db.username=featurehub -e db.password=secret \
  -e nats.urls=nats://nats:4222 \
  featurehub/mr-internal:latest
```

Edge and Dacha2 don't serve the Admin web app, so there is one image of each: use
[`edge`](https://hub.docker.com/r/featurehub/edge) and [`dacha2`](https://hub.docker.com/r/featurehub/dacha2) with this one.
With the [Helm chart](https://github.com/featurehub-io/featurehub-helm), set `managementRepository.image.repository` to
`featurehub/mr-internal`.

## Configuration, ports and health checks

These are the same as for the normal image. See its page:
[`mr`](https://hub.docker.com/r/featurehub/mr).

Don't set `web.asset.location=/var/www/html/intranet`, which older versions needed. If it is still set, the server
ignores it and logs a warning.

## More information

- [Networks without internet access](https://docs.featurehub.io/featurehub/latest/installation.html#_no_internet_access)
- [Changing to this image from an older version](https://docs.featurehub.io/featurehub/latest/breaking-changes.html)
- [Configuration reference](https://docs.featurehub.io/featurehub/latest/configuration.html)
- [Source code](https://github.com/featurehub-io/featurehub)

License: Apache 2 with Commons Clause.
