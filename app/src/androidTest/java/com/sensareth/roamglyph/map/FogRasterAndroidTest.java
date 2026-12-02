package com.sensareth.roamglyph.map;

import android.graphics.Bitmap;
import android.graphics.Path;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class FogRasterAndroidTest {
    @Test public void distanceFieldPyramidPreservesSourceBoundary() {
        Path exact = new Path();
        exact.addRect(16f, 16f, 48f, 48f, Path.Direction.CW);
        Bitmap[] levels = FogDistanceFieldRaster.createPyramid(
                exact, 64, 8f, 1f, () -> false);
        try {
            Bitmap base = levels[0];
            assertEquals(64, base.getWidth());
            assertEquals(64, base.getHeight());
            assertTrue((base.getPixel(32, 32) >>> 24) > 0);
            assertTrue((base.getPixel(16, 32) >>> 24) > 0);
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    if (x < 16 || x >= 48 || y < 16 || y >= 48) {
                        assertEquals("Unknown raster pixel " + x + "," + y,
                                0, base.getPixel(x, y) >>> 24);
                    }
                }
            }
            assertEquals(1, levels[levels.length - 1].getWidth());
            assertEquals(1, levels[levels.length - 1].getHeight());
        } finally {
            for (Bitmap bitmap : levels) bitmap.recycle();
        }
    }
}
