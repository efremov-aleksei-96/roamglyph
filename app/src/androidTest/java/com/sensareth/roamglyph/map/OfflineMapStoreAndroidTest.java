package com.sensareth.roamglyph.map;

import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class OfflineMapStoreAndroidTest {
    @Test public void invalidReplacementPreservesMapAndLocalDeletionNeedsNoNetwork() throws Exception {
        Context base = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root = Files.createTempDirectory(base.getCacheDir().toPath(),
                "pmtiles-lifecycle-").toFile();
        Context isolated = new ContextWrapper(base) {
            @Override public File getFilesDir() { return root; }
        };
        File first = new File(root, "first.pmtiles");
        File invalid = new File(root, "invalid.pmtiles");
        File second = new File(root, "second.pmtiles");
        File destination = OfflineMapStore.mapFile(isolated);
        File part = new File(destination.getParentFile(), destination.getName() + ".part");
        try {
            byte[] original = rangeFixture(1);
            byte[] replacement = rangeFixture(2);
            Files.write(first.toPath(), original);
            Files.write(invalid.toPath(), Arrays.copyOf(original, 127));
            Files.write(second.toPath(), replacement);

            assertEquals(original.length, OfflineMapStore.importFromUri(isolated, Uri.fromFile(first)));
            assertArrayEquals(original, Files.readAllBytes(destination.toPath()));
            assertTrue(OfflineMapStore.hasValidMap(isolated));
            assertThrows(IOException.class,
                    () -> OfflineMapStore.importFromUri(isolated, Uri.fromFile(invalid)));
            assertArrayEquals(original, Files.readAllBytes(destination.toPath()));
            assertFalse(part.exists());

            assertEquals(replacement.length,
                    OfflineMapStore.importFromUri(isolated, Uri.fromFile(second)));
            assertArrayEquals(replacement, Files.readAllBytes(destination.toPath()));

            // This file operation has no MapLibre style or network dependency.
            assertTrue(OfflineMapStore.delete(isolated));
            assertFalse(destination.exists());
            assertFalse(OfflineMapStore.hasValidMap(isolated));
            assertEquals(original.length,
                    OfflineMapStore.importFromUri(isolated, Uri.fromFile(first)));
            assertArrayEquals(original, Files.readAllBytes(destination.toPath()));
            assertFalse(part.exists());
        } finally {
            Files.deleteIfExists(part.toPath());
            Files.deleteIfExists(destination.toPath());
            Files.deleteIfExists(destination.getParentFile().toPath());
            Files.deleteIfExists(first.toPath());
            Files.deleteIfExists(invalid.toPath());
            Files.deleteIfExists(second.toPath());
            Files.deleteIfExists(root.toPath());
        }
    }

    private static byte[] rangeFixture(int marker) {
        // Section-range fixture only; not a decodable MVT archive.
        byte[] data = new byte[137];
        byte[] magic = {'P', 'M', 'T', 'i', 'l', 'e', 's'};
        System.arraycopy(magic, 0, data, 0, magic.length);
        data[7] = 3;
        data[99] = 1;
        ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                .putLong(8, 127).putLong(16, 2)
                .putLong(24, 129).putLong(32, 4)
                .putLong(40, 0).putLong(48, 0)
                .putLong(56, 133).putLong(64, 4);
        data[136] = (byte) marker;
        return data;
    }
}
