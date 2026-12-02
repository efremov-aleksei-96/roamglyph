package com.sensareth.roamglyph.data;

import android.content.Context;
import android.location.Location;
import android.os.SystemClock;

import com.sensareth.roamglyph.VisitedStore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.uber.h3core.H3Core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class ExplorationRepository {
    private static final int H3_RESOLUTION = 13;

    private final RoamglyphDatabase database;
    private final ExplorationDao dao;
    private long lastAcceptedElapsedNanos;
    @Nullable private GpsPointEntity lastAcceptedPoint;

    public ExplorationRepository(Context context) {
        this(RoamglyphDatabase.get(context));
    }

    // Package-private injection for isolated Room regression tests.
    ExplorationRepository(RoamglyphDatabase database) {
        this.database = database;
        dao = database.explorationDao();
    }

    @FunctionalInterface
    public interface BackupOperation<T> {
        T run() throws IOException;
    }

    // One consistent database snapshot or atomic restore across all batches.
    public <T> T runBackupTransaction(BackupOperation<T> operation) throws IOException {
        try {
            return database.runInTransaction(() -> {
                try {
                    return operation.run();
                } catch (IOException error) {
                    // Unchecked exception must escape Room to end/roll back the transaction.
                    throw new UncheckedIOException(error);
                }
            });
        } catch (UncheckedIOException error) {
            throw error.getCause();
        }
    }

    public Set<String> loadVisitedCellIds() {
        return new HashSet<>(dao.loadVisitedCellIds());
    }

    public List<VisitedCellEntity> loadVisitedCells() {
        return dao.loadVisitedCells();
    }

    public List<SessionEntity> loadSessions() {
        return dao.loadSessions();
    }

    public List<GpsPointEntity> loadGpsPoints() {
        return dao.loadGpsPoints();
    }

    public int countVisitedCells() {
        return dao.countVisitedCells();
    }

    public long countGpsPoints() {
        return dao.countGpsPoints();
    }

    public int countDiscoveries() {
        return dao.countDiscoveries();
    }

    public List<DiscoveryEntity> loadDiscoveries() {
        return dao.loadDiscoveries();
    }

    public Set<String> loadDiscoveryIds() {
        return new HashSet<>(dao.loadDiscoveryIds());
    }

    public List<DiscoveryEntity> loadDiscoveriesPage(int limit, int offset) {
        return dao.loadDiscoveriesPage(limit, offset);
    }

    public boolean insertDiscovery(@NonNull DiscoveryEntity discovery) {
        return dao.insertDiscovery(discovery) != -1L;
    }

    public int importDiscoveries(List<DiscoveryEntity> discoveries) {
        if (discoveries.isEmpty()) return 0;
        return countInserted(dao.insertDiscoveries(discoveries));
    }

    public List<VisitedCellEntity> findVisitedCells(List<String> cellIds) {
        if (cellIds.isEmpty()) return java.util.Collections.emptyList();
        return dao.findVisitedCells(cellIds);
    }

    public Set<String> findDiscoveryIds(List<String> discoveryIds) {
        if (discoveryIds.isEmpty()) return java.util.Collections.emptySet();
        return new HashSet<>(dao.findDiscoveryIds(discoveryIds));
    }

    public List<DiscoveryEntity> loadDiscoveriesInBounds(
            double south,
            double north,
            double west,
            double east,
            int limit
    ) {
        return dao.loadDiscoveriesInBounds(south, north, west, east, limit);
    }

    public int countSessions() {
        return dao.countSessions();
    }

    public HistoryStatsSnapshot loadHistoryStats(int recentSessionLimit, long nowMs,
                                                 @Nullable String activeSessionId) {
        return database.runInTransaction(() -> new HistoryStatsSnapshot(
                dao.countVisitedCells(),
                dao.countDiscoveries(),
                dao.countSessions(),
                dao.countGpsPoints(),
                dao.sumSessionDistanceMeters(),
                dao.sumAcceptedPoints(),
                dao.sumTrackedDurationMs(nowMs, activeSessionId),
                dao.loadRecentSessions(recentSessionLimit)
        ));
    }

    public List<VisitedCellEntity> loadVisitedCellsPage(int limit, int offset) {
        return dao.loadVisitedCellsPage(limit, offset);
    }

    public List<SessionEntity> loadSessionsPage(int limit, int offset) {
        return dao.loadSessionsPage(limit, offset);
    }

    public List<GpsPointEntity> loadGpsPointsPage(int limit, int offset) {
        return dao.loadGpsPointsPage(limit, offset);
    }

    public long countAcceptedGpsPointsForSession(
            @NonNull String sessionId,
            long throughTimestampMs
    ) {
        return dao.countAcceptedGpsPointsForSession(sessionId, throughTimestampMs);
    }

    public List<GpsPointEntity> loadAcceptedGpsPointsForSessionPage(
            @NonNull String sessionId,
            long throughTimestampMs,
            int limit,
            int offset
    ) {
        return dao.loadAcceptedGpsPointsForSessionPage(
                sessionId,
                throughTimestampMs,
                limit,
                offset
        );
    }

    public int importVisitedCells(List<VisitedCellEntity> cells) {
        if (cells.isEmpty()) return 0;
        long[] rows = dao.insertVisitedCells(cells);
        return countInserted(rows);
    }

    public int importSessions(List<SessionEntity> sessions) {
        if (sessions.isEmpty()) return 0;
        long[] rows = dao.insertSessions(sessions);
        return countInserted(rows);
    }

    public long importGpsPoints(List<GpsPointEntity> points) {
        if (points.isEmpty()) return 0L;
        long[] rows = dao.insertGpsPoints(points);
        return countInserted(rows);
    }

    private static int countInserted(long[] rows) {
        int inserted = 0;
        for (long row : rows) {
            if (row != -1L) inserted++;
        }
        return inserted;
    }

    public int importLegacyCells(Set<String> cells) {
        return importCells(cells, null, "legacy-v1");
    }

    public int importCells(
            Set<String> cells,
            @Nullable Long firstSeenAtMs,
            @NonNull String source
    ) {
        if (cells.isEmpty()) return 0;

        List<VisitedCellEntity> entities = new ArrayList<>(cells.size());
        for (String cell : cells) {
            entities.add(new VisitedCellEntity(cell, firstSeenAtMs, source));
        }

        return countInserted(dao.insertVisitedCells(entities));
    }

    public int migrateLegacyCellsIfNeeded(@NonNull VisitedStore state) {
        synchronized (ExplorationRepository.class) {
            if (state.isLegacyCellMigrationComplete()) {
                int count = dao.countVisitedCells();
                state.setVisitedCountCache(count);
                return 0;
            }

            Set<String> legacy = state.loadLegacyCells();
            int inserted = importLegacyCells(legacy);
            int count = dao.countVisitedCells();

            state.setVisitedCountCache(count);
            state.markLegacyCellMigrationComplete();
            return inserted;
        }
    }

    @NonNull
    public String ensureSession(@Nullable String requestedSessionId, long nowMs) {
        if (requestedSessionId != null && !requestedSessionId.isBlank()) {
            SessionEntity existing = dao.getSession(requestedSessionId);
            if (existing != null && existing.isActive(requestedSessionId)) {
                return requestedSessionId;
            }
        }

        String id = UUID.randomUUID().toString();
        SessionEntity session = new SessionEntity(
                id,
                nowMs,
                null,
                0.0,
                0L,
                0L,
                "local"
        );
        dao.insertSession(session);
        return id;
    }

    public void endSession(@Nullable String sessionId, long endedAtMs) {
        if (sessionId == null || sessionId.isBlank()) return;
        dao.endSession(sessionId, endedAtMs);
    }

    public TrackingResult recordLocation(
            @NonNull String sessionId,
            @NonNull Location location,
            @NonNull H3Core h3
    ) {
        // Invalid coordinates cannot be represented by the portable backup.
        // Do not persist fabricated coordinates or reveal any cells for them.
        if (!GpsAcceptancePolicy.hasValidCoordinates(
                location.getLatitude(), location.getLongitude())) {
            return new TrackingResult(false, "invalid_coordinate",
                    dao.countVisitedCells(), 0, 0.0,
                    java.util.Collections.emptyList());
        }
        long timestampMs = location.getTime() > 0L
                ? location.getTime()
                : System.currentTimeMillis();
        float accuracyM = location.hasAccuracy() ? location.getAccuracy() : 0f;
        // Keep rejected fixes JSON-backup-safe even if a provider reports NaN
        // or a negative accuracy value. Zero means accuracy unavailable.
        if (!Float.isFinite(accuracyM) || accuracyM < 0f) {
            accuracyM = 0f;
        }

        boolean sameLiveSession = lastAcceptedPoint != null
                && sessionId.equals(lastAcceptedPoint.sessionId);
        GpsPointEntity previous = sameLiveSession
                ? lastAcceptedPoint : dao.getLatestAcceptedPoint(sessionId);
        long fixElapsedNanos = location.getElapsedRealtimeNanos();
        long previousElapsedNanos = sameLiveSession ? lastAcceptedElapsedNanos : 0L;
        String rejectionReason = GpsAcceptancePolicy.isStaleFix(
                fixElapsedNanos,
                SystemClock.elapsedRealtimeNanos(),
                previousElapsedNanos
        ) ? "stale" : GpsAcceptancePolicy.rejectionReason(
                timestampMs,
                location.getLatitude(),
                location.getLongitude(),
                accuracyM,
                previous,
                fixElapsedNanos,
                previousElapsedNanos
        );

        boolean accepted = rejectionReason == null;
        String centerCell = accepted
                ? h3.latLngToCellAddress(
                        location.getLatitude(),
                        location.getLongitude(),
                        H3_RESOLUTION
                )
                : null;

        GpsPointEntity point = new GpsPointEntity(
                UUID.randomUUID().toString(),
                sessionId,
                timestampMs,
                location.getLatitude(),
                location.getLongitude(),
                accuracyM,
                location.hasSpeed()
                        ? GpsAcceptancePolicy.finiteSpeedOrNull(location.getSpeed()) : null,
                location.hasAltitude()
                        ? GpsAcceptancePolicy.finiteAltitudeOrNull(location.getAltitude()) : null,
                location.getProvider(),
                accepted,
                centerCell,
                rejectionReason
        );

        if (!accepted) {
            dao.insertGpsPoint(point);
            return new TrackingResult(
                    false,
                    rejectionReason,
                    dao.countVisitedCells(),
                    0,
                    0.0,
                    java.util.Collections.emptyList()
            );
        }

        Set<String> revealed = new HashSet<>(h3.gridDisk(centerCell, 1));
        revealed.add(centerCell);

        List<VisitedCellEntity> cellEntities = new ArrayList<>(revealed.size());
        for (String cell : revealed) {
            cellEntities.add(new VisitedCellEntity(cell, timestampMs, "gps"));
        }

        double distanceDeltaM = 0.0;
        // Use the same predecessor as the jump check. Without a live monotonic
        // predecessor, a wall-clock rollback must not inflate persisted distance.
        if (previous != null && (previousElapsedNanos > 0L
                || timestampMs > previous.timestampMs)) {
            distanceDeltaM = GpsAcceptancePolicy.distanceMeters(
                    previous.latitude,
                    previous.longitude,
                    location.getLatitude(),
                    location.getLongitude()
            );
        }

        final int[] newCellsHolder = new int[]{0};
        final List<String> newCellIds = new ArrayList<>();
        final double finalDistanceDeltaM = distanceDeltaM;

        database.runInTransaction(() -> {
            dao.insertGpsPoint(point);
            long[] rows = dao.insertVisitedCells(cellEntities);
            int inserted = 0;
            for (int i = 0; i < rows.length; i++) {
                if (rows[i] != -1L) {
                    inserted++;
                    newCellIds.add(cellEntities.get(i).h3);
                }
            }
            newCellsHolder[0] = inserted;
            dao.incrementSessionStats(
                    sessionId,
                    finalDistanceDeltaM,
                    1L,
                    inserted
            );
        });

        lastAcceptedPoint = point;
        lastAcceptedElapsedNanos = fixElapsedNanos;

        return new TrackingResult(
                true,
                null,
                dao.countVisitedCells(),
                newCellsHolder[0],
                distanceDeltaM,
                newCellIds
        );
    }
}
