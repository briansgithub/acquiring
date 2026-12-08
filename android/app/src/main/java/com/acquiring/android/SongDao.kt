package com.acquiring.android

import androidx.room.*

/**
 * A song is only offerable if we actually hold its chord payload. The shipped
 * catalog also carries rows for entries whose TheoryTab was deleted upstream
 * (404); those have no dataBlob, so tapping one used to fall through to the
 * on-demand harvest path and hang on a dead URL. Browse already gates on
 * song_browse_entries, which excludes them — search did not.
 *
 * This is self-correcting: harvest a replacement and the row gains a blob,
 * so it reappears in search with no further change here.
 */
private const val LOADABLE_SQL = "dataBlob IS NOT NULL"

private const val BROWSE_FILTER_SQL = """
    (
        TRIM(:filterText) = '' OR
        INSTR(
            REPLACE(REPLACE(REPLACE(LOWER(COALESCE(title, '')), ' ', ''), '-', ''), '_', ''),
            REPLACE(REPLACE(REPLACE(LOWER(TRIM(:filterText)), ' ', ''), '-', ''), '_', '')
        ) > 0 OR
        INSTR(
            REPLACE(REPLACE(REPLACE(LOWER(COALESCE(artist, '')), ' ', ''), '-', ''), '_', ''),
            REPLACE(REPLACE(REPLACE(LOWER(TRIM(:filterText)), ' ', ''), '-', ''), '_', '')
        ) > 0
    )
"""

@Dao
interface SongDao {
    @Query("SELECT COUNT(*) FROM songs")
    suspend fun getSongCount(): Int

    @Query("SELECT * FROM songs WHERE slug = :slug")
    suspend fun getSongBySlug(slug: String): Song?

    @Query("SELECT complexityRating FROM song_browse_entries WHERE slug = :slug")
    suspend fun getComplexityRating(slug: String): Double?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSong(song: Song)

    @Query("SELECT EXISTS(SELECT 1 FROM songs WHERE slug = :slug)")
    suspend fun songExists(slug: String): Boolean

    /**
     * Songs that look locally harvested rather than shipped: they hold chords,
     * but no complexity rating. Every row of an exported catalog carries a
     * rating; a harvest never computes one. Used only by the ledger's one-time
     * adoption sweep, hence the caller-supplied bound.
     */
    @Query(
        """
        SELECT songs.slug FROM songs
        LEFT JOIN song_browse_entries ON song_browse_entries.slug = songs.slug
        WHERE songs.dataBlob IS NOT NULL AND song_browse_entries.complexityRating IS NULL
        LIMIT :limit
        """
    )
    suspend fun getUnratedSlugsWithChords(limit: Int): List<String>

    @Query("SELECT mode FROM song_browse_modes WHERE slug = :slug")
    suspend fun getModesForSlug(slug: String): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM song_browse_entries)")
    suspend fun hasBrowseEntries(): Boolean

    @Query(
        """
        SELECT slug, artist, title, complexityRating
        FROM song_browse_entries
        WHERE REPLACE(title, '-', ' ') LIKE '%' || REPLACE(TRIM(:query), '-', ' ') || '%'
        ORDER BY
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            artist COLLATE NOCASE,
            slug COLLATE NOCASE
        """
    )
    suspend fun searchBrowseSongsByTitleFromBrowse(query: String): List<SongBrowseRow>

    @Query(
        """
        SELECT slug, artist, title, NULL AS complexityRating
        FROM songs
        WHERE """ + LOADABLE_SQL + """
          AND REPLACE(title, '-', ' ') LIKE '%' || REPLACE(TRIM(:query), '-', ' ') || '%'
        ORDER BY
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            artist COLLATE NOCASE,
            slug COLLATE NOCASE
        """
    )
    suspend fun searchBrowseSongsByTitleFromSongs(query: String): List<SongBrowseRow>

    suspend fun searchBrowseSongsByTitle(query: String): List<SongBrowseRow> =
        if (hasBrowseEntries()) searchBrowseSongsByTitleFromBrowse(query)
        else searchBrowseSongsByTitleFromSongs(query)

    @Query(
        """
        SELECT slug, artist, title, complexityRating
        FROM song_browse_entries
        WHERE REPLACE(artist, '-', ' ') LIKE '%' || REPLACE(TRIM(:query), '-', ' ') || '%'
        ORDER BY
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            artist COLLATE NOCASE,
            slug COLLATE NOCASE
        """
    )
    suspend fun searchBrowseSongsByArtistFromBrowse(query: String): List<SongBrowseRow>

    @Query(
        """
        SELECT slug, artist, title, NULL AS complexityRating
        FROM songs
        WHERE """ + LOADABLE_SQL + """
          AND REPLACE(artist, '-', ' ') LIKE '%' || REPLACE(TRIM(:query), '-', ' ') || '%'
        ORDER BY
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            artist COLLATE NOCASE,
            slug COLLATE NOCASE
        """
    )
    suspend fun searchBrowseSongsByArtistFromSongs(query: String): List<SongBrowseRow>

    suspend fun searchBrowseSongsByArtist(query: String): List<SongBrowseRow> =
        if (hasBrowseEntries()) searchBrowseSongsByArtistFromBrowse(query)
        else searchBrowseSongsByArtistFromSongs(query)

    @Query(
        """
        SELECT slug, artist, title, NULL AS complexityRating
        FROM songs
        WHERE """ + LOADABLE_SQL + """
          AND REPLACE(artist, '-', ' ') = REPLACE(:artistName, '-', ' ')
        ORDER BY
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            slug COLLATE NOCASE
        """
    )
    suspend fun getBrowseSongsByArtist(artistName: String): List<SongBrowseRow>

    @Query(
        """
        SELECT slug, artist, title, complexityRating
        FROM song_browse_entries
        WHERE REPLACE(title, '-', ' ') LIKE '%' || REPLACE(TRIM(:query), '-', ' ') || '%'
           OR REPLACE(artist, '-', ' ') LIKE '%' || REPLACE(TRIM(:query), '-', ' ') || '%'
        ORDER BY
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            artist COLLATE NOCASE,
            slug COLLATE NOCASE
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getSearchSuggestionsFromBrowse(
        query: String,
        limit: Int = 20,
        offset: Int = 0
    ): List<SongBrowseRow>

    @Query(
        """
        SELECT slug, artist, title, NULL AS complexityRating
        FROM songs
        WHERE """ + LOADABLE_SQL + """
          AND (
                REPLACE(title, '-', ' ') LIKE '%' || REPLACE(TRIM(:query), '-', ' ') || '%'
             OR REPLACE(artist, '-', ' ') LIKE '%' || REPLACE(TRIM(:query), '-', ' ') || '%'
              )
        ORDER BY
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            artist COLLATE NOCASE,
            slug COLLATE NOCASE
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getSearchSuggestionsFromSongs(
        query: String,
        limit: Int = 20,
        offset: Int = 0
    ): List<SongBrowseRow>

    suspend fun getSearchSuggestions(
        query: String,
        limit: Int = 20,
        offset: Int = 0
    ): List<SongBrowseRow> =
        if (hasBrowseEntries()) getSearchSuggestionsFromBrowse(query, limit, offset)
        else getSearchSuggestionsFromSongs(query, limit, offset)

    @Query(
        """
        SELECT DISTINCT REPLACE(artist, '-', ' ')
        FROM songs
        WHERE """ + LOADABLE_SQL + """
          AND artist IS NOT NULL
          AND REPLACE(artist, '-', ' ') LIKE '%' || REPLACE(TRIM(:query), '-', ' ') || '%'
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getArtistSuggestions(query: String, limit: Int = 20, offset: Int = 0): List<String>

    @Query("SELECT slug, artist, title, NULL AS complexityRating FROM songs WHERE slug IN (:slugs)")
    suspend fun getBrowseSongsBySlugsChunk(slugs: List<String>): List<SongBrowseRow>

    suspend fun getBrowseSongsBySlugs(slugs: List<String>): List<SongBrowseRow> {
        if (slugs.isEmpty()) return emptyList()
        if (slugs.size <= 500) return getBrowseSongsBySlugsChunk(slugs)
        val result = ArrayList<SongBrowseRow>(slugs.size)
        for (chunk in slugs.chunked(500)) {
            result.addAll(getBrowseSongsBySlugsChunk(chunk))
        }
        return result
    }

    @Query(
        """
        SELECT slug, artist, title, complexityRating
        FROM song_browse_entries
        """
    )
    suspend fun getSearchIndexRowsFromBrowse(): List<SongBrowseRow>

    @Query(
        """
        SELECT slug, artist, title, NULL AS complexityRating
        FROM songs
        WHERE """ + LOADABLE_SQL
    )
    suspend fun getSearchIndexRowsFromSongs(): List<SongBrowseRow>

    suspend fun getSearchIndexRows(): List<SongBrowseRow> =
        if (hasBrowseEntries()) getSearchIndexRowsFromBrowse()
        else getSearchIndexRowsFromSongs()

    @Query(
        """
        SELECT
            (SELECT COUNT(*) FROM song_browse_entries) AS browseCount,
            (SELECT COUNT(*)
             FROM song_browse_entries
             WHERE complexityRating IS NOT NULL) AS ratedSongCount,
            (SELECT COUNT(*) FROM song_browse_modes) AS modeMembershipCount
        """
    )
    suspend fun getBrowseMetadataStatus(): SongBrowseMetadataStatus

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBrowseEntry(entry: SongBrowseEntry)

    @Query("SELECT * FROM song_browse_entries WHERE slug = :slug")
    suspend fun getBrowseEntryBySlug(slug: String): SongBrowseEntry?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBrowseModes(modes: List<SongBrowseMode>)

    @Query("DELETE FROM song_browse_modes WHERE slug = :slug")
    suspend fun deleteBrowseModes(slug: String)

    @Query(
        """
        SELECT alphaGroup AS groupKey, COUNT(*) AS songCount
        FROM song_browse_entries
        WHERE """ + BROWSE_FILTER_SQL + """
        GROUP BY alphaGroup
        """
    )
    suspend fun getAlphabeticalGroupCounts(filterText: String = ""): List<SongBrowseGroupCount>

    @Query(
        """
        SELECT COALESCE(CAST(complexityBucket AS TEXT), 'unrated') AS groupKey,
               COUNT(*) AS songCount
        FROM song_browse_entries
        WHERE """ + BROWSE_FILTER_SQL + """
        GROUP BY complexityBucket
        """
    )
    suspend fun getComplexityGroupCounts(filterText: String = ""): List<SongBrowseGroupCount>

    @Query(
        """
        SELECT modes.mode AS groupKey, COUNT(*) AS songCount
        FROM song_browse_modes AS modes
        INNER JOIN song_browse_entries AS entries ON entries.slug = modes.slug
        WHERE """ + BROWSE_FILTER_SQL + """
        GROUP BY modes.mode
        """
    )
    suspend fun getModeGroupCounts(filterText: String = ""): List<SongBrowseGroupCount>

    @Query(
        """
        SELECT slug, artist, title, complexityRating
        FROM song_browse_entries
        WHERE alphaGroup = :groupKey AND """ + BROWSE_FILTER_SQL + """
        ORDER BY
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            artist COLLATE NOCASE,
            slug COLLATE NOCASE
        """
    )
    suspend fun getSongsInAlphabeticalGroup(
        groupKey: String,
        filterText: String = ""
    ): List<SongBrowseRow>

    @Query(
        """
        SELECT slug, artist, title, complexityRating
        FROM song_browse_entries
        WHERE complexityBucket = :bucket AND """ + BROWSE_FILTER_SQL + """
        ORDER BY
            complexityRating ASC,
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            artist COLLATE NOCASE,
            slug COLLATE NOCASE
        """
    )
    suspend fun getSongsInComplexityGroup(
        bucket: Int,
        filterText: String = ""
    ): List<SongBrowseRow>

    @Query(
        """
        SELECT slug, artist, title, complexityRating
        FROM song_browse_entries
        WHERE complexityBucket IS NULL AND """ + BROWSE_FILTER_SQL + """
        ORDER BY
            CASE WHEN title IS NULL OR TRIM(title) = '' THEN 1 ELSE 0 END,
            title COLLATE NOCASE,
            artist COLLATE NOCASE,
            slug COLLATE NOCASE
        """
    )
    suspend fun getUnratedSongs(filterText: String = ""): List<SongBrowseRow>

    @Query(
        """
        SELECT entries.slug, entries.artist, entries.title, entries.complexityRating
        FROM song_browse_entries AS entries
        INNER JOIN song_browse_modes AS modes ON modes.slug = entries.slug
        WHERE modes.mode = :mode AND """ + BROWSE_FILTER_SQL + """
        ORDER BY
            CASE WHEN entries.title IS NULL OR TRIM(entries.title) = '' THEN 1 ELSE 0 END,
            entries.title COLLATE NOCASE,
            entries.artist COLLATE NOCASE,
            entries.slug COLLATE NOCASE
        """
    )
    suspend fun getSongsInMode(mode: String, filterText: String = ""): List<SongBrowseRow>
}
