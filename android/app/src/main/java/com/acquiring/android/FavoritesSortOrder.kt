package com.acquiring.android

import android.content.Context

enum class FavoritesSortOrder(
    val label: String,
    val contentDescription: String
) {
    ALPHABETICAL("A–Z", "Sort favorites alphabetically"),
    RECENT("Recent", "Sort favorites by date favorited");

    companion object {
        fun fromStored(value: String?): FavoritesSortOrder =
            entries.firstOrNull { it.name == value } ?: ALPHABETICAL
    }
}

object FavoritesSortPrefs {
    private const val PREFS = "favorites_sort_prefs"
    private const val KEY_ORDER = "sort_order"

    fun load(context: Context): FavoritesSortOrder =
        FavoritesSortOrder.fromStored(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ORDER, null)
        )

    fun save(context: Context, order: FavoritesSortOrder) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ORDER, order.name)
            .apply()
    }
}

internal fun List<SongBrowseRow>.inFavoritesOrder(
    sortOrder: FavoritesSortOrder = FavoritesSortOrder.ALPHABETICAL
): List<SongBrowseRow> = when (sortOrder) {
    FavoritesSortOrder.ALPHABETICAL -> sortedWith(
        compareBy(
            { it.displayTitle.lowercase() },
            { it.displayArtist.lowercase() },
            { it.slug.lowercase() }
        )
    )
    // PlaylistDao.getSlugsIn already returns favorites newest-favorited first.
    FavoritesSortOrder.RECENT -> this
}

internal fun List<QueuedSong>.inFavoritesQueueOrder(
    sortOrder: FavoritesSortOrder = FavoritesSortOrder.ALPHABETICAL
): List<QueuedSong> = when (sortOrder) {
    FavoritesSortOrder.ALPHABETICAL -> sortedWith(
        compareBy(
            { it.title.lowercase() },
            { it.artist.lowercase() },
            { it.slug.lowercase() }
        )
    )
    // PlaylistDao.getEntriesIn already returns favorites newest-favorited first.
    FavoritesSortOrder.RECENT -> this
}
