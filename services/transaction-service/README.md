# transaction-service

Owner: P1. Receives card transactions, gets a decision from risk-service and keeps their status. Port 8083, schema `transaction`. Contract: `contracts/transaction-service.yaml`. Events: `contracts/events.md`.

## Lifecycle

```
POST ─► card lookup (customer) ─► save EN_ATTENTE ─► risk /internal/risk/assess ─► APPROUVEE | EN_REVUE | BLOQUEE (AUTO)
                                                   └─ risk down / slow / circuit open ─► stays EN_ATTENTE (202), job retries every 30 s
EN_REVUE ─► review.completed (analyst) ─► APPROUVEE | BLOQUEE (MANUELLE)
```

Nothing is ever approved without an assessment. Every AUTO decision writes `transaction.decided.approved|review|blocked` to the outbox in the same DB transaction (D15), and the relay publishes it.

## Endpoints

| Endpoint | Who | Notes |
|---|---|---|
| `POST /api/v1/transactions` | SIMULATEUR | `201` decided, `200` known `transNum` (original returned, nothing created), `202` still `EN_ATTENTE`, `422` unknown card, `503` card lookup unavailable |
| `GET /api/v1/transactions` | ADMIN, ANALYSTE | Filters `status`, `customerId`, `from` (inclusive) / `to` (exclusive) on `transDateTime`, `minAmount`, `maxAmount`; paging `page`, `size` (≤ 200), `sort` on `transDateTime`, `amount`, `status`, `createdAt`, `updatedAt` |
| `GET /api/v1/transactions/{id}` | ADMIN, ANALYSTE | |

Idempotency: `transNum` (Sparkov `trans_num`) is unique. A resend, including a concurrent one (Traefik retry), returns the stored transaction with `200`. Load tests must send a unique `transNum` per request.

The card number is never stored or logged: only `customerId` and `cardLast4` (D33).

## Downstream calls

| Call | Timeout | Circuit breaker | On failure |
|---|---|---|---|
| customer `POST /internal/customers/lookup` | 500 ms | no (cached 10 min) | `503`, nothing stored (D54) |
| risk `POST /internal/risk/assess` | 2 s | 50 % of last 20 calls, open 30 s | `EN_ATTENTE` + `202` |
| auth `POST /api/v1/auth/login` | 2 s | no | job skips this tick |

The caller's JWT is forwarded. The re-evaluation job has no caller, so it logs in with the service account (D55). Each client has its own pool with a 30 s connection lifetime and no automatic retry.

Re-evaluation job (D56): every `transaction.reevaluation.interval-ms` (30 s), each replica claims up to 50 `EN_ATTENTE` rows older than 10 s with `FOR UPDATE SKIP LOCKED` and sends them to risk again, reusing the original correlation id. It stops when the circuit is open.

Metrics: `transactions_pending` (EN_ATTENTE count), `resilience4j_circuitbreaker_state{name="risk"}`, `cache_gets_total{cache="customer_lookup"}`, plus the common `outbox_pending` and `http_client_requests_seconds`.

## Configuration

| Env var | Default | Meaning |
|---|---|---|
| `CUSTOMER_URL` | `http://localhost:8082` | customer-service base URL |
| `RISK_URL` | `http://localhost:8084` | risk-service base URL |
| `AUTH_URL` | `http://localhost:8081` | auth-service base URL (service-account login) |
| `TX_SERVICE_USERNAME`, `TX_SERVICE_PASSWORD` | empty | Service account (SIMULATEUR role), from a Sealed Secret. Without it, the job cannot re-evaluate and logs a warning |
| `DB_URL`, `DB_USER`, `DB_PASSWORD`, `RABBITMQ_*`, `JWKS_URI` | | As in every service |

## Run and test

```bash
cd services
./mvnw -pl transaction-service -am verify          # needs Docker (PostgreSQL, RabbitMQ, WireMock stubs)
./mvnw -pl transaction-service spring-boot:run     # needs PostgreSQL, RabbitMQ, customer, risk and auth
```
