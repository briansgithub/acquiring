package com.acquiring.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ConoscopicOpticsTest {

    @Test
    fun octaveFoldedFrequencyIsExactPowerOfTwoAboveAcousticPitch() {
        // A4 (MIDI 69) = 440 Hz; 440 * 2^40 Hz = 483.7851162 THz
        val a4 = ConoscopicOptics.midiToOpticalFrequencyTHz(69, ConoscopicFrequencyMode.OCTAVE_FOLDED)
        assertEquals(483.785f, a4, 0.05f)

        // Octaves fold to the exact same optical frequency
        val a3 = ConoscopicOptics.midiToOpticalFrequencyTHz(57, ConoscopicFrequencyMode.OCTAVE_FOLDED)
        val a5 = ConoscopicOptics.midiToOpticalFrequencyTHz(81, ConoscopicFrequencyMode.OCTAVE_FOLDED)
        assertEquals(a4, a3, 0.01f)
        assertEquals(a4, a5, 0.01f)

        // Every pitch class lands cleanly inside the visible octave [395, 790) THz
        for (midi in 36..84) {
            val freq = ConoscopicOptics.midiToOpticalFrequencyTHz(midi, ConoscopicFrequencyMode.OCTAVE_FOLDED)
            assertTrue("Expected $freq inside [395, 790)", freq >= 395f && freq < 790f)
            val wl = ConoscopicOptics.opticalFrequencyToWavelengthNm(freq)
            assertTrue("Expected wavelength $wl inside visible range", wl in 380f..760f)
        }

        // Exact equal-temperament fifth ratio (C5=575.32 THz vs F4=383.98->767.96 THz, or G4 vs D5 = 3:2)
        val g4 = ConoscopicOptics.midiToOpticalFrequencyTHz(67, ConoscopicFrequencyMode.OCTAVE_FOLDED)
        val d5 = ConoscopicOptics.midiToOpticalFrequencyTHz(74, ConoscopicFrequencyMode.OCTAVE_FOLDED)
        assertEquals(1.4983f, d5 / g4, 0.002f)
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
}
