package com.acquiring.android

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
 * Optical crystal plate constants calibrated for a 0.24 mm (240,000 nm) conoscopic crystal slab
 * so triads render 3-4 vivid interference rings and extended/altered chords bloom to 8-11 rings.
 */
internal const val CONOSCOPIC_THICKNESS_NM = 240_000f
internal const val CONOSCOPIC_NUMERICAL_APERTURE = 0.85f
internal const val CONOSCOPIC_MEAN_REFRACTIVE_INDEX = 1.55f

/** Reference optical frequency (550 THz ~ 545 nm green) for Cauchy & Biot dispersion scaling. */
internal const val CONOSCOPIC_REF_FREQ_THZ = 550.0f

/** Exact 2^40 octave transposition window for visible light (395..790 THz -> ~759..380 nm). */
internal const val CONOSCOPIC_OCTAVE_MIN_THZ = 395.0f
internal const val CONOSCOPIC_OCTAVE_MAX_THZ = 790.0f

/** Full-register frequency mapping range (MIDI C2=36 .. C6=84 -> 420..720 THz). */
internal const val CONOSCOPIC_REGISTER_MIN_MIDI = 36f
internal const val CONOSCOPIC_REGISTER_MAX_MIDI = 84f
internal const val CONOSCOPIC_REGISTER_MIN_THZ = 420.0f
internal const val CONOSCOPIC_REGISTER_MAX_THZ = 720.0f

/**
 * Just Intonation consonance LCM(numerator, denominator) indexed by semitones above tonic (0..11):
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
    FULL_WAVE_GYPSUM("λ", 530f),
    QUARTER_WAVE_MICA("λ/4", 137.5f)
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
        description = "Just Intonation LCM (1 cool → 1440 hot)",
        previewSwatches = listOf(0xFFECFCFFL, 0xFF2CA8FFL, 0xFF47EB74L, 0xFFFF9E1BL, 0xFFFF008EL)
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

internal data class ConoscopicSpectralLine(
    val midiNote: Int,
    val pitchLabel: String,
    val opticalFrequencyTHz: Float,
    val wavelengthNm: Float,
    val weight: Float,
    val linearR: Float,
    val linearG: Float,
    val linearB: Float,
    val isMelody: Boolean = false,
    val consonanceLcm: Int? = null
)

internal data class ConoscopicOpticalState(
    val stageAngleRad: Float = 0f,
    val opticHalfAngleRad: Float = 0f,
    val birefringence: Float = 0.024f,
    val opticSign: Float = 1f,
    val cutTiltRad: Float = 0f,
    val cutAzimuthRad: Float = 0f,
    val polarizerAngleRad: Float = 0f,
    val analyzerAngleRad: Float = (PI / 2.0).toFloat(),
    val compensatorNm: Float = 0f,
    /**
     * Axial optical activity (gyrotropy) rotation angle `rho` in radians at 550 THz.
     * Nonzero values twist the dark cross into authentic quartz-like Airy spirals and
     * illuminate the melatope bull's-eye via exact SU(2) elliptical birefringence.
     */
    val opticalActivityRad: Float = 0f,
    /** Cauchy birefringence dispersion strength (fanned prismatic rainbow edges across rings). */
    val dispersion: Float = 0.14f,
    /** Live radial breathing scale on crystal thickness `d` (expands/contracts isochromes). */
    val thicknessScale: Float = 1f,
    val overallIntensity: Float = 1f,
    val lines: List<ConoscopicSpectralLine> = emptyList()
)

internal data class LinearRgb(val r: Float, val g: Float, val b: Float)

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

    // Perceptual cool-consonant (t=0, LCM=1) -> hot-dissonant (t=1, LCM=1440) sRGB stops
    private val CONSONANCE_STOPS = arrayOf(
        0.000f to floatArrayOf(0.925f, 0.988f, 1.000f), // Unison (1): Ice-White / Pearl Cyan
        0.246f to floatArrayOf(0.173f, 0.659f, 1.000f), // P5 (6): Glacial Sapphire
        0.342f to floatArrayOf(0.098f, 0.875f, 0.816f), // P4 (12): Cerulean-Teal
        0.412f to floatArrayOf(0.278f, 0.922f, 0.455f), // M3 (20): Luminous Emerald
        0.507f to floatArrayOf(0.847f, 0.878f, 0.196f), // m6 (40): Warm Chartreuse-Gold
        0.588f to floatArrayOf(1.000f, 0.620f, 0.106f), // M2 (72): Glowing Marigold
        0.658f to floatArrayOf(1.000f, 0.365f, 0.094f), // M7 (120): Fiery Tangerine
        0.754f to floatArrayOf(1.000f, 0.110f, 0.235f), // m2 (240): Incandescent Scarlet
        1.000f to floatArrayOf(1.000f, 0.000f, 0.557f)  // Tritone (1440): Electric Crimson-Magenta
    )

    // OLED biophotonic jewel stops across normalized optical frequency [0, 1]
    private val AURORA_STOPS = arrayOf(
        0.00f to floatArrayOf(0.878f, 0.094f, 0.376f), // Deep Crimson-Rose
        0.28f to floatArrayOf(0.714f, 0.157f, 1.000f), // Electric Magenta-Violet
        0.55f to floatArrayOf(0.243f, 0.345f, 1.000f), // Royal Indigo-Blue
        0.78f to floatArrayOf(0.078f, 0.878f, 1.000f), // Electric Cyan
        1.00f to floatArrayOf(0.267f, 1.000f, 0.729f)  // Luminous Mint
    )

    fun midiToAcousticFrequencyHz(midiNote: Double): Double =
        440.0 * 2.0.pow((midiNote - 69.0) / 12.0)

    /** Returns the Just Intonation LCM(numerator, denominator) for [semitonesFromTonic] mod 12. */
    fun justIntonationLcm(semitonesFromTonic: Int): Int =
        JUST_INTONATION_LCM_BY_SEMITONE[Math.floorMod(semitonesFromTonic, 12)]

    /** Normalized logarithmic Tenney consonance distance `ln(LCM) / ln(1440)` in `[0, 1]`. */
    fun consonanceNormalized(lcm: Int): Float =
        (ln(lcm.coerceAtLeast(1).toDouble()) / LN_MAX_LCM).toFloat().coerceIn(0f, 1f)

    /**
     * Maps a MIDI pitch to an optical frequency in THz.
     *
     * - [ConoscopicFrequencyMode.OCTAVE_FOLDED]: transposes the acoustic frequency by an exact
     *   power of two (`2^k`) into `[395, 790) THz` (`~759..380 nm`), so `A4 = 440 Hz` maps to
     *   `440 * 2^40 = 483.785 THz` (`619.7 nm`) and exact harmonic intervals preserve their
     *   frequency ratios inside the visible octave.
     * - [ConoscopicFrequencyMode.REGISTER_MAPPED]: maps MIDI `36..84` (`C2..C6`) log-uniformly
     *   across `420..720 THz` so bass notes carry red long-wavelength fringes and treble notes
     *   carry blue-violet short-wavelength fringes.
     */
    fun midiToOpticalFrequencyTHz(
        midiNote: Int,
        mode: ConoscopicFrequencyMode
    ): Float {
        return when (mode) {
            ConoscopicFrequencyMode.OCTAVE_FOLDED -> {
                var freqTHz = midiToAcousticFrequencyHz(midiNote.toDouble()) * 1.099511627776 // Hz * 2^40 / 1e12
                while (freqTHz < CONOSCOPIC_OCTAVE_MIN_THZ) freqTHz *= 2.0
                while (freqTHz >= CONOSCOPIC_OCTAVE_MAX_THZ) freqTHz *= 0.5
                freqTHz.toFloat()
            }

            ConoscopicFrequencyMode.REGISTER_MAPPED -> {
                val t = ((midiNote.toFloat() - CONOSCOPIC_REGISTER_MIN_MIDI) /
                    (CONOSCOPIC_REGISTER_MAX_MIDI - CONOSCOPIC_REGISTER_MIN_MIDI))
                    .coerceIn(0f, 1f)
                val logRatio = ln((CONOSCOPIC_REGISTER_MAX_THZ / CONOSCOPIC_REGISTER_MIN_THZ).toDouble())
                (CONOSCOPIC_REGISTER_MIN_THZ * exp(t * logRatio)).toFloat()
            }
        }
    }

    fun opticalFrequencyToWavelengthNm(freqTHz: Float): Float =
        SPEED_OF_LIGHT_NM_THZ / freqTHz.coerceAtLeast(1f)

    fun phaseRetardationRad(retardationNm: Float, freqTHz: Float): Float =
        (2.0 * PI * retardationNm.toDouble() * freqTHz.toDouble() / SPEED_OF_LIGHT_NM_THZ.toDouble()).toFloat()

    fun pitchClassLabel(midiNote: Int): String =
        PITCH_CLASS_NAMES[Math.floorMod(midiNote, 12)]

    /**
     * Converts a monochromatic optical wavelength in nm to a perceptually luminance-balanced
     * linear sRGB color using the Wyman-Sloan-Shirley (2013) analytic fit to the CIE 1931 2-deg
     * color matching functions.
     */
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

        // CIE XYZ -> linear sRGB (D65)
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
     * Maps a tonic-relative semitone offset (`0..11`) to a luminance-balanced linear sRGB color
     * along the logarithmic Just Intonation LCM consonance ramp (`1` ice-white -> `1440` crimson-magenta).
     */
    fun consonanceColorForSemitones(semitonesFromTonic: Int): LinearRgb {
        val lcm = justIntonationLcm(semitonesFromTonic)
        val t = consonanceNormalized(lcm)
        return sampleSrgbRampToLinear(CONSONANCE_STOPS, t)
    }

    fun colorForSpectralLine(
        freqTHz: Float,
        wavelengthNm: Float,
        semitonesFromTonic: Int,
        scaleDegreeNum: Int,
        isChromatic: Boolean,
        scheme: ConoscopicColorScheme
    ): LinearRgb = when (scheme) {
        ConoscopicColorScheme.SPECTRUM,
        ConoscopicColorScheme.MICHEL_LEVY -> wavelengthNmToLinearRgb(wavelengthNm)

        ConoscopicColorScheme.CONSONANCE -> consonanceColorForSemitones(semitonesFromTonic)

        ConoscopicColorScheme.SACRED_DEGREE -> sacredDegreeLinearRgb(scaleDegreeNum, isChromatic)

        ConoscopicColorScheme.AURORA -> {
            val t = ((freqTHz - CONOSCOPIC_OCTAVE_MIN_THZ) /
                (CONOSCOPIC_OCTAVE_MAX_THZ - CONOSCOPIC_OCTAVE_MIN_THZ)).coerceIn(0f, 1f)
            sampleSrgbRampToLinear(AURORA_STOPS, t)
        }

        ConoscopicColorScheme.SODIUM -> {
            // Classic 589 nm sodium-D warm amber-gold; subtle tonal warmth shift across frequency
            val t = ((freqTHz - CONOSCOPIC_OCTAVE_MIN_THZ) /
                (CONOSCOPIC_OCTAVE_MAX_THZ - CONOSCOPIC_OCTAVE_MIN_THZ)).coerceIn(0f, 1f)
            balanceLinearRgb(
                rIn = 1.0,
                gIn = 0.56 + 0.16 * t,
                bIn = 0.04 + 0.07 * t
            )
        }
    }

    /**
     * Builds an 8-band broadband D65 white-light continuum (`435..666 nm`) dynamically sculpted by
     * the sounding musical optical frequencies in [anchorLines], producing authentic Michel-Levy
     * mineral interference rainbows that shift in warmth and brilliance with the playing harmony.
     */
    fun buildMichelLevyContinuum(anchorLines: List<ConoscopicSpectralLine>): List<ConoscopicSpectralLine> {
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
            val w = MICHEL_LEVY_D65_WEIGHTS[i] * (0.44f + 0.85f * resonance)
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
        semitonesFromTonic: Int = 0,
        scaleDegreeNum: Int = 1,
        isChromatic: Boolean = false
    ): ConoscopicSpectralLine {
        val freq = midiToOpticalFrequencyTHz(midiNote, mode)
        val wl = opticalFrequencyToWavelengthNm(freq)
        val rgb = colorForSpectralLine(
            freqTHz = freq,
            wavelengthNm = wl,
            semitonesFromTonic = semitonesFromTonic,
            scaleDegreeNum = scaleDegreeNum,
            isChromatic = isChromatic,
            scheme = scheme
        )
        val lcm = if (scheme == ConoscopicColorScheme.CONSONANCE) {
            justIntonationLcm(semitonesFromTonic)
        } else {
            null
        }
        return ConoscopicSpectralLine(
            midiNote = midiNote,
            pitchLabel = pitchClassLabel(midiNote),
            opticalFrequencyTHz = freq,
            wavelengthNm = wl,
            weight = weight,
            linearR = rgb.r,
            linearG = rgb.g,
            linearB = rgb.b,
            isMelody = isMelody,
            consonanceLcm = lcm
        )
    }

    private fun sacredDegreeLinearRgb(scaleDegreeNum: Int, isChromatic: Boolean): LinearRgb {
        val deg = scaleDegreeNum.coerceIn(1, 7)
        val primary = auralScaleDegreeColor(deg) ?: androidx.compose.ui.graphics.Color.White
        var r = primary.red.toDouble().pow(2.2)
        var g = primary.green.toDouble().pow(2.2)
        var b = primary.blue.toDouble().pow(2.2)
        if (isChromatic) {
            // Subtle pearlescent blend with next scale degree to distinguish altered tones
            val next = auralScaleDegreeColor((deg % 7) + 1) ?: primary
            r = r * 0.68 + next.red.toDouble().pow(2.2) * 0.24 + 0.08
            g = g * 0.68 + next.green.toDouble().pow(2.2) * 0.24 + 0.08
            b = b * 0.68 + next.blue.toDouble().pow(2.2) * 0.24 + 0.08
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

    /**
     * Evaluates optical path retardation (nm) and lab-frame slow-axis azimuth (rad) at normalized
     * pupil coordinates `(u, v)` (`u^2 + v^2 <= 1`) using Abbe-sine + Snell refraction, Bertin's
     * biaxial relation, and the Biot-Fresnel construction.
     *
     * Writes `[retardationNm, slowAzimuthRad, axialCosine]` (if `outPair.size >= 3`, otherwise
     * `[retardationNm, slowAzimuthRad]`) into [outPair] to allow zero-allocation inner loops.
     */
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

        // 1. Undo stage rotation R_z(-stageAngle)
        val cosSt = cos(stageAngleRad)
        val sinSt = sin(stageAngleRad)
        val s1x = sxLab * cosSt + syLab * sinSt
        val s1y = -sxLab * sinSt + syLab * cosSt
        val s1z = szLab

        // 2. Apply crystal cut tilt: R_z(phi) * R_y(-theta) * R_z(-phi) * s1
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

        // 3. Optic axes in crystal XZ plane: a1 = (+sinV, 0, cosV), a2 = (-sinV, 0, cosV)
        val sinV = sin(opticHalfAngleRad)
        val cosV = cos(opticHalfAngleRad)

        val dot1 = (sx * sinV + sz * cosV).coerceIn(-1f, 1f)
        val dot2 = (-sx * sinV + sz * cosV).coerceIn(-1f, 1f)
        val sin1 = sqrt(max(0f, 1f - dot1 * dot1))
        val sin2 = sqrt(max(0f, 1f - dot2 * dot2))

        val gammaNm = opticSign * CONOSCOPIC_THICKNESS_NM * thicknessScale *
            birefringence * sin1 * sin2 / szLab

        // 4. Biot-Fresnel slow vibration vector in crystal frame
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

        // 5. Transform slow vector back to lab frame: R_z(stage) * R_cut_inv * slowXtal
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
     * `gammaNm`, optional `opticalActivityRad`) -> Optional 45-degree Compensator
     * (`compensatorNm`) -> Analyzer (`analyzerAngleRad`).
     */
    fun jonesTransmission(
        slowAzimuthRad: Float,
        gammaNm: Float,
        compensatorNm: Float,
        freqTHz: Float,
        polarizerAngleRad: Float,
        analyzerAngleRad: Float,
        opticalActivityRad: Float = 0f
    ): Float {
        val delta = phaseRetardationRad(gammaNm, freqTHz)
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

    /** Evaluates full tone-mapped sRGB ARGB pixel for software rendering and JVM verification. */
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

        evaluateCrystalRay(
            u = u,
            v = v,
            stageAngleRad = state.stageAngleRad,
            opticHalfAngleRad = state.opticHalfAngleRad,
            birefringence = state.birefringence,
            opticSign = state.opticSign,
            cutTiltRad = state.cutTiltRad,
            cutAzimuthRad = state.cutAzimuthRad,
            outPair = scratchRay,
            thicknessScale = state.thicknessScale
        )
        val baseGammaNm = scratchRay[0]
        val slowAzimuth = scratchRay[1]
        val axialFactor = if (scratchRay.size >= 3) scratchRay[2] else 1f
        val effectiveRho = state.opticalActivityRad * axialFactor

        var accR = 0f
        var accG = 0f
        var accB = 0f
        val lines = state.lines
        val lineCount = minOf(lines.size, CONOSCOPIC_MAX_SPECTRAL_LINES)
        for (i in 0 until lineCount) {
            val line = lines[i]
            if (line.weight <= 0f) continue
            val dispFactor = 1f + state.dispersion * (line.opticalFrequencyTHz - CONOSCOPIC_REF_FREQ_THZ) / 220f
            val gammaForLine = baseGammaNm * dispFactor
            val t = jonesTransmission(
                slowAzimuthRad = slowAzimuth,
                gammaNm = gammaForLine,
                compensatorNm = state.compensatorNm,
                freqTHz = line.opticalFrequencyTHz,
                polarizerAngleRad = state.polarizerAngleRad,
                analyzerAngleRad = state.analyzerAngleRad,
                opticalActivityRad = effectiveRho
            )
            val contrib = t * line.weight
            accR += line.linearR * contrib
            accG += line.linearG * contrib
            accB += line.linearB * contrib
        }

        val vignette = 1f - 0.12f * r2
        val gain = 1.95f * state.overallIntensity * vignette
        var outR = toneMapAndGamma(accR * gain)
        var outG = toneMapAndGamma(accG * gain)
        var outB = toneMapAndGamma(accB * gain)

        if (showCrosshairs) {
            val axisDist = minOf(abs(u), abs(v))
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
