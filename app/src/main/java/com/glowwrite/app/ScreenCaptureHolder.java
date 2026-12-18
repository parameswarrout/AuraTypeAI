package com.glowwrite.app;

import android.graphics.Bitmap;

/**
 * In-memory handoff for a single Accessibility screenshot bitmap passed from
 * GlowAccessibilityService to RewriteActivity without Binder transaction limits.
 */
public final class ScreenCaptureHolder {

    private static Bitmap pendingBitmap;

    private ScreenCaptureHolder() {
    }

    public static synchronized void set(Bitmap bmp) {
        clear();
        pendingBitmap = bmp;
    }

    public static synchronized Bitmap consume() {
        Bitmap out = pendingBitmap;
        pendingBitmap = null;
        return out;
    }

    public static synchronized void clear() {
        if (pendingBitmap != null && !pendingBitmap.isRecycled()) {
            pendingBitmap.recycle();
        }
        pendingBitmap = null;
    }
}
