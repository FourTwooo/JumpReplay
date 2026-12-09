package com.fourtwo.hookintent.ui.detail;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class DetailValueFormatterTest {
    @Test public void formatsAnEntireJsonObjectWithoutRoundingLargeNumbers() throws Exception {
        String original = "{\"route\":\"/catalog/product\",\"ids\":[3,9007199254740993],\"ready\":true}";
        String display = DetailValueFormatter.format("payload", original);
        assertTrue(display.contains("\n  \"ids\": [\n    3,\n    9007199254740993\n  ]"));
        assertEquals("/catalog/product", new JSONObject(display).getString("route"));
    }

    @Test public void formatsNativeListsMapsBundlesAndArraysFromAnyField() throws Exception {
        Bundle flags = new Bundle();
        flags.putBoolean("active", true);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", "qaOptions");
        row.put("class", "android.os.Bundle");
        row.put("value", flags);
        row.put("bytes", new byte[]{1, -2, 3});
        String display = DetailValueFormatter.format("options", Collections.singletonList(row));
        assertTrue(display.contains("\n    \"value\": {\n      \"active\": true"));
        JSONArray bytes = new JSONArray(display).getJSONObject(0).getJSONArray("bytes");
        assertEquals(-2, bytes.getInt(1));
    }

    @Test public void putsExtrasMetadataBeforeTheValueAndKeepsByteListsCompact() {
        Map<String, Object> extra = new LinkedHashMap<>();
        List<Integer> bytes = new ArrayList<>();
        for (int i = 0; i < 100; i++) bytes.add(i);
        extra.put("value", bytes);
        extra.put("class", "[B");
        extra.put("key", "payloadBytes");

        String display = DetailValueFormatter.format("intentExtras", Collections.singletonList(extra));
        assertTrue(display.contains("\"key\": \"payloadBytes\",\n    \"class\": \"[B\",\n    \"value\": [0, 1, 2"));
        assertTrue(display.contains("97, 98, 99]"));
    }

    @Test public void leavesPlainTextUriMalformedTrailingAndOversizedInputUntouched() {
        String oversized = "[" + new String(new char[70_000]).replace('\0', ' ') + "]";
        String nested = new String(new char[80]).replace('\0', '[') + "null"
                + new String(new char[80]).replace('\0', ']');
        for (String original : Arrays.asList("[not JSON]", "{\"n\":1} suffix", "[{value=1}]",
                "app://detail?json={\"n\":1}", "[1,]", oversized, nested)) {
            assertEquals(original, DetailValueFormatter.format("payload", original));
        }
    }
}
