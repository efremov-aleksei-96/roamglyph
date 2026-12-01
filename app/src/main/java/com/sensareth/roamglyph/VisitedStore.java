package com.sensareth.roamglyph;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class VisitedStore {
    private static final String PREFS = "roamglyph";
    private static final String KEY_CELLS = "visited_h3";
    private static final String KEY_LEGACY_CELLS_MIGRATED = "legacy_cells_migrated_to_room";
    private static final String KEY_TRACKING_ACTIVE = "tracking_active";
    private static final String KEY_ACTIVE_SESSION_ID = "active_session_id";
    private static final String KEY_VISITED_COUNT_CACHE = "visited_count_cache";
    private static final String KEY_DISCOVERY_COUNT_CACHE = "discovery_count_cache";
    private static final String KEY_OFFLINE_MAP_ENABLED = "offline_map_enabled";
    private static final String KEY_FOG_ENABLED = "fog_enabled";
    private static final String KEY_RENDERER_V2 = "renderer_v2_test";
    private static final String KEY_RENDERER_V3 = "renderer_v3_test";
    private static final String KEY_RENDERER_V4 = "renderer_v4_organic_test";
    // Rendering pipeline A/B experiment. False preserves the faster SurfaceView.
    private static final String KEY_TEXTURE_MAP_TEST = "texture_map_composition_test";
    // Purely experimental visual frame-trigger preference. Default unchanged.
    private static final String KEY_FOG_MAP_FRAME_SYNC = "fog_map_frame_sync_test";
    private static final String KEY_QUICK_MAP_ACCESS_MODE = "quick_map_access_mode";
    private static final String KEY_DISCOVERIES_ENABLED = "discoveries_enabled";
    private static final String KEY_HAS_LOCATION = "has_location";
    private static final String KEY_LAT = "last_lat";
    private static final String KEY_LNG = "last_lng";
    private static final String KEY_ACCURACY = "last_accuracy";

    private final SharedPreferences prefs;

    public VisitedStore(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public Set<String> loadLegacyCells() {
        return new HashSet<>(prefs.getStringSet(KEY_CELLS, Collections.emptySet()));
    }

    public boolean isLegacyCellMigrationComplete() {
        return prefs.getBoolean(KEY_LEGACY_CELLS_MIGRATED, false);
    }

    public void markLegacyCellMigrationComplete() {
        prefs.edit()
                .putBoolean(KEY_LEGACY_CELLS_MIGRATED, true)
                .remove(KEY_CELLS)
                .apply();
    }

    public boolean isTrackingActive() {
        return prefs.getBoolean(KEY_TRACKING_ACTIVE, false);
    }

    // The service is the sole owner of the durable run state.
    public void setTrackingSession(boolean active, @Nullable String sessionId) {
        prefs.edit().putBoolean(KEY_TRACKING_ACTIVE, active)
                .putString(KEY_ACTIVE_SESSION_ID, sessionId).apply();
    }

    @Nullable
    public String getActiveSessionId() {
        String id = prefs.getString(KEY_ACTIVE_SESSION_ID, null);
        return id == null || id.isBlank() ? null : id;
    }

    public void setActiveSessionId(String sessionId) {
        prefs.edit().putString(KEY_ACTIVE_SESSION_ID, sessionId).apply();
    }

    public int getVisitedCountCache() {
        return prefs.getInt(KEY_VISITED_COUNT_CACHE, 0);
    }

    public void setVisitedCountCache(int count) {
        prefs.edit().putInt(KEY_VISITED_COUNT_CACHE, Math.max(0, count)).apply();
    }

    public int getDiscoveryCountCache() {
        return prefs.getInt(KEY_DISCOVERY_COUNT_CACHE, 0);
    }

    public void setDiscoveryCountCache(int count) {
        prefs.edit().putInt(KEY_DISCOVERY_COUNT_CACHE, Math.max(0, count)).apply();
    }

    public boolean isOfflineMapEnabled() {
        return prefs.getBoolean(KEY_OFFLINE_MAP_ENABLED, false);
    }

    public void setOfflineMapEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_OFFLINE_MAP_ENABLED, enabled).apply();
    }

    public boolean isFogEnabled() {
        return prefs.getBoolean(KEY_FOG_ENABLED, true);
    }

    public void setFogEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_FOG_ENABLED, enabled).apply();
    }

    /** Experimental visual preference, never mixed into exploration history. */
    public boolean isRendererV2Enabled() {
        return prefs.getBoolean(KEY_RENDERER_V2, false);
    }

    public void setRendererV2Enabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_RENDERER_V2, enabled).apply();
    }

    public boolean isRendererV3Enabled() {
        return prefs.getBoolean(KEY_RENDERER_V3, false);
    }

    public void setRendererV3Enabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_RENDERER_V3, enabled).apply();
    }

    public boolean isRendererV4Enabled() {
        return prefs.getBoolean(KEY_RENDERER_V4, false);
    }

    public void setRendererV4Enabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_RENDERER_V4, enabled).apply();
    }

    /** A/B test only. Never affects H3 cells, GPS routes or fog shape. */
    public boolean isTextureMapTestEnabled() {
        return prefs.getBoolean(KEY_TEXTURE_MAP_TEST, false);
    }

    public void setTextureMapTestEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_TEXTURE_MAP_TEST, enabled).apply();
    }

    /** A/B test only. Independent of GPS history and fog tile coverage. */
    public boolean isFogMapFrameSyncEnabled() {
        return prefs.getBoolean(KEY_FOG_MAP_FRAME_SYNC, false);
    }

    public void setFogMapFrameSyncEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_FOG_MAP_FRAME_SYNC, enabled).apply();
    }

    /** Full on dev builds by default; purely a UI shortcut preference. */
    public int getQuickMapAccessMode() {
        return com.sensareth.roamglyph.map.QuickMapAccessMode.normalize(
                prefs.getInt(KEY_QUICK_MAP_ACCESS_MODE,
                        com.sensareth.roamglyph.map.QuickMapAccessMode.FULL));
    }

    public void setQuickMapAccessMode(int mode) {
        prefs.edit().putInt(KEY_QUICK_MAP_ACCESS_MODE,
                com.sensareth.roamglyph.map.QuickMapAccessMode.normalize(mode)).apply();
    }

    public boolean isDiscoveriesEnabled() {
        return prefs.getBoolean(KEY_DISCOVERIES_ENABLED, true);
    }

    public void setDiscoveriesEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_DISCOVERIES_ENABLED, enabled).apply();
    }

    public void saveLastLocation(Location location) {
        prefs.edit()
                .putBoolean(KEY_HAS_LOCATION, true)
                .putLong(KEY_LAT, Double.doubleToRawLongBits(location.getLatitude()))
                .putLong(KEY_LNG, Double.doubleToRawLongBits(location.getLongitude()))
                .putFloat(KEY_ACCURACY, location.hasAccuracy() ? location.getAccuracy() : 0f)
                .apply();
    }

    public boolean hasLastLocation() {
        return prefs.getBoolean(KEY_HAS_LOCATION, false);
    }

    public double getLastLatitude() {
        return Double.longBitsToDouble(
                prefs.getLong(KEY_LAT, Double.doubleToRawLongBits(0.0))
        );
    }

    public double getLastLongitude() {
        return Double.longBitsToDouble(
                prefs.getLong(KEY_LNG, Double.doubleToRawLongBits(0.0))
        );
    }

    public float getLastAccuracy() {
        return prefs.getFloat(KEY_ACCURACY, 0f);
    }
}
