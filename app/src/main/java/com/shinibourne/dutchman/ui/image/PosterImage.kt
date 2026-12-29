package com.shinibourne.dutchman.ui.image

import androidx.compose.ui.BiasAlignment
import com.shinibourne.dutchman.ui.tileSize
import androidx.compose.foundation.layout.Spacer
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Scale
import com.shinibourne.dutchman.R
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Parchment

/** The dark red the details page fades from. */
private val FallbackTop = Color(0xFF3A1C24)

/** The request every poster uses, shown or prefetched, so both hit the same memory and disk cache entry. */
internal fun posterRequest(context: Context, url: String, density: Float, tile: TileSize): ImageRequest =
    ImageRequest.Builder(context)
        .data(url)
        .size(tile.widthPx(density), tile.heightPx(density))
        .scale(Scale.FILL)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .diskCachePolicy(CachePolicy.ENABLED)
        .build()

/** A poster decoded at tile size: surface-coloured while loading, the ship's wheel and the title when missing or failed. */
@Composable
fun PosterImage(url: String?, title: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val tile = tileSize()
    var failed by remember(url) { mutableStateOf(false) }
    if (url.isNullOrBlank() || failed) {
        PosterFallback(title, modifier)
        return
    }
    val request = remember(url, density, tile) { posterRequest(context, url, density, tile) }
    AsyncImage(
        model = request,
        contentDescription = title,
        modifier = modifier,
        contentScale = ContentScale.Crop,
        placeholder = ColorPainter(MaterialTheme.colorScheme.surface),
        onError = { failed = true }
    )
}

@Composable
private fun PosterFallback(title: String, modifier: Modifier) {
    Column(
        modifier = modifier
            .background(Brush.verticalGradient(listOf(FallbackTop, MaterialTheme.colorScheme.surface)))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // A set share of the height, so the wheel stays put however long the title is, clear of the rating above it.
        Spacer(Modifier.weight(0.3f))
        Icon(
            painter = painterResource(R.drawable.ic_ship_wheel),
            contentDescription = null,
            tint = Gold.copy(alpha = 0.7f),
            modifier = Modifier.size(36.dp)
        )
        Text(
            title,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = Parchment,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.7f).padding(top = 10.dp)
        )
    }
}

/** For wide banners: what doesn't fit comes mostly off the bottom, so faces stay in. */
val KeepTop: Alignment = BiasAlignment(horizontalBias = 0f, verticalBias = -0.7f)

/** Any other picture (backdrop, episode still): cropped to fill, a faint ship's wheel when it's missing or fails. */
@Composable
fun PictureOrWheel(url: String?, wheelSize: Dp, modifier: Modifier = Modifier, keep: Alignment = Alignment.Center) {
    var failed by remember(url) { mutableStateOf(false) }
    if (url.isNullOrBlank() || failed) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_ship_wheel),
                contentDescription = null,
                tint = Gold.copy(alpha = 0.3f),
                modifier = Modifier.size(wheelSize)
            )
        }
        return
    }
    AsyncImage(
        model = url,
        contentDescription = null,
        modifier = modifier,
        alignment = keep,
        contentScale = ContentScale.Crop,
        onError = { failed = true }
    )
}

/**
 * Enqueues the next [PosterPrefetch.AHEAD] posters after the last visible item into the caches (no UI).
 * [urls] must line up with the lazy list's item indices; use null for items that are not posters.
 */
@Composable
fun PrefetchPosters(urls: List<String?>, lastVisibleIndex: () -> Int) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val tile = tileSize()
    // A new size is a new cache entry, so everything counts as not loaded yet.
    val queued = remember(tile) { HashSet<String>() }
    val latestUrls by rememberUpdatedState(urls)
    val latestIndex by rememberUpdatedState(lastVisibleIndex)
    val last by remember { derivedStateOf { latestIndex() } }
    LaunchedEffect(last, urls.size, tile) {
        for (url in PosterPrefetch.next(latestUrls, last, queued)) {
            queued += url
            SingletonImageLoader.get(context).enqueue(posterRequest(context, url, density, tile))
        }
    }
}
