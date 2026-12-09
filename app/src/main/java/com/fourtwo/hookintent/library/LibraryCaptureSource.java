package com.fourtwo.hookintent.library;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;

import com.fourtwo.hookintent.base.Extract;
import com.fourtwo.hookintent.base.IntentCapturePayload;
import com.fourtwo.hookintent.base.IntentPayloadCodec;
import com.fourtwo.hookintent.data.CaptureRepository;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;
import java.util.TreeSet;

/** Resolves a library sample's complete Intent without unpacking its extras in the UI process. */
public final class LibraryCaptureSource {
    private static final String[] SNAPSHOT_KEYS = {
            IntentPayloadCodec.KEY, "packageName", "processName", "source_uid", "source_app_uid",
            "source_last_update", "capture_sdk", "componentPackageName", "component", "package",
            "FunctionCall", "from", "action", "dataString", "type", "flags"
    };

    private LibraryCaptureSource() { }

    /** Call on a worker thread. An old sample may recover its parcel from the archive. */
    @Nullable
    public static Bundle find(Context context, IntentLibrary.Observation sample) {
        IntentLibrary library = IntentLibrary.get(context);
        Bundle stored = library.readSnapshot(sample);
        if (sameSource(sample, stored) && hasReadableParcel(stored)) return stored;
        Bundle archived = findArchived(library, CaptureRepository.get(context), sample);
        if (archived != null) library.saveRecoveredSnapshot(sample, archived);
        return archived;
    }

    static String encodeSnapshot(Bundle record) throws JSONException {
        if (record == null || value(record.getString(IntentPayloadCodec.KEY)).isEmpty()) return "";
        JSONObject snapshot = new JSONObject();
        // Extras stay inside the opaque parcel. Keep only the route and existing codec identity.
        for (String key : SNAPSHOT_KEYS) snapshot.put(key, record.get(key));
        return snapshot.toString();
    }

    @Nullable
    static Bundle findArchived(IntentLibrary library, CaptureRepository archive, IntentLibrary.Observation sample) {
        if (sample.captureId > 0) {
            Bundle record = archive.readIntentCapture(sample.captureId);
            return sameSource(sample, record) && hasReadableParcel(record) ? record : null;
        }
        if (!sample.parametersComplete || sample.sourceLastUpdate <= 0) return null;
        String requestedPackage = library.requestedPackage(sample);
        if (requestedPackage == null) return null;

        String indexedRoute = !sample.componentClass.isEmpty() && !sample.componentPackage.isEmpty()
                ? Extract.extractComponent(new ComponentName(sample.componentPackage, sample.componentClass).toString())
                : sample.data.isEmpty() ? sample.action : sample.data;
        Bundle match = archive.findUniqueIntentCapture(indexedRoute,
                record -> matchesLegacySample(sample, requestedPackage, record));
        return hasReadableParcel(match) ? match : null;
    }

    private static boolean matchesLegacySample(IntentLibrary.Observation sample, String requestedPackage, Bundle record) {
        if (!sameSource(sample, record) || record.getLong("source_last_update") != sample.sourceLastUpdate
                || !sample.componentPackage.equals(value(record.getString("componentPackageName")))
                || !sample.componentClass.equals(value(record.getString("component")))
                || !requestedPackage.equals(value(record.getString("package")))
                || !sample.action.equals(value(record.getString("action")))
                || !sample.data.equals(value(record.getString("dataString")))
                || !sample.mimeType.equals(value(record.getString("type")))
                || sample.flags != record.getInt("flags")) return false;
        ArrayList<String> categories = record.getStringArrayList("categories");
        if (!new TreeSet<>(sample.categories).equals(categories == null
                ? Collections.emptySet() : new TreeSet<>(categories))) return false;
        if (sample.intentUri != null && !sample.intentUri.equals(record.getString("uri"))) return false;

        if (sample.delivered) {
            if (!sample.destinationPackage.equals(sample.sourcePackage)
                    || !sample.activity.equals(value(record.getString("from")))) return false;
        } else if (sample.componentPackage.isEmpty()) {
            // The archive cannot prove how an implicit request was resolved by an earlier package index.
            if (!sample.activity.isEmpty() || !sample.destinationPackage.equals(requestedPackage)) return false;
        } else if (!sample.destinationPackage.equals(sample.componentPackage)
                || !sample.activity.equals(sample.componentClass)) return false;
        return IntentLibrary.matchesArchivedParameters(sample, record);
    }

    private static boolean sameSource(IntentLibrary.Observation sample, Bundle record) {
        if (record == null || sample.sourcePackage.isEmpty() || IntentCapturePayload.isPendingObservation(record)
                || !sample.sourcePackage.equals(record.getString("packageName"))) return false;
        String method = record.getString("FunctionCall", "");
        boolean delivered = ("Activity.performCreate".equals(method) || "ActivityThread.deliverNewIntents".equals(method)
                || "Activity.onNewIntent".equals(method)) && !value(record.getString("from")).isEmpty();
        return sample.delivered == delivered;
    }

    private static boolean hasReadableParcel(Bundle record) {
        if (record == null || value(record.getString(IntentPayloadCodec.KEY)).isEmpty()) return false;
        try {
            Intent intent = IntentPayloadCodec.decode(record);
            ComponentName component = intent.getComponent();
            return Objects.equals(intent.getAction(), record.getString("action"))
                    && Objects.equals(intent.getDataString(), record.getString("dataString"))
                    && Objects.equals(intent.getType(), record.getString("type"))
                    && Objects.equals(intent.getPackage(), record.getString("package"))
                    && intent.getFlags() == record.getInt("flags")
                    && (component == null ? "" : component.getPackageName())
                            .equals(value(record.getString("componentPackageName")))
                    && (component == null ? "" : component.getClassName()).equals(value(record.getString("component")));
        } catch (RuntimeException | LinkageError unreadable) {
            return false;
        }
    }

    private static String value(String value) { return value == null || "null".equals(value) ? "" : value; }
}
