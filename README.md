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

[Guide ML](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/ml/README.md) · [Décisions techniques](https://github.com/reda253/fintech-mlops-lsi/blob/14143ab/docs/decisions.md)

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

### Prérequis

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

Depuis la racine du dépôt :

```bash
docker compose config --quiet
```

Cette commande vérifie la configuration ; elle ne démarre aucun service. Consulter les guides avant tout démarrage : les ports, volumes, services actifs et variables diffèrent selon les scénarios. Ne jamais publier de secrets dans Git ou dans les captures.

### Démarrer la plateforme locale (Docker Compose)

Le guide [`docs/local-platform.md`](docs/local-platform.md) décrit le lancement local : PostgreSQL, RabbitMQ, `ml-service` en mode `mock`, les services Spring Boot et le frontend Nginx (`http://127.0.0.1:8087`, qui relaie `/api/v1/...` vers la Gateway).

Prérequis : Docker Compose 2.24.4 ou plus, Python 3.10 ou plus, OpenSSL, 6 Go de RAM libre et les fichiers Sparkov `fraudTrain.csv` et `fraudTest.csv`, conservés hors Git (`SPARKOV_DATA_DIR`).

```bash
python -B deploy/bootstrap/local_platform.py up
python -B deploy/bootstrap/local_platform.py ps
python -B deploy/bootstrap/local_platform.py stop   # conserve les volumes  
```

#### Validation locale du 23/12/2026

Réalisée sur le commit `c3a9ed62`, avant l’intégration des PR `#172` et `#177`, dans un projet Compose isolé (`fintech-val`, PostgreSQL exposé sur le port `5433` par une surcharge locale non versionnée).

| Vérification | Résultat observé |
|---|---|
| Démarrage | 11 conteneurs `healthy`, 999 clients chargés |
| Accès | `/healthz` = `200` ; `/api/v1/customers` sans jeton = `401` |
| Montants 100, 300 et 900 | `APPROUVEE`, `EN_REVUE`, `BLOQUEE` |
| Audit et notifications | Événements d’audit et notifications reçus ; flux SSE ouvert (`200`) |
| Revue humaine | Dossier créé (`OUVERTE`) ; la décision de l’analyste reste à valider |
| `ml-service` arrêté | Aucune approbation automatique (`EN_ATTENTE`), puis réévaluation automatique en `REVUE` au redémarrage |
| Arrêt puis redémarrage | Données conservées |

#### Reste à valider

- Rejouer le parcours sur la version actuelle de `main`, décision de revue comprise.
- Sur `kind` : image E2E, ressources `p4-e2e-*`, Job `PostSync` et transaction `EN_REVUE` pour le modèle réel (en attente d’Omar).
- Campagne de charge et de pannes (`C1` à `C9`, trois répétitions), avec métriques et vidéos.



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


---

## 16 · Démonstration vidéo

*Emplacement réservé au lien de la démonstration vidéo du projet.*
