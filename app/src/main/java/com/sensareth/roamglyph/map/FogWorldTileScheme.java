package com.sensareth.roamglyph.map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Stable geographic raster grid. Tile identities and pixel coordinates
 * never depend on the transient Android screen viewport.
 */
public final class FogWorldTileScheme {
    public static final int TILE_PX = 384;

    /**
     * Two simultaneous visible zoom generations must fit a 64MiB cache.
     * Reserve 35% of the budget for one full visible set, leaving a
     * 30% allowance for halo tiles, intermediates and LRU hysteresis.
     */
    /**
     * A completed low-resolution mask should be sharpened when a newer
     * viewport allows substantially more raster detail. The threshold also
     * avoids redundant retries for identical or marginally different jobs.
     */
    public static boolean needsSharperRaster(float availableScale, float demandScale) {
        return Float.isFinite(availableScale) && availableScale > 0f
                && Float.isFinite(demandScale) && demandScale > 0f
                && availableScale < demandScale * 0.78f;
    }

    public static float rasterScaleForVisibleTiles(int count) {
        int tiles = Math.max(1, count);
        double approximateBaseBytes = (double) TILE_PX * TILE_PX * 4.0 * 1.34;
        double maxGenerationBytes = 64.0 * 1024 * 1024 * 0.35;
        double scale = Math.sqrt(maxGenerationBytes /
                (tiles * approximateBaseBytes));
        return (float) Math.max(0.20, Math.min(1.0, scale));
    }

    private static final double MAX_LAT = 85.05112878;

    private FogWorldTileScheme() {}

    public static final class Key {
        public final int z;
        public final int x;
        public final int y;

        public Key(int z, int x, int y) {
            this.z = z;
            this.x = x;
            this.y = y;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key value = (Key) other;
            return z == value.z && x == value.x && y == value.y;
        }

        @Override public int hashCode() { return Objects.hash(z, x, y); }

        @Override public String toString() { return z + "/" + x + "/" + y; }
    }

    /**
     * Do not accept more simultaneous visible tiles than the byte-bounded
     * two-generation cache can retain. On an unusually large / tilted map
     * viewport, use larger geographic tiles (a lower tile zoom), never
     * omit on-screen geographic keys. This changes raster sampling only,
     * NOT persisted H3 coverage or the exact vector clipping geometry.
     */
    public static int budgetedZoom(double north, double east,
                                   double south, double west,
                                   int preferredZoom, int maxVisible) {
        int zoom = Math.max(0, Math.min(20, preferredZoom));
        int limit = Math.max(1, maxVisible);
        while (zoom > 0) {
            if (visibleTileCount(north, east, south, west, zoom) <= limit) break;
            zoom--;
        }
        return zoom;
    }

    // Count the full rectangle, not covering()'s deliberately cropped sample.
    static long visibleTileCount(double north, double east,
                                 double south, double west, int zoom) {
        if (!Double.isFinite(north) || !Double.isFinite(east)
                || !Double.isFinite(south) || !Double.isFinite(west)
                || north <= south || east <= west || east - west > 180.0) return 0L;
        int last = (1 << zoom) - 1;
        int left = Math.max(0, (int) Math.floor(longitudeX(west, zoom) / TILE_PX));
        int right = Math.min(last, (int) Math.floor(longitudeX(east, zoom) / TILE_PX));
        int top = Math.max(0, (int) Math.floor(latitudeY(north, zoom) / TILE_PX));
        int bottom = Math.min(last, (int) Math.floor(latitudeY(south, zoom) / TILE_PX));
        if (right < left || bottom < top) return 0L;
        return ((long) right - left + 1L) * ((long) bottom - top + 1L);
    }

    public static int zoomLevel(double zoom) {
        if (!Double.isFinite(zoom)) return 0;
        return Math.max(0, Math.min(20, (int) Math.round(zoom)));
    }

    /**
     * Camera-centred, well-conditioned Mercator origin for a shared screen
     * projection. Stay within legal tile bounds on both sides of the anchor;
     * avoid projecting across the +/-180 longitude wrap.
     */
    public static Key projectionAnchor(double lat, double lon, int zoom) {
        if (zoom < 1 || zoom > 20 || !Double.isFinite(lat)
                || !Double.isFinite(lon) || Math.abs(lat) > MAX_LAT
                || lon < -180.0 || lon > 180.0) return null;
        int lastAnchor = (1 << zoom) - 2;
        int x = Math.max(0, Math.min(lastAnchor,
                (int) Math.floor(longitudeX(lon, zoom) / TILE_PX)));
        int y = Math.max(0, Math.min(lastAnchor,
                (int) Math.floor(latitudeY(lat, zoom) / TILE_PX)));
        return new Key(zoom, x, y);
    }

    public static double longitudeX(double longitude, int zoom) {
        return (longitude + 180.0) / 360.0 * TILE_PX * (1 << zoom);
    }

    public static double latitudeY(double latitude, int zoom) {
        double lat = Math.max(-MAX_LAT, Math.min(MAX_LAT, latitude));
        double sin = Math.sin(Math.toRadians(lat));
        return (0.5 - Math.log((1 + sin) / (1 - sin)) / (4 * Math.PI))
                * TILE_PX * (1 << zoom);
    }

    public static double longitudeForX(double x, int zoom) {
        return x / (TILE_PX * (double) (1 << zoom)) * 360.0 - 180.0;
    }

    public static double latitudeForY(double y, int zoom) {
        double mercator = Math.PI *
                (1 - 2 * y / (TILE_PX * (double) (1 << zoom)));
        return Math.toDegrees(Math.atan(Math.sinh(mercator)));
    }

    public static double west(Key key) {
        return longitudeForX((double) key.x * TILE_PX, key.z);
    }

    public static double east(Key key) {
        return longitudeForX(((double) key.x + 1) * TILE_PX, key.z);
    }

    public static double north(Key key) {
        return latitudeForY((double) key.y * TILE_PX, key.z);
    }

    public static double south(Key key) {
        return latitudeForY(((double) key.y + 1) * TILE_PX, key.z);
    }

    /** The planar raster cannot draw a short edge across the longitude seam. */
    static boolean isLocalLongitudeEdge(double from, double to) {
        return Double.isFinite(from) && Double.isFinite(to)
                && Math.abs(from) <= 180.0 && Math.abs(to) <= 180.0
                && Math.abs(from - to) <= 180.0;
    }

    public static float localX(double lng, Key key) {
        return (float) (longitudeX(lng, key.z) - (double) key.x * TILE_PX);
    }

    public static float localY(double lat, Key key) {
        return (float) (latitudeY(lat, key.z) - (double) key.y * TILE_PX);
    }

    /**
     * Test only existing, already-cached tiles against the current viewport.
     * Unlike covering(), this has NO output limit or center cropping: an old
     * zoom tile at the viewport edge must remain drawable during a handoff.
     */
    public static boolean intersectsBounds(Key key, double north, double east,
                                           double south, double west) {
        if (!Double.isFinite(north) || !Double.isFinite(east)
                || !Double.isFinite(south) || !Double.isFinite(west)
                || north <= south || east <= west || east - west > 180) {
            return false;
        }
        int left = (int) Math.floor(longitudeX(west, key.z) / TILE_PX);
        int right = (int) Math.floor(longitudeX(east, key.z) / TILE_PX);
        int top = (int) Math.floor(latitudeY(north, key.z) / TILE_PX);
        int bottom = (int) Math.floor(latitudeY(south, key.z) / TILE_PX);
        return key.x >= left && key.x <= right
                && key.y >= top && key.y <= bottom;
    }

    /**
     * Return nearest tiles first: visible tiles, then one-tile prefetch halo.
     * Reject the longitude seam rather than mapping the wrong hemisphere.
     */
    public static List<Key> covering(double north, double east,
                                     double south, double west, int zoom,
                                     int halo, int maxTiles) {
        List<Key> result = new ArrayList<>();
        if (!Double.isFinite(north) || !Double.isFinite(east)
                || !Double.isFinite(south) || !Double.isFinite(west)
                || north <= south || east <= west || east - west > 180
                || maxTiles <= 0) return result;
        int z = Math.max(0, Math.min(20, zoom));
        int last = (1 << z) - 1;
        int left = Math.max(0, (int) Math.floor(longitudeX(west, z) / TILE_PX) - halo);
        int right = Math.min(last, (int) Math.floor(longitudeX(east, z) / TILE_PX) + halo);
        int top = Math.max(0, (int) Math.floor(latitudeY(north, z) / TILE_PX) - halo);
        int bottom = Math.min(last, (int) Math.floor(latitudeY(south, z) / TILE_PX) + halo);
        if (right < left || bottom < top) return result;
        double cx = (left + right) * 0.5;
        double cy = (top + bottom) * 0.5;
        // Limit generation before sorting so pathological zoom requests
        // cannot allocate millions of candidate tile keys.
        if ((long) (right - left + 1) * (bottom - top + 1) > 600) {
            left = Math.max(left, (int) Math.floor(cx - 12));
            right = Math.min(right, (int) Math.ceil(cx + 12));
            top = Math.max(top, (int) Math.floor(cy - 12));
            bottom = Math.min(bottom, (int) Math.ceil(cy + 12));
        }
        for (int y = top; y <= bottom; y++) {
            for (int x = left; x <= right; x++) result.add(new Key(z, x, y));
        }
        result.sort(Comparator.comparingDouble(
                k -> Math.pow(k.x - cx, 2) + Math.pow(k.y - cy, 2)));
        if (result.size() > maxTiles) {
            return new ArrayList<>(result.subList(0, maxTiles));
        }
        return result;
    }
}
