# CAN batterie de l’Ami 2021 — résultats du 26 décembre 2026

[English version](ami-can-batterie.en.md)

**[Mise à jour du 27 décembre · Huit sondes, limites de courant, dates de recharge complète et SOH candidat](ami-can-bms-2026-12-27.md)**

Complément au [journal de rétro-ingénierie](ami-retro-ingenierie-2026-11-29.md). Quatre captures passives sur une même voiture, logger PC v3 le 6 décembre puis AmiDiag les 21, 24 et 25. Les deux premières captures analysées étaient celles du 6 et du 25. Les relevés du 21 et du 24 ont servi à tester les hypothèses.

**Résultat principal.** Le multiplexage de 0x5C0 permet de suivre six paires de tensions candidates. Conserver 0x593 pour les creux rapides. Dans 0x591, deux champs ressemblent à des limites de courant. Garder leurs valeurs brutes. Aucune de ces interprétations ne constitue une consigne de conduite, un seuil de protection ou une spécification constructeur.

## Repères de décodage

Trames standard à huit octets, indices B0 à B7. LE désigne un mot petit-boutiste. Vérifier la longueur, l'état de la session et la fraîcheur avant toute interprétation. Les fréquences sont celles des enregistrements.

| ID | Champs observés | Interprétation et réserves |
|---|---|---|
| 0x580 | −int16LE(B0,B1) / 10, uint16LE(B2,B3) / 100, B5 | A positifs en décharge, V pack, SOC en %. Environ 10 Hz. B6 change à l’arrêt, fonction inconnue. |
| 0x591 | B0, B1 séparé, uint16LE(B2,B3) | Candidats CCL et DCL. B1 toujours nul, largeur du premier champ indéterminée. |
| 0x593 | uint16LE(B0,B1) × 10 mV, B2 >> 2 | Vmin et indice logique présumés. L’hypothèse « batterie 12 V » du DBC est incompatible avec les mesures sur cette voiture. |
| 0x593 | uint16LE(B3,B4) × 2,5 mV, B5 >> 4 | Vmax et indice logique présumés. Deux bits de poids faible du mot nuls dans les exemples décodés. Vérifier avant de généraliser la conversion. |
| 0x594 | B0 et B3 | Températures extrêmes présumées en °C. Signe à température négative non testé. Conserver aussi B2, B5 et B6 sans leur attribuer de fonction. |
| 0x5C0 | B7 >> 3 et B3 >> 6 | Multiplexeur et banque. 50 Hz au total, environ 1,79 Hz par groupe. |

Exemple de contrôle pour 0x593, `1F 01 30 C4 04 50 20 00` donne G12 à 2 870 mV et G5 à 3 050 mV. Dans les deux premières captures, les variations des tensions extrêmes suivent mieux la tension pack de l’échantillon 0x580 précédent, décalage apparent d’environ 100 ms. Recontrôler avec les horodatages du logger utilisé.

## 0x5C0 — six paires de tensions

Parmi les 14 sous-types observés, seuls les multiplexeurs 0, 2 et 3 sont utilisés ici. La banque et le multiplexeur déterminent la paire. La numérotation logique ne renseigne pas sur la position physique dans le pack.

| Banque | Mux 0 | Mux 2 | Mux 3 |
|---|---|---|---|
| 1 | G1, G2 | G3, G4 | G5, G6 |
| 2 | G7, G8 | G9, G10 | G11, G12 |

```python
def paire_5c0(b):
    """Octets de 0x5C0. Renvoie {groupe: mV} ou None."""
    if len(b) != 8:
        return None
    mux, banque = b[7] >> 3, b[3] >> 6
    if banque not in (1, 2) or mux not in (0, 2, 3):
        return None
    impair = 1 + 6 * (banque - 1) + 2 * (0, 2, 3).index(mux)
    x = b[2] | ((b[3] & 0x3F) << 8)
    y = 8192 + (b[4] >> 3) + (b[5] << 5)
    return {impair: y * 5000 / 16384, impair + 1: x * 5000 / 16384}
```

Vecteur de test observé, `B6 C3 59 A3 90 28 11 1C` donne banque 2, mux 3, G11 ≈ 2 896,1 mV et G12 ≈ 2 761,5 mV. Le pas numérique de 0,305 mV ne garantit pas la précision du capteur. G8 en particulier reste à confirmer par les extrema.

Les 21 et 24, chaque paire revient respectivement 2 044 et 1 243 fois, avec une période médiane de 560 ms. Horodater chaque paire séparément. Éviter la somme des douze dernières valeurs lors des transitoires. Invalider les mesures à la coupure de session.

### Contrôle hors ligne par comparaison avec 0x593

Pour chaque paire, prendre la troisième 0x593 reçue après la 0x5C0, si disponible. Délai médian proche de 245 ms. Lorsque l’indice extrême appartient à la paire, tronquer la tension correspondante au multiple inférieur de 10 mV et tester l’égalité avec 0x593. Cette association empirique dépend de l’ordre des trames et des pertes. Elle est distincte du recalage 0x580/0x593.

| Décembre | Vmin identiques / comparables | Vmax identiques / comparables |
|---|---:|---:|
| 6 | 2 181 / 2 459 | 2 174 / 2 433 |
| 21 | 1 833 / 2 052 | 1 851 / 2 057 |
| 24 | 1 084 / 1 237 | 1 083 / 1 228 |
| 25 | 2 216 / 2 503 | 2 242 / 2 496 |

Sur les paires séparées de plus de 20 mV, le taux de correspondance Vmin passe de 83,1 % à 1,8 % le 21 et de 84,2 % à 0,7 % le 24 si l’on inverse les deux voies. L’affectation est donc bien étayée sur les groupes souvent extrêmes. Les écarts restants imposent de garder les trames brutes pour l’analyse.

## 0x591 — limites candidates de charge et de décharge

Exemple `32 00 08 01 00 00 00 00` donnant B0 = 50 et B2–B3 = 264. La valeur 105 observée en B0 le 25 invalide son utilisation comme simple pourcentage borné à 100. Conserver notamment les valeurs supérieures à 100 lors du retraitement des logs.

| Décembre | SOC au premier passage de B0 de 0 à 50 | B0 de 0x594 | Délai entre première lecture de 15 et passage à 50 |
|---|---:|---:|---:|
| 6 | 43 % | 15 | 180 ms |
| 21 | 45 % | 15 | 170 ms |
| 24 | 29 % | 15 | 138 ms |

Ce résultat appuie une condition thermique d’autorisation de récupération. Le 25, la batterie démarre à 21/23 °C et B0 prend successivement les paliers 20, 50, 105 avec des rampes. D’autres conditions restent possibles. Aucune charge secteur instrumentée dans cette série.

Les 21 et 24, cinq séquences suivent le même profil. À t = 0, premier pas de 264 à 258. Décroissance de 6 unités par seconde jusqu’à 192 à t = 11 s. Premier pas de remontée à t = 30 s, retour à 264 à t = 41 s. Le 6, la descente de 192 à 132 coïncide avec une baisse du courant moyen de 166 à 110 A. Le 25, une descente de 264 à 156 se poursuit pendant une décélération.

Ni l’échelle en ampères ni le calculateur émetteur ne sont établis. Le 21, 298 A mesurés pour 264 en B2–B3. Le 24, −69,1 A pour 50 en B0. Les oscillations apparentes proches de 3 Hz le 6 surviennent aussi à B2–B3 constant. L’échantillonnage à 10 Hz laisse possible un repliement spectral. Aucune preuve d’instabilité de régulation.

## Ce que les mesures permettent de conclure

| Décembre | SOC initial → final | Températures initiales présumées | Minimum pack | Minimum 0x593 |
|---|---|---|---:|---:|
| 6 | 74 → 42 % | 3 / 4 °C | 35,78 V | 2,87 V |
| 21 | 63 → 38 % | 10 / 11 °C | 38,80 V | 3,19 V |
| 24 | 36 → 19 % | 12 / 12 °C | 33,88 V | 2,69 V |
| 25 | 66 → 37 % | 21 / 23 °C | 40,86 V | 3,36 V |

Les minima de colonnes ne sont pas nécessairement simultanés. Le 24, les 78 lectures sous 2,87 V désignent toutes G12. Les 34,7 V enregistrés lors d’un défaut STOP antérieur ne définissent pas un seuil de coupure.

- Le 6, sur quatre tranches de 10 s à partir de t = 806 s, l’écart médian G11 − G12 passe de 38 à 56, 79 puis 108 mV malgré un courant moyen voisin de 170 A. Le 24, il atteint 140 mV puis revient près de zéro lors d’une inversion du courant. Une composante dynamique est plausible. Ce dernier épisode ne mesure pas une relaxation à vide.
- Le 25, G7 est systématiquement minimum au-dessus de 100 A sur les échantillons associés du CSV initial. G12 reste en retrait de G11. Une seule lecture des extrema masque donc une partie des différences entre groupes.
- Le 25, les 28 intervalles complets entre premiers franchissements descendants du SOC donnent environ 0,890 Ah par point. La référence apparente de 89 Ah ne mesure ni la capacité physique totale ni le SOH. Celui-ci reste inconnu.

## Points ouverts pour AmiDiag et le logger PC

1. Conserver les signaux expérimentaux séparés des mesures validées. Prévoir des tests hors ligne des vecteurs ci-dessus, des banques inconnues, des trames manquantes et de la fin de session. Vérifier le traitement de 105 dans les anciens exports.
2. En fin de trajet, B6 de 0x580 change et les deux champs de 0x591 retombent à zéro. Le Vgate répond encore aux commandes locales après disparition des messages filtrés. Cela renseigne sur la coupure du contact, pas sur la recharge secteur.
3. La remontée des données en charge reste à vérifier. Les captures Android étudiées et le logger v3 par défaut filtrent sur 5XX. Distinguer alimentation, liaison Bluetooth, réponse locale de l’adaptateur et trafic disponible. Si une écoute plus large est envisagée, conserver les exigences de passivité du [projet](../AGENTS.md). Aucune émission sur le véhicule. Ne pas déduire un second bus ou l’arrêt du BMS d’un silence sur 5XX.
4. Privilégier les enregistrements existants et la recharge normale. Ne pas chercher à reproduire le STOP. Conserver les données de trajet, identifiants et paramètres privés hors Git.
