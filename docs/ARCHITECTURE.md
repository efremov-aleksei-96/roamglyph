# Roamglyph architecture

## Principle

User exploration data is independent from map presentation. A map provider can be
replaced without invalidating exploration history.

## Current data flow

```text
Android LocationManager
        |
        v
raw GPS point
        |
        +--> local Room gps_points
        |
accuracy + teleport filter
        |
        v
accepted point
        |
        +--> session distance / point statistics
        |
        v
H3 resolution 13
        |
current cell + gridDisk(1)
        |
        v
Room visited_cells
        |
        +--> adaptive H3 coverage index
        |        |
        |        +--> viewport fog cells
        |        +--> viewport explored cells
        |
        +--> MapLibre Fog of War overlay
        +--> discovery matching against active OpenMapTiles POIs
        +--> portable backup v3
```

The foreground service performs tracking while exploration is explicitly active.
Tracking runs own their queued fixes and session close operations on a shared
serial worker. Database/H3 work runs off the UI thread. The Activity renders map/UI state
and reloads the complete explored set only at lifecycle/restore boundaries. During
active tracking, newly inserted H3 IDs are broadcast incrementally to the visible
coverage index.

Discoveries use category-specific Android emoji above the fog overlay. POI
matching uses the active OpenMapTiles source; no extra POI service is required.
The installed version and bundled changelog are available without connectivity.

### World-tile Fog of War

The current overlay uses geographically anchored, cached raster tiles in a
hardware-layer Android View above MapLibre, not the earlier viewport-clipped
GeoJSON/RenderNode renderer. The opaque background covers missing tiles while
their exact geometry is built. The worker queries the spatial H3 index for
resolution-13 cells, merges their boundaries, and rasterizes the local geometry.
No parent-cell enlargement is used for authoritative coverage. Unsupported
longitude-seam geometry is skipped conservatively.

V1 uses an inward source-bounded silhouette, with a projected source halo
covering its full filtering radius. V2 uses a signed-distance field and
source-bounded smoothing. V3 additionally draws accepted GPS route ribbons.
V4 uses a separate organic shape filter with a nominal 2.5 m cosmetic
exterior allowance and GPS ribbons. These display experiments do not modify
stored cells or area statistics. Physical visual and GPU acceptance, including
subpixel sampling and the exterior allowance, is still required.

The tile cache and worker queue are bounded by the existing rendering policy.
Generation ownership prevents obsolete completions from replacing current
work. The spatial query also has a cell-count limit; exceeding it is not
evidence of complete rendering. See the release-candidate QA for dense-history
and seam checks. Window FrameMetrics and worker timings do not measure actual
MapLibre GPU presentation FPS.

Development builds identify their source SHA and versionCode. The GitHub CI
qualifies the exact candidate revision; publication is a separate guarded
operation. Historical renderer implementations and previous test versions
remain in Git history.

## Storage model

### `visited_cells`

- H3 cell ID (primary key)
- first-seen timestamp when known
- provenance/source

Legacy cells from versions before the Room migration are preserved with an unknown
first-seen timestamp because that information did not previously exist.

### `sessions`

- stable UUID
- start/end timestamps
- accumulated distance
- accepted-point count
- newly discovered cell count
- provenance/source

A local active session UUID is retained in lightweight app state for service
restart. Restored open sessions cannot resume; unknown end timestamps remain
unknown, and only a service-confirmed live local session contributes a growing
duration.

### `gps_points`

- stable UUID
- parent session UUID
- timestamp
- latitude/longitude
- accuracy
- optional speed/altitude/provider
- accepted/rejected state
- accepted H3 cell
- rejection reason

Raw points are kept locally so routes and statistics can be reconstructed without
depending on a server.

## Migration from the prototype

The old `visited_h3` SharedPreferences StringSet is treated as a one-time migration
source. Migration uses conflict-ignore inserts, so it is idempotent across crashes
or retries. The legacy set is removed only after the Room copy succeeds.

## Map stack

```text
                         +--> OpenFreeMap online style/tiles
OpenStreetMap data ------|
                         +--> local PMTiles v3 (OpenMapTiles schema)
                                      |
                                      v
                               MapLibre Native
                                      |
             +------------------------+----------------------+
             |                        |                      |
        Fog of War              explored cells        Discoveries
```

The map source is deliberately replaceable. User exploration data is never keyed to
a provider. The local PMTiles archive is copied into app-private storage and exposed
to MapLibre through `pmtiles://file://`.

The bundled offline style intentionally contains only geometry layers and therefore
needs no remote glyph or sprite requests. The source ID remains `openmaptiles`, so
the same discovery scanner can query the `poi` source layer online or offline.

## Backup model

Version 3 backups are streaming JSON and contain cells, sessions, GPS points, and
persistent discoveries. Import validates the complete file before restore and uses
one Room transaction with stable IDs and conflict-ignore inserts so repeated
restoration is idempotent. Existing rows win; this is not reconciliation of
conflicting session snapshots.

The PMTiles basemap itself is intentionally not included in a Roamglyph backup:
maps can be very large and are replaceable presentation data, while exploration
history is the portable user-owned data.

See `docs/BACKUP_FORMAT.md`.
