# AmiDiag 0.4.0 · offline trip recording and summaries

[Version française](README.md) · [English home](../README.en.md)

**Test build · 28 December 2026** — [Acceptance plan](ROADMAP.md) · [Reference mockup](AmiDiag_HMI_Stockage.html) · [Test status](REPRISE.md). Upgrade in place using the same signing key. Automatic cleanup defaults to Never on upgrade.

## Portrait dashboard

**Conduite** (driving) opens first. The gauge displays candidate Vmin from 0x593 above SOC and estimated range. In **⚙ → Affichage et jauge**, choose instantaneous power, minimum and maximum temperatures or no extra reading. Positive current means discharge. Recovery indicates measured energy flow back into the battery.

In **⚙ → Autonomie**, adjust reserve (10% by default) and reference capacity (88.8 Ah). The estimate uses net Wh between odometer readings over up to 15 minutes within the current session. A gap in energy or distance, odometer rollback or disconnection restarts the window. Divide « Ah × 44 V × (SOC − reserve) / 100 » by net Wh/km and round down to whole km. At or below reserve a valid SOC suffices to show 0 km. Otherwise the estimate needs positive distance and positive net consumption. Both 44 V and capacity are approximations. The estimate excludes candidate SOH and cannot predict a shutdown under load.

**Diagnostic** displays 12 cell groups. Tap a bar to check its voltage and age. The six 0x5C0 pairs arrive in sequence. Both extremes and their difference come from a single consistent 0x593 frame. Eight 0x5C0 temperatures use the [experimental calibration](../docs/ami-5c0-temperature.csv) without extrapolation. Temperature extremes from 0x594 are separate. Instantaneous observations expire after 2.5 seconds and slow 0x590 pages after 30 seconds. Disconnection invalidates all readings. DCL/CCL, SOH, counters and the full charge date remain [experimental](../docs/ami-can-bms-2026-12-27.en.md). No fault codes are inferred.

The gear opens six settings sections from either view. **Bluetooth et capture** selects the adapter and filter for the next session. Switching views or opening settings preserves capture. Filter 58X excludes 59X and 5C0. Filters never switch automatically.

## Phone storage

- **Manual** — open **⚙ → Stockage du téléphone**, select an age filter, pin trips to protect and select eligible trips individually or together. Review the volume and confirm. Stay on the approved Wi-Fi until completion. The manual filter works independently of automatic cleanup.
- **Automatic** — « Jamais » (Never) by default. Choose strictly more than 7, 15, 30, 60 or 90 days since trip closure. For older trips the app uses the summary file timestamp when consistent. The estimated volume applies at the next SFTP sync. Enabling cleanup may start a sync immediately. Never cancels pending automatic removals.
- **Shared protections** — only GZIP files from closed sessions without errors, rejected lines, gaps or partial files qualify. Capture blocks cleanup. An outstanding MQTT batch protects all trips because historical aggregates omit the full list of contributors. Disabled MQTT without pending publications allows cleanup. SFTP must be enabled and reachable.
- **Checks** — eligibility is provisional. The app checks local files and the manifest and reads back the final TAR on the configured destination to verify its SHA-256. A mismatch prevents deletion. The summary, receipt, manifest, MQTT data, cleanup.json record and remote archive remain. If interrupted, retry with the same settings to recheck the remaining files. Cleanup never triggers an incomplete re-upload.

## Android and JVM modules

Open this directory in Android Studio. The `:app` module contains the Android views and Bluetooth Classic transport. You can test both JVM modules without Android or a vehicle. `:capture` handles serial sessions, the ELM protocol and compressed raw and CSV logs. `:decoder` handles telemetry and the gauge.

## Manual capture on an isolated bench

Electrical passivity of the Vgate still needs verification. An OK response to ATCSM1 alone cannot establish it. See the checklist at the end of this guide.

1. Pair the Vgate in Android and close the PC serial connection.
2. Tap **Choisir le Vgate et enregistrer** (choose the Vgate and record). Allow Bluetooth connections and select the adapter by name and address. The app remembers the last selection locally. It does not scan or access GPS.
3. Choose the default `58X` filter (580 and 581, excludes 593) or experimental `5XX` (includes the 593 range, possible buffer saturation). Confirm to start.
4. Allow notifications to see status and **Arrêter** (stop). A `connectedDevice` foreground service keeps recording when the activity is hidden. Dismissing the app from Recents requests a stop if Android delivers that event.
5. Stop from the dashboard or notification. The app displays the summary immediately or when reopened. **Dernier trajet** (last trip) reopens it. Duration runs from the first to the last useful observation, including stops and interruptions. Distance is the difference between odometer readings. The summary shows net energy, recovered energy, SOC, extremes and detected losses. Consumption in kWh/100 km requires positive distance. Interruptions may cause underestimation.

The transport uses one secure RFCOMM socket with the standard serial UUID `00001101-0000-1000-8000-00805F9B34FB`. After ATZ, each command in the [passive CAN sequence (French)](SPEC.md#33-mode-can-passif) must return exactly OK once any echo is removed. Rejection, including filter rejection, ends the session. There is no unfiltered fallback. Capture issues no diagnostic commands and sends nothing to the broker.

Initial timeouts to check on the bench are 15 s to connect, 5 s per command or without a correctly formatted frame, and 3 s before reconnecting. Closing the socket interrupts blocked reads. On EOF, timeout, BUFFER FULL, CAN ERROR, STOPPED or a returning prompt, the app logs the interruption and repeats setup on a new socket. It invalidates prior readings and retains session totals. Manual stop, lost pairing or permission refusal prevents automatic retries.

### GZIP recording

Each manual start creates a private `files/ami-<epoch_ms>-<UUID>/` directory before connection. Reconnects stay there. Each 60 s interval of monotonic time produces two independent streams compressed on the fly at GZIP level 3. The first pair is `000000.log.gz` and `000000.csv.gz`. Rotation occurs on the first write in the next interval. Manual stop closes the last pair.

- **Raw log** — ISO 8601 UTC timestamp, nanoseconds since session start and ELM line without CR/LF. Events and setup exchanges start with `#`. Invalid lines are recorded before decoding. Reading stops above 4,096 bytes and retains the prefix.
- **CSV** — Each segment has the v3 logger’s 33-column header. Each valid 580 produces one row with the raw line’s UTC timestamp. Fields use commas and numbers use decimal points. Missing or stale values stay blank, with age retained when available. Experimental fields carry the decoder’s limitations. Mean cell voltage assumes 12 groups. Distance and totals carry across segments. `gap=1` marks a rejected interval or the first reading after an interruption if there was a reading before it.

GZIP uses SYNC_FLUSH on every event and roughly once a second during continuous capture. Open files end in `.part`. After both streams close, each file is renamed atomically. An interruption can leave incomplete files or just one renamed file. Keep these for separate inspection. Flushing does not guarantee durable storage. Earlier segments remain independent. Storage errors stop capture without deleting data. Manual sharing through Android and storage quotas are still planned. SFTP archiving is optional.

After copying a session to Linux, run these commands from its directory to check completed segments and merge CSVs with one header.

```sh
gzip -t -- *.log.gz *.csv.gz
zcat -- *.csv.gz | awk 'NR == 1 || !/^timestamp,/' > trajet.csv
```

## MQTT and Domoticz

Publishing starts disabled. In **MQTT**, enter the exact case-sensitive SSID, private broker IPv4 address, port, TLS settings, optional MQTT credentials and Domoticz device IDs (IDX). No Wi-Fi password is requested. Saved settings use AES-GCM with an Android Keystore key. Disabling MQTT pauses delivery and retains the settings.

1. Create separate virtual sensors in Domoticz. Start with a percentage sensor for SOC and a custom sensor in km for the odometer. Avoid incremental counters. Each blank field disables that publication. **Dernière mesure** (last reading) uses a UTC text sensor.
2. Check that the [Domoticz MQTT gateway](https://wiki.domoticz.com/MQTT) subscribes to **`domoticz/in`** through “Topic in Prefix” on the same broker. Check publish and read permissions on that topic.
3. In **Autorisations Wi-Fi** (Wi-Fi permissions), allow precise location. For background access, reopen this button and choose **Permissions → Location → Allow all the time**. Android must allow [SSID access](https://developer.android.com/reference/android/net/wifi/WifiInfo). Leave system location enabled. The app queries no location provider and stores no coordinates.
4. Enable MQTT and save. For leading or trailing SSID spaces, keep or trim them to match the actual network name. Saving an enabled configuration requests the current batch again or, if none is in progress, the last available batch. **Réessayer** (retry) queues only pending values using saved settings. The app does not import v0.1 history.
5. Prefer TLS (8883) with a certificate trusted by Android and valid for the specified IP. Without TLS (1883), credentials and readings travel in clear text. An SSID can be impersonated. Restrict the MQTT account to the required topic.

### Upgrading from v0.2 to v0.2.1

Version 0.2 published to `domoticz`. Values acknowledged there remain marked as acknowledged after upgrading. To republish to `domoticz/in`, check device IDs and automations first. Choose **MQTT → Renvoyer les dernières mesures → Renvoyer** (resend latest readings). This uses saved settings and preserves observation times. No new trip is required. Check the values in Domoticz afterwards.

### Buffering and recovery

Version 0.4.0 combines offline trips into a batch, even across several days. The phone still displays individual trip summaries and keeps separate GZIP files for each trip.

Pending v0.2.2 readings for configured IDX values are sent first with their original timestamps. They remain separate from the first batch because the old buffer did not store individual trip summaries.

- SOC, odometer, pack voltage and date each use the latest available observation for that field in the batch.
- Duration, distance, net energy and recovered energy are summed across trips, excluding time parked between trips. Two optional IDX values report recovered energy in Wh and the trip count.
- Consumption is `Σ net Wh / (10 × Σ km)`. Include only trips with an energy reading and a strictly positive distance. For example, 200 Wh over 2 km followed by 400 Wh over 8 km gives 6.00 kWh/100 km.
- Missing readings are omitted. The `incomplete` flag indicates a partial summary, an error, a rejected reading, a gap or missing distance or energy. Experimental 0x593 readings remain optional.

The phone stores the previous aggregate and the latest trip separately. Each closed segment updates the current session’s summary, which the final summary then replaces. An abrupt interruption can lose the current minute or even the entire summary before the first rotation. Do not clear Android app data.

The batch is frozen after connecting to the broker, just before the first message goes out. New trips then start a separate batch. After a disconnection, automatic retries send the remaining unacknowledged IDX values before moving on to the next batch. Keep pending IDX values configured until acknowledged. An explicit resend reuses the dates and totals of the current or last available batch.

The `batch` field identifies a batch by its last session. The `session` and `observed_at` fields identify the source of each observation or the last trip contributing to a sum. Legacy messages retain their original format.

A persistent Android `JobScheduler` job waits for Wi-Fi and checks the assigned network’s exact SSID. It binds the socket to that network. An unavailable or different SSID prevents delivery. Android schedules a later retry after failure and may delay jobs, especially in power-saving mode. After a force stop, reopen the app to restart scheduling. MQTT recovery works without reconnecting the Vgate.

One JSON message per IDX. Sample payload for 83% SOC:

```json
{"command":"udevice","idx":123,"nvalue":0,"svalue":"83","schema":1,"source":"vgate_can","observed_at":"2026-12-20T10:34:36Z","published_at":"2026-12-20T10:40:00Z","session":"ami-exemple","batch":"ami-exemple","incomplete":false}
```

Eclipse Paho Java 1.2.5 publishes using MQTT 3.1.1 at QoS 1 without retention on the shared topic. Retention would keep only the last IDX and could replay an old command. PUBACK confirms broker receipt of each value. It cannot confirm Domoticz processing. Duplicates are possible. Domoticz may ignore extra fields. Check `observed_at` in the relay if an automation depends on freshness. No charging commands are issued.

> **Offline analysis, 26 December 2026.** See the [measurements and CAN test vectors](../docs/ami-can-batterie.en.md). B0 of 0x591 reaches 105. Keep the raw bytes for analysis even if the older decoder returns `null`. The twelve 0x5C0 channels remain experimental.

The five experimental IDX fields are optional. For 0x593 the proposed zero-based layout is minimum in centivolts from LE B0–1, group from B2 shifted right two bits, maximum from LE B3–4 shifted right two bits, group from B5 shifted right four bits. Each batch extreme retains its own group and timestamp. The maximum spread in mV comes from a single consistent pair. Manufacturer validation is unavailable. These readings are not diagnostic conclusions.

### v0.4.0 phone acceptance checks

- Install over the previous version signed with the same key without uninstalling it: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
- Check the turquoise Ami launcher icon and monochrome capture notification icon.
- On an isolated bench, test screen lock, A2DP playback, notification stop, trip summary and reading GZIP files after unlocking.
- Using test IDX values, finish two sessions away from Wi-Fi and close the app. Check that it sends nothing on a different SSID and publishes the combined totals on the allowed Wi-Fi. Check each IDX in Domoticz and timestamps at the broker.
- Repeat with the broker stopped and restarted, then after a phone reboot. Start with sensors that have no automations.

## SFTP archiving

**Disabled by default.** Open **Archivage SFTP** (SFTP archiving) under the gear icon. Each phone has its own encrypted settings, subdirectory and transfer job. MQTT can remain disabled. Enabling archiving includes older sessions still on the phone.

1. Prepare an SFTP account and an existing parent directory on the Linux server. The account must be able to create a subdirectory, read and write archives, create hard links and remove temporary files. Check that the server supports [hardlink@openssh.com](https://github.com/openssh/openssh-portable/blob/master/PROTOCOL).
2. On each phone, select **Afficher le QR et ma clé publique** (show QR and public key). Add the public key line to the account’s `authorized_keys` file. The phone generates a 3072-bit RSA private key in the [Android Keystore](https://developer.android.com/privacy-and-security/keystore). Authentication uses RSA with SHA-2. No SSH password is needed.
3. On the trusted server, run `ssh-keygen -lf /etc/ssh/ssh_host_ecdsa_key.pub` for ECDSA P-256 or `ssh-keygen -lf /etc/ssh/ssh_host_rsa_key.pub` for RSA. Copy the `SHA256:…` fingerprint and select the matching key type. A host key mismatch blocks the connection.
4. Enter the exact SSID, private IPv4 address, port, account and absolute parent directory path as seen over SFTP. Give each phone a different subdirectory. Allow background SSID access as for MQTT. Enable archiving and save. With no trips, the job checks directory access. The first transfer tests permission to write and finalise the archive.
5. Check the status. In an empty directory on the server, extract an archive with `tar -xf /chemin/vers/archive.tar` and run `sha256sum -c SHA256SUMS`. Test interruption, resumption and a file conflict with sample data before daily use.

Each trip produces one `YYYY-MM-DD-ami-<epoch_ms>-<UUID>.tar` file containing the original GZIP files, any `.part` segments, `bilan.json` and `SHA256SUMS`. The summary reports `closed` for a completed session with a summary, `interrupted` for incomplete segments and `unconfirmed` if closure is unknown. The phone needs temporary space for one TAR file at a time.

The job waits for the allowed Wi-Fi network and for capture to end. Before resuming, it checks the existing prefix of the `.tar.part` file. It then reads the uploaded file back to compare SHA-256 hashes. A hard link creates the final name without overwriting a competing file. Only the temporary name is removed. The job verifies the final file before writing a local `sftp.json` receipt. A different file is left intact and triggers a conflict. Receipts prevent repeated uploads to the same destination. They cannot detect subsequent deletion on the server. [Optional local cleanup](#phone-storage) rechecks the server.

Choose the host key type, then **Scanner le QR du serveur** to scan the exact OpenSSH SHA256 field or **Coller et examiner l’empreinte** to paste it. Check the full fingerprint against a trusted server and confirm before saving. Pasting remains available if camera access is denied. Scan the phone’s public key QR on a PC or use **Copier la clé publique**. Camera frames are processed locally. [ZXing Core 3.5.3](app/src/main/assets/ZXing-LICENSE.txt) is bundled under Apache 2.0.

The client uses [JSch 2.28.9](https://github.com/mwiede/jsch/releases/tag/jsch-2.28.9). Its [BSD licence](app/src/main/assets/JSch-LICENSE.txt) is bundled in the APK.

### Troubleshooting SFTP

- **TCP connection refused or timed out.** Check the address, port and connectivity from the allowed Wi-Fi network.
- **Host key mismatch.** Verify the server’s identity and fingerprint through a trusted source before changing the setting.
- **SSH authentication rejected.** Find the phone’s fingerprint under **Afficher le QR et ma clé publique**. On the server, as the SFTP user configured in AmiDiag, compare it with the output of [`ssh-keygen -lf ~/.ssh/authorized_keys`](https://man.openbsd.org/ssh-keygen). Check that the key occupies one line. Verify ownership and permissions on the home directory, `.ssh` and the [key file](https://man.openbsd.org/sshd#AUTHORIZED_KEYS_FILE_FORMAT). Never substitute the phone’s fingerprint for the server’s.
- **SSH connects but SFTP fails.** Check the SFTP subsystem, the path visible to the account and its permissions.

After correcting server settings, tap **Réessayer avec les réglages enregistrés** (retry with saved settings). After editing the form, select **Enregistrer** (save).

## Voltage gauge

Outside capture the main screen stays disconnected. A grey gauge and “— V” indicate no reading. SOC appears below. The gauge is designed to show the explicitly labelled **candidate** 0x593 voltage. It cannot guarantee the instantaneous minimum.

On the dashboard and in the preview, two white pointers with dark outlines bracket the reading on a 56 dp tall gauge. Threshold values appear below the bar. Upgrading preserves the saved scale. The marker disappears when the reading goes stale.

In **Affichage et jauge → Échelle et aperçu** (gauge), move the simulated preview slider to check zones without a vehicle. The preview stays in the dialog. Only the four scale settings are saved, in volts with a comma or point and up to two decimal places. Defaults in order are 2.50 < 2.80 < 3.00 < 4.20 V. Red ends just below 2.80 V and orange just below 3.00 V. The next zone is turquoise green. **Par défaut** (defaults) restores the form values. **Enregistrer** (save) stores them on the phone. These visual markers are not safety alarms.

On Android, check colours at 2.79, 2.80 and 3.00 V in the preview. Change thresholds, close and reopen the app, then check persistence and restore defaults.

## Build

From `amidiag/`, use JDK 17 or 21. The first download requires access to Gradle, Maven Central and Google repositories.

```sh
# JVM tests only, without configuring the Android module
./gradlew --configure-on-demand :decoder:test :capture:test
```

Reports go to `decoder/build/reports/tests/test/index.html` and `capture/build/reports/tests/test/index.html`.

To build the app too, install Android SDK Platform 36 and Build Tools 35.0.0. Set `ANDROID_HOME` or `sdk.dir` in the Git-ignored `local.properties`.

```sh
./gradlew test
./gradlew assembleDebug lintDebug
# Optional Android 14 simulation using Robolectric
./gradlew -Pandroid.useAndroidX=true -PdashboardTests :app:testDebugUnitTest --tests '*DashboardTest'
```

The MQTT integration test runs a temporary Mosquitto on loopback if `/usr/sbin/mosquitto` exists. Otherwise it skips the test. The SFTP test uses a temporary OpenSSH server on loopback with ephemeral keys. It is skipped when running as root or when either `/usr/sbin/sshd` or `/usr/bin/ssh-keygen` is missing. Archive verification uses the Linux tools `tar` and `sha256sum`.

Expected build output: `app/build/outputs/apk/debug/app-debug.apk`.

- Gradle 8.14.3 (wrapper with SHA-256), [AGP 8.13.2](https://developer.android.com/build/releases/agp-8-13-0-release-notes), Kotlin 2.2.21 and JVM 17 bytecode.
- `minSdk 31` starts with [Android 12 Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions). Both `compileSdk` and `targetSdk` are 36 for Android 16, with Android 14 (API 34) as the first test phone. The application ID `fr.aleph00.amidiag` is provisional.

## Decoder contract

See the [v3 logger](../tools/ami-can-logger-v3.py) for formulas and [section 4 of the field notes](../docs/ami-retro-ingenierie-2026-11-29.en.md) for actual 580, 593 and 594 examples. The 581 tests use synthetic data pending captures. No DBC or AMI-Display code was imported.

- `decodeElmLine` handles a complete line with a standard 11-bit ID and eight separated hex bytes, without a displayed DLC. Other lengths are rejected for this format. Unknown IDs, invalid lines and monitor interruptions have distinct results. Capture retains every raw line, including rejects.
- `580` yields unsigned voltage and positive discharge current and power. SOC above 100 invalidates the entire frame. Other physical ranges remain to be established. `581` yields odometer and speed. Zeroes are preserved.
- Four captures support interpreting `593` as a candidate minimum cell-group voltage. `594` supplies two raw unsigned 16-bit integers. The hypothetical seconds in `582` and percentage in `591` return `null` for 0xFFFF and values above 100 respectively. Raw words remain available.
- Create one `Telemetry` per session. Call `accept` serially with the monotonic receive time in nanoseconds. Each observation keeps its timestamp. Use `motion?.freshAt(nowNs)` for the current reading and `motion?.ageNs(nowNs)` for its age. The inclusive default freshness limit is 2.5 s, configurable per read including traction. An invalid line refreshes nothing.
- Wh and Ah are estimates. Between two valid 580 frames, apply trapezoidal integration and interpolate current and power zero crossings separately. Intervals of zero, negative duration or over 500 ms increment `energy.gaps`. The latest point becomes the new baseline.
- Call `disconnect()` even for brief transport loss. Like monitor events, it invalidates observations and preserves totals. No integration spans an interruption. Explicit interruptions are tracked separately from the interval counter. The last timestamped readings are kept separately for MQTT.

## Checks before any vehicle use

The supplied v0.1 captures demonstrate reception with both filters on this adapter. 58X excludes the candidate 59X frames. 5XX remains experimental. On an isolated bench verify silent mode, hardware transmit inhibition and absence of ACKs or error frames, including at startup and reset. An OK response to ATCSM1 is insufficient. No road testing while the STOP safety issue remains unresolved.

Connections to paired devices use [BLUETOOTH_CONNECT](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions). Check that closing the [socket](https://developer.android.com/reference/android/bluetooth/BluetoothSocket) actually stops Vgate monitoring and reopening it permits fresh setup. Version 0.2 uses a [connectedDevice service](https://developer.android.com/develop/background-work/services/fgs/service-types) with a notification. Account for [dataSync limits](https://developer.android.com/about/versions/15/behavior-changes-15). Then test A2DP coexistence on the phone with the screen locked. See the [French specification](SPEC.md) for planned work.
