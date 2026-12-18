package com.glowwrite.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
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
            + "    float3 base = float3(0.004, 0.005, 0.008);\n"
            + "    if (uShell > 1.5) {\n"
            + "        base = mix(float3(0.06, 0.10, 0.18), float3(0.16, 0.24, 0.38), clamp(p.y * 0.5 + 0.5, 0.0, 1.0));\n"
            + "    } else if (uShell > 0.5) {\n"
            + "        base = mix(float3(0.03, 0.05, 0.10), float3(0.09, 0.15, 0.25), clamp(p.y * 0.5 + 0.5, 0.0, 1.0));\n"
            + "    }\n"
            + "\n"
            + "    // Subtle graphite-silver 3D spherical glass bevel + faint depth ring\n"
            + "    float lowerRimBoost = smoothstep(-0.25, 0.90, p.y);\n"
            + "    float3 glassSpec = float3(0.76, 0.80, 0.88) * fresnel * (0.17 + 0.22 * lowerRimBoost);\n"
            + "    glassSpec += float3(0.92, 0.95, 1.00) * fresnelRim * 0.24;\n"
            + "    float depthRing = exp(-pow((d - 0.91) / 0.045, 2.0)) * 0.035;\n"
            + "    glassSpec += float3(0.65, 0.72, 0.86) * depthRing;\n"
            + "    // Soft upper glass dome reflection arc\n"
            + "    float2 hiPos = p - float2(-0.18, -0.58);\n"
            + "    float topDomeGlow = exp(-(dot(hiPos, hiPos)) / 0.22) * smoothstep(0.0, -0.6, p.y) * 0.048;\n"
            + "    glassSpec += float3(1.0) * topDomeGlow;\n"
            + "\n"
            + "    float3 light = float3(0.0);\n"
            + "\n"
            + "    if (uPattern < 0.5) {\n"
            + "        // PATTERN 0: Exact Animated App Icon Eclipse (Tilted sculpted horizon + glass-wall caustics)\n"
            + "        float shift = 0.13 * sin(uPhase) * uAmp;\n"
            + "        float tilt = -0.145 + 0.048 * cos(uPhase * 2.0) * uAmp;\n"
            + "        float swell = 0.058 + (0.032 + 0.036 * uThinking) * (0.5 + 0.5 * sin(uPhase * 2.0)) * uAmp;\n"
            + "        float dx = p.x - shift;\n"
            + "        float bell = exp(-(dx * dx) / 0.19);\n"
            + "        float ripple = (0.012 + 0.022 * uThinking) * uAmp * sin(p.x * 5.2 - uPhase * 2.0) * exp(-(p.x * p.x) / 0.45);\n"
            + "        float yCurve = 0.055 - swell * bell + p.x * tilt + ripple;\n"
            + "        float dy = p.y - yCurve;\n"
            + "\n"
            + "        // Sculpted lens taper across center\n"
            + "        float cxSpan = p.x - shift * 0.42;\n"
            + "        float span = exp(-(cxSpan * cxSpan) / 0.21);\n"
            + "        float coreSig = 0.013 + 0.015 * span;\n"
            + "        float whiteCore = span * exp(-(dy * dy) / (coreSig * coreSig));\n"
            + "\n"
            + "        // Chromatic vertical dispersion: sapphire blue upper edge + smoky mist vs molten amber lower bloom\n"
            + "        float upD = max(0.0, -dy + 0.004);\n"
            + "        float coolHalo = span * (exp(-(upD * upD) / 0.0019) * 1.12 + exp(-(upD * upD) / 0.024) * 0.30);\n"
            + "        float coolMist = (0.20 + 0.80 * span) * exp(-(upD * upD) / 0.085) * 0.14 * smoothstep(-0.04, 0.28, -dy);\n"
            + "\n"
            + "        float dnD = max(0.0, dy + 0.004);\n"
            + "        float warmRim = span * exp(-(dnD * dnD) / 0.0022) * 1.15;\n"
            + "        float warmMist = (0.28 + 0.72 * span) * exp(-(dnD * dnD) / 0.072) * 0.40 * smoothstep(-0.06, 0.24, dy);\n"
            + "\n"
            + "        // Authentic 9 o'clock and 3 o'clock glass-wall caustic arcs aligned to the tilted horizon\n"
            + "        float rimWall = smoothstep(0.74, 0.965, d) * smoothstep(1.012, 0.945, d);\n"
            + "        float sideWeight = smoothstep(0.45, 0.88, abs(p.x));\n"
            + "        float edgeReact = 0.85 + 0.28 * sign(p.x) * sin(uPhase) * uAmp;\n"
            + "        float yEdge = 0.065 + p.x * tilt * 1.10 + 0.035 * sin(uPhase + p.x * 2.4) * uAmp;\n"
            + "        float dyRim = p.y - yEdge;\n"
            + "        float eWhite = rimWall * sideWeight * edgeReact * exp(-(dyRim * dyRim) / 0.0032) * 0.72;\n"
            + "        float eCool = rimWall * sideWeight * edgeReact * exp(-(max(0.0, -dyRim + 0.006) * max(0.0, -dyRim + 0.006)) / 0.015) * 0.95;\n"
            + "        float eWarm = rimWall * sideWeight * edgeReact * exp(-(max(0.0, dyRim + 0.006) * max(0.0, dyRim + 0.006)) / 0.026) * 0.98;\n"
            + "        float eWarmTrail = rimWall * sideWeight * edgeReact * exp(-(max(0.0, dyRim) * max(0.0, dyRim)) / 0.16) * 0.24;\n"
            + "\n"
            + "        light += uPrimary * (coolHalo * 1.12 + coolMist + eCool * 1.00);\n"
            + "        light += uSecondary * (warmRim * 1.14 + warmMist + eWarm * 1.02 + eWarmTrail);\n"
            + "        light += float3(1.0, 0.99, 0.96) * (whiteCore * 1.50 + eWhite);\n"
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
            + "    } else if (uPattern < 3.5) {\n"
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
            + "    } else {\n"
            + "        // PATTERN 4: Exact Animated Siri Prism (Interwoven silk waves + white intersection heart + prismatic rim caustics)\n"
            + "        float a = (0.85 + 0.35 * uThinking) * uAmp;\n"
            + "        float envWide = exp(-(p.x * p.x) / 0.66) * smoothstep(1.01, 0.68, abs(p.x));\n"
            + "\n"
            + "        // Ribbon 1: Royal Blue -> Electric Sky top arch silk sheet\n"
            + "        float r1dx = (p.x - 0.06 * sin(uPhase)) / 0.48;\n"
            + "        float y1 = -0.02 - (0.145 + 0.045 * sin(uPhase)) * a * exp(-(r1dx * r1dx)) + 0.035 * a * sin(p.x * 4.2 - uPhase * 2.0);\n"
            + "        float span1 = exp(-(r1dx * r1dx) / 1.15) * envWide;\n"
            + "        float dy1 = p.y - y1;\n"
            + "        float sheet1 = smoothstep(y1 - 0.028, y1 + 0.025, p.y) * smoothstep(0.11, -0.02, p.y) * span1 * 0.72;\n"
            + "        float ridge1 = exp(-(dy1 * dy1) / 0.0020) * span1 * 0.95;\n"
            + "        float r1 = clamp(sheet1 + ridge1 * 0.65, 0.0, 1.3);\n"
            + "        light += mix(float3(0.12, 0.42, 1.0), uPrimary, 0.45) * (sheet1 * 0.85 + ridge1 * 1.05);\n"
            + "\n"
            + "        // Ribbon 2: Vivid Violet / Magenta-Pink left-to-center crossing wave\n"
            + "        float r2dx = (p.x + 0.26 - 0.14 * cos(uPhase)) / 0.42;\n"
            + "        float y2 = 0.015 + 0.095 * a * sin(p.x * 2.8 + uPhase) - 0.075 * a * exp(-(r2dx * r2dx));\n"
            + "        float span2 = exp(-pow((p.x + 0.22 - 0.08 * cos(uPhase)) / 0.56, 2.0)) * envWide;\n"
            + "        float dy2 = p.y - y2;\n"
            + "        float r2 = (exp(-(dy2 * dy2) / 0.0028) * 0.95 + exp(-(dy2 * dy2) / 0.014) * 0.45) * span2;\n"
            + "        float3 cViolet = mix(float3(0.68, 0.20, 1.0), float3(0.95, 0.38, 0.88), smoothstep(-0.55, 0.08, p.x));\n"
            + "        light += cViolet * (r2 * 1.05);\n"
            + "\n"
            + "        // Ribbon 3: Electric Cyan / Aqua center-right crossing wave\n"
            + "        float r3dx = (p.x - 0.18 + 0.12 * sin(uPhase)) / 0.38;\n"
            + "        float y3 = 0.010 - 0.085 * a * sin(p.x * 3.1 - uPhase * 2.0 + 1.1) * exp(-(p.x * p.x) / 0.55) - 0.035 * a * exp(-(r3dx * r3dx));\n"
            + "        float span3 = exp(-pow((p.x - 0.16 + 0.06 * sin(uPhase)) / 0.52, 2.0)) * envWide;\n"
            + "        float dy3 = p.y - y3;\n"
            + "        float r3 = (exp(-(dy3 * dy3) / 0.0024) * 1.00 + exp(-(dy3 * dy3) / 0.013) * 0.44) * span3;\n"
            + "        light += float3(0.05, 0.88, 1.0) * (r3 * 0.98);\n"
            + "\n"
            + "        // Ribbon 4: Molten Orange / Golden Yellow lower-right sweeping wave\n"
            + "        float r4dx = (p.x - 0.16 * cos(uPhase * 2.0)) / 0.45;\n"
            + "        float y4 = 0.075 + 0.055 * a * cos(p.x * 2.6 - uPhase + 0.7) * exp(-(p.x * p.x) / 0.62) + 0.045 * a * exp(-(r4dx * r4dx));\n"
            + "        float span4 = exp(-pow((p.x - 0.18) / 0.58, 2.0)) * envWide;\n"
            + "        float dy4 = p.y - y4;\n"
            + "        float r4 = (exp(-(dy4 * dy4) / 0.0026) * 1.02 + exp(-(dy4 * dy4) / 0.018) * 0.50) * span4;\n"
            + "        float3 cFire = mix(float3(1.0, 0.84, 0.22), mix(float3(1.0, 0.38, 0.04), uSecondary, 0.45), smoothstep(-0.08, 0.48, p.x));\n"
            + "        light += cFire * (r4 * 1.05);\n"
            + "\n"
            + "        // Ribbon 5: Lower-left soft pearl-white / mint-gold counter-wave\n"
            + "        float r5dx = (p.x + 0.15) / 0.46;\n"
            + "        float y5 = 0.060 + 0.050 * a * sin(p.x * 3.4 + uPhase * 2.0 + 2.1) * exp(-(r5dx * r5dx));\n"
            + "        float span5 = exp(-pow((p.x + 0.14) / 0.56, 2.0)) * envWide;\n"
            + "        float dy5 = p.y - y5;\n"
            + "        float r5 = (exp(-(dy5 * dy5) / 0.0022) * 0.82 + exp(-(dy5 * dy5) / 0.012) * 0.34) * span5;\n"
            + "        light += float3(0.88, 0.96, 1.0) * (r5 * 0.72);\n"
            + "\n"
            + "        // Additive white-hot intersection heart\n"
            + "        float overlap = max(0.0, (r1 + r2 + r3 + r4 + r5) - 0.95);\n"
            + "        float2 hc = p - float2(-0.03 * sin(uPhase), 0.045);\n"
            + "        float centerCore = exp(-(hc.x * hc.x) / 0.09 - (hc.y * hc.y) / 0.0065) * 0.82;\n"
            + "        light += float3(1.0, 0.99, 0.97) * (overlap * 0.92 + centerCore);\n"
            + "\n"
            + "        // Prismatic glass-wall rim caustics (9 o'clock violet-pearl, 3 o'clock cyan-orange)\n"
            + "        float sRimWall = smoothstep(0.75, 0.965, d) * smoothstep(1.012, 0.945, d);\n"
            + "        float sSideW = smoothstep(0.42, 0.88, abs(p.x));\n"
            + "        float sEdgeY = 0.03 + 0.035 * sin(uPhase + p.x * 2.2) * uAmp;\n"
            + "        float sDyR = p.y - sEdgeY;\n"
            + "        float leftMask = smoothstep(0.05, -0.35, p.x);\n"
            + "        float rightMask = smoothstep(-0.05, 0.35, p.x);\n"
            + "        float upArc = exp(-(max(0.0, -sDyR + 0.005) * max(0.0, -sDyR + 0.005)) / 0.022);\n"
            + "        float dnArc = exp(-(max(0.0, sDyR + 0.005) * max(0.0, sDyR + 0.005)) / 0.055);\n"
            + "        light += leftMask * sRimWall * sSideW * (float3(0.58, 0.30, 1.0) * upArc * 0.92 + float3(0.92, 0.94, 0.86) * dnArc * 0.68);\n"
            + "        light += rightMask * sRimWall * sSideW * (float3(0.20, 0.78, 1.0) * upArc * 0.90 + float3(1.0, 0.42, 0.14) * dnArc * 0.88);\n"
            + "    }\n"
            + "\n"
            + "    float3 col = base + glassSpec + (light * uGlow);\n"
            + "    col = col / (float3(1.0) + col * 0.28);\n"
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
    private final Matrix glowMatrix = new Matrix();
    private RadialGradient auroraGlowShader;
    private RadialGradient eclipseCoolShader;
    private RadialGradient eclipseWarmShader;

    private OrbConfig config;
    private ValueAnimator animator;
    private float phase = 0f;
    private boolean thinking = false;
    private boolean animationEnabled = true;
    private boolean attachedToWin = false;
    private boolean windowVisible = true;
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

    public void setAnimationEnabled(boolean enabled) {
        this.animationEnabled = enabled;
        syncAnimatorState();
        invalidate();
    }

    public void setStaticPhase(float rad) {
        this.phase = rad;
        invalidate();
    }

    private void syncAnimatorState() {
        if (animator == null) return;
        boolean shouldRun = animationEnabled && attachedToWin && windowVisible && isShown();
        if (shouldRun) {
            if (!animator.isStarted()) {
                animator.start();
            } else if (animator.isPaused()) {
                animator.resume();
            }
        } else {
            if (animator.isRunning()) {
                animator.pause();
            }
        }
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
        attachedToWin = true;
        windowVisible = getWindowVisibility() == VISIBLE;
        syncAnimatorState();
    }

    @Override
    protected void onDetachedFromWindow() {
        attachedToWin = false;
        if (animator != null) {
            animator.cancel();
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        windowVisible = (visibility == VISIBLE);
        syncAnimatorState();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        syncAnimatorState();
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

            auroraGlowShader = new RadialGradient(
                    0f, 0f, 1f,
                    new int[]{
                            Color.parseColor("#FAFFFFFF"),
                            Color.parseColor("#E8FDBA74"),
                            Color.parseColor("#C2EA580C"),
                            Color.parseColor("#339A3412"),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.24f, 0.50f, 0.76f, 1f},
                    Shader.TileMode.CLAMP
            );
            waveUpperGlowPaint.setShader(auroraGlowShader);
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

        int warmMid = OrbConfig.mixColor(sCol, Color.parseColor("#EA580C"), 0.45f);
        int warmDeep = OrbConfig.mixColor(sCol, Color.parseColor("#9A3412"), 0.65f);
        auroraGlowShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{
                        Color.parseColor("#FAFFFFFF"),
                        OrbConfig.withAlpha(sCol, alphaScaled(232, glow)),
                        OrbConfig.withAlpha(warmMid, alphaScaled(194, glow)),
                        OrbConfig.withAlpha(warmDeep, alphaScaled(51, glow)),
                        Color.TRANSPARENT
                },
                new float[]{0f, 0.24f, 0.50f, 0.76f, 1f},
                Shader.TileMode.CLAMP
        );
        eclipseCoolShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{OrbConfig.withAlpha(pCol, alphaScaled(175, glow)), Color.TRANSPARENT},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP
        );
        eclipseWarmShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{OrbConfig.withAlpha(sCol, alphaScaled(180, glow)), Color.TRANSPARENT},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP
        );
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

        if (OrbConfig.PATTERN_HORIZON.equals(config.wavePattern)
                || OrbConfig.PATTERN_SIRI.equals(config.wavePattern)) {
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
        else if (OrbConfig.PATTERN_SIRI.equals(config.wavePattern)) patternIdx = 4f;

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

        // Cool upper glow (zero-alloc via local matrix)
        if (eclipseCoolShader != null) {
            float coolR = r * 0.46f;
            glowMatrix.reset();
            glowMatrix.setScale(coolR, coolR);
            glowMatrix.postTranslate(centerX, baseY - r * 0.08f);
            eclipseCoolShader.setLocalMatrix(glowMatrix);
            horizonSecondaryGlowPaint.setShader(eclipseCoolShader);
            canvas.drawCircle(centerX, baseY - r * 0.08f, coolR, horizonSecondaryGlowPaint);
        }

        // Warm lower mist (zero-alloc via local matrix)
        if (eclipseWarmShader != null) {
            float warmR = r * 0.54f;
            glowMatrix.reset();
            glowMatrix.setScale(warmR, warmR);
            glowMatrix.postTranslate(centerX, baseY + r * 0.09f);
            eclipseWarmShader.setLocalMatrix(glowMatrix);
            waveUpperGlowPaint.setShader(eclipseWarmShader);
            canvas.drawCircle(centerX, baseY + r * 0.09f, warmR, waveUpperGlowPaint);
        }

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
        float glowRadius = Math.max(1f, r * (thinking ? 0.84f : 0.72f + 0.08f * (float) Math.sin(phase)));
        if (auroraGlowShader != null) {
            glowMatrix.reset();
            glowMatrix.setScale(glowRadius, glowRadius);
            glowMatrix.postTranslate(peakX, crestPeakY + r * 0.02f);
            auroraGlowShader.setLocalMatrix(glowMatrix);
            waveUpperGlowPaint.setShader(auroraGlowShader);
            canvas.drawCircle(peakX, crestPeakY, glowRadius, waveUpperGlowPaint);
        }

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
