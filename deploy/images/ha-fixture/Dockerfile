FROM alpine@sha256:4982316723c1242097cdb63f1362899011d8f95168da8a619a774453b7d9e1c1
# CI-only synthetic HTTP server and existing BusyBox DNS/wget clients.
# Signed stable Alpine packages are scanned before the fixture is loaded.
RUN apk upgrade --no-cache && apk add --no-cache python3
ENV PYTHONDONTWRITEBYTECODE=1
USER 10001:10001
EXPOSE 8080
