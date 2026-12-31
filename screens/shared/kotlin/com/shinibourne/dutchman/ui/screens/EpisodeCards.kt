package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.ui.image.KeepTop
import com.shinibourne.dutchman.ui.image.PictureOrWheel
import com.shinibourne.dutchman.ui.isBigScreen
import com.shinibourne.dutchman.ui.isTwoPane
import com.shinibourne.dutchman.ui.screenWidthDp
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.Outline
import com.shinibourne.dutchman.ui.theme.Red
import com.shinibourne.dutchman.ui.theme.Surface

// Shows and anime on tablets and PCs: a list of episodes leaves most of a wide screen empty, so there they are cards.
// Phones keep the list, which shows twice as many at once.

@Composable
internal fun showEpisodeCards(): Boolean = isBigScreen()

/** The artwork behind the whole page. Upright it would be cropped to a few faces, so the picture stays at the top there. */
@Composable
internal fun showArtBehind(): Boolean = isTwoPane()

private const val CARD_MIN_DP = 250

/** Behind a chip that is not selected: solid enough to read over the artwork. */
@Composable
internal fun idleChip(): Color = if (showArtBehind()) Background.copy(alpha = 0.75f) else Color.Transparent

/** As many cards as fit, beside the details where those have their own side. */
@Composable
internal fun episodeCardColumns(): Int {
    val details = if (isTwoPane()) DETAILS_WIDTH_DP else 0
    return ((screenWidthDp() - details - 40) / CARD_MIN_DP).coerceAtLeast(2)
}

internal class EpisodeCard(
    val number: Int,
    val name: String?,
    val length: String? = null,
    val overview: String? = null,
    val picture: String?,
    /** 0 to 1; null when not started. */
    val progress: Float? = null,
    val current: Boolean = false,
    val watched: Boolean = false,
    /** Why it can't be watched yet. */
    val upcoming: String? = null,
    val filler: Boolean = false
)

/** One row of cards, all as tall as the tallest; the last row keeps its cards the same width. */
@Composable
internal fun EpisodeCardRow(cards: List<EpisodeCard>, columns: Int, onClick: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 20.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        for (card in cards) CardTile(card, Modifier.weight(1f).fillMaxHeight()) { onClick(card.number) }
        repeat(columns - cards.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun CardTile(card: EpisodeCard, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Surface.copy(alpha = 0.92f))
            .border(1.dp, if (card.current) Gold else Outline.copy(alpha = 0.5f), shape)
            .clickable(onClick = onClick)
            .alpha(if (card.upcoming != null) 0.6f else 1f)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(MaterialTheme.colorScheme.surfaceVariant)) {
            PictureOrWheel(card.picture, wheelSize = 40.dp, modifier = Modifier.fillMaxSize())
            card.progress?.let {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.5f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(it).height(4.dp).background(Red))
            }
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val number = "Episode ${card.number}"
            val small = listOfNotNull(number.takeIf { card.name != null }, card.length, "Filler".takeIf { card.filler }, "Watched".takeIf { card.watched })
            if (small.isNotEmpty()) Text(small.joinToString(" · "), fontSize = 12.sp, color = Muted)
            Text(
                card.name ?: number,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            card.upcoming?.let { Text(it, fontSize = 12.sp, color = Gold) }
            if (!card.overview.isNullOrBlank()) {
                Text(
                    card.overview,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** The show's artwork across the top of the whole page, dark enough to read on and gone further down. */
@Composable
internal fun ArtBehind(url: String?) {
    if (url == null) return
    Box(Modifier.fillMaxWidth().fillMaxHeight(0.7f)) {
        PictureOrWheel(url, wheelSize = 0.dp, modifier = Modifier.fillMaxSize(), keep = KeepTop)
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(listOf(Background.copy(alpha = 0.8f), Background.copy(alpha = 0.4f)))
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Background.copy(alpha = 0.2f), 0.5f to Background.copy(alpha = 0.45f), 1f to Background)
            )
        )
    }
}
