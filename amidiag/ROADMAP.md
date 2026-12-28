# AmiDiag Android · feuille de route du 28 décembre 2026

[Spécification § 9](SPEC.md#9-prochaine-version) · [Maquette HTML](AmiDiag_HMI_Stockage.html) · [État de départ](REPRISE.md) · [Décodage BMS](../docs/ami-can-bms-2026-12-27.md)

**0.4.0 implémentée localement · recette sur appareil à faire.** Voir le [compte rendu](REPRISE.md). Le périmètre et la maquette ont été validés. L’ordre des lots et les détails de mise en œuvre ci-dessous sont proposés à Codex. Valider chaque lot séparément sur le téléphone d’essai avant déploiement quotidien.

Télécharger le HTML brut et l’ouvrir localement. Choisir un extrait, basculer entre les volets, ouvrir la roue dentée. Les instantanés illustrent les écrans. Les clés sont des exemples à ne jamais installer. Caméra, réseau, stockage et persistance sont simulés. Le sélecteur d’extraits est réservé aux essais. Reprendre le comportement dans les vues Android existantes. Ne pas embarquer le HTML ni ses valeurs fictives dans l’APK.

## Versions 0.4 à 0.6

La version 0.4 est la cible immédiate. Les versions 0.5 et 0.6 décrivent les évolutions proposées. Les exemples de recette précisent comment les tester hors véhicule.

### 0.4 · Lire la batterie en roulant

- **Conduite** — jauge Vmin prioritaire, SoC, autonomie estimée et puissance instantanée avec sens de circulation de l’énergie.
- **Diagnostic** — histogramme des 12 groupes de cellules, 8 températures et extrêmes instantanés. Conserver la capture passive, MQTT et SFTP.
- **Compléments retenus depuis la première maquette** — réglages accessibles depuis les deux volets, échange des clés par QR ou presse-papiers, nettoyage manuel et automatique facultatif.
- Le sélecteur d’extraits de la maquette sert aux essais. La relecture interactive des trajets utilisateur viendra en 0.6.

### 0.5 · Comprendre les événements du trajet

- **Journal horodaté** — enregistrer les franchissements de seuils Vmin, les épisodes de déséquilibre, les variations des limites de courant, les phases de régénération, les événements thermiques, les pertes et reprises de communication et les changements du SoH candidat. Regrouper les mesures d’un même épisode pour éviter une ligne par trame.
- **Instantané associé** — conserver l’identifiant du trajet, l’instant dans le trajet, le SoC, le courant, la puissance, Vmin et son groupe, Vmax, ΔV, les températures extrêmes et les valeurs DCL/CCL disponibles. Signaler les données absentes ou périmées. Conserver le seuil utilisé à l’époque.
- **Bilan enrichi** — rendre chaque extremum consultable avec son heure et son contexte. Distinguer le groupe au minimum de tension du groupe le plus souvent au minimum. Inclure ΔV maximal, températures extrêmes, énergies soutirée, récupérée et nette, distance et consommation.
- **Régénération et limitation** — rapprocher les observations du SoC, de la température et des limites annoncées. Distinguer récupération mesurée, autorisation éventuelle et limitation effective. Conserver les champs bruts lorsque leur interprétation reste incertaine.
- **Défauts** — séparer les événements calculés par AmiDiag des défauts diffusés sur le CAN. Ne pas présenter un franchissement de seuil comme un code défaut constructeur. Aucune requête UDS sur le véhicule.
- **Recette proposée** — après un creux de Vmin, retrouver le groupe concerné, le courant et la température à cet instant, même si les maxima de courant et de ΔV surviennent ailleurs. Conserver le bilan après nettoyage des journaux bruts.

### 0.6 · Rejouer et analyser un trajet

- **Relecture des archives** — ouvrir un trajet disponible à l’arrêt, afficher clairement le mode Relecture et réutiliser les deux volets. Proposer pause, reprise, vitesses ×1, ×2, ×5 et ×10, curseur temporel et accès direct au minimum de Vmin ou à un événement de la 0.5.
- **Analyse temporelle** — synchroniser les courbes de Vmin, courant, ΔV et DCL autour d’un événement. Examiner l’affaissement sous charge, le moment où la limite évolue et la remontée de tension lorsque le courant diminue. Montrer les lacunes de capture.
- **Recette proposée** — retrouver le même instant et les mêmes mesures à toutes les vitesses. Permettre l’ouverture d’une ancienne archive sans index d’événements. Si seuls les bilans subsistent, indiquer que la relecture nécessite l’archive. Isoler la relecture du Bluetooth, de la capture réelle, des publications MQTT et des transferts SFTP.

### Au-delà de la 0.6

Autonomie adaptative calibrée sur les trajets réels et caractérisation du vieillissement à conditions comparables de température, SoC et courant. Valider le SoH avant de l’utiliser pour corriger l’autonomie.

## Plan de réalisation de la 0.4

Les six lots ci-dessous détaillent le travail de la 0.4. Préserver les horodatages et les identifiants de session pour les versions suivantes.

### 1. Préserver la capture et installer la navigation

- Avant modification, relever les réglages existants et rejouer les tests du [guide](README.md). Conserver le service de capture, la gestion Bluetooth, les fichiers et leurs formats, la publication MQTT et l’archivage SFTP au retour sur le Wi-Fi autorisé. Les deux envois restent indépendants et facultatifs.
- Au démarrage, ouvrir **Conduite** en portrait. Un seul volet visible à la fois. Accès direct à **Diagnostic**. Roue dentée discrète, libellé accessible et cible tactile confortable sur les deux volets. Retour au volet précédent sans couper la capture.
- Six rubriques extensibles. Affichage et jauge, autonomie, Bluetooth et capture, MQTT et Domoticz, archivage SFTP, stockage du téléphone. Reprendre tous les champs et actions actuels, notamment aperçu, filtres, tests, relances et IDX. Conserver les protections des secrets. Préserver les commandes de démarrage et d’arrêt.
- **Recette** — mettre à jour sans désinstaller. Vérifier paramètres, clés, anciens trajets, files d’attente, écran verrouillé, perte et retour du Bluetooth, changement de volet et reconnexion Wi-Fi. Aucune émission CAN ni interrogation active. Les réglages de capture prennent effet à la prochaine session.

### 2. Conduite et autonomie

- Priorité à la jauge Vmin candidate de `0x593`, avec curseur, valeur et état textuel. Échelle proposée 2,50 à 4,20 V. Rouge sous 2,80 V, orange de 2,80 inclus à 3,00 V exclu, vert à partir de 3,00 V. Garder les réglages existants et vérifier leur ordre. Repères utilisateur sans valeur de seuil constructeur.
- Si mesure périmée, absente ou exclue par le filtre 58X, griser la jauge, retirer le curseur et afficher « — V » avec la cause. Respecter les règles de fraîcheur par signal. Ne jamais modifier automatiquement le filtre pour faire apparaître Vmin.
- Afficher le SoC BMS et les km estimés jusqu’à la réserve. Un seul complément au choix, puissance instantanée avec sens traction/récupération, températures mini/maxi ou aucun. Pas de défilement nécessaire pour les valeurs principales.
- Sur 15 minutes glissantes, diviser l’énergie nette en Wh par la distance en km, récupération déduite. Pour reproduire la maquette, utiliser `Wh restants = capacité effective (Ah) × 44 × max(0, SoC − réserve) / 100`, puis arrondir les km par défaut. Réserve initiale 10 %, capacité initiale proposée 88,8 Ah, toutes deux réglables. La tension de 44 V est une approximation et les 88,8 Ah proviennent d’une pente du SoC. Ne pas multiplier une seconde fois par le SoH candidat.
- **Recette** — tester les bornes exactes, la liaison perdue, la reprise, la récupération, le démarrage sans historique, la distance nulle et la réserve atteinte. Afficher « Calcul en cours » ou « — » si les données manquent ou si la consommation nette est nulle ou négative. À la réserve, afficher 0 km si le SoC est valide. L’estimation ne prédit pas une coupure sous charge.

### 3. Diagnostic passif

- Afficher tension et courant pack, 12 barres sélectionnables avec numéro et tension, 8 sondes avec extrêmes. Signaler les données incomplètes ou anciennes. Distinguer les six paires successives de `0x5C0` du min, max, groupes et ΔV issus d’une même trame `0x593`.
- Détails repliables pour trajet, énergie nette et récupérée, consommation, point observé et valeurs expérimentales. Marquer SoH candidat, limites DCL/CCL brutes, date présumée et compteurs sans unité confirmée. Ne pas déduire de cycles ni de puissance autorisée. Distinguer récupération observée et autorisation supposée.
- **Recette** — rejouer hors véhicule les extraits en côte, à 2,82 V, à 2,69 V, en récupération et hors liaison. Vérifier les groupes extrêmes sans supposer que le groupe 12 est toujours le minimum. Afficher uniquement les défauts réellement disponibles et documentés. En leur absence, indiquer « Codes indisponibles ». Aucun diagnostic actif.

### 4. Échange des clés dans Archivage SFTP

- **Serveur vers téléphone** — scanner ou coller le champ OpenSSH `SHA256:…` depuis une source de confiance. Associer explicitement ECDSA P-256 ou RSA. Afficher l’empreinte complète et demander confirmation avant tout remplacement. Conserver le contrôle de clé d’hôte à chaque connexion.
- **Téléphone vers PC** — afficher le QR de la ligne publique OpenSSH, son empreinte et le bouton Copier pour les PC sans webcam. Documenter l’ajout à `authorized_keys`. Réutiliser la clé RSA 3072 propre au téléphone. La clé privée reste dans Android Keystore.
- **Recette** — tester les deux directions avec des clés de test, la permission caméra refusée, un QR invalide, une annulation, un changement de type et un hôte différent. Aucun import silencieux. Le refus caméra laisse le copier-coller disponible. Aucun secret dans les journaux.

### 5. Nettoyage manuel puis automatique

Commencer par une fonction commune qui liste chaque trajet, sa taille et son motif de protection. La tester sans suppression, puis raccorder la sélection manuelle et enfin le déclenchement automatique.

1. **Manuel** — accessible même avec « Jamais ». Filtre d’âge indépendant, sélection individuelle ou de tous les éléments éligibles, volume récupérable et confirmation explicite. Afficher aussi les trajets protégés avec leur motif. Permettre l’épinglage et le désépinglage.
2. **Automatique** — « Jamais » par défaut, y compris après migration ou réglage invalide. Sinon 7, 15, 30, 60 ou 90 jours révolus depuis la fin du trajet, avec comparaison stricte au délai choisi. Afficher une estimation du prochain passage. Exécuter après synchronisation SFTP sur Wi-Fi autorisé, hors capture. Relire le réglage avant suppression. « Jamais » annule aussi les tâches automatiques en attente.
3. **Dans les deux modes** — exiger une session terminée, non épinglée, sans lecture, capture, transfert, conflit, erreur ou publication en attente. Protéger les sessions interrompues, les fichiers partiels et les dates douteuses. Vérifier que les fichiers locaux correspondent toujours au manifeste et revérifier le SHA-256 de l’archive finale sur la bonne destination. Le reçu `sftp.json` seul ne prouve plus sa présence. Si le serveur est indisponible ou si un contrôle échoue, conserver les fichiers.
4. **Suppression limitée** — revalider sous exclusion mutuelle juste avant d’effacer les seuls journaux locaux concernés. Préserver bilans, manifestes, reçus, données MQTT nécessaires et archives distantes. Mémoriser le résultat par session, éviter tout nouvel envoi indu et reprendre proprement après interruption. Afficher le volume réellement libéré et les exclusions.

**Recette** — avec les exemples HTML, le filtre manuel de 30 jours donne 4 trajets et 29,8 Mo. Les choix automatiques Jamais, 7, 15, 30, 60 et 90 jours donnent respectivement 0, 4, 4, 4, 2 et 1 trajet. Ajouter des tests sur répertoire temporaire avec serveur de test pour les limites d’âge, la perte réseau, un fichier modifié, une archive disparue, un changement de destination, un redémarrage, la désactivation avant exécution et une reprise de capture. Vérifier que MQTT désactivé sans envoi en attente ne bloque pas SFTP.

### 6. Livraison

- Rejouer les tests unitaires et d’intégration existants, compiler l’APK de test, vérifier la migration et l’affichage portrait sur petit écran. Tester un trajet complet jusqu’aux deux envois et au nettoyage sur données jetables. Consigner ce qui a réellement été testé, mettre à jour les guides français et anglais et le document de reprise.
- Vérifier que la 0.4 reste utilisable sans les fonctionnalités prévues pour les versions suivantes.
