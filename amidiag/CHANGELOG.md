# AmiDiag · Journal des modifications

Application Android de suivi de la batterie et des trajets de la Citroën Ami.

Historique reconstitué le 29 décembre 2026 à partir du dépôt [ami2mqtt](https://github.com/aleph00/ami2mqtt). Les dates indiquent l’intégration du code dans Git. Les essais mentionnés sont ceux consignés dans le dépôt. Les versions antérieures à la 0.2.2 sont documentées partiellement.

## 0.4.0 · 28 décembre 2026 · Code 6

**APK de test. La validation sur téléphone et véhicule reste à faire.**

### Conduite et diagnostic

- Ouverture en mode portrait sur **Conduite**. La jauge Vmin, le SoC et l’autonomie estimée restent visibles ensemble. Au choix, afficher aussi la puissance instantanée, les températures extrêmes ou aucun complément.
- Estimation des kilomètres jusqu’à la réserve à partir de la consommation nette sur les 15 dernières minutes disponibles. Réserve et capacité réglables, initialement 10 % et 88,8 Ah. Une interruption des mesures relance le calcul. La référence de 44 V est approximative. Le SoH expérimental ne sert pas au calcul et l’estimation ne prédit pas une coupure sous charge.
- Ajout du volet **Diagnostic** avec histogramme des 12 groupes et affichage des 8 sondes. Toucher une barre affiche la tension et l’âge de la mesure. L’écart min/max utilise les deux valeurs d’une même trame.
- Affichage expérimental des limites de courant DCL/CCL, du SoH, des compteurs et de la date de dernière charge complète. Les données périmées disparaissent. Une déconnexion invalide toutes les mesures.
- Accès commun aux réglages depuis les deux volets. Le seuil orange par défaut passe à 3,00 V. Une échelle personnalisée valide reste prioritaire.

### Archivage et espace disponible

- Import de l’empreinte du serveur SFTP par QR ou collage, avec confirmation avant remplacement. Export de la clé publique du téléphone par QR ou copie. La caméra est facultative.
- Nettoyage manuel des journaux locaux avec filtre d’âge, épinglage, sélection, estimation du volume et confirmation.
- Nettoyage automatique facultatif après 7, 15, 30, 60 ou 90 jours. **« Jamais » par défaut**, y compris après mise à jour. L’activation peut déclencher une synchronisation immédiatement.
- Vérification des journaux locaux et de l’archive distante avant suppression. Un reçu SFTP seul ne suffit pas. Une capture en cours ou un lot MQTT en attente bloque le nettoyage. Les bilans et archives distantes sont conservés.

### Mise à jour et essais

Installer par-dessus la version précédente avec la même signature, sans désinstaller. Vérifier les préférences, les clés et les envois en attente avant d’activer le nettoyage.

Le compte rendu signale 78 tests JVM et 3 tests Robolectric réussis. Il décrit aussi un parcours synthétique de la capture au nettoyage avec Mosquitto et OpenSSH locaux. L’APK de débogage a été construite et sa signature vérifiée. Le journal d’événements et la relecture interactive restent prévus pour les versions suivantes.

[Modifications](https://github.com/aleph00/ami2mqtt/commit/e91a8ccdf49a9721fe0e88bac4e18e6380ff2db2) · [Guide 0.4.0](https://github.com/aleph00/ami2mqtt/blob/e91a8ccdf49a9721fe0e88bac4e18e6380ff2db2/amidiag/README.md) · [Essais et points ouverts](https://github.com/aleph00/ami2mqtt/blob/e91a8ccdf49a9721fe0e88bac4e18e6380ff2db2/amidiag/REPRISE.md)

## 0.3.0-dev · 26 décembre 2026 · Code 5

**Version de développement.** La note de reprise du 22 décembre signale déjà son lancement sur le téléphone d’essai.

- Cumul des trajets entre deux publications MQTT, même sur plusieurs jours. Durée, distance et énergie sont additionnées sans compter les stationnements. Chaque trajet conserve son bilan et ses journaux.
- Ajout de deux IDX Domoticz facultatifs pour l’énergie récupérée et le nombre de trajets. Les observations héritées de la 0.2.2 sont transmises séparément avec leurs dates d’origine.
- Reprise des publications interrompues à partir des IDX restant à acquitter.
- Archivage SFTP facultatif et indépendant de MQTT. Chaque téléphone dispose de sa clé et de son sous-dossier. Reprise des transferts partiels, vérification SHA-256 et détection des conflits sans écrasement. Les journaux locaux sont conservés.
- Amélioration de la lisibilité de Vmin avec un curseur agrandi et les seuils sous la jauge.

Le compte rendu recense 62 tests JVM réussis, dont une reprise après coupure MQTT et des essais SFTP sur serveur temporaire.

[Modifications](https://github.com/aleph00/ami2mqtt/commit/9f83a78caf45ffce5cae95f809593094658eacf8) · [Note de reprise 0.3.0-dev](https://github.com/aleph00/ami2mqtt/blob/9f83a78caf45ffce5cae95f809593094658eacf8/amidiag/REPRISE.md)

## 0.2.2 · 21 décembre 2026 · Code 4

**Premier état complet de l’application Android conservé dans Git.** Les fonctions ci-dessous étaient présentes à cette date. Certaines existaient déjà dans les versions précédentes.

- Connexion Bluetooth au Vgate, démarrage manuel de la capture et reconnexion dans la même session.
- Tableau de bord avec SoC et jauge de tension minimale candidate. Le filtre 58X exclut la trame 0x593 nécessaire à cette jauge. Le filtre 5XX reste expérimental.
- Enregistrement des trames brutes et des données CSV dans des fichiers GZIP distincts, par segments de 60 secondes. Sauvegarde des bilans intermédiaires puis du bilan final.
- Publication différée vers Domoticz par MQTT. Le tampon conserve la dernière observation horodatée de chaque grandeur. Plusieurs trajets hors ligne ne sont pas encore cumulés.

Installation sur le téléphone quotidien confirmée. Le renvoi manuel de 12 valeurs a été acquitté par Mosquitto et leur arrivée vérifiée dans Domoticz. La note recense 47 tests JVM réussis.

[Premier import Android](https://github.com/aleph00/ami2mqtt/commit/69a6ea9f8852ee164c5b04bade28654986a3cfcd) · [Guide 0.2.2](https://github.com/aleph00/ami2mqtt/blob/69a6ea9f8852ee164c5b04bade28654986a3cfcd/amidiag/README.md) · [Vérifications](https://github.com/aleph00/ami2mqtt/blob/69a6ea9f8852ee164c5b04bade28654986a3cfcd/amidiag/REPRISE.md)

## 0.2.1 · Date non établie

- Correction de la gestion des espaces dans le SSID et du topic de publication Domoticz, passé de `domoticz` à `domoticz/in`.
- Pour les mesures déjà acquittées sur l’ancien topic, la commande **MQTT → Renvoyer les dernières mesures** permet de les republier avec leur date d’observation, sans refaire de trajet.

## 0.2 · Date non établie

La publication MQTT utilisait le topic `domoticz`. Le [guide de migration](https://github.com/aleph00/ami2mqtt/blob/69a6ea9f8852ee164c5b04bade28654986a3cfcd/amidiag/README.md#passage-de-la-v02-à-la-v021) documente la transition vers la 0.2.1. Le dépôt ne permet pas de dater précisément les premières versions.

## Origine du projet · 17 décembre 2026

Le [premier cahier des charges Android](https://github.com/aleph00/ami2mqtt/commit/4f71ee619a3d5215cd1e99e8abbf2726a4ebdd0f) fixe l’objectif de remplacer le PC pendant les trajets par un téléphone relié au Vgate, avec affichage, enregistrement local et publication différée. Ce jalon documentaire précède le premier import du code.
