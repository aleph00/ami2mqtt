# Citroën Ami — Rétro-ingénierie CAN et UDS

[English version](ami-retro-ingenierie-2026-11-29.en.md)

> **Mise à jour du 26 décembre 2026.** Voir les [résultats sur quatre captures](ami-can-batterie.md) pour 0x591, 0x593, 0x594 et 0x5C0. Ils révisent les hypothèses initiales des sections 4 et 11. Le logger v3 a depuis été utilisé sur le relevé du 6 décembre.

Session du 29 novembre 2026 — Ami 2021. Projet Ami2MQTT.
Synthèse enrichie du compte rendu initial. Les mesures sont empiriques ; les hypothèses ne constituent pas une spécification constructeur.

## 1. Environnement

- Vgate iCar Pro 2S Bluetooth, compatible ELM327.
- Mageia Linux, /dev/rfcomm0, 38400 bauds, PySerial 3.5.
- Minicom : `sudo minicom -D /dev/rfcomm0 -b 38400 -8 -o -C ami-can.log`.
- Désactiver les contrôles de flux matériel et logiciel.
- CAN 11 bits, 500 kbit/s (ATSP6).
- Diagnostic UDS à l'arrêt, contact mis, hors READY ; acquisition passive également réalisée en roulage.

## 2. Diagnostic UDS

| Requête CAN | Réponse CAN | DTC |
|---|---|---:|
| 752 | 652 | 6 |
| 7E7 | 7EF | 9 |

Les couples 7E0/7E8 à 7E6/7EE ne répondent pas à 1901FF. Identité fonctionnelle des calculateurs non confirmée.

Configuration ELM :

```text
ATE0
ATL1
ATS1
ATH1
ATSP6
ATSH752
ATCRA652
ATFCSH752
ATFCSD300000
ATFCSM1
ATCFC1
ATCAF1
```

Pour le second calculateur remplacer 752 par 7E7 et 652 par 7EF.

| Requête | Résultat |
|---|---|
| 1901FF | Nombre de DTC, OK sur les deux |
| 1902FF | Liste des DTC, OK sur les deux |
| 1904xxxxxxFF | Snapshot sur 752 ; réponse sans snapshot pour P061A-97 sur 7E7 |
| 22xxxx | Lecture DID |
| 1903 | Non supporté sur 752 |
| 1906xxxxxxFF | Non supporté sur 752 |

7E7 peut renvoyer 7F 19 78 (Response Pending) avant la réponse positive.

Identification 7E7 : F180 = 01 suivi de V04.07.02_RC01 ; F188 = SVA-PSA-O2CVC3. F18C accessible (identifiant non reproduit). F181, F187, F189, F191, F194, F197, D400, D40F, D411 et D420 : NRC 31.

## 3. DID du calculateur 752

Big endian. Décodages empiriques corroborés par CAN et tableau de bord.

| DID | Paramètre | Décodage |
|---|---|---|
| D400 | Tension auxiliaire | UINT16 × 0,1 V |
| D40F | SOC traction | UINT16 × 0,1 % |
| D411 | Tension traction | UINT16 × 0,1 V |
| D420 | Courant traction | (UINT16 − 32768) × 0,1 A |
| DBA2 | Kilométrage | UINT32 × 0,1 km |

D420 positif en décharge. Point physique exact de mesure de tension inconnu.

| DID non décodé | Longueur | Dernière valeur brute |
|---|---:|---|
| D401 | 1 | 00 |
| D402 | 1 | FC |
| D403 | 1 | 01 |
| D404 | 1 | 00 |
| D405 | 1 | 02 |
| D406 | 1 | 00 |
| D407 | 1 | 00 |
| D408 | 1 | 01 |
| D409 | 1 | 04 |
| D40A | 1 | 02 |
| D40B | 2 | 0027 |
| D40C | 2 | 0013 |
| D40D | 2 | 01F3 |
| D41C | 2 | 3FFF |
| D41D | 2 | 3FFF |
| D41E | 2 | 7FFF |

D40B/C fortement corrélés dans les snapshots ; D40D constant à 499.
Scan D400–D489 : 138 requêtes, 20 réponses positives, 118 NRC 31. D48A–D4FF non testés. Les DID accessibles étaient déjà présents dans les snapshots.

Sur 752, 1904xxxxxxFF renvoie des snapshots de 84 octets, record 01, 21 DID (0x15), dont DBA2. Statut 0x28 : confirmé et échec depuis effacement ; 0x20 : échec depuis effacement. Aucun bit de défaut actuellement actif dans ces deux statuts.

## 4. CAN cyclique

### 0x580 — Télémétrie énergétique (validée)

Période ~100 ms. Exemple : `580 F3 FF 51 13 0A 63 13 00`.

| Octets (base 0) | Type | Décodage |
|---|---|---|
| 0–1 | INT16 LE | × 0,1 A, négatif en décharge |
| 2–3 | UINT16 LE | × 0,01 V |
| 4 | Inconnu | Température possible, non validée |
| 5 | UINT8 | SOC en % |
| 6–7 | Inconnu | À déterminer |

Exemple : −1,3 A, 49,45 V, SOC 99 %. Signe inverse de D420. Le DBC externe comporte un offset de courant qui ne correspond pas au décodage signé empirique ; ne pas le reprendre tel quel.

### 0x581 — Odomètre et vitesse

Période ~1 s. DBC : octets 4–6 UINT24 LE × 0,1 km ; octet 7 UINT8 en km/h. Décodage utilisé dans le logger v2 ; cohérent avec DBA2. Le DBC encode les identifiants avec un marqueur extended alors que les captures utilisent des ID 11 bits.

### 0x582 — Chargeur

Octets 0–1 UINT16 LE, temps restant selon le DBC. Unité non documentée dans ce fichier ; 0xFFFF observé hors charge, interprétation à confirmer. Ne pas considérer les secondes du logger v3 comme validées.

### 0x593 — Tension de cellule candidate

Exemple : `593 9A 01 10 68 06 A0 20 00`.
Octets 0–1 UINT16 LE × 0,01 V : 4,10 V. Valeurs statiques observées 4,09–4,10 V ; tension moyenne du pack 49,45/12 = 4,121 V.

Le DBC disponible nomme pourtant ce signal BMS_12V_Batt_Voltage, facteur 1. Une piste documentaire ultérieure suggère une tension de cellule : [discussion GoingElectric](https://www.goingelectric.de/forum/viewtopic.php?lang=en&t=95018) (à revalider dans le texte original). Ni la nature du signal ni son caractère minimum ne sont démontrés. Ne pas publier ce signal sous un nom MQTT définitif de tension minimale. B5 varie également (90/A0/B0/C0). Pas de trames 593 dans l'essai routier filtré 58X.

### 0x594 — Températures candidates

Exemple : `594 0B 00 05 0C 00 08 02 00`.
DBC : UINT16 LE aux octets 0–1 et 3–4, facteur 1. Valeurs 11 et 12, compatibles avec des °C ambiants ; signe, offset et emplacement des sondes à confirmer.

### Inventaire des 28 identifiants

| Période indicative | ID hex |
|---|---|
| 10 ms | 012, 024, 03C, 050, 05A, 05E, 060, 715 |
| 20 ms | 5C0 |
| 100 ms | 1B0, 580, 586, 589, 58A, 58B, 703, 710–714 |
| 400 ms | 4E2 |
| 1 s | 581, 582 |
| Variable | 590–594 |

Le fichier cumule des phases filtrées. 590 : 22 sous-types distingués par B6. Exemples anonymisés : 06 05 00 56 34 45 10 00 ; 00 00 00 17 03 21 90 00. Dates BCD et identification possibles, non validées. 591 : pourcentage chargeur candidat, non documenté dans le DBC. 592 : non décodé.

### Écoute passive

```text
ATCAF0
ATCFC0
ATCSM1
ATCRA580
ATMA
```

Arrêter ATMA par un caractère. ATCRA59X fonctionne sur le Vgate ; ATCRA5XX prévu dans v3, à tester. Vérifier la prise en charge effective du mode silencieux. Pour retirer le filtrage : ATCRA, ATCF000, ATCM000. Ne pas confondre écoute sans requête applicative et absence d'émission physique (ACK CAN).

## 5. Essais énergétiques

Première comparaison chauffage : 49,45 V / 1,3 A contre 48,96 V / 17 A ; surcroît ~768 W ; résistance apparente ~31 mΩ (trames non simultanées).

Essai statique enregistré : 182,8 s, 1828 échantillons, SOC 97 %, deux cycles chauffage. Moyennes sans chauffage ~65–67 W, avec ~873 W. Résistance apparente estimée ~19 mΩ à court terme et ~25 mΩ après stabilisation.

Essai routier filtré 58X : bilan issu de l'analyse de session, 15026 échantillons, SOC 97→72 %, énergie nette 995 Wh, courant maximal 226,7 A, tension minimale 41,51 V. Distance décodée 12,1 km, consommation ~8,22 kWh/100 km à la batterie. Résistance apparente estimée 19–23 mΩ sur cette plage de SOC. Capacité énergétique extrapolée ~3,99 kWh à partir des transitions de SOC ; ce n'est pas un SOH mesuré. Les résultats routiers sont à reproduire à partir des fichiers CSV originaux avant utilisation comme référence métrologique.

Un snapshot d'incident à SOC 44 % indique 34,7 V et 205,7 A. Hypothèses : déséquilibre, groupe de cellules faible, connexion résistive, mesure erronée. Pas de diagnostic établi. Ne pas provoquer volontairement un défaut STOP en roulant.

## 6. Recherche BMS

Pistes : fabricant E4V, chimie NMC sur les premières Ami, 12 groupes série, capacité annoncée 120 Ah. Architecture parallèle contradictoire (2P ou 3P selon les sources évoquées) ; à confirmer sur la version étudiée. Ne pas transposer les données aux variantes LFP récentes.

- [GoingElectric, discussion de rétro-ingénierie](https://www.goingelectric.de/forum/viewtopic.php?lang=en&t=95018)
- [Stwoowts — Citroen-Ami-Opel-Rocks-e-OBD](https://github.com/stwoowts/Citroen-Ami-Opel-Rocks-e-OBD)
- [AMI-Display](https://github.com/flrahe/AMI-Display)
- E4VDiag : nom d'un outil de diagnostic spécifique rapporté dans les recherches ; accès et protocole non établis.

Ces pistes externes sont à vérifier ; aucun document constructeur sur l'algorithme d'équilibrage n'a été obtenu. Une coupure secteur peu après la fin de charge pourrait interrompre l'équilibrage si le BMS dépend de la présence secteur. Hypothèse non démontrée. Observer les fins de charge sous surveillance et comparer les tensions cellulaires avant/après si disponibles.

## 7. Outils et architecture

Fichiers locaux de la session (non publiés ici) : ami-can.log, ami-uds-scan.py/json, ami-did-scan.py/json, essai-chauffage-01.csv/log, essai-roulage-02.zip, ami-can-logger.py, ami-can-logger-v2.py, ami-can-logger-v3.py.

v1 : 580, énergie ; v2 : 581, vitesse et distance ; v3 : filtre 5XX, Ah, signaux candidats 582/591/593/594 et données brutes. CSV cadencé par 580. v3 non validée sur véhicule. Fermer Minicom avant usage.

Architecture envisagée : ESP32 double CAN (Waveshare ESP32-S3-CAN-2CH candidate), stockage local, MQTT au retour Wi-Fi. [Documentation carte](https://docs.waveshare.com/ESP32-S3-CAN-2CH). Vérifier disponibilité des GPIO pour SD, alimentation automobile, terminaison désactivée, mode listen-only des deux contrôleurs. Horodatage commun à prévoir.

Des réseaux secondaires sur les paires OBD 3/8 et 10/11 ont été rapportés ; brochage, polarité, débit et type électrique non confirmés. Ne pas raccorder avant vérification constructeur. Le Vgate n'a pas de multiplexeur logiciel confirmé ; adaptateur physique envisageable uniquement après validation. Ne jamais relier les bus entre eux.

## 8. Suite des travaux

- [x] Accès CAN, SOC, courant, tension.
- [x] Lecture UDS DTC et snapshots ; automatisation des scans Linux.
- [ ] Valider v3 et la capture 5XX à l'arrêt.
- [ ] Identifier les signaux 593/594 par corrélation et documentation.
- [ ] Obtenir tensions individuelles/min/max, températures et SOH.
- [ ] Identifier formellement les calculateurs et les réseaux secondaires.
- [ ] Caractériser capacité en Ah et résistance apparente selon SOC/température.
- [ ] Valider architecture double CAN et stockage.
- [ ] Intégrer uniquement les décodages validés dans Ami2MQTT.

Diagnostic UDS en lecture seule, véhicule immobilisé. Ne pas effacer les DTC. Ne pas reproduire le STOP sur route. Les captures brutes et identifiants personnels restent locaux.

## 9. Hardware — interface autonome double CAN

### Architecture proposée

Carte candidate : [Waveshare ESP32-S3-CAN-2CH](https://docs.waveshare.com/ESP32-S3-CAN-2CH). Elle regroupe un ESP32-S3, deux interfaces CAN (TWAI natif et contrôleur SPI externe), une alimentation annoncée 7–36 V, un RTC et des interfaces Wi-Fi/Bluetooth/USB. Vérifier la révision exacte, l'isolation des interfaces et les GPIO disponibles avant achat. Le choix n'est pas encore validé sur véhicule.

- CAN 1 : réseau OBD principal, broches 6/14.
- CAN 2 : réseau secondaire, paire et polarité à confirmer sur schéma constructeur.
- Alimentation : OBD 16 (+12 V) envisagée initialement pour prototype uniquement ; pour le montage définitif, +APC exclusivement et batterie interne (voir §10).
- Stockage local : microSD SPI, si les GPIO et le partage du bus SPI le permettent.
- Horodatage commun monotone des deux flux, RTC pour la date absolue.
- Transfert USB vers PC Linux pour les essais, puis synchronisation MQTT sur Wi-Fi domestique.

### Liste de courses (solution intégrée)

| Quantité | Composant | Remarque |
|---:|---|---|
| 1 | Waveshare ESP32-S3-CAN-2CH | Carte double CAN candidate, alimentation intégrée |
| 1 | Câble OBD2 mâle 16 broches, fils accessibles | Vérifier que toutes les broches utiles sont réellement câblées |
| 1 | Module microSD SPI compatible logique 3,3 V | Sous réserve de GPIO disponibles ; vérifier le schéma de la carte |
| 1 | microSD High Endurance 16 ou 32 Go | Journalisation répétée |
| 1 | Porte-fusible et fusible 1 A | Près de la prise d'alimentation ; calibre à confirmer selon consommation et câblage |
| 1 | Interrupteur d'alimentation | Coupure physique à l'arrêt |
| 1 lot | Borniers, fils, gaine et fixation | Montage isolé et protégé mécaniquement |

Un convertisseur DC/DC séparé n'est pas nécessaire pour le prototype si l'entrée intégrée convient ; une protection automobile supplémentaire peut être nécessaire pour une installation permanente.

### Variante à modules séparés

| Quantité | Composant |
|---:|---|
| 1 | ESP32 DevKit |
| 1 | Transceiver CAN compatible 3,3 V (SN65HVD230 pour prototype) |
| 1 | MCP2515 avec transceiver et interface SPI compatibles 3,3 V |
| 1 | DC/DC 12 V vers 5 V protégé |
| 1 | Module microSD SPI et carte |
| 1 | Câble OBD, fusible, interrupteur et accessoires |

Budget indicatif initial de cette variante : 35–55 €, hors livraison. Pas de prix vérifié pour la carte intégrée.

### Contraintes de sécurité et validation

- Désactiver les terminaisons 120 Ω embarquées : raccordement en dérivation sur bus existants.
- Ne jamais relier les deux réseaux CAN entre eux ; vérifier type électrique, débit, brochage et polarité du réseau secondaire avant raccordement.
- Configurer les deux contrôleurs en listen-only dès l'initialisation ; vérifier aussi l'absence d'émission pendant le démarrage et les resets. Préférer une inhibition matérielle TX si disponible.
- Vérifier protection contre inversion de polarité, transitoires automobiles, sous-tension et consommation au repos. Une TVS ou une plage 7–36 V ne garantit pas une qualification automobile.
- Valider sur banc puis à l'arrêt : débit soutenu, pertes de trames, horodatage, écriture SD, coupure d'alimentation et reprise des fichiers.
- Pour une installation permanente, prévoir une coupure basse tension et une stratégie de veille afin de préserver la batterie auxiliaire.

### Évolutions possibles

Acquisition binaire exhaustive avec numéro de bus, identifiant, DLC, données et horodatage ; compteurs de pertes ; tampon circulaire de type flight recorder ; sauvegarde sur événement ; décodage hors ligne ; publication MQTT des seuls signaux validés. Aucun firmware ni montage double CAN n'est encore validé.

## 10. Évolution envisagée — alimentation autonome (+APC), 04/12/2026

À étudier ultérieurement, après le diagnostic STOP. Cette exigence remplace l'alimentation permanente par OBD 16 proposée au §9 pour le montage définitif.

- Alimentation véhicule exclusivement sur + après contact, protégée par fusible et DC/DC adapté aux transitoires automobiles ; aucune consommation sur le +12 V permanent ni réinjection vers le véhicule.
- Batterie interne rechargeable pendant les trajets, avec chargeur adapté à la chimie, protections et power path assurant une transition sans reset. LiFePO4 1S candidate, capacité et courant de recharge à dimensionner après mesures ; protection thermique, notamment interdiction de charge hors plage autorisée.
- Contact coupé : acquisition passive sur batterie interne pendant charge traction et post-charge si CAN actif ; sommeil profond lorsque le bus est inactif, réveil sur +APC ou activité CAN via transceiver compatible, sans émission ni réveil intempestif du véhicule.
- Arrêt sécurisé et sauvegarde SD sur batterie interne faible ; télémétrie de son état. Wi-Fi seulement si utile. Vérifier absence de réalimentation parasite par CAN et autres interfaces.
- Mesurer consommation acquisition/veille et bilan quotidien (environ 50 min de trajet, plusieurs heures de charge/post-charge). Comparer carte double CAN intégrée et architecture basse consommation avant choix définitif. Aucun achat ni développement engagé pour cette évolution.

## 11. Piste de rétro-ingénierie — limites dynamiques de courant (06/12/2026)

Rechercher DCL (Discharge Current Limit) et CCL (Charge Current Limit), si diffusées par le BMS ou le calculateur de traction. Commencer hors ligne sur les trames 58X/59X du fichier local essai-roulage-03, sans nouvel essai routier ni émission CAN.

Séquences candidates rapportées lors de l'analyse du 06/12 : plateau de courant proche de 110 A pendant environ 45 s dans la côte à 4–4,5 km de l'arrêt (SOC ~52–54 %, vitesse décroissante), et régénération en fin de parcours jusqu'à ~59 A. La position de l'accélérateur n'est pas confirmée ; la topographie et le trafic peuvent expliquer une partie du comportement. Les chiffres sont à reproduire à partir des captures originales, et ne prouvent ni un bridage BMS ni une limitation de régénération.

Méthode : rechercher des champs et bits d'état corrélés aux changements de plafond apparent, comparer courant réel, tension pack, tensions cellulaires et températures candidates, SOC et vitesse. Distinguer une consigne de courant d'une mesure ou d'un autre paramètre corrélé ; vérifier endian, signe, échelle, multiplexage et fraîcheur, puis valider sur captures indépendantes (charge normale et roulages déjà enregistrés). Ne publier aucun signal comme CCL/DCL avant validation. Une limite peut être absente du réseau capturé ; ne pas en inventer le décodage. Conserver le mode strictement passif.
