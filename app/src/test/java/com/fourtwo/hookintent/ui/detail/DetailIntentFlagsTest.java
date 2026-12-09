package com.fourtwo.hookintent.ui.detail;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.IntentCapturePayload;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class DetailIntentFlagsTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @Test public void decodesActivityFlagsAndPreservesTheUnrecognizedSignBit() {
        int bits = Integer.MIN_VALUE | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_GRANT_READ_URI_PERMISSION;
        Bundle record = new Bundle();
        record.putString("FunctionCall", "Instrumentation.execStartActivity");
        record.putInt("flags", bits);

        String description = DetailIntentFlags.from("Intent", record).describe(context);

        assertTrue(description.startsWith("0x94000001\n"));
        assertTrue(description.contains("FLAG_GRANT_READ_URI_PERMISSION\n"));
        assertTrue(description.contains("FLAG_ACTIVITY_CLEAR_TOP\n"));
        assertTrue(description.contains("FLAG_ACTIVITY_NEW_TASK\n"));
        assertTrue(description.endsWith(context.getString(R.string.detail_intent_flags_unknown, "0x80000000")));
        assertEquals(bits, record.getInt("flags"));
    }

    @Test public void onlyNamesAnOverlappingBitWhenCaptureMetadataIdentifiesAnActivity() {
        Bundle record = new Bundle();
        record.putString("FunctionCall", "sendBroadcast");
        record.putInt("flags", Intent.FLAG_RECEIVER_FOREGROUND | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

        String description = DetailIntentFlags.from("Intent", record).describe(context);
        assertTrue(description.contains("FLAG_GRANT_WRITE_URI_PERMISSION\n"));
        assertTrue(description.endsWith(context.getString(R.string.detail_intent_flags_unknown, "0x10000000")));
        assertFalse(description.contains("FLAG_ACTIVITY_NEW_TASK"));
        assertNull(DetailIntentFlags.from("Fragment", record));

        record.putString(IntentCapturePayload.STAGE, IntentCapturePayload.PENDING_TRIGGERED);
        assertTrue(DetailIntentFlags.from("Intent", record).describe(context).endsWith("FLAG_ACTIVITY_NEW_TASK"));
        assertNull(DetailIntentFlags.from("Scheme", record));
    }

    @Test public void acceptsOlderFlagEncodingsAndHandlesZeroOrInvalidValues() {
        Bundle record = new Bundle();
        record.putString("FunctionCall", "ContextWrapper.startActivity");
        record.putString("flags", "0X80080000");
        String description = DetailIntentFlags.from("Intent", record).describe(context);
        assertTrue(description.contains("FLAG_ACTIVITY_NEW_DOCUMENT\n"));
        assertFalse(description.contains("FLAG_ACTIVITY_CLEAR_WHEN_TASK_RESET"));
        record.putString("flags", "-2146959360");
        assertEquals(description, DetailIntentFlags.from("Intent", record).describe(context));
        record.putLong("flags", 0x80080000L);
        assertEquals(description, DetailIntentFlags.from("Intent", record).describe(context));

        record.putInt("flags", 0);
        assertTrue(DetailIntentFlags.from("Intent", record).describe(context)
                .endsWith(context.getString(R.string.detail_intent_flags_empty)));
        record.putString("flags", "4294967296");
        assertNull(DetailIntentFlags.from("Intent", record));
        record.putString("flags", "0xinvalid");
        assertNull(DetailIntentFlags.from("Intent", record));
        record.remove("flags");
        assertNull(DetailIntentFlags.from("Intent", record));
    }
}
