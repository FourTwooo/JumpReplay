package com.fourtwo.hookintent.base;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ClipData;
import android.content.Intent;
import android.os.BadParcelableException;
import android.os.Bundle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class IntentCapturePayloadTest {
    @Test public void failureToFormatUriDoesNotDiscardTheParcelableIntent() {
        Intent intent = new Intent(Intent.ACTION_VIEW) {
            @Override public String toUri(int flags) {
                throw new BadParcelableException("Test formatter failure");
            }
        };
        intent.setClassName("example.fixture", "example.fixture.Target");
        intent.putExtra("page_id", 42);

        Bundle record = IntentCapturePayload.capture(intent, false);

        assertEquals("BadParcelableException", record.getString(IntentCapturePayload.URI_ERROR));
        assertFalse(record.containsKey("uri"));
        assertEquals("example.fixture.Target", record.getString("component"));
        assertEquals(42, IntentPayloadCodec.decode(record).getIntExtra("page_id", 0));
    }

    @Test public void recordsUriFidelityWithoutRemovingDataFromTheFullParcel() {
        Intent intent = new Intent(Intent.ACTION_VIEW).putExtra("numbers", new int[]{4, 7});
        intent.setClipData(ClipData.newPlainText("label", "text"));

        Bundle record = IntentCapturePayload.capture(intent, false);

        assertTrue(record.getBoolean(IntentCapturePayload.URI_LOSSY));
        assertNotNull(record.getString("uri"));
        Intent restored = IntentPayloadCodec.decode(record);
        assertArrayEquals(new int[]{4, 7}, restored.getIntArrayExtra("numbers"));
        assertEquals("text", restored.getClipData().getItemAt(0).getText());
    }

    @Test public void ordinaryUriKeepsScalarParameters() {
        Intent intent = new Intent(Intent.ACTION_VIEW).putExtra("page_id", 42);

        Bundle record = IntentCapturePayload.capture(intent, false);

        assertNotNull(record.getString("uri"));
        assertFalse(record.getBoolean(IntentCapturePayload.URI_LOSSY));
    }

    @Test public void uriCannotRepresentAnExistingEmptyExtrasBundle() {
        Intent intent = new Intent(Intent.ACTION_VIEW).replaceExtras(new Bundle());

        Bundle record = IntentCapturePayload.capture(intent, false);

        assertTrue(record.getBoolean(IntentCapturePayload.URI_LOSSY));
        assertNotNull(IntentPayloadCodec.decode(record).getExtras());
    }

    @Test public void pendingObservationNeverContainsAReplayCarrier() {
        Bundle record = IntentCapturePayload.capture(new Intent(Intent.ACTION_VIEW), true);
        record.putString(IntentCapturePayload.STAGE, IntentCapturePayload.PENDING_CREATED);

        assertTrue(IntentCapturePayload.isPendingObservation(record));
        assertNotNull(record.getString("pending_intent_preview"));
        assertFalse(record.containsKey("uri"));
        assertFalse(record.containsKey(IntentPayloadCodec.KEY));
    }
}
