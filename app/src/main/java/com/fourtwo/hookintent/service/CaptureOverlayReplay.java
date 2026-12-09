package com.fourtwo.hookintent.service;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.StringRes;

import com.fourtwo.hookintent.IntentIntercept;
import com.fourtwo.hookintent.MainActivity;
import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.DataConverter;
import com.fourtwo.hookintent.base.DetailPayloadStore;
import com.fourtwo.hookintent.base.IntentCapturePayload;
import com.fourtwo.hookintent.data.Constants;
import com.fourtwo.hookintent.data.ItemData;
import com.fourtwo.hookintent.data.NavigationCaptureSource;
import com.fourtwo.hookintent.library.ObservedFragmentIntent;
import com.fourtwo.hookintent.replay.IntentReplayAvailability;
import com.fourtwo.hookintent.ui.detail.CaptureFragmentEditActivity;
import com.fourtwo.hookintent.ui.detail.NavigationReplayDiagnostics;
import com.fourtwo.hookintent.utils.IntentReplay;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Opens the same capture details and parameter editors used in the main app. */
final class CaptureOverlayReplay {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Executor PREPARE = Executors.newSingleThreadExecutor();

    private CaptureOverlayReplay() { }

    static void openDetails(Context context, ItemData capture) {
        Context app = context.getApplicationContext();
        PREPARE.execute(() -> {
            try {
                String token = DetailPayloadStore.save(app, capture);
                launch(app, MainActivity.captureDetailIntent(app, token), R.string.capture_overlay_detail_error);
            } catch (RuntimeException | LinkageError error) {
                MAIN.post(() -> fail(app, R.string.capture_overlay_detail_error, error));
            }
        });
    }

    static void edit(Context context, ItemData capture) {
        Context app = context.getApplicationContext();
        PREPARE.execute(() -> {
            try {
                prepareEditor(app, capture);
            } catch (Exception | LinkageError error) {
                MAIN.post(() -> fail(app, R.string.capture_overlay_edit_error, error));
            }
        });
    }

    private static void prepareEditor(Context app, ItemData capture) throws Exception {
        Bundle record = capture.getAppBundle();
        if (record == null) throw unavailable(app);
        if (IntentCapturePayload.isPendingObservation(record)) {
            throw new IllegalArgumentException(app.getString(R.string.detail_capture_pending_observation));
        }

        String category = capture.getCategory();
        if ("Intent".equals(category)) {
            IntentReplayAvailability available = IntentReplayAvailability.inspect(capture);
            if (available.item == null) {
                throw new IllegalArgumentException(app.getString(R.string.detail_payload_metadata_only));
            }
            openEditor(app, available.item, IntentIntercept.class);
        } else if ("Scheme".equals(category)) {
            IntentReplay.fromText(record.getString("scheme_raw_url"), null, null);
            openEditor(app, capture, IntentIntercept.class);
        } else if (NavigationCaptureSource.fromRecord(category, record) != null) {
            prepareNavigationEditor(app, capture, record);
        } else {
            throw unavailable(app);
        }
    }

    private static void prepareNavigationEditor(Context app, ItemData capture, Bundle record) throws Exception {
        Bundle descriptor = record.getBundle(Constants.NAVIGATION_REPLAY);
        Bundle arguments = descriptor == null ? null : descriptor.getBundle("arguments");
        if (arguments != null) {
            openEditor(app, capture, CaptureFragmentEditActivity.class);
            return;
        }

        Intent target = ObservedFragmentIntent.lookup(app, record);
        if (target == null) throw new IllegalStateException(NavigationReplayDiagnostics.summary(app, record));
        String uri = target.toUri(Intent.URI_INTENT_SCHEME);
        Bundle draft = DataConverter.convertIntentToBundle(target);
        draft.putString("uri", uri);
        ItemData nativeReplay = new ItemData(capture.getIcon(), capture.getAppName(), capture.getItem_from(),
                capture.getItem_data(), capture.getTimestamp(), capture.getDataSize(), draft,
                "Intent", capture.getStackTrace(), uri);
        nativeReplay.setCaptureId(capture.getCaptureId());
        openEditor(app, nativeReplay, IntentIntercept.class);
    }

    private static void openEditor(Context app, ItemData capture, Class<?> editor) {
        String token = DetailPayloadStore.save(app, capture);
        Intent launch = new Intent(app, editor).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(DetailPayloadStore.EXTRA_TOKEN, token);
        launch(app, launch, R.string.capture_overlay_edit_error);
    }

    private static void launch(Context app, Intent request, @StringRes int errorLabel) {
        MAIN.post(() -> {
            try {
                app.startActivity(request);
            } catch (RuntimeException error) {
                fail(app, errorLabel, error);
            }
        });
    }

    private static IllegalArgumentException unavailable(Context app) {
        return new IllegalArgumentException(app.getString(R.string.capture_overlay_replay_unavailable));
    }

    private static void fail(Context app, @StringRes int label, Throwable error) {
        String reason = error.getMessage();
        if (reason == null || reason.isEmpty()) reason = error.getClass().getSimpleName();
        Toast.makeText(app, app.getString(label, reason), Toast.LENGTH_LONG).show();
    }
}
