package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.SideRow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.presentation.state.EpisodeList
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Outline
import com.shinibourne.dutchman.ui.theme.Parchment
import com.shinibourne.dutchman.ui.theme.Red

/** "Go to…" and one chip per range (1–50, 51–100, …) above a long episode list. */
@Composable
internal fun EpisodeRangeRow(ranges: List<IntRange>, shown: Int, onPick: (Int) -> Unit, onGoTo: (Int) -> Unit) {
    val state = rememberLazyListState()
    var asking by rememberSaveable { mutableStateOf(false) }
    // The first range keeps "Go to…" in view; it sits before the ranges, so theirs start at 1.
    LaunchedEffect(shown, ranges.size) { state.animateScrollToItem(if (shown == 0) 0 else shown + 1) }
    SideRow(
        state = state,
        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "go-to") {
            PillChip(
                label = "Go to…",
                onClick = { asking = true },
                background = idleChip(),
                content = Gold,
                border = Gold.copy(alpha = 0.5f),
                height = 36
            )
        }
        itemsIndexed(ranges) { index, range ->
            val chosen = index == shown
            PillChip(
                label = "${range.first}–${range.last}",
                onClick = { onPick(index) },
                background = if (chosen) Gold else idleChip(),
                content = if (chosen) OnGold else Color(0xFFC9C1B0),
                border = if (chosen) Gold else Outline,
                height = 36
            )
        }
    }
    if (asking) {
        GoToEpisodeDialog(
            first = ranges.first().first,
            last = ranges.last().last,
            onDismiss = { asking = false },
            onGo = { asking = false; onGoTo(it) }
        )
    }
}

@Composable
private fun GoToEpisodeDialog(first: Int, last: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val episode = text.toIntOrNull()?.takeIf { it in first..last }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to episode") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { new -> text = new.filter { it in '0'..'9' }.take(5) },
                singleLine = true,
                label = { Text("$first to $last") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { episode?.let(onGo) })
            )
        },
        confirmButton = {
            TextButton(onClick = { episode?.let(onGo) }, enabled = episode != null) { Text("Open") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** One row of the number grid; the last row keeps its tiles the same width. */
@Composable
internal fun EpisodeGridRow(
    episodes: List<Int>,
    columns: Int,
    current: Int?,
    watched: Int?,
    resumes: Map<Int?, ResumeEntry>,
    filler: Set<Int> = emptySet(),
    onClick: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (episode in episodes) {
            val progress = resumes[episode]?.takeIf { it.durationMs > 0 }
                ?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }
            EpisodeTile(episode, episode == current, episode == watched, episode in filler, progress, Modifier.weight(1f)) { onClick(episode) }
        }
        repeat(columns - episodes.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun EpisodeTile(
    episode: Int,
    current: Boolean,
    watched: Boolean,
    filler: Boolean,
    progress: Float?,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .background(if (current) Red.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, if (current) Gold else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = "Episode $episode" + (if (filler) ", filler" else "") + (if (watched) ", watched" else "")
                onClick { onClick(); true }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (watched) "✓ $episode" else "$episode",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = when {
                current -> Gold
                watched -> Muted
                else -> Parchment
            }
        )
        if (filler) {
            Text("Filler", fontSize = 9.sp, lineHeight = 9.sp, color = Muted, modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp))
        }
        // Inside the rounded corners, and never too short to see.
        progress?.let {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 5.dp)) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(Outline))
                Box(Modifier.fillMaxWidth(it.coerceAtLeast(0.08f)).height(3.dp).background(Red))
            }
        }
    }
}
