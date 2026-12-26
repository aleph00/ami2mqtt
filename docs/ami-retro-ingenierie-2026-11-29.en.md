# Citroën Ami — CAN and UDS reverse engineering

[Version française](ami-retro-ingenierie-2026-11-29.md) · [English home](../README.en.md)

> **26 December 2026 update.** The [four-capture analysis](ami-can-batterie.en.md) revises the initial hypotheses in sections 4 and 11 for 0x591, 0x593, 0x594 and 0x5C0. The v3 logger was subsequently used for the 6 December recording.

29 November 2026 session, 2021 Ami, Ami2MQTT project. This expanded field log records empirical observations. The hypotheses do not constitute a manufacturer specification.

## 1. Test environment

- Vgate iCar Pro 2S Bluetooth, ELM327-compatible.
- Mageia Linux, `/dev/rfcomm0`, 38400 baud, PySerial 3.5.
- Minicom: `sudo minicom -D /dev/rfcomm0 -b 38400 -8 -o -C ami-can.log`.
- Hardware and software flow control disabled.
- Standard 11-bit CAN at 500 kbit/s (ATSP6).
- The historical UDS session took place while stationary with ignition on and READY off. Passive data was also collected on the road.

## 2. UDS diagnostic session

| Request CAN ID | Response CAN ID | DTC count |
|---|---|---:|
| 752 | 652 | 6 |
| 7E7 | 7EF | 9 |

Pairs 7E0/7E8 through 7E6/7EE did not respond to 1901FF. The ECUs’ functions remain unconfirmed.

ELM configuration recorded during the diagnostic session:

```text
ATE0
ATL1
ATS1
ATH1
ATSP6
ATSH752
ATCRA652
ATFCSH752
ATFCSD300000
ATFCSM1
ATCFC1
ATCAF1
```

The second ECU used 7E7 in place of 752 and 7EF in place of 652.

| Request | Result |
|---|---|
| 1901FF | DTC count returned by both |
| 1902FF | DTC list returned by both |
| 1904xxxxxxFF | Snapshot on 752. Reply without a snapshot for P061A-97 on 7E7 |
| 22xxxx | Read data identifier (DID) |
| 1903 | Unsupported on 752 |
| 1906xxxxxxFF | Unsupported on 752 |

7E7 may return 7F 19 78 (Response Pending) before a positive response.

7E7 identification: F180 = 01 followed by V04.07.02_RC01. F188 = SVA-PSA-O2CVC3. F18C was readable (identifier omitted). F181, F187, F189, F191, F194, F197, D400, D40F, D411 and D420 returned NRC 31.

## 3. ECU 752 data identifiers

Big-endian. CAN and dashboard readings corroborate these empirical conversions.

| DID | Signal | Conversion |
|---|---|---|
| D400 | Auxiliary voltage | UINT16 × 0.1 V |
| D40F | Traction battery SOC | UINT16 × 0.1% |
| D411 | Traction voltage | UINT16 × 0.1 V |
| D420 | Traction current | (UINT16 − 32768) × 0.1 A |
| DBA2 | Odometer | UINT32 × 0.1 km |

D420 is positive during discharge. The exact voltage measurement point is unknown.

| Undecoded DID | Length in bytes | Last raw value |
|---|---:|---|
| D401 | 1 | 00 |
| D402 | 1 | FC |
| D403 | 1 | 01 |
| D404 | 1 | 00 |
| D405 | 1 | 02 |
| D406 | 1 | 00 |
| D407 | 1 | 00 |
| D408 | 1 | 01 |
| D409 | 1 | 04 |
| D40A | 1 | 02 |
| D40B | 2 | 0027 |
| D40C | 2 | 0013 |
| D40D | 2 | 01F3 |
| D41C | 2 | 3FFF |
| D41D | 2 | 3FFF |
| D41E | 2 | 7FFF |

D40B and D40C were strongly correlated in snapshots. D40D stayed at 499. The D400–D489 survey yielded 20 positive responses and 118 NRC 31 responses from 138 requests. D48A–D4FF were untested. All readable DIDs already appeared in snapshots.

On 752, 1904xxxxxxFF returned 84-byte snapshots, record 01, 21 DIDs (0x15) including DBA2. Status 0x28 indicates confirmed and failed since clearing. Status 0x20 indicates failed since clearing. Neither status has the current failure bit set.

## 4. Periodic CAN traffic

### 0x580 — energy telemetry (verified)

Period about 100 ms. Example: `580 F3 FF 51 13 0A 63 13 00`.

| Bytes (zero-based) | Type | Conversion |
|---|---|---|
| 0–1 | INT16 LE | × 0.1 A, negative on discharge |
| 2–3 | UINT16 LE | × 0.01 V |
| 4 | Unknown | Possibly temperature, unverified |
| 5 | UINT8 | SOC in % |
| 6–7 | Unknown | To be determined |

The example gives −1.3 A, 49.45 V and 99% SOC. The sign is opposite to D420. The external DBC current offset conflicts with the observed signed encoding. Do not copy it unchanged.

### 0x581 — odometer and speed

Period about 1 s. The DBC specifies bytes 4–6 as UINT24 LE × 0.1 km and byte 7 as UINT8 in km/h. Logger v2 uses this interpretation, consistent with DBA2. The DBC marks IDs as extended while the captures use 11-bit IDs.

### 0x582 — charger

The DBC describes bytes 0–1, UINT16 LE, as remaining time, without specifying a unit. 0xFFFF was observed outside charging. The v3 logger’s assumption of seconds is unconfirmed.

### 0x593 — candidate cell voltage

Example: `593 9A 01 10 68 06 A0 20 00`. Bytes 0–1 as UINT16 LE × 0.01 V give 4.10 V. Stationary readings were 4.09–4.10 V, compared with a pack mean of 49.45/12 = 4.121 V.

The available DBC calls this BMS_12V_Batt_Voltage with a factor of 1. A later lead suggested cell voltage in a [GoingElectric discussion](https://www.goingelectric.de/forum/viewtopic.php?lang=en&t=95018), pending verification against the original text. This session alone established neither the signal’s identity nor its role as a minimum. Avoid a definitive minimum-voltage MQTT name. B5 also varied (90/A0/B0/C0). The 58X road capture excluded 593.

### 0x594 — candidate temperatures

Example: `594 0B 00 05 0C 00 08 02 00`. The DBC gives UINT16 LE at bytes 0–1 and 3–4, factor 1. Values 11 and 12 were plausible ambient temperatures in °C. Signedness, offset and sensor locations remain open.

### Inventory of 28 identifiers

| Approximate period | Hex IDs |
|---|---|
| 10 ms | 012, 024, 03C, 050, 05A, 05E, 060, 715 |
| 20 ms | 5C0 |
| 100 ms | 1B0, 580, 586, 589, 58A, 58B, 703, 710–714 |
| 400 ms | 4E2 |
| 1 s | 581, 582 |
| Variable | 590–594 |

The file combines several filtered phases. ID 590 showed 22 subtypes distinguished by B6. Anonymised examples include `06 05 00 56 34 45 10 00` and `00 00 00 17 03 21 90 00`. Possible BCD dates and identification data remain unverified. The initial hypothesis for 591 was charger percentage, undocumented in the DBC. ID 592 was undecoded.

### Passive monitoring

```text
ATCAF0
ATCFC0
ATCSM1
ATCRA580
ATMA
```

A character stops ATMA. ATCRA59X worked on the Vgate. ATCRA5XX was planned for v3 and still needed testing at that point. Verify effective silent mode. The filter reset sequence is ATCRA, ATCF000, ATCM000. An adapter may still transmit CAN ACKs even when there are no application requests.

## 5. Energy measurements

Initial heater comparison: 49.45 V / 1.3 A versus 48.96 V / 17 A. Additional load about 768 W and apparent resistance about 31 mΩ (non-simultaneous frames).

Recorded stationary test: 182.8 s, 1,828 samples, SOC 97%, two heater cycles. Mean power was about 65–67 W with the heater off and 873 W with it on. Estimated apparent resistance was about 19 mΩ short-term and 25 mΩ after settling.

58X-filtered road test, from the session analysis: 15,026 samples, SOC 97→72%, net energy 995 Wh, peak current 226.7 A, minimum voltage 41.51 V. Decoded distance 12.1 km, about 8.22 kWh/100 km at the battery. Estimated apparent resistance 19–23 mΩ over this SOC range. SOC transitions suggest about 3.99 kWh by extrapolation. This does not measure SOH. Reproduce the results from the original CSVs before using them as a measurement reference.

An incident snapshot at 44% SOC showed 34.7 V and 205.7 A. Possible explanations include imbalance, a weak cell group, a resistive connection or measurement error. No diagnosis has been established. Never deliberately trigger a STOP fault on the road.

## 6. BMS research

Leads include E4V as manufacturer, NMC chemistry on early cars, 12 series groups and a stated 120 Ah capacity. Sources disagree on parallel topology (2P or 3P). Verify the specific variant and do not extrapolate to newer LFP versions.

- [GoingElectric reverse engineering discussion](https://www.goingelectric.de/forum/viewtopic.php?lang=en&t=95018)
- [Stwoowts — Citroen-Ami-Opel-Rocks-e-OBD](https://github.com/stwoowts/Citroen-Ami-Opel-Rocks-e-OBD)
- [AMI-Display](https://github.com/flrahe/AMI-Display)
- E4VDiag was mentioned as a dedicated diagnostic tool. Access and protocol are unknown.

These leads require verification. No manufacturer documentation was obtained for the balancing algorithm. Disconnecting mains shortly after charging might interrupt balancing if the BMS requires mains presence. This is unproven. Observe the end of normal charging under supervision and compare cell voltages before and afterwards if available.

## 7. Tools and architecture

Local session files (original inventory, kept outside this report): ami-can.log, ami-uds-scan.py/json, ami-did-scan.py/json, essai-chauffage-01.csv/log, essai-roulage-02.zip, ami-can-logger.py, ami-can-logger-v2.py, ami-can-logger-v3.py.

V1 handled 580 and energy. V2 added 581, speed and distance. V3 added the 5XX filter, Ah, candidate 582/591/593/594 signals and raw data. CSV rows follow 580. At this stage v3 still awaited vehicle testing. Close Minicom before use.

Proposed architecture: dual CAN ESP32 (candidate Waveshare ESP32-S3-CAN-2CH), local storage and MQTT when Wi-Fi returns. See the [board documentation](https://docs.waveshare.com/ESP32-S3-CAN-2CH). Verify SD GPIO availability, automotive power, disabled termination and listen-only mode on both controllers. Use a shared time base.

Reports mention secondary networks on OBD pairs 3/8 and 10/11. Pinout, polarity, bitrate and electrical interface remain unconfirmed. Do not connect before manufacturer verification. Software multiplexing on the Vgate remains unconfirmed. Consider a physical adapter only after validation. Never bridge the buses.

## 8. Original work list

- [x] Access CAN, SOC, current and voltage.
- [x] Read UDS DTCs and snapshots and automate the Linux surveys.
- [ ] Validate v3 and stationary 5XX capture.
- [ ] Identify 593/594 signals by correlation and documentation.
- [ ] Obtain individual, minimum and maximum voltages, temperatures and SOH.
- [ ] Formally identify the ECUs and secondary networks.
- [ ] Characterise Ah capacity and apparent resistance against SOC and temperature.
- [ ] Validate dual CAN architecture and storage.
- [ ] Integrate only verified decodings into Ami2MQTT.

The historical UDS session was read-only with the vehicle stationary. Do not clear DTCs or reproduce STOP on the road. Raw captures and personal identifiers stay local.

## 9. Hardware — standalone dual CAN interface

### Proposed architecture

Candidate board: [Waveshare ESP32-S3-CAN-2CH](https://docs.waveshare.com/ESP32-S3-CAN-2CH). It combines an ESP32-S3, two CAN interfaces (native TWAI and external SPI controller), a quoted 7–36 V supply input, RTC, Wi-Fi, Bluetooth and USB. Check exact revision, isolation and free GPIOs before purchase. Vehicle suitability is unverified.

- CAN 1 on the main OBD network, pins 6/14.
- CAN 2 on a secondary network, subject to manufacturer confirmation of the pair and polarity.
- OBD pin 16 (+12 V) was initially considered for prototype power only. The final concept uses ignition-switched power and an internal battery (section 10).
- Local SPI microSD storage if pins and SPI sharing permit.
- Common monotonic timestamps for both streams and RTC for absolute time.
- USB transfer to a Linux PC during tests, then MQTT sync over home Wi-Fi.

### Integrated option

| Quantity | Component | Notes |
|---:|---|---|
| 1 | Waveshare ESP32-S3-CAN-2CH | Candidate dual CAN board with onboard power supply |
| 1 | 16-pin male OBD2 breakout cable | Check all required pins are actually wired |
| 1 | 3.3 V logic SPI microSD module | Check free GPIOs and board schematic |
| 1 | 16 or 32 GB high-endurance microSD | Repeated logging |
| 1 | Fuse holder and 1 A fuse | Near supply takeoff, confirm rating against load and wiring |
| 1 | Power switch | Physical disconnection while parked |
| 1 set | Terminals, wire, sleeving and fasteners | Insulation and mechanical protection |

A separate DC/DC converter is unnecessary for the prototype if the onboard input is suitable. A permanent installation may require extra automotive protection.

### Separate-module alternative

| Quantity | Component |
|---:|---|
| 1 | ESP32 DevKit |
| 1 | 3.3 V compatible CAN transceiver (SN65HVD230 for prototyping) |
| 1 | MCP2515 with 3.3 V compatible transceiver and SPI interface |
| 1 | Protected 12 V to 5 V DC/DC converter |
| 1 | SPI microSD module and card |
| 1 | OBD cable, fuse, switch and accessories |

Initial estimate €35–55 excluding shipping. No verified price for the integrated board.

### Safety and validation

- Disable onboard 120 Ω terminators when tapping existing buses.
- Never bridge the networks. Check electrical interface, bitrate, pinout and polarity before any secondary connection.
- Set both controllers to listen-only from initialisation. Check for transmissions at startup and reset. Prefer hardware TX inhibition where available.
- Check reverse polarity protection, automotive transients, undervoltage and standby consumption. A TVS or 7–36 V range alone does not establish automotive qualification.
- Validate on the bench, then stationary, covering sustained rate, dropped frames, timestamps, SD writes, power loss and file recovery.
- Include low-voltage cutoff and a sleep strategy to protect the auxiliary battery in a permanent installation.

### Possible extensions

Full binary logging of bus number, ID, DLC, data and timestamp, loss counters, a circular recorder with event-triggered retention, offline decoding and MQTT publication of verified signals only. Neither firmware nor a dual CAN assembly has been validated.

## 10. Proposed independent supply using switched ignition power — 4 December 2026

Revisit after investigating STOP. This requirement supersedes permanent OBD pin 16 power for the final installation in section 9.

- Take vehicle power only from a fused ignition-switched feed with an automotive transient-rated DC/DC converter. No permanent 12 V draw or backfeeding.
- Recharge the internal battery during trips. Use a chemistry-specific charger, protection and a power path that transfers without resetting. Single-cell LiFePO4 is a candidate. Size capacity and charge current after measurement. Prevent charging outside the permitted temperature range.
- With ignition off, use the internal battery for passive capture during and after traction charging if CAN remains active. Deep sleep on bus inactivity. Wake from switched power or CAN activity using a compatible transceiver without transmitting or inadvertently waking the car.
- Save to SD and shut down safely on low internal battery. Report its state, use Wi-Fi only as needed and check for parasitic powering through CAN or other interfaces.
- Measure capture and sleep current and daily energy balance for about 50 minutes of driving and several hours of charging and post-charge time. Compare the integrated board with low-power alternatives before deciding. No purchase or development has started for this option.

## 11. Dynamic current limits — research question from 6 December 2026

Look for DCL (Discharge Current Limit) and CCL (Charge Current Limit) if the BMS or traction controller broadcasts them. Start offline with the 58X/59X frames from the local essai-roulage-03 recording. No new road test or CAN transmission is needed.

The initial analysis reported a plateau near 110 A for about 45 s on a climb 4–4.5 km before stopping (SOC around 52–54%, falling speed) and regeneration up to about 59 A near the end. Accelerator position is unconfirmed. Terrain and traffic may explain some of the behaviour. Reproduce the figures from the captures. They alone establish neither BMS derating nor a regeneration limit.

Look for fields and status bits correlated with changes in the apparent ceiling. Compare measured current, pack voltage, candidate cell voltages and temperatures, SOC and speed. Distinguish a current setpoint from a measurement or another correlated quantity. Check byte order, sign, scale, multiplexing and freshness. Validate on independent normal charging and existing trip captures. Do not publish a signal as CCL/DCL before validation. A limit may be absent from the captured network. Keep monitoring strictly passive.
