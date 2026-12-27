package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.isBigScreen
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.presentation.state.SourceEmptyState
import com.shinibourne.dutchman.presentation.state.SourceFilter
import com.shinibourne.dutchman.presentation.state.SourceItem
import com.shinibourne.dutchman.presentation.state.SourceProbeCoordinator
import com.shinibourne.dutchman.presentation.state.UiState
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.Outline

/** "Choose your ship": the sources of one movie or episode. Sources are probed while the sheet is open. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesSheet(
    subtitle: String,
    streams: UiState<List<SourceItem>>,
    probe: SourceProbeCoordinator,
    emptyState: (allFailed: Boolean) -> SourceEmptyState,
    onRetry: () -> Unit,
    onStreamClick: (TorrentOption) -> Unit,
    onDismiss: () -> Unit
) {
    // Nothing was searched (the process was restarted with the sheet open).
    LaunchedEffect(Unit) { if (streams is UiState.Idle) onDismiss() }
    var filter by rememberSaveable { mutableStateOf(SourceFilter.ALL) }
    // New source list -> collapsed again.
    var showAll by remember(streams, filter) { mutableStateOf(false) }
    val probed = rememberProbedSources((streams as? UiState.Success)?.data, probe)
    // "Instant" disappears with the last cached row (another episode, debrid turned off).
    if (probed.items.isNotEmpty() && filter !in SourceFilter.available(probed.items)) filter = SourceFilter.ALL

    // The player rotates to landscape and back while this sheet stays open. The sheet's popup window keeps the
    // landscape width and offset, so after returning it sits off-centre. Rebuilding it per orientation fixes that.
    val orientation = LocalConfiguration.current.orientation
    key(orientation) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = if (isBigScreen()) 760.dp else Dp.Unspecified,
        containerColor = Background
    ) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text(
                        "Choose your ship",
                        style = MaterialTheme.typography.titleLarge,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(subtitle, fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SourceFilter.available(probed.items).forEach { choice ->
                    val selected = choice == filter
                    PillChip(
                        label = choice.label,
                        onClick = { filter = choice },
                        background = if (selected) Gold.copy(alpha = 0.14f) else Color.Transparent,
                        content = if (selected) Gold else Color(0xFFC9C1B0),
                        border = if (selected) Gold else Outline,
                        height = 34
                    )
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)
            ) {
                when (streams) {
                    is UiState.Idle -> {}
                    is UiState.Loading -> item(key = "sources-loading") {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    is UiState.Error -> item(key = "sources-error") {
                        SourceEmptyMessage(emptyState(true), onRetry)
                    }
                    is UiState.Success -> if (streams.data.isEmpty()) {
                        item(key = "sources-empty") { SourceEmptyMessage(emptyState(false), onRetry) }
                    } else {
                        sourceListItems(probed, showAll, { showAll = true }, onStreamClick, filter)
                    }
                }
            }
        }
    }
    }
}

/** A selectable pill. The clickable `Surface` pads its touch target to 48dp. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PillChip(
    label: String,
    onClick: () -> Unit,
    background: Color,
    content: Color,
    border: Color,
    height: Int
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape((height / 2).dp),
        color = background,
        contentColor = content,
        border = BorderStroke(1.dp, border)
    ) {
        Box(Modifier.height(height.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
