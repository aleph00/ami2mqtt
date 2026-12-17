# AmiDiag — cahier des charges pour Codex

**Projet :** `aleph00/ami2mqtt` — application Android « AmiDiag »  
**État :** spécification de départ, à implémenter par incréments ; aucune APK encore validée.  
**Objectif prioritaire :** remplacer le PC pendant les trajets quotidiens de la Citroën Ami 2021, sans ajout de matériel.  
**Date du cadrage :** 17 décembre 2026.

## 1. Contexte et objectif

L'utilisateur possède un adaptateur **Vgate iCar Pro 2S Bluetooth**, déjà fonctionnel sur PC Linux via RFCOMM/ELM327, et un script de référence : [`tools/ami-can-logger-v3.py`](../tools/ami-can-logger-v3.py).

AmiDiag doit utiliser **un smartphone Android + le Vgate**, sans PC, pour :
1. afficher en temps réel les mesures significatives de la batterie de traction ;
2. **enregistrer automatiquement les trajets quotidiens**, y compris lorsque le téléphone est verrouillé ou que sa propriétaire écoute de la musique sur une enceinte Bluetooth ;
3. conserver les **trames CAN brutes** et les valeurs décodées pour réanalyse ultérieure ;
4. **transmettre au broker Mosquitto domestique**, en différé lors du retour au Wi-Fi de la maison, les dernières valeurs utiles à Domoticz, en premier lieu **SoC et odomètre**.

L'analyse détaillée des charges, les scans UDS et la recherche du défaut STOP restent du ressort du **PC + logger existant**, lors de séances dédiées. AmiDiag est un enregistreur passif quotidien, **pas** un outil de diagnostic actif ni un organe de sécurité du véhicule.

**Choix stratégique :** suspendre pour l'instant le boîtier ESP32/Waveshare double CAN, son alimentation et la batterie tampon. Le développement Android doit démontrer s'il suffit au besoin quotidien. Ne pas supprimer les documents historiques relatifs au matériel.

## 2. Documents de référence impératifs

Lire avant de coder :
- [`../AGENTS.md`](../AGENTS.md), consignes générales du dépôt (la restriction « pas de firmware » concerne le projet ESP32 ; cette spécification autorise explicitement le développement **Android**).
- [`../tools/ami-can-logger-v3.py`](../tools/ami-can-logger-v3.py), **source de vérité pour le décodage et les calculs énergétiques**.
- [`../docs/ami-retro-ingenierie-2026-11-29.md`](../docs/ami-retro-ingenierie-2026-11-29.md), mesures confirmées, hypothèses et avertissements.
- [`../docs/ami-display-analysis.md`](../docs/ami-display-analysis.md), autre implémentation de référence.

Ne pas modifier le logger Python existant ni les sources externes dans un premier temps. Ne pas importer aveuglément le DBC d'AMI-Display : certains signes et champs ne concordent pas avec les observations sur cette Ami.

## 3. Périmètre du MVP

### 3.1 Interface simple et lisible

Écran principal, grands chiffres, avec :
- **SoC** traction (%) ;
- **courant traction** (A), convention positive = décharge ; négative = récupération/charge ;
- **tension pack** (V), éventuellement puissance (W) ;
- **odomètre** (km) et, en second plan, vitesse (km/h) ;
- éventuellement `0x593` sous l'intitulé **« tension cellule candidate (non validée) »**, jamais « tension minimale » ;
- états **Bluetooth / acquisition / enregistrement / fraîcheur des données / synchronisation MQTT**.

Les tensions minimale et maximale des cellules, le SoH et les limites BMS CCL/DCL **ne sont pas identifiés de façon fiable** ; afficher « indisponible / non identifié », sans les inventer. Les champs expérimentaux `0x594`, `0x582`, `0x591` doivent rester explicitement marqués « candidats », voire être masqués dans l'interface simple.

Ne jamais présenter une ancienne mesure comme actuelle : horodatage de dernière trame, âge, indicateur périmé/déconnecté. Aucune alarme prétendant garantir la sécurité du véhicule. L'application n'exige **aucune interaction pendant la conduite** ; l'écran est destiné au passager.

### 3.2 Liaison Bluetooth

- Sur le matériel existant, Linux utilise une liaison **Bluetooth Classic RFCOMM** ; démarrer avec Android **Bluetooth SPP** (`BluetoothSocket`, service série standard), à **vérifier sur le Vgate réel**. Ne pas supposer que toutes les variantes iCar Pro 2S utilisent le même profil ; ne passer à BLE/GATT que si le matériel l'impose.
- Permettre de choisir un Vgate **déjà appairé**, mémoriser le choix et reconnecter tant que le service est autorisé à tourner. Pas besoin de scan BLE, géolocalisation ou compte utilisateur pour le MVP.
- Une seule session série à la fois : **PC ou téléphone**, pas les deux simultanément sur le Vgate.
- Vérifier coexistence d'une connexion SPP Vgate et d'une enceinte **A2DP Bluetooth** : écouter de la musique ne doit pas arrêter l'enregistrement. Ne pas garantir l'absence de pertes avant essai réel.
- Gérer appairage absent, coupures, pertes de flux, interruptions Android, écran verrouillé et relances avec reprise sans écraser les journaux antérieurs.

### 3.3 Mode CAN passif

Reprendre et tester la séquence ELM327 du logger :
```text
ATZ
ATE0
ATL0
ATS1
ATH1
ATSP6
ATCAF0
ATCFC0
ATCSM1
ATCRA58X
ATMA
```

- Vérifier réponse `OK` aux commandes où elle est attendue ; journaliser les erreurs et **ne pas continuer après refus du mode silencieux**.
- `ATCRA58X` comme première piste pour récupérer `580` et `581` en même temps ; **valider la syntaxe/fonctionnalité du filtre sur l'adaptateur réel**. Proposer éventuellement des modes `580`, `58X`, `5XX` dans les réglages avancés. Le mode `5XX` n'est pas encore validé et peut saturer l'ELM ou la liaison.
- Aucun UDS, requête OBD/diagnostic, effacement DTC, commande véhicule ou injection de trames. `ATRV` (tension alimentation OBD) **ne doit pas interrompre discrètement `ATMA`** : hors MVP.
- `ATCSM1` est une demande de mode silencieux à l'ELM, **pas une preuve électrique de l'absence d'ACK/erreur CAN** ; valider sur banc / à l'arrêt avant utilisation. En cas d'incertitude, prévenir plutôt que promettre la passivité physique.
- La communication CAN est à **500 kbit/s, identifiants standard 11 bits**. Le débit série `38400` observé sur `/dev/rfcomm0` sous Linux ne signifie pas qu'un baudrate série matériel doive être réglé dans `BluetoothSocket` Android.
- Si l'adaptateur indique `BUFFER FULL`, `CAN ERROR`, déconnexion ou arrêt de monitoring : événement explicite, compteur d'erreurs, pas de continuité fictive.

### 3.4 Décodage déterministe

**Trame `0x580` (8 octets, environ 100 ms)** :
- octets 0–1 : `INT16` little-endian × 0,1 A, signe CAN négatif en décharge ;
- **`discharge_current_A = -signedLE16(bytes[0..1]) / 10`** ;
- octets 2–3 : `UINT16` little-endian × 0,01 V → `traction_voltage_V` ;
- octet 5 : SoC (%) ;
- puissance de décharge = `voltage * discharge_current_A` (W).

**Trame `0x581` (8 octets, environ 1 s)** :
- octets 4–6 : `UINT24` little-endian × 0,1 km → odomètre ;
- octet 7 : vitesse km/h.

Champs candidats :
- `0x593`, octets 0–1 `UINT16 LE / 100` : tension de **cellule candidate**, pas tension 12 V ni minimum confirmé ;
- `0x594` : deux températures **candidates** ; ne pas leur attribuer de signification définitive ;
- `0x582` et `0x591` : décodages expérimentaux documentés dans le logger.

Valider ID, DLC, syntaxe, valeurs inattendues et âge ; ne jamais transformer absence de trame en zéro mesuré. Paramètre de fraîcheur initial : environ **2,5 s** pour l'odomètre et les candidats, réglage explicite ou testable. Les périodes peuvent varier.

Test de référence `580 F3 FF 51 13 0A 63 13 00` → `current = +1,3 A` en décharge, `voltage = 49,45 V`, `soc = 99 %`, `power ≈ +64,285 W`.

Reprendre les calculs de `tools/ami-can-logger-v3.py` pour Wh/Ah cumulés, en distinguant décharge/récupération et passages de signe ; **ne pas intégrer un intervalle entre trames > 0,5 s**, incrémenter un compteur de lacunes et redémarrer les intégrations proprement après reconnexion. Tests unitaires obligatoires.

### 3.5 Enregistrement local : priorité absolue

- Les valeurs doivent être **sauvegardées localement avant la publication réseau**.
- Conserver par session :
  1. **journal brut horodaté** des lignes CAN reçues, avec erreurs et changements d'état de capture, pour pouvoir décoder de nouveaux signaux ultérieurement ;
  2. **CSV décodé** compatible autant que possible avec les noms/unités et conventions du logger Python v3 ;
  3. métadonnées de session (identifiant, début/fin, paramètres de filtre, version, pertes détectées).
- Utiliser UTC ou date ISO 8601 avec fuseau explicite, plus un temps monotone pour les intervalles (ne pas déduire le temps écoulé de l'horloge murale).
- Mode de base : démarrage/arrêt manuel clair ; enregistrer même écran éteint. Ensuite : reconnexion automatique et démarrage de capture quand le Vgate est accessible **dans les limites réelles d'Android**.
- Sauvegardes incrémentales et `flush` périodiques ; fermeture propre des fichiers ; rotation/quotas sans suppression silencieuse de données. Avertissement quand le stockage est insuffisant.
- Export via partage Android/Storage Access Framework (CSV + brut), **sans permission de stockage globale**. Ne pas transférer automatiquement les traces brutes sur Internet.
- Pas de GPS ni de suivi de localisation dans le MVP : odomètre et horodatages suffisent.

### 3.6 MQTT local pour Domoticz

**Besoins essentiels** : dernier SoC connu + dernier odomètre connu au retour à domicile. Les données doivent pouvoir être publiées **après le trajet**, même si le téléphone n'est plus connecté au Vgate.

- Paramétrer broker Mosquitto domestique (adresse, port, utilisateur/mot de passe, éventuel TLS). Aucun identifiant hardcodé/commité ; utiliser un stockage de secrets adapté au téléphone.
- Connexion **uniquement via réseau local autorisé**, pas de dépendance cloud ni d'ouverture Internet du broker. Déclenchement à la reconnexion du Wi-Fi (et reprise si indisponibilité du broker), **sans dépendance obligatoire à la lecture du SSID**.
- Proposition de topic à confirmer avec la configuration existante : `ami2mqtt/amidiag/state` ; payload JSON versionné contenant au minimum :
```json
{
  "schema": 1,
  "source": "vgate_can",
  "observed_at": "2026-12-17T15:00:00Z",
  "published_at": "2026-12-17T15:05:00Z",
  "soc_pct": 72,
  "odometer_km": 12345.6
}
```
  Valeurs illustratives uniquement. Ne publier que les champs **réellement observés**, avec horodatage de **chaque valeur** si leurs dernières observations divergent ; ne pas masquer une mesure ancienne derrière un seul timestamp. Un consommateur Domoticz doit pouvoir calculer la **fraîcheur** et rejeter une donnée périmée.
- Dernier état `retained` et publication QoS 1 si la bibliothèque le permet ; **la rétention MQTT n'implique pas que la voiture soit connectée ou que la mesure soit actuelle**. Séparer éventuelle disponibilité de la connexion MQTT et disponibilité/âge de la mesure CAN.
- Garantir une **reprise de publication du dernier état** après redémarrage appli ou interruption Wi-Fi ; aucune perte des enregistrements locaux. La synchronisation de **tout l'historique** vers une base maison est **une étape ultérieure**, avec déduplication et conservation documentées, et non une exigence bloquante du premier APK.
- Domoticz assurera sa propre stratégie de charge ; **AmiDiag n'envoie aucune commande de charge**, et **ne peut pas actualiser le SoC pendant la charge** quand le téléphone n'est plus connecté au véhicule.

## 4. Android : contraintes d'exploitation

- Préférence : **Kotlin natif**, projet Gradle/Android Studio, interface simple (Compose ou vues classiques, choisir une seule pile), modules de transport, décodage, stockage, MQTT séparés **sans architecture disproportionnée**.
- Compatibilité cible à tester initialement : **Android 14** ; choisir et documenter `minSdk` / `targetSdk` compatibles avec les exigences Android récentes, sans figer les anciennes versions arbitrairement.
- Bluetooth Classic : permissions pertinentes, notamment `BLUETOOTH_CONNECT` à partir d'Android 12 ; demander les permissions nécessaires au bon moment.
- Service de premier plan **`connectedDevice`**, avec notification persistante pendant l'acquisition ; permissions et type de service requis sur Android 14+. Ne pas déclarer `dataSync` comme un service de durée illimitée pour les trajets. Pour envoi ponctuel après trajet, préférer une tâche différable adaptée (`WorkManager` par exemple).
- Respecter restrictions Android de lancement en arrière-plan : **ne jamais promettre une connexion automatique au démarrage du téléphone sans intervention dans toutes les situations**. Envisager `CompanionDeviceManager` après validation initiale si cela apporte quelque chose.
- Écran éteint : capture continue tant que le service est autorisé et que le Bluetooth reste connecté ; gestion interruption/reconnexion et fermeture correcte.
- Tester en parallèle **Vgate SPP + enceinte A2DP avec lecture audio**, écran verrouillé et économie de batterie activée. L'écoute musicale ne doit pas être coupée par AmiDiag.
- Aucune transmission réseau tant que l'enregistrement n'est pas sécurisé. Ne pas monopoliser le processeur, la batterie ou les autorisations du téléphone.

Références Android officielles :
- https://developer.android.com/develop/connectivity/bluetooth/bt-permissions
- https://developer.android.com/develop/background-work/services/fgs/service-types
- https://developer.android.com/about/versions/15/behavior-changes-15

## 5. Étapes de réalisation demandées à Codex

1. **Revue rapide** : repérer les ambiguïtés et dépendances matérielles ; expliquer les choix minimaux et créer le squelette Android **dans `amidiag/`**, sans toucher à l'ESP32.
2. **Décodeur pur + tests JVM** : parsing de lignes ELM, `580`, `581`, champs candidats étiquetés, âge et intégration énergétique ; tests unitaires avec trames synthétiques et vérifiées. Séparer complètement cette logique d'Android et du Bluetooth.
3. **Transport Bluetooth + capture** : sélection d'un appareil appairé, connexion SPP, configuration ELM, `ATMA`, gestion de flux/erreurs et reconnexion, puis journal brut. Ne pas simuler une connexion réelle à défaut d'appareil.
4. **APK de démonstration** : tableau de bord lisible + service de premier plan + CSV ; tests écran éteint et enceinte Bluetooth sur téléphone réel.
5. **MQTT** : configuration locale, publication de dernier SoC/odomètre persistés au retour sur Wi-Fi, timestamps, `retained`, reprise et tests avec broker indisponible.
6. **Finitions** : export, limites stockage, compteurs de pertes, procédure de compilation/installation APK et protocole de recette.

**À chaque étape** : faire le plus petit incrément testable, annoncer ce qui est compilé/testé ou non, fournir commandes de compilation (`./gradlew test`, `./gradlew assembleDebug` si applicables), ne pas affirmer qu'une APK est fonctionnelle sans test. Pas de commit ni push automatique sans accord explicite de l'utilisateur.

## 6. Critères d'acceptation du MVP

- [ ] Projet Android compilable et APK installable sur le téléphone de test.
- [ ] Appairage et connexion **réellement vérifiés** au Vgate iCar Pro 2S.
- [ ] Décodages `580/581` corrects sur vecteurs connus et captures, champs candidats non confondus avec données validées.
- [ ] Journal brut + CSV avec horodatages et indicateurs de pertes, exportables et lisibles après fermeture/reprise.
- [ ] Enregistrement avec écran éteint, sans disparition silencieuse lors de l'utilisation simultanée d'une enceinte Bluetooth.
- [ ] Wi-Fi indisponible durant le trajet : aucune perte de fichier ; à la maison, envoi MQTT automatique du **dernier état connu horodaté**, sans le faire passer pour une mesure actuelle.
- [ ] Après panne de broker, reprise d'envoi sans duplication dommageable de l'état.
- [ ] Aucun diagnostic actif, aucune commande CAN ou commande de charge.
- [ ] Si un cas n'est pas encore vérifiable matériellement, le signaler explicitement comme « à tester ».

## 7. Hors MVP / points de vigilance

- Remplacer le PC pour les **charges complètes**, les lectures UDS, DTC, snapshots, ou le diagnostic d'un défaut STOP : **non**.
- Identifier/minimiser la tension des cellules, calculer un SoH fiable, inférer CCL/DCL : **non**, cela demande davantage de rétro-ingénierie.
- Synchronisation de tous les CAN bruts par MQTT, géolocalisation, cartes, cloud, comptes, télémétrie en direct à distance, contrôle de charge, application iOS : **non**.
- La bande passante du Vgate/ELM et la syntaxe de filtre réellement acceptée peuvent limiter la fréquence/la quantité de CAN capturable ; mesurer sur matériel et **ne pas affirmer « toutes les trames » sans preuve**.
- Vgate laissé branché en permanence : vérifier sa consommation de veille et le risque pour la petite batterie auxiliaire 12 V de l'Ami ; ce n'est pas réglé par une APK.
- À cause du STOP intermittent toujours non expliqué dans l'historique du projet, **ne pas organiser d'essai destiné à provoquer le défaut**. Procéder aux premiers essais à l'arrêt, puis ne reprendre un usage routier qu'après résolution du point de sécurité.

**Résultat attendu :** une application sobre, robuste, utilisable au quotidien par une personne qui ne souhaite pas manipuler un PC ni des commandes ELM, et un historique exploitable ultérieurement pour comprendre la batterie de l'Ami.
