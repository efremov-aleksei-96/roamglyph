package com.sensareth.roamglyph.data;

import com.uber.h3core.H3Core;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertThrows;

public final class BackupCellValidationTest {
    private static H3Core h3;

    @BeforeClass public static void loadHostH3() throws IOException {
        h3 = H3Core.newInstance();
    }

    @Test public void acceptsValidResolution13Cell() throws IOException {
        BackupManager.validateCell(h3, h3.latLngToCellAddress(0, 0, 13));
    }

    @Test public void rejectsValidCellsAtOtherResolutions() {
        for (int resolution : new int[]{0, 12, 14, 15}) {
            String cell = h3.latLngToCellAddress(0, 0, resolution);
            assertThrows(IOException.class, () -> BackupManager.validateCell(h3, cell));
        }
    }

    @Test public void rejectsInvalidCellAddresses() {
        for (String cell : new String[]{null, "", "not-a-cell", "0"}) {
            assertThrows(IOException.class, () -> BackupManager.validateCell(h3, cell));
        }
    }

    @Test public void acceptedPointCellMustMatchCoordinates() throws IOException {
        String expected = h3.latLngToCellAddress(0, 0, 13);
        String wrong = h3.latLngToCellAddress(1, 1, 13);
        GpsPointEntity point = new GpsPointEntity("p", "s", 1000L,
                0, 0, 5f, null, null, "synthetic", true, expected, null);
        BackupManager.validateAcceptedPointCell(h3, point);
        point.h3 = wrong;
        assertThrows(IOException.class, () -> BackupManager.validateAcceptedPointCell(h3, point));
        point.h3 = null;
        assertThrows(IOException.class, () -> BackupManager.validateAcceptedPointCell(h3, point));
    }

}
