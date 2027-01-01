# Contributing to Band9 Manager

Thanks for contributing to **Band9 Manager** — an offline-first Android QuickApp/Watchface manager and static Web Catalog for Xiaomi Smart Band 9 (Vela OS).

## Architectural Guardrails

- **Zero-Internet Android APK:** Never add `android.permission.INTERNET`, `FOREGROUND_SERVICE`, `POST_NOTIFICATIONS`, or any third-party networking/telemetry SDK to `AndroidManifest.xml` or `src/`.
- **Zero-Dependency Static Web Catalog:** Keep `docs/` pure HTML, CSS, and vanilla ES2020 JavaScript with zero external CDNs, tracking scripts, or build bundlers.
- **No Re-Hosted Third-Party `.rpk` Binaries:** Only link to official upstream release assets (GitHub Releases) with verified SHA-256 checksums in `docs/data/catalog.json`.

## Prerequisites

- **JDK 17+** (`javac`, `java`, `keytool`)
- **Android SDK** at `%LOCALAPPDATA%\Android\Sdk` with `build-tools\36.0.0` and `platforms\android-36\android.jar`
- **PowerShell 5.1+** (Windows) for `build.ps1`
- **Node.js 20+** (optional, for `node --check` on `docs/*.js`) and **Python 3** (optional, for local static preview)

## Local Setup & Verification

```powershell
git clone https://github.com/Raincl-oud/band9-manager.git
cd band9-manager

# Run pure-Java protocol/battery tests, compile APK, verify with apksigner,
# and sync docs/downloads/Band9Manager.apk + docs/data/catalog.json:
powershell -ExecutionPolicy Bypass -File .\build.ps1 -DebugSign

# Preview the static Web Catalog locally:
python -m http.server 4173 --directory .\docs
```

## Submitting a `.rpk` QuickApp to the Catalog

1. Open the **Submit `.rpk`** dialog on the Web Catalog (`https://raincl-oud.github.io/band9-manager/`).
2. Drop your `.rpk` file to parse `manifest.json` and compute its real SHA-256 checksum locally in the browser.
3. Copy the generated JSON entry and append it to `docs/data/catalog.json` via a Pull Request with a direct upstream release URL and source repository link.

## Branch & Commit Conventions

- Create a descriptive branch from `main` (e.g., `feat/catalog-entry-foo`, `fix/rfcomm-timeout`).
- Follow [Conventional Commits](https://www.conventionalcommits.org/):
  - `feat:` new user-facing feature
  - `fix:` bug fix or edge-case patch
  - `docs:` documentation, `README.md`, or screenshots
  - `refactor:` internal restructure without behavior change
  - `chore:` build scripts, tooling, or version sync

## Pull Request Checklist

- [ ] `.\build.ps1 -DebugSign` builds cleanly and all `Band9ProtocolTest` cases pass.
- [ ] `aapt2 dump permissions` confirms zero `INTERNET` permission in the APK.
- [ ] No keystores (`.jks`, `.pass`), personal Mi Fitness logs, or secrets are staged.
- [ ] Any `docs/data/catalog.json` entry includes a verified SHA-256 hash and direct upstream link.
