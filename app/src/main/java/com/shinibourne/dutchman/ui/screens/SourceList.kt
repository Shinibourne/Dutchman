package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.theme.SeedGood
import com.shinibourne.dutchman.ui.theme.SeedOk
import com.shinibourne.dutchman.ui.theme.SeedBad
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.Outline
import com.shinibourne.dutchman.ui.theme.OutlineVariant
import com.shinibourne.dutchman.presentation.state.SourceFilter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import com.shinibourne.dutchman.data.debrid.DebridFiles
import com.shinibourne.dutchman.data.debrid.DebridSession
import com.shinibourne.dutchman.data.network.MobileData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.presentation.state.SourceEmptyState
import com.shinibourne.dutchman.presentation.state.SourceItem
import com.shinibourne.dutchman.presentation.state.SourceItems
import com.shinibourne.dutchman.presentation.state.SourceProbeCoordinator
import java.io.File

const val NOT_PLAYABLE_LABEL = "May not play on this device"
const val CHECKING_SOURCES_LABEL = "Checking sources…"

/** Which row the finger is on. Deliberately not Compose state: a release must not re-order anything. */
class PressedRow {
    var index: Int? = null

    /** The list as last drawn, which [index] points into. */
    var shown: List<SourceItem> = emptyList()
}

/** The source list as probing sees it. */
class ProbedSources(
    val items: List<SourceItem>,
    val checking: Boolean,
    val pressed: PressedRow,
    val onPlay: () -> Unit,
    /** Named on the cached chip. */
    val debridName: String = ""
)

/** Probes [items] while they are on screen. */
@Composable
fun rememberProbedSources(items: List<SourceItem>?, probe: SourceProbeCoordinator): ProbedSources {
    val context = LocalContext.current
    val state by probe.state.collectAsState()
    val pressed = remember { PressedRow() }
    DisposableEffect(items, probe) {
        // Probing downloads from peers: not on mobile data before the viewer has agreed to it.
        if (items != null && !MobileData.shouldAsk(context)) probe.start(items, File(context.cacheDir, "probe"))
        onDispose { probe.cancel() }
    }
    // The debrid cache check runs beside the probing and never holds the list back.
    LaunchedEffect(items) {
        if (items != null) DebridSession.check(context.applicationContext, items.map { it.option.infoHash })
    }
    val known by DebridSession.known.collectAsState()
    val debrid by produceState("" to emptySet<Pair<String, Int?>>(), items, known) {
        value = withContext(Dispatchers.Default) {
            val name = DebridSession.provider(context.applicationContext)?.name
            if (name == null) "" to emptySet() else name to items.orEmpty().map { it.option }.filter { option ->
                val files = known[option.infoHash.lowercase()].orEmpty()
                DebridFiles.offers(files, option.fileIdx, option.target)
            }.map { it.infoHash to it.fileIdx }.toSet()
        }
    }
    val (debridName, cached) = debrid
    val shown = remember(items, state.items, state.checking, state.finished, cached) {
        val ordered = SourceItems.withDebrid(SourceItems.withProbes(items.orEmpty(), state), cached)
        SourceItems.keepPressed(ordered, pressed.shown, pressed.index).also { pressed.shown = it }
    }
    return ProbedSources(shown, state.checking, pressed, probe::cancel, debridName)
}

/**
 * Source cards as items of a `LazyColumn`: the sources sheet. Shows the first
 * [SourceItems.PREVIEW_COUNT] cards matching [filter], then "Show all (N)". [sources] arrive ranked and mapped.
 */
fun LazyListScope.sourceListItems(
    sources: ProbedSources,
    showAll: Boolean,
    onShowAll: () -> Unit,
    onStreamClick: (TorrentOption) -> Unit,
    filter: SourceFilter = SourceFilter.ALL
) {
    val items = filter.apply(sources.items)
    if (sources.checking) {
        item(key = "sources-checking", contentType = "sources-checking") {
            Text(
                text = CHECKING_SOURCES_LABEL,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    if (items.isEmpty()) {
        item(key = "sources-filtered-out") {
            Text(
                "No sources match this filter.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        }
    }
    itemsIndexed(
        items = SourceItems.visible(items, showAll),
        // Positional keys: a re-order after probing must neither scroll the list nor recreate the pressed row.
        key = { index, _ -> "source-$index" },
        contentType = { _, _ -> "source" }
    ) { index, source ->
        // The probe re-rank holds the pressed row by its place in the unfiltered list.
        SourceCard(source, sources.items.indexOf(source), index == 0, sources.pressed, sources.debridName) { option ->
            sources.onPlay()
            onStreamClick(option)
        }
    }
    if (SourceItems.hasHidden(items, showAll)) {
        item(key = "sources-show-all", contentType = "sources-show-all") {
            OutlinedButton(
                onClick = onShowAll,
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).heightIn(min = 44.dp)
            ) {
                Text("Show all (${items.size})")
            }
        }
    }
}

/** Shown instead of an empty source list. */
@Composable
fun SourceEmptyMessage(state: SourceEmptyState, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(state.message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.canRetry) OutlinedButton(onClick = onRetry) { Text("Retry") }
    }
}

private val START_CHIPS = setOf(
    SourceItems.FAST_START_CHIP, SourceItems.SLOW_START_CHIP, SourceItems.NO_PEERS_CHIP
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceCard(
    source: SourceItem,
    index: Int,
    first: Boolean,
    pressed: PressedRow,
    debridName: String,
    onStreamClick: (TorrentOption) -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val isPressed by interactions.collectIsPressedAsState()
    DisposableEffect(isPressed) {
        if (isPressed) pressed.index = index
        onDispose { if (isPressed) pressed.index = null }
    }
    val option = source.option
    Surface(
        onClick = { onStreamClick(option) },
        interactionSource = interactions,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (first) Gold.copy(alpha = 0.45f) else OutlineVariant),
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QualityBadge(option.quality)
                    if (source.cached) DebridChip(debridName)
                    source.chips.filter { it in START_CHIPS }.forEach { StartChip(it) }
                }
                (option.site ?: option.source)?.let {
                    Text(it, fontSize = 12.sp, color = Muted, maxLines = 1)
                }
            }
            Text(
                text = option.label,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("↑ ${option.seeders}", fontSize = 12.sp, color = seedColor(option.seeders))
                Text(SourceItems.formatSize(option.sizeBytes), fontSize = 12.sp, color = Muted)
                // "4K" is already the quality badge.
                source.chips.filter { it !in START_CHIPS && it != "4K" }.forEach { DetailChip(it) }
            }
            if (!source.playable) {
                Text(
                    text = NOT_PLAYABLE_LABEL,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun seedColor(seeders: Int) = when {
    seeders >= 50 -> SeedGood
    seeders >= 10 -> SeedOk
    else -> SeedBad
}

@Composable
private fun QualityBadge(quality: String) {
    val (background, content) = when (quality) {
        "2160p" -> Gold to OnGold
        "1080p" -> Gold.copy(alpha = 0.16f) to Gold
        else -> Color(0xFF23262F) to Muted
    }
    Text(
        text = if (quality == "2160p") "4K" else quality,
        style = MaterialTheme.typography.titleSmall,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = content,
        modifier = Modifier
            .background(background, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun DebridChip(service: String) {
    Text(
        text = "⚡ $service",
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = Gold,
        maxLines = 1,
        modifier = Modifier
            .background(Gold.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun StartChip(text: String) {
    val color = if (text == SourceItems.FAST_START_CHIP) SeedGood else SeedBad
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1,
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun DetailChip(text: String) {
    Text(
        text = text,
        fontSize = 11.sp,
        color = Color(0xFFC9C1B0),
        maxLines = 1,
        modifier = Modifier
            .border(1.dp, Outline, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}
