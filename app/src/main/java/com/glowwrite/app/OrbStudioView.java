package com.glowwrite.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Spatial Glass Orb Designer Studio inside AuraType.
 * Clean instrument-grade smoked glass controls for selecting presets, oscillation waves,
 * glass finishes, speed, wave movement, light brightness, colors, and floating size.
 */
public class OrbStudioView extends ScrollView {

    public interface OnStudioListener {
        void onOrbConfigUpdated(OrbConfig updated);
        void onCloseStudio();
    }

    private static final String[] PRESET_ORDER = {
            OrbConfig.PRESET_ECLIPSE,
            OrbConfig.PRESET_SIRI,
            OrbConfig.PRESET_AURORA,
            OrbConfig.PRESET_SOLAR,
            OrbConfig.PRESET_EMERALD,
            OrbConfig.PRESET_VIOLET,
            OrbConfig.PRESET_ARCTIC
    };

    private static final String[][] PATTERN_ITEMS = {
            {OrbConfig.PATTERN_HORIZON, "App Icon Wave"},
            {OrbConfig.PATTERN_SIRI, "Siri Silk Waves"},
            {OrbConfig.PATTERN_AURORA, "Dual Aurora"},
            {OrbConfig.PATTERN_BREATHE, "Breathing Core"},
            {OrbConfig.PATTERN_RIPPLE, "Plasma Ripple"},
            {OrbConfig.PATTERN_ORBIT, "Orbital Ring"}
    };

    private static final String[][] SHELL_ITEMS = {
            {OrbConfig.SHELL_OBSIDIAN, "Obsidian Icon"},
            {OrbConfig.SHELL_CRYSTAL, "Clear Crystal"},
            {OrbConfig.SHELL_FROSTED, "Frosted Glass"}
    };

    private static final int[] COLOR_PALETTE = {
            Color.parseColor("#7EC8FF"), // Vision Ice Blue
            Color.parseColor("#60A5FA"), // Ice Blue
            Color.parseColor("#22D3EE"), // Cyan
            Color.parseColor("#FFAE38"), // Vision Amber Gold
            Color.parseColor("#FB923C"), // Solar Amber
            Color.parseColor("#FDBA74"), // Warm Peach
            Color.parseColor("#34D399"), // Emerald
            Color.parseColor("#A855F7"), // Violet
            Color.parseColor("#F43F5E"), // Crimson
            Color.parseColor("#F8FAFC")  // Pure White
    };

    private final OnStudioListener listener;
    private OrbConfig current;

    private GlowOrbView stageOrb;
    private TextView stageMetaTv;
    private TextView stageHintTv;

    private final Map<String, LinearLayout> presetCards = new LinkedHashMap<>();
    private final Map<String, Button> patternButtons = new LinkedHashMap<>();
    private final Map<String, Button> shellButtons = new LinkedHashMap<>();
    private final Map<Integer, View> primarySwatches = new LinkedHashMap<>();
    private final Map<Integer, View> secondarySwatches = new LinkedHashMap<>();

    private SeekBar speedSeek;
    private SeekBar ampSeek;
    private SeekBar glowSeek;
    private SeekBar sizeSeek;
    private TextView speedValTv;
    private TextView ampValTv;
    private TextView glowValTv;
    private TextView sizeValTv;
    private boolean bindingControls = false;

    public OrbStudioView(Context context, OnStudioListener listener) {
        super(context);
        this.listener = listener;
        this.current = OrbConfig.load(context);
        setFillViewport(true);
        buildContent(context);
        syncUiFromConfig();
    }

    public void reloadFromPrefs() {
        this.current = OrbConfig.load(getContext());
        syncUiFromConfig();
    }

    private void buildContent(Context ctx) {
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(6), dp(16), dp(22));

        // 1. Recessed Spatial Obsidian Showcase Stage
        LinearLayout stageCard = new LinearLayout(ctx);
        stageCard.setOrientation(LinearLayout.VERTICAL);
        stageCard.setGravity(Gravity.CENTER_HORIZONTAL);
        stageCard.setPadding(dp(16), dp(18), dp(16), dp(16));
        stageCard.setBackground(GlassUi.glassWell(ctx, 24));

        stageOrb = new GlowOrbView(ctx);
        stageOrb.setOnClickListener(v -> {
            boolean nextThink = !stageOrb.isThinking();
            stageOrb.setThinking(nextThink);
            stageHintTv.setText(nextThink
                    ? "Thinking wave burst active · Tap orb to pause boost"
                    : "Idle breathing motion · Tap orb to preview thinking burst");
        });
        stageCard.addView(stageOrb, new LinearLayout.LayoutParams(dp(132), dp(132)));

        stageMetaTv = new TextView(ctx);
        stageMetaTv.setTextColor(GlassUi.TEXT_PRIMARY);
        stageMetaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        stageMetaTv.setTypeface(GlassUi.FONT_MEDIUM);
        stageMetaTv.setLetterSpacing(-0.01f);
        stageMetaTv.setGravity(Gravity.CENTER);
        stageMetaTv.setPadding(0, dp(8), 0, dp(3));
        stageCard.addView(stageMetaTv);

        stageHintTv = new TextView(ctx);
        stageHintTv.setText("Idle breathing motion · Tap orb to preview thinking burst");
        stageHintTv.setTextColor(GlassUi.TEXT_MUTED);
        stageHintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        stageHintTv.setGravity(Gravity.CENTER);
        stageCard.addView(stageHintTv);

        body.addView(stageCard, matchWrapLp(0));

        // 2. Presets Strip (Live miniature animated spheres inside frosted glass cards)
        body.addView(sectionLabel(ctx, "STYLE PRESETS"));
        HorizontalScrollView presetScroll = new HorizontalScrollView(ctx);
        presetScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetRow = new LinearLayout(ctx);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);

        int presetIdx = 0;
        for (String id : PRESET_ORDER) {
            OrbConfig p = OrbConfig.preset(id);
            LinearLayout pCard = new LinearLayout(ctx);
            pCard.setOrientation(LinearLayout.VERTICAL);
            pCard.setGravity(Gravity.CENTER_HORIZONTAL);
            pCard.setPadding(dp(10), dp(12), dp(10), dp(11));

            GlowOrbView thumb = new GlowOrbView(ctx);
            thumb.applyConfig(p);
            thumb.setAnimationEnabled(false);
            if (OrbConfig.PRESET_ECLIPSE.equals(id)) {
                thumb.setStaticPhase(0.0f);
            } else if (OrbConfig.PRESET_SIRI.equals(id)) {
                thumb.setStaticPhase(0.35f);
            } else {
                thumb.setStaticPhase(0.7f + presetIdx * 0.9f);
            }
            pCard.addView(thumb, new LinearLayout.LayoutParams(dp(46), dp(46)));
            presetIdx++;

            TextView pName = new TextView(ctx);
            pName.setText(p.getDisplayPresetName());
            pName.setTextColor(GlassUi.TEXT_PRIMARY);
            pName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            pName.setTypeface(GlassUi.FONT_MEDIUM);
            pName.setGravity(Gravity.CENTER);
            pName.setPadding(0, dp(7), 0, 0);
            pCard.addView(pName);

            pCard.setOnClickListener(v -> {
                int keepSize = current.sizeDp;
                current = OrbConfig.preset(id);
                current.sizeDp = keepSize;
                commitAndSync();
            });

            LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(
                    dp(104), LinearLayout.LayoutParams.WRAP_CONTENT);
            pcLp.rightMargin = dp(8);
            presetRow.addView(pCard, pcLp);
            presetCards.put(id, pCard);
        }
        presetScroll.addView(presetRow);
        body.addView(presetScroll, matchWrapLp(4));

        // 3. Oscillation Wave Pattern Capsules
        body.addView(sectionLabel(ctx, "OSCILLATION ENGINE"));
        HorizontalScrollView patScroll = new HorizontalScrollView(ctx);
        patScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout patRow = new LinearLayout(ctx);
        patRow.setOrientation(LinearLayout.HORIZONTAL);
        for (String[] item : PATTERN_ITEMS) {
            String key = item[0];
            String label = item[1];
            Button b = GlassUi.makeGlassButton(ctx, label, 11, false);
            b.setPadding(dp(13), 0, dp(13), 0);
            b.setOnClickListener(v -> {
                current.wavePattern = key;
                current.presetId = detectMatchingPreset(current);
                commitAndSync();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
            lp.rightMargin = dp(6);
            patRow.addView(b, lp);
            patternButtons.put(key, b);
        }
        patScroll.addView(patRow);
        body.addView(patScroll, matchWrapLp(4));

        // 4. Glass Shell Segmented Row
        body.addView(sectionLabel(ctx, "GLASS FINISH"));
        LinearLayout shellRow = new LinearLayout(ctx);
        shellRow.setOrientation(LinearLayout.HORIZONTAL);
        shellRow.setPadding(dp(4), dp(4), dp(4), dp(4));
        shellRow.setBackground(GlassUi.glassWell(ctx, 99));
        for (String[] item : SHELL_ITEMS) {
            String key = item[0];
            String label = item[1];
            Button b = GlassUi.makeGlassButton(ctx, label, 11, false);
            b.setOnClickListener(v -> {
                current.shellMode = key;
                current.presetId = detectMatchingPreset(current);
                commitAndSync();
            });
            shellRow.addView(b, new LinearLayout.LayoutParams(0, dp(32), 1f));
            shellButtons.put(key, b);
        }
        body.addView(shellRow, matchWrapLp(4));

        // 5. Instrument Precision Sliders Card
        body.addView(sectionLabel(ctx, "OSCILLATION & OPTICS"));
        LinearLayout slidersCard = new LinearLayout(ctx);
        slidersCard.setOrientation(LinearLayout.VERTICAL);
        slidersCard.setPadding(dp(15), dp(12), dp(15), dp(14));
        slidersCard.setBackground(GlassUi.glassCard(ctx, 20, false));

        TextView[] speedRefs = addSliderRow(ctx, slidersCard, "Oscillation Speed", 215, progress -> {
            current.speedFactor = 0.35f + (progress / 100f);
            commitLiveFromSlider();
        });
        speedValTv = speedRefs[0];
        speedSeek = (SeekBar) speedRefs[0].getTag();

        TextView[] ampRefs = addSliderRow(ctx, slidersCard, "Wave Movement", 180, progress -> {
            current.amplitudeFactor = 0.20f + (progress / 100f);
            commitLiveFromSlider();
        });
        ampValTv = ampRefs[0];
        ampSeek = (SeekBar) ampRefs[0].getTag();

        TextView[] glowRefs = addSliderRow(ctx, slidersCard, "Light Brightness", 145, progress -> {
            current.glowIntensity = 0.35f + (progress / 100f);
            commitLiveFromSlider();
        });
        glowValTv = glowRefs[0];
        glowSeek = (SeekBar) glowRefs[0].getTag();

        TextView[] sizeRefs = addSliderRow(ctx, slidersCard, "Floating Size", 36, progress -> {
            current.sizeDp = 44 + progress;
            commitLiveFromSlider();
        });
        sizeValTv = sizeRefs[0];
        sizeSeek = (SeekBar) sizeRefs[0].getTag();

        body.addView(slidersCard, matchWrapLp(4));

        // 6. Custom Dispersion Colors
        body.addView(sectionLabel(ctx, "CHROMATIC PALETTE"));
        LinearLayout colorCard = new LinearLayout(ctx);
        colorCard.setOrientation(LinearLayout.VERTICAL);
        colorCard.setPadding(dp(15), dp(12), dp(15), dp(14));
        colorCard.setBackground(GlassUi.glassCard(ctx, 20, false));
        buildSwatchRow(ctx, colorCard, "Upper / Cool Dispersion", true, primarySwatches);
        buildSwatchRow(ctx, colorCard, "Lower / Warm Horizon", false, secondarySwatches);
        body.addView(colorCard, matchWrapLp(4));

        // 7. Bottom Actions (Reset Vision Eclipse | Done)
        LinearLayout actionRow = new LinearLayout(ctx);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arLp = matchWrapLp(16);

        Button resetBtn = GlassUi.makeGlassButton(ctx, "App Icon Default", 12, false);
        resetBtn.setOnClickListener(v -> {
            current = OrbConfig.preset(OrbConfig.PRESET_ECLIPSE);
            commitAndSync();
            Toast.makeText(ctx, "App Icon Eclipse applied", Toast.LENGTH_SHORT).show();
        });

        Button doneBtn = GlassUi.makeGlassButton(ctx, "Done", 12, true);
        doneBtn.setOnClickListener(v -> {
            if (listener != null) listener.onCloseStudio();
        });

        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, dp(42), 1.15f);
        rLp.rightMargin = dp(8);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(0, dp(42), 0.85f);
        actionRow.addView(resetBtn, rLp);
        actionRow.addView(doneBtn, dLp);
        body.addView(actionRow, arLp);

        addView(body);
    }

    private void buildSwatchRow(Context ctx, LinearLayout parent, String title, boolean isPrimary,
                                Map<Integer, View> map) {
        TextView lbl = new TextView(ctx);
        lbl.setText(title);
        lbl.setTextColor(GlassUi.TEXT_SECONDARY);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        lbl.setTypeface(GlassUi.FONT_MEDIUM);
        lbl.setPadding(0, isPrimary ? 0 : dp(12), 0, dp(8));
        parent.addView(lbl);

        HorizontalScrollView scroll = new HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int color : COLOR_PALETTE) {
            View dot = new View(ctx);
            dot.setOnClickListener(v -> {
                if (isPrimary) current.primaryColor = color;
                else current.secondaryColor = color;
                current.presetId = OrbConfig.PRESET_CUSTOM;
                commitAndSync();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(28), dp(28));
            lp.rightMargin = dp(8);
            row.addView(dot, lp);
            map.put(color, dot);
        }
        scroll.addView(row);
        parent.addView(scroll);
    }

    private interface IntConsumer {
        void accept(int val);
    }

    private TextView[] addSliderRow(Context ctx, LinearLayout parent, String label, int max, IntConsumer onChange) {
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(0, dp(7), 0, dp(3));

        TextView nameTv = new TextView(ctx);
        nameTv.setText(label);
        nameTv.setTextColor(GlassUi.TEXT_SECONDARY);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        nameTv.setTypeface(GlassUi.FONT_MEDIUM);

        TextView valTv = new TextView(ctx);
        valTv.setTextColor(GlassUi.TEXT_PRIMARY);
        valTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        valTv.setTypeface(GlassUi.FONT_MEDIUM);

        header.addView(nameTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(valTv);
        parent.addView(header);

        SeekBar sb = new SeekBar(ctx);
        sb.setMax(max);
        if (sb.getProgressDrawable() != null) {
            sb.getProgressDrawable().setTint(Color.parseColor("#8AB4F8"));
        }
        if (sb.getThumb() != null) {
            sb.getThumb().setTint(Color.parseColor("#F5F7FA"));
        }
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!bindingControls && fromUser) {
                    onChange.accept(progress);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                OrbConfig.save(getContext(), current);
                GlowAccessibilityService.reloadOrbAppearance();
            }
        });
        parent.addView(sb, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        valTv.setTag(sb);
        return new TextView[]{valTv};
    }

    private void commitLiveFromSlider() {
        OrbConfig.save(getContext(), current);
        stageOrb.applyConfig(current);
        updateNumericReadouts();
        GlowAccessibilityService.reloadOrbAppearance();
        if (listener != null) {
            listener.onOrbConfigUpdated(current);
        }
    }

    private void commitAndSync() {
        OrbConfig.save(getContext(), current);
        syncUiFromConfig();
        GlowAccessibilityService.reloadOrbAppearance();
        if (listener != null) {
            listener.onOrbConfigUpdated(current);
        }
    }

    private void syncUiFromConfig() {
        bindingControls = true;
        try {
            stageOrb.applyConfig(current);
            updateNumericReadouts();

            speedSeek.setProgress(Math.max(0, Math.min(215, Math.round((current.speedFactor - 0.35f) * 100f))));
            ampSeek.setProgress(Math.max(0, Math.min(180, Math.round((current.amplitudeFactor - 0.20f) * 100f))));
            glowSeek.setProgress(Math.max(0, Math.min(145, Math.round((current.glowIntensity - 0.35f) * 100f))));
            sizeSeek.setProgress(Math.max(0, Math.min(36, current.sizeDp - 44)));

            for (Map.Entry<String, LinearLayout> e : presetCards.entrySet()) {
                boolean active = e.getKey().equals(current.presetId);
                e.getValue().setBackground(GlassUi.glassCard(getContext(), 18, active));
            }

            for (Map.Entry<String, Button> e : patternButtons.entrySet()) {
                boolean active = e.getKey().equals(current.wavePattern);
                e.getValue().setBackground(GlassUi.glassCapsule(getContext(), active));
                e.getValue().setTextColor(active ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
            }
            for (Map.Entry<String, Button> e : shellButtons.entrySet()) {
                boolean active = e.getKey().equals(current.shellMode);
                e.getValue().setBackground(active ? GlassUi.glassCapsule(getContext(), true) : null);
                e.getValue().setTextColor(active ? GlassUi.TEXT_PRIMARY : GlassUi.TEXT_MUTED);
            }
            for (Map.Entry<Integer, View> e : primarySwatches.entrySet()) {
                styleSwatch(e.getValue(), e.getKey(), e.getKey() == current.primaryColor);
            }
            for (Map.Entry<Integer, View> e : secondarySwatches.entrySet()) {
                styleSwatch(e.getValue(), e.getKey(), e.getKey() == current.secondaryColor);
            }
        } finally {
            bindingControls = false;
        }
    }

    private void updateNumericReadouts() {
        stageMetaTv.setText(current.getDisplayPresetName()
                + " · " + current.getDisplayPatternName()
                + " · " + current.sizeDp + "dp");
        speedValTv.setText(String.format(Locale.US, "%.2fx", current.speedFactor));
        ampValTv.setText(String.format(Locale.US, "%.2fx", current.amplitudeFactor));
        glowValTv.setText(String.format(Locale.US, "%.0f%%", current.glowIntensity * 100f));
        sizeValTv.setText(current.sizeDp + " dp");
    }

    private String detectMatchingPreset(OrbConfig c) {
        for (String id : PRESET_ORDER) {
            OrbConfig p = OrbConfig.preset(id);
            if (p.wavePattern.equals(c.wavePattern)
                    && p.shellMode.equals(c.shellMode)
                    && p.primaryColor == c.primaryColor
                    && p.secondaryColor == c.secondaryColor) {
                return id;
            }
        }
        return OrbConfig.PRESET_CUSTOM;
    }

    private void styleSwatch(View v, int color, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setStroke(dp(selected ? 3 : 1), Color.parseColor(selected ? "#FFFFFF" : "#33FFFFFF"));
        v.setBackground(g);
    }

    private TextView sectionLabel(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(GlassUi.TEXT_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        tv.setTypeface(GlassUi.FONT_MEDIUM);
        tv.setLetterSpacing(0.10f);
        tv.setPadding(dp(2), dp(14), dp(2), dp(4));
        return tv;
    }

    private LinearLayout.LayoutParams matchWrapLp(int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topMarginDp);
        return lp;
    }

    private int dp(int v) {
        return GlassUi.dp(getContext(), v);
    }
}
