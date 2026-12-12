FROM quay.io/argoproj/argocd:v3.6.4@sha256:49f36ec5292e8009ef43e6404bdc123d59c0d52f992f9a6c9ec85e011a735121
USER root
RUN apt-get update && apt-get install -y --no-install-recommends --only-upgrade libc6 libc-bin libc-gconv-modules-extra && rm -rf /var/lib/apt/lists/*
COPY --chmod=0755 bin/git-lfs /usr/local/bin/git-lfs
COPY --chmod=0755 bin/kustomize /usr/local/bin/kustomize
USER 999
LABEL org.opencontainers.image.source="https://github.com/reda253/fintech-mlops-lsi" \
      org.opencontainers.image.description="Argo CD 3.6.4 with rebuilt security-patched embedded tools"
