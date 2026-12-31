package org.ouroboroscollective.ozm;

import android.content.Intent;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;

/** Verifies the real SAF intent contract without claiming a write or readback. */
@RunWith(AndroidJUnit4.class)
public class ExportIntentInstrumentedTest {
    @Test public void createDocumentIntentIsOpenableJson() {
        Intent intent = ExportWriter.createDocumentIntent();
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.getAction());
        assertEquals("application/json", intent.getType());
        assertEquals("ozm-diagnose.json", intent.getStringExtra(Intent.EXTRA_TITLE));
    }
}
