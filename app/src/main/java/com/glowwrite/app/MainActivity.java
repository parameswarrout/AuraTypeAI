package com.glowwrite.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.mlkit.genai.common.FeatureStatus;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Flagship Spatial Glass Studio for AuraType AI.
 * Combines 100% offline Gemini Nano (default) + switchable Gemma 4 / LiteRT-LM chat,
 * Image & PDF multimodal understanding, Hinglish/grammar transforms, and the Orb Designer.
 */
public class MainActivity extends AppCompatActivity {

    private static final String ACTIVITY_CHAT = "CHAT";
    private static final int REQ_PICK_LITERT = 3001;
    private static final int REQ_PICK_ATTACHMENT = 3002;

    private GeminiRewriteEngine rewriteEngine;
    private GlowOrbView heroOrb;
    private GlowOrbView emptyStageOrb;
    private TextView subTv;
    private TextView capTv;
    private TextView orbStatusPill;
    private TextView nanoStatusPill;
    private LinearLayout setupDrawerCard;
    private TextView setupHintText;
    private Button prepareNanoBtn;
    private Button modelNanoBtn;
    private Button modelLiteRtBtn;
    private LinearLayout liteRtBox;
    private TextView liteRtInfoTv;
    private Button importLiteRtBtn;
    private Button loadLiteRtBtn;
    private Button unloadLiteRtBtn;
    private Button gpuToggleBtn;
    private Button clearLiteRtBtn;

    private Button tabChatBtn;
    private Button tabOrbBtn;
    private Button setupToggleBtn;

    private HorizontalScrollView chipsScroll;
    private ScrollView chatScroll;
    private LinearLayout chatContainer;
    private LinearLayout starterCardsBox;
    private LinearLayout composerWrap;
    private LinearLayout attachmentChipBar;
    private ImageView attachmentThumb;
    private TextView attachmentLabelTv;
    private Button attachBtn;
    private EditText promptInput;
    private Button sendBtn;
    private OrbStudioView orbStudioView;

    private final Map<String, Button> activityButtons = new LinkedHashMap<>();
    private final List<String> recentTurns = new ArrayList<>();
    private String selectedActivity = ACTIVITY_CHAT;
    private Bitmap attachedBitmap = null;
    private String attachedLabel = "";
    private boolean isGenerating = false;
    private boolean studioOpen = false;
    private boolean lastOrbConnected = false;
    private int lastNanoCode = -1;
    private String lastNanoLabel = "Checking";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rewriteEngine = new GeminiRewriteEngine(this);
        buildUi();
        updateActivityChipsUi();
        refreshStatuses();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (heroOrb != null) heroOrb.reloadConfig();
        if (emptyStageOrb != null) emptyStageOrb.reloadConfig();
        if (orbStudioView != null) orbStudioView.reloadFromPrefs();
        refreshStatuses();
    }

    @Override
    protected void onDestroy() {
        clearAttachment();
        if (rewriteEngine != null) {
            rewriteEngine.shutdown();
        }
        super.onDestroy();
    }

    private void buildUi() {
        LinearLayout root = GlassUi.createSpatialRoot(this);

        // 1. Minimal Frosted Header
        LinearLayout topHeader = new LinearLayout(this);
        topHeader.setOrientation(LinearLayout.VERTICAL);
        topHeader.setPadding(dp(16), dp(10), dp(16), dp(8));

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);

        heroOrb = new GlowOrbView(this);
        heroOrb.setOnClickListener(v -> setOrbStudioOpen(!studioOpen));
        brandRow.addView(heroOrb, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(10), 0, dp(8), 0);

        TextView titleTv = new TextView(this);
        titleTv.setText("AuraType");
        titleTv.setTextColor(GlassUi.TEXT_PRIMARY);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        titleTv.setTypeface(GlassUi.FONT_MEDIUM);
        titleTv.setLetterSpacing(-0.02f);

        subTv = new TextView(this);
        subTv.setText("On-Device Gemini Nano · Offline");
        subTv.setTextColor(GlassUi.TEXT_MUTED);
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        subTv.setTypeface(GlassUi.FONT_REGULAR);

        titleCol.addView(titleTv);
        titleCol.addView(subTv);
        brandRow.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button clearBtn = GlassUi.makeGlassButton(this, "New Chat", 11, false);
        clearBtn.setPadding(dp(12), 0, dp(12), 0);
        clearBtn.setOnClickListener(v -> {
            if (studioOpen) setOrbStudioOpen(false);
            resetConversation();
        });
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        clrLp.rightMargin = dp(6);
        brandRow.addView(clearBtn, clrLp);

        setupToggleBtn = GlassUi.makeGlassButton(this, "Setup", 11, false);
        setupToggleBtn.setPadding(dp(12), 0, dp(12), 0);
        setupToggleBtn.setOnClickListener(v -> toggleSetupDrawer());
        brandRow.addView(setupToggleBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)));
        topHeader.addView(brandRow);

        // Frosted Glass Segmented Navigation Rail (AI Chat | Orb Appearance)
        LinearLayout segRail = new LinearLayout(this);
        segRail.setOrientation(LinearLayout.HORIZONTAL);
        segRail.setPadding(dp(4), dp(4), dp(4), dp(4));
        segRail.setBackground(GlassUi.glassWell(this, 99));

        tabChatBtn = GlassUi.makeGlassButton(this, "AI Workspace", 12, false);
        tabChatBtn.setOnClickListener(v -> setOrbStudioOpen(false));

        tabOrbBtn = GlassUi.makeGlassButton(this, "Orb Designer", 12, false);
        tabOrbBtn.setOnClickListener(v -> setOrbStudioOpen(true));

        segRail.addView(tabChatBtn, new LinearLayout.LayoutParams(0, dp(34), 1f));
        segRail.addView(tabOrbBtn, new LinearLayout.LayoutParams(0, dp(34), 1f));

        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(12);
        topHeader.addView(segRail, segLp);

        // Subtle Dual Status Capsules
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(8);

        orbStatusPill = makeStatusPill("Floating Orb: Checking");
        orbStatusPill.setOnClickListener(v -> toggleSetupDrawer());

        nanoStatusPill = makeStatusPill("Gemini Nano: Checking");
        nanoStatusPill.setOnClickListener(v -> toggleSetupDrawer());

        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        p1.rightMargin = dp(6);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        statusRow.addView(orbStatusPill, p1);
        statusRow.addView(nanoStatusPill, p2);
        topHeader.addView(statusRow, srLp);

        // Collapsible Spatial Glass Setup Drawer
        setupDrawerCard = new LinearLayout(this);
        setupDrawerCard.setOrientation(LinearLayout.VERTICAL);
        setupDrawerCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        setupDrawerCard.setBackground(GlassUi.glassCard(this, 20, true));
        setupDrawerCard.setVisibility(View.GONE);

        setupHintText = new TextView(this);
        setupHintText.setText("Enable Accessibility so the floating AuraType sphere appears automatically beside your keyboard in WhatsApp, Messages, and Telegram.");
        setupHintText.setTextColor(GlassUi.TEXT_SECONDARY);
        setupHintText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        setupHintText.setLineSpacing(0f, 1.25f);
        setupDrawerCard.addView(setupHintText);

        LinearLayout drawerBtns = new LinearLayout(this);
        drawerBtns.setOrientation(LinearLayout.HORIZONTAL);
        Button enableA11yBtn = GlassUi.makeGlassButton(this, "Accessibility", 11, true);
        enableA11yBtn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        Button restrictedBtn = GlassUi.makeGlassButton(this, "App Info (⋮)", 11, false);
        restrictedBtn.setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        });
        prepareNanoBtn = GlassUi.makeGlassButton(this, "Prepare AI", 11, false);
        prepareNanoBtn.setVisibility(View.GONE);
        prepareNanoBtn.setOnClickListener(v -> triggerModelDownload());

        LinearLayout.LayoutParams d1 = new LinearLayout.LayoutParams(0, dp(36), 1f);
        LinearLayout.LayoutParams d2 = new LinearLayout.LayoutParams(0, dp(36), 1f);
        d2.leftMargin = dp(6);
        LinearLayout.LayoutParams d3 = new LinearLayout.LayoutParams(0, dp(36), 1f);
        d3.leftMargin = dp(6);
        drawerBtns.addView(enableA11yBtn, d1);
        drawerBtns.addView(restrictedBtn, d2);
        drawerBtns.addView(prepareNanoBtn, d3);

        LinearLayout.LayoutParams dbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dbLp.topMargin = dp(10);
        setupDrawerCard.addView(drawerBtns, dbLp);

        // AI Model Switcher inside Setup Drawer (Default: Gemini Nano 2B, Optional: Gemma 4 .litertlm)
        TextView modelHeader = new TextView(this);
        modelHeader.setText("AI ENGINE (DEFAULT: GEMINI NANO)");
        modelHeader.setTextColor(GlassUi.TEXT_MUTED);
        modelHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        modelHeader.setTypeface(GlassUi.FONT_MEDIUM);
        modelHeader.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams mhLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mhLp.topMargin = dp(12);
        setupDrawerCard.addView(modelHeader, mhLp);

        LinearLayout modelRail = new LinearLayout(this);
        modelRail.setOrientation(LinearLayout.HORIZONTAL);
        modelRail.setPadding(dp(3), dp(3), dp(3), dp(3));
        modelRail.setBackground(GlassUi.glassWell(this, 99));

        modelNanoBtn = GlassUi.makeGlassButton(this, "Gemini Nano (Default)", 11, false);
        modelNanoBtn.setOnClickListener(v -> switchActiveEngine(GeminiRewriteEngine.ENGINE_AICORE));
        modelLiteRtBtn = GlassUi.makeGlassButton(this, "Gemma 4 (.litertlm)", 11, false);
        modelLiteRtBtn.setOnClickListener(v -> switchActiveEngine(GeminiRewriteEngine.ENGINE_LITERT));

        modelRail.addView(modelNanoBtn, new LinearLayout.LayoutParams(0, dp(32), 1f));
        modelRail.addView(modelLiteRtBtn, new LinearLayout.LayoutParams(0, dp(32), 1f));
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mrLp.topMargin = dp(6);
        setupDrawerCard.addView(modelRail, mrLp);

        liteRtBox = new LinearLayout(this);
        liteRtBox.setOrientation(LinearLayout.VERTICAL);
        liteRtBox.setPadding(dp(11), dp(10), dp(11), dp(10));
        liteRtBox.setBackground(GlassUi.glassWell(this, 14));

        liteRtInfoTv = new TextView(this);
        liteRtInfoTv.setTextColor(GlassUi.TEXT_SECONDARY);
        liteRtInfoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        liteRtInfoTv.setLineSpacing(0f, 1.25f);
        liteRtBox.addView(liteRtInfoTv);

        LinearLayout liteRtRow1 = new LinearLayout(this);
        liteRtRow1.setOrientation(LinearLayout.HORIZONTAL);
        importLiteRtBtn = GlassUi.makeGlassButton(this, "Import .litertlm", 11, true);
        importLiteRtBtn.setOnClickListener(v -> pickLiteRtModelFile());
        loadLiteRtBtn = GlassUi.makeGlassButton(this, "Load RAM", 11, false);
        loadLiteRtBtn.setOnClickListener(v -> loadLiteRtToRam());
        unloadLiteRtBtn = GlassUi.makeGlassButton(this, "Unload", 11, false);
        unloadLiteRtBtn.setOnClickListener(v -> unloadLiteRtFromRam());

        LinearLayout.LayoutParams lr1 = new LinearLayout.LayoutParams(0, dp(32), 1.3f);
        LinearLayout.LayoutParams lr2 = new LinearLayout.LayoutParams(0, dp(32), 1f);
        lr2.leftMargin = dp(6);
        LinearLayout.LayoutParams lr3 = new LinearLayout.LayoutParams(0, dp(32), 0.9f);
        lr3.leftMargin = dp(6);
        liteRtRow1.addView(importLiteRtBtn, lr1);
        liteRtRow1.addView(loadLiteRtBtn, lr2);
        liteRtRow1.addView(unloadLiteRtBtn, lr3);

        LinearLayout.LayoutParams lr1Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lr1Lp.topMargin = dp(8);
        liteRtBox.addView(liteRtRow1, lr1Lp);

        LinearLayout liteRtRow2 = new LinearLayout(this);
        liteRtRow2.setOrientation(LinearLayout.HORIZONTAL);
        gpuToggleBtn = GlassUi.makeGlassButton(this, "GPU: ON", 10, false);
        gpuToggleBtn.setOnClickListener(v -> toggleLiteRtGpu());
        clearLiteRtBtn = GlassUi.makeGlassButton(this, "Clear Model", 10, false);
        clearLiteRtBtn.setOnClickListener(v -> clearLiteRtModel());

        LinearLayout.LayoutParams lr2a = new LinearLayout.LayoutParams(0, dp(29), 1f);
        LinearLayout.LayoutParams lr2b = new LinearLayout.LayoutParams(0, dp(29), 1f);
        lr2b.leftMargin = dp(6);
        liteRtRow2.addView(gpuToggleBtn, lr2a);
        liteRtRow2.addView(clearLiteRtBtn, lr2b);

        LinearLayout.LayoutParams lr2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lr2Lp.topMargin = dp(6);
        liteRtBox.addView(liteRtRow2, lr2Lp);

        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lbLp.topMargin = dp(8);
        setupDrawerCard.addView(liteRtBox, lbLp);

        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sdLp.topMargin = dp(8);
        topHeader.addView(setupDrawerCard, sdLp);

        root.addView(topHeader);

        // 2. Scrollable Spatial Chat Workspace
        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(true);
        LinearLayout chatWrapper = new LinearLayout(this);
        chatWrapper.setOrientation(LinearLayout.VERTICAL);
        chatWrapper.setPadding(dp(16), dp(6), dp(16), dp(8));

        starterCardsBox = new LinearLayout(this);
        starterCardsBox.setOrientation(LinearLayout.VERTICAL);
        buildStarterBento(starterCardsBox);
        chatWrapper.addView(starterCardsBox);

        chatContainer = new LinearLayout(this);
        chatContainer.setOrientation(LinearLayout.VERTICAL);
        chatWrapper.addView(chatContainer);

        chatScroll.addView(chatWrapper);
        root.addView(chatScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 2b. Interactive Orb Designer Studio
        orbStudioView = new OrbStudioView(this, new OrbStudioView.OnStudioListener() {
            @Override
            public void onOrbConfigUpdated(OrbConfig updated) {
                if (heroOrb != null) heroOrb.applyConfig(updated);
                if (emptyStageOrb != null) emptyStageOrb.applyConfig(updated);
            }

            @Override
            public void onCloseStudio() {
                setOrbStudioOpen(false);
            }
        });
        orbStudioView.setVisibility(View.GONE);
        root.addView(orbStudioView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 3. Thumb-Reach Activity Mode Strip above Bottom Composer
        chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsScroll.setPadding(dp(16), dp(4), dp(16), dp(4));
        chipsScroll.setClipToPadding(false);
        LinearLayout chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);

        addActivityChip(chipsRow, ACTIVITY_CHAT, "AI Chat");
        for (GeminiRewriteEngine.Mode m : GeminiRewriteEngine.Mode.values()) {
            addActivityChip(chipsRow, m.name(), m.label);
        }
        chipsScroll.addView(chipsRow);
        root.addView(chipsScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 4. Floating Smoked Glass Composer Dock (with Image / PDF Attachment Strip)
        composerWrap = new LinearLayout(this);
        composerWrap.setOrientation(LinearLayout.VERTICAL);
        composerWrap.setPadding(dp(14), dp(4), dp(14), dp(12));

        attachmentChipBar = new LinearLayout(this);
        attachmentChipBar.setOrientation(LinearLayout.HORIZONTAL);
        attachmentChipBar.setGravity(Gravity.CENTER_VERTICAL);
        attachmentChipBar.setPadding(dp(10), dp(6), dp(8), dp(6));
        attachmentChipBar.setBackground(GlassUi.glassCard(this, 18, false));
        attachmentChipBar.setVisibility(View.GONE);

        attachmentThumb = new ImageView(this);
        attachmentThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        LinearLayout.LayoutParams thLp = new LinearLayout.LayoutParams(dp(30), dp(30));
        thLp.rightMargin = dp(8);
        attachmentChipBar.addView(attachmentThumb, thLp);

        attachmentLabelTv = new TextView(this);
        attachmentLabelTv.setTextColor(GlassUi.TEXT_PRIMARY);
        attachmentLabelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        attachmentLabelTv.setMaxLines(1);
        attachmentChipBar.addView(attachmentLabelTv, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button removeAttachBtn = GlassUi.makeGlassButton(this, "✕", 11, false);
        removeAttachBtn.setOnClickListener(v -> clearAttachment());
        attachmentChipBar.addView(removeAttachBtn, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        acLp.bottomMargin = dp(6);
        composerWrap.addView(attachmentChipBar, acLp);

        LinearLayout composerPill = new LinearLayout(this);
        composerPill.setOrientation(LinearLayout.HORIZONTAL);
        composerPill.setGravity(Gravity.CENTER_VERTICAL);
        composerPill.setPadding(dp(7), dp(7), dp(7), dp(7));
        composerPill.setBackground(GlassUi.glassCard(this, 28, true));

        attachBtn = GlassUi.makeGlassButton(this, "+", 17, false);
        attachBtn.setOnClickListener(v -> pickImageOrPdfAttachment());
        LinearLayout.LayoutParams atLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        atLp.rightMargin = dp(8);
        composerPill.addView(attachBtn, atLp);

        promptInput = new EditText(this);
        promptInput.setHint("Ask Gemini Nano or attach Image/PDF...");
        promptInput.setHintTextColor(GlassUi.TEXT_MUTED);
        promptInput.setTextColor(GlassUi.TEXT_PRIMARY);
        promptInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        promptInput.setTypeface(GlassUi.FONT_REGULAR);
        promptInput.setBackground(null);
        promptInput.setMaxLines(4);
        promptInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        promptInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        promptInput.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitPrompt(promptInput.getText() != null ? promptInput.getText().toString() : "");
                return true;
            }
            return false;
        });

        sendBtn = GlassUi.makeGlassButton(this, "↑", 17, true);
        sendBtn.setOnClickListener(v ->
                submitPrompt(promptInput.getText() != null ? promptInput.getText().toString() : ""));

        composerPill.addView(promptInput, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        composerPill.addView(sendBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));
        composerWrap.addView(composerPill, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        root.addView(composerWrap);
        setContentView(root);
        GlassUi.applyEdgeToEdge(this, root);
        updateSegmentUi();
    }

    private void buildStarterBento(LinearLayout parent) {
        LinearLayout heroBox = new LinearLayout(this);
        heroBox.setOrientation(LinearLayout.VERTICAL);
        heroBox.setGravity(Gravity.CENTER_HORIZONTAL);
        heroBox.setPadding(dp(8), dp(14), dp(8), dp(20));

        emptyStageOrb = new GlowOrbView(this);
        emptyStageOrb.setOnClickListener(v -> setOrbStudioOpen(true));
        heroBox.addView(emptyStageOrb, new LinearLayout.LayoutParams(dp(84), dp(84)));

        TextView welcomeTv = new TextView(this);
        welcomeTv.setText("How can I help you write?");
        welcomeTv.setTextColor(GlassUi.TEXT_PRIMARY);
        welcomeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        welcomeTv.setTypeface(GlassUi.FONT_MEDIUM);
        welcomeTv.setLetterSpacing(-0.02f);
        welcomeTv.setGravity(Gravity.CENTER);
        welcomeTv.setPadding(0, dp(10), 0, dp(4));
        heroBox.addView(welcomeTv);

        capTv = new TextView(this);
        capTv.setText("Private spatial assistant powered by on-device Gemini Nano");
        capTv.setTextColor(GlassUi.TEXT_MUTED);
        capTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        capTv.setGravity(Gravity.CENTER);
        heroBox.addView(capTv);

        parent.addView(heroBox);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.addView(makeStarterCard(
                "HINGLISH → ENGLISH",
                "\"bhai kal thoda busy hu, shaam ko call karta hu\"",
                "#8AB4F8",
                () -> runQuickActivity(GeminiRewriteEngine.Mode.SMART_FIX.name(),
                        "bhai kal thoda busy hu, shaam ko call karta hu")
        ), halfLp(true));
        row1.addView(makeStarterCard(
                "WORKPLACE REPLY",
                "\"sir aaj fever h so office nahi aa paunga\"",
                "#C4B5FD",
                () -> runQuickActivity(GeminiRewriteEngine.Mode.POLITE.name(),
                        "sir aaj fever h so office nahi aa paunga, pls grant 1 day leave")
        ), halfLp(false));
        parent.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(8);

        row2.addView(makeStarterCard(
                "ASK NANO",
                "\"Give 3 practical habits for deep focus\"",
                "#5EEAD4",
                () -> runQuickActivity(ACTIVITY_CHAT,
                        "Give 3 smart, practical daily habits for better focus.")
        ), halfLp(true));
        row2.addView(makeStarterCard(
                "TO HINGLISH",
                "\"Let's meet tomorrow morning at 10 AM\"",
                "#F7B96F",
                () -> runQuickActivity(GeminiRewriteEngine.Mode.HINGLISH.name(),
                        "Let's meet tomorrow morning at 10 AM near office.")
        ), halfLp(false));
        parent.addView(row2, r2Lp);
    }

    private LinearLayout makeStarterCard(String badge, String sample, String accentHex, Runnable action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(GlassUi.glassCard(this, 20, false));

        TextView t = new TextView(this);
        t.setText(badge);
        t.setTextColor(Color.parseColor(accentHex));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        t.setTypeface(GlassUi.FONT_MEDIUM);
        t.setLetterSpacing(0.08f);

        TextView s = new TextView(this);
        s.setText(sample);
        s.setTextColor(GlassUi.TEXT_SECONDARY);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        s.setLineSpacing(0f, 1.25f);
        s.setPadding(0, dp(6), 0, 0);

        card.addView(t);
        card.addView(s);
        card.setOnClickListener(v -> action.run());
        return card;
    }

    private LinearLayout.LayoutParams halfLp(boolean left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (left) lp.rightMargin = dp(4);
        else lp.leftMargin = dp(4);
        return lp;
    }

    private void addActivityChip(LinearLayout row, String key, String label) {
        Button b = GlassUi.makeGlassButton(this, label, 11, false);
        b.setPadding(dp(13), 0, dp(13), 0);
        b.setOnClickListener(v -> {
            selectedActivity = key;
            updateActivityChipsUi();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(30));
        lp.rightMargin = dp(6);
        row.addView(b, lp);
        activityButtons.put(key, b);
    }

    private void updateActivityChipsUi() {
        for (Map.Entry<String, Button> e : activityButtons.entrySet()) {
            boolean active = e.getKey().equals(selectedActivity);
            e.getValue().setBackground(GlassUi.glassCapsule(this, active));
            e.getValue().setTextColor(active ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
        }
        if (promptInput != null) {
            String activeLabel = rewriteEngine != null ? rewriteEngine.getActiveModelShortLabel() : "Gemini Nano";
            promptInput.setHint(ACTIVITY_CHAT.equals(selectedActivity)
                    ? "Ask " + activeLabel + " or attach Image/PDF..."
                    : "Enter Hinglish or English to transform...");
        }
    }

    private void runQuickActivity(String modeKey, String text) {
        selectedActivity = modeKey;
        updateActivityChipsUi();
        submitPrompt(text);
    }

    private void submitPrompt(String rawText) {
        String text = rawText != null ? rawText.trim() : "";
        boolean hasDoc = attachedBitmap != null && !attachedBitmap.isRecycled();
        if ((text.isEmpty() && !hasDoc) || isGenerating) return;
        if (hasDoc && !ACTIVITY_CHAT.equals(selectedActivity)) {
            selectedActivity = ACTIVITY_CHAT;
            updateActivityChipsUi();
        }
        if (text.isEmpty() && hasDoc) {
            text = "Analyze this attached image/document and extract all key information clearly.";
        }

        Bitmap docSnapshot = null;
        String docTag = "";
        if (hasDoc) {
            docSnapshot = attachedBitmap.copy(Bitmap.Config.ARGB_8888, false);
            docTag = attachedLabel;
            clearAttachment();
        }

        final String submittedText = text;
        starterCardsBox.setVisibility(View.GONE);
        promptInput.setText("");
        isGenerating = true;
        sendBtn.setEnabled(false);
        sendBtn.setAlpha(0.45f);
        heroOrb.setThinking(true);

        appendUserBubble(docTag.isEmpty() ? submittedText : ("[" + docTag + "]\n" + submittedText));
        TextView[] aiRefs = appendAiBubble(ACTIVITY_CHAT.equals(selectedActivity) ? "AuraType" : "Rewritten");
        TextView aiBodyTv = aiRefs[0];
        TextView aiMetaTv = aiRefs[1];
        Button aiCopyBtn = (Button) aiBodyTv.getTag();
        scrollToBottom();

        GeminiRewriteEngine.RewriteCallback cb = new GeminiRewriteEngine.RewriteCallback() {
            @Override
            public void onChunk(String partialText) {
                runOnUiThread(() -> {
                    if (partialText != null && !partialText.isEmpty()) {
                        aiBodyTv.setText(partialText);
                        scrollToBottom();
                    }
                });
            }

            @Override
            public void onResult(boolean ok, String resultText, String errorOrInfo, long elapsedMs) {
                runOnUiThread(() -> {
                    isGenerating = false;
                    sendBtn.setEnabled(true);
                    sendBtn.setAlpha(1f);
                    heroOrb.setThinking(false);
                    if (!ok) {
                        aiBodyTv.setTextColor(GlassUi.ACCENT_DANGER);
                        aiBodyTv.setText(errorOrInfo != null && !errorOrInfo.isEmpty()
                                ? errorOrInfo : "Could not generate reply.");
                        aiMetaTv.setText("Error · " + elapsedMs + " ms");
                        return;
                    }
                    aiBodyTv.setText(resultText);
                    String engineTag = (errorOrInfo != null && !errorOrInfo.isEmpty())
                            ? errorOrInfo
                            : "On-Device NPU";
                    aiMetaTv.setText(elapsedMs + " ms · " + engineTag);
                    if (aiCopyBtn != null) {
                        aiCopyBtn.setVisibility(View.VISIBLE);
                        aiCopyBtn.setOnClickListener(v -> {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("AuraType", resultText));
                                Toast.makeText(MainActivity.this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                    recentTurns.add("User: " + submittedText + "\nAssistant: " + resultText);
                    if (recentTurns.size() > 6) recentTurns.remove(0);
                    scrollToBottom();
                });
            }
        };

        if (ACTIVITY_CHAT.equals(selectedActivity)) {
            String history = String.join("\n", recentTurns);
            rewriteEngine.chatMultimodal(submittedText, history, docSnapshot, cb);
        } else {
            if (docSnapshot != null && !docSnapshot.isRecycled()) {
                docSnapshot.recycle();
            }
            GeminiRewriteEngine.Mode m = GeminiRewriteEngine.Mode.valueOf(selectedActivity);
            rewriteEngine.rewrite(submittedText, m, cb);
        }
    }

    private void appendUserBubble(String text) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rLp.bottomMargin = dp(10);

        TextView bubble = new TextView(this);
        bubble.setText(text);
        bubble.setTextColor(GlassUi.TEXT_PRIMARY);
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        bubble.setLineSpacing(0f, 1.25f);
        bubble.setPadding(dp(15), dp(10), dp(15), dp(10));
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#38568CE8"), Color.parseColor("#24244280")}
        );
        g.setCornerRadius(dp(20));
        g.setStroke(Math.max(1, dp(1)), Color.parseColor("#3A8AB4F8"));
        bubble.setBackground(g);
        bubble.setMaxWidth(dp(275));
        row.addView(bubble);
        chatContainer.addView(row, rLp);
    }

    private TextView[] appendAiBubble(String tag) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(13), dp(15), dp(11));
        card.setBackground(GlassUi.glassCard(this, 22, true));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cLp.rightMargin = dp(20);
        cLp.bottomMargin = dp(12);

        TextView bodyTv = new TextView(this);
        String activeLabel = rewriteEngine != null ? rewriteEngine.getActiveModelShortLabel() : "Gemini Nano";
        bodyTv.setText("Thinking locally on " + activeLabel + "...");
        bodyTv.setTextColor(GlassUi.TEXT_PRIMARY);
        bodyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        bodyTv.setLineSpacing(0f, 1.30f);
        card.addView(bodyTv);

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(9);

        TextView metaTv = new TextView(this);
        metaTv.setText(tag + " · Working...");
        metaTv.setTextColor(GlassUi.TEXT_MUTED);
        metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        foot.addView(metaTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button copyBtn = GlassUi.makeGlassButton(this, "Copy", 10, false);
        copyBtn.setPadding(dp(10), 0, dp(10), 0);
        copyBtn.setVisibility(View.GONE);
        foot.addView(copyBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(25)));
        card.addView(foot, fLp);

        bodyTv.setTag(copyBtn);
        chatContainer.addView(card, cLp);
        return new TextView[]{bodyTv, metaTv};
    }

    private void resetConversation() {
        if (isGenerating) return;
        chatContainer.removeAllViews();
        recentTurns.clear();
        starterCardsBox.setVisibility(View.VISIBLE);
    }

    private void toggleSetupDrawer() {
        if (studioOpen) {
            setOrbStudioOpen(false);
        }
        boolean vis = setupDrawerCard.getVisibility() == View.VISIBLE;
        setupDrawerCard.setVisibility(vis ? View.GONE : View.VISIBLE);
    }

    private void setOrbStudioOpen(boolean open) {
        studioOpen = open;
        if (open) {
            setupDrawerCard.setVisibility(View.GONE);
            orbStudioView.reloadFromPrefs();
        } else if (emptyStageOrb != null) {
            emptyStageOrb.reloadConfig();
        }
        chatScroll.setVisibility(open ? View.GONE : View.VISIBLE);
        composerWrap.setVisibility(open ? View.GONE : View.VISIBLE);
        chipsScroll.setVisibility(open ? View.GONE : View.VISIBLE);
        orbStudioView.setVisibility(open ? View.VISIBLE : View.GONE);
        updateSegmentUi();
    }

    private void updateSegmentUi() {
        tabChatBtn.setBackground(studioOpen ? null : GlassUi.glassCapsule(this, true));
        tabChatBtn.setTextColor(studioOpen ? GlassUi.TEXT_MUTED : GlassUi.TEXT_PRIMARY);

        tabOrbBtn.setBackground(studioOpen ? GlassUi.glassCapsule(this, true) : null);
        tabOrbBtn.setTextColor(studioOpen ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
    }

    private void scrollToBottom() {
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void triggerModelDownload() {
        prepareNanoBtn.setEnabled(false);
        nanoStatusPill.setText("Downloading AI...");
        rewriteEngine.prepareModel(new GeminiRewriteEngine.DownloadListener() {
            @Override
            public void onProgress(String message) {
                runOnUiThread(() -> nanoStatusPill.setText(message));
            }

            @Override
            public void onDone(boolean ok, String message) {
                runOnUiThread(() -> {
                    prepareNanoBtn.setEnabled(true);
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
                    refreshStatuses();
                });
            }
        });
    }

    private void refreshStatuses() {
        lastOrbConnected = GlowAccessibilityService.isServiceConnected();
        boolean enabledInSettings = isAccessibilityEnabledInSettings();
        if (lastOrbConnected) {
            orbStatusPill.setText("● Orb Active");
            setupHintText.setText("Enable Accessibility so the floating AuraType sphere appears automatically beside your keyboard in WhatsApp, Messages, and Telegram.");
        } else if (enabledInSettings) {
            orbStatusPill.setText("● Orb Re-bind Needed");
            setupHintText.setText("AuraType Assistant is enabled in Settings but unbound after an app update. Tap Accessibility and toggle AuraType Assistant OFF then ON.");
        } else {
            orbStatusPill.setText("● Orb Setup Needed");
            setupHintText.setText("Enable Accessibility so the floating AuraType sphere appears automatically beside your keyboard in WhatsApp, Messages, and Telegram.");
        }
        styleStatusPill(orbStatusPill, lastOrbConnected);

        if (!lastOrbConnected && !studioOpen && setupDrawerCard.getVisibility() == View.GONE) {
            setupDrawerCard.setVisibility(View.VISIBLE);
        }

        if (rewriteEngine != null) {
            refreshModelUi();
            rewriteEngine.checkStatus((code, label, err) -> runOnUiThread(() -> {
                lastNanoCode = code;
                lastNanoLabel = label;
                boolean ready = code == FeatureStatus.AVAILABLE;
                if (!rewriteEngine.isLiteRtSelected()) {
                    nanoStatusPill.setText(ready ? "● Nano Ready" : "● Nano: " + label);
                    styleStatusPill(nanoStatusPill, ready);
                }
                prepareNanoBtn.setVisibility(
                        !rewriteEngine.isLiteRtSelected() && code == FeatureStatus.DOWNLOADABLE
                                ? View.VISIBLE : View.GONE
                );
            }));
        }
    }

    private void switchActiveEngine(String engine) {
        if (rewriteEngine == null) return;
        if (GeminiRewriteEngine.ENGINE_LITERT.equals(engine) && !rewriteEngine.isLiteRtConfigured()) {
            Toast.makeText(this, "Import a .litertlm model file below first.", Toast.LENGTH_SHORT).show();
            refreshModelUi();
            return;
        }
        rewriteEngine.setActiveEngine(engine);
        recentTurns.clear();
        refreshStatuses();
        Toast.makeText(
                this,
                "Active AI: " + rewriteEngine.getActiveModelShortLabel(),
                Toast.LENGTH_SHORT
        ).show();
    }

    private void refreshModelUi() {
        if (rewriteEngine == null) return;
        boolean useLiteRt = rewriteEngine.isLiteRtSelected();
        boolean hasLiteRt = rewriteEngine.isLiteRtConfigured();
        boolean loaded = rewriteEngine.isLiteRtLoaded();
        String liteRtShort = rewriteEngine.getLiteRtShortName();

        if (modelNanoBtn != null) {
            modelNanoBtn.setBackground(!useLiteRt ? GlassUi.glassCapsule(this, true) : null);
            modelNanoBtn.setTextColor(!useLiteRt ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
        }
        if (modelLiteRtBtn != null) {
            modelLiteRtBtn.setText(hasLiteRt ? liteRtShort : "Gemma 4 (.litertlm)");
            modelLiteRtBtn.setBackground(useLiteRt ? GlassUi.glassCapsule(this, true) : null);
            modelLiteRtBtn.setTextColor(useLiteRt ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
        }
        if (subTv != null) {
            subTv.setText(useLiteRt
                    ? "On-Device " + liteRtShort + " · Offline"
                    : "On-Device Gemini Nano · Offline");
        }
        if (capTv != null) {
            capTv.setText(useLiteRt
                    ? "Private spatial assistant powered by on-device " + liteRtShort
                    : "Private spatial assistant powered by on-device Gemini Nano");
        }
        if (useLiteRt && nanoStatusPill != null) {
            String backend = rewriteEngine.getLiteRtBackendLabel();
            if (loaded) {
                nanoStatusPill.setText("● " + liteRtShort + (backend.isEmpty() ? " · RAM" : " · " + backend));
                styleStatusPill(nanoStatusPill, true);
            } else {
                nanoStatusPill.setText("● " + liteRtShort + " (Unloaded)");
                styleStatusPill(nanoStatusPill, false);
            }
        }
        if (liteRtInfoTv != null) {
            if (hasLiteRt) {
                String sz = formatSize(rewriteEngine.getLiteRtSizeBytes());
                String ram = loaded
                        ? "Loaded in RAM (" + (rewriteEngine.getLiteRtBackendLabel().isEmpty() ? "Ready" : rewriteEngine.getLiteRtBackendLabel()) + ")"
                        : "Unloaded (0 MB RAM · auto-loads when used)";
                liteRtInfoTv.setText("Model: " + rewriteEngine.getLiteRtModelName()
                        + (sz.isEmpty() ? "" : " · " + sz)
                        + "\nStatus: " + ram);
            } else {
                liteRtInfoTv.setText("No .litertlm imported. Note: Android blocks direct access to AI Edge Gallery's private folder — import your Gemma 4 .litertlm file from Downloads or storage.");
            }
        }
        if (loadLiteRtBtn != null) {
            loadLiteRtBtn.setEnabled(hasLiteRt && !loaded);
            loadLiteRtBtn.setAlpha(hasLiteRt && !loaded ? 1f : 0.42f);
            loadLiteRtBtn.setText(loaded ? "In RAM ✓" : "Load RAM");
        }
        if (unloadLiteRtBtn != null) {
            unloadLiteRtBtn.setEnabled(loaded);
            unloadLiteRtBtn.setAlpha(loaded ? 1f : 0.42f);
        }
        if (clearLiteRtBtn != null) {
            clearLiteRtBtn.setEnabled(hasLiteRt);
            clearLiteRtBtn.setAlpha(hasLiteRt ? 1f : 0.42f);
        }
        if (gpuToggleBtn != null) {
            boolean gpu = rewriteEngine.isLiteRtUseGpu();
            gpuToggleBtn.setText(gpu ? "GPU: ON (Auto CPU)" : "GPU: OFF (CPU)");
        }
        updateActivityChipsUi();
    }

    private void pickLiteRtModelFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_PICK_LITERT);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_LITERT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            String displayName = "gemma-4.litertlm";
            try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0 && cursor.getString(idx) != null) {
                        displayName = cursor.getString(idx);
                    }
                }
            } catch (Exception ignored) {
            }
            if (liteRtInfoTv != null) {
                liteRtInfoTv.setText("Importing " + displayName + " into AuraType private storage...");
            }
            if (importLiteRtBtn != null) {
                importLiteRtBtn.setEnabled(false);
            }
            rewriteEngine.importLiteRtModel(uri, displayName, (ok, message) -> runOnUiThread(() -> {
                if (importLiteRtBtn != null) importLiteRtBtn.setEnabled(true);
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                refreshStatuses();
            }));
            return;
        }
        if (requestCode == REQ_PICK_ATTACHMENT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            handlePickedAttachment(data.getData());
        }
    }

    private boolean isAccessibilityEnabledInSettings() {
        try {
            String enabled = Settings.Secure.getString(
                    getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return enabled != null && enabled.contains(getPackageName() + "/");
        } catch (Exception e) {
            return false;
        }
    }

    private void pickImageOrPdfAttachment() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "application/pdf"});
        try {
            startActivityForResult(intent, REQ_PICK_ATTACHMENT);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available.", Toast.LENGTH_SHORT).show();
        }
    }

    private void clearAttachment() {
        if (attachedBitmap != null && !attachedBitmap.isRecycled()) {
            attachedBitmap.recycle();
        }
        attachedBitmap = null;
        attachedLabel = "";
        if (attachmentThumb != null) attachmentThumb.setImageBitmap(null);
        if (attachmentChipBar != null) attachmentChipBar.setVisibility(View.GONE);
    }

    private void handlePickedAttachment(Uri uri) {
        String name = "Attachment";
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0 && c.getString(idx) != null) {
                    name = c.getString(idx);
                }
            }
        } catch (Exception ignored) {
        }
        final String fileName = name;
        String mime = getContentResolver().getType(uri);
        final boolean isPdf = (mime != null && mime.equalsIgnoreCase("application/pdf"))
                || fileName.toLowerCase(Locale.US).endsWith(".pdf");

        Toast.makeText(this, "Reading " + fileName + "...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Bitmap decoded = null;
            String label = fileName;
            try {
                if (isPdf) {
                    PdfDecodeResult pdfRes = renderPdfToBitmap(uri);
                    decoded = pdfRes.bitmap;
                    label = fileName + " (" + pdfRes.renderedPages + "/" + pdfRes.totalPages + "p)";
                } else {
                    decoded = decodeImageUri(uri, 1280);
                }
            } catch (Throwable ignored) {
            }
            final Bitmap finalBmp = decoded;
            final String finalLabel = label;
            runOnUiThread(() -> {
                if (finalBmp == null) {
                    Toast.makeText(MainActivity.this, "Could not read image or PDF.", Toast.LENGTH_SHORT).show();
                    return;
                }
                clearAttachment();
                attachedBitmap = finalBmp;
                attachedLabel = finalLabel;
                if (attachmentThumb != null) attachmentThumb.setImageBitmap(finalBmp);
                if (attachmentLabelTv != null) attachmentLabelTv.setText(finalLabel);
                if (attachmentChipBar != null) attachmentChipBar.setVisibility(View.VISIBLE);
                if (!ACTIVITY_CHAT.equals(selectedActivity)) {
                    selectedActivity = ACTIVITY_CHAT;
                    updateActivityChipsUi();
                }
                Toast.makeText(MainActivity.this, "Attached " + finalLabel, Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    private Bitmap decodeImageUri(Uri uri, int maxDim) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            BitmapFactory.decodeStream(is, null, bounds);
        }
        int sample = 1;
        int w = bounds.outWidth;
        int h = bounds.outHeight;
        while (w / sample > maxDim * 2 || h / sample > maxDim * 2) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            Bitmap raw = BitmapFactory.decodeStream(is, null, opts);
            if (raw == null) return null;
            float scale = Math.min(1.0f, (float) maxDim / Math.max(raw.getWidth(), raw.getHeight()));
            if (scale < 1.0f) {
                Bitmap scaled = Bitmap.createScaledBitmap(
                        raw,
                        Math.max(1, Math.round(raw.getWidth() * scale)),
                        Math.max(1, Math.round(raw.getHeight() * scale)),
                        true
                );
                if (scaled != raw) raw.recycle();
                return scaled;
            }
            return raw;
        }
    }

    private static final class PdfDecodeResult {
        final Bitmap bitmap;
        final int renderedPages;
        final int totalPages;

        PdfDecodeResult(Bitmap bitmap, int renderedPages, int totalPages) {
            this.bitmap = bitmap;
            this.renderedPages = renderedPages;
            this.totalPages = totalPages;
        }
    }

    private PdfDecodeResult renderPdfToBitmap(Uri uri) throws Exception {
        try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd == null) return new PdfDecodeResult(null, 0, 0);
            try (PdfRenderer renderer = new PdfRenderer(pfd)) {
                int total = renderer.getPageCount();
                if (total <= 0) return new PdfDecodeResult(null, 0, 0);
                int pagesToRender = Math.min(2, total);
                List<Bitmap> pageBmps = new ArrayList<>();
                int maxW = 0;
                int sumH = 0;
                int targetW = 1024;
                for (int i = 0; i < pagesToRender; i++) {
                    PdfRenderer.Page page = renderer.openPage(i);
                    int pw = page.getWidth();
                    int ph = page.getHeight();
                    int outW = targetW;
                    int outH = Math.max(1, Math.round(ph * ((float) outW / Math.max(1, pw))));
                    Bitmap bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(Color.WHITE);
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    page.close();
                    pageBmps.add(bmp);
                    maxW = Math.max(maxW, outW);
                    sumH += outH;
                }
                if (pageBmps.size() == 1) {
                    return new PdfDecodeResult(pageBmps.get(0), 1, total);
                }
                Bitmap stitched = Bitmap.createBitmap(maxW, sumH, Bitmap.Config.ARGB_8888);
                stitched.eraseColor(Color.WHITE);
                Canvas canvas = new Canvas(stitched);
                int y = 0;
                for (Bitmap pb : pageBmps) {
                    canvas.drawBitmap(pb, 0, y, null);
                    y += pb.getHeight();
                    pb.recycle();
                }
                return new PdfDecodeResult(stitched, pagesToRender, total);
            }
        }
    }

    private void loadLiteRtToRam() {
        if (rewriteEngine == null) return;
        if (loadLiteRtBtn != null) {
            loadLiteRtBtn.setEnabled(false);
            loadLiteRtBtn.setText("Loading...");
        }
        rewriteEngine.loadLiteRtModel((ok, msg) -> runOnUiThread(() -> {
            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
            refreshStatuses();
        }));
    }

    private void unloadLiteRtFromRam() {
        if (rewriteEngine == null) return;
        rewriteEngine.unloadLiteRtModel((ok, msg) -> runOnUiThread(() -> {
            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
            refreshStatuses();
        }));
    }

    private void clearLiteRtModel() {
        if (rewriteEngine == null) return;
        rewriteEngine.clearLiteRtModel((ok, msg) -> runOnUiThread(() -> {
            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
            refreshStatuses();
        }));
    }

    private void toggleLiteRtGpu() {
        if (rewriteEngine == null) return;
        boolean next = !rewriteEngine.isLiteRtUseGpu();
        rewriteEngine.setLiteRtUseGpu(next);
        if (rewriteEngine.isLiteRtLoaded()) {
            rewriteEngine.unloadLiteRtModel((ok, msg) -> runOnUiThread(() -> {
                Toast.makeText(MainActivity.this,
                        "GPU preference updated (" + (next ? "GPU" : "CPU") + "). Reload or send a message.",
                        Toast.LENGTH_SHORT).show();
                refreshStatuses();
            }));
        } else {
            refreshModelUi();
        }
    }

    private String formatSize(long bytes) {
        if (bytes <= 0L) return "";
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
        return (bytes / (1024L * 1024L)) + " MB";
    }

    private TextView makeStatusPill(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(GlassUi.TEXT_SECONDARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(GlassUi.FONT_MEDIUM);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(6), dp(10), dp(6));
        styleStatusPill(tv, false);
        return tv;
    }

    private void styleStatusPill(TextView tv, boolean ok) {
        tv.setBackground(GlassUi.glassWell(this, 99));
        tv.setTextColor(ok ? GlassUi.ACCENT_EMERALD : GlassUi.ACCENT_WARM);
    }

    private int dp(int v) {
        return GlassUi.dp(this, v);
    }
}
