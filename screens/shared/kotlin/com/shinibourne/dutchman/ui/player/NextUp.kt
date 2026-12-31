package com.shinibourne.dutchman.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.playback.AutoplayPolicy
import com.shinibourne.dutchman.data.playback.NextButtonPolicy
import com.shinibourne.dutchman.data.playback.NextButtonState
import com.shinibourne.dutchman.data.playback.NextEpisode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine

/** "Up next · S1 · E6 · Playing in 5", counting down to [onPlayNow]; Cancel keeps the player where it is. */
@Composable
fun UpNextCard(
    next: NextEpisode,
    modifier: Modifier,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    /** In the small floating window there is only room for the countdown. */
    small: Boolean = false
) {
    val playNow by rememberUpdatedState(onPlayNow)
    var remaining by remember(next) { mutableIntStateOf(AutoplayPolicy.COUNTDOWN_SECONDS) }
    LaunchedEffect(next) {
        while (remaining > 0) {
            delay(1_000)
            remaining--
        }
        playNow()
    }
    if (small) {
        Text(
            text = "Next in $remaining",
            modifier = modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 12.sp
        )
        return
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "UP NEXT",
            color = MaterialTheme.colorScheme.primary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp
        )
        Text(
            text = next.label,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Playing in $remaining",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onPlayNow,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                )
            ) { Text("Play now ▶") }
            OutlinedButton(onClick = onCancel) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** "Next: S1 · E6 ▶", shown near the end of the episode and hidden again by a seek back. */
@Composable
fun NextEpisodeButton(
    backend: PlaybackBackend,
    next: NextEpisode,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var state by remember(backend) { mutableStateOf(NextButtonState()) }
    LaunchedEffect(backend) {
        combine(backend.position, backend.duration) { position, duration -> position to duration }
            .collect { (position, duration) -> state = NextButtonPolicy.update(state, position, duration) }
    }
    if (state.visible) {
        Button(
            onClick = onClick,
            modifier = modifier,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary
            )
        ) {
            Text("Next: ${next.label} ▶")
        }
    }
}
