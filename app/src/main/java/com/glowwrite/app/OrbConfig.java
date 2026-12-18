package com.glowwrite.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

/**
 * Holds visual appearance & oscillation parameters for AuraType's floating GlowOrbView.
 * All settings persist offline in SharedPreferences("auratype_orb_prefs").
 */
public class OrbConfig {

    public static final String PREFS_NAME = "auratype_orb_prefs";

    private static final String KEY_PRESET = "orb_preset_id";
    private static final String KEY_PATTERN = "orb_wave_pattern";
    private static final String KEY_SHELL = "orb_shell_mode";
    private static final String KEY_COLOR_PRIMARY = "orb_color_primary";
    private static final String KEY_COLOR_SECONDARY = "orb_color_secondary";
    private static final String KEY_SPEED = "orb_speed_factor";
    private static final String KEY_AMPLITUDE = "orb_amp_factor";
    private static final String KEY_GLOW = "orb_glow_factor";
    private static final String KEY_SIZE_DP = "orb_size_dp";

    // Style Presets
    public static final String PRESET_AURORA = "AURORA";
    public static final String PRESET_ECLIPSE = "ECLIPSE";
    public static final String PRESET_SIRI = "SIRI";
    public static final String PRESET_SOLAR = "SOLAR";
    public static final String PRESET_EMERALD = "EMERALD";
    public static final String PRESET_VIOLET = "VIOLET";
    public static final String PRESET_ARCTIC = "ARCTIC";
    public static final String PRESET_CUSTOM = "CUSTOM";

    // Oscillation Wave Patterns
    public static final String PATTERN_AURORA = "AURORA";     // Original dual opposing plasma ribbons
    public static final String PATTERN_HORIZON = "HORIZON";   // App-icon glowing plasma equator band
    public static final String PATTERN_SIRI = "SIRI";         // Multi-harmonic interwoven Siri silk prism waves
    public static final String PATTERN_BREATHE = "BREATHE";   // Expanding/contracting radial core + gentle sway
    public static final String PATTERN_RIPPLE = "RIPPLE";     // Multi-crest energetic interference wave
    public static final String PATTERN_ORBIT = "ORBIT";       // Tilted elliptical light ring orbiting inside

    // Sphere Shell Finishes
    public static final String SHELL_CRYSTAL = "CRYSTAL";     // Translucent glass sphere (original)
    public static final String SHELL_OBSIDIAN = "OBSIDIAN";   // Deep pitch-black smoked obsidian (app icon)
    public static final String SHELL_FROSTED = "FROSTED";     // Soft frosted slate midnight sphere

    public String presetId = PRESET_AURORA;
    public String wavePattern = PATTERN_AURORA;
    public String shellMode = SHELL_CRYSTAL;
    public int primaryColor = Color.parseColor("#22D3EE");   // Main lower/crest plasma glow
    public int secondaryColor = Color.parseColor("#FDBA74"); // Accent warm/halo flare color
    public float speedFactor = 1.0f;     // 0.35 .. 2.50
    public float amplitudeFactor = 1.0f; // 0.20 .. 2.00
    public float glowIntensity = 1.0f;   // 0.35 .. 1.80
    public int sizeDp = 60;              // 44 .. 80

    public OrbConfig() {
    }

    public OrbConfig copy() {
        OrbConfig c = new OrbConfig();
        c.presetId = presetId;
        c.wavePattern = wavePattern;
        c.shellMode = shellMode;
        c.primaryColor = primaryColor;
        c.secondaryColor = secondaryColor;
        c.speedFactor = speedFactor;
        c.amplitudeFactor = amplitudeFactor;
        c.glowIntensity = glowIntensity;
        c.sizeDp = sizeDp;
        return c;
    }

    public static OrbConfig preset(String id) {
        OrbConfig c = new OrbConfig();
        if (PRESET_ECLIPSE.equals(id)) {
            c.presetId = PRESET_ECLIPSE;
            c.wavePattern = PATTERN_HORIZON;
            c.shellMode = SHELL_OBSIDIAN;
            c.primaryColor = Color.parseColor("#68C2FF");   // Cool sapphire/ice-blue upper dispersion
            c.secondaryColor = Color.parseColor("#FF9E2C"); // Molten golden-amber lower bloom
            c.speedFactor = 0.90f;
            c.amplitudeFactor = 1.0f;
            c.glowIntensity = 1.18f;
        } else if (PRESET_SIRI.equals(id)) {
            c.presetId = PRESET_SIRI;
            c.wavePattern = PATTERN_SIRI;
            c.shellMode = SHELL_OBSIDIAN;
            c.primaryColor = Color.parseColor("#2E9BFF");   // Electric blue / aqua Siri silk wave
            c.secondaryColor = Color.parseColor("#FF7A18"); // Fiery orange-gold Siri lower ribbon
            c.speedFactor = 1.0f;
            c.amplitudeFactor = 1.05f;
            c.glowIntensity = 1.18f;
        } else if (PRESET_SOLAR.equals(id)) {
            c.presetId = PRESET_SOLAR;
            c.wavePattern = PATTERN_HORIZON;
            c.shellMode = SHELL_OBSIDIAN;
            c.primaryColor = Color.parseColor("#FB923C");
            c.secondaryColor = Color.parseColor("#F43F5E");
            c.speedFactor = 1.10f;
            c.amplitudeFactor = 1.15f;
            c.glowIntensity = 1.20f;
        } else if (PRESET_EMERALD.equals(id)) {
            c.presetId = PRESET_EMERALD;
            c.wavePattern = PATTERN_RIPPLE;
            c.shellMode = SHELL_OBSIDIAN;
            c.primaryColor = Color.parseColor("#34D399");
            c.secondaryColor = Color.parseColor("#22D3EE");
            c.speedFactor = 1.05f;
            c.amplitudeFactor = 1.05f;
            c.glowIntensity = 1.10f;
        } else if (PRESET_VIOLET.equals(id)) {
            c.presetId = PRESET_VIOLET;
            c.wavePattern = PATTERN_ORBIT;
            c.shellMode = SHELL_OBSIDIAN;
            c.primaryColor = Color.parseColor("#A855F7");
            c.secondaryColor = Color.parseColor("#F472B6");
            c.speedFactor = 1.0f;
            c.amplitudeFactor = 1.05f;
            c.glowIntensity = 1.15f;
        } else if (PRESET_ARCTIC.equals(id)) {
            c.presetId = PRESET_ARCTIC;
            c.wavePattern = PATTERN_BREATHE;
            c.shellMode = SHELL_FROSTED;
            c.primaryColor = Color.parseColor("#7DD3FC");
            c.secondaryColor = Color.parseColor("#E0F2FE");
            c.speedFactor = 0.85f;
            c.amplitudeFactor = 0.90f;
            c.glowIntensity = 1.05f;
        } else {
            c.presetId = PRESET_AURORA;
            c.wavePattern = PATTERN_AURORA;
            c.shellMode = SHELL_CRYSTAL;
            c.primaryColor = Color.parseColor("#22D3EE");
            c.secondaryColor = Color.parseColor("#FDBA74");
            c.speedFactor = 1.0f;
            c.amplitudeFactor = 1.0f;
            c.glowIntensity = 1.0f;
        }
        return c;
    }

    public static OrbConfig load(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        OrbConfig c = preset(p.getString(KEY_PRESET, PRESET_AURORA));
        c.wavePattern = p.getString(KEY_PATTERN, c.wavePattern);
        c.shellMode = p.getString(KEY_SHELL, c.shellMode);
        c.primaryColor = p.getInt(KEY_COLOR_PRIMARY, c.primaryColor);
        c.secondaryColor = p.getInt(KEY_COLOR_SECONDARY, c.secondaryColor);
        c.speedFactor = clamp(p.getFloat(KEY_SPEED, c.speedFactor), 0.35f, 2.50f);
        c.amplitudeFactor = clamp(p.getFloat(KEY_AMPLITUDE, c.amplitudeFactor), 0.20f, 2.00f);
        c.glowIntensity = clamp(p.getFloat(KEY_GLOW, c.glowIntensity), 0.35f, 1.80f);
        c.sizeDp = Math.max(44, Math.min(80, p.getInt(KEY_SIZE_DP, c.sizeDp)));
        return c;
    }

    public static void save(Context ctx, OrbConfig c) {
        if (c == null) return;
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PRESET, c.presetId)
                .putString(KEY_PATTERN, c.wavePattern)
                .putString(KEY_SHELL, c.shellMode)
                .putInt(KEY_COLOR_PRIMARY, c.primaryColor)
                .putInt(KEY_COLOR_SECONDARY, c.secondaryColor)
                .putFloat(KEY_SPEED, clamp(c.speedFactor, 0.35f, 2.50f))
                .putFloat(KEY_AMPLITUDE, clamp(c.amplitudeFactor, 0.20f, 2.00f))
                .putFloat(KEY_GLOW, clamp(c.glowIntensity, 0.35f, 1.80f))
                .putInt(KEY_SIZE_DP, Math.max(44, Math.min(80, c.sizeDp)))
                .apply();
    }

    public String getDisplayPresetName() {
        switch (presetId) {
            case PRESET_ECLIPSE: return "App Icon Eclipse";
            case PRESET_SIRI: return "Siri Prism";
            case PRESET_SOLAR: return "Solar Flare";
            case PRESET_EMERALD: return "Emerald Pulse";
            case PRESET_VIOLET: return "Royal Nebula";
            case PRESET_ARCTIC: return "Arctic Halo";
            case PRESET_CUSTOM: return "Custom Studio";
            default: return "Aurora Crystal";
        }
    }

    public String getDisplayPatternName() {
        switch (wavePattern) {
            case PATTERN_HORIZON: return "App Icon Wave";
            case PATTERN_SIRI: return "Siri Silk Waves";
            case PATTERN_BREATHE: return "Breathing Core";
            case PATTERN_RIPPLE: return "Plasma Ripple";
            case PATTERN_ORBIT: return "Orbital Ring";
            default: return "Dual Aurora";
        }
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    public static int withAlpha(int color, int alpha0to255) {
        int a = Math.max(0, Math.min(255, alpha0to255));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    public static int mixColor(int c1, int c2, float ratio) {
        float t = clamp(ratio, 0f, 1f);
        float inv = 1f - t;
        int a = Math.round(Color.alpha(c1) * inv + Color.alpha(c2) * t);
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * t);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * t);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * t);
        return Color.argb(a, r, g, b);
    }
}
