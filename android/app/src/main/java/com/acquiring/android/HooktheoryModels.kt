package com.acquiring.android

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.*

@Serializable
data class HooktheoryApiResult(
    val ID: JsonElement,
    val song: String,
    val artist: String? = null,
    val section: String? = null,
    val jsonData: String? = null,
    val xmlData: String? = null
) {
    val idString: String
        get() = if (ID is JsonPrimitive) ID.content else ID.toString()
}


@Serializable
data class HooktheorySongData(
    val version: Int? = null,
    val chords: List<JsonObject> = emptyList(),
    val notes: JsonElement? = null,
    val metadata: JsonObject? = null, // In JS we map this from root keys
    val keys: List<JsonObject>? = null,
    val tempos: List<JsonObject>? = null,
    val meters: List<JsonObject>? = null,
    val sections: List<JsonObject>? = null,
    val youtube: JsonObject? = null,
    val endBeat: Int? = null
)

data class KeyInfoWithBeat(
    val key: KeyInfo,
    val beat: Double
)

internal fun List<KeyInfoWithBeat>.keyAtBeat(beat: Double): KeyInfo {
    if (isEmpty()) return KeyInfo("C", "major")
    var low = 0
    var high = lastIndex
    var activeIndex = 0
    while (low <= high) {
        val middle = (low + high).ushr(1)
        if (this[middle].beat <= beat) {
            activeIndex = middle
            low = middle + 1
        } else {
            high = middle - 1
        }
    }
    return this[activeIndex].key
}

@Serializable
data class MelodyNote(
    val sd: String,
    val beat: Double,
    val duration: Double,
    val octave: Int = 0,
    val isRest: Boolean = false
)

@Serializable
data class ExtractedSection(
    val songId: JsonElement? = null,
    val numericId: JsonElement? = null,
    val sectionName: String? = null,
    val sectionIndex: Int? = null,
    val songInfo: String? = null,
    val chords: List<JsonObject> = emptyList(),
    val notes: JsonElement? = null,
    val metadata: JsonObject? = null
) {
    val safeSongId: String
        get() = when (val el = songId) {
            is JsonPrimitive -> el.content
            null -> ""
            else -> el.toString()
        }

    val safeNumericId: String
        get() = when (val el = numericId) {
            is JsonPrimitive -> el.content
            null -> ""
            else -> el.toString()
        }

    val safeSectionName: String
        get() = sectionName ?: "Section"

    val safeSongInfo: String
        get() = songInfo ?: ""

    @Transient
    private var cachedKeys: List<KeyInfoWithBeat>? = null

    fun getKeys(): List<KeyInfoWithBeat> {
        cachedKeys?.let { return it }
        val keysArray = metadata?.get("keys") as? JsonArray
        val parsed = if (keysArray != null && keysArray.isNotEmpty()) {
            val list = ArrayList<KeyInfoWithBeat>(keysArray.size)
            for (element in keysArray) {
                val obj = element as? JsonObject ?: continue
                val tonic = (obj["tonic"] as? JsonPrimitive)?.content ?: "C"
                val scale = (obj["scale"] as? JsonPrimitive)?.content ?: "major"
                val beat = (obj["beat"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
                list.add(KeyInfoWithBeat(KeyInfo(tonic, scale), beat))
            }
            if (list.isNotEmpty()) {
                list.sortedBy { it.beat }
            } else {
                listOf(KeyInfoWithBeat(KeyInfo("C", "major"), 1.0))
            }
        } else {
            listOf(KeyInfoWithBeat(KeyInfo("C", "major"), 1.0))
        }
        cachedKeys = parsed
        return parsed
    }

    fun getKeyAtBeat(beat: Double): KeyInfo {
        return getKeys().keyAtBeat(beat)
    }

    fun getParsedKey(): KeyInfo = getKeyAtBeat(1.0)

    fun getBpm(): Double {
        val tempos = metadata?.get("tempos") as? JsonArray
        if (tempos != null && tempos.isNotEmpty()) {
            val firstTempo = tempos[0] as? JsonObject
            return (firstTempo?.get("bpm") as? JsonPrimitive)?.doubleOrNull ?: 120.0
        }
        return 120.0
    }
}

