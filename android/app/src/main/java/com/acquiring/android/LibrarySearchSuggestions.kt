package com.acquiring.android

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun LibrarySongSuggestionPanel(
    isExpanded: Boolean,
    isShowingRecent: Boolean,
    searchQuery: String,
    suggestions: List<SongBrowseRow>,
    onSuggestionClick: (SongBrowseRow) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isExpanded) return
    LibrarySuggestionScroller(onLoadMore = onLoadMore, modifier = modifier) {
        if (isShowingRecent) {
            item(key = "recent-heading", contentType = "heading") {
                SuggestionHeading("Recent")
            }
        } else if (suggestions.isEmpty() && searchQuery.isNotEmpty()) {
            item(key = "empty-message", contentType = "message") {
                SuggestionMessage("No results found for '$searchQuery'")
            }
        }
        items(
            items = suggestions,
            key = { it.slug },
            contentType = { "song" }
        ) { song ->
            LibrarySongRow(
                title = song.displayTitle,
                subtitle = song.displayArtist,
                onClick = { onSuggestionClick(song) }
            )
        }
    }
}

@Composable
internal fun LibraryArtistSuggestionPanel(
    isExpanded: Boolean,
    isShowingRecentArtists: Boolean,
    searchArtistQuery: String,
    artistSuggestions: List<String>,
    onArtistClick: (String) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isExpanded) return
    LibrarySuggestionScroller(onLoadMore = onLoadMore, modifier = modifier) {
        if (isShowingRecentArtists) {
            item(key = "recent-artists-heading", contentType = "heading") {
                SuggestionHeading("Recent")
            }
        } else if (artistSuggestions.isEmpty() && searchArtistQuery.isNotEmpty()) {
            item(key = "empty-artists-message", contentType = "message") {
                SuggestionMessage("No artists matching '$searchArtistQuery'")
            }
        }
        items(
            items = artistSuggestions,
            key = { it },
            contentType = { "artist" }
        ) { artistName ->
            LibrarySongRow(
                title = CatalogDisplayName.artist(artistName),
                subtitle = null,
                onClick = { onArtistClick(artistName) }
            )
        }
    }
}

@Composable
private fun SuggestionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
    )
}

@Composable
private fun SuggestionMessage(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 12.dp)
    )
}

@Composable
private fun LibrarySuggestionScroller(
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit
) {
    val listState = rememberLazyListState()
    val nearEnd by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= total - 4
        }
    }
    LaunchedEffect(nearEnd) {
        if (nearEnd) onLoadMore()
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        content = content
    )
}
