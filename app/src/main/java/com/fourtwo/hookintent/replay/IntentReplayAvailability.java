package com.fourtwo.hookintent.replay;

import android.content.Intent;
import android.os.Bundle;

import com.fourtwo.hookintent.base.IntentCapturePayload;
import com.fourtwo.hookintent.base.IntentPayloadCodec;
import com.fourtwo.hookintent.data.ItemData;

import java.net.URISyntaxException;
import java.util.Objects;

/** Checks which parts of a captured Intent can still be used for sending or editing. */
public final class IntentReplayAvailability {
    public final ItemData item;
    public final String uri;
    public final boolean parcel, badParcel, lossyUri, openWithoutEditing;
    private IntentReplayAvailability(ItemData item, String uri, boolean parcel, boolean badParcel,
            boolean lossyUri, boolean openWithoutEditing) {
        this.item = item;
        this.uri = uri;
        this.parcel = parcel;
        this.badParcel = badParcel;
        this.lossyUri = lossyUri;
        this.openWithoutEditing = openWithoutEditing;
    }

    public static IntentReplayAvailability inspect(ItemData capture) {
        Bundle record = capture.getAppBundle();
        String raw = present(record.getString("uri"));
        String uri = raw;
        Intent uriTarget = parseUri(uri);
        if (uriTarget == null && !Objects.equals(uri, capture.getUri())) {
            uri = present(capture.getUri());
            uriTarget = parseUri(uri);
        }
        if (uriTarget == null) uri = null;
        String encoded = present(record.getString(IntentPayloadCodec.KEY));
        Intent parcelTarget = null;
        if (encoded != null) {
            Bundle parcelRecord = new Bundle();
            parcelRecord.putString(IntentPayloadCodec.KEY, encoded);
            try {
                parcelTarget = IntentPayloadCodec.decode(parcelRecord);
            } catch (RuntimeException | LinkageError ignored) {
                // A damaged Parcel can still have a usable URI fallback.
            }
        }

        boolean parcel = parcelTarget != null;
        ItemData item = null;
        if (parcel || uri != null) {
            if ((parcel || !record.containsKey(IntentPayloadCodec.KEY))
                    && Objects.equals(uri, record.getString("uri"))
                    && Objects.equals(uri == null ? "" : uri, capture.getUri())) {
                item = capture;
            } else {
                Bundle draft = new Bundle(record);
                if (!parcel) draft.remove(IntentPayloadCodec.KEY);
                draft.putString("uri", uri);
                item = new ItemData(capture.getIcon(), capture.getAppName(), capture.getItem_from(),
                        capture.getItem_data(), capture.getTimestamp(), capture.getDataSize(), draft,
                        "Intent", capture.getStackTrace(), uri);
                item.setCaptureId(capture.getCaptureId());
            }
        }
        boolean openWithoutEditing = parcel && (uri == null
                || present(record.getString(IntentCapturePayload.URI_ERROR)) != null);
        return new IntentReplayAvailability(item, uri, parcel, encoded != null && !parcel,
                record.getBoolean(IntentCapturePayload.URI_LOSSY, false), openWithoutEditing);
    }

    private static String present(String value) {
        return value == null || value.trim().isEmpty() || "null".equals(value) ? null : value;
    }

    private static Intent parseUri(String uri) {
        if (uri == null) return null;
        try {
            return Intent.parseUri(uri, Intent.URI_INTENT_SCHEME);
        } catch (URISyntaxException | RuntimeException ignored) {
            return null;
        }
    }
}
