# Runbook — Panne de Pod, Service Indisponible, Modèle Non Chargé ou Nœud NotReady

**Alertes associées :**
- `KubernetesPodCrashOrNotReady` (`warning`, 1 min)
- `ServiceUnavailable` (`critical`, 1 min)
- `MlModelNotLoaded` (`critical`, 1 min)
- `ArgoCdApplicationDegraded` (`critical`, 1 min)
- `KubernetesNodeNotReady` (`critical`, 1 min)
- `JavaOutOfMemoryErrorInLogs` / `MlModelLoadFailureInLogs` (Loki `critical`)

**Tableaux de bord Grafana à ouvrir :**
- **1. Santé du système** (`fintech-01-system-health`)
- **5. Haute disponibilité & résilience** (`fintech-05-high-availability`)

---

## 1. Signification

Un pod redémarre en boucle (`CrashLoopBackOff` / `OOMKilled`), un déploiement n'a plus aucun replica prêt (`replicas_available == 0`), ou la sonde externe Blackbox échoue.

---

## 2. Diagnostic rapide

```bash
# 1. Identifier les pods en erreur ou en redémarrage
kubectl get pods -A | grep -v Running

# 2. Inspecter la raison du dernier arrêt (OOMKilled, Error, sonde readiness)
kubectl describe pod <nom-du-pod> -n <namespace>

# 3. Lire les logs du conteneur précédent
kubectl logs <nom-du-pod> -n <namespace> --previous
```

Dans Grafana Explore (datasource **Loki**) :

```logql
{namespace=~"fintech|ml"} |= "OutOfMemoryError"
```

---

## 3. Premières actions correctives

1. **Si `MlModelNotLoaded` :** vérifier que MLflow ou le cache de modèle est accessible et consulter `docs/model-promotion-runbook.md`. En attendant le rétablissement, `risk-service` applique la politique **fail-safe** (orientation vers `EN_REVUE`, aucune approbation automatique).
2. **Si `OOMKilled` (`JavaOutOfMemoryErrorInLogs`) :** augmenter la limite mémoire du Deployment concerné ou effectuer un `kubectl rollout undo deployment/<service> -n fintech`.
3. **Si `ArgoCdApplicationDegraded` :** vérifier l'état de synchronisation GitOps et lancer un rollback vers le dernier commit stable.
