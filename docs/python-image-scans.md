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

### Mise a jour du 6 decembre 2026

Le scan fourni detectait CVE-2026-53995 (HIGH) dans MLflow 3.17.2. L'avis
[GHSA-wqmh-qccw-pqwf](https://github.com/advisories/GHSA-wqmh-qccw-pqwf)
indique MLflow 3.18.0 comme version corrigee. Les dependances, verrou et images
MLflow sont mis a niveau vers la version officielle 3.18.0 dans la branche de
travail. Les scans filesystem et images locaux sont sans findings HIGH/CRITICAL.
Voir [la validation des dependances CI](ci-dependency-refresh.md) pour le detail
des tests et leur perimetre. Aucun deploiement distant n'est effectue.

Avant une mise a niveau du serveur partage, sauvegarder la base metadata et le
stockage d'artefacts, repeter la migration sur une restauration, puis executer
`mlflow db upgrade <database-url>` avec MLflow 3.18.0 pendant une maintenance
planifiee. Ne pas tenter de downgrade de la base migree.

### Historique de la correction precedente (remplacee)

Le premier retour CI signalait MLflow 3.17.1, et Trivy indiquait 3.17.2 comme
correctif alors connu. Cette approche historique a ete depassee par la revision
de l'avis : la cible actuelle est l'officiel MLflow 3.18.0, pas 3.17.2. Les
resultats de cette ancienne etape ne sont pas la preuve de validation de la
correction actuelle.

Apres ouverture de la PR, verifier les deux jobs :

- `ML service image build and scan`
- `Simulator image build and scan`

Verifier le build ET le scan de chacun. Conserver le lien de l'execution et son
SHA dans l'issue #38 apres validation. La validation distante reste a effectuer.
Ne pas fermer #38 sur cette seule contribution : les autres images demandees
doivent aussi etre couvertes.
