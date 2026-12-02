package com.sensareth.roamglyph;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Handler;
import android.util.Log;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import com.sensareth.roamglyph.data.ExplorationRepository;
import com.sensareth.roamglyph.data.GpsAcceptancePolicy;
import com.sensareth.roamglyph.data.TrackingResult;
import com.uber.h3core.H3Core;

import java.util.Locale;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class TrackingService extends Service {
    public static final String ACTION_START = "com.sensareth.roamglyph.action.START";
    public static final String ACTION_RESUME = "com.sensareth.roamglyph.action.RESUME";
    public static final String ACTION_STOP = "com.sensareth.roamglyph.action.STOP";
    public static final String ACTION_STATE_CHANGED =
            "com.sensareth.roamglyph.action.STATE_CHANGED";

    public static final String EXTRA_LAT = "lat";
    public static final String EXTRA_LNG = "lng";
    public static final String EXTRA_ACCURACY = "accuracy";
    public static final String EXTRA_ACCEPTED = "accepted";
    public static final String EXTRA_TRACKING = "tracking";
    public static final String EXTRA_LOCATION_ENABLED = "location_enabled";
    public static final String EXTRA_CELLS_CHANGED = "cells_changed";
    public static final String EXTRA_REJECTION_REASON = "rejection_reason";
    public static final String EXTRA_NEW_CELLS = "new_cells";

    private static final long UPDATE_INTERVAL_MS = 2_000L;
    private static final float MIN_DISTANCE_M = 4f;
    private static final int NOTIFICATION_ID = 1001;
    private static final String CHANNEL_ID = "exploration";

    private LocationManager locationManager;
    private VisitedStore state;
    private ExplorationRepository repository;
    // A replacement Service instance must queue behind any old in-flight writes.
    // No idle core thread remains after the queue drains.
    private static final ThreadPoolExecutor DATA_EXECUTOR = new ThreadPoolExecutor(
            0, 1, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private H3Core h3;
    private TrackingRun activeRun;
    private TrackingRun closingRun;
    private LocationListener activeListener;
    private int latestStartId;
    private boolean destroyed;
    // Process-local confirmation, never restored from a backup or preferences.
    private static volatile TrackingService historyOwner;
    @Nullable private volatile String historySessionId;

    @Nullable
    public static String activeHistorySessionId() {
        TrackingService owner = historyOwner;
        return owner != null && owner.state.isTrackingActive() ? owner.historySessionId : null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        locationManager = getSystemService(LocationManager.class);
        state = new VisitedStore(this);
        repository = new ExplorationRepository(this);

        try {
            h3 = H3Core.newSystemInstance();
        } catch (Throwable error) {
            h3 = null;
        }

        createNotificationChannel();
        historyOwner = this;
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        latestStartId = startId;
        String action = intent == null ? ACTION_START : intent.getAction();
        boolean resuming = intent == null || ACTION_RESUME.equals(action);
        if (ACTION_STOP.equals(action) || (resuming && !state.isTrackingActive())) {
            stopExploration(startId);
            return START_NOT_STICKY;
        }
        if (h3 == null || !hasLocationPermission()) {
            stopExploration(startId);
            return START_NOT_STICKY;
        }
        try {
            promoteToForeground(state.getVisitedCountCache());
        } catch (RuntimeException error) {
            Log.e("RoamGlyph", "Cannot start location foreground service", error);
            stopExploration(startId);
            return START_NOT_STICKY;
        }
        if (activeRun != null) {
            // Activity resume or a repeated Start is not a new tracking session.
            broadcastState(null, true, false, null);
            return START_STICKY;
        }

        String resumeId = state.isTrackingActive() ? state.getActiveSessionId() : null;
        long startedAtMs = System.currentTimeMillis();
        TrackingRun run = new TrackingRun(DATA_EXECUTOR);
        activeRun = run;
        if (!registerLocationUpdates(run)) {
            stopExploration(startId);
            return START_NOT_STICKY;
        }
        state.setTrackingSession(true, resumeId);
        run.start(() -> {
            try {
                repository.migrateLegacyCellsIfNeeded(state);
                return repository.ensureSession(resumeId, startedAtMs);
            } catch (RuntimeException error) {
                Log.e("RoamGlyph", "Cannot initialize tracking session", error);
                return null;
            }
        }, sessionId -> {
            int count = -1;
            if (sessionId != null) {
                try {
                    count = repository.countVisitedCells();
                } catch (RuntimeException error) {
                    Log.e("RoamGlyph", "Cannot refresh tracking count", error);
                }
            }
            final int total = count;
            mainHandler.post(() -> {
                if (!isCurrent(run)) return;
                if (sessionId == null) {
                    stopExploration(latestStartId);
                    return;
                }
                state.setActiveSessionId(sessionId);
                historySessionId = sessionId;
                if (total >= 0) {
                    state.setVisitedCountCache(total);
                    updateNotification(total);
                    broadcastState(null, true, true, null);
                }
            });
        });
        broadcastState(null, true, false, null);
        return START_STICKY;
    }

    private boolean isCurrent(TrackingRun run) {
        return !destroyed && activeRun == run && historyOwner == this;
    }

    private void promoteToForeground(int visitedCount) {
        Notification notification = buildNotification(visitedCount);
        ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        );
    }

    private boolean registerLocationUpdates(TrackingRun run) {
        if (locationManager == null || !hasLocationPermission()) return false;
        LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(@NonNull Location location) {
                if (isCurrent(run) && isLocationEnabled()) receiveLocation(run, location);
            }

            @Override public void onProviderEnabled(@NonNull String provider) {
                if (isCurrent(run)) broadcastState(null, true, false, null);
            }

            @Override public void onProviderDisabled(@NonNull String provider) {
                if (isCurrent(run)) broadcastState(null, false, false, null);
            }

            @Override @SuppressWarnings("deprecation")
            public void onStatusChanged(String provider, int status, Bundle extras) {
                // Legacy callback required on Android 10.
            }
        };
        activeListener = listener;
        boolean registered = false;
        try {
            // Keep subscriptions even while providers are disabled. Android
            // delivers availability changes and resumes fixes when enabled.
            List<String> providers = locationManager.getAllProviders();
            if (hasFineLocationPermission() && providers.contains(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                        UPDATE_INTERVAL_MS, MIN_DISTANCE_M, listener, Looper.getMainLooper());
                registered = true;
            }
            if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,
                        UPDATE_INTERVAL_MS, MIN_DISTANCE_M, listener, Looper.getMainLooper());
                registered = true;
            }
        } catch (SecurityException error) {
            // Permission can be revoked between the check and either request.
            Log.e("RoamGlyph", "Location permission revoked during registration", error);
            removeLocationUpdates();
            return false;
        } catch (RuntimeException error) {
            Log.e("RoamGlyph", "Cannot register location provider", error);
            removeLocationUpdates();
            return false;
        }
        if (!registered) removeLocationUpdates();
        return registered;
    }

    private void removeLocationUpdates() {
        LocationListener listener = activeListener;
        activeListener = null;
        if (listener == null || locationManager == null) return;
        try {
            locationManager.removeUpdates(listener);
        } catch (RuntimeException ignored) {
            // Late callbacks are guarded by their run identity.
        }
    }

    private void receiveLocation(TrackingRun run, @NonNull Location location) {
        if (!GpsAcceptancePolicy.hasValidCoordinates(
                location.getLatitude(), location.getLongitude())) {
            broadcastState(null, false, false, "invalid_coordinate");
            return;
        }
        state.saveLastLocation(location);
        Location snapshot = new Location(location);
        run.submit(sessionId -> processLocation(run, sessionId, snapshot));
    }

    private void processLocation(TrackingRun run, String sessionId, @NonNull Location location) {
        try {
            TrackingResult result = repository.recordLocation(sessionId, location, h3);
            mainHandler.post(() -> {
                if (destroyed) return;
                if (!isCurrent(run)) {
                    // A fix received before Stop may finish after the command.
                    // Refresh coverage without publishing an old GPS position or
                    // modifying the new run's active identity/notification.
                    if (result.newCells > 0) broadcastState(null, true, true, null);
                    return;
                }
                state.setVisitedCountCache(result.totalVisitedCells);
                if (result.newCells > 0) updateNotification(result.totalVisitedCells);
                broadcastState(location, result.accepted, result.newCells > 0,
                        result.rejectionReason, result.newCellIds);
            });
        } catch (RuntimeException error) {
            Log.e("RoamGlyph", "Cannot persist GPS fix", error);
            mainHandler.post(() -> {
                if (isCurrent(run)) stopExploration(latestStartId);
            });
        }
    }

    private void broadcastState(
            @Nullable Location location,
            boolean accepted,
            boolean cellsChanged,
            @Nullable String rejectionReason
    ) {
        broadcastState(
                location,
                accepted,
                cellsChanged,
                rejectionReason,
                java.util.Collections.emptyList()
        );
    }

    private void broadcastState(
            @Nullable Location location,
            boolean accepted,
            boolean cellsChanged,
            @Nullable String rejectionReason,
            @NonNull java.util.List<String> newCellIds
    ) {
        Intent update = new Intent(ACTION_STATE_CHANGED);
        update.setPackage(getPackageName());
        update.putExtra(EXTRA_TRACKING, state.isTrackingActive());
        update.putExtra(EXTRA_ACCEPTED, accepted);
        update.putExtra(EXTRA_LOCATION_ENABLED, isLocationEnabled());
        update.putExtra(EXTRA_CELLS_CHANGED, cellsChanged);

        if (!newCellIds.isEmpty()) {
            update.putStringArrayListExtra(
                    EXTRA_NEW_CELLS,
                    new java.util.ArrayList<>(newCellIds)
            );
        }

        if (rejectionReason != null) {
            update.putExtra(EXTRA_REJECTION_REASON, rejectionReason);
        }

        if (location != null) {
            update.putExtra(EXTRA_LAT, location.getLatitude());
            update.putExtra(EXTRA_LNG, location.getLongitude());
            update.putExtra(
                    EXTRA_ACCURACY,
                    location.hasAccuracy() ? location.getAccuracy() : 0f
            );
        }

        sendBroadcast(update);
    }

    private void stopExploration(int startId) {
        long stoppedAtMs = System.currentTimeMillis();
        TrackingRun run = activeRun;
        activeRun = null;
        removeLocationUpdates();
        state.setTrackingSession(false, null);
        historySessionId = null;
        broadcastState(null, true, false, null);

        if (run == null) {
            // A repeated Stop or obsolete Resume must not remove foreground
            // protection while the most recent real run is still draining.
            if (closingRun != null) return;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelfResult(startId);
            return;
        }
        closingRun = run;
        Runnable complete = () -> mainHandler.post(() -> {
            if (destroyed || closingRun != run) return;
            closingRun = null;
            if (activeRun != null) return;
            // All accepted pre-stop work and the corresponding session close
            // have drained. A newer Start must not be stopped by this callback.
            broadcastState(null, true, true, null);
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelfResult(latestStartId);
        });
        run.stop(sessionId -> {
            try {
                repository.endSession(sessionId, stoppedAtMs);
            } catch (RuntimeException error) {
                // Preserve unknown end rather than inventing a successful close.
                Log.e("RoamGlyph", "Cannot close tracking session", error);
            }
        }, complete);
    }

    private boolean hasLocationPermission() {
        return hasFineLocationPermission()
                || ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasFineLocationPermission() {
        return ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isLocationEnabled() {
        return locationManager != null && locationManager.isLocationEnabled();
    }

    private void createNotificationChannel() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription(getString(R.string.notification_channel_description));
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification(int visitedCount) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent stopIntent = new Intent(this, TrackingService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this,
                1,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_roamglyph)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(notificationText(visitedCount))
                .setContentIntent(openPending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .addAction(0, getString(R.string.notification_stop), stopPending)
                .build();
    }

    private void updateNotification(int visitedCount) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        try {
            manager.notify(NOTIFICATION_ID, buildNotification(visitedCount));
        } catch (SecurityException ignored) {
            // Android 13+ can hide the notification drawer entry when denied.
            // Android still exposes the foreground service in system UI.
        }
    }

    private String notificationText(int visitedCount) {
        double areaM2 = visitedCount * 43.87;

        if (areaM2 >= 1_000_000) {
            return String.format(
                    Locale.getDefault(),
                    "%d cells · ≈%.2f km²",
                    visitedCount,
                    areaM2 / 1_000_000.0
            );
        }

        return String.format(
                Locale.getDefault(),
                "%d cells · ≈%.0f m²",
                visitedCount,
                areaM2
        );
    }

    @Override
    public void onDestroy() {
        if (historyOwner == this) historyOwner = null;
        historySessionId = null;
        destroyed = true;
        if (activeRun != null) activeRun.abandon();
        activeRun = null;
        closingRun = null;
        removeLocationUpdates();

        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
