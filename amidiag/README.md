# AmiDiag 0.2.2 · capture et publication différée

Ouvrir ce dossier dans Android Studio. Le module `:app` contient les vues
Android et le transport Bluetooth Classic. Les modules JVM `:capture`
(session série, protocole ELM, journal brut et CSV compressés) et `:decoder` (télémétrie
et jauge) se testent sans Android ni véhicule.

## Capture manuelle sur banc isolé

La passivité électrique du Vgate reste à vérifier. Le succès de la commande
ATCSM1 ne suffit pas à la démontrer. Voir les vérifications en fin de page.

1. Appairer le Vgate dans Android et fermer la connexion série du PC.
2. Appuyer sur **Choisir le Vgate et enregistrer**. Autoriser la connexion
   Bluetooth et sélectionner l'adaptateur par son nom et son adresse.
   Le dernier choix est présélectionné localement. Aucun scan ni accès GPS.
3. Choisir `58X` par défaut (580 et 581, sans 593) ou `5XX` expérimental
   (peut inclure 593, risque de saturation). Confirmer le démarrage.
4. Accepter les notifications pour voir le statut et le bouton **Arrêter**.
   La capture est portée par un service de premier plan `connectedDevice`.
   Elle continue lorsque l'activité n'est plus visible. La fermeture via le
   sélecteur d'applications demande l'arrêt si Android transmet cet événement.
5. Arrêter depuis le tableau de bord ou la notification. Le bilan apparaît
   dans l'application, immédiatement ou au retour. **Dernier trajet** le
   rouvre. La durée va de la première à la dernière observation utile,
   arrêts et coupures inclus. La distance est la différence des odomètres.
   Le bilan indique l'énergie nette, la récupération, le SoC, les extrema et
   les pertes détectées. La consommation en kWh/100 km est calculée sur la
   distance positive uniquement. Les interruptions peuvent la sous-estimer.

Le transport utilise une seule socket RFCOMM sécurisée, UUID série standard
`00001101-0000-1000-8000-00805F9B34FB`. Après ATZ, chaque commande de la
séquence de [SPEC.md](SPEC.md#33-mode-can-passif) doit recevoir exactement
OK, écho éventuel retiré. Un refus arrête la session, y compris si le filtre
est refusé. Aucun repli vers une écoute sans filtre. Aucune commande de
diagnostic. La capture elle-même ne transmet rien au broker.

Délais initiaux à vérifier sur banc : 15 s pour la connexion, 5 s par
commande ou sans trame de format valide, 3 s avant reconnexion. La fermeture
de la socket interrompt les lectures bloquées. Après EOF, délai dépassé,
BUFFER FULL, CAN ERROR, STOPPED ou retour de l'invite, la session journalise
l'interruption et recommence la configuration sur une nouvelle socket.
Les mesures précédentes sont invalidées. Les cumuls restent dans la session.
Un arrêt manuel, une perte d'appairage ou un refus de permission ne lance
pas de nouvelle tentative automatique.

### Enregistrement GZIP

Chaque démarrage manuel crée un dossier privé `files/ami-<epoch_ms>-<UUID>/`
avant la connexion. Les reconnexions restent dans le même dossier.
Deux fichiers indépendants sont compressés à la volée (GZIP niveau 3) par
tranche de 60 secondes de temps monotone. Le premier couple s'appelle
`000000.log.gz` et `000000.csv.gz`. La rotation se fait à la première écriture
dans la tranche suivante. Le dernier couple est fermé à l'arrêt manuel.

- **Brut** — heure UTC ISO 8601, nanosecondes depuis le début de la session,
  ligne ELM sans CR/LF. Les événements et échanges de configuration sont
  préfixés par `#`. Les lignes invalides sont enregistrées avant décodage.
  Au-delà de 4 096 octets, la lecture est interrompue et le préfixe conservé.
- **CSV** — en-tête des 33 colonnes du logger v3 dans chaque segment, une
  ligne par 580 valide, avec le même horodatage UTC que la ligne brute.
  Virgule comme séparateur, point décimal. Les valeurs absentes ou périmées
  restent vides, leur âge est conservé si disponible. Les champs expérimentaux
  gardent les réserves du décodeur. La moyenne par cellule suppose 12 groupes.
  Distance et cumuls se poursuivent entre segments. `gap=1` signale un
  intervalle rejeté ou la première mesure après une interruption si une
  mesure précédait la coupure.

Le vidage des tampons (GZIP avec SYNC_FLUSH) intervient à chaque événement
et environ chaque seconde en flux continu. Les fichiers en cours portent
le suffixe `.part`. Après fermeture des deux flux, chaque fichier est renommé
atomiquement. Une coupure peut laisser des fichiers incomplets ou un couple
partiellement renommé. Les conserver pour inspection séparée. Le vidage ne
garantit pas la persistance physique. Les segments précédents restent
indépendants. Les erreurs de stockage arrêtent la capture, sans purge.
L'export Android et les quotas restent à développer.

Après copie sur Linux, depuis le dossier d'une session, vérifier les segments
finalisés et fusionner les CSV avec un seul en-tête :

```sh
gzip -t -- *.log.gz *.csv.gz
zcat -- *.csv.gz | awk 'NR == 1 || !/^timestamp,/' > trajet.csv
```

## MQTT et Domoticz

La publication est désactivée au premier lancement. L'écran **MQTT** permet
de régler le SSID exact (casse comprise), l'adresse IPv4 privée du broker,
le port, TLS, les identifiants MQTT facultatifs et les IDX Domoticz.
Aucun mot de passe Wi-Fi n'est demandé. La configuration enregistrée est
chiffrée par AES-GCM avec une clé Android Keystore. Désactiver MQTT conserve
les réglages précédents et suspend les envois.

1. Prévoir des capteurs virtuels Domoticz distincts. Commencer par un capteur
   pourcentage pour le SoC et un capteur personnalisé en km pour l'odomètre.
   Ne pas employer un compteur incrémental. Chaque champ vide désactive sa
   publication. Le champ « Dernière mesure » correspond à un capteur texte UTC.
2. Vérifier que la passerelle MQTT de [Domoticz](https://wiki.domoticz.com/MQTT)
   écoute **`domoticz/in`** (champ « Topic in Prefix ») sur le même broker.
   Vérifier aussi les droits de publication et de lecture sur ce topic.
3. Dans **Autorisations Wi-Fi**, autoriser la localisation précise. Pour la
   lecture en arrière-plan, ouvrir à nouveau ce bouton et sélectionner
   **Autorisations → Localisation → Toujours autoriser**. Android doit
   permettre la [lecture du SSID](https://developer.android.com/reference/android/net/wifi/WifiInfo).
   Laisser la localisation système activée. L'application n'interroge aucun
   fournisseur de positions et ne conserve pas de coordonnées.
4. Activer MQTT et enregistrer. Si le SSID contient des espaces en début
   ou fin de saisie, choisir de les retirer ou de les conserver selon le nom
   exact du réseau. L'enregistrement de la configuration active
   redemande toutes les dernières valeurs disponibles. « Réessayer » ne
   redemande que les valeurs en attente avec les réglages déjà enregistrés.
   L'historique v0.1 n'est pas importé.
5. Utiliser de préférence TLS (8883) avec un certificat reconnu par Android
   valide pour l'IP indiquée. Sans TLS (1883), les identifiants et mesures
   circulent en clair. Le nom du Wi-Fi peut être imité. Limiter les droits
   du compte MQTT au topic nécessaire.

### Passage de la v0.2 à la v0.2.1

La v0.2 publiait sur `domoticz`. Les valeurs acquittées sur ce topic
restent marquées comme telles après la mise à jour. Pour les publier sur
`domoticz/in`, vérifier les IDX et les automatismes, puis choisir **MQTT →
Renvoyer les dernières mesures → Renvoyer**. Ce bouton utilise les réglages
déjà enregistrés et conserve les dates d'observation. Aucun nouveau trajet
n'est nécessaire. Contrôler ensuite les valeurs dans Domoticz.

### Tampon et reprise

Une entrée par grandeur conserve la dernière observation avec son horodatage
UTC et sa session. La sauvegarde locale intervient après chaque segment
fermé (bilan partiel) et à l'arrêt (bilan final). Une mesure plus récente
remplace l'état précédent de la même grandeur. L'historique reste dans les
GZIP. Une interruption brutale peut perdre la minute en cours, voire tout
le bilan avant la première rotation. Ne pas effacer les données Android.

Une tâche Android `JobScheduler` persistante attend le Wi-Fi et vérifie le
SSID exact du réseau attribué. La socket est liée à ce réseau. Si le SSID
est inaccessible ou différent, aucun envoi. En cas d'échec, nouvelle tentative
différée par Android. Le système peut retarder le travail, en particulier en
économie d'énergie. Après un arrêt forcé, rouvrir l'application pour relancer
la planification. La reprise MQTT ne nécessite pas de reconnexion au Vgate.

Un message JSON par IDX, exemple fictif pour un SoC de 83 % :

```json
{"command":"udevice","idx":123,"nvalue":0,"svalue":"83","schema":1,"source":"vgate_can","observed_at":"2026-12-20T10:34:36Z","published_at":"2026-12-20T10:40:00Z","session":"ami-exemple"}
```

Eclipse Paho Java 1.2.5 publie en MQTT 3.1.1, QoS 1, sans rétention sur
le topic partagé. Une rétention ne préserverait que le dernier IDX et
pourrait rejouer une ancienne commande. Le PUBACK acquitte chaque valeur
auprès du broker, sans confirmer le traitement par Domoticz. Les doublons
restent possibles. Les champs supplémentaires peuvent être ignorés par
Domoticz. Contrôler `observed_at` dans le relais si la fraîcheur conditionne
une automatisation. Aucune commande de charge.

> **Analyse hors ligne du 26 décembre 2026.** Voir les [mesures et vecteurs CAN](../docs/ami-can-batterie.md). Le champ B0 de 0x591 atteint 105. Pour les analyses, conserver les octets bruts, même si l’ancien décodeur renvoie `null`. Les douze voies de 0x5C0 restent expérimentales.

Les cinq IDX expérimentaux sont optionnels. Sur 0x593, hypothèses (indices
à partir de zéro) : minimum en centivolts B0–1 LE, groupe B2 décalé à droite
de 2 bits, maximum B3–4 LE décalé à droite de 2 bits, groupe B5 décalé à
droite de 4 bits. Écart en mV. Dernière paire cohérente observée, sans
validation constructeur. Aucun diagnostic.

### Recette v0.2.2 à réaliser sur téléphone

- Installer par-dessus la version précédente signée avec la même clé, sans désinstaller :
  `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
- Vérifier l’icône de la petite Ami turquoise dans le lanceur et sa variante
  monochrome dans la notification de capture.
- Sur banc isolé, tester écran verrouillé, lecture A2DP, arrêt par notification,
  bilan puis lecture des GZIP après déverrouillage.
- Arrêter hors Wi-Fi, fermer l'application. Vérifier l'absence de publication
  sur un autre SSID, puis le retour du dernier état sur le Wi-Fi autorisé.
  Vérifier la réception de chaque IDX dans Domoticz et les dates côté broker.
- Répéter broker arrêté puis relancé, et après un redémarrage du téléphone.
  Tester d'abord avec des capteurs sans automatismes.

## Jauge de tension

Hors capture, l'écran principal reste déconnecté.
La jauge grise et « — V » signalent l'absence de mesure. Le SoC figure en
dessous. Le minimum instantané des cellules reste inconnu. La jauge est prévue
pour afficher la tension **candidate** 0x593 avec son libellé explicite.

Dans **Réglages**, déplacer le curseur de l'aperçu fictif pour vérifier les
zones sans véhicule. L'aperçu reste dans la boîte de dialogue. Seuls les
quatre paramètres de l'échelle sont enregistrés, en volts avec virgule ou
point et deux décimales au maximum. Valeurs initiales dans l'ordre :
2,50 < 2,80 < 2,90 < 4,20 V. Le rouge s'arrête juste avant 2,80 V et
l'orange juste avant 2,90 V. La zone suivante est neutre (turquoise).
« Par défaut » rétablit ces réglages dans le formulaire, puis « Enregistrer »
les conserve sur le téléphone. Ces repères visuels ne constituent pas une
alarme de sécurité.

À tester sur Android : vérifier les couleurs à 2,79, 2,80 et 2,90 V dans
l'aperçu, modifier les seuils, fermer et rouvrir l'application, puis vérifier
les valeurs conservées et la restauration des réglages par défaut.

## Compilation

Depuis `amidiag/`, avec un JDK 17 ou 21 et un accès aux dépôts Gradle,
Maven Central et Google pour le premier téléchargement :

```sh
# Tests JVM seuls, sans configurer le module Android
./gradlew --configure-on-demand :decoder:test :capture:test
```

Rapports dans `decoder/build/reports/tests/test/index.html` et `capture/build/reports/tests/test/index.html`.

Pour construire aussi l'application, installer la plateforme Android SDK 36
et les Build Tools 35.0.0, puis définir `ANDROID_HOME` ou `sdk.dir` dans
`local.properties` (ignoré par Git).

```sh
./gradlew test
./gradlew assembleDebug
```

Le test d'intégration MQTT démarre un Mosquitto temporaire sur la boucle
locale si `/usr/sbin/mosquitto` existe. Sans cet exécutable il est ignoré.

Sortie attendue après compilation réussie : `app/build/outputs/apk/debug/app-debug.apk`.

- Gradle 8.14.3 (wrapper avec SHA-256), [AGP 8.13.2](https://developer.android.com/build/releases/agp-8-13-0-release-notes),
  Kotlin 2.2.21 et bytecode JVM 17.
- `minSdk 31` pour commencer avec le modèle de [permissions Bluetooth d’Android 12](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions).
  `compileSdk` et `targetSdk 36` pour cibler Android 16 tout en gardant Android 14
  (API 34) comme premier téléphone de test. L’identifiant `fr.aleph00.amidiag`
  est provisoire.

## Contrat du décodeur

[Logger v3](../tools/ami-can-logger-v3.py) pour les formules et
[compte rendu, section 4](../docs/ami-retro-ingenierie-2026-11-29.md) pour
les exemples réels 580, 593, 594. Les tests 581 utilisent des données
synthétiques en attendant des captures. Aucun import du DBC ou du code AMI-Display.

- `decodeElmLine` traite une ligne complète avec ID standard 11 bits et huit
  octets hexadécimaux séparés, sans DLC affiché. Les autres longueurs sont
  rejetées pour ce format. Les ID inconnus, lignes invalides et interruptions
  du moniteur produisent des résultats distincts. La capture
  conserve chaque ligne brute, y compris les rejets.
- `580` fournit tension non signée, courant et puissance positifs en décharge.
  Un SoC supérieur à 100 invalide la trame entière. Les autres plages physiques
  restent à établir. `581` fournit odomètre et vitesse. Les zéros sont conservés.
- `593` est une tension cellule candidate, avec un rôle de minimum étayé sur quatre captures. `594` fournit
  deux entiers bruts non signés sur 16 bits. Les secondes de `582` et le
  pourcentage de `591` sont hypothétiques et valent `null` pour 0xFFFF et
  au-delà de 100 respectivement. Les mots bruts restent accessibles.
- Créer une `Telemetry` par session. Appeler `accept` en série, avec l’heure
  monotone de réception en nanosecondes. Chaque observation garde sa date.
  Lire par exemple `motion?.freshAt(nowNs)` pour la valeur actuelle et
  `motion?.ageNs(nowNs)` pour son âge. Seuil inclusif de 2,5 s par défaut,
  paramétrable par lecture, y compris pour la traction. Une ligne invalide
  ne rafraîchit aucune mesure.
- Les Wh et Ah sont des estimations. Entre deux 580 valides, intégrer par
  trapèzes avec interpolation séparée des passages à zéro du courant et de la
  puissance. Un intervalle nul, négatif ou supérieur à 500 ms incrémente
  `energy.gaps` et le dernier point devient la nouvelle origine.
- En cas de perte du transport, appeler `disconnect()` même pour une coupure
  brève. Comme pour les événements du moniteur, cela invalide les observations
  et conserve les cumuls. Aucun intervalle n’est calculé à travers la coupure.
  Les interruptions explicites sont distinctes du compteur d’intervalles.
  Les dernières observations horodatées sont conservées séparément pour MQTT.

## À vérifier avant toute utilisation sur véhicule

Les captures v0.1 fournies confirment la réception avec les deux filtres sur cet adaptateur.
58X exclut les candidats 59X. Le filtre 5XX reste expérimental.
Vérifier sur banc isolé le mode silencieux, l’inhibition matérielle de
l’émission et l’absence d’ACK ou de trames d’erreur, y compris au démarrage
et au reset. Une réponse OK à ATCSM1 ne suffit pas. Aucun essai routier
tant que le point de sécurité STOP reste ouvert.

La connexion aux appareils appairés utilise [BLUETOOTH_CONNECT](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions). Vérifier que la fermeture de la [socket](https://developer.android.com/reference/android/bluetooth/BluetoothSocket) interrompt effectivement le monitoring du Vgate et que sa réouverture permet une nouvelle configuration. La v0.2 utilise le
[service connectedDevice](https://developer.android.com/develop/background-work/services/fgs/service-types)
avec notification. Tenir compte des [limites de dataSync](https://developer.android.com/about/versions/15/behavior-changes-15).
Tester ensuite sur téléphone la coexistence avec A2DP, écran verrouillé.
Voir [SPEC.md](SPEC.md) pour le périmètre des étapes suivantes.
