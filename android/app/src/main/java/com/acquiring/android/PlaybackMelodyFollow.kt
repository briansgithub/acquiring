package com.acquiring.android

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.JsonObject

internal data class MelodyFollowUi(
    val pitch: SpelledPitch?,
    val currentLabel: String,
    val previousLabel: String,
    val intervalState: MelodyIntervalState?,
    val pitchCards: List<MelodyPitchCard>,
    val displayMode: MelodyPitchCardDisplayMode,
    val functionText: String,
    val functionColor: Color
)

/**
 * Reads the playhead beat in its own composition, so a new melody note can
 * refresh the caption without rebuilding the timeline canvas.
 */
@Composable
internal fun PlaybackMelodyFollow(
    beatState: State<Double>,
    section: ExtractedSection,
    melody: List<MelodyNote>,
    activeEventIndex: PlaybackActiveEventIndex,
    isSimpleMode: Boolean,
    useRelativeIonianContext: Boolean,
    ionianContextKey: KeyInfo,
    currentChord: JsonObject?,
    content: @Composable (MelodyFollowUi) -> Unit
) {
    val beat = beatState.value
    val currentMelodyNote = remember(activeEventIndex, beat) {
        activeEventIndex.melodyNoteAtBeat(beat)
    }
    val melodyIntervalState = remember(activeEventIndex, currentMelodyNote, isSimpleMode) {
        if (isSimpleMode || currentMelodyNote == null) {
            null
        } else {
            activeEventIndex.resolveMelodyIntervalState(normalizePlaybackBeat(currentMelodyNote.beat))
        }
    }
    val currentMelodyPitch = remember(section, currentMelodyNote) {
        currentMelodyNote
            ?.takeIf { note -> !note.isRest && note.duration > 0.0 }
            ?.let { note ->
                MusicTheory.resolveScaleDegreePitch(
                    sd = note.sd,
                    relativeOctave = note.octave,
                    key = section.getKeyAtBeat(normalizePlaybackBeat(note.beat))
                )
            }
    }
    val previousLabel = remember(melodyIntervalState, useRelativeIonianContext, ionianContextKey) {
        melodyIntervalState?.let { state ->
            if (useRelativeIonianContext) ionianContextDegreeLabel(state.previous, ionianContextKey)
            else state.previousDegreeLabel
        }.orEmpty()
    }
    val currentLabel = remember(
        currentMelodyPitch,
        melodyIntervalState,
        currentMelodyNote,
        section,
        useRelativeIonianContext,
        ionianContextKey
    ) {
        currentMelodyPitch?.let { pitch ->
            if (useRelativeIonianContext) {
                ionianContextDegreeLabel(pitch, ionianContextKey)
            } else {
                melodyIntervalState?.currentDegreeLabel
                    ?: currentMelodyNote?.let { note ->
                        MusicTheory.getDegreeLabelFromSpelling(
                            pitch,
                            section.getKeyAtBeat(normalizePlaybackBeat(note.beat))
                        )
                    }.orEmpty()
            }
        }.orEmpty()
    }
    val functionIndex = remember(section, melody) {
        MelodyFunctionIndex(section, melody)
    }
    val description = remember(functionIndex, currentMelodyNote, currentChord) {
        describeMelodyFunction(
            functionIndex.buildInput(
                activeNote = currentMelodyNote,
                activeChord = currentChord
            )
        )
    }
    val pitchCards = remember(melodyIntervalState, previousLabel, currentLabel) {
        melodyIntervalState?.let { state ->
            buildMelodyPitchCards(
                state = state,
                previousLabel = previousLabel,
                currentLabel = currentLabel
            )
        }.orEmpty()
    }
    val displayMode = remember(currentMelodyPitch, melodyIntervalState) {
        melodyPitchCardDisplayMode(currentMelodyPitch, melodyIntervalState)
    }
    val functionText = remember(description) { melodyFunctionCardText(description) }
    val functionColor = if (description.tone == MelodyFunctionTone.NEUTRAL) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        melodyFunctionColor(description.tone)
    }
    content(
        MelodyFollowUi(
            pitch = currentMelodyPitch,
            currentLabel = currentLabel,
            previousLabel = previousLabel,
            intervalState = melodyIntervalState,
            pitchCards = pitchCards,
            displayMode = displayMode,
            functionText = functionText,
            functionColor = functionColor
        )
    )
}
