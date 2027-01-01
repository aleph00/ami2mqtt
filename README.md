# Ami2MQTT

[English version](README.en.md)

Le dépôt regroupe [AmiDiag pour Android](amidiag/README.md), le [logger PC v3](tools/ami-can-logger-v3.py) et le projet de module autonome ESP32 pour la Citroën Ami.

[AmiAnalyzer](amianalyzer/README.md) permet d’explorer localement les archives TAR d’AmiDiag dans le navigateur, avec courbes synchronisées en temps ou en distance. Maquette interactive à tester.

Pour interpréter les captures, commencer par le [décodage CAN batterie de décembre 2026](docs/ami-can-batterie.md). Les résultats expérimentaux ne sont pas tous intégrés à l’application.

**[Mise à jour du 27 décembre · Huit sondes, limites de courant, dates de recharge complète et SOH candidat](docs/ami-can-bms-2026-12-27.md)**

## Fonctionnalités prévues pour le module ESP32

- Acquisition du niveau de batterie, de la tension et du courant de traction, de la vitesse, du kilométrage et des états du véhicule.
- Journalisation locale des mesures hors Wi-Fi.
- Publication de l’état courant et synchronisation de l’historique au retour sur le réseau domestique.
- Reprise des transferts après une interruption.

## Principes

L’interface CAN sera strictement passive, sans aucune émission vers le véhicule. L’alimentation devra protéger la batterie 12 V, avec une consommation maîtrisée et une coupure basse tension.

Le projet privilégie une architecture simple et la réutilisation du décodage d’AMI-Display lorsque cela est pertinent, dans le respect de sa licence MIT.

## État du projet

Le module ESP32 est en phase de cadrage. Aucun firmware n’est encore développé et aucun matériel n’est validé. Le choix des composants, du stockage, de l’alimentation et des garanties de synchronisation reste à arbitrer avant l’implémentation.

## Documentation

- [Journal de rétro-ingénierie CAN et UDS](docs/ami-retro-ingenierie-2026-11-29.md)
- [Analyse d’AMI-Display et architecture proposée](docs/ami-display-analysis.md)
- [Plan de développement et décisions à arbitrer](PLAN.md)
- [Consignes de contribution](AGENTS.md)

## Licence

La licence d’Ami2MQTT reste à choisir. Toute reprise de code d’AMI-Display conservera les avis de copyright et le texte de sa licence MIT, comme détaillé dans l’analyse.
