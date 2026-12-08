package com.acquiring.android

import java.text.Normalizer
import java.util.Locale

internal enum class LibrarySearchScope {
    SONGS,
    ARTISTS
}

internal fun libraryChromeVisible(searchFocused: Boolean): Boolean = !searchFocused

/** Finished-search results replace the favorites list, so they must be dismissible. */
internal fun libraryResultsShown(resultCount: Int): Boolean = resultCount > 0

/** Emptying the search box abandons the results it produced and returns to favorites. */
internal fun libraryQueryExitsResults(query: String, resultsShown: Boolean): Boolean =
    resultsShown && query.isEmpty()

/** iOS `catalog_search_key`: case/diacritic fold, then alphanumerics only. */
internal fun catalogSearchKey(value: String?): String {
    if (value.isNullOrEmpty()) return ""
    // ASCII has nothing to decompose or strip; most catalog names take this path.
    val stripped = if (isAscii(value)) {
        value
    } else {
        COMBINING_MARKS.replace(Normalizer.normalize(value, Normalizer.Form.NFD), "")
    }
    return buildString(stripped.length) {
        for (character in stripped) {
            if (character.isLetterOrDigit()) append(character)
        }
    }.lowercase(Locale.US)
}

internal class CatalogSearchIndex {
    @Volatile
    var isLoaded: Boolean = false
        private set

    @Volatile
    private var entries: List<Entry> = emptyList()

    fun replaceAll(rows: List<SongBrowseRow>) {
        // Lowercase each row once, not on every comparison of the sort.
        entries = rows.map(::SongSortKey).sortedWith(SONG_SORT_KEY_ORDER).map { Entry(it.row) }
        isLoaded = true
    }

    /** Adds a song to a built index. Before the first build, that build includes it. */
    fun upsert(row: SongBrowseRow) {
        if (!isLoaded) return
        val next = Entry(row)
        entries = (entries.filterNot { it.row.slug == row.slug } + next)
            .sortedWith(Comparator { left, right -> SONG_ORDER.compare(left.row, right.row) })
        isLoaded = true
    }

    fun songSuggestions(query: String, limit: Int = 20, offset: Int = 0): List<SongBrowseRow> {
        val key = catalogSearchKey(query)
        if (key.isEmpty()) return emptyList()
        return entries.asSequence()
            .filter { it.matchesAny(key) }
            .map { it.row }
            .drop(offset)
            .take(limit)
            .toList()
    }

    fun artistSuggestions(query: String, limit: Int = 20, offset: Int = 0): List<String> {
        val key = catalogSearchKey(query)
        if (key.isEmpty()) return emptyList()
        return entries.asSequence()
            .filter { !it.row.artist.isNullOrBlank() && it.matchesArtist(key) }
            .map { hyphenSpace(it.row.artist!!) }
            .distinctBy { it.lowercase(Locale.US) }
            .sortedBy { it.lowercase(Locale.US) }
            .drop(offset)
            .take(limit)
            .toList()
    }

    fun songsByTitle(query: String): List<SongBrowseRow> {
        val key = catalogSearchKey(query)
        if (key.isEmpty()) return emptyList()
        return entries.asSequence()
            .filter { it.matchesTitle(key) }
            .map { it.row }
            .toList()
    }

    fun songsByArtist(query: String): List<SongBrowseRow> {
        val key = catalogSearchKey(query)
        if (key.isEmpty()) return emptyList()
        return entries.asSequence()
            .filter { it.matchesArtist(key) }
            .map { it.row }
            .toList()
    }

    private class Entry(val row: SongBrowseRow) {
        private val titleKeys = keysOf(
            row.title,
            CatalogDisplayName.format(row.title),
            slugTitle(row.slug)
        )
        private val artistKeys = keysOf(
            row.artist,
            CatalogDisplayName.format(row.artist),
            slugArtist(row.slug)
        )
        private val anyKeys = (titleKeys + artistKeys + keysOf(row.slug)).distinct()

        fun matchesAny(key: String): Boolean = anyKeys.any { it.contains(key) }
        fun matchesTitle(key: String): Boolean = titleKeys.any { it.contains(key) }
        fun matchesArtist(key: String): Boolean = artistKeys.any { it.contains(key) }
    }
}

private val COMBINING_MARKS = "\\p{Mn}+".toRegex()
private val POSIX = Locale.US

private val SONG_ORDER = compareBy<SongBrowseRow>(
    { it.title.isNullOrBlank() },
    { it.title?.lowercase(POSIX) ?: "" },
    { it.artist?.lowercase(POSIX) ?: "" },
    { it.slug.lowercase(POSIX) }
)

private class SongSortKey(val row: SongBrowseRow) {
    val blankTitle = row.title.isNullOrBlank()
    val title = row.title?.lowercase(POSIX) ?: ""
    val artist = row.artist?.lowercase(POSIX) ?: ""
    val slug = row.slug.lowercase(POSIX)
}

/** [SONG_ORDER] over precomputed keys. */
private val SONG_SORT_KEY_ORDER = Comparator<SongSortKey> { left, right ->
    when {
        left.blankTitle != right.blankTitle -> left.blankTitle.compareTo(right.blankTitle)
        left.title != right.title -> left.title.compareTo(right.title)
        left.artist != right.artist -> left.artist.compareTo(right.artist)
        else -> left.slug.compareTo(right.slug)
    }
}

internal fun isAscii(value: String): Boolean {
    for (character in value) if (character.code >= 0x80) return false
    return true
}

private fun hyphenSpace(value: String): String = value.replace('-', ' ')

private fun slugArtist(slug: String): String? {
    val split = slug.indexOf("__")
    return if (split > 0) slug.substring(0, split) else null
}

private fun slugTitle(slug: String): String {
    val split = slug.indexOf("__")
    return if (split >= 0) slug.substring(split + 2) else slug
}

private fun keysOf(vararg values: String?): List<String> =
    values.map(::catalogSearchKey).filter { it.isNotEmpty() }.distinct()
