package com.fourtwo.hookintent.utils;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.Set;

/** Keeps the fields which an editable URI cannot represent (arrays, ClipData, etc.). */
public final class IntentReplay {
    private IntentReplay() { }

    public static Intent fromText(String text, Intent original, String originalText) throws URISyntaxException {
        if (text == null || text.trim().isEmpty()) throw new IllegalArgumentException("Intent 不能为空");
        if (original == null) return Intent.parseUri(text, 0);
        Intent result = new Intent(original);
        if (text.equals(originalText)) return result;
        if (!text.contains("#Intent;")) {
            result.setDataAndType(Uri.parse(text), original.getType());
            return result;
        }
        Intent parsed = Intent.parseUri(text, 0);
        applyUriHeader(result, parsed);
        // Only remove URI-representable extras. An int[] omitted by toUri must survive editing.
        Bundle previous = Intent.parseUri(originalText == null ? original.toUri(Intent.URI_INTENT_SCHEME)
                : originalText, 0).getExtras();
        Bundle changed = parsed.getExtras();
        if (changed != null) {
            // ReplayTasks runs this merge in the Extras editor. A name absent from the original
            // text may belong to an opaque value in the captured parcel that the URI cannot edit.
            Bundle captured = result.getExtras();
            if (captured != null) {
                for (String key : changed.keySet()) {
                    if ((previous == null || !previous.containsKey(key)) && captured.containsKey(key)) {
                        throw new IllegalArgumentException(key + " · 与原始快照中的同名参数冲突");
                    }
                }
            }
        }
        if (previous != null) for (String key : previous.keySet()) result.removeExtra(key);
        if (changed != null) result.putExtras(changed);
        return result;
    }

    /** Package matching needs the current routing fields, without parsing captured Extras. */
    public static Intent forMatching(String text, Intent original, String originalText) throws URISyntaxException {
        if (text == null || text.trim().isEmpty()) throw new IllegalArgumentException("Intent 不能为空");
        Intent match;
        if (original == null) {
            match = Intent.parseUri(text, 0);
        } else {
            match = new Intent(original);
            if (!text.equals(originalText)) {
                if (text.contains("#Intent;")) applyUriHeader(match, Intent.parseUri(text, 0));
                else match.setDataAndType(Uri.parse(text), original.getType());
            }
        }
        Intent filter = match.cloneFilter().setFlags(match.getFlags());
        if (match.getSelector() != null) {
            Intent selector = match.getSelector();
            filter.setSelector(selector.cloneFilter().setFlags(selector.getFlags()));
        }
        return filter;
    }

    private static void applyUriHeader(Intent result, Intent parsed) {
        result.setAction(parsed.getAction());
        result.setDataAndType(parsed.getData(), parsed.getType());
        result.setComponent(parsed.getComponent());
        result.setSelector(null);
        result.setPackage(parsed.getPackage());
        result.setSelector(parsed.getSelector());
        int grants = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
        result.setFlags((parsed.getFlags() & ~grants) | (result.getFlags() & grants));
        Set<String> oldCategories = result.getCategories();
        if (oldCategories != null) {
            for (String category : new HashSet<>(oldCategories)) result.removeCategory(category);
        }
        if (parsed.getCategories() != null) {
            for (String category : parsed.getCategories()) result.addCategory(category);
        }
    }
}
