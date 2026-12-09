package com.fourtwo.hookintent.xposed;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Build;
import android.os.Bundle;
import android.util.LruCache;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Observes app-side Activity pending requests without retaining or sending their payloads. */
public final class PendingActivityIntentCapture {
    public interface Sink {
        void capture(Intent snapshot, String function, String from, Bundle observation);
    }

    interface Installer {
        void install(Method method, XC_MethodHook hook);
    }

    private static final String CATEGORY = "Intent";
    private static final String STAGE = "intent_capture_stage";
    private static final String PAYLOAD = "pending_payload";
    private static final String FACTORY_INPUT = "jumpReplayPendingActivityFactoryInput";
    private static final String SEND_TOKEN = "jumpReplayPendingActivitySendToken";
    private static final int MAX_TOKENS = 256;

    private final BooleanSupplier enabled;
    private final Sink sink;
    private final Installer installer;
    private final LruCache<IntentSender, Token> activityTokens = new LruCache<>(MAX_TOKENS);
    private final ThreadLocal<Set<Object>> creating = new ThreadLocal<>();
    private final ThreadLocal<Set<IntentSender>> sending = new ThreadLocal<>();
    private final AtomicBoolean errorLogged = new AtomicBoolean();

    public PendingActivityIntentCapture(BooleanSupplier enabled, Sink sink) {
        this(enabled, sink, (method, hook) -> XposedBridge.hookMethod(method, hook));
    }

    PendingActivityIntentCapture(BooleanSupplier enabled, Sink sink, Installer installer) {
        this.enabled = enabled;
        this.sink = sink;
        this.installer = installer;
    }

    public void install(ClassLoader loader) {
        boolean defaultOpen = RecordXposedBridge.getOpenStatus(Activity.class.getName(), "ALL", "startActivity", CATEGORY)
                || RecordXposedBridge.getOpenStatus(Activity.class.getName(), "ALL", "startActivityForResult", CATEGORY)
                || RecordXposedBridge.getOpenStatus("android.content.ContextWrapper", "ALL", "startActivity", CATEGORY);
        XC_MethodHook factory = factory();
        installFamily(PendingIntent.class, "getActivity", defaultOpen, factory, "getActivity", "getActivityAsUser");
        installFamily(PendingIntent.class, "getActivities", defaultOpen, factory, "getActivities", "getActivitiesAsUser");

        installFamily(PendingIntent.class, "send", defaultOpen, trigger("PendingIntent.send"), "send", "sendAndReturnResult");
        installFamily(IntentSender.class, "sendIntent", defaultOpen, trigger("IntentSender.sendIntent"), "sendIntent");
        installFamily(Activity.class, "startIntentSenderForResult", defaultOpen, trigger("Activity.startIntentSenderForResult"),
                "startIntentSenderForResult", "startIntentSenderForResultInner", "startIntentSenderFromChild");
        Class<?> context = XposedHelpers.findClassIfExists("android.app.ContextImpl", loader);
        if (context != null) {
            installFamily(context, "startIntentSender", defaultOpen, trigger("ContextImpl.startIntentSender"), "startIntentSender");
        }
    }

    private void installFamily(Class<?> owner, String setting, boolean defaultOpen, XC_MethodHook hook, String... names) {
        if (!RecordXposedBridge.recordHook(CATEGORY, owner.getName(), setting, defaultOpen) || RecordXposedBridge.isHostApp) return;
        try {
            for (Method method : owner.getDeclaredMethods()) {
                for (String name : names) {
                    if (!method.getName().equals(name)) continue;
                    try { installer.install(method, hook); }
                    catch (RuntimeException | LinkageError failure) { report(failure); }
                    break;
                }
            }
        } catch (RuntimeException | LinkageError failure) { report(failure); }
    }

    private XC_MethodHook factory() {
        return new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args.length < 4) return;
                Object input = param.args[2];
                if (!(input instanceof Intent) && !(input instanceof Intent[])) return;
                Set<Object> active = creating.get();
                if (active == null) {
                    active = Collections.newSetFromMap(new IdentityHashMap<>());
                    creating.set(active);
                }
                if (active.add(input)) param.setObjectExtra(FACTORY_INPUT, new FactoryCall(input, enabled.getAsBoolean()));
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                FactoryCall call = (FactoryCall) param.getObjectExtra(FACTORY_INPUT);
                if (call == null) return;
                Set<Object> active = creating.get();
                active.remove(call.input);
                if (active.isEmpty()) creating.remove();
                if (param.hasThrowable() || !(param.getResult() instanceof PendingIntent)) return;
                try {
                    PendingIntent pending = (PendingIntent) param.getResult();
                    Context context = (Context) param.args[0];
                    int flags = (int) param.args[3];
                    String creator = context.getPackageName();
                    // Keep identity and mutability so a later capture can classify this token.
                    activityTokens.put(pending.getIntentSender(), new Token(creator, (flags & PendingIntent.FLAG_IMMUTABLE) != 0));
                    if (!call.capturing || !enabled.getAsBoolean() || (flags & PendingIntent.FLAG_NO_CREATE) != 0) return;
                    Intent[] intents = call.input instanceof Intent[] ? (Intent[]) call.input : new Intent[]{(Intent) call.input};
                    String function = "PendingIntent." + param.method.getName();
                    for (int index = 0; index < intents.length; index++) {
                        if (intents[index] == null) continue;
                        // A factory can also return a matching token. These are the observed inputs.
                        Bundle observation = observation("pending_created", "observed_base", creator);
                        observation.putInt("pending_index", index);
                        observation.putInt("pending_count", intents.length);
                        sink.capture(new Intent(intents[index]), function, context.getClass().getName(), observation);
                    }
                } catch (RuntimeException | LinkageError failure) { report(failure); }
            }
        };
    }

    private XC_MethodHook trigger(String function) {
        return new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!enabled.getAsBoolean()) return;
                try {
                    IntentSender sender = sender(param);
                    if (sender == null) return;
                    Set<IntentSender> active = sending.get();
                    if (active == null) {
                        active = new HashSet<>();
                        sending.set(active);
                    }
                    if (active.add(sender)) param.setObjectExtra(SEND_TOKEN, sender);
                } catch (RuntimeException | LinkageError failure) { report(failure); }
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                IntentSender sender = (IntentSender) param.getObjectExtra(SEND_TOKEN);
                if (sender == null) return;
                Set<IntentSender> active = sending.get();
                active.remove(sender);
                if (active.isEmpty()) sending.remove();
                if (!enabled.getAsBoolean() || param.hasThrowable()) return;
                Object result = param.getResult();
                if (result instanceof Integer && (Integer) result < 0) return;
                try {
                    Token token = activityTokens.get(sender);
                    if (token == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && param.thisObject instanceof PendingIntent) {
                        PendingIntent pending = (PendingIntent) param.thisObject;
                        if (pending.isActivity()) {
                            token = new Token(pending.getCreatorPackage(), pending.isImmutable());
                            activityTokens.put(sender, token);
                        }
                    }
                    if (token == null) return;

                    Intent fillIn = null;
                    Context context = param.thisObject instanceof Context ? (Context) param.thisObject : null;
                    for (Object arg : param.args) {
                        if (arg instanceof Context && context == null) context = (Context) arg;
                        if (arg instanceof Intent && !token.immutable) fillIn = new Intent((Intent) arg);
                    }
                    String from = context == null ? null : context.getClass().getName();
                    sink.capture(fillIn, function, from,
                            observation("pending_triggered", fillIn == null ? "none" : "fill_in", token.creator));
                } catch (RuntimeException | LinkageError failure) { report(failure); }
            }
        };
    }

    private static IntentSender sender(XC_MethodHook.MethodHookParam param) {
        Object receiver = param.thisObject;
        if (receiver instanceof PendingIntent) return ((PendingIntent) receiver).getIntentSender();
        if (receiver instanceof IntentSender) return (IntentSender) receiver;
        for (Object arg : param.args) if (arg instanceof IntentSender) return (IntentSender) arg;
        return null;
    }

    private static Bundle observation(String stage, String payload, String creator) {
        Bundle bundle = new Bundle();
        bundle.putString(STAGE, stage);
        bundle.putString(PAYLOAD, payload);
        if (creator != null) bundle.putString("pending_creator_package", creator);
        return bundle;
    }

    private void report(Throwable failure) {
        if (errorLogged.compareAndSet(false, true)) {
            XposedBridge.log("JumpReplay activity PendingIntent capture: " + failure.getClass().getSimpleName());
        }
    }

    private static final class Token {
        final String creator;
        final boolean immutable;

        Token(String creator, boolean immutable) {
            this.creator = creator;
            this.immutable = immutable;
        }
    }

    private static final class FactoryCall {
        final Object input;
        final boolean capturing;

        FactoryCall(Object input, boolean capturing) {
            this.input = input;
            this.capturing = capturing;
        }
    }
}
