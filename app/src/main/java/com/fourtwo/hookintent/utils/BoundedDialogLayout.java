package com.fourtwo.hookintent.utils;

import android.content.Context;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.widget.LinearLayout;

/** Leaves space around long dialogs while letting short forms wrap their contents. */
public final class BoundedDialogLayout extends LinearLayout {
    public BoundedDialogLayout(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int windowHeightDp = getResources().getConfiguration().screenHeightDp;
        int windowHeight = windowHeightDp > 0 ? Math.round(windowHeightDp * metrics.density) : metrics.heightPixels;
        int maxHeight = Math.round(windowHeight * 0.75f);
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            maxHeight = Math.min(maxHeight, MeasureSpec.getSize(heightMeasureSpec));
        }
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
    }
}
