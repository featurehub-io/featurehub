# NATS server for the embedded party-server, pinned by multi-arch index digest
FROM nats:2.15.3-alpine@sha256:558394a23dd3c36f2d3a64b51865fd09908010e80a542cea5e75c2af543ed62a AS builder

WORKDIR /workdir
RUN cp /usr/local/bin/nats-server /workdir && cp /etc/nats/nats-server.conf /workdir

# keep in step with app.baseimage.name in backend/tile-app/tile.xml and backend/tile-app-with-ui/tile.xml
# (pipeline/build/bump-temurin-digest.sh updates all of them)
FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89

# make the non-root user & make appropriate directories
RUN  (delgroup ping | true) && adduser -g 999 -u 999 -D k8suser && mkdir -p /db /target /etc/app-config /etc/common-config

# copy in nats
COPY --from=builder /workdir/nats-server /target
COPY --from=builder /workdir/nats-server.conf /etc/nats/nats-server.conf

RUN chown -R 999:999 /target /etc/nats/nats-server.conf /db /etc/app-config /etc/common-config

EXPOSE 8085
EXPOSE 8701
