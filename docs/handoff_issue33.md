# Handoff #33 — ml-service final (livrable #13 → Assil)

État au **20 décembre 2026**, `main` = `14143ab`. Ce document transmet la partie P3
(`ml-service`, modèle enregistré, métriques) à P4. Il ne vaut ni approbation de
promotion, ni autorisation de changement de dimensionnement.

## 1. Ce qui est livré et vérifié

| Élément | État vérifié |
|---|---|
| Version servie | `MODEL_URI=models:/fraud-detector/1` dans `deploy/k8s/ml-service/configmap.yaml` (et ConfigMap live), `MODEL_MODE=real`, α = 0.02 |
| Épinglage Git | D20 : la version servie est dans Git, jamais `@champion` ; le changement de ConfigMap déclenche le rollout via l'overlay `ml-ha` (annotations du pod) ou `kubectl -n ml rollout restart deployment/ml-service` |
| Registry | `fraud-detector` v1 `status=CHAMPION`, alias `champion` ; v2 `PROVISIONAL` ; v3 `PROVISIONAL`, alias `challenger` ; les trois partagent `source_model_sha256=aa1565ca…` |
| Cache modèle | volume `hostPath` `/tmp/model-cache` monté dans le pod (`MODEL_CACHE_DIR`) |
| Endpoints | `/api/v1/ml/model`, `/api/v1/ml/performance` (run `7c4ef7e5ee714628867d62cbd8807b37`, PR-AUC 0,8755 [0,8638 ; 0,8867], couverture 97,96 % / 96,13 %, revue 0,69 %), `/api/v1/ml/viz/{method}` (15 artefacts `viz/`) |
| Métriques `/metrics` | `http_requests_total`, `http_request_duration_seconds`, `ml_inference_duration_seconds`, `ml_predictions_total`, `ml_fraud_probability`, `ml_uncertainty`, `ml_input_validation_errors_total`, `ml_model_info`, `ml_model_loaded_timestamp_seconds` |
| Tests | `ml/tests` 571, `ml-service/tests` 39 (vérifiés localement sur `main`), `ruff check` propre |

Le chargement réel est vérifié par `/api/v1/ml/model` (`version=1`, `mode=real`,
`algorithm=xgboost-calibrated`, `alpha=0.02`) et
`ml_model_info{name="fraud-detector",version="1"} 1.0`. Un pod conserve son modèle
en cache : après tout changement de version, `kubectl -n ml rollout restart
deployment/ml-service` est obligatoire et `ml_model_info` est la preuve.

## 2. Ce qui reste à faire (hors périmètre P3 seul)

- **Migration MLflow 3.18 (D58) : exécutée le 20 décembre 2026.**
  `ghcr.io/mlflow/mlflow:v3.18.0-full` + `startupProbe` déployés sur le cluster
  kind (apply `20:17:31Z`, Ready `20:18:44Z`, démarrage 73 s, Alembic
  `dc11669786a5` → `f4a9b2c7d1e6`, comptes SQL, alias et 170 fichiers
  d'artefacts inchangés). Sauvegarde et preuves dans
  `~/mlflow-migration-20261220/` (dump schéma `mlflow`, archive PVC, manifeste
  3.17 de retour arrière, `SHA256SUMS`, journaux de vérification). Retour
  arrière = restauration du dump + réapplication du manifeste 3.17.2 (pas de
  downgrade Alembic).
- **Promotion (D68, 21/12/2026)** : D52 a été acceptée le 21/12/2026 par P1
  (Reda) et P2 (Basma) ; elle ne régularise pas l'alias `champion`. P1 a choisi
  l'option (a) : l'alias `champion` a été régularisé sur `fraud-detector/1`
  (retrait puis `register_champion --promote-version 1` avec les gates D48,
  `evaluation_run_id` conservé, sans changement de ConfigMap ni rollout ;
  preuves dans `docs/decisions.md`). Aucune promotion de version 4 ni
  re-packaging n'est retenu ; la version servie reste épinglée
  `models:/fraud-detector/1` (D20). Le rollback de production n'a jamais été
  exercé sur `fraud-detector`.
- **Dimensionnement / monitoring (P4)** : aucune modification de `minReplicas`,
  `maxReplicas`, limites CPU ou HPA n'est demandée par ce handoff. Le namespace
  `monitoring` est vide ; les ServiceMonitors ne sont actifs qu'après installation
  de kube-prometheus-stack, donc les compteurs de throttling CPU ne sont pas
  disponibles.

## 3. Capacité — résumé et limites

Résultats 2026-12-08/09, kind 3 nœuds sur un hôte 8 threads partagé, cible
200 req/s × 5 min, HPA épinglée `minReplicas = maxReplicas = N`, payloads issus
de la zone de développement :

- 2 réplicas : itérations perdues (21 et 10 selon les runs) → ne tiennent pas 200 req/s ;
- 3, 4 et 5 réplicas : 0 itération perdue, 0 % d'erreur, 100 % des checks, modèle p95 ≤ 22 ms ;
- p95 HTTP non stable sur cet hôte partagé (3 réplicas : 16,1 ms puis 100,2 ms) ;
- pas de warm-up explicite, pas de CPU client k6, pas de Prometheus dans le cluster ;
- matrice contrôlée 3 répétitions par configuration non réalisée.

Les logs bruts des 8 runs sont hors dépôt dans `~/capacity-evidence-20261210/`.

## 4. Actions attendues de P4

1. Confirmer la fenêtre de migration 3.18 et exécuter/valider le rollout unique.
2. Décider le dimensionnement (réplicas/limites) sur la base des résultats et de
   la matrice contrôlée s'il la demande.
3. Installer le profil monitoring si les compteurs de throttling sont nécessaires.
