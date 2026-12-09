package com.fourtwo.hookintent.ui.detail;

import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.DetailPayloadStore;
import com.fourtwo.hookintent.data.Constants;
import com.fourtwo.hookintent.data.ItemData;
import com.fourtwo.hookintent.data.NavigationCaptureSource;
import com.fourtwo.hookintent.replay.NavigationReplayTransport;
import com.fourtwo.hookintent.replay.ReplayFeedback;

/** Private window for editing a Fragment capture from the monitor. */
public final class CaptureFragmentEditActivity extends AppCompatActivity {
    private boolean submitted;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null && state.getBoolean("submitted")) {
            finish();
            return;
        }

        try {
            ItemData capture = DetailPayloadStore.load(this, getIntent().getStringExtra(DetailPayloadStore.EXTRA_TOKEN));
            Bundle record = capture.getAppBundle();
            Bundle descriptor = NavigationCaptureSource.fromRecord(capture.getCategory(), record) == null
                    ? null : record.getBundle(Constants.NAVIGATION_REPLAY);
            if (descriptor == null || descriptor.getBundle("arguments") == null) {
                throw new IllegalArgumentException(getString(R.string.capture_overlay_replay_unavailable));
            }
            NavigationReplayDialogs.editArguments(this, descriptor, R.string.navigation_replay_start,
                    R.string.navigation_replay_error, arguments -> replay(capture, descriptor, arguments), () -> {
                        if (!submitted && !isChangingConfigurations()) finish();
                    });
        } catch (RuntimeException error) {
            Toast.makeText(this, getString(R.string.capture_overlay_edit_error, error.getMessage()), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void replay(ItemData capture, Bundle descriptor, Bundle arguments) {
        submitted = true;
        ReplayFeedback.Attempt attempt = ReplayFeedback.begin(this);
        NavigationReplayTransport.launchRecorded(this, capture.getAppBundle(), descriptor, arguments, () -> {
            attempt.sent();
            finish();
        }, error -> {
            if (error == null) attempt.confirmed();
            else attempt.failed(error);
            attempt.announce();
            if (!isFinishing() && !isDestroyed()) finish();
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("submitted", submitted);
    }
}
