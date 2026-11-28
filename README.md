# TripperBridge

A privacy-first, offline-capable Kotlin & Jetpack Compose Android application (Android 14+, tuned for Samsung One UI) that intercepts live turn-by-turn navigation notifications from Google Maps — plus optional incoming caller IDs and allowlisted notifications — and streams them over Bluetooth Low Energy (BLE) to a **Royal Enfield Classic 350 Tripper Pod (`RE_DISP`)**.

---

## Key Features

- **Zero-Network Core (`offline` flavor):** Declares zero `INTERNET` or `ACCESS_NETWORK_STATE` permissions (`tools:node="remove"` + CI-enforced `PrivacyManifestTest`).
- **Optional Self-Updating Build (`githubOta` flavor):** Checks rolling GitHub Releases `version.json` for `balakamal/RE-Tripper-App`, verifies SHA-256 checksums, and prompts Android's package installer — with zero telemetry or route data ever leaving your phone.
- **BLE GATT Engine & Live Sniffer:** `connectedDevice` Foreground Service (`TripperBridgeService`) with `autoConnect = true`, DataStore MAC persistence, serialized `GattWriteQueue`, discovered GATT UUID tree, Raw Hex Packet Sender, and Call/Text capability probes.
- **Google Maps & Call/Notification Listener:** `MapNotificationListener` (`NotificationListenerService`) parsing `com.google.android.apps.maps` distance/street/ETA and classifying 32×32 turn-arrow bitmaps into Tripper maneuver IDs, plus `CATEGORY_CALL` caller-name mirroring that auto-restores turn-by-turn navigation when calls end.
- **1 Hz Throttler & Smart Pod Controls:** Protects the pod's BLE buffer with immediate flushes on turn changes, automatic Day/Night pod dial switching (light sensor hysteresis or local clock), and low phone battery warnings.
- **One UI Polish & Local Ride Logger:** Samsung Quick Settings `TripperTileService`, dark-first Cockpit featuring a circular **Tripper Pod Live Mirror**, and automatic Room DB ride logging with local CSV export.

---

## Build Flavors

| Flavor | Application ID | Network Permissions | Purpose |
| :--- | :--- | :--- | :--- |
| `offline` | `com.tripperbridge` | **None** (`INTERNET` & `ACCESS_NETWORK_STATE` removed) | Strict offline privacy sandbox |
| `githubOta` | `com.tripperbridge.ota` | `INTERNET` + `REQUEST_INSTALL_PACKAGES` | Self-updates from GitHub Releases |

---

## Requirements & Building Locally

- **Android:** Android 14+ (`minSdk = 34`, `compileSdk = 35`, `targetSdk = 35`)
- **JDK:** Java 17 (e.g., Eclipse Temurin 17)
- **Android SDK:** Platform 35 & Build Tools

### Build APKs & Run Verification

```bash
# Build both offline and githubOta debug APKs
./gradlew assembleDebug

# Run unit tests for both flavors (includes PrivacyManifestTest)
./gradlew testOfflineDebugUnitTest testGithubOtaDebugUnitTest

# Run Android Lint on the offline flavor
./gradlew lintOfflineDebug
```

On Windows PowerShell/CMD, replace `./gradlew` with `.\gradlew.bat`.

To override the GitHub repository used by `githubOta` builds locally, pass `-PTRIPPER_GITHUB_REPO=balakamal/RE-Tripper-App` or set the `GITHUB_REPOSITORY` environment variable.

---

## Project Structure

```text
app/src/
├── main/java/com/tripperbridge/
│   ├── alerts/        # Pod alert mode handling
│   ├── ble/           # BleScanner, GattWriteQueue, TripperGattClient, TripperProtocolSpec
│   ├── data/          # Room DB ride logger & DataStore preferences
│   ├── nav/           # MapNotificationListener, TurnIconClassifier, DistanceParser, ManeuverType
│   ├── ota/           # UpdateChecker interface/models
│   ├── permissions/   # Android 14+ BLE & notification permission helpers
│   ├── protocol/      # TripperProtocolEncoder & PacketThrottler
│   ├── sensors/       # Ambient light & time-based Day/Night controller
│   ├── service/       # TripperBridgeService (connectedDevice foreground service)
│   ├── tile/          # TripperTileService (Quick Settings tile)
│   └── ui/            # Jetpack Compose UI (Cockpit, Diagnostics, Rides, Settings)
├── offline/           # Strict no-network manifest & no-op UpdateChecker
├── githubOta/         # GitHub Releases UpdateChecker & OTA manifest permissions
└── test/              # Unit tests & PrivacyManifestTest
```

---

## Wireshark `btatt` Calibration

All BLE Service/Characteristic UUIDs, frame headers, maneuver opcodes, and checksum modes are isolated in:
- [`app/src/main/java/com/tripperbridge/ble/TripperProtocolSpec.kt`](app/src/main/java/com/tripperbridge/ble/TripperProtocolSpec.kt)
- [`app/src/main/java/com/tripperbridge/nav/ManeuverType.kt`](app/src/main/java/com/tripperbridge/nav/ManeuverType.kt)

Use the **Diagnostics** / Sniffer tab inside the app to inspect `RE_DISP`'s discovered GATT characteristics and send test hex packets directly to your Classic 350 pod.

---

## CI/CD (GitHub Actions)

Workflow: [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml)
- Builds both `offline` and `githubOta` debug APKs, runs unit tests (`testOfflineDebugUnitTest`, `testGithubOtaDebugUnitTest`), and runs `lintOfflineDebug`.
- Uploads `TripperBridge-debug-apk` (and `build-failure-logs` + `$GITHUB_STEP_SUMMARY` diagnostics on failure).
- Publishes rolling `latest` GitHub Release assets + `version.json` for `githubOta` updates.

---

## Documentation

- [Master Implementation Plan](docs/IMPLEMENTATION_PLAN.md)
