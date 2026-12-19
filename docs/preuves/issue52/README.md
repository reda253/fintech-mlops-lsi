# Issue #52 — preuves et limites

## Résultats

- Les 16 règles Prometheus du projet ont passé au moins un scénario isolé avec
  `promtool` et des séries fictives ; voir [les tests](../../../monitoring/tests/issue52/README.md).
- `ServiceUnavailable` a été observée Firing pour deux sondes Blackbox alors que
  les services correspondants n'étaient pas présents. Cette observation n'est
  pas une expérience contrôlée complète.
- `MlModelLoadFailureInLogs` a été observée Firing après émission d'un message
  fictif par un pod de test ; l'alerte est ensuite revenue à la normale.
- `JavaOutOfMemoryErrorInLogs` a été observée Firing après envoi d'un log fictif
  directement à Loki, puis est revenue à la normale. Ce test direct ne valide
  pas la collecte par Alloy.
- `KubernetesPodCrashOrNotReady` a été observée Firing pendant l'expérience du
  pod volontairement non prêt ; le nom de l'instance n'est pas visible dans
  la capture et le lien exact avec le pod reste à confirmer.

## Captures

| Fichier | Ce qu'il montre |
|---|---|
| [service-unavailable-instances.png](service-unavailable-instances.png) | Deux instances Firing des sondes |
| [loki-ml-firing.png](loki-ml-firing.png) | Règle Loki ML en Firing après le message fictif |
| [loki-memoire-firing.png](loki-memoire-firing.png) | Règle Loki mémoire en Firing après envoi direct d'un log fictif |
| [loki-retour-normal.png](loki-retour-normal.png) | Retour des deux règles Loki à l'état normal |
| [alerte-pod-firing-instance-a-verifier.png](alerte-pod-firing-instance-a-verifier.png) | Règle pod Firing ; identité de l'instance à confirmer |

Ces captures sont à relire avant publication pour vérifier l'absence de secrets
ou d'informations sensibles. Les tests fictifs et les captures d'état n'établissent
pas la réception de notifications ni l'exécution de toutes les branches.

## À valider avec l'équipe

- Périmètre de « chaque alerte », y compris ou non celles des dépendances.
- Captures Firing des règles restantes si exigées ; disponibilité des services.
- Routage et réception des notifications, si requis par le périmètre.
- Revue de ces résultats, démonstration à l'équipe et clôture de l'issue.
