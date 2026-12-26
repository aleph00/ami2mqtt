# Ami 2021 · Journal CAN du 27 décembre 2026

[English version](ami-can-bms-2026-12-27.en.md) · [Décodage des tensions et vecteurs de test](ami-can-batterie.md) · [Accueil](../README.md)

**Deux résultats à vérifier sur d’autres véhicules.** Dans `0x590`, la date portée par la page `0x91` suit les recharges complètes connues. Dans `0x5C0`, huit voies analogiques permettent de retrouver les indices des sondes les plus froide et chaude publiés par `0x594`.

Analyse hors ligne de captures passives sur une seule Ami. Cinq trajets les 6, 21, 24, 25 et 26 décembre, un relevé à l’arrêt de 23 s le 22 et une capture complémentaire du 29 novembre pour les dates. Toutes les valeurs hexadécimales utilisent B0 à B7, huit octets de données. LE désigne le petit-boutiste. Les unités des limites restent à confirmer. Aucune commande véhicule, aucun seuil de conduite ou de protection à déduire de ces observations.

## 0x590 et 0x582 · Dates, capacité et compteurs

Sur 75 680 trames `0x590` de décembre, B6 distingue les pages. Sur la page `0x91`, interpréter B3 à B5 en BCD (JJ MM AA). Par exemple, `09 03 21 22 12 26 91 00` donne le 22 décembre 2026 pour le second triplet. Contrôler les chiffres BCD et la validité calendaire avant conversion. Une date mémorisée peut précéder la capture.

| Déc. | SOC entre fronts (%) | Ah extrapolés | 0x582 B6 = 0x590/41 B0 | Date 0x91 | 0x43 | 0x44 |
|---|---|---:|---:|---|---:|---:|
| 6 | 73 → 42 | 88,68 | 76 | 05/12/26 | 7834 | 55066 |
| 21 | 62 → 38 | 88,67 | 76 | 20/12/26 | 7897 | 55876 |
| 22 | — | — | 75 | 22/12/26 | 7899 | 55898 |
| 24 | 35 → 19 | 88,75 | 75 | 22/12/26 | 7903 | 55948 |
| 25 | 65 → 37 | 89,00 | 75 | 22/12/26 | 7907 | 55970 |
| 26 | 99 → 51 | 88,77 | 75 | 26/12/26 | 7909 | 56005 |

- **Dernière charge complète, forte présomption.** Les dates concordent avec l’historique confirmé par le propriétaire, y compris le 29/11. La charge partielle avant le trajet du 25 laisse la date du 22 intacte. Aucune capture pendant la charge ne montre l’instant d’écriture. L’origine de l’horloge et son alimentation restent inconnues.
- **Dates fixes.** B0–B2 de `0x91` et B3–B5 de `0x90` évoquent le 9 et le 17 mars 2021. Une [note de préparation à la livraison, §5.1](https://it.scribd.com/document/876611176/AMI-O2-E1AB01QLP0-4-07-01-2021-Nota-Organizzazione-Lancio-Commerciale-Ami-100-Elettrica) mentionne le réglage de la date de garantie avec E4V. L’affectation des dates aux événements reste ouverte. Les pages `0x70–0x76` et `0x80–0x81` sont stables. Aucun lien démontré avec une version logicielle.
- **SOH candidat.** Les 7 362 trames `0x582` et les 1 035 pages `0x41` donnent une valeur unique et identique par session. Elle passe de 76 à 75 entre les 21 et 22, à odomètre inchangé, avec passage de 38 à 100 % de SOC. Une seule transition ne suffit pas à identifier un SOH ou un recalibrage.
- **Échelle apparente du SOC.** Intégrer le courant signé de `0x580` en Ah nets. Retenir la première transition descendante vers chaque entier, entre les bornes du tableau, puis calculer `100 × ΔAh / Δpoints`. La moyenne des cinq extrapolations vaut 88,77 Ah, soit environ 74 % si on la rapporte à 120 Ah. Cette pente ne mesure pas la capacité physique. Elle ne baisse pas avec le champ 76 → 75.
- **Compteurs possibles.** Les colonnes `0x43` et `0x44` donnent LE(B0,B1) sur chaque page. Du 21 au 22, le second augmente de 22 pour 22,25 Ah soutirés. Du 25 au 26, il augmente de 35 pour 28,00 Ah soutirés. Les unités restent inconnues. Ne pas publier de cycles équivalents à partir de ce champ.

## 0x591 · Régénération et limite de décharge présumée

**B0, limite de charge candidate (CCL).** Le 26, la première température minimale de 15 °C apparaît à 85 % de SOC. B0 reste nul encore environ 166 s, puis passe à 20 à 80 % de SOC. La rampe de 20 à 50 démarre à 65 % les 25 et 26. Les 6, 21 et 24, à SOC plus bas, B0 passe de 0 à 50 moins de 0,2 s après le franchissement de 15 °C sur les trames brutes. Les horodatages des lignes CSV associées diffèrent légèrement. Ces observations suggèrent des conditions conjointes de température et de SOC. La valeur 105 existe aussi. Conserver les valeurs brutes.

**LE(B2,B3), limite de décharge candidate (DCL).** Temps depuis le début de la capture. L’origine de chaque séquence est le premier décrément. Vmin est le minimum de `0x593` pendant la seconde précédente. La reprise correspond au premier incrément.

| Déc. | Début (s) | SOC (%) | Vmin (V) | DCL brute | Reprise après (s) |
|---|---:|---:|---:|---|---:|
| 6 | 844,36 | 54 | 2,87 | 192 → 132 | 57,00 |
| 21 | 338,70 | 56 | 3,31 | 264 → 192 | 30,02 |
| 21 | 996,76 | 40 | 3,24 | 264 → 192 | 30,00 |
| 24 | 117,89 | 34 | 3,19 | 264 → 192 | 30,01 |
| 24 | 305,90 | 28 | 3,01 | 264 → 192 | 30,03 |
| 24 | 476,92 | 22 | 2,79 | 264 → 192 | 29,99 |
| 25 | 1293,76 | 38 | 3,39 | 264 → 156 | — |

- Les cinq rampes vers 192 suivent des pas de 6 unités par seconde, atteignent 192 à +11 s puis repartent à +30 s, même si le courant s’est inversé entre-temps. Le 6, les remontées commencent à +57, +120 et +150 s. Le 25, aucune reprise avant la fin de session. Le 26, la valeur reste à 264 malgré une moyenne de près de 220 A sur 10 s.
- Le 24 à 481,17 s, Vmin atteint 2,69 V alors que le champ vaut encore 234. Le courant moyen des 0,5 s précédentes est proche de 200 A. Le champ seul ne permet pas de prévoir une sous-tension ni d’expliquer un STOP. Aucun compteur de 30, 120 ou 150 s confirmé dans `0x5C0`.
- Les paliers 132, 156, 192 et 264 correspondent à 1,1, 1,3, 1,6 et 2,2 C si l’unité est l’ampère et la référence 120 Ah. Aucune preuve que l’algorithme utilise cette base ou ignore le vieillissement. Un seuil unique de Vmin, de courant moyen ou de vitesse d’échauffement ne reproduit pas ces événements.

## 0x5C0 et 0x594 · Huit sondes candidates

`mux = B7 >> 3`, `banque = B3 >> 6`, `X = B2 + 256 × (B3 & 63)`, `Y = (B4 >> 3) + 32 × B5`. Mux en décimal. Ignorer les autres combinaisons pour ce décodage. Horodater chaque canal séparément.

| Banque | 9 X | 10 Y | 10 X | 11 Y |
|---|---|---|---|---|
| 1 | T1 | T2 | T3 | T4 |
| 2 | T5 | T6 | T7 | T8 |

Exemple `38 31 55 57 A0 BA AC 55` → banque 1, mux 10, T2 brute = 5972, T3 brute = 5973. Le signal décroît quand la température augmente. L’emplacement physique des sondes reste inconnu.

Sur 73 385 trames `0x594`, associer à chaque voie son échantillon le plus proche dans la même session, éventuellement futur (analyse hors ligne). Le maximum brut désigne la sonde froide indiquée par B2 dans 72 177 cas (98,4 %). Le minimum brut retrouve la sonde chaude B5 dans 68 196 cas (92,9 %). B0 et B3 donnent les températures entières minimale et maximale présumées. T4 est la plus froide aux sept déclenchements, mais aussi pendant les trajets entiers des 21, 24 et 25.

**[Table d’étalonnage expérimentale](ami-5c0-temperature.csv).** Pour chaque seuil entier, choisir la coupure brute qui minimise les erreurs de classement des deux extrema face à B0 et B3. Interpoler linéairement entre les seuils. Hors table, signaler la valeur hors plage. La résolution numérique voisine de 0,01 °C ne garantit pas la précision physique.

En retirant à tour de rôle un trajet du calibrage puis en comparant la partie entière aux deux valeurs du BMS, 91,6 % des comparaisons concordent. Pour ce test seulement, un ajustement cubique sur les seuils d’apprentissage a prolongé la courbe aux extrémités. Le 6, seul trajet sous 9 °C, la concordance tombe à 85,2 %. La table publiée utilise les cinq trajets.

Le 6, B6 de `0x594` passe de 1 à 2 à 842,30 s quand B0 atteint 10 °C, 2,06 s avant la baisse de DCL. Un seul franchissement observé. Sur 30 s, la moyenne des huit sondes monte de 0,67 à 1,29 °C/min selon le déclenchement. Le 26, elle atteint 0,88 °C/min sans limitation.

Sur 366 927 trames `0x5C0`, chaque répétition de B2–B7 donne les mêmes B0–B1. Un contrôle d’intégrité est plausible. Les mux 16, 18 et 19 présentent douze voies inversement corrélées à la tension pack. Leur fonction reste ouverte.

## Énergie aux bornes de la batterie

| Déc. | km | Soutirés (Wh) | Récupérés (Wh) | Nets (kWh/100 km) |
|---|---:|---:|---:|---:|
| 6 | 12,2 | 1160,1 | 4,4 | 9,47 |
| 21 | 9,4 | 933,9 | 33,5 | 9,58 |
| 24 | 6,8 | 644,9 | 30,4 | 9,04 |
| 25 | 14,4 | 1217,7 | 96,3 | 7,79 |
| 26 | 24,7 | 2067,8 | 112,6 | 7,92 |

Les 25 et 26, les exports omettent respectivement quatre et six intervalles en lacune. La consommation brute baisse aussi. Le relief et les usages diffèrent, ce qui empêche d’isoler l’effet de la température. Le 26, SOC de 100 à 51 %, Vmin de 3,38 V sur G7 et écart maximal de 80 mV.

## Correctif STOP et vérifications à faire

[L’Argus](https://www.largus.fr/actualite-automobile/citroen-ami-2021-premier-bilan-fiabilite-apres-un-an-de-carriere-10740398.html) rapporte une intervention logicielle sur les calculateurs véhicule et batterie pour certaines coupures en roulage sur la production jusqu’au 7 juillet 2021. Ni le contenu du correctif, ni son application à cette voiture, ni un lien avec la DCL ne sont établis. La référence de démarrage F180 du [journal UDS](ami-retro-ingenierie-2026-11-29.md) ne suffit pas à identifier la version applicative du BMS.

Pour contribuer, comparer des captures passives anonymisées d’autres Ami E4V, avec date de dernière charge complète, capacité ou SOH mesurés indépendamment et historique logiciel connu. Vérifier les dates sur plusieurs cycles, les égalités entre sondes, les horodatages et les absences de limitation. Ne pas provoquer de défaut ni publier d’identifiants, de trajets ou de captures brutes.
