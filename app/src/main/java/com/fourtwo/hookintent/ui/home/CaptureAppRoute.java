package com.fourtwo.hookintent.ui.home;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;

import com.fourtwo.hookintent.IntentIntercept;
import com.fourtwo.hookintent.base.IntentCapturePayload;
import com.fourtwo.hookintent.data.ItemData;

import java.net.URISyntaxException;
import java.util.List;

/** The caller and requested handler recorded or resolved for a captured link. */
final class CaptureAppRoute {
    final Drawable callerIcon;
    final Drawable targetIcon;
    final CharSequence callerName;
    final CharSequence targetName;

    private CaptureAppRoute(PackageManager manager, ApplicationInfo caller, ApplicationInfo target) {
        callerIcon = manager.getApplicationIcon(caller);
        targetIcon = manager.getApplicationIcon(target);
        callerName = manager.getApplicationLabel(caller);
        targetName = manager.getApplicationLabel(target);
    }

    static CaptureAppRoute resolve(PackageManager manager, ItemData item) {
        Bundle record = item.getAppBundle();
        if (record == null) return null;
        try {
            String caller = known(record.getString("packageName"));
            if (caller == null) return null;
            String target = targetPackage(manager, item, record);
            if (target == null || caller.equals(target)) return null;
            return new CaptureAppRoute(manager, manager.getApplicationInfo(caller, 0),
                    manager.getApplicationInfo(target, 0));
        } catch (PackageManager.NameNotFoundException | RuntimeException | URISyntaxException unavailable) {
            return null;
        }
    }

    private static String targetPackage(PackageManager manager, ItemData item, Bundle record)
            throws URISyntaxException {
        String category = item.getCategory();
        if ("Scheme".equals(category)) {
            String raw = known(record.getString("scheme_raw_url"));
            if (raw == null) return null;
            Intent link = raw.startsWith("intent:") || raw.startsWith("#Intent;")
                    ? parseIntentUri(raw) : new Intent(Intent.ACTION_VIEW, Uri.parse(raw));
            return lookup(manager, link);
        }
        if (!"Intent".equals(category) || IntentCapturePayload.isPendingObservation(record)
                || isIncoming(record)) return null;
        String component = known(record.getString("componentPackageName"));
        if (component != null) return component;
        String legacy = known(record.getString("componentClassName"));
        ComponentName explicit = legacy == null ? null : ComponentName.unflattenFromString(legacy);
        if (explicit != null) return explicit.getPackageName();
        String restricted = known(record.getString("package"));
        if (restricted != null) return restricted;
        String raw = known(item.getUri());
        if (raw == null) raw = known(record.getString("uri"));
        return raw == null ? null : lookup(manager, parseIntentUri(raw));
    }

    private static Intent parseIntentUri(String raw) throws URISyntaxException {
        return Intent.parseUri(raw.startsWith("#Intent;") ? "intent:" + raw : raw, Intent.URI_INTENT_SCHEME);
    }

    private static boolean isIncoming(Bundle record) {
        if (IntentCapturePayload.DELIVERED.equals(record.getString(IntentCapturePayload.STAGE))) return true;
        String method = record.getString("FunctionCall", "");
        return method.equals("Activity.performCreate") || method.equals("Activity.onResume")
                || method.equals("ActivityThread.deliverNewIntents") || method.equals("Activity.onNewIntent");
    }

    private static String lookup(PackageManager manager, Intent intent) {
        ComponentName component = intent.getComponent();
        if (component != null) return component.getPackageName();
        if (intent.getPackage() != null) return intent.getPackage();
        // PackageManager selects a handler by selector, action, type and data. Drop display extras.
        Intent selected = intent.getSelector() == null ? intent : intent.getSelector();
        return uniqueTargetPackage(manager.queryIntentActivities(selected.cloneFilter(), PackageManager.MATCH_DEFAULT_ONLY));
    }

    static String uniqueTargetPackage(List<ResolveInfo> matches) {
        String target = null;
        for (ResolveInfo match : matches) {
            ActivityInfo activity = match.activityInfo;
            if (activity == null) continue;
            // Our system hook adds a filter for the synthetic intercept option even when it was not requested.
            if (match.filter != null && IntentIntercept.class.getName().equals(activity.name)) continue;
            String name = activity.packageName;
            if (name == null) continue;
            if (target != null && !target.equals(name)) return null;
            target = name;
        }
        return target;
    }

    private static String known(String value) {
        return value == null || value.isEmpty() || "null".equals(value) ? null : value;
    }
}
