package com.shinibourne.dutchman.ui.image

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import com.shinibourne.dutchman.R
import com.shinibourne.dutchman.ui.theme.Muted

/** The request every poster uses, shown or prefetched, so both hit the same memory and disk cache entry. */
internal fun posterRequest(context: Context, url: String, density: Float): ImageRequest =
    ImageRequest.Builder(context)
        .data(url)
        .size(TileSize.widthPx(density), TileSize.heightPx(density))
        .scale(Scale.FILL)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .diskCachePolicy(CachePolicy.ENABLED)
        .build()

/** A poster decoded at tile size: surface-coloured while loading, a muted icon and the title when missing or failed. */
@Composable
fun PosterImage(url: String?, title: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || failed) {
        PosterFallback(title, modifier)
        return
    }
    val request = remember(url, density) { posterRequest(context, url, density) }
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
        modifier = modifier.padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_nav_movie),
            contentDescription = null,
            tint = Muted,
            modifier = Modifier.size(32.dp)
        )
        Text(
            title,
            fontSize = 11.sp,
            color = Muted,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

/**
 * Enqueues the next [PosterPrefetch.AHEAD] posters after the last visible item into the caches (no UI).
 * [urls] must line up with the lazy list's item indices; use null for items that are not posters.
 */
@Composable
fun PrefetchPosters(urls: List<String?>, lastVisibleIndex: () -> Int) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val queued = remember { HashSet<String>() }
    val latestUrls by rememberUpdatedState(urls)
    val latestIndex by rememberUpdatedState(lastVisibleIndex)
    val last by remember { derivedStateOf { latestIndex() } }
    LaunchedEffect(last, urls.size) {
        for (url in PosterPrefetch.next(latestUrls, last, queued)) {
            queued += url
            context.imageLoader.enqueue(posterRequest(context, url, density))
        }
    }
}
