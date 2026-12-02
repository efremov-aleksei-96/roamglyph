package com.sensareth.roamglyph.map;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;

import static org.junit.Assert.assertThrows;

public class OfflineMapStoreTest {
    @Test
    public void acceptsBoundedPmtilesV3MvtSections() throws Exception {
        File file = writeHeader(3, 1, true);
        try {
            OfflineMapStore.validateVectorPmtiles(file);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Test
    public void rejectsWrongMagic() throws Exception {
        File file = writeHeader(3, 1, false);
        try {
            assertThrows(
                    IOException.class,
                    () -> OfflineMapStore.validateVectorPmtiles(file)
            );
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Test
    public void rejectsOldPmtilesVersion() throws Exception {
        File file = writeHeader(2, 1, true);
        try {
            assertThrows(
                    IOException.class,
                    () -> OfflineMapStore.validateVectorPmtiles(file)
            );
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Test
    public void rejectsRasterArchiveForOpenMapTilesStyle() throws Exception {
        File file = writeHeader(3, 2, true);
        try {
            assertThrows(
                    IOException.class,
                    () -> OfflineMapStore.validateVectorPmtiles(file)
            );
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Test
    public void rejectsHeaderOnlyArchive() throws Exception {
        File file = writeHeader(3, 1, true);
        try {
            try (java.io.RandomAccessFile out = new java.io.RandomAccessFile(file, "rw")) {
                out.setLength(127);
            }
            assertThrows(IOException.class, () -> OfflineMapStore.validateVectorPmtiles(file));
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    @Test
    public void rejectsInvalidSectionRanges() throws Exception {
        long[][] invalid = {
                {8, 0},                    // root overlaps header
                {16, 0},                   // missing root
                {32, 0},                   // missing metadata
                {64, 0},                   // missing tile data
                {64, Long.MAX_VALUE},      // overflow/truncated tile section
                {56, -1},                  // unsigned offset outside signed range
                {48, -1},                  // unsigned length outside signed range
                {24, 127},                 // overlapping root/metadata
                {56, 140},                 // tile offset outside file
                {16, 50},                  // root exceeds file
        };
        for (long[] change : invalid) {
            File file = writeHeader(3, 1, true);
            try {
                byte[] bytes = Files.readAllBytes(file.toPath());
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                        .putLong((int) change[0], change[1]);
                Files.write(file.toPath(), bytes);
                assertThrows(IOException.class, () -> OfflineMapStore.validateVectorPmtiles(file));
            } finally {
                Files.deleteIfExists(file.toPath());
            }
        }
    }

    @Test
    public void acceptsReorderedSectionsAndEmptyOptionalLeafDirectory() throws Exception {
        File file = writeHeader(3, 1, true);
        try {
            byte[] bytes = Files.readAllBytes(file.toPath());
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    .putLong(24, 133).putLong(56, 129);
            Files.write(file.toPath(), bytes);
            OfflineMapStore.validateVectorPmtiles(file);
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    @Test
    public void rejectsRootBeyondFirst16KiB() throws Exception {
        File file = writeHeader(3, 1, true);
        try {
            byte[] bytes = java.util.Arrays.copyOf(Files.readAllBytes(file.toPath()), 16_400);
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putLong(8, 16_383);
            Files.write(file.toPath(), bytes);
            assertThrows(IOException.class, () -> OfflineMapStore.validateVectorPmtiles(file));
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    private static File writeHeader(
            int version,
            int tileType,
            boolean validMagic
    ) throws Exception {
        // Synthetic range fixture, not a decodable vector archive.
        byte[] archive = new byte[137];
        byte[] magic = new byte[]{'P', 'M', 'T', 'i', 'l', 'e', 's'};
        System.arraycopy(magic, 0, archive, 0, magic.length);
        if (!validMagic) archive[0] = 'X';
        archive[7] = (byte) version;
        archive[99] = (byte) tileType;
        ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN)
                .putLong(8, 127).putLong(16, 2)
                .putLong(24, 129).putLong(32, 4)
                .putLong(40, 0).putLong(48, 0)
                .putLong(56, 133).putLong(64, 4);

        File file = File.createTempFile("roamglyph-pmtiles-", ".pmtiles");
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(archive);
        }
        return file;
    }

    @Test public void mapMutationAdmissionAndRevisionSurviveOverlappingRequests() {
        OfflineMapStore.MutationGate gate = new OfflineMapStore.MutationGate();
        org.junit.Assert.assertTrue(gate.tryBegin());
        org.junit.Assert.assertTrue(gate.isBusy());
        org.junit.Assert.assertFalse(gate.tryBegin());
        org.junit.Assert.assertEquals(0L, gate.revision());
        gate.finish(true);
        org.junit.Assert.assertFalse(gate.isBusy());
        org.junit.Assert.assertEquals(1L, gate.revision());

        org.junit.Assert.assertTrue(gate.tryBegin());
        gate.finish(false); // Invalid import leaves the previous map in place.
        org.junit.Assert.assertEquals(1L, gate.revision());
        org.junit.Assert.assertFalse(gate.isBusy());
        assertThrows(IllegalStateException.class, () -> gate.finish(true));
        org.junit.Assert.assertTrue(gate.tryBegin());
        gate.finish(true);
        org.junit.Assert.assertEquals(2L, gate.revision());
    }

}
