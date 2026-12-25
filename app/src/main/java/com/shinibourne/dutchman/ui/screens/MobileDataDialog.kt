package com.shinibourne.dutchman.ui.screens

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.anime.AnimeOptions
import com.shinibourne.dutchman.presentation.state.SourceItems

/**
 * The size of the file [option] would play, or null when unknown. A pack's size is usually the whole torrent (or an
 * average), except for a Torrentio row that names its file.
 */
fun playedFileSize(option: TorrentOption): Long? {
    val pack = option.isPack || AnimeOptions.BATCH_CHIP in option.extraChips
    return option.sizeBytes?.takeIf { !pack || (option.site == "Torrentio" && option.fileIdx != null) }
}

@Composable
fun MobileDataDialog(sizeBytes: Long?, onAccept: () -> Unit, onCancel: () -> Unit) {
    val size = sizeBytes?.let { "This source is ${SourceItems.formatSize(it)}. " }.orEmpty()
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Streaming on mobile data") },
        text = { Text(size + "It will use your data plan.") },
        confirmButton = { TextButton(onClick = onAccept) { Text("Stream anyway") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}
