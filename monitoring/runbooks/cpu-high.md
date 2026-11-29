# Runbook — Saturation CPU (> 80 %) et Plafond HPA

**Alertes associées :** `HighContainerCpuUsage` (`warning`, 2 min), `HpaMaxedOut` (`warning`, 5 min)  
**Tableaux de bord Grafana à ouvrir :**
- **4. Charge et scalabilité (HPA)** (`fintech-04-load-scalability`)
- **3. Cluster Kubernetes** (`fintech-03-kubernetes-cluster`)

---

## 1. Signification

- L'autoscaler horizontal (`HPA`) est configuré pour ajouter des pods dès que l'utilisation CPU dépasse **70 %**.
- L'alerte `HighContainerCpuUsage` (> **80 %** pendant 2 minutes) ne se déclenche donc que si **l'autoscaling ne suffit plus** : soit le nombre maximal de replicas (`maxReplicas`) est atteint (`HpaMaxedOut`), soit de nouveaux pods mettent trop de temps à démarrer ou les nœuds Kubernetes manquent de capacité CPU.

---

## 2. Diagnostic rapide

```bash
# 1. Vérifier l'état des HPA et le nombre de replicas actuels vs max
kubectl get hpa -A

# 2. Observer la consommation CPU/RAM par pod et par nœud
kubectl top pods -n fintech
kubectl top pods -n ml
kubectl top nodes

# 3. Vérifier si des pods sont bloqués en état Pending (manque de CPU sur le nœud)
kubectl get pods -A --field-selector=status.phase=Pending
```

---

## 3. Premières actions correctives

1. **Si des pods sont en `Pending` :** vérifier `kubectl describe pod <pod>` pour identifier un éventuel `Insufficient cpu` sur le cluster `kind`.
2. **Si un test de surcharge (`k6`) est en cours :** annoter le graphique Grafana et vérifier que la latence p95 reste sous 2 secondes ou documenter le point de saturation.
3. **Si la charge est légitime et durable :** augmenter temporairement `maxReplicas` dans le manifeste HPA ou optimiser les requêtes lentes identifiées sur le dashboard **2. Performance des microservices**.
