# AmiAnalyzer · Courbes de trajet

[English](README.en.md) · [Cahier des charges et recette](SPEC.md) · [AmiDiag](../amidiag/README.md)

**Maquette interactive** pour examiner après coup une archive TAR produite par AmiDiag. Elle fonctionne localement avec un navigateur récent prenant en charge `DecompressionStream('gzip')`. Elle ne communique ni avec la voiture ni avec le serveur.

## Essai dans Firefox

1. Dans le dépôt cloné, ouvrir [index.html](index.html) dans Firefox. Depuis GitHub, ouvrir ce fichier puis utiliser **Download raw file** et ouvrir le fichier téléchargé. Conserver l’extension HTML.
2. Déposer un seul fichier `.tar` sur la page, sans le décompresser. La lecture peut prendre quelques secondes. L’ouverture d’une autre archive remplace le trajet courant.
3. Choisir les grandeurs à gauche ou charger une présélection. Les courbes compatibles partagent une échelle. Les autres graphiques sont alignés.
4. Survoler un point et cliquer pour figer la lecture. Cliquer ailleurs pour déplacer le curseur. Échap le libère. Faire glisser horizontalement sur une courbe pour zoomer sur tous les graphiques. **Vue entière** rétablit la plage initiale.
5. Pour étudier un creux, choisir **Limites**, puis **Vmin la plus basse**. Passer de Temps à Distance conserve le point figé si son kilométrage est connu. Ce raccourci cherche sur le trajet entier.

**Limites** superpose le courant (bleu) et les limites candidates en pointillés sur le même axe. DCL positive (orange), CCL inversée (vert) pour la comparer à la récupération. Le curseur conserve les valeurs brutes de 0x591. L’échelle 1:1 est une hypothèse visuelle, les unités restent à confirmer. Décochez Courant pour retrouver les deux limites brutes positives. Vmin reste sur son graphique synchronisé.

## Interprétation et limites

- Le temps est relatif au début de la capture. L’axe Distance soustrait le premier odomètre 0x581 et conserve les paliers de 100 m. Une position sans relevé depuis plus de 2,5 s est omise sur cet axe. À l’arrêt, revenir au temps pour séparer les points superposés.
- Le clic vise l’échantillon tracé le plus proche à l’écran. Chaque autre voie utilise sa dernière mesure antérieure ou simultanée, jusqu’à 2,5 s. Survoler la légende figée pour lire son âge. Les douze groupes ne sont pas échantillonnés simultanément.
- Les traits à 2,80 et 3,00 V sont des repères graphiques fixes. Les seuils configurés sur le téléphone ne sont pas importés. Les champs expérimentaux suivent les [notes CAN](../docs/ami-can-batterie.md) et les [notes BMS](../docs/ami-can-bms-2026-12-27.md). Le courant est positif en décharge.
- Le lecteur combine les trames des segments `.log.gz` avec les cumuls Wh et Ah des `.csv.gz`. Les fichiers partiels sont ignorés. Utiliser uniquement des archives personnelles complètes et de confiance. La maquette ne contrôle pas le manifeste SHA-256 et ne certifie pas la complétude. Limites de 256 Mio par TAR et 384 Mio décompressés, avec lecture en mémoire.
- Un seul trajet à la fois. Ni export ni accès direct à une bibliothèque distante à ce stade. Ne pas publier de captures privées dans le dépôt.

## Tests hors véhicule

Depuis la racine, avec Node.js 22 ou plus récent, lancer `node amianalyzer/check.mjs` pour les vecteurs synthétiques. Ajouter les chemins de fichiers TAR à la commande pour obtenir le nombre de segments, le nombre de signaux, le dernier instant, la distance, le nombre de mesures Vmin, leur minimum et le dernier cumul net en Wh. Aucun paquet à installer.
