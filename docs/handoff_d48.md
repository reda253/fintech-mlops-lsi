# Handoff final Data Science — D48

État au **29 novembre 2026**, base `origin/main@9674d84`. Ce document clôt le périmètre technique livré par P2 et attribue les suites encore ouvertes ; il ne vaut pas approbation de déploiement ou de promotion.

> **Mise à jour du 20 décembre 2026 (constat, sans réécrire l'état du 29 novembre).** Depuis cette date : #146 a restauré `/api/v1/ml/performance` (run `7c4ef7e5ee714628867d62cbd8807b37`, PR-AUC 0,8755 [0,8638 ; 0,8867]) et la voie mono-ligne ; #147 épingle la version servie dans Git (D20) et `promote.py` n'écrit plus l'alias `champion` ; #149 a corrigé README §3.7/§3.8 ; #165 a livré `POST /api/v1/risk/feedback` et les compteurs de production (D67). Le point « Exécution de `ml/scripts/verify_reference_100.py` » n'a pas de script dédié (ce fichier n'existe pas) : la parité 100 cas est vérifiée par les tests/contrôles existants et documentée dans README §3.8 (fixture `12657889…`, 0 écart sur la version 3). Le 21 décembre 2026, **D52 a été acceptée par P1 (Reda) et P2 (Basma)** (trois seuils d'alerte et surveillance P2/P5, voir `docs/decisions.md`) ; elle ne régularise pas l'alias `champion`. Le même jour, **l'alias `champion` a été régularisé sur `fraud-detector/1`** par décision séparée de P1 (option a, D68) : retrait puis `register_champion --promote-version 1` avec les gates D48, sans changement de ConfigMap ni rollout (preuves dans `docs/decisions.md`). Le rollback de production n'a jamais été exercé sur `fraud-detector`, et le smoke Registry du rapport D48 reste `UNVERIFIED` (artefact historique non réécrit).

## 1. Périmètre P2 clôturé

| Livraison mergée | Contenu vérifié | SHA de merge |
|---|---|---|
| [#125](https://github.com/reda253/fintech-mlops-lsi/pull/125) | Précontrôle Registry : `ml/scripts/registry_preflight.py` | `058dd682b4bea2f18df8b6e6610d8001251ac26c` |
| [#126](https://github.com/reda253/fintech-mlops-lsi/pull/126) | Audit des prédictions sauvegardées : `ml/fairness/audit.py`, `docs/fairness_protocol.md` et section éthique / tableaux préparés dans `README.md` | `d019e2c5165279d9858e76121685ba1d9872389c` |
| [#130](https://github.com/reda253/fintech-mlops-lsi/pull/130) | Résultats, IC et tableaux D48 publiés dans `docs/d48_results.md` | `1a61ab0f6470dee75faf0fd10440a3c80b04df5e` |
| [#133](https://github.com/reda253/fintech-mlops-lsi/pull/133) | Renumérotation de la reprise en D51 ; documentation de D52 et D53 | `b0a6ef28549cd4f49fe6bc79d7d9ac05bc63e3ff` |
| [#134](https://github.com/reda253/fintech-mlops-lsi/pull/134) | Parité bit-exacte du chemin rapide et fixture de 100 cas ; correctif revu `ab4ea0f` | `0a6f4d6bb28ef7fb35de589fb6b0ed8c209b3408` |

Le correctif de #134 est vérifié localement avec une moyenne de **0,117 ms** pour `transform_one` (p95 **0,185 ms**, 3 000 appels mesurés après échauffement) ; ce n’est pas une mesure de charge du service déployé. La transformation reproduit les opérations du batch dans l’environnement testé ; aucun changement de poids, alpha ou seuil. Les tests locaux du correctif comptaient **564 tests ML passants**.

Paramètres figés : **alpha = 0,02**, **beta = 0,05673917595792371**, **10 000** tirages bootstrap, **seed = 42**, IC percentile **95 %**. Protocole approuvé : `b0bfaf9ba5b9c3b40dc91c52d34281227846fce4d11b24ff6bf9a166550adc24`.

La fixture de #134 est **synthétique, stratifiée, non représentative** : 34 `[0]`, 35 `[1]`, 31 `[]`. Les 100 entrées d’origine sont conservées ; aucune performance ni métrique d’équité ne doit être calculée sur ce jeu de smoke. Son `expected_serving` reflète le chemin corrigé, pas l’ancien service.

**État des décisions.** D49 est préservée pour l’outbox ; D50 concerne le chargement Sparkov ; D51 documente la reprise de D48. D52 était mergée comme **proposition en attente de validation écrite** au 29 novembre ; **elle a été acceptée par P1 (Reda) et P2 (Basma) le 21 décembre 2026** (voir la mise à jour ci-dessus et `docs/decisions.md`) ; D53 décrit une **dérogation future, non implémentée**, sans autoriser une nouvelle lecture du test ni rouvrir D48 terminée.

**État du README.** Sur cette base, `README.md` contient encore « Résultats réels en attente » dans son bloc d’équité. Les tableaux remplis et mergés de référence sont dans `docs/d48_results.md` ; leur présence dans le README n’est pas déclarée acquise par ce handoff.

## 2. Inventaire des artefacts et SHA-256

Les emplacements sont logiques : fichiers privés hors Git et membres de l’archive. Aucun modèle, label, prédiction individuelle ou journal privé n’est ajouté par cette PR. Les octets des fichiers listés ont été hachés en lecture seule ; les 22 entrées de `SHA256SUMS` et les deux manifestes de l’archive sont cohérents.

| Artefact / emplacement logique | Statut | Octets | SHA-256 |
|---|---|---:|---|
| `Candidat D44 / candidate_model.joblib` | Fichier privé local hors Git | 344591 | `aa1565caf7fed3af833a5613fd76416b6489c9a9f31ee8c523d65e5d9113da33` |
| `Référence D44 / results.json` | Fichier privé local hors Git | 9740 | `8471045648d750ade722e9d960fa5f6aa95705cf3bcc01a81d2e5e0be947fbf8` |
| `d48-output-20261122.zip` | Archive privée locale transmise par Omar | 6372202 | `0943a91890aa79c0b95a3b91a370d7876a5cd78e1867f6f86723a0825fdec393` |
| `docs/final_evaluation_protocol.md` | Document suivi ; empreinte vérifiée | 16521 | `b0bfaf9ba5b9c3b40dc91c52d34281227846fce4d11b24ff6bf9a166550adc24` |
| `ml/tests/fixtures/reference_100_synthetic.json` | Fixture synthétique suivie ; empreinte vérifiée | 99420 | `12657889e784394403be0b401b2256248ea2cebb9078b08b52785e25f529c1e2` |
| `export/results/final_metrics.json` | Présent localement dans le ZIP privé | 9938 | `439193bdfed11190255d9c3c4cba6e96c806ba9c42a100123e53dd198c092b26` |
| `export/results/final_report.md` | Présent localement dans le ZIP privé | 9704 | `8af8b0c22405f4e76cee3be300d2e4c217370f54b72361839f84aefdc66c9c18` |
| `export/results/artifact_manifest.json` | Présent localement dans le ZIP privé | 744 | `45f71c632a9d796d7c904dd055c209a2568c715feadfa114850a31cdfdb0d029` |
| `export/results/predictions.csv` | Présent localement dans le ZIP privé | 20204364 | `a2c7ac27403fdb8825ba7db8fe5c7f2d0a90343cf21450b3c6d3256cf77abfdc` |
| `export/results/fairness_groups.csv` | Présent localement dans le ZIP privé | 1360 | `d9f57375886ccf7e639cff8e191c7a25f204ede39c268123b6b86c4aa4f1c3a4` |
| `export/results/bootstrap_intervals.json` | Présent localement dans le ZIP privé | 13261 | `989bb22e10eaa7b67ba1c19a48d49bb894efb64babe574d3ccaba07332ec4497` |
| `export/results/mlflow_status.json` | Présent localement dans le ZIP privé | 164 | `d541a6e653388f7c8e95881dbe0c97ae9bd50d42b51b7a0164c24b3c3d9064cd` |
| `export/results/previous_evaluation/final_metrics.json` | Présent localement dans le ZIP privé | 3778 | `680703c3fbbefc18fe800bad9936b1f8caf3243f70a9090aa7a2fafe82698b14` |
| `export/results/previous_evaluation/final_report.md` | Présent localement dans le ZIP privé | 701 | `52d8e15aafeda414f2221fed4a0c2ab8ffc4c3f5669d84719f6bd129cb7ae6b3` |
| `export/journal/journal.jsonl` | Présent localement dans le ZIP privé | 2542 | `dbe3d2b8de89d851aa5037db6336cce104ad34f74f5a40d4d605b1ce5197053d` |
| `export/fairness_audit/fairness_metrics.json` | Présent localement dans le ZIP privé | 34458 | `3a6cd37dc02b089fed62cd5ee4ee63bf1b5a8bb5ef192e43c77bc0ee094d4f99` |
| `export/fairness_audit/fairness_report.md` | Présent localement dans le ZIP privé | 6953 | `313d85a3381cf9de08dce105a7395b1d8f8288f94c1eed53487c25210bd55a48` |
| `export/fairness_audit/manifest_d48.json` | Présent localement dans le ZIP privé | 2277 | `22a981c827341603e09472441587648345013ccdc6ee700b4f1276106e1e99ec` |
| `export/fairness_audit/figures/gender_auto_block_fraud_rate.png` | Présent localement dans le ZIP privé | 11019 | `14560261cfd8acf8f7a7994c7f660f4868488bde44b8dc79a0d4539e9236d561` |
| `export/fairness_audit/figures/gender_fraud_interception_rate.png` | Présent localement dans le ZIP privé | 11586 | `653bfd6a8aa3afac908280941363a0619417716b413fd729900c03ba470a0612` |
| `export/fairness_audit/figures/gender_auto_block_legitimate_rate.png` | Présent localement dans le ZIP privé | 11136 | `8c66a3e2aafedbf4de72e6416f5140cfad6ca7b42f64bdb25ffce58368e777d2` |
| `export/fairness_audit/figures/gender_review_rate.png` | Présent localement dans le ZIP privé | 10115 | `a94be6ee5ad8dc4c39d89c94234bd8f97b838ce76848355ef430032233289c6d` |
| `export/fairness_audit/figures/age_band_auto_block_fraud_rate.png` | Présent localement dans le ZIP privé | 16582 | `e94605165818dc28bd2d433588859608397e58e36399dc9cbaec441bafc5fe80` |
| `export/fairness_audit/figures/age_band_fraud_interception_rate.png` | Présent localement dans le ZIP privé | 17122 | `f5f76a48f0532f2f23aa1bd48bf3c0755c9ac143c8971034e01ec25c56b3a9e1` |
| `export/fairness_audit/figures/age_band_auto_block_legitimate_rate.png` | Présent localement dans le ZIP privé | 16570 | `37596af51d2a7b494d001d0e05144854e79ce3d52e5eef637e6878806173e26b` |
| `export/fairness_audit/figures/age_band_review_rate.png` | Présent localement dans le ZIP privé | 15534 | `8de4bfb255c1e85f3c010a5dc3c6bdaf6f128256b9e80756a66c76f83f2c97cb` |
| `export/README-D48.txt` | Présent localement dans le ZIP privé | 3763 | `659733c81195ae67154eabaa03baa534ca6e02185cb4406378bdf366b2f1398f` |
| `export/SHA256SUMS` | Présent localement dans le ZIP privé | 2372 | `853ae946a2484f3375cd7cfa3fa1c30f82ee00143250bd6b3d390e4295c773d4` |
| Source finale `fraudTest.csv` | Empreinte approuvée reprise du manifeste ; fichier interdit de réutilisation, non ouvert pour ce handoff | Non relevé | `7e50d0ce13f08b45ed1740127fe56f9c90c8eeec37a11288a372afcc61efe3b3` |

Le candidat correspond au modèle déclaré `fraud-detector/1` ; son hash identifie le joblib D44, pas une preuve à lui seul de l’état actuel de la version Registry ou du runtime embarqué. Les paramètres alpha/beta sont recoupés avec `results.json` local et les métadonnées historiques.

| Référence MLflow | Identifiant | Source et niveau de vérification |
|---|---|---|
| Version Registry D44 | `fraud-detector/1`, run `f20ac523af6745c1bc1a3bfbbc81d07c` | Export et messages d’Omar ; état live non relu ici |
| Publication CLI D48 | `e0adc3e7bee847648199f57a5b15de41` | `mlflow_status.json` et manifeste d’équité archivés |
| Pipeline de référence du 22/11 | `7438630f60fc4ba78460aecdf0410a8d` | `README-D48.txt` archivé |
| Enfant `5_evaluate` du 22/11 | `46b2a92d1ae149ed8afc5e3897ae6d6d` | `README-D48.txt` archivé |
| Enfant `6_quality_gates` du 22/11 | `584ff8d2fe014a24910808e066051797` | `README-D48.txt` archivé |
| Job de republication | `cbb1cf0f1ca341b6baa59e73d80df489` | Message d’Omar ; export détaillé à obtenir ; consommation déclarée du même bundle, pas une nouvelle mesure |

Les exports complets et actuels du Registry et des runs du Job sont **NON PRÉSENTS EN LOCAL — détenus par Omar (P3), à obtenir**. Aucun succès live du smoke de 100 transactions n’est établi ici.

## 3. Mesuré, déduit et non vérifié — parité batch/unitaire

| Statut | Résultat / constat | Source et limite |
|---|---|---|
| Mesuré et archivé | D48 : 555 719 transactions, 2 145 fraudes, 7 506 légitimes auto-bloqués, 2 062 fraudes auto-bloquées, 60 fraudes auto-approuvées | `predictions.csv` sauvegardé, recompté lors du diagnostic précédent ; `final_metrics.json` et `docs/d48_results.md` |
| Déduit des comptages | 7 506 / 2 062 = 3,64:1 ; précision des blocages 2 062 / (7 506 + 2 062) = 21,55 % ; fraudes approuvées 60 / 2 145 = 2,80 % | Calculs descriptifs, pas de nouvelles inférences |
| Mesuré et archivé | Fraudes bloquées automatiquement / couverture fraude : 0,961305 ; IC95 % [0,952957 ; 0,969188], arrondi [0,953 ; 0,969] | `final_metrics.json` et `bootstrap_intervals.json` ; l’IC contient le plancher 0,96 |
| Mesuré localement | Avant correction : 104 changements d’ensemble et de décision sur 50 000 lignes de développement, soit 0,208 % ; IC95 % Clopper–Pearson [0,170 % ; 0,252 %] | Diagnostic du 29/11, seed 42, ancien code de base `154dcb4`, zéro label chargé ; développement, pas une performance, pas une estimation pour D48 |
| Mesuré localement | Parmi ces 104 désaccords, 77 (74,04 %) ont une probabilité batch à moins de 0,002 d’un seuil ; écart maximal 0,322116423, percentile 99 de l’écart 0,000910902 | Seuils effectifs 0,004935831 et 0,009448097 ; même sondage de développement, sans extrapolation à D48 |
| Mesuré localement | Après correction : parité exacte des features et probabilités avant arrondi sur les 100 cas ; 34 `[0]`, 35 `[1]`, 31 `[]` ; trois cas D44 inchangés | Candidat figé chargé avec le code corrigé ; validation locale, pas preuve du runtime actuellement servi |
| Non vérifié | Nombre de décisions D48 qu’aurait changées l’ancien chemin unitaire | NON ESTIMABLE à partir du taux de développement et des seules probabilités D48 ; aucun rejeu du test final |
| Non vérifié | Runtime effectivement chargé, garde de démarrage, smoke 100 du Registry/service et état actuel de l’alias | Responsabilité P3 ; exports et résultats d’exécution attendus |

D48 est une **seconde mesure post hoc, non indépendante**, après la lecture du 10 novembre ; le jeu final est consommé et interdit de réutilisation. Les IC transactionnels supposent l’indépendance malgré les transactions répétées par carte (`cc_num` n’est pas reproduit comme donnée). Les faibles effectifs de fraudes par âge rendent les conclusions fragiles : les 60 écarts d’âge sont exploratoires, sans correction des comparaisons multiples. `gender` et `age` sont des features du modèle ; aucune cause des écarts n’est établie et aucun verdict binaire d’équité n’est déduit.

Les prédictions D48 ont été produites par le chemin batch. Le joblib local restaure les paramètres ajustés et utilise la classe importée ; le packaging MLflow copie ses propres modules runtime. Merger #134 ne remplace donc pas le code déjà embarqué dans `fraud-detector/1`. La garde du service et le re-packaging relèvent d’étapes distinctes, sans nouvelle mesure D48.

## 4. Points ouverts attribués — NON RÉSOLUS

| Point ouvert | Responsable explicite | Éléments attendus avant clôture |
|---|---|---|
| Garde de démarrage `ml-service` sur `fraud-detector/1` | **Omar (P3)** | PR et tests du contrôle de parité / repli batch, puis preuve du comportement chargé ; ne pas confondre correctif du dépôt et correction du runtime Registry |
| Exécution de `ml/scripts/verify_reference_100.py` | **Omar (P3)** | Lecteur compatible `expected_serving`, exécution et résultat publié sur le service corrigé, hash de fixture `12657889…9c1e2`, ensembles et probabilités attendus ; aucun taux de performance sur le jeu stratifié |
| Acceptation écrite datée D52 et surveillance | **Reda (P1), Basma (P2), Hakima (P5)** | **Résolu le 21/12/2026** : D52 acceptée par P1 et P2, trois seuils d'alerte et surveillance P2 (audit mensuel) / P5 (dashboard, sous réserve de son accord) consignés dans `docs/decisions.md`. La surveillance reste hors ligne sur les prédictions sauvegardées. |
| Régularisation de #32 et éventuel re-packaging `fraud-detector/2` | **Reda (P1), Assil, Omar (P3)** | **Alias `champion` régularisé le 21/12/2026 (D68)** : décision écrite de P1 (option a, maintien de la version 1), retrait puis `register_champion --promote-version 1` avec les gates D48, preuves dans `docs/decisions.md` ; aucun re-packaging `fraud-detector/2` retenu. Restent ouverts : la clôture de #32 et l’acceptation du handoff MLOps |
| Export complet du Registry et rattachement des runs | **Omar (P3)** | Tags, alias, provenance du candidat, lien entre mesure et republication ; état annoncé `champion` depuis le 27/11 non vérifié directement dans ce handoff |
| Harmonisation du bloc de résultats du README | **Basma (P2), revue Omar (P3)** | Si nécessaire, reprendre les tableaux déjà mergés de `docs/d48_results.md` ; le marqueur d’attente est encore présent sur la base inspectée |

Les cinq familles de portes CLI comprennent un `registry_smoke: UNVERIFIED` ; les six indicateurs PASS du pipeline ne remplacent pas ce smoke. La non-régression compare D48 à la PR-AUC moyenne CV LogReg de développement 0,36970357094266615, un périmètre différent. La couverture fraude dépasse son plancher de seulement 0,001305. Ces limites restent visibles indépendamment du statut de promotion.

D52 précise que conserver le candidat ne vaut ni approbation de l’alias `champion` existant ni clôture de #32. L’alias `champion` a été régularisé séparément sur la version 1 le 21 décembre 2026 par décision de P1 (option a, D68, voir `docs/decisions.md`) ; #32 reste ouvert. La future évaluation indépendante prévue par D52 utilise des données nouvelles sous protocole pré-enregistré ; aucune remédiation ne sera validée par réutilisation du test final consommé. La dérogation D53 reste hors clôture du périmètre DS et sous responsabilité Omar (P3).
