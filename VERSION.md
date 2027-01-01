# Version Tracker

Current: **0.24.10**

## History
- 2027-01-01 | **0.24.10** (from 0.21.10) | `+0M +3m +0f` | Add offline .rpk logo and WatchFace capsule previews in APK plus automatic .rpk icon extraction and live preview in Web Catalog
  - `minor`: Extract and locally cache real .rpk raster logos in Band9 Manager for the staging card and Apps tab with deterministic monogram fallback
  - `minor`: Add mini Band 9 OLED capsule watchface previews in the Faces tab
  - `minor`: Extract real .rpk icons in the Web Catalog inspector with local canvas sanitization and live OLED preview in the Submit dialog and catalog cards
- 2027-01-01 | **0.21.10** (from 0.19.8) | `+0M +2m +2f` | Clean up mobile header layout, add language dropdown, simplify Install tab, and harden Submit .rpk validation
  - `minor`: Replace the header language toggle with a compact dropdown aligned inline with the brand wordmark
  - `minor`: Add strict per-field security, URL, and manifest validation to the Submit .rpk form with a single free-form description field
  - `fix`: Remove the Band 9 OLED preview stage from the Install tab and balance the hero with the Zero-Internet Proof card
  - `fix`: Remove the Submit .rpk button from the top header to eliminate mobile header wrapping
- 2027-01-01 | **0.19.8** (from 0.15.8) | `+0M +4m +0f` | Restructure web catalog into 3 tabs (Install, Catalog, Docs) with prominent Submit .rpk CTAs and direct APK catalog routing
  - `minor`: Add dedicated Install tab with intro, APK download, and 3-step quick start inside a 3-tab shell
  - `minor`: Add automatic ?tab=catalog routing from Band9 Manager APK with zero-FOUC tab initialization
  - `minor`: Add high-visibility Submit .rpk CTA buttons across the header, Install, Catalog, and Docs views
  - `minor`: Replace the setup progress checklist with a structured Read-mode Documentation tab and FAQ
- 2027-01-01 | **0.15.8** (from 0.15.7) | `+0M +0m +1f` | Fix mobile responsive grid overflow and add repository documentation
  - `fix`: Prevent horizontal overflow on narrow mobile viewports by using minmax(0, 1fr) in responsive CSS grids
- 2027-01-01 | **0.15.7** (from 0.9.5) | `+0M +6m +2f` | Ship public static Web Catalog and zero-Internet APK v2 upgrade
  - `minor`: Add Android ACTION_VIEW and ACTION_SEND intent handlers for .rpk files with always-stage verification card
  - `minor`: Add offline SHA-256 computation and 1-tap clipboard hash verifier with mismatch confirmation guard
  - `minor`: Add zero-Internet browser shortcuts to Band9 Web Catalog and BandBBS
  - `minor`: Add 1-connect battery drain estimation from Band 9 lastChargeTs and automatic Mi Fitness log battery history import
  - `minor`: Add persistent release keystore signing and automatic docs/downloads APK and catalog.json sync in build.ps1
  - `minor`: Add public Swiss Industrial Light and Obsidian Dark static Web Catalog in docs/ with interactive Band 9 OLED preview and client-side .rpk PR generator
  - `fix`: Bound manifest.json ZIP decompression to 512 KB on incoming .rpk intents and guard staged auto-install against mid-connect hash mismatch or file replacement
  - `fix`: Restrict catalog.json APK downloadPath to safe relative .apk paths
- 2027-01-01 | **0.9.5** (from 0.8.2) | `+0M +1m +3f` | Support Mi Fitness 3.60+ logs, improve sync resilience, and add Channel-5 shortcut
  - `minor`: Support Mi Fitness 3.60+ redacted-MAC logs with automatic bonded MAC suffix resolution and add 1-tap Mi Fitness App Info shortcut
  - `fix`: Fetch QuickApps and WatchFaces before optional 2/62 storage query, route unsolicited 20/0 and 4/0 pushes, and log all sync/disconnect steps
  - `fix`: Pass -encoding UTF-8 to javac so em-dash and middle-dot characters render cleanly
  - `fix`: Suppress misleading not-bonded warning before Bluetooth permission is granted
- 2027-01-01 | **0.8.2** (from 0.7.2) | `+0M +1m +0f` | Upgrade launcher icon to polished adaptive vector icon
  - `minor`: Redesign app launcher icon as layered Android adaptive vector icon with metallic Band 9 capsule, telemetry arc, 2x2 app grid, and Android 13+ monochrome support
- 2027-01-01 | **0.7.2** (from 0.7.0) | `+0M +0m +2f` | Fix immediate crash on launch
  - `fix`: Move WindowInsetsController configuration after setContentView to prevent Android 11+ launch crash
  - `fix`: Package classes.dex uncompressed for API 36 alignment and add startup error fallback screen
- 2026-12-31 | **0.7.0** (from 0.0.0) | `+0M +7m +0f` | Initial Band9 Manager offline Android APK release
  - `minor`: Add persistent RFCOMM SPP Band9Session with 25-second heartbeat and foreground-only Channel 5 teardown
  - `minor`: Add QuickApp manager to list, uninstall with guarded Force Uninstall, launch, and sideload .rpk packages
  - `minor`: Add Watchface manager to list, switch active face, and safely delete custom faces
  - `minor`: Add Device inspector with firmware info, native Canvas storage bar, and local battery drain-rate tracker
  - `minor`: Add Raw Protobuf Probe and redacted telemetry log console
  - `minor`: Add local credential persistence with bonded-first multi-device Mi Fitness log picker
  - `minor`: Add Obsidian Instrument 4-tab OLED UI with expressive native spring animations and haptics
