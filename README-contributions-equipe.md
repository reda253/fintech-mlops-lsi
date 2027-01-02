# Plateforme FinTech MLOps haute disponibilité

Real-time card-fraud risk platform: every transaction is scored by a calibrated ML model with conformal prediction and is **approved**, **blocked**, or sent to **human review** when the model is uncertain. Built with Spring Boot microservices, FastAPI, MLflow, React, Kubernetes (kind), Argo CD, Prometheus/Grafana.

> Full report — sections are filled by each member before J8 (03/01/2027). Architecture reference: [`docs/specs/Architecture_Plateforme_FinTech_MLOps_1.pdf`](docs/specs/Architecture_Plateforme_FinTech_MLOps_1.pdf).

> **Lecture du projet** — Cette page réunit les contributions de l’équipe : architecture, apprentissage automatique, MLOps, DevOps, frontend et observabilité. Les schémas facilitent la lecture ; les sections techniques et documents de référence font foi.
>
> **État et transparence** — Le frontend peut utiliser des données simulées et l’authentification de démonstration. Un écran affiché ne prouve pas à lui seul qu’un service est connecté. La disponibilité des services et des notifications dépend de l’environnement.

### Vue d’ensemble du parcours

![Schéma du parcours fonctionnel de la plateforme](docs/images/readme/architecture.png)

*Vue fonctionnelle cible : les connexions effectivement disponibles doivent être vérifiées dans l’environnement utilisé.*

### Pipelines et observabilité en un regard

| Parcours | Lecture rapide | Approfondir |
|---|---|---|
| **ML / MLOps** | Préparer, entraîner, calibrer, évaluer et enregistrer un modèle | [Machine learning](#2-machine-learning) · [MLOps et serving](#3-mlops-and-model-serving) |
| **CI et livraison** | Vérifier le code, construire les images et préparer la livraison | [Workflows GitHub](.github/workflows/) · [DevOps](#4-devops) |
| **Observabilité** | Collecter métriques et logs, visualiser et évaluer les alertes | [Frontend et observabilité](#5-frontend-and-observability) · [Runbooks](monitoring/runbooks/README.md) |
| **Preuves d’alerte** | Distinguer tests de règles fictifs et alertes observées | [Tests issue #52](monitoring/tests/issue52/README.md) · [Bilan des preuves](docs/preuves/issue52/README.md) |

![Schéma du pipeline machine learning](docs/images/readme/pipeline-ml.png)

![Schéma des activités CI et livraison](docs/images/readme/livraison-ci.png)

*Les workflows CI possèdent chacun leurs propres déclencheurs et dépendances : le schéma est une vue d’ensemble, pas la preuve d’une chaîne unique ni d’un déploiement automatique.*

## Table of contents
1. [Architecture microservices](#1-architecture-microservices) — P1
2. [Machine learning, statistical validation, uncertainty](#2-machine-learning) — P2
3. [MLOps and model serving](#3-mlops-and-model-serving) — P3
4. [Docker, Kubernetes, CI/CD, experiments](#4-devops) — P4
5. [Frontend and observability](#5-frontend-and-observability) — P5
6. [How to run](#6-how-to-run)
7. [Limits and future work](#7-limits-and-future-work)
8. [Limites éthiques et audit d’équité](#limites-éthiques-et-audit-déquité)

## 1. Architecture microservices

Cette section est rédigée dans le [README principal](README.md#4--architecture-microservices) : services, parcours d’une transaction, API, événements, résilience, sécurité et tests.

## 2. Machine learning

Cette section présente les résultats Data Science enregistrés, leurs protocoles et leurs limites. La [spécification](docs/specs/Architecture_Plateforme_FinTech_MLOps_1.pdf), §10.4 (« Planning », page imprimée 72 / 74), prévoit les cinq volets ci-dessous et leur synthèse dans le README ; ce planning ne constitue pas une preuve de validation des résultats.

### 2.1 Données, analyse exploratoire et prétraitement

Sparkov est un jeu **synthétique** de transactions par carte. L'analyse exploratoire et la préparation sont documentées dans les notebooks [EDA](ml/notebooks/01_eda_sparkov.ipynb) et [prétraitement](ml/notebooks/02_preprocessing_sparkov.ipynb). Les CSV et les prédictions individuelles restent hors Git.

Le protocole distingue trois zones chronologiques de `fraudTrain.csv` : **70 % développement, 15 % calibration des probabilités, 15 % calibration conforme**. Le fichier final séparé `fraudTest.csv` est désormais consommé ; il ne constitue plus une réserve indépendante disponible pour de nouveaux choix.

Le prétraitement est intégré au modèle et reçoit les champs bruts du contrat (D13). Il est ajusté sur les observations naturelles du train, avant le sous-échantillonnage du **train uniquement** à une fraude pour dix légitimes. La validation conserve sa distribution naturelle. La correction d'a priori utilise un coefficient `beta` calculé sur le train ; celui du candidat final est **0,05673917595792371**. Le modèle est sans agrégations historiques client (D17). `gender` et l'âge à la transaction restent des features (D18), avec l'audit descriptif présenté plus bas.

Sources : [protocole interne et séparation des zones](docs/issue24_internal_protocol.md), [handoff du benchmark](docs/handoff_issue22.md), [revue de calibration](docs/issue24_results_review.md) et [décisions D13/D17/D18](docs/decisions.md).

### 2.2 Recherche et benchmark des cinq modèles

La recherche Optuna utilise les premiers 20 % du développement ; le benchmark porte sur les 80 % suivants, disjoints. Les paramètres sont ensuite figés dans [best_params.json](configs/best_params.json). Le [handoff du benchmark](docs/handoff_issue22.md) consigne 30 essais par modèle, seed 42 et validation interne chronologique.

Le benchmark compare les cinq modèles sur **10 répétitions de 5 plis stratifiés**, partagés entre modèles (seeds 0 à 9), soit 250 scores de plis. Prétraitement, sous-échantillonnage, correction du prior et choix du seuil F1 sont internes au train de chaque pli. Les 10 moyennes de répétition sont les unités de l'analyse statistique, **pas 50 plis indépendants**.

| Modèle | PR-AUC moyenne de développement | IC bootstrap 95 % |
|---|---:|---|
| Régression logistique | 0,369704 | [0,369183 ; 0,370323] |
| Random Forest | 0,867540 | [0,866320 ; 0,868717] |
| XGBoost | 0,893470 | [0,891662 ; 0,895252] |
| SVM avec approximation Nyström | 0,359026 | [0,355968 ; 0,361978] |
| MLP | 0,691750 | [0,676029 ; 0,706462] |

Source des chiffres : [rapport statistique](results/stats/stats_report.md), avec [résultats JSON](results/stats/results.json). Ces scores CV ne sont pas des scores du test final. Les plis sont stratifiés aléatoirement, non chronologiques ni groupés par carte : les cartes partagées et les répétitions corrélées limitent la portée des conclusions.

### 2.3 Validation statistique et choix provisoire

La PR-AUC est la métrique confirmatoire ; ROC-AUC, Brier et les autres métriques sont secondaires et exploratoires. Friedman donne **χ² = 40, p = 4,32842 × 10⁻⁸** sur les dix répétitions. Les comparaisons appariées Wilcoxon sont corrigées par Holm. Face à Random Forest, XGBoost gagne **0,025930** de PR-AUC moyenne, IC 95 % **[0,023695 ; 0,028122]**, p ajustée **0,01953125**. La correction de Nadeau–Bengio est une analyse de sensibilité ; la barre de différence critique de Nemenyi est descriptive.

XGBoost est retenu comme **candidat provisoire**. Le seuil d'effet de 0,01 a été décidé **post hoc** (D45), après observation du benchmark : il n'est pas présenté comme pré-enregistré. La sélection statistique ne vaut pas promotion en production. Sources : [rapport et figure statistique](results/stats/stats_report.md), [D45](docs/decisions.md).

### 2.4 Calibration, prédiction conforme Mondrian et alpha

Après correction du prior, les calibrateurs sigmoïde (Platt) et isotonique sont ajustés sur la première moitié chronologique de la zone de calibration des probabilités puis comparés sur l'autre moitié, sans réajustement sur la comparaison. La [revue historique de calibration](docs/issue24_results_review.md) rapporte :

| Probabilités comparées sur la moitié de comparaison | Brier (plus faible = meilleur) |
|---|---:|
| Avant calibration, après correction du prior | 0,0016056284 |
| Sigmoïde, retenue sur le Brier | 0,0013913715 |
| Isotonique | 0,0014322828 |

Ces chiffres concernent la calibration interne, pas D48. Les fractions internes 50/50 et 50/25/25 ont été précisées **post hoc** (D46). Dans la zone conforme, la première moitié ajuste les quantiles par classe ; le quart suivant choisit le plus petit alpha admissible sur le taux de revue, sans labels ; le dernier quart, déjà consulté, reste exploratoire. La grille étendue `{0.01, 0.02, 0.03, 0.05, 0.10}` et la capacité de revue ≤ 2 % sont consignées comme choix post hoc en D44. **Alpha final = 0,02**, désormais figé avec le candidat, le calibrateur et les seuils.

La prédiction conforme Mondrian construit un ensemble par classe, avec un quantile de rang `ceil((n_c + 1) * (1 - alpha))`. La couverture théorique par classe suppose l'échangeabilité ; elle n'est pas une garantie inconditionnelle sur une période future ou des cartes dépendantes.

| Ensemble prédit | Décision opérationnelle |
|---|---|
| `[0]` | Approuver |
| `[1]` | Bloquer |
| `[]` ou `[0, 1]` | Revue humaine |

Sources : [protocole interne](docs/issue24_internal_protocol.md), [D44/D46](docs/decisions.md) et [protocole d'équité](docs/fairness_protocol.md).

### 2.5 D48 : résultats mesurés et coût des décisions

**D48 est une seconde mesure post hoc, non indépendante : le test final a été lu deux fois, les 10 et 22 novembre. Aucune nouvelle sélection, aucun réglage et aucune promotion automatique ne découlent de ces résultats.**

Le [rapport D48 mergé](docs/d48_results.md) documente **555 719 transactions**, dont **2 145 fraudes** et **553 574 légitimes**. Ses IC sont des percentiles bootstrap 95 %, avec **10 000 tirages, seed 42** :

| Mesure | Résultat [IC 95 %] |
|---|---|
| PR-AUC | 0,875502 [0,863777 ; 0,886656] |
| ROC-AUC | 0,997504 [0,996873 ; 0,998038] |
| Couverture légitimes | 97,96 % [97,92 ; 97,99] |
| Couverture fraudes | 96,13 % [95,30 ; 96,92] |
| Fraudes interceptées (blocage + revue) | 97,20 % [96,48 ; 97,87] |
| Revue humaine | 0,69 % [0,67 ; 0,71] |
| Erreur automatique | 1,37 % [1,34 ; 1,40] |

Les blocages comprennent **7 506 légitimes pour 2 062 fraudes** : **3,64 pour 1**, soit une précision des blocages de **21,55 %**. **60 fraudes** sont approuvées automatiquement, soit **2,80 %** des fraudes. Ces coûts opérationnels accompagnent les AUC ; ils ne doivent pas être masqués par la seule performance de classement. Source et recomptage : [résultats D48](docs/d48_results.md).

### 2.6 Équité : genre et tranches d'âge

L'audit compare `F`/`M` et six tranches d'âge révolu à la transaction : **0–25, 26–35, 36–45, 46–55, 56–65 et 66–120 ans**. Il publie les effectifs, quatre taux opérationnels (fraudes bloquées, fraudes interceptées, légitimes bloqués, revue), leurs IC et les écarts absolus. Les [tableaux ci-dessous](#limites-éthiques-et-audit-déquité) reprennent les résultats du [rapport D48](docs/d48_results.md).

Le blocage automatique des fraudes est de **94,42 % pour F contre 98,17 % pour M** : écart absolu **3,75 points**, IC 95 % **[2,19 ; 5,32]**. Le blocage des légitimes est de **1,60 % contre 1,06 %**. Les causes ne sont pas établies ; `gender` et `age` sont eux-mêmes des features. Les **60 écarts d'âge sont exploratoires, sans correction des comparaisons multiples**. Les IC supposent des transactions indépendantes malgré les cartes répétées ; les faibles effectifs limitent la précision. Un dénominateur nul donne `N/A (undefined)` dans le rapport et `null` dans le JSON. Aucun minimum numérique d'effectif ni seuil binaire d'équité n'est approuvé.

Le [protocole d'équité](docs/fairness_protocol.md) fixe ces règles. [D52](docs/decisions.md#d52--équité--constat-conservation-du-modèle-surveillance) fixe la conservation sans réglage et la surveillance hors ligne ; elle a été **acceptée le 21 décembre 2026 par P1 (Reda) et P2 (Basma)** avec trois seuils d'alerte : écart M−F de blocage automatique > 5 points, rapport F/M des légitimes bloqués > 1,75, rapport F/M des taux de revue > 2 (surveillance : audit mensuel par P2, tableau de bord par P5 sous réserve de son accord). Aucun seuil binaire d'équité ni effectif minimal n'est approuvé. Toute remédiation devra être développée sur le développement et évaluée sur des **données nouvelles**, sous protocole pré-enregistré ; le test final consommé ne sera pas réutilisé pour la valider.

### 2.7 Provenance, parité et passage au MLOps

Le candidat figé a pour SHA-256 `aa1565caf7fed3af833a5613fd76416b6489c9a9f31ee8c523d65e5d9113da33`. Le [protocole final](docs/final_evaluation_protocol.md) conserve l'empreinte `b0bfaf9ba5b9c3b40dc91c52d34281227846fce4d11b24ff6bf9a166550adc24`. Le [rapport D48](docs/d48_results.md) relie les hashes de source, prédictions, manifestes et journal au script de reprise `2e1f761` ; `code_revision=14f2de7` est le HEAD antérieur, pas la version du script ayant reconstruit les métriques. [D51](docs/decisions.md#d51--résolution-dune-exécution-d48-interrompue) documente la reprise depuis les prédictions sauvegardées, sans réinférence.

Le flux sépare le [précontrôle local](ml/scripts/d48_preflight.py), le [contrôle Registry](ml/scripts/registry_preflight.py), l'évaluateur final et l'[audit des prédictions sauvegardées](ml/fairness/audit.py). Le pipeline consomme les artefacts vérifiés (Option B), pas une nouvelle mesure du test. `artifact_manifest.json` décrit l'évaluation ; `manifest_d48.json` décrit l'audit et ne le remplace pas.

La correction de parité batch/unitaire de la PR #134 est mergée. La [référence de 100 cas](ml/tests/fixtures/reference_100_synthetic.json) est **synthétique, stratifiée, non représentative** : 34 `[0]`, 35 `[1]`, 31 `[]`. Elle teste le contrat et la parité ; elle ne permet aucun taux de performance ou d'équité. Modifier le code du dépôt ne prouve pas que le code embarqué dans une version Registry déjà servie a été remplacé : le déploiement et son smoke doivent être vérifiés séparément.

Limites de validation encore visibles dans les sources mergées : le rapport D48 marque `registry_smoke=UNVERIFIED` et `promotion_ready=false` ; la porte de non-régression compare au **LogReg CV de développement 0,36970357094266615**, pas à une évaluation de même périmètre ; la couverture fraude 0,961305 ne dépasse son plancher 0,96 que de 0,001305 et son IC contient ce plancher. D52 ne régularise pas l'alias `champion` déplacé le 27 novembre sans accord écrit ; l'alias a été régularisé séparément le 21 décembre 2026 sur `fraud-detector/1` par décision de P1 (option a, D68). La promotion et son acceptation restent distinctes du livrable scientifique.

Pour la transmission, consulter le [rapport D48](docs/d48_results.md), les [décisions D51/D52/D53](docs/decisions.md), le [handoff du benchmark](docs/handoff_issue22.md) et le [runbook de promotion/rollback](docs/model-promotion-runbook.md). Consulter également le [handoff D48](docs/handoff_d48.md) pour l'inventaire complet des empreintes et les points ouverts attribués (son acceptation finale reste distincte du livrable scientifique). D53 reste une proposition non implémentée et n'autorise aucune relance de D48.

## 3. MLOps and model serving

### 3.1 MLflow topology

One MLflow server in the `ml` namespace is the source of truth for experiments, artifacts and the model registry. The pipeline, the final-evaluation CLI and `ml-service` are all clients of `http://mlflow.ml.svc.cluster.local:5000`.

| Component | Setting |
|---|---|
| Server | `ghcr.io/mlflow/mlflow:v3.18.0-full`, **1 replica**, `strategy: Recreate` |
| Backend store | PostgreSQL, URI read from Secret `mlflow-db` (never in the manifest) |
| Artifact store | PVC `mlflow-artifacts`, **5 Gi**, served by MLflow itself (`--serve-artifacts`) |
| In-cluster endpoint | `http://mlflow.ml.svc.cluster.local:5000` |
| Browser endpoint | `https://mlflow.fintech.local` — its own Traefik ingress and TLS secret, separate from the api-gateway |
| Manifests | [`deploy/k8s/ml/`](deploy/k8s/ml/) |

```
pipeline / final-evaluation CLI ─┐
                                 ├─→ mlflow.ml.svc:5000 ─→ PostgreSQL   (runs, metrics, registry metadata)
ml-service ──────────────────────┘                      └─→ PVC          (model files, viz/*.json)
```

Four constraints shaped this deployment:

- **One replica, `Recreate`.** The artifacts PVC is `ReadWriteOnce`, so a rolling update would try to mount it in two pods at once. The pod is briefly unavailable during an update; runs and registry stay reachable because the backend is PostgreSQL.
- **PostgreSQL rather than the file backend.** Runs, metrics, tags and model versions survive a pod restart, and logging a version is transactional.
- **`MLFLOW_SERVER_ALLOWED_HOSTS` / CORS.** MLflow 3.17 added a DNS-rebinding middleware that only accepts `localhost` by default. The ingress host and the in-cluster service names are allow-listed explicitly; without them the pipeline and `ml-service` receive a `403`.
- **Default StorageClass, never `local-path`.** On kind the class is named `standard`; hard-coding the provisioner name would silently fail on another cluster.

### 3.2 The training pipeline

`python -m ml.src.pipeline.run --mode full` (locally, or as the `ml-pipeline` Kubernetes Job) runs the pipeline as nested runs under one parent run, so every metric keeps its stage of origin.

| Run | Stage | Output |
|---|---|---|
| `1_prepare` | Chronological split of the development block, preprocessing fitted on train only | feature matrix, split boundaries |
| `2_train` | XGBoost with the frozen hyper-parameters (`configs/best_params.json`), β-correction undersampling | classifier, `beta` |
| `3_calibrate` | Isotonic/sigmoid fit on 50 %, selection on the other 50 % (D46) | calibrator |
| `4_conformal` | Mondrian quantiles: fit 50 %, α choice 25 %, evaluation 25 % (D46) | `threshold_legit`, `threshold_fraud` |
| `5_evaluate` | PR-AUC, ROC-AUC, Brier, per-class coverage, review/automation rate, p95 latency | metrics |
| `5b_logreg_baseline` | Logistic-regression non-regression baseline for the first run | reference PR-AUC |
| `6_quality_gates` | The six gates below, logged as `1.0`/`0.0` | gate report |
| `7_visualize` | Projections of the evaluation sample for the frontend; PCA fallback when `umap-learn` is absent | `viz/*.json` |
| `8_package` | Self-contained pyfunc with explicit signature and nested `customer` example | model artifact |
| `9_register` | Provisional model version with the `challenger` alias | registry version |

`--alpha` forces α; otherwise the smallest α in the approved grid whose review rate stays under capacity is selected (D44).

### 3.3 Quality gates

Every gate is logged as a metric, and promotion refuses unless **all** of them are literally `true` — a missing gate is a refusal, never a default.

| Gate | Rule | Constant |
|---|---|---|
| `gate_non_regression` | PR-AUC ≥ incumbent − **0.01** (D45); on the first run, ≥ logistic baseline. No reference → `UNVERIFIED`, which cannot pass | `champion_pr_auc` / `baseline_pr_auc` |
| `gate_coverage_legit` | coverage of class 0 ≥ (1 − α) − **0.02** | `COVERAGE_SLACK = 0.02` |
| `gate_coverage_fraud` | coverage of class 1 ≥ (1 − α) − **0.02** | `COVERAGE_SLACK = 0.02` |
| `gate_coverage` | both classes | — |
| `gate_review_rate` | human review ≤ **2 %** of transactions | `REVIEW_RATE_GATE = 0.02` |
| `gate_latency` | inference p95 < **50 ms** over 1 000 calls | `LATENCY_GATE_SECONDS = 0.050` |

Conformal coverage is measured per class, not on the pooled set: an aggregate that hides a failing class is exactly the failure mode the gate exists to catch.

### 3.4 Packaging and serving contract

The registered artifact is a `pyfunc` wrapper around `CalibratedPriorClassifier` + `SparkovPreprocessingPipeline`, so the serving image needs no repository code. Its signature is inferred from a nested `customer` example, and every request must carry the full schema (`transaction_id`, `trans_datetime`, `amount`, `category`, `merch_lat`, `merch_long`, `customer.{dob,gender,city_pop,lat,long,state}`).

- **α and thresholds come from the registry metadata**, not from code: α `0.02` (D44), `threshold_legit` `0.004935831171766689`, `threshold_fraud` `0.9905519026812524` for `fraud-detector/1`.
- **`prediction_set` is returned verbatim.** An empty set is a legitimate conformal outcome and is preserved end-to-end — it is never rewritten to `[0]`.
- **`ml-service` never decides.** `risk-service` maps the set: `[0]` → `APPROUVER`, `[1]` → `BLOQUER`, `[0,1]` or `[]` → `REVUE`.

### 3.5 Metrics catalog

`/metrics` is never routed by the gateway. In Docker Compose, Prometheus scrapes it through `monitoring/prometheus.yml`. In Kubernetes, `deploy/k8s/ml-service/servicemonitor.yaml` is prepared but still excluded from `deploy/k8s/ml-service/kustomization.yaml`, and the `monitoring` namespace is empty: no in-cluster Prometheus scrapes it today. The ServiceMonitors in `monitoring/k8s/servicemonitors.yaml` become active only once kube-prometheus-stack is installed.

| Metric | Type | Labels | Purpose |
|---|---|---|---|
| `http_requests_total` | counter | `method`, `endpoint`, `status` | traffic and error rate |
| `http_request_duration_seconds` | histogram | `method`, `endpoint` | end-to-end HTTP latency; buckets 5 ms … 5 s |
| `ml_inference_duration_seconds` | histogram | `model_version` | model-only latency; buckets 1 ms … 500 ms — the number the 50 ms gate refers to |
| `ml_predictions_total` | counter | `model_version`, `prediction_set` | decision distribution, including `[]` |
| `ml_fraud_probability` | histogram | — | calibrated score distribution (drift) |
| `ml_uncertainty` | histogram | — | uncertainty distribution |
| `ml_input_validation_errors_total` | counter | — | `422` rejections |
| `ml_model_info` | gauge | `name`, `version` | which version is actually served |
| `ml_model_loaded_timestamp_seconds` | gauge | — | last successful load |

`ml_model_info` is how a deployment is verified after a promotion: the ConfigMap can already name a new version while a pod still serves the cached old one.

Three read-only endpoints expose the model to the platform: `/api/v1/ml/model` (name, version, α, mode), `/api/v1/ml/performance` (the served run's offline metrics, with `status: ready`, `unavailable` or `demo`) and `/api/v1/ml/viz/{method}` (the version's `viz/*.json`).

### 3.6 Promotion and rollback

Registration is challenger-first: a new version is always `PROVISIONAL` and receives the `challenger` alias. The `champion` alias only moves on an explicit call, and it moves to the version that was measured rather than to a fresh copy:

```bash
python -m ml.scripts.register_champion \
  --promote-version 1 --model-name fraud-detector \
  --gates quality-gates.json
```

The gate report must carry **exactly the six gates**, each explicitly `true`, plus the provenance of the D48 evaluation that produced them (parent run, `6_quality_gates` child run, candidate/source/protocol fingerprints). The script re-reads the MLflow runs, so a subset of gates, a training run's report, or another candidate/source/protocol is refused. `--artifact … --promote` still exists for a re-packaging, but it registers a new version and the parity checks must be redone on it.

The served version is **pinned in Git** (D20, §5.5): the promotion PR changes `MODEL_URI` from `models:/fraud-detector/<old>` to `models:/fraud-detector/<new>`, so every promotion is a reviewable diff and **rollback is `git revert` of that PR** followed by a rollout restart. Moving the `champion` alias (the step above) records the promoted version in MLflow; it does not change what is served. Either way a running pod keeps its cached model, so `kubectl -n ml rollout restart deployment/ml-service` is what actually loads the new version. The full procedure, failure modes and evidence checklist are in [`docs/model-promotion-runbook.md`](docs/model-promotion-runbook.md).

### 3.7 Governance: champion status and what is still open

Two records are involved and they are not interchangeable: the **registry** says which version carries the `champion` alias, and the **written acceptance** says whether keeping it there is approved. `fraud-detector/1` carries `status=CHAMPION` and the `champion` alias; the alias was moved on 27 November without written agreement. **D52 was accepted in writing on 21 December 2026 by P1 (Reda) and P2 (Basma)** with three alert thresholds (M−F automatic fraud-block gap > 5 pts; F/M blocked-legitimate ratio > 1.75; F/M review-rate ratio > 2) and monthly offline monitoring by P2 (dashboard by P5 subject to her agreement). **D52 does not regularise the `champion` alias**: promotion goes through the pipeline quality gates (#32) and is a separate decision. That separate decision was taken by P1 (Reda) on 21 December 2026 on #32: **D68** keeps `v1` and regularises the `champion` alias on it through the controlled promotion path (`register_champion --promote-version 1` with the D48 gate report, `evaluation_run_id` preserved), with no code, ConfigMap or rollout change; evidence is in [D68](docs/decisions.md#d68--régularisation-de-lalias-champion-sur-fraud-detector1) and its execution note. The [D48 report](docs/d48_results.md) records `registry_smoke=UNVERIFIED` and `promotion_ready=false`. An alias is evidence of what the registry serves, never evidence of an approval.

| Decision | Effect |
|---|---|
| **D44** | α grid `{0.01, 0.02, 0.03, 0.05, 0.10}`, review capacity ≤ 2 %, smallest eligible α. Forced to `0.02` for the frozen candidate |
| **D45** | Non-negligible PR-AUC effect set to **0.01**; selection stays provisional, no automatic promotion |
| **D46** | Internal chronological splits: 50/50 calibrator fit/selection, 50/25/25 conformal fit/α choice/evaluation |
| **D48** | Authorises **one** second post-hoc, non-independent measurement of the frozen D44 candidate (bootstrap CIs and fairness audit missing on 10 November). One `completed` entry consumes it; no rerun under another reason or revision label |

Passing the gates is necessary, not sufficient. Status of the registry record and the remaining open items:

- **Fairness acceptance (D52, accepted 21 December 2026).** P1 and P2 accepted the descriptive finding and conservation of the model with three alert thresholds recorded in [D52](docs/decisions.md#d52--équité--constat-conservation-du-modèle-surveillance) (M−F auto-block gap > 5 pts; F/M blocked-legitimate ratio > 1.75; F/M review-rate ratio > 2) and monitoring split (monthly audit P2; dashboard P5 subject to her agreement). No numeric minimum group size and no binary fairness threshold is approved.
- **Decision on `champion` (D68, 21 December 2026).** P1 chose to keep `v1` under its known disparity — the automatic fraud-block rate is 94.42 % for F against 98.17 % for M, a 3.75-point gap, 95 % CI [2.19; 5.32] — and regularised the 27 November alias move through the controlled gate path on `v1` rather than promote the challenger. The regularisation ran at 18:27:41 UTC with the D48 gate report (`e500a674…`), preserved `evaluation_run_id=cbb1cf0f…`, and needed no rollout; it does not approve the MLOps handoff or close #32.
- **One promotion exercised end to end through Git** (D20). The 27 November move was a manual registry operation, so the auto-opened PR, the `git revert` rollback and the post-rollout alias step have not been exercised on `fraud-detector` itself yet.
- **`evaluation_run_id` written at promotion time.** `/api/v1/ml/performance` reads it from the version's tags; it is a tag, not a gate, so a promotion that skips it leaves the endpoint `unavailable` even though the model serves correctly.

The final test set is read by exactly one program (`evaluate_final_candidate.py`), the prediction journal is reserved before the source is opened, and the measurement never promotes anything. Details and the approved protocol fingerprint are in [`docs/decisions.md`](docs/decisions.md) and [`ml/README.md`](ml/README.md).

### 3.8 Verified state

- **Model registry.** `fraud-detector` version `1` — `status=CHAMPION`, alias `champion`, run `f20ac523af6745c1bc1a3bfbbc81d07c`, `evaluation_run_id=cbb1cf0f1ca341b6baa59e73d80df489`, 15 `viz/` artifacts, `source_model_sha256=aa1565ca…`, `alpha=0.02`. Version `2` is `PROVISIONAL` without an alias (run `0f2903fdf8b14452b1ed4751d311c13d`) and version `3` is `PROVISIONAL` with `challenger` (run `0d0cb4391b514f5694a0dfb1fc95bf65`, no `evaluation_run_id`); the three share the same candidate digest, so the challenger differs from the champion by its provenance record, not by its weights. On 21 December 2026 the `champion` alias on `v1` was removed and re-set through the controlled promotion path (D68), preserving `evaluation_run_id`; no rollout was needed.
- **Serving.** `ml-service` runs 2/2 pods on `fraud-detector/1`: `/api/v1/ml/model` reports `version=1`, `algorithm=xgboost-calibrated`, `alpha=0.02`, `mode=real`, and `/api/v1/ml/performance` returns `status=ready` from run `7c4ef7e5ee714628867d62cbd8807b37` (the `5_evaluate` child of `cbb1cf0f…`): PR-AUC `0.8755` [0.8638; 0.8867], coverage `0.9796` legitimate / `0.9613` fraud, review rate `0.69 %`. The served version is pinned in Git (`MODEL_URI=models:/fraud-detector/1`, D20); the alias is registry metadata and never the serving reference.
- **Parity.** The 100-case synthetic reference ([`reference_100_synthetic.json`](ml/tests/fixtures/reference_100_synthetic.json), `12657889…`) reproduces exactly from the registry artifact of version `3`: 0 mismatch, 34 `[0]`, 35 `[1]`, 31 `[]`. The same check is repeated on any version before it is served. It validates the serving contract, not performance or fairness.
- **Tests and runtime.** `ml/tests` 571, `ml-service/tests` 39, `simulator/tests` 9 (live gateway submission, delayed chargeback feedback, token refresh, dry-run), `load-tests/tests` 13 + 9 Node contract tests, `ruff check` clean. The manifests pin MLflow `3.18.0` (D58), CI runs the suites on it, and the kind cluster was upgraded on 20 December 2026 (`v3.18.0-full` + `startupProbe`, Alembic `dc11669786a5` → `f4a9b2c7d1e6`, 73 s startup) from a fresh dump and PVC copy; the Alembic step has no downgrade, so rollback is restoring that backup.

## 4. DevOps

### 4.1 Deployment paths and current evidence

Docker Compose is the local development path; the shared environment is the
three-node `kind-fintech` cluster (one control-plane, two workers). Application
images use commit tags or reviewed GHCR digests, not `latest`. Base application
manifests are in [`deploy/k8s/apps`](deploy/k8s/apps), data resources in
[`deploy/k8s/data`](deploy/k8s/data), and ML resources in
[`deploy/k8s/ml-service`](deploy/k8s/ml-service). PostgreSQL/RabbitMQ PVCs must
survive upgrades; schema changes are not undone by reverting an image.

P4 was merged in [PR #152](https://github.com/reda253/fintech-mlops-lsi/pull/152)
at `17ed300`. The PR passed 23 checks with two dispatch-only jobs skipped.
The merged commit passed 18 checks, including SonarCloud, Trivy and Gitleaks.
On 19 December 2026, the shared cluster had three Ready nodes, eight available
business Deployments and two Bound data PVCs. The business images still used
`e9a57d9`. Argo CD and ML-service were absent from this cluster, and the
`fintech` namespace had no HPA, PDB or NetworkPolicy. The isolated two-worker
rollout, paired NetworkPolicy probes and worker recovery passed in PR CI.
See [P4 delivery and T8/T9/T11 evidence](docs/p4-final-delivery.md).

| Scope | Implemented/prepared | Still unverified or blocked |
|---|---|---|
| [#40](https://github.com/reda253/fintech-mlops-lsi/issues/40): GitOps/CD | App-of-apps, Sealed Secrets lab validation, owner-gated controller publication workflow | Resolve the Argo runtime scan findings, publish and verify all four controller digests, then validate shared adoption and automatic sync |
| [#41](https://github.com/reda253/fintech-mlops-lsi/issues/41): HA/network | Metrics Server observed; synthetic CPU70 HPA/PDB and isolated two-worker spread, rollout, enforcing-CNI allow/deny and recovery validated | Actual adopted workload behavior, full production connectivity matrix, specification discrepancy review and team demonstration |
| [#42](https://github.com/reda253/fintech-mlops-lsi/issues/42): rollback | Failed-rollout watcher, PostSync E2E, exact-revision/deduplication guards and protected revert-PR preparation | Administrator activation and real protected GitHub recovery; human merge latency remains part of recovery |
| [#43](https://github.com/reda253/fintech-mlops-lsi/issues/43) / [#44](https://github.com/reda253/fintech-mlops-lsi/issues/44): experiments | k6 open-arrival profiles, calibration, bounded C1-C9 plans, evidence collection and triplicate report tool | Measured C_min/C_max, second generator, P5 endpoints, actual main/C1-C9 runs x3, hypothesis review and videos |
| [#45](https://github.com/reda253/fintech-mlops-lsi/issues/45): handoff | This section links the implementation, runbooks and evidence | Team review/demonstration and final measured results; no issue is closed by documentation alone |

### 4.2 GitOps, security and recovery boundaries

[`team-cd`](deploy/overlays/team-cd) consumes `ha -> team-release`; ML-HA and
monitoring remain separate manual candidates. `MODEL_URI` is an exact model
version (D20), never `@champion`. The ML-HA overlay copies reviewed ConfigMap
fields into pod-template annotations so their changes trigger a rolling update.
The registry alias is not deployment approval or a serving reference.

Argo PostSync tests and the failure watcher prepare a **protected rollback PR**
for the exact failed promotion. They do not push `main`, merge automatically or
use `kubectl rollout undo`. Required reviews, CI and protected-environment gates
remain active. This is automatic PR preparation, not unattended recovery; see
the [D24 validation boundaries](docs/p4-d24-validation-report.md).

The [controller mirror](docs/ghcr-controller-mirror.md) uses the repository
`GITHUB_TOKEN`, pinned inputs and blocking scans before publication and after
pulling each published digest. All four candidates must clear the preflight
before the first push. The retained Argo candidate still reports 16 HIGH
findings across three embedded binaries. The
[private pull bootstrap](docs/ghcr-controller-bootstrap.md) covers the separate
read-only credential in the controller namespaces.

### 4.3 Validation and operating runbooks

From the repository root, these checks do not deploy workloads:

```cmd
git status --short
docker compose config --quiet
kubectl --context kind-fintech get nodes
kubectl --context kind-fintech -n data get pods,pvc
python -B -m unittest discover -s deploy/bootstrap -p "test_controller_*.py"
node load-tests/run-tests.mjs
make experiment NAME=C4 RUN=1
```

The last command **prints a plan only** and requires `make`; it does not inject
a fault. Official load runs require an approved context, reviewed synthetic
fixtures, scoped accounts, trusted HTTPS and a second computer (D28). D29
requires three runs; report median/min/max and keep failures rather than rerun
until green. Video hashes identify files, not proof of a successful experiment.
No measured capacity or completed campaign is claimed here.

- [Application deployment prerequisites](docs/kubernetes-apps.md) and [guarded full installer](docs/kubernetes-shared-deployment.md).
- [Shared GitOps adoption](docs/team-gitops-adoption.md) and [controller publication/adoption gates](docs/issue40-publication-adoption.md).
- [PostgreSQL backup/restore rehearsal](docs/postgres-backup-restore.md): restore into a separate database; preserve ownership, privileges, Flyway history and HMAC keys.
- [P5 monitoring handoff](docs/p4-monitoring-handoff.md) and [load/chaos evidence format](load-tests/README.md).

The workstation has 16 GiB physical RAM, while Docker was allocated about
7.6 GiB. Scheduling requests are not a measured memory budget. Monitoring,
controller and HA activation still need headroom, team approval and runtime
validation. Never delete/recreate a cluster or PVC to resolve an adoption conflict.

## 5. Frontend and observability

### 5.1 Interface frontend

L’interface **React / Vite** regroupe des pages de pilotage de la fraude, des
transactions, de revue, d’administration, de monitoring et de ML. Les écrans
permettent de parcourir les informations disponibles selon le rôle et les
fonctionnalités effectivement implémentées.

> **Mode démonstration.** Certaines pages, graphiques et actions utilisent des
> données fictives. Leur affichage ne prouve ni la présence de données réelles,
> ni une connexion aux API, ni la persistance après actualisation. Les états
> vides et les erreurs de services doivent rester distincts d’une valeur nulle.

L’image Docker frontend utilise par défaut le mode démo et les mocks
(`FRONTEND_AUTH_MODE=demo`, `FRONTEND_USE_MOCKS=true`). L’authentification JWT
frontend n’est pas entièrement implémentée : changer un drapeau ne suffit pas
à connecter les pages aux API réelles. Les variables `VITE_*` sont visibles
dans les ressources envoyées au navigateur : **ne jamais y mettre de secret**.

Le [guide Docker frontend](docs/frontend-docker.md) détaille prérequis,
configuration, démarrage, proxy et limites. Dans sa configuration Compose par
défaut, l’interface utilise `http://localhost:8087` ; le port et les services
effectivement démarrés peuvent varier. Le point de santé du frontend ne
prouve pas que toute la plateforme ou la gateway fonctionne.

#### Vérifications frontend

Depuis le dossier `frontend` :

```sh
npm ci
npm run lint
npm test
npm run build
```

Ces commandes ne remplacent pas les tests navigateur ni les tests d’intégration
avec les services réels. Consulter le guide Docker pour les tests associés.

### 5.2 Workflow d’observabilité

![Schéma des flux de métriques et de logs](docs/images/readme/observabilite.png)

| Élément | Rôle | Point d’attention |
|---|---|---|
| **Prometheus** | Collecte les métriques et évalue des règles. | Une série absente ou `No data` n’est pas un zéro mesuré. |
| **Alloy** | Collecte les journaux des pods pour Loki. | Son état et sa configuration doivent être vérifiés. |
| **Loki** | Stocke et interroge les logs ; évalue les règles Loki configurées. | Un log injecté directement ne valide pas la collecte Alloy. |
| **Grafana** | Présente dashboards, requêtes et états des alertes. | Une page de démonstration frontend n’est pas une lecture Grafana en direct. |
| **Alertmanager** | Route les alertes selon sa configuration active. | L’état `Firing` ne prouve pas la réception d’une notification. |

La documentation du projet décrit une configuration Discord possible ; son
activation effective et ses destinataires doivent être vérifiés dans chaque
environnement. Lors de l’inspection locale, le point de contact `null`
affichait « No integrations configured » : cette observation ne valide pas
la livraison des notifications et ne décrit pas tous les environnements.

Références : [monitoring Kubernetes](docs/monitoring-kubernetes.md),
[monitoring Docker](docs/monitoring-docker.md),
[dashboards et alertes](docs/monitoring-dashboards-alerts.md) et
[index des runbooks](monitoring/runbooks/README.md). Les installations Docker
Compose et Kubernetes peuvent correspondre à des instances Grafana distinctes.

#### Accès local à Grafana Kubernetes

Une fois la pile installée et Grafana prêt :

```sh
kubectl -n monitoring port-forward svc/prometheus-grafana 13001:80
```

Garder le terminal ouvert et consulter `http://localhost:13001`. Si le port est
occupé, choisir un port local libre. Obtenir les identifiants par le canal
approuvé par l’équipe ; ne pas les copier dans le README ni les captures.
Arrêter le transfert avec `Ctrl+C` lorsqu’il n’est plus nécessaire.

### 5.3 Alertes, expériences et preuves

![Schéma du cycle d’un test d’alerte](docs/images/readme/test-alerte.png)

Dans **Grafana → Alerting → Alert rules**, consulter les règles Prometheus et
Loki ainsi que leurs instances. Avant un essai, confirmer le périmètre,
l’autorisation, les effets sur les services et le routage des notifications.
Les simulations doivent être identifiées comme telles et les ressources
créées pour le test nettoyées à la fin.

Les [tests isolés de l’issue #52](monitoring/tests/issue52/README.md) utilisent
`promtool` et des séries fictives, avec vérification préalable des règles
copiées. Ils couvrent au moins un scénario par règle Prometheus du projet,
mais ne prouvent pas que toutes les branches, les *recording rules*, les règles
chargées dans le cluster ou les notifications ont été vérifiées. Le
[bilan des preuves](docs/preuves/issue52/README.md) distingue les captures
existantes des vérifications restant à confirmer avec l’équipe.


## 6. How to run

Prerequisites: JDK 21, Docker, kind and kubectl. From the repository root:

- **Docker Compose:** `docker compose config --quiet && docker compose up -d` (API gateway on
  `localhost:8080`, frontend and Prometheus included; see [docs/devops-setup.md](docs/devops-setup.md)).
- **kind cluster:** `kind create cluster --name fintech --image kindest/node:v1.37.0 --config deploy/bootstrap/kind-config.yaml`, then install metrics-server and Traefik as described in
  [docs/devops-setup.md](docs/devops-setup.md).
- **Python suites:** `pytest ml/tests -v`, `cd ml-service && pytest -v`, `cd simulator && pytest -v`.
- **Java services:** `cd services && ./mvnw verify` (JDK 21; use `./mvnw`, not bare `java`).
- **MLflow 3.18 upgrade:** follow [deploy/k8s/ml/README.md](deploy/k8s/ml/README.md) — fresh schema dump and PVC copy first, the Alembic migration is forward-only.

## 7. Limits and future work

- **Governance.** D52 was accepted in writing on 21 December 2026 by P1 (Reda) and P2 (Basma) with three alert thresholds and monthly offline monitoring; no numeric minimum group size and no binary fairness threshold is approved. D52 itself did not approve the `champion` alias on `fraud-detector/1`, which was moved on 27 November without written agreement; the same day P1 decided (D68) to keep `v1` and regularised the alias on it through `register_champion --promote-version 1` with the D48 gates (report SHA-256 `e500a674…`), preserving `evaluation_run_id=cbb1cf0f…` and without rollout (evidence in [D68](docs/decisions.md#d68--régularisation-de-lalias-champion-sur-fraud-detector1)). An end-to-end promotion through Git (D20), including a production `git revert` rollback, has still not been exercised on `fraud-detector` (only the 21 November smoke rehearsal). The D48 report keeps `registry_smoke=UNVERIFIED` and `promotion_ready=false`.
- **MLflow upgrade.** The kind cluster was migrated to `ghcr.io/mlflow/mlflow:v3.18.0-full` + `startupProbe` on 20 December 2026 (apply 20:17:31Z, Ready 20:18:44Z, 73 s startup; Alembic head `f4a9b2c7d1e6`; SQL counts, registry aliases and 170 artifact files unchanged). Rollback is restoring the schema dump and the 3.17.2 manifest (`~/mlflow-migration-20261220/`); the schema has no downgrade.
- **Monitoring.** The `monitoring` namespace is empty in the cluster; ServiceMonitors exist in the repository but are not scraped there, so CPU throttling counters (`container_cpu_cfs_throttled_seconds_total`) are not available in-cluster.
- **Capacity.** At 200 req/s, 2 replicas drop iterations; ≥ 3 replicas sustain the load with 0 % errors, 100 % checks and model p95 ≤ 22 ms. The HTTP p95 is not a stable single number on the shared 8-thread workstation (3 replicas gave 16.1 ms and 100.2 ms back-to-back), and the controlled 3-run matrix with warm-up, client CPU and throttling telemetry is not done.
- **Simulator and fairness.** Chargeback labels populate production counters only after `FeedbackMatchingJob` matches them; replaying traffic is not an evaluation. The fairness results below are the D48 post-hoc measurement, not a new independent validation; any remediation must use new data under a pre-registered protocol.

## Limites éthiques et audit d'équité

Le genre et l'âge sont conservés conformément à D18. L'audit compare `F` et `M`
et les âges révolus à la transaction : 0–25, 26–35, 36–45, 46–55, 56–65,
66–120 ans. Les groupes sont figés ; la tranche est stockée sous `age_group`.

Les quatre taux opérationnels sont les fraudes bloquées automatiquement,
les fraudes interceptées (blocage + revue), les légitimes bloqués
automatiquement et le taux de revue. `[1]` bloque, `[0]` approuve ; `[]` et
`[0,1]` vont en revue. Effectifs, fraudes et légitimes sont affichés par groupe.
Une division indéfinie est rendue par `N/A (undefined)` et `null` dans le JSON.

Les IC percentile 95 % utilisent 10 000 rééchantillonnages, seed 42, avec les
mêmes tirages pour les groupes et leurs différences. L'implémentation
multinomiale sur les catégories conjointes reproduit exactement le bootstrap
iid des transactions pour ces quatre taux. Les IC supposent des transactions
indépendantes malgré les transactions répétées d'une même carte : cette
dépendance et la dérive temporelle ne sont pas corrigées.

D48 sur le jeu final est une seconde mesure post hoc, non indépendante. Les
comparaisons sont descriptives, sans verdict binaire d'équité ni retouche
ultérieure du modèle. XGBoost reste provisoire, sans promotion automatique.

<!-- BEGIN FAIRNESS RESULTS -->
**D48 — seconde mesure post hoc, non indépendante.** Run MLflow de publication : `e0adc3e7bee847648199f57a5b15de41`. Alpha = 0,02 ; bootstrap transactionnel : 10 000 tirages, seed 42, IC percentile 95 %.

| Attribut | Groupe | N | Fraudes | Légitimes | Fraudes bloquées [IC 95 %] | Fraudes interceptées [IC 95 %] | Légitimes bloqués [IC 95 %] | Revue [IC 95 %] |
|---|---|---:|---:|---:|---|---|---|---|
| Genre | F | 304 886 | 1164 | 303 722 | 94.42 % [93.04 % ; 95.71 %] | 95.96 % [94.77 % ; 97.08 %] | 1.60 % [1.55 % ; 1.64 %] | 0.84 % [0.80 % ; 0.87 %] |
| Genre | M | 250 833 | 981 | 249 852 | 98.17 % [97.28 % ; 98.95 %] | 98.67 % [97.91 % ; 99.32 %] | 1.06 % [1.02 % ; 1.10 %] | 0.51 % [0.49 % ; 0.54 %] |
| Âge | 0-25 | 54 029 | 220 | 53 809 | 98.64 % [96.86 % ; 100.00 %] | 98.64 % [96.86 % ; 100.00 %] | 1.78 % [1.67 % ; 1.89 %] | 0.79 % [0.71 % ; 0.86 %] |
| Âge | 26-35 | 122 790 | 410 | 122 380 | 94.39 % [92.01 % ; 96.53 %] | 95.12 % [92.88 % ; 97.12 %] | 1.46 % [1.40 % ; 1.53 %] | 0.70 % [0.66 % ; 0.75 %] |
| Âge | 36-45 | 116 926 | 364 | 116 562 | 96.70 % [94.72 % ; 98.37 %] | 97.80 % [96.12 % ; 99.17 %] | 1.34 % [1.28 % ; 1.41 %] | 0.69 % [0.65 % ; 0.74 %] |
| Âge | 46-55 | 109 372 | 424 | 108 948 | 95.28 % [93.23 % ; 97.22 %] | 96.93 % [95.22 % ; 98.47 %] | 1.47 % [1.40 % ; 1.55 %] | 0.75 % [0.70 % ; 0.80 %] |
| Âge | 56-65 | 69 615 | 341 | 69 274 | 95.60 % [93.31 % ; 97.67 %] | 97.07 % [95.15 % ; 98.75 %] | 1.00 % [0.93 % ; 1.08 %] | 0.57 % [0.52 % ; 0.63 %] |
| Âge | 66-120 | 82 987 | 386 | 82 601 | 97.41 % [95.70 % ; 98.90 %] | 98.45 % [97.11 % ; 99.51 %] | 1.08 % [1.01 % ; 1.15 %] | 0.63 % [0.58 % ; 0.68 %] |

Les écarts ci-dessous sont absolus, en points de pourcentage ; IC percentile 95 %, sans correction des comparaisons multiples.

| Attribut | Groupes | Métrique | Écart absolu [IC 95 %] | Réplications valides |
|---|---|---|---|---:|
| Genre | F / M | Fraudes bloquées | 3.75 pp [2.19 pp ; 5.32 pp] | 10000 / 10000 |
| Genre | F / M | Fraudes interceptées | 2.71 pp [1.37 pp ; 4.08 pp] | 10000 / 10000 |
| Genre | F / M | Légitimes bloqués | 0.53 pp [0.47 pp ; 0.59 pp] | 10000 / 10000 |
| Genre | F / M | Revue | 0.32 pp [0.28 pp ; 0.36 pp] | 10000 / 10000 |
| Âge | 0-25 / 26-35 | Fraudes bloquées | 4.25 pp [1.54 pp ; 6.98 pp] | 10000 / 10000 |
| Âge | 0-25 / 26-35 | Fraudes interceptées | 3.51 pp [0.89 pp ; 6.14 pp] | 10000 / 10000 |
| Âge | 0-25 / 26-35 | Légitimes bloqués | 0.31 pp [0.18 pp ; 0.44 pp] | 10000 / 10000 |
| Âge | 0-25 / 26-35 | Revue | 0.08 pp [0.01 pp ; 0.17 pp] | 10000 / 10000 |
| Âge | 0-25 / 36-45 | Fraudes bloquées | 1.93 pp [0.15 pp ; 4.34 pp] | 10000 / 10000 |
| Âge | 0-25 / 36-45 | Fraudes interceptées | 0.83 pp [0.05 pp ; 2.99 pp] | 10000 / 10000 |
| Âge | 0-25 / 36-45 | Légitimes bloqués | 0.43 pp [0.31 pp ; 0.57 pp] | 10000 / 10000 |
| Âge | 0-25 / 36-45 | Revue | 0.10 pp [0.01 pp ; 0.18 pp] | 10000 / 10000 |
| Âge | 0-25 / 46-55 | Fraudes bloquées | 3.35 pp [0.89 pp ; 5.84 pp] | 10000 / 10000 |
| Âge | 0-25 / 46-55 | Fraudes interceptées | 1.70 pp [0.11 pp ; 3.88 pp] | 10000 / 10000 |
| Âge | 0-25 / 46-55 | Légitimes bloqués | 0.30 pp [0.17 pp ; 0.44 pp] | 10000 / 10000 |
| Âge | 0-25 / 46-55 | Revue | 0.04 pp [0.00 pp ; 0.13 pp] | 10000 / 10000 |
| Âge | 0-25 / 56-65 | Fraudes bloquées | 3.04 pp [0.41 pp ; 5.69 pp] | 10000 / 10000 |
| Âge | 0-25 / 56-65 | Fraudes interceptées | 1.57 pp [0.10 pp ; 3.94 pp] | 10000 / 10000 |
| Âge | 0-25 / 56-65 | Légitimes bloqués | 0.77 pp [0.64 pp ; 0.91 pp] | 10000 / 10000 |
| Âge | 0-25 / 56-65 | Revue | 0.22 pp [0.12 pp ; 0.31 pp] | 10000 / 10000 |
| Âge | 0-25 / 66-120 | Fraudes bloquées | 1.23 pp [0.07 pp ; 3.41 pp] | 10000 / 10000 |
| Âge | 0-25 / 66-120 | Fraudes interceptées | 0.19 pp [0.04 pp ; 2.26 pp] | 10000 / 10000 |
| Âge | 0-25 / 66-120 | Légitimes bloqués | 0.70 pp [0.57 pp ; 0.83 pp] | 10000 / 10000 |
| Âge | 0-25 / 66-120 | Revue | 0.16 pp [0.07 pp ; 0.25 pp] | 10000 / 10000 |
| Âge | 26-35 / 36-45 | Fraudes bloquées | 2.31 pp [0.15 pp ; 5.22 pp] | 10000 / 10000 |
| Âge | 26-35 / 36-45 | Fraudes interceptées | 2.68 pp [0.34 pp ; 5.33 pp] | 10000 / 10000 |
| Âge | 26-35 / 36-45 | Légitimes bloqués | 0.12 pp [0.03 pp ; 0.22 pp] | 10000 / 10000 |
| Âge | 26-35 / 36-45 | Revue | 0.01 pp [0.00 pp ; 0.08 pp] | 10000 / 10000 |
| Âge | 26-35 / 46-55 | Fraudes bloquées | 0.89 pp [0.06 pp ; 3.96 pp] | 10000 / 10000 |
| Âge | 26-35 / 46-55 | Fraudes interceptées | 1.81 pp [0.09 pp ; 4.57 pp] | 10000 / 10000 |
| Âge | 26-35 / 46-55 | Légitimes bloqués | 0.01 pp [0.00 pp ; 0.11 pp] | 10000 / 10000 |
| Âge | 26-35 / 46-55 | Revue | 0.04 pp [0.00 pp ; 0.11 pp] | 10000 / 10000 |
| Âge | 26-35 / 56-65 | Fraudes bloquées | 1.21 pp [0.07 pp ; 4.33 pp] | 10000 / 10000 |
| Âge | 26-35 / 56-65 | Fraudes interceptées | 1.95 pp [0.12 pp ; 4.77 pp] | 10000 / 10000 |
| Âge | 26-35 / 56-65 | Légitimes bloqués | 0.46 pp [0.36 pp ; 0.56 pp] | 10000 / 10000 |
| Âge | 26-35 / 56-65 | Revue | 0.13 pp [0.06 pp ; 0.21 pp] | 10000 / 10000 |
| Âge | 26-35 / 66-120 | Fraudes bloquées | 3.02 pp [0.40 pp ; 5.82 pp] | 10000 / 10000 |
| Âge | 26-35 / 66-120 | Fraudes interceptées | 3.32 pp [0.92 pp ; 5.85 pp] | 10000 / 10000 |
| Âge | 26-35 / 66-120 | Légitimes bloqués | 0.38 pp [0.29 pp ; 0.48 pp] | 10000 / 10000 |
| Âge | 26-35 / 66-120 | Revue | 0.07 pp [0.01 pp ; 0.14 pp] | 10000 / 10000 |
| Âge | 36-45 / 46-55 | Fraudes bloquées | 1.42 pp [0.07 pp ; 4.09 pp] | 10000 / 10000 |
| Âge | 36-45 / 46-55 | Fraudes interceptées | 0.87 pp [0.04 pp ; 3.08 pp] | 10000 / 10000 |
| Âge | 36-45 / 46-55 | Légitimes bloqués | 0.13 pp [0.04 pp ; 0.23 pp] | 10000 / 10000 |
| Âge | 36-45 / 46-55 | Revue | 0.06 pp [0.00 pp ; 0.13 pp] | 10000 / 10000 |
| Âge | 36-45 / 56-65 | Fraudes bloquées | 1.10 pp [0.06 pp ; 3.96 pp] | 10000 / 10000 |
| Âge | 36-45 / 56-65 | Fraudes interceptées | 0.73 pp [0.04 pp ; 3.12 pp] | 10000 / 10000 |
| Âge | 36-45 / 56-65 | Légitimes bloqués | 0.34 pp [0.24 pp ; 0.43 pp] | 10000 / 10000 |
| Âge | 36-45 / 56-65 | Revue | 0.12 pp [0.05 pp ; 0.19 pp] | 10000 / 10000 |
| Âge | 36-45 / 66-120 | Fraudes bloquées | 0.71 pp [0.05 pp ; 3.22 pp] | 10000 / 10000 |
| Âge | 36-45 / 66-120 | Fraudes interceptées | 0.64 pp [0.04 pp ; 2.67 pp] | 10000 / 10000 |
| Âge | 36-45 / 66-120 | Légitimes bloqués | 0.26 pp [0.16 pp ; 0.36 pp] | 10000 / 10000 |
| Âge | 36-45 / 66-120 | Revue | 0.06 pp [0.00 pp ; 0.13 pp] | 10000 / 10000 |
| Âge | 46-55 / 56-65 | Fraudes bloquées | 0.32 pp [0.05 pp ; 3.40 pp] | 10000 / 10000 |
| Âge | 46-55 / 56-65 | Fraudes interceptées | 0.13 pp [0.04 pp ; 2.76 pp] | 10000 / 10000 |
| Âge | 46-55 / 56-65 | Légitimes bloqués | 0.47 pp [0.37 pp ; 0.57 pp] | 10000 / 10000 |
| Âge | 46-55 / 56-65 | Revue | 0.18 pp [0.10 pp ; 0.25 pp] | 10000 / 10000 |
| Âge | 46-55 / 66-120 | Fraudes bloquées | 2.13 pp [0.15 pp ; 4.69 pp] | 10000 / 10000 |
| Âge | 46-55 / 66-120 | Fraudes interceptées | 1.51 pp [0.09 pp ; 3.55 pp] | 10000 / 10000 |
| Âge | 46-55 / 66-120 | Légitimes bloqués | 0.39 pp [0.29 pp ; 0.49 pp] | 10000 / 10000 |
| Âge | 46-55 / 66-120 | Revue | 0.12 pp [0.04 pp ; 0.19 pp] | 10000 / 10000 |
| Âge | 56-65 / 66-120 | Fraudes bloquées | 1.81 pp [0.09 pp ; 4.55 pp] | 10000 / 10000 |
| Âge | 56-65 / 66-120 | Fraudes interceptées | 1.38 pp [0.07 pp ; 3.64 pp] | 10000 / 10000 |
| Âge | 56-65 / 66-120 | Légitimes bloqués | 0.08 pp [0.00 pp ; 0.18 pp] | 10000 / 10000 |
| Âge | 56-65 / 66-120 | Revue | 0.06 pp [0.00 pp ; 0.14 pp] | 10000 / 10000 |

Les effectifs de fraudes varient de 220 à 424 selon la tranche d’âge. Une borne d’IC atteint 100 % pour le blocage des 0–25 ans ; un faible effectif ou un IC large ne démontre pas l’absence de disparité. Aucun seuil numérique minimal ni verdict binaire d’équité ne sont fixés. Les métriques indéfinies seraient affichées `N/A (undefined)` ; les valeurs de ce tableau sont définies. Les IC supposent des transactions indépendantes malgré les cartes répétées. Aucune promotion automatique ni retouche du modèle.
<!-- END FAIRNESS RESULTS -->

`evaluate_final_candidate.py` reste le seul lecteur et exécuteur de
l'inférence finale. Il sauvegarde `predictions.csv` avec exactement `label`,
`fraud_probability`, `include_0`, `include_1`, `gender`, `age_group`.
`ml.fairness.audit` consomme directement ce fichier et les artefacts voisins
vérifiés, sans nouvelle inférence ni réutilisation de l'autorisation consommée.
Voir [le protocole](docs/fairness_protocol.md).

```text
python -m ml.fairness.audit --from-predictions <evaluation-dir>/predictions.csv --output-dir <new-external-dir> --model-metadata <candidate-provenance.json> --journal <external-journal.jsonl> --code-revision <current-full-git-hash>
```

La provenance candidat doit fournir `model_sha256`, `model_uri` et
`model_version`. Le run d'évaluation est repris de `mlflow_status.json` et doit
être publié pour une mesure réelle. `--code-revision` est fourni explicitement
pour éviter toute commande Git automatique ; il doit correspondre au code
exécuté. Le manifeste distingue cette révision de celle de l'évaluation.

L'Option B est intégrée par la PR #117 (`bc30b93`) :
`evaluate_final_candidate.py` → artefacts vérifiés #117 → `audit.py` →
`step_evaluate`. Le pipeline consomme le dossier d'évaluation original ;
les sorties fairness restent complémentaires et dans un dossier distinct.
L'audit réutilise `load_verified_final_evaluation` et les empreintes approuvées
centralisées, avec alpha attendu 0.02. Son `--journal` est lu sans modification :
toute entrée D47 d'évaluation est refusée ; un achèvement D48 cohérent est requis.
`manifest_d48.json` ne remplace jamais `artifact_manifest.json` ni l'historique.

L'alignement inclut désormais #120 (`main` : `c5d9881`). Les préconditions
locales restent dans `ml/scripts/d48_preflight.py`. Le module
`ml.scripts.registry_preflight` contrôle uniquement le Registry, avec
`--model-metadata`, `--version` ou `--alias`, et `--tracking-uri` : il ne relit ni la
source finale ni le journal, ne réserve rien et ne prédit rien. `audit.py`
consomme les prédictions et vérifie le journal de complétion sans réutiliser
l'autorisation. Les paramètres Registry sont dans une provenance distincte
du JSON d'autorisation officiel à six champs ; le tag de protocole D44 du
modèle enregistré ne remplace pas le protocole D48 approuvé.
