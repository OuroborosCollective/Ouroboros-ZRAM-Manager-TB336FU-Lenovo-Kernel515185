package org.ouroboroscollective.ozm;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Real on-device smoke tests; these do not emulate a Shizuku or swap result. */
@RunWith(AndroidJUnit4.class)
public class DeviceReaderInstrumentedTest {
    @Test public void localCaptureIsBoundAndRedacted() {
        Context context = ApplicationProvider.getApplicationContext();
        SampleCodec.Sample sample = DeviceReader.capture(context, 123, 1);
        assertEquals(123, sample.session());
        assertEquals(1, sample.seq());
        assertEquals(SampleCodec.Source.APP, sample.source());
        assertNotNull(sample.fields().get("writes"));
        assertEquals("false", sample.fields().get("writes").value());
        String stored = sample.toJson(false);
        assertTrue(stored.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                <= SampleCodec.MAX_JSON_BYTES);
        assertFalse(stored.contains("boot_hash"));
    }

    @Test public void shellCaptureStartsUnbound() {
        SampleCodec.Sample sample = DeviceReader.captureShellIdentity();
        assertEquals(0, sample.session());
        assertEquals(0, sample.seq());
        assertEquals(SampleCodec.Source.SHIZUKU_SHELL, sample.source());
    }
}
