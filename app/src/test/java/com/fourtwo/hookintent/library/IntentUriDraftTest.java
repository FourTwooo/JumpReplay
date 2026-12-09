package com.fourtwo.hookintent.library;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;

import com.fourtwo.hookintent.utils.IntentReplay;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class IntentUriDraftTest {
    @Test public void editsDataAndTypedExtrasWhileRetainingIntentHeaders() throws Exception {
        ComponentName component = new ComponentName("example.app", "example.app.Page");
        Uri originalData = Uri.parse("https://example.invalid/original");
        Uri newData = Uri.parse("https://example.invalid/updated?q=a%20b#part");
        int flags = Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION;
        Intent original = new Intent("example.OPEN").setComponent(component)
                .setDataAndType(originalData, "text/plain").addCategory(Intent.CATEGORY_DEFAULT)
                .setFlags(flags).putExtra("page", 7).putExtra("enabled", false).putExtra("note", "old");
        IntentUriDraft draft = new IntentUriDraft(original.toUri(Intent.URI_INTENT_SCHEME));
        Map<String, String> edits = new LinkedHashMap<>();
        edits.put("page", "19");
        edits.put("enabled", "true");
        edits.put("note", "a;=汉字 #+/");

        String text = draft.apply(edits, newData.toString());
        Intent updated = Intent.parseUri(text, Intent.URI_ALLOW_UNSAFE);
        assertEquals(19, updated.getIntExtra("page", -1));
        assertTrue(updated.getBooleanExtra("enabled", false));
        assertEquals("a;=汉字 #+/", updated.getStringExtra("note"));
        assertEquals(component, updated.getComponent());
        assertEquals(flags, updated.getFlags());
        assertEquals("example.OPEN", updated.getAction());
        assertEquals(Collections.singleton(Intent.CATEGORY_DEFAULT), updated.getCategories());
        assertEquals("text/plain", updated.getType());
        assertEquals(newData, updated.getData());
        assertEquals(originalData, draft.intent.getData());
    }

    @Test public void retainsSelectorAndNoOpKeepsTheExactText() throws Exception {
        Intent original = new Intent("example.OPEN").putExtra("count", 3);
        original.setSelector(new Intent("example.SELECT").addCategory(Intent.CATEGORY_DEFAULT)
                .putExtra("mode", "selector"));
        String text = original.toUri(Intent.URI_INTENT_SCHEME);
        IntentUriDraft draft = new IntentUriDraft(text);
        assertEquals(text, draft.apply(Collections.emptyMap(), null));

        Intent updated = Intent.parseUri(draft.apply(Collections.singletonMap("count", "4"), null), 0);
        assertEquals(4, updated.getIntExtra("count", -1));
        assertNotNull(updated.getSelector());
        assertEquals("example.SELECT", updated.getSelector().getAction());
        assertEquals("selector", updated.getSelector().getStringExtra("mode"));
        assertFalse(updated.hasExtra("mode"));
    }

    @Test public void plainSchemeStaysInItsOriginalForm() throws Exception {
        String text = "example://host/original?q=a%20b#part";
        String edited = "example://host/updated?q=a%20b#part";
        IntentUriDraft draft = new IntentUriDraft(text);
        assertEquals(text, draft.apply(Collections.emptyMap(), text));
        assertEquals(edited, draft.apply(Collections.emptyMap(), edited));
    }

    @Test public void addsTypedExtrasToPlainScheme() throws Exception {
        String source = "example://host/route?q=a%20b#part";
        IntentUriDraft draft = new IntentUriDraft(source);
        String edited = draft.apply(Collections.emptyMap(),
                Collections.singletonMap("编号", new ParameterValue("java.lang.Integer", "17")),
                Collections.emptySet(), null);

        assertTrue(edited.startsWith("intent:"));
        Intent restored = Intent.parseUri(edited, 0);
        assertEquals(source, restored.getDataString());
        assertEquals(17, restored.getIntExtra("编号", -1));
    }

    @Test public void removingLastUriExtraDoesNotDropHiddenValuesOnReplay() throws Exception {
        Intent original = new Intent(Intent.ACTION_VIEW).putExtra("visible", 2)
                .putExtra("opaque", new int[]{3, 4});
        String source = original.toUri(Intent.URI_INTENT_SCHEME);
        IntentUriDraft draft = new IntentUriDraft(source);
        String edited = draft.apply(Collections.emptyMap(), Collections.emptyMap(),
                Collections.singleton("visible"), null);

        assertTrue(edited.contains("#Intent;"));
        Intent restored = IntentReplay.fromText(edited, original, source);
        assertFalse(restored.hasExtra("visible"));
        assertArrayEquals(new int[]{3, 4}, restored.getIntArrayExtra("opaque"));
        assertEquals(2, original.getIntExtra("visible", -1));
    }

    @Test public void androidAppUriRetainsPackageWhenReplacingADeletedExtra() throws Exception {
        Intent original = new Intent(Intent.ACTION_MAIN).setPackage("example.app").putExtra("count", 7);
        IntentUriDraft draft = new IntentUriDraft(original.toUri(Intent.URI_ANDROID_APP_SCHEME));
        String edited = draft.apply(Collections.emptyMap(),
                Collections.singletonMap("count", new ParameterValue("java.lang.String", "seven")),
                Collections.singleton("count"), null);

        assertTrue(edited.startsWith("android-app://example.app"));
        Intent restored = Intent.parseUri(edited, 0);
        assertEquals("example.app", restored.getPackage());
        assertEquals(Intent.ACTION_MAIN, restored.getAction());
        assertEquals("seven", restored.getStringExtra("count"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsAddingAnExistingNameWithoutDeletingItFirst() throws Exception {
        Intent original = new Intent(Intent.ACTION_VIEW).putExtra("count", 7);
        IntentUriDraft draft = new IntentUriDraft(original.toUri(Intent.URI_INTENT_SCHEME));
        draft.apply(Collections.emptyMap(),
                Collections.singletonMap("count", new ParameterValue("java.lang.String", "seven")),
                Collections.emptySet(), null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsAnInvalidNumberWithoutChangingItsType() throws Exception {
        Intent original = new Intent("example.OPEN").putExtra("count", 3);
        IntentUriDraft draft = new IntentUriDraft(original.toUri(Intent.URI_INTENT_SCHEME));
        draft.apply(Collections.singletonMap("count", "invalid"), null);
    }
}
