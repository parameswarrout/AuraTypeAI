package com.glowwrite.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Displays the floating 3D crystal AuraType globe whenever an editable text input or soft keyboard
 * is active in external apps, launches translucent foreground RewriteActivity on tap (with optional
 * visible chat context for Smart Replies), and applies rewrites cleanly back via ACTION_SET_TEXT
 * with automatic ACTION_PASTE fallback.
 */
public class GlowAccessibilityService extends AccessibilityService {

    private static final String TAG = "GlowAccessibilitySvc";
    private static volatile GlowAccessibilityService activeInstance;

    private WindowManager windowManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private View orbContainer;
    private GlowOrbView orbView;
    private int orbSize;
    private WindowManager.LayoutParams orbParams;
    private boolean orbAttached = false;

    private TextView dismissPillView;
    private WindowManager.LayoutParams dismissParams;
    private boolean dismissAttached = false;
    private boolean hoveringDismiss = false;

    private AccessibilityNodeInfo cachedEditableNode;
    private String currentForegroundPackage = "";
    private String snoozedPackage = "";
    private int lastImeTop = -1;

    private static final String PREFS_NAME = "auratype_orb_prefs";
    private static final String KEY_ORB_X_RATIO = "orb_x_ratio";
    private static final String KEY_ORB_Y_RATIO = "orb_y_ratio";
    private static final String KEY_ORB_X_LEGACY = "orb_x";
    private static final String KEY_ORB_Y_LEGACY = "orb_y";
    private static final String KEY_MUTED_PACKAGES = "muted_packages";
    private static final String KEY_PAUSED_BY_TILE = "orb_paused_by_tile";
    private static final long IDLE_TUCK_DELAY_MS = 3500L;

    private final Runnable checkOverlayRunnable = this::evaluateKeyboardAndFocusState;
    private final Runnable idleTuckRunnable = this::tuckOrbIdle;

    public static boolean isServiceConnected() {
        return activeInstance != null;
    }

    public static boolean isPausedByTile(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getBoolean(KEY_PAUSED_BY_TILE, false);
    }

    public static void setPausedByTile(Context ctx, boolean paused) {
        ctx.getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putBoolean(KEY_PAUSED_BY_TILE, paused).apply();
        requestRefreshOverlay();
    }

    public static boolean canCaptureScreen() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && activeInstance != null;
    }

    public static void captureScreenAndOpenRewrite() {
        GlowAccessibilityService inst = activeInstance;
        if (inst == null) return;
        inst.mainHandler.post(inst::performScreenCaptureInternal);
    }

    public static void requestRefreshOverlay() {
        GlowAccessibilityService inst = activeInstance;
        if (inst != null) {
            inst.mainHandler.post(inst::evaluateKeyboardAndFocusState);
        }
    }

    public static void reloadOrbAppearance() {
        GlowAccessibilityService inst = activeInstance;
        if (inst != null) {
            inst.mainHandler.post(inst::reloadOrbInternal);
        }
    }

    public static void scheduleApplyText(String newText) {
        GlowAccessibilityService inst = activeInstance;
        if (inst == null || newText == null || newText.isEmpty()) return;
        inst.mainHandler.postDelayed(() -> inst.applyTextWithRetry(newText, 0), 160L);
    }

    public static Set<String> getMutedPackages(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        Set<String> stored = p.getStringSet(KEY_MUTED_PACKAGES, Collections.emptySet());
        return stored != null ? new HashSet<>(stored) : new HashSet<>();
    }

    public static void clearMutedPackages(Context ctx) {
        ctx.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .remove(KEY_MUTED_PACKAGES)
                .apply();
        GlowAccessibilityService inst = activeInstance;
        if (inst != null) {
            inst.snoozedPackage = "";
            inst.mainHandler.post(inst::evaluateKeyboardAndFocusState);
        }
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        activeInstance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        Log.i(TAG, "GlowAccessibilityService connected");
        buildOrbOverlay();
        buildDismissZoneOverlay();
        mainHandler.postDelayed(this::evaluateKeyboardAndFocusState, 150L);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || RewriteActivity.isOpen()) return;
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.getPackageName() != null) {
            String pkg = event.getPackageName().toString();
            if (!pkg.isEmpty() && !"com.android.systemui".equals(pkg)) {
                if (!pkg.equals(currentForegroundPackage)) {
                    currentForegroundPackage = pkg;
                    // Switching to a different app clears temporary snooze
                    if (!pkg.equals(snoozedPackage)) {
                        snoozedPackage = "";
                    }
                }
            }
        }
        mainHandler.removeCallbacks(checkOverlayRunnable);
        mainHandler.postDelayed(checkOverlayRunnable, 80L);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applySavedOrbPosition(lastImeTop);
        if (orbAttached && orbContainer != null && windowManager != null) {
            try {
                windowManager.updateViewLayout(orbContainer, orbParams);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onInterrupt() {
        hideDismissZone();
        hideOrb();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_MODERATE
                || (level >= TRIM_MEMORY_RUNNING_CRITICAL && level < TRIM_MEMORY_UI_HIDDEN)) {
            LiteRtEngineBridge.unloadIfIdle();
        }
    }

    @Override
    public void onDestroy() {
        activeInstance = null;
        mainHandler.removeCallbacksAndMessages(null);
        hideDismissZone();
        hideOrb();
        clearCachedNode();
        super.onDestroy();
    }

    private void evaluateKeyboardAndFocusState() {
        if (windowManager == null) return;
        if (RewriteActivity.isOpen()) {
            hideOrb();
            return;
        }

        boolean keyboardOpen = false;
        int imeTop = -1;
        boolean passwordFocused = false;
        boolean insideAuraType = false;
        String activeAppPkg = currentForegroundPackage;
        AccessibilityNodeInfo activeEditable = null;

        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo win : windows) {
                    if (win == null) continue;
                    if (win.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                        Rect r = new Rect();
                        win.getBoundsInScreen(r);
                        if (r.height() > dp(20)) {
                            keyboardOpen = true;
                            imeTop = r.top;
                        }
                    } else if (win.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && win.isActive()) {
                        AccessibilityNodeInfo root = win.getRoot();
                        if (root != null) {
                            CharSequence pkg = root.getPackageName();
                            if (pkg != null) {
                                activeAppPkg = pkg.toString();
                                if (getPackageName().equals(activeAppPkg)) {
                                    insideAuraType = true;
                                }
                            }
                            root.recycle();
                        }
                    }
                }
            }

            if (!insideAuraType) {
                AccessibilityNodeInfo focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (focused != null) {
                    CharSequence fPkg = focused.getPackageName();
                    if (fPkg != null) {
                        activeAppPkg = fPkg.toString();
                        if (getPackageName().equals(activeAppPkg)) {
                            insideAuraType = true;
                        }
                    }
                    if (insideAuraType) {
                        focused.recycle();
                    } else if (focused.isPassword()) {
                        passwordFocused = true;
                        focused.recycle();
                    } else if (isUsableEditable(focused)) {
                        activeEditable = focused;
                    } else {
                        focused.recycle();
                    }
                }

                if (activeEditable == null && !passwordFocused && !insideAuraType && windows != null) {
                    for (AccessibilityWindowInfo win : windows) {
                        if (win == null || win.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                        AccessibilityNodeInfo root = win.getRoot();
                        if (root == null) continue;
                        CharSequence rPkg = root.getPackageName();
                        if (rPkg != null && getPackageName().equals(rPkg.toString())) {
                            root.recycle();
                            continue;
                        }
                        AccessibilityNodeInfo found = findFocusedEditableRecursive(root);
                        root.recycle();
                        if (found != null) {
                            activeEditable = found;
                            if (found.getPackageName() != null) {
                                activeAppPkg = found.getPackageName().toString();
                            }
                            break;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "evaluate error: " + t.getMessage());
        }

        if (activeAppPkg != null && !activeAppPkg.isEmpty()) {
            currentForegroundPackage = activeAppPkg;
        }
        if (activeEditable != null) {
            replaceCachedNode(activeEditable);
        }

        boolean pausedByTile = isPausedByTile(this);
        boolean muted = isPackageMuted(activeAppPkg) || (activeAppPkg != null && activeAppPkg.equals(snoozedPackage));
        boolean shouldShow = !pausedByTile && !insideAuraType && !passwordFocused && !muted && (activeEditable != null || keyboardOpen);

        lastImeTop = keyboardOpen ? imeTop : -1;
        if (shouldShow) {
            applySavedOrbPosition(lastImeTop);
            showOrb();
            if (orbAttached && orbContainer != null && windowManager != null) {
                try {
                    windowManager.updateViewLayout(orbContainer, orbParams);
                } catch (Throwable ignored) {
                }
            }
        } else {
            hideOrb();
        }
    }

    private boolean isPackageMuted(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        Set<String> muted = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getStringSet(KEY_MUTED_PACKAGES, Collections.emptySet());
        return muted != null && muted.contains(pkg);
    }

    private void mutePackagePermanently(String pkg) {
        if (pkg == null || pkg.isEmpty() || getPackageName().equals(pkg)) return;
        SharedPreferences p = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        Set<String> next = new HashSet<>(p.getStringSet(KEY_MUTED_PACKAGES, Collections.emptySet()));
        next.add(pkg);
        p.edit().putStringSet(KEY_MUTED_PACKAGES, next).apply();
        hideOrb();
        Toast.makeText(this, "Orb muted in this app (re-enable in AuraType Setup)", Toast.LENGTH_LONG).show();
    }

    private boolean isUsableEditable(AccessibilityNodeInfo node) {
        if (node == null) return false;
        if (!node.isEditable() || node.isPassword()) return false;
        CharSequence pkg = node.getPackageName();
        if (pkg == null) return true;
        String pkgStr = pkg.toString();
        return !"com.android.systemui".equals(pkgStr) && !getPackageName().equals(pkgStr);
    }

    private AccessibilityNodeInfo findFocusedEditableRecursive(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (isUsableEditable(node) && (node.isFocused() || node.isAccessibilityFocused())) {
            return AccessibilityNodeInfo.obtain(node);
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            AccessibilityNodeInfo match = findFocusedEditableRecursive(child);
            child.recycle();
            if (match != null) return match;
        }
        return null;
    }

    private void replaceCachedNode(AccessibilityNodeInfo fresh) {
        if (cachedEditableNode != null && cachedEditableNode != fresh) {
            try {
                cachedEditableNode.recycle();
            } catch (Throwable ignored) {
            }
        }
        cachedEditableNode = fresh;
    }

    private void clearCachedNode() {
        if (cachedEditableNode != null) {
            try {
                cachedEditableNode.recycle();
            } catch (Throwable ignored) {
            }
            cachedEditableNode = null;
        }
    }

    private String readNodeDraftText(AccessibilityNodeInfo node) {
        if (node == null) return "";
        try {
            node.refresh();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText()) {
                return "";
            }
            CharSequence txt = node.getText();
            return txt != null ? txt.toString().trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Collects the last few non-editable visible chat lines from the active messaging window
     * so RewriteActivity can offer 1-tap offline Smart Replies when the draft box is empty.
     */
    private String captureVisibleChatContext() {
        List<String> lines = new ArrayList<>();
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows == null) return "";
            for (AccessibilityWindowInfo win : windows) {
                if (win == null || win.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo root = win.getRoot();
                if (root == null) continue;
                CharSequence pkg = root.getPackageName();
                if (pkg != null && (getPackageName().equals(pkg.toString()) || "com.android.systemui".equals(pkg.toString()))) {
                    root.recycle();
                    continue;
                }
                collectReadableMessages(root, lines, 0);
                root.recycle();
                if (!lines.isEmpty()) break;
            }
        } catch (Throwable ignored) {
        }
        if (lines.isEmpty()) return "";
        // Deduplicate and take the bottom-most 5 lines (most recent messages in chat UIs)
        List<String> dedup = new ArrayList<>(new LinkedHashSet<>(lines));
        int start = Math.max(0, dedup.size() - 5);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < dedup.size(); i++) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(dedup.get(i));
        }
        return sb.toString();
    }

    private void collectReadableMessages(AccessibilityNodeInfo node, List<String> out, int depth) {
        if (node == null || depth > 14 || out.size() >= 40) return;
        if (!node.isEditable() && !node.isPassword() && node.isVisibleToUser()) {
            CharSequence txt = node.getText();
            if (txt != null) {
                String s = txt.toString().trim();
                if (s.length() >= 4 && s.length() <= 240 && !isTimestampOrUiChrome(s)) {
                    out.add(s);
                }
            }
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            collectReadableMessages(child, out, depth + 1);
            child.recycle();
        }
    }

    private boolean isTimestampOrUiChrome(String s) {
        if (s.matches("^\\d{1,2}:\\d{2}(\\s?[AaPp][Mm])?$")) return true;
        String lower = s.toLowerCase();
        return lower.equals("type a message") || lower.equals("message") || lower.equals("online")
                || lower.equals("typing...") || lower.equals("today") || lower.equals("yesterday");
    }

    private void buildDismissZoneOverlay() {
        TextView pill = new TextView(this);
        pill.setText("✕  Drop to hide here");
        pill.setTextColor(GlassUi.TEXT_PRIMARY);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        pill.setTypeface(GlassUi.FONT_MEDIUM);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(18), dp(10), dp(18), dp(10));
        pill.setBackground(makeDismissDrawable(false));
        dismissPillView = pill;

        dismissParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        dismissParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        dismissParams.y = dp(42);
    }

    private GradientDrawable makeDismissDrawable(boolean highlighted) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(highlighted ? "#E8DC2626" : "#CC121622"));
        g.setCornerRadius(dp(99));
        g.setStroke(Math.max(1, dp(1)), Color.parseColor(highlighted ? "#99FCA5A5" : "#33FFFFFF"));
        return g;
    }

    private void showDismissZone() {
        if (!dismissAttached && dismissPillView != null && windowManager != null) {
            try {
                hoveringDismiss = false;
                dismissPillView.setBackground(makeDismissDrawable(false));
                dismissPillView.setText("✕  Drop to hide here");
                windowManager.addView(dismissPillView, dismissParams);
                dismissAttached = true;
            } catch (Throwable ignored) {
            }
        }
    }

    private void hideDismissZone() {
        if (dismissAttached && dismissPillView != null && windowManager != null) {
            try {
                windowManager.removeViewImmediate(dismissPillView);
            } catch (Throwable ignored) {
            }
            dismissAttached = false;
            hoveringDismiss = false;
        }
    }

    private void buildOrbOverlay() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        OrbConfig cfg = OrbConfig.load(this);
        orbSize = dp(cfg.sizeDp);
        orbView = new GlowOrbView(this);
        wrap.addView(orbView, new LinearLayout.LayoutParams(orbSize, orbSize));
        orbContainer = wrap;

        orbParams = new WindowManager.LayoutParams(
                orbSize,
                orbSize,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
        );
        orbParams.gravity = Gravity.TOP | Gravity.START;
        applySavedOrbPosition(-1);

        wrap.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX, downRawY;
            private int startX, startY;
            private boolean dragged = false;
            private boolean longPressTriggered = false;

            private final Runnable longPressRunnable = () -> {
                if (!dragged) {
                    longPressTriggered = true;
                    triggerHaptic();
                    mutePackagePermanently(currentForegroundPackage);
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        wakeOrb();
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        startX = orbParams.x;
                        startY = orbParams.y;
                        dragged = false;
                        longPressTriggered = false;
                        mainHandler.postDelayed(longPressRunnable, 600L);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (longPressTriggered) return true;
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        if (!dragged && Math.hypot(dx, dy) > dp(8)) {
                            dragged = true;
                            mainHandler.removeCallbacks(longPressRunnable);
                            showDismissZone();
                        }
                        if (dragged) {
                            DisplayMetrics m = getResources().getDisplayMetrics();
                            orbParams.x = Math.max(0, Math.min(m.widthPixels - orbSize, Math.round(startX + dx)));
                            orbParams.y = Math.max(dp(24), Math.min(m.heightPixels - orbSize - dp(16), Math.round(startY + dy)));
                            if (orbAttached) {
                                windowManager.updateViewLayout(orbContainer, orbParams);
                            }
                            boolean overDismiss = isOverDismissZone(event.getRawX(), event.getRawY(), m);
                            if (overDismiss != hoveringDismiss) {
                                hoveringDismiss = overDismiss;
                                if (overDismiss) triggerHaptic();
                                if (dismissPillView != null) {
                                    dismissPillView.setBackground(makeDismissDrawable(overDismiss));
                                    dismissPillView.setText(overDismiss ? "✕  Release to hide" : "✕  Drop to hide here");
                                }
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        mainHandler.removeCallbacks(longPressRunnable);
                        boolean droppedOnDismiss = dragged && hoveringDismiss;
                        hideDismissZone();
                        if (longPressTriggered) {
                            return true;
                        }
                        if (!dragged && event.getActionMasked() == MotionEvent.ACTION_UP) {
                            openForegroundRewrite();
                        } else if (droppedOnDismiss) {
                            snoozedPackage = currentForegroundPackage;
                            hideOrb();
                            Toast.makeText(
                                    GlowAccessibilityService.this,
                                    "Orb hidden until you switch apps (long-press to mute permanently)",
                                    Toast.LENGTH_SHORT
                            ).show();
                        } else if (dragged) {
                            saveOrbPositionRatio();
                            scheduleIdleTuck();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private boolean isOverDismissZone(float rawX, float rawY, DisplayMetrics dm) {
        float centerX = dm.widthPixels * 0.5f;
        float dismissY = dm.heightPixels - dp(72);
        return Math.abs(rawX - centerX) < dp(105) && rawY >= dismissY - dp(48);
    }

    private void triggerHaptic() {
        try {
            Vibrator vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vib != null && vib.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
                } else {
                    vib.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE));
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void saveOrbPositionRatio() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        int maxW = Math.max(1, m.widthPixels - orbSize);
        int maxH = Math.max(1, m.heightPixels - orbSize - dp(40));
        float rx = Math.max(0f, Math.min(1f, (float) orbParams.x / maxW));
        float ry = Math.max(0f, Math.min(1f, (float) (orbParams.y - dp(24)) / maxH));
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putFloat(KEY_ORB_X_RATIO, rx)
                .putFloat(KEY_ORB_Y_RATIO, ry)
                .apply();
    }

    private void applySavedOrbPosition(int imeTop) {
        if (orbParams == null) return;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int maxW = Math.max(0, dm.widthPixels - orbSize);
        int minY = dp(24);
        int maxY = Math.max(minY, dm.heightPixels - orbSize - dp(16));

        int targetX;
        int targetY;
        if (prefs.contains(KEY_ORB_X_RATIO) && prefs.contains(KEY_ORB_Y_RATIO)) {
            float rx = prefs.getFloat(KEY_ORB_X_RATIO, 0.96f);
            float ry = prefs.getFloat(KEY_ORB_Y_RATIO, 0.45f);
            targetX = Math.round(rx * maxW);
            targetY = minY + Math.round(ry * Math.max(1, maxY - minY));
        } else {
            int defaultX = Math.max(0, dm.widthPixels - orbSize - dp(8));
            int defaultY = (int) (dm.heightPixels * 0.45f);
            targetX = prefs.getInt(KEY_ORB_X_LEGACY, defaultX);
            targetY = prefs.getInt(KEY_ORB_Y_LEGACY, defaultY);
        }

        // Auto-nudge above active soft keyboard so the orb is never hidden behind the IME
        if (imeTop > dp(80)) {
            int aboveImeMaxY = Math.max(minY, imeTop - orbSize - dp(10));
            if (targetY > aboveImeMaxY) {
                targetY = aboveImeMaxY;
            }
        }

        orbParams.x = Math.max(0, Math.min(maxW, targetX));
        orbParams.y = Math.max(minY, Math.min(maxY, targetY));
    }

    private void reloadOrbInternal() {
        OrbConfig cfg = OrbConfig.load(this);
        orbSize = dp(cfg.sizeDp);
        if (orbView != null) {
            orbView.applyConfig(cfg);
            android.view.ViewGroup.LayoutParams lp = orbView.getLayoutParams();
            if (lp != null) {
                lp.width = orbSize;
                lp.height = orbSize;
                orbView.setLayoutParams(lp);
            }
        }
        if (orbParams != null) {
            orbParams.width = orbSize;
            orbParams.height = orbSize;
            applySavedOrbPosition(lastImeTop);
            if (orbAttached && orbContainer != null && windowManager != null) {
                try {
                    windowManager.updateViewLayout(orbContainer, orbParams);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void scheduleIdleTuck() {
        mainHandler.removeCallbacks(idleTuckRunnable);
        if (orbAttached && orbContainer != null) {
            mainHandler.postDelayed(idleTuckRunnable, IDLE_TUCK_DELAY_MS);
        }
    }

    private void wakeOrb() {
        mainHandler.removeCallbacks(idleTuckRunnable);
        if (orbContainer != null) {
            orbContainer.animate().alpha(1.0f).translationX(0f).setDuration(160L).start();
        }
    }

    private void tuckOrbIdle() {
        if (!orbAttached || orbContainer == null || orbParams == null) return;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean nearRight = (orbParams.x + orbSize / 2) >= (dm.widthPixels / 2);
        float shiftPx = orbSize * 0.26f * (nearRight ? 1f : -1f);
        orbContainer.animate().alpha(0.42f).translationX(shiftPx).setDuration(260L).start();
    }

    private void showOrb() {
        if (!orbAttached && orbContainer != null && windowManager != null) {
            try {
                orbContainer.setAlpha(1.0f);
                orbContainer.setTranslationX(0f);
                windowManager.addView(orbContainer, orbParams);
                orbAttached = true;
                scheduleIdleTuck();
                Log.i(TAG, "Orb overlay added at x=" + orbParams.x + ", y=" + orbParams.y);
            } catch (Throwable t) {
                Log.e(TAG, "Failed to add orb overlay", t);
            }
        }
    }

    private void hideOrb() {
        mainHandler.removeCallbacks(idleTuckRunnable);
        if (orbAttached && orbContainer != null && windowManager != null) {
            try {
                orbContainer.animate().cancel();
                windowManager.removeViewImmediate(orbContainer);
                Log.i(TAG, "Orb overlay removed");
            } catch (Throwable ignored) {
            }
            orbAttached = false;
        }
    }

    private void performScreenCaptureInternal() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(this, "Screen vision requires Android 11+.", Toast.LENGTH_SHORT).show();
            return;
        }
        hideOrb();
        mainHandler.postDelayed(() -> {
            try {
                takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        getMainExecutor(),
                        new TakeScreenshotCallback() {
                            @Override
                            public void onSuccess(ScreenshotResult result) {
                                Bitmap finalBmp = null;
                                HardwareBuffer hb = null;
                                try {
                                    hb = result.getHardwareBuffer();
                                    Bitmap wrapped = Bitmap.wrapHardwareBuffer(hb, result.getColorSpace());
                                    if (wrapped != null) {
                                        Bitmap soft = wrapped.copy(Bitmap.Config.ARGB_8888, false);
                                        wrapped.recycle();
                                        if (soft != null) {
                                            int maxDim = 1080;
                                            float scale = Math.min(1.0f, (float) maxDim / Math.max(soft.getWidth(), soft.getHeight()));
                                            if (scale < 1.0f) {
                                                Bitmap scaled = Bitmap.createScaledBitmap(
                                                        soft,
                                                        Math.max(1, Math.round(soft.getWidth() * scale)),
                                                        Math.max(1, Math.round(soft.getHeight() * scale)),
                                                        true
                                                );
                                                if (scaled != soft) soft.recycle();
                                                finalBmp = scaled;
                                            } else {
                                                finalBmp = soft;
                                            }
                                        }
                                    }
                                } catch (Throwable t) {
                                    Log.w(TAG, "Screen copy failed: " + t.getMessage());
                                } finally {
                                    if (hb != null) {
                                        try {
                                            hb.close();
                                        } catch (Throwable ignored) {
                                        }
                                    }
                                }
                                if (finalBmp == null) {
                                    Toast.makeText(GlowAccessibilityService.this, "Could not capture screen image.", Toast.LENGTH_SHORT).show();
                                    evaluateKeyboardAndFocusState();
                                    return;
                                }
                                ScreenCaptureHolder.set(finalBmp);
                                Intent intent = new Intent(GlowAccessibilityService.this, RewriteActivity.class);
                                intent.putExtra(RewriteActivity.EXTRA_SCREEN_VISION, true);
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                        | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                                startActivity(intent);
                            }

                            @Override
                            public void onFailure(int errorCode) {
                                Toast.makeText(
                                        GlowAccessibilityService.this,
                                        "Screen capture failed (code " + errorCode + ")",
                                        Toast.LENGTH_SHORT
                                ).show();
                                evaluateKeyboardAndFocusState();
                            }
                        }
                );
            } catch (Throwable t) {
                Toast.makeText(this, "Screen vision unavailable: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                evaluateKeyboardAndFocusState();
            }
        }, 120L);
    }

    private void openForegroundRewrite() {
        AccessibilityNodeInfo active = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (isUsableEditable(active)) {
            replaceCachedNode(active);
        } else if (active != null) {
            try {
                active.recycle();
            } catch (Throwable ignored) {
            }
        }
        String draft = readNodeDraftText(cachedEditableNode);
        String chatContext = draft.isEmpty() ? captureVisibleChatContext() : "";
        hideOrb();

        Intent intent = new Intent(this, RewriteActivity.class);
        intent.putExtra(RewriteActivity.EXTRA_DRAFT_TEXT, draft);
        if (!chatContext.isEmpty()) {
            intent.putExtra(RewriteActivity.EXTRA_CONTEXT_TEXT, chatContext);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, "Could not open AuraType overlay: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void applyTextWithRetry(String cleanText, int attempt) {
        AccessibilityNodeInfo focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        AccessibilityNodeInfo target = null;
        boolean ownsTarget = false;

        if (isUsableEditable(focused)) {
            target = focused;
            ownsTarget = true;
        } else {
            if (focused != null) {
                try {
                    focused.recycle();
                } catch (Throwable ignored) {
                }
            }
            if (attempt < 3) {
                // Wait briefly for focus to settle back onto the underlying messaging app
                mainHandler.postDelayed(() -> applyTextWithRetry(cleanText, attempt + 1), 140L);
                return;
            }
            target = cachedEditableNode;
        }

        boolean replaced = false;
        if (target != null) {
            try {
                target.refresh();
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cleanText);
                replaced = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);

                if (!replaced) {
                    // Fallback: select all existing text and paste from clipboard (works in WebViews / rich editors)
                    CharSequence existing = target.getText();
                    if (existing != null && existing.length() > 0) {
                        Bundle selArgs = new Bundle();
                        selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
                        selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, existing.length());
                        target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs);
                    }
                    replaced = target.performAction(AccessibilityNodeInfo.ACTION_PASTE);
                }
            } catch (Throwable ignored) {
            } finally {
                if (ownsTarget) {
                    try {
                        target.recycle();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        if (replaced) {
            Toast.makeText(this, "Replaced cleanly!", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Copied to clipboard — tap Paste!", Toast.LENGTH_LONG).show();
        }
        mainHandler.postDelayed(this::evaluateKeyboardAndFocusState, 160L);
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
