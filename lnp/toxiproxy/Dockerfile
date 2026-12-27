# From the release on GitHub, because the ready-made image needs a working login to ghcr.io
FROM alpine:3.22
ARG TOXIPROXY_VERSION=2.12.0
ARG TARGETARCH
# BusyBox wget gives up when one of GitHub's addresses does not answer; curl tries the others
RUN set -eu; \
    apk add --no-cache curl; \
    cd /tmp; \
    url="https://github.com/Shopify/toxiproxy/releases/download/v${TOXIPROXY_VERSION}"; \
    curl -fsSL --retry 5 --retry-all-errors -O "$url/checksums.txt"; \
    for program in server cli; do \
      file="toxiproxy-${program}-linux-${TARGETARCH}"; \
      curl -fsSL --retry 5 --retry-all-errors -O "$url/$file"; \
      grep " $file\$" checksums.txt | sha256sum -c; \
      install -m 755 "$file" "/toxiproxy-${program}"; \
    done; \
    rm /tmp/*
COPY proxies.json /
USER nobody
ENTRYPOINT ["/toxiproxy-server", "-host=0.0.0.0", "-config=/proxies.json"]
