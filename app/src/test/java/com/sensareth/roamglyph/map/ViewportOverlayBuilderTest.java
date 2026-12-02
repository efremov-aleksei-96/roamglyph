package com.sensareth.roamglyph.map;

import org.junit.Test;
import com.uber.h3core.H3Core;
import com.uber.h3core.util.LatLng;
import java.util.Arrays;
import java.util.Collections;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ViewportOverlayBuilderTest {
    @Test
    public void zoomNeverChangesActualExploredCellResolution() {
        for (int zoom = 0; zoom <= 24; zoom++) {
            assertEquals(13, ViewportOverlayBuilder.resolutionForZoom(zoom));
        }
        assertEquals(13, ViewportOverlayBuilder.resolutionForZoom(-10));
        assertEquals(13, ViewportOverlayBuilder.resolutionForZoom(100));
    }

    @Test
    public void onlySourceResolutionIsExact() {
        assertTrue(ViewportOverlayBuilder.isExactCoverage(13));
        for (int resolution = 0; resolution < 13; resolution++) {
            assertFalse(ViewportOverlayBuilder.isExactCoverage(resolution));
        }
    }

    @Test
    public void denseUserHistoryRemainsWithinExactGeometryBudget() {
        assertTrue(ViewportOverlayBuilder.withinGeometryBudget(0));
        assertTrue(ViewportOverlayBuilder.withinGeometryBudget(20_000));
        assertTrue("29,831 explored cells must not disappear on city zoom",
                ViewportOverlayBuilder.withinGeometryBudget(29_831));
        assertTrue(ViewportOverlayBuilder.withinGeometryBudget(120_000));
        assertFalse(ViewportOverlayBuilder.withinGeometryBudget(120_001));
        assertFalse(ViewportOverlayBuilder.withinGeometryBudget(-1));
    }

    @Test
    public void denseOverviewBatchesHaveNoLostOrDuplicatedCells() {
        Set<String> exact = new HashSet<>();
        for (int i = 0; i < 29_831; i++) {
            exact.add(String.format("8b%013x", i));
        }
        List<Set<String>> batches = ViewportOverlayBuilder.spatialBatches(exact);
        assertTrue(batches.size() > 1);
        Set<String> seen = new HashSet<>();
        int count = 0;
        for (Set<String> batch : batches) {
            assertTrue(batch.size() > 0);
            assertTrue(batch.size() <= ViewportOverlayBuilder.MAX_MERGE_BATCH);
            for (String cell : batch) assertTrue("Duplicate H3 cell", seen.add(cell));
            count += batch.size();
        }
        assertEquals(exact.size(), count);
        assertEquals(exact, seen);
    }

    @Test
    public void wideZoomOverBudgetKeepsPreviouslyLoadedExactPaths() {
        ViewportOverlayBuilder.Result result = ViewportOverlayBuilder.Result.overBudget();
        assertTrue(result.preservePreviousGeometry);
        assertTrue(result.polygons.isEmpty());
        assertFalse(ViewportOverlayBuilder.Result.dark().preservePreviousGeometry);
    }

    @Test
    public void failDarkResultNeverContainsFakeVisitedPolygons() {
        assertEquals(0, ViewportOverlayBuilder.Result.dark().polygons.size());
        assertEquals(0, ViewportOverlayBuilder.Result.dark().exactCellCount);
    }

    @Test public void legacyCoarseCellsNeverBecomeExactGeometry() throws Exception {
        H3Core h3 = H3Core.newInstance();
        String exact = h3.latLngToCellAddress(0, 0, 13);
        String coarse = h3.latLngToCellAddress(0, 0, 12);
        String fine = h3.latLngToCellAddress(0, 0, 14);
        ExplorationCoverageIndex index = new ExplorationCoverageIndex();
        index.replaceAll(Arrays.asList(exact, coarse, fine, "invalid"));
        assertEquals(Collections.singleton(exact),
                index.cellsInBounds(h3, 13, 1, 1, -1, -1, 100));
        String second = h3.latLngToCellAddress(0.001, 0, 13);
        index.addAll(h3, Arrays.asList(second, h3.latLngToCellAddress(0.001, 0, 11)));
        assertEquals(new HashSet<>(Arrays.asList(exact, second)),
                index.cellsInBounds(h3, 13, 1, 1, -1, -1, 100));
    }

    @Test public void seamCrossingPolygonAndInvalidHoleFailDark() {
        List<LatLng> ordinary = Arrays.asList(new LatLng(0, 44),
                new LatLng(0.001, 44), new LatLng(0, 44.001));
        List<LatLng> seam = Arrays.asList(new LatLng(0, 179.9999),
                new LatLng(0.001, -179.9999), new LatLng(0, -179.9998));
        assertTrue(ViewportOverlayBuilder.canProjectPolygon(Collections.singletonList(ordinary)));
        assertFalse(ViewportOverlayBuilder.canProjectPolygon(Collections.singletonList(seam)));
        assertFalse(ViewportOverlayBuilder.canProjectPolygon(Arrays.asList(ordinary, seam)));
        assertFalse(ViewportOverlayBuilder.canProjectPolygon(Arrays.asList(ordinary,
                Collections.singletonList(new LatLng(0, 44)))));
    }


    @Test public void geographicQueryCoversProjectedRasterHaloAtHighLatitude() {
        int z = 17, halo = 350;
        FogWorldTileScheme.Key key = FogWorldTileScheme.projectionAnchor(80, 0, z);
        double[] bounds = ViewportOverlayBuilder.paddedBounds(
                FogWorldTileScheme.north(key), FogWorldTileScheme.east(key),
                FogWorldTileScheme.south(key), FogWorldTileScheme.west(key), z, halo);
        assertTrue(FogWorldTileScheme.localX(bounds[3], key) <= -halo + 0.01);
        assertTrue(FogWorldTileScheme.localX(bounds[1], key)
                >= FogWorldTileScheme.TILE_PX + halo - 0.01);
        assertTrue(FogWorldTileScheme.localY(bounds[0], key) <= -halo + 0.01);
        assertTrue(FogWorldTileScheme.localY(bounds[2], key)
                >= FogWorldTileScheme.TILE_PX + halo - 0.01);
    }

    @Test public void highLatitudeCellCenterMarginIncludesIntersectingCell() throws Exception {
        H3Core h3 = H3Core.newInstance();
        String cell = h3.latLngToCellAddress(84, 0, 13);
        LatLng center = h3.cellToLatLng(cell);
        double east = center.lng;
        for (LatLng vertex : h3.cellToBoundary(cell)) east = Math.max(east, vertex.lng);
        assertTrue("Negative control: angular cell width exceeds old margin",
                east - center.lng > 0.00013);
        double west = center.lng + (east - center.lng + 0.00013) / 2;
        ExplorationCoverageIndex index = new ExplorationCoverageIndex();
        index.replaceAll(Collections.singleton(cell));
        assertEquals(Collections.singleton(cell),
                index.cellsInBounds(h3, 13, center.lat + 0.001, east,
                        center.lat - 0.001, west, 100));
    }

}
