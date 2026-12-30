package com.acquiring.android

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs

/**
 * Optimized AGSL fragment shader reproducing [ConoscopicOptics.evaluatePixelArgb] on the GPU
 * (Android 13+ / API 33+):
 * - Frame-constant orthogonal rotation matrix `M` (`uMCol0..2`) and transpose `M^T` hoisted to CPU
 * - Exact double-angle Jones reduction (`cos 2psi`, `sin 2psi`) eliminating `atan` and 6 trig calls/line
 * - Fast closed-form no-compensator & no-gyrotropy paths plus exact 4-line collapsed compensator
 * - Loop early-exit (`break`), Blend/Michel-Levy `pow` skip, FP16 (`half3`) color accumulation
 * - Analytic gradient-adaptive supersampling (`1x` -> `2-tap` -> `2x2 RGSS` on dense outer rings)
 */
internal const val CONOSCOPIC_AGSL_SHADER = """
uniform float2 uResolution;
uniform float3 uMCol0;
uniform float3 uMCol1;
uniform float3 uMCol2;
// (sinV, cosV, gammaCoeff, opticalActivity)
uniform float4 uOpticParams;
// (cos(A-P), sin(A-P), cos(A+P), sin(A+P))
uniform float4 uPolarParams;
// (cosP, sinP, cosA, sinA)
uniform float4 uPolAnaCosSin;
// (sharpness, sepMix, overallIntensity, fringeRate)
uniform float4 uExtraParams;
// (showCrosshairs, hasCompensator, viewCos, viewSin)
uniform float4 uViewFlags;
uniform int uLineCount;
uniform float uLineGammaScale[8];
uniform float uLineRhoScale[8];
uniform float uLineSinV[8];
uniform float uLineCosV[8];
uniform float uWeight[8];
uniform float uLinePeakWeight[8];
uniform float uColorR[8];
uniform float uColorG[8];
uniform float uColorB[8];
uniform float uPhaseOffset[8];
uniform float uCompCos[8];
uniform float uCompSin[8];

const float NA_OVER_N = 0.85 / 1.55;
const float NA_OVER_N_SQ = NA_OVER_N * NA_OVER_N;

half3 sampleConoscopicLinear(float2 uv) {
    float r2 = dot(uv, uv);
    if (r2 > 1.0) {
        return half3(0.0);
    }

    float2 uvRot = float2(
        uv.x * uViewFlags.z + uv.y * uViewFlags.w,
        -uv.x * uViewFlags.w + uv.y * uViewFlags.z
    );
    float sxLab = uvRot.x * NA_OVER_N;
    float syLab = uvRot.y * NA_OVER_N;
    float szLab = sqrt(max(1.0 - sxLab * sxLab - syLab * syLab, 0.0001));

    // 1+2. Combined stage rotation + crystal cut tilt via CPU-hoisted orthogonal matrix M
    float3 sXtal = uMCol0 * sxLab + uMCol1 * syLab + uMCol2 * szLab;

    // 3. Mean optic axes for Biot-Fresnel vibration azimuth & axial factor
    float sinV = uOpticParams.x;
    float cosV = uOpticParams.y;
    float3 a1 = float3(sinV, 0.0, cosV);
    float3 a2 = float3(-sinV, 0.0, cosV);

    float dot1 = clamp(dot(sXtal, a1), -1.0, 1.0);
    float dot2 = clamp(dot(sXtal, a2), -1.0, 1.0);

    float axialFactor = max(abs(dot1), abs(dot2)) * sXtal.z / szLab;
    float effectiveRho = uOpticParams.w * axialFactor;

    // 4. Biot-Fresnel eigen-vibration azimuth
    float3 p1 = a1 - sXtal * dot1;
    float3 p2 = a2 - sXtal * dot2;
    float len1 = length(p1);
    float len2 = length(p2);

    float3 slowXtal = float3(0.0, 1.0, 0.0);
    if (len1 > 1e-5 && len2 > 1e-5) {
        float3 u1 = p1 / len1;
        float3 u2 = p2 / len2;
        float3 bPlus = u1 + u2;
        float lenPlus = length(bPlus);
        if (lenPlus > 1e-4) {
            slowXtal = bPlus / lenPlus;
        } else {
            float3 bMinus = u1 - u2;
            float3 c = cross(sXtal, bMinus);
            float cLen = length(c);
            if (cLen > 1e-5) {
                slowXtal = c / cLen;
            }
        }
    }

    // 5. Transform slow vector back into lab XY plane via exact transpose M^T
    float labX = dot(uMCol0, slowXtal);
    float labY = dot(uMCol1, slowXtal);
    float labLen2 = labX * labX + labY * labY;
    float cos2Psi = 1.0;
    float sin2Psi = 0.0;
    if (labLen2 > 1e-12) {
        float invLen2 = 1.0 / labLen2;
        cos2Psi = (labX * labX - labY * labY) * invLen2;
        sin2Psi = (2.0 * labX * labY) * invLen2;
    }

    float cosAPDiff = uPolarParams.x;
    float sinAPDiff = uPolarParams.y;
    float cosAPDiff2 = cosAPDiff * cosAPDiff;
    float cosAP2Psi = uPolarParams.z * cos2Psi + uPolarParams.w * sin2Psi;
    float cosAP2Psi2 = cosAP2Psi * cosAP2Psi;

    bool hasComp = uViewFlags.y > 0.5;
    bool hasRho = abs(effectiveRho) > 1e-4;
    float cosP = uPolAnaCosSin.x;
    float sinP = uPolAnaCosSin.y;
    float cosA = uPolAnaCosSin.z;
    float sinA = uPolAnaCosSin.w;
    float cosP2Psi = cosP * cos2Psi + sinP * sin2Psi;
    float sinP2Psi = sinP * cos2Psi - cosP * sin2Psi;

    // 6. Spectral summation with per-line optic-axis dispersion (r<v / r>v) + exact pitch ring ratios
    float sharpness = uExtraParams.x;
    float sepMix = uExtraParams.y;
    bool useCrisp = sepMix > 1e-4;

    half3 accAdd = half3(0.0);
    half3 accDom = half3(0.0);
    half sumDomWeight = half(0.0);
    half maxIntensity = half(0.0);

    for (int i = 0; i < 8; i++) {
        if (i >= uLineCount) {
            break;
        }
        float w = uWeight[i];
        if (w > 0.0) {
            float lSinV = uLineSinV[i];
            float lCosV = uLineCosV[i];
            float lDot1 = clamp(sXtal.x * lSinV + sXtal.z * lCosV, -1.0, 1.0);
            float lDot2 = clamp(-sXtal.x * lSinV + sXtal.z * lCosV, -1.0, 1.0);
            float lSin1 = sqrt(max(0.0, 1.0 - lDot1 * lDot1));
            float lSin2 = sqrt(max(0.0, 1.0 - lDot2 * lDot2));
            float lineGammaNm = uOpticParams.z * lSin1 * lSin2 / szLab;
            float melatopeMask = smoothstep(0.0, 220.0, abs(lineGammaNm));
            float delta = lineGammaNm * uLineGammaScale[i] + uPhaseOffset[i] * melatopeMask;
            float t;
            if (!hasComp) {
                if (!hasRho) {
                    float sH = sin(0.5 * delta);
                    float sH2 = sH * sH;
                    t = clamp(cosAPDiff2 + (cosAP2Psi2 - cosAPDiff2) * sH2, 0.0, 1.0);
                } else {
                    float twoRho = effectiveRho * uLineRhoScale[i];
                    float totalDelta = sqrt(delta * delta + twoRho * twoRho);
                    float halfTotal = 0.5 * totalDelta;
                    float cH = cos(halfTotal);
                    float sincFactor = (totalDelta > 1e-4) ? (sin(halfTotal) / totalDelta) : 0.5;
                    float outRe = cosAPDiff * cH + sinAPDiff * (twoRho * sincFactor);
                    float outIm = cosAP2Psi * (delta * sincFactor);
                    t = clamp(outRe * outRe + outIm * outIm, 0.0, 1.0);
                }
            } else {
                float cH;
                float kDel;
                float kRho;
                if (!hasRho) {
                    float halfD = 0.5 * delta;
                    cH = cos(halfD);
                    kDel = sin(halfD);
                    kRho = 0.0;
                } else {
                    float twoRho = effectiveRho * uLineRhoScale[i];
                    float totalDelta = sqrt(delta * delta + twoRho * twoRho);
                    float halfTotal = 0.5 * totalDelta;
                    cH = cos(halfTotal);
                    float sincFactor = (totalDelta > 1e-4) ? (sin(halfTotal) / totalDelta) : 0.5;
                    kDel = delta * sincFactor;
                    kRho = twoRho * sincFactor;
                }
                float exRe = cosP * cH - sinP * kRho;
                float eyRe = sinP * cH + cosP * kRho;
                float exIm = cosP2Psi * kDel;
                float eyIm = -sinP2Psi * kDel;

                float cC = uCompCos[i];
                float sC = uCompSin[i];
                float exOutRe = exRe * cC - eyIm * sC;
                float exOutIm = exIm * cC + eyRe * sC;
                float eyOutRe = eyRe * cC - exIm * sC;
                float eyOutIm = eyIm * cC + exRe * sC;

                float outRe = exOutRe * cosA + eyOutRe * sinA;
                float outIm = exOutIm * cosA + eyOutIm * sinA;
                t = clamp(outRe * outRe + outIm * outIm, 0.0, 1.0);
            }

            half3 col = half3(uColorR[i], uColorG[i], uColorB[i]);
            accAdd += col * half(t * w);

            if (useCrisp) {
                float tSharp = pow(max(t, 1e-5), sharpness);
                half dw = half(tSharp * w);
                accDom += col * dw;
                sumDomWeight += dw;
                maxIntensity = max(maxIntensity, half(tSharp * uLinePeakWeight[i]));
            }
        }
    }

    half3 blended;
    if (useCrisp) {
        half3 crispColor = (sumDomWeight > half(1e-5))
            ? (accDom / sumDomWeight) * clamp(maxIntensity * half(1.18), half(0.0), half(1.75)) * half(1.38)
            : half3(0.0);
        blended = mix(accAdd * half(1.95), crispColor, half(sepMix));
    } else {
        blended = accAdd * half(1.95);
    }

    half env = half(uExtraParams.z * (1.0 - 0.12 * r2));
    return blended * env;
}

float3 toneMapAndGamma(float3 linearRgb) {
    float3 c = max(linearRgb, float3(0.0));
    float3 mapped = c / (float3(1.0) + 0.28 * c);
    return pow(max(clamp(mapped, 0.0, 1.0), float3(1e-6)), float3(1.0 / 2.2));
}

half4 main(float2 fragCoord) {
    float minDim = max(min(uResolution.x, uResolution.y), 1.0);
    float invHalfDim = 2.0 / minDim;
    float2 center = 0.5 * uResolution;
    float2 uv = float2(
        (fragCoord.x - center.x) * invHalfDim,
        -(fragCoord.y - center.y) * invHalfDim
    );
    float r2 = dot(uv, uv);
    if (r2 > 1.02) {
        return half4(0.0);
    }
    float r = sqrt(r2);
    float edgeAlpha = smoothstep(1.0, 0.980, r);

    float2 uvRot = float2(
        uv.x * uViewFlags.z + uv.y * uViewFlags.w,
        -uv.x * uViewFlags.w + uv.y * uViewFlags.z
    );

    if (uLineCount <= 0) {
        float c = 0.0;
        if (uViewFlags.x > 0.5) {
            float axisDist = min(abs(uvRot.x), abs(uvRot.y));
            c = (1.0 - smoothstep(0.003, 0.010, axisDist)) * 0.18;
        }
        return half4(half3(c * edgeAlpha), half(edgeAlpha));
    }

    // Analytic gradient-adaptive supersampling: 1-tap in smooth inner/triad zones,
    // 2-tap rotated AA in medium gradients, full 2x2 RGSS in dense high-order outer rings.
    float localRate = uExtraParams.w * r / max(1.0 - NA_OVER_N_SQ * r2, 0.5);
    half3 linearAvg;
    if (localRate < 0.45) {
        linearAvg = sampleConoscopicLinear(uv);
    } else if (localRate < 0.90) {
        float2 d1 = float2(0.375, 0.125) * invHalfDim;
        linearAvg = half(0.5) * (
            sampleConoscopicLinear(uv + d1) +
            sampleConoscopicLinear(uv - d1)
        );
    } else {
        float2 d1 = float2(0.375, 0.125) * invHalfDim;
        float2 d2 = float2(-0.125, 0.375) * invHalfDim;
        linearAvg = half(0.25) * (
            sampleConoscopicLinear(uv + d1) +
            sampleConoscopicLinear(uv - d1) +
            sampleConoscopicLinear(uv + d2) +
            sampleConoscopicLinear(uv - d2)
        );
    }

    float3 rgb = toneMapAndGamma(float3(linearAvg));

    if (uViewFlags.x > 0.5) {
        float axisDist = min(abs(uvRot.x), abs(uvRot.y));
        float hair = (1.0 - smoothstep(0.003, 0.010, axisDist)) * 0.18;
        rgb = min(rgb + float3(hair), float3(1.0));
    }

    return half4(rgb * edgeAlpha, edgeAlpha);
}
"""

internal class ConoscopicSoftwareRenderer(private val gridSize: Int = 144) {
    private val pixels = IntArray(gridSize * gridSize)
    private val bitmap: Bitmap = Bitmap.createBitmap(gridSize, gridSize, Bitmap.Config.ARGB_8888)
    private val prepared = ConoscopicPreparedFrame()
    private val srcRect = Rect(0, 0, gridSize, gridSize)
    private val dstRect = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun renderPixels(
        state: ConoscopicOpticalState,
        showCrosshairs: Boolean
    ): IntArray {
        prepared.prepare(state)
        return renderPreparedPixels(showCrosshairs)
    }

    fun renderPixels(
        state: ConoscopicMutableOpticalState,
        showCrosshairs: Boolean
    ): IntArray {
        prepared.prepare(state)
        return renderPreparedPixels(showCrosshairs)
    }

    private fun renderPreparedPixels(showCrosshairs: Boolean): IntArray {
        val invHalf = 2f / gridSize.toFloat()
        var idx = 0
        for (py in 0 until gridSize) {
            val v = 1f - (py + 0.5f) * invHalf
            for (px in 0 until gridSize) {
                val u = (px + 0.5f) * invHalf - 1f
                pixels[idx++] = prepared.evaluatePixelArgbFast(
                    u = u,
                    v = v,
                    showCrosshairs = showCrosshairs
                )
            }
        }
        return pixels
    }

    fun render(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        state: ConoscopicOpticalState,
        showCrosshairs: Boolean
    ) {
        if (width <= 0f || height <= 0f) return
        renderPixels(state, showCrosshairs)
        drawBitmap(canvas, width, height)
    }

    fun render(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        state: ConoscopicMutableOpticalState,
        showCrosshairs: Boolean
    ) {
        if (width <= 0f || height <= 0f) return
        renderPixels(state, showCrosshairs)
        drawBitmap(canvas, width, height)
    }

    private fun drawBitmap(canvas: android.graphics.Canvas, width: Float, height: Float) {
        bitmap.setPixels(pixels, 0, gridSize, 0, 0, gridSize, gridSize)
        val side = minOf(width, height)
        val left = (width - side) * 0.5f
        val top = (height - side) * 0.5f
        dstRect.set(left, top, left + side, top + side)
        canvas.drawBitmap(bitmap, srcRect, dstRect, paint)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class ConoscopicAgslRenderer(private val shader: RuntimeShader) {
    private val prepared = ConoscopicPreparedFrame()
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = this@ConoscopicAgslRenderer.shader
    }
    private val restBlackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        style = Paint.Style.FILL
    }
    private val restCrosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(46, 255, 255, 255)
        style = Paint.Style.STROKE
    }

    private var uniformsInitialized = false
    private var lastWidth = Float.NaN
    private var lastHeight = Float.NaN
    private var lastShowCrosshairs = false
    private var lastHasCompensator = false
    private var lastPolarizerAngle = Float.NaN
    private var lastAnalyzerAngle = Float.NaN
    private var lastRestRadius = Float.NaN

    fun render(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        state: ConoscopicOpticalState,
        showCrosshairs: Boolean
    ) {
        if (width <= 0f || height <= 0f) return
        val linesDirty = prepared.prepare(state)
        drawPrepared(
            canvas = canvas,
            width = width,
            height = height,
            polarizerAngleRad = state.polarizerAngleRad,
            analyzerAngleRad = state.analyzerAngleRad,
            birefringence = state.birefringence,
            thicknessScale = state.thicknessScale,
            showCrosshairs = showCrosshairs,
            linesDirty = linesDirty
        )
    }

    fun render(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        state: ConoscopicMutableOpticalState,
        showCrosshairs: Boolean
    ) {
        if (width <= 0f || height <= 0f) return
        val linesDirty = prepared.prepare(state)
        drawPrepared(
            canvas = canvas,
            width = width,
            height = height,
            polarizerAngleRad = state.polarizerAngleRad,
            analyzerAngleRad = state.analyzerAngleRad,
            birefringence = state.birefringence,
            thicknessScale = state.thicknessScale,
            showCrosshairs = showCrosshairs,
            linesDirty = linesDirty
        )
    }

    private fun drawPrepared(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        polarizerAngleRad: Float,
        analyzerAngleRad: Float,
        birefringence: Float,
        thicknessScale: Float,
        showCrosshairs: Boolean,
        linesDirty: Boolean
    ) {
        val minDim = minOf(width, height).coerceAtLeast(1f)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val radius = minDim * 0.5f

        // Empty-spectrum fast path (vocal rests / silent intros): skip RuntimeShader completely
        if (prepared.lineCount <= 0) {
            canvas.drawCircle(cx, cy, radius, restBlackPaint)
            if (showCrosshairs) {
                if (lastRestRadius != radius) {
                    lastRestRadius = radius
                    restCrosshairPaint.strokeWidth = (radius * 0.013f).coerceAtLeast(1f)
                }
                canvas.drawLine(cx - radius, cy, cx + radius, cy, restCrosshairPaint)
                canvas.drawLine(cx, cy - radius, cx, cy + radius, restCrosshairPaint)
            }
            return
        }

        if (!uniformsInitialized || lastWidth != width || lastHeight != height) {
            lastWidth = width
            lastHeight = height
            shader.setFloatUniform("uResolution", width, height)
        }
        if (!uniformsInitialized ||
            lastShowCrosshairs != showCrosshairs ||
            lastHasCompensator != prepared.hasCompensator
        ) {
            lastShowCrosshairs = showCrosshairs
            lastHasCompensator = prepared.hasCompensator
        }
        shader.setFloatUniform(
            "uViewFlags",
            if (showCrosshairs) 1f else 0f,
            if (prepared.hasCompensator) 1f else 0f,
            prepared.viewCos,
            prepared.viewSin
        )
        if (!uniformsInitialized ||
            lastPolarizerAngle != polarizerAngleRad ||
            lastAnalyzerAngle != analyzerAngleRad
        ) {
            lastPolarizerAngle = polarizerAngleRad
            lastAnalyzerAngle = analyzerAngleRad
            shader.setFloatUniform(
                "uPolarParams",
                prepared.cosAPDiff,
                prepared.sinAPDiff,
                prepared.cosAPSum,
                prepared.sinAPSum
            )
            shader.setFloatUniform(
                "uPolAnaCosSin",
                prepared.cosP,
                prepared.sinP,
                prepared.cosA,
                prepared.sinA
            )
        }
        if (!uniformsInitialized || linesDirty) {
            shader.setIntUniform("uLineCount", prepared.lineCount)
            shader.setFloatUniform("uLineGammaScale", prepared.lineGammaScale)
            shader.setFloatUniform("uLineRhoScale", prepared.lineRhoScale)
            shader.setFloatUniform("uLineSinV", prepared.lineSinV)
            shader.setFloatUniform("uLineCosV", prepared.lineCosV)
            shader.setFloatUniform("uWeight", prepared.weight)
            shader.setFloatUniform("uLinePeakWeight", prepared.linePeakWeight)
            shader.setFloatUniform("uColorR", prepared.colorR)
            shader.setFloatUniform("uColorG", prepared.colorG)
            shader.setFloatUniform("uColorB", prepared.colorB)
            shader.setFloatUniform("uPhaseOffset", prepared.phaseOffset)
            shader.setFloatUniform("uCompCos", prepared.compCos)
            shader.setFloatUniform("uCompSin", prepared.compSin)
        }
        uniformsInitialized = true

        // 5 dynamic per-frame primitive uniform calls (zero array copies)
        shader.setFloatUniform("uMCol0", prepared.m00, prepared.m10, prepared.m20)
        shader.setFloatUniform("uMCol1", prepared.m01, prepared.m11, prepared.m21)
        shader.setFloatUniform("uMCol2", prepared.m02, prepared.m12, prepared.m22)
        shader.setFloatUniform(
            "uOpticParams",
            prepared.sinV,
            prepared.cosV,
            prepared.gammaCoeff,
            prepared.opticalActivity
        )
        val twoPiOverC = (2.0 * PI / SPEED_OF_LIGHT_NM_THZ.toDouble()).toFloat()
        val invHalfDim = 2f / minDim
        val fringeRate = twoPiOverC * prepared.maxFreqTHz * 144_350.0f *
            abs(birefringence * thicknessScale) * invHalfDim * (1f + 0.65f * prepared.sepMix)
        shader.setFloatUniform(
            "uExtraParams",
            prepared.sharpness,
            prepared.sepMix,
            prepared.overallIntensity,
            fringeRate
        )

        // Rasterize only the circular pupil (-21.5% wasted corner fragments vs drawRect)
        canvas.drawCircle(cx, cy, radius, shaderPaint)
    }
}

private val COMPENSATOR_RIM_TICK_COLOR = Color(0xFFFF80AB).copy(alpha = 0.75f)

/**
 * Renders the circular conoscopic interference aperture using AGSL [RuntimeShader] on
 * Android 13+ hardware canvases and [ConoscopicSoftwareRenderer] on API 26-32 / software canvases,
 * optionally drawing static cardinal and 45-degree compensator rim ticks in the same draw pass.
 * Zero objects are allocated during the per-frame draw pass (SR-11).
 */
@Composable
internal fun ConoscopicApertureCanvas(
    frameClock: State<Long>,
    evaluateOpticalState: (Long) -> ConoscopicOpticalState,
    showCrosshairs: Boolean,
    modifier: Modifier = Modifier,
    rimTickColor: Color? = null,
    showCompensatorTicks: Boolean = false
) {
    ConoscopicApertureCanvasInternal(
        frameClock = frameClock,
        evaluateImmutableState = evaluateOpticalState,
        evaluateMutableState = null,
        showCrosshairs = showCrosshairs,
        rimTickColor = rimTickColor,
        showCompensatorTicks = showCompensatorTicks,
        modifier = modifier
    )
}

/**
 * Zero-allocation overload reading a reusable [ConoscopicMutableOpticalState] buffer each frame (SR-11).
 */
@Composable
internal fun ConoscopicMutableApertureCanvas(
    frameClock: State<Long>,
    evaluateMutableState: (Long) -> ConoscopicMutableOpticalState,
    showCrosshairs: Boolean,
    modifier: Modifier = Modifier,
    rimTickColor: Color? = null,
    showCompensatorTicks: Boolean = false
) {
    ConoscopicApertureCanvasInternal(
        frameClock = frameClock,
        evaluateImmutableState = null,
        evaluateMutableState = evaluateMutableState,
        showCrosshairs = showCrosshairs,
        rimTickColor = rimTickColor,
        showCompensatorTicks = showCompensatorTicks,
        modifier = modifier
    )
}

@Composable
private fun ConoscopicApertureCanvasInternal(
    frameClock: State<Long>,
    evaluateImmutableState: ((Long) -> ConoscopicOpticalState)?,
    evaluateMutableState: ((Long) -> ConoscopicMutableOpticalState)?,
    showCrosshairs: Boolean,
    rimTickColor: Color?,
    showCompensatorTicks: Boolean,
    modifier: Modifier = Modifier
) {
    val agslRenderer = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                ConoscopicAgslRenderer(RuntimeShader(CONOSCOPIC_AGSL_SHADER))
            }.getOrNull()
        } else {
            null
        }
    }
    val softwareRenderer = remember { lazy { ConoscopicSoftwareRenderer() } }

    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val r = size.minDimension * 0.5f
            val tickLen = 6.dp.toPx()
            val stroke = 1.2.dp.toPx()
            val cardinalTickPaint = rimTickColor?.let { color ->
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color.copy(alpha = 0.58f).toArgb()
                    strokeWidth = stroke
                    style = Paint.Style.STROKE
                }
            }
            val compTickPaint = if (rimTickColor != null && showCompensatorTicks) {
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COMPENSATOR_RIM_TICK_COLOR.toArgb()
                    strokeWidth = stroke * 1.4f
                    style = Paint.Style.STROKE
                }
            } else {
                null
            }
            val diag = r * 0.70710677f
            val inner = (r - tickLen) * 0.70710677f

            onDrawBehind {
                val nowNanos = frameClock.value
                val nativeCanvas = drawContext.canvas.nativeCanvas
                val useAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    agslRenderer != null &&
                    nativeCanvas.isHardwareAccelerated

                var activeViewRot = 0f
                if (evaluateMutableState != null) {
                    val state = evaluateMutableState(nowNanos)
                    activeViewRot = state.viewRotationRad
                    if (useAgsl) {
                        agslRenderer!!.render(
                            canvas = nativeCanvas,
                            width = w,
                            height = h,
                            state = state,
                            showCrosshairs = showCrosshairs
                        )
                    } else {
                        softwareRenderer.value.render(
                            canvas = nativeCanvas,
                            width = w,
                            height = h,
                            state = state,
                            showCrosshairs = showCrosshairs
                        )
                    }
                } else if (evaluateImmutableState != null) {
                    val state = evaluateImmutableState(nowNanos)
                    activeViewRot = state.viewRotationRad
                    if (useAgsl) {
                        agslRenderer!!.render(
                            canvas = nativeCanvas,
                            width = w,
                            height = h,
                            state = state,
                            showCrosshairs = showCrosshairs
                        )
                    } else {
                        softwareRenderer.value.render(
                            canvas = nativeCanvas,
                            width = w,
                            height = h,
                            state = state,
                            showCrosshairs = showCrosshairs
                        )
                    }
                }

                if (cardinalTickPaint != null || compTickPaint != null) {
                    val hasViewRot = abs(activeViewRot) > 1e-4f
                    if (hasViewRot) {
                        nativeCanvas.save()
                        nativeCanvas.rotate((-activeViewRot * 180f / PI.toFloat()), cx, cy)
                    }
                    if (cardinalTickPaint != null) {
                        nativeCanvas.drawLine(cx, 0f, cx, tickLen, cardinalTickPaint)
                        nativeCanvas.drawLine(cx, h - tickLen, cx, h, cardinalTickPaint)
                        nativeCanvas.drawLine(0f, cy, tickLen, cy, cardinalTickPaint)
                        nativeCanvas.drawLine(w - tickLen, cy, w, cy, cardinalTickPaint)
                    }
                    if (compTickPaint != null) {
                        nativeCanvas.drawLine(cx + inner, cy - inner, cx + diag, cy - diag, compTickPaint)
                        nativeCanvas.drawLine(cx - inner, cy + inner, cx - diag, cy + diag, compTickPaint)
                    }
                    if (hasViewRot) {
                        nativeCanvas.restore()
                    }
                }
            }
        }
    )
}
