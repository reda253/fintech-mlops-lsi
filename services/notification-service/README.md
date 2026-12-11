# notification-service

Owner: P1. In-app notifications for BLOCAGE and REVUE decisions, stored and pushed live over SSE. Port 8085, schema `notification`. Contract: `contracts/notification-service.yaml`. Spec: §3.4. Decisions: D14, D37, D63, D64.

## Flow

```
transaction-service ─► outbox ─► fintech.events
   transaction.decided.blocked / .review
        │
        ▼
notification.alerts  (durable, shared by every replica: each event is handled by ONE replica)
        │  AlertListener
        │    IdempotentConsumer: INSERT processed_events + INSERT notifications   (one transaction)
        │    duplicate eventId ─► skipped, nothing stored, nothing pushed
        │    no transactionId  ─► 3 attempts ─► notification.alerts.dlq
        ▼  after commit (D63)
notifications.live  (fanout)
   ├─► notification.live.<random>  (replica A) ─► LiveListener ─► SseHub ─► A's browsers
   └─► notification.live.<random>  (replica B) ─► LiveListener ─► SseHub ─► B's browsers
```

A browser is connected to one replica only. The fanout gives every replica a copy, so every browser sees every notification (§3.4). `transaction.decided.approved` is not bound to `notification.alerts` and never reaches the service.

## Endpoints

| Endpoint | Who | Notes |
|---|---|---|
| `GET /api/v1/notifications?unreadOnly=&type=&page=&size=&sort=` | ADMIN, ANALYSTE | Newest first (`createdAt,desc`). Sort on `createdAt` only, else `400`. `size` ≤ 200 |
| `PATCH /api/v1/notifications/{id}/read` | ADMIN, ANALYSTE | `204`, idempotent (keeps the first `readAt`). `404` if unknown |
| `GET /api/v1/notifications/stream` | ADMIN, ANALYSTE | SSE, see below |

The read flag is shared: one analyst marking a notification read marks it for everyone.

## SSE stream

Auth with the normal `Authorization: Bearer` header (D37; the frontend uses `@microsoft/fetch-event-source`).

```
:connected                       ← sent at once, flushes the headers

event:notification
id:9b2f…
data:{"id":"9b2f…","type":"BLOCAGE","transactionId":"…","amount":842.17,"reason":"MODELE_CONFIANT",
      "message":"Transaction 842.17 USD bloquée (probabilité de fraude 0.87)","read":false,"createdAt":"…"}

:ping                            ← every 15 s (SSE_HEARTBEAT_MS), keeps proxies from closing the stream
```

- The stream ends after 30 min (`SSE_TIMEOUT_MS`); the client reconnects.
- No replay of missed events (`Last-Event-ID` is ignored): after a reconnect the client reloads the list (D63).
- A client that cannot be written to is dropped. On shutdown every stream is completed, so graceful shutdown is not held up by open connections (D64).
- Gateway and Traefik route `/stream` with no response timeout and no buffering (`contracts/gateway-routes.md`). The response also sets `Cache-Control: no-cache` and `X-Accel-Buffering: no`.

## Failure behaviour

| Failure | Effect |
|---|---|
| RabbitMQ down | Nothing new arrives; events wait in transaction-service's outbox. REST and open streams keep working. Readiness stays UP (DB only) |
| Live publish fails after the commit | Notification stored; logged, `notification_live_publish_failures_total` +1; browsers see it on the next list reload |
| One replica dies | Its live queue is deleted with it; its browsers reconnect to another replica. `notification.alerts` is shared, so no event is lost |
| Same event delivered twice | `processed_events` skips it: one row, one push |
| Malformed event | 3 attempts, then `notification.alerts.dlq` |

## Metrics

`notification_sse_clients` (gauge, per replica), `notification_live_publish_failures_total`, plus the usual `http_server_requests`, all tagged `application=notification-service`.

## Run and test

```bash
cd services
./mvnw -pl notification-service -am verify          # needs Docker (Testcontainers PostgreSQL + RabbitMQ)
./mvnw -pl notification-service spring-boot:run     # needs PostgreSQL, RabbitMQ and auth-service (JWKS)
```

Two replicas locally: start a second one with `SERVER_PORT=8095`, open `curl -N -H "Authorization: Bearer $TOKEN" localhost:8085/api/v1/notifications/stream` and the same on `8095`, then publish a `transaction.decided.blocked` envelope on `fintech.events` (RabbitMQ UI, or transaction-service with ml-service `MODEL_MODE=mock` and an amount > 500). Both streams print the event; the table has one row.

| Test | What it proves |
|---|---|
| `NotificationServiceTest` | Event → notification mapping, French message, malformed payloads, idempotent read, `404` |
| `SseHubTest` | Client count gauge, dead clients dropped, shutdown completes every stream |
| `NotificationApiTest` | Role matrix (`401`/`403`), paging + filters in the contract shape, PATCH, SSE wire format, async dispatch through the security chain |
| `AlertListenerTest` | Real RabbitMQ: stored once, pushed to this replica, a second replica's queue gets its copy, duplicates, `approved` ignored, DLQ |
