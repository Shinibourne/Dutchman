package com.shinibourne.dutchman.ui.screens

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.ui.image.PictureOrWheel
import com.shinibourne.dutchman.presentation.state.DetailsMeta
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.Parchment

/** The round back button laid over the backdrop. */
@Composable
fun BoxBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .statusBarsPadding()
            .padding(start = 12.dp, top = 14.dp)
            .size(44.dp)
            // Solid enough to read over busy banner art and over the Play button once the page scrolls under it.
            .background(Background.copy(alpha = 0.85f), CircleShape)
            .border(1.dp, Parchment.copy(alpha = 0.15f), CircleShape)
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}

/** The back button; once the page has [scrolled] past its title, on a bar with that title, so nothing shows through. */
@Composable
fun DetailsTopBar(title: String?, scrolled: Boolean, onBackClick: () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        if (scrolled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Background)
                    // Keeps taps off the tabs and buttons that are under it.
                    .pointerInput(Unit) { detectTapGestures {} }
                    .statusBarsPadding()
                    .height(72.dp)
                    .padding(start = 68.dp, end = 20.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        BoxBackButton(onBackClick)
    }
}

/** How far down the page's title is out of sight, or nearly. */
internal val TitleScroll = 200.dp

@Composable
internal fun titleScrolledAway(list: LazyListState): Boolean {
    val limit = with(LocalDensity.current) { TitleScroll.roundToPx() }
    val away by remember(list, limit) {
        derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > limit }
    }
    return away
}

@Composable
internal fun titleScrolledAway(page: ScrollState): Boolean {
    val limit = with(LocalDensity.current) { TitleScroll.roundToPx() }
    val away by remember(page, limit) { derivedStateOf { page.value > limit } }
    return away
}

/** Backdrop, title, meta row, overview and the primary button, shared by the movie, TV and anime screens. */
@Composable
fun DetailsHeader(
    title: String,
    originalTitle: String?,
    backdropUrl: String?,
    rating: Double?,
    meta: String,
    overview: String?,
    playLabel: String,
    onPlay: () -> Unit,
    /** The stash toggle beside the play button; hidden when [onToggleStash] is null. */
    stashed: Boolean = false,
    onToggleStash: (() -> Unit)? = null,
    playEnabled: Boolean = true,
    /** A short gold line under the meta row. */
    note: String? = null
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(250.dp)
                .background(Brush.verticalGradient(listOf(Color(0xFF3A1C24), Background)))
        ) {
            PictureOrWheel(backdropUrl, wheelSize = 96.dp, modifier = Modifier.fillMaxSize())
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(90.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Background)))
            )
        }
        // 250dp backdrop less the 34dp overlap.
        Column(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 216.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontSize = 28.sp,
                    lineHeight = 31.sp,
                    fontWeight = FontWeight.Bold
                )
                originalTitle?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Muted) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailsMeta.rating(rating)?.let {
                    Text(it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Gold)
                }
                Text(meta, fontSize = 12.sp, color = Muted)
            }
            note?.let { Text(it, fontSize = 12.sp, color = Gold) }
            if (!overview.isNullOrBlank()) Overview(overview)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onPlay,
                    enabled = playEnabled,
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(playLabel, fontWeight = FontWeight.SemiBold)
                }
                if (onToggleStash != null) BookmarkButton(stashed, onToggleStash)
            }
        }
    }
}

@Composable
private fun Overview(text: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var truncated by rememberSaveable { mutableStateOf(false) }
    Column {
        Text(
            text,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            color = Color(0xFFC9C1B0),
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) truncated = it.hasVisualOverflow }
        )
        if (truncated) {
            // A TextButton keeps the touch target at 48dp.
            androidx.compose.material3.TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Less" else "More")
            }
        }
    }
}
