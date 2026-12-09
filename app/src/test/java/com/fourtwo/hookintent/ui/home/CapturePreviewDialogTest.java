package com.fourtwo.hookintent.ui.home;

import android.app.Application;
import android.os.Bundle;

import com.fourtwo.hookintent.data.ItemData;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class CapturePreviewDialogTest {
    @Test public void capturedIntentExtrasUseStructuredFormatting() {
        ArrayList<Map<String, Object>> extras = new ArrayList<>();
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("value", 42);
        field.put("class", "java.lang.Integer");
        field.put("key", "page");
        extras.add(field);
        Bundle capture = new Bundle();
        capture.putSerializable("intentExtras", extras);

        String preview = CapturePreviewDialog.formattedData(record("Intent", "page=42", capture));
        assertTrue(preview.contains("\n    \"key\": \"page\""));
        assertTrue(preview.contains("\n    \"value\": 42"));
    }

    @Test public void capturedTextFallbackPreservesPlainValuesAndFormatsJson() {
        assertEquals("token=a=b&mode=1", CapturePreviewDialog.formattedData(
                record("Scheme", "token=a=b&mode=1", null)));
        assertEquals("{\n  \"page\": 42\n}", CapturePreviewDialog.formattedData(
                record("Intent", "{\"page\":42}", new Bundle())));
    }

    private static ItemData record(String category, String value, Bundle capture) {
        return new ItemData(null, "Example", "example.app.Main", value, "", "", capture, category, "", "");
    }
}
