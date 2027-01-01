# Ami2MQTT

[Version française](README.md)

This repository brings together [AmiDiag for Android](amidiag/README.en.md), a [PC logger](tools/ami-can-logger-v3.py) and a proposed standalone ESP32 module for the Citroën Ami.

[AmiAnalyzer](amianalyzer/README.en.md) is a browser-based prototype for exploring local AmiDiag TAR archives with synchronized time and distance plots.

**Looking for battery data?** Start with the [December 2026 CAN decoding notes](docs/ami-can-batterie.en.md). They include example frames, a Python decoder for the twelve candidate cell-group voltages and cross-checks from four recordings of a 2021 Ami. Some findings have yet to make it into the app.

**[27 December update · Eight temperature channels, current limits, full-charge dates and candidate SOH](docs/ami-can-bms-2026-12-27.en.md)**

## Planned features for the ESP32 module

- Record battery state of charge, traction voltage and current, speed, odometer and vehicle status.
- Log trips locally when Wi-Fi is unavailable.
- Publish the current readings to a local Mosquitto broker and sync the trip history when the vehicle returns home.
- Resume interrupted transfers.

## Design principles

The CAN interface must remain strictly passive, with no transmission to the vehicle. Protect the 12 V battery by limiting power consumption and providing a hardware undervoltage cutoff.

Keep the design simple and reuse relevant parts of AMI-Display’s decoder where appropriate, subject to its MIT licence.

## Project status

The ESP32 module is at the design stage. No firmware has been developed or hardware validated for that module. Component selection, storage, power supply and sync guarantees remain open.

## Documentation

- [CAN and UDS reverse engineering log](docs/ami-retro-ingenierie-2026-11-29.en.md)
- [AMI-Display review and proposed architecture](docs/ami-display-analysis.en.md)
- [Development plan and open decisions](PLAN.en.md)
- [Contribution guidelines (French)](AGENTS.md)

## Licence

Ami2MQTT has yet to select a licence. Any code reused from AMI-Display will retain its copyright notices and the MIT licence text as described in the review.
