package com.glowwrite.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Floating 3D interactive glass sphere supporting:
 * 1. Original Aurora Crystal (exact multi-harmonic cyan/amber translucent waves)
 * 2. Vision Eclipse (Apple visionOS Siri obsidian glass sphere rendered with per-pixel AGSL RuntimeShader on API 33+)
 * 3. Breathing Core, Plasma Ripple, and Orbital Ring modes with real-time oscillation controls.
 */
public class GlowOrbView extends View {

    private static final String TAG = "GlowOrbView";

    // AGSL Fragment Shader (API 33+) for photorealistic 3D Obsidian Glass + Chromatic Wave Refraction
    private static final String VISION_ORB_AGSL = ""
            + "uniform float2 uRes;\n"
            + "uniform float uPhase;\n"
            + "uniform float uAmp;\n"
            + "uniform float uGlow;\n"
            + "uniform float uThinking;\n"
            + "uniform float uPattern;\n"
            + "uniform float uShell;\n"
            + "uniform float3 uPrimary;\n"
            + "uniform float3 uSecondary;\n"
            + "\n"
            + "half4 main(float2 fragCoord) {\n"
            + "    float r = max(1.0, min(uRes.x, uRes.y) * 0.45);\n"
            + "    float2 p = (fragCoord - uRes * 0.5) / r;\n"
            + "    float d = length(p);\n"
            + "\n"
            + "    // Soft outer ambient elevation shadow + faint aura\n"
            + "    if (d > 1.008) {\n"
            + "        float outT = clamp((d - 1.0) / 0.14, 0.0, 1.0);\n"
            + "        float shadowA = (1.0 - outT) * (1.0 - outT) * 0.28;\n"
            + "        float3 halo = mix(uPrimary, uSecondary, clamp(p.y * 0.5 + 0.5, 0.0, 1.0)) * ((1.0 - outT) * 0.10 * uGlow);\n"
            + "        float a = clamp(shadowA + (1.0 - outT) * 0.08 * uGlow, 0.0, 0.35);\n"
            + "        return half4(halo * a, a);\n"
            + "    }\n"
            + "\n"
            + "    float sphereAlpha = 1.0 - smoothstep(0.985, 1.008, d);\n"
            + "    float z = sqrt(max(0.0, 1.0 - min(1.0, dot(p, p))));\n"
            + "    float fresnel = pow(max(0.0001, 1.0 - z), 3.3);\n"
            + "    float fresnelRim = pow(max(0.0001, 1.0 - z), 6.2);\n"
            + "\n"
            + "    // Base dark glass volume according to selected shell\n"
            + "    float3 base = float3(0.006, 0.007, 0.010);\n"
            + "    if (uShell > 1.5) {\n"
            + "        base = mix(float3(0.06, 0.10, 0.18), float3(0.16, 0.24, 0.38), clamp(p.y * 0.5 + 0.5, 0.0, 1.0));\n"
            + "    } else if (uShell > 0.5) {\n"
            + "        base = mix(float3(0.03, 0.05, 0.10), float3(0.09, 0.15, 0.25), clamp(p.y * 0.5 + 0.5, 0.0, 1.0));\n"
            + "    }\n"
            + "\n"
            + "    // Subtle graphite-silver 3D spherical glass bevel\n"
            + "    float lowerRimBoost = smoothstep(-0.25, 0.90, p.y);\n"
            + "    float3 glassSpec = float3(0.74, 0.78, 0.86) * fresnel * (0.16 + 0.20 * lowerRimBoost);\n"
            + "    glassSpec += float3(0.90, 0.94, 1.00) * fresnelRim * 0.22;\n"
            + "    // Soft upper glass dome reflection arc\n"
            + "    float2 hiPos = p - float2(-0.18, -0.58);\n"
            + "    float topDomeGlow = exp(-(dot(hiPos, hiPos)) / 0.22) * smoothstep(0.0, -0.6, p.y) * 0.045;\n"
            + "    glassSpec += float3(1.0) * topDomeGlow;\n"
            + "\n"
            + "    float3 light = float3(0.0);\n"
            + "\n"
            + "    if (uPattern < 0.5) {\n"
            + "        // PATTERN 0: Vision Eclipse (Apple visionOS Siri Horizon Light)\n"
            + "        float shift = 0.12 * sin(uPhase) * uAmp;\n"
            + "        float tilt = -0.055 + 0.045 * cos(uPhase * 2.0) * uAmp;\n"
            + "        float swell = 0.052 + (0.028 + 0.030 * uThinking) * (0.5 + 0.5 * sin(uPhase * 2.0)) * uAmp;\n"
            + "        float dx = p.x - shift;\n"
            + "        float bell = exp(-(dx * dx) / 0.17);\n"
            + "        float ripple = (0.014 + 0.018 * uThinking) * uAmp * sin(p.x * 5.0 - uPhase * 2.0) * exp(-(p.x * p.x) / 0.42);\n"
            + "        float yCurve = 0.065 - swell * bell + p.x * tilt + ripple;\n"
            + "        float dy = p.y - yCurve;\n"
            + "\n"
            + "        // Compact tapered filament length across center\n"
            + "        float cxSpan = p.x - shift * 0.45;\n"
            + "        float span = exp(-(cxSpan * cxSpan) / 0.20);\n"
            + "        float coreSig = 0.014 + 0.014 * span;\n"
            + "        float whiteCore = span * exp(-(dy * dy) / (coreSig * coreSig));\n"
            + "\n"
            + "        // Chromatic vertical dispersion: cool ice-blue upper edge vs warm amber lower bloom\n"
            + "        float upD = max(0.0, -dy + 0.005);\n"
            + "        float coolHalo = span * (exp(-(upD * upD) / 0.0020) * 1.00 + exp(-(upD * upD) / 0.018) * 0.24);\n"
            + "\n"
            + "        float dnD = max(0.0, dy + 0.005);\n"
            + "        float warmRim = span * exp(-(dnD * dnD) / 0.0023) * 1.05;\n"
            + "        float warmMist = (0.25 + 0.75 * span) * exp(-(dnD * dnD) / 0.065) * 0.34 * smoothstep(-0.08, 0.22, dy);\n"
            + "\n"
            + "        // Curved inner-edge glass refraction flares at 9 o'clock and 3 o'clock\n"
            + "        float rimWall = smoothstep(0.68, 0.945, d) * smoothstep(1.01, 0.93, d);\n"
            + "        float sideWeight = smoothstep(0.35, 0.86, abs(p.x));\n"
            + "        float yEdge = 0.02 + p.x * tilt * 1.15 + 0.035 * sin(uPhase + p.x * 2.2) * uAmp;\n"
            + "        float dyRim = p.y - yEdge;\n"
            + "        float eWhite = rimWall * sideWeight * exp(-(dyRim * dyRim) / 0.0038) * 0.62;\n"
            + "        float eCool = rimWall * sideWeight * exp(-(max(0.0, -dyRim + 0.008) * max(0.0, -dyRim + 0.008)) / 0.014) * 0.82;\n"
            + "        float eWarm = rimWall * sideWeight * exp(-(max(0.0, dyRim + 0.008) * max(0.0, dyRim + 0.008)) / 0.024) * 0.85;\n"
            + "        float eWarmTrail = rimWall * sideWeight * exp(-(max(0.0, dyRim) * max(0.0, dyRim)) / 0.14) * 0.18;\n"
            + "\n"
            + "        light += uPrimary * (coolHalo * 1.10 + eCool * 0.95);\n"
            + "        light += uSecondary * (warmRim * 1.10 + warmMist + eWarm * 0.95 + eWarmTrail);\n"
            + "        light += float3(1.0, 0.99, 0.96) * (whiteCore * 1.45 + eWhite);\n"
            + "    } else if (uPattern < 1.5) {\n"
            + "        // PATTERN 1: Breathing Core\n"
            + "        float pulse = 0.5 + 0.5 * sin(uPhase);\n"
            + "        float2 cPos = float2(0.08 * cos(uPhase) * uAmp, 0.05 * sin(uPhase * 2.0) * uAmp);\n"
            + "        float cd = length(p - cPos);\n"
            + "        float coreR = 0.24 + 0.14 * pulse * uAmp + 0.06 * uThinking;\n"
            + "        float centerHot = exp(-(cd * cd) / (coreR * coreR * 0.30));\n"
            + "        float midGlow = exp(-(cd * cd) / (coreR * coreR * 1.35));\n"
            + "        float outerRing = exp(-pow(abs(cd - (0.58 - 0.10 * pulse * uAmp)) / 0.09, 2.0)) * 0.42;\n"
            + "        light += uPrimary * (midGlow * 0.85 + outerRing);\n"
            + "        light += uSecondary * (midGlow * 0.55 + centerHot * 0.55);\n"
            + "        light += float3(1.0) * (centerHot * 1.25);\n"
            + "    } else if (uPattern < 2.5) {\n"
            + "        // PATTERN 2: Multi-Crest Plasma Ripple\n"
            + "        float amp = (0.14 + 0.08 * uThinking) * uAmp;\n"
            + "        float w1 = sin(p.x * 5.8 - uPhase * 2.0) * amp + cos(p.x * 9.5 + uPhase * 3.0) * (amp * 0.4);\n"
            + "        float w2 = cos(p.x * 4.8 + uPhase * 2.0) * (amp * 0.85) - sin(p.x * 8.0 - uPhase) * (amp * 0.35);\n"
            + "        float dy1 = p.y - (0.04 + w1);\n"
            + "        float dy2 = p.y - (0.06 + w2);\n"
            + "        float c1 = exp(-(dy1 * dy1) / 0.00085);\n"
            + "        float g1 = exp(-(dy1 * dy1) / 0.018);\n"
            + "        float g2 = exp(-(dy2 * dy2) / 0.014);\n"
            + "        light += uPrimary * (g1 * 0.95 + g2 * 0.45);\n"
            + "        light += uSecondary * (g2 * 0.85 + exp(-(dy1 * dy1) / 0.032) * 0.30);\n"
            + "        light += float3(1.0) * (c1 * 1.30 + exp(-(dy2 * dy2) / 0.0011) * 0.65);\n"
            + "    } else {\n"
            + "        // PATTERN 3: 3D Orbital Plasma Ring\n"
            + "        float ang = -0.38 + 0.28 * sin(uPhase) * uAmp;\n"
            + "        float ca = cos(ang);\n"
            + "        float sa = sin(ang);\n"
            + "        float2 rp = float2(p.x * ca - p.y * sa, p.x * sa + p.y * ca);\n"
            + "        float ellY = 0.28 + 0.14 * abs(cos(uPhase)) * uAmp;\n"
            + "        float ed = abs(length(float2(rp.x / 0.82, rp.y / max(0.12, ellY))) - 1.0);\n"
            + "        float ringCore = exp(-(ed * ed) / 0.0032);\n"
            + "        float ringHalo = exp(-(ed * ed) / 0.035);\n"
            + "        float orbDotX = 0.82 * cos(uPhase * 2.0);\n"
            + "        float orbDotY = ellY * sin(uPhase * 2.0);\n"
            + "        float spark = exp(-dot(rp - float2(orbDotX, orbDotY), rp - float2(orbDotX, orbDotY)) / 0.045);\n"
            + "        float mixT = clamp(rp.x * 0.6 + 0.5, 0.0, 1.0);\n"
            + "        light += mix(uPrimary, uSecondary, mixT) * (ringHalo * 1.05 + spark * 0.85);\n"
            + "        light += float3(1.0) * (ringCore * 1.25 + spark * 1.10);\n"
            + "    }\n"
            + "\n"
            + "    float3 col = base + glassSpec + (light * uGlow);\n"
            + "    col = col / (float3(1.0) + col * 0.22);\n"
            + "    col = clamp(col, 0.0, 1.0);\n"
            + "    return half4(col * sphereAlpha, sphereAlpha);\n"
            + "}\n";

    private final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RuntimeShader visionShader;

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassBasePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveLowerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint secondRibbonFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint secondRibbonLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveUpperGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint horizonSecondaryGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveRidgeBloomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveRidgeCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint motePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint domeGlossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bottomCausticPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path clipCirclePath = new Path();
    private final Path lowerWavePath = new Path();
    private final Path ridgePath = new Path();
    private final Path secondWaveFillPath = new Path();
    private final Path secondWaveLinePath = new Path();

    private OrbConfig config;
    private ValueAnimator animator;
    private float phase = 0f;
    private boolean thinking = false;
    private int cachedW = 0;
    private int cachedH = 0;

    public GlowOrbView(Context context) {
        super(context);
        this.config = OrbConfig.load(context);

        waveRidgeBloomPaint.setStyle(Paint.Style.STROKE);
        waveRidgeBloomPaint.setStrokeCap(Paint.Cap.ROUND);
        waveRidgeCorePaint.setStyle(Paint.Style.STROKE);
        waveRidgeCorePaint.setStrokeCap(Paint.Cap.ROUND);
        secondRibbonLinePaint.setStyle(Paint.Style.STROKE);
        secondRibbonLinePaint.setStrokeCap(Paint.Cap.ROUND);
        rimPaint.setStyle(Paint.Style.STROKE);

        initShaderIfSupported();
        syncLayerTypeForCurrentMode();

        animator = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2.0));
        updateAnimatorDuration();
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    private void initShaderIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                visionShader = new RuntimeShader(VISION_ORB_AGSL);
                shaderPaint.setShader(visionShader);
            } catch (Throwable t) {
                Log.w(TAG, "AGSL RuntimeShader init failed, using Canvas fallback: " + t.getMessage());
                visionShader = null;
            }
        }
    }

    private boolean wantsRuntimeShader() {
        return visionShader != null
                && config != null
                && !OrbConfig.PATTERN_AURORA.equals(config.wavePattern);
    }

    private void syncLayerTypeForCurrentMode() {
        int desired = wantsRuntimeShader() ? LAYER_TYPE_NONE : LAYER_TYPE_SOFTWARE;
        if (getLayerType() != desired) {
            setLayerType(desired, null);
        }
    }

    public void reloadConfig() {
        applyConfig(OrbConfig.load(getContext()));
    }

    public void applyConfig(OrbConfig newConfig) {
        if (newConfig == null) return;
        this.config = newConfig.copy();
        syncLayerTypeForCurrentMode();
        updateAnimatorDuration();
        if (cachedW > 0 && cachedH > 0) {
            rebuildCanvasShaders(cachedW, cachedH);
        }
        invalidate();
    }

    public OrbConfig getConfig() {
        return config;
    }

    public void setThinking(boolean active) {
        this.thinking = active;
        updateAnimatorDuration();
        invalidate();
    }

    public boolean isThinking() {
        return thinking;
    }

    private void updateAnimatorDuration() {
        if (animator == null) return;
        float speed = config != null ? Math.max(0.35f, config.speedFactor) : 1.0f;
        long base = thinking ? 950L : 3200L;
        animator.setDuration(Math.max(320L, Math.round(base / speed)));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animator != null && !animator.isStarted()) {
            animator.start();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cachedW = w;
        cachedH = h;
        rebuildCanvasShaders(w, h);
    }

    private void rebuildCanvasShaders(int w, int h) {
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) * 0.44f;
        if (r <= 1f || config == null) return;

        clipCirclePath.reset();
        clipCirclePath.addCircle(cx, cy, r, Path.Direction.CW);

        boolean isDefaultAurora = OrbConfig.PRESET_AURORA.equals(config.presetId)
                || (OrbConfig.PATTERN_AURORA.equals(config.wavePattern)
                && OrbConfig.SHELL_CRYSTAL.equals(config.shellMode)
                && config.primaryColor == Color.parseColor("#22D3EE")
                && config.secondaryColor == Color.parseColor("#FDBA74"));

        if (isDefaultAurora) {
            // Exact preserved original Aurora Crystal shaders!
            shadowPaint.setShader(new RadialGradient(
                    cx, cy + r * 0.05f, r * 1.12f,
                    new int[]{
                            Color.parseColor("#55000000"),
                            Color.parseColor("#2A22D3EE"),
                            Color.TRANSPARENT
                    },
                    new float[]{0.78f, 0.90f, 1.0f},
                    Shader.TileMode.CLAMP
            ));

            glassBasePaint.setShader(new LinearGradient(
                    cx, cy - r, cx, cy + r,
                    new int[]{
                            Color.parseColor("#C8111622"),
                            Color.parseColor("#B01C2638"),
                            Color.parseColor("#A82B3E58"),
                            Color.parseColor("#B83C4F6E")
                    },
                    new float[]{0f, 0.42f, 0.72f, 1f},
                    Shader.TileMode.CLAMP
            ));

            waveLowerPaint.setShader(new LinearGradient(
                    cx, cy - r * 0.22f, cx, cy + r * 0.95f,
                    new int[]{
                            Color.parseColor("#F580F5FF"),
                            Color.parseColor("#E622D3EE"),
                            Color.parseColor("#CC2563EB"),
                            Color.parseColor("#771E3A8A"),
                            Color.parseColor("#221E293B")
                    },
                    new float[]{0f, 0.16f, 0.45f, 0.78f, 1f},
                    Shader.TileMode.CLAMP
            ));

            secondRibbonFillPaint.setShader(new LinearGradient(
                    cx, cy - r * 0.15f, cx, cy + r * 0.95f,
                    new int[]{
                            Color.parseColor("#6638BDF8"),
                            Color.parseColor("#55818CF8"),
                            Color.parseColor("#221D4ED8"),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.30f, 0.65f, 1f},
                    Shader.TileMode.CLAMP
            ));

            secondRibbonLinePaint.setStrokeWidth(Math.max(1.2f, r * 0.045f));
            secondRibbonLinePaint.setColor(Color.parseColor("#AA67E8F9"));
            secondRibbonLinePaint.setMaskFilter(new BlurMaskFilter(Math.max(1.5f, r * 0.04f), BlurMaskFilter.Blur.NORMAL));

            domeGlossPaint.setShader(new LinearGradient(
                    cx - r * 0.4f, cy - r, cx + r * 0.1f, cy - r * 0.05f,
                    new int[]{
                            Color.parseColor("#58FFFFFF"),
                            Color.parseColor("#20FFFFFF"),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.45f, 1f},
                    Shader.TileMode.CLAMP
            ));

            bottomCausticPaint.setShader(new RadialGradient(
                    cx, cy + r * 0.85f, r * 0.65f,
                    new int[]{
                            Color.parseColor("#4493C5FD"),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 1f},
                    Shader.TileMode.CLAMP
            ));

            rimPaint.setStrokeWidth(Math.max(1.5f, r * 0.045f));
            rimPaint.setShader(new SweepGradient(
                    cx, cy,
                    new int[]{
                            Color.parseColor("#99FDBA74"),
                            Color.parseColor("#8838BDF8"),
                            Color.parseColor("#8894A3B8"),
                            Color.parseColor("#99FDBA74"),
                            Color.parseColor("#88FFFFFF"),
                            Color.parseColor("#99FDBA74")
                    },
                    new float[]{0f, 0.18f, 0.35f, 0.50f, 0.75f, 1f}
            ));

            waveRidgeBloomPaint.setStrokeWidth(Math.max(3f, r * 0.16f));
            waveRidgeBloomPaint.setColor(Color.parseColor("#B8FFFFFF"));
            waveRidgeBloomPaint.setMaskFilter(new BlurMaskFilter(Math.max(2f, r * 0.10f), BlurMaskFilter.Blur.NORMAL));

            waveRidgeCorePaint.setStrokeWidth(Math.max(1.5f, r * 0.05f));
            waveRidgeCorePaint.setColor(Color.parseColor("#FAFFFFFF"));

            motePaint.setColor(Color.parseColor("#CCFFFFFF"));
            motePaint.setMaskFilter(new BlurMaskFilter(Math.max(1.2f, r * 0.04f), BlurMaskFilter.Blur.NORMAL));
            return;
        }

        // Customized Aurora or Canvas fallback shaders
        int pCol = config.primaryColor;
        int sCol = config.secondaryColor;
        float glow = config.glowIntensity;
        boolean obsidian = OrbConfig.SHELL_OBSIDIAN.equals(config.shellMode);

        shadowPaint.setShader(new RadialGradient(
                cx, cy + r * 0.05f, r * 1.12f,
                new int[]{
                        Color.parseColor("#55000000"),
                        OrbConfig.withAlpha(pCol, alphaScaled(44, glow)),
                        Color.TRANSPARENT
                },
                new float[]{0.78f, 0.90f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        if (obsidian) {
            glassBasePaint.setShader(new RadialGradient(
                    cx, cy - r * 0.2f, r * 1.05f,
                    new int[]{Color.parseColor("#FF050609"), Color.parseColor("#FF020204"), Color.parseColor("#FF10131C")},
                    new float[]{0f, 0.78f, 1f}, Shader.TileMode.CLAMP
            ));
        } else {
            glassBasePaint.setShader(new LinearGradient(
                    cx, cy - r, cx, cy + r,
                    new int[]{Color.parseColor("#C8111622"), Color.parseColor("#B01C2638"),
                            Color.parseColor("#A82B3E58"), Color.parseColor("#B83C4F6E")},
                    new float[]{0f, 0.42f, 0.72f, 1f}, Shader.TileMode.CLAMP
            ));
        }

        int pTop = OrbConfig.mixColor(pCol, Color.WHITE, 0.45f);
        int pDeep = OrbConfig.mixColor(pCol, Color.parseColor("#1E3A8A"), 0.65f);
        waveLowerPaint.setShader(new LinearGradient(
                cx, cy - r * 0.22f, cx, cy + r * 0.95f,
                new int[]{
                        OrbConfig.withAlpha(pTop, alphaScaled(245, glow)),
                        OrbConfig.withAlpha(pCol, alphaScaled(230, glow)),
                        OrbConfig.withAlpha(OrbConfig.mixColor(pCol, Color.parseColor("#2563EB"), 0.45f), alphaScaled(204, glow)),
                        OrbConfig.withAlpha(pDeep, alphaScaled(119, glow)),
                        Color.parseColor("#221E293B")
                },
                new float[]{0f, 0.16f, 0.45f, 0.78f, 1f},
                Shader.TileMode.CLAMP
        ));

        secondRibbonFillPaint.setShader(new LinearGradient(
                cx, cy - r * 0.15f, cx, cy + r * 0.95f,
                new int[]{
                        OrbConfig.withAlpha(pCol, alphaScaled(102, glow)),
                        OrbConfig.withAlpha(sCol, alphaScaled(85, glow)),
                        Color.parseColor("#221D4ED8"),
                        Color.TRANSPARENT
                },
                new float[]{0f, 0.30f, 0.65f, 1f},
                Shader.TileMode.CLAMP
        ));

        secondRibbonLinePaint.setStrokeWidth(Math.max(1.2f, r * 0.045f));
        secondRibbonLinePaint.setColor(OrbConfig.withAlpha(pTop, alphaScaled(170, glow)));
        secondRibbonLinePaint.setMaskFilter(new BlurMaskFilter(Math.max(1.5f, r * 0.04f), BlurMaskFilter.Blur.NORMAL));

        domeGlossPaint.setShader(new LinearGradient(
                cx - r * 0.4f, cy - r, cx + r * 0.1f, cy - r * 0.05f,
                new int[]{Color.parseColor(obsidian ? "#22FFFFFF" : "#58FFFFFF"), Color.TRANSPARENT},
                new float[]{0f, 0.85f}, Shader.TileMode.CLAMP
        ));

        bottomCausticPaint.setShader(new RadialGradient(
                cx, cy + r * 0.85f, r * 0.65f,
                new int[]{OrbConfig.withAlpha(sCol, obsidian ? 40 : 68), Color.TRANSPARENT},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP
        ));

        rimPaint.setStrokeWidth(Math.max(1.5f, r * 0.04f));
        rimPaint.setShader(new SweepGradient(
                cx, cy,
                new int[]{Color.parseColor("#6694A3B8"), Color.parseColor("#44CBD5E1"), Color.parseColor("#6694A3B8")},
                new float[]{0f, 0.5f, 1f}
        ));

        waveRidgeBloomPaint.setStrokeWidth(Math.max(3f, r * 0.16f));
        waveRidgeBloomPaint.setColor(OrbConfig.withAlpha(Color.WHITE, alphaScaled(184, glow)));
        waveRidgeBloomPaint.setMaskFilter(new BlurMaskFilter(Math.max(2f, r * 0.10f), BlurMaskFilter.Blur.NORMAL));

        waveRidgeCorePaint.setStrokeWidth(Math.max(1.5f, r * 0.05f));
        waveRidgeCorePaint.setColor(Color.parseColor("#FAFFFFFF"));

        motePaint.setColor(Color.parseColor("#CCFFFFFF"));
        motePaint.setMaskFilter(new BlurMaskFilter(Math.max(1.2f, r * 0.04f), BlurMaskFilter.Blur.NORMAL));
    }

    private int alphaScaled(int baseAlpha, float glow) {
        return Math.max(12, Math.min(255, Math.round(baseAlpha * (0.55f + 0.45f * glow))));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 2f || h <= 2f || config == null) return;

        // 1. Hardware-accelerated AGSL 3D Spatial Shader path for Vision Eclipse / Breathe / Ripple / Orbit
        if (wantsRuntimeShader() && canvas.isHardwareAccelerated()) {
            try {
                drawWithRuntimeShader(canvas, w, h);
                return;
            } catch (Throwable t) {
                Log.w(TAG, "Shader draw fallback: " + t.getMessage());
            }
        }

        // 2. Canvas path: exact preserved Original Aurora Crystal (or Canvas fallback for Eclipse on < API 33)
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) * 0.44f;
        if (r <= 1f) return;

        canvas.drawCircle(cx, cy + r * 0.04f, r * 1.12f, shadowPaint);

        int save = canvas.save();
        canvas.clipPath(clipCirclePath);
        canvas.drawRect(cx - r, cy - r, cx + r, cy + r, glassBasePaint);

        if (OrbConfig.PATTERN_HORIZON.equals(config.wavePattern)) {
            drawCanvasEclipseFallback(canvas, cx, cy, r);
        } else {
            drawAuroraWaves(canvas, cx, cy, r);
        }

        canvas.drawCircle(cx, cy, r * 0.96f, domeGlossPaint);
        canvas.drawCircle(cx, cy + r * 0.35f, r * 0.75f, bottomCausticPaint);
        canvas.drawCircle(cx, cy, r - rimPaint.getStrokeWidth() * 0.5f, rimPaint);
        canvas.restoreToCount(save);
    }

    private void drawWithRuntimeShader(Canvas canvas, float w, float h) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || visionShader == null) return;

        float patternIdx = 0f;
        if (OrbConfig.PATTERN_BREATHE.equals(config.wavePattern)) patternIdx = 1f;
        else if (OrbConfig.PATTERN_RIPPLE.equals(config.wavePattern)) patternIdx = 2f;
        else if (OrbConfig.PATTERN_ORBIT.equals(config.wavePattern)) patternIdx = 3f;

        float shellIdx = 0f;
        if (OrbConfig.SHELL_CRYSTAL.equals(config.shellMode)) shellIdx = 1f;
        else if (OrbConfig.SHELL_FROSTED.equals(config.shellMode)) shellIdx = 2f;

        visionShader.setFloatUniform("uRes", w, h);
        visionShader.setFloatUniform("uPhase", phase);
        visionShader.setFloatUniform("uAmp", config.amplitudeFactor);
        visionShader.setFloatUniform("uGlow", config.glowIntensity);
        visionShader.setFloatUniform("uThinking", thinking ? 1.0f : 0.0f);
        visionShader.setFloatUniform("uPattern", patternIdx);
        visionShader.setFloatUniform("uShell", shellIdx);
        visionShader.setFloatUniform("uPrimary",
                Color.red(config.primaryColor) / 255f,
                Color.green(config.primaryColor) / 255f,
                Color.blue(config.primaryColor) / 255f);
        visionShader.setFloatUniform("uSecondary",
                Color.red(config.secondaryColor) / 255f,
                Color.green(config.secondaryColor) / 255f,
                Color.blue(config.secondaryColor) / 255f);

        canvas.drawRect(0f, 0f, w, h, shaderPaint);
    }

    private void drawCanvasEclipseFallback(Canvas canvas, float cx, float cy, float r) {
        float ampFactor = config.amplitudeFactor;
        float glow = config.glowIntensity;
        int pCol = config.primaryColor;
        int sCol = config.secondaryColor;

        float shift = (float) Math.sin(phase) * (r * 0.12f * ampFactor);
        float centerX = cx + shift * 0.45f;
        float baseY = cy + r * 0.065f;

        ridgePath.reset();
        int steps = 36;
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            float x = (cx - r * 0.56f) + t * (1.12f * r);
            float bell = (float) Math.exp(-Math.pow((x - centerX) / (r * 0.34f), 2));
            float y = baseY - (r * 0.06f * ampFactor * bell) + (x - cx) * (-0.06f);
            if (i == 0) ridgePath.moveTo(x, y);
            else ridgePath.lineTo(x, y);
        }

        // Cool upper glow
        horizonSecondaryGlowPaint.setShader(new RadialGradient(
                centerX, baseY - r * 0.08f, r * 0.46f,
                new int[]{OrbConfig.withAlpha(pCol, alphaScaled(175, glow)), Color.TRANSPARENT},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(centerX, baseY - r * 0.08f, r * 0.46f, horizonSecondaryGlowPaint);

        // Warm lower mist
        waveUpperGlowPaint.setShader(new RadialGradient(
                centerX, baseY + r * 0.09f, r * 0.54f,
                new int[]{OrbConfig.withAlpha(sCol, alphaScaled(180, glow)), Color.TRANSPARENT},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(centerX, baseY + r * 0.09f, r * 0.54f, waveUpperGlowPaint);

        canvas.drawPath(ridgePath, waveRidgeBloomPaint);
        canvas.drawPath(ridgePath, waveRidgeCorePaint);
    }

    /**
     * Exact preserved Original Aurora Crystal dual-wave fluid renderer.
     */
    private void drawAuroraWaves(Canvas canvas, float cx, float cy, float r) {
        float ampFactor = config.amplitudeFactor;
        float glow = config.glowIntensity;
        boolean defaultAmber = config.secondaryColor == Color.parseColor("#FDBA74")
                && OrbConfig.PRESET_AURORA.equals(config.presetId);

        float sway = (float) Math.sin(phase) * (thinking ? r * 0.24f : r * 0.18f) * ampFactor;
        float swell = 0.78f + 0.28f * (float) Math.sin(phase * 2.0);
        float peakX = cx + sway;
        float amp1 = (thinking ? r * 0.27f : r * 0.20f) * swell * ampFactor;
        float baseY = cy + r * 0.06f;

        lowerWavePath.reset();
        ridgePath.reset();
        secondWaveFillPath.reset();
        secondWaveLinePath.reset();

        int steps = 44;
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            float x = (cx - r * 1.05f) + t * (2.10f * r);

            float dist1 = (x - peakX) / (r * 0.40f);
            float bell1 = (float) Math.exp(-(dist1 * dist1));
            float travel1 = (float) (Math.sin(t * Math.PI * 2.6 - phase) * (r * 0.065f * ampFactor)
                    + Math.sin(t * Math.PI * 4.4 + phase * 2.0) * (r * 0.030f * ampFactor));
            float y1 = baseY - (bell1 * amp1) + travel1;

            float peakX2 = cx - sway * 0.85f;
            float dist2 = (x - peakX2) / (r * 0.48f);
            float bell2 = (float) Math.exp(-(dist2 * dist2));
            float travel2 = (float) (Math.sin(t * Math.PI * 2.2 + phase * 2.0) * (r * 0.075f * ampFactor)
                    + Math.cos(t * Math.PI * 3.6 - phase) * (r * 0.030f * ampFactor));
            float amp2 = (thinking ? r * 0.22f : r * 0.16f) * ampFactor;
            float y2 = (cy + r * 0.10f) - (bell2 * amp2) + travel2;

            if (i == 0) {
                lowerWavePath.moveTo(x, y1);
                ridgePath.moveTo(x, y1);
                secondWaveFillPath.moveTo(x, y2);
                secondWaveLinePath.moveTo(x, y2);
            } else {
                lowerWavePath.lineTo(x, y1);
                ridgePath.lineTo(x, y1);
                secondWaveFillPath.lineTo(x, y2);
                secondWaveLinePath.lineTo(x, y2);
            }
        }

        lowerWavePath.lineTo(cx + r * 1.05f, cy + r * 1.05f);
        lowerWavePath.lineTo(cx - r * 1.05f, cy + r * 1.05f);
        lowerWavePath.close();

        secondWaveFillPath.lineTo(cx + r * 1.05f, cy + r * 1.05f);
        secondWaveFillPath.lineTo(cx - r * 1.05f, cy + r * 1.05f);
        secondWaveFillPath.close();

        float crestPeakY = baseY - amp1;
        float glowRadius = r * (thinking ? 0.84f : 0.72f + 0.08f * (float) Math.sin(phase));
        if (defaultAmber) {
            waveUpperGlowPaint.setShader(new RadialGradient(
                    peakX, crestPeakY + r * 0.02f, glowRadius,
                    new int[]{
                            Color.parseColor("#FAFFFFFF"),
                            Color.parseColor("#E8FDBA74"),
                            Color.parseColor("#C2EA580C"),
                            Color.parseColor("#339A3412"),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.24f, 0.50f, 0.76f, 1f},
                    Shader.TileMode.CLAMP
            ));
        } else {
            int sCol = config.secondaryColor;
            int warmMid = OrbConfig.mixColor(sCol, Color.parseColor("#EA580C"), 0.45f);
            int warmDeep = OrbConfig.mixColor(sCol, Color.parseColor("#9A3412"), 0.65f);
            waveUpperGlowPaint.setShader(new RadialGradient(
                    peakX, crestPeakY + r * 0.02f, glowRadius,
                    new int[]{
                            Color.parseColor("#FAFFFFFF"),
                            OrbConfig.withAlpha(sCol, alphaScaled(232, glow)),
                            OrbConfig.withAlpha(warmMid, alphaScaled(194, glow)),
                            OrbConfig.withAlpha(warmDeep, alphaScaled(51, glow)),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.24f, 0.50f, 0.76f, 1f},
                    Shader.TileMode.CLAMP
            ));
        }
        canvas.drawCircle(peakX, crestPeakY, glowRadius, waveUpperGlowPaint);

        canvas.drawPath(secondWaveFillPath, secondRibbonFillPaint);
        canvas.drawPath(secondWaveLinePath, secondRibbonLinePaint);

        canvas.drawPath(lowerWavePath, waveLowerPaint);
        canvas.drawPath(ridgePath, waveRidgeBloomPaint);
        canvas.drawPath(ridgePath, waveRidgeCorePaint);

        drawMote(canvas, cx - r * 0.28f, cy + r * 0.28f, r, 0f, 0.032f);
        drawMote(canvas, cx + r * 0.22f, cy + r * 0.36f, r, (float) (Math.PI * 0.7), 0.028f);
        drawMote(canvas, cx + r * 0.04f, cy + r * 0.18f, r, (float) (Math.PI * 1.3), 0.024f);
    }

    private void drawMote(Canvas canvas, float baseX, float baseY, float r, float offset, float sizeRatio) {
        float amp = config != null ? config.amplitudeFactor : 1.0f;
        float mx = baseX + (float) Math.sin(phase + offset) * (r * 0.10f * amp);
        float my = baseY + (float) Math.cos(phase * 2.0 + offset) * (r * 0.07f * amp);
        float alpha = 0.45f + 0.50f * (0.5f + 0.5f * (float) Math.sin(phase + offset));
        motePaint.setAlpha(Math.round(alpha * 220));
        canvas.drawCircle(mx, my, Math.max(1.2f, r * sizeRatio), motePaint);
    }
}
