# CI Docker Hub download recovery — PR152

## Verified incident

On `8d2bc5b13cf23a634405c7b3b7fa3734388429a8`, all 15 failed-job logs
were inspected. The workflows, Dockerfiles and application dependencies are
identical to successful implementation commit `2e88a6e`; the intervening
commit changes three documents only. This excludes a repository authentication
change in that commit, not every possible external runner/registry change.

| Failed job | Observed blocking response |
|---|---|
| Auth image build and scan | 401, token for docker/dockerfile |
| Frontend image build and scan | 401, token for docker/dockerfile |
| Customer image build and scan | 401, token for docker/dockerfile |
| Transaction image build and scan | 401, token for docker/dockerfile |
| PostgreSQL data image scan | 401, token for library/postgres |
| RabbitMQ data image scan | 401, token for library/rabbitmq |
| Isolated two-worker HA runtime | 401, token for library/alpine before fixture creation |
| Gateway image build and scan | 429, token endpoint: too many failed login attempts |
| Notification image build and scan | 429, token endpoint: too many failed login attempts |
| Risk image build and scan | 429, token endpoint: too many failed login attempts |
| Audit image build and scan | 429, token endpoint: too many failed login attempts |
| ML service image build and scan | 429, token endpoint: too many failed login attempts |
| Simulator image build and scan | 429, token endpoint: too many failed login attempts |
| validation-image | 429, token endpoint: too many failed login attempts |
| Java analysis and Quality Gate | 429 pulling testcontainers/ryuk:0.14.0; dependent Spring contexts fail before Sonar analysis |

Seven jobs failed with 401; eight with 429. The seven build-token 429 messages
explicitly concern failed-login limiting. Ryuk's generic 429 does not establish
the exact provider counter. This is not evidence of an ordinary six-hour pull
quota exhaustion or an invalid *repository PAT*: none was configured, no login
step existed, and the runner's ambient authentication was not exported or read.
Docker distinguishes pull quotas from abuse throttling; authentication alone
does not remove an IP abuse limit. See [Docker Hub limits](https://docs.docker.com/docker-hub/usage/).

The Java job's context errors are downstream of the failed image download,
not assertion failures establishing an Auth regression. Sonar analysis/Quality
Gate and blocked final-image scans remain unverified. Passing filesystem
Trivy/Gitleaks, Python and rollback checks do not substitute for those results.
No new code regression was demonstrated by the retained failed logs; tests
that never ran cannot establish correctness either.

Original run: [CI](https://github.com/reda253/fintech-mlops-lsi/actions/runs/49900177112),
[P4](https://github.com/reda253/fintech-mlops-lsi/actions/runs/49900177136),
[Java/Sonar](https://github.com/reda253/fintech-mlops-lsi/actions/runs/49900177217).
Private evidence is under `output/p4-final-review-20261216/`; classified metadata
and the current fix validation are under `output/p4-dockerhub-fix-20261216/`.
Raw runner authentication/configuration and credentials are never collected.

## Targeted correction

The shared `.github/actions/setup-dockerhub` runs before image builds/pulls in
CI/P4 and before Maven/Testcontainers in Sonar Java. It uses official
`docker/login-action` v3 pinned to upstream commit
`c94ce9fb468520275223c153574b00df6fe4bcc9` with post-job logout. No scanner,
test, Quality Gate, image version, registry destination or business code changes.

- Trusted same-repository PRs, pushes and dispatches require the owner-provided
  username and read-only PAT. Missing/partial configuration fails before a pull.
  Invalid login fails once; it is not retried or changed to anonymous fallback.
- A fresh private `DOCKER_CONFIG` under the ephemeral runner temp directory
  prevents inherited Docker credential configuration from silently influencing
  the job. The existing Docker config is neither inspected nor overwritten.
  An unexpected `DOCKER_AUTH_CONFIG` override fails without disclosing its value.
- Fork/Dependabot PRs receive no token, skip login and use an isolated empty
  config for public anonymous pulls. Tests and security scans still run and can
  fail on registry limits. No `pull_request_target` or secret-bearing fork
  checkout is introduced; a token unexpectedly supplied to those runs is refused.
- Testcontainers consumes that runner Docker config for Ryuk/database/broker
  images; no Docker socket mount, Ryuk disabling or integration-test skipping
  is added. See [Testcontainers authentication discovery](https://java.testcontainers.org/supported_docker_environment/#docker-registry-authentication).
- CI/P4 cancel obsolete PR runs in their own concurrency group, reducing
  duplicate downloads. Main runs are not canceled in progress by this change.

The existing retry helper remains limited to a positively identified Maven ZIP
HTTP429. Its tests explicitly require Docker Hub 401/429 to fail without retry.

## Cache assessment

Current npm/pip/Maven caches retain language dependencies, not registry login
or image layers. The Docker daemon cache is job-local; independent hosted
runners do not share it. No persistent Docker/BuildKit image cache is currently
configured in these build jobs. GHCR publication login happens later and cannot
authenticate Docker Hub base-image pulls; GITHUB_TOKEN is not a Docker Hub PAT.

This fix does not introduce a credential cache, cache `~/.docker`, save
`DOCKER_CONFIG` in an artifact, or alter image pins to evade quotas. Existing
dependency/Trivy caches remain. A future reviewed BuildKit or pull-through cache
may reduce successful downloads, but cache misses still need authentication;
cache provenance, eviction and independent Testcontainers pulls require their
own review. No cache-based scan bypass or unverified mirror is proposed here.

## Reda's repository administration handoff

Configure privately in repository **Settings → Secrets and variables → Actions**:

1. Variable `DOCKERHUB_USERNAME`: an authorized CI Docker Hub account.
2. Secret `DOCKERHUB_READ_TOKEN`: that account's Docker Hub PAT, **Read only**;
   no write/delete access. Validate privately and rotate/revoke through the
   owner's credential procedure. Never paste it in a PR, chat or log.

The metadata-only check initially found neither entry. The agent does not create
or modify repository secrets, account tokens or administrative settings. An
account's effective quota/abuse state must be checked by its owner; purchasing
a plan or changing an IP is not authorized by this fix. Owner coordination is
recorded in [PR152](https://github.com/reda253/fintech-mlops-lsi/pull/152#issuecomment-7785607057).

After the configuration is confirmed, validate the corrected feature HEAD once.
If credentials or provider limits still fail, inspect that actual failure before
retrying. Require final-image Trivy scans, Gitleaks and completed SonarCloud
analysis/Quality Gate on that SHA. Keep PR152 Draft until required checks pass.
No old successful commit's status is transferred to a new HEAD.
