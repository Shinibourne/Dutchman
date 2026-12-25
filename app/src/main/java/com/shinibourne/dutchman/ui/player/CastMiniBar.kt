package com.shinibourne.dutchman.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shinibourne.dutchman.data.cast.MiniBarPolicy
import com.shinibourne.dutchman.presentation.viewmodel.CastRemoteViewModel
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.NavBar
import com.shinibourne.dutchman.ui.theme.NavBarBorder
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Parchment
import com.shinibourne.dutchman.ui.theme.Surface

/**
 * The app-wide casting bar: poster thumb, title and "On {TV}", play/pause, and a thin gold progress line along its top
 * edge. [MiniBarPolicy.HEIGHT_DP] tall. Tapping it opens the remote; it has no swipe, so the cast can't be dismissed
 * by accident.
 */
@Composable
fun CastMiniBar(viewModel: CastRemoteViewModel, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsState()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(MiniBarPolicy.HEIGHT_DP.dp)
            .background(NavBar)
            .clickable(onClick = onOpen)
    ) {
        // Progress line along the top edge, over a faint full-width track.
        Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(NavBarBorder))
        Box(modifier = Modifier.fillMaxWidth(state.progress).height(2.dp).background(Gold))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(MiniBarPolicy.HEIGHT_DP.dp)
                .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = state.posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 38.dp, height = 52.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Surface)
            )
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = listOfNotNull(state.title, state.subtitle).joinToString(" · "),
                    color = Parchment,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "On ${state.deviceName}",
                    color = Muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Gold)
                    .semantics { contentDescription = if (state.playing) "Pause" else "Play" }
                    .clickable(onClick = viewModel::playPause),
                contentAlignment = Alignment.Center
            ) {
                if (state.busy) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = OnGold)
                } else {
                    PlayPauseGlyph(playing = state.playing, color = OnGold, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}
