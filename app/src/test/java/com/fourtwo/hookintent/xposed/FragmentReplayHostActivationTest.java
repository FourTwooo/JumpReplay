package com.fourtwo.hookintent.xposed;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class FragmentReplayHostActivationTest {
    @Test public void opensSameProcessHostOnceAndWaitsForFocus() {
        OtherActivity other = Robolectric.buildActivity(OtherActivity.class).setup().get();
        RecordedHost host = Robolectric.buildActivity(RecordedHost.class).setup().get();
        String pkg = other.getPackageName();
        ShadowApplication.setProcessName(pkg);
        ComponentName component = register(other, pkg);
        var resumed = new AtomicReference<List<Activity>>(List.of(other));
        var activation = new FragmentReplayHostActivation(new Handler(Looper.getMainLooper()), resumed::get);
        var completed = new AtomicBoolean();
        var error = new AtomicReference<Exception>();
        activation.await(component.getClassName(), SystemClock.uptimeMillis() + 3000, failure -> {
            error.set(failure);
            completed.set(true);
        });

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        Intent request = Shadows.shadowOf(other).getNextStartedActivity();
        assertNotNull(request);
        assertEquals(component, request.getComponent());
        assertEquals(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT, request.getFlags());
        assertFalse(completed.get());

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        assertNull(Shadows.shadowOf(other).getNextStartedActivity());
        assertFalse(completed.get());
        resumed.set(List.of(host));
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertTrue(completed.get());
        assertNull(error.get());
    }

    @Test public void refusesToLaunchAHostInADifferentProcess() {
        OtherActivity other = Robolectric.buildActivity(OtherActivity.class).setup().get();
        String pkg = other.getPackageName();
        ShadowApplication.setProcessName(pkg);
        ComponentName component = register(other, pkg + ":different");
        var activation = new FragmentReplayHostActivation(new Handler(Looper.getMainLooper()), () -> List.of(other));
        var error = new AtomicReference<Exception>();

        activation.await(component.getClassName(), SystemClock.uptimeMillis() + 3000, error::set);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));

        assertNotNull(error.get());
        assertTrue(error.get().getCause() instanceof SecurityException);
        assertNull(Shadows.shadowOf(other).getNextStartedActivity());
    }

    @Test public void resumesAsSoonAsTheRecordedHostGetsFocus() {
        OtherActivity intermediate = Robolectric.buildActivity(OtherActivity.class).setup().get();
        RecordedHost host = Robolectric.buildActivity(RecordedHost.class).setup().get();
        var resumed = new AtomicReference<List<Activity>>(List.of(intermediate));
        var activation = new FragmentReplayHostActivation(new Handler(Looper.getMainLooper()), resumed::get);
        var completed = new AtomicBoolean();
        var error = new AtomicReference<Exception>();
        activation.await(host.getClass().getName(), SystemClock.uptimeMillis() + 3000, failure -> {
            error.set(failure);
            completed.set(true);
        });
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));
        assertFalse(completed.get());

        resumed.set(List.of(host));
        activation.foregroundChanged();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(completed.get());
        assertNull(error.get());
        assertNull(Shadows.shadowOf(intermediate).getNextStartedActivity());
    }

    private static ComponentName register(Activity app, String process) {
        ComponentName component = new ComponentName(app, RecordedHost.class);
        ActivityInfo info = new ActivityInfo();
        info.name = component.getClassName();
        info.packageName = component.getPackageName();
        info.processName = process;
        info.applicationInfo = app.getApplicationInfo();
        info.applicationInfo.uid = Process.myUid();
        Shadows.shadowOf(app.getPackageManager()).addOrUpdateActivity(info);
        return component;
    }

    public static final class OtherActivity extends Activity {
        @Override public boolean hasWindowFocus() { return true; }
    }

    public static final class RecordedHost extends Activity {
        @Override public boolean hasWindowFocus() { return true; }
    }
}
