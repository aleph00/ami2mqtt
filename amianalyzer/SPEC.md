# AmiAnalyzer · Cahier des charges pour Codex

**But** — examiner a posteriori les trajets AmiDiag sur PC, en priorité sous Firefox/Linux. Ce composant de [ami2mqtt](../README.md) complète la [relecture Android prévue en 0.6](../amidiag/ROADMAP.md). La maquette est une première implémentation à valider. Les lots suivants restent des propositions.

## 1. Stabiliser le lecteur local

- Conserver le fonctionnement hors ligne sans installation, sans CDN et sans extraction de fichiers sur disque. Un TAR par trajet. Respecter l’ordre numérique des segments et les horodatages monotones. Documenter les versions reconnues. Afficher les trous, absences, doublons, segments partiels et incohérences sans inventer des mesures. Vérifier le manifeste si présent et distinguer un manifeste absent d’un échec.
- Garder le décodage des trames rapides à leur cadence originale. La Vmin et les extrêmes cohérents viennent de 0x593. Ne pas reconstruire leur écart avec des paires 0x5C0 asynchrones. Les intégrales viennent du CSV. Le filtre 58X peut exclure plusieurs signaux. Présenter les unités, le signe, la fraîcheur, la source et le niveau de confiance.
- Mutualiser d’abord des vecteurs de test entre Android et le navigateur, puis générer les constantes à partir de la [table de température](../docs/ami-5c0-temperature.csv). La maquette en contient une copie pour fonctionner depuis un fichier local. Comparer les résultats à ceux du [décodeur Kotlin](../amidiag/decoder/src/main/kotlin/fr/aleph00/amidiag/can). Examiner le décalage temporel intertrames avant toute compensation.
- Sélection multiple, courbes par unité et plage compatible, zoom horizontal et curseur commun. Garder la valeur mesurée identifiable malgré le zoom. Préserver les extrema en cas de réduction du nombre de points rendus. Ne pas interpoler les arrêts ni masquer les creux rapides. Prévoir navigation au clavier et choix explicite entre plusieurs instants d’un même kilométrage.
- Isoler la lecture lourde dans un Web Worker si nécessaire. Borner les ressources, permettre l’annulation et éviter de bloquer Firefox. Tester le changement de fichier après une erreur.

### Recette avant diffusion

- [ ] Lancer [check.mjs](check.mjs) et confronter les résultats aux vecteurs Android. Tester un filtre réduit, un TAR tronqué, une archive sans distance, un recul de compteur et un long arrêt.
- [ ] Sous Firefox, ouvrir un trajet, sélectionner Vmin, courant et SoC. Figer un creux, lire les trois valeurs et leurs âges. Basculer temps/km puis revenir au temps en conservant la mesure. Tester zoom, retour vue entière, sélection des groupes et des sondes.
- [ ] Contrôler que les données absentes ne sont pas rendues comme zéro. Vérifier l’absence de requête réseau. Ne versionner que des données synthétiques.
- [ ] Comparer les minima, énergies et distances au bilan lorsqu’il existe. Documenter tout écart, les performances et la version du navigateur.

## 2. Comparer et exporter

Superposer deux trajets sur le même parcours, avec origines réglables en temps ou en distance. Couleur par signal, style de trait par trajet, légendes distinctes. Ajouter deux curseurs pour Δt, Δkm et variation des grandeurs. Export CSV des voies sélectionnées avec unités, horodatage et indicateur de validité. Export PNG de la vue et de sa légende.

## 3. Explorer les trames

Choisir un identifiant CAN observé et des octets, puis définir ordre des octets, signe, masque, facteur et décalage. Séparer explicitement les hypothèses utilisateur des signaux du dépôt. Lecture de fichiers uniquement.

## 4. Bibliothèque locale facultative

Étudier un hébergement sur le réseau domestique avec accès authentifié en lecture seule aux seules archives autorisées du serveur. Aucun secret SFTP dans le navigateur, aucune modification ou suppression de fichier. Conserver l’ouverture directe sur PC. Ne pas démarrer de service à ce stade.
