package com.fourtwo.hookintent.utils;

import android.content.res.Configuration;
import android.graphics.Color;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.ColorRes;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

public final class UiContrast {
    private UiContrast() { }

    @ColorInt
    public static int onFill(@ColorInt int fill, @ColorInt int surface) {
        int visibleColor = ColorUtils.compositeColors(fill, surface);
        return ColorUtils.calculateContrast(Color.BLACK, visibleColor)
                >= ColorUtils.calculateContrast(Color.WHITE, visibleColor) ? Color.BLACK : Color.WHITE;
    }

    public static void styleBadge(TextView label, @ColorInt int fill, @ColorRes int surface) {
        int mode = label.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        int text = mode == Configuration.UI_MODE_NIGHT_YES
                ? onFill(fill, ContextCompat.getColor(label.getContext(), surface))
                : Color.WHITE;
        label.setTextColor(text);
    }
}
