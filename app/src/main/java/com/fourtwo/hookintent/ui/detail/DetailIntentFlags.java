package com.fourtwo.hookintent.ui.detail;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.Nullable;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.IntentCapturePayload;
import com.fourtwo.hookintent.utils.AppDialogs;

import java.util.Locale;

/** Describes the recorded bitmask without changing what the detail row displays or copies. */
final class DetailIntentFlags {
    // Public Intent flags in bit order. Activity and receiver flags share the upper bits.
    private static final String[] COMMON_NAMES = {
            "FLAG_GRANT_READ_URI_PERMISSION",
            "FLAG_GRANT_WRITE_URI_PERMISSION",
            "FLAG_FROM_BACKGROUND",
            "FLAG_DEBUG_LOG_RESOLUTION",
            "FLAG_EXCLUDE_STOPPED_PACKAGES",
            "FLAG_INCLUDE_STOPPED_PACKAGES",
            "FLAG_GRANT_PERSISTABLE_URI_PERMISSION",
            "FLAG_GRANT_PREFIX_URI_PERMISSION",
            "FLAG_DIRECT_BOOT_AUTO"
    };
    private static final String[] ACTIVITY_NAMES = {
            "FLAG_ACTIVITY_REQUIRE_DEFAULT",
            "FLAG_ACTIVITY_REQUIRE_NON_BROWSER",
            "FLAG_ACTIVITY_MATCH_EXTERNAL",
            "FLAG_ACTIVITY_LAUNCH_ADJACENT",
            "FLAG_ACTIVITY_RETAIN_IN_RECENTS",
            "FLAG_ACTIVITY_TASK_ON_HOME",
            "FLAG_ACTIVITY_CLEAR_TASK",
            "FLAG_ACTIVITY_NO_ANIMATION",
            "FLAG_ACTIVITY_REORDER_TO_FRONT",
            "FLAG_ACTIVITY_NO_USER_ACTION",
            "FLAG_ACTIVITY_NEW_DOCUMENT",
            "FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY",
            "FLAG_ACTIVITY_RESET_TASK_IF_NEEDED",
            "FLAG_ACTIVITY_BROUGHT_TO_FRONT",
            "FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS",
            "FLAG_ACTIVITY_PREVIOUS_IS_TOP",
            "FLAG_ACTIVITY_FORWARD_RESULT",
            "FLAG_ACTIVITY_CLEAR_TOP",
            "FLAG_ACTIVITY_MULTIPLE_TASK",
            "FLAG_ACTIVITY_NEW_TASK",
            "FLAG_ACTIVITY_SINGLE_TOP",
            "FLAG_ACTIVITY_NO_HISTORY"
    };

    private final int bits;
    private final boolean activity;

    private DetailIntentFlags(int bits, boolean activity) {
        this.bits = bits;
        this.activity = activity;
    }

    @Nullable
    static DetailIntentFlags from(String category, Bundle record) {
        if (!"Intent".equals(category)) return null;
        Integer bits = readBits(record.get("flags"));
        return bits == null ? null : new DetailIntentFlags(bits, isActivityCapture(record));
    }

    void show(Context context) {
        AppDialogs.builder(context)
                .setTitle(R.string.detail_intent_flags_title)
                .setMessage(describe(context))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    String describe(Context context) {
        StringBuilder message = new StringBuilder(hex(bits)).append("\n\n");
        if (bits == 0) {
            return message.append(context.getString(R.string.detail_intent_flags_empty)).toString();
        }

        int unknown = appendFlags(message, bits, 0, COMMON_NAMES);
        if (activity) unknown = appendFlags(message, unknown, 9, ACTIVITY_NAMES);
        if (unknown != 0) {
            message.append(context.getString(R.string.detail_intent_flags_unknown, hex(unknown)));
        } else {
            message.setLength(message.length() - 1);
        }
        return message.toString();
    }

    private static int appendFlags(StringBuilder message, int remaining, int firstBit, String[] names) {
        for (int index = 0; index < names.length; index++) {
            int bit = 1 << (firstBit + index);
            if ((remaining & bit) != 0) {
                message.append(names[index]).append('\n');
                remaining &= ~bit;
            }
        }
        return remaining;
    }

    private static String hex(int value) {
        return String.format(Locale.ROOT, "0x%08X", value);
    }

    private static boolean isActivityCapture(Bundle record) {
        if (IntentCapturePayload.isPendingObservation(record)
                || IntentCapturePayload.DELIVERED.equals(record.getString(IntentCapturePayload.STAGE))) return true;

        // Explicit hook names also identify Activity records saved before capture stages existed.
        switch (record.getString("FunctionCall", "")) {
            case "Instrumentation.execStartActivity":
            case "Instrumentation.execStartActivitiesAsUser":
            case "Instrumentation.execStartActivityAsCaller":
            case "Instrumentation.execStartActivityFromAppTask":
            case "ContextImpl.startActivityAsUser":
            case "Activity.startActivityIfNeeded":
            case "Activity.startNextMatchingActivity":
            case "Activity.performCreate":
            case "ActivityThread.deliverNewIntents":
            case "Activity.onNewIntent":
            case "Activity.startActivity":
            case "Activity.startActivityForResult":
            case "ContextWrapper.startActivity":
            case "Activity.onResume":
                return true;
            default:
                return false;
        }
    }

    @Nullable
    private static Integer readBits(Object value) {
        long raw;
        if (value instanceof Integer || value instanceof Long) {
            raw = ((Number) value).longValue();
        } else if (value instanceof String) {
            String text = ((String) value).trim();
            try {
                // Legacy archives can store flags as either decimal or hexadecimal text.
                raw = text.regionMatches(true, 0, "0x", 0, 2)
                        ? Long.parseLong(text.substring(2), 16)
                        : Long.parseLong(text);
            } catch (NumberFormatException invalid) {
                return null;
            }
        } else {
            return null;
        }
        return raw >= Integer.MIN_VALUE && raw <= 0xffffffffL ? (int) raw : null;
    }
}
