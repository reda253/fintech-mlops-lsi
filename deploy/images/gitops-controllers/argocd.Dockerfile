FROM quay.io/argoproj/argocd:v3.6.6@sha256:f9e5538c04b2939ba54b4b880af4eeefd5cd8a87b4c64c8eb7bafb2e7fa057dc
USER root
COPY os-packages/argocd/ /tmp/os-packages/
RUN dpkg -i /tmp/os-packages/*.deb && rm -rf /tmp/os-packages
COPY --chmod=0755 bin/git-lfs bin/kustomize bin/argocd bin/helm /usr/local/bin/
COPY --chmod=0755 bin/pebble /usr/bin/pebble
USER 999
LABEL org.opencontainers.image.source="https://github.com/reda253/fintech-mlops-lsi" \
      org.opencontainers.image.description="Argo CD 3.6.6 with rebuilt security-patched embedded tools"
