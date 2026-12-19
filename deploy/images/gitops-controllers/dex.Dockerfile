FROM ghcr.io/dexidp/dex:v2.46.1@sha256:65b72ca0f4b0bf6d4ada84ec21da8851782563404ac7b8f926923d27ceced9ab
USER root
COPY os-packages/dex/ /tmp/os-packages/
RUN apk --no-network add --no-cache --upgrade /tmp/os-packages/*.apk && rm -rf /tmp/os-packages
COPY --chmod=0755 bin/dex /usr/local/bin/dex
COPY --chmod=0755 bin/docker-entrypoint /usr/local/bin/docker-entrypoint
COPY --chmod=0755 bin/gomplate /usr/local/bin/gomplate
COPY modules/dex/go.mod modules/dex/go.sum /usr/local/src/dex/
USER dex:dex
LABEL org.opencontainers.image.source="https://github.com/reda253/fintech-mlops-lsi" \
      org.opencontainers.image.description="Dex 2.46.1 with targeted Go and OS security updates"
