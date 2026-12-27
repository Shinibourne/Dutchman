package com.shinibourne.dutchman.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.about.Licence
import com.shinibourne.dutchman.data.about.Licences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** "Open-source licences": the list, then the full text of the one tapped. */
@Composable
fun LicencesScreen(onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val licence = Licences.all.firstOrNull { it.name == open }
    BackHandler(enabled = licence != null) { open = null }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            SettingsHeader(licence?.name ?: "Open-source licences") { if (licence != null) open = null else onBack() }
        }
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding).readableWidth()
        if (licence != null) {
            LicenceText(licence, modifier)
        } else {
            LazyColumn(modifier = modifier) {
                items(Licences.all, key = { it.name }) { entry ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { open = entry.name }
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        Text(entry.name, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            "${entry.holder} · ${entry.licence}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    RowDivider()
                }
            }
        }
    }
}

@Composable
private fun LicenceText(licence: Licence, modifier: Modifier) {
    val context = LocalContext.current
    val paragraphs by produceState(emptyList<String>(), licence.asset) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("licenses/${licence.asset}").bufferedReader().use { it.readText() }.split("\n\n")
        }
    }
    LazyColumn(modifier = modifier, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)) {
        items(paragraphs) {
            Text(
                it,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp)
            )
        }
    }
}
