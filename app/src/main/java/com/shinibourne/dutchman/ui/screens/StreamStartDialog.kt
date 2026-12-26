package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.data.torrent.StreamStatus
import com.shinibourne.dutchman.service.TorrentStreamService
import kotlinx.coroutines.delay

/** Waiting this long without a byte shows the dead-torrent hint. */
private const val NO_DATA_HINT_MS = 30_000L

@Composable
fun StreamStartDialog(
    status: StreamStatus,
    /** What is starting, e.g. "Title · S1 E2". */
    playing: String?,
    onCancel: () -> Unit,
    onBackToSources: () -> Unit = onCancel
) {
    val isError = status.state == StreamState.ERROR
    val waiting = status.state == StreamState.FETCHING_METADATA || status.state == StreamState.BUFFERING
    val receiving = status.downloadSpeedBps > 0
    var timedOut by remember { mutableStateOf(false) }
    // Restarts whenever data starts or stops; moving from metadata to buffering keeps the clock running.
    LaunchedEffect(waiting, receiving) {
        timedOut = false
        if (waiting && !receiving) {
            delay(NO_DATA_HINT_MS)
            timedOut = true
        }
    }
    val noData = timedOut && waiting && !receiving && !status.debrid
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(if (isError) "Stream failed" else "Starting stream") },
        text = {
            Column {
            if (playing != null) {
                Text(
                    playing,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            Text(
                if (isError) {
                    status.error ?: "Unknown error"
                } else if (status.debrid) {
                    "Getting link from ${status.debridName}…"
                } else {
                    val phase = when (status.state) {
                        StreamState.BUFFERING -> "Starting… ${status.bufferedPercent}%"
                        else -> "Fetching metadata…"
                    }
                    val stats = "$phase\n${TorrentStreamService.formatSpeed(status.downloadSpeedBps)} • ${status.peers} peers"
                    stats
                }
            )
            if (noData) {
                Text(
                    "No peers are sending data — try another source.",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
            }
        },
        dismissButton = if (noData) {
            { TextButton(onClick = onBackToSources) { Text("Back to sources") } }
        } else null,
        confirmButton = {
            TextButton(onClick = onCancel) { Text(if (isError) "Close" else "Cancel") }
        }
    )
}
