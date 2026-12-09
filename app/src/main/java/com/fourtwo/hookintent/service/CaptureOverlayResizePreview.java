package com.fourtwo.hookintent.service;

import android.graphics.PixelFormat;
import android.hardware.input.InputManager;
import android.os.Build;
import android.view.ViewTreeObserver;
import android.view.WindowManager;

/** Displays the fixed-layout monitor at a new scale while its input window keeps its settled bounds. */
final class CaptureOverlayResizePreview {
    private static final long HANDOFF_TIMEOUT_MS = 200;
    private final WindowManager windows;
    private final CaptureOverlayPanel source;
    private final CaptureOverlayPanel preview;
    private final int envelopeWidth;
    private final boolean left;
    private int width;
    private int height;
    private boolean framePending;
    private boolean closing;
    private boolean disposed;
    private Runnable onFinished;
    private final Runnable frame = this::drawFrame;
    private final Runnable handoff = this::finishHandoff;
    private final ViewTreeObserver.OnPreDrawListener firstPreviewFrame = this::onFirstPreviewFrame;
    private final ViewTreeObserver.OnPreDrawListener settledFrame = this::onSettledFrame;

    CaptureOverlayResizePreview(WindowManager windows, CaptureOverlayPanel source,
                                WindowManager.LayoutParams settled, int envelopeWidth,
                                int envelopeHeight, boolean left, int width, int height) {
        this.windows = windows;
        this.source = source;
        this.envelopeWidth = envelopeWidth;
        this.left = left;
        this.width = width;
        this.height = height;
        preview = source.snapshotForResize();
        preview.setResizeHighlight(left, true);
        drawFrame();

        WindowManager.LayoutParams window = new WindowManager.LayoutParams(envelopeWidth, envelopeHeight,
                settled.type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        window.gravity = settled.gravity;
        window.x = left ? settled.x + settled.width - envelopeWidth : settled.x;
        window.y = settled.y;
        window.setTitle("JumpReplay capture resize preview");
        if (Build.VERSION.SDK_INT >= 31) {
            InputManager input = source.getContext().getSystemService(InputManager.class);
            // A transparent overlay must stay within Android's touch-through opacity limit.
            window.alpha = input == null ? 0.8f : input.getMaximumObscuringOpacityForTouch();
        }
        windows.addView(preview, window);
        preview.getViewTreeObserver().addOnPreDrawListener(firstPreviewFrame);
    }

    static float widthDelta(float outward, float vertical) {
        // Follow either axis directly when they agree. Opposite motion should unwind smoothly.
        if ((outward < 0) != (vertical < 0)) return outward + vertical;
        return Math.abs(outward) >= Math.abs(vertical) ? outward : vertical;
    }

    void update(int width, int height) {
        this.width = width;
        this.height = height;
        if (framePending) return;
        framePending = true;
        preview.postOnAnimation(frame);
    }

    private void drawFrame() {
        framePending = false;
        preview.setPreviewViewport(left ? envelopeWidth - width : 0, 0, width, height);
    }

    void finish(int width, int height, Runnable onFinished) {
        this.onFinished = onFinished;
        this.width = width;
        this.height = height;
        closing = true;
        preview.removeCallbacks(frame);
        drawFrame();
        preview.setResizeHighlight(left, false);
        source.getViewTreeObserver().addOnPreDrawListener(settledFrame);
        source.postDelayed(handoff, HANDOFF_TIMEOUT_MS);
        source.invalidate();
    }

    private boolean onFirstPreviewFrame() {
        preview.getViewTreeObserver().removeOnPreDrawListener(firstPreviewFrame);
        if (!closing) source.setPanelVisible(false);
        return true;
    }

    private boolean onSettledFrame() {
        if (source.getWidth() == width && source.getHeight() == height) {
            source.getViewTreeObserver().removeOnPreDrawListener(settledFrame);
            source.setPanelVisible(true);
            source.postOnAnimation(handoff);
        }
        return true;
    }

    private void finishHandoff() {
        Runnable done = onFinished;
        dispose();
        if (done != null) done.run();
    }

    void dispose() {
        if (disposed) return;
        disposed = true;
        onFinished = null;
        preview.removeCallbacks(frame);
        source.removeCallbacks(handoff);
        ViewTreeObserver sourceObserver = source.getViewTreeObserver();
        if (sourceObserver.isAlive()) sourceObserver.removeOnPreDrawListener(settledFrame);
        ViewTreeObserver previewObserver = preview.getViewTreeObserver();
        if (previewObserver.isAlive()) previewObserver.removeOnPreDrawListener(firstPreviewFrame);
        source.setPanelVisible(true);
        try {
            windows.removeViewImmediate(preview);
        } catch (IllegalArgumentException ignored) { }
    }
}
