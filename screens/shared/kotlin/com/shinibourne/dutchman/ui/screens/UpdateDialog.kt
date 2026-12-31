package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.AppConfig
import com.shinibourne.dutchman.data.update.Update

/** A newer version is out. The download runs in the browser. */
@Composable
fun UpdateDialog(update: Update, onDownload: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Dutchman ${update.version} is out") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (update.notes.isNotEmpty()) Text(update.notes)
                Text(
                    // On Linux the app is one file that nothing installs.
                    (if ("linux-x64" in AppConfig.abis) "Open the new file instead of this one."
                    else "It installs over this version.") + " Your stash, history and settings stay."
                )
            }
        },
        confirmButton = { TextButton(onClick = onDownload) { Text("Download") } },
        dismissButton = { TextButton(onClick = onLater) { Text("Later") } }
    )
}
