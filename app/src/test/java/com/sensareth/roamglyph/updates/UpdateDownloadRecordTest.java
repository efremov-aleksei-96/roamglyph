package com.sensareth.roamglyph.updates;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class UpdateDownloadRecordTest {
    private static final String TAG = "dev-vc35-gabcdef01";
    private static final String NAME = "roamglyph-0.5.0-dev.35-gabcdef01.apk";
    private static final String URL = "https://github.com/efremov-aleksei-96/"
            + "roamglyph/releases/download/" + TAG + "/" + NAME;
    private static final String DIGEST = "a1".repeat(32);

    private static UpdateDownloadRecord record(long id, int code, String tag,
                                               String name, String url, String digest) {
        return new UpdateDownloadRecord(id, code, tag, name, url, digest);
    }

    @Test public void validPersistedDownloadRecoversAcrossAppRestarts() {
        assertTrue(record(1234, 35, TAG, NAME, URL, DIGEST).isValid());
    }

    @Test public void rejectsCorruptIdentityAndWrongCode() {
        assertFalse(record(-1, 35, TAG, NAME, URL, DIGEST).isValid());
        assertFalse(record(1234, 34, TAG, NAME, URL, DIGEST).isValid());
        assertFalse(record(1234, 35, TAG, NAME.replace("35", "34"), URL, DIGEST)
                .isValid());
        assertFalse(record(1234, 35, "dev-vc35-g00000000", NAME, URL, DIGEST)
                .isValid());
    }

    @Test public void rejectsUntrustedOriginsOrMalformedDigests() {
        assertFalse(record(1234, 35, TAG, NAME,
                "https://mirror.example.org/update.apk", DIGEST).isValid());
        assertFalse(record(1234, 35, TAG, NAME, URL, "deadbeef").isValid());
        assertFalse(record(1234, 35, TAG, NAME, URL, null).isValid());
    }

    @Test public void deniesPathEscapeAndUnexpectedApkNames() {
        assertFalse(record(1234, 35, TAG, "../" + NAME, URL, DIGEST).isValid());
        assertFalse(record(1234, 35, TAG, "foo.apk", URL, DIGEST).isValid());
    }

    @Test public void staleDownloadCannotOwnReplacementOrItsStage() {
        UpdateDownloadRecord old = record(12, 35, TAG, NAME, URL, DIGEST);
        UpdateDownloadRecord next = record(123, 35, TAG, NAME, URL, DIGEST);
        assertTrue(old.isCurrent(record(12, 35, TAG, NAME, URL, DIGEST)));
        assertFalse(old.isCurrent(next));
        assertFalse(old.isCurrent(null));
        assertTrue(old.ownsStage(old.stagingPrefix() + "456.apk"));
        assertFalse(old.ownsStage(next.stagingPrefix() + "456.apk"));
        assertFalse(old.ownsStage(old.stagingPrefix() + "456.download"));
        assertFalse(old.ownsStage("roamglyph-verified-legacy.apk"));
    }

    @Test public void cleanupRequiresSafeExpectedFileName() {
        assertTrue(record(12, 35, TAG, NAME, URL, "bad-digest").hasExpectedName());
        assertFalse(record(12, 35, TAG, "../../outside", URL, DIGEST).hasExpectedName());
        assertFalse(record(12, 34, TAG, NAME, URL, DIGEST).hasExpectedName());
    }

}
