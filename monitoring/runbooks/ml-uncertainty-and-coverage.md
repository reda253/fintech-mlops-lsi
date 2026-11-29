# Runbook — Incertitude ML élevée (> 5 %) et Baisse de Couverture Conforme

**Alertes associées :**
- `HighMlUncertaintyReviewRate` (`warning`, `ml:review_rate:10m > 0.05` pendant 10 min)
- `ConformalCoverageDrop` (`critical`, `risk:conformal_coverage:30m < 0.90` pendant 5 min)

**Tableaux de bord Grafana à ouvrir :**
- **8. Incertitude des prédictions (Conformal)** (`fintech-08-prediction-uncertainty`)
- **7. Performance du modèle en production** (`fintech-07-model-performance`)

---

## 1. Signification (§8.5)

- **Fonctionnement normal :** Avec $\alpha = 0,05$ (couverture visée $1 - \alpha = 95\,\%$), environ **$\le 2\,\%$** des transactions produisent un ensemble conforme ambigu (`[0, 1]` ou `[]`) et sont orientées vers la file **Smart Review (`/reviews`)**.
- **`HighMlUncertaintyReviewRate` (> 5 %) :** La part des transactions incertaines dépasse 5 % sur 10 minutes. Le modèle rencontre des transactions inhabituelles (**dérive de données / data drift**) et la file des analystes humains risque de déborder.
- **`ConformalCoverageDrop` (< 90 %) :** La couverture réelle mesurée à partir des retours analystes et rejets de paiement simulés est tombée à plus de 5 points sous la garantie théorique $1 - \alpha$. L'hypothèse d'échangeabilité de la prédiction conforme est rompue.

---

## 2. Diagnostic rapide

1. Ouvrir le dashboard Grafana **8. Incertitude des prédictions** et la page React **`/ml` (Incertitude et couverture)** ainsi que **`/ml/visualisations` (vue `uncertainty`)**.
2. Vérifier la distribution de `ml_uncertainty` et de `ml_fraud_probability`.
3. Inspecter les derniers dossiers arrivés dans **Smart Review (`/reviews`)** pour identifier le profil des transactions ambiguës (nouvelle catégorie de commerçant, montants atypiques).

---

## 3. Premières actions correctives

1. **Alerter les analystes (P5 / Métier) :** traiter en priorité la file **Smart Review (`/reviews`)** triée par incertitude décroissante.
2. **Recalibration / Réentraînement (P2 / P3) :** déclencher le pipeline ML (`deploy/k8s/ml-pipeline`) pour recalibrer le seuil conforme $\hat{q}_{1-\alpha}$ sur les données récentes ou promouvoir un nouveau modèle candidat dans MLflow conformément au runbook `docs/model-promotion-runbook.md`.
