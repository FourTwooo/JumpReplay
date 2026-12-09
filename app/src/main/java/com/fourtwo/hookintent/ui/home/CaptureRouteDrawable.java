package com.fourtwo.hookintent.ui.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

/** Renders the route in the space of the existing 50 dp icon. */
final class CaptureRouteDrawable extends Drawable {
    private static final int GRID = 50;
    private static final int CENTER = GRID / 2;
    private static final int INSET = 2;
    private static final int ICON_SIZE = GRID - 2 * INSET;

    private final Drawable caller;
    private final Drawable target;
    private final Paint composite = new Paint();
    private final Paint knockout = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final Path arrow = new Path();
    private final int size;

    CaptureRouteDrawable(Context context, CaptureAppRoute route) {
        this(context, route.callerIcon, route.targetIcon);
    }

    CaptureRouteDrawable(Context context, Drawable caller, Drawable target) {
        this.caller = fitIcon(caller);
        this.target = fitIcon(target);
        size = Math.round(GRID * context.getResources().getDisplayMetrics().density);
        outline.addRoundRect(INSET, INSET, GRID - INSET, GRID - INSET, 11f, 11f, Path.Direction.CW);
        arrow.moveTo(19f, CENTER);
        arrow.lineTo(31f, CENTER);
        arrow.moveTo(26.4f, 20.4f);
        arrow.lineTo(31f, CENTER);
        arrow.lineTo(26.4f, 29.6f);
        knockout.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        knockout.setStyle(Paint.Style.STROKE);
        knockout.setStrokeWidth(0.75f);
        arrowStroke.setStyle(Paint.Style.STROKE);
        arrowStroke.setStrokeCap(Paint.Cap.ROUND);
        arrowStroke.setStrokeJoin(Paint.Join.ROUND);
    }

    private static Drawable fitIcon(Drawable drawable) {
        Drawable icon = drawable.mutate();
        int width = icon.getIntrinsicWidth();
        int height = icon.getIntrinsicHeight();
        if (width <= 0 || height <= 0) {
            width = height = ICON_SIZE;
        }
        float scale = ICON_SIZE / (float) Math.max(width, height);
        float halfWidth = width * scale / 2f;
        float halfHeight = height * scale / 2f;
        icon.setBounds(Math.round(CENTER - halfWidth), Math.round(CENTER - halfHeight),
                Math.round(CENTER + halfWidth), Math.round(CENTER + halfHeight));
        return icon;
    }

    @Override public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        int origin = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale(bounds.width() / (float) GRID, bounds.height() / (float) GRID);

        // Confine the divider cutout to the icon.
        int layer = canvas.saveLayer(0f, 0f, GRID, GRID, composite);
        canvas.clipPath(outline);
        int left = canvas.save();
        canvas.clipRect(0, 0, CENTER, GRID);
        caller.draw(canvas);
        canvas.restoreToCount(left);
        int right = canvas.save();
        canvas.clipRect(CENTER, 0, GRID, GRID);
        target.draw(canvas);
        canvas.restoreToCount(right);

        canvas.drawLine(CENTER, INSET, CENTER, 18f, knockout);
        canvas.drawLine(CENTER, 32f, CENTER, GRID - INSET, knockout);
        drawArrow(canvas);
        canvas.restoreToCount(layer);
        canvas.restoreToCount(origin);
    }

    private void drawArrow(Canvas canvas) {
        int shadow = canvas.save();
        canvas.translate(0f, 0.55f);
        strokeArrow(canvas, 0x380A1220, 4.9f);
        canvas.restoreToCount(shadow);
        // The light and dark strokes separate the arrow on either icon color.
        strokeArrow(canvas, 0xEAFFFFFF, 4.9f);
        strokeArrow(canvas, 0xFF222B39, 3.7f);
        strokeArrow(canvas, Color.WHITE, 1.8f);
    }

    private void strokeArrow(Canvas canvas, int color, float width) {
        arrowStroke.setColor(color);
        arrowStroke.setStrokeWidth(width);
        canvas.drawPath(arrow, arrowStroke);
    }

    @Override public void setAlpha(int value) {
        composite.setAlpha(value);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter value) {
        composite.setColorFilter(value);
        invalidateSelf();
    }

    @Override public int getAlpha() { return composite.getAlpha(); }
    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
