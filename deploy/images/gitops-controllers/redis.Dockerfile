FROM ecr-public.aws.com/docker/library/redis:8.6.4-alpine@sha256:2cc044fc5a07c9b701f8f1255a309ae9ad7856e694ac03513bf3648c01e40763
USER root
COPY os-packages/redis/ /tmp/os-packages/
RUN apk --no-network add --no-cache --upgrade /tmp/os-packages/*.apk && rm -rf /tmp/os-packages
USER redis
LABEL org.opencontainers.image.source="https://github.com/reda253/fintech-mlops-lsi" \
      org.opencontainers.image.description="Upstream Redis with available OS security updates"
