package com.glowwrite.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.util.List;

/**
 * Displays the floating 3D crystal AuraType globe whenever an editable text input or soft keyboard
 * is active, launches translucent foreground RewriteActivity on tap, and applies rewrites back.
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

    private AccessibilityNodeInfo cachedEditableNode;

    private static final String PREFS_NAME = "auratype_orb_prefs";
    private static final String KEY_ORB_X = "orb_x";
    private static final String KEY_ORB_Y = "orb_y";

    private final Runnable checkOverlayRunnable = this::evaluateKeyboardAndFocusState;

    public static boolean isServiceConnected() {
        return activeInstance != null;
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
        inst.mainHandler.postDelayed(() -> inst.applyTextInternal(newText), 200L);
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        activeInstance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        Log.i(TAG, "GlowAccessibilityService connected");
        buildOrbOverlay();
        mainHandler.postDelayed(this::evaluateKeyboardAndFocusState, 150L);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || RewriteActivity.isOpen()) return;
        mainHandler.removeCallbacks(checkOverlayRunnable);
        mainHandler.postDelayed(checkOverlayRunnable, 80L);
    }

    @Override
    public void onInterrupt() {
        hideOrb();
    }

    @Override
    public void onDestroy() {
        activeInstance = null;
        mainHandler.removeCallbacksAndMessages(null);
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
        boolean passwordFocused = false;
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
                        }
                    }
                }
            }

            AccessibilityNodeInfo focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (focused != null) {
                if (focused.isPassword()) {
                    passwordFocused = true;
                    focused.recycle();
                } else if (isUsableEditable(focused)) {
                    activeEditable = focused;
                } else {
                    focused.recycle();
                }
            }

            if (activeEditable == null && !passwordFocused && windows != null) {
                for (AccessibilityWindowInfo win : windows) {
                    if (win == null || win.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo root = win.getRoot();
                    if (root == null) continue;
                    AccessibilityNodeInfo found = findFocusedEditableRecursive(root);
                    root.recycle();
                    if (found != null) {
                        activeEditable = found;
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "evaluate error: " + t.getMessage());
        }

        if (activeEditable != null) {
            replaceCachedNode(activeEditable);
        }

        boolean shouldShow = !passwordFocused && (activeEditable != null || keyboardOpen);
        Log.d(TAG, "keyboardOpen=" + keyboardOpen + " activeEditable=" + (activeEditable != null)
                + " password=" + passwordFocused + " -> show=" + shouldShow);

        if (shouldShow) {
            showOrb();
        } else {
            hideOrb();
        }
    }

    private boolean isUsableEditable(AccessibilityNodeInfo node) {
        if (node == null) return false;
        if (!node.isEditable() || node.isPassword()) return false;
        CharSequence pkg = node.getPackageName();
        return pkg == null || !"com.android.systemui".equals(pkg.toString());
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

    private void buildOrbOverlay() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        OrbConfig cfg = OrbConfig.load(this);
        orbSize = dp(cfg.sizeDp);
        orbView = new GlowOrbView(this);
        wrap.addView(orbView, new LinearLayout.LayoutParams(orbSize, orbSize));
        orbContainer = wrap;

        DisplayMetrics dm = getResources().getDisplayMetrics();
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
        android.content.SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int defaultX = dm.widthPixels - orbSize - dp(8);
        int defaultY = (int) (dm.heightPixels * 0.48f);
        orbParams.x = Math.max(0, Math.min(dm.widthPixels - orbSize, prefs.getInt(KEY_ORB_X, defaultX)));
        orbParams.y = Math.max(dp(24), Math.min(dm.heightPixels - orbSize - dp(16), prefs.getInt(KEY_ORB_Y, defaultY)));

        wrap.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX, downRawY;
            private int startX, startY;
            private boolean dragged = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        startX = orbParams.x;
                        startY = orbParams.y;
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        if (Math.hypot(dx, dy) > dp(8)) {
                            dragged = true;
                        }
                        DisplayMetrics m = getResources().getDisplayMetrics();
                        orbParams.x = Math.max(0, Math.min(m.widthPixels - orbSize, Math.round(startX + dx)));
                        orbParams.y = Math.max(dp(24), Math.min(m.heightPixels - orbSize - dp(16), Math.round(startY + dy)));
                        if (orbAttached) {
                            windowManager.updateViewLayout(orbContainer, orbParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) {
                            openForegroundRewrite();
                        } else {
                            // Keep the globe cleanly wherever on screen the user moved it
                            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                                    .edit()
                                    .putInt(KEY_ORB_X, orbParams.x)
                                    .putInt(KEY_ORB_Y, orbParams.y)
                                    .apply();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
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
            DisplayMetrics m = getResources().getDisplayMetrics();
            orbParams.width = orbSize;
            orbParams.height = orbSize;
            orbParams.x = Math.max(0, Math.min(m.widthPixels - orbSize, orbParams.x));
            orbParams.y = Math.max(dp(24), Math.min(m.heightPixels - orbSize - dp(16), orbParams.y));
            if (orbAttached && orbContainer != null && windowManager != null) {
                try {
                    windowManager.updateViewLayout(orbContainer, orbParams);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void showOrb() {
        if (!orbAttached && orbContainer != null && windowManager != null) {
            try {
                windowManager.addView(orbContainer, orbParams);
                orbAttached = true;
                Log.i(TAG, "Orb overlay added at x=" + orbParams.x + ", y=" + orbParams.y);
            } catch (Throwable t) {
                Log.e(TAG, "Failed to add orb overlay", t);
            }
        }
    }

    private void hideOrb() {
        if (orbAttached && orbContainer != null && windowManager != null) {
            try {
                windowManager.removeViewImmediate(orbContainer);
                Log.i(TAG, "Orb overlay removed");
            } catch (Throwable ignored) {
            }
            orbAttached = false;
        }
    }

    private void openForegroundRewrite() {
        AccessibilityNodeInfo active = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (isUsableEditable(active)) {
            replaceCachedNode(active);
        }
        String draft = readNodeDraftText(cachedEditableNode);
        hideOrb();

        Intent intent = new Intent(this, RewriteActivity.class);
        intent.putExtra(RewriteActivity.EXTRA_DRAFT_TEXT, draft);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, "Could not open AuraType overlay: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void applyTextInternal(String cleanText) {
        boolean replaced = false;
        AccessibilityNodeInfo target = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (!isUsableEditable(target)) {
            target = cachedEditableNode;
        }
        if (target != null) {
            try {
                target.refresh();
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cleanText);
                replaced = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            } catch (Throwable ignored) {
            }
        }
        if (replaced) {
            Toast.makeText(this, "Replaced cleanly!", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Copied to clipboard — long-press to paste!", Toast.LENGTH_LONG).show();
        }
        mainHandler.postDelayed(this::evaluateKeyboardAndFocusState, 150L);
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
