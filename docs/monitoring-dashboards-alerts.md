# Tableaux de bord Grafana (x9), Règles Prometheus, Alertes Discord et Runbooks

**Projet :** FinTech MLOps LSI  
**Issue GitHub :** #51 — 9 Grafana dashboards + Discord alerts + runbooks  
**Responsable :** P5 — Frontend & Observability  
**Spécifications :** §8.3, §8.4, §8.5, §10.5 (`docs/specs/P5_Frontend_Observabilite_1.md`, Livrable #15 → P4)

---

## 1. Objectif

Fournir l'ensemble complet des livrables d'observabilité opérationnelle de la plateforme FinTech MLOps :

1. **Règles d'enregistrement Prometheus (§8.3)** précalculant le débit, le ratio d'erreurs `5xx`, la latence `p95`, le taux de revue humaine ML, la latence d'inférence ML, la couverture conforme et la précision/rappel en production.
2. **Les 9 tableaux de bord Grafana « as code » (§8.4)** versionnés en JSON dans `monitoring/dashboards/` (et `monitoring/grafana/dashboards/`), avec annotations automatiques des déploiements Argo CD et des expériences `k6` / chaos.
3. **Les 16 règles d'alerte Prometheus (§8.5)** couvrant les 6 exigences du sujet et les 10 alertes plateforme, routées par **Alertmanager** vers **Discord** (`#alertes-critiques` et `#alertes-warning` via SealedSecret **D22/D26**) avec regroupement, inhibition et **fiches d'intervention (runbooks)** dans `monitoring/runbooks/`.

---

## 2. Règles d'enregistrement Prometheus (§8.3)

Fichier : `monitoring/k8s/prometheus-rules.yaml` (`group: fintech.recording.rules`)

| Règle d'enregistrement | Expression / Rôle |
|---|---|
| `app:http_requests:rate1m` | Débit de requêtes HTTP par microservice (`req/s` sur 1 min) |
| `app:http_errors:ratio1m` | Proportion de réponses HTTP `5xx` par microservice |
| `app:http_latency:p95_1m` | 95e percentile de latence HTTP par microservice |
| `ml:review_rate:10m` | Part des prédictions à incertitude `ELEVEE` (`{0,1}` ou `[]`) sur 10 min |
| `ml:inference_latency:p95_1m` | 95e percentile du temps d'inférence `ml-service` |
| `risk:conformal_coverage:30m` | Couverture conforme réelle mesurée sur 30 min par classe (`truth`) : `risk_conformal_covered_total` / `risk_conformal_evaluated_total`. Sans étiquette reçue, pas de valeur |
| `risk:precision:30m` | Précision réelle sur 30 min : fraudes parmi les transactions `BLOQUER` (`risk_feedback_total`) |
| `risk:recall:30m` | Rappel réel sur 30 min : fraudes `BLOQUER` parmi toutes les fraudes ; une fraude en `REVUE` ne compte pas comme détectée |

---

## 3. Les 9 Tableaux de bord Grafana (§8.4)

Chaque tableau de bord répond à une question opérationnelle précise et inclut le filtre d'annotations `deployment`, `argocd`, `k6`, `experiment`, `chaos` :

| # | Fichier (`monitoring/dashboards/`) | UID Grafana | Question opérationnelle | Panneaux principaux |
|---|---|---|---|---|
| **1** | `01-system-health.json` | `fintech-01-system-health` | *La plateforme fonctionne-t-elle ?* | Feu tricolore `up`, sondes Blackbox HTTP, alertes actives, version modèle ML, débit et erreurs globales, pods prêts |
| **2** | `02-microservices-performance.json` | `fintech-02-microservices-red` | *Quel service est lent ou en erreur ?* | Méthode RED (Rate, Errors, Duration p95/p99), mémoire JVM Heap, pool HikariCP, circuit breakers Resilience4j, logs d'erreur Loki |
| **3** | `03-kubernetes-cluster.json` | `fintech-03-kubernetes-cluster` | *Les ressources suffisent-elles ?* | CPU et RAM par nœud et par namespace, pods par phase, redémarrages conteneurs, ratio CPU utilisé / limite (> 80 %) |
| **4** | `04-load-and-scalability.json` | `fintech-04-load-scalability` | *La plateforme suit-elle la charge ?* | Débit entrant Gateway, latence p95 vs SLA 2 s, replicas HPA actuels vs souhaités, CPU vs cible HPA 70 %, répartition trafic par pod |
| **5** | `05-high-availability.json` | `fintech-05-high-availability` | *Que se passe-t-il pendant une panne ?* | Pods prêts par service, sondes Blackbox, redémarrages, file `outbox_pending`, profondeur queues RabbitMQ, récupération et logs Loki |
| **6** | `06-ml-inference.json` | `fintech-06-ml-inference` | *Le modèle répond-il assez vite ?* | Latence d'inférence p95 (seuil 50 ms) et p50, débit par `prediction_set`, erreurs 422 Pydantic, `ml_model_info`, circuit breaker risk → ml |
| **7** | `07-model-performance.json` | `fintech-07-model-performance` | *Le modèle est-il toujours bon ?* | Précision (`risk:precision:30m`), rappel (`risk:recall:30m`), taux de faux positifs, matrice de confusion glissante, distribution `ml_fraud_probability` |
| **8** | `08-prediction-uncertainty.json` | `fintech-08-prediction-uncertainty` | *Les incertitudes sont-elles sous contrôle ?* | Taux de revue `ml:review_rate:10m` vs taux d'automatisation, couverture conforme `risk:conformal_coverage:30m` vs `1 − α = 95 %`, distribution `ml_uncertainty`, file Smart Review, accord analystes |
| **9** | `09-errors-and-alerts.json` | `fintech-09-errors-alerts` | *Qu'est-ce qui ne va pas, et depuis quand ?* | Alertes actives par gravité, messages DLQ RabbitMQ, état Argo CD, top erreurs HTTP par route, historique d'alertes, logs d'erreur Loki |

---

## 4. Règles d'alerte, Alertmanager Discord et Runbooks (§8.5)

### 4.1 Les 6 alertes exigées par le sujet (`fintech.subject.alerts`)

| Alerte | Condition PromQL | Durée | Gravité | Runbook associé |
|---|---|---|---|---|
| `HighContainerCpuUsage` | CPU conteneur / limite CPU `> 0.80` (alors que l'HPA cible 70 %) | `2m` | `warning` | `monitoring/runbooks/cpu-high.md` |
| `HighGatewayResponseLatency` | `app:http_latency:p95_1m{application="api-gateway"} > 2` | `2m` | `warning` | `monitoring/runbooks/high-latency-and-errors.md` |
| `HighGatewayErrorRate` | `app:http_errors:ratio1m{application="api-gateway"} > 0.05` | `2m` | `critical` | `monitoring/runbooks/high-latency-and-errors.md` |
| `HighMlUncertaintyReviewRate` | `ml:review_rate:10m > 0.05` (attendu $\le 2\,\%$) | `10m` | `warning` | `monitoring/runbooks/ml-uncertainty-and-coverage.md` |
| `KubernetesPodCrashOrNotReady` | Redémarrage conteneur sur 5m ou pod non prêt | `1m` | `warning` | `monitoring/runbooks/pod-crash-and-service-down.md` |
| `ServiceUnavailable` | `kube_deployment_status_replicas_available == 0` ou sonde Blackbox en échec | `1m` | `critical` | `monitoring/runbooks/pod-crash-and-service-down.md` |

### 4.2 Les 10 alertes supplémentaires de la plateforme (`fintech.platform.alerts`)

- `HpaMaxedOut` (`warning`, 5m)
- `CircuitBreakerOpen` (`warning`, 1m)
- `OutboxBacklogHigh` (`warning`, 2m)
- `RabbitMqDlqMessagesPresent` (`warning`, 1m)
- `ConformalCoverageDrop` (`critical`, 5m : couverture $< (1 - \alpha) - 0,05 = 90\,\%$)
- `MlModelNotLoaded` (`critical`, 1m)
- `HighMlInferenceLatency` (`warning`, 5m : p95 $> 50\text{ ms}$)
- `ArgoCdApplicationDegraded` (`critical`, 1m)
- `KubernetesNodeNotReady` (`critical`, 1m)
- `PersistentVolumeUsageHigh` (`warning`, 5m : PVC $> 80\,\%$)

### 4.3 Réduction du bruit et routage Discord (`monitoring/k8s/alertmanager-discord.yaml`)

- **Regroupement (`groupBy`) :** par `application` et `severity`.
- **Inhibition (`inhibitRules`) :** lorsque `ServiceUnavailable` est active pour un service, les alertes `HighGatewayResponseLatency` et `HighGatewayErrorRate` sont masquées.
- **Répétition (`repeatInterval`) :** toutes les **30 minutes** pour `critical` (`#alertes-critiques`), toutes les **4 heures** pour `warning` (`#alertes-warning`), avec notification de résolution (`sendResolved: true`).
- **Sécurité (Décisions D22 & D26) :** les URLs des webhooks Discord sont lues depuis le secret Kubernetes `alertmanager-discord-webhooks` (chiffré par SealedSecret).

---

## 5. Vérification et tests automatisés

```bash
# 1. Exécuter les tests unitaires (Issue #49 + Issue #51)
python -B -m unittest discover -s monitoring/k8s -p "test_*.py" -v

# 2. Valider l'assemblage Kustomize de la pile monitoring/k8s
kubectl kustomize monitoring/k8s
```
