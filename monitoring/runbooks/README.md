# Runbooks d'intervention — FinTech MLOps (§8.5)

Ce répertoire contient les fiches d'intervention (runbooks) associées aux alertes Prometheus et Loki de la plateforme FinTech MLOps. Chaque notification envoyée sur Discord (`#alertes-critiques` et `#alertes-warning`) inclut un lien direct vers la fiche correspondante et vers le tableau de bord Grafana à ouvrir.

## Index des fiches d'intervention

| Fiche Runbook | Alertes couvertes | Gravité | Tableau de bord Grafana principal |
|---|---|---|---|
| [`cpu-high.md`](./cpu-high.md) | `HighContainerCpuUsage` (> 80 %), `HpaMaxedOut` | `warning` | **4. Charge et scalabilité (HPA)** (`fintech-04-load-scalability`) |
| [`high-latency-and-errors.md`](./high-latency-and-errors.md) | `HighGatewayResponseLatency` (> 2 s), `HighGatewayErrorRate` (> 5 %), `HighMlInferenceLatency` (> 50 ms) | `warning` / `critical` | **2. Performance des microservices** (`fintech-02-microservices-red`) & **6. Inférence ML** (`fintech-06-ml-inference`) |
| [`ml-uncertainty-and-coverage.md`](./ml-uncertainty-and-coverage.md) | `HighMlUncertaintyReviewRate` (> 5 %), `ConformalCoverageDrop` (< 90 %) | `warning` / `critical` | **8. Incertitude des prédictions** (`fintech-08-prediction-uncertainty`) |
| [`pod-crash-and-service-down.md`](./pod-crash-and-service-down.md) | `KubernetesPodCrashOrNotReady`, `ServiceUnavailable`, `MlModelNotLoaded`, `ArgoCdApplicationDegraded`, `KubernetesNodeNotReady`, `JavaOutOfMemoryErrorInLogs` | `warning` / `critical` | **1. Santé du système** (`fintech-01-system-health`) & **5. Haute disponibilité** (`fintech-05-high-availability`) |
| [`platform-ha-outbox-dlq.md`](./platform-ha-outbox-dlq.md) | `CircuitBreakerOpen`, `OutboxBacklogHigh` (> 100), `RabbitMqDlqMessagesPresent`, `PersistentVolumeUsageHigh` (> 80 %) | `warning` | **5. Haute disponibilité** (`fintech-05-high-availability`) & **9. Erreurs et alertes** (`fintech-09-errors-alerts`) |
