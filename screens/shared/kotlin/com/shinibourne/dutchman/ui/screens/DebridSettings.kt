package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.AppIcon
import com.shinibourne.dutchman.ui.iconPainter
import com.shinibourne.dutchman.ui.theme.OutlineVariant
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.data.debrid.DebridService
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shinibourne.dutchman.presentation.viewmodel.DebridSettingsViewModel

/** The rows of the "Debrid" section. */
@Composable
internal fun DebridSettings(viewModel: DebridSettingsViewModel = viewModel { DebridSettingsViewModel() }) {
    val service by viewModel.service.collectAsState()
    val hasKey by viewModel.hasKey.collectAsState()
    val enabled by viewModel.enabled.collectAsState()
    val status by viewModel.status.collectAsState()
    val clipboard = LocalClipboardManager.current
    // Not saveable on purpose: the typed key must not end up in saved instance state.
    var key by remember(service) { mutableStateOf("") }
    var visible by remember(service) { mutableStateOf(false) }

    ProviderChoice(service, viewModel::select)
    RowDivider()
    Column(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(if (hasKey) "API key (saved)" else "API key") },
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrect = false),
            trailingIcon = {
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        iconPainter(if (visible) AppIcon.EYE_OFF else AppIcon.EYE),
                        contentDescription = if (visible) "Hide key" else "Show key"
                    )
                }
            }
        )
        Row {
            TextButton(onClick = { clipboard.getText()?.let { key = it.text.trim() } }) { Text("Paste") }
            TextButton(
                enabled = key.isNotBlank(),
                onClick = {
                    viewModel.save(key)
                    key = ""
                    visible = false
                }
            ) { Text("Save") }
            TextButton(enabled = hasKey || key.isNotBlank(), onClick = { viewModel.test(key) }) {
                Text("Test connection")
            }
        }
        status?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface) }
        Text(
            service.keyHelp,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (hasKey) {
        RowDivider()
        ToggleRow(
            title = "Use ${service.label} for cached sources",
            detail = "Cached sources play straight from ${service.label}. Others stream from peers.",
            checked = enabled,
            onCheckedChange = viewModel::setEnabled
        )
        RowDivider()
        SettingsRow(title = "Remove key", titleColor = com.shinibourne.dutchman.ui.theme.ErrorRed, onClick = viewModel::removeKey)
    }
}

/** "Provider": TorBox · Premiumize, with a pill on a service nobody has run against a real account. */
@Composable
private fun ProviderChoice(selected: DebridService, onSelect: (DebridService) -> Unit) {
    // The label has its own line: next to the chips a phone leaves it too little width.
    Text("Provider", fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp))
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DebridService.entries.forEach { service ->
            val active = service == selected
            PillChip(
                label = service.label,
                onClick = { onSelect(service) },
                background = if (active) Gold.copy(alpha = 0.16f) else Color.Transparent,
                content = if (active) Gold else Muted,
                border = if (active) Gold else OutlineVariant,
                height = 32
            )
            if (service.untested) UntestedPill()
        }
    }
}

@Composable
private fun UntestedPill() {
    Text(
        "Untested",
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = Muted,
        maxLines = 1,
        modifier = Modifier
            .border(1.dp, OutlineVariant, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
