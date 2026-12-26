# 2021 Citroën Ami battery CAN signals — 26 December 2026

[Version française](ami-can-batterie.md) · [English home](../README.en.md)

**[27 December update · Eight temperature channels, current limits, full-charge dates and candidate SOH](ami-can-bms-2026-12-27.en.md)**

These findings update the [CAN and UDS log](ami-retro-ingenierie-2026-11-29.en.md). All four passive captures came from one car. We used the v3 PC logger on 6 December and AmiDiag on 21, 24 and 25 December. We developed the hypotheses using the 6 and 25 December captures and checked them against the other two.

**Key finding.** Six multiplexed pairs in 0x5C0 appear to report twelve cell-group voltages. Keep 0x593 for short voltage dips. Two fields in 0x591 resemble current limits. Retain the raw values. These interpretations are experimental. Do not use them as driving instructions, protection thresholds or manufacturer specifications.

## Signal reference

Standard 11-bit frames with eight data bytes, numbered B0 to B7. LE means little-endian. Check payload length, session state and signal age. The rates below are observations from these captures.

| ID | Observed fields | Interpretation and limitations |
|---|---|---|
| 0x580 | −int16LE(B0,B1) / 10, uint16LE(B2,B3) / 100, B5 | Current in A, positive on discharge, pack voltage in V, SOC in %. About 10 Hz. B6 changes at shutdown. Its function is unknown. |
| 0x591 | B0, B1 separately, uint16LE(B2,B3) | Candidate charge and discharge current limits (CCL and DCL). B1 stayed at zero, so the first field’s width is unresolved. |
| 0x593 | uint16LE(B0,B1) × 10 mV, B2 >> 2 | Likely minimum voltage and logical group index. The DBC’s 12 V battery interpretation conflicts with measurements on this car. |
| 0x593 | uint16LE(B3,B4) × 2.5 mV, B5 >> 4 | Likely maximum voltage and logical group index. The two least significant bits of the word were zero in the decoded examples. Check this before applying the scale elsewhere. |
| 0x594 | B0 and B3 | Likely minimum and maximum temperatures in °C. Signedness below freezing remains untested. Keep B2, B5 and B6 for further analysis. |
| 0x5C0 | B7 >> 3 and B3 >> 6 | Multiplexer and bank. 50 Hz overall, about 1.79 Hz per group. |

Test frame for 0x593: `1F 01 30 C4 04 50 20 00` gives G12 at 2,870 mV and G5 at 3,050 mV. In the first two captures analysed, changes in the voltage extremes tracked the **previous** 0x580 pack voltage sample more closely, an apparent offset of about 100 ms. Check alignment against your logger’s timestamps.

## 0x5C0 — six voltage pairs

Of 14 subtypes observed, only multiplexer values 0, 2 and 3 are used here. The bank and multiplexer select a pair. Logical group numbers do not establish physical positions inside the pack.

| Bank | Mux 0 | Mux 2 | Mux 3 |
|---|---|---|---|
| 1 | G1, G2 | G3, G4 | G5, G6 |
| 2 | G7, G8 | G9, G10 | G11, G12 |

```python
def paire_5c0(b):
    """Decode a 0x5C0 payload. Return {group: mV} or None."""
    if len(b) != 8:
        return None
    mux, banque = b[7] >> 3, b[3] >> 6
    if banque not in (1, 2) or mux not in (0, 2, 3):
        return None
    impair = 1 + 6 * (banque - 1) + 2 * (0, 2, 3).index(mux)
    x = b[2] | ((b[3] & 0x3F) << 8)
    y = 8192 + (b[4] >> 3) + (b[5] << 5)
    return {impair: y * 5000 / 16384, impair + 1: x * 5000 / 16384}
```

Recorded test vector: `B6 C3 59 A3 90 28 11 1C` gives bank 2, mux 3, G11 ≈ 2,896.1 mV and G12 ≈ 2,761.5 mV. The 0.305 mV digital step does not establish sensor accuracy. G8 in particular still needs confirmation against the extrema.

Each pair appeared 2,044 times on 21 December and 1,243 times on 24 December, with a median period of 560 ms. Timestamp each pair separately. During transients, summing the latest twelve values mixes different instants. Invalidate readings on session shutdown.

### Offline cross-check against 0x593

For each pair, take the third 0x593 frame received after the 0x5C0 frame, if available. The median delay was about 245 ms. If the reported extreme belongs to that pair, round the corresponding 0x5C0 reading down to a multiple of 10 mV and compare it with 0x593 for exact equality. This empirical alignment depends on frame order and loss. The 0x580-to-0x593 alignment is a separate calculation.

| December | Vmin matches / eligible samples | Vmax matches / eligible samples |
|---|---:|---:|
| 6 | 2,181 / 2,459 | 2,174 / 2,433 |
| 21 | 1,833 / 2,052 | 1,851 / 2,057 |
| 24 | 1,084 / 1,237 | 1,083 / 1,228 |
| 25 | 2,216 / 2,503 | 2,242 / 2,496 |

For pairs more than 20 mV apart, swapping the two channels reduced the Vmin match rate from 83.1% to 1.8% on 21 December and from 84.2% to 0.7% on 24 December. This strongly supports the mapping for groups that frequently appear at either extreme. Keep raw frames to investigate the remaining mismatches.

## 0x591 — candidate charge and discharge limits

Example: `32 00 08 01 00 00 00 00` gives B0 = 50 and B2–B3 = 264. B0 reached 105 on 25 December, ruling out a simple percentage capped at 100. Preserve values above 100 when reprocessing older logs.

| December | SOC at first B0 transition from 0 to 50 | 0x594 B0 | Delay from first reading of 15 to transition |
|---|---:|---:|---:|
| 6 | 43% | 15 | 180 ms |
| 21 | 45% | 15 | 170 ms |
| 24 | 29% | 15 | 138 ms |

This supports a temperature condition for enabling regenerative braking. On 25 December the pack started at 21/23 °C and B0 ramped between plateaus of 20, 50 and 105. Other conditions may apply. This series includes no instrumented mains charging session.

Five sequences on 21 and 24 December followed the same profile. At t = 0 the first step took B2–B3 from 264 to 258. It fell by 6 units per second to 192 at t = 11 s. The first upward step came at t = 30 s, returning to 264 at t = 41 s. On 6 December a fall from 192 to 132 coincided with mean current falling from 166 to 110 A. On 25 December a ramp from 264 to 156 continued during deceleration.

The ampere scale and transmitting ECU remain unconfirmed. On 21 December measured current reached 298 A with B2–B3 at 264. On 24 December it reached −69.1 A with B0 at 50. Apparent oscillations near 3 Hz on 6 December also occurred at constant B2–B3. Sampling at 10 Hz leaves room for aliasing. Control loop instability remains unproven.

## What the measurements show

| December | Initial → final SOC | Estimated initial temperatures | Pack minimum | 0x593 minimum |
|---|---|---|---:|---:|
| 6 | 74 → 42% | 3 / 4 °C | 35.78 V | 2.87 V |
| 21 | 63 → 38% | 10 / 11 °C | 38.80 V | 3.19 V |
| 24 | 36 → 19% | 12 / 12 °C | 33.88 V | 2.69 V |
| 25 | 66 → 37% | 21 / 23 °C | 40.86 V | 3.36 V |

Column minima may occur at different times. All 78 readings below 2.87 V on 24 December identified G12. The 34.7 V recorded during an earlier STOP fault does not establish a cutoff threshold.

- On 6 December, over four consecutive 10 s windows starting at t = 806 s, the median G11 − G12 gap rose from 38 to 56, 79 and 108 mV despite mean current staying near 170 A. On 24 December the gap reached 140 mV and returned close to zero when current reversed. This suggests a dynamic component. Current reversal cannot establish open-circuit relaxation.
- On 25 December G7 was always the minimum above 100 A in the original CSV sample pairing. G12 still trailed G11. Looking only at the extremes hides some group differences.
- On 25 December the 28 complete intervals between first downward SOC crossings averaged about 0.890 Ah per percentage point. The apparent 89 Ah reference does not measure total physical capacity or state of health (SOH). SOH remains unknown.

## Open questions for AmiDiag and the PC logger

1. Keep experimental signals separate from validated readings. Test the examples above, unknown banks, missing frames and shutdown offline. Check how older exports handle 105.
2. At trip end, 0x580 B6 changes and both 0x591 fields drop to zero. The Vgate still answers local commands after filtered traffic stops. This describes ignition shutdown only.
3. Data availability during mains charging remains open. The Android captures and default v3 logger use a 5XX filter. Distinguish power, Bluetooth connectivity, local adapter responses and visible traffic. Any wider capture must follow the [project’s passive-only rules (French)](../AGENTS.md). Never transmit to the vehicle. Silence on 5XX alone cannot establish a second bus or BMS shutdown.
4. Prefer existing recordings and normal charging. Never try to reproduce a STOP fault. Keep trip data, identifiers and private settings out of Git.
