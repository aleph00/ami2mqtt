# AMI-Display review and proposed architecture

[Version française](ami-display-analysis.md) · [English home](../README.en.md)

The proposed Citroën Ami ESP32 module receives CAN traffic passively, publishes to a local Mosquitto broker, logs offline and transfers data on returning home.

This is a design review only. Firmware and hardware remain unvalidated. See the [development plan](../PLAN.en.md) for decisions and next steps.

## AMI-Display code review

Reviewed [AMI-Display](https://github.com/flrahe/AMI-Display) at commit `676572601d362af6f5e8e322788daf0afe132425` locally without building or testing on a vehicle. Sources: [main.cpp](https://github.com/flrahe/AMI-Display/blob/676572601d362af6f5e8e322788daf0afe132425/src/main.cpp), [configuration](https://github.com/flrahe/AMI-Display/blob/676572601d362af6f5e8e322788daf0afe132425/platformio.ini), [DBC](https://github.com/flrahe/AMI-Display/blob/676572601d362af6f5e8e322788daf0afe132425/CAN_information/Ami_Rocks-e.dbc), [SYM](https://github.com/flrahe/AMI-Display/blob/676572601d362af6f5e8e322788daf0afe132425/CAN_information/Ami_Rocks-e.sym), [documentation](https://github.com/flrahe/AMI-Display/blob/676572601d362af6f5e8e322788daf0afe132425/Readme.md).

### Existing architecture

A single `src/main.cpp` file of about 1,676 lines handles acquisition, decoding, calculations, display, networking, storage and power. PlatformIO/Arduino targets M5Stack Core, Core2 and CoreS3. Dependencies include M5Unified 0.2.25, M5GFX 0.2.32, ESP32-TWAI-CAN 1.0.1, PubSubClient 2.8, ArduinoJson ^7.3.0 and RTClib on Core. All three profiles enable `LOG_SD`.

`setup()` initialises CAN, SPIFFS, display, RTC/NTP, Wi-Fi, SD and MQTT. The main loop processes one frame at a time, decodes and logs, refreshes the display every 200 ms, services MQTT and saves changed state every five minutes. Blocking network or SD operations in that loop may fill the 20-frame RX queue. The upstream README mentions UART wiring while the code uses the TWAI CAN controller and an external transceiver.

### Decoding observed upstream

> This table describes upstream. For the 2021 Ami studied here see the [December 2026 experimental decoding](ami-can-batterie.en.md). In particular, do not rely on 0x593 to monitor the 12 V battery.

The configured bitrate is 500 kbit/s. Multibyte fields below are little-endian. These reverse-engineered definitions require vehicle-specific checks.

| ID | Upstream decoding | Reuse and limitations |
|---|---|---|
| `0x580` | Signed current bytes 0–1 × 0.1 A, voltage bytes 2–3 × 0.01 V, SOC byte 5 | Primary source. Correct the signed voltage cast on extraction, as the DBC specifies unsigned voltage. |
| `0x581` | Odometer bytes 4–6 × 0.1 km, speed byte 7 in km/h | Directly reusable. |
| `0x713` | Range bits 0–6, gear bits 7–8 (`R/N/D/X`), READY bit 18, parking brake bit 29 | Directly reusable, stated DLC 7. |
| `0x582` | Time remaining bytes 0–1 | Incomplete, `ok=false`, missing timestamp and no unit in DBC. Exclude from MVP. |
| `0x594` | Signed temperatures bytes 0 and 3 | Displayed but absent from MQTT JSON. Definitions label them `NOK`. Verify meaning and validity. |
| `0x593` | 12 V voltage, bytes 0–1 × 0.01 V in DBC/SYM only | No existing decoder or publication. Availability unverified. Cannot protect power when CAN is silent. |
| `0x714` | Parking brake bit 0 in DBC/SYM only | Unused by firmware. |

The upstream code filters power calculated as `U × I` and treats positive current as entering the battery. It integrates energy only across frame intervals shorter than 500 ms, counting in Wh and publishing in kWh. These are estimates. A heuristic uses positive current, the parking brake, zero speed and a hysteresis counter to infer charging. It may rely on stale readings and cannot confirm cable connection. SOC ≥ 93% serves as an internal full-charge marker without establishing physical full charge.

Instantaneous readings expire after 2 s. SOC, odometer and range persist. A learned 21-point table can estimate range, initially 70 km at 100%. Clearly label this optional estimate separately from the reported value.

### Existing MQTT behaviour

Wi-Fi reconnects automatically. Credentials live in `secrets.h`, excluded from the upstream repository. MQTT uses `WiFiClient` on TCP port 1883 without TLS, fixed client ID `ami_mqtt`, reconnect attempts about every 5 s and MQTT `loop()` once a second while Wi-Fi is connected.

- `ami/state` carries non-retained JSON every 15 s and on charging state changes. Fields include SOC, range, odometer, energies, current, power, state, gear, speed, READY and M5/Wi-Fi diagnostics. Voltage and peaks appear only with valid battery data.
- `ami/evcc/{soc,range,odometer,status}` carries retained values and status `C` or `A`. The `>0` filter also suppresses legitimate zeroes.
- Reconnection sends plain text `reconnected` on `ami/state`. Intentional shutdown sends `off`. No Last Will is configured.

There is no offline queue, log replay, cursor, application acknowledgement or deduplication. Publication return values cannot guarantee storage at home. PubSubClient publishes only at QoS 0 ([upstream documentation](https://github.com/knolleary/pubsubclient/blob/master/README.md)). Reliable recovery therefore requires an application protocol or another MQTT client.

### Existing persistence

- SD raw CAN `.trc` files use RTC/NTP dates in filenames and relative `micros()/1000` timestamps. A 64 KiB RAM buffer is written and flushed when full. Logging runs independently of Wi-Fi.
- SD `/state.json` stores latest SOC, odometer, range, range table and energy counters. It loads at startup and saves changes every five minutes and after about 60 s of CAN inactivity.
- SPIFFS mounts with automatic formatting allowed. The code only lists files there. It stores no readings or application state there.
- M5 RTC or DS3231 support and hourly NTP sync are present. The upstream README is partly outdated on the built-in RTC.

`closeSD()` leaves the remaining CAN buffer unwritten. Shutdown may lose those bytes and power loss may lose the full buffer. Updates to `state.json` are non-atomic and clear the dirty flag before write confirmation. Trace opening is unchecked. There is no rotation, quota or free-space check. Manual JSON construction in 1,024 bytes lacks capacity checks. Decoding omits DLC and format validation. Review the RTR filter’s flag equality check. The `test`, `lib` and `include` directories contain only template READMEs.

## Proposed minimal architecture

The initial requirements are ESP32, passive CAN, local Mosquitto, offline storage and sync at home. The initial scope needs no display, Bluetooth, active diagnostics or vehicle commands.

The proposal uses PlatformIO/Arduino without M5 dependencies. Extract, correct and test CAN formulas and explicitly configure the TWAI driver for listen-only operation. A small cooperative loop should suffice if receive, write and transfer work is bounded. Monitor dropped RX frames before adding tasks.

```mermaid
flowchart TD
    A["CAN receive-only transceiver"] --> B["TWAI and decoder"]
    B --> C["Timestamped samples"]
    C --> D["Durable journal"]
    D --> E["Current state"]
    D --> F["Replay from cursor"]
    E --> G["Mosquitto over Wi-Fi"]
    F --> G
    G --> H["Home storage"]
    H -->|ACK| F
```

Planned modules are `can_rx`, `decoder`, `telemetry`, `journal`, `network`, `power` and `config`. Log before publishing even on Wi-Fi. Preserve validity and age per signal. Never substitute zero for missing data. Version records and include device ID, persistent session, sequence, monotonic time, optional UTC, time quality, values and validity. NTP alone cannot provide absolute timestamps after a fully offline startup. An RTC is optional.

Start with a segmented append-only JSONL journal of decoded samples at 1 Hz plus charging events. Use internal LittleFS if capacity and endurance suffice, otherwise microSD. At 200 bytes per sample, continuous 1 Hz operation requires about 17.3 MB/day before overhead. Design quotas, rotation, integrity checks, truncated final line recovery and a persistent cursor. Continuous raw CAN retention is outside the MVP.

Suggested topics are `ami2mqtt/<device_id>/{state,history,availability,ack}`. Retain current state. Send history with original timestamps without retention. Use a Last Will for availability. Prioritise acquisition, replay in bounded chronological batches, resume after interruptions and deduplicate by ID. A small home consumer writes durably before acknowledging. Remove only acknowledged segments. An alternative QoS 1 client would confirm broker receipt without guaranteeing application storage. Mosquitto alone is not a historical database.

### Hardware and power

Use a TWAI and Wi-Fi capable ESP32, preferably without a display or always-on LED. Select a 3.3 V logic CAN transceiver that maintains reception with TX hardware-inhibited. Verify passive behaviour through startup, reset and power-off. Check datasheets for exact part, isolation and CAN protection. Software listen-only mode remains mandatory. An empty TX queue cannot establish passivity. Review silicon and driver errata and test for absence of ACKs and error frames. See [Espressif TWAI documentation](https://docs.espressif.com/projects/esp-idf/en/v5.4/esp32/api-reference/peripherals/twai.html).

Upstream lists OBD 6 = CAN-H, 14 = CAN-L and 5 = signal ground. Confirm this on the vehicle and do not infer supply availability. Keep the stub short. No extra 120 Ω termination, wake-up traffic or OBD/UDS requests.

The proposed 12 V supply runs through a fuse near the takeoff, reverse polarity and transient/overvoltage protection, then a vehicle-rated buck converter feeding ESP32, transceiver and storage. Provide decoupling, undervoltage protection, hardware cutoff with hysteresis and low quiescent draw. No traction battery connection. Verify ground and prevent USB or CAN backfeeding.

Measure total active, standby and off current including the converter. A quiet CAN bus does not establish that the vehicle is powered down. Upstream stays awake on external power and mentions about 10 mA asleep on an older M5. Avoid copying this policy. Set the budget from battery and parking time (`mA × h / 1000 = Ah`, so 10 mA over 30 days consumes 7.2 Ah).

Ignition-switched power alone cannot guarantee sync time at home or charging observation. Permanent power needs low-voltage cutoff, a bounded sync window and low-power passive wake-up. Select cutoff and restart thresholds after identifying the battery and taking measurements. Do not rely solely on `0x593`. Flush periodically and tolerate power loss. Data still in RAM may be lost.

## Licence and scope

AMI-Display uses the [MIT licence, copyright © 2025 flrahe](https://github.com/flrahe/AMI-Display/blob/676572601d362af6f5e8e322788daf0afe132425/LICENSE). `main.cpp` also credits MIT © 2025 M5Stack Technology CO LTD. Reuse requires preserving copyright notices and the MIT text in copies or substantial portions. On import include the upstream licence, preserve headers, document origin and verify dependency licences. At this review stage no source code was copied. The new repository licence remains undecided. AMI-Display stays unchanged. No commits or pushes without explicit approval.
