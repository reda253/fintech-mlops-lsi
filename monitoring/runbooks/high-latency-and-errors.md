# Runbook — Latence élevée (> 2 s / > 50 ms) et Taux d'erreurs HTTP (> 5 %)

**Alertes associées :**
- `HighGatewayResponseLatency` (`warning`, `p95 > 2s` pendant 2 min)
- `HighGatewayErrorRate` (`critical`, `5xx > 5%` pendant 2 min)
- `HighMlInferenceLatency` (`warning`, `p95 > 50ms` pendant 5 min)

**Tableaux de bord Grafana à ouvrir :**
- **2. Performance des microservices** (`fintech-02-microservices-red`)
- **6. Inférence ML** (`fintech-06-ml-inference`)
- **9. Erreurs et alertes** (`fintech-09-errors-alerts`)

---

## 1. Signification

- **`HighGatewayResponseLatency` (> 2 s) :** Le 95e percentile du temps de réponse sur `api-gateway` dépasse l'objectif SLA du sujet (2 secondes).
- **`HighGatewayErrorRate` (> 5 %) :** Plus de 5 % des requêtes renvoient un code `5xx`. *(Note : si un service aval est totalement tombé, l'alerte `ServiceUnavailable` inhibe automatiquement cette alerte).*
- **`HighMlInferenceLatency` (> 50 ms) :** L'inférence XGBoost dans `ml-service` ralentit et risque de déclencher le timeout / circuit breaker de `risk-service`.

---

## 2. Diagnostic rapide (PromQL & LogQL)

### Identifier quel microservice aval ralentit ou échoue (PromQL)

```promql
topk(5, app:http_latency:p95_1m)
topk(5, app:http_errors:ratio1m)
```

### Consulter les logs d'erreur corrélés dans Grafana Explore (Loki)

```logql
{namespace=~"fintech|ml", level="ERROR"} | json
```

Pour isoler une transaction en échec via son `correlationId` :

```logql
{namespace=~"fintech|ml"} | json | correlationId="<id-de-la-transaction>"
```

---

## 3. Premières actions correctives

1. **Vérifier le pool de connexions PostgreSQL (`HikariCP`) :** si `hikaricp_connections_active` atteint le maximum sur `transaction-service` ou `customer-service`, inspecter l'état de PostgreSQL dans le namespace `data`.
2. **Vérifier le `ml-service` :** si `ml:inference_latency:p95_1m > 50ms`, contrôler les replicas HPA de `ml-service` (`kubectl get hpa -n ml`).
3. **Vérifier l'état du circuit breaker :** si `risk-service -> ml-service` est ouvert, les transactions basculent en mode fail-safe (`EN_REVUE`) sans perte de données.
