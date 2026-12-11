# audit-service

Owner: P1. Port 8086, schema `audit`. Spec §3.4, decisions D35, D65, D66. Contract: [`contracts/audit-service.yaml`](../../contracts/audit-service.yaml).

The service keeps an append-only log of **every** domain event: who, what, when, and which model version. It is read-only for ADMIN users, and PostgreSQL itself guarantees that a trace can never be changed or deleted.

## Flow

```
transaction / risk / auth --outbox--> fintech.events (topic)
                                          | binding "#"
                                          v
                                      audit.all --(3 attempts)--> fintech.dlx --> audit.all.dlq
                                          |
                                     AuditListener --> AuditRecorder
                                          INSERT INTO audit_events (...) ON CONFLICT (event_id) DO NOTHING
```

- **One statement per event.** It is atomic and idempotent: a redelivered event inserts nothing. There is no `processed_events` table.
- The message is acked only after the row is committed. If the database is down, the message is retried and then dead-lettered. It is never lost silently.

### What gets stored (D65)

| Event type | `entity_type` | `entity_id` | `model_version` |
|---|---|---|---|
| `transaction.decided.approved` / `.review` / `.blocked` | `TRANSACTION` | `transactionId` | `modelVersion` (null for `ML_INDISPONIBLE`) |
| `review.completed` | `REVIEW` | `reviewId` | `modelVersion` |
| `auth.login.succeeded` / `.failed` | `USER` | `userId` (null for an unknown user) | null |
| anything else | null | null | null |

Every row also has the following fields:
- `event_id`, `type` and `producer`;
- `actor` (the username, or `system`);
- `correlation_id`;
- `occurred_at` (from the event) and `received_at` (set by the database);
- the raw `payload` (JSONB).

| Input | Result |
|---|---|
| Unknown event type | Stored, without an entity |
| `correlationId` that is not a UUID | Stored, with `correlation_id = null` and a warning |
| Missing `producer` | Stored as `unknown` |
| Value longer than its column (64) | Cut to the column length |
| No `eventId`, `type` or `occurredAt`, payload not an object, or unreadable JSON | 3 attempts, then `audit.all.dlq` |
| Same `eventId` again | Skipped; `audit_events_duplicates_total` goes up |

## Append-only, enforced by the database (D35)

| Role | Owns | Can |
|---|---|---|
| `audit_migrator` | schema `audit` and its tables | everything; used **only** by Flyway (`FLYWAY_USER` / `FLYWAY_PASSWORD`) |
| `audit_user` | nothing | `SELECT` and `INSERT` on `audit_events`, through default privileges; the application runs as this user (`DB_USER` / `DB_PASSWORD`) |

A table owner can always run UPDATE and DELETE, so the runtime user must not own anything. The roles and grants come from [`deploy/sql/00_schemas_users.sql`](../../deploy/sql/00_schemas_users.sql). After a restore, [`deploy/sql/verify_postgres_restore.sql`](../../deploy/sql/verify_postgres_restore.sql) checks them again.

The code is append-only too:
- the entity is `@Immutable`;
- the repository has no `save` or `delete`;
- there is no write endpoint.

## API

`GET /api/v1/audit`: ADMIN only (ANALYSTE and SIMULATEUR get 403).

| Parameter | Meaning |
|---|---|
| `type` | An exact type, or a prefix ending at a dot. `transaction.decided` matches all three decision types. It is matched literally, with no wildcards. |
| `actor`, `entityId`, `correlationId` | Equality |
| `from`, `to` | Range on `occurredAt`: `from` inclusive, `to` exclusive. `from` after `to` gives 400 |
| `page`, `size`, `sort` | `size` is at most 200. Default sort `occurredAt,desc`. Only `occurredAt` and `receivedAt` are sortable; any other field gives 400 |

```bash
curl -H "Authorization: Bearer $ADMIN_TOKEN" \
  "http://localhost:8086/api/v1/audit?type=transaction.decided&from=2026-11-20T00:00:00Z&size=50"
```

The response is `{content: [AuditEvent], page: {number, size, totalElements, totalPages}}`. Each event's `payload` is returned as a JSON object.

## Metrics

| Metric | Meaning |
|---|---|
| `audit_events_stored_total{type}` | Traces written |
| `audit_events_duplicates_total` | Redeliveries skipped |

The usual metrics are also available: `http_server_requests_*`, RabbitMQ listener metrics, and the depth of `audit.all.dlq` from the RabbitMQ exporter.

## Run

The service needs PostgreSQL, bootstrapped once by `deploy/sql/00_schemas_users.sql`, and RabbitMQ.

```bash
cd services
DB_PASSWORD=... FLYWAY_PASSWORD=... ./mvnw -pl audit-service spring-boot:run
```

To check by hand that the log is append-only:

```console
$ psql -U audit_user -d fintech -c "UPDATE audit.audit_events SET actor = 'x'"
ERROR:  permission denied for table audit_events
```

## Tests

```bash
cd services && ./mvnw -pl audit-service -am verify
```

The integration tests need Docker and are skipped without it. They share a single Spring context, backed by a PostgreSQL that runs the **real** bootstrap script (D66).

| Test | Proves |
|---|---|
| `AuditEntityMapperTest` | The mapping table above, correlation-id parsing and truncation |
| `AppendOnlyTest` | Through the application's pool as `audit_user`: INSERT and SELECT work. UPDATE, DELETE, TRUNCATE, DROP, ALTER and CREATE fail with `42501`. The schema and the table are owned by `audit_migrator`, which ran Flyway |
| `AuditListenerTest` | Real RabbitMQ: each type is stored with its mapping and JSONB payload; unknown types and bad correlation ids are kept; a duplicate is stored once; a malformed event goes to `audit.all.dlq` |
| `AuditApiTest` | 401 and 403 for every role except ADMIN, no write endpoint, newest first, payload as an object, every filter, paging, the sort whitelist, and 400 errors |
