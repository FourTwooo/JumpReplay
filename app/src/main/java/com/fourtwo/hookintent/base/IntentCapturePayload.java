package com.fourtwo.hookintent.base;

import android.content.Intent;
import android.os.Bundle;

import java.net.URISyntaxException;
import java.util.Objects;

/** Keeps the replay payload independent of the human-readable Intent URI. */
public final class IntentCapturePayload {
    public static final String STAGE = "intent_capture_stage";
    public static final String DELIVERED = "delivered";
    public static final String PENDING_CREATED = "pending_created";
    public static final String PENDING_TRIGGERED = "pending_triggered";
    public static final String URI_ERROR = "intent_uri_error";
    public static final String URI_LOSSY = "intent_uri_lossy";

    private IntentCapturePayload() { }

    public static boolean isPendingObservation(Bundle record) {
        if (record == null) return false;
        String stage = record.getString(STAGE);
        return PENDING_CREATED.equals(stage) || PENDING_TRIGGERED.equals(stage);
    }

    public static Bundle capture(Intent intent, boolean pendingObservation) {
        if (intent == null) return new Bundle();
        Bundle record = DataConverter.convertIntentToBundle(intent, !pendingObservation);
        // The complete parcel keeps ClipData. The archive also needs a JSON-safe fidelity marker.
        record.remove("clipData");
        try {
            String uri = intent.toUri(Intent.URI_INTENT_SCHEME);
            if (pendingObservation) {
                record.putString("pending_intent_preview", uri);
            } else {
                record.putString("uri", uri);
                if (record.containsKey("intentExtras_error") || isLossy(intent, uri)) {
                    record.putBoolean(URI_LOSSY, true);
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            record.putString(URI_ERROR, failure.getClass().getSimpleName());
        }
        return record;
    }

    private static boolean isLossy(Intent intent, String uri) {
        if (intent.getClipData() != null || intent.getSelector() != null) return true;
        try {
            Intent parsed = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME);
            if (!intent.filterEquals(parsed) || parsed.getFlags() != intent.getFlags()
                    || !Objects.equals(parsed.getSourceBounds(), intent.getSourceBounds())) return true;
            Bundle actual = intent.getExtras(), restored = parsed.getExtras();
            if (actual == null || restored == null) return actual != restored;
            if (!actual.keySet().equals(restored.keySet())) return true;
            for (String key : actual.keySet()) {
                if (!Objects.equals(actual.get(key), restored.get(key))) return true;
            }
            return false;
        } catch (RuntimeException | LinkageError | URISyntaxException failure) {
            return true;
        }
    }
}
