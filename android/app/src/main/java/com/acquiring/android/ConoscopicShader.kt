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
import androidx.compose.ui.graphics.nativeCanvas

/**
 * AGSL fragment shader reproducing [ConoscopicOptics.evaluatePixelArgb] on the GPU
 * (Android 13+ / API 33+) with rotated-grid 2x2 supersampling:
 * - Abbe-sine + Snell refraction into a 0.24 mm optical crystal slab
 * - Bertin biaxial retardation with Cauchy birefringence dispersion
 * - Biot-Fresnel eigen-vibration bisector
 * - Exact unitary SU(2) gyrotropic Jones matrix (quartz Airy spirals with Biot nu^2 dispersion)
 * - Optional 45-degree compensator plate (lambda gypsum / quarter-wave mica)
 * - High-finesse sharpened hue-demixed ribbons with melatope-safe phase stagger for discrete
 *   scale-degree color clarity (`uBandSharpness > 1`), seamlessly blending to pure classical
 *   additive interference (`uBandSharpness = 1`) for Blend & Michel-Levy modes
 */
internal const val CONOSCOPIC_AGSL_SHADER = """
uniform float2 uResolution;
uniform float uStageAngle;
uniform float uOpticHalfAngle;
uniform float uBirefringence;
uniform float uOpticSign;
uniform float uCutTilt;
uniform float uCutAzimuth;
uniform float uPolarizerAngle;
uniform float uAnalyzerAngle;
uniform float uCompensatorNm;
uniform float uOpticalActivity;
uniform float uDispersion;
uniform float uThicknessScale;
uniform float uBandSharpness;
uniform float uOverallIntensity;
uniform float uShowCrosshairs;
uniform int uLineCount;
uniform float uFreqTHz[8];
uniform float uWeight[8];
uniform float uColorR[8];
uniform float uColorG[8];
uniform float uColorB[8];
uniform float uPhaseOffset[8];

const float PI = 3.14159265;
const float SPEED_OF_LIGHT_NM_THZ = 299792.458;
const float THICKNESS_NM = 240000.0;
const float REF_FREQ_THZ = 550.0;
const float NA_OVER_N = 0.85 / 1.55;
const float INV_SQRT2 = 0.70710677;

float jonesTransmission(
    float slowAzimuth,
    float gammaNm,
    float compNm,
    float freqTHz,
    float polAngle,
    float anaAngle,
    float optActRad,
    float phaseOffsetRad
) {
    float delta = 2.0 * PI * gammaNm * freqTHz / SPEED_OF_LIGHT_NM_THZ + phaseOffsetRad;
    float freqRatio = freqTHz / REF_FREQ_THZ;
    float twoRho = 2.0 * optActRad * freqRatio * freqRatio;

    float totalDelta = sqrt(delta * delta + twoRho * twoRho);
    float halfTotal = 0.5 * totalDelta;
    float cH = cos(halfTotal);
    float sincFactor = (totalDelta > 1e-4) ? (sin(halfTotal) / totalDelta) : 0.5;
    float kDel = delta * sincFactor;
    float kRho = twoRho * sincFactor;

    float cosPsi = cos(slowAzimuth);
    float sinPsi = sin(slowAzimuth);
    float cosPP = cos(polAngle - slowAzimuth);
    float sinPP = sin(polAngle - slowAzimuth);

    float esRe = cosPP * cH - sinPP * kRho;
    float esIm = cosPP * kDel;
    float efRe = sinPP * cH + cosPP * kRho;
    float efIm = -sinPP * kDel;

    float exRe = esRe * cosPsi - efRe * sinPsi;
    float exIm = esIm * cosPsi - efIm * sinPsi;
    float eyRe = esRe * sinPsi + efRe * cosPsi;
    float eyIm = esIm * sinPsi + efIm * cosPsi;

    if (abs(compNm) > 0.001) {
        float halfComp = PI * compNm * freqTHz / SPEED_OF_LIGHT_NM_THZ;
        float cC = cos(halfComp);
        float sC = sin(halfComp);

        float csInRe = (exRe + eyRe) * INV_SQRT2;
        float csInIm = (exIm + eyIm) * INV_SQRT2;
        float cfInRe = (-exRe + eyRe) * INV_SQRT2;
        float cfInIm = (-exIm + eyIm) * INV_SQRT2;

        float csOutRe = csInRe * cC - csInIm * sC;
        float csOutIm = csInRe * sC + csInIm * cC;
        float cfOutRe = cfInRe * cC + cfInIm * sC;
        float cfOutIm = -cfInRe * sC + cfInIm * cC;

        exRe = (csOutRe - cfOutRe) * INV_SQRT2;
        exIm = (csOutIm - cfOutIm) * INV_SQRT2;
        eyRe = (csOutRe + cfOutRe) * INV_SQRT2;
        eyIm = (csOutIm + cfOutIm) * INV_SQRT2;
    }

    float cosA = cos(anaAngle);
    float sinA = sin(anaAngle);
    float outRe = exRe * cosA + eyRe * sinA;
    float outIm = exIm * cosA + eyIm * sinA;
    return clamp(outRe * outRe + outIm * outIm, 0.0, 1.0);
}

float3 sampleConoscopicLinear(float2 uv, float cosSt, float sinSt, float cosPhi, float sinPhi, float cosTilt, float sinTilt, float sinV, float cosV) {
    float r2 = dot(uv, uv);
    if (r2 > 1.0) {
        return float3(0.0);
    }

    float sxLab = uv.x * NA_OVER_N;
    float syLab = uv.y * NA_OVER_N;
    float szLab = sqrt(max(1.0 - sxLab * sxLab - syLab * syLab, 0.0001));

    // 1. Undo stage rotation
    float3 s1 = float3(
        sxLab * cosSt + syLab * sinSt,
        -sxLab * sinSt + syLab * cosSt,
        szLab
    );

    // 2. Apply crystal cut tilt
    float tx0 = s1.x * cosPhi + s1.y * sinPhi;
    float ty0 = -s1.x * sinPhi + s1.y * cosPhi;
    float tz0 = s1.z;

    float tx1 = tx0 * cosTilt - tz0 * sinTilt;
    float ty1 = ty0;
    float tz1 = tx0 * sinTilt + tz0 * cosTilt;

    float3 sXtal = float3(
        tx1 * cosPhi - ty1 * sinPhi,
        tx1 * sinPhi + ty1 * cosPhi,
        tz1
    );

    // 3. Optic axes and Bertin/Mallard retardation
    float3 a1 = float3(sinV, 0.0, cosV);
    float3 a2 = float3(-sinV, 0.0, cosV);

    float dot1 = clamp(dot(sXtal, a1), -1.0, 1.0);
    float dot2 = clamp(dot(sXtal, a2), -1.0, 1.0);
    float sin1 = sqrt(max(0.0, 1.0 - dot1 * dot1));
    float sin2 = sqrt(max(0.0, 1.0 - dot2 * dot2));

    float baseGammaNm = uOpticSign * THICKNESS_NM * uThicknessScale * uBirefringence * sin1 * sin2 / szLab;
    float axialFactor = max(abs(dot1), abs(dot2)) * sXtal.z / szLab;
    float effectiveRho = uOpticalActivity * axialFactor;
    float melatopeMask = smoothstep(0.0, 220.0, abs(baseGammaNm));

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

    // 5. Transform slow vector back into lab XY plane
    float rx0 = slowXtal.x * cosPhi + slowXtal.y * sinPhi;
    float ry0 = -slowXtal.x * sinPhi + slowXtal.y * cosPhi;
    float rz0 = slowXtal.z;

    float rx1 = rx0 * cosTilt + rz0 * sinTilt;
    float ry1 = ry0;

    float r1x = rx1 * cosPhi - ry1 * sinPhi;
    float r1y = rx1 * sinPhi + ry1 * cosPhi;

    float labX = r1x * cosSt - r1y * sinSt;
    float labY = r1x * sinSt + r1y * cosSt;
    float slowAzimuth = atan(labY, labX);

    // 6. Spectral summation + sharpened dominant-hue demixing for crisp discrete scale-degree ribbons
    float sharpness = clamp(uBandSharpness, 1.0, 4.0);
    float sepMix = clamp((sharpness - 1.0) / 1.8, 0.0, 1.0);
    float countF = max(float(uLineCount), 1.0);

    float3 accAdd = float3(0.0);
    float3 accDom = float3(0.0);
    float sumDomWeight = 0.0;
    float maxIntensity = 0.0;

    for (int i = 0; i < 8; i++) {
        if (i < uLineCount) {
            float w = uWeight[i];
            if (w > 0.0) {
                float freq = uFreqTHz[i];
                float dispFactor = 1.0 + uDispersion * (freq - REF_FREQ_THZ) / 220.0;
                float t = jonesTransmission(
                    slowAzimuth,
                    baseGammaNm * dispFactor,
                    uCompensatorNm,
                    freq,
                    uPolarizerAngle,
                    uAnalyzerAngle,
                    effectiveRho,
                    uPhaseOffset[i] * melatopeMask
                );
                float3 col = float3(uColorR[i], uColorG[i], uColorB[i]);
                accAdd += col * (t * w);

                float tSharp = pow(max(t, 1e-5), sharpness);
                float dw = tSharp * w;
                accDom += col * dw;
                sumDomWeight += dw;
                maxIntensity = max(maxIntensity, tSharp * sqrt(w * countF));
            }
        }
    }

    float3 crispColor = (sumDomWeight > 1e-5)
        ? (accDom / sumDomWeight) * clamp(maxIntensity * 1.18, 0.0, 1.75) * 1.38
        : float3(0.0);
    float3 blended = mix(accAdd * 1.95, crispColor, sepMix);

    float vignette = 1.0 - 0.12 * r2;
    return blended * (uOverallIntensity * vignette);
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

    float cosSt = cos(uStageAngle);
    float sinSt = sin(uStageAngle);
    float cosPhi = cos(uCutAzimuth);
    float sinPhi = sin(uCutAzimuth);
    float cosTilt = cos(uCutTilt);
    float sinTilt = sin(uCutTilt);
    float sinV = sin(uOpticHalfAngle);
    float cosV = cos(uOpticHalfAngle);

    // Rotated-grid 2x2 supersampling eliminates moire on high-order outer rings
    float2 d1 = float2(0.375, 0.125) * invHalfDim;
    float2 d2 = float2(-0.125, 0.375) * invHalfDim;
    float3 linearAvg = 0.25 * (
        sampleConoscopicLinear(uv + d1, cosSt, sinSt, cosPhi, sinPhi, cosTilt, sinTilt, sinV, cosV) +
        sampleConoscopicLinear(uv - d1, cosSt, sinSt, cosPhi, sinPhi, cosTilt, sinTilt, sinV, cosV) +
        sampleConoscopicLinear(uv + d2, cosSt, sinSt, cosPhi, sinPhi, cosTilt, sinTilt, sinV, cosV) +
        sampleConoscopicLinear(uv - d2, cosSt, sinSt, cosPhi, sinPhi, cosTilt, sinTilt, sinV, cosV)
    );

    float3 rgb = toneMapAndGamma(linearAvg);

    if (uShowCrosshairs > 0.5) {
        float axisDist = min(abs(uv.x), abs(uv.y));
        float hair = (1.0 - smoothstep(0.003, 0.010, axisDist)) * 0.18;
        rgb = min(rgb + float3(hair), float3(1.0));
    }

    return half4(rgb * edgeAlpha, edgeAlpha);
}
"""

private class ConoscopicUniformBuffers {
    val freqTHz = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val weight = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val colorR = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val colorG = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val colorB = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val phaseOffset = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)

    fun fillFrom(lines: List<ConoscopicSpectralLine>): Int {
        val count = minOf(lines.size, CONOSCOPIC_MAX_SPECTRAL_LINES)
        for (i in 0 until CONOSCOPIC_MAX_SPECTRAL_LINES) {
            if (i < count) {
                val line = lines[i]
                freqTHz[i] = line.opticalFrequencyTHz
                weight[i] = line.weight
                colorR[i] = line.linearR
                colorG[i] = line.linearG
                colorB[i] = line.linearB
                phaseOffset[i] = line.phaseOffsetRad
            } else {
                freqTHz[i] = 550f
                weight[i] = 0f
                colorR[i] = 0f
                colorG[i] = 0f
                colorB[i] = 0f
                phaseOffset[i] = 0f
            }
        }
        return count
    }
}

internal class ConoscopicSoftwareRenderer(private val gridSize: Int = 144) {
    private val pixels = IntArray(gridSize * gridSize)
    private val bitmap: Bitmap = Bitmap.createBitmap(gridSize, gridSize, Bitmap.Config.ARGB_8888)
    private val scratchRay = FloatArray(3)
    private val srcRect = Rect(0, 0, gridSize, gridSize)
    private val dstRect = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun renderPixels(
        state: ConoscopicOpticalState,
        showCrosshairs: Boolean
    ): IntArray {
        val invHalf = 2f / gridSize.toFloat()
        var idx = 0
        for (py in 0 until gridSize) {
            val v = 1f - (py + 0.5f) * invHalf
            for (px in 0 until gridSize) {
                val u = (px + 0.5f) * invHalf - 1f
                pixels[idx++] = ConoscopicOptics.evaluatePixelArgb(
                    u = u,
                    v = v,
                    state = state,
                    showCrosshairs = showCrosshairs,
                    scratchRay = scratchRay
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
    private val buffers = ConoscopicUniformBuffers()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = this@ConoscopicAgslRenderer.shader
    }

    fun render(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        state: ConoscopicOpticalState,
        showCrosshairs: Boolean
    ) {
        if (width <= 0f || height <= 0f) return
        val count = buffers.fillFrom(state.lines)
        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uStageAngle", state.stageAngleRad)
        shader.setFloatUniform("uOpticHalfAngle", state.opticHalfAngleRad)
        shader.setFloatUniform("uBirefringence", state.birefringence)
        shader.setFloatUniform("uOpticSign", state.opticSign)
        shader.setFloatUniform("uCutTilt", state.cutTiltRad)
        shader.setFloatUniform("uCutAzimuth", state.cutAzimuthRad)
        shader.setFloatUniform("uPolarizerAngle", state.polarizerAngleRad)
        shader.setFloatUniform("uAnalyzerAngle", state.analyzerAngleRad)
        shader.setFloatUniform("uCompensatorNm", state.compensatorNm)
        shader.setFloatUniform("uOpticalActivity", state.opticalActivityRad)
        shader.setFloatUniform("uDispersion", state.dispersion)
        shader.setFloatUniform("uThicknessScale", state.thicknessScale)
        shader.setFloatUniform("uBandSharpness", state.bandSharpness)
        shader.setFloatUniform("uOverallIntensity", state.overallIntensity)
        shader.setFloatUniform("uShowCrosshairs", if (showCrosshairs) 1f else 0f)
        shader.setIntUniform("uLineCount", count)
        shader.setFloatUniform("uFreqTHz", buffers.freqTHz)
        shader.setFloatUniform("uWeight", buffers.weight)
        shader.setFloatUniform("uColorR", buffers.colorR)
        shader.setFloatUniform("uColorG", buffers.colorG)
        shader.setFloatUniform("uColorB", buffers.colorB)
        shader.setFloatUniform("uPhaseOffset", buffers.phaseOffset)
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}

/**
 * Renders the circular conoscopic interference aperture using AGSL [RuntimeShader] on
 * Android 13+ hardware canvases and [ConoscopicSoftwareRenderer] on API 26-32 / software canvases.
 * Zero objects are allocated during the per-frame draw pass (SR-11).
 */
@Composable
internal fun ConoscopicApertureCanvas(
    frameClock: State<Long>,
    evaluateOpticalState: (Long) -> ConoscopicOpticalState,
    showCrosshairs: Boolean,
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
            onDrawBehind {
                val nowNanos = frameClock.value
                val state = evaluateOpticalState(nowNanos)
                val nativeCanvas = drawContext.canvas.nativeCanvas
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    agslRenderer != null &&
                    nativeCanvas.isHardwareAccelerated
                ) {
                    agslRenderer.render(
                        canvas = nativeCanvas,
                        width = size.width,
                        height = size.height,
                        state = state,
                        showCrosshairs = showCrosshairs
                    )
                } else {
                    softwareRenderer.value.render(
                        canvas = nativeCanvas,
                        width = size.width,
                        height = size.height,
                        state = state,
                        showCrosshairs = showCrosshairs
                    )
                }
            }
        }
    )
}
