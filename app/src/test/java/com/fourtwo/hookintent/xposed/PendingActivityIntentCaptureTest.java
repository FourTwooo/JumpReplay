package com.fourtwo.hookintent.xposed;

import android.app.Activity;
import android.app.Application;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Build;
import android.os.Bundle;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {24, 30, 33})
public class PendingActivityIntentCaptureTest {
    private final Map<Method, XC_MethodHook> hooks = new LinkedHashMap<>();
    private final List<Capture> captures = new ArrayList<>();
    private boolean enabled = true;
    private PendingActivityIntentCapture engine;

    @Before public void setUp() {
        RecordXposedBridge.clearHookedRecords();
        RecordXposedBridge.isHostApp = false;
        engine = new PendingActivityIntentCapture(() -> enabled,
                (intent, function, from, observation) -> captures.add(new Capture(intent, observation)), hooks::put);
    }

    @Test public void recordsOnlySuccessfulActivityFactoryResultsAndKeepsArrayOrder() throws Exception {
        install();
        assertTrue(hooks.keySet().stream().noneMatch(method -> method.getName().equals("getBroadcast")
                || method.getName().equals("getService")));
        Context context = RuntimeEnvironment.getApplication();
        Intent first = new Intent("first").putExtra("marker", 5);
        Intent second = new Intent("second");
        Intent[] stack = {first, second};
        int flags = PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivities(context, 1, stack, flags);
        Method outer = method(PendingIntent.class, "getActivities", 4);
        Method inner = method(PendingIntent.class, "getActivities", 5);
        XC_MethodHook.MethodHookParam outerCall = before(outer, null, context, 1, stack, flags);
        XC_MethodHook.MethodHookParam innerCall = before(inner, null, context, 1, stack, flags, null);
        after(innerCall, pending);
        assertTrue(captures.isEmpty());
        after(outerCall, pending);
        assertEquals(2, captures.size());
        assertEquals("pending_created", captures.get(0).stage());
        assertEquals("observed_base", captures.get(0).payload());
        assertEquals(context.getPackageName(), captures.get(0).observation.getString("pending_creator_package"));
        assertEquals(0, captures.get(0).observation.getInt("pending_index"));
        assertEquals(1, captures.get(1).observation.getInt("pending_index"));
        assertEquals(2, captures.get(1).observation.getInt("pending_count"));
        assertNotSame(first, captures.get(0).intent);
        assertEquals(5, captures.get(0).intent.getIntExtra("marker", 0));
        assertEquals("second", captures.get(1).intent.getAction());

        after(before(outer, null, context, 1, stack, flags), null);
        afterFailure(before(outer, null, context, 1, stack, flags), new IllegalArgumentException());
        assertEquals(2, captures.size());
    }

    @Test public void lookupClassifiesKnownTokenWithoutRecordingAnActivityCreation() throws Exception {
        install();
        Context context = RuntimeEnvironment.getApplication();
        Intent base = new Intent(context, Activity.class);
        int flags = PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivity(context, 2, base, flags);
        Method getActivity = method(PendingIntent.class, "getActivity", 4);
        after(before(getActivity, null, context, 2, base, flags | PendingIntent.FLAG_NO_CREATE), pending);
        assertTrue(captures.isEmpty());

        Method contextSend = method(Class.forName("android.app.ContextImpl"), "startIntentSender", 6);
        after(before(contextSend, context, pending.getIntentSender(), new Intent("ignored"), 0, 0, 0, null), null);
        assertEquals(1, captures.size());
        assertEquals("pending_triggered", captures.get(0).stage());
        assertEquals("none", captures.get(0).payload());
        assertNull(captures.get(0).intent);
    }

    @Test public void sendsRecordOnlySuccessfulKnownActivityTokensAndSeparateFillIn() throws Exception {
        install();
        Context context = RuntimeEnvironment.getApplication();
        Intent base = new Intent(context, Activity.class).putExtra("base", 1);
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0;
        PendingIntent pending = PendingIntent.getActivity(context, 3, base, flags);
        PendingIntent broadcast = PendingIntent.getBroadcast(context, 4, new Intent("broadcast"), PendingIntent.FLAG_IMMUTABLE);
        Method getActivity = method(PendingIntent.class, "getActivity", 4);
        after(before(getActivity, null, context, 3, base, flags), pending);
        captures.clear();

        Method send = method(PendingIntent.class, "send", 3);
        Method innerSend = method(PendingIntent.class, "send", 7);
        Intent fillIn = new Intent("fill-in").putExtra("value", 3);
        XC_MethodHook.MethodHookParam outerCall = before(send, pending, context, 0, fillIn);
        XC_MethodHook.MethodHookParam innerCall = before(innerSend, pending, context, 0, fillIn, null, null, null, null);
        after(innerCall, null);
        assertTrue(captures.isEmpty());
        after(outerCall, null);
        assertEquals(1, captures.size());
        Capture captured = captures.get(0);
        assertEquals("pending_triggered", captured.stage());
        assertEquals("fill_in", captured.payload());
        assertNotSame(fillIn, captured.intent);
        assertEquals(3, captured.intent.getIntExtra("value", 0));
        assertFalse(captured.intent.hasExtra("base"));

        after(before(send, broadcast, context, 0, fillIn), null);
        for (Method candidate : hooks.keySet()) {
            if (candidate.getName().equals("sendAndReturnResult")) {
                after(before(candidate, pending, context, 0, fillIn, null, null, null, null), -1);
            }
        }
        afterFailure(before(send, pending, context, 0, fillIn), new PendingIntent.CanceledException());
        Method sender = method(IntentSender.class, "sendIntent", 5);
        after(before(sender, broadcast.getIntentSender(), context, 0, fillIn, null, null), null);
        assertEquals(1, captures.size());

        after(before(sender, pending.getIntentSender(), context, 0, fillIn, null, null), null);
        assertEquals(2, captures.size());
        enabled = false;
        after(before(send, pending, context, 0, fillIn), null);
        assertEquals(2, captures.size());
    }

    @Test public void onlyApi31AndLaterClassifiesAnUnobservedPendingIntentDirectly() throws Exception {
        install();
        Context context = RuntimeEnvironment.getApplication();
        PendingIntent unknown = PendingIntent.getActivity(context, 5, new Intent(context, Activity.class), PendingIntent.FLAG_IMMUTABLE);
        Method activitySend = method(Activity.class, "startIntentSenderForResult", 6);
        after(before(activitySend, new Activity(), unknown.getIntentSender(), 1, null, 0, 0, 0), null);
        assertTrue(captures.isEmpty());

        Method send = method(PendingIntent.class, "send", 0);
        after(before(send, unknown), null);
        assertEquals(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? 1 : 0, captures.size());
        if (!captures.isEmpty()) assertEquals("none", captures.get(0).payload());
    }

    @Test public void tokenCreatedWhilePausedCanBeClassifiedAfterCaptureResumes() throws Exception {
        install();
        enabled = false;
        Context context = RuntimeEnvironment.getApplication();
        Intent base = new Intent(context, Activity.class).putExtra("private", "paused");
        int flags = PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivity(context, 6, base, flags);
        Method getActivity = method(PendingIntent.class, "getActivity", 4);
        after(before(getActivity, null, context, 6, base, flags), pending);
        Method activitySend = method(Activity.class, "startIntentSenderForResult", 6);
        after(before(activitySend, new Activity(), pending.getIntentSender(), 1, null, 0, 0, 0), null);
        assertTrue(captures.isEmpty());

        enabled = true;
        after(before(activitySend, new Activity(), pending.getIntentSender(), 1, null, 0, 0, 0), null);
        assertEquals(1, captures.size());
        assertEquals("pending_triggered", captures.get(0).stage());
        assertNull(captures.get(0).intent);
    }

    @Test public void hostRegistersSettingsWithoutInstallingHooks() {
        RecordXposedBridge.isHostApp = true;
        install();
        assertTrue(hooks.isEmpty());
        assertTrue(RecordXposedBridge.getHookedRecords().stream().anyMatch(record ->
                PendingIntent.class.getName().equals(record.get("className")) && "getActivities".equals(record.get("methodName"))));
    }

    private void install() {
        engine.install(getClass().getClassLoader());
    }

    private Method method(Class<?> owner, String name, int argumentCount) {
        return hooks.keySet().stream().filter(method -> method.getDeclaringClass() == owner
                && method.getName().equals(name) && method.getParameterCount() == argumentCount)
                .findFirst().orElseThrow(AssertionError::new);
    }

    private XC_MethodHook.MethodHookParam before(Method method, Object receiver, Object... args) throws Exception {
        XC_MethodHook.MethodHookParam params = new XC_MethodHook.MethodHookParam();
        params.method = method;
        params.thisObject = receiver;
        params.args = args;
        invokeHook("beforeHookedMethod", params);
        return params;
    }

    private void after(XC_MethodHook.MethodHookParam params, Object result) throws Exception {
        params.setResult(result);
        invokeHook("afterHookedMethod", params);
    }

    private void afterFailure(XC_MethodHook.MethodHookParam params, Throwable failure) throws Exception {
        params.setThrowable(failure);
        invokeHook("afterHookedMethod", params);
    }

    private void invokeHook(String name, XC_MethodHook.MethodHookParam params) throws Exception {
        Method callback = XC_MethodHook.class.getDeclaredMethod(name, XC_MethodHook.MethodHookParam.class);
        callback.setAccessible(true);
        callback.invoke(hooks.get(params.method), params);
    }

    private static final class Capture {
        final Intent intent;
        final Bundle observation;

        Capture(Intent intent, Bundle observation) {
            this.intent = intent;
            this.observation = observation;
        }

        String stage() { return observation.getString("intent_capture_stage"); }
        String payload() { return observation.getString("pending_payload"); }
    }
}
