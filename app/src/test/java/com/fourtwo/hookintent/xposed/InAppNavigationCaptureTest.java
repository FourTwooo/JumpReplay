package com.fourtwo.hookintent.xposed;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.Window;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowWindow;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
@LooperMode(LooperMode.Mode.PAUSED)
public class InAppNavigationCaptureTest {
    private final AtomicBoolean checkedCaptureConfig = new AtomicBoolean();
    private Activity activity;
    private InAppNavigationCapture capture;

    @Before public void createActivityWithoutDecor() throws ClassNotFoundException {
        LateContentActivity host = Robolectric.buildActivity(LateContentActivity.class).create().get();
        host.setTheme(android.R.style.Theme_Material);
        // The Activity controller may already have decorated the original window.
        host.unconfiguredWindow = ShadowWindow.create(host);
        host.unconfiguredWindow.setCallback(host);
        activity = host;
        capture = new InAppNavigationCapture(source -> {
            checkedCaptureConfig.set(true);
            return false;
        }, () -> false, (owner, destination, source, arguments, descriptor, diagnostics, entry) -> {});
        assertNull(activity.getWindow().peekDecorView());
    }

    @Test public void resumeLeavesWindowFeaturesAvailableUntilTheActivityCreatesDecor() {
        Window window = activity.getWindow();
        capture.onActivityResumed(activity);

        assertNull(window.peekDecorView());
        assertTrue(activity.requestWindowFeature(Window.FEATURE_NO_TITLE));
        activity.setContentView(new View(activity));
        assertNotNull(window.peekDecorView());
        assertFalse(window.hasFeature(Window.FEATURE_ACTION_BAR));

        Shadows.shadowOf(Looper.getMainLooper()).idle();
        checkedCaptureConfig.set(false);
        capture.onCaptureStateChanged();
        assertTrue(checkedCaptureConfig.get());
    }

    @Test public void pauseCancelsDeferredWatchBeforeDecorBecomesAvailable() {
        capture.onActivityResumed(activity);
        capture.onActivityPaused(activity);
        activity.setContentView(new View(activity));
        assertNotNull(activity.getWindow().peekDecorView());

        checkedCaptureConfig.set(false);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        capture.onCaptureStateChanged();
        assertFalse(checkedCaptureConfig.get());
    }

    public static final class LateContentActivity extends Activity {
        private Window unconfiguredWindow;

        @Override public Window getWindow() {
            return unconfiguredWindow == null ? super.getWindow() : unconfiguredWindow;
        }
    }
}
