package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.image.KeepTop
import com.shinibourne.dutchman.ui.image.ImageUrls
import com.shinibourne.dutchman.ui.isBigScreen
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.ui.image.PictureOrWheel
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Outline
import com.shinibourne.dutchman.ui.theme.Parchment

@Composable
private fun heroHeight() = if (isBigScreen()) 340.dp else 220.dp

/** What a home tab's banner shows; [imageUrl] is a full URL. */
data class HeroTitle(val title: String, val imageUrl: String?)

/** Which title of a ranked row goes in the banner. */
object HeroPick {
    private const val LOOK_AHEAD = 10

    /** The best-ranked title with a wide image, looking at the first few only; else the first title. */
    fun <T> of(ranked: List<T>, hasWideImage: (T) -> Boolean): T? =
        ranked.take(LOOK_AHEAD).firstOrNull(hasWideImage) ?: ranked.firstOrNull()
}

/** The banner at the top of a home tab. While [loading] it keeps its height, so the rows below don't jump. */
@Composable
fun HeroSlot(hero: HeroTitle?, loading: Boolean, onPlay: () -> Unit, onOpen: () -> Unit) {
    if (hero != null) {
        Hero(hero, onPlay, onOpen)
    } else if (loading) {
        Box(Modifier.fillMaxWidth().height(heroHeight()), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun Hero(title: HeroTitle, onPlay: () -> Unit, onOpen: () -> Unit) {
    val big = isBigScreen()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(heroHeight())
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        PictureOrWheel(if (big) ImageUrls.wider(title.imageUrl) else title.imageUrl, wheelSize = 96.dp, modifier = Modifier.fillMaxSize(), keep = KeepTop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to Background)))
        Column(modifier = Modifier.align(Alignment.BottomStart).padding(if (big) 28.dp else 16.dp)) {
            Text("TODAY'S BOUNTY", fontSize = 11.sp, letterSpacing = 2.sp, color = Gold)
            Text(
                title.title,
                style = MaterialTheme.typography.headlineSmall,
                fontSize = if (big) 34.sp else 24.sp,
                lineHeight = if (big) 40.sp else 32.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onPlay,
                    modifier = Modifier.height(44.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Set sail")
                }
                OutlinedButton(
                    onClick = onOpen,
                    modifier = Modifier.height(44.dp),
                    border = BorderStroke(1.dp, Outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Parchment.copy(alpha = 0.06f),
                        contentColor = Parchment
                    )
                ) {
                    Text("Details")
                }
            }
        }
    }
}
