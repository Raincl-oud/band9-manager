# Band9 Manager

Offline-first Android companion manager (**zero `INTERNET` permission**) and public static **Web Catalog** for installing, inspecting, and managing `.rpk` QuickApps, Watchfaces, and honest Battery Health telemetry on **Xiaomi Smart Band 9** (Vela OS) alongside official Play Store Mi Fitness.

**Live Web Catalog & APK Download:** https://raincl-oud.github.io/band9-manager/

![Band9 Manager Web Catalog — Desktop View](docs/screenshots/catalog-desktop.png)

<details>
<summary>Mobile View Preview</summary>

![Band9 Manager Web Catalog — Mobile View](docs/screenshots/catalog-mobile.png)

</details>

## Architecture

| Component | Location | Responsibility |
| :--- | :--- | :--- |
| **Band9 Manager APK** | `src/`, `res/`, `AndroidManifest.xml` | 100% offline Bluetooth Classic RFCOMM SPP (`BA DC FE` / L1 V2 / `miwear-auth`) manager for QuickApps, Watchfaces, Device Info, and local Battery Health tracking. |
| **Static Web Catalog** | `docs/` | Zero-dependency GitHub Pages storefront (`index.html`, `styles.css`, `app.js`, `rpk-inspector.js`, `data/catalog.json`) with Swiss Industrial Light & Obsidian Dark themes, interactive `192x490` OLED capsule preview, SHA-256 copy chips, BandBBS shortcut, and client-side `.rpk` PR snippet generator. |
| **Zero-Gradle Build** | `build.ps1`, `tests/` | Runs desktop JVM tests (`Band9ProtocolTest`), compiles resources & DEX with `aapt2`/`javac`/`d8`, signs the APK, and syncs `docs/downloads/Band9Manager.apk` + `docs/data/catalog.json`. |

## Key Features

- **Strict Zero-Internet APK:** Uses only Bluetooth permissions (`BLUETOOTH`, `BLUETOOTH_ADMIN` <= API 30, `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` with `neverForLocation`). No network, foreground service, or notification permissions.
- **Direct `.rpk` Intent Handoff & Offline SHA-256 Guard:** Open or share any `.rpk` from your browser/Files app directly into Band9 Manager, inspect parsed `manifest.json` metadata and local SHA-256 hash, verify against the catalog checksum in 1 tap, and flash over local RFCOMM.
- **Mi Fitness 3.33+ & 3.60+ Log Support:** Imports Band 9 encryption keys (including 3.60+ redacted-MAC suffix resolution) and wearable battery history snapshots locally without root.
- **Honest Battery Health Telemetry:** Computes discharge-cycle drain and 1-connect `lastChargeTs` estimates without persistent background wakelocks.
- **Safe Watchface & QuickApp Management:** Blocks accidental deletion of active/system watchfaces and isolates RFCOMM sessions cleanly while respecting HyperOS Channel 5 contention.

## Building from Source

Requires **JDK 17+** and **Android SDK** (`build-tools\36.0.0`, `platforms\android-36\android.jar`) on Windows:

```powershell
# Build with persistent local release keystore (%USERPROFILE%\.android\band9manager-release.jks):
powershell -ExecutionPolicy Bypass -File .\build.ps1

# Or build with debug signing for quick local testing:
powershell -ExecutionPolicy Bypass -File .\build.ps1 -DebugSign

# Preview the static Web Catalog locally:
python -m http.server 4173 --directory .\docs
```

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for local build instructions, architectural rules, and how to submit verified `.rpk` QuickApps to `docs/data/catalog.json`.
