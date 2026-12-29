package com.acquiring.android

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class CrystalReverseEngineerTest {

    private fun warmLine(): ConoscopicSpectralLine = ConoscopicOptics.makeSpectralLine(
        midiNote = 60,
        weight = 1f,
        mode = ConoscopicFrequencyMode.OCTAVE_FOLDED,
        scheme = ConoscopicColorScheme.CONSONANCE,
        semitonesFromTonic = 0
    )

    private fun coolLine(): ConoscopicSpectralLine = ConoscopicOptics.makeSpectralLine(
        midiNote = 66,
        weight = 1f,
        mode = ConoscopicFrequencyMode.OCTAVE_FOLDED,
        scheme = ConoscopicColorScheme.CONSONANCE,
        semitonesFromTonic = 6
    )

    @Test
    fun indicatrixInversionRespectsOrderingUniaxialLimitsAndSinSquaredV() {
        val dn = 0.040f

        // Uniaxial positive (2V = 0, sign = +1): nAlpha == nBeta < nGamma
        val uniPos = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = 0f,
                opticSign = 1f,
                birefringence = dn,
                lines = listOf(warmLine())
            )
        )
        assertEquals(dn, uniPos.nGamma - uniPos.nAlpha, 1e-4f)
        assertEquals(uniPos.nAlpha, uniPos.nBeta, 1e-5f)
        assertTrue(uniPos.nBeta < uniPos.nGamma)

        // Uniaxial negative (2V = 0, sign = -1): nAlpha < nBeta == nGamma
        val uniNeg = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = 0f,
                opticSign = -1f,
                birefringence = dn,
                lines = listOf(warmLine())
            )
        )
        assertEquals(dn, uniNeg.nGamma - uniNeg.nAlpha, 1e-4f)
        assertEquals(uniNeg.nGamma, uniNeg.nBeta, 1e-5f)
        assertTrue(uniNeg.nAlpha < uniNeg.nBeta)

        // Biaxial positive at 2V = 50 deg (V = 25 deg): (nBeta - nAlpha) / dn == sin^2(25 deg)
        val vRad = Math.toRadians(25.0).toFloat()
        val biPos = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = vRad,
                opticSign = 1f,
                birefringence = dn,
                lines = listOf(coolLine())
            )
        )
        val expectedSin2 = (sin(vRad.toDouble()) * sin(vRad.toDouble())).toFloat()
        assertEquals(expectedSin2, (biPos.nBeta - biPos.nAlpha) / dn, 1e-4f)
        assertTrue(biPos.nAlpha < biPos.nBeta && biPos.nBeta < biPos.nGamma)

        // Biaxial negative at 2V = 50 deg: (nGamma - nBeta) / dn == sin^2(25 deg)
        val biNeg = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = vRad,
                opticSign = -1f,
                birefringence = dn,
                lines = listOf(coolLine())
            )
        )
        assertEquals(expectedSin2, (biNeg.nGamma - biNeg.nBeta) / dn, 1e-4f)
        assertTrue(biNeg.nAlpha < biNeg.nBeta && biNeg.nBeta < biNeg.nGamma)
    }

    @Test
    fun allSevenCrystalSystemsAreReachableWithAuthenticPointGroupsAndLatticeAngles() {
        val degToRad = (PI / 180.0).toFloat()

        // 1. Isometric (Rest)
        val iso = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(overallIntensity = 0.14f, lines = emptyList())
        )
        assertEquals(CrystalSystem.ISOMETRIC, iso.system)
        assertEquals("m3̄m", iso.pointGroup)
        assertEquals(90f, iso.lattice.alphaDeg, 0.01f)
        assertEquals(90f, iso.lattice.betaDeg, 0.01f)
        assertEquals(90f, iso.lattice.gammaDeg, 0.01f)
        assertEquals(iso.lattice.a, iso.lattice.c, 0.01f)

        // 2. Tetragonal (Uniaxial positive, non-chiral: Major tonic I)
        val tet = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = 0f,
                opticSign = 1f,
                birefringence = 0.024f,
                opticalActivityRad = 0f,
                lines = listOf(warmLine())
            )
        )
        assertEquals(CrystalSystem.TETRAGONAL, tet.system)
        assertEquals("4/mmm", tet.pointGroup)
        assertTrue("Tetragonal prism must have c > a", tet.lattice.c > tet.lattice.a)
        assertEquals(90f, tet.lattice.gammaDeg, 0.01f)

        // 3. Trigonal Chiral Right & Left (Uniaxial positive + optical activity)
        val triR = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = 0f,
                opticSign = 1f,
                birefringence = 0.028f,
                opticalActivityRad = +0.42f,
                lines = listOf(warmLine())
            )
        )
        val triL = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = 0f,
                opticSign = 1f,
                birefringence = 0.028f,
                opticalActivityRad = -0.42f,
                lines = listOf(coolLine())
            )
        )
        assertEquals(CrystalSystem.TRIGONAL, triR.system)
        assertEquals("32 (R)", triR.pointGroup)
        assertEquals(CrystalSystem.TRIGONAL, triL.system)
        assertEquals("32 (L)", triL.pointGroup)
        assertEquals(120f, triR.lattice.gammaDeg, 0.01f)

        // 4. Hexagonal (Uniaxial negative: Minor tonic i)
        val hex = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = 0f,
                opticSign = -1f,
                birefringence = 0.024f,
                opticalActivityRad = 0f,
                lines = listOf(coolLine())
            )
        )
        assertEquals(CrystalSystem.HEXAGONAL, hex.system)
        assertEquals("6/mmm", hex.pointGroup)
        assertEquals(120f, hex.lattice.gammaDeg, 0.01f)

        // 5. Orthorhombic (Moderate biaxial, upright cut: IV / vi triad)
        val ort = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = 12f * degToRad,
                opticSign = 1f,
                birefringence = 0.026f,
                cutTiltRad = 0f,
                opticalActivityRad = 0f,
                lines = listOf(warmLine())
            )
        )
        assertEquals(CrystalSystem.ORTHORHOMBIC, ort.system)
        assertEquals("mmm", ort.pointGroup)
        assertEquals(90f, ort.lattice.betaDeg, 0.01f)
        assertTrue(ort.lattice.b < ort.lattice.a && ort.lattice.c > ort.lattice.a)

        // 6. Monoclinic (Wide biaxial / inverted: V7 / 1st inversion)
        val mon = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = 22f * degToRad,
                opticSign = 1f,
                birefringence = 0.038f,
                cutTiltRad = 12f * degToRad,
                lines = listOf(coolLine())
            )
        )
        assertEquals(CrystalSystem.MONOCLINIC, mon.system)
        assertTrue("Monoclinic beta must be oblique (> 95 deg)", mon.lattice.betaDeg > 95f)
        assertEquals(90f, mon.lattice.alphaDeg, 0.01f)
        assertEquals(90f, mon.lattice.gammaDeg, 0.01f)

        // 7. Triclinic (Extreme biaxial + steep tilt: 3rd-inv altered 9th/13th)
        val trc = CrystalReverseEngineer.invert(
            ConoscopicOpticalState(
                opticHalfAngleRad = 26f * degToRad,
                opticSign = -1f,
                birefringence = 0.060f,
                cutTiltRad = 22f * degToRad,
                lines = listOf(coolLine())
            )
        )
        assertEquals(CrystalSystem.TRICLINIC, trc.system)
        assertTrue("Triclinic alpha must deviate from 90 deg", abs(trc.lattice.alphaDeg - 90f) > 5f)
        assertTrue("Triclinic beta must deviate from 90 deg", abs(trc.lattice.betaDeg - 90f) > 8f)
        assertTrue("Triclinic gamma must deviate from 90 deg", abs(trc.lattice.gammaDeg - 90f) > 5f)
    }

    @Test
    fun allSevenSystemsProduceValidUnitMillerPlanesAndRenderLitFacetedPixels() {
        val degToRad = (PI / 180.0).toFloat()
        val states = listOf(
            ConoscopicOpticalState(overallIntensity = 0.8f, birefringence = 0.014f, lines = listOf(warmLine())), // Isometric
            ConoscopicOpticalState(opticHalfAngleRad = 0f, opticSign = 1f, birefringence = 0.024f, lines = listOf(warmLine())), // Tetragonal
            ConoscopicOpticalState(opticHalfAngleRad = 0f, opticSign = 1f, opticalActivityRad = 0.45f, lines = listOf(warmLine())), // Trigonal
            ConoscopicOpticalState(opticHalfAngleRad = 0f, opticSign = -1f, birefringence = 0.024f, lines = listOf(coolLine())), // Hexagonal
            ConoscopicOpticalState(opticHalfAngleRad = 12f * degToRad, opticSign = 1f, lines = listOf(warmLine())), // Orthorhombic
            ConoscopicOpticalState(opticHalfAngleRad = 22f * degToRad, cutTiltRad = 12f * degToRad, lines = listOf(coolLine())), // Monoclinic
            ConoscopicOpticalState(opticHalfAngleRad = 26f * degToRad, cutTiltRad = 22f * degToRad, birefringence = 0.058f, lines = listOf(coolLine())) // Triclinic
        )

        val renderer = CrystalSoftwareRenderer(gridSize = 48)
        val buffers = CrystalUniformBuffers()
        val seenSystems = mutableSetOf<CrystalSystem>()

        for (state in states) {
            val crystal = buffers.fillFromState(state, nowNanos = 1_000_000_000L, isPlaying = false)
            seenSystems += crystal.system
            assertTrue("Expected 12..16 Miller planes for ${crystal.system}, got ${crystal.planeCount}", crystal.planeCount in 12..CRYSTAL_MAX_PLANES)
            for (i in 0 until crystal.planeCount) {
                val len = sqrt(
                    crystal.planeNx[i] * crystal.planeNx[i] +
                        crystal.planeNy[i] * crystal.planeNy[i] +
                        crystal.planeNz[i] * crystal.planeNz[i]
                )
                assertEquals("Plane $i normal for ${crystal.system} must be unit length", 1f, len, 1e-3f)
                assertTrue("Plane $i distance must be positive", crystal.planeD[i] > 0.15f)
            }

            // Software raycaster must render lit crystal pixels in the center distinct from corner background
            val pixels = renderer.renderPixels(buffers, modeColor = Color(0xFFFF0000), translucentForLattice = false)
            val cornerPix = pixels[0]
            val centerPix = pixels[24 * 48 + 24]
            assertNotEquals("Center crystal pixel should differ from dark corner background for ${crystal.system}", cornerPix, centerPix)
            val centerLum = ((centerPix shr 16) and 0xFF) + ((centerPix shr 8) and 0xFF) + (centerPix and 0xFF)
            assertTrue("Center crystal pixel should be visibly luminous for ${crystal.system} (lum=$centerLum)", centerLum > 60)
        }
        assertEquals(7, seenSystems.size)
    }

    @Test
    fun mineralCatalogCoversAllSevenSystemsAndZeroAllocMutableInversionMatchesAllocatingInvert() {
        assertEquals(16, CrystalReverseEngineer.ALL_MINERALS.size)
        for (mineral in CrystalReverseEngineer.ALL_MINERALS) {
            assertTrue(mineral.name.isNotBlank())
            assertTrue(mineral.formula.isNotBlank())
            assertTrue("Drawable res ID must be non-zero for ${mineral.name}", mineral.drawableResId != 0)
        }

        // Authentic mineral matches: cool monoclinic V7 -> Azurite; cool triclinic -> Kyanite; warm tetragonal -> Zircon
        assertEquals("Azurite", CrystalReverseEngineer.matchMineral(CrystalSystem.MONOCLINIC, listOf(coolLine())).name)
        assertEquals("Kyanite", CrystalReverseEngineer.matchMineral(CrystalSystem.TRICLINIC, listOf(coolLine())).name)
        assertEquals("Hyacinth Zircon", CrystalReverseEngineer.matchMineral(CrystalSystem.TETRAGONAL, listOf(warmLine())).name)
        assertEquals("Imperial Topaz", CrystalReverseEngineer.matchMineral(CrystalSystem.ORTHORHOMBIC, listOf(warmLine())).name)

        // Zero-allocation mutable inversion matches immutable inversion identically
        val state = ConoscopicOpticalState(
            stageAngleRad = 0.75f,
            opticHalfAngleRad = 0.36f,
            birefringence = 0.042f,
            opticSign = -1f,
            cutTiltRad = 0.24f,
            opticalActivityRad = 0.31f,
            lines = listOf(warmLine(), coolLine())
        )
        val mutable = ConoscopicMutableOpticalState().apply { copyFrom(state) }
        val fromImmutable = CrystalReverseEngineer.invert(state)
        val fromMutable = CrystalReverseEngineer.invertMutableInto(mutable, ReverseEngineeredCrystal())

        assertEquals(fromImmutable.system, fromMutable.system)
        assertEquals(fromImmutable.pointGroup, fromMutable.pointGroup)
        assertEquals(fromImmutable.mineral, fromMutable.mineral)
        assertEquals(fromImmutable.lattice, fromMutable.lattice)
        assertEquals(fromImmutable.nBeta, fromMutable.nBeta, 1e-5f)
        assertEquals(fromImmutable.planeCount, fromMutable.planeCount)
        for (i in 0 until fromImmutable.planeCount) {
            assertEquals(fromImmutable.planeNx[i], fromMutable.planeNx[i], 1e-5f)
            assertEquals(fromImmutable.planeNy[i], fromMutable.planeNy[i], 1e-5f)
            assertEquals(fromImmutable.planeNz[i], fromMutable.planeNz[i], 1e-5f)
            assertEquals(fromImmutable.planeD[i], fromMutable.planeD[i], 1e-5f)
        }
    }
}
