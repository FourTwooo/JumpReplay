package com.fourtwo.hookintent.utils;

import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.fourtwo.hookintent.R;

public final class ActivityWindowInsets {
    private ActivityWindowInsets() { }

    /** Keep the existing activity layout inside the safe area on enforced edge-to-edge windows. */
    public static void protectContent(Activity activity) {
        if (!isEnforced(activity)) return;
        View content = activity.findViewById(android.R.id.content);
        int left = content.getPaddingLeft();
        int top = content.getPaddingTop();
        int right = content.getPaddingRight();
        int bottom = content.getPaddingBottom();
        content.setBackgroundColor(ContextCompat.getColor(activity, R.color.screen_primary));
        resizeForKeyboard(activity.getWindow());
        ViewCompat.setOnApplyWindowInsetsListener(content, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(left + safe.left, top + safe.top, right + safe.right, bottom + safe.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(content);
    }

    /** DrawerLayout already applies the bar insets to its content and dispatches them to its drawer. */
    public static void styleDrawerBars(Activity activity, DrawerLayout drawer) {
        if (!isEnforced(activity)) return;
        Window window = activity.getWindow();
        resizeForKeyboard(window);
        drawer.setStatusBarBackgroundColor(ContextCompat.getColor(activity, R.color.screen_primary));
        int background = ContextCompat.getColor(activity, R.color.screen_bg);
        WindowCompat.getInsetsController(window, drawer)
                .setAppearanceLightNavigationBars(ColorUtils.calculateLuminance(background) > 0.5);
    }

    private static boolean isEnforced(Activity activity) {
        return Build.VERSION.SDK_INT >= 35 && activity.getApplicationInfo().targetSdkVersion >= 35;
    }

    private static void resizeForKeyboard(Window window) {
        int mode = window.getAttributes().softInputMode;
        if ((mode & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST) == 0) {
            window.setSoftInputMode(mode | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }
}
