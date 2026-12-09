package com.fourtwo.hookintent.utils;

import android.content.Context;
import android.content.res.Configuration;

import androidx.appcompat.app.AppCompatDelegate;

/** The app's appearance preference, independent of the phone's system setting. */
public enum AppTheme {
    SYSTEM("system", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, Configuration.UI_MODE_NIGHT_UNDEFINED),
    LIGHT("light", AppCompatDelegate.MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_NO),
    DARK("dark", AppCompatDelegate.MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_YES);

    private static final String PREFERENCE = "app_theme";

    private final String preferenceValue;
    private final int delegateMode;
    private final int resourceMode;

    AppTheme(String preferenceValue, int delegateMode, int resourceMode) {
        this.preferenceValue = preferenceValue;
        this.delegateMode = delegateMode;
        this.resourceMode = resourceMode;
    }

    public static AppTheme selected(Context context) {
        String value = SharedPreferencesUtils.getStr(context, PREFERENCE);
        if (LIGHT.preferenceValue.equals(value)) return LIGHT;
        if (DARK.preferenceValue.equals(value)) return DARK;
        return SYSTEM;
    }

    public static void restore(Context context) {
        AppCompatDelegate.setDefaultNightMode(selected(context).delegateMode);
    }

    public void apply(Context context) {
        SharedPreferencesUtils.putStr(context, PREFERENCE, preferenceValue);
        AppCompatDelegate.setDefaultNightMode(delegateMode);
    }

    /** Applies the same resource configuration to app-owned service windows. */
    public Context windowContext(Context context) {
        int uiMode = context.getResources().getConfiguration().uiMode;
        if (this == SYSTEM || (uiMode & Configuration.UI_MODE_NIGHT_MASK) == resourceMode) return context;
        Configuration appearance = new Configuration();
        appearance.uiMode = (uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | resourceMode;
        return context.createConfigurationContext(appearance);
    }
}
