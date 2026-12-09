package com.fourtwo.hookintent.library;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
@LooperMode(LooperMode.Mode.PAUSED)
public class LibraryReplayDraftTest {
    @Test public void retriesFromOriginalPayloadAfterAnInvalidEdit() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        Intent captured = new Intent("example.OPEN").setComponent(new ComponentName("example.app", "example.app.Page"));
        captured.putExtra("name", "original").putExtra("page", 17).putExtra("enabled", true);
        JSONObject cache = new JSONObject().put("uri", captured.toUri(Intent.URI_INTENT_SCHEME))
                .put("package", "example.app").put("activity", "example.app.Page")
                .put("extras", new JSONArray().put(extra("name", "java.lang.String", "summary only")));
        IntentLibrary.Observation sample = new IntentLibrary.Observation(1, cache, 1, 1000);

        AtomicReference<LibraryReplayDraft> loaded = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        LibraryReplayDraft.load(context, sample, null, (draft, failure) -> {
            loaded.set(draft);
            error.set(failure);
        });
        drainOperations();
        LibraryReplayDraft draft = loaded.get();
        assertNull(error.get());
        assertNotNull(draft);
        assertTrue(draft.uriExportable);
        assertNull(draft.omittedParameters);
        assertEquals(3, draft.fields.size());

        AtomicReference<Intent> built = new AtomicReference<>();
        Map<String, String> invalid = new LinkedHashMap<>();
        invalid.put("name", "discard this");
        invalid.put("page", "invalid number");
        draft.build(context, invalid, (intent, failure) -> {
            built.set(intent);
            error.set(failure);
        });
        drainOperations();
        assertNull(built.get());
        assertNotNull(error.get());

        draft.build(context, Collections.singletonMap("page", "23"), (intent, failure) -> {
            built.set(intent);
            error.set(failure);
        });
        drainOperations();
        assertNull(error.get());
        assertEquals(captured.getComponent(), built.get().getComponent());
        assertEquals("original", built.get().getStringExtra("name"));
        assertEquals(23, built.get().getIntExtra("page", -1));
        assertTrue(built.get().getBooleanExtra("enabled", false));
        assertEquals(17, draft.original.getIntExtra("page", -1));
    }

    @Test public void reconstructsAnEditableDraftWithoutUnsupportedOldExtras() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        int flags = Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
        JSONObject cache = new JSONObject().put("package", "example.app").put("activity", ".Page")
                .put("action", "example.OPEN").put("data", "content://example/item/1")
                .put("type", "text/plain").put("flags", flags).put("extrasComplete", true)
                .put("categories", new JSONArray().put(Intent.CATEGORY_DEFAULT))
                .put("extras", new JSONArray()
                        .put(extra("binary", "[B", "[1,2]"))
                        .put(extra("list", "java.util.ArrayList", "[\"first\"]"))
                        .put(extra("bad", "java.lang.Boolean", "invalid"))
                        .put(extra("name", "java.lang.String", "null"))
                        .put(extra("enabled", "java.lang.Boolean", "true"))
                        .put(extra("page", "java.lang.Integer", "17")));

        AtomicReference<LibraryReplayDraft> loaded = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        LibraryReplayDraft.load(context, new IntentLibrary.Observation(1, cache, 1, 1000), null, (draft, failure) -> {
            loaded.set(draft);
            error.set(failure);
        });
        drainOperations();

        LibraryReplayDraft draft = loaded.get();
        assertNull(error.get());
        assertNotNull(draft);
        assertFalse(draft.uriExportable);
        assertNotNull(draft.omittedParameters);
        assertEquals(3, draft.omittedParameters.size());
        assertEquals(Arrays.asList("binary", "list", "bad"), Arrays.asList(draft.omittedParameters.get(0).name,
                draft.omittedParameters.get(1).name, draft.omittedParameters.get(2).name));
        assertEquals(3, draft.fields.size());

        AtomicReference<Intent> built = new AtomicReference<>();
        draft.build(context, Collections.singletonMap("page", "23"), (intent, failure) -> {
            built.set(intent);
            error.set(failure);
        });
        drainOperations();
        assertNull(error.get());
        Intent result = built.get();
        assertNotNull(result);
        assertEquals(new ComponentName("example.app", "example.app.Page"), result.getComponent());
        assertEquals("example.OPEN", result.getAction());
        assertEquals(Uri.parse("content://example/item/1"), result.getData());
        assertEquals("text/plain", result.getType());
        assertEquals(Collections.singleton(Intent.CATEGORY_DEFAULT), result.getCategories());
        assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP, result.getFlags());
        assertEquals("null", result.getStringExtra("name"));
        assertTrue(result.getBooleanExtra("enabled", false));
        assertEquals(23, result.getIntExtra("page", -1));
        assertFalse(result.hasExtra("binary"));
        assertFalse(result.hasExtra("list"));
        assertFalse(result.hasExtra("bad"));
        assertEquals(17, draft.original.getIntExtra("page", -1));
    }

    @Test public void buildsAddedEditedAndRemovedFieldsWhileKeepingTheOriginalDraft() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        Intent declared = new Intent("example.OPEN").setClassName("example.app", "example.app.Page")
                .putExtra("count", 1).putExtra("obsolete", "old").putExtra("bytes", new byte[]{2, -1});
        AtomicReference<LibraryReplayDraft> loaded = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        LibraryReplayDraft.load(context, null, declared, (draft, failure) -> {
            loaded.set(draft);
            error.set(failure);
        });
        drainOperations();
        assertNull(error.get());
        assertNotNull(loaded.get());

        AtomicReference<Intent> built = new AtomicReference<>();
        loaded.get().build(context, Collections.singletonMap("count", "2"),
                Collections.singletonMap("new", new ParameterValue("java.lang.Boolean", "true")),
                Collections.singleton("obsolete"), (intent, failure) -> {
                    built.set(intent);
                    error.set(failure);
                });
        drainOperations();
        assertNull(error.get());
        Intent edited = built.get();
        assertNotNull(edited);
        assertEquals(2, edited.getIntExtra("count", -1));
        assertFalse(edited.hasExtra("obsolete"));
        assertTrue(edited.getBooleanExtra("new", false));
        assertTrue(Arrays.equals(new byte[]{2, -1}, edited.getByteArrayExtra("bytes")));
        assertEquals(1, loaded.get().original.getIntExtra("count", -1));
        assertTrue(loaded.get().original.hasExtra("obsolete"));
        assertFalse(loaded.get().original.hasExtra("new"));
    }

    @Test public void leavesOutClippedAndAmbiguousValues() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        JSONObject cache = new JSONObject().put("package", "example.app").put("activity", ".Page")
                .put("data", "https://example.invalid/clipped…").put("extrasComplete", false)
                .put("extras", new JSONArray()
                        .put(extra("duplicate", "java.lang.String", "one"))
                        .put(extra("duplicate", "java.lang.String", "two"))
                        .put(extra("name", "java.lang.String", "clipped…")));
        AtomicReference<LibraryReplayDraft> loaded = new AtomicReference<>();
        LibraryReplayDraft.load(context, new IntentLibrary.Observation(1, cache, 1, 1000), null,
                (draft, failure) -> loaded.set(draft));
        drainOperations();

        LibraryReplayDraft draft = loaded.get();
        assertNotNull(draft);
        assertNotNull(draft.omittedParameters);
        assertEquals(3, draft.omittedParameters.size());
        assertTrue(draft.fields.isEmpty());
        assertNull(draft.original.getData());
        assertFalse(draft.original.hasExtra("duplicate"));
        assertFalse(draft.original.hasExtra("name"));
    }

    private static JSONArray extra(String name, String type, String value) {
        return new JSONArray().put(name).put(type).put(value);
    }

    private static void drainOperations() throws Exception {
        IntentLibrary.UI_IO.submit(() -> {}).get(5, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }
}
