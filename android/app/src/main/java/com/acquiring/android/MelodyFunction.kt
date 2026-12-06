package com.acquiring.android

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs

internal data class MelodyFunctionChordTone(
    val pitchClass: Int,
    val label: String
)

internal data class MelodyFunctionInput(
    val currentPitch: SpelledPitch?,
    val scaleDegreeLabel: String,
    val key: KeyInfo,
    val chordTones: List<MelodyFunctionChordTone>?,
    val previousPitch: SpelledPitch? = null,
    val nextPitch: SpelledPitch? = null,
    val previousIsCurrentChordTone: Boolean = false,
    val nextIsCurrentChordTone: Boolean = false,
    val currentWasPreviousChordTone: Boolean = false,
    val currentWillBeNextChordTone: Boolean = false,
    val arrivedBeforeNextChord: Boolean = false,
    val heldAcrossChordChange: Boolean = false,
    val chordChangesDuringNote: Int = 0
)

internal enum class MelodyFunctionTone {
    NEUTRAL,
    STABLE,
    LEANING,
    MOVING,
    OUTSIDE
}

internal data class MelodyFunctionDescription(
    val title: String,
    val detail: String,
    val tone: MelodyFunctionTone
)

internal fun describeMelodyFunction(input: MelodyFunctionInput): MelodyFunctionDescription {
    val current = input.currentPitch
        ?: return MelodyFunctionDescription(
            "Rest",
            "No melody note right now.",
            MelodyFunctionTone.NEUTRAL
        )
    val currentPc = current.pitchClass()
    val chordTones = input.chordTones
        ?: return MelodyFunctionDescription(
            title = scaleDegreeTitle(input.scaleDegreeLabel),
            detail = "No chord under this note. It is ${spokenScaleDegree(input.scaleDegreeLabel)} in the key.",
            tone = scaleDegreeTone(input.scaleDegreeLabel)
        )
    val chordTone = chordTones.firstOrNull { it.pitchClass == currentPc }
    if (chordTone != null) {
        return describeChordMember(chordTone.label, input, currentPc)
    }

    val chromaticPrefix = if (isPitchInKey(currentPc, input.key)) "" else "Chromatic "
    val previous = input.previousPitch
    val next = input.nextPitch
    val previousMovement = previous?.let { melodicMovement(it, current) }
    val nextMovement = next?.let { melodicMovement(current, it) }

    if (input.currentWillBeNextChordTone && input.arrivedBeforeNextChord) {
        return moving(
            roleTitle(chromaticPrefix, "Anticipation"),
            "You are early. This note belongs to the next chord."
        )
    }

    if (input.currentWasPreviousChordTone && input.heldAcrossChordChange) {
        if (nextMovement?.isStep == true) {
            return if (nextMovement.direction < 0) {
                moving(
                    roleTitle(chromaticPrefix, "Suspension"),
                    "This note was in the previous chord. Let it fall by step."
                )
            } else {
                moving(
                    roleTitle(chromaticPrefix, "Retardation"),
                    "This note was in the previous chord. Let it rise by step."
                )
            }
        }
        return moving(
            roleTitle(chromaticPrefix, "Held over"),
            "The chord changed under a note you are still holding."
        )
    }

    if (
        previous != null &&
        next != null &&
        previous.pitchClass() == next.pitchClass() &&
        previousMovement?.isStep == true &&
        nextMovement?.isStep == true
    ) {
        val direction = if (previousMovement.direction > 0) "Upper" else "Lower"
        return moving(
            roleTitle(chromaticPrefix, "$direction neighbor"),
            "Step away and come back. Do not settle here."
        )
    }

    if (
        previousMovement?.isStep == true &&
        nextMovement?.isStep == true &&
        previousMovement.direction == nextMovement.direction &&
        input.previousIsCurrentChordTone &&
        input.nextIsCurrentChordTone
    ) {
        val direction = if (nextMovement.direction > 0) "upward" else "downward"
        return moving(
            roleTitle(chromaticPrefix, "Passing tone"),
            "Keep moving $direction. This note connects the chord tones on either side."
        )
    }

    if (
        previousMovement?.isLeap == true &&
        nextMovement?.isStep == true &&
        previousMovement.direction != nextMovement.direction &&
        input.nextIsCurrentChordTone
    ) {
        return moving(
            roleTitle(chromaticPrefix, "Appoggiatura"),
            "You leapt onto a tension. Step off it onto the chord tone."
        )
    }

    if (
        previousMovement?.isStep == true &&
        nextMovement?.isLeap == true &&
        previousMovement.direction != nextMovement.direction &&
        input.previousIsCurrentChordTone
    ) {
        return moving(
            roleTitle(chromaticPrefix, "Escape tone"),
            "A short step off the chord, then a leap onward."
        )
    }

    if (
        next != null &&
        next.chromaticPosition - current.chromaticPosition == 1 &&
        input.nextIsCurrentChordTone
    ) {
        return moving(
            roleTitle(chromaticPrefix, "Leading tone"),
            "A half step under the next note. Let it rise."
        )
    }

    if (input.chordChangesDuringNote > 1) {
        return moving(
            roleTitle(chromaticPrefix, "Pedal tone"),
            "The melody holds still while the chords move."
        )
    }

    return MelodyFunctionDescription(
        roleTitle(chromaticPrefix, "Color tone"),
        "This note is outside the chord. Hear it against the root, then follow the melody.",
        MelodyFunctionTone.OUTSIDE
    )
}

private fun moving(title: String, detail: String): MelodyFunctionDescription =
    MelodyFunctionDescription(title, detail, MelodyFunctionTone.MOVING)

private fun roleTitle(prefix: String, role: String): String =
    if (prefix.isEmpty()) role else prefix + role.replaceFirstChar(Char::lowercase)

private fun describeChordMember(
    chordLabel: String,
    input: MelodyFunctionInput,
    currentPc: Int
): MelodyFunctionDescription {
    val degree = chordLabel.filter(Char::isDigit).toIntOrNull()
    val memberName = when (degree) {
        1 -> "root"
        2 -> "second"
        3 -> "third"
        4 -> "fourth"
        5 -> "fifth"
        6 -> "sixth"
        7 -> "seventh"
        8 -> "octave"
        9 -> "ninth"
        10 -> "tenth"
        11 -> "eleventh"
        13 -> "thirteenth"
        else -> "tone"
    }
    val title = "Chord ${if (memberName == "tone") "tone" else memberName}"
    val keyDegree = input.scaleDegreeLabel.filter(Char::isDigit).toIntOrNull()
    val tonicPc = SpelledPitch.parse(input.key.tonic, 4)?.pitchClass()
    val nextPc = input.nextPitch?.pitchClass()
    val keyAdvice = when {
        tonicPc != null && Math.floorMod(tonicPc - currentPc, 12) == 1 -> {
            val resolution = if (nextPc == tonicPc) " The next note does." else ""
            " This is also the leading tone of the key. Let it rise a half step to 1.$resolution"
        }
        keyDegree == 4 && isPitchInKey(currentPc, input.key) -> {
            val thirdPc = scalePitchClass(input.key, 3)
            val resolution = if (nextPc == thirdPc) " The next note does." else ""
            " This is 4 in the key. It wants to fall to 3.$resolution"
        }
        keyDegree in setOf(1, 3, 5) && isPitchInKey(currentPc, input.key) ->
            " It is home in the chord and in the key."
        else -> ""
    }
    val action = when (degree) {
        1, 3, 5 -> "Sit on this."
        4 -> "Lean on this. It belongs to the chord and wants to fall to the third."
        7, 9, 11, 13 -> "Lean on this. It belongs to the chord and wants to move."
        else -> "This note belongs to the chord."
    }
    val tone = when {
        keyAdvice.contains("leading tone") || keyAdvice.contains("wants to fall to 3") ->
            MelodyFunctionTone.MOVING
        degree in setOf(1, 3, 5) -> MelodyFunctionTone.STABLE
        else -> MelodyFunctionTone.LEANING
    }
    return MelodyFunctionDescription(title, action + keyAdvice, tone)
}

private fun scaleDegreeTone(label: String): MelodyFunctionTone = when (
    label.filter(Char::isDigit).toIntOrNull()
) {
    1, 3, 5 -> MelodyFunctionTone.STABLE
    2, 4, 6, 7 -> MelodyFunctionTone.MOVING
    else -> MelodyFunctionTone.NEUTRAL
}

private data class MelodicMovement(
    val direction: Int,
    val isStep: Boolean,
    val isLeap: Boolean
)

private fun melodicMovement(from: SpelledPitch, to: SpelledPitch): MelodicMovement {
    val staffDistance = abs(to.staffPosition - from.staffPosition)
    val direction = (to.chromaticPosition - from.chromaticPosition).compareTo(0)
    return MelodicMovement(
        direction = direction,
        isStep = staffDistance == 1,
        isLeap = staffDistance >= 2
    )
}

internal fun spokenMelodyFunction(description: MelodyFunctionDescription): String? {
    if (description.title == "Rest") return null
    val chromatic = description.title.startsWith("Chromatic ")
    val role = description.title.removePrefix("Chromatic ").replaceFirstChar { it.uppercase() }
    val words = when (role) {
        "Passing tone" -> if (chromatic) "chromatic passing" else "passing"
        "Upper neighbor", "Lower neighbor" -> role.lowercase()
        "Color tone" -> if (chromatic) "chromatic color" else "color"
        "Escape tone" -> "escape"
        "Leading tone" -> "leading"
        "Pedal tone" -> "pedal"
        "Held over" -> "held over"
        "Chord octave" -> "root"
        "Chord tenth" -> "third"
        else -> when {
            role.startsWith("Chord ") -> role.removePrefix("Chord ").lowercase()
            role.startsWith("Scale degree ") -> spokenDegreeNumber(role.removePrefix("Scale degree "))
            else -> role.lowercase()
        }
    }
    return words?.takeIf { it.isNotEmpty() && it.split(" ").size <= 2 }
}

internal fun isSpokenMelodyChordTone(cue: String): Boolean = cue in setOf(
    "root", "second", "third", "fourth", "fifth", "sixth",
    "seventh", "ninth", "eleventh", "thirteenth"
)

private fun spokenDegreeNumber(number: String): String? = when (number) {
    "1" -> "one"
    "2" -> "two"
    "3" -> "three"
    "4" -> "four"
    "5" -> "five"
    "6" -> "six"
    "7" -> "seven"
    else -> null
}

private fun scaleDegreeTitle(label: String): String =
    "Scale degree ${label.filter(Char::isDigit).ifEmpty { label }}"

private fun spokenScaleDegree(label: String): String =
    "scale degree ${label.filter(Char::isDigit).ifEmpty { label }}"

private fun scalePitchClass(key: KeyInfo, degree: Int): Int? =
    MusicTheory.resolveScaleDegreePitch(degree.toString(), 0, key)?.pitchClass()

private fun isPitchInKey(pitchClass: Int, key: KeyInfo): Boolean =
    (1..7).any { scalePitchClass(key, it) == pitchClass }

private fun SpelledPitch.pitchClass(): Int = Math.floorMod(chromaticPosition, 12)

/** Pre-sorted section index that avoids re-sorting notes/chords and re-running ChordInterpreter per melody note. */
internal class MelodyFunctionIndex(
    private val section: ExtractedSection,
    melody: List<MelodyNote>
) {
    private data class TimedChordContext(
        val sourceIndex: Int,
        val onset: Double,
        val duration: Double,
        val chord: JsonObject
    )

    private val orderedNotes: List<MelodyNote> = melody.withIndex()
        .sortedWith(
            compareBy<IndexedValue<MelodyNote>> { normalizePlaybackBeat(it.value.beat) }
                .thenBy { it.index }
        )
        .map { it.value }

    private val noteIndexByIdentity = java.util.IdentityHashMap<MelodyNote, Int>(orderedNotes.size).apply {
        orderedNotes.forEachIndexed { idx, note -> put(note, idx) }
    }

    private val orderedChords: List<TimedChordContext> = section.chords.mapIndexed { index, chord ->
        TimedChordContext(
            sourceIndex = index,
            onset = normalizePlaybackBeat((chord["beat"] as? JsonPrimitive)?.doubleOrNull ?: 1.0),
            duration = (chord["duration"] as? JsonPrimitive)?.doubleOrNull ?: 1.0,
            chord = chord
        )
    }.sortedWith(compareBy<TimedChordContext> { it.onset }.thenBy { it.sourceIndex })

    private val chordIndexByIdentity = java.util.IdentityHashMap<JsonObject, Int>(orderedChords.size).apply {
        orderedChords.forEachIndexed { idx, ctx -> put(ctx.chord, idx) }
    }

    private val cachedChordTones = arrayOfNulls<List<MelodyFunctionChordTone>>(orderedChords.size)
    private val computedChordTones = BooleanArray(orderedChords.size)

    private fun tonesAt(chordIndex: Int): List<MelodyFunctionChordTone>? {
        if (chordIndex !in orderedChords.indices) return null
        if (computedChordTones[chordIndex]) return cachedChordTones[chordIndex]
        computedChordTones[chordIndex] = true
        val event = orderedChords[chordIndex]
        val chord = event.chord
        val isRest = (chord["isRest"] as? JsonPrimitive)?.booleanOrNull == true ||
            (chord["rest"] as? JsonPrimitive)?.booleanOrNull == true
        if (isRest) {
            cachedChordTones[chordIndex] = null
            return null
        }
        val interpretation = ChordInterpreter.interpret(chord, section.getKeyAtBeat(event.onset))
        val tones = interpretation.midi.mapIndexed { index, midi ->
            MelodyFunctionChordTone(Math.floorMod(midi, 12), interpretation.toneLabels.getOrElse(index) { "" })
        }
        cachedChordTones[chordIndex] = tones
        return tones
    }

    private fun connectedPitch(index: Int): SpelledPitch? {
        val adjacent = orderedNotes.getOrNull(index)
            ?.takeUnless { it.isRest || it.duration <= 0.0 }
            ?: return null
        return MusicTheory.resolveScaleDegreePitch(
            adjacent.sd,
            adjacent.octave,
            section.getKeyAtBeat(normalizePlaybackBeat(adjacent.beat))
        )
    }

    fun buildInput(activeNote: MelodyNote?, activeChord: JsonObject?): MelodyFunctionInput {
        val note = activeNote?.takeUnless { it.isRest || it.duration <= 0.0 }
        val key = note?.let { section.getKeyAtBeat(normalizePlaybackBeat(it.beat)) }
            ?: section.getKeyAtBeat(1.0)
        val notePitch = note?.let {
            MusicTheory.resolveScaleDegreePitch(it.sd, it.octave, key)
        }
        if (note == null || notePitch == null) {
            return MelodyFunctionInput(null, "", key, emptyList())
        }

        val activeIndex = noteIndexByIdentity[activeNote]
            ?: orderedNotes.indexOfFirst { it == activeNote }
        val previousPitch = connectedPitch(activeIndex - 1)
        val nextPitch = connectedPitch(activeIndex + 1)

        val currentChordIndex = activeChord?.let { chordIndexByIdentity[it] }
            ?: if (activeChord != null) orderedChords.indexOfFirst { it.chord == activeChord } else -1
        val currentEvent = orderedChords.getOrNull(currentChordIndex)
        val nextEvent = orderedChords.getOrNull(currentChordIndex + 1)

        val currentTones = tonesAt(currentChordIndex)
        val previousTones = tonesAt(currentChordIndex - 1).orEmpty()
        val nextTones = tonesAt(currentChordIndex + 1).orEmpty()
        val notePc = notePitch.pitchClass()
        val noteOnset = normalizePlaybackBeat(note.beat)
        val noteEnd = noteOnset + note.duration
        var chordChangesDuringNote = 0
        for (i in orderedChords.indices) {
            val onset = orderedChords[i].onset
            if (onset >= noteEnd) break
            if (onset > noteOnset) chordChangesDuringNote++
        }

        return MelodyFunctionInput(
            currentPitch = notePitch,
            scaleDegreeLabel = MusicTheory.getDegreeLabelFromSpelling(notePitch, key),
            key = key,
            chordTones = currentTones,
            previousPitch = previousPitch,
            nextPitch = nextPitch,
            previousIsCurrentChordTone = previousPitch?.pitchClass()?.let { pc ->
                currentTones.orEmpty().any { it.pitchClass == pc }
            } == true,
            nextIsCurrentChordTone = nextPitch?.pitchClass()?.let { pc ->
                currentTones.orEmpty().any { it.pitchClass == pc }
            } == true,
            currentWasPreviousChordTone = previousTones.any { it.pitchClass == notePc },
            currentWillBeNextChordTone = nextTones.any { it.pitchClass == notePc },
            arrivedBeforeNextChord = nextEvent?.let { noteOnset < it.onset } == true,
            heldAcrossChordChange = currentEvent?.let { noteOnset < it.onset } == true,
            chordChangesDuringNote = chordChangesDuringNote
        )
    }
}

internal fun buildMelodyFunctionInput(
    section: ExtractedSection,
    melody: List<MelodyNote>,
    activeNote: MelodyNote?,
    activeChord: JsonObject?
): MelodyFunctionInput = MelodyFunctionIndex(section, melody).buildInput(activeNote, activeChord)

internal fun annotateMelodyVoiceCues(
    section: ExtractedSection,
    melody: List<MelodyNote>,
    events: List<PlaybackTimelineEvent>
): List<PlaybackTimelineEvent> {
    val playable = melody.filter { !it.isRest && it.duration > 0.0 }
    if (playable.isEmpty()) return events
    val functionIndex = MelodyFunctionIndex(section, melody)
    fun cueAt(note: MelodyNote, beat: Double): String? = spokenMelodyFunction(
        describeMelodyFunction(
            functionIndex.buildInput(note, activeChordAtBeat(section, beat))
        )
    )
    val soundingMidis = melody.map { note ->
        if (note.isRest || note.duration <= 0.0) null
        else events.firstOrNull {
            it.layer == PlaybackAudioLayer.MELODY &&
                kotlin.math.abs(it.startBeat - note.beat.coerceAtLeast(1.0)) < 1e-6
        }?.fullMidiNotes?.firstOrNull()
    }
    val phraseBreaks = melody.mapIndexed { index, note ->
        if (index == 0) false else {
            val prev = melody[index - 1]
            prev.isRest || (note.beat - (prev.beat + prev.duration)) > 0.125
        }
    }
    val spokenMidis = spokenMelodyRegister(soundingMidis, phraseBreaks)
    val annotated = events.toMutableList()
    for (note in playable) {
        val noteIndex = melody.indexOfFirst { it === note }
        val noteStart = note.beat.coerceAtLeast(1.0)
        val noteEnd = noteStart + note.duration
        val melodyMidi = spokenMidis.getOrNull(noteIndex) ?: soundingMidis.getOrNull(noteIndex)
        var lastCue = cueAt(note, noteStart)
        for (index in annotated.indices) {
            val event = annotated[index]
            when {
                event.layer == PlaybackAudioLayer.MELODY &&
                    kotlin.math.abs(event.startBeat - noteStart) < 1e-6 ->
                    annotated[index] = event.copy(
                        spokenMelodyCue = lastCue,
                        melodyCueMidi = melodyMidi
                    )
                event.layer == PlaybackAudioLayer.CHORD &&
                    event.startBeat > noteStart + 1e-6 &&
                    event.startBeat < noteEnd -> {
                    val cue = cueAt(note, event.startBeat)
                    if (cue != null && cue != lastCue) {
                        annotated[index] = event.copy(spokenMelodyCue = cue, melodyCueMidi = melodyMidi)
                        lastCue = cue
                    }
                }
            }
        }
    }
    return annotated
}
