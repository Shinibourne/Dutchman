package com.shinibourne.dutchman.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.data.cast.CastDevice
import com.shinibourne.dutchman.data.cast.CastDiscovery

/** "Cast to a TV": the TVs found on the Wi-Fi, a spinner while searching, and Refresh. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastSheet(onDismiss: () -> Unit, onPick: (CastDevice) -> Unit) {
    val context = LocalContext.current
    val devices by CastDiscovery.devices.collectAsState()
    val searching by CastDiscovery.searching.collectAsState()
    val message by CastDiscovery.message.collectAsState()
    LaunchedEffect(Unit) { CastDiscovery.ensureSearched(context) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Cast to a TV",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                if (searching) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                TextButton(onClick = { CastDiscovery.refresh(context) }, enabled = !searching) { Text("Refresh") }
            }
            message?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
            if (message == null && devices.isEmpty() && !searching) {
                Text(
                    text = "No TVs found. Turn the TV on and connect it to the same Wi-Fi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
            Column(
                modifier = Modifier
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                devices.forEach { device ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(device) }
                            .padding(vertical = 12.dp)
                    ) {
                        Text(device.friendlyName, style = MaterialTheme.typography.titleMedium)
                        val details = listOf(device.manufacturer, device.modelName).filter { it.isNotBlank() }
                        if (details.isNotEmpty()) {
                            Text(
                                text = details.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
