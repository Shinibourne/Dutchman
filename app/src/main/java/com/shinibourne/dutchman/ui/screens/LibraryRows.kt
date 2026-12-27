package com.shinibourne.dutchman.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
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

/** "Continue the voyage": one tile per title with a gold progress bar; long-press offers "Remove from Continue". */
@Composable
fun ContinueRow(history: List<HistoryEntry>, onOpen: (HistoryEntry) -> Unit, onRemove: (HistoryEntry) -> Unit) {
    LibrarySection("Continue the voyage") {
        items(history, key = { "${it.kind}-${it.id}" }) { entry ->
            LibraryTile(
                title = entry.title,
                posterUrl = entry.posterUrl,
                label = LibraryLogic.continueLabel(entry),
                progress = if (entry.upNext) null else entry.progress,
                onClick = { onOpen(entry) },
                onRemove = { onRemove(entry) }
            )
        }
    }
}

/** "Your stash": the bookmarked titles. */
@Composable
fun StashRow(stash: List<StashEntry>, onOpen: (StashEntry) -> Unit) {
    LibrarySection("Your stash") {
        items(stash, key = { "${it.kind}-${it.id}" }) { entry ->
            LibraryTile(
                title = entry.title,
                posterUrl = entry.posterUrl,
                label = null,
                progress = null,
                onClick = { onOpen(entry) },
                onRemove = null
            )
        }
    }
}

@Composable
private fun LibrarySection(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            title,
            style = sectionTitleStyle(),
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

/** A poster tile like [PosterTile], with an optional progress bar, episode label and long-press menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryTile(
    title: String,
    posterUrl: String?,
    label: String?,
    progress: Float?,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?
) {
    val tile = tileSize()
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .width(tile.widthDp.dp)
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
                .width(tile.widthDp.dp)
                .height(tile.heightDp.dp)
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
