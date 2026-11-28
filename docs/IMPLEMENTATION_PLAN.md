# TripperBridge — Master Implementation Plan

**Target Hardware:** Royal Enfield Classic 350 Tripper Pod (`RE_DISP`)  
**Target Platform:** Android 14–17 (Min SDK 34, Target SDK 35), tuned for Samsung One UI 6–8+  
**Architecture Mandate:** 100% Offline Core Privacy Sandbox (Zero telemetry, zero route/analytics calls; see Section 1.1 on optional GitHub OTA flavor)  
**UI/UX Foundation:** Material 3 + Samsung One UI Ergonomics + Apple HIG Craft & Accessibility Foundations  

---

## 1. Non-Negotiable Architecture & Privacy Guardrails

1. **Zero Network Permissions (Core Offline Mandate):** Neither `android.permission.INTERNET` nor `ACCESS_NETWORK_STATE` is declared in the core `offline` build. Zero analytics, zero telemetry, zero cloud calls. Enforced in CI via `PrivacyManifestTest`.
2. **All-Local Processing:** Google Maps notification parsing, caller/notification filtering, bitmap turn-arrow classification, BLE GATT serialization, ambient/time theme switching, and Room ride logging run strictly on-device.
3. **Streamlined Android 14–17 (`minSdk = 34`) Permission Matrix:**
   Because `minSdk = 34` (Android 14+), legacy Android 10–11 BLE/Location permissions (`BLUETOOTH`, `BLUETOOTH_ADMIN`, `ACCESS_FINE_LOCATION`) are **eliminated**:
   - **BLE (API 34+):** `BLUETOOTH_SCAN` (with `android:usesPermissionFlags="neverForLocation"`), `BLUETOOTH_CONNECT`.
   - **Foreground Service (API 34+):** `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
   - **Notifications (API 34+):** `POST_NOTIFICATIONS` (for the persistent `connectedDevice` foreground service notification).
   - **System Listener:** `BIND_NOTIFICATION_LISTENER_SERVICE` on `MapNotificationListener` (user-granted via `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`), which also extracts incoming caller names (`CATEGORY_CALL`) and allowlisted notification summaries without `READ_PHONE_STATE` or `READ_CALL_LOG`.
   - **Android 17 Compatibility Notes:** Validate `FOREGROUND_SERVICE_CONNECTED_DEVICE` lifecycle behavior, mandatory edge-to-edge system bar insets, predictive back gesture support, and One UI sleeping-apps exemption guidance (`Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`).

### 1.1 OTA Self-Update Architecture Decision (Requires User Confirmation)

> [!WARNING]
> **Conflict with Zero-Network Constraint & GitHub Artifact Auth:**
> 1. Checking/downloading updates inside the app requires `android.permission.INTERNET` and `android.permission.REQUEST_INSTALL_PACKAGES`, which conflicts with the strict zero-`INTERNET` constraint.
> 2. GitHub **Actions Artifacts** (`actions/upload-artifact`) require an authenticated GitHub Token (PAT) to download, whereas **GitHub Releases** allow unauthenticated HTTPS checks (`latest/download/version.json` + APK asset) with SHA-256 verification.
>
> **Recommended Resolution — Dual Gradle Product Flavors + GitHub Releases:**
> - **`offline` flavor (Strict Sandbox):** Zero `INTERNET`, zero `REQUEST_INSTALL_PACKAGES`, passes `PrivacyManifestTest`.
> - **`githubOta` flavor (Self-Updating Sideload):** Declares `INTERNET` (used *exclusively* to fetch `version.json` + APK from your public GitHub Releases) and `REQUEST_INSTALL_PACKAGES` (using Android `PackageInstaller`). Still zero analytics/telemetry and zero route data leaves the device.
> - **CI Pipeline (`.github/workflows/build-apk.yml`):** Uploads the `TripperBridge-debug-apk` Actions artifact *and* publishes/updates a rolling `latest` GitHub Release with `version.json` (`versionCode`, `versionName`, `sha256`, `apkUrl`, `changelog`) so the `githubOta` build prompts you in-app whenever a new CI build lands.

### High-Level Data Flow

```mermaid
flowchart LR
    GM["Google Maps + Calls + Notifs"] -->|"StatusBarNotification"| NLS["MapNotificationListener<br/>(NotificationListenerService)"]
    NLS -->|"Maps Turn Bitmap & Text"| CLS["TurnIconClassifier<br/>(32x32 Grayscale Hash + Fallbacks)"]
    NLS -->|"CATEGORY_CALL / Allowlist"| OVL["PodAlertOverlay<br/>(Priority + Auto-Restore Nav)"]
    CLS -->|"NavState Flow"| THROT["PacketThrottler<br/>(1 Hz + Immediate Significant Change)"]
    OVL -->|"Call / Notif Frame"| ENC["TripperProtocolEncoder<br/>(Header + Payload + Checksum)"]
    THROT -->|"Maneuver / Distance / ETA"| ENC
    ENV["Time / Light Sensor / Battery"] -->|"Theme & Alert Frames"| ENC
    ENC -->|"Serial GATT Write Queue"| FGS["TripperBridgeService<br/>(connectedDevice ForegroundService)"]
    FGS -->|"BluetoothGatt (autoConnect=true)"| POD["Royal Enfield Tripper Pod<br/>(RE_DISP)"]
    FGS -->|"Connect / Disconnect Events"| DB["TripperDatabase<br/>(Local Room Ride Logger)"]
    FGS <-->|"StateFlow & Hex Sniffer"| UI["Jetpack Compose UI<br/>(Cockpit / Diagnostics / Rides / Settings)"]
    QS["TripperTileService<br/>(One UI Quick Settings)"] <-->|"Start / Stop / Status"| FGS
```

---

## 2. UI/UX & Design System Specification (Material 3 + One UI + Apple Design Craft)

*Note on Guideline Scope:* Because TripperBridge is a native Android (Jetpack Compose / Material 3) application, Apple HIG **principles and foundations** (accessibility contrast, typography hierarchy, layout adaptability, dark-mode surface layering, clarity, and restraint) apply directly, while platform navigation/controls follow **Android Material 3 & Samsung One UI** conventions (`NavigationBar`, `Switch`, `TopAppBar`, `TileService`).

### Design Thesis
> *A distraction-free cockpit companion for Royal Enfield riders — anchored by one unmistakable circular **Tripper Pod Live Mirror**, engineered for sun-glare and night-ride legibility, with raw BLE packet diagnostics cleanly isolated for setup and reverse-engineering.*

### Color Token System & Contrast Verification

| Semantic Token | Dark Mode (Default Cockpit) | Light Mode (Daylight) | Contrast vs Card Surface | Role |
| :--- | :--- | :--- | :--- | :--- |
| `background` | `#0B0D10` | `#F5F6F8` | — | Screen canvas (OLED-friendly in dark) |
| `surfaceContainer` | `#151921` | `#FFFFFF` | — | Primary cards & grouped sections |
| `surfaceContainerHigh` | `#1E2430` | `#EAECEF` | — | Elevated sheets, hex console, pod bezel |
| `onSurface` | `#F4F6F9` | `#11161F` | **16.2:1** (Dark) / **18.1:1** (Light) | Primary labels & distance readouts |
| `onSurfaceVariant` | `#A3AEBE` | `#4A5568` | **7.5:1** (Dark) / **7.4:1** (Light) | Secondary captions, timestamps, subtitles |
| `primary` (Copper Amber) | `#E8923A` | `#B85D14` | `onPrimary` **8.1:1** (Dark `#0B0D10`) / **4.7:1** (Light `#FFFFFF`) | Primary CTA, active nav highlight, accent |
| `statusConnected` | `#34D399` | `#0E7C5B` | **9.6:1** (Dark) / **5.2:1** (Light) | Paired with check icon + text (never color alone) |
| `statusWarning` | `#FBBF24` | `#9A5B00` | **10.7:1** (Dark) / **5.4:1** (Light) | Reconnecting / throttled / permission needed |
| `statusError` | `#F87171` | `#B91C1C` | **6.4:1** (Dark) / **6.5:1** (Light) | Disconnected / GATT error |

### Ergonomics, Typography & Accessibility Rules
- **One UI Thumb Reachability:** Top-level navigation uses a 4-item bottom `NavigationBar` (`Cockpit`, `Diagnostics`, `Rides`, `Settings`), switching automatically to a `NavigationRail` on medium/expanded widths (tablets/foldables). Primary bridge action ("Start Bridge" / "Connect Pod") sits in the lower half of the Cockpit screen.
- **Touch Targets:** Minimum `48dp × 48dp` interactive targets with `>= 12dp` spacing between adjacent controls.
- **Typography:** System `Roboto` / Sans (Medium, Semibold, Bold; zero Ultralight/Thin weights). Tabular numerals (`fontFeatureSettings = "tnum"`) for distances/ETAs, and `FontFamily.Monospace` (`>= 12sp`) for GATT UUIDs, MAC addresses, and hex frames. Scales cleanly up to 200% system font size without clipping.
- **Signature Element:** The circular **Tripper Pod Hardware Mirror** at the center of the Cockpit tab — displaying the exact active maneuver icon, countdown distance, street instruction, and Day/Night pod ring state being transmitted over BLE.

---

## 3. GATT & BLE Protocol Placeholders (Ready for Wireshark `btatt` Log)

All UUIDs, opcodes, and byte layouts live in a single isolated specification object (`TripperProtocolSpec.kt`) so values captured from your Wireshark `btatt` HCI snoop log can be dropped in without touching UI or service code.

### 3.1 GATT Attribute Table Placeholders

```kotlin
object TripperProtocolSpec {
    // Device discovery filter
    const val DEVICE_NAME_PREFIX = "RE_DISP" // Classic 350 / Himalayan / Meteor Tripper Pod

    // TODO(btatt): Replace placeholder UUIDs with exact 128-bit UUIDs from Wireshark btatt discovery
    val TRIPPER_SERVICE_UUID: UUID = UUID.fromString("0000XXXX-0000-1000-8000-00805F9B34FB")
    val NAV_WRITE_CHAR_UUID: UUID  = UUID.fromString("0000YYYY-0000-1000-8000-00805F9B34FB") // Write / WriteWithoutResponse
    val POD_NOTIFY_CHAR_UUID: UUID = UUID.fromString("0000ZZZZ-0000-1000-8000-00805F9B34FB") // Notify / Indicate (ACK / Battery / Keepalive)
    val THEME_CHAR_UUID: UUID      = UUID.fromString("0000WWWW-0000-1000-8000-00805F9B34FB") // Optional separate characteristic or opcode
    val CCCD_UUID: UUID            = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
}
```

### 3.2 Byte-Frame Layout Placeholders

| Frame Type | Byte 0 (Header) | Byte 1 (Cmd/Type) | Byte 2 (Seq/Flags) | Bytes 3..N (Payload) | Final Byte (Checksum) | Notes from `btatt` |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Handshake / Auth** | `0xAA` *(TBD)* | `0x01` *(TBD)* | `0x00` | `[ProtocolVer, PhoneTimeHH, MM, SS, ...]` | `XOR / CRC8` *(TBD)* | Sent once after CCCD enable |
| **Nav Maneuver** | `0xAA` *(TBD)* | `0x02` *(TBD)* | `seq (0..255)` | `[maneuverId (1B), distHi, distLo, distUnit (1B), etaHi, etaLo, flags]` | `XOR / CRC8` *(TBD)* | Throttled to 1 Hz |
| **Day/Night Theme** | `0xAA` *(TBD)* | `0x03` *(TBD)* | `0x00` | `[0x00=Day / 0x01=Night]` | `XOR / CRC8` *(TBD)* | Triggered by time / lux |
| **Call / Msg Alert** | `0xAA` *(TBD)* | `0x04` *(TBD)* | `seq` | `[alertType (1B: 0x01=Call, 0x02=Notif, 0x03=LowBatt), state, utf8Len, textBytes...]` | `XOR / CRC8` *(TBD)* | Optional caller ID / app text (if pod firmware supports) |
| **Clear / Nav Ended** | `0xAA` *(TBD)* | `0x05` *(TBD)* | `seq` | `[0x00]` | `XOR / CRC8` *(TBD)* | Clears pod back to clock |

### 3.3 Maneuver ID Mapping Table (`ManeuverType.kt`)

| Enum Name | Placeholder Byte | Description |
| :--- | :--- | :--- |
| `NONE` / `CLEAR` | `0x00` | Idle / clock mode |
| `STRAIGHT` | `0x01` | Continue straight |
| `SLIGHT_LEFT` | `0x02` | Bear / slight left |
| `LEFT` | `0x03` | Turn left |
| `SHARP_LEFT` | `0x04` | Sharp left |
| `SLIGHT_RIGHT` | `0x05` | Bear / slight right |
| `RIGHT` | `0x06` | Turn right |
| `SHARP_RIGHT` | `0x07` | Sharp right |
| `U_TURN_LEFT` | `0x08` | U-turn (left-hand / India / UK) |
| `U_TURN_RIGHT` | `0x09` | U-turn (right-hand) |
| `ROUNDABOUT_EXIT_1`..`8` | `0x11`..`0x18` | Roundabout exits 1–8 |
| `ROUNDABOUT_GENERIC` | `0x10` | Unspecified roundabout |
| `FORK_LEFT` / `FORK_RIGHT` | `0x20` / `0x21` | Highway fork |
| `MERGE` | `0x22` | Merge onto road |
| `DESTINATION` | `0x30` | Arrived / checkered flag |

*(Exact opcodes are isolated in `ManeuverType.kt` for 1-line adjustment once verified in Phase 2's Raw Hex Sender.)*

---

## 4. Phased Implementation Breakdown

### Phase 1: Project Scaffold, Gradle Wrapper & CI/CD APK Pipeline
**Goal:** Establish a clean, reproducible Android 14–17 Kotlin/Compose project and a GitHub Actions pipeline that builds `app-debug.apk` and surfaces rich failure diagnostics.

**Deliverables & Exact File Paths:**
- `settings.gradle.kts` (Google, MavenCentral repositories; root project `TripperBridge`)
- `build.gradle.kts` (root plugin declarations)
- `gradle.properties` (AndroidX, Jetpack Compose, Kotlin code style, JVM args)
- `gradle/libs.versions.toml` (AGP, Kotlin, Compose BOM, Material3, Coroutines, DataStore, Room, Lifecycle, JUnit, Robolectric)
- `gradle/wrapper/gradle-wrapper.properties`, `gradle/wrapper/gradle-wrapper.jar`, `gradlew`, `gradlew.bat`
- `app/build.gradle.kts` (Namespace `com.tripperbridge`, `minSdk = 34`, `targetSdk = 35`, `compileSdk = 35`, Compose enabled, Java 17; optional `offline` / `githubOta` flavors pending confirmation)
- `app/proguard-rules.pro`
- `app/src/main/AndroidManifest.xml` (strictly NO `INTERNET` or `ACCESS_NETWORK_STATE` in `offline`/main manifest; declares `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`)
- `app/src/main/res/values/strings.xml`, `app/src/main/res/values/themes.xml`, `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml`
- `app/src/main/java/com/tripperbridge/TripperApplication.kt`
- `app/src/main/java/com/tripperbridge/MainActivity.kt` (minimal Material 3 shell verifying build)
- `app/src/main/java/com/tripperbridge/ui/theme/Color.kt`, `Theme.kt`, `Type.kt`
- `app/src/test/java/com/tripperbridge/PrivacyManifestTest.kt` (verifies `offline` `AndroidManifest.xml` contains zero network permissions)
- `.github/workflows/build-apk.yml` (exact workflow per specification below)

**GitHub Actions Specification (`.github/workflows/build-apk.yml`):**
- Triggers: `push` (`branches: [main]`), `pull_request`, `workflow_dispatch`.
- Runner: `ubuntu-latest`.
- Steps:
  1. `actions/checkout@v4`
  2. `actions/setup-java@v4` with `distribution: 'temurin'`, `java-version: '17'`
  3. `android-actions/setup-android@v3`
  4. `gradle/actions/setup-gradle@v4`
  5. `chmod +x gradlew`
  6. Build & capture verbose logs:
     ```bash
     set -o pipefail
     ./gradlew assembleDebug testDebugUnitTest --stacktrace --info --continue 2>&1 | tee build-output.log
     ```
  7. `if: failure()`: extract all `FAILURE:`, `e: `, and `Execution failed` blocks into `build-errors-summary.txt`, append to `$GITHUB_STEP_SUMMARY`, and upload `build-output.log`, `build-errors-summary.txt`, and `app/build/reports/` as artifact `build-failure-logs` (`retention-days: 14`).
  8. `if: success()`: upload `app/build/outputs/apk/debug/app-debug.apk` as artifact `TripperBridge-debug-apk` (`retention-days: 14`), plus optional rolling GitHub Release (`version.json` + APK) if OTA is enabled.

**Acceptance Criteria:**
- `./gradlew assembleDebug testDebugUnitTest` succeeds locally and on GitHub Actions.
- `PrivacyManifestTest` passes, confirming `INTERNET` and `ACCESS_NETWORK_STATE` are absent from the `offline` merged APK manifest.
- GitHub Actions produces downloadable `TripperBridge-debug-apk` on `main` push / `workflow_dispatch`.

---

### Phase 2: BLE Scanner, GATT Client & Diagnostic Packet Sniffer UI
**Goal:** Discover, bond, persist, and auto-reconnect to the `RE_DISP` Tripper Pod inside a `connectedDevice` Foreground Service, with a live GATT Explorer & Raw Hex Packet Sniffer UI for hardware verification.

**Deliverables & Exact File Paths:**
- `app/src/main/java/com/tripperbridge/data/preferences/TripperPreferences.kt` (DataStore storing bonded pod MAC, device name, auto-connect flag, MTU preference)
- `app/src/main/java/com/tripperbridge/ble/TripperProtocolSpec.kt` (UUIDs & packet placeholders)
- `app/src/main/java/com/tripperbridge/ble/BleScanner.kt` (`BluetoothLeScanner` filtered by `RE_DISP` name prefix / service UUIDs, RSSI stream)
- `app/src/main/java/com/tripperbridge/ble/GattWriteQueue.kt` (thread-safe sequential `Channel`-based GATT operation queue preventing Android's concurrent write drops)
- `app/src/main/java/com/tripperbridge/ble/TripperGattClient.kt` (`BluetoothGattCallback` wrapper, `autoConnect = true` support, service discovery, CCCD descriptor writes, TX/RX `SharedFlow<PacketLogEntry>`)
- `app/src/main/java/com/tripperbridge/service/TripperBridgeService.kt` (`ForegroundService` with `foregroundServiceType="connectedDevice"`, `NotificationChannel`, exponential backoff + `autoConnect` recovery)
- `app/src/main/java/com/tripperbridge/permissions/PermissionHelper.kt` (Android 14–17 runtime permission state & One UI Notification Listener settings intent helper)
- `app/src/main/java/com/tripperbridge/ui/diagnostics/DiagnosticsScreen.kt` (Live connection state banner, Scanner device picker, Discovered GATT Services/Characteristics UUID tree with R/W/N badges, Raw Hex Packet Sender with quick-fill maneuver & call/text probe presets, and live scrollable TX/RX hex console with local copy/clear)
- `app/src/main/java/com/tripperbridge/ui/diagnostics/DiagnosticsViewModel.kt`
- `app/src/test/java/com/tripperbridge/ble/GattWriteQueueTest.kt` (unit test verifying strict sequential GATT writes and timeout recovery)

**Acceptance Criteria:**
- App scans and finds nearby `RE_DISP` pod on Samsung One UI (Android 14–17) with runtime permission prompts handled cleanly (no Location permission requested).
- Bonded MAC persists in DataStore across app restarts; `TripperBridgeService` maintains persistent notification and auto-reconnects when pod powers back on.
- User can inspect all discovered GATT Services/Characteristics, send arbitrary hex bytes (plus test call/text payloads), and observe pod response/ACK notifications in the hex console.

---

### Phase 3: Notification Listener (`Maps`, `Incoming Calls`, `Phone Notifications`) & Turn Icon Classifier
**Goal:** Intercept live turn-by-turn navigation notifications from `com.google.android.apps.maps`, plus opt-in incoming call caller names (`CATEGORY_CALL`) and allowlisted phone notifications, and classify turn-arrow bitmaps into maneuver IDs offline.

**Deliverables & Exact File Paths:**
- `app/src/main/java/com/tripperbridge/nav/ManeuverType.kt` (all Tripper Pod maneuver enums & byte IDs)
- `app/src/main/java/com/tripperbridge/nav/NavigationState.kt` (immutable domain model: `maneuver`, `distanceValue`, `distanceUnit`, `instructionText`, `etaText`, `isNavigating`, `confidence`, `timestampMs`)
- `app/src/main/java/com/tripperbridge/nav/PodAlertOverlay.kt` (ephemeral alert model: `IncomingCall(callerName, number)`, `PhoneNotification(appName, title, body)`, `LowBattery(percent)`, with priority & auto-restore rules)
- `app/src/main/java/com/tripperbridge/nav/DistanceParser.kt` (parses `"250 m"`, `"1.4 km"`, `"500 ft"`, `"0.3 mi"`, `"12 min"`, `"1 hr 5 min"` safely across locale decimal separators)
- `app/src/main/java/com/tripperbridge/nav/TurnIconClassifier.kt` (normalizes `Icon`/`Bitmap` to 32×32 grayscale, computes 64-bit dHash + 4×4 directional pixel-density signature, matches against calibrated turn-arrow reference signatures + Hamming-distance confidence score; caches unknown hashes in memory for Diagnostics inspection)
- `app/src/main/java/com/tripperbridge/nav/MapNotificationListener.kt` (`NotificationListenerService` routing `com.google.android.apps.maps` -> `NavigationState`, `Notification.CATEGORY_CALL` -> `IncomingCall(callerName)` via `EXTRA_TITLE` without needing `READ_CALL_LOG`, and user-allowlisted packages -> `PhoneNotification` with automatic post-alert restoration to active navigation)
- `app/src/main/java/com/tripperbridge/nav/NavigationStateHolder.kt` (singleton `StateFlow<NavigationState>` + `StateFlow<PodAlertOverlay?>` + unknown icon debug snapshot buffer)
- `app/src/main/res/xml/...` & `AndroidManifest.xml` service entry (`BIND_NOTIFICATION_LISTENER_SERVICE`)
- `app/src/test/java/com/tripperbridge/nav/DistanceParserTest.kt`
- `app/src/test/java/com/tripperbridge/nav/TurnIconClassifierTest.kt` (synthetic arrow vector/bitmap fixture tests covering all maneuvers: straight, left/right, slight/sharp, U-turn, roundabout exits, destination)

**Hardware Note (Classic 350 Tripper Pod Capability):**
- Royal Enfield's Classic 350 Tripper Pod firmware natively focuses on turn arrows, distance, ETA, and status icons; whether caller name / notification text strings render in the secondary text line depends on the pod's `btatt` protocol opcodes. Phase 2's Diagnostics tab includes a **Call / Text Payload Probe** so we can verify directly on your pod whether it displays caller name text or falls back to an incoming-call icon alert.

**Acceptance Criteria:**
- Starting navigation in Google Maps immediately populates `NavigationStateHolder` with maneuver, distance, unit, street name, and ETA—with zero network calls.
- Incoming call notifications (`CATEGORY_CALL`) extract caller name cleanly and auto-restore active turn-by-turn navigation as soon as the call ends.
- Allowlisted phone notifications trigger a configurable brief overlay (e.g. 5s) before restoring navigation.
- Unit tests verify `DistanceParser` and `TurnIconClassifier` across all 15+ maneuver categories and edge-case locales.

---

### Phase 4: Protocol Encoder, Throttling, Smart Pod Controls & Optional OTA Updater
**Goal:** Encode `NavigationState` and `PodAlertOverlay` into spec-compliant Tripper BLE frames at a safe 1 Hz cadence, add automated Day/Night pod theming, and optionally check GitHub Releases for APK updates.

**Deliverables & Exact File Paths:**
- `app/src/main/java/com/tripperbridge/protocol/TripperProtocolEncoder.kt` (builds handshake, nav frame, theme frame, call/notification/battery alert frames, clear frame, plus configurable XOR/CRC8 checksum function)
- `app/src/main/java/com/tripperbridge/protocol/PacketThrottler.kt` (Kotlin Flow operator enforcing `<= 1 Hz` steady cadence while allowing immediate dispatch on maneuver-type transitions or call alerts and suppressing duplicate identical frames)
- `app/src/main/java/com/tripperbridge/sensors/PodThemeController.kt` (local time-of-day window e.g. 18:30–06:00 OR `SensorManager` `Sensor.TYPE_LIGHT` with 10-second hysteresis & lux threshold to emit `Day`/`Night` pod theme frames)
- `app/src/main/java/com/tripperbridge/alerts/PodAlertMonitor.kt` (local `ACTION_BATTERY_CHANGED` sticky monitor for phone low-battery warning `< 15%`, plus integration with `PodAlertOverlay` call & allowlisted notification priorities)
- *(Optional `githubOta` flavor)* `app/src/githubOta/java/com/tripperbridge/ota/GitHubUpdateChecker.kt` & `ApkInstaller.kt` (checks GitHub Releases `version.json`, verifies SHA-256, triggers Android `PackageInstaller` with `REQUEST_INSTALL_PACKAGES` and shows an in-app Update banner)
- Update `TripperPreferences.kt` (Day/Night mode: `Auto (Light Sensor)`, `Auto (Time)`, `Always Day`, `Always Night`; low-battery, incoming-call, and allowlisted notification toggles; configurable checksum mode)
- `app/src/test/java/com/tripperbridge/protocol/TripperProtocolEncoderTest.kt`
- `app/src/test/java/com/tripperbridge/protocol/PacketThrottlerTest.kt` (virtual-time `kotlinx-coroutines-test` verifying 1 Hz cap, deduplication, and immediate maneuver-change flush)

**Acceptance Criteria:**
- Rapidly emitted Google Maps updates (e.g., 10 updates/sec) are throttled to max 1 packet/sec unless the maneuver icon or alert priority changes, preventing BLE buffer overflow on `RE_DISP`.
- Ambient light drop or evening schedule sends the Night theme frame after hysteresis without rapid flickering.
- Encoder and throttler unit tests pass deterministically using `runTest` virtual time.

---

### Phase 5: One UI Polish, Quick Settings Tile & Local Ride Logger
**Goal:** Deliver a polished, dark-first riding cockpit UI, Samsung Quick Settings tile control, and automatic local-only Room DB ride logging.

**Deliverables & Exact File Paths:**
- `app/src/main/java/com/tripperbridge/tile/TripperTileService.kt` (`TileService` toggling `TripperBridgeService` from One UI Quick Settings panel, syncing tile active/inactive/unavailable state and pod subtitle)
- `app/src/main/java/com/tripperbridge/data/db/RideEntity.kt`, `RideEventEntity.kt`, `RideDao.kt`, `TripperDatabase.kt` (Room local database recording ride start/end, duration, pod MAC, maneuver count, peak/avg RSSI)
- `app/src/main/java/com/tripperbridge/data/db/RideLogger.kt` (listens to BLE connect/disconnect transitions to start/close ride sessions cleanly)
- `app/src/main/java/com/tripperbridge/ui/cockpit/CockpitScreen.kt` & `CockpitViewModel.kt` (Signature circular **Tripper Pod Hardware Mirror**, connection status pill with icon + text, permission/setup checklist card when incomplete, bottom-anchored primary Bridge toggle & quick Pod Theme pill, and optional OTA update banner)
- `app/src/main/java/com/tripperbridge/ui/rides/RidesScreen.kt` & `RidesViewModel.kt` (Local ride history list, total distance/duration/maneuver stats, local JSON/CSV export via `FileProvider`, delete single/all rides)
- `app/src/main/java/com/tripperbridge/ui/settings/SettingsScreen.kt` & `SettingsViewModel.kt` (Pod Day/Night automation, battery/call/notification toggles & app allowlist, One UI battery optimization guide, protocol/hex defaults, Privacy Guarantee sheet)
- `app/src/main/java/com/tripperbridge/ui/navigation/TripperNavHost.kt` (Responsive `NavigationBar` / `NavigationRail` scaffold with `WindowSizeClass`)
- `app/src/test/java/com/tripperbridge/data/db/RideLoggerTest.kt`

**Acceptance Criteria:**
- Rider can toggle TripperBridge directly from Samsung Quick Settings without opening the app.
- Connecting to `RE_DISP` starts a local ride record; disconnecting closes and persists it in Room DB.
- UI passes TalkBack content-description checks, 200% font-scale checks, Light/Dark contrast checks, and all unit/instrumentation tests pass in CI.

---

## 5. Verification Strategy

| Phase | Automated Verification (CI & Local) | Hardware / Manual Verification (One UI + Classic 350) |
| :--- | :--- | :--- |
| **Phase 1** | `./gradlew assembleDebug testDebugUnitTest` + `PrivacyManifestTest` + GitHub Actions artifact generation | Download `TripperBridge-debug-apk` from Actions and sideload onto Android 17 Samsung phone |
| **Phase 2** | `GattWriteQueueTest` + DataStore persistence unit test | Pair/scan `RE_DISP`, inspect live GATT UUID tree, send handshake & call/text probes to pod |
| **Phase 3** | `DistanceParserTest` + `TurnIconClassifierTest` (all 15+ maneuvers + call/notif parsing) | Start Google Maps turn-by-turn navigation & receive test call; verify arrow + caller ID mirroring |
| **Phase 4** | `TripperProtocolEncoderTest` + `PacketThrottlerTest` (`runTest`) | Ride/walk test verifying 1 Hz pod updates, day/night sensor switch, battery alert & optional OTA prompt |
| **Phase 5** | `RideLoggerTest` + Room DAO tests + `lintDebug` | Toggle via One UI Quick Settings tile, complete ride, inspect/export Room ride log |
