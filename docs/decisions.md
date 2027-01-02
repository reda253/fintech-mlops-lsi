# Architecture decisions

Rule (§10.7): **every new architecture decision is added here**, in the PR that implements it. D1–D32 come from the architecture document v1.0 (§2.6), where the alternatives and full justifications are listed.

| # | Decision | Rejected alternatives | Why |
|---|---|---|---|
| D1 | Sparkov dataset | ULB, PaySim, IEEE-CIS | Customers, merchants and categories map onto our services; time split already provided |
| D2 | GitHub monorepo | One repo per service | Simpler for 5 people and Argo CD; one PR can change a contract and both sides |
| D3 | Local kind cluster | Managed cloud | Free; enough for replicas, HPA, probes, rollback |
| D4 | Sync REST + RabbitMQ for notification/audit | REST only, Kafka | Takes non-critical services off the payment path; lighter than Kafka |
| D5 | One PostgreSQL instance, one schema + user per service | One DB per service | Logical isolation kept, ~1 GB RAM saved |
| D6 | JWT validated at the gateway and re-validated by each service | Service tokens, mTLS | Enough for scope; defence in depth |
| D7 | Kubernetes-native service discovery | Eureka | DNS + Services are enough |
| D8 | GitHub Actions (CI) + Argo CD (CD) | Self-hosted runner, manual deploy | Cluster never exposed; rollback via Git |
| D9 | ML pipeline = GitHub Actions + MLflow | Prefect | One less tool |
| D10 | SonarCloud | Self-hosted SonarQube | Free for public repos, no RAM cost |
| D11 | Calibration + conformal prediction (MAPIE) | Ensembles, bootstrap | Statistical coverage guarantee justifies human review |
| D12 | Three-way decision | Two-way | Certain cases automated, uncertain ones go to a human |
| D13 | Preprocessing inside the model pipeline; ml-service gets raw fields | Features computed in Java | No train/serve skew |
| D14 | In-app notifications only (stored + SSE) | Email, logs | Light, visible in the demo |
| D15 | Transactional outbox | Publish after commit | No lost events when pods are killed |
| D16 | Notification and audit owned by P1 | Owned by P4 | All Spring code under one owner |
| D17 | No customer-history features (stateless model) | 24 h aggregates | Simpler; Sparkov already separable |
| D18 | Gender and age kept, with a fairness audit | Drop them | Synthetic data, transparent audit |
| D19 | Simulated chargebacks: delayed true labels | Analyst labels only | Real production precision/recall/coverage |
| D20 | Model version pinned in Git, promoted by auto-merged PR (`AUTO_MERGE`) | Manual PR, MLflow alias + hot reload | Git is the single source of truth |
| D21 | Traefik ingress controller | Ingress NGINX (retired 03/2026), Envoy Gateway | Maintained, light, standard `Ingress` |
| D22 | Sealed Secrets | Secrets created by script | Everything deployable from Git |
| D23 | kind with 3 nodes | Single node | Replica spread and node-failure test |
| D24 | Automatically prepare a protected rollback PR after failed e2e; recovery requires reviewed merge | Direct main push, bypass actors, Argo Rollouts | Git remains authoritative; main protection and CODEOWNER approval remain enforced |
| D25 | Security bonuses (cosign, ZAP) postponed | Plan them now | Only if time remains after S12 |
| D26 | Alerts to Discord | Slack, Grafana only | Free, on phones during the demo |
| D27 | Loki + Grafana Alloy | kubectl logs | Search by correlationId (~0.6 GB RAM) |
| D28 | k6 on a second laptop | k6 on the cluster machine | Unbiased measurements |
| D29 | 3 runs per experiment, median + range | Single run | Robust results |
| D30 | Spring Boot 4.1 + Java 21 | Boot 3.5, Java 25 | 3.x out of OSS support since 06/2026 |
| D31 | Reactive Spring Cloud Gateway (WebFlux) | Gateway Server MVC | Best documented, fits SSE |
| D32 | Contract-first OpenAPI | Code-first | Unblocks P3/P4/P5 from S2; CI checks code against contract |

## New decisions (after v1.0)

| # | Date | Decision | Rejected alternatives | Why |
|---|---|---|---|---|
| D33 | 2026-10-04 | `POST /api/v1/transactions` carries the raw card number (`cardNumber` = Sparkov `cc_num`). transaction-service resolves it with `POST /internal/customers/lookup` on customer-service (cached), then stores only `customerId` + `cardLast4` | Simulator sends `customerId`; transaction-service computes the HMAC | The simulator cannot know internal ids, and the HMAC key must stay in customer-service only (§6.9). Adds the flow transaction → customer to the NetworkPolicies (P4) |
| D34 | 2026-10-04 | risk-service reads the customer through `GET /internal/customers/{id}/risk-profile` (only the 6 fields `/predict` needs), not the public `GET /api/v1/customers/{id}` | Public endpoint with the propagated token | The propagated token is SIMULATEUR, which has no customer-read right (§3.8). Also data minimisation |
| D35 | 2026-10-04 | The audit schema is owned by `audit_migrator` (Flyway only). The runtime `audit_user` gets INSERT + SELECT through default privileges | `audit_user` owns the schema | A schema owner can always UPDATE/DELETE, so append-only would not be enforced by the database |
| D36 | 2026-10-04 | Users CRUD lives under `/api/v1/auth/users` | `/api/v1/users` | Keeps the one-prefix-per-service routing rule (`/api/v1/{domain}/**`) |
| D37 | 2026-10-04 | SSE auth uses the `Authorization` header (frontend: `@microsoft/fetch-event-source`) | Token in the query string | Tokens in URLs end up in access logs |
| D38 | 2026-10-19 | `common` ships Spring Boot auto-configurations (correlation filter, Problem Details advice, resource-server `SecurityFilterChain`). Services add role rules through `AuthorizationRules` beans | A base class or `@Import` in every service; one hand-written `SecurityFilterChain` per service | One place to fix bugs (P1 plan, "write it once"). Same probe, 401/403 and JWT rules in every service. The gateway (WebFlux) is untouched: the web dependencies are optional and the configs are servlet-only |
| D39 | 2026-10-19 | JSON logs use Spring Boot's built-in ECS format (`service.name`, MDC → `correlationId`), set by `common`. `LOG_FORMAT=plain` turns it off for local runs | Logstash encoder dependency; per-service `logback-spring.xml` | No extra dependency, no per-service config. Loki/Alloy parse ECS as plain JSON (D27) |
| D40 | 2026-10-19 | An incoming `X-Correlation-Id` that is not a UUID is replaced with a new one | Trust any value | The header comes from the client and goes into every log line and event (log injection). The contract already declares `format: uuid` |
| D41 | 2026-10-29 | auth-service RS256 key: only the private key (PKCS#8 PEM) is configured, from the K8s Secret `JWT_PRIVATE_KEY`; the public key is derived from it and `kid` = RFC 7638 thumbprint. Rotation is manual: emergency = replace the Secret and restart auth; planned = publish old + new public keys in the JWKS for 15 min (access-token lifetime) | Key generated at startup; separate public-key secret; automatic scheduled rotation | Replicas generating their own key would publish different JWKS and cause random 401s. One secret cannot get out of sync. Refresh tokens are opaque DB tokens, not signed, so a rotation never forces users to log in again. Automatic rotation is out of scope |
| D43 | 2026-11-08 | `GET /actuator/prometheus` is open without a token in every Java service (`common`) and in the gateway. The rest of the actuator still needs a JWT, except the two probes. Keeping it internal is a network job. In place: the Ingress (`deploy/k8s/apps/ingress.yaml`) sends only `/api` to the gateway and `/` to the frontend, so no service port is reachable from outside the cluster. **Still required before production** (P4): a NetworkPolicy that lets only the `monitoring` namespace reach service ports; until then any pod inside the cluster can read the metrics | Keep the token and give Prometheus a JWT; separate management port for the actuator | Prometheus cannot get or refresh a 15-min JWT, and a long-lived token would be a secret to manage. A management port changes every Deployment, Service, probe and ServiceMonitor; it stays the upgrade path if the NetworkPolicy approach is not enough. Already enforced in code: the gateway never routes `/actuator/**` (NeverRoutedTest), and only `GET` on the exact path is open. Metrics hold no secrets |
| D42 | 2026-11-08 | Login rate limit (`POST /api/v1/auth/login`) is in memory, per gateway pod: GCRA token bucket per client IP, default burst 5 refilled over 1 min (`LOGIN_RATE_LIMIT_CAPACITY`, `LOGIN_RATE_LIMIT_PERIOD`). Client IP = last `X-Forwarded-For` entry (the one Traefik appends). Refusal = `429` Problem Details + `Retry-After` | Redis + Spring Cloud Gateway `RedisRateLimiter`; sticky sessions at Traefik; Traefik `RateLimit` middleware; first `X-Forwarded-For` entry | The goal is to slow brute force, not to enforce an exact quota, and the spec rules out Redis (§3.4). With N replicas the effective limit is about N times higher and a pod restart resets it; both are accepted. Sticky sessions would break the even balancing that the 30 s pool lifetime relies on. The first `X-Forwarded-For` entry is client-controlled, so a forged header would give a fresh limit on every request. Upgrade path: `RedisRateLimiter`, no route change |
| D44 | 2026-11-10 | **Post hoc**, Basma accepts alpha grid {0.01, 0.02, 0.03, 0.05, 0.10} and review capacity <= 2%; select the smallest eligible alpha using choice-block review rate only, without labels. The review rate is not monotonic because empty and ambiguous sets both require review. The previously observed evaluation block gives exploratory results after this change | Retain the previous grid; increase review capacity | Investigate the review-rate minimum while keeping the capacity gate; log the protocol-change reason before rerunning |
| D45 | 2026-11-09 | **Post hoc**, Basma sets the non-negligible PR-AUC effect threshold to 0.01; selection remains provisional and no champion is promoted automatically | Leave the threshold unspecified | Transparently record the decision made after benchmark results were observed |
| D46 | 2026-11-05 | **Post hoc** internal chronological splits: 50/50 for calibrator fit/comparison; 50/25/25 for conformal quantile fit/alpha choice/evaluation | Reuse the same observations for fitting and evaluation | Keep the comparisons and evaluations distinct; this precision was made after observing the benchmark |
| D47 | 2026-11-12 | Shared environments run with `AUTH_DEMO_ACCOUNTS=false`: at startup auth-service disables the three V2 demo accounts (sessions revoked) and creates a bootstrap ADMIN from a Sealed Secret (`AUTH_BOOTSTRAP_ADMIN_USERNAME`/`_PASSWORD`, created only if absent, never overwritten). It refuses to start if demo accounts are off and no enabled ADMIN exists. Then one personal account per member: ADMIN for Reda, Assil and Hakima, ANALYSTE for all five; one SIMULATEUR service account for the simulator and a separate one for k6. Local dev keeps the demo accounts | Edit `V2__seed_users.sql`; a V3 migration that disables them everywhere; keep the demo accounts with changed passwords | The V2 passwords are public in the README, including an ADMIN. Editing V2 breaks the Flyway checksum on databases that already ran it, and a V3 would also break local dev and the e2e tests. Creating users needs an ADMIN, so the first one must come from config. Separate service accounts keep simulator and load-test traffic apart in the audit log |
| D49 | 2026-11-21 | Outbox and idempotent consumer in `common` use plain JDBC (`JdbcClient`), not a JPA entity. The relay sends the stored envelope bytes unchanged (`message_id`, `X-Correlation-Id`, persistent, publisher confirm awaited before marking). Every AMQP service declares the whole durable topology of `contracts/events.md` (exchanges, queues, DLQs, bindings). Retry/DLQ rules (3 attempts, then reject → `fintech.dlx`) and `publisher-confirm-type=correlated` are lowest-priority defaults set by `common`. The relay is opt-in (`fintech.outbox.enabled=true`: auth, transaction, risk). Services pin `spring.datasource.hikari.schema` so plain JDBC hits their schema | JPA `OutboxEvent` entity; re-serialize at publish time; each consumer declares only its own queue; retry settings copied into every `application.yml` | Native `FOR UPDATE SKIP LOCKED`, `jsonb` and `ON CONFLICT` with no `@EntityScan` across packages, and the insert still joins the JPA transaction. A queue that does not exist yet makes the topic exchange drop the event while the confirm still says ack, so producers must declare it too. One place for delivery rules ("write it once") |
| D50 | 2026-11-22 | customer-service loads the Sparkov cardholders at startup from the raw CSV files named in `CUSTOMER_SEED_PATH` (one customer per `cc_num`, customer columns only, never `is_fraud`), computing the HMAC fingerprint with `CARD_HMAC_KEY`. It runs only when the table is empty, in one transaction, with `ON CONFLICT DO NOTHING`, before readiness. The card-number pattern is widened to 11–19 digits in the customer and transaction contracts | Flyway SQL data migration; admin CSV import endpoint; one-shot K8s Job | A SQL migration cannot compute the HMAC without the key, and committing card numbers or a key-dependent seed is out of the question. An import endpoint needs a manual step after every fresh deploy. A Job adds a manifest for the same result. Sparkov has 11-digit card numbers, which the old 12–19 pattern rejected |
| D48 | 2026-11-12 | **Post hoc**, accord écrit d’Omar transmis par Basma : accord conditionnel pour une seule seconde mesure du candidat D44 figé : aucune exécution avant merge des correctifs, CI verte et intégration de l’option B. Seule la CLI `evaluate_final_candidate.py` lit la source finale ; le Job consomme ses artefacts vérifiés | Réévaluer avec réglage du modèle ; deux lecteurs officiels du jeu final ; relances par simple changement de motif | Compléter les IC bootstrap et l’audit d’équité absents le 10 novembre, sans nouvelle sélection ni promotion. Seconde mesure post hoc, non indépendante ; conditions détaillées ci-dessous |
| D51 | 2026-11-22 | Reprise `--resume` d'une exécution D48 interrompue après `predictions_saved` : métriques et IC reconstruits depuis `predictions.csv` vérifié, manifeste complété, `completed` enregistré avec le même `launch_id`, sans relire le jeu final | Relancer la mesure (seconde lecture) ; éditer le journal ; laisser la réservation bloquer D48 | La source finale reste lue une seule fois ; le protocole approuvé est inchangé |
| D52 | 2026-11-28 | **Constat d'équité D48 documenté et modèle conservé** : les écarts mesurés (blocage automatique F 94,42 % vs M 98,17 % ; légitimes bloqués 1,60 % vs 1,06 % ; revue 0,84 % vs 0,51 % ; 7 506 légitimes bloqués pour 2 062 fraudes, précision 21,55 % ; 60 fraudes approuvées automatiquement, 2,80 %) sont publiés tels quels, sans réglage post-mesure. La future évaluation indépendante utilisera des **données nouvelles** (trafic de production avec étiquettes de chargeback, D19, ou jeu acquis séparément), avec protocole pré-enregistré avant toute remédiation, développée sur le développement uniquement | Régler les seuils sur le test final ; réutiliser `fraudTest.csv` pour valider la remédiation ; retirer les attributs | Le test final a été lu deux fois (10 novembre et D48) et aucun bloc n'en reste inutilisé ; toute remédiation validée sur ce même jeu serait circulaire. Le constat reste descriptif : causes non établies, indépendance des transactions supposée, comparaisons d'âge exploratoires. **Acceptée le 21/12/2026 par P1 (Reda) et P2 (Basma)** : trois seuils d'alerte (M−F > 5 pts ; F/M légitimes bloqués > 1,75 ; F/M revue > 2), surveillance P2/P5 ; ne régularise pas l'alias `champion` |
| D53 | 2026-11-28 | **Dérogation unique** pour une nouvelle tentative après interruption : document signé ciblant un `launch_id`, l'état constaté et les empreintes modèle/source/protocole/journal ; consommée sous `journal_lock` (clôture `failed` si nécessaire, puis réservation avec `supersedes`), compteur dans le journal, rejeu impossible. Garde renforcée : toute tentative D48 antérieure bloque, `completed` refuse toujours | Contourner le blocage par un nouveau `decision_id` ; expiration automatique ; réutiliser la dérogation | Préserve la lecture unique et l'immutabilité du journal ; une interruption entre `failed` et `reserved` reste bloquante et exige une nouvelle revue. Proposée, non implémentée |
| D54 | 2026-11-29 | transaction-service resolves the card (`POST /internal/customers/lookup`) **before** saving the transaction: 500 ms timeout, no retry, no circuit breaker. Unknown card → `422`; customer-service down → `503` and nothing is stored, the caller retries with the same `transNum`. Results are cached in memory (Caffeine, 10 min, 100k entries), keyed by SHA-256 of the card number, never the number itself; failures are not cached | Insert `EN_ATTENTE` first and resolve later; make `customer_id` nullable; cache keyed by the raw card number | `customer_id` and `card_last4` are `NOT NULL` and the decision needs the customer, so a row without them is useless. A `503` is safe because the POST is idempotent. A card always belongs to the same customer, so caching is correct; the raw number must not sit in a heap dump as a map key |
| D55 | 2026-11-29 | Calls to `/internal/**` forward the caller's JWT (D33, D34). Outside a request (the re-evaluation job) transaction-service uses its own SIMULATEUR service account (`TX_SERVICE_USERNAME` / `TX_SERVICE_PASSWORD`, Sealed Secret), logs in through `POST /api/v1/auth/login` on auth-service and reuses the token until 1 min before `exp` | Open `/internal/**` without a token and rely on the NetworkPolicy only; store the caller's token with the transaction | Keeps the defence in depth of D6. A stored token expires after 15 min, so a transaction pending longer could never be re-evaluated. One more service account, created by an ADMIN like the simulator's (D47) |
| D56 | 2026-11-29 | The `EN_ATTENTE` job (every 30 s, every replica) claims rows in one statement: `UPDATE … SET last_attempt_at = now() WHERE id IN (SELECT … FOR UPDATE SKIP LOCKED LIMIT 50) RETURNING id`, only for rows older than 10 s (`min-age`) and not tried in the last 10 s. It stops when the risk circuit is open. V2 adds `correlation_id` (the creating request's id, reused by the job's risk call and event) and `last_attempt_at` | ShedLock / one leader replica; hold `FOR UPDATE` during the HTTP call; no claim at all | No lock is held during the 2 s call and two replicas never take the same row in a tick. `min-age` leaves the creating request time to finish. A double call stays harmless: risk is idempotent on `transactionId` and the transition only applies from `EN_ATTENTE` |
| D57 | 2026-11-29 | `modelVersion` on transactions and `transaction.decided.*` events is `modelName:modelVersion` (`fraud-detector:8`), built from risk's `Assessment`, which returns them apart. A `review.completed` for an unknown transaction or one not `EN_REVUE` is logged and acknowledged; a payload without `transactionId`/`finalDecision` goes to the DLQ after the retries | Copy risk's bare `modelVersion` (`8`); DLQ every unexpected `review.completed` | The transaction contract and events.md already show `fraud-detector:8`. An out-of-order or replayed review must not loop through the DLQ; a malformed one is a bug worth seeing there |
| D58 | 2026-12-05 | **Montée MLflow 3.18.0** (CVE-2026-53995) : image serveur `v3.18.0-full`, `mlflow`/`mlflow-skinny`/`mlflow-tracing` dans `ml/`, `mlflow-skinny` dans `ml-service/`, `PIP_REQUIREMENTS` de l'artefact modèle, après `pg_dump` du schéma `mlflow` + copie du PVC et répétition complète sur une copie restaurée | Backport interne `3.17.2+fintech.security.1` ; rester en 3.17.2 avec dérogation écrite | Seule 3.18.0 ferme l'avis et remet `Security scans` au vert sans exception : le job lit les déclarations de version, donc un backport reste détecté, exige une exemption, et laisse l'image serveur déployée non corrigée |
| D59 | 2026-12-06 | risk-service reads the customer profile with 500 ms, 1 retry (not on 4xx) and its own circuit breaker, and caches it 10 min (Caffeine). If the profile is unknown (`404`) or unavailable and not cached, the decision is REVUE `CLIENT_INDISPONIBLE` and ml-service is not called. Every assessment that ends in REVUE opens an `OUVERTE` review in the same DB transaction | Fail the call (`503`) so transaction-service keeps it `EN_ATTENTE`; call the model with partial customer fields | The contract promises "always a decision" and never auto-approves. The model needs all six customer fields (D34), so guessing them would skew it. A review is the safe outcome and a human sees it |
| D60 | 2026-12-06 | risk → ml-service: connect 200 ms, read 800 ms, 1 retry only when the request never reached ml-service (connection refused, empty response), breaker named `ml-service` (50 % of 20 calls, open 30 s). A 4xx/5xx, a timeout, an open circuit or a `200` the policy cannot use (set not a subset of {0,1}, probability or uncertainty outside [0,1], unknown `uncertainty_level`, missing model name/version) all give REVUE `ML_INDISPONIBLE` with null model fields, and count as breaker failures. `model.version` is stored as an opaque string | Retry timeouts and 5xx; trust any `200`; decide on `prediction` or `fraud_probability` when the set is unreadable | A timeout already used the 800 ms budget and a retry would exceed transaction's 2 s. A malformed answer is a model bug: deciding on it could auto-approve. The Grafana panels and alerts match `.*ml.*`. The served version changes without risk knowing (D48 handoff) |
| D61 | 2026-12-06 | `PooledHttp` (per-client pool, timeouts, 30 s connection lifetime, no automatic retry) and `CallerTokenInterceptor` (forwards the caller's JWT) move to `common` (`ma.fintech.common.http`, `httpclient5` optional). Retries are done by each client, which knows which failures are safe to repeat | Copy them into each service; let HttpClient retry | One copy instead of one per service, as CLAUDE.md asks for shared plumbing. HttpClient cannot tell a safe retry from an unsafe one |
| D62 | 2026-12-06 | Deciding a review (`POST /api/v1/risk/reviews/{id}/decision`, ANALYSTE only) has two guards, both `409`: the `version` the analyst sends must still be the stored one (stale read), and JPA `@Version` makes the `UPDATE … WHERE version = ?` fail if another decision committed in between (race). A review already `TRAITEE` is a `409` too. The analyst is the JWT `preferred_username` (else `sub`). `review.completed` is written to the outbox in the same transaction, with the analyst as `actor`, `finalDecision` `APPROUVEE`/`BLOQUEE` (transaction's status names) and `modelVersion` as `name:version` (D57) | Pessimistic lock (`SELECT … FOR UPDATE`) while the analyst reads; last write wins; `@Version` alone without the version from the request | An analyst reads a review for minutes: holding a row lock that long is impossible, and last-write-wins silently overwrites a colleague. Checking the request's version also catches the case where the analyst decided on a screen that another analyst already changed, which `@Version` alone (fresh read in the same request) would not see |
| D65 | 2026-12-11 | audit-service stores **every** event of `audit.all` with one `INSERT … ON CONFLICT (event_id) DO NOTHING` (JdbcClient, no `processed_events`). Indexed columns come from the type: `transaction.decided.*` → `TRANSACTION`/`transactionId` + `modelVersion`; `review.completed` → `REVIEW`/`reviewId` + `modelVersion`; `auth.login.*` → `USER`/`userId`; any other type is stored with no entity. `actor` comes from the envelope. A correlation id that is not a canonical UUID is stored as `null`, a missing producer as `unknown`, and long values are cut to the column length. Only an envelope without `eventId`, `type`, `occurredAt` or an object `payload` (or unreadable JSON) fails, and goes to `audit.all.dlq` after the 3 attempts. The API filter `type` is an exact type or a dot-boundary prefix, matched literally | Reject unknown types or bad fields to the DLQ; JPA `save` + `processed_events`; `type` as a SQL `LIKE` pattern | The audit log must hold 100 % of the events (§1, C6 counts them): a cosmetic defect must never cost a trace, and the raw payload is kept anyway. One statement is atomic and idempotent by itself, and it is the only write `audit_user` may do. A literal prefix keeps `%`/`_` from turning a filter into a scan of everything |
| D66 | 2026-12-11 | audit-service integration tests run against a PostgreSQL bootstrapped by the **production** `deploy/sql/00_schemas_users.sql` (via psql in `docker-entrypoint-initdb.d`), with Flyway as `audit_migrator` and the application as `audit_user`; never `@ServiceConnection` (superuser). `AppendOnlyTest` proves through the application's own pool that UPDATE, DELETE, TRUNCATE, DROP, ALTER and CREATE all fail with SQLState `42501`. The repository is a plain `Repository` (no `save`/`delete`) and the entity is `@Immutable` | A test-only copy of the grants; connect as the container superuser and check `has_table_privilege` only | A copy could drift from the real script; a superuser bypasses every grant, so it would prove nothing. Running the statements shows the guarantee itself, not a description of it |
| D63 | 2026-12-11 | notification-service re-broadcasts a stored notification on the `notifications.live` fanout **directly with `RabbitTemplate`, after the commit**, not through an outbox. A failed live publish is logged and counted (`notification_live_publish_failures_total`), never thrown. No `Last-Event-ID` replay: on reconnect the browser reloads `GET /api/v1/notifications` | Outbox table in the `notification` schema; publish inside the transaction; replay missed events from `Last-Event-ID` | The live copy is not a domain event: the notification is already stored, and a lost push only delays it until the next list reload. An outbox would add a table, a relay and a purge for no durability gain. Throwing would retry an event `processed_events` already marks as done, so the retry would be skipped anyway |
| D64 | 2026-12-11 | Each notification-service replica binds to `notifications.live` with a Spring `AnonymousQueue` (`notification.live.<random>`, non-durable, exclusive, auto-delete, name chosen by the client). SSE: `event: notification`, `id`, JSON `data`; `: ping` every 15 s; 30 min emitter timeout; every stream completed on shutdown | Server-named queue (`""`); durable per-replica queue | Spring re-declares a client-named anonymous queue under the same name when the connection recovers, which a server-named queue does not do reliably. A durable queue per pod would outlive the pod and pile up messages nobody reads. Completing the streams on `ContextClosedEvent` keeps graceful shutdown (20 s) from waiting on open SSE connections |
| D67 | 2026-12-19 | `POST /api/v1/risk/feedback` only stores the label (first one wins). `FeedbackMatchingJob` (every 5 s, every replica) matches it with the assessment and with the analyst decision, claiming rows with `UPDATE … RETURNING` + `SKIP LOCKED`, then increments the counters after the commit. Adds `risk_conformal_evaluated_total{truth}` as the coverage denominator. `labelledAt` is the matching time, not the reception time. In monitoring, positive = `BLOQUER`, and ratios have no value without labels | Match inside the request and in `AssessmentService`/`ReviewService`; coverage over `risk_feedback_total` (§5.9) | Label, assessment and decision arrive in any order, and two concurrent transactions would miss each other; the decision path stays untouched. Decisions made without the model have no prediction set and would lower coverage. A `since` pull would miss a label matched late |
| D68 | 2026-12-21 | **Régularisation de l'alias `champion` sur `fraud-detector/1`** (option a de P1 dans #32) : retrait de l'alias sur v1 puis `register_champion --promote-version 1 --model-name fraud-detector --gates /home/omar/d48/quality-gates.json --evaluation-run-id cbb1cf0f1ca341b6baa59e73d80df489`, sans changement de code ni de ConfigMap. v1 est la version mesurée par D48 (`model_uri=models:/fraud-detector/1`) et déjà servie (D20) ; les trois versions partagent l'empreinte `aa1565caf7fed3af833a5613fd76416b6489c9a9f31ee8c523d65e5d9113da33` | Promouvoir v2/v3 (même empreinte, changement de ConfigMap et rollout inutiles) ; relâcher le contrôle de provenance (option b) | D48 et les pods servent déjà v1 ; la régularisation passe par le contrôle de provenance intact et laisse l'alias, `status=CHAMPION` et `evaluation_run_id` sur v1. Preuves dans la section D68 ci-dessous. Ne clôt pas #32 et ne remplace pas une promotion/rollback Git de bout en bout |
| D69 | 2026-12-21 | Traefik retries a request that fails with a network error (pod gone, connection refused or reset) once, through a `retry` middleware (`attempts: 2`, `initialInterval: 100ms`) declared in `deploy/bootstrap/traefik-values.yaml` (`extraObjects`, namespace `traefik`) and attached to the `websecure` entrypoint. No retry after an HTTP response, so a `503` is never replayed. The gateway itself does not retry (`contracts/gateway-routes.md`) | `Middleware` in `deploy/k8s/apps` referenced by an Ingress annotation; retry at the gateway; more attempts | Test C3 (§9.6): when an api-gateway pod is deleted, its requests go to the other pod instead of failing. A replay is safe for `POST /api/v1/transactions` (idempotent on `transNum`, §3.4) and for the other writes thanks to their own guards (review decision `409` on version, D62; feedback first label wins, D67; login creates nothing). Declaring it with Traefik keeps the app manifests to the kinds that Argo CD and the CI validators allow, and the CI kind cluster has no Traefik CRDs. It also covers the frontend and MLflow routes, which is harmless for network errors |
| D70 | 2026-12-21 | `GET /api/v1/risk/stats` counts the **automatic** decision of each assessment by `assessedAt` (`from` inclusive, `to` exclusive, both optional; `from` ≥ `to` is `400`). A REVUE stays in `review` after the analyst decides. Rates are fractions of `total`, 0 when it is 0. `openReviews` is the queue now, not filtered by the period. One JPQL aggregate on `AssessmentRepository` plus `ReviewRepository.countByStatus`. Delivered during the freeze as a contract fix: the endpoint was in the v1 contract but never implemented | Count final statuses after review; filter `openReviews` by period; null rates on an empty period | It measures what the policy decided, which is what the dashboard compares with the model; final statuses are already in `GET /api/v1/transactions?status=`. The dashboard shows the queue as it is now. A number is simpler for the frontend than a null. Restored as D70: first recorded as D68 in #170, then lost when #168 merged with its own D68 |
| D71 | 2026-12-21 | **Controlled degradation under overload (§9.5)**, set once in `common` as lowest-priority defaults (`ResilienceDefaultsEnvironmentPostProcessor`): at most 48 requests at once per pod (`OVERLOAD_MAX_CONCURRENT`); the next one gets an immediate `503` Problem Details with `Retry-After: 1` from `ConcurrencyLimitFilter` (after the correlation filter, before Spring Security; `/actuator/**` never limited; counted in `http_server_requests_rejected_total`). Tomcat behind it: 64 threads, 100 queued tasks, 100 pending connections. HikariCP: 4 connections per pod (`DB_POOL_SIZE`), 6 for transaction and risk (relay and jobs next to requests), and a 2 s wait (`DB_POOL_TIMEOUT_MS`) instead of 30 s. No connection from the pool, or PostgreSQL down, is `503` + `Retry-After`, not `500` | Tomcat limits alone; Resilience4j bulkhead; Hikari defaults (10 per pod, 30 s); bigger pools | A full Tomcat queue closes the connection without any response, so the `503` the spec asks for must come from the application. Probes must keep answering, or Kubernetes restarts a pod that is only busy. Budget at the HPA maximum (transaction 4, risk 4, customer, auth and notification 2, audit 1): 4×6 + 4×6 + 3×2×4 + 4 = 76 connections, under PostgreSQL's default 100 with MLflow and the reserved ones; the defaults would need 150. Neither service holds a connection during its remote calls, so small pools are enough. A 30 s wait would outlive the 2 s decision budget. The gateway (WebFlux) is not concerned: its timeouts already give `503` |


## D48 — autorisation conditionnelle de seconde mesure

Accord d’Omar communiqué par Basma le **12 novembre 2026**. Cette entrée
consigne l’accord ; elle ne certifie ni le merge, ni la CI distante, ni
l’intégration ou le déploiement de l’option B. Aucun lancement n’est effectué
par cette décision documentaire.

- Modèle figé : SHA-256
  `aa1565caf7fed3af833a5613fd76416b6489c9a9f31ee8c523d65e5d9113da33`.
- Source finale : même SHA-256 que le 10 novembre,
  `7e50d0ce13f08b45ed1740127fe56f9c90c8eeec37a11288a372afcc61efe3b3`.
- Alpha = **0,02**, beta, calibrateur, preprocessing et quantiles inchangés :
  aucun entraînement, aucune calibration, sélection d’alpha ou modification de seuils.
- Objet : IC bootstrap et audit d’équité manquants lors de la mesure du
  10 novembre. D48 est une **seconde mesure post hoc, non indépendante**.
  Les résultats du 10 novembre sont conservés et identifiés dans le rapport ;
  ils ne sont ni écrasés ni présentés comme une confirmation indépendante.
- Définitions gelées par genre et tranche d’âge : fraude bloquée automatiquement
  = ensemble `[1]` ; fraude interceptée = blocage ou revue ; faux positif réel
  = légitime dans `[1]` ; revue = ensemble `[]` ou `[0,1]`. Les effectifs,
  dénominateurs et mesures indéfinies doivent être explicites. Les indicateurs
  au seuil ponctuel 0,5 sont secondaires.
- Bootstrap : 10 000 tirages, seed 42, IC percentile à 95 %, unité transaction,
  mêmes tirages pour les métriques et groupes ; hypothèse d’indépendance des
  transactions signalée comme limite.
- Préconditions : code corrigé mergé, tests et CI verts, option B intégrée et
  vérifiée, protocole exact approuvé et empreinte enregistrée, sauvegarde du
  premier résultat et du journal.
  État au 20 novembre 2026 : code mergé (`bc30b93`, PR #117) et CI verte ;
  option B intégrée et vérifiée ; journal du 10 novembre et son dossier
  `previous_evaluation/` à fournir ; autorisation `approved: true` à produire
  après réception du hash du journal. La source finale normalisée en LF donne
  `7e50d0ce…` et le joblib gelé `aa1565ca…`, conformes à D44.
- Protocole D48 enregistré : texte `docs/final_evaluation_protocol.md` au commit
  `bc30b93` (inchangé sur `main`), SHA-256
  `b0bfaf9ba5b9c3b40dc91c52d34281227846fce4d11b24ff6bf9a166550adc24`. Toute
  modification du texte change cette empreinte et exige une nouvelle autorisation.
- Journal central configurable sur un volume monté, hors dépôt, réservé avant
  lecture ; liaison décision/source/modèle/texte du protocole. Une exécution
  complétée consomme D48, indépendamment du motif et du nom de révision. Toute
  autre exécution exige une nouvelle décision explicite.
- Prédictions sauvegardées immédiatement et atomiquement, SHA-256 dans le
  manifeste vérifié ; métriques, IC, équité, rapports et empreintes publiés dans
  MLflow. Les prédictions locales sensibles restent protégées ; leur publication
  éventuelle requiert un emplacement et des droits explicitement convenus.
- Option **B**, décidée par Omar : la CLI est le seul lecteur final ;
  `step_evaluate` consomme `final_metrics.json`, les portes et le hash du candidat,
  et refuse une absence ou incohérence. `run.py` ne charge plus `--test-path`
  pour l’évaluation finale. `final_metrics.py` demeure partagé. L’intégration
  (PR #117) exige en plus le joblib gelé (`--candidate-model`) : son empreinte
  doit être celle du candidat D44, la source doit être celle approuvée pour D48,
  et le modèle servi par MLflow doit produire les mêmes probabilités sur une
  sonde fixe. Les métriques sont bornées et cohérentes avec leurs effectifs.
- Tout problème d’équité est publié tel quel : aucun réglage des seuils ou
  changement post hoc des définitions après observation. XGBoost reste
  **provisional** ; aucune promotion n’est autorisée dans cette mesure.

## D51 — Résolution d'une exécution D48 interrompue

Décision du **22 novembre 2026**, après incident.

**Contexte.** L'exécution D48 a été lancée une fois puis interrompue : le journal
contient `reserved` et `predictions_saved`, sans entrée terminale, et le dossier
de sortie ne contient que `predictions.csv` (555 719 lignes, empreinte conforme
au manifeste) et un manifeste `status=predictions_saved`. Cause identifiée : le
bootstrap de 10 000 rééchantillonnages prenait environ 99 minutes sans aucune
sortie, et la machine a été interrompue. Le jeu final a donc déjà été lu une
fois ; une relance normale serait une seconde lecture, interdite par D48.

**Décision.** Ajouter une reprise `--resume <dossier>` à la CLI officielle. Elle
vérifie le manifeste et l'empreinte de `predictions.csv`, reconstruit les
métriques, les IC et l'équité à partir des prédictions sauvegardées (sans
relire `fraudTest.csv`), réécrit le manifeste complet, puis enregistre
`completed` avec le **même** `launch_id`. Le protocole approuvé
(`b0bfaf9b…adc24`) n'est pas modifié et aucune nouvelle autorisation n'est
nécessaire.

**Motifs.** La lecture unique est préservée ; la source finale reste lue par un
seul programme ; les artefacts repris sont produits par le même code que
l'exécution normale (`summarize_details` et `finish` sont partagés), donc
identiques à ceux d'une exécution non interrompue.

**Conséquences.** Le bootstrap est parallélisé au niveau du noyau de calcul
(masques précalculés, sommes entières via `bincount`) et affiche sa progression
toutes les 500 réplications ; la reprise reste une opération manuelle et
explicite, jamais automatique. Une interruption avant `predictions_saved` ne
laisse aucune reprise possible : `record_event` n'écrit pas d'entrée `failed`,
ce qui reste une lacune connue du journal.

**Numérotation.** Cette décision a d'abord été publiée sous `D49`, en collision
avec `D49` (outbox et consommateur idempotent, 21 novembre). Elle est renumérotée
`D51` après confirmation de P1 le 28 novembre ; `D49` reste réservé à l'outbox et
n'est pas modifié. Le journal réel de la mesure n'a enregistré que des entrées
`D48` : aucun journal ne porte `D49` pour cette reprise, il n'y a donc rien à
réécrire.

## D52 — Équité : constat, conservation du modèle, surveillance

Décision du **28 novembre 2026**, après l'audit d'équité de D48. Acceptée par
P1 (Reda) et P2 (Basma) le **21 décembre 2026**.

**Constat (descriptif, test final, IC 95 %, 10 000 tirages).**

| Groupe | N | Fraudes | Bloquées auto | Légitimes bloqués | Revue |
|---|---:|---:|---|---|---|
| F | 304 886 | 1 164 | 94,42 % [93,04 ; 95,71] | 1,60 % [1,55 ; 1,64] | 0,84 % [0,80 ; 0,87] |
| M | 250 833 | 981 | 98,17 % [97,28 ; 98,95] | 1,06 % [1,02 ; 1,10] | 0,51 % [0,49 ; 0,54] |

Au total, 7 506 légitimes bloquées pour 2 062 fraudes bloquées, soit 3,64 pour 1
et une précision des blocages de 21,55 % ; 60 fraudes ont été approuvées
automatiquement (2,80 %). Par tranche d'âge, le blocage automatique va de
94,39 % (26–35) à 98,64 % (0–25), écarts exploratoires.

**Décision.** Publier ces écarts tels quels et **conserver le modèle actuel**,
sans aucun réglage post-mesure : ni seuil conformal, ni calibration, ni
sélection. Aucun verdict binaire d'équité n'est tiré de l'audit ; les causes ne
sont pas établies, les comparaisons d'âge restent exploratoires et
l'indépendance des transactions est supposée (la corrélation par carte n'est pas
corrigée).

**Évaluation indépendante future.** Le test final a été lu deux fois
(10 novembre et D48) et aucun bloc n'en reste inutilisé : une future évaluation
ne peut donc pas venir de `fraudTest.csv`. Elle utilisera **des données
nouvelles** — trafic de production postérieur au déploiement avec étiquettes de
chargeback (D19), ou un jeu acquis séparément — avec un protocole pré-enregistré
**avant** tout travail de remédiation. La remédiation elle-même se développe
uniquement sur le développement ; aucun chiffre du test final ne sert à la
valider.

**Statut : acceptée le 21 décembre 2026 par P1 (Reda, @reda253) et P2 (Basma,
@Basmaabis).** Acceptation de P1 publiée dans #32 le 21 décembre 2026 ; accord
de P2 confirmé le même jour par message privé, en complément de sa confirmation
du constat publiée dans #32. Sont acceptés : le constat descriptif, la
conservation du modèle actuel sans réglage post-mesure, et l'évaluation future
uniquement sur données nouvelles avec protocole pré-enregistré. Aucun seuil
binaire d'équité ni effectif minimal par groupe n'est approuvé.

**Seuils d'alerte retenus** (calculés à chaque audit, comparés aux valeurs
actuelles ; tous au-dessus des valeurs actuelles, ils signalent une dégradation
et non l'état présent) :

| Indicateur | Valeur actuelle | Seuil d'alerte |
|---|---:|---:|
| Écart de blocage automatique des fraudes, M − F | 3,75 pts | > 5 pts |
| Rapport F/M des légitimes bloqués | 1,51 | > 1,75 |
| Rapport F/M des taux de revue | 1,65 | > 2 |

**Surveillance.** Audit hors ligne mensuel (`ml.fairness.audit` sur les
prédictions sauvegardées) lu par P2 (Basma) ; tableau de bord agrégé par P5
(Hakima), sous réserve de son accord. Un audit dont le volume par groupe est
trop faible pour un IC exploitable est signalé comme non concluant, pas comme
une alerte. Si un seuil est franchi : Basma ouvre une issue avec les chiffres et
leurs IC ; décision d'équipe sous une semaine. Une éventuelle remédiation se
développe uniquement sur les données de développement et s'évalue sur les
nouvelles données étiquetées, jamais sur `fraudTest.csv`.

**Portée.** L'acceptation de D52 débloque le travail sur #32. Conserver le
candidat sans réglage ne vaut **ni approbation de l'alias `champion` existant,
ni clôture de #32**. La promotion est traitée séparément : l'alias a été déplacé
le 27 novembre sans accord écrit, et D52 ne régularise pas cet état ; la
promotion passe par les quality gates du pipeline (#32) et D20 reste la
référence pour la version servie. Le 21 décembre 2026, l'alias `champion` a été
régularisé sur `fraud-detector/1` par décision séparée de P1 (option a, D68),
via le contrôle de provenance intact et les gates D48, sans changement de
ConfigMap ni rollout.

Limite technique : le service n'expose pas de dimension genre ou tranche d'âge
dans Prometheus (`ml_predictions_total{model_version,prediction_set}`). La
surveillance par groupe est donc hors ligne, à partir des prédictions
sauvegardées ; ajouter ces labels serait un changement de code et de
cardinalité, à décider séparément.

## D53 — Dérogation unique pour une nouvelle tentative

Décision du **28 novembre 2026**, proposition soumise à revue. Non implémentée :
aucun code, aucun test, aucune lecture du test final.

**Objet.** Une interruption sans entrée terminale bloque la source pour toute
nouvelle réservation, y compris avec un nouveau `decision_id`. La dérogation est
un document signé qui **clôture** une tentative bloquée et autorise **une**
réservation supplémentaire pour cette source. Elle ne contourne pas la garde,
elle la débloque explicitement.

**Mécanisme et autorisation sont distincts.** D53 décrit un mécanisme futur, pas
une autorisation. Il ne s'active que sur un document signé distinct, ciblant un
`launch_id` précis et un état constaté ; sans ce document, la garde refuse toute
réservation. Et il ne peut concerner qu'une mesure **non terminée** : D48 est
`completed`, donc D53 ne peut ni rouvrir D48 ni provoquer une nouvelle lecture
du test final. **Cette PR n'autorise aucune nouvelle lecture du test final,
aucune relance de D48 et aucune promotion.**

**Interdits.** Elle ne peut servir ni à sélectionner ni à régler un modèle, ni à
changer de seuil, ni à promouvoir, ni à provoquer une nouvelle lecture du test
final. Elle ne remplace pas `--resume` (D51), qui reste le seul chemin sans
nouvelle décision et uniquement après `predictions_saved`.

**Garde renforcée.** Toute nouvelle réservation est refusée s'il existe déjà une
tentative D48 pour cette source, quel que soit son statut (`reserved` pendant,
`failed`, `predictions_saved`, `completed`), sauf dérogation valide. Une entrée
`completed` refuse toujours, dérogation comprise. Les ancres historiques du
10 novembre ne comptent pas comme tentative : elles n'ont pas de `decision_id`.

**Document.** `decision_id: D53`, `launch_id` visé, état constaté
(`unknown_source_state`), `model_sha256`, `source_sha256`, `protocol_sha256`
(protocole D48 approuvé), `journal_sha256` des octets relus, `approved: true`.
Toute empreinte différente des constantes approuvées ou du journal courant est
refusée : la dérogation est liée à un état précis.

**Deux situations couvertes.** (a) *réservation pendante sans `failed`* : la
dérogation autorise l'ajout d'une entrée terminale `failed` pour ce
`launch_id` — `decision_id: D48`, catégorie fermée `unknown`,
`derogation_decision_id: D53`, `derogation_sha256` — puis la nouvelle
réservation ; (b) *tentative déjà `failed`* : aucune entrée `failed`
supplémentaire, seulement la réservation avec `supersedes: <launch_id>`. Dans
les deux cas la réservation porte `decision_id: D48`,
`derogation_decision_id: D53`, `supersedes` et `derogation_sha256`. La mesure
initiale et la décision qui la rouvre restent distinctes sur la même ligne.

**Usage unique et verrou.** Lecture du journal, contrôle de la cible, contrôle
que `derogation_sha256` n'apparaît nulle part, clôture éventuelle et écriture de
la réservation se font sous le **même `journal_lock`**. Le compteur est dans le
journal : une copie du document ne permet aucun rejeu, un second processus
trouve le hash déjà enregistré et refuse.

**Interruption entre les deux écritures.** Si `failed` est écrit et la
réservation de remplacement ne l'est pas, l'état reste bloquant : une relance
normale est refusée (une tentative D48 existe), la même dérogation est refusée
(hash déjà consommé), et seule une **nouvelle** dérogation ciblant la tentative
désormais `failed` permet de continuer. C'est une revue manuelle explicite, pas
une reprise automatique.

**Tests prévus.** Refus si modèle, source, protocole ou journal diffèrent ;
refus si le `launch_id` est inconnu, `completed` ou déjà `predictions_saved` ;
chemin « pendante » avec ajout de `failed` puis réservation ; chemin « déjà
failed » sans nouvelle entrée `failed` ; rejeu refusé ; concurrence : une seule
réservation ; interruption entre les deux écritures : relance et ancienne
dérogation refusées, nouvelle dérogation acceptée ; `completed` refuse même avec
dérogation. Responsable : P3 (Omar).

## D58 — Montée MLflow 3.18.0 pour CVE-2026-53995

_Numérotée D58 : D54 à D57 ont été prises par #140 (transaction-service)._

**Constat.** Le job `Security scans` exécute `trivy fs` sur le dépôt : il lit
`ml/requirements.txt`, `ml/requirements.lock.txt` et
`ml-service/requirements.txt`, jamais les images construites. Tant que ces
fichiers déclarent 3.17.x, le job reste rouge, quelle que soit la correction
apportée au code. L'avis GHSA-wqmh-qccw-pqwf ne connaît qu'une version corrigée,
**3.18.0** ; 3.17.2 y figure comme vulnérable.

**Décision.** Monter les trois distributions MLflow côté `ml/`, la distribution
`mlflow-skinny` côté `ml-service/`, les `PIP_REQUIREMENTS` de l'artefact modèle
(`ml/src/model/registry.py`) et l'image serveur sur `v3.18.0-full`, dans une PR
unique. Aucune exception de scan, aucun `.trivyignore`, aucun changement de
seuil : la montée doit rendre le job vert par la seule version déclarée.

**Répétition avant production (5 décembre).** `pg_dump -n mlflow` du cluster
(27 Ko compressé, 65 tables, tête Alembic `dc11669786a5`), restauration dans une
instance `postgres:17-alpine` jetable, puis démarrage du serveur 3.18.0 sur la
copie : migration vers `f4a9b2c7d1e6`, `/health` OK, et comptes identiques avant
et après (6 expériences, 32 runs, 313 métriques, 77 paramètres, 433 tags,
2 modèles enregistrés, 6 versions, 79 tags de version). Le registre reste
intact (`fraud-detector` v1 `@champion`, v3 `@challenger`), `@challenger` se
charge sous 3.18.0 et reproduit les ensembles de prédiction de la fixture
100 cas. Suites complètes avec 3.18.0 : 564 tests `ml/`, 36 tests `ml-service`,
même collecte qu'en 3.17.2. La répétition a été refaite avec l'image officielle
`ghcr.io/mlflow/mlflow:v3.18.0-full` (digest `sha256:a8459ca0…`) sur une seconde
copie : migration, registre et 100/100 prédictions identiques.

**Retour arrière.** MLflow ne rétrograde pas son schéma : le retour arrière est
la restauration du dump et le retour à l'image 3.17.2, pas un `downgrade`
Alembic. Les artefacts D48 restent archivés hors cluster et le registre est
reconstructible depuis `candidate_model.joblib` (SHA-256 `aa1565ca…`).

**Alternatives écartées.** Le backport interne `3.17.2+fintech.security.1`
(correct, testé : validateurs identiques à 3.18.0, 41 tests upstream verts) ne
peut pas fermer le job, puisque le scan compare la version déclarée ; il
imposerait une exemption, un index privé et une image serveur reconstruite.
Rester en 3.17.2 supposerait une dérogation écrite avec propriétaire et date, et
un rapport qui assume un gate de sécurité rouge à la soutenance.

**Portée réelle de la faille.** Le serveur tourne en backend PostgreSQL
(`--backend-store-uri`), pas `FileStore` : le chemin d'attaque de l'avis n'est
pas actif dans notre déploiement, ce qui borne le risque de la montée au seul
schéma. Responsable : P1 (Omar) pour les pins et la validation ML, DevOps pour
l'image et le redéploiement.

## D24 implementation clarification — protected rollback PR (12 December 2026)

Main requires a reviewed CODEOWNER pull request and has no bypass actors. P4
therefore automatically prepares a deterministic draft revert PR; it never
pushes to main or merges it. Recovery occurs only after required checks,
environment approval and maintainer-reviewed merge, followed by authorized
Argo reconciliation. This is **automatic preparation, not unattended recovery**;
human approval latency is part of the recovery timeline. The old direct-push
sandbox demonstrations do not establish production recovery under this policy.

Omar explicitly agreed to the reviewed-PR and protected-environment orientation
in [PR152 comment 7596507842](https://github.com/reda253/fintech-mlops-lsi/pull/152#issuecomment-7596507842).
This implementation clarification remains subject to the team/CODEOWNER review
of PR152; it does not authorize environment settings, production activation,
shared deployment or an exception to D20/D52. Rollback stays disabled until an
administrator approves and configures all fail-closed activation prerequisites.

## Exécution de D58 — migration MLflow 3.18.0 (20 décembre 2026)

Fenêtre exécutée sur le cluster kind `fintech` le 20 décembre 2026 après
sauvegarde fraîche (`pg_dump -n mlflow`, archive du PVC `mlflow-artifacts`,
manifeste 3.17.2 de retour arrière, `SHA256SUMS` dans
`~/mlflow-migration-20261220/`). L'image `ghcr.io/mlflow/mlflow:v3.18.0-full`
et le `startupProbe` ont été appliqués en un seul rollout `Recreate`
(`kubectl apply -k deploy/k8s/ml`, 20:17:31Z → Ready 20:18:44Z, **73 s**).
Alembic `dc11669786a5` → `f4a9b2c7d1e6` ; comptes SQL inchangés (6 expériences,
32 runs, 313 métriques, 77 paramètres, 433 tags, 2 modèles, 6 versions, 79 tags
de version), registre identique (alias `champion=1`, `challenger=3`), 170
fichiers d'artefacts, `/health` 200 et endpoints `ml-service` inchangés
(`fraud-detector` version 1, `/performance` `ready`, `/viz/pca` 200,
`ml_model_info{version="1"} 1.0`). Le schéma n'a pas de downgrade : le retour
arrière est la restauration du dump et le retour à l'image 3.17.2. Preuves :
`~/mlflow-migration-20261220/` (`migrate-run.log`, `startup.log`,
`sql-after.txt`, `registry-after.json`). Responsable : P3 (Omar), avec P4 pour
la fenêtre et le redéploiement.

## D68 — Régularisation de l'alias champion sur fraud-detector/1

Décision de P1 (Reda) publiée dans #32 le 21 décembre 2026 à 18:16 UTC (option
a) : conserver `fraud-detector/1` comme version mesurée et servie, et
régulariser l'alias `champion` déplacé manuellement le 27 novembre 2026. Les
trois versions portent la même empreinte candidat (`aa1565ca…`) ; promouvoir
v2 ou v3 n'apporterait rien et imposerait un changement de ConfigMap et un
rollout (D20). L'option (b), relâcher le contrôle de provenance, est refusée.

**Séquence exécutée** sur le cluster kind `fintech` (MLflow 3.18.0), le
21 décembre 2026 à 18:27:41 UTC :

1. État avant : alias `champion -> 1`, `challenger -> 3` ; v1
   `status=CHAMPION`, `evaluation_run_id=cbb1cf0f1ca341b6baa59e73d80df489`,
   run `f20ac523af6745c1bc1a3bfbbc81d07c` ; v2 et v3 `PROVISIONAL`.
2. Retrait de l'alias `champion` de v1
   (`MlflowClient.delete_registered_model_alias`).
3. `python -m ml.scripts.register_champion --promote-version 1 --model-name
   fraud-detector --gates /home/omar/d48/quality-gates.json
   --evaluation-run-id cbb1cf0f1ca341b6baa59e73d80df489` : le contrôle de
   provenance (`model_uri=models:/fraud-detector/1` du run parent D48) passe ;
   l'alias est reposé, `status=CHAMPION` et `evaluation_run_id` conservé.
4. État après : identique à l'état avant (`champion -> 1`, `challenger -> 3`),
   `promoted_at=2026-12-21T18:27:41.188791+00:00`. Aucun changement de code, de
   ConfigMap ou de pod : aucun rollout n'a été effectué.

**Preuves (§6 du runbook).** Rapport de portes
`/home/omar/d48/quality-gates.json`, SHA-256
`e500a674608ecb70f5791e34cc83b907a38ce35aba1c2704fd9d179a55f6d51d` ; six portes
`gate_non_regression`, `gate_coverage`, `gate_coverage_legit`,
`gate_coverage_fraud`, `gate_review_rate`, `gate_latency` toutes `true` ; runs
parent D48 `7438630f60fc4ba78460aecdf0410a8d`, `6_quality_gates`
`584ff8d2fe014a24910808e066051797`, enregistrement v1
`f20ac523af6745c1bc1a3bfbbc81d07c`, `evaluation_run_id`
`cbb1cf0f1ca341b6baa59e73d80df489` (enfant `5_evaluate`
`7c4ef7e5ee714628867d62cbd8807b37`, inchangé). Après l'opération,
`/api/v1/ml/model` répond toujours `version=1`, `mode=real`, `alpha=0.02`
(`algorithm=xgboost-calibrated`) et `/api/v1/ml/performance` reste
`status=ready` pour le run `7c4ef7e5ee714628867d62cbd8807b37`.

**Portée.** Cette décision régularise l'alias sur v1 ; elle ne clôt pas #32,
ne vaut pas approbation du handoff MLOps ni promotion du challenger, et ne
remplace pas une promotion/rollback de bout en bout par Git (D20, `git revert`
+ rollout), jamais exercée sur `fraud-detector` (seule la répétition à blanc du
21 novembre 2026 existe). Le rapport D48 reste `registry_smoke=UNVERIFIED` et
`promotion_ready=false` (artefact historique non réécrit). Responsable : P3
(Omar) pour l'exécution, P1 (Reda) pour la décision.


## Clarification §6.8 — deployment progress deadline (Reda approval, 26 December 2026)

**Approved:** retain `progressDeadlineSeconds: 240` for the existing business Deployments instead of the original specification's 120 seconds. Reda approved this value: Java cold startup may take up to 150 seconds, followed by 10 seconds of stability, so 120 seconds can declare a healthy cold start failed before the expected startup/stability window completes. The 240-second deadline leaves 80 seconds beyond that 160-second window.

This records the team's approved operating requirement; it is not a new benchmark measurement in this PR. Existing manifests already specify 240 seconds, so no Deployment, readiness probe, HPA, security check or business behavior is changed. PostSync and failure detection must use the deployed revision and observed conditions; the 240-second threshold does not itself prove availability or a successful rollback. This amendment supersedes only the 120-second progress-deadline value in §6.8, not the separate shutdown/toleration or experimental requirements.


## D69 — Livraison locale kind des cinq images GitOps (accord Reda, 27 décembre 2026)

Reda approuve le remplacement de la publication GHCR d'Argo CD, Redis, Dex,
Sealed Secrets et PostSync par le chargement d'archives privées dans kind. Cette
décision concerne uniquement ces cinq images : les digests GHCR, politiques de
pull et secrets des images applicatives restent inchangés.

Réutiliser les recettes/verrous et preuves validés ; reconstruire Argo une seule
fois si son export final est absent, uniquement lorsque le budget mémoire le
permet et sans interrompre l'environnement Compose nécessaire à Hakima. Garder
l'archive finale privée. Exiger les scans bloquants HIGH/CRITICAL et secrets, des
tags locaux dérivés du SHA256 de configuration, `imagePullPolicy: Never`, puis
vérifier ce digest de configuration sur chacun des trois nœuds requis après
`kind load image-archive`. Un index/manifest digest ou la seule présence d'un tag
ne remplace pas cette preuve. Aucune substitution par une ancienne image lab.

`redistribution.json` et tous les blocages de publication restent intacts : ce
choix ne vaut ni autorisation de redistribution publique ni clearance de licence.
L'adoption partagée reste conditionnée à une sauvegarde récente vérifiée, un
plan de restauration, la révision Git complète candidate et son Argo diff exact,
les reçus de tous les nœuds et l'autorisation explicite d'équipe. Aucun chargement,
déploiement ou sync partagé n'est autorisé par cette décision seule. Voir
[la procédure locale](local-kind-controller-delivery.md).


### Exception D69 approuvée par Reda — reconstruction Argo isolée

Reda autorise une reconstruction Argo unique sur un runner GitHub-hosted
ubuntu-24.04 après vérification des ressources, des verrous et des entrées.
Scanner les octets de l'archive exportée avec les seuils HIGH/CRITICAL et tous
les niveaux de secrets. Relever son SHA256 et son digest de configuration.
Avant tout upload, chiffrer l'archive sur le runner avec la clé publique age
vérifiée du propriétaire. La clé privée reste exclusivement sur son PC, hors
du dépôt et avec des permissions restrictives. Vérifier localement un aller-retour
de chiffrement sur un fichier de test avant le build. Seul le fichier chiffré
peut être transféré, avec rétention d'un jour. L'archive en clair reste dans le
répertoire temporaire du runner et doit être exclue de tout artefact.
Les blocages de redistribution et de publication restent applicables.
Cette exception autorise le transfert privé chiffré et sa validation locale.
L'adoption, le chargement partagé, la publication et la fusion conservent leurs
autorisations distinctes.
