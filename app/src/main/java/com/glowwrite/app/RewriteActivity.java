package com.glowwrite.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Translucent Spatial Glass Spotlight overlay triggered from:
 * 1. Floating Orb tap (with draft text & optional visible chat context for Smart Replies)
 * 2. System text selection menu (`ACTION_PROCESS_TEXT`)
 * 3. Read Screen Vision (`takeScreenshot()` -> Gemma 4 / Nano Vision)
 * Features a distinct obsidian Model Switcher dropdown pill, Custom Presets,
 * word-level Diff view, Original undo, and instant Stop.
 */
public class RewriteActivity extends AppCompatActivity {

    public static final String EXTRA_DRAFT_TEXT = "extra_draft_text";
    public static final String EXTRA_CONTEXT_TEXT = "extra_context_text";
    public static final String EXTRA_SCREEN_VISION = "extra_screen_vision";

    private static final String SPECIAL_SMART_REPLY = "SMART_REPLY";
    private static final String SPECIAL_CUSTOM = "CUSTOM";

    private static volatile boolean activityOpen = false;

    public static boolean isOpen() {
        return activityOpen;
    }

    private GeminiRewriteEngine rewriteEngine;
    private GlowOrbView miniOrb;
    private EditText draftInput;
    private LinearLayout screenPreviewBar;
    private ImageView screenPreviewThumb;
    private LinearLayout customPromptRow;
    private EditText customPromptInput;
    private TextView statusText;
    private LinearLayout smartReplyBox;
    private EditText outputEdit;
    private TextView diffTextView;
    private Button diffToggleBtn;
    private Button undoOriginalBtn;
    private Button replaceBtn;
    private Button copyBtn;
    private Button retryOrStopBtn;
    private Button smartReplyChipBtn;
    private Button customChipBtn;

    // Distinct obsidian Model Switcher dropdown pill in header
    private LinearLayout modelSelectorPill;
    private View modelSelectorDot;
    private TextView modelSelectorNameTv;

    private final Map<GeminiRewriteEngine.Mode, Button> modeButtons = new EnumMap<>(GeminiRewriteEngine.Mode.class);
    private final Map<String, Button> customPresetButtons = new LinkedHashMap<>();
    private final Map<String, Button> screenPromptButtons = new LinkedHashMap<>();

    private GeminiRewriteEngine.Mode currentMode = GeminiRewriteEngine.Mode.SMART_FIX;
    private String activeSpecialMode = "";
    private String activeCustomPresetId = "";
    private String activeScreenPrompt = "Explain what is shown on this screen clearly and concisely.";
    private String originalDraftText = "";
    private String chatContext = "";
    private Bitmap screenBitmap = null;
    private boolean screenVisionMode = false;
    private boolean isProcessText = false;
    private boolean isProcessTextReadOnly = false;
    private boolean showingDiff = false;
    private boolean isGenerating = false;
    private long uiRequestSeq = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);

        rewriteEngine = new GeminiRewriteEngine(this);
        activityOpen = true;

        Intent launchIntent = getIntent();
        String initialDraft = "";
        if (Intent.ACTION_PROCESS_TEXT.equals(launchIntent.getAction())) {
            isProcessText = true;
            isProcessTextReadOnly = launchIntent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false);
            CharSequence selected = launchIntent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
            if (selected != null) initialDraft = selected.toString();
        } else {
            screenVisionMode = launchIntent.getBooleanExtra(EXTRA_SCREEN_VISION, false);
            if (screenVisionMode) {
                screenBitmap = ScreenCaptureHolder.consume();
                if (screenBitmap == null) {
                    screenVisionMode = false;
                }
            }
            String d = launchIntent.getStringExtra(EXTRA_DRAFT_TEXT);
            if (d != null) initialDraft = d;
            String ctx = launchIntent.getStringExtra(EXTRA_CONTEXT_TEXT);
            chatContext = ctx != null ? ctx.trim() : "";
        }

        originalDraftText = initialDraft.trim();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                closeCleanly();
            }
        });

        buildUi(originalDraftText);
        updateModeButtonsUi();
        updateModelSwitchUi();

        if (screenVisionMode && screenBitmap != null) {
            runScreenVision(activeScreenPrompt);
        } else if (!originalDraftText.isEmpty()) {
            runRewrite(currentMode);
        } else if (!chatContext.isEmpty()) {
            activeSpecialMode = SPECIAL_SMART_REPLY;
            updateModeButtonsUi();
            runSmartReplies();
        } else {
            statusText.setText("Type Hinglish or rough English above, then choose a style");
            outputEdit.setText("");
            outputEdit.setHint("Example: \"kal office nahi aa paunga urgent kam h bro\"");
            setActionButtonsEnabled(false);
        }
    }

    @Override
    protected void onDestroy() {
        activityOpen = false;
        if (screenBitmap != null && !screenBitmap.isRecycled()) {
            screenBitmap.recycle();
            screenBitmap = null;
        }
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
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.parseColor("#38FFFFFF"));
        pillBg.setCornerRadius(dp(99));
        dragPill.setBackground(pillBg);
        handleWrap.addView(dragPill, new LinearLayout.LayoutParams(dp(36), dp(3)));
        card.addView(handleWrap);

        // Clean Glass Header with distinct Model Switcher Dropdown Pill
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        miniOrb = new GlowOrbView(this);
        head.addView(miniOrb, new LinearLayout.LayoutParams(dp(32), dp(32)));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(9), 0, dp(6), 0);

        TextView titleTv = new TextView(this);
        titleTv.setText(screenVisionMode ? "Screen Vision" : "AuraType");
        titleTv.setTextColor(GlassUi.TEXT_PRIMARY);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        titleTv.setTypeface(GlassUi.FONT_MEDIUM);

        statusText = new TextView(this);
        statusText.setText("On-Device Offline AI");
        statusText.setTextColor(GlassUi.TEXT_MUTED);
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        statusText.setMaxLines(1);

        titleCol.addView(titleTv);
        titleCol.addView(statusText);
        head.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Distinct Obsidian Model Selector Dropdown Pill
        modelSelectorPill = new LinearLayout(this);
        modelSelectorPill.setOrientation(LinearLayout.HORIZONTAL);
        modelSelectorPill.setGravity(Gravity.CENTER_VERTICAL);
        modelSelectorPill.setPadding(dp(9), dp(5), dp(8), dp(5));
        modelSelectorPill.setOnClickListener(v -> showModelSwitcherDialog());

        modelSelectorDot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.rightMargin = dp(6);
        modelSelectorPill.addView(modelSelectorDot, dotLp);

        modelSelectorNameTv = new TextView(this);
        modelSelectorNameTv.setText("Nano");
        modelSelectorNameTv.setTextColor(GlassUi.TEXT_PRIMARY);
        modelSelectorNameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        modelSelectorNameTv.setTypeface(GlassUi.FONT_MEDIUM);
        modelSelectorPill.addView(modelSelectorNameTv);

        TextView chev = new TextView(this);
        chev.setText(" ▾");
        chev.setTextColor(GlassUi.TEXT_SECONDARY);
        chev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        modelSelectorPill.addView(chev);

        LinearLayout.LayoutParams msLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        msLp.rightMargin = dp(6);
        head.addView(modelSelectorPill, msLp);

        if (!screenVisionMode && !isProcessText && GlowAccessibilityService.canCaptureScreen()) {
            Button screenBtn = GlassUi.makeGlassButton(this, "Screen", 10, false);
            screenBtn.setPadding(dp(9), 0, dp(9), 0);
            screenBtn.setOnClickListener(v -> {
                closeCleanly();
                GlowAccessibilityService.captureScreenAndOpenRewrite();
            });
            LinearLayout.LayoutParams scrLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(28));
            scrLp.rightMargin = dp(6);
            head.addView(screenBtn, scrLp);
        }

        Button closeBtn = GlassUi.makeGlassButton(this, "✕", 12, false);
        closeBtn.setOnClickListener(v -> closeCleanly());
        head.addView(closeBtn, new LinearLayout.LayoutParams(dp(28), dp(28)));
        card.addView(head);

        // Screen Preview Bar (only in Screen Vision mode)
        if (screenVisionMode && screenBitmap != null) {
            screenPreviewBar = new LinearLayout(this);
            screenPreviewBar.setOrientation(LinearLayout.HORIZONTAL);
            screenPreviewBar.setGravity(Gravity.CENTER_VERTICAL);
            screenPreviewBar.setPadding(dp(8), dp(7), dp(10), dp(7));
            screenPreviewBar.setBackground(GlassUi.glassWell(this, 14));

            screenPreviewThumb = new ImageView(this);
            screenPreviewThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            screenPreviewThumb.setImageBitmap(screenBitmap);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(dp(44), dp(44));
            stLp.rightMargin = dp(10);
            screenPreviewBar.addView(screenPreviewThumb, stLp);

            TextView sLabel = new TextView(this);
            sLabel.setText("Screen captured offline · Choose an action below");
            sLabel.setTextColor(GlassUi.TEXT_SECONDARY);
            sLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            screenPreviewBar.addView(sLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout.LayoutParams spbLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            spbLp.topMargin = dp(10);
            card.addView(screenPreviewBar, spbLp);
        }

        // Recessed Draft Well (hidden in Screen Vision mode unless user switches to custom)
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
        draftInput.setVisibility(screenVisionMode ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = dp(10);
        card.addView(draftInput, drLp);

        // Mode Chips Strip (pure modes & custom presets — model switcher lives cleanly in header)
        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);

        if (screenVisionMode) {
            String[][] screenActions = new String[][]{
                    {"Explain", "Explain what is shown on this screen clearly and concisely."},
                    {"Summarize", "Summarize the key points visible on this screen as brief bullet points."},
                    {"Translate", "Translate all visible text on this screen into natural English."},
                    {"Extract Text", "Extract the important text, dates, numbers, or action items from this screen."}
            };
            for (String[] act : screenActions) {
                Button b = GlassUi.makeGlassButton(this, act[0], 11, false);
                b.setPadding(dp(13), 0, dp(13), 0);
                b.setOnClickListener(v -> {
                    activeSpecialMode = "";
                    activeScreenPrompt = act[1];
                    customPromptRow.setVisibility(View.GONE);
                    updateModeButtonsUi();
                    runScreenVision(act[1]);
                });
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, dp(31));
                bLp.rightMargin = dp(6);
                chipsRow.addView(b, bLp);
                screenPromptButtons.put(act[1], b);
            }
        } else {
            if (!chatContext.isEmpty()) {
                smartReplyChipBtn = GlassUi.makeGlassButton(this, "Smart Reply", 11, false);
                smartReplyChipBtn.setPadding(dp(13), 0, dp(13), 0);
                smartReplyChipBtn.setOnClickListener(v -> {
                    activeSpecialMode = SPECIAL_SMART_REPLY;
                    activeCustomPresetId = "";
                    customPromptRow.setVisibility(View.GONE);
                    updateModeButtonsUi();
                    runSmartReplies();
                });
                LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, dp(31));
                srLp.rightMargin = dp(6);
                chipsRow.addView(smartReplyChipBtn, srLp);
            }

            for (GeminiRewriteEngine.Mode m : GeminiRewriteEngine.Mode.values()) {
                Button btn = GlassUi.makeGlassButton(this, m.label, 11, false);
                btn.setPadding(dp(13), 0, dp(13), 0);
                btn.setOnClickListener(v -> {
                    activeSpecialMode = "";
                    activeCustomPresetId = "";
                    currentMode = m;
                    customPromptRow.setVisibility(View.GONE);
                    smartReplyBox.setVisibility(View.GONE);
                    updateModeButtonsUi();
                    runRewrite(m);
                });
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, dp(31));
                bLp.rightMargin = dp(6);
                chipsRow.addView(btn, bLp);
                modeButtons.put(m, btn);
            }

            for (PresetStore.CustomPreset cp : PresetStore.load(this)) {
                Button btn = GlassUi.makeGlassButton(this, cp.label, 11, false);
                btn.setPadding(dp(13), 0, dp(13), 0);
                btn.setOnClickListener(v -> {
                    activeSpecialMode = "";
                    activeCustomPresetId = cp.id;
                    customPromptRow.setVisibility(View.GONE);
                    smartReplyBox.setVisibility(View.GONE);
                    updateModeButtonsUi();
                    runCustomPreset(cp);
                });
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, dp(31));
                bLp.rightMargin = dp(6);
                chipsRow.addView(btn, bLp);
                customPresetButtons.put(cp.id, btn);
            }
        }

        customChipBtn = GlassUi.makeGlassButton(this, "Custom...", 11, false);
        customChipBtn.setPadding(dp(13), 0, dp(13), 0);
        customChipBtn.setOnClickListener(v -> {
            activeSpecialMode = SPECIAL_CUSTOM;
            activeCustomPresetId = "";
            if (smartReplyBox != null) smartReplyBox.setVisibility(View.GONE);
            customPromptRow.setVisibility(View.VISIBLE);
            updateModeButtonsUi();
            customPromptInput.requestFocus();
        });
        chipsRow.addView(customChipBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(31)));

        chipsScroll.addView(chipsRow);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        scLp.topMargin = dp(10);
        card.addView(chipsScroll, scLp);

        // Collapsible Custom Instruction Row
        customPromptRow = new LinearLayout(this);
        customPromptRow.setOrientation(LinearLayout.HORIZONTAL);
        customPromptRow.setGravity(Gravity.CENTER_VERTICAL);
        customPromptRow.setVisibility(View.GONE);

        customPromptInput = new EditText(this);
        customPromptInput.setHint(screenVisionMode
                ? "Ask anything about this screen..."
                : "e.g. translate to Hindi, make it confident...");
        customPromptInput.setHintTextColor(GlassUi.TEXT_MUTED);
        customPromptInput.setTextColor(GlassUi.TEXT_PRIMARY);
        customPromptInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        customPromptInput.setSingleLine(true);
        customPromptInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        customPromptInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        customPromptInput.setBackground(GlassUi.glassWell(this, 14));
        customPromptInput.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_GO) {
                runCustomInstruction();
                return true;
            }
            return false;
        });

        Button customGoBtn = GlassUi.makeGlassButton(this, "Run", 11, true);
        customGoBtn.setPadding(dp(12), 0, dp(12), 0);
        customGoBtn.setOnClickListener(v -> runCustomInstruction());

        customPromptRow.addView(customPromptInput, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(34));
        goLp.leftMargin = dp(6);
        customPromptRow.addView(customGoBtn, goLp);

        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cpLp.topMargin = dp(8);
        card.addView(customPromptRow, cpLp);

        // 1-Tap Smart Reply Suggestions Container
        smartReplyBox = new LinearLayout(this);
        smartReplyBox.setOrientation(LinearLayout.VERTICAL);
        smartReplyBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams srbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srbLp.topMargin = dp(8);
        card.addView(smartReplyBox, srbLp);

        // Compact Diff & Original Undo Row (only when we have an original draft)
        if (!screenVisionMode) {
            LinearLayout utilRow = new LinearLayout(this);
            utilRow.setOrientation(LinearLayout.HORIZONTAL);
            utilRow.setGravity(Gravity.END);

            diffToggleBtn = GlassUi.makeGlassButton(this, "Diff", 10, false);
            diffToggleBtn.setPadding(dp(11), 0, dp(11), 0);
            diffToggleBtn.setOnClickListener(v -> toggleDiffView());

            undoOriginalBtn = GlassUi.makeGlassButton(this, "Original", 10, false);
            undoOriginalBtn.setPadding(dp(11), 0, dp(11), 0);
            undoOriginalBtn.setOnClickListener(v -> restoreOriginalDraft());

            LinearLayout.LayoutParams u1 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(24));
            u1.rightMargin = dp(6);
            LinearLayout.LayoutParams u2 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(24));
            utilRow.addView(diffToggleBtn, u1);
            utilRow.addView(undoOriginalBtn, u2);

            LinearLayout.LayoutParams urLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            urLp.topMargin = dp(8);
            card.addView(utilRow, urLp);
        }

        // Bounded Scrollable & Editable Suggestion Result Well (+ Diff view)
        ScrollView outputScroll = new ScrollView(this) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int maxH = dp(185);
                int constrained = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST);
                super.onMeasure(widthMeasureSpec, constrained);
            }
        };
        outputScroll.setBackground(GlassUi.glassWell(this, 18));

        FrameLayout outputFrame = new FrameLayout(this);
        outputEdit = new EditText(this);
        outputEdit.setTextColor(GlassUi.TEXT_PRIMARY);
        outputEdit.setHintTextColor(GlassUi.TEXT_MUTED);
        outputEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        outputEdit.setLineSpacing(0f, 1.28f);
        outputEdit.setPadding(dp(14), dp(12), dp(14), dp(12));
        outputEdit.setBackground(null);
        outputEdit.setMinHeight(dp(64));
        outputEdit.setGravity(Gravity.TOP | Gravity.START);
        outputEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        outputEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!isGenerating) {
                    boolean ready = s != null && !s.toString().trim().isEmpty();
                    setActionButtonsEnabled(ready);
                }
            }
        });

        diffTextView = new TextView(this);
        diffTextView.setTextColor(GlassUi.TEXT_PRIMARY);
        diffTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        diffTextView.setLineSpacing(0f, 1.32f);
        diffTextView.setPadding(dp(14), dp(12), dp(14), dp(12));
        diffTextView.setVisibility(View.GONE);

        outputFrame.addView(outputEdit, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        outputFrame.addView(diffTextView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        outputScroll.addView(outputFrame);

        LinearLayout.LayoutParams outLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        outLp.topMargin = dp(screenVisionMode ? 10 : 6);
        card.addView(outputScroll, outLp);

        // Action Row
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        String primaryLabel = (screenVisionMode || (isProcessText && isProcessTextReadOnly))
                ? "Copy & Close"
                : "Replace";
        replaceBtn = GlassUi.makeGlassButton(this, primaryLabel, 12, true);
        replaceBtn.setOnClickListener(v -> applyAndReturn());

        copyBtn = GlassUi.makeGlassButton(this, "Copy", 12, false);
        copyBtn.setOnClickListener(v -> {
            String out = getCurrentOutputText();
            if (!out.isEmpty()) {
                copyToClipboard(out);
                Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
            }
        });

        retryOrStopBtn = GlassUi.makeGlassButton(this, "Retry", 12, false);
        retryOrStopBtn.setOnClickListener(v -> {
            if (isGenerating) {
                stopActiveGeneration();
            } else {
                rerunActiveOperation();
            }
        });

        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, dp(40), 1.35f);
        LinearLayout.LayoutParams a2 = new LinearLayout.LayoutParams(0, dp(40), 0.9f);
        a2.leftMargin = dp(7);
        LinearLayout.LayoutParams a3 = new LinearLayout.LayoutParams(0, dp(40), 0.9f);
        a3.leftMargin = dp(7);
        actions.addView(replaceBtn, a1);
        actions.addView(copyBtn, a2);
        actions.addView(retryOrStopBtn, a3);

        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actLp.topMargin = dp(12);
        card.addView(actions, actLp);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int cardWidth = Math.min(dm.widthPixels - dp(22), dp(392));
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                cardWidth, FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.TOP | Gravity.START;
        SharedPreferences prefs = getSharedPreferences("auratype_orb_prefs", MODE_PRIVATE);
        int defaultX = Math.max(dp(11), (dm.widthPixels - cardWidth) / 2);
        cardLp.leftMargin = Math.max(0, Math.min(dm.widthPixels - cardWidth, prefs.getInt("tray_x", defaultX)));
        cardLp.topMargin = Math.max(dp(20), Math.min(dm.heightPixels - dp(250), prefs.getInt("tray_y", dp(48))));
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

    private void toggleDiffView() {
        String out = getCurrentOutputText();
        if (out.isEmpty()) return;
        showingDiff = !showingDiff;
        if (showingDiff) {
            String base = !originalDraftText.isEmpty()
                    ? originalDraftText
                    : (draftInput.getText() != null ? draftInput.getText().toString().trim() : "");
            diffTextView.setText(DiffFormatter.formatDiff(base, out));
            diffTextView.setVisibility(View.VISIBLE);
            outputEdit.setVisibility(View.GONE);
            diffToggleBtn.setBackground(GlassUi.glassCapsule(this, true));
            diffToggleBtn.setTextColor(GlassUi.ACCENT_EMERALD);
        } else {
            diffTextView.setVisibility(View.GONE);
            outputEdit.setVisibility(View.VISIBLE);
            diffToggleBtn.setBackground(GlassUi.glassCapsule(this, false));
            diffToggleBtn.setTextColor(GlassUi.TEXT_PRIMARY);
        }
    }

    private void exitDiffView() {
        if (!showingDiff) return;
        showingDiff = false;
        if (diffTextView != null) diffTextView.setVisibility(View.GONE);
        if (outputEdit != null) outputEdit.setVisibility(View.VISIBLE);
        if (diffToggleBtn != null) {
            diffToggleBtn.setBackground(GlassUi.glassCapsule(this, false));
            diffToggleBtn.setTextColor(GlassUi.TEXT_PRIMARY);
        }
    }

    private void restoreOriginalDraft() {
        String base = !originalDraftText.isEmpty()
                ? originalDraftText
                : (draftInput.getText() != null ? draftInput.getText().toString().trim() : "");
        if (base.isEmpty()) {
            Toast.makeText(this, "No original draft to restore.", Toast.LENGTH_SHORT).show();
            return;
        }
        exitDiffView();
        outputEdit.setText(base);
        outputEdit.setSelection(base.length());
        setActionButtonsEnabled(true);
        statusText.setText("Restored original draft");
        Toast.makeText(this, "Original draft restored", Toast.LENGTH_SHORT).show();
    }

    private void rerunActiveOperation() {
        if (screenVisionMode && screenBitmap != null) {
            if (SPECIAL_CUSTOM.equals(activeSpecialMode)) {
                runCustomInstruction();
            } else {
                runScreenVision(activeScreenPrompt);
            }
        } else if (SPECIAL_SMART_REPLY.equals(activeSpecialMode)) {
            runSmartReplies();
        } else if (SPECIAL_CUSTOM.equals(activeSpecialMode)) {
            runCustomInstruction();
        } else if (!activeCustomPresetId.isEmpty()) {
            PresetStore.CustomPreset cp = PresetStore.findById(this, activeCustomPresetId);
            if (cp != null) runCustomPreset(cp);
            else runRewrite(currentMode);
        } else {
            runRewrite(currentMode);
        }
    }

    private void stopActiveGeneration() {
        uiRequestSeq++;
        if (rewriteEngine != null) {
            rewriteEngine.cancelCurrent();
        }
        setGeneratingUi(false);
        statusText.setText("Stopped");
    }

    private void setGeneratingUi(boolean generating) {
        isGenerating = generating;
        if (generating) exitDiffView();
        if (miniOrb != null) miniOrb.setThinking(generating);
        if (retryOrStopBtn != null) {
            retryOrStopBtn.setText(generating ? "Stop" : "Retry");
            retryOrStopBtn.setTextColor(generating ? GlassUi.ACCENT_DANGER : GlassUi.TEXT_PRIMARY);
        }
        if (generating) {
            setActionButtonsEnabled(false);
        } else {
            setActionButtonsEnabled(!getCurrentOutputText().isEmpty());
        }
    }

    private void runScreenVision(String prompt) {
        if (screenBitmap == null || screenBitmap.isRecycled()) return;
        final long reqId = ++uiRequestSeq;
        setGeneratingUi(true);
        String activeModel = rewriteEngine != null ? rewriteEngine.getActiveModelShortLabel() : "Gemma 4";
        statusText.setText("Screen · " + activeModel + "...");
        outputEdit.setText("");
        outputEdit.setHint("Reading screen with " + activeModel + " Vision...");
        rewriteEngine.analyzeScreen(screenBitmap, prompt, makeCallback(reqId, "Screen", false));
    }

    private void runRewrite(GeminiRewriteEngine.Mode mode) {
        String draft = draftInput.getText() != null ? draftInput.getText().toString().trim() : "";
        if (draft.isEmpty()) {
            statusText.setText("Enter some text above first");
            outputEdit.setText("");
            outputEdit.setHint("Type Hinglish or rough English in the draft box above.");
            setActionButtonsEnabled(false);
            return;
        }
        if (originalDraftText.isEmpty()) originalDraftText = draft;
        final long reqId = ++uiRequestSeq;
        setGeneratingUi(true);
        smartReplyBox.setVisibility(View.GONE);
        String activeModel = rewriteEngine != null ? rewriteEngine.getActiveModelShortLabel() : "Gemini Nano";
        statusText.setText(mode.label + " · " + activeModel + "...");
        outputEdit.setText("");
        outputEdit.setHint("Rewriting locally on " + activeModel + "...");

        rewriteEngine.rewrite(draft, mode, makeCallback(reqId, mode.label, false));
    }

    private void runCustomPreset(PresetStore.CustomPreset preset) {
        String draft = draftInput.getText() != null ? draftInput.getText().toString().trim() : "";
        if (draft.isEmpty()) {
            statusText.setText("Enter some text above first");
            outputEdit.setText("");
            outputEdit.setHint("Type text above to apply \"" + preset.label + "\".");
            setActionButtonsEnabled(false);
            return;
        }
        if (originalDraftText.isEmpty()) originalDraftText = draft;
        final long reqId = ++uiRequestSeq;
        setGeneratingUi(true);
        smartReplyBox.setVisibility(View.GONE);
        String activeModel = rewriteEngine != null ? rewriteEngine.getActiveModelShortLabel() : "Gemini Nano";
        statusText.setText(preset.label + " · " + activeModel + "...");
        outputEdit.setText("");
        outputEdit.setHint("Running \"" + preset.label + "\" on " + activeModel + "...");

        rewriteEngine.rewriteWithInstruction(draft, preset.instruction, makeCallback(reqId, preset.label, false));
    }

    private void runCustomInstruction() {
        String instr = customPromptInput.getText() != null ? customPromptInput.getText().toString().trim() : "";
        if (instr.isEmpty()) {
            Toast.makeText(this, "Enter an instruction first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (screenVisionMode && screenBitmap != null) {
            runScreenVision(instr);
            return;
        }
        String draft = draftInput.getText() != null ? draftInput.getText().toString().trim() : "";
        if (originalDraftText.isEmpty() && !draft.isEmpty()) originalDraftText = draft;
        final long reqId = ++uiRequestSeq;
        setGeneratingUi(true);
        smartReplyBox.setVisibility(View.GONE);
        String activeModel = rewriteEngine != null ? rewriteEngine.getActiveModelShortLabel() : "Gemini Nano";
        statusText.setText("Custom · " + activeModel + "...");
        outputEdit.setText("");
        outputEdit.setHint("Generating locally on " + activeModel + "...");

        rewriteEngine.rewriteWithInstruction(draft, instr, makeCallback(reqId, "Custom", false));
    }

    private void runSmartReplies() {
        if (chatContext.isEmpty()) {
            statusText.setText("No recent chat messages visible");
            return;
        }
        final long reqId = ++uiRequestSeq;
        setGeneratingUi(true);
        smartReplyBox.removeAllViews();
        smartReplyBox.setVisibility(View.GONE);
        String activeModel = rewriteEngine != null ? rewriteEngine.getActiveModelShortLabel() : "Gemini Nano";
        statusText.setText("Smart Reply · " + activeModel + "...");
        outputEdit.setText("");
        outputEdit.setHint("Generating 3 offline replies from visible chat...");

        rewriteEngine.suggestReplies(chatContext, makeCallback(reqId, "Smart Reply", true));
    }

    private GeminiRewriteEngine.RewriteCallback makeCallback(long reqId, String modeLabel, boolean parseReplyOptions) {
        return new GeminiRewriteEngine.RewriteCallback() {
            @Override
            public void onChunk(String partialText) {
                runOnUiThread(() -> {
                    if (isFinishing() || reqId != uiRequestSeq) return;
                    if (partialText != null && !partialText.isEmpty()) {
                        outputEdit.setText(partialText);
                    }
                });
            }

            @Override
            public void onResult(boolean ok, String rewrittenText, String errorOrInfo, long elapsedMs) {
                runOnUiThread(() -> {
                    if (isFinishing() || reqId != uiRequestSeq) return;
                    setGeneratingUi(false);
                    if (!ok) {
                        statusText.setText("Error");
                        outputEdit.setText("");
                        outputEdit.setHint(errorOrInfo != null && !errorOrInfo.isEmpty()
                                ? errorOrInfo
                                : "Could not rewrite text.");
                        setActionButtonsEnabled(false);
                        return;
                    }

                    if (parseReplyOptions) {
                        List<String> options = parseReplyLines(rewrittenText);
                        if (!options.isEmpty()) {
                            populateSmartReplyButtons(options);
                            outputEdit.setText(options.get(0));
                        } else {
                            outputEdit.setText(rewrittenText);
                        }
                    } else {
                        outputEdit.setText(rewrittenText);
                    }
                    String engineInfo = (errorOrInfo != null && !errorOrInfo.isEmpty())
                            ? errorOrInfo
                            : "Offline";
                    statusText.setText(modeLabel + " · " + elapsedMs + " ms · " + engineInfo);
                    setActionButtonsEnabled(!getCurrentOutputText().isEmpty());
                });
            }
        };
    }

    private List<String> parseReplyLines(String raw) {
        List<String> list = new ArrayList<>();
        if (raw == null) return list;
        for (String line : raw.split("\\r?\\n")) {
            String cleaned = line.trim()
                    .replaceFirst("^([0-9]+[.)]|[-*•])\\s*", "")
                    .replaceAll("^\"|\"$", "")
                    .trim();
            if (!cleaned.isEmpty()) {
                list.add(cleaned);
                if (list.size() >= 3) break;
            }
        }
        return list;
    }

    private void populateSmartReplyButtons(List<String> options) {
        smartReplyBox.removeAllViews();
        for (int i = 0; i < options.size(); i++) {
            final String reply = options.get(i);
            TextView pill = new TextView(this);
            pill.setText("↳  " + reply);
            pill.setTextColor(GlassUi.TEXT_PRIMARY);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            pill.setPadding(dp(12), dp(8), dp(12), dp(8));
            pill.setBackground(GlassUi.glassCapsule(this, i == 0));
            pill.setOnClickListener(v -> {
                exitDiffView();
                outputEdit.setText(reply);
                outputEdit.setSelection(reply.length());
                setActionButtonsEnabled(true);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = dp(5);
            smartReplyBox.addView(pill, lp);
        }
        smartReplyBox.setVisibility(View.VISIBLE);
    }

    private String getCurrentOutputText() {
        return outputEdit != null && outputEdit.getText() != null
                ? outputEdit.getText().toString().trim()
                : "";
    }

    private void applyAndReturn() {
        String text = getCurrentOutputText();
        if (text.isEmpty()) return;
        copyToClipboard(text);
        if (isProcessText) {
            if (!isProcessTextReadOnly) {
                Intent res = new Intent();
                res.putExtra(Intent.EXTRA_PROCESS_TEXT, text);
                setResult(RESULT_OK, res);
            } else {
                Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
            }
            closeCleanly();
            return;
        }
        if (screenVisionMode) {
            Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
            closeCleanly();
            return;
        }
        GlowAccessibilityService.scheduleApplyText(text);
        closeCleanly();
    }

    private void closeCleanly() {
        uiRequestSeq++;
        if (rewriteEngine != null) {
            rewriteEngine.cancelCurrent();
        }
        activityOpen = false;
        if (isProcessText) {
            finish();
        } else {
            finishAndRemoveTask();
        }
        overridePendingTransition(0, 0);
        GlowAccessibilityService.requestRefreshOverlay();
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
        if (diffToggleBtn != null) {
            diffToggleBtn.setEnabled(ready);
            diffToggleBtn.setAlpha(ready ? 1f : 0.40f);
        }
    }

    private void updateModeButtonsUi() {
        for (Map.Entry<GeminiRewriteEngine.Mode, Button> e : modeButtons.entrySet()) {
            boolean active = activeSpecialMode.isEmpty() && activeCustomPresetId.isEmpty() && e.getKey() == currentMode;
            e.getValue().setBackground(GlassUi.glassCapsule(this, active));
            e.getValue().setTextColor(active ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
        }
        for (Map.Entry<String, Button> e : customPresetButtons.entrySet()) {
            boolean active = e.getKey().equals(activeCustomPresetId);
            e.getValue().setBackground(GlassUi.glassCapsule(this, active));
            e.getValue().setTextColor(active ? GlassUi.ACCENT_ICE : GlassUi.TEXT_MUTED);
        }
        for (Map.Entry<String, Button> e : screenPromptButtons.entrySet()) {
            boolean active = activeSpecialMode.isEmpty() && e.getKey().equals(activeScreenPrompt);
            e.getValue().setBackground(GlassUi.glassCapsule(this, active));
            e.getValue().setTextColor(active ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
        }
        if (smartReplyChipBtn != null) {
            boolean active = SPECIAL_SMART_REPLY.equals(activeSpecialMode);
            smartReplyChipBtn.setBackground(GlassUi.glassCapsule(this, active));
            smartReplyChipBtn.setTextColor(active ? GlassUi.ACCENT_EMERALD : GlassUi.TEXT_MUTED);
        }
        if (customChipBtn != null) {
            boolean active = SPECIAL_CUSTOM.equals(activeSpecialMode);
            customChipBtn.setBackground(GlassUi.glassCapsule(this, active));
            customChipBtn.setTextColor(active ? GlassUi.ACCENT_ICE : GlassUi.TEXT_MUTED);
        }
    }

    private void updateModelSwitchUi() {
        if (modelSelectorPill == null || rewriteEngine == null) return;
        boolean useLiteRt = rewriteEngine.isLiteRtSelected();
        String label = useLiteRt ? rewriteEngine.getLiteRtShortName() : "Nano";

        GradientDrawable pillBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#EC12192B"), Color.parseColor("#E60B0F1A")}
        );
        pillBg.setCornerRadius(dp(99));
        pillBg.setStroke(Math.max(1, dp(1)),
                Color.parseColor(useLiteRt ? "#705EEAD4" : "#668AB4F8"));
        modelSelectorPill.setBackground(pillBg);

        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(useLiteRt ? GlassUi.ACCENT_EMERALD : GlassUi.ACCENT_ICE);
        modelSelectorDot.setBackground(dotBg);

        modelSelectorNameTv.setText(label);
    }

    private void showModelSwitcherDialog() {
        if (rewriteEngine == null) return;
        final List<GeminiRewriteEngine.ModelFileInfo> localModels = rewriteEngine.listAvailableLiteRtModels();
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        boolean isLiteRt = rewriteEngine.isLiteRtSelected();
        String activePath = rewriteEngine.getActiveLiteRtPath();

        String nanoLabel = rewriteEngine.isAiCorePackageDisabled()
                ? "Gemini Nano  (AICore Disabled)"
                : "Gemini Nano  (Built-in NPU)";
        labels.add((!isLiteRt ? "✓  " : "    ") + nanoLabel);
        actions.add(() -> {
            rewriteEngine.setActiveEngine(GeminiRewriteEngine.ENGINE_AICORE);
            updateModelSwitchUi();
            Toast.makeText(this, "Switched to Gemini Nano", Toast.LENGTH_SHORT).show();
            rerunActiveOperation();
        });

        for (GeminiRewriteEngine.ModelFileInfo m : localModels) {
            boolean active = isLiteRt && m.path.equals(activePath);
            String sz = formatSize(m.sizeBytes);
            labels.add((active ? "✓  " : "    ") + m.shortName + (sz.isEmpty() ? "" : "  (" + sz + ")"));
            actions.add(() -> {
                rewriteEngine.selectLiteRtModel(m.path);
                updateModelSwitchUi();
                Toast.makeText(this, "Switched to " + m.shortName, Toast.LENGTH_SHORT).show();
                rerunActiveOperation();
            });
        }

        labels.add("⚙  Download / Manage Models...");
        actions.add(() -> {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_NAME_MODELS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
            closeCleanly();
        });

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Switch AI Model")
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private String formatSize(long bytes) {
        if (bytes <= 0L) return "";
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
        return (bytes / (1024L * 1024L)) + " MB";
    }

    private int dp(int v) {
        return GlassUi.dp(this, v);
    }
}
