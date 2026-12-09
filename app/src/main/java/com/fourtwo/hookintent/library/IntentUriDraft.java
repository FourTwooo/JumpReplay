package com.fourtwo.hookintent.library;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.Nullable;

import com.fourtwo.hookintent.replay.ExtrasSession;

import java.net.URISyntaxException;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** A draft made exclusively from the text in the interceptor. */
final class IntentUriDraft {
    final Intent intent;
    private final String originalText;

    IntentUriDraft(String text) throws URISyntaxException {
        if (text.trim().isEmpty()) throw new URISyntaxException(text, "Intent URI is empty");
        originalText = text;
        // Preserve flags that are already represented in the editable text.
        intent = Intent.parseUri(text, Intent.URI_ALLOW_UNSAFE);
    }

    String apply(Map<String, String> edits, @Nullable String editedData) {
        return apply(edits, Collections.emptyMap(), Collections.emptySet(), editedData);
    }

    String apply(Map<String, String> edits, Map<String, ParameterValue> additions, Set<String> removals,
            @Nullable String editedData) {
        String originalData = intent.getDataString();
        boolean dataChanged = editedData != null && !Objects.equals(originalData, editedData);
        boolean extrasChanged = !edits.isEmpty() || !additions.isEmpty() || !removals.isEmpty();
        if (!dataChanged && !extrasChanged) return originalText;

        String data = dataChanged ? editedData.trim() : originalData;
        // A plain Scheme stays a Scheme. Intent metadata lives in the structured forms.
        if (dataChanged && !extrasChanged && originalText.equals(originalData)) return data;

        Intent updated = new Intent(intent);
        if (dataChanged) updated.setDataAndType(data.isEmpty() ? null : Uri.parse(data), updated.getType());
        Bundle originalExtras = intent.getExtras();
        Bundle changedExtras = new Bundle();
        for (String key : removals) updated.removeExtra(key);
        for (Map.Entry<String, String> entry : edits.entrySet()) {
            String key = entry.getKey();
            if (removals.contains(key)) continue;
            Object originalValue = originalExtras == null ? null : originalExtras.get(key);
            if (originalValue == null) throw new IllegalArgumentException(key);
            putUriExtra(changedExtras, key, originalValue.getClass().getName(), entry.getValue());
        }
        for (Map.Entry<String, ParameterValue> entry : additions.entrySet()) {
            String key = entry.getKey();
            if (key.trim().isEmpty()) throw new IllegalArgumentException("参数名不能为空");
            if (!removals.contains(key) && originalExtras != null && originalExtras.containsKey(key)) {
                throw new IllegalArgumentException(key + " · 参数已存在");
            }
            ParameterValue added = entry.getValue();
            putUriExtra(changedExtras, key, added.type, added.text);
        }
        if (!changedExtras.isEmpty()) updated.putExtras(changedExtras);
        String serialized = updated.toUri(originalText.startsWith("android-app:")
                ? Intent.URI_ANDROID_APP_SCHEME : Intent.URI_INTENT_SCHEME);
        // Android omits the fragment when the last Extra was the only non-default field.
        // Keep the marker so replay applies the deletion to a captured Intent too.
        return !removals.isEmpty() && !serialized.contains("#Intent;") ? serialized + "#Intent;end" : serialized;
    }

    private static void putUriExtra(Bundle extras, String key, String type, String value) {
        if ("null".equals(type)) throw new IllegalArgumentException(key + " · Intent URI 不支持 null 参数");
        try {
            ExtrasSession.putScalarExtra(extras, key, type, value);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(key + " · " + error.getMessage(), error);
        }
    }
}
