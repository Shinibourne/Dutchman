package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.MouseRemove
import com.shinibourne.dutchman.ui.SideRow
import com.shinibourne.dutchman.ui.onRightClick
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.shinibourne.dutchman.ui.BackHandler
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.aspectRatio
import com.shinibourne.dutchman.ui.tileSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.ui.image.PosterImage
import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted

/** The two lists of the user's own titles. */
enum class LibraryList(val label: String) { CONTINUE("Continue the voyage"), STASH("Your stash") }

/**
 * "Continue the voyage": one tile per title with a gold progress bar; long-press offers "Remove from Continue", and so
 * do a right click and a cross on the poster on a PC.
 */
@Composable
fun ContinueRow(
    history: List<HistoryEntry>,
    onOpen: (HistoryEntry) -> Unit,
    onRemove: (HistoryEntry) -> Unit,
    onSeeAll: () -> Unit
) {
    LibrarySection(LibraryList.CONTINUE, onSeeAll) {
        items(history, key = { "${it.kind}-${it.id}" }) { HistoryTile(it, onOpen, onRemove) }
    }
}

/** "Your stash": the bookmarked titles. */
@Composable
fun StashRow(stash: List<StashEntry>, onOpen: (StashEntry) -> Unit, onSeeAll: () -> Unit) {
    LibrarySection(LibraryList.STASH, onSeeAll) {
        items(stash, key = { "${it.kind}-${it.id}" }) { StashTile(it, onOpen) }
    }
}

/** "See all" of [ContinueRow]. [history] is null until it has been read. */
@Composable
fun ContinueGrid(
    history: List<HistoryEntry>?,
    onOpen: (HistoryEntry) -> Unit,
    onRemove: (HistoryEntry) -> Unit,
    onBack: () -> Unit
) {
    LibraryGrid(LibraryList.CONTINUE, history, onBack) {
        items(it, key = { entry -> "${entry.kind}-${entry.id}" }) { entry -> HistoryTile(entry, onOpen, onRemove, fill = true) }
    }
}

/** "See all" of [StashRow]. [stash] is null until it has been read. */
@Composable
fun StashGrid(stash: List<StashEntry>?, onOpen: (StashEntry) -> Unit, onBack: () -> Unit) {
    LibraryGrid(LibraryList.STASH, stash, onBack) {
        items(it, key = { entry -> "${entry.kind}-${entry.id}" }) { entry -> StashTile(entry, onOpen, fill = true) }
    }
}

@Composable
private fun LibrarySection(list: LibraryList, onSeeAll: () -> Unit, content: LazyListScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        RowHeader(list.label, onSeeAll)
        SideRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun <T> LibraryGrid(
    list: LibraryList,
    entries: List<T>?,
    onBack: () -> Unit,
    content: LazyGridScope.(List<T>) -> Unit
) {
    BackHandler(onBack = onBack)
    val state = rememberSteadyGridState()
    Column(modifier = Modifier.fillMaxSize()) {
        GridHeader(list.label, onBack)
        // Drawn only once the entries are there: an empty grid would lose the scroll position on the way back.
        if (entries == null) return@Column
        if (entries.isEmpty()) {
            Text("Nothing here yet.", modifier = Modifier.padding(horizontal = 16.dp))
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(tileSize().gridMinDp.dp),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) { content(entries) }
    }
}

@Composable
private fun HistoryTile(
    entry: HistoryEntry,
    onOpen: (HistoryEntry) -> Unit,
    onRemove: (HistoryEntry) -> Unit,
    fill: Boolean = false
) {
    LibraryTile(
        title = entry.title,
        posterUrl = entry.posterUrl,
        label = LibraryLogic.continueLabel(entry),
        progress = if (entry.upNext) null else entry.progress,
        onClick = { onOpen(entry) },
        onRemove = { onRemove(entry) },
        fill = fill
    )
}

@Composable
private fun StashTile(entry: StashEntry, onOpen: (StashEntry) -> Unit, fill: Boolean = false) {
    LibraryTile(
        title = entry.title,
        posterUrl = entry.posterUrl,
        label = null,
        progress = null,
        onClick = { onOpen(entry) },
        onRemove = null,
        fill = fill
    )
}

/** A poster tile like [PosterTile], with an optional progress bar, episode label and long-press menu. [fill] as in [PosterTile]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryTile(
    title: String,
    posterUrl: String?,
    label: String?,
    progress: Float?,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?,
    fill: Boolean
) {
    val tile = tileSize()
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val mouse = remember { MutableInteractionSource() }
    Column(
        modifier = (if (fill) Modifier.fillMaxWidth() else Modifier.width(tile.widthDp.dp))
            .hoverable(mouse)
            .onRightClick(onRemove?.let { { menuOpen = true } })
            .combinedClickable(
                onClick = onClick,
                onLongClick = onRemove?.let {
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    }
                }
            )
    ) {
        Box(
            modifier = Modifier
                .then(
                    if (fill) Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                    else Modifier.width(tile.widthDp.dp).height(tile.heightDp.dp)
                )
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            PosterImage(posterUrl, title)
            if (progress != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                )
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        // A few seconds into a long film is ~1%: keep a visible stub so the tile reads as started.
                        .fillMaxWidth(progress.coerceAtLeast(0.04f))
                        .height(4.dp)
                        .background(Gold)
                )
            }
            if (onRemove != null) MouseRemove(mouse, "Remove $title from Continue", onRemove)
        }
        Text(
            title,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp)
        )
        if (label != null) {
            Text(label, fontSize = 11.sp, color = Muted, maxLines = 1)
        }
        if (onRemove != null) {
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Remove from Continue") },
                    onClick = {
                        menuOpen = false
                        onRemove()
                    }
                )
            }
        }
    }
}
