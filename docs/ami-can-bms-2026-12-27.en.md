# 2021 Ami · CAN field notes, 27 December 2026

[Version française](ami-can-bms-2026-12-27.md) · [Voltage decoding and test vectors](ami-can-batterie.en.md) · [English home](../README.en.md)

**Two findings to check on other vehicles.** The date on page `0x91` of `0x590` tracks known full charges. Eight analogue channels in `0x5C0` reproduce the coldest and hottest sensor indices reported in `0x594`.

Offline analysis of passive recordings from one Ami. Five drives on 6, 21, 24, 25 and 26 December, a 23-second stationary recording on 22 December and a 29 November capture for the dates. Each frame has eight data bytes B0–B7. LE means little-endian. Limit units remain unconfirmed. These observations provide no driving or protection thresholds. Do not transmit to the vehicle.

## 0x590 and 0x582 · Dates, capacity and counters

B6 selects a page in the 75,680 December frames with ID `0x590`. On page `0x91`, decode B3–B5 as BCD (DD MM YY). For example, the second triplet in `09 03 21 22 12 26 91 00` gives 22 December 2026. Validate BCD digits and calendar dates. The stored date can precede the capture.

| Dec | SOC transitions (%) | Extrapolated Ah | 0x582 B6 = 0x590/41 B0 | 0x91 date | 0x43 | 0x44 |
|---|---|---:|---:|---|---:|---:|
| 6 | 73 → 42 | 88.68 | 76 | 05/12/26 | 7834 | 55066 |
| 21 | 62 → 38 | 88.67 | 76 | 20/12/26 | 7897 | 55876 |
| 22 | — | — | 75 | 22/12/26 | 7899 | 55898 |
| 24 | 35 → 19 | 88.75 | 75 | 22/12/26 | 7903 | 55948 |
| 25 | 65 → 37 | 89.00 | 75 | 22/12/26 | 7907 | 55970 |
| 26 | 99 → 51 | 88.77 | 75 | 26/12/26 | 7909 | 56005 |

- **Last full charge, strong evidence.** The dates match the owner’s records, including 29 November. The partial charge before the drive on the 25th leaves the date at 22 December. No recording during charging shows when the date was written. Clock location and power supply remain unknown.
- **Fixed dates.** B0–B2 on `0x91` and B3–B5 on `0x90` suggest 9 and 17 March 2021. A [pre-delivery document, section 5.1](https://it.scribd.com/document/876611176/AMI-O2-E1AB01QLP0-4-07-01-2021-Nota-Organizzazione-Lancio-Commerciale-Ami-100-Elettrica) mentions setting the warranty start date with E4V software. Which events the dates represent remains open. Pages `0x70–0x76` and `0x80–0x81` are stable. No link to a software version has been established.
- **Candidate SOH.** All 7,362 frames of `0x582` and 1,035 instances of page `0x41` agree within each session. The value fell from 76 to 75 between 21 and 22 December at unchanged odometer and SOC rising from 38 to 100%. One transition cannot establish SOH or recalibration.
- **Apparent SOC scale.** Integrate signed current from `0x580` in net Ah. Use the first downward crossing of each integer between the endpoints above and calculate `100 × ΔAh / Δpercentage points`. The five estimates average 88.77 Ah, about 74% of a 120 Ah reference. This slope does not measure physical capacity. It did not fall when the candidate field changed from 76 to 75.
- **Possible counters.** Columns `0x43` and `0x44` are LE(B0,B1) on each page. The latter increased by 22 from the 21st to the 22nd for 22.25 Ah drawn, then by 35 from the 25th to the 26th for 28.00 Ah drawn. Units are unknown. Do not report equivalent cycles from this field.

## 0x591 · Regeneration and candidate discharge limit

**B0, candidate charge current limit (CCL).** On the 26th, minimum temperature first reached 15 °C at 85% SOC. B0 stayed at zero for another 166 s, then rose to 20 at 80% SOC. The ramp from 20 to 50 started at 65% SOC on both the 25th and 26th. At lower SOC on the 6th, 21st and 24th, B0 switched from 0 to 50 within 0.2 s of reaching 15 °C in the raw frames. Associated CSV timestamps differ slightly. This suggests joint temperature and SOC conditions. Preserve raw readings, including 105.

**LE(B2,B3), candidate discharge current limit (DCL).** Time from capture start to first downward step. Vmin is the lowest `0x593` value in the preceding second. Recovery starts at the first upward step.

| Dec | Start (s) | SOC (%) | Vmin (V) | Raw DCL | Recovery after (s) |
|---|---:|---:|---:|---|---:|
| 6 | 844.36 | 54 | 2.87 | 192 → 132 | 57.00 |
| 21 | 338.70 | 56 | 3.31 | 264 → 192 | 30.02 |
| 21 | 996.76 | 40 | 3.24 | 264 → 192 | 30.00 |
| 24 | 117.89 | 34 | 3.19 | 264 → 192 | 30.01 |
| 24 | 305.90 | 28 | 3.01 | 264 → 192 | 30.03 |
| 24 | 476.92 | 22 | 2.79 | 264 → 192 | 29.99 |
| 25 | 1293.76 | 38 | 3.39 | 264 → 156 | — |

- Five ramps to 192 take steps of 6 units per second, reach 192 at +11 s and start recovering at +30 s, even when current has reversed in the meantime. On the 6th, upward ramps start at +57, +120 and +150 s. On the 25th there was no recovery before shutdown. On the 26th the field stayed at 264 despite a 10 s average near 220 A.
- At 481.17 s on the 24th, Vmin reached 2.69 V with the field still at 234. Current averaged about 200 A over the preceding 0.5 s. This field alone cannot predict undervoltage or explain a STOP warning. No 30, 120 or 150 s timer was confirmed in `0x5C0`.
- Levels 132, 156, 192 and 264 correspond to 1.1, 1.3, 1.6 and 2.2 C assuming amperes and a 120 Ah reference. There is no evidence that the algorithm uses this reference or ignores ageing. A single threshold on Vmin, average current or heating rate fails to reproduce these events.

## 0x5C0 and 0x594 · Eight candidate temperature channels

`mux = B7 >> 3`, `bank = B3 >> 6`, `X = B2 + 256 × (B3 & 63)`, `Y = (B4 >> 3) + 32 × B5`. Mux values are decimal. Ignore other combinations for this decoder. Timestamp channels separately.

| Bank | 9 X | 10 Y | 10 X | 11 Y |
|---|---|---|---|---|
| 1 | T1 | T2 | T3 | T4 |
| 2 | T5 | T6 | T7 | T8 |

Example `38 31 55 57 A0 BA AC 55` → bank 1, mux 10, raw T2 = 5972, raw T3 = 5973. Raw values fall as temperatures rise. Physical sensor locations remain unknown.

For each of 73,385 frames of `0x594`, take the nearest sample of each channel within the session, possibly in the future (offline analysis). The highest raw value identifies the coldest sensor B2 in 72,177 cases (98.4%). The lowest identifies the hottest B5 in 68,196 cases (92.9%). B0 and B3 appear to carry integer minimum and maximum temperatures. T4 is coldest at all seven events and throughout the drives on the 21st, 24th and 25th.

**[Experimental calibration table](ami-5c0-temperature.csv).** For each integer threshold, select the raw cut-off that minimises classification errors for both extremes against B0 and B3. Interpolate linearly between thresholds. Flag out-of-range readings outside the table. The digital step of roughly 0.01 °C does not establish physical accuracy.

Leaving one drive out of calibration at a time, the integer parts matched the two BMS readings in 91.6% of comparisons. For this test only, a cubic fit to the training thresholds extended the curve at the ends. Accuracy fell to 85.2% on the 6th, the only drive below 9 °C. The published table uses all five drives.

On the 6th, B6 of `0x594` went from 1 to 2 at 842.30 s as B0 reached 10 °C, 2.06 s before the DCL drop. Only one crossing was recorded. Over the preceding 30 s, the eight-channel mean rose at 0.67–1.29 °C/min across events. On the 26th it reached 0.88 °C/min without a drop.

Across 366,927 frames of `0x5C0`, repeated B2–B7 payloads always had identical B0–B1. An integrity check is plausible. Mux values 16, 18 and 19 carry twelve channels inversely correlated with pack voltage. Their purpose is unknown.

## Energy at the pack terminals

| Dec | km | Drawn (Wh) | Recovered (Wh) | Net (kWh/100 km) |
|---|---:|---:|---:|---:|
| 6 | 12.2 | 1160.1 | 4.4 | 9.47 |
| 21 | 9.4 | 933.9 | 33.5 | 9.58 |
| 24 | 6.8 | 644.9 | 30.4 | 9.04 |
| 25 | 14.4 | 1217.7 | 96.3 | 7.79 |
| 26 | 24.7 | 2067.8 | 112.6 | 7.92 |

Exports for the 25th and 26th skip four and six gaps respectively. Gross consumption also fell. Differences in terrain and use prevent isolating the temperature effect. On the 26th SOC went from 100 to 51%, Vmin reached 3.38 V on G7 and maximum spread was 80 mV.

## STOP software update and further checks

[L’Argus](https://www.largus.fr/actualite-automobile/citroen-ami-2021-premier-bilan-fiabilite-apres-un-an-de-carriere-10740398.html) reports software updates to the vehicle and battery controllers for some shutdowns while driving on vehicles built through 7 July 2021. The changes, installation on this car and any link with DCL remain unconfirmed. The F180 boot software reference in the [UDS log](ami-retro-ingenierie-2026-11-29.en.md) cannot identify the BMS application version on its own.

To contribute, compare anonymised passive observations from other E4V-equipped Amis with known full-charge dates, independent capacity or SOH readings and software history. Check dates over multiple cycles, sensor ties, timestamps and drives without limitation. Do not induce faults or publish identifiers, routes or raw captures.
