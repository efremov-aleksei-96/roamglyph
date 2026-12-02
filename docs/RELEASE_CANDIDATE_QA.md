# Roamglyph 0.5.0 release-candidate acceptance

This is a release gate, not a claim that the 0.5.0 features have already passed
physical-device testing. Automated AOSP smoke tests prove launchability, but do
not exercise a full ARM64 GPS ride, map rendering performance, or Android
document-provider interoperability.

## Before installing an RC

If using any 0.4.x prototype or previously installed CI debug APK:

1. Stop exploration.
2. Export the **full JSON backup** using the in-app menu.
3. Confirm the file is non-empty and saved outside app-private storage.
4. Keep a second copy elsewhere, if practical.
5. Only then uninstall an older build if Android rejects the new signing
   certificate. The historical 0.4.0 signing certificate is compromised;
   never rely on it for release updates.
6. Install the new test APK and restore the saved JSON.

The full JSON backup is required to preserve explored cells, session history,
and Discoveries. **GPX is not a replacement for a full Roamglyph backup.**

## User-reported QA evidence

On 2026-10-10, the user reported a successful JSON history restore on
their Android device. This establishes a smoke check for import, but does
**not** yet prove the full export → reinstall → restore → duplicate import
matrix or exact restored counts. Those remain required below.

## Required physical-device checks (ARM64, Android 15/16)

| Area | Procedure | Acceptance |
| --- | --- | --- |
| First launch | Grant location and notification permissions | No crash; current position and status work |
| Background GPS | Start, turn screen off, move 500 m | H3 cells accumulate while foreground service stays active |
| Bicycle | Ride at varying speeds, including hill climbs | Reasonable route with no systematic false reveals |
| Accuracy | Temporarily obstruct GPS / go indoors | Poor fixes do not produce remote clusters |
| Location toggle | Disable Android Location; re-enable later, including while Activity is backgrounded | UI shows `Location disabled`; tracking resumes fixes without a new Start |
| Fog (dev.24 physical acceptance) | Quickly pan left/right twice across the same explored route, then pinch to city and street zoom | Smoothly registered world tiles; no newly exposed unvisited land, no rectangular cuts or H3-staircase glare, no repeatable UI stalls after cache warmup |
| Dense-coverage overview (dev.29 Pixel regression) | With 29,831+ res-13 cells, zoom out around Yerevan from z14 to z12.8, wait, pan away and return; repeat with tracking on and off | Exact already visited routes remain visible after tiles load; no permanently dark city blocks, no falsely revealed roads, no need to toggle Fog/restart |
| Zoom accuracy | Compare a thin discovered trail at street/city/country zoom | Never expand partial H3 parents; visited area gets smaller in screen pixels as expected and can become subpixel |
| Screen-space edge smoothing | Inspect boundaries including sparse isolated visited areas | Supersampled, softly fading cutouts without conspicuous hexagonal sawteeth; narrow routes remain visible |
| Rounded silhouette | Inspect isolated explored H3 cells and long connected trails while zooming | Corners visibly curved, not just blurred straight hex edges; no unvisited area opens |
| Zigzag simplification | Inspect long cycle paths at street and overview zoom | Unneeded hex sawteeth straightened with curved bends; true visited area is not exaggerated |
| Smoothed occupancy silhouette | Compare the same visited junction on dev.19 and dev.20 at identical map zoom | H3 corners do not form a repeating sawtooth outline; broad areas have a clearly visible smooth multi-pixel inward gradient, and thin routes remain distinguishable without outward reveal |
| Continuous pinch zoom | Pinch rapidly both in and out repeatedly around an explored route | Cached inward-feather mask follows actual map coordinates, never reveals beyond the exact H3 footprint, and never exposes a lateral strip |
| APK version identity | Inspect installed About screen and APK filename | Distinct 0.5.0-dev.25+g&lt;commit&gt; displayed; downloadable artifact filename contains same commit |
| Check for updates dialog | Tap ⋮ → Check for updates, then repeat from Version & Changelog | Installed dev.18 version in title and both clickable website choices (not just a text-only message) |
| Update destinations | Select each website choice with internet | Official releases link opens GitHub Releases; test builds link opens main-branch Android CI runs, which contain downloadable development APKs under Artifacts; no auto-install |
| Discovery emoji | Inspect museum, nature, landmark and hint POIs | Category-specific emojis visible above fog, tappable POI details preserved; icons also visible with Fog off |
| Offline changelog | Open menu ⋮ → Version & Changelog without internet | Installed version shown dynamically, bundled 0.5.0 release notes readable without GitHub |
| Fog edge quality | Inspect a visited border at multiple zooms | No repeated grid, rounded softly shaded border, and no artificially opened unvisited pixels |
| Fine zoom detail | Zoom from street to city scale | All visible explored geometry derives from exact resolution-13 cells; no zoom-dependent parent-cell expansion |
| Map controls and scale | Tap + and −, pinch, and swipe | The continuously displayed z-level matches MapLibre's fractional camera zoom to 0.1; controls do not obstruct GPS recenter or tracking |
| Fog persistence | Toggle Fog off/on; restart app | Setting and explored territory persist |
| Discoveries | Explore near mapped POIs, pan away and back | Anonymous hints appear before visits; discovered POIs persist after eligible exploration |
| Online map | Test street/building details on Wi-Fi | Buildings, roads, and basic styling render; attribution remains available |
| Offline map | Import valid OpenMapTiles-schema PMTiles v3 MVT, enable it, turn off internet | Streets/buildings/water render without online tile requests |
| Offline limitation | Inspect offline map labels and POIs | Basic offline style is intentionally label-free; map geometry works |
| Map switching | Switch online/offline several times | GPS history, Fog, and Discoveries remain unchanged |
| History | Record a short session and Stop | Session and aggregates appear; app restart preserves them |
| GPX | Export the short session to a document provider | GPX opens in another GPX-capable app; chronological route and timestamps present |
| Full backup | Stop tracking, export JSON v3; import twice | Sessions, cells, points, Discoveries restored; second import has no duplicates |
| Old backup | Import a version-1 cell-only JSON and a version-2 backup | Old history remains valid and metadata are not invented |
| Offline map deletion | Disable internet, remove local PMTiles; repeat across Activity recreation, then import another map | File removal does not wait for online style; overlapping file changes are refused; latest completed map state is reloaded; no history deleted |
| Automatic benchmark isolation | Let normal POI scanning settle, pause tracking, run automatic camera sweep with Discoveries enabled, including map recreation | Benchmark camera targets do not initiate discovery scans or writes, GPS/history unchanged; normal scanning resumes after the original map returns; an already executing pre-benchmark scan may finish |
| Battery/process | Run a typical extended ride | No unexpected exit, repeated freezes, or unusual battery drain |
| Restart | Force-close/open while recording; stop from notification | Recoverable state; stopping terminates foreground tracking |
| Rapid tracking commands | Start, immediately Stop, then Start again before the first session initialization or close completes; repeat Stop from notification | Earlier queued fixes stay with their original session; no post-stop callback enters the new session, old close cannot stop the new run, final Stop closes the right session |

## Renderer V2 prototype (dev.30)

- On the same stored 29,964-cell Pixel history, test menu → V1 and V2,
  zoom z12.8 / z14.0 / z17.7, wait for tiles, pan away and return.
  Never lose a previously visible valid route or open unvisited pixels.
- Run local Performance diagnostics separately for each renderer with Fog ON
  and Fog OFF. Reset counters for each run, share the complete reports;
  Window FrameMetrics do not establish MapLibre GPU/GL composition FPS.
- At street zoom compare H3 corner teeth, corridor softness and overlap
  of adjacent tile borders. Confirm no rectangle/grid seams at tile edges.
- Restart the app and verify selected renderer persists, history count and
  Discoveries unchanged, and that switching back to V1 requires no reinstall.
- Treat the native MapLibre shader backend, if pursued, as a later milestone,
  distinct from this CPU-preprocessed SDF first prototype.

## Organic V4 shape acceptance (dev.32)

- Compare the same saved block around the user's z17.7 screenshot
  (32,917+ H3 cells): V1 / V3 / V4, with an unchanged camera location.
  Record the actual screen; the repeating H3 staircase must be gone
  rather than simply softened or hidden by an excessive feather.
- At z12.8 and z14 verify already visited route segments remain visible
  and no hard tile rectangles or large false reveals appear.
- Zoom to a single thin recorded corridor: verify the route stays open.
  A visual extension outside saved coverage must remain within the
  2.5m cosmetic bound (except a genuine 10m GPS route ribbon).
- Compare Fog ON/OFF using matched camera gestures and Perfetto for
  native MapLibre GPU/render-thread timing; Window FrameMetrics alone
  cannot prove map FPS. Check memory under 64MiB tile-cache budget.
- A CI-green build is not final acceptance; V1 remains default until
  these real-device checks pass.

## Automatic gates

GitHub Actions must pass on the **exact release candidate head**:

- testDebugUnitTest;
- lintDebug;
- assembleDebug;
- unsigned assembleRelease;
- proprietary-runtime dependency check;
- committed-keystore rejection;
- AOSP Activity launch + HistoryActivity launch.

These automated checks do **not** guarantee runtime behavior on a physical device.
The serial tracking-queue regressions cover command ordering, delayed initialization,
failed initialization, duplicate Stop and abandonment without a fabricated end.
They do not qualify Android service callbacks or real provider availability changes.

The automated backup suite includes a four-table stable-key conflict test and
a 30,000-cell / 1,001-session / 1,001-point / 1,001-discovery paged export.
The dense fixture uses synthetic storage IDs and does not qualify native H3 or
maximum supported history size. Its measured export time is environment-specific.
The native v1/v2/v3 restore-and-repeat case runs only on an isolated ARM/ARM64
Android test target, where H3 loader failure is a test failure. The pinned
H3 Android 4.5.0 library does not ship x86_64 native code. The existing x86_64
smoke job verifies the emulator ABI and excludes exactly this native-only
method; all thirteen required Android cases remain mandatory. Missing or skipped
native evidence is not acceptance. On a compatible disposable ARM target, run
the native case explicitly (not on a user's installed app or real history):

```sh
gradle --no-daemon :app:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.sensareth.roamglyph.data.BackupCompatibilityTest#nativeArmV1V2V3RestoreAndRepeat'
python3 scripts/check-runtime-smoke.py --native-results
```

Use fresh test results for the exact source SHA. The selected native method
fails on an incompatible ABI or loader failure; the native evidence gate
requires successful execution, never a skip.

## Before pushing the stable tag

- All required physical checks are marked PASS, or a known limitation is clearly
  documented and judged acceptable for the first release.
- Capture **actual** screenshots from the tested build for
  `fastlane/metadata/android/en-US/images/phoneScreenshots/`.
- Create a new, private release signing key (not the committed historical key),
  configure GitHub Actions secrets, and securely back up the key outside GitHub.
- Confirm `versionName`, `versionCode`, changelog and F-Droid recipe match.
- Only then create a `v0.5.0` tag on an approved `main` commit and verify
  `apksigner` output and release SHA-256 checksums.
- Request inclusion in F-Droid/IzzyOnDroid **after** the actual release exists;
  store acceptance is controlled by their maintainers and is not guaranteed.

## Known limitations of the first RC

- Offline PMTiles must be OpenMapTiles-schema **MVT vector archives**. Arbitrary
  PMTiles packages may be readable but not compatible with the bundled style.
- The initial offline style does not include text labels, glyphs, or sprites.
- Imported local PMTiles files are stored in app-private storage; the user must
  independently obtain and retain a copy of the map package.
- GPS route, explored cells, and POI availability depend on device location
  quality and coverage of the imported/online map data.


## Dev.24 on-device performance validation (required; CI smoke is not enough)

- Confirm installed version `0.5.0-dev.24+g<commit>`.
- Pause exploration where possible. At the *same camera angle and zoom*, fling repeatedly over a previously opened road, first with Fog ON then Fog OFF. Compare with an ordinary map gesture before toggling; record a 10-second screen capture of both.
- Debug logcat tag `RoamGlyphFrames` provides window frame duration averages and 16.7/33.3 ms outliers over 240 frames (local only). This is a **partial metric**: the native MapLibre Surface may render on a different thread; use Perfetto or Android GPU Inspector to confirm GPU-side stalls on Pixel.
- Assess the outer white mask and tile boundaries at street/city zoom. One-cell routes must remain visible and visited area must never expand into genuinely unvisited terrain.
- Hardware compositing and conservative raster filtering are architectural changes. Treat passing JVM tests, Android lint, and emulator launch as *necessary but insufficient* for performance and visual acceptance.


## Development signing acceptance (dev.25)

- Verify the `roamglyph-dev25-signed-apk` artifact was published by the
  `main` Android CI workflow, not an ephemeral PR runner.
- Compare `apksigner verify --print-certs` certificate SHA-256 across two
  separately triggered main-branch builds: they must be identical.
- Install build A, collect some data, then install higher-versionCode build B
  **without uninstalling**. Previously explored cells, session history and
  preferences must remain.
- A one-time JSON-export/uninstall/import migration from dev.24 is expected.
  Tests are not complete if this is confused with routine update behavior.

## dev.26 in-app update path

1. Install dev.26 via its public GitHub development prerelease; ensure
   signature is identical to dev.25's private test channel.
2. Check updates from menu when current: report up-to-date, no installer.
3. Publish a higher-numbered dev.27 signed with the *same* key; opening
   dev.26 should offer an update at most once per day, or immediately via
   menu. Download must verify SHA-256, package ID, versionCode, certificate.
4. Accept Android's one-time sideload permission if needed and then explicitly
   confirm installation. Verify history, preferences and discoveries survive.
5. Test offline, malformed/truncated APK, wrong checksum/identity, tracking
   active, and cancellation: **none** may install untrusted data.
6. Physical Pixel dev.25 reported still-jagged H3 boundaries and panning
   micro-stutter despite dev.24 renderer rewrite. Keep issue #24 open;
   require device logs/Perfetto before another fog geometry change.
