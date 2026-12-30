package com.acquiring.android

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * AGSL fragment shader performing exact closed-form convex crystal raytracing (Kay-Kajiya
 * 16-plane half-space slab intersection) on Android 13+ (API 33+):
 * - Exact razor-sharp crystallographic facets from reciprocal-lattice Miller planes `(hkl)`
 * - Schlick Fresnel studio reflection from inverted refractive index `nAvg`
 * - Internal refraction + back-facet Total Internal Reflection (TIR) bounce
 * - Prismatic chromatic dispersion fire proportional to harmonic dispersion
 * - Beer-Lambert jewel absorption + anisotropic pleochroism/trichroism across active chord tones
 * - Crisp facet-ridge bevel glints and optional Lattice translucency mode
 */
internal const val CRYSTAL_AGSL_SHADER = """
uniform float2 uResolution;
uniform float uRot0, uRot1, uRot2;
uniform float uRot3, uRot4, uRot5;
uniform float uRot6, uRot7, uRot8;
uniform float uNavg;
uniform float uDispersion;
uniform float uIntensity;
uniform float uTranslucent;
uniform float uCrispMix;
uniform float uModeR, uModeG, uModeB;
uniform int uPlaneCount;
uniform float uPlaneNx[16];
uniform float uPlaneNy[16];
uniform float uPlaneNz[16];
uniform float uPlaneD[16];
uniform int uLineCount;
uniform float uWeight[8];
uniform float uColorR[8];
uniform float uColorG[8];
uniform float uColorB[8];

float3 mulRot(float3 v) {
    return float3(
        uRot0 * v.x + uRot1 * v.y + uRot2 * v.z,
        uRot3 * v.x + uRot4 * v.y + uRot5 * v.z,
        uRot6 * v.x + uRot7 * v.y + uRot8 * v.z
    );
}

float3 studioEnv(float3 d, float3 modeTint) {
    // Darkroom jewelry studio with 3 crisp softboxes + warm/cool rim lights
    float keyLight = pow(max(dot(d, normalize(float3(0.55, 0.72, 0.42))), 0.0), 18.0) * 2.15;
    float fillLight = pow(max(dot(d, normalize(float3(-0.72, 0.36, 0.58))), 0.0), 10.0) * 1.15;
    float rimLight = pow(max(dot(d, normalize(float3(0.12, -0.68, -0.72))), 0.0), 14.0) * 1.35;
    float overheadStrip = smoothstep(0.62, 0.94, d.y) * 0.65;
    float horizonBand = exp(-abs(d.y + 0.10) * 5.5) * 0.22;
    float3 base = float3(0.025, 0.030, 0.045) + modeTint * (0.10 + horizonBand * 0.55);
    return base
        + float3(1.00, 0.97, 0.92) * keyLight
        + float3(0.76, 0.88, 1.00) * fillLight
        + (float3(0.82, 0.86, 1.00) * 0.55 + modeTint * 0.45) * rimLight
        + float3(0.95, 0.97, 1.00) * overheadStrip;
}

float3 pleochroicGemColor(float3 dir, float3 nrm, int facetIdx) {
    if (uLineCount <= 0) {
        return float3(0.32, 0.36, 0.44);
    }
    if (uLineCount == 1) {
        return float3(uColorR[0], uColorG[0], uColorB[0]);
    }
    // Anisotropic pleochroism / trichroism: project internal ray & crystallographic facet
    // across active chord tones so distinct scale degrees gleam on different facets/axes
    float3 acc = float3(0.0);
    float wSum = 0.0;
    float3 domAcc = float3(0.0);
    float domSum = 0.0;
    float phaseDir = abs(dir.x) * 1.9 + abs(dir.y) * 3.1 + abs(dir.z) * 4.7 + float(facetIdx) * 0.85;
    for (int i = 0; i < 8; i++) {
        if (i >= uLineCount) break;
        float fi = float(i);
        float axisAlign = 0.5 + 0.5 * cos(phaseDir + fi * (6.2831853 / max(float(uLineCount), 1.0)));
        float w = uWeight[i] * (0.30 + 0.70 * axisAlign);
        float3 c = float3(uColorR[i], uColorG[i], uColorB[i]);
        acc += c * w;
        wSum += w;
        float sharpW = pow(max(axisAlign, 0.02), 3.2) * uWeight[i];
        domAcc += c * sharpW;
        domSum += sharpW;
    }
    float3 blended = acc / max(wSum, 1e-4);
    float3 crisp = domAcc / max(domSum, 1e-4);
    return mix(blended, crisp, uCrispMix * 0.82);
}

float3 traceCrystalSample(float2 uv) {
    float3 modeTint = float3(uModeR, uModeG, uModeB);
    float rBg = length(uv);
    float3 primaryTint = (uLineCount > 0)
        ? float3(uColorR[0], uColorG[0], uColorB[0])
        : modeTint;
    float3 bg = float3(0.020, 0.024, 0.036) * (1.15 - 0.35 * clamp(rBg, 0.0, 1.4))
        + primaryTint * exp(-rBg * rBg * 3.2) * (0.14 * uIntensity)
        + modeTint * exp(-rBg * rBg * 1.6) * 0.045;

    float3 camWorld = float3(0.0, 0.0, 2.75);
    float3 rdWorld = normalize(float3(uv * 0.96, -2.0));
    float3 ro = mulRot(camWorld);
    float3 rd = normalize(mulRot(rdWorld));

    float tEnter = -1e5;
    float tExit = 1e5;
    float3 nEnter = float3(0.0, 0.0, 1.0);
    int hitIdx = -1;

    for (int i = 0; i < 16; i++) {
        if (i >= uPlaneCount) break;
        float3 n = float3(uPlaneNx[i], uPlaneNy[i], uPlaneNz[i]);
        float denom = dot(n, rd);
        float numer = uPlaneD[i] - dot(n, ro);
        if (abs(denom) < 1e-5) {
            if (numer < 0.0) {
                return bg;
            }
        } else {
            float t = numer / denom;
            if (denom < 0.0) {
                if (t > tEnter) {
                    tEnter = t;
                    nEnter = n;
                    hitIdx = i;
                }
            } else {
                if (t < tExit) {
                    tExit = t;
                }
            }
        }
    }

    if (hitIdx < 0 || tEnter >= tExit || tExit <= 0.0) {
        return bg;
    }

    float3 pHit = ro + rd * tEnter;
    // Exact distance to nearest crystal ridge/facet bevel
    float minRidge = 1.0;
    for (int i = 0; i < 16; i++) {
        if (i >= uPlaneCount) break;
        if (i == hitIdx) continue;
        float3 n = float3(uPlaneNx[i], uPlaneNy[i], uPlaneNz[i]);
        float dist = uPlaneD[i] - dot(n, pHit);
        minRidge = min(minRidge, dist);
    }
    float ridgeGlint = exp(-max(minRidge, 0.0) * 44.0);

    // Front-surface Schlick Fresnel reflectance from inverted refractive index nAvg
    float f0 = (uNavg - 1.0) / (uNavg + 1.0);
    f0 = f0 * f0;
    float cosTheta = clamp(dot(-rd, nEnter), 0.0, 1.0);
    float fresnel = f0 + (1.0 - f0) * pow(1.0 - cosTheta, 5.0);

    float3 dRefl = reflect(rd, nEnter);
    float3 reflCol = studioEnv(dRefl, modeTint);

    // Internal refraction ray -> find exact back-facet intersection & optical path length
    float eta = 1.0 / max(uNavg, 1.05);
    float3 dIn = refract(rd, nEnter, eta);
    if (dot(dIn, dIn) < 1e-4) {
        dIn = rd;
    } else {
        dIn = normalize(dIn);
    }

    float tBack = 1e5;
    float3 nBack = -nEnter;
    int backIdx = hitIdx;
    for (int i = 0; i < 16; i++) {
        if (i >= uPlaneCount) break;
        float3 n = float3(uPlaneNx[i], uPlaneNy[i], uPlaneNz[i]);
        float denom = dot(n, dIn);
        if (denom > 1e-5) {
            float t = (uPlaneD[i] - dot(n, pHit)) / denom;
            if (t > 1e-4 && t < tBack) {
                tBack = t;
                nBack = n;
                backIdx = i;
            }
        }
    }
    tBack = clamp(tBack, 0.04, 2.2);

    // Back-face refraction vs Total Internal Reflection (TIR) + chromatic dispersion fire
    float3 dBounce = reflect(dIn, -nBack);
    float3 dExitR = refract(dIn, -nBack, max(uNavg - uDispersion * 0.22, 1.02));
    float3 dExitG = refract(dIn, -nBack, uNavg);
    float3 dExitB = refract(dIn, -nBack, uNavg + uDispersion * 0.24);

    float tirG = (dot(dExitG, dExitG) < 1e-4) ? 1.0 : 0.0;
    float3 sampleR = (dot(dExitR, dExitR) < 1e-4) ? studioEnv(dBounce, modeTint) * 1.25 : studioEnv(normalize(dExitR), modeTint);
    float3 sampleG = (tirG > 0.5) ? studioEnv(dBounce, modeTint) * 1.25 : studioEnv(normalize(dExitG), modeTint);
    float3 sampleB = (dot(dExitB, dExitB) < 1e-4) ? studioEnv(dBounce, modeTint) * 1.25 : studioEnv(normalize(dExitB), modeTint);
    float3 envThrough = float3(sampleR.r, sampleG.g, sampleB.b);

    // Pavilion internal bounce flash (gives faceted gems authentic interior sparkle)
    float3 bounceEnv = studioEnv(dBounce, modeTint);
    float3 gemHue = pleochroicGemColor(dIn, nEnter, hitIdx);
    float3 backHue = pleochroicGemColor(dBounce, nBack, backIdx);
    float3 bodyHue = mix(gemHue, backHue, 0.35);

    // Beer-Lambert jewel saturation: thin edges glow bright; thick core deepens cleanly
    float3 absorbCoeff = max(float3(1.0) - bodyHue * 0.92, float3(0.05)) * (1.55 - 0.72 * uTranslucent);
    float3 transmittance = exp(-absorbCoeff * tBack);
    float innerGlow = (0.34 + 0.42 * pow(1.0 - cosTheta, 1.8) + 0.24 * tirG) * uIntensity;
    float3 interior = bodyHue * innerGlow + envThrough * transmittance * (0.95 + 0.45 * tirG)
        + bounceEnv * bodyHue * (0.48 + 0.35 * uDispersion);

    // Crisp facet shading + jewel bevel glint
    float facetDiff = 0.55 + 0.45 * max(dot(nEnter, normalize(float3(0.45, 0.65, 0.60))), 0.0);
    float3 surface = mix(interior * facetDiff, reflCol, clamp(fresnel * 1.35 + 0.08, 0.08, 0.88));
    surface += (float3(0.75, 0.82, 0.95) * 0.38 + bodyHue * 0.62) * ridgeGlint * (0.48 + 0.32 * uIntensity);

    // In Lattice mode, partially reveal interior background so overlaid Bravais lattice shines through
    float3 finalLin = mix(surface, mix(bg, surface, 0.54), uTranslucent);
    return finalLin;
}

half4 main(float2 fragCoord) {
    float minDim = min(uResolution.x, uResolution.y);
    if (minDim < 1.0) return half4(0.02, 0.024, 0.036, 1.0);
    float invHalf = 2.0 / minDim;
    float2 center = 0.5 * uResolution;

    // 2x2 rotated-grid supersampling for razor-clean antialiased crystal facet edges
    float2 o1 = float2(0.375, 0.125) * invHalf;
    float2 o2 = float2(-0.125, 0.375) * invHalf;
    float2 baseUv = (fragCoord - center) * invHalf;
    baseUv.y = -baseUv.y;

    float3 lin = 0.25 * (
        traceCrystalSample(baseUv + o1) +
        traceCrystalSample(baseUv - o1) +
        traceCrystalSample(baseUv + o2) +
        traceCrystalSample(baseUv - o2)
    );

    // Filmic shoulder tone mapping + sRGB gamma encoding
    lin = max(lin, float3(0.0));
    float3 mapped = lin / (float3(1.0) + lin * 0.52);
    float3 srgb = pow(clamp(mapped, 0.0, 1.0), float3(1.0 / 2.2));
    return half4(half3(srgb), 1.0);
}
"""

/** Pre-allocated uniform & solver scratch buffers for zero per-frame allocations (SR-11). */
internal class CrystalUniformBuffers {
    val crystal = ReverseEngineeredCrystal()
    val rotWorldToCrystal = FloatArray(9)
    val rotCrystalToWorld = FloatArray(9)
    val weights = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val colorR = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val colorG = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val colorB = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    // Pre-allocated overlay projection buffers (SR-11: zero per-frame heap allocations)
    val latticeX = FloatArray(8)
    val latticeY = FloatArray(8)
    val meridianX = FloatArray(INDICATRIX_SEGMENTS + 1)
    val meridianY = FloatArray(INDICATRIX_SEGMENTS + 1)
    val plateTopX = FloatArray(CUT_PLATE_VERTICES)
    val plateTopY = FloatArray(CUT_PLATE_VERTICES)
    val plateBotX = FloatArray(CUT_PLATE_VERTICES)
    val plateBotY = FloatArray(CUT_PLATE_VERTICES)
    var lineCount: Int = 0
    var dispersion: Float = 0.14f
    var overallIntensity: Float = 1f
    var bandSharpness: Float = CONOSCOPIC_BLEND_BAND_SHARPNESS

    fun fillFromState(
        state: ConoscopicOpticalState,
        nowNanos: Long = 0L,
        isPlaying: Boolean = false,
        targetLockState: ConoscopicOpticalState? = null
    ): ReverseEngineeredCrystal {
        if (targetLockState != null) {
            val scratch = ConoscopicMutableOpticalState().apply { copyFrom(state) }
            CrystalReverseEngineer.invertMutableInto(scratch, crystal, targetLockState = targetLockState)
        } else {
            CrystalReverseEngineer.invertInto(state, crystal)
        }
        return fillShared(
            stageAngleRad = state.stageAngleRad,
            viewRotationRad = state.viewRotationRad,
            dispersion = state.dispersion,
            overallIntensity = state.overallIntensity,
            bandSharpness = state.bandSharpness,
            lines = state.lines
        )
    }

    fun fillFromMutableState(
        state: ConoscopicMutableOpticalState,
        nowNanos: Long = 0L,
        isPlaying: Boolean = false,
        targetLockState: ConoscopicOpticalState? = null
    ): ReverseEngineeredCrystal {
        CrystalReverseEngineer.invertMutableInto(state, crystal, targetLockState = targetLockState)
        return fillShared(
            stageAngleRad = state.stageAngleRad,
            viewRotationRad = state.viewRotationRad,
            dispersion = state.dispersion,
            overallIntensity = state.overallIntensity,
            bandSharpness = state.bandSharpness,
            lines = state.lines
        )
    }

    private fun fillShared(
        stageAngleRad: Float,
        viewRotationRad: Float,
        dispersion: Float,
        overallIntensity: Float,
        bandSharpness: Float,
        lines: List<ConoscopicSpectralLine>
    ): ReverseEngineeredCrystal {
        // Fixed 3/4 microscope-stage camera looking at crystal +Z stage normal;
        // azimuth matches the 2D interference figure's exact (stageAngleRad + viewRotationRad)
        // with zero free spin and zero outer-crystal inversion tilt (tilt lives on the Cut Plate).
        val figureAzimuthRad = stageAngleRad + viewRotationRad
        buildStageOrientationMatrices(
            azimuthRad = figureAzimuthRad,
            cameraElevationRad = CRYSTAL_STAGE_CAMERA_ELEVATION_RAD,
            outCrystalToWorld = rotCrystalToWorld,
            outWorldToCrystal = rotWorldToCrystal
        )

        val count = min(lines.size, CONOSCOPIC_MAX_SPECTRAL_LINES)
        lineCount = count
        this.dispersion = dispersion
        this.overallIntensity = overallIntensity
        this.bandSharpness = bandSharpness
        for (i in 0 until count) {
            val l = lines[i]
            weights[i] = l.weight
            colorR[i] = l.linearR
            colorG[i] = l.linearG
            colorB[i] = l.linearB
        }
        for (i in count until CONOSCOPIC_MAX_SPECTRAL_LINES) {
            weights[i] = 0f; colorR[i] = 0f; colorG[i] = 0f; colorB[i] = 0f
        }
        return crystal
    }

    companion object {
        internal const val INDICATRIX_SEGMENTS = 24
        internal const val CUT_PLATE_VERTICES = 8
        internal const val CRYSTAL_STAGE_CAMERA_ELEVATION_RAD = (48.0 * PI / 180.0).toFloat()

        /**
         * Builds orthonormal 3x3 matrices for a fixed 3/4 microscope-stage camera:
         * `R = Rx(-cameraElevationRad) * Rz(azimuthRad)`.
         *
         * Crystal `+X` (the optic-axis eye line) rotates counter-clockwise by `azimuthRad`
         * around the crystal `+Z` stage axis — matching the 2D conoscopic aperture's exact
         * `(cos alpha, sin alpha)` eye-line direction — while the fixed elevation tilts the
         * crystallographic `c`-axis (`+Z`) upward and toward the viewer for clear 3D depth.
         */
        fun buildStageOrientationMatrices(
            azimuthRad: Float,
            cameraElevationRad: Float,
            outCrystalToWorld: FloatArray,
            outWorldToCrystal: FloatArray
        ) {
            val ca = cos(azimuthRad.toDouble()).toFloat()
            val sa = sin(azimuthRad.toDouble()).toFloat()
            val ce = cos(cameraElevationRad.toDouble()).toFloat()
            val se = sin(cameraElevationRad.toDouble()).toFloat()

            // R = Rx(-E) * Rz(alpha):
            //   Row 0: ( ca,      -sa,      0  )
            //   Row 1: ( ce * sa,  ce * ca, se )
            //   Row 2: (-se * sa, -se * ca, ce )
            outCrystalToWorld[0] = ca; outCrystalToWorld[1] = -sa; outCrystalToWorld[2] = 0f
            outCrystalToWorld[3] = ce * sa; outCrystalToWorld[4] = ce * ca; outCrystalToWorld[5] = se
            outCrystalToWorld[6] = -se * sa; outCrystalToWorld[7] = -se * ca; outCrystalToWorld[8] = ce

            // Transpose inverse
            outWorldToCrystal[0] = outCrystalToWorld[0]
            outWorldToCrystal[1] = outCrystalToWorld[3]
            outWorldToCrystal[2] = outCrystalToWorld[6]
            outWorldToCrystal[3] = outCrystalToWorld[1]
            outWorldToCrystal[4] = outCrystalToWorld[4]
            outWorldToCrystal[5] = outCrystalToWorld[7]
            outWorldToCrystal[6] = outCrystalToWorld[2]
            outWorldToCrystal[7] = outCrystalToWorld[5]
            outWorldToCrystal[8] = outCrystalToWorld[8]
        }

        /**
         * General Euler orientation helper retained for compatibility tests.
         */
        fun buildOrientationMatrices(
            yaw: Float,
            pitch: Float,
            roll: Float,
            outCrystalToWorld: FloatArray,
            outWorldToCrystal: FloatArray
        ) {
            val cy = cos(yaw.toDouble()).toFloat(); val sy = sin(yaw.toDouble()).toFloat()
            val cp = cos(pitch.toDouble()).toFloat(); val sp = sin(pitch.toDouble()).toFloat()
            val cr = cos(roll.toDouble()).toFloat(); val sr = sin(roll.toDouble()).toFloat()

            val r00 = cr * cy - sr * sp * sy
            val r01 = -sr * cp
            val r02 = cr * sy + sr * sp * cy

            val r10 = sr * cy + cr * sp * sy
            val r11 = cr * cp
            val r12 = sr * sy - cr * sp * cy

            val r20 = -cp * sy
            val r21 = sp
            val r22 = cp * cy

            outCrystalToWorld[0] = r00; outCrystalToWorld[1] = -r02; outCrystalToWorld[2] = r01
            outCrystalToWorld[3] = r10; outCrystalToWorld[4] = -r12; outCrystalToWorld[5] = r11
            outCrystalToWorld[6] = r20; outCrystalToWorld[7] = -r22; outCrystalToWorld[8] = r21

            outWorldToCrystal[0] = outCrystalToWorld[0]
            outWorldToCrystal[1] = outCrystalToWorld[3]
            outWorldToCrystal[2] = outCrystalToWorld[6]
            outWorldToCrystal[3] = outCrystalToWorld[1]
            outWorldToCrystal[4] = outCrystalToWorld[4]
            outWorldToCrystal[5] = outCrystalToWorld[7]
            outWorldToCrystal[6] = outCrystalToWorld[2]
            outWorldToCrystal[7] = outCrystalToWorld[5]
            outWorldToCrystal[8] = outCrystalToWorld[8]
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class CrystalAgslRenderer {
    private val shader = RuntimeShader(CRYSTAL_AGSL_SHADER)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = this@CrystalAgslRenderer.shader
    }

    fun render(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        buffers: CrystalUniformBuffers,
        modeColor: Color,
        translucentForLattice: Boolean,
        translucentAmount: Float = if (translucentForLattice) 0.52f else 0f
    ) {
        val crystal = buffers.crystal
        val m = buffers.rotWorldToCrystal
        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uRot0", m[0]); shader.setFloatUniform("uRot1", m[1]); shader.setFloatUniform("uRot2", m[2])
        shader.setFloatUniform("uRot3", m[3]); shader.setFloatUniform("uRot4", m[4]); shader.setFloatUniform("uRot5", m[5])
        shader.setFloatUniform("uRot6", m[6]); shader.setFloatUniform("uRot7", m[7]); shader.setFloatUniform("uRot8", m[8])
        val gemFire = (0.12f + 0.18f * abs(buffers.dispersion)).coerceIn(0.08f, 0.36f)
        shader.setFloatUniform("uNavg", crystal.nAvg)
        shader.setFloatUniform("uDispersion", gemFire)
        shader.setFloatUniform("uIntensity", buffers.overallIntensity)
        shader.setFloatUniform("uTranslucent", translucentAmount)
        shader.setFloatUniform("uCrispMix", if (buffers.bandSharpness > 1.5f) 1f else 0f)
        shader.setFloatUniform("uModeR", modeColor.red.toDouble().pow(2.2).toFloat())
        shader.setFloatUniform("uModeG", modeColor.green.toDouble().pow(2.2).toFloat())
        shader.setFloatUniform("uModeB", modeColor.blue.toDouble().pow(2.2).toFloat())

        shader.setIntUniform("uPlaneCount", crystal.planeCount)
        shader.setFloatUniform("uPlaneNx", crystal.planeNx)
        shader.setFloatUniform("uPlaneNy", crystal.planeNy)
        shader.setFloatUniform("uPlaneNz", crystal.planeNz)
        shader.setFloatUniform("uPlaneD", crystal.planeD)

        shader.setIntUniform("uLineCount", buffers.lineCount)
        shader.setFloatUniform("uWeight", buffers.weights)
        shader.setFloatUniform("uColorR", buffers.colorR)
        shader.setFloatUniform("uColorG", buffers.colorG)
        shader.setFloatUniform("uColorB", buffers.colorB)

        canvas.drawRect(0f, 0f, width, height, paint)
    }
}

/**
 * Software CPU fallback raycaster (API 26-32 & Robolectric tests) implementing the exact same
 * Kay-Kajiya 16-plane convex crystal intersection with zero per-frame heap allocations (`SR-11`).
 */
internal class CrystalSoftwareRenderer(private val gridSize: Int = 112) {
    private val bitmap: Bitmap = Bitmap.createBitmap(gridSize, gridSize, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(gridSize * gridSize)
    private val srcRect = Rect(0, 0, gridSize, gridSize)
    private val dstRect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun renderPixels(
        buffers: CrystalUniformBuffers,
        modeColor: Color,
        translucentForLattice: Boolean,
        translucentAmount: Float = if (translucentForLattice) 0.52f else 0f
    ): IntArray {
        val crystal = buffers.crystal
        val m = buffers.rotWorldToCrystal
        val nAvg = crystal.nAvg
        val planeCount = crystal.planeCount
        val nx = crystal.planeNx
        val ny = crystal.planeNy
        val nz = crystal.planeNz
        val pd = crystal.planeD
        val lineCount = buffers.lineCount
        val overallIntensity = buffers.overallIntensity

        val modeR = modeColor.red.toDouble().pow(2.2).toFloat()
        val modeG = modeColor.green.toDouble().pow(2.2).toFloat()
        val modeB = modeColor.blue.toDouble().pow(2.2).toFloat()
        val baseR = if (lineCount > 0) buffers.colorR[0] else modeR
        val baseG = if (lineCount > 0) buffers.colorG[0] else modeG
        val baseB = if (lineCount > 0) buffers.colorB[0] else modeB

        val invHalf = 2f / gridSize.toFloat()
        val camZ = 2.75f
        val rox = m[2] * camZ
        val roy = m[5] * camZ
        val roz = m[8] * camZ
        val f0Base = ((nAvg - 1f) / (nAvg + 1f)).let { it * it }
        val translucent = translucentAmount

        var idx = 0
        for (py in 0 until gridSize) {
            val uvy = -((py + 0.5f) * invHalf - 1f)
            for (px in 0 until gridSize) {
                val uvx = (px + 0.5f) * invHalf - 1f
                val rBg2 = uvx * uvx + uvy * uvy
                val aura = exp(-rBg2 * 3.2f) * 0.14f * overallIntensity
                var outR = 0.020f + baseR * aura + modeR * 0.03f
                var outG = 0.024f + baseG * aura + modeG * 0.03f
                var outB = 0.036f + baseB * aura + modeB * 0.03f

                val wx = uvx * 0.96f; val wy = uvy * 0.96f; val wz = -2.0f
                val wLen = sqrt(wx * wx + wy * wy + wz * wz)
                val rdwX = wx / wLen; val rdwY = wy / wLen; val rdwZ = wz / wLen
                val rdx = m[0] * rdwX + m[1] * rdwY + m[2] * rdwZ
                val rdy = m[3] * rdwX + m[4] * rdwY + m[5] * rdwZ
                val rdz = m[6] * rdwX + m[7] * rdwY + m[8] * rdwZ

                var tEnter = -1e5f
                var tExit = 1e5f
                var hNx = 0f; var hNy = 0f; var hNz = 1f
                var hitIdx = -1
                var missed = false

                for (i in 0 until planeCount) {
                    val denom = nx[i] * rdx + ny[i] * rdy + nz[i] * rdz
                    val numer = pd[i] - (nx[i] * rox + ny[i] * roy + nz[i] * roz)
                    if (abs(denom) < 1e-5f) {
                        if (numer < 0f) {
                            missed = true; break
                        }
                    } else {
                        val t = numer / denom
                        if (denom < 0f) {
                            if (t > tEnter) {
                                tEnter = t; hNx = nx[i]; hNy = ny[i]; hNz = nz[i]; hitIdx = i
                            }
                        } else if (t < tExit) {
                            tExit = t
                        }
                    }
                }

                if (!missed && hitIdx >= 0 && tEnter < tExit && tExit > 0f) {
                    val phx = rox + rdx * tEnter
                    val phy = roy + rdy * tEnter
                    val phz = roz + rdz * tEnter
                    var minRidge = 1f
                    for (i in 0 until planeCount) {
                        if (i == hitIdx) continue
                        val d = pd[i] - (nx[i] * phx + ny[i] * phy + nz[i] * phz)
                        if (d < minRidge) minRidge = d
                    }
                    val ridgeGlint = exp(-max(minRidge, 0f) * 38f)
                    val cosTheta = (-(rdx * hNx + rdy * hNy + rdz * hNz)).coerceIn(0f, 1f)
                    val fresnel = f0Base + (1f - f0Base) * (1f - cosTheta).pow(5)
                    val thickness = (tExit - tEnter).coerceIn(0.05f, 2.0f)

                    // Weighted pleochroic jewel color across active spectral lines
                    var gemR = 0.32f; var gemG = 0.36f; var gemB = 0.44f
                    if (lineCount == 1) {
                        gemR = buffers.colorR[0]; gemG = buffers.colorG[0]; gemB = buffers.colorB[0]
                    } else if (lineCount > 1) {
                        var ar = 0f; var ag = 0f; var ab = 0f; var ws = 0f
                        val phase = abs(rdx) * 1.9f + abs(rdy) * 3.1f + abs(rdz) * 4.7f + hitIdx * 0.85f
                        val step = (2.0 * PI / lineCount.toDouble()).toFloat()
                        for (i in 0 until lineCount) {
                            val align = 0.5f + 0.5f * cos((phase + i * step).toDouble()).toFloat()
                            val w = buffers.weights[i] * (0.25f + 0.75f * align * align)
                            ar += buffers.colorR[i] * w; ag += buffers.colorG[i] * w; ab += buffers.colorB[i] * w
                            ws += w
                        }
                        val invW = 1f / max(ws, 1e-4f)
                        gemR = ar * invW; gemG = ag * invW; gemB = ab * invW
                    }

                    val diff = 0.50f + 0.50f * max(0f, hNx * 0.45f + hNy * 0.65f + hNz * 0.60f)
                    val spec = max(0f, hNx * 0.30f + hNy * 0.55f + hNz * 0.78f).pow(16) * 1.4f
                    val depthShade = exp(-thickness * 0.45f)
                    val surfR = (gemR * diff * (0.65f + 0.45f * depthShade) * overallIntensity + fresnel * 0.75f + spec + ridgeGlint * (0.35f + 0.45f * gemR))
                    val surfG = (gemG * diff * (0.65f + 0.45f * depthShade) * overallIntensity + fresnel * 0.80f + spec + ridgeGlint * (0.35f + 0.45f * gemG))
                    val surfB = (gemB * diff * (0.65f + 0.45f * depthShade) * overallIntensity + fresnel * 0.90f + spec + ridgeGlint * (0.35f + 0.45f * gemB))

                    outR = outR * translucent + surfR * (1f - translucent * 0.46f)
                    outG = outG * translucent + surfG * (1f - translucent * 0.46f)
                    outB = outB * translucent + surfB * (1f - translucent * 0.46f)
                }

                val mr = (max(0f, outR) / (1f + max(0f, outR) * 0.52f)).coerceIn(0f, 1f).pow(1f / 2.2f)
                val mg = (max(0f, outG) / (1f + max(0f, outG) * 0.52f)).coerceIn(0f, 1f).pow(1f / 2.2f)
                val mb = (max(0f, outB) / (1f + max(0f, outB) * 0.52f)).coerceIn(0f, 1f).pow(1f / 2.2f)
                pixels[idx++] = (0xFF shl 24) or
                    ((mr * 255f).toInt().coerceIn(0, 255) shl 16) or
                    ((mg * 255f).toInt().coerceIn(0, 255) shl 8) or
                    (mb * 255f).toInt().coerceIn(0, 255)
            }
        }
        return pixels
    }

    fun render(
        canvas: android.graphics.Canvas,
        width: Float,
        height: Float,
        buffers: CrystalUniformBuffers,
        modeColor: Color,
        translucentForLattice: Boolean,
        translucentAmount: Float = if (translucentForLattice) 0.52f else 0f
    ) {
        renderPixels(buffers, modeColor, translucentForLattice, translucentAmount)
        bitmap.setPixels(pixels, 0, gridSize, 0, 0, gridSize, gridSize)
        dstRect.set(0f, 0f, width, height)
        canvas.drawBitmap(bitmap, srcRect, dstRect, paint)
    }
}

// 12 edges connecting the 8 unit-cell vertices (index = iz*4 + iy*2 + ix)
private val UNIT_CELL_EDGES = intArrayOf(
    0, 1, 0, 2, 0, 4, // primary axes a (0->1), b (0->2), c (0->4)
    1, 3, 1, 5, 2, 3,
    2, 6, 4, 5, 4, 6,
    3, 7, 5, 7, 6, 7
)

// Pre-allocated dashed PathEffect for optic axes (SR-11)
private val OPTIC_AXIS_DASH_EFFECT = PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f)
private val INDICATRIX_DASH_EFFECT = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)

// Precomputed unit octagon (cos, sin) for the internal Cut Plate slice
private val CUT_PLATE_COS = FloatArray(CrystalUniformBuffers.CUT_PLATE_VERTICES) { i ->
    cos(((i + 0.5) * 2.0 * PI / CrystalUniformBuffers.CUT_PLATE_VERTICES)).toFloat()
}
private val CUT_PLATE_SIN = FloatArray(CrystalUniformBuffers.CUT_PLATE_VERTICES) { i ->
    sin(((i + 0.5) * 2.0 * PI / CrystalUniformBuffers.CUT_PLATE_VERTICES)).toFloat()
}

// Precomputed unit circle (cos, sin) for optical indicatrix meridians
private val INDICATRIX_COS = FloatArray(CrystalUniformBuffers.INDICATRIX_SEGMENTS + 1) { i ->
    cos((i.toDouble() / CrystalUniformBuffers.INDICATRIX_SEGMENTS) * 2.0 * PI).toFloat()
}
private val INDICATRIX_SIN = FloatArray(CrystalUniformBuffers.INDICATRIX_SEGMENTS + 1) { i ->
    sin((i.toDouble() / CrystalUniformBuffers.INDICATRIX_SEGMENTS) * 2.0 * PI).toFloat()
}

private fun projectCrystalPoint(
    cx: Float,
    cy: Float,
    cz: Float,
    rotCrystalToWorld: FloatArray,
    halfMinDim: Float,
    centerX: Float,
    centerY: Float
): Offset {
    val wx = rotCrystalToWorld[0] * cx + rotCrystalToWorld[1] * cy + rotCrystalToWorld[2] * cz
    val wy = rotCrystalToWorld[3] * cx + rotCrystalToWorld[4] * cy + rotCrystalToWorld[5] * cz
    val wz = rotCrystalToWorld[6] * cx + rotCrystalToWorld[7] * cy + rotCrystalToWorld[8] * cz
    val denom = (2.75f - wz).coerceAtLeast(0.45f)
    val scale = (2.0f / 0.96f) / denom
    val sx = centerX + wx * scale * halfMinDim
    val sy = centerY - wy * scale * halfMinDim
    return Offset(sx, sy)
}

private fun DrawScope.drawOpticAxesLines(
    buffers: CrystalUniformBuffers,
    halfMin: Float,
    cx: Float,
    cy: Float
) {
    val crystal = buffers.crystal
    val m = buffers.rotCrystalToWorld
    val oaLen = 0.86f
    val oa1 = crystal.opticAxis1
    val oa2 = crystal.opticAxis2
    val oa1Pos = projectCrystalPoint(oa1[0] * oaLen, oa1[1] * oaLen, oa1[2] * oaLen, m, halfMin, cx, cy)
    val oa1Neg = projectCrystalPoint(-oa1[0] * oaLen, -oa1[1] * oaLen, -oa1[2] * oaLen, m, halfMin, cx, cy)
    val oaColor = Color(0xFFFFD54F).copy(alpha = 0.92f)
    val oaHalo = Color(0xFFFFD54F).copy(alpha = 0.28f)
    val strokePx = 1.8.dp.toPx()
    val dotPx = 3.6.dp.toPx()

    drawLine(oaColor, oa1Neg, oa1Pos, strokeWidth = strokePx, pathEffect = OPTIC_AXIS_DASH_EFFECT, cap = StrokeCap.Round)
    drawCircle(oaHalo, radius = dotPx * 1.9f, center = oa1Pos)
    drawCircle(oaColor, radius = dotPx, center = oa1Pos)
    drawCircle(oaHalo, radius = dotPx * 1.9f, center = oa1Neg)
    drawCircle(oaColor, radius = dotPx, center = oa1Neg)

    if (crystal.opticAxialAngle2VDeg >= 3f) {
        val oa2Pos = projectCrystalPoint(oa2[0] * oaLen, oa2[1] * oaLen, oa2[2] * oaLen, m, halfMin, cx, cy)
        val oa2Neg = projectCrystalPoint(-oa2[0] * oaLen, -oa2[1] * oaLen, -oa2[2] * oaLen, m, halfMin, cx, cy)
        drawLine(oaColor, oa2Neg, oa2Pos, strokeWidth = strokePx, pathEffect = OPTIC_AXIS_DASH_EFFECT, cap = StrokeCap.Round)
        drawCircle(oaHalo, radius = dotPx * 1.9f, center = oa2Pos)
        drawCircle(oaColor, radius = dotPx, center = oa2Pos)
        drawCircle(oaHalo, radius = dotPx * 1.9f, center = oa2Neg)
        drawCircle(oaColor, radius = dotPx, center = oa2Neg)
    }
}

/**
 * Draws the three matched optical overlays inside the 3D gem (zero per-frame heap allocations, `SR-11`):
 * 1. **Optical Indicatrix:** stretched prolate egg along `c` for Major (`+`), flattened oblate lens
 *    for Minor (`-`), or dim sphere for cubic rest.
 * 2. **Cut Plate:** octagonal optical wafer tilted across the eye line (`YZ` plane) by `cutTiltRad`
 *    (inversion) with thickness scaled by `plateThicknessScale` (one equal layer per active note).
 * 3. **Two Eye Axes (`OA1`, `OA2`):** dashed gold optic axes at `+-V` emerging through the gem.
 */
private fun DrawScope.drawCrystalOpticsOverlay(
    buffers: CrystalUniformBuffers,
    showIndicatrix: Boolean,
    showCutPlate: Boolean,
    showOpticAxes: Boolean
) {
    val crystal = buffers.crystal
    val m = buffers.rotCrystalToWorld
    val halfMin = size.minDimension * 0.5f
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val isCubic = crystal.system == CrystalSystem.ISOMETRIC

    // 1. Optical Indicatrix (prolate egg for Major +, oblate lens for Minor -, sphere for cubic)
    if (showIndicatrix) {
        val sinV = sin((crystal.opticAxialAngle2VDeg * 0.5 * PI / 180.0)).toFloat()
        val biaxialFlatten = 0.05f * sinV * sinV
        val indRx: Float
        val indRy: Float
        val indRz: Float
        val indColor: Color
        when {
            isCubic -> {
                indRx = 0.28f; indRy = 0.28f; indRz = 0.28f
                indColor = Color(0xFFA8B5CC).copy(alpha = 0.42f)
            }
            crystal.opticSign >= 0f -> {
                // Prolate stretched egg along c (+Z): major-type (+)
                indRx = 0.26f; indRy = 0.26f - biaxialFlatten; indRz = 0.46f
                indColor = Color(0xFF7BE8FF).copy(alpha = 0.72f)
            }
            else -> {
                // Oblate flattened lens perpendicular to c (+Z): minor-type (-)
                indRx = 0.44f; indRy = 0.44f - biaxialFlatten; indRz = 0.22f
                indColor = Color(0xFFD2A4FF).copy(alpha = 0.72f)
            }
        }

        val indStroke = 1.4.dp.toPx()
        val eqStroke = 1.15.dp.toPx()
        val segs = CrystalUniformBuffers.INDICATRIX_SEGMENTS
        val mx = buffers.meridianX
        val my = buffers.meridianY

        // Plane 0: XZ (eye-line meridian), Plane 1: YZ (perpendicular meridian), Plane 2: XY (equator)
        for (plane in 0 until 3) {
            for (i in 0..segs) {
                val c = INDICATRIX_COS[i]
                val s = INDICATRIX_SIN[i]
                val px: Float
                val py: Float
                val pz: Float
                when (plane) {
                    0 -> { px = indRx * c; py = 0f; pz = indRz * s }
                    1 -> { px = 0f; py = indRy * c; pz = indRz * s }
                    else -> { px = indRx * c; py = indRy * s; pz = 0f }
                }
                val pt = projectCrystalPoint(px, py, pz, m, halfMin, cx, cy)
                mx[i] = pt.x
                my[i] = pt.y
            }
            val color = if (plane == 2) indColor.copy(alpha = indColor.alpha * 0.85f) else indColor
            val sw = if (plane == 2) eqStroke else indStroke
            val pe = if (plane == 1) INDICATRIX_DASH_EFFECT else null
            for (i in 0 until segs) {
                drawLine(
                    color = color,
                    start = Offset(mx[i], my[i]),
                    end = Offset(mx[i + 1], my[i + 1]),
                    strokeWidth = sw,
                    pathEffect = pe,
                    cap = StrokeCap.Round
                )
            }
        }
    }

    // 2. Cut Plate: tilted across the eye line (rotation around crystal X) with thickness = note layers
    if (showCutPlate && !isCubic) {
        val tilt = crystal.cutTiltRad
        val cTilt = cos(tilt.toDouble()).toFloat()
        val sTilt = sin(tilt.toDouble()).toFloat()
        val plateRadius = 0.50f
        val halfThick = (0.044f * crystal.plateThicknessScale).coerceIn(0.025f, 0.145f)
        // Normal to tilted plate in crystal space: (0, sin(tilt), cos(tilt))
        val normY = sTilt
        val normZ = cTilt
        val topX = buffers.plateTopX
        val topY = buffers.plateTopY
        val botX = buffers.plateBotX
        val botY = buffers.plateBotY
        val nVerts = CrystalUniformBuffers.CUT_PLATE_VERTICES
        for (i in 0 until nVerts) {
            val lx = plateRadius * CUT_PLATE_COS[i]
            val ly = plateRadius * CUT_PLATE_SIN[i]
            // Rotate (lx, ly, 0) around X by tilt: (lx, ly * cos(tilt), -ly * sin(tilt))
            val rx = lx
            val ry = ly * cTilt
            val rz = -ly * sTilt
            val pTop = projectCrystalPoint(
                rx,
                ry + normY * halfThick,
                rz + normZ * halfThick,
                m, halfMin, cx, cy
            )
            val pBot = projectCrystalPoint(
                rx,
                ry - normY * halfThick,
                rz - normZ * halfThick,
                m, halfMin, cx, cy
            )
            topX[i] = pTop.x; topY[i] = pTop.y
            botX[i] = pBot.x; botY[i] = pBot.y
        }
        val plateTopColor = Color(0xFFE6F6FF).copy(alpha = 0.68f)
        val plateBotColor = Color(0xFF9AC8E8).copy(alpha = 0.42f)
        val plateStrutColor = Color(0xFFC8E8FF).copy(alpha = 0.52f)
        val topStroke = 1.45.dp.toPx()
        val botStroke = 1.05.dp.toPx()
        for (i in 0 until nVerts) {
            val j = (i + 1) % nVerts
            // Bottom octagon edge
            drawLine(
                plateBotColor,
                Offset(botX[i], botY[i]),
                Offset(botX[j], botY[j]),
                strokeWidth = botStroke,
                cap = StrokeCap.Round
            )
            // Thickness strut connecting bottom -> top
            drawLine(
                plateStrutColor,
                Offset(botX[i], botY[i]),
                Offset(topX[i], topY[i]),
                strokeWidth = botStroke,
                cap = StrokeCap.Round
            )
            // Top octagon edge
            drawLine(
                plateTopColor,
                Offset(topX[i], topY[i]),
                Offset(topX[j], topY[j]),
                strokeWidth = topStroke,
                cap = StrokeCap.Round
            )
        }
    }

    // 3. Twin Optic Axes (OA1, OA2)
    if (showOpticAxes && !isCubic) {
        drawOpticAxesLines(buffers, halfMin, cx, cy)
    }
}

/**
 * Draws the exact 3D Bravais Unit Cell (`a, b, c; alpha, beta, gamma`), glowing atomic lattice nodes,
 * and `2V` optic axes (`OA1`, `OA2`) projected pixel-perfectly inside the raytraced crystal
 * with zero per-frame heap allocations (`SR-11`).
 */
private fun DrawScope.drawBravaisLatticeOverlay(
    buffers: CrystalUniformBuffers
) {
    val crystal = buffers.crystal
    val corners = crystal.unitCellCorners
    val m = buffers.rotCrystalToWorld
    val halfMin = size.minDimension * 0.5f
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f

    val lx = buffers.latticeX
    val ly = buffers.latticeY
    for (i in 0 until 8) {
        val pt = projectCrystalPoint(
            corners[i * 3],
            corners[i * 3 + 1],
            corners[i * 3 + 2],
            m, halfMin, cx, cy
        )
        lx[i] = pt.x
        ly[i] = pt.y
    }

    // Draw the 9 secondary lattice edges first, then highlight primary basis vectors a, b, c
    val thinStroke = 1.3.dp.toPx()
    val axisStroke = 2.2.dp.toPx()
    val neutralEdge = Color(0xFFDCEBFF).copy(alpha = 0.52f)
    for (e in 3 until 12) {
        val i0 = UNIT_CELL_EDGES[e * 2]
        val i1 = UNIT_CELL_EDGES[e * 2 + 1]
        drawLine(
            neutralEdge,
            Offset(lx[i0], ly[i0]),
            Offset(lx[i1], ly[i1]),
            strokeWidth = thinStroke,
            cap = StrokeCap.Round
        )
    }
    // Primary crystallographic basis vectors: a = coral red, b = emerald green, c = sky blue
    drawLine(Color(0xFFFF6B57), Offset(lx[0], ly[0]), Offset(lx[1], ly[1]), strokeWidth = axisStroke, cap = StrokeCap.Round)
    drawLine(Color(0xFF4BE38D), Offset(lx[0], ly[0]), Offset(lx[2], ly[2]), strokeWidth = axisStroke, cap = StrokeCap.Round)
    drawLine(Color(0xFF4CB5FF), Offset(lx[0], ly[0]), Offset(lx[4], ly[4]), strokeWidth = axisStroke, cap = StrokeCap.Round)

    // Glowing atomic lattice nodes at the 8 unit-cell vertices (+ center node for tI/cF)
    val nodeRadius = 3.2.dp.toPx()
    for (i in 0 until 8) {
        val p = Offset(lx[i], ly[i])
        drawCircle(Color(0xFF9AD8FF).copy(alpha = 0.35f), radius = nodeRadius * 2.0f, center = p)
        drawCircle(Color.White.copy(alpha = 0.92f), radius = nodeRadius, center = p)
    }
    if (crystal.system == CrystalSystem.TETRAGONAL || crystal.system == CrystalSystem.ISOMETRIC) {
        val centerNode = projectCrystalPoint(0f, 0f, 0f, m, halfMin, cx, cy)
        drawCircle(Color(0xFFFFE082).copy(alpha = 0.42f), radius = nodeRadius * 2.4f, center = centerNode)
        drawCircle(Color(0xFFFFF59D), radius = nodeRadius * 1.15f, center = centerNode)
    }

    // Exact 2V Optic Axes OA1 & OA2 emerging through the crystal
    if (crystal.system != CrystalSystem.ISOMETRIC) {
        drawOpticAxesLines(buffers, halfMin, cx, cy)
    }
}

/**
 * Hardware-accelerated AGSL 3D crystal visualizer (API 33+) with automatic CPU raycaster fallback
 * (API 26-32 & Robolectric) and optional 3D Bravais Lattice + 2V optic-axis overlay.
 */
@Composable
internal fun CrystalViewportCanvas(
    frameClock: State<Long>,
    evaluateOpticalState: ((Long) -> ConoscopicOpticalState)?,
    evaluateMutableOpticalState: ((Long) -> ConoscopicMutableOpticalState)?,
    effectiveScaleState: State<String>,
    crystalStyle: CrystalVisualStyle,
    isPlaying: Boolean,
    hudFrameState: State<ConoscopicHarmonicFrame?>? = null,
    showIndicatrix: Boolean = false,
    showCutPlate: Boolean = false,
    showOpticAxes: Boolean = false,
    modifier: Modifier = Modifier
) {
    val buffers = remember { CrystalUniformBuffers() }
    val agslRenderer = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { CrystalAgslRenderer() }.getOrNull()
        } else {
            null
        }
    }
    val softwareRenderer = remember {
        if (agslRenderer == null) CrystalSoftwareRenderer(gridSize = 112) else null
    }
    val translucentForLattice = crystalStyle == CrystalVisualStyle.LATTICE
    val hasAnyGuide = showIndicatrix || showCutPlate || showOpticAxes
    val translucentAmount = when {
        translucentForLattice -> 0.52f
        hasAnyGuide -> 0.28f
        else -> 0f
    }

    Box(modifier = modifier) {
        androidx.compose.foundation.layout.Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    onDrawBehind {
                        val nowNanos = frameClock.value
                        val settledTarget = hudFrameState?.value?.opticalState
                        if (evaluateMutableOpticalState != null) {
                            val mutableState = evaluateMutableOpticalState(nowNanos)
                            buffers.fillFromMutableState(
                                state = mutableState,
                                nowNanos = nowNanos,
                                isPlaying = isPlaying,
                                targetLockState = settledTarget
                            )
                        } else if (evaluateOpticalState != null) {
                            val opticalState = evaluateOpticalState(nowNanos)
                            buffers.fillFromState(
                                state = opticalState,
                                nowNanos = nowNanos,
                                isPlaying = isPlaying,
                                targetLockState = settledTarget
                            )
                        }
                        val modeColor = ringModeColor(effectiveScaleState.value)
                        val nativeCanvas = drawContext.canvas.nativeCanvas
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            agslRenderer != null &&
                            nativeCanvas.isHardwareAccelerated
                        ) {
                            agslRenderer.render(
                                canvas = nativeCanvas,
                                width = size.width,
                                height = size.height,
                                buffers = buffers,
                                modeColor = modeColor,
                                translucentForLattice = translucentForLattice,
                                translucentAmount = translucentAmount
                            )
                        } else {
                            val fallback = softwareRenderer ?: CrystalSoftwareRenderer(gridSize = 96)
                            fallback.render(
                                canvas = nativeCanvas,
                                width = size.width,
                                height = size.height,
                                buffers = buffers,
                                modeColor = modeColor,
                                translucentForLattice = translucentForLattice,
                                translucentAmount = translucentAmount
                            )
                        }
                        if (translucentForLattice) {
                            drawBravaisLatticeOverlay(buffers)
                        } else if (hasAnyGuide) {
                            drawCrystalOpticsOverlay(
                                buffers = buffers,
                                showIndicatrix = showIndicatrix,
                                showCutPlate = showCutPlate,
                                showOpticAxes = showOpticAxes
                            )
                        }
                    }
                }
        )
    }
}

/**
 * Curated studio-lit macro mineral specimen display crossfading between the 18 bundled
 * mineral photographs matched to the crystal system and optic sign, with a live radial aura
 * whose brightness pulses gently with beat loudness (`overallIntensity`) and zero physical wobble.
 */
@Composable
internal fun CrystalSpecimenViewport(
    crystal: ReverseEngineeredCrystal,
    hudFrame: ConoscopicHarmonicFrame,
    modifier: Modifier = Modifier
) {
    val primaryLine = hudFrame.hudLines.firstOrNull()
    val auraColor = remember(primaryLine?.linearR, primaryLine?.linearG, primaryLine?.linearB, hudFrame.effectiveScale) {
        if (primaryLine != null) {
            fun encode(v: Float): Float {
                val c = v.coerceAtLeast(0f)
                return (c / (1f + 0.35f * c)).coerceIn(0f, 1f).pow(1f / 2.2f)
            }
            Color(
                red = encode(primaryLine.linearR),
                green = encode(primaryLine.linearG),
                blue = encode(primaryLine.linearB),
                alpha = 1f
            )
        } else {
            ringModeColor(hudFrame.effectiveScale)
        }
    }
    val intensity = hudFrame.opticalState.overallIntensity.coerceIn(0f, 1.4f)
    val auraCoreAlpha = (0.14f + 0.20f * intensity).coerceIn(0.06f, 0.38f)
    val auraMidAlpha = auraCoreAlpha * 0.30f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF050609)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraColor.copy(alpha = auraCoreAlpha),
                        auraColor.copy(alpha = auraMidAlpha),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.48f
                )
            )
        }
        Crossfade(
            targetState = crystal.mineral.drawableResId,
            animationSpec = tween(durationMillis = 240),
            label = "crystalSpecimenCrossfade"
        ) { resId ->
            Image(
                painter = painterResource(id = resId),
                contentDescription = "${crystal.mineral.name} (${crystal.system.label} ${crystal.pointGroup})",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            )
        }
    }
}
