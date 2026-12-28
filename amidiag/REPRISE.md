# AmiDiag · reprise du 28 décembre 2026

**0.4.0, code 6** — APK de test locale dans `app/build/outputs/apk/debug/app-debug.apk`. Développement local des six lots de la [feuille de route](ROADMAP.md). Les vérifications sur téléphone restent ouvertes. Aucun téléphone visible par ADB lors de la construction, aucune mise à jour installée. Les versions sur les deux appareils indiquées plus bas sont des repères historiques.

## Changements et décisions de la 0.4

- Vues Android natives Conduite et Diagnostic, réglages communs, même service de capture, mêmes commandes ELM, filtres, journaux GZIP, MQTT et SFTP. Conserver les préférences et les alias Keystore. Les réglages de jauge valides restent prioritaires sur le nouveau seuil orange par défaut de 3,00 V.
- Autonomie sur la fenêtre continue disponible, limitée à 15 minutes. Un trou d’intégration, une rupture de liaison ou un recul d’odomètre réinitialise la fenêtre. La référence de 88,8 Ah et les 44 V restent des approximations. Aucun seuil constructeur.
- Les douze groupes, huit températures et autres champs expérimentaux suivent les [notes BMS](../docs/ami-can-bms-2026-12-27.md). Expiration choisie de 30 s pour les pages lentes de 0x590, 2,5 s pour les autres mesures. Valider ces délais sur des enregistrements.
- Empreinte serveur par scan local ou collage, confirmation avant remplacement, clé publique du téléphone par QR ou copie. La caméra est facultative.
- [Stockage](README.md#stockage-du-téléphone) manuel et automatique. « Jamais » par défaut. Fin de trajet au champ `closed_at` ou à la date cohérente du bilan pour la 0.3. Un lot MQTT en attente bloque par précaution le retrait de tous les journaux. Les reçus SFTP seuls ne permettent aucune suppression. Le marqueur `cleanup.json` exclut une session partiellement nettoyée des nouveaux transferts. Une reprise exige le même serveur et une nouvelle vérification.
- Le journal des événements et la relecture utilisateur restent réservés aux 0.5 et 0.6. Aucun firmware ESP32.

## Vérifications et suite

- APK debug 0.4.0 construite et signature vérifiée avec apksigner. Lint debug sans erreur, trois avertissements sur le portrait imposé (deux) et l’estimation de l’espace disponible.
- 78 tests JVM distincts réussis sans omission (25 décodeur, 23 capture et 30 application, ces derniers en debug et release). Un même trajet synthétique a traversé la capture série simulée, la création des journaux, le transfert sur OpenSSH local, la publication sur Mosquitto local et le nettoyage après acquittement. Serveurs temporaires sur boucle locale et fichiers jetables uniquement.
- Contrôles de l’inventaire et des bornes d’âge, de la modification locale à taille et date conservées, de la disparition ou corruption du TAR distant, du changement de destination, du réseau indisponible, du changement de règle avant retrait et de la reprise après retrait partiel.
- 3 tests Robolectric réussis sous Android 14 simulé, format 320 × 568. Vérification des deux volets, de la place des mesures principales, d’une échelle enregistrée, du réglage « Jamais », du refus caméra, du collage, de l’annulation et du changement de type de clé. Lecture et génération des QR vérifiées sur images synthétiques.

Voir les [commandes du guide](README.md#compilation). Les essais Robolectric séparés produisent des vues synthétiques dans `app/build/dashboard/`. La simulation ne mesure aucune propriété électrique du Vgate.

1. Mise à jour du téléphone d’essai seulement avec la même signature, sans désinstaller. Vérifier filtres, seuils, clé publique, empreinte, archives, bilans et files existantes. Laisser MQTT désactivé sur le téléphone d’essai pour les IDX communs.
2. Sur données jetables, vérifier les deux volets, l’affichage agrandi, les QR sur caméra réelle et le collage sans caméra. Tester l’ancien serveur et un changement d’hôte refusé. Suivre la [recette des six lots](ROADMAP.md#plan-de-réalisation-de-la-04).
3. Vérifier sur banc isolé les interruptions Bluetooth, le verrouillage, A2DP, le retour au Wi-Fi, les redémarrages et le traitement réel par Domoticz avec des IDX dédiés sans automatisme. Tester le nettoyage manuel puis automatique avec des journaux de test et un serveur de test. Vérifier la désactivation avant exécution.
4. La passivité électrique et le défaut STOP restent ouverts. Aucun essai routier ni émission CAN. Attendre la recette sur téléphone d’essai avant utilisation quotidienne.

## Historique de la 0.3 au 22 décembre 2026

**Téléphone d’essai en 0.3.0-dev, code 5. Téléphone quotidien en 0.2.2.**
Les trois évolutions de la [v0.3](SPEC.md#8-préparation-de-la-v03) sont
implémentées. Mise à jour ADB et lancement de la version de diagnostic
vérifiés sur le téléphone d’essai. Recette Android en cours.

Lire les [consignes](../AGENTS.md), le [cadrage](../README.md), le
[plan](../PLAN.md), l’[analyse technique](../docs/ami-display-analysis.md),
le [guide Android](README.md) et la [spécification](SPEC.md).
Les mesures et chemins personnels sont dans `REPRISE.local.md` sur le PC
de travail, hors Git. Ne pas publier de secrets ni de captures. Tout nouveau
commit ou push demande un accord explicite.

## État vérifié en 0.2.2

- Application Kotlin `fr.aleph00.amidiag`, version 0.2.2, code 4. Icône
  adaptative et variante monochrome pour la notification. Mise à jour ADB
  vérifiée sur le téléphone d’essai, préférences conservées. Installation
  sur le téléphone quotidien confirmée par l’utilisateur.
- Capture manuelle, reconnexion dans la même session, journaux bruts et
  CSV GZIP indépendants par segments de 60 s. Relecture de captures sur PC
  et comparaison des empreintes avant nettoyage ponctuel du téléphone.
  L’export automatique et les quotas restent à développer.
- MQTT fonctionne avec Domoticz. Après correction des espaces dans le SSID
  et du topic en v0.2.1, le renvoi des 12 valeurs sur **`domoticz/in`**
  a conservé les dates d’observation. Mosquitto les a acquittées et
  l’utilisateur a constaté la mise à jour des capteurs dans Domoticz.
  Ce renvoi manuel ne valide pas encore le retour automatique au Wi-Fi.
- Le tampon 0.2.2 conserve la dernière observation **par grandeur**.
  Un capteur absent du dernier trajet peut donc afficher une valeur plus
  ancienne. La sauvegarde du bilan partiel à chaque rotation puis du bilan
  final à l’arrêt ne produit aucun cumul entre trajets.
- 47 tests JVM distincts réussis (19 décodeur, 21 capture, 7 application),
  dont des essais avec Mosquitto local temporaire. APK debug construite.
  Lint debug a relevé 20 avertissements et aucune erreur.

## Vérifications en 0.3.0-dev

- 62 tests JVM distincts réussis (19 décodeur, 22 capture, 21 application).
  Avec Mosquitto local, la simulation d’une perte de réseau après le premier
  PUBACK a permis de vérifier la reprise du seul IDX manquant. APK debug
  construite, lint debug sans erreur avec 21 avertissements.
- Curseur agrandi sur les deux vues, seuils sous la barre. Vérifier la
  lisibilité sur les deux téléphones.
- [Archivage SFTP](README.md#archivage-sftp) indépendant de MQTT, désactivé
  par défaut. OpenSSH local temporaire testé sur JVM avec clés éphémères.
  Diagnostic des refus d’authentification, contrôle de l’empreinte et
  du type de clé d’hôte, reprise du fichier partiel, reconnaissance
  du fichier final identique. Contrôles hors réseau des conflits, corruption,
  espace insuffisant, extraction TAR et manifeste. Aucune purge locale.
- Voir le [guide du tampon](README.md#tampon-et-reprise). Le service effectue
  les sauvegardes d’une seule session à la fois. Le dernier bilan remplace
  les bilans intermédiaires. Le cumul des sessions précédentes reste séparé.
  Les journaux individuels sont conservés.
- Les observations 0.2.2 en attente forment un envoi distinct. Vérifier la
  migration sur Android, la reprise automatique et les IDX dans Domoticz.
  L’énergie récupérée et le nombre de trajets ont chacun un nouvel IDX facultatif.
- Le retour au Wi-Fi réel, la persistance Android après redémarrage et la
  réception par Domoticz restent à tester. Utiliser des IDX de test dédiés
  sur un environnement isolé sans automatismes.

## Recette historique de la 0.3

1. Vérifier la [recette Android](README.md#recette-v040-à-réaliser-sur-téléphone)
   lorsque le matériel et le réseau de test sont disponibles.
2. Vérifier les extrémités, les seuils et l’état indisponible de la jauge.
3. Confirmer l’authentification par clé du téléphone, l’accès au serveur
   SFTP, les droits et la prise en charge des liens physiques OpenSSH.
   Vérifier le retour au Wi-Fi et le transfert interrompu sur téléphone.
   L’utilisateur a confirmé le 26 décembre avoir récupéré les archives TAR
   du téléphone quotidien par SFTP.

Le téléphone quotidien est le seul destiné à publier vers les IDX communs.
Laisser MQTT désactivé sur le téléphone d’essai. Les deux doivent pouvoir
archiver les journaux séparément. Pour les analyses, garder la distance
en km depuis le départ en abscisse et les résultats dans `analyses/`.

## Compilation et recette restante

Depuis `amidiag/` avec JDK 21 et le SDK Android installé sur le PC de travail.

```sh
export ANDROID_HOME=/opt/Android/Sdk
./gradlew --no-daemon test assembleDebug lintDebug
```

Pour une mise à jour signée avec la même clé, sans désinstaller, utiliser
`adb install -r app/build/outputs/apk/debug/app-debug.apk`.

- Sur banc isolé, tester le service écran verrouillé, avec A2DP et économie
  d’énergie, puis l’arrêt par notification, le bilan et les compteurs de pertes.
- Vérifier le retour au Wi-Fi autorisé sans Vgate ni application ouverte,
  puis un autre SSID, un broker indisponible et un redémarrage. Contrôler
  les permissions de localisation précise et en arrière-plan pour le SSID.
  Vérifier les valeurs dans Domoticz séparément des acquittements MQTT.
- CAN strictement passif. La passivité électrique du Vgate reste à vérifier
  sur banc isolé, démarrage et reset compris. Le défaut STOP reste inexpliqué.
  Ne pas chercher à le provoquer ni organiser d’essai routier tant que ce
  point de sécurité reste ouvert. Le projet ESP32 reste en pause.
