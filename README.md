<p align="center"><img src="docs/images/readme/banniere-fintech.png" alt="FinTech MLOps — plateforme de détection de fraude" width="100%"></p>

<p align="center">
  <img src="docs/images/readme/badges/react.png" alt="React">
  <img src="docs/images/readme/badges/typescript.png" alt="TypeScript">
  <img src="docs/images/readme/badges/spring-boot.png" alt="Spring Boot">
  <img src="docs/images/readme/badges/fastapi.png" alt="FastAPI">
  <img src="docs/images/readme/badges/mlflow.png" alt="MLflow">
  <img src="docs/images/readme/badges/kubernetes.png" alt="Kubernetes">
  <img src="docs/images/readme/badges/prometheus.png" alt="Prometheus">
  <img src="docs/images/readme/badges/grafana.png" alt="Grafana">
</p>

# FinTech MLOps

Plateforme de détection et de pilotage du risque de fraude : services métier, analyse ML, interfaces par rôle et observabilité.



## Sommaire

1. [Présentation](#1--présentation)
2. [Architecture](#2--architecture)
3. [Organisation du dépôt](#3--organisation-du-dépôt)
4. [Services et API](#4--services-et-api)
5. [Interface utilisateur](#5--interface-utilisateur)
6. [Machine learning](#6--machine-learning)
7. [MLOps](#7--mlops)
8. [Intégration continue](#8--intégration-continue)
9. [Déploiement et GitOps](#9--déploiement-et-gitops)
10. [Observabilité](#10--observabilité)
11. [Installation et vérifications](#11--installation-et-vérifications)
12. [Tests et qualité](#12--tests-et-qualité)
13. [Sécurité et données](#13--sécurité-et-données)
14. [Limites et bonnes pratiques](#14--limites-et-bonnes-pratiques)
15. [Documentation et contributions](#15--documentation-et-contributions)
16. [Démonstration vidéo](#16--démonstration-vidéo)

---

## 1 · Présentation

**FinTech MLOps** réunit l’analyse de transactions, l’évaluation du risque et le suivi opérationnel dans une architecture de microservices.

| Analyser | Décider | Piloter | Observer |
|---|---|---|---|
| Évaluer les transactions | Approuver, bloquer ou demander une revue | Proposer des vues adaptées aux rôles | Suivre les métriques, journaux et alertes |

Les interfaces Admin et Analyste offrent des parcours distincts. La disponibilité de chaque fonction dépend des services réellement connectés et des autorisations effectives.

---

## 2 · Architecture

![Architecture fonctionnelle cible de la plateforme FinTech](docs/images/readme/architecture-cible-fintech.png)

*Vue cible simplifiée : les liaisons effectivement disponibles dépendent de l’environnement.*

| Couche | Principaux composants |
|---|---|
| **Interface** | React, TypeScript, espaces Admin et Analyste |
| **Entrée API** | API Gateway : routage et sécurité |
| **Métier** | Authentification, clients, transactions, risque, notifications et audit |
| **Intelligence artificielle** | Service ML, expériences et registre MLflow |
| **Données** | PostgreSQL et RabbitMQ selon les services |
| **Exploitation** | Kubernetes, Prometheus, Grafana, Loki et Alloy selon le déploiement |

[Contrats API](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/contracts) · [Documentation d’architecture](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/docs)

---

## 3 · Organisation du dépôt

```text
fintech-mlops-lsi/
├── .github/workflows/     Workflows GitHub Actions
├── configs/               Paramètres et configurations ML
├── contracts/             Contrats API et événements
├── deploy/                Kubernetes, GitOps, overlays et déploiement
├── docs/                  Guides, décisions, rapports et preuves
├── e2e-tests/             Tests de bout en bout
├── frontend/              Application React et tests frontend
├── load-tests/            Scénarios et outils de tests de charge
├── ml/                    Préparation, entraînement et évaluation ML
├── ml-service/            Service de prédiction et API ML
├── monitoring/            Configuration, dashboards et runbooks
├── reports/               Rapports du projet
├── results/               Résultats et analyses
├── services/              Gateway et microservices métier
├── simulator/             Simulateur de transactions
├── docker-compose.yml     Services pour un environnement local
├── Makefile               Commandes et tâches du projet
└── README.md              Présentation et liens de référence
```

Les fichiers `docker-compose.*.yml` complètent certains scénarios locaux. Les jeux de données et les secrets ne doivent pas être ajoutés au dépôt.

---

## 4 · Services et API

| Service | Responsabilité principale |
|---|---|
| **API Gateway** | Point d’entrée, routage et contrôles transverses |
| **Auth** | Authentification, session et identité |
| **Customer** | Gestion des clients |
| **Transaction** | Gestion des transactions |
| **Risk** | Décisions et suivi du risque |
| **Notification** | Notifications et événements associés |
| **Audit** | Traçabilité des actions |
| **ML service** | Prédiction et informations sur le modèle |

Chaque contrat doit être rapproché de l’implémentation effective avant intégration : une route présente dans un contrat ne garantit pas qu’elle est disponible dans le service déployé.

[Liste des contrats](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/contracts) · [Services Java](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/services) · [Service ML](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/ml-service)

---

## 5 · Interface utilisateur

### Tableau de bord Admin

![Tableau de bord Admin en mode démonstration](docs/images/readme/dashboard-admin-demo.png)

*Capture du frontend en mode démonstration : les chiffres et graphiques sont illustratifs.*

### Tableau de bord Analyste

![Tableau de bord Analyste en mode démonstration](docs/images/readme/dashboard-analyste-demo.png)

*Capture du frontend en mode démonstration : les événements et indicateurs sont fictifs.*

### Gestion des clients

![Page Clients en mode démonstration](docs/images/readme/clients-demo.png)

*Capture de la page Clients avec des données simulées.*

### Accès à Grafana

![Page frontend d’accès aux outils Grafana en mode démonstration](docs/images/readme/acces-grafana-demo.png)

*Il s’agit de la page d’accès du frontend, et non d’une capture d’un tableau de bord Grafana. Les liens dépendent de l’environnement.*

---

## 6 · Machine learning

![Étapes du processus d’apprentissage automatique](docs/images/readme/schema-apprentissage.png)

Le jeu de données **Sparkov est synthétique**. Les travaux comparent cinq modèles et retiennent **XGBoost calibré comme candidat provisoire**, avec prédiction conforme et revue humaine pour les situations incertaines.

| Ensemble prédit | Décision |
|---|---|
| `[0]` | Approuver |
| `[1]` | Bloquer |
| `[]` ou `[0, 1]` | Revue humaine |

### Résultats et équité

Le rapport D48 indique, sur 555 719 transactions, une **PR-AUC de 0,8755** et un **taux de revue de 0,69 %**. C’est une deuxième mesure postérieure et non indépendante sur le jeu de test final ; elle ne garantit pas les performances futures.

Le rapport dénombre aussi **7 506 transactions légitimes bloquées** et **60 fraudes approuvées**. L’audit relève des écarts entre groupes : le taux de blocage automatique des fraudes est de **94,42 % pour F** et **98,17 % pour M**, avec les limites méthodologiques précisées par l’équipe.

[Rapport D48](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/d48_results.md) · [Rapport statistique](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/results/stats/stats_report.md) · [Protocole d’équité](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/fairness_protocol.md)

---

## 7 · MLOps

![Cycle du modèle et traçabilité MLflow](docs/images/readme/schema-mlops.png)

| Étape | Fonction |
|---|---|
| **Expérimenter** | Tracer paramètres, métriques et exécutions. |
| **Enregistrer** | Conserver le modèle, sa version et ses artefacts. |
| **Servir** | Exposer les fonctionnalités ML selon la configuration du service. |
| **Contrôler** | Vérifier les critères, la provenance et l’état du modèle. |

Le modèle enregistré et son service sont documentés pour un environnement précis. L’enregistrement, l’approbation et la promotion sont des étapes distinctes.

Le [protocole d'équité](docs/fairness_protocol.md) fixe ces règles. [D52](docs/decisions.md#d52--équité--constat-conservation-du-modèle-surveillance) fixe la conservation sans réglage et la surveillance hors ligne ; elle a été **acceptée le 21 décembre 2026 par P1 (Reda) et P2 (Basma)** avec trois seuils d'alerte : écart M−F de blocage automatique > 5 points, rapport F/M des légitimes bloqués > 1,75, rapport F/M des taux de revue > 2 (surveillance : audit mensuel par P2, tableau de bord par P5 sous réserve de son accord). Aucun seuil binaire d'équité ni effectif minimal n'est approuvé. Toute remédiation devra être développée sur le développement et évaluée sur des **données nouvelles**, sous protocole pré-enregistré ; le test final consommé ne sera pas réutilisé pour la valider.

---

## 8 · Intégration continue

![Vue des contrôles d’intégration continue](docs/images/readme/schema-ci.png)

Les contrôles varient selon le workflow, le déclencheur et le périmètre. Les flèches représentent une lecture générale, pas une chaîne unique imposée à tous les jobs.

| Workflow | Rôle | Déclenchement observé dans le dépôt |
|---|---|---|
| [`ci.yml`](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/.github/workflows/ci.yml) | Contrôles du dépôt, sécurité et images | Push / pull request |
| [`python-ci.yml`](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/.github/workflows/python-ci.yml) | Vérifications Python et smoke ML | Push / pull request |
| [`sonarcloud.yml`](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/.github/workflows/sonarcloud.yml) | Analyse Java SonarCloud | Push / pull request / manuel |
| [`p4-validation.yml`](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/.github/workflows/p4-validation.yml) | Validation P4 et image associée | Pull request ciblée |
| [`publish-images.yml`](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/.github/workflows/publish-images.yml) | Publication encadrée des images | Manuel |
| [`rollback.yml`](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/.github/workflows/rollback.yml) | Préparation contrôlée de reprise | Pull request / événement dédié |

[Voir tous les workflows](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/.github/workflows) · [Preuves de livraison P4](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/p4-final-delivery.md)

---

## 9 · Déploiement et GitOps

![Vue du processus de livraison GitOps](docs/images/readme/schema-gitops.png)

| Outil | Usage dans le projet |
|---|---|
| **Docker Compose** | Préparation d’environnements locaux selon les fichiers et services sélectionnés. |
| **Kubernetes / kind** | Déploiement local ou partagé à partir des ressources du dépôt. |
| **Argo CD** | Configuration GitOps prévue pour la synchronisation. |
| **Reprise** | Préparation d’une proposition de retour arrière protégée, soumise aux validations. |

Le schéma présente le processus GitOps. L’activation et la portée de la synchronisation dépendent de l’environnement. Une proposition de retour arrière n’est pas une récupération entièrement automatique.

[Déploiement Kubernetes](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/kubernetes-apps.md) · [Adoption GitOps](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/team-gitops-adoption.md) · [Limites de validation P4](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/p4-d24-validation-report.md)

---

## 10 · Observabilité

### Métriques et alertes

![Parcours des métriques et des alertes](docs/images/readme/schema-metriques.png)

Prometheus collecte les métriques et évalue les règles ; Grafana permet leur consultation. Alertmanager route les alertes lorsque sa configuration le prévoit.

### Journaux

![Parcours des journaux avec Alloy et Loki](docs/images/readme/schema-journaux.png)

Alloy collecte les journaux configurés, Loki permet leur interrogation et Grafana leur visualisation. Une injection directe dans Loki ne démontre pas que la collecte Alloy fonctionne.

### Alertes et preuves

Les scénarios `promtool` utilisent des séries fictives pour vérifier les règles. Les observations d’alertes en état **Firing** et la réception des notifications sont des vérifications distinctes.

[Dashboards et alertes](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/monitoring-dashboards-alerts.md) · [Runbooks](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/monitoring/runbooks) · [Tests des règles](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/monitoring/tests/issue52)

---

## 11 · Installation et vérifications

`/metrics` is never routed by the gateway. In Docker Compose, Prometheus scrapes it through `monitoring/prometheus.yml`. In Kubernetes, `deploy/k8s/ml-service/servicemonitor.yaml` is prepared but still excluded from `deploy/k8s/ml-service/kustomization.yaml`, and the `monitoring` namespace is empty: no in-cluster Prometheus scrapes it today. The ServiceMonitors in `monitoring/k8s/servicemonitors.yaml` become active only once kube-prometheus-stack is installed.

Git, Node.js et npm pour le frontend ; JDK 21 et Maven Wrapper pour les services Java ; Docker et Docker Compose pour les conteneurs. Kubernetes, `kubectl` et kind sont nécessaires uniquement pour les scénarios Kubernetes.

### Vérifier le frontend

Depuis la racine du dépôt, dans un terminal :

```bash
cd frontend
npm ci
npm run lint
npm run build
npm test
```

Pour lancer le serveur de développement :

```bash
npm run dev
```

Suivre l’adresse affichée dans le terminal. Ces commandes ne raccordent pas automatiquement tous les services ; le frontend peut utiliser le mode démonstration selon sa configuration.

### Contrôler la configuration Docker Compose

Two records are involved and they are not interchangeable: the **registry** says which version carries the `champion` alias, and the **written acceptance** says whether keeping it there is approved. `fraud-detector/1` carries `status=CHAMPION` and the `champion` alias; the alias was moved on 27 November without written agreement. **D52 was accepted in writing on 21 December 2026 by P1 (Reda) and P2 (Basma)** with three alert thresholds (M−F automatic fraud-block gap > 5 pts; F/M blocked-legitimate ratio > 1.75; F/M review-rate ratio > 2) and monthly offline monitoring by P2 (dashboard by P5 subject to her agreement). **D52 does not regularise the `champion` alias**: promotion goes through the pipeline quality gates (#32) and is a separate decision. The [D48 report](docs/d48_results.md) records `registry_smoke=UNVERIFIED` and `promotion_ready=false`. An alias is evidence of what the registry serves, never evidence of an approval.

| Decision | Effect |
|---|---|
| **D44** | α grid `{0.01, 0.02, 0.03, 0.05, 0.10}`, review capacity ≤ 2 %, smallest eligible α. Forced to `0.02` for the frozen candidate |
| **D45** | Non-negligible PR-AUC effect set to **0.01**; selection stays provisional, no automatic promotion |
| **D46** | Internal chronological splits: 50/50 calibrator fit/selection, 50/25/25 conformal fit/α choice/evaluation |
| **D48** | Authorises **one** second post-hoc, non-independent measurement of the frozen D44 candidate (bootstrap CIs and fairness audit missing on 10 November). One `completed` entry consumes it; no rerun under another reason or revision label |

Passing the gates is necessary, not sufficient. Still open before the registry record can be called approved:

- **Fairness acceptance (D52, accepted 21 December 2026).** P1 and P2 accepted the descriptive finding and conservation of the model with three alert thresholds recorded in [D52](docs/decisions.md#d52--équité--constat-conservation-du-modèle-surveillance) (M−F auto-block gap > 5 pts; F/M blocked-legitimate ratio > 1.75; F/M review-rate ratio > 2) and monitoring split (monthly audit P2; dashboard P5 subject to her agreement). No numeric minimum group size and no binary fairness threshold is approved.
- **An explicit decision on `champion`.** Either keep `v1` under its known disparity — the automatic fraud-block rate is 94.42 % for F against 98.17 % for M, a 3.75-point gap, 95 % CI [2.19; 5.32] — or promote the challenger once it has passed the same gates and the same parity checks.
- **One promotion exercised end to end through Git** (D20). The 27 November move was a manual registry operation, so the auto-opened PR, the `git revert` rollback and the post-rollout alias step have not been exercised on `fraud-detector` itself yet.
- **`evaluation_run_id` written at promotion time.** `/api/v1/ml/performance` reads it from the version's tags; it is a tag, not a gate, so a promotion that skips it leaves the endpoint `unavailable` even though the model serves correctly.

The final test set is read by exactly one program (`evaluate_final_candidate.py`), the prediction journal is reserved before the source is opened, and the measurement never promotes anything. Details and the approved protocol fingerprint are in [`docs/decisions.md`](docs/decisions.md) and [`ml/README.md`](ml/README.md).

### 3.8 Verified state

- **Model registry.** `fraud-detector` version `1` — `status=CHAMPION`, alias `champion`, run `f20ac523af6745c1bc1a3bfbbc81d07c`, `evaluation_run_id=cbb1cf0f1ca341b6baa59e73d80df489`, 15 `viz/` artifacts, `source_model_sha256=aa1565ca…`, `alpha=0.02`. Version `2` is `PROVISIONAL` without an alias (run `0f2903fdf8b14452b1ed4751d311c13d`) and version `3` is `PROVISIONAL` with `challenger` (run `0d0cb4391b514f5694a0dfb1fc95bf65`, no `evaluation_run_id`); the three share the same candidate digest, so the challenger differs from the champion by its provenance record, not by its weights.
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
```

Cette commande vérifie la configuration ; elle ne démarre aucun service. Consulter les guides avant tout démarrage : les ports, volumes, services actifs et variables diffèrent selon les scénarios. Ne jamais publier de secrets dans Git ou dans les captures.

### Accéder à Grafana Kubernetes

Après installation et disponibilité du service Grafana :

```bash
kubectl -n monitoring port-forward svc/prometheus-grafana 13001:80
```

Ouvrir `http://localhost:13001` et laisser le terminal ouvert. Si le port est occupé, utiliser un port local libre. L’accès dépend de l’installation effective ; arrêter avec `Ctrl+C`.

[Guide Docker frontend](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/frontend-docker.md) · [Monitoring Kubernetes](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/monitoring-kubernetes.md) · [Monitoring Docker](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/monitoring-docker.md)

---

## 12 · Tests et qualité

| Domaine | Vérifications |
|---|---|
| **Frontend** | Lint, compilation, tests unitaires et tests de parcours. |
| **Services et API** | Tests des contrats, autorisations, persistance et gestion des erreurs. |
| **Machine learning** | Tests du modèle, de ses entrées et de ses résultats, avec traçabilité des évaluations. |
| **Infrastructure** | Vérifications de configuration, sécurité, déploiement et résilience selon le scénario. |
| **Observabilité** | Tests des règles d’alerte, de la collecte et des circuits de notification. |

Les tests isolés, les simulations et les essais sur services réels répondent à des objectifs différents. Leur périmètre et leurs conditions d’exécution sont précisés dans les rapports de référence.

[Tests de bout en bout](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/e2e-tests) · [Tests de charge](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/load-tests/README.md) · [Preuves P4](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/p4-final-delivery.md)

---

## 13 · Sécurité et données

- Les autorisations doivent être contrôlées par les services, et pas uniquement par l’interface.
- Les données Sparkov et les comptes de test sont utilisés dans un contexte synthétique ; ils ne représentent pas des données de production.
- Conserver les identifiants, jetons, webhooks et autres secrets hors du dépôt, des rapports et des captures.
- Les sauvegardes, migrations et volumes persistants nécessitent des procédures adaptées ; un retour arrière d’image n’annule pas une migration de base.
- Les contrôles de sécurité et d’équité demandent une validation adaptée à chaque environnement.

[Contrats de sécurité et API](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/contracts) · [Sauvegarde et restauration PostgreSQL](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/postgres-backup-restore.md)

---

## 14 · Limites et bonnes pratiques

- Les captures illustrent l’interface avec des données de démonstration ; elles ne représentent pas des mesures de production.
- La disponibilité des services, du modèle, des tableaux de bord et des alertes dépend de l’environnement et de sa configuration.
- Les résultats ML sont liés au jeu de données et au protocole documentés ; ils ne garantissent pas les performances sur des données futures.
- Les simulations et les tests isolés ne remplacent pas une validation de bout en bout sur l’environnement cible.
- L’évaluation des biais et la revue humaine sont essentielles à l’interprétation des décisions automatisées.

---

## 15 · Documentation et contributions

| Domaine | Référence |
|---|---|
| Architecture et contrats | [Dossier contracts](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/contracts) · [Documentation](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/docs) |
| Machine learning | [Guide ML](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/ml/README.md) · [Rapport D48](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/d48_results.md) |
| DevOps | [Livraison P4](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/p4-final-delivery.md) · [Workflows](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/.github/workflows) |
| Observabilité | [Runbooks](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/monitoring/runbooks) · [Tests d’alertes](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/monitoring/tests/issue52) |
| Frontend | [Dossier frontend](https://github.com/reda253/fintech-mlops-lsi/tree/14143ab/frontend) · [Guide Docker](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/frontend-docker.md) |

Les contributions Data Science, MLOps, DevOps et Frontend/Observabilité sont détaillées dans le [README technique de référence de l’équipe](README-contributions-equipe.md), conservé dans son intégralité avec ses résultats, protocoles, décisions et limites.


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

- **Governance.** D52 was accepted in writing on 21 December 2026 by P1 (Reda) and P2 (Basma) with three alert thresholds and monthly offline monitoring; no numeric minimum group size and no binary fairness threshold is approved. D52 does not approve the `champion` alias on `fraud-detector/1`, which was moved on 27 November without written agreement; an end-to-end promotion through Git (D20), including a production `git revert` rollback, has not been exercised on `fraud-detector` (only the 21 November smoke rehearsal). The D48 report keeps `registry_smoke=UNVERIFIED` and `promotion_ready=false`.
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

## 16 · Démonstration vidéo

*Emplacement réservé au lien de la démonstration vidéo du projet.*
