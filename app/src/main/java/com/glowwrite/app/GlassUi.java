package com.glowwrite.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * Shared Spatial Dark Glass design tokens & helpers for AuraType AI.
 * Provides obsidian-glass depth, specular hairline rims, clean sans-serif-medium typography,
 * and edge-to-edge ambient lighting without any external UI libraries.
 */
public final class GlassUi {

    public static final int BG_VOID = Color.parseColor("#05060B");
    public static final int TEXT_PRIMARY = Color.parseColor("#F5F7FA");
    public static final int TEXT_SECONDARY = Color.parseColor("#9BA5BA");
    public static final int TEXT_MUTED = Color.parseColor("#667189");
    public static final int TEXT_DARK_INK = Color.parseColor("#080B12");
    public static final int ACCENT_ICE = Color.parseColor("#8AB4F8");
    public static final int ACCENT_EMERALD = Color.parseColor("#5EEAD4");
    public static final int ACCENT_WARM = Color.parseColor("#F7B96F");
    public static final int ACCENT_DANGER = Color.parseColor("#FCA5A5");

    public static final Typeface FONT_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    public static final Typeface FONT_REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);

    private GlassUi() {
    }

    /**
     * Root LinearLayout that paints an ultra-subtle multi-source spatial ambient mesh backdrop
     * behind translucent frosted-glass cards (obsidian base + whisper of ice top-left + bronze bottom-right).
     */
    public static LinearLayout createSpatialRoot(Context ctx) {
        return new LinearLayout(ctx) {
            private final Paint basePaint = new Paint();
            private final Paint topGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint botGlow = new Paint(Paint.ANTI_ALIAS_FLAG);

            {
                setOrientation(VERTICAL);
                setWillNotDraw(false);
                basePaint.setColor(BG_VOID);
            }

            @Override
            protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                super.onSizeChanged(w, h, oldw, oldh);
                if (w <= 0 || h <= 0) return;
                topGlow.setShader(new RadialGradient(
                        w * 0.14f, h * 0.08f, Math.max(w, h) * 0.72f,
                        new int[]{Color.parseColor("#244C82D8"), Color.parseColor("#0B2A487E"), Color.TRANSPARENT},
                        new float[]{0f, 0.45f, 1f},
                        Shader.TileMode.CLAMP
                ));
                botGlow.setShader(new RadialGradient(
                        w * 0.90f, h * 0.88f, Math.max(w, h) * 0.65f,
                        new int[]{Color.parseColor("#18B47832"), Color.parseColor("#07523A1C"), Color.TRANSPARENT},
                        new float[]{0f, 0.50f, 1f},
                        Shader.TileMode.CLAMP
                ));
            }

            @Override
            protected void onDraw(Canvas canvas) {
                canvas.drawRect(0f, 0f, getWidth(), getHeight(), basePaint);
                canvas.drawRect(0f, 0f, getWidth(), getHeight(), topGlow);
                canvas.drawRect(0f, 0f, getWidth(), getHeight(), botGlow);
                super.onDraw(canvas);
            }
        };
    }

    public static void applyEdgeToEdge(Activity activity, View root) {
        Window window = activity.getWindow();
        window.getDecorView(); // Ensure DecorView is installed before insets access
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setNavigationBarContrastEnforced(false);
        }
        try {
            WindowInsetsControllerCompat ctrl = WindowCompat.getInsetsController(window, window.getDecorView());
            if (ctrl != null) {
                ctrl.setAppearanceLightStatusBars(false);
                ctrl.setAppearanceLightNavigationBars(false);
            }
        } catch (Throwable ignored) {
        }

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int bottomPad = Math.max(bars.bottom, ime.bottom);
            v.setPadding(bars.left, bars.top, bars.right, bottomPad);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(root);
    }

    /**
     * Smoked translucent glass card with delicate top specular border sheen.
     */
    public static Drawable glassCard(Context ctx, int cornerDp, boolean elevated) {
        GradientDrawable fill = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        Color.parseColor(elevated ? "#D9151B29" : "#BD10141F"),
                        Color.parseColor(elevated ? "#D40D111C" : "#B80A0D16")
                }
        );
        fill.setCornerRadius(dp(ctx, cornerDp));
        fill.setStroke(Math.max(1, dp(ctx, 1)), Color.parseColor(elevated ? "#2EFFFFFF" : "#1EFFFFFF"));

        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        Color.parseColor(elevated ? "#14FFFFFF" : "#0BFFFFFF"),
                        Color.TRANSPARENT
                }
        );
        sheen.setCornerRadius(dp(ctx, cornerDp));

        return new LayerDrawable(new Drawable[]{fill, sheen});
    }

    /**
     * Deep recessed smoked well for inputs, code blocks, and orb preview stage.
     */
    public static Drawable glassWell(Context ctx, int cornerDp) {
        GradientDrawable well = new GradientDrawable();
        well.setColor(Color.parseColor("#B806080E"));
        well.setCornerRadius(dp(ctx, cornerDp));
        well.setStroke(Math.max(1, dp(ctx, 1)), Color.parseColor("#18FFFFFF"));
        return well;
    }

    /**
     * Floating Frosted Dock capsule (e.g. Segmented control bar or bottom chat composer).
     */
    public static Drawable glassCapsule(Context ctx, boolean active) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        Color.parseColor(active ? "#33FFFFFF" : "#12FFFFFF"),
                        Color.parseColor(active ? "#1EFFFFFF" : "#08FFFFFF")
                }
        );
        g.setCornerRadius(dp(ctx, 99));
        g.setStroke(Math.max(1, dp(ctx, 1)), Color.parseColor(active ? "#48FFFFFF" : "#1CFFFFFF"));
        return g;
    }

    /**
     * Crisp Pearl-White luminous CTA background (matches flagship spatial UI primary actions).
     */
    public static Drawable pearlCta(Context ctx, int cornerDp) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#FFFFFF"), Color.parseColor("#DCE3F0")}
        );
        g.setCornerRadius(dp(ctx, cornerDp));
        return g;
    }

    /**
     * Clean flat button without Android's legacy drop shadow / grey ripple clunk.
     */
    public static Button makeGlassButton(Context ctx, String text, int textSizeSp, boolean primaryPearl) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setElevation(0f);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setTypeface(FONT_MEDIUM);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        b.setGravity(Gravity.CENTER);
        if (primaryPearl) {
            b.setBackground(pearlCta(ctx, 99));
            b.setTextColor(TEXT_DARK_INK);
        } else {
            b.setBackground(glassCapsule(ctx, false));
            b.setTextColor(TEXT_PRIMARY);
        }
        return b;
    }

    public static int dp(Context ctx, int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }
}
