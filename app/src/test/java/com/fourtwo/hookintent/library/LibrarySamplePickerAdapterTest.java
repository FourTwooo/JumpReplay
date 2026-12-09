package com.fourtwo.hookintent.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.fourtwo.hookintent.R;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class LibrarySamplePickerAdapterTest {
    @Test public void onlyOpenChoicesShowTimeAndDistinguishingValue() throws JSONException {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout parent = new FrameLayout(context);
        LibrarySamplePickerAdapter adapter = new LibrarySamplePickerAdapter(context, Arrays.asList(
                sample(1, 1_800_000_000_000L, "android.intent.action.MAIN", field("page", "java.lang.Integer", "3")),
                sample(2, 0, "android.intent.action.MAIN", field("page", "java.lang.Integer", "8"))), true);

        assertEquals(3, adapter.getCount());
        TextView collapsed = (TextView) adapter.getView(0, null, parent);
        assertEquals(context.getString(R.string.library_replay_sample_label, 1, 2), collapsed.getText().toString());
        View row = adapter.getDropDownView(0, null, parent);
        TextView summary = row.findViewById(R.id.library_replay_sample_option_summary);
        assertTrue(summary.getText().toString().endsWith(" · page=3"));
        adapter.getDropDownView(1, row, parent);
        assertEquals("page=8", summary.getText().toString());
        adapter.getDropDownView(2, row, parent);
        assertEquals(View.GONE, summary.getVisibility());
        assertEquals(context.getString(R.string.library_replay_default_sample), adapter.getItem(2));
    }

    @Test public void skipsSharedAndUnwieldyValuesAndUsesDifferentActions() throws JSONException {
        List<IntentLibrary.Observation> samples = Arrays.asList(
                sample(1, 0, "android.intent.action.MAIN", field("common", "java.lang.Integer", "1"),
                        field("object", "android.os.Bundle", "some text"),
                        field("multiline", "java.lang.String", "line\none"),
                        field("large", "java.lang.String", "abcdefghijklmnopqrstuvw-one")),
                sample(2, 0, "android.intent.action.VIEW", field("common", "java.lang.Integer", "1"),
                        field("object", "android.os.Bundle", "other text"),
                        field("multiline", "java.lang.String", "line\ntwo"),
                        field("large", "java.lang.String", "abcdefghijklmnopqrstuvw-two")));
        assertEquals(Arrays.asList("MAIN", "VIEW"), LibrarySamplePickerAdapter.clues(samples));
    }

    @Test public void prefersDifferentValuesAndCanFallBackToAnOptionalField() throws JSONException {
        List<IntentLibrary.Observation> samples = Arrays.asList(
                sample(1, 0, "MAIN", field("optional", "java.lang.String", "selected"),
                        field("page", "java.lang.Integer", "1")),
                sample(2, 0, "MAIN", field("page", "java.lang.Integer", "2")),
                sample(3, 0, "MAIN", field("tab", "java.lang.String", "bookmarks")));
        assertEquals(Arrays.asList("page=1", "page=2", "tab=bookmarks"), LibrarySamplePickerAdapter.clues(samples));
    }

    private static IntentLibrary.Observation sample(long id, long timestamp, String action, JSONArray... fields)
            throws JSONException {
        JSONObject data = new JSONObject().put("action", action).put("extras", new JSONArray(Arrays.asList(fields)));
        return new IntentLibrary.Observation(id, data, 1, timestamp);
    }

    private static JSONArray field(String key, String type, String example) {
        return new JSONArray().put(key).put(type).put(example);
    }
}
