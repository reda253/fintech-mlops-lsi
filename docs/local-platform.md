# Local platform with Docker Compose

This procedure is for a **private development machine only**. It combines the existing
infrastructure, Customer, Transaction, Gateway and frontend Compose files with
`docker-compose.apps.yml` for Auth, Risk, Audit and Notifications. It does not change
Kubernetes or shared environments. ML-service stays in `MODEL_MODE=mock`; demo
accounts are enabled only in this local Compose overlay.

## Prerequisites

- Docker Compose v2.24.4 or later (`!override` ensures every published port is bound
  only to `127.0.0.1`), Python 3.10+, and OpenSSL on `PATH`.
- At least 6 GiB free host RAM before starting, plus sufficient Docker memory for
  the Java services. The startup script stops before changing containers if the
  host has less. Do not reduce security or evict other workloads to force startup.
- Locally downloaded `fraudTrain.csv` and `fraudTest.csv` in `ml/data/raw/`, or set
  `SPARKOV_DATA_DIR` to their existing directory. Keep the files outside Git.
- Free local ports 5432, 5672, 15672, 5000, 8000, 8081, 8084, 8085, 8086,
  8087, 8089, 8090, 9090 and 3000.
- Existing database roles must use the passwords in the corresponding local env
  files. The bootstrap never resets an existing password or drops objects.

## One startup command

From the repository root, after setting `SPARKOV_DATA_DIR` if needed:

```powershell
python -B deploy/bootstrap/local_platform.py up
```

On the first run this creates **only missing** ignored `.env.<service>.local` files
with random database passwords, a stable random `CARD_HMAC_KEY`, and
`secrets/jwt-private.pem` (RSA 2048 PKCS#8). Save these files securely. The
RabbitMQ credentials in the generated files match the local broker defaults in
`docker-compose.yml`; they are for local development only. The Transaction
service uses the local demo `simulateur1` account for D55. If local env files
already exist, the script leaves them untouched. Check their `DB_PASSWORD`,
`RABBITMQ_USER`, `RABBITMQ_PASSWORD`, `FLYWAY_PASSWORD` and `TX_SERVICE_*` entries
before startup. Never commit or share their contents.

The command checks RAM and CSV presence, starts only PostgreSQL and RabbitMQ,
then creates missing roles and schemas inside a database transaction. Existing
roles, ownership and data are preserved. It checks audit schema ownership and
rejects `audit_user` UPDATE/DELETE privileges. It then starts all services and
waits for health checks. On a database already initialized with different
passwords, supply the **existing** passwords in the ignored local env files;
the script will not rotate them. If initialization fails, inspect the error and
correct the local configuration before retrying.

By default Compose builds images locally. To reuse **compatible, already loaded**
images, set `AUTH_IMAGE`, `RISK_IMAGE`, `AUDIT_IMAGE`, `NOTIFICATION_IMAGE`,
`TRANSACTION_IMAGE`, `GATEWAY_IMAGE` and `FRONTEND_IMAGE` to their verified tags,
then use:

```powershell
python -B deploy/bootstrap/local_platform.py up --no-build
```

Do not assume an arbitrary GHCR tag is compatible. The frontend's build time
`VITE_*` flags cannot be changed by restarting an already built image.

## Verify and stop

```powershell
python -B deploy/bootstrap/local_platform.py ps
curl.exe -i http://127.0.0.1:8087/healthz
curl.exe -i http://127.0.0.1:8081/actuator/health/readiness
python -B deploy/bootstrap/local_platform.py stop
```

`stop` preserves PostgreSQL, RabbitMQ and all Compose volumes. Run `up` again
and check that a previously created customer and transaction still exist. Do
not use `down -v` or `--remove-orphans`.

For a 503, record the Gateway correlation ID, then inspect
`docker compose -f docker-compose.yml -f docker-compose.customer.yml -f docker-compose.transaction.yml -f docker-compose.apps.yml -f docker-compose.frontend.yml ps`
and the affected service's logs. The health endpoint of the frontend only
checks its static server; it does not prove the API is available.

## Business acceptance and known integration boundary

With a SIMULATEUR JWT through the Gateway, exercise distinct transaction IDs
for amounts 100, 300 and 900. Expected mock risk outcomes are APPROUVEE,
EN_REVUE and BLOQUEE. As ADMIN, check `/api/v1/audit` for the transaction
event within 15 seconds. Open `/api/v1/notifications/stream` with an authorized
token and verify an SSE event. As ANALYSTE, decide the review and check its
final state. The Risk statistics endpoint from merged PR #170 is available
for validation. Repeat startup and confirm data persists. Hakima should
validate the frontend flow with this environment.

**Frontend login through the Gateway is not yet implemented in the existing
frontend.** Its current `jwt` mode is a placeholder, while the `demo` mode
authenticates in browser memory. A successful demo login does not prove a
Gateway login. The code freeze forbids changing that application here; P5
and Reda must provide or approve the real frontend JWT implementation before
this acceptance criterion can be marked complete.

The existing individual Customer, Transaction and frontend procedures remain
available because the additional dependencies and seed mount live only in the
combined apps overlay. Their separate runbooks remain authoritative for
those workflows.
