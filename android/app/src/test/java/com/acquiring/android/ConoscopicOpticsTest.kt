package com.acquiring.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ConoscopicOpticsTest {

    @Test
    fun octaveFoldedFrequencyPreservesExactTonicAnchoredMusicalToOpticalRatios() {
        // Tonic (semitonesFromTonic = 0) anchors at 405 THz (~740 nm ruby red)
        val tonic = ConoscopicOptics.midiToOpticalFrequencyTHz(
            midiNote = 60,
            mode = ConoscopicFrequencyMode.OCTAVE_FOLDED,
            semitonesFromTonic = 0
        )
        assertEquals(CONOSCOPIC_TONIC_ANCHOR_THZ, tonic, 0.05f)

        // Octaves of the same scale degree fold to the exact same optical frequency
        val a3 = ConoscopicOptics.midiToOpticalFrequencyTHz(57, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = 9)
        val a4 = ConoscopicOptics.midiToOpticalFrequencyTHz(69, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = 9)
        val a5 = ConoscopicOptics.midiToOpticalFrequencyTHz(81, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = 9)
        assertEquals(a4, a3, 0.01f)
        assertEquals(a4, a5, 0.01f)

        // Every semitone 0..11 lands cleanly inside the visible octave [395, 790) THz
        for (semi in 0..11) {
            val freq = ConoscopicOptics.midiToOpticalFrequencyTHz(60 + semi, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = semi)
            assertTrue("Expected $freq inside [395, 790)", freq >= 395f && freq < 790f)
            val wl = ConoscopicOptics.opticalFrequencyToWavelengthNm(freq)
            assertTrue("Expected wavelength $wl inside visible range", wl in 380f..760f)
        }

        // Exact equal-temperament fifth (2^(7/12) = 1.4983) and fourth (2^(5/12) = 1.3348) ratios
        val fifth = ConoscopicOptics.midiToOpticalFrequencyTHz(67, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = 7)
        val fourth = ConoscopicOptics.midiToOpticalFrequencyTHz(65, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = 5)
        assertEquals(1.4983f, fifth / tonic, 0.002f)
        assertEquals(1.3348f, fourth / tonic, 0.002f)
    }

    @Test
    fun registerMappedFrequencyIncreasesMonotonicallyFromBassToTreble() {
        var prev = 0f
        for (midi in 36..84) {
            val freq = ConoscopicOptics.midiToOpticalFrequencyTHz(midi, ConoscopicFrequencyMode.REGISTER_MAPPED)
            assertTrue("Expected monotonic increase at MIDI $midi ($freq > $prev)", freq > prev)
            prev = freq
        }
        assertEquals(
            CONOSCOPIC_REGISTER_MIN_THZ,
            ConoscopicOptics.midiToOpticalFrequencyTHz(36, ConoscopicFrequencyMode.REGISTER_MAPPED),
            0.05f
        )
        assertEquals(
            CONOSCOPIC_REGISTER_MAX_THZ,
            ConoscopicOptics.midiToOpticalFrequencyTHz(84, ConoscopicFrequencyMode.REGISTER_MAPPED),
            0.05f
        )
    }

    @Test
    fun phaseRetardationScalesLinearlyWithOpticalFrequency() {
        val gammaNm = 550f
        val d1 = ConoscopicOptics.phaseRetardationRad(gammaNm, 400f)
        val d2 = ConoscopicOptics.phaseRetardationRad(gammaNm, 800f)
        assertEquals(2.0 * d1, d2.toDouble(), 1e-4)
    }

    @Test
    fun wavelengthColorConversionProducesFiniteBalancedRgbAcrossVisibleSpectrum() {
        for (wl in listOf(395f, 440f, 485f, 535f, 585f, 640f, 710f)) {
            val rgb = ConoscopicOptics.wavelengthNmToLinearRgb(wl)
            assertTrue(rgb.r.isFinite() && rgb.g.isFinite() && rgb.b.isFinite())
            assertTrue(rgb.r >= 0f && rgb.g >= 0f && rgb.b >= 0f)
            assertTrue("Spectral line at $wl nm should be visibly luminous", maxOf(rgb.r, rgb.g, rgb.b) > 0.4f)
        }
        // Red dominates at 670 nm; green at 535 nm; blue at 450 nm
        val red = ConoscopicOptics.wavelengthNmToLinearRgb(670f)
        val green = ConoscopicOptics.wavelengthNmToLinearRgb(535f)
        val blue = ConoscopicOptics.wavelengthNmToLinearRgb(450f)
        assertTrue(red.r > red.g && red.r > red.b)
        assertTrue(green.g > green.r && green.g > green.b)
        assertTrue(blue.b > blue.r && blue.b > blue.g)
    }

    @Test
    fun uniaxialCrossedPolarsProduceZeroRetardationAtCenterAndDarkMalteseCrossOnAxes() {
        val ray = FloatArray(2)
        // Center melatope (0, 0) has zero retardation
        ConoscopicOptics.evaluateCrystalRay(
            u = 0f, v = 0f,
            stageAngleRad = 0f, opticHalfAngleRad = 0f,
            birefringence = 0.04f, opticSign = 1f,
            cutTiltRad = 0f, cutAzimuthRad = 0f,
            outPair = ray
        )
        assertEquals(0f, ray[0], 1e-4f)

        // Along X and Y axes (polarizer 0 deg, analyzer 90 deg), transmission is 0 (Maltese cross)
        val halfPi = (PI / 2.0).toFloat()
        for (coord in listOf(0.5f to 0f, -0.5f to 0f, 0f to 0.5f, 0f to -0.5f)) {
            ConoscopicOptics.evaluateCrystalRay(
                u = coord.first, v = coord.second,
                stageAngleRad = 0f, opticHalfAngleRad = 0f,
                birefringence = 0.04f, opticSign = 1f,
                cutTiltRad = 0f, cutAzimuthRad = 0f,
                outPair = ray
            )
            val t = ConoscopicOptics.jonesTransmission(
                slowAzimuthRad = ray[1],
                gammaNm = ray[0],
                compensatorNm = 0f,
                freqTHz = 550f,
                polarizerAngleRad = 0f,
                analyzerAngleRad = halfPi
            )
            assertEquals("Axis point $coord should be dark isogyre", 0f, t, 1e-4f)
        }

        // At 45 deg diagonal with nonzero retardation, transmission is bright
        ConoscopicOptics.evaluateCrystalRay(
            u = 0.45f, v = 0.45f,
            stageAngleRad = 0f, opticHalfAngleRad = 0f,
            birefringence = 0.04f, opticSign = 1f,
            cutTiltRad = 0f, cutAzimuthRad = 0f,
            outPair = ray
        )
        assertTrue("Diagonal ray should have positive retardation", ray[0] > 50f)
        val tDiag = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = ray[1],
            gammaNm = ray[0],
            compensatorNm = 0f,
            freqTHz = 550f,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi
        )
        assertTrue("Diagonal quadrant should transmit light", tDiag > 0.05f)
    }

    @Test
    fun biaxialCrystalCreatesTwoSymmetricMelatopesAtExpectedPupilCoordinates() {
        val vDeg = 18.0
        val vRad = Math.toRadians(vDeg).toFloat()
        // Expected melatope pupil coordinate: u = ± sin(V) * nAvg / NA
        val expectedU = (sin(vRad) * CONOSCOPIC_MEAN_REFRACTIVE_INDEX / CONOSCOPIC_NUMERICAL_APERTURE)
        assertTrue("Melatope must sit inside unit pupil", expectedU in 0.2f..0.95f)

        val ray = FloatArray(2)
        ConoscopicOptics.evaluateCrystalRay(
            u = expectedU, v = 0f,
            stageAngleRad = 0f, opticHalfAngleRad = vRad,
            birefringence = 0.045f, opticSign = 1f,
            cutTiltRad = 0f, cutAzimuthRad = 0f,
            outPair = ray
        )
        assertEquals("Right melatope must have zero retardation", 0f, ray[0], 1e-2f)

        ConoscopicOptics.evaluateCrystalRay(
            u = -expectedU, v = 0f,
            stageAngleRad = 0f, opticHalfAngleRad = vRad,
            birefringence = 0.045f, opticSign = 1f,
            cutTiltRad = 0f, cutAzimuthRad = 0f,
            outPair = ray
        )
        assertEquals("Left melatope must have zero retardation", 0f, ray[0], 1e-2f)

        // Midpoint (0, 0) between melatopes has nonzero retardation for biaxial crystal
        ConoscopicOptics.evaluateCrystalRay(
            u = 0f, v = 0f,
            stageAngleRad = 0f, opticHalfAngleRad = vRad,
            birefringence = 0.045f, opticSign = 1f,
            cutTiltRad = 0f, cutAzimuthRad = 0f,
            outPair = ray
        )
        assertTrue("Center between melatopes must have nonzero retardation", ray[0] > 50f)
    }

    @Test
    fun gypsumCompensatorSwapsAdditiveAndSubtractiveQuadrantsWhenOpticSignFlips() {
        val halfPi = (PI / 2.0).toFloat()
        val freq = 550f // ~545 nm green
        val gamma = 140f // ~1/4 wave crystal retardation

        // NE quadrant (+45 deg slow axis parallel to gypsum slow axis):
        val tNePos = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = (PI / 4.0).toFloat(),
            gammaNm = +gamma,
            compensatorNm = 530f,
            freqTHz = freq,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi
        )
        val tNwPos = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = (-PI / 4.0).toFloat(),
            gammaNm = +gamma,
            compensatorNm = 530f,
            freqTHz = freq,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi
        )
        val tNeNeg = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = (PI / 4.0).toFloat(),
            gammaNm = -gamma,
            compensatorNm = 530f,
            freqTHz = freq,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi
        )
        val tNwNeg = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = (-PI / 4.0).toFloat(),
            gammaNm = -gamma,
            compensatorNm = 530f,
            freqTHz = freq,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi
        )

        // Flipping optic sign swaps NE <-> NW identically
        assertEquals(tNePos, tNwNeg, 1e-4f)
        assertEquals(tNwPos, tNeNeg, 1e-4f)
        assertTrue("Additive and subtractive quadrants must differ visibly", abs(tNePos - tNwPos) > 0.05f)
    }

    @Test
    fun crossedAndParallelPolarsWithoutCompensatorConserveTotalIntensity() {
        val halfPi = (PI / 2.0).toFloat()
        val tCrossed = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = 0.62f,
            gammaNm = 410f,
            compensatorNm = 0f,
            freqTHz = 575f,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi
        )
        val tParallel = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = 0.62f,
            gammaNm = 410f,
            compensatorNm = 0f,
            freqTHz = 575f,
            polarizerAngleRad = 0f,
            analyzerAngleRad = 0f
        )
        assertEquals(1f, tCrossed + tParallel, 1e-4f)
    }

    @Test
    fun crystalSlabProducesMultipleFullRetardationOrdersAcrossPupil() {
        val ray = FloatArray(3)
        ConoscopicOptics.evaluateCrystalRay(
            u = 0.95f, v = 0f,
            stageAngleRad = 0f, opticHalfAngleRad = 0f,
            birefringence = 0.024f, opticSign = 1f,
            cutTiltRad = 0f, cutAzimuthRad = 0f,
            outPair = ray
        )
        // 0.24 mm slab at rim must span > 3 full wavelengths (> 1650 nm) for vivid concentric rings
        assertTrue("Expected multi-order retardation > 1650 nm, got ${ray[0]}", ray[0] > 1650f)
    }

    @Test
    fun su2GyrotropyIlluminatesMelatopeBullseyeConservesEnergyAndFlipsSpiralChirality() {
        val halfPi = (PI / 2.0).toFloat()
        val rho = 0.65f

        // At melatope (gamma == 0), exact SU(2) rotation transmits sin^2(rho) at reference 550 THz
        val tCenter = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = 0f,
            gammaNm = 0f,
            compensatorNm = 0f,
            freqTHz = CONOSCOPIC_REF_FREQ_THZ,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi,
            opticalActivityRad = rho
        )
        assertEquals(sin(rho) * sin(rho), tCenter, 1e-4f)

        // Unitarity holds with nonzero linear retardation AND nonzero optical activity
        val tCrossed = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = 0.42f,
            gammaNm = 620f,
            compensatorNm = 0f,
            freqTHz = 610f,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi,
            opticalActivityRad = rho
        )
        val tParallel = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = 0.42f,
            gammaNm = 620f,
            compensatorNm = 0f,
            freqTHz = 610f,
            polarizerAngleRad = 0f,
            analyzerAngleRad = 0f,
            opticalActivityRad = rho
        )
        assertEquals(1f, tCrossed + tParallel, 1e-4f)

        // Flipping +rho <-> -rho mirrors the Airy spiral across psi -> -psi
        val tPos = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = 0.35f,
            gammaNm = 220f,
            compensatorNm = 0f,
            freqTHz = 550f,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi,
            opticalActivityRad = +rho
        )
        val tNegMirror = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = -0.35f,
            gammaNm = 220f,
            compensatorNm = 0f,
            freqTHz = 550f,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi,
            opticalActivityRad = -rho
        )
        assertEquals(tPos, tNegMirror, 1e-4f)
    }

    @Test
    fun justIntonationLcmTableAndConsonanceColorRampMatchSpecification() {
        val expected = mapOf(
            0 to 1,     // Unison 1/1
            7 to 6,     // Perfect 5th 3/2
            5 to 12,    // Perfect 4th 4/3
            9 to 15,    // Major 6th 5/3
            4 to 20,    // Major 3rd 5/4
            3 to 30,    // minor 3rd 6/5
            8 to 40,    // minor 6th 8/5
            10 to 45,   // minor 7th 9/5
            2 to 72,    // Major 2nd 9/8
            11 to 120,  // Major 7th 15/8
            1 to 240,   // minor 2nd 16/15
            6 to 1440   // tritone 45/32
        )
        expected.forEach { (semi, lcm) ->
            assertEquals("LCM mismatch at $semi semitones", lcm, ConoscopicOptics.justIntonationLcm(semi))
        }
        assertEquals(0f, ConoscopicOptics.consonanceNormalized(1), 1e-5f)
        assertEquals(1f, ConoscopicOptics.consonanceNormalized(1440), 1e-5f)
        assertTrue(ConoscopicOptics.consonanceNormalized(6) < ConoscopicOptics.consonanceNormalized(20))
        assertTrue(ConoscopicOptics.consonanceNormalized(20) < ConoscopicOptics.consonanceNormalized(120))
        assertTrue(ConoscopicOptics.consonanceNormalized(120) < ConoscopicOptics.consonanceNormalized(1440))

        // Warm consonant -> seafoam/cyan -> cold blue dissonant progression
        val unison = ConoscopicOptics.consonanceColorForSemitones(0)
        val fifth = ConoscopicOptics.consonanceColorForSemitones(7)
        val fourth = ConoscopicOptics.consonanceColorForSemitones(5)
        val majThird = ConoscopicOptics.consonanceColorForSemitones(4)
        val majSeventh = ConoscopicOptics.consonanceColorForSemitones(11)
        val minSecond = ConoscopicOptics.consonanceColorForSemitones(1)
        val tritone = ConoscopicOptics.consonanceColorForSemitones(6)

        assertEquals(unison, ConoscopicOptics.consonanceColorForNormalized(0f))
        assertEquals(tritone, ConoscopicOptics.consonanceColorForNormalized(1f))

        assertTrue("Unison should be warm ember red-orange", unison.r > unison.g && unison.r > unison.b * 3f)
        assertTrue("Perfect 5th should be molten warm orange", fifth.r > fifth.g && fifth.r > fifth.b * 2f)
        assertTrue("Perfect 4th should be warm honey gold", fourth.r > fourth.b * 2f && fourth.g > fourth.b)
        assertTrue("Major 3rd should be warm champagne-yellow", majThird.r > majThird.b && majThird.g > majThird.b)
        assertTrue("Major 7th should be vivid cobalt blue", majSeventh.b > majSeventh.r && majSeventh.b > majSeventh.g)
        assertTrue("minor 2nd should be deep electric royal blue", minSecond.b > minSecond.r && minSecond.b > minSecond.g)
        assertTrue("Tritone should be frigid sapphire-indigo blue", tritone.b > tritone.r && tritone.b > tritone.g)
    }

    @Test
    fun crispDiscreteBandSeparationPreservesDarkMelatopeAndAvoidsWhiteWash() {
        val red = ConoscopicOptics.colorForSpectralLine(550f, 545f, 0, 1, false, ConoscopicColorScheme.SACRED_DEGREE)
        val yellow = ConoscopicOptics.colorForSpectralLine(550f, 545f, 4, 3, false, ConoscopicColorScheme.SACRED_DEGREE)
        val blue = ConoscopicOptics.colorForSpectralLine(550f, 545f, 7, 5, false, ConoscopicColorScheme.SACRED_DEGREE)

        fun buildLines(stagger: Boolean): List<ConoscopicSpectralLine> {
            val step = if (stagger) (PI / 3.0).toFloat() else 0f
            return listOf(
                ConoscopicSpectralLine(60, "C", "1̂", 575f, 521f, 0.34f, red.r, red.g, red.b, phaseOffsetRad = 0f * step),
                ConoscopicSpectralLine(64, "E", "3̂", 575f, 521f, 0.33f, yellow.r, yellow.g, yellow.b, phaseOffsetRad = 1f * step),
                ConoscopicSpectralLine(67, "G", "5̂", 575f, 521f, 0.33f, blue.r, blue.g, blue.b, phaseOffsetRad = 2f * step)
            )
        }

        val crispState = ConoscopicOpticalState(
            stageAngleRad = 0f,
            opticHalfAngleRad = 0f,
            birefringence = 0.036f,
            opticSign = 1f,
            bandSharpness = CONOSCOPIC_CRISP_BAND_SHARPNESS,
            lines = buildLines(stagger = true)
        )
        val blendState = crispState.copy(
            bandSharpness = CONOSCOPIC_BLEND_BAND_SHARPNESS,
            lines = buildLines(stagger = false)
        )

        val scratch = FloatArray(3)
        // Center melatope (0, 0) where Gamma == 0 must stay identically dark regardless of phase stagger
        val centerCrisp = ConoscopicOptics.evaluatePixelArgb(0f, 0f, crispState, showCrosshairs = false, scratchRay = scratch)
        val centerBlend = ConoscopicOptics.evaluatePixelArgb(0f, 0f, blendState, showCrosshairs = false, scratchRay = scratch)
        assertEquals("Melatope center at Gamma=0 must stay unaffected by phase stagger", centerBlend, centerCrisp)

        // Scan diagonal across interference rings: Crisp mode yields distinct red, yellow, and blue ribbons
        var sawRedDominant = false
        var sawYellowDominant = false
        var sawBlueDominant = false
        var crispChromaSum = 0.0
        var blendChromaSum = 0.0
        var samples = 0
        for (i in 20..85) {
            val coord = (i / 100f) * 0.7071f
            val cPix = ConoscopicOptics.evaluatePixelArgb(coord, coord, crispState, showCrosshairs = false, scratchRay = scratch)
            val bPix = ConoscopicOptics.evaluatePixelArgb(coord, coord, blendState, showCrosshairs = false, scratchRay = scratch)
            val cr = (cPix shr 16) and 0xFF
            val cg = (cPix shr 8) and 0xFF
            val cb = cPix and 0xFF
            val br = (bPix shr 16) and 0xFF
            val bg = (bPix shr 8) and 0xFF
            val bb = bPix and 0xFF
            val cMax = maxOf(cr, cg, cb)
            val cMin = minOf(cr, cg, cb)
            val bMax = maxOf(br, bg, bb)
            val bMin = minOf(br, bg, bb)
            if (cMax > 70) {
                crispChromaSum += (cMax - cMin).toDouble() / cMax.toDouble()
                blendChromaSum += if (bMax > 0) (bMax - bMin).toDouble() / bMax.toDouble() else 0.0
                samples++
                if (cr > cg + 45 && cr > cb + 45) sawRedDominant = true
                if (cr > cb + 45 && cg > cb + 45) sawYellowDominant = true
                if (cb > cr + 45 && cb > cg + 45) sawBlueDominant = true
            }
        }
        assertTrue("Expected bright diagonal ring samples", samples > 10)
        assertTrue("Crisp mode should reveal distinct red ribbons", sawRedDominant)
        assertTrue("Crisp mode should reveal distinct yellow ribbons", sawYellowDominant)
        assertTrue("Crisp mode should reveal distinct blue ribbons", sawBlueDominant)
        assertTrue(
            "Crisp mode mean chromatic purity (${crispChromaSum / samples}) must exceed additive blend (${blendChromaSum / samples})",
            crispChromaSum / samples > blendChromaSum / samples + 0.15
        )
    }

    @Test
    fun allSixColorSchemesProduceValidLuminousColorsAndMichelLevyShiftsWithPitch() {
        for (scheme in ConoscopicColorScheme.entries) {
            for (semi in 0..11) {
                val line = ConoscopicOptics.makeSpectralLine(
                    midiNote = 60 + semi,
                    weight = 1f,
                    mode = ConoscopicFrequencyMode.OCTAVE_FOLDED,
                    scheme = scheme,
                    semitonesFromTonic = semi,
                    scaleDegreeNum = (semi % 7) + 1
                )
                assertTrue(line.linearR.isFinite() && line.linearG.isFinite() && line.linearB.isFinite())
                assertTrue(
                    "Scheme $scheme at semi=$semi must be visibly luminous",
                    maxOf(line.linearR, line.linearG, line.linearB) > 0.35f
                )
            }
        }

        // Sacred Degree palette preserves Acquiring 1=red, 4=green, 5=blue/indigo
        val deg1 = ConoscopicOptics.colorForSpectralLine(550f, 545f, 0, 1, false, ConoscopicColorScheme.SACRED_DEGREE)
        val deg4 = ConoscopicOptics.colorForSpectralLine(550f, 545f, 5, 4, false, ConoscopicColorScheme.SACRED_DEGREE)
        val deg5 = ConoscopicOptics.colorForSpectralLine(550f, 545f, 7, 5, false, ConoscopicColorScheme.SACRED_DEGREE)
        assertTrue(deg1.r > deg1.g && deg1.r > deg1.b)
        assertTrue(deg4.g > deg4.r && deg4.g > deg4.b)
        assertTrue(deg5.b > deg5.r && deg5.b > deg5.g)

        // Sodium stays warm amber-gold while keeping distinct optical frequencies
        val naLow = ConoscopicOptics.makeSpectralLine(66, 0.5f, ConoscopicFrequencyMode.OCTAVE_FOLDED, scheme = ConoscopicColorScheme.SODIUM)
        val naHigh = ConoscopicOptics.makeSpectralLine(64, 0.5f, ConoscopicFrequencyMode.OCTAVE_FOLDED, scheme = ConoscopicColorScheme.SODIUM)
        assertTrue(naLow.opticalFrequencyTHz != naHigh.opticalFrequencyTHz)
        assertTrue(naLow.linearR > naLow.linearG && naLow.linearG > naLow.linearB)

        // Michel-Levy builds an 8-band broadband continuum sculpted by tonic-anchored optical frequency
        val redAnchor = listOf(ConoscopicOptics.makeSpectralLine(60, 1f, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = 0)) // 405 THz (red)
        val violetAnchor = listOf(ConoscopicOptics.makeSpectralLine(71, 1f, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = 11)) // 765 THz (violet)
        val mlRed = ConoscopicOptics.buildMichelLevyContinuum(redAnchor)
        val mlViolet = ConoscopicOptics.buildMichelLevyContinuum(violetAnchor)
        assertEquals(8, mlRed.size)
        assertEquals(8, mlViolet.size)
        assertEquals(1f, mlRed.sumOf { it.weight.toDouble() }.toFloat(), 1e-3f)
        assertTrue("Red pitch should boost long-wavelength band over short band", mlRed.last().weight > mlViolet.last().weight)
        assertTrue("Violet pitch should boost short-wavelength band over red pitch", mlViolet.first().weight > mlRed.first().weight)
    }

    @Test
    fun allNineModesHaveValidProfilesAndParallelModalAlterationsDifferentiateColors() {
        val allModes = MusicTheory.SCALE_INTERVALS.keys + listOf("ionian", "aeolian")
        for (mode in allModes) {
            val profile = ConoscopicOptics.modalProfileForScale(mode)
            assertTrue("Modal brightness must be in [-1, 1] for $mode", profile.brightnessNormalized in -1f..1f)
            assertTrue("Characteristic semitones must be non-empty for $mode", profile.characteristicSemitones.isNotEmpty())
        }
        assertEquals(1.0f, ConoscopicOptics.modalProfileForScale("lydian").brightnessNormalized, 1e-4f)
        assertEquals(0.0f, ConoscopicOptics.modalProfileForScale("major").brightnessNormalized, 1e-4f)
        assertEquals(-1.0f, ConoscopicOptics.modalProfileForScale("locrian").brightnessNormalized, 1e-4f)
        assertEquals(1f, ConoscopicOptics.modalProfileForScale("phrygianDominant").defaultOpticSign, 1e-4f)
        assertEquals(-1f, ConoscopicOptics.modalProfileForScale("minor").defaultOpticSign, 1e-4f)

        // Parallel modal alteration in SACRED_DEGREE: Major 3̂ vs Minor ♭3̂ and Major 4̂ vs Lydian ♯4̂ must differ clearly
        val deg3Maj = ConoscopicOptics.colorForSpectralLine(510f, 588f, 4, 3, false, ConoscopicColorScheme.SACRED_DEGREE, modalAlteration = 0)
        val deg3Min = ConoscopicOptics.colorForSpectralLine(482f, 622f, 3, 3, false, ConoscopicColorScheme.SACRED_DEGREE, modalAlteration = -1)
        val deg4Maj = ConoscopicOptics.colorForSpectralLine(541f, 554f, 5, 4, false, ConoscopicColorScheme.SACRED_DEGREE, modalAlteration = 0)
        val deg4Lyd = ConoscopicOptics.colorForSpectralLine(573f, 523f, 6, 4, false, ConoscopicColorScheme.SACRED_DEGREE, modalAlteration = +1)
        assertTrue("Minor b3 should shift noticeably warmer/redder than Major 3", abs(deg3Maj.g - deg3Min.g) + abs(deg3Maj.r - deg3Min.r) > 0.10f)
        assertTrue("Lydian #4 should shift noticeably bluer than Major 4", deg4Lyd.b > deg4Maj.b + 0.15f)
    }

    @Test
    fun preparedFrameFastMathMatchesReferenceEvaluatePixelArgbAcrossAllModes() {
        val triadLines = listOf(
            ConoscopicOptics.makeSpectralLine(60, 0.36f, ConoscopicFrequencyMode.OCTAVE_FOLDED, scheme = ConoscopicColorScheme.CONSONANCE, semitonesFromTonic = 0).copy(phaseOffsetRad = 0f),
            ConoscopicOptics.makeSpectralLine(64, 0.32f, ConoscopicFrequencyMode.OCTAVE_FOLDED, scheme = ConoscopicColorScheme.CONSONANCE, semitonesFromTonic = 4).copy(phaseOffsetRad = 1.047f),
            ConoscopicOptics.makeSpectralLine(67, 0.32f, ConoscopicFrequencyMode.OCTAVE_FOLDED, scheme = ConoscopicColorScheme.CONSONANCE, semitonesFromTonic = 7).copy(phaseOffsetRad = 2.094f)
        )
        val mlLines = ConoscopicOptics.buildMichelLevyContinuum(triadLines)
        val monoLines = listOf(triadLines.first().copy(weight = 1f))
        val lineSets = listOf(emptyList(), monoLines, triadLines, mlLines)
        val compensators = listOf(0f, 55f, 137.5f, 530f)
        val analyzers = listOf((PI / 2.0).toFloat(), 0f)
        val gyrotropies = listOf(0f, 0.72f, -0.55f)
        val signs = listOf(1f, -1f)
        val sharpnesses = listOf(CONOSCOPIC_BLEND_BAND_SHARPNESS, CONOSCOPIC_CRISP_BAND_SHARPNESS)
        val samplePoints = listOf(
            0f to 0f,
            0.35f to 0f,
            0f to -0.45f,
            0.42f to 0.38f,
            -0.62f to 0.51f,
            0.18f to -0.88f,
            0.85f to 0.85f // outside unit circle
        )

        val prepared = ConoscopicPreparedFrame()
        val scratchRay = FloatArray(3)
        var checked = 0

        for (lines in lineSets) {
            for (compNm in compensators) {
                for (anaAngle in analyzers) {
                    for (rho in gyrotropies) {
                        val sign = signs[checked % signs.size]
                        val sharpness = sharpnesses[(checked / 2) % sharpnesses.size]
                        val state = ConoscopicOpticalState(
                            stageAngleRad = 0.83f,
                            opticHalfAngleRad = if (checked % 3 == 0) 0f else 0.39f,
                            birefringence = 0.036f,
                            opticSign = sign,
                            cutTiltRad = if (checked % 2 == 0) 0.22f else 0f,
                            cutAzimuthRad = (PI / 2.0).toFloat(),
                            polarizerAngleRad = 0f,
                            analyzerAngleRad = anaAngle,
                            compensatorNm = compNm,
                            opticalActivityRad = rho,
                            dispersion = if (checked % 2 == 0) 0.67f else -0.50f,
                            thicknessScale = 1.14f,
                            bandSharpness = sharpness,
                            overallIntensity = 1.05f,
                            viewRotationRad = if (checked % 3 == 1) 0.5236f else 0f,
                            lines = lines
                        )
                        prepared.prepare(state)
                        for ((u, v) in samplePoints) {
                            val showCrosshairs = (checked % 2 == 0)
                            val expected = ConoscopicOptics.evaluatePixelArgb(
                                u = u,
                                v = v,
                                state = state,
                                showCrosshairs = showCrosshairs,
                                scratchRay = scratchRay
                            )
                            val actual = prepared.evaluatePixelArgbFast(
                                u = u,
                                v = v,
                                showCrosshairs = showCrosshairs
                            )
                            val dA = abs(((expected ushr 24) and 0xFF) - ((actual ushr 24) and 0xFF))
                            val dR = abs(((expected ushr 16) and 0xFF) - ((actual ushr 16) and 0xFF))
                            val dG = abs(((expected ushr 8) and 0xFF) - ((actual ushr 8) and 0xFF))
                            val dB = abs((expected and 0xFF) - (actual and 0xFF))
                            assertTrue(
                                "Pixel mismatch at ($u,$v) comp=$compNm ana=$anaAngle rho=$rho lines=${lines.size}: exp=${expected.toString(16)} act=${actual.toString(16)}",
                                dA <= 1 && dR <= 1 && dG <= 1 && dB <= 1
                            )
                        }
                        checked++
                    }
                }
            }
        }
        assertTrue("Expected exhaustive mode sweep", checked >= 96)
    }

    @Test
    fun tenthWaveCompensatorPreservesDarkCrossSwapsOpticSignAndBreaksChiralSymmetry() {
        val halfPi = (PI / 2.0).toFloat()
        val compNm = ConoscopicCompensator.TENTH_WAVE.retardationNm
        assertEquals(55f, compNm, 1e-4f)

        // 1. Dark cross remains ~90% dark (transmission ~0.097 at 550 THz)
        val tCross = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = 0f,
            gammaNm = 0f,
            compensatorNm = compNm,
            freqTHz = CONOSCOPIC_REF_FREQ_THZ,
            polarizerAngleRad = 0f,
            analyzerAngleRad = halfPi
        )
        assertTrue("Expected lambda/10 dark cross to stay ~90% dark (T < 0.12), got $tCross", tCross in 0.06f..0.12f)

        // 2. Flipping optic sign swaps NE (+45 deg) and NW (-45 deg) quadrants vividly
        val gamma = 140f
        val tNePos = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = (PI / 4.0).toFloat(), gammaNm = +gamma,
            compensatorNm = compNm, freqTHz = CONOSCOPIC_REF_FREQ_THZ,
            polarizerAngleRad = 0f, analyzerAngleRad = halfPi
        )
        val tNwPos = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = (-PI / 4.0).toFloat(), gammaNm = +gamma,
            compensatorNm = compNm, freqTHz = CONOSCOPIC_REF_FREQ_THZ,
            polarizerAngleRad = 0f, analyzerAngleRad = halfPi
        )
        val tNeNeg = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = (PI / 4.0).toFloat(), gammaNm = -gamma,
            compensatorNm = compNm, freqTHz = CONOSCOPIC_REF_FREQ_THZ,
            polarizerAngleRad = 0f, analyzerAngleRad = halfPi
        )
        assertEquals(tNePos, ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = (-PI / 4.0).toFloat(), gammaNm = -gamma,
            compensatorNm = compNm, freqTHz = CONOSCOPIC_REF_FREQ_THZ,
            polarizerAngleRad = 0f, analyzerAngleRad = halfPi
        ), 1e-4f)
        assertEquals(tNwPos, tNeNeg, 1e-4f)
        assertTrue("Expected vivid NE vs NW contrast under lambda/10 plate", abs(tNePos - tNwPos) > 0.25f)

        // 3. Breaks +rho vs -rho chiral symmetry at identical pupil point (making spiral handedness visible)
        val tPosRho = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = 0.45f, gammaNm = 160f,
            compensatorNm = compNm, freqTHz = CONOSCOPIC_REF_FREQ_THZ,
            polarizerAngleRad = 0f, analyzerAngleRad = halfPi,
            opticalActivityRad = +0.55f
        )
        val tNegRho = ConoscopicOptics.jonesTransmission(
            slowAzimuthRad = 0.45f, gammaNm = 160f,
            compensatorNm = compNm, freqTHz = CONOSCOPIC_REF_FREQ_THZ,
            polarizerAngleRad = 0f, analyzerAngleRad = halfPi,
            opticalActivityRad = -0.55f
        )
        assertTrue(
            "Expected lambda/10 plate to visibly differentiate +rho vs -rho (got $tPosRho vs $tNegRho)",
            abs(tPosRho - tNegRho) > 0.08f
        )
    }

    @Test
    fun exactConsonanceDarkRingAppearsInsideApertureForMajorTriadAndNotMinorTriad() {
        // C major triad (C4=60, E4=64, G4=67) using exact unfolded ring frequencies (4:5:6 ratio)
        fun triadLines(midis: List<Int>): List<ConoscopicSpectralLine> {
            val w = 1f / midis.size
            return midis.map { m ->
                val ringFreq = ConoscopicOptics.midiToUnfoldedRingFrequencyTHz(m, anchorTonicMidi = 60)
                ConoscopicOptics.makeSpectralLine(
                    midiNote = m,
                    weight = w,
                    mode = ConoscopicFrequencyMode.OCTAVE_FOLDED,
                    scheme = ConoscopicColorScheme.SPECTRUM,
                    semitonesFromTonic = (m - 60).mod(12),
                    ringFrequencyTHzOverride = ringFreq
                )
            }
        }

        val cMaj = triadLines(listOf(60, 64, 67))
        val cMin = triadLines(listOf(60, 63, 67))
        val cMaj7 = triadLines(listOf(60, 64, 67, 71))

        // At Gamma = 4 * c / f_C4 = 4 * 299792.458 / 405 = 2960.9 nm, C's 4th, E's 5th, G's 6th rings coincide
        val targetGamma = 4f * SPEED_OF_LIGHT_NM_THZ / CONOSCOPIC_TONIC_ANCHOR_THZ
        val ray = FloatArray(3)
        // Find exact radius along 45 deg diagonal where Gamma(r) == targetGamma
        var bestR = 0.5f
        var bestErr = Float.MAX_VALUE
        for (step in 500..990) {
            val r = step / 1000f
            val coord = r * 0.70710677f
            ConoscopicOptics.evaluateCrystalRay(
                u = coord, v = coord,
                stageAngleRad = (PI / 4.0).toFloat(), opticHalfAngleRad = 0f,
                birefringence = CONOSCOPIC_BASE_BIREFRINGENCE, opticSign = 1f,
                cutTiltRad = 0f, cutAzimuthRad = 0f, outPair = ray
            )
            val err = abs(ray[0] - targetGamma)
            if (err < bestErr) {
                bestErr = err
                bestR = r
            }
        }
        assertTrue("Expected 4:5:6 consonance dark ring inside aperture (0.80..0.96), got r=$bestR", bestR in 0.80f..0.96f)

        val halfPi = (PI / 2.0).toFloat()
        fun avgTransmission(lines: List<ConoscopicSpectralLine>): Float =
            lines.sumOf { l ->
                (l.weight * ConoscopicOptics.jonesTransmission(
                    slowAzimuthRad = (PI / 4.0).toFloat(),
                    gammaNm = targetGamma,
                    compensatorNm = 0f,
                    freqTHz = l.opticalFrequencyTHz,
                    ringFreqTHz = l.ringFrequencyTHz,
                    polarizerAngleRad = 0f,
                    analyzerAngleRad = halfPi
                )).toDouble()
            }.toFloat()

        val tMaj = avgTransmission(cMaj)
        val tMin = avgTransmission(cMin)
        val tMaj7 = avgTransmission(cMaj7)
        assertTrue("C major 4:5:6 nodal ring must go nearly dark (< 0.02), got $tMaj", tMaj < 0.02f)
        assertTrue("C minor triad must remain bright at C major's 4:5:6 ring (> 0.15), got $tMin", tMin > 0.15f)
        assertTrue("Added 7th (Cmaj7) must glow inside the major triad's dark ring (> 0.15), got $tMaj7", tMaj7 > 0.15f)
    }

    @Test
    fun opticAxisDispersionSpreadsBlueInBrightModesRedInDarkModesZeroInDorianAndZeroAtTonic() {
        assertEquals(0f, ConoscopicOptics.modalProfileForScale("dorian").opticAxisDispersion, 1e-4f)
        assertTrue(ConoscopicOptics.modalProfileForScale("lydian").opticAxisDispersion > ConoscopicOptics.modalProfileForScale("major").opticAxisDispersion)
        assertTrue(ConoscopicOptics.modalProfileForScale("major").opticAxisDispersion > 0f)
        assertTrue(ConoscopicOptics.modalProfileForScale("minor").opticAxisDispersion < 0f)
        assertTrue(ConoscopicOptics.modalProfileForScale("locrian").opticAxisDispersion < ConoscopicOptics.modalProfileForScale("minor").opticAxisDispersion)

        val redLine = ConoscopicOptics.makeSpectralLine(60, 0.5f, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = 0) // 405 THz
        val blueLine = ConoscopicOptics.makeSpectralLine(70, 0.5f, ConoscopicFrequencyMode.OCTAVE_FOLDED, semitonesFromTonic = 10) // ~721 THz

        val prep = ConoscopicPreparedFrame()
        val halfV = Math.toRadians(15.0).toFloat() // 2V = 30 deg

        // Bright mode (Lydian, r < v): blue optic axes spread wider than red
        prep.prepare(ConoscopicOpticalState(opticHalfAngleRad = halfV, dispersion = +1.0f, lines = listOf(redLine, blueLine)))
        assertTrue("Bright mode must spread blue eyes wider than red", prep.lineSinV[1] > prep.lineSinV[0] + 0.02f)

        // Dark mode (Locrian, r > v): red optic axes spread wider than blue
        prep.prepare(ConoscopicOpticalState(opticHalfAngleRad = halfV, dispersion = -1.0f, lines = listOf(redLine, blueLine)))
        assertTrue("Dark mode must spread red eyes wider than blue", prep.lineSinV[0] > prep.lineSinV[1] + 0.02f)

        // Dorian (neutral, dispersion = 0): red and blue eyes coincide exactly
        prep.prepare(ConoscopicOpticalState(opticHalfAngleRad = halfV, dispersion = 0f, lines = listOf(redLine, blueLine)))
        assertEquals(prep.lineSinV[0], prep.lineSinV[1], 1e-5f)

        // Uniaxial tonic (2V = 0): modal dispersion has zero effect even in Lydian
        prep.prepare(ConoscopicOpticalState(opticHalfAngleRad = 0f, dispersion = +1.0f, lines = listOf(redLine, blueLine)))
        assertEquals(0f, prep.lineSinV[0], 1e-5f)
        assertEquals(0f, prep.lineSinV[1], 1e-5f)
    }
}
