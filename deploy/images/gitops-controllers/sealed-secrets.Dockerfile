FROM docker.io/bitnami/sealed-secrets-controller:0.41.2@sha256:e63ec6ec2b12a471bf781081bd370a93ca7b7b3999e5b9243341379aeb801d0b
COPY --chmod=0755 bin/controller /usr/local/bin/controller
USER 1001
LABEL org.opencontainers.image.source="https://github.com/reda253/fintech-mlops-lsi" \
      org.opencontainers.image.description="Sealed Secrets 0.41.2 with x/net 0.64.0"
