package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.shinibourne.dutchman.presentation.viewmodel.TransferState
import com.shinibourne.dutchman.presentation.viewmodel.TransferViewModel

private const val DIGITS = 4

/** Whatever the transfer needs to show. Leaving the page ends it. */
@Composable
internal fun TransferDialogs(viewModel: TransferViewModel) {
    val state by viewModel.state.collectAsState()
    DisposableEffect(viewModel) { onDispose { viewModel.close() } }
    when (val now = state) {
        TransferState.Closed -> Unit
        is TransferState.Showing -> Message("Code for the other device", "Cancel", viewModel::close) {
            now.note?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Text(
                now.code,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 10.sp
            )
            Text(
                "On the other device, open Settings, choose \"Enter a code\" and type this. Both must be on the same Wi-Fi. " +
                    "Keep this open; the code works for 5 minutes."
            )
        }
        TransferState.Expired -> Message("The code has expired", "Close", viewModel::close, "New code" to viewModel::showCode) {
            Text("No device used it within 5 minutes.")
        }
        is TransferState.Entering -> EnterCode(now, viewModel::join, viewModel::close)
        is TransferState.Done -> Message("Transfer complete", "Done", viewModel::close) {
            Text(now.summary)
            Text("${now.device} got everything from this device too.")
        }
        is TransferState.Failed -> Message("The transfer failed", "Close", viewModel::close) { Text(now.message) }
    }
}

@Composable
private fun Message(
    title: String,
    close: String,
    onClose: () -> Unit,
    action: Pair<String, () -> Unit>? = null,
    content: @Composable () -> Unit
) = AlertDialog(
    onDismissRequest = onClose,
    // A stray tap must not end a transfer.
    properties = DialogProperties(dismissOnClickOutside = false),
    title = { Text(title) },
    text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() } },
    confirmButton = {
        if (action != null) TextButton(onClick = action.second) { Text(action.first) } else TextButton(onClick = onClose) { Text(close) }
    },
    dismissButton = if (action != null) ({ TextButton(onClick = onClose) { Text(close) } }) else null
)

@Composable
private fun EnterCode(state: TransferState.Entering, onJoin: (String) -> Unit, onClose: () -> Unit) {
    var code by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val ready = code.length == DIGITS && !state.busy
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onClose,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("Enter the code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("On the other device, open Settings and choose \"Show a code\".")
                OutlinedTextField(
                    value = code,
                    onValueChange = { typed -> code = typed.filter { it in '0'..'9' }.take(DIGITS) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    enabled = !state.busy,
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(
                        fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 8.sp, textAlign = TextAlign.Center
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (ready) onJoin(code) })
                )
                if (state.busy) Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Looking for the other device…")
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { onJoin(code) }, enabled = ready) { Text("Transfer") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}
