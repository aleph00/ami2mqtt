# Ami2MQTT development plan

[Version française](PLAN.md) · [English home](README.en.md)

## Starting point

The desk review of AMI-Display commit `676572601d362af6f5e8e322788daf0afe132425` is complete. At this stage the ESP32 project has no firmware or hardware test results. See the [technical review and sources](docs/ami-display-analysis.en.md).

- Reusable after extraction: `0x580`, `0x581` and `0x713` decoding, Wi-Fi/MQTT connection handling, RTC/NTP principles and signal expiry.
- Rework and validate charging heuristics, energy integration, range estimates and temperatures.
- Develop guaranteed passive reception, robust measurement logging, deferred transfer, acknowledgement and deduplication, monitoring, 12 V protection and power management. Existing `.trc` files and `state.json` do not provide an MQTT queue.

## Decisions before implementation

| Decision | Initial proposal | Implications and information needed |
|---|---|---|
| Hardware | Low-power, headless ESP32 with hardware transmit inhibition | What is already available? Check part numbers, pinout and errata before purchase or wiring. |
| Power and return home | Protected permanent 12 V feed, bounded sync window, hardware cutoff | Compare with ignition-switched power. Establish supply point, battery type, longest parking period and charging monitoring needs before setting thresholds. |
| Signals and rate | SOC, traction voltage and current, speed, odometer, gear, READY and reported range at 1 Hz plus events | Establish maximum time offline and acceptable loss. Temperatures, energy and estimated range are optional. |
| Storage | LittleFS for small volumes, microSD for longer offline periods | Size capacity, endurance, flush interval and quota. By default protect unacknowledged data and report logging stops. Destructive rotation requires a decision. |
| Sync guarantee | Keep PubSubClient and add a home consumer that acknowledges durable writes | Approve the home service or select a QoS 1 client and define the expected guarantee. Expect and deduplicate repeats. |
| Timestamps | NTP UTC, session and sequence, monotonic time, RTC if offline absolute time is required | Is unknown time after an offline start acceptable? |
| Local MQTT | Per-device namespace, retained state, separate history, Last Will and authentication | Specify Mosquitto address and port, ACLs, TLS, history consumer and possible evcc compatibility. Keep secrets out of Git. |
| Licence | MIT for easy reuse | Confirm the new repository’s licence. Retain all MIT obligations on reused code regardless. |

Passive CAN, 12 V protection, leaving upstream unchanged and obtaining explicit approval before committing or pushing are already agreed.

## Steps after decisions

1. **Short specification.** Settle the bill of materials, power and CAN schematics, energy budget, signals, journal format, retention and MQTT/ACK contract. Quantify loss limits and operating times.
2. **Isolated electrical bench.** Check protections, undervoltage and hysteresis, current draw, transceiver, TWAI listen-only mode, boot, reset and power loss. Require no dominant contribution, ACK or error frame on the bench bus before vehicle installation.
3. **Minimal software extraction.** Import only necessary parts with licences. Keep decoding independent of M5. Validate ID, DLC, RTR, format, units and freshness. Test known vectors, valid zeroes, invalid frames and DBC/code differences.
4. **Durable journal.** Support sampling, sessions, sequence numbers, valid or unknown time, segments, integrity checks, quota and a power-loss-resistant cursor. Recover from truncated writes without losing earlier segments. Bound and document possible RAM loss.
5. **MQTT and sync.** Implement authentication, state, Last Will, rate-limited replay, acknowledgements after durable storage, home-side deduplication and removal of acknowledged segments only. Test missing Wi-Fi, stopped broker, interrupted transfer, lost ACK and full storage. Maintain capture and resume without gaps in already durable data.
6. **Ami validation.** After bench validation, confirm wiring and frames during driving, charging and shutdown. Compare readings and measure parking and return-home behaviour. Verify passivity and the 12 V budget. Document data limitations.

The ESP32 MVP excludes a display, Bluetooth, cloud, OTA, active diagnostics, charging control, advanced battery health analysis and continuous raw CAN retention. Scheduling depends on hardware and power decisions.
