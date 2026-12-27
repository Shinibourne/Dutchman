package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.isLowScreen
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRail
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import com.shinibourne.dutchman.ui.isBigScreen
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.ui.theme.BrandFont
import com.shinibourne.dutchman.ui.theme.NavBar
import com.shinibourne.dutchman.ui.theme.NavBarBorder
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.R
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shinibourne.dutchman.data.search.SearchFilter
import com.shinibourne.dutchman.presentation.viewmodel.HomeViewModel
import com.shinibourne.dutchman.ui.image.ImageUrls

/** Poster tiles and grids (w342). No screen shows a poster large, so there is no w500 constant. */
const val TMDB_IMAGE_BASE_URL = ImageUrls.POSTER_TILE
const val TMDB_BACKDROP_BASE_URL = ImageUrls.BACKDROP
const val TMDB_STILL_BASE_URL = ImageUrls.STILL

private const val ANIME_TAB = 2

@Composable
fun HomeScreen(
    onMovieClick: (Int) -> Unit,
    onTvClick: (Int) -> Unit,
    onAnimeClick: (Int) -> Unit,
    /** "Set sail" on a banner: opens the title and starts it. */
    onPlay: (LibraryKind, Int) -> Unit,
    onSettings: () -> Unit,
    /** Opens the search screen with [SearchFilter] selected. */
    onSearch: (SearchFilter) -> Unit,
    /** The mini casting bar, drawn just above the bottom navigation while a TV plays; nothing by default. */
    castBar: @Composable () -> Unit = {},
    viewModel: HomeViewModel = viewModel()
) {
    // A phone on its side: the menu takes the full height at the side and the header shrinks into the page.
    val low = isLowScreen()
    val sideMenu = low || isBigScreen()
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    // One saved-state slot per tab: scroll, row positions and "See all" survive tab switches and detail pages.
    val tabStates = rememberSaveableStateHolder()

    // On the Anime tab the search opens on anime; the filter can still be changed there.
    val search = { onSearch(if (selectedTabIndex == ANIME_TAB) SearchFilter.ANIME else SearchFilter.ALL) }

    Scaffold(
        topBar = { if (!low) HomeHeader(onSearch = search, onSettings = onSettings) },
        bottomBar = {
            // With the tabs at the side, this only keeps clear of the system's own bar.
            Column(if (sideMenu) Modifier.navigationBarsPadding() else Modifier) {
                castBar()
                if (!sideMenu) HomeNavigationBar(selectedTabIndex, onSelect = { selectedTabIndex = it })
            }
        }
    ) { paddingValues ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (sideMenu) HomeNavigationRail(selectedTabIndex, low, onSelect = { selectedTabIndex = it })
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            if (low) SlimHeader(onSearch = search, onSettings = onSettings)
            tabStates.SaveableStateProvider(selectedTabIndex) {
            when (selectedTabIndex) {
                0 -> CatalogTab(
                    tv = false,
                    onClick = onMovieClick,
                    onPlay = { onPlay(LibraryKind.MOVIE, it) },
                    viewModel = viewModel,
                    onLibraryClick = { kind, id ->
                        when (kind) {
                            LibraryKind.MOVIE -> onMovieClick(id)
                            LibraryKind.TV -> onTvClick(id)
                            LibraryKind.ANIME -> onAnimeClick(id)
                        }
                    }
                )
                1 -> CatalogTab(tv = true, onClick = onTvClick, onPlay = { onPlay(LibraryKind.TV, it) }, viewModel = viewModel)
                ANIME_TAB -> AnimeTab(onAnimeClick = onAnimeClick, onPlay = { onPlay(LibraryKind.ANIME, it) })
                3 -> AsiaTab(onMovieClick = onMovieClick, onTvClick = onTvClick, onPlay = onPlay)
            }
            }
            }
        }
    }
}

@Composable
private fun HomeHeader(onSearch: () -> Unit, onSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_ship_wheel),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(40.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            // The brand, not app_name: debug builds are labelled "Dutchman Debug".
            Text(
                text = "Dutchman",
                fontFamily = BrandFont,
                fontSize = 32.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "THE ARCHIVE THAT NEVER DOCKS",
                fontSize = 9.sp,
                letterSpacing = 1.sp,
                maxLines = 1,
                softWrap = false,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        HeaderButtons(onSearch, onSettings)
    }
}

/** One line, for a screen with little height. The Scaffold's padding already clears the status bar. */
@Composable
private fun SlimHeader(onSearch: () -> Unit, onSettings: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_ship_wheel),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = "Dutchman",
            fontFamily = BrandFont,
            fontSize = 22.sp,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).padding(start = 10.dp)
        )
        HeaderButtons(onSearch, onSettings)
    }
}

@Composable
private fun HeaderButtons(onSearch: () -> Unit, onSettings: () -> Unit) {
    IconButton(onClick = onSearch, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Default.Search, contentDescription = "Search")
    }
    IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Default.Settings, contentDescription = "Settings")
    }
}

/** The home tabs with their icons; the position is the tab index. */
@Composable
private fun homeTabs(): List<Pair<String, Painter>> = listOf(
    "Movies" to painterResource(R.drawable.ic_nav_movie),
    "TV" to painterResource(R.drawable.ic_nav_tv),
    "Anime" to rememberVectorPainter(Icons.Default.Star),
    "Asia" to painterResource(R.drawable.ic_nav_public)
)

/** The tabs down the left side, for wide screens; closer together when the screen is [low]. */
@Composable
private fun HomeNavigationRail(selected: Int, low: Boolean, onSelect: (Int) -> Unit) {
    val colors = NavigationRailItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.primary,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    // The Scaffold's padding already keeps it clear of the system bars.
    NavigationRail(containerColor = Color.Transparent, windowInsets = WindowInsets(0, 0, 0, 0)) {
        homeTabs().forEachIndexed { index, (label, icon) ->
            NavigationRailItem(
                selected = selected == index,
                onClick = { onSelect(index) },
                icon = { Icon(icon, contentDescription = null) },
                label = { Text(label) },
                colors = colors,
                modifier = if (low) Modifier else Modifier.padding(vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun HomeNavigationBar(selected: Int, onSelect: (Int) -> Unit) {
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.primary,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val tabs = homeTabs()
    Column {
        HorizontalDivider(thickness = 1.dp, color = NavBarBorder)
        NavigationBar(containerColor = NavBar) {
            tabs.forEachIndexed { index, (label, icon) ->
                NavigationBarItem(
                    selected = selected == index,
                    onClick = { onSelect(index) },
                    icon = { Icon(icon, contentDescription = null) },
                    label = { Text(label) },
                    colors = colors
                )
            }
        }
    }
}
