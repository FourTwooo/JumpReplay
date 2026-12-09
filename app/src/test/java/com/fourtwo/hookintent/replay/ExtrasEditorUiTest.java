package com.fourtwo.hookintent.replay;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.IntentPayloadCodec;
import com.fourtwo.hookintent.library.FullIntentParameterDialog;
import com.fourtwo.hookintent.service.MessengerService;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.*;

/** Real UI loading/failure/cancellation; cross-process editing is exercised on-device. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33, qualifiers = "w320dp-h640dp")
@LooperMode(LooperMode.Mode.PAUSED)
public class ExtrasEditorUiTest {
    public static class Host extends AppCompatActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.Theme_HookIntent_NoActionBar);
            super.onCreate(state);
            setContentView(new FrameLayout(this));
        }
    }

    @Before public void makeEditorEndpointsUnavailable() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).declareComponentUnbindable(
                new ComponentName("com.fourtwo.hookintent", MessengerService.class.getName()));
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).declareComponentUnbindable(
                new ComponentName("com.fourtwo.hookintent", ExtrasSandboxService.class.getName()));
    }

    private static Bundle record() {
        Intent original = new Intent("example.action.OPEN");
        original.putExtra("name", "original");
        original.putExtra("count", 7);
        Bundle nested = new Bundle();
        nested.putString("inside", "child");
        original.putExtra("nested", nested);
        Bundle result = new Bundle();
        result.putString(IntentPayloadCodec.KEY, IntentPayloadCodec.encode(original));
        result.putString("packageName", "com.fourtwo.hookintent");
        result.putString("category", "Intent");
        result.putString("capture_note", "must remain unchanged");
        return result;
    }

    private static AlertDialog show(Host host, Bundle record, Consumer<Bundle> saved) {
        FullIntentParameterDialog.show(host, record, R.string.intercept_full_edit_title, R.string.extras_save, saved);
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    @Test public void unavailableEditorShowsRetryAndNeverEnablesSave() {
        AtomicReference<Bundle> saved = new AtomicReference<>();
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
            AlertDialog dialog = show(controller.get(), record(), saved::set);
            Button apply = dialog.findViewById(R.id.library_replay_send);
            TextView status = dialog.findViewById(R.id.library_replay_status);
            assertEquals(controller.get().getString(R.string.extras_loading), status.getText().toString());
            assertFalse(apply.isEnabled());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(apply.isEnabled());
            Button retry = dialog.findViewById(R.id.library_parameter_retry);
            assertEquals(View.VISIBLE, retry.getVisibility());
            assertTrue(retry.isEnabled());
            apply.performClick();
            assertNull(saved.get());
            assertTrue(dialog.isShowing());
            dialog.dismiss();
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void reconnectAndCancelDoNotPublishOrMutateOriginal() {
        Bundle original = record();
        String encoded = original.getString(IntentPayloadCodec.KEY);
        AtomicReference<Bundle> saved = new AtomicReference<>();
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
            AlertDialog dialog = show(controller.get(), original, saved::set);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            dialog.findViewById(R.id.library_parameter_retry).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(dialog.findViewById(R.id.library_replay_send).isEnabled());
            dialog.findViewById(R.id.library_replay_close).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(dialog.isShowing());
            assertNull(saved.get());
            assertEquals(encoded, original.getString(IntentPayloadCodec.KEY));
            assertEquals("original", IntentPayloadCodec.decode(original).getStringExtra("name"));
        }
    }

    @Test @Config(qualifiers = "w320dp-h640dp-night")
    public void narrowNightDialogLeavesReplayControlsVisibleOnConnectionFailure() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
            FullIntentParameterDialog.showReplay(controller.get(), record(), "Replay", true, ignored -> { }, ignored -> { });
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            View decor = dialog.getWindow().getDecorView();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            int width = controller.get().getResources().getDisplayMetrics().widthPixels;
            int height = Math.round(controller.get().getResources().getDisplayMetrics().heightPixels * 0.8f);
            decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, width, height);
            for (int id : new int[]{R.id.library_replay_title, R.id.library_replay_close,
                    R.id.library_replay_send, R.id.library_replay_copy_link, R.id.library_parameter_retry}) {
                View control = dialog.findViewById(id);
                assertEquals(View.VISIBLE, control.getVisibility());
                assertTrue(control.getMeasuredWidth() > 0);
                assertTrue(control.getMeasuredHeight() > 0);
            }
            Button retry = dialog.findViewById(R.id.library_parameter_retry);
            assertTrue("Retry text must remain visible at night", ColorUtils.calculateContrast(retry.getCurrentTextColor(),
                    ContextCompat.getColor(retry.getContext(), R.color.library_replay_workbench_surface)) > 4.5);
            dialog.dismiss();
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void destroyingActivityClosesDialogAndDiscardsPendingOpen() {
        AtomicReference<Bundle> saved = new AtomicReference<>();
        ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup();
        AlertDialog dialog = show(controller.get(), record(), saved::set);
        controller.pause().stop().destroy();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(dialog.isShowing());
        assertNull(saved.get());
    }
}
