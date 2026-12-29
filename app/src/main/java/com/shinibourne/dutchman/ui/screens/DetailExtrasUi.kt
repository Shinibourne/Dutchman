package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.layout.widthIn
import com.shinibourne.dutchman.ui.image.TileSize
import com.shinibourne.dutchman.ui.tileSize
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.shinibourne.dutchman.data.anime.AnimeRelated
import com.shinibourne.dutchman.data.extras.CastMember
import com.shinibourne.dutchman.data.extras.RelatedTitle
import com.shinibourne.dutchman.data.extras.SagaPart
import com.shinibourne.dutchman.data.extras.Trailer
import com.shinibourne.dutchman.presentation.state.DetailExtrasSections
import com.shinibourne.dutchman.presentation.state.Section
import com.shinibourne.dutchman.ui.image.ImageUrls
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Parchment

/*
 * The sections under a detail page's own content. Each one shows a skeleton of fixed height while it loads and
 * nothing at all when it failed or is empty, so the page never shows an error for an extra.
 */

/** The title and the subtitle line under a poster. */
private val POSTER_TEXT_HEIGHT = 38.dp
private val CAST_ROW_HEIGHT = 124.dp
private val ROW_PADDING = PaddingValues(horizontal = 20.dp)

/** Movies: saga, crew, trailer, similar films. */
@Composable
fun MovieExtrasBlock(extras: DetailExtrasSections, onMovieClick: (Int) -> Unit) {
    val saga by extras.saga.collectAsState()
    val cast by extras.cast.collectAsState()
    val trailer by extras.trailer.collectAsState()
    val similar by extras.similar.collectAsState()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SagaSection(saga, onMovieClick)
        CastSection(cast)
        TrailerSection(trailer)
        SimilarSection(similar, onMovieClick)
    }
}

/** TV shows: crew, trailer, similar shows. */
@Composable
fun TvExtrasBlock(extras: DetailExtrasSections, onTvClick: (Int) -> Unit) {
    val cast by extras.cast.collectAsState()
    val trailer by extras.trailer.collectAsState()
    val similar by extras.similar.collectAsState()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CastSection(cast)
        TrailerSection(trailer)
        SimilarSection(similar, onTvClick)
    }
}

/** TV and anime pages: the episode list on one tab, everything else on the other. */
enum class DetailTab(val label: String) { EPISODES("Episodes"), MORE("More like this") }

/** Two text tabs with a gold underline under the chosen one. */
@Composable
fun DetailTabs(selected: DetailTab, onSelect: (DetailTab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        DetailTab.entries.forEach { tab ->
            val chosen = tab == selected
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onSelect(tab) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = tab.label,
                    color = if (chosen) Parchment else Muted,
                    fontSize = 15.sp,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium
                )
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .width(if (chosen) 28.dp else 0.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Gold)
                )
            }
        }
    }
}

/** Anime: related seasons, similar anime. */
@Composable
fun AnimeExtrasBlock(
    related: Section<List<AnimeRelated>>,
    similar: Section<List<AnimeRelated>>,
    onAnimeClick: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimeRow("Related voyages", related, onAnimeClick)
        AnimeRow("Similar voyages", similar, onAnimeClick)
    }
}

@Composable
private fun SectionFrame(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title,
            style = sectionTitleStyle(),
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)
        )
        content()
    }
}

@Composable
private fun SagaSection(section: Section<List<SagaPart>>, onMovieClick: (Int) -> Unit) {
    if (section is Section.Hidden) return
    SectionFrame("The Saga") {
        when (section) {
            is Section.Ready -> LazyRow(
                contentPadding = ROW_PADDING,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(section.items, key = { it.id }) { part ->
                    val chip: (@Composable BoxScope.() -> Unit)? =
                        if (part.current) { { Chip("You are here", Modifier.align(Alignment.BottomStart)) } } else null
                    PosterTile(
                        poster = Poster(part.id, part.title, part.coming, ImageUrls.tmdbPoster(part.posterPath)),
                        onClick = onMovieClick,
                        highlight = part.current,
                        // The film you are on and unreleased ones go nowhere.
                        enabled = part.playable && !part.current,
                        dim = !part.playable,
                        overlay = chip
                    )
                }
            }
            else -> PosterSkeletonRow()
        }
    }
}

@Composable
private fun SimilarSection(section: Section<List<RelatedTitle>>, onClick: (Int) -> Unit) {
    if (section is Section.Hidden) return
    SectionFrame("Similar voyages") {
        when (section) {
            is Section.Ready -> LazyRow(
                contentPadding = ROW_PADDING,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(section.items, key = { it.id }) {
                    PosterTile(Poster(it.id, it.title, it.year, ImageUrls.tmdbPoster(it.posterPath), it.rating), onClick)
                }
            }
            else -> PosterSkeletonRow()
        }
    }
}

@Composable
private fun AnimeRow(title: String, section: Section<List<AnimeRelated>>, onClick: (Int) -> Unit) {
    if (section is Section.Hidden) return
    SectionFrame(title) {
        when (section) {
            is Section.Ready -> LazyRow(
                contentPadding = ROW_PADDING,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(section.items, key = { it.id }) { item ->
                    val label = item.label
                    val chip: (@Composable BoxScope.() -> Unit)? =
                        if (label != null) { { Chip(label, Modifier.align(Alignment.BottomStart)) } } else null
                    PosterTile(
                        poster = Poster(item.id, item.title, item.year?.toString(), item.cover),
                        onClick = onClick,
                        overlay = chip
                    )
                }
            }
            else -> PosterSkeletonRow()
        }
    }
}

@Composable
private fun CastSection(section: Section<List<CastMember>>) {
    if (section is Section.Hidden) return
    SectionFrame("Crew aboard") {
        when (section) {
            is Section.Ready -> LazyRow(
                contentPadding = ROW_PADDING,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(section.items, key = { index, _ -> index }) { _, member -> CastTile(member) }
            }
            else -> Row(
                Modifier.padding(horizontal = 20.dp).height(CAST_ROW_HEIGHT),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                repeat(5) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
                }
            }
        }
    }
}

/** A 64dp round photo (initials when there is none), the name in Parchment and the character muted. Not clickable. */
@Composable
private fun CastTile(member: CastMember) {
    Column(Modifier.width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            // Under the photo, so it only shows when there is none or it fails to load.
            Text(member.initials, color = Muted, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            ImageUrls.tmdbProfile(member.profilePath)?.let {
                AsyncImage(
                    model = it,
                    contentDescription = member.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }
        Text(
            member.name,
            color = Parchment,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp)
        )
        member.character?.let {
            Text(
                it,
                color = Muted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TrailerSection(section: Section<Trailer>) {
    if (section is Section.Hidden) return
    SectionFrame("Trailer") {
        val shape = RoundedCornerShape(12.dp)
        val frame = Modifier.padding(horizontal = 20.dp).widthIn(max = 520.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(shape)
        when (section) {
            is Section.Ready -> TrailerCard(section.items, frame)
            else -> Box(frame.background(MaterialTheme.colorScheme.surfaceVariant))
        }
    }
}

/** The YouTube thumbnail with a scrim, a gold play button and the video's name; opens the YouTube app, else the browser. */
@Composable
private fun TrailerCard(trailer: Trailer, modifier: Modifier) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable {
                val url = "https://www.youtube.com/watch?v=${Uri.encode(trailer.key)}"
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: ActivityNotFoundException) {
                    // No app handles https links: nothing to open.
                }
            }
    ) {
        AsyncImage(
            model = "https://img.youtube.com/vi/${Uri.encode(trailer.key)}/hqdefault.jpg",
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Background.copy(alpha = 0.25f), Background.copy(alpha = 0.8f))))
        )
        Box(
            Modifier.align(Alignment.Center).size(56.dp).background(Gold, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Play trailer", tint = OnGold, modifier = Modifier.size(34.dp))
        }
        Text(
            trailer.name,
            color = Parchment,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
        )
    }
}

@Composable
private fun PosterSkeletonRow() {
    val fill = MaterialTheme.colorScheme.surfaceVariant
    val tile = tileSize()
    Row(
        Modifier.padding(horizontal = 20.dp).height(tile.heightDp.dp + POSTER_TEXT_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(if (tile == TileSize.BIG) 8 else 4) {
            Column(Modifier.width(tile.widthDp.dp)) {
                Box(Modifier.size(width = tile.widthDp.dp, height = tile.heightDp.dp).clip(RoundedCornerShape(10.dp)).background(fill))
                Box(Modifier.padding(top = 8.dp).size(width = 80.dp, height = 12.dp).clip(RoundedCornerShape(4.dp)).background(fill))
            }
        }
    }
}

/** A small label on a poster's corner. */
@Composable
private fun Chip(text: String, modifier: Modifier) {
    Text(
        text,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = OnGold,
        maxLines = 1,
        modifier = modifier
            .padding(6.dp)
            .background(Gold, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
