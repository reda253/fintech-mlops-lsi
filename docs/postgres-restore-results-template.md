# PostgreSQL restore rehearsal evidence (Refs #40)

Status: NOT RUN. Fill in after the approved rehearsal; never mark planned work PASS.

| Item | Observed result |
|---|---|
| Window, team agreement and operator | Pending |
| Git revision / PR #140 merged and image deployed? | Pending |
| Context, PostgreSQL version, source and scratch DB | Pending |
| Live service images, original replicas and scheduler settings | Private record pending |
| External writers stopped, queues drained, outbox empty, no client connections | Pending |
| Backup start/end, bytes, SHA256 verified after off-host copy | Private record pending |
| Restore start/end and elapsed duration | Pending |
| Per-table counts, content hashes, empty tables noted | Pending |
| Full Flyway history, including Transaction V2 if expected | Pending |
| Owners and audit D35 privileges | Pending |
| Probe image and UID; readiness against scratch DB | Pending |
| Reports still match after probe | Pending |
| Stable Customer HMAC recovery material available | Pending |
| Same-key private Customer lookup (or N/A with reason) | Pending |
| Probe deleted, scratch DB removed | Pending |
| Original services/schedulers restored; MLflow resumed last | Pending |
| Original environment health/login verification | Pending |
| Differences, corrective actions, Reda review | Pending |

Keep raw SQL reports, counts by sensitive table, archive, credentials and recovery
keys in the restricted backup location, not this document or an issue. Reference
private evidence by an agreed identifier. Record aggregate pass/fail and any empty
dataset limitation here. This rehearsal measures the present dataset only; repeat
before the final shared sync and again with representative data before the demo.
