package com.acquiring.android

import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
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

    private fun testChordJson(
        root: Int,
        beat: Double,
        duration: Double = 4.0,
        type: Int = 5,
        inversion: Int = 0,
        applied: Int = 0,
        borrowed: String = "",
        adds: List<Int> = emptyList(),
        alterations: List<String> = emptyList(),
        suspensions: List<Int> = emptyList(),
        omits: List<Int> = emptyList(),
        substitutions: List<String> = emptyList(),
        isRest: Boolean = false
    ): JsonObject = buildJsonObject {
        put("root", root)
        put("beat", beat)
        put("duration", duration)
        put("type", type)
        put("inversion", inversion)
        put("applied", applied)
        put("borrowed", borrowed)
        put("adds", buildJsonArray { adds.forEach { add(JsonPrimitive(it)) } })
        put("alterations", buildJsonArray { alterations.forEach { add(JsonPrimitive(it)) } })
        put("suspensions", buildJsonArray { suspensions.forEach { add(JsonPrimitive(it)) } })
        put("omits", buildJsonArray { omits.forEach { add(JsonPrimitive(it)) } })
        put("substitutions", buildJsonArray { substitutions.forEach { add(JsonPrimitive(it)) } })
        put("isRest", isRest)
    }

    private fun testSection(
        tonic: String,
        scale: String,
        chords: List<JsonObject>,
        notes: JsonArray = buildJsonArray {}
    ): ExtractedSection = ExtractedSection(
        sectionName = "Test",
        chords = chords,
        notes = notes,
        metadata = buildJsonObject {
            put("keys", buildJsonArray {
                add(buildJsonObject { put("beat", 1); put("tonic", tonic); put("scale", scale) })
            })
            put("tempos", buildJsonArray { add(buildJsonObject { put("beat", 1); put("bpm", 120) }) })
            put("meters", buildJsonArray { add(buildJsonObject { put("beat", 1); put("numBeats", 4); put("beatUnit", 1) }) })
            put("endBeat", 65)
        }
    )

    private fun chordCrystalAt(data: ConoscopicSectionData, beat: Double, prefs: ConoscopicVisualPreferences = ConoscopicVisualPreferences(includeMelody = false)): ReverseEngineeredCrystal {
        val frame = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            sectionData = data,
            beat = beat,
            globalTranspose = 0,
            isSimpleMode = false,
            useRelativeIonianContext = false,
            melodyChordBalance = 0.5f,
            preferences = prefs
        )
        return CrystalReverseEngineer.invert(frame.opticalState)
    }

    @Test
    fun functionalHarmonyAndModesMapCleanlyAcrossAllSevenSystemsAndCalcite() {
        val majorData = ConoscopicHarmonicMapper.buildSectionData(
            testSection(
                "C", "major",
                listOf(
                    testChordJson(root = 1, beat = 1.0, omits = listOf(3)), // I5 power dyad -> Isometric
                    testChordJson(root = 1, beat = 5.0), // I -> Tetragonal Zircon
                    testChordJson(root = 3, beat = 9.0), // iii -> Trigonal (R) Citrine
                    testChordJson(root = 6, beat = 13.0), // vi -> Trigonal (L) Amethyst
                    testChordJson(root = 4, beat = 17.0), // IV -> Orthorhombic Imperial Topaz
                    testChordJson(root = 2, beat = 21.0), // ii -> Orthorhombic Tanzanite
                    testChordJson(root = 5, beat = 25.0), // V -> Monoclinic Kunzite
                    testChordJson(root = 5, beat = 29.0, type = 7), // V7 -> Monoclinic Azurite
                    testChordJson(root = 7, beat = 33.0, type = 7), // viiø7 -> Triclinic Kyanite
                    testChordJson(root = 5, beat = 37.0, type = 7, alterations = listOf("b9")) // V7b9 -> Triclinic Rhodonite
                )
            ),
            emptyList()
        )

        val cI5 = chordCrystalAt(majorData, 1.5)
        val cI = chordCrystalAt(majorData, 5.5)
        val ciii = chordCrystalAt(majorData, 9.5)
        val cvi = chordCrystalAt(majorData, 13.5)
        val cIV = chordCrystalAt(majorData, 17.5)
        val cii = chordCrystalAt(majorData, 21.5)
        val cV = chordCrystalAt(majorData, 25.5)
        val cV7 = chordCrystalAt(majorData, 29.5)
        val cvii7 = chordCrystalAt(majorData, 33.5)
        val cV7b9 = chordCrystalAt(majorData, 37.5)

        assertEquals(CrystalSystem.ISOMETRIC, cI5.system)
        assertEquals("Pyrope Garnet", cI5.mineral.name)
        assertEquals(CrystalSystem.TETRAGONAL, cI.system)
        assertEquals("Hyacinth Zircon", cI.mineral.name)
        assertEquals(CrystalSystem.TRIGONAL, ciii.system)
        assertEquals("32 (R)", ciii.pointGroup)
        assertEquals("Citrine Quartz", ciii.mineral.name)
        assertEquals(CrystalSystem.TRIGONAL, cvi.system)
        assertEquals("32 (L)", cvi.pointGroup)
        assertEquals("Amethyst Quartz", cvi.mineral.name)
        assertEquals(CrystalSystem.ORTHORHOMBIC, cIV.system)
        assertEquals("Imperial Topaz", cIV.mineral.name)
        assertEquals(CrystalSystem.ORTHORHOMBIC, cii.system)
        assertEquals("Tanzanite", cii.mineral.name)
        assertEquals(CrystalSystem.MONOCLINIC, cV.system)
        assertEquals("Kunzite", cV.mineral.name)
        assertEquals(CrystalSystem.MONOCLINIC, cV7.system)
        assertEquals("Azurite", cV7.mineral.name)
        assertEquals(CrystalSystem.TRICLINIC, cvii7.system)
        assertEquals("Kyanite", cvii7.mineral.name)
        assertEquals(CrystalSystem.TRICLINIC, cV7b9.system)
        assertEquals("Rhodonite", cV7b9.mineral.name)

        // Minor key: i -> Hexagonal Emerald; i7 -> Hexagonal Calcite 3̄m; III -> Trigonal (R); VI -> Trigonal (L)
        val minorData = ConoscopicHarmonicMapper.buildSectionData(
            testSection(
                "A", "minor",
                listOf(
                    testChordJson(root = 1, beat = 1.0), // i -> Hexagonal 6/mmm Emerald
                    testChordJson(root = 1, beat = 5.0, type = 7), // i7 -> Hexagonal 3̄m Calcite Rhombohedron
                    testChordJson(root = 3, beat = 9.0), // III -> Trigonal (R) Citrine
                    testChordJson(root = 6, beat = 13.0), // VI -> Trigonal (L) Amethyst
                    testChordJson(root = 7, beat = 17.0) // VII (bVII) -> Orthorhombic Peridot
                )
            ),
            emptyList()
        )
        val ci = chordCrystalAt(minorData, 1.5)
        val ci7 = chordCrystalAt(minorData, 5.5)
        val cIII = chordCrystalAt(minorData, 9.5)
        val cVI = chordCrystalAt(minorData, 13.5)
        val cbVII = chordCrystalAt(minorData, 17.5)

        assertEquals(CrystalSystem.HEXAGONAL, ci.system)
        assertEquals("6/mmm", ci.pointGroup)
        assertEquals("Emerald Beryl", ci.mineral.name)
        assertEquals(CrystalSystem.HEXAGONAL, ci7.system)
        assertEquals("3̄m", ci7.pointGroup)
        assertEquals("Calcite Rhombohedron", ci7.habitName)
        assertEquals(CrystalSystem.TRIGONAL, cIII.system)
        assertEquals("32 (R)", cIII.pointGroup)
        assertEquals(CrystalSystem.TRIGONAL, cVI.system)
        assertEquals("32 (L)", cVI.pointGroup)
        assertEquals(CrystalSystem.ORTHORHOMBIC, cbVII.system)
        assertEquals("Peridot", cbVII.mineral.name)

        // Modal character: Harmonic Minor i -> Ruby; Phrygian bII -> Monoclinic; Locrian i° -> Triclinic Kyanite
        val hMinData = ConoscopicHarmonicMapper.buildSectionData(
            testSection("A", "harmonicMinor", listOf(testChordJson(root = 1, beat = 1.0), testChordJson(root = 3, beat = 5.0))),
            emptyList()
        )
        assertEquals("Ruby Corundum", chordCrystalAt(hMinData, 1.5).mineral.name)
        assertEquals(CrystalSystem.TRICLINIC, chordCrystalAt(hMinData, 5.5).system) // III+ augmented

        val phrData = ConoscopicHarmonicMapper.buildSectionData(
            testSection("E", "phrygian", listOf(testChordJson(root = 2, beat = 1.0))),
            emptyList()
        )
        assertEquals(CrystalSystem.MONOCLINIC, chordCrystalAt(phrData, 1.5).system) // Phrygian bII

        val locData = ConoscopicHarmonicMapper.buildSectionData(
            testSection("B", "locrian", listOf(testChordJson(root = 1, beat = 1.0))),
            emptyList()
        )
        val locCrystal = chordCrystalAt(locData, 1.5)
        assertEquals(CrystalSystem.TRICLINIC, locCrystal.system)
        assertEquals("Kyanite", locCrystal.mineral.name)
    }

    @Test
    fun colorSchemeChangesPreserveCrystalSystemAndKeepDiverseMineralsInSodiumMode() {
        val data = ConoscopicHarmonicMapper.buildSectionData(
            testSection(
                "C", "major",
                listOf(
                    testChordJson(root = 1, beat = 1.0), // I -> Zircon
                    testChordJson(root = 6, beat = 5.0), // vi -> Amethyst
                    testChordJson(root = 4, beat = 9.0), // IV -> Topaz
                    testChordJson(root = 2, beat = 13.0), // ii -> Tanzanite
                    testChordJson(root = 5, beat = 17.0), // V -> Kunzite
                    testChordJson(root = 5, beat = 21.0, type = 7), // V7 -> Azurite
                    testChordJson(root = 7, beat = 25.0, type = 7) // viiø7 -> Kyanite
                )
            ),
            emptyList()
        )

        val beats = listOf(1.5, 5.5, 9.5, 13.5, 17.5, 21.5, 25.5)
        val referenceSystems = beats.map { chordCrystalAt(data, it).system }

        for (scheme in ConoscopicColorScheme.entries) {
            val prefs = ConoscopicVisualPreferences(colorScheme = scheme, includeMelody = false)
            val systems = beats.map { chordCrystalAt(data, it, prefs).system }
            assertEquals("CrystalSystem must be invariant under color scheme $scheme", referenceSystems, systems)
        }

        val sodiumPrefs = ConoscopicVisualPreferences(colorScheme = ConoscopicColorScheme.SODIUM, includeMelody = false)
        val sodiumMinerals = beats.map { chordCrystalAt(data, it, sodiumPrefs).mineral.name }.toSet()
        assertEquals(
            "Monochrome Sodium scheme must still resolve all 7 distinct minerals without collapsing",
            7,
            sodiumMinerals.size
        )
        assertTrue(sodiumMinerals.contains("Amethyst Quartz"))
        assertTrue(sodiumMinerals.contains("Azurite"))
        assertTrue(sodiumMinerals.contains("Tanzanite"))
        assertTrue(sodiumMinerals.contains("Kyanite"))
    }

    @Test
    fun splitMelodyScaleDegreesFollowUnifiedSevenSystemSymmetryLadder() {
        val chords = listOf(
            testChordJson(root = 1, beat = 1.0, duration = 20.0, type = 5) // C major I held
        )
        val melody = listOf(
            MelodyNote(sd = "1", beat = 1.0, duration = 2.0, octave = 0, isRest = false),  // 1̂ steady -> Tetragonal
            MelodyNote(sd = "3", beat = 3.0, duration = 2.0, octave = 0, isRest = false),  // 3̂ ascending -> Trigonal (R)
            MelodyNote(sd = "4", beat = 5.0, duration = 2.0, octave = 0, isRest = false),  // 4̂ passing -> Monoclinic
            MelodyNote(sd = "#4", beat = 7.0, duration = 2.0, octave = 0, isRest = false), // #4̂ chromatic -> Triclinic
            MelodyNote(sd = "5", beat = 9.0, duration = 2.0, octave = 0, isRest = false)   // 5̂ stepwise -> Tetragonal
            // Beat 11..15: Melody rest -> Isometric
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(testSection("C", "major", chords), melody)
        val prefs = ConoscopicVisualPreferences(splitChordAndMelody = true)

        fun melCrystal(beat: Double): ReverseEngineeredCrystal {
            val frame = ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
                sectionData = data, beat = beat, globalTranspose = 0,
                useRelativeIonianContext = false, preferences = prefs
            )
            return CrystalReverseEngineer.invert(frame.opticalState)
        }

        assertEquals(CrystalSystem.TETRAGONAL, melCrystal(1.5).system)
        val m3 = melCrystal(3.5)
        assertEquals(CrystalSystem.TRIGONAL, m3.system)
        assertEquals("32 (R)", m3.pointGroup)
        assertEquals(CrystalSystem.MONOCLINIC, melCrystal(5.5).system)
        assertEquals(CrystalSystem.TRICLINIC, melCrystal(7.5).system)
        assertEquals(CrystalSystem.TETRAGONAL, melCrystal(9.5).system)
        assertEquals(CrystalSystem.ISOMETRIC, melCrystal(12.5).system)
    }

    @Test
    fun targetSystemLockEliminatesPhantomIntermediateSystemPopsDuringSpringTransition() {
        val data = ConoscopicHarmonicMapper.buildSectionData(
            testSection(
                "C", "major",
                listOf(
                    testChordJson(root = 1, beat = 1.0, type = 5), // I -> Tetragonal
                    testChordJson(root = 5, beat = 5.0, type = 7)  // V7 -> Monoclinic Azurite
                )
            ),
            emptyList()
        )
        val prefs = ConoscopicVisualPreferences(includeMelody = false)
        val startState = ConoscopicHarmonicMapper.targetChordFrameAtBeat(data, 1.5, 0, false, false, 0.5f, prefs).opticalState
        val targetState = ConoscopicHarmonicMapper.targetChordFrameAtBeat(data, 5.5, 0, false, false, 0.5f, prefs).opticalState

        val smoother = ConoscopicStateSmoother()
        val targetMut = ConoscopicMutableOpticalState().apply { copyFrom(targetState) }
        val smoothedMut = ConoscopicMutableOpticalState()
        val crystalOut = ReverseEngineeredCrystal()

        var now = 1_000_000_000L
        smoother.step(startState, now, bpm = 120.0, immediate = true)

        // Step across 30 frames of the I -> V7 glide: system & mineral must stay locked to Monoclinic Azurite
        var sawSmoothMidFlightTwoV = false
        repeat(30) {
            now += 16_666_667L
            smoother.stepInto(targetMut, now, bpm = 120.0, out = smoothedMut)
            CrystalReverseEngineer.invertMutableInto(smoothedMut, crystalOut, targetLockState = targetState)
            assertEquals("Must not pop through phantom intermediate systems", CrystalSystem.MONOCLINIC, crystalOut.system)
            assertEquals("Azurite", crystalOut.mineral.name)
            if (crystalOut.opticAxialAngle2VDeg in 8f..36f) {
                sawSmoothMidFlightTwoV = true
            }
        }
        assertTrue("Continuous 2V should still animate smoothly while system is locked", sawSmoothMidFlightTwoV)
    }

    @Test
    fun realCatalogSongsReachAllSevenCrystalSystemsWithValidMillerPlanes() {
        val candidates = listOf(
            File("../acquiring_data/catalog/harvested_songs.db"),
            File("../../acquiring_data/catalog/harvested_songs.db"),
            File("acquiring_data/catalog/harvested_songs.db")
        )
        val dbFile = candidates.firstOrNull { it.isFile }
        assumeTrue("harvested_songs.db not present locally", dbFile != null)

        val json = Json { ignoreUnknownKeys = true }
        val blobs = mutableListOf<ByteArray>()
        SQLiteDatabase.openDatabase(dbFile!!.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "SELECT data_blob FROM harvested_songs WHERE rowid % 250 = 0 LIMIT 80",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    blobs += cursor.getBlob(0)
                }
            }
        }
        assertTrue(blobs.isNotEmpty())

        val prefs = ConoscopicVisualPreferences(includeMelody = false)
        val counts = mutableMapOf<CrystalSystem, Int>()
        val out = ReverseEngineeredCrystal()

        for (blob in blobs) {
            val sections = json.decodeFromString<Map<String, ExtractedSection>>(DataUtils.decompress(blob))
            for (section in sections.values) {
                val facts = sectionPlaybackFacts(section)
                val data = ConoscopicHarmonicMapper.buildSectionData(section, facts.melody)
                for (chord in data.chords.take(12)) {
                    val frame = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                        sectionData = data,
                        beat = chord.startBeat + 0.05,
                        globalTranspose = 0,
                        isSimpleMode = false,
                        useRelativeIonianContext = false,
                        melodyChordBalance = 0.5f,
                        preferences = prefs
                    )
                    CrystalReverseEngineer.invertInto(frame.opticalState, out)
                    counts[out.system] = (counts[out.system] ?: 0) + 1
                    assertTrue(out.planeCount in 12..CRYSTAL_MAX_PLANES)
                    assertTrue(out.nAlpha <= out.nBeta + 1e-5f && out.nBeta <= out.nGamma + 1e-5f)
                }
            }
        }

        // All 7 crystal systems must be genuinely populated on real Hooktheory chords (zero dead systems!)
        for (sys in CrystalSystem.entries) {
            val n = counts[sys] ?: 0
            assertTrue("Expected real catalog chords to populate $sys (got $n; counts=$counts)", n > 0)
        }
    }
}
