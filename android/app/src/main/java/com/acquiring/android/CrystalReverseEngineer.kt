package com.acquiring.android

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Maximum number of crystallographic Miller-index half-space planes fed to the crystal raytracer. */
internal const val CRYSTAL_MAX_PLANES = 16

internal enum class ConoscopicStageMode(val label: String) {
    OPTICS("Optics"),
    CRYSTAL("Crystal"),
    BOTH("Both")
}

internal enum class CrystalVisualStyle(val label: String) {
    GEM_3D("3D Gem"),
    LATTICE("Lattice"),
    SPECIMEN("Specimen")
}

internal enum class CrystalSystem(
    val label: String,
    val shortLabel: String,
    val defaultPointGroup: String,
    val defaultBravais: String,
    val harmonicRoleLabel: String
) {
    ISOMETRIC("Isometric", "Cubic", "m3̄m", "cF", "Equilibrium"),
    TETRAGONAL("Tetragonal", "Tetrag.", "4/mmm", "tI", "Major Tonic"),
    TRIGONAL("Trigonal", "Trigon.", "32", "hP", "Tonic Color"),
    HEXAGONAL("Hexagonal", "Hexag.", "6/mmm", "hP", "Minor Tonic"),
    ORTHORHOMBIC("Orthorhombic", "Orthorh.", "mmm", "oP", "Predominant"),
    MONOCLINIC("Monoclinic", "Monocl.", "2/m", "mP", "Dominant"),
    TRICLINIC("Triclinic", "Triclin.", "1̄", "aP", "Altered Tension")
}

internal data class CrystalLatticeParameters(
    val a: Float,
    val b: Float,
    val c: Float,
    val alphaDeg: Float,
    val betaDeg: Float,
    val gammaDeg: Float
)

internal data class MineralSpecimenProfile(
    val key: String,
    val name: String,
    val formula: String,
    val system: CrystalSystem,
    val opticClass: String,
    val drawableResId: Int
)

/**
 * Authoritative forward crystal definition derived directly from musical harmony or melody,
 * driving both the 3D crystal renderer and the 2D conoscopic interference figure by construction
 * so both views always match (inversions only tilt the internal cut plate; extensions only add
 * plate thickness layers; beats only pulse brightness).
 */
@Immutable
internal data class HarmonicCrystalSpec(
    val system: CrystalSystem,
    val opticSign: Float,
    val opticHalfAngleDeg: Float,
    val birefringence: Float,
    val opticAxisDispersion: Float,
    val plateThicknessScale: Float,
    val cutTiltDeg: Float,
    val stageAngleDeg: Float,
    val viewRotationDeg: Float = 0f,
    val opticalActivityRad: Float = 0f,
    val isThirdlessDyad: Boolean = false,
    val mineral: MineralSpecimenProfile = CrystalReverseEngineer.mineralForSpec(
        system = system,
        opticSign = opticSign,
        twoVDeg = opticHalfAngleDeg * 2f,
        chirality = (opticalActivityRad / 0.85f).coerceIn(-1f, 1f),
        isThirdlessDyad = isThirdlessDyad,
        isCalciteHabit = system == CrystalSystem.HEXAGONAL && plateThicknessScale >= 1.25f
    )
)

/**
 * Complete crystallographic structure built from a forward [HarmonicCrystalSpec] or a standalone
 * [ConoscopicOpticalState]:
 * - Exact optical indicatrix refractive indices `(nAlpha, nBeta, nGamma)`
 * - Crystal system, point group, chirality, and Bravais lattice `(a, b, c; alpha, beta, gamma)`
 * - Normalized Miller-index convex polyhedron planes `(planeNx, planeNy, planeNz, planeD)`
 * - Cut-plate tilt (`cutTiltRad`) and extension thickness (`plateThicknessScale`) for internal 3D overlay
 * - 3D unit-cell corners (`24` floats) and `OA1`/`OA2` optic-axis unit vectors
 * - Curated real-world sign-accurate mineral species match (18 species)
 */
internal class ReverseEngineeredCrystal(
    var system: CrystalSystem = CrystalSystem.TETRAGONAL,
    var pointGroup: String = "4/mmm",
    var bravaisLattice: String = "tI",
    var habitName: String = "Dipyramidal Prism",
    var nAlpha: Float = 1.55f,
    var nBeta: Float = 1.55f,
    var nGamma: Float = 1.59f,
    var nAvg: Float = 1.57f,
    var opticAxialAngle2VDeg: Float = 0f,
    var opticSign: Float = 1f,
    var birefringence: Float = CONOSCOPIC_BASE_BIREFRINGENCE,
    var chirality: Float = 0f,
    var cutTiltRad: Float = 0f,
    var plateThicknessScale: Float = 1f,
    var lattice: CrystalLatticeParameters = CrystalLatticeParameters(1f, 1f, 1.45f, 90f, 90f, 90f),
    var mineral: MineralSpecimenProfile = CrystalReverseEngineer.DEFAULT_MINERAL,
    var planeCount: Int = 0,
    val planeNx: FloatArray = FloatArray(CRYSTAL_MAX_PLANES),
    val planeNy: FloatArray = FloatArray(CRYSTAL_MAX_PLANES),
    val planeNz: FloatArray = FloatArray(CRYSTAL_MAX_PLANES),
    val planeD: FloatArray = FloatArray(CRYSTAL_MAX_PLANES),
    /** 8 corners of the centered unit cell in crystal-local 3D space (x, y, z interleaved). */
    val unitCellCorners: FloatArray = FloatArray(24),
    /** Unit vectors of the two optical axes (coincident along Z for uniaxial crystals). */
    val opticAxis1: FloatArray = floatArrayOf(0f, 0f, 1f),
    val opticAxis2: FloatArray = floatArrayOf(0f, 0f, 1f)
)

/**
 * Inverse optical-mineralogy engine implementing Neumann's Principle:
 * transforms a live [ConoscopicOpticalState] `(2V, opticSign, Δn, ρ, θ, α, dispersion, lines)`
 * into its underlying 3D optical indicatrix, Bravais crystal lattice, reciprocal-lattice
 * Miller-index polyhedron, and closest real-world mineral specimen — supporting zero-allocation
 * reuse via [invertInto] for the 60 Hz draw loop (`SR-11`).
 */
internal object CrystalReverseEngineer {
    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    private const val RAD_TO_DEG = (180.0 / PI).toFloat()

    internal val MINERAL_PYROPE_GARNET = MineralSpecimenProfile(
        key = "pyrope_garnet",
        name = "Pyrope Garnet",
        formula = "Mg₃Al₂(SiO₄)₃",
        system = CrystalSystem.ISOMETRIC,
        opticClass = "Isotropic",
        drawableResId = R.drawable.crystal_specimen_pyrope_garnet
    )
    internal val MINERAL_FLUORITE = MineralSpecimenProfile(
        key = "fluorite",
        name = "Blue Fluorite",
        formula = "CaF₂",
        system = CrystalSystem.ISOMETRIC,
        opticClass = "Isotropic",
        drawableResId = R.drawable.crystal_specimen_fluorite
    )
    internal val MINERAL_ZIRCON = MineralSpecimenProfile(
        key = "zircon",
        name = "Hyacinth Zircon",
        formula = "ZrSiO₄",
        system = CrystalSystem.TETRAGONAL,
        opticClass = "Uniaxial (+)",
        drawableResId = R.drawable.crystal_specimen_zircon
    )
    internal val MINERAL_APOPHYLLITE = MineralSpecimenProfile(
        key = "apophyllite",
        name = "Apophyllite",
        formula = "KCa₄Si₈O₂₀(F,OH)·8H₂O",
        system = CrystalSystem.TETRAGONAL,
        opticClass = "Uniaxial (+/−)",
        drawableResId = R.drawable.crystal_specimen_apophyllite
    )
    internal val MINERAL_CITRINE = MineralSpecimenProfile(
        key = "citrine",
        name = "Citrine Quartz",
        formula = "SiO₂",
        system = CrystalSystem.TRIGONAL,
        opticClass = "Uniaxial (+) Chiral",
        drawableResId = R.drawable.crystal_specimen_citrine
    )
    internal val MINERAL_AMETHYST = MineralSpecimenProfile(
        key = "amethyst",
        name = "Amethyst Quartz",
        formula = "SiO₂",
        system = CrystalSystem.TRIGONAL,
        opticClass = "Uniaxial (+) Chiral",
        drawableResId = R.drawable.crystal_specimen_amethyst
    )
    internal val MINERAL_RUBY = MineralSpecimenProfile(
        key = "ruby",
        name = "Ruby Corundum",
        formula = "Al₂O₃",
        system = CrystalSystem.HEXAGONAL,
        opticClass = "Uniaxial (−)",
        drawableResId = R.drawable.crystal_specimen_ruby
    )
    internal val MINERAL_EMERALD = MineralSpecimenProfile(
        key = "emerald",
        name = "Emerald Beryl",
        formula = "Be₃Al₂Si₆O₁₈",
        system = CrystalSystem.HEXAGONAL,
        opticClass = "Uniaxial (−)",
        drawableResId = R.drawable.crystal_specimen_emerald
    )
    internal val MINERAL_AQUAMARINE = MineralSpecimenProfile(
        key = "aquamarine",
        name = "Aquamarine Beryl",
        formula = "Be₃Al₂Si₆O₁₈",
        system = CrystalSystem.HEXAGONAL,
        opticClass = "Uniaxial (−)",
        drawableResId = R.drawable.crystal_specimen_aquamarine
    )
    internal val MINERAL_CALCITE = MineralSpecimenProfile(
        key = "calcite",
        name = "Iceland Spar Calcite",
        formula = "CaCO₃",
        system = CrystalSystem.HEXAGONAL,
        opticClass = "Uniaxial (−)",
        drawableResId = R.drawable.crystal_specimen_calcite
    )
    internal val MINERAL_IMPERIAL_TOPAZ = MineralSpecimenProfile(
        key = "imperial_topaz",
        name = "Imperial Topaz",
        formula = "Al₂SiO₄(F,OH)₂",
        system = CrystalSystem.ORTHORHOMBIC,
        opticClass = "Biaxial (+)",
        drawableResId = R.drawable.crystal_specimen_imperial_topaz
    )
    internal val MINERAL_PERIDOT = MineralSpecimenProfile(
        key = "peridot",
        name = "Peridot",
        formula = "(Mg,Fe)₂SiO₄",
        system = CrystalSystem.ORTHORHOMBIC,
        opticClass = "Biaxial (+)",
        drawableResId = R.drawable.crystal_specimen_peridot
    )
    internal val MINERAL_TANZANITE = MineralSpecimenProfile(
        key = "tanzanite",
        name = "Tanzanite",
        formula = "Ca₂Al₃(SiO₄)₃(OH)",
        system = CrystalSystem.ORTHORHOMBIC,
        opticClass = "Biaxial (+)",
        drawableResId = R.drawable.crystal_specimen_tanzanite
    )
    internal val MINERAL_ARAGONITE = MineralSpecimenProfile(
        key = "aragonite",
        name = "Aragonite",
        formula = "CaCO₃",
        system = CrystalSystem.ORTHORHOMBIC,
        opticClass = "Biaxial (−)",
        drawableResId = R.drawable.crystal_specimen_aragonite
    )
    internal val MINERAL_KUNZITE = MineralSpecimenProfile(
        key = "kunzite",
        name = "Kunzite",
        formula = "LiAlSi₂O₆",
        system = CrystalSystem.MONOCLINIC,
        opticClass = "Biaxial (+)",
        drawableResId = R.drawable.crystal_specimen_kunzite
    )
    internal val MINERAL_AZURITE = MineralSpecimenProfile(
        key = "azurite",
        name = "Azurite",
        formula = "Cu₃(CO₃)₂(OH)₂",
        system = CrystalSystem.MONOCLINIC,
        opticClass = "Biaxial (+)",
        drawableResId = R.drawable.crystal_specimen_azurite
    )
    internal val MINERAL_MALACHITE = MineralSpecimenProfile(
        key = "malachite",
        name = "Malachite",
        formula = "Cu₂CO₃(OH)₂",
        system = CrystalSystem.MONOCLINIC,
        opticClass = "Biaxial (−)",
        drawableResId = R.drawable.crystal_specimen_malachite
    )
    internal val MINERAL_RHODONITE = MineralSpecimenProfile(
        key = "rhodonite",
        name = "Rhodonite",
        formula = "(Mn,Fe,Mg,Ca)SiO₃",
        system = CrystalSystem.TRICLINIC,
        opticClass = "Biaxial (+)",
        drawableResId = R.drawable.crystal_specimen_rhodonite
    )
    internal val MINERAL_KYANITE = MineralSpecimenProfile(
        key = "kyanite",
        name = "Kyanite",
        formula = "Al₂SiO₅",
        system = CrystalSystem.TRICLINIC,
        opticClass = "Biaxial (−)",
        drawableResId = R.drawable.crystal_specimen_kyanite
    )

    internal val DEFAULT_MINERAL: MineralSpecimenProfile = MINERAL_ZIRCON

    internal val ALL_MINERALS: List<MineralSpecimenProfile> = listOf(
        MINERAL_PYROPE_GARNET,
        MINERAL_FLUORITE,
        MINERAL_ZIRCON,
        MINERAL_APOPHYLLITE,
        MINERAL_CITRINE,
        MINERAL_AMETHYST,
        MINERAL_RUBY,
        MINERAL_EMERALD,
        MINERAL_AQUAMARINE,
        MINERAL_CALCITE,
        MINERAL_IMPERIAL_TOPAZ,
        MINERAL_PERIDOT,
        MINERAL_TANZANITE,
        MINERAL_ARAGONITE,
        MINERAL_KUNZITE,
        MINERAL_AZURITE,
        MINERAL_MALACHITE,
        MINERAL_RHODONITE,
        MINERAL_KYANITE
    )

    /** Convenience allocating wrapper for HUD summaries & unit tests. */
    fun invert(state: ConoscopicOpticalState): ReverseEngineeredCrystal =
        invertInto(state, ReverseEngineeredCrystal())

    /**
     * Zero-allocation crystal builder populating [out] in place from [state] (using its forward
     * [ConoscopicOpticalState.crystalSpec] directly whenever present).
     */
    fun invertInto(
        state: ConoscopicOpticalState,
        out: ReverseEngineeredCrystal
    ): ReverseEngineeredCrystal = invertCore(
        birefringenceRaw = state.birefringence,
        opticHalfAngleRad = state.opticHalfAngleRad,
        opticSignRaw = state.opticSign,
        cutTiltRad = state.cutTiltRad,
        opticalActivityRad = state.opticalActivityRad,
        thicknessScale = state.thicknessScale,
        overallIntensity = state.overallIntensity,
        lines = state.lines,
        out = out,
        forwardSpec = state.crystalSpec
    )

    /**
     * Zero-allocation crystal builder reading directly from a [ConoscopicMutableOpticalState]
     * scratch buffer inside the 60 Hz draw pass (`SR-11`).
     *
     * Uses the forward [HarmonicCrystalSpec] (from [targetLockState] or [state]) directly for
     * crystal system, mineral species, and chiral handedness — never guessing crystal identity
     * from `cutTilt` and never popping through phantom intermediate systems mid-transition.
     */
    fun invertMutableInto(
        state: ConoscopicMutableOpticalState,
        out: ReverseEngineeredCrystal,
        targetLockState: ConoscopicOpticalState? = null
    ): ReverseEngineeredCrystal = invertCore(
        birefringenceRaw = state.birefringence,
        opticHalfAngleRad = state.opticHalfAngleRad,
        opticSignRaw = state.opticSign,
        cutTiltRad = state.cutTiltRad,
        opticalActivityRad = state.opticalActivityRad,
        thicknessScale = state.thicknessScale,
        overallIntensity = state.overallIntensity,
        lines = state.lines,
        out = out,
        targetLockState = targetLockState,
        forwardSpec = targetLockState?.crystalSpec ?: state.crystalSpec
    )

    internal fun classifySystem(state: ConoscopicOpticalState): CrystalSystem {
        state.crystalSpec?.let { return it.system }
        val dn = state.birefringence.coerceIn(0f, 0.12f)
        val vRad = state.opticHalfAngleRad.coerceIn(0f, (PI / 4.0).toFloat())
        val twoVDeg = (vRad * 2f * RAD_TO_DEG).coerceIn(0f, 90f)
        val sign = if (state.opticSign >= 0f) 1f else -1f
        val absRho = abs(state.opticalActivityRad)
        val isRest = state.lines.isEmpty() || state.overallIntensity < 0.25f
        return classifySystemCore(
            isRest = isRest,
            twoVDeg = twoVDeg,
            dn = dn,
            sign = sign,
            absRho = absRho
        )
    }

    /**
     * Intrinsic crystal symmetry classification from optical indicatrix properties ONLY.
     * `cutTilt` describes how the plate is sliced, NEVER what the crystal is, so inversions
     * never alter crystal identity.
     */
    private fun classifySystemCore(
        isRest: Boolean,
        twoVDeg: Float,
        dn: Float,
        sign: Float,
        absRho: Float
    ): CrystalSystem = when {
        // 1. Isometric (48 ops): silence / isotropic zero birefringence (zero rings in 2D)
        isRest || dn <= 0.002f ->
            CrystalSystem.ISOMETRIC

        // 2. Trigonal Chiral (32 R/L): uniaxial with nonzero optical rotation (melody spiral on tonic)
        twoVDeg < 5.0f && absRho >= 0.10f ->
            CrystalSystem.TRIGONAL

        // 3. Tetragonal (4/mmm): uniaxial positive non-chiral (Major tonic I / thirdless I5)
        twoVDeg < 5.0f && sign >= 0f ->
            CrystalSystem.TETRAGONAL

        // 4. Hexagonal (6/mmm): uniaxial negative non-chiral (Minor tonic i)
        twoVDeg < 5.0f && sign < 0f ->
            CrystalSystem.HEXAGONAL

        // 5. Triclinic (1̄ / 1): extreme biaxial tension (dim7, ø7, augmented, Locrian i°, altered)
        twoVDeg >= 52.0f ->
            CrystalSystem.TRICLINIC

        // 6. Monoclinic (2/m): dominant / leading-tone tension (V, V7, vii°, V/x, Phrygian bII)
        twoVDeg >= 38.0f ->
            CrystalSystem.MONOCLINIC

        // 7. Orthorhombic (mmm): moderate biaxial (iii/vi/sus at ~16 deg, ii/IV/bVII at ~30 deg)
        else ->
            CrystalSystem.ORTHORHOMBIC
    }

    /**
     * Sign-accurate real-world mineral species matching on `(system, opticSign, 2V tier, thirdlessDyad)`:
     * every mineral matches BOTH its real crystallographic system and real optical sign (+ / −).
     */
    internal fun mineralForSpec(
        system: CrystalSystem,
        opticSign: Float,
        twoVDeg: Float = 0f,
        chirality: Float = 0f,
        isThirdlessDyad: Boolean = false,
        isCalciteHabit: Boolean = false
    ): MineralSpecimenProfile = when (system) {
        CrystalSystem.ISOMETRIC ->
            if (opticSign < 0f) MINERAL_FLUORITE else MINERAL_PYROPE_GARNET

        CrystalSystem.TETRAGONAL ->
            if (isThirdlessDyad) MINERAL_APOPHYLLITE else MINERAL_ZIRCON

        CrystalSystem.HEXAGONAL ->
            if (isCalciteHabit) MINERAL_CALCITE else MINERAL_EMERALD

        CrystalSystem.TRIGONAL ->
            if (chirality < -0.02f) MINERAL_AMETHYST else MINERAL_CITRINE

        CrystalSystem.ORTHORHOMBIC -> when {
            opticSign < 0f -> MINERAL_ARAGONITE
            twoVDeg < 22f -> MINERAL_TANZANITE
            else -> MINERAL_IMPERIAL_TOPAZ
        }

        CrystalSystem.MONOCLINIC ->
            if (opticSign < 0f) MINERAL_MALACHITE else MINERAL_AZURITE

        CrystalSystem.TRICLINIC ->
            if (opticSign < 0f) MINERAL_KYANITE else MINERAL_RHODONITE
    }

    private fun invertCore(
        birefringenceRaw: Float,
        opticHalfAngleRad: Float,
        opticSignRaw: Float,
        cutTiltRad: Float,
        opticalActivityRad: Float,
        thicknessScale: Float,
        overallIntensity: Float,
        lines: List<ConoscopicSpectralLine>,
        out: ReverseEngineeredCrystal,
        targetLockState: ConoscopicOpticalState? = null,
        forwardSpec: HarmonicCrystalSpec? = null
    ): ReverseEngineeredCrystal {
        val dn = birefringenceRaw.coerceIn(0f, 0.12f)
        val vRad = opticHalfAngleRad.coerceIn(0f, (PI / 4.0).toFloat())
        val twoVDeg = (vRad * 2f * RAD_TO_DEG).coerceIn(0f, 90f)
        val sign = if (opticSignRaw >= 0f) 1f else -1f
        val absRho = abs(opticalActivityRad)
        val chirality = (opticalActivityRad / 0.85f).coerceIn(-1f, 1f)
        val isRest = lines.isEmpty() || overallIntensity < 0.25f

        // 1. Exact Optical Indicatrix: nAlpha <= nBeta <= nGamma (strictly isotropic nAlpha == nGamma when dn == 0)
        val nAvg = (1.52f + 3.2f * dn).coerceIn(1.50f, 1.92f)
        val nAlpha = nAvg - 0.5f * dn
        val nGamma = nAvg + 0.5f * dn
        val sinV = sin(vRad.toDouble()).toFloat()
        val sin2V = (sinV * sinV).coerceIn(0f, 1f)
        val nBeta = if (sign >= 0f) {
            (nAlpha + dn * sin2V).coerceIn(nAlpha, nGamma)
        } else {
            (nGamma - dn * sin2V).coerceIn(nAlpha, nGamma)
        }

        // 2. Authoritative Crystal System & Mineral (from forwardSpec when present; pure optical fallback otherwise)
        val lockDn: Float
        val lockTwoVDeg: Float
        val lockSign: Float
        val lockAbsRho: Float
        val lockChirality: Float
        val system: CrystalSystem
        val mineral: MineralSpecimenProfile

        if (forwardSpec != null) {
            system = forwardSpec.system
            lockDn = forwardSpec.birefringence.coerceIn(0f, 0.12f)
            lockTwoVDeg = (forwardSpec.opticHalfAngleDeg * 2f).coerceIn(0f, 90f)
            lockSign = if (forwardSpec.opticSign >= 0f) 1f else -1f
            lockAbsRho = abs(forwardSpec.opticalActivityRad)
            lockChirality = (forwardSpec.opticalActivityRad / 0.85f).coerceIn(-1f, 1f)
            mineral = forwardSpec.mineral
        } else if (targetLockState != null) {
            lockDn = targetLockState.birefringence.coerceIn(0f, 0.12f)
            val lockVRad = targetLockState.opticHalfAngleRad.coerceIn(0f, (PI / 4.0).toFloat())
            lockTwoVDeg = (lockVRad * 2f * RAD_TO_DEG).coerceIn(0f, 90f)
            lockSign = if (targetLockState.opticSign >= 0f) 1f else -1f
            lockAbsRho = abs(targetLockState.opticalActivityRad)
            lockChirality = (targetLockState.opticalActivityRad / 0.85f).coerceIn(-1f, 1f)
            val lockLines = targetLockState.lines
            val lockRest = lockLines.isEmpty() || targetLockState.overallIntensity < 0.25f
            system = classifySystemCore(
                isRest = lockRest,
                twoVDeg = lockTwoVDeg,
                dn = lockDn,
                sign = lockSign,
                absRho = lockAbsRho
            )
            mineral = matchMineral(system, lockSign, lockChirality, lockDn, lockTwoVDeg, lockLines)
        } else {
            lockDn = dn
            lockTwoVDeg = twoVDeg
            lockSign = sign
            lockAbsRho = absRho
            lockChirality = chirality
            system = classifySystemCore(
                isRest = isRest,
                twoVDeg = twoVDeg,
                dn = dn,
                sign = sign,
                absRho = absRho
            )
            mineral = matchMineral(system, sign, chirality, dn, twoVDeg, lines)
        }

        val isCalciteHabit = system == CrystalSystem.HEXAGONAL &&
            (lockDn >= 0.050f || (forwardSpec != null && forwardSpec.plateThicknessScale >= 1.25f))
        val pointGroup = when (system) {
            CrystalSystem.ISOMETRIC -> "m3̄m"
            CrystalSystem.TETRAGONAL -> "4/mmm"
            CrystalSystem.TRIGONAL -> if (lockChirality >= 0f) "32 (R)" else "32 (L)"
            CrystalSystem.HEXAGONAL -> if (isCalciteHabit) "3̄m" else "6/mmm"
            CrystalSystem.ORTHORHOMBIC -> "mmm"
            CrystalSystem.MONOCLINIC -> if (lockAbsRho >= 0.28f) "2" else "2/m"
            CrystalSystem.TRICLINIC -> if (lockAbsRho >= 0.35f) "1" else "1̄"
        }

        val habitName = when (system) {
            CrystalSystem.ISOMETRIC -> "Cuboctahedral Gem"
            CrystalSystem.TETRAGONAL -> "Dipyramidal Prism"
            CrystalSystem.TRIGONAL -> if (lockChirality >= 0f) "Right Quartz Point" else "Left Quartz Point"
            CrystalSystem.HEXAGONAL -> if (isCalciteHabit) "Calcite Rhombohedron" else "Hexagonal Prism"
            CrystalSystem.ORTHORHOMBIC -> "Faceted Orthorhombic Gem"
            CrystalSystem.MONOCLINIC -> "Oblique Monoclinic Prism"
            CrystalSystem.TRICLINIC -> "Skewed Triclinic Blade"
        }

        // 3. Bravais Unit Cell Parameters (a, b, c; alpha, beta, gamma)
        // Extensions scale plate thickness -> taller crystal c-axis; intrinsic angles do NOT depend on cutTilt
        val plateScale = thicknessScale.coerceIn(0.60f, 2.10f)
        val cRatio = (1.16f + (plateScale - 0.67f) * 0.42f + dn * 4.5f).coerceIn(1.12f, 2.05f)
        val bRatio = (1.0f - (twoVDeg / 90f) * 0.28f).coerceIn(0.68f, 1.0f)

        val cellA = 1.0f
        val cellB: Float
        val cellC: Float
        val alphaDeg: Float
        val betaDeg: Float
        val gammaDeg: Float
        when (system) {
            CrystalSystem.ISOMETRIC -> {
                cellB = 1.0f; cellC = 1.0f
                alphaDeg = 90f; betaDeg = 90f; gammaDeg = 90f
            }

            CrystalSystem.TETRAGONAL -> {
                cellB = 1.0f; cellC = cRatio
                alphaDeg = 90f; betaDeg = 90f; gammaDeg = 90f
            }

            CrystalSystem.TRIGONAL, CrystalSystem.HEXAGONAL -> {
                cellB = 1.0f; cellC = cRatio
                alphaDeg = 90f; betaDeg = 90f; gammaDeg = 120f
            }

            CrystalSystem.ORTHORHOMBIC -> {
                cellB = bRatio; cellC = cRatio
                alphaDeg = 90f; betaDeg = 90f; gammaDeg = 90f
            }

            CrystalSystem.MONOCLINIC -> {
                cellB = bRatio; cellC = cRatio
                alphaDeg = 90f
                betaDeg = (102f + (twoVDeg - 38f).coerceAtLeast(0f) * 0.65f).coerceIn(100f, 118f)
                gammaDeg = 90f
            }

            CrystalSystem.TRICLINIC -> {
                cellB = (bRatio * 0.90f).coerceIn(0.62f, 0.94f)
                cellC = (cRatio * 1.08f).coerceIn(1.25f, 2.15f)
                alphaDeg = 78f
                betaDeg = (108f + (twoVDeg - 52f).coerceAtLeast(0f) * 0.65f).coerceIn(106f, 122f)
                gammaDeg = (90f + lockSign * 10f).coerceIn(76f, 104f)
            }
        }

        out.system = system
        out.pointGroup = pointGroup
        out.bravaisLattice = system.defaultBravais
        out.habitName = habitName
        out.nAlpha = nAlpha
        out.nBeta = nBeta
        out.nGamma = nGamma
        out.nAvg = nAvg
        out.opticAxialAngle2VDeg = twoVDeg
        out.opticSign = sign
        out.birefringence = dn
        out.chirality = lockChirality
        out.cutTiltRad = cutTiltRad
        out.plateThicknessScale = plateScale
        out.lattice = CrystalLatticeParameters(cellA, cellB, cellC, alphaDeg, betaDeg, gammaDeg)
        out.mineral = mineral

        // 5. Compute Direct & Reciprocal Lattice Basis -> Exact Miller-Index Half-Spaces + Unit Cell
        populateReciprocalPlanesAndCell(
            system = system,
            isCalciteHabit = isCalciteHabit,
            chirality = lockChirality,
            a = cellA,
            b = cellB,
            c = cellC,
            alphaDeg = alphaDeg,
            betaDeg = betaDeg,
            gammaDeg = gammaDeg,
            vRad = vRad,
            out = out
        )
        return out
    }

    internal fun matchMineral(
        system: CrystalSystem,
        lines: List<ConoscopicSpectralLine>
    ): MineralSpecimenProfile = matchMineral(
        system = system,
        opticSign = when (system) {
            CrystalSystem.HEXAGONAL -> -1f
            else -> 1f
        },
        chirality = 0f,
        dn = CONOSCOPIC_BASE_BIREFRINGENCE,
        twoVDeg = when (system) {
            CrystalSystem.MONOCLINIC -> 46f
            CrystalSystem.TRICLINIC -> 58f
            CrystalSystem.ORTHORHOMBIC -> 30f
            else -> 0f
        },
        lines = lines
    )

    internal fun matchMineral(
        system: CrystalSystem,
        opticSign: Float,
        chirality: Float,
        dn: Float,
        twoVDeg: Float,
        lines: List<ConoscopicSpectralLine>
    ): MineralSpecimenProfile {
        var rSum = 0f
        var gSum = 0f
        var bSum = 0f
        var wSum = 0f
        var allSodiumLike = lines.isNotEmpty()
        for (line in lines) {
            val w = line.weight.coerceAtLeast(0.01f)
            rSum += line.linearR * w
            gSum += line.linearG * w
            bSum += line.linearB * w
            wSum += w
            if (!(line.linearR > 0.70f && line.linearG > 0.30f && line.linearB < 0.22f)) {
                allSodiumLike = false
            }
        }
        val r = if (wSum > 0f) rSum / wSum else 1f
        val b = if (wSum > 0f) bSum / wSum else 0.2f
        val singleLineCool = !allSodiumLike && lines.size == 1 && b > r * 0.96f

        return when (system) {
            CrystalSystem.ISOMETRIC ->
                if (opticSign < 0f || singleLineCool) MINERAL_FLUORITE else MINERAL_PYROPE_GARNET

            CrystalSystem.TETRAGONAL ->
                if (dn < 0.021f || singleLineCool) MINERAL_APOPHYLLITE else MINERAL_ZIRCON

            CrystalSystem.TRIGONAL ->
                if (chirality < -0.02f || (abs(chirality) <= 0.02f && (singleLineCool || opticSign < 0f))) {
                    MINERAL_AMETHYST
                } else {
                    MINERAL_CITRINE
                }

            CrystalSystem.HEXAGONAL ->
                if (dn >= 0.050f) MINERAL_CALCITE else MINERAL_EMERALD

            CrystalSystem.ORTHORHOMBIC -> when {
                opticSign < 0f -> MINERAL_ARAGONITE
                twoVDeg < 22f -> MINERAL_TANZANITE
                else -> MINERAL_IMPERIAL_TOPAZ
            }

            CrystalSystem.MONOCLINIC ->
                if (opticSign < 0f) MINERAL_MALACHITE else MINERAL_AZURITE

            CrystalSystem.TRICLINIC ->
                if (opticSign < 0f || singleLineCool) MINERAL_KYANITE else MINERAL_RHODONITE
        }
    }

    private fun populateReciprocalPlanesAndCell(
        system: CrystalSystem,
        isCalciteHabit: Boolean,
        chirality: Float,
        a: Float,
        b: Float,
        c: Float,
        alphaDeg: Float,
        betaDeg: Float,
        gammaDeg: Float,
        vRad: Float,
        out: ReverseEngineeredCrystal
    ) {
        val alpha = alphaDeg * DEG_TO_RAD
        val beta = betaDeg * DEG_TO_RAD
        val gamma = gammaDeg * DEG_TO_RAD

        val cosA = cos(alpha.toDouble()).toFloat()
        val cosB = cos(beta.toDouble()).toFloat()
        val cosG = cos(gamma.toDouble()).toFloat()
        val sinG = sin(gamma.toDouble()).toFloat().coerceAtLeast(0.15f)

        // Direct basis vectors aVec, bVec, cVec in Cartesian crystal coordinates
        val ax = a; val ay = 0f; val az = 0f
        val bx = b * cosG; val by = b * sinG; val bz = 0f
        val cx = c * cosB
        val cy = c * (cosA - cosB * cosG) / sinG
        val czSq = max(0.04f, c * c - cx * cx - cy * cy)
        val cz = sqrt(czSq)

        // Cross products for exact reciprocal basis: a* = (b x c) / V, etc.
        val bcx = by * cz - bz * cy
        val bcy = bz * cx - bx * cz
        val bcz = bx * cy - by * cx
        val vol = (ax * bcx + ay * bcy + az * bcz).let { if (abs(it) < 1e-4f) 1f else it }
        val invVol = 1f / vol

        val aStarX = bcx * invVol; val aStarY = bcy * invVol; val aStarZ = bcz * invVol
        val bStarX = (cy * az - cz * ay) * invVol
        val bStarY = (cz * ax - cx * az) * invVol
        val bStarZ = (cx * ay - cy * ax) * invVol
        val cStarX = (ay * bz - az * by) * invVol
        val cStarY = (az * bx - ax * bz) * invVol
        val cStarZ = (ax * by - ay * bx) * invVol

        // Populate centered unit cell 8 corners scaled to ~0.46 radius for Lattice overlay
        val maxDim = max(a, max(b, c)).coerceAtLeast(1f)
        val cellScale = 0.56f / maxDim
        var cornerIdx = 0
        for (iz in 0..1) {
            val fz = iz - 0.5f
            for (iy in 0..1) {
                val fy = iy - 0.5f
                for (ix in 0..1) {
                    val fx = ix - 0.5f
                    out.unitCellCorners[cornerIdx++] = (fx * ax + fy * bx + fz * cx) * cellScale
                    out.unitCellCorners[cornerIdx++] = (fx * ay + fy * by + fz * cy) * cellScale
                    out.unitCellCorners[cornerIdx++] = (fx * az + fy * bz + fz * cz) * cellScale
                }
            }
        }

        // Exact 2V optic-axis unit vectors in the XZ plane around crystal optic normal Z
        val sinV = sin(vRad.toDouble()).toFloat()
        val cosV = cos(vRad.toDouble()).toFloat()
        out.opticAxis1[0] = sinV; out.opticAxis1[1] = 0f; out.opticAxis1[2] = cosV
        out.opticAxis2[0] = -sinV; out.opticAxis2[1] = 0f; out.opticAxis2[2] = cosV

        var count = 0
        fun addMillerPlane(h: Float, k: Float, l: Float, dist: Float) {
            if (count >= CRYSTAL_MAX_PLANES) return
            val gx = h * aStarX + k * bStarX + l * cStarX
            val gy = h * aStarY + k * bStarY + l * cStarY
            val gz = h * aStarZ + k * bStarZ + l * cStarZ
            val len = sqrt(gx * gx + gy * gy + gz * gz)
            if (len < 1e-5f) return
            val inv = 1f / len
            out.planeNx[count] = gx * inv
            out.planeNy[count] = gy * inv
            out.planeNz[count] = gz * inv
            out.planeD[count] = dist.coerceAtLeast(0.16f)
            count++
        }

        // Elongation scales length along c vs width smoothly inside unit sphere
        val heightFactor = (0.64f + (c - 1.0f) * 0.14f).coerceIn(0.60f, 0.80f)
        val widthFactor = (0.48f - (c - 1.0f) * 0.08f).coerceIn(0.36f, 0.50f)

        when (system) {
            CrystalSystem.ISOMETRIC -> {
                // Cuboctahedral / truncated octahedron (Garnet / Fluorite): 8 {111} + 6 {100} = 14 faces
                val dOct = 0.62f
                val dCube = 0.72f
                addMillerPlane(1f, 1f, 1f, dOct); addMillerPlane(-1f, 1f, 1f, dOct)
                addMillerPlane(1f, -1f, 1f, dOct); addMillerPlane(-1f, -1f, 1f, dOct)
                addMillerPlane(1f, 1f, -1f, dOct); addMillerPlane(-1f, 1f, -1f, dOct)
                addMillerPlane(1f, -1f, -1f, dOct); addMillerPlane(-1f, -1f, -1f, dOct)
                addMillerPlane(1f, 0f, 0f, dCube); addMillerPlane(-1f, 0f, 0f, dCube)
                addMillerPlane(0f, 1f, 0f, dCube); addMillerPlane(0f, -1f, 0f, dCube)
                addMillerPlane(0f, 0f, 1f, dCube); addMillerPlane(0f, 0f, -1f, dCube)
            }

            CrystalSystem.TETRAGONAL -> {
                // Zircon / Apophyllite: 4 {100} + 4 {110} + 8 {101}/{011} dipyramids = 16 faces
                val w = widthFactor
                val wChamf = w * 1.08f
                val dPyr = heightFactor * 0.78f
                addMillerPlane(1f, 0f, 0f, w); addMillerPlane(-1f, 0f, 0f, w)
                addMillerPlane(0f, 1f, 0f, w); addMillerPlane(0f, -1f, 0f, w)
                addMillerPlane(1f, 1f, 0f, wChamf); addMillerPlane(-1f, 1f, 0f, wChamf)
                addMillerPlane(1f, -1f, 0f, wChamf); addMillerPlane(-1f, -1f, 0f, wChamf)
                addMillerPlane(1f, 0f, 1f, dPyr); addMillerPlane(-1f, 0f, 1f, dPyr)
                addMillerPlane(0f, 1f, 1f, dPyr); addMillerPlane(0f, -1f, 1f, dPyr)
                addMillerPlane(1f, 0f, -1f, dPyr); addMillerPlane(-1f, 0f, -1f, dPyr)
                addMillerPlane(0f, 1f, -1f, dPyr); addMillerPlane(0f, -1f, -1f, dPyr)
            }

            CrystalSystem.TRIGONAL -> {
                // Chiral doubly-terminated Quartz (32): 6 prism + 6 top r/z + 3 bottom r + 1 chiral s-bevel = 16 faces
                val w = widthFactor * 0.96f
                val dR = heightFactor * 0.74f
                val dZ = dR + 0.045f
                addMillerPlane(1f, 0f, 0f, w); addMillerPlane(0f, 1f, 0f, w)
                addMillerPlane(-1f, 1f, 0f, w); addMillerPlane(-1f, 0f, 0f, w)
                addMillerPlane(0f, -1f, 0f, w); addMillerPlane(1f, -1f, 0f, w)
                // Positive r {10-11} & negative z {01-11} rhombohedral pyramid faces
                addMillerPlane(1f, 0f, 1f, dR); addMillerPlane(-1f, 1f, 1f, dR); addMillerPlane(0f, -1f, 1f, dR)
                addMillerPlane(0f, 1f, 1f, dZ); addMillerPlane(-1f, 0f, 1f, dZ); addMillerPlane(1f, -1f, 1f, dZ)
                // Bottom 3-fold rhombohedron termination
                addMillerPlane(-1f, 0f, -1f, dR); addMillerPlane(1f, -1f, -1f, dR); addMillerPlane(0f, 1f, -1f, dR)
                // Enantiomorphous right/left chiral trapezohedron bevel {51-61} / {15-61}
                val chSign = if (chirality >= 0f) 1f else -1f
                addMillerPlane(1.4f, 0.45f * chSign, 0.85f, dR * 0.94f)
            }

            CrystalSystem.HEXAGONAL -> {
                if (isCalciteHabit) {
                    // Calcite high-birefringence rhombohedron {10-11} + subtle prism bevels = 12 faces
                    val dRhomb = 0.56f
                    addMillerPlane(1f, 0f, 0.85f, dRhomb); addMillerPlane(-1f, 1f, 0.85f, dRhomb); addMillerPlane(0f, -1f, 0.85f, dRhomb)
                    addMillerPlane(-1f, 0f, -0.85f, dRhomb); addMillerPlane(1f, -1f, -0.85f, dRhomb); addMillerPlane(0f, 1f, -0.85f, dRhomb)
                    val wSoft = 0.62f
                    addMillerPlane(1f, 0f, 0f, wSoft); addMillerPlane(0f, 1f, 0f, wSoft); addMillerPlane(-1f, 1f, 0f, wSoft)
                    addMillerPlane(-1f, 0f, 0f, wSoft); addMillerPlane(0f, -1f, 0f, wSoft); addMillerPlane(1f, -1f, 0f, wSoft)
                } else {
                    // Emerald / Aquamarine / Ruby: 6 hexagonal prism + 2 basal pinacoids + 6 edge bevels = 14 faces
                    val w = widthFactor * 1.04f
                    val h = heightFactor
                    val dBev = h * 0.88f
                    addMillerPlane(1f, 0f, 0f, w); addMillerPlane(0f, 1f, 0f, w)
                    addMillerPlane(-1f, 1f, 0f, w); addMillerPlane(-1f, 0f, 0f, w)
                    addMillerPlane(0f, -1f, 0f, w); addMillerPlane(1f, -1f, 0f, w)
                    addMillerPlane(0f, 0f, 1f, h); addMillerPlane(0f, 0f, -1f, h)
                    addMillerPlane(1f, 0f, 1f, dBev); addMillerPlane(-1f, 1f, 1f, dBev); addMillerPlane(0f, -1f, 1f, dBev)
                    addMillerPlane(-1f, 0f, -1f, dBev); addMillerPlane(1f, -1f, -1f, dBev); addMillerPlane(0f, 1f, -1f, dBev)
                }
            }

            CrystalSystem.ORTHORHOMBIC -> {
                // Topaz / Peridot / Tanzanite: 4 {110} + 2 {010} + 4 {011} + 4 {101} = 14 faces
                val w = widthFactor * 1.02f
                val wSide = w * (0.86f + 0.14f * b)
                val dDome = heightFactor * 0.82f
                val dPyr = heightFactor * 0.86f
                addMillerPlane(1f, 1f, 0f, w); addMillerPlane(-1f, 1f, 0f, w)
                addMillerPlane(1f, -1f, 0f, w); addMillerPlane(-1f, -1f, 0f, w)
                addMillerPlane(0f, 1f, 0f, wSide); addMillerPlane(0f, -1f, 0f, wSide)
                addMillerPlane(0f, 1f, 1f, dDome); addMillerPlane(0f, -1f, 1f, dDome)
                addMillerPlane(0f, 1f, -1f, dDome); addMillerPlane(0f, -1f, -1f, dDome)
                addMillerPlane(1f, 0f, 1f, dPyr); addMillerPlane(-1f, 0f, 1f, dPyr)
                addMillerPlane(1f, 0f, -1f, dPyr); addMillerPlane(-1f, 0f, -1f, dPyr)
            }

            CrystalSystem.MONOCLINIC -> {
                // Azurite / Kunzite: oblique monoclinic prism with slanted {001} pinacoid = 14 faces
                val w = widthFactor * 0.96f
                val wSide = w * 0.88f
                val h = heightFactor * 0.96f
                val dSlope = heightFactor * 0.84f
                addMillerPlane(1f, 1f, 0f, w); addMillerPlane(-1f, 1f, 0f, w)
                addMillerPlane(1f, -1f, 0f, w); addMillerPlane(-1f, -1f, 0f, w)
                addMillerPlane(0f, 1f, 0f, wSide); addMillerPlane(0f, -1f, 0f, wSide)
                addMillerPlane(1f, 0f, 0f, w * 1.04f); addMillerPlane(-1f, 0f, 0f, w * 1.04f)
                addMillerPlane(0f, 0f, 1f, h); addMillerPlane(0f, 0f, -1f, h)
                addMillerPlane(1f, 0f, 1f, dSlope); addMillerPlane(-1f, 0f, -1f, dSlope)
                addMillerPlane(0f, 1f, 1f, dSlope * 1.02f); addMillerPlane(0f, -1f, -1f, dSlope * 1.02f)
            }

            CrystalSystem.TRICLINIC -> {
                // Kyanite / Rhodonite: flattened doubly-inclined triclinic blade = 14 faces
                val wThin = widthFactor * 0.72f
                val wBroad = widthFactor * 1.18f
                val wEdge = widthFactor * 1.06f
                val hBlade = (heightFactor * 1.06f).coerceAtMost(0.84f)
                val dTip = heightFactor * 0.86f
                addMillerPlane(1f, 0f, 0f, wThin); addMillerPlane(-1f, 0f, 0f, wThin)
                addMillerPlane(0f, 1f, 0f, wBroad); addMillerPlane(0f, -1f, 0f, wBroad)
                addMillerPlane(1f, 1f, 0f, wEdge); addMillerPlane(-1f, -1f, 0f, wEdge)
                addMillerPlane(1f, -1f, 0f, wEdge * 1.08f); addMillerPlane(-1f, 1f, 0f, wEdge * 1.08f)
                addMillerPlane(0f, 0f, 1f, hBlade); addMillerPlane(0f, 0f, -1f, hBlade)
                addMillerPlane(1f, 1f, 1f, dTip); addMillerPlane(-1f, -1f, -1f, dTip)
                addMillerPlane(1f, -1f, 1f, dTip * 1.05f); addMillerPlane(-1f, 1f, -1f, dTip * 1.05f)
            }
        }
        out.planeCount = count
    }
}
