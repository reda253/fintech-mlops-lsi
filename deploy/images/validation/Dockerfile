FROM python:3.12-alpine@sha256:b658b05ce9c4eb97ec6fc19424818a1f31993659c2b505a532f470e83807815d
COPY os-packages/ /tmp/os-packages/
RUN apk add --no-network /tmp/os-packages/*.apk && rm -rf /tmp/os-packages
ARG VCS_REF=local-uncommitted
LABEL org.opencontainers.image.source="https://github.com/reda253/fintech-mlops-lsi" \
      org.opencontainers.image.revision="${VCS_REF}"
WORKDIR /validation
COPY deploy/bootstrap/postsync_e2e.py deploy/bootstrap/deployment_failure.py deploy/bootstrap/failure_watch.py ./
USER 10001:10001
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
ENTRYPOINT ["python", "postsync_e2e.py"]
