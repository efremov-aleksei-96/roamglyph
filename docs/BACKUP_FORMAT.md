# Roamglyph portable backup format

Roamglyph backups are intentionally independent of any Roamglyph server or map
provider.

## Version 3

Version 3 extends the complete version-2 backup with persistent discoveries.
Roamglyph continues to import version 2 and the legacy version-1 cell format.

The exported file is UTF-8 JSON with this top-level structure:

```json
{
  "format": "roamglyph-backup",
  "version": 3,
  "h3_resolution": 13,
  "exported_at_ms": 0,
  "cell_count": 0,
  "session_count": 0,
  "gps_point_count": 0,
  "discovery_count": 0,
  "visited_cells": [],
  "sessions": [],
  "gps_points": [],
  "discoveries": []
}
```

The count fields are informational. Import validates the actual arrays.

### discoveries

Each item contains:

- `discovery_id`: stable identifier derived from the map-source POI;
- `name`: the revealed display name;
- `category`: Roamglyph discovery category;
- `subclass`: optional source POI subclass;
- `latitude`, `longitude`;
- `h3`: the resolution-13 cell containing the POI;
- `discovered_at_ms`: first-known exploration timestamp or `null` for legacy
  coverage where the historical time is unknown;
- `source`: provenance label.

A discovery is portable personal history. Restoring it does not imply that a future
competitive/verified system must accept it for ranking.

## Version 2

The exported file is UTF-8 JSON with this top-level structure:

```json
{
  "format": "roamglyph-backup",
  "version": 2,
  "h3_resolution": 13,
  "exported_at_ms": 0,
  "cell_count": 0,
  "session_count": 0,
  "gps_point_count": 0,
  "visited_cells": [],
  "sessions": [],
  "gps_points": []
}
```

The count fields are informational. Import validates the actual arrays.

### visited_cells

Each item contains:

- `h3`: H3 cell address, currently resolution 13;
- `first_seen_at_ms`: Unix epoch milliseconds or `null` when the historical
  timestamp is unknown;
- `source`: provenance label.

### sessions

Each item contains:

- `session_id`: stable UUID;
- `started_at_ms`: Unix epoch milliseconds;
- `ended_at_ms`: Unix epoch milliseconds or `null`;
- `distance_m`: accumulated accepted-route distance;
- `accepted_points`: count of accepted GPS points;
- `new_cells`: cells first discovered by that session;
- `source`: provenance label.

Restored sessions are marked internally as imported so future competitive features
can distinguish portable personal history from live-verified activity.
An unknown end time remains null on restore and subsequent export. Only a local
session confirmed by the running tracking service is considered in progress.
Other open sessions have unknown duration; the known tracked-time total excludes
them rather than accumulating time or inventing an end. Restored open sessions
are not resumed for new GPS recording.

### gps_points

Each item contains:

- `point_id`: stable UUID;
- `session_id`: parent session UUID;
- `timestamp_ms`;
- `latitude`, `longitude`;
- `accuracy_m`;
- optional `speed_mps`, `altitude_m`, and `provider`;
- `accepted_for_exploration`;
- optional `h3` for accepted points;
- optional `rejection_reason`.

## Export consistency

All counts and pages are serialized in one Room transaction. The activity stages
the completed JSON in private cache storage and releases the database transaction
before copying to the chosen document provider. The displayed totals are from
that same snapshot. Export requires temporary local disk space and may briefly
delay concurrent database writes; the staging file is deleted on normal success
or failure. After abrupt process termination a private cache file may remain
until Android clears the cache. A provider-side write failure can leave an
incomplete destination; the app reports failure rather than a successful backup.

GPX export likewise reads accepted session points from one database snapshot,
with the existing timestamp cutoff, and stages the output before copying to the
document provider. GPX remains a route export, not a complete backup.

## Import safety

Before importing version 2 or 3, Roamglyph performs a complete validation pass:

- format/version/resolution are checked;
- required arrays must exist;
- H3 values are validated at resolution 13; accepted GPS point cells must match their coordinates;
- duplicate field names in the top-level object and individual records, and trailing data, are rejected;
- coordinates and basic numeric ranges are validated;
- duplicate session IDs are rejected;
- every GPS point must reference a session present in the backup;
- version-3 discovery coordinates, H3 IDs, and coordinate-to-H3 correspondence are
  validated before restore.

Only after validation does restore begin. All insert batches run in one Room
transaction; a write or import exception rolls back that import without removing
existing data. Inserts use stable primary keys and conflict-ignore semantics,
making repeated import idempotent. Existing rows win when keys overlap, including
when the incoming content differs. Import is not a session-statistics reconciliation:
restoring snapshots of the same session taken at different times can leave recorded
aggregates different from the merged point set. Keep original backups when merging
history. Large imports still require sufficient local storage and may hold the
database write transaction for a long time.

## Version 2 compatibility

Version 2 contains `visited_cells`, `sessions`, and `gps_points` but no
`discoveries`. It remains importable; discoveries can then be reconstructed from
available map POIs and the restored H3 exploration history.

## Legacy version 1

Roamglyph still accepts the previous cell-only format:

```json
{
  "format": "roamglyph-history",
  "version": 1,
  "h3_resolution": 13,
  "cells": ["..."]
}
```

Because version 1 did not store visit timestamps, imported legacy cells have an
unknown first-seen time.

## Compatibility policy

A future backup format must receive a new integer `version`. Existing documented
versions should remain importable whenever practical. Unknown versions are rejected
instead of being guessed.
