# FeatureHub Maintenance Responder, for networks without internet access

This is the [`maintenance-responder`](https://hub.docker.com/r/featurehub/maintenance-responder) image for people whose
browsers can't reach the internet.
It is a small stand-in for the Management Repository during planned maintenance: it serves the Admin web app, which shows a
maintenance notice, and answers the admin API with 503.

The Admin web app in the normal image gets part of itself from Google the first time a browser needs it: the engine that
draws the pages, and the fonts for languages such as Thai, Chinese, Japanese and Korean, and for symbols and emoji. In this
image it has all of these in it. Everything else is the same: the configuration, the ports, the user it runs as and the
version tags.

If your browsers can reach the internet, use
[`maintenance-responder`](https://hub.docker.com/r/featurehub/maintenance-responder), which is smaller.

Full documentation: **https://docs.featurehub.io**

## Running

```sh
docker run -p 8085:8085 \
  -e server.port=8085 \
  -e maintenance.start=2026-11-08T01:00:00Z \
  -e maintenance.end=2026-11-08T03:00:00Z \
  -e "maintenance.message=FeatureHub is down for scheduled maintenance" \
  featurehub/maintenance-responder-internal:latest
```

The maintenance window must be configured, or the container fails to start.

## Configuration, ports and health checks

These are the same as for the normal image. See its page:
[`maintenance-responder`](https://hub.docker.com/r/featurehub/maintenance-responder).

Don't set `web.asset.location=/var/www/html/intranet`, which older versions needed. If it is still set, the server
ignores it and logs a warning.

## More information

- [Networks without internet access](https://docs.featurehub.io/featurehub/latest/installation.html#_no_internet_access)
- [Changing to this image from an older version](https://docs.featurehub.io/featurehub/latest/breaking-changes.html)
- [Maintenance Windows](https://docs.featurehub.io/featurehub/latest/maintenance.html)
- [Source code](https://github.com/featurehub-io/featurehub)

License: Apache 2 with Commons Clause.
