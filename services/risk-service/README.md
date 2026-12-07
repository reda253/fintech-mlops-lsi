# risk-service

Owner: P1. Calls the model, applies the decision policy and runs the human review queue. Port 8084, schema `risk`. Contract: `contracts/risk-service.yaml`. Spec: §2.5, §3.6, §3.7.

## Decision path

```
transaction ─► POST /internal/risk/assess
                 ├─ already assessed (same transactionId) ─► stored assessment, nothing called
                 ├─ customer GET /internal/customers/{id}/risk-profile  (cache 10 min)
                 │     └─ 404 / down and not cached ─► REVUE  CLIENT_INDISPONIBLE
                 ├─ ml-service POST /predict  (raw Sparkov fields, D13)
                 │     └─ down / slow / 4xx-5xx / circuit open / unreadable ─► REVUE  ML_INDISPONIBLE
                 └─ policy on the conformal prediction set
                       [0] ─► APPROUVER   [1] ─► BLOQUER   [0,1] or [] ─► REVUE  (MODELE_CONFIANT / MODELE_INCERTAIN)
```

ml-service never decides: risk-service applies the policy (`DecisionPolicy`). **Nothing is ever approved without a usable model answer.** Every REVUE opens an `OUVERTE` review in the same DB transaction as the assessment; its id is returned as `reviewId`. Feedback and labels come in their own issue.

The assessment stores what the model said: `fraudProbability`, `predictionSet`, `uncertainty`, `uncertaintyLevel`, `alpha`, `modelName`, `modelVersion` (opaque string: `1`, `mock`, ...) and `mlLatencyMs`. They are null when the model was not reached. `modelName` and `modelVersion` are returned apart; transaction-service joins them as `fraud-detector:1` (D57).

## Endpoints

| Endpoint | Who | Notes |
|---|---|---|
| `POST /internal/risk/assess` | any valid JWT (transaction-service, NetworkPolicy) | Always `200` with a decision. Idempotent on `transactionId`. `400` on invalid body |
| `GET /api/v1/risk/assessments/{transactionId}` | ADMIN, ANALYSTE | `404` if not assessed |
| `GET /api/v1/risk/reviews?status=&page=&size=&sort=` | ANALYSTE | Oldest first (`openedAt,asc`). Sort on `openedAt` or `closedAt`, else `400` |
| `GET /api/v1/risk/reviews/{id}` | ANALYSTE | Review + assessment + transaction snapshot + `version`. `404` |
| `POST /api/v1/risk/reviews/{id}/decision` | ANALYSTE | `{decision: APPROUVER\|BLOQUER, comment, version}`. `409` if decided or stale, `404`, `400` |

## Review queue (§3.7, D62)

```
REVUE ─► review OUVERTE (version 0)
analyst GET /reviews/{id} ─► reads version
analyst POST /reviews/{id}/decision {decision, version}
   ├─ review TRAITEE already               ─► 409
   ├─ version ≠ stored version (stale read) ─► 409
   ├─ another decision commits first (race) ─► @Version UPDATE hits 0 rows ─► 409
   └─ OK ─► TRAITEE + outbox review.completed (same transaction) ─► 200, version + 1
review.completed ─► transaction-service: EN_REVUE ─► APPROUVEE | BLOQUEE (source MANUELLE); audit
```

The analyst is the token's `preferred_username` and the event's `actor`. `finalDecision` is `APPROUVEE` or `BLOQUEE`, `modelVersion` is `name:version` (null if the model was not reached). Payload: `contracts/events.md`.

## Downstream calls (§3.6, D59, D60)

| Call | Timeout | Retry | Circuit breaker | On failure |
|---|---|---|---|---|
| customer `GET /internal/customers/{id}/risk-profile` | 500 ms | 1 (not on 4xx) | `customer-service` | cached profile, else REVUE `CLIENT_INDISPONIBLE` |
| ml-service `POST /predict` | 800 ms | 1, connection errors only | `ml-service` | REVUE `ML_INDISPONIBLE` |

Breakers open at 50 % failures over the last 20 calls and stay open 30 s. The caller's JWT is forwarded to customer-service; `/predict` gets no token. `X-Correlation-Id` is forwarded to both. Each client has its own pool, 30 s connection lifetime (`common` `PooledHttp`, D61).

Metrics: `risk_decisions_total{decision,reason}`, `risk_reviews_completed_total{final_decision}`, `resilience4j_circuitbreaker_state{name="ml-service"|"customer-service"}`, `cache_gets_total{cache="customer_risk_profile"}`, `http_client_requests_seconds`.

## Configuration

| Env var | Default | Meaning |
|---|---|---|
| `ML_URL` | `http://localhost:8000` | ml-service base URL |
| `CUSTOMER_URL` | `http://localhost:8082` | customer-service base URL |
| `DB_URL`, `DB_USER`, `DB_PASSWORD`, `RABBITMQ_*`, `JWKS_URI` | | As in every service |

## Run and test

```bash
cd services
./mvnw -pl risk-service -am verify          # needs Docker for AssessApiTest (PostgreSQL); WireMock stubs customer and ml
./mvnw -pl risk-service spring-boot:run     # needs PostgreSQL, customer-service and ml-service
```

With ml-service in `MODEL_MODE=mock` (`docker compose up ml-service`), the three decisions come from the amount: `> 500` → BLOQUER, `200..500` → REVUE, else APPROUVER. Stop ml-service to see REVUE `ML_INDISPONIBLE`.
