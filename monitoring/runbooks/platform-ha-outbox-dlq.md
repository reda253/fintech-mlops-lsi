# Runbook — Circuit Breaker Ouvert, Retard Outbox, DLQ RabbitMQ et Disque PVC

**Alertes associées :**
- `CircuitBreakerOpen` (`warning`, 1 min)
- `OutboxBacklogHigh` (`warning`, `outbox_pending > 100` pendant 2 min)
- `RabbitMqDlqMessagesPresent` (`warning`, `>= 1` message en DLQ)
- `PersistentVolumeUsageHigh` (`warning`, PVC `> 80 %`)

**Tableaux de bord Grafana à ouvrir :**
- **5. Haute disponibilité & résilience** (`fintech-05-high-availability`)
- **9. Erreurs et alertes** (`fintech-09-errors-alerts`)

---

## 1. Signification

- **`CircuitBreakerOpen` :** Un appel inter-services (`risk-service -> ml-service` ou `transaction-service -> risk-service`) échoue de manière répétée ; Resilience4j a ouvert le coupe-circuit pour éviter la cascade de pannes.
- **`OutboxBacklogHigh` (`outbox_pending > 100`) :** Les événements métier s'accumulent dans la table PostgreSQL `outbox_events` car le broker RabbitMQ est ralenti ou indisponible.
- **`RabbitMqDlqMessagesPresent` :** Un événement asynchrone a échoué après toutes les tentatives de réessai et a été placé en Dead-Letter Queue (`DLQ`).
- **`PersistentVolumeUsageHigh` (> 80 %) :** Un volume persistant (`postgres`, `rabbitmq`, `prometheus` ou `loki`) approche de la saturation disque.

---

## 2. Diagnostic rapide

```bash
# 1. Vérifier l'état de RabbitMQ et PostgreSQL dans le namespace data
kubectl get pods,pvc -n data
kubectl get pvc -n monitoring

# 2. Consulter les logs du service ayant un retard outbox ou un message DLQ
kubectl logs -l app=transaction-service -n fintech --tail=100
kubectl logs -l app=notification-service -n fintech --tail=100
```

---

## 3. Premières actions correctives

1. **Si `OutboxBacklogHigh` :** vérifier la santé du StatefulSet `rabbitmq` (`kubectl get pods -n data`). Dès que RabbitMQ redevient disponible, le relai Outbox vide automatiquement la file sans perte d'événement.
2. **Si `RabbitMqDlqMessagesPresent` :** inspecter le payload JSON et le `correlationId` du message en DLQ dans Loki (`{namespace="fintech", level="ERROR"} | json`), corriger l'anomalie et rejouer le message.
3. **Si `PersistentVolumeUsageHigh` :** vérifier la rétention Prometheus (`7d` / `4500MB`) et Loki (`72h`), ou étendre la taille de la PVC concernée.
