# Builds et scans des images Python

## Perimetre

Le workflow `.github/workflows/ci.yml` construit les Dockerfiles existants de
`ml-service` et `simulator` a chaque PR et push sur `main`. Chaque image est
etiquetee avec le SHA du commit analyse, puis scannee par Trivy.
Les deux controles sont independants : un echec ne coupe pas l'autre scan.

Comme pour Gateway et Customer, toute vulnerabilite CRITICAL detectee fait
echouer le job, y compris sans correctif disponible (`ignore-unfixed: false`).
Ne pas desactiver le controle pour obtenir une CI verte : examiner le paquet,
la version et le correctif signales dans les logs.

Ces jobs ne publient aucune image, ne deploient rien et ne remplacent pas les
tests applicatifs du workflow `python-ci.yml`. Un build reussi ne prouve pas
que le service demarre ni que son scan est sans vulnerabilite.

## Validation locale

Depuis la racine du depot, en CMD :

```cmd
docker build -t fintech-ml-service:local-test ./ml-service
docker build -t fintech-simulator:local-test ./simulator
```

Les sorties partagees par l'utilisateur confirment la construction reussie des
deux images. Aucun resultat de scan Trivy n'a encore ete fourni pour ces images.

## Validation CI et preuves

Le scan `Security scans` (`trivy fs`) lit les declarations du depot, pas les
images construites. Il signale CVE-2026-53995 (HIGH) tant que
`ml/requirements.txt`, `ml/requirements.lock.txt` et `ml-service/requirements.txt`
declarent MLflow 3.17.x. L'avis GHSA-wqmh-qccw-pqwf ne donne qu'une version
corrigee : **3.18.0** (https://github.com/mlflow/mlflow/releases/tag/v3.18.0).
3.17.2 n'est donc pas un correctif, contrairement a ce que laissait entendre le
premier retour Trivy.

Le depot declare desormais 3.18.0 : `mlflow`, `mlflow-skinny` et
`mlflow-tracing` dans `ml/`, `mlflow-skinny` dans `ml-service/`, les
`PIP_REQUIREMENTS` de l'artefact modele (`ml/src/model/registry.py`) et l'image
serveur `ghcr.io/mlflow/mlflow:v3.18.0-full`. Le fichier verrouille a ete mis a
jour a la main, pas regenere par un resolveur.

Aucune exception de scan, aucun `.trivyignore` et aucun changement de seuil
n'accompagne cette montee. La repetition sur une copie de la base (sauvegarde,
migration, registre, chargement du modele) est decrite dans
`docs/postgres-backup-restore.md`.
### Mise a jour du 4 decembre 2026

L'avis GHSA-wqmh-qccw-pqwf a ete revise le 1er decembre : la version corrigee
est maintenant 3.18.0, et le scan fourni detecte encore CVE-2026-53995 dans
3.17.2. La correction historique ci-dessous ne suffit donc plus.
Une mise a jour vers 3.18.0 a ete preparee et testee, puis retiree a la demande
de l'utilisateur pour conserver 3.17.2. Les exigences ML, le verrou et les images
serveur sont retablis a leur etat precedent. Les corrections frontend restent.
Le controle Trivy conserve ses seuils et reste attendu en echec sur MLflow
3.17.2 : cette PR ne constitue pas une correction complete de la faille MLflow.

Voir [la validation des dependances CI](ci-dependency-refresh.md).
L'avis officiel est disponible dans
[GitHub Advisory Database](https://github.com/advisories/GHSA-wqmh-qccw-pqwf).
Ces changements ne deploient rien : une mise a jour du serveur MLflow doit
encore etre revue avec les responsables ML et precedee d'une sauvegarde.

### Historique de la correction precedente

Le premier retour CI fourni signale CVE-2026-53995 (HIGH) dans
`ml/requirements.txt` : MLflow 3.17.1, version corrigee 3.17.2 selon Trivy.
La dependance MLflow, les trois pins MLflow du fichier verrouille et l'image
MLflow du Compose sont alignes sur 3.17.2. Les autres pins restent inchanges ;
le fichier verrouille n'a pas ete regenere par un resolveur.
La release est disponible : https://github.com/mlflow/mlflow/releases/tag/v3.17.2.
Les tests Python, le nouveau scan et le demarrage de l'image Compose mise a
jour restent a valider. Cette correction ne redemarre aucun service local.

Apres ouverture de la PR, verifier les deux jobs :

- `ML service image build and scan`
- `Simulator image build and scan`

Verifier le build ET le scan de chacun. Conserver le lien de l'execution et son
SHA dans l'issue #38 apres validation. La validation distante reste a effectuer.
Ne pas fermer #38 sur cette seule contribution : les autres images demandees
doivent aussi etre couvertes.
