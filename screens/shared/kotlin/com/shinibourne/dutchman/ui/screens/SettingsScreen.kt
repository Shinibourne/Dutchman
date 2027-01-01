package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.AppConfig
import com.shinibourne.dutchman.ui.rememberFileOpener
import com.shinibourne.dutchman.ui.rememberFileSaver
import com.shinibourne.dutchman.data.logs.LogFile
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shinibourne.dutchman.data.backup.BackupFormat
import com.shinibourne.dutchman.data.settings.AppLanguage
import com.shinibourne.dutchman.data.settings.QualityPreference
import com.shinibourne.dutchman.data.settings.SubtitleChoice
import com.shinibourne.dutchman.data.settings.CacheStorage
import com.shinibourne.dutchman.presentation.viewmodel.SettingsViewModel
import com.shinibourne.dutchman.presentation.viewmodel.TransferViewModel
import com.shinibourne.dutchman.ui.player.PlayerMode
import com.shinibourne.dutchman.ui.theme.ErrorRed

private enum class Confirm { CACHE, HISTORY }

private enum class Picker(val title: String) {
    QUALITY("Preferred quality"), AUDIO("Audio language"), SUBTITLES("Subtitle language")
}

private const val TMDB_CREDIT =
    "Movie and TV data from TMDB. This product uses the TMDB API but is not endorsed or certified by TMDB."

private val SegmentIdleText = Color(0xFFC9C1B0)

private val PlayerChoices = listOf(
    PlayerMode.AUTO to "Auto",
    PlayerMode.EXO_ONLY to "ExoPlayer",
    PlayerMode.VLC_ONLY to "VLC"
)

/** "Captain's quarters". Only rows that work today. */
@Composable
fun SettingsScreen(onBack: () -> Unit, onLicences: () -> Unit, viewModel: SettingsViewModel = viewModel { SettingsViewModel() }) {
    val transfer = viewModel { TransferViewModel() }
    val quality by viewModel.preferredQuality.collectAsState()
    val languages by viewModel.languages.collectAsState()
    val warnOnMobileData by viewModel.warnOnMobileData.collectAsState()
    var picker by remember { mutableStateOf<Picker?>(null) }
    val playerMode by viewModel.playerMode.collectAsState()
    val autoplayNext by viewModel.autoplayNext.collectAsState()
    val cacheBytes by viewModel.cacheBytes.collectAsState()
    val checkUpdates by viewModel.checkUpdates.collectAsState()
    val checkingUpdate by viewModel.checkingUpdate.collectAsState()
    val streaming by viewModel.streaming.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var confirm by remember { mutableStateOf<Confirm?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.refreshCache()
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }

    val saveBackup = rememberFileSaver("application/json", viewModel::exportTo)
    val openBackup = rememberFileOpener(viewModel::importFrom)
    val saveLogs = rememberFileSaver("text/plain", viewModel::exportLogs)

    val cacheText = cacheBytes?.let { CacheStorage.formatBytes(it) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { SettingsHeader("Captain's quarters", onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .readableWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Section("Playback") {
                if (AppConfig.phone) {
                    PlayerModePicker(selected = playerMode, onSelect = viewModel::setPlayerMode)
                    RowDivider()
                }
                ToggleRow(
                    title = "Autoplay next episode",
                    detail = "Starts the next episode 5 seconds after one ends.",
                    checked = autoplayNext,
                    onCheckedChange = viewModel::setAutoplayNext
                )
                RowDivider()
                SettingsRow(title = Picker.QUALITY.title, value = quality.label, onClick = { picker = Picker.QUALITY })
                RowDivider()
                SettingsRow(
                    title = Picker.AUDIO.title,
                    value = languages.audio?.label ?: "Original",
                    onClick = { picker = Picker.AUDIO }
                )
                RowDivider()
                SettingsRow(
                    title = Picker.SUBTITLES.title,
                    value = languages.subtitle.label,
                    onClick = { picker = Picker.SUBTITLES }
                )
                Note("Applies to the next playback." + if (AppConfig.phone) " While casting, use your TV remote." else "")
                if (AppConfig.phone) {
                    RowDivider()
                    ToggleRow(
                        title = "Warn on mobile data",
                        detail = "Asks before streaming without Wi-Fi.",
                        checked = warnOnMobileData,
                        onCheckedChange = viewModel::setWarnOnMobileData
                    )
                }
            }

            Section("Debrid") { DebridSettings() }

            Section("Storage") {
                SettingsRow(
                    title = "Clear cache",
                    value = if (streaming) "Stream running" else cacheText?.let { "$it used" } ?: "Measuring…",
                    enabled = !streaming,
                    onClick = { confirm = Confirm.CACHE }
                )
                RowDivider()
                SettingsRow(
                    title = "Clear watch history",
                    titleColor = ErrorRed,
                    onClick = { confirm = Confirm.HISTORY }
                )
            }

            Section("Transfer") {
                SettingsRow(title = "Show a code", onClick = transfer::showCode)
                RowDivider()
                SettingsRow(title = "Enter a code", onClick = transfer::enterCode)
                Note(
                    "Brings your stash, history and resume positions together on two devices on the same Wi-Fi. " +
                        "Nothing is removed, and debrid keys stay where they are."
                )
            }

            Section("Backup") {
                SettingsRow(
                    title = "Export backup",
                    onClick = { saveBackup(BackupFormat.defaultFileName(System.currentTimeMillis())) }
                )
                RowDivider()
                SettingsRow(
                    title = "Import backup",
                    onClick = openBackup
                )
            }

            Section("About") {
                SettingsRow(title = "Version", value = "${AppConfig.version} (${AppConfig.versionCode})")
                RowDivider()
                ToggleRow(
                    title = "Check for updates",
                    detail = "Looks for a new version once a day.",
                    checked = checkUpdates,
                    onCheckedChange = viewModel::setCheckUpdates
                )
                RowDivider()
                SettingsRow(
                    title = "Check now",
                    value = if (checkingUpdate) "Checking…" else null,
                    enabled = !checkingUpdate,
                    onClick = { viewModel.checkForUpdate() }
                )
                RowDivider()
                SettingsRow(title = "Build type", value = AppConfig.buildType)
                RowDivider()
                SettingsRow(title = "Commit", value = AppConfig.commit)
                RowDivider()
                SettingsRow(title = "Open-source licences", onClick = onLicences)
                RowDivider()
                SettingsRow(title = "Data sources")
                Note(TMDB_CREDIT)
                Note("Anime data from AniList.")
                RowDivider()
                SettingsRow(
                    title = "Export logs",
                    onClick = { saveLogs(LogFile.name(System.currentTimeMillis())) }
                )
                Note("Includes the last crash. Keys and links are removed.")
                if (AppConfig.debug) {
                    RowDivider()
                    SettingsRow(
                        title = "Check the backup site (debug builds only)",
                        enabled = !checkingUpdate,
                        onClick = { viewModel.checkForUpdate(backupOnly = true) }
                    )
                    RowDivider()
                    SettingsRow(
                        title = "Test crash (debug builds only)",
                        titleColor = ErrorRed,
                        onClick = { throw IllegalStateException("Test crash from Settings") }
                    )
                }
            }
        }
    }

    TransferDialogs(transfer)

    when (picker) {
        Picker.QUALITY -> ChoiceSheet(
            title = Picker.QUALITY.title,
            choices = QualityPreference.entries,
            selected = quality,
            label = { it.label },
            onSelect = viewModel::setPreferredQuality,
            onDismiss = { picker = null }
        )
        Picker.AUDIO -> ChoiceSheet(
            title = Picker.AUDIO.title,
            choices = listOf<AppLanguage?>(null) + AppLanguage.entries,
            selected = languages.audio,
            label = { it?.label ?: "Original" },
            onSelect = viewModel::setAudioLanguage,
            onDismiss = { picker = null }
        )
        Picker.SUBTITLES -> ChoiceSheet(
            title = Picker.SUBTITLES.title,
            choices = SubtitleChoice.choices,
            selected = languages.subtitle,
            label = { it.label },
            onSelect = viewModel::setSubtitleLanguage,
            onDismiss = { picker = null }
        )
        null -> Unit
    }

    when (confirm) {
        Confirm.CACHE -> ConfirmDialog(
            title = "Clear cache?",
            text = "Deletes the temporary torrent data" + (cacheText?.let { " ($it)" } ?: "") +
                ". Titles download again when you play them.",
            confirmLabel = "Clear",
            onConfirm = {
                confirm = null
                viewModel.clearCache()
            },
            onDismiss = { confirm = null }
        )
        Confirm.HISTORY -> ConfirmDialog(
            title = "Clear watch history?",
            text = "Removes Continue the voyage and every saved resume position. Your stash stays.",
            confirmLabel = "Clear",
            onConfirm = {
                confirm = null
                viewModel.clearWatchHistory()
            },
            onDismiss = { confirm = null }
        )
        null -> Unit
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
    )
}

/** A bottom sheet of radio rows; choosing one closes it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceSheet(
    title: String,
    choices: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
                .selectableGroup()
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            for (choice in choices) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = choice == selected, role = Role.RadioButton) {
                            onSelect(choice)
                            onDismiss()
                        }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label(choice),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    RadioButton(selected = choice == selected, onClick = null)
                }
            }
        }
    }
}

/** Fills a phone; on wider screens a column in the middle, so a row's switch isn't far from its name. */
internal fun Modifier.readableWidth(): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 680.dp).fillMaxWidth()

@Composable
internal fun SettingsHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 11.sp,
                letterSpacing = 1.5.sp,
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
            content = content
        )
    }
}

@Composable
internal fun RowDivider() {
    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

/** Title on the left; [value] in muted text and a chevron on the right. No [onClick]: a read-only row. */
@Composable
internal fun SettingsRow(
    title: String,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    titleColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val base = Modifier
        .fillMaxWidth()
        .alpha(if (enabled) 1f else 0.45f)
    val modifier = if (onClick != null) base.clickable(enabled = enabled, onClick = onClick) else base
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            color = titleColor,
            modifier = Modifier.weight(1f)
        )
        if (value != null) {
            Text(text = value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClick != null) {
            Text(
                text = "›",
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

/** Title and a short explanation on the left, a switch on the right; the whole row toggles it. */
@Composable
internal fun ToggleRow(title: String, detail: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 44.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(text = detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary
            )
        )
    }
}

/** Three-way segmented control: the chosen player is gold. */
@Composable
private fun PlayerModePicker(selected: PlayerMode, onSelect: (PlayerMode) -> Unit) {
    Column(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = "Default player", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.background)
                .padding(3.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for ((mode, label) in PlayerChoices) {
                val on = mode == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(mode) }),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (on) MaterialTheme.colorScheme.onPrimary else SegmentIdleText
                    )
                }
            }
        }
        Text(
            text = "Applies to the next playback.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = ErrorRed) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
