# Roamglyph

**Roamglyph** is a local-first, open-source Android exploration map. As you move
through the real world, nearby H3 cells become permanently explored.

Core functionality does not depend on a Roamglyph account or a
Roamglyph-operated server.

## Status

This source tree is the **0.5.0-dev.49** stabilization candidate; it does not
identify the latest published development APK. The target stable release is
**0.5.0**.

Inside the application, open **⋮ → Check for updates**. In dev.26 and newer
the app checks first-party public GitHub development prereleases automatically
on resume, normally no more than once per 24 hours after a successful check
(or on demand), can download the verified APK directly
and launch Android's installer. **Android still requires user confirmation.**
Each development version displays its source commit in **Version & Changelog**.
The publicly downloadable test APKs also remain available under
[GitHub Releases](https://github.com/efremov-aleksei-96/roamglyph/releases).

This is still an early project. The original GPS/background flow has been tested on
a physical Android device. The 0.5.0 development line now includes Room/SQLite
history, complete portable backups, adaptive Fog of War, local-first Discoveries,
and optional local PMTiles maps. These newer components still require a physical
ARM64 regression pass before the first public 0.5.0 release. Detailed route replay,
discovery collections, and route planning toward unexplored areas remain future
work.

## Experimental Renderer V2 (dev.30)

The test menu includes **Renderer V1 / Renderer V2 (test)**. V2 builds a
source-clipped Euclidean signed-distance mask in a background thread, with an
off-tile geographic halo and LOD mipmaps. It uses the existing hardware Canvas
compositing/camera cache while a truly shader-driven MapLibre renderer remains
future work. It is **opt-in**: V1 is the default and can be restored immediately.
Changing renderer does not alter visited H3 cells, GPS, sessions or backups.
Compare the two using **Performance diagnostics (test)**; on-device visual and
GPU-frame acceptance is not claimed.

## Experimental GPS corridors (dev.31)

An opt-in third renderer uses saved, accepted GPS points to draw rounded
walking/cycling corridors, composited with exact H3 footprints and source-bounded
feathering. The geographic ribbon is presentation-only, including at overview zoom. Breaks between sessions, time gaps and teleport-like jumps
are not connected. The historical H3 grid remains the database authority;
the new visual region is not recorded as visited. The prototype remains CPU
preprocessed and requires physical-device validation of raster shape,
performance and correctness. V1 remains the default and fallback.

## Organic contours (dev.32 experimental)

The test-only menu now includes **Renderer V4 — organic shape**. It changes
the geometry of the displayed coverage, not only the opacity around an
unchanged H3 outline. A two-pass, linear-time spatial occupancy filter replaces
repetitive hexagonal teeth with a geographically anchored smoothed silhouette.
Rounded accepted GPS ribbons are included; cosmetic coverage beyond the
original geometry has a nominal ~2.5m bound that still requires physical validation. Visited H3, GPS tracks,
statistics and JSON backups are unchanged.

V1 remains the default. CI tests assert significant synthetic tooth-amplitude
reduction, thin route continuity, no large false reveals, and exact cross-tile
matching. These checks **do not prove** that the user's real Pixel screenshot
is satisfactory: physical-device visual and GPU performance tests are required.

## Current features

- MapLibre Native map rendering.
- OpenFreeMap vector basemap based on OpenStreetMap.
- Android platform `LocationManager` — no Google Play Services dependency.
- Explicit foreground location service for screen-off/background exploration.
- Persistent foreground notification with a Stop action.
- H3 resolution 13 exploration grid.
- Each accepted fix reveals the current H3 cell plus its immediate neighbours,
  approximating a roughly 10 m exploration radius.
- GPS fixes worse than ±35 m are ignored for exploration.
- Room/SQLite storage for explored cells, exploration sessions, and GPS points.
- First-seen timestamps for newly explored cells.
- GPS teleport rejection in addition to the ±35 m accuracy filter.
- Portable streaming JSON backup/restore for cells, sessions, GPS points, and discoveries.
- Backward-compatible import of legacy 0.4.x cell-only JSON exports.
- Adaptive Fog of War with exact res-13 reveal geometry at normal street zoom.
- Exact H3 resolution 13 visited geometry at all zoom levels, bounded to the
  visible viewport for predictable performance.
- Persistent Fog of War on/off switch.
- Incremental on-screen H3 updates while tracking instead of reloading the entire
  visited-cell table for each newly explored cell.
- Local PMTiles v3 vector basemap import through Android's document picker.
- One-tap switching between online OpenFreeMap and an app-private local PMTiles copy.
- Fully offline geometry style for OpenMapTiles-compatible archives: buildings,
  streets, water, parks, landuse and boundaries without remote glyph/sprite requests.
- Local PMTiles can be removed independently of exploration history and backups.
- Local History & statistics screen with total distance, tracked time, sessions,
  GPS-fix counts, explored area, discoveries, and the 100 most recent sessions.
- Streaming GPX 1.1 export for individual sessions using accepted GPS fixes only,
  with timestamps/altitude and segment breaks across long GPS gaps.
- Smooth manual recentering without forced camera-follow while browsing.
- No account, ads, analytics, Firebase, or mandatory backend.

## Privacy

Location history and explored cells remain in the app's private local storage.
Roamglyph does not upload them to a Roamglyph server. Android cloud backup is
disabled. See [PRIVACY.md](PRIVACY.md).

The default map is online and served by OpenFreeMap over HTTPS. Optionally, a user
can import a PMTiles v3 vector archive using the OpenMapTiles schema. Roamglyph
copies that archive into app-private storage and can render its geometry without
network access. The first offline style intentionally omits text labels because it
does not depend on remote glyph or sprite resources.

Discoveries are derived locally from POI features already present in whichever
OpenMapTiles vector source is active; Roamglyph does not contact a separate POI
service.

## Open-source distribution

Roamglyph is licensed under **Apache-2.0**.

The runtime is kept compatible with F-Droid's FLOSS requirements: proprietary
Google Play Services, Firebase, ad, and analytics SDKs are forbidden by CI.

Upstream Fastlane/F-Droid listing text lives under
`fastlane/metadata/android/`.

See [docs/DISTRIBUTION.md](docs/DISTRIBUTION.md) for release, signing, F-Droid,
and IzzyOnDroid details. The required physical-device checks before the first
public release are in [docs/RELEASE_CANDIDATE_QA.md](docs/RELEASE_CANDIDATE_QA.md).

## Android configuration

- Application ID: `com.sensareth.roamglyph`
- minSdk: 29
- targetSdk / compileSdk: 36
- JDK: 17
- Gradle: 9.6.0
- Android Gradle Plugin: 9.4.0

## Build

With JDK 17, Android SDK platform 36, and Gradle 9.6.0 installed:

```bash
gradle :app:assembleDebug
```

Verification:

```bash
gradle :app:testDebugUnitTest
gradle :app:lintDebug
gradle :app:assembleRelease
```

A release build without signing environment variables is intentionally unsigned so
source-based repositories such as F-Droid can rebuild and sign it themselves.

## Installable development APK signatures

From dev.25, GitHub Actions publishes development APKs only if they are
signed with a **persistent, dedicated test certificate**. This makes normal
in-place updates possible without repeatedly uninstalling the application.
The one-time setup is documented in [docs/DEV_SIGNING.md](docs/DEV_SIGNING.md).
Raw PR CI artifacts and locally built unsigned or temporarily signed APKs
must not replace officially published, persistently signed development APKs.

Android requires uninstalling a previously installed dev.24 APK **once**
to switch from its ephemeral debug certificate to the persistent dev.25
certificate. Export and verify the JSON backup before uninstalling.
Official release/F-Droid packages may use different certificates.

## Signing warning for early testers

The debug key used by development versions through 0.4.0 was accidentally committed
to this public repository and is permanently untrusted.

Before installing the first official securely signed release, export your history.
A one-time uninstall/reinstall may be required because Android will reject a new
certificate as an in-place update.

## Attribution

See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Map data © OpenStreetMap contributors. The default basemap is served by OpenFreeMap
and rendered using MapLibre.
