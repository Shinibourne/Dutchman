package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.BackHandler
import com.shinibourne.dutchman.ui.tileSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.presentation.state.DetailsMeta
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.ui.image.PosterImage
import com.shinibourne.dutchman.ui.image.PrefetchPosters

data class Poster(
    val id: Int,
    val title: String,
    val subtitle: String?,
    val imageUrl: String?,
    /** Out of 10; no badge when null or 0. */
    val rating: Double? = null
)

/** What a row (or its "See all" grid) shows; [page] is the last page loaded. */
data class PosterRow(
    val posters: List<Poster>,
    val page: Int,
    val loading: Boolean,
    val error: String?,
    val hasMore: Boolean
)

/** The next page is requested when this few items are left after the last visible one. */
internal const val LOAD_MORE_DISTANCE = 5

internal fun isNearEnd(lastVisibleIndex: Int, itemCount: Int): Boolean =
    lastVisibleIndex >= 0 && itemCount > 0 && lastVisibleIndex >= itemCount - 1 - LOAD_MORE_DISTANCE

@Composable
private fun LoadMoreEffect(row: PosterRow, lastVisibleIndex: () -> Int, onLoadMore: () -> Unit) {
    val count = row.posters.size
    val nearEnd by remember(count) { derivedStateOf { isNearEnd(lastVisibleIndex(), count) } }
    // An error waits for the Retry button.
    LaunchedEffect(nearEnd, row.page, row.loading) {
        if (nearEnd && !row.loading && row.error == null && row.hasMore) onLoadMore()
    }
}

@Composable
fun PosterRowSection(
    title: String,
    row: PosterRow,
    onClick: (Int) -> Unit,
    onLoadMore: () -> Unit,
    onSeeAll: () -> Unit
) {
    val state = rememberLazyListState()
    LoadMoreEffect(row, { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }, onLoadMore)
    PrefetchPosters(row.posters.map { it.imageUrl }) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    Column(modifier = Modifier.fillMaxWidth()) {
        RowHeader(title, onSeeAll)
        if (row.posters.isEmpty() && !row.loading && row.error == null) {
            Text("Nothing found.", modifier = Modifier.padding(horizontal = 16.dp))
        }
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(row.posters, key = { it.id }) { PosterTile(it, onClick) }
            if (row.loading || row.error != null) {
                item(key = "status") { RowStatus(row.error, onLoadMore, Modifier.width(160.dp).height(tileSize().heightDp.dp)) }
            }
        }
    }
}

/** Vertical grid of one row's query that keeps loading as it is scrolled. */
@Composable
fun PosterGrid(
    title: String,
    row: PosterRow,
    onClick: (Int) -> Unit,
    onLoadMore: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val state = rememberLazyGridState()
    LoadMoreEffect(row, { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }, onLoadMore)
    PrefetchPosters(row.posters.map { it.imageUrl }) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    Column(modifier = Modifier.fillMaxSize()) {
        GridHeader(title, onBack)
        if (row.posters.isEmpty() && !row.loading && row.error == null) {
            Text("Nothing found.", modifier = Modifier.padding(horizontal = 16.dp))
        }
        LazyVerticalGrid(
            // Three even columns on phones, more on wider screens; tiles fill their cell (see PosterTile fill).
            columns = GridCells.Adaptive(tileSize().gridMinDp.dp),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(row.posters, key = { it.id }) { PosterTile(it, onClick, fill = true) }
            if (row.loading || row.error != null) {
                item(key = "status", span = { GridItemSpan(maxLineSpan) }) {
                    RowStatus(row.error, onLoadMore, Modifier.fillMaxWidth().padding(16.dp))
                }
            }
        }
    }
}

/** A row's title with its "See all" button. */
@Composable
internal fun RowHeader(title: String, onSeeAll: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = sectionTitleStyle(), modifier = Modifier.weight(1f))
        TextButton(onClick = onSeeAll) { Text("See all", fontSize = 13.sp) }
    }
}

/** The back arrow and title above a "See all" grid. */
@Composable
internal fun GridHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        Text(title, style = sectionTitleStyle())
    }
}

@Composable
internal fun sectionTitleStyle() =
    MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold)

@Composable
internal fun PosterTile(
    poster: Poster,
    onClick: (Int) -> Unit,
    fill: Boolean = false,
    /** A gold border, for the film the saga row is on. */
    highlight: Boolean = false,
    enabled: Boolean = true,
    /** Dims the poster, for titles that cannot be opened yet. */
    dim: Boolean = false,
    /** Laid over the poster, e.g. a chip. */
    overlay: (@Composable BoxScope.() -> Unit)? = null
) {
    // In rows a tile has the size of [TileSize]; in "See all" grids it fills its column at the same 2:3 shape.
    val tile = tileSize()
    val width = if (fill) Modifier.fillMaxWidth() else Modifier.width(tile.widthDp.dp)
    Column(modifier = width.clickable(enabled = enabled) { onClick(poster.id) }) {
        Box(
            modifier = Modifier
                .then(
                    if (fill) Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                    else Modifier.width(tile.widthDp.dp).height(tile.heightDp.dp)
                )
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
        ) {
            PosterImage(poster.imageUrl, poster.title)
            if (dim) Box(Modifier.fillMaxSize().background(Background.copy(alpha = 0.55f)))
            overlay?.invoke(this)
            if (highlight) Box(Modifier.fillMaxSize().border(2.dp, Gold, RoundedCornerShape(10.dp)))
            DetailsMeta.rating(poster.rating)?.let {
                Text(
                    text = it,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Gold,
                    modifier = Modifier
                        .padding(6.dp)
                        .background(Background.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Text(
            poster.title,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp)
        )
        poster.subtitle?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RowStatus(error: String?, onRetry: () -> Unit, modifier: Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (error == null) {
            CircularProgressIndicator()
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = onRetry) { Text("Retry") }
            }
        }
    }
}
