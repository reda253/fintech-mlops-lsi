# Maven distribution download reliability

The observed Maven Central HTTP429 failures occur while fetching Maven3.9.16
through the wrapper, before tests compile or execute. They are distinct from
Docker Hub401/429 and from test/scan failures. No test or Quality Gate is disabled.

## Cache evaluation

The currently resolved setup-java v5 commit
`b6effb05e454b25005698d916606bdc6ffcbf961` already supports a separate Maven
Wrapper distribution cache at `~/.m2/wrapper/dists`, keyed by runner OS,
architecture and wrapper properties. Sonar Java already sets `cache: maven`.
This PR pins the inspected v5 implementation; it does not add a duplicate
cache of the wrapper or alter the Maven version. See
[setup-java cache source](https://github.com/actions/setup-java/blob/b6effb05e454b25005698d916606bdc6ffcbf961/src/cache.ts).

This host cache does not enter Docker build stages. Existing Java Dockerfiles
use a BuildKit `/root/.m2` cache mount, local to their builder; independent
hosted jobs do not share it. No persistent Docker cache, credential directory
or broad restore-key cache is introduced. A cold cache still needs Central.

## Bounded parallelism

The four-job Auth/Risk/Notification/Audit matrix now admits at most two jobs
at once (`fail-fast: false` retained). All four still build/test/scan. This
reduces one source of simultaneous wrapper downloads; Gateway, Customer,
Transaction and Sonar remain independent, so this is not a global Maven
request limit or proof that429cannot recur. No generic retry loop or mirror,
service implementation, dependency, test assertion or scan threshold changes.

Validate the normal CI and Java/Sonar checks on the PR HEAD. Cache restore/save
logs on a later warm run are runtime evidence; a YAML setting is not a claimed
cache hit. The first PR run reproduced Central HTTP429 on Transaction before Maven started.
This PR therefore reuses the existing P4 `docker_build_retry.py` unchanged for
Java image builds: at most three attempts, delays10s/30s, only when both the
Central Maven distribution URL and HTTP429 signatures occur. Auth errors,
compiler/test failures and security findings are not retried; a persistent429
remains a failure. Seven unit tests cover these boundaries. This extracts
the existing P4 contribution without changing the wrapper or service code.

## Persistent Central distribution throttling

The second run still failed Gateway after all three bounded attempts (HTTP429),
while Transaction passed. The distribution now comes from the official Apache
archive over HTTPS, keeping Maven3.9.16 unchanged. The ZIP was checked against
Apache SHA512 and its computed SHA256 is required by the existing wrapper
(`distributionSha256Sum`). No Maven artifact repository is changed; dependencies
still resolve normally, and Docker/test/security failures remain blocking.
This removes the repeatedly throttled Central distribution URL; it does not
guarantee Apache availability or eliminate dependency-download rate limits.
