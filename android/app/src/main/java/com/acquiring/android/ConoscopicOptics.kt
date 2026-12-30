package com.acquiring.android

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Speed of light in nm * THz (exact: 299,792,458 m/s). */
internal const val SPEED_OF_LIGHT_NM_THZ = 299_792.458f

/** Maximum number of simultaneous musical pitch spectral lines fed to the shader. */
internal const val CONOSCOPIC_MAX_SPECTRAL_LINES = 8

/**
 * Optical crystal plate constants calibrated for a 0.28 mm (280,000 nm) base 3-note crystal slab
 * with intrinsic Δn = 0.036 so a C-major triad spans ~3,625 nm at the pupil rim and places its
 * exact 4 : 5 : 6 dark consonance nodal ring (2,961 nm) cleanly inside the aperture at r ≈ 0.90.
 */
internal const val CONOSCOPIC_THICKNESS_NM = 280_000f
internal const val CONOSCOPIC_BASE_BIREFRINGENCE = 0.036f
internal const val CONOSCOPIC_NUMERICAL_APERTURE = 0.85f
internal const val CONOSCOPIC_MEAN_REFRACTIVE_INDEX = 1.55f

/** Reference optical frequency (550 THz ~ 545 nm green) for Cauchy & Biot dispersion scaling. */
internal const val CONOSCOPIC_REF_FREQ_THZ = 550.0f

/** Exact 2^40 octave transposition window for visible light (395..790 THz -> ~759..380 nm). */
internal const val CONOSCOPIC_OCTAVE_MIN_THZ = 395.0f
internal const val CONOSCOPIC_OCTAVE_MAX_THZ = 790.0f

/**
 * Tonic-anchored base optical frequency (`1̂ = 405 THz`, ~740 nm ruby red) so all 12 semitones
 * span `[405, 765] THz` (`740..392 nm`) at exact physical musical-to-optical frequency ratios
 * `nu_k = 405 * 2^(Delta / 12)` while keeping scale-degree colors consistent across keys & modes.
 */
internal const val CONOSCOPIC_TONIC_ANCHOR_THZ = 405.0f

/** Full-register frequency mapping range (MIDI C2=36 .. C6=84 -> 420..720 THz). */
internal const val CONOSCOPIC_REGISTER_MIN_MIDI = 36f
internal const val CONOSCOPIC_REGISTER_MAX_MIDI = 84f
internal const val CONOSCOPIC_REGISTER_MIN_THZ = 420.0f
internal const val CONOSCOPIC_REGISTER_MAX_THZ = 720.0f

/** High-finesse ribbon sharpness for discrete scale-degree color separation vs 1.0 classical blend. */
internal const val CONOSCOPIC_CRISP_BAND_SHARPNESS = 2.8f
internal const val CONOSCOPIC_BLEND_BAND_SHARPNESS = 1.0f

/**
 * Just Intonation consonance LCM(numerator, denominator) indexed by semitones above reference (0..11):
 * 0: Unison (1/1 -> 1), 1: m2 (16/15 -> 240), 2: M2 (9/8 -> 72), 3: m3 (6/5 -> 30),
 * 4: M3 (5/4 -> 20), 5: P4 (4/3 -> 12), 6: Tritone (45/32 -> 1440), 7: P5 (3/2 -> 6),
 * 8: m6 (8/5 -> 40), 9: M6 (5/3 -> 15), 10: m7 (9/5 -> 45), 11: M7 (15/8 -> 120).
 */
internal val JUST_INTONATION_LCM_BY_SEMITONE = intArrayOf(
    1, 240, 72, 30, 20, 12, 1440, 6, 40, 15, 45, 120
)

internal enum class ConoscopicFrequencyMode(val label: String) {
    /** Exact 2^k octave transposition into [395, 790) THz (A4 = 440 Hz * 2^40 = 483.79 THz). */
    OCTAVE_FOLDED("Octave"),

    /** Continuous pitch-height mapping from C2 (deep red) to C6 (violet). */
    REGISTER_MAPPED("Register")
}

internal enum class ConoscopicCompensator(val label: String, val retardationNm: Float) {
    OFF("Off", 0f),
    TENTH_WAVE("λ/10", 55f),
    QUARTER_WAVE_MICA("λ/4", 137.5f),
    FULL_WAVE_GYPSUM("λ", 530f)
}

internal enum class ConoscopicColorScheme(
    val label: String,
    val description: String,
    val previewSwatches: List<Long>
) {
    SPECTRUM(
        label = "Spectrum",
        description = "True CIE 1931 optical wavelengths",
        previewSwatches = listOf(0xFFFF2A3CL, 0xFFFFB81CL, 0xFF28E060L, 0xFF249CFFL, 0xFF9E38FFL)
    ),
    CONSONANCE(
        label = "Consonance",
        description = "Just Intonation LCM (1 warm → 1440 blue)",
        previewSwatches = listOf(0xFFFF3D14L, 0xFFFFBD1FL, 0xFF7AE698L, 0xFF1A94FFL, 0xFF2434FFL)
    ),
    MICHEL_LEVY(
        label = "Michel-Lévy",
        description = "Broadband mineral white-light rainbow",
        previewSwatches = listOf(0xFFDCE4EEL, 0xFFFFD84AL, 0xFFFF3898L, 0xFF2478FFL, 0xFF2AE888L)
    ),
    SACRED_DEGREE(
        label = "Degree",
        description = "Acquiring scale-degree colors (1̂–7̂)",
        previewSwatches = listOf(0xFFFF0000L, 0xFFFFB014L, 0xFFEFE600L, 0xFF00D300L, 0xFF4800FFL, 0xFFB800E5L, 0xFFFF00CBL)
    ),
    AURORA(
        label = "Aurora",
        description = "High-contrast OLED biophotonic jewel",
        previewSwatches = listOf(0xFFE01860L, 0xFFB628FFL, 0xFF3E58FFL, 0xFF14E0FFL, 0xFF44FFBAL)
    ),
    SODIUM(
        label = "Sodium",
        description = "589 nm amber-gold optical lab monochrome",
        previewSwatches = listOf(0xFF704000L, 0xFFD98A00L, 0xFFFFC857L, 0xFFFFE599L)
    )
}

@Immutable
internal data class ConoscopicSpectralLine(
    val midiNote: Int,
    val pitchLabel: String,
    val scaleDegreeLabel: String = "",
    val opticalFrequencyTHz: Float,
    val wavelengthNm: Float,
    val weight: Float,
    val linearR: Float,
    val linearG: Float,
    val linearB: Float,
    val isMelody: Boolean = false,
    val consonanceLcm: Int? = null,
    /** Melatope-safe phase stagger in radians so discrete playing scale degrees separate cleanly. */
    val phaseOffsetRad: Float = 0f,
    /** Unfolded spatial ring frequency in THz (doubles each octave; preserves exact 4:5:6 chord ratios). */
    val ringFrequencyTHz: Float = opticalFrequencyTHz
)

@Immutable
internal data class ConoscopicOpticalState(
    val stageAngleRad: Float = 0f,
    val opticHalfAngleRad: Float = 0f,
    val birefringence: Float = CONOSCOPIC_BASE_BIREFRINGENCE,
    val opticSign: Float = 1f,
    val cutTiltRad: Float = 0f,
    val cutAzimuthRad: Float = 0f,
    val polarizerAngleRad: Float = 0f,
    val analyzerAngleRad: Float = (PI / 2.0).toFloat(),
    val compensatorNm: Float = 0f,
    /**
     * Axial optical activity (gyrotropy) rotation angle `rho` in radians at 550 THz (melody only).
     * Combined with the λ/10 compensator plate, `+rho` and `-rho` twist the cross into visibly
     * opposite-handed Airy spirals.
     */
    val opticalActivityRad: Float = 0f,
    /**
     * Signed optic-axis dispersion in `[-1, +1]` centered at Dorian = `0`:
     * `+1` (Lydian) spreads blue eyes wider (`r < v`), `-1` (Locrian) spreads red eyes wider (`r > v`).
     * Zero effect when `opticHalfAngleRad == 0` (Tonic I / i).
     */
    val dispersion: Float = 0f,
    /** Crystal plate thickness multiplier (1 equal layer per chord note; unaffected by beat pulse). */
    val thicknessScale: Float = 1f,
    /**
     * Band sharpness exponent: `1.0` = classical additive mixing (exact 4:5:6 ring ratios, default),
     * `2.8` = sharpened discrete scale-degree interference ribbons (optional Crisp mode).
     */
    val bandSharpness: Float = CONOSCOPIC_BLEND_BAND_SHARPNESS,
    val overallIntensity: Float = 1f,
    val lines: List<ConoscopicSpectralLine> = emptyList(),
    /** Whole-microscope view rotation in radians (15 deg per fifth on mid-song key modulations). */
    val viewRotationRad: Float = 0f,
    /** Authoritative forward crystal definition driving both 3D crystal and HUD by construction. */
    val crystalSpec: HarmonicCrystalSpec? = null
)

@Immutable
internal data class LinearRgb(val r: Float, val g: Float, val b: Float)

/**
 * Mutable scratch buffer mirroring [ConoscopicOpticalState] so the 60 Hz draw pass evaluates
 * target brightness and spring smoothing with zero per-frame heap allocations (SR-11).
 */
internal class ConoscopicMutableOpticalState(
    var stageAngleRad: Float = 0f,
    var opticHalfAngleRad: Float = 0f,
    var birefringence: Float = CONOSCOPIC_BASE_BIREFRINGENCE,
    var opticSign: Float = 1f,
    var cutTiltRad: Float = 0f,
    var cutAzimuthRad: Float = 0f,
    var polarizerAngleRad: Float = 0f,
    var analyzerAngleRad: Float = (PI / 2.0).toFloat(),
    var compensatorNm: Float = 0f,
    var opticalActivityRad: Float = 0f,
    var dispersion: Float = 0f,
    var thicknessScale: Float = 1f,
    var bandSharpness: Float = CONOSCOPIC_BLEND_BAND_SHARPNESS,
    var overallIntensity: Float = 1f,
    var lines: List<ConoscopicSpectralLine> = emptyList(),
    var viewRotationRad: Float = 0f,
    var crystalSpec: HarmonicCrystalSpec? = null
) {
    fun copyFrom(src: ConoscopicOpticalState) {
        stageAngleRad = src.stageAngleRad
        opticHalfAngleRad = src.opticHalfAngleRad
        birefringence = src.birefringence
        opticSign = src.opticSign
        cutTiltRad = src.cutTiltRad
        cutAzimuthRad = src.cutAzimuthRad
        polarizerAngleRad = src.polarizerAngleRad
        analyzerAngleRad = src.analyzerAngleRad
        compensatorNm = src.compensatorNm
        opticalActivityRad = src.opticalActivityRad
        dispersion = src.dispersion
        thicknessScale = src.thicknessScale
        bandSharpness = src.bandSharpness
        overallIntensity = src.overallIntensity
        lines = src.lines
        viewRotationRad = src.viewRotationRad
        crystalSpec = src.crystalSpec
    }

    fun toImmutable(): ConoscopicOpticalState = ConoscopicOpticalState(
        stageAngleRad = stageAngleRad,
        opticHalfAngleRad = opticHalfAngleRad,
        birefringence = birefringence,
        opticSign = opticSign,
        cutTiltRad = cutTiltRad,
        cutAzimuthRad = cutAzimuthRad,
        polarizerAngleRad = polarizerAngleRad,
        analyzerAngleRad = analyzerAngleRad,
        compensatorNm = compensatorNm,
        opticalActivityRad = opticalActivityRad,
        dispersion = dispersion,
        thicknessScale = thicknessScale,
        bandSharpness = bandSharpness,
        overallIntensity = overallIntensity,
        lines = lines,
        viewRotationRad = viewRotationRad,
        crystalSpec = crystalSpec
    )
}

/**
 * Reusable CPU-hoisted optical frame parameters shared by both the AGSL GPU renderer and the
 * API 26-32 software renderer:
 * - Precomputes the exact orthogonal lab-to-crystal rotation matrix `M = Rz(phi) Ry(-tilt) Rz(-phi-stage)`
 *   (and its transpose `M^T` for the inverse slow-axis projection) once per frame
 * - Precomputes polarizer/analyzer double-angle trig and per-line dispersion/gyrotropy/compensator
 *   coefficients only when spectral lines, dispersion, or compensator change
 */
internal class ConoscopicPreparedFrame {
    // Orthogonal lab -> crystal rotation matrix M columns (M^T projects slowXtal back to lab XY)
    var m00 = 1f; var m10 = 0f; var m20 = 0f
    var m01 = 0f; var m11 = 1f; var m21 = 0f
    var m02 = 0f; var m12 = 0f; var m22 = 1f

    var sinV = 0f
    var cosV = 1f
    var gammaCoeff = 0f
    var opticalActivity = 0f
    var viewCos = 1f
    var viewSin = 0f

    var cosP = 1f
    var sinP = 0f
    var cosA = 0f
    var sinA = 1f
    var cosAPDiff = 0f
    var sinAPDiff = 1f
    var cosAPDiff2 = 0f
    var cosAPSum = 0f
    var sinAPSum = 1f

    var sharpness = CONOSCOPIC_BLEND_BAND_SHARPNESS
    var sepMix = 0f
    var overallIntensity = 1f
    var hasCompensator = false
    var maxFreqTHz = CONOSCOPIC_REF_FREQ_THZ

    var lineCount = 0
    val lineGammaScale = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val lineRhoScale = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val lineSinV = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val lineCosV = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES) { 1f }
    val weight = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val linePeakWeight = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val colorR = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val colorG = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val colorB = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val phaseOffset = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val compCos = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)
    val compSin = FloatArray(CONOSCOPIC_MAX_SPECTRAL_LINES)

    private var cachedLines: List<ConoscopicSpectralLine>? = null
    private var cachedLineCount = -1
    private var cachedDispersion = Float.NaN
    private var cachedCompensatorNm = Float.NaN
    private var cachedOpticHalfAngleRad = Float.NaN

    /**
     * Populates frame constants from [state]. Returns `true` if spectral-line or eye-dispersion
     * arrays changed since the previous call (used by AGSL renderer to skip redundant JNI uploads).
     */
    fun prepare(state: ConoscopicMutableOpticalState): Boolean = prepare(
        stageAngleRad = state.stageAngleRad,
        opticHalfAngleRad = state.opticHalfAngleRad,
        birefringence = state.birefringence,
        opticSign = state.opticSign,
        cutTiltRad = state.cutTiltRad,
        cutAzimuthRad = state.cutAzimuthRad,
        polarizerAngleRad = state.polarizerAngleRad,
        analyzerAngleRad = state.analyzerAngleRad,
        compensatorNm = state.compensatorNm,
        opticalActivityRad = state.opticalActivityRad,
        dispersion = state.dispersion,
        thicknessScale = state.thicknessScale,
        bandSharpness = state.bandSharpness,
        overallIntensity = state.overallIntensity,
        lines = state.lines,
        viewRotationRad = state.viewRotationRad
    )

    fun prepare(state: ConoscopicOpticalState): Boolean = prepare(
        stageAngleRad = state.stageAngleRad,
        opticHalfAngleRad = state.opticHalfAngleRad,
        birefringence = state.birefringence,
        opticSign = state.opticSign,
        cutTiltRad = state.cutTiltRad,
        cutAzimuthRad = state.cutAzimuthRad,
        polarizerAngleRad = state.polarizerAngleRad,
        analyzerAngleRad = state.analyzerAngleRad,
        compensatorNm = state.compensatorNm,
        opticalActivityRad = state.opticalActivityRad,
        dispersion = state.dispersion,
        thicknessScale = state.thicknessScale,
        bandSharpness = state.bandSharpness,
        overallIntensity = state.overallIntensity,
        lines = state.lines,
        viewRotationRad = state.viewRotationRad
    )

    fun prepare(
        stageAngleRad: Float,
        opticHalfAngleRad: Float,
        birefringence: Float,
        opticSign: Float,
        cutTiltRad: Float,
        cutAzimuthRad: Float,
        polarizerAngleRad: Float,
        analyzerAngleRad: Float,
        compensatorNm: Float,
        opticalActivityRad: Float,
        dispersion: Float,
        thicknessScale: Float,
        bandSharpness: Float,
        overallIntensity: Float,
        lines: List<ConoscopicSpectralLine>,
        viewRotationRad: Float = 0f
    ): Boolean {
        val cSt = cos(stageAngleRad)
        val sSt = sin(stageAngleRad)
        val cPhi = cos(cutAzimuthRad)
        val sPhi = sin(cutAzimuthRad)
        val cT = cos(cutTiltRad)
        val sT = sin(cutTiltRad)

        // a = cutAzimuthRad + stageAngleRad
        val cAng = cPhi * cSt - sPhi * sSt
        val sAng = sPhi * cSt + cPhi * sSt

        m00 = cAng * cT * cPhi + sAng * sPhi
        m10 = cAng * cT * sPhi - sAng * cPhi
        m20 = cAng * sT

        m01 = sAng * cT * cPhi - cAng * sPhi
        m11 = sAng * cT * sPhi + cAng * cPhi
        m21 = sAng * sT

        m02 = -sT * cPhi
        m12 = -sT * sPhi
        m22 = cT

        sinV = sin(opticHalfAngleRad)
        cosV = cos(opticHalfAngleRad)
        gammaCoeff = opticSign * CONOSCOPIC_THICKNESS_NM * thicknessScale * birefringence
        opticalActivity = opticalActivityRad
        viewCos = cos(viewRotationRad)
        viewSin = sin(viewRotationRad)

        cosP = cos(polarizerAngleRad)
        sinP = sin(polarizerAngleRad)
        cosA = cos(analyzerAngleRad)
        sinA = sin(analyzerAngleRad)
        cosAPDiff = cosA * cosP + sinA * sinP
        sinAPDiff = sinA * cosP - cosA * sinP
        cosAPDiff2 = cosAPDiff * cosAPDiff
        cosAPSum = cosA * cosP - sinA * sinP
        sinAPSum = sinA * cosP + cosA * sinP

        sharpness = bandSharpness.coerceIn(1f, 4f)
        sepMix = ((sharpness - 1f) / 1.8f).coerceIn(0f, 1f)
        this.overallIntensity = overallIntensity
        hasCompensator = abs(compensatorNm) > 1e-3f

        val count = minOf(lines.size, CONOSCOPIC_MAX_SPECTRAL_LINES)
        val linesDirty = cachedLines !== lines ||
            cachedLineCount != count ||
            cachedDispersion != dispersion ||
            cachedCompensatorNm != compensatorNm ||
            abs(cachedOpticHalfAngleRad - opticHalfAngleRad) > 1e-5f

        if (linesDirty) {
            cachedLines = lines
            cachedLineCount = count
            cachedDispersion = dispersion
            cachedCompensatorNm = compensatorNm
            cachedOpticHalfAngleRad = opticHalfAngleRad
            lineCount = count
            val countF = count.coerceAtLeast(1).toFloat()
            val twoPiOverC = (2.0 * PI / SPEED_OF_LIGHT_NM_THZ.toDouble()).toFloat()
            val piOverC = (PI / SPEED_OF_LIGHT_NM_THZ.toDouble()).toFloat()
            var peakFreq = 0f
            for (i in 0 until CONOSCOPIC_MAX_SPECTRAL_LINES) {
                if (i < count) {
                    val line = lines[i]
                    val colorFreq = line.opticalFrequencyTHz
                    val ringFreq = line.ringFrequencyTHz
                    if (ringFreq > peakFreq) peakFreq = ringFreq
                    lineGammaScale[i] = twoPiOverC * ringFreq
                    val freqOffset = (colorFreq - CONOSCOPIC_REF_FREQ_THZ) / 200f
                    val lineV = (opticHalfAngleRad * (1f + 0.16f * dispersion * freqOffset))
                        .coerceIn(0f, 0.72f)
                    lineSinV[i] = sin(lineV)
                    lineCosV[i] = cos(lineV)
                    val freqRatio = colorFreq / CONOSCOPIC_REF_FREQ_THZ
                    lineRhoScale[i] = 2f * freqRatio * freqRatio
                    val w = line.weight
                    weight[i] = w
                    linePeakWeight[i] = if (w > 0f) sqrt(w * countF) else 0f
                    colorR[i] = line.linearR
                    colorG[i] = line.linearG
                    colorB[i] = line.linearB
                    phaseOffset[i] = line.phaseOffsetRad
                    if (hasCompensator) {
                        val halfComp = piOverC * compensatorNm * colorFreq
                        compCos[i] = cos(halfComp)
                        compSin[i] = sin(halfComp)
                    } else {
                        compCos[i] = 1f
                        compSin[i] = 0f
                    }
                } else {
                    lineGammaScale[i] = 0f
                    lineRhoScale[i] = 0f
                    lineSinV[i] = sinV
                    lineCosV[i] = cosV
                    weight[i] = 0f
                    linePeakWeight[i] = 0f
                    colorR[i] = 0f
                    colorG[i] = 0f
                    colorB[i] = 0f
                    phaseOffset[i] = 0f
                    compCos[i] = 1f
                    compSin[i] = 0f
                }
            }
            maxFreqTHz = if (peakFreq > 0f) peakFreq else CONOSCOPIC_REF_FREQ_THZ
        }
        return linesDirty
    }

    /**
     * Exact CPU evaluation using the precomputed orthogonal matrix `M` and double-angle Jones
     * algebra — mathematically identical to [ConoscopicOptics.evaluatePixelArgb] and the AGSL shader.
     */
    fun evaluatePixelArgbFast(u: Float, v: Float, showCrosshairs: Boolean): Int {
        val r2 = u * u + v * v
        if (r2 > 1.0f) return 0x00000000
        val r = sqrt(r2)
        val edgeAlpha = fastSmoothstep(1.0f, 0.978f, r)

        val uRot = u * viewCos + v * viewSin
        val vRot = -u * viewSin + v * viewCos

        if (lineCount <= 0) {
            var c = 0f
            if (showCrosshairs) {
                val axisDist = minOf(abs(uRot), abs(vRot))
                c = (1f - fastSmoothstep(0.003f, 0.010f, axisDist)) * 0.18f
            }
            val aInt = (edgeAlpha * 255f + 0.5f).toInt().coerceIn(0, 255)
            val cInt = (c * 255f + 0.5f).toInt().coerceIn(0, 255)
            return (aInt shl 24) or (cInt shl 16) or (cInt shl 8) or cInt
        }

        val k = CONOSCOPIC_NUMERICAL_APERTURE / CONOSCOPIC_MEAN_REFRACTIVE_INDEX
        val sxLab = uRot * k
        val syLab = vRot * k
        val szLab = sqrt(max(1f - sxLab * sxLab - syLab * syLab, 1e-4f))

        val sx = m00 * sxLab + m01 * syLab + m02 * szLab
        val sy = m10 * sxLab + m11 * syLab + m12 * szLab
        val sz = m20 * sxLab + m21 * syLab + m22 * szLab

        val dot1 = (sx * sinV + sz * cosV).coerceIn(-1f, 1f)
        val dot2 = (-sx * sinV + sz * cosV).coerceIn(-1f, 1f)
        val axialFactor = max(abs(dot1), abs(dot2)) * sz / szLab
        val effectiveRho = opticalActivity * axialFactor

        val p1x = sinV - sx * dot1
        val p1y = -sy * dot1
        val p1z = cosV - sz * dot1
        val len1 = sqrt(p1x * p1x + p1y * p1y + p1z * p1z)

        val p2x = -sinV - sx * dot2
        val p2y = -sy * dot2
        val p2z = cosV - sz * dot2
        val len2 = sqrt(p2x * p2x + p2y * p2y + p2z * p2z)

        var slowX = 0f
        var slowY = 1f
        var slowZ = 0f
        if (len1 > 1e-5f && len2 > 1e-5f) {
            val u1x = p1x / len1; val u1y = p1y / len1; val u1z = p1z / len1
            val u2x = p2x / len2; val u2y = p2y / len2; val u2z = p2z / len2
            val bpx = u1x + u2x; val bpy = u1y + u2y; val bpz = u1z + u2z
            val lenPlus = sqrt(bpx * bpx + bpy * bpy + bpz * bpz)
            if (lenPlus > 1e-4f) {
                slowX = bpx / lenPlus; slowY = bpy / lenPlus; slowZ = bpz / lenPlus
            } else {
                val bmx = u1x - u2x; val bmy = u1y - u2y; val bmz = u1z - u2z
                val cx = sy * bmz - sz * bmy
                val cy = sz * bmx - sx * bmz
                val cz = sx * bmy - sy * bmx
                val cLen = sqrt(cx * cx + cy * cy + cz * cz)
                if (cLen > 1e-5f) {
                    slowX = cx / cLen; slowY = cy / cLen; slowZ = cz / cLen
                }
            }
        }

        // Exact M^T * slowXtal
        val labX = m00 * slowX + m10 * slowY + m20 * slowZ
        val labY = m01 * slowX + m11 * slowY + m21 * slowZ
        val labLen2 = labX * labX + labY * labY
        val cos2Psi: Float
        val sin2Psi: Float
        if (labLen2 > 1e-12f) {
            val invLen2 = 1f / labLen2
            cos2Psi = (labX * labX - labY * labY) * invLen2
            sin2Psi = (2f * labX * labY) * invLen2
        } else {
            cos2Psi = 1f
            sin2Psi = 0f
        }
        val cosAP2Psi = cosAPSum * cos2Psi + sinAPSum * sin2Psi
        val cosAP2Psi2 = cosAP2Psi * cosAP2Psi
        val cosP2Psi = cosP * cos2Psi + sinP * sin2Psi
        val sinP2Psi = sinP * cos2Psi - cosP * sin2Psi
        val hasRho = abs(effectiveRho) > 1e-4f
        val useCrisp = sepMix > 1e-4f

        var accAddR = 0f; var accAddG = 0f; var accAddB = 0f
        var accDomR = 0f; var accDomG = 0f; var accDomB = 0f
        var sumDomWeight = 0f
        var maxIntensity = 0f

        for (i in 0 until lineCount) {
            val w = weight[i]
            if (w <= 0f) continue
            val lSinV = lineSinV[i]
            val lCosV = lineCosV[i]
            val lDot1 = (sx * lSinV + sz * lCosV).coerceIn(-1f, 1f)
            val lDot2 = (-sx * lSinV + sz * lCosV).coerceIn(-1f, 1f)
            val lSin1 = sqrt(max(0f, 1f - lDot1 * lDot1))
            val lSin2 = sqrt(max(0f, 1f - lDot2 * lDot2))
            val lineGammaNm = gammaCoeff * lSin1 * lSin2 / szLab
            val melatopeMask = fastSmoothstep(0f, 220f, abs(lineGammaNm))
            val delta = lineGammaNm * lineGammaScale[i] + phaseOffset[i] * melatopeMask
            val t: Float = if (!hasCompensator) {
                if (!hasRho) {
                    val sH = sin(0.5f * delta)
                    val sH2 = sH * sH
                    (cosAPDiff2 + (cosAP2Psi2 - cosAPDiff2) * sH2).coerceIn(0f, 1f)
                } else {
                    val twoRho = effectiveRho * lineRhoScale[i]
                    val totalDelta = sqrt(delta * delta + twoRho * twoRho)
                    val halfTotal = 0.5f * totalDelta
                    val cH = cos(halfTotal)
                    val sinc = if (totalDelta > 1e-4f) sin(halfTotal) / totalDelta else 0.5f
                    val outRe = cosAPDiff * cH + sinAPDiff * (twoRho * sinc)
                    val outIm = cosAP2Psi * (delta * sinc)
                    (outRe * outRe + outIm * outIm).coerceIn(0f, 1f)
                }
            } else {
                val cH: Float
                val kDel: Float
                val kRho: Float
                if (!hasRho) {
                    val halfD = 0.5f * delta
                    cH = cos(halfD)
                    kDel = sin(halfD)
                    kRho = 0f
                } else {
                    val twoRho = effectiveRho * lineRhoScale[i]
                    val totalDelta = sqrt(delta * delta + twoRho * twoRho)
                    val halfTotal = 0.5f * totalDelta
                    cH = cos(halfTotal)
                    val sinc = if (totalDelta > 1e-4f) sin(halfTotal) / totalDelta else 0.5f
                    kDel = delta * sinc
                    kRho = twoRho * sinc
                }
                val exRe = cosP * cH - sinP * kRho
                val eyRe = sinP * cH + cosP * kRho
                val exIm = cosP2Psi * kDel
                val eyIm = -sinP2Psi * kDel
                val cC = compCos[i]
                val sC = compSin[i]
                val exOutRe = exRe * cC - eyIm * sC
                val exOutIm = exIm * cC + eyRe * sC
                val eyOutRe = eyRe * cC - exIm * sC
                val eyOutIm = eyIm * cC + exRe * sC
                val outRe = exOutRe * cosA + eyOutRe * sinA
                val outIm = exOutIm * cosA + eyOutIm * sinA
                (outRe * outRe + outIm * outIm).coerceIn(0f, 1f)
            }

            val cr = colorR[i]; val cg = colorG[i]; val cb = colorB[i]
            val contrib = t * w
            accAddR += cr * contrib
            accAddG += cg * contrib
            accAddB += cb * contrib

            if (useCrisp) {
                val tSharp = max(t, 1e-5f).pow(sharpness)
                val dw = tSharp * w
                accDomR += cr * dw
                accDomG += cg * dw
                accDomB += cb * dw
                sumDomWeight += dw
                val peakBoost = tSharp * linePeakWeight[i]
                if (peakBoost > maxIntensity) maxIntensity = peakBoost
            }
        }

        val blendedR: Float
        val blendedG: Float
        val blendedB: Float
        if (useCrisp) {
            val crispScale = if (sumDomWeight > 1e-5f) {
                (maxIntensity * 1.18f).coerceIn(0f, 1.75f) / sumDomWeight * 1.38f
            } else {
                0f
            }
            val addScale = 1.95f * (1f - sepMix)
            blendedR = accAddR * addScale + accDomR * crispScale * sepMix
            blendedG = accAddG * addScale + accDomG * crispScale * sepMix
            blendedB = accAddB * addScale + accDomB * crispScale * sepMix
        } else {
            blendedR = accAddR * 1.95f
            blendedG = accAddG * 1.95f
            blendedB = accAddB * 1.95f
        }

        val env = overallIntensity * (1f - 0.12f * r2)
        var outR = fastToneMap(blendedR * env)
        var outG = fastToneMap(blendedG * env)
        var outB = fastToneMap(blendedB * env)

        if (showCrosshairs) {
            val axisDist = minOf(abs(uRot), abs(vRot))
            val hair = (1f - fastSmoothstep(0.003f, 0.010f, axisDist)) * 0.18f
            outR = (outR + hair).coerceAtMost(1f)
            outG = (outG + hair).coerceAtMost(1f)
            outB = (outB + hair).coerceAtMost(1f)
        }

        val aInt = (edgeAlpha * 255f + 0.5f).toInt().coerceIn(0, 255)
        val rInt = (outR * 255f + 0.5f).toInt().coerceIn(0, 255)
        val gInt = (outG * 255f + 0.5f).toInt().coerceIn(0, 255)
        val bInt = (outB * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (aInt shl 24) or (rInt shl 16) or (gInt shl 8) or bInt
    }

    private fun fastToneMap(linear: Float): Float {
        val clamped = linear.coerceAtLeast(0f)
        val mapped = clamped / (1f + 0.28f * clamped)
        return mapped.coerceIn(0f, 1f).pow(1f / 2.2f)
    }

    private fun fastSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

/**
 * Optical and harmonic profile for an active musical mode (all 9 modes in `MusicTheory.SCALE_INTERVALS`
 * plus `ionian`/`aeolian` aliases), unifying modal brightness, characteristic tendency degrees,
 * default optic sign, and leading-tone semantics across all color schemes and crystal geometry.
 */
@Immutable
internal data class ConoscopicModalProfile(
    val canonicalScale: String,
    val brightnessSteps: Float,
    val brightnessNormalized: Float,
    val defaultOpticSign: Float,
    val hasDiatonicLeadingTone: Boolean,
    val characteristicSemitones: IntArray,
    /** Optic-axis dispersion in `[-1, +1]` centered at Dorian = `0` (`+` bright blue-wider `r < v`, `-` dark red-wider `r > v`). */
    val opticAxisDispersion: Float
)

internal object ConoscopicOptics {
    private val PITCH_CLASS_NAMES = arrayOf(
        "C", "D♭", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B"
    )
    private val LN_MAX_LCM = ln(1440.0)

    // Broadband D65 wavelengths (nm) for the 8-band Michel-Levy mineral continuum
    private val MICHEL_LEVY_WAVELENGTHS_NM = floatArrayOf(
        435f, 468f, 501f, 534f, 567f, 600f, 633f, 666f
    )
    private val MICHEL_LEVY_D65_WEIGHTS = floatArrayOf(
        0.92f, 1.05f, 1.08f, 1.04f, 1.00f, 0.96f, 0.92f, 0.88f
    )

    // Warm-consonant (t=0, LCM=1) -> Cool/Blue-dissonant (t=1, LCM=1440) sRGB stops
    private val CONSONANCE_STOPS = arrayOf(
        0.000f to floatArrayOf(1.000f, 0.239f, 0.078f), // Unison (1): Warm Ember Red-Orange (#FF3D14)
        0.246f to floatArrayOf(1.000f, 0.533f, 0.078f), // P5 (6): Molten Sunset Orange (#FF8814)
        0.342f to floatArrayOf(1.000f, 0.741f, 0.122f), // P4 (12): Warm Honey Gold (#FFBD1F)
        0.412f to floatArrayOf(0.949f, 0.925f, 0.345f), // M3 (20): Warm Champagne-Yellow (#F2EC58)
        0.468f to floatArrayOf(0.478f, 0.902f, 0.596f), // m3 (30): Soft Mint-Seafoam (#7AE698)
        0.523f to floatArrayOf(0.125f, 0.800f, 0.910f), // m7 (45): Glacial Cyan (#20CCE8)
        0.588f to floatArrayOf(0.102f, 0.580f, 1.000f), // M2 (72): Crisp Sky Blue (#1A94FF)
        0.658f to floatArrayOf(0.114f, 0.361f, 1.000f), // M7 (120): Vivid Cobalt Blue (#1D5CFF)
        0.754f to floatArrayOf(0.141f, 0.204f, 1.000f), // m2 (240): Deep Electric Royal Blue (#2434FF)
        1.000f to floatArrayOf(0.188f, 0.094f, 1.000f)  // Tritone (1440): Frigid Sapphire-Indigo Blue (#3018FF)
    )

    // OLED biophotonic jewel stops across normalized optical frequency [0, 1]
    private val AURORA_STOPS = arrayOf(
        0.00f to floatArrayOf(0.878f, 0.094f, 0.376f), // Deep Crimson-Rose
        0.28f to floatArrayOf(0.714f, 0.157f, 1.000f), // Electric Magenta-Violet
        0.55f to floatArrayOf(0.243f, 0.345f, 1.000f), // Royal Indigo-Blue
        0.78f to floatArrayOf(0.078f, 0.878f, 1.000f), // Electric Cyan
        1.00f to floatArrayOf(0.267f, 1.000f, 0.729f)  // Luminous Mint
    )

    private val MODAL_PROFILES = mapOf(
        "lydian" to ConoscopicModalProfile(
            canonicalScale = "lydian",
            brightnessSteps = 1.0f,
            brightnessNormalized = 1.0f,
            defaultOpticSign = 1f,
            hasDiatonicLeadingTone = true,
            characteristicSemitones = intArrayOf(6), // #4
            opticAxisDispersion = 1.00f
        ),
        "major" to ConoscopicModalProfile(
            canonicalScale = "major",
            brightnessSteps = 0.0f,
            brightnessNormalized = 0.0f,
            defaultOpticSign = 1f,
            hasDiatonicLeadingTone = true,
            characteristicSemitones = intArrayOf(11, 5), // 7, 4
            opticAxisDispersion = 0.67f
        ),
        "mixolydian" to ConoscopicModalProfile(
            canonicalScale = "mixolydian",
            brightnessSteps = -1.0f,
            brightnessNormalized = -0.20f,
            defaultOpticSign = 1f,
            hasDiatonicLeadingTone = false,
            characteristicSemitones = intArrayOf(10), // b7
            opticAxisDispersion = 0.33f
        ),
        "dorian" to ConoscopicModalProfile(
            canonicalScale = "dorian",
            brightnessSteps = -2.0f,
            brightnessNormalized = -0.40f,
            defaultOpticSign = -1f,
            hasDiatonicLeadingTone = false,
            characteristicSemitones = intArrayOf(9, 3, 10), // nat6, b3, b7
            opticAxisDispersion = 0.00f
        ),
        "harmonicMinor" to ConoscopicModalProfile(
            canonicalScale = "harmonicMinor",
            brightnessSteps = -2.5f,
            brightnessNormalized = -0.50f,
            defaultOpticSign = -1f,
            hasDiatonicLeadingTone = true,
            characteristicSemitones = intArrayOf(11, 8, 3), // nat7, b6, b3
            opticAxisDispersion = -0.17f
        ),
        "minor" to ConoscopicModalProfile(
            canonicalScale = "minor",
            brightnessSteps = -3.0f,
            brightnessNormalized = -0.60f,
            defaultOpticSign = -1f,
            hasDiatonicLeadingTone = false,
            characteristicSemitones = intArrayOf(8, 3, 10), // b6, b3, b7
            opticAxisDispersion = -0.33f
        ),
        "phrygianDominant" to ConoscopicModalProfile(
            canonicalScale = "phrygianDominant",
            brightnessSteps = -3.5f,
            brightnessNormalized = -0.70f,
            defaultOpticSign = 1f,
            hasDiatonicLeadingTone = false,
            characteristicSemitones = intArrayOf(1, 4, 8), // b2, nat3, b6
            opticAxisDispersion = -0.50f
        ),
        "phrygian" to ConoscopicModalProfile(
            canonicalScale = "phrygian",
            brightnessSteps = -4.0f,
            brightnessNormalized = -0.80f,
            defaultOpticSign = -1f,
            hasDiatonicLeadingTone = false,
            characteristicSemitones = intArrayOf(1, 8), // b2, b6
            opticAxisDispersion = -0.67f
        ),
        "locrian" to ConoscopicModalProfile(
            canonicalScale = "locrian",
            brightnessSteps = -5.0f,
            brightnessNormalized = -1.0f,
            defaultOpticSign = -1f,
            hasDiatonicLeadingTone = false,
            characteristicSemitones = intArrayOf(6, 1), // b5, b2
            opticAxisDispersion = -1.00f
        )
    )

    fun modalProfileForScale(scale: String): ConoscopicModalProfile {
        val canonical = canonicalScaleName(scale)
        return MODAL_PROFILES[canonical] ?: MODAL_PROFILES.getValue("major")
    }

    fun midiToAcousticFrequencyHz(midiNote: Double): Double =
        440.0 * 2.0.pow((midiNote - 69.0) / 12.0)

    /** Returns the Just Intonation LCM(numerator, denominator) for [semitones] mod 12. */
    fun justIntonationLcm(semitones: Int): Int =
        JUST_INTONATION_LCM_BY_SEMITONE[Math.floorMod(semitones, 12)]

    /** Normalized logarithmic Tenney consonance distance `ln(LCM) / ln(1440)` in `[0, 1]`. */
    fun consonanceNormalized(lcm: Int): Float =
        (ln(lcm.coerceAtLeast(1).toDouble()) / LN_MAX_LCM).toFloat().coerceIn(0f, 1f)

    /**
     * Maps a musical pitch to its visible optical frequency in THz while preserving exact
     * musical-to-optical frequency ratios (`nu_k / nu_tonic = 2^(Delta / 12)`):
     * - [ConoscopicFrequencyMode.OCTAVE_FOLDED]: anchors the active mode's tonic (`Delta = 0`) at
     *   [CONOSCOPIC_TONIC_ANCHOR_THZ] (`405 THz`, ruby red) across `[405, 765] THz`.
     * - [ConoscopicFrequencyMode.REGISTER_MAPPED]: spans ±2 octaves around [tonicAnchorMidi]
     *   monotonically across `[420, 720] THz`.
     */
    fun midiToOpticalFrequencyTHz(
        midiNote: Int,
        mode: ConoscopicFrequencyMode,
        semitonesFromTonic: Int = Math.floorMod(midiNote, 12),
        tonicAnchorMidi: Int = 60
    ): Float {
        return when (mode) {
            ConoscopicFrequencyMode.OCTAVE_FOLDED -> {
                val semi = Math.floorMod(semitonesFromTonic, 12)
                (CONOSCOPIC_TONIC_ANCHOR_THZ.toDouble() * 2.0.pow(semi / 12.0)).toFloat()
            }

            ConoscopicFrequencyMode.REGISTER_MAPPED -> {
                val minMidi = tonicAnchorMidi.toFloat() - 24f
                val maxMidi = tonicAnchorMidi.toFloat() + 24f
                val t = ((midiNote.toFloat() - minMidi) / (maxMidi - minMidi)).coerceIn(0f, 1f)
                val logRatio = ln((CONOSCOPIC_REGISTER_MAX_THZ / CONOSCOPIC_REGISTER_MIN_THZ).toDouble())
                (CONOSCOPIC_REGISTER_MIN_THZ * exp(t * logRatio)).toFloat()
            }
        }
    }

    /**
     * Computes exact unfolded pitch-to-ring spatial frequency in THz (`405 * 2^((midi - anchor)/12)`),
     * doubling the ring count on every octave while preserving exact acoustic frequency ratios
     * (e.g. 4:5:6 Major triad dark-ring alignment) without wrapping at the tonic boundary.
     */
    fun midiToUnfoldedRingFrequencyTHz(
        midiNote: Int,
        anchorTonicMidi: Int = 48
    ): Float {
        val semis = (midiNote - anchorTonicMidi).toDouble()
        return (CONOSCOPIC_TONIC_ANCHOR_THZ.toDouble() * 2.0.pow(semis / 12.0))
            .toFloat()
            .coerceIn(180f, 1550f)
    }

    fun opticalFrequencyToWavelengthNm(freqTHz: Float): Float =
        SPEED_OF_LIGHT_NM_THZ / freqTHz.coerceAtLeast(1f)

    fun phaseRetardationRad(retardationNm: Float, freqTHz: Float): Float =
        (2.0 * PI * retardationNm.toDouble() * freqTHz.toDouble() / SPEED_OF_LIGHT_NM_THZ.toDouble()).toFloat()

    fun pitchClassLabel(midiNote: Int): String =
        PITCH_CLASS_NAMES[Math.floorMod(midiNote, 12)]

    fun wavelengthNmToLinearRgb(wavelengthNm: Float): LinearRgb {
        val wl = wavelengthNm.coerceIn(380f, 760f).toDouble()
        val x1 = (wl - 442.0) * if (wl < 442.0) 0.0624 else 0.0374
        val x2 = (wl - 599.8) * if (wl < 599.8) 0.0264 else 0.0323
        val x3 = (wl - 501.1) * if (wl < 501.1) 0.0490 else 0.0382
        val cieX = 0.362 * exp(-0.5 * x1 * x1) +
            1.056 * exp(-0.5 * x2 * x2) -
            0.065 * exp(-0.5 * x3 * x3)

        val y1 = (wl - 568.8) * if (wl < 568.8) 0.0213 else 0.0247
        val y2 = (wl - 530.9) * if (wl < 530.9) 0.0613 else 0.0322
        val cieY = 0.821 * exp(-0.5 * y1 * y1) +
            0.286 * exp(-0.5 * y2 * y2)

        val z1 = (wl - 437.0) * if (wl < 437.0) 0.0845 else 0.0278
        val z2 = (wl - 459.0) * if (wl < 459.0) 0.0385 else 0.0725
        val cieZ = 1.217 * exp(-0.5 * z1 * z1) +
            0.681 * exp(-0.5 * z2 * z2)

        var r = 3.2406 * cieX - 1.5372 * cieY - 0.4986 * cieZ
        var g = -0.9689 * cieX + 1.8758 * cieY + 0.0415 * cieZ
        var b = 0.0557 * cieX - 0.2040 * cieY + 1.0570 * cieZ

        val minComp = minOf(r, g, b)
        if (minComp < 0.0) {
            val lift = -minComp * 0.20
            r = max(0.0, r + lift)
            g = max(0.0, g + lift)
            b = max(0.0, b + lift)
        }

        return balanceLinearRgb(r, g, b)
    }

    /**
     * Maps a normalized consonance value `t in [0, 1]` (`0` = warm Unison -> `1` = frigid blue Tritone)
     * to a luminance-balanced linear sRGB color.
     */
    fun consonanceColorForNormalized(t: Float): LinearRgb =
        sampleSrgbRampToLinear(CONSONANCE_STOPS, t)

    /**
     * Maps a single tonic-relative semitone offset (`0..11`) to a luminance-balanced linear sRGB
     * color along the warm-consonant -> blue-dissonant Just Intonation LCM ramp.
     */
    fun consonanceColorForSemitones(semitonesFromTonic: Int): LinearRgb =
        consonanceColorForNormalized(consonanceNormalized(justIntonationLcm(semitonesFromTonic)))

    fun colorForSpectralLine(
        freqTHz: Float,
        wavelengthNm: Float,
        semitonesFromTonic: Int,
        scaleDegreeNum: Int,
        isChromatic: Boolean,
        scheme: ConoscopicColorScheme,
        consonanceNormalizedOverride: Float? = null,
        modalAlteration: Int = 0,
        modalBrightness: Float = 0f
    ): LinearRgb = when (scheme) {
        ConoscopicColorScheme.SPECTRUM,
        ConoscopicColorScheme.MICHEL_LEVY -> wavelengthNmToLinearRgb(wavelengthNm)

        ConoscopicColorScheme.CONSONANCE -> {
            val baseT = consonanceNormalizedOverride
                ?: consonanceNormalized(justIntonationLcm(semitonesFromTonic))
            val effectiveT = if (isChromatic) (baseT + 0.08f).coerceIn(0f, 1f) else baseT
            consonanceColorForNormalized(effectiveT)
        }

        ConoscopicColorScheme.SACRED_DEGREE -> sacredDegreeLinearRgb(
            scaleDegreeNum = scaleDegreeNum,
            modalAlteration = modalAlteration,
            isChromatic = isChromatic
        )

        ConoscopicColorScheme.AURORA -> {
            val baseT = ((freqTHz - CONOSCOPIC_OCTAVE_MIN_THZ) /
                (CONOSCOPIC_OCTAVE_MAX_THZ - CONOSCOPIC_OCTAVE_MIN_THZ)).coerceIn(0f, 1f)
            val t = (baseT + modalBrightness * 0.08f).coerceIn(0f, 1f)
            sampleSrgbRampToLinear(AURORA_STOPS, t)
        }

        ConoscopicColorScheme.SODIUM -> {
            val baseT = ((freqTHz - CONOSCOPIC_OCTAVE_MIN_THZ) /
                (CONOSCOPIC_OCTAVE_MAX_THZ - CONOSCOPIC_OCTAVE_MIN_THZ)).coerceIn(0f, 1f)
            val t = (baseT + modalBrightness * 0.06f).coerceIn(0f, 1f)
            balanceLinearRgb(
                rIn = 1.0,
                gIn = 0.54 + 0.20 * t,
                bIn = 0.03 + 0.09 * t
            )
        }
    }

    /**
     * Builds an 8-band broadband D65 white-light continuum (`435..666 nm`) dynamically sculpted by
     * the tonic-anchored sounding musical optical frequencies in [anchorLines] and gently biased
     * by [modalBrightness] (`+1` Lydian brighter cool order, `-1` Locrian richer warm order).
     */
    fun buildMichelLevyContinuum(
        anchorLines: List<ConoscopicSpectralLine>,
        modalBrightness: Float = 0f
    ): List<ConoscopicSpectralLine> {
        if (anchorLines.isEmpty()) return emptyList()
        val rawWeights = FloatArray(MICHEL_LEVY_WAVELENGTHS_NM.size)
        var total = 0f
        for (i in MICHEL_LEVY_WAVELENGTHS_NM.indices) {
            val wl = MICHEL_LEVY_WAVELENGTHS_NM[i]
            val bandFreq = SPEED_OF_LIGHT_NM_THZ / wl
            var resonance = 0f
            for (anchor in anchorLines) {
                val diff = (bandFreq - anchor.opticalFrequencyTHz) / 68f
                resonance += anchor.weight * exp(-0.5f * diff * diff)
            }
            val modalTilt = (1f + modalBrightness * (0.14f - i * 0.04f)).coerceIn(0.72f, 1.28f)
            val w = MICHEL_LEVY_D65_WEIGHTS[i] * modalTilt * (0.44f + 0.85f * resonance)
            rawWeights[i] = w
            total += w
        }
        val norm = total.coerceAtLeast(1e-4f)
        return List(MICHEL_LEVY_WAVELENGTHS_NM.size) { i ->
            val wl = MICHEL_LEVY_WAVELENGTHS_NM[i]
            val freq = SPEED_OF_LIGHT_NM_THZ / wl
            val rgb = wavelengthNmToLinearRgb(wl)
            ConoscopicSpectralLine(
                midiNote = 0,
                pitchLabel = "${wl.toInt()}nm",
                opticalFrequencyTHz = freq,
                wavelengthNm = wl,
                weight = rawWeights[i] / norm,
                linearR = rgb.r,
                linearG = rgb.g,
                linearB = rgb.b,
                isMelody = false
            )
        }
    }

    fun makeSpectralLine(
        midiNote: Int,
        weight: Float,
        mode: ConoscopicFrequencyMode,
        isMelody: Boolean = false,
        scheme: ConoscopicColorScheme = ConoscopicColorScheme.SPECTRUM,
        semitonesFromTonic: Int = Math.floorMod(midiNote, 12),
        tonicAnchorMidi: Int = 60,
        scaleDegreeNum: Int = 1,
        scaleDegreeLabel: String = "",
        modalAlteration: Int = 0,
        isChromatic: Boolean = false,
        modalBrightness: Float = 0f,
        consonanceNormalizedOverride: Float? = null,
        consonanceLcmOverride: Int? = null,
        ringFrequencyTHzOverride: Float? = null
    ): ConoscopicSpectralLine {
        val freq = midiToOpticalFrequencyTHz(
            midiNote = midiNote,
            mode = mode,
            semitonesFromTonic = semitonesFromTonic,
            tonicAnchorMidi = tonicAnchorMidi
        )
        val wl = opticalFrequencyToWavelengthNm(freq)
        val rgb = colorForSpectralLine(
            freqTHz = freq,
            wavelengthNm = wl,
            semitonesFromTonic = semitonesFromTonic,
            scaleDegreeNum = scaleDegreeNum,
            isChromatic = isChromatic,
            scheme = scheme,
            consonanceNormalizedOverride = consonanceNormalizedOverride,
            modalAlteration = modalAlteration,
            modalBrightness = modalBrightness
        )
        val lcm = if (scheme == ConoscopicColorScheme.CONSONANCE) {
            consonanceLcmOverride ?: justIntonationLcm(semitonesFromTonic)
        } else {
            null
        }
        return ConoscopicSpectralLine(
            midiNote = midiNote,
            pitchLabel = pitchClassLabel(midiNote),
            scaleDegreeLabel = scaleDegreeLabel,
            opticalFrequencyTHz = freq,
            wavelengthNm = wl,
            weight = weight,
            linearR = rgb.r,
            linearG = rgb.g,
            linearB = rgb.b,
            isMelody = isMelody,
            consonanceLcm = lcm,
            ringFrequencyTHz = ringFrequencyTHzOverride ?: freq
        )
    }

    private fun sacredDegreeLinearRgb(
        scaleDegreeNum: Int,
        modalAlteration: Int,
        isChromatic: Boolean
    ): LinearRgb {
        val deg = scaleDegreeNum.coerceIn(1, 7)
        val primary = auralScaleDegreeColor(deg) ?: androidx.compose.ui.graphics.Color.White
        var r = primary.red.toDouble().pow(2.2)
        var g = primary.green.toDouble().pow(2.2)
        var b = primary.blue.toDouble().pow(2.2)
        // Subtle cobalt lift on degree 5 so 5 (Blue-Indigo) stands apart sharply from 6 (Violet) on OLED
        if (deg == 5) {
            g += 0.08
            r *= 0.65
        }
        if (modalAlteration < 0) {
            val prevDeg = if (deg == 1) 7 else deg - 1
            val prev = auralScaleDegreeColor(prevDeg) ?: primary
            r = r * 0.72 + prev.red.toDouble().pow(2.2) * 0.28
            g = g * 0.72 + prev.green.toDouble().pow(2.2) * 0.28
            b = b * 0.72 + prev.blue.toDouble().pow(2.2) * 0.28
        } else if (modalAlteration > 0) {
            val nextDeg = (deg % 7) + 1
            val next = auralScaleDegreeColor(nextDeg) ?: primary
            r = r * 0.70 + next.red.toDouble().pow(2.2) * 0.30
            g = g * 0.70 + next.green.toDouble().pow(2.2) * 0.30
            b = b * 0.70 + next.blue.toDouble().pow(2.2) * 0.30
        }
        if (isChromatic) {
            r = r * 0.86 + 0.14
            g = g * 0.86 + 0.14
            b = b * 0.86 + 0.14
        }
        return balanceLinearRgb(r, g, b)
    }

    private fun sampleSrgbRampToLinear(
        stops: Array<Pair<Float, FloatArray>>,
        tRaw: Float
    ): LinearRgb {
        val t = tRaw.coerceIn(0f, 1f)
        var low = stops.first()
        var high = stops.last()
        for (i in 0 until stops.lastIndex) {
            if (t >= stops[i].first && t <= stops[i + 1].first) {
                low = stops[i]
                high = stops[i + 1]
                break
            }
        }
        val span = (high.first - low.first).coerceAtLeast(1e-5f)
        val u = ((t - low.first) / span).coerceIn(0f, 1f)
        val sr = low.second[0] + (high.second[0] - low.second[0]) * u
        val sg = low.second[1] + (high.second[1] - low.second[1]) * u
        val sb = low.second[2] + (high.second[2] - low.second[2]) * u
        return balanceLinearRgb(
            sr.toDouble().pow(2.2),
            sg.toDouble().pow(2.2),
            sb.toDouble().pow(2.2)
        )
    }

    private fun balanceLinearRgb(rIn: Double, gIn: Double, bIn: Double): LinearRgb {
        val maxComp = maxOf(rIn, gIn, bIn, 1e-6)
        val r = rIn / maxComp
        val g = gIn / maxComp
        val b = bIn / maxComp
        val luma = (0.2126 * r + 0.7152 * g + 0.0722 * b).coerceAtLeast(0.16)
        val balance = (0.62 / luma).coerceIn(0.78, 1.95)
        return LinearRgb(
            r = (r * balance).toFloat().coerceAtLeast(0f),
            g = (g * balance).toFloat().coerceAtLeast(0f),
            b = (b * balance).toFloat().coerceAtLeast(0f)
        )
    }

    fun evaluateCrystalRay(
        u: Float,
        v: Float,
        stageAngleRad: Float,
        opticHalfAngleRad: Float,
        birefringence: Float,
        opticSign: Float,
        cutTiltRad: Float,
        cutAzimuthRad: Float,
        outPair: FloatArray,
        thicknessScale: Float = 1f
    ) {
        val k = CONOSCOPIC_NUMERICAL_APERTURE / CONOSCOPIC_MEAN_REFRACTIVE_INDEX
        val sxLab = u * k
        val syLab = v * k
        val szLab = sqrt(max(1f - sxLab * sxLab - syLab * syLab, 1e-4f))

        val cosSt = cos(stageAngleRad)
        val sinSt = sin(stageAngleRad)
        val s1x = sxLab * cosSt + syLab * sinSt
        val s1y = -sxLab * sinSt + syLab * cosSt
        val s1z = szLab

        val cosPhi = cos(cutAzimuthRad)
        val sinPhi = sin(cutAzimuthRad)
        val cosTilt = cos(cutTiltRad)
        val sinTilt = sin(cutTiltRad)

        val tx0 = s1x * cosPhi + s1y * sinPhi
        val ty0 = -s1x * sinPhi + s1y * cosPhi
        val tz0 = s1z

        val tx1 = tx0 * cosTilt - tz0 * sinTilt
        val ty1 = ty0
        val tz1 = tx0 * sinTilt + tz0 * cosTilt

        val sx = tx1 * cosPhi - ty1 * sinPhi
        val sy = tx1 * sinPhi + ty1 * cosPhi
        val sz = tz1

        val sinV = sin(opticHalfAngleRad)
        val cosV = cos(opticHalfAngleRad)

        val dot1 = (sx * sinV + sz * cosV).coerceIn(-1f, 1f)
        val dot2 = (-sx * sinV + sz * cosV).coerceIn(-1f, 1f)
        val sin1 = sqrt(max(0f, 1f - dot1 * dot1))
        val sin2 = sqrt(max(0f, 1f - dot2 * dot2))

        val gammaNm = opticSign * CONOSCOPIC_THICKNESS_NM * thicknessScale *
            birefringence * sin1 * sin2 / szLab

        val p1x = sinV - sx * dot1
        val p1y = -sy * dot1
        val p1z = cosV - sz * dot1
        val len1 = sqrt(p1x * p1x + p1y * p1y + p1z * p1z)

        val p2x = -sinV - sx * dot2
        val p2y = -sy * dot2
        val p2z = cosV - sz * dot2
        val len2 = sqrt(p2x * p2x + p2y * p2y + p2z * p2z)

        var slowX: Float
        var slowY: Float
        var slowZ: Float
        if (len1 < 1e-5f || len2 < 1e-5f) {
            slowX = 0f
            slowY = 1f
            slowZ = 0f
        } else {
            val u1x = p1x / len1
            val u1y = p1y / len1
            val u1z = p1z / len1
            val u2x = p2x / len2
            val u2y = p2y / len2
            val u2z = p2z / len2

            val bpx = u1x + u2x
            val bpy = u1y + u2y
            val bpz = u1z + u2z
            val lenPlus = sqrt(bpx * bpx + bpy * bpy + bpz * bpz)
            if (lenPlus > 1e-4f) {
                slowX = bpx / lenPlus
                slowY = bpy / lenPlus
                slowZ = bpz / lenPlus
            } else {
                val bmx = u1x - u2x
                val bmy = u1y - u2y
                val bmz = u1z - u2z
                val cx = sy * bmz - sz * bmy
                val cy = sz * bmx - sx * bmz
                val cz = sx * bmy - sy * bmx
                val cLen = sqrt(cx * cx + cy * cy + cz * cz)
                if (cLen > 1e-5f) {
                    slowX = cx / cLen
                    slowY = cy / cLen
                    slowZ = cz / cLen
                } else {
                    slowX = 0f
                    slowY = 1f
                    slowZ = 0f
                }
            }
        }

        val rx0 = slowX * cosPhi + slowY * sinPhi
        val ry0 = -slowX * sinPhi + slowY * cosPhi
        val rz0 = slowZ

        val rx1 = rx0 * cosTilt + rz0 * sinTilt
        val ry1 = ry0

        val r1x = rx1 * cosPhi - ry1 * sinPhi
        val r1y = rx1 * sinPhi + ry1 * cosPhi

        val labX = r1x * cosSt - r1y * sinSt
        val labY = r1x * sinSt + r1y * cosSt

        outPair[0] = gammaNm
        outPair[1] = atan2(labY, labX)
        if (outPair.size >= 3) {
            outPair[2] = max(abs(dot1), abs(dot2)) * sz / szLab
        }
    }

    /**
     * Exact unitary 2x2 SU(2) Jones transmission intensity `T in [0, 1]` through:
     * Polarizer (`polarizerAngleRad`) -> Gyrotropic Birefringent Crystal (`slowAzimuthRad`,
     * `gammaNm`, optional `opticalActivityRad`, optional melatope-masked `phaseOffsetRad`) ->
     * Optional 45-degree Compensator (`compensatorNm`) -> Analyzer (`analyzerAngleRad`).
     */
    fun jonesTransmission(
        slowAzimuthRad: Float,
        gammaNm: Float,
        compensatorNm: Float,
        freqTHz: Float,
        polarizerAngleRad: Float,
        analyzerAngleRad: Float,
        opticalActivityRad: Float = 0f,
        phaseOffsetRad: Float = 0f,
        ringFreqTHz: Float = freqTHz
    ): Float {
        val delta = phaseRetardationRad(gammaNm, ringFreqTHz) + phaseOffsetRad
        val freqRatio = freqTHz / CONOSCOPIC_REF_FREQ_THZ
        val twoRho = 2f * opticalActivityRad * freqRatio * freqRatio

        val totalDelta = sqrt(delta * delta + twoRho * twoRho)
        val halfTotal = 0.5f * totalDelta
        val cH = cos(halfTotal)
        val sincFactor = if (totalDelta > 1e-4f) {
            sin(halfTotal) / totalDelta
        } else {
            0.5f
        }
        val kDel = delta * sincFactor
        val kRho = twoRho * sincFactor

        val cosPsi = cos(slowAzimuthRad)
        val sinPsi = sin(slowAzimuthRad)
        val cosPMinusPsi = cos(polarizerAngleRad - slowAzimuthRad)
        val sinPMinusPsi = sin(polarizerAngleRad - slowAzimuthRad)

        val esRe = cosPMinusPsi * cH - sinPMinusPsi * kRho
        val esIm = cosPMinusPsi * kDel
        val efRe = sinPMinusPsi * cH + cosPMinusPsi * kRho
        val efIm = -sinPMinusPsi * kDel

        var exRe = esRe * cosPsi - efRe * sinPsi
        var exIm = esIm * cosPsi - efIm * sinPsi
        var eyRe = esRe * sinPsi + efRe * cosPsi
        var eyIm = esIm * sinPsi + efIm * cosPsi

        if (abs(compensatorNm) > 1e-3f) {
            val halfComp = 0.5f * phaseRetardationRad(compensatorNm, freqTHz)
            val cC = cos(halfComp)
            val sC = sin(halfComp)
            val invSqrt2 = 0.70710677f

            val csInRe = (exRe + eyRe) * invSqrt2
            val csInIm = (exIm + eyIm) * invSqrt2
            val cfInRe = (-exRe + eyRe) * invSqrt2
            val cfInIm = (-exIm + eyIm) * invSqrt2

            val csOutRe = csInRe * cC - csInIm * sC
            val csOutIm = csInRe * sC + csInIm * cC
            val cfOutRe = cfInRe * cC + cfInIm * sC
            val cfOutIm = -cfInRe * sC + cfInIm * cC

            exRe = (csOutRe - cfOutRe) * invSqrt2
            exIm = (csOutIm - cfOutIm) * invSqrt2
            eyRe = (csOutRe + cfOutRe) * invSqrt2
            eyIm = (csOutIm + cfOutIm) * invSqrt2
        }

        val cosA = cos(analyzerAngleRad)
        val sinA = sin(analyzerAngleRad)
        val outRe = exRe * cosA + eyRe * sinA
        val outIm = exIm * cosA + eyIm * sinA
        return (outRe * outRe + outIm * outIm).coerceIn(0f, 1f)
    }

    /** Evaluates full tone-mapped sRGB ARGB pixel matching the AGSL shader 1:1. */
    fun evaluatePixelArgb(
        u: Float,
        v: Float,
        state: ConoscopicOpticalState,
        showCrosshairs: Boolean,
        scratchRay: FloatArray
    ): Int {
        val r2 = u * u + v * v
        if (r2 > 1.0f) return 0x00000000
        val r = sqrt(r2)
        val edgeAlpha = smoothstep(1.0f, 0.978f, r)

        val cView = cos(state.viewRotationRad)
        val sView = sin(state.viewRotationRad)
        val uRot = u * cView + v * sView
        val vRot = -u * sView + v * cView

        evaluateCrystalRay(
            u = uRot,
            v = vRot,
            stageAngleRad = state.stageAngleRad,
            opticHalfAngleRad = state.opticHalfAngleRad,
            birefringence = state.birefringence,
            opticSign = state.opticSign,
            cutTiltRad = state.cutTiltRad,
            cutAzimuthRad = state.cutAzimuthRad,
            outPair = scratchRay,
            thicknessScale = state.thicknessScale
        )
        val slowAzimuth = scratchRay[1]
        val axialFactor = if (scratchRay.size >= 3) scratchRay[2] else 1f
        val effectiveRho = state.opticalActivityRad * axialFactor
        val sharpness = state.bandSharpness.coerceIn(1f, 4f)
        val sepMix = ((sharpness - 1f) / 1.8f).coerceIn(0f, 1f)

        var accAddR = 0f
        var accAddG = 0f
        var accAddB = 0f
        var accDomR = 0f
        var accDomG = 0f
        var accDomB = 0f
        var sumDomWeight = 0f
        var maxIntensity = 0f

        val lines = state.lines
        val lineCount = minOf(lines.size, CONOSCOPIC_MAX_SPECTRAL_LINES)
        val countF = lineCount.coerceAtLeast(1).toFloat()
        val hasEyeDispersion = abs(state.dispersion) > 1e-4f && state.opticHalfAngleRad > 1e-4f
        val lineRay = if (hasEyeDispersion) FloatArray(3) else scratchRay
        for (i in 0 until lineCount) {
            val line = lines[i]
            if (line.weight <= 0f) continue
            val gammaForLine = if (hasEyeDispersion) {
                val freqOffset = (line.opticalFrequencyTHz - CONOSCOPIC_REF_FREQ_THZ) / 200f
                val lineV = (state.opticHalfAngleRad * (1f + 0.16f * state.dispersion * freqOffset))
                    .coerceIn(0f, 0.72f)
                evaluateCrystalRay(
                    u = uRot,
                    v = vRot,
                    stageAngleRad = state.stageAngleRad,
                    opticHalfAngleRad = lineV,
                    birefringence = state.birefringence,
                    opticSign = state.opticSign,
                    cutTiltRad = state.cutTiltRad,
                    cutAzimuthRad = state.cutAzimuthRad,
                    outPair = lineRay,
                    thicknessScale = state.thicknessScale
                )
                lineRay[0]
            } else {
                scratchRay[0]
            }
            val melatopeMask = smoothstep(0f, 220f, abs(gammaForLine))
            val t = jonesTransmission(
                slowAzimuthRad = slowAzimuth,
                gammaNm = gammaForLine,
                compensatorNm = state.compensatorNm,
                freqTHz = line.opticalFrequencyTHz,
                polarizerAngleRad = state.polarizerAngleRad,
                analyzerAngleRad = state.analyzerAngleRad,
                opticalActivityRad = effectiveRho,
                phaseOffsetRad = line.phaseOffsetRad * melatopeMask,
                ringFreqTHz = line.ringFrequencyTHz
            )
            val contrib = t * line.weight
            accAddR += line.linearR * contrib
            accAddG += line.linearG * contrib
            accAddB += line.linearB * contrib

            val tSharp = max(t, 1e-5f).pow(sharpness)
            val dw = tSharp * line.weight
            accDomR += line.linearR * dw
            accDomG += line.linearG * dw
            accDomB += line.linearB * dw
            sumDomWeight += dw
            val peakBoost = tSharp * sqrt(line.weight * countF)
            if (peakBoost > maxIntensity) maxIntensity = peakBoost
        }

        val crispScale = if (sumDomWeight > 1e-5f) {
            (maxIntensity * 1.18f).coerceIn(0f, 1.75f) / sumDomWeight
        } else {
            0f
        }
        val crispR = accDomR * crispScale * 1.38f
        val crispG = accDomG * crispScale * 1.38f
        val crispB = accDomB * crispScale * 1.38f

        val blendedR = accAddR * 1.95f * (1f - sepMix) + crispR * sepMix
        val blendedG = accAddG * 1.95f * (1f - sepMix) + crispG * sepMix
        val blendedB = accAddB * 1.95f * (1f - sepMix) + crispB * sepMix

        val vignette = 1f - 0.12f * r2
        val env = state.overallIntensity * vignette
        var outR = toneMapAndGamma(blendedR * env)
        var outG = toneMapAndGamma(blendedG * env)
        var outB = toneMapAndGamma(blendedB * env)

        if (showCrosshairs) {
            val axisDist = minOf(abs(uRot), abs(vRot))
            val hair = (1f - smoothstep(0.003f, 0.010f, axisDist)) * 0.18f
            outR = (outR + hair).coerceAtMost(1f)
            outG = (outG + hair).coerceAtMost(1f)
            outB = (outB + hair).coerceAtMost(1f)
        }

        val aInt = (edgeAlpha * 255f + 0.5f).toInt().coerceIn(0, 255)
        val rInt = (outR * 255f + 0.5f).toInt().coerceIn(0, 255)
        val gInt = (outG * 255f + 0.5f).toInt().coerceIn(0, 255)
        val bInt = (outB * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (aInt shl 24) or (rInt shl 16) or (gInt shl 8) or bInt
    }

    private fun toneMapAndGamma(linear: Float): Float {
        val clamped = linear.coerceAtLeast(0f)
        val mapped = clamped / (1f + 0.28f * clamped)
        return mapped.coerceIn(0f, 1f).pow(1f / 2.2f)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
