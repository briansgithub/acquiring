package com.acquiring.android

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Normalizer
import java.util.Locale
import java.util.Random

/** The start-up fast paths must give exactly what the general code gave. */
class CatalogSearchFastPathTest {
    private val pieces = listOf(
        "a", "Z", "q", "7", " ", "  ", "\t", "\n", "-", "_", "--", "'", ".", "(", "&amp;", "&#233;", "&#x41;",
        "&bogus;", "&amp;amp;", "&", "é", "é", " ", " ", "\u0001", "\u0085", "\u007F",
        "Ö", "ß", "İ", "🎵", "日本", "Ελ", "x-y", "a_b", "DJ", "Beyoncé"
    )

    private fun corpus(): List<String> {
        val random = Random(42)
        return List(20_000) {
            buildString { repeat(random.nextInt(9)) { append(pieces[random.nextInt(pieces.size)]) } }
        } + listOf("", " ", "the-beatles", "blink-182", "ac_dc", "already Clean", "UPPER-case", "a--b__c")
    }

    @Test
    fun searchKeysMatchTheGeneralPath() {
        for (value in corpus()) assertEquals(value, referenceSearchKey(value), catalogSearchKey(value))
    }

    @Test
    fun displayNamesMatchTheGeneralPath() {
        for (value in corpus()) {
            assertEquals(value, ReferenceDisplayName.clean(value), CatalogDisplayName.clean(value))
            assertEquals(value, ReferenceDisplayName.format(value), CatalogDisplayName.format(value))
            assertEquals(value, ReferenceDisplayName.title(value), CatalogDisplayName.title(value))
            assertEquals(value, ReferenceDisplayName.artist(value), CatalogDisplayName.artist(value))
        }
    }

    @Test
    fun indexKeepsTheSameSongOrder() {
        val random = Random(7)
        val words = corpus().take(400)
        fun word(): String? = if (random.nextInt(8) == 0) null else words[random.nextInt(words.size)]
        val rows = List(3_000) { index -> SongBrowseRow("${word().orEmpty()}__zzq$index", word(), word()) }
        val index = CatalogSearchIndex().apply { replaceAll(rows) }
        assertEquals(rows.sortedWith(referenceOrder), index.songSuggestions("zzq", limit = Int.MAX_VALUE))
    }


    @Test
    fun zzBenchmarkScratch() {
        val random = Random(3)
        val names = listOf("love", "the", "night", "beatles", "taylor", "swift", "song", "of", "you", "dream", "Beyoncé", "Sigur Rós", "AC/DC", "&amp;")
        fun name() = List(1 + random.nextInt(4)) { names[random.nextInt(names.size)] }.joinToString(" ")
        val rows = List(60_000) { SongBrowseRow("${name().replace(' ', '-').lowercase()}__${name().replace(' ', '-').lowercase()}$it", name(), name()) }
        fun reference() {
            val sorted = rows.sortedWith(referenceOrder)
            var sink = 0
            for (row in sorted) {
                val slugTitle = row.slug.substringAfter("__"); val slugArtist = row.slug.substringBefore("__")
                for (v in listOf(row.title, ReferenceDisplayName.format(row.title), slugTitle, row.artist, ReferenceDisplayName.format(row.artist), slugArtist, row.slug)) sink += referenceSearchKey(v).length
            }
            check(sink > 0)
        }
        fun current() { CatalogSearchIndex().replaceAll(rows) }
        repeat(2) { reference(); current() }
        var t = System.nanoTime(); reference(); val r = (System.nanoTime() - t) / 1_000_000
        t = System.nanoTime(); current(); val c = (System.nanoTime() - t) / 1_000_000
        println("BENCH searchIndex 60k rows: reference ${r} ms, current ${c} ms")
    }

    private val referenceOrder = compareBy<SongBrowseRow>(
        { it.title.isNullOrBlank() },
        { it.title?.lowercase(Locale.US) ?: "" },
        { it.artist?.lowercase(Locale.US) ?: "" },
        { it.slug.lowercase(Locale.US) }
    )

    private fun referenceSearchKey(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val stripped = "\\p{Mn}+".toRegex().replace(Normalizer.normalize(value, Normalizer.Form.NFD), "")
        return buildString(stripped.length) {
            for (character in stripped) {
                if (character.isLetterOrDigit()) append(character)
            }
        }.lowercase(Locale.US)
    }
}

/** CatalogDisplayName before the start-up fast paths, kept as the reference. */
private object ReferenceDisplayName {
    private val blinkStyleArtist = Regex("^[a-z]+-[0-9]+$")
    private val legacySlug = Regex("^[a-z0-9]+(?:[-_]+[a-z0-9]+)+$")
    private val slugSeparators = Regex("[-_]+")
    private val entityPattern = Regex("&(#(?:[xX][0-9a-fA-F]+|[0-9]+)|[a-zA-Z]+);")
    private val posix = Locale.US

    private val entities = mapOf(
        "amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "ndash" to "–", "mdash" to "—",
        "hellip" to "…", "eacute" to "é", "Eacute" to "É", "aacute" to "á", "Aacute" to "Á",
        "agrave" to "à", "Agrave" to "À", "egrave" to "è", "Egrave" to "È", "iacute" to "í", "Iacute" to "Í",
        "oacute" to "ó", "Oacute" to "Ó", "uacute" to "ú", "Uacute" to "Ú", "ntilde" to "ñ", "Ntilde" to "Ñ",
        "auml" to "ä", "Auml" to "Ä", "ouml" to "ö", "Ouml" to "Ö", "uuml" to "ü", "Uuml" to "Ü",
        "ccedil" to "ç", "Ccedil" to "Ç", "szlig" to "ß", "oslash" to "ø", "Oslash" to "Ø",
        "aring" to "å", "Aring" to "Å", "aelig" to "æ", "AElig" to "Æ"
    )

    fun title(value: String?): String = format(value) ?: "Unknown Title"

    fun artist(value: String?): String {
        if (value != null) {
            val text = clean(value)
            if (blinkStyleArtist.matches(text)) return text
        }
        return format(value) ?: "Unknown Artist"
    }

    fun format(value: String?): String? {
        if (value == null) return null
        val text = clean(value)
        if (text.isEmpty()) return null
        if (!legacySlug.matches(text)) return text
        return slugSeparators.replace(text, " ").split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { ch -> ch.titlecase(posix) }
        }
    }

    fun clean(value: String): String {
        val decoded = Normalizer.normalize(decodeEntities(value), Normalizer.Form.NFC)
        val mapped = buildString {
            decoded.codePoints().forEach { code ->
                val scalar = String(intArrayOf(code), 0, 1)
                when {
                    Character.isWhitespace(code) || Character.isSpaceChar(code) -> append(' ')
                    code < 0x20 || code in 0x7f..0x9f -> Unit
                    else -> append(scalar)
                }
            }
        }
        return mapped.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun decodeEntities(value: String): String {
        var text = value
        repeat(2) {
            val matches = entityPattern.findAll(text).toList()
            if (matches.isEmpty()) return text
            var changed = false
            val builder = StringBuilder(text)
            for (match in matches.asReversed()) {
                val token = match.groupValues[1]
                val replacement = if (token.startsWith("#")) {
                    val isHex = token.length >= 2 && token[1].lowercaseChar() == 'x'
                    val digits = token.substring(if (isHex) 2 else 1)
                    digits.toIntOrNull(if (isHex) 16 else 10)?.let { code ->
                        if (code in 0xD800..0xDFFF || !Character.isValidCodePoint(code)) {
                            null
                        } else {
                            String(intArrayOf(code), 0, 1)
                        }
                    }
                } else {
                    entities[token]
                }
                if (replacement != null) {
                    builder.replace(match.range.first, match.range.last + 1, replacement)
                    changed = true
                }
            }
            text = builder.toString()
            if (!changed) return text
        }
        return text
    }
}

