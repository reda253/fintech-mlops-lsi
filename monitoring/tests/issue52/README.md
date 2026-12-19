# Issue #52 — tests isolés des règles Prometheus

Ces 16 fichiers de scénarios utilisent des séries fictives pour couvrir au moins
un cas de chacune des 16 règles Prometheus propres au projet. Deux scénarios
couvrent des branches distinctes de `ServiceUnavailable` ; un autre contient
les règles de latence gateway et de pod. La couverture de toutes les branches,
des recording rules et des cas limites n'est pas affirmée.

Depuis la racine du dépôt, avec Python et Docker Desktop :

```sh
python monitoring/tests/issue52/executer_tests.py
```

Le script vérifie d'abord que les règles copiées correspondent au fichier
`monitoring/k8s/prometheus-rules.yaml`, puis lance `promtool 3.5.0` dans des
conteneurs sans réseau et avec un montage en lecture seule. L'image Docker doit
déjà être disponible ou téléchargeable par Docker avant le lancement. Aucun
pod Kubernetes n'est créé. Arrêt à la première erreur. Sous Linux, pour utiliser
un binaire local de cette version :

```sh
python monitoring/tests/issue52/executer_tests.py --promtool /chemin/vers/promtool
```

Un résultat positif ne vérifie ni les règles réellement chargées dans le cluster,
ni les métriques de production, ni les notifications. Les séries p95, de taux
et de couverture peuvent être fournies directement, sans tester leur calcul.
Les alertes Loki utilisent LogQL et ne sont pas testées par ces scénarios.
