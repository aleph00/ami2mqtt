# AmiDiag · reprise du 21 décembre 2026

**Version installée 0.2.2. Prochaine étape prévue pour la v0.3, le cumul des
trajets hors ligne.** Les trois évolutions sont décrites dans le
[cahier des charges](SPEC.md#8-préparation-de-la-v03). Aucune n’est encore codée.

Lire les [consignes](../AGENTS.md), le [cadrage](../README.md), le
[plan](../PLAN.md), l’[analyse technique](../docs/ami-display-analysis.md),
le [guide Android](README.md) et la [spécification](SPEC.md).
Les mesures et chemins personnels sont dans `REPRISE.local.md` sur le PC
de travail, hors Git. Ne pas publier de secrets ni de captures. Tout nouveau
commit ou push demande un accord explicite.

## État vérifié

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
- Le tampon actuel conserve la dernière observation **par grandeur**.
  Un capteur absent du dernier trajet peut donc afficher une valeur plus
  ancienne. La sauvegarde du bilan partiel à chaque rotation puis du bilan
  final à l’arrêt ne produit aucun cumul entre trajets.
- 47 tests JVM distincts réussis (19 décodeur, 21 capture, 7 application),
  dont des essais avec Mosquitto local temporaire. APK debug construite.
  Lint debug a relevé 20 avertissements et aucune erreur.

## Reprendre le développement

1. Commencer hors ligne par les tests de cumul à partir de `Trip.kt`,
   `SyncStore.kt` et `Domoticz.kt`. Simuler deux trajets de distances
   différentes, plusieurs sauvegardes du même trajet, un redémarrage,
   une publication partielle puis un nouveau trajet. Vérifier la migration
   des valeurs encore en attente en 0.2.2 sans inventer d’historique.
2. Agrandir le curseur dans `VoltageBar.kt` et vérifier la lisibilité des
   seuils et des états indisponibles sur les deux écrans.
3. Préparer l’export SFTP indépendamment de MQTT. Valider le sous-système
   SFTP, l’authentification et la politique de nettoyage avant toute purge.
   Simuler une coupure, un fichier distant différent et un manque d’espace.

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
