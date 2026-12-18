package com.glowwrite.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.EnumMap;
import java.util.Map;

/**
 * Translucent Spatial Glass Spotlight overlay triggered when tapping the floating orb.
 * Keeps AICore foreground execution compliant while offering a clean draggable glass tray.
 */
public class RewriteActivity extends AppCompatActivity {

    public static final String EXTRA_DRAFT_TEXT = "extra_draft_text";
    private static volatile boolean activityOpen = false;

    public static boolean isOpen() {
        return activityOpen;
    }

    private GeminiRewriteEngine rewriteEngine;
    private GlowOrbView miniOrb;
    private EditText draftInput;
    private TextView statusText;
    private TextView outputText;
    private Button replaceBtn;
    private Button copyBtn;
    private Button retryBtn;
    private Button modelSwitchBtn;
    private final Map<GeminiRewriteEngine.Mode, Button> modeButtons = new EnumMap<>(GeminiRewriteEngine.Mode.class);

    private GeminiRewriteEngine.Mode currentMode = GeminiRewriteEngine.Mode.SMART_FIX;
    private String currentOutputText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);

        rewriteEngine = new GeminiRewriteEngine(this);
        activityOpen = true;
        String initialDraft = getIntent().getStringExtra(EXTRA_DRAFT_TEXT);
        if (initialDraft == null) initialDraft = "";

        buildUi(initialDraft.trim());
        updateModeButtonsUi();
        updateModelSwitchUi();

        if (!initialDraft.trim().isEmpty()) {
            runRewrite(currentMode);
        } else {
            statusText.setText("Type Hinglish or rough English above, then choose a style");
            outputText.setText("Example: \"kal office nahi aa paunga urgent kam h bro\"");
            setActionButtonsEnabled(false);
        }
    }

    @Override
    protected void onDestroy() {
        activityOpen = false;
        if (rewriteEngine != null) {
            rewriteEngine.shutdown();
            rewriteEngine = null;
        }
        super.onDestroy();
    }

    private void buildUi(String initialDraft) {
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(Color.parseColor("#88020307"));
        scrim.setOnClickListener(v -> closeCleanly());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(10), dp(16), dp(16));
        card.setBackground(GlassUi.glassCard(this, 26, true));
        card.setClickable(true);

        // Minimal Spatial Drag Handle Pill
        LinearLayout handleWrap = new LinearLayout(this);
        handleWrap.setOrientation(LinearLayout.VERTICAL);
        handleWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        handleWrap.setPadding(0, dp(2), 0, dp(9));

        View dragPill = new View(this);
        android.graphics.drawable.GradientDrawable pillBg = new android.graphics.drawable.GradientDrawable();
        pillBg.setColor(Color.parseColor("#38FFFFFF"));
        pillBg.setCornerRadius(dp(99));
        dragPill.setBackground(pillBg);
        handleWrap.addView(dragPill, new LinearLayout.LayoutParams(dp(36), dp(3)));
        card.addView(handleWrap);

        // Clean Glass Header
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        miniOrb = new GlowOrbView(this);
        head.addView(miniOrb, new LinearLayout.LayoutParams(dp(34), dp(34)));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(10), 0, dp(8), 0);

        TextView titleTv = new TextView(this);
        titleTv.setText("AuraType");
        titleTv.setTextColor(GlassUi.TEXT_PRIMARY);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        titleTv.setTypeface(GlassUi.FONT_MEDIUM);
        titleTv.setLetterSpacing(-0.01f);

        statusText = new TextView(this);
        statusText.setText("On-Device Offline AI");
        statusText.setTextColor(GlassUi.TEXT_MUTED);
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);

        titleCol.addView(titleTv);
        titleCol.addView(statusText);
        head.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        modelSwitchBtn = GlassUi.makeGlassButton(this, "Nano ⇄", 11, false);
        modelSwitchBtn.setPadding(dp(10), 0, dp(10), 0);
        modelSwitchBtn.setOnClickListener(v -> toggleRewriteModel());
        LinearLayout.LayoutParams msLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(28));
        msLp.rightMargin = dp(6);
        head.addView(modelSwitchBtn, msLp);

        Button closeBtn = GlassUi.makeGlassButton(this, "✕", 12, false);
        closeBtn.setOnClickListener(v -> closeCleanly());
        head.addView(closeBtn, new LinearLayout.LayoutParams(dp(30), dp(30)));
        card.addView(head);

        // Recessed Draft Well
        draftInput = new EditText(this);
        draftInput.setText(initialDraft);
        draftInput.setHint("Type Hinglish or rough English...");
        draftInput.setHintTextColor(GlassUi.TEXT_MUTED);
        draftInput.setTextColor(GlassUi.TEXT_SECONDARY);
        draftInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        draftInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        draftInput.setMaxLines(3);
        draftInput.setPadding(dp(13), dp(10), dp(13), dp(10));
        draftInput.setBackground(GlassUi.glassWell(this, 16));
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = dp(10);
        card.addView(draftInput, drLp);

        // Glass Style Pills
        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (GeminiRewriteEngine.Mode m : GeminiRewriteEngine.Mode.values()) {
            Button btn = GlassUi.makeGlassButton(this, m.label, 11, false);
            btn.setPadding(dp(13), 0, dp(13), 0);
            btn.setOnClickListener(v -> {
                currentMode = m;
                updateModeButtonsUi();
                runRewrite(m);
            });
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(31));
            bLp.rightMargin = dp(6);
            chipsRow.addView(btn, bLp);
            modeButtons.put(m, btn);
        }
        chipsScroll.addView(chipsRow);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        scLp.topMargin = dp(10);
        card.addView(chipsScroll, scLp);

        // Suggestion Result Well
        outputText = new TextView(this);
        outputText.setTextColor(GlassUi.TEXT_PRIMARY);
        outputText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        outputText.setLineSpacing(0f, 1.28f);
        outputText.setPadding(dp(14), dp(12), dp(14), dp(12));
        outputText.setBackground(GlassUi.glassWell(this, 18));
        outputText.setMinHeight(dp(64));
        LinearLayout.LayoutParams outLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        outLp.topMargin = dp(10);
        card.addView(outputText, outLp);

        // Action Row (Luminous Pearl Replace CTA + Secondary Glass Copy & Retry)
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        replaceBtn = GlassUi.makeGlassButton(this, "Replace", 12, true);
        replaceBtn.setOnClickListener(v -> applyAndReturn());

        copyBtn = GlassUi.makeGlassButton(this, "Copy", 12, false);
        copyBtn.setOnClickListener(v -> {
            copyToClipboard(currentOutputText);
            Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
        });

        retryBtn = GlassUi.makeGlassButton(this, "Retry", 12, false);
        retryBtn.setOnClickListener(v -> runRewrite(currentMode));

        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, dp(40), 1.35f);
        LinearLayout.LayoutParams a2 = new LinearLayout.LayoutParams(0, dp(40), 0.9f);
        a2.leftMargin = dp(7);
        LinearLayout.LayoutParams a3 = new LinearLayout.LayoutParams(0, dp(40), 0.9f);
        a3.leftMargin = dp(7);
        actions.addView(replaceBtn, a1);
        actions.addView(copyBtn, a2);
        actions.addView(retryBtn, a3);

        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actLp.topMargin = dp(12);
        card.addView(actions, actLp);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int cardWidth = Math.min(dm.widthPixels - dp(22), dp(382));
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                cardWidth, FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.TOP | Gravity.START;
        SharedPreferences prefs = getSharedPreferences("auratype_orb_prefs", MODE_PRIVATE);
        int defaultX = Math.max(dp(11), (dm.widthPixels - cardWidth) / 2);
        cardLp.leftMargin = Math.max(0, Math.min(dm.widthPixels - cardWidth, prefs.getInt("tray_x", defaultX)));
        cardLp.topMargin = Math.max(dp(20), Math.min(dm.heightPixels - dp(220), prefs.getInt("tray_y", dp(48))));
        scrim.addView(card, cardLp);

        View.OnTouchListener trayDragListener = new View.OnTouchListener() {
            private float downX, downY;
            private int startLeft, startTop;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startLeft = cardLp.leftMargin;
                        startTop = cardLp.topMargin;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        DisplayMetrics m = getResources().getDisplayMetrics();
                        int cw = card.getWidth() > 0 ? card.getWidth() : cardWidth;
                        int ch = card.getHeight() > 0 ? card.getHeight() : dp(280);
                        int maxX = Math.max(0, m.widthPixels - cw);
                        int maxY = Math.max(dp(20), m.heightPixels - ch - dp(16));
                        cardLp.leftMargin = Math.max(0, Math.min(maxX, Math.round(startLeft + (event.getRawX() - downX))));
                        cardLp.topMargin = Math.max(dp(20), Math.min(maxY, Math.round(startTop + (event.getRawY() - downY))));
                        card.setLayoutParams(cardLp);
                        return true;
                    case MotionEvent.ACTION_UP:
                        prefs.edit()
                                .putInt("tray_x", cardLp.leftMargin)
                                .putInt("tray_y", cardLp.topMargin)
                                .apply();
                        return true;
                    default:
                        return false;
                }
            }
        };
        handleWrap.setOnTouchListener(trayDragListener);
        head.setOnTouchListener(trayDragListener);

        setContentView(scrim);
    }

    private void runRewrite(GeminiRewriteEngine.Mode mode) {
        String draft = draftInput.getText() != null ? draftInput.getText().toString().trim() : "";
        if (draft.isEmpty()) {
            statusText.setText("Enter some text above first");
            outputText.setText("Type Hinglish or rough English in the draft box above.");
            setActionButtonsEnabled(false);
            return;
        }

        currentOutputText = "";
        miniOrb.setThinking(true);
        String activeModel = rewriteEngine != null ? rewriteEngine.getActiveModelShortLabel() : "Gemini Nano";
        statusText.setText(mode.label + " · " + activeModel + "...");
        outputText.setText("Rewriting locally on " + activeModel + "...");
        setActionButtonsEnabled(false);

        rewriteEngine.rewrite(draft, mode, new GeminiRewriteEngine.RewriteCallback() {
            @Override
            public void onChunk(String partialText) {
                runOnUiThread(() -> {
                    if (!isFinishing() && partialText != null && !partialText.isEmpty()) {
                        outputText.setText(partialText);
                    }
                });
            }

            @Override
            public void onResult(boolean ok, String rewrittenText, String errorOrInfo, long elapsedMs) {
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    miniOrb.setThinking(false);
                    if (!ok) {
                        statusText.setText("Error");
                        outputText.setText(errorOrInfo != null && !errorOrInfo.isEmpty()
                                ? errorOrInfo
                                : "Could not rewrite text.");
                        setActionButtonsEnabled(false);
                        return;
                    }
                    currentOutputText = rewrittenText;
                    outputText.setText(rewrittenText);
                    String engineInfo = (errorOrInfo != null && !errorOrInfo.isEmpty())
                            ? errorOrInfo
                            : "Offline";
                    statusText.setText(mode.label + " · " + elapsedMs + " ms · " + engineInfo);
                    setActionButtonsEnabled(true);
                });
            }
        });
    }

    private void applyAndReturn() {
        if (currentOutputText.isEmpty()) return;
        copyToClipboard(currentOutputText);
        GlowAccessibilityService.scheduleApplyText(currentOutputText);
        closeCleanly();
    }

    private void closeCleanly() {
        activityOpen = false;
        finishAndRemoveTask();
        overridePendingTransition(0, 0);
        GlowAccessibilityService.requestRefreshOverlay();
    }

    @Override
    public void onBackPressed() {
        closeCleanly();
    }

    private void copyToClipboard(String text) {
        if (text == null || text.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("AuraType", text));
        }
    }

    private void setActionButtonsEnabled(boolean ready) {
        if (replaceBtn != null) {
            replaceBtn.setEnabled(ready);
            replaceBtn.setAlpha(ready ? 1f : 0.40f);
        }
        if (copyBtn != null) {
            copyBtn.setEnabled(ready);
            copyBtn.setAlpha(ready ? 1f : 0.40f);
        }
    }

    private void updateModeButtonsUi() {
        for (Map.Entry<GeminiRewriteEngine.Mode, Button> e : modeButtons.entrySet()) {
            boolean active = e.getKey() == currentMode;
            e.getValue().setBackground(GlassUi.glassCapsule(this, active));
            e.getValue().setTextColor(active ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
        }
    }

    private void updateModelSwitchUi() {
        if (modelSwitchBtn == null || rewriteEngine == null) return;
        boolean useLiteRt = rewriteEngine.isLiteRtSelected();
        String label = useLiteRt ? rewriteEngine.getLiteRtShortName() + " ⇄" : "Nano ⇄";
        modelSwitchBtn.setText(label);
        modelSwitchBtn.setBackground(GlassUi.glassCapsule(this, useLiteRt));
        modelSwitchBtn.setTextColor(useLiteRt ? GlassUi.ACCENT_EMERALD : GlassUi.TEXT_PRIMARY);
    }

    private void toggleRewriteModel() {
        if (rewriteEngine == null) return;
        boolean currentlyLiteRt = rewriteEngine.isLiteRtSelected();
        if (!currentlyLiteRt && !rewriteEngine.isLiteRtConfigured()) {
            Toast.makeText(
                    this,
                    "Import a .litertlm model in AuraType Setup first (using Gemini Nano).",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }
        String next = currentlyLiteRt
                ? GeminiRewriteEngine.ENGINE_AICORE
                : GeminiRewriteEngine.ENGINE_LITERT;
        rewriteEngine.setActiveEngine(next);
        updateModelSwitchUi();
        Toast.makeText(this, "Switched to " + rewriteEngine.getActiveModelShortLabel(), Toast.LENGTH_SHORT).show();
        String draft = draftInput != null && draftInput.getText() != null
                ? draftInput.getText().toString().trim()
                : "";
        if (!draft.isEmpty()) {
            runRewrite(currentMode);
        }
    }

    private int dp(int v) {
        return GlassUi.dp(this, v);
    }
}
