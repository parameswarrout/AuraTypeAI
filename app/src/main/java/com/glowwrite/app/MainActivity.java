package com.glowwrite.app;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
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

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.google.mlkit.genai.common.FeatureStatus;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Flagship Spatial Glass Studio for AuraType AI.
 * 3 clean tabs: Workspace (chat/rewrites with pinned model switcher beside modes),
 * Models & Orb (clear engine picker, Download + folder setup guide, and Floating Orb controls),
 * and Orb Designer.
 */
public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_OPEN_TAB = "extra_open_tab";
    public static final String TAB_NAME_MODELS = "models";

    private static final String ACTIVITY_CHAT = "CHAT";
    private static final int TAB_WORKSPACE = 0;
    private static final int TAB_MODELS_ORB = 1;
    private static final int TAB_ORB_DESIGNER = 2;

    private GeminiRewriteEngine rewriteEngine;
    private GlowOrbView heroOrb;
    private GlowOrbView emptyStageOrb;
    private TextView subTv;
    private TextView capTv;

    // 3-Tab Segmented Rail
    private Button tabWorkspaceBtn;
    private Button tabModelsOrbBtn;
    private Button tabOrbBtn;

    // Compact actionable banner on Workspace only when Orb is inactive
    private LinearLayout orbAlertBanner;
    private TextView orbAlertText;

    // Dedicated Models & Orb Tab Views
    private ScrollView modelsSettingsScroll;
    private LinearLayout nanoEngineCard;
    private TextView nanoEngineBadge;
    private TextView nanoWarningTv;
    private Button enableAiCoreBtn;
    private Button prepareNanoBtn;
    private LinearLayout gemmaEngineCard;
    private TextView gemmaEngineBadge;

    private LinearLayout gemmaInstalledBox;
    private TextView gemmaInstalledInfoTv;
    private LinearLayout multiModelListBox;
    private Button loadLiteRtBtn;
    private Button unloadLiteRtBtn;
    private Button thinkingToggleBtn;
    private Button gpuToggleBtn;
    private Button autoUnloadToggleBtn;
    private Button removeModelBtn;

    private LinearLayout gemmaDownloadBox;
    private TextView gemmaDownloadStatusTv;
    private Button downloadGemmaBtn;
    private Button copyFolderPathBtn;
    private Button scanFolderBtn;
    private Button selectFromDownloadsBtn;

    private TextView orbSectionBadge;
    private TextView orbSectionDescTv;
    private Button enableOrbCtaBtn;
    private Button unmuteAppsBtn;

    // Workspace Views
    private LinearLayout modelSelectorRow;
    private LinearLayout modelSelectorPill;
    private View modelSelectorDot;
    private TextView modelSelectorNameTv;
    private TextView modelSelectorTagTv;
    private TextView modelSelectorChevronTv;
    private HorizontalScrollView chipsScroll;
    private LinearLayout chipsRow;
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
    private ChatStore.ChatSession currentSession = ChatStore.ChatSession.createEmpty();
    private final List<Bitmap> attachedBitmaps = new ArrayList<>();
    private String attachedLabel = "";
    private Uri pendingCameraUri = null;
    private File pendingCameraFile = null;

    private String selectedActivity = ACTIVITY_CHAT;
    private int activeTab = TAB_WORKSPACE;
    private boolean isGenerating = false;
    private long uiRequestSeq = 0L;
    private int lastNanoCode = -1;
    private String lastNanoLabel = "Checking";
    private String lastNanoError = "";

    private ActivityResultLauncher<Intent> pickLiteRtLauncher;
    private ActivityResultLauncher<Intent> pickAttachmentLauncher;
    private ActivityResultLauncher<Intent> cameraCaptureLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rewriteEngine = new GeminiRewriteEngine(this);
        registerActivityLaunchers();
        buildUi();
        restoreSavedChat();
        updateActivityChipsUi();
        refreshStatuses();
        handleIntentExtrasAndShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntentExtrasAndShare(intent);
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
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (rewriteEngine != null) {
            rewriteEngine.onTrimMemory(level);
        }
    }

    @Override
    protected void onDestroy() {
        clearAttachment();
        if (rewriteEngine != null) {
            rewriteEngine.shutdown();
        }
        super.onDestroy();
    }

    private void registerActivityLaunchers() {
        pickLiteRtLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    Intent data = result.getData();
                    if (result.getResultCode() != RESULT_OK || data == null || data.getData() == null) return;
                    Uri uri = data.getData();
                    String displayName = queryDisplayName(uri, "gemma-4-E4B-it.litertlm");
                    if (gemmaDownloadStatusTv != null) {
                        gemmaDownloadStatusTv.setText("Copying " + displayName + " into AuraType models folder...");
                    }
                    if (selectFromDownloadsBtn != null) selectFromDownloadsBtn.setEnabled(false);
                    rewriteEngine.importLiteRtModel(uri, displayName, (ok, message) -> runOnUiThread(() -> {
                        if (selectFromDownloadsBtn != null) selectFromDownloadsBtn.setEnabled(true);
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                        refreshStatuses();
                    }));
                }
        );

        pickAttachmentLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    Intent data = result.getData();
                    if (result.getResultCode() == RESULT_OK && data != null && data.getData() != null) {
                        handlePickedAttachment(data.getData());
                    }
                }
        );

        cameraCaptureLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    Uri camUri = pendingCameraUri;
                    pendingCameraUri = null;
                    if (result.getResultCode() == RESULT_OK && camUri != null) {
                        handlePickedAttachment(camUri, "Camera photo");
                    } else if (pendingCameraFile != null && pendingCameraFile.exists()) {
                        pendingCameraFile.delete();
                    }
                }
        );
    }

    private void handleIntentExtrasAndShare(Intent intent) {
        if (intent == null) return;
        String openTab = intent.getStringExtra(EXTRA_OPEN_TAB);
        if (TAB_NAME_MODELS.equals(openTab)) {
            intent.removeExtra(EXTRA_OPEN_TAB);
            setActiveTab(TAB_MODELS_ORB);
            return;
        }
        if (!Intent.ACTION_SEND.equals(intent.getAction())) return;
        setActiveTab(TAB_WORKSPACE);
        String type = intent.getType();
        String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (sharedText != null && !sharedText.trim().isEmpty()) {
            promptInput.setText(sharedText.trim());
            promptInput.setSelection(promptInput.getText().length());
        }
        if (type != null && (type.startsWith("image/") || "application/pdf".equalsIgnoreCase(type))) {
            Uri streamUri = getParcelableExtraCompat(intent, Intent.EXTRA_STREAM);
            if (streamUri != null) {
                handlePickedAttachment(streamUri);
            }
        } else if (sharedText != null && !sharedText.trim().isEmpty()) {
            Toast.makeText(this, "Shared text ready — tap ↑ to send or pick a rewrite style", Toast.LENGTH_SHORT).show();
        }
        intent.setAction(Intent.ACTION_MAIN);
    }

    @SuppressWarnings("deprecation")
    private Uri getParcelableExtraCompat(Intent intent, String key) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getParcelableExtra(key, Uri.class);
        }
        return intent.getParcelableExtra(key);
    }

    private void buildUi() {
        LinearLayout root = GlassUi.createSpatialRoot(this);

        // 1. Clean Frosted Header
        LinearLayout topHeader = new LinearLayout(this);
        topHeader.setOrientation(LinearLayout.VERTICAL);
        topHeader.setPadding(dp(16), dp(10), dp(16), dp(8));

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);

        heroOrb = new GlowOrbView(this);
        heroOrb.setOnClickListener(v ->
                setActiveTab(activeTab == TAB_ORB_DESIGNER ? TAB_WORKSPACE : TAB_ORB_DESIGNER));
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

        Button chatsBtn = GlassUi.makeGlassButton(this, "Chats", 11, false);
        chatsBtn.setPadding(dp(11), 0, dp(11), 0);
        chatsBtn.setOnClickListener(v -> showChatLibraryDialog());
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        chLp.rightMargin = dp(6);
        brandRow.addView(chatsBtn, chLp);

        Button clearBtn = GlassUi.makeGlassButton(this, "New", 11, false);
        clearBtn.setPadding(dp(11), 0, dp(11), 0);
        clearBtn.setOnClickListener(v -> {
            setActiveTab(TAB_WORKSPACE);
            startNewChatSession();
        });
        brandRow.addView(clearBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)));
        topHeader.addView(brandRow);

        // 3-Tab Segmented Navigation Rail: Workspace | Models & Orb | Orb Designer
        LinearLayout segRail = new LinearLayout(this);
        segRail.setOrientation(LinearLayout.HORIZONTAL);
        segRail.setPadding(dp(4), dp(4), dp(4), dp(4));
        segRail.setBackground(GlassUi.glassWell(this, 99));

        tabWorkspaceBtn = GlassUi.makeGlassButton(this, "Workspace", 11, false);
        tabWorkspaceBtn.setOnClickListener(v -> setActiveTab(TAB_WORKSPACE));

        tabModelsOrbBtn = GlassUi.makeGlassButton(this, "Models & Orb", 11, false);
        tabModelsOrbBtn.setOnClickListener(v -> setActiveTab(TAB_MODELS_ORB));

        tabOrbBtn = GlassUi.makeGlassButton(this, "Orb Designer", 11, false);
        tabOrbBtn.setOnClickListener(v -> setActiveTab(TAB_ORB_DESIGNER));

        segRail.addView(tabWorkspaceBtn, new LinearLayout.LayoutParams(0, dp(34), 1f));
        segRail.addView(tabModelsOrbBtn, new LinearLayout.LayoutParams(0, dp(34), 1.12f));
        segRail.addView(tabOrbBtn, new LinearLayout.LayoutParams(0, dp(34), 1f));

        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(10);
        topHeader.addView(segRail, segLp);

        // Single non-intrusive banner shown ONLY on Workspace when Floating Orb needs setup/re-enable
        orbAlertBanner = new LinearLayout(this);
        orbAlertBanner.setOrientation(LinearLayout.HORIZONTAL);
        orbAlertBanner.setGravity(Gravity.CENTER_VERTICAL);
        orbAlertBanner.setPadding(dp(12), dp(8), dp(12), dp(8));
        orbAlertBanner.setBackground(GlassUi.glassCard(this, 14, false));
        orbAlertBanner.setVisibility(View.GONE);
        orbAlertBanner.setOnClickListener(v -> setActiveTab(TAB_MODELS_ORB));

        orbAlertText = new TextView(this);
        orbAlertText.setText("● Floating Orb is Off — Tap to enable in Models & Orb");
        orbAlertText.setTextColor(GlassUi.ACCENT_WARM);
        orbAlertText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        orbAlertText.setTypeface(GlassUi.FONT_MEDIUM);
        orbAlertBanner.addView(orbAlertText, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView bannerChevron = new TextView(this);
        bannerChevron.setText("Setup →");
        bannerChevron.setTextColor(GlassUi.TEXT_PRIMARY);
        bannerChevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        bannerChevron.setTypeface(GlassUi.FONT_MEDIUM);
        orbAlertBanner.addView(bannerChevron);

        LinearLayout.LayoutParams obLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        obLp.topMargin = dp(8);
        topHeader.addView(orbAlertBanner, obLp);

        root.addView(topHeader);

        // 2a. Scrollable Spatial Chat Workspace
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

        // 2b. Dedicated Models & Orb Tab
        modelsSettingsScroll = buildModelsAndOrbTab();
        modelsSettingsScroll.setVisibility(View.GONE);
        root.addView(modelsSettingsScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 2c. Interactive Orb Designer Studio
        orbStudioView = new OrbStudioView(this, new OrbStudioView.OnStudioListener() {
            @Override
            public void onOrbConfigUpdated(OrbConfig updated) {
                if (heroOrb != null) heroOrb.applyConfig(updated);
                if (emptyStageOrb != null) emptyStageOrb.applyConfig(updated);
            }

            @Override
            public void onCloseStudio() {
                setActiveTab(TAB_WORKSPACE);
            }
        });
        orbStudioView.setVisibility(View.GONE);
        root.addView(orbStudioView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 3. Dedicated Model Selector Bar (distinct obsidian dropdown pill above mode chips)
        modelSelectorRow = new LinearLayout(this);
        modelSelectorRow.setOrientation(LinearLayout.HORIZONTAL);
        modelSelectorRow.setGravity(Gravity.CENTER_VERTICAL);
        modelSelectorRow.setPadding(dp(14), dp(4), dp(14), dp(2));

        TextView modelPrefixTv = new TextView(this);
        modelPrefixTv.setText("MODEL");
        modelPrefixTv.setTextColor(GlassUi.TEXT_MUTED);
        modelPrefixTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        modelPrefixTv.setTypeface(GlassUi.FONT_MEDIUM);
        modelPrefixTv.setLetterSpacing(0.10f);
        modelPrefixTv.setPadding(dp(2), 0, dp(8), 0);
        modelSelectorRow.addView(modelPrefixTv);

        modelSelectorPill = new LinearLayout(this);
        modelSelectorPill.setOrientation(LinearLayout.HORIZONTAL);
        modelSelectorPill.setGravity(Gravity.CENTER_VERTICAL);
        modelSelectorPill.setPadding(dp(11), dp(6), dp(10), dp(6));
        modelSelectorPill.setOnClickListener(v -> showModelSwitcherDialog());

        modelSelectorDot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotLp.rightMargin = dp(8);
        modelSelectorPill.addView(modelSelectorDot, dotLp);

        modelSelectorNameTv = new TextView(this);
        modelSelectorNameTv.setText("Gemini Nano");
        modelSelectorNameTv.setTextColor(GlassUi.TEXT_PRIMARY);
        modelSelectorNameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        modelSelectorNameTv.setTypeface(GlassUi.FONT_MEDIUM);
        modelSelectorPill.addView(modelSelectorNameTv);

        modelSelectorTagTv = new TextView(this);
        modelSelectorTagTv.setText("NPU");
        modelSelectorTagTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        modelSelectorTagTv.setTypeface(GlassUi.FONT_MEDIUM);
        modelSelectorTagTv.setPadding(dp(6), dp(1), dp(6), dp(1));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tagLp.leftMargin = dp(7);
        modelSelectorPill.addView(modelSelectorTagTv, tagLp);

        modelSelectorChevronTv = new TextView(this);
        modelSelectorChevronTv.setText("▾");
        modelSelectorChevronTv.setTextColor(GlassUi.TEXT_SECONDARY);
        modelSelectorChevronTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        modelSelectorChevronTv.setPadding(dp(8), 0, dp(1), 0);
        modelSelectorPill.addView(modelSelectorChevronTv);

        modelSelectorRow.addView(modelSelectorPill, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        root.addView(modelSelectorRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 3b. Scrollable Writing Mode Strip (built-in modes + custom presets + "+ Preset")
        chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsScroll.setPadding(dp(14), dp(4), dp(14), dp(4));
        chipsScroll.setClipToPadding(false);
        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        rebuildModeChips();
        chipsScroll.addView(chipsRow);
        root.addView(chipsScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 4. Floating Smoked Glass Composer Dock (with Image / PDF / Camera Attachment Strip)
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
        attachBtn.setOnClickListener(v -> showAttachmentMenu());
        LinearLayout.LayoutParams atLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        atLp.rightMargin = dp(8);
        composerPill.addView(attachBtn, atLp);

        promptInput = new EditText(this);
        promptInput.setHint("Ask Gemini Nano or attach Photo/PDF...");
        promptInput.setHintTextColor(GlassUi.TEXT_MUTED);
        promptInput.setTextColor(GlassUi.TEXT_PRIMARY);
        promptInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        promptInput.setTypeface(GlassUi.FONT_REGULAR);
        promptInput.setBackground(null);
        promptInput.setMaxLines(4);
        promptInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        promptInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        promptInput.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND && !isGenerating) {
                submitPrompt(promptInput.getText() != null ? promptInput.getText().toString() : "");
                return true;
            }
            return false;
        });

        sendBtn = GlassUi.makeGlassButton(this, "↑", 17, true);
        sendBtn.setOnClickListener(v -> {
            if (isGenerating) {
                stopActiveGeneration();
            } else {
                submitPrompt(promptInput.getText() != null ? promptInput.getText().toString() : "");
            }
        });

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

    private ScrollView buildModelsAndOrbTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(6), dp(16), dp(26));

        // SECTION 1: AI MODELS
        body.addView(sectionLabel("AI MODELS · 100% OFFLINE"));

        // Card 1: Gemini Nano
        nanoEngineCard = new LinearLayout(this);
        nanoEngineCard.setOrientation(LinearLayout.VERTICAL);
        nanoEngineCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        nanoEngineCard.setBackground(GlassUi.glassCard(this, 18, false));
        nanoEngineCard.setOnClickListener(v -> switchActiveEngine(GeminiRewriteEngine.ENGINE_AICORE));

        LinearLayout nanoRow = new LinearLayout(this);
        nanoRow.setOrientation(LinearLayout.HORIZONTAL);
        nanoRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout nanoTextCol = new LinearLayout(this);
        nanoTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView nanoTitle = new TextView(this);
        nanoTitle.setText("Gemini Nano (Built-in)");
        nanoTitle.setTextColor(GlassUi.TEXT_PRIMARY);
        nanoTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        nanoTitle.setTypeface(GlassUi.FONT_MEDIUM);

        TextView nanoDesc = new TextView(this);
        nanoDesc.setText("Fast on-device NPU · Best for quick rewrites & chat");
        nanoDesc.setTextColor(GlassUi.TEXT_SECONDARY);
        nanoDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        nanoDesc.setPadding(0, dp(2), 0, 0);
        nanoTextCol.addView(nanoTitle);
        nanoTextCol.addView(nanoDesc);

        nanoEngineBadge = makeStatusPill("Checking");
        nanoRow.addView(nanoTextCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        nanoRow.addView(nanoEngineBadge, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        nanoEngineCard.addView(nanoRow);

        nanoWarningTv = new TextView(this);
        nanoWarningTv.setText("Android AICore is disabled on this phone. Enable it to use Gemini Nano.");
        nanoWarningTv.setTextColor(GlassUi.ACCENT_WARM);
        nanoWarningTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        nanoWarningTv.setLineSpacing(0f, 1.25f);
        nanoWarningTv.setPadding(0, dp(8), 0, 0);
        nanoWarningTv.setVisibility(View.GONE);
        nanoEngineCard.addView(nanoWarningTv);

        enableAiCoreBtn = GlassUi.makeGlassButton(this, "Enable Android AICore", 11, true);
        enableAiCoreBtn.setVisibility(View.GONE);
        enableAiCoreBtn.setOnClickListener(v -> openAiCoreAppSettings());
        LinearLayout.LayoutParams ecLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(36));
        ecLp.topMargin = dp(8);
        nanoEngineCard.addView(enableAiCoreBtn, ecLp);

        prepareNanoBtn = GlassUi.makeGlassButton(this, "Prepare Gemini Nano", 11, true);
        prepareNanoBtn.setVisibility(View.GONE);
        prepareNanoBtn.setOnClickListener(v -> triggerModelDownload());
        LinearLayout.LayoutParams pnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(36));
        pnLp.topMargin = dp(8);
        nanoEngineCard.addView(prepareNanoBtn, pnLp);
        body.addView(nanoEngineCard);

        // Card 2: Gemma 4
        gemmaEngineCard = new LinearLayout(this);
        gemmaEngineCard.setOrientation(LinearLayout.VERTICAL);
        gemmaEngineCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        gemmaEngineCard.setBackground(GlassUi.glassCard(this, 18, false));
        gemmaEngineCard.setOnClickListener(v -> {
            if (rewriteEngine != null && rewriteEngine.isLiteRtConfigured()) {
                switchActiveEngine(GeminiRewriteEngine.ENGINE_LITERT);
            } else {
                Toast.makeText(this, "Download Gemma 4 below first to use it.", Toast.LENGTH_SHORT).show();
            }
        });

        LinearLayout gemmaRow = new LinearLayout(this);
        gemmaRow.setOrientation(LinearLayout.HORIZONTAL);
        gemmaRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout gemmaTextCol = new LinearLayout(this);
        gemmaTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView gemmaTitle = new TextView(this);
        gemmaTitle.setText("Gemma 4 (Local Vision Model)");
        gemmaTitle.setTextColor(GlassUi.TEXT_PRIMARY);
        gemmaTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        gemmaTitle.setTypeface(GlassUi.FONT_MEDIUM);

        TextView gemmaDesc = new TextView(this);
        gemmaDesc.setText("Image & PDF Vision · Deep Thinking · ~3.4 GB offline");
        gemmaDesc.setTextColor(GlassUi.TEXT_SECONDARY);
        gemmaDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        gemmaDesc.setPadding(0, dp(2), 0, 0);
        gemmaTextCol.addView(gemmaTitle);
        gemmaTextCol.addView(gemmaDesc);

        gemmaEngineBadge = makeStatusPill("Not Downloaded");
        gemmaRow.addView(gemmaTextCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        gemmaRow.addView(gemmaEngineBadge, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        gemmaEngineCard.addView(gemmaRow);

        // State A: Installed Gemma 4 controls
        gemmaInstalledBox = new LinearLayout(this);
        gemmaInstalledBox.setOrientation(LinearLayout.VERTICAL);
        gemmaInstalledBox.setPadding(dp(11), dp(10), dp(11), dp(10));
        gemmaInstalledBox.setBackground(GlassUi.glassWell(this, 14));

        gemmaInstalledInfoTv = new TextView(this);
        gemmaInstalledInfoTv.setTextColor(GlassUi.TEXT_SECONDARY);
        gemmaInstalledInfoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        gemmaInstalledInfoTv.setLineSpacing(0f, 1.30f);
        gemmaInstalledBox.addView(gemmaInstalledInfoTv);

        multiModelListBox = new LinearLayout(this);
        multiModelListBox.setOrientation(LinearLayout.VERTICAL);
        gemmaInstalledBox.addView(multiModelListBox, topMarginLp(8));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        loadLiteRtBtn = GlassUi.makeGlassButton(this, "Load into RAM", 11, true);
        loadLiteRtBtn.setOnClickListener(v -> loadLiteRtToRam());
        unloadLiteRtBtn = GlassUi.makeGlassButton(this, "Unload RAM", 11, false);
        unloadLiteRtBtn.setOnClickListener(v -> unloadLiteRtFromRam());
        row1.addView(loadLiteRtBtn, weightLp(1.2f, 0));
        row1.addView(unloadLiteRtBtn, weightLp(1f, 6));
        gemmaInstalledBox.addView(row1, topMarginLp(10));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        thinkingToggleBtn = GlassUi.makeGlassButton(this, "Think: Fast", 10, false);
        thinkingToggleBtn.setOnClickListener(v -> toggleLiteRtThinking());
        gpuToggleBtn = GlassUi.makeGlassButton(this, "GPU: ON", 10, false);
        gpuToggleBtn.setOnClickListener(v -> toggleLiteRtGpu());
        row2.addView(thinkingToggleBtn, weightLp(1f, 0));
        row2.addView(gpuToggleBtn, weightLp(1f, 6));
        gemmaInstalledBox.addView(row2, topMarginLp(6));

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        autoUnloadToggleBtn = GlassUi.makeGlassButton(this, "Auto-Free RAM: 10m", 10, false);
        autoUnloadToggleBtn.setOnClickListener(v -> toggleAutoUnload());
        removeModelBtn = GlassUi.makeGlassButton(this, "Remove Model", 10, false);
        removeModelBtn.setTextColor(GlassUi.ACCENT_DANGER);
        removeModelBtn.setOnClickListener(v -> confirmRemoveLiteRtModel());
        row3.addView(autoUnloadToggleBtn, weightLp(1.2f, 0));
        row3.addView(removeModelBtn, weightLp(0.85f, 6));
        gemmaInstalledBox.addView(row3, topMarginLp(6));

        gemmaEngineCard.addView(gemmaInstalledBox, topMarginLp(10));

        // State B: Not Downloaded -> Clear Download + AuraType Data Folder Guide
        gemmaDownloadBox = new LinearLayout(this);
        gemmaDownloadBox.setOrientation(LinearLayout.VERTICAL);
        gemmaDownloadBox.setPadding(dp(12), dp(11), dp(12), dp(11));
        gemmaDownloadBox.setBackground(GlassUi.glassWell(this, 14));

        TextView dlTitle = new TextView(this);
        dlTitle.setText("Download Gemma 4 for Offline Vision");
        dlTitle.setTextColor(GlassUi.TEXT_PRIMARY);
        dlTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        dlTitle.setTypeface(GlassUi.FONT_MEDIUM);
        gemmaDownloadBox.addView(dlTitle);

        gemmaDownloadStatusTv = new TextView(this);
        gemmaDownloadStatusTv.setText(
                "AuraType stays 100% offline with zero internet permission. "
                        + "Download gemma-4-E4B-it.litertlm (~3.4 GB) in your browser, then save or place it inside AuraType's models folder:"
        );
        gemmaDownloadStatusTv.setTextColor(GlassUi.TEXT_SECONDARY);
        gemmaDownloadStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        gemmaDownloadStatusTv.setLineSpacing(0f, 1.30f);
        gemmaDownloadStatusTv.setPadding(0, dp(4), 0, dp(8));
        gemmaDownloadBox.addView(gemmaDownloadStatusTv);

        TextView pathBox = new TextView(this);
        pathBox.setText(rewriteEngine.getExternalModelsDisplayPath());
        pathBox.setTextColor(GlassUi.ACCENT_ICE);
        pathBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        pathBox.setTypeface(Typeface.MONOSPACE);
        pathBox.setPadding(dp(10), dp(8), dp(10), dp(8));
        pathBox.setBackground(GlassUi.glassCard(this, 10, false));
        pathBox.setTextIsSelectable(true);
        gemmaDownloadBox.addView(pathBox);

        downloadGemmaBtn = GlassUi.makeGlassButton(this, "Download Gemma 4 (~3.4 GB)", 12, true);
        downloadGemmaBtn.setOnClickListener(v -> openGemmaDownloadPage());
        LinearLayout.LayoutParams dlBtnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
        dlBtnLp.topMargin = dp(10);
        gemmaDownloadBox.addView(downloadGemmaBtn, dlBtnLp);

        LinearLayout dlSecondaryRow = new LinearLayout(this);
        dlSecondaryRow.setOrientation(LinearLayout.HORIZONTAL);
        copyFolderPathBtn = GlassUi.makeGlassButton(this, "Copy Path", 10, false);
        copyFolderPathBtn.setOnClickListener(v -> copyTextToClipboard(rewriteEngine.getExternalModelsDisplayPath()));
        scanFolderBtn = GlassUi.makeGlassButton(this, "Scan Folder", 10, false);
        scanFolderBtn.setOnClickListener(v -> scanModelsFolderNow());
        selectFromDownloadsBtn = GlassUi.makeGlassButton(this, "Pick File", 10, false);
        selectFromDownloadsBtn.setOnClickListener(v -> pickLiteRtModelFile());

        dlSecondaryRow.addView(copyFolderPathBtn, weightLp(1f, 0));
        dlSecondaryRow.addView(scanFolderBtn, weightLp(1f, 6));
        dlSecondaryRow.addView(selectFromDownloadsBtn, weightLp(1f, 6));
        gemmaDownloadBox.addView(dlSecondaryRow, topMarginLp(7));

        gemmaEngineCard.addView(gemmaDownloadBox, topMarginLp(10));
        body.addView(gemmaEngineCard, topMarginLp(10));

        // SECTION 2: FLOATING ORB & ACCESSIBILITY
        body.addView(sectionLabel("FLOATING ORB & ACCESSIBILITY"));

        LinearLayout orbCard = new LinearLayout(this);
        orbCard.setOrientation(LinearLayout.VERTICAL);
        orbCard.setPadding(dp(14), dp(13), dp(14), dp(14));
        orbCard.setBackground(GlassUi.glassCard(this, 18, true));

        LinearLayout orbHead = new LinearLayout(this);
        orbHead.setOrientation(LinearLayout.HORIZONTAL);
        orbHead.setGravity(Gravity.CENTER_VERTICAL);

        TextView orbTitle = new TextView(this);
        orbTitle.setText("Floating Keyboard Orb");
        orbTitle.setTextColor(GlassUi.TEXT_PRIMARY);
        orbTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        orbTitle.setTypeface(GlassUi.FONT_MEDIUM);

        orbSectionBadge = makeStatusPill("Checking");
        orbHead.addView(orbTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        orbHead.addView(orbSectionBadge, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        orbCard.addView(orbHead);

        orbSectionDescTv = new TextView(this);
        orbSectionDescTv.setText("Shows the AuraType orb beside your keyboard in WhatsApp, Messages, and Telegram to fix Hinglish, rewrite tone, and suggest offline replies.");
        orbSectionDescTv.setTextColor(GlassUi.TEXT_SECONDARY);
        orbSectionDescTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        orbSectionDescTv.setLineSpacing(0f, 1.32f);
        orbSectionDescTv.setPadding(0, dp(6), 0, dp(10));
        orbCard.addView(orbSectionDescTv);

        enableOrbCtaBtn = GlassUi.makeGlassButton(this, "Enable Floating Orb", 12, true);
        enableOrbCtaBtn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        orbCard.addView(enableOrbCtaBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40)));

        LinearLayout orbSecondaryRow = new LinearLayout(this);
        orbSecondaryRow.setOrientation(LinearLayout.HORIZONTAL);
        Button appInfoBtn = GlassUi.makeGlassButton(this, "App Info (Allow Restricted)", 10, false);
        appInfoBtn.setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        });
        unmuteAppsBtn = GlassUi.makeGlassButton(this, "Unmute Apps", 10, false);
        unmuteAppsBtn.setVisibility(View.GONE);
        unmuteAppsBtn.setOnClickListener(v -> {
            GlowAccessibilityService.clearMutedPackages(this);
            Toast.makeText(this, "Orb re-enabled in all apps", Toast.LENGTH_SHORT).show();
            refreshStatuses();
        });
        orbSecondaryRow.addView(appInfoBtn, weightLp(1.2f, 0));
        orbSecondaryRow.addView(unmuteAppsBtn, weightLp(1f, 6));
        orbCard.addView(orbSecondaryRow, topMarginLp(8));

        TextView tileTipTv = new TextView(this);
        tileTipTv.setText("Tip: Add \"AuraType Orb\" to Samsung Quick Settings to pause/resume in 1 tap. Select text in any app and tap \"AuraType AI\" to rewrite without opening the keyboard.");
        tileTipTv.setTextColor(GlassUi.TEXT_MUTED);
        tileTipTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tileTipTv.setLineSpacing(0f, 1.28f);
        tileTipTv.setPadding(0, dp(10), 0, 0);
        orbCard.addView(tileTipTv);

        body.addView(orbCard);

        // SECTION 3: CUSTOM WRITING PRESETS
        body.addView(sectionLabel("CUSTOM WRITING PRESETS"));
        LinearLayout presetCard = new LinearLayout(this);
        presetCard.setOrientation(LinearLayout.VERTICAL);
        presetCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        presetCard.setBackground(GlassUi.glassCard(this, 18, false));

        TextView presetDesc = new TextView(this);
        presetDesc.setText("Create reusable 1-tap chips (e.g., Slack Update, Email Follow-up, Translate to Odia) synced across Workspace and the Floating Orb.");
        presetDesc.setTextColor(GlassUi.TEXT_SECONDARY);
        presetDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        presetDesc.setLineSpacing(0f, 1.28f);
        presetDesc.setPadding(0, 0, 0, dp(10));
        presetCard.addView(presetDesc);

        Button addPresetBtn = GlassUi.makeGlassButton(this, "+ Create Custom Preset", 11, true);
        addPresetBtn.setOnClickListener(v -> showCreatePresetDialog());
        presetCard.addView(addPresetBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(36)));
        body.addView(presetCard);

        scroll.addView(body);
        return scroll;
    }

    private void openGemmaDownloadPage() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(GeminiRewriteEngine.GEMMA4_DOWNLOAD_URL));
            startActivity(i);
            Toast.makeText(
                    this,
                    "Download gemma-4-E4B-it.litertlm, then tap Pick File or move it into " + rewriteEngine.getExternalModelsDisplayPath(),
                    Toast.LENGTH_LONG
            ).show();
        } catch (Exception e) {
            Toast.makeText(this, "No browser app found to open download link.", Toast.LENGTH_SHORT).show();
        }
    }

    private void scanModelsFolderNow() {
        if (rewriteEngine == null) return;
        boolean found = rewriteEngine.scanForLiteRtModel();
        if (found) {
            Toast.makeText(this, "Found " + rewriteEngine.getLiteRtModelName() + "!", Toast.LENGTH_SHORT).show();
            switchActiveEngine(GeminiRewriteEngine.ENGINE_LITERT);
        } else {
            Toast.makeText(
                    this,
                    "No .litertlm found in " + rewriteEngine.getExternalModelsDisplayPath(),
                    Toast.LENGTH_LONG
            ).show();
            refreshStatuses();
        }
    }

    private void confirmRemoveLiteRtModel() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Remove Local Gemma 4 Model?")
                .setMessage("This deletes the downloaded model file from AuraType storage and switches back to Gemini Nano.")
                .setPositiveButton("Remove", (d, w) -> clearLiteRtModel())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void restoreSavedChat() {
        currentSession = ChatStore.loadActiveSession(this);
        renderCurrentSession();
    }

    private void renderCurrentSession() {
        chatContainer.removeAllViews();
        recentTurns.clear();
        if (currentSession == null || currentSession.entries.isEmpty()) {
            starterCardsBox.setVisibility(View.VISIBLE);
            return;
        }
        starterCardsBox.setVisibility(View.GONE);
        String pendingUser = null;
        for (ChatStore.ChatEntry e : currentSession.entries) {
            if (e.isUser) {
                appendUserBubble(e.text);
                pendingUser = e.text;
            } else {
                TextView[] refs = appendAiBubble("AuraType");
                refs[0].setText(MarkdownFormatter.format(e.text));
                refs[0].setTextIsSelectable(true);
                refs[1].setText(e.meta.isEmpty() ? "Saved offline" : e.meta);
                Button copyBtn = (Button) refs[0].getTag();
                if (copyBtn != null) {
                    final String textToCopy = e.text;
                    copyBtn.setVisibility(View.VISIBLE);
                    copyBtn.setOnClickListener(v -> copyTextToClipboard(textToCopy));
                }
                if (pendingUser != null) {
                    recentTurns.add("User: " + pendingUser + "\nAssistant: " + e.text);
                    if (recentTurns.size() > 6) recentTurns.remove(0);
                    pendingUser = null;
                }
            }
        }
        scrollToBottom();
    }

    private void showChatLibraryDialog() {
        final List<ChatStore.ChatSession> all = ChatStore.loadAllSessions(this);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(18), dp(14), dp(18), dp(10));

        EditText searchEt = new EditText(this);
        searchEt.setHint("Search saved chats...");
        searchEt.setHintTextColor(GlassUi.TEXT_MUTED);
        searchEt.setTextColor(GlassUi.TEXT_PRIMARY);
        searchEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        searchEt.setSingleLine(true);
        searchEt.setPadding(dp(12), dp(9), dp(12), dp(9));
        searchEt.setBackground(GlassUi.glassWell(this, 12));
        container.addView(searchEt);

        ScrollView listScroll = new ScrollView(this);
        LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(0, dp(10), 0, dp(6));
        listScroll.addView(listBox);

        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(260));
        sLp.topMargin = dp(6);
        container.addView(listScroll, sLp);

        final AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Saved Chats (" + all.size() + ")")
                .setView(container)
                .setPositiveButton("Export Current", (d, w) -> {
                    String md = ChatStore.exportSessionAsMarkdown(currentSession);
                    if (md.isEmpty()) {
                        Toast.makeText(this, "Current chat is empty.", Toast.LENGTH_SHORT).show();
                    } else {
                        copyTextToClipboard(md);
                    }
                })
                .setNegativeButton("Close", null)
                .create();

        Runnable[] populateRef = new Runnable[1];
        populateRef[0] = () -> {
            listBox.removeAllViews();
            String q = searchEt.getText() != null ? searchEt.getText().toString().trim().toLowerCase(Locale.US) : "";
            int shown = 0;
            for (ChatStore.ChatSession s : all) {
                boolean match = q.isEmpty() || s.title.toLowerCase(Locale.US).contains(q);
                if (!match) {
                    for (ChatStore.ChatEntry ce : s.entries) {
                        if (ce.text.toLowerCase(Locale.US).contains(q)) {
                            match = true;
                            break;
                        }
                    }
                }
                if (!match) continue;
                shown++;

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(9), dp(8), dp(9));
                boolean isCur = currentSession != null && s.id.equals(currentSession.id);
                row.setBackground(GlassUi.glassCard(this, 12, isCur));

                LinearLayout textCol = new LinearLayout(this);
                textCol.setOrientation(LinearLayout.VERTICAL);
                TextView tTv = new TextView(this);
                tTv.setText((isCur ? "● " : "") + (s.title.isEmpty() ? "Untitled Chat" : s.title));
                tTv.setTextColor(isCur ? GlassUi.ACCENT_EMERALD : GlassUi.TEXT_PRIMARY);
                tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                tTv.setTypeface(GlassUi.FONT_MEDIUM);
                tTv.setMaxLines(1);
                TextView mTv = new TextView(this);
                mTv.setText(s.entries.size() + " messages");
                mTv.setTextColor(GlassUi.TEXT_MUTED);
                mTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                textCol.addView(tTv);
                textCol.addView(mTv);
                row.addView(textCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                row.setOnClickListener(v -> {
                    if (isGenerating) stopActiveGeneration();
                    currentSession = s;
                    ChatStore.setActiveSessionId(this, s.id);
                    if (rewriteEngine != null) rewriteEngine.resetChatSession();
                    setActiveTab(TAB_WORKSPACE);
                    renderCurrentSession();
                    dialog.dismiss();
                });

                Button delBtn = GlassUi.makeGlassButton(this, "✕", 10, false);
                delBtn.setOnClickListener(v -> {
                    ChatStore.deleteSession(this, s.id);
                    all.remove(s);
                    if (currentSession != null && s.id.equals(currentSession.id)) {
                        currentSession = ChatStore.loadActiveSession(this);
                        renderCurrentSession();
                    }
                    dialog.setTitle("Saved Chats (" + all.size() + ")");
                    populateRef[0].run();
                });
                row.addView(delBtn, new LinearLayout.LayoutParams(dp(28), dp(28)));

                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = dp(6);
                listBox.addView(row, rLp);
            }
            if (shown == 0) {
                TextView empty = new TextView(this);
                empty.setText(all.isEmpty() ? "No saved chats yet." : "No matching chats found.");
                empty.setTextColor(GlassUi.TEXT_MUTED);
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, dp(24), 0, dp(24));
                listBox.addView(empty);
            }
        };

        searchEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                populateRef[0].run();
            }
        });
        populateRef[0].run();
        dialog.show();
    }

    private void buildStarterBento(LinearLayout parent) {
        LinearLayout heroBox = new LinearLayout(this);
        heroBox.setOrientation(LinearLayout.VERTICAL);
        heroBox.setGravity(Gravity.CENTER_HORIZONTAL);
        heroBox.setPadding(dp(8), dp(14), dp(8), dp(20));

        emptyStageOrb = new GlowOrbView(this);
        emptyStageOrb.setOnClickListener(v -> setActiveTab(TAB_ORB_DESIGNER));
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
                "POLISH WRITING",
                "Fix grammar & clarity",
                "Turn rough notes or Hinglish into fluent English",
                "#8AB4F8",
                () -> runQuickActivity(GeminiRewriteEngine.Mode.SMART_FIX.name(),
                        "pls share updated project timeline before friday so we can finalize client release on time")
        ), halfLp(true));
        row1.addView(makeStarterCard(
                "PROFESSIONAL EMAIL",
                "Draft a polite update",
                "Write clear, respectful replies for work",
                "#C4B5FD",
                () -> runQuickActivity(ACTIVITY_CHAT,
                        "Draft a concise, polite email to reschedule tomorrow's 11 AM project review to 3:00 PM.")
        ), halfLp(false));
        parent.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(8);

        row2.addView(makeStarterCard(
                "SUMMARIZE & PLAN",
                "Structure action items",
                "Organize ideas, notes, or meeting checklists",
                "#5EEAD4",
                () -> runQuickActivity(ACTIVITY_CHAT,
                        "Create a concise 3-step checklist to prepare for an important client presentation.")
        ), halfLp(true));
        row2.addView(makeStarterCard(
                "CONCISE REWRITE",
                "Tighten long messages",
                "Make wordy drafts crisp and direct",
                "#F7B96F",
                () -> runQuickActivity(GeminiRewriteEngine.Mode.SHORT.name(),
                        "Thank you very much for reaching out today. I have reviewed all the documents you sent over and everything looks completely ready for us to move forward.")
        ), halfLp(false));
        parent.addView(row2, r2Lp);
    }

    private LinearLayout makeStarterCard(String badge, String title, String subtitle, String accentHex, Runnable action) {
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

        TextView titleTv = new TextView(this);
        titleTv.setText(title);
        titleTv.setTextColor(GlassUi.TEXT_PRIMARY);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        titleTv.setTypeface(GlassUi.FONT_MEDIUM);
        titleTv.setPadding(0, dp(5), 0, 0);

        TextView sub = new TextView(this);
        sub.setText(subtitle);
        sub.setTextColor(GlassUi.TEXT_MUTED);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        sub.setLineSpacing(0f, 1.22f);
        sub.setPadding(0, dp(3), 0, 0);

        card.addView(t);
        card.addView(titleTv);
        card.addView(sub);
        card.setOnClickListener(v -> action.run());
        return card;
    }

    private LinearLayout.LayoutParams halfLp(boolean left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        if (left) lp.rightMargin = dp(4);
        else lp.leftMargin = dp(4);
        return lp;
    }

    private void rebuildModeChips() {
        if (chipsRow == null) return;
        chipsRow.removeAllViews();
        activityButtons.clear();

        addActivityChip(chipsRow, ACTIVITY_CHAT, "AI Chat", null);
        for (GeminiRewriteEngine.Mode m : GeminiRewriteEngine.Mode.values()) {
            addActivityChip(chipsRow, m.name(), m.label, null);
        }
        for (PresetStore.CustomPreset cp : PresetStore.load(this)) {
            addActivityChip(chipsRow, "CUSTOM:" + cp.id, cp.label, cp);
        }

        Button addChip = GlassUi.makeGlassButton(this, "+ Preset", 11, false);
        addChip.setPadding(dp(12), 0, dp(12), 0);
        addChip.setTextColor(GlassUi.ACCENT_ICE);
        addChip.setOnClickListener(v -> showCreatePresetDialog());
        chipsRow.addView(addChip, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(31)));
        updateActivityChipsUi();
    }

    private void addActivityChip(LinearLayout row, String key, String label, PresetStore.CustomPreset customPreset) {
        Button b = GlassUi.makeGlassButton(this, label, 11, false);
        b.setPadding(dp(13), 0, dp(13), 0);
        b.setOnClickListener(v -> {
            selectedActivity = key;
            updateActivityChipsUi();
        });
        if (customPreset != null) {
            b.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Delete \"" + customPreset.label + "\"?")
                        .setMessage("Remove this custom writing preset?")
                        .setPositiveButton("Delete", (d, w) -> {
                            PresetStore.delete(this, customPreset.id);
                            if (key.equals(selectedActivity)) selectedActivity = ACTIVITY_CHAT;
                            rebuildModeChips();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                return true;
            });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(31));
        lp.rightMargin = dp(6);
        row.addView(b, lp);
        activityButtons.put(key, b);
    }

    private void showCreatePresetDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(12), dp(18), dp(6));

        EditText titleEt = new EditText(this);
        titleEt.setHint("Preset name (e.g. Slack Update)");
        titleEt.setHintTextColor(GlassUi.TEXT_MUTED);
        titleEt.setTextColor(GlassUi.TEXT_PRIMARY);
        titleEt.setSingleLine(true);
        titleEt.setPadding(dp(12), dp(10), dp(12), dp(10));
        titleEt.setBackground(GlassUi.glassWell(this, 12));
        form.addView(titleEt);

        EditText instrEt = new EditText(this);
        instrEt.setHint("Instruction (e.g. Rewrite as 3 concise bullet points for my team)");
        instrEt.setHintTextColor(GlassUi.TEXT_MUTED);
        instrEt.setTextColor(GlassUi.TEXT_PRIMARY);
        instrEt.setMinLines(3);
        instrEt.setGravity(Gravity.TOP | Gravity.START);
        instrEt.setPadding(dp(12), dp(10), dp(12), dp(10));
        instrEt.setBackground(GlassUi.glassWell(this, 12));
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        iLp.topMargin = dp(10);
        form.addView(instrEt, iLp);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("New Custom Preset")
                .setView(form)
                .setPositiveButton("Save Preset", (d, w) -> {
                    String title = titleEt.getText() != null ? titleEt.getText().toString().trim() : "";
                    String instr = instrEt.getText() != null ? instrEt.getText().toString().trim() : "";
                    PresetStore.CustomPreset added = PresetStore.add(this, title, instr);
                    if (added == null) {
                        Toast.makeText(this, "Enter both a name and instruction.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    selectedActivity = "CUSTOM:" + added.id;
                    rebuildModeChips();
                    Toast.makeText(this, "Preset \"" + added.label + "\" added!", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showModelSwitcherDialog() {
        if (rewriteEngine == null) return;
        final List<GeminiRewriteEngine.ModelFileInfo> localModels = rewriteEngine.listAvailableLiteRtModels();
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        boolean isLiteRt = rewriteEngine.isLiteRtSelected();
        String activePath = rewriteEngine.getActiveLiteRtPath();

        String nanoStatus = rewriteEngine.isAiCorePackageDisabled()
                ? "Disabled in Settings"
                : (lastNanoCode == FeatureStatus.AVAILABLE ? "Ready · NPU" : lastNanoLabel);
        labels.add((!isLiteRt ? "✓  " : "    ") + "Gemini Nano  (" + nanoStatus + ")");
        actions.add(() -> switchActiveEngine(GeminiRewriteEngine.ENGINE_AICORE));

        for (GeminiRewriteEngine.ModelFileInfo m : localModels) {
            boolean active = isLiteRt && m.path.equals(activePath);
            String sz = formatSize(m.sizeBytes);
            labels.add((active ? "✓  " : "    ") + m.shortName + (sz.isEmpty() ? "" : "  (" + sz + ")"));
            actions.add(() -> {
                rewriteEngine.selectLiteRtModel(m.path);
                refreshStatuses();
                Toast.makeText(this, "Active AI: " + m.shortName, Toast.LENGTH_SHORT).show();
            });
        }

        labels.add("⚙  Manage / Download Models...");
        actions.add(() -> setActiveTab(TAB_MODELS_ORB));

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Switch AI Model")
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void updateModelSelectorPillUi() {
        if (modelSelectorPill == null || rewriteEngine == null) return;
        boolean useLiteRt = rewriteEngine.isLiteRtSelected();
        String activeLabel = rewriteEngine.getActiveModelShortLabel();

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

        modelSelectorNameTv.setText(useLiteRt ? activeLabel : "Gemini Nano");

        GradientDrawable tagBg = new GradientDrawable();
        tagBg.setCornerRadius(dp(99));
        tagBg.setColor(Color.parseColor(useLiteRt ? "#265EEAD4" : "#248AB4F8"));
        modelSelectorTagTv.setBackground(tagBg);
        modelSelectorTagTv.setText(useLiteRt ? "Vision" : "NPU");
        modelSelectorTagTv.setTextColor(useLiteRt ? GlassUi.ACCENT_EMERALD : GlassUi.ACCENT_ICE);
    }

    private void updateActivityChipsUi() {
        for (Map.Entry<String, Button> e : activityButtons.entrySet()) {
            boolean active = e.getKey().equals(selectedActivity);
            e.getValue().setBackground(GlassUi.glassCapsule(this, active));
            e.getValue().setTextColor(active ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
        }

        updateModelSelectorPillUi();

        String activeLabel = rewriteEngine != null ? rewriteEngine.getActiveModelShortLabel() : "Gemini Nano";
        if (promptInput != null) {
            if (ACTIVITY_CHAT.equals(selectedActivity)) {
                promptInput.setHint("Ask " + activeLabel + " or attach Photo/PDF...");
            } else if (selectedActivity.startsWith("CUSTOM:")) {
                PresetStore.CustomPreset cp = PresetStore.findById(this, selectedActivity.substring(7));
                promptInput.setHint((cp != null ? cp.label : "Custom") + " with " + activeLabel + " — type text...");
            } else {
                GeminiRewriteEngine.Mode m = GeminiRewriteEngine.Mode.valueOf(selectedActivity);
                promptInput.setHint(m.label + " with " + activeLabel + " — type text...");
            }
        }
    }

    private void runQuickActivity(String modeKey, String text) {
        selectedActivity = modeKey;
        updateActivityChipsUi();
        submitPrompt(text);
    }

    private void setGeneratingState(boolean generating) {
        isGenerating = generating;
        if (heroOrb != null) heroOrb.setThinking(generating);
        if (sendBtn != null) {
            if (generating) {
                sendBtn.setText("■");
                sendBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                sendBtn.setBackground(GlassUi.glassCapsule(this, true));
                sendBtn.setTextColor(GlassUi.ACCENT_DANGER);
            } else {
                sendBtn.setText("↑");
                sendBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                sendBtn.setBackground(GlassUi.pearlCta(this, 99));
                sendBtn.setTextColor(GlassUi.TEXT_DARK_INK);
            }
        }
    }

    private void stopActiveGeneration() {
        uiRequestSeq++;
        if (rewriteEngine != null) {
            rewriteEngine.cancelCurrent();
        }
        setGeneratingState(false);
        Toast.makeText(this, "Generation stopped", Toast.LENGTH_SHORT).show();
    }

    private void submitPrompt(String rawText) {
        String text = rawText != null ? rawText.trim() : "";
        boolean hasDoc = !attachedBitmaps.isEmpty();
        if ((text.isEmpty() && !hasDoc) || isGenerating) return;
        if (hasDoc && !ACTIVITY_CHAT.equals(selectedActivity)) {
            selectedActivity = ACTIVITY_CHAT;
            updateActivityChipsUi();
        }
        if (text.isEmpty() && hasDoc) {
            text = "Analyze this attached image/document and extract all key information clearly.";
        }

        List<Bitmap> docSnapshots = new ArrayList<>();
        String docTag = "";
        if (hasDoc) {
            for (Bitmap b : attachedBitmaps) {
                if (b != null && !b.isRecycled()) {
                    docSnapshots.add(b.copy(Bitmap.Config.ARGB_8888, false));
                }
            }
            docTag = attachedLabel;
            clearAttachment();
        }

        final String submittedText = text;
        final String displayUserMsg = docTag.isEmpty() ? submittedText : ("[" + docTag + "]\n" + submittedText);
        final long reqId = ++uiRequestSeq;

        starterCardsBox.setVisibility(View.GONE);
        promptInput.setText("");
        setGeneratingState(true);

        appendUserBubble(displayUserMsg);
        TextView[] aiRefs = appendAiBubble(ACTIVITY_CHAT.equals(selectedActivity) ? "AuraType" : "Rewritten");
        TextView aiBodyTv = aiRefs[0];
        TextView aiMetaTv = aiRefs[1];
        Button aiCopyBtn = (Button) aiBodyTv.getTag();
        scrollToBottom();

        GeminiRewriteEngine.RewriteCallback cb = new GeminiRewriteEngine.RewriteCallback() {
            @Override
            public void onChunk(String partialText) {
                runOnUiThread(() -> {
                    if (reqId != uiRequestSeq || isFinishing()) return;
                    if (partialText != null && !partialText.isEmpty()) {
                        aiBodyTv.setText(partialText);
                        scrollToBottom();
                    }
                });
            }

            @Override
            public void onResult(boolean ok, String resultText, String errorOrInfo, long elapsedMs) {
                runOnUiThread(() -> {
                    if (reqId != uiRequestSeq || isFinishing()) return;
                    setGeneratingState(false);
                    if (!ok) {
                        aiBodyTv.setTextColor(GlassUi.ACCENT_DANGER);
                        aiBodyTv.setText(errorOrInfo != null && !errorOrInfo.isEmpty()
                                ? errorOrInfo : "Could not generate reply.");
                        aiMetaTv.setText("Error · " + elapsedMs + " ms");
                        return;
                    }
                    aiBodyTv.setText(MarkdownFormatter.format(resultText));
                    aiBodyTv.setTextIsSelectable(true);
                    String engineTag = (errorOrInfo != null && !errorOrInfo.isEmpty())
                            ? errorOrInfo
                            : "On-Device NPU";
                    String metaStr = elapsedMs + " ms · " + engineTag;
                    aiMetaTv.setText(metaStr);
                    if (aiCopyBtn != null) {
                        aiCopyBtn.setVisibility(View.VISIBLE);
                        aiCopyBtn.setOnClickListener(v -> copyTextToClipboard(resultText));
                    }
                    recentTurns.add("User: " + submittedText + "\nAssistant: " + resultText);
                    if (recentTurns.size() > 6) recentTurns.remove(0);

                    if (currentSession == null) currentSession = ChatStore.ChatSession.createEmpty();
                    currentSession.entries.add(new ChatStore.ChatEntry(true, displayUserMsg, ""));
                    currentSession.entries.add(new ChatStore.ChatEntry(false, resultText, metaStr));
                    ChatStore.saveSession(MainActivity.this, currentSession);
                    scrollToBottom();
                });
            }
        };

        if (ACTIVITY_CHAT.equals(selectedActivity)) {
            String history = String.join("\n", recentTurns);
            rewriteEngine.chatMultimodal(submittedText, history, docSnapshots, cb);
        } else if (selectedActivity.startsWith("CUSTOM:")) {
            for (Bitmap b : docSnapshots) {
                if (b != null && !b.isRecycled()) b.recycle();
            }
            PresetStore.CustomPreset cp = PresetStore.findById(this, selectedActivity.substring(7));
            if (cp != null) {
                rewriteEngine.rewriteWithInstruction(submittedText, cp.instruction, cb);
            } else {
                rewriteEngine.rewrite(submittedText, GeminiRewriteEngine.Mode.SMART_FIX, cb);
            }
        } else {
            for (Bitmap b : docSnapshots) {
                if (b != null && !b.isRecycled()) b.recycle();
            }
            GeminiRewriteEngine.Mode m = GeminiRewriteEngine.Mode.valueOf(selectedActivity);
            rewriteEngine.rewrite(submittedText, m, cb);
        }
    }

    private void copyTextToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("AuraType", text));
            Toast.makeText(MainActivity.this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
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
        bubble.setTextIsSelectable(true);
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

    private void startNewChatSession() {
        if (isGenerating) {
            stopActiveGeneration();
        }
        currentSession = ChatStore.ChatSession.createEmpty();
        ChatStore.setActiveSessionId(this, currentSession.id);
        chatContainer.removeAllViews();
        recentTurns.clear();
        if (rewriteEngine != null) {
            rewriteEngine.resetChatSession();
        }
        starterCardsBox.setVisibility(View.VISIBLE);
    }

    private void setActiveTab(int tab) {
        activeTab = tab;
        if (tab == TAB_ORB_DESIGNER) {
            orbStudioView.reloadFromPrefs();
        } else {
            if (emptyStageOrb != null) emptyStageOrb.reloadConfig();
            if (tab == TAB_WORKSPACE) rebuildModeChips();
        }
        chatScroll.setVisibility(tab == TAB_WORKSPACE ? View.VISIBLE : View.GONE);
        modelSelectorRow.setVisibility(tab == TAB_WORKSPACE ? View.VISIBLE : View.GONE);
        chipsScroll.setVisibility(tab == TAB_WORKSPACE ? View.VISIBLE : View.GONE);
        composerWrap.setVisibility(tab == TAB_WORKSPACE ? View.VISIBLE : View.GONE);
        modelsSettingsScroll.setVisibility(tab == TAB_MODELS_ORB ? View.VISIBLE : View.GONE);
        orbStudioView.setVisibility(tab == TAB_ORB_DESIGNER ? View.VISIBLE : View.GONE);
        updateOrbBannerVisibility();
        updateSegmentUi();
    }

    private void updateSegmentUi() {
        styleSegmentBtn(tabWorkspaceBtn, activeTab == TAB_WORKSPACE);
        styleSegmentBtn(tabModelsOrbBtn, activeTab == TAB_MODELS_ORB);
        styleSegmentBtn(tabOrbBtn, activeTab == TAB_ORB_DESIGNER);
    }

    private void styleSegmentBtn(Button btn, boolean active) {
        if (btn == null) return;
        btn.setBackground(active ? GlassUi.glassCapsule(this, true) : null);
        btn.setTextColor(active ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
    }

    private void updateOrbBannerVisibility() {
        if (orbAlertBanner == null) return;
        boolean connected = GlowAccessibilityService.isServiceConnected();
        boolean show = (activeTab == TAB_WORKSPACE) && !connected;
        orbAlertBanner.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void scrollToBottom() {
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void triggerModelDownload() {
        prepareNanoBtn.setEnabled(false);
        prepareNanoBtn.setText("Preparing Gemini Nano...");
        rewriteEngine.prepareModel(new GeminiRewriteEngine.DownloadListener() {
            @Override
            public void onProgress(String message) {
                runOnUiThread(() -> prepareNanoBtn.setText(message));
            }

            @Override
            public void onDone(boolean ok, String message) {
                runOnUiThread(() -> {
                    prepareNanoBtn.setEnabled(true);
                    prepareNanoBtn.setText("Prepare Gemini Nano");
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
                    refreshStatuses();
                });
            }
        });
    }

    private void refreshStatuses() {
        boolean orbConnected = GlowAccessibilityService.isServiceConnected();
        boolean enabledInSettings = isAccessibilityEnabledInSettings();

        if (orbAlertText != null) {
            orbAlertText.setText(enabledInSettings
                    ? "● Floating Orb needs re-enable after update — Tap to fix"
                    : "● Floating Orb is Off — Tap to enable in Models & Orb");
        }
        updateOrbBannerVisibility();

        if (orbSectionBadge != null) {
            if (orbConnected) {
                orbSectionBadge.setText("● Active");
                styleStatusPill(orbSectionBadge, true);
            } else if (enabledInSettings) {
                orbSectionBadge.setText("● Re-enable Needed");
                styleStatusPill(orbSectionBadge, false);
            } else {
                orbSectionBadge.setText("● Off");
                styleStatusPill(orbSectionBadge, false);
            }
        }
        if (orbSectionDescTv != null) {
            if (orbConnected) {
                orbSectionDescTv.setText("Floating orb is active beside your keyboard. Drag to the bottom pill to hide temporarily, or long-press the orb to mute an app.");
            } else if (enabledInSettings) {
                orbSectionDescTv.setText("AuraType Assistant is enabled in Settings but needs a quick toggle OFF → ON after an app update.");
            } else {
                orbSectionDescTv.setText("Shows the AuraType orb beside your keyboard in WhatsApp, Messages, and Telegram to fix Hinglish, rewrite tone, and suggest offline replies.");
            }
        }
        if (enableOrbCtaBtn != null) {
            enableOrbCtaBtn.setText(orbConnected ? "Open Accessibility Settings" : "Enable Floating Orb");
        }

        Set<String> mutedApps = GlowAccessibilityService.getMutedPackages(this);
        if (unmuteAppsBtn != null) {
            if (!mutedApps.isEmpty()) {
                unmuteAppsBtn.setVisibility(View.VISIBLE);
                unmuteAppsBtn.setText("Unmute " + mutedApps.size() + " Hidden App" + (mutedApps.size() == 1 ? "" : "s"));
            } else {
                unmuteAppsBtn.setVisibility(View.GONE);
            }
        }

        if (rewriteEngine != null) {
            refreshModelUi();
            rewriteEngine.checkStatus((code, label, err) -> runOnUiThread(() -> {
                lastNanoCode = code;
                lastNanoLabel = label;
                lastNanoError = err != null ? err : "";
                refreshModelUi();
            }));
        }
    }

    private void switchActiveEngine(String engine) {
        if (rewriteEngine == null) return;
        if (GeminiRewriteEngine.ENGINE_LITERT.equals(engine) && !rewriteEngine.isLiteRtConfigured()) {
            Toast.makeText(this, "Download Gemma 4 below first to use it.", Toast.LENGTH_SHORT).show();
            refreshModelUi();
            return;
        }
        rewriteEngine.setActiveEngine(engine);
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

        if (nanoEngineCard != null) {
            nanoEngineCard.setBackground(GlassUi.glassCard(this, 18, !useLiteRt));
        }
        if (gemmaEngineCard != null) {
            gemmaEngineCard.setBackground(GlassUi.glassCard(this, 18, useLiteRt));
        }

        boolean aiCoreDisabled = rewriteEngine.isAiCorePackageDisabled()
                || rewriteEngine.isAiCoreBindingError(lastNanoError);

        if (nanoEngineBadge != null) {
            boolean nanoReady = lastNanoCode == FeatureStatus.AVAILABLE && !aiCoreDisabled;
            if (aiCoreDisabled) {
                nanoEngineBadge.setText("AICore Disabled");
                styleStatusPill(nanoEngineBadge, false);
            } else if (!useLiteRt) {
                nanoEngineBadge.setText(nanoReady ? "● Active" : "● " + lastNanoLabel);
                styleStatusPill(nanoEngineBadge, nanoReady);
            } else {
                nanoEngineBadge.setText(nanoReady ? "Ready" : lastNanoLabel);
                styleStatusPill(nanoEngineBadge, nanoReady);
            }
        }
        if (nanoWarningTv != null) {
            nanoWarningTv.setVisibility(aiCoreDisabled ? View.VISIBLE : View.GONE);
        }
        if (enableAiCoreBtn != null) {
            enableAiCoreBtn.setVisibility(aiCoreDisabled ? View.VISIBLE : View.GONE);
        }
        if (prepareNanoBtn != null) {
            prepareNanoBtn.setVisibility(!aiCoreDisabled && lastNanoCode == FeatureStatus.DOWNLOADABLE ? View.VISIBLE : View.GONE);
        }

        if (gemmaEngineBadge != null) {
            if (!hasLiteRt) {
                gemmaEngineBadge.setText("Not Downloaded");
                styleStatusPill(gemmaEngineBadge, false);
            } else if (useLiteRt && loaded) {
                String backend = rewriteEngine.getLiteRtBackendLabel();
                gemmaEngineBadge.setText("● Active" + (backend.isEmpty() ? "" : " · " + backend));
                styleStatusPill(gemmaEngineBadge, true);
            } else if (useLiteRt) {
                gemmaEngineBadge.setText("● Active (Tap Load)");
                styleStatusPill(gemmaEngineBadge, true);
            } else {
                gemmaEngineBadge.setText("Downloaded");
                styleStatusPill(gemmaEngineBadge, true);
            }
        }

        if (gemmaInstalledBox != null) {
            gemmaInstalledBox.setVisibility(hasLiteRt ? View.VISIBLE : View.GONE);
        }
        if (gemmaDownloadBox != null) {
            gemmaDownloadBox.setVisibility(hasLiteRt ? View.GONE : View.VISIBLE);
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

        if (gemmaInstalledInfoTv != null && hasLiteRt) {
            String sz = formatSize(rewriteEngine.getLiteRtSizeBytes());
            double tps = rewriteEngine.getLastTokensPerSec();
            String speedStr = tps > 0.1 ? String.format(Locale.US, " · %.1f tok/s", tps) : "";
            String ram = loaded
                    ? "Loaded in RAM (" + (rewriteEngine.getLiteRtBackendLabel().isEmpty() ? "Ready" : rewriteEngine.getLiteRtBackendLabel()) + speedStr + ")"
                    : "Stored on device · auto-loads when used" + speedStr;
            gemmaInstalledInfoTv.setText("Active: " + rewriteEngine.getLiteRtModelName()
                    + (sz.isEmpty() ? "" : " · " + sz)
                    + "\nMemory: " + formatRamSummary()
                    + "\nFolder: " + rewriteEngine.getExternalModelsDisplayPath()
                    + "\nStatus: " + ram);
        }

        if (multiModelListBox != null) {
            multiModelListBox.removeAllViews();
            List<GeminiRewriteEngine.ModelFileInfo> models = rewriteEngine.listAvailableLiteRtModels();
            if (models.size() > 1) {
                String activePath = rewriteEngine.getActiveLiteRtPath();
                TextView hdr = new TextView(this);
                hdr.setText("AVAILABLE LOCAL MODELS (" + models.size() + ")");
                hdr.setTextColor(GlassUi.TEXT_MUTED);
                hdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                hdr.setTypeface(GlassUi.FONT_MEDIUM);
                hdr.setLetterSpacing(0.08f);
                hdr.setPadding(0, 0, 0, dp(4));
                multiModelListBox.addView(hdr);
                for (GeminiRewriteEngine.ModelFileInfo m : models) {
                    boolean sel = m.path.equals(activePath);
                    Button mb = GlassUi.makeGlassButton(
                            this,
                            (sel ? "✓ " : "") + m.shortName + " · " + formatSize(m.sizeBytes),
                            10,
                            sel
                    );
                    mb.setOnClickListener(v -> {
                        rewriteEngine.selectLiteRtModel(m.path);
                        refreshStatuses();
                        Toast.makeText(this, "Selected " + m.shortName, Toast.LENGTH_SHORT).show();
                    });
                    LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(30));
                    mbLp.bottomMargin = dp(4);
                    multiModelListBox.addView(mb, mbLp);
                }
            }
        }

        if (loadLiteRtBtn != null) {
            loadLiteRtBtn.setEnabled(hasLiteRt && !loaded);
            loadLiteRtBtn.setAlpha(hasLiteRt && !loaded ? 1f : 0.42f);
            loadLiteRtBtn.setText(loaded ? "In RAM ✓" : "Load into RAM");
        }
        if (unloadLiteRtBtn != null) {
            unloadLiteRtBtn.setEnabled(loaded);
            unloadLiteRtBtn.setAlpha(loaded ? 1f : 0.42f);
        }
        if (gpuToggleBtn != null) {
            boolean gpu = rewriteEngine.isLiteRtUseGpu();
            gpuToggleBtn.setText(gpu ? "GPU: ON (Auto CPU)" : "GPU: OFF (CPU)");
        }
        if (thinkingToggleBtn != null) {
            boolean deep = rewriteEngine.isLiteRtThinkingEnabled();
            thinkingToggleBtn.setText(deep ? "Think: Deep" : "Think: Fast");
            thinkingToggleBtn.setTextColor(deep ? GlassUi.ACCENT_ICE : GlassUi.TEXT_PRIMARY);
        }
        if (autoUnloadToggleBtn != null) {
            boolean autoFree = rewriteEngine.isAutoUnloadEnabled();
            autoUnloadToggleBtn.setText(autoFree ? "Auto-Free RAM: 10m" : "Auto-Free RAM: OFF");
        }

        updateActivityChipsUi();
    }

    private void pickLiteRtModelFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        intent.setType("*/*");
        try {
            pickLiteRtLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available.", Toast.LENGTH_SHORT).show();
        }
    }

    private void showAttachmentMenu() {
        String[] items = new String[]{"Take Photo (Camera)", "Choose Image or PDF"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Attach Offline Media")
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        launchCameraCapture();
                    } else {
                        pickImageOrPdfAttachment();
                    }
                })
                .show();
    }

    private void launchCameraCapture() {
        try {
            File camDir = new File(getCacheDir(), "camera");
            if (!camDir.exists()) camDir.mkdirs();
            File photoFile = new File(camDir, "capture_" + System.currentTimeMillis() + ".jpg");
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", photoFile);
            pendingCameraFile = photoFile;
            pendingCameraUri = uri;

            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            cameraCaptureLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Could not launch camera: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void pickImageOrPdfAttachment() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "application/pdf"});
        try {
            pickAttachmentLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available.", Toast.LENGTH_SHORT).show();
        }
    }

    private String queryDisplayName(Uri uri, String fallback) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0 && c.getString(idx) != null) {
                    return c.getString(idx);
                }
            }
        } catch (Exception ignored) {
        }
        return fallback;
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

    private void clearAttachment() {
        for (Bitmap b : attachedBitmaps) {
            if (b != null && !b.isRecycled()) {
                b.recycle();
            }
        }
        attachedBitmaps.clear();
        attachedLabel = "";
        if (attachmentThumb != null) attachmentThumb.setImageBitmap(null);
        if (attachmentChipBar != null) attachmentChipBar.setVisibility(View.GONE);
    }

    private void handlePickedAttachment(Uri uri) {
        handlePickedAttachment(uri, null);
    }

    private void handlePickedAttachment(Uri uri, String overrideName) {
        String name = (overrideName != null && !overrideName.isEmpty())
                ? overrideName
                : queryDisplayName(uri, "Attachment");
        final String fileName = name;
        String mime = getContentResolver().getType(uri);
        final boolean isPdf = (mime != null && mime.equalsIgnoreCase("application/pdf"))
                || fileName.toLowerCase(Locale.US).endsWith(".pdf");

        Toast.makeText(this, "Reading " + fileName + "...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            List<Bitmap> decodedPages = new ArrayList<>();
            String label = fileName;
            try {
                if (isPdf) {
                    PdfDecodeResult pdfRes = renderPdfToBitmaps(uri);
                    decodedPages.addAll(pdfRes.pages);
                    label = fileName + " (" + pdfRes.renderedPages + "/" + pdfRes.totalPages + "p)";
                } else {
                    Bitmap img = decodeImageUri(uri, 1280);
                    if (img != null) decodedPages.add(img);
                }
            } catch (Throwable ignored) {
            }
            final List<Bitmap> finalPages = decodedPages;
            final String finalLabel = label;
            runOnUiThread(() -> {
                if (finalPages.isEmpty()) {
                    Toast.makeText(MainActivity.this, "Could not read image or PDF.", Toast.LENGTH_SHORT).show();
                    return;
                }
                clearAttachment();
                attachedBitmaps.addAll(finalPages);
                attachedLabel = finalLabel;
                if (attachmentThumb != null) attachmentThumb.setImageBitmap(finalPages.get(0));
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
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream exifIs = getContentResolver().openInputStream(uri)) {
            if (exifIs != null) {
                ExifInterface exif = new ExifInterface(exifIs);
                orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            }
        } catch (Throwable ignored) {
        }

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
            Bitmap oriented = applyExifOrientation(raw, orientation);
            float scale = Math.min(1.0f, (float) maxDim / Math.max(oriented.getWidth(), oriented.getHeight()));
            if (scale < 1.0f) {
                Bitmap scaled = Bitmap.createScaledBitmap(
                        oriented,
                        Math.max(1, Math.round(oriented.getWidth() * scale)),
                        Math.max(1, Math.round(oriented.getHeight() * scale)),
                        true
                );
                if (scaled != oriented) oriented.recycle();
                return scaled;
            }
            return oriented;
        }
    }

    private Bitmap applyExifOrientation(Bitmap src, int orientation) {
        Matrix m = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.postRotate(90f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.postRotate(180f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.postRotate(270f);
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.preScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.preScale(1f, -1f);
                break;
            default:
                return src;
        }
        try {
            Bitmap rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
            if (rotated != src) src.recycle();
            return rotated;
        } catch (Throwable ignored) {
            return src;
        }
    }

    private static final class PdfDecodeResult {
        final List<Bitmap> pages;
        final int renderedPages;
        final int totalPages;

        PdfDecodeResult(List<Bitmap> pages, int renderedPages, int totalPages) {
            this.pages = pages;
            this.renderedPages = renderedPages;
            this.totalPages = totalPages;
        }
    }

    private PdfDecodeResult renderPdfToBitmaps(Uri uri) throws Exception {
        try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd == null) return new PdfDecodeResult(Collections.emptyList(), 0, 0);
            try (PdfRenderer renderer = new PdfRenderer(pfd)) {
                int total = renderer.getPageCount();
                if (total <= 0) return new PdfDecodeResult(Collections.emptyList(), 0, 0);
                int pagesToRender = Math.min(LiteRtEngineBridge.MAX_IMAGES_PER_TURN, total);
                List<Bitmap> pageBmps = new ArrayList<>();
                int maxDim = 896;
                for (int i = 0; i < pagesToRender; i++) {
                    PdfRenderer.Page page = renderer.openPage(i);
                    int pw = Math.max(1, page.getWidth());
                    int ph = Math.max(1, page.getHeight());
                    float scale = (float) maxDim / Math.max(pw, ph);
                    int outW = Math.max(1, Math.round(pw * scale));
                    int outH = Math.max(1, Math.round(ph * scale));
                    Bitmap bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(Color.WHITE);
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    page.close();
                    pageBmps.add(bmp);
                }
                return new PdfDecodeResult(pageBmps, pagesToRender, total);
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

    private void toggleLiteRtThinking() {
        if (rewriteEngine == null) return;
        boolean next = !rewriteEngine.isLiteRtThinkingEnabled();
        rewriteEngine.setLiteRtThinkingEnabled(next);
        refreshModelUi();
        Toast.makeText(
                this,
                next ? "Gemma 4 Deep Thinking ON (slower, smarter)" : "Gemma 4 Fast Mode ON",
                Toast.LENGTH_SHORT
        ).show();
    }

    private void toggleAutoUnload() {
        if (rewriteEngine == null) return;
        boolean next = !rewriteEngine.isAutoUnloadEnabled();
        rewriteEngine.setAutoUnloadEnabled(next);
        refreshModelUi();
        Toast.makeText(
                this,
                next ? "Model will auto-unload after 10 min idle" : "Auto-unload disabled",
                Toast.LENGTH_SHORT
        ).show();
    }

    private void openAiCoreAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:com.google.android.aicore"));
            startActivity(i);
            Toast.makeText(this, "Tap Enable on Android AICore, then return to AuraType.", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Open Settings → Apps → Android AICore → Enable", Toast.LENGTH_LONG).show();
        }
    }

    private String formatRamSummary() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return "Unavailable";
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return String.format(Locale.US, "%.1f GB free / %.1f GB total",
                    mi.availMem / (1024.0 * 1024.0 * 1024.0),
                    mi.totalMem / (1024.0 * 1024.0 * 1024.0));
        } catch (Throwable ignored) {
            return "Unavailable";
        }
    }

    private String formatSize(long bytes) {
        if (bytes <= 0L) return "";
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
        return (bytes / (1024L * 1024L)) + " MB";
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(GlassUi.TEXT_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTypeface(GlassUi.FONT_MEDIUM);
        tv.setLetterSpacing(0.08f);
        tv.setPadding(dp(4), dp(14), dp(4), dp(8));
        return tv;
    }

    private LinearLayout.LayoutParams topMarginLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout.LayoutParams weightLp(float weight, int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(33), weight);
        if (leftMarginDp > 0) lp.leftMargin = dp(leftMarginDp);
        return lp;
    }

    private TextView makeStatusPill(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(GlassUi.TEXT_SECONDARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTypeface(GlassUi.FONT_MEDIUM);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(5), dp(10), dp(5));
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
