# Roamglyph Privacy Policy

Last updated: 2026-12-01

Roamglyph is designed as a local-first exploration tracker.

## What Roamglyph stores

When you grant location permission and use the app, Roamglyph can store:

- your last known location and reported accuracy;
- timestamped GPS points recorded during exploration sessions, including coordinates,
  accuracy and, when Android supplies them, speed, altitude, and provider name;
- whether each recorded point was accepted for exploration or rejected by the
  accuracy/teleport filter;
- exploration-session start/end times and local statistics;
- H3 map cells you have explored and, for newly recorded cells, their first-seen
  timestamp;
- whether background exploration is currently enabled.

This data is stored in the app's private local storage on your Android device.
Samples with invalid coordinates are not stored as GPS points; non-finite
optional speed or altitude values are omitted.

## What Roamglyph does not do

Roamglyph has:

- no Roamglyph account;
- no advertising SDK;
- no analytics SDK;
- no Firebase or Google Play Services dependency;
- no Roamglyph-operated backend receiving your location;
- no automatic upload of exploration history.

Android system cloud backup is disabled for the app. Use Roamglyph's explicit export
feature if you want a portable backup.

## Map network requests

The default online basemap is provided by OpenFreeMap and rendered with MapLibre.
Loading the map therefore sends normal HTTPS requests to OpenFreeMap infrastructure.
These requests can reveal the public IP address and the map area being viewed.
Those requests are governed by OpenFreeMap's privacy policy:

https://openfreemap.org/privacy/

Map data is derived from OpenStreetMap:

https://www.openstreetmap.org/copyright

You can alternatively import a local PMTiles v3 vector archive. The selected file
is copied into Roamglyph's app-private storage through Android's document picker.
When that local map is active, Roamglyph's bundled geometry style does not need map
tiles, glyphs, sprites, or POI data from the network. Removing the local map deletes
that private copy but does not delete exploration history or backups.

## Update network requests

From dev.26, development builds check public GitHub prereleases automatically
when the app resumes, or on demand. Automatic checks are normally limited to
once per 24 hours after a successful check; failed checks may be retried sooner.
Checking for or downloading an update contacts GitHub and can expose ordinary
connection metadata such as an IP address. Offline map rendering does not imply
that update checks are disabled.

## Discoveries

The Discoveries feature reads POI features from the same OpenMapTiles vector data
that is already loaded for the visible map. Classification and visit matching happen
locally on the device. Roamglyph does not send a separate discovery or POI lookup
request to a Roamglyph server.

When a POI lies inside explored H3 coverage, Roamglyph can store its identifier,
name, category, coordinates, discovery time when known, and source provenance in
the local database and portable backup.

## Export and import

Export happens only when you explicitly choose **Export backup** and select a
destination through Android's system document picker. A version-3 backup contains
explored cells, sessions, recorded GPS points, and persistent discoveries in a
documented JSON format. Import likewise happens only after you explicitly select a
file. Version-2 complete backups remain importable.

Legacy version-1 cell-only JSON exports remain importable.

Exported files contain sensitive location history. The selected document
provider may store or synchronize them outside the device.

Roamglyph does not receive a copy of exported or imported files. See
`docs/BACKUP_FORMAT.md` in the source repository for the portable format.

Individual sessions can also be exported as GPX 1.1 through Android's document
picker. GPX export contains accepted track coordinates, timestamps, and altitude
when available. Rejected GPS fixes, H3 coverage, discoveries, and other Roamglyph
database state are not included in GPX; use the full Roamglyph backup for complete
restore.

## Permissions

- **Location**: required to determine your position and reveal nearby cells.
- **Foreground service / location foreground service**: keeps an explicitly started
  exploration session running with the screen off.
- **Notifications**: used for the persistent foreground-service notification on
  Android versions where notification permission applies.
- **Internet**: used for the online basemap and update checks and downloads.

Roamglyph does not request contacts, phone, SMS, camera, microphone, or storage-wide
permissions.

## Source code

https://github.com/efremov-aleksei-96/roamglyph

Roamglyph is licensed under Apache-2.0.
